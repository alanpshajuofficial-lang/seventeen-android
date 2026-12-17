package app.seventeen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import java.util.concurrent.atomic.AtomicBoolean

/* ======== Advanced studio: layers and clips on a timeline, like a video editor but for sound ======== */

/** One piece of audio that clips can come from (it is never changed, so undo is exact). */
class ASrc(val d: FloatArray, val pk: StPeaks, val name: String)

/** A clip on the timeline: the part a to b of its source, placed at `start`, with its own volume, fades and speed. */
data class AClip(val id: Int, val src: ASrc, val start: Float, val a: Float, val b: Float, val gain: Float = 1f, val fi: Float = 0f, val fo: Float = 0f, val speed: Float = 1f) {
    val dur: Float get() = (b - a) / speed
    val end: Float get() = start + dur
}

/** A layer (a row of the timeline). */
data class ATrack(val id: Int, val name: String, val vol: Float = 1f, val mute: Boolean = false, val solo: Boolean = false, val clips: List<AClip> = emptyList())

/** The layers of one recording, kept with it so they can be opened and changed again after saving. */
class AdvProject(val tracks: List<ATrack>)

object AdvStore {
    /** the project that belongs to a given audio array (the mix it produced, or the recording it was loaded with) */
    val byD = java.util.WeakHashMap<FloatArray, AdvProject>()
    private fun dir(c: android.content.Context, id: String) = java.io.File(c.filesDir, "adv/" + id)
    fun exists(c: android.content.Context, id: String) = java.io.File(dir(c, id), "project.json").exists()
    fun delete(c: android.content.Context, id: String) { try { dir(c, id).deleteRecursively() } catch (e: Exception) { } }

    fun save(c: android.content.Context, id: String, p: AdvProject) {
        try {
            val d = dir(c, id); d.deleteRecursively(); d.mkdirs()
            val srcs = ArrayList<ASrc>()
            for (t in p.tracks) for (cl in t.clips) if (srcs.none { it === cl.src }) srcs.add(cl.src)
            val sj = org.json.JSONArray()
            srcs.forEachIndexed { k, sr ->
                java.io.DataOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(java.io.File(d, "s$k.pcm")), 1 shl 16)).use { o ->
                    val buf = java.nio.ByteBuffer.allocate(8192 * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    var i = 0
                    while (i < sr.d.size) {
                        buf.clear(); val n = minOf(8192, sr.d.size - i)
                        for (q in 0 until n) buf.putShort((sr.d[i + q].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                        o.write(buf.array(), 0, n * 2); i += n
                    }
                }
                sj.put(org.json.JSONObject().put("name", sr.name))
            }
            val tj = org.json.JSONArray()
            for (t in p.tracks) {
                val cj = org.json.JSONArray()
                for (cl in t.clips) cj.put(org.json.JSONObject().put("id", cl.id).put("src", srcs.indexOfFirst { it === cl.src }).put("start", cl.start.toDouble()).put("a", cl.a.toDouble()).put("b", cl.b.toDouble()).put("gain", cl.gain.toDouble()).put("fi", cl.fi.toDouble()).put("fo", cl.fo.toDouble()).put("speed", cl.speed.toDouble()))
                tj.put(org.json.JSONObject().put("id", t.id).put("name", t.name).put("vol", t.vol.toDouble()).put("mute", t.mute).put("solo", t.solo).put("clips", cj))
            }
            java.io.File(d, "project.json").writeText(org.json.JSONObject().put("v", 1).put("srcs", sj).put("tracks", tj).toString())
        } catch (e: Exception) { delete(c, id) }
    }

    fun load(c: android.content.Context, id: String): AdvProject? {
        try {
            val d = dir(c, id); val f = java.io.File(d, "project.json"); if (!f.exists()) return null
            val j = org.json.JSONObject(f.readText()); val sj = j.getJSONArray("srcs")
            val srcs = ArrayList<ASrc>()
            for (k in 0 until sj.length()) {
                val bytes = java.io.File(d, "s$k.pcm").readBytes(); val bb = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                val n = bytes.size / 2; val y = FloatArray(n) { bb.getShort(it * 2) / 32767f }
                srcs.add(ASrc(y, AudioEd.peaks(y), sj.getJSONObject(k).optString("name", "Audio")))
            }
            val tj = j.getJSONArray("tracks"); val tracks = ArrayList<ATrack>()
            for (i in 0 until tj.length()) {
                val t = tj.getJSONObject(i); val cj = t.getJSONArray("clips"); val cl = ArrayList<AClip>()
                for (q in 0 until cj.length()) { val x = cj.getJSONObject(q); val si = x.getInt("src"); if (si !in srcs.indices) continue
                    cl.add(AClip(x.getInt("id"), srcs[si], x.getDouble("start").toFloat(), x.getDouble("a").toFloat(), x.getDouble("b").toFloat(), x.optDouble("gain", 1.0).toFloat(), x.optDouble("fi", 0.0).toFloat(), x.optDouble("fo", 0.0).toFloat(), x.optDouble("speed", 1.0).toFloat())) }
                tracks.add(ATrack(t.getInt("id"), t.optString("name", "Layer"), t.optDouble("vol", 1.0).toFloat(), t.optBoolean("mute"), t.optBoolean("solo"), cl))
            }
            return if (tracks.isEmpty()) null else AdvProject(tracks)
        } catch (e: Exception) { return null }
    }
}

object AdvMix {
    private val cache = LinkedHashMap<String, FloatArray>()

