// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.share

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.amruthwo.slackr.Prefs
import io.github.amruthwo.slackr.ui.SlackrTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

// Ported from AMBR's share/ (LinkResolver, RedditPage, SiteLogin): same author, GPL-3.0-or-later.

/** A link we already know how to fetch, plus nicer details than a bare stream URL would give. */
data class Resolved(val url: String, val title: String? = null, val thumbnail: String? = null, val uploader: String? = null)

/**
 * Turns app share links into the post URL yt-dlp understands (reddit.com/r/foo/s/AbC123 from the Reddit app's Share
 * becomes reddit.com/r/foo/comments/1xyz/title/), with the same browser identity and cookies as the in-app sign-in.
 */
object LinkResolver {
    private val URL_IN_TEXT = Regex("""https?://[^\s<>"']+""")

    /** The first link in shared text ("Look at this! https://…"). */
    fun firstUrl(text: String?): String? = text?.let { URL_IN_TEXT.find(it)?.value?.trimEnd('.', ',', ')', ']', '!') }

    /** The phone's real Chrome identity, minus the WebView markers that make some sites refuse their login page. */
    fun browserUserAgent(context: Context): String =
        runCatching {
            WebSettings.getDefaultUserAgent(context).replace("; wv", "").replace(Regex("""\s*Version/\d+(\.\d+)*"""), "")
        }.getOrDefault("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36")

    /** A WebView that presents itself as plain Chrome (user agent and client hints): Meta's sites need it to sign in. */
    fun disguise(webView: WebView) {
        val ua = browserUserAgent(webView.context)
        webView.settings.userAgentString = ua
        if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.USER_AGENT_METADATA)) {
            val major = Regex("""Chrome/(\d+)""").find(ua)?.groupValues?.get(1) ?: "130"
            val full = Regex("""Chrome/([\d.]+)""").find(ua)?.groupValues?.get(1) ?: "$major.0.0.0"
            val brands = listOf(
                androidx.webkit.UserAgentMetadata.BrandVersion.Builder().setBrand("Chromium").setMajorVersion(major).setFullVersion(full).build(),
                androidx.webkit.UserAgentMetadata.BrandVersion.Builder().setBrand("Google Chrome").setMajorVersion(major).setFullVersion(full).build(),
                androidx.webkit.UserAgentMetadata.BrandVersion.Builder().setBrand("Not?A_Brand").setMajorVersion("99").setFullVersion("99.0.0.0").build(),
            )
            val old = androidx.webkit.WebSettingsCompat.getUserAgentMetadata(webView.settings)
            androidx.webkit.WebSettingsCompat.setUserAgentMetadata(
                webView.settings,
                androidx.webkit.UserAgentMetadata.Builder(old).setBrandVersionList(brands).setFullVersion(full).build(),
            )
        }
    }

    suspend fun resolve(context: Context, url: String): String = withContext(Dispatchers.IO) {
        val needsResolving = Regex("""reddit\.com/r/[^/]+/s/|redd\.it/|reddit\.app\.link|vm\.tiktok\.com|vt\.tiktok\.com|t\.co/""").containsMatchIn(url)
        if (!needsResolving) return@withContext clean(url)
        val ua = browserUserAgent(context)
        var current = url
        repeat(6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 10_000; readTimeout = 10_000
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Accept", "text/html,application/xhtml+xml")
                CookieManager.getInstance().getCookie(current)?.let { setRequestProperty("Cookie", it) }
            }
            try {
                val location = conn.getHeaderField("Location")
                if (conn.responseCode in 300..399 && location != null) current = URL(URL(current), location).toString()
                else return@withContext clean(current)
            } catch (_: Exception) {
                return@withContext clean(current)
            } finally {
                conn.disconnect()
            }
        }
        clean(current)
    }

    /** Everything before yt-dlp: follow share links, and read Reddit videos straight off the page (its API is often blocked). */
    suspend fun prepare(context: Context, url: String, maxHeight: Int): Resolved {
        val resolved = resolve(context, url)
        if (RedditPage.isRedditPost(resolved)) RedditPage.extract(context, resolved, maxHeight)?.let { return it }
        return Resolved(resolved)
    }

    /** Drops tracking junk (?utm_…, share ids) that sometimes confuses extractors. */
    private fun clean(url: String): String = if ("reddit.com" in url || "redd.it" in url) url.substringBefore('?') else url
}

/**
 * Reddit blocks its JSON API (which yt-dlp uses) for many networks, but its web page still loads. So the post opens in
 * an invisible WebView, as a real browser would, and the video links Reddit embeds for its own player are read off it.
 */
object RedditPage {
    fun isRedditPost(url: String) = Regex("""reddit\.com/r/[^/]+/comments/|reddit\.com/comments/|v\.redd\.it/""").containsMatchIn(url)

