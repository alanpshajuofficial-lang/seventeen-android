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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/* ======== Seventeen Studio: one full-screen place to record, play and manage voice recordings (same as the website) ======== */

private val StBg = Color(0xFF0A0A0D)
private val StAcc = Color(0xFFB196FF)
private val StRed = Color(0xFFFF453A)
private val StGlass = Color(0x0DFFFFFF)
private val StEdge = Color(0x14FFFFFF)
private val StMut = Color(0xFF8B93A4)
private val StInk = Color(0xFFF2F2F7)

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
private class StPlayer {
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

private fun stFmt(t: Float): String { val x = maxOf(0f, t); val m = (x / 60).toInt(); val s = x - m * 60; return "$m:" + "%02d".format(s.toInt()) + "." + ((s % 1f) * 10).toInt() }
private fun stAmp(m: Float): Float = minOf(1f, Math.pow(m.toDouble(), .65).toFloat() * 1.6f)

private fun DrawScope.stWave(pk: StPeaks?, now: Float, pps: Float, rec: Boolean, flags: List<Float>, dens: Float, levels: List<Float>, paint: android.graphics.Paint, hxFrac: Float = .5f, vt: Float = 0f, vr: (Float) -> Float = { it }) {
    val W = size.width; val H = size.height; val ax = 18f * dens; val hh = H - ax; val mid = hh / 2f
    val hx = W * hxFrac
    val pxs = pps * dens; val st = 5f * dens; val bw = 3f * dens
    drawRect(Color(0x1AFFFFFF), Offset(0f, mid), Size(W, 1f))
    var x = ((hx % st) + st) % st
    while (x < W) {
        val t0 = now + (x - hx) / pxs; val t1 = t0 + st / pxs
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
        x += st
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
    drawRect(pc.copy(alpha = .22f), Offset(hx - 4f * dens, 0f), Size(8f * dens, hh))
    drawRect(pc, Offset(hx - 1f * dens, 0f), Size(2f * dens, hh)); drawCircle(pc, 4f * dens, Offset(hx, 3f * dens))
}

@Composable
private fun StBtn(text: String, icon: String? = null, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, danger: Boolean = false, red: Boolean = false, small: Boolean = false, on: Boolean = false, enabled: Boolean = true) {
    val bg = if (primary) StAcc else if (red) StRed else if (on) Color(0x38B196FF) else Color(0x12FFFFFF)
    val fg = if (primary) Color(0xFF0B0716) else if (red) Color.White else if (danger) Color(0xFFFF6B61) else if (on) Color(0xFFD9CCFF) else StInk
    Row(modifier.alpha(if (enabled) 1f else .35f).height(if (small) 34.dp else 40.dp).clip(RoundedCornerShape(50)).background(bg).clickable(enabled = enabled, onClick = onClick).padding(horizontal = if (small) 14.dp else 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)) {
        if (icon != null) InkIcon(icon, 16.dp, fg)
        Text(text, style = ix(if (small) 13f else 14f, if (primary || red) FontWeight.SemiBold else FontWeight.Normal, color = fg))
    }
}

@Composable
private fun StRound(icon: String, desc: String, size: androidx.compose.ui.unit.Dp = 40.dp, big: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).background(if (big) StInk else Color(0x12FFFFFF)).semantics { contentDescription = desc }.clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        InkIcon(icon, if (big) 22.dp else 20.dp, if (big) Color(0xFF111111) else StInk)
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
        ClipPlayer.stop(); stopAll(); cid = id; detail = true; delArm = false; peaks = null; ph = 0f
        val fl = AudioStore.meta(ctx, id)?.optJSONArray("flags")
        flags = if (fl == null) emptyList() else (0 until fl.length()).map { fl.optDouble(it).toFloat() }
        scope.launch { val pk = withContext(Dispatchers.IO) { stDecode(AudioStore.file(ctx, id)) }; if (cid == id) peaks = pk }
    }
    fun play() {
        if (Rec.st != "idle") { toast("Stop recording first."); return }
        val id = cid ?: return
        if (player.mp == null && !player.load(AudioStore.file(ctx, id))) { toast("That recording is not on this phone yet."); return }
        if (ph >= durNow() - .05f) ph = 0f
        player.seek(ph); player.mp?.setOnCompletionListener { playing = false; ph = player.dur }
        player.play(spd); playing = true
    }
    fun pauseP() { player.pause(); playing = false }
    fun seekTo(t: Float) { ph = t.coerceIn(0f, durNow()); player.seek(ph) }
    fun goBack() { stopAll(); cid = null; detail = false; delArm = false }
    fun orbTap() {
        if (Rec.st != "idle") { if (!recMine) { toast("A recording for something else is already running."); return }; rv = null; Rec.pause(); return }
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
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(delArm) { if (delArm) { delay(4000); delArm = false } }
    // follow the playhead on every frame while playing (and skip long quiet parts when asked)
    LaunchedEffect(playing) {
        while (playing) {
            androidx.compose.runtime.withFrameNanos { }
            ph = player.pos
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
    fun Orb(rec: Boolean) {
        val paused = Rec.st == "pause"
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(72.dp).drawBehind { drawCircle(StRed.copy(alpha = .20f), size.minDimension / 2f + (7f + lvS * 30f) * dens) }
                .clip(CircleShape).background(StRed).border(2.dp, Color(0xD9FFFFFF), CircleShape)
                .semantics { contentDescription = if (rec) (if (paused) "Resume recording" else "Pause recording") else "Record" }.clickable { orbTap() }, contentAlignment = Alignment.Center) {
                if (rec) InkIcon(if (paused) "dot" else "pause", 26.dp, Color.White)
            }
            Text(if (rec) (if (paused) "Paused · tap to resume" else "Recording · tap to pause") else if (Rec.st != "idle") "Another recording is running" else "Tap to record", style = ix(12f, color = StMut))
        }
    }

    @Composable
    fun ListPane(mod: Modifier) {
        Column(mod.background(StGlass)) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Studio", style = ix(24f, FontWeight.Bold, Syne, StInk))
                    Text((if (isM) "Voice marker" else "Selected things") + " · ${rows.count { it.mine }} recording" + (if (rows.count { it.mine } == 1) "" else "s"), style = ix(12f, color = StMut))
                }
                StRound("x", "Close") { stopAll(); onDismiss() }
            }
            if (isM) StField(mname, "Marker name", "Name this marker", false, "mk", { mname = it; marker.put("name", it); onChanged(marker) }, Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp))
            StField(flt, "Search recordings", "Search recordings", false, "sr", { flt = it }, Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp)) {
                val f = flt.trim().lowercase()
                val shown = rows.filter { f.isEmpty() || (names[it.id] ?: it.name).lowercase().contains(f) }
                if (shown.isEmpty()) Text(if (rows.isEmpty()) "No recordings yet. Tap the red button to record." else "No recording matches.", style = ix(13f, color = StMut), modifier = Modifier.padding(10.dp, 18.dp))
                var lastG = -1
                for (r in shown) key(r.id) {
                    val g = if (r.mine) 0 else 1
                    if (g != lastG) { lastG = g; Text((if (g == 0) (if (isM) "On this marker" else "On the selection") else "Elsewhere in this note").uppercase(), style = ix(11f, FontWeight.SemiBold, Plex, StMut, .9f), modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 6.dp)) }
                    val on = r.id == cid
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (on) Color(0x29B196FF) else Color.Transparent).then(if (on) Modifier.border(1.dp, Color(0x73B196FF), RoundedCornerShape(14.dp)) else Modifier)
                        .clickable { open(r.id) }.padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        InkIcon("mic", 16.dp, StAcc)
                        Column(Modifier.weight(1f)) {
                            Text(names[r.id] ?: r.name, style = ix(14f, FontWeight.SemiBold, color = StInk), maxLines = 1)
                            Text(listOf(if (r.dur > 0) AudioStore.fmt(r.dur) else "", if (r.size > 0) AudioStore.mb(r.size) else "", if (r.ts > 0) java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(r.ts)) else "").filter { it.isNotEmpty() }.joinToString(" · "), style = ix(11f, family = Plex, color = StMut))
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!wide) StBtn("Record", "dot", { orbTap() }, Modifier.fillMaxWidth(), red = true)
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
                    awaitFirstDown(requireUnconsumed = false)
                    if (rec) {
                        if (Rec.st != "pause") return@awaitEachGesture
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
                    if (moved) { player.seek(ph); if (wasP) play() }
                }
            }) {
                @Suppress("UNUSED_VARIABLE") val t = lv
                stWave(peaks, if (rec) nowRec else ph, pps, rec, if (rec) Rec.flags.toList() else flags, dens, Rec.levels, axisPaint, if (rec && !(Rec.st == "pause" && rv != null)) .72f else .5f, if (rec) Rec.vTotal() else 0f) { Rec.vRaw(it) }
            }
        }
    }

    @Composable
    fun DetailPane(mod: Modifier) {
        val c = cid?.let { id -> rows.firstOrNull { it.id == id } }
        Column(mod.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (recMine) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    StRound("more", "Minimise. Recording keeps going") { onDismiss() }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Recording", style = ix(18f, FontWeight.Bold, Syne, StInk)); Text("for " + (if (isM) (marker.optString("name").ifEmpty { "voice marker" }) else "the selection"), style = ix(12f, color = StMut))
                    }
                    Spacer(Modifier.width(40.dp))
                }
                Wave(Modifier.fillMaxWidth().height(230.dp), true)
                Text(stFmt(nowRec), style = ix(54f, FontWeight.Medium, Plex, Color(0xFFFF6B61)), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                @Suppress("UNUSED_VARIABLE") val tk = Rec.tick
                if (Rec.st == "pause") {
                    val vt = Rec.vTotal(); val rvv = rv; val mid = rvv != null && rvv < vt - .05f
                    Text(if (mid) "Then choose what to do from this point:" else "Paused. Drag the waveform back to fix something, or carry on.", style = ix(12.5f, color = StMut), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                        StBtn("Replace from here", "mic", { if (rvv != null) { rv = null; Rec.resume("rep", rvv) } }, small = true, enabled = mid)
                        StBtn("Insert here", "plus", { if (rvv != null) { rv = null; Rec.resume("ins", rvv) } }, small = true, enabled = mid)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                        StBtn("Continue at end", "next", { rv = null; Rec.resume("end", 0f) }, small = true)
                        StBtn("Undo", "undo", { if (Rec.undo()) toast("Undone"); rv = null }, small = true, enabled = Rec.canUndo)
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    if (Rec.st == "rec") StBtn("Retake", "undo", { val v = Rec.retake(); if (v >= 0f) toast("Retaking from " + stFmt(v) + ". Keep talking.") }, small = true)
                    StBtn("Marker" + (if (Rec.flags.isNotEmpty()) " ${Rec.flags.size}" else ""), "flag", { Rec.flag(); toast("Marker at " + AudioStore.fmt((Rec.elapsed() / 1000).toInt())) }, small = true)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                    Spacer(Modifier.width(96.dp))
                    Orb(true)
                    StBtn("Done", "stop", { Rec.stop(ctx) }, Modifier.widthIn(min = 96.dp), primary = true)
                }
            } else if (c == null) {
                if (Rec.joining) Text("Putting your takes together…", style = ix(14f, color = StMut), modifier = Modifier.fillMaxWidth().padding(top = 60.dp), textAlign = TextAlign.Center)
                else if (wide) Column(Modifier.fillMaxWidth().padding(top = 80.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Orb(false)
                    Spacer(Modifier.height(10.dp)); Text("Pick a recording", style = ix(24f, FontWeight.Bold, Syne, StInk)); Text("…or tap the red button to record a new one.", style = ix(14f, color = StMut))
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!wide) StRound("back", "Back to the list") { goBack() }
                    StField(names[c.id] ?: c.name, "Recording name", "Voice", true, c.id, { names[c.id] = it; AudioSync.rename(ctx, uid, c.id, it.take(60).ifEmpty { "Voice" }) }, Modifier.weight(1f))
                    if (wide) StRound("x", "Close") { stopAll(); onDismiss() }
                }
                Text(listOf(if (c.dur > 0) AudioStore.fmt(c.dur) else "", if (c.size > 0) AudioStore.mb(c.size) else "", if (c.ts > 0) java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(c.ts)) else "").filter { it.isNotEmpty() }.joinToString(" · "), style = ix(12f, family = Plex, color = StMut))
                Wave(Modifier.fillMaxWidth().height(200.dp), false)
                val lastPk = peaks
                androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x0AFFFFFF)).pointerInput(c.id) {
                    detectTapGestures { o -> seekTo(o.x / size.width * durNow()) }
                }.pointerInput(c.id) {
                    detectHorizontalDragGestures { ch, _ -> seekTo(ch.position.x / size.width * durNow()) }
                }) {
                    if (lastPk != null && lastPk.p.isNotEmpty()) {
                        val bk = lastPk.p.size; val px = ph / maxOf(.1f, durNow()) * size.width; var x = 0f
                        while (x < size.width) {
                            val i0 = (x / size.width * bk).toInt(); val i1 = maxOf(i0 + 1, ((x + 3f * dens) / size.width * bk).toInt()); var m = 0f; var k = i0
                            while (k < i1 && k < bk) { if (lastPk.p[k] > m) m = lastPk.p[k]; k++ }
                            val h = maxOf(2f * dens, stAmp(m) * size.height * .86f)
                            drawRect(if (x < px) Color(0xE6F2F2F7) else Color(0x47F2F2F7), Offset(x, (size.height - h) / 2f), Size(2f * dens, h))
                            x += 3f * dens
                        }
                        drawRect(StAcc, Offset(px - dens, 0f), Size(2f * dens, size.height))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.Bottom) {
                    Text(stFmt(ph), style = ix(52f, FontWeight.Medium, Plex, StInk))
                    Text("/ " + AudioStore.fmt(Math.round(durNow())), style = ix(16f, family = Plex, color = StMut), modifier = Modifier.padding(bottom = 8.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    StBtn((if (spd % 1f == 0f) spd.toInt().toString() else spd.toString()) + "×", null, { spd = SPS[(SPS.indexOf(spd) + 1) % SPS.size]; ctx.getSharedPreferences("inkset", 0).edit().putFloat("stspd", spd).apply(); player.speed(spd) }, small = true)
                    Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x12FFFFFF)).semantics { contentDescription = "Back 15 seconds" }.clickable { seekTo(ph - 15f) }, contentAlignment = Alignment.Center) { InkIcon("skb", 20.dp, StInk); Text("15", style = ix(8f, FontWeight.SemiBold, Plex, StInk)) }
                    StRound(if (playing) "pause" else "play", if (playing) "Pause" else "Play", 60.dp, true) { if (playing) pauseP() else play() }
                    Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x12FFFFFF)).semantics { contentDescription = "Forward 15 seconds" }.clickable { seekTo(ph + 15f) }, contentAlignment = Alignment.Center) { InkIcon("skf", 20.dp, StInk); Text("15", style = ix(8f, FontWeight.SemiBold, Plex, StInk)) }
                    StBtn("Skip silence", null, { skip = !skip }, small = true, on = skip)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    StBtn("Save a copy", "share", {
                        try {
                            val src = AudioStore.file(ctx, c.id)
                            if (!src.exists()) { toast("That recording is not on this phone yet."); return@StBtn }
                            val dir = File(ctx.cacheDir, "ink"); dir.mkdirs()
                            val f = File(dir, (names[c.id] ?: c.name).replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "Voice" } + ".m4a")
                            src.copyTo(f, true)
                            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
                            val mime = AudioStore.meta(ctx, c.id)?.optString("mime")?.ifEmpty { "audio/mp4" } ?: "audio/mp4"
                            val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType(mime).putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            ctx.startActivity(android.content.Intent.createChooser(i, "Save a copy"))
                        } catch (e: Exception) { toast("Could not share that recording.") }
                    }, small = true)
                    StBtn(if (delArm) "Tap again to delete" else "Delete", "trash", {
                        if (!delArm) { delArm = true } else {
                            stopAll()
                            targets.forEach { o -> InkRepo.setAu(o, InkRepo.auList(o).filter { it != c.id }); onChanged(o) }
                            if (ClipPlayer.owner == c.id) ClipPlayer.stop()
                            AudioSync.kill(ctx, uid, c.id); delArm = false; rev++
                            cid = null; if (!wide) detail = false else rowsNow().firstOrNull()?.let { open(it.id) }
                            toast("Recording deleted")
                        }
                    }, small = true, danger = true)
                }
                Spacer(Modifier.height(16.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Orb(false) }
            }
        }
    }

    Dialog(onDismissRequest = { if (!wide && detail && !recMine) goBack() else { stopAll(); onDismiss() } }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(StBg).systemBarsPadding()) {
            if (wide) Row(Modifier.fillMaxSize()) { ListPane(Modifier.width(340.dp).fillMaxHeight()); DetailPane(Modifier.weight(1f).fillMaxHeight()) }
            else if (detail || recMine) DetailPane(Modifier.fillMaxSize())
            else ListPane(Modifier.fillMaxSize())
        }
    }
}
