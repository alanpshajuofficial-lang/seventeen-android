package app.seventeen

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** How much was written to the cloud today (the free limit starts again at midnight Pacific time). The more, the longer the app waits, so the limit is never reached. Same numbers as the website. */
object Wq {
    private var day = ""; private var n = -1; private var at = 0L
    private fun sp() = InkOff.ctx()?.getSharedPreferences("inkwq", 0)
    @Synchronized fun add() {
        val t = System.currentTimeMillis()
        if (n < 0) { day = sp()?.getString("d", "") ?: ""; n = sp()?.getInt("n", 0) ?: 0 }
        if (t - at > 60000) { at = t; val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).also { it.timeZone = java.util.TimeZone.getTimeZone("America/Los_Angeles") }.format(java.util.Date(t)); if (d != day) { day = d; n = 0 } }
        n++; if (n % 8 == 0) sp()?.edit()?.putString("d", day)?.putInt("n", n)?.apply()
    }
    @Synchronized fun level(): Int { if (n < 0) n = sp()?.getInt("n", 0) ?: 0; return if (n > 10000) 2 else if (n > 5000) 1 else 0 }
}

/** Page saving that never makes the pen wait: the page's text is put together and stored on its own thread, one page after the other. */
object PageWrite {
    private val one = java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val LONG = Regex("\\.\\d{6,}")
    /** small files that must be written after the pages before them */
    suspend fun <T> side(f: () -> T): T = withContext(NonCancellable + one) { f() }
    /** waits until everything that was being saved is stored */
    suspend fun idle() = withContext(one) { }
    /** the page without the things on it (paper, size, id...) */
    private fun head(pg: JSONObject): String { val h = JSONObject(); for (k in pg.keys()) if (k != "o") h.put(k, pg.get(k)); return h.toString() }
    private fun text(head: String, strs: List<String>): String {
        val sb = StringBuilder(head.length + 16 + strs.sumOf { it.length + 1 }); sb.append(head, 0, head.length - 1); if (head.length > 2) sb.append(','); sb.append("\"o\":[")
        for (i in strs.indices) { if (i > 0) sb.append(','); sb.append(strs[i]) }
        return sb.append("]}").toString()
    }
    private fun small(j0: String): String = if (j0.length > 900000 || (j0.length > 300000 && LONG.containsMatchIn(j0))) InkRepo.fit(JSONObject(j0)) else j0
    /** strs = the text of every thing on the page as it is now (already known, so nothing has to be written out again); null = write the whole page out fresh */
    suspend fun save(uid: String, pg: JSONObject, strs: List<String>?, onAck: () -> Unit, onFail: (String) -> Unit) {
        val ts = maxOf(System.currentTimeMillis(), pg.optLong("ts", 0) + 1); pg.put("ts", ts)
        val pid = pg.optString("id"); val nid = pg.optString("n"); val hd = if (strs != null) head(pg) else null
        withContext(NonCancellable) {
            try {
                val off = withContext(one) {
                    val j = small(if (hd != null && strs != null) text(hd, strs) else pg.toString())
                    if (InkOff.isOff(nid)) { InkOff.savePageText(nid, pid, j); true }
                    else { Wq.add(); InkRepo.setPageText(uid, pid, j, ts, onAck, onFail); InkOff.dropJournal(pid); false }
                }
                if (off) onAck()
            } catch (e: Exception) { onFail(e.message ?: "") }
        }
    }
    /** an online page keeps a copy on this device between two cloud saves, so nothing is lost if the app is closed in between */
    suspend fun journal(pg: JSONObject, strs: List<String>) {
        val ts = maxOf(System.currentTimeMillis(), pg.optLong("ts", 0) + 1); val hd = head(pg); val pid = pg.optString("id")
        withContext(NonCancellable + one) { try { InkOff.saveJournal(pid, JSONObject(hd).put("ts", ts).toString().let { text(it, strs) }) } catch (e: Exception) { } }
    }
}