    private fun resample(x: FloatArray, n: Int): FloatArray {
        if (x.isEmpty() || n <= 0) return FloatArray(maxOf(0, n))
        return FloatArray(n) { val p = it.toFloat() * x.size / n; val i = p.toInt(); val f = p - i; val a = x[minOf(i, x.size - 1)]; val b = x[minOf(i + 1, x.size - 1)]; a + (b - a) * f }
    }

    /** Changes the speed but keeps the voice at the same pitch (overlap-add that lines up the waves). */
    fun stretch(x: FloatArray, speed: Float): FloatArray {
        val win = 1024; val hs = win / 2; val ha = hs * speed; val srch = 256
        val outLen = (x.size / speed).toInt()
        if (x.size < win * 3 || outLen < win * 2) return resample(x, outLen)
        val out = FloatArray(outLen + win * 2)
        val hann = FloatArray(win) { (0.5 - 0.5 * Math.cos(2.0 * Math.PI * it / win)).toFloat() }
        var prev = 0; var m = 0
        while (true) {
            val o = m * hs; if (o >= outLen) break
            val nominal = Math.round(m * ha); if (nominal >= x.size - 1) break
            var pos: Int
            if (m == 0) pos = 0 else {
                val target = prev + hs
                val lo = maxOf(0, nominal - srch); val hi = minOf(x.size - win, nominal + srch)
                var best = minOf(maxOf(nominal, 0), maxOf(0, x.size - win)); var bs = -Float.MAX_VALUE; var c = lo
                while (c <= hi) {
                    var s = 0f; var k = 0
                    while (k < win) { val ti = target + k; if (ti >= x.size) break; s += x[c + k] * x[ti]; k += 4 }
                    if (s > bs) { bs = s; best = c }
                    c += 2
                }
                pos = best
            }
            pos = minOf(pos, x.size - win)
            for (k in 0 until win) out[o + k] += x[pos + k] * hann[k]
            prev = pos; m++
        }
        return out.copyOf(outLen)
    }

    /** The finished sound of one clip: cut out, speed, volume and fades applied. */
    fun clip(c: AClip): FloatArray {
        val sd = c.src.d
        val ia = Math.round(c.a * SRE).coerceIn(0, sd.size); val ib = Math.round(c.b * SRE).coerceIn(ia, sd.size)
        val key = System.identityHashCode(c.src).toString() + ":" + ia + ":" + ib + ":" + c.speed
        val base: FloatArray = if (c.speed == 1f) sd.copyOfRange(ia, ib) else (cache[key] ?: stretch(sd.copyOfRange(ia, ib), c.speed).also { cache[key] = it; if (cache.size > 8) cache.remove(cache.keys.first()) })
        val y = base.copyOf(); val n = y.size
        val fi = Math.round(c.fi * SRE).coerceIn(0, n); val fo = Math.round(c.fo * SRE).coerceIn(0, n)
        for (k in 0 until n) {
            var g = c.gain
            if (k < fi) g *= k.toFloat() / fi
            if (k >= n - fo) g *= (n - 1 - k).toFloat() / maxOf(1, fo)
            if (k < 110) g *= k / 110f
            if (n - 1 - k < 110) g *= (n - 1 - k) / 110f
            y[k] *= g
        }
        return y
    }

    fun total(tracks: List<ATrack>): Float = tracks.flatMap { it.clips }.maxOfOrNull { it.end } ?: 0f

