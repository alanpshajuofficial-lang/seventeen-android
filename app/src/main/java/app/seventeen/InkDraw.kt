package app.seventeen

import android.graphics.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.WeakHashMap
import kotlin.math.*

/** The pen engine of the website, ported: every ink stroke is one filled ribbon, so ends are fine and turns never get bitten. */
class Rib(val p: Path, val d: Path, val X: FloatArray, val Y: FloatArray, val H: FloatArray, val NX: FloatArray, val NY: FloatArray, val n: Int)

class Pts(val a: FloatArray, val pr: FloatArray?, val n: Int, val last: Double, val w: Double, val k: String, val np: Int, var rib: Rib? = null, var pen: Path? = null, var bristle: Boolean = false)

object InkDraw {
    private const val TWO_PI = 6.283185307f

    @Synchronized fun arc(path: Path, cx: Float, cy: Float, r: Float, a0: Float, a1: Float, ccw: Boolean) {
        val tp = 2.0 * PI
        val sweep: Double = if (!ccw) {
            if (a1 - a0 >= tp) tp else { var s = (a1 - a0) % tp; if (s < 0) s += tp; s }
        } else {
            var s = (a0 - a1) % tp; if (s < 0) s += tp; -s
        }
        path.arcTo(RectF(cx - r, cy - r, cx + r, cy + r), Math.toDegrees(a0.toDouble()).toFloat(), Math.toDegrees(sweep).toFloat(), false)
    }

    /** smooth pen (measured from Penly): light pressure or fast movement = thinner, firm or slow (turns, stroke ends) = fuller; 0.3x to 1.25x of the size */
    fun plf(q: Float) = max(.55f, min(1.2f, .45f + .8f * q))
    /** pure white is drawn a touch warm for the smooth pen, like Penly (softer on black) */
    fun plCol(c: String, def: Int): Int = if (c.equals("#ffffff", true) || c.equals("#fff", true)) android.graphics.Color.rgb(255, 250, 242) else def
    private fun bfun(q: Float) = if (q <= .5f) .3f + 1.35f * q else .975f + (q - .5f) * .5f

    /** Ink pen / brush outline. The width at a point depends only on that point and the ones before it, so drawn ink never moves. */
    /** smooth pen: a true curve through every pen point (Catmull-Rom, spacing-aware so it never overshoots), sampled finely, so arches are round (website crs) */
    private fun crs(a: FloatArray, pr: FloatArray?, st: Float): Pair<FloatArray, FloatArray?> {
        val n = a.size / 2; if (n < 3) return a to pr
        var need = false; for (i in 0 until n - 1) if (abs(a[2 * i + 2] - a[2 * i]) + abs(a[2 * i + 3] - a[2 * i + 1]) > st) { need = true; break }
        if (!need) return a to pr
        val o = ArrayList<Float>(a.size * 3); val q = if (pr != null && pr.isNotEmpty()) ArrayList<Float>(n * 3) else null
        fun L(i: Int) = hypot(a[2 * i + 2] - a[2 * i], a[2 * i + 3] - a[2 * i + 1])
        fun P(i: Int) = pr!![min(i, pr.size - 1)]
        for (i in 0 until n - 1) {
            val x1 = a[2 * i]; val y1 = a[2 * i + 1]; val x2 = a[2 * i + 2]; val y2 = a[2 * i + 3]
            val d = L(i).let { if (it == 0f) 1e-6f else it }; val dp = if (i > 0) L(i - 1) else d; val dn = if (i < n - 2) L(i + 1) else d
            val x0 = if (i > 0) a[2 * i - 2] else 2 * x1 - x2; val y0 = if (i > 0) a[2 * i - 1] else 2 * y1 - y2
            val x3 = if (i < n - 2) a[2 * i + 4] else 2 * x2 - x1; val y3 = if (i < n - 2) a[2 * i + 5] else 2 * y2 - y1
            val s1 = d / max(1e-6f, dp + d); val s2 = d / max(1e-6f, d + dn)
            val m1x = (x2 - x0) * s1; val m1y = (y2 - y0) * s1; val m2x = (x3 - x1) * s2; val m2y = (y3 - y1) * s2
            val k = max(1, min(48, ceil(d / st).toInt()))
            if (k == 1) { if (i == 0) { o.add(x1); o.add(y1); q?.add(P(0)) }; o.add(x2); o.add(y2); q?.add(P(i + 1)); continue }
            for (s in (if (i > 0) 1 else 0)..k) {
                val u = s.toFloat() / k; val u2 = u * u; val u3 = u2 * u
                val h00 = 2 * u3 - 3 * u2 + 1; val h10 = u3 - 2 * u2 + u; val h01 = -2 * u3 + 3 * u2; val h11 = u3 - u2
                o.add(h00 * x1 + h10 * m1x + h01 * x2 + h11 * m2x); o.add(h00 * y1 + h10 * m1y + h01 * y2 + h11 * m2y)
                if (q != null) q.add(P(i) + (P(i + 1) - P(i)) * u)
            }
        }
        return o.toFloatArray() to q?.toFloatArray()
    }
    @Synchronized fun ribGeo(a1: FloatArray, pr1: FloatArray?, w: Float, kind: String): Rib {
        val (a0, pr0) = if (kind == "pl" && a1.size >= 6) crs(a1, pr1, max(2f, w * 2f)) else a1 to pr1
        val n0 = a0.size / 2
        val X = FloatArray(n0); val Y = FloatArray(n0); val Q = FloatArray(n0); var n = 0
        for (i in 0 until n0) {
            val x = a0[2 * i]; val y = a0[2 * i + 1]
            if (n > 0 && abs(x - X[n - 1]) + abs(y - Y[n - 1]) < .004f) continue
            X[n] = x; Y[n] = y; Q[n] = if (pr0 != null && pr0.isNotEmpty()) pr0[min(i, pr0.size - 1)] / 100f else .5f; n++
        }
        val br = kind == "brush"; val pl = kind == "pl"
        val tp = if (br) max(2f, min(w * 9 + 5, 18f)) else if (pl) max(1f, w * 1.5f) else max(1.5f, w * 4 + 2)
        val H = FloatArray(n); val CM = FloatArray(n)
        var cum = 0f; var hs = 0f
        for (i in 0 until n) {
            if (i > 0) { cum += hypot(X[i] - X[i - 1], Y[i] - Y[i - 1]); CM[i] = cum }
            val q = Q[i]; val e = min(1f, cum / tp)
            val hr = if (br) w / 2 * bfun(q) * (.1f + .9f * e.toDouble().pow(.65).toFloat()) else if (pl) max(.45f, w / 2 * plf(q) * (.75f + .25f * sin(e * 1.5708f))) else w / 2 * (.88f + .24f * q) * (.6f + .4f * sin(e * 1.5708f))
            hs = if (i > 0) hs + (hr - hs) * (if (pl) .22f else .4f) else hr
            H[i] = max(if (br) .2f else .3f, hs)
        }
        val pa = Path(); val dots = Path()
        if (n <= 1) {
            val h0 = max(.3f, w / 2 * (if (pl) plf(if (n > 0) Q[0] else .5f) else .88f + .24f * (if (n > 0) Q[0] else .5f)))
            if (n > 0) pa.addCircle(X[0], Y[0], h0, Path.Direction.CCW)
            return Rib(pa, dots, X, Y, floatArrayOf(h0), floatArrayOf(0f), floatArrayOf(1f), max(n, 1))
        }
        val NX = FloatArray(n); val NY = FloatArray(n); val TA = FloatArray(n)
        var j = 0
        for (i in 0 until n) {
            val D = max(1f, H[i] * .9f)
            while (j < i - 1 && CM[i] - CM[j + 1] >= D) j++
            var k = j; var m = i
            if (i == 0) { m = 1; k = 0; while (m < n - 1 && CM[m] - CM[0] < D) m++ }
            var dx = X[m] - X[k]; var dy = Y[m] - Y[k]; var l = hypot(dx, dy)
            if (l < 1e-6f) { if (i > 0) { dx = cos(TA[i - 1]); dy = sin(TA[i - 1]); l = 1f } else { dx = 1f; dy = 0f; l = 1f } }
            dx /= l; dy /= l
            NX[i] = -dy; NY[i] = dx; TA[i] = atan2(dy, dx)
        }
        val LX = FloatArray(n); val LY = FloatArray(n); val RX = FloatArray(n); val RY = FloatArray(n)
        for (i in 0 until n) { LX[i] = X[i] + NX[i] * H[i]; LY[i] = Y[i] + NY[i] * H[i]; RX[i] = X[i] - NX[i] * H[i]; RY[i] = Y[i] - NY[i] * H[i] }
        pa.moveTo(LX[0], LY[0])
        for (i in 1 until n - 1) pa.quadTo(LX[i], LY[i], (LX[i] + LX[i + 1]) / 2, (LY[i] + LY[i + 1]) / 2)
        pa.lineTo(LX[n - 1], LY[n - 1])
        val ae = TA[n - 1] + 1.5708f
        arc(pa, X[n - 1], Y[n - 1], H[n - 1], ae, ae - Math.PI.toFloat(), true)
        for (i in n - 2 downTo 1) pa.quadTo(RX[i], RY[i], (RX[i] + RX[i - 1]) / 2, (RY[i] + RY[i - 1]) / 2)
        pa.lineTo(RX[0], RY[0])
        val asr = TA[0] + 1.5708f
        arc(pa, X[0], Y[0], H[0], asr + Math.PI.toFloat(), asr, true)
        pa.close()
        for (i in 1 until n) {
            var d = TA[i] - TA[i - 1]; d = abs(atan2(sin(d), cos(d))); val sg = CM[i] - CM[i - 1]
            if (d > .25f || d * H[i] > .3f * sg) {
                dots.addCircle(X[i], Y[i], H[i], Path.Direction.CCW)
                if (i > 1 && d > .25f) dots.addCircle(X[i - 1], Y[i - 1], H[i - 1], Path.Direction.CCW)
            }
        }
        return Rib(pa, dots, X, Y, H, NX, NY, n)
    }

