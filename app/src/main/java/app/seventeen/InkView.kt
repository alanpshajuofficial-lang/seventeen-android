package app.seventeen

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Draws one Ink page (the same objects the website uses) and lets a pen draw on it. */
class InkView(ctx: Context) : View(ctx) {
    var page: JSONObject? = null
        set(v) { field = v; undo.clear(); live = null; selected = null; cacheDirty = true; fitPage(); invalidate() }
    var tool = "pen"
    var color = "#ffffff"
    var penW = 3f
    var fingerDraws = false
    var onAdded: ((JSONObject) -> Unit)? = null
    var onRemoved: ((List<JSONObject>) -> Unit)? = null

    private var scale = 1f; private var tx = 0f; private var ty = 0f
    private var cache: Bitmap? = null; private var cacheDirty = true
    private var live: MutableList<Float>? = null
    private var liveHl = false
    private var liveId = ""
    private val livePath = Path()
    private var lpx = 0f; private var lpy = 0f; private var lmx = 0f; private var lmy = 0f
    private var lastSent = 0; private var lastSendT = 0L
    var onLive: ((String, List<Float>, Boolean, Boolean) -> Unit)? = null
    private val undo = ArrayList<() -> Unit>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var gesture = false
    private var lastDist = 0f; private var lastMx = 0f; private var lastMy = 0f; private var lastX = 0f; private var lastY = 0f
    private var erasedNow: MutableList<JSONObject>? = null

    private fun col(s: String?, d: Int = Color.WHITE): Int = try { Color.parseColor(s) } catch (e: Exception) { d }

    fun fitPage() {
        val p = page ?: return
        if (width0() == 0) return
        val pw = p.optDouble("w", 0.0).toFloat(); val ph = p.optDouble("h", 0.0).toFloat()
        if (pw <= 0 || ph <= 0) { scale = 1f; tx = 0f; ty = 0f; return }
        scale = min(width0() / pw, height0() / ph) * 0.98f
        tx = (width0() - pw * scale) / 2; ty = (height0() - ph * scale) / 2
        cacheDirty = true
    }
    private fun width0() = this.width
    private fun height0() = this.height
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { cache = null; cacheDirty = true; fitPage() }
    fun refit() { fitPage(); invalidate() }

    fun undoLast(): Boolean { if (undo.isEmpty()) return false; undo.removeAt(undo.size - 1)(); cacheDirty = true; invalidate(); return true }

    private fun objs(): JSONArray { val p = page ?: return JSONArray(); var a = p.optJSONArray("o"); if (a == null) { a = JSONArray(); p.put("o", a) }; return a }

