package com.grabbit.downloader.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import org.json.JSONArray
import org.json.JSONObject

/** The WhatsApp folders the user gave access to. Android's folder picker grants it, so no storage permission is needed. */
object StatusFolders {

    const val WHATSAPP = "com.whatsapp"
    const val WHATSAPP_BUSINESS = "com.whatsapp.w4b"

    private const val SHARED_STORAGE = "com.android.externalstorage.documents"

    /** Where the folder picker opens. */
    fun startFor(app: String): Uri =
        DocumentsContract.buildDocumentUri(SHARED_STORAGE, "primary:Android/media/$app")

    fun granted(context: Context): List<Uri> =
        context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }

    fun keep(context: Context, tree: Uri): Boolean = runCatching {
        context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }.isSuccess

    fun release(context: Context, tree: Uri) {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun coversBusiness(trees: List<Uri>): Boolean = trees.any { tree ->
        val folder = DocumentsContract.getTreeDocumentId(tree)
        WHATSAPP_BUSINESS in folder || "WhatsApp Business" in folder || folder.endsWith("Android/media")
    }

    fun isInstalled(context: Context, app: String): Boolean =
        runCatching { context.packageManager.getPackageInfo(app, 0) }.isSuccess

    /** One folder as JSON for the engine, which decides what to do with it. */
    fun list(context: Context, tree: String, folder: String): String? {
        val treeUri = Uri.parse(tree)
        val folderId = folder.ifEmpty { DocumentsContract.getTreeDocumentId(treeUri) }
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
        )
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderId)
        return context.contentResolver.query(children, columns, null, null, null)?.use { rows ->
            val entries = JSONArray()
            while (rows.moveToNext()) {
                val id = rows.getString(0)
                entries.put(
                    JSONObject()
                        .put("id", id)
                        .put("uri", DocumentsContract.buildDocumentUriUsingTree(treeUri, id).toString())
                        .put("name", rows.getString(1).orEmpty())
                        .put("isFolder", rows.getString(2) == Document.MIME_TYPE_DIR)
                        .put("size", rows.getLong(3))
                        .put("modifiedMs", rows.getLong(4)),
                )
            }
            entries.toString()
        }
    }

    /** A file descriptor that the engine closes, or -1. */
    fun open(context: Context, uri: String): Int = descriptor(context, uri)?.detachFd() ?: -1

    fun descriptor(context: Context, uri: String): ParcelFileDescriptor? =
        context.contentResolver.openFileDescriptor(Uri.parse(uri), "r")
}
