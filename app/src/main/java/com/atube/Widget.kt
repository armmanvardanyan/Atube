package com.atube

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import androidx.core.net.toUri
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import coil3.toBitmap
import kotlinx.coroutines.launch

/** The home-screen widget: the video to continue, and Search. Plain RemoteViews, so no widget library. */
class ContinueWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        val done = goAsync()
        App.scope.launch { try { updateWidget(ctx) } finally { done.finish() } }
    }
}

/**
 * Redraws the placed widgets (nothing to do without one): the newest unfinished video, its thumbnail and the time
 * left. With the app lock on, it shows no title or picture. A tap resumes the video; Search opens the search field.
 */
suspend fun updateWidget(ctx: Context) {
    val mgr = AppWidgetManager.getInstance(ctx)
    val ids = mgr.getAppWidgetIds(ComponentName(ctx, ContinueWidget::class.java))
    if (ids.isEmpty()) return
    val w = Watched.unfinished(1).firstOrNull()
    val locked = App.prefs.appLock
    fun open(i: Intent, code: Int) = PendingIntent.getActivity(ctx, code, i.setClass(ctx, Main::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val v = RemoteViews(ctx.packageName, R.layout.widget_continue)
    v.setOnClickPendingIntent(R.id.widget_search, open(Intent(ACTION_SEARCH), 1))
    if (w == null) {
        v.setTextViewText(R.id.widget_title, "Nothing to continue")
        v.setTextViewText(R.id.widget_left, "Videos you start show up here")
        v.setImageViewBitmap(R.id.widget_thumb, null)
        v.setOnClickPendingIntent(R.id.widget_root, open(Intent(Intent.ACTION_MAIN), 2))
    } else {
        v.setTextViewText(R.id.widget_title, if (locked) "Continue watching" else w.title)
        v.setTextViewText(R.id.widget_left, "${clock((w.durationMs - w.positionMs).coerceAtLeast(0) / 1000)} left")
        v.setImageViewBitmap(R.id.widget_thumb, if (locked) null else w.thumb?.let { thumbBitmap(ctx, it) })
        v.setOnClickPendingIntent(R.id.widget_root, open(Intent(Intent.ACTION_VIEW, w.url.toUri()), 2))
    }
    mgr.updateAppWidget(ids, v)
}

/** A small copy (RGB_565, about 260 KB), well under what a widget may hold. */
private suspend fun thumbBitmap(ctx: Context, url: String): Bitmap? = runCatching {
    val req = ImageRequest.Builder(ctx).data(url).size(480, 270).allowHardware(false).bitmapConfig(Bitmap.Config.RGB_565).build()
    (SingletonImageLoader.get(ctx).execute(req) as? SuccessResult)?.image?.toBitmap()
}.getOrNull()

/** The watch progress changed (Watched.save): redraw the widget, off the caller's way. */
fun widgetChanged() {
    App.scope.launch { runCatching { updateWidget(App.instance) } }
}