    private const val JS = """
(function(){
  try {
    var out = {perms: []};
    var p = document.querySelector('shreddit-player-2, shreddit-player');
    if (p) {
      var pk = p.getAttribute('packaged-media-json');
      if (pk) {
        try {
          var j = JSON.parse(pk);
          ((j.playbackMp4s || {}).permutations || []).forEach(function(x){
            if (x.source && x.source.url) out.perms.push({url: x.source.url, h: (x.source.dimensions || {}).height || 0});
          });
        } catch (e) {}
      }
      out.src = p.getAttribute('src') || '';
      out.poster = p.getAttribute('poster') || '';
    }
    if (!out.src) {
      var m = document.documentElement.innerHTML.match(/https:\/\/v\.redd\.it\/[a-z0-9]+/i);
      if (m) out.src = m[0];
    }
    var og = document.querySelector('meta[property="og:title"]');
    out.title = og ? og.content : document.title;
    var oi = document.querySelector('meta[property="og:image"]');
    out.image = oi ? oi.content : out.poster;
    var sp = document.querySelector('shreddit-post');
    out.sub = sp ? (sp.getAttribute('subreddit-prefixed-name') || '') : '';
    return JSON.stringify(out);
  } catch (e) { return '{}'; }
})()
"""

    /** [maxHeight] 0 = best available. Null if the page had no video we could find. */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun extract(context: Context, postUrl: String, maxHeight: Int): Resolved? = withContext(Dispatchers.Main) {
        withTimeoutOrNull(25_000) {
            suspendCancellableCoroutine { cont ->
                val handler = Handler(Looper.getMainLooper())
                val wv = WebView(context.applicationContext)
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
                wv.settings.javaScriptEnabled = true
                wv.settings.domStorageEnabled = true
                LinkResolver.disguise(wv)
                wv.settings.mediaPlaybackRequiresUserGesture = true
                var tries = 0
                var finished = false
                fun done(r: Resolved?) {
                    if (finished) return
                    finished = true
                    handler.removeCallbacksAndMessages(null)
                    runCatching { wv.stopLoading(); wv.destroy() }
                    if (cont.isActive) cont.resume(r)
                }
                fun poll() {
                    wv.evaluateJavascript(JS) { raw ->
                        val r = runCatching { JSONObject(JSONTokener(raw).nextValue() as String) }.getOrNull()?.let { toResolved(it, maxHeight) }
                        when {
                            r != null -> done(r)
                            ++tries >= 16 -> done(null)
                            else -> handler.postDelayed(::poll, 700)
                        }
                    }
                }
                wv.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) { if (tries == 0) handler.postDelayed(::poll, 600) }
                }
                cont.invokeOnCancellation { handler.post { done(null) } }
                wv.loadUrl(postUrl)
            }
        }
    }

    private fun toResolved(j: JSONObject, maxHeight: Int): Resolved? {
        val perms = j.optJSONArray("perms")
        val mp4s = (0 until (perms?.length() ?: 0)).map { perms!!.getJSONObject(it) }.map { it.getString("url") to it.optInt("h") }
        val pick = mp4s.filter { maxHeight == 0 || it.second <= maxHeight }.maxByOrNull { it.second } ?: mp4s.minByOrNull { it.second }
        val vId = Regex("""v\.redd\.it/([a-z0-9]+)""", RegexOption.IGNORE_CASE).find(j.optString("src"))?.groupValues?.get(1)
        val media = pick?.first ?: vId?.let { "https://v.redd.it/$it/DASHPlaylist.mpd" } ?: return null
        return Resolved(
            url = media,
            title = j.optString("title").takeIf { it.isNotBlank() }?.removeSuffix(" : reddit")?.trim(),
            thumbnail = j.optString("image").takeIf { it.startsWith("http") },
            uploader = j.optString("sub").takeIf { it.isNotBlank() },
        )
    }
}

/** Sites people often need to be signed in to for yt-dlp to see their videos. */
enum class Site(val label: String, val loginUrl: String, val cookieUrls: List<String>, /** Only there while signed in. */ val authCookie: String) {
    Reddit("Reddit", "https://www.reddit.com/login/", listOf("https://www.reddit.com", "https://old.reddit.com"), "reddit_session"),
    Instagram("Instagram", "https://www.instagram.com/accounts/login/", listOf("https://www.instagram.com"), "sessionid"),
    X("X (Twitter)", "https://x.com/i/flow/login", listOf("https://x.com", "https://twitter.com"), "auth_token"),
    ;

    companion object {
        fun forUrl(url: String): Site? {
            val host = runCatching { android.net.Uri.parse(url).host.orEmpty() }.getOrDefault("").lowercase()
            return when {
                host.endsWith("reddit.com") || host.endsWith("redd.it") -> Reddit
                host.endsWith("instagram.com") -> Instagram
                host.endsWith("x.com") || host.endsWith("twitter.com") -> X
                else -> null
            }
        }
    }
}

