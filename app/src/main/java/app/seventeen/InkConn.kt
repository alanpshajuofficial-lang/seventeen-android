package app.seventeen

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.util.Base64
import org.json.JSONObject
import kotlin.math.*

/** Connectors (straight, elbow, curved) that stay glued to the shapes they join. */
object InkConn {
    var lookup: (String) -> JSONObject? = { null }
    class P2(val k: String, val a: FloatArray, val b: FloatArray, val pts: List<FloatArray>, val c1: FloatArray?, val c2: FloatArray?, val ea: Float, val sa2: Float)
    private val SD = mapOf("t" to floatArrayOf(0f, -1f), "b" to floatArrayOf(0f, 1f), "l" to floatArrayOf(-1f, 0f), "r" to floatArrayOf(1f, 0f))
    fun ctr(o: JSONObject): FloatArray { val b = InkDraw.boundsR(o); return floatArrayOf(b.centerX(), b.centerY()) }
    fun sideP(o: JSONObject, sd: String): FloatArray { val b = InkDraw.boundsR(o); return when (sd) { "t" -> floatArrayOf(b.centerX(), b.top); "b" -> floatArrayOf(b.centerX(), b.bottom); "l" -> floatArrayOf(b.left, b.centerY()); else -> floatArrayOf(b.right, b.centerY()) } }
    fun edge(o: JSONObject, t: FloatArray): FloatArray {
        val b = InkDraw.boundsR(o); val c = ctr(o); val dx = t[0] - c[0]; val dy = t[1] - c[1]
        if (dx == 0f && dy == 0f) return c
        val k = min(b.width() / 2 / abs(if (dx == 0f) 1e-9f else dx), b.height() / 2 / abs(if (dy == 0f) 1e-9f else dy))
        return floatArrayOf(c[0] + dx * k, c[1] + dy * k)
    }
    fun autoSide(o: JSONObject, t: FloatArray): String {
        val c = ctr(o); val b = InkDraw.boundsR(o); val dx = t[0] - c[0]; val dy = t[1] - c[1]
        return if (abs(dx) * b.height() > abs(dy) * b.width()) (if (dx > 0) "r" else "l") else (if (dy > 0) "b" else "t")
    }
    fun nearSide(o: JSONObject, x: Float, y: Float, z: Float): String? { for (sd in listOf("t", "r", "b", "l")) { val q = sideP(o, sd); if (hypot(x - q[0], y - q[1]) <= 16 / z) return sd }; return null }

