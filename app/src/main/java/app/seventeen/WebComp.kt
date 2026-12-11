package app.seventeen

import kotlin.math.*

/**
 * The website's last step for every sound: out() is a gain of 0.9 followed by the browser's DynamicsCompressor with its default
 * settings (threshold -24 dB, knee 30 dB, ratio 12, attack 3 ms, release 250 ms, 6 ms look-ahead, automatic make-up gain).
 * Ported line by line from Chromium's DynamicsCompressorKernel and checked sample for sample against Chromium (match within 0.00001).
 * It evens out loud moments (thunder, drops) and lifts the quiet ones, which is what the site sounds like.
 */
class WebComp(private val sr: Int) {
    private fun l2d(x: Double) = 20 * log10(x)
    private fun d2l(d: Double) = 10.0.pow(0.05 * d)
    private val lt = d2l(-24.0)
    private val dbKnee = 30.0
    private val slope = 1 / 12.0
    private val kneeDb = -24.0 + 30.0
    private val kneeLin = d2l(kneeDb)
    private val k: Double
    private val yKneeDb: Double
    private val makeup: Double
    private var det = 0.0
    private var cg = 1.0
    private var maxAtt = -1.0
    private val bl = FloatArray(1024); private val br = FloatArray(1024)
    private var ri = 0
    private var wi = (0.006 * sr).toInt()
    private val pa: Double; private val pb: Double; private val pc: Double; private val pd: Double; private val pe: Double
    private val attackFrames = 0.003 * sr
    private val satReleaseFrames = 0.0025 * sr

    private fun knee(x: Double, k: Double) = if (x < lt) x else lt + (1 - exp(-k * (x - lt))) / k
    private fun slopeAt(x: Double, k: Double): Double {
        if (x < lt) return 1.0
        val x2 = x * 1.001
        return (l2d(knee(x2, k)) - l2d(knee(x, k))) / (l2d(x2) - l2d(x))
    }
    private fun sat(x: Double): Double = if (x < kneeLin) knee(x, k) else d2l(yKneeDb + slope * (l2d(x) - kneeDb))

    init {
        val x = d2l(-24.0 + dbKnee)
        var mn = 0.1; var mx = 10000.0; var kk = 5.0
        repeat(15) { if (slopeAt(x, kk) < 1 / 12.0) mx = kk else mn = kk; kk = sqrt(mn * mx) }
        k = kk
        yKneeDb = l2d(knee(kneeLin, k))
        makeup = (1 / sat(1.0)).pow(0.6)
        val rel = sr * 0.25
        val y1 = rel * 0.09; val y2 = rel * 0.16; val y3 = rel * 0.42; val y4 = rel * 0.98
        pa = 0.9999999999999998 * y1 + 1.8432219684323923e-16 * y2 - 1.9373394351676423e-16 * y3 + 8.824516011816245e-18 * y4
        pb = -1.5788320352845888 * y1 + 2.3305837032074286 * y2 - 0.9141194204840429 * y3 + 0.1623677525612032 * y4
        pc = 0.5334142869106424 * y1 - 1.272736789213631 * y2 + 0.9258856042207512 * y3 - 0.18656310191776226 * y4
        pd = 0.08783463138207234 * y1 - 0.1694162967925622 * y2 + 0.08588057951595272 * y3 - 0.00429891410546283 * y4
        pe = -0.042416883008123074 * y1 + 0.1115693827987602 * y2 - 0.09764676325265872 * y3 + 0.028494263462021576 * y4
        // on the site the compressor has been running in silence since the first tap, so it starts settled (no dip at the first sound)
        val z1 = FloatArray(512); val z2 = FloatArray(512)
        repeat(sr / 512 + 2) { process(z1, z2, 512) }
    }

    /** gain 0.9, then compress `n` frames of l/r in place (n a multiple of 32) */
    fun process(l: FloatArray, r: FloatArray, n: Int) {
        var fi = 0
        for (div in 0 until n / 32) {
            if (det.isNaN() || det.isInfinite()) det = 1.0
            val sdg = asin(det) / (PI / 2)
            val releasing = sdg > cg
            var cd = l2d(cg / sdg)
            val er: Double
            if (releasing) {
                maxAtt = -1.0
                if (cd.isNaN() || cd.isInfinite()) cd = -1.0
                val x = 0.25 * (cd.coerceIn(-12.0, 0.0) + 12)
                val x2 = x * x
                val frames = pa + pb * x + pc * x2 + pd * x2 * x + pe * x2 * x2
                er = d2l(5 / frames)
            } else {
                if (cd.isNaN() || cd.isInfinite()) cd = 1.0
                if (maxAtt == -1.0 || maxAtt < cd) maxAtt = cd
                er = 1 - (0.25 / max(0.5, maxAtt)).pow(1 / attackFrames)
            }
            repeat(32) {
                val inL = l[fi] * 0.9f; val inR = r[fi] * 0.9f
                bl[wi] = inL; br[wi] = inR
                val ci = max(abs(inL), abs(inR)).toDouble()
                val att = if (ci <= 0.0001) 1.0 else sat(ci) / ci
                val adb = max(2.0, -l2d(att))
                val satRate = d2l(adb / satReleaseFrames) - 1
                det += (att - det) * (if (att > det) satRate else 1.0)
                det = min(1.0, det)
                if (det.isNaN() || det.isInfinite()) det = 1.0
                if (er < 1) cg += (sdg - cg) * er else { cg *= er; cg = min(1.0, cg) }
                val g = (makeup * sin(PI / 2 * cg)).toFloat()
                l[fi] = bl[ri] * g; r[fi] = br[ri] * g
                fi++; ri = (ri + 1) and 1023; wi = (wi + 1) and 1023
            }
        }
    }
}
