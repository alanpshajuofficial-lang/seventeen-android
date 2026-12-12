package app.seventeen

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** Time map of a recording: triples [wallStartMs, wallEndMs, audioStartSec] (pauses left out). Strokes carry q, the time they were written. */
object Sy {
    fun parse(a: JSONArray?): List<DoubleArray> {
        if (a == null) return emptyList()
        val o = ArrayList<DoubleArray>()
        for (i in 0 until a.length()) { val t = a.optJSONArray(i) ?: continue; if (t.length() >= 3) o.add(doubleArrayOf(t.optDouble(0), t.optDouble(1), t.optDouble(2))) }
        return o
    }
    fun json(l: List<DoubleArray>): JSONArray { val a = JSONArray(); l.forEach { a.put(JSONArray().put(Math.round(it[0])).put(Math.round(it[1])).put(Math.round(it[2] * 1000) / 1000.0)) }; return a }
    /** keep audio between x and y seconds, moved so x becomes 0 */
    fun keep(sy: List<DoubleArray>, x: Double, y: Double): List<DoubleArray> {
        val o = ArrayList<DoubleArray>()
        for (t in sy) { val len = (t[1] - t[0]) / 1000.0; val a = maxOf(t[2], x); val b = minOf(t[2] + len, y); if (b - a > .02) o.add(doubleArrayOf(t[0] + (a - t[2]) * 1000, t[0] + (b - t[2]) * 1000, a - x)) }
        return o
    }
    private fun shift(l: List<DoubleArray>, d: Double) = l.map { doubleArrayOf(it[0], it[1], it[2] + d) }
    fun cut(sy: List<DoubleArray>, x: Double, y: Double) = (keep(sy, 0.0, x) + shift(keep(sy, y, 1e9), x)).sortedBy { it[0] }
    fun ins(sy: List<DoubleArray>, x: Double, d: Double) = (keep(sy, 0.0, x) + shift(keep(sy, x, 1e9), x + d)).sortedBy { it[0] }
    fun at(sy: List<DoubleArray>, t: Double): Double {
        var pos = 0.0
        for (s in sy) { if (t < s[0]) return pos; if (t <= s[1]) return s[2] + (t - s[0]) / 1000.0; pos = s[2] + (s[1] - s[0]) / 1000.0 }
        return pos
    }
    fun wall(sy: List<DoubleArray>, a: Double): Double {
        var best = Double.NaN; var bw = 0.0
        for (s in sy) { val len = (s[1] - s[0]) / 1000.0; if (a >= s[2] && a <= s[2] + len) return s[0] + (a - s[2]) * 1000; if (s[2] + len <= a && (best.isNaN() || s[2] + len > best)) { best = s[2] + len; bw = s[1] } }
        return if (best.isNaN()) (sy.minOfOrNull { it[0] } ?: 0.0) else bw
    }
    /** ws = [wallStart, wallEnd, rawStartSec] of each stretch the recorder ran; pcs = the kept [from,to] stretches of the raw take (null = all) */
    fun build(ws: List<DoubleArray>, pcs: List<FloatArray>?): List<DoubleArray> {
        val out = ArrayList<DoubleArray>(); var a = 0.0
        val pieces = pcs?.map { doubleArrayOf(it[0].toDouble(), if (it[1] < 0) 1e9 else it[1].toDouble()) } ?: listOf(doubleArrayOf(0.0, 1e9))
        for (p in pieces) {
            for (w in ws) {
                if (w[1] < 0) continue
                val len = (w[1] - w[0]) / 1000.0; val r0 = w[2]; val o0 = maxOf(r0, p[0]); val o1 = minOf(r0 + len, p[1])
                if (o1 - o0 > .02) out.add(doubleArrayOf(w[0] + (o0 - r0) * 1000, w[0] + (o1 - r0) * 1000, a + o0 - p[0]))
            }
            if (p[1] < 1e9) a += p[1] - p[0]
        }
        return out.sortedBy { it[0] }
    }
    /** finds a recording of this note whose timeline covers the moment q */
    fun find(c: Context, noteId: String, q: Long): Pair<String, List<DoubleArray>>? {
        for (m in AudioStore.all(c)) {
            if (m.optString("note") != noteId) continue
            val sy = parse(m.optJSONArray("sy")); if (sy.isEmpty()) continue
            val lo = sy.minOf { it[0] } - 3000; val hi = sy.maxOf { it[1] } + 3000
            if (q >= lo && q <= hi) return m.optString("id") to sy
        }
        return null
    }
}

/** "Play from here": the voice plays while the page shows only what was written up to that moment (the rest is dimmed). */
object SyncPlayer {
    var on by mutableStateOf(false)
    var playing by mutableStateOf(false)
    var pos by mutableStateOf(0f)
    var dur by mutableStateOf(0f)
    @Volatile var w = -1.0
    @Volatile var curId = ""
    var view: InkView? = null
    private var mp: MediaPlayer? = null
    private var sy: List<DoubleArray> = emptyList()
    private val h = Handler(Looper.getMainLooper())
    private val tk = object : Runnable { override fun run() {
        val m = mp ?: return
        try { val t = m.currentPosition / 1000f; pos = t; playing = m.isPlaying; w = Sy.wall(sy, t.toDouble()); view?.syncStep(w) } catch (e: Exception) { }
        h.postDelayed(this, 33)
    } }
    fun start(c: Context, id: String, map: List<DoubleArray>, q: Long, v: InkView) {
        stop(); ClipPlayer.stop()
        val f = AudioStore.file(c, id); if (!f.exists()) return
        val m = MediaPlayer()
        try { m.setDataSource(f.absolutePath); m.prepare() } catch (e: Exception) { try { m.release() } catch (x: Exception) { }; return }
        sy = map; view = v; mp = m
        val st = maxOf(0.0, Sy.at(map, q.toDouble()) - 1.5)
        w = Sy.wall(map, st); dur = m.duration / 1000f; pos = st.toFloat()
        try { m.seekTo((st * 1000).toInt()); m.setOnCompletionListener { stop() }; m.start() } catch (e: Exception) { }
        on = true; playing = true
        h.removeCallbacks(tk); h.post(tk)
    }
    fun toggle() { val m = mp ?: return; try { if (m.isPlaying) { m.pause(); playing = false } else { m.start(); playing = true } } catch (e: Exception) { } }
    fun seek(sec: Float) { try { mp?.seekTo((sec * 1000).toInt()) } catch (e: Exception) { }; pos = sec }
    fun stop() {
        h.removeCallbacks(tk); try { mp?.release() } catch (e: Exception) { }; mp = null
        val v = view; view = null; w = -1.0; curId = ""; on = false; playing = false; pos = 0f; dur = 0f
        v?.syncOff()
    }
}
