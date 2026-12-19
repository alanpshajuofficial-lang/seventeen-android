package app.seventeen

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.EditText
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color as CColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A Word-style table: {t:"tb", x, y, w, h, s, c, hd, cw:[column widths], rh:[row heights], cl:[[cell text]]}. Same data as the website. */
object Tbl {
    /** cell padding follows the text size (8 at size 20) so the table scales as a whole */
    fun pad(o: JSONObject): Float = o.optDouble("s", 20.0).toFloat() * 0.4f
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f }
    private val fp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    fun cw(o: JSONObject): FloatArray { val a = o.optJSONArray("cw") ?: return FloatArray(0); return FloatArray(a.length()) { a.optDouble(it, 100.0).toFloat() } }
    fun rh(o: JSONObject): FloatArray { val a = o.optJSONArray("rh") ?: return FloatArray(0); return FloatArray(a.length()) { a.optDouble(it, 40.0).toFloat() } }
    fun cell(o: JSONObject, r: Int, c: Int): String = o.optJSONArray("cl")?.optJSONArray(r)?.optString(c, "") ?: ""
    fun rows(o: JSONObject): Int = o.optJSONArray("cl")?.length() ?: 0
    fun cols(o: JSONObject): Int = o.optJSONArray("cw")?.length() ?: 0
    fun setCell(o: JSONObject, r: Int, c: Int, t: String) { val cl = o.optJSONArray("cl") ?: return; val row = cl.optJSONArray(r) ?: return; row.put(c, t) }
    private fun font(o: JSONObject, r: Int, p: Paint) { p.textSize = o.optDouble("s", 20.0).toFloat(); p.typeface = if (o.optInt("hd") == 1 && r == 0) Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) else Typeface.SANS_SERIF }

    fun wrap(t: String, w: Float, p: Paint): List<String> {
        val out = ArrayList<String>()
        for (par in t.split('\n')) {
            var ln = ""
            fun put(x: String) { if (ln.isEmpty()) ln = x else if (p.measureText("$ln $x") <= w) ln = "$ln $x" else { out.add(ln); ln = x } }
            for (w0 in par.split(' ')) {
                var wd = w0
                while (wd.length > 1 && p.measureText(wd) > w) { var k = wd.length - 1; while (k > 1 && p.measureText(wd.substring(0, k)) > w) k--; put(wd.substring(0, k)); out.add(ln); ln = ""; wd = wd.substring(k) }
                put(wd)
            }
            out.add(ln)
        }
        return out
    }
    /** row heights from the text, then the whole size */
    fun layout(o: JSONObject) {
        val cw = cw(o); val R = rows(o); val s = o.optDouble("s", 20.0).toFloat(); val lh = s * 1.35f; val rh = JSONArray()
        for (r in 0 until R) { font(o, r, tp); var h = lh + pad(o) * 2; for (c in cw.indices) h = max(h, wrap(cell(o, r, c), cw[c] - pad(o) * 2, tp).size * lh + pad(o) * 2); val rm = o.optJSONArray("rm"); if (rm != null && rm.length() == R) h = max(h, rm.optDouble(r, 0.0).toFloat()); rh.put((h * 10).roundToInt() / 10.0) }
        o.put("rh", rh); o.put("w", (cw.sum() * 10).roundToInt() / 10.0); o.put("h", (rh(o).sum() * 10).roundToInt() / 10.0)
    }
    var skipO: JSONObject? = null; var skipR0 = -1; var skipC0 = -1
    fun draw(c: Canvas, o: JSONObject) {
        val skipR = if (o === skipO) skipR0 else -1; val skipC = if (o === skipO) skipC0 else -1
        val cw = cw(o); var rh = rh(o); val R = rows(o); if (cw.isEmpty() || R == 0) return
        if (rh.size != R) { layout(o); rh = rh(o) }
        val x0 = o.optDouble("x").toFloat(); val y0 = o.optDouble("y").toFloat(); val W = cw.sum(); val H = rh.sum(); val s = o.optDouble("s", 20.0).toFloat(); val lh = s * 1.35f
        val col = try { Color.parseColor(o.optString("c", "#111111")) } catch (e: Exception) { Color.parseColor("#111111") }
        lp.color = col; tp.color = col; lp.strokeWidth = max(0.6f, o.optDouble("s", 20.0).toFloat() * 0.075f)
        if (o.optInt("hd") == 1) { fp.color = col; fp.alpha = 36; c.drawRect(x0, y0, x0 + W, y0 + rh[0], fp) }
        var y = y0; for (r in 0..R) { c.drawLine(x0, y, x0 + W, y, lp); if (r < R) y += rh[r] }
        var x = x0; for (k in 0..cw.size) { c.drawLine(x, y0, x, y0 + H, lp); if (k < cw.size) x += cw[k] }
        y = y0
        for (r in 0 until R) {
            font(o, r, tp); tp.color = col; x = x0
            for (k in cw.indices) {
                if (!(r == skipR && k == skipC)) { val asc = -tp.fontMetrics.ascent; wrap(cell(o, r, k), cw[k] - pad(o) * 2, tp).forEachIndexed { i, l -> c.drawText(l, x + pad(o), y + pad(o) + i * lh + asc, tp) } }
                x += cw[k]
            }
            y += rh[r]
        }
    }
    fun hit(o: JSONObject, wx: Float, wy: Float): IntArray {
        val cw = cw(o); val rh = rh(o); var x = o.optDouble("x").toFloat(); var c = 0
        while (c < cw.size - 1 && wx > x + cw[c]) { x += cw[c]; c++ }
        var y = o.optDouble("y").toFloat(); var r = 0
        while (r < rh.size - 1 && wy > y + rh[r]) { y += rh[r]; r++ }
        return intArrayOf(r, c)
    }
    /** resize like a photo: widths, heights, text, padding and line width all change by the same amount */
    fun scale(o: JSONObject, f: Float) {
        if (rh(o).size != rows(o)) { layout(o) }
        val a = JSONArray(); cw(o).forEach { a.put((it * f).toDouble()) }; o.put("cw", a)
        val b = JSONArray(); rh(o).forEach { b.put((it * f).toDouble()) }; o.put("rh", b)
        o.optJSONArray("rm")?.let { m -> val n = JSONArray(); for (i in 0 until m.length()) n.put(m.optDouble(i, 0.0) * f); o.put("rm", n) }
        o.put("s", max(2.0, o.optDouble("s", 20.0) * f)); o.put("w", cw(o).sum().toDouble()); o.put("h", rh(o).sum().toDouble())
    }
    /** side handle: every column gets wider or narrower by the same amount (never under 30) */
    fun stretchW(o: JSONObject, sx: Float) { val c = cw(o); if (c.isEmpty()) return; val k = max(sx, 30f / c.min()); val a = JSONArray(); c.forEach { a.put((it * k).toDouble()) }; o.put("cw", a); layout(o) }
    /** top or bottom handle: every row gets taller or shorter by the same amount (never under its text) */
    fun stretchH(o: JSONObject, sy: Float) { if (rh(o).size != rows(o)) layout(o); val a = JSONArray(); rh(o).forEach { a.put((it * sy).toDouble()) }; o.put("rm", a); layout(o) }
    fun make(R: Int, C: Int, cwd: Float, s: Float, color: String): JSONObject {
        val o = JSONObject().put("t", "tb").put("id", InkRepo.newId()).put("q", System.currentTimeMillis()).put("x", 0.0).put("y", 0.0).put("w", 0.0).put("h", 0.0).put("s", s.toDouble()).put("c", color).put("hd", 1)
        val a = JSONArray(); repeat(C) { a.put(cwd.toDouble()) }; o.put("cw", a)
        val cl = JSONArray(); repeat(R) { val row = JSONArray(); repeat(C) { row.put("") }; cl.put(row) }; o.put("cl", cl); layout(o); return o
    }
    fun addRow(o: JSONObject, r: Int) { val row = JSONArray(); repeat(cols(o)) { row.put("") }; val cl = o.optJSONArray("cl") ?: return; val n = JSONArray(); for (i in 0 until cl.length()) { n.put(cl.get(i)); if (i == r) n.put(row) }; o.put("cl", n); o.optJSONArray("rm")?.let { m -> val q = JSONArray(); for (i in 0 until m.length()) { q.put(m.get(i)); if (i == r) q.put(0.0) }; o.put("rm", q) } }
    fun delRow(o: JSONObject, r: Int) { val cl = o.optJSONArray("cl") ?: return; val n = JSONArray(); for (i in 0 until cl.length()) if (i != r) n.put(cl.get(i)); o.put("cl", n); o.optJSONArray("rm")?.let { m -> val q = JSONArray(); for (i in 0 until m.length()) if (i != r) q.put(m.get(i)); o.put("rm", q) } }
    fun addCol(o: JSONObject, c: Int) {
        val w = cw(o); val a = JSONArray(); for (i in w.indices) { a.put(w[i].toDouble()); if (i == c) a.put(w[i].toDouble()) }; o.put("cw", a)
        val cl = o.optJSONArray("cl") ?: return; for (r in 0 until cl.length()) { val row = cl.optJSONArray(r) ?: continue; val n = JSONArray(); for (i in 0 until row.length()) { n.put(row.get(i)); if (i == c) n.put("") }; cl.put(r, n) }
    }
    fun delCol(o: JSONObject, c: Int) {
        val w = cw(o); val a = JSONArray(); for (i in w.indices) if (i != c) a.put(w[i].toDouble()); o.put("cw", a)
        val cl = o.optJSONArray("cl") ?: return; for (r in 0 until cl.length()) { val row = cl.optJSONArray(r) ?: continue; val n = JSONArray(); for (i in 0 until row.length()) if (i != c) n.put(row.get(i)); cl.put(r, n) }
    }
    fun setWidth(o: JSONObject, c: Int, f: Float) { val w = cw(o); w[c] = (w[c] * f).coerceIn(40f, 700f); val a = JSONArray(); w.forEach { a.put(it.toDouble()) }; o.put("cw", a) }
    /** one bar action on the cell cell[0], cell[1] (rows, columns, header, widths); the caller lays out and saves */
    fun act(o: JSONObject, k: String, cell: IntArray, pageW: Float) {
        val R = rows(o); val C = cols(o); if (R == 0 || C == 0) return; cell[0] = cell[0].coerceIn(0, R - 1); cell[1] = cell[1].coerceIn(0, C - 1); val r = cell[0]; val c = cell[1]
        when (k) {
            "row" -> { addRow(o, r); cell[0] = r + 1 }
            "col" -> { addCol(o, c); cell[1] = c + 1; fit(o, pageW, 24f) }
            "drow" -> if (R > 1) { delRow(o, r); cell[0] = min(r, R - 2) }
            "dcol" -> if (C > 1) { delCol(o, c); cell[1] = min(c, C - 2) }
            "hd" -> o.put("hd", if (o.optInt("hd") == 1) 0 else 1)
            "wide" -> { setWidth(o, c, 1.2f); fit(o, pageW, 24f) }
            "narrow" -> setWidth(o, c, 1f / 1.2f)
        }
    }
    /** keep the table inside the page width */
    fun fit(o: JSONObject, pageW: Float, mg: Float) {
        if (pageW <= 0f) return; val w = cw(o); val av = max(80f, pageW - mg - o.optDouble("x").toFloat()); val t = w.sum(); if (t <= av) return
        val a = JSONArray(); w.forEach { a.put(max(30f, Math.floor((it * av / t).toDouble()).toFloat()).toDouble()) }; o.put("cw", a)
    }
}

