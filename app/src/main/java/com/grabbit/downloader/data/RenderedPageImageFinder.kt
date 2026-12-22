package com.grabbit.downloader.data

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.coroutines.resume

data class RenderedPage(
    val title: String?,
    val images: List<ScrapedImageCandidate>,
)

/**
 * Some sites (X, Instagram, Imgur...) send an empty page and add their images with JavaScript.
 * This loads the public page off-screen and reads the images it really displayed.
 */
object RenderedPageImageFinder {

    private const val TIMEOUT_MS = 40_000L
    private const val POLL_MS = 750L
    private const val STABLE_POLLS = 3
    private const val VIEWPORT_WIDTH = 1080
    private const val VIEWPORT_HEIGHT = 2400

    // On Instagram, a linked image that does not lead back to this post is a suggestion or a profile photo
    private const val COLLECT_IMAGES_JS =
        """(function(){var o=[],q=/instagram\.com$/.test(location.hostname)&&(/\/(?:p|reel)\/[^\/]+/.exec(location.pathname)||[])[0];
        document.querySelectorAll('img').forEach(function(i){
        var u=i.currentSrc||i.src,a=i.closest('a[href]');
        if(q&&a&&a.href.indexOf(q+'/')<0)return;
        if(u&&u.indexOf('http')===0&&i.naturalWidth>=200&&i.naturalHeight>=200){
        o.push({u:u,w:i.naturalWidth,h:i.naturalHeight});}});
        return {t:document.title,i:o};})()"""

    private val xPostRegex = Regex("""^https?://(?:www\.|mobile\.)?(?:x|twitter)\.com/[^/]+/status/(\d+)""", RegexOption.IGNORE_CASE)
    private val instagramPostRegex = Regex("""^https?://(?:www\.)?instagram\.com/(?:[^/]+/)?(?:p|reel)/([^/?#]+)""", RegexOption.IGNORE_CASE)

    /** The public embed page of a post is lighter than the full page and holds just that post. */
    internal fun pageToRender(url: String): String {
        xPostRegex.find(url)?.let { return "https://platform.twitter.com/embed/Tweet.html?id=${it.groupValues[1]}" }
        instagramPostRegex.find(url)?.let { return "https://www.instagram.com/p/${it.groupValues[1]}/embed/captioned/" }
        return url
    }

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun find(context: Context, url: String): RenderedPage? = withContext(Dispatchers.Main) {
        var webView: WebView? = null
        var latest: RenderedPage? = null
        try {
            val view = createWebView(context).also { webView = it }
            view.loadUrl(pageToRender(url))
            withTimeoutOrNull(TIMEOUT_MS) {
                var unchangedPolls = 0
                while (unchangedPolls < STABLE_POLLS) {
                    delay(POLL_MS)
                    val page = parse(view.evaluate(COLLECT_IMAGES_JS)) ?: continue
                    if (page.images.isEmpty()) continue
                    unchangedPolls = if (page.images == latest?.images) unchangedPolls + 1 else 0
                    latest = page
                }
            }
            latest
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            latest // e.g. the device has no WebView installed
        } finally {
            webView?.stopLoading()
            webView?.destroy()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(context: Context): WebView = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mediaPlaybackRequiresUserGesture = true
        settings.userAgentString = LinkMetadataHelper.BROWSER_USER_AGENT
        webViewClient = object : WebViewClient() {
            // Stay on web pages; never let a page open another app
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme?.lowercase()
                return scheme != "http" && scheme != "https"
            }
        }
        // Lazy-loaded images only load inside a viewport with a real size
        measure(
            View.MeasureSpec.makeMeasureSpec(VIEWPORT_WIDTH, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(VIEWPORT_HEIGHT, View.MeasureSpec.EXACTLY),
        )
        layout(0, 0, VIEWPORT_WIDTH, VIEWPORT_HEIGHT)
    }

    private suspend fun WebView.evaluate(script: String): String? =
        suspendCancellableCoroutine { continuation ->
            evaluateJavascript(script) { value ->
                if (continuation.isActive) continuation.resume(value)
            }
        }

    internal fun parse(raw: String?): RenderedPage? = runCatching {
        val root = json.parseToJsonElement(raw.orEmpty()) as? JsonObject ?: return null
        val images = (root["i"] as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val url = obj["u"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            if (WebPageMediaScraper.looksLikeNonContentImage(url)) return@mapNotNull null
            ScrapedImageCandidate(
                url = url,
                width = obj["w"]?.jsonPrimitive?.intOrNull ?: 0,
                height = obj["h"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }
            .sortedByDescending { it.width }
            .distinctBy { if (it.url.contains("fbcdn.net/") || it.url.contains("cdninstagram.com/")) it.url.substringBefore('?').substringAfterLast('/') else it.url }
        RenderedPage(
            title = root["t"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }?.take(120),
            images = images,
        )
    }.getOrNull()
}
