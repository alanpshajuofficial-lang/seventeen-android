package app.seventeen

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Process
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.*

/**
 * A small sound engine that works like the Web Audio of the browser, so the focus sounds are made by the very same recipe as on the website:
 * sources, gains with scheduled changes, filters, panners, a reverb, all mixed block by block on one audio thread.
 */
object WA {
    const val SR = 44100
    const val B = 512
    var frame = 0L
    var block = 0L
    /** time (seconds) at the start of the block being made */
    val time: Double get() = frame.toDouble() / SR

    // ---------------------------------------------------------------- automation of one value
    class Param(var v0: Double) {
        private class Ev(val type: Int, val t: Double, val v: Double, val tc: Double = 0.0, val dur: Double = 0.0, val curve: FloatArray? = null) { var fromT = 0.0; var fromV = 0.0; var startV = 0.0 }
        private val ev = ArrayList<Ev>()
        val mods = ArrayList<Node>()
        var value: Double
            get() = valueAt(time)
            set(x) { v0 = x; ev.clear() }

        private fun endT(e: Ev) = if (e.type == 4) e.t + e.dur else e.t
        private fun endV(e: Ev) = if (e.type == 3) valueAt(e.t) else if (e.type == 4) (e.curve!!.last().toDouble()) else e.v
        private fun add(e: Ev) {
            var li = -1
            for (j in ev.indices) if (ev[j].t <= e.t) li = j else break
            if (e.type == 1 || e.type == 2) {
                if (li >= 0) { e.fromT = endT(ev[li]); e.fromV = endV(ev[li]) } else { e.fromT = time; e.fromV = valueAt(time) }
            }
            if (e.type == 3) e.startV = valueAt(e.t)
            ev.add(li + 1, e)
            if (ev.size > 10) {
                val now = time; var k = -1
                for (i in ev.indices) if (ev[i].t + ev[i].dur < now - 1) k = i else break
                if (k > 0) for (i in 0 until k) ev.removeAt(0)
            }
        }
        fun setValueAtTime(v: Double, t: Double) = add(Ev(0, t, v))
        fun linearRampToValueAtTime(v: Double, t: Double) = add(Ev(1, t, v))
        fun exponentialRampToValueAtTime(v: Double, t: Double) = add(Ev(2, t, v))
        fun setTargetAtTime(v: Double, t: Double, tc: Double) = add(Ev(3, t, v, tc))
        fun setValueCurveAtTime(c: FloatArray, t: Double, d: Double) = add(Ev(4, t, 0.0, 0.0, d, c))
        fun cancelScheduledValues(t: Double) { ev.removeAll { it.t >= t } }

        fun valueAt(t: Double): Double {
            if (ev.isEmpty()) return v0
            var i = -1
            for (j in ev.indices) if (ev[j].t <= t) i = j else break
            if (i + 1 < ev.size) {
                val n = ev[i + 1]
                if ((n.type == 1 || n.type == 2) && t >= n.fromT) {
                    val k = if (n.t > n.fromT) ((t - n.fromT) / (n.t - n.fromT)).coerceIn(0.0, 1.0) else 1.0
                    return if (n.type == 1) n.fromV + (n.v - n.fromV) * k
                    else if (n.fromV > 0 && n.v > 0) n.fromV * (n.v / n.fromV).pow(k) else n.fromV
                }
            }
            if (i < 0) return v0
            val e = ev[i]
            return when (e.type) {
                3 -> e.v + (e.startV - e.v) * exp(-(t - e.t) / max(1e-6, e.tc))
                4 -> { val c = e.curve!!; val k = ((t - e.t) / e.dur).coerceIn(0.0, 1.0) * (c.size - 1); val a = k.toInt().coerceAtMost(c.size - 2); c[a] + (c[a + 1] - c[a]) * (k - a) }
                else -> e.v
            }
        }
        fun isConst(t0: Double): Boolean {
            if (ev.isEmpty()) return true
            val l = ev.last()
            return endT(l) <= t0 && (l.type != 3 || t0 - l.t > 10 * l.tc)
        }
        /** fills `out` with the value for each frame of this block */
        fun fill(out: FloatArray, t0: Double) {
            if (isConst(t0)) { val c = valueAt(t0).toFloat(); java.util.Arrays.fill(out, c) }
            else for (i in 0 until B) out[i] = valueAt(t0 + i.toDouble() / SR).toFloat()
            for (m in mods) { m.pull(); val ml = m.l; for (i in 0 until B) out[i] += ml[i] }
        }
        val animated: Boolean get() = mods.isNotEmpty() || !isConst(time)
    }

