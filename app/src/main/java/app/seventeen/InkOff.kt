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
    const val ON = false
    private var app: android.content.Context? = null
    fun init(c: android.content.Context) { app = c.applicationContext }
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

    /** the same merge as the website: the newer page wins its settings, and every object of both is kept */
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