    /** calligraphy pen: a true curve through the spots, flat ends with soft corners, solid insides of tight turns (the website's calGeo) */
    @Synchronized fun calGeo(a1: FloatArray, pr1: FloatArray?, w: Float): Rib {
        val wh = w * Cal.M.toFloat() / 2
        val (a, q) = if (a1.size >= 6) crs(a1, pr1, max(.4f, w * .3f)) else a1 to pr1
        val n0 = a.size / 2; val X = FloatArray(n0); val Y = FloatArray(n0); val H = FloatArray(n0); var n = 0
        for (i in 0 until n0) {
            val x = a[2 * i]; val y = a[2 * i + 1]
            if (n > 0 && hypot(x - X[n - 1], y - Y[n - 1]) < .01f) continue
            X[n] = x; Y[n] = y; H[n] = max(.18f, wh * (if (q != null && q.isNotEmpty()) q[min(i, q.size - 1)] else 50f) / 80f); n++
        }
        val p = Path(); val d = Path()
        if (n > 4) { // the line itself: calmed over a hair's breadth, ends stay where they are
            var len = 0f; for (i in 1 until n) len += hypot(X[i] - X[i - 1], Y[i] - Y[i - 1])
            val sp = len / (n - 1); val m = max(1, min(12, Math.round(len / max(1, a1.size / 2 - 1) * 1.9f / sp)))
            val c = max(1, Math.round(m * .6f)); val pin = ArrayList<Int>(); pin.add(0) // corners stay put
            fun an(i: Int, k: Int): Float { val u = X[i] - X[i - k]; val v = Y[i] - Y[i - k]; val a = X[i + k] - X[i]; val b = Y[i + k] - Y[i]; return abs(atan2(u * b - v * a, u * a + v * b)) }
            var bv = 0f; var bi = -1
            for (i in 2 * c until n - 2 * c) { val t = an(i, c); val z = an(i, 2 * c); val ok = t > 1.1f && t > .62f * z && z > 1.1f; if (ok && t + z > bv) { bv = t + z; bi = i }; if ((!ok || i == n - 2 * c - 1) && bi >= 0) { pin.add(bi); bv = 0f; bi = -1 } }
            pin.add(n - 1)
            repeat(2) { val x0 = X.copyOf(); val y0 = Y.copyOf(); var e = 0; for (i in 1 until n - 1) { while (pin[e + 1] < i) e++; val M = min(m, min(i - pin[e], pin[e + 1] - i)); if (M < 1) continue; var x = 0f; var y = 0f; var b = 0f; for (k in -M..M) { val g = (M + 1 - abs(k)).toFloat(); x += x0[i + k] * g; y += y0[i + k] * g; b += g }; X[i] = x / b; Y[i] = y / b } }
        }
        if (n < 2) { val h = max(.3f, wh * .72f * (pr1?.firstOrNull() ?: 60f) / 80f); if (n > 0) p.addCircle(X[0], Y[0], h, Path.Direction.CCW); return Rib(p, d, X, Y, floatArrayOf(h), floatArrayOf(0f), floatArrayOf(1f), max(n, 1)) }
        run { // the thickness, taken over a short stretch, so the outline has no corners at any zoom
            val h0 = H.copyOf(); val D = FloatArray(n); for (i in 1 until n) D[i] = D[i - 1] + hypot(X[i] - X[i - 1], Y[i] - Y[i - 1]); val r = max(w * .5f, wh * .55f)
            for (i in 0 until n) { var a = 0f; var b = 0f; var k = i; while (k >= 0 && D[i] - D[k] < r) { val g = 1 - (D[i] - D[k]) / r; a += h0[k] * g; b += g; k-- }; k = i + 1; while (k < n && D[k] - D[i] < r) { val g = 1 - (D[k] - D[i]) / r; a += h0[k] * g; b += g; k++ }; H[i] = a / b }
        }
        val TX = FloatArray(n); val TY = FloatArray(n); val NX = FloatArray(n); val NY = FloatArray(n); val x1 = FloatArray(n); val y1 = FloatArray(n)
        for (i in 0 until n) { val u = max(0, i - 1); val v = min(n - 1, i + 1); var l = hypot(X[v] - X[u], Y[v] - Y[u]); if (l == 0f) l = 1f; x1[i] = (X[v] - X[u]) / l; y1[i] = (Y[v] - Y[u]) / l }
        for (i in 0 until n) {
            var dx = 0f; var dy = 0f; for (k in -3..3) { val j = i + k; if (j < 0 || j >= n) continue; val g = (4 - abs(k)).toFloat(); dx += x1[j] * g; dy += y1[j] * g }
            var l = hypot(dx, dy); if (l < 1e-6f) { dx = if (i > 0) TX[i - 1] else 1f; dy = if (i > 0) TY[i - 1] else 0f; l = 1f }
            TX[i] = dx / l; TY[i] = dy / l; NX[i] = -dy / l; NY[i] = dx / l
        }
        fun side(s: Float, i: Int, x: Boolean) = if (x) X[i] + s * NX[i] * H[i] else Y[i] + s * NY[i] * H[i]
        fun cap(i: Int, s: Float, dir: Float) { // from one edge across to the other
            val ax = side(s, i, true); val ay = side(s, i, false); val bx = side(-s, i, true); val by = side(-s, i, false); val h = H[i]; val tx = TX[i] * dir; val ty = TY[i] * dir
            val r = h * .55f; val e = h * .32f; val ux = (bx - ax) / (2 * h); val uy = (by - ay) / (2 * h)
            p.cubicTo(ax + tx * e * .9f, ay + ty * e * .9f, ax + tx * e + ux * r * .45f, ay + ty * e + uy * r * .45f, ax + tx * e + ux * r, ay + ty * e + uy * r)
            p.lineTo(bx + tx * e - ux * r, by + ty * e - uy * r)
            p.cubicTo(bx + tx * e - ux * r * .45f, by + ty * e - uy * r * .45f, bx + tx * e * .9f, by + ty * e * .9f, bx, by)
        }
        p.moveTo(side(1f, 0, true), side(1f, 0, false))
        for (i in 1 until n - 1) p.quadTo(side(1f, i, true), side(1f, i, false), (side(1f, i, true) + side(1f, i + 1, true)) / 2, (side(1f, i, false) + side(1f, i + 1, false)) / 2)
        p.lineTo(side(1f, n - 1, true), side(1f, n - 1, false)); cap(n - 1, 1f, 1f)
        for (i in n - 2 downTo 1) p.quadTo(side(-1f, i, true), side(-1f, i, false), (side(-1f, i, true) + side(-1f, i - 1, true)) / 2, (side(-1f, i, false) + side(-1f, i - 1, false)) / 2)
        p.lineTo(side(-1f, 0, true), side(-1f, 0, false)); cap(0, -1f, -1f); p.close()
        for (i in 1 until n - 1) {
            val t = abs(atan2(TX[i - 1] * TY[i] - TY[i - 1] * TX[i], TX[i - 1] * TX[i] + TY[i - 1] * TY[i]))
            var c = 2f // where the pen turns back sharply the nib itself fills the turn, both ways out of it
            for (j in i - 1..i) { val u = X[j + 1] - X[j]; val v = Y[j + 1] - Y[j]; c = min(c, (u * TX[i] + v * TY[i]) / max(hypot(u, v), 1e-6f)) }
            if (c < .985f || t * H[i] > .8f * hypot(X[i] - X[i - 1], Y[i] - Y[i - 1])) d.addCircle(X[i], Y[i], H[i], Path.Direction.CCW)
        }
        return Rib(p, d, X, Y, H, NX, NY, n)
    }

