package app.seventeen

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/* ======== Voice editing: decode to mono 22.05 kHz, change it as plain numbers, encode back to M4A (same as the website's editor) ======== */

const val SRE = 22050

/** One step of undo history. */
class EdSnap(val d: FloatArray, val fl: List<Float>, val s0: Float, val s1: Float, val sy: List<DoubleArray> = emptyList(), val sp: List<Float> = emptyList())

/** The dividers (Split here) of a recording, in seconds: they cut it into parts that stay in the same recording. */
object SpL {
    fun cut(sp: List<Float>, x: Float, y: Float) = sp.filter { it < x || it >= y }.map { if (it >= y) it - (y - x) else it }
    fun keep(sp: List<Float>, x: Float, y: Float) = sp.filter { it > x && it < y }.map { it - x }
    fun ins(sp: List<Float>, x: Float, d: Float) = sp.map { if (it >= x) it + d else it }
    fun add(sp: List<Float>, ts: List<Float>, dd: Float): List<Float> { val o = ArrayList(sp); for (t in ts) if (t > .05f && t < dd - .05f && o.none { Math.abs(it - t) < .05f }) o.add(t); return o.sorted() }
}

/** The recording being edited. Everything the screen shows is read from these state fields. */
class EdState(val id: String, val name: String) {
    var d by mutableStateOf(FloatArray(0))
    var fl by mutableStateOf<List<Float>>(emptyList())
    var sy by mutableStateOf<List<DoubleArray>>(emptyList())
    var sp by mutableStateOf<List<Float>>(emptyList())
    var s0 by mutableStateOf(-1f)
    var s1 by mutableStateOf(-1f)
    var dirty by mutableStateOf(false)
    var hv by mutableStateOf(0)
    val hist = ArrayList<EdSnap>()
    val redo = ArrayList<EdSnap>()
    val has get() = s0 >= 0f && s1 > s0
    val dur get() = d.size.toFloat() / SRE
    fun snap() = EdSnap(d, fl, s0, s1, sy, sp)
}