    /** Everything mixed into one recording. Layers that are muted (or not solo while another is solo) stay out. */
    fun render(tracks: List<ATrack>): FloatArray {
        val anySolo = tracks.any { it.solo }
        val out = FloatArray(Math.round(total(tracks) * SRE) + 1)
        for (t in tracks) {
            if (t.mute || (anySolo && !t.solo)) continue
            for (c in t.clips) {
                val y = clip(c); val o = Math.round(c.start * SRE)
                for (k in y.indices) { val i = o + k; if (i in out.indices) out[i] += y[k] * t.vol }
            }
        }
        for (i in out.indices) { val v = out[i]; val m = Math.abs(v); if (m > .9f) out[i] = (if (v < 0) -1f else 1f) * (.9f + .1f * Math.tanh(((m - .9f) / .1f).toDouble()).toFloat()) }
        return out
    }
}

private val TRACK_COLORS = listOf(Color(0xFFB196FF), Color(0xFF64D2FF), Color(0xFFFFD60A), Color(0xFF30D158), Color(0xFFFF9F0A))

@Composable
private fun AdvSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, fmt: (Float) -> String, onDone: (Float) -> Unit) {
    var v by remember(value) { mutableStateOf(value) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = ix(13f, color = StMut)); Text(fmt(v), style = ix(13f, FontWeight.Medium, Plex, StInk))
        }
        Slider(value = v, onValueChange = { v = it }, onValueChangeFinished = { onDone(v) }, valueRange = range, colors = SliderDefaults.colors(thumbColor = StAcc, activeTrackColor = StAcc, inactiveTrackColor = Color(0x22FFFFFF)))
    }
}

