package app.seventeen

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.*

/** The calculator's maths: + − × ÷ ^ ! % ( ) and the usual functions. */
object CalcMath {
    var deg = true
    class Err : Exception()
    fun eval(src: String): Double {
        var s = src.replace("−", "-").replace("×", "*").replace("÷", "/").replace("π", "(" + Math.PI + ")").replace("√", "sqrt").replace(" ", "")
        var open = s.count { it == '(' } - s.count { it == ')' }; while (open-- > 0) s += ")"
        var i = 0
        fun peek() = if (i < s.length) s[i] else '\u0000'
        lateinit var expr: () -> Double
        fun num(): Double { val st = i; while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++; if (st == i) throw Err(); return s.substring(st, i).toDouble() }
        fun fn(name: String, x: Double): Double {
            val r = if (deg) x * PI / 180 else x
            return when (name) {
                "sin" -> sin(r); "cos" -> cos(r); "tan" -> tan(r)
                "asin" -> asin(x).let { if (deg) it * 180 / PI else it }; "acos" -> acos(x).let { if (deg) it * 180 / PI else it }; "atan" -> atan(x).let { if (deg) it * 180 / PI else it }
                "ln" -> ln(x); "log" -> log10(x); "sqrt" -> sqrt(x); "abs" -> abs(x); "exp" -> exp(x)
                else -> throw Err()
            }
        }
        fun primary(): Double {
            val c = peek()
            if (c == '(') { i++; val v = expr(); if (peek() == ')') i++; return v }
            if (c.isLetter()) {
                if (c == 'e' && !(i + 1 < s.length && s[i + 1].isLetter())) { i++; return E }
                val st = i; while (i < s.length && s[i].isLetter()) i++
                val name = s.substring(st, i); if (peek() != '(') throw Err(); i++; val v = expr(); if (peek() == ')') i++; return fn(name, v)
            }
            return num()
        }
        fun postfix(): Double {
            var v = primary()
            while (true) {
                if (peek() == '!') { i++; if (v < 0 || v != floor(v) || v > 170) throw Err(); var f = 1.0; for (k in 2..v.toInt()) f *= k; v = f }
                else if (peek() == '%') { i++; v /= 100 } else break
            }
            return v
        }
        fun unary(): Double { if (peek() == '-') { i++; return -unary() }; if (peek() == '+') { i++; return unary() }; return postfix() }
        fun pow(): Double { val b = unary(); if (peek() == '^') { i++; return b.pow(pow()) }; return b }
        fun term(): Double { var v = pow(); while (peek() == '*' || peek() == '/') { val o = s[i++]; val r = pow(); v = if (o == '*') v * r else v / r }; return v }
        expr = { var v = term(); while (peek() == '+' || peek() == '-') { val o = s[i++]; val r = term(); v = if (o == '+') v + r else v - r }; v }
        val v = expr(); if (i < s.length) throw Err()
        if (v.isNaN() || v.isInfinite()) throw Err()
        return v
    }
    fun fmt(v: Double): String {
        if (v == floor(v) && abs(v) < 1e15) return v.toLong().toString()
        var t = "%.10g".format(java.util.Locale.US, v); if (t.contains("e")) return t.replace("e+", "e")
        if (t.contains('.')) t = t.trimEnd('0').trimEnd('.'); return t
    }
}

private class CalcHist(val e: String, val r: String)

