package com.grabbit.downloader

import android.app.Application
import android.content.ComponentCallbacks2
import com.grabbit.downloader.core.Core
import com.grabbit.downloader.data.AppUpdater
import com.grabbit.downloader.data.GrabbitRepository
import com.grabbit.downloader.data.MediaThumbnailHelper
import kotlin.concurrent.thread

class GrabbitApplication : Application() {

    lateinit var repository: GrabbitRepository
        private set

    val updater: AppUpdater by lazy { AppUpdater(this) }

    override fun onCreate() {
        super.onCreate()
        repository = GrabbitRepository(this)
        thread(name = "prepare") {
            Thread.sleep(1_000L) // let the first screen draw
            Core.prepare()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) MediaThumbnailHelper.trimMemory()
    }
}
