package com.grabbit.downloader.data

import java.net.URI
import java.util.Locale

object LinkMetadataHelper {

    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val urlRegex = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
    private val youtubeIdRegex = Regex("^[A-Za-z0-9_-]{6,20}$")
    private val ytDlpSpeedRegex = Regex("""at\s+([0-9]+(?:\.[0-9]+)?)\s*([KMG]i?B)/s""", RegexOption.IGNORE_CASE)
    private val audioExtensions = setOf("mp3", "m4a", "wav", "ogg", "flac", "aac", "opus")
    private val videoExtensions = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp")
    private val manifestExtensions = setOf("m3u8", "mpd", "ism")
    val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")

    private val platformHosts = listOf(
        "youtube.com" to "YouTube",
        "youtu.be" to "YouTube",
        "music.youtube.com" to "YouTube",
        "tiktok.com" to "TikTok",
        "vm.tiktok.com" to "TikTok",
        "vt.tiktok.com" to "TikTok",
        "instagram.com" to "Instagram",
        "instagr.am" to "Instagram",
        "ddinstagram.com" to "Instagram",
        "facebook.com" to "Facebook",
        "fb.watch" to "Facebook",
        "fb.com" to "Facebook",
        "twitter.com" to "X",
        "x.com" to "X",
        "t.co" to "X",
        "threads.net" to "Threads",
        "threads.com" to "Threads",
        "reddit.com" to "Reddit",
        "redd.it" to "Reddit",
        "v.redd.it" to "Reddit",
        "vimeo.com" to "Vimeo",
        "soundcloud.com" to "SoundCloud",
        "on.soundcloud.com" to "SoundCloud",
        "twitch.tv" to "Twitch",
        "clips.twitch.tv" to "Twitch",
        "dailymotion.com" to "Dailymotion",
        "dai.ly" to "Dailymotion",
        "pinterest.com" to "Pinterest",
        "pin.it" to "Pinterest",
        "bilibili.com" to "Bilibili",
        "b23.tv" to "Bilibili",
        "bandcamp.com" to "Bandcamp",
        "streamable.com" to "Streamable",
        "rumble.com" to "Rumble",
        "tumblr.com" to "Tumblr",
        "linkedin.com" to "LinkedIn",
        "lnkd.in" to "LinkedIn",
        "imgur.com" to "Imgur",
        "vk.com" to "VK",
        "vkvideo.ru" to "VK",
        "snapchat.com" to "Snapchat",
    )

    private val shortRedirectHosts = setOf(
        "pin.it",
        "vm.tiktok.com",
        "vt.tiktok.com",
        "fb.watch",
        "t.co",
        "bit.ly",
        "tinyurl.com",
        "lnkd.in",
        "redd.it",
        "on.soundcloud.com",
        "b23.tv",
        "dai.ly",
    )