    // ---------------------------------------------------------------- nodes
    abstract class Node {
        val ins = ArrayList<Node>()
        private var stamp = -1L
        val l = FloatArray(B); val r = FloatArray(B)
        var stereo = false
        protected val il by lazy { FloatArray(B) }
        protected val ir by lazy { FloatArray(B) }
        fun connect(to: Node): Node { to.ins.add(this); return to }
        fun disconnect(from: Node) { from.ins.remove(this) }
        fun toParam(p: Param) { p.mods.add(this) }
        fun pull() { if (stamp != block) { stamp = block; process() } }
        protected fun mix(): Boolean {
            java.util.Arrays.fill(il, 0f); java.util.Arrays.fill(ir, 0f)
            var st = false
            for (n in ins) { n.pull(); val a = n.l; val b = n.r; for (i in 0 until B) { il[i] += a[i]; ir[i] += b[i] }; if (n.stereo) st = true }
            stereo = st
            return ins.isNotEmpty()
        }
        abstract fun process()
    }

    class Gain(g: Double = 1.0) : Node() {
        val gain = Param(g)
        private val gv by lazy { FloatArray(B) }
        override fun process() {
            if (!mix()) { java.util.Arrays.fill(l, 0f); java.util.Arrays.fill(r, 0f); return }
            gain.fill(gv, time)
            for (i in 0 until B) { l[i] = il[i] * gv[i]; r[i] = ir[i] * gv[i] }
        }
    }

    class Biquad(val type: String, f: Double, q: Double? = null) : Node() {
        val freq = Param(f)
        var q = q ?: 1.0
        var gainDb = 0.0
        private var b0 = 0.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
        private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
        private var x1r = 0.0; private var x2r = 0.0; private var y1r = 0.0; private var y2r = 0.0
        private var coefFor = -1.0
        private val fv by lazy { FloatArray(B) }
        private fun coefs(f0: Double) {
            val f = f0.coerceIn(10.0, SR * 0.49)
            if (f == coefFor) return
            coefFor = f
            val w0 = 2 * PI * f / SR; val c = cos(w0); val s = sin(w0)
            var a0: Double
            when (type) {
                "lowpass" -> { val ql = 10.0.pow(q / 20); val al = s / (2 * ql); b0 = (1 - c) / 2; b1 = 1 - c; b2 = b0; a0 = 1 + al; a1 = -2 * c; a2 = 1 - al }
                "highpass" -> { val ql = 10.0.pow(q / 20); val al = s / (2 * ql); b0 = (1 + c) / 2; b1 = -(1 + c); b2 = b0; a0 = 1 + al; a1 = -2 * c; a2 = 1 - al }
                "bandpass" -> { val al = s / (2 * q); b0 = al; b1 = 0.0; b2 = -al; a0 = 1 + al; a1 = -2 * c; a2 = 1 - al }
                "peaking" -> { val A = 10.0.pow(gainDb / 40); val al = s / (2 * q); b0 = 1 + al * A; b1 = -2 * c; b2 = 1 - al * A; a0 = 1 + al / A; a1 = -2 * c; a2 = 1 - al / A }
                "lowshelf" -> { val A = 10.0.pow(gainDb / 40); val al = s / 2 * sqrt(2.0); val k = 2 * sqrt(A) * al
                    b0 = A * ((A + 1) - (A - 1) * c + k); b1 = 2 * A * ((A - 1) - (A + 1) * c); b2 = A * ((A + 1) - (A - 1) * c - k)
                    a0 = (A + 1) + (A - 1) * c + k; a1 = -2 * ((A - 1) + (A + 1) * c); a2 = (A + 1) + (A - 1) * c - k }
                else -> { val A = 10.0.pow(gainDb / 40); val al = s / 2 * sqrt(2.0); val k = 2 * sqrt(A) * al
                    b0 = A * ((A + 1) + (A - 1) * c + k); b1 = -2 * A * ((A - 1) + (A + 1) * c); b2 = A * ((A + 1) + (A - 1) * c - k)
                    a0 = (A + 1) - (A - 1) * c + k; a1 = 2 * ((A - 1) - (A + 1) * c); a2 = (A + 1) - (A - 1) * c - k }
            }
            b0 /= a0; b1 /= a0; b2 /= a0; a1 /= a0; a2 /= a0
        }
        override fun process() {
            if (!mix()) { java.util.Arrays.fill(l, 0f); java.util.Arrays.fill(r, 0f); return }
            val anim = freq.animated
            if (anim) freq.fill(fv, time) else coefs(freq.valueAt(time))
            for (i in 0 until B) {
                if (anim && (i and 63) == 0) coefs(fv[i].toDouble())
                val x = il[i].toDouble()
                val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
                x2 = x1; x1 = x; y2 = y1; y1 = y
                l[i] = y.toFloat()
                if (stereo) {
                    val xr = ir[i].toDouble()
                    val yr = b0 * xr + b1 * x1r + b2 * x2r - a1 * y1r - a2 * y2r
                    x2r = x1r; x1r = xr; y2r = y1r; y1r = yr
                    r[i] = yr.toFloat()
                } else r[i] = l[i]
            }
        }
    }

