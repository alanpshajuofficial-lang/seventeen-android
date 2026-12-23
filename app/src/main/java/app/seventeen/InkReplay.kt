package app.seventeen

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.clipToBounds
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.Color as CColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.IdentityHashMap
import kotlin.math.max
import kotlin.math.min

/** Records what you do while the voice recorder runs: strokes, laser, zoom and moves. Same file format as the website, in screen units that do not depend on the phone. */
object ReplayRec {
    var on = false
    private val ev = ArrayList<JSONArray>()
    private var snap = JSONArray()
    private val pm = HashMap<String, HashMap<String, String>>()
    private val order = ArrayList<String>()
    private var lastView = ""
    private var W = 0f; private var H = 0f
    private var cfg = JSONObject()
    private var downSeen = 0L
    private var lzN = 0
    private var lzSid = ""
    private var lzLast = floatArrayOf(-9f, -9f, -9f)
    private val imgKey = IdentityHashMap<JSONObject, String>()

    private fun slim(o: JSONObject): JSONObject {
        if (o.optString("t") == "img" && o.has("mid") && o.optString("d").length > 2000) {
            val names = ArrayList<String>(); val it = o.keys(); while (it.hasNext()) { val k = it.next(); if (k != "d") names.add(k) }
            return JSONObject(o, names.toTypedArray())
        }
        return JSONObject(o.toString())
    }
    private fun slimPage(p: JSONObject): JSONObject {
        val c = JSONObject(); val it = p.keys(); while (it.hasNext()) { val k = it.next(); if (k != "o") c.put(k, p.opt(k)) }
        val a = JSONArray(); val src = p.optJSONArray("o"); if (src != null) for (i in 0 until src.length()) src.optJSONObject(i)?.let { a.put(slim(it)) }
        return c.put("o", a)
    }
    private fun key(o: JSONObject, v: InkView): String = if (o.optString("t") == "img") imgKey.getOrPut(o) { slim(o).toString() } else v.jsOf(o)
    private fun map(p: JSONObject, v: InkView): HashMap<String, String> { val m = HashMap<String, String>(); val a = p.optJSONArray("o"); if (a != null) for (i in 0 until a.length()) a.optJSONObject(i)?.let { m[it.optString("id")] = key(it, v) }; return m }

    fun begin(v: InkView, page: JSONObject, note: JSONObject, wDp: Float, hDp: Float) {
        ev.clear(); snap = JSONArray().put(slimPage(page)); pm.clear(); order.clear(); order.add(page.optString("id")); pm[page.optString("id")] = map(page, v)
        lastView = ""; W = wDp; H = hDp; downSeen = v.lastDown; lzN = 0; imgKey.clear()
        cfg = JSONObject().put("inf", page.optDouble("w", 0.0) <= 0).put("sc", note.optString("sc", "p").ifEmpty { "p" }).put("fl", note.optBoolean("fl"))
        on = true
    }

    fun tick(t: Long, v: InkView, page: JSONObject, d: Float) {
        if (!on || ev.size > 300000) return
        val pid = page.optString("id")
        if (!pm.containsKey(pid)) { order.add(pid); ev.add(JSONArray().put(t).put("n").put(slimPage(page))); pm[pid] = map(page, v) }
        val vs = v.viewState(); val vx = Math.round(vs[0] / d * 10) / 10.0; val vy = Math.round(vs[1] / d * 10) / 10.0; val vz = Math.round(vs[2] / d * 1000) / 1000.0
        val pi = order.indexOf(pid); val k = "$vx,$vy,$vz,$pi"
        if (k != lastView) { lastView = k; ev.add(JSONArray().put(t).put("v").put(vx).put(vy).put(vz).put(pi)) }
        val m = pm[pid] ?: return
        val add = ArrayList<JSONObject>(); val mod = ArrayList<JSONObject>(); val seen = HashSet<String>()
        for (o in v.list()) { val id = o.optString("id"); seen.add(id); val j = key(o, v); val pj = m[id]; if (pj == null) add.add(o) else if (pj != j) mod.add(o) }
        val rem = m.keys.filter { it !in seen }
        if (add.isEmpty() && mod.isEmpty() && rem.isEmpty()) return
        var dd = 0L
        if (add.size == 1 && add[0].optString("t") == "s" && v.lastDown > downSeen) { dd = min(10000L, max(0L, SystemClock.uptimeMillis() - v.lastDown)); downSeen = v.lastDown }
        add.forEach { m[it.optString("id")] = key(it, v) }; mod.forEach { m[it.optString("id")] = key(it, v) }; rem.forEach { m.remove(it) }
        ev.add(JSONArray().put(max(0L, t - dd)).put("c").put(pid).put(JSONArray(add.map { slim(it) })).put(JSONArray(rem)).put(JSONArray(mod.map { slim(it) })).put(dd))
    }

