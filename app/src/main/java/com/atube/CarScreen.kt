package com.atube

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * The video on the car's screen, as an Android Auto parked app (phones on Android 15+). Android Auto lists it as
 * "Atube video", opens it only while parked and closes it as soon as the car moves; the sound goes on (Playback.carScreen).
 * Android Auto takes only games as parked apps for now, hence appCategory="game" in the manifest; sideloaded, it
 * also needs "Unknown sources" in Android Auto's developer settings (like the media app).
 */
class CarScreenActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AtubeTheme(car = true) { CarScreen() } }
    }

    override fun onStart() {
        super.onStart()
        Playback.carScreen = true
    }

    override fun onStop() {
        Playback.carScreen = false
        super.onStop()
    }
}

/** The playing video, full screen; a tap shows big controls for 5 s. With nothing open: the last video to continue. */
@Composable
private fun CarScreen() {
    val p = Playback
    var shown by remember { mutableStateOf(true) }
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            pos = p.player.currentPosition
            delay(500)
        }
    }
    LaunchedEffect(shown, p.isPlaying) {
        if (shown && p.isPlaying) {
            delay(5000)
            shown = false
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, null) { shown = !shown },
        contentAlignment = Alignment.Center,
    ) {
        if (!p.active) return@Box Idle()
        Video("fit")
        p.error?.let { Text(it, Modifier.padding(32.dp), color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium) }
        if (shown) Controls(pos)
    }
}

@Composable
private fun Idle() {
    Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Nothing is playing", color = Color.White, style = MaterialTheme.typography.headlineSmall)
        Text("Pick a video in Atube's media screen or on your phone.", color = Color.White.copy(alpha = .7f), textAlign = TextAlign.Center)
        Watched.last()?.let { w ->
            Button({ Playback.open(w.url) }, Modifier.widthIn(max = 480.dp)) { Text("Continue: ${w.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun Controls(pos: Long) {
    val p = Playback
    val player = p.player
    val dur = player.duration.coerceAtLeast(0)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f))) {
        Column(Modifier.align(Alignment.TopStart).padding(24.dp)) {
            Text(p.current?.name ?: p.preview?.name ?: p.local?.name.orEmpty(), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
            (p.current?.uploaderName ?: p.preview?.uploaderName)?.let { Text(it, color = Color.White.copy(alpha = .7f), maxLines = 1) }
        }
        // Car screens want big targets (76 dp, Android for Cars guidelines).
        Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassIcon(R.drawable.ic_skip_previous, "Previous video", 76.dp) { p.previous() }
            GlassIcon(R.drawable.ic_replay_10, "Back 10 seconds", 76.dp) { player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)) }
            GlassIcon(if (p.isPlaying) R.drawable.ic_pause_fill else R.drawable.ic_play_arrow_fill, if (p.isPlaying) "Pause" else "Play", 96.dp) {
                if (player.isPlaying) player.pause() else player.play()
            }
            GlassIcon(R.drawable.ic_forward_10, "Forward 10 seconds", 76.dp) { player.seekTo(player.currentPosition + 10_000) }
            GlassIcon(R.drawable.ic_skip_next, "Next video", 76.dp) { p.next() }
        }
        if (dur > 0) Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
            Text("${clock(pos / 1000)} / ${clock(dur / 1000)}", color = Color.White, style = MaterialTheme.typography.labelLarge.merge(Tabular))
            SeekBar(pos, dur, player.bufferedPosition, p.segments, p.chapters, onScrub = { _, _ -> }, onSeek = { player.seekTo(it) })
        }
    }
}
