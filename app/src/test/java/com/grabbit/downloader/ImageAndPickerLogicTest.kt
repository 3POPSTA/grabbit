package com.grabbit.downloader

import com.grabbit.downloader.data.MainTab
import com.grabbit.downloader.data.LinkAnalysisUiModel
import com.grabbit.downloader.data.LinkMetadataHelper
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.MediaLinkAnalyzer
import com.grabbit.downloader.data.PersistedAppState
import com.grabbit.downloader.data.QualityOption
import com.grabbit.downloader.data.RenderedPageImageFinder
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.TransferItem
import com.grabbit.downloader.data.VaultFilter
import com.grabbit.downloader.data.VideoQuality
import com.grabbit.downloader.data.WebPageMediaScraper
import com.grabbit.downloader.ui.GrabbitUiState
import org.junit.Test
import com.grabbit.downloader.ui.player.fillsStage
import com.grabbit.downloader.ui.player.progressFraction
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImageAndPickerLogicTest {

    private fun option(id: String, category: MediaCategory, side: Int? = null) =
        QualityOption(id = id, label = id, shortBadge = id, subtitle = "", category = category, maxShortSide = side)

    private fun model(
        url: String = "https://example.com/post/1",
        video: List<QualityOption> = emptyList(),
        audio: List<QualityOption> = emptyList(),
        images: List<QualityOption> = emptyList(),
    ) = LinkAnalysisUiModel(
        url = url,
        title = "t",
        platform = "",
        videoOptions = video,
        audioOptions = audio,
        imageOptions = images,
    )

    @Test
    fun noChoicesAreOfferedBeforeTheLookupFinishes() {
        val instant = MediaLinkAnalyzer.buildInstantModel("https://www.youtube.com/watch?v=abc", VideoQuality.entries.first())
        assertTrue(instant.isInspecting)
        assertTrue(instant.availableCategories.isEmpty())
    }

    @Test
    fun pickerOpensOnATypeThatReallyExists() {
        val imagesOnly = model(images = listOf(option("img", MediaCategory.IMAGE)))
        assertEquals(MediaCategory.IMAGE, MediaLinkAnalyzer.defaultCategory(imagesOnly))
        assertEquals("img", MediaLinkAnalyzer.defaultOptionId(imagesOnly, MediaCategory.IMAGE, VideoQuality.entries.first()))
        assertEquals("", MediaLinkAnalyzer.defaultOptionId(imagesOnly, MediaCategory.VIDEO, VideoQuality.entries.first()))

        val both = model(
            video = listOf(option("v", MediaCategory.VIDEO, 720)),
            images = listOf(option("img", MediaCategory.IMAGE)),
        )
        assertEquals(MediaCategory.VIDEO, MediaLinkAnalyzer.defaultCategory(both))
    }

    @Test
    fun wordsInALinkDoNotDecideTheMediaType() {
        assertEquals(MediaCategory.VIDEO, LinkMetadataHelper.inferCategory("https://example.com/my-piano-song"))
        assertEquals(MediaCategory.IMAGE, LinkMetadataHelper.inferCategory("https://example.com/photo.png"))
    }

    @Test
    fun imagesFilterShowsOnlyImages() {
        fun saved(id: String, category: MediaCategory) = SavedMediaItem(
            id = id,
            title = id,
            category = category,
            sizeLabel = "",
            sizeBytes = 1L,
            durationSeconds = 0,
            formatLabel = "",
            localFilePath = "",
            sourceUrl = "",
            dateLabel = "",
            savedTimestampMs = 0L,
        )
        val state = GrabbitUiState(
            vaultFilter = VaultFilter.IMAGES,
            appState = PersistedAppState(
                savedItems = listOf(
                    saved("a", MediaCategory.VIDEO),
                    saved("b", MediaCategory.IMAGE),
                    saved("c", MediaCategory.MUSIC),
                ),
            ),
        )
        assertEquals(listOf("b"), state.filteredVaultItems.map { it.id })
    }

    @Test
    fun contentImagesAreKeptAndPageFurnitureIsDropped() {
        assertFalse(WebPageMediaScraper.looksLikeNonContentImage("https://images.pixels.com/silicon-valley.jpg"))
        assertTrue(WebPageMediaScraper.looksLikeNonContentImage("https://example.com/assets/site-logo.png"))
        assertTrue(WebPageMediaScraper.looksLikeNonContentImage("https://pbs.twimg.com/profile_images/1/a.jpg"))
    }

    @Test
    fun renderedPageImagesAreRead() {
        val page = RenderedPageImageFinder.parse(
            """{"t":"A post","i":[{"u":"https://a.com/1.jpg","w":800,"h":600},{"u":"https://a.com/avatar.jpg","w":300,"h":300}]}""",
        )
        assertNotNull(page)
        assertEquals("A post", page.title)
        assertEquals(listOf("https://a.com/1.jpg"), page.images.map { it.url })
        assertNull(RenderedPageImageFinder.parse("null"))
    }

    @Test
    fun xImagesPointAtTheOriginal() {
        assertEquals(
            "https://pbs.twimg.com/media/AB?format=jpg&name=orig",
            MediaLinkAnalyzer.fullSizeVariant("https://pbs.twimg.com/media/AB?format=jpg&name=small"),
        )
        assertNull(MediaLinkAnalyzer.fullSizeVariant("https://example.com/a.jpg?name=small"))
    }

    @Test
    fun unknownSizeShowsBytesInsteadOfAMadeUpPercent() {
        val text = TransferItem(
            id = "t",
            title = "t",
            sourceUrl = "https://example.com/a",
            category = MediaCategory.IMAGE,
            progressPercent = 0,
            downloadedBytes = 3L * 1024 * 1024,
            totalBytes = 0L,
        ).friendlyStatusText()
        assertTrue(text.contains("MB"), text)
        assertFalse(text.contains("%"), text)
    }

    @Test
    fun playerScrollsThroughTheListTheUserOpenedItFrom() {
        fun saved(id: String, category: MediaCategory, at: Long) = SavedMediaItem(
            id = id, title = id, category = category, sizeLabel = "", sizeBytes = 0L, formatLabel = "", dateLabel = "",
            savedTimestampMs = at, sourceUrl = "", localFilePath = "", durationSeconds = 0,
        )
        val home = GrabbitUiState(
            appState = PersistedAppState(
                savedItems = listOf(
                    saved("old", MediaCategory.VIDEO, 1L),
                    saved("song", MediaCategory.MUSIC, 2L),
                    saved("new", MediaCategory.VIDEO, 3L),
                ),
            ),
        )
        assertEquals(listOf("new", "song", "old"), home.queueFor("song"))

        val videos = home.copy(selectedTab = MainTab.DOWNLOADS, vaultFilter = VaultFilter.VIDEOS)
        assertEquals(listOf("old", "new"), videos.queueFor("new"))
        assertEquals(listOf("new"), videos.copy(playerQueue = listOf("deleted", "new")).playerItems.map { it.id })
    }

    @Test
    fun socialPostsRenderTheirEmbedPage() {
        assertEquals(
            "https://platform.twitter.com/embed/Tweet.html?id=266031293945503744",
            RenderedPageImageFinder.pageToRender("https://x.com/BarackObama/status/266031293945503744?s=20"),
        )
        assertEquals(
            "https://www.instagram.com/p/CUbHfhpswxt/embed/captioned/",
            RenderedPageImageFinder.pageToRender("https://www.instagram.com/p/CUbHfhpswxt/?igsh=abc"),
        )
        assertEquals("https://imgur.com/a/x", RenderedPageImageFinder.pageToRender("https://imgur.com/a/x"))
    }

    @Test
    fun repeatedInstagramSizesKeepTheLargest() {
        val page = RenderedPageImageFinder.parse(
            """{"t":"","i":[{"u":"https://a.fbcdn.net/v/1/pic_n.jpg?s=640","w":640,"h":640},{"u":"https://a.fbcdn.net/v/1/pic_n.jpg?s=1080","w":1080,"h":1080}]}""",
        )
        assertEquals(listOf("https://a.fbcdn.net/v/1/pic_n.jpg?s=1080"), page?.images?.map { it.url })
    }

    @Test
    fun onlyScreenShapedMediaFillsThePlayer() {
        assertTrue(fillsStage(1080f / 1920f))
        assertTrue(fillsStage(1080f / 2400f))
        listOf(1920f / 1080f, 4f / 3f, 1f, 4f / 5f, 0.2f, 0f).forEach { assertFalse(fillsStage(it), "ratio $it") }
    }

    @Test
    fun progressIsAlwaysAValidFractionEvenWithoutALength() {
        assertEquals(0f, progressFraction(0L, 0L))
        assertEquals(0f, progressFraction(5_000L, 0L))
        assertEquals(0f, progressFraction(5_000L, -1L))
        assertEquals(0.5f, progressFraction(4_000L, 8_000L))
        assertEquals(1f, progressFraction(9_000L, 8_000L))
    }
}
