package com.atube

import kotlinx.coroutines.launch
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import kotlinx.coroutines.MainScope

class App : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        I18n.use(this, prefs.lang)
        initExtractor()
        Tv.on = isTv(this) || BuildConfig.DEBUG && prefs.forceTv
        Session.init(this)
        subs = Subs(filesDir)
        Watched.init(filesDir)
        Local.init(filesDir)
        ForYou.init(filesDir)
        Connectivity.watch(this)
        Sync.init(this)
        scope.launch { Saved.refresh(this@App) }
        Secrets.init()
        AppLock.start(this) // a fresh start is locked when the app lock is on
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Downloads"), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_NEW, tr("New videos"), NotificationManager.IMPORTANCE_DEFAULT))
        Playback.init(this)
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)) CarState.start(this)
        val pm = getSystemService(PowerManager::class.java)
        Power.saver = pm.isPowerSaveMode
        Motion.reduced = !android.animation.ValueAnimator.areAnimatorsEnabled()
        val saver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { Power.saver = pm.isPowerSaveMode }
        }
        ContextCompat.registerReceiver(this, saver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        scheduleNewVideos(this)
        scheduleOfflineMix(this)
    }

    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
        .crossfade(200)
        .build()

    companion object {
        const val CHANNEL = "downloads"
        val scope = MainScope()
        lateinit var instance: App
        lateinit var prefs: Prefs
        lateinit var subs: Subs
    }
}
