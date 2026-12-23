package app.seventeen

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Offline + Sync (per note, per device). The writing of an offline note is saved in files on this device and is not sent to the cloud
 * until Sync is tapped (or the note goes back to Online). The website's offline mode works the same way.
 */
object InkOff {
    /** Offline + Sync is switched off for now; true turns it on everywhere */
    const val ON = true
    private var app: android.content.Context? = null
    fun init(c: android.content.Context) {
        app = c.applicationContext
        // developer check: `adb shell am broadcast -a app.seventeen.SELFTEST` runs the merge rules on a real phone and logs the result
        try { androidx.core.content.ContextCompat.registerReceiver(c.applicationContext, object : android.content.BroadcastReceiver() { override fun onReceive(x: android.content.Context?, i: android.content.Intent?) { android.util.Log.i("SELFTEST", selfTest()) } }, android.content.IntentFilter("app.seventeen.SELFTEST"), androidx.core.content.ContextCompat.RECEIVER_EXPORTED) } catch (e: Throwable) { }
    }
    private fun stk(id: String, x: Double, y: Double) = JSONObject().put("t", "s").put("id", id).put("q", 1).put("c", "#fff").put("w", 3).put("a", 1).put("k", "ink").put("p", JSONArray(listOf(x, y, x + 40, y + 10, x + 80, y)))
    private fun pgOf(vararg o: JSONObject) = JSONObject().put("id", "P").put("ts", 100).put("w", 559).put("h", 794).put("o", JSONArray().also { a -> o.forEach { a.put(it) } })
    private fun ids(p: JSONObject?): String { val a = p?.optJSONArray("o") ?: return "-"; return (0 until a.length()).map { a.getJSONObject(it).optString("id") }.sorted().joinToString(",") }
    fun selfTest(): String {
        val r = ArrayList<String>(); fun chk(n: String, ok: Boolean) { r.add(n + "=" + (if (ok) "PASS" else "FAIL")) }
        val a = stk("a", 50.0, 50.0); val b = stk("b", 50.0, 120.0); val base = pgOf(a, b)
        // delete on this device stays deleted
        var m = merge3(base, pgOf(a), pgOf(a, b)); chk("delete_stays", ids(m.first) == "a" && m.second.isEmpty())
        // deleted in the cloud, untouched here
        m = merge3(base, pgOf(a, b), pgOf(a)); chk("cloud_delete", ids(m.first) == "a")
        // both add far apart: both kept
        m = merge3(base, pgOf(a, b, stk("l", 300.0, 50.0)), pgOf(a, b, stk("r", 300.0, 400.0))); chk("both_new_kept", ids(m.first) == "a,b,l,r" && m.second.isEmpty())
        // both add on the same spot: conflict copy
        m = merge3(base, pgOf(a, b, stk("l", 100.0, 300.0)), pgOf(a, b, stk("r", 110.0, 305.0))); chk("overlap_conflict", ids(m.first) == "a,b,l" && m.second.size == 1)
        // deleted here, moved in the cloud: moved one is kept
        val a2 = stk("a", 50.0, 80.0); m = merge3(base, pgOf(b), pgOf(a2, b)); chk("move_beats_delete", ids(m.first) == "a,b")
        // both moved differently: one kept, the other in conflict
        m = merge3(base, pgOf(stk("a", 60.0, 60.0), b), pgOf(stk("a", 70.0, 90.0), b)); chk("both_changed", ids(m.first) == "a,b" && m.second.size == 1)
        // no base: what both have alike is the base, a thing only in the cloud is new
        m = merge3(null, pgOf(a), pgOf(a, b)); chk("no_base", ids(m.first) == "a,b")
        // pen pressure alone is not a change
        val ap = JSONObject(a.toString()).put("pr", JSONArray(listOf(1, 2, 3))); m = merge3(base, pgOf(ap, b), pgOf(a, b)); chk("pressure_ignored", m.second.isEmpty() && ids(m.first) == "a,b")
        return r.joinToString(" ")
    }
    /** (end of init) */
    private fun sp() = app?.getSharedPreferences("inkoff", android.content.Context.MODE_PRIVATE)
    private fun dir(): File? = app?.let { File(it.filesDir, "inkoff").also { d -> d.mkdirs() } }
    private fun get(k: String): Set<String> = sp()?.getStringSet(k, emptySet())?.toSet() ?: emptySet()
    private fun put(k: String, s: Set<String>) { sp()?.edit()?.putStringSet(k, HashSet(s))?.apply() }

    fun isOff(nid: String): Boolean = ON && nid.isNotEmpty() && get("off").contains(nid)
    fun add(nid: String) { put("off", get("off") + nid) }
    fun remove(nid: String) { put("off", get("off") - nid) }
    /** how many pages hold changes that are not synced yet */
    fun count(nid: String): Int = get("dirty").count { it.startsWith("$nid|p|") }
    private fun mark(k: String) { synchronized(this) { put("dirty", get("dirty") + k) } }

