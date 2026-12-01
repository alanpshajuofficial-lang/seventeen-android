package app.seventeen

import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

/** Ink notes live in the same Firestore collections as the website: users/<uid>/ink_nodes and ink_pages, each document is {j: json text, ts, by}. */
object InkRepo {
    private val db get() = FirebaseFirestore.getInstance()
    private fun nodes(uid: String) = db.collection("users").document(uid).collection("ink_nodes")
    private fun pages(uid: String) = db.collection("users").document(uid).collection("ink_pages")
    val BY = "android-" + newId()

    fun pageDoc(uid: String, id: String) = pages(uid).document(id)
    fun opsCol(uid: String) = db.collection("users").document(uid).collection("ink_ops")

    /** A live message for your other devices: a stroke, or a piece of one that is still being drawn. They remove it after a minute. */
    fun sendOp(uid: String, noteId: String, pageId: String, sid: String?, json: String) {
        if (json.length > 150000) return
        val m = hashMapOf<String, Any>("n" to noteId, "pg" to pageId, "j" to json, "by" to BY, "ts" to System.currentTimeMillis())
        if (sid != null) m["sid"] = sid
        val d = opsCol(uid).document()
        d.set(m)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ d.delete() }, 60000)
    }

    fun newId(): String { val c = "0123456789abcdefghijklmnopqrstuvwxyz"; return (1..8).map { c[(Math.random() * c.length).toInt()] }.joinToString("") }

    suspend fun listNodes(uid: String): List<JSONObject> {
        val snap = nodes(uid).get().await()
        return snap.documents.mapNotNull { d ->
            try { val o = JSONObject(d.getString("j") ?: return@mapNotNull null); if (!o.has("id")) o.put("id", d.id); if (o.optBoolean("bin", false) || o.has("bin") && !o.isNull("bin") && o.optInt("bin", 0) != 0) null else o } catch (e: Exception) { null }
        }
    }

    suspend fun loadPage(uid: String, id: String): JSONObject? {
        val d = pages(uid).document(id).get().await()
        val j = d.getString("j") ?: return null
        return try { JSONObject(j) } catch (e: Exception) { null }
    }

    suspend fun putNode(uid: String, n: JSONObject) {
        val ts = max(System.currentTimeMillis(), n.optLong("ts", 0) + 1); n.put("ts", ts)
        nodes(uid).document(n.getString("id")).set(mapOf("j" to n.toString(), "ts" to ts, "by" to BY)).await()
    }

    suspend fun putPage(uid: String, p: JSONObject) {
        val ts = max(System.currentTimeMillis(), p.optLong("ts", 0) + 1); p.put("ts", ts)
        val j = p.toString(); if (j.length > 900000) throw IllegalStateException("This page is too big to save.")
        pages(uid).document(p.getString("id")).set(mapOf("j" to j, "ts" to ts, "by" to BY)).await()
    }

    /** Save changes to a page on top of the newest cloud copy: add the strokes I drew, remove the ones I erased, keep everything else as it is. */
    suspend fun commit(uid: String, pid: String, base: JSONObject, added: List<JSONObject>, removed: Set<String>, updated: Map<String, JSONObject> = emptyMap()) {
        val ref = pages(uid).document(pid)
        db.runTransaction { tx ->
            val s = tx.get(ref)
            val j = s.getString("j")
            val pg = if (j != null) JSONObject(j) else JSONObject(base.toString())
            val old = pg.optJSONArray("o") ?: JSONArray()
            val have = HashSet<String>(); val out = JSONArray()
            for (i in 0 until old.length()) { val o = old.optJSONObject(i) ?: continue; val id = o.optString("id"); if (removed.contains(id)) continue; have.add(id); out.put(updated[id] ?: o) }
            for (a in added) { val id = a.optString("id"); if (!have.contains(id) && !removed.contains(id)) { have.add(id); out.put(a) } }
            pg.put("o", out)
            val ts = max(System.currentTimeMillis(), pg.optLong("ts", 0) + 1); pg.put("ts", ts)
            val txt = pg.toString(); if (txt.length > 900000) throw IllegalStateException("This page is too big to save.")
            tx.set(ref, mapOf("j" to txt, "ts" to ts, "by" to BY))
            null
        }.await()
    }

    fun newPage(noteId: String, landscape: Boolean = true): JSONObject = JSONObject().apply {
        put("id", newId()); put("n", noteId); put("ts", 0); put("bg", "#000000"); put("tp", "g"); put("sp", 24); put("rw", 8); put("cl", 6)
        put("w", if (landscape) 794 else 559); put("h", if (landscape) 559 else 794); put("o", JSONArray())
    }

    suspend fun createNotebook(uid: String, parent: String, name: String): JSONObject {
        val id = newId(); val pg = newPage(id)
        putPage(uid, pg)
        val n = JSONObject().apply {
            put("id", id); put("p", parent); put("k", "n"); put("name", name.ifBlank { "Untitled" }); put("c", System.currentTimeMillis()); put("ts", 0)
            put("inf", false); put("cv", 0); put("sc", "v"); put("fl", 1); put("pg", JSONArray().put(pg.getString("id"))); put("th", "")
        }
        putNode(uid, n); return n
    }

    suspend fun createFolder(uid: String, parent: String, name: String) {
        val n = JSONObject().apply { put("id", newId()); put("p", parent); put("k", "f"); put("name", name.ifBlank { "Folder" }); put("c", System.currentTimeMillis()); put("ts", 0) }
        putNode(uid, n)
    }

    suspend fun addPage(uid: String, node: JSONObject): JSONObject {
        val pg = newPage(node.getString("id")); putPage(uid, pg)
        val arr = node.optJSONArray("pg") ?: JSONArray(); arr.put(pg.getString("id")); node.put("pg", arr); putNode(uid, node)
        return pg
    }
}
