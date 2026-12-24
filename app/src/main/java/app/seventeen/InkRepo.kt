package app.seventeen

import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

/** The notes: folders, notes and pages, kept on this phone by [NoteBox]. */
object InkRepo {
    /** website auL/setAu: a voice marker keeps its recordings in "cl", any other thing in "au" */
    fun auList(o: JSONObject): List<String> { val a = o.optJSONArray(if (o.optString("t") == "vo") "cl" else "au") ?: return emptyList(); return (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() } }
    fun setAu(o: JSONObject, l: List<String>) { val k = if (o.optString("t") == "vo") "cl" else "au"; if (l.isEmpty() && k == "au") o.remove("au") else o.put(k, org.json.JSONArray(l)) }


    /** the website's folder colours and its pick for a folder with none: PAS[parseInt(id, 36) % 6], worked out exactly as the browser does */
    val PAS = listOf("#dceeb1", "#c5b0f4", "#f4ecd6", "#efd4d4", "#c8e6cd", "#f3c9b6")
    fun jsInt36(id: String): Double {
        var r = 0.0; var i = 0; val t = id.trim(); var any = false
        if (t.isEmpty()) return Double.NaN
        var done = false
        while (!done) {
            var part = 0L; var mul = 1L
            while (true) {
                if (i >= t.length) { done = true; break }
                val d = Character.digit(t[i], 36); if (d < 0) { done = true; break }
                val m = mul * 36; if (m > 0xFFFFFFFFL / 36) break
                part = part * 36 + d; mul = m; any = true; i++
            }
            r = r * mul.toDouble() + part.toDouble()
        }
        return if (any) r else Double.NaN
    }
    fun pasFor(id: String): String { val v = jsInt36(id); if (v.isNaN()) return PAS[0]; val k = (v % 6.0).toInt(); return PAS[k.coerceIn(0, 5)] }
    fun newId(): String { val c = "0123456789abcdefghijklmnopqrstuvwxyz"; return (1..8).map { c[(Math.random() * c.length).toInt()] }.joinToString("") }

    fun isBin(o: JSONObject) = o.has("bin") && !o.isNull("bin") && o.optLong("bin", 0) != 0L

    suspend fun listNodes(uid: String): List<JSONObject> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { NoteBox.nodes().filter { !isBin(it) } }

