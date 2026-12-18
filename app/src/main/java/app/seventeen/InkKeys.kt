package app.seventeen

import android.content.Context
import android.view.KeyEvent
import android.widget.EditText
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import org.json.JSONObject

/** Lists in documents (the same plain-text markers as the website): "• " bullets, "◦ " inner bullets, "1. " numbers, "☐ " / "☑ " checklists. */
object Lst {
    private val LRE = Regex("^( *)(•|◦|☐|☑|\\d{1,3}\\.) ")
    class LI(val ind: Int, val k: Char, val len: Int, val n: Int, val mk: String)
    fun info(l: String): LI? {
        val m = LRE.find(l) ?: return null; val mk = m.groupValues[2]; val num = mk[0].isDigit()
        return LI(m.groupValues[1].length, if (num) 'n' else if (mk == "☐" || mk == "☑") 'c' else 'b', m.value.length, if (num) mk.dropLast(1).toIntOrNull() ?: 1 else 0, mk)
    }
    fun mk(k: Char, ind: Int, n: Int = 1): String = " ".repeat(ind) + (when (k) { 'b' -> if (ind >= 4) "◦" else "•"; 'c' -> "☐"; else -> "${maxOf(1, n)}." }) + " "
    fun renum(L: List<String>): List<String> {
        val cnt = HashMap<Int, Int>()
        return L.map { l ->
            val f = info(l)
            if (f == null) { if (l.isNotBlank()) cnt.clear(); l }
            else {
                cnt.keys.filter { it > f.ind }.forEach { cnt.remove(it) }
                if (f.k != 'n') { cnt.remove(f.ind); l } else { val n = (cnt[f.ind] ?: 0) + 1; cnt[f.ind] = n; " ".repeat(f.ind) + "$n. " + l.substring(f.len) }
            }
        }
    }
    private fun lineAt(s: String, c: Int): Triple<Int, Int, String> { val a = s.lastIndexOf('\n', c - 1) + 1; var b = s.indexOf('\n', c); if (b < 0) b = s.length; return Triple(a, b, s.substring(a, b)) }
    /** numbers in order again, with the caret kept in the same place of its line */
    fun relist(s: String, c: Int): Pair<String, Int> {
        val L = s.split('\n'); var li = L.size - 1; var col = 0; var p = 0
        for (i in L.indices) { if (c <= p + L[i].length) { li = i; col = c - p; break }; p += L[i].length + 1 }
        val R = renum(L); val f0 = info(L[li]); val f1 = info(R[li]); if (f0 != null && f1 != null && col >= f0.len) col += f1.len - f0.len
        var n = 0; for (i in 0 until li) n += R[i].length + 1
        return Pair(R.joinToString("\n"), n + col)
    }
    /** Enter was pressed at c (s is the text before the new line) */
    fun enter(s: String, c: Int): Pair<String, Int>? {
        val (a, _, l) = lineAt(s, c); val f = info(l) ?: return null
        val r: Pair<String, Int> = if (l.length == f.len) {
            if (f.ind > 0) { val m = mk(f.k, f.ind - 4); Pair(s.substring(0, a) + m + s.substring(a + f.len), a + m.length) } else Pair(s.substring(0, a) + s.substring(a + f.len), a)
        } else if (c >= a + f.len) { val ins = "\n" + mk(f.k, f.ind, f.n + 1); Pair(s.substring(0, c) + ins + s.substring(c), c + ins.length) } else return null
        return relist(r.first, r.second)
    }
    /** a space was typed at c-1: "- " "* " "[] " at the start of a line become a list */
    fun typedSpace(s: String, c: Int): Pair<String, Int>? {
        val (a, _, _) = lineAt(s, c); val m = Regex("^( *)(-|\\*|\\[ ?]) $").find(s.substring(a, c)) ?: return null
        val k = if (m.groupValues[2] == "-" || m.groupValues[2] == "*") 'b' else 'c'; val mm = mk(k, m.groupValues[1].length)
        return Pair(s.substring(0, a) + mm + s.substring(c), a + mm.length)
    }
    fun lineList(s: String, c: Int, k: Char): Pair<String, Int> {
        val (a, b, l) = lineAt(s, c); val f = info(l); val body = if (f != null) l.substring(f.len) else l; val ind = f?.ind ?: 0
        val nl = if (f != null && f.k == k) " ".repeat(ind) + body else mk(k, ind) + body
        return relist(s.substring(0, a) + nl + s.substring(b), maxOf(a, c + nl.length - l.length))
    }
    /** the lines touched by the selection c0..c1 (or just the caret's line) as a list of kind k, or plain again when they all already are */
    fun lineListSel(s: String, c0: Int, c1: Int, k: Char): Triple<String, Int, Int> {
        val lo = minOf(c0, c1); val hi = maxOf(c0, c1); val lastC = if (hi > lo && hi > 0 && s[hi - 1] == '\n') hi - 1 else hi
        val a = lineAt(s, lo).first; val b = lineAt(s, lastC).second
        val L = s.substring(a, b).split('\n'); val multi = L.size > 1
        val all = L.all { l -> if (multi && l.isBlank()) true else info(l)?.k == k }
        val nt = L.joinToString("\n") { l -> if (multi && l.isBlank()) l else { val f = info(l); val body = if (f != null) l.substring(f.len) else l; val ind = f?.ind ?: 0; if (all) " ".repeat(ind) + body else mk(k, ind) + body } }
        val s2 = s.substring(0, a) + nt + s.substring(b)
        if (!multi) { val r = relist(s2, maxOf(a, lo + nt.length - (b - a))); return Triple(r.first, r.second, r.second) }
        val r = relist(s2, a); val n0 = s2.substring(0, a).count { it == '\n' }; val R = r.first.split('\n')
        val seg = R.subList(minOf(n0, R.size), minOf(R.size, n0 + L.size)).joinToString("\n")
        return Triple(r.first, a, a + seg.length)
    }
    /** Backspace with the caret in or right after a marker: the marker goes (one level out first), or the line joins the one above */
    fun backspace(s: String, c: Int): Pair<String, Int>? {
        val (a, _, l) = lineAt(s, c); val f = info(l) ?: return null; val col = c - a; if (col > f.len) return null
        val r: Pair<String, Int> = if (col == 0 && a > 0) Pair(s.substring(0, a - 1) + s.substring(a + f.len), a - 1)
        else if (f.ind > 0 && col > 0) { val m = mk(f.k, f.ind - 4); Pair(s.substring(0, a) + m + s.substring(a + f.len), a + m.length) }
        else Pair(s.substring(0, a) + s.substring(a + f.len), a)
        return relist(r.first, r.second)
    }
    /** the soft keyboard's Backspace took the space after a marker (kind 1) or the line break above a list line (kind 2) */
    fun deleted(txt: String, at: Int, kind: Int): Pair<String, Int>? {
        if (at < 0 || at > txt.length) return null
        if (kind == 1) {
            val (a, _, l) = lineAt(txt, at); if (info(l) != null) return null
            val m = Regex("^( *)(•|◦|☐|☑|\\d{1,3}\\.)").find(l) ?: return null; if (at - a != m.value.length) return null
            val ind = m.groupValues[1].length; val k = when { m.groupValues[2][0].isDigit() -> 'n'; m.groupValues[2] == "☐" || m.groupValues[2] == "☑" -> 'c'; else -> 'b' }
            val r: Pair<String, Int> = if (ind > 0) { val mm = mk(k, ind - 4); Pair(txt.substring(0, a) + mm + txt.substring(a + m.value.length), a + mm.length) } else Pair(txt.substring(0, a) + txt.substring(a + m.value.length), a)
            return relist(r.first, r.second)
        }
        val m = Regex("^ *(•|◦|☐|☑|\\d{1,3}\\.) ").find(txt.substring(at)) ?: return null
        return relist(txt.removeRange(at, at + m.value.length), at)
    }
    fun tab(s: String, c: Int, out: Boolean): Pair<String, Int>? {
        val (a, b, l) = lineAt(s, c); val f = info(l) ?: return null
        val ind = if (out) maxOf(0, f.ind - 4) else minOf(16, f.ind + 4); val nl = mk(f.k, ind, f.n) + l.substring(f.len)
        return relist(s.substring(0, a) + nl + s.substring(b), maxOf(a, c + nl.length - l.length))
    }
    fun toggleBox(s: String, c: Int): String? {
        val (a, b, l) = lineAt(s, c); val f = info(l) ?: return null; if (f.k != 'c' || c - a > f.ind + 1) return null
        return s.substring(0, a) + " ".repeat(f.ind) + (if (f.mk == "☐") "☑" else "☐") + l.substring(f.ind + 1) + s.substring(b)
    }
    /** the whole text box as a list of kind k, or plain text (k = ' ') */
    fun boxList(tx: String, k: Char): String {
        if (tx.isBlank()) return if (k == ' ') tx else mk(k, 0)
        val L = tx.split('\n'); val all = L.all { it.isBlank() || info(it)?.k == k }
        return renum(L.map { l -> if (l.isBlank()) l else { val f = info(l); val body = if (f != null) l.substring(f.len) else l; val ind = f?.ind ?: 0; if (k != ' ' && !all) mk(k, ind) + body else " ".repeat(ind) + body } }).joinToString("\n")
    }

