package app.seventeen

import org.json.JSONArray
import org.json.JSONObject

/** Helpers that keep the note editor from ever showing a blank page it cannot use. */
object PageLoad {
    /** a page list never holds the same page twice (a repeated id would show one page in two places, and writing on one would change both) */
    fun clean(l: List<String>): List<String> = l.filter { it.isNotEmpty() }.distinct()
    /** the open note's editor listens here: a sync done somewhere else (starting a live session switches a note to Online) changed its page list */
    var synced: ((String, List<String>) -> Unit)? = null
    /** A note with no pages at all would open as an empty screen: give it one page (same paper as a new notebook) and save it. */
    suspend fun firstPage(uid: String, note: JSONObject): List<String> {
        val nid = note.optString("id")
        val p = InkRepo.newPage(nid, true)
        if (note.optBoolean("inf")) { p.put("w", 0); p.put("h", 0) }
        try { InkRepo.putPage(uid, p) } catch (e: Exception) { }
        note.put("pg", JSONArray().put(p.getString("id")))
        try { InkRepo.putNode(uid, note) } catch (e: Exception) { }
        return listOf(p.getString("id"))
    }

    /**
     * After a sync the page list can change (pages added, removed or moved). The page on screen keeps its own place by its id,
     * and the other pages are read again so they show the merged copies. Returns the new place of the page on screen, or null if it is gone.
     */
    fun merged(cache: HashMap<String, JSONObject>, curId: String?, list: List<String>): Int? {
        val keep = curId?.let { cache[it] }
        cache.clear()
        if (curId != null && keep != null && list.contains(curId)) cache[curId] = keep
        val i = if (curId == null) -1 else list.indexOf(curId)
        return if (i >= 0) i else null
    }
}
