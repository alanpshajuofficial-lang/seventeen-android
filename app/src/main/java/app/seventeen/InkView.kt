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
        set(v) { field = v; undo.clear(); live = null; cacheDirty = true; fitPage(); invalidate() }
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
        val l = live
        if (l != null && l.size >= 2) {
            canvas.save(); canvas.translate(tx, ty); canvas.scale(scale, scale)
            paint.style = Paint.Style.STROKE; paint.color = col(color); paint.alpha = if (liveHl) 97 else 255; paint.strokeWidth = if (liveHl) max(penW, 14f) else penW
            val arr = JSONArray(); l.forEach { arr.put(it.toDouble()) }
            strokePath(canvas, arr)
            canvas.restore()
        }
    }

    // ---------- touch ----------
    private fun wx(x: Float) = (x - tx) / scale
    private fun wy(y: Float) = (y - ty) / scale

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val stylus = e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS
        val eraserEnd = e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER
        if (e.pointerCount >= 2) {
            if (live != null) { live = null }
            val d = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); val mx = (e.getX(0) + e.getX(1)) / 2; val my = (e.getY(0) + e.getY(1)) / 2
            if (!gesture || e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) { gesture = true; lastDist = d; lastMx = mx; lastMy = my }
            else {
                val k = (d / lastDist).coerceIn(0.5f, 2f); val ns = (scale * k).coerceIn(0.1f, 8f); val kk = ns / scale
                tx = mx - (lastMx - tx) * kk + 0f; ty = my - (lastMy - ty) * kk; scale = ns
                tx += 0f; ty += 0f
                lastDist = d; lastMx = mx; lastMy = my
                cacheDirty = true; invalidate()
            }
            return true
        }
        if (gesture) { if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) gesture = false; if (e.actionMasked != MotionEvent.ACTION_DOWN) return true else gesture = false }
        val draws = stylus || eraserEnd || fingerDraws
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (stylus) requestUnbufferedDispatch(e)
                lastX = e.x; lastY = e.y
                if (draws) {
                    if (tool == "eraser" || eraserEnd) { erasedNow = ArrayList(); erase(wx(e.x), wy(e.y)) }
                    else { liveHl = tool == "hl"; live = arrayListOf(r1(wx(e.x)), r1(wy(e.y))); invalidate() }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!draws) { tx += e.x - lastX; ty += e.y - lastY; lastX = e.x; lastY = e.y; cacheDirty = true; invalidate(); return true }
                val l = live
                if (l != null) {
                    for (h in 0 until e.historySize) { l.add(r1(wx(e.getHistoricalX(h)))); l.add(r1(wy(e.getHistoricalY(h)))) }
                    l.add(r1(wx(e.x))); l.add(r1(wy(e.y)))
                    invalidate()
                } else if (erasedNow != null) { for (h in 0 until e.historySize) erase(wx(e.getHistoricalX(h)), wy(e.getHistoricalY(h))); erase(wx(e.x), wy(e.y)) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val l = live
                if (l != null && e.actionMasked == MotionEvent.ACTION_UP) commitStroke(l)
                live = null
                val er = erasedNow
                if (er != null && er.isNotEmpty()) { onRemoved?.invoke(er); val copy = er.toList(); undo.add { val a = objs(); copy.forEach { a.put(it) }; onAdded?.let { f -> copy.forEach { f(it) } } } }
                erasedNow = null
                invalidate()
            }
        }
        return true
    }

    private fun r1(f: Float): Float = Math.round(f * 10f) / 10f

    private fun commitStroke(l: List<Float>) {
        val pts = if (l.size == 2) listOf(l[0], l[1], l[0], l[1]) else l
        val o = JSONObject()
        o.put("t", "s"); o.put("id", InkRepo.newId()); o.put("q", System.currentTimeMillis()); o.put("c", color)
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
