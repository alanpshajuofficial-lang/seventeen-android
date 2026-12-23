package app.seventeen

import androidx.compose.ui.draw.drawWithContent

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.drawText
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.blur
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The website's four typefaces, bundled with the app. */
val Syne = FontFamily(Font(R.font.syne_600, FontWeight.SemiBold), Font(R.font.syne_700, FontWeight.Bold), Font(R.font.syne_800, FontWeight.ExtraBold))
val ISans = FontFamily(Font(R.font.isans_400, FontWeight.Normal), Font(R.font.isans_500, FontWeight.Medium), Font(R.font.isans_600, FontWeight.SemiBold), Font(R.font.isans_700, FontWeight.Bold))
val Barlow = FontFamily(Font(R.font.barlow_600, FontWeight.SemiBold), Font(R.font.barlow_700, FontWeight.Bold))
val Plex = FontFamily(Font(R.font.plexmono_400, FontWeight.Normal), Font(R.font.plexmono_500, FontWeight.Medium), Font(R.font.plexmono_600, FontWeight.SemiBold))

fun seventeenTypography(): Typography {
    val b = Typography()
    fun s(t: TextStyle, size: Float? = null) = t.copy(fontFamily = ISans, fontSize = size?.sp ?: t.fontSize, letterSpacing = 0.sp)
    return Typography(
        displayLarge = s(b.displayLarge), displayMedium = s(b.displayMedium), displaySmall = s(b.displaySmall),
        headlineLarge = s(b.headlineLarge), headlineMedium = s(b.headlineMedium), headlineSmall = s(b.headlineSmall),
        titleLarge = s(b.titleLarge), titleMedium = s(b.titleMedium), titleSmall = s(b.titleSmall),
        bodyLarge = s(b.bodyLarge, 15f).copy(lineHeight = 22.sp), bodyMedium = s(b.bodyMedium, 14f), bodySmall = s(b.bodySmall, 13f),
        labelLarge = s(b.labelLarge), labelMedium = s(b.labelMedium), labelSmall = s(b.labelSmall)
    )
}

/** The website's colours. */
object T {
    val Bg = Color(0xFF000000); val Ink = Color(0xFFF4F5F8); val Ink2 = Color(0xFFB9BFCC); val Ink3 = Color(0xFF8B93A4)
    val Edge = Color(0x1AFFFFFF); val Edge2 = Color(0x38FFFFFF); val Tile = Color(0x09FFFFFF)
    val Study = Color(0xFF6EA8FF); val Prod = Color(0xFFB196FF); val Waste = Color(0xFFFF8F4F); val List = Color(0xFFE6EBF7)
    val C1 get() = Aurora.c1; val C2 get() = Aurora.c2; val Danger = Color(0xFFFF8F8F); val Good = Color(0xFF7CE0A0)
    val Glow get() = Aurora.glow; val Dark = Color(0xFF05060A)
    val Grad: Brush = GradBrush()
    val BarGrad get() = Brush.horizontalGradient(listOf(C1, C2))
}

fun catColor(i: Int, id: String): Color = if (id == WASTE) T.Waste else when (i) { 0 -> T.Study; 1 -> T.Prod; 2 -> T.List; else -> T.C1 }

val Glass = RoundedCornerShape(28.dp)

/** A glass panel: soft white sheen over near-black, thin edge. */
fun Modifier.glass(radius: Dp = 28.dp): Modifier {
    val sh = RoundedCornerShape(radius)
    return this
        .background(Brush.verticalGradient(listOf(Color(0x13FFFFFF), Color(0x03FFFFFF))), sh)
        .background(Color(0x9E06070B), sh)
        .border(1.dp, T.Edge, sh)
        .drawBehind { // the website's inset 0 1px 0 rgba(255,255,255,.07) highlight along the top edge
            val r = radius.toPx() * 0.7f
            drawLine(Color(0x12FFFFFF), androidx.compose.ui.geometry.Offset(r, 1.5f), androidx.compose.ui.geometry.Offset(size.width - r, 1.5f), strokeWidth = 1.dp.toPx())
        }
}

/** A tile that sits inside a glass panel. */
fun Modifier.card(): Modifier = this.background(T.Tile, RoundedCornerShape(22.dp)).border(1.dp, T.Edge, RoundedCornerShape(22.dp))

