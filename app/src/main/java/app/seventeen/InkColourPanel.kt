package app.seventeen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/** where the last touch went down (window pixels), set by MainActivity */
object CpAnchor { var x = 0f; var y = 0f }

private fun hex2hsv(h: String): FloatArray { val n = try { android.graphics.Color.parseColor(h) } catch (e: Exception) { -1 }; val o = FloatArray(3); android.graphics.Color.colorToHSV(n, o); return o }
private fun hsvHex(h: Float, s: Float, v: Float): String = String.format("#%06X", android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)) and 0xFFFFFF)

/** The colour panel: opens right next to what was tapped (under a toolbar button, beside the selection menu). No OK button: every change applies at once; tapping outside closes it. */
@Composable
fun InkColourPicker(init: String, pal: List<String>, apply: (String) -> Unit, done: () -> Unit) {
    val st = remember { hex2hsv(init) }
    var h by remember { mutableStateOf(st[0]) }; var s by remember { mutableStateOf(st[1]) }; var v by remember { mutableStateOf(st[2]) }
    var hexTxt by remember { mutableStateOf(hsvHex(st[0], st[1], st[2])) }
    fun upd() { val c = hsvHex(h, s, v); hexTxt = c; apply(c.lowercase()) }
    val d = LocalDensity.current.density
    val W = 196.dp; val N = (196 * d).toInt()
    // drawn pixel for pixel at the screen's own resolution, with a blended edge: sharp and smooth
    val wheel = remember(N) {
        val px = IntArray(N * N); val c0 = N / 2f; val rw = N / 2f - 1.5f * d; val hsv = FloatArray(3)
        for (y in 0 until N) for (x in 0 until N) {
            val dx = x + .5f - c0; val dy = c0 - y - .5f; val rr = kotlin.math.hypot(dx, dy); val al = (rw - rr + .5f).coerceIn(0f, 1f)
            if (al > 0f) { hsv[0] = ((Math.toDegrees(kotlin.math.atan2(dy, dx).toDouble()) + 360) % 360).toFloat(); hsv[1] = kotlin.math.min(1f, rr / rw); hsv[2] = 1f; px[y * N + x] = android.graphics.Color.HSVToColor((al * 255).toInt(), hsv) }
        }
        android.graphics.Bitmap.createBitmap(px, N, N, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    val ax = CpAnchor.x; val ay = CpAnchor.y
    val pos = remember(ax, ay) { object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
            val pw = popupContentSize.width; val ph = popupContentSize.height; val m = (8 * d).toInt(); val g = (24 * d).toInt()
            var x: Int; var y: Int
            if (ay < 90 * d) { x = (ax - pw / 2f).toInt(); y = (ay + g).toInt() } // a toolbar button: just under it
            else { x = (ax + g).toInt(); y = (ay - 30 * d).toInt(); if (x + pw > windowSize.width - m) x = (ax - g - pw).toInt() } // beside it
            return IntOffset(x.coerceIn(m, kotlin.math.max(m, windowSize.width - pw - m)), y.coerceIn(m, kotlin.math.max(m, windowSize.height - ph - m)))
        }
    } }
    Popup(popupPositionProvider = pos, onDismissRequest = done, properties = PopupProperties(focusable = true)) {
        Row(Modifier.shadow(16.dp, RoundedCornerShape(16.dp)).background(Color(0xFF3A3A3C), RoundedCornerShape(16.dp)).border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(16.dp)).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                fun wp(o: Offset) { val c0 = N / 2f; val rw = c0 - 1.5f * d; val x = o.x - c0; val y = c0 - o.y; h = ((Math.toDegrees(kotlin.math.atan2(y, x).toDouble()) + 360) % 360).toFloat(); s = kotlin.math.min(1f, kotlin.math.hypot(x, y) / rw); if (v < .08f) v = 1f; upd() }
                Canvas(Modifier.size(W).pointerInput(Unit) { awaitEachGesture { val dn = awaitFirstDown(); dn.consume(); wp(dn.position); while (true) { val e = awaitPointerEvent(); val ch = e.changes.firstOrNull() ?: break; if (!ch.pressed) break; ch.consume(); wp(ch.position) } } }) {
                    drawImage(wheel, alpha = kotlin.math.max(.25f, v))
                    val c0 = size.width / 2f; val rw = c0 - 1.5f * d
                    val a = Math.toRadians(h.toDouble()); val rr = s * rw; val mx = c0 + (kotlin.math.cos(a) * rr).toFloat(); val my = c0 - (kotlin.math.sin(a) * rr).toFloat(); val k = 9 * d
                    drawCircle(Color.Black, k * .62f, Offset(mx, my), style = Stroke(1.4f * d))
                    drawLine(Color.Black, Offset(mx - k, my), Offset(mx + k, my), 1.4f * d); drawLine(Color.Black, Offset(mx, my - k), Offset(mx, my + k), 1.4f * d)
                }
                fun vp(x: Float, w: Float) { v = (x / w).coerceIn(0f, 1f); upd() }
                Canvas(Modifier.width(W).height(26.dp).pointerInput(Unit) { awaitEachGesture { val dn = awaitFirstDown(); dn.consume(); vp(dn.position.x, size.width.toFloat()); while (true) { val e = awaitPointerEvent(); val ch = e.changes.firstOrNull() ?: break; if (!ch.pressed) break; ch.consume(); vp(ch.position.x, size.width.toFloat()) } } }) {
                    val bh = 18 * d; val by = size.height - bh
                    drawRect(Brush.horizontalGradient(listOf(Color.Black, Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, 1f))))), Offset(0f, by), Size(size.width, bh))
                    val tx = (v * size.width).coerceIn(5 * d, size.width - 5 * d)
                    drawPath(Path().apply { moveTo(tx - 5 * d, 0f); lineTo(tx + 5 * d, 0f); lineTo(tx, by - d); close() }, Color(0xFF111111))
                }
                Row(Modifier.width(W), verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(hexTxt, { t -> hexTxt = t.take(7).uppercase(); val q = t.trim().removePrefix("#"); if (Regex("^[0-9a-fA-F]{6}$").matches(q)) { val o = hex2hsv("#" + q); h = o[0]; s = o[1]; v = o[2]; apply(("#" + q).lowercase()) } },
                        singleLine = true, textStyle = ix(15f, color = Color(0xFFCFCFCF)), cursorBrush = SolidColor(Color(0xFFCFCFCF)), modifier = Modifier.weight(1f))
                }
            }
            val cur = hsvHex(h, s, v)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                pal.chunked(2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { row.forEach { c ->
                    val on = c.equals(cur, true)
                    Box(Modifier.size(30.dp).then(if (on) Modifier.border(2.dp, Color.White, CircleShape).padding(4.dp) else Modifier).background(Color(InkDraw.col(c, android.graphics.Color.WHITE)), CircleShape).clickable { val o = hex2hsv(c); h = o[0]; s = o[1]; v = o[2]; upd() })
                } } }
            }
        }
    }
}
