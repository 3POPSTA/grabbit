package com.grabbit.downloader.data

import android.os.Environment
import android.os.StatFs
import java.util.Locale

object StorageHelper {

    /** Empty when the phone does not say. */
    fun getAvailableStorageLabel(): String {
        return try {
            val stat = StatFs(Environment.getDataDirectory().path)
            val availableBytes = stat.availableBlocksLong * stat.blockSizeLong
            val availableGb = availableBytes / (1024.0 * 1024.0 * 1024.0)
            String.format(Locale.US, "%.1f GB left", availableGb)
        } catch (_: Exception) {
            ""
        }
    }
}