    private fun write(name: String, j: String) {
        val d = dir() ?: return; val t = File(d, "$name.tmp"); val f = File(d, name)
        t.writeText(j); if (!t.renameTo(f)) { f.delete(); t.renameTo(f) }
    }
    private fun read(name: String): JSONObject? = try { dir()?.let { File(it, name) }?.takeIf { it.exists() }?.readText()?.let { JSONObject(it) } } catch (e: Exception) { null }

    fun ctx(): android.content.Context? = app
    fun savePageText(nid: String, pid: String, j: String) { write("p_$pid", j); val k = "$nid|p|$pid"; if (!get("dirty").contains(k)) mark(k) }
    fun saveJournal(pid: String, j: String) = write("j_$pid", j)
    fun readJournal(pid: String): JSONObject? = read("j_$pid")
    fun dropJournal(pid: String) { try { dir()?.let { File(it, "j_$pid").delete() } } catch (e: Exception) { } }
    fun savePage(p: JSONObject, j: String) { write("p_" + p.optString("id"), j); mark(p.optString("n") + "|p|" + p.optString("id")) }
    fun readPage(id: String): JSONObject? = read("p_$id")
    fun saveNode(n: JSONObject) { write("n_" + n.optString("id"), n.toString()); mark(n.optString("id") + "|n") }
    fun readNode(id: String): JSONObject? = read("n_$id")

    /** the library list with this device's offline copies on top (new offline notes included) */
    fun overlay(list: List<JSONObject>): List<JSONObject> {
        if (!ON) return list
        val d = dir() ?: return list
        val files = d.listFiles { f -> f.name.startsWith("n_") && !f.name.endsWith(".tmp") } ?: return list
        if (files.isEmpty()) return list
        val out = list.toMutableList()
        for (f in files) {
            val n = try { JSONObject(f.readText()) } catch (e: Exception) { continue }
            val i = out.indexOfFirst { it.optString("id") == n.optString("id") }
            if (i >= 0) out[i] = n else out.add(n)
        }
        return out
    }

    /** after a sync: forget the local copies of this note (the cloud now holds the merged version) */
    fun clear(nid: String, pageIds: List<String>) {
        val d = dir()
        pageIds.forEach { File(d, "p_$it").delete() }; File(d, "n_$nid").delete()
        synchronized(this) { put("dirty", get("dirty").filterNot { it.startsWith("$nid|") }.toSet()) }
    }

    var lastCf = 0
    fun pageDirty(nid: String, pid: String): Boolean = get("dirty").contains("$nid|p|$pid")
    fun dirty(nid: String): Boolean = get("dirty").any { it.startsWith("$nid|") }
    fun saveBasePage(p: JSONObject) = write("bp_" + p.optString("id"), p.toString())
    fun readBasePage(id: String): JSONObject? = read("bp_$id")
    fun saveBaseNode(n: JSONObject) = write("bn_" + n.optString("id"), n.toString())
    fun readBaseNode(nid: String): JSONObject? = read("bn_$nid")
    fun clearBase(nid: String, pageIds: List<String>) { val d = dir(); pageIds.forEach { File(d, "bp_$it").delete() }; File(d, "bn_$nid").delete() }

