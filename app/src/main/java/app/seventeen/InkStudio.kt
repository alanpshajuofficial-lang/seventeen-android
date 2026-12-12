@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.seventeen

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.media.PlaybackParams
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/* ======== Seventeen Studio: one full-screen place to record, play and manage voice recordings (same as the website) ======== */

internal val StBg = Color(0xFF0A0A0D)
internal val StAcc = Color(0xFFB196FF)
internal val StRed = Color(0xFFFF453A)
internal val StGlass = Color(0x0DFFFFFF)
internal val StEdge = Color(0x14FFFFFF)
internal val StMut = Color(0xFF8B93A4)
internal val StInk = Color(0xFFF2F2F7)

/** The shape of a recording: the loudest point in every 10 ms. */
class StPeaks(val p: FloatArray, val dur: Float)

private class StRow(val id: String, val name: String, val dur: Int, val size: Long, val ts: Long, val mine: Boolean)

private fun stDecode(f: File): StPeaks? {
    val ex = MediaExtractor()
    try {
        ex.setDataSource(f.absolutePath)
        var ti = -1; var fmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) { val tf = ex.getTrackFormat(i); if ((tf.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { ti = i; fmt = tf; break } }
        if (ti < 0 || fmt == null) return null
        ex.selectTrack(ti)
        val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(fmt, null, null, 0); codec.start()
        var sr = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
        var ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
        val info = MediaCodec.BufferInfo()
        var inDone = false; var outDone = false
        var out = FloatArray(4096); var n = 0
        var cur = 0f; var cnt = 0
        val t0 = System.currentTimeMillis()
        while (!outDone) {
            if (System.currentTimeMillis() - t0 > 60000) break
            if (!inDone) {
                val ii = codec.dequeueInputBuffer(5000)
                if (ii >= 0) {
                    val ib = codec.getInputBuffer(ii)!!
                    val sz = ex.readSampleData(ib, 0)
                    if (sz < 0) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                    else { codec.queueInputBuffer(ii, 0, sz, ex.sampleTime, 0); ex.advance() }
                }
            }
            val oi = codec.dequeueOutputBuffer(info, 5000)
            if (oi >= 0) {
                val ob = codec.getOutputBuffer(oi)
                if (ob != null && info.size > 0) {
                    ob.position(info.offset); ob.limit(info.offset + info.size)
                    val sb = ob.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                    val bk = maxOf(1, sr / 100)
                    var i = 0; val total = sb.remaining()
                    while (i + ch <= total) {
                        var m = 0
                        for (c in 0 until ch) { val v = Math.abs(sb.get(i + c).toInt()); if (v > m) m = v }
                        val fv = m / 32768f
                        if (fv > cur) cur = fv
                        cnt++; i += ch
                        if (cnt >= bk) { if (n == out.size) out = out.copyOf(n * 2); out[n++] = cur; cur = 0f; cnt = 0 }
                    }
                }
                codec.releaseOutputBuffer(oi, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
            } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val of = codec.outputFormat
                if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            }
        }
        if (cnt > 0) { if (n == out.size) out = out.copyOf(n + 1); out[n++] = cur }
        try { codec.stop() } catch (e: Exception) { }
        try { codec.release() } catch (e: Exception) { }
        return StPeaks(out.copyOf(n), n / 100f)
    } catch (e: Exception) { return null } finally { try { ex.release() } catch (e: Exception) { } }
}

private fun stSilence(pk: StPeaks?): List<Pair<Float, Float>> {
    val p = pk?.p ?: return emptyList()
    val out = ArrayList<Pair<Float, Float>>(); var st = -1
    for (i in 0..p.size) {
        val quiet = i < p.size && p[i] < .015f
        if (quiet && st < 0) st = i
        if (!quiet && st >= 0) { if (i - st >= 60) out.add(((st + 15) / 100f) to (i / 100f)); st = -1 }
    }
    return out
}

/** Plays one recording with seeking and speed (the voice keeps its pitch). */
internal class StPlayer {
    var mp: MediaPlayer? = null
    fun load(f: File): Boolean { release(); return try { val m = MediaPlayer(); m.setDataSource(f.absolutePath); m.prepare(); mp = m; true } catch (e: Exception) { mp = null; false } }
    val dur: Float get() = try { (mp?.duration ?: 0) / 1000f } catch (e: Exception) { 0f }
    val pos: Float get() = try { (mp?.currentPosition ?: 0) / 1000f } catch (e: Exception) { 0f }
    val isPlaying: Boolean get() = try { mp?.isPlaying == true } catch (e: Exception) { false }
    fun seek(s: Float) { try { mp?.seekTo((s * 1000).toInt()) } catch (e: Exception) { } }
    fun speed(v: Float) { try { val m = mp ?: return; if (m.isPlaying) m.playbackParams = PlaybackParams().setSpeed(v).setPitch(1f) } catch (e: Exception) { } }
    fun play(v: Float) { try { mp?.start(); speed(v) } catch (e: Exception) { } }
    fun pause() { try { mp?.pause() } catch (e: Exception) { } }
    fun release() { try { mp?.release() } catch (e: Exception) { }; mp = null }
}

/** What the overview strip keeps between frames. */
private class OvCache { var pk: StPeaks? = null; var w = 0f; var h = 0f; var hs = FloatArray(0) }

internal fun stFmt(t: Float): String { val x = maxOf(0f, t); val m = (x / 60).toInt(); val s = x - m * 60; return "$m:" + "%02d".format(s.toInt()) + "." + ((s % 1f) * 10).toInt() }
internal fun stAmp(m: Float): Float = minOf(1f, Math.pow(m.toDouble(), .65).toFloat() * 1.6f)

private fun DrawScope.stWave(pk: StPeaks?, now: Float, pps: Float, rec: Boolean, flags: List<Float>, dens: Float, levels: List<Float>, paint: android.graphics.Paint, hxFrac: Float = .5f, vt: Float = 0f, s0: Float = -1f, s1: Float = -1f, sp: List<Float> = emptyList(), actA: Float = -1f, actB: Float = -1f, gTrim: FloatArray? = null, gMove: FloatArray? = null, vr: (Float) -> Float = { it }) {
    val W = size.width; val H = size.height; val ax = 18f * dens; val hh = H - ax; val mid = hh / 2f
    val hx = W * hxFrac
    val pxs = pps * dens; val st = 5f * dens; val bw = 3f * dens
    drawRect(Color(0x1AFFFFFF), Offset(0f, mid), Size(W, 1f))
    val dtb = st / pxs
    var kk = Math.floor(((now - hx / pxs) / dtb).toDouble()).toLong()
    while (true) {
        val t0 = kk * dtb; val x = hx + (t0 - now) * pxs; kk++
        if (x >= W) break
        if (x < -bw) continue
        val t1 = t0 + dtb
        if (t0 >= 0f) {
            var m = 0f; var ok = false
            if (rec) {
                val r0 = if (t0 < vt) vr(t0) else -1f
                if (r0 >= 0f) { val i0 = (r0 / .04f).toInt(); val i1 = maxOf(i0 + 1, Math.ceil(((r0 + t1 - t0) / .04f).toDouble()).toInt()); var k = i0; while (k < i1 && k < levels.size) { ok = true; if (levels[k] > m) m = levels[k]; k++ } }
            } else if (pk != null) {
                val i0 = (t0 * 100).toInt(); val i1 = maxOf(i0 + 1, Math.ceil((t1 * 100f).toDouble()).toInt())
                if (i0 < pk.p.size) { var k = i0; while (k < i1 && k < pk.p.size) { ok = true; if (pk.p[k] > m) m = pk.p[k]; k++ } }
            }
            if (ok || (pk == null && !rec)) {
                val h = maxOf(3f * dens, stAmp(m) * hh * .9f)
                val fade = maxOf(0f, minOf(1f, x / (46f * dens), (W - x) / (46f * dens)))
                val base = if (rec) (if (t0 < now) StRed else Color(0x52FF453A)) else if (x < hx) StInk else Color(0x5CF2F2F7)
                drawRoundRect(base.copy(alpha = base.alpha * fade), Offset(x, mid - h / 2f), Size(bw, h), CornerRadius(1.5f * dens))
            }
        }
    }
    if (!rec && sp.isNotEmpty()) {
        if (actB > actA) { val xa = hx + (actA - now) * pxs; val xb = hx + (actB - now) * pxs; drawRect(Color(0x3DB196FF), Offset(xa, 0f), Size(xb - xa, hh)); drawRect(Color(0xE6B196FF), Offset(xa + dens, dens), Size(xb - xa - 2f * dens, hh - 2f * dens), style = androidx.compose.ui.graphics.drawscope.Stroke(2f * dens))
            if (xb - xa > 40f * dens) { drawRoundRect(Color(0xD9B196FF), Offset(xa + 6f * dens, hh - 26f * dens), Size(xb - xa - 12f * dens, 20f * dens), CornerRadius(6f * dens)); val cxm = (xa + xb) / 2f; for (d in -1..1) drawRect(Color(0xFF0A0A0D), Offset(cxm + d * 7f * dens - dens / 2f, hh - 21f * dens), Size(dens, 10f * dens)) } }
        val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5f * dens, 4f * dens))
        for (t in sp) {
            val x = hx + (t - now) * pxs; if (x < -10f || x > W + 10f) continue
            drawLine(Color(0xCCFFFFFF), Offset(x, 0f), Offset(x, hh), 1.5f * dens, pathEffect = dash)
            val dm = Path().apply { moveTo(x, 3f * dens); lineTo(x + 7f * dens, 11f * dens); lineTo(x, 19f * dens); lineTo(x - 7f * dens, 11f * dens); close() }
            drawPath(dm, Color.White)
        }
        if (gTrim != null && Math.abs(gTrim[1] - gTrim[0]) >= .05f) { val xa = hx + (minOf(gTrim[0], gTrim[1]) - now) * pxs; val xb = hx + (maxOf(gTrim[0], gTrim[1]) - now) * pxs; drawRect(Color(0x4DFF453A), Offset(xa, 0f), Size(xb - xa, hh)); drawRect(Color(0xFFFF453A), Offset(hx + (gTrim[1] - now) * pxs - dens, 0f), Size(2f * dens, hh)) }
        if (gMove != null && Math.abs(gMove[2]) >= .03f) { val xa = hx + (gMove[0] + gMove[2] - now) * pxs; val xb = hx + (gMove[1] + gMove[2] - now) * pxs; drawRect(Color(0x29FFFFFF), Offset(xa, 0f), Size(xb - xa, hh)); drawRect(Color.White, Offset(xa, dens), Size(xb - xa, hh - 2f * dens), style = androidx.compose.ui.graphics.drawscope.Stroke(2f * dens)) }
    }
    if (s0 >= 0f && s1 > s0) {
        val xa = hx + (s0 - now) * pxs; val xb = hx + (s1 - now) * pxs
        drawRect(Color(0x26FFD60A), Offset(xa, 0f), Size(xb - xa, hh))
        for (xx in floatArrayOf(xa, xb)) { drawRect(Color(0xFFFFD60A), Offset(xx - dens, 0f), Size(2f * dens, hh)); drawCircle(Color(0xFFFFD60A), 8f * dens, Offset(xx, hh / 2f)) }
    }
    for (t in flags) {
        val fx = hx + (t - now) * pxs
        if (fx < 0f || fx > W) continue
        val tri = Path().apply { moveTo(fx - 5f * dens, 0f); lineTo(fx + 5f * dens, 0f); lineTo(fx, 8f * dens); close() }
        drawPath(tri, Color(0xFFFFD60A)); drawRect(Color(0xFFFFD60A), Offset(fx - .5f * dens, 0f), Size(1f * dens, hh))
    }
    // time marks along the bottom
    val steps = floatArrayOf(.5f, 1f, 2f, 5f, 10f, 15f, 30f, 60f, 120f, 300f, 600f)
    var sp = 600f; for (s in steps) if (s * pxs >= 72f * dens) { sp = s; break }
    val tL = now - hx / pxs; val tR = now + (W - hx) / pxs
    var t = Math.ceil((maxOf(0f, tL) / sp).toDouble()).toFloat() * sp
    while (t < tR) {
        val tx = hx + (t - now) * pxs
        drawRect(Color(0x6BFFFFFF), Offset(tx, hh + 1f), Size(1f, 4f * dens))
        val mm = (t / 60).toInt(); val ss = Math.round(t - mm * 60)
        drawContext.canvas.nativeCanvas.drawText("$mm:" + "%02d".format(ss), tx + 3f * dens, H - 2f * dens, paint)
        t += sp
    }
    val pc = if (rec) StRed else StAcc
    drawRect(pc, Offset(hx - 1f * dens, 0f), Size(2f * dens, hh)); drawCircle(pc, 4f * dens, Offset(hx, 3f * dens))
}