@Composable
fun GradText(text: String, size: Float, weight: FontWeight = FontWeight.Bold, modifier: Modifier = Modifier, family: FontFamily = Syne, softWrap: Boolean = true, ls: Float = -0.03f, lineHeightEm: Float = 0f) {
    val st = TextStyle(color = Color.White, fontSize = size.sp, fontWeight = weight, fontFamily = family, letterSpacing = (ls * size).sp, platformStyle = PlatformTextStyle(includeFontPadding = false))
    // CSS line-height: the line box is exactly lineHeight tall and the text sits in the middle of it (half-leading on both sides).
    val m0 = if (lineHeightEm > 0f) modifier.lineBox((lineHeightEm * size).dp) else modifier
    // website .grad-text: linear-gradient(100deg, #fff, #dfe8ff, --c1, --c2, #ffe2b8) at 230% width, slid by --px. Read in the draw step only,
    // so the colours follow the score and the slide follows your finger every frame without recomposing (a cached brush stayed frozen before).
    val m = m0.graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        val w = this.size.width; val h = this.size.height; val bw = w * 2.3f; val x0 = -(bw - w) * Aurora.px
        val a = Math.toRadians(100.0); val dx = kotlin.math.sin(a).toFloat(); val dy = -kotlin.math.cos(a).toFloat()
        val L = bw * kotlin.math.abs(dx) + h * kotlin.math.abs(dy); val cx = x0 + bw / 2f; val cy = h / 2f
        drawRect(Brush.linearGradient(0f to Color.White, 0.22f to Color(0xFFDFE8FF), 0.5f to Aurora.c1, 0.72f to Aurora.c2, 1f to Color(0xFFFFE2B8),
            start = Offset(cx - dx * L / 2f, cy - dy * L / 2f), end = Offset(cx + dx * L / 2f, cy + dy * L / 2f)), blendMode = androidx.compose.ui.graphics.BlendMode.SrcIn)
    }
    Text(text, modifier = m, softWrap = softWrap, maxLines = if (softWrap) Int.MAX_VALUE else 1, style = st)
}

/** Makes this one-line item exactly [h] tall, centring it inside, like a CSS line box. */
fun Modifier.lineBox(h: Dp): Modifier = this.layout { measurable, c ->
    val p = measurable.measure(androidx.compose.ui.unit.Constraints(c.minWidth, c.maxWidth, 0, androidx.compose.ui.unit.Constraints.Infinity))
    val hh = h.roundToPx()
    layout(p.width, hh) { p.place(0, (hh - p.height) / 2) }
}

/** The big page title (History, Board, Profile). */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun PageTitle(title: String, sub: String, modifier: Modifier = Modifier, right: @Composable () -> Unit = {}) {
    // website: .hist-head { padding: clamp(28px,5vw,56px) 0 clamp(18px,3vw,28px); gap: 16px; flex-wrap: wrap; align-items: flex-end }
    val vw = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat()
    androidx.compose.foundation.layout.FlowRow(modifier.fillMaxWidth().padding(top = (vw * 0.05f).coerceIn(28f, 56f).dp, bottom = (vw * 0.03f).coerceIn(18f, 28f).dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.align(Alignment.Bottom)) {
            GradText(title, (vw * 0.06f).coerceIn(40f, 76f), FontWeight.ExtraBold, ls = -0.035f, lineHeightEm = 0.95f)
            Text(sub, style = sx(14f, color = T.Ink2), modifier = Modifier.padding(top = 10.dp))
        }
        Box(Modifier.align(Alignment.Bottom)) { right() }
    }
}

/** Text in a given font. */
fun sx(size: Float, weight: FontWeight = FontWeight.Normal, family: FontFamily = ISans, color: Color = T.Ink, spacing: Float = 0f): TextStyle {
    // The website's body line-height is 1.5; its Syne headings are set at about 1.1. Mono text keeps the font's own line height.
    val lh = if (family === ISans) 1.5f else if (family === Syne) 1.1f else 0f
    val st = TextStyle(fontSize = size.sp, fontWeight = weight, fontFamily = family, color = color, letterSpacing = spacing.sp)
    return if (lh > 0f) st.copy(lineHeight = (size * lh).sp, lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.None), platformStyle = PlatformTextStyle(includeFontPadding = false)) else st
}

@Composable
fun Syn(text: String, size: Float, modifier: Modifier = Modifier, color: Color = T.Ink, weight: FontWeight = FontWeight.Bold, align: TextAlign? = null) {
    Text(text, modifier = modifier, textAlign = align, style = sx(size, weight, Syne, color, -0.01f * size))
}

