package app.seventeen

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Where Inknotes keeps everything: in the app's own folder on this phone, one small file for every note and every page. Nothing is sent anywhere.
 * A file is always written completely next to the old one and only then takes its place, so a flat battery in the middle can never leave half a page.
 */
object NoteBox {
    private var root: File? = null
    private val texts = LinkedHashMap<String, String>(); private var loaded = false
    private val watchers = java.util.concurrent.CopyOnWriteArrayList<(List<JSONObject>) -> Unit>()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val bg = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var turn = 0L

    fun init(dir: File) { synchronized(this) { root = dir; loaded = false; texts.clear() } }
    private fun sub(n: String): File { val d = File(root ?: throw IllegalStateException("not ready"), n); if (!d.isDirectory && !d.mkdirs() && !d.isDirectory) throw java.io.IOException("no room for the notes folder"); return d }
    private fun safe(id: String) = id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
    private fun file(kind: String, id: String) = File(sub(kind), safe(id) + ".json")
    private fun write(f: File, t: String) {
        val n = File(f.path + ".new")
        FileOutputStream(n).use { it.write(t.toByteArray(Charsets.UTF_8)); it.fd.sync() }
        if (!n.renameTo(f)) { f.delete(); if (!n.renameTo(f)) throw java.io.IOException("could not save") }
    }
    /** a save that was cut off between the two steps is finished here */
    private fun read(f: File): String? {
        if (f.exists()) return f.readText()
        val n = File(f.path + ".new"); if (!n.exists()) return null
        val t = n.readText(); return try { JSONObject(t); n.renameTo(f); t } catch (e: Exception) { null }
    }
    private fun ids(kind: String): List<String> = (sub(kind).list() ?: emptyArray()).map { it.removeSuffix(".new").removeSuffix(".json") }.distinct()
    private fun load() { if (loaded) return; for (id in ids("notes")) read(file("notes", id))?.let { texts[id] = it }; loaded = true }

    /** every note and folder, each time as fresh copies */
    fun nodes(): List<JSONObject> = synchronized(this) { load(); texts.entries.map { it.key to it.value } }.mapNotNull { (id, t) -> try { JSONObject(t).also { if (!it.has("id")) it.put("id", id) } } catch (e: Exception) { null } }
    fun putNode(id: String, t: String) { synchronized(this) { load(); write(file("notes", id), t); texts[safe(id)] = t }; tell() }
    fun dropNode(id: String) { synchronized(this) { load(); file("notes", id).delete(); texts.remove(safe(id)) }; tell() }

    fun page(id: String): String? = synchronized(this) { read(file("pages", id)) }
    fun putPage(id: String, t: String) { synchronized(this) { write(file("pages", id), t) } }
    fun dropPage(id: String) { synchronized(this) { file("pages", id).delete() } }
    fun pages(): List<Pair<String, String>> = ids("pages").mapNotNull { id -> page(id)?.let { id to it } }

    /** calls [f] on the main thread with the whole library now, and again after every change; the answer stops it */
    fun watch(f: (List<JSONObject>) -> Unit): () -> Unit { watchers.add(f); tell(); return { watchers.remove(f) } }
    private fun tell() {
        val t = synchronized(this) { ++turn }
        bg.execute { if (t == turn && watchers.isNotEmpty()) try { val l = nodes(); main.post { if (t == turn) watchers.forEach { w -> w(l) } } } catch (e: Exception) { } }
    }
}

/** the library is read once in the background, so the first screen already has it */
object InkCache {
    @Volatile var nodes: List<JSONObject>? = null; private set
    private var off: (() -> Unit)? = null
    fun get(): List<JSONObject>? = nodes
    fun warm() { if (off == null) off = NoteBox.watch { nodes = it } }
}
