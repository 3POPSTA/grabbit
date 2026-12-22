package com.grabbit.downloader

import android.app.Application
import com.grabbit.downloader.data.ExtractorRuntime
import com.grabbit.downloader.data.GrabbitRepository
import com.grabbit.downloader.data.MediaLinkAnalyzer
import com.grabbit.downloader.data.TransferStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class GrabbitApplication : Application() {

    lateinit var repository: GrabbitRepository
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        repository = GrabbitRepository(applicationContext)
        appScope.launch {
            delay(2_500L)
            runCatching { ExtractorRuntime.ensureInitialized(applicationContext) }
            delay(60_000L)
            ExtractorRuntime.updateExtractorIfNeeded(applicationContext) {
                repository.state.value.activeTransfers.none { it.status == TransferStatus.ACTIVE } &&
                    !MediaLinkAnalyzer.isBusy()
            }
        }
    }
}