/** The website's living background: the aurora ribbons, the veil, and the glow that follows the finger. */
@Composable
fun GlowBackground(content: @Composable () -> Unit) {
    LaunchedEffect(Unit) { while (true) { androidx.compose.runtime.withFrameNanos { ns -> if (!Aurora.paused) Aurora.step(ns / 1_000_000.0) }; if (Aurora.paused) kotlinx.coroutines.delay(250) } }
    Box(Modifier.fillMaxSize().background(T.Bg).pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                val c = e.changes.firstOrNull() ?: continue
                val now = System.nanoTime() / 1_000_000.0
                if (c.pressed && !c.previousPressed) Aurora.onDown(c.position.x, c.position.y)
                else if (c.pressed && c.positionChanged()) Aurora.onMove(c.position.x, c.position.y, size.width.toFloat(), size.height.toFloat(), now)
                else if (!c.pressed && c.previousPressed) Aurora.onUp()
            }
        }
    }) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { scaleX = 1.12f; scaleY = 1.12f }) { Aurora.frame; Aurora.drawSoft(this) }
        Canvas(Modifier.fillMaxSize()) { Aurora.veil(this) }
        Canvas(Modifier.fillMaxSize()) { Aurora.frame; Aurora.glowDraw(this) }
        Canvas(Modifier.fillMaxSize()) { Aurora.grain(this) }
        content()
    }
}

/** a glow that keeps moving; while Ink covers the screen nobody sees it, so it stands still instead of making the phone paint every frame for nothing */
@Composable
fun sweepOf(ms: Int, easing: androidx.compose.animation.core.Easing): androidx.compose.runtime.State<Float> =
    if (Aurora.paused) androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0.5f) } else rememberInfiniteTransition(label = "sweep").animateFloat(1f, 0f, infiniteRepeatable(tween(ms, easing = easing)), label = "sw")

@Composable
fun PulseDot(color: Color = T.Good) {
    val a by if (Aurora.paused) androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(1f) } else rememberInfiniteTransition(label = "pulse").animateFloat(0.35f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "p")
    Box(Modifier.size(8.dp).background(color.copy(alpha = a), CircleShape))
}

/** An icon drawn from an SVG path on a 24 by 24 grid, like the website's. */
/** SVG lets an arc's two flags be written without spaces ("a9 9 0 100 18" = flags 1,0 then x 0 y 18), the way the website's icons are written.
 *  Android's path parser reads "100" as one number, which drew the replay, skip, trim and other icons as broken shapes. This spells every arc out. */
fun svgArcFix(d: String): String {
    if (d.none { it == 'a' || it == 'A' }) return d
    val out = StringBuilder(); var i = 0; val n = d.length
    fun skipSep() { while (i < n && (d[i] == ' ' || d[i] == ',' || d[i] == '\n' || d[i] == '\t')) i++ }
    fun num(): String? {
        skipSep(); if (i >= n) return null
        val st = i; if (d[i] == '-' || d[i] == '+') i++
        var dot = false; var any = false
        while (i < n) { val c = d[i]; if (c.isDigit()) { any = true; i++ } else if (c == '.' && !dot) { dot = true; i++ } else break }
        if (i < n && (d[i] == 'e' || d[i] == 'E')) { i++; if (i < n && (d[i] == '-' || d[i] == '+')) i++; while (i < n && d[i].isDigit()) i++ }
        return if (any) d.substring(st, i) else { i = st; null }
    }
    fun flag(): String? { skipSep(); return if (i < n && (d[i] == '0' || d[i] == '1')) d[i++].toString() else null }
    while (i < n) {
        val c = d[i]
        if (c == 'a' || c == 'A') {
            i++; out.append(c)
            while (true) {
                val save = i
                val rx = num() ?: run { i = save; null } ?: break
                val ry = num(); val rot = num(); val la = flag(); val sw = flag(); val x = num(); val y = num()
                if (ry == null || rot == null || la == null || sw == null || x == null || y == null) { i = save; break }
                out.append(' ').append(rx).append(' ').append(ry).append(' ').append(rot).append(' ').append(la).append(' ').append(sw).append(' ').append(x).append(' ').append(y)
            }
            out.append(' ')
        } else { out.append(c); i++ }
    }
    return out.toString()
}

