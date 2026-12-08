package app.seventeen

import app.seventeen.WA.Biquad
import app.seventeen.WA.Gain
import app.seventeen.WA.Node
import app.seventeen.WA.Osc
import app.seventeen.WA.Pan
import app.seventeen.WA.Shaper
import app.seventeen.WA.Src
import app.seventeen.WA.V
import kotlin.math.*

/** The recipe of every focus sound, written exactly like the website's sound code (same filters, same numbers, same random moments). */
object SoundGraphs {
    private fun rand(a: Double, b: Double) = a + Math.random() * (b - a)
    private fun clamp(x: Double, a: Double, b: Double) = max(a, min(b, x))
    private fun bq(type: String, f: Double, q: Double? = null) = Biquad(type, f, q)
    private fun gn(x: Double) = Gain(x)
    private fun pan(p: Double) = Pan(p)
    private fun chain(first: Node, vararg rest: Node): Node { var a = first; for (b in rest) { a.connect(b); a = b }; return a }
    private val STRIKES = listOf(0.0 to 9.0, 20.5 to 33.0, 40.8 to 45.6, 45.4 to 60.0)
    private val CURVE_IN = FloatArray(64) { sin(it / 63.0 * PI / 2).toFloat() }
    private val CURVE_OUT = FloatArray(64) { cos(it / 63.0 * PI / 2).toFloat() }

    private fun src(v: V, kind: String, rate: Double? = null): Src {
        val (buf, end) = WA.noiseOf(kind)
        val s = Src(buf); s.scale = WA.NOISE_GAIN; s.loop = true; s.loopStart = 0.0; s.loopEnd = end
        if (rate != null) s.rate = rate
        s.offset = Math.random() * (end - 0.2); s.startT = WA.time
        return s
    }
    private fun osc(type: String, f: Double): Osc { val o = Osc(type, f); o.startT = WA.time; return o }
    private fun lfo(f: Double, depth: Double, param: WA.Param) { val o = osc("sine", f); val g = gn(depth); o.connect(g); g.toParam(param) }
    private fun grit() = Shaper { x -> (tanh(2.6 * x) / tanh(2.6)).toFloat() }

    private fun sprinkle(v: V, rate: () -> Double, one: (Double) -> Unit) {
        var t = WA.time + 0.05
        fun fill() { val now = WA.time; if (t < now) t = now; while (t < now + 2) { one(t); t += -ln(1 - Math.random()) / rate() } }
        fill(); WA.every(v, 0.4) { fill() }
    }

    /** a recording played forever: starts at a random place and every pass blends into the next */
    private fun loopBuf(v: V, buf: WA.Buf, rate: Double, xf0: Double, gain: Double, dest: Node?) {
        val xf = min(xf0, buf.dur / rate * 0.3); val out = gn(gain)
        out.connect(dest ?: v.out)
        var nextT = WA.time + 0.05; var first = true
        fun seg() {
            val off = if (first) Math.random() * max(0.0, buf.dur - 2.2 * xf * rate) else 0.0
            val len = (buf.dur - off) / rate
            val s = Src(buf); s.rate = rate; s.offset = off; s.startT = nextT; s.stopT = nextT + len + 0.1
            val g = gn(0.0); s.connect(g); g.connect(out)
            if (first) g.gain.setValueAtTime(1.0, nextT) else g.gain.setValueCurveAtTime(CURVE_IN, nextT, xf)
            g.gain.setValueCurveAtTime(CURVE_OUT, nextT + len - xf, xf)
            s.onEnded = { g.disconnect(out) }
            nextT += len - xf; first = false
        }
        fun fill() { val until = WA.time + 45; var guard = 0; while (nextT < until && guard++ < 12) seg() }
        fill(); WA.every(v, 5.0) { fill() }
    }
    private fun play(v: V, key: String, xf: Double = 3.0, gain: Double = 1.0, rate: Double = 1.0, dest: Node? = null) { WA.withBuf(v, key) { b -> loopBuf(v, b, rate, xf, gain, dest) } }

