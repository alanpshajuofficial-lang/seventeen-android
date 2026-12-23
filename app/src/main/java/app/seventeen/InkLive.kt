package app.seventeen

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

/** "Draw together": the same sessions as the website (Firestore live/<code>), so a friend on the site and a friend on the phone can draw on one note. */
object LiveFmt {
    private val HEX = Regex("^#[0-9a-fA-F]{6}$")
    private val CELL = Regex("^[A-Z]{1,2}\\d{1,3}$")
    private val NUMK = Regex("^\\d{1,3}$")
    private val TY = setOf("s", "line", "rect", "ell", "tx", "st", "cn", "img", "vo", "xl")
    private fun num(o: JSONObject, k: String): Double { val v = o.optDouble(k, 0.0); return if (v.isNaN() || v.isInfinite()) 0.0 else v }

    /** the same checks the website makes on everything a friend sends */
    fun sane(o: JSONObject?, img: Boolean, aud: Boolean): JSONObject? {
        if (o == null) return null
        val t = o.optString("t"); val id = o.optString("id")
        if (t !in TY || id.isEmpty()) return null
        if (t == "img" && !img) return null
        if (t == "vo" && !aud) return null
        val n = JSONObject(); n.put("t", t); n.put("id", id.take(24)); n.put("q", num(o, "q"))
        fun nn(vararg ks: String) = ks.forEach { n.put(it, num(o, it)) }
        fun cc(vararg ks: String) = ks.forEach { k -> val v = o.optString(k); if (HEX.matches(v)) n.put(k, v) }
        if (num(o, "r") != 0.0) n.put("r", num(o, "r"))
        when (t) {
            "s" -> {
                val p = o.optJSONArray("p") ?: return null
                if (p.length() > 20000) return null
                val pa = JSONArray(); for (i in 0 until p.length()) pa.put(p.optDouble(i, 0.0).let { if (it.isNaN()) 0.0 else it }); n.put("p", pa)
                nn("w"); val k = o.optString("k"); if (k == "ink" || k == "brush" || k == "pencil" || k == "pl" || k == "cal") n.put("k", k)
                val a = o.optDouble("a", 1.0); n.put("a", if (a > 0 && a <= 1) a else 1.0)
                cc("c")
                val pr = o.optJSONArray("pr")
                if (pr != null && pr.length() * 2 == p.length()) { val q = JSONArray(); for (i in 0 until pr.length()) q.put(pr.optDouble(i, 0.0).coerceIn(0.0, 100.0)); n.put("pr", q) }
            }
            "tx", "st" -> { nn("x", "y", "w", "h", "s"); n.put("tx", o.optString("tx").take(5000)); cc("c", "f"); n.put("b", if (o.optBoolean("b") || o.optInt("b") != 0) 1 else 0); n.put("i", if (o.optBoolean("i") || o.optInt("i") != 0) 1 else 0); n.put("u", if (o.optBoolean("u") || o.optInt("u") != 0) 1 else 0); if (t == "tx" && o.optDouble("fw", 0.0) > 0) { n.put("fw", Math.min(5000.0, o.optDouble("fw"))); val a = o.optString("al"); if (a == "c" || a == "r") n.put("al", a) }; if (t == "tx" && o.optDouble("lh", 0.0) > 0) { n.put("lh", Math.min(400.0, o.optDouble("lh"))); n.put("g", Math.min(400.0, o.optDouble("g", 32.0))); n.put("wl", o.optDouble("wl")) } }
            "img" -> {
                nn("x", "y", "w", "h"); n.put("mid", o.optString("mid").take(24))
                val d = o.optString("d"); if (d.startsWith("data:image/") && d.length < 200000) n.put("d", d)
                if (n.optString("mid").isEmpty() && !n.has("d")) return null
            }
            "xl" -> {
                nn("x", "y", "w", "h")
                val cs = JSONObject(); var kc = 0; val src = o.optJSONObject("cells")
                if (src != null) { val it = src.keys(); while (it.hasNext()) {
                    val key = it.next(); if (!CELL.matches(key) || ++kc > 4000) continue
                    val c = src.optJSONObject(key) ?: continue; val q = JSONObject()
                    val v = c.opt("v"); if (v != null && !c.isNull("v") && v.toString() != "") q.put("v", v.toString().take(600))
                    if (c.optBoolean("b") || c.optInt("b") != 0) q.put("b", 1)
                    if (HEX.matches(c.optString("fc"))) q.put("fc", c.optString("fc")); if (HEX.matches(c.optString("tc"))) q.put("tc", c.optString("tc"))
                    val al = c.optString("al"); if (al == "l" || al == "c" || al == "r") q.put("al", al)
                    if (c.optBoolean("wr") || c.optInt("wr") != 0) q.put("wr", 1)
                    val nf = c.optString("nf"); if (nf.isNotEmpty() && nf.length <= 12) q.put("nf", nf)
                    if (q.length() > 0) cs.put(key, q)
                } }
                n.put("cells", cs)
                for (f in listOf("cw", "rh")) {
                    val m = JSONObject(); var kk = 0; val s = o.optJSONObject(f)
                    if (s != null) { val it = s.keys(); while (it.hasNext()) { val key = it.next(); if (++kk > 300) break; val v = s.optDouble(key, 0.0); if (NUMK.matches(key) && v > 8 && v < 2000) m.put(key, Math.round(v)) } }
                    if (m.length() > 0) n.put(f, m)
                }
                val mg = o.optJSONArray("mg")
                if (mg != null) { val out = JSONArray(); for (i in 0 until minOf(mg.length(), 300)) { val m = mg.optJSONArray(i) ?: continue; if (m.length() != 4) continue; var ok = true; for (j in 0 until 4) { val v = m.optInt(j, -1); if (v < 0 || v >= 1000) ok = false }; if (ok) out.put(m) }; n.put("mg", out) }
            }
            "vo" -> {
                nn("x", "y", "w", "h"); n.put("name", o.optString("name").take(60))
                val cl = o.optJSONArray("cl"); val out = JSONArray(); if (cl != null) for (i in 0 until minOf(cl.length(), 30)) out.put(cl.optString(i).take(24)); n.put("cl", out)
            }
            else -> {
                nn("x1", "y1", "x2", "y2", "w"); cc("c")
                if (t == "cn") {
                    n.put("a", if (o.opt("a") is String) o.optString("a") else JSONObject.NULL); n.put("b", if (o.opt("b") is String) o.optString("b") else JSONObject.NULL)
                    n.put("ar", when (o.optInt("ar", 0)) { 2 -> 2; 0 -> 0; else -> 1 }); val st = o.optString("st"); n.put("st", if (st == "e" || st == "c") st else "s")
                    val sa = o.optString("sa"); n.put("sa", if (sa.length == 1 && "trbl".contains(sa)) sa else JSONObject.NULL)
                    val ea = o.optString("ea"); n.put("ea", if (ea.length == 1 && "trbl".contains(ea)) ea else JSONObject.NULL)
                }
            }
        }
        if (aud && t != "vo") { val au = o.optJSONArray("au"); if (au != null) { val out = JSONArray(); for (i in 0 until minOf(au.length(), 30)) out.put(au.optString(i).take(24)); n.put("au", out) } }
        val lk = o.optJSONObject("lk")
        if (lk != null) {
            if (lk.optString("t") == "p") n.put("lk", JSONObject().put("t", "p").put("n", maxOf(1, lk.optInt("n", 1))))
            else if (lk.optString("t") == "w") { val u = lk.optString("u"); if ((u.startsWith("https://") || u.startsWith("http://")) && u.length < 2000) n.put("lk", JSONObject().put("t", "w").put("u", u)) }
        }
        return n
    }

