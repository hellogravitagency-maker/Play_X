package com.playx.player.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.playx.player.download.DetectedAsset
import com.playx.player.download.MediaAssetKind
import com.playx.player.download.PlaylistLinkDetector
import com.playx.player.ui.theme.Echo
import com.playx.player.ui.theme.EchoShapes
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.util.Locale

internal fun normalizeBrowserInput(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return "https://duckduckgo.com"
    val low = trimmed.lowercase(Locale.US)
    if (low.startsWith("http://") || low.startsWith("https://")) return trimmed
    if (!trimmed.any { it.isWhitespace() } && '.' in trimmed) {
        return "https://$trimmed"
    }
    val q = runCatching { URLEncoder.encode(trimmed, "UTF-8") }.getOrDefault(trimmed.replace(' ', '+'))
    return "https://duckduckgo.com/?q=$q"
}

private const val BROWSER_DOM_SNIFFER_JS = """
(function() {
  function report(items) {
    if (!items || !items.length) return;
    try {
      if (window.GxSniffer && window.GxSniffer.onAssetsJson) {
        window.GxSniffer.onAssetsJson(JSON.stringify({ items: items }), location.href);
      }
    } catch (_) {}
  }

  function inferKind(u) {
    if (!u || typeof u !== 'string') return null;
    var low = u.split('?')[0].split('#')[0].toLowerCase();
    if (/\.(mp4|mkv|webm|mov|m4v|avi|flv|ts|m3u8|mpd|3gp|ogv)$/.test(low)) return 'video';
    if (/\.(jpg|jpeg|png|webp|gif|avif|svg|bmp|ico|heic|tiff|jfif)$/.test(low)) return 'image';
    if (/\.(mp3|m4a|aac|opus|ogg|flac|wav|weba)$/.test(low)) return 'audio';
    if (/\.(pdf|zip|rar|7z|tar|gz|bz2|xz|tgz|apk|exe|msi|dmg|doc|docx|xls|xlsx|ppt|pptx|csv|json|xml|txt|epub|srt|vtt|torrent)$/.test(low)) return 'file';
    return null;
  }

  function absUrl(u) {
    try { return new URL(u, location.href).href; } catch (_) { return u; }
  }

  function scanNow() {
    var out = [];
    var seen = Object.create(null);
    function add(kind, url, title, w, h, src) {
      if (!url || typeof url !== 'string') return;
      var abs = absUrl(url);
      if (!/^https?:\/\//i.test(abs)) return;
      if (seen[abs]) return;
      seen[abs] = true;
      out.push({
        kind: kind,
        url: abs,
        title: (title || '').trim().slice(0, 140),
        width: w || 0,
        height: h || 0,
        source: src || 'DOM'
      });
    }

    document.querySelectorAll('video').forEach(function(v) {
      var u = v.currentSrc || v.src;
      if (u) add('video', u, document.title, v.videoWidth, v.videoHeight, 'DOM <video>');
      if (v.poster) add('image', v.poster, 'Video Poster', 0, 0, 'Video Poster');
      v.querySelectorAll('source').forEach(function(s) {
        if (s.src) add('video', s.src, document.title, v.videoWidth, v.videoHeight, 'DOM <source>');
      });
    });

    document.querySelectorAll('audio').forEach(function(a) {
      var u = a.currentSrc || a.src;
      if (u) add('audio', u, document.title, 0, 0, 'DOM <audio>');
      a.querySelectorAll('source').forEach(function(s) {
        if (s.src) add('audio', s.src, document.title, 0, 0, 'DOM <source>');
      });
    });

    document.querySelectorAll('img').forEach(function(img) {
      var w = img.naturalWidth || img.width || 0;
      var h = img.naturalHeight || img.height || 0;
      if ((w > 0 && w < 16) || (h > 0 && h < 16)) return;
      var u = img.currentSrc || img.src || img.getAttribute('data-src') || img.getAttribute('data-original');
      if (u) add('image', u, img.alt || img.title || '', w, h, 'DOM <img>');
    });

    document.querySelectorAll('picture source[srcset]').forEach(function(s) {
      var ss = (s.getAttribute('srcset') || '').split(',');
      var last = ss[ss.length - 1];
      if (last) {
        var u = last.trim().split(/\s+/)[0];
        if (u) add('image', u, '', 0, 0, 'DOM <picture>');
      }
    });

    document.querySelectorAll('a[href]').forEach(function(a) {
      var href = a.getAttribute('href');
      if (!href) return;
      var abs = absUrl(href);
      var k = inferKind(abs) || (a.hasAttribute('download') ? 'file' : null);
      if (k) {
        add(k, abs, a.getAttribute('download') || a.textContent || a.title || '', 0, 0, 'DOM Link');
      }
    });

    try {
      var allEls = document.querySelectorAll('[style*="background"]');
      for (var i = 0; i < Math.min(allEls.length, 60); i++) {
        var bg = getComputedStyle(allEls[i]).backgroundImage;
        if (bg && bg !== 'none') {
          var m = bg.match(/url\(["']?(https?:[^"')]+)["']?\)/i);
          if (m && m[1]) add('image', m[1], '', 0, 0, 'CSS');
        }
      }
    } catch (_) {}

    try {
      performance.getEntriesByType('resource').forEach(function(r) {
        var k = inferKind(r.name);
        if (k) add(k, r.name, '', 0, 0, 'Resource');
      });
    } catch (_) {}

    if (out.length) report(out.slice(0, 350));
  }

  if (!window.__gxSnifferInstalled) {
    window.__gxSnifferInstalled = true;
    var origFetch = window.fetch;
    if (origFetch) {
      window.fetch = function(input) {
        try {
          var u = typeof input === 'string' ? input : (input && input.url);
          var k = inferKind(u);
          if (k) report([{ kind: k, url: absUrl(u), title: '', width: 0, height: 0, source: 'fetch' }]);
        } catch (_) {}
        return origFetch.apply(this, arguments);
      };
    }
    var origOpen = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function(method, url) {
      try {
        var k = inferKind(url);
        if (k) report([{ kind: k, url: absUrl(url), title: '', width: 0, height: 0, source: 'XHR' }]);
      } catch (_) {}
      return origOpen.apply(this, arguments);
    };
  }
  scanNow();
})();
"""