    // ---- the text box being typed in (an Android EditText)
    private var busy = false
    /** called from the box's text watcher; true when it changed the text (the watcher has then already run again) */
    fun watch(s: android.text.Editable?, lc: IntArray, e: EditText, on: Boolean): Boolean {
        if (busy || s == null || !on) return false
        val txt = s.toString(); val at = lc[0]; var r: Pair<String, Int>? = null
        if (lc[1] == 1) {
            if (at < 0 || at >= s.length) return false; val ch = s[at]
            r = when (ch) { ' ' -> typedSpace(txt, at + 1); '\n' -> enter(txt.removeRange(at, at + 1), at); else -> null }
        } else {
            if (lc[1] == 0 && lc[2] != 0) r = deleted(txt, at, lc[2])
            if (r == null && lc.size > 2) { val c = e.selectionStart.coerceIn(0, txt.length); if (Regex("(^|\\n) *\\d{1,3}\\. ").containsMatchIn(txt)) { val rr = relist(txt, c); if (rr.first != txt) r = rr } }
        }
        val res = r ?: return false
        lc[1] = 0; lc[2] = 0; busy = true
        try { s.replace(0, s.length, res.first) } finally { busy = false }
        try { e.setSelection(res.second.coerceIn(0, e.text.length)) } catch (x: Exception) { }
        return true
    }
    private fun apply(e: EditText, r: Pair<String, Int>?) { if (r == null) return; lastLc?.set(1, 0); e.setText(r.first); try { e.setSelection(r.second.coerceIn(0, e.text.length)) } catch (x: Exception) { } }
    private var lastLc: IntArray? = null
    fun bind(lc: IntArray) { lastLc = lc }
    /** Tab, Shift+Tab and the list shortcuts on a keyboard while typing */
    fun key(e: EditText, code: Int, ev: KeyEvent, on: Boolean): Boolean {
        if (!on || ev.action != KeyEvent.ACTION_DOWN) return false
        val s = e.text.toString(); val c = e.selectionStart.coerceIn(0, s.length)
        if (code == KeyEvent.KEYCODE_TAB) { val r = tab(s, c, ev.isShiftPressed) ?: return false; apply(e, r); return true }
        if (e.selectionStart == e.selectionEnd && !ev.isCtrlPressed && !ev.isAltPressed && !ev.isMetaPressed) {
            val (a, b, l) = lineAt(s, c); val f = info(l); val col = c - a
            when (code) {
                KeyEvent.KEYCODE_DEL -> if (f != null && col <= f.len) { apply(e, backspace(s, c)); return true }
                KeyEvent.KEYCODE_FORWARD_DEL -> if (c == b && b < s.length) { val nf = info(lineAt(s, b + 1).third); if (nf != null) { apply(e, relist(s.substring(0, b) + s.substring(b + 1 + nf.len), c)); return true } }
                KeyEvent.KEYCODE_MOVE_HOME -> if (!ev.isShiftPressed && f != null && col != f.len) { val ly = e.layout; if (ly == null || ly.getLineForOffset(c) == ly.getLineForOffset(a)) { e.setSelection(a + f.len); return true } }
                KeyEvent.KEYCODE_DPAD_LEFT -> if (!ev.isShiftPressed && f != null && col == f.len && a > 0) { e.setSelection(a - 1); return true }
            }
        }
        val kn = InkKeys.name(ev)
        // while typing, plain keys type; only Ctrl/Alt shortcuts (and the fixed Ctrl+Shift+8 / 7 / 9) make lists
        val a = when (kn) { "ctrl+shift+8" -> "bul"; "ctrl+shift+7" -> "num"; "ctrl+shift+9" -> "chk"; else -> if (kn.contains("ctrl+") || kn.contains("alt+")) InkKeys.find(kn) else null } ?: return false
        val k = when (a) { "bul" -> 'b'; "num" -> 'n'; "chk" -> 'c'; else -> return false }
        val t = lineListSel(s, e.selectionStart.coerceAtLeast(0).coerceAtMost(s.length), e.selectionEnd.coerceAtLeast(0).coerceAtMost(s.length), k); lastLc?.set(1, 0); e.setText(t.first); try { e.setSelection(t.second.coerceIn(0, e.text.length), t.third.coerceIn(0, e.text.length)) } catch (x: Exception) { }; return true
    }
    fun tapBox(e: EditText) {
        val s = e.text.toString(); val c = e.selectionStart; if (c < 0 || e.selectionEnd != c) return
        val (a, _, l) = lineAt(s, c); val f = info(l) ?: return; if (c - a >= f.len) return
        val r = toggleBox(s, c); if (r != null) apply(e, Pair(r, a + f.len)) else try { e.setSelection(a + f.len) } catch (x: Exception) { }
    }
}

