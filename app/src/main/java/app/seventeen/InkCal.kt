package app.seventeen

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The calligraphy pen, line for line the website's (ink.js, "calligraphy pen"); CalTest checks on every build that both give the same ink.
 * Raw pen spots are walked in equal little steps. Each spot of ink is the best smooth curve through the steps before it and a short way after it,
 * so shaky or angular writing comes out as clean strokes while it is written. Only the last few millimetres at the tip are still settling.
 * The thickness follows the direction: full going down, thin going up, thinnest sideways.
 */
class Cal(x0: Double, y0: Double, q0: Double, w: Double, val z: Double) {
    companion object {
        const val M = 2.2; private const val B = .34; private const val F = .15; private const val LAG = .07
        /** how tall the letters are (screen px): learned from the writing, kept from stroke to stroke */
        var tall = 0.0
        fun width(a: Double): Double { val s = sin(a); return if (s >= 0) .2 + .8 * (1 - (1 - s).pow(1.5)) else .2 + .18 * (-s).pow(1.3) }
        private val CK = HashMap<Long, DoubleArray>()
        private fun weights(b: Int, f: Int, fw: Int): DoubleArray {
            val key = b.toLong() * 1000003L * 1009L + f * 100003L + fw
            CK[key]?.let { return it }
            var s0 = 0.0; var s1 = 0.0; var s2 = 0.0; var s3 = 0.0; var s4 = 0.0; val n = b + f + 1; val w = DoubleArray(n)
            for (i in 0 until n) { val t = (i - b).toDouble(); val u = if (t < 0) -t / (b + 1) else t / (fw + 1); val q = 1 - u * u * u; val v = q * q * q; w[i] = v; s0 += v; s1 += v * t; s2 += v * t * t; s3 += v * t * t * t; s4 += v * t * t * t * t }
            s4 += s4 * (.05 + .5 * (1 - f.toDouble() / max(1, fw))) + 1e-9; s2 += 1e-9
            val d = s0 * (s2 * s4 - s3 * s3) - s1 * (s1 * s4 - s3 * s2) + s2 * (s1 * s3 - s2 * s2); val k = DoubleArray(n)
            if (abs(d) < 1e-9 || n < 4) for (i in 0 until n) k[i] = w[i] / s0
            else { val a = (s2 * s4 - s3 * s3) / d; val c = -(s1 * s4 - s2 * s3) / d; val e = (s1 * s3 - s2 * s2) / d; for (i in 0 until n) { val t = (i - b).toDouble(); k[i] = w[i] * (a + c * t + e * t * t) } }
            if (CK.size > 4000) CK.clear(); CK[key] = k; return k
        }
        private fun rnd(v: Double) = floor(v + .5) // JavaScript's Math.round
        private fun r2(v: Double) = rnd(v * 100) / 100
    }
    class Pen(var lx: Double, var ly: Double, var dx: Double = 0.0, var dy: Double = 0.0, var h: Double = 0.0, var n: Int = 0) { fun copy() = Pen(lx, ly, dx, dy, h, n) }
    class Ink { val p = ArrayList<Double>(); val pr = ArrayList<Int>() }

    private var bx = DoubleArray(512); private var by = DoubleArray(512); private var bq = DoubleArray(512)
    var count = 0; private set
    fun rawX(i: Int) = bx[i]
    fun rawY(i: Int) = by[i]
    var x = x0; private set
    var y = y0; private set
    var q = q0; private set
    private var rest = 0.0; private val h = .8 / z; private val thick = w * M
    private var size = if (tall > 0) tall else max(28.0, min(150.0, thick * z * 7)); private var size1 = size
    private var vy = y0; private var vd = 0; private var ve = y0; private var j = 0
    val out = Ink(); private val st = Pen(x0, y0)