    // ---- thunder
    private class Th(val gap: DoubleArray, val near: DoubleArray, val hard: Boolean = false, val thunderGain: Double = 0.0)
    private fun strike(v: V, buf: WA.Buf, near: Double, dest: Node, hard: Boolean, gainX: Double) {
        val n = clamp(near, 0.0, 1.0); val pick = STRIKES[(Math.random() * STRIKES.size).toInt()]; val len = pick.second - pick.first
        val rate = if (hard) rand(0.78, 0.98) else rand(0.82, 1.04); val t0 = WA.time + 0.05; val dur = len / rate
        val pk = (0.12 + 0.88 * n.pow(1.1)) * (if (gainX > 0) gainX else 1.0); val lp = 380 + 14000 * n.pow(1.6)
        val s = Src(buf); val f = bq("lowpass", lp, 0.5); val sh = bq("lowshelf", 140.0); val g = gn(0.0)
        sh.gainDb = 6.0; s.rate = rate
        val pn = pan(rand(-0.6, 0.6))
        if (hard) chain(s, f, sh, g, grit(), pn, dest) else chain(s, f, sh, g, pn, dest)
        g.gain.setValueAtTime(0.0, t0)
        g.gain.linearRampToValueAtTime(pk, t0 + (if (n > 0.5) 0.012 else 0.06))
        g.gain.setValueAtTime(pk, t0 + dur - 2.4)
        g.gain.linearRampToValueAtTime(0.0, t0 + dur)
        s.offset = pick.first; s.bufDur = len; s.startT = t0; s.stopT = t0 + dur + 0.3
        s.onEnded = { pn.disconnect(dest) }
        // the same strike an octave lower, kept to the lowest notes
        val s2 = Src(buf); val f2 = bq("lowpass", 95.0, 0.7); val g2 = gn(0.0); val dur2 = dur * 2
        s2.rate = rate * 0.5
        chain(s2, f2, g2, dest)
        if (hard) {
            val tr = osc("sine", rand(7.5, 10.5)); val td = gn(0.0)
            td.gain.setValueAtTime(pk * 0.7, t0); td.gain.linearRampToValueAtTime(0.0, t0 + 6)
            tr.connect(td); td.toParam(g2.gain); tr.stopT = t0 + 6.5
        }
        g2.gain.setValueAtTime(0.0, t0)
        g2.gain.linearRampToValueAtTime(pk * 2.4, t0 + 0.08)
        g2.gain.setValueAtTime(pk * 2.4, t0 + dur2 - 3)
        g2.gain.linearRampToValueAtTime(0.0, t0 + dur2)
        s2.offset = pick.first; s2.bufDur = len; s2.startT = t0; s2.stopT = t0 + dur2 + 0.3
        s2.onEnded = { g2.disconnect(dest) }
        if (n > 0.45) {
            val th = osc("sine", 62.0); val tg = gn(0.0)
            th.freq.setValueAtTime(62.0, t0); th.freq.exponentialRampToValueAtTime(30.0, t0 + 0.9)
            tg.gain.setValueAtTime(0.0, t0); tg.gain.linearRampToValueAtTime(pk * 0.55, t0 + 0.03); tg.gain.setTargetAtTime(0.0, t0 + 0.05, 0.28)
            chain(th, tg, dest); th.stopT = t0 + 2.5
            WA.after(t0 - WA.time + 4.0) { tg.disconnect(dest) }
        }
    }
    private fun thunderLoop(v: V, o: Th, dest: Node, inten: () -> Double) {
        WA.withBuf(v, "thunder") { tb ->
            var first = true
            fun next() {
                val I = inten()
                val wait = if (first) rand(3.0, 7.0) else rand(0.7, 1.4) * (o.gap[0] - (o.gap[0] - o.gap[1]) * I)
                WA.later(v, wait) {
                    val near = if (first) rand(0.4, 0.7) * o.near[3] else clamp(o.near[0] + I * o.near[1] + rand(-0.2, 0.3), o.near[2], o.near[3])
                    first = false
                    strike(v, tb, near, dest, o.hard, o.thunderGain)
                    if (Math.random() < (if (o.hard) 0.35 else 0.1 + 0.12 * I)) WA.later(v, rand(1.5, 5.0)) { strike(v, tb, if (o.hard) rand(0.5, 1.0) else rand(0.05, 0.9) * o.near[3], dest, o.hard, o.thunderGain) }
                    next()
                }
            }
            next()
        }
    }
    private fun stormInten(fixed: Double?): () -> Double {
        val cycle = 900.0; val born = WA.time - rand(0.1, 0.55) * cycle
        return { fixed ?: (0.2 + 0.8 * sin(PI * (((WA.time - born) / cycle) % 1.0)).pow(2)) }
    }
    private class Rain(val key: String, val rate: Double, val gain: Double, val xf: Double = 3.0)
    private fun storm(v: V, rain: List<Rain>, lvl: DoubleArray, th: Th, fixed: Double? = null) {
        val inten = stormInten(fixed); val l = gn(lvl[0] + (lvl[1] - lvl[0]) * inten())
        l.connect(v.out)
        rain.forEach { r -> play(v, r.key, r.xf, r.gain, r.rate, l) }
        WA.every(v, 6.0) { l.gain.setTargetAtTime(lvl[0] + (lvl[1] - lvl[0]) * inten() * rand(0.9, 1.1), WA.time, 4.0) }
        thunderLoop(v, th, v.out, inten)
    }