    fun sanePage(q: JSONObject, img: Boolean, aud: Boolean): JSONObject {
        val p = JSONObject()
        p.put("bg", if (HEX.matches(q.optString("bg"))) q.optString("bg") else "#000000")
        val tp = q.optString("tp"); p.put("tp", if (tp.length == 1 && "bldgt".contains(tp)) tp else "b")
        p.put("sp", q.optInt("sp", 32).let { if (it == 0) 32 else it }); p.put("rw", q.optInt("rw", 6).let { if (it == 0) 6 else it }); p.put("cl", q.optInt("cl", 4).let { if (it == 0) 4 else it })
        p.put("w", minOf(5000, q.optInt("w", 0))); p.put("h", minOf(5000, q.optInt("h", 0)))
        val o = JSONArray(); val src = q.optJSONArray("o"); if (src != null) for (i in 0 until src.length()) sane(src.optJSONObject(i), img, aud)?.let { o.put(it) }
        p.put("o", o); return p
    }

    /** what leaves this device: no big photos inline, no editing helpers */
    fun shareObj(o: JSONObject, img: Boolean, aud: Boolean, rep: Boolean): JSONObject? {
        val t = o.optString("t")
        if (t == "img" && !img) return null
        if (t == "vo" && !aud) return null
        val c = JSONObject(o.toString())
        if (t == "img" && c.has("mid") && c.optString("d").length > 150000) c.remove("d")
        c.remove("rv"); c.remove("sb")
        if (t == "vo" && c.has("rpl") && !rep) c.remove("rpl")
        if (t != "vo" && !aud) c.remove("au")
        return c
    }

