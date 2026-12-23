package app.seventeen

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** One running session. The shared drawing itself is kept by [core] (InkLiveCore.kt, the same engine as the website's). */
class LiveSess(val code: String, exp: Long, val notes: Set<String>, val nids: List<String>, val host: Boolean, img: Boolean, aud: Boolean, rep: Boolean, ro: Boolean, md: String, keep: Boolean, nz: Boolean) {
    var exp by mutableStateOf(exp); var img by mutableStateOf(img); var aud by mutableStateOf(aud); var rep by mutableStateOf(rep); var ro by mutableStateOf(ro); var md by mutableStateOf(md); var keep by mutableStateOf(keep); var nz by mutableStateOf(nz)
    val regs = ArrayList<ListenerRegistration>(); var ops: ListenerRegistration? = null
    lateinit var core: LiveCore
    /** the one copy of every page of the session, shared with the open editor */
    val pages = java.util.concurrent.ConcurrentHashMap<String, JSONObject>(); val lists = HashMap<String, List<String>>()
    var on = false; var reading = false; var retry = 0; var peer = -900000L
    val dirty = LinkedHashSet<String>(); val cloud = LinkedHashSet<String>(); val stash = HashMap<String, JSONObject>()
    val eph = ArrayList<Pair<String, Long>>(); val sent = HashSet<String>(); val pieces = HashMap<String, Array<String?>>(); val pinf = HashMap<String, JSONObject>()
    var lzId = ""; var lzBuf = ArrayList<Double>(); var lzT = 0L; var lzSent = false; var lzStart = 0L
    // the line that is being drawn here right now
    var sid = ""; var sFrom = 0; var sT = 0L; var sSpec: JSONObject? = null; val sx = ArrayList<Double>(); val sp = ArrayList<Double>(); var sPid = ""; var sJob: Job? = null
}

/** what the open editor gives the session: its page view, the copy of a page it already has open, and a way to show another page list */
class LiveHook(val nid: String, val view: () -> InkView?, val page: (String) -> JSONObject?, val pages: (List<String>) -> Unit, val refresh: () -> Unit)

object InkLive {
    private val db get() = FirebaseFirestore.getInstance()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var cur by mutableStateOf<LiveSess?>(null)
    var left by mutableLongStateOf(0L)
    var hook: LiveHook? = null
    private var uid = ""
    /** test builds only: writes to the log what arrives and where it goes */
    var trace = false
        set(v) { field = v; if (v) android.view.Choreographer.getInstance().postFrameCallback(object : android.view.Choreographer.FrameCallback { var l = 0L; override fun doFrame(t: Long) { val n = android.os.SystemClock.uptimeMillis(); if (l > 0 && n - l > 250) log { "STALL ${n - l} ms" }; l = n; android.view.Choreographer.getInstance().postFrameCallback(this) } }) }
    private inline fun <T> timed(w: String, f: () -> T): T { if (!trace) return f(); val t = System.nanoTime(); val r = f(); log { "TIME $w ${(System.nanoTime() - t) / 1000000} ms" }; return r }
    private fun log(f: () -> String) { if (trace) android.util.Log.i("S17LIVE", f()) }
    private var tick: Job? = null
    /** called after a session ends or its settings change, so the screens refresh */
    var onChanged: (() -> Unit)? = null

    val TIMES = listOf(1800000L to "30 minutes", 3600000L to "1 hour", 7200000L to "2 hours", 10800000L to "3 hours", 21600000L to "6 hours", 43200000L to "12 hours", 86400000L to "24 hours (maximum)")
    fun fmtLeft(ms: Long): String { val t = maxOf(0L, Math.round(ms / 1000.0)); return "${t / 3600}:${"%02d".format((t / 60) % 60)}:${"%02d".format(t % 60)}" }
    fun showCode(c: String) = if (c.length == 6) c.substring(0, 3) + "-" + c.substring(3) else c
    private fun genCode(): String { val a = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; return (1..6).map { a[(Math.random() * a.length).toInt()] }.joinToString("") }
    fun active(noteId: String): LiveSess? = cur?.takeIf { it.notes.contains(noteId) }
    /** the shared copy of a page of the running session (null when the page is not in one) */
    fun page(pid: String): JSONObject? = cur?.pages?.get(pid)

    // ---------- what this device last agreed on with the room, kept next to the app's other files
    private fun baseFile(code: String): java.io.File? = InkOff.ctx()?.let { java.io.File(java.io.File(it.filesDir, "inklive").also { d -> d.mkdirs() }, code.filter { c -> c.isLetterOrDigit() } + ".json") }
    private suspend fun readBase(code: String): JSONObject? = PageWrite.side { try { baseFile(code)?.takeIf { it.exists() }?.let { JSONObject(it.readText()) } } catch (e: Exception) { null } }
    private suspend fun writeBase(code: String, j: String) = PageWrite.side { try { val f = baseFile(code); if (f != null) { val t = java.io.File(f.path + ".new"); t.writeText(j); t.renameTo(f) } } catch (e: Exception) { }; Unit }
    private fun dropBase(code: String) { try { baseFile(code)?.delete() } catch (e: Exception) { } }

    // ---------- the pages of the room; a big page comes in several parts
    private class RoomPg(val key: String, val i: Long, val ni: Int, val q: JSONObject)
    private val reader = java.util.concurrent.Executors.newSingleThreadExecutor()
    private suspend fun readPages(code: String): List<RoomPg> {
        val sn = db.collection("live/$code/pg").get(com.google.firebase.firestore.Source.SERVER).await()
        return withContext(Dispatchers.Default) {
            val m = LinkedHashMap<String, RoomPg>(); val parts = ArrayList<DocumentSnapshot>()
            for (d in sn.documents) { if (d.getString("of") != null) { parts.add(d); continue }; try { m[d.id] = RoomPg(d.id, d.getLong("i") ?: 0L, (d.getLong("ni") ?: 0L).toInt(), JSONObject(d.getString("j") ?: continue)) } catch (e: Exception) { } }
            for (d in parts.sortedBy { it.getLong("n") ?: 0L }) { val e = m[d.getString("of")] ?: continue; try { val o = JSONObject(d.getString("j") ?: continue).optJSONArray("o") ?: continue; val a = e.q.optJSONArray("o") ?: JSONArray().also { e.q.put("o", it) }; for (i in 0 until o.length()) a.put(o.get(i)) } catch (x: Exception) { } }
            m.values.sortedBy { it.i }
        }
    }
    private suspend fun own(u: String, pid: String): JSONObject? = page(pid) ?: hook?.page?.invoke(pid) ?: try { InkRepo.loadPage(u, pid) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

    // ---------- start (host)
    /** returns an error text, or "" when it worked */
    suspend fun start(u: String, ids: List<String>, nodes: List<JSONObject>, ms: Long, md: String, img: Boolean, aud: Boolean, rep: Boolean, keep: Boolean, nz: Boolean): String {
        uid = u
        val code = genCode(); val exp = System.currentTimeMillis() + minOf(ms, 86400000L)
        val sel = ids.mapNotNull { id -> nodes.firstOrNull { it.optString("id") == id } }
        if (sel.isEmpty()) return "There is nothing to share here."
        // like the website: live drawing needs the notes to be Online (an Offline note keeps its writing on this device only, so friends and your other devices would never see it)
        for (n in sel) if (InkOff.isOff(n.optString("id"))) {
            val m = InkRepo.offSync(u, n, true) ?: return "Could not switch \"" + n.optString("name", "this note") + "\" to Online for live drawing. Check your internet, then try again."
            for (k in m.keys().asSequence().toList()) n.put(k, m.get(k))
            val pg = n.optJSONArray("pg"); if (pg != null) PageLoad.synced?.invoke(n.optString("id"), (0 until pg.length()).map { pg.optString(it) })
        }
        val nids = sel.map { it.optString("id") }
        val s = LiveSess(code, exp, nids.toSet(), nids, true, img, aud, rep && aud, false, if (md == "edit") "edit" else "view", keep, nz)
        var lost = 0; var made = false
        try {
            // every page is gathered first, also one that was written on another device and never opened here
            val work = sel.flatMapIndexed { ni, n -> val pg = n.optJSONArray("pg"); if (pg == null) emptyList() else (0 until pg.length()).map { ni to pg.optString(it) } }
            for (part in work.chunked(8)) coroutineScope { part.map { (_, pid) -> async { own(u, pid)?.let { s.pages[pid] = it } } }.awaitAll() }
            val list = sel.map { n -> HashMap<String, Any>().apply { put("name", n.optString("name")); put("inf", if (n.optBoolean("inf")) 1 else 0); put("cv", if (n.optInt("cv") != 0) 1 else 0); put("sc", n.optString("sc")); put("fl", if (n.optInt("fl") != 0) 1 else 0); if (n.optInt("doc") == 1) put("doc", 1); if (n.optInt("dk") == 1) put("dk", 1) } }
            db.document("live/$code").set(hashMapOf("exp" to exp, "host" to u, "mode" to s.md, "img" to if (img) 1 else 0, "aud" to if (aud) 1 else 0, "keep" to if (keep) 1 else 0, "notes" to list, "name" to sel[0].optString("name", "Notes").ifEmpty { "Notes" }, "v" to 2)).await(); made = true
            // what was agreed on is taken at the same moment as the text that is sent, so a line drawn meanwhile is noticed as new
            val shots = ArrayList<Triple<Int, Int, LiveCore.Companion.Shot>>(); val out = ArrayList<Triple<String, HashMap<String, Any>, Unit>>(); val now = System.currentTimeMillis()
            work.forEachIndexed { i, (ni, pid) ->
                val q = s.pages[pid]; if (q == null) { lost++; return@forEachIndexed }; q.remove("lv")
                shots.add(Triple(i, ni, LiveCore.shot(q) { o -> hook?.view?.invoke()?.jsOf(o) ?: o.toString() }))
            }
            val base = withContext(Dispatchers.Default) {
                for ((i, ni, p) in shots) LiveCore.parts(p.things.map { it.text }, s.img, s.aud, s.rep).forEachIndexed { k, t -> out.add(Triple(if (k == 0) p.id else "${p.id}~$k", if (k == 0) hashMapOf("j" to p.paper.dropLast(1) + ",\"o\":[" + t + "]}", "i" to i, "ni" to ni, "ts" to now) else hashMapOf("of" to p.id, "n" to k, "j" to "{\"o\":[$t]}", "i" to 99999, "ni" to 999, "ts" to now), Unit)) }
                LiveCore.startBase(shots.map { it.third }, s.img, s.aud).toString()
            }
            for (part in out.chunked(6)) coroutineScope { part.map { (id, m, _) -> async { Wq.add(); db.document("live/$code/pg/$id").set(m).await() } }.awaitAll() }
            writeBase(code, base)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            if (made) scope.launch { clean(code) }
            return if ((e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED) "Could not start: today's free sharing limit is used up. It starts again tomorrow." else "Could not start. Check your internet and that you are signed in. If it keeps failing, the Firebase rules may need updating."
        }
        sel.forEachIndexed { ni, n ->
            n.put("live", code); n.put("lexp", exp); n.put("lh", 1); n.put("lni", ni); n.put("limg", img); n.put("laud", aud); n.put("lrep", s.rep); n.put("lmd", s.md); n.put("lkeep", keep); n.put("lnz", if (nz) 1 else 0)
            try { InkRepo.putNode(u, n) } catch (e: Exception) { }
        }
        attach(s, sel)
        if (lost > 0) Toasts.show("$lost ${if (lost > 1) "pages" else "page"} could not be read and ${if (lost > 1) "are" else "is"} not shared. Open the note once with internet, then share again.")
        return ""
    }

    // ---------- join (friend)
    /** returns the first note that was made, or an error text */
    suspend fun join(u: String, codeIn: String, parent: String): Pair<JSONObject?, String> {
        uid = u
        val code = codeIn.uppercase().filter { it.isLetterOrDigit() }
        if (code.length != 6) return null to "Codes have 6 letters and numbers."
        // already in it: open what is here instead of making a second copy
        try { InkRepo.listNodes(u).firstOrNull { it.optString("live") == code && it.optString("k") == "n" && it.optLong("lexp") > System.currentTimeMillis() && !InkRepo.isBin(it) } } catch (e: Exception) { null }?.let { return it to "" }
        val m = try { db.document("live/$code").get().await() } catch (e: Exception) { return null to "Could not reach the session. Check your access." }
        if (!m.exists()) return null to "That code was not found."
        val exp = m.getLong("exp") ?: 0L
        if (System.currentTimeMillis() > exp) return null to "That session has ended."
        val docs = try { readPages(code) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { return null to "Could not load the notes." }
        val img = (m.getLong("img") ?: 0L) != 0L; val aud = (m.getLong("aud") ?: 0L) != 0L; val keep = (m.getLong("keep") ?: 0L) != 0L
        val md = if (m.getString("mode") == "edit") "edit" else "view"
        @Suppress("UNCHECKED_CAST") val ms = ((m.get("notes") as? List<Map<String, Any?>>) ?: emptyList()).take(80)
        val now = System.currentTimeMillis()
        var folderId = parent
        if (ms.size > 1) { folderId = InkRepo.newId(); val f = JSONObject().put("id", folderId).put("p", parent).put("k", "f").put("name", "Live · " + (m.getString("name") ?: "Notes").take(50)).put("c", now).put("ts", 0); InkRepo.putNode(u, f) }
        val made = ms.mapIndexed { ni, nm ->
            JSONObject().put("id", InkRepo.newId()).put("p", folderId).put("k", "n").put("name", (if (ms.size > 1) "" else "Live · ") + (nm["name"]?.toString() ?: "Note").take(60)).put("c", now).put("ts", 0)
                .put("inf", (nm["inf"] as? Number)?.toInt() == 1).put("cv", (nm["cv"] as? Number)?.toInt() ?: 0).put("sc", if ((nm["inf"] as? Number)?.toInt() == 1) "" else (nm["sc"]?.toString() ?: "")).put("fl", (nm["fl"] as? Number)?.toInt() ?: 0)
                .put("pg", JSONArray()).put("th", "").put("live", code).put("lexp", exp).put("lh", 0).put("lni", ni).put("ro", if (md == "edit") 0 else 1).put("limg", img).put("laud", aud).put("lmd", md).put("lkeep", keep).put("lnz", 1)
                .also { if ((nm["doc"] as? Number)?.toInt() == 1) it.put("doc", 1); if ((nm["dk"] as? Number)?.toInt() == 1) it.put("dk", 1) }
        }
        val s = LiveSess(code, exp, made.map { it.optString("id") }.toSet(), made.map { it.optString("id") }, false, img, aud, false, md != "edit", md, keep, true)
        for (d in docs) {
            try {
                val n = made.getOrNull(d.ni) ?: continue
                val q = withContext(Dispatchers.Default) { LiveFmt.sanePage(d.q, img, aud) }
                val pid = InkRepo.newId(); q.put("id", pid); q.put("n", n.getString("id")); q.put("lv", d.key); q.put("ts", System.currentTimeMillis())
                val j = withContext(Dispatchers.Default) { InkRepo.fit(q) }; Wq.add(); InkRepo.setPageText(u, pid, j, q.optLong("ts"), {}, {}); s.pages[pid] = q; n.getJSONArray("pg").put(pid)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        }
        val ok = made.filter { (it.optJSONArray("pg")?.length() ?: 0) > 0 }
        if (ok.isEmpty()) return null to "The notes could not be read."
        for (n in ok) InkRepo.putNode(u, n)
        attach(s, ok)
        return ok[0] to ""
    }

    private var opening = ""; private val early = HashMap<String, JSONObject>()
    /** start listening for a note that belongs to a session (after joining, or when opening a note of a running session) */
    fun openNote(u: String, n: JSONObject) {
        val code = n.optString("live"); val exp = n.optLong("lexp")
        if (code.isEmpty() || exp <= System.currentTimeMillis()) return
        if (cur?.code == code || opening == code) return
        uid = u; opening = code
        scope.launch {
            try {
                val nid = n.optString("id")
                val all = (try { InkRepo.listNodes(u).filter { it.optString("live") == code && !InkRepo.isBin(it) } } catch (e: Exception) { listOf(n) }).let { l -> if (l.none { it.optString("id") == nid }) l + n else l }
                    .mapIndexed { i, x -> (if (x.has("lni")) x.optInt("lni") else i) to x }.sortedBy { it.first }
                val nids = MutableList((all.maxOfOrNull { it.first } ?: 0) + 1) { "" }; all.forEach { (i, x) -> if (i >= 0) nids[i] = x.optString("id") }
                val s = LiveSess(code, exp, all.map { it.second.optString("id") }.toSet(), nids, n.optInt("lh") == 1, n.optBoolean("limg"), n.optBoolean("laud"), n.optBoolean("lrep"), n.optInt("ro") == 1, n.optString("lmd", "view"), n.optBoolean("lkeep"), n.optInt("lnz", 1) != 0)
                for (part in all.flatMap { (_, x) -> val pg = x.optJSONArray("pg"); if (pg == null) emptyList() else (0 until pg.length()).map { pg.optString(it) } }.chunked(8)) coroutineScope { part.map { pid -> async { own(u, pid)?.let { s.pages[pid] = it } } }.awaitAll() }
                if (opening == code) attach(s, all.map { it.second })
            } finally { if (opening == code) opening = "" }
        }
    }

    private suspend fun attach(s: LiveSess, nodes: List<JSONObject>) {
        val b = readBase(s.code)
        detach(); s.core = LiveCore(s.host, s.nids, Out(s)); s.core.img = s.img; s.core.aud = s.aud; s.core.rep = s.rep; s.core.ro = s.ro
        val kn = HashMap<String, String>(); b?.optJSONArray("#k")?.let { a -> for (i in 0 until a.length()) a.optJSONArray(i)?.let { kn[it.optString(0)] = it.optString(1) } }
        for (n in nodes) { val nid = n.optString("id"); val pg = n.optJSONArray("pg"); val l = PageLoad.clean(if (pg == null) emptyList() else (0 until pg.length()).map { pg.optString(it) }); s.lists[nid] = l
            for (pid in l) { hook?.page?.invoke(pid)?.let { s.pages[pid] = it }; val q = s.pages[pid]; val key = if (s.host) pid else q?.optString("lv")?.ifEmpty { pid } ?: kn[pid] ?: continue; s.core.link(key, pid) } }
        s.stash.putAll(early); early.clear(); s.core.baseIn(b); cur = s; s.on = true; left = s.exp - System.currentTimeMillis()
        hook?.refresh?.invoke()
        listen(s)
        // friends learn that a photo or a recording is in the room now
        if (!s.host) s.regs.add(db.collection("live/${s.code}/media").addSnapshotListener { sn, _ -> if (sn == null || cur !== s) return@addSnapshotListener; sn.documentChanges.forEach { if (it.type != DocumentChange.Type.REMOVED) InkImages.again(it.document.id) }; if (s.keep) adopt(s) })
        // friends follow the host's settings while the session runs. When the host stops, the session document ends or disappears
        if (!s.host) s.regs.add(db.document("live/${s.code}").addSnapshotListener { snap, _ ->
            if (cur !== s || snap == null) return@addSnapshotListener
            if (!snap.exists()) { if (snap.metadata.isFromCache) return@addSnapshotListener; stop(true); return@addSnapshotListener }
            val ro0 = s.ro; val md = if (snap.getString("mode") == "edit") "edit" else "view"
            val was = listOf(s.md, s.img, s.aud, s.keep, s.exp)
            s.md = md; s.ro = md != "edit"; s.img = (snap.getLong("img") ?: 0L) != 0L; s.aud = (snap.getLong("aud") ?: 0L) != 0L; s.keep = (snap.getLong("keep") ?: 0L) != 0L
            s.core.ro = s.ro; s.core.img = s.img; s.core.aud = s.aud
            snap.getLong("exp")?.let { if (it > 0) s.exp = it }
            if (s.exp < System.currentTimeMillis() && s.exp < 1000000L) { stop(true); return@addSnapshotListener }
            if (ro0 && !s.ro) { s.core.say(JSONObject().put("k", "h")); s.core.touchNote(); s.pages.keys.forEach { s.core.touch(it, null) } }
            if (was != listOf<Any>(s.md, s.img, s.aud, s.keep, s.exp)) { scope.launch { syncNodeFields(s) }; onChanged?.invoke() }
        })
        tick?.cancel()
        tick = scope.launch { var k = 0; while (cur === s) { left = s.exp - System.currentTimeMillis(); if (left <= 0) { stop(true); break }; if (++k % 10 == 0) tidy(s); if (k % 300 == 0 && !s.host) s.core.say(JSONObject().put("k", "h")); delay(1000) } }
    }

    private fun listen(s: LiveSess) {
        s.ops?.remove(); var first = true
        // messages are read and checked on their own thread, one after the other; only the result comes to the screen's thread
        class M(val id: String, val ord: String, val msg: LiveMsg?, val me: Boolean, val ts: Long)
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        s.ops = db.collection("live/${s.code}/ops").addSnapshotListener(reader, MetadataChanges.INCLUDE) { snap, er ->
            if (snap == null || er != null) { // the connection to the room broke: try again, a little later each time
                main.post { if (cur === s) { s.retry++; s.core.lost(); scope.launch { delay(minOf(30000L, 2000L shl minOf(s.retry, 5))); if (cur === s) listen(s) } } }; return@addSnapshotListener
            }
            val got = ArrayList<M>()
            for (c in snap.getDocumentChanges(MetadataChanges.INCLUDE)) {
                val d = c.document; if (c.type == DocumentChange.Type.REMOVED || d.metadata.hasPendingWrites()) continue
                val st = d.getTimestamp("st"); val o = LiveCore.ord(st?.seconds, st?.nanoseconds ?: 0, d.getLong("ts") ?: 0L, d.id)
                got.add(M(d.id, o, try { d.getString("j")?.let { LiveCore.read(it) } } catch (e: Exception) { null }, d.getString("by") == InkRepo.BY, d.getLong("ts") ?: 0L))
            }
            val cache = snap.metadata.isFromCache
            main.post { if (cur !== s) return@post
            s.retry = 0; val isF = first; first = false; val l = ArrayList<M>(); val now = android.os.SystemClock.elapsedRealtime()
            for (m in got) { if (s.core.isMine(m.id)) { s.core.ack(m.id, m.ord); continue }; if (s.core.fresh(m.id) && m.msg != null) l.add(m) }
            l.sortBy { it.ord }; val ch = ArrayList<Pair<String, String>>()
            for (m in l) { if (!isF && !m.me) s.peer = now; try { m.msg?.let { s.core.arrive(m.id, it, m.ord, isF, m.me, ch) } } catch (e: Exception) { log { "arrive: " + android.util.Log.getStackTraceString(e).take(600) } } }; log { "got ${l.size} first=$isF ready=${s.core.ready} cache=$cache " + l.take(6).joinToString { (it.msg?.k ?: "?") + " " + (System.currentTimeMillis() - it.ts) + "ms old" } + " view=" + (hook?.view?.invoke()?.let { v -> "page " + v.page?.optString("id") + " same=" + (v.page === s.pages[v.page?.optString("id") ?: ""]) } ?: "none") }
            if (s.core.ready) { if (ch.isNotEmpty()) { timed("show ${ch.size}") { s.core.show(ch) }; s.core.out.saveBase() } } else if (!cache) ready(s) }
        }
    }
    private fun ready(s: LiveSess) {
        if (s.reading) return; s.reading = true
        scope.launch {
            try {
                while (cur === s && !s.core.ready) {
                    val p = try { readPages(s.code) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { delay(3000); null } ?: continue
                    if (cur !== s) return@launch
                    val pg = withContext(Dispatchers.Default) { p.map { LiveCore.page(it.key, it.ni, it.q) } }; if (cur !== s) return@launch
                    val tx = timed("local texts") { s.core.texts() }; val aud = s.aud; val known = withContext(Dispatchers.Default) { LiveCore.compare(tx, pg, aud) }; if (cur !== s) return@launch
                    timed("ready") { s.core.ready(pg, known) }; val st = HashMap(s.stash); s.stash.clear(); st.forEach { (k, v) -> s.core.mix(k, v) }
                    if (s.host) files(s)
                }
            } finally { s.reading = false }
        }
    }

    /** half-drawn lines and lasers are only useful for a moment: the host clears them away, so the room stays small and friends who join late load fast */
    private fun tidy(s: LiveSess) {
        if (!s.host || s.eph.isEmpty()) return; val now = android.os.SystemClock.elapsedRealtime(); val old = s.eph.filter { now - it.second > 20000 }.take(400)
        val few = if (s.eph.size > 300) 1 else 10; if (few > old.size && !(old.isNotEmpty() && now - old[0].second > 60000)) return
        s.eph.removeAll(old.toSet()); val b = db.batch(); old.forEach { b.delete(db.document("live/${s.code}/ops/${it.first}")) }; b.commit()
    }

    /** what the engine asks of the app */
    private class Out(val s: LiveSess) : LiveOut {
        private var job: Job? = null; private var at = 0L; private var bj: Job? = null
        private fun viewOf(lid: String): InkView? = hook?.view?.invoke()?.takeIf { it.page != null && it.page === s.pages[lid] }
        override fun send(op: JSONObject): String {
            val r = db.collection("live/${s.code}/ops").document(); Wq.add()
            r.set(hashMapOf("j" to op.toString(), "ts" to System.currentTimeMillis(), "by" to InkRepo.BY, "st" to FieldValue.serverTimestamp())).addOnFailureListener { if (cur === s) s.core.fail(r.id, (it as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED) }
            return r.id
        }
        override fun delPage(key: String) { db.document("live/${s.code}/pg/$key").delete() }
        override fun later(ms: Long) {
            val t = android.os.SystemClock.elapsedRealtime() + ms; if (job?.isActive == true && at <= t) return; job?.cancel(); at = t
            job = scope.launch { delay(ms); at = 0; job = null; if (cur === s) s.core.flush() }
        }
        override fun page(lid: String): JSONObject? = s.pages[lid]
        override fun list(nid: String): List<String> = s.lists[nid] ?: emptyList()
        override fun setList(nid: String, l: List<String>) {
            s.lists[nid] = l; hook?.takeIf { it.nid == nid }?.pages?.invoke(l)
            scope.launch { try { val n = InkRepo.listNodes(uid).firstOrNull { it.optString("id") == nid } ?: return@launch; n.put("pg", JSONArray(s.lists[nid] ?: l)); InkRepo.putNode(uid, n) } catch (e: Exception) { } }
        }
        override fun newPage(lid: String, nid: String, page: JSONObject) { s.pages[lid] = page }
        override fun dropPage(lid: String, nid: String) { s.pages.remove(lid); s.dirty.remove(lid); s.cloud.remove(lid); scope.launch { try { InkRepo.deletePageDoc(uid, lid) } catch (e: Exception) { } } }
        override fun text(o: JSONObject): String = if (o.optString("t") == "img") LiveCore.text(o) else hook?.view?.invoke()?.jsOf(o) ?: o.toString()
        override fun show(lid: String, gone: Set<String>, put: List<JSONObject>, one: Boolean) {
            val v = viewOf(lid); if (v != null) { v.liveShow(gone, put, one); return }
            val q = s.pages[lid] ?: return; gone.forEach { LiveUndo.note(lid, it, null) }; val vv = hook?.view?.invoke()
            LiveCore.put(q, gone, put).forEach { vv?.touch(it) ?: InkDraw.forget(it); LiveUndo.note(lid, it.optString("id"), it.toString()) }; vv?.otherPage()
        }
        override fun changed(lid: String) { hook?.view?.invoke()?.redraw(); hook?.refresh?.invoke() }
        override fun save(lid: String) { s.dirty.add(lid); s.cloud.add(lid); saveBase(); cloudSoon(s) }
        override fun saveBase() { if (bj?.isActive != true) bj = scope.launch { delay(2000); keep(s) } }
        override fun part(lid: String, op: JSONObject) { val v = viewOf(lid); log { "part $lid view=${v != null}" }; v?.livePart(op) }
        override fun partEnd(id: String) { hook?.view?.invoke()?.livePartEnd(id) }
        override fun laser(op: JSONObject) { hook?.view?.invoke()?.remoteLaser(op) }
        override fun media(o: JSONObject) = InkLive.media(s, o)
        override fun piece(op: JSONObject) = InkLive.piece(s, op)
        override fun gone(name: String, old: Boolean) { if (s.host) s.eph.add(name to (if (old) 0L else android.os.SystemClock.elapsedRealtime())) }
        override fun trouble(limit: Boolean) { Toasts.show(if (limit) "Today's free sharing limit is used up. It starts again tomorrow." else "Live sync problem. Trying again.") }
    }

    /** The pages and what was agreed on with the room are kept together, the pages first: otherwise a friend's line that was agreed on but not kept yet would look like one that was erased here. */
    private suspend fun keep(s: LiveSess) {
        if (!s.core.ready) return
        val v = hook?.view?.invoke(); val l = timed("texts") { s.dirty.toList().mapNotNull { id -> s.pages[id]?.let { q -> q to texts(q, v) } } }; s.dirty.clear(); val b = timed("base") { s.core.baseOut() }
        for ((q, t) in l) if (InkOff.isOff(q.optString("n"))) PageWrite.save(uid, q, t, {}, {}) else PageWrite.journal(q, t)
        val j = withContext(Dispatchers.Default) { b.toString() }; writeBase(s.code, j)
    }
    private fun texts(q: JSONObject, v: InkView?): List<String> { val a = q.optJSONArray("o") ?: return emptyList(); return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> v?.jsOf(o) ?: o.toString() } } }
    private var cj: Job? = null
    private fun cloudSoon(s: LiveSess) { if (cj?.isActive == true) return; cj = scope.launch { delay(if (Wq.level() == 0) 6000L else 20000L); cloudNow(s) } }
    /** friends' changes are also kept in this account's copy of the note */
    private suspend fun cloudNow(s: LiveSess) {
        val v = hook?.view?.invoke(); val l = s.cloud.toList().mapNotNull { s.pages[it] }; s.cloud.clear()
        for (q in l) PageWrite.save(uid, q, texts(q, v), {}, {})
    }

    private suspend fun syncNodeFields(s: LiveSess) {
        try { for (n in InkRepo.listNodes(uid).filter { it.optString("live") == s.code }) {
            n.put("lmd", s.md); n.put("ro", if (s.ro) 1 else 0); n.put("limg", s.img); n.put("laud", s.aud); n.put("lkeep", s.keep); n.put("lexp", s.exp); InkRepo.putNode(uid, n) } } catch (e: Exception) { }
    }

    fun detach() {
        val s = cur ?: return
        if (s.core.ready) { s.core.flush(); scope.launch { keep(s); cloudNow(s) } }
        s.regs.forEach { try { it.remove() } catch (e: Exception) { } }; s.regs.clear(); s.ops?.remove(); s.ops = null; s.sJob?.cancel(); tick?.cancel(); cur = null; LiveUndo.clear(); hook?.view?.invoke()?.livePartEnd(null)
    }

    // ---------- my changes leave
    private fun canSend(noteId: String): LiveSess? = active(noteId)?.takeIf { !it.ro }
    /** things on this page were added, changed or taken away here (ids = null: look at the whole page) */
    fun touch(noteId: String, pid: String, ids: Collection<String>?) {
        val s = active(noteId) ?: return; if (ids != null && s.sid.isNotEmpty() && ids.contains(s.sid)) { s.sid = ""; s.sJob?.cancel() }
        s.dirty.add(pid); s.core.touch(pid, ids); s.core.out.saveBase()
    }
    /** the order of things on a page was changed by hand, or undo put something back in the middle (was = the order before) */
    fun order(noteId: String, pid: String, was: List<String>?) { canSend(noteId)?.core?.order(pid, was) }
    /** the page list of the open note is this now */
    fun pagesNow(noteId: String, ids: List<String>) {
        val s = active(noteId) ?: return; if (s.lists[noteId] == ids) return
        scope.launch {
            for (id in ids) if (s.pages[id] == null) { val q = own(uid, id); if (q != null && s.pages[id] == null) s.pages[id] = q }
            if (cur !== s) return@launch; val was = s.lists[noteId] ?: emptyList(); s.lists[noteId] = ids; was.forEach { if (it !in ids) s.pages.remove(it) }; s.core.touchNote()
        }
    }
    /** a page was written by a part of the app other than the open page view (paper settings, headings, text that runs on, a recording) */
    fun wrote(p: JSONObject) {
        val s = cur ?: return; val id = p.optString("id"); if (s.pages[id] !== p) return
        scope.launch { if (cur !== s) return@launch; hook?.view?.invoke()?.let { v -> val a = p.optJSONArray("o"); if (a != null) for (i in 0 until a.length()) a.optJSONObject(i)?.let { v.touch(it) } }; s.core.touch(id, null); s.core.touchNote(); s.dirty.add(id); s.core.out.saveBase() }
    }
    /** This account's own sync brings a page. True when the page is in a live session (or one is just being opened): then nothing may be replaced here, the room keeps every device in step */
    fun mix(note: JSONObject, pid: String, remote: JSONObject): Boolean {
        val s = active(note.optString("id"))
        if (s == null) { val o = opening.isNotEmpty() && opening == note.optString("live"); if (o) early[pid] = remote; return o }
        if (s.core.ready) s.core.mix(pid, remote) else s.stash[pid] = remote; return true
    }
    /** words show at the friends while they are being typed, about once a second */
    fun typing(noteId: String, pid: String, o: JSONObject) { val s = canSend(noteId) ?: return; if (s.core.ready && Wq.level() < 2 && heard(s)) s.core.draft(pid, o) }

    /** while nobody else is in the room nothing is streamed */
    private fun heard(s: LiveSess) = !s.host || s.md != "edit" || android.os.SystemClock.elapsedRealtime() - s.peer < 900000L
    /** half a letter while the pen is still down: a short line goes out once, when it is done; a long one in pieces, about three a second */
    fun partial(noteId: String, pid: String, sid: String, xs: List<Double>, prs: List<Double>, first: Boolean, spec: JSONObject?) {
        val s = canSend(noteId)?.takeIf { it.nz && it.core.ready } ?: return; if (Wq.level() > 1 || !heard(s)) return; val now = android.os.SystemClock.elapsedRealtime(); val gap = if (Wq.level() == 1) 600L else 300L
        if (first) { gone(s); s.sid = sid; s.sFrom = 0; s.sT = now; s.sSpec = spec; s.sx.clear(); s.sp.clear(); s.sPid = pid } else if (sid != s.sid) return
        s.sx.addAll(xs); s.sp.addAll(prs); s.sJob?.cancel()
        if (now - s.sT >= gap) push(s, now)
        s.sJob = scope.launch { delay(gap); while (cur === s && s.sid == sid) { if (hook?.view?.invoke()?.liveId() != sid) { gone(s); break }; push(s, android.os.SystemClock.elapsedRealtime()); delay(gap) } }
    }
    private fun push(s: LiveSess, now: Long) {
        if (s.sx.size < 4 || s.sFrom > 30000) return; val key = s.core.kof[s.sPid] ?: return
        val op = JSONObject().put("k", "a").put("pg", key).put("id", s.sid).put("f", s.sFrom).put("p", JSONArray(s.sx)); if (s.sp.isNotEmpty()) op.put("r", JSONArray(s.sp)); if (s.sFrom == 0) op.put("s", s.sSpec ?: JSONObject())
        s.sFrom += s.sx.size; s.sx.clear(); s.sp.clear(); s.sT = now; s.core.say(op)
    }
    /** a line that was given up (a scribble that erased something, a second finger) is taken off the friends' screens too */
    private fun gone(s: LiveSess) {
        val id = s.sid; if (id.isEmpty()) return; s.sid = ""; if (s.sFrom == 0) return; val a = s.pages[s.sPid]?.optJSONArray("o"); if (a != null) for (i in a.length() - 1 downTo 0) if (a.optJSONObject(i)?.optString("id") == id) return
        s.core.say(JSONObject().put("k", "x").put("pg", s.core.kof[s.sPid] ?: return).put("id", id))
    }
    /** website liveOk(): a live session that this note is in, that can send and allows the laser */
    fun canSendLaser(noteId: String): Boolean = canSend(noteId)?.nz == true
    /** the website's lzNet in a live session: the op is built by the page view, only the page key is the session's */
    fun sendLaserOp(noteId: String, pid: String, op: JSONObject) {
        val s = canSend(noteId)?.takeIf { it.nz } ?: return
        if (!heard(s)) return
        s.core.kof[pid]?.let { op.put("pg", it) }; s.core.say(op)
    }
    /** the laser: phase 0 = down, 1 = move, 2 = up */
    fun laser(noteId: String, pid: String, ph: Int, x: Float, y: Float, c: String, w: Float, mode: String) {
        val s = canSend(noteId)?.takeIf { it.nz } ?: return; val key = s.core.kof[pid] ?: return
        val now = System.currentTimeMillis()
        if (ph == 0) { s.lzId = InkRepo.newId(); s.lzBuf.clear(); s.lzT = 0L; s.lzSent = false; s.lzStart = now }
        if (s.lzId.isEmpty()) return
        s.lzBuf.add(Math.round(x * 10) / 10.0); s.lzBuf.add(Math.round(y * 10) / 10.0)
        if (ph != 2 && now - s.lzT < 160) return
        val op = JSONObject().put("k", "z").put("pg", key).put("id", s.lzId).put("p", JSONArray(s.lzBuf))
        if (s.lzBuf.size > 2) op.put("d", minOf(2000L, now - maxOf(s.lzT, s.lzStart)))
        if (!s.lzSent) op.put("s", JSONObject().put("c", c).put("w", w.d()).put("m", if (mode == "h") "h" else "f"))
        if (ph == 2) op.put("e", 1)
        s.lzSent = true; s.lzT = now; s.lzBuf.clear()
        s.core.say(op)
        if (ph == 2) s.lzId = ""
    }

    // ---------- the host changes the settings while it runs
    suspend fun apply(md: String, img: Boolean, aud: Boolean, rep: Boolean, keep: Boolean, nz: Boolean, leftMs: Long): String {
        val s = cur ?: return "No session."; if (!s.host) return "Only the host can change this."
        val exp = if (leftMs > 0) System.currentTimeMillis() + leftMs else s.exp
        try { db.document("live/${s.code}").update(mapOf("mode" to md, "img" to if (img) 1 else 0, "aud" to if (aud) 1 else 0, "keep" to if (keep) 1 else 0, "exp" to exp)).await() }
        catch (e: Exception) { return "Could not change the settings. Check your internet, then try again." }
        val ic = img != s.img; val ac = aud != s.aud || rep != s.rep
        s.md = md; s.img = img; s.aud = aud; s.rep = rep && aud; s.keep = keep; s.nz = nz; s.exp = exp; s.core.img = img; s.core.aud = aud; s.core.rep = s.rep
        try { for (n in InkRepo.listNodes(uid).filter { it.optString("live") == s.code }) { n.put("lmd", md); n.put("limg", img); n.put("laud", aud); n.put("lrep", s.rep); n.put("lkeep", keep); n.put("lnz", if (nz) 1 else 0); n.put("lexp", exp); InkRepo.putNode(uid, n) } } catch (e: Exception) { }
        // what is shared changed: photos and recordings appear at (or go away from) the friends, the code stays the same
        if (ic || ac) { s.core.shareChanged(ac); files(s) }
        left = s.exp - System.currentTimeMillis()
        return ""
    }

    // ---------- photos and recordings
    /** the host puts the photos and recordings that are on the pages into the room, each one once */
    private fun files(s: LiveSess) {
        scope.launch { try { db.collection("live/${s.code}/media").get().await().documents.forEach { s.sent.add(it.id) } } catch (e: Exception) { return@launch }; if (cur !== s) return@launch
            for (lid in s.core.pmap.values.toList()) { val a = s.pages[lid]?.optJSONArray("o") ?: continue; for (i in 0 until a.length()) a.optJSONObject(i)?.let { if (it.optString("t") == "img" || s.aud) media(s, it) } } }
    }
    private val one = kotlinx.coroutines.sync.Mutex()
    private fun media(s: LiveSess, o: JSONObject) {
        val ids = ArrayList<String>(); if (o.optString("t") == "img" && s.img && o.optString("mid").isNotEmpty()) ids.add(o.optString("mid")); if (s.aud) ids.addAll(LiveFmt.audios(o)); if (s.aud && s.rep && o.optString("t") == "vo" && o.has("rpl") && !o.isNull("rpl")) ids.add(o.optString("rpl") + ".rp")
        val d = o.optString("d")
        for (id in ids) { if (!s.sent.add(id)) continue
            scope.launch { one.lock(); try {
                if (cur !== s) return@launch; val pic = o.optString("t") == "img" && id == o.optString("mid")
                val r = withContext(Dispatchers.IO) { if (pic) InkImages.bytes(id, d)?.let { it to JSONObject().put("k", "i").put("mime", InkImages.mime(it)) } else InkOff.ctx()?.let { AudioCloud.bytes(it, uid, id) } }
                if (r == null || r.first.size > 25 * 1048576) { if (r == null) s.sent.remove(id); return@launch }
                val inf = r.second; if (!inf.has("ts") || inf.optLong("ts") == 0L) inf.put("ts", System.currentTimeMillis())
                if (s.host) { AudioCloud.upLive(s.code, id, r.first, inf); return@launch }
                // only the host may write files into the room, so a friend's photo travels in pieces like a drawing (a big one a little smaller)
                val b = if (pic && r.first.size > 600000) withContext(Dispatchers.IO) { InkImages.smaller(r.first) }?.also { inf.put("mime", "image/jpeg") } ?: r.first else r.first
                val t = withContext(Dispatchers.IO) { android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP) }; val ch = 700000; val n = maxOf(1, (t.length + ch - 1) / ch); if (n > 10) return@launch
                for (i in 0 until n) { val op = JSONObject().put("k", "f").put("id", id).put("i", i).put("n", n).put("d", t.substring(i * ch, minOf(t.length, (i + 1) * ch))); if (i == 0) op.put("m", inf); s.core.say(op) }
            } catch (e: Exception) { s.sent.remove(id) } finally { one.unlock() } }
        }
    }
    private fun piece(s: LiveSess, op: JSONObject) {
        val id = op.optString("id").take(28); val n = op.optInt("n"); val i = op.optInt("i"); val d = op.optString("d"); val c = InkOff.ctx() ?: return
        if (id.isEmpty() || n !in 1..10 || i !in 0 until n || d.isEmpty()) return
        val f = s.pieces.getOrPut(id) { arrayOfNulls(n) }; if (i >= f.size) return; f[i] = d; if (i == 0) s.pinf[id] = op.optJSONObject("m") ?: JSONObject()
        if (f.any { it == null }) return; s.pieces.remove(id); val inf = s.pinf.remove(id) ?: JSONObject(); s.sent.add(id)
        scope.launch {
            val k = inf.optString("k", "i"); val b = withContext(Dispatchers.IO) { try { val x = android.util.Base64.decode(f.joinToString(""), android.util.Base64.DEFAULT); if (k == "i") InkImages.store(id, x) else AudioCloud.store(c, id, x, inf); x } catch (e: Throwable) { null } } ?: return@launch
            if (k == "i") InkImages.again(id)
            // the host keeps it with the note; a friend only looks at it, unless copies are kept
            if (s.host || s.keep) try { AudioCloud.up(uid, id, b, inf) } catch (e: Exception) { }
        }
    }
    private var ad: Job? = null
    /** friends keep a copy: the photos and recordings are copied to their own account while the room still has them */
    private fun adopt(s: LiveSess) {
        if (ad?.isActive == true) return
        ad = scope.launch { delay(3000)
            for (lid in s.core.pmap.values.toList()) { val a = s.pages[lid]?.optJSONArray("o") ?: continue
                for (o in (0 until a.length()).mapNotNull { a.optJSONObject(it) }) for (id in (if (o.optString("t") == "img" && o.optString("mid").isNotEmpty()) listOf(o.optString("mid")) else emptyList()) + LiveFmt.audios(o)) {
                    if (cur !== s) return@launch; if (!s.sent.add("own:$id")) continue
                    try { AudioCloud.adopt(uid, s.code, id) } catch (e: Exception) { s.sent.remove("own:$id") } } } }
    }
    /** the host stopped sharing on another of your devices: this device stops following the session too (the other device already tidied up) */
    fun endedElsewhere(noteId: String) {
        val s = cur ?: return
        if (!s.host || !s.notes.contains(noteId)) return
        detach(); Toasts.show("Live sharing was stopped on your other device."); onChanged?.invoke()
    }

    // ---------- the end
    fun stop(ended: Boolean) {
        val s = cur ?: return; val code = s.code; val host = s.host; val keep = s.keep
        detach()
        scope.launch {
            try {
                val mine = InkRepo.listNodes(uid).filter { it.optString("live") == code }
                finish(mine, host, keep)
                if (host) clean(code) else dropBase(code)
            } catch (e: Exception) { }
            Toasts.show(if (ended) (if (host || !keep) "The live session has ended." else "The live session has ended. The notes stay in your library.") else if (host) "Stopped sharing." else if (keep) "You left the session. The notes stay in your library." else "You left the session.")
            onChanged?.invoke()
        }
    }
    val LFK = listOf("live", "lexp", "lh", "lni", "ro", "limg", "laud", "lrep", "lmd", "lkeep", "lnz")
    /** what is left when a session is over: the host keeps their notes; a friend keeps a copy only if the host allowed it */
    private suspend fun finish(ns: List<JSONObject>, host: Boolean, keep: Boolean) {
        if (ns.isEmpty()) return
        if (host || keep) { for (n in ns) { LFK.forEach { n.remove(it) }; InkRepo.putNode(uid, n) }; return }
        val all = try { InkRepo.listNodes(uid) } catch (e: Exception) { emptyList() }
        val ids = ns.map { it.optString("id") }.toSet(); val parents = ns.map { it.optString("p") }.filter { it.isNotEmpty() }.toSet()
        InkRepo.purge(uid, ns)
        for (pid in parents) { val f = all.firstOrNull { it.optString("id") == pid } ?: continue
            if (f.optString("k") == "f" && all.none { it.optString("p") == pid && !ids.contains(it.optString("id")) }) try { InkRepo.deleteNodeDoc(uid, pid) } catch (e: Exception) { } }
    }
    /** The rules let nobody read a room whose time is over, not even its host: so what is in it is looked up first (an old room is opened for a minute), then it ends for everybody, then it is emptied, and the room itself goes last. */
    private suspend fun clean(code: String) {
        val r = db.document("live/$code")
        try {
            val d = r.get().await(); if (!d.exists()) { dropBase(code); return }
            if ((d.getLong("exp") ?: 0L) <= System.currentTimeMillis() + 20000) r.update(mapOf("exp" to System.currentTimeMillis() + 120000, "mode" to "view")).await()
            val refs = ArrayList<com.google.firebase.firestore.DocumentReference>()
            for (sub in listOf("ops", "pg", "media")) for (x in db.collection("live/$code/$sub").get().await().documents) { if (sub == "media") x.reference.collection("c").get().await().documents.forEach { refs.add(it.reference) }; refs.add(x.reference) }
            r.update("exp", 1).await()
            for (l in refs.chunked(300)) { val b = db.batch(); l.forEach { b.delete(it) }; b.commit().await() }
            r.delete().await(); dropBase(code)
        } catch (e: Exception) { try { r.update("exp", 1) } catch (x: Exception) { } }
    }

    /** sessions that ran out while the app was closed */
    fun sweep(u: String, nodes: List<JSONObject>) {
        uid = u; val now = System.currentTimeMillis()
        val codes = nodes.filter { it.optString("live").isNotEmpty() && it.optLong("lexp") <= now && cur?.code != it.optString("live") }.map { it.optString("live") }.toSet()
        if (codes.isEmpty()) return
        scope.launch {
            for (c in codes) {
                val ns = nodes.filter { it.optString("live") == c }; val host = ns.any { it.optInt("lh") == 1 }; val keep = ns.any { it.optBoolean("lkeep") }
                if (!host) { try { val sn = db.document("live/$c").get().await(); if (sn.exists() && (sn.getLong("exp") ?: 0L) > System.currentTimeMillis()) { ns.forEach { it.put("lexp", sn.getLong("exp") ?: 0L); try { InkRepo.putNode(u, it) } catch (e: Exception) { } }; continue } } catch (e: Exception) { continue } }
                try { finish(ns, host, keep) } catch (e: Exception) { }
                if (host) clean(c) else dropBase(c)
            }
            onChanged?.invoke()
        }
    }
}
