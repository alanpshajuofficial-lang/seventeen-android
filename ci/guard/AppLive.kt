import app.seventeen.*
import org.json.*

/** The app's own live engine (InkLiveCore.kt) running by itself, so the guard can put it in one room with the real website. One JSON line in, one out. */
class Dev : LiveOut {
    val pages = LinkedHashMap<String, JSONObject>(); val notes = LinkedHashMap<String, ArrayList<String>>(); var core: LiveCore? = null
    var sends = JSONArray(); var dels = JSONArray(); var due = 0L; var n = 0; var kept: JSONObject? = null; var parts = 0; var lasers = 0; val pieces = JSONArray(); val media = JSONArray(); val eph = JSONArray(); var tag = "x"
    val hist = HashMap<String, ArrayList<LiveUndo.Snap>>(); val redo = HashMap<String, ArrayList<LiveUndo.Snap>>()
    override fun send(op: JSONObject): String { val d = "app" + tag + (n++).toString().padStart(8, '0'); sends.put(JSONArray().put(d).put(op.toString())); return d }
    override fun delPage(key: String) { dels.put(key) }
    override fun later(ms: Long) { val t = System.currentTimeMillis() + ms; if (due == 0L || t < due) due = t }
    override fun page(lid: String) = pages[lid]
    override fun list(nid: String): List<String> = notes[nid]?.toList() ?: emptyList()
    override fun setList(nid: String, l: List<String>) { notes[nid] = ArrayList(l) }
    override fun newPage(lid: String, nid: String, page: JSONObject) { pages[lid] = page }
    override fun dropPage(lid: String, nid: String) { pages.remove(lid) }
    override fun text(o: JSONObject) = LiveCore.text(o)
    override fun show(lid: String, gone: Set<String>, put: List<JSONObject>, one: Boolean) { val q = pages[lid]!!; gone.forEach { LiveUndo.note(lid, it, null) }; LiveCore.put(q, gone, put).forEach { LiveUndo.note(lid, it.optString("id"), it.toString()) } }
    override fun changed(lid: String) {}
    override fun save(lid: String) {}
    override fun saveBase() { kept = core?.baseOut() }
    override fun part(lid: String, op: JSONObject) { parts++ }
    override fun partEnd(id: String) {}
    override fun laser(op: JSONObject) { lasers++ }
    override fun media(o: JSONObject) { media.put(o.optString("mid")) }
    override fun piece(op: JSONObject) { pieces.put(op.optString("id")) }
    override fun gone(name: String, old: Boolean) { eph.put(name) }
    override fun trouble(limit: Boolean) {}

