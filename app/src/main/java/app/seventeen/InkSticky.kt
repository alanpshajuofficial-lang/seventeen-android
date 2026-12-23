package app.seventeen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Sticky note typed straight on the note, like the website: tap with the sticky tool and the note appears with the cursor in it.
 * Tap outside the note (or press back) to finish. Pen handwriting writes into it too.
 */
@Composable
fun InlineSticky(o: JSONObject, isNew: Boolean, view: InkView?, onDone: () -> Unit) {
    val v = view ?: return
    var et by remember(o) { mutableStateOf<EditText?>(null) }
    var done by remember(o) { mutableStateOf(false) }
    v.viewRevS.intValue // follows the page when it is moved or zoomed
    val z = v.zoomNow()
    val x = o.optDouble("x").toFloat(); val y = o.optDouble("y").toFloat()
    val w = o.optDouble("w", 200.0).toFloat(); val h = o.optDouble("h", 150.0).toFloat(); val s = o.optDouble("s", 18.0).toFloat()
    val sx = v.scrX(x); val sy = v.scrY(y)
    LaunchedEffect(o) { v.beginEdit(o, true) }
    LaunchedEffect(o) { var last = o.optString("tx"); while (!done) { kotlinx.coroutines.delay(900); val t = et?.text?.toString() ?: continue; if (done || t == last) continue; last = t; v.typing(o, t) } }
    fun finish() {
        if (done) return; done = true
        val e = et
        (e?.context?.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(e?.windowToken, 0)
        v.beginEdit(o, false); v.commitText(o, e?.text?.toString() ?: o.optString("tx"), isNew); onDone()
    }
    BackHandler { finish() }
    val fill = try { android.graphics.Color.parseColor(o.optString("f", "#dceeb1")) } catch (ex: Exception) { android.graphics.Color.parseColor("#dceeb1") }
    val ink = try { android.graphics.Color.parseColor(o.optString("c", "#1b1b1b")) } catch (ex: Exception) { android.graphics.Color.parseColor("#1b1b1b") }
    Box(Modifier.fillMaxSize().pointerInput(o) { detectTapGestures { finish() } }) {
        Box(Modifier.offset { IntOffset(sx.roundToInt(), sy.roundToInt()) }.pointerInput(o) { detectTapGestures { } }) {
            AndroidView(factory = { c ->
                EditText(c).apply {
                    includeFontPadding = false
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    isSingleLine = false; setHorizontallyScrolling(false); gravity = Gravity.TOP or Gravity.START
                    setTextColor(ink); setHintTextColor(ink)
                    typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, if (o.optInt("b") == 1 && o.optInt("i") == 1) android.graphics.Typeface.BOLD_ITALIC else if (o.optInt("b") == 1) android.graphics.Typeface.BOLD else if (o.optInt("i") == 1) android.graphics.Typeface.ITALIC else android.graphics.Typeface.NORMAL)
                    val t0 = o.optString("tx"); setText(t0); setSelection(t0.length)
                    if (Build.VERSION.SDK_INT >= 33) setAutoHandwritingEnabled(true)
                    if (Build.VERSION.SDK_INT >= 34) { val pd = 40f * resources.displayMetrics.density; setHandwritingBoundsOffsets(pd, pd, pd, pd) }
                    et = this
                    post { requestFocus(); (c.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(this, 0) }
                }
            }, update = { e ->
                // the note itself: same colour, corners and padding as the drawn sticky, so typing looks like the finished note
                e.background = GradientDrawable().apply { setColor(fill); cornerRadius = 10f * z }
                val p = (14f * z).roundToInt(); e.setPadding(p, p, p, p)
                e.setTextSize(TypedValue.COMPLEX_UNIT_PX, s * z)
                if (Build.VERSION.SDK_INT >= 28) e.lineHeight = (s * 1.35f * z).roundToInt().coerceAtLeast(1)
                val lp = e.layoutParams ?: ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                val wpx = (w * z).roundToInt().coerceAtLeast(1)
                if (lp.width != wpx) { lp.width = wpx; e.layoutParams = lp }
                e.minHeight = (h * z).roundToInt(); e.elevation = 6f
                v.dkLayer(e)
            })
        }
    }
}