/**
 * A cookies.txt (what yt-dlp's --cookies reads) in Slackr's private storage, written from the in-app browser's cookies
 * after you sign in. Only sites you're signed in to are written, and it never leaves the phone.
 */
object SiteCookies {
    fun file(context: Context) = File(context.filesDir, "cookies.txt")

    fun hasAny(context: Context) = file(context).let { it.exists() && it.readLines().any { l -> l.isNotBlank() && !l.startsWith("#") } }

    private fun cookiePairs(url: String): List<Pair<String, String>> =
        CookieManager.getInstance().getCookie(url)?.split(";")?.map { it.trim() }?.filter { '=' in it }
            ?.map { it.substringBefore('=') to it.substringAfter('=') }.orEmpty()

    fun isSignedIn(site: Site): Boolean = site.cookieUrls.any { url -> cookiePairs(url).any { (n, v) -> n == site.authCookie && v.isNotBlank() } }

    private fun cookieDomain(url: String) = "." + android.net.Uri.parse(url).host.orEmpty().removePrefix("www.").removePrefix("old.")

    /** Writes cookies for every signed-in site from the WebView's cookie store. */
    fun export(context: Context) {
        CookieManager.getInstance().flush()
        val farFuture = System.currentTimeMillis() / 1000 + 365L * 24 * 3600
        val lines = mutableListOf("# Netscape HTTP Cookie File", "# Written by Slackr from your in-app sign-ins. Never leaves this phone.")
        Site.entries.filter { isSignedIn(it) }.forEach { site ->
            val seen = mutableSetOf<String>()
            site.cookieUrls.forEach { url ->
                val domain = cookieDomain(url)
                cookiePairs(url).forEach { (name, value) ->
                    if (seen.add("$domain|$name")) lines += listOf(domain, "TRUE", "/", "TRUE", farFuture.toString(), name, value).joinToString("\t")
                }
            }
        }
        file(context).writeText(lines.joinToString("\n") + "\n")
    }

    /** Signs out by expiring every cookie for the site (Secure, and for each domain form, or the browser keeps them). */
    fun signOut(context: Context, site: Site) {
        val cm = CookieManager.getInstance()
        val gone = "Expires=Thu, 01 Jan 1970 00:00:00 GMT; Secure"
        site.cookieUrls.forEach { url ->
            val host = android.net.Uri.parse(url).host.orEmpty()
            val bare = host.removePrefix("www.").removePrefix("old.")
            cookiePairs(url).forEach { (name, _) ->
                cm.setCookie(url, "$name=; $gone")
                cm.setCookie(url, "$name=; $gone; Domain=$host")
                cm.setCookie(url, "$name=; $gone; Domain=.$bare")
            }
        }
        cm.flush()
        export(context)
    }

    /** Does this yt-dlp error mean "you need to sign in"? */
    fun isAuthError(message: String) = listOf(
        "authentication is required", "--cookies", "login required", "log in", "sign in to confirm", "private",
        "requested content is not available", "rate-limit reached",
    ).any { message.contains(it, ignoreCase = true) }
}

/** A plain in-app browser for signing in. Tap Done when you're signed in. */
class SiteLoginActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val site = runCatching { Site.valueOf(intent.getStringExtra(EXTRA_SITE)!!) }.getOrDefault(Site.Reddit)
        CookieManager.getInstance().setAcceptCookie(true)
        setContent {
            val mode by Prefs.themeMode.collectAsState()
            SlackrTheme(mode) {
                var progress by remember { mutableFloatStateOf(0f) }
                var webView by remember { mutableStateOf<WebView?>(null) }
                fun done() { SiteCookies.export(this); setResult(RESULT_OK); finish() }
                BackHandler { if (webView?.canGoBack() == true) webView?.goBack() else done() }
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
                        TopAppBar(
                            title = { Text("Sign in to ${site.label}") },
                            navigationIcon = { IconButton(onClick = { finish() }) { Icon(Icons.Rounded.Close, "Cancel") } },
                            actions = { Button(onClick = ::done) { Text("Done") } },
                        )
                        if (progress < 1f) LinearWavyProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    // Without this the WebView wraps its content, and full-height pages collapse to nothing.
                                    layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    LinkResolver.disguise(this)
                                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                    webViewClient = WebViewClient()
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView?, newProgress: Int) { progress = newProgress / 100f }
                                    }
                                    loadUrl(site.loginUrl)
                                    webView = this
                                }
                            },
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_SITE = "site"
        fun intent(context: Context, site: Site) = Intent(context, SiteLoginActivity::class.java).putExtra(EXTRA_SITE, site.name)
    }
}
