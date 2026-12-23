package app.seventeen

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * The website's living background, ported line for line: eight slow ribbons of light that bend toward the finger,
 * a colour that follows today's score, and a glow that trails the touch. The whole palette of the app (T.C1, T.C2, T.Glow)
 * comes from here, so buttons, bars and big numbers shift hue with the score just like on the site.
 */
object Aurora {
    private val STOPS = arrayOf(intArrayOf(255, 92, 48), intArrayOf(255, 170, 70), intArrayOf(160, 112, 255), intArrayOf(78, 150, 255), intArrayOf(175, 226, 255))
    private const val NS = 64
    private class Rib(val k: Float, val y: Float, val f1: Float, val f2: Float, val sp: Float, val ph: Float, val w: Float, val kx: Float)
    private val ribs = List(8) { i -> Rib(i / 7f, 0.13f + i * 0.08f, 0.7f + (i % 3) * 0.2f, 1.3f + (i % 4) * 0.25f, 0.14f + (i % 5) * 0.03f, i * 1.6f, 0.04f + (i % 3) * 0.012f, 0.4f + i * 0.08f) }

    var frame by mutableIntStateOf(0)
    /** true while Ink covers the whole screen: nothing of the background is visible, so it stops drawing (saves battery, keeps Ink smooth) */
    var paused by mutableStateOf(false)
    /** the pointer, 0..1 across the screen (the website's --px) */
    var px by mutableFloatStateOf(0.5f)
    var py by mutableFloatStateOf(0.42f)
    var c1 by mutableStateOf(colorAt(0.74f - 0.08f))
    var c2 by mutableStateOf(colorAt(0.74f + 0.12f))
    var glow by mutableStateOf(colorAt(0.74f))

    private var moodS = 0.74f; private var moodE = 0.45f; private var pulse = 0f
    private var tgS = 0.74f; private var tgE = 0.45f
    private var tx = 0.5f; private var ty = 0.42f; private var speed = 0f
    private var lastX = -1f; private var lastY = -1f; private var lastMove = -1e9
    private var t = 0f; private var scrub = 0f; private var scrubT = 0f
    private var lastTs = 0.0; private var varsAt = 0.0; private var lastHue = -1f

    private fun clamp(v: Float, a: Float, b: Float) = if (v < a) a else if (v > b) b else v

    fun colorAt(t0: Float, a: Float = 1f): Color {
        val t = clamp(t0, 0f, 1f) * (STOPS.size - 1)
        val i = min(STOPS.size - 2, t.toInt()); val f = t - i
        val p = STOPS[i]; val q = STOPS[i + 1]
        return Color((p[0] + (q[0] - p[0]) * f) / 255f, (p[1] + (q[1] - p[1]) * f) / 255f, (p[2] + (q[2] - p[2]) * f) / 255f, a)
    }

    /** the day's score sets the colour and the energy of the ribbons (same numbers as the website) */
    /** what Today last asked for, so the background can go back to it when a History day sheet closes (the site's updateScore repaints every second) */
    private var todayArgs = Triple(0, false, false)
    fun setToday(score: Int, started: Boolean, running: Boolean) { todayArgs = Triple(score, started, running); setMood(score, started, running) }
    fun backToToday() { setMood(todayArgs.first, todayArgs.second, todayArgs.third) }
    fun setMood(score: Int, started: Boolean, running: Boolean) {
        tgS = if (started) clamp(score / 100f, 0f, 1f) else 0.74f
        tgE = if (started) 0.3f + 0.55f * clamp(score / 100f, 0f, 1f) + (if (running) 0.15f else 0f) else 0.4f
    }
    fun pulseMood(v: Float = 1f) { pulse = maxOf(pulse, v) }

    fun onMove(x: Float, y: Float, w: Float, h: Float, nowMs: Double) {
        if (w <= 0f || h <= 0f) return
        lastMove = nowMs
        tx = x / w; ty = y / h
        if (lastX >= 0f) {
            val dx = (x - lastX) / w; val dy = (y - lastY) / h
            speed = min(1.2f, speed + hypot(dx, dy) * 7f)
            scrubT += dx * 3.2f
        }
        lastX = x; lastY = y
    }
    fun onDown(x: Float, y: Float) { lastX = x; lastY = y; speed = min(1.2f, speed + 0.25f) }
    fun onUp() { lastX = -1f }

