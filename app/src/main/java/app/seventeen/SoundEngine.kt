package app.seventeen

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** The short finishing sounds and the tick, made the same way as on the website. */
object Chimes {
    val LIST = listOf(
        Triple("glass", "Glass", "Four soft rising notes"), Triple("bell", "Bell", "Two warm strikes"), Triple("drops", "Drops", "Quick, light, playful"),
        Triple("pulse", "Pulse", "Three slow, low swells"), Triple("off", "Silent", "No sound, just the message")
    )
    private const val SR = 22050

    private class Mix(secs: Double) {
        val buf = FloatArray((secs * SR).toInt() + SR / 2)
        fun tone(f: Double, at: Double, dur: Double, gain: Double, tri: Boolean = false, attack: Double = 0.01) {
            val s0 = (at * SR).toInt(); val n = (dur * SR).toInt()
            for (i in 0 until n) {
                val t = i.toDouble() / SR
                val ph = 2 * PI * f * t
                val w = if (tri) (2 / PI) * Math.asin(sin(ph)) else sin(ph)
                val env = (if (t < attack) t / attack else 1.0) * exp(-4.6 * t / dur)
                val k = s0 + i
                if (k < buf.size) buf[k] += (w * env * gain).toFloat()
            }
        }
    }

    private fun play(m: Mix) {
        Thread {
            try {
                val pcm = ShortArray(m.buf.size) { (m.buf[it].coerceIn(-1f, 1f) * 32000).toInt().toShort() }
                val tr = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(pcm.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
                tr.write(pcm, 0, pcm.size); tr.play()
                Thread.sleep((pcm.size * 1000L / SR) + 300); tr.release()
            } catch (e: Exception) { }
        }.start()
    }

    fun timer(id: String) {
        when (id) {
            "glass" -> { val m = Mix(3.8); listOf(523.25, 659.25, 783.99, 1046.5).forEachIndexed { i, f -> m.tone(f, i * 0.42, 1.5, 0.11); m.tone(f * 2, i * 0.42, 0.9, 0.03) }; play(m) }
            "bell" -> { val m = Mix(3.4); for (at in listOf(0.0, 0.95)) for ((r, g) in listOf(1.0 to 0.13, 2.76 to 0.06, 5.4 to 0.03, 8.93 to 0.015)) m.tone(440 * r, at, 2.0 / Math.sqrt(r), g, false, 0.006); play(m) }
            "drops" -> { val m = Mix(3.4); for (at in listOf(0.0, 1.35)) listOf(783.99, 987.77, 1174.66, 987.77, 1567.98).forEachIndexed { i, f -> m.tone(f, at + i * 0.15, 0.4, 0.1, false, 0.005) }; play(m) }
            "pulse" -> { val m = Mix(3.2); for (at in listOf(0.0, 0.95, 1.9)) { m.tone(330.0, at, 1.0, 0.14, true, 0.3); m.tone(165.0, at, 1.0, 0.1, false, 0.3) }; play(m) }
        }
    }

    fun tick(full: Boolean) {
        val m = Mix(1.0)
        if (full) listOf(783.99, 987.77, 1318.51).forEachIndexed { i, f -> m.tone(f, i * 0.085, 0.55, 0.06, false, 0.008) }
        else { m.tone(987.77, 0.0, 0.16, 0.045, false, 0.006); m.tone(1318.51, 0.065, 0.22, 0.04, false, 0.006) }
        play(m)
    }
}

/** Focus sounds: real recordings for rain, thunder, ocean, river, wind and cabin; noise, beats, fire and tones are made live. */
object Amb {
    class Snd(val id: String, val grp: String, val name: String, val hint: String)
    class Item(val id: String, vol: Int) { var vol by mutableStateOf(vol) }
    class Preset(val id: String, val name: String, val mix: List<Pair<String, Int>>)