    // ---------- drawing ----------
    private fun renderCache() {
        val w = width; val h = height
        if (w <= 0 || h <= 0) return
        var b = cache
        if (b == null || b.width != w || b.height != h) { b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); cache = b }
        val c = Canvas(b)
        val p = page
        val bg = col(p?.optString("bg"), Color.BLACK)
        c.drawColor(Color.parseColor("#0a0a0a"))
        if (p == null) return
        c.save(); c.translate(tx, ty); c.scale(scale, scale)
        val pw = p.optDouble("w", 0.0).toFloat(); val ph = p.optDouble("h", 0.0).toFloat()
        val inf = pw <= 0 || ph <= 0
        val x0 = if (inf) -tx / scale else 0f; val y0 = if (inf) -ty / scale else 0f
        val x1 = if (inf) (w - tx) / scale else pw; val y1 = if (inf) (h - ty) / scale else ph
        fill.color = bg; c.drawRect(x0, y0, x1, y1, fill)
        c.save(); c.clipRect(x0, y0, x1, y1)
        template(c, p, bg, x0, y0, x1, y1)
        val a = objs()
        for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; drawObj(c, o) }
        c.restore(); c.restore()
        cacheDirty = false
    }

    private fun template(c: Canvas, p: JSONObject, bg: Int, x0: Float, y0: Float, x1: Float, y1: Float) {
        val tp = p.optString("tp", "b"); val sp = max(12f, p.optDouble("sp", 32.0).toFloat())
        if (tp == "b") return
        val light = Color.luminance(bg) > 0.5f
        val lc = if (light) Color.argb(60, 0, 0, 0) else Color.argb(50, 255, 255, 255)
        paint.color = lc; paint.strokeWidth = 1f / scale; paint.alpha = Color.alpha(lc)
        val sx = (kotlin.math.floor(x0 / sp) * sp); val sy = (kotlin.math.floor(y0 / sp) * sp)
        if (tp == "l" || tp == "g") { var y = sy; while (y <= y1) { c.drawLine(x0, y, x1, y, paint); y += sp } }
        if (tp == "g") { var x = sx; while (x <= x1) { c.drawLine(x, y0, x, y1, paint); x += sp } }
        if (tp == "d") { fill.color = lc; var y = sy; while (y <= y1) { var x = sx; while (x <= x1) { c.drawCircle(x, y, 1.2f / scale.coerceAtMost(1f) , fill); x += sp }; y += sp } }
    }

    private fun drawObj(c: Canvas, o: JSONObject) {
        val a = o.optDouble("a", 1.0).toFloat()
        val t = o.optString("t")
        paint.alpha = 255; paint.style = Paint.Style.STROKE
        val cc = col(o.optString("c"), Color.WHITE)
        paint.color = cc; paint.alpha = (a * 255).toInt().coerceIn(0, 255)
        paint.strokeWidth = o.optDouble("w", 3.0).toFloat().coerceAtLeast(0.5f)
        val rot = o.optDouble("r", 0.0).toFloat()
        c.save()
        if (rot != 0f) { val bx = bounds(o); c.rotate(Math.toDegrees(rot.toDouble()).toFloat(), bx.centerX(), bx.centerY()) }
        when (t) {
            "s" -> strokePath(c, o.optJSONArray("p"))
            "line" -> c.drawLine(o.optDouble("x1").toFloat(), o.optDouble("y1").toFloat(), o.optDouble("x2").toFloat(), o.optDouble("y2").toFloat(), paint)
            "rect" -> c.drawRect(minOf(o.optDouble("x1"), o.optDouble("x2")).toFloat(), minOf(o.optDouble("y1"), o.optDouble("y2")).toFloat(), maxOf(o.optDouble("x1"), o.optDouble("x2")).toFloat(), maxOf(o.optDouble("y1"), o.optDouble("y2")).toFloat(), paint)
            "ell" -> c.drawOval(RectF(minOf(o.optDouble("x1"), o.optDouble("x2")).toFloat(), minOf(o.optDouble("y1"), o.optDouble("y2")).toFloat(), maxOf(o.optDouble("x1"), o.optDouble("x2")).toFloat(), maxOf(o.optDouble("y1"), o.optDouble("y2")).toFloat()), paint)
            "tx", "st" -> {
                val x = o.optDouble("x").toFloat(); val y = o.optDouble("y").toFloat(); val w = o.optDouble("w", 200.0).toFloat(); val h = o.optDouble("h", 40.0).toFloat()
                if (t == "st") { fill.color = col(o.optString("f"), Color.parseColor("#fff3a3")); c.drawRoundRect(RectF(x, y, x + w, y + h), 8f, 8f, fill) }
                val tp = TextPaint2(o); drawText(c, o.optString("tx"), x + (if (t == "st") 10f else 0f), y, w - (if (t == "st") 20f else 0f), tp)
            }
            else -> {
                val bx = bounds(o)
                if (bx.width() > 0 && bx.height() > 0) { paint.color = Color.argb(120, 150, 150, 160); paint.strokeWidth = 1.5f / scale; c.drawRect(bx, paint) }
            }
        }
        c.restore()
    }

    private fun TextPaint2(o: JSONObject): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = o.optDouble("s", 24.0).toFloat(); color = col(o.optString("c"), Color.WHITE)
        typeface = Typeface.create(Typeface.SANS_SERIF, if (o.optInt("b") == 1 && o.optInt("i") == 1) Typeface.BOLD_ITALIC else if (o.optInt("b") == 1) Typeface.BOLD else if (o.optInt("i") == 1) Typeface.ITALIC else Typeface.NORMAL)
    }
    private fun drawText(c: Canvas, text: String, x: Float, y: Float, w: Float, p: Paint) {
        var yy = y + p.textSize
        for (line in text.split("\n")) {
            var cur = ""
            for (word in line.split(" ")) {
                val t = if (cur.isEmpty()) word else "$cur $word"
                if (p.measureText(t) > w && cur.isNotEmpty()) { c.drawText(cur, x, yy, p); yy += p.textSize * 1.25f; cur = word } else cur = t
            }
            c.drawText(cur, x, yy, p); yy += p.textSize * 1.25f
        }
    }

    private fun strokePath(c: Canvas, pts: JSONArray?) {
        if (pts == null) return
        val n = pts.length() / 2
        if (n == 0) return
        if (n == 1) { fill.color = paint.color; fill.alpha = paint.alpha; c.drawCircle(pts.optDouble(0).toFloat(), pts.optDouble(1).toFloat(), paint.strokeWidth / 2, fill); return }
        val path = Path()
        path.moveTo(pts.optDouble(0).toFloat(), pts.optDouble(1).toFloat())
        for (i in 1 until n - 1) {
            val x = pts.optDouble(2 * i).toFloat(); val y = pts.optDouble(2 * i + 1).toFloat()
            val nx = pts.optDouble(2 * i + 2).toFloat(); val ny = pts.optDouble(2 * i + 3).toFloat()
            path.quadTo(x, y, (x + nx) / 2, (y + ny) / 2)
        }
        path.lineTo(pts.optDouble(2 * n - 2).toFloat(), pts.optDouble(2 * n - 1).toFloat())
        c.drawPath(path, paint)
    }

    private fun bounds(o: JSONObject): RectF {
        val t = o.optString("t")
        if (t == "s") {
            val p = o.optJSONArray("p") ?: return RectF()
            var a = Float.MAX_VALUE; var b = Float.MAX_VALUE; var c = -Float.MAX_VALUE; var d = -Float.MAX_VALUE
            for (i in 0 until p.length() / 2) { val x = p.optDouble(2 * i).toFloat(); val y = p.optDouble(2 * i + 1).toFloat(); a = min(a, x); c = max(c, x); b = min(b, y); d = max(d, y) }
            return RectF(a, b, c, d)
        }
        if (o.has("x1")) return RectF(min(o.optDouble("x1"), o.optDouble("x2")).toFloat(), min(o.optDouble("y1"), o.optDouble("y2")).toFloat(), max(o.optDouble("x1"), o.optDouble("x2")).toFloat(), max(o.optDouble("y1"), o.optDouble("y2")).toFloat())
        val x = o.optDouble("x").toFloat(); val y = o.optDouble("y").toFloat()
        return RectF(x, y, x + o.optDouble("w").toFloat(), y + o.optDouble("h").toFloat())
    }

    override fun onDraw(canvas: Canvas) {
        if (cacheDirty || cache == null) renderCache()
        cache?.let { canvas.drawBitmap(it, 0f, 0f, null) }
        val sa = shapeA; val sb = shapeB
        if (sa != null && sb != null) {
            canvas.save(); canvas.translate(tx, ty); canvas.scale(scale, scale)
            paint.style = Paint.Style.STROKE; paint.color = col(color); paint.alpha = 255; paint.strokeWidth = penW
            when (tool) { "line" -> canvas.drawLine(sa[0], sa[1], sb[0], sb[1], paint); "rect" -> canvas.drawRect(min(sa[0], sb[0]), min(sa[1], sb[1]), max(sa[0], sb[0]), max(sa[1], sb[1]), paint); else -> canvas.drawOval(RectF(min(sa[0], sb[0]), min(sa[1], sb[1]), max(sa[0], sb[0]), max(sa[1], sb[1])), paint) }
            canvas.restore()
        }
        val so = selected
        if (so != null) {
            val bx = bounds(so); bx.inset(-6f / scale, -6f / scale)
            canvas.save(); canvas.translate(tx, ty); canvas.scale(scale, scale)
            paint.style = Paint.Style.STROKE; paint.color = Color.parseColor("#7C9CFF"); paint.alpha = 255; paint.strokeWidth = 1.5f / scale
            paint.pathEffect = DashPathEffect(floatArrayOf(6f / scale, 4f / scale), 0f); canvas.drawRect(bx, paint); paint.pathEffect = null
            canvas.restore()
        }
        val l = live
        if (l != null && l.size >= 2) {
            canvas.save(); canvas.translate(tx, ty); canvas.scale(scale, scale)
            paint.style = Paint.Style.STROKE; paint.color = col(color); paint.alpha = if (liveHl) 97 else 255; paint.strokeWidth = if (liveHl) max(penW, 14f) else penW
            canvas.drawPath(livePath, paint); canvas.drawLine(lmx, lmy, lpx, lpy, paint)
            canvas.restore()
        }
    }

    // ---------- touch ----------
    private fun wx(x: Float) = (x - tx) / scale
    private fun wy(y: Float) = (y - ty) / scale
    var onUpdated: ((JSONObject) -> Unit)? = null
    var onAskText: ((String, Float, Float) -> Unit)? = null
    var onSelection: ((JSONObject?) -> Unit)? = null
    var selected: JSONObject? = null
        private set
    private var shapeA: FloatArray? = null; private var shapeB: FloatArray? = null
    private var moved = false; private var before: JSONObject? = null
    private var downX = 0f; private var downY = 0f

    private fun select(o: JSONObject?) { selected = o; onSelection?.invoke(o); invalidate() }
    fun clearSelection() { if (selected != null) select(null) }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val stylus = e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS
        val eraserEnd = e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER
        if (e.pointerCount >= 2) {
            live = null; shapeA = null; shapeB = null
            val d = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); val mx = (e.getX(0) + e.getX(1)) / 2; val my = (e.getY(0) + e.getY(1)) / 2
            if (!gesture || e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) { gesture = true; lastDist = d; lastMx = mx; lastMy = my }
            else {
                val k = (d / lastDist).coerceIn(0.5f, 2f); val ns = (scale * k).coerceIn(0.1f, 8f); val kk = ns / scale
                tx = mx - (lastMx - tx) * kk; ty = my - (lastMy - ty) * kk; scale = ns
                lastDist = d; lastMx = mx; lastMy = my
                cacheDirty = true; invalidate()
            }
            return true
        }
        if (gesture) { if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) gesture = false; if (e.actionMasked != MotionEvent.ACTION_DOWN) return true else gesture = false }
        val draws = stylus || eraserEnd || fingerDraws
        val shape = tool == "line" || tool == "rect" || tool == "ell"
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (stylus) requestUnbufferedDispatch(e)
                lastX = e.x; lastY = e.y; downX = e.x; downY = e.y; moved = false
                if (draws) {
                    if (tool == "eraser" || eraserEnd) { erasedNow = ArrayList(); erase(wx(e.x), wy(e.y)) }
                    else if (shape) { shapeA = floatArrayOf(r1(wx(e.x)), r1(wy(e.y))); shapeB = shapeA }
                    else if (tool == "sel") {
                        val o = pick(wx(e.x), wy(e.y)); select(o); before = o?.let { JSONObject(it.toString()) }
                    }
                    else if (tool == "pen" || tool == "hl") { liveHl = tool == "hl"; liveId = InkRepo.newId(); lastSent = 0; lastSendT = 0L; val x0 = r1(wx(e.x)); val y0 = r1(wy(e.y)); live = arrayListOf(x0, y0); livePath.reset(); livePath.moveTo(x0, y0); lpx = x0; lpy = y0; lmx = x0; lmy = y0; invalidate() }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!draws) { tx += e.x - lastX; ty += e.y - lastY; lastX = e.x; lastY = e.y; cacheDirty = true; invalidate(); return true }
                if (hypot(e.x - downX, e.y - downY) > 6f) moved = true
                val l = live
                if (l != null) {
                    for (h in 0 until e.historySize) addLive(l, r1(wx(e.getHistoricalX(h))), r1(wy(e.getHistoricalY(h))))
                    addLive(l, r1(wx(e.x)), r1(wy(e.y)))
                    streamLive(l)
                    invalidate()
                } else if (erasedNow != null) { for (h in 0 until e.historySize) erase(wx(e.getHistoricalX(h)), wy(e.getHistoricalY(h))); erase(wx(e.x), wy(e.y)) }
                else if (shapeA != null) { shapeB = floatArrayOf(r1(wx(e.x)), r1(wy(e.y))); invalidate() }
                else if (tool == "sel" && selected != null) {
                    val dx = (e.x - lastX) / scale; val dy = (e.y - lastY) / scale
                    translate(selected!!, dx, dy); lastX = e.x; lastY = e.y; cacheDirty = true; invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val up = e.actionMasked == MotionEvent.ACTION_UP
                val l = live
                if (l != null && up) commitStroke(l)
                live = null
                val sa = shapeA; val sb = shapeB
                if (sa != null && sb != null && up && hypot(sb[0] - sa[0], sb[1] - sa[1]) > 4f / scale) commitShape(sa, sb)
                shapeA = null; shapeB = null
                if (tool == "sel" && selected != null && moved && up) {
                    val o = selected!!; val prev = before
                    onUpdated?.invoke(o)
                    if (prev != null) undo.add { restore(o.optString("id"), prev); onUpdated?.invoke(prev) }
                }
                if ((tool == "text" || tool == "sticky") && up && !moved && draws) onAskText?.invoke(tool, wx(e.x), wy(e.y))
                val er = erasedNow
                if (er != null && er.isNotEmpty()) { onRemoved?.invoke(er); val copy = er.toList(); undo.add { val a = objs(); copy.forEach { a.put(it) }; onAdded?.let { f -> copy.forEach { f(it) } } } }
                erasedNow = null
                invalidate()
            }
        }
        return true
    }

    private fun addLive(l: MutableList<Float>, x: Float, y: Float) {
        l.add(x); l.add(y)
        val mx = (lpx + x) / 2; val my = (lpy + y) / 2
        livePath.quadTo(lpx, lpy, mx, my); lmx = mx; lmy = my; lpx = x; lpy = y
    }
    /** Every moment or so, hand the new part of the stroke to the other devices, so they see it while you draw. */
    private fun streamLive(l: List<Float>) {
        val now = System.currentTimeMillis()
        if (now - lastSendT < 110 || l.size - lastSent < 4) return
        val first = lastSent == 0
        onLive?.invoke(liveId, l.subList(lastSent, l.size).toList(), first, liveHl)
        lastSent = l.size; lastSendT = now
    }

    private fun findObj(id: String): JSONObject? { val a = objs(); for (i in 0 until a.length()) { val o = a.optJSONObject(i); if (o != null && o.optString("id") == id) return o }; return null }
    /** A stroke (or a piece of one) drawn on another device of yours, shown the moment it arrives. */
    fun remoteOp(sid: String?, j: String) {
        val op = try { JSONObject(j) } catch (e: Exception) { return }
        if (sid != null) {
            val o = findObj(sid)
            if (o == null) {
                val sp = op.optJSONObject("s"); val np = op.optJSONArray("p")
                if (op.optInt("f", -1) != 0 || sp == null || np == null || np.length() > 4000) return
                val n = JSONObject(); n.put("t", "s"); n.put("id", sid); n.put("q", System.currentTimeMillis()); n.put("c", sp.optString("c", "#ffffff")); n.put("w", sp.optDouble("w", 3.0)); n.put("a", sp.optDouble("a", 1.0)); n.put("p", np)
                if (sp.has("k") && !sp.isNull("k")) n.put("k", sp.optString("k"))
                objs().put(n)
            } else {
                val p = o.optJSONArray("p"); val np = op.optJSONArray("p")
                if (p == null || np == null || p.length() != op.optInt("f", -1) || p.length() + np.length() > 20000) return
                for (i in 0 until np.length()) p.put(np.get(i))
            }
        } else {
            val ob = try { JSONObject(j) } catch (e: Exception) { return }
            val id = ob.optString("id"); if (id.isEmpty()) return
            val ex = findObj(id)
            if (ex == null) objs().put(ob)
            else { val a = objs(); val n = JSONArray(); for (i in 0 until a.length()) { val x = a.optJSONObject(i) ?: continue; if (x.optString("id") == id) { val lp = x.optJSONArray("p")?.length() ?: 0; val np = ob.optJSONArray("p")?.length() ?: 0; n.put(if (np > lp || ob.optString("t") != "s") ob else x) } else n.put(x) }; page?.put("o", n) }
        }
        cacheDirty = true; invalidate()
    }
    /** The page was saved by another device: take its objects, then put my not-yet-saved changes on top. */
    fun replaceObjects(a: JSONArray) { if (live != null) return; page?.put("o", a); selected = null; cacheDirty = true; invalidate() }

    private fun restore(id: String, prev: JSONObject) {
        val a = objs(); val n = JSONArray()
        for (i in 0 until a.length()) { val x = a.optJSONObject(i); if (x != null && x.optString("id") == id) n.put(prev) else if (x != null) n.put(x) }
        page?.put("o", n); if (selected?.optString("id") == id) select(prev)
    }

    private fun translate(o: JSONObject, dx: Float, dy: Float) {
        if (o.optString("t") == "s") {
            val p = o.optJSONArray("p") ?: return; val n = JSONArray()
            for (i in 0 until p.length() / 2) { n.put(Math.round((p.optDouble(2 * i) + dx) * 10) / 10.0); n.put(Math.round((p.optDouble(2 * i + 1) + dy) * 10) / 10.0) }
            o.put("p", n)
        } else if (o.has("x1")) {
            o.put("x1", o.optDouble("x1") + dx); o.put("x2", o.optDouble("x2") + dx); o.put("y1", o.optDouble("y1") + dy); o.put("y2", o.optDouble("y2") + dy)
        } else if (o.has("x")) { o.put("x", o.optDouble("x") + dx); o.put("y", o.optDouble("y") + dy) }
    }

    private fun pick(x: Float, y: Float): JSONObject? {
        val a = objs(); val r = 10f / scale
        for (i in a.length() - 1 downTo 0) {
            val o = a.optJSONObject(i) ?: continue
            val t = o.optString("t")
            if (t == "s" || t == "line") { if (hit(o, x, y, r + o.optDouble("w", 3.0).toFloat() / 2)) return o }
            else { val b = bounds(o); b.inset(-r, -r); if (b.contains(x, y)) return o }
        }
        return null
    }

    fun deleteSelected() {
        val o = selected ?: return
        val a = objs(); val n = JSONArray()
        for (i in 0 until a.length()) { val x = a.optJSONObject(i); if (x != null && x.optString("id") != o.optString("id")) n.put(x) }
        page?.put("o", n); onRemoved?.invoke(listOf(o))
        undo.add { objs().put(o); onAdded?.invoke(o); cacheDirty = true }
        select(null); cacheDirty = true; invalidate()
    }
    fun duplicateSelected() {
        val o = selected ?: return
        val c = JSONObject(o.toString()); c.put("id", InkRepo.newId()); c.put("q", System.currentTimeMillis()); translate(c, 24f, 24f)
        objs().put(c); val id = c.optString("id")
        undo.add { val a = objs(); val n = JSONArray(); for (i in 0 until a.length()) { val x = a.optJSONObject(i); if (x != null && x.optString("id") != id) n.put(x) }; page?.put("o", n); onRemoved?.invoke(listOf(c)) }
        onAdded?.invoke(c); select(c); cacheDirty = true; invalidate()
    }
    fun setSelectedText(txt: String) {
        val o = selected ?: return; val prev = JSONObject(o.toString())
        o.put("tx", txt.take(5000)); fitTextBox(o); cacheDirty = true; invalidate()
        onUpdated?.invoke(o); undo.add { restore(o.optString("id"), prev); onUpdated?.invoke(prev) }
    }
    private fun fitTextBox(o: JSONObject) {
        if (o.optString("t") != "tx") return
        val lines = o.optString("tx").split("\n").size
        o.put("h", Math.max(o.optDouble("s", 28.0) * 1.3, lines * o.optDouble("s", 28.0) * 1.3))
    }
    fun addText(kind: String, x: Float, y: Float, txt: String) {
        if (txt.isBlank()) return
        val o = JSONObject(); o.put("id", InkRepo.newId()); o.put("q", System.currentTimeMillis()); o.put("x", Math.round(x * 10) / 10.0); o.put("y", Math.round(y * 10) / 10.0); o.put("tx", txt.take(5000))
        if (kind == "sticky") { o.put("t", "st"); o.put("w", 200); o.put("h", 150); o.put("s", 20); o.put("c", "#1b1b1b"); o.put("f", "#fff3a3") }
        else { o.put("t", "tx"); o.put("w", 260); o.put("s", 28); o.put("c", color); fitTextBox(o) }
        objs().put(o); cacheDirty = true
        val id = o.getString("id")
        undo.add { val a = objs(); val n = JSONArray(); for (i in 0 until a.length()) { val q = a.optJSONObject(i); if (q != null && q.optString("id") != id) n.put(q) }; page?.put("o", n); onRemoved?.invoke(listOf(o)) }
        onAdded?.invoke(o); invalidate()
    }
    private fun commitShape(a: FloatArray, b: FloatArray) {
        val o = JSONObject(); o.put("t", tool); o.put("id", InkRepo.newId()); o.put("q", System.currentTimeMillis()); o.put("c", color); o.put("w", penW.toDouble())
        o.put("x1", a[0].toDouble()); o.put("y1", a[1].toDouble()); o.put("x2", b[0].toDouble()); o.put("y2", b[1].toDouble())
        objs().put(o); cacheDirty = true
        val id = o.getString("id")
        undo.add { val arr = objs(); val n = JSONArray(); for (i in 0 until arr.length()) { val x = arr.optJSONObject(i); if (x != null && x.optString("id") != id) n.put(x) }; page?.put("o", n); onRemoved?.invoke(listOf(o)) }
        onAdded?.invoke(o)
    }

    private fun r1(f: Float): Float = Math.round(f * 10f) / 10f

    private fun commitStroke(l: List<Float>) {
        val pts = if (l.size == 2) listOf(l[0], l[1], l[0], l[1]) else l
        val o = JSONObject()
        o.put("t", "s"); o.put("id", if (liveId.isNotEmpty()) liveId else InkRepo.newId()); o.put("q", System.currentTimeMillis()); o.put("c", color)
        o.put("w", if (liveHl) max(penW, 14f).toDouble() else penW.toDouble()); o.put("a", if (liveHl) 0.38 else 1)
        val arr = JSONArray(); pts.forEach { arr.put(it.toDouble()) }; o.put("p", arr)
        objs().put(o); cacheDirty = true
        val id = o.getString("id")
        undo.add { val a = objs(); val n = JSONArray(); for (i in 0 until a.length()) { val x = a.optJSONObject(i); if (x != null && x.optString("id") != id) n.put(x) }; page?.put("o", n); onRemoved?.invoke(listOf(o)) }
        onAdded?.invoke(o)
    }

    private fun erase(x: Float, y: Float) {
        val a = objs(); val r = 12f / scale
        var changed = false
        val keep = JSONArray()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val t = o.optString("t")
            if ((t == "s" || t == "line") && hit(o, x, y, r + o.optDouble("w", 3.0).toFloat() / 2)) { erasedNow?.add(o); changed = true } else keep.put(o)
        }
        if (changed) { page?.put("o", keep); cacheDirty = true; invalidate() }
    }

    private fun hit(o: JSONObject, x: Float, y: Float, r: Float): Boolean {
        if (o.optString("t") == "line") return segDist(x, y, o.optDouble("x1").toFloat(), o.optDouble("y1").toFloat(), o.optDouble("x2").toFloat(), o.optDouble("y2").toFloat()) <= r
        val p = o.optJSONArray("p") ?: return false
        val n = p.length() / 2
        if (n == 1) return hypot(p.optDouble(0).toFloat() - x, p.optDouble(1).toFloat() - y) <= r
        for (i in 0 until n - 1) if (segDist(x, y, p.optDouble(2 * i).toFloat(), p.optDouble(2 * i + 1).toFloat(), p.optDouble(2 * i + 2).toFloat(), p.optDouble(2 * i + 3).toFloat()) <= r) return true
        return false
    }
    private fun segDist(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax; val dy = by - ay; val l2 = dx * dx + dy * dy
        if (l2 == 0f) return hypot(px - ax, py - ay)
        val t = (((px - ax) * dx + (py - ay) * dy) / l2).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }
}
