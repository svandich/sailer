package cl.erz.sailer.site

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.net.URI

/** What the site's pages report to others about whoever reads them. None of it leaves the app. */
object Trackers {

    // These and their subdomains. Only what watches people: the sign-in's bot
    // check and the libraries some pages draw their charts with have to load.
    private val HOSTS = setOf(
        // Google Analytics (on every page of the site) and ads.
        "google-analytics.com", "analytics.google.com", "googletagmanager.com", "doubleclick.net",
        "googlesyndication.com", "googleadservices.com",
        // Fonts: the text shows in one of the phone's.
        "fonts.googleapis.com", "fonts.gstatic.com",
        // Firebase, for notifications a WebView can't show.
        "firebaseinstallations.googleapis.com", "fcmregistrations.googleapis.com", "firebaselogging.googleapis.com",
        // Not seen on the site so far.
        "connect.facebook.net", "hotjar.com", "clarity.ms", "cloudflareinsights.com",
    )

    // The site's count of who's online: gets the name and session of whoever opens a page.
    private const val PRESENCE_HOST = "proxy.ucampus.cl"
    private const val PRESENCE_PORT = 51102

    private val COOKIE = Regex("^(_ga|_gid|_gat|_gcl)")
    private const val SITE = "https://www.u-cursos.cl/"

    // Gives the site a socket that does nothing for its count, and real ones for
    // the rest (comments refresh with one). Blocking only the requests would
    // have it retrying for as long as the page is open.
    private const val NO_PRESENCE_JS = """
        (function() {
            var io;
            try {
                Object.defineProperty(window, 'io', { configurable: true, get: function() { return io; }, set: function(value) {
                    io = value;
                    if (!value || !value.connect) return;
                    var connect = value.connect;
                    value.connect = function(url) {
                        if (String(url).indexOf('https://$PRESENCE_HOST:$PRESENCE_PORT') !== 0) return connect.apply(this, arguments);
                        var nothing = function() {};
                        return { on: nothing, emit: nothing, disconnect: nothing };
                    };
                } });
            } catch (e) {}
        })();
    """

    fun isBlocked(url: String): Boolean {
        val uri = runCatching { URI(url.substringBefore('?').substringBefore('#')) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        return HOSTS.any { host == it || host.endsWith(".$it") } || isPresence(url)
    }

    private fun isPresence(url: String) = url.startsWith("https://$PRESENCE_HOST:$PRESENCE_PORT/")

    /** Before [webView] loads anything. */
    fun keepOut(webView: WebView, origins: Set<String>) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(webView, NO_PRESENCE_JS, origins)
        }
        forget()
    }

    /** Analytics' cookies from before they were blocked: they'd still go to the site with every request. */
    private fun forget() {
        val cookies = CookieManager.getInstance()
        cookies.getCookie(SITE).orEmpty().split(';').map { it.substringBefore('=').trim() }.filter(COOKIE::containsMatchIn).forEach { name ->
            cookies.setCookie(SITE, "$name=; Domain=u-cursos.cl; Path=/; Max-Age=0")
            cookies.setCookie(SITE, "$name=; Path=/; Max-Age=0")
        }
    }

    /** The client for every WebView in the app. [allowsPresence]: leaves the site's socket alone, where it might be for something else. */
    open class Client(private val allowsPresence: Boolean = false) : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url.toString()
            if (!isBlocked(url) || (allowsPresence && isPresence(url))) return null
            return WebResourceResponse("text/plain", "utf-8", "".byteInputStream())
        }
    }
}
