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
import androidx.compose.ui.viewinterop.AndroidView
import android.graphics.Paint
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Typing straight on the page, like Penly and the website: the text appears where you tapped or inside the area you dragged out.
 * Above the box: space, new line, backspace, align, keyboard on/off, smaller / bigger text, close. The four-way arrow on the left moves the box, the round handle on the corner makes it wider or narrower.
 * Tap outside the box (or press back) to finish.
 */
@Composable
fun InlineText(o: JSONObject, isNew: Boolean, view: InkView?, ts: ToolState, onDone: () -> Unit) {
    val v = view ?: return
    val dens = LocalDensity.current
    val kb = LocalSoftwareKeyboardController.current
    var tv by remember(o) { mutableStateOf(o.optString("tx")) }
    /** Android's own text field, so the tablet's pen handwriting (Xiaomi, Samsung, Gboard) can write straight into the box */
    var et by remember(o) { mutableStateOf<EditText?>(null) }
    var ox by remember(o) { mutableFloatStateOf(o.optDouble("x").toFloat()) }
    var oy by remember(o) { mutableFloatStateOf(o.optDouble("y").toFloat()) }
    var fw by remember(o) { mutableFloatStateOf(o.optDouble("fw", 0.0).toFloat()) }
    var al by remember(o) { mutableStateOf(o.optString("al")) }
    var sz by remember(o) { mutableStateOf(IntSize.Zero) }
    var done by remember(o) { mutableStateOf(false) }
    var kbOff by remember(o) { mutableStateOf(false) }
    var sSz by remember(o) { mutableFloatStateOf(o.optDouble("s", 28.0).toFloat()) }
    // the top toolbar and the bar above the box both change the size through the tool state
    DisposableEffect(o) { ts.txEdG = if (o.has("wl")) o.optInt("g", 32) else 0; ts.txEdS = sSz; onDispose { ts.txEdS = 0f; ts.txEdG = 0 } }
    val tsE = ts.txEdS
    LaunchedEffect(tsE) { if (tsE > 0f && tsE != sSz) { sSz = tsE; o.put("s", tsE.toDouble()); if (o.has("wl")) { InkDraw.wlFit(o); oy = o.optDouble("y").toFloat() } } }
    // one row of text = one ruled gap when the text sits on the lines, otherwise 1.3 × the size
    val rowH = if (o.has("lh")) o.optDouble("lh").toFloat() else sSz * 1.3f
    v.viewRevS.intValue // the box follows the page when it is moved or zoomed
    val z = v.zoomNow(); val s = sSz
    val sx = v.scrX(ox); val sy = v.scrY(oy)
    LaunchedEffect(o) { v.beginEdit(o, true) }
    fun imm() = et?.context?.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    fun finish() {
        if (done) return; done = true
        o.put("x", ox.toDouble()); o.put("y", oy.toDouble()); o.put("s", sSz.toDouble())
        if (fw > 0f) o.put("fw", fw.toDouble()) else o.remove("fw")
        if (al == "c" || al == "r") o.put("al", al) else o.remove("al")
        imm()?.hideSoftInputFromWindow(et?.windowToken, 0); v.beginEdit(o, false); v.commitText(o, et?.text?.toString() ?: tv, isNew); onDone()
    }
    fun put(ins: String) { val e = et ?: return; val a = min(e.selectionStart, e.selectionEnd).coerceAtLeast(0); val b = max(e.selectionStart, e.selectionEnd).coerceAtLeast(0); e.text.replace(a, b, ins); e.setSelection(a + ins.length) }
    fun back() { val e = et ?: return; val a = min(e.selectionStart, e.selectionEnd); val b = max(e.selectionStart, e.selectionEnd); if (a != b) put("") else if (a > 0) e.text.delete(a - 1, a) }
    BackHandler { finish() }
    val col = try { Color(android.graphics.Color.parseColor(o.optString("c", "#ffffff"))) } catch (e: Exception) { Color.White }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { finish() } }) {
        Box(Modifier.offset { IntOffset(sx.roundToInt(), sy.roundToInt()) }.pointerInput(Unit) { detectTapGestures { } }) {
            // the bar above the box
            Row(Modifier.offset { IntOffset(0, -with(dens) { 46.dp.roundToPx() }) }.clip(RoundedCornerShape(10.dp)).background(Color(0xF022242C)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                @Composable fun B(t: String, label: String, f: () -> Unit) {
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).clickable { f(); et?.requestFocus() }, contentAlignment = Alignment.Center) { Text(t, style = ix(17f)) }
                }
                B("␣", "Space") { put(" ") }
                B("↵", "New line") { put("\n") }
                B("⌫", "Backspace") { back() }
                B("≡", "Align") { if (fw <= 0f) fw = max(160f, (et?.width ?: 0) / z); al = when (al) { "c" -> "r"; "r" -> ""; else -> "c" } }
                B("⌨", "Keyboard") { kbOff = !kbOff; et?.showSoftInputOnFocus = !kbOff; if (kbOff) imm()?.hideSoftInputFromWindow(et?.windowToken, 0) else imm()?.showSoftInput(et, 0) }
                B("A−", "Smaller text") { ts.txStep(false) }
                Box(Modifier.height(36.dp).widthIn(min = 26.dp), contentAlignment = Alignment.Center) { Text("${sSz.roundToInt()}", style = ix(14f, FontWeight.SemiBold)) }
                B("A+", "Bigger text") { ts.txStep(true) }
                B("✕", "Close") { finish() }
            }
            // the box and its handles
            Box {
                val colI = try { android.graphics.Color.parseColor(o.optString("c", "#ffffff")) } catch (e: Exception) { android.graphics.Color.WHITE }
                val pad = with(dens) { 40.dp.toPx() }
                AndroidView(factory = { c ->
                    EditText(c).apply {
                        background = null; setPadding(0, 0, 0, 0); includeFontPadding = false
                        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                        isSingleLine = false; setHorizontallyScrolling(false)
                        setTextColor(colI); setHintTextColor(colI)
                        typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, if (o.optInt("b") == 1 && o.optInt("i") == 1) android.graphics.Typeface.BOLD_ITALIC else if (o.optInt("b") == 1) android.graphics.Typeface.BOLD else if (o.optInt("i") == 1) android.graphics.Typeface.ITALIC else android.graphics.Typeface.NORMAL)
                        if (o.optInt("u") == 1) paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
                        setText(tv); setSelection(tv.length)
                        addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}; override fun afterTextChanged(s: Editable?) { tv = s?.toString() ?: "" } })
                        // pen handwriting goes into this box; writing a little outside its edges still counts
                        if (Build.VERSION.SDK_INT >= 33) setAutoHandwritingEnabled(true)
                        if (Build.VERSION.SDK_INT >= 34) setHandwritingBoundsOffsets(pad, pad, pad, pad)
                        et = this
                        post { requestFocus(); (c.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(this, 0) }
                    }
                }, update = { e ->
                    e.setTextSize(TypedValue.COMPLEX_UNIT_PX, s * z)
                    if (Build.VERSION.SDK_INT >= 28) e.lineHeight = (rowH * z).roundToInt().coerceAtLeast(1)
                    e.gravity = Gravity.TOP or (if (fw > 0f && al == "c") Gravity.CENTER_HORIZONTAL else if (fw > 0f && al == "r") Gravity.END else Gravity.START)
                    val lp = e.layoutParams ?: ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    val wpx = if (fw > 0f) (fw * z).roundToInt().coerceAtLeast(1) else ViewGroup.LayoutParams.WRAP_CONTENT
                    if (lp.width != wpx) { lp.width = wpx; e.layoutParams = lp }
                    e.minWidth = with(dens) { 48.dp.roundToPx() }; e.minHeight = (rowH * z).roundToInt()
                }, modifier = (if (fw > 0f) Modifier.width(with(dens) { (fw * z).toDp() }) else Modifier.widthIn(min = 48.dp))
                    .heightIn(min = with(dens) { (rowH * z).toDp() }).border(1.5.dp, InkAccent).onSizeChanged { sz = it })
                // move: the four-way arrow means "drag to move"
                Box(Modifier.align(Alignment.TopStart).offset(x = (-32).dp).size(28.dp, 30.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xF022242C))
                    .pointerInput(Unit) { detectDragGestures { ch, d -> ch.consume(); val zz = v.zoomNow(); ox += d.x / zz; oy += d.y / zz; if (o.has("wl")) o.put("wl", o.optDouble("wl") + d.y / zz) } }, contentAlignment = Alignment.Center) { InkIcon("move", 18.dp, Color.White) }
                // wider / narrower
                Box(Modifier.align(Alignment.BottomEnd).offset(10.dp, 10.dp).size(22.dp).clip(CircleShape).background(InkAccent).border(2.dp, Color.White, CircleShape)
                    .pointerInput(Unit) { detectDragGestures { ch, d -> ch.consume(); val zz = v.zoomNow(); if (fw <= 0f) fw = max(40f, (et?.width ?: sz.width) / zz); fw = max(s * 2, fw + d.x / zz) } })
            }
        }
    }
}