    init { add(x0, y0, q0) }
    private fun add(a: Double, b: Double, c: Double) { if (count == bx.size) { bx = bx.copyOf(count * 2); by = by.copyOf(count * 2); bq = bq.copyOf(count * 2) }; bx[count] = a; by[count] = b; bq[count] = c; count++ }
    private fun turn(y: Double) {
        val m = size1 * .22 / z
        if (vd >= 0 && y > ve) ve = y
        if (vd <= 0 && y < ve) ve = y
        val sp = abs(ve - vy) * z
        if (vd == 0) { if (abs(y - vy) > m) vd = if (y > vy) 1 else -1 }
        else if ((ve - y) * vd > m) { vy = ve; vd = -vd; ve = y; size1 += (max(12.0, min(260.0, sp)) - size1) * .4; tall = size1 }
        else if (sp > size1 * 1.25) size1 = min(260.0, sp / 1.25)
    }
    private fun back() = max(4, rnd(size * B / .8).toInt())
    private fun ahead() = max(3, rnd(size * F / .8).toInt())
    private val at = DoubleArray(2)
    private fun fit(j: Int, b: Int, f: Int) {
        val bb = min(b, j); val ff = min(f, count - 1 - j); val k = weights(bb, ff, f); var sx = 0.0; var sy = 0.0; var i = 0
        for (m in j - bb..j + ff) { sx += k[i] * bx[m]; sy += k[i] * by[m]; i++ }
        at[0] = sx; at[1] = sy
    }
    private fun put(t: Pen, x: Double, y: Double, q: Double, o: Ink, end: Boolean) {
        val mx = x - t.lx; val my = y - t.ly; val m = hypot(mx, my)
        if (t.n == 0) { t.n = 1; t.lx = x; t.ly = y; return }
        if (m < (if (end) .3 * h else max(1.5, min(3.2, size * .03)) / z)) return
        val ux = mx / m; val uy = my / m
        if (t.n == 1) { t.dx = ux; t.dy = uy } else { val g = 1 - exp(-m / max(thick * .16, size * .045 / z)); t.dx += (ux - t.dx) * g; t.dy += (uy - t.dy) * g }
        val w = width(atan2(t.dy, t.dx)) * (.86 + .28 * q)
        if (t.n == 1) { t.h = w; o.p.add(r2(t.lx)); o.p.add(r2(t.ly)); o.pr.add(rnd(w * 80).toInt()) } else t.h += (w - t.h) * (1 - exp(-m / max(max(1.2 / z, thick * .38), size * .04 / z)))
        t.n = 2; o.p.add(r2(x)); o.p.add(r2(y)); o.pr.add(rnd(t.h * 80).toInt()); t.lx = x; t.ly = y
    }
    fun feed(px: Double, py: Double, pq: Double) {
        val dd = hypot(px - x, py - y); if (dd < 1e-6) return
        var d = h - rest; val x0 = x; val y0 = y; val q0 = q
        while (d <= dd) {
            val u = d / dd; val yy = y0 + (py - y0) * u
            add(x0 + (px - x0) * u, yy, q0 + (pq - q0) * u); turn(yy); size += (size1 - size) * .03
            val b = back(); val f = ahead()
            while (j + f < count) { fit(j, b, f); put(st, at[0], at[1], bq[j], out, false); j++ }
            d += h
        }
        rest = dd - (d - h); x = px; y = py; q = pq
    }
    /** the ink between the final part and the pen. all: right up to the pen, because it was lifted */
    fun tail(all: Boolean): Ink {
        val t = st.copy(); val o = Ink(); val b = back(); val f = ahead(); val e = if (all) count else max(j, count - rnd(size * LAG / .8).toInt())
        for (i in j until e) { fit(i, b, f); put(t, at[0], at[1], bq[i], o, false) }
        if (e > j) { if (all) { at[0] = x; at[1] = y } else fit(e - 1, b, f); put(t, at[0], at[1], bq[e - 1], o, true) }
        return o
    }
}