    val LIST = listOf(
        Snd("storm", "storm", "Thunderstorm", "Rain, rolling thunder"), Snd("storm-soft", "storm", "Thunderstorm, distant", "Distant, soft thunder"),
        Snd("storm-strong", "storm", "Thunderstorm, strong", "Very loud thunder"), Snd("rain-light", "storm", "Light rain", "Soft drops"),
        Snd("rain-heavy", "storm", "Heavy rain", "Full downpour"), Snd("rain-window", "storm", "Rain on a window", "Drops on glass"),
        Snd("car", "car", "Rain in the car", "Rain on roof"), Snd("car-drops", "car", "Droplets on the car window", "Big single drops"),
        Snd("car-storm", "car", "Car in a thunderstorm", "Roof rain, thunder"), Snd("ocean", "nature", "Ocean waves", "Rolling waves"),
        Snd("ocean-deep", "nature", "Ocean waves, deep", "Deeper, more bass"), Snd("stream", "nature", "River", "Running water"),
        Snd("wind", "nature", "Wind in the trees", "Wind in forest"), Snd("fire", "nature", "Fireplace", "Soft crackle"),
        Snd("fire-rain", "nature", "Fireplace and light rain", "Crackle, light rain"), Snd("white-cabin", "noise", "White noise - aeroplane cabin", "Steady cabin hum"),
        Snd("pink-soft", "noise", "Pink noise, soft", "Warm, round"), Snd("pink-deep", "noise", "Pink noise, deep", "More bass"),
        Snd("brown-soft", "noise", "Brown noise, soft", "Warm, muffled"), Snd("brown-deep", "noise", "Brown noise, deep", "Very low rumble"),
        Snd("bin-40", "beat", "Focus 40 Hz", "Memory and focus"), Snd("bin-14", "beat", "Deep focus 14 Hz", "For studying"),
        Snd("bin-10", "beat", "Calm focus 10 Hz", "Relaxed attention"), Snd("bin-6", "beat", "Deep calm 6 Hz", "Winding down"),
        Snd("hum", "tone", "Deep hum", "Low, slow drone"), Snd("drone", "tone", "Warm drone", "Shifting soft chord")
    )
    val GROUPS = listOf("storm" to "Rain and thunder", "car" to "Rain in the car", "nature" to "Ocean and nature", "noise" to "Noise", "beat" to "Binaural beats (headphones)", "tone" to "Tones")
    private val TRIM = mapOf("storm" to 1f, "storm-soft" to 2.4f, "storm-strong" to 0.85f, "rain-light" to 11f, "rain-heavy" to 1.5f, "rain-window" to 0.9f, "car" to 1.7f, "car-drops" to 3.5f, "car-storm" to 1.4f,
        "ocean" to 10f, "ocean-deep" to 6.5f, "stream" to 3.6f, "wind" to 2.7f, "fire" to 1.5f, "fire-rain" to 1.5f, "white-cabin" to 3.8f, "pink-soft" to 0.9f, "pink-deep" to 0.94f, "brown-soft" to 0.8f, "brown-deep" to 0.85f,
        "bin-40" to 0.62f, "bin-14" to 0.62f, "bin-10" to 0.62f, "bin-6" to 0.62f, "hum" to 0.34f, "drone" to 0.36f)
    private val STRIKES = listOf(0.0 to 9.0, 20.5 to 33.0, 40.8 to 45.6, 45.4 to 60.0)
    val DEFAULTS = listOf(
        Preset("rainy", "Rainy study", listOf("storm" to 85, "brown-soft" to 35)), Preset("beach", "Beach", listOf("ocean" to 85, "wind" to 25)),
        Preset("cabin", "Cabin", listOf("fire" to 70, "rain-light" to 35)), Preset("deep", "Deep focus", listOf("pink-soft" to 60, "bin-14" to 35)),
        Preset("forest", "Forest", listOf("stream" to 70, "wind" to 45))
    )
    const val MAX_MIX = 5

    private var ctx: Context? = null
    val mix = mutableStateListOf<Item>()
    val presets = mutableStateListOf<Preset>()
    var vol by mutableStateOf(75)
    var multi by mutableStateOf(false)
    var link by mutableStateOf(false)
    var playing by mutableStateOf(false)
    var open by mutableStateOf(false)
    var presetId by mutableStateOf<String?>(null)
    // website st.edit / st.confirm / st.saveOpen / st.saveErr / st.mixOpen
    var edit by mutableStateOf(false)
    var confirm by mutableStateOf<String?>(null)
    var saveOpen by mutableStateOf(false)
    var saveErr by mutableStateOf("")
    var mixOpen by mutableStateOf(false)
    const val MAX_PRESETS = 12
    fun presetById(id: String?) = presets.firstOrNull { it.id == id }
    fun sameMix(p: Preset?) = p != null && mix.size == p.mix.size && p.mix.all { m -> mix.any { it.id == m.first && it.vol == m.second } }
    fun openSave() { multi = true; saveOpen = true; saveErr = if (mix.isEmpty()) "Pick the sounds first, then save the mix." else ""; save() }
    fun closeSave() { saveOpen = false; saveErr = "" }
    fun savePreset(raw: String): Boolean {
        val name = raw.trim().take(24)
        if (name.isEmpty()) { saveErr = "Give the mix a name."; return false }
        if (mix.isEmpty()) { saveErr = "Pick the sounds first, then save the mix."; return false }
        val m = mix.map { it.id to it.vol }
        val i = presets.indexOfFirst { it.name.equals(name, true) }
        val id: String
        if (i >= 0) { id = presets[i].id; presets[i] = Preset(id, name, m) }
        else {
            if (presets.size >= MAX_PRESETS) { saveErr = "Up to $MAX_PRESETS mixes. Delete one first."; return false }
            id = "u" + java.lang.Long.toString(System.currentTimeMillis(), 36) + java.lang.Integer.toString((Math.random() * 36).toInt(), 36)
            presets.add(Preset(id, name, m))
        }
        presetId = id; saveOpen = false; saveErr = ""; save(); return true
    }
    fun updatePreset() {
        val i = presets.indexOfFirst { it.id == presetId }
        if (i < 0 || mix.isEmpty()) return
        presets[i] = Preset(presets[i].id, presets[i].name, mix.map { it.id to it.vol }); save()
    }
    fun deletePreset(id: String) { presets.removeAll { it.id == id }; if (presetId == id) presetId = null; confirm = null; save() }
    fun restorePresets() { DEFAULTS.forEach { d -> if (presetById(d.id) == null && presets.size < MAX_PRESETS) presets.add(d) }; save() }
    private val voices = HashSet<String>()
    private var linkedRunning = false

