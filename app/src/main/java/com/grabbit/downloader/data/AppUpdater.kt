package com.grabbit.downloader.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.grabbit.downloader.BuildConfig
import com.grabbit.downloader.core.Core
import com.grabbit.downloader.service.UpdateReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Mirrors `Update` in `rust/src/updates.rs`. */
@Serializable
data class AppUpdate(
    val version: String,
    val notes: List<String> = emptyList(),
    val sizeLabel: String = "",
    val postponed: Boolean = false,
)

enum class UpdateStep {
    IDLE,
    DOWNLOADING,

    /** Handed to Android, which may ask the user to confirm. */
    INSTALLING,
}

data class UpdateState(
    val available: AppUpdate? = null,
    val step: UpdateStep = UpdateStep.IDLE,
    val percent: Int = 0,
    val error: String? = null,
)

/** Brings the app itself up to date: the engine finds and checks the new version, Android installs it. */
class AppUpdater(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null

    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val ready = scope.launch {
        Core.startUpdates(
            filesDir = context.filesDir.path,
            cacheDir = context.cacheDir.path,
            feed = BuildConfig.UPDATE_FEED,
            version = BuildConfig.VERSION_NAME,
            abis = Build.SUPPORTED_ABIS.joinToString(","),
        )
        showAvailable()
    }

    private fun showAvailable() {
        val update = Core.availableUpdate()?.let { json.decodeFromString<AppUpdate>(it) }
        _state.update { it.copy(available = update) }
    }

    /** Looks for a new version about once a day. */
    fun checkIfDue() {
        scope.launch {
            ready.join()
            if (Core.updateDue() && Core.checkForUpdate()) showAvailable()
        }
    }

    /** Returns false when GitHub could not be asked. */
    suspend fun checkNow(): Boolean = withContext(Dispatchers.IO) {
        ready.join()
        Core.checkForUpdate().also { if (it) showAvailable() }
    }

    fun postpone() {
        _state.update { it.copy(available = it.available?.copy(postponed = true), error = null) }
        scope.launch { Core.postponeUpdate() }
    }

    fun mayInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Downloads the new version and hands it to Android. Goes on where it stopped when called again. */
    fun install() {
        if (work?.isActive == true) return
        _state.update { it.copy(step = UpdateStep.DOWNLOADING, percent = 0, error = null) }
        work = scope.launch {
            val progress = launch {
                while (true) {
                    delay(250L)
                    _state.update { it.copy(percent = Core.updatePercent()) }
                }
            }
            val path = Core.downloadUpdate()
            progress.cancel()
            when {
                path == null -> fail("Could not download the update. Check your connection and try again.")
                path.isEmpty() -> _state.update { it.copy(step = UpdateStep.IDLE) }
                !isGenuine(path) -> {
                    File(path).delete()
                    fail("This update is not from the maker of this app, so it was not installed.")
                }
                else -> {
                    _state.update { it.copy(step = UpdateStep.INSTALLING, percent = 100) }
                    runCatching { hand(File(path)) }.onFailure { fail("Android could not install the update.") }
                }
            }
        }
    }

    fun cancelDownload() = Core.cancelUpdate()

    /** Android's answer, from [UpdateReceiver]. */
    fun onInstallResult(status: Int) {
        when (status) {
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_PENDING_USER_ACTION -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> _state.update { it.copy(step = UpdateStep.IDLE) }
            PackageInstaller.STATUS_FAILURE_STORAGE -> fail("There is not enough free space for the update.")
            PackageInstaller.STATUS_FAILURE_BLOCKED -> fail("This phone blocked the update.")
            else -> fail("Android could not install the update.")
        }
    }

    private fun fail(message: String) {
        _state.update { it.copy(step = UpdateStep.IDLE, error = message) }
    }

    /** Whether the file is a newer version of this very app, signed with the same key. Android checks this again. */
    private fun isGenuine(path: String): Boolean {
        val packages = context.packageManager
        val update = packages.getPackageArchiveInfo(path, SIGNATURES) ?: return false
        val installed = packages.getPackageInfo(context.packageName, SIGNATURES)
        return update.packageName == installed.packageName &&
            PackageInfoCompat.getLongVersionCode(update) > PackageInfoCompat.getLongVersionCode(installed) &&
            update.signers().let { it.isNotEmpty() && it == installed.signers() }
    }

    @Suppress("DEPRECATION")
    private fun PackageInfo.signers(): Set<String> {
        val found = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) signingInfo?.apkContentsSigners else signatures
        return found.orEmpty().map { it.toCharsString() }.toSet()
    }

    private fun hand(apk: File) {
        val installer = context.packageManager.packageInstaller
        // Left over from an attempt the user did not confirm
        installer.mySessions.forEach { old -> runCatching { installer.abandonSession(old.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // The user already tapped Update; Android still asks where it thinks it should
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("grabbit.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out, 256 * 1024) }
                session.fsync(out)
            }
            // Android adds its answer to this intent, so it has to stay changeable
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val answer = PendingIntent.getBroadcast(
                context,
                id,
                Intent(context, UpdateReceiver::class.java).setAction(UpdateReceiver.INSTALL_RESULT),
                PendingIntent.FLAG_UPDATE_CURRENT or mutable,
            )
            session.commit(answer.intentSender)
        }
    }

    private companion object {
        @Suppress("DEPRECATION")
        val SIGNATURES =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    }
}
