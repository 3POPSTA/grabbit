package com.grabbit.downloader.data

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object ExtractorRuntime {

    private const val PREFS_NAME = "grabbit_extractor"
    private const val KEY_LAST_UPDATE_MS = "last_ytdlp_update_ms"
    private const val UPDATE_INTERVAL_MS = 24 * 60 * 60 * 1000L

    private val runtimeMutex = Mutex()

    /** Keeps solved player code between lookups, so it is not worked out again for every link. */
    fun cacheDir(appContext: Context): File = File(appContext.cacheDir, "extractor").apply { mkdirs() }

    @Volatile
    private var initialized = false

    @Volatile
    private var updating = false

    suspend fun ensureInitialized(appContext: Context) {
        if (initialized && !updating) return
        runtimeMutex.withLock {
            if (initialized && !updating) return
            withContext(Dispatchers.IO) {
                YoutubeDL.getInstance().init(appContext)
                FFmpeg.getInstance().init(appContext)
                initialized = true
            }
        }
    }

    suspend fun updateExtractorIfNeeded(
        appContext: Context,
        canUpdateNow: () -> Boolean = { true },
    ) {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastMs = prefs.getLong(KEY_LAST_UPDATE_MS, 0L)
        val now = System.currentTimeMillis()
        if (now - lastMs < UPDATE_INTERVAL_MS) return
        if (!canUpdateNow()) return

        runtimeMutex.withLock {
            if (!canUpdateNow()) return
            withContext(Dispatchers.IO) {
                updating = true
                try {
                    runCatching {
                        if (!initialized) {
                            YoutubeDL.getInstance().init(appContext)
                            FFmpeg.getInstance().init(appContext)
                            initialized = true
                        }
                        val refreshedLastMs = prefs.getLong(KEY_LAST_UPDATE_MS, 0L)
                        val currentMs = System.currentTimeMillis()
                        if (currentMs - refreshedLastMs < UPDATE_INTERVAL_MS) return@withContext
                        YoutubeDL.getInstance().updateYoutubeDL(appContext, YoutubeDL.UpdateChannel.STABLE)
                        prefs.edit().putLong(KEY_LAST_UPDATE_MS, currentMs).apply()
                    }
                } finally {
                    updating = false
                }
            }
        }
    }
}