internal fun parseBrowserAssetsJson(
    rawJson: String,
    pageUrl: String,
    cookieHeader: String?,
    userAgent: String
): List<DetectedAsset> {
    val root = runCatching { Json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
    val arr = runCatching { root["items"]?.jsonArray }.getOrNull() ?: return emptyList()
    val headers = buildMap {
        if (PlaylistLinkDetector.looksLikeHttpUrl(pageUrl)) put("Referer", pageUrl)
        if (!cookieHeader.isNullOrBlank()) put("Cookie", cookieHeader)
        if (userAgent.isNotBlank()) put("User-Agent", userAgent)
    }
    val out = mutableListOf<DetectedAsset>()
    arr.forEachIndexed { i, elem ->
        val obj = runCatching { elem.jsonObject }.getOrNull() ?: return@forEachIndexed
        val url = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (!PlaylistLinkDetector.looksLikeHttpUrl(url)) return@forEachIndexed
        val kindStr = obj["kind"]?.jsonPrimitive?.contentOrNull
        val kind = when (kindStr) {
            "video" -> MediaAssetKind.VIDEO
            "image" -> MediaAssetKind.IMAGE
            "audio" -> MediaAssetKind.AUDIO
            "file" -> MediaAssetKind.FILE
            else -> PlaylistLinkDetector.classifyAssetKind(url) ?: return@forEachIndexed
        }
        val ext = PlaylistLinkDetector.urlExtLower(url).ifBlank {
            when (kind) {
                MediaAssetKind.VIDEO -> "mp4"
                MediaAssetKind.IMAGE -> "jpg"
                MediaAssetKind.AUDIO -> "mp3"
                MediaAssetKind.FILE -> "bin"
            }
        }
        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank {
            url.substringAfterLast('/').substringBefore('?').substringBefore('#').ifBlank { kind.label }
        }
        val w = obj["width"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
        val h = obj["height"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
        val src = obj["source"]?.jsonPrimitive?.contentOrNull?.ifBlank { "Browser" } ?: "Browser"
        out += DetectedAsset(
            id = "br_${i}_${url.hashCode()}",
            kind = kind,
            title = title,
            url = url,
            ext = ext,
            width = w,
            height = h,
            thumbnailUrl = if (kind == MediaAssetKind.IMAGE) url else null,
            source = src,
            httpHeaders = headers,
            selected = true
        )
    }
    return out
}

private val BROWSER_QUICK_BOOKMARKS = listOf(
    "DuckDuckGo" to "https://duckduckgo.com",
    "YouTube" to "https://m.youtube.com",
    "Pinterest" to "https://www.pinterest.com",
    "Instagram" to "https://www.instagram.com",
    "Reddit" to "https://www.reddit.com",
    "Wikimedia" to "https://commons.wikimedia.org"
)

private fun configureBrowserWebView(
    webView: WebView,
    initialUrl: String,
    httpUserAgent: String,
    disallowParentTouchIntercept: Boolean,
    getCurrentUrl: () -> String,
    onLoadingChanged: (Boolean) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onTitleChanged: (String) -> Unit,
    onUrlChanged: (url: String, resetAssets: Boolean) -> Unit,
    onHistoryChanged: (canBack: Boolean, canFwd: Boolean) -> Unit,
    onAssetsCaptured: (List<DetectedAsset>) -> Unit,
    onDownloadAsset: (DetectedAsset) -> Unit
) {
    webView.apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        setBackgroundColor(android.graphics.Color.BLACK)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.loadsImagesAutomatically = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        if (httpUserAgent.isNotBlank() && !httpUserAgent.startsWith("GXPlayer")) {
            settings.userAgentString = httpUserAgent
        }
        val cachedUserAgent = settings.userAgentString.orEmpty()
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        if (disallowParentTouchIntercept) {
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                false
            }
        }

        addJavascriptInterface(
            object {
                @JavascriptInterface
                fun onAssetsJson(json: String, pageUrl: String) {
                    val cookie = runCatching { CookieManager.getInstance().getCookie(pageUrl) }.getOrNull()
                    val parsed = parseBrowserAssetsJson(json, pageUrl, cookie, cachedUserAgent)
                    if (parsed.isNotEmpty()) {
                        post { onAssetsCaptured(parsed) }
                    }
                }
            },
            "GxSniffer"
        )

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onProgressChanged(newProgress)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) onTitleChanged(title)
            }
        }

        webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                onLoadingChanged(true)
                if (!url.isNullOrBlank()) {
                    onUrlChanged(url, url != getCurrentUrl())
                }
                onHistoryChanged(view?.canGoBack() == true, view?.canGoForward() == true)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                onLoadingChanged(false)
                onHistoryChanged(view?.canGoBack() == true, view?.canGoForward() == true)
                if (!url.isNullOrBlank()) {
                    onUrlChanged(url, false)
                }
                view?.evaluateJavascript(BROWSER_DOM_SNIFFER_JS, null)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val u = request?.url?.toString().orEmpty()
                return !(u.startsWith("http://") || u.startsWith("https://"))
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val reqUrl = request?.url?.toString() ?: return null
                if (!PlaylistLinkDetector.looksLikeHttpUrl(reqUrl)) return null
                val kind = PlaylistLinkDetector.classifyAssetKind(reqUrl)
                if (kind != null) {
                    val cookie = runCatching { CookieManager.getInstance().getCookie(reqUrl) }.getOrNull()
                    val ref = request.requestHeaders?.get("Referer") ?: getCurrentUrl()
                    val ua = request.requestHeaders?.get("User-Agent") ?: httpUserAgent
                    val headers = buildMap {
                        if (PlaylistLinkDetector.looksLikeHttpUrl(ref)) put("Referer", ref)
                        if (!cookie.isNullOrBlank()) put("Cookie", cookie)
                        if (ua.isNotBlank()) put("User-Agent", ua)
                    }
                    val ext = PlaylistLinkDetector.urlExtLower(reqUrl).ifBlank {
                        when (kind) {
                            MediaAssetKind.VIDEO -> "mp4"
                            MediaAssetKind.IMAGE -> "jpg"
                            MediaAssetKind.AUDIO -> "mp3"
                            MediaAssetKind.FILE -> "bin"
                        }
                    }
                    val title = reqUrl.substringAfterLast('/').substringBefore('?').substringBefore('#')
                        .ifBlank { kind.label }
                    val captured = DetectedAsset(
                        id = "net_${reqUrl.hashCode()}",
                        kind = kind,
                        title = title,
                        url = reqUrl,
                        ext = ext,
                        thumbnailUrl = if (kind == MediaAssetKind.IMAGE) reqUrl else null,
                        source = "Network",
                        httpHeaders = headers
                    )
                    view?.post { onAssetsCaptured(listOf(captured)) }
                }
                return null
            }
        }

        setDownloadListener(
            DownloadListener { dlUrl, userAgent, contentDisposition, mimetype, _ ->
                if (PlaylistLinkDetector.looksLikeHttpUrl(dlUrl)) {
                    val kind = PlaylistLinkDetector.classifyAssetKind(dlUrl, mimetype)
                        ?: MediaAssetKind.FILE
                    val cookie = runCatching { CookieManager.getInstance().getCookie(dlUrl) }.getOrNull()
                    val headers = buildMap {
                        if (PlaylistLinkDetector.looksLikeHttpUrl(getCurrentUrl())) put("Referer", getCurrentUrl())
                        if (!cookie.isNullOrBlank()) put("Cookie", cookie)
                        if (!userAgent.isNullOrBlank()) put("User-Agent", userAgent)
                    }
                    val nameHint = contentDisposition
                        ?.substringAfter("filename=", "")
                        ?.trim('"', ' ', ';')
                        ?.takeIf { it.isNotBlank() }
                        ?: dlUrl.substringAfterLast('/').substringBefore('?').ifBlank { kind.label }
                    onDownloadAsset(
                        DetectedAsset(
                            id = "dl_${dlUrl.hashCode()}",
                            kind = kind,
                            title = nameHint,
                            url = dlUrl,
                            ext = PlaylistLinkDetector.urlExtLower(dlUrl).ifBlank { "bin" },
                            mimeType = mimetype,
                            source = "Browser Click",
                            httpHeaders = headers
                        )
                    )
                }
            }
        )

        loadUrl(initialUrl)
    }
}