    fun livePage(q: JSONObject, img: Boolean, aud: Boolean, rep: Boolean, slim: Boolean = false): JSONObject {
        val p = JSONObject(); for (k in listOf("bg", "tp", "sp", "rw", "cl", "w", "h")) if (q.has(k)) p.put(k, q.get(k))
        val a = JSONArray(); val src = q.optJSONArray("o")
        if (src != null) for (i in 0 until src.length()) { val o = src.optJSONObject(i) ?: continue; val s = shareObj(o, img, aud, rep) ?: continue; if (slim) s.remove("pr"); a.put(s) }
        p.put("o", a); return p
    }
}

class LiveSess(val code: String, var exp: Long, val notes: Set<String>, val host: Boolean, var img: Boolean, var aud: Boolean, var rep: Boolean, var ro: Boolean, var md: String, var keep: Boolean, var nz: Boolean) {
    val pmap = HashMap<String, String>()           // the shared page key -> the page on this device
    val keyOf = HashMap<String, String>()          // the page on this device -> the shared page key
    val ot = HashMap<String, Long>()
    val regs = ArrayList<ListenerRegistration>()
    val upsert = HashMap<String, LinkedHashMap<String, JSONObject>>()
    val dels = HashMap<String, LinkedHashSet<String>>()
    var sendJob: Job? = null
    var lzId = ""; var lzBuf = ArrayList<Double>(); var lzT = 0L; var lzSent = false; var lzStart = 0L
}

/** what the open editor gives the session, so friends' changes show up at once */
class LiveHook(val pageId: () -> String?, val apply: (String?, String) -> Unit, val remove: (String) -> Unit, val laser: (JSONObject) -> Unit)

object InkLive {
    private val db get() = FirebaseFirestore.getInstance()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var cur by mutableStateOf<LiveSess?>(null)
    var left by mutableLongStateOf(0L)
    var hook: LiveHook? = null
    private var uid = ""
    private var tick: Job? = null
    private val commits = HashMap<String, Pair<LinkedHashMap<String, JSONObject>, LinkedHashSet<String>>>()
    private var commitJob: Job? = null
    /** called after a session ends or its settings change, so the screens refresh */
    var onChanged: (() -> Unit)? = null