    // ---- brush: pressure and speed flow, pointed ends, a hint of bristle
    private class Dens(val X: FloatArray, val Y: FloatArray, val Q: FloatArray)
    private fun dens(a: FloatArray, pr: FloatArray?, st: Float): Dens {
        val n = a.size / 2
        val X = ArrayList<Float>(n * 2); val Y = ArrayList<Float>(n * 2); val Q = ArrayList<Float>(n * 2)
        fun q(i: Int) = if (pr != null && pr.isNotEmpty()) pr[min(i, pr.size - 1)] / 100f else .5f
        var px = a[0]; var py = a[1]; var pq = q(0)
        X.add(px); Y.add(py); Q.add(pq)
        for (i in 1 until n - 1) {
            val cx = a[2 * i]; val cy = a[2 * i + 1]; val mx = (cx + a[2 * i + 2]) / 2; val my = (cy + a[2 * i + 3]) / 2; val mq = (q(i) + q(i + 1)) / 2
            val L = hypot(cx - px, cy - py) + hypot(mx - cx, my - cy); val k = max(2, ceil(L / st).toInt())
            for (s in 1..k) { val t = s.toFloat() / k; val u = 1 - t; X.add(u * u * px + 2 * u * t * cx + t * t * mx); Y.add(u * u * py + 2 * u * t * cy + t * t * my); Q.add(pq + (mq - pq) * t) }
            px = mx; py = my; pq = mq
        }
        val lx = a[2 * n - 2]; val ly = a[2 * n - 1]; val L = hypot(lx - px, ly - py); val k = max(1, ceil(L / st).toInt())
        for (s in 1..k) { val t = s.toFloat() / k; X.add(px + (lx - px) * t); Y.add(py + (ly - py) * t); Q.add(pq + (q(n - 1) - pq) * t) }
        return Dens(X.toFloatArray(), Y.toFloatArray(), Q.toFloatArray())
    }
    private fun smth(h: FloatArray, r: Int): FloatArray {
        val o = h.copyOf()
        for (i in h.indices) { var s = 0f; var c = 0; for (j in max(0, i - r)..min(h.size - 1, i + r)) { s += h[j]; c++ }; o[i] = s / c }
        return o
    }
    private class Rb(val p: Path, val NX: FloatArray, val NY: FloatArray)
    private fun ribbon(X: FloatArray, Y: FloatArray, H: FloatArray): Rb {
        val n = X.size; val p = Path(); val NX = FloatArray(n); val NY = FloatArray(n)
        for (i in 0 until n) {
            val i0 = max(0, i - 2); val i1 = min(n - 1, i + 2); val dx = X[i1] - X[i0]; val dy = Y[i1] - Y[i0]; val l = hypot(dx, dy).let { if (it == 0f) 1f else it }
            NX[i] = -dy / l; NY[i] = dx / l
        }
        p.moveTo(X[0] + NX[0] * H[0], Y[0] + NY[0] * H[0])
        for (i in 1 until n) p.lineTo(X[i] + NX[i] * H[i], Y[i] + NY[i] * H[i])
        val ae = atan2(NY[n - 1], NX[n - 1])
        arc(p, X[n - 1], Y[n - 1], H[n - 1], ae, ae - Math.PI.toFloat(), true)
        for (i in n - 1 downTo 0) p.lineTo(X[i] - NX[i] * H[i], Y[i] - NY[i] * H[i])
        val asr = atan2(NY[0], NX[0])
        arc(p, X[0], Y[0], H[0], asr + Math.PI.toFloat(), asr, true)
        p.close()
        return Rb(p, NX, NY)
    }
    /** Returns the brush shape and, for wide brushes, the bristle lines. */
    @Synchronized fun brushPaths(a: FloatArray, pr: FloatArray?, w: Float): Pair<Path, Path?> {
        val n = a.size / 2
        if (n < 3) { val p = Path(); p.addCircle(a[0], a[1], max(.5f, w * .45f), Path.Direction.CCW); return p to null }
        val D2 = dens(a, pr, max(.7f, min(3f, w * .3f)))
        val m = D2.X.size
        val cum = FloatArray(m); for (i in 1 until m) cum[i] = cum[i - 1] + hypot(D2.X[i] - D2.X[i - 1], D2.Y[i] - D2.Y[i - 1])
        val L = if (cum[m - 1] == 0f) 1f else cum[m - 1]
        val tp = max(2f, min(L * .4f, w * 9 + 5))
        var H = FloatArray(m) { i -> val q = D2.Q[i]; val e = max(0f, min(1f, min(cum[i] / tp, (L - cum[i]) / tp))); max(.2f, w / 2 * (.3f + 1.35f * q) * (.1f + .9f * e.toDouble().pow(.65).toFloat())) }
        H = smth(H, 4)
        val R = ribbon(D2.X, D2.Y, H)
        var bristle: Path? = null
        if (w > 5) {
            bristle = Path()
            for (f in floatArrayOf(-.55f, -.15f, .3f, .62f)) {
                for (i in 0 until m) { val x = D2.X[i] + R.NX[i] * H[i] * f; val y = D2.Y[i] + R.NY[i] * H[i] * f; if (i > 0) bristle.lineTo(x, y) else bristle.moveTo(x, y) }
            }
        }
        return R.p to bristle
    }

