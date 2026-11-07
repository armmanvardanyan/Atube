package com.atube

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import android.net.NetworkCapabilities
import android.net.Network
import android.net.ConnectivityManager
import android.content.Context
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.util.Locale
import java.util.concurrent.TimeUnit

const val BROWSER_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

/** googlevideo refuses a stream unless the User-Agent matches the client its URL was issued to (the `c=` parameter). */
private object StreamUserAgent : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val r = chain.request()
        val url = r.url.toString()
        val ua = when {
            YoutubeParsingHelper.isVisionOsStreamingUrl(url) -> YoutubeParsingHelper.getVisionOsUserAgent(null)
            YoutubeParsingHelper.isAndroidStreamingUrl(url) -> YoutubeParsingHelper.getAndroidUserAgent(null)
            YoutubeParsingHelper.isIosStreamingUrl(url) -> YoutubeParsingHelper.getIosUserAgent(null)
            else -> return chain.proceed(r)
        }
        return chain.proceed(r.newBuilder().header("User-Agent", ua).build())
    }
}

/**
 * One client for the extractor, the player, thumbnails, SponsorBlock and the signed-in calls.
 * It never carries cookies by itself: only Session adds them, and only to youtube.com's API.
 */
val http: OkHttpClient = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).addInterceptor(StreamUserAgent).build()

/** NewPipeExtractor's network access, through the shared client. */
/**
 * Set on a thread around NewPipe calls made as the account (comments, signed in): their requests to youtube.com's API
 * carry the session, and each answer is handed over too, for what only the account's pages hold (CommentTokens).
 */
val asAccount = ThreadLocal<((String) -> Unit)?>()

private object OkDownloader : Downloader() {
    override fun execute(request: Request): Response {
        val tap = asAccount.get()?.takeIf { request.url().startsWith("$YT_ORIGIN/youtubei/") }
        val body = request.dataToSend()?.toRequestBody() ?: if (request.httpMethod() == "POST") ByteArray(0).toRequestBody() else null
        val b = okhttp3.Request.Builder().url(request.url()).method(request.httpMethod(), body).header("User-Agent", BROWSER_UA)
        for ((k, vs) in request.headers()) {
            b.removeHeader(k)
            vs.forEach { b.addHeader(k, it) }
        }
        if (tap != null) kotlinx.coroutines.runBlocking { Session.accountHeaders() }?.forEach { (k, v) -> b.header(k, v) } // a NewPipe thread, never Main
        http.newCall(b.build()).execute().use { r ->
            if (r.code == 429) throw ReCaptchaException("YouTube is rate-limiting this network. Try again later.", request.url())
            val text = r.body?.string()
            if (tap != null && r.isSuccessful && text != null) tap(text)
            return Response(r.code, r.message, r.headers.toMultimap(), text, r.request.url.toString())
        }
    }
}

fun initExtractor(locale: Locale = Locale.getDefault()) =
    NewPipe.init(OkDownloader, Localization.fromLocale(locale), ContentCountry(locale.country.ifEmpty { "US" }))

/**
 * Whether the phone has a network now: the default network's INTERNET capability (VALIDATED would be too strict:
 * some hotspots never validate). App starts watching it; lists retry and the shell shows "Offline" from it.
 */
object Connectivity {
    var online by mutableStateOf(true); private set

    fun watch(ctx: Context) {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        online = cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { online = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
            override fun onLost(network: Network) { online = false }
        })
    }
}
