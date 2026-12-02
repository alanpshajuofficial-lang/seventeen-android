package app.seventeen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The website's look: black stage, soft glass cards, violet and blue glow. */
object T {
    val Bg = Color(0xFF000000); val Ink = Color(0xFFF4F5F8); val Ink2 = Color(0xFFB9BFCC); val Ink3 = Color(0xFF8B93A4)
    val Edge = Color(0x1AFFFFFF); val Tile = Color(0x09FFFFFF)
    val Study = Color(0xFF6EA8FF); val Prod = Color(0xFFB196FF); val Waste = Color(0xFFFF8F4F); val List = Color(0xFFE6EBF7)
    val C1 = Color(0xFFB9A6FF); val C2 = Color(0xFF7FB2FF); val Danger = Color(0xFFFF8F8F); val Good = Color(0xFF7CE0A0)
    val Grad = Brush.linearGradient(listOf(C1, C2))
}

fun catColor(i: Int, id: String): Color = if (id == WASTE) T.Waste else when (i) { 0 -> T.Study; 1 -> T.Prod; 2 -> T.List; else -> T.C1 }

fun Modifier.card(): Modifier = this.background(T.Tile, RoundedCornerShape(20.dp)).border(1.dp, T.Edge, RoundedCornerShape(20.dp))

@Composable
fun GradText(text: String, size: Float, weight: FontWeight = FontWeight.Bold, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = TextStyle(brush = T.Grad, fontSize = size.sp, fontWeight = weight))
}

@Composable
fun GlowBackground(content: @Composable () -> Unit) {
    val tr = rememberInfiniteTransition(label = "aurora")
    val t1 by tr.animateFloat(0f, 6.2832f, infiniteRepeatable(tween(26000, easing = LinearEasing)), label = "a1")
    val t2 by tr.animateFloat(0f, 6.2832f, infiniteRepeatable(tween(38000, easing = LinearEasing)), label = "a2")
    val t3 by tr.animateFloat(0f, 6.2832f, infiniteRepeatable(tween(52000, easing = LinearEasing)), label = "a3")
    Box(Modifier.fillMaxSize().background(T.Bg)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height; val r = max(w, h)
            drawRect(Brush.radialGradient(listOf(Color(0x40B9A6FF), Color.Transparent), center = Offset(w * (0.25f + 0.18f * cos(t1)), h * (0.12f + 0.08f * sin(t1))), radius = r * 0.7f))
            drawRect(Brush.radialGradient(listOf(Color(0x307FB2FF), Color.Transparent), center = Offset(w * (0.85f + 0.12f * sin(t2)), h * (0.55f + 0.15f * cos(t2))), radius = r * 0.75f))
            drawRect(Brush.radialGradient(listOf(Color(0x22FF8FD0), Color.Transparent), center = Offset(w * (0.3f + 0.2f * cos(t3)), h * (0.95f + 0.05f * sin(t3))), radius = r * 0.6f))
        }
        content()
    }
}

@Composable
fun PulseDot() {
    val tr = rememberInfiniteTransition(label = "pulse")
    val a by tr.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p")
    Box(Modifier.size(9.dp).background(T.Good.copy(alpha = a), CircleShape))
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun FlipDigit(d: Char) {
    Box(Modifier.size(width = 40.dp, height = 60.dp).background(Color(0xFF14141A), RoundedCornerShape(10.dp)).border(1.dp, T.Edge, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
        AnimatedContent(targetState = d, transitionSpec = { (slideInVertically { -it } + fadeIn(tween(220))) togetherWith (slideOutVertically { it } + fadeOut(tween(180))) }, label = "digit") { c ->
            Text(c.toString(), style = TextStyle(brush = T.Grad, fontSize = 38.sp, fontWeight = FontWeight.Bold))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF000000)))
    }
}

@Composable
fun FlipClock(sec: Long) {
    val s = if (sec < 0) 0 else sec
    val txt = "%02d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        txt.forEach { c -> if (c == ':') Text(":", color = T.Ink3, fontSize = 28.sp) else FlipDigit(c) }
    }
}

@Composable
fun ScoreRing(score: Int, started: Boolean, size: Dp) {
    val p by animateFloatAsState(if (started) score / 100f else 0f, tween(900), label = "ring")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val sw = size.toPx() * 0.075f
            val inset = sw / 2
            val arc = Size(this.size.width - sw, this.size.height - sw)
            drawArc(T.Edge, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(sw, cap = StrokeCap.Round))
            if (p > 0f) drawArc(Brush.sweepGradient(listOf(T.C1, T.C2, T.C1)), -90f, 360f * p, false, Offset(inset, inset), arc, style = Stroke(sw, cap = StrokeCap.Round))
        }
        GradText(if (started) (p * 100f).roundToInt().toString() else "–", size.value * 0.36f)
    }
}