    fun laser(t: Long, phase: Int, x: Float, y: Float, c: String, w: Float, mode: String, pid: String) {
        if (!on || ev.size > 300000) return
        val rx = Math.round(x * 10) / 10.0; val ry = Math.round(y * 10) / 10.0
        when (phase) {
            0 -> { lzSid = "lz" + (lzN++); ev.add(JSONArray().put(t).put("z").put(lzSid).put(rx).put(ry).put(pid).put(c).put(w.toDouble()).put(mode)); lzLast = floatArrayOf(x, y, t.toFloat()) }
            1 -> { if (Math.abs(x - lzLast[0]) < 1 && Math.abs(y - lzLast[1]) < 1 && t - lzLast[2] < 8) return; lzLast = floatArrayOf(x, y, t.toFloat()); ev.add(JSONArray().put(t).put("z").put(lzSid).put(rx).put(ry)) }
            2 -> ev.add(JSONArray().put(t).put("ze").put(lzSid))
        }
    }

    fun end(): JSONObject? {
        if (!on) return null
        on = false
        val sorted = ev.withIndex().sortedWith(compareBy({ it.value.optLong(0) }, { it.index })).map { it.value }
        val r = JSONObject().put("snap", snap).put("ev", JSONArray(sorted)).put("W", W.toDouble()).put("H", H.toDouble()).put("cfg", cfg)
        ev.clear(); pm.clear(); imgKey.clear()
        return if (sorted.isNotEmpty() || snap.length() > 0) r else null
    }
}