/** Decides when a page is saved. Offline notes: half a second after you stop. Online notes: a few seconds later with everything written until then; sooner when your other device is looking at the note and the change was not a plain stroke. */
class SaveTimer(private val scope: CoroutineScope) {
    private var job: Job? = null; private var jj: Job? = null; private var due = 0L; private var busy = false; private var again = -1L
    /** true while the change being reported is a plain stroke or shape, which other devices already get on their own */
    var stroke = false
    fun gap(nid: String): Long = if (InkOff.isOff(nid)) 500 else when (Wq.level()) { 2 -> 20000; 1 -> 10000; else -> if (!stroke && InkRepo.Pres.peerOn(nid)) 700 else 5000 }
    fun kick(nid: String, keep: suspend () -> Unit, save: suspend () -> Unit) {
        val g = gap(nid); val off = g == 500L; val d = System.currentTimeMillis() + g
        if (!off) { jj?.cancel(); jj = scope.launch { delay(500); keep() } }
        if (busy) { again = if (again < 0) g else minOf(again, g); return }
        if (!off && job?.isActive == true && due <= d) return
        job?.cancel(); due = d
        job = scope.launch { delay(g); busy = true; try { save() } finally { busy = false }; if (again >= 0) { again = -1; kick(nid, keep, save) } }
    }
    fun cancel() { if (!busy) job?.cancel(); jj?.cancel() }
}

/** Strokes on their way to and from your own other devices while they are being drawn. */
class OpStream {
    private var sid = ""; private var from = 0; private var t = 0L; private var spec: JSONObject? = null
    private val xs = ArrayList<Float>(); private val pr = ArrayList<Float>()
    /** a short stroke is sent once, when it is done; a long one in pieces, a few a second */
    fun feed(uid: String, nid: String, pid: String, id: String, x: List<Float>, p: List<Float>, first: Boolean, sp: JSONObject?) {
        val now = System.currentTimeMillis()
        if (first || id != sid) { if (!first) return; sid = id; from = 0; t = now; spec = sp; xs.clear(); pr.clear() }
        xs.addAll(x); pr.addAll(p)
        val lv = Wq.level(); if (lv > 1 || now - t < (if (lv == 1) 450 else 200) || !InkRepo.Pres.peerOn(nid)) return
        val op = JSONObject().put("f", from).put("p", JSONArray(xs.map { it.d() })); if (pr.isNotEmpty()) op.put("r", JSONArray(pr.map { it.d() })); if (from == 0 && spec != null) op.put("s", spec)
        from += xs.size; xs.clear(); pr.clear(); t = now
        InkRepo.sendOp(uid, nid, pid, id, op.toString())
    }
    private class Seen(val pid: String, val ts: Long, val at: Long)
    private val seen = HashMap<String, Seen>()
    fun got(pid: String, sid: String?, j: String, ts: Long) { val id = sid ?: try { JSONObject(j).optString("id") } catch (e: Exception) { "" }; if (id.isNotEmpty()) seen[id] = Seen(pid, ts, System.currentTimeMillis()) }
    /** a page from the other device that was saved before a stroke it just sent: that stroke stays */
    fun keep(pid: String, pageTs: Long, have: Set<String>, now: List<JSONObject>): List<JSONObject> {
        val t = System.currentTimeMillis(); seen.entries.removeAll { t - it.value.at > 20000 }; if (seen.isEmpty()) return emptyList()
        return now.filter { val id = it.optString("id"); val s = seen[id]; s != null && s.pid == pid && s.ts > pageTs && !have.contains(id) }
    }
}

/** Small things that change while you draw or zoom. Each is read only by the little text that shows it, so the toolbar and everything around the page is not rebuilt every time. */
class EdLite { val zoom = mutableIntStateOf(100); val saved = mutableStateOf(true); val undoable = mutableStateOf(false) }
@Composable fun ZoomText(l: EdLite, m: Modifier) = Text("${l.zoom.intValue}%", style = ix(13f, FontWeight.SemiBold, Plex), modifier = m, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
@Composable fun SavingText(l: EdLite, m: Modifier) = Text(if (l.saved.value) "" else "Saving…", style = ix(11f, family = Plex, color = Color(0xFFC9CBD6)), modifier = m)
