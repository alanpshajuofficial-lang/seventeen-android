package app.seventeen

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * The calligraphy pen, line for line the website's (ink.js, "calligraphy pen"); CalTest checks on every build that both give the same ink.
 * Raw pen spots are walked in equal little steps. Each spot of ink is the best smooth curve through the steps before it and a short way after it,
 * so shaky or angular writing comes out as clean strokes while it is written. Only the last few millimetres at the tip are still settling.
 * The thickness follows the direction only, never the speed: the pen size going down, about a third of it going up, thinnest sideways.
 */
class Cal(x0: Double, y0: Double, q0: Double, w: Double, val z: Double) {
    companion object {
        const val M = 1.6; private const val F = .2; private const val K = .16; private const val G = .6; private const val LAG = .07; private const val TOL = .08
        private val WIN = doubleArrayOf(.32, .55, .85, 1.3)
        /** how tall the writing is (screen px), learned stroke by stroke: only for how much the first bit of a stroke is calmed. The thickness is the pen size, always */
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
    class Pen(var lx: Double, var ly: Double) {
        var dx = 0.0; var dy = 0.0; var h = 0.0; var n = 0; var g = doubleArrayOf(1.0, 0.0, 0.0, 0.0)
        fun copy() = Pen(lx, ly).also { it.dx = dx; it.dy = dy; it.h = h; it.n = n; it.g = g.copyOf() }
    }
    class Ink { val p = ArrayList<Double>(); val pr = ArrayList<Double>() }

    private var bx = DoubleArray(512); private var by = DoubleArray(512); private var bq = DoubleArray(512)
    var count = 0; private set
    fun rawX(i: Int) = bx[i]
    fun rawY(i: Int) = by[i]
    var x = x0; private set
    var y = y0; private set
    var q = q0; private set
    private var rest = 0.0; private val h = .8 / z; private val thick = w * M
    private val t0 = if (tall > 0) tall else 60.0; private var size = 8.0
    private var minX = x0; private var maxX = x0; private var minY = y0; private var maxY = y0
    private var vy = y0; private var vd = 0; private var ve = y0; private val sp = ArrayList<Double>(); private var j = 0
    private val cs = ArrayList<Int>(); private var cb = -1; private var cbv = 0.0
    val out = Ink(); private val st = Pen(x0, y0)

    init { add(x0, y0, q0) }
    private fun add(a: Double, b: Double, c: Double) { if (count == bx.size) { bx = bx.copyOf(count * 2); by = by.copyOf(count * 2); bq = bq.copyOf(count * 2) }; bx[count] = a; by[count] = b; bq[count] = c; count++ }
    /** the stroke's own up and down moves tell how big it is, so small writing right after big writing keeps its shape */
    private fun turn(x: Double, y: Double) {
        if (y < minY) minY = y; if (y > maxY) maxY = y; if (x < minX) minX = x; if (x > maxX) maxX = x
        val dg = hypot(maxX - minX, maxY - minY) * z; val m = max(4.0, .14 * min(dg, t0)) / z
        if (vd >= 0 && y > ve) ve = y
        if (vd <= 0 && y < ve) ve = y
        if (vd == 0) { if (abs(y - vy) > m) vd = if (y > vy) 1 else -1 }
        else if ((ve - y) * vd > m) { sp.add(abs(ve - vy) * z); if (sp.size > 3) sp.removeAt(0); vy = ve; vd = -vd; ve = y }
        var t = min(330.0, dg)
        if (sp.isNotEmpty()) { t = abs(ve - vy) * z; for (v in sp) t = max(t, v); t = min(330.0, t) }
        val s = max(8.0, t * .8); size += (s - size) * (if (s < size) .12 else .15)
    }
    /* a flat little line is the cross of a t or a dash, not a dot */
    private fun dot(): Boolean { val x = maxX - minX; val y = maxY - minY; val l = hypot(x, y) * z
        return l < max(5.0, min(11.0, t0 * .19)) && !(l > 4 && x > 3 * y) }
    /** the pen was lifted: remember how tall this stroke was */
    private fun learn() { val t = min(330.0, (maxY - minY) * z); if (t >= 8) tall = if (tall > 0) tall + (t - tall) * (if (t > tall) .3 else .08) else t }
    /** how far ahead a spot looks before it is final; the very start of a stroke waits a little longer, so a shaky first move comes out clean */
    private fun ahead(j: Int) = max(max(3, rnd(size * F / .8).toInt()), rnd((if (sp.isNotEmpty()) size else t0 * .8) * G / .8).toInt() - j)
    private val at = DoubleArray(2)
    private fun bend(c: Int, k: Int): Double { val ux = bx[c] - bx[c - k]; val uy = by[c] - by[c - k]; val vx = bx[c + k] - bx[c]; val vy = by[c + k] - by[c]; return abs(atan2(ux * vy - uy * vx, ux * vx + uy * vy)) }
    /** a corner you meant (the notch of an r, the points of m, w and k) bends sharply in one spot, a round turn bends little by little. Nothing is smoothed across a corner, so letters keep their shape */
    private fun corner() {
        val a = max(2, rnd(size * .05 / .8).toInt()); val b = 2 * a; val c = count - 1 - b; if (c < b) return
        val t = bend(c, a); val t2 = bend(c, b); val lim = max(.95, min(1.5, .95 + (size - 45) * .025)) // small letters: finer corners; big ones: rounder
        if (t > lim && t > .72 * t2 && t2 > lim) { if (cb < 0 || t + t2 > cbv) { cb = c; cbv = t + t2 } } else if (cb >= 0 && c - cb >= a) { cs.add(cb); cb = -1 }
    }
    private fun fit(j: Int, b: Int, f: Int) {
        var bb = min(b, j); var ff = min(f, count - 1 - j)
        for (i in cs.indices.reversed()) { val c = cs[i]; if (c >= j) ff = min(ff, c - j) else { bb = min(bb, j - c); break } }
        if (cb >= j) ff = min(ff, cb - j)
        val k = weights(bb, ff, f); var sx = 0.0; var sy = 0.0; var i = 0
        for (m in j - bb..j + ff) { sx += k[i] * bx[m]; sy += k[i] * by[m]; i++ }
        at[0] = sx; at[1] = sy
    }
    /** the longest stretch that still says the same thing wins: a wobble is calmed over a long stretch, a real curve or corner keeps the short one */
    private fun best(j: Int, f: Int, t: Pen) {
        fit(j, max(4, rnd(size * WIN[0] / .8).toInt()), f); val x0 = at[0]; val y0 = at[1]; var x = x0; var y = y0; var g = 1.0; val tol = TOL * size / z
        for (k in 1..3) {
            val n = rnd(size * WIN[k] / .8).toInt(); val has = j >= n * .6; var q = 0.0
            if (has) { fit(j, n, f); val d = hypot(at[0] - x0, at[1] - y0) / tol; q = if (d <= .5) 1.0 else if (d >= 1) 0.0 else 1 - (d - .5) * 2; q = q * q * (3 - 2 * q) }
            t.g[k] += (q - t.g[k]) * .1; g *= t.g[k]
            if (!has || g < .01) continue
            x += (at[0] - x) * g; y += (at[1] - y) * g
        }
        at[0] = x; at[1] = y
    }
    private fun p1(v: Double) = rnd(v * 800) / 10
    private fun put(t: Pen, x: Double, y: Double, q: Double, o: Ink, end: Boolean) {
        val mx = x - t.lx; val my = y - t.ly; val m = hypot(mx, my)
        if (t.n == 0) { t.n = 1; t.lx = x; t.ly = y; return }
        if (m < (if (end) .3 * h else max(1.1, min(3.2, size * .03)) / z)) return
        val ux = mx / m; val uy = my / m
        if (t.n == 1) { t.dx = ux; t.dy = uy } else { val g = 1 - exp(-m / max(thick * .16, size * .045 / z)); t.dx += (ux - t.dx) * g; t.dy += (uy - t.dy) * g }
        val w = width(atan2(t.dy, t.dx)) * (.86 + .28 * q)
        if (t.n == 1) { t.h = w; o.p.add(r2(t.lx)); o.p.add(r2(t.ly)); o.pr.add(p1(w)) } else t.h += (w - t.h) * (1 - exp(-m / max(max(1.2 / z, thick * .38), size * .04 / z)))
        t.n = 2; o.p.add(r2(x)); o.p.add(r2(y)); o.pr.add(p1(t.h)); t.lx = x; t.ly = y
    }
    private var cx = x0; private var cy = y0; private var cq = q0
    /** fast writing: only a few spots per letter are reported; a curve is walked through them instead of straight lines */
    fun feed(px: Double, py: Double, pq: Double) {
        if (hypot(px - cx, py - cy) < 1e-6) return
        val x0 = x; val y0 = y; val q0 = q; val mx = (cx + px) / 2; val my = (cy + py) / 2; val mq = (cq + pq) / 2
        val n = max(1, min(24, ceil(hypot(mx - x0, my - y0) * z / 2).toInt()))
        for (i in 1..n) { val u = i.toDouble() / n; val v = 1 - u; walk(v * v * x0 + 2 * u * v * cx + u * u * mx, v * v * y0 + 2 * u * v * cy + u * u * my, q0 + (mq - q0) * u) }
        cx = px; cy = py; cq = pq
    }
    /** the pen was lifted: the last half step up to where it really was */
    fun end() { walk(cx, cy, cq); learn() }
    private fun walk(px: Double, py: Double, pq: Double) {
        val dd = hypot(px - x, py - y); if (dd < 1e-6) return
        var d = h - rest; val x0 = x; val y0 = y; val q0 = q
        while (d <= dd) {
            val u = d / dd; val yy = y0 + (py - y0) * u; val xx = x0 + (px - x0) * u
            add(xx, yy, q0 + (pq - q0) * u); turn(xx, yy); corner()
            while (count > 12 && !dot()) { val f = ahead(j); if (j + f + rnd(size * K / .8).toInt() >= count) break; best(j, f, st); put(st, at[0], at[1], bq[j], out, cs.contains(j)); j++ }
            d += h
        }
        rest = dd - (d - h); x = px; y = py; q = pq
    }
    /** the ink between the final part and the pen, with its fine tip. all: right up to the pen, because it was lifted */
    fun tail(all: Boolean): Ink {
        val o = Ink()
        if (all && out.pr.isEmpty() && dot()) { o.p.add(r2((minX + maxX) / 2)); o.p.add(r2((minY + maxY) / 2)); o.pr.add(115.0); return o }
        val t = st.copy(); val e = if (all) count else max(j, count - rnd(size * LAG / .8).toInt())
        for (i in j until e) { best(i, ahead(i), t); put(t, at[0], at[1], bq[i], o, i == e - 1 || cs.contains(i)) }
        return o
    }
}
