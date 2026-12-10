package app.seventeen

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * The website's milestone celebration: glints thrown from the score, a thin ring and one line of words.
 * It fires when a goal is finished or the score first reaches 75, once per milestone per day.
 */
object Celeb {
    var cur by mutableStateOf<List<String>?>(null)
    var gen by mutableIntStateOf(0)
    private val queue = ArrayList<List<String>>()
    /** where the big score number is on screen (set by the Today screen while it is visible) */
    var numRect: Rect? = null

    fun request(labels: List<String>) {
        if (cur != null) { queue.add(labels); return }
        cur = labels; gen++
    }
    fun finished() {
        cur = null
        if (queue.isNotEmpty()) pendingNext = queue.removeAt(0)
    }
    var pendingNext by mutableStateOf<List<String>?>(null)
    fun startNext() { val n = pendingNext ?: return; pendingNext = null; cur = n; gen++ }
}

private class Glint(val x0: Float, val y0: Float, val vx0: Float, val vy0: Float, val rot0: Float, val vr: Float, val len: Float, val wid: Float, val life: Float, val tw: Float, val col: Color) {
    var x = x0; var y = y0; var vx = vx0; var vy = vy0; var rot = rot0
}

private val GLINT = listOf(Color(110, 168, 255), Color(177, 150, 255), Color(98, 214, 192), Color(255, 127, 181), Color(236, 240, 250))
private val CAP_EASE = CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f)

@Composable
fun CelebrationHost() {
    val labels = Celeb.cur
    LaunchedEffect(Celeb.pendingNext) { if (Celeb.pendingNext != null) { delay(300); Celeb.startNext() } }
    if (labels == null) return
    key(Celeb.gen) {
        val density = LocalDensity.current.density
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wPx = constraints.maxWidth.toFloat(); val hPx = constraints.maxHeight.toFloat()
            val origin = remember {
                val r = Celeb.numRect
                if (r != null && r.bottom > 0 && r.top < hPx) Offset(min(wPx - 40f * density, max(40f * density, r.left + 60f * density)), r.top + r.height / 2f)
                else Offset(wPx / 2f, hPx * 0.4f)
            }
            val parts = remember {
                List(72) {
                    val a = Math.random() * PI * 2; val sp = (180 + Math.random() * 520).toFloat()
                    Glint(origin.x, origin.y, (cos(a) * sp).toFloat() * density, (sin(a) * sp - 140).toFloat() * density, (Math.random() * PI).toFloat(), ((Math.random() - 0.5) * 6).toFloat(),
                        (8 + Math.random() * 14).toFloat() * density, (1.8 + Math.random() * 1.4).toFloat() * density, (1.5 + Math.random()).toFloat(), (Math.random() * 6).toFloat(), GLINT[(Math.random() * GLINT.size).toInt()])
                }
            }
            var el by remember { mutableFloatStateOf(0f) }
            LaunchedEffect(Unit) {
                val t0 = androidx.compose.runtime.withFrameNanos { it }; var last = t0
                while (el < 3f) {
                    androidx.compose.runtime.withFrameNanos { n ->
                        val dt = min(0.05f, (n - last) / 1e9f); last = n; el = (n - t0) / 1e9f
                        val drag = 0.04f.pow(dt)
                        for (p in parts) {
                            if (el >= p.life) continue
                            p.vx *= drag; p.vy = p.vy * drag + 150f * density * dt
                            p.x += p.vx * dt; p.y += p.vy * dt; p.rot += p.vr * dt
                        }
                    }
                }
                Celeb.finished()
            }
            Canvas(Modifier.fillMaxSize()) {
                val e0 = el
                if (e0 < 1.1f) {
                    val k = e0 / 1.1f; val e = 1f - (1f - k).pow(3)
                    drawCircle(Color(160, 190, 255, (255 * 0.55f * (1f - k)).toInt().coerceIn(0, 255)), radius = (8f + e * 230f) * density, center = origin, style = Stroke(1.5f * density), blendMode = BlendMode.Plus)
                }
                for (p in parts) {
                    if (e0 >= p.life) continue
                    val k = e0 / p.life; val a = ((1f - k) * (0.55f + 0.45f * sin(p.tw + e0 * 14f))).coerceIn(0f, 1f)
                    translate(p.x, p.y) { rotate(p.rot * 180f / PI.toFloat(), Offset.Zero) {
                        drawRect(p.col.copy(alpha = a), Offset(-p.len / 2f, -p.wid / 2f), Size(p.len, p.wid), blendMode = BlendMode.Plus)
                    } }
                }
            }
            // the words: fade and rise in over the first tenth, hold, then lift away at the end (3 s, like the site)
            val pr = (el / 3f).coerceIn(0f, 1f)
            val (alpha, ty) = when {
                pr < 0.10f -> { val f = CAP_EASE.transform(pr / 0.10f); f to (14f * (1f - f)) }
                pr < 0.78f -> 1f to 0f
                else -> { val f = CAP_EASE.transform((pr - 0.78f) / 0.22f); (1f - f) to (-6f * f) }
            }
            val shape = RoundedCornerShape(22.dp)
            val topPad = max(88f, hPx / density * 0.18f)
            Box(Modifier.fillMaxSize().padding(top = topPad.dp), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = (wPx / density - 32f).dp).graphicsLayer { this.alpha = alpha; translationY = ty * density }
                    .background(Color(0xB80A0B10), shape).border(1.dp, T.Edge2, shape).padding(start = 26.dp, end = 26.dp, top = 14.dp, bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                    androidx.compose.material3.Text("MILESTONE", style = sx(11f, FontWeight.SemiBold, Plex, T.Ink3, 1.76f))
                    GradText(labels[0], (wPx / density * 0.056f).coerceIn(22f, 30f), FontWeight.ExtraBold)
                    if (labels.size > 1) androidx.compose.material3.Text(labels.drop(1).joinToString("  ·  "), style = sx(13f, color = T.Ink2), textAlign = TextAlign.Center)
                }
            }
        }
    }
}