@Composable
internal fun StBtn(text: String, icon: String? = null, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, danger: Boolean = false, red: Boolean = false, small: Boolean = false, on: Boolean = false, enabled: Boolean = true) {
    val bg = if (primary) StAcc else if (red) StRed else if (on) Color(0x38B196FF) else Color(0x12FFFFFF)
    val fg = if (primary) Color(0xFF0B0716) else if (red) Color.White else if (danger) Color(0xFFFF6B61) else if (on) Color(0xFFD9CCFF) else StInk
    Row(modifier.alpha(if (enabled) 1f else .35f).height(if (small) 34.dp else 40.dp).clip(RoundedCornerShape(50)).background(bg).clickable(enabled = enabled, onClick = onClick).padding(horizontal = if (small) 14.dp else 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)) {
        if (icon != null) InkIcon(icon, 16.dp, fg)
        Text(text, style = ix(if (small) 13f else 14f, if (primary || red) FontWeight.SemiBold else FontWeight.Normal, color = fg))
    }
}

@Composable
internal fun StRound(icon: String, desc: String, size: androidx.compose.ui.unit.Dp = 40.dp, big: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).background(if (big) StInk else Color(0x12FFFFFF)).semantics { contentDescription = desc }.clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        InkIcon(icon, if (big) 22.dp else 20.dp, if (big) Color(0xFF111111) else StInk)
    }
}

@Composable
internal fun StTile(icon: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, danger: Boolean = false, enabled: Boolean = true) {
    val fg = if (danger) Color(0xFFFF6B61) else StInk
    Column(modifier.alpha(if (enabled) 1f else .35f).heightIn(min = 64.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x12FFFFFF)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 4.dp, vertical = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        InkIcon(icon, 20.dp, fg)
        Text(label, style = ix(11.5f, color = fg), textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun StDock(icon: String, label: String, onClick: () -> Unit, badge: Int = 0, enabled: Boolean = true) {
    Column(Modifier.alpha(if (enabled) 1f else .3f).clip(RoundedCornerShape(14.dp)).clickable(enabled = enabled, onClick = onClick).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(56.dp)) {
            Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0x17FFFFFF)), contentAlignment = Alignment.Center) { InkIcon(icon, 22.dp, StInk) }
            if (badge > 0) Box(Modifier.align(Alignment.TopEnd).offset(3.dp, (-3).dp).defaultMinSize(18.dp, 18.dp).clip(CircleShape).background(Color(0xFFFFD60A)), contentAlignment = Alignment.Center) { Text("$badge", style = ix(11f, FontWeight.Bold, Plex, Color(0xFF1A1400))) }
        }
        Text(label, style = ix(12f, color = Color(0xFFC9CED8)))
    }
}

@Composable
private fun StField(initial: String, desc: String, hint: String, big: Boolean, key: Any?, onCommit: (String) -> Unit, modifier: Modifier = Modifier) {
    var t by remember(key) { mutableStateOf(initial) }
    BasicTextField(t, { t = it.take(60); onCommit(t) }, textStyle = if (big) ix(24f, FontWeight.Bold, Syne, StInk) else ix(14f, color = StInk), singleLine = true, cursorBrush = SolidColor(StAcc),
        modifier = modifier.semantics { contentDescription = desc },
        decorationBox = { inner ->
            Box(Modifier.then(if (big) Modifier.padding(vertical = 4.dp) else Modifier.background(Color(0x0DFFFFFF), RoundedCornerShape(12.dp)).border(1.dp, Color(0x17FFFFFF), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp))) {
                if (t.isEmpty()) Text(hint, style = ix(if (big) 24f else 14f, color = StMut))
                inner()
            }
        })
}