/** the table's bar: always on screen, at the top, while a table is selected or being typed in */
@Composable
fun TBar(withType: Boolean, onItem: (String) -> Unit) {
    val items = (if (withType) listOf("edit" to "Type") else emptyList()) + listOf("row" to "+ Row", "col" to "+ Col", "drow" to "− Row", "dcol" to "− Col", "hd" to "Header", "wide" to "Wider", "narrow" to "Narrower", "del" to "Delete", "done" to "Done")
    val st = rememberScrollState()
    Row(Modifier.widthIn(max = 600.dp).clip(RoundedCornerShape(12.dp)).background(CColor(0xF022242C)).horizontalScroll(st).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for ((k, n) in items) Box(Modifier.height(40.dp).clip(RoundedCornerShape(8.dp)).clickable { onItem(k) }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(n, style = ix(13f, color = if (k == "del") CColor(0xFFFF8A80) else CColor.White))
        }
    }
}

@Composable
private fun TableSelBar(o: JSONObject, v: InkView, ts: ToolState) {
    Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.TopCenter) {
        TBar(true) { k ->
            when (k) {
                "edit" -> ts.tbEdit = o
                "done" -> v.clearSelection()
                "del" -> v.removeObject(o)
                else -> { v.pushHist(); Tbl.act(o, k, ts.tbCell, v.pageWidth()); Tbl.layout(o); v.touchObj(o); v.onUpdated?.invoke(o) }
            }
        }
    }
}

