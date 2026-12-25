package app.seventeen

import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.util.IdentityHashMap
import kotlin.math.*

/** One Ink page: draws the same objects as the website and gives every tool the same behaviour. */
class InkView(ctx: Context) : View(ctx) {
    init { XlPaint.init(ctx); XlWs.on = InkSet.xws(ctx); XlWs.persist = { v -> InkSet.setXws(ctx, v) } }
    /** a mouse wheel or trackpad: inside the table it scrolls rows/columns when the sheet's scroll button is on, otherwise it moves the page (like the website) */
    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_SCROLL && e.isFromSource(android.view.InputDevice.SOURCE_CLASS_POINTER)) {
            val v = e.getAxisValue(MotionEvent.AXIS_VSCROLL); val hs = e.getAxisValue(MotionEvent.AXIS_HSCROLL)
            val xs = xl
            if (xs != null && xs.wheel(wx(e.x), wy(e.y), hs * 100f, -v * 100f, ((e.metaState and android.view.KeyEvent.META_SHIFT_ON) != 0))) { invalidate(); return true }
            if (!inf() || true) {
                val sh = ((e.metaState and android.view.KeyEvent.META_SHIFT_ON) != 0)
                val dxp = if (sh) -v * 70f * resources.displayMetrics.density / 2f else hs * 70f * resources.displayMetrics.density / 2f
                val dyp = if (sh) 0f else v * 70f * resources.displayMetrics.density / 2f
                vx += dxp; vy += dyp; clampView(); invalidate(); return true
            }
        }
        return super.onGenericMotionEvent(e)
    }
    lateinit var ts: ToolState
    var page: JSONObject? = null
        set(v) { val keep = keepView; keepView = false; val oldPg = field; field = v; if (this::ts.isInitialized) ts.wlGap = v?.optInt("sp", 32) ?: 32; slowPage = false; ov = null; xl = null; onXl?.invoke(null); swapHist(oldPg, v); sel.clear(); live = null; jsonCache.clear(); bbCache.clear(); excl.clear(); exclM = null; InkConn.lookup = { id -> findObj(id) }; cacheDirty = true; if (stackPages.isNotEmpty()) layoutStack(); if (keep) fitted = true else { fitted = false; fitPage() }; notifySel(); invalidate() }

    private var keepView = false

    // ---- all the pages of a note in one long scroll (the website's "Scroll down" and "Scroll sideways")
    var stackMode = ""
    var stackFill = false
    var stackCur = 0
    var stackPages: List<JSONObject?> = emptyList()
    var onSwitch: ((Int) -> Unit)? = null
    private val lay = ArrayList<FloatArray>()
    fun stackOn() = stackMode.isNotEmpty() && stackPages.size > 1 && !inf()
    fun setStack(mode: String, fill: Boolean, cur: Int, pages: List<JSONObject?>) {
        if (mode == stackMode && fill == stackFill && cur == stackCur && pages == stackPages && lay.size == pages.size) return
        val refit = mode != stackMode || fill != stackFill
        stackMode = mode; stackFill = fill; stackCur = cur; stackPages = pages; layoutStack(); cacheDirty = true
        if (refit) fitPage() // like the website: changing Paper edges or Scrolling fits the page again
        invalidate()
    }
    private fun spw(i: Int): Float = if (i == stackCur) pageW() else stackPages.getOrNull(i)?.optDouble("w", 0.0)?.toFloat()?.takeIf { it > 0 } ?: pageW()
    private fun sph(i: Int): Float = if (i == stackCur) pageH() else stackPages.getOrNull(i)?.optDouble("h", 0.0)?.toFloat()?.takeIf { it > 0 } ?: pageH()
    private fun layoutStack() {
        lay.clear(); val n = stackPages.size; if (n == 0) return
        val gp = if (stackFill) 0f else 48f
        var w2 = 0f; var h2 = 0f; for (i in 0 until n) { w2 = max(w2, spw(i)); h2 = max(h2, sph(i)) }
        var x = 0f; var y = 0f
        for (i in 0 until n) { if (stackMode == "v") { lay.add(floatArrayOf((w2 - spw(i)) / 2, y)); y += sph(i) + gp } else { lay.add(floatArrayOf(x, (h2 - sph(i)) / 2)); x += spw(i) + gp } }
    }
    private fun ox(j: Int) = (lay.getOrNull(j)?.get(0) ?: 0f) - (lay.getOrNull(stackCur)?.get(0) ?: 0f)
    private fun oy(j: Int) = (lay.getOrNull(j)?.get(1) ?: 0f) - (lay.getOrNull(stackCur)?.get(1) ?: 0f)
    /** the page closest to a spot (spot in the current page's units), like the website */
    private fun pageAt(x: Float, y: Float): Int {
        var best = stackCur; var bd = Float.MAX_VALUE
        for (i in stackPages.indices) { if (stackPages[i] == null && i != stackCur) continue
            val l = ox(i); val t = oy(i); val dx = max(max(l - x, 0f), x - l - spw(i)); val dy = max(max(t - y, 0f), y - t - sph(i)); val d = dx * dx + dy * dy; if (d < bd) { bd = d; best = i } }
        return best
    }
    private fun pickStackPage(sx: Float, sy: Float) { if (!stackOn()) return; val j = pageAt(wx(sx), wy(sy)); if (j != stackCur) onSwitch?.invoke(j) }
    private fun settleStack() { if (!stackOn()) return; val j = pageAt(wx(width / 2f), wy(height / 2f)); if (j != stackCur) onSwitch?.invoke(j) }
    /** move editing to another page of the stack without the picture jumping */
    fun switchTo(j: Int, p: JSONObject) {
        val dx = ox(j); val dy = oy(j)
        vx += dx * z; vy += dy * z
        stackCur = j; layoutStack(); keepView = true; page = p
    }

    // ---- callbacks to the screen
    var onAdded: ((JSONObject) -> Unit)? = null
    var onRemoved: ((List<JSONObject>) -> Unit)? = null
    var onUpdated: ((JSONObject) -> Unit)? = null
    var onLive: ((String, List<Float>, List<Float>, Boolean, JSONObject?) -> Unit)? = null
    var onEditText: ((JSONObject, Boolean) -> Unit)? = null
    /** Write on lines: the typed text ran past the last line (the rest goes on), or pushed other text off the page */
    var onFlowText: ((JSONObject, String) -> Unit)? = null
    var onCarryText: ((List<JSONObject>) -> Unit)? = null
    var onSelection: ((List<JSONObject>, RectF?) -> Unit)? = null
    var onToast: ((String) -> Unit)? = null
    var onZoom: ((Int) -> Unit)? = null
    var onToolSwitch: ((String) -> Unit)? = null
    var onStylus: (() -> Unit)? = null
    private var pbL = 0; private var prevTool = "pen"
    private var flashC = 0; private var flashT = 0L
    private fun flashDot(c: Int) { flashC = c; flashT = android.os.SystemClock.uptimeMillis(); invalidate() }
    private fun stylusAct(a: String) {
        val t = ts.tool
        fun usable(x: String) = if (x == "none" || x == "sel") "pen" else x
        when (a) {
            "tog" -> { if (t == "er") ts.tool = if (prevTool != "er") prevTool else "pen" else { prevTool = usable(t); ts.tool = "er" }
                ts.change(); invalidate(); onToast?.invoke(if (ts.tool == "er") "Eraser" else when (ts.tool) { "hl" -> "Highlighter"; "lz" -> "Laser pointer"; "sh" -> "Shapes"; "tx" -> "Text"; "cn" -> "Connector"; "sel" -> "Select"; else -> "Pen" }) }
            "col" -> { if (t == "er" || t == "none" || t == "sel") ts.tool = if (ts.cfg(prevTool)?.c?.isNotEmpty() == true) prevTool else "pen"
                val cf = ts.cfg(ts.tool)?.takeIf { it.c.isNotEmpty() } ?: ts.pen
                val i = ts.pal.indexOf(cf.c); val c = ts.pal[(i + 1) % ts.pal.size]; cf.c = c; ts.change(); invalidate(); flashDot(col(c, Color.WHITE)) }
            "lz" -> { if (t == "lz") ts.tool = if (prevTool != "lz") prevTool else "pen" else { prevTool = usable(t); ts.tool = "lz" }; ts.change(); invalidate() }
            "undo" -> { if (undo()) onToast?.invoke("Undone") }
        }
    }
    private fun penBtn(e: MotionEvent) {
        val ty = e.getToolType(0); if (ty != MotionEvent.TOOL_TYPE_STYLUS) return
        val b = e.buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY)
        val rise = b and pbL.inv(); pbL = b
        if (rise == 0 || mode == Mode.INK || mode == Mode.ERASE) return
        if (rise and MotionEvent.BUTTON_STYLUS_PRIMARY != 0) stylusAct(ts.sbf)
        if (rise and MotionEvent.BUTTON_STYLUS_SECONDARY != 0) stylusAct(ts.sbb)
    }
    /** a voice marker or replay button was tapped */
    var onVoTap: ((JSONObject) -> Unit)? = null
    /** website badgeHit/aplStart: the round audio badge at the top-right of a thing that carries a recording */
    var onBadgeTap: ((JSONObject) -> Unit)? = null
    /** website followLink: a thing with a page or web link was tapped in Move mode (or tapped again while selected) */
    var onFollowLink: ((JSONObject) -> Unit)? = null
    var badgeOn: String = ""
    private var panLink: JSONObject? = null
    /** for replays: the pen or laser moved. phase 0 = down, 1 = move, 2 = up */
    var onLaser: ((Int, Float, Float) -> Unit)? = null
    var lastDown = 0L
    /** a note shared view-only: look and move around, change nothing */
    var readOnly = false
    // ---- the Excel tool: the open sheet and the way the screen hears about it
    var xl: XlState? = null
    var onXl: ((XlState?) -> Unit)? = null
    var onXlTick: (() -> Unit)? = null
    var clipGet: () -> String? = { null }
    var clipSet: (String) -> Unit = {}
    private val xlHost = object : XlHost {
        override fun snap() { pushHist() }
        override fun changed(o: JSONObject) { this@InkView.changed(o); onXlTick?.invoke() }
        override fun redraw() { invalidate(); onXlTick?.invoke() }
        override fun dirtyCache() { cacheDirty = true; invalidate() }
        override fun toast(s: String) { onToast?.invoke(s) }
        override fun pageW() = this@InkView.pageW(); override fun pageH() = this@InkView.pageH()
        override fun visible() = visibleRect(); override fun zoom() = z
        override fun clipGet() = this@InkView.clipGet(); override fun clipSet(s: String) = this@InkView.clipSet(s)
        override fun close() { closeSheet() }
    }
    fun openSheet(o: JSONObject) {
        closeSheet(); val st = XlState(o, xlHost); if (st.clamp()) changed(o)
        sel.clear(); xl = st
        // the bar covers the top of the screen: slide the page down so the sheet is not hidden under it
        val bh = (if (width / dp < 500) 130f else 100f) * dp; val sy = vy + o.optDouble("y").toFloat() * z
        if (sy < bh + 14 * dp) { vy += bh + 14 * dp - sy; clampView() }
        notifySel(); onXl?.invoke(st); cacheDirty = true; invalidate()
    }
    fun closeSheet() { val st = xl ?: return; if (st.ed != null) st.commit(null); xl = null; onXl?.invoke(null); cacheDirty = true; invalidate() }
    /** the toolbar button: close the open sheet, or open the sheet of this page, or make a new one */
    fun toggleSheet() {
        if (xl != null) { closeSheet(); return }
        val ex = list().lastOrNull { it.optString("t") == "xl" }
        if (ex != null) { openSheet(ex); return }
        val m = 24f; var x = m; var y = m; val w: Float; val h: Float
        if (!inf()) { w = max(200f, pageW() / 2 - m * 1.5f); h = max(160f, pageH() - m * 2) }
        else { x = -vx / z + m; y = -vy / z + m + 40 / zc; w = width / z / 2 - m * 1.5f; h = height / z - m * 3 - 60 / zc }
        val o = JSONObject().put("t", "xl").put("id", InkRepo.newId()).put("q", System.currentTimeMillis()).put("x", x.d()).put("y", y.d()).put("w", w.d()).put("h", h.d()).put("cells", JSONObject())
        addObject(o); openSheet(o)
    }
    private fun syncSheet() {
        val st = xl ?: return; val n = list().firstOrNull { it.optString("id") == st.id }
        if (n == null) { post { closeSheet() }; return }
        if (n !== st.o) st.o = n
    }
    fun viewState() = floatArrayOf(vx, vy, z)
    fun jsOf(o: JSONObject): String = js(o)
    // ---- Word-style table (More tools → Table)
    fun pageWidth(): Float = pageW()
    fun touchObj(o: JSONObject) { touch(o); cacheDirty = true; invalidate() }
    private val tbqTools = setOf("pen", "hl", "sh", "tx", "st")
    fun setTableEdit(cell: IntArray?) { val o = ts.tbEdit; if (cell == null) { Tbl.skipO = null } else if (o != null) { Tbl.skipO = o; Tbl.skipR0 = cell[0]; Tbl.skipC0 = cell[1] }; cacheDirty = true; invalidate() }
    fun removeObject(o: JSONObject) { pushHist(); setList(list().filter { it !== o }); onRemoved?.invoke(listOf(o)); cacheDirty = true; sel.remove(o); notifySel(); invalidate() }
    fun insertTable(R: Int, C: Int) {
        if (readOnly) return
        val mg = 24f; val avail = if (inf()) 560f else pageW() - 2 * mg
        val cwd = (avail / C).coerceIn(60f, 170f).roundToInt().toFloat(); val s = ts.txS.coerceIn(14f, 22f)
        val o = Tbl.make(R, C, cwd, s, inkC(ts.txC)); val w = o.optDouble("w").toFloat(); val h = o.optDouble("h").toFloat()
        var x = wx(width / 2f) - w / 2f; var y = wy(height * .3f)
        if (!inf()) { x = x.coerceIn(mg, max(mg, pageW() - mg - w)); y = y.coerceIn(mg, max(mg, pageH() - mg - h)) }
        o.put("x", x.roundToInt().toDouble()); o.put("y", y.roundToInt().toDouble())
        pushHist(); addObj(o); onAdded?.invoke(o); sel.clear(); sel.add(o); ts.tool = "sel"; ts.change(); onToolSwitch?.invoke("sel"); notifySel(); invalidate()
        ts.tbCell[0] = 0; ts.tbCell[1] = 0; onEditText?.invoke(o, false)
    }
    fun addObject(o: JSONObject) { pushHist(); addObj(o); onAdded?.invoke(o); invalidate() }
    fun changed(o: JSONObject) { touch(o); cacheDirty = true; onUpdated?.invoke(o); invalidate() }
    fun removeObjects(l: List<JSONObject>) { if (l.isEmpty()) return; pushHist(); val ids = l.map { it.optString("id") }.toSet(); setList(list().filter { it.optString("id") !in ids }); cacheDirty = true; onRemoved?.invoke(l); invalidate() }
    fun freeSpot(w: Float, x0: Float, y0: Float): FloatArray {
        val vs = list().filter { it.optString("t") == "vo" }; val g = Math.round(w * 1.3f); val rg = Math.round(w * 1.5f)
        for (r in 0 until 60) for (c in 0 until 14) {
            val x = x0 + c * g; val y = y0 + r * rg
            if (!inf() && (x > pageW() - w || y > pageH() - w)) continue
            if (vs.none { x < it.optDouble("x") + it.optDouble("w") + 4 && x + w + 4 > it.optDouble("x") && y < it.optDouble("y") + it.optDouble("h") + 4 && y + w + 4 > it.optDouble("y") }) return floatArrayOf(x, y)
        }
        return floatArrayOf(x0, y0)
    }
    /** where a new voice button goes: the first free place in the top-left of what you see */
    fun newMarkerSpot(): FloatArray {
        val vr = visibleRect(); val w = (38f / zc).coerceIn(30f, 90f); var x = vr.left + 16f / zc; var y = vr.top + 16f / zc
        if (!inf()) { x = x.coerceIn(0f, pageW() - w); y = y.coerceIn(0f, pageH() - w) }
        val f = freeSpot(w, x, y); return floatArrayOf(f[0], f[1], w)
    }

    // ---- view
    private var z = 1f; private var vx = 0f; private var vy = 0f; private var fitZ = 1f; private var fitted = false
    private val dp = ctx.resources.displayMetrics.density
    /** the website's view.z: zoom in CSS pixels. Sizes on screen (eraser, hit areas, handles, dashes, smoothing) are measured in these, z is in device pixels */
    private val zc get() = z / dp
    private var cache: Bitmap? = null
    private var gen = 0
    private var cacheDirty = true
        set(v) { field = v; if (v) gen++ }
    private var syN = -1
    /** "Play from here": redraws only when the playhead passes a stroke */
    fun syncStep(w: Double) {
        val a = arr(); var n = 0; var cur: JSONObject? = null; var cq = -1L
        for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; val q = o.optLong("q"); if (q == 0L || o.optString("t") == "vo") continue; if (q <= w) { n++; if (q > cq) { cq = q; cur = o } } }
        val cid = cur?.optString("id") ?: ""
        if (n != syN || cid != SyncPlayer.curId) { syN = n; SyncPlayer.curId = cid; cacheDirty = true; invalidate() }
    }
    fun syncOff() { syN = -1; cacheDirty = true; invalidate() }
    private var back: Bitmap? = null
    @Volatile private var rendering = false
    private val renderEx = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var cz = 1f; private var cvx = 0f; private var cvy = 0f
    private var gesturing = false
    // live drawing while the view moves: on unless this page has proved too heavy to paint inside a frame
    private var directOK = true; private var directUsed = false; private var slowPage = false; private var slowFrames = 0
    private var pz0 = 1f; private var pd0 = 1f; private var pwx = 0f; private var pwy = 0f
    private val handler = Handler(Looper.getMainLooper())

    // ---- history
    private val hist = ArrayList<LiveUndo.Snap>(); private val redo = ArrayList<LiveUndo.Snap>()
    private val jsonCache = IdentityHashMap<JSONObject, String>()
    private fun js(o: JSONObject): String = jsonCache.getOrPut(o) { o.toString() }
    fun touch(o: JSONObject) { jsonCache.remove(o); bbCache.remove(o); InkDraw.forget(o) }
    private fun snapshot(): List<String> = list().map { js(it) }
    /** the text of everything on the page; only what changed since the last time is written out again */
    fun pageTexts(): List<String> = snapshot()
    fun freshText(o: JSONObject) { jsonCache.remove(o) }
    /** every page keeps its own undo and redo list, so moving to another page of a document (or back) does not forget what could be undone */
    private val histBank = LinkedHashMap<String, Pair<List<LiveUndo.Snap>, List<LiveUndo.Snap>>>()
    private fun swapHist(old: JSONObject?, nw: JSONObject?) {
        val oid = old?.optString("id") ?: ""
        if (oid.isNotEmpty() && (hist.isNotEmpty() || redo.isNotEmpty())) { histBank.remove(oid); histBank[oid] = Pair(ArrayList(hist), ArrayList(redo)); while (histBank.size > 40) histBank.remove(histBank.keys.first()) }
        hist.clear(); redo.clear()
        val nid = nw?.optString("id") ?: ""
        if (nid.isNotEmpty()) histBank.remove(nid)?.let { hist.addAll(it.first); redo.addAll(it.second) }
    }
    fun pushHist() { hist.add(LiveUndo.snap(snapshot())); if (hist.size > 40) hist.removeAt(0); redo.clear() }
    private fun applySnapshot(js: List<String>) {
        // things that are the same as before keep their own object (and so their cached outline and size); only what really differs is read again.
        // Undo and redo used to read and rewrite every thing on the page, which is what made them slow on a full page.
        val cur = list(); val curByStr = HashMap<String, JSONObject>(cur.size * 2); val curById = HashMap<String, JSONObject>(cur.size * 2)
        for (o in cur) { curByStr.putIfAbsent(js(o), o); curById[o.optString("id")] = o }
        val used = java.util.Collections.newSetFromMap(IdentityHashMap<JSONObject, Boolean>())
        val nw = ArrayList<JSONObject>(js.size); val parsed = ArrayList<JSONObject>()
        for (t in js) { val keep = curByStr[t]; if (keep != null && used.add(keep)) nw.add(keep) else { val n = JSONObject(t); parsed.add(n); nw.add(n) } }
        val nIds = HashSet<String>(nw.size * 2); nw.forEach { nIds.add(it.optString("id")) }
        val gone = cur.filter { !nIds.contains(it.optString("id")) }
        val added = parsed.filter { !curById.containsKey(it.optString("id")) }
        val changed = parsed.filter { curById.containsKey(it.optString("id")) }
        val diff = gone + changed.mapNotNull { curById[it.optString("id")] }; val box = if (diff.isNotEmpty() || parsed.isNotEmpty()) screenBox(diff) else null
        val arr = JSONArray(); nw.forEach { arr.put(it) }; page?.put("o", arr)
        gone.forEach { touch(it) }; changed.forEach { n -> curById[n.optString("id")]?.let { touch(it) } }
        sel.clear(); notifySel()
        if (gone.isNotEmpty()) onRemoved?.invoke(gone)
        added.forEach { onAdded?.invoke(it) }
        changed.forEach { onUpdated?.invoke(it) }
        // only the place that changed is painted again (connectors follow other things, so a page with them is painted whole)
        if ((diff.isNotEmpty() || parsed.isNotEmpty()) && nw.none { it.optString("t") == "cn" } && diff.none { it.optString("t") == "cn" }) { val b2 = screenBox(parsed); if (box != null && b2 != null) box.union(b2); repaint(box ?: b2) } else cacheDirty = true
        invalidate()
    }
    // a step that changed nothing (for example a tap on a selected object) is skipped, so Undo always does something visible
    // what friends did meanwhile (live sharing) stays as they left it
    private fun step(from: ArrayList<LiveUndo.Snap>, to: ArrayList<LiveUndo.Snap>): Boolean {
        val cur = snapshot(); val pid = page?.optString("id") ?: ""
        while (from.isNotEmpty()) { val s = LiveUndo.fix(pid, from[from.size - 1]); from[from.size - 1] = s; if (s.l == cur) from.removeAt(from.size - 1) else break }
        if (from.isEmpty()) return false; to.add(LiveUndo.snap(cur)); val was = if (onOrder != null) list().map { it.optString("id") } else null
        applySnapshot(from.removeAt(from.size - 1).l); if (was != null) onOrder?.invoke(was); return true
    }
    /** undo put things back: the order they were in before */
    var onOrder: ((List<String>) -> Unit)? = null
    fun undo(): Boolean = step(hist, redo)
    fun redoLast(): Boolean = step(redo, hist)
    fun canUndo() = hist.isNotEmpty(); fun canRedo() = redo.isNotEmpty()
    fun undoLast() = undo()

    // ---- objects
    private fun arr(): JSONArray { val p = page ?: return JSONArray(); var a = p.optJSONArray("o"); if (a == null) { a = JSONArray(); p.put("o", a) }; return a }
    fun list(): List<JSONObject> { val a = arr(); val out = ArrayList<JSONObject>(a.length()); for (i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(it) }; return out }
    private fun setList(l: List<JSONObject>) { val a = JSONArray(); l.forEach { a.put(it) }; page?.put("o", a) }
    private fun findObj(id: String): JSONObject? { val a = arr(); for (i in 0 until a.length()) { val o = a.optJSONObject(i); if (o != null && o.optString("id") == id) return o }; return null }
    private fun addObj(o: JSONObject) { arr().put(o); cacheDirty = true }
    private fun r1(f: Float): Float = Math.round(f * 100f) / 100f // website r1: two decimals (one decimal made the edges of a line step and wobble)
    private fun col(s: String?, d: Int = Color.WHITE) = InkDraw.col(s, d)
    private fun pageW() = page?.optDouble("w", 0.0)?.toFloat() ?: 0f
    private fun pageH() = page?.optDouble("h", 0.0)?.toFloat() ?: 0f
    private fun inf() = pageW() <= 0f || pageH() <= 0f
    private fun stageCol(): Int = IT.stageFor(col(page?.optString("bg") ?: "", Color.BLACK), !inf() && !stackFill)
    private fun cl2(x: Float, y: Float): FloatArray = if (inf()) floatArrayOf(x, y) else floatArrayOf(x.coerceIn(0f, pageW()), y.coerceIn(0f, pageH()))
    private fun wx(x: Float) = (x - vx) / z
    private fun wy(y: Float) = (y - vy) / z

    // ---- zoom and pan
    // website mgn(): max(12, min(56, round(width * 0.05))) CSS pixels
    private val mg get() = if (stackFill && !inf()) 0f else max(12f, min(56f, Math.round(width / dp * 0.05f).toFloat())) * dp
    private fun minZ(): Float {
        if (inf()) return .02f
        if (stackOn()) { val mgs = if (stackFill) 0f else mg; var w2 = 0f; var h2 = 0f; for (i in stackPages.indices) { w2 = max(w2, spw(i)); h2 = max(h2, sph(i)) }; return max(.02f, if (stackMode == "v") (width - 2 * mgs) / w2 else (height - 2 * mgs) / h2) }
        // website minZ(): never smaller than the whole page fitting inside the margins (no margins with Fill the screen)
        val W = width.toFloat(); val H = height.toFloat(); if (W <= 0f || H <= 0f) return fitZ
        // a single page of a scrolling document (vertical / horizontal) locks to the page width (or height) the same as with several pages, like the website
        if (stackMode == "v" && !stackFill) return max(.02f, (W - 2 * mg) / pageW())
        if (stackMode == "h" && !stackFill) return max(.02f, (H - 2 * mg) / pageH())
        return max(.02f, min((W - 2 * mg) / pageW(), (H - 2 * mg) / pageH()))
    }
    var extraZoom = false
    // ---- keyboard shortcuts (InkKeys); the open note's view answers them
    private val keyHook: (String) -> Boolean = { a -> keyAct(a) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); InkKeys.onAction = keyHook; InkKeys.onToast = { m -> onToast?.invoke(m) }; InkImages.views.add(picHook) }
    /** a photo arrived: paint the page again, but never in the middle of a stroke */
    private val picHook: () -> Unit = { picsIn() }
    private fun picsIn() { if (live != null) { removeCallbacks(picLater); postDelayed(picLater, 250) } else { cacheDirty = true; invalidate() } }
    private val picLater = Runnable { picsIn() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); InkImages.views.remove(picHook); removeCallbacks(picLater); if (InkKeys.onAction === keyHook) { InkKeys.onAction = null; InkKeys.onToast = null } }
    fun keyAct(a: String): Boolean {
        if (!this::ts.isInitialized) return false
        fun tool(t: String) { if (t != "sel") sel.clear(); ts.tool = t; ts.change(); onToolSwitch?.invoke(t); notifySel(); invalidate() }
        when (a) {
            "pen", "hl", "er", "lz", "tx", "sel" -> { if (readOnly) return false; tool(a) }
            "rect", "ell" -> { if (readOnly) return false; ts.shK = a; tool("sh") }
            "arw" -> { if (readOnly) return false; ts.cnAr = 1; tool("cn") }
            "xl" -> { if (readOnly) return false; toggleSheet() }
            "calc" -> ts.calcOpen = !ts.calcOpen
            "prev" -> onSwitch?.invoke(stackCur - 1)
            "next" -> onSwitch?.invoke(stackCur + 1)
            "mm" -> onToast?.invoke("The mind map opens from your library.")
            "bul", "num", "chk" -> {
                if (readOnly) return false
                if (!ts.isDoc) { onToast?.invoke("Lists are for documents."); return true }
                val t = sel.filter { it.optString("t") == "tx" }
                if (t.isEmpty()) { onToast?.invoke("Tap into some text first, or select text, to make it a list."); return true }
                pushHist(); val k = if (a == "bul") 'b' else if (a == "num") 'n' else 'c'
                t.forEach { o -> o.put("tx", Lst.boxList(o.optString("tx"), k)); InkDraw.measureText(o); touch(o); onUpdated?.invoke(o); try { val car = wlPushEdit(o); if (car.isNotEmpty()) onCarryText?.invoke(car) } catch (e: Exception) { } }
                cacheDirty = true; notifySel(); invalidate()
            }
            else -> return false
        }
        return true
    }
    fun applyZoomCap() { if (width > 0 && z > maxZ() + .001f) zoomAt(width / 2f, height / 2f, maxZ()) else if (width > 0 && !inf() && !viewLocked && z < minZ() - .001f) fitPage() }
    private fun maxZ(): Float = (if (extraZoom) 16f else 7.5f) * dp
    fun fitPage() {
        val p = page ?: return
        if (width == 0 || height == 0) return
        val W = width.toFloat(); val H = height.toFloat()
        if (inf()) { fitZ = 1f; z = 1f; vx = 60f; vy = 60f }
        else if (stackOn()) {
            val mgs = if (stackFill) 0f else mg
            if (stackMode == "v") { z = if (stackFill) W / pageW() else min(1.5f, (W - 2 * mgs) / pageW()); vx = (W - pageW() * z) / 2; vy = mgs }
            else { z = if (stackFill) H / pageH() else min(1.5f, (H - 2 * mgs) / pageH()); vx = mgs; vy = (H - pageH() * z) / 2 }
            fitZ = z; clampView()
        } else if (stackFill) { z = max(W / pageW(), H / pageH()); fitZ = z; vx = (W - pageW() * z) / 2; vy = 0f; clampView() }
        else if (stackMode == "v") { z = min(1.5f, (W - 2 * mg) / pageW()); fitZ = z; vx = (W - pageW() * z) / 2; vy = mg; clampView() }
        else if (stackMode == "h") { z = min(1.5f, (H - 2 * mg) / pageH()); fitZ = z; vx = mg; vy = (H - pageH() * z) / 2; clampView() }
        else { fitZ = min((W - 2 * mg) / pageW(), (H - 2 * mg) / pageH()); z = fitZ; vx = (W - pageW() * z) / 2; vy = (H - pageH() * z) / 2 }
        fitted = true; cacheDirty = true; zoomLabel(); notifySel()
    }
    private fun clampView() {
        if (inf()) return
        val W = width.toFloat(); val H = height.toFloat()
        if (stackOn()) {
            val mgs = if (stackFill) 0f else mg
            var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
            for (i in stackPages.indices) { x0 = min(x0, ox(i)); y0 = min(y0, oy(i)); x1 = max(x1, ox(i) + spw(i)); y1 = max(y1, oy(i) + sph(i)) }
            fun cs(v: Float, len: Float, a: Float, b: Float): Float { val sz = (b - a) * z; return if (sz <= len - 2 * mgs) (len - sz) / 2 - a * z else min(mgs - a * z, max(len - mgs - b * z, v)) }
            vx = cs(vx, W, x0, x1); vy = cs(vy, H, y0, y1); return
        }
        fun cl(v: Float, len: Float, size: Float): Float { val sz = size * z; return if (sz <= len - 2 * mg) (len - sz) / 2 else min(mg, max(len - mg - sz, v)) }
        vx = cl(vx, W, pageW()); vy = cl(vy, H, pageH())
    }
    private fun zoomLabel() { onZoom?.invoke((z / dp * 100).roundToInt()) }
    var viewLocked = false
    var wpRects: List<RectF> = emptyList()
        set(v) { field = v; cacheDirty = true; invalidate() }
    private val wpPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; color = android.graphics.Color.parseColor("#B196FF") }
    fun visibleRect(): RectF = RectF(-vx / z, -vy / z, (width - vx) / z, (height - vy) / z)
    fun fitRect(x: Float, y: Float, w: Float, h: Float) {
        val W = width.toFloat(); val H = height.toFloat(); val nz = min((W - 60f) / max(w, 1f), (H - 60f) / max(h, 1f)).coerceIn(minZ(), maxZ())
        z = nz; vx = W / 2 - (x + w / 2) * nz; vy = H / 2 - (y + h / 2) * nz; clampView(); zoomLabel(); cacheDirty = true; notifySel(); invalidate()
    }
    private val hid = HashSet<String>()
    fun setHidden(s: Collection<String>) { hid.clear(); hid.addAll(s.map { it.lowercase() }); cacheDirty = true; invalidate() }
    fun usedColours(): List<String> = list().mapNotNull { it.optString("c").ifEmpty { null }?.lowercase() }.distinct()
    private fun zoomAt(cx: Float, cy: Float, nz0: Float) {
        if (viewLocked) return
        val nz = nz0.coerceIn(minZ(), maxZ()); vx = cx - (cx - vx) * nz / z; vy = cy - (cy - vy) * nz / z; z = nz; clampView(); zoomLabel(); cacheDirty = true; notifySel(); invalidate()
    }
    fun zoomStep(f: Float) = zoomAt(width / 2f, height / 2f, z * f)
    fun refit() { fitPage(); invalidate() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { cache = null; back = null; cacheDirty = true; fitPage() }

    // ---- selection
    val sel = ArrayList<JSONObject>()
    private var marquee: RectF? = null
    /** Text tool: the area being dragged out, and the text box being typed in (not drawn by the page while the editor shows it) */
    private var txBox: RectF? = null
    var editingObj: JSONObject? = null
    val viewRevS = androidx.compose.runtime.mutableIntStateOf(0)
    fun scrX(x: Float) = x * z + vx
    fun scrY(y: Float) = y * z + vy
    fun zoomNow() = z
    /** a new, empty text box. With "Write on lines" on, it snaps to the page's ruled line and takes the size that fits the line gap. */
    fun mkText(x: Float, y: Float, fw: Float): JSONObject {
        val o = JSONObject().put("t", "tx").put("q", System.currentTimeMillis()).put("id", InkRepo.newId()).put("x", x.d()).put("y", y.d()).put("w", if (fw > 0f) fw.d() else 10.0).put("h", ts.txS * 1.3).put("tx", "").put("c", inkC(ts.txC)).put("s", ts.txS.d()).put("b", if (ts.txB) 1 else 0).put("i", if (ts.txI) 1 else 0).put("u", if (ts.txU) 1 else 0)
        if (fw > 0f) o.put("fw", fw.d())
        if (ts.wl) InkDraw.wlInit(o, x, y, fw, page, ts.wlSize(page?.optInt("sp", 32) ?: 32))
        if (ts.hdn > 0) { InkDraw.hdSet(o, ts.hdn); ts.hdn = 0 }
        return o
    }
    /** Write on lines: how many rows fit between the text's first ruled line and the last ruled line of the page */
    fun wlRows(o: JSONObject): Int { val pg = page ?: return Int.MAX_VALUE; if (pg.optDouble("w", 0.0) <= 0 || !o.has("wl")) return Int.MAX_VALUE; val g = o.optInt("g", 32); return Math.floor(((InkDraw.wlBot(pg, g) - o.optDouble("wl").toFloat()) / InkDraw.lineH(o) + 1e-4f).toDouble()).toInt() + 1 }
    /** the text being typed grew: push the text under it down; returns what no longer fits on this page */
    fun wlPushEdit(o: JSONObject): List<JSONObject> {
        val pg = page ?: return emptyList()
        val all = list(); val objs = all.toMutableList(); val changed = ArrayList<JSONObject>()
        val car = InkDraw.wlPush(objs, listOf(o), pg, o, changed)
        if (changed.isEmpty() && car.isEmpty()) return car
        val gone = all.filter { a -> objs.none { it === a } }
        if (gone.isNotEmpty()) { setList(objs); onRemoved?.invoke(gone) }
        changed.filter { c -> gone.none { it === c } }.forEach { touch(it); onUpdated?.invoke(it) }
        cacheDirty = true; invalidate()
        return car
    }
    /** Headings panel: rename a heading on this page */
    fun renameText(id: String, tx: String) { val o = list().firstOrNull { it.optString("id") == id } ?: return; pushHist(); o.put("tx", tx); InkDraw.measureText(o); touch(o); onUpdated?.invoke(o); cacheDirty = true; invalidate() }
    fun beginEdit(o: JSONObject, on: Boolean) { editingObj = if (on) o else null; cacheDirty = true; invalidate() }
    private fun notifySel() { viewRevS.intValue++; onSelection?.invoke(sel.toList(), selScreenRect()); if (xl != null) onXlTick?.invoke() }
    /** website aplPos(): where the small audio player sits for a thing, in screen pixels (x, y, 1 if it is a voice marker) */
    fun aplAnchor(id: String): FloatArray? {
        val o = list().firstOrNull { it.optString("id") == id } ?: return null
        val b = InkDraw.boundsR(o); val isM = o.optString("t") == "vo"
        val wx = if (isM) b.centerX() else b.right; val wy = if (isM) b.bottom else b.top - 16f / z + 13f
        return floatArrayOf(wx * z + vx, wy * z + vy, if (isM) 1f else 0f)
    }
    fun selScreenRect(): RectF? { if (sel.isEmpty()) return null; val b = selBB(); return RectF(b.left * z + vx, b.top * z + vy, b.right * z + vx, b.bottom * z + vy) }
    private fun selBB(): RectF { val r = RectF(InkDraw.boundsR(sel[0])); for (i in 1 until sel.size) r.union(InkDraw.boundsR(sel[i])); return r }
    fun clearSelection() { if (sel.isNotEmpty()) { sel.clear(); notifySel(); invalidate() } }
    fun setSelection(l: List<JSONObject>) { sel.clear(); sel.addAll(l); notifySel(); invalidate() }

    // ---- rendering
    private fun renderCache() {
        val w = width; val h = height
        if (w <= 0 || h <= 0) return
        var b = cache
        if (b == null || b.width != w || b.height != h) { b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); cache = b }
        renderInto(b!!, z, vx, vy)
        cz = z; cvx = vx; cvy = vy; cacheDirty = false; directUsed = false
    }

    /** While the view is moving, a fresh picture is painted in the background and swapped in; the old one is only stretched in the meantime. */
    private fun kickRender() {
        if (rendering) return
        val w = width; val h = height
        if (w <= 0 || h <= 0 || page == null) return
        var b = back
        if (b == null || b.width != w || b.height != h) { b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); back = b }
        rendering = true
        val g = gen; val rz = z; val rx = vx; val ry = vy; val bb = b!!
        renderEx.execute {
            var ok = true
            try { renderInto(bb, rz, rx, ry) } catch (e: Throwable) { ok = false }
            post {
                rendering = false
                if (ok && g == gen && width == bb.width && height == bb.height) { val old = cache; cache = bb; back = old; cz = rz; cvx = rx; cvy = ry; cacheDirty = false }
                invalidate()
            }
        }
    }

    /** a finished stroke is painted straight onto the picture, so lifting the pen never repaints the page */
    private fun addObjFast(o: JSONObject) {
        arr().put(o)
        val b = cache
        if (b == null || cacheDirty || rendering || cz != z || cvx != vx || cvy != vy) { cacheDirty = true; return }
        if (o.optString("t") == "cn" || (hid.isNotEmpty() && hid.contains(o.optString("c").lowercase()))) { repaint(screenBox(listOf(o))); return }
        gen++
        val c = Canvas(b); c.save(); c.translate(cvx, cvy); c.scale(cz, cz)
        if (!inf()) c.clipRect(0f, 0f, pageW(), pageH())
        if (!(hid.isNotEmpty() && hid.contains(o.optString("c").lowercase()))) InkDraw.drawObj(c, o, cz, o === editingObj)
        c.restore()
    }

    private fun renderInto(b: Bitmap, z: Float, vx: Float, vy: Float) = drawScene(Canvas(b), b.width, b.height, z, vx, vy)

    /** the whole picture at one view. The website repaints this on every frame while you pinch or pan; so does the app, unless a page is too heavy for that */
    // a picture of the whole page (or page stack) at fit size: shown under the stretched picture when a heavy page is moved, so zooming out or panning never shows empty gaps
    private var ov: Bitmap? = null; private var ovS = 1f; private var ovX0 = 0f; private var ovY0 = 0f; private var ovBusy = false
    private fun worldBox(): RectF? {
        if (page == null || inf()) return null
        if (!stackOn()) return RectF(0f, 0f, pageW(), pageH())
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (i in stackPages.indices) { x0 = min(x0, ox(i)); y0 = min(y0, oy(i)); x1 = max(x1, ox(i) + spw(i)); y1 = max(y1, oy(i) + sph(i)) }
        return if (x1 > x0 && y1 > y0) RectF(x0, y0, x1, y1) else null
    }
    private fun buildOverview() {
        if (ovBusy || width <= 0 || height <= 0) return
        val b = worldBox() ?: run { ov = null; return }
        val s = min(min(width / b.width(), height / b.height()) * 1.5f, min(4096f / b.width(), 4096f / b.height()))
        val bw = max(1, (b.width() * s).toInt()); val bh = max(1, (b.height() * s).toInt())
        ovBusy = true; val g = gen
        renderEx.execute {
            var bm: Bitmap? = null
            try { bm = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888); drawScene(Canvas(bm), bw, bh, s, -b.left * s, -b.top * s) } catch (e: Throwable) { bm = null }
            post { ovBusy = false; if (bm != null) { ov = bm; ovS = s; ovX0 = b.left; ovY0 = b.top; invalidate() } }
        }
    }
    private fun drawOverview(canvas: Canvas) {
        val b = ov ?: return
        val m = Matrix(); m.postScale(z / ovS, z / ovS); m.postTranslate(ovX0 * z + vx, ovY0 * z + vy)
        canvas.drawBitmap(b, m, bmpPaint)
    }

    /** things being dragged right now: the picture underneath is drawn without them, and they are painted live on top */
    private val excl = java.util.Collections.newSetFromMap(IdentityHashMap<JSONObject, Boolean>())
    private var exclM: Matrix? = null // move / turn: the dragged things are drawn through this, their data is only changed when the finger lifts
    private val bbCache = IdentityHashMap<JSONObject, RectF>()
    /** the area an object paints, in page units, with room for its line width, arrow heads and shadow */
    private fun paintBox(o: JSONObject): RectF = bbCache.getOrPut(o) { val b = RectF(InkDraw.boundsR(o)); val w = o.optDouble("w", 0.0).toFloat(); val t = o.optString("t"); val pad = (if (t == "tx" || t == "img" || t == "st" || t == "vo" || t == "xl") 0f else w * 3f) + 22f; b.inset(-pad, -pad); b }
    /** repaint only [r] (screen pixels) of the picture, exactly as a full repaint would draw it there */
    private fun repaint(r: RectF?) {
        val b = cache
        if (r == null || b == null || cacheDirty || rendering || cz != z || cvx != vx || cvy != vy) { cacheDirty = true; return }
        val rr = RectF(r); rr.inset(-2f, -2f); if (!rr.intersect(0f, 0f, width.toFloat(), height.toFloat())) return
        rr.set(floor(rr.left), floor(rr.top), ceil(rr.right), ceil(rr.bottom))
        gen++
        drawScene(Canvas(b), b.width, b.height, z, vx, vy, rr)
    }
    private fun screenBox(l: Collection<JSONObject>): RectF? { var r: RectF? = null; for (o in l) { val q = paintBox(o); val s2 = RectF(q.left * z + vx, q.top * z + vy, q.right * z + vx, q.bottom * z + vy); if (r == null) r = s2 else r.union(s2) }; return r }

    private fun drawScene(c: Canvas, w: Int, h: Int, z: Float, vx: Float, vy: Float, region: RectF? = null) {
        val p = page
        if (region != null) { c.save(); c.clipRect(region) }
        try { drawScene0(c, w, h, z, vx, vy, region) } finally { if (region != null) c.restore() }
    }
    private fun drawScene0(c: Canvas, w: Int, h: Int, z: Float, vx: Float, vy: Float, region: RectF?) {
        val p = page
        c.save(); c.clipRect(0f, 0f, w.toFloat(), h.toFloat()); c.drawColor(stageCol()); c.restore()
        if (p == null) return
        c.save(); c.translate(vx, vy); c.scale(z, z)
        val bg = col(p.optString("bg"), Color.BLACK)
        val x0 = if (inf()) -vx / z else 0f; val y0 = if (inf()) -vy / z else 0f
        val x1 = if (inf()) (w - vx) / z else pageW(); val y1 = if (inf()) (h - vy) / z else pageH()
        InkDraw.fillP.color = bg; InkDraw.fillP.alpha = 255; c.drawRect(x0, y0, x1, y1, InkDraw.fillP)
        c.save(); c.clipRect(x0, y0, x1, y1)
        InkDraw.template(c, p, bg, x0, y0, x1, y1, z / dp) // the website draws grid lines 1 CSS pixel wide and picks levels in CSS pixels
        val vis = if (region != null) RectF((region.left - vx) / z, (region.top - vy) / z, (region.right - vx) / z, (region.bottom - vy) / z) else RectF(-vx / z, -vy / z, (w - vx) / z, (h - vy) / z)
        val oa = p.optJSONArray("o")
        if (oa != null) for (i in 0 until oa.length()) {
            val o = oa.optJSONObject(i) ?: continue
            if (excl.isNotEmpty() && excl.contains(o)) continue
            if (hid.isNotEmpty() && hid.contains(o.optString("c").lowercase())) continue
            if (rsvO.isNotEmpty() && rsvO.contains(o)) continue
            if (!RectF.intersects(paintBox(o), vis)) continue
            InkDraw.drawObj(c, o, z, o === editingObj)
        }
        if (wpRects.isNotEmpty()) { wpPaint.strokeWidth = 1.5f / zc; wpPaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(8f / zc, 6f / zc), 0f); for (r in wpRects) c.drawRect(r, wpPaint) }
        c.restore(); c.restore()
        if (stackOn()) for (j in stackPages.indices) {
            if (j == stackCur) continue
            val sx = vx + ox(j) * z; val sy = vy + oy(j) * z; val pw = spw(j); val ph = sph(j)
            if (sx > w || sy > h || sx + pw * z < 0 || sy + ph * z < 0) continue
            val q = stackPages[j]?.takeIf { it !== page } // never draw the page being edited a second time in another slot
            c.save(); c.translate(sx, sy); c.scale(z, z)
            if (q == null) { InkDraw.fillP.color = Color.argb(255, 26, 26, 31); InkDraw.fillP.alpha = 255; c.drawRect(0f, 0f, pw, ph, InkDraw.fillP) }
            else {
                val qbg = col(q.optString("bg"), Color.BLACK)
                InkDraw.fillP.color = qbg; InkDraw.fillP.alpha = 255; c.drawRect(0f, 0f, pw, ph, InkDraw.fillP)
                c.save(); c.clipRect(0f, 0f, pw, ph)
                InkDraw.template(c, q, qbg, 0f, 0f, pw, ph, z / dp)
                val vq = if (region != null) RectF((region.left - sx) / z, (region.top - sy) / z, (region.right - sx) / z, (region.bottom - sy) / z) else RectF(-sx / z, -sy / z, (w - sx) / z, (h - sy) / z)
                val arr = q.optJSONArray("o")
                if (arr != null) for (k in 0 until arr.length()) {
                    val o = arr.optJSONObject(k) ?: continue
                    if (hid.isNotEmpty() && hid.contains(o.optString("c").lowercase())) continue
                    val t = o.optString("t")
                    if (t == "s" || t == "line" || t == "rect" || t == "ell") { val bb = InkDraw.bounds(o); bb.inset(-(o.optDouble("w", 3.0).toFloat() + 2), -(o.optDouble("w", 3.0).toFloat() + 2)); if (!RectF.intersects(bb, vq)) continue }
                    InkDraw.drawObj(c, o, z, o === editingObj)
                }
                c.restore()
            }
            c.restore()
            if (!stackFill) { val e2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.argb(46, 255, 255, 255); strokeWidth = 1f }
            c.drawRect(sx, sy, sx + pw * z, sy + ph * z, e2) }
        }
        if (stackOn() && stackFill) { // website: with Fill the screen, a thin line and "PAGE n" mark where each page ends
            val ln = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.argb(115, 128, 128, 128); strokeWidth = 1f }
            val tx = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(217, 128, 128, 128); textSize = 11f * dp; typeface = Typeface.MONOSPACE }
            val wf = w.toFloat(); val hf = h.toFloat()
            for (j in stackPages.indices) {
                val sx = vx + ox(j) * z; val sy = vy + oy(j) * z; val pw = spw(j); val ph = sph(j)
                if (stackMode == "v") { val y = sy + ph * z; if (y in -2f..hf + 2f) c.drawLine(0f, y, wf, y, ln); if (sy + 18 * dp in 0f..hf) c.drawText("PAGE " + (j + 1), 12 * dp, sy + 18 * dp, tx) }
                else { val x = sx + pw * z; if (x in -2f..wf + 2f) c.drawLine(x, 0f, x, hf, ln); if (sx + 12 * dp in 0f..wf) c.drawText("PAGE " + (j + 1), sx + 12 * dp, 18 * dp, tx) }
            }
        }
        if (!inf() && !stackFill) { // thin edge so the page reads as a page against the stage
            val e = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.argb(46, 255, 255, 255); strokeWidth = 1f }
            c.drawRect(vx, vy, vx + pageW() * z, vy + pageH() * z, e)
        }
    }

    private val ovP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val ovF = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val acc = Color.parseColor("#B196FF")

    /** test builds only: a real two-finger pinch through the touch code (zoom in, hold, zoom out), for the frame-by-frame zoom check */
    var testMode = 0 // test builds: 0 = normal, 1 = the old way (for before/after films), 2 = the heavy-page way
    fun testPinch(steps: Int = 70) {
        val cx = width / 2f; val cy = height / 2f; val t0 = android.os.SystemClock.uptimeMillis()
        val props = Array(2) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        fun ev(t: Long, act: Int, gap: Float, n: Int = 2): MotionEvent {
            val co = Array(n) { i -> MotionEvent.PointerCoords().apply { x = cx + (if (i == 0) -gap / 2 else gap / 2); y = cy; pressure = 1f; size = 1f } }
            return MotionEvent.obtain(t0, t, act, n, props.copyOf(n).requireNoNulls(), co, 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
        }
        val g0 = width * 0.18f; val gIn = width * 0.62f; val gOut = width * 0.08f
        val plan = ArrayList<Pair<Long, () -> Unit>>()
        var t = 0L
        plan.add(t to { dispatchTouchEvent(ev(t0, MotionEvent.ACTION_DOWN, g0, 1)) })
        t += 16; val tPd = t; plan.add(t to { dispatchTouchEvent(ev(t0 + tPd, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), g0)) })
        for (i in 1..steps) { t += 16; val tt = t; val g = g0 + (gIn - g0) * i / steps; plan.add(t to { dispatchTouchEvent(ev(t0 + tt, MotionEvent.ACTION_MOVE, g)) }) }
        t += 400
        for (i in 1..steps * 2) { t += 16; val tt = t; val g = gIn + (gOut - gIn) * i / (steps * 2); plan.add(t to { dispatchTouchEvent(ev(t0 + tt, MotionEvent.ACTION_MOVE, g)) }) }
        t += 16; val tu = t; plan.add(t to { dispatchTouchEvent(ev(t0 + tu, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), gOut)) })
        t += 16; val tu2 = t; plan.add(t to { dispatchTouchEvent(ev(t0 + tu2, MotionEvent.ACTION_UP, gOut, 1)) })
        plan.forEach { (dt, f) -> postDelayed({ f() }, dt) }
    }

    // ---- Dark mode (Page settings → All pages): a light page shows dark on this screen; white ink is saved as black so prints stay black on white
    var darkNote = false
        set(v) { if (field != v) { field = v; dkSync() } }
    fun dkNow(): Boolean { val p = page ?: return false; if (!darkNote || inf()) return false; val c = InkDraw.col(p.optString("bg", "#000000"), Color.BLACK); return (.299 * Color.red(c) + .587 * Color.green(c) + .114 * Color.blue(c)) / 255 > .5 }
    private var dkLay = false
    fun dkSync() { val on = dkNow(); if (on != dkLay) { dkLay = on; setLayerType(if (on) LAYER_TYPE_HARDWARE else LAYER_TYPE_NONE, if (on) Dk.paint else null); cacheDirty = true; invalidate() } }
    fun dkC(c: String): String = if (dkNow()) Dk.flip(c) else c
    /** the colour new ink is saved in: see Dk.ink */
    fun inkC(c: String): String { val p = page ?: return dkC(c); return Dk.ink(c, p.optString("bg", "#000000"), dkNow()) }
    /** the text box being typed in shows the same way as the page */
    fun dkLayer(v: android.view.View) { val on = dkNow(); val want = if (on) LAYER_TYPE_HARDWARE else LAYER_TYPE_NONE; if (v.layerType != want) v.setLayerType(want, if (on) Dk.paint else null) }
    override fun onDraw(canvas: Canvas) {
        dkSync(); InkImages.inv = if (dkLay) Dk.paint else null
        try { onDraw2(canvas) } finally { InkImages.inv = null }
    }
    private fun onDraw2(canvas: Canvas) {
        syncSheet()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat()) // the page area only: never paint over the toolbar (the website's canvas is its own box)
        val moved = cz != z || cvx != vx || cvy != vy
        val liveDraw = testMode == 0 && gesturing && (mode == Mode.PINCH || mode == Mode.PAN) && directOK && !rendering && page != null
        if (liveDraw) {
            val t0 = System.nanoTime()
            canvas.save(); drawScene(canvas, width, height, z, vx, vy); canvas.restore()
            directUsed = true
            if (System.nanoTime() - t0 > 24_000_000L) { slowFrames++; if (slowFrames >= 2) { directOK = false; slowPage = true; buildOverview() } } else slowFrames = 0
        } else {
            if (cacheDirty || cache == null) renderCache()
            else if (moved) { if (directUsed && !gesturing && !rendering) renderCache() else kickRender() }
            cache?.let { b ->
                if (cz == z && cvx == vx && cvy == vy) canvas.drawBitmap(b, 0f, 0f, null)
                else { canvas.drawColor(stageCol()); if (testMode != 1) drawOverview(canvas); val k = z / cz; val m = Matrix(); m.postScale(k, k); m.postTranslate(vx - cvx * k, vy - cvy * k); canvas.drawBitmap(b, m, bmpPaint) }
            }
        }
        canvas.save(); canvas.translate(vx, vy); canvas.scale(z, z)
        if (!inf()) { canvas.clipRect(0f, 0f, pageW(), pageH()) }
        if (excl.isNotEmpty()) {
            val m = exclM; val oa = page?.optJSONArray("o")
            if (oa != null) for (i in 0 until oa.length()) { val o = oa.optJSONObject(i) ?: continue; if (!excl.contains(o)) continue
                if (hid.isNotEmpty() && hid.contains(o.optString("c").lowercase())) continue
                if (m != null && exclSel.contains(o)) { canvas.save(); canvas.concat(m); InkDraw.drawObj(canvas, o, z, o === editingObj); canvas.restore() } else InkDraw.drawObj(canvas, o, z, o === editingObj) }
        }
        drawRsv(canvas)
        drawLive(canvas)
        exclM.let { m -> if (m != null) { canvas.save(); canvas.concat(m); drawSelection(canvas); canvas.restore() } else drawSelection(canvas) }
        xl?.let { XlPaint.over(canvas, it, z, acc) }
        canvas.restore()
        // eraser ring and laser live in screen space
        val ep = erasePos
        if (ep != null && (mode == Mode.ERASE || (ts.tool == "er" && hoverShow))) {
            ovP.color = Color.argb(200, 255, 255, 255); ovP.strokeWidth = 1.5f * dp; ovP.alpha = 200; canvas.drawCircle(ep[0], ep[1], ts.er.w / 2f, ovP)
        }
        drawLaser(canvas)
        if (flashT != 0L) {
            val k = (android.os.SystemClock.uptimeMillis() - flashT) / 1100f
            if (k >= 1f) flashT = 0L else {
                val sc = if (k < .15f) .4f + .6f * (k / .15f) else 1f - (if (k > .75f) (k - .75f) / .25f * .1f else 0f)
                val al = if (k < .15f) k / .15f else if (k > .75f) 1f - (k - .75f) / .25f else 1f
                val cx = width / 2f; val cy = 84f * dp; val r = 23f * dp * sc
                ovF.color = Color.argb((al * 255).toInt(), 0, 0, 0); ovF.alpha = (al * 90).toInt(); canvas.drawCircle(cx, cy + 6f * dp, r + 3f * dp, ovF)
                ovF.color = Color.WHITE; ovF.alpha = (al * 255).toInt(); canvas.drawCircle(cx, cy, r + 3f * dp, ovF)
                ovF.color = flashC; ovF.alpha = (al * 255).toInt(); canvas.drawCircle(cx, cy, r, ovF)
                postInvalidateOnAnimation()
            }
        }
    }

    private fun drawLive(c: Canvas) {
        val lv = live
        if (lv != null && (lv.x.size >= 2 || cal != null)) {
            val snapO = snapObj
            if (snapO != null) { InkDraw.drawObj(c, snapO, z); return }
            val cs = cal
            if (cs != null) { // calligraphy: the final ink plus the short piece at the tip that is still settling
                val t = cs.tail(false); if (lv.x.size + t.p.size < 4) return
                val pa = FloatArray(lv.x.size + t.p.size) { if (it < lv.x.size) lv.x[it] else t.p[it - lv.x.size].toFloat() }; val pq = FloatArray(lv.pr.size + t.pr.size) { if (it < lv.pr.size) lv.pr[it] else t.pr[it - lv.pr.size].toFloat() }
                ovF.color = col(lv.c); ovF.alpha = 255; val r = InkDraw.calGeo(pa, pq, lv.w); c.drawPath(r.p, ovF); c.drawPath(r.d, ovF); return
            }
            var a = lv.x.toFloatArray(); var prA = lv.pr.toFloatArray()
            // website ovLive(): the ink pen is drawn right up to where the pen is now (its raw spot), so the smoothing never leaves the tip trailing behind
            if (lv.k == "ink" || lv.k == "pl") { val n = a.size; if (n >= 2 && (rawX != a[n - 2] || rawY != a[n - 1]) && hypot(rawX - a[n - 2], rawY - a[n - 1]) < 14f / zc) { a = a + floatArrayOf(r1(rawX), r1(rawY)); if (prA.isNotEmpty()) prA = prA + floatArrayOf(prA.last()) } }
            ovF.color = if (lv.k == "pl") InkDraw.plCol(lv.c, col(lv.c)) else col(lv.c); ovF.alpha = (lv.a * 255).toInt()
            if (lv.k == "ink" || lv.k == "pl") { val r = InkDraw.ribGeo(a, prA, lv.w, lv.k); c.drawPath(r.p, ovF); c.drawPath(r.d, ovF) }
            else if (lv.k == "brush") {
                val (p, bri) = InkDraw.brushPaths(a, lv.pr.toFloatArray(), lv.w); c.drawPath(p, ovF)
                if (bri != null) { ovP.color = col(lv.c); ovP.alpha = (255 * .3f).toInt(); ovP.strokeWidth = max(.5f, lv.w * .05f); ovP.strokeCap = Paint.Cap.BUTT; c.drawPath(bri, ovP); ovP.strokeCap = Paint.Cap.ROUND }
            } else {
                if (a.size < 4) { c.drawCircle(a[0], a[1], max(.3f, lv.w / 2), ovF) } else { ovP.color = col(lv.c); ovP.alpha = (lv.a * 255).toInt(); ovP.strokeWidth = lv.w; c.drawPath(InkDraw.plainPath(a), ovP) }
            }
        }
        val lo = liveObj
        if (lo != null) InkDraw.drawObj(c, lo, z)
        drawBadges(c)
        val tgt = connTarget
        if (tgt != null) { ovP.color = acc; ovP.strokeWidth = 2f / zc; ovP.pathEffect = DashPathEffect(floatArrayOf(6f / zc, 4f / zc), 0f); val b = InkDraw.boundsR(tgt); c.drawRect(b.left - 4, b.top - 4, b.right + 4, b.bottom + 4, ovP); ovP.pathEffect = null }
        val tbx = txBox
        if (tbx != null && mode == Mode.TAPTEXT) { ovP.color = acc; ovP.strokeWidth = 2f / zc; ovP.pathEffect = DashPathEffect(floatArrayOf(6f / zc, 4f / zc), 0f); c.drawRect(tbx, ovP); ovP.pathEffect = null }
        val mq = marquee
        if (mq != null && mode == Mode.LASSO) { ovP.color = acc; ovP.strokeWidth = 1.5f / zc; ovP.pathEffect = DashPathEffect(floatArrayOf(6f / zc, 4f / zc), 0f); c.drawRect(mq, ovP); ovP.pathEffect = null }
        if (mode == Mode.LASSO && lassoPts.size >= 4 && ts.sm != "r") {
            val p = Path(); p.moveTo(lassoPts[0], lassoPts[1]); var i = 2; while (i < lassoPts.size) { p.lineTo(lassoPts[i], lassoPts[i + 1]); i += 2 }
            ovP.color = acc; ovP.strokeWidth = 1.5f / zc; ovP.pathEffect = DashPathEffect(floatArrayOf(6f / zc, 4f / zc), 0f); c.drawPath(p, ovP); ovP.pathEffect = null
        }
    }

    private fun handles(b: RectF): List<Pair<String, FloatArray>> = listOf(
        "ro" to floatArrayOf(b.centerX(), b.top - 38 / zc), "nw" to floatArrayOf(b.left, b.top), "n" to floatArrayOf(b.centerX(), b.top), "ne" to floatArrayOf(b.right, b.top),
        "e" to floatArrayOf(b.right, b.centerY()), "se" to floatArrayOf(b.right, b.bottom), "s" to floatArrayOf(b.centerX(), b.bottom), "sw" to floatArrayOf(b.left, b.bottom), "w" to floatArrayOf(b.left, b.centerY())).filter { !(it.first == "ro" && sel.any { o -> o.optString("t") == "tb" }) } // a table has no rotate handle

    private fun drawSelection(c: Canvas) {
        if (sel.isEmpty() || ts.tool != "sel") return
        if (sel.size == 1 && sel[0].optString("t") == "cn") {
            val q = InkConn.path(sel[0]); ovP.color = acc; ovP.strokeWidth = 2f / zc; ovP.alpha = 255
            for (e in listOf(q.a, q.b)) { ovF.color = Color.WHITE; ovF.alpha = 255; c.drawCircle(e[0], e[1], 8 / zc, ovF); c.drawCircle(e[0], e[1], 8 / zc, ovP) }
            return
        }
        val b = selBB()
        ovF.color = Color.argb(34, 177, 150, 255); c.drawRect(b, ovF)
        ovP.color = acc; ovP.strokeWidth = 1.5f / zc; ovP.alpha = 255; c.drawRect(b, ovP)
        val S = 15 / zc
        for ((k, q) in handles(b)) {
            if (k == "ro") { c.drawLine(b.centerX(), b.top, q[0], q[1], ovP); ovF.color = Color.parseColor("#7C9CFF"); ovF.alpha = 255; c.drawCircle(q[0], q[1], 11 / zc, ovF) }
            else { ovF.color = Color.parseColor("#B196FF"); ovF.alpha = 220; c.drawRect(q[0] - S / 2, q[1] - S / 2, q[0] + S / 2, q[1] + S / 2, ovF) }
        }
    }

    // ---- laser
    /* ---- the laser, the website's lzAdd / lzPaint / lzNet / liveRemoteLaser ported line by line.
       Times are SystemClock.uptimeMillis (the same clock as touch events). */
    private class LzPt(val x: Float, val y: Float, val t: Long)
    private class Trail(val id: String, val key: String, val c: String, val w: Float, val m: String) {
        val pts = ArrayList<LzPt>(); var on = true; var end = 0L; var rt = -1L; var i0 = 0
        var q2: LzPt? = null; var ns = 0; var nsent = false; var nt = 0L; var nm: Runnable? = null
    }
    private val trails = ArrayList<Trail>()
    private var curTrail: Trail? = null
    /** 0 = nowhere, 1 = a live session, 2 = your own other devices (the cloud) */
    var lzRoute: (() -> Int)? = null
    var onLzSend: ((JSONObject, Boolean) -> Unit)? = null
    private fun lzKeyCur(): String = page?.let { it.optString("lv").ifEmpty { it.optString("id") } } ?: ""
    private fun lzNow() = android.os.SystemClock.uptimeMillis()
    private fun lzAdd(s: Trail, x: Float, y: Float, t: Long) {
        val n = s.pts.size
        if (n > 0) {
            val l = s.pts[n - 1]; val q2 = s.q2
            val ins = densify(q2?.let { floatArrayOf(it.x, it.y) }, l.x, l.y, x, y, 2.4f / zc); s.q2 = l
            for (o in ins) s.pts.add(LzPt(o[0], o[1], l.t + ((t - l.t) * o[2]).toLong()))
        }
        s.pts.add(LzPt(x, y, t))
    }
    private fun lzNet(s: Trail, end: Boolean) {
        val r = lzRoute?.invoke() ?: 0; if (r == 0) return
        val now = lzNow(); val gap = if (r == 1) 160L else 240L
        if (!end && s.nt != 0L && now - s.nt < gap) {
            if (s.nm == null) { val rn = Runnable { s.nm = null; lzNet(s, false) }; s.nm = rn; handler.postDelayed(rn, gap + 10) }
            return
        }
        s.nm?.let { handler.removeCallbacks(it) }; s.nm = null; s.nt = now
        val from = s.ns.coerceIn(0, s.pts.size); val pts = s.pts.subList(from, s.pts.size).toList()
        if (pts.isEmpty() && !end && s.nsent) return
        s.ns = s.pts.size
        val arr = JSONArray(); for (q in pts) { arr.put(Math.round(q.x * 10) / 10.0); arr.put(Math.round(q.y * 10) / 10.0) }
        val op = JSONObject().put("k", "z").put("pg", s.key).put("id", s.id).put("p", arr)
        if (pts.size > 1) op.put("d", min(2000L, pts.last().t - pts.first().t))
        if (!s.nsent || r == 2) op.put("s", JSONObject().put("c", s.c).put("w", s.w.toDouble()).put("m", s.m))
        if (end) op.put("e", 1)
        s.nsent = true
        try { onLzSend?.invoke(op, r == 2) } catch (e: Exception) { }
    }
    private fun lzDown(x: Float, y: Float) {
        val tr = Trail(InkRepo.newId().take(24), lzKeyCur(), ts.lz.c, ts.lz.w, if (ts.lzMode == "h") "h" else "f")
        lzAdd(tr, x, y, lzNow()); trails.add(tr); curTrail = tr; lzNet(tr, false); invalidate()
    }
    private fun lzUp() { val tr = curTrail ?: return; tr.on = false; tr.end = lzNow(); lzNet(tr, true); curTrail = null; invalidate() }
    private val lzP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.BUTT }
    private val lzF = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val lzPath = Path()
    private fun drawLaser(c: Canvas) {
        if (trails.isEmpty()) return
        val now = lzNow(); val NB = 14; val key = lzKeyCur()
        c.save(); c.translate(vx, vy); c.scale(z, z)
        var i = trails.size - 1
        while (i >= 0) {
            val s = trails[i]; val hold = s.m == "h"; val F = if (hold) 450f else 900f
            if (s.on && s.rt >= 0 && now - s.rt > 2200) { s.on = false; s.end = s.rt }
            if (hold) { if (!s.on && now - s.end > F) { trails.removeAt(i); i--; continue } }
            else {
                while (s.i0 < s.pts.size && now - s.pts[s.i0].t >= F) s.i0++
                if (!s.on && s.i0 >= s.pts.size) { trails.removeAt(i); i--; continue }
                if (s.i0 > 400) { s.pts.subList(0, s.i0).clear(); s.ns = max(0, s.ns - s.i0); s.i0 = 0 }
            }
            if (s.key != key) { i--; continue }
            val pts = if (hold) s.pts else s.pts.subList(s.i0, s.pts.size)
            fun alOf(q: LzPt): Float = if (hold) (if (s.on) 1f else max(0f, 1f - (now - s.end) / F)) else max(0f, 1f - (now - q.t) / F)
            val col = col(s.c)
            fun flush(from: Int, to: Int, al: Float) {
                if (to - from < 1 || al <= 0f) return
                val ww = s.w * (.5f + .5f * al)
                lzPath.rewind(); lzPath.moveTo(pts[from].x, pts[from].y); for (k in from + 1..to) lzPath.lineTo(pts[k].x, pts[k].y)
                lzP.color = col; lzP.alpha = (al * .28f * 255).toInt().coerceIn(0, 255); lzP.strokeWidth = ww * 2.6f; c.drawPath(lzPath, lzP)
                lzP.alpha = (al * .95f * 255).toInt().coerceIn(0, 255); lzP.strokeWidth = ww; c.drawPath(lzPath, lzP)
                lzP.color = Color.WHITE; lzP.alpha = (al * .85f * 255).toInt().coerceIn(0, 255); lzP.strokeWidth = ww * .34f; c.drawPath(lzPath, lzP)
            }
            var start = 0; var cb = 0
            for (k in pts.indices) {
                val b = Math.ceil((alOf(pts[k]) * NB).toDouble()).toInt()
                if (k == 0) { start = 0; cb = b; continue }
                if (b != cb) { flush(start, k, cb / NB.toFloat()); start = k; cb = b }
            }
            if (pts.isNotEmpty()) flush(start, pts.size - 1, cb / NB.toFloat())
            val h = pts.lastOrNull() ?: s.pts.lastOrNull()
            val ha = if (s.on) 1f else (h?.let { alOf(it) } ?: 0f)
            if (h != null && (s.on || ha > 0f)) {
                val r = s.w * (.55f + .25f * ha)
                lzF.color = col; lzF.alpha = (ha * .35f * 255).toInt().coerceIn(0, 255); c.drawCircle(h.x, h.y, r * 2.2f, lzF)
                lzF.alpha = (ha * 255).toInt().coerceIn(0, 255); c.drawCircle(h.x, h.y, r, lzF)
                lzF.color = Color.WHITE; lzF.alpha = (ha * .9f * 255).toInt().coerceIn(0, 255); c.drawCircle(h.x, h.y, r * .42f, lzF)
            }
            i--
        }
        c.restore()
        if (trails.isNotEmpty()) postInvalidateOnAnimation()
    }

    // ---- live stroke
    private class Live(val tool: String, val c: String, val w: Float, val a: Float, val k: String?) { val x = ArrayList<Float>(); val pr = ArrayList<Float>(); var id = ""; var sentF = 0; var sentT = 0L }
    private var live: Live? = null
    private var snapObj: JSONObject? = null
    private var liveObj: JSONObject? = null
    private var connTarget: JSONObject? = null
    private val lassoPts = ArrayList<Float>()
    private var smx = 0f; private var smy = 0f; private var smSet = false
    private var q2x = 0f; private var q2y = 0f; private var q2set = false
    private var prevX = 0f; private var prevY = 0f; private var prevT = 0L
    private var rawX = 0f; private var rawY = 0f
    private val rawPts = ArrayList<Double>() // what the hand did, before the pen's own smoothing: the scribble looks at this
    private var holdAx = 0f; private var holdAy = 0f
    private val holdRun = Runnable { fireSnap() }
    private var erasePos: FloatArray? = null
    private var hoverShow = false

    /** smooth pen: pressure x speed when the point is drawn (website plq); speed is smoothed so the width changes gently */
    private var plV = -1f
    private fun plq(e: MotionEvent, pressure: Float, v: Float): Float {
        val stylus = e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS
        val p = if (stylus && pressure > 0f && pressure != .5f) min(1f, max(.05f, pressure) * 1.4f) else .7f
        return (max(.1f, min(1f, p / (1 + .5f * min(4f, max(0f, v))))) * 100).roundToInt().toFloat()
    }
    /** smooth pen: cut off the tiny hook the pen makes as it touches down and as it lifts (website dehook) */
    private fun dehook(lv: Live) {
        val lim = max(2.5f, lv.w * 2.2f) + 3f / zc
        fun cut(fromEnd: Boolean): Int? {
            val a = lv.x; val n = a.size / 2; if (n < 8) return null
            fun P(i: Int): FloatArray { val j = if (fromEnd) n - 1 - i else i; return floatArrayOf(a[2 * j], a[2 * j + 1]) }
            var tot = 0f; for (i in 1 until n) { val p = P(i); val q = P(i - 1); tot += hypot(p[0] - q[0], p[1] - q[1]) }
            if (tot < lim * 4) return null
            var L = 0f; var j = 0
            while (j < n - 2) { val p = P(j + 1); val q = P(j); val s = hypot(p[0] - q[0], p[1] - q[1]); if (L + s > lim) break; L += s; j++ }
            if (j == 0 || L > tot * .2f) return null
            val k = min(n - 1, j + 4); val A = P(0); val B = P(j); val C = P(k)
            val d2x = A[0] - B[0]; val d2y = A[1] - B[1]; val d1x = B[0] - C[0]; val d1y = B[1] - C[1]
            val l1 = hypot(d1x, d1y); val l2 = hypot(d2x, d2y); if (l1 < 1e-3f || l2 < 1e-3f) return null
            return if ((d1x * d2x + d1y * d2y) / l1 / l2 < .35f) j else null
        }
        cut(true)?.let { j -> repeat(2 * j) { lv.x.removeAt(lv.x.size - 1) }; repeat(min(j, lv.pr.size)) { lv.pr.removeAt(lv.pr.size - 1) } }
        cut(false)?.let { j -> repeat(2 * j) { lv.x.removeAt(0) }; repeat(min(j, lv.pr.size)) { lv.pr.removeAt(0) } }
    }
    private fun prs2(e: MotionEvent, pressure: Float, spd: Float, pk: String): Float {
        val stylus = e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS
        if (stylus && pressure > 0f && pressure != .5f) return (max(.05f, min(1f, pressure)) * 100).roundToInt().toFloat()
        val sp = min(3f, spd)
        return ((if (pk == "brush") max(.25f, 1 - sp * .3f) else max(.62f, 1 - sp * .07f)) * 100).roundToInt().toFloat()
    }

    private fun densify(p2: FloatArray?, p1x: Float, p1y: Float, qx: Float, qy: Float, step: Float): List<FloatArray> {
        val dx = qx - p1x; val dy = qy - p1y; val L = hypot(dx, dy)
        if (!(L > step * 1.6f)) return emptyList()
        val n = min(40, ceil(L / step).toInt())
        var ux = dx; var uy = dy; var ex = dx; var ey = dy
        if (p2 != null) {
            val bx = p1x - p2[0]; val by = p1y - p2[1]; val bl = hypot(bx, by)
            if (bl > 1e-6f && (bx * dx + by * dy) / (bl * L) < -.2f) return emptyList()
            ux = qx - p2[0]; uy = qy - p2[1]; ex = 1.5f * dx - .5f * bx; ey = 1.5f * dy - .5f * by
        }
        val ul = hypot(ux, uy).let { if (it == 0f) 1f else it }; val el = hypot(ex, ey).let { if (it == 0f) 1f else it }
        val m0x = ux / ul * L; val m0y = uy / ul * L; val m1x = ex / el * L; val m1y = ey / el * L
        val out = ArrayList<FloatArray>()
        for (i in 1 until n) { val t = i.toFloat() / n; val t2 = t * t; val t3 = t2 * t; val h00 = 2 * t3 - 3 * t2 + 1; val h10 = t3 - 2 * t2 + t; val h01 = -2 * t3 + 3 * t2; val h11 = t3 - t2
            out.add(floatArrayOf(h00 * p1x + h10 * m0x + h01 * qx + h11 * m1x, h00 * p1y + h10 * m0y + h01 * qy + h11 * m1y, t)) }
        return out
    }

    /** the calligraphy stroke being written (null for every other pen) */
    private var cal: Cal? = null
    /** pressing harder makes the calligraphy a little bolder; a finger or mouse stays even */
    private fun calQ(e: MotionEvent, pressure: Float) = if (e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS && pressure > 0f && pressure != .5f) min(1.0, pressure * 1.3) else .5
    /** scribbling out and hold-to-snap look at what the hand did, not at the beautified ink */
    private fun calRaw(s: Cal): FloatArray { val o = ArrayList<Float>(); var i = 0; while (i < s.count) { o.add(s.rawX(i).toFloat()); o.add(s.rawY(i).toFloat()); i += 3 }; o.add(s.x.toFloat()); o.add(s.y.toFloat()); return o.toFloatArray() }

    private fun startInk(e: MotionEvent, x: Float, y: Float) {
        val t = ts.tool
        val s = if (t == "hl") ts.hl else ts.pen
        val k = if (t == "pen") ts.pt else null
        live = Live(t, inkC(s.c), s.w, if (t == "hl") .38f else 1f, k)
        val lv = live!!; lv.id = InkRepo.newId()
        val p = cl2(x, y)
        cal = if (k == "cal") Cal(p[0].toDouble(), p[1].toDouble(), calQ(e, e.pressure), s.w.toDouble(), zc.toDouble()) else null
        if (cal == null) { lv.x.add(r1(p[0])); lv.x.add(r1(p[1])) }
        if (k != null && cal == null) lv.pr.add(if (k == "pl") plq(e, e.pressure, 0f) else prs2(e, e.pressure, 0f, k))
        plV = -1f
        smSet = false; q2set = false; rawX = p[0]; rawY = p[1]; rawPts.clear(); rawPts.add(p[0].toDouble()); rawPts.add(p[1].toDouble()); prevX = e.x; prevY = e.y; prevT = e.eventTime; holdAx = e.x; holdAy = e.y; snapObj = null
        handler.removeCallbacks(holdRun)
        if (ts.hs && t == "pen" || ts.hs && false) handler.postDelayed(holdRun, 400)
        invalidate()
    }

    private fun feed(e: MotionEvent, sx: Float, sy: Float, pressure: Float, time: Long) {
        val lv = live ?: return
        val p = cl2(wx(sx), wy(sy)); rawX = p[0]; rawY = p[1]; rawPts.add(p[0].toDouble()); rawPts.add(p[1].toDouble())
        val cs = cal
        if (cs != null) {
            val n0 = cs.out.pr.size; cs.feed(p[0].toDouble(), p[1].toDouble(), cs.q + (calQ(e, pressure) - cs.q) * .3)
            for (i in n0 until cs.out.pr.size) { lv.x.add(cs.out.p[2 * i].toFloat()); lv.x.add(cs.out.p[2 * i + 1].toFloat()); lv.pr.add(cs.out.pr[i].toFloat()) }
            return
        }
        var qx = p[0]; var qy = p[1]
        val k0 = 1 - .93f * 20f / 100f
        if (k0 < 1f) {
            if (!smSet) { smx = p[0]; smy = p[1]; smSet = true }
            val ds = hypot(p[0] - smx, p[1] - smy) * zc
            val kk0 = k0 * .55f + (k0 - k0 * .55f) * min(1f, ds / 5f)
            val kk = if (lv.k == "ink" || lv.k == "pl") kk0 + (1 - kk0) * max(0f, min(1f, (ds - 6f) / 30f)) else kk0
            smx += (p[0] - smx) * kk; smy += (p[1] - smy) * kk; qx = smx; qy = smy
        }
        val n0 = lv.x.size; if (n0 < 2) return
        val dx = qx - lv.x[n0 - 2]; val dy = qy - lv.x[n0 - 1]
        if (dx * dx + dy * dy >= .36f / (zc * zc)) {
            var pv = 0f; var pv0 = 0f
            if (lv.k != null) {
                val dt = max(1L, time - prevT); val spd = hypot(sx - prevX, sy - prevY) / dp / dt
                prevT = time; prevX = sx; prevY = sy
                pv0 = lv.pr.last(); pv = (pv0 * .5f + (if (lv.k == "pl") { plV = if (plV < 0f) spd else plV * .75f + spd * .25f; plq(e, pressure, plV) } else prs2(e, pressure, spd, lv.k)) * .5f).roundToInt().toFloat()
            }
            val p1x = lv.x[n0 - 2]; val p1y = lv.x[n0 - 1]
            val ins = if ((lv.k == "ink" || lv.k == "pl") && hypot(qx - p1x, qy - p1y) * zc < 3.5f) emptyList() else densify(if (q2set) floatArrayOf(q2x, q2y) else null, p1x, p1y, qx, qy, 2.4f / zc)
            q2x = p1x; q2y = p1y; q2set = true
            for (o in ins) { lv.x.add(r1(o[0])); lv.x.add(r1(o[1])); if (lv.k != null) lv.pr.add((pv0 + (pv - pv0) * o[2]).roundToInt().toFloat()) }
            lv.x.add(r1(qx)); lv.x.add(r1(qy)); if (lv.k != null) lv.pr.add(pv)
        }
    }

    private fun streamLive() {
        val lv = live ?: return; val now = System.currentTimeMillis()
        if (now - lv.sentT < 110 || lv.x.size - lv.sentF < 4) return
        val first = lv.sentF == 0
        val spec = if (first) JSONObject().put("c", lv.c).put("w", lv.w.d()).put("a", lv.a.d()).also { if (lv.k != null) it.put("k", lv.k) } else null
        onLive?.invoke(lv.id, lv.x.subList(lv.sentF, lv.x.size).toList(), if (lv.k != null) lv.pr.subList(lv.sentF / 2, lv.pr.size).toList() else emptyList(), first, spec)
        lv.sentF = lv.x.size; lv.sentT = now
    }

    // ---- hold to snap a stroke into a clean shape
    private fun fireSnap() {
        val lv = live ?: return
        val cs = cal
        if (lv.tool != "pen" || (if (cs != null) cs.count <= 40 else lv.x.size < 16) || !ts.hs) return
        val sh = snapShape(if (cs != null) calRaw(cs) else lv.x.toFloatArray()) ?: return
        val o = JSONObject(sh.toString()); o.put("c", lv.c); o.put("w", lv.w.d())
        snapObj = o; invalidate()
    }
    private fun snapShape(a: FloatArray): JSONObject? {
        val n = a.size / 2; if (n < 8) return null
        val x0 = a[0]; val y0 = a[1]; val x1 = a[a.size - 2]; val y1 = a[a.size - 1]; val L = hypot(x1 - x0, y1 - y0)
        var pl = 0f; var mx = 0f; var X0 = 1e9f; var Y0 = 1e9f; var X1 = -1e9f; var Y1 = -1e9f
        var i = 0
        while (i < a.size) {
            val x = a[i]; val y = a[i + 1]
            if (i > 0) pl += hypot(x - a[i - 2], y - a[i - 1])
            X0 = min(X0, x); X1 = max(X1, x); Y0 = min(Y0, y); Y1 = max(Y1, y)
            if (L > 0) mx = max(mx, abs((x1 - x0) * (y0 - y) - (x0 - x) * (y1 - y0)) / L)
            i += 2
        }
        fun shape(t: String, a1: Float, b1: Float, a2: Float, b2: Float) = JSONObject().put("t", t).put("x1", a1.d()).put("y1", b1.d()).put("x2", a2.d()).put("y2", b2.d())
        if (L > 20 && mx < max(4f, L * .07f)) return shape("line", x0, y0, x1, y1)
        val w = X1 - X0; val h = Y1 - Y0
        if (L < pl * .3f && w > 20 && h > 20) {
            val cx = (X0 + X1) / 2; val cy = (Y0 + Y1) / 2; var e = 0f; var r = 0f
            i = 0
            while (i < a.size) { e += abs(hypot((a[i] - cx) / (w / 2), (a[i + 1] - cy) / (h / 2)) - 1); r += min(min(abs(a[i] - X0) / w, abs(a[i] - X1) / w), min(abs(a[i + 1] - Y0) / h, abs(a[i + 1] - Y1) / h)); i += 2 }
            val q = w / h; val mx2 = (X0 + X1) / 2; val my2 = (Y0 + Y1) / 2; val dm = (w + h) / 2
            val isRect = r / n < .05f && r / n < e / n
            if (!isRect && e / n < .2f) { return if (q > .7f && q < 1.43f) shape("ell", mx2 - dm / 2, my2 - dm / 2, mx2 + dm / 2, my2 + dm / 2) else shape("ell", X0, Y0, X1, Y1) }
            if (isRect || r / n < .07f) { return if (q > .8f && q < 1.25f) shape("rect", mx2 - dm / 2, my2 - dm / 2, mx2 + dm / 2, my2 + dm / 2) else shape("rect", X0, Y0, X1, Y1) }
            val tri = snapTri(a); if (tri != null) return tri
        }
        return null
    }
    private fun snapTri(a: FloatArray): JSONObject? {
        val n = a.size / 2
        val P = ArrayList<FloatArray>(); for (i in 0 until n) P.add(floatArrayOf(a[2 * i], a[2 * i + 1]))
        P.sortWith { u, v -> if (u[0] != v[0]) u[0].compareTo(v[0]) else u[1].compareTo(v[1]) }
        fun cr(o: FloatArray, p: FloatArray, q: FloatArray) = (p[0] - o[0]) * (q[1] - o[1]) - (p[1] - o[1]) * (q[0] - o[0])
        val H = ArrayList<FloatArray>()
        for (p in P) { while (H.size >= 2 && cr(H[H.size - 2], H[H.size - 1], p) <= 0) H.removeAt(H.size - 1); H.add(p) }
        val t0 = H.size + 1
        for (i in P.size - 2 downTo 0) { val p = P[i]; while (H.size >= t0 && cr(H[H.size - 2], H[H.size - 1], p) <= 0) H.removeAt(H.size - 1); H.add(p) }
        H.removeAt(H.size - 1)
        if (H.size < 3) return null
        val hp = if (H.size > 48) H.filterIndexed { i, _ -> i % ceil(H.size / 48.0).toInt() == 0 } else H
        var best = 0f; var A = 0; var B = 0; var C = 0
        for (i in hp.indices) for (j in i + 1 until hp.size) for (k in j + 1 until hp.size) { val ar = abs(cr(hp[i], hp[j], hp[k])) / 2; if (ar > best) { best = ar; A = i; B = j; C = k } }
        val V = listOf(hp[A], hp[B], hp[C])
        var ha = 0f; for (i in H.indices) { val p = H[i]; val q = H[(i + 1) % H.size]; ha += p[0] * q[1] - q[0] * p[1] }
        ha = abs(ha) / 2
        if (ha == 0f || best / ha < .86f) return null
        fun dseg(p: FloatArray, u: FloatArray, v: FloatArray): Float { val dx = v[0] - u[0]; val dy = v[1] - u[1]; val l2 = dx * dx + dy * dy; val l = if (l2 == 0f) 1f else l2; val t = max(0f, min(1f, ((p[0] - u[0]) * dx + (p[1] - u[1]) * dy) / l)); return hypot(p[0] - u[0] - t * dx, p[1] - u[1] - t * dy) }
        var sum = 0f; var mxd = 0f
        for (p in P) { val d = min(dseg(p, V[0], V[1]), min(dseg(p, V[1], V[2]), dseg(p, V[2], V[0]))); sum += d; mxd = max(mxd, d) }
        val sz = sqrt(best)
        if (sum / P.size > .07f * sz || mxd > .22f * sz) return null
        val out = JSONArray(); fun push(x: Float, y: Float) { out.put(Math.round(x * 10) / 10.0); out.put(Math.round(y * 10) / 10.0) }
        for (e in 0 until 3) { val u = V[e]; val v = V[(e + 1) % 3]; val l = hypot(v[0] - u[0], v[1] - u[1]); val k = max(2, (l / 12).roundToInt()); push(u[0], u[1]); push(u[0], u[1]); for (i in 1 until k) push(u[0] + (v[0] - u[0]) * i / k, u[1] + (v[1] - u[1]) * i / k) }
        push(V[0][0], V[0][1]); push(V[0][0], V[0][1])
        return JSONObject().put("t", "s").put("p", out)
    }

    private fun finishInk() {
        val lv = live ?: return
        handler.removeCallbacks(holdRun)
        val a = lv.x; val cs = cal; cal = null
        if (cs != null) { cs.end(); val t = cs.tail(true); a.clear(); lv.pr.clear(); (cs.out.p + t.p).forEach { a.add(it.toFloat()) }; (cs.out.pr + t.pr).forEach { lv.pr.add(it.toFloat()) }; if (a.isEmpty()) { a.add(cs.rawX(0).toFloat()); a.add(cs.rawY(0).toFloat()); lv.pr.add(115f) } }
        else if (a.size >= 2 && (rawX != a[a.size - 2] || rawY != a[a.size - 1]) && hypot(rawX - a[a.size - 2], rawY - a[a.size - 1]) < 40f / zc) { a.add(r1(rawX)); a.add(r1(rawY)); if (lv.k != null) lv.pr.add(lv.pr.last()) }
        // smooth pen: nothing is trimmed when the pen lifts, so no part of what was written goes missing
        if (a.size < 4) { a.add(a[0]); a.add(a[1]) }
        while (lv.k != null && lv.pr.size < a.size / 2) lv.pr.add(lv.pr.last())
        val sn = snapObj
        live = null; snapObj = null
        val o: JSONObject
        if (sn != null) { o = sn }
        else {
            o = JSONObject().put("t", "s").put("c", lv.c).put("w", lv.w.d()).put("a", lv.a.d())
            val pa = JSONArray(); a.forEach { pa.put(it.d()) }; o.put("p", pa)
            if (lv.k != null) { o.put("k", lv.k); val pr = JSONArray(); lv.pr.forEach { pr.put(it.d()) }; o.put("pr", pr) }
            if (lv.tool == "pen" && ts.scr && scribbleErase(if (cs != null) calRaw(cs).let { q -> DoubleArray(q.size) { q[it].toDouble() } } else rawPts.toDoubleArray())) { invalidate(); return }
        }
        pushHist()
        o.put("q", System.currentTimeMillis()); o.put("id", lv.id)
        addObjFast(o)
        // push the final points to other devices, then the finished stroke
        onAdded?.invoke(o)
        invalidate()
    }

    // ---- scribble to erase
    /** a thing on the page as lines the strike can run over. Writing is read as words; shapes by their outline; text, notes and pictures by their area */
    private fun scbOb(o: JSONObject): Scribble.Ob? {
        val t = o.optString("t")
        if (t == "s") { val a = InkDraw.ptsOf(o)?.a ?: return null; if (a.size < 2) return null; return Scribble.Ob(listOf(DoubleArray(a.size) { a[it].toDouble() }), o.optDouble("a", 1.0) >= 1.0, tag = o) }
        val b = InkDraw.bounds(o); val cx = b.centerX().toDouble(); val cy = b.centerY().toDouble(); val c = cos(o.optDouble("r", 0.0)); val s = sin(o.optDouble("r", 0.0))
        fun line(vararg v: Double) = DoubleArray(v.size) { val k = it and 1.inv(); val dx = v[k] - cx; val dy = v[k + 1] - cy; if (it and 1 == 0) cx + dx * c - dy * s else cy + dx * s + dy * c }
        val l = b.left.toDouble(); val u = b.top.toDouble(); val r = b.right.toDouble(); val d = b.bottom.toDouble()
        return when (t) {
            "line" -> Scribble.Ob(listOf(line(o.optDouble("x1"), o.optDouble("y1"), o.optDouble("x2"), o.optDouble("y2"))), false, tag = o, shape = true)
            "cn" -> { val q = InkConn.pts(o, null); if (q.isEmpty()) null else Scribble.Ob(listOf(DoubleArray(q.size * 2) { q[it / 2][it and 1].toDouble() }), false, tag = o, shape = true) }
            "ell" -> Scribble.Ob(listOf(line(*DoubleArray(50) { val a = (it / 2) / 12.0 * Math.PI; if (it and 1 == 0) cx + (r - l) / 2 * cos(a) else cy + (d - u) / 2 * sin(a) })), false, tag = o, shape = true)
            "rect" -> Scribble.Ob(listOf(line(l, u, r, u, r, d, l, d, l, u)), false, tag = o, shape = true)
            /* typed text: a zigzag as high as its letters on every line, so it reads as writing */
            "tx" -> { val h = o.optDouble("s", 20.0).let { if (it > 0) it else 20.0 }; val n = max(1, Math.round((d - u) / (1.3 * h)).toInt()); val p = ArrayList<DoubleArray>()
                for (k in 0 until n) { val m = u + (d - u) * (k + .5) / n; val w = ArrayList<Double>(); var e = l; var i = 0; while (e <= r) { w.add(e); w.add(m + (if (i % 2 == 1) .27 else -.27) * h); e += .28 * h; i++ }; if (w.size > 4) p.add(line(*w.toDoubleArray())) }
                if (p.isEmpty()) null else Scribble.Ob(p, false, tag = o, th = .6 * h) }
            else -> Scribble.Ob((0 until 7).map { val y = u + (d - u) * (it + .5) / 7; line(l, y, r, y) }, false, big = true, tag = o)
        }
    }
    /** a: the stroke just drawn, as the hand moved. true: it was a strike, and what lay under it is gone. How that is decided: Scribble.kt */
    private fun scribbleErase(a: DoubleArray): Boolean {
        val z = zc.toDouble()
        val res = try { Scribble.read(a, z, ts.scl) { g ->
            val m = max(90 / z, .35 * g.D); val bb = RectF((g.x0 - m).toFloat(), (g.y0 - m).toFloat(), (g.x1 + m).toFloat(), (g.y1 + m).toFloat())
            list().filter { o -> val t = o.optString("t"); t != "xl" && t != "tb" && InkRepo.auList(o).isEmpty() && InkDraw.boundsR(o).let { b -> b.left < bb.right && b.right > bb.left && b.top < bb.bottom && b.bottom > bb.top } }.mapNotNull { scbOb(it) }
        } } catch (e: Exception) { null } ?: return false
        val hit = res.hit.mapNotNull { it.tag as? JSONObject }; if (hit.isEmpty()) return false
        val gone = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<JSONObject, Boolean>()).apply { addAll(hit) }; val ids = hit.map { it.optString("id") }.toSet()
        pushHist(); letGo(gone, ids)
        setList(list().filter { it !in gone }); cacheDirty = true
        onRemoved?.invoke(hit)
        return true
    }
    /** connectors that were tied to something that goes stay where they are */
    private fun letGo(gone: Collection<JSONObject>, ids: Set<String>) {
        for (o in list()) if (o.optString("t") == "cn" && o !in gone) { val a = o.optString("a"); val b = o.optString("b"); if (a in ids || b in ids) { val q = InkConn.path(o); if (a in ids) { o.put("x1", q.a[0].d()); o.put("y1", q.a[1].d()); o.remove("a") }; if (b in ids) { o.put("x2", q.b[0].d()); o.put("y2", q.b[1].d()); o.remove("b") }; touch(o); onUpdated?.invoke(o) } }
    }

    // ---- hit testing
    private fun sd(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1; val dy = y2 - y1; val l = dx * dx + dy * dy; var t = if (l != 0f) ((px - x1) * dx + (py - y1) * dy) / l else 0f; t = max(0f, min(1f, t))
        return hypot(px - x1 - t * dx, py - y1 - t * dy)
    }
    private fun inBB(b: RectF, x: Float, y: Float, m: Float) = x >= b.left - m && x <= b.right + m && y >= b.top - m && y <= b.bottom + m
    private fun near(o: JSONObject, x0: Float, y0: Float, r: Float): Boolean {
        val t = o.optString("t"); var px = x0; var py = y0
        val rr = r + (if (o.has("w") && t != "tx" && t != "img" && t != "st" && t != "vo" && t != "xl" && t != "tb") o.optDouble("w", 0.0).toFloat() else 0f) / 2
        val rot = o.optDouble("r", 0.0).toFloat()
        if (rot != 0f) { val b = InkDraw.bounds(o); val cx = b.centerX(); val cy = b.centerY(); val c = cos(-rot); val s = sin(-rot); px = cx + (x0 - cx) * c - (y0 - cy) * s; py = cy + (x0 - cx) * s + (y0 - cy) * c }
        if (t == "s") { val a = InkDraw.ptsOf(o)?.a ?: return false; var i = 0; while (i < a.size - 2) { if (sd(px, py, a[i], a[i + 1], a[i + 2], a[i + 3]) <= rr) return true; i += 2 }; return a.size < 4 && hypot(px - a[0], py - a[1]) <= rr }
        if (t == "line") return sd(px, py, o.optDouble("x1").toFloat(), o.optDouble("y1").toFloat(), o.optDouble("x2").toFloat(), o.optDouble("y2").toFloat()) <= rr
        if (t == "cn") { val q = InkConn.pts(o, null); for (i in 0 until q.size - 1) if (sd(px, py, q[i][0], q[i][1], q[i + 1][0], q[i + 1][1]) <= rr) return true; return false }
        val b = InkDraw.bounds(o)
        if (t == "rect") { if (o.optString("fl").isNotEmpty() && inBB(b, px, py, 0f)) return true; return listOf(floatArrayOf(b.left, b.top, b.right, b.top), floatArrayOf(b.right, b.top, b.right, b.bottom), floatArrayOf(b.right, b.bottom, b.left, b.bottom), floatArrayOf(b.left, b.bottom, b.left, b.top)).any { sd(px, py, it[0], it[1], it[2], it[3]) <= rr } }
        if (t == "ell") { val rx = if (b.width() / 2 == 0f) 1f else b.width() / 2; val ry = if (b.height() / 2 == 0f) 1f else b.height() / 2; val d = hypot((px - b.left - rx) / rx, (py - b.top - ry) / ry); if (o.optString("fl").isNotEmpty() && d <= 1f) return true; return abs(d - 1) * min(rx, ry) <= rr }
        return inBB(b, px, py, r)
    }
    private fun pip(x: Float, y: Float, v: List<FloatArray>): Boolean { var c = false; var j = v.size - 1; for (i in v.indices) { if ((v[i][1] > y) != (v[j][1] > y) && x < (v[j][0] - v[i][0]) * (y - v[i][1]) / (v[j][1] - v[i][1]) + v[i][0]) c = !c; j = i }; return c }

    private fun pickAt(x: Float, y: Float): JSONObject? = list().asReversed().firstOrNull { near(it, x, y, 10 / zc) }
    private fun pickArea(poly: List<FloatArray>): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        for (o in list()) {
            if (o.optString("t") == "s") { val a = InkDraw.ptsOf(o)?.a ?: continue; var k = 0; var i = 0; while (i < a.size) { if (pip(a[i], a[i + 1], poly)) k++; i += 2 }; if (k.toFloat() / (a.size / 2) >= .4f) out.add(o) }
            else { val q = InkDraw.boundsR(o); if (pip(q.centerX(), q.centerY(), poly)) out.add(o) }
        }
        return out
    }

    // ---- touch
    private enum class Mode { XL, NONE, PAN, PINCH, INK, ERASE, SHAPE, CN, LASSO, MOVE, SCALE, ROTATE, CNEND, LASER, TAPTEXT, TAPST }
    private var mode = Mode.NONE
    private var activeId = -1
    private var fingerKind = false
    private var downX = 0f; private var downY = 0f; private var panVx = 0f; private var panVy = 0f; private var moved = false
    private var stylusSeen = 0L
    private var lastTap2 = 0L; private var twoDownT = 0L; private var twoMoved = false
    private var pinchD = 0f; private var pinchCx = 0f; private var pinchCy = 0f
    private var shapeDown = floatArrayOf(0f, 0f)
    private var eraseHit = false
    private var tapObj: JSONObject? = null
    private var tbq: JSONObject? = null
    private var dragStart = floatArrayOf(0f, 0f); private var dragOrig = ArrayList<JSONObject>(); private var dragBB = RectF(); private var dragHandle = ""
    private var rotA0 = 0f
    private var cnEnd = ""; private var cnObj: JSONObject? = null
    private var selChanged = false
    private var erasedAny = ArrayList<JSONObject>()

    private fun typeOf(e: MotionEvent, i: Int) = e.getToolType(i)
    fun resetGesture() { mode = Mode.NONE; live = null; snapObj = null; liveObj = null; handler.removeCallbacks(holdRun) }

    override fun onHoverEvent(e: MotionEvent): Boolean {
        penBtn(e)
        if (ts.tool == "er" && (typeOf(e, 0) == MotionEvent.TOOL_TYPE_STYLUS || typeOf(e, 0) == MotionEvent.TOOL_TYPE_MOUSE)) {
            when (e.actionMasked) { MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_HOVER_ENTER -> { erasePos = floatArrayOf(e.x, e.y); hoverShow = true; invalidate() }; MotionEvent.ACTION_HOVER_EXIT -> { hoverShow = false; invalidate() } }
        }
        return super.onHoverEvent(e)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val act = e.actionMasked
        penBtn(e)
        if (act == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
            activeId = e.getPointerId(0)
            val ty = typeOf(e, 0)
            val stylus = ty == MotionEvent.TOOL_TYPE_STYLUS || ty == MotionEvent.TOOL_TYPE_ERASER
            if (stylus) { requestUnbufferedDispatch(e); stylusSeen = e.eventTime; if (!stylusEver) { stylusEver = true; onStylus?.invoke()
                val sp = context.getSharedPreferences("inkset", Context.MODE_PRIVATE)
                if (!sp.getBoolean("penSeen", false)) { sp.edit().putBoolean("penSeen", true).apply()
                    if (ts.fg && !ts.fo && !ts.na) { ts.fg = false; ts.change(); onToast?.invoke("Stylus detected. Finger drawing is off, so your hand can rest on the screen. Tap the hand button to turn it back on.") } } } }
            fingerKind = ty == MotionEvent.TOOL_TYPE_FINGER
            // a palm resting right after the pen: ignore it
            if (fingerKind && stylusEver && e.eventTime - stylusSeen < 500) { mode = Mode.NONE; activeId = -2; return true }
            downX = e.x; downY = e.y; moved = false
            val canDraw = !fingerKind || ts.fg
            twoMoved = false
            pickStackPage(e.x, e.y)
            val x = wx(e.x); val y = wy(e.y)
            if (ty == MotionEvent.TOOL_TYPE_ERASER) { beginErase(e, x, y); return true }
            lastDown = android.os.SystemClock.uptimeMillis()
            run { val xs = xl; if (xs != null && !readOnly) { if (xs.down(x, y, fingerKind)) { mode = Mode.XL; gesturing = false; invalidate(); return true } else if (xs.ed != null) xs.commit(null) } }
            run { val bh = badgeHit(x, y); if (bh != null) { mode = Mode.NONE; activeId = -2; onBadgeTap?.invoke(bh); return true } }
            if (ts.tool != "sel") { // like the website: a play button answers to any finger or pen, even when finger drawing is off
                val vh = list().asReversed().firstOrNull { it.optString("t") == "vo" && inBB(InkDraw.boundsR(it), x, y, 4f / zc) }
                if (vh != null) { mode = Mode.NONE; activeId = -2; onVoTap?.invoke(vh); return true }
            }
            tbq = if ((ts.tool == "none" || !canDraw) && !readOnly) list().asReversed().firstOrNull { it.optString("t") == "tb" && inBB(InkDraw.boundsR(it), x, y, 0f) } else null
            if (!canDraw || ts.tool == "none" || readOnly) { panLink = if (ts.tool == "none" || readOnly) list().asReversed().firstOrNull { it.optJSONObject("lk") != null && inBB(InkDraw.boundsR(it), x, y, 6f / zc) } else null; startPan(e); return true }
            // a plain tap on a table with any drawing tool types in that cell (like a spreadsheet); a drag still draws
            tbq = if (ts.tool in tbqTools && !readOnly) list().asReversed().firstOrNull { it.optString("t") == "tb" && inBB(InkDraw.boundsR(it), x, y, 0f) } else null
            when (ts.tool) {
                "pen", "hl" -> { mode = Mode.INK; requestUnbufferedDispatch(e); startInk(e, x, y) }
                "er" -> beginErase(e, x, y)
                "lz" -> { mode = Mode.LASER; requestUnbufferedDispatch(e); lzDown(x, y); onLaser?.invoke(0, x, y) }
                "sh" -> { mode = Mode.SHAPE; val p = cl2(x, y); shapeDown = floatArrayOf(r1(p[0]), r1(p[1])); liveObj = makeShape(shapeDown, shapeDown) }
                "cn" -> { mode = Mode.CN; val p = cl2(x, y); val a = pickShape(p[0], p[1], null); val o = JSONObject().put("t", "cn").put("c", inkC(ts.cn.c)).put("w", ts.cn.w.d()).put("st", ts.cnSt).put("ar", ts.cnAr)
                    o.put("x1", p[0].d()).put("y1", p[1].d()).put("x2", p[0].d()).put("y2", p[1].d()); if (a != null) { o.put("a", a.optString("id")); o.put("sa", InkConn.nearSide(a, p[0], p[1], z) ?: "") }; liveObj = o }
                "tx" -> { mode = Mode.TAPTEXT; tapObj = list().asReversed().firstOrNull { (it.optString("t") == "tx" || it.optString("t") == "st") && inBB(InkDraw.boundsR(it), x, y, 4f / zc) } }
                "st" -> { mode = Mode.TAPST; tapObj = list().asReversed().firstOrNull { it.optString("t") == "st" && inBB(InkDraw.boundsR(it), x, y, 0f) } }
                "sel" -> selDown(e, x, y)
                else -> startPan(e)
            }
            return true
        }
        if (activeId == -2) { if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) activeId = -1; return true }
        // second finger: pinch (not while the pen is drawing)
        if (act == MotionEvent.ACTION_POINTER_DOWN && e.pointerCount == 2 && fingerKind) {
            if (mode == Mode.INK || mode == Mode.SHAPE || mode == Mode.CN || mode == Mode.LASSO || mode == Mode.ERASE || mode == Mode.LASER) cancelDraw()
            if (mode == Mode.MOVE || mode == Mode.SCALE || mode == Mode.ROTATE) { endDrag(true); selChanged = false }
            if (mode == Mode.XL) xl?.abort()
            mode = Mode.PINCH; gesturing = true; directOK = !slowPage; slowFrames = 0
            pinchD = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); pinchCx = (e.getX(0) + e.getX(1)) / 2; pinchCy = (e.getY(0) + e.getY(1)) / 2
            // website startPinch(): remember the zoom, the finger gap and the page point under the fingers
            pz0 = z; pd0 = max(1f, pinchD); pwx = (pinchCx - vx) / z; pwy = (pinchCy - vy) / z
            if (testMode != 1 && (!directOK || testMode == 2)) buildOverview()
            twoDownT = e.eventTime; twoMoved = false
            return true
        }
        if (mode == Mode.PINCH) {
            if (e.pointerCount >= 2 && act == MotionEvent.ACTION_MOVE) {
                val d = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); val cx = (e.getX(0) + e.getX(1)) / 2; val cy = (e.getY(0) + e.getY(1)) / 2
                if (hypot(cx - pinchCx, cy - pinchCy) > 14 * dp || abs(d - pinchD) > 14 * dp) twoMoved = true
                if (!viewLocked) {
                    // website doPinch(): zoom = start zoom x (gap / start gap); the page point under the fingers stays under them
                    val nz = (pz0 * d / pd0).coerceIn(minZ(), maxZ())
                    z = nz; vx = cx - pwx * nz; vy = cy - pwy * nz
                    clampView(); zoomLabel(); notifySel(); invalidate()
                }
                return true
            }
            if (act == MotionEvent.ACTION_POINTER_UP && e.pointerCount == 2) {
                // a quick two-finger tap, twice, undoes
                if (!twoMoved && e.eventTime - twoDownT < 320 && ts.fg2) { if (e.eventTime - lastTap2 < 650) { lastTap2 = 0; if (undo()) onToast?.invoke("Undone") } else lastTap2 = e.eventTime }
            }
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) { val m0 = mode; mode = Mode.NONE; gesturing = false; if (m0 != Mode.INK && m0 != Mode.PAN && m0 != Mode.PINCH && m0 != Mode.NONE) cacheDirty = true; invalidate(); settleStack(); applyDeferred() }
            return true
        }
        val pi = e.findPointerIndex(activeId)
        if (pi < 0) return true
        when (act) {
            MotionEvent.ACTION_MOVE -> {
                if (hypot(e.getX(pi) - downX, e.getY(pi) - downY) > 6 * dp) moved = true
                when (mode) {
                    Mode.PAN -> if (!viewLocked) { vx = panVx + (e.getX(pi) - downX); vy = panVy + (e.getY(pi) - downY); clampView(); notifySel(); invalidate() }
                    Mode.INK -> {
                        for (h in 0 until e.historySize) feed(e, e.getHistoricalX(pi, h), e.getHistoricalY(pi, h), e.getHistoricalPressure(pi, h), e.getHistoricalEventTime(h))
                        feed(e, e.getX(pi), e.getY(pi), e.getPressure(pi), e.eventTime)
                        // hold-to-snap timer restarts only when the pen really moves (5 px)
                        if (hypot(e.getX(pi) - holdAx, e.getY(pi) - holdAy) > 5 * dp) {
                            holdAx = e.getX(pi); holdAy = e.getY(pi)
                            handler.removeCallbacks(holdRun)
                            if (snapObj != null) snapObj = null
                            if (ts.hs && ts.tool == "pen" && (live?.x?.size ?: 0) >= 16) handler.postDelayed(holdRun, 400)
                        }
                        streamLive(); invalidate()
                    }
                    Mode.ERASE -> { erasePos = floatArrayOf(e.getX(pi), e.getY(pi)); for (h in 0 until e.historySize) eraseAt(wx(e.getHistoricalX(pi, h)), wy(e.getHistoricalY(pi, h))); eraseAt(wx(e.getX(pi)), wy(e.getY(pi))); invalidate() }
                    Mode.LASER -> { val tr = curTrail; if (tr != null) { for (h in 0 until e.historySize) lzAdd(tr, wx(e.getHistoricalX(pi, h)), wy(e.getHistoricalY(pi, h)), e.getHistoricalEventTime(h)); lzAdd(tr, wx(e.getX(pi)), wy(e.getY(pi)), e.eventTime); lzNet(tr, false); onLaser?.invoke(1, wx(e.getX(pi)), wy(e.getY(pi))) }; invalidate() }
                    Mode.SHAPE -> { val p = cl2(wx(e.getX(pi)), wy(e.getY(pi))); var b = floatArrayOf(r1(p[0]), r1(p[1])); if (ts.shK == "circ" || ts.shK == "sq") { val dx = b[0] - shapeDown[0]; val dy = b[1] - shapeDown[1]; val m = max(abs(dx), abs(dy)); b = floatArrayOf(shapeDown[0] + if (dx < 0) -m else m, shapeDown[1] + if (dy < 0) -m else m) }; liveObj = makeShape(shapeDown, b); invalidate() }
                    Mode.CN -> { val lo = liveObj ?: return true; val p = cl2(wx(e.getX(pi)), wy(e.getY(pi))); lo.put("x2", p[0].d()); lo.put("y2", p[1].d()); val b = pickShape(p[0], p[1], lo.optString("a")); connTarget = b; if (b != null) { lo.put("b", b.optString("id")); lo.put("ea", InkConn.nearSide(b, p[0], p[1], z) ?: "") } else { lo.remove("b"); lo.remove("ea") }; invalidate() }
                    Mode.LASSO -> { val x = wx(e.getX(pi)); val y = wy(e.getY(pi)); if (ts.sm == "r") marquee = RectF(min(dragStart[0], x), min(dragStart[1], y), max(dragStart[0], x), max(dragStart[1], y)) else { lassoPts.add(x); lassoPts.add(y) }; invalidate() }
                    Mode.TAPTEXT -> if (tapObj == null && moved) { val p1 = cl2(wx(e.getX(pi)), wy(e.getY(pi))); val x = p1[0]; val y = p1[1]; val p0 = cl2(wx(downX), wy(downY)); txBox = RectF(min(p0[0], x), min(p0[1], y), max(p0[0], x), max(p0[1], y)); invalidate() }
                    Mode.XL -> { xl?.move(wx(e.getX(pi)), wy(e.getY(pi))); invalidate() }
                    Mode.MOVE, Mode.SCALE, Mode.ROTATE -> { selMove(wx(e.getX(pi)), wy(e.getY(pi))); invalidate() }
                    Mode.CNEND -> { val o = cnObj ?: return true; val p = wx(e.getX(pi)); val py = wy(e.getY(pi)); val other = o.optString(if (cnEnd == "a") "b" else "a"); val b = pickShape(p, py, other.ifEmpty { null }); val k = cnEnd; val fx = if (k == "a") "x1" else "x2"; val fy = if (k == "a") "y1" else "y2"
                        if (b != null) o.put(k, b.optString("id")) else o.remove(k); o.put(fx, p.d()); o.put(fy, py.d()); val sk = if (k == "a") "sa" else "ea"; if (b != null) o.put(sk, InkConn.nearSide(b, p, py, z) ?: "") else o.remove(sk); connTarget = b; if (!excl.contains(o)) { val b0 = screenBox(listOf(o)); excl.add(o); repaint(b0) }; touch(o); invalidate() }
                    else -> {}
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val up = act == MotionEvent.ACTION_UP
                val m = mode; mode = Mode.NONE; gesturing = false
                val tq = tbq; tbq = null
                if (tq != null && up && !moved && (m == Mode.INK || m == Mode.SHAPE || m == Mode.TAPTEXT || m == Mode.TAPST || m == Mode.PAN)) {
                    cancelDraw(); val p = cl2(wx(downX), wy(downY)); val h = Tbl.hit(tq, p[0], p[1]); ts.tbCell[0] = h[0]; ts.tbCell[1] = h[1]; onEditText?.invoke(tq, false); return true
                }
                when (m) {
                    Mode.INK -> if (up) finishInk() else { live = null; handler.removeCallbacks(holdRun); snapObj = null }
                    Mode.ERASE -> { if (eraseHit && erasedAny.isNotEmpty()) { onRemoved?.invoke(erasedAny.toList()) }; erasedAny.clear(); eraseHit = false; erasePos = if (e.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER) null else erasePos; if (revertTool != null) { val t = revertTool!!; revertTool = null; ts.tool = t; ts.change(); onToolSwitch?.invoke(t) } }
                    Mode.LASER -> { curTrail?.let { t -> t.pts.lastOrNull()?.let { l -> onLaser?.invoke(2, l.x, l.y) } }; lzUp() }
                    Mode.SHAPE -> { val lo = liveObj; liveObj = null; if (up && lo != null && hypot(lo.optDouble("x2") - lo.optDouble("x1"), lo.optDouble("y2") - lo.optDouble("y1")) > 3) { pushHist(); lo.put("q", System.currentTimeMillis()); lo.put("id", InkRepo.newId()); addObjFast(lo); onAdded?.invoke(lo) } }
                    Mode.CN -> { val lo = liveObj; liveObj = null; connTarget = null; if (up && lo != null && (hypot(lo.optDouble("x2") - lo.optDouble("x1"), lo.optDouble("y2") - lo.optDouble("y1")) > 8 || lo.has("b"))) { pushHist(); lo.put("id", InkRepo.newId()); lo.put("q", System.currentTimeMillis()); addObjFast(lo); onAdded?.invoke(lo) } }
                    Mode.TAPTEXT -> if (up && !moved) { val t = tapObj; if (t != null) onEditText?.invoke(t, false) else { val p = cl2(wx(downX), wy(downY)); onEditText?.invoke(mkText(p[0], p[1], 0f), true) } } else if (up && tapObj == null) { val tb = txBox; txBox = null; if (tb != null && tb.width() > ts.txS * 2) onEditText?.invoke(mkText(tb.left, tb.top, tb.width()), true); invalidate() } else txBox = null
                    Mode.TAPST -> if (up && !moved) { val t = tapObj; if (t != null) onEditText?.invoke(t, false) else { val p = cl2(wx(downX), wy(downY)); val o = JSONObject().put("t", "st").put("id", InkRepo.newId()).put("q", System.currentTimeMillis()).put("x", (p[0] - 100).d()).put("y", (p[1] - 70).d()).put("w", 200).put("h", 150).put("f", ts.stF).put("c", "#1b1b1b").put("s", ts.stS.d()).put("tx", ""); onEditText?.invoke(o, true) } }
                    Mode.LASSO -> if (up) finishLasso()
                    Mode.PAN -> { val l = panLink; panLink = null; if (up && !moved && l != null) l.optJSONObject("lk")?.let { onFollowLink?.invoke(it) } }
                    Mode.XL -> { if (up) xl?.up() else xl?.abort(); onXlTick?.invoke() }
                    Mode.MOVE, Mode.SCALE, Mode.ROTATE -> { endDrag(true); if (!moved && m == Mode.MOVE && tapObj != null && sel.size == 1 && up && sel[0] === tapObj && sel[0].optJSONObject("lk") != null) { onFollowLink?.invoke(sel[0].optJSONObject("lk")!!) } ; if (!moved && m == Mode.MOVE && up && sel.size == 1 && sel[0].optString("t") == "tb" && !readOnly) { val p = cl2(wx(downX), wy(downY)); val h = Tbl.hit(sel[0], p[0], p[1]); ts.tbCell[0] = h[0]; ts.tbCell[1] = h[1]; onEditText?.invoke(sel[0], false) }; selChanged = false }
                    Mode.CNEND -> { cnObj?.let { touch(it); onUpdated?.invoke(it); if (excl.remove(it)) repaint(screenBox(listOf(it))) }; connTarget = null; cnObj = null }
                    else -> {}
                }
                // pen strokes, shapes and connectors were painted straight onto the picture, the eraser and dragging repainted only their area: no full repaint on lift
                if (m != Mode.INK && m != Mode.ERASE && m != Mode.MOVE && m != Mode.SCALE && m != Mode.ROTATE && m != Mode.PAN && m != Mode.PINCH && m != Mode.LASER && m != Mode.LASSO && m != Mode.NONE && m != Mode.SHAPE && m != Mode.CN && m != Mode.CNEND) cacheDirty = true
                notifySel(); invalidate()
                if (m == Mode.PAN) settleStack()
                applyDeferred()
            }
        }
        return true
    }
    private var stylusEver = false
    private var revertTool: String? = null

    private fun cancelDraw() { handler.removeCallbacks(holdRun); live = null; snapObj = null; liveObj = null; connTarget = null; lassoPts.clear(); marquee = null; txBox = null; lzUp(); erasedAny.clear(); invalidate() }
    private fun startPan(e: MotionEvent) { mode = Mode.PAN; gesturing = true; panVx = vx; panVy = vy; directOK = !slowPage; slowFrames = 0; if (!directOK) buildOverview() }

    private fun makeShape(a: FloatArray, b: FloatArray): JSONObject {
        val k = ts.shK; val t = if (k == "circ") "ell" else if (k == "sq") "rect" else k
        val o = JSONObject().put("t", t).put("c", inkC(ts.sh.c)).put("w", ts.sh.w.d()).put("x1", a[0].d()).put("y1", a[1].d()).put("x2", b[0].d()).put("y2", b[1].d())
        if (t != "line" && ts.shFill.isNotEmpty()) o.put("fl", if (ts.shFill.isEmpty()) ts.shFill else dkC(ts.shFill))
        if (t == "rect" && ts.shRd > 0) o.put("rd", ts.shRd)
        if (t == "line" && ts.shCap == "butt") o.put("cp", "butt")
        return o
    }
    private fun pickShape(x: Float, y: Float, ex: String?): JSONObject? = list().asReversed().firstOrNull { it.optString("t") != "cn" && it.optString("t") != "s" && it.optString("id") != ex && inBB(InkDraw.boundsR(it), x, y, 6 / zc) }

    // ---- eraser
    private fun beginErase(e: MotionEvent, x: Float, y: Float) { eraseAudioWarned = false; mode = Mode.ERASE; eraseHit = false; erasedAny.clear(); erasePos = floatArrayOf(e.x, e.y); if (ts.tool != "er") revertTool = ts.tool; eraseAt(x, y); invalidate() }
    private var eraseAudioWarned = false
    private fun eraseAt(x: Float, y: Float) {
        val r = ts.er.w / 2f / zc
        val a = arr(); var gone: ArrayList<JSONObject>? = null
        val hit = RectF(x - r, y - r, x + r, y + r)
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (o.optString("t") == "xl" || o.optString("t") == "vo" || !ts.erOK(o) || !RectF.intersects(paintBox(o), hit) || !near(o, x, y, r)) continue
            if (InkRepo.auList(o).isNotEmpty()) { if (!eraseAudioWarned) { eraseAudioWarned = true; onToast?.invoke("This has a voice recording, so the eraser skips it. Select it and press delete to remove it.") }; continue }
            (gone ?: ArrayList<JSONObject>().also { gone = it }).add(o)
        }
        val g = gone ?: return
        if (!eraseHit) { pushHist(); eraseHit = true }
        val box = screenBox(g)
        // connectors that were glued to an erased shape keep their place
        val ids = g.map { it.optString("id") }.toSet(); val gs = java.util.Collections.newSetFromMap(IdentityHashMap<JSONObject, Boolean>()); gs.addAll(g)
        val keep = ArrayList<JSONObject>(a.length())
        for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; if (!gs.contains(o)) keep.add(o) }
        for (o in keep) if (o.optString("t") == "cn") { val ca = o.optString("a"); val cb = o.optString("b"); if ((ca in ids) || (cb in ids)) { val q = InkConn.path(o); if (ca in ids) { o.put("x1", q.a[0].d()); o.put("y1", q.a[1].d()); o.remove("a") }; if (cb in ids) { o.put("x2", q.b[0].d()); o.put("y2", q.b[1].d()); o.remove("b") }; touch(o) } }
        setList(keep); erasedAny.addAll(g); sel.removeAll(gs)
        repaint(box)
    }

    // ---- audio badges and links (website bpos/badge/badgeHit)
    private fun badgeAt(o: JSONObject, idx: Int, all: List<JSONObject>): FloatArray? {
        val L = InkRepo.auList(o); if (L.isEmpty() || o.optString("t") == "vo") return null
        if (idx > 0 && L.all { id -> (0 until idx).any { InkRepo.auList(all[it]).contains(id) } }) return null
        val b = InkDraw.boundsR(o); return floatArrayOf(b.right, b.top - 16f / zc, 13f / zc)
    }
    private fun badgeHit(x: Float, y: Float): JSONObject? {
        val all = list()
        for (i in all.indices.reversed()) { val q = badgeAt(all[i], i, all) ?: continue; if (hypot(x - q[0], y - q[1]) <= q[2] * 1.2f) return all[i] }
        return null
    }
    private val bdF = Paint(Paint.ANTI_ALIAS_FLAG); private val bdS = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private fun drawBadges(c: Canvas) {
        val all = list()
        for (i in all.indices) {
            val q = badgeAt(all[i], i, all) ?: continue
            val on = badgeOn.isNotEmpty() && badgeOn == all[i].optString("id"); val r = q[2]; val x = q[0]; val y = q[1]
            VoArt.tile(c, x - r, y - r, r * 2, on, true); VoArt.bars(c, x, y, r * .95f, r * .16f, on)
        }
    }
    fun setLinkSelected(lk: JSONObject?) { if (sel.isEmpty()) return; pushHist(); sel.forEach { if (lk != null) it.put("lk", JSONObject(lk.toString())) else it.remove("lk"); touch(it); onUpdated?.invoke(it) }; cacheDirty = true; invalidate() }

    // ---- selection tool
    private fun selDown(e: MotionEvent, x: Float, y: Float) {
        val R = (if (fingerKind) 22f else 12f) / z
        if (sel.size == 1 && sel[0].optString("t") == "cn") {
            val q = InkConn.path(sel[0])
            for (en in listOf("a", "b")) { val pt = if (en == "a") q.a else q.b; if (hypot(x - pt[0], y - pt[1]) <= R * 1.2f) { pushHist(); mode = Mode.CNEND; cnEnd = en; cnObj = sel[0]; return } }
        }
        if (sel.isNotEmpty()) {
            val F = selBB()
            val h = handles(F).firstOrNull { hypot(x - it.second[0], y - it.second[1]) <= R }
            if (h != null) {
                pushHist(); dragOrig = ArrayList(sel.map { JSONObject(it.toString()) }); dragBB = RectF(F); dragHandle = h.first
                if (h.first == "ro") { mode = Mode.ROTATE; rotA0 = atan2(y - F.centerY(), x - F.centerX()) } else mode = Mode.SCALE
                beginDrag(); return
            }
            if (inBB(F, x, y, 6 / zc)) { pushHist(); mode = Mode.MOVE; dragStart = floatArrayOf(x, y); dragOrig = ArrayList(sel.map { JSONObject(it.toString()) }); dragBB = RectF(F); tapObj = if (sel.size == 1 && sel[0].optJSONObject("lk") != null && near(sel[0], x, y, 10 / zc)) sel[0] else null; beginDrag(); return }
        }
        // a table: one touch selects it and a plain tap then types in the cell under the finger (a drag moves it)
        if (!readOnly) {
            val tbh = list().asReversed().firstOrNull { it.optString("t") == "tb" && inBB(InkDraw.boundsR(it), x, y, 4f / zc) }
            if (tbh != null) { sel.clear(); sel.add(tbh); notifySel(); val F = selBB(); pushHist(); mode = Mode.MOVE; dragStart = floatArrayOf(x, y); dragOrig = ArrayList(sel.map { JSONObject(it.toString()) }); dragBB = RectF(F); tapObj = null; beginDrag(); return }
        }
        // a fresh pick: tap = the object under the finger; drag = lasso or box
        sel.clear(); notifySel()
        mode = Mode.LASSO; lassoPts.clear(); lassoPts.add(x); lassoPts.add(y); dragStart = floatArrayOf(x, y); marquee = null
    }
    private fun finishLasso() {
        val rc = ts.sm == "r"; val a = floatArrayOf(dragStart[0], dragStart[1])
        val tap = if (rc) marquee == null || hypot(marquee!!.width(), marquee!!.height()) < 6 / zc else lassoPts.size < 6
        if (tap) { val h = pickAt(a[0], a[1]); sel.clear(); if (h != null) sel.add(h) }
        else {
            val poly: List<FloatArray> = if (rc) { val b = marquee!!; listOf(floatArrayOf(b.left, b.top), floatArrayOf(b.right, b.top), floatArrayOf(b.right, b.bottom), floatArrayOf(b.left, b.bottom)) } else { val l = ArrayList<FloatArray>(); var i = 0; while (i < lassoPts.size) { l.add(floatArrayOf(lassoPts[i], lassoPts[i + 1])); i += 2 }; l }
            sel.clear(); sel.addAll(pickArea(poly))
            // the drag can reach over the other pages shown: what it covers there is picked too (for Copy)
            xsel.clear()
            if (stackOn()) for (j in stackPages.indices) {
                if (j == stackCur) continue; val pg = stackPages[j] ?: continue; val dx = ox(j); val dy = oy(j)
                val pl = poly.map { floatArrayOf(it[0] - dx, it[1] - dy) }; val arr = pg.optJSONArray("o") ?: continue
                for (k in 0 until arr.length()) { val o = arr.optJSONObject(k) ?: continue
                    val hit = if (o.optString("t") == "s") { val a = InkDraw.ptsOf(o)?.a; if (a == null) false else { var c = 0; var i = 0; while (i < a.size) { if (pip(a[i], a[i + 1], pl)) c++; i += 2 }; c.toFloat() / (a.size / 2) >= .4f } } else { val q = InkDraw.boundsR(o); pip(q.centerX(), q.centerY(), pl) }
                    if (hit) xsel.add(Triple(j, o, floatArrayOf(dx, dy))) }
            }
            if (xsel.isNotEmpty()) onToast?.invoke("Selected on " + (xsel.map { it.first }.toSet().size + (if (sel.isNotEmpty()) 1 else 0)) + " pages. Tap Copy to copy all of it.")
        }
        if (tap) xsel.clear()
        marquee = null; lassoPts.clear(); notifySel()
    }
    private fun selMove(x: Float, y: Float) {
        var fn: (Float, Float) -> FloatArray; var sx = 1f; var sy = 1f; var da = 0f
        selChanged = true
        when (mode) {
            Mode.MOVE -> { var dx = x - dragStart[0]; var dy = y - dragStart[1]; if (!inf()) { dx = max(-dragBB.left, min(pageW() - dragBB.right, dx)); dy = max(-dragBB.top, min(pageH() - dragBB.bottom, dy)) }; fn = { a, b -> floatArrayOf(a + dx, b + dy) } }
            Mode.ROTATE -> { val cx = dragBB.centerX(); val cy = dragBB.centerY(); da = atan2(y - cy, x - cx) - rotA0; val c = cos(da); val s = sin(da); fn = { a, b -> floatArrayOf(cx + (a - cx) * c - (b - cy) * s, cy + (a - cx) * s + (b - cy) * c) } }
            else -> {
                val F = dragBB; val k = dragHandle; val L = k.contains("w"); val Rt = k.contains("e"); val N = k.contains("n"); val S = k.contains("s")
                val ax = if (L) F.right else if (Rt) F.left else F.centerX(); val ay = if (N) F.bottom else if (S) F.top else F.centerY()
                sx = if (L || Rt) (x - ax) / (((if (L) F.left else F.right) - ax).let { if (it == 0f) 1f else it }) else 1f
                sy = if (N || S) (y - ay) / (((if (N) F.top else F.bottom) - ay).let { if (it == 0f) 1f else it }) else 1f
                if (dragOrig.any { it.optString("t") == "img" }) { val u = if ((L || Rt) && (N || S)) max(abs(sx), abs(sy)) else if (L || Rt) sx else sy; sx = u; sy = u }
                else if ((L || Rt) && (N || S) && dragOrig.any { it.optString("t") == "tb" }) { val u = max(abs(sx), abs(sy)); sx = u; sy = u } // a table: corners resize like a photo, side handles change only the width or only the height
                sx = max(.03f, sx); sy = max(.03f, sy)
                val ssx = sx; val ssy = sy
                fn = { a, b -> floatArrayOf(ax + (a - ax) * ssx, ay + (b - ay) * ssy) }
            }
        }
        lastFn = fn; lastSx = sx; lastSy = sy; lastDa = da
        val m = exclM
        if (m != null && mode == Mode.MOVE) { val q = fn(0f, 0f); m.setTranslate(q[0], q[1]); return }
        if (m != null && mode == Mode.ROTATE) { m.setRotate(Math.toDegrees(da.toDouble()).toFloat(), dragBB.centerX(), dragBB.centerY()); return }
        applyDrag()
    }
    private var lastFn: ((Float, Float) -> FloatArray)? = null; private var lastSx = 1f; private var lastSy = 1f; private var lastDa = 0f
    private val exclSel = java.util.Collections.newSetFromMap(IdentityHashMap<JSONObject, Boolean>())
    private val dragPts = ArrayList<FloatArray?>()
    private fun applyDrag(real: Boolean = false) {
        val fn = lastFn ?: return
        for ((i, o) in sel.withIndex()) { val src = dragOrig.getOrNull(i) ?: continue
            val p0 = if (real) null else dragPts.getOrNull(i)
            if (p0 != null) { val n = FloatArray(p0.size); var k = 0; while (k + 1 < p0.size) { val q = fn(p0[k], p0[k + 1]); n[k] = r1(q[0]); n[k + 1] = r1(q[1]); k += 2 }; InkDraw.preview(o, n); bbCache.remove(o); continue }
             val n = JSONObject(src, src.keys().asSequence().toList().toTypedArray()); trObj(n, fn, lastSx, lastSy, lastDa); for (key in n.keys().asSequence().toList()) o.put(key, n.get(key)); touch(o) }
        for (o in excl) if (!exclSel.contains(o)) touch(o) // glued connectors follow
    }
    /** website: the page under the dragged things is painted once without them; they then move on their own layer */
    private fun beginDrag() {
        endDrag(false)
        if (sel.isEmpty()) return
        lastFn = null; exclSel.clear(); exclSel.addAll(sel)
        dragPts.clear(); sel.forEach { dragPts.add(if (it.optString("t") == "s") InkDraw.ptsOf(it)?.a else null) }
        val ids = sel.map { it.optString("id") }.toHashSet()
        val glued = list().filter { it.optString("t") == "cn" && !exclSel.contains(it) && (it.optString("a") in ids || it.optString("b") in ids) }
        val before = ArrayList<JSONObject>(sel); before.addAll(glued)
        excl.addAll(before)
        exclM = if (glued.isEmpty() && mode != Mode.SCALE && !(mode == Mode.ROTATE && sel.any { it.optString("t") == "xl" || it.optString("t") == "tb" })) Matrix() else null
        repaint(screenBox(before))
    }
    /** the finger lifted: the moved things get their real new place and only that area is repainted */
    private fun endDrag(save: Boolean) {
        if (excl.isEmpty()) return
        val before = screenBox(excl)
        if (lastFn != null) applyDrag(true)
        val objs = ArrayList<JSONObject>(excl)
        excl.clear(); exclM = null; exclSel.clear()
        objs.forEach { bbCache.remove(it) }
        val after = screenBox(objs)
        if (save && selChanged) for (o in sel) { touch(o); onUpdated?.invoke(o) }
        if (save && selChanged) for (o in objs) if (!sel.contains(o)) onUpdated?.invoke(o)
        if (before != null && after != null) after.union(before)
        repaint(after ?: before)
    }
    private fun trObj(o: JSONObject, fn: (Float, Float) -> FloatArray, sx: Float, sy: Float, da: Float) {
        val t = o.optString("t")
        if (t == "s") { val p = o.optJSONArray("p") ?: return; val n = JSONArray(); var i = 0; while (i < p.length()) { val q = fn(p.optDouble(i).toFloat(), p.optDouble(i + 1).toFloat()); n.put(r1(q[0]).d()); n.put(r1(q[1]).d()); i += 2 }; o.put("p", n); return }
        if (t == "line") { val a = fn(o.optDouble("x1").toFloat(), o.optDouble("y1").toFloat()); val b = fn(o.optDouble("x2").toFloat(), o.optDouble("y2").toFloat()); o.put("x1", a[0].d()).put("y1", a[1].d()).put("x2", b[0].d()).put("y2", b[1].d()); return }
        if (t == "cn") { if (o.isNull("a") || o.optString("a").isEmpty()) { val a = fn(o.optDouble("x1").toFloat(), o.optDouble("y1").toFloat()); o.put("x1", a[0].d()).put("y1", a[1].d()) }; if (o.isNull("b") || o.optString("b").isEmpty()) { val b = fn(o.optDouble("x2").toFloat(), o.optDouble("y2").toFloat()); o.put("x2", b[0].d()).put("y2", b[1].d()) }; return }
        if (t == "tb") { val bt = InkDraw.bounds(o)
            if (sy == 1f && sx != 1f) { Tbl.stretchW(o, sx); val t0 = fn(bt.left, bt.top); o.put("x", t0[0].toDouble()); return }
            if (sx == 1f && sy != 1f) { Tbl.stretchH(o, sy); val ay = fn(0f, 0f)[1] / (1f - sy); o.put("y", if (Math.abs(ay - bt.bottom) < .01f) ay - o.optDouble("h") else bt.top.toDouble()); return }
            val qt = fn(bt.centerX(), bt.centerY()); val f = (sx + sy) / 2; if (Math.abs(f - 1f) > 1e-4f) Tbl.scale(o, f); o.put("x", qt[0] - o.optDouble("w") / 2).put("y", qt[1] - o.optDouble("h") / 2); return }
        val b = InkDraw.bounds(o); val q = fn(b.centerX(), b.centerY())
        if (t != "xl") o.put("r", o.optDouble("r", 0.0) + da)
        if (t == "rect" || t == "ell") { val hw = b.width() / 2 * sx; val hh = b.height() / 2 * sy; o.put("x1", (q[0] - hw).d()).put("x2", (q[0] + hw).d()).put("y1", (q[1] - hh).d()).put("y2", (q[1] + hh).d()) }
        else {
            if (t == "tx") { o.put("s", max(1.0, min(200.0, Math.round(o.optDouble("s", 28.0) * (sx + sy) / 2).d()))); InkDraw.measureText(o) } else { o.put("w", (b.width() * sx).d()); o.put("h", (b.height() * sy).d()) }
            o.put("x", q[0] - o.optDouble("w") / 2); o.put("y", q[1] - o.optDouble("h") / 2)
        }
    }

    // ---- actions for the selection (called from the toolbar)
    private val clip get() = InkClip.items
    fun hasClip() = clip.isNotEmpty()
    fun selectionEmpty() = sel.isEmpty() && xsel.isEmpty()
    fun selectedAudio() = sel.sumOf { InkRepo.auList(it).size }
    fun deleteSelected() {
        if (sel.isEmpty()) return
        pushHist(); val gone = sel.toList(); val ids = gone.map { it.optString("id") }.toSet()
        for (o in list()) if (o.optString("t") == "cn" && o !in gone) { val a = o.optString("a"); val b = o.optString("b"); if (a in ids || b in ids) { val q = InkConn.path(o); if (a in ids) { o.put("x1", q.a[0].d()); o.put("y1", q.a[1].d()); o.remove("a") }; if (b in ids) { o.put("x2", q.b[0].d()); o.put("y2", q.b[1].d()); o.remove("b") }; touch(o); onUpdated?.invoke(o) } }
        setList(list().filter { it !in gone }); sel.clear(); cacheDirty = true; onRemoved?.invoke(gone); notifySel(); invalidate()
    }
    private fun remap(l: List<JSONObject>) {
        val m = HashMap<String, String>(); l.forEach { val id = InkRepo.newId(); m[it.optString("id")] = id; it.put("id", id); it.put("q", System.currentTimeMillis()) }
        l.forEach { if (it.optString("t") == "cn") { val a = m[it.optString("a")]; val b = m[it.optString("b")]; if (a != null) it.put("a", a) else it.remove("a"); if (b != null) it.put("b", b) else it.remove("b") } }
    }
    private fun translateAll(l: List<JSONObject>, dx: Float, dy: Float) { for (o in l) { val n = JSONObject(o.toString()); trObj(n, { a, b -> floatArrayOf(a + dx, b + dy) }, 1f, 1f, 0f); n.keys().asSequence().toList().forEach { k -> o.put(k, n.get(k)) }; touch(o) } }
    fun duplicateSelected() {
        if (sel.isEmpty()) return
        pushHist(); val n = sel.map { JSONObject(it.toString()) }; remap(n); translateAll(n, 24f, 24f)
        n.forEach { addObj(it); onAdded?.invoke(it) }
        sel.clear(); sel.addAll(n); notifySel(); invalidate()
    }
    /** things picked on the other pages by a drag that reached over them: (page, thing, its offset from this page) */
    private val xsel = ArrayList<Triple<Int, JSONObject, FloatArray>>()
    fun copySelected() {
        val xs = if (sel.isEmpty() && xsel.isEmpty()) return else xsel.toList()
        val all = (sel.map { Triple(stackCur, it, floatArrayOf(0f, 0f)) } + xs).sortedWith(compareBy({ it.first }, { InkDraw.boundsR(it.second).top }, { InkDraw.boundsR(it.second).left }))
        val out = all.map { (j, o, d) -> val c = JSONObject(o.toString()); if (j != stackCur) { c.put("id", InkRepo.newId()); trObj(c, { a, b -> floatArrayOf(a + d[0], b + d[1]) }, 1f, 1f, 0f) }; c }
        InkClip.set(context, out.map { it.toString() })
        val txt = all.map { it.second }.filter { (it.optString("t") == "tx" || it.optString("t") == "st") && it.optString("tx").isNotEmpty() }.joinToString("\n") { it.optString("tx") }
        if (txt.isNotEmpty()) try { clipSet(txt) } catch (e: Exception) { }
        val np = all.map { it.first }.toSet().size
        onToast?.invoke(if (out.size == 1) "Copied. Paste it on any page or note." else "Copied ${out.size} things" + (if (np > 1) " from $np pages" else "") + ". Paste them on any page or note.")
    }
    /** website A.ps(): what you copied (on any page or note) lands in the middle of the screen on this page */
    fun pasteClip() {
        InkClip.load(context)
        if (clip.isEmpty() || page == null) return
        pushHist(); val n = clip.map { JSONObject(it) }; remap(n)
        var r: RectF? = null; n.forEach { val b = RectF(InkDraw.bounds(it)); if (r == null) r = b else r!!.union(b) }
        val bb = r ?: RectF()
        val c = cl2((width / 2f - vx) / z, (height / 2f - vy) / z)
        var dx = c[0] - bb.width() / 2 - bb.left; var dy = c[1] - bb.height() / 2 - bb.top
        if (!inf()) { dx = dx.coerceIn(-bb.left, max(-bb.left, pageW() - bb.right)); dy = dy.coerceIn(-bb.top, max(-bb.top, pageH() - bb.bottom)) }
        val now = System.currentTimeMillis(); n.forEach { it.put("q", now) }
        translateAll(n, dx, dy)
        n.forEach { addObj(it); onAdded?.invoke(it) }
        sel.clear(); sel.addAll(n); notifySel(); invalidate()
    }
    fun colorSelected(c: String, final: Boolean) {
        if (sel.isEmpty()) return
        if (final) pushHist()
        sel.forEach { if (it.optString("t") == "st") it.put("f", c) else if (it.optString("t") != "img") it.put("c", inkC(c)); touch(it) }
        cacheDirty = true; invalidate(); if (final) sel.forEach { onUpdated?.invoke(it) }
    }
    /** the inside colour of the selected shapes, live while the colour wheel is open */
    fun fillSelected(c: String) { sel.forEach { if (it.optString("t") == "rect" || it.optString("t") == "ell") { it.put("fl", dkC(c)); touch(it) } }; cacheDirty = true; invalidate() }
    fun setSelectedFill(c: String) { pushHist(); sel.forEach { if (it.optString("t") == "rect" || it.optString("t") == "ell") { if (c.isEmpty()) it.remove("fl") else it.put("fl", dkC(c)); touch(it); onUpdated?.invoke(it) } }; cacheDirty = true; invalidate() }
    fun scaleWidthSelected(f: Float, orig: List<Pair<JSONObject, Float>>) { orig.forEach { (o, w) -> o.put("w", max(.5f, w * f).d()); touch(o) }; cacheDirty = true; invalidate() }
    fun finishWidth() { sel.forEach { onUpdated?.invoke(it) } }
    fun beginEditSel() { pushHist() }
    fun cycleConnector(kind: String) { pushHist(); sel.forEach { if (it.optString("t") == "cn") { if (kind == "style") it.put("st", when (it.optString("st", "s")) { "s", "" -> "e"; "e" -> "c"; else -> "s" }) else it.put("ar", when (it.optInt("ar", 1)) { 1 -> 2; 2 -> 0; else -> 1 }); touch(it); onUpdated?.invoke(it) } }; cacheDirty = true; invalidate() }
    fun order(front: Boolean) {
        if (sel.isEmpty()) return
        val sb = selBB(); val all = list()
        val hit = all.any { o -> !sel.contains(o) && o.optString("t") != "cn" && RectF.intersects(InkDraw.boundsR(o), sb) }
        if (!hit) { onToast?.invoke("Nothing overlaps it, so you would not see a change."); return }
        pushHist(); val s = all.filter { sel.contains(it) }; val r = all.filter { !sel.contains(it) }
        setList(if (front) r + s else s + r); cacheDirty = true
        // order lives in the page, so the whole page is saved again
        onReordered?.invoke(); invalidate()
    }
    var onReordered: (() -> Unit)? = null

    /** The text dialog finished. */
    fun commitText(o: JSONObject, text: String, isNew: Boolean) {
        val t = o.optString("t")
        if (text.isBlank() && t != "st") { if (!isNew) { pushHist(); setList(list().filter { it !== o }); onRemoved?.invoke(listOf(o)); cacheDirty = true; sel.remove(o); notifySel(); invalidate() } else onTypingEnd?.invoke(o.optString("id")); return }
        pushHist()
        o.put("tx", text.take(20000))
        if (t == "st") { val lines = InkDraw.wrapLines(o).size; o.put("h", max(o.optDouble("h", 150.0), lines * o.optDouble("s", 18.0) * 1.35 + 28)) } else InkDraw.measureText(o)
        touch(o)
        if (isNew) { addObj(o); onAdded?.invoke(o); if (t == "st") { sel.clear(); sel.add(o); ts.tool = "sel"; ts.change(); onToolSwitch?.invoke("sel"); notifySel() } } else onUpdated?.invoke(o)
        cacheDirty = true; invalidate()
    }
    fun setTextStyle(o: JSONObject, size: Float?, b: Boolean?, i: Boolean?, u: Boolean?) {
        pushHist(); if (size != null) o.put("s", size.d()); if (b != null) o.put("b", if (b) 1 else 0); if (i != null) o.put("i", if (i) 1 else 0); if (u != null) o.put("u", if (u) 1 else 0)
        if (o.optString("t") == "tx") InkDraw.measureText(o); touch(o); onUpdated?.invoke(o); cacheDirty = true; invalidate()
    }
    fun setSelectedTextSize(sz: Float) { pushHist(); sel.forEach { if (it.optString("t") == "tx" || it.optString("t") == "st") { it.put("s", sz.d()); if (it.optString("t") == "tx") InkDraw.measureText(it); touch(it); onUpdated?.invoke(it) } }; cacheDirty = true; invalidate() }

    fun redraw() { jsonCache.clear(); bbCache.clear(); cacheDirty = true; dkSync(); invalidate() }
    /** Move the view so a point on the page is in the middle. */
    fun centerOn(r: RectF) { vx = width / 2f - (r.centerX()) * z; vy = height / 2f - r.centerY() * z; clampView(); cacheDirty = true; notifySel(); invalidate() }

    /** Put a photo in the middle of what you are looking at, selected, so it can be moved and resized straight away. */
    fun placeImage(d: String, iw: Int, ih: Int) {
        if (iw <= 0 || ih <= 0 || page == null) return
        val vw = width / z; val vh = height / z; val k = min(min(vw * .6f / iw, vh * .6f / ih), if (inf()) 1f else 10f)
        val w = iw * k; val h = ih * k; val cxy = cl2((width / 2f - vx) / z, (height / 2f - vy) / z)
        val o = JSONObject().put("t", "img").put("q", System.currentTimeMillis()).put("id", InkRepo.newId()).put("mid", InkRepo.newId())
            .put("x", (cxy[0] - w / 2).d()).put("y", (cxy[1] - h / 2).d()).put("w", w.d()).put("h", h.d()).put("d", d)
        pushHist(); addObj(o); onAdded?.invoke(o); sel.clear(); sel.add(o); ts.tool = "sel"; ts.change(); onToolSwitch?.invoke("sel"); notifySel(); cacheDirty = true; invalidate()
    }

    /** The whole page as a picture, for sharing. */
    fun exportBitmap(scale: Float = 2f): android.graphics.Bitmap? {
        val p = page ?: return null; InkImages.ready(p.optJSONArray("o"))
        var pw = pageW(); var ph = pageH(); var ox = 0f; var oy = 0f
        if (inf()) { val l = list(); if (l.isEmpty()) return null; val r = RectF(InkDraw.bounds(l[0])); l.forEach { r.union(InkDraw.bounds(it)) }; ox = r.left - 30; oy = r.top - 30; pw = r.width() + 60; ph = r.height() + 60 }
        val sc = min(scale, 4000f / max(pw, ph))
        val bmp = android.graphics.Bitmap.createBitmap((pw * sc).toInt().coerceAtLeast(1), (ph * sc).toInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); val bg = col(p.optString("bg"), Color.BLACK); c.drawColor(bg)
        c.scale(sc, sc); c.translate(-ox, -oy)
        InkDraw.template(c, p, bg, ox, oy, ox + pw, oy + ph, sc)
        list().forEach { InkDraw.drawObj(c, it, sc) }
        return bmp
    }

    // ---- other devices
    fun remoteOp(sid: String?, j: String) {
        val op = try { JSONObject(j) } catch (e: Exception) { return }
        if (sid != null) {
            val o = findObj(sid)
            val np = op.optJSONArray("p"); val nr = op.optJSONArray("r")
            if (o == null) {
                val sp = op.optJSONObject("s")
                if (op.optInt("f", -1) != 0 || sp == null || np == null || np.length() > 4000) return
                val n = JSONObject(); n.put("t", "s"); n.put("id", sid); n.put("q", System.currentTimeMillis()); n.put("c", sp.optString("c", "#ffffff")); n.put("w", sp.optDouble("w", 3.0)); n.put("a", sp.optDouble("a", 1.0)); n.put("p", np)
                if (sp.has("k") && !sp.isNull("k")) n.put("k", sp.optString("k"))
                if (nr != null && nr.length() == np.length() / 2) n.put("pr", nr)
                arr().put(n)
            } else {
                val p = o.optJSONArray("p")
                if (p == null || np == null || p.length() != op.optInt("f", -1) || p.length() + np.length() > 20000) return
                for (i in 0 until np.length()) p.put(np.get(i))
                val pr = o.optJSONArray("pr"); if (pr != null && nr != null) for (i in 0 until nr.length()) pr.put(nr.get(i))
                touch(o)
            }
        } else {
            val ob = try { JSONObject(j) } catch (e: Exception) { return }
            val id = ob.optString("id"); if (id.isEmpty()) return
            val ex = findObj(id)
            if (ex == null) arr().put(ob)
            else { val l = list().map { x -> if (x.optString("id") == id) { val lp = x.optJSONArray("p")?.length() ?: 0; val np = ob.optJSONArray("p")?.length() ?: 0; if (np > lp || ob.optString("t") != "s") ob else x } else x }; setList(l) }
        }
        cacheDirty = true; invalidate()
    }
    fun remoteDelete(id: String) {
        val l = list(); if (l.none { it.optString("id") == id }) return
        sel.removeAll { it.optString("id") == id }; setList(l.filter { it.optString("id") != id }); cacheDirty = true; notifySel(); invalidate()
    }
    // ---- live sharing: what friends do on the page that is open
    /** friends' lines being drawn right now, and new ones that appear as if written: painted on top of the page picture, then put into it. The page itself is never painted again for them, so nothing flickers and your own pen never waits */
    private class Rsv(var o: JSONObject, val pid: String) { var x = FloatArray(64); var n = 0; var pr = FloatArray(32); var hasPr = false; var np = 0; var show = 0f; var v = 0f; var t = 0L; var at = 0L; var fin = false; val wait = ArrayList<JSONObject>() }
    private val rsv = LinkedHashMap<String, Rsv>()
    private val rsvO = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<IdKey, Boolean>()).let { s -> object { fun isNotEmpty() = s.isNotEmpty(); fun contains(o: JSONObject) = s.contains(IdKey(o)); fun add(o: JSONObject) { s.add(IdKey(o)) }; fun remove(o: JSONObject) { s.remove(IdKey(o)) } } }
    private class IdKey(val o: JSONObject) { override fun hashCode() = System.identityHashCode(o); override fun equals(other: Any?) = other is IdKey && other.o === o }
    fun liveId(): String? = live?.id
    /** a page of the stack that is not the one being edited was changed by a friend */
    fun otherPage() { if (stackOn()) { cacheDirty = true; invalidate() } }
    fun liveShow(gone: Set<String>, put: List<JSONObject>, one: Boolean) {
        val p = page ?: return; val pid = p.optString("id"); val ids = HashSet(gone); put.forEach { ids.add(it.optString("id")) }
        val old = if (ids.isEmpty()) emptyList() else list().filter { it.optString("id") in ids }; val had = HashSet<String>(); old.forEach { had.add(it.optString("id")) }
        val box = screenBox(old); var full = old.any { it.optString("t") == "cn" }; val s0 = sel.size; sel.removeAll { it.optString("id") in gone }; old.forEach { touch(it) }
        val res = LiveCore.put(p, gone, put); gone.forEach { LiveUndo.note(pid, it, null) }; val paint = ArrayList<JSONObject>()
        for (o in res) {
            touch(o); val id = o.optString("id"); LiveUndo.note(pid, id, js(o)); if (o.optString("t") == "cn") full = true
            if (one && id !in had && o.optString("t") == "s" && syN < 0 && isShown && !(hid.isNotEmpty() && hid.contains(o.optString("c").lowercase()))) {
                val a = InkDraw.ptsOf(o); if (a == null) { paint.add(o); continue }
                val e = rsv[id] ?: Rsv(o, pid).also { rsv[id] = it }; val was = e.show; e.o = o; e.x = a.a; e.n = a.a.size / 2; e.hasPr = a.pr != null; if (a.pr != null) e.pr = a.pr; e.fin = true; e.show = min(was, e.n.toFloat())
                e.v = max(.02f, (e.n - e.show) / (if (was > 0f) 160f else min(380f, 60f + e.n * 4f))); if (e.t == 0L) e.t = android.os.SystemClock.uptimeMillis(); rsvO.add(o)
            } else { rsv.remove(id)?.let { rsvO.remove(it.o) }; paint.add(o) }
        }
        if (!full && (old.any { it.optString("t") == "tx" } || paint.any { it.optString("t") == "tx" })) full = true // the letters of another device can be a little wider than its text box says
        if (!full && excl.isEmpty() && list().any { it.optString("t") == "cn" }) full = true // connectors follow other things
        if (full) cacheDirty = true else { val b2 = screenBox(paint); if (box != null && b2 != null) box.union(b2); val b = box ?: b2; if (b != null) repaint(b) }
        if (s0 != sel.size || (sel.isNotEmpty() && res.any { it in sel })) notifySel(); xl?.let { onXlTick?.invoke() }; invalidate()
    }
    /** a piece of a line a friend is drawing right now */
    fun livePart(op: JSONObject) {
        val pid = page?.optString("id") ?: return; val id = op.optString("id"); if (id.isEmpty() || findObj(id) != null) return; val now = android.os.SystemClock.uptimeMillis()
        val e = rsv[id] ?: run {
            val sp = op.optJSONObject("s"); if (op.optInt("f", -1) != 0 || sp == null || rsv.size > 30) return
            val o = LiveFmt.sane(JSONObject().put("t", "s").put("id", id).put("q", 0).put("c", sp.opt("c")).put("w", sp.opt("w")).put("a", sp.opt("a")).put("k", sp.opt("k")).put("p", JSONArray()), true, true) ?: return
            Rsv(o, pid).also { it.hasPr = op.optJSONArray("r") != null; it.t = now; rsv[id] = it }
        }
        if (e.fin) return; e.wait.add(op); e.wait.sortBy { it.optInt("f") }
        while (e.wait.isNotEmpty() && e.wait[0].optInt("f") <= e.n * 2) {
            val w = e.wait.removeAt(0); val a = w.optJSONArray("p") ?: continue; val m = min(8000, a.length()); val f = w.optInt("f") / 2; if (f < 0 || f + m / 2 > 60000) continue
            if (e.x.size < 2 * f + m) e.x = e.x.copyOf(max(e.x.size * 2, 2 * f + m)); for (i in 0 until m) e.x[2 * f + i] = a.optDouble(i, 0.0).toFloat().let { if (it.isNaN()) 0f else it }; e.n = f + m / 2
            val r = w.optJSONArray("r"); if (e.hasPr) { if (r == null || r.length() != m / 2) e.hasPr = false else { if (e.pr.size < e.n) e.pr = e.pr.copyOf(max(e.pr.size * 2, e.n)); for (i in 0 until m / 2) e.pr[f + i] = r.optDouble(i, 0.0).toFloat().coerceIn(0f, 200f) } }
        }
        e.at = now; e.v = max(.02f, (e.n - e.show) / 420f); invalidate()
    }
    fun livePartEnd(id: String?) { if (id == null) { if (rsv.isEmpty()) return; rsv.values.forEach { rsvO.remove(it.o) }; rsv.clear(); cacheDirty = true } else { val e = rsv[id] ?: return; if (e.fin && findObj(id) != null) return; rsv.remove(id); rsvO.remove(e.o) }; invalidate() }
    private fun drawRsv(c: Canvas) {
        if (rsv.isEmpty()) return; val pid = page?.optString("id"); val now = android.os.SystemClock.uptimeMillis(); val l = rsv.entries.iterator(); val done = ArrayList<JSONObject>(); var lost = false
        while (l.hasNext()) {
            val e = l.next().value; if (e.pid != pid) { l.remove(); rsvO.remove(e.o); lost = lost || e.fin; continue }
            e.show = min(e.n.toFloat(), e.show + e.v * min(100L, now - e.t)); e.t = now
            if (!e.fin && now - e.at > 8000) { l.remove(); continue }
            if (e.fin && e.show >= e.n - .01f) { l.remove(); rsvO.remove(e.o); done.add(e.o); if (findObj(e.o.optString("id")) != null) InkDraw.drawObj(c, e.o, z); continue }
            val n = max(1, e.show.toInt()); if (e.n < 1 || (n < 2 && e.n < 2 && !e.fin)) continue
            val a = if (n == 1) floatArrayOf(e.x[0], e.x[1], e.x[0], e.x[1]) else e.x.copyOf(2 * n); val q = if (e.hasPr) FloatArray(a.size / 2) { e.pr[min(it, n - 1)] } else FloatArray(0)
            inkOn(c, e.o, a, q)
        }
        // a finished line goes into the page picture; it is on this layer until then, so it never blinks
        if (done.isNotEmpty()) stamp(done); if (lost) { cacheDirty = true }
        if (rsv.isNotEmpty() || done.isNotEmpty() || lost) postInvalidateOnAnimation()
    }
    /** the first part of a line, painted the way the whole line will look */
    private fun inkOn(c: Canvas, o: JSONObject, a: FloatArray, q: FloatArray) {
        val k = o.optString("k"); val cs = o.optString("c", "#ffffff"); val w = o.optDouble("w", 3.0).toFloat(); val al = o.optDouble("a", 1.0).toFloat(); val pr = if (q.isEmpty()) null else q
        ovF.color = if (k == "pl") InkDraw.plCol(cs, col(cs)) else col(cs); ovF.alpha = (al * 255).toInt()
        if (k == "cal") { val r = InkDraw.calGeo(a, pr, w); c.drawPath(r.p, ovF); c.drawPath(r.d, ovF) }
        else if (k == "ink" || k == "pl") { val r = InkDraw.ribGeo(a, pr, w, k); c.drawPath(r.p, ovF); c.drawPath(r.d, ovF) }
        else if (k == "brush") { val (p, bri) = InkDraw.brushPaths(a, pr, w); c.drawPath(p, ovF); if (bri != null) { ovP.color = col(cs); ovP.alpha = (255 * .3f).toInt(); ovP.strokeWidth = max(.5f, w * .05f); ovP.strokeCap = Paint.Cap.BUTT; c.drawPath(bri, ovP); ovP.strokeCap = Paint.Cap.ROUND } }
        else { ovP.color = col(cs); ovP.alpha = (al * 255).toInt(); ovP.strokeWidth = w; c.drawPath(InkDraw.plainPath(a), ovP) }
    }
    private fun stamp(l: List<JSONObject>) {
        val b = cache; if (b == null || cacheDirty || rendering || cz != z || cvx != vx || cvy != vy) { cacheDirty = true; return }
        gen++; val c = Canvas(b); c.save(); c.translate(cvx, cvy); c.scale(cz, cz); if (!inf()) c.clipRect(0f, 0f, pageW(), pageH())
        for (o in l) if (findObj(o.optString("id")) === o) InkDraw.drawObj(c, o, cz, o === editingObj); c.restore()
    }
    /** words being typed (a copy of the text with what is in the box now) */
    var onTyping: ((JSONObject) -> Unit)? = null
    /** a new text box was closed with nothing in it */
    var onTypingEnd: ((String) -> Unit)? = null
    fun typing(o: JSONObject, text: String) {
        val f = onTyping ?: return; if (text.isBlank()) return; val c = JSONObject(o.toString()); c.put("tx", text.take(20000))
        if (c.optString("t") == "st") c.put("h", max(c.optDouble("h", 150.0), InkDraw.wrapLines(c).size * c.optDouble("s", 18.0) * 1.35 + 28)) else InkDraw.measureText(c); f(c)
    }
    fun remoteLaser(op: JSONObject) {
        val now = lzNow(); val id = op.optString("id").take(24)
        var s = trails.firstOrNull { it.id == id && it.rt >= 0 }
        if (s == null) {
            val st = op.optJSONObject("s") ?: return; if (trails.size > 40) return
            val c = st.optString("c")
            s = Trail(id, op.optString("pg"), if (Regex("^#[0-9a-fA-F]{6}$").matches(c)) c else "#ff3b30", st.optDouble("w", 6.0).toFloat().let { if (it.isNaN()) 6f else it }.coerceIn(1f, 60f), if (st.optString("m") == "h") "h" else "f")
            s.rt = now; trails.add(s)
        }
        val p = op.optJSONArray("p"); val n = min(800, (p?.length() ?: 0) / 2)
        val d = op.optDouble("d", 0.0).let { if (it.isNaN()) 0.0 else it }
        for (i in 0 until n) lzAdd(s, p!!.optDouble(2 * i, 0.0).toFloat(), p.optDouble(2 * i + 1, 0.0).toFloat(), now - (if (n > 1) ((n - 1 - i) * (if (d > 0) minOf(2000.0, d) / (n - 1) else 14.0)).toLong() else 0L))
        s.rt = now; if (op.optInt("e") == 1) { s.on = false; s.end = now }
        invalidate()
    }
    private var deferredRemote: Pair<String, () -> JSONArray>? = null
    /** another device sent a newer page: apply it now, or right after the stroke that is being drawn ends (never throw it away) */
    /** Another device's copy of page `pid` arrived. It is only ever put on that same page: if another page is on screen by now (or comes up before a drawing in progress ends), it is dropped, never written onto the wrong page. */
    fun replaceObjects(pid: String, build: () -> JSONArray) { if (page?.optString("id") != pid) { if (deferredRemote?.first == pid) deferredRemote = null; return }; if (live != null || mode != Mode.NONE) { deferredRemote = pid to build; return }; deferredRemote = null; page?.put("o", build()); jsonCache.clear(); sel.clear(); cacheDirty = true; notifySel(); invalidate() }
    fun applyDeferred() { val d = deferredRemote ?: return; if (live == null && mode == Mode.NONE) replaceObjects(d.first, d.second) }
}

/** One copy that every page and every note shares (and that survives closing the app), like the website's clipboard. */
object InkClip {
    val items = ArrayList<String>()
    private val revS = androidx.compose.runtime.mutableIntStateOf(0)
    var rev: Int get() = revS.intValue; set(v) { revS.intValue = v }
    private var loaded = false
    fun load(ctx: android.content.Context) {
        if (loaded) return; loaded = true
        try { val j = ctx.getSharedPreferences("inkclip", 0).getString("c", null) ?: return; val a = org.json.JSONArray(j); items.clear(); for (i in 0 until a.length()) items.add(a.getString(i)); rev++ } catch (e: Exception) { }
    }
    fun set(ctx: android.content.Context, l: List<String>) {
        loaded = true; items.clear(); items.addAll(l); rev++
        try { ctx.getSharedPreferences("inkclip", 0).edit().putString("c", org.json.JSONArray(l).toString()).apply() } catch (e: Exception) { }
    }
}