@Composable
fun Ico(d: String, size: Dp = 20.dp, color: Color = T.Ink2, width: Float = 1.7f, fill: Boolean = false, modifier: Modifier = Modifier, viewport: Float = 24f) {
    val path = remember(d) { PathParser().parsePathString(svgArcFix(d)).toPath() }
    Canvas(modifier.size(size)) {
        val s = this.size.width / viewport
        val m = android.graphics.Matrix(); m.setScale(s, s)
        val p = androidx.compose.ui.graphics.Path(); p.addPath(path)
        p.asAndroidPath().transform(m)
        if (fill) drawPath(p, color) else drawPath(p, color, style = Stroke(width * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

object Ic {
    const val Plus = "M12 5v14M5 12h14"
    const val Minus = "M5 12h14"
    const val Chev = "M6 9l6 6 6-6"
    const val ChevR = "M9 6l6 6-6 6"
    const val Back = "M15 6l-6 6 6 6"
    const val Shield = "M12 3l7 3v5c0 5-3 8-7 10-4-2-7-5-7-10V6z"
    const val Full = "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"
    const val Tally = "M6 5v14M10 5v14M14 5v14M18 5v14M3 15L21 9"
    const val Check = "M5 12.5l4.5 4.5L19 7.5"
    const val X = "M6 6l12 12M18 6L6 18"
    const val Sliders = "M4 7h10M18 7h2M4 17h2M10 17h10M14 4v6M6 14v6"
    const val Bars = "M7 20V10M12 20V4M17 20v-7"
    const val Speaker = "M4 10v4h3l5 4V6L7 10H4zM16 9.5a4 4 0 0 1 0 5M18.5 7a7.5 7.5 0 0 1 0 10"
    const val Doc = "M7 3h7l4 4v14H7zM14 3v4h4M10 13h5M10 17h5"
    const val Apps = "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM17 14v6M14 17h6"
    const val Phone = "M8 3h8a1 1 0 011 1v16a1 1 0 01-1 1H8a1 1 0 01-1-1V4a1 1 0 011-1zM11 18h2"
    const val Cal = "M6.9 4.8h10.2a3.6 3.6 0 013.6 3.6v8.7a3.6 3.6 0 01-3.6 3.6H6.9a3.6 3.6 0 01-3.6-3.6V8.4a3.6 3.6 0 013.6-3.6zM3.6 9.9h16.8M8.1 2.9v3.9M15.9 2.9v3.9"
    const val Pen = "M4 20l1-5L16 4l4 4L9 19zM14 6l4 4"
}

/** The website's .cta: an ink-white pill with a soft score-coloured glow at the top that follows the finger. */
@Composable
fun Cta(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, height: Dp = 52.dp, small: Boolean = false, padX: Dp = if (small) 20.dp else 28.dp) {
    val sh = RoundedCornerShape(50)
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (down) 0.985f else 1f, tween(350, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)), label = "cta")
    var bx by remember { mutableStateOf(-1f) }
    Box(modifier.height(height).graphicsLayer { scaleX = sc; scaleY = sc; alpha = if (enabled) 1f else 0.45f }.clip(sh)
        .pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); e.changes.firstOrNull()?.let { if (it.pressed) bx = it.position.x } } } }
        .drawBehind {
            drawRect(T.Ink)
            // radial-gradient(160px 80px at var(--bx, 50%) 0%, rgba(glow, .5), rgba(glow, 0) 70%)
            val cx = if (bx < 0f) size.width / 2f else bx
            val rx = 160.dp.toPx()
            val g = Aurora.glow
            withTransform({ scale(1f, 0.5f, pivot = Offset(cx, 0f)) }) {
                drawRect(Brush.radialGradient(0f to g.copy(alpha = 0.5f), 0.7f to g.copy(alpha = 0f), center = Offset(cx, 0f), radius = rx), size = androidx.compose.ui.geometry.Size(size.width, size.height * 2f))
            }
        }
        .clickable(src, null, enabled = enabled, onClick = onClick).padding(horizontal = padX), contentAlignment = Alignment.Center) {
        Text(text, style = sx(if (small) 14f else 15f, FontWeight.SemiBold, color = T.Dark).copy(letterSpacing = 0.15.sp), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable
fun Ghost(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, height: Dp = 48.dp, color: Color = T.Ink, border: Color = T.Edge2, padX: Dp = if (height <= 40.dp) 16.dp else 22.dp) {
    // website .ghost: 48px, padding 0 22, 15px medium; .ghost.sm: 38px, padding 0 16, 14px; disabled at 35%
    val sh = RoundedCornerShape(50)
    Box(modifier.height(height).alpha(if (enabled) 1f else 0.35f).clip(sh).border(1.dp, border, sh).clickable(enabled = enabled, onClick = onClick).padding(horizontal = padX), contentAlignment = Alignment.Center) {
        Text(text, style = sx(if (height <= 40.dp) 14f else 15f, FontWeight.Medium, color = color), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = T.C2, height: Dp = 34.dp, fontSize: Float = 13f, padX: Dp = 14.dp) {
    val sh = RoundedCornerShape(50)
    val bg by animateFloatAsState(if (on) 1f else 0f, tween(250), label = "chip")
    Box(modifier.height(height).clip(sh).background(tint.copy(alpha = 0.2f * bg), sh).border(1.dp, if (on) tint.copy(alpha = 0.75f) else T.Edge, sh).clickable(onClick = onClick).padding(horizontal = padX), contentAlignment = Alignment.Center) {
        Text(text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = sx(fontSize, FontWeight.Medium, color = if (on) T.Ink else T.Ink3))
    }
}

/** The little round button with a plus, like the website's. */
@Composable
fun PlusBtn(onClick: () -> Unit, enabled: Boolean = true, size: Dp = 48.dp) {
    Box(Modifier.size(size).alpha(if (enabled) 1f else 0.3f).clip(CircleShape).background(T.Ink, CircleShape).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Ico(Ic.Plus, 22.dp, T.Dark, 2.2f)
    }
}

@Composable
fun IconRound(path: String, onClick: () -> Unit, size: Dp = 40.dp, tint: Color = T.Ink2) {
    Box(Modifier.size(size).clip(CircleShape).border(1.dp, T.Edge, CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Ico(path, size * 0.5f, tint) }
}

@Composable
fun ScorePill(text: String = "Score?", onClick: () -> Unit) {
    val sh = RoundedCornerShape(50)
    Box(Modifier.height(28.dp).clip(sh).border(1.dp, T.Edge2, sh).clickable(onClick = onClick).padding(horizontal = 11.dp), contentAlignment = Alignment.Center) { Text(text, style = sx(12f, FontWeight.SemiBold, color = T.Ink2, spacing = 0.12f)) }
}

/** The thin progress bar used in the score ledger and timers. */
@Composable
fun Bar(frac: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 4.dp, brush: Brush? = null) {
    val p by animateFloatAsState(frac.coerceIn(0f, 1f), tween(800), label = "bar")
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(Color(0x14FFFFFF))) {
        Box(Modifier.fillMaxWidth(p).fillMaxHeight().background(brush ?: SolidColor(color), RoundedCornerShape(50)))
    }
}

/** The website's on/off switch (.tgl): 40 x 24, a 16px knob that slides 16px in 0.4 s; on = white with a dark knob. */
@Composable
fun Switch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val ease = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    val x by animateFloatAsState(if (checked) 1f else 0f, tween(400, easing = ease), label = "sw")
    val bg by androidx.compose.animation.animateColorAsState(if (checked) T.Ink else Color(0x0FFFFFFF), tween(350, easing = ease), label = "swb")
    val bd by androidx.compose.animation.animateColorAsState(if (checked) T.Ink else T.Edge2, tween(350, easing = ease), label = "swd")
    val kn by androidx.compose.animation.animateColorAsState(if (checked) T.Dark else T.Ink2, tween(300), label = "swk")
    Box(modifier.size(40.dp, 24.dp).alpha(if (enabled) 1f else 0.4f).clip(RoundedCornerShape(50))
        .background(bg, RoundedCornerShape(50)).border(1.dp, bd, RoundedCornerShape(50))
        .clickable(enabled = enabled && onCheckedChange != null) { onCheckedChange?.invoke(!checked) }) {
        Box(Modifier.offset(x = 4.dp + 16.dp * x, y = 4.dp).size(16.dp).background(kn, CircleShape))
    }
}

/** The website's tick box. */
@Composable
fun Checkbox(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val sh = RoundedCornerShape(9.dp)
    val a by animateFloatAsState(if (checked) 1f else 0f, tween(300), label = "ck")
    Box(modifier.size(26.dp).alpha(if (enabled) 1f else 0.4f).clip(sh).background(T.Ink.copy(alpha = a), sh).border(1.5.dp, if (checked) T.Ink else T.Edge2, sh)
        .clickable(enabled = enabled && onCheckedChange != null) { onCheckedChange?.invoke(!checked) }, contentAlignment = Alignment.Center) {
        if (checked) Ico(Ic.Check, 14.dp, T.Dark, 2.6f)
    }
}

@Composable
fun Button(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, contentPadding: PaddingValues = PaddingValues(horizontal = 22.dp),
           colors: androidx.compose.material3.ButtonColors? = null, content: @Composable RowScope.() -> Unit) {
    val sh = RoundedCornerShape(50)
    Row(modifier.heightIn(min = 44.dp).alpha(if (enabled) 1f else 0.45f).clip(sh).background(Brush.verticalGradient(listOf(Color(0xFFDDE5FF), Color(0xFFF6F7FB))), sh)
        .clickable(enabled = enabled, onClick = onClick).padding(contentPadding), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides T.Dark, androidx.compose.material3.LocalTextStyle provides sx(14f, FontWeight.SemiBold, color = T.Dark)) { content() }
    }
}

@Composable
fun OutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp),
                   colors: androidx.compose.material3.ButtonColors? = null, content: @Composable RowScope.() -> Unit) {
    val sh = RoundedCornerShape(50)
    Row(modifier.heightIn(min = 44.dp).alpha(if (enabled) 1f else 0.35f).clip(sh).border(1.dp, T.Edge2, sh).clickable(enabled = enabled, onClick = onClick).padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides T.Ink, androidx.compose.material3.LocalTextStyle provides sx(14f, FontWeight.Medium, color = T.Ink)) { content() }
    }
}