/** Keyboard shortcuts (a keyboard on the tablet, or a Chromebook). Same keys and the same saved copy as the website: users/<uid>/ink_prefs/keys */
object InkKeys {
    val DEF = listOf(
        Triple("pen", "Pen", "p"), Triple("hl", "Highlighter", "h"), Triple("er", "Eraser", "e"), Triple("lz", "Laser", "l"), Triple("tx", "Text", "t"), Triple("sel", "Select", "v"),
        Triple("rect", "Rectangle", "r"), Triple("ell", "Circle", "o"), Triple("arw", "Arrow", "a"), Triple("xl", "Spreadsheet", "/s"), Triple("mm", "Mind map", "/m"), Triple("calc", "Calculator", "/c"),
        Triple("prev", "Previous page", "["), Triple("next", "Next page", "]"), Triple("bul", "Bullet list", "8"), Triple("num", "Numbered list", "7"), Triple("chk", "Checklist", "9"))
    val keys = HashMap<String, String>()
    private var app: Context? = null
    var onAction: ((String) -> Boolean)? = null
    var onToast: ((String) -> Unit)? = null
    private var slashAt = 0L
    var rec by mutableStateOf<String?>(null)
    var recSlash by mutableStateOf(false)
    var rev by mutableIntStateOf(0)
    private fun def() { DEF.forEach { keys[it.first] = it.third } }
    fun init(c: Context) {
        app = c.applicationContext; def()
        try { val j = JSONObject(c.getSharedPreferences("inkset", 0).getString("keys", "{}") ?: "{}"); j.keys().forEach { k -> keys[k] = j.optString(k) } } catch (e: Exception) { }
        cloudLoad()
    }
    private fun doc() = FirebaseAuth.getInstance().currentUser?.uid?.let { FirebaseFirestore.getInstance().collection("users").document(it).collection("ink_prefs").document("keys") }
    fun cloudLoad() {
        try { doc()?.get()?.addOnSuccessListener { s -> try { val j = JSONObject(s.getString("k") ?: return@addOnSuccessListener); def(); j.keys().forEach { k -> keys[k] = j.optString(k) }; saveLocal(); rev++ } catch (e: Exception) { } } } catch (e: Exception) { }
    }
    private fun json() = JSONObject().also { j -> keys.forEach { (k, v) -> j.put(k, v) } }
    private fun saveLocal() { app?.getSharedPreferences("inkset", 0)?.edit()?.putString("keys", json().toString())?.apply() }
    fun save() { saveLocal(); try { doc()?.set(mapOf("k" to json().toString(), "ts" to System.currentTimeMillis())) } catch (e: Exception) { }; rev++ }
    fun reset() { def(); save() }
    fun find(c: String): String? = if (c.isEmpty()) null else DEF.firstOrNull { keys[it.first] == c }?.first
    fun name(e: KeyEvent): String {
        val kc = e.keyCode
        val k = when {
            kc in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> ('a' + (kc - KeyEvent.KEYCODE_A)).toString()
            kc in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> ('0' + (kc - KeyEvent.KEYCODE_0)).toString()
            kc == KeyEvent.KEYCODE_SLASH -> "/"; kc == KeyEvent.KEYCODE_LEFT_BRACKET -> "["; kc == KeyEvent.KEYCODE_RIGHT_BRACKET -> "]"
            kc == KeyEvent.KEYCODE_ESCAPE -> "escape"; kc == KeyEvent.KEYCODE_DEL -> "backspace"; kc == KeyEvent.KEYCODE_FORWARD_DEL -> "delete"; kc == KeyEvent.KEYCODE_TAB -> "tab"
            else -> { val u = e.getUnicodeChar(0); if (u > 32) u.toChar().lowercase() else "" }
        }
        if (k.isEmpty()) return ""
        val m = e.isCtrlPressed || e.isMetaPressed
        return (if (m) "ctrl+" else "") + (if (e.isAltPressed) "alt+" else "") + (if (e.isShiftPressed && (m || (k.length == 1 && k[0].isLetterOrDigit()))) "shift+" else "") + k
    }
    fun pretty(s: String?): String = if (s.isNullOrEmpty()) "—" else if (s.startsWith("/")) "/ " + s.substring(1).uppercase() else s.split('+').joinToString("+") { p -> when (p) { "ctrl" -> "Ctrl"; "shift" -> "Shift"; "alt" -> "Alt"; else -> if (p.length == 1) p.uppercase() else p.replaceFirstChar { it.uppercase() } } }
    /** from MainActivity, for every key press that is not going into a text box */
    fun handle(e: KeyEvent): Boolean {
        if (e.action != KeyEvent.ACTION_DOWN) return rec != null
        val c = name(e)
        rec?.let { a ->
            if (c.isEmpty()) return true
            val v: String = when {
                c == "escape" -> { rec = null; recSlash = false; return true }
                c == "backspace" || c == "delete" -> ""
                recSlash -> { if (c.length != 1 || !c[0].isLetterOrDigit()) return true; recSlash = false; "/$c" }
                c == "/" -> { recSlash = true; return true }
                else -> c
            }
            if (v.isNotEmpty()) DEF.forEach { if (it.first != a && keys[it.first] == v) keys[it.first] = "" }
            keys[a] = v; rec = null; save(); return true
        }
        if (e.repeatCount > 0) return false
        val act = onAction ?: return false
        if (c.isEmpty()) return false
        val now = System.currentTimeMillis()
        if (slashAt > 0 && now - slashAt < 2000 && c.length == 1 && c[0].isLetterOrDigit()) { slashAt = 0; return find("/$c")?.let { act(it) } ?: false }
        slashAt = 0
        if (c == "/" && keys.values.any { it.startsWith("/") }) { slashAt = now; onToast?.invoke("/ then " + DEF.filter { (keys[it.first] ?: "").startsWith("/") }.joinToString(", ") { keys[it.first]!!.substring(1).uppercase() + " " + it.second.lowercase() }); return true }
        return find(c)?.let { act(it) } ?: false
    }
}

