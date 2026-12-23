package com.grabbit.downloader.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.grabbit.downloader.core.Core
import java.io.File

object MediaShareHelper {

    fun shareItem(context: Context, item: SavedMediaItem): Boolean {
        val file = File(item.localFilePath)
        val intent = if (item.localFilePath.isNotBlank() && file.exists()) {
            val uri = runCatching {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file,
                )
            }.getOrNull()

            if (uri != null) {
                val mime = Core.mimeType(file.extension, item.category.name)
                Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, item.title)
                    putExtra(Intent.EXTRA_TEXT, "${item.title} (${item.metadataText})")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } else {
                buildTextShareIntent(item)
            }
        } else {
            buildTextShareIntent(item)
        }

        return runCatching {
            val chooser = Intent.createChooser(intent, "Share ${item.title}")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    private fun buildTextShareIntent(item: SavedMediaItem): Intent =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, item.title)
            putExtra(Intent.EXTRA_TEXT, "${item.title} — ${item.metadataText}\n${item.sourceUrl}")
        }
}
