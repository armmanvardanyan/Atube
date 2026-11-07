package com.atube

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch

private val YT_HOSTS = setOf("www.youtube.com", "m.youtube.com", "youtube.com")

/**
 * Google's own sign-in page in a WebView: the password goes only to Google, and Atube never reads the form.
 * Once Google sends the page back to youtube.com with a session, the screen closes and Session uses that
 * session's cookies, which stay in the WebView's app-private store. If Google refuses to sign in here,
 * its own message is shown; Atube does not try to get around it.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SignInScreen(padding: PaddingValues, onDone: (signedIn: Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var progress by remember { mutableIntStateOf(0) }
    var done by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WebView?>(null) }
    // The history index of the first page the user saw: Google's own redirects before it must not trap Back.
    var first by remember { mutableIntStateOf(-1) }
    // Back steps back through the pages the user moved through (password → email), then cancels.
    BackHandler {
        val w = web
        if (w != null && first >= 0 && w.copyBackForwardList().currentIndex > first) w.goBack() else onDone(false)
    }

    fun check(url: String?) {
        if (done || Uri.parse(url ?: return).host !in YT_HOSTS) return
        if ("SAPISID=" !in CookieManager.getInstance().getCookie(YT_ORIGIN).orEmpty()) return
        done = true
        scope.launch {
            Session.onSignedIn()
            onDone(true)
        }
    }

    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        if (progress < 100) LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth())
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) = check(url)
                        override fun onPageFinished(view: WebView, url: String?) {
                            if (first < 0) first = view.copyBackForwardList().currentIndex
                            check(url)
                        }
                    }
                    loadUrl(SIGN_IN_URL)
                    web = this
                }
            },
            modifier = Modifier.fillMaxWidth().weight(1f),
            onRelease = { it.destroy() },
        )
    }
}