/** the six dots beside a text box in a document: tap for "turn into" (lists, headings), drag to move it up or down the lines */
@Composable
fun BlockGrip(o: JSONObject, v: InkView, ts: ToolState, et: () -> EditText?, oyGet: () -> Float, oySet: (Float) -> Unit, finish: (String?) -> Unit, modifier: Modifier) {
    var menu by remember { mutableStateOf(false) }
    fun list(k: Char) { val e = et() ?: return; val s2 = Lst.boxList(e.text.toString(), k); e.setText(s2); e.setSelection(s2.length) }
    Box(modifier.size(28.dp, 30.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xF022242C))
        .pointerInput(Unit) { detectTapGestures { menu = true } }
        .pointerInput(Unit) {
            var acc = 0f; var wl0 = 0.0; var y0 = 0f
            detectDragGestures(onDragStart = { acc = 0f; wl0 = o.optDouble("wl", 0.0); y0 = oyGet() }, onDragEnd = {
                try { val car = v.wlPushEdit(o); if (car.isNotEmpty()) v.onCarryText?.invoke(car) } catch (e: Exception) { }
            }) { ch, d ->
                ch.consume(); acc += d.y / v.zoomNow(); val g = o.optDouble("g", 0.0).toFloat(); val ph = v.page?.optDouble("h", 0.0)?.toFloat() ?: 0f
                if (o.has("wl") && g > 0f) { val k = Math.round(acc / g); var wl = wl0 + k * g; if (ph > 0f) wl = wl.coerceIn(g.toDouble(), (ph - g).toDouble()); o.put("wl", wl); InkDraw.wlFit(o); oySet(o.optDouble("y").toFloat()) }
                else oySet(maxOf(0f, y0 + acc))
            }
        }, contentAlignment = Alignment.Center) {
        InkIcon("grip", 16.dp, color = Color(0xFFC8C9CE))
        androidx.compose.material3.DropdownMenu(menu, { menu = false }, Modifier.background(IT.dlg)) {
            @Composable fun I(t: String, f: () -> Unit) = androidx.compose.material3.DropdownMenuItem(text = { Text(t, style = ix(15f)) }, onClick = { menu = false; f(); et()?.requestFocus() })
            I("Bullet list") { list('b') }
            I("Numbered list") { list('n') }
            I("Checklist") { list('c') }
            I("Heading 1") { ts.hdTap(1) }
            I("Heading 2") { ts.hdTap(2) }
            I("Heading 3") { ts.hdTap(3) }
            I("Normal text") { val h = o.optInt("hd"); if (h > 0) ts.hdTap(h); list(' ') }
            if (et()?.text?.isNotBlank() == true) I("Duplicate") {
                finish(null)
                try {
                    val c = JSONObject(o.toString()); c.put("id", InkRepo.newId()); c.put("q", System.currentTimeMillis())
                    val lh = c.optDouble("lh", 0.0)
                    if (c.has("wl") && lh > 0) { val n = if (c.optDouble("fw", 0.0) > 0) InkDraw.txRows(c).size else InkDraw.txLines(c).size; c.put("wl", c.optDouble("wl") + maxOf(1, n) * lh); InkDraw.wlFit(c) }
                    else c.put("y", c.optDouble("y") + c.optDouble("h", 20.0) + 8)
                    v.addObject(c); val car = v.wlPushEdit(c); if (car.isNotEmpty()) v.onCarryText?.invoke(car)
                } catch (e: Exception) { }
            }
            I("Delete") { finish("") }
        }
    }
}