    // ---- fire, drops
    private fun fire(v: V) {
        chain(src(v, "brown"), bq("lowpass", 600.0), gn(0.45), v.out)
        val flick = gn(0.06)
        chain(src(v, "pink"), bq("bandpass", 900.0, 0.8), flick, v.out)
        lfo(0.4, 0.03, flick.gain)
        sprinkle(v, { if (Math.random() < 0.12) 25.0 else 4.0 }) { t ->
            val s = Src(WA.burstOf("p", 12, 0.2)); s.rate = rand(0.5, 2.0); s.startT = t
            val pn = pan(rand(-0.8, 0.8))
            chain(s, bq("highpass", rand(1200.0, 3500.0)), gn(Math.random().pow(3) * 0.8 + 0.05), pn, v.out)
            s.onEnded = { pn.disconnect(v.out) }
        }
    }
    private fun glassDrops(v: V, rate: Double, lo: Double, hi: Double) {
        sprinkle(v, { rate }) { t ->
            val a = rand(lo, hi)
            val s = Src(WA.burstOf("g", 35, 0.22)); s.rate = rand(0.5, 1.4); s.startT = t
            val pn = pan(rand(-0.8, 0.8))
            chain(s, bq("bandpass", rand(1400.0, 3200.0), 2.5), gn(a), pn, v.out)
            s.onEnded = { pn.disconnect(v.out) }
            val o = Osc("sine", 0.0); val k = gn(0.0)
            o.freq.setValueAtTime(rand(170.0, 260.0), t); o.freq.exponentialRampToValueAtTime(90.0, t + 0.06)
            k.gain.setValueAtTime(0.0, t); k.gain.linearRampToValueAtTime(a * 0.45, t + 0.004); k.gain.exponentialRampToValueAtTime(0.0001, t + 0.09)
            chain(o, k, v.out); o.startT = t; o.stopT = t + 0.12
            WA.after(t - WA.time + 0.3) { k.disconnect(v.out) }
        }
    }
    private fun cabin(v: V): Node {
        val cab = bq("lowpass", 6000.0); val boom = bq("peaking", 130.0, 1.0)
        boom.gainDb = 5.0
        chain(cab, boom, v.out)
        return cab
    }
    private fun warm(v: V, cut: Double, cutDb: Double): Node {
        val a = bq("lowpass", cut, 0.5); val b = bq("highshelf", 2200.0); val c = bq("lowshelf", 220.0)
        b.gainDb = cutDb; c.gainDb = 3.0
        chain(a, b, c, v.out)
        return a
    }
    private fun flat(v: V, kind: String, cut: Double) { chain(src(v, kind), bq("lowpass", cut), v.out) }
    private fun pad(v: V, hz: Double, carrier: Double, notes: List<Double>) {
        val bus = gn(1.0); val dry = gn(0.8); val wet = gn(0.5)
        val (irL, irR) = WA.verbOf()
        val conv = WA.Conv(irL, irR)
        chain(bus, dry, v.out); chain(bus, conv, wet, v.out)
        notes.forEachIndexed { i, f ->
            for (d in listOf(-1, 1)) {
                val oc = osc(if (i % 2 == 1) "sine" else "triangle", f * (1 + d * 0.0016)); val lp = bq("lowpass", 900.0 + i * 150); val g = gn(0.05)
                chain(oc, lp, g, bus)
                lfo(0.017 + 0.011 * i + (if (d > 0) 0.004 else 0.0), 0.035, g.gain)
                lfo(0.02 + 0.007 * i, 250.0, lp.freq)
            }
        }
        for ((p, f) in listOf(-1.0 to carrier, 1.0 to carrier + hz)) chain(osc("sine", f), gn(0.2), pan(p), v.out)
        chain(src(v, "pink"), bq("bandpass", 1800.0, 0.5), gn(0.04), v.out)
        chain(src(v, "brown"), bq("lowpass", 200.0), gn(0.12), v.out)
    }