    class Pan(val p: Double) : Node() {
        override fun process() {
            if (!mix()) { java.util.Arrays.fill(l, 0f); java.util.Arrays.fill(r, 0f); return }
            if (!stereo) {
                val th = (p + 1) * PI / 4; val gl = cos(th).toFloat(); val gr = sin(th).toFloat()
                for (i in 0 until B) { l[i] = il[i] * gl; r[i] = il[i] * gr }
            } else if (p <= 0) {
                val th = (p + 1) * PI / 2; val c = cos(th).toFloat(); val s = sin(th).toFloat()
                for (i in 0 until B) { l[i] = il[i] + ir[i] * c; r[i] = ir[i] * s }
            } else {
                val th = p * PI / 2; val c = cos(th).toFloat(); val s = sin(th).toFloat()
                for (i in 0 until B) { l[i] = il[i] * c; r[i] = ir[i] + il[i] * s }
            }
            stereo = true
        }
    }

    class Shaper(val f: (Float) -> Float) : Node() {
        override fun process() {
            if (!mix()) { java.util.Arrays.fill(l, 0f); java.util.Arrays.fill(r, 0f); return }
            for (i in 0 until B) { l[i] = f(il[i]); r[i] = f(ir[i]) }
        }
    }

    class Osc(val type: String, f: Double) : Node() {
        val freq = Param(f)
        private var ph = 0.0
        var startT = 0.0; var stopT = Double.MAX_VALUE
        private val fv by lazy { FloatArray(B) }
        override fun process() {
            val t0 = time
            if (stopT <= t0 || startT >= t0 + B.toDouble() / SR) { java.util.Arrays.fill(l, 0f); java.util.Arrays.fill(r, 0f); return }
            freq.fill(fv, t0)
            val tri = type == "triangle"
            for (i in 0 until B) {
                val t = t0 + i.toDouble() / SR
                if (t < startT || t >= stopT) { l[i] = 0f; r[i] = 0f; continue }
                ph += fv[i] / SR; if (ph >= 1.0) ph -= floor(ph)
                val v = if (tri) (if (ph < .25) 4 * ph else if (ph < .75) 2 - 4 * ph else 4 * ph - 4) else sin(2 * PI * ph)
                l[i] = v.toFloat(); r[i] = l[i]
            }
        }
    }

    /** a recording or made-up noise: samples kept as 16 bit */
    class Buf(val ch: Array<ShortArray>) { val len get() = ch[0].size; val dur get() = len.toDouble() / SR }

    class Src(val buf: Buf) : Node() {
        var loop = false; var loopStart = 0.0; var loopEnd = 0.0; var scale = 1f
        var rate = 1.0
        var startT = 0.0; var offset = 0.0; var bufDur = Double.MAX_VALUE; var stopT = Double.MAX_VALUE
        var onEnded: (() -> Unit)? = null
        private var pos = 0.0; private var began = false; private var done = false
        init { stereo = buf.ch.size > 1 }
        override fun process() {
            if (done) { java.util.Arrays.fill(l, 0f); java.util.Arrays.fill(r, 0f); return }
            val t0 = time
            val st = buf.ch.size > 1
            val a = buf.ch[0]; val b = if (st) buf.ch[1] else a
            val n = a.size
            val endPos = if (loop) loopEnd * SR else min(n.toDouble() - 1, (offset + bufDur) * SR)
            val ls = loopStart * SR; val le = loopEnd * SR
            for (i in 0 until B) {
                val t = t0 + i.toDouble() / SR
                if (t < startT) { l[i] = 0f; r[i] = 0f; continue }
                if (!began) { began = true; pos = offset * SR }
                if (t >= stopT) { if (!done) { done = true; WA.ended.add(this) }; l[i] = 0f; r[i] = 0f; continue }
                if (loop) { while (pos >= le) pos -= (le - ls) } else if (pos >= endPos) { if (!done) { done = true; WA.ended.add(this) }; l[i] = 0f; r[i] = 0f; continue }
                val i0 = pos.toInt(); val fr = (pos - i0).toFloat(); val i1 = min(i0 + 1, n - 1)
                l[i] = (a[i0] + (a[i1] - a[i0]) * fr) / 32768f * scale
                r[i] = if (st) (b[i0] + (b[i1] - b[i0]) * fr) / 32768f * scale else l[i]
                pos += rate
            }
        }
    }