    fun extractUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val match = urlRegex.find(rawText.trim())?.value ?: return null
        return match.trimEnd('.', ',', ';', '!', ')', ']')
    }

    fun normalizeLink(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""
        val extracted = extractUrl(trimmed)
        if (extracted != null) return extracted
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun isValidHttpUrl(rawInput: String): Boolean {
        val normalized = normalizeLink(rawInput)
        if (normalized.isBlank() || normalized.any { it.isWhitespace() }) return false
        return runCatching {
            val uri = URI(normalized)
            val scheme = uri.scheme?.lowercase(Locale.US)
            val host = uri.host?.lowercase(Locale.US)
            (scheme == "http" || scheme == "https") &&
                !host.isNullOrBlank() &&
                (host.contains('.') || host == "localhost")
        }.getOrDefault(false)
    }

    fun detectPlatformName(url: String): String {
        val host = runCatching { URI(normalizeLink(url)).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
        if (host.isEmpty()) return "Web"
        if (host.contains("pinterest.") || host == "pin.it" || host.endsWith(".pin.it")) return "Pinterest"
        return platformHosts.firstOrNull { (domain, _) ->
            host == domain || host.endsWith(".$domain")
        }?.second ?: "Web"
    }

    fun isShortOrShareRedirectUrl(url: String): Boolean {
        val uri = runCatching { URI(normalizeLink(url)) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.US).orEmpty()
        val path = uri.path?.lowercase(Locale.US).orEmpty()
        if (shortRedirectHosts.any { host == it || host.endsWith(".$it") }) return true
        return path.contains("/share/r/") ||
            path.contains("/share/v/") ||
            path.contains("/share/p/") ||
            path.contains("/share/reel/")
    }

    fun originReferer(url: String): String = runCatching {
        val uri = URI(normalizeLink(url))
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return@runCatching ""
        val host = uri.host ?: return@runCatching ""
        "$scheme://$host/"
    }.getOrDefault("")

    fun extensionFromMimeType(contentType: String?): String? {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        return when (mime) {
            "video/mp4", "video/mp2t" -> "mp4"
            "video/webm" -> "webm"
            "video/x-matroska" -> "mkv"
            "video/quicktime" -> "mov"
            "video/3gpp" -> "3gp"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/x-m4a", "audio/aac" -> "m4a"
            "audio/ogg" -> "ogg"
            "audio/opus" -> "opus"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/flac" -> "flac"
            "image/gif" -> "gif"
            "image/jpeg", "image/jpg", "image/pjpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/avif" -> "avif"
            "image/heic" -> "heic"
            "image/heif" -> "heif"
            "image/bmp", "image/x-ms-bmp" -> "bmp"
            else -> null
        }
    }

    fun parseYtDlpSpeedBytesPerSec(line: String): Long? {
        val match = ytDlpSpeedRegex.find(line) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = match.groupValues[2].lowercase(Locale.US)
        val multiplier = when (unit) {
            "kib" -> 1024.0
            "kb" -> 1000.0
            "mib" -> 1024.0 * 1024.0
            "mb" -> 1_000_000.0
            "gib" -> 1024.0 * 1024.0 * 1024.0
            "gb" -> 1_000_000_000.0
            else -> return null
        }
        return (value * multiplier).toLong().takeIf { it > 0L }
    }

    fun extractYouTubeVideoId(rawUrl: String): String? {
        val normalized = normalizeLink(rawUrl)
        if (normalized.isBlank()) return null
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        val host = uri.host?.lowercase(Locale.US).orEmpty()
        val candidate = when {
            host == "youtu.be" || host.endsWith(".youtu.be") ->
                uri.path?.trim('/')?.substringBefore('/')
            host == "youtube.com" || host.endsWith(".youtube.com") -> {
                val vParam = extractQueryParam(normalized, "v")
                if (!vParam.isNullOrBlank()) {
                    vParam
                } else {
                    val segments = uri.path?.trim('/')?.split('/')?.filter { it.isNotBlank() }.orEmpty()
                    if (segments.size >= 2 && segments[0].lowercase(Locale.US) in setOf("shorts", "embed", "live", "v")) {
                        segments[1]
                    } else {
                        null
                    }
                }
            }
            else -> null
        }
        return candidate?.takeIf { youtubeIdRegex.matches(it) }
    }

    fun deriveImmediateThumbnailUrl(rawUrl: String): String {
        val ytId = extractYouTubeVideoId(rawUrl) ?: return ""
        return "https://i.ytimg.com/vi/$ytId/mqdefault.jpg"
    }

    fun deriveFallbackThumbnailUrl(rawUrl: String): String {
        val ytId = extractYouTubeVideoId(rawUrl) ?: return ""
        return "https://i.ytimg.com/vi/$ytId/hqdefault.jpg"
    }

    fun isDirectMediaUrl(url: String): Boolean {
        val ext = extensionFromUrl(url) ?: return false
        return ext in audioExtensions || ext in videoExtensions || ext in imageExtensions
    }

    fun isAudioExtension(ext: String?): Boolean =
        ext != null && ext.lowercase(Locale.US) in audioExtensions

    fun isImageExtension(ext: String?): Boolean =
        ext != null && ext.lowercase(Locale.US) in imageExtensions

    fun imageMimeForExtension(ext: String?): String = when (ext?.lowercase(Locale.US)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "heic" -> "image/heic"
        "heif" -> "image/heif"
        "avif" -> "image/avif"
        else -> "image/*"
    }

    fun shouldUsePlatformExtractor(url: String, requestedCategory: MediaCategory): Boolean {
        val ext = extensionFromUrl(url)
        if (ext != null && ext in manifestExtensions) return true
        val platform = detectPlatformName(url)
        if (platform != "Web") return true
        if (!isDirectMediaUrl(url)) return true
        if (requestedCategory == MediaCategory.MUSIC && !isAudioExtension(ext)) return true
        return false
    }

    fun buildYtDlpFormatSelector(category: MediaCategory, quality: VideoQuality): String =
        buildYtDlpFormatSelector(
            category = category,
            maxShortSide = if (quality == VideoQuality.SMALLER_FILE) 480 else 1080,
        )

    fun buildYtDlpFormatSelector(
        category: MediaCategory,
        maxShortSide: Int? = null,
        formatId: String? = null,
        hasAudioTrack: Boolean = true,
        audioFormat: AudioOutputFormat = AudioOutputFormat.MP3_HIGH,
    ): String {
        if (category == MediaCategory.MUSIC) {
            return if (audioFormat == AudioOutputFormat.M4A_ORIGINAL) {
                "ba[ext=m4a]/ba[acodec^=mp4a]/ba/b"
            } else {
                "ba/b"
            }
        }
        val fallback = if (maxShortSide == null || maxShortSide <= 0) {
            "bv*[vcodec^=avc]+ba[acodec^=mp4a]/bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b"
        } else {
            val h = maxShortSide
            val portraitH = (h * 16) / 9 + 64
            listOf(
                "bv*[height<=$h][vcodec^=avc]+ba[acodec^=mp4a]",
                "bv*[width<=$h][height<=$portraitH][vcodec^=avc]+ba[acodec^=mp4a]",
                "bv*[height<=$h][ext=mp4]+ba[ext=m4a]",
                "bv*[width<=$h][height<=$portraitH][ext=mp4]+ba[ext=m4a]",
                "b[height<=$h][ext=mp4]",
                "b[width<=$h][height<=$portraitH][ext=mp4]",
                "bv*[height<=$h]+ba",
                "bv*[width<=$h][height<=$portraitH]+ba",
                "b[height<=$h]",
                "b[width<=$h]",
                "bv*+ba",
                "b",
            ).joinToString("/")
        }
        if (formatId.isNullOrBlank()) return fallback
        return if (hasAudioTrack) {
            "$formatId/$fallback"
        } else {
            "$formatId+ba[acodec^=mp4a]/$formatId+ba[ext=m4a]/$formatId+ba/$fallback"
        }
    }

    fun sanitizeFileName(title: String, fallback: String = "Saved Media"): String {
        val stripped = title
            .replace(Regex("""[\\/:*?"<>|\x00-\x1F]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trimEnd('.', ' ')
        return if (stripped.isBlank()) fallback else stripped.take(80)
    }

    fun extensionFromUrl(url: String): String? {
        val clean = url.substringBefore('#').substringBefore('?')
        val lastSegment = clean.substringAfterLast('/', "")
        if (!lastSegment.contains('.')) return null
        val ext = lastSegment.substringAfterLast('.', "").lowercase(Locale.US)
        return ext.takeIf { it.isNotEmpty() && it.length <= 5 }
    }

    fun inferCategory(url: String, contentType: String? = null): MediaCategory {
        val ct = contentType?.lowercase(Locale.US).orEmpty()
        if (ct.startsWith("audio/")) return MediaCategory.MUSIC
        if (ct.startsWith("video/")) return MediaCategory.VIDEO
        if (ct.startsWith("image/")) return MediaCategory.IMAGE

        val ext = extensionFromUrl(url)
        if (ext != null && ext in imageExtensions) return MediaCategory.IMAGE
        if (ext != null && ext in audioExtensions) return MediaCategory.MUSIC
        if (ext != null && ext in videoExtensions) return MediaCategory.VIDEO

        val lowerUrl = url.lowercase(Locale.US)
        if (lowerUrl.contains("music.youtube.com") || lowerUrl.contains("soundcloud.com") || lowerUrl.contains("bandcamp.com")) {
            return MediaCategory.MUSIC
        }

        return MediaCategory.VIDEO
    }

    fun deriveFriendlyTitle(url: String, preferredTitle: String? = null, contentDisposition: String? = null): String {
        if (!preferredTitle.isNullOrBlank()) return preferredTitle.trim()

        val cdFilename = extractFilenameFromContentDisposition(contentDisposition)
        if (!cdFilename.isNullOrBlank()) {
            val cleaned = cleanFileStem(cdFilename)
            if (cleaned.isNotBlank()) return cleaned
        }

        val withoutQuery = url.substringBefore('#').substringBefore('?')
        val segment = withoutQuery.substringAfterLast('/', "")
            .replace(Regex("""%[0-9A-Fa-f]{2}"""), " ")

        val queryTitle = extractQueryParam(url, "v")
            ?: extractQueryParam(url, "title")
            ?: extractQueryParam(url, "name")

        val rawCandidate = when {
            segment.isNotBlank() && segment != "watch" && segment != "download" -> segment
            !queryTitle.isNullOrBlank() -> queryTitle
            else -> ""
        }

        val cleaned = cleanFileStem(rawCandidate)
        return when {
            cleaned.isNotBlank() -> cleaned
            detectPlatformName(url) != "Web" -> "${detectPlatformName(url)} Media"
            else -> "Saved Video Clip"
        }
    }

    fun extractFilenameFromContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8Match = Regex("""filename\*\s*=\s*(?:UTF-8''|utf-8'')([^;]+)""").find(header)
        if (utf8Match != null) {
            return utf8Match.groupValues[1].trim().trim('"')
        }
        val plainMatch = Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE).find(header)
        return plainMatch?.groupValues?.get(1)?.trim()
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0.0 MB"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.1f GB", gb)
            mb >= 0.1 -> String.format(Locale.US, "%.1f MB", mb)
            else -> String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
        }
    }

    fun formatDuration(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        val mins = safe / 60
        val secs = safe % 60
        return String.format(Locale.US, "%d:%02d", mins, secs)
    }

    private fun extractQueryParam(url: String, key: String): String? {
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return null
        return query.split('&')
            .firstOrNull { it.startsWith("$key=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.replace('+', ' ')
    }

    private fun cleanFileStem(raw: String): String {
        val noExt = raw.replace(Regex("""\.[A-Za-z0-9]{2,5}$"""), "")
        val words = noExt
            .replace(Regex("""[_\-\.+]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (words.isEmpty()) return ""
        return words.split(' ').joinToString(" ") { word ->
            word.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
            }
        }.take(48)
    }
}