@Composable
fun TextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp),
               colors: androidx.compose.material3.ButtonColors? = null, content: @Composable RowScope.() -> Unit) {
    Row(modifier.heightIn(min = 40.dp).alpha(if (enabled) 1f else 0.35f).clip(RoundedCornerShape(50)).clickable(enabled = enabled, onClick = onClick).padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides T.Ink2, androidx.compose.material3.LocalTextStyle provides sx(14f, FontWeight.Medium, color = T.Ink2)) { content() }
    }
}

/** The website's text box: label above, rounded dark field, blue glow when focused. */
@Composable
fun OutlinedTextField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, label: (@Composable () -> Unit)? = null,
                      placeholder: (@Composable () -> Unit)? = null, singleLine: Boolean = false, minLines: Int = 1, maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
                      keyboardOptions: KeyboardOptions = KeyboardOptions.Default, visualTransformation: VisualTransformation = VisualTransformation.None, readOnly: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    val sh = RoundedCornerShape(14.dp)
    Column(modifier) {
        if (label != null) androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides sx(13f, color = T.Ink2)) { Box(Modifier.padding(bottom = 6.dp)) { label() } }
        Box(Modifier.fillMaxWidth().heightIn(min = if (singleLine) 48.dp else 80.dp)
            .background(if (focused) Color(0x12FFFFFF) else Color(0x0DFFFFFF), sh).border(if (focused) 1.5.dp else 1.dp, if (focused) T.C2 else T.Edge, sh).padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
            if (value.isEmpty() && placeholder != null) androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides sx(15f, color = T.Ink3)) { placeholder() }
            BasicTextField(value, onValueChange, Modifier.fillMaxWidth().androidFocus { focused = it }, enabled = enabled, readOnly = readOnly, singleLine = singleLine, minLines = minLines, maxLines = maxLines,
                keyboardOptions = keyboardOptions, visualTransformation = visualTransformation, textStyle = sx(15f, color = T.Ink), cursorBrush = SolidColor(T.C2))
        }
    }
}