    /** a room: the sound goes through a long fading noise (fast block convolution) */
    class Conv(irL: FloatArray, irR: FloatArray) : Node() {
        private val N = 2 * B; private val P = (irL.size + B - 1) / B
        private val fft = FFT(N)
        private val hLre = Array(P) { FloatArray(N / 2 + 1) }; private val hLim = Array(P) { FloatArray(N / 2 + 1) }
        private val hRre = Array(P) { FloatArray(N / 2 + 1) }; private val hRim = Array(P) { FloatArray(N / 2 + 1) }
        private val xre = Array(P) { FloatArray(N / 2 + 1) }; private val xim = Array(P) { FloatArray(N / 2 + 1) }
        private val xreR = Array(P) { FloatArray(N / 2 + 1) }; private val ximR = Array(P) { FloatArray(N / 2 + 1) }
        private var head = 0
        private val prevL = FloatArray(B); private val prevR = FloatArray(B)
        private val re = FloatArray(N); private val im = FloatArray(N)
        private val ore = FloatArray(N / 2 + 1); private val oim = FloatArray(N / 2 + 1)
        init {
            var ss = 0.0
            for (v in irL) ss += v * v; for (v in irR) ss += v * v
            var power = sqrt(ss / (2.0 * irL.size)); if (power < 0.000125) power = 0.000125
            val scale = (1.0 / power * 0.00125).toFloat()
            fun load(ir: FloatArray, hre: Array<FloatArray>, him: Array<FloatArray>) {
                for (p in 0 until P) {
                    java.util.Arrays.fill(re, 0f); java.util.Arrays.fill(im, 0f)
                    for (i in 0 until B) { val k = p * B + i; if (k < ir.size) re[i] = ir[k] * scale }
                    fft.run(re, im, false)
                    for (k in 0..N / 2) { hre[p][k] = re[k]; him[p][k] = im[k] }
                }
            }
            load(irL, hLre, hLim); load(irR, hRre, hRim)
        }
        private fun spec(cur: FloatArray, prev: FloatArray, dre: Array<FloatArray>, dim: Array<FloatArray>) {
            for (i in 0 until B) { re[i] = prev[i]; re[B + i] = cur[i]; im[i] = 0f; im[B + i] = 0f }
            fft.run(re, im, false)
            for (k in 0..N / 2) { dre[head][k] = re[k]; dim[head][k] = im[k] }
        }
        private fun outFor(hre: Array<FloatArray>, him: Array<FloatArray>, dre: Array<FloatArray>, dim: Array<FloatArray>, out: FloatArray) {
            java.util.Arrays.fill(ore, 0f); java.util.Arrays.fill(oim, 0f)
            for (p in 0 until P) {
                val s = (head - p + P) % P
                val xr = dre[s]; val xi = dim[s]; val hr = hre[p]; val hi = him[p]
                for (k in 0..N / 2) { ore[k] += xr[k] * hr[k] - xi[k] * hi[k]; oim[k] += xr[k] * hi[k] + xi[k] * hr[k] }
            }
            for (k in 0..N / 2) { re[k] = ore[k]; im[k] = oim[k] }
            for (k in 1 until N / 2) { re[N - k] = ore[k]; im[N - k] = -oim[k] }
            fft.run(re, im, true)
            for (i in 0 until B) out[i] = re[B + i]
        }
        override fun process() {
            if (!mix()) { java.util.Arrays.fill(l, 0f); java.util.Arrays.fill(r, 0f); return }
            head = (head + 1) % P
            val st = stereo
            spec(il, prevL, xre, xim)
            if (st) spec(ir, prevR, xreR, ximR)
            outFor(hLre, hLim, xre, xim, l)
            if (st) outFor(hRre, hRim, xreR, ximR, r) else outFor(hRre, hRim, xre, xim, r)
            System.arraycopy(il, 0, prevL, 0, B); System.arraycopy(ir, 0, prevR, 0, B)
            stereo = true
        }
    }