object AudioEd {
    /** Decode any audio file to mono floats at 22.05 kHz without ever holding the full-rate audio. */
    fun decode(f: File): FloatArray? {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(f.absolutePath)
            var ti = -1; var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) { val tf = ex.getTrackFormat(i); if ((tf.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { ti = i; fmt = tf; break } }
            if (ti < 0 || fmt == null) return null
            ex.selectTrack(ti)
            val dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME) ?: return null)
            dec.configure(fmt, null, null, 0); dec.start()
            var sr = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            var ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
            val info = MediaCodec.BufferInfo(); var inDone = false; var outDone = false
            var out = FloatArray(SRE * 10); var n = 0
            var p = 0.0; var prev = 0f; var k = 0L
            val t0 = System.currentTimeMillis()
            while (!outDone) {
                if (System.currentTimeMillis() - t0 > 600000) break
                if (!inDone) {
                    val ii = dec.dequeueInputBuffer(5000)
                    if (ii >= 0) {
                        val ib = dec.getInputBuffer(ii)!!; val sz = ex.readSampleData(ib, 0)
                        if (sz < 0) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { dec.queueInputBuffer(ii, 0, sz, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val oi = dec.dequeueOutputBuffer(info, 5000)
                if (oi >= 0) {
                    val ob = dec.getOutputBuffer(oi)
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset); ob.limit(info.offset + info.size)
                        val sb = ob.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer(); val tot = sb.remaining(); var i = 0
                        val ratio = sr.toDouble() / SRE
                        while (i + ch <= tot) {
                            var v = 0; for (c in 0 until ch) v += sb.get(i + c).toInt()
                            val x = v / ch / 32768f
                            while (p <= k) {
                                val fr = (p - (k - 1)).toFloat()
                                val y = if (k == 0L) x else prev + (x - prev) * fr
                                if (n == out.size) out = out.copyOf(n * 2)
                                out[n++] = y; p += ratio
                            }
                            prev = x; k++; i += ch
                        }
                    }
                    dec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = dec.outputFormat
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
            try { dec.stop() } catch (e: Exception) { }; try { dec.release() } catch (e: Exception) { }
            return if (n > 0) out.copyOf(n) else null
        } catch (e: Exception) { return null } finally { try { ex.release() } catch (e: Exception) { } }
    }

    /** The loudest point in every 10 ms, for drawing. */
    fun peaks(d: FloatArray): StPeaks {
        val n = Math.ceil(d.size.toDouble() / SRE * 100).toInt(); val p = FloatArray(n)
        for (i in 0 until n) {
            val a = (i.toLong() * SRE / 100).toInt(); val b = minOf(d.size, ((i + 1).toLong() * SRE / 100).toInt())
            var m = 0f; var k = a
            while (k < b) { val v = Math.abs(d[k]); if (v > m) m = v; k += 2 }
            p[i] = m
        }
        return StPeaks(p, d.size.toFloat() / SRE)
    }

    /** A playable copy of the edited audio (for the preview player). */
    fun writeWav(ctx: Context, d: FloatArray): File {
        val dir = File(ctx.cacheDir, "ink"); dir.mkdirs()
        val f = File(dir, "edit.wav")
        val n = d.size; val bytes = n * 2
        java.io.RandomAccessFile(f, "rw").use { r ->
            r.setLength(0)
            val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()); h.putInt(36 + bytes); h.put("WAVEfmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(1); h.putInt(SRE); h.putInt(SRE * 2); h.putShort(2); h.putShort(16)
            h.put("data".toByteArray()); h.putInt(bytes)
            r.write(h.array())
            val chunk = 1 shl 16; val bb = java.nio.ByteBuffer.allocate(chunk * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            var i = 0
            while (i < n) {
                bb.clear(); val e = minOf(n, i + chunk)
                for (k in i until e) { val v = d[k].coerceIn(-1f, 1f); bb.putShort((if (v < 0) v * 32768f else v * 32767f).toInt().toShort()) }
                r.write(bb.array(), 0, (e - i) * 2); i = e
            }
        }
        return f
    }

    // ---- the edits: each returns a new array, so undo is exact ----
    fun fade(d: FloatArray, i0: Int, i1: Int, up: Boolean): FloatArray {
        val o = d.copyOf(); val n = maxOf(1, i1 - i0)
        for (i in i0 until i1) { val w = (i - i0).toFloat() / n; o[i] *= if (up) w else 1f - w }
        return o
    }

    fun cut(d: FloatArray, a: Int, b: Int): FloatArray {
        val n = FloatArray(d.size - (b - a))
        System.arraycopy(d, 0, n, 0, a); System.arraycopy(d, b, n, a, d.size - b)
        val F = minOf(220, a, n.size - a)
        for (k in 0 until F) { val g = k.toFloat() / F; n[a - 1 - k] *= g; n[a + k] *= g }
        return n
    }

    fun trim(d: FloatArray, a: Int, b: Int): FloatArray {
        val n = d.copyOfRange(a, b); val F = minOf(110, n.size shr 1)
        for (k in 0 until F) { val g = k.toFloat() / F; n[k] *= g; n[n.size - 1 - k] *= g }
        return n
    }

    fun silence(d: FloatArray, a: Int, b: Int): FloatArray {
        val n = d.copyOf(); val F = maxOf(1, minOf(220, (b - a) shr 1))
        for (i in a until b) { val e = minOf(1f, minOf((i - a).toFloat() / F, (b - 1 - i).toFloat() / F)); n[i] *= 1f - maxOf(0f, e) }
        return n
    }

    /** Play other audio on top of this one from a position (the two are mixed, loud peaks are rounded off so nothing clips). */
    fun mix(d: FloatArray, y0: FloatArray, at: Int): FloatArray {
        val y = y0.copyOf(); val F = minOf(220, y.size shr 1)
        for (k in 0 until F) { val g = k.toFloat() / F; y[k] *= g; y[y.size - 1 - k] *= g }
        val n = FloatArray(maxOf(d.size, at + y.size)); System.arraycopy(d, 0, n, 0, d.size)
        for (k in y.indices) { val v = n[at + k] + y[k] * .85f; val m = Math.abs(v); n[at + k] = if (m > .9f) (if (v < 0) -1f else 1f) * (.9f + .1f * Math.tanh(((m - .9f) / .1).toDouble()).toFloat()) else v }
        return n
    }

    /** Insert other audio at a position, with short fades so there is no click. */
    fun insert(d: FloatArray, y0: FloatArray, at: Int): FloatArray {
        val y = y0.copyOf(); val F = minOf(220, y.size shr 1)
        for (k in 0 until F) { val g = k.toFloat() / F; y[k] *= g; y[y.size - 1 - k] *= g }
        val n = FloatArray(d.size + y.size)
        System.arraycopy(d, 0, n, 0, at); System.arraycopy(y, 0, n, at, y.size); System.arraycopy(d, at, n, at + y.size, d.size - at)
        return n
    }

    /** Cleans up a voice: removes low rumble, turns the quiet gaps down, brings the voice to a clear level without clipping. */
    fun enhance(src: FloatArray, a: Int, b: Int): FloatArray {
        val o = src.copyOf(); val n = b - a; if (n < SRE / 5) return o
        run { val w = 2.0 * Math.PI * 80.0 / SRE; val al = (w / (w + 1.0)).toFloat(); var lp = 0f; for (i in a until b) { lp += al * (o[i] - lp); o[i] -= lp } }
        val fw = maxOf(1, Math.round(SRE * .02f)); val nf = Math.ceil(n.toDouble() / fw).toInt()
        val r = FloatArray(nf)
        for (f in 0 until nf) { var q = 0.0; var c = 0; val e = minOf(b, a + (f + 1) * fw); for (i in a + f * fw until e) { q += (o[i] * o[i]).toDouble(); c++ }; r[f] = if (c > 0) Math.sqrt(q / c).toFloat() else 0f }
        val srt = r.sortedArray(); val floor = maxOf(.0012f, srt[(nf * .1f).toInt()]); val thr = floor * 2.6f
        val g = FloatArray(nf); var cur = 1f
        for (f in 0 until nf) { val t = if (r[f] > thr) 1f else maxOf(.12f, Math.pow((r[f] / thr).toDouble(), 1.6).toFloat()); cur += (t - cur) * (if (t > cur) .6f else .1f); g[f] = cur }
        var sum = 0.0; var cnt = 0
        for (f in 0 until nf) if (r[f] > thr) { sum += (r[f] * r[f] * g[f] * g[f]).toDouble(); cnt++ }
        val rms = if (cnt > 0) Math.sqrt(sum / cnt).toFloat() else .05f
        val gain = maxOf(.6f, minOf(10f, .13f / maxOf(rms, .003f)))
        for (f in 0 until nf) {
            val e = minOf(b, a + (f + 1) * fw); val g0 = g[f] * gain; val g1 = g[minOf(nf - 1, f + 1)] * gain
            for (i in a + f * fw until e) {
                val t = (i - a - f * fw).toFloat() / fw; val v = o[i] * (g0 + (g1 - g0) * t); val m = Math.abs(v)
                o[i] = if (m > .85f) (if (v < 0) -1f else 1f) * (.85f + .14f * Math.tanh(((m - .85f) / .14f).toDouble()).toFloat()) else v
            }
        }
        return o
    }

    /** Record over part of a recording from a position: the new take is cross-faded in and out over about 12 ms. */
    fun overwrite(d: FloatArray, y: FloatArray, at: Int): FloatArray {
        val F = maxOf(1, minOf(Math.round(SRE * .012f), y.size shr 1))
        val n = FloatArray(maxOf(d.size, at + y.size)); System.arraycopy(d, 0, n, 0, d.size)
        for (k in y.indices) { val idx = at + k; val old = if (idx < d.size) d[idx] else 0f; val w = maxOf(0f, minOf(1f, k.toFloat() / F, (y.size - 1 - k).toFloat() / F)); n[idx] = old * (1f - w) + y[k] * w }
        return n
    }

    /** Copies the AAC audio of a streaming file into an .m4a container, sample for sample (no quality loss). */
    fun remux(src: File, dst: File): Boolean {
        val ex = MediaExtractor(); var mux: MediaMuxer? = null; var started = false
        try {
            ex.setDataSource(src.absolutePath)
            var ti = -1
            for (i in 0 until ex.trackCount) if ((ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { ti = i; break }
            if (ti < 0) return false
            ex.selectTrack(ti)
            mux = MediaMuxer(dst.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val tr = mux.addTrack(ex.getTrackFormat(ti)); mux.start(); started = true
            val buf = java.nio.ByteBuffer.allocate(1 shl 16); val info = MediaCodec.BufferInfo(); var n = 0
            while (true) {
                buf.clear(); val sz = ex.readSampleData(buf, 0); if (sz < 0) break
                info.set(0, sz, ex.sampleTime, ex.sampleFlags); mux.writeSampleData(tr, buf, info); n++; ex.advance()
            }
            mux.stop(); started = false
            return n > 0 && dst.length() > 0
        } catch (e: Exception) { return false } finally {
            try { if (started) mux?.stop() } catch (e: Exception) { }
            try { mux?.release() } catch (e: Exception) { }
            try { ex.release() } catch (e: Exception) { }
        }
    }

    /** Encode to an .m4a (AAC) file. Returns the length in seconds. */
    fun encode(d: FloatArray, out: File, bitrate: Int = 64000): Int? {
        val total = d.size; if (total <= 0) return null
        val mf = MediaFormat.createAudioFormat("audio/mp4a-latm", SRE, 1)
        mf.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        mf.setInteger(MediaFormat.KEY_BIT_RATE, bitrate); mf.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        val enc = MediaCodec.createEncoderByType("audio/mp4a-latm")
        enc.configure(mf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); enc.start()
        val mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1; var started = false; var pos = 0; var inDone = false; val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                if (!inDone) {
                    val ii = enc.dequeueInputBuffer(10000)
                    if (ii >= 0) {
                        val ib = enc.getInputBuffer(ii)!!; ib.clear()
                        val k = minOf(ib.capacity() / 2, total - pos)
                        val pts = pos.toLong() * 1_000_000L / SRE
                        if (k <= 0) { enc.queueInputBuffer(ii, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else {
                            val sb = ib.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                            for (j in 0 until k) { val v = d[pos + j].coerceIn(-1f, 1f); sb.put((if (v < 0) v * 32768f else v * 32767f).toInt().toShort()) }
                            enc.queueInputBuffer(ii, 0, k * 2, pts, 0); pos += k
                        }
                    }
                }
                val oi = enc.dequeueOutputBuffer(info, 10000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = mux.addTrack(enc.outputFormat); mux.start(); started = true }
                else if (oi >= 0) {
                    val ob = enc.getOutputBuffer(oi)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (ob != null && info.size > 0 && started) { ob.position(info.offset); ob.limit(info.offset + info.size); mux.writeSampleData(track, ob, info) }
                    enc.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            try { enc.stop() } catch (e: Exception) { }; try { enc.release() } catch (e: Exception) { }
            try { if (started) mux.stop() } catch (e: Exception) { }; try { mux.release() } catch (e: Exception) { }
        }
        return if (out.exists() && out.length() > 0) maxOf(1, Math.round(total.toFloat() / SRE)) else null
    }

    /** Save edited audio as a brand-new clip. Returns its id. */
    fun saveClip(ctx: Context, d: FloatArray, name: String, noteId: String, fl: List<Float>, sy: List<DoubleArray> = emptyList()): String? {
        val id = InkRepo.newId() + InkRepo.newId().take(4)
        val dest = AudioStore.file(ctx, id)
        val dur = try { encode(d, dest) } catch (e: Exception) { null }
        if (dur == null) { dest.delete(); return null }
        val m = JSONObject().put("mime", "audio/mp4").put("dur", dur).put("ts", System.currentTimeMillis()).put("k", "a").put("note", noteId).put("size", dest.length()).put("name", name.take(60).ifEmpty { "Voice" })
        if (fl.isNotEmpty()) m.put("flags", JSONArray(fl.map { Math.round(it * 10f) / 10.0 }))
        if (sy.isNotEmpty()) m.put("sy", Sy.json(sy))
        AudioStore.saveMeta(ctx, id, m)
        return id
    }
}
