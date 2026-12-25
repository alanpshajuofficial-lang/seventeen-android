package app.seventeen

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Scribble to erase: was that meant to strike something out, or is it just writing?
 * The same steps and the same numbers as the website (apps/ink/ink.js, between the two "scribble to erase" marks): change both or neither.
 * 1. look: how the pen moved. A strike goes back and forth along one direction, pass over pass. Writing turns in many directions.
 * 2. under: what lies under it. Writing goes on empty paper; a strike runs all along ink that was already there.
 * 3. p: a small model weighs both (ScribbleModel, learned from hundreds of thousands of written and struck words).
 * 4. take: only what was really struck goes: whole words, never the line above or below.
 */
object Scribble {
    /** one thing on the page as lines the strike can run over. ink: writing; big: a picture or a note; th: typed text, how high its letters are; shape: a line, box, circle or connector */
    class Ob(val p: List<DoubleArray>, val ink: Boolean, val big: Boolean = false, val tag: Any? = null, val th: Double = 0.0, val shape: Boolean = false)
    class Hit(val hit: List<Ob>, val p: Double, val f: DoubleArray)
    class Level(val name: String, val legs: Int, val p: Double)
    val levels = listOf(Level("Low", 6, .7), Level("Medium", 4, .6), Level("High", 3, .45))

    class Look(val q: DoubleArray, val m: Int, val L: Double, val k: IntArray, val legs: Int, val ml: Double, val D: Double, val x0: Double, val y0: Double, val x1: Double, val y1: Double, val coh: Double, val st: Double, val cv: Double, val tip: Double, val pit: Double)
    private class R(val o: Ob, val ix: Int, val x0: Double, val y0: Double, val x1: Double, val y1: Double) { val h = y1 - y0; val w = x1 - x0; var cov = 0.0; var L = 0.0; var my = 0.0; var own: R? = null; var pts = Dl() }
    private class Under(val R: List<R>, val near: List<R>, val h: Double, val inL: Double, val touch: Double, val cross: Int, val fill: Double, val on: Double, val legOn: Double)
    private class Dl { var a = DoubleArray(32); var n = 0; fun add(v: Double) { if (n == a.size) a = a.copyOf(n * 2); a[n++] = v }; fun arr() = a.copyOf(n) }
    private fun rnd(v: Double) = floor(v + .5)
    private fun med(a: List<Double>): Double = if (a.isEmpty()) 0.0 else a.sorted()[a.size shr 1]

    private fun even(a: DoubleArray, step: Double, cap: Int): Pair<DoubleArray, Double> {
        val n = a.size shr 1; var len = 0.0
        for (i in 1 until n) len += hypot(a[2 * i] - a[2 * i - 2], a[2 * i + 1] - a[2 * i - 1])
        val o = Dl(); o.add(a[0]); o.add(a[1]); if (len == 0.0) return o.arr() to 0.0
        val k = max(1.0, min(cap.toDouble(), rnd(len / step))).toInt(); val d = len / k
        var acc = 0.0; var j = 1; var i = 1
        while (i < n && j < k) {
            val x0 = a[2 * i - 2]; val y0 = a[2 * i - 1]; val s = hypot(a[2 * i] - x0, a[2 * i + 1] - y0)
            while (j < k && acc + s >= j * d) { val t = if (s != 0.0) (j * d - acc) / s else 0.0; o.add(x0 + (a[2 * i] - x0) * t); o.add(y0 + (a[2 * i + 1] - y0) * t); j++ }
            acc += s; i++
        }
        o.add(a[2 * n - 2]); o.add(a[2 * n - 1]); return o.arr() to len
    }

    private fun turns(t: DoubleArray, hy: Double): ArrayList<Int> {
        val o = ArrayList<Int>(); var d = 0; var lo = 0; var hi = 0
        for (i in 1 until t.size) {
            if (d == 0) {
                if (t[i] < t[lo]) lo = i; if (t[i] > t[hi]) hi = i
                if (t[i] - t[lo] > hy && lo <= hi) { o.add(lo); d = 1; hi = i } else if (t[hi] - t[i] > hy) { o.add(hi); d = -1; lo = i }
            } else if (d > 0) { if (t[i] > t[hi]) hi = i else if (t[hi] - t[i] > hy) { o.add(hi); d = -1; lo = i } }
            else { if (t[i] < t[lo]) lo = i else if (t[i] - t[lo] > hy) { o.add(lo); d = 1; hi = i } }
        }
        if (d != 0) o.add(if (d > 0) hi else lo); return o
    }