private fun Modifier.androidFocus(f: (Boolean) -> Unit): Modifier = this.then(Modifier.onFocusChanged { f(it.isFocused) })

/** A glass section with the website's big heading. */
@Composable
fun Section(title: String, modifier: Modifier = Modifier, right: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    // website psec(): .glass.block (padding clamp(18, 2.8vw, 32)) with .pp-head (min-height 36, 12px below, 20px Syne 700 title)
    Column(modifier.fillMaxWidth().glass().padding(blockPad())) {
        Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = sx(20f, FontWeight.Bold, Syne).copy(lineHeight = 22.sp, letterSpacing = (-0.2).sp), modifier = Modifier.weight(1f)); right()
        }
        content()
    }
}

/** A collapsible glass section header with the round chevron. */
@Composable
fun CollapseHead(title: String, open: Boolean, onToggle: () -> Unit, right: @Composable () -> Unit = {}) {
    // website .timers .p-head + .t-toggle: min-height 40; on phones (<=559) the title is clamp(14, 4.5vw, 20) and the round arrow 22px, else 22px title and 28px arrow; arrow turns in 0.25 s
    val vw = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat()
    val phone = vw <= 559f
    val rot by animateFloatAsState(if (open) 180f else 0f, tween(250, easing = androidx.compose.animation.core.CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)), label = "chev")
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (phone) 8.dp else 12.dp)) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable(MutableInteractionSource(), null, onClick = onToggle), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (phone) 6.dp else 10.dp)) {
                val fs = if (phone) (vw * 0.045f).coerceIn(14f, 20f) else 22f
                Text(title, style = sx(fs, FontWeight.Bold, Syne).copy(letterSpacing = (-0.01f * fs).sp), maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                val cs = if (phone) 22.dp else 28.dp
                Box(Modifier.size(cs).background(Color(0x0AFFFFFF), CircleShape).border(1.dp, T.Edge2, CircleShape), contentAlignment = Alignment.Center) {
                    Box(Modifier.graphicsLayer { rotationZ = rot }) { Ico("M3.5 6l4.5 4.5L12.5 6", if (phone) 14.dp else 16.dp, T.Ink2, 1.6f, viewport = 16f) }
                }
            }
        }
        right()
    }
}