@Composable
fun AdvStudio(
    init: FloatArray, parts: List<FloatArray>, name: String, project: AdvProject?,
    sources: List<Pair<String, String>>, loadSource: suspend (String) -> FloatArray?, pickFile: () -> Unit,
    incoming: Pair<String, FloatArray>?, onIncomingUsed: () -> Unit, backSignal: Int,
    toast: (String) -> Unit, onApply: (FloatArray, AdvProject) -> Unit, onClose: () -> Unit
) {
    val ctx = LocalContext.current; val dens = LocalDensity.current.density; val scope = rememberCoroutineScope()
    val idc = remember { intArrayOf(1 + (project?.tracks?.maxOfOrNull { t -> maxOf(t.id, t.clips.maxOfOrNull { it.id } ?: 0) } ?: 0)) }
    var tracks by remember {
        mutableStateOf(project?.tracks ?: run {
            val main = ASrc(init, AudioEd.peaks(init), name)
            listOf(ATrack(idc[0]++, "Voice", clips = parts.map { AClip(idc[0]++, main, it[0], it[0], it[1]) }))
        })
    }
    val hist = remember { ArrayList<List<ATrack>>() }; val redo = remember { ArrayList<List<ATrack>>() }
    var dirty by remember { mutableStateOf(false) }
    var ph by remember { mutableStateOf(0f) }
    var pps by remember { mutableStateOf(70f) }
    var sel by remember { mutableStateOf<Int?>(null) }
    var selT by remember { mutableStateOf<Int?>(null) }
    var tgt by remember { mutableStateOf<Int?>(null) }
    var playing by remember { mutableStateOf(false) }
    var mixDirty by remember { mutableStateOf(true) }
    var mixDur by remember { mutableStateOf(0f) }
    var busy by remember { mutableStateOf<String?>(null) }
    var addOpen by remember { mutableStateOf(false) }
    var leaveAsk by remember { mutableStateOf(false) }
    val player = remember { StPlayer() }
    val total = AdvMix.total(tracks)
    var rec by remember { mutableStateOf(false) }
    var recN by remember { mutableStateOf(0) }
    var recFrom by remember { mutableStateOf(0f) }
    /** live sound levels while recording (100 per second), drawn as a red clip that grows on the chosen layer */
    val recPk = remember { FloatArray(100 * 60 * 60) }
    var recPkN by remember { mutableStateOf(0) }
    val recStop = remember { AtomicBoolean(false) }
    var recJob by remember { mutableStateOf<Deferred<FloatArray>?>(null) }
    val tp = remember { android.graphics.Paint().apply { isAntiAlias = true; color = 0x70FFFFFF; textSize = 10f * dens } }

    DisposableEffect(Unit) { onDispose { player.release(); recStop.set(true) } }
    LaunchedEffect(rec) { while (rec) { androidx.compose.runtime.withFrameNanos { }; ph = recFrom + recN / 44100f } }
    fun stopPlay() { if (playing) { player.pause(); playing = false } }
    fun commit(n: List<ATrack>) { hist.add(tracks); if (hist.size > 40) hist.removeAt(0); redo.clear(); tracks = n; dirty = true; mixDirty = true; stopPlay() }
    fun findClip(id: Int?): AClip? = if (id == null) null else tracks.flatMap { it.clips }.firstOrNull { it.id == id }
    fun editClip(id: Int, f: (AClip) -> AClip) = commit(tracks.map { t -> t.copy(clips = t.clips.map { if (it.id == id) f(it) else it }) })

    fun target(): ATrack = tracks.firstOrNull { it.id == tgt } ?: tracks.first()
    /** puts a sound into the chosen layer, at the playhead (it can be an empty layer you made, or one that already has clips) */
    fun addLayer(nm: String, y: FloatArray) {
        val t = target()
        val src = ASrc(y, AudioEd.peaks(y), nm)
        val c = AClip(idc[0]++, src, maxOf(0f, ph), 0f, y.size.toFloat() / SRE)
        commit(tracks.map { if (it.id == t.id) it.copy(clips = it.clips + c) else it })
        sel = c.id; selT = null; toast("Added to " + t.name + " at " + stFmt(maxOf(0f, ph)) + ".")
    }
    fun addEmptyLayer() {
        if (tracks.size >= 5) { toast("Five layers is the most. Delete one first."); return }
        val t = ATrack(idc[0]++, "Layer " + (tracks.size + 1))
        commit(tracks + t); tgt = t.id; selT = t.id; sel = null
    }
    fun startRec() {
        if (Rec.st != "idle") { toast("Stop the other recording first."); return }
        stopPlay(); recStop.set(false); recFrom = maxOf(0f, ph); recN = 0; recPkN = 0; rec = true
        recJob = scope.async(Dispatchers.IO) {
            val sr = 44100
            val mb = android.media.AudioRecord.getMinBufferSize(sr, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT)
            val ar = try { android.media.AudioRecord(android.media.MediaRecorder.AudioSource.MIC, sr, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, maxOf(mb, sr)) } catch (x: Exception) { null }
            if (ar == null || ar.state != android.media.AudioRecord.STATE_INITIALIZED) { try { ar?.release() } catch (x: Exception) { }; return@async FloatArray(0) }
            var out = FloatArray(SRE * 30); var n = 0; val sb = ShortArray(1024); var pkM = 0f; var pkC = 0; var pkN = 0
            try {
                ar.startRecording()
                while (!recStop.get()) {
                    val r = ar.read(sb, 0, sb.size); if (r < 0) break
                    val m = r / 2; if (m == 0) continue
                    if (n + m + 1 > out.size) out = out.copyOf(maxOf(out.size * 2, n + m + 1))
                    for (i in 0 until m) {
                        val v = (sb[2 * i] + sb[2 * i + 1]) / 65536f; out[n + i] = v
                        val a = if (v < 0) -v else v; if (a > pkM) pkM = a
                        if (++pkC >= SRE / 100) { if (pkN < recPk.size) recPk[pkN++] = pkM; pkM = 0f; pkC = 0 }
                    }
                    n += m; recPkN = pkN; recN = n * 2
                }
            } finally { try { ar.stop() } catch (x: Exception) { }; ar.release() }
            out.copyOf(n)
        }
    }
    fun stopRec(keep: Boolean) {
        val job = recJob ?: return; recStop.set(true); recJob = null
        scope.launch {
            val y = try { job.await() } catch (x: Exception) { FloatArray(0) }
            rec = false
            if (!keep) return@launch
            if (y.size < SRE / 5) { toast(if (y.isEmpty()) "Could not use the microphone." else "Nothing was recorded."); return@launch }
            ph = recFrom; addLayer("Recording", y)
        }
    }
    val micAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> if (ok) startRec() else toast("Allow the microphone to record.") }
    fun recClick() {
        if (rec) { stopRec(true); return }
        if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) micAsk.launch(android.Manifest.permission.RECORD_AUDIO) else startRec()
    }
    fun tryClose() { if (rec) { stopRec(false); return }; if (dirty) leaveAsk = true else onClose() }
    LaunchedEffect(backSignal) { if (backSignal > 0) { if (addOpen) addOpen = false else if (leaveAsk) leaveAsk = false else tryClose() } }
    LaunchedEffect(incoming) { val inc = incoming; if (inc != null) { addLayer(inc.first, inc.second); onIncomingUsed() } }

    fun togglePlay() {
        if (playing) { stopPlay(); return }
        scope.launch {
            if (mixDirty || mixDur <= 0f) {
                busy = "Getting the mix ready…"
                val mix = withContext(Dispatchers.Default) { AdvMix.render(tracks) }
                if (mix.size < SRE / 10) { busy = null; toast("Nothing to play yet."); return@launch }
                val f = withContext(Dispatchers.IO) { AudioEd.writeWav(ctx, mix) }
                player.load(f); mixDirty = false; mixDur = mix.size.toFloat() / SRE; busy = null
            }
            if (ph >= mixDur - .05f) ph = 0f
            player.seek(ph); player.play(1f); playing = true
        }
    }
    LaunchedEffect(playing) {
        var ctL = -1f; var ctT = 0L; var ctP = 0f
        while (playing) {
            androidx.compose.runtime.withFrameNanos { }
            val ct = player.pos; val nt = System.nanoTime()
            if (ct != ctL) { ctL = ct; ctT = nt; ctP = ct }
            ph = minOf(ctP + (nt - ctT) / 1e9f, ct + .12f)
            if (!player.isPlaying) { playing = false }
        }
    }

    fun apply() {
        scope.launch {
            busy = "Mixing…"
            val mix = withContext(Dispatchers.Default) { AdvMix.render(tracks) }
            busy = null
            if (mix.size < SRE / 10) toast("There is nothing to apply yet.") else onApply(mix, AdvProject(tracks))
        }
    }

    val RULER = 24f; val TH = 74f
    Box(Modifier.fillMaxSize().background(StBg)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StRound("x", "Close the advanced studio", onClick = { tryClose() })
                Column(Modifier.weight(1f)) { Text("Advanced studio", style = ix(15f, FontWeight.Bold, Syne, StInk), maxLines = 1); Text(name, style = ix(12f, color = StMut), maxLines = 1) }
                StRound("undo", "Undo", onClick = { if (hist.isNotEmpty()) { redo.add(tracks); tracks = hist.removeAt(hist.size - 1); mixDirty = true; stopPlay(); dirty = true } })
                StRound("redo", "Redo", onClick = { if (redo.isNotEmpty()) { hist.add(tracks); tracks = redo.removeAt(redo.size - 1); mixDirty = true; stopPlay(); dirty = true } })
                StBtn("Apply", "chk", { apply() }, primary = true, enabled = total > 0f && busy == null && !rec)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)) {
                Text(stFmt(ph), style = ix(34f, FontWeight.Medium, Plex, StInk))
                Text("/ " + stFmt(total), style = ix(14f, family = Plex, color = StMut))
                StRound(if (playing) "pause" else "play", if (playing) "Pause" else "Play", big = true, onClick = { if (!rec) togglePlay() })
            }
            // ---- the timeline: layer names on the left, the clips on the right, the playhead fixed in the middle
            Row(Modifier.fillMaxWidth().height((RULER + TH * tracks.size).dp).clip(RoundedCornerShape(16.dp)).background(Color(0x0AFFFFFF)).border(1.dp, StEdge, RoundedCornerShape(16.dp))) {
                Column(Modifier.width(68.dp).fillMaxHeight()) {
                    Spacer(Modifier.height(RULER.dp))
                    for (t in tracks) {
                        Column(Modifier.fillMaxWidth().height(TH.dp).clickable { selT = t.id; tgt = t.id; sel = null }.background(if (target().id == t.id) Color(0x2EB196FF) else Color.Transparent).padding(horizontal = 6.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                            Text(t.name, style = ix(11.5f, FontWeight.Medium, color = StInk), maxLines = 1)
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Box(Modifier.size(26.dp).clip(CircleShape).background(if (t.mute) StRed else Color(0x1FFFFFFF)).clickable { commit(tracks.map { if (it.id == t.id) it.copy(mute = !it.mute) else it }) }, contentAlignment = Alignment.Center) { Text("M", style = ix(11f, FontWeight.Bold, color = if (t.mute) Color.White else StInk)) }
                                Box(Modifier.size(26.dp).clip(CircleShape).background(if (t.solo) Color(0xFFFFD60A) else Color(0x1FFFFFFF)).clickable { commit(tracks.map { if (it.id == t.id) it.copy(solo = !it.solo) else it }) }, contentAlignment = Alignment.Center) { Text("S", style = ix(11f, FontWeight.Bold, color = if (t.solo) Color(0xFF111111) else StInk)) }
                            }
                        }
                    }
                }
                Canvas(Modifier.weight(1f).fillMaxHeight().pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val px = pps * dens; val cx = size.width / 2f; val ruler = RULER * dens; val th = TH * dens
                        val t0 = ph + (down.position.x - cx) / px
                        val ti = ((down.position.y - ruler) / th).toInt()
                        var hit: AClip? = null; var hti = -1
                        if (down.position.y >= ruler && ti in tracks.indices) { hti = ti; hit = tracks[ti].clips.lastOrNull { t0 >= it.start && t0 <= it.end } }
                        var mode = "scrub"
                        if (hit != null && hit.id == sel) {
                            val xs = cx + (hit.start - ph) * px; val xe = cx + (hit.end - ph) * px; val edge = 24f * dens
                            mode = if (Math.abs(down.position.x - xs) < edge) "trimL" else if (Math.abs(down.position.x - xe) < edge) "trimR" else "move"
                        }
                        val orig = tracks; val oc = hit
                        var moved = false; var snapped = false
                        do {
                            val ev = awaitPointerEvent()
                            if (ev.changes.size >= 2) { val z = ev.calculateZoom(); if (z != 1f) { pps = (pps * z).coerceIn(12f, 400f) }; moved = true; ev.changes.forEach { it.consume() }; continue }
                            val ch = ev.changes.firstOrNull() ?: break
                            val adx = ch.position.x - down.position.x; val ady = ch.position.y - down.position.y
                            if (!moved && Math.abs(adx) < 7f * dens && Math.abs(ady) < 7f * dens) continue
                            moved = true
                            val dt = adx / px
                            when (mode) {
                                "scrub" -> { stopPlay(); ph = (ph - (ch.position.x - ch.previousPosition.x) / px).coerceIn(0f, maxOf(total, 1f) + 5f) }
                                "move" -> if (oc != null) {
                                    var ns = maxOf(0f, oc.start + dt)
                                    val cands = ArrayList<Float>(); cands.add(ph); cands.add(0f)
                                    for (t in orig) for (c in t.clips) if (c.id != oc.id) { cands.add(c.start); cands.add(c.end) }
                                    for (c in cands) { if (Math.abs(c - ns) * px < 10f * dens) { ns = c; break }; if (Math.abs(c - (ns + oc.dur)) * px < 10f * dens) { ns = maxOf(0f, c - oc.dur); break } }
                                    val tj = ((ch.position.y - ruler) / th).toInt().coerceIn(0, orig.size - 1)
                                    val moved2 = oc.copy(start = ns)
                                    if (!snapped) { snapped = true; hist.add(orig); redo.clear(); dirty = true; stopPlay() }
                                    tracks = orig.mapIndexed { i, t -> val cl = t.clips.filter { it.id != oc.id }; if (i == tj) t.copy(clips = cl + moved2) else t.copy(clips = cl) }; mixDirty = true
                                }
                                "trimL" -> if (oc != null) {
                                    val a2 = (oc.a + dt * oc.speed).coerceIn(0f, oc.b - .1f * oc.speed); val d2 = (a2 - oc.a) / oc.speed
                                    val st = oc.start + d2
                                    if (st >= 0f) {
                                        if (!snapped) { snapped = true; hist.add(orig); redo.clear(); dirty = true; stopPlay() }
                                        tracks = orig.map { t -> t.copy(clips = t.clips.map { if (it.id == oc.id) oc.copy(a = a2, start = st) else it }) }; mixDirty = true
                                    }
                                }
                                "trimR" -> if (oc != null) {
                                    val b2 = (oc.b + dt * oc.speed).coerceIn(oc.a + .1f * oc.speed, oc.src.d.size.toFloat() / SRE)
                                    if (!snapped) { snapped = true; hist.add(orig); redo.clear(); dirty = true; stopPlay() }
                                    tracks = orig.map { t -> t.copy(clips = t.clips.map { if (it.id == oc.id) oc.copy(b = b2) else it }) }; mixDirty = true
                                }
                            }
                            ch.consume()
                        } while (ev.changes.any { it.pressed })
                        if (!moved) {
                            if (hit != null) { sel = hit.id; selT = null; tgt = tracks[hti].id }
                            else { sel = null; selT = if (hti >= 0) tracks[hti].id else null; if (hti >= 0) tgt = tracks[hti].id; stopPlay(); ph = t0.coerceIn(0f, maxOf(total, 1f) + 5f) }
                        }
                    }
                }) {
                    val W = size.width; val H = size.height; val px = pps * dens; val cx = W / 2f; val ruler = RULER * dens; val th = TH * dens
                    // ruler
                    val steps = floatArrayOf(.5f, 1f, 2f, 5f, 10f, 15f, 30f, 60f, 120f, 300f)
                    val sp = steps.firstOrNull { it * px >= 70f * dens } ?: 300f
                    val tL = ph - cx / px; val tR = ph + (W - cx) / px
                    var tk = Math.ceil((maxOf(0f, tL) / sp).toDouble()).toFloat() * sp
                    while (tk < tR) {
                        val x = cx + (tk - ph) * px; drawRect(Color(0x55FFFFFF), Offset(x, ruler - 6f * dens), Size(dens, 6f * dens))
                        drawContext.canvas.nativeCanvas.drawText(stFmt(tk).substringBefore('.'), x + 3f * dens, ruler - 9f * dens, tp); tk += sp
                    }
                    tracks.forEachIndexed { i, t ->
                        val y0 = ruler + i * th
                        if (i > 0) drawRect(Color(0x14FFFFFF), Offset(0f, y0), Size(W, dens))
                        val col = TRACK_COLORS[i % TRACK_COLORS.size]; val dim = if (t.mute) .35f else 1f
                        if (t.clips.isEmpty()) drawContext.canvas.nativeCanvas.drawText("Empty layer", 12f * dens, y0 + th / 2f + 4f * dens, tp)
                        for (c in t.clips) {
                            val xs = cx + (c.start - ph) * px; val xe = cx + (c.end - ph) * px
                            if (xe < -4f || xs > W + 4f) continue
                            val top = y0 + 6f * dens; val hh = th - 12f * dens; val sx = maxOf(xs, 0f); val ex = minOf(xe, W)
                            drawRoundRect(col.copy(alpha = .30f * dim), Offset(xs, top), Size(xe - xs, hh), CornerRadius(8f * dens))
                            // sound shape inside the clip
                            val pk = c.src.pk.p; var x = sx; val step = 3f * dens
                            while (x < ex) {
                                val st = c.a + ((x - xs) / px) * c.speed; val en = st + (step / px) * c.speed
                                val i0 = (st * 100f).toInt().coerceAtLeast(0); val i1 = maxOf(i0 + 1, (en * 100f).toInt()); var m = 0f; var k = i0
                                while (k < i1 && k < pk.size) { if (pk[k] > m) m = pk[k]; k++ }
                                val h = maxOf(2f * dens, stAmp(m * c.gain.coerceAtMost(2f)) * (hh - 8f * dens)); val yy = top + hh / 2f
                                drawRect(col.copy(alpha = .95f * dim), Offset(x, yy - h / 2f), Size(2f * dens, h))
                                x += step
                            }
                            // fade shapes
                            if (c.fi > 0f) { val w = c.fi * px; val p = Path().apply { moveTo(xs, top); lineTo(xs + w, top); lineTo(xs, top + hh); close() }; drawPath(p, Color(0x66000000)) }
                            if (c.fo > 0f) { val w = c.fo * px; val p = Path().apply { moveTo(xe, top); lineTo(xe - w, top); lineTo(xe, top + hh); close() }; drawPath(p, Color(0x66000000)) }
                            if (c.speed != 1f) drawContext.canvas.nativeCanvas.drawText(c.speed.toString() + "×", maxOf(xs, 0f) + 6f * dens, top + 14f * dens, tp)
                            if (c.id == sel) {
                                drawRoundRect(Color.White, Offset(xs, top), Size(xe - xs, hh), CornerRadius(8f * dens), style = Stroke(2f * dens))
                                drawRoundRect(Color.White, Offset(xs - 3f * dens, top + hh / 2f - 14f * dens), Size(6f * dens, 28f * dens), CornerRadius(3f * dens))
                                drawRoundRect(Color.White, Offset(xe - 3f * dens, top + hh / 2f - 14f * dens), Size(6f * dens, 28f * dens), CornerRadius(3f * dens))
                            }
                        }
                    }
                    if (rec) {
                        // the recording as it happens: a red clip on the chosen layer that grows with your voice
                        val ri = tracks.indexOfFirst { it.id == target().id }.coerceAtLeast(0)
                        val top = ruler + ri * th + 6f * dens; val hh = th - 12f * dens; val nP = recPkN
                        val xs = cx + (recFrom - ph) * px; val xe = cx + (recFrom + nP / 100f - ph) * px
                        if (xe > xs) drawRoundRect(Color(0x40FF453A), Offset(xs, top), Size(xe - xs, hh), CornerRadius(8f * dens))
                        var x = maxOf(xs, 0f); val step = 3f * dens
                        while (x < minOf(xe, W)) {
                            val t0 = (x - xs) / px; val i0 = (t0 * 100f).toInt(); val i1 = minOf(nP, maxOf(i0 + 1, ((t0 + step / px) * 100f).toInt())); var m = 0f; var k = i0
                            while (k < i1) { if (recPk[k] > m) m = recPk[k]; k++ }
                            val h = maxOf(2f * dens, stAmp(m) * (hh - 8f * dens))
                            drawRect(Color(0xFFFF453A), Offset(x, top + hh / 2f - h / 2f), Size(2f * dens, h)); x += step
                        }
                    }
                    val phc = if (rec) StRed else StAcc
                    drawRect(phc, Offset(cx - dens, 0f), Size(2f * dens, H))
                    drawCircle(phc, 4f * dens, Offset(cx, 4f * dens))
                }
            }
            StBtn("Add layer", "plus", { if (!rec) addEmptyLayer() }, Modifier.fillMaxWidth(), small = true, enabled = tracks.size < 5 && !rec)
            // ---- what to do with the selected clip or layer
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val c = findClip(sel); val lt = tracks.firstOrNull { it.id == selT }
                if (c != null) {
                    Text(c.src.name + "  ·  " + stFmt(c.start) + " to " + stFmt(c.end), style = ix(12.5f, color = StMut), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StTile("split", "Split", { if (ph > c.start + .08f && ph < c.end - .08f) { val cut = c.a + (ph - c.start) * c.speed; val c1 = c.copy(b = cut, fo = 0f); val c2 = c.copy(id = idc[0]++, a = cut, start = ph, fi = 0f); commit(tracks.map { t -> if (t.clips.any { it.id == c.id }) t.copy(clips = t.clips.flatMap { if (it.id == c.id) listOf(c1, c2) else listOf(it) }) else t }); sel = c2.id } else toast("Move the playhead (the purple line) onto the clip first.") }, Modifier.weight(1f))
                        StTile("dup", "Copy", { val c2 = c.copy(id = idc[0]++, start = c.end); commit(tracks.map { t -> if (t.clips.any { it.id == c.id }) t.copy(clips = t.clips + c2) else t }); sel = c2.id }, Modifier.weight(1f))
                        StTile("trash", "Delete", { commit(tracks.map { t -> t.copy(clips = t.clips.filter { it.id != c.id }) }); sel = null }, Modifier.weight(1f), danger = true)
                    }
                    AdvSlider("Volume", c.gain, 0f..2f, { Math.round(it * 100).toString() + "%" }) { v -> editClip(c.id) { it.copy(gain = v) } }
                    AdvSlider("Fade in", c.fi, 0f..3f, { "%.1f s".format(it) }) { v -> editClip(c.id) { it.copy(fi = minOf(v, it.dur)) } }
                    AdvSlider("Fade out", c.fo, 0f..3f, { "%.1f s".format(it) }) { v -> editClip(c.id) { it.copy(fo = minOf(v, it.dur)) } }
                    Text("Speed (the voice keeps its pitch)", style = ix(13f, color = StMut))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (s in listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f)) StBtn((if (s % 1f == 0f) s.toInt().toString() else s.toString()) + "×", null, {
                            val keepEnd = c.b; editClip(c.id) { it.copy(speed = s, b = keepEnd) }
                        }, Modifier.weight(1f), small = true, on = c.speed == s)
                    }
                } else if (lt != null) {
                    Text(lt.name, style = ix(14f, FontWeight.SemiBold, color = StInk), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    AdvSlider("Layer volume", lt.vol, 0f..2f, { Math.round(it * 100).toString() + "%" }) { v -> commit(tracks.map { if (it.id == lt.id) it.copy(vol = v) else it }) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StBtn(if (lt.mute) "Unmute" else "Mute", null, { commit(tracks.map { if (it.id == lt.id) it.copy(mute = !it.mute) else it }) }, Modifier.weight(1f), on = lt.mute)
                        StBtn("Solo", null, { commit(tracks.map { if (it.id == lt.id) it.copy(solo = !it.solo) else it }) }, Modifier.weight(1f), on = lt.solo)
                        StBtn("Delete", "trash", { if (tracks.size > 1) { commit(tracks.filter { it.id != lt.id }); selT = null } else toast("You need at least one layer.") }, Modifier.weight(1f), danger = true)
                    }
                } else {
                    Text("Tap a clip to select it. Drag its middle to move it, or its white edges to trim it. Drag it up or down to change layer. Drag on empty space to scrub, pinch to zoom. Tap a layer's name to choose where Record and Add audio go.", style = ix(12.5f, color = StMut), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                }
                val tn = target().name
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StBtn(if (rec) "Stop  " + stFmt(recN / 44100f) else "Record into " + tn, if (rec) "chk" else "mic", { recClick() }, Modifier.weight(1f), primary = rec, danger = !rec, enabled = busy == null)
                    StBtn("Add audio", "plus", { if (!rec) addOpen = true }, Modifier.weight(1f), enabled = busy == null && !rec)
                }
                if (rec) Text("Recording into " + tn + " at " + stFmt(recFrom) + ". Tap Stop when you are done.", style = ix(12.5f, color = StMut), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            }
        }
        if (addOpen) Box(Modifier.fillMaxSize().background(Color(0xB3000000)).clickable { addOpen = false }, contentAlignment = Alignment.Center) {
            Column(Modifier.padding(24.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xFF17171C)).clickable(enabled = false) { }.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Add audio", style = ix(18f, FontWeight.Bold, Syne, StInk), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                Text("It goes into " + target().name + ", starting at the playhead, " + stFmt(maxOf(0f, ph)) + ".", style = ix(13f, color = StMut), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((id, label) in sources) StBtn(label, null, {
                        addOpen = false; busy = "Adding…"
                        scope.launch { val y = loadSource(id); busy = null; if (y == null || y.isEmpty()) toast("That recording could not be added.") else addLayer(label.substringBefore("  ·"), y) }
                    }, Modifier.fillMaxWidth())
                }
                StBtn("From an audio file…", null, { addOpen = false; pickFile() }, Modifier.fillMaxWidth())
                StBtn("Cancel", null, { addOpen = false }, Modifier.fillMaxWidth())
            }
        }
        if (leaveAsk) Box(Modifier.fillMaxSize().background(Color(0xB3000000)), contentAlignment = Alignment.Center) {
            Column(Modifier.padding(24.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xFF17171C)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Leave without applying?", style = ix(18f, FontWeight.Bold, Syne, StInk), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                Text("The changes you made in the advanced studio will be lost.", style = ix(13f, color = StMut), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                StBtn("Keep working", null, { leaveAsk = false }, Modifier.fillMaxWidth(), primary = true)
                StBtn("Leave", null, { leaveAsk = false; onClose() }, Modifier.fillMaxWidth(), danger = true)
            }
        }
        if (busy != null) Box(Modifier.fillMaxSize().background(Color(0x80000000)), contentAlignment = Alignment.Center) { Text(busy ?: "", style = ix(15f, FontWeight.Medium, color = StInk)) }
    }
}
