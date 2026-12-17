package app.seventeen

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Handwriting reading, free and on this phone: Google's handwriting reader (ML Kit digital ink, the one in Gboard) reads the pen strokes themselves.
 * English only. The words it reads are kept per page in users/{uid}/ink_hw/{pageId} = {j: {s, w, a}, s, ts, by} so the website can search them too.
 * w = words of the best reading with their place on the page, a = words of the reader's other guesses (a misread word is still found).
 */
object Hw {
    var state by mutableStateOf("off")        // off, getting, ready, failed
    var rev by mutableIntStateOf(0)            // bumps when the index changes (search lists redraw)
    @Volatile var pendHl: Pair<String, FloatArray>? = null   // a search result to show when its note opens
    private var model: DigitalInkRecognitionModel? = null
    private var rec: DigitalInkRecognizer? = null
    private val lock = Mutex()
    private val idx = HashMap<String, JSONObject>()   // pageId -> {s, w, a}
    private var loaded = false
    private var file: File? = null
    private var lastTs = 0L

    private fun mdl(): DigitalInkRecognitionModel = model ?: DigitalInkRecognitionModel.builder(DigitalInkRecognitionModelIdentifier.fromLanguageTag("en-US")!!).build().also { model = it }

    /** download the English reader once (about 20 MB), then it works offline */
    suspend fun ensure(): Boolean {
        if (rec != null) return true
        return try {
            val m = mdl(); val mgr = RemoteModelManager.getInstance()
            if (!mgr.isModelDownloaded(m).await()) { state = "getting"; mgr.download(m, DownloadConditions.Builder().build()).await() }
            rec = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(m).setMaxResultCount(4).build())
            state = "ready"; true
        } catch (e: Exception) { state = "failed"; false }
    }

    // ---------- strokes into lines ----------
    class SB(val o: JSONObject, val i: Int, val x0: Float, val y0: Float, val x1: Float, val y1: Float) { val cy get() = (y0 + y1) / 2; val h get() = y1 - y0; val w get() = x1 - x0 }
    fun inkStrokes(pg: JSONObject): List<JSONObject> {
        val a = pg.optJSONArray("o") ?: return emptyList(); val out = ArrayList<JSONObject>()
        for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; if (o.optString("t") != "s") continue; val p = o.optJSONArray("p") ?: continue; if (p.length() < 2) continue; if (o.has("a") && o.optDouble("a", 1.0) < .6) continue; out.add(o) }
        return out
    }
    /** the same fingerprint the website's hw.js makes (pageSig), so both know when a page changed since it was read */
    fun sig(pg: JSONObject): String {
        val st = inkStrokes(pg); val sb = StringBuilder()
        for (o in st) { val p = o.optJSONArray("p")!!; sb.append(o.optString("id")).append(':').append(p.length()).append(',').append(jsRound(p.optDouble(0))).append(',').append(jsRound(p.optDouble(1))).append(';') }
        var h = -2128831035 // 2166136261
        for (ch in sb) { h = h xor ch.code; h *= 16777619 }
        return Integer.toUnsignedString(h, 36) + "." + st.size + ".m1"
    }
    private fun jsRound(v: Double): Long = Math.floor(v + .5).toLong()
    private fun box(o: JSONObject, i: Int): SB? {
        val p = o.optJSONArray("p") ?: return null; var x0 = 1e9f; var y0 = 1e9f; var x1 = -1e9f; var y1 = -1e9f
        var k = 0; while (k + 1 < p.length()) { val x = p.optDouble(k).toFloat(); val y = p.optDouble(k + 1).toFloat(); if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y; k += 2 }
        return if (x1 < x0) null else SB(o, i, x0, y0, x1, y1)
    }
    private fun med(l: List<Float>): Float { if (l.isEmpty()) return 0f; val s = l.sorted(); return s[s.size / 2] }

    /**
     * groups of strokes that make one line of writing. Handwriting is written in order, so strokes are followed in the order
     * they were written: a stroke stays on the current line while it is level with the last few strokes and not far to the side.
     * Dots, i-dots and t-crosses added a moment later join the line they sit on. Drawings (much bigger than writing) are left out.
     */
    fun lines(strokes: List<JSONObject>): List<List<SB>> {
        val bs = strokes.mapIndexedNotNull { i, o -> box(o, i) }
        if (bs.isEmpty()) return emptyList()
        val mh = max(6f, med(bs.filter { it.h > 3f }.map { it.h }).let { if (it <= 0f) 20f else it })
        val txt = bs.filter { !(it.h > mh * 4.5f && it.w > mh * 4.5f) && !(it.h < mh * .3f && it.w > mh * 6f) }
        fun small(b: SB) = b.h < mh * .45f && b.w < mh * .6f
        val segs = ArrayList<ArrayList<SB>>(); var cur = ArrayList<SB>()
        for (b in txt) {   // writing order
            if (cur.isEmpty()) { cur.add(b); continue }
            val rec = cur.filter { !small(it) }.takeLast(4).ifEmpty { cur.takeLast(2) }
            val cy = med(rec.map { it.cy }); val bh = max(mh, med(rec.map { it.h }))
            val right = rec.maxOf { it.x1 }; val left = cur.minOf { it.x0 }
            val same = if (small(b)) b.cy > cur.minOf { it.y0 } - mh * .9f && b.cy < cur.maxOf { it.y1 } + mh * .6f && b.x0 > left - mh && b.x1 < right + mh * 3f
                       else abs(b.cy - cy) < .75f * bh && b.x0 - right < mh * 4f && b.x1 > left - mh * 2.5f
            if (same) cur.add(b) else { segs.add(cur); cur = arrayListOf(b) }
        }
        if (cur.isNotEmpty()) segs.add(cur)
        // pieces that are only dots or dashes join the line they sit next to; pieces written later onto an existing line join it
        val out = ArrayList<ArrayList<SB>>()
        for (s in segs) {
            val sx0 = s.minOf { it.x0 }; val sx1 = s.maxOf { it.x1 }; val sy0 = s.minOf { it.y0 }; val sy1 = s.maxOf { it.y1 }; val scy = (sy0 + sy1) / 2
            val tiny = s.all { small(it) }
            val host = out.lastOrNull { o -> val ox0 = o.minOf { it.x0 }; val ox1 = o.maxOf { it.x1 }; val oy0 = o.minOf { it.y0 }; val oy1 = o.maxOf { it.y1 }
                val ocy = med(o.filter { !small(it) }.map { it.cy }.ifEmpty { o.map { it.cy } })
                if (tiny) sx1 > ox0 - mh * .5f && sx0 < ox1 + mh * .8f && scy > oy0 - mh * .9f && scy < oy1 + mh * .6f
                else abs(scy - ocy) < mh * .6f && sx0 < ox1 + mh * 2.5f && sx1 > ox0 - mh * 2.5f }
            if (host != null) host.addAll(s) else if (!tiny || s.size > 2) out.add(s)
        }
        return out.map { l -> l.sortedBy { it.i } }
    }

    private fun inkOf(seg: List<SB>): Ink {
        val ib = Ink.builder(); var t = 1_000_000L
        val x0 = seg.minOf { it.x0 }; val y0 = seg.minOf { it.y0 }
        for (b in seg.sortedBy { it.i }) {   // writing order
            val p = b.o.optJSONArray("p") ?: continue; val sb = Ink.Stroke.builder(); var k = 0
            while (k + 1 < p.length()) { sb.addPoint(Ink.Point.create(p.optDouble(k).toFloat() - x0, p.optDouble(k + 1).toFloat() - y0, t)); t += 8; k += 2 }
            ib.addStroke(sb.build()); t += 120
        }
        return ib.build()
    }

    /** read one line: the reader's guesses, best first */
    suspend fun readLine(seg: List<SB>, pre: String = ""): List<String> {
        val r = rec ?: return emptyList()
        val w = seg.maxOf { it.x1 } - seg.minOf { it.x0 }; val h = seg.maxOf { it.y1 } - seg.minOf { it.y0 }
        val ctx = RecognitionContext.builder().setPreContext(pre.takeLast(20)).setWritingArea(WritingArea(max(w, 10f) * 1.05f, max(h, 10f) * 1.6f)).build()
        return try { r.recognize(inkOf(seg), ctx).await().candidates.map { it.text.trim() }.filter { it.isNotEmpty() }.distinct() } catch (e: Exception) { emptyList() }
    }

    /** where each word of one reading sits: cut the line at its widest gaps, or by letter count when the writing is joined up */
    private fun wordBoxes(seg: List<SB>, text: String): List<Pair<String, FloatArray>> {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }; if (words.isEmpty()) return emptyList()
        val y0 = seg.minOf { it.y0 }; val y1 = seg.maxOf { it.y1 }; val lx0 = seg.minOf { it.x0 }; val lx1 = seg.maxOf { it.x1 }
        val mh = max(4f, med(seg.map { it.h }))
        // clusters of strokes that touch side by side
        val cl = ArrayList<FloatArray>()
        for (b in seg.sortedBy { it.x0 }) { val l = cl.lastOrNull(); if (l != null && b.x0 <= l[1] + mh * .12f) l[1] = max(l[1], b.x1) else cl.add(floatArrayOf(b.x0, b.x1)) }
        val n = words.size
        if (n == 1) return listOf(words[0] to floatArrayOf(lx0, y0, lx1, y1))
        if (cl.size >= n) {
            val gaps = (0 until cl.size - 1).map { it to (cl[it + 1][0] - cl[it][1]) }.sortedByDescending { it.second }.take(n - 1)
            if (gaps.minOf { it.second } > mh * .28f) {
                val cuts = gaps.map { it.first }.sorted(); val out = ArrayList<Pair<String, FloatArray>>(); var s = 0
                for ((k, c) in (cuts + (cl.size - 1)).withIndex()) { out.add(words[k] to floatArrayOf(cl[s][0], y0, cl[c][1], y1)); s = c + 1 }
                return out
            }
        }
        val tot = words.sumOf { it.length + 1 }.toFloat(); var acc = 0f; val out = ArrayList<Pair<String, FloatArray>>()
        for (wd in words) { val a = lx0 + (lx1 - lx0) * acc / tot; acc += wd.length + 1; val b = lx0 + (lx1 - lx0) * (acc - 1) / tot; out.add(wd to floatArrayOf(a, y0, b, y1)) }
        return out
    }
    private fun r1(v: Float) = (v * 10f).roundToInt() / 10.0

    /** read a whole page into {s, w, a} */
    suspend fun readPage(pg: JSONObject): JSONObject? {
        if (!ensure()) return null
        return withContext(Dispatchers.Default) {
            val w = JSONArray(); val a = JSONArray(); var pre = ""
            for (seg in lines(inkStrokes(pg))) {
                val c = readLine(seg, pre); if (c.isEmpty()) continue
                for ((t, b) in wordBoxes(seg, c[0])) if (norm(t).isNotEmpty()) w.put(JSONArray().put(t).put(r1(b[0])).put(r1(b[1])).put(r1(b[2])).put(r1(b[3])))
                for (alt in c.drop(1).take(3)) for ((t, b) in wordBoxes(seg, alt)) if (norm(t).isNotEmpty()) a.put(JSONArray().put(t).put(r1(b[0])).put(r1(b[1])).put(r1(b[2])).put(r1(b[3])))
                pre = c[0]
            }
            JSONObject().put("s", sig(pg)).put("w", w).put("a", a)
        }
    }

    /** the strokes written with Write to text, as lines of typed text */
    suspend fun readBlock(strokes: List<JSONObject>): String? {
        if (!ensure()) return null
        return withContext(Dispatchers.Default) {
            val out = ArrayList<String>(); var pre = ""
            for (seg in lines(strokes)) { val c = readLine(seg, pre); if (c.isNotEmpty()) { out.add(c[0]); pre = c[0] } }
            if (out.isEmpty()) null else out.joinToString("\n")
        }
    }

    // ---------- the index on this phone and in the cloud ----------
    private fun col(uid: String) = FirebaseFirestore.getInstance().collection("users").document(uid).collection("ink_hw")
    fun load(ctx: Context) {
        if (loaded) return; loaded = true
        val f = File(ctx.filesDir, "hwidx.json"); file = f
        try { if (f.exists()) { val j = JSONObject(f.readText()); lastTs = j.optLong("ts"); val m = j.optJSONObject("m"); if (m != null) for (k in m.keys()) m.optJSONObject(k)?.let { idx[k] = it } } } catch (e: Exception) { }
    }
    private fun persist() { val f = file ?: return; try { val m = JSONObject(); synchronized(idx) { for ((k, v) in idx) m.put(k, v) }; f.writeText(JSONObject().put("ts", lastTs).put("m", m).toString()) } catch (e: Exception) { } }
    fun get(pid: String): JSONObject? = synchronized(idx) { idx[pid] }

    /** words read on other devices (or earlier) since the last time */
    suspend fun pull(ctx: Context, uid: String) {
        load(ctx)
        try {
            val s = kotlinx.coroutines.withTimeoutOrNull(8000) { col(uid).whereGreaterThan("ts", lastTs).get().await() } ?: return; var n = 0
            for (d in s.documents) { val j = d.getString("j") ?: continue; try { synchronized(idx) { idx[d.id] = JSONObject(j) }; n++ } catch (e: Exception) { }; lastTs = max(lastTs, d.getLong("ts") ?: 0L) }
            if (n > 0) { persist(); rev++ }
        } catch (e: Exception) { }
    }

    /** read a page if its writing changed since the last reading, and keep the words (here and in the cloud) */
    suspend fun index(ctx: Context, uid: String, pg: JSONObject): Boolean = lock.withLock {
        load(ctx)
        val pid = pg.optString("id"); if (pid.isEmpty()) return@withLock false
        val sg = sig(pg); if (get(pid)?.optString("s") == sg) return@withLock false
        val r = if (inkStrokes(pg).isEmpty()) JSONObject().put("s", sg).put("w", JSONArray()).put("a", JSONArray()) else (readPage(pg) ?: return@withLock false)
        synchronized(idx) { idx[pid] = r }; persist(); rev++
        try { val ts = System.currentTimeMillis(); kotlinx.coroutines.withTimeoutOrNull(3000) { col(uid).document(pid).set(mapOf("j" to r.toString(), "s" to sg, "ts" to ts, "by" to InkRepo.BY)).await() } } catch (e: Exception) { }   // queued on the phone; never wait long for the cloud
        true
    }

    /** read every page of every note once (pages already read and unchanged are skipped), with progress */
    var allMsg by mutableStateOf("")
    private var allJob: kotlinx.coroutines.Job? = null
    fun allRunning() = allJob?.isActive == true
    fun readAll(ctx: Context, uid: String) {
        if (allRunning()) return
        allJob = kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
            try {
                allMsg = "Getting the reader ready…"
                if (!ensure()) { allMsg = "The reader could not download. Check your internet."; return@launch }
                pull(ctx, uid); allMsg = "Finding your notes…"
                val s = kotlinx.coroutines.withTimeoutOrNull(20000) { InkRepo.nodesCol(uid).get().await() } ?: run { allMsg = "Could not load your notes. Check your internet."; return@launch }
                val notes = InkRepo.parseNodes(s.documents).filter { !InkRepo.isBin(it) && it.optString("k") == "n" }
                val ids = notes.flatMap { n -> val a = n.optJSONArray("pg"); if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) } }
                var k = 0; var read = 0
                for (id in ids) { k++; allMsg = "Reading your handwriting… page $k of ${ids.size}"
                    val p = try { InkRepo.loadPage(uid, id, fast = true) } catch (e: Exception) { null } ?: continue
                    if (index(ctx, uid, JSONObject(p.toString()))) read++ }
                allMsg = "Done. All ${ids.size} pages are searchable" + (if (read > 0) " ($read read just now)." else ".")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { allMsg = "Stopped: " + (e.message ?: "").take(80) }
        }
    }

    // ---------- search (the same forgiving matching as the website's hw.js) ----------
    class Hit(val i: Int, val j: Int, val score: Float, val box: FloatArray)
    fun norm(s: String): String = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("[\\u0300-\\u036f]"), "").replace(Regex("[^a-z0-9]"), "")
    private val CONF = listOf("ao", "au", "ou", "ce", "co", "eo", "ea", "nh", "nu", "nr", "mw", "nm", "lt", "li", "ij", "ft", "fs", "st", "gq", "gy", "vu", "vy", "bh", "bl", "hk", "da", "dd", "ac", "ei", "rn", "tl", "ri", "vw", "xk", "zy", "pq", "yg", "cd", "il", "lh", "ae", "oe", "ue", "nv", "un", "rv", "wu", "sz", "5s", "0o", "1l", "2z", "6g", "9g", "8b", "7t")
    private val cmap = HashSet<String>().apply { CONF.forEach { add(it); add(it.reversed()) } }
    private fun sub(a: Char, b: Char) = if (a == b) 0f else if (cmap.contains("$a$b")) .45f else 1f
    private fun wlev(a: String, b: String, cap: Float): Float {
        if (abs(a.length - b.length) > cap + 1) return cap + 1
        var p = FloatArray(b.length + 1) { it.toFloat() }; var pp: FloatArray? = null
        for (i in 1..a.length) {
            val c = FloatArray(b.length + 1); c[0] = i.toFloat(); var mn = i.toFloat()
            for (j in 1..b.length) {
                var v = minOf(p[j] + 1, c[j - 1] + 1, p[j - 1] + sub(a[i - 1], b[j - 1]))
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1] && pp != null) v = min(v, pp[j - 2] + .6f)
                c[j] = v; if (v < mn) mn = v
            }
            if (mn > cap) return cap + 1
            pp = p; p = c
        }
        return p[b.length]
    }
    fun wordScore(qn: String, wRaw: String): Float {
        val w = norm(wRaw); if (qn.isEmpty() || w.isEmpty()) return 0f
        if (w == qn) return 1f
        if (qn.length >= 3 && w.length >= 3 && (w.contains(qn) || qn.contains(w))) return if (min(qn.length, w.length).toFloat() / max(qn.length, w.length) >= .5f) .92f else .78f
        val L = max(qn.length, w.length); if (L <= 2) return 0f
        val cap = if (L <= 3) .5f else if (L <= 5) 1.2f else if (L <= 8) 2.1f else if (L <= 11) 3f else 3.6f
        val d = wlev(qn, w, cap)
        return if (d <= cap) max(.67f, .9f - .12f * d) else 0f
    }
    private const val MIN = .66f
    private fun wb(words: JSONArray, i: Int): FloatArray { val a = words.optJSONArray(i)!!; return floatArrayOf(a.optDouble(1).toFloat(), a.optDouble(2).toFloat(), a.optDouble(3).toFloat(), a.optDouble(4).toFloat()) }
    private fun un(a: FloatArray, b: FloatArray) = floatArrayOf(min(a[0], b[0]), min(a[1], b[1]), max(a[2], b[2]), max(a[3], b[3]))
    fun searchWords(query: String, words: JSONArray?): List<Hit> {
        val toks = query.split(Regex("\\s+")).map { norm(it) }.filter { it.isNotEmpty() }
        if (toks.isEmpty() || words == null || words.length() == 0) return emptyList()
        val n = words.length(); val nw = (0 until n).map { norm(words.optJSONArray(it)?.optString(0) ?: "") }
        fun cand(tk: String, i: Int): Pair<Float, Int> {
            var best = 0f; var end = i
            for (k in 1..3) { if (i + k - 1 >= n) break; val t = nw.subList(i, i + k).joinToString(""); if (k > 1 && abs(t.length - tk.length) > 3) continue
                val s = wordScore(tk, t) - (if (k > 1) .04f * (k - 1) else 0f); if (s > best) { best = s; end = i + k - 1 } }
            return best to end
        }
        val out = ArrayList<Hit>()
        for (i in 0 until n) {
            val f = cand(toks[0], i); if (f.first < MIN) continue
            var tot = f.first; var j = f.second; var ok = true; var bx = un(wb(words, i), wb(words, j))
            for (k in 1 until toks.size) { if (!ok) break
                var best = 0f; var bj = -1; var be = 0
                for (t in j + 1..min(n - 1, j + 2)) { val c = cand(toks[k], t); if (c.first > best) { best = c.first; bj = t; be = c.second } }
                if (best < MIN) ok = false else { tot += best; bx = un(bx, un(wb(words, bj), wb(words, be))); j = be }
            }
            if (ok) out.add(Hit(i, j, tot / toks.size, bx))
        }
        if (toks.size > 1) { val one = toks.joinToString(""); for (i in 0 until n) if (out.none { it.i == i } && nw[i].length >= .75f * one.length && wordScore(one, nw[i]) >= MIN) out.add(Hit(i, i, .8f, wb(words, i))) }
        out.sortBy { it.i }
        val keep = out.filterIndexed { x, h -> out.withIndex().none { (y, o) -> y != x && o.i <= h.i && o.j >= h.j && (o.j - o.i > h.j - h.i || (o.j - o.i == h.j - h.i && y < x)) && o.score >= h.score - .15f && !(h.score >= .99f && o.score < h.score) } }
        return keep.filter { o -> keep.none { h -> h !== o && o.i <= h.i && o.j >= h.j && o.j - o.i > h.j - h.i && h.score >= .99f && o.score < h.score } }
    }
    fun snippet(words: JSONArray, h: Hit): String = (max(0, h.i - 3) until min(words.length(), h.j + 5)).joinToString(" ") { words.optJSONArray(it)?.optString(0) ?: "" }

    /** hits on one page: the best reading first, then the reader's other guesses where the best reading found nothing at that spot */
    fun pageHits(pid: String, q: String): List<Pair<Hit, String>> {
        val r = get(pid) ?: return emptyList(); val w = r.optJSONArray("w") ?: JSONArray(); val a = r.optJSONArray("a") ?: JSONArray()
        val out = ArrayList<Pair<Hit, String>>()
        searchWords(q, w).forEach { out.add(it to snippet(w, it)) }
        searchWords(q, a).forEach { h -> if (out.none { (o, _) -> abs(o.box[0] - h.box[0]) < 40 && abs(o.box[1] - h.box[1]) < 20 }) out.add(Hit(h.i, h.j, h.score - .05f, h.box) to snippet(a, h)) }
        return out
    }
}