    /** advance one frame; tsMs is a steady clock in milliseconds */
    fun step(tsMs: Double) {
        val dt = min(0.05f, if (lastTs != 0.0) ((tsMs - lastTs) / 1000.0).toFloat() else 0.016f)
        lastTs = tsMs
        if (tsMs - lastMove > 2600) { tx = 0.5f + 0.22f * sin((tsMs / 5200.0).toFloat()); ty = 0.42f + 0.12f * cos((tsMs / 6100.0).toFloat()) }
        fun k(a: Float) = 1f - (1f - a).pow(dt * 60f)
        px += (tx - px) * k(0.07f); py += (ty - py) * k(0.07f)
        speed *= 0.93f.pow(dt * 60f)
        scrub += (scrubT - scrub) * k(0.07f)
        moodS += (tgS - moodS) * k(0.035f); moodE += (tgE - moodE) * k(0.035f)
        pulse *= 0.965f.pow(dt * 60f)
        t += dt * (0.25f + 0.6f * clamp(moodE + speed, 0f, 1.4f))
        // Website, exactly as it really runs: at start-up it calls applyVars(1e9), which sets --c1/--c2/--glow from the starting hue (0.74)
        // and also sets varsAt = 1e9, so every later applyVars() returns early. The accent colours (score number, chips, glows, the
        // splash ring) therefore stay this blue-violet whatever the score is; only the moving background (drawBg uses mood.s) changes colour.
        frame++
    }

    /** the ribbons themselves, drawn onto black with additive light */
    fun draw(s: DrawScope) = with(s) {
        val w = size.width; val h = size.height
        val e = clamp(moodE + speed * 0.5f + pulse * 0.6f, 0f, 1.5f)
        val alpha = 0.08f + 0.15f * e; val amp = 0.6f + 0.7f * e
        val hue = clamp(moodS + (px - 0.5f) * 0.1f, 0f, 1f)
        drawRect(Color.Black)
        for (rb in ribs) {
            val off = (rb.k - 0.5f) * 0.24f
            val brush = Brush.horizontalGradient(listOf(colorAt(hue + off - 0.06f, alpha), colorAt(hue + off + 0.12f, alpha)), 0f, w)
            val path = Path()
            for (i in 0..NS) {
                val nx = i / NS.toFloat(); val x = nx * w
                val ph1 = nx * rb.f1 * 6.283f + t * rb.sp * 6f + rb.ph + scrub * rb.kx
                val ph2 = nx * rb.f2 * 6.283f - t * rb.sp * 8f + rb.ph * 2f + scrub * rb.kx * 0.5f
                var y = h * (rb.y + 0.1f * amp * sin(ph1) + 0.06f * amp * sin(ph2))
                val dx = (nx - px) / 0.26f; val infl = exp(-dx * dx)
                y += (py * h - y) * infl * (0.22f + 0.2f * e)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, brush, style = Stroke(rb.w * h * (0.55f + 0.7f * e), cap = StrokeCap.Round), blendMode = BlendMode.Plus)
        }
    }

