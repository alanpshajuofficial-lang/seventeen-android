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
    private val voices = HashMap<String, Voice>()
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
    private fun levelFor(it: Item) = min(1f, master() * (it.vol / 100f).pow(2) * (TRIM[it.id] ?: 1f))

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
    fun setPlaying(on: Boolean) { if (playing != on) { playing = on; apply() } }

    /** Called when volume or a sound's level changes. */
    fun levels() { for (it in mix) voices[it.id]?.level(levelFor(it)) ; save() }

    /** The clocks started or stopped (not counting Wasted): with "Follow my timers" the sound starts and fades out with them. */
    fun clocks(running: Boolean) {
        if (!link) { linkedRunning = running; return }
        if (running != linkedRunning) { linkedRunning = running; if (mix.isNotEmpty()) setPlaying(running) }
    }

    fun apply() {
        val c = ctx ?: return
        val want = if (playing) mix.map { it.id }.toSet() else emptySet()
        for (id in voices.keys.toList()) if (id !in want) { voices.remove(id)?.stop() }
        for (it in mix) if (it.id in want && !voices.containsKey(it.id)) { val v = make(c, it.id); voices[it.id] = v; try { v.start(); v.level(levelFor(it)) } catch (e: Exception) { } }
        for (it in mix) voices[it.id]?.level(levelFor(it))
    }

    fun stopAll() { playing = false; for (v in voices.values) v.stop(); voices.clear() }

    interface Voice { fun start(); fun stop(); fun level(l: Float) }

    private class Multi(val parts: List<Pair<Voice, Float>>) : Voice {
        override fun start() { parts.forEach { it.first.start() } }
        override fun stop() { parts.forEach { it.first.stop() } }
        override fun level(l: Float) { parts.forEach { it.first.level(min(1f, l * it.second)) } }
    }

    private fun make(c: Context, id: String): Voice = when (id) {
        "storm" -> Multi(listOf(FileV(c, "rain-heavy.mp3") to 0.8f, Thunder(c) to 1f))
        "storm-soft" -> Multi(listOf(FileV(c, "rain-light.mp3") to 0.15f, Thunder(c) to 0.5f))
        "storm-strong" -> Multi(listOf(FileV(c, "rain-heavy.mp3") to 1f, Thunder(c) to 1.6f))
        "rain-light" -> FileV(c, "rain-light.mp3")
        "rain-heavy" -> FileV(c, "rain-heavy.mp3")
        "rain-window" -> FileV(c, "rain-window.mp3")
        "car" -> FileV(c, "car-roof.mp3")
        "car-drops" -> Multi(listOf(FileV(c, "rain-window.mp3") to 0.25f, Synth("drops") to 1f))
        "car-storm" -> Multi(listOf(FileV(c, "car-roof.mp3") to 1f, Thunder(c) to 1.1f))
        "ocean" -> FileV(c, "waves.mp3")
        "ocean-deep" -> FileV(c, "waves.mp3", 0.82f)
        "stream" -> FileV(c, "river.mp3")
        "wind" -> FileV(c, "trees.mp3")
        "fire" -> Synth("fire")
        "fire-rain" -> Multi(listOf(Synth("fire") to 1f, FileV(c, "rain-light.mp3") to 0.35f))
        "white-cabin" -> FileV(c, "cabin.mp3")
        else -> Synth(id)
    }

    private class FileV(val c: Context, val file: String, val speed: Float = 1f) : Voice {
        var mp: MediaPlayer? = null
        var pending = 0f
        override fun start() {
            try {
                val fd = c.assets.openFd("sounds/$file")
                val m = MediaPlayer()
                m.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                m.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close()
                m.isLooping = true; m.prepare(); m.setVolume(pending, pending)
                if (speed != 1f) try { m.playbackParams = PlaybackParams().setSpeed(speed).setPitch(speed) } catch (e: Exception) { }
                m.start(); mp = m
            } catch (e: Exception) { }
        }
        override fun stop() { try { mp?.stop(); mp?.release() } catch (e: Exception) { }; mp = null }
        override fun level(l: Float) { pending = l; try { mp?.setVolume(l, l) } catch (e: Exception) { } }
    }

    /** Thunder is cut into its separate strikes and played at random moments. */
    private class Thunder(val c: Context) : Voice {
        var mp: MediaPlayer? = null
        val h = Handler(Looper.getMainLooper())
        var on = false
        var lv = 0f
        val stopper = Runnable { try { mp?.pause() } catch (e: Exception) { }; schedule() }
        val starter = Runnable { strike() }
        override fun start() {
            on = true
            try {
                val fd = c.assets.openFd("sounds/thunder.mp3")
                val m = MediaPlayer(); m.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                m.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close(); m.prepare(); m.setVolume(lv, lv); mp = m
            } catch (e: Exception) { }
            h.postDelayed(starter, 2500)
        }
        fun strike() {
            if (!on) return
            val s = STRIKES[Random.nextInt(STRIKES.size)]
            try { mp?.seekTo((s.first * 1000).toInt()); mp?.start() } catch (e: Exception) { }
            h.postDelayed(stopper, ((s.second - s.first) * 1000).toLong())
        }
        fun schedule() { if (on) h.postDelayed(starter, 6000L + Random.nextInt(18000)) }
        override fun stop() { on = false; h.removeCallbacks(starter); h.removeCallbacks(stopper); try { mp?.stop(); mp?.release() } catch (e: Exception) { }; mp = null }
        override fun level(l: Float) { lv = l; try { mp?.setVolume(l, l) } catch (e: Exception) { } }
    }

    /** Noise, binaural beats, fire crackle, drops and tones, made live. */
    private class Synth(val kind: String) : Voice {
        var track: AudioTrack? = null
        @Volatile var run = false
        @Volatile var lv = 0f
        override fun start() {
            val sr = 22050
            val minB = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val t = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(max(minB, sr * 4 / 2)).setTransferMode(AudioTrack.MODE_STREAM).build()
            t.setVolume(lv); t.play(); track = t; run = true
            Thread {
                val n = 1024
                val out = ShortArray(n * 2)
                var pink = DoubleArray(7); var brown = 0.0; var lp1 = 0.0; var lp2 = 0.0
                var ph = 0.0; var t0 = 0L
                val beat = if (kind.startsWith("bin-")) kind.substring(4).toDouble() else 0.0
                val pops = DoubleArray(6); val popD = DoubleArray(6); val pingF = DoubleArray(4); val pingA = DoubleArray(4); val pingP = DoubleArray(4)
                while (run) {
                    for (i in 0 until n) {
                        val tt = (t0 + i).toDouble() / sr
                        val w = Random.nextDouble() * 2 - 1
                        var l = 0.0; var r = 0.0
                        when {
                            kind.startsWith("pink") -> {
                                pink[0] = 0.99886 * pink[0] + w * 0.0555179; pink[1] = 0.99332 * pink[1] + w * 0.0750759; pink[2] = 0.969 * pink[2] + w * 0.153852
                                pink[3] = 0.8665 * pink[3] + w * 0.3104856; pink[4] = 0.55 * pink[4] + w * 0.5329522; pink[5] = -0.7616 * pink[5] - w * 0.016898
                                var v = (pink[0] + pink[1] + pink[2] + pink[3] + pink[4] + pink[5] + pink[6] + w * 0.5362) * 0.11; pink[6] = w * 0.115926
                                lp1 += (v - lp1) * (if (kind == "pink-deep") 0.12 else 0.4); v = lp1 * (if (kind == "pink-deep") 2.0 else 1.2)
                                l = v; r = v * 0.97
                            }
                            kind.startsWith("brown") -> {
                                brown = (brown + 0.02 * w) / 1.02; var v = brown * 3.5
                                if (kind == "brown-deep") { lp1 += (v - lp1) * 0.08; v = lp1 * 2.2 }
                                l = v; r = v
                            }
                            beat > 0 -> {
                                val pad = 0.5 * sin(2 * PI * 110 * tt) + 0.35 * sin(2 * PI * 165 * tt + 0.7 * sin(2 * PI * 0.07 * tt))
                                l = 0.5 * sin(2 * PI * 200 * tt) + 0.15 * pad; r = 0.5 * sin(2 * PI * (200 + beat) * tt) + 0.15 * pad
                            }
                            kind == "hum" -> { val a = 0.7 + 0.3 * sin(2 * PI * 0.06 * tt); val v = a * (0.7 * sin(2 * PI * 55 * tt) + 0.3 * sin(2 * PI * 110 * tt)); l = v; r = v }
                            kind == "drone" -> {
                                val d = 0.4 * sin(2 * PI * 0.05 * tt)
                                val v = 0.4 * sin(2 * PI * (110 + d) * tt) + 0.3 * sin(2 * PI * (164.8 - d) * tt) + 0.25 * sin(2 * PI * (220 + d * 1.5) * tt) + 0.15 * sin(2 * PI * (329.6) * tt)
                                l = v * (0.8 + 0.2 * sin(2 * PI * 0.03 * tt)); r = v * (0.8 + 0.2 * sin(2 * PI * 0.031 * tt + 1))
                            }
                            kind == "fire" -> {
                                brown = (brown + 0.02 * w) / 1.02; var v = brown * 0.9
                                if (Random.nextInt(2600) == 0) { val k = Random.nextInt(6); pops[k] = 0.25 + Random.nextDouble() * 0.7; popD[k] = 1 - (1.0 / (sr * (0.012 + Random.nextDouble() * 0.04))) }
                                for (k in 0 until 6) if (pops[k] > 0.001) { v += pops[k] * (Random.nextDouble() * 2 - 1); pops[k] *= popD[k] }
                                l = v; r = v * 0.95
                            }
                            kind == "drops" -> {
                                if (Random.nextInt(9000) == 0) { val k = Random.nextInt(4); pingF[k] = 1500.0 + Random.nextDouble() * 2200; pingA[k] = 0.35 + Random.nextDouble() * 0.4; pingP[k] = 0.0 }
                                for (k in 0 until 4) if (pingA[k] > 0.001) { val v = pingA[k] * sin(2 * PI * pingF[k] * pingP[k]); l += v; r += v * 0.8; pingP[k] += 1.0 / sr; pingA[k] *= 0.9992 }
                            }
                        }
                        out[i * 2] = (l.coerceIn(-1.0, 1.0) * 30000).toInt().toShort(); out[i * 2 + 1] = (r.coerceIn(-1.0, 1.0) * 30000).toInt().toShort()
                    }
                    t0 += n
                    try { track?.write(out, 0, out.size) } catch (e: Exception) { break }
                }
            }.start()
        }
        override fun stop() { run = false; try { track?.stop(); track?.release() } catch (e: Exception) { }; track = null }
        override fun level(l: Float) { lv = l; try { track?.setVolume(l) } catch (e: Exception) { } }
    }
}
