package app.seventeen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Typing straight on the page, like Penly and the website: the text appears where you tapped or inside the area you dragged out.
 * Above the box: space, new line, backspace, align, keyboard on/off, close. The dots on the left move the box, the round handle on the corner makes it wider or narrower.
 * Tap outside the box (or press back) to finish.
 */
@Composable
fun InlineText(o: JSONObject, isNew: Boolean, view: InkView?, onDone: () -> Unit) {
    val v = view ?: return
    val dens = LocalDensity.current
    val kb = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var tv by remember(o) { mutableStateOf(TextFieldValue(o.optString("tx"), TextRange(o.optString("tx").length))) }
    var ox by remember(o) { mutableFloatStateOf(o.optDouble("x").toFloat()) }
    var oy by remember(o) { mutableFloatStateOf(o.optDouble("y").toFloat()) }
    var fw by remember(o) { mutableFloatStateOf(o.optDouble("fw", 0.0).toFloat()) }
    var al by remember(o) { mutableStateOf(o.optString("al")) }
    var sz by remember(o) { mutableStateOf(IntSize.Zero) }
    var done by remember(o) { mutableStateOf(false) }
    var kbOff by remember(o) { mutableStateOf(false) }
    v.viewRevS.intValue // the box follows the page when it is moved or zoomed
    val z = v.zoomNow(); val s = o.optDouble("s", 28.0).toFloat()
    val sx = v.scrX(ox); val sy = v.scrY(oy)
    LaunchedEffect(o) { v.beginEdit(o, true); focus.requestFocus(); kb?.show() }
    fun finish() {
        if (done) return; done = true
        o.put("x", ox.toDouble()); o.put("y", oy.toDouble())
        if (fw > 0f) o.put("fw", fw.toDouble()) else o.remove("fw")
        if (al == "c" || al == "r") o.put("al", al) else o.remove("al")
        v.beginEdit(o, false); v.commitText(o, tv.text, isNew); onDone()
    }
    fun put(ins: String) { val a = tv.selection.min; val b = tv.selection.max; tv = TextFieldValue(tv.text.replaceRange(a, b, ins), TextRange(a + ins.length)) }
    fun back() { val a = tv.selection.min; val b = tv.selection.max; if (a != b) put("") else if (a > 0) tv = TextFieldValue(tv.text.removeRange(a - 1, a), TextRange(a - 1)) }
    BackHandler { finish() }
    val col = try { Color(android.graphics.Color.parseColor(o.optString("c", "#ffffff"))) } catch (e: Exception) { Color.White }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { finish() } }) {
        Box(Modifier.offset { IntOffset(sx.roundToInt(), sy.roundToInt()) }.pointerInput(Unit) { detectTapGestures { } }) {
            // the bar above the box
            Row(Modifier.offset { IntOffset(0, -with(dens) { 46.dp.roundToPx() }) }.clip(RoundedCornerShape(10.dp)).background(Color(0xF022242C)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                @Composable fun B(t: String, label: String, f: () -> Unit) {
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).clickable { f(); focus.requestFocus() }, contentAlignment = Alignment.Center) { Text(t, style = ix(17f)) }
                }
                B("␣", "Space") { put(" ") }
                B("↵", "New line") { put("\n") }
                B("⌫", "Backspace") { back() }
                B("≡", "Align") { if (fw <= 0f) fw = max(160f, sz.width / z); al = when (al) { "c" -> "r"; "r" -> ""; else -> "c" } }
                B("⌨", "Keyboard") { kbOff = !kbOff; if (kbOff) kb?.hide() else kb?.show() }
                B("✕", "Close") { finish() }
            }
            // the box and its handles
            Box {
                BasicTextField(
                    value = tv, onValueChange = { tv = it },
                    textStyle = TextStyle(
                        color = col, fontSize = with(dens) { (s * z).toSp() }, lineHeight = with(dens) { (s * z * 1.3f).toSp() },
                        fontWeight = if (o.optInt("b") == 1) FontWeight.Bold else FontWeight.Normal, fontStyle = if (o.optInt("i") == 1) FontStyle.Italic else FontStyle.Normal,
                        textDecoration = if (o.optInt("u") == 1) TextDecoration.Underline else TextDecoration.None,
                        textAlign = if (fw > 0f && al == "c") TextAlign.Center else if (fw > 0f && al == "r") TextAlign.Right else TextAlign.Left,
                    ),
                    cursorBrush = SolidColor(InkAccent),
                    modifier = (if (fw > 0f) Modifier.width(with(dens) { (fw * z).toDp() }) else Modifier.widthIn(min = 48.dp))
                        .heightIn(min = with(dens) { (s * z * 1.3f).toDp() })
                        .border(1.5.dp, InkAccent).onSizeChanged { sz = it }.focusRequester(focus),
                )
                // move
                Box(Modifier.align(Alignment.TopStart).offset(x = (-28).dp).size(24.dp, 30.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xF022242C))
                    .pointerInput(Unit) { detectDragGestures { ch, d -> ch.consume(); val zz = v.zoomNow(); ox += d.x / zz; oy += d.y / zz } }, contentAlignment = Alignment.Center) { Text("⋮", style = ix(16f, FontWeight.Bold)) }
                // wider / narrower
                Box(Modifier.align(Alignment.BottomEnd).offset(10.dp, 10.dp).size(22.dp).clip(CircleShape).background(InkAccent).border(2.dp, Color.White, CircleShape)
                    .pointerInput(Unit) { detectDragGestures { ch, d -> ch.consume(); val zz = v.zoomNow(); if (fw <= 0f) fw = max(40f, sz.width / zz); fw = max(s * 2, fw + d.x / zz) } })
            }
        }
    }
}