    class FFT(val n: Int) {
        private val cosT = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
        private val sinT = FloatArray(n / 2) { sin(2 * PI * it / n).toFloat() }
        private val rev = IntArray(n).also { r -> val bits = Integer.numberOfTrailingZeros(n); for (i in 0 until n) r[i] = Integer.reverse(i) ushr (32 - bits) }
        fun run(re: FloatArray, im: FloatArray, inverse: Boolean) {
            for (i in 0 until n) { val j = rev[i]; if (j > i) { val a = re[i]; re[i] = re[j]; re[j] = a; val b = im[i]; im[i] = im[j]; im[j] = b } }
            var size = 2
            while (size <= n) {
                val half = size / 2; val step = n / size
                var i = 0
                while (i < n) {
                    var k = 0
                    for (j in i until i + half) {
                        val wr = cosT[k]; val wi = if (inverse) sinT[k] else -sinT[k]
                        val xr = re[j + half] * wr - im[j + half] * wi; val xi = re[j + half] * wi + im[j + half] * wr
                        re[j + half] = re[j] - xr; im[j + half] = im[j] - xi; re[j] += xr; im[j] += xi
                        k += step
                    }
                    i += size
                }
                size *= 2
            }
            if (inverse) { val s = 1f / n; for (i in 0 until n) { re[i] *= s; im[i] *= s } }
        }
    }

    // ---------------------------------------------------------------- the engine itself
    val ended = ArrayList<Src>()
    private class Sched(var t: Double, val every: Double, val v: V?, val fn: () -> Unit)
    private val sched = ArrayList<Sched>()
    private val cmds = ConcurrentLinkedQueue<() -> Unit>()
    private val lock = Object()
    @Volatile private var thread: Thread? = null
    private var appCtx: Context? = null
    val master = Gain(0.0)
    private val outNode: Node = Shaper { x ->
        val a = abs(x)
        if (a <= 0.7f) x else (if (x < 0) -1f else 1f) * (0.7f + 0.27f * tanh((a - 0.7f) / 0.27f))
    }.also { master.connect(it) }
    /** the website's out(): gain 0.9 into the browser's compressor, after the soft limiter */
    private val finalNode: Node = object : Node() {
        val comp = WebComp(SR)
        override fun process() {
            if (!mix()) { java.util.Arrays.fill(il, 0f); java.util.Arrays.fill(ir, 0f) }
            System.arraycopy(il, 0, l, 0, B); System.arraycopy(if (stereo) ir else il, 0, r, 0, B)
            comp.process(l, r, B)
            stereo = true
        }
    }.also { outNode.connect(it) }

    /** one playing sound: its fade bus, its own volume and everything it made */
    class V(val id: String) {
        val bus = Gain(0.0); val lvl = Gain(1.0); val out = Gain(1.0)
        var dead = false; var released = false
        var loading = 0
        val keys = ArrayList<String>()
        init { out.connect(bus); bus.connect(lvl) }
    }
    val voices = HashMap<String, V>()
    private var releasing = 0

    fun init(c: Context) { appCtx = c.applicationContext }
    fun post(f: () -> Unit) { cmds.add(f); ensureThread() }

    @Volatile var offline = false
    private fun ensureThread() {
        synchronized(lock) {
            if (offline || thread != null) return
            val t = Thread { loop() }; t.name = "SeventeenSound"; thread = t; t.start()
        }
    }

