package com.grabbit.downloader.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat
import com.grabbit.downloader.BuildConfig
import com.grabbit.downloader.GrabbitApplication
import com.grabbit.downloader.data.DownloadNotifier

/** Hears from Android how installing an update goes, and when it is done. */
class UpdateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            INSTALL_RESULT -> {
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    runCatching { context.startActivity(confirm!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                (context.applicationContext as GrabbitApplication).updater.onInstallResult(status)
            }
            // Android closes the app to replace it, so this is the way back in
            Intent.ACTION_MY_PACKAGE_REPLACED -> DownloadNotifier.notifyUpdated(context, BuildConfig.VERSION_NAME)
        }
    }

    companion object {
        const val INSTALL_RESULT = "com.grabbit.downloader.INSTALL_RESULT"
    }
}