private fun truthy(v: Any?): Boolean = v == true || (v is Number && v.toDouble() != 0.0) || (v is String && v.isNotEmpty() && v != "0" && v != "false")
private class RPage(val json: JSONObject, var objs: ArrayList<JSONObject>)
private class LzG(val pg: String, val c: String, val w: Float, val mode: String) { val t = ArrayList<Long>(); val x = ArrayList<Float>(); val y = ArrayList<Float>(); var end = Long.MAX_VALUE }
private val rzP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.BUTT }
private val rzF = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
private val rzPath = Path()
/** the live laser's paint (InkView.drawLaser / the website's lzPaint) for one recorded laser: points 0 until n, at replay time tt */
private fun replayLaser(c: Canvas, g: LzG, n: Int, tt: Long, col: Int) {
    val hold = g.mode == "h"; val F = if (hold) 450f else 900f; val on = tt < g.end; val NB = 14
    var i0 = 0
    if (!hold) { while (i0 < n && tt - g.t[i0] >= F) i0++; if (!on && i0 >= n) return }
    else if (!on && tt - g.end > F) return
    fun alOf(k: Int): Float = if (hold) (if (on) 1f else max(0f, 1f - (tt - g.end) / F)) else max(0f, 1f - (tt - g.t[k]) / F)
    fun flush(from: Int, to: Int, al: Float) {
        if (to - from < 1 || al <= 0f) return
        val ww = g.w * (.5f + .5f * al)
        rzPath.rewind(); rzPath.moveTo(g.x[from], g.y[from]); for (k in from + 1..to) rzPath.lineTo(g.x[k], g.y[k])
        rzP.color = col; rzP.alpha = (al * .28f * 255).toInt().coerceIn(0, 255); rzP.strokeWidth = ww * 2.6f; c.drawPath(rzPath, rzP)
        rzP.alpha = (al * .95f * 255).toInt().coerceIn(0, 255); rzP.strokeWidth = ww; c.drawPath(rzPath, rzP)
        rzP.color = Color.WHITE; rzP.alpha = (al * .85f * 255).toInt().coerceIn(0, 255); rzP.strokeWidth = ww * .34f; c.drawPath(rzPath, rzP)
    }
    val s0 = if (hold) 0 else i0
    var start = s0; var cb = 0
    for (k in s0 until n) {
        val b = Math.ceil((alOf(k) * NB).toDouble()).toInt()
        if (k == s0) { start = s0; cb = b; continue }
        if (b != cb) { flush(start, k, cb / NB.toFloat()); start = k; cb = b }
    }
    if (n > s0) flush(start, n - 1, cb / NB.toFloat())
    val hx = g.x[n - 1]; val hy = g.y[n - 1]
    val ha = if (on) 1f else alOf(n - 1)
    if (on || ha > 0f) {
        val r = g.w * (.55f + .25f * ha)
        rzF.color = col; rzF.alpha = (ha * .35f * 255).toInt().coerceIn(0, 255); c.drawCircle(hx, hy, r * 2.2f, rzF)
        rzF.alpha = (ha * 255).toInt().coerceIn(0, 255); c.drawCircle(hx, hy, r, rzF)
        rzF.color = Color.WHITE; rzF.alpha = (ha * .9f * 255).toInt().coerceIn(0, 255); c.drawCircle(hx, hy, r * .42f, rzF)
    }
}