    fun every(v: V, sec: Double, fn: () -> Unit) { sched.add(Sched(time + sec, sec, v, fn)) }
    fun later(v: V, sec: Double, fn: () -> Unit) { sched.add(Sched(time + sec, 0.0, v, fn)) }
    fun after(sec: Double, fn: () -> Unit) { sched.add(Sched(time + sec, 0.0, null, fn)) }

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val minB = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val tr = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(max(minB, B * 4 * 8)).setTransferMode(AudioTrack.MODE_STREAM).build()
        tr.play()
        val pcm = ShortArray(B * 2)
        var idle = 0
        while (true) {
            if (offline) { synchronized(lock) { thread = null }; break }
            while (true) { val c = cmds.poll() ?: break; try { c() } catch (e: Exception) { } }
            val end = time + B.toDouble() / SR
            var i = 0
            while (i < sched.size) {
                val s = sched[i]
                if (s.v != null && s.v.dead) { sched.removeAt(i); continue }
                if (s.t <= end) { try { s.fn() } catch (e: Exception) { }; if (s.every > 0) { s.t += s.every; i++ } else sched.removeAt(i) } else i++
            }
            ended.clear()
            finalNode.pull()
            val ol = finalNode.l; val orr = finalNode.r
            for (k in 0 until B) {
                pcm[2 * k] = (ol[k].coerceIn(-1f, 1f) * 32767f).toInt().toShort(); pcm[2 * k + 1] = (orr[k].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }
            for (s in ended) s.onEnded?.invoke()
            frame += B; block++
            try { tr.write(pcm, 0, pcm.size) } catch (e: Exception) { break }
            if (voices.isEmpty() && releasing == 0 && cmds.isEmpty()) { idle++; if (idle > 40) { var quit = false; synchronized(lock) { if (cmds.isEmpty()) { thread = null; quit = true } }; if (quit) break } } else idle = 0
        }
        try { tr.stop(); tr.release() } catch (e: Exception) { }
    }

    // ---------------------------------------------------------------- the raw material
    private val noiseCache = HashMap<String, Pair<Buf, Double>>()
    private val burstCache = HashMap<String, Buf>()
    private var verb: Pair<FloatArray, FloatArray>? = null
    private val files = HashMap<String, Buf>()
    private val loadingFiles = HashSet<String>()

    fun noiseOf(kind: String): Pair<Buf, Double> = noiseCache.getOrPut(kind) {
        val len = SR * 24; val fade = (SR * 1.5).toInt()
        val chs = Array(2) { FloatArray(len) }
        for (c in 0 until 2) {
            val d = chs[c]
            var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0; var last = 0.0
            for (i in 0 until len) {
                val w = Math.random() * 2 - 1
                if (kind == "white") d[i] = w.toFloat()
                else if (kind == "pink") {
                    b0 = 0.99886 * b0 + w * 0.0555179; b1 = 0.99332 * b1 + w * 0.0750759; b2 = 0.969 * b2 + w * 0.153852
                    b3 = 0.8665 * b3 + w * 0.3104856; b4 = 0.55 * b4 + w * 0.5329522; b5 = -0.7616 * b5 - w * 0.016898
                    d[i] = ((b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362) * 0.11).toFloat(); b6 = w * 0.115926
                } else { last = (last + 0.02 * w) / 1.02; d[i] = (last * 3.5).toFloat() }
            }
            for (i in 0 until fade) { val t = i.toDouble() / fade * PI / 2; d[i] = (d[i] * sin(t) + d[len - fade + i] * cos(t)).toFloat() }
        }
        // noise is kept as floats scaled into 16 bit range: brown noise can exceed 1, so scale by 1/4 and the source gain makes it up
        Buf(Array(2) { c -> ShortArray(len) { i -> (chs[c][i] * 8192f).coerceIn(-32768f, 32767f).toInt().toShort() } }) to (len - fade).toDouble() / SR
    }
    const val NOISE_GAIN = 4f

    fun burstOf(kind: String, ms: Int, decay: Double): Buf = burstCache.getOrPut(kind + ms) {
        val n = (SR * ms / 1000.0).toInt()
        Buf(arrayOf(ShortArray(n) { i -> ((Math.random() * 2 - 1) * exp(-i / (n * decay)) * 32767).toInt().toShort() }))
    }

    fun verbOf(): Pair<FloatArray, FloatArray> = verb ?: run {
        val n = (SR * 3.4).toInt()
        val a = FloatArray(n) { i -> ((Math.random() * 2 - 1) * (1 - i.toDouble() / n).pow(3.2)).toFloat() }
        val b = FloatArray(n) { i -> ((Math.random() * 2 - 1) * (1 - i.toDouble() / n).pow(3.2)).toFloat() }
        (a to b).also { verb = it }
    }