    fun build(id: String, v: V) {
        when (id) {
            "storm" -> storm(v, listOf(Rain("rain-heavy", 1.0, 0.9), Rain("rain-heavy", 0.93, 0.7), Rain("rain-light", 1.0, 0.5)), doubleArrayOf(0.7, 1.1), Th(doubleArrayOf(60.0, 12.0), doubleArrayOf(0.08, 0.6, 0.08, 1.0)))
            "storm-soft" -> storm(v, listOf(Rain("rain-light", 1.0, 1.0), Rain("rain-light", 0.92, 0.7), Rain("rain-heavy", 1.0, 0.15)), doubleArrayOf(0.7, 0.95), Th(doubleArrayOf(90.0, 35.0), doubleArrayOf(0.02, 0.2, 0.03, 0.4)))
            "storm-strong" -> storm(v, listOf(Rain("rain-heavy", 1.0, 0.9), Rain("rain-heavy", 0.93, 0.7), Rain("rain-light", 1.0, 0.5)), doubleArrayOf(0.6, 0.79), Th(doubleArrayOf(22.0, 8.0), doubleArrayOf(0.6, 0.4, 0.6, 1.0), true, 2.3), 0.9)
            "rain-light" -> { val w = warm(v, 4800.0, -8.0); play(v, "rain-light", 4.0, 1.0, 0.92, w); play(v, "rain-light", 4.0, 0.6, 0.85, w) }
            "rain-heavy" -> { val w = warm(v, 6500.0, -4.0); play(v, "rain-heavy", 3.0, 1.0, 0.92, w); play(v, "rain-heavy", 3.0, 0.75, 0.85, w) }
            "rain-window" -> { play(v, "rain-window", 3.0, 1.0); play(v, "rain-window", 3.0, 0.6, 0.95) }
            "car" -> { val cab = cabin(v); play(v, "car-roof", 2.0, 0.9, 1.0, cab); play(v, "car-roof", 2.0, 0.7, 0.94, cab); play(v, "rain-window", 3.0, 0.2, 1.0, cab); glassDrops(v, 0.9, 0.08, 0.3) }
            "car-drops" -> { val cab = cabin(v); play(v, "rain-light", 4.0, 0.8, 1.0, cab); play(v, "rain-window", 3.0, 0.14, 1.0, cab); glassDrops(v, 1.7, 0.1, 0.4) }
            "car-storm" -> {
                val cab = cabin(v); val muffle = bq("lowpass", 900.0); val inten = stormInten(null); val l = gn(0.8)
                muffle.connect(v.out); l.connect(cab)
                play(v, "car-roof", 2.0, 0.9, 1.0, l); play(v, "car-roof", 2.0, 0.7, 0.94, l); play(v, "rain-window", 3.0, 0.2, 1.0, l)
                glassDrops(v, 1.1, 0.08, 0.3)
                WA.every(v, 6.0) { l.gain.setTargetAtTime(0.7 + 0.35 * inten(), WA.time, 4.0) }
                thunderLoop(v, Th(doubleArrayOf(70.0, 18.0), doubleArrayOf(0.05, 0.4, 0.05, 0.7)), muffle, inten)
            }
            "ocean" -> play(v, "waves", 4.0, 1.0)
            "ocean-deep" -> { val f = bq("lowpass", 1400.0); val sh = bq("lowshelf", 200.0); sh.gainDb = 5.0; chain(f, sh, v.out); play(v, "waves", 4.0, 1.0, 0.85, f) }
            "stream" -> play(v, "river", 4.0, 1.0)
            "wind" -> { val hp = bq("highpass", 45.0); hp.connect(v.out); play(v, "trees", 4.0, 1.0, 1.0, hp) }
            "fire" -> fire(v)
            "fire-rain" -> { fire(v); val rn = bq("lowpass", 7000.0); rn.connect(v.out); play(v, "rain-light", 4.0, 0.22, 1.0, rn) }
            "white-cabin" -> play(v, "cabin", 4.0, 1.0)
            "pink-soft" -> flat(v, "pink", 3000.0)
            "pink-deep" -> flat(v, "pink", 1200.0)
            "brown-soft" -> flat(v, "brown", 700.0)
            "brown-deep" -> flat(v, "brown", 160.0)
            "bin-40" -> pad(v, 40.0, 220.0, listOf(110.0, 164.81, 220.0, 277.18, 329.63, 440.0))
            "bin-14" -> pad(v, 14.0, 196.0, listOf(98.0, 146.83, 196.0, 246.94, 293.66))
            "bin-10" -> pad(v, 10.0, 174.61, listOf(87.31, 130.81, 174.61, 220.0, 261.63))
            "bin-6" -> pad(v, 6.0, 146.83, listOf(73.42, 110.0, 146.83, 174.61, 220.0))
            "hum" -> {
                val sum = gn(1.0)
                listOf(55.0 to 0.5, 82.5 to 0.3, 110.0 to 0.22, 165.0 to 0.1).forEachIndexed { i, e -> chain(osc("sine", e.first * (1 + (i - 1.5) * 0.0007)), gn(e.second), sum) }
                sum.connect(v.out)
                lfo(0.04, 0.15, sum.gain)
                chain(src(v, "brown"), bq("lowpass", 120.0), gn(0.3), v.out)
            }
            "drone" -> {
                val sum = gn(1.0); val root = 110.0
                listOf(1.0 to 0.4, 1.5 to 0.28, 2.0 to 0.2, 3.0 to 0.08).forEachIndexed { i, e ->
                    val o = osc("triangle", root * e.first * (1 + (if (i % 2 == 1) 0.002 else -0.002))); val lp = bq("lowpass", 900.0); val g = gn(e.second)
                    chain(o, lp, g, sum)
                    lfo(0.03 + i * 0.011, e.second * 0.4, g.gain)
                }
                sum.connect(v.out)
                chain(src(v, "brown"), bq("lowpass", 150.0), gn(0.2), v.out)
            }
        }
    }
}