    private fun hull(q: DoubleArray, i0: Int, i1: Int): List<DoubleArray> {
        val pp = (i0..i1).map { doubleArrayOf(q[2 * it], q[2 * it + 1]) }.sortedWith(compareBy({ it[0] }, { it[1] }))
        fun cr(o: DoubleArray, a: DoubleArray, b: DoubleArray) = (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])
        val h = ArrayList<DoubleArray>()
        for (p in pp) { while (h.size > 1 && cr(h[h.size - 2], h[h.size - 1], p) <= 0) h.removeAt(h.size - 1); h.add(p) }
        val m = h.size + 1
        for (i in pp.size - 2 downTo 0) { val p = pp[i]; while (h.size >= m && cr(h[h.size - 2], h[h.size - 1], p) <= 0) h.removeAt(h.size - 1); h.add(p) }
        h.removeAt(h.size - 1); return h
    }

    /** an old pencil sends few points, so fast corners come in cut off: a soft curve through the points brings them back */
    private fun round(a: DoubleArray, z: Double): DoubleArray {
        val n = a.size shr 1; var len = 0.0
        for (i in 1 until n) len += hypot(a[2 * i] - a[2 * i - 2], a[2 * i + 1] - a[2 * i - 1])
        if (len / n < 7 / z) return a
        val o = Dl(); fun g(i: Int) = 2 * max(0, min(n - 1, i))
        for (i in 0 until n - 1) { val p = g(i - 1); val b = g(i); val c = g(i + 1); val d = g(i + 2)
            for (q in 0 until 4) { val t = q / 4.0; val t2 = t * t; val t3 = t2 * t
                for (v in 0 until 2) o.add(.5 * (2 * a[b + v] + (a[c + v] - a[p + v]) * t + (2 * a[p + v] - 5 * a[b + v] + 4 * a[c + v] - a[d + v]) * t2 + (3 * a[b + v] - a[p + v] - 3 * a[c + v] + a[d + v]) * t3)) } }
        o.add(a[2 * n - 2]); o.add(a[2 * n - 1]); return o.arr()
    }

    /** how the pen moved; null: surely not a strike. a0: the points as drawn, z: the zoom */
    fun look(a0: DoubleArray, z: Double): Look? {
        if (a0.size < 10) return null
        val a = round(a0, z); val n = a.size shr 1
        var x0 = 1e9; var y0 = 1e9; var x1 = -1e9; var y1 = -1e9
        for (i in 0 until n) { x0 = min(x0, a[2 * i]); x1 = max(x1, a[2 * i]); y0 = min(y0, a[2 * i + 1]); y1 = max(y1, a[2 * i + 1]) }
        val dia = hypot(x1 - x0, y1 - y0); if (dia < 16 / z) return null
        val (q, len) = even(a, max(1.5 / z, dia / 90), 700); val m = q.size shr 1; if (len < 1.25 * dia) return null
        /* the direction the passes run in: the direction most of the movement goes along */
        var sx = 0.0; var sy = 0.0; var sc = 0.0
        for (i in 2 until m) { val dx = q[2 * i] - q[2 * i - 4]; val dy = q[2 * i + 1] - q[2 * i - 3]; val l = hypot(dx, dy).let { if (it == 0.0) 1.0 else it }; sx += dx * dx / l; sy += dy * dy / l; sc += dx * dy / l }
        val coh = hypot(sx - sy, 2 * sc) / (sx + sy).let { if (it == 0.0) 1.0 else it }
        fun lens(t: DoubleArray, k: List<Int>) = (1 until k.size).map { abs(t[k[it]] - t[k[it - 1]]) }
        var k: ArrayList<Int>? = null; var t = DoubleArray(m); var u = DoubleArray(m); var side = 0
        /* a wide zigzag goes up and down as much as it goes along: then the passes run across, so that direction is tried too */
        while (side < 2 && k == null) {
            val th = .5 * atan2(2 * sc, sx - sy) + side * Math.PI / 2; val c = cos(th); val s = sin(th); t = DoubleArray(m); u = DoubleArray(m); var t0 = 1e9; var t1 = -1e9
            for (i in 0 until m) { val v = q[2 * i] * c + q[2 * i + 1] * s; t[i] = v; u[i] = -q[2 * i] * s + q[2 * i + 1] * c; t0 = min(t0, v); t1 = max(t1, v) }
            side++
            var e = turns(t, max(.06 * (t1 - t0), 4 / z)); if (e.size < 4) continue
            e = turns(t, max(max(.06 * (t1 - t0), 4 / z), .38 * med(lens(t, e)))); if (e.size > 3) k = e
        }
        val kk = k ?: return null
        if (kk[0] < 4) kk[0] = 0; if (kk[kk.size - 1] > m - 5) kk[kk.size - 1] = m - 1
        val l = lens(t, kk); val legs = l.size; val ml = med(l); val mean = l.sum() / legs; var sd = 0.0; for (v in l) sd += (v - mean) * (v - mean)
        val st = ArrayList<Double>(); val tip = ArrayList<Double>(); val pit = ArrayList<Double>()
        for (i in 1 until kk.size) st.add(hypot(q[2 * kk[i]] - q[2 * kk[i - 1]], q[2 * kk[i] + 1] - q[2 * kk[i - 1] + 1]) / ((kk[i] - kk[i - 1]) * len / (m - 1)).let { if (it == 0.0) 1.0 else it })
        for (i in 1 until kk.size - 1) { val w = .18 * min(l[i - 1], l[i]); var b = kk[i]; var f = kk[i]; while (b > kk[i - 1] && abs(t[b] - t[kk[i]]) < w) b--; while (f < kk[i + 1] && abs(t[f] - t[kk[i]]) < w) f++; tip.add(abs(u[b] - u[f]) / (l[i - 1] + l[i]) * 2) }
        val mm = (1 until kk.size).map { i -> doubleArrayOf((q[2 * kk[i]] + q[2 * kk[i - 1]]) / 2, (q[2 * kk[i] + 1] + q[2 * kk[i - 1] + 1]) / 2) }
        for (i in 2 until mm.size) pit.add(hypot(mm[i][0] - mm[i - 2][0], mm[i][1] - mm[i - 2][1]) / ml)
        return Look(q, m, len, kk.toIntArray(), legs, ml, dia, x0, y0, x1, y1, coh, med(st), sqrt(sd / legs) / mean, med(tip), med(pit))
    }

    private fun key(a: Double, b: Double): Long = (floor(a).toLong() shl 32) xor (floor(b).toLong() and 0xffffffffL)
    private fun key(a: Long, b: Long): Long = (a shl 32) xor (b and 0xffffffffL)

    /** what lies under it */
    private fun under(g: Look, obs: List<Ob>, z: Double): Under? {
        val q = g.q; val k = g.k
        val hs = (0 until k.size - 3).map { hull(q, k[it], k[it + 3]) }
        val box = hs.map { h -> doubleArrayOf(h.minOf { it[0] }, h.minOf { it[1] }, h.maxOf { it[0] }, h.maxOf { it[1] }) }
        val rs = obs.mapIndexed { ix, o -> var a = 1e9; var b = 1e9; var c = -1e9; var d = -1e9; for (p in o.p) for (i in p.indices step 2) { a = min(a, p[i]); c = max(c, p[i]); b = min(b, p[i + 1]); d = max(d, p[i + 1]) }; R(o, ix, a, b, c, d) }
        val near = rs.filter { it.x1 >= g.x0 && it.x0 <= g.x1 && it.y1 >= g.y0 && it.y0 <= g.y1 }; if (near.isEmpty()) return null
        val hh = near.filter { (it.o.ink || it.o.th > 0) && it.h > 3 / z }.map { if (it.o.th > 0) it.o.th else it.h }; val h = max(6 / z, min(if (hh.isNotEmpty()) med(hh) else 1e9, g.D)); val mg = min(min(.12 * h, .2 * g.ml), 5 / z)
        fun inside(x: Double, y: Double): Boolean {
            for (j in hs.indices) { val b = box[j]; if (x < b[0] - mg || x > b[2] + mg || y < b[1] - mg || y > b[3] + mg) continue; val pp = hs[j]; if (pp.size < 3) continue
                var ok = true; for (i in pp.indices) { val a = pp[i]; val e = pp[(i + 1) % pp.size]; val dx = e[0] - a[0]; val dy = e[1] - a[1]; if (dx * (y - a[1]) - dy * (x - a[0]) < -mg * hypot(dx, dy)) { ok = false; break } }
                if (ok) return true }
            return false
        }
        var inL = 0.0; var touch = 0.0; var cross = 0; val cells = HashSet<Int>(); val leg = IntArray(g.legs); val long = max(g.x1 - g.x0, g.y1 - g.y0).let { if (it == 0.0) 1.0 else it }; val hor = g.x1 - g.x0 >= g.y1 - g.y0
        for (r in near) { var all = 0.0; var ins = 0.0
            for (p in r.o.p) { val (e, el) = even(p, max(.8 / z, h / 9), if (r.o.ink) 160 else 400); r.pts.add(Double.NaN); r.pts.add(Double.NaN); val w = if (e.size > 2) el / ((e.size shr 1) - 1) else 0.0
                for (i in e.indices step 2) { val x = e[i]; val y = e[i + 1]; val ww = if (w != 0.0) w else h * .1; all += ww; if (inside(x, y)) { ins += ww; cells.add(min(9.0, floor((if (hor) x - g.x0 else y - g.y0) / long * 10)).toInt()) }; r.pts.add(x); r.pts.add(y) } }
            r.L = all; r.cov = if (all != 0.0) ins / all else 0.0; if (r.cov > .02) { inL += ins; touch += all } }
        /* how much of the pen's own way ran over that ink, and how many of the passes did */
        val gr = HashMap<Long, Dl>(); val gg = max(.3 * h, 4 / z)
        for (r in near) if (r.cov > .02) for (i in 0 until r.pts.n step 2) { val x = r.pts.a[i]; if (x.isNaN()) continue; val y = r.pts.a[i + 1]; val e = gr.getOrPut(key(x / gg, y / gg)) { Dl() }; if (e.n < 12) { e.add(x); e.add(y) } }
        /* how many lines of ink the pen cut through: writing cuts a few, a strike cuts one after the other on every pass */
        val sg = HashMap<Long, Dl>(); val ss = max(.6 * h, 6 / z)
        for (r in near) if (r.cov > .02) for (i in 2 until r.pts.n step 2) { val ax = r.pts.a[i - 2]; val ay = r.pts.a[i - 1]; val bx = r.pts.a[i]; val by = r.pts.a[i + 1]; if (ax.isNaN() || bx.isNaN()) continue; val e = sg.getOrPut(key((ax + bx) / 2 / ss, (ay + by) / 2 / ss)) { Dl() }; e.add(ax); e.add(ay); e.add(bx); e.add(by) }
        for (i in 1 until g.m) { val px = q[2 * i - 2]; val py = q[2 * i - 1]; val qx = q[2 * i]; val qy = q[2 * i + 1]; val cx = floor((px + qx) / 2 / ss).toLong(); val cy = floor((py + qy) / 2 / ss).toLong()
            for (a in -1L..1L) for (b in -1L..1L) { val s = sg[key(cx + a, cy + b)] ?: continue; val e = s.a; var v = 0
                while (v < s.n) { val d1 = (qx - px) * (e[v + 1] - py) - (qy - py) * (e[v] - px); val d2 = (qx - px) * (e[v + 3] - py) - (qy - py) * (e[v + 2] - px)
                    if ((d1 > 0) != (d2 > 0)) { val wx = e[v + 2] - e[v]; val wy = e[v + 3] - e[v + 1]; val d3 = wx * (py - e[v + 1]) - wy * (px - e[v]); val d4 = wx * (qy - e[v + 1]) - wy * (qx - e[v]); if ((d3 > 0) != (d4 > 0)) cross++ }
                    v += 4 } } }
        var on = 0; var j = 0
        for (i in 0 until g.m) { while (j < g.legs - 1 && i > k[j + 1]) j++; val x = q[2 * i]; val y = q[2 * i + 1]; val cx = floor(x / gg).toLong(); val cy = floor(y / gg).toLong(); var hit = false
            var a = -1L; while (a < 2 && !hit) { var b = -1L; while (b < 2 && !hit) { val e = gr[key(cx + a, cy + b)]; if (e != null) { var v = 0; while (v < e.n) { if (hypot(e.a[v] - x, e.a[v + 1] - y) < gg) { hit = true; break }; v += 2 } }; b++ }; a++ }
            if (hit) { on++; leg[j]++ } }
        return Under(rs, near, h, inL, touch, cross, cells.size / 10.0, on.toDouble() / g.m, leg.count { it > 1 }.toDouble() / g.legs)
    }

    private fun feat(g: Look, v: Under) = doubleArrayOf(min(14.0, g.legs.toDouble()), g.coh, g.st, g.cv, g.tip, min(3.0, g.pit), min(20.0, g.ml / v.h), min(12.0, v.inL / g.D), v.legOn, v.on, if (v.touch != 0.0) v.inL / v.touch else 0.0, v.fill, min(20.0, g.D / v.h), min(12.0, v.inL / v.h), min(12.0, v.cross.toDouble() / g.legs))

    /* the model: a row of small yes/no trees, each adds a little. Written as one line: "f<limit" is a question (feature number, limit) followed by the answer for less and for more; a plain number is the end */
    private val model: Pair<IntArray, DoubleArray> by lazy { val w = ScribbleModel.T.split(' '); IntArray(w.size) { val c = w[it].indexOf('<'); if (c < 0) -1 else w[it].substring(0, c).toInt() } to DoubleArray(w.size) { w[it].substring(w[it].indexOf('<') + 1).toDouble() } }
    fun p(f: DoubleArray): Double {
        val (kind, num) = model; var s = ScribbleModel.B; var i = 0
        fun skip() { val q = kind[i++]; if (q >= 0) { skip(); skip() } }
        fun go(): Double { val at = i++; if (kind[at] < 0) return num[at]; return if (f[kind[at]] <= num[at]) { val r = go(); skip(); r } else { skip(); go() } }
        while (i < kind.size) s += go()
        return 1 / (1 + exp(-s))
    }

    private class Uf(n: Int) { val p = IntArray(n) { it }; fun f(x: Int): Int { var i = x; while (p[i] != i) { p[i] = p[p[i]]; i = p[i] }; return i }; fun j(a: Int, b: Int) { val x = f(a); val y = f(b); p[x] = y } }
    private class Line { var i = 0.0; var L = 0.0; var o = 0.0; var c = 0.0 }
    private class Word { var L = 0.0; var i = 0.0; var y = 0.0; var ix = Int.MAX_VALUE; var iy = -1; val r = ArrayList<R>(); var x0 = 1e9; var x1 = -1e9; var y0 = 1e9; var y1 = -1e9; var cov = 0.0; lateinit var l: Line }

    /* what goes. The ink around is read as words and lines first: a word goes as a whole if it was mostly struck, or if one pass ran right through it. A line that was only brushed (the one above or below) keeps everything. */
    private fun take(g: Look, v: Under): LinkedHashSet<R> {
        val hit = LinkedHashSet<R>(); val h = v.h; val q = g.q
        val c = v.R.filter { r -> r.o.ink && r.x1 >= g.x0 - 5 * h && r.x0 <= g.x1 + 5 * h && r.y1 >= g.y0 - 2 * h && r.y0 <= g.y1 + 2 * h && r.h < 7 * h && r.w < max(16 * h, 1.5 * g.D) && !(r.w > 9 * h && r.h < .5 * h) }.sortedBy { it.x0 }
        for (r in c) { var a = 0.0; var n = 0; for (p in r.o.p) for (i in 1 until p.size step 2) { a += p[i]; n++ }; r.my = a / n; if (r.L == 0.0) r.L = r.w + r.h }
        fun near(a: R, b: R): Boolean { if (abs(a.ix - b.ix) > 14) return false; val d = abs(a.my - b.my); return d < .75 * max(h, min(a.h, b.h)) || (d < 1.2 * h && min(a.y1, b.y1) - max(a.y0, b.y0) > .7 * min(a.h, b.h)) }
        fun dot(r: R) = r.w < .4 * h && r.h < .45 * h
        /* letters that belong together: the gap inside words is smaller than the gap between them; find where the gaps jump */
        val gaps = ArrayList<Double>(); val bs = c.filter { !dot(it) }
        for (i in bs.indices) { val e = bs[i].x1; var b = 1e9; for (k in bs.indices) if (k != i && near(bs[i], bs[k]) && bs[k].x1 > e && bs[k].x0 > bs[i].x0) b = min(b, bs[k].x0 - e); if (b < 3 * h) gaps.add(max(.05 * h, b)) }
        gaps.sort(); var lim = .4 * h; var best = 1.35
        for (i in 1 until gaps.size) { val m = (gaps[i] + gaps[i - 1]) / 2; if (m < .2 * h || m > 1.1 * h) continue; val r = gaps[i] / gaps[i - 1]; if (r > best) { best = r; lim = m } }
        val uw = Uf(c.size); val at = HashMap<R, Int>(); c.forEachIndexed { i, r -> at[r] = i }
        for (i in c.indices) { var k = i + 1; while (k < c.size && c[k].x0 < c[i].x1 + max(lim, .5 * h)) { val a = c[i]; val b = c[k]; val gx = b.x0 - a.x1; val da = dot(a); val db = dot(b)
            if (da != db) { val d = if (da) a else b; val o = if (da) b else a; if (abs(d.ix - o.ix) < 16 && gx < .35 * h && ((d.my < o.my && o.y0 - d.y1 < 1 * h) || (d.my >= o.my && d.y0 < o.y1 + .2 * h))) { val w = d.own; d.own = if (w == null || abs(w.my - d.my) > abs(o.my - d.my)) o else w } }
            else if (near(a, b) && (if (a.w > 1.7 * h && b.w > 1.7 * h) min(lim, .15 * h) else if (a.w > 1.7 * h || b.w > 1.7 * h) min(lim, .25 * h) else lim) > gx && min(a.y1, b.y1) - max(a.y0, b.y0) > -.2 * h) uw.j(i, k)
            k++ } }
        c.forEachIndexed { i, r -> r.own?.let { uw.j(i, at[it]!!) } }
        val mw = LinkedHashMap<Int, Word>()
        c.forEachIndexed { i, r -> val w = mw.getOrPut(uw.f(i)) { Word() }; w.ix = min(w.ix, r.ix); w.iy = max(w.iy, r.ix); w.L += r.L; w.i += r.cov * r.L; w.y += r.my * r.L; w.r.add(r); w.x0 = min(w.x0, r.x0); w.x1 = max(w.x1, r.x1); w.y0 = min(w.y0, r.y0); w.y1 = max(w.y1, r.y1) }
        val ws = mw.values.sortedBy { it.x0 }; for (w in ws) { w.y /= w.L; w.cov = w.i / w.L }
        val ul = Uf(ws.size)
        for (i in ws.indices) { var n = -1; var d = 1e9; for (k in i + 1 until ws.size) { val a = ws[i]; val b = ws[k]; if (abs(a.y - b.y) < .8 * h && (b.ix > a.ix && b.ix - a.iy < 9 || abs(a.y - b.y) < .35 * h) && b.x0 - a.x1 < 6 * h && b.x0 - a.x1 < d) { d = b.x0 - a.x1; n = k } }; if (n >= 0) ul.j(i, n) }
        /* where the middle of the strike runs, and how far it reaches up and down from there: a struck line lies near the middle, a brushed one at the edge */
        var ax = 0.0; var ay = 0.0; var xx = 0.0; var xy = 0.0; val n = g.m
        for (i in 0 until n) { ax += q[2 * i]; ay += q[2 * i + 1] }; ax /= n; ay /= n
        for (i in 0 until n) { val d = q[2 * i] - ax; xx += d * d; xy += d * (q[2 * i + 1] - ay) }
        var sl = if (xx != 0.0) xy / xx else 0.0; if (abs(sl) > .25 || g.x1 - g.x0 < 2 * (g.y1 - g.y0)) sl = 0.0
        var lo = 1e9; var hi = -1e9; for (i in 0 until n) { val d = q[2 * i + 1] - ay - sl * (q[2 * i] - ax); lo = min(lo, d); hi = max(hi, d) }
        val mid = (lo + hi) / 2; val half = max((hi - lo) / 2, .3 * h)
        fun off(w: Word, m: Double) = abs(w.y - ay - sl * (m - ax) - mid) / half
        val my = LinkedHashMap<Int, Line>()
        ws.forEachIndexed { i, w -> val l = my.getOrPut(ul.f(i)) { Line() }; w.l = l; for (r in w.r) { val m = (r.x0 + r.x1) / 2; if (m > g.x0 && m < g.x1) { l.i += r.cov * r.L; l.L += r.L; l.o += off(w, m) * r.L } } }
        var top = 0.0; for (l in my.values) { l.c = if (l.L != 0.0) l.i / l.L else 0.0; l.o = if (l.L != 0.0) l.o / l.L else 9.0; if (l.L > 1.5 * h) top = max(top, l.c) }
        /* does one pass run right through the word? */
        fun through(x0: Double, y0: Double, x1: Double, y1: Double): Boolean { val hh = y1 - y0; val a = y0 + .12 * hh; val b = y1 - .08 * hh; val wide = max(.62 * (x1 - x0), .1 * h)
            for (j in 0 until g.legs) { var l = 1e9; var r = -1e9; for (i in g.k[j]..g.k[j + 1]) { val x = q[2 * i]; val y = q[2 * i + 1]; if (x >= x0 - .1 * h && x <= x1 + .1 * h && y >= a && y <= b) { l = min(l, x); r = max(r, x) } }; if (r - l >= wide || (x1 - x0 < .5 * h && r >= l)) return true }
            return false }
        /* the line that was struck most is always meant */
        var bl: Line? = null; var bv = 0.0; for (l in my.values) { val s = if (l.L > h) l.c * max(.15, 1.3 - l.o) else 0.0; if (s > bv) { bv = s; bl = l } }
        for (w in ws) { val o = off(w, (w.x0 + w.x1) / 2); val ok = w.l === bl || w.l.c >= .42 * top && (w.l.o < .8 || (w.l.o < 1 && w.l.c > .62)) || (w.cov > .7 && o < .6)
            val whole = ok && w.x1 - w.x0 < 1.8 * (g.x1 - g.x0) + h && (w.cov > .48 || (w.cov > .03 || w.x1 > g.x0 && w.x0 < g.x1) && through(w.x0, w.y0, w.x1, w.y1))
            for (r in w.r) if (whole || (ok && (r.cov > .6 || w.cov > .3 && r.cov > .1 && through(r.x0, r.y0, r.x1, r.y1)))) hit.add(r) }
        /* no letter stays standing inside a struck line: what lies between its ends goes with it */
        for (l in my.values) { var all = 0.0; var gone = 0.0; var x0 = 1e9; var x1 = -1e9; val rs = ArrayList<Triple<R, Double, Word>>()
            for (w in ws) if (w.l === l) for (r in w.r) { val m = (r.x0 + r.x1) / 2; if (m > g.x0 && m < g.x1) { all += r.L; rs.add(Triple(r, m, w)) }; if (r in hit) { gone += r.L; x0 = min(x0, r.x0); x1 = max(x1, r.x1) } }
            if (gone > .65 * all) for ((r, m, w) in rs) if (m > x0 && m < x1 || (w.x0 > g.x0 - .6 * h && w.x1 < g.x1 + .6 * h)) hit.add(r) }
        val cs = c.toHashSet()
        for (r in v.near) if (r !in hit && r !in cs && r.cov > (if (r.o.big) .7 else .6) && !(r.o.big && hit.isNotEmpty())) hit.add(r)
        return hit
    }

    /** pictures, notes and shapes have no writing the model could look at: they go when straight passes, one more than for writing, run over nearly all of it. A shape's passes must also reach out of it on both sides: staying inside is colouring it in */
    private fun bigOne(g: Look, v: Under, legs: Int) = g.legs > legs && g.coh > .9 && g.st > .93 && v.fill > .7 && v.near.none { it.o.ink && it.cov > .02 } &&
        v.near.any { r -> r.cov > .7 && (r.o.big || r.o.shape && (if (g.x1 - g.x0 >= g.y1 - g.y0) g.x0 < r.x0 - .02 * r.w && g.x1 > r.x1 + .02 * r.w else g.y0 < r.y0 - .02 * r.h && g.y1 > r.y1 + .02 * r.h)) }

    /** a: the stroke just drawn, as the hand moved. obs: what is around it. level: 1 low, 2 medium, 3 high. null: it was writing, or drawing */
    fun read(a: DoubleArray, z: Double, level: Int, obs: (Look) -> List<Ob>): Hit? {
        val s = levels[level.coerceIn(1, 3) - 1]; val g = look(a, z) ?: return null; if (g.legs < s.legs) return null
        val v = under(g, obs(g), z) ?: return null; if (v.inL == 0.0) return null
        val f = feat(g, v); val p = p(f); if (p < s.p && !bigOne(g, v, s.legs)) return null
        val hit = take(g, v); return if (hit.isEmpty()) null else Hit(hit.map { it.o }, p, f)
    }
}