    /** Smooth chain of quadratic curves through the points (highlighter, old plain strokes, snapped triangles). */
    @Synchronized fun plainPath(a: FloatArray): Path {
        val p = Path()
        if (a.size < 4) return p
        p.moveTo(a[0], a[1])
        var i = 2
        while (i < a.size - 2) { p.quadTo(a[i], a[i + 1], (a[i] + a[i + 2]) / 2, (a[i + 1] + a[i + 3]) / 2); i += 2 }
        p.lineTo(a[a.size - 2], a[a.size - 1])
        return p
    }

    private val cache = WeakHashMap<JSONObject, Pts>()
    @Synchronized fun ptsOf(o: JSONObject): Pts? {
        val arr = o.optJSONArray("p") ?: return null
        val prA = o.optJSONArray("pr")
        // the same check as before (how many numbers, the last one, width, pen), without building a text for it: this runs for every stroke on every repaint
        val ln = arr.length(); val last = if (ln > 1) arr.optDouble(ln - 1) else 0.0; val w = o.optDouble("w", 3.0); val k = o.optString("k"); val lp = prA?.length() ?: -1
        val c = cache[o]
        if (c != null && c.n == ln && c.np == lp && c.last.compareTo(last) == 0 && c.w.compareTo(w) == 0 && c.k == k) return c
        val a = FloatArray(arr.length()) { arr.optDouble(it).toFloat() }
        val n = a.size / 2
        val pr = if (prA != null && prA.length() == n) FloatArray(n) { prA.optDouble(it, 50.0).toFloat() } else null
        val np = Pts(a, pr, ln, last, w, k, lp)
        cache[o] = np
        return np
    }
    /** while something is being resized: show its points here without writing them into the page yet */
    @Synchronized fun preview(o: JSONObject, a: FloatArray) { val c = ptsOf(o) ?: return; cache[o] = Pts(a, c.pr, c.n, c.last, c.w, c.k, c.np) }
    @Synchronized fun forget(o: JSONObject) { cache.remove(o); XlPaint.forget(o) }

    private val cols = HashMap<String, Int>()
    @Synchronized fun col(s: String?, d: Int = Color.WHITE): Int { if (s.isNullOrEmpty()) return d; cols[s]?.let { return it }; return try { Color.parseColor(s).also { if (cols.size < 400) cols[s] = it } } catch (e: Exception) { d } }

    val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val textP = Paint(Paint.ANTI_ALIAS_FLAG)