    suspend fun deleteNodeDoc(uid: String, id: String) { io { NoteBox.dropNode(id) } }
    suspend fun deletePageDoc(uid: String, id: String) { io { NoteBox.dropPage(id) } }
    private suspend fun <T> io(f: () -> T): T = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO) { f() }

    /** pages read ahead while the library is on screen, so tapping a note opens it without waiting (taken out when used, so an open note owns its copy) */
    private val ahead = LinkedHashMap<String, Pair<Long, JSONObject>>()
    private var gen = 0L
    private val aheadScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    fun prefetch(uid: String, ids: List<String>) {
        for (id in ids.take(10)) if (id.isNotEmpty()) aheadScope.launch {
            // a page saved while it was being read here is not kept: only what is newest may be handed out
            try { val g = synchronized(ahead) { gen }; val o = JSONObject(NoteBox.page(id) ?: return@launch); synchronized(ahead) { if (g != gen) return@launch; ahead[id] = o.optLong("ts") to o; while (ahead.size > 10) ahead.remove(ahead.keys.first()) } } catch (e: Exception) { }
        }
    }

    suspend fun loadPage(uid: String, id: String, fast: Boolean = false): JSONObject? {
        PageWrite.idle() // a page that is just being stored is read after that, never before
        synchronized(ahead) { ahead.remove(id) }?.let { return it.second }
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { NoteBox.page(id)?.let { JSONObject(it) } }
    }

    suspend fun putNode(uid: String, n: JSONObject) {
        n.put("ts", max(System.currentTimeMillis(), n.optLong("ts", 0) + 1)); val t = n.toString(); io { NoteBox.putNode(n.getString("id"), t) }
    }

    /** Same as the website: when a page gets heavy, the pen-pressure numbers are dropped first (the strokes look the same); only past 950 000 characters is it too big. */
    /** pages saved by early builds hold numbers like 123.4000015258789; shorten them (one decimal is what the pen records) so old pages stop being "too big" */
    private fun shorten(pg: JSONObject) {
        val arr = pg.optJSONArray("o") ?: return
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            for (k in listOf("p", "pr")) {
                val a = o.optJSONArray(k) ?: continue
                for (n in 0 until a.length()) {
                    val v = a.optDouble(n, Double.NaN); if (v.isNaN()) continue
                    val t = v.toString(); if (t.length > 8) a.put(n, Math.round(v * 10.0) / 10.0)
                }
            }
        }
    }

    fun fit(pg: JSONObject): String {
        var j = pg.toString()
        if (j.length > 300000) { shorten(pg); j = pg.toString() }
        if (j.length > 900000 && pg.has("o")) {
            val c = JSONObject(j); val arr = c.optJSONArray("o")
            if (arr != null) for (i in 0 until arr.length()) arr.optJSONObject(i)?.remove("pr")
            j = c.toString()
        }
        if (j.length > 950000 && pg.has("o")) {
            // earlier app builds recorded about 2.6 times more points per stroke than the website (screen-pixel spacing).
            // Thin those strokes back to the website's spacing (points closer than 1 unit apart are dropped), which looks the same.
            val c = JSONObject(j); val arr = c.optJSONArray("o")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue; val a = o.optJSONArray("p") ?: continue; if (a.length() < 8) continue
                val out = org.json.JSONArray(); var lx = a.optDouble(0); var ly = a.optDouble(1); out.put(lx); out.put(ly)
                var k = 2
                while (k + 1 < a.length()) {
                    val x = a.optDouble(k); val y = a.optDouble(k + 1)
                    if (k + 2 >= a.length() - 1 || Math.hypot(x - lx, y - ly) >= 1.0) { out.put(x); out.put(y); lx = x; ly = y }
                    k += 2
                }
                o.put("p", out)
            }
            j = c.toString()
        }
        if (j.length > 950000) throw IllegalStateException("This page is too big to save.")
        return j
    }

    suspend fun putPage(uid: String, p: JSONObject) {
        p.put("ts", max(System.currentTimeMillis(), p.optLong("ts", 0) + 1)); val j = fit(p); val id = p.getString("id")
        PageWrite.side { store(id, j) }
    }
    /** the one place a page is written: what was read ahead of it is old from now on */
    fun store(id: String, j: String) { NoteBox.putPage(id, j); synchronized(ahead) { gen++; ahead.remove(id) } }

    /** Changes a page that is not open: takes things away or swaps them, everything else stays as it is. */
    suspend fun commit(uid: String, pid: String, base: JSONObject, added: List<JSONObject>, removed: Set<String>, updated: Map<String, JSONObject> = emptyMap()) {
        PageWrite.side {
            val pg = JSONObject(NoteBox.page(pid) ?: return@side)
            val old = pg.optJSONArray("o") ?: JSONArray(); val have = HashSet<String>(); val out = JSONArray()
            for (i in 0 until old.length()) { val o = old.optJSONObject(i) ?: continue; val id = o.optString("id"); if (removed.contains(id)) continue; have.add(id); out.put(updated[id] ?: o) }
            for (a in added) { val id = a.optString("id"); if (!have.contains(id) && !removed.contains(id)) { have.add(id); out.put(a) } }
            pg.put("o", out); pg.put("ts", max(System.currentTimeMillis(), pg.optLong("ts", 0) + 1)); store(pid, fit(pg))
        }
    }

    fun newPage(noteId: String, landscape: Boolean = true): JSONObject = JSONObject().apply {
        put("id", newId()); put("n", noteId); put("ts", 0); put("bg", "#000000"); put("tp", "g"); put("sp", 24); put("rw", 8); put("cl", 6)
        put("w", if (landscape) 794 else 559); put("h", if (landscape) 559 else 794); put("o", JSONArray())
    }

    class NbOpts(val name: String = "", val size: String = "A5", val land: Boolean = true, val bg: String = "#000000", val tp: String = "g", val sp: Int = 24, val rw: Int = 8, val cl: Int = 6, val fl: Int = 0, val sc: String = "v", val count: Int = 1, val canvas: Boolean = false, val doc: Boolean = false, val online: Boolean = false)
    val SZ = mapOf("A4" to (794 to 1123), "A5" to (559 to 794), "A3" to (1123 to 1587), "A2" to (1587 to 2245), "Letter" to (816 to 1056), "Slide 16:9" to (1280 to 720))

    suspend fun createNotebook(uid: String, parent: String, o: NbOpts): JSONObject {
        val id = newId(); val inf = o.size == "Infinite canvas"
        val ids = JSONArray()
        val n = o.count.coerceIn(1, 50).let { if (inf) 1 else it }
        for (i in 0 until n) {
            val pg = JSONObject().apply {
                put("id", newId()); put("n", id); put("ts", 0); put("bg", o.bg); put("tp", o.tp); put("sp", o.sp); put("rw", o.rw); put("cl", o.cl)
                if (inf) { put("w", 0); put("h", 0) } else { val (a, b) = SZ[o.size] ?: (559 to 794); val lo = minOf(a, b); val hi = maxOf(a, b); put("w", if (o.land) hi else lo); put("h", if (o.land) lo else hi) }
                if (o.doc && !inf) put("mg", 1)
                put("o", JSONArray())
            }
            putPage(uid, pg); ids.put(pg.getString("id"))
        }
        val node = JSONObject().apply {
            put("id", id); put("p", parent); put("k", "n"); put("name", o.name.ifBlank { "Untitled" }); put("c", System.currentTimeMillis()); put("ts", 0)
            put("inf", inf); put("cv", if (o.canvas) 1 else 0); if (o.doc && !inf) put("doc", 1); put("sc", if (inf) "" else o.sc); put("fl", if (inf) 0 else o.fl); put("pg", ids); put("th", "")
        }
        putNode(uid, node); return node
    }

    /** Move a note or folder (and what is inside it) to the recycle bin, like the website: they stay in the same collection with a "bin" time. */
    suspend fun trash(uid: String, all: List<JSONObject>, root: JSONObject) {
        val ids = HashSet<String>(); fun walk(id: String) { ids.add(id); all.filter { it.optString("p") == id }.forEach { walk(it.optString("id")) } }
        walk(root.optString("id")); val t = System.currentTimeMillis()
        for (x in all.filter { ids.contains(it.optString("id")) }) { x.put("bin", t); x.put("bg", root.optString("id")); x.remove("live"); x.remove("lexp"); putNode(uid, x) }
    }
    suspend fun restore(uid: String, bin: List<JSONObject>, rid: String) {
        val grp = bin.filter { it.optString("bg") == rid || it.optString("id") == rid }
        val root = grp.firstOrNull { it.optString("id") == rid } ?: return
        for (x in grp) { x.remove("bin"); x.remove("bg") }
        val p = root.optString("p"); if (p.isNotEmpty() && grp.none { it.optString("id") == p }) { /* parent may be gone: checked by caller */ }
        for (x in grp) putNode(uid, x)
    }
    suspend fun purge(uid: String, items: List<JSONObject>) {
        for (x in items) { for (i in 0 until (x.optJSONArray("pg")?.length() ?: 0)) try { deletePageDoc(uid, x.getJSONArray("pg").optString(i)) } catch (e: Exception) { }; deleteNodeDoc(uid, x.optString("id")) }
    }

    suspend fun createFolder(uid: String, parent: String, name: String, color: String = "") {
        val n = JSONObject().apply { put("id", newId()); put("p", parent); put("k", "f"); put("name", name.ifBlank { "Folder" }); put("c", System.currentTimeMillis()); put("ts", 0); if (color.isNotEmpty()) put("fc", color) }
        putNode(uid, n)
    }

    /** a new empty page with the same paper (size, colour, template, spacing, table, margin) as [src], put right after page [after] */
    suspend fun addPageLike(uid: String, node: JSONObject, src: JSONObject, after: Int): String {
        val pg = JSONObject().apply { put("id", newId()); put("n", node.getString("id")); put("ts", 0); listOf("bg", "tp", "sp", "rw", "cl", "w", "h", "mg").forEach { k -> if (src.has(k)) put(k, src.get(k)) }; put("o", JSONArray()) }
        putPage(uid, pg)
        val old = node.optJSONArray("pg") ?: JSONArray(); val list = (0 until old.length()).map { old.optString(it) }.toMutableList()
        list.add((after + 1).coerceIn(0, list.size), pg.getString("id")); node.put("pg", JSONArray(list)); putNode(uid, node)
        return pg.getString("id")
    }
    suspend fun addPage(uid: String, node: JSONObject): JSONObject {
        val pg = newPage(node.getString("id")); putPage(uid, pg)
        val arr = node.optJSONArray("pg") ?: JSONArray(); arr.put(pg.getString("id")); node.put("pg", arr); putNode(uid, node)
        return pg
    }

    /** How much the writing and the photos take (the saved text of every page). */
    suspend fun pagesSnapshot(uid: String): List<Pair<String, String>> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { NoteBox.pages() }
    suspend fun usage(uid: String): Pair<Long, Long> {
        var w = 0L; var ph = 0L
        for ((_, j) in pagesSnapshot(uid)) {
            var pic = 0L
            try { val o = JSONObject(j).optJSONArray("o"); if (o != null) for (k in 0 until o.length()) { val x = o.optJSONObject(k) ?: continue; if (x.optString("t") == "img") pic += x.optString("d").length } } catch (e: Exception) { }
            ph += pic; w += j.length - pic
        }
        return w to ph
    }
    fun bytes(n: Long): String = when { n < 1024 -> "$n B"; n < 1024 * 1024 -> "%.1f KB".format(n / 1024.0); n < 1024L * 1024 * 1024 -> "%.1f MB".format(n / 1048576.0); else -> "%.2f GB".format(n / 1073741824.0) }

    /** A separate copy: new note, new pages. */
    /** website dupNode(): a note gets " copy"; a folder is copied with everything inside it */
    suspend fun duplicate(uid: String, all: List<JSONObject>, n: JSONObject) {
        val root = n.optString("id")
        val ids = mutableListOf(root)
        if (n.optString("k") == "f") { var i = 0; while (i < ids.size) { val cur = ids[i]; all.filter { it.optString("p") == cur && !isBin(it) }.forEach { ids.add(it.optString("id")) }; i++ } }
        val map = ids.associateWith { newId() }
        for (id in ids) {
            val x = all.firstOrNull { it.optString("id") == id } ?: continue
            val c = JSONObject(x.toString()); c.put("id", map[id]); c.put("p", if (id == root) n.optString("p") else (map[x.optString("p")] ?: x.optString("p")))
            if (id == root) c.put("name", n.optString("name") + " copy")
            c.put("c", System.currentTimeMillis()); c.put("ts", 0)
            listOf("bin", "bg").forEach { c.remove(it) }
            if (c.optString("k") == "n") {
                val ids2 = JSONArray(); val src = x.optJSONArray("pg") ?: JSONArray()
                for (i in 0 until src.length()) { val pg = JSONObject((loadPage(uid, src.optString(i)) ?: continue).toString()); pg.put("id", newId()); pg.put("n", c.getString("id")); pg.put("ts", 0); pg.remove("lv"); putPage(uid, pg); ids2.put(pg.getString("id")) }
                c.put("pg", ids2)
            }
            putNode(uid, c)
        }
    }

    /** website pageDlg "Create new pages": [count] pages with the chosen paper, put right after page [after]. Returns the new ids in order. */
    suspend fun addPages(uid: String, node: JSONObject, o: NbOpts, after: Int): List<String> {
        val made = ArrayList<String>(); val nid = node.getString("id")
        for (i in 0 until o.count.coerceIn(1, 50)) {
            val pg = JSONObject().apply {
                put("id", newId()); put("n", nid); put("ts", 0); put("bg", o.bg); put("tp", o.tp); put("sp", o.sp); put("rw", o.rw); put("cl", o.cl)
                val (a, b) = SZ[o.size] ?: (559 to 794); val lo = minOf(a, b); val hi = maxOf(a, b); put("w", if (o.land) hi else lo); put("h", if (o.land) lo else hi)
                if (node.optInt("doc") == 1) put("mg", 1)
                put("o", JSONArray())
            }
            putPage(uid, pg); made.add(pg.getString("id"))
        }
        val old = node.optJSONArray("pg") ?: JSONArray(); val list = (0 until old.length()).map { old.optString(it) }.toMutableList()
        list.addAll((after + 1).coerceIn(0, list.size), made)
        node.put("pg", JSONArray(list)); putNode(uid, node)
        return made
    }

    /** website overview() thumbnails: a 160 x 110 picture (drawn at [k]x), the stage colour behind, the page fitted into 150 x 100 */
    fun pageThumb(page: JSONObject, stage: Int, k: Float = 2f): android.graphics.Bitmap {
        val W = (160 * k).toInt(); val H = (110 * k).toInt()
        val bmp = android.graphics.Bitmap.createBitmap(W, H, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(bmp)
        c.drawColor(stage); InkImages.ready(page.optJSONArray("o"))
        try {
            val bg = InkDraw.col(page.optString("bg"), android.graphics.Color.BLACK)
            var pw = page.optDouble("w", 0.0).toFloat(); var ph = page.optDouble("h", 0.0).toFloat(); var ox = 0f; var oy = 0f
            val objs = page.optJSONArray("o")
            if (pw <= 0f || ph <= 0f) {
                var r: android.graphics.RectF? = null
                if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; val b = android.graphics.RectF(InkDraw.bounds(o)); if (r == null) r = b else r.union(b) }
                if (r == null) { pw = 800f; ph = 550f } else { ox = r.left - 20; oy = r.top - 20; pw = r.width() + 40; ph = r.height() + 40 }
            }
            val z = minOf(150f / pw, 100f / ph) * k
            c.translate((W - pw * z) / 2 - ox * z, (H - ph * z) / 2 - oy * z); c.scale(z, z)
            c.drawRect(ox, oy, ox + pw, oy + ph, android.graphics.Paint().apply { color = bg })
            InkDraw.template(c, page, bg, ox, oy, ox + pw, oy + ph, z)
            if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; InkDraw.drawObj(c, o, z) }
        } catch (e: Exception) { }
        return bmp
    }

    /** website renderPage(): the whole page at [scale] (kept under about [maxPx] pixels), for PDF and picture export */
    fun renderPage(page: JSONObject, scale: Float, maxPx: Float = 36e6f): android.graphics.Bitmap? {
        var pw = page.optDouble("w", 0.0).toFloat(); var ph = page.optDouble("h", 0.0).toFloat(); var ox = 0f; var oy = 0f
        val objs = page.optJSONArray("o")
        if (pw <= 0f || ph <= 0f) {
            var r: android.graphics.RectF? = null
            if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; val b = android.graphics.RectF(InkDraw.bounds(o)); if (r == null) r = b else r.union(b) }
            if (r == null) return null
            ox = r.left - 30; oy = r.top - 30; pw = r.width() + 60; ph = r.height() + 60
        }
        val sc = minOf(scale, kotlin.math.sqrt(maxPx / (pw * ph)))
        val bmp = android.graphics.Bitmap.createBitmap((pw * sc).toInt().coerceAtLeast(1), (ph * sc).toInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp); val bg = InkDraw.col(page.optString("bg"), android.graphics.Color.BLACK); c.drawColor(bg); InkImages.ready(objs)
        c.scale(sc, sc); c.translate(-ox, -oy)
        InkDraw.template(c, page, bg, ox, oy, ox + pw, oy + ph, sc)
        if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; InkDraw.drawObj(c, o, sc) }
        return bmp
    }

    /** The small picture shown on the note's card, same size as the website's. */
    fun thumbnail(page: JSONObject): String {
        return try {
            val W = 240; val H = 160
            val bmp = android.graphics.Bitmap.createBitmap(W, H, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(bmp)
            val bg = InkDraw.col(page.optString("bg"), android.graphics.Color.BLACK); c.drawColor(bg)
            var pw = page.optDouble("w", 0.0).toFloat(); var ph = page.optDouble("h", 0.0).toFloat(); var ox = 0f; var oy = 0f
            val objs = page.optJSONArray("o")
            if (pw <= 0f || ph <= 0f) {
                var r: android.graphics.RectF? = null
                if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; val b = android.graphics.RectF(InkDraw.bounds(o)); if (r == null) r = b else r.union(b) }
                if (r == null) { pw = 800f; ph = 533f } else { ox = r.left - 20; oy = r.top - 20; pw = r.width() + 40; ph = r.height() + 40 }
            }
            val z = minOf(228f / pw, 148f / ph, 1.5f)
            c.save(); c.translate((W - pw * z) / 2 - ox * z, (H - ph * z) / 2 - oy * z); c.scale(z, z)
            InkDraw.template(c, page, bg, ox, oy, ox + pw, oy + ph, z)
            if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; InkDraw.drawObj(c, o, z) }
            c.restore()
            val bo = java.io.ByteArrayOutputStream(); bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 60, bo)
            "data:image/jpeg;base64," + android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP)
        } catch (e: Exception) { "" }
    }
}