    val TIMES = listOf(1800000L to "30 minutes", 3600000L to "1 hour", 7200000L to "2 hours", 10800000L to "3 hours", 21600000L to "6 hours", 43200000L to "12 hours", 86400000L to "24 hours (maximum)")
    fun fmtLeft(ms: Long): String { val t = maxOf(0L, Math.round(ms / 1000.0)); return "${t / 3600}:${"%02d".format((t / 60) % 60)}:${"%02d".format(t % 60)}" }
    fun showCode(c: String) = if (c.length == 6) c.substring(0, 3) + "-" + c.substring(3) else c
    private fun genCode(): String { val a = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; return (1..6).map { a[(Math.random() * a.length).toInt()] }.joinToString("") }
    fun active(noteId: String): LiveSess? = cur?.takeIf { it.notes.contains(noteId) }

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
        val s = LiveSess(code, exp, ids.toSet(), true, img, aud && true, rep && aud, false, if (md == "edit") "edit" else "view", keep, nz)
        var skipped = 0
        try {
            val arr = JSONArray(); sel.forEach { arr.put(JSONObject().put("name", it.optString("name")).put("inf", if (it.optBoolean("inf")) 1 else 0).put("cv", if (it.optInt("cv") != 0) 1 else 0).put("sc", it.optString("sc")).put("fl", if (it.optInt("fl") != 0) 1 else 0)) }
            val list = (0 until arr.length()).map { i -> val o = arr.getJSONObject(i); HashMap<String, Any>().apply { o.keys().forEach { k -> put(k, o.get(k)) } } }
            db.document("live/$code").set(hashMapOf("exp" to exp, "host" to u, "mode" to s.md, "img" to if (img) 1 else 0, "aud" to if (aud) 1 else 0, "keep" to if (keep) 1 else 0, "notes" to list, "name" to sel[0].optString("name", "Notes").ifEmpty { "Notes" })).await()
            var i = 0
            for ((ni, n) in sel.withIndex()) {
                val pg = n.optJSONArray("pg") ?: continue
                for (k in 0 until pg.length()) {
                    val pid = pg.optString(k); val q = InkRepo.loadPage(u, pid) ?: continue
                    var j = LiveFmt.livePage(q, s.img, s.aud, s.rep).toString()
                    if (j.length > 240000) j = LiveFmt.livePage(q, s.img, s.aud, s.rep, true).toString()
                    if (j.length > 240000) { skipped++; continue }
                    db.document("live/$code/pg/$pid").set(hashMapOf("j" to j, "i" to i++, "ni" to ni, "ts" to System.currentTimeMillis())).await()
                    s.pmap[pid] = pid; s.keyOf[pid] = pid
                }
            }
        } catch (e: Exception) { return "Could not start. Check your internet and that you are signed in. If it keeps failing, the Firebase rules may need updating." }
        for (n in sel) {
            n.put("live", code); n.put("lexp", exp); n.put("lh", 1); n.put("limg", img); n.put("laud", aud); n.put("lrep", s.rep); n.put("lmd", s.md); n.put("lkeep", keep); n.put("lnz", if (nz) 1 else 0)
            try { InkRepo.putNode(u, n) } catch (e: Exception) { }
        }
        attach(s)
        if (skipped > 0) Toasts.show("$skipped very large ${if (skipped > 1) "pages were" else "page was"} left out.")
        return ""
    }

    // ---------- join (friend)
    /** returns the first note that was made, or an error text */
    suspend fun join(u: String, codeIn: String, parent: String): Pair<JSONObject?, String> {
        uid = u
        val code = codeIn.uppercase().filter { it.isLetterOrDigit() }
        if (code.length != 6) return null to "Codes have 6 letters and numbers."
        val m = try { db.document("live/$code").get().await() } catch (e: Exception) { return null to "Could not reach the session. Check your access." }
        if (!m.exists()) return null to "That code was not found."
        val exp = m.getLong("exp") ?: 0L
        if (System.currentTimeMillis() > exp) return null to "That session has ended."
        val pd = try { db.collection("live/$code/pg").get().await() } catch (e: Exception) { return null to "Could not load the notes." }
        val img = (m.getLong("img") ?: 0L) != 0L; val aud = (m.getLong("aud") ?: 0L) != 0L; val keep = (m.getLong("keep") ?: 0L) != 0L
        val md = if (m.getString("mode") == "edit") "edit" else "view"
        @Suppress("UNCHECKED_CAST") val ms = ((m.get("notes") as? List<Map<String, Any?>>) ?: emptyList()).take(80)
        val now = System.currentTimeMillis()
        var folderId = parent
        if (ms.size > 1) { folderId = InkRepo.newId(); val f = JSONObject().put("id", folderId).put("p", parent).put("k", "f").put("name", "Live · " + (m.getString("name") ?: "Notes").take(50)).put("c", now).put("ts", 0); InkRepo.putNode(u, f) }
        val made = ms.map { nm ->
            JSONObject().put("id", InkRepo.newId()).put("p", folderId).put("k", "n").put("name", (if (ms.size > 1) "" else "Live · ") + (nm["name"]?.toString() ?: "Note").take(60)).put("c", now).put("ts", 0)
                .put("inf", (nm["inf"] as? Number)?.toInt() == 1).put("cv", (nm["cv"] as? Number)?.toInt() ?: 0).put("sc", if ((nm["inf"] as? Number)?.toInt() == 1) "" else (nm["sc"]?.toString() ?: "")).put("fl", (nm["fl"] as? Number)?.toInt() ?: 0)
                .put("pg", JSONArray()).put("th", "").put("live", code).put("lexp", exp).put("lh", 0).put("ro", if (md == "edit") 0 else 1).put("limg", img).put("laud", aud).put("lmd", md).put("lkeep", keep).put("lnz", 1)
        }
        val docs = pd.documents.sortedBy { it.getLong("i") ?: 0L }
        for (d in docs) {
            try {
                val n = made.getOrNull((d.getLong("ni") ?: 0L).toInt()) ?: continue
                val q = LiveFmt.sanePage(JSONObject(d.getString("j") ?: continue), img, aud)
                val pid = InkRepo.newId(); q.put("id", pid); q.put("n", n.getString("id")); q.put("lv", d.id); q.put("ts", 0)
                InkRepo.putPage(u, q); n.getJSONArray("pg").put(pid)
            } catch (e: Exception) { }
        }
        val ok = made.filter { (it.optJSONArray("pg")?.length() ?: 0) > 0 }
        if (ok.isEmpty()) return null to "The notes could not be read."
        for (n in ok) InkRepo.putNode(u, n)
        if (cur == null) openNote(u, ok[0])
        return ok[0] to ""
    }

    /** start listening for a note that belongs to a session (after joining, or when opening a note of a running session) */
    fun openNote(u: String, n: JSONObject) {
        val code = n.optString("live"); val exp = n.optLong("lexp")
        if (code.isEmpty() || exp <= System.currentTimeMillis()) return
        if (cur?.code == code) return
        uid = u
        scope.launch {
            val all = (try { InkRepo.listNodes(u).filter { it.optString("live") == code } } catch (e: Exception) { listOf(n) }).let { l -> if (l.none { it.optString("id") == n.optString("id") }) l + n else l }
            val s = LiveSess(code, exp, all.map { it.optString("id") }.toSet(), n.optInt("lh") == 1, n.optBoolean("limg"), n.optBoolean("laud"), n.optBoolean("lrep"), n.optInt("ro") == 1, n.optString("lmd", "view"), n.optBoolean("lkeep"), n.optInt("lnz", 1) != 0)
            for (x in all) { val pg = x.optJSONArray("pg") ?: continue
                for (i in 0 until pg.length()) { val pid = pg.optString(i); val q = try { InkRepo.loadPage(u, pid) } catch (e: Exception) { null } ?: continue
                    val key = if (s.host) pid else q.optString("lv").ifEmpty { pid }; s.pmap[key] = pid; s.keyOf[pid] = key } }
            attach(s)
        }
    }

    private fun attach(s: LiveSess) {
        detach()
        cur = s; left = s.exp - System.currentTimeMillis()
        val ops = db.collection("live/${s.code}/ops")
        var first = true
        s.regs.add(ops.addSnapshotListener { snap, _ ->
            if (snap == null) return@addSnapshotListener
            val isF = first; first = false
            val lw0 = lastSeen(s.code)
            val ch = snap.documentChanges.filter { it.type == DocumentChange.Type.ADDED }.map { it.document }
                .filter { it.getString("by") != InkRepo.BY && (!isF || (it.getLong("ts") ?: 0L) > lw0) }
            val sorted = if (isF) ch.sortedBy { it.getLong("ts") ?: 0L } else ch
            for (d in sorted) { try { applyOp(s, JSONObject(d.getString("j") ?: continue), d.getLong("ts") ?: 0L, isF) } catch (e: Exception) { } }
            if (sorted.isNotEmpty()) setLastSeen(s.code, maxOf(lw0, sorted.maxOf { it.getLong("ts") ?: 0L }))
        })
        if (!s.host) s.regs.add(db.document("live/${s.code}").addSnapshotListener { snap, _ ->
            if (cur !== s || snap == null) return@addSnapshotListener
            if (!snap.exists()) { if (snap.metadata.isFromCache) return@addSnapshotListener; stop(true); return@addSnapshotListener }
            val md = if (snap.getString("mode") == "edit") "edit" else "view"
            s.md = md; s.ro = md != "edit"; s.img = (snap.getLong("img") ?: 0L) != 0L; s.aud = (snap.getLong("aud") ?: 0L) != 0L; s.keep = (snap.getLong("keep") ?: 0L) != 0L
            snap.getLong("exp")?.let { if (it > 0) s.exp = it }
            scope.launch { syncNodeFields(s) }
            cur = null; cur = s   // refresh the screens
            onChanged?.invoke()
        })
        tick?.cancel()
        tick = scope.launch { while (cur === s) { left = s.exp - System.currentTimeMillis(); if (left <= 0) { stop(true); break }; delay(1000) } }
    }

    private suspend fun syncNodeFields(s: LiveSess) {
        try { for (n in InkRepo.listNodes(uid).filter { it.optString("live") == s.code }) {
            n.put("lmd", s.md); n.put("ro", if (s.ro) 1 else 0); n.put("limg", s.img); n.put("laud", s.aud); n.put("lkeep", s.keep); n.put("lexp", s.exp); InkRepo.putNode(uid, n) } } catch (e: Exception) { }
    }

    private val seen = HashMap<String, Long>()
    private fun lastSeen(code: String): Long = seen[code] ?: 0L
    private fun setLastSeen(code: String, v: Long) { seen[code] = v }

    fun detach() {
        val s = cur ?: return
        s.regs.forEach { try { it.remove() } catch (e: Exception) { } }; s.regs.clear(); s.sendJob?.cancel(); tick?.cancel(); cur = null
    }

    // ---------- friends' changes arrive
    private fun applyOp(s: LiveSess, op: JSONObject, ts: Long, stale: Boolean) {
        val k = op.optString("k")
        if (k == "z") { if (!stale) hook?.laser?.invoke(op); return }
        val lid = s.pmap[op.optString("pg")] ?: return
        val here = hook?.pageId?.invoke() == lid
        val id = op.optString("id")
        if (k == "a") { if (here) hook?.apply?.invoke(id, op.toString()); return }
        if ((s.ot[id] ?: 0L) >= ts) return
        s.ot[id] = ts
        if (k == "d") { queueCommit(lid, null, id); if (here) hook?.remove?.invoke(id) }
        else { val o = LiveFmt.sane(op.optJSONObject("o"), s.img, s.aud) ?: return; if (o.optString("id") != id) return; queueCommit(lid, o, id); if (here) hook?.apply?.invoke(null, o.toString()) }
    }

    /** friends' finished changes are also kept in this device's copy of the note */
    private fun queueCommit(lid: String, o: JSONObject?, id: String) {
        val e = commits.getOrPut(lid) { LinkedHashMap<String, JSONObject>() to LinkedHashSet<String>() }
        if (o == null) { e.first.remove(id); e.second.add(id) } else { e.second.remove(id); e.first[id] = o }
        commitJob?.cancel()
        commitJob = scope.launch {
            delay(400)
            val snap = HashMap(commits); commits.clear()
            for ((pid, v) in snap) { try {
                val base = JSONObject().put("id", pid).put("o", JSONArray())
                InkRepo.commit(uid, pid, base, v.first.values.toList(), v.second.toSet(), v.first.toMap())
            } catch (e: Exception) { } }
        }
    }

    // ---------- my changes leave
    private fun canSend(noteId: String): LiveSess? = active(noteId)?.takeIf { !it.ro }
    fun upsert(noteId: String, pid: String, o: JSONObject) {
        val s = canSend(noteId) ?: return; val key = s.keyOf[pid] ?: return
        s.dels[key]?.remove(o.optString("id")); s.upsert.getOrPut(key) { LinkedHashMap() }[o.optString("id")] = o; schedule(s)
    }
    fun delete(noteId: String, pid: String, ids: List<String>) {
        val s = canSend(noteId) ?: return; val key = s.keyOf[pid] ?: return
        for (id in ids) { s.upsert[key]?.remove(id); s.dels.getOrPut(key) { LinkedHashSet() }.add(id) }; schedule(s)
    }
    private fun schedule(s: LiveSess) {
        s.sendJob?.cancel()
        s.sendJob = scope.launch { delay(350); flush(s) }
    }
    private fun flush(s: LiveSess) {
        if (cur !== s || System.currentTimeMillis() > s.exp) return
        val col = db.collection("live/${s.code}/ops")
        val up = HashMap(s.upsert); val dl = HashMap(s.dels); s.upsert.clear(); s.dels.clear()
        for ((key, m) in up) for ((id, o) in m) {
            val sh = LiveFmt.shareObj(o, s.img, s.aud, s.rep) ?: continue
            val ts = System.currentTimeMillis(); s.ot[id] = ts
            col.add(hashMapOf("j" to JSONObject().put("k", "u").put("pg", key).put("id", id).put("o", sh).toString(), "ts" to ts, "by" to InkRepo.BY))
        }
        for ((key, set) in dl) for (id in set) {
            val ts = System.currentTimeMillis(); s.ot[id] = ts
            col.add(hashMapOf("j" to JSONObject().put("k", "d").put("pg", key).put("id", id).toString(), "ts" to ts, "by" to InkRepo.BY))
        }
    }
    /** half a letter while the pen is still down; [part] has f, p, r and s like the website's op */
    fun partial(noteId: String, pid: String, sid: String, part: JSONObject) {
        val s = canSend(noteId)?.takeIf { it.nz } ?: return; val key = s.keyOf[pid] ?: return
        if (part.toString().length > 150000) return
        val op = JSONObject(part.toString()).put("k", "a").put("pg", key).put("id", sid)
        db.collection("live/${s.code}/ops").add(hashMapOf("j" to op.toString(), "ts" to System.currentTimeMillis(), "by" to InkRepo.BY))
    }
    /** website liveOk(): a live session that this note is in, that can send and allows the laser */
    fun canSendLaser(noteId: String): Boolean = canSend(noteId)?.nz == true
    /** the website's lzNet in a live session: the op is built by the page view, only the page key is the session's */
    fun sendLaserOp(noteId: String, pid: String, op: JSONObject) {
        val s = canSend(noteId)?.takeIf { it.nz } ?: return
        s.keyOf[pid]?.let { op.put("pg", it) }
        db.collection("live/${s.code}/ops").add(hashMapOf("j" to op.toString(), "ts" to System.currentTimeMillis(), "by" to InkRepo.BY))
    }
    /** the laser: phase 0 = down, 1 = move, 2 = up */
    fun laser(noteId: String, pid: String, ph: Int, x: Float, y: Float, c: String, w: Float, mode: String) {
        val s = canSend(noteId)?.takeIf { it.nz } ?: return; val key = s.keyOf[pid] ?: return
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
        db.collection("live/${s.code}/ops").add(hashMapOf("j" to op.toString(), "ts" to now, "by" to InkRepo.BY))
        if (ph == 2) s.lzId = ""
    }

    // ---------- the host changes the settings while it runs
    suspend fun apply(md: String, img: Boolean, aud: Boolean, rep: Boolean, keep: Boolean, nz: Boolean, leftMs: Long): String {
        val s = cur ?: return "No session."; if (!s.host) return "Only the host can change this."
        val exp = if (leftMs > 0) System.currentTimeMillis() + leftMs else s.exp
        try { db.document("live/${s.code}").update(mapOf("mode" to md, "img" to if (img) 1 else 0, "aud" to if (aud) 1 else 0, "keep" to if (keep) 1 else 0, "exp" to exp)).await() }
        catch (e: Exception) { return "Could not change the settings. Check your internet, then try again." }
        val ic = img != s.img; val ac = aud != s.aud || rep != s.rep
        s.md = md; s.img = img; s.aud = aud; s.rep = rep && aud; s.keep = keep; s.nz = nz; s.exp = exp
        try { for (n in InkRepo.listNodes(uid).filter { it.optString("live") == s.code }) { n.put("lmd", md); n.put("limg", img); n.put("laud", aud); n.put("lrep", s.rep); n.put("lkeep", keep); n.put("lnz", if (nz) 1 else 0); n.put("lexp", exp); InkRepo.putNode(uid, n) } } catch (e: Exception) { }
        if (ic || ac) resync(s, ic, ac)
        left = s.exp - System.currentTimeMillis(); cur = null; cur = s
        return ""
    }
    private suspend fun resync(s: LiveSess, ic: Boolean, ac: Boolean) {
        var i = 0
        for ((pid, _) in s.pmap) {
            val q = try { InkRepo.loadPage(uid, pid) } catch (e: Exception) { null } ?: continue
            var j = LiveFmt.livePage(q, s.img, s.aud, s.rep).toString(); if (j.length > 240000) j = LiveFmt.livePage(q, s.img, s.aud, s.rep, true).toString()
            if (j.length <= 240000) try { db.document("live/${s.code}/pg/$pid").set(hashMapOf("j" to j, "i" to i, "ni" to 0, "ts" to System.currentTimeMillis())).await() } catch (e: Exception) { }
            i++
            val src = q.optJSONArray("o"); if (src != null) for (k in 0 until src.length()) src.optJSONObject(k)?.let { o -> val t = o.optString("t"); if ((ic && t == "img") || (ac && (t == "vo" || o.has("au")))) upsert(s.notes.firstOrNull() ?: "", pid, o) }
        }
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
                if (host) { clean(code); try { db.document("live/$code").delete().await() } catch (e: Exception) { } }
            } catch (e: Exception) { }
            Toasts.show(if (ended) (if (host || !keep) "The live session has ended." else "The live session has ended. The notes stay in your library.") else if (host) "Stopped sharing." else if (keep) "You left the session. The notes stay in your library." else "You left the session.")
            onChanged?.invoke()
        }
    }
    val LFK = listOf("live", "lexp", "lh", "ro", "limg", "laud", "lrep", "lmd", "lkeep", "lnz")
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
    private suspend fun clean(code: String) {
        try { for (sub in listOf("ops", "pg", "media")) { val sn = db.collection("live/$code/$sub").get().await(); for (x in sn.documents) try { x.reference.delete().await() } catch (e: Exception) { } } } catch (e: Exception) { }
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
                if (host) { clean(c); try { db.document("live/$c").delete().await() } catch (e: Exception) { } }
            }
            onChanged?.invoke()
        }
    }
}