/** The real-time flip clock: each digit folds like a page. */
@Composable
fun FlipDigit(ch: Char, w: Dp, h: Dp) {
    var cur by remember { mutableStateOf(ch) }
    var prev by remember { mutableStateOf(ch) }
    var flipping by remember { mutableStateOf(false) }
    val topA = remember { Animatable(0f) }
    val botA = remember { Animatable(90f) }
    LaunchedEffect(ch) {
        if (ch != cur && Aurora.paused) { prev = ch; cur = ch; flipping = false } // covered by Ink: nobody sees the page fold
        else if (ch != cur) {
            prev = cur; cur = ch; flipping = true
            topA.snapTo(0f); botA.snapTo(90f)
            topA.animateTo(-90f, tween(280, easing = FastOutLinearInEasing))
            botA.animateTo(0f, tween(280, easing = LinearOutSlowInEasing))
            flipping = false
        }
    }
    val px = with(LocalDensity.current) { h.toPx() * 3f }
    Box(Modifier.size(w, h)) {
        FlipHalf(cur, true, w, h, Modifier.align(Alignment.TopStart))
        FlipHalf(if (flipping) prev else cur, false, w, h, Modifier.align(Alignment.BottomStart))
        if (flipping) {
            FlipHalf(prev, true, w, h, Modifier.align(Alignment.TopStart).graphicsLayer { rotationX = topA.value; cameraDistance = px; transformOrigin = TransformOrigin(0.5f, 1f) })
            FlipHalf(cur, false, w, h, Modifier.align(Alignment.BottomStart).graphicsLayer { rotationX = botA.value; cameraDistance = px; transformOrigin = TransformOrigin(0.5f, 0f) })
        }
        Box(Modifier.align(Alignment.Center).fillMaxWidth().height(2.dp).background(Color.Black))
        Box(Modifier.align(Alignment.CenterStart).offset(x = (-1).dp).size(5.dp).background(Color.Black, CircleShape))
        Box(Modifier.align(Alignment.CenterEnd).offset(x = 1.dp).size(5.dp).background(Color.Black, CircleShape))
    }
}