/** Plays a recorded replay back: the same moves in time with your voice. */
private class ReplayEngine(val data: JSONObject) {
    val snap = data.optJSONArray("snap") ?: JSONArray()
    val ev = data.optJSONArray("ev") ?: JSONArray()
    val W = data.optDouble("W", 360.0).toFloat().coerceAtLeast(50f)
    val H = data.optDouble("H", 640.0).toFloat().coerceAtLeast(50f)
    val cfg = data.optJSONObject("cfg") ?: JSONObject()
    var pages = ArrayList<RPage>(); var ci = 0; var lastT = -1L
    val rv = HashMap<String, LongArray>()
    val views = ArrayList<DoubleArray>()  // t, x, y, z, pi
    val lasers = LinkedHashMap<String, LzG>()
    val last: Long
    init {
        for (i in 0 until ev.length()) {
            val e = ev.optJSONArray(i) ?: continue
            when (e.optString(1)) {
                "v" -> views.add(doubleArrayOf(e.optDouble(0), e.optDouble(2), e.optDouble(3), e.optDouble(4), e.optDouble(5)))
                "z" -> { var g = lasers[e.optString(2)]; if (g == null) { g = LzG(e.optString(5), e.optString(6).let { if (Regex("^#[0-9a-fA-F]{3,8}$").matches(it)) it else "#ff3b30" }, e.optDouble(7, 6.0).toFloat().coerceIn(1f, 60f), if (e.optString(8) == "h") "h" else "f"); lasers[e.optString(2)] = g }
                    g.t.add(e.optLong(0)); g.x.add(e.optDouble(3).toFloat()); g.y.add(e.optDouble(4).toFloat()) }
                "ze" -> lasers[e.optString(2)]?.end = e.optLong(0)
            }
        }
        last = if (ev.length() > 0) ev.optJSONArray(ev.length() - 1)?.optLong(0) ?: 0L else 0L
        reset()
    }
    fun reset() {
        pages = ArrayList(); for (i in 0 until snap.length()) snap.optJSONObject(i)?.let { pages.add(RPage(it, objsOf(it))) }
        ci = 0; rv.clear()
    }
    private fun objsOf(p: JSONObject): ArrayList<JSONObject> { val l = ArrayList<JSONObject>(); val a = p.optJSONArray("o"); if (a != null) for (i in 0 until a.length()) a.optJSONObject(i)?.let { l.add(it) }; return l }
    fun apply(tt: Long) {
        if (tt < lastT) reset(); lastT = tt
        while (ci < ev.length() && ev.optJSONArray(ci)!!.optLong(0) <= tt) {
            val e = ev.optJSONArray(ci++)!!
            when (e.optString(1)) {
                "n" -> e.optJSONObject(2)?.let { pages.add(RPage(it, objsOf(it))) }
                "c" -> {
                    val P = pages.firstOrNull { it.json.optString("id") == e.optString(2) } ?: continue
                    val rem = e.optJSONArray(4); if (rem != null && rem.length() > 0) { val s = HashSet<String>(); for (i in 0 until rem.length()) s.add(rem.optString(i)); P.objs = ArrayList(P.objs.filter { it.optString("id") !in s }) }
                    val mod = e.optJSONArray(5); if (mod != null) for (i in 0 until mod.length()) { val m = mod.optJSONObject(i) ?: continue; val k = P.objs.indexOfFirst { it.optString("id") == m.optString("id") }; if (k >= 0) P.objs[k] = m }
                    val add = e.optJSONArray(3); val d = e.optLong(6)
                    if (add != null) for (i in 0 until add.length()) { val o = add.optJSONObject(i) ?: continue; P.objs.add(o); if (d > 0 && o.optString("t") == "s") rv[o.optString("id")] = longArrayOf(e.optLong(0), d) }
                }
            }
        }
    }
    /** x, y, z in dp, and which page */
    fun viewAt(tt: Long): DoubleArray {
        if (views.isEmpty()) return doubleArrayOf(60.0, 60.0, 1.0, 0.0)
        var lo = 0; var hi = views.size - 1
        while (lo < hi) { val m = (lo + hi + 1) shr 1; if (views[m][0] <= tt) lo = m else hi = m - 1 }
        val a = views[lo]; val b = views.getOrNull(lo + 1)
        if (a[0] > tt) return doubleArrayOf(a[1], a[2], a[3], a[4])
        if (b != null && b[0] - a[0] <= 400 && b[0] > a[0] && a[4] == b[4]) { val k = (tt - a[0]) / (b[0] - a[0]); return doubleArrayOf(a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k, a[3] + (b[3] - a[3]) * k, a[4]) }
        return doubleArrayOf(a[1], a[2], a[3], a[4])
    }
    private fun partial(o: JSONObject, frac: Double): JSONObject {
        val p = o.optJSONArray("p") ?: return o; val n = p.length() / 2; val k = max(2, Math.floor(n * frac).toInt())
        if (k >= n) return o
        val c = JSONObject(o.toString()); val np = JSONArray(); for (i in 0 until k * 2) np.put(p.opt(i)); c.put("p", np)
        o.optJSONArray("pr")?.let { pr -> val npr = JSONArray(); for (i in 0 until min(k, pr.length())) npr.put(pr.opt(i)); c.put("pr", npr) }
        return c
    }
    private val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val lf = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    fun draw(c: Canvas, tt: Long, wPx: Float, hPx: Float, d: Float) {
        @Suppress("UNUSED_VARIABLE") val pics = InkImages.tick // a photo that arrives while paused shows up too
        apply(tt)
        val wDp = wPx / d; val hDp = hPx / d
        val q = viewAt(tt); val rs = min(1f, min(wDp / W, hDp / H))
        val vx = (q[0] * rs + (wDp - W * rs) / 2) * d; val vy = (q[1] * rs + (hDp - H * rs) / 2) * d; val z = (q[2] * rs * d).toFloat()
        if (pages.isEmpty()) { c.drawColor(IT.stage.toArgb()); return }
        val p0 = q[3].toInt().coerceIn(0, pages.size - 1); val P = pages[p0]
        // website replay: the theme stage for an endless or fill-the-screen page, otherwise grey (light grey behind a light page)
        c.drawColor(IT.stageFor(InkDraw.col(P.json.optString("bg"), Color.BLACK), !(truthy(cfg.opt("inf")) || truthy(cfg.opt("fl")) || P.json.optDouble("w", 0.0) <= 0.0)))
        val bg = InkDraw.col(P.json.optString("bg"), Color.BLACK)
        val pw = P.json.optDouble("w", 0.0).toFloat(); val ph = P.json.optDouble("h", 0.0).toFloat(); val inf = pw <= 0f || ph <= 0f
        c.save(); c.translate(vx.toFloat(), vy.toFloat()); c.scale(z, z)
        val x0 = if (inf) (-vx / z).toFloat() else 0f; val y0 = if (inf) (-vy / z).toFloat() else 0f
        val x1 = if (inf) ((wPx - vx) / z).toFloat() else pw; val y1 = if (inf) ((hPx - vy) / z).toFloat() else ph
        InkDraw.fillP.color = bg; InkDraw.fillP.alpha = 255; c.drawRect(x0, y0, x1, y1, InkDraw.fillP)
        c.save(); c.clipRect(x0, y0, x1, y1)
        InkDraw.template(c, P.json, bg, x0, y0, x1, y1, z / d) // grid levels in CSS pixels, like the editor
        for (o in P.objs) {
            val r = rv[o.optString("id")]
            val oo = if (r != null && tt < r[0] + r[1] && o.optString("t") == "s") partial(o, max(0.0, (tt - r[0]).toDouble()) / r[1]) else o
            InkDraw.drawObj(c, oo, z)
        }
        // laser pointer: painted exactly like the live laser (glow, colour, white core, glowing head, same fade)
        for (g in lasers.values) {
            if (g.pg != P.json.optString("id") || g.t.isEmpty() || tt < g.t[0] || tt > min(g.end, g.t.last()) + 1500) continue
            var n = 0; while (n < g.t.size && g.t[n] <= tt) n++
            if (n < 1) continue
            replayLaser(c, g, n, tt, InkDraw.col(g.c, Color.RED))
        }
        c.restore(); c.restore()
    }
}

