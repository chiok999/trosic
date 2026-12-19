package app.trosic.ui

import androidx.core.net.toUri
import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import app.trosic.core.deezer.arlFromInput
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Deezer's own login page, in a throwaway browser, watching for the session cookie.
 *
 * This is the sign-in the reference app actually offers, and it is the one that matters: nobody
 * is expected to know what an ARL is. You tap **Sign in with Deezer**, log in on Deezer's page
 * exactly as you would in a browser, and the app notices the moment the session exists. The
 * credential is captured on the way past; the user never types it, reads it or copies it.
 *
 * How it works: Deezer sets `arl` on `deezer.com` once the login completes, so the poll reads the
 * WebView's cookie jar every 300 ms and hands the first valid ARL back. The same parser the
 * manual path uses does the extraction, which means one definition of what an ARL looks like
 * rather than two that can drift.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun DeezerBrowserSignIn(onArl: (String) -> Unit, onCancel: () -> Unit) {
    val cookieManager = remember { CookieManager.getInstance() }
    val active = remember { AtomicBoolean(true) }
    var cookiesCleared by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Preparing a clean sign-in session…") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    // The reference reloads the login URL exactly once when a page on Deezer's domain arrives
    // without the proof cookie, recovering a skipped sign-in hand-off. Once, not in a loop: a
    // login page that reloads itself forever is worse than one that waits.
    val reloaded = remember { mutableStateOf(false) }

    LaunchedEffect(cookieManager) {
        cookieManager.setAcceptCookie(true)
        // Android's cookie jar is process-wide and this removal is asynchronous. Do not create or
        // navigate the WebView, or poll for an ARL, until its completion callback has fired.
        awaitOneShotCallback { completed ->
            cookieManager.removeAllCookies { completed() }
        }
        if (active.get()) {
            status = "Opening secure sign-in…"
            cookiesCleared = true
        }
    }

    LaunchedEffect(cookiesCleared) {
        if (!cookiesCleared) return@LaunchedEffect
        while (active.get()) {
            delay(POLL_INTERVAL_MS)
            if (!active.get()) return@LaunchedEffect
            val header = cookieManager.getCookie(SIGN_IN_URL)
            val found = header?.let { arlFromInput(it) } ?: continue

            // Remove the credential from Android's shared jar before handing it to the app. If
            // the user cancels while removal is pending, this effect is cancelled and no late ARL
            // callback can sign them in behind their back.
            awaitOneShotCallback { completed ->
                cookieManager.removeAllCookies { completed() }
            }
            if (!active.get()) return@LaunchedEffect
            onArl(found)
            return@LaunchedEffect
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            active.set(false)
            // A WebView holds a renderer; letting the garbage collector find it leaks one per
            // cancelled sign-in.
            webView?.destroy()
            webView = null
        }
    }

    // Deezer's sign-in is a multi-page flow, so back should walk it back. Without this, the system
    // back gesture finished the activity mid-login: the user lost the page they were on and, if
    // they had already authenticated, the callback with it.
    BackHandler(enabled = webView?.canGoBack() == true) {
        webView?.goBack()
    }

    // A full-screen WebView surface, so it is the screen's job to stay out of the system bars.
    //
    // Before this the 48 dp header sat at y=0 with no inset: on a notched phone the Cancel button
    // drew under the clock, and the WebView ran under the gesture bar so Deezer's own Log-in button
    // landed in the gesture zone. `safeDrawing` covers all three - status bar, cutout, navigation
    // bar - for the whole column, which also keeps the WebView inside them.
    Column(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onCancel) {
                Icon(IconClose, contentDescription = "Cancel sign-in")
            }
            Text(
                text = status,
                style = TrosicType.settingSub,
                color = T.c.t1,
                modifier = Modifier.padding(start = Spacing.sm),
            )
        }

        if (cookiesCleared) AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    // Deezer's login is a scripted page; without these it renders a blank shell
                    // and the cookie never appears.
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    cookieManager.setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                            status = "Sign in to your account"
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            val host = url?.let { it.toUri().host } ?: return
                            if (!isDeezerHost(host)) return
                            val hasArl = cookieManager.getCookie(SIGN_IN_URL)
                                ?.let { arlFromInput(it) } != null
                            if (!hasArl && !reloaded.value) {
                                // Landed on Deezer without a session - usually a hand-off that
                                // did not complete. One retry, then leave it alone.
                                reloaded.value = true
                                view.loadUrl(SIGN_IN_URL)
                            }
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean {
                            val url = request.url
                            val host = url.host
                            // Only allow navigation within Deezer's own domains. A gateway or a
                            // compromised page must not be able to drive this WebView to an
                            // arbitrary URL while a session cookie is present.
                            if (!isDeezerHost(host) || url.scheme != "https") {
                                return true // block navigation outside Deezer
                            }
                            return false
                        }
                    }
                    loadUrl(SIGN_IN_URL)
                }.also { webView = it }
            },
        )
    }
}

/** The reference polls every 300 ms; faster is noise, slower feels unresponsive after login. */
private const val POLL_INTERVAL_MS = 300L

/** Waits for asynchronous platform callbacks without allowing a late callback to resume twice. */
private suspend fun awaitOneShotCallback(register: ((() -> Unit) -> Unit)) {
    suspendCancellableCoroutine { continuation ->
        val resumed = AtomicBoolean(false)
        register {
            if (resumed.compareAndSet(false, true) && continuation.isActive) continuation.resume(Unit)
        }
    }
}

private const val SIGN_IN_URL = "https://www.deezer.com/login"

/** `deezer.com` and its subdomains, but not `evil-deezer.com`. */
private fun isDeezerHost(host: String?): Boolean {
    return host == "deezer.com" || host?.endsWith(".deezer.com") == true
}