private fun mergeCapturedAssets(target: MutableList<DetectedAsset>, incoming: List<DetectedAsset>) {
    for (item in incoming) {
        val existingIdx = target.indexOfFirst { it.url == item.url }
        if (existingIdx >= 0) {
            val cur = target[existingIdx]
            if ((cur.width == null && item.width != null) ||
                (cur.title.length < item.title.length && item.title.isNotBlank())
            ) {
                target[existingIdx] = cur.copy(
                    width = cur.width ?: item.width,
                    height = cur.height ?: item.height,
                    title = if (item.title.length > cur.title.length) item.title else cur.title
                )
            }
        } else if (target.size < 500) {
            target.add(item)
        }
    }
}

private fun displayHostForUrl(url: String): String =
    runCatching {
        android.net.Uri.parse(url).host?.removePrefix("www.")?.ifBlank { url } ?: url
    }.getOrDefault(url)

@Composable
private fun BrowserToolbarIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    badgeCount: Int = 0,
    onClick: () -> Unit
) {
    val echo = Echo.colors
    val tint = when {
        !enabled -> echo.textTertiary.copy(alpha = 0.45f)
        highlighted -> echo.accent
        else -> echo.textPrimary
    }
    Box(
        modifier = Modifier
            .size(GxTokens.Size.touchTargetAndroid)
            .clip(CircleShape)
            .semantics {
                role = Role.Button
                this.contentDescription = contentDescription
            }
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .size(22.dp)
                .alpha(if (enabled) 1f else 0.5f)
        )
        if (badgeCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 4.dp)
                    .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                    .clip(CircleShape)
                    .background(echo.accent)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (badgeCount > 99) "99+" else "$badgeCount",
                    style = Echo.type.caption2.copy(fontWeight = FontWeight.Bold),
                    color = echo.onAccent,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Full-page in-app browser with edge-to-edge WebView, compact omnibox, quick bookmarks drawer,
 * bottom navigation toolbar, and live captured media bottom sheet.
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DownloaderFullPageBrowser(
    initialUrl: String,
    httpUserAgent: String,
    onClose: () -> Unit,
    onDownloadAsset: (DetectedAsset) -> Unit,
    onStreamAsset: (url: String, title: String, headers: Map<String, String>) -> Unit,
    modifier: Modifier = Modifier
) {
    val echo = Echo.colors
    val focusManager = LocalFocusManager.current

    val startUrl = remember(initialUrl) {
        normalizeBrowserInput(initialUrl.ifBlank { "https://duckduckgo.com" })
    }
    var urlBarText by remember(startUrl) { mutableStateOf(startUrl) }
    var currentUrl by remember(startUrl) { mutableStateOf(startUrl) }
    var pageTitle by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    var urlFocused by remember { mutableStateOf(false) }
    var showBookmarksBar by remember { mutableStateOf(initialUrl.isBlank()) }
    var showMediaSheet by remember { mutableStateOf(false) }

    val capturedAssets = remember { mutableStateListOf<DetectedAsset>() }
    var assetFilter by remember { mutableStateOf<MediaAssetKind?>(null) }

    fun navigateTo(raw: String) {
        val target = normalizeBrowserInput(raw)
        urlBarText = target
        currentUrl = target
        capturedAssets.clear()
        showBookmarksBar = false
        focusManager.clearFocus()
        webViewRef?.loadUrl(target)
    }

    BackHandler {
        when {
            showMediaSheet -> showMediaSheet = false
            urlFocused -> {
                urlBarText = currentUrl
                focusManager.clearFocus()
            }
            canGoBack -> webViewRef?.goBack()
            else -> onClose()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { webViewRef?.destroy() }
            webViewRef = null
        }
    }

    val isSecure = currentUrl.startsWith("https://", ignoreCase = true)
    val barBg = if (echo.isDark) Color.Black else echo.bg
    val fieldBg = if (echo.isDark) Color(0xFF141418) else echo.fill
    val hairline = if (echo.isDark) Color(0x16FFFFFF) else echo.separator

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(barBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .testTag("downloader_browser_fullpage")
    ) {
        // Compact Top Omnibox Chrome
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            BrowserToolbarIconButton(
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Exit browser",
                onClick = onClose
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(CircleShape)
                    .background(fieldBg)
                    .border(
                        width = if (urlFocused) 1.dp else Echo.spacing.hairline,
                        color = if (urlFocused) echo.accent.copy(alpha = 0.6f) else hairline,
                        shape = CircleShape
                    )
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (isSecure) Icons.Outlined.Lock else Icons.Outlined.Public,
                    contentDescription = null,
                    tint = if (urlFocused) echo.accent else echo.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (urlBarText.isEmpty()) {
                        Text(
                            text = "Search or enter URL",
                            style = Echo.type.subhead,
                            color = echo.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = if (urlFocused) urlBarText else displayHostForUrl(currentUrl),
                        onValueChange = { urlBarText = it },
                        singleLine = true,
                        textStyle = Echo.type.subhead.copy(
                            color = echo.textPrimary,
                            fontWeight = if (urlFocused) FontWeight.Normal else FontWeight.Medium
                        ),
                        cursorBrush = SolidColor(echo.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { navigateTo(urlBarText) }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("browser_url_field")
                            .onFocusChanged { state ->
                                if (state.isFocused && !urlFocused) {
                                    urlBarText = currentUrl
                                }
                                urlFocused = state.isFocused
                            }
                    )
                }
                if (urlFocused && urlBarText.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(echo.textTertiary.copy(alpha = 0.25f))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "Clear address",
                                onClick = { urlBarText = "" }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Clear",
                            tint = echo.textPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            BrowserToolbarIconButton(
                icon = if (isLoading) Icons.Outlined.Close else Icons.Outlined.Refresh,
                contentDescription = if (isLoading) "Stop loading" else "Reload page",
                onClick = {
                    val wv = webViewRef
                    if (wv != null) {
                        if (isLoading) wv.stopLoading() else wv.reload()
                    }
                }
            )
        }

        // Loading progress bar directly under top bar
        if (isLoading) {
            LinearProgressIndicator(
                progress = { (loadProgress / 100f).coerceIn(0.05f, 1f) },
                color = echo.accent,
                trackColor = Color.Transparent,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            )
        } else {
            HorizontalDivider(thickness = Echo.spacing.hairline, color = hairline)
        }

        // Collapsible quick bookmarks strip (visible on start or toggled via bottom bar)
        AnimatedVisibility(
            visible = showBookmarksBar || urlFocused,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (echo.isDark) Color(0xFF0A0A0D) else echo.bgGrouped)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BROWSER_QUICK_BOOKMARKS.forEach { (label, siteUrl) ->
                    val isActiveSite = currentUrl.startsWith(siteUrl, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(CircleShape)
                            .background(if (isActiveSite) echo.accent else fieldBg)
                            .border(
                                Echo.spacing.hairline,
                                if (isActiveSite) Color.Transparent else hairline,
                                CircleShape
                            )
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "Open $label",
                                onClick = { navigateTo(siteUrl) }
                            )
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = Echo.type.footnote.copy(
                                fontWeight = if (isActiveSite) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (isActiveSite) echo.onAccent else echo.textPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Edge-to-edge full-height WebView canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color.Black)
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).also { wv ->
                        webViewRef = wv
                        configureBrowserWebView(
                            webView = wv,
                            initialUrl = currentUrl,
                            httpUserAgent = httpUserAgent,
                            disallowParentTouchIntercept = false,
                            getCurrentUrl = { currentUrl },
                            onLoadingChanged = { isLoading = it },
                            onProgressChanged = { loadProgress = it },
                            onTitleChanged = { pageTitle = it },
                            onUrlChanged = { url, resetAssets ->
                                if (resetAssets) capturedAssets.clear()
                                currentUrl = url
                                if (!urlFocused) urlBarText = url
                            },
                            onHistoryChanged = { back, fwd ->
                                canGoBack = back
                                canGoForward = fwd
                            },
                            onAssetsCaptured = { mergeCapturedAssets(capturedAssets, it) },
                            onDownloadAsset = onDownloadAsset
                        )
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            // Unobtrusive floating media capture pill
            androidx.compose.animation.AnimatedVisibility(
                visible = capturedAssets.isNotEmpty() && !showMediaSheet,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(CircleShape)
                        .background(if (echo.isDark) Color(0xEE18181D) else echo.surfaceRaised)
                        .border(Echo.spacing.hairline, if (echo.isDark) Color(0x28FFFFFF) else echo.separator, CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "View captured media",
                            onClick = { showMediaSheet = true }
                        )
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        tint = echo.accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "${capturedAssets.size} ${if (capturedAssets.size == 1) "item" else "items"} detected",
                        style = Echo.type.footnote.copy(fontWeight = FontWeight.SemiBold),
                        color = echo.textPrimary
                    )
                }
            }
        }

        // Sleek Bottom Browser Navigation Toolbar
        HorizontalDivider(thickness = Echo.spacing.hairline, color = hairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(barBg)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BrowserToolbarIconButton(
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Browser back",
                enabled = canGoBack,
                onClick = { webViewRef?.goBack() }
            )
            BrowserToolbarIconButton(
                icon = Icons.AutoMirrored.Outlined.ArrowForward,
                contentDescription = "Browser forward",
                enabled = canGoForward,
                onClick = { webViewRef?.goForward() }
            )
            BrowserToolbarIconButton(
                icon = Icons.Outlined.Search,
                contentDescription = "Scan page for videos, images, and files",
                onClick = {
                    webViewRef?.evaluateJavascript(BROWSER_DOM_SNIFFER_JS, null)
                    if (capturedAssets.isNotEmpty()) showMediaSheet = true
                }
            )
            BrowserToolbarIconButton(
                icon = Icons.Outlined.Download,
                contentDescription = "Open captured media (${capturedAssets.size})",
                highlighted = capturedAssets.isNotEmpty(),
                badgeCount = capturedAssets.size,
                onClick = { showMediaSheet = true }
            )
            BrowserToolbarIconButton(
                icon = Icons.Outlined.BookmarkBorder,
                contentDescription = "Toggle quick bookmarks",
                highlighted = showBookmarksBar,
                onClick = { showBookmarksBar = !showBookmarksBar }
            )
        }
    }

    if (showMediaSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMediaSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = if (echo.isDark) Color(0xFF111114) else echo.surface,
            contentColor = echo.textPrimary,
            shape = EchoShapes.sheetTop
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (pageTitle.isNotBlank()) {
                    Text(
                        text = pageTitle,
                        style = Echo.type.footnote,
                        color = echo.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (capturedAssets.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            tint = echo.textTertiary,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "No media detected on this page yet.",
                            style = Echo.type.subhead.copy(fontWeight = FontWeight.Medium),
                            color = echo.textPrimary
                        )
                        Text(
                            text = "Play a video, scroll images, or tap Scan Page to detect downloadable files.",
                            style = Echo.type.footnote,
                            color = echo.textSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        AccessibleMiniPill(
                            text = "Scan Page",
                            icon = Icons.Outlined.Search,
                            primary = true,
                            contentDescription = "Scan browser page for all videos, images, and files",
                            onClick = { webViewRef?.evaluateJavascript(BROWSER_DOM_SNIFFER_JS, null) }
                        )
                    }
                } else {
                    DetectedAssetsPanel(
                        heading = "Captured in Browser",
                        assets = capturedAssets,
                        selectedFilter = assetFilter,
                        onFilterChange = { assetFilter = it },
                        onToggleSelect = { idx, checked ->
                            if (idx in capturedAssets.indices) {
                                capturedAssets[idx] = capturedAssets[idx].copy(selected = checked)
                            }
                        },
                        onSelectAll = { matchingIndices, checked ->
                            matchingIndices.forEach { idx ->
                                if (idx in capturedAssets.indices) {
                                    capturedAssets[idx] = capturedAssets[idx].copy(selected = checked)
                                }
                            }
                        },
                        onDownloadAsset = { asset ->
                            onDownloadAsset(asset)
                        },
                        onStreamAsset = { u, t, headers ->
                            showMediaSheet = false
                            onStreamAsset(u, t, headers)
                        },
                        containerFill = if (echo.isDark) Color(0xFF19191E) else echo.bgGrouped
                    )
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloaderBrowserSection(
    initialUrl: String,
    httpUserAgent: String,
    nestedCardFill: androidx.compose.ui.graphics.Color,
    onDownloadAsset: (DetectedAsset) -> Unit,
    onStreamAsset: (url: String, title: String, headers: Map<String, String>) -> Unit,
    onExpandFullPage: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var urlBarText by remember(initialUrl) {
        mutableStateOf(initialUrl.ifBlank { "https://duckduckgo.com" })
    }
    var currentUrl by remember(initialUrl) {
        mutableStateOf(normalizeBrowserInput(initialUrl.ifBlank { "https://duckduckgo.com" }))
    }
    var pageTitle by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val capturedAssets = remember { mutableStateListOf<DetectedAsset>() }
    var assetFilter by remember { mutableStateOf<MediaAssetKind?>(null) }

    fun navigateTo(raw: String) {
        val target = normalizeBrowserInput(raw)
        urlBarText = target
        currentUrl = target
        capturedAssets.clear()
        webViewRef?.loadUrl(target)
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { webViewRef?.destroy() }
            webViewRef = null
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
    ) {
        // Browser URL Bar + Action Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
        ) {
            GravitTextField(
                value = urlBarText,
                onValueChange = { urlBarText = it },
                placeholder = "Website URL or search anything…",
                leadingIcon = Icons.Outlined.Public,
                fillColor = nestedCardFill,
                modifier = Modifier
                    .weight(1f)
                    .testTag("browser_url_field")
            )
            AccessibleMiniPill(
                text = "Go",
                primary = true,
                contentDescription = "Open website in browser",
                onClick = { navigateTo(urlBarText) }
            )
        }

        // Navigation & Scan strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
        ) {
            AccessibleMiniPill(
                text = "Back",
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                primary = false,
                contentDescription = "Browser back",
                onClick = { if (canGoBack) webViewRef?.goBack() }
            )
            AccessibleMiniPill(
                text = "Fwd",
                icon = Icons.AutoMirrored.Outlined.ArrowForward,
                primary = false,
                contentDescription = "Browser forward",
                onClick = { if (canGoForward) webViewRef?.goForward() }
            )
            AccessibleMiniPill(
                text = if (isLoading) "Stop" else "Reload",
                icon = if (isLoading) Icons.Outlined.Close else Icons.Outlined.Refresh,
                primary = false,
                contentDescription = if (isLoading) "Stop loading" else "Reload page",
                onClick = {
                    val wv = webViewRef
                    if (wv != null) {
                        if (isLoading) wv.stopLoading() else wv.reload()
                    }
                }
            )
            AccessibleMiniPill(
                text = "Scan Page",
                icon = Icons.Outlined.Search,
                primary = true,
                contentDescription = "Scan browser page for all videos, images, and files",
                onClick = { webViewRef?.evaluateJavascript(BROWSER_DOM_SNIFFER_JS, null) }
            )
            if (onExpandFullPage != null) {
                AccessibleMiniPill(
                    text = "Full Page",
                    icon = Icons.Outlined.OpenInFull,
                    primary = false,
                    contentDescription = "Open full-page browser",
                    onClick = { onExpandFullPage(currentUrl) }
                )
            }
        }

        // Quick bookmarks
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
        ) {
            BROWSER_QUICK_BOOKMARKS.forEach { (label, siteUrl) ->
                AccessibleMiniPill(
                    text = label,
                    primary = false,
                    contentDescription = "Open $label",
                    onClick = { navigateTo(siteUrl) }
                )
            }
        }

        if (isLoading) {
            LinearProgressIndicator(
                progress = { (loadProgress / 100f).coerceIn(0.05f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
            )
        }

        // Embedded WebView Surface
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp)
                .clip(RoundedCornerShape(GxTokens.Radius.card))
                .border(GxTokens.Spacing.hairline, GravitBorderSubtle.copy(alpha = 0.28f), RoundedCornerShape(GxTokens.Radius.card))
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).also { wv ->
                        webViewRef = wv
                        configureBrowserWebView(
                            webView = wv,
                            initialUrl = currentUrl,
                            httpUserAgent = httpUserAgent,
                            disallowParentTouchIntercept = true,
                            getCurrentUrl = { currentUrl },
                            onLoadingChanged = { isLoading = it },
                            onProgressChanged = { loadProgress = it },
                            onTitleChanged = { pageTitle = it },
                            onUrlChanged = { url, resetAssets ->
                                if (resetAssets) capturedAssets.clear()
                                currentUrl = url
                                urlBarText = url
                            },
                            onHistoryChanged = { back, fwd ->
                                canGoBack = back
                                canGoForward = fwd
                            },
                            onAssetsCaptured = { mergeCapturedAssets(capturedAssets, it) },
                            onDownloadAsset = onDownloadAsset
                        )
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (pageTitle.isNotBlank()) {
            Text(
                text = pageTitle,
                style = GxType.Caption,
                color = GravitTextSecondaryAccessible,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Captured Assets Panel inside Browser Mode
        if (capturedAssets.isEmpty()) {
            Text(
                text = "Browse any website above — videos, images, audio, and files loaded in the browser appear here automatically.",
                style = GxType.Caption,
                color = GravitTextSecondaryAccessible
            )
        } else {
            DetectedAssetsPanel(
                heading = "Captured in Browser",
                assets = capturedAssets,
                selectedFilter = assetFilter,
                onFilterChange = { assetFilter = it },
                onToggleSelect = { idx, checked ->
                    if (idx in capturedAssets.indices) {
                        capturedAssets[idx] = capturedAssets[idx].copy(selected = checked)
                    }
                },
                onSelectAll = { matchingIndices, checked ->
                    matchingIndices.forEach { idx ->
                        if (idx in capturedAssets.indices) {
                            capturedAssets[idx] = capturedAssets[idx].copy(selected = checked)
                        }
                    }
                },
                onDownloadAsset = onDownloadAsset,
                onStreamAsset = onStreamAsset,
                containerFill = nestedCardFill
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetectedAssetsPanel(
    heading: String,
    assets: List<DetectedAsset>,
    selectedFilter: MediaAssetKind?,
    onFilterChange: (MediaAssetKind?) -> Unit,
    onToggleSelect: (index: Int, checked: Boolean) -> Unit,
    onSelectAll: (matchingIndices: List<Int>, checked: Boolean) -> Unit,
    onDownloadAsset: (DetectedAsset) -> Unit,
    onStreamAsset: (url: String, title: String, headers: Map<String, String>) -> Unit,
    containerFill: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    val total = assets.size
    val vidCount = assets.count { it.kind == MediaAssetKind.VIDEO }
    val imgCount = assets.count { it.kind == MediaAssetKind.IMAGE }
    val audCount = assets.count { it.kind == MediaAssetKind.AUDIO }
    val fileCount = assets.count { it.kind == MediaAssetKind.FILE }

    val matchingIndices = assets.indices.filter { idx ->
        selectedFilter == null || assets[idx].kind == selectedFilter
    }
    val selectedCount = matchingIndices.count { assets[it].selected }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(GxTokens.Radius.card))
            .background(containerFill)
            .border(GxTokens.Spacing.hairline, GravitBorderSubtle.copy(alpha = 0.22f), RoundedCornerShape(GxTokens.Radius.card))
            .padding(GxTokens.Spacing.s10),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
    ) {
        Text(
            text = heading,
            style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
            color = GravitTextPrimary
        )

        // Category Filter Pills
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
        ) {
            listOf(
                null to "All ($total)",
                MediaAssetKind.VIDEO to "Videos ($vidCount)",
                MediaAssetKind.IMAGE to "Images ($imgCount)",
                MediaAssetKind.AUDIO to "Audio ($audCount)",
                MediaAssetKind.FILE to "Files ($fileCount)"
            ).forEach { (kind, label) ->
                AccessibleMiniPill(
                    text = label,
                    primary = selectedFilter == kind,
                    contentDescription = "Filter $label",
                    onClick = { onFilterChange(kind) }
                )
            }
        }

        // Batch Actions
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
        ) {
            AccessibleMiniPill(
                text = "All",
                primary = false,
                contentDescription = "Select all detected items",
                onClick = { onSelectAll(matchingIndices, true) }
            )
            AccessibleMiniPill(
                text = "None",
                primary = false,
                contentDescription = "Clear detected item selection",
                onClick = { onSelectAll(matchingIndices, false) }
            )
            if (selectedCount > 0) {
                AccessibleMiniPill(
                    text = "Download Selected ($selectedCount)",
                    icon = Icons.Outlined.Download,
                    primary = true,
                    contentDescription = "Download selected detected items",
                    onClick = {
                        matchingIndices.forEach { idx ->
                            if (assets[idx].selected) onDownloadAsset(assets[idx])
                        }
                    }
                )
            }
            if (matchingIndices.isNotEmpty()) {
                AccessibleMiniPill(
                    text = "Download All (${matchingIndices.size})",
                    icon = Icons.Outlined.Download,
                    primary = false,
                    contentDescription = "Download all detected items",
                    onClick = {
                        matchingIndices.forEach { idx -> onDownloadAsset(assets[idx]) }
                    }
                )
            }
        }

        matchingIndices.take(40).forEach { idx ->
            val asset = assets[idx]
            val icon = when (asset.kind) {
                MediaAssetKind.VIDEO -> Icons.Outlined.Movie
                MediaAssetKind.IMAGE -> Icons.Outlined.Image
                MediaAssetKind.AUDIO -> Icons.Outlined.AudioFile
                MediaAssetKind.FILE -> Icons.Outlined.Description
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                    .clickable { onToggleSelect(idx, !asset.selected) }
                    .padding(vertical = GxTokens.Spacing.s2),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
            ) {
                Checkbox(
                    checked = asset.selected,
                    onCheckedChange = { chk -> onToggleSelect(idx, chk) }
                )
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = GravitTextPrimary,
                    modifier = Modifier.size(GxTokens.Size.iconSmall)
                )
                Spacer(Modifier.width(GxTokens.Spacing.s4))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = asset.title,
                        style = GxType.Footnote.copy(fontWeight = FontWeight.Medium),
                        color = GravitTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val dim = if (asset.width != null && asset.height != null && asset.width > 0 && asset.height > 0) {
                        " · ${asset.width}×${asset.height}"
                    } else ""
                    Text(
                        text = "${asset.kind.label} · ${asset.ext.uppercase(Locale.US)}$dim · ${asset.source}",
                        style = GxType.Caption,
                        color = GravitTextSecondaryAccessible,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (asset.kind == MediaAssetKind.VIDEO || asset.kind == MediaAssetKind.AUDIO) {
                    Box(
                        modifier = Modifier
                            .size(GxTokens.Size.touchTargetAndroid)
                            .clip(CircleShape)
                            .semantics {
                                role = Role.Button
                                contentDescription = "Play ${asset.title}"
                            }
                            .clickable { onStreamAsset(asset.url, asset.title, asset.httpHeaders) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            tint = GravitTextPrimary,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(GxTokens.Size.touchTargetAndroid)
                        .clip(CircleShape)
                        .semantics {
                            role = Role.Button
                            contentDescription = "Download ${asset.title}"
                        }
                        .clickable { onDownloadAsset(asset) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        tint = GravitTextPrimary,
                        modifier = Modifier.size(GxTokens.Size.iconMedium)
                    )
                }
            }
        }
    }
}