/** "Insert table" (rows × columns) and the cell editor with its small bar (+ Row, + Column, − Row, − Column, Header, Wider, Narrower, Delete table, Done) */
@Composable
fun TableUi(ts: ToolState, v: InkView?) {
    val view = v ?: return
    if (ts.tbAsk) {
        var rows by remember { mutableStateOf(3) }; var cols by remember { mutableStateOf(3) }
        InkDialog({ ts.tbAsk = false }) {
            Text("Insert table", style = ix(19f, androidx.compose.ui.text.font.FontWeight.Bold, Syne)); Spacer(Modifier.height(12.dp))
            @Composable fun Step(label: String, n: Int, lo: Int, hi: Int, set: (Int) -> Unit) {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = ix(15f), modifier = Modifier.weight(1f))
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, IT.line, RoundedCornerShape(10.dp)).clickable { set((n - 1).coerceIn(lo, hi)) }, contentAlignment = Alignment.Center) { Text("−", style = ix(20f)) }
                    Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) { Text("$n", style = ix(17f, androidx.compose.ui.text.font.FontWeight.SemiBold)) }
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, IT.line, RoundedCornerShape(10.dp)).clickable { set((n + 1).coerceIn(lo, hi)) }, contentAlignment = Alignment.Center) { Text("+", style = ix(20f)) }
                }
            }
            Step("Rows", rows, 1, 30) { rows = it }; Step("Columns", cols, 1, 10) { cols = it }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                InkBtn("Cancel", onClick = { ts.tbAsk = false })
                InkBtn("Insert", true, { ts.tbAsk = false; view.insertTable(rows, cols) })
            }
        }
    }
    val o = ts.tbEdit
    if (o != null) { TableEditor(o, view, ts); return }
    view.viewRevS.intValue
    val st = if (ts.tool == "sel" && !view.readOnly) view.sel.singleOrNull()?.takeIf { it.optString("t") == "tb" } else null
    if (st != null) TableSelBar(st, view, ts)
}