    /** run `cb` on the audio thread once the recording is decoded */
    fun withBuf(v: V, key: String, cb: (Buf) -> Unit) {
        if (!v.keys.contains(key)) v.keys.add(key)
        val have = files[key]
        if (have != null) { cb(have); return }
        v.loading++
        val c = appCtx ?: return
        synchronized(loadingFiles) {
            if (loadingFiles.contains(key)) { after(0.2) { v.loading--; if (!v.dead) withBuf(v, key, cb) }; return }
            loadingFiles.add(key)
        }
        Thread {
            val b = try { decode(c, "sounds/$key.mp3") } catch (e: Throwable) { null }
            post { synchronized(loadingFiles) { loadingFiles.remove(key) }; v.loading--; if (b != null) { files[key] = b; if (!v.dead) cb(b) } }
        }.start()
    }

    fun purge() {
        val keep = HashSet<String>(); for (v in voices.values) keep.addAll(v.keys)
        files.keys.toList().forEach { if (it !in keep) files.remove(it) }
    }

    private fun decode(c: Context, path: String): Buf {
        val fd = c.assets.openFd(path)
        val ex = MediaExtractor(); ex.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close()
        ex.selectTrack(0)
        val fmt = ex.getTrackFormat(0)
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0); codec.start()
        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); var chn = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var pcm = ShortArray(rate * 2 * 60); var np = 0
        val info = MediaCodec.BufferInfo(); var inDone = false; var outDone = false
        while (!outDone) {
            if (!inDone) {
                val ii = codec.dequeueInputBuffer(5000)
                if (ii >= 0) {
                    val ib = codec.getInputBuffer(ii)!!; val sz = ex.readSampleData(ib, 0)
                    if (sz < 0) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                    else { codec.queueInputBuffer(ii, 0, sz, ex.sampleTime, 0); ex.advance() }
                }
            }
            val oi = codec.dequeueOutputBuffer(info, 5000)
            if (oi >= 0) {
                val ob = codec.getOutputBuffer(oi)!!; ob.position(info.offset); ob.limit(info.offset + info.size)
                val sb = ob.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer(); val cnt = sb.remaining()
                if (np + cnt > pcm.size) pcm = pcm.copyOf(max(pcm.size * 2, np + cnt))
                sb.get(pcm, np, cnt); np += cnt
                codec.releaseOutputBuffer(oi, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
            } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val f = codec.outputFormat; rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); chn = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            }
        }
        codec.stop(); codec.release(); ex.release()
        val frames = np / chn
        val outCh = min(chn, 2)
        if (rate == SR) return Buf(Array(outCh) { c2 -> ShortArray(frames) { i -> pcm[i * chn + c2] } })
        // a recording at another rate (the cabin noise is 24 kHz): band-limited (windowed sinc) resampling like the browser does,
        // instead of straight-line steps that add a hiss above the original top notes
        val outLen = (frames.toDouble() * SR / rate).toInt()
        val res = Array(outCh) { ShortArray(outLen) }
        val step = rate.toDouble() / SR; val fc = min(1.0, SR.toDouble() / rate)
        val HW = 16; val RES = 256
        val tab = FloatArray(HW * RES + 2) { j ->
            val x = j.toDouble() / RES
            val sinc = if (x == 0.0) 1.0 else sin(PI * x * fc) / (PI * x * fc)
            val w = if (x >= HW) 0.0 else 0.42 + 0.5 * cos(PI * x / HW) + 0.08 * cos(2 * PI * x / HW)
            (sinc * w * fc).toFloat()
        }
        for (c2 in 0 until outCh) for (i in 0 until outLen) {
            val p = i * step; val i0 = p.toInt(); val fr = p - i0
            var acc = 0.0
            for (t in -HW + 1..HW) {
                val idx = i0 + t; if (idx < 0 || idx >= frames) continue
                val dx = abs(t - fr) * RES; val j = dx.toInt(); if (j >= HW * RES) continue
                val kv = tab[j] + (tab[j + 1] - tab[j]) * (dx - j).toFloat()
                acc += pcm[idx * chn + c2] * kv
            }
            res[c2][i] = acc.coerceIn(-32768.0, 32767.0).toInt().toShort()
        }
        return Buf(res)
    }

    // ---------------------------------------------------------------- starting and stopping sounds
    fun masterLevel(x: Double) = post { master.gain.setTargetAtTime(x, time, 0.05) }

    fun start(id: String, trim: Double, item: Double, fade: Double, build: (V) -> Unit) = post { startNow(id, trim, item, fade, build) }
    private fun startNow(id: String, trim: Double, item: Double, fade: Double, build: (V) -> Unit): V? {
        if (voices.containsKey(id)) return null
        val v = V(id)
        v.out.gain.value = trim; v.lvl.gain.value = item
        v.lvl.connect(master)
        voices[id] = v
        try { build(v) } catch (e: Exception) { voices.remove(id); v.dead = true; v.lvl.disconnect(master); return null }
        val now = time
        v.bus.gain.setValueAtTime(0.0, now); v.bus.gain.linearRampToValueAtTime(1.0, now + fade)
        return v
    }

    /** test builds only: makes a sound without a speaker and writes it as a WAV file, so it can be measured */
    fun renderOffline(c: Context, id: String, seconds: Double, trim: Double, master: Double, file: java.io.File) {
        if (id.startsWith("dec:")) {   // test only: write the decoded recording itself
            val b = decode(c, "sounds/" + id.substring(4) + ".mp3"); val n = min(b.ch[0].size, SR * seconds.toInt())
            val bb = java.nio.ByteBuffer.allocate(n * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            for (k in 0 until n) { bb.putShort(b.ch[0][k]); bb.putShort(if (b.ch.size > 1) b.ch[1][k] else b.ch[0][k]) }
            file.outputStream().use { o ->
                val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                h.put("RIFF".toByteArray()); h.putInt(36 + n * 4); h.put("WAVEfmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(2); h.putInt(SR); h.putInt(SR * 4); h.putShort(4); h.putShort(16)
                h.put("data".toByteArray()); h.putInt(n * 4); o.write(h.array()); o.write(bb.array())
            }
            return
        }
        offline = true; init(c)
        val wallStart = System.nanoTime()
        run { val w0 = System.currentTimeMillis(); while (thread != null && System.currentTimeMillis() - w0 < 3000) Thread.sleep(10) }
        this.master.gain.value = master
        frame = 0; block = 0; sched.clear(); cmds.clear(); voices.clear(); this.master.ins.clear()
        val v = startNow(id, trim, 1.0, 0.01) { vv -> SoundGraphs.build(id, vv) } ?: return
        val blocks = (seconds * SR / B).toInt()
        val data = java.io.ByteArrayOutputStream()
        var b = 0
        while (b < blocks) {
            while (true) { val cm = cmds.poll() ?: break; try { cm() } catch (e: Exception) { } }
            if (v.loading > 0 || cmds.isNotEmpty()) { Thread.sleep(5); continue }
            val end = time + B.toDouble() / SR
            var i = 0
            while (i < sched.size) { val s = sched[i]; if (s.t <= end) { try { s.fn() } catch (e: Exception) { }; if (s.every > 0) { s.t += s.every; i++ } else sched.removeAt(i) } else i++ }
            ended.clear(); finalNode.pull()
            val bb = java.nio.ByteBuffer.allocate(B * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            for (k in 0 until B) { bb.putShort((finalNode.l[k].coerceIn(-1f, 1f) * 32767f).toInt().toShort()); bb.putShort((finalNode.r[k].coerceIn(-1f, 1f) * 32767f).toInt().toShort()) }
            data.write(bb.array())
            for (s in ended) s.onEnded?.invoke()
            frame += B; block++; b++
        }
        val pcm = data.toByteArray()
        file.outputStream().use { o ->
            val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()); h.putInt(36 + pcm.size); h.put("WAVEfmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(2); h.putInt(SR); h.putInt(SR * 4); h.putShort(4); h.putShort(16)
            h.put("data".toByteArray()); h.putInt(pcm.size)
            o.write(h.array()); o.write(pcm)
        }
        voices.clear(); offline = false
        android.util.Log.i("SNDPERF", "$id rendered ${seconds}s of sound in ${(System.nanoTime() - wallStart) / 1e9}s")
    }

    fun itemLevel(id: String, x: Double) = post { voices[id]?.lvl?.gain?.setTargetAtTime(x, time, 0.05) }

    fun stop(id: String, sec: Double) = post {
        val v = voices.remove(id) ?: return@post
        v.dead = true
        val now = time
        v.bus.gain.cancelScheduledValues(now); v.bus.gain.setValueAtTime(v.bus.gain.value, now); v.bus.gain.linearRampToValueAtTime(0.0, now + sec)
        releasing++
        after(sec + 0.15) { v.lvl.disconnect(master); releasing--; if (voices.isEmpty()) after(0.4) { purge() } }
    }
}
