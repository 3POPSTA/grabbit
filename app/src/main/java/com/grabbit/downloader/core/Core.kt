package com.grabbit.downloader.core

/**
 * Grabbit's engine, written in Rust (see the `rust` folder). It looks links up, downloads and converts files,
 * and owns the list of downloads. Everything it wants to show arrives through [CoreHost.show].
 */
object Core {

    init {
        System.loadLibrary("grabbit_core")
    }

    external fun start(host: CoreHost, filesDir: String, noBackupDir: String, cacheDir: String, nativeLibraryDir: String)

    /** Unpacks and updates the bundled programs. Takes long; call it from a thread of its own. */
    external fun prepare()

    /** What can be said about a link without going online, as JSON. */
    external fun preview(url: String): String

    /** Looks a link up and returns the real choices as JSON. Waits for the network. */
    external fun analyze(url: String): String

    /** Stops all lookups except those of the given links (one per line). */
    external fun keepLookups(urls: String)

    /** Returns false when the download has to wait for Wi-Fi. */
    external fun download(choicesJson: String): Boolean

    /** Pauses or resumes. Returns false when resuming has to wait for Wi-Fi. */
    external fun toggle(id: String): Boolean
    external fun pauseAll()
    external fun cancel(id: String)
    external fun rename(id: String, title: String)
    external fun delete(id: String)
    external fun updateSettings(settingsJson: String)
    external fun networkChanged()

    /** Statuses in the given folders (one address per line) as JSON. Null when none of them holds statuses. */
    external fun statuses(trees: String): String?

    /** Copies a status into the library. Returns false when that failed. */
    external fun saveStatus(uri: String, name: String): Boolean

    external fun findLink(text: String): String?

    /** Every link in a text, one per line. */
    external fun findLinks(text: String): String
    external fun normalizeLink(text: String): String
    external fun isLink(text: String): Boolean
    external fun quickThumbnail(url: String): String
    external fun fallbackThumbnail(url: String): String
    external fun mimeType(extension: String, category: String): String

    /** The images in what an off-screen page reported, one per line; empty when there are none. */
    external fun renderedImages(pageJson: String): String
    external fun fetchImage(url: String): ByteArray?

    /** Must come before the other calls about updates of the app itself. */
    external fun startUpdates(filesDir: String, cacheDir: String, feed: String, version: String, abis: String)
    external fun updateDue(): Boolean

    /** Asks for the newest release. Returns false when that failed. */
    external fun checkForUpdate(): Boolean
    external fun availableUpdate(): String?
    external fun postponeUpdate()

    /** Fetches the new version and returns its path. Empty when stopped, null when it failed. */
    external fun downloadUpdate(): String?
    external fun updatePercent(): Int
    external fun cancelUpdate()
}
