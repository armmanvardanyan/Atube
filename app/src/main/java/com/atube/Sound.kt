package com.atube

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding

/**
 * Sound tools on the player's audio session (the player menu's Sound page and Settings › Player & sound): the phone's
 * equalizer presets, a volume boost for weak speakers, and Stable volume, a gentle compressor that evens out loud and
 * quiet videos. Effects follow the session, so they keep working in the background, in PiP and in the car. A phone
 * or monitor without an effect just doesn't show its row.
 */
object Sound {
    private var session = 0
    private var eq: Equalizer? = null
    private var boost: LoudnessEnhancer? = null
    private var stable: DynamicsProcessing? = null

    /** The phone's own equalizer presets ("Rock", "Pop"…); empty without an equalizer. */
    var presets by mutableStateOf<List<String>>(emptyList()); private set
    var canBoost by mutableStateOf(false); private set
    var canStabilize by mutableStateOf(false); private set
    /** False until the player has an audio session (the first video). */
    var ready by mutableStateOf(false); private set

    fun attach(id: Int) {
        if (id <= 0 || id == session) return
        release()
        session = id
        fun <T> make(what: String, f: () -> T): T? = runCatching(f).onFailure { Log.w("Atube", "no $what on this device", it) }.getOrNull()
        eq = make("equalizer") { Equalizer(0, id) }
        boost = make("loudness enhancer") { LoudnessEnhancer(id) }
        stable = make("dynamics processing") { DynamicsProcessing(0, id, stableConfig()) }
        presets = eq?.let { e -> (0 until e.numberOfPresets).map { e.getPresetName(it.toShort()) } }.orEmpty()
        canBoost = boost != null
        canStabilize = stable != null
        ready = true
        apply()
    }

    /** Sets the effects from the settings (and drops the boost while Android Auto plays). */
    fun apply() {
        val p = App.prefs
        eq?.runCatching {
            val i = presets.indexOf(p.eqPreset)
            if (i >= 0) usePreset(i.toShort())
            enabled = i >= 0
        }
        boost?.runCatching {
            val mb = boostMb(p.boostDb, Playback.androidAuto)
            setTargetGain(mb)
            enabled = mb > 0
        }
        stable?.runCatching { enabled = p.stableVolume }
    }

    private fun release() {
        listOf(eq, boost, stable).forEach { runCatching { it?.release() } }
        eq = null; boost = null; stable = null
    }

    /**
     * One band over everything: above −30 dB it's squeezed 4:1, then lifted 10 dB, with a limiter just under full
     * scale so nothing clips. ponytail: tuned by ear on paper, not measured; adjust after listening on the phone.
     */
    private fun stableConfig(): DynamicsProcessing.Config {
        val c = DynamicsProcessing.Config.Builder(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, false, 0, true, 1, false, 0, true).build()
        c.setMbcAllChannelsTo(DynamicsProcessing.Mbc(true, true, 1).apply {
            setBand(0, DynamicsProcessing.MbcBand(true, 20_000f, 10f, 300f, 4f, -30f, 6f, -90f, 1f, 0f, 10f))
        })
        c.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, 10f, -1f, 0f))
        return c
    }
}

/** LoudnessEnhancer's gain in millibels: at most +10 dB, and none while Android Auto plays (the car has its own volume). */
fun boostMb(db: Int, car: Boolean) = if (car) 0 else db.coerceIn(0, 10) * 100

/** The sound tools' rows, in the player menu and in Settings; a missing effect hides its row. */
@Composable
fun SoundRows() {
    val p = App.prefs
    if (!Sound.ready) return Text(
        "The sound tools appear once a video has played.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (Sound.presets.isNotEmpty()) ChoiceRow("Equalizer", listOf("" to "Off") + Sound.presets.map { it to it }, p.eqPreset) { p.eqPreset = it; Sound.apply() }
    if (Sound.canBoost) ChoiceRow("Volume boost", listOf(0 to "Off", 3 to "+3 dB", 6 to "+6 dB", 10 to "+10 dB"), p.boostDb) { p.boostDb = it; Sound.apply() }
    if (Sound.canStabilize) SwitchRow("Stable volume", "Evens out loud and quiet parts, and one video against the next", p.stableVolume) { p.stableVolume = it; Sound.apply() }
}