/** Settings → Keyboard shortcuts */
@Composable
fun KeysSettings() {
    LaunchedEffect(Unit) { InkKeys.cloudLoad() }
    DisposableEffect(Unit) { onDispose { InkKeys.rec = null; InkKeys.recSlash = false } }
    InkKeys.rev
    Text("For a keyboard. Tap a key to change it, then press the new key. Start with / for a two-key shortcut (for example / then S). Press Backspace to clear one. While typing, Ctrl+Shift+8, 7 and 9 also make lists.", style = ix(12f, color = InkMuted))
    Spacer(Modifier.height(6.dp))
    for ((a, n, _) in InkKeys.DEF) {
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(n, style = ix(15f), modifier = Modifier.weight(1f))
            val on = InkKeys.rec == a
            Box(Modifier.widthIn(min = 96.dp).clip(RoundedCornerShape(50)).border(1.dp, if (on) InkAccent else IT.line, RoundedCornerShape(50)).clickable { InkKeys.recSlash = false; InkKeys.rec = if (on) null else a }.padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                Text(if (on) (if (InkKeys.recSlash) "/ then a letter…" else "Press a key…") else InkKeys.pretty(InkKeys.keys[a]), style = ix(14f))
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Box(Modifier.clip(RoundedCornerShape(50)).border(1.dp, IT.line, RoundedCornerShape(50)).clickable { InkKeys.rec = null; InkKeys.reset() }.padding(horizontal = 14.dp, vertical = 7.dp)) { Text("Reset to default", style = ix(14f)) }
    Spacer(Modifier.height(6.dp))
    Text("While typing in a document: \"- \" bullet, \"1. \" numbered list, \"[] \" checklist, \"/h1 \" \"/h2 \" \"/h3 \" headings. Enter continues the list, Enter on an empty item ends it. With a keyboard, Tab and Shift+Tab move an item in or out. Tap a checkbox to tick it.", style = ix(12f, color = InkMuted))
}
