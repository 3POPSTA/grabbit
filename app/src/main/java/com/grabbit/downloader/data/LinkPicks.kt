package com.grabbit.downloader.data

import kotlinx.serialization.Serializable

/** One file the user picked. Mirrors `Choice` in `rust/src/models.rs`. */
@Serializable
data class DownloadChoice(
    val analysis: LinkAnalysisUiModel,
    val category: MediaCategory,
    val optionId: String,
)

/** A file on offer in the selection sheet. */
data class LinkFile(val key: String, val analysis: LinkAnalysisUiModel) {
    val offersVideoAndAudio: Boolean
        get() = analysis.videoOptions.isNotEmpty() && analysis.audioOptions.isNotEmpty()

    fun category(asAudio: Boolean): MediaCategory =
        if (asAudio && offersVideoAndAudio) MediaCategory.MUSIC else analysis.defaultCategory ?: analysis.availableCategories.first()

    fun option(asAudio: Boolean): QualityOption {
        val category = category(asAudio)
        val options = analysis.optionsFor(category)
        return options.firstOrNull { it.id == analysis.defaultOptionFor(category) } ?: options.first()
    }

    fun choice(asAudio: Boolean) = DownloadChoice(analysis, category(asAudio), option(asAudio).id)
}

/** The links being looked up or chosen from, and which of their files the user wants. */
data class LinkPicks(
    val links: List<LinkAnalysisUiModel> = emptyList(),
    val selected: Set<String> = emptySet(),
    val asAudio: Boolean = false,
) {
    /** A single file gets a choice of qualities instead of a list. */
    val single: LinkAnalysisUiModel?
        get() = links.singleOrNull()?.takeIf { it.items.isEmpty() }

    val files: List<LinkFile>
        get() = links.flatMap(::filesOf)

    val offersAudio: Boolean
        get() = files.any { it.offersVideoAndAudio }

    val isSearching: Boolean
        get() = links.any { it.isInspecting }

    /** What to download, in the order it is shown. */
    val choices: List<DownloadChoice>
        get() = files.filter { it.key in selected }.map { it.choice(asAudio) }

    /** Fills in what was found for a link and preselects what most people want from it. */
    fun withResult(result: LinkAnalysisUiModel): LinkPicks {
        val at = links.indexOfFirst { it.url == result.url }
        if (at < 0) return this
        return copy(
            links = links.toMutableList().also { it[at] = result },
            selected = selected - filesOf(links[at]).map { it.key }.toSet() + preselected(result),
        )
    }

    fun toggle(key: String) = copy(selected = if (key in selected) selected - key else selected + key)

    /** Selects everything in a link, or nothing when all of it is selected already. */
    fun toggleAll(link: LinkAnalysisUiModel): LinkPicks {
        val keys = filesOf(link).map { it.key }.toSet()
        return copy(selected = if (selected.containsAll(keys)) selected - keys else selected + keys)
    }

    companion object {
        /** More than any photo post holds. A longer list is a playlist, which nobody wants whole by accident. */
        private const val MAX_PRESELECTED = 35

        fun filesOf(link: LinkAnalysisUiModel): List<LinkFile> = when {
            link.items.isNotEmpty() -> link.items.mapIndexed { index, item -> LinkFile("$index ${link.url}", item) }
            link.availableCategories.isNotEmpty() -> listOf(LinkFile("0 ${link.url}", link))
            else -> emptyList()
        }

        private fun preselected(link: LinkAnalysisUiModel): List<String> {
            val files = filesOf(link)
            if (files.size <= 1) return files.map { it.key }
            // An ordinary web page may show far more than the user is after
            if (!link.isPost || files.size > MAX_PRESELECTED) return emptyList()
            // The sound of a photo post is an extra
            val main = files.filter { it.category(asAudio = false) != MediaCategory.MUSIC }
            return main.ifEmpty { files }.map { it.key }
        }
    }
}