@Composable
fun InkCalculator(modifier: Modifier, onClose: () -> Unit) {
    var mode by remember { mutableStateOf("n") }
    // size: drag the corner handle to make the calculator bigger or smaller (kept for next time, like on the site)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("ink_calc", android.content.Context.MODE_PRIVATE) }
    var sc by remember { mutableFloatStateOf(prefs.getFloat("calcs", 1f).coerceIn(.8f, 2f)) }
    var boxW by remember { mutableFloatStateOf(1f) }
    // never bigger than the screen, so it cannot run off the edge
    val scrW = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp.toPx() }
    var ex by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    var prev by remember { mutableStateOf("") }
    var hv by remember { mutableStateOf(false) }
    var deg by remember { mutableStateOf(CalcMath.deg) }
    val hist = remember { mutableStateListOf<CalcHist>() }
    // accounting tape
    val tape = remember { mutableStateListOf<Pair<String, Double>>() }
    var acc by remember { mutableStateOf<Double?>(null) }; var entry by remember { mutableStateOf("") }; var aop by remember { mutableStateOf("") }; var gt by remember { mutableStateOf(0.0) }
    var tax by remember { mutableStateOf("") }; var err by remember { mutableStateOf(false) }

    fun refreshPrev() { prev = ""; if (!done && Regex("[+−×÷^!%(]").containsMatchIn(ex)) try { prev = "= " + CalcMath.fmt(CalcMath.eval(ex)).replace("-", "−") } catch (e: Exception) { } }
    fun press(k: String) {
        when (k) {
            "C" -> { ex = ""; done = false; prev = "" }
            "⌫" -> { ex = if (done) "" else ex.dropLast(1); done = false; refreshPrev() }
            "=" -> if (ex.isNotEmpty()) try { val v = CalcMath.eval(ex); val r = CalcMath.fmt(v).replace("-", "−"); hist.add(0, CalcHist(ex, r)); if (hist.size > 10) hist.removeLast(); ex = r; done = true; prev = "" } catch (e: Exception) { ex = "Error"; done = true; prev = "" }
            "±" -> { ex = if (ex.startsWith("−")) ex.drop(1) else if (ex.isNotEmpty()) "−$ex" else ex }
            "deg" -> { deg = !deg; CalcMath.deg = deg }
            else -> {
                if (ex == "Error") ex = ""
                val isOp = k in listOf("+", "−", "×", "÷", "^")
                if (done && !isOp && k != "%" && k != "!") ex = ""
                done = false
                ex += when (k) { "sin", "cos", "tan", "ln", "log", "√", "asin", "acos", "atan" -> "$k("; "x²" -> "^2"; else -> k }
                refreshPrev()
            }
        }
    }
    fun aEntryVal() = entry.toDoubleOrNull()
    fun aKey(k: String) {
        if (err && k != "C") return
        fun apply(): Unit { val e = aEntryVal(); if (e != null) { if (acc == null || aop == "") acc = e else try { acc = when (aop) { "+" -> acc!! + e; "−" -> acc!! - e; "×" -> acc!! * e; "÷" -> if (e == 0.0) throw CalcMath.Err() else acc!! / e; else -> e } } catch (x: Exception) { err = true } ; tape.add(Pair(if (aop == "") "+" else aop, e)); entry = "" } }
        when (k) {
            "C" -> { acc = null; entry = ""; aop = ""; err = false; tape.clear() }
            "⌫" -> entry = entry.dropLast(1)
            "±" -> entry = if (entry.startsWith("-")) entry.drop(1) else if (entry.isNotEmpty()) "-$entry" else entry
            "+", "−", "×", "÷" -> { apply(); aop = k }
            "=" -> { apply(); aop = ""; acc?.let { gt += it; tape.add(Pair("=", it)) } }
            "Tax+" -> { val b = if (aEntryVal() != null) aEntryVal()!! else acc; val t = tax.toDoubleOrNull() ?: 0.0; if (b != null) { acc = b * (1 + t / 100); entry = ""; tape.add(Pair("Tax+", acc!!)) } }
            "Tax−" -> { val b = if (aEntryVal() != null) aEntryVal()!! else acc; val t = tax.toDoubleOrNull() ?: 0.0; if (b != null) { acc = b / (1 + t / 100); entry = ""; tape.add(Pair("Tax−", acc!!)) } }
            "GT" -> { entry = ""; acc = gt; tape.add(Pair("GT", gt)) }
            else -> { if (k == "." && entry.contains(".")) return; if (entry.length < 15) entry += k }
        }
    }

    Box(modifier.graphicsLayer { scaleX = sc; scaleY = sc; transformOrigin = TransformOrigin(1f, 0f) }.onSizeChanged { boxW = it.width.toFloat().coerceAtLeast(1f) }) {
    Column(Modifier.widthIn(max = 340.dp).fillMaxWidth().background(Color(0xF5101116), RoundedCornerShape(22.dp)).border(1.dp, InkEdge, RoundedCornerShape(22.dp)).padding(12.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Calculator", style = ix(14f, FontWeight.Bold), modifier = Modifier.padding(end = 4.dp))
            for ((m, l) in listOf("s" to "Scientific", "a" to "Accounting")) Box(Modifier.clip(RoundedCornerShape(50)).background(if (mode == m) IT.acSoft else InkFill).clickable { mode = if (mode == m) "n" else m; hv = false }.padding(horizontal = 11.dp, vertical = 6.dp)) { Text(l, style = ix(12f, color = if (mode == m) IT.ink else IT.ink2)) }
            Box(Modifier.clip(RoundedCornerShape(50)).background(if (hv) IT.acSoft else InkFill).clickable { hv = !hv }.padding(horizontal = 11.dp, vertical = 6.dp)) { Text("History", style = ix(12f, color = if (hv) IT.ink else IT.ink2)) }
            Box(Modifier.size(28.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClose), contentAlignment = Alignment.Center) { InkIcon("x", 15.dp, IT.ink2) }
        }
        Spacer(Modifier.height(6.dp))
        if (hv && mode != "a") Column(Modifier.fillMaxWidth().heightIn(max = 190.dp).verticalScroll(rememberScrollState())) {
            if (hist.isEmpty()) Text("Your last 10 calculations will show here.", style = ix(12.5f, color = InkMuted), modifier = Modifier.padding(8.dp))
            hist.forEach { h -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { ex = h.r; done = true; hv = false }.padding(horizontal = 10.dp, vertical = 8.dp)) { Text(h.e, style = ix(13f, color = InkMuted), modifier = Modifier.weight(1f), maxLines = 1); Text(h.r, style = ix(13.5f, FontWeight.Bold)) } }
        }
        if (mode == "a") {
            Column(Modifier.fillMaxWidth().height(96.dp).background(IT.soft, RoundedCornerShape(10.dp)).padding(8.dp).verticalScroll(rememberScrollState(), reverseScrolling = true)) {
                if (tape.isEmpty()) Text("Your sums appear here, like a paper tape.", style = ix(12f, color = InkMuted))
                tape.takeLast(40).forEach { (o, v) -> Row(Modifier.fillMaxWidth()) { Text(if (o == "=") "Total" else o, style = ix(12f, color = InkMuted), modifier = Modifier.weight(1f)); Text(String.format(java.util.Locale.US, "%,.2f", v), style = ix(13f, FontWeight.SemiBold, Plex)) } }
            }
            Text(if (err) "Error" else if (entry.isNotEmpty()) entry else acc?.let { String.format(java.util.Locale.US, "%,.2f", it) } ?: "0", style = ix(30f, FontWeight.Medium, Plex), maxLines = 1, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) { Text("Tax %", style = ix(13f, color = InkMuted), modifier = Modifier.padding(end = 8.dp)); OutlinedTextField(tax, { tax = it.filter { c -> c.isDigit() || c == '.' }.take(6) }, singleLine = true, modifier = Modifier.width(90.dp)) }
        } else {
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = Alignment.End) {
                Text(prev, style = ix(12.5f, color = InkMuted), maxLines = 1)
                Text(ex.ifEmpty { "0" }, style = ix(if (ex.length > 12) 22f else 32f, FontWeight.Medium, Plex), maxLines = 1)
            }
        }
        val rows: List<List<String>> = if (mode == "a") listOf(listOf("C", "⌫", "Tax−", "Tax+"), listOf("7", "8", "9", "÷"), listOf("4", "5", "6", "×"), listOf("1", "2", "3", "−"), listOf("±", "0", ".", "+"), listOf("GT", "=", "", ""))
        else (if (mode == "s") listOf(listOf("sin", "cos", "tan", "deg"), listOf("ln", "log", "√", "^"), listOf("(", ")", "π", "e"), listOf("x²", "!", "asin", "acos")) else emptyList()) + listOf(listOf("C", "⌫", "%", "÷"), listOf("7", "8", "9", "×"), listOf("4", "5", "6", "−"), listOf("1", "2", "3", "+"), listOf("±", "0", ".", "="))
        for (r in rows) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (k in r) {
                if (k.isEmpty()) { Spacer(Modifier.weight(1f)); continue }
                val op = k in listOf("÷", "×", "−", "+", "Tax+", "Tax−"); val eq = k == "="; val red = k == "C" || k == "⌫"; val fnk = mode == "s" && r.firstOrNull()?.let { it in listOf("sin", "ln", "(", "x²") } == true
                val label = if (k == "deg") (if (deg) "DEG" else "RAD") else k
                Box(Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp)).background(if (eq) Color(0xFFB4BEFF) else if (op) Color(0xFF2E2A52) else InkFill).clickable { if (mode == "a") aKey(k) else press(k) }, contentAlignment = Alignment.Center) {
                    Text(label, style = ix(if (fnk) 13.5f else 16f, FontWeight.Medium, color = if (eq) IT.priInk else if (red) T.Danger else IT.ink))
                }
            }
        }
    }
    // resize handle (bottom-left corner, because the calculator sits at the top right): drag out to grow, in to shrink
    Box(Modifier.align(Alignment.BottomStart).size(30.dp).semantics { contentDescription = "Resize calculator" }
        .pointerInput(Unit) { detectDragGestures(onDragEnd = { prefs.edit().putFloat("calcs", sc).apply() }) { ch, d -> ch.consume(); sc = (sc + (-d.x + d.y) / 2f * sc / boxW).coerceIn(.8f, max(.8f, min(2f, (scrW - 24.dp.toPx()) / boxW))) } },
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(16.dp)) { val c = Color(0xFF8A8FA3); val w = 1.6.dp.toPx(); drawLine(c, androidx.compose.ui.geometry.Offset(0f, size.height * .35f), androidx.compose.ui.geometry.Offset(size.width * .65f, size.height), w); drawLine(c, androidx.compose.ui.geometry.Offset(0f, size.height * .7f), androidx.compose.ui.geometry.Offset(size.width * .3f, size.height), w) }
    }
    }
}
