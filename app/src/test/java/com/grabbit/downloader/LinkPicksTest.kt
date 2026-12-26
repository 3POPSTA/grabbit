package com.grabbit.downloader

import com.grabbit.downloader.data.LinkAnalysisUiModel
import com.grabbit.downloader.data.LinkPicks
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.QualityOption
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkPicksTest {

    private fun option(id: String, category: MediaCategory) = QualityOption(id, id, id, "", category)

    private fun file(url: String, category: MediaCategory, alsoAudio: Boolean = false) = LinkAnalysisUiModel(
        url = url,
        title = url,
        platform = "Web",
        videoOptions = if (category == MediaCategory.VIDEO) listOf(option("1080", category), option("480", category)) else emptyList(),
        audioOptions = if (alsoAudio || category == MediaCategory.MUSIC) listOf(option("mp3", MediaCategory.MUSIC)) else emptyList(),
        imageOptions = if (category == MediaCategory.IMAGE) listOf(option("jpg", category)) else emptyList(),
        defaultCategory = category,
        defaultVideoOption = "480",
        defaultAudioOption = "mp3",
        defaultImageOption = "jpg",
    )

    private fun waiting(url: String) = LinkAnalysisUiModel(url, title = url, platform = "Web", isInspecting = true)

    private fun post(vararg items: LinkAnalysisUiModel, isPost: Boolean = true) =
        LinkAnalysisUiModel("post", title = "post", platform = "Instagram", items = items.toList(), isPost = isPost)

    @Test
    fun aSingleFileKeepsItsQualityPicker() {
        val picks = LinkPicks(listOf(waiting("a")))
        assertEquals("a", picks.single?.url)
        assertTrue(picks.isSearching)
        assertEquals("a", picks.withResult(file("a", MediaCategory.VIDEO)).single?.url)
    }

    @Test
    fun aPostIsPreselectedWithoutItsSound() {
        val photo = file("post", MediaCategory.IMAGE)
        val picks = LinkPicks(listOf(waiting("post")))
            .withResult(post(photo, photo, file("post", MediaCategory.MUSIC)))
        assertNull(picks.single)
        assertEquals(listOf("jpg", "jpg"), picks.choices.map { it.optionId })

        val one = picks.toggle(picks.files[0].key)
        assertEquals(1, one.choices.size)
        assertEquals(3, one.toggleAll(one.links[0]).choices.size)
        assertEquals(0, one.toggleAll(one.links[0]).let { it.toggleAll(it.links[0]) }.choices.size)
    }

    @Test
    fun webPagesAndLongListsStartEmpty() {
        val photo = file("post", MediaCategory.IMAGE)
        assertTrue(LinkPicks(listOf(waiting("post"))).withResult(post(photo, photo, isPost = false)).choices.isEmpty())
        val long = post(*Array(60) { file("v$it", MediaCategory.VIDEO) })
        assertTrue(LinkPicks(listOf(waiting("post"))).withResult(long).choices.isEmpty())
    }

    @Test
    fun severalLinksKeepTheirOrderAndSwitchToAudio() {
        val failed = LinkAnalysisUiModel("b", title = "b", platform = "Web", errorMessage = "Nothing found")
        val picks = LinkPicks(listOf(waiting("a"), waiting("b"), waiting("c")))
            .withResult(file("c", MediaCategory.IMAGE))
            .withResult(failed)
            .withResult(file("a", MediaCategory.VIDEO, alsoAudio = true))
            .withResult(file("gone", MediaCategory.VIDEO))
        assertFalse(picks.isSearching)
        assertEquals(listOf("a" to "480", "c" to "jpg"), picks.choices.map { it.analysis.url to it.optionId })
        assertTrue(picks.offersAudio)
        assertEquals(listOf(MediaCategory.MUSIC, MediaCategory.IMAGE), picks.copy(asAudio = true).choices.map { it.category })

        // Looking a link up again forgets what it offered before
        assertEquals(listOf("c"), picks.withResult(waiting("a")).choices.map { it.analysis.url })
    }
}