    @Synchronized fun bounds(o: JSONObject): RectF {
        when (o.optString("t")) {
            "s" -> {
                val pts = ptsOf(o) ?: return RectF(); val a = pts.a
                var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
                var i = 0; while (i < a.size) { x0 = min(x0, a[i]); x1 = max(x1, a[i]); y0 = min(y0, a[i + 1]); y1 = max(y1, a[i + 1]); i += 2 }
                return RectF(x0, y0, x1, y1)
            }
            "cn" -> { val q = InkConn.pts(o, null); var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE; for (v in q) { x0 = min(x0, v[0]); x1 = max(x1, v[0]); y0 = min(y0, v[1]); y1 = max(y1, v[1]) }; return RectF(x0, y0, x1, y1) }
            "tx", "img", "st", "vo", "xl", "tb" -> { val x = o.optDouble("x").toFloat(); val y = o.optDouble("y").toFloat(); return RectF(x, y, x + o.optDouble("w").toFloat(), y + o.optDouble("h").toFloat()) }
        }
        val x1 = o.optDouble("x1").toFloat(); val x2 = o.optDouble("x2").toFloat(); val y1 = o.optDouble("y1").toFloat(); val y2 = o.optDouble("y2").toFloat()
        return RectF(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2))
    }
    /** Bounds including the object's rotation. */
    @Synchronized fun boundsR(o: JSONObject): RectF {
        val b = bounds(o); val r = o.optDouble("r", 0.0).toFloat()
        if (r == 0f) return b
        val cx = b.centerX(); val cy = b.centerY(); val c = cos(r); val s = sin(r)
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for ((i, j) in listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1)) {
            val dx = i * b.width() / 2; val dy = j * b.height() / 2; val x = cx + dx * c - dy * s; val y = cy + dx * s + dy * c
            x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
        }
        return RectF(x0, y0, x1, y1)
    }

    private fun typeface(o: JSONObject): Typeface = Typeface.create(Typeface.SANS_SERIF, if (o.optInt("b") == 1 && o.optInt("i") == 1) Typeface.BOLD_ITALIC else if (o.optInt("b") == 1) Typeface.BOLD else if (o.optInt("i") == 1) Typeface.ITALIC else Typeface.NORMAL)
    /** height of one text row: one ruled gap (or two) when the text sits on the lines, otherwise 1.3 × the size */
    fun lineH(o: JSONObject): Float { val lh = o.optDouble("lh", 0.0).toFloat(); return if (lh > 0f) lh else o.optDouble("s", 28.0).toFloat() * 1.3f }
    fun wlAuto(g: Int): Int = when (g) { 24 -> 15; 32 -> 20; 44 -> 28; else -> max(8, Math.round(g * .62f)) }
    /** Write on lines: row height = one gap (two when the letters are big) and the first row's baseline sits on ruled line wl */
    @Synchronized fun wlFit(o: JSONObject) {
        val g = o.optInt("g", 32).coerceAtLeast(8); val s = o.optDouble("s", 28.0).toFloat()
        val lh = g * Math.ceil((s * 1.1f / g - 1e-6).toDouble()).toFloat()
        textP.textSize = s; textP.typeface = typeface(o)
        o.put("lh", lh.d()); o.put("y", (o.optDouble("wl").toFloat() - s * .06f + textP.fontMetrics.ascent).d())
    }
    /** a new text box that snaps to the nearest ruled line; fw > 0 = the area was dragged out */
    /** first and last ruled line a text can sit on (document pages keep their 72 px margin) */
    fun wlTop(page: JSONObject?, g: Int): Float = if ((page?.optDouble("w", 0.0) ?: 0.0) > 0 && page?.optInt("mg") == 1) Math.ceil(72.0 / g).toFloat() * g else g.toFloat()
    fun wlBot(page: JSONObject?, g: Int): Float { val ph = page?.optDouble("h", 0.0)?.toFloat() ?: 0f; val lim = if (page?.optInt("mg") == 1) ph - 72f else ph; return max(wlTop(page, g), (lim / g).toInt() * g.toFloat()) }
    @Synchronized fun wlInit(o: JSONObject, x: Float, y: Float, fw: Float, page: JSONObject?, s: Int) {
        val g = (page?.optInt("sp", 32) ?: 32).coerceAtLeast(8)
        val pw = page?.optDouble("w", 0.0)?.toFloat() ?: 0f; val ph = page?.optDouble("h", 0.0)?.toFloat() ?: 0f
        var ln = Math.ceil(((y - g * .35f) / g).toDouble()).toFloat() * g
        if (pw > 0f) ln = ln.coerceIn(wlTop(page, g), wlBot(page, g))
        o.put("g", g); o.put("s", s.toDouble()); o.put("wl", ln.d()); wlFit(o)
        var ox = x; var f = fw
        if (pw > 0f && f <= 0f) { val xl = if (page?.optInt("mg") == 1) 72f else 24f; val xr = pw - xl; var tx = if (x < xl + g * 2) xl else max(xl, x); if (xr - tx < g * 4) tx = xl; ox = xl; f = xr - xl; if (tx > xl) o.put("ind", (tx - xl).d()) }
        o.put("x", ox.d()); if (f > 0f) o.put("fw", f.d())
        o.put("w", (if (f > 0f) f else 10f).d()); o.put("h", o.optDouble("lh")); if (fw <= 0f) o.put("ln", 1)
    }
    /** the rows of a text, each with whether it ends a paragraph (to carry the overflow on) */
    @Synchronized fun txRows(o: JSONObject): List<Pair<String, Boolean>> {
        textP.textSize = o.optDouble("s", 28.0).toFloat(); textP.typeface = typeface(o)
        val fw = o.optDouble("fw", 0.0).toFloat(); val ind = o.optDouble("ind", 0.0).toFloat()
        val out = ArrayList<Pair<String, Boolean>>()
        for (par in o.optString("tx").split("\n")) {
            val rows = ArrayList<String>(); var ln = ""
            fun lim() = if (out.isEmpty() && rows.isEmpty()) fw - ind else fw
            for (w in par.split(" ")) {
                val t = if (ln.isNotEmpty()) "$ln $w" else w
                if (fw > 0f && textP.measureText(t) > lim() && ln.isNotEmpty()) { rows.add(ln); ln = w } else ln = t
                while (fw > 0f && ln.length > 1 && textP.measureText(ln) > lim()) { val l = lim(); var k = ln.length - 1; while (k > 1 && textP.measureText(ln.substring(0, k)) > l) k--; rows.add(ln.substring(0, k)); ln = ln.substring(k) }
            }
            rows.add(ln); rows.forEachIndexed { i, r -> out.add(r to (i == rows.size - 1)) }
        }
        return out
    }
    fun joinRows(a: List<Pair<String, Boolean>>): String = a.mapIndexed { i, r -> r.first + (if (i < a.size - 1) (if (r.second) "\n" else " ") else "") }.joinToString("")
    fun wlLast(o: JSONObject): Float = o.optDouble("wl").toFloat() + (txLines(o).size - 1) * lineH(o)
    private fun isWl(o: JSONObject) = o.optString("t") == "tx" && o.has("wl")
    /**
     * Write on lines: text never sits on top of other text. Text under [anch] that it grew into moves down (and what is under that);
     * what no longer fits on [page] is cut off and returned, to continue at the top of the next page. [objs] loses the texts that moved away whole.
     */
    fun wlPush(objs: MutableList<JSONObject>, anch: List<JSONObject>, page: JSONObject, editing: JSONObject?, changed: MutableList<JSONObject>): List<JSONObject> {
        if (page.optDouble("w", 0.0) <= 0 || anch.isEmpty()) return emptyList()
        val top = anch[0].optDouble("wl").toFloat()
        var bot = -1e9f; var blh = 0f
        for (a in anch) { val l = wlLast(a); if (l >= bot) { bot = l; blh = lineH(a) } }
        for (p in objs.filter { isWl(it) && anch.none { a -> a === it } && it.optDouble("wl").toFloat() >= top - 1e-3f }.sortedBy { it.optDouble("wl") }) {
            val need = bot + blh; val wl = p.optDouble("wl").toFloat()
            if (wl < need - .5f) { val g = p.optInt("g", blh.toInt()).coerceAtLeast(1).toFloat(); val d = ceil((need - wl) / g - 1e-4f) * g; p.put("wl", (wl + d).toDouble()); p.put("y", p.optDouble("y") + d); changed.add(p) }
            val l = wlLast(p); if (l >= bot) { bot = l; blh = lineH(p) }
        }
        val lim = wlBot(page, anch[0].optInt("g", 32))
        val car = ArrayList<JSONObject>()
        for (p in objs.filter { isWl(it) && it !== editing && wlLast(it) > lim + .5f }.sortedBy { it.optDouble("wl") }) {
            val rows = txRows(p); val k = floor((lim - p.optDouble("wl").toFloat()) / lineH(p) + 1e-4f).toInt() + 1
            val c = JSONObject(p.toString()); c.put("id", InkRepo.newId()); c.put("q", System.currentTimeMillis()); c.remove("ind"); c.remove("ln")
            c.put("tx", joinRows(if (k > 0) rows.drop(k) else rows))
            if (k > 0) { p.put("tx", joinRows(rows.take(k))); measureText(p); changed.add(p) } else objs.removeAll { it === p }
            car.add(c)
        }
        return car
    }
    /** the carried texts go on top of [page] (in order), its own text moves down; returns what then overflows from this page */
    fun wlPlace(page: JSONObject, objs: MutableList<JSONObject>, car: List<JSONObject>, changed: MutableList<JSONObject>): List<JSONObject> {
        if (car.isEmpty()) return car
        var w = wlTop(page, car[0].optInt("g", 32)); val pw = page.optDouble("w", 0.0).toFloat(); val xl = if (page.optInt("mg") == 1) 72f else 24f
        for (c in car) {
            if (c.optDouble("x").toFloat() + c.optDouble("fw", 0.0).toFloat() > pw - xl + 1f) { c.put("x", xl.toDouble()); if (c.has("fw")) c.put("fw", (pw - 2 * xl).toDouble()) }
            c.put("wl", w.toDouble()); wlFit(c); measureText(c); objs.add(c); w = wlLast(c) + lineH(c)
        }
        return wlPush(objs, car, page, null, changed)
    }
    /** Headings (Word-style): Heading 1, 2 or 3 is bigger and bold; Normal (or the same level again) gives back the text's own size */
    private val HDK = floatArrayOf(1f, 1.6f, 1.35f, 1.15f)
    fun hdSet(o: JSONObject, h: Int) {
        if (o.optString("t") != "tx") return
        if (!o.has("hd")) { o.put("s0", o.optDouble("s", 28.0)); o.put("b0", o.optInt("b")) }
        if (h <= 0 || h == o.optInt("hd")) { if (o.has("hd")) { o.put("s", o.optDouble("s0", o.optDouble("s", 28.0))); o.put("b", o.optInt("b0")) }; o.remove("hd"); o.remove("s0"); o.remove("b0") }
        else { o.put("hd", h); o.put("s", max(8.0, Math.round(o.optDouble("s0") * HDK[h]).toDouble())); o.put("b", 1) }
        if (o.has("wl")) wlFit(o)
    }
    @Synchronized fun measureText(o: JSONObject) {
        textP.textSize = o.optDouble("s", 28.0).toFloat(); textP.typeface = typeface(o)
        val lines = txLines(o); val s = o.optDouble("s", 28.0)
        var w = 10f; for (l in lines) w = max(w, textP.measureText(l))
        val fw = o.optDouble("fw", 0.0).toFloat(); if (fw > 0f) w = fw
        o.put("w", w.d()); o.put("h", lines.size * lineH(o))
    }
    /** The lines of a text box. With a fixed width (fw, dragged out like Penly) long lines wrap inside it. */
    @Synchronized fun txLines(o: JSONObject): List<String> {
        textP.textSize = o.optDouble("s", 28.0).toFloat(); textP.typeface = typeface(o)
        val pars = o.optString("tx").split("\n"); val fw = o.optDouble("fw", 0.0).toFloat()
        if (fw <= 0f) return pars
        val out = ArrayList<String>(); val ind = o.optDouble("ind", 0.0).toFloat()
        for (par in pars) {
            var ln = ""
            for (w in par.split(" ")) {
                val t = if (ln.isNotEmpty()) "$ln $w" else w
                if (textP.measureText(t) > (if (out.isEmpty()) fw - ind else fw) && ln.isNotEmpty()) { out.add(ln); ln = w } else ln = t
                while (ln.length > 1 && textP.measureText(ln) > (if (out.isEmpty()) fw - ind else fw)) { val lim = if (out.isEmpty()) fw - ind else fw; var k = ln.length - 1; while (k > 1 && textP.measureText(ln.substring(0, k)) > lim) k--; out.add(ln.substring(0, k)); ln = ln.substring(k) }
            }
            out.add(ln)
        }
        return out
    }
    @Synchronized fun wrapLines(o: JSONObject): List<String> {
        textP.textSize = o.optDouble("s", 18.0).toFloat(); textP.typeface = typeface(o)
        val mw = o.optDouble("w", 200.0).toFloat() - 28; val out = ArrayList<String>()
        for (par in o.optString("tx").split("\n")) {
            var ln = ""
            for (w in par.split(" ")) { val t = if (ln.isNotEmpty()) "$ln $w" else w; if (textP.measureText(t) > mw && ln.isNotEmpty()) { out.add(ln); ln = w } else ln = t }
            out.add(ln)
        }
        return out
    }

    private val glowP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.argb(95, 150, 190, 255); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    /** Draws one object. editing = the object being edited elsewhere (its text is not drawn). */
    @Synchronized fun drawObj(c: Canvas, o: JSONObject, scale: Float, hide: Boolean = false) {
        val t = o.optString("t")
        val alpha0 = (o.optDouble("a", 1.0).toFloat().coerceIn(0f, 1f) * 255).toInt()
        val sw = SyncPlayer.w
        val alpha = if (sw >= 0 && t != "vo" && o.optLong("q") > sw) (alpha0 * .28f).toInt() else alpha0
        val glow = sw >= 0 && SyncPlayer.curId.isNotEmpty() && SyncPlayer.curId == o.optString("id")
        val colr = col(o.optString("c"))
        val w = o.optDouble("w", 3.0).toFloat()
        if (glow) glowP.strokeWidth = w + 9f
        c.save()
        val rot = o.optDouble("r", 0.0).toFloat()
        if (rot != 0f && t != "xl" && t != "tb") { val b = bounds(o); c.rotate(Math.toDegrees(rot.toDouble()).toFloat(), b.centerX(), b.centerY()) }
        strokeP.color = colr; strokeP.alpha = alpha; strokeP.strokeWidth = max(.01f, w); strokeP.pathEffect = null; strokeP.strokeCap = Paint.Cap.ROUND; strokeP.strokeJoin = Paint.Join.ROUND
        fillP.color = colr; fillP.alpha = alpha; fillP.clearShadowLayer()
        when (t) {
            "s" -> {
                val pts = ptsOf(o)
                if (pts != null && pts.a.size >= 2) {
                    val a = pts.a; val k = o.optString("k"); val full = !o.has("a") || o.optDouble("a", 1.0) >= 1.0
                    if ((k == "ink" || k == "pl" || k == "cal") && full) {
                        var r = pts.rib; if (r == null) { r = if (k == "cal") calGeo(a, pts.pr, w) else ribGeo(a, pts.pr, w, k); pts.rib = r }
                        if (k == "pl") { fillP.color = plCol(o.optString("c"), colr); fillP.alpha = alpha }
                        c.drawPath(r.p, fillP); c.drawPath(r.d, fillP)
                        if (glow) c.drawPath(r.p, glowP)
                    } else if (k == "brush" || k == "pencil") {
                        var p = pts.pen
                        if (p == null) { val (bp, bri) = brushPaths(a, pts.pr, w); pts.pen = bp; pts.bristle = bri != null; p = bp; brushBristle[pts] = bri }
                        c.drawPath(p, fillP)
                        if (glow) c.drawPath(p, glowP)
                        val bri = brushBristle[pts]
                        if (bri != null) { strokeP.alpha = (alpha * .3f).toInt(); strokeP.strokeWidth = max(.5f, w * .05f); strokeP.strokeCap = Paint.Cap.BUTT; c.drawPath(bri, strokeP) }
                    } else if (a.size < 4) {
                        c.drawCircle(a[0], a[1], max(.3f, w / 2), fillP)
                    } else {
                        var p = pts.pen; if (p == null) { p = plainPath(a); pts.pen = p }
                        if (glow) c.drawPath(p, glowP)
                        c.drawPath(p, strokeP)
                    }
                }
            }
            "line" -> { if (o.optString("cp") == "butt") strokeP.strokeCap = Paint.Cap.BUTT; c.drawLine(o.optDouble("x1").toFloat(), o.optDouble("y1").toFloat(), o.optDouble("x2").toFloat(), o.optDouble("y2").toFloat(), strokeP) }
            "rect" -> {
                val x1 = o.optDouble("x1").toFloat(); val x2 = o.optDouble("x2").toFloat(); val y1 = o.optDouble("y1").toFloat(); val y2 = o.optDouble("y2").toFloat()
                val x = min(x1, x2); val y = min(y1, y2); val ww = abs(x2 - x1); val hh = abs(y2 - y1); val r = min(ww, hh) / 2 * o.optDouble("rd", 0.0).toFloat() / 100f
                val rc = RectF(x, y, x + ww, y + hh)
                val fl = o.optString("fl")
                if (fl.isNotEmpty()) { fillP.color = col(fl); fillP.alpha = alpha; if (r > .5f) c.drawRoundRect(rc, r, r, fillP) else c.drawRect(rc, fillP) }
                if (r > .5f) c.drawRoundRect(rc, r, r, strokeP) else { strokeP.strokeJoin = Paint.Join.MITER; c.drawRect(rc, strokeP) }
            }
            "ell" -> {
                val x1 = o.optDouble("x1").toFloat(); val x2 = o.optDouble("x2").toFloat(); val y1 = o.optDouble("y1").toFloat(); val y2 = o.optDouble("y2").toFloat()
                val rc = RectF(min(x1, x2), min(y1, y2), max(x1, x2).coerceAtLeast(min(x1, x2) + .2f), max(y1, y2).coerceAtLeast(min(y1, y2) + .2f))
                val fl = o.optString("fl")
                if (fl.isNotEmpty()) { fillP.color = col(fl); fillP.alpha = alpha; c.drawOval(rc, fillP) }
                c.drawOval(rc, strokeP)
            }
            "tx" -> {
                val s = o.optDouble("s", 28.0).toFloat(); textP.textSize = s; textP.typeface = typeface(o); textP.color = colr; textP.alpha = alpha
                val x = o.optDouble("x").toFloat(); val y0 = o.optDouble("y").toFloat()
                val fm = textP.fontMetrics
                var i = 0
                val fw = o.optDouble("fw", 0.0).toFloat(); val al = o.optString("al")
                if (!hide) for (l in txLines(o)) {
                    val top = y0 + i * lineH(o)
                    val lw = textP.measureText(l); val lx = if (fw > 0f && al == "c") x + (fw - lw) / 2 else if (fw > 0f && al == "r") x + fw - lw else x + (if (i == 0) o.optDouble("ind", 0.0).toFloat() else 0f)
                    val bl = if (o.optDouble("lh", 0.0) > 0) top - fm.ascent else top + s * .1f - fm.ascent
                    c.drawText(l, lx, bl, textP)
                    if (o.optInt("u") == 1) { val uy = if (o.optDouble("lh", 0.0) > 0) bl + s * .1f else top + s * 1.1f; fillP.color = colr; fillP.alpha = alpha; c.drawRect(lx, uy, lx + lw, uy + max(1f, s / 16), fillP) }
                    i++
                }
            }
            "st" -> {
                val x = o.optDouble("x").toFloat(); val y = o.optDouble("y").toFloat(); val ww = o.optDouble("w", 200.0).toFloat(); val hh = o.optDouble("h", 150.0).toFloat()
                fillP.color = col(o.optString("f"), Color.parseColor("#dceeb1")); fillP.alpha = 255
                fillP.setShadowLayer(12f, 0f, 3f, Color.argb(70, 0, 0, 0))
                c.drawRoundRect(RectF(x, y, x + ww, y + hh), 10f, 10f, fillP); fillP.clearShadowLayer()
                if (!hide) {
                    val s = o.optDouble("s", 18.0).toFloat(); textP.textSize = s; textP.typeface = typeface(o); textP.color = col(o.optString("c"), Color.parseColor("#1b1b1b")); textP.alpha = 255
                    val fm = textP.fontMetrics
                    wrapLines(o).forEachIndexed { i, l -> c.drawText(l, x + 14, y + 14 + i * s * 1.35f - fm.ascent, textP) }
                }
            }
            "cn" -> InkConn.draw(c, o, strokeP, null)
            "img" -> InkImages.draw(c, o)
            "xl" -> XlPaint.draw(c, o)
            "tb" -> Tbl.draw(c, o)
            "vo" -> {
                // website voMarker(): a small dark-glass tile with a soft glow in the theme colour
                val x = o.optDouble("x").toFloat(); val y = o.optDouble("y").toFloat(); val ww = o.optDouble("w", 40.0).toFloat()
                val cx = x + ww / 2; val cy = y + ww / 2; val n = o.optJSONArray("cl")?.length() ?: 0
                VoArt.tile(c, x, y, ww, false, false)
                if (o.has("rpl")) VoArt.play(c, cx, cy, ww * .27f)
                else if (n > 0) VoArt.bars(c, cx, cy, ww * .46f, max(.6f, ww * .07f), false)
                else VoArt.mic(c, cx, cy, ww * .5f, VoArt.ac())
                if (n > 1 && !o.has("rpl")) VoArt.count(c, n, x, y, ww)
                val nm = o.optString("name"); if (nm.isNotEmpty()) VoArt.label(c, nm, cx, y + ww * 1.12f, ww)
            }
            "xl" -> {
                val x = o.optDouble("x").toFloat(); val y = o.optDouble("y").toFloat(); val ww = o.optDouble("w", 200.0).toFloat(); val hh = o.optDouble("h", 120.0).toFloat()
                val rc = RectF(x, y, x + ww, y + hh)
                fillP.color = Color.argb(235, 255, 255, 255); c.drawRect(rc, fillP)
                strokeP.color = Color.argb(160, 120, 130, 150); strokeP.strokeWidth = 1f; strokeP.alpha = 255
                val cols = 4; val rows = max(2, (hh / 28).toInt())
                for (i in 0..cols) c.drawLine(x + ww * i / cols, y, x + ww * i / cols, y + hh, strokeP)
                for (j in 0..rows) c.drawLine(x, y + hh * j / rows, x + ww, y + hh * j / rows, strokeP)
            }
        }
        c.restore()
    }
    private val brushBristle = WeakHashMap<Pts, Path?>()

    // ---- page template (grid, dots, lines) with levels that fade in and out as you zoom, like the website
    private fun smooth(u: Float) = if (u <= 0) 0f else if (u >= 1) 1f else u * u * (3 - 2 * u)
    /** document pages keep their lines inside a 72 px (19 mm) margin, like Word, so nothing is lost at the paper edge when printed */
    @Synchronized fun template(c: Canvas, page: JSONObject, bg: Int, x0: Float, y0: Float, x1: Float, y1: Float, z: Float) {
        val pw = page.optDouble("w", 0.0).toFloat(); val ph = page.optDouble("h", 0.0).toFloat(); val t = page.optString("tp", "b")
        if (page.optInt("mg") == 1 && pw > 0 && t != "t" && t != "b" && t.isNotEmpty()) {
            val M = 72f; val a0 = max(x0, M); val b0 = max(y0, M); val a1 = min(x1, pw - M); val b1 = min(y1, ph - M)
            if (a1 <= a0 || b1 <= b0) return
            c.save(); c.clipRect(M - .5f, M - .5f, pw - M + .5f, ph - M + .5f); templateIn(c, page, bg, a0, b0, a1, b1, z); c.restore(); return
        }
        templateIn(c, page, bg, x0, y0, x1, y1, z)
    }
    private fun templateIn(c: Canvas, page: JSONObject, bg: Int, x0: Float, y0: Float, x1: Float, y1: Float, z: Float) {
        val t = page.optString("tp", "b"); val s = max(4f, page.optDouble("sp", 32.0).toFloat())
        if (t.isEmpty() || t == "b") return
        val pw = page.optDouble("w", 0.0).toFloat(); val ph = page.optDouble("h", 0.0).toFloat(); val inf = pw <= 0
        val dk = Color.luminance(bg) < .5f; val A = if (dk) .17f else .2f; val rgb = if (dk) 255 else 0
        fun colA(a: Float) = Color.argb((255 * A * a).toInt().coerceIn(0, 255), rgb, rgb, rgb)
        strokeP.strokeCap = Paint.Cap.BUTT; strokeP.pathEffect = null
        if (t == "t" && !inf) {
            strokeP.color = colA(1f); strokeP.strokeWidth = max(1.5f, 1.2f / z)
            val m = 48f; val C = page.optInt("cl", 4); val Rw = page.optInt("rw", 6); val cw = (pw - 2 * m) / C; val rh = (ph - 2 * m) / Rw
            for (i in 0..C) c.drawLine(m + i * cw, m, m + i * cw, ph - m, strokeP)
            for (j in 0..Rw) c.drawLine(m, m + j * rh, pw - m, m + j * rh, strokeP)
            return
        }
        val k = if (t == "t") "g" else t
        val minPx = if (k == "d") 11f else 15f; val M = 4f
        var i0 = 0; while (s * z * M.pow(i0) < minPx && i0 < 14) i0++
        val lv = ArrayList<Pair<Int, Float>>()
        if (!inf) { if (s * z >= 5f) lv.add(0 to 1f) }
        else if (i0 > 0) { val f = smooth((s * z * M.pow(i0 - 1) - .6f * minPx) / (.4f * minPx)); if (f > .02f) lv.add((i0 - 1) to f); lv.add(i0 to (if (1 - f < .02f) 0f else 1 - f)) }
        else lv.add(0 to 1f)
        for ((i, a) in lv) {
            if (a <= 0f) continue
            val sp = s * M.pow(i); if (sp * z > 6000) continue
            val gx = floor(x0 / sp) * sp; val gy = floor(y0 / sp) * sp
            if (k == "d") {
                fillP.color = colA(a); fillP.alpha = (255 * A * a).toInt().coerceIn(0, 255); val r = max(1.5f, 1.2f / z)
                var x = gx; while (x <= x1) { var y = gy; while (y <= y1) { c.drawCircle(x, y, r, fillP); y += sp }; x += sp }
                continue
            }
            strokeP.color = colA(a); strokeP.strokeWidth = 1f / z
            var y = gy; while (y <= y1) { if (inf || y > 0) c.drawLine(x0, y, x1, y, strokeP); y += sp }
            if (k == "g") { var x = gx; while (x <= x1) { if (inf || x > 0) c.drawLine(x, y0, x, y1, strokeP); x += sp } }
        }
        strokeP.strokeCap = Paint.Cap.ROUND
    }
}