    fun init(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        presets.addAll(DEFAULTS)
        try {
            val j = JSONObject(c.getSharedPreferences("amb", Context.MODE_PRIVATE).getString("j", "{}") ?: "{}")
            if (j.has("presets")) { presets.clear(); val a = j.getJSONArray("presets"); for (i in 0 until a.length()) { val p = a.getJSONObject(i); val m = p.getJSONArray("mix"); presets.add(Preset(p.getString("id"), p.getString("name"), (0 until m.length()).map { m.getJSONArray(it).let { x -> x.getString(0) to x.getInt(1) } })) } }
            if (j.has("mix")) { val a = j.getJSONArray("mix"); for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (LIST.any { it.id == o.getString("id") } && mix.size < MAX_MIX) mix.add(Item(o.getString("id"), o.getInt("vol"))) } }
            if (j.has("vol")) vol = j.getInt("vol").coerceIn(0, 300)
            multi = j.optBoolean("multi", false); link = j.optBoolean("link", false); open = j.optBoolean("open", false)
        } catch (e: Exception) { }
    }

    fun save() {
        val c = ctx ?: return
        try {
            val j = JSONObject()
            j.put("vol", vol); j.put("multi", multi); j.put("link", link); j.put("open", open)
            j.put("mix", JSONArray().also { a -> mix.forEach { a.put(JSONObject().put("id", it.id).put("vol", it.vol)) } })
            j.put("presets", JSONArray().also { a -> presets.forEach { p -> a.put(JSONObject().put("id", p.id).put("name", p.name).put("mix", JSONArray().also { m -> p.mix.forEach { x -> m.put(JSONArray().put(x.first).put(x.second)) } })) } })
            c.getSharedPreferences("amb", Context.MODE_PRIVATE).edit().putString("j", j.toString()).apply()
        } catch (e: Exception) { }
    }

    fun nameOf(id: String) = LIST.firstOrNull { it.id == id }?.name ?: ""
    private fun master() = (vol * 0.003f).pow(2)

    fun toggle(id: String) {
        val ex = mix.firstOrNull { it.id == id }
        if (ex != null) { mix.remove(ex) }
        else {
            if (!multi) mix.clear()
            if (mix.size >= MAX_MIX) mix.removeAt(0)
            mix.add(Item(id, 100))
        }
        presetId = null
        save(); apply()
    }
    fun usePreset(p: Preset) { mix.clear(); p.mix.forEach { if (LIST.any { s -> s.id == it.first }) mix.add(Item(it.first, it.second)) }; if (mix.size > 1) multi = true; presetId = p.id; save(); apply() }
    fun playPause() { playing = !playing; apply() }
    fun playNow(on: Boolean) { if (playing != on) { playing = on; apply() } }

    /** Called when volume or a sound's level changes (same 50 ms smoothing as the website). */
    fun levels() { WA.masterLevel(master().toDouble()); for (it in mix) WA.itemLevel(it.id, (it.vol / 100.0).pow(2.0)); save() }

    /** The clocks started or stopped (not counting Wasted): with "Follow my timers" the sound starts and fades out with them. */
    fun clocks(running: Boolean) {
        if (!link) { linkedRunning = running; return }
        if (running != linkedRunning) { linkedRunning = running; if (mix.isNotEmpty()) playNow(running) }
    }

    fun apply() {
        val c = ctx ?: return
        WA.init(c)
        val want = if (playing) mix.map { it.id }.toSet() else emptySet()
        for (id in voices.toList()) if (id !in want) { WA.stop(id, 1.0); voices.remove(id) }
        WA.masterLevel(master().toDouble())
        for (it in mix) {
            val id = it.id
            if (id in want && id !in voices) { voices.add(id); WA.start(id, (TRIM[id] ?: 1f).toDouble(), (it.vol / 100.0).pow(2.0), if (mix.size > 1 || multi) 1.5 else 1.2) { v -> SoundGraphs.build(id, v) } }
            else WA.itemLevel(id, (it.vol / 100.0).pow(2.0))
        }
    }

    fun stopAll() { playing = false; for (id in voices.toList()) WA.stop(id, 1.0); voices.clear() }
}