    fun arr(pid: String) = pages[pid]!!.getJSONArray("o"); fun all(pid: String) = (0 until arr(pid).length()).map { arr(pid).getJSONObject(it) }
    fun snap(pid: String) { hist.getOrPut(pid) { ArrayList() }.add(LiveUndo.snap(all(pid).map { it.toString() })); redo.remove(pid) }
    fun undo(pid: String, rd: Boolean) {
        val a = (if (rd) redo else hist)[pid] ?: return; val cu = LiveUndo.snap(all(pid).map { it.toString() }); var s: LiveUndo.Snap
        while (true) { if (a.isEmpty()) return; s = LiveUndo.fix(pid, a.removeAt(a.size - 1)); if (s.l != cu.l) break }
        (if (rd) hist else redo).getOrPut(pid) { ArrayList() }.add(cu); val was = all(pid).map { it.getString("id") }; val by = all(pid).associateBy { it.toString() }
        pages[pid]!!.put("o", JSONArray().also { x -> s.l.forEach { j -> x.put(by[j] ?: JSONObject(j)) } }); core?.touch(pid, null); core?.order(pid, was)
    }
    fun run(c: JSONObject): Any? {
        val L = core
        when (c.getString("c")) {
            "open" -> { // notes: [[nid, [page...]]...]
                val a = c.getJSONArray("notes"); for (i in 0 until a.length()) { val x = a.getJSONArray(i); val l = ArrayList<String>(); val p = x.getJSONArray(1); for (k in 0 until p.length()) { val q = p.getJSONObject(k); pages[q.getString("id")] = q; l.add(q.getString("id")) }; notes[x.getString(0)] = l }
            }
            "attach" -> { tag = c.getString("tag"); val k = LiveCore(c.getBoolean("host"), notes.keys.toList(), this); k.img = c.getBoolean("img"); k.aud = c.getBoolean("aud"); k.ro = c.getBoolean("ro"); core = k; notes.values.forEach { l -> l.forEach { val q = pages[it]!!; k.link(q.optString("lv").ifEmpty { it }, it) } }; k.baseIn(kept) }
            "startbase" -> kept = LiveCore.startBase(pages.values.map { LiveCore.shot(it) { o -> o.toString() } }, c.getBoolean("img"), c.getBoolean("aud"))
            "parts" -> return JSONArray(LiveCore.parts(LiveCore.shot(pages[c.getString("id")]!!) { it.toString() }.things.map { it.text }, c.getBoolean("img"), c.getBoolean("aud"), false))
            "ops" -> { val a = c.getJSONArray("l"); val first = c.getBoolean("first"); val ch = ArrayList<Pair<String, String>>(); for (i in 0 until a.length()) { val x = a.getJSONArray(i); val id = x.getString(0); val s = LiveCore.ord(if (x.isNull(2)) null else x.getLong(2), x.optInt(3), x.getLong(4), id); if (L!!.isMine(id)) { L.ack(id, s); continue }; if (!L.fresh(id)) continue; L.arrive(id, LiveCore.read(x.getString(1)), s, first, x.optBoolean(5), ch) }; if (L!!.ready && ch.isNotEmpty()) L.show(ch) }
            "ready" -> { val a = c.getJSONArray("p"); val pg = (0 until a.length()).map { val x = a.getJSONArray(it); LiveCore.page(x.getString(0), x.getInt(2), x.getJSONObject(3)) }; L!!.ready(pg, LiveCore.compare(L.texts(), pg, L.aud)) }
            "fail" -> L!!.fail(c.getString("id"), false)
            "lost" -> L!!.lost()
            "reload" -> { val p = pages.values.map { it.toString() }; pages.clear(); p.forEach { val q = JSONObject(it); pages[q.getString("id")] = q }; kept = L?.let { if (it.ready) it.baseOut() else kept }?.let { JSONObject(it.toString()) }; core = null; due = 0; hist.clear(); redo.clear(); sends = JSONArray() }
            "add" -> { val pid = c.getString("pg"); snap(pid); val l = c.getJSONArray("l"); for (i in 0 until l.length()) arr(pid).put(l.getJSONObject(i)); L?.touch(pid, (0 until l.length()).map { l.getJSONObject(it).getString("id") }) }
            "mv" -> { val pid = c.getString("pg"); val o = all(pid).firstOrNull { it.getString("id") == c.getString("id") } ?: return null; snap(pid); val dx = c.getDouble("dx"); val dy = c.getDouble("dy"); val p = o.optJSONArray("p"); if (p != null) for (i in 0 until p.length()) p.put(i, Math.round((p.getDouble(i) + if (i % 2 == 0) dx else dy) * 10) / 10.0) else { o.put("x", o.optDouble("x") + dx); o.put("y", o.optDouble("y") + dy) }; L?.touch(pid, listOf(o.getString("id"))) }
            "rm" -> { val pid = c.getString("pg"); snap(pid); val id = c.getString("id"); pages[pid]!!.put("o", JSONArray().also { x -> all(pid).forEach { if (it.getString("id") != id) x.put(it) } }); L?.touch(pid, listOf(id)) }
            "undo" -> undo(c.getString("pg"), c.getBoolean("redo"))
            "front" -> { val pid = c.getString("pg"); val id = c.getString("id"); val a = all(pid); pages[pid]!!.put("o", JSONArray().also { x -> a.filter { it.getString("id") != id }.forEach { x.put(it) }; a.filter { it.getString("id") == id }.forEach { x.put(it) } }); L?.order(pid, null) }
            "paper" -> { pages[c.getString("pg")]!!.put("bg", c.getString("bg")); L?.touchNote() }
            "addpage" -> { val q = c.getJSONObject("q"); val nid = notes.keys.first(); pages[q.getString("id")] = q; notes[nid]!!.add(c.getInt("at"), q.getString("id")); L?.touchNote(); L?.touch(q.getString("id"), null) }
            "delpage" -> { val nid = notes.keys.first(); val id = c.getString("id"); notes[nid]!!.remove(id); pages.remove(id); L?.touchNote() }
            "state" -> { val o = JSONArray(); notes.values.forEach { l -> l.forEach { o.put(pages[it]!!) } }; return o }
            "info" -> return JSONObject().put("parts", parts).put("lasers", lasers).put("pieces", pieces).put("media", media).put("waiting", L?.waiting ?: 0).put("ready", L?.ready ?: false)
        }
        return null
    }
}
fun main() {
    val d = Dev(); val i = System.`in`.bufferedReader()
    while (true) {
        val s = i.readLine() ?: return; val o = JSONObject()
        try { o.put("r", d.run(JSONObject(s)) ?: JSONObject.NULL); if (d.due != 0L && System.currentTimeMillis() >= d.due) { d.due = 0; d.core?.flush() } } catch (e: Throwable) { o.put("err", e.toString() + " " + e.stackTrace.take(6).joinToString(" < ")) }
        o.put("send", d.sends).put("del", d.dels).put("eph", d.eph.length()); d.sends = JSONArray(); d.dels = JSONArray(); println(o.toString().replace("\n", " "))
    }
}
