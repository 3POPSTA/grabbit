package com.grabbit.downloader.data

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.grabbit.downloader.core.Core
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Some sites (X, Instagram, Imgur...) send an empty page and add their images with JavaScript.
 * This loads the public page off-screen and reads the images it really displayed.
 */
object RenderedPageImageFinder {

    private const val TIMEOUT_MS = 40_000L
    private const val POLL_MS = 750L
    private const val STABLE_POLLS = 3
    // The same browser the engine presents itself as (rust/src/links.rs)
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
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
        return {t:document.title,i:o,e:/^platform\.twitter\.com$/.test(location.hostname)&&!!document.querySelector('article')};})()"""

    /** A post on X that is on screen but shows no picture yet. After a few looks it is taken to have none. */
    private const val EMPTY_POST = "\"e\":true"
    private const val EMPTY_POLLS = 6

    // Each page takes a lot of memory, so links that need one take turns
    private val turn = Semaphore(1)

    /** Returns what the page reported, for the engine to read. */
    suspend fun find(context: Context, url: String): String? = turn.withPermit { render(context, url) }

    private suspend fun render(context: Context, url: String): String? = withContext(Dispatchers.Main) {
        var webView: WebView? = null
        var latest: String? = null
        try {
            val view = createWebView(context).also { webView = it }
            view.loadUrl(url)
            withTimeoutOrNull(TIMEOUT_MS) {
                var unchangedPolls = 0
                var emptyPolls = 0
                var latestImages = ""
                while (unchangedPolls < STABLE_POLLS) {
                    delay(POLL_MS)
                    val page = view.evaluate(COLLECT_IMAGES_JS) ?: continue
                    val images = Core.renderedImages(page)
                    if (images.isEmpty()) {
                        if (EMPTY_POST in page && ++emptyPolls >= EMPTY_POLLS) break
                        continue
                    }
                    unchangedPolls = if (images == latestImages) unchangedPolls + 1 else 0
                    latestImages = images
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
        settings.userAgentString = USER_AGENT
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
}