/** Turns a chosen photo into the small data picture the page keeps. Nothing is limited by default: the only cap is what one saved page can hold. */
object InkPhoto {
    fun prepare(ctx: android.content.Context, uri: android.net.Uri): Triple<String, Int, Int>? {
        val opt = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opt) }
        if (opt.outWidth <= 0) return null
        val userSide = InkSet.maxSide(ctx); var side = if (userSide > 0) userSide else 2400
        var q = InkSet.quality(ctx).coerceIn(40, 100)
        var sample = 1; while (maxOf(opt.outWidth, opt.outHeight) / sample > side * 2) sample *= 2
        val raw = ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        var out: String
        var w: Int; var h: Int
        while (true) {
            val k = minOf(1f, side.toFloat() / maxOf(raw.width, raw.height)); w = (raw.width * k).toInt().coerceAtLeast(1); h = (raw.height * k).toInt().coerceAtLeast(1)
            val bmp = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(raw, w, h, true) else raw
            val bo = java.io.ByteArrayOutputStream(); bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, bo)
            out = "data:image/jpeg;base64," + android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP)
            if (out.length < 600000 || side < 300) break
            if (q > 70) q -= 10 else side = (side * 0.8f).toInt()
        }
        return Triple(out, w, h)
    }
}

/** Draws a whole page as a picture of the given width (used by the curtain to show another note). */
object InkRender {
    fun page(page: JSONObject, width: Int): android.graphics.Bitmap {
        var pw = page.optDouble("w", 0.0).toFloat(); var ph = page.optDouble("h", 0.0).toFloat(); var ox = 0f; var oy = 0f
        val objs = page.optJSONArray("o")
        if (pw <= 0f || ph <= 0f) {
            var r: android.graphics.RectF? = null
            if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; val b = android.graphics.RectF(InkDraw.bounds(o)); if (r == null) r = b else r.union(b) }
            if (r == null) { pw = 800f; ph = 533f } else { ox = r.left - 20; oy = r.top - 20; pw = r.width() + 40; ph = r.height() + 40 }
        }
        val z = (width / pw).coerceAtMost(3f)
        val bw = (pw * z).toInt().coerceAtLeast(1); val bh = (ph * z).toInt().coerceIn(1, 4000)
        val bmp = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(bmp)
        val bg = InkDraw.col(page.optString("bg"), android.graphics.Color.BLACK); c.drawColor(bg); InkImages.ready(objs)
        c.save(); c.scale(z, z); c.translate(-ox, -oy)
        InkDraw.template(c, page, bg, ox, oy, ox + pw, oy + ph, z)
        if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; InkDraw.drawObj(c, o, z) }
        c.restore()
        return bmp
    }
}
