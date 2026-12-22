package com.grabbit.downloader

import com.grabbit.downloader.data.AppSettings
import com.grabbit.downloader.data.AudioOutputFormat
import com.grabbit.downloader.data.GrabbitStore
import com.grabbit.downloader.data.LinkMetadataHelper
import com.grabbit.downloader.data.MainTab
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.PersistedAppState
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.TransferItem
import com.grabbit.downloader.data.TransferStatus
import com.grabbit.downloader.data.VideoQuality
import com.grabbit.downloader.data.WebPageMediaScraper
import com.grabbit.downloader.ui.GrabbitUiState
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GrabbitLogicTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun transferFriendlyStatusText_matchesAllStates() {
        val base = TransferItem(
            id = "t1",
            title = "Relaxing Piano Music",
            sourceUrl = "https://example.com/piano.mp3",
            category = MediaCategory.MUSIC,
        )
        assertEquals(
            "Preparing link...",
            base.copy(progressPercent = 0, status = TransferStatus.ACTIVE, statusPhase = "Preparing link...").friendlyStatusText(),
        )
        assertEquals("Starting (5%)", base.copy(progressPercent = 5, status = TransferStatus.ACTIVE).friendlyStatusText())
        assertEquals("Grabbing (30%)", base.copy(progressPercent = 30, status = TransferStatus.ACTIVE).friendlyStatusText())
        assertEquals("Halfway done (55%)", base.copy(progressPercent = 55, status = TransferStatus.ACTIVE).friendlyStatusText())
        assertEquals("Almost ready (92%)", base.copy(progressPercent = 92, status = TransferStatus.ACTIVE).friendlyStatusText())
        assertEquals(
            "Almost ready (70%)",
            base.copy(progressPercent = 70, status = TransferStatus.ACTIVE, statusPhase = "Finishing up").friendlyStatusText(),
        )
        assertEquals("Paused (55%)", base.copy(progressPercent = 55, status = TransferStatus.PAUSED).friendlyStatusText())
        assertEquals(
            "Waiting for Wi-Fi",
            base.copy(progressPercent = 0, status = TransferStatus.PAUSED, waitingForWifi = true).friendlyStatusText(),
        )
        assertEquals(
            "Video unavailable or removed",
            base.copy(status = TransferStatus.FAILED, errorMessage = "Video unavailable or removed").friendlyStatusText(),
        )
        assertEquals(
            "Could not save — tap Resume to retry",
            base.copy(status = TransferStatus.FAILED, errorMessage = null).friendlyStatusText(),
        )
    }

    @Test
    fun extractAndValidateUrls_handlesPlatformsAndDirectFiles() {
        assertEquals(
            "https://example.com/video.mp4",
            LinkMetadataHelper.extractUrl("Check this out: https://example.com/video.mp4!"),
        )
        assertEquals(
            "https://youtube.com/watch?v=jNQXAC9IVRw",
            LinkMetadataHelper.extractUrl("  https://youtube.com/watch?v=jNQXAC9IVRw.  "),
        )
        assertNull(LinkMetadataHelper.extractUrl("Just plain text without any link"))
        assertTrue(LinkMetadataHelper.isValidHttpUrl("https://www.youtube.com/watch?v=jNQXAC9IVRw"))
        assertTrue(LinkMetadataHelper.isValidHttpUrl("youtu.be/jNQXAC9IVRw"))
        assertTrue(LinkMetadataHelper.isValidHttpUrl("https://www.tiktok.com/@user/video/123456"))
        assertTrue(LinkMetadataHelper.isValidHttpUrl("https://www.instagram.com/reel/abc123/"))
        assertTrue(LinkMetadataHelper.isValidHttpUrl("https://x.com/user/status/999"))
        assertFalse(LinkMetadataHelper.isValidHttpUrl("not a url"))
        assertFalse(LinkMetadataHelper.isValidHttpUrl("hello"))
        assertFalse(LinkMetadataHelper.isValidHttpUrl("   "))
    }

    @Test
    fun platformDetectionAndRouting_routesCorrectly() {
        assertEquals("YouTube", LinkMetadataHelper.detectPlatformName("https://www.youtube.com/shorts/abc"))
        assertEquals("YouTube", LinkMetadataHelper.detectPlatformName("https://youtu.be/jNQXAC9IVRw"))
        assertEquals("TikTok", LinkMetadataHelper.detectPlatformName("https://vm.tiktok.com/ZM123/"))
        assertEquals("Instagram", LinkMetadataHelper.detectPlatformName("https://www.instagram.com/reel/xyz/"))
        assertEquals("Facebook", LinkMetadataHelper.detectPlatformName("https://fb.watch/1234/"))
        assertEquals("X", LinkMetadataHelper.detectPlatformName("https://x.com/user/status/123"))
        assertEquals("Reddit", LinkMetadataHelper.detectPlatformName("https://www.reddit.com/r/videos/comments/1/"))
        assertEquals("SoundCloud", LinkMetadataHelper.detectPlatformName("https://soundcloud.com/artist/track"))
        assertEquals("Web", LinkMetadataHelper.detectPlatformName("https://cdn.example.com/clip.mp4"))

        assertTrue(LinkMetadataHelper.shouldUsePlatformExtractor("https://www.youtube.com/watch?v=jNQXAC9IVRw", MediaCategory.VIDEO))
        assertTrue(LinkMetadataHelper.shouldUsePlatformExtractor("https://cdn.example.com/stream.m3u8", MediaCategory.VIDEO))
        assertTrue(LinkMetadataHelper.shouldUsePlatformExtractor("https://cdn.example.com/clip.mp4", MediaCategory.MUSIC))
        assertFalse(LinkMetadataHelper.shouldUsePlatformExtractor("https://cdn.example.com/clip.mp4", MediaCategory.VIDEO))
        assertFalse(LinkMetadataHelper.shouldUsePlatformExtractor("https://cdn.example.com/song.mp3", MediaCategory.MUSIC))
    }

    @Test
    fun formatSelectorsAndSanitization_respectQualityAndSafety() {
        val hd = LinkMetadataHelper.buildYtDlpFormatSelector(MediaCategory.VIDEO, VideoQuality.CLEAR_HD)
        val small = LinkMetadataHelper.buildYtDlpFormatSelector(MediaCategory.VIDEO, VideoQuality.SMALLER_FILE)
        val audio = LinkMetadataHelper.buildYtDlpFormatSelector(MediaCategory.MUSIC, VideoQuality.CLEAR_HD)

        assertTrue(hd.contains("height<=1080"))
        assertTrue(small.contains("height<=480"))
        assertEquals("ba/b", audio)

        assertEquals(
            "Me at the zoo 2026",
            LinkMetadataHelper.sanitizeFileName("Me at the zoo: 2026? / * | \"<>."),
        )
        assertEquals("Saved Media", LinkMetadataHelper.sanitizeFileName("   ///...   "))
    }

    @Test
    fun inferCategoryAndTitle_detectsAudioAndVideo() {
        assertEquals(MediaCategory.MUSIC, LinkMetadataHelper.inferCategory("https://example.com/song.mp3"))
        assertEquals(MediaCategory.MUSIC, LinkMetadataHelper.inferCategory("https://soundcloud.com/artist/track"))
        assertEquals(MediaCategory.VIDEO, LinkMetadataHelper.inferCategory("https://example.com/clip.mp4"))
        assertEquals(
            "Family Trip 2026",
            LinkMetadataHelper.deriveFriendlyTitle("https://example.com/media/family_trip_2026.mp4"),
        )
        assertEquals(
            "YouTube Media",
            LinkMetadataHelper.deriveFriendlyTitle("https://www.youtube.com/watch"),
        )
        assertEquals("24.6 MB", LinkMetadataHelper.formatBytes(25_794_970L))
        assertEquals("2:45", LinkMetadataHelper.formatDuration(165))
    }

    @Test
    fun storeRoundTrip_persistsProductionFields() {
        val stateFile = tempFolder.newFile("grabbit_state.json")
        stateFile.delete()
        val store = GrabbitStore(stateFile)
        assertNull(store.load())

        val state = PersistedAppState(
            settings = AppSettings(
                wifiOnly = false,
                autoPasteLinks = true,
                keepMusicPlaying = false,
                videoQuality = VideoQuality.SMALLER_FILE,
                notifyWhenSaved = true,
                darkMode = true,
                dynamicColor = true,
            ),
            savedItems = listOf(
                SavedMediaItem(
                    id = "s1",
                    title = "Me at the zoo",
                    category = MediaCategory.VIDEO,
                    sizeLabel = "0.8 MB",
                    sizeBytes = 838_860L,
                    formatLabel = "MP4",
                    dateLabel = "Dec 22",
                    savedTimestampMs = 1_700_000_000_000L,
                    sourceUrl = "https://www.youtube.com/watch?v=jNQXAC9IVRw",
                    localFilePath = "/tmp/Me at the zoo.mp4",
                    durationSeconds = 19,
                    isFavorite = true,
                    platform = "YouTube",
                    resolution = "320×240",
                    mediaStoreUri = "content://media/external/video/media/42",
                    thumbnailUrl = "https://i.ytimg.com/vi/jNQXAC9IVRw/mqdefault.jpg",
                    thumbnailPath = "/tmp/.thumbs/s1.jpg",
                ),
            ),
            activeTransfers = listOf(
                TransferItem(
                    id = "t1",
                    title = "Sample Song",
                    sourceUrl = "https://soundcloud.com/a/b",
                    category = MediaCategory.MUSIC,
                    videoQuality = VideoQuality.SMALLER_FILE,
                    progressPercent = 40,
                    status = TransferStatus.PAUSED,
                    waitingForWifi = true,
                    thumbnailUrl = "https://i1.sndcdn.com/artworks-123.jpg",
                    thumbnailPath = "/tmp/.thumbs/t1.jpg",
                ),
            ),
        )

        store.save(state)
        val loaded = store.load()
        assertNotNull(loaded)
        assertFalse(loaded.settings.wifiOnly)
        assertTrue(loaded.settings.darkMode)
        assertTrue(loaded.settings.dynamicColor)
        assertEquals(VideoQuality.SMALLER_FILE, loaded.settings.videoQuality)
        assertEquals("YouTube", loaded.savedItems.first().platform)
        assertEquals("320×240", loaded.savedItems.first().resolution)
        assertEquals("https://i.ytimg.com/vi/jNQXAC9IVRw/mqdefault.jpg", loaded.savedItems.first().thumbnailUrl)
        assertEquals("/tmp/.thumbs/s1.jpg", loaded.savedItems.first().thumbnailPath)
        assertTrue(loaded.activeTransfers.first().waitingForWifi)
        assertEquals("https://i1.sndcdn.com/artworks-123.jpg", loaded.activeTransfers.first().thumbnailUrl)
        assertEquals("/tmp/.thumbs/t1.jpg", loaded.activeTransfers.first().thumbnailPath)

        // Legacy JSON without thumbnailUrl / thumbnailPath still decodes cleanly
        val legacyFile = tempFolder.newFile("legacy_state.json")
        legacyFile.writeText(
            """{"savedItems":[{"id":"old1","title":"Old Clip","category":"VIDEO","sizeLabel":"1.0 MB","sizeBytes":1048576,"formatLabel":"MP4","dateLabel":"Dec 20","savedTimestampMs":1,"sourceUrl":"https://youtu.be/jNQXAC9IVRw","localFilePath":"/tmp/old.mp4","durationSeconds":10}]}""",
        )
        val legacyLoaded = GrabbitStore(legacyFile).load()
        assertNotNull(legacyLoaded)
        assertEquals("", legacyLoaded.savedItems.first().thumbnailUrl)
        assertEquals("", legacyLoaded.savedItems.first().thumbnailPath)
        assertFalse(legacyLoaded.settings.dynamicColor)
    }

    @Test
    fun youtubeThumbnailHelpers_extractIdAndBuildUrls() {
        assertEquals("jNQXAC9IVRw", LinkMetadataHelper.extractYouTubeVideoId("https://www.youtube.com/watch?v=jNQXAC9IVRw"))
        assertEquals("jNQXAC9IVRw", LinkMetadataHelper.extractYouTubeVideoId("https://youtu.be/jNQXAC9IVRw?t=5"))
        assertEquals("abc123_XYZ", LinkMetadataHelper.extractYouTubeVideoId("https://www.youtube.com/shorts/abc123_XYZ"))
        assertEquals("jNQXAC9IVRw", LinkMetadataHelper.extractYouTubeVideoId("https://music.youtube.com/watch?v=jNQXAC9IVRw"))
        assertNull(LinkMetadataHelper.extractYouTubeVideoId("https://example.com/video.mp4"))
        assertEquals(
            "https://i.ytimg.com/vi/jNQXAC9IVRw/mqdefault.jpg",
            LinkMetadataHelper.deriveImmediateThumbnailUrl("https://youtu.be/jNQXAC9IVRw"),
        )
        assertEquals(
            "https://i.ytimg.com/vi/jNQXAC9IVRw/hqdefault.jpg",
            LinkMetadataHelper.deriveFallbackThumbnailUrl("https://www.youtube.com/watch?v=jNQXAC9IVRw"),
        )
        assertEquals("", LinkMetadataHelper.deriveImmediateThumbnailUrl("https://example.com/video.mp4"))
    }

    @Test
    fun recentItemsAndFavoriteSearch_behaveProperly() {
        fun item(id: String, title: String, ts: Long, fav: Boolean = false, platform: String = "YouTube") = SavedMediaItem(
            id = id,
            title = title,
            category = MediaCategory.VIDEO,
            sizeLabel = "10.0 MB",
            sizeBytes = 10_485_760L,
            formatLabel = "MP4",
            dateLabel = "Dec 22",
            savedTimestampMs = ts,
            sourceUrl = "https://example.com/$id.mp4",
            localFilePath = "/tmp/$id.mp4",
            durationSeconds = 120,
            isFavorite = fav,
            platform = platform,
        )

        val items = listOf(
            item("1", "First", 1000L, platform = "TikTok"),
            item("2", "Second", 2000L, fav = true, platform = "YouTube"),
            item("3", "Third", 3000L, platform = "Instagram"),
            item("4", "Fourth", 4000L, platform = "YouTube"),
        )
        val ui = GrabbitUiState(appState = PersistedAppState(savedItems = items))
        assertEquals(listOf("Fourth", "Third", "Second"), ui.recentSavedItems.map { it.title })
        assertEquals(listOf("Second"), ui.copy(vaultSearchQuery = "favorite").filteredVaultItems.map { it.title })
        assertEquals(listOf("First"), ui.copy(vaultSearchQuery = "tiktok").filteredVaultItems.map { it.title })
    }

    @Test
    fun mainTabs_haveExpectedLabelsAndDefault() {
        assertEquals(listOf("Home", "Downloads", "Settings"), MainTab.entries.map { it.label })
        assertEquals(MainTab.HOME, GrabbitUiState().selectedTab)
    }

    @Test
    fun expandedPlatformsAndRedirects_detectedProperly() {
        assertEquals("Instagram", LinkMetadataHelper.detectPlatformName("https://instagr.am/p/abc123/"))
        assertEquals("Facebook", LinkMetadataHelper.detectPlatformName("https://fb.watch/xyz/"))
        assertEquals("Pinterest", LinkMetadataHelper.detectPlatformName("https://pin.it/12345ab"))
        assertEquals("Pinterest", LinkMetadataHelper.detectPlatformName("https://www.pinterest.co.uk/pin/123456/"))
        assertEquals("TikTok", LinkMetadataHelper.detectPlatformName("https://vt.tiktok.com/ZS1234/"))
        assertEquals("Threads", LinkMetadataHelper.detectPlatformName("https://www.threads.net/@user/post/123"))
        assertEquals("Web", LinkMetadataHelper.detectPlatformName("https://myblog.example/video-page"))

        assertTrue(LinkMetadataHelper.isShortOrShareRedirectUrl("https://pin.it/12345"))
        assertTrue(LinkMetadataHelper.isShortOrShareRedirectUrl("https://www.facebook.com/share/r/abc123/"))
        assertTrue(LinkMetadataHelper.isShortOrShareRedirectUrl("https://vt.tiktok.com/ZS1234/"))
        assertFalse(LinkMetadataHelper.isShortOrShareRedirectUrl("https://www.youtube.com/watch?v=jNQXAC9IVRw"))
    }

    @Test
    fun portraitAndAudioFormatSelectors_includeFallbacksAndM4a() {
        val sel380 = LinkMetadataHelper.buildYtDlpFormatSelector(MediaCategory.VIDEO, maxShortSide = 384)
        assertTrue(sel380.contains("height<=384"))
        assertTrue(sel380.contains("width<=384"))
        assertTrue(sel380.endsWith("/bv*+ba/b"))

        val sel720 = LinkMetadataHelper.buildYtDlpFormatSelector(
            category = MediaCategory.VIDEO,
            maxShortSide = 720,
            formatId = "22",
            hasAudioTrack = true,
        )
        assertTrue(sel720.startsWith("22/"))

        val m4a = LinkMetadataHelper.buildYtDlpFormatSelector(
            category = MediaCategory.MUSIC,
            audioFormat = AudioOutputFormat.M4A_ORIGINAL,
        )
        assertTrue(m4a.contains("ext=m4a"))
    }

    @Test
    fun speedParsingAndStatusText_renderQualityAndThroughput() {
        assertEquals(4_194_304L, LinkMetadataHelper.parseYtDlpSpeedBytesPerSec("[download]  42.1% of 10.00MiB at 4.00MiB/s ETA 00:01"))
        assertEquals(512_000L, LinkMetadataHelper.parseYtDlpSpeedBytesPerSec("[download]  10% at 500KiB/s ETA 00:09"))
        assertNull(LinkMetadataHelper.parseYtDlpSpeedBytesPerSec("[Merger] Merging formats into output.mp4"))

        val transfer = TransferItem(
            id = "t2",
            title = "Test Clip",
            sourceUrl = "https://example.com/clip.mp4",
            category = MediaCategory.VIDEO,
            progressPercent = 40,
            qualityLabel = "720p",
            speedBytesPerSec = 4_194_304L,
            status = TransferStatus.ACTIVE,
        )
        assertEquals("720p • Grabbing (40%) • 4.0 MB/s", transfer.friendlyStatusText())
    }

    @Test
    fun webPageMediaScraper_extractsPinterestOgAndHtml5Video() {
        val pinterestHtml = """
            <html><head>
            <meta property="og:title" content="Cozy Desk Setup" />
            <meta property="og:image" content="https://i.pinimg.com/originals/aa/bb/cc.jpg" />
            </head><body>
            <script>{"url":"https:\/\/v1.pinimg.com\/videos\/mc\/720p\/ab\/cd\/ef.mp4"}</script>
            </body></html>
        """.trimIndent()
        val pin = WebPageMediaScraper.extractFromHtml("https://www.pinterest.com/pin/123/", pinterestHtml)
        assertNotNull(pin)
        assertEquals("https://v1.pinimg.com/videos/mc/720p/ab/cd/ef.mp4", pin.mediaUrl)
        assertEquals("Cozy Desk Setup", pin.title)
        assertEquals("https://i.pinimg.com/originals/aa/bb/cc.jpg", pin.thumbnailUrl)
        assertFalse(pin.isManifest)

        val ogHtml = """
            <html><head>
            <meta content="https://cdn.site.org/thumb.jpg" property="og:image" />
            <meta content="https://cdn.site.org/clip.mp4?token=1&amp;exp=2" property="og:video" />
            <title>Awesome Clip</title>
            </head></html>
        """.trimIndent()
        val og = WebPageMediaScraper.extractFromHtml("https://site.org/watch/1", ogHtml)
        assertNotNull(og)
        assertEquals("https://cdn.site.org/clip.mp4?token=1&exp=2", og.mediaUrl)
        assertEquals("Awesome Clip", og.title)

        val html5 = """
            <html><body>
            <video controls><source src="/media/demo.m3u8" type="application/x-mpegURL"></video>
            </body></html>
        """.trimIndent()
        val h5 = WebPageMediaScraper.extractFromHtml("https://example.org/post/42", html5)
        assertNotNull(h5)
        assertEquals("https://example.org/media/demo.m3u8", h5.mediaUrl)
        assertTrue(h5.isManifest)
    }
}