    private var lowBmp: androidx.compose.ui.graphics.ImageBitmap? = null
    private var lowCv: androidx.compose.ui.graphics.Canvas? = null
    private val lowScope = androidx.compose.ui.graphics.drawscope.CanvasDrawScope()
    private var outBmp: android.graphics.Bitmap? = null
    private var outImg: androidx.compose.ui.graphics.ImageBitmap? = null
    private var px0 = IntArray(0); private var px1 = IntArray(0)
    // the website: filter: blur(24px) saturate(1.3) on the aurora canvas
    private val SAT = 1.3f
    private val satFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(floatArrayOf(
        0.213f + 0.787f * SAT, 0.715f - 0.715f * SAT, 0.072f - 0.072f * SAT, 0f, 0f,
        0.213f - 0.213f * SAT, 0.715f + 0.285f * SAT, 0.072f - 0.072f * SAT, 0f, 0f,
        0.213f - 0.213f * SAT, 0.715f - 0.715f * SAT, 0.072f + 0.928f * SAT, 0f, 0f,
        0f, 0f, 0f, 1f, 0f)))

    /** one pass of a box blur along rows (or columns), radius r, edges clamped */
    private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horiz: Boolean) {
        val n = if (horiz) w else h; val lines = if (horiz) h else w
        val win = 2 * r + 1
        for (l in 0 until lines) {
            val base = if (horiz) l * w else l; val step = if (horiz) 1 else w
            var sr = 0; var sg = 0; var sb = 0
            for (k in -r..r) { val c = src[base + k.coerceIn(0, n - 1) * step]; sr += (c shr 16) and 255; sg += (c shr 8) and 255; sb += c and 255 }
            for (i in 0 until n) {
                dst[base + i * step] = (0xFF shl 24) or ((sr / win) shl 16) or ((sg / win) shl 8) or (sb / win)
                val cOut = src[base + (i - r).coerceIn(0, n - 1) * step]; val cIn = src[base + (i + r + 1).coerceIn(0, n - 1) * step]
                sr += ((cIn shr 16) and 255) - ((cOut shr 16) and 255)
                sg += ((cIn shr 8) and 255) - ((cOut shr 8) and 255)
                sb += (cIn and 255) - (cOut and 255)
            }
        }
    }

    /**
     * The website draws the ribbons on a half-size canvas and blurs them by 24px, so on screen they are soft clouds of light,
     * never lines. Here: draw them small (one pixel per 4dp), blur them for real (three box passes = a Gaussian of 24dp),
     * then stretch up with smoothing and saturate by 1.3 like the site's CSS filter. Cheap enough for every frame.
     */
    fun drawSoft(s: DrawScope) = with(s) {
        val k = density * 4f
        val bw = max(8, (size.width / k).toInt()); val bh = max(8, (size.height / k).toInt())
        var b = lowBmp
        if (b == null || b.width != bw || b.height != bh) {
            b = androidx.compose.ui.graphics.ImageBitmap(bw, bh); lowBmp = b; lowCv = androidx.compose.ui.graphics.Canvas(b)
            val ob = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888); outBmp = ob; outImg = ob.asImageBitmap()
            px0 = IntArray(bw * bh); px1 = IntArray(bw * bh)
        }
        val cv = lowCv!!
        cv.save(); cv.scale(bw / size.width, bh / size.height)
        lowScope.draw(this, layoutDirection, cv, size) { Aurora.draw(this) }
        cv.restore()
        val ab = b.asAndroidBitmap()
        ab.getPixels(px0, 0, bw, 0, 0, bw, bh)
        // sigma 24dp in low pixels; three boxes of width ~ sqrt(4 sigma^2 + 1)
        val sigma = 24f * density / k
        val r = max(1, ((Math.sqrt((4.0 * sigma * sigma + 1.0)) - 1.0) / 2.0).toInt())
        repeat(3) { boxPass(px0, px1, bw, bh, r, true); boxPass(px1, px0, bw, bh, r, false) }
        val ob = outBmp!!
        ob.setPixels(px0, 0, bw, 0, 0, bw, bh)
        drawImage(outImg!!, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()), filterQuality = androidx.compose.ui.graphics.FilterQuality.Low, colorFilter = satFilter)
    }

    private var grainImg: androidx.compose.ui.graphics.ImageBitmap? = null
    /** the website's film grain: fractal noise at 8% in overlay mode */
    fun grain(s: DrawScope) = with(s) {
        var g = grainImg
        if (g == null) {
            val n = 160; val rnd = java.util.Random(17); val px = IntArray(n * n)
            // two octaves of value noise, like feTurbulence fractalNoise at a high base frequency
            val a = FloatArray(n * n) { rnd.nextFloat() }
            val m = n / 2; val c = FloatArray(m * m) { rnd.nextFloat() }
            for (y in 0 until n) for (x in 0 until n) {
                val v = 0.66f * a[y * n + x] + 0.34f * c[(y / 2) * m + (x / 2)]
                val gray = (v * 255f).toInt().coerceIn(0, 255)
                px[y * n + x] = (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
            }
            val bm = android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888)
            g = bm.asImageBitmap(); grainImg = g
        }
        val sh = androidx.compose.ui.graphics.ImageShader(g, androidx.compose.ui.graphics.TileMode.Repeated, androidx.compose.ui.graphics.TileMode.Repeated)
        val k = density * 160f / 160f
        scale(k, k, pivot = Offset.Zero) {
            drawRect(androidx.compose.ui.graphics.ShaderBrush(sh), size = Size(size.width / k, size.height / k), alpha = 0.08f, blendMode = BlendMode.Overlay)
        }
    }

    /** darkens the corners, strongest at the bottom */
    fun veil(s: DrawScope) = with(s) {
        val w = size.width; val h = size.height
        val rx = 1.3f * w; val ry = 0.85f * h
        val sy = ry / rx
        scale(1f, sy, pivot = Offset(w / 2f, 0f)) {
            drawRect(Brush.radialGradient(0f to Color.Transparent, 0.55f to Color(0x73000000), 1f to Color(0xE0000000), center = Offset(w / 2f, 0f), radius = rx), size = Size(w, h / sy))
        }
    }

    /** the soft light that trails the finger */
    fun glowDraw(s: DrawScope) = with(s) {
        val w = size.width; val h = size.height
        val d = min(720f * density, 1.4f * w)
        val r = d * 0.7071f * 0.62f
        val c = Offset(px * w, py * h)
        drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.2f), Color.Transparent), center = c, radius = r), radius = r, center = c, blendMode = BlendMode.Screen)
    }
}

/** the website's gradient text: white, ice, the two score colours, then a warm cream, slid along by the pointer (read while drawing, so it never recomposes) */
class GradBrush : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val bg = size.width * 2.3f
        val x0 = -(bg - size.width) * Aurora.px
        return LinearGradientShader(Offset(x0, 0f), Offset(x0 + bg, 0f),
            listOf(Color.White, Color(0xFFDFE8FF), Aurora.c1, Aurora.c2, Color(0xFFFFE2B8)), listOf(0f, 0.22f, 0.5f, 0.72f, 1f))
    }
}