/** The Studio: your recordings on the left, the open one (or a live recording) on the right. Phones show one at a time. */
@Composable
fun VoiceStudio(uid: String, marker: JSONObject, noteId: String, pageId: String, askMic: (RecTarget) -> Unit, onChanged: (JSONObject) -> Unit, onDismiss: () -> Unit, targets: List<JSONObject> = listOf(marker), toast: (String) -> Unit) {
    val isM = marker.optString("t") == "vo"
    val ctx = LocalContext.current
    val dens = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val wide = LocalConfiguration.current.screenWidthDp > 820
    var rev by remember { mutableStateOf(0) }
    var mname by remember { mutableStateOf(marker.optString("name")) }
    var cid by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf(false) }
    var flt by remember { mutableStateOf("") }
    val player = remember { StPlayer() }
    var peaks by remember { mutableStateOf<StPeaks?>(null) }
    var flags by remember { mutableStateOf<List<Float>>(emptyList()) }
    var ph by remember { mutableStateOf(0f) }
    var pps by remember { mutableStateOf(90f) }
    var playing by remember { mutableStateOf(false) }
    var skip by remember { mutableStateOf(false) }
    var spd by remember { mutableStateOf(ctx.getSharedPreferences("inkset", 0).getFloat("stspd", 1f)) }
    var delArm by remember { mutableStateOf(false) }
    var nowRec by remember { mutableStateOf(0f) }
    var rv by remember { mutableStateOf<Float?>(null) }
    var lvS by remember { mutableStateOf(0f) }
    var ed by remember { mutableStateOf<EdState?>(null) }
    var sheet by remember { mutableStateOf<String?>(null) }
    var busyMsg by remember { mutableStateOf<String?>(null) }
    var pend by remember { mutableStateOf<(() -> Unit)?>(null) }
    var stopAt by remember { mutableStateOf(-1f) }
    var eRec by remember { mutableStateOf(false) }
    var eIns by remember { mutableStateOf(false) }
    var addMode by remember { mutableStateOf("ins") }
    var advOn by remember { mutableStateOf(false) }
    var advIncoming by remember { mutableStateOf<Pair<String, FloatArray>?>(null) }
    var advBack by remember { mutableStateOf(0) }
    var gTrim by remember { mutableStateOf<FloatArray?>(null) }
    var gMove by remember { mutableStateOf<FloatArray?>(null) }
    var eRecN by remember { mutableStateOf(0) }
    var eRecFrom by remember { mutableStateOf(0f) }
    var eRecJob by remember { mutableStateOf<kotlinx.coroutines.Deferred<FloatArray>?>(null) }
    val eStop = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    var recPlay by remember { mutableStateOf(false) }
    var recMp by remember { mutableStateOf<MediaPlayer?>(null) }
    var selMode by remember { mutableStateOf(false) }
    var selIds by remember { mutableStateOf(setOf<String>()) }
    var pendIds by remember { mutableStateOf<List<String>>(emptyList()) }
    val haptic = LocalHapticFeedback.current
    val names = remember { mutableStateMapOf<String, String>() }
    val tids = targets.map { it.optString("id") }
    val recMine = Rec.st != "idle" && (Rec.target?.ids ?: emptyList<String>()) == tids
    val SPS = listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f)
    val axisPaint = remember { android.graphics.Paint().apply { color = 0x6BFFFFFF; isAntiAlias = true; typeface = android.graphics.Typeface.MONOSPACE } }
    axisPaint.textSize = 10f * dens

    fun rowsNow(): List<StRow> {
        val mineIds = targets.flatMap { InkRepo.auList(it) }.distinct()
        val others = AudioStore.all(ctx).map { it.optString("id") }.filter { id -> id.isNotEmpty() && id !in mineIds && AudioStore.meta(ctx, id)?.optString("note") == noteId && !AudioStore.hasRp(ctx, id) }
        fun row(id: String, mine: Boolean): StRow { val m = AudioStore.meta(ctx, id); return StRow(id, m?.optString("name")?.ifEmpty { "Voice" } ?: "Voice", m?.optInt("dur", 0) ?: 0, if (AudioStore.has(ctx, id)) AudioStore.file(ctx, id).length() else 0L, m?.optLong("ts", 0L) ?: 0L, mine) }
        return mineIds.map { row(it, true) }.sortedByDescending { it.ts } + others.map { row(it, false) }.sortedByDescending { it.ts }
    }
    val rows = remember(rev, Rec.st) { rowsNow() }
    LaunchedEffect(rev) {
        for (r in rows) if (r.mine && !AudioStore.has(ctx, r.id)) { val ok = withContext(Dispatchers.IO) { AudioCloud.ensure(ctx, uid, r.id) }; if (ok) rev++ }
    }
    val sil = remember(peaks) { stSilence(peaks) }
    fun durNow(): Float { val pk = peaks; if (pk != null && pk.dur > 0f) return pk.dur; val d = player.dur; if (d > 0f) return d; return (AudioStore.meta(ctx, cid ?: "")?.optInt("dur", 0) ?: 0).toFloat() }
    fun stopAll() { player.release(); playing = false }
    fun open(id: String) {
        ClipPlayer.stop(); stopAll(); ed = null; cid = id; detail = true; delArm = false; peaks = null; ph = 0f
        val fl = AudioStore.meta(ctx, id)?.optJSONArray("flags")
        flags = if (fl == null) emptyList() else (0 until fl.length()).map { fl.optDouble(it).toFloat() }
        scope.launch { val pk = withContext(Dispatchers.IO) { stDecode(AudioStore.file(ctx, id)) }; if (cid == id) peaks = pk }
    }
    fun startP() {
        if (ph >= durNow() - .05f) ph = 0f
        player.seek(ph); player.mp?.setOnCompletionListener { playing = false; ph = player.dur }
        player.play(spd); playing = true
    }
    fun play() {
        if (Rec.st != "idle") { toast("Stop recording first."); return }
        val id = cid ?: return
        val e = ed
        if (e != null) {
            if (player.mp != null) { startP(); return }
            scope.launch { val wf = withContext(Dispatchers.IO) { AudioEd.writeWav(ctx, e.d) }; if (!player.load(wf)) { toast("Could not play that."); return@launch }; startP() }
            return
        }
        if (player.mp == null && !player.load(AudioStore.file(ctx, id))) { toast("That recording is not on this phone yet."); return }
        startP()
    }
    fun pauseP() { player.pause(); playing = false; stopAt = -1f }
    fun seekTo(t: Float) { ph = t.coerceIn(0f, durNow()); player.seek(ph) }
    fun goBack() { stopAll(); cid = null; detail = false; delArm = false }

    // ---- editing (same tools as the website): every change makes a new copy, so Undo and Redo are exact ----
    fun guard(fn: () -> Unit) { val e = ed; if (e == null || !e.dirty) fn() else { pend = fn; sheet = "discard" } }
    fun recPlayStop() { recPlay = false; val m = recMp; recMp = null; try { m?.release() } catch (x: Exception) { } }
    // listen back to what is recorded so far (while paused), from the playhead, to find the spot to replace
    fun recPlayStart() {
        val f = Rec.file ?: return; if (Rec.st != "pause" || recPlay) return
        val tot = Rec.vTotal(); val rr = rv; val v0 = if (rr == null || rr >= tot - .3f) 0f else rr
        val segs = ArrayList<FloatArray>(); var a = 0f
        for (p in Rec.pc) { val l = Rec.len(p); if (v0 >= a + l) { a += l; continue }; val off = maxOf(0f, v0 - a); val end = if (p[1] < 0) Rec.now() else p[1]; if (end - (p[0] + off) > .02f) segs.add(floatArrayOf(p[0] + off, end, a + off)); a += l }
        if (segs.isEmpty()) { toast("Nothing to play from there."); return }
        recPlay = true
        scope.launch {
            val mp = MediaPlayer(); recMp = mp
            try {
                mp.setDataSource(f.absolutePath); withContext(Dispatchers.IO) { mp.prepare() }
                mp.seekTo((segs[0][0] * 1000).toLong(), MediaPlayer.SEEK_CLOSEST); mp.start(); delay(160)
                var i = 0
                while (recPlay && recMp === mp && Rec.st == "pause") {
                    androidx.compose.runtime.withFrameNanos { }
                    val raw = mp.currentPosition / 1000f; val s = segs[i]
                    if (raw >= s[1] - .03f) { i++; if (i >= segs.size) { rv = (s[2] + (s[1] - s[0])).coerceIn(0f, tot); break }; mp.seekTo((segs[i][0] * 1000).toLong(), MediaPlayer.SEEK_CLOSEST); delay(160); continue }
                    rv = (s[2] + (raw - s[0])).coerceIn(0f, tot)
                }
            } catch (x: Exception) { toast("Could not play that just yet. Try again in a moment.") }
            finally { try { mp.release() } catch (x: Exception) { }; if (recMp === mp) recMp = null; recPlay = false }
        }
    }
    fun eRecAbort() { eStop.set(true); eRecJob = null; eRec = false }
    fun leaveEdit() = guard { eRecAbort(); stopAll(); val id = cid; ed = null; if (id != null) open(id) }
    fun edSet(e: EdState, d: FloatArray, fl: List<Float>, s0: Float, s1: Float, at: Float? = null, sy: List<DoubleArray>? = null, sp: List<Float>? = null) {
        stopAll(); e.d = d; e.fl = fl; if (sy != null) e.sy = sy; val dd = d.size.toFloat() / SRE; if (sp != null) e.sp = sp; e.sp = e.sp.sorted().filter { it > .04f && it < dd - .04f }; if (s0 >= 0f && s1 > s0) { e.s0 = s0; e.s1 = minOf(s1, dd) } else { e.s0 = 0f; e.s1 = dd }; e.dirty = true; e.hv++
        peaks = AudioEd.peaks(d); ph = (at ?: ph).coerceIn(0f, d.size.toFloat() / SRE)
    }
    fun edDo(e: EdState, d: FloatArray, fl: List<Float>, s0: Float, s1: Float, at: Float? = null, sy: List<DoubleArray>? = null, sp: List<Float>? = null) {
        e.hist.add(e.snap()); e.redo.clear()
        while (e.hist.size > 12 || (e.hist.size > 1 && e.hist.sumOf { it.d.size.toLong() } > 24_000_000L)) e.hist.removeAt(0)
        edSet(e, d, fl, s0, s1, at, sy, sp)
    }
    fun edUndo(e: EdState) { if (eRec || e.hist.isEmpty()) return; val h = e.hist.removeAt(e.hist.size - 1); e.redo.add(e.snap()); edSet(e, h.d, h.fl, h.s0, h.s1, null, h.sy, h.sp) }
    fun edRedo(e: EdState) { if (eRec || e.redo.isEmpty()) return; val h = e.redo.removeAt(e.redo.size - 1); e.hist.add(e.snap()); edSet(e, h.d, h.fl, h.s0, h.s1, null, h.sy, h.sp) }
    fun edA(e: EdState) = (e.s0 * SRE).toInt().coerceIn(0, e.d.size)
    fun edB(e: EdState) = (e.s1 * SRE).toInt().coerceIn(0, e.d.size)
    fun enterEdit() {
        val id = cid ?: return
        if (Rec.st != "idle") { toast("Stop recording first."); return }
        val f = AudioStore.file(ctx, id); if (!f.exists()) { toast("That recording is not on this phone yet."); return }
        stopAll(); busyMsg = "Opening…"
        val nm = names[id] ?: rows.firstOrNull { it.id == id }?.name ?: "Voice"
        scope.launch {
            val d = withContext(Dispatchers.IO) { AudioEd.decode(f) }
            busyMsg = null
            if (d == null || d.isEmpty()) { toast("This recording cannot be opened for editing."); return@launch }
            val e = EdState(id, nm); e.d = d; e.fl = flags; e.sy = Sy.parse(AudioStore.meta(ctx, id)?.optJSONArray("sy")); e.s0 = 0f; e.s1 = e.dur; ed = e; peaks = AudioEd.peaks(d); ph = ph.coerceIn(0f, e.dur)
        }
    }
    fun edAll(e: EdState) = e.s0 < .02f && e.s1 > e.dur - .02f
    fun doTrim(e: EdState) {
        if (eRec) return
        val a = edA(e); val b = edB(e); if (b - a < 64) return
        if (edAll(e)) { toast("Drag the yellow handles first to choose the part to keep."); return }
        val t0 = a.toFloat() / SRE; val t1 = b.toFloat() / SRE
        edDo(e, AudioEd.trim(e.d, a, b), e.fl.filter { it >= t0 && it < t1 }.map { it - t0 }, -1f, -1f, 0f, Sy.keep(e.sy, t0.toDouble(), t1.toDouble()), SpL.keep(e.sp, t0, t1)); toast("Kept only the selection")
    }
    fun doCut(e: EdState) {
        if (eRec) return
        val a = edA(e); val b = edB(e); if (b - a < 64) return
        if (edAll(e)) { toast("Drag the yellow handles first to choose the part to remove."); return }
        val t0 = a.toFloat() / SRE; val t1 = b.toFloat() / SRE; val df = t1 - t0
        edDo(e, AudioEd.cut(e.d, a, b), e.fl.filter { it < t0 || it >= t1 }.map { if (it >= t1) it - df else it }, -1f, -1f, t0, Sy.cut(e.sy, t0.toDouble(), t1.toDouble()), SpL.cut(e.sp, t0, t1)); toast("Cut " + "%.1f".format(df) + " s")
    }
    fun doSilence(e: EdState) { if (eRec) return; val a = edA(e); val b = edB(e); if (b - a < 64) return; edDo(e, AudioEd.silence(e.d, a, b), e.fl, e.s0, e.s1); toast("Made it silent") }
    fun doFade(e: EdState, up: Boolean) {
        if (eRec) return
        val n = e.d.size; val a: Int; val b: Int
        if (e.has && !edAll(e)) { a = edA(e); b = edB(e) } else if (up) { a = 0; b = minOf(n, SRE) } else { a = maxOf(0, n - SRE); b = n }
        if (b - a < 64) return
        edDo(e, AudioEd.fade(e.d, a, b, up), e.fl, e.s0, e.s1); toast(if (edAll(e)) (if (up) "Faded in the first second" else "Faded out the last second") else (if (up) "Faded in" else "Faded out"))
    }
    fun doEnhance(e: EdState) {
        if (eRec) return
        val n = e.d.size; val a = if (e.has) edA(e) else 0; val b = if (e.has) edB(e) else n
        if (b - a < SRE / 5) return
        stopAll(); busyMsg = "Improving the sound…"
        scope.launch {
            val o = withContext(Dispatchers.Default) { AudioEd.enhance(e.d, a, b) }
            busyMsg = null; edDo(e, o, e.fl, e.s0, e.s1); toast("Cleaned up: low rumble removed, quiet gaps turned down, volume brought to a clear level")
        }
    }
    fun addAudio(e: EdState, y: FloatArray, mode: String = addMode) {
        if (eRec) return
        val dt = y.size.toFloat() / SRE
        if (mode == "mix") {
            val at = (ph * SRE).toInt().coerceIn(0, e.d.size); val t0 = at.toFloat() / SRE
            edDo(e, AudioEd.mix(e.d, y, at), e.fl, t0, t0 + dt, t0); toast("Mixed in " + "%.1f".format(dt) + " s on top, from " + stFmt(t0) + ". Undo brings it back."); return
        }
        val at = if (mode == "end") e.d.size else (ph * SRE).toInt().coerceIn(0, e.d.size); val t0 = at.toFloat() / SRE
        val n = AudioEd.insert(e.d, y, at)
        edDo(e, n, e.fl.map { if (it >= t0) it + dt else it }, t0, t0 + dt, t0, Sy.ins(e.sy, t0.toDouble(), dt.toDouble()), SpL.add(SpL.ins(e.sp, t0, dt), listOf(t0, t0 + dt), n.size.toFloat() / SRE))
        toast((if (mode == "end") "Added " + "%.1f".format(dt) + " s of audio at the end" else "Inserted " + "%.1f".format(dt) + " s of audio") + ". It is its own part now.")
    }
    // ---- parts: Split puts a divider in; each part can then be moved, copied, deleted or made louder or quieter, all inside the one recording
    fun edParts(e: EdState): List<FloatArray> { val b = ArrayList<Float>(); b.add(0f); b.addAll(e.sp.sorted()); b.add(e.dur); return (0 until b.size - 1).map { floatArrayOf(b[it], b[it + 1]) } }
    fun edPartAt(e: EdState, t: Float): Int { val p = edParts(e); for (i in p.indices) if (t < p[i][1] - 1e-6f) return i; return p.size - 1 }
    fun edRearr(e: EdState, rs: List<FloatArray>, at: Float, msg: String?) {
        stopAll()
        val idx = rs.map { intArrayOf(Math.round(it[0] * SRE), Math.round(it[1] * SRE)) }
        val n = idx.sumOf { it[1] - it[0] }; val out = FloatArray(n); val st = ArrayList<Float>(); var o = 0
        idx.forEachIndexed { k, r ->
            val a = r[0]; val b = r[1]; st.add(o.toFloat() / SRE); System.arraycopy(e.d, a, out, o, b - a)
            val F = minOf(110, (b - a) shr 1)
            val fi = if (k == 0) a > 0 else idx[k - 1][1] != a; val fo = if (k == idx.size - 1) b < e.d.size else idx[k + 1][0] != b
            if (fi) for (j in 0 until F) out[o + j] *= j.toFloat() / F
            if (fo) for (j in 0 until F) out[o + (b - a) - 1 - j] *= j.toFloat() / F
            o += b - a
        }
        val f = ArrayList<Float>(); for (t in e.fl) rs.forEachIndexed { k, r -> if (t >= r[0] && t < r[1]) f.add(st[k] + t - r[0]) }
        val sy = rs.flatMapIndexed { k, r -> Sy.keep(e.sy, r[0].toDouble(), r[1].toDouble()).map { doubleArrayOf(it[0], it[1], it[2] + st[k]) } }.sortedBy { it[0] }
        val old = ArrayList<Float>(); for (t in e.sp) rs.forEachIndexed { k, r -> if (t > r[0] + .01f && t < r[1] - .01f) old.add(st[k] + t - r[0]) }
        val dd = n.toFloat() / SRE
        edDo(e, out, f.sorted(), 0f, dd, at.coerceIn(0f, dd), sy, SpL.add(SpL.add(emptyList(), st.drop(1), dd), old, dd))
        if (msg != null) toast(msg)
    }
    fun doTrimEdge(e: EdState, i: Int, t0: Float, t: Float) {
        if (eRec) return; val dt = t - t0; if (Math.abs(dt) < .05f) return
        val r = edParts(e).map { floatArrayOf(it[0], it[1]) }
        if (dt > 0) r[i + 1][0] = minOf(r[i + 1][1] - .1f, r[i + 1][0] + dt) else r[i][1] = maxOf(r[i][0] + .1f, r[i][1] + dt)
        edRearr(e, r, t0, if (dt > 0) "Trimmed the start of the chunk. Undo brings it back." else "Trimmed the end of the chunk. Undo brings it back.")
    }
    fun doMoveChunk(e: EdState, a: Float, b: Float, dt: Float) {
        if (eRec || Math.abs(dt) < .03f) return; stopAll()
        val ai = Math.round(a * SRE); val bi = Math.round(b * SRE); val len = bi - ai; val ns = Math.max(0, Math.round((a + dt) * SRE))
        val n = maxOf(e.d.size, ns + len); val out = FloatArray(n); System.arraycopy(e.d, 0, out, 0, e.d.size)
        java.util.Arrays.fill(out, ai, bi, 0f)
        val ch = e.d.copyOfRange(ai, bi); val F = minOf(110, len shr 1); for (k in 0 until F) { val g = k.toFloat() / F; ch[k] *= g; ch[len - 1 - k] *= g }
        System.arraycopy(ch, 0, out, ns, len)
        val dd = n.toFloat() / SRE; val t0 = ns.toFloat() / SRE; val t1 = (ns + len).toFloat() / SRE
        val keep = ArrayList<Float>(e.sp); for (t in listOf(a, b, t0, t1)) if (t > .05f && t < dd - .05f) keep.add(t)
        val o = ArrayList<Float>(); for (t in keep.map { Math.round(it * 1000) / 1000f }.distinct().sorted()) if (o.isEmpty() || t - o.last() > .05f) o.add(t)
        edDo(e, out, e.fl, 0f, dd, t0 + (ph - a).coerceIn(.01f, len.toFloat() / SRE - .01f), null, o)
        toast("Moved the chunk to " + stFmt(t0) + ". Undo brings it back.")
    }
    fun edActPart(e: EdState?): FloatArray? = if (e != null && e.sp.isNotEmpty()) edParts(e)[edPartAt(e, ph)] else null
    fun doSplitHere(e: EdState) {
        if (eRec) return
        val t = ph; val dd = e.dur
        if (t < .15f || t > dd - .15f) { toast("Move the playhead into the middle of the recording first."); return }
        if (e.sp.any { Math.abs(it - t) < .1f }) { toast("There is already a split here."); return }
        edDo(e, e.d, e.fl, e.s0, e.s1, null, null, SpL.add(e.sp, listOf(t), dd))
        toast("Split at " + stFmt(t) + ". The part at the playhead is shaded. Use the buttons below to move, copy, delete or adjust it.")
    }
    fun doPart(e: EdState, op: String) {
        if (eRec) return
        val p = edParts(e); val i = edPartAt(e, ph); val n = p.size
        when (op) {
            "earlier" -> { if (i < 1) return; val r = ArrayList(p); r[i - 1] = p[i]; r[i] = p[i - 1]; edRearr(e, r, p[i - 1][0] + (ph - p[i][0]), "Moved part " + (i + 1) + " earlier") }
            "later" -> { if (i >= n - 1) return; val r = ArrayList(p); r[i] = p[i + 1]; r[i + 1] = p[i]; edRearr(e, r, p[i][0] + (p[i + 1][1] - p[i + 1][0]) + (ph - p[i][0]), "Moved part " + (i + 1) + " later") }
            "dup" -> { if (n < 2) return; val r = ArrayList(p); r.add(i + 1, p[i]); edRearr(e, r, p[i][1] + (ph - p[i][0]), "Copied part " + (i + 1)) }
            "del" -> { if (n < 2) return; edRearr(e, p.filterIndexed { j, _ -> j != i }, p[i][0], "Deleted part " + (i + 1) + ". Undo brings it back.") }
            "quiet", "loud" -> {
                val g = if (op == "quiet") .8f else 1.25f; val a = Math.round(p[i][0] * SRE); val b = Math.round(p[i][1] * SRE)
                val nn = e.d.copyOf(); val F = maxOf(1, minOf(110, (b - a) shr 1))
                for (k in a until b) { var r = 1f; if (a > 0) r = minOf(r, (k - a).toFloat() / F); if (b < nn.size) r = minOf(r, (b - 1 - k).toFloat() / F); val w = 1f + (g - 1f) * maxOf(0f, r); nn[k] = (nn[k] * w).coerceIn(-1f, 1f) }
                edDo(e, nn, e.fl, e.s0, e.s1); toast(if (op == "quiet") "Made the part quieter" else "Made the part louder")
            }
            "join" -> { if (i >= n - 1) return; edDo(e, e.d, e.fl, e.s0, e.s1, null, null, e.sp.sorted().filterIndexed { j, _ -> j != i }); toast("Joined part " + (i + 1) + " and part " + (i + 2)) }
            "sel" -> { e.s0 = p[i][0]; e.s1 = p[i][1] }
        }
    }
    fun attachNew(ids: List<String>, removeId: String?) {
        targets.forEach { o -> var l = InkRepo.auList(o); if (removeId != null) l = l.filter { it != removeId }; InkRepo.setAu(o, l + ids); onChanged(o) }
        ids.forEach { AudioSync.upload(ctx, uid, it) }
        if (removeId != null) { if (ClipPlayer.owner == removeId) ClipPlayer.stop(); AudioSync.kill(ctx, uid, removeId) }
    }
    val micAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> if (ok) toast("Microphone allowed. Tap the red button again.") else toast("Allow the microphone to record.") }
    fun eRecStart(e: EdState) {
        if (Rec.st != "idle") { toast("Stop the other recording first."); return }
        if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) { micAsk.launch(android.Manifest.permission.RECORD_AUDIO); return }
        stopAll(); ClipPlayer.stop(); eStop.set(false); eRecFrom = ph; eRecN = 0; eRec = true
        eRecJob = scope.async(Dispatchers.IO) {
            val sr = 44100
            val mb = android.media.AudioRecord.getMinBufferSize(sr, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT)
            val ar = try { android.media.AudioRecord(android.media.MediaRecorder.AudioSource.MIC, sr, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, maxOf(mb, sr)) } catch (x: Exception) { null }
            if (ar == null || ar.state != android.media.AudioRecord.STATE_INITIALIZED) { try { ar?.release() } catch (x: Exception) { }; return@async FloatArray(0) }
            var out = FloatArray(SRE * 30); var n = 0; val sb = ShortArray(2048)
            try {
                ar.startRecording()
                while (!eStop.get()) {
                    val r = ar.read(sb, 0, sb.size)
                    if (r < 0) break
                    val m = r / 2; if (m == 0) continue
                    if (n + m + 1 > out.size) out = out.copyOf(maxOf(out.size * 2, n + m + 1))
                    for (i in 0 until m) out[n + i] = (sb[2 * i] + sb[2 * i + 1]) / 65536f
                    n += m; eRecN = n * 2
                }
            } finally { try { ar.stop() } catch (x: Exception) { }; ar.release() }
            out.copyOf(n)
        }
    }
    fun eRecStop(e: EdState?, keep: Boolean) {
        val job = eRecJob ?: return; eStop.set(true); eRecJob = null
        scope.launch {
            val y = try { job.await() } catch (x: Exception) { FloatArray(0) }
            eRec = false
            if (!keep || e == null) return@launch
            if (y.size < SRE / 5) { toast(if (y.isEmpty()) "Could not use the microphone." else "Nothing was recorded."); return@launch }
            val at = (eRecFrom * SRE).toInt().coerceIn(0, e.d.size); ph = eRecFrom
            if (eIns) addAudio(e, y, "ins") else { val t0 = at.toFloat() / SRE; val dt = y.size.toFloat() / SRE; edDo(e, AudioEd.overwrite(e.d, y, at), e.fl, t0, t0 + dt, t0, e.sy); toast("Recorded over " + "%.1f".format(dt) + " s. Undo brings it back.") }
        }
    }
    fun shareMany(ids: List<String>) {
        try {
            val dir = File(ctx.cacheDir, "ink"); dir.mkdirs()
            val uris = ArrayList<android.net.Uri>()
            for (id in ids) {
                val src = AudioStore.file(ctx, id); if (!src.exists()) continue
                val nm = (names[id] ?: rows.firstOrNull { it.id == id }?.name ?: "Voice").replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "Voice" }
                val f = File(dir, nm + "-" + id.takeLast(4) + ".m4a"); src.copyTo(f, true)
                uris.add(androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f))
            }
            if (uris.isEmpty()) { toast("Those recordings are not on this phone yet."); return }
            val i = if (uris.size == 1) android.content.Intent(android.content.Intent.ACTION_SEND).setType("audio/*").putExtra(android.content.Intent.EXTRA_STREAM, uris[0])
            else android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).setType("audio/*").putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, uris)
            i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(android.content.Intent.createChooser(i, "Share audio"))
        } catch (x: Exception) { toast("Could not share those recordings.") }
    }
    fun deleteMany(ids: List<String>) {
        stopAll()
        for (id in ids) {
            targets.forEach { o -> InkRepo.setAu(o, InkRepo.auList(o).filter { it != id }); onChanged(o) }
            if (ClipPlayer.owner == id) ClipPlayer.stop()
            AudioSync.kill(ctx, uid, id)
        }
        selMode = false; selIds = emptySet(); rev++
        if (cid != null && cid in ids) { cid = null; if (!wide) detail = false else rowsNow().firstOrNull { it.id !in ids }?.let { open(it.id) } }
        toast(if (ids.size == 1) "Recording deleted" else ids.size.toString() + " recordings deleted")
    }
    fun mergeMany(ids: List<String>) {
        val cs = ids.mapNotNull { id -> rows.firstOrNull { it.id == id } }.sortedBy { it.ts }
        if (cs.size < 2) return
        stopAll(); busyMsg = "Merging…"
        scope.launch {
            val nid = withContext(Dispatchers.IO) {
                val parts = ArrayList<FloatArray>(); var tot = 0
                for (c in cs) { val f = AudioStore.file(ctx, c.id); if (!f.exists()) continue; val y = AudioEd.decode(f) ?: continue; parts.add(y); tot += y.size }
                if (parts.size < 2) null else {
                    val out = FloatArray(tot); var p = 0; val F = Math.round(SRE * .01f)
                    for (y in parts) { System.arraycopy(y, 0, out, p, y.size); for (k in 0 until minOf(F, y.size shr 1)) { val g = k.toFloat() / F; out[p + k] *= g; out[p + y.size - 1 - k] *= g }; p += y.size }
                    AudioEd.saveClip(ctx, out, "Merged " + parts.size + " recordings", noteId, emptyList())
                }
            }
            busyMsg = null
            if (nid == null) { toast("Could not merge those recordings."); return@launch }
            attachNew(listOf(nid), null); selMode = false; selIds = emptySet(); rev++; open(nid); toast("Merged into one recording")
        }
    }
    fun saveEdit(e: EdState, replace: Boolean) {
        stopAll(); busyMsg = "Saving…"
        scope.launch {
            val nid = withContext(Dispatchers.IO) { AudioEd.saveClip(ctx, e.d, e.name + (if (replace) "" else " (edited)"), noteId, e.fl, e.sy) }
            busyMsg = null
            if (nid == null) { toast("Could not save that."); return@launch }
            attachNew(listOf(nid), if (replace) e.id else null); ed = null; rev++; open(nid); toast(if (replace) "Replaced the original" else "Saved as a new recording")
        }
    }
    fun doSplit(e: EdState) {
        val p = (ph * SRE).toInt()
        stopAll(); busyMsg = "Splitting…"
        val tp = p.toFloat() / SRE
        scope.launch {
            val ids = withContext(Dispatchers.IO) {
                val a = e.d.copyOfRange(0, p); val b = e.d.copyOfRange(p, e.d.size)
                val na = AudioEd.saveClip(ctx, a, e.name + " (1)", noteId, e.fl.filter { it < tp }, Sy.keep(e.sy, 0.0, tp.toDouble()))
                val nb = if (na != null) AudioEd.saveClip(ctx, b, e.name + " (2)", noteId, e.fl.filter { it >= tp }.map { it - tp }, Sy.keep(e.sy, tp.toDouble(), 1e9)) else null
                if (na != null && nb != null) listOf(na, nb) else null
            }
            busyMsg = null
            if (ids == null) { toast("Could not split that."); return@launch }
            attachNew(ids, e.id); ed = null; rev++; open(ids[0]); toast("Split into two recordings")
        }
    }
    fun duplicate(c: StRow) {
        val src = AudioStore.file(ctx, c.id); if (!src.exists()) { toast("That recording is not on this phone yet."); return }
        busyMsg = "Duplicating…"
        scope.launch {
            val nid = withContext(Dispatchers.IO) {
                try {
                    val id = InkRepo.newId() + InkRepo.newId().take(4); val dest = AudioStore.file(ctx, id); src.copyTo(dest, true)
                    val m = JSONObject(AudioStore.meta(ctx, c.id)?.toString() ?: "{}"); m.put("name", ((names[c.id] ?: c.name) + " (copy)").take(60)).put("ts", System.currentTimeMillis()).put("note", noteId).put("size", dest.length()).put("k", "a")
                    AudioStore.saveMeta(ctx, id, m); id
                } catch (e: Exception) { null }
            }
            busyMsg = null
            if (nid == null) { toast("Could not duplicate that."); return@launch }
            attachNew(listOf(nid), null); rev++; open(nid); toast("Duplicated")
        }
    }
    fun orbTap() {
        if (ed != null) { toast("Finish editing first."); return }
        if (Rec.st != "idle") { if (!recMine) { toast("A recording for something else is already running."); return }; recPlayStop(); rv = null; Rec.pause(); return }
        stopAll(); ClipPlayer.stop()
        val n = targets.flatMap { InkRepo.auList(it) }.distinct().size
        askMic(RecTarget(uid, pageId, noteId, false, "Voice " + (n + 1), tids))
    }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            var n = 0
            for (u in uris) {
                try {
                    val r = withContext(Dispatchers.IO) { importAudio(ctx, u, noteId) }
                    if (r == null) { toast("That file is not audio, or it is over 40 MB."); continue }
                    targets.forEach { o -> InkRepo.setAu(o, InkRepo.auList(o) + r) }; n++
                    AudioSync.upload(ctx, uid, r)
                } catch (e: Exception) { toast("Could not import that file.") }
            }
            if (n > 0) { targets.forEach { onChanged(it) }; rev++; toast("Imported $n audio file" + if (n > 1) "s" else "") }
        }
    }
    val pickJoin = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        val e = ed
        if (uri != null && e != null) {
            busyMsg = "Adding…"
            scope.launch {
                val y = withContext(Dispatchers.IO) {
                    try {
                        val tmp = File(ctx.cacheDir, "ink/join.tmp"); tmp.parentFile?.mkdirs()
                        ctx.contentResolver.openInputStream(uri)?.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                        if (tmp.length() > 40_000_000L) null else AudioEd.decode(tmp)
                    } catch (x: Exception) { null }
                }
                busyMsg = null
                if (y == null) toast("That file could not be read as audio.") else if (advOn) advIncoming = "Audio file" to y else addAudio(e, y)
            }
        }
    }
    DisposableEffect(Unit) { onDispose { player.release(); eStop.set(true); recPlay = false; try { recMp?.release() } catch (x: Exception) { } } }
    LaunchedEffect(eRec) { while (eRec) { androidx.compose.runtime.withFrameNanos { }; ph = minOf(durNow(), eRecFrom + eRecN / 44100f) } }
    LaunchedEffect(delArm) { if (delArm) { delay(4000); delArm = false } }
    // follow the playhead on every frame while playing (and skip long quiet parts when asked)
    LaunchedEffect(playing) {
        var ctL = -1f; var ctT = 0L; var ctP = 0f
        while (playing) {
            androidx.compose.runtime.withFrameNanos { }
            val ct = player.pos; val nt = System.nanoTime()
            if (ct != ctL) { ctL = ct; ctT = nt; ctP = ct }
            ph = minOf(ctP + (nt - ctT) / 1e9f * spd, ct + .12f)
            if (stopAt >= 0f && ph >= stopAt) { val z = stopAt; pauseP(); ph = z }
            if (skip) sil.firstOrNull { ph >= it.first && ph < it.second }?.let { player.seek(maxOf(ph, it.second - .05f)) }
        }
    }
    // while recording: the clock and the glow around the red button follow the voice
    LaunchedEffect(recMine) {
        while (recMine) {
            androidx.compose.runtime.withFrameNanos { }
            nowRec = if (Rec.st == "pause" && rv != null) (rv ?: 0f) else Rec.vEnd()
            val l = Rec.levels; var m = 0f
            for (k in maxOf(0, l.size - 3) until l.size) if (l[k] > m) m = l[k]
            lvS += ((if (Rec.st == "rec") minOf(1f, m * 2.2f) else 0f) - lvS) * .35f
        }
        lvS = 0f
    }
    // when a recording stops, open the new one
    var wasRec by remember { mutableStateOf(false) }
    LaunchedEffect(recMine, Rec.st, Rec.joining) {
        if (recMine) { wasRec = true; detail = true; cid = null; stopAll() }
        else if (wasRec && Rec.st == "idle" && !Rec.joining) {
            wasRec = false; delay(400); rev++; delay(60)
            val r = rowsNow().filter { it.mine }.maxByOrNull { it.ts }
            if (r != null) open(r.id) else detail = false
        }
    }
    LaunchedEffect(Unit) { if (!wide && !recMine) { /* phones start on the list */ } else if (wide && !recMine && rows.isNotEmpty() && cid == null) open(rows.first().id) }

    @Composable
    fun Orb(rec: Boolean, caption: Boolean = true) {
        val paused = Rec.st == "pause"
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(72.dp).drawBehind { drawCircle(StRed.copy(alpha = .20f), size.minDimension / 2f + (7f + lvS * 30f) * dens) }
                .clip(CircleShape).background(StRed).border(2.dp, Color(0xD9FFFFFF), CircleShape)
                .semantics { contentDescription = if (rec) (if (paused) "Resume recording" else "Pause recording") else "Record" }.clickable { orbTap() }, contentAlignment = Alignment.Center) {
                if (rec) InkIcon(if (paused) "dot" else "pause", 26.dp, Color.White)
            }
            if (caption) Text(if (rec) (if (paused) "Paused · tap to resume" else "Recording · tap to pause") else if (Rec.st != "idle") "Another recording is running" else "Tap to record", style = ix(12f, color = StMut))
        }
    }

    @Composable
    fun ListPane(mod: Modifier) {
        Column(mod.background(StGlass)) {
            val f0 = flt.trim().lowercase()
            val shown = rows.filter { f0.isEmpty() || (names[it.id] ?: it.name).lowercase().contains(f0) }
            val allSel = shown.isNotEmpty() && shown.all { it.id in selIds }
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selMode) {
                    Column(Modifier.weight(1f)) {
                        Text(if (selIds.isEmpty()) "Select" else selIds.size.toString() + " selected", style = ix(24f, FontWeight.Bold, Syne, StInk))
                        Text(if (selIds.isEmpty()) "Tap recordings to select them" else "Choose what to do below", style = ix(12f, color = StMut))
                    }
                    StBtn(if (allSel) "Clear" else "Select all", null, { selIds = if (allSel) emptySet() else shown.map { it.id }.toSet() }, small = true)
                    StBtn("Done", null, { selMode = false; selIds = emptySet() }, small = true, on = true)
                } else {
                    Column(Modifier.weight(1f)) {
                        Text("Studio", style = ix(24f, FontWeight.Bold, Syne, StInk))
                        Text((if (isM) "Voice marker" else "Selected things") + " · ${rows.count { it.mine }} recording" + (if (rows.count { it.mine } == 1) "" else "s"), style = ix(12f, color = StMut))
                    }
                    if (rows.isNotEmpty()) StBtn("Select", null, { selMode = true; selIds = emptySet() }, small = true)
                    StRound("x", "Close", size = 34.dp) { guard { stopAll(); onDismiss() } }
                }
            }
            if (isM && !selMode) StField(mname, "Marker name", "Name this marker", false, "mk", { mname = it; marker.put("name", it); onChanged(marker) }, Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp))
            StField(flt, "Search recordings", "Search recordings", false, "sr", { flt = it }, Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp)) {
                if (shown.isEmpty()) Text(if (rows.isEmpty()) "No recordings yet. Tap the red button to record." else "No recording matches.", style = ix(13f, color = StMut), modifier = Modifier.padding(10.dp, 18.dp))
                var lastG = -1
                for (r in shown) key(r.id) {
                    val g = if (r.mine) 0 else 1
                    if (g != lastG) { lastG = g; Text((if (g == 0) (if (isM) "On this marker" else "On the selection") else "Elsewhere in this note").uppercase(), style = ix(11f, FontWeight.SemiBold, Plex, StMut, .9f), modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 6.dp)) }
                    val on = if (selMode) r.id in selIds else r.id == cid
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (on) Color(0x29B196FF) else Color.Transparent).then(if (on) Modifier.border(1.dp, Color(0x73B196FF), RoundedCornerShape(14.dp)) else Modifier)
                        .combinedClickable(
                            onClick = { if (selMode) { selIds = if (r.id in selIds) selIds - r.id else selIds + r.id } else guard { open(r.id) } },
                            onLongClick = { if (!selMode) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); selMode = true; selIds = setOf(r.id) } })
                        .padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (selMode) Box(Modifier.size(22.dp).clip(CircleShape).background(if (on) StAcc else Color.Transparent).border(1.6.dp, if (on) StAcc else Color(0x66FFFFFF), CircleShape), contentAlignment = Alignment.Center) { if (on) InkIcon("chk", 14.dp, Color(0xFF0B0716)) }
                        else InkIcon("mic", 16.dp, StAcc)
                        Column(Modifier.weight(1f)) {
                            Text(names[r.id] ?: r.name, style = ix(14f, FontWeight.SemiBold, color = StInk), maxLines = 1)
                            Text(listOf(if (r.dur > 0) AudioStore.fmt(r.dur) else "", if (r.size > 0) AudioStore.mb(r.size) else "", if (r.ts > 0) java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(r.ts)) else "").filter { it.isNotEmpty() }.joinToString(" · "), style = ix(11f, family = Plex, color = StMut))
                        }
                    }
                }
            }
            if (selMode) {
                val ch = selIds.toList()
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StTile("share", "Share", { shareMany(ch) }, Modifier.weight(1f), enabled = ch.isNotEmpty())
                    StTile("join", "Merge", { pendIds = ch; sheet = "merge" }, Modifier.weight(1f), enabled = ch.size > 1)
                    StTile("trash", "Delete", { pendIds = ch; sheet = "delmany" }, Modifier.weight(1f), danger = true, enabled = ch.isNotEmpty())
                }
            } else Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StBtn("Record", "dot", { orbTap() }, Modifier.fillMaxWidth(), red = true)
                StBtn("Import audio…", null, { picker.launch("audio/*") }, Modifier.fillMaxWidth())
            }
        }
    }

    @Composable
    fun Wave(mod: Modifier, rec: Boolean) {
        val lv = Rec.lvTick
        Box(mod.clip(RoundedCornerShape(20.dp)).background(Color(0x0AFFFFFF)).border(1.dp, if (rec) Color(0x47FF453A) else StEdge, RoundedCornerShape(20.dp))) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize().pointerInput(rec) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (eRec) return@awaitEachGesture
                    val e0 = ed
                    if (!rec && e0 != null && e0.sp.isNotEmpty() && down.position.y < 30f * dens) {
                        val cx = size.width / 2f; val px = pps * dens
                        var bi = -1; var bd = 20f * dens
                        e0.sp.forEachIndexed { i, t -> val dx = Math.abs(cx + (t - ph) * px - down.position.x); if (dx < bd) { bd = dx; bi = i } }
                        if (bi >= 0) {
                            val t0 = e0.sp[bi]; val pp = edParts(e0); val lo = pp[bi][0] + .1f; val hi = maxOf(lo, pp[bi + 1][1] - .1f); var t = t0
                            do {
                                val ev = awaitPointerEvent(); val ch = ev.changes.firstOrNull() ?: break
                                t = (ph + (ch.position.x - cx) / px).coerceIn(lo, hi); gTrim = floatArrayOf(t0, t); ch.consume()
                            } while (ev.changes.any { it.pressed })
                            gTrim = null; doTrimEdge(e0, bi, t0, t)
                            return@awaitEachGesture
                        }
                    }
                    if (!rec && e0 != null && e0.sp.isNotEmpty() && down.position.y > size.height - 48f * dens && down.position.y < size.height - 18f * dens) {
                        val pp = edParts(e0); val ci = edPartAt(e0, ph); val tt = ph + (down.position.x - size.width / 2f) / (pps * dens)
                        if (tt >= pp[ci][0] && tt <= pp[ci][1]) {
                            val a = pp[ci][0]; val b = pp[ci][1]; val x0 = down.position.x; var dt = 0f
                            do {
                                val ev = awaitPointerEvent(); val ch = ev.changes.firstOrNull() ?: break
                                dt = ((ch.position.x - x0) / (pps * dens)).coerceIn(-a, maxOf(-a, durNow() - .1f - a)); gMove = floatArrayOf(a, b, dt); ch.consume()
                            } while (ev.changes.any { it.pressed })
                            gMove = null; doMoveChunk(e0, a, b, dt)
                            return@awaitEachGesture
                        }
                    }
                    if (!rec && e0 != null && e0.has) {
                        val cx = size.width / 2f; val px = pps * dens
                        val xa = cx + (e0.s0 - ph) * px; val xb = cx + (e0.s1 - ph) * px
                        val da = Math.abs(down.position.x - xa); val db = Math.abs(down.position.x - xb)
                        if (minOf(da, db) < 28f * dens) {
                            val which = if (da <= db) 0 else 1
                            do {
                                val ev = awaitPointerEvent(); val ch = ev.changes.firstOrNull() ?: break
                                val t = (ph + (ch.position.x - cx) / px).coerceIn(0f, durNow())
                                if (which == 0) e0.s0 = minOf(t, e0.s1 - .05f) else e0.s1 = maxOf(t, e0.s0 + .05f)
                                ch.consume()
                            } while (ev.changes.any { it.pressed })
                            return@awaitEachGesture
                        }
                    }
                    if (rec) {
                        if (Rec.st != "pause") return@awaitEachGesture
                        recPlayStop()
                        val r0 = rv ?: Rec.vEnd(); var accX = 0f
                        do {
                            val ev = awaitPointerEvent(); val zoom = ev.calculateZoom(); val pan = ev.calculatePan()
                            if (zoom != 1f) pps = (pps * zoom).coerceIn(20f, 600f)
                            if (pan.x != 0f) { accX += pan.x; rv = (r0 - accX / (pps * dens)).coerceIn(0f, Rec.vTotal()); ev.changes.forEach { it.consume() } }
                        } while (ev.changes.any { it.pressed })
                        return@awaitEachGesture
                    }
                    val wasP = playing; var moved = false
                    do {
                        val ev = awaitPointerEvent()
                        val pan = ev.calculatePan(); val zoom = ev.calculateZoom()
                        if (zoom != 1f) { pps = (pps * zoom).coerceIn(20f, 600f); moved = true }
                        if (pan.x != 0f) {
                            if (!moved && wasP) { player.pause(); playing = false }
                            moved = true
                            ph = (ph - pan.x / (pps * dens)).coerceIn(0f, durNow())
                            ev.changes.forEach { it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                    if (moved) { player.seek(ph); if (wasP) play() } else if (ed != null) { ph = (ph + (down.position.x - size.width / 2f) / (pps * dens)).coerceIn(0f, durNow()); player.seek(ph) }
                }
            }) {
                @Suppress("UNUSED_VARIABLE") val t = lv
                stWave(peaks, if (rec) nowRec else ph, pps, rec, if (rec) Rec.flags.toList() else (ed?.fl ?: flags), dens, Rec.levels, axisPaint, if (rec && !(Rec.st == "pause" && rv != null)) .72f else .5f, if (rec) Rec.vTotal() else 0f, ed?.s0 ?: -1f, ed?.s1 ?: -1f, sp = (if (rec) emptyList() else (ed?.sp ?: emptyList())), actA = (if (rec) null else edActPart(ed))?.get(0) ?: -1f, actB = (if (rec) null else edActPart(ed))?.get(1) ?: -1f, gTrim = gTrim, gMove = gMove) { Rec.vRaw(it) }
            }
        }
    }

    @Composable
    fun Overview(key: String) {
                val lastPk = peaks; val ovC = remember { OvCache() }
                androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x0AFFFFFF)).pointerInput(key) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val e0 = ed; val w = size.width.toFloat(); val dd = durNow(); var which = -1
                        if (e0 != null && e0.has && !eRec && dd > 0f) {
                            val da = Math.abs(down.position.x - e0.s0 / dd * w); val db = Math.abs(down.position.x - e0.s1 / dd * w)
                            if (minOf(da, db) < 22f * dens) which = if (da <= db) 0 else 1
                        }
                        fun go(x: Float) {
                            val t = (x / w * dd).coerceIn(0f, dd)
                            if (which == 0 && e0 != null) e0.s0 = minOf(t, e0.s1 - .05f) else if (which == 1 && e0 != null) e0.s1 = maxOf(t, e0.s0 + .05f) else if (!eRec) seekTo(t)
                        }
                        go(down.position.x); down.consume()
                        do { val ev = awaitPointerEvent(); val ch = ev.changes.firstOrNull() ?: break; go(ch.position.x); ch.consume() } while (ev.changes.any { it.pressed })
                    }
                }) {
                    if (lastPk != null && lastPk.p.isNotEmpty()) {
                        val bk = lastPk.p.size; val px = ph / maxOf(.1f, durNow()) * size.width
                        // the bar heights are worked out once per recording and width, not on every frame
                        if (ovC.pk !== lastPk || ovC.w != size.width || ovC.h != size.height) {
                            val n = Math.ceil((size.width / (3f * dens)).toDouble()).toInt(); val hs = FloatArray(n); var x = 0f; var bi = 0
                            while (x < size.width && bi < n) {
                                val i0 = (x / size.width * bk).toInt(); val i1 = maxOf(i0 + 1, ((x + 3f * dens) / size.width * bk).toInt()); var m = 0f; var k = i0
                                while (k < i1 && k < bk) { if (lastPk.p[k] > m) m = lastPk.p[k]; k++ }
                                hs[bi++] = maxOf(2f * dens, stAmp(m) * size.height * .86f); x += 3f * dens
                            }
                            ovC.pk = lastPk; ovC.w = size.width; ovC.h = size.height; ovC.hs = hs
                        }
                        run {
                            val hs = ovC.hs; val cp = Color(0xE6F2F2F7); val cu = Color(0x47F2F2F7)
                            for (bi in hs.indices) { val x = bi * 3f * dens; val h = hs[bi]; drawRect(if (x < px) cp else cu, Offset(x, (size.height - h) / 2f), Size(2f * dens, h)) }
                        }
                        val e2 = ed
                        if (e2 != null && e2.sp.isNotEmpty()) {
                            val pts = edParts(e2); val pi = edPartAt(e2, ph); val dd2 = maxOf(.1f, durNow())
                            drawRect(Color(0x2EB196FF), Offset(pts[pi][0] / dd2 * size.width, 0f), Size((pts[pi][1] - pts[pi][0]) / dd2 * size.width, size.height))
                            for (t in e2.sp) drawRect(Color(0xD9FFFFFF), Offset(t / dd2 * size.width - .75f * dens, 0f), Size(1.5f * dens, size.height))
                        }
                        val e1 = ed
                        if (e1 != null && e1.has) {
                            val xa = e1.s0 / maxOf(.1f, durNow()) * size.width; val xb = e1.s1 / maxOf(.1f, durNow()) * size.width
                            drawRect(Color(0x29FFD60A), Offset(xa, 0f), Size(xb - xa, size.height))
                            drawRect(Color(0xFFFFD60A), Offset(xa - 1.5f * dens, 0f), Size(3f * dens, size.height)); drawRect(Color(0xFFFFD60A), Offset(xb - 1.5f * dens, 0f), Size(3f * dens, size.height))
                            drawCircle(Color(0xFFFFD60A), 6f * dens, Offset(xa, size.height / 2f)); drawCircle(Color(0xFFFFD60A), 6f * dens, Offset(xb, size.height / 2f))
                        }
                        drawRect(StAcc, Offset(px - dens, 0f), Size(2f * dens, size.height))
                    }
                }
    }

    /** Its own little scope: only this part is redrawn when the playhead moves, not the whole screen. */
    @Composable
    fun Rd(c: @Composable () -> Unit) { c() }

    @Composable
    fun TimeRow() {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.Bottom) {
                    Text(stFmt(ph), style = ix(52f, FontWeight.Medium, Plex, StInk))
                    Text("/ " + AudioStore.fmt(Math.round(durNow())), style = ix(16f, family = Plex, color = StMut), modifier = Modifier.padding(bottom = 8.dp))
                }
    }

    @Composable
    fun Transport() {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    StBtn((if (spd % 1f == 0f) spd.toInt().toString() else spd.toString()) + "×", null, { spd = SPS[(SPS.indexOf(spd) + 1) % SPS.size]; ctx.getSharedPreferences("inkset", 0).edit().putFloat("stspd", spd).apply(); player.speed(spd) }, small = true)
                    Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x12FFFFFF)).semantics { contentDescription = "Back 15 seconds" }.clickable { seekTo(ph - 15f) }, contentAlignment = Alignment.Center) { InkIcon("skb", 20.dp, StInk); Text("15", style = ix(8f, FontWeight.SemiBold, Plex, StInk)) }
                    StRound(if (playing) "pause" else "play", if (playing) "Pause" else "Play", 60.dp, true) { if (playing) pauseP() else play() }
                    Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x12FFFFFF)).semantics { contentDescription = "Forward 15 seconds" }.clickable { seekTo(ph + 15f) }, contentAlignment = Alignment.Center) { InkIcon("skf", 20.dp, StInk); Text("15", style = ix(8f, FontWeight.SemiBold, Plex, StInk)) }
                    StBtn("Skip silence", null, { skip = !skip }, small = true, on = skip)
                }
    }

    @Composable
    fun RecPane(mod: Modifier) {
        @Suppress("UNUSED_VARIABLE") val tk = Rec.tick
        Column(mod.padding(horizontal = 22.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    StRound("more", "Minimise. Recording keeps going") { onDismiss() }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Recording", style = ix(18f, FontWeight.Bold, Syne, StInk)); Text("for " + (if (isM) (marker.optString("name").ifEmpty { "voice marker" }) else "the selection"), style = ix(12f, color = StMut))
                    }
                    Spacer(Modifier.width(40.dp))
                }
                Wave(Modifier.fillMaxWidth().height(230.dp), true)
                Text(stFmt(nowRec), style = ix(54f, FontWeight.Medium, Plex, Color(0xFFFF6B61)), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            Text(if (Rec.st == "pause") "Paused · tap the red button to resume" else "Recording · tap the red button to pause", style = ix(13f, color = StMut), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            if (Rec.st == "pause") {
                val vt = Rec.vTotal(); val rvv = rv; val mid = rvv != null && rvv < vt - .05f
                Text(if (mid) "Then choose what to do from this point:" else "Drag the waveform back to fix something, or carry on.", style = ix(12.5f, color = StMut), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(Modifier.widthIn(max = 440.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StBtn(if (recPlay) "Stop playing" else "Play from here", if (recPlay) "pause" else "play", { if (recPlay) recPlayStop() else recPlayStart() }, Modifier.fillMaxWidth(), primary = true)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StBtn("Replace from here", "mic", { recPlayStop(); if (rvv != null) { rv = null; Rec.resume("rep", rvv) } }, Modifier.weight(1f), enabled = mid)
                            StBtn("Insert here", "plus", { recPlayStop(); if (rvv != null) { rv = null; Rec.resume("ins", rvv) } }, Modifier.weight(1f), enabled = mid)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StBtn("Continue at end", "next", { recPlayStop(); rv = null; Rec.resume("end", 0f) }, Modifier.weight(1f))
                            StBtn("Undo", "undo", { recPlayStop(); if (Rec.undo()) toast("Undone"); rv = null }, Modifier.weight(1f), enabled = Rec.canUndo)
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Row(Modifier.widthIn(max = 380.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { StDock("undo", "Retake", { val v = Rec.retake(); if (v >= 0f) toast("Retaking from " + stFmt(v) + ". Keep talking.") }, enabled = Rec.st == "rec") }
                    Orb(true, false)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { StDock("flag", "Marker", { Rec.flag(); toast("Marker at " + AudioStore.fmt((Rec.elapsed() / 1000).toInt())) }, badge = Rec.flags.size) }
                }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { StBtn("Done", "stop", { recPlayStop(); Rec.stop(ctx) }, Modifier.fillMaxWidth(.7f).widthIn(max = 260.dp).height(50.dp), primary = true) }
        }
    }

    @Composable
    fun DetailPane(mod: Modifier) {
        if (recMine) { RecPane(mod); return }
        val c = cid?.let { id -> rows.firstOrNull { it.id == id } }
        Column(mod.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (recMine) {
                // the live recording is drawn by RecPane
            } else if (ed != null && c != null) {
                val e = ed!!
                @Suppress("UNUSED_VARIABLE") val hvv = e.hv
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StRound("back", "Back without saving") { leaveEdit() }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Text("Editing", style = ix(18f, FontWeight.Bold, Syne, StInk)); Text(e.name, style = ix(12f, color = StMut), maxLines = 1) }
                    Box(Modifier.alpha(if (e.hist.isNotEmpty()) 1f else .35f)) { StRound("undo", "Undo") { edUndo(e) } }
                    Box(Modifier.alpha(if (e.redo.isNotEmpty()) 1f else .35f)) { StRound("redo", "Redo") { edRedo(e) } }
                }
                Wave(Modifier.fillMaxWidth().height(200.dp), false)
                Overview(c.id)
                TimeRow()
                Transport()
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(Modifier.widthIn(max = 440.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StBtn("Advanced studio: layers, music, speed", "wand", { if (!eRec) advOn = true }, Modifier.fillMaxWidth(), enabled = !eRec)
                        val pIxS = remember(e) { derivedStateOf { edPartAt(e, ph) } }; val pts = edParts(e); val pIx = pIxS.value; val np = pts.size
                        Text(if (np < 2) "Move the line to where you want a cut and tap Split here. Do it again for more chunks. Then tap any chunk on the waveform to select it, and delete, move or copy it." else "Chunk " + (pIx + 1) + " of " + np + " is selected  ·  " + stFmt(pts[pIx][0]) + " to " + stFmt(pts[pIx][1]) + ". Tap any chunk to select it. Drag the bar under it to move it, or drag a white diamond to trim it.", style = ix(12.5f, color = StMut), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StBtn("Split here", "split", { doSplitHere(e) }, Modifier.weight(1f), primary = true, enabled = !eRec)
                            StBtn("Delete chunk", "trash", { doPart(e, "del") }, Modifier.weight(1f), danger = true, enabled = !eRec && np > 1)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StTile("back", "Earlier", { doPart(e, "earlier") }, Modifier.weight(1f), enabled = !eRec && np > 1 && pIx > 0)
                            StTile("next", "Later", { doPart(e, "later") }, Modifier.weight(1f), enabled = !eRec && np > 1 && pIx < np - 1)
                            StTile("dup", "Copy", { doPart(e, "dup") }, Modifier.weight(1f), enabled = !eRec && np > 1)
                            StTile("join", "Join next", { doPart(e, "join") }, Modifier.weight(1f), enabled = !eRec && np > 1 && pIx < np - 1)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StTile("minus", "Quieter", { doPart(e, "quiet") }, Modifier.weight(1f), enabled = !eRec)
                            StTile("plus", "Louder", { doPart(e, "loud") }, Modifier.weight(1f), enabled = !eRec)
                            StTile("sel", "Select chunk", { doPart(e, "sel") }, Modifier.weight(1f), enabled = !eRec)
                            Spacer(Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StBtn("Play selection", "play", { if (!eRec && e.has) { if (playing) pauseP(); ph = e.s0; stopAt = e.s1; play() } }, Modifier.weight(1f), enabled = e.has && !eRec)
                            StBtn("Select all", null, { if (!eRec) { e.s0 = 0f; e.s1 = e.dur } }, Modifier.weight(1f), enabled = !eRec)
                        }
                    }
                }
                Text(if (eRec) "Recording. Tap the red button to stop." else if (edAll(e)) "Drag the yellow handles, or tap Select chunk, to choose a part. Then Trim keeps only it, Cut removes it, Silence mutes it, and Fade or Enhance work on it." else "Selected ${stFmt(e.s0)} to ${stFmt(e.s1)} · ${"%.1f".format(e.s1 - e.s0)} s. Trim keeps only it, Cut removes it, Silence mutes it.", style = ix(12.5f, color = StMut), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StTile("trimi", "Trim", { doTrim(e) }, Modifier.weight(1f), enabled = e.has && !edAll(e) && !eRec)
                            StTile("cut", "Cut", { doCut(e) }, Modifier.weight(1f), enabled = e.has && !edAll(e) && !eRec)
                            StTile("sil", "Silence", { doSilence(e) }, Modifier.weight(1f), enabled = e.has && !edAll(e) && !eRec)
                            StTile("wand", "Enhance", { doEnhance(e) }, Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StTile("fadei", "Fade in", { doFade(e, true) }, Modifier.weight(1f))
                            StTile("fadeo", "Fade out", { doFade(e, false) }, Modifier.weight(1f))
                            StTile("join", "Add recording", { sheet = "join" }, Modifier.weight(1f))
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0x0DFFFFFF)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.size(52.dp).clip(CircleShape).background(StRed).border(2.dp, Color(0xD9FFFFFF), CircleShape).semantics { contentDescription = if (eRec) "Stop recording" else "Record" }.clickable { if (eRec) eRecStop(e, true) else eRecStart(e) }, contentAlignment = Alignment.Center) { if (eRec) InkIcon("stop", 22.dp, Color.White) }
                            Column(Modifier.weight(1f)) {
                                Rd { Text(if (eRec) "Recording " + stFmt(eRecN / 44100f) else (if (eIns) "Insert at " else "Record over from ") + stFmt(ph), style = ix(14f, FontWeight.SemiBold, Plex, StInk)) }
                                Text("Records over the audio from the playhead. Choose Insert to add it in without removing anything.", style = ix(11.5f, color = StMut))
                            }
                            StBtn("Insert", null, { if (!eRec) eIns = !eIns }, small = true, on = eIns)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Row(Modifier.widthIn(max = 420.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StBtn("Discard", null, { leaveEdit() }, Modifier.weight(1f).height(50.dp), danger = true)
                        StBtn("Save", "chk", { if (eRec) toast("Stop recording first.") else if (!e.dirty) leaveEdit() else sheet = "save" }, Modifier.weight(1f).height(50.dp), primary = true)
                    }
                }
            } else if (c == null) {
                if (Rec.joining) Text("Putting your takes together…", style = ix(14f, color = StMut), modifier = Modifier.fillMaxWidth().padding(top = 60.dp), textAlign = TextAlign.Center)
                else if (wide) Column(Modifier.fillMaxWidth().padding(top = 80.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Pick a recording", style = ix(24f, FontWeight.Bold, Syne, StInk)); Text("…or tap Record at the side to make a new one.", style = ix(14f, color = StMut))
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!wide) StRound("back", "Back to the list") { goBack() }
                    StField(names[c.id] ?: c.name, "Recording name", "Voice", true, c.id, { names[c.id] = it; AudioSync.rename(ctx, uid, c.id, it.take(60).ifEmpty { "Voice" }) }, Modifier.weight(1f))
                    if (wide) StRound("x", "Close") { stopAll(); onDismiss() }
                }
                Text(listOf(if (c.dur > 0) AudioStore.fmt(c.dur) else "", if (c.size > 0) AudioStore.mb(c.size) else "", if (c.ts > 0) java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(c.ts)) else "").filter { it.isNotEmpty() }.joinToString(" · "), style = ix(12f, family = Plex, color = StMut))
                Wave(Modifier.fillMaxWidth().height(200.dp), false)
                Overview(c.id)
                TimeRow()
                Transport()
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Row(Modifier.widthIn(max = 480.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    StTile("edit", "Edit", { enterEdit() }, Modifier.weight(1f))
                    StTile("dup", "Duplicate", { duplicate(c) }, Modifier.weight(1f))
                    StTile("share", "Share audio", {
                        try {
                            val src = AudioStore.file(ctx, c.id)
                            if (!src.exists()) { toast("That recording is not on this phone yet."); return@StTile }
                            val dir = File(ctx.cacheDir, "ink"); dir.mkdirs()
                            val f = File(dir, (names[c.id] ?: c.name).replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "Voice" } + ".m4a")
                            src.copyTo(f, true)
                            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
                            val mime = AudioStore.meta(ctx, c.id)?.optString("mime")?.ifEmpty { "audio/mp4" } ?: "audio/mp4"
                            val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType(mime).putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            ctx.startActivity(android.content.Intent.createChooser(i, "Share audio"))
                        } catch (e: Exception) { toast("Could not share that recording.") }
                    }, Modifier.weight(1f))
                    StTile("trash", if (delArm) "Tap again" else "Delete", {
                        if (!delArm) { delArm = true } else {
                            stopAll()
                            targets.forEach { o -> InkRepo.setAu(o, InkRepo.auList(o).filter { it != c.id }); onChanged(o) }
                            if (ClipPlayer.owner == c.id) ClipPlayer.stop()
                            AudioSync.kill(ctx, uid, c.id); delArm = false; rev++
                            cid = null; if (!wide) detail = false else rowsNow().firstOrNull()?.let { open(it.id) }
                            toast("Recording deleted")
                        }
                    }, Modifier.weight(1f), danger = true)
                } }
            }
        }
    }

    val edRoot = ed

    @Composable
    fun SheetBox(content: @Composable ColumnScope.() -> Unit) {
        Box(Modifier.fillMaxSize().background(Color(0xA3000000)).pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.Center) {
            Column(Modifier.padding(20.dp).widthIn(max = 380.dp).fillMaxWidth().background(Color(0xFF1C1C20), RoundedCornerShape(22.dp)).border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(22.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally, content = content)
        }
    }

    @Composable
    fun Sheets() {
        val e = ed
        val h = ix(19f, FontWeight.Bold, Syne, StInk)
        val p = ix(13.5f, color = StMut)
        busyMsg?.let { m -> Box(Modifier.fillMaxSize().background(Color(0xB3000000)).pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.Center) { Text(m, style = ix(15f, color = StInk)) } }
        if (busyMsg != null) return
        when (sheet) {
            "discard" -> SheetBox {
                Text("Discard your changes?", style = h); Text("You have edits that are not saved.", style = p, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                StBtn("Discard changes", null, { e?.dirty = false; sheet = null; val f = pend; pend = null; f?.invoke() }, Modifier.fillMaxWidth(), danger = true)
                StBtn("Keep editing", null, { sheet = null; pend = null }, Modifier.fillMaxWidth())
            }
            "save" -> SheetBox {
                Text("Save your changes", style = h); Text("Keep the original and add this as a new recording, or replace the original.", style = p, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                StBtn("Save as new recording", null, { sheet = null; if (e != null) saveEdit(e, false) }, Modifier.fillMaxWidth(), primary = true)
                StBtn("Replace original", null, { sheet = "replace" }, Modifier.fillMaxWidth(), danger = true)
                StBtn("Cancel", null, { sheet = null }, Modifier.fillMaxWidth())
            }
            "replace" -> SheetBox {
                Text("Replace the original?", style = h); Text("The original recording is deleted and this edited one takes its place. This cannot be brought back.", style = p, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                StBtn("Replace", null, { sheet = null; if (e != null) saveEdit(e, true) }, Modifier.fillMaxWidth(), danger = true)
                StBtn("Back", null, { sheet = "save" }, Modifier.fillMaxWidth())
            }
            "delmany" -> SheetBox {
                Text("Delete " + (if (pendIds.size == 1) "this recording" else pendIds.size.toString() + " recordings") + "?", style = h); Text("This cannot be brought back.", style = p, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                StBtn("Delete", null, { sheet = null; deleteMany(pendIds) }, Modifier.fillMaxWidth(), danger = true)
                StBtn("Cancel", null, { sheet = null }, Modifier.fillMaxWidth())
            }
            "merge" -> SheetBox {
                Text("Merge " + pendIds.size + " recordings?", style = h); Text("They are joined one after the other, oldest first, into one new recording. The originals stay.", style = p, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                StBtn("Merge", null, { sheet = null; mergeMany(pendIds) }, Modifier.fillMaxWidth(), primary = true)
                StBtn("Cancel", null, { sheet = null }, Modifier.fillMaxWidth())
            }
            "split" -> SheetBox {
                Text("Split into two recordings?", style = h); Text("At " + stFmt(ph) + ". The original is replaced by two shorter recordings.", style = p, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                StBtn("Split", null, { sheet = null; if (e != null) doSplit(e) }, Modifier.fillMaxWidth(), primary = true)
                StBtn("Cancel", null, { sheet = null }, Modifier.fillMaxWidth())
            }
            "join" -> SheetBox {
                Text("Add a recording", style = h)
                Text(when (addMode) { "ins" -> "It goes in at the playhead, " + stFmt(ph) + ". Everything after it moves later."; "end" -> "It is added after the last part."; else -> "It plays at the same time as your recording, starting at " + stFmt(ph) + "." }, style = p, textAlign = TextAlign.Center)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    StBtn("At playhead", null, { addMode = "ins" }, small = true, on = addMode == "ins")
                    StBtn("At the end", null, { addMode = "end" }, small = true, on = addMode == "end")
                    StBtn("Mix on top", null, { addMode = "mix" }, small = true, on = addMode == "mix")
                }
                Spacer(Modifier.height(6.dp))
                Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (r in rows) if (r.id != e?.id && AudioStore.has(ctx, r.id)) StBtn((names[r.id] ?: r.name) + (if (r.dur > 0) "  ·  " + AudioStore.fmt(r.dur) else ""), null, {
                        sheet = null; busyMsg = "Adding…"
                        scope.launch {
                            val y = withContext(Dispatchers.IO) { AudioEd.decode(AudioStore.file(ctx, r.id)) }
                            busyMsg = null
                            if (y == null) toast("That recording could not be added.") else ed?.let { addAudio(it, y) }
                        }
                    }, Modifier.fillMaxWidth())
                }
                StBtn("From an audio file…", null, { sheet = null; pickJoin.launch("audio/*") }, Modifier.fillMaxWidth())
                StBtn("Cancel", null, { sheet = null }, Modifier.fillMaxWidth())
            }
        }
    }

    Dialog(onDismissRequest = { if (advOn) advBack++ else if (sheet != null) { sheet = null; pend = null } else if (selMode) { selMode = false; selIds = emptySet() } else if (edRoot != null) leaveEdit() else if (!wide && detail && !recMine) goBack() else { stopAll(); onDismiss() } }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(StBg).systemBarsPadding()) {
            if (wide) Row(Modifier.fillMaxSize()) { ListPane(Modifier.width(340.dp).fillMaxHeight()); DetailPane(Modifier.weight(1f).fillMaxHeight()) }
            else if (detail || recMine) DetailPane(Modifier.fillMaxSize())
            else ListPane(Modifier.fillMaxSize())
            Sheets()
            val eA = ed
            if (advOn && eA != null) AdvStudio(
                init = eA.d, parts = edParts(eA), name = names[eA.id] ?: eA.name,
                sources = rows.filter { it.id != eA.id && AudioStore.has(ctx, it.id) }.map { it.id to ((names[it.id] ?: it.name) + (if (it.dur > 0) "  ·  " + AudioStore.fmt(it.dur) else "")) },
                loadSource = { id -> withContext(Dispatchers.IO) { AudioEd.decode(AudioStore.file(ctx, id)) } },
                pickFile = { pickJoin.launch("audio/*") }, incoming = advIncoming, onIncomingUsed = { advIncoming = null }, backSignal = advBack,
                toast = toast,
                onApply = { y -> advOn = false; edDo(eA, y, eA.fl, 0f, y.size.toFloat() / SRE, 0f, null, emptyList()); toast("Mix applied. Undo brings back the old version. Tap Save when you are happy.") },
                onClose = { advOn = false })
        }
    }
}
