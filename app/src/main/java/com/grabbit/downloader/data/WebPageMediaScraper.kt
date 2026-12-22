package com.grabbit.downloader.data

import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.Locale

data class ScrapedImageCandidate(
    val url: String,
    val width: Int = 0,
    val height: Int = 0,
)

data class ScrapedWebMedia(
    val pageUrl: String,
    val mediaUrl: String,
    val isManifest: Boolean,
    val category: MediaCategory,
    val title: String?,
    val thumbnailUrl: String?,
    val images: List<ScrapedImageCandidate> = emptyList(),
) {
    val hasPlayableMedia: Boolean get() = mediaUrl.isNotBlank()
}

object WebPageMediaScraper {

    private const val MAX_HTML_CHARS = 1_500_000
    private const val MAX_IMAGE_CANDIDATES = 20

    private val pinterestImageRegex = Regex(
        """https?://i\.pinimg\.com/(originals|[0-9]+x(?:[0-9]+)?)/([^\s"'<>\\]+?\.(?:jpg|jpeg|png|webp|gif))""",
        RegexOption.IGNORE_CASE,
    )
    private val jsonImageKeyRegex = Regex(
        """"(?:display_url|display_src|original_image_url|image_url|full_image|orig_url|media_url_https)"\s*:\s*"(https?://[^"]+)"""",
        RegexOption.IGNORE_CASE,
    )
    private val twimgRegex = Regex(
        """https?://pbs\.twimg\.com/media/[A-Za-z0-9_\-]+(?:\.(?:jpg|jpeg|png|webp))?(?:\?[^\s"'<>\\]*)?""",
        RegexOption.IGNORE_CASE,
    )
    private val hostedImageRegex = Regex(
        """https?://(?:i\.redd\.it|i\.imgur\.com)/[A-Za-z0-9_\-]+\.(?:jpg|jpeg|png|gif|webp)""",
        RegexOption.IGNORE_CASE,
    )
    private val imgTagRegex = Regex("""<(?:img|source)\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val srcsetEntryRegex = Regex("""(\S+)\s+([0-9.]+)([wx])""")
    private val nonContentImageWords = setOf(
        "favicon", "logo", "icon", "icons", "avatar", "avatars", "sprite", "sprites", "emoji",
        "pixel", "1x1", "blank", "spacer", "badge", "placeholder",
    )
    private val nonWordRegex = Regex("[^a-z0-9]+")

    private val pinterestMp4Regex = Regex(
        """https?://v[0-9]*\.pinimg\.com/videos/[^\s"'<>\\]+?\.mp4(?:\?[^\s"'<>\\]*)?""",
        RegexOption.IGNORE_CASE,
    )
    private val pinterestHlsRegex = Regex(
        """https?://v[0-9]*\.pinimg\.com/videos/[^\s"'<>\\]+?\.m3u8(?:\?[^\s"'<>\\]*)?""",
        RegexOption.IGNORE_CASE,
    )
    private val jsonMediaKeyRegex = Regex(
        """"(?:playable_url_quality_hd|playable_url|hd_src|sd_src|video_url|playAddr|contentUrl)"\s*:\s*"(https?://[^"]+)"""",
        RegexOption.IGNORE_CASE,
    )
    private val mediaTagRegex = Regex(
        """<(?:video|audio|source)\b[^>]*?\bsrc\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE,
    )
    private val directMediaRegex = Regex(
        """https?://[^\s"'<>\\]+?\.(?:mp4|m3u8|mpd|webm|mov|m4v|mkv|mp3|m4a|aac|wav|ogg|opus|flac)(?:\?[^\s"'<>\\]*)?""",
        RegexOption.IGNORE_CASE,
    )
    private val metaTagRegex = Regex("""<meta\b[^>]+>""", RegexOption.IGNORE_CASE)
    private val titleTagRegex = Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE)

    private val mediaOrManifestExtensions = setOf(
        "mp4", "m3u8", "mpd", "webm", "mov", "m4v", "mkv", "3gp",
        "mp3", "m4a", "aac", "wav", "ogg", "opus", "flac",
    )

    fun resolveRedirectUrl(url: String, client: OkHttpClient): String = runCatching {
        val request = Request.Builder()
            .url(LinkMetadataHelper.normalizeLink(url))
            .header("User-Agent", LinkMetadataHelper.BROWSER_USER_AGENT)
            .header("Range", "bytes=0-0")
            .build()
        client.newCall(request).execute().use { response ->
            response.request.url.toString()
        }
    }.getOrDefault(url)

    fun scrape(url: String, client: OkHttpClient): ScrapedWebMedia? = runCatching {
        val normalized = LinkMetadataHelper.normalizeLink(url)
        val request = Request.Builder()
            .url(normalized)
            .header("User-Agent", LinkMetadataHelper.BROWSER_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()

        client.newCall(request).execute().use { response ->
            val finalUrl = response.request.url.toString()
            if (!response.isSuccessful && response.code != 206) return@use null
            val contentType = response.header("Content-Type")?.lowercase(Locale.US).orEmpty()

            if (contentType.startsWith("video/") || contentType.startsWith("audio/")) {
                val isManifest = contentType.contains("mpegurl") || contentType.contains("dash+xml")
                return@use ScrapedWebMedia(
                    pageUrl = finalUrl,
                    mediaUrl = finalUrl,
                    isManifest = isManifest,
                    category = LinkMetadataHelper.inferCategory(finalUrl, contentType = contentType),
                    title = LinkMetadataHelper.deriveFriendlyTitle(
                        finalUrl,
                        contentDisposition = response.header("Content-Disposition"),
                    ),
                    thumbnailUrl = null,
                )
            }

            if (contentType.startsWith("image/")) {
                return@use ScrapedWebMedia(
                    pageUrl = finalUrl,
                    mediaUrl = "",
                    isManifest = false,
                    category = MediaCategory.IMAGE,
                    title = LinkMetadataHelper.deriveFriendlyTitle(
                        finalUrl,
                        contentDisposition = response.header("Content-Disposition"),
                    ),
                    thumbnailUrl = finalUrl,
                    images = listOf(ScrapedImageCandidate(finalUrl)),
                )
            }

            val body = response.body ?: return@use null
            val html = body.charStream().use { reader ->
                val buffer = CharArray(8192)
                val sb = StringBuilder()
                while (sb.length < MAX_HTML_CHARS) {
                    val read = reader.read(buffer, 0, minOf(buffer.size, MAX_HTML_CHARS - sb.length))
                    if (read == -1) break
                    sb.append(buffer, 0, read)
                }
                sb.toString()
            }
            extractFromHtml(finalUrl, html)
        }
    }.getOrNull()

    fun extractFromHtml(pageUrl: String, rawHtml: String): ScrapedWebMedia? {
        if (rawHtml.isBlank()) return null

        val metaMap = extractMetaTags(rawHtml)
        val title = decodeHtmlEntities(
            metaMap["og:title"]
                ?: metaMap["twitter:title"]
                ?: titleTagRegex.find(rawHtml)?.groupValues?.get(1),
        )?.trim()?.takeIf { it.isNotBlank() }?.take(120)

        val rawThumb = metaMap["og:image:secure_url"]
            ?: metaMap["og:image"]
            ?: metaMap["twitter:image"]
        val thumbnailUrl = rawThumb?.let { resolveUrl(pageUrl, decodeUrlEscapes(it)) }
            ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }

        val unescaped = rawHtml
            .replace("\\u002F", "/", ignoreCase = true)
            .replace("\\u002f", "/", ignoreCase = true)
            .replace("\\u0026", "&", ignoreCase = true)
            .replace("\\/", "/")
            .replace("&amp;", "&", ignoreCase = true)

        val candidates = mutableListOf<String>()

        // 1. Pinterest direct MP4, then HLS
        pinterestMp4Regex.findAll(unescaped).forEach { candidates.add(it.value) }
        pinterestHlsRegex.findAll(unescaped).forEach { candidates.add(it.value) }

        // 2. Social / structured JSON keys
        jsonMediaKeyRegex.findAll(unescaped).forEach { match ->
            val value = decodeUrlEscapes(match.groupValues[1])
            if (isPlayableCandidate(value)) candidates.add(value)
        }

        // 3. OpenGraph / Twitter meta tags (prefer real media extensions over iframe HTML pages)
        val metaMediaKeys = listOf(
            "og:video:secure_url",
            "og:video:url",
            "og:video",
            "twitter:player:stream",
            "og:audio:secure_url",
            "og:audio:url",
            "og:audio",
        )
        val deferredMeta = mutableListOf<String>()
        for (key in metaMediaKeys) {
            val raw = metaMap[key]?.let { decodeUrlEscapes(it) } ?: continue
            val resolved = resolveUrl(pageUrl, raw) ?: continue
            if (hasMediaOrManifestExt(resolved)) {
                candidates.add(resolved)
            } else if (!looksLikeHtmlPage(resolved)) {
                deferredMeta.add(resolved)
            }
        }

        // 4. HTML5 <video>, <audio>, <source>
        mediaTagRegex.findAll(rawHtml).forEach { match ->
            val src = decodeUrlEscapes(match.groupValues[1])
            if (src.startsWith("blob:", true) || src.startsWith("data:", true)) return@forEach
            val resolved = resolveUrl(pageUrl, src) ?: return@forEach
            if (!looksLikeHtmlPage(resolved)) candidates.add(resolved)
        }

        // 5. Direct media links anywhere in markup
        directMediaRegex.findAll(unescaped).forEach { match ->
            val url = match.value.trimEnd('.', ',', ';', ')', ']')
            if (!looksLikeImageOrPreview(url)) candidates.add(url)
        }

        // 6. Non-extension meta stream URLs (e.g. tokenized CDN endpoints without .mp4 suffix)
        candidates.addAll(deferredMeta)

        val chosen = candidates.firstOrNull { isHttpUrl(it) }
        val images = extractImageCandidates(pageUrl, rawHtml, unescaped, metaMap)
        if (chosen == null && images.isEmpty()) return null

        if (chosen == null) {
            return ScrapedWebMedia(
                pageUrl = pageUrl,
                mediaUrl = "",
                isManifest = false,
                category = MediaCategory.IMAGE,
                title = title,
                thumbnailUrl = thumbnailUrl ?: images.first().url,
                images = images,
            )
        }

        val ext = LinkMetadataHelper.extensionFromUrl(chosen)
        val isManifest = ext == "m3u8" || ext == "mpd" ||
            chosen.contains(".m3u8", ignoreCase = true) ||
            chosen.contains(".mpd", ignoreCase = true)
        val category = LinkMetadataHelper.inferCategory(chosen).let {
            if (it == MediaCategory.IMAGE) MediaCategory.VIDEO else it
        }

        return ScrapedWebMedia(
            pageUrl = pageUrl,
            mediaUrl = chosen,
            isManifest = isManifest,
            category = category,
            title = title,
            thumbnailUrl = thumbnailUrl,
            images = images,
        )
    }

    /**
     * Collects image URLs that actually appear in the page markup. Nothing is synthesized:
     * every URL returned here was found verbatim in the HTML / embedded JSON.
     */
    internal fun extractImageCandidates(
        pageUrl: String,
        rawHtml: String,
        unescaped: String,
        metaMap: Map<String, String>,
    ): List<ScrapedImageCandidate> {
        val ordered = linkedMapOf<String, ScrapedImageCandidate>()
        fun add(rawUrl: String?, width: Int = 0, height: Int = 0) {
            if (rawUrl.isNullOrBlank()) return
            val resolved = resolveUrl(pageUrl, decodeUrlEscapes(rawUrl)) ?: return
            if (!isHttpUrl(resolved) || looksLikeNonContentImage(resolved)) return
            val existing = ordered[resolved]
            if (existing == null || (existing.width == 0 && width > 0)) {
                ordered[resolved] = ScrapedImageCandidate(resolved, width, height)
            }
        }

        // Pinterest: keep the largest variant of each pin image that the page itself references
        val pinVariants = linkedMapOf<String, Pair<Int, String>>()
        pinterestImageRegex.findAll(unescaped).forEach { match ->
            val sizeSegment = match.groupValues[1].lowercase(Locale.US)
            val rank = if (sizeSegment == "originals") Int.MAX_VALUE else sizeSegment.substringBefore('x').toIntOrNull() ?: 0
            val key = match.groupValues[2]
            val current = pinVariants[key]
            if (current == null || rank > current.first) pinVariants[key] = rank to match.value
        }
        pinVariants.values.sortedByDescending { it.first }.forEach { add(it.second) }

        jsonImageKeyRegex.findAll(unescaped).forEach { add(it.groupValues[1]) }
        twimgRegex.findAll(unescaped).forEach { add(it.value) }
        hostedImageRegex.findAll(unescaped).forEach { add(it.value) }

        val metaWidth = metaMap["og:image:width"]?.trim()?.toIntOrNull() ?: 0
        val metaHeight = metaMap["og:image:height"]?.trim()?.toIntOrNull() ?: 0
        listOf("og:image:secure_url", "og:image:url", "og:image").forEach { key ->
            add(metaMap[key], metaWidth, metaHeight)
        }
        listOf("twitter:image:src", "twitter:image").forEach { key -> add(metaMap[key]) }

        imgTagRegex.findAll(rawHtml).forEach { tagMatch ->
            val tag = tagMatch.value
            val srcset = extractAttribute(tag, "srcset") ?: extractAttribute(tag, "data-srcset")
            val bestFromSrcset = srcset?.let { pickLargestFromSrcset(it) }
            val declaredWidth = extractAttribute(tag, "width")?.toIntOrNull() ?: 0
            val declaredHeight = extractAttribute(tag, "height")?.toIntOrNull() ?: 0
            if (declaredWidth in 1..119 || declaredHeight in 1..119) return@forEach
            val src = bestFromSrcset
                ?: extractAttribute(tag, "data-src")
                ?: extractAttribute(tag, "data-original")
                ?: extractAttribute(tag, "src")
            if (src == null || src.startsWith("data:", true) || src.startsWith("blob:", true)) return@forEach
            val resolved = resolveUrl(pageUrl, decodeUrlEscapes(src)) ?: return@forEach
            val ext = LinkMetadataHelper.extensionFromUrl(resolved)
            if (ext != null && !LinkMetadataHelper.isImageExtension(ext)) return@forEach
            add(resolved)
        }

        return ordered.values.take(MAX_IMAGE_CANDIDATES)
    }

    private fun pickLargestFromSrcset(srcset: String): String? =
        srcset.split(',')
            .mapNotNull { part -> srcsetEntryRegex.find(part.trim())?.let { it.groupValues[1] to (it.groupValues[2].toDoubleOrNull() ?: 0.0) } }
            .maxByOrNull { it.second }
            ?.first
            ?: srcset.split(',').firstOrNull()?.trim()?.substringBefore(' ')?.takeIf { it.isNotBlank() }

    /** Matches whole words in the path only, so "silicon.jpg" or a host like "pixels.com" is kept. */
    internal fun looksLikeNonContentImage(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        if (LinkMetadataHelper.extensionFromUrl(lower) == "svg") return true
        val path = lower.substringAfter("://").substringAfter('/', "").substringBefore('?')
        if (path.startsWith("profile_images/")) return true
        return path.split(nonWordRegex).any { it in nonContentImageWords }
    }

    private fun extractMetaTags(html: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        metaTagRegex.findAll(html).forEach { tagMatch ->
            val tag = tagMatch.value
            val key = extractAttribute(tag, "property") ?: extractAttribute(tag, "name") ?: return@forEach
            val content = extractAttribute(tag, "content") ?: return@forEach
            val lowerKey = key.lowercase(Locale.US)
            if (!result.containsKey(lowerKey) && content.isNotBlank()) {
                result[lowerKey] = content
            }
        }
        return result
    }

    private fun extractAttribute(tag: String, attrName: String): String? {
        val pattern = Regex("""\b$attrName\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)
        val match = pattern.find(tag) ?: return null
        return match.groupValues[1].ifEmpty { match.groupValues[2] }
    }

    private fun decodeUrlEscapes(raw: String): String =
        raw.trim()
            .replace("\\u002F", "/", ignoreCase = true)
            .replace("\\u0026", "&", ignoreCase = true)
            .replace("\\/", "/")
            .replace("&amp;", "&", ignoreCase = true)

    private fun decodeHtmlEntities(raw: String?): String? = raw
        ?.replace("&amp;", "&")
        ?.replace("&quot;", "\"")
        ?.replace("&#39;", "'")
        ?.replace("&apos;", "'")
        ?.replace("&ndash;", "–")
        ?.replace("&mdash;", "—")
        ?.replace("&lt;", "<")
        ?.replace("&gt;", ">")

    private fun resolveUrl(baseUrl: String, candidate: String): String? {
        val trimmed = candidate.trim()
        if (trimmed.isEmpty()) return null
        return runCatching {
            when {
                trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
                trimmed.startsWith("//") -> "${URI(baseUrl).scheme ?: "https"}:$trimmed"
                else -> URI(baseUrl).resolve(trimmed).toString()
            }
        }.getOrNull()
    }

    private fun isHttpUrl(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

    private fun hasMediaOrManifestExt(url: String): Boolean {
        val ext = LinkMetadataHelper.extensionFromUrl(url) ?: return false
        return ext in mediaOrManifestExtensions
    }

    private fun looksLikeHtmlPage(url: String): Boolean {
        val ext = LinkMetadataHelper.extensionFromUrl(url) ?: return false
        return ext == "html" || ext == "htm" || ext == "php" || ext == "aspx"
    }

    private fun looksLikeImageOrPreview(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return lower.contains("favicon") || lower.contains("sprite") || lower.contains("blank.mp4")
    }

    private fun isPlayableCandidate(url: String): Boolean {
        if (!isHttpUrl(url) || looksLikeHtmlPage(url)) return false
        val lower = url.lowercase(Locale.US)
        return hasMediaOrManifestExt(url) ||
            lower.contains("video") ||
            lower.contains("media") ||
            lower.contains("stream") ||
            lower.contains("cdninstagram") ||
            lower.contains("fbcdn") ||
            lower.contains("pinimg") ||
            lower.contains("tiktokcdn") ||
            lower.contains("twimg")
    }
}