@Composable
private fun TableEditor(o: JSONObject, v: InkView, ts: ToolState) {
    val dens = LocalDensity.current
    var cr by remember(o) { mutableStateOf(ts.tbCell[0].coerceIn(0, max(0, Tbl.rows(o) - 1))) }; var cc by remember(o) { mutableStateOf(ts.tbCell[1].coerceIn(0, max(0, Tbl.cols(o) - 1))) }
    var tick by remember(o) { mutableStateOf(0) }
    var et by remember(o) { mutableStateOf<EditText?>(null) }
    var done by remember(o) { mutableStateOf(false) }
    v.viewRevS.intValue; tick
    fun commit() { try { et?.let { Tbl.setCell(o, cr, cc, it.text.toString()) } } catch (e: Exception) { } }
    fun finish() { if (done) return; done = true; commit(); Tbl.layout(o); v.touchObj(o); ts.tbEdit = null; v.setTableEdit(null); v.touchObj(o); v.onUpdated?.invoke(o) }
    fun go(r: Int, c: Int) { commit(); Tbl.layout(o); cr = r; cc = c; et?.setText(Tbl.cell(o, r, c)); et?.setSelection(et?.text?.length ?: 0); v.touchObj(o); v.setTableEdit(intArrayOf(r, c)); tick++ }
    fun act(k: String) {
        commit(); v.pushHist()
        if (k == "del") { done = true; ts.tbEdit = null; v.setTableEdit(null); v.removeObject(o); return }
        val cell = intArrayOf(cr, cc); Tbl.act(o, k, cell, v.pageWidth()); cr = cell[0]; cc = cell[1]
        Tbl.layout(o); et?.setText(Tbl.cell(o, cr, cc)); et?.setSelection(et?.text?.length ?: 0); v.touchObj(o); v.setTableEdit(intArrayOf(cr, cc)); ts.tbCell[0] = cr; ts.tbCell[1] = cc; tick++
    }
    LaunchedEffect(o) { v.pushHist(); v.setTableEdit(intArrayOf(cr, cc)) }
    androidx.activity.compose.BackHandler { finish() }
    val z = v.zoomNow(); val cwA = Tbl.cw(o); val rhA = Tbl.rh(o)
    if (cwA.isEmpty() || rhA.isEmpty() || cr >= rhA.size || cc >= cwA.size) return
    var cx = 0f; for (k in 0 until cc) cx += cwA[k]; var cy = 0f; for (k in 0 until cr) cy += rhA[k]
    val ox = v.scrX(o.optDouble("x").toFloat() + cx); val oy = v.scrY(o.optDouble("y").toFloat() + cy)
    val s = o.optDouble("s", 20.0).toFloat()
    Box(Modifier.fillMaxSize().clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { finish() }) {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp).align(Alignment.TopCenter), contentAlignment = Alignment.TopCenter) { TBar(false) { k -> if (k == "done") finish() else act(k) } }
        // the cell being typed in
        key(cr, cc) {
            AndroidView(factory = { c ->
                EditText(c).apply {
                    background = null; includeFontPadding = false
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    isSingleLine = false; setHorizontallyScrolling(false); gravity = android.view.Gravity.TOP
                    try { setTextColor(Color.parseColor(o.optString("c", "#111111"))) } catch (e: Exception) { }
                    setText(Tbl.cell(o, cr, cc)); setSelection(text.length)
                    addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(a: CharSequence?, b: Int, c2: Int, d: Int) {}; override fun onTextChanged(a: CharSequence?, b: Int, c2: Int, d: Int) {}
                        override fun afterTextChanged(e: Editable?) { Tbl.setCell(o, cr, cc, e?.toString() ?: ""); Tbl.layout(o); v.touchObj(o); tick++ } })
                    setOnKeyListener { _, code, ev -> if (ev.action == android.view.KeyEvent.ACTION_DOWN && code == android.view.KeyEvent.KEYCODE_TAB) { val C = Tbl.cols(o); val R = Tbl.rows(o); var n = cr * C + cc + (if (ev.isShiftPressed) -1 else 1); if (n >= R * C) { Tbl.addRow(o, R - 1); Tbl.layout(o) }; n = max(0, n); go(n / C, n % C); true } else false }
                    et = this
                    post { requestFocus(); (c.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(this, 0) }
                }
            }, update = { e ->
                e.setTextSize(TypedValue.COMPLEX_UNIT_PX, s * z); val pz = (Tbl.pad(o) * z).roundToInt(); e.setPadding(pz, pz, pz, pz)
                e.typeface = if (o.optInt("hd") == 1 && cr == 0) Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) else Typeface.SANS_SERIF
                if (android.os.Build.VERSION.SDK_INT >= 28) e.lineHeight = (s * 1.35f * z).roundToInt().coerceAtLeast(1)
                v.dkLayer(e)
            }, modifier = Modifier.offset { IntOffset(ox.roundToInt(), oy.roundToInt()) }.size(with(dens) { (cwA[cc] * z).toDp() }, with(dens) { (rhA[cr] * z).toDp() }).border(2.dp, InkAccent))
        }
    }
}