    /** a thing written in one fixed way (keys sorted, numbers rounded, pen pressure and text box size left out) so two copies can be compared */
    fun cnz(o: JSONObject?): String { if (o == null) return ""; val tx = o.optString("t") == "tx"; val sb = StringBuilder(); canon(o, sb, tx, true); return sb.toString() }
    private fun canon(v: Any?, sb: StringBuilder, tx: Boolean, top: Boolean) {
        when (v) {
            null, JSONObject.NULL -> sb.append("null")
            is JSONObject -> { sb.append('{'); var first = true; for (k in v.keys().asSequence().sorted()) { if (k == "pr" || (top && tx && (k == "w" || k == "h"))) continue; if (!first) sb.append(','); first = false; sb.append(org.json.JSONObject.quote(k)).append(':'); canon(v.opt(k), sb, tx, false) }; sb.append('}') }
            is JSONArray -> { sb.append('['); for (i in 0 until v.length()) { if (i > 0) sb.append(','); canon(v.opt(i), sb, tx, false) }; sb.append(']') }
            is Number -> { val d = v.toDouble(); val r = if (Math.abs(d) < 10) Math.round(d * 100) / 100.0 else Math.round(d).toDouble(); sb.append(if (r == Math.floor(r)) r.toLong().toString() else r.toString()) }
            is String -> sb.append(org.json.JSONObject.quote(v))
            else -> sb.append(v.toString())
        }
    }
    fun pgSame(a: JSONObject?, b: JSONObject?): Boolean {
        fun l(p: JSONObject?): List<String> { val o = p?.optJSONArray("o") ?: return emptyList(); return (0 until o.length()).mapNotNull { o.optJSONObject(it) }.map { cnz(it) }.sorted() }
        return l(a) == l(b)
    }
    private fun hit(a: JSONObject, b: JSONObject): Boolean = try { val p = InkDraw.boundsR(a); val q = InkDraw.boundsR(b); val m = 4f; p.left < q.right + m && q.left < p.right + m && p.top < q.bottom + m && q.top < p.bottom + m } catch (e: Exception) { false }
    /** three-way merge of one page (base may be null: then what both sides have alike counts as the base); returns the page and the conflict things */
    fun merge3(B: JSONObject?, L: JSONObject?, R: JSONObject?): Pair<JSONObject?, List<JSONObject>> {
        if (R == null) return (L?.let { JSONObject(it.toString()) }) to emptyList(); if (L == null) return JSONObject(R.toString()) to emptyList()
        fun mp(p: JSONObject?): LinkedHashMap<String, JSONObject> { val m = LinkedHashMap<String, JSONObject>(); val a = p?.optJSONArray("o") ?: return m; for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; val id = o.optString("id"); if (id.isNotEmpty()) m[id] = o }; return m }
        val l = mp(L); val r = mp(R)
        val b = if (B != null) mp(B) else LinkedHashMap<String, JSONObject>().also { m -> l.forEach { (id, o) -> val x = r[id]; if (x != null && cnz(x) == cnz(o)) m[id] = o } }
        val out = ArrayList<JSONObject>(); val cf = ArrayList<JSONObject>(); val aL = ArrayList<JSONObject>(); val aR = ArrayList<JSONObject>()
        for (id in LinkedHashSet(l.keys + r.keys + b.keys)) {
            val x = b[id]; val y = l[id]; val z = r[id]
            if (x == null) { if (y != null && z != null) { out.add(y); if (cnz(y) != cnz(z)) cf.add(z) } else if (y != null) { out.add(y); aL.add(y) } else if (z != null) { out.add(z); aR.add(z) }; continue }
            val cb = cnz(x); val ls = if (y == null) 'd' else if (cnz(y) == cb) 's' else 'm'; val rs = if (z == null) 'd' else if (cnz(z) == cb) 's' else 'm'
            if (ls == 's' && rs == 's') out.add(y!!) else if (ls == 'm' && rs != 'm') out.add(y!!) else if (rs == 'm' && ls != 'm') out.add(z!!) else if (ls == 'm' && rs == 'm') { out.add(y!!); if (cnz(y) != cnz(z)) cf.add(z!!) }
        }
        if (aL.isNotEmpty() && aR.isNotEmpty()) for (z in aR) if (aL.any { hit(it, z) }) { out.remove(z); cf.add(z) }
        val s = if (L.optLong("ts") >= R.optLong("ts")) L else R
        val p = JSONObject(s.toString()); p.put("o", JSONArray().also { a -> out.forEach { a.put(it) } }); p.put("ts", maxOf(L.optLong("ts"), R.optLong("ts")) + 1)
        return p to cf
    }
    /** the "conflict copy" page: same paper, a small label at the top, the other device's version of the things */
    fun cfPage(P: JSONObject, cf: List<JSONObject>, nid: String): JSONObject {
        val q = JSONObject(P.toString()); q.put("id", InkRepo.newId()); q.put("n", nid); q.put("ts", System.currentTimeMillis()); q.remove("lv")
        val xl = if (P.optInt("mg") == 1) 72.0 else 24.0; val dk = InkDraw.col(P.optString("bg", "#000000"), android.graphics.Color.BLACK).let { (.299 * android.graphics.Color.red(it) + .587 * android.graphics.Color.green(it) + .114 * android.graphics.Color.blue(it)) / 255 < .5 }
        val a = JSONArray()
        a.put(JSONObject().put("t", "tx").put("id", InkRepo.newId()).put("q", System.currentTimeMillis()).put("x", xl).put("y", Math.max(4.0, xl - 34)).put("w", 300).put("h", 24)
            .put("tx", "Conflict copy · from your other device · " + java.text.SimpleDateFormat("d MMM, h:mm a", java.util.Locale.getDefault()).format(java.util.Date())).put("c", if (dk) "#ffb020" else "#b45309").put("s", 16).put("b", 1).put("i", 0).put("u", 0))
        cf.forEach { a.put(JSONObject(it.toString()).put("id", InkRepo.newId())) }
        q.put("o", a); return q
    }
    /** (old) */
    fun merge(l: JSONObject?, r: JSONObject?): JSONObject? {
        if (r == null) return l; if (l == null) return r
        val a = if (l.optLong("ts") >= r.optLong("ts")) l else r; val b = if (a === l) r else l
        val out = JSONArray(); val by = HashMap<String, Int>()
        val ao = a.optJSONArray("o") ?: JSONArray()
        for (i in 0 until ao.length()) { val o = ao.optJSONObject(i) ?: continue; by[o.optString("id")] = out.length(); out.put(o) }
        val bo = b.optJSONArray("o") ?: JSONArray()
        for (i in 0 until bo.length()) {
            val o = bo.optJSONObject(i) ?: continue; val k = by[o.optString("id")]
            if (k == null) out.put(o)
            else { val x = out.optJSONObject(k); if (x != null && x.optString("t") == "s" && o.optString("t") == "s" && (o.optJSONArray("p")?.length() ?: 0) > (x.optJSONArray("p")?.length() ?: 0)) out.put(k, o) }
        }
        val m = JSONObject(a.toString()); m.put("o", out); m.put("ts", maxOf(l.optLong("ts"), r.optLong("ts")) + 1)
        return m
    }
}