    fun path(o: JSONObject): P2 {
        val A = o.optString("a").takeIf { it.isNotEmpty() }?.let { lookup(it) }; val B = o.optString("b").takeIf { it.isNotEmpty() }?.let { lookup(it) }
        val st = o.optString("st", "s").ifEmpty { "s" }
        val fa = floatArrayOf(o.optDouble("x1").toFloat(), o.optDouble("y1").toFloat()); val fb = floatArrayOf(o.optDouble("x2").toFloat(), o.optDouble("y2").toFloat())
        val ca = if (A != null) ctr(A) else fa; val cb = if (B != null) ctr(B) else fb
        if (st == "s") {
            val a = if (A != null) (o.optString("sa").takeIf { it.isNotEmpty() }?.let { sideP(A, it) } ?: edge(A, cb)) else fa
            val b = if (B != null) (o.optString("ea").takeIf { it.isNotEmpty() }?.let { sideP(B, it) } ?: edge(B, ca)) else fb
            val an = atan2(b[1] - a[1], b[0] - a[0])
            return P2("s", a, b, listOf(a, b), null, null, an, an + Math.PI.toFloat())
        }
        var sa: String? = null; var sb: String? = null
        val a: FloatArray; val b: FloatArray
        if (A != null) { sa = o.optString("sa").takeIf { it.isNotEmpty() } ?: autoSide(A, cb); a = sideP(A, sa) } else a = fa
        if (B != null) { sb = o.optString("ea").takeIf { it.isNotEmpty() } ?: autoSide(B, ca); b = sideP(B, sb) } else b = fb
        if (sa == null) sa = if (abs(b[0] - a[0]) > abs(b[1] - a[1])) (if (b[0] > a[0]) "r" else "l") else (if (b[1] > a[1]) "b" else "t")
        if (sb == null) sb = if (abs(b[0] - a[0]) > abs(b[1] - a[1])) (if (b[0] > a[0]) "l" else "r") else (if (b[1] > a[1]) "t" else "b")
        if (st == "e") {
            val hz = { q: String -> q == "l" || q == "r" }
            val pts: List<FloatArray> = if (hz(sa) && hz(sb)) { val mx = (a[0] + b[0]) / 2; listOf(a, floatArrayOf(mx, a[1]), floatArrayOf(mx, b[1]), b) }
            else if (!hz(sa) && !hz(sb)) { val my = (a[1] + b[1]) / 2; listOf(a, floatArrayOf(a[0], my), floatArrayOf(b[0], my), b) }
            else if (hz(sa)) listOf(a, floatArrayOf(b[0], a[1]), b) else listOf(a, floatArrayOf(a[0], b[1]), b)
            val n = pts.size; val l = pts[n - 1]; val pl = pts[n - 2]; val f = pts[0]; val nx = pts[1]
            return P2("e", a, b, pts, null, null, atan2(l[1] - pl[1], l[0] - pl[0]), atan2(f[1] - nx[1], f[0] - nx[0]))
        }
        val k = max(40f, hypot(b[0] - a[0], b[1] - a[1]) * .4f)
        val c1 = floatArrayOf(a[0] + SD[sa]!![0] * k, a[1] + SD[sa]!![1] * k); val c2 = floatArrayOf(b[0] + SD[sb]!![0] * k, b[1] + SD[sb]!![1] * k)
        return P2("c", a, b, listOf(a, b), c1, c2, atan2(b[1] - c2[1], b[0] - c2[0]), atan2(a[1] - c1[1], a[0] - c1[0]))
    }
    fun pts(o: JSONObject, unused: Any?): List<FloatArray> {
        val P = path(o); if (P.k != "c") return P.pts
        val out = ArrayList<FloatArray>()
        for (i in 0..20) { val t = i / 20f; val u = 1 - t; val c1 = P.c1!!; val c2 = P.c2!!
            out.add(floatArrayOf(u * u * u * P.a[0] + 3 * u * u * t * c1[0] + 3 * u * t * t * c2[0] + t * t * t * P.b[0], u * u * u * P.a[1] + 3 * u * u * t * c1[1] + 3 * u * t * t * c2[1] + t * t * t * P.b[1])) }
        return out
    }
    fun draw(c: Canvas, o: JSONObject, p: Paint, unused: Any?) {
        val Q = path(o); val w = o.optDouble("w", 2.5).toFloat()
        val path = Path(); path.moveTo(Q.a[0], Q.a[1])
        if (Q.k == "c") path.cubicTo(Q.c1!![0], Q.c1[1], Q.c2!![0], Q.c2[1], Q.b[0], Q.b[1])
        else if (Q.k == "e") {
            val pts = Q.pts
            for (i in 1 until pts.size) path.lineTo(pts[i][0], pts[i][1])
        } else path.lineTo(Q.b[0], Q.b[1])
        p.style = Paint.Style.STROKE; c.drawPath(path, p)
        val ar = o.optInt("ar", 1)
        fun head(pt: FloatArray, an: Float) { val L = max(10f, w * 4.5f); val h = Path(); h.moveTo(pt[0] - L * cos(an - .45f), pt[1] - L * sin(an - .45f)); h.lineTo(pt[0], pt[1]); h.lineTo(pt[0] - L * cos(an + .45f), pt[1] - L * sin(an + .45f)); c.drawPath(h, p) }
        if (ar >= 1) head(Q.b, Q.ea)
        if (ar == 2) head(Q.a, Q.sa2)
    }
}

/** Pictures placed on a page. Small ones travel inside the page; they are decoded once and kept. */
object InkImages {
    /** dark mode: photos are drawn flipped once more so they look normal on the flipped page */
    var inv: Paint? = null
    private val mem = HashMap<String, Bitmap?>()
    var onLoaded: (() -> Unit)? = null
    fun draw(c: Canvas, o: JSONObject) {
        val id = o.optString("id"); val x = o.optDouble("x").toFloat(); val y = o.optDouble("y").toFloat(); val w = o.optDouble("w").toFloat(); val h = o.optDouble("h").toFloat()
        val bm = mem[id]
        if (bm != null) { c.drawBitmap(bm, null, RectF(x, y, x + w, y + h), inv); return }
        val p = Paint(); p.color = android.graphics.Color.argb(60, 150, 150, 160); c.drawRect(x, y, x + w, y + h, p)
        if (!mem.containsKey(id)) {
            mem[id] = null
            val d = o.optString("d")
            if (d.startsWith("data:")) Thread { try { val b = Base64.decode(d.substringAfter(","), Base64.DEFAULT); mem[id] = BitmapFactory.decodeByteArray(b, 0, b.size); android.os.Handler(android.os.Looper.getMainLooper()).post { onLoaded?.invoke() } } catch (e: Exception) { } }.start()
        }
    }
}
