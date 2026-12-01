package app.seventeen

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
    Box(Modifier.fillMaxSize().background(T.Bg)) {
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0x33B9A6FF), Color(0x00000000)), center = Offset(300f, 100f), radius = 900f)))
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0x227FB2FF), Color(0x00000000)), center = Offset(1000f, 1400f), radius = 1000f)))
        content()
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
        GradText(if (started) score.toString() else "–", size.value * 0.36f)
    }
}