@Composable
private fun FlipHalf(ch: Char, top: Boolean, w: Dp, h: Dp, mod: Modifier) {
    val r = w * 0.09f
    val shape = if (top) RoundedCornerShape(topStart = r, topEnd = r) else RoundedCornerShape(bottomStart = r, bottomEnd = r)
    val brush = if (top) Brush.verticalGradient(listOf(Color(0xFF2A2E36), Color(0xFF1C2026))) else Brush.verticalGradient(listOf(Color(0xFF1D2128), Color(0xFF121419)))
    val fs = with(LocalDensity.current) { (h * 0.88f).toSp() }
    val tm = androidx.compose.ui.text.rememberTextMeasurer()
    val lay = remember(ch, fs) { tm.measure(ch.toString(), TextStyle(fontFamily = Barlow, fontWeight = FontWeight.Bold, fontSize = fs, color = Color(0xFFF2F1EE), platformStyle = PlatformTextStyle(includeFontPadding = false))) }
    // Same placement as the website: line box = tile height, font size 0.88 of it, then lifted by 0.035 of the tile height.
    // Barlow Condensed has ascent 1.0 and descent 0.2, so the baseline sits at 0.852 - 0.035 of the tile.
    Box(mod.size(w, h / 2).clip(shape).background(brush).drawBehind {
        val full = size.height * 2f
        val x = (size.width - lay.size.width) / 2f
        val y = full * 0.817f - lay.firstBaseline - (if (top) 0f else size.height)
        drawText(lay, topLeft = Offset(x, y))
    })
}

/** hours, minutes, seconds as three flip pairs, with an AM / PM marker like the website. */
@Composable
fun FlipFace(hh: String, mm: String, ss: String, pm: Boolean?, w: Dp, balance: Boolean = true) {
    val h = w * 1.4f
    @Composable fun pair(s: String, label: String) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(w * 0.07f)) { FlipDigit(s[0], w, h); FlipDigit(s[1], w, h) }
            Text(label, style = sx(12f, color = T.Ink3, spacing = 0.2f))
        }
    }
    @Composable fun sep() {
        Column(Modifier.width(w * 0.3f).height(h), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(h * 0.16f, Alignment.CenterVertically)) {
            Box(Modifier.size(w * 0.085f).alpha(0.7f).background(T.Ink2, CircleShape)); Box(Modifier.size(w * 0.085f).alpha(0.7f).background(T.Ink2, CircleShape))
        }
    }
    val amw = w * 0.26f + 26.dp
    Row(verticalAlignment = Alignment.Top) {
        if (pm != null && balance) Box(Modifier.width(amw + w * 0.3f)) {}
        pair(hh, "Hours"); sep(); pair(mm, "Minutes"); sep(); pair(ss, "Seconds")
        if (pm != null) Column(Modifier.padding(start = w * 0.3f).width(amw).height(h), verticalArrangement = Arrangement.spacedBy(w * 0.16f, Alignment.CenterVertically)) {
            val fs = (w.value * 0.16f).coerceIn(12f, 20f)
            Text("AM", style = sx(fs, FontWeight.Bold, Syne, if (!pm) T.Ink else T.Ink3, 0.1f * fs), modifier = Modifier.alpha(if (!pm) 1f else 0.45f))
            Text("PM", style = sx(fs, FontWeight.Bold, Syne, if (pm) T.Ink else T.Ink3, 0.1f * fs), modifier = Modifier.alpha(if (pm) 1f else 0.45f))
        }
    }
}

/** Small count-up clock used inside full-screen / pills. */
@Composable
fun FlipClock(sec: Long) {
    val s = if (sec < 0) 0 else sec
    FlipFace("%02d".format(s / 3600), "%02d".format((s / 60) % 60), "%02d".format(s % 60), null, 40.dp)
}

/** The big score number, gradient-filled. */
@Composable
fun ScoreRing(score: Int, started: Boolean, size: Dp) {
    val p by animateFloatAsState(if (started) score.toFloat() else 0f, tween(900), label = "ring")
    GradText(p.roundToInt().toString(), size.value * 0.5f, FontWeight.ExtraBold)
}

/** A date written the way this phone's language writes it (the website does the same with toLocaleDateString). */
fun bestDate(skeleton: String, t: Long = System.currentTimeMillis()): String =
    java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), skeleton), java.util.Locale.getDefault()).format(java.util.Date(t))

/** The website's .block padding: clamp(18px, 2.8vw, 32px). */
@Composable
fun blockPad(): Dp = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * 0.028f).coerceIn(18f, 32f).dp

/** Height of the floating top bar (plus the status bar): screens scroll underneath it like the website's sticky bar. */
val LocalTopInset = androidx.compose.runtime.compositionLocalOf { 0.dp }

/** The floating top bar: flat dark glass with the edge line (the website's .topbar). It sits over the page, which scrolls beneath it. */
fun Modifier.topbarGlass(radius: Dp = 28.dp): Modifier {
    val sh = RoundedCornerShape(radius)
    return this.background(Color(0xDB08090D), sh).border(1.dp, T.Edge, sh)
}