/** A number for saving: a Float such as 12.3f becomes 12.3 and not 12.300000190734863, so pages stay as small as on the website. */
fun Number.d(): Double = if (this is Float) this.toString().toDouble() else this.toDouble()


/** The voice and replay buttons on the page and the audio badge, drawn like the website (voTile / voBars / voLabel). */
internal object VoArt {
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val s = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
    fun ac(): Int = try { IT.ac.let { Color.argb((it.alpha * 255).toInt(), (it.red * 255).toInt(), (it.green * 255).toInt(), (it.blue * 255).toInt()) } } catch (e: Exception) { Color.parseColor("#a9b9ff") }
    private fun shape(c: Canvas, x: Float, y: Float, z: Float, circ: Boolean, inset: Float, p: Paint) {
        if (circ) c.drawCircle(x + z / 2, y + z / 2, z / 2 - inset, p)
        else { val r = max(0f, z * .3f - inset); c.drawRoundRect(RectF(x + inset, y + inset, x + z - inset, y + z - inset), r, r, p) }
    }
    fun tile(c: Canvas, x: Float, y: Float, z: Float, on: Boolean, circ: Boolean) {
        val a = ac(); val cx = x + z / 2; val cy = y + z / 2
        f.style = Paint.Style.FILL; f.color = Color.WHITE
        f.shader = LinearGradient(0f, y, 0f, y + z, Color.parseColor("#26252f"), Color.parseColor("#0d0c12"), Shader.TileMode.CLAMP)
        f.setShadowLayer(z * .32f, 0f, z * .08f, Color.argb(115, 0, 0, 0)); shape(c, x, y, z, circ, 0f, f); f.clearShadowLayer()
        f.shader = RadialGradient(cx, cy + z * .12f, z * .62f, Color.argb(if (on) 140 else 82, Color.red(a), Color.green(a), Color.blue(a)), Color.argb(0, Color.red(a), Color.green(a), Color.blue(a)), Shader.TileMode.CLAMP)
        shape(c, x, y, z, circ, 0f, f)
        f.shader = LinearGradient(0f, y, 0f, y + z * .55f, Color.argb(33, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP)
        shape(c, x, y, z, circ, 0f, f); f.shader = null
        val lw = max(.5f, z * .028f); s.shader = null; s.strokeWidth = lw; s.color = if (on) a else Color.argb(43, 255, 255, 255); shape(c, x, y, z, circ, lw / 2, s)
        if (on) {
            s.strokeWidth = max(.8f, z * .05f); s.color = Color.argb(102, Color.red(a), Color.green(a), Color.blue(a))
            if (circ) c.drawCircle(cx, cy, z / 2 + z * .09f, s) else { val rr = z * .3f * 1.25f; c.drawRoundRect(RectF(x - z * .08f, y - z * .08f, x + z * 1.08f, y + z * 1.08f), rr, rr, s) }
        }
    }
    fun bars(c: Canvas, cx: Float, cy: Float, h: Float, w: Float, on: Boolean) {
        val hs = if (on) floatArrayOf(.55f, .95f, .7f, 1f, .5f) else floatArrayOf(.36f, .68f, 1f, .6f, .32f); val gap = w * 1.65f
        s.shader = LinearGradient(0f, cy - h / 2, 0f, cy + h / 2, Color.WHITE, ac(), Shader.TileMode.CLAMP); s.strokeWidth = w; s.color = Color.WHITE
        for (i in 0 until 5) { val bx = cx + (i - 2) * gap; val d = max(w * .1f, (hs[i] * h - w) / 2); c.drawLine(bx, cy - d, bx, cy + d, s) }
        s.shader = null
    }
    fun play(c: Canvas, cx: Float, cy: Float, r: Float) {
        f.shader = null; f.style = Paint.Style.FILL; f.color = ac(); c.drawCircle(cx, cy, r, f)
        f.color = Color.parseColor("#0b0716"); val p = Path(); p.moveTo(cx - r * .34f, cy - r * .5f); p.lineTo(cx + r * .56f, cy); p.lineTo(cx - r * .34f, cy + r * .5f); p.close(); c.drawPath(p, f)
    }
    fun mic(c: Canvas, cx: Float, cy: Float, size: Float, col: Int) {
        val k = size / 24f; val ox = cx - 12 * k; val oy = cy - 12 * k
        f.shader = null; f.style = Paint.Style.FILL; f.color = col
        c.drawRoundRect(RectF(ox + 9 * k, oy + 3.3f * k, ox + 15 * k, oy + 15 * k), 3 * k, 3 * k, f)
        s.shader = null; s.color = col; s.strokeWidth = max(.8f, 1.9f * k)
        val cr = Path(); cr.moveTo(ox + 6.4f * k, oy + 11.2f * k); cr.arcTo(RectF(ox + 6.4f * k, oy + 5.6f * k, ox + 17.6f * k, oy + 16.8f * k), 180f, -180f, false)
        cr.moveTo(ox + 12 * k, oy + 16.9f * k); cr.lineTo(ox + 12 * k, oy + 20.3f * k); cr.moveTo(ox + 9 * k, oy + 20.3f * k); cr.lineTo(ox + 15 * k, oy + 20.3f * k)
        c.drawPath(cr, s)
    }
    fun count(c: Canvas, n: Int, x: Float, y: Float, z: Float) {
        val fs = z * .2f; val h = z * .32f; val t = n.toString(); tp.textSize = fs
        val w = max(h, tp.measureText(t) + fs * .9f); val bx = x + z - w * .62f; val by = y - h * .38f; val rc = RectF(bx, by, bx + w, by + h)
        f.shader = null; f.style = Paint.Style.FILL; f.color = ac(); c.drawRoundRect(rc, h / 2, h / 2, f)
        s.shader = null; s.strokeWidth = max(.6f, z * .04f); s.color = Color.parseColor("#0d0c12"); c.drawRoundRect(rc, h / 2, h / 2, s)
        tp.color = Color.parseColor("#0b0716"); tp.textAlign = Paint.Align.CENTER; val fm = tp.fontMetrics; c.drawText(t, bx + w / 2, by + h / 2 - (fm.ascent + fm.descent) / 2, tp)
    }
    fun label(c: Canvas, t: String, cx: Float, y: Float, z: Float) {
        val fs = max(5f, z * .22f); tp.textSize = fs; val str = t.take(16)
        val w = tp.measureText(str) + fs * 1.1f; val h = fs * 1.65f; val rc = RectF(cx - w / 2, y, cx + w / 2, y + h)
        f.shader = null; f.style = Paint.Style.FILL; f.color = Color.argb(219, 14, 13, 19); c.drawRoundRect(rc, h / 2, h / 2, f)
        s.shader = null; s.strokeWidth = max(.4f, z * .02f); s.color = Color.argb(36, 255, 255, 255); c.drawRoundRect(rc, h / 2, h / 2, s)
        tp.color = Color.parseColor("#f2f2f7"); tp.textAlign = Paint.Align.CENTER; val fm = tp.fontMetrics; c.drawText(str, cx, y + h / 2 - (fm.ascent + fm.descent) / 2, tp)
    }
}