/** Full screen replay player: picture, voice, play and pause, position and speed. */
@Composable
fun ReplayPlayer(uid: String, id: String, onClose: () -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val dens = LocalDensity.current.density
    var engine by remember { mutableStateOf<ReplayEngine?>(null) }
    var failed by remember { mutableStateOf(false) }
    var meta by remember { mutableStateOf<JSONObject?>(null) }
    var t by remember { mutableStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var hide by remember { mutableStateOf(false) }
    val SPS = listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f)
    var spd by remember { mutableStateOf(ctx.getSharedPreferences("inkset", 0).getFloat("rpspd", 1f)) }
    var mp by remember { mutableStateOf<MediaPlayer?>(null) }
    var clock0 by remember { mutableStateOf(0L) }
    var t0 by remember { mutableStateOf(0L) }
    var dur by remember { mutableStateOf(1000L) }
    LaunchedEffect(id) {
        ClipPlayer.stop()
        val ok = withContext(Dispatchers.IO) { AudioCloud.ensureRp(ctx, uid, id) }
        if (!ok) { failed = true; return@LaunchedEffect }
        val e = withContext(Dispatchers.IO) { try { ReplayEngine(JSONObject(AudioStore.rpFile(ctx, id).readText())) } catch (x: Exception) { null } }
        if (e == null) { failed = true; return@LaunchedEffect }
        withContext(Dispatchers.IO) { AudioCloud.ensure(ctx, uid, id) }
        meta = AudioStore.meta(ctx, id)
        dur = max(max((meta?.optInt("dur") ?: 0) * 1000L, e.last), 1000L)
        if (AudioStore.has(ctx, id)) try { val m = MediaPlayer(); m.setDataSource(AudioStore.file(ctx, id).absolutePath); m.prepare(); mp = m } catch (x: Exception) { }
        engine = e
        clock0 = SystemClock.uptimeMillis(); t0 = 0; playing = true
        mp?.let { try { it.seekTo(0); it.start(); it.playbackParams = PlaybackParams().setSpeed(spd).setPitch(1f) } catch (x: Exception) { } }
    }
    DisposableEffect(Unit) { onDispose { try { mp?.release() } catch (e: Exception) { } } }
    fun seek(ms: Long) { t = ms.coerceIn(0, dur); clock0 = SystemClock.uptimeMillis(); t0 = t; try { mp?.seekTo(t.toInt()) } catch (e: Exception) { } }
    fun play() { if (t >= dur - 50) seek(0); playing = true; clock0 = SystemClock.uptimeMillis(); t0 = t; try { mp?.start(); mp?.playbackParams = PlaybackParams().setSpeed(spd).setPitch(1f) } catch (e: Exception) { } }
    fun pause() { playing = false; try { mp?.pause() } catch (e: Exception) { } }
    LaunchedEffect(playing, engine) {
        while (playing) {
            androidx.compose.runtime.withFrameNanos { }
            val m = mp
            t = if (m != null && m.isPlaying) m.currentPosition.toLong() else t0 + ((SystemClock.uptimeMillis() - clock0) * spd).toLong()
            if (t >= dur) { t = dur; playing = false; try { mp?.pause() } catch (e: Exception) { } }
        }
    }
    LaunchedEffect(failed) { if (failed) { toast("This replay has not finished syncing to this device yet. Check that syncing is on and try again in a moment."); onClose() } }
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp > 700
    Dialog(onDismissRequest = { pause(); onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FullWindow()
        Column(Modifier.fillMaxSize().background(CColor(0xFF1C1C1E)).windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.systemBars.union(androidx.compose.foundation.layout.WindowInsets.displayCutout))) {
            val e = engine
            val shown = !hide || e == null
            if (shown) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(meta?.optString("name")?.ifEmpty { "Replay" } ?: "Replay", style = sx(14f, FontWeight.Bold, color = RpInk), maxLines = 1)
                if (wide) Text("Tap the picture to hide or show these bars", style = sx(11f, color = RpInk.copy(alpha = .55f)), modifier = Modifier.padding(start = 0.dp))
                Spacer(Modifier.weight(1f))
                RpPill(false, { pause(); onClose() }) { Ico(InkIc.I_stop, 14.dp, RpInk, 1.7f); Text("Stop", style = sx(14f, color = RpInk)) }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (e != null) Canvas2(Modifier.fillMaxSize().clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { hide = !hide }, e, t, dens)
                else Text("Opening replay…", style = sx(14f, color = RpInk.copy(alpha = .55f)), modifier = Modifier.align(Alignment.Center))
            }
            if (!hide && e != null) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RpPill(true, { if (playing) pause() else play() }) { Ico(if (playing) InkIc.I_pause else InkIc.I_play, 16.dp, CColor.White, 1.7f); Text(if (playing) "Pause" else "Play", style = sx(14f, color = CColor.White)) }
                InkSlider(t.toFloat(), { seek(it.toLong()) }, valueRange = 0f..maxOf(1L, dur).toFloat(), modifier = Modifier.weight(1f))
                RpPill(false, { spd = SPS[(SPS.indexOf(spd) + 1) % SPS.size]; ctx.getSharedPreferences("inkset", 0).edit().putFloat("rpspd", spd).apply(); t0 = t; clock0 = SystemClock.uptimeMillis(); try { if (mp?.isPlaying == true) mp?.playbackParams = PlaybackParams().setSpeed(spd).setPitch(1f) } catch (x: Exception) { } }) {
                    Text((if (spd % 1f == 0f) spd.toInt().toString() else spd.toString()) + "×", style = sx(14f, color = RpInk))
                }
                Text(AudioStore.fmt((t / 1000).toInt()) + " / " + AudioStore.fmt((dur / 1000).toInt()), style = sx(13f, FontWeight.SemiBold, Plex, RpInk), modifier = Modifier.widthIn(min = 84.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
        }
    }
}

private val RpInk = CColor(0xFFF2F2F7)
private val RpBlue = CColor(0xFF0A84FF)

@Composable
private fun RpPill(primary: Boolean, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.height(38.dp).clip(RoundedCornerShape(50)).background(if (primary) RpBlue else CColor(0xFF2C2C2E)).clickable(onClick = onClick).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
private fun Canvas2(modifier: Modifier, e: ReplayEngine, t: Long, dens: Float) {
    androidx.compose.foundation.Canvas(modifier.clipToBounds()) {
        drawIntoCanvas { cv -> e.draw(cv.nativeCanvas, t, size.width, size.height, dens) }
    }
}

/** The Replay button's window: your replays in this note and a button to record a new one. */
@Composable
fun ReplayStartDialog(uid: String, noteId: String, onRecord: () -> Unit, onPlay: (String) -> Unit, onKilled: (String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var rev by remember { mutableStateOf(0) }
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var del by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(rev) {
        withContext(Dispatchers.IO) {
            val m = LinkedHashMap<String, JSONObject>(); val rp = HashSet<String>()
            AudioStore.all(ctx).forEach { m[it.optString("id")] = it; if (AudioStore.hasRp(ctx, it.optString("id"))) rp.add(it.optString("id")) }
            for ((cid, j) in AudioCloud.list(uid)) { if (cid.endsWith(".rp")) rp.add(cid.removeSuffix(".rp")) else if (j.optString("k") == "a" && !m.containsKey(cid)) m[cid] = JSONObject(j.toString()).put("id", cid) }
            items = m.values.filter { rp.contains(it.optString("id")) && it.optString("note") == noteId }.sortedByDescending { it.optLong("ts") }
        }
    }
    InkDialog(onDismiss) {
        Column(Modifier.heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.78f).dp)) {
            Text("Replay", style = sx(20f, FontWeight.Bold, Syne)); Spacer(Modifier.height(6.dp))
            Text("Record your voice while you write, draw, zoom and move around. Playing it back shows the same writing and movements with your voice. It is not a video, so it takes very little space.", style = sx(12.5f, color = DkMuted))
            Spacer(Modifier.height(10.dp)); InkBtn("Record a new replay", true, onRecord)
            Spacer(Modifier.height(8.dp))
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (items.isEmpty()) Text("No replays in this note yet.", style = sx(13f, color = DkMuted))
                for (c in items) key(c.optString("id")) {
                    val id = c.optString("id"); var nm by remember(id) { mutableStateOf(c.optString("name", "Replay")) }
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.height(36.dp).clip(RoundedCornerShape(50)).background(IT.line).clickable { onPlay(id) }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { InkIcon("play", 14.dp, IT.ink); Text("Play", style = ix(14f, color = IT.ink)) }
                        androidx.compose.foundation.text.BasicTextField(nm, { nm = it.take(60); AudioSync.rename(ctx, uid, id, nm.ifEmpty { "Replay" }) }, textStyle = sx(14f), singleLine = true, cursorBrush = androidx.compose.ui.graphics.SolidColor(CColor.White), modifier = Modifier.weight(1f).background(CColor(0x14FFFFFF), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 9.dp))
                        Text(AudioStore.fmt(c.optInt("dur")), style = sx(12f, family = Plex, color = DkMuted))
                        VB("trash", "Delete replay", 36.dp, VDanger) { del = id }
                    }
                }
            }
            Spacer(Modifier.height(8.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Close", true, onDismiss) }
        }
    }
    del?.let { id -> ConfirmDialog("Delete this replay?", "The voice and the movements are deleted. This cannot be brought back.", "Delete", "Cancel", { AudioSync.kill(ctx, uid, id); onKilled(id); del = null; scope.launch { delay(500); rev++ } }, { del = null }) }
}
