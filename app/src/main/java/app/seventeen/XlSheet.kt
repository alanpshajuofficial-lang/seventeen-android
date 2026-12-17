package app.seventeen

import android.content.Context
import android.graphics.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.content.res.ResourcesCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.IdentityHashMap
import kotlin.math.*

/** The Excel (spreadsheet) tool of Ink. Everything here follows the website's spreadsheet object: same sizes, colours, number formats, and behaviour. */
/** "Mouse wheel scrolls inside the sheet" (same button and same default, off, as the website); kept on the phone */
object XlWs { @Volatile var on = false; var persist: ((Boolean) -> Unit)? = null }
object XD { const val cw = 92f; const val rh = 28f; const val hw = 46f; const val hh = 26f; const val fs = 14f }
val NFS = linkedMapOf("g" to ("General" to "General"), "i" to ("Whole number" to "#,##0"), "n" to ("2 decimals" to "0.00"), "c" to ("1,000.00" to "#,##0.00"), "p" to ("Percent" to "0.00%"), "d" to ("Date" to "dd/mm/yyyy"))
val XCOL = listOf("#ffffff", "#fde68a", "#bbf7d0", "#bfdbfe", "#fbcfe8", "#fed7aa", "#ddd6fe", "#e5e7eb", "#fca5a5", "#86efac", "#93c5fd", "#c4b5fd", "#111827", "#dc2626", "#16a34a", "#2563eb")
val XFN = listOf("SUM(range)", "AVERAGE(range)", "MIN(range)", "MAX(range)", "COUNT(range)", "COUNTA(range)", "ROUND(number, digits)", "ABS(number)", "IF(test, if_true, if_false)", "IFERROR(value, if_error)", "AND(a, b)", "OR(a, b)", "SUMIF(range, criteria, [sum_range])", "SUMIFS(sum_range, criteria_range1, criteria1)", "COUNTIF(range, criteria)", "COUNTIFS(range1, criteria1)", "AVERAGEIF(range, criteria, [avg_range])", "SUMPRODUCT(array1, array2)", "VLOOKUP(value, table, col, [exact])", "HLOOKUP(value, table, row, [exact])", "XLOOKUP(value, look_range, return_range)", "INDEX(range, row, [col])", "MATCH(value, range, [type])", "CONCAT(a, b)", "TEXT(value, format)", "LEFT(text, n)", "RIGHT(text, n)", "MID(text, start, n)", "LEN(text)", "TODAY()", "DATE(y, m, d)", "MEDIAN(range)", "STDEV.S(range)", "POWER(x, y)", "SQRT(x)", "MOD(x, y)", "LARGE(range, k)", "SMALL(range, k)", "RANK(x, range)",
    "NPV(rate, cash flows…)  years 1, 2, 3…", "IRR(cash flows, [guess])  year 0 first", "MIRR(cash flows, finance_rate, reinvest_rate)", "XNPV(rate, cash flows, dates)", "XIRR(cash flows, dates)", "PMT(rate, nper, pv, [fv], [type])", "PV(rate, nper, pmt, [fv], [type])", "FV(rate, nper, pmt, [pv], [type])", "NPER(rate, pmt, pv, [fv], [type])", "RATE(nper, pmt, pv, [fv], [type])", "IPMT(rate, per, nper, pv)", "PPMT(rate, per, nper, pv)", "CUMIPMT(rate, nper, pv, start, end, type)", "CUMPRINC(rate, nper, pv, start, end, type)", "EFFECT(nominal, periods)", "NOMINAL(effective, periods)", "RRI(nper, pv, fv)  growth rate", "SLN(cost, salvage, life)", "SYD(cost, salvage, life, period)", "DB(cost, salvage, life, period)", "DDB(cost, salvage, life, period, [factor])", "NORM.S.DIST(z, TRUE)", "NORM.DIST(x, mean, sd, TRUE)", "NORM.S.INV(probability)", "NORM.INV(probability, mean, sd)", "CORREL(range1, range2)", "SLOPE(y_range, x_range)", "INTERCEPT(y_range, x_range)", "FORECAST(x, y_range, x_range)", "VAR.S(range)", "STDEV.P(range)")

data class XPos(val r: Int, val c: Int)
data class XSel(val r0: Int, val c0: Int, val r1: Int, val c1: Int)
class XHit(val k: String, val r: Int = 0, val c: Int = 0)
class XShow(val t: String, val n: Boolean = false, val e: Boolean = false, val c: Boolean = false)
class XIns(var s: Int, var e: Int, var a: XPos, var h: XPos? = null, var rc: XSel)
class XEdit(val r: Int, val c: Int, val typed: Boolean) { var ins: XIns? = null }
class XClip(val tsv: String, val cells: List<List<JSONObject?>>, val r0: Int, val c0: Int, var rg: XSel?, val oid: String, val cut: XSel?)

/** reading and changing the data of one spreadsheet object (the same JSON the website keeps) */
object XlO {
    fun cells(o: JSONObject): JSONObject { var c = o.optJSONObject("cells"); if (c == null) { c = JSONObject(); o.put("cells", c) }; return c }
    fun cw(o: JSONObject, c: Int): Float { val v = o.optJSONObject("cw")?.optDouble(c.toString(), 0.0) ?: 0.0; return if (v > 0) v.toFloat() else XD.cw }
    fun rh(o: JSONObject, r: Int): Float { val v = o.optJSONObject("rh")?.optDouble(r.toString(), 0.0) ?: 0.0; return if (v > 0) v.toFloat() else XD.rh }
    fun mg(o: JSONObject, r: Int, c: Int): IntArray? {
        val m = o.optJSONArray("mg") ?: return null
        for (i in 0 until m.length()) { val q = m.optJSONArray(i) ?: continue; if (r >= q.optInt(0) && r <= q.optInt(2) && c >= q.optInt(1) && c <= q.optInt(3)) return intArrayOf(q.optInt(0), q.optInt(1), q.optInt(2), q.optInt(3)) }
        return null
    }
    fun mgs(o: JSONObject): List<IntArray> { val m = o.optJSONArray("mg") ?: return emptyList(); val l = ArrayList<IntArray>(); for (i in 0 until m.length()) { val q = m.optJSONArray(i) ?: continue; l.add(intArrayOf(q.optInt(0), q.optInt(1), q.optInt(2), q.optInt(3))) }; return l }
    fun cell(o: JSONObject, r: Int, c: Int): JSONObject? = o.optJSONObject("cells")?.optJSONObject(XlEngine.keyOf(r, c))
    fun raw(o: JSONObject, r: Int, c: Int): String { val q = cell(o, r, c) ?: return ""; if (!q.has("v") || q.isNull("v")) return ""; val v = q.get("v"); return if (v is Double) XlEngine.jsNum(v) else v.toString() }
    fun setV(o: JSONObject, r: Int, c: Int, v: String) {
        val cs = cells(o); val k = XlEngine.keyOf(r, c); var q = cs.optJSONObject(k)
        if (v == "") { if (q != null) { q.remove("v"); if (q.length() == 0) cs.remove(k) }; return }
        if (q == null) { q = JSONObject(); cs.put(k, q) }; q.put("v", v)
    }
    fun setF(o: JSONObject, s: XSel, prop: String, v: Any?) {
        val cs = cells(o)
        for (r in s.r0..s.r1) for (c in s.c0..s.c1) {
            if (r >= XlEngine.MAXR || c >= XlEngine.MAXC) continue
            val k = XlEngine.keyOf(r, c); var q = cs.optJSONObject(k)
            val empty = v == null || v == 0 || v == "" || v == false
            if (q == null) { if (empty) continue; q = JSONObject(); cs.put(k, q) }
            if (empty) q.remove(prop) else q.put(prop, v)
            if (q.length() == 0) cs.remove(k)
        }
    }
    fun clear(o: JSONObject, s: XSel) { for (r in s.r0..s.r1) for (c in s.c0..s.c1) setV(o, r, c, "") }
    fun num(v: String): Double? { val t = v.trim(); return if (Regex("^[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?$").matches(t)) t.toDouble() else null }
    val fmtKeys = listOf("b", "fc", "tc", "al", "wr", "nf")
    fun copyFmt(o: JSONObject, from: JSONObject?, r: Int, c: Int) {
        if (from == null) return
        for (p in fmtKeys) if (from.has(p)) { val cs = cells(o); val k = XlEngine.keyOf(r, c); val q = cs.optJSONObject(k) ?: JSONObject().also { cs.put(k, it) }; q.put(p, from.get(p)) }
    }
    fun fill(o: JSONObject, s: XSel, dir: Char) {
        if (dir == 'd' && s.r1 == s.r0 || dir == 'r' && s.c1 == s.c0) return
        if (dir == 'd') {
            for (c in s.c0..s.c1) {
                setV(o, s.r0, c, raw(o, s.r0, c))
                for (r in s.r0 + 1..s.r1) {
                    val q = cell(o, s.r0, c)
                    setV(o, r, c, XlEngine.shiftF(raw(o, s.r0, c), r - s.r0, 0))
                    val t = cell(o, r, c)
                    if (q != null) copyFmt(o, q, r, c) else if (t != null) { for (p in fmtKeys) t.remove(p) }
                }
            }
        } else {
            for (r in s.r0..s.r1) for (c in s.c0 + 1..s.c1) {
                val q = cell(o, r, s.c0)
                setV(o, r, c, XlEngine.shiftF(raw(o, r, s.c0), 0, c - s.c0))
                if (q != null) copyFmt(o, q, r, c)
            }
        }
    }
    fun fillTo(o: JSONObject, src: XSel, tr1: Int, tc1: Int) {
        val h = src.r1 - src.r0 + 1; val w = src.c1 - src.c0 + 1
        fun ser(v: List<String>, n: Int): Boolean { val nums = v.map { num(it) }; return n >= 2 && nums.all { it != null } && nums.indices.all { i -> i == 0 || abs((nums[i]!! - nums[i - 1]!!) - (nums[1]!! - nums[0]!!)) < 1e-9 } }
        fun sv(a: Double, d: Double, k: Int) = XlEngine.jsNum(XlEngine.prec(a + d * k, 14))
        if (tr1 > src.r1) {
            for (c in src.c0..src.c1) {
                val vals = (src.r0..src.r1).map { raw(o, it, c) }; val nums = vals.map { num(it) }; val isSer = ser(vals, h)
                for (r in src.r1 + 1..tr1) {
                    val k = r - src.r0; val sr = src.r0 + (k % h)
                    val v = if (isSer) sv(nums[0]!!, nums[1]!! - nums[0]!!, k) else XlEngine.shiftF(raw(o, sr, c), r - sr, 0)
                    setV(o, r, c, v); copyFmt(o, cell(o, sr, c), r, c)
                }
            }
        } else if (tc1 > src.c1) {
            for (r in src.r0..src.r1) {
                val vals = (src.c0..src.c1).map { raw(o, r, it) }; val nums = vals.map { num(it) }; val isSer = ser(vals, w)
                for (c in src.c1 + 1..tc1) {
                    val k = c - src.c0; val sc2 = src.c0 + (k % w)
                    val v = if (isSer) sv(nums[0]!!, nums[1]!! - nums[0]!!, k) else XlEngine.shiftF(raw(o, r, sc2), 0, c - sc2)
                    setV(o, r, c, v); copyFmt(o, cell(o, r, sc2), r, c)
                }
            }
        }
    }
    fun norm(a: XPos, f: XPos, o: JSONObject?): XSel {
        var r0 = min(a.r, f.r); var r1 = max(a.r, f.r); var c0 = min(a.c, f.c); var c1 = max(a.c, f.c)
        val ms = if (o != null) mgs(o) else emptyList()
        if (ms.isNotEmpty()) { var ch = true; while (ch) { ch = false; for (m in ms) { if (m[0] <= r1 && m[2] >= r0 && m[1] <= c1 && m[3] >= c0) { if (m[0] < r0) { r0 = m[0]; ch = true }; if (m[2] > r1) { r1 = m[2]; ch = true }; if (m[1] < c0) { c0 = m[1]; ch = true }; if (m[3] > c1) { c1 = m[3]; ch = true } } } } }
        return XSel(r0, c0, r1, c1)
    }
    fun parseTSV(t0: String): List<List<String>> {
        val rows = ArrayList<List<String>>(); var row = ArrayList<String>(); val cur = StringBuilder(); var q = false; val t = t0.replace(Regex("\r\n?"), "\n"); var i = 0
        while (i < t.length) { val ch = t[i]
            if (q) { if (ch == '"') { if (i + 1 < t.length && t[i + 1] == '"') { cur.append('"'); i++ } else q = false } else cur.append(ch) }
            else if (ch == '"' && cur.isEmpty()) q = true
            else if (ch == '\t') { row.add(cur.toString()); cur.setLength(0) }
            else if (ch == '\n') { row.add(cur.toString()); rows.add(row); row = ArrayList(); cur.setLength(0) }
            else cur.append(ch)
            i++ }
        if (cur.isNotEmpty() || row.isNotEmpty()) { row.add(cur.toString()); rows.add(row) }
        return rows
    }
}

/** drawing a spreadsheet on the page (and the marks on top of it while it is open) */
object XlPaint {
    private var tfR: Typeface = Typeface.SANS_SERIF; private var tfB: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    fun init(ctx: Context) { try { ResourcesCompat.getFont(ctx, R.font.isans_400)?.let { tfR = it }; ResourcesCompat.getFont(ctx, R.font.isans_700)?.let { tfB = it } } catch (e: Exception) {} }
    private val ctxs = IdentityHashMap<JSONObject, XlCtx>()
    val scroll = HashMap<String, IntArray>()
    fun forget(o: JSONObject) { ctxs.remove(o) }
    fun scr(o: JSONObject): IntArray = scroll.getOrPut(o.optString("id")) { intArrayOf(0, 0) }   // [col, row]
    fun ctx(o: JSONObject): XlCtx = ctxs.getOrPut(o) {
        val m = HashMap<String, String>(); val cs = o.optJSONObject("cells")
        if (cs != null) { val it = cs.keys(); while (it.hasNext()) { val k = it.next(); val q = cs.optJSONObject(k) ?: continue; if (q.has("v") && !q.isNull("v")) m[k] = q.get("v").let { v -> if (v is Double) XlEngine.jsNum(v) else v.toString() } } }
        XlEngine.ctxOf(m)
    }
    private val P = Paint(Paint.ANTI_ALIAS_FLAG)
    private val S = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private fun paintFont(q: JSONObject?, size: Float = XD.fs) { P.typeface = if (q != null && q.optInt("b") == 1) tfB else tfR; P.textSize = size }
    fun measure(q: JSONObject?, t: String): Float { paintFont(q); return P.measureText(t) }
    private fun col(s: String): Int = try { Color.parseColor(s) } catch (e: Exception) { Color.BLACK }

    fun X(o: JSONObject, c: Int): Float { val s = scr(o)[0]; var x = XD.hw; if (c >= s) { for (k in s until c) x += XlO.cw(o, k) } else { for (k in c until s) x -= XlO.cw(o, k) }; return x }
    fun Y(o: JSONObject, r: Int): Float { val s = scr(o)[1]; var y = XD.hh; if (r >= s) { for (k in s until r) y += XlO.rh(o, k) } else { for (k in r until s) y -= XlO.rh(o, k) }; return y }
    class Col(val c: Int, val x: Float, val w: Float); class Row(val r: Int, val y: Float, val h: Float)
    fun lay(o: JSONObject): Pair<List<Col>, List<Row>> {
        val s = scr(o); val W = o.optDouble("w").toFloat(); val H = o.optDouble("h").toFloat()
        val cols = ArrayList<Col>(); var x = XD.hw; var c = s[0]; while (c < XlEngine.MAXC && x < W) { val w = XlO.cw(o, c); cols.add(Col(c, x, w)); x += w; c++ }
        val rows = ArrayList<Row>(); var y = XD.hh; var r = s[1]; while (r < XlEngine.MAXR && y < H) { val h = XlO.rh(o, r); rows.add(Row(r, y, h)); y += h; r++ }
        return cols to rows
    }
    fun rect(o: JSONObject, r0: Int, c0: Int, r1: Int, c1: Int): RectF { val x = X(o, c0); val y = Y(o, r0); var w = 0f; var h = 0f; for (c in c0..c1) w += XlO.cw(o, c); for (r in r0..r1) h += XlO.rh(o, r); return RectF(x, y, x + w, y + h) }

    fun show(o: JSONObject, ctx: XlCtx, r: Int, c: Int): XShow {
        val q = XlO.cell(o, r, c); val v = ctx.get(r, c)
        if (v == null) return XShow("")
        if (v is XlErr) return XShow(v.e, e = true)
        if (v is Double) { val f = q?.optString("nf")?.let { NFS[it]?.second } ?: "General"; return XShow(XlEngine.fmtNum(v, f), n = true) }
        if (v is Boolean) return XShow(if (v) "TRUE" else "FALSE", c = true)
        return XShow(v.toString())
    }
    fun wrap(q: JSONObject?, t: String, w: Float): List<String> {
        paintFont(q); val out = ArrayList<String>()
        for (para in t.split("\n")) {
            var line = ""
            for (word in para.split(" ")) {
                val test = if (line.isNotEmpty()) "$line $word" else word
                if (P.measureText(test) <= w || line.isEmpty()) {
                    if (P.measureText(test) > w && line.isEmpty()) { var part = ""; for (ch in word) { if (P.measureText(part + ch) > w && part.isNotEmpty()) { out.add(part); part = ch.toString() } else part += ch }; line = part } else line = test
                } else { out.add(line); line = word }
            }
            out.add(line)
        }
        return out
    }
    /** a row grows tall enough for its wrapped text */
    fun fit(o: JSONObject, r: Int) {
        var need = XD.rh; val ctx = ctx(o); val cols = HashSet<Int>()
        val cs = o.optJSONObject("cells")
        if (cs != null) { val it = cs.keys(); while (it.hasNext()) { val k = it.next(); val m = Regex("^([A-Z]+)(\\d+)$").find(k); if (m != null && m.groupValues[2].toInt() - 1 == r) cols.add(XlEngine.colN(m.groupValues[1])) } }
        for (c in cols) {
            val q = XlO.cell(o, r, c); if (q == null || q.optInt("wr") != 1) continue
            val s = show(o, ctx, r, c); if (s.t.isEmpty()) continue
            val mg = XlO.mg(o, r, c); var w = 0f; for (k in c..(mg?.get(3) ?: c)) w += XlO.cw(o, k)
            need = max(need, wrap(q, s.t, w - 12).size * (XD.fs + 4) + 10)
        }
        if (need > XD.rh) { var d = o.optJSONObject("rh"); if (d == null) { d = JSONObject(); o.put("rh", d) }; d.put(r.toString(), need.roundToInt()) } else o.optJSONObject("rh")?.remove(r.toString())
    }

    private fun cellPaint(g: Canvas, o: JSONObject, ctx: XlCtx, r: Int, c: Int, x: Float, y: Float, w: Float, h: Float, mg: IntArray?, ph: Int) {
        val q = XlO.cell(o, r, c); val s = show(o, ctx, r, c); val bg = q?.optString("fc")?.takeIf { it.isNotEmpty() } ?: "#ffffff"
        if (ph != 2) { P.style = Paint.Style.FILL; P.color = col(bg); g.drawRect(x, y, x + w, y + h, P) }
        if (ph == 1 || s.t.isEmpty()) return
        g.save()
        val al = q?.optString("al")?.takeIf { it.isNotEmpty() } ?: if (s.n || s.c) "r" else "l"; val pad = 6f; val wr = q?.optInt("wr") == 1 && !s.n
        var eL = 0f; var eR = 0f
        // long text runs on over the empty cells beside it (right-aligned runs left, centred runs both ways), like Excel
        if (!wr && !s.n) {
            paintFont(q); val tw = P.measureText(s.t) + pad * 2; val c0 = mg?.get(1) ?: c; val c1 = mg?.get(3) ?: c
            if (tw > w) {
                val need = tw - w; fun free(k: Int) = k >= 0 && k < XlEngine.MAXC && XlO.raw(o, r, k) == "" && XlO.mg(o, r, k) == null
                val goR = al != "r"; val goL = al != "l"; val needR = if (goR) (if (goL) need / 2 else need) else 0f; val needL = if (goL) (if (goR) need / 2 else need) else 0f
                if (goR) { var k = c1 + 1; while (eR < needR && free(k) && x + w + eR < o.optDouble("w").toFloat() + XD.hw + 4000) { eR += XlO.cw(o, k); k++ } }
                if (goL) { var k = c0 - 1; while (eL < needL && free(k)) { eL += XlO.cw(o, k); k-- } }
            }
        }
        val cx = max(x - eL, XD.hw); val cw = x + w + eR - cx
        if (eL > 0 || eR > 0) { P.style = Paint.Style.FILL; P.color = col(bg); g.drawRect(cx, y + 1, cx + cw, y + h, P) }
        g.clipRect(cx + 1, y + 1, cx + 1 + max(0f, cw - 2), y + h - 1)
        paintFont(q); P.style = Paint.Style.FILL; P.color = if (s.e) Color.parseColor("#c0392b") else col(q?.optString("tc")?.takeIf { it.isNotEmpty() } ?: "#111827"); P.textAlign = Paint.Align.LEFT
        val fm = P.fontMetrics
        if (wr) {
            val L = wrap(q, s.t, w - pad * 2); val lh = XD.fs + 4
            L.forEachIndexed { i, ln -> val tw = P.measureText(ln); g.drawText(ln, if (al == "c") x + (w - tw) / 2 else if (al == "r") x + w - pad - tw else x + pad, y + 4 + i * lh - fm.ascent, P) }
        } else {
            var t = s.t
            if (s.n && P.measureText(t) > w - pad) t = "#".repeat(max(1, floor((w - pad * 2) / 8).toInt()))
            val tw = P.measureText(t); val base = y + h / 2 + .5f - (fm.ascent + fm.descent) / 2
            g.drawText(t, if (al == "c") x + (w - tw) / 2 else if (al == "r") x + w - pad - tw else x + pad, base, P)
        }
        g.restore()
    }

    fun draw(g: Canvas, o: JSONObject) {
        val ctx = ctx(o); val (cols, rows) = lay(o); val W = o.optDouble("w").toFloat(); val H = o.optDouble("h").toFloat()
        g.save()
        g.translate(o.optDouble("x").toFloat(), o.optDouble("y").toFloat())
        g.clipRect(0f, 0f, W, H)
        P.style = Paint.Style.FILL; P.color = Color.WHITE; g.drawRect(0f, 0f, W, H, P)
        val lc = Color.parseColor("#d4d7dd")
        for (rw in rows) for (cl in cols) { if (XlO.mg(o, rw.r, cl.c) != null) continue; cellPaint(g, o, ctx, rw.r, cl.c, cl.x, rw.y, cl.w, rw.h, null, 1) }
        S.color = lc; S.strokeWidth = 1f; S.strokeCap = Paint.Cap.BUTT
        val gp = Path()
        for (cl in cols) { gp.moveTo(Math.round(cl.x) + .5f, XD.hh); gp.lineTo(Math.round(cl.x) + .5f, H) }
        for (rw in rows) { gp.moveTo(XD.hw, Math.round(rw.y) + .5f); gp.lineTo(W, Math.round(rw.y) + .5f) }
        cols.lastOrNull()?.let { val x = Math.round(it.x + it.w) + .5f; gp.moveTo(x, XD.hh); gp.lineTo(x, H) }
        rows.lastOrNull()?.let { val y = Math.round(it.y + it.h) + .5f; gp.moveTo(XD.hw, y); gp.lineTo(W, y) }
        g.drawPath(gp, S)
        for (rw in rows) for (cl in cols) { if (XlO.mg(o, rw.r, cl.c) != null) continue; cellPaint(g, o, ctx, rw.r, cl.c, cl.x, rw.y, cl.w, rw.h, null, 2) }
        // merged cells are painted last, each over the grid lines
        for (m in XlO.mgs(o)) {
            val rc = rect(o, m[0], m[1], m[2], m[3]); if (rc.right < XD.hw || rc.bottom < XD.hh || rc.left > W || rc.top > H) continue
            g.save(); g.clipRect(XD.hw, XD.hh, W, H); cellPaint(g, o, ctx, m[0], m[1], rc.left, rc.top, rc.width(), rc.height(), m, 0)
            S.color = lc; S.strokeWidth = 1f; g.drawRect(Math.round(rc.left) + .5f, Math.round(rc.top) + .5f, Math.round(rc.left) + .5f + Math.round(rc.width()), Math.round(rc.top) + .5f + Math.round(rc.height()), S); g.restore()
        }
        // headers
        P.style = Paint.Style.FILL; P.color = Color.parseColor("#eef0f3"); g.drawRect(0f, 0f, W, XD.hh, P); g.drawRect(0f, 0f, XD.hw, H, P)
        S.color = Color.parseColor("#c9cdd4"); S.strokeWidth = 1f
        val hp = Path(); hp.moveTo(0f, XD.hh + .5f); hp.lineTo(W, XD.hh + .5f); hp.moveTo(XD.hw + .5f, 0f); hp.lineTo(XD.hw + .5f, H)
        for (cl in cols) { hp.moveTo(Math.round(cl.x + cl.w) + .5f, 0f); hp.lineTo(Math.round(cl.x + cl.w) + .5f, XD.hh) }
        for (rw in rows) { hp.moveTo(0f, Math.round(rw.y + rw.h) + .5f); hp.lineTo(XD.hw, Math.round(rw.y + rw.h) + .5f) }
        g.drawPath(hp, S)
        P.color = Color.parseColor("#4b5563"); P.typeface = Typeface.create(tfR, Typeface.BOLD); P.textSize = 12f; P.textAlign = Paint.Align.CENTER
        val fm = P.fontMetrics; val off = -(fm.ascent + fm.descent) / 2 + .5f
        for (cl in cols) g.drawText(XlEngine.colL(cl.c), cl.x + cl.w / 2, XD.hh / 2 + off, P)
        for (rw in rows) g.drawText((rw.r + 1).toString(), XD.hw / 2, rw.y + rw.h / 2 + off, P)
        P.textAlign = Paint.Align.LEFT
        S.color = Color.parseColor("#9ca3af"); S.strokeWidth = 1.4f; S.strokeCap = Paint.Cap.ROUND
        for ((dx, dy) in listOf(-3 to -3, 0 to -3, 3 to -3, -3 to 0, 0 to 0, 3 to 0)) g.drawLine(XD.hw / 2 + dx - .4f, XD.hh / 2 + dy + 3, XD.hw / 2 + dx + .4f, XD.hh / 2 + dy + 3, S)
        S.strokeCap = Paint.Cap.BUTT; S.color = Color.parseColor("#9aa1ab"); S.strokeWidth = 1.5f; g.drawRect(.75f, .75f, W - .75f, H - .75f, S)
        P.style = Paint.Style.FILL; P.color = Color.parseColor("#9aa1ab"); val tp = Path(); tp.moveTo(W - 3, H - 3); tp.lineTo(W - 3, H - 13); tp.lineTo(W - 13, H - 3); tp.close(); g.drawPath(tp, P)
        g.restore()
    }

    /** selection and editing marks: only while the sheet is open, never exported */
    fun over(g: Canvas, st: XlState, z: Float, acc: Int) {
        val o = st.o; val s = st.sel(); val x0 = o.optDouble("x").toFloat(); val y0 = o.optDouble("y").toFloat(); val W = o.optDouble("w").toFloat(); val H = o.optDouble("h").toFloat()
        g.save(); g.clipRect(x0, y0, x0 + W, y0 + H); g.translate(x0, y0)
        val rc = rect(o, s.r0, s.c0, s.r1, s.c1); val ax = st.a
        g.save(); g.clipRect(XD.hw, XD.hh, W, H)
        P.style = Paint.Style.FILL; P.color = acc; P.alpha = 33; g.drawRect(rc, P); P.alpha = 255
        S.style = Paint.Style.STROKE; S.color = acc; S.strokeWidth = 2 / z; g.drawRect(rc, S)
        val am = XlO.mg(o, ax.r, ax.c); val ar = if (am != null) rect(o, am[0], am[1], am[2], am[3]) else rect(o, ax.r, ax.c, ax.r, ax.c)
        S.strokeWidth = 3 / z; g.drawRect(ar, S)
        val hs = 7 / z; P.color = acc; P.alpha = 255; g.drawRect(rc.right - hs / 2, rc.bottom - hs / 2, rc.right + hs / 2, rc.bottom + hs / 2, P)
        S.color = Color.WHITE; S.strokeWidth = 1.2f / z; g.drawRect(rc.right - hs / 2, rc.bottom - hs / 2, rc.right + hs / 2, rc.bottom + hs / 2, S)
        g.restore()
        val K = st.clip
        if (K?.rg != null && K.oid == o.optString("id")) {
            val q = K.rg!!; val cr = rect(o, q.r0, q.c0, q.r1, q.c1)
            g.save(); g.clipRect(XD.hw, XD.hh, W, H); S.strokeWidth = 2.2f / z; S.color = Color.WHITE; g.drawRect(cr.left + 1 / z, cr.top + 1 / z, cr.right - 1 / z, cr.bottom - 1 / z, S)
            S.color = if (K.cut != null) Color.parseColor("#e11d48") else Color.parseColor("#16a34a"); S.pathEffect = DashPathEffect(floatArrayOf(7 / z, 5 / z), 0f); g.drawRect(cr.left + 1 / z, cr.top + 1 / z, cr.right - 1 / z, cr.bottom - 1 / z, S); S.pathEffect = null; g.restore()
        }
        P.color = acc; P.alpha = 46
        for (c in s.c0..s.c1) { val x = X(o, c); g.drawRect(x, 0f, x + XlO.cw(o, c), XD.hh, P) }
        for (r in s.r0..s.r1) { val y = Y(o, r); g.drawRect(0f, y, XD.hw, y + XlO.rh(o, r), P) }
        P.alpha = 255
        val ins = st.ed?.ins
        if (ins != null) { g.save(); g.clipRect(XD.hw, XD.hh, W, H); val r2 = rect(o, ins.rc.r0, ins.rc.c0, ins.rc.r1, ins.rc.c1); S.color = Color.parseColor("#e11d48"); S.strokeWidth = 2 / z; S.pathEffect = DashPathEffect(floatArrayOf(5 / z, 3 / z), 0f); g.drawRect(r2, S); S.pathEffect = null; g.restore() }
        S.color = acc; S.strokeWidth = 2.5f / z; g.drawRect(1.2f / z, 1.2f / z, W - 1.2f / z, H - 1.2f / z, S)
        g.restore()
    }
}

interface XlHost {
    fun snap(); fun changed(o: JSONObject); fun redraw(); fun dirtyCache(); fun toast(s: String)
    fun pageW(): Float; fun pageH(): Float; fun visible(): RectF; fun zoom(): Float
    fun clipGet(): String?; fun clipSet(s: String); fun close()
}

/** everything about the sheet that is open right now: selection, what is being typed, the clipboard, finger or pen dragging */
class XlState(var o: JSONObject, val h: XlHost) {
    var a by mutableStateOf(XPos(0, 0)); var f by mutableStateOf(XPos(0, 0))
    var ed by mutableStateOf<XEdit?>(null); var tfv by mutableStateOf(TextFieldValue(""))
    var pop by mutableStateOf<String?>(null); var rev by mutableIntStateOf(0); var focusReq by mutableIntStateOf(0)
    var clip: XClip? = null
    private class Drag(val m: String) { var sx = 0f; var sy = 0f; var ox = 0f; var oy = 0f; var w0 = 0f; var h0 = 0f; var c = 0; var r = 0; var src: XSel? = null; var t: XPos? = null; var s0 = intArrayOf(0, 0); var moved = false; var cell: XPos? = null; var down = 0L; var touch = false; var r0 = 0; var c0 = 0 }
    private var d: Drag? = null
    private var lt: Triple<Long, XPos, Boolean>? = null
    val id get() = o.optString("id")
    fun bump() { rev++ }
    fun sel() = XlO.norm(a, f, o)
    fun ctx() = XlPaint.ctx(o)
    private fun TL(r: Int, c: Int): XPos { val m = XlO.mg(o, r, c); return if (m != null) XPos(m[0], m[1]) else XPos(r, c) }
    private fun clampPos(r: Int, c: Int) = XPos(r.coerceIn(0, XlEngine.MAXR - 1), c.coerceIn(0, XlEngine.MAXC - 1))
    fun sc() = XlPaint.scr(o)
    private val whl = doubleArrayOf(0.0, 0.0)
    /** the website's xlWheel: with the Scroll button on, a mouse wheel or trackpad over the sheet moves its rows and columns, slowly */
    fun wheel(px: Float, py: Float, dx: Float, dy: Float, shift: Boolean): Boolean {
        if (hit(px, py, false) == null || !XlWs.on) return false
        val s = sc()
        if (shift || abs(dx) > abs(dy)) {
            whl[1] += sign((if (dx != 0f) dx else dy).toDouble()) * .2; val n = whl[1].toInt()
            if (n != 0) { whl[1] = whl[1] - n.toDouble(); s[0] = (s[0] + n).coerceIn(0, XlEngine.MAXC - 1) }
        } else {
            whl[0] += sign(dy.toDouble()) * (if (abs(dy) > 60f) 3 else 1) * .2; val n = whl[0].toInt()
            if (n != 0) { whl[0] = whl[0] - n.toDouble(); s[1] = (s[1] + n).coerceIn(0, XlEngine.MAXR - 1) }
        }
        h.dirtyCache(); h.redraw(); return true
    }

    fun reveal() {
        val s = sc(); val m = XlO.mg(o, f.r, f.c); val r = m?.get(0) ?: f.r; val c = m?.get(1) ?: f.c
        if (c < s[0]) s[0] = c; if (r < s[1]) s[1] = r
        for (i in 0 until 60) { val rc = XlPaint.rect(o, r, c, r, c); if (rc.right > o.optDouble("w") && s[0] < c) s[0]++ else if (rc.bottom > o.optDouble("h") && s[1] < r) s[1]++ else break }
        h.dirtyCache()
    }
    private fun dirty() { XlPaint.forget(o); h.changed(o); bump() }
    fun change(fn: (JSONObject) -> Unit) { h.snap(); fn(o); dirty() }

    // ---- hit testing, in page units
    fun hit(px: Float, py: Float, touch: Boolean): XHit? {
        val lx = px - o.optDouble("x").toFloat(); val ly = py - o.optDouble("y").toFloat(); val W = o.optDouble("w").toFloat(); val H = o.optDouble("h").toFloat(); val z = h.zoom()
        if (lx < -4 || ly < -4 || lx > W + 4 || ly > H + 4) return null
        if (lx > W - 22 && ly > H - 22) return XHit("rsz")
        if (lx < XD.hw && ly < XD.hh) return XHit("corner")
        val (cols, rows) = XlPaint.lay(o); val e = (if (touch) 12f else 6f) / z
        run { val s = sel(); val rc = XlPaint.rect(o, s.r0, s.c0, s.r1, s.c1); val fr = (if (touch) 16f else 9f) / z; if (abs(lx - rc.right) <= fr && abs(ly - rc.bottom) <= fr && lx > XD.hw && ly > XD.hh) return XHit("fill") }
        if (ly < XD.hh) { for (cl in cols) { if (abs(lx - (cl.x + cl.w)) <= e && lx > XD.hw) return XHit("cwe", c = cl.c); if (lx >= cl.x && lx < cl.x + cl.w) return XHit("colh", c = cl.c) }; return XHit("none") }
        if (lx < XD.hw) { for (rw in rows) { if (abs(ly - (rw.y + rw.h)) <= e && ly > XD.hh) return XHit("rwe", r = rw.r); if (ly >= rw.y && ly < rw.y + rw.h) return XHit("rowh", r = rw.r) }; return XHit("none") }
        var C = -1; var R = -1
        for (cl in cols) if (lx >= cl.x && lx < cl.x + cl.w) { C = cl.c; break }
        for (rw in rows) if (ly >= rw.y && ly < rw.y + rw.h) { R = rw.r; break }
        if (C < 0 || R < 0) return XHit("none")
        return XHit("cell", R, C)
    }

    // ---- the pointer
    private val opRe = Regex("[=+\\-*/^&(,<>:]$")
    fun down(px: Float, py: Float, touch: Boolean): Boolean {
        val hh = hit(px, py, touch) ?: return false
        if (pop != null) { pop = null; bump() }
        if (hh.k == "none") { if (ed != null) commit(null); return true }
        val e0 = ed
        if (e0 != null && hh.k == "cell" && tfv.text.startsWith("=")) {
            val pos = tfv.selection.start.coerceIn(0, tfv.text.length); val before = tfv.text.substring(0, pos)
            if (opRe.containsMatchIn(before)) {
                val ref = XlEngine.keyOf(hh.r, hh.c)
                e0.ins = XIns(pos, pos + ref.length, XPos(hh.r, hh.c), null, XSel(hh.r, hh.c, hh.r, hh.c))
                val nt = before + ref + tfv.text.substring(pos); tfv = TextFieldValue(nt, TextRange(e0.ins!!.e))
                d = Drag("xlpt"); bump(); h.redraw(); return true
            }
        }
        if (ed != null) commit(null)
        when (hh.k) {
            "corner" -> { h.snap(); d = Drag("xlmv").also { it.sx = px; it.sy = py; it.ox = o.optDouble("x").toFloat(); it.oy = o.optDouble("y").toFloat() }; return true }
            "rsz" -> { h.snap(); d = Drag("xlrs").also { it.sx = px; it.sy = py; it.w0 = o.optDouble("w").toFloat(); it.h0 = o.optDouble("h").toFloat() }; return true }
            "cwe" -> { h.snap(); d = Drag("xlcw").also { it.c = hh.c; it.sx = px; it.w0 = XlO.cw(o, hh.c) }; return true }
            "rwe" -> { h.snap(); d = Drag("xlrw").also { it.r = hh.r; it.sy = py; it.h0 = XlO.rh(o, hh.r) }; return true }
            "fill" -> { h.snap(); d = Drag("xlfl").also { it.src = sel() }; return true }
            "colh" -> { a = XPos(0, hh.c); f = XPos(XlEngine.MAXR - 1, hh.c); d = Drag("xlcol").also { it.c0 = hh.c }; bump(); h.redraw(); return true }
            "rowh" -> { a = XPos(hh.r, 0); f = XPos(hh.r, XlEngine.MAXC - 1); d = Drag("xlrow").also { it.r0 = hh.r }; bump(); h.redraw(); return true }
            "cell" -> {
                val now = System.currentTimeMillis(); val L = lt; val dbl = L != null && now - L.first < 420 && L.second.r == hh.r && L.second.c == hh.c && L.third == touch
                lt = Triple(now, XPos(hh.r, hh.c), touch)
                if (dbl) { a = TL(hh.r, hh.c); f = a; edit(null, false); return true }
                a = XPos(hh.r, hh.c); f = a
                d = if (touch) Drag("xlscr").also { it.sx = px; it.sy = py; it.s0 = sc().copyOf(); it.cell = XPos(hh.r, hh.c); it.touch = true; it.down = now } else Drag("xlsel")
                bump(); h.redraw(); return true
            }
        }
        return true
    }
    /** px, py in page units */
    fun move(px: Float, py: Float): Boolean {
        val dd = d ?: return false; val W = o.optDouble("w").toFloat(); val H = o.optDouble("h").toFloat()
        when (dd.m) {
            "xlsel", "xlcol", "xlrow", "xlpt", "xlfl" -> {
                val hh = hit(px, py, false)
                if (dd.m == "xlsel" && hh != null && hh.k == "cell") f = XPos(hh.r, hh.c)
                else if (dd.m == "xlsel" && (hh == null || hh.k == "none" || hh.k == "rsz")) { // beyond the edge: scroll toward the pointer
                    val lx = px - o.optDouble("x").toFloat(); val ly = py - o.optDouble("y").toFloat(); val s = sc()
                    if (ly > H && s[1] < XlEngine.MAXR - 1) { s[1]++; f = XPos(min(XlEngine.MAXR - 1, f.r + 1), f.c) }
                    if (lx > W && s[0] < XlEngine.MAXC - 1) { s[0]++; f = XPos(f.r, min(XlEngine.MAXC - 1, f.c + 1)) }
                    if (ly < XD.hh && s[1] > 0) { s[1]--; f = XPos(max(0, f.r - 1), f.c) }
                    if (lx < XD.hw && s[0] > 0) { s[0]--; f = XPos(f.r, max(0, f.c - 1)) }
                    h.dirtyCache()
                }
                else if (dd.m == "xlcol" && hh != null && (hh.k == "colh" || hh.k == "cwe")) f = XPos(XlEngine.MAXR - 1, hh.c)
                else if (dd.m == "xlrow" && hh != null && (hh.k == "rowh" || hh.k == "rwe")) f = XPos(hh.r, XlEngine.MAXC - 1)
                else if (dd.m == "xlpt" && hh != null && hh.k == "cell" && ed?.ins != null) {
                    val i = ed!!.ins!!; val aa = i.a; val rc = XSel(min(aa.r, hh.r), min(aa.c, hh.c), max(aa.r, hh.r), max(aa.c, hh.c))
                    val ref = if (rc.r0 == rc.r1 && rc.c0 == rc.c1) XlEngine.keyOf(rc.r0, rc.c0) else XlEngine.keyOf(rc.r0, rc.c0) + ":" + XlEngine.keyOf(rc.r1, rc.c1)
                    val t = tfv.text; val nt = t.substring(0, i.s) + ref + t.substring(min(t.length, i.e)); i.e = i.s + ref.length; i.rc = rc; tfv = TextFieldValue(nt, TextRange(i.e))
                }
                else if (dd.m == "xlfl" && hh != null && hh.k == "cell") dd.t = XPos(hh.r, hh.c)
                bump(); return true
            }
            "xlscr" -> {
                val dx = px - dd.sx; val dy = py - dd.sy
                if (!dd.moved && abs(dx) + abs(dy) > 8 / h.zoom()) {
                    if (System.currentTimeMillis() - dd.down > 380) { d = Drag("xlsel").also { it.touch = true; it.down = dd.down }; return true } // hold, then drag: select a range
                    dd.moved = true
                }
                if (dd.moved) { val s = sc(); s[1] = (dd.s0[1] - (dy / XD.rh).roundToInt()).coerceIn(0, XlEngine.MAXR - 1); s[0] = (dd.s0[0] - (dx / XD.cw).roundToInt()).coerceIn(0, XlEngine.MAXC - 1); h.dirtyCache() }
                return true
            }
            "xlmv" -> { h.dirtyCache(); var x = dd.ox + (px - dd.sx); var y = dd.oy + (py - dd.sy); val pw = h.pageW(); val ph = h.pageH(); if (pw > 0) { x = max(0f, min(x, pw - W)); y = max(0f, min(y, ph - H)) }; o.put("x", x.toDouble()); o.put("y", y.toDouble()); return true }
            "xlrs" -> { h.dirtyCache(); val pw = h.pageW(); val ph = h.pageH(); val mw = if (pw > 0) max(60f, pw - o.optDouble("x").toFloat()) else 1e9f; val mh = if (ph > 0) max(60f, ph - o.optDouble("y").toFloat()) else 1e9f
                o.put("w", min(mw, max(150f, dd.w0 + (px - dd.sx))).toDouble()); o.put("h", min(mh, max(100f, dd.h0 + (py - dd.sy))).toDouble()); return true }
            "xlcw" -> { h.dirtyCache(); var m = o.optJSONObject("cw"); if (m == null) { m = JSONObject(); o.put("cw", m) }; m.put(dd.c.toString(), max(24f, (dd.w0 + (px - dd.sx)).roundToInt().toFloat()).toInt()); return true }
            "xlrw" -> { h.dirtyCache(); var m = o.optJSONObject("rh"); if (m == null) { m = JSONObject(); o.put("rh", m) }; m.put(dd.r.toString(), max(16f, (dd.h0 + (py - dd.sy)).roundToInt().toFloat()).toInt()); return true }
        }
        return true
    }
    /** returns true when the finger lifted after a long press without moving: the caller may show the little menu */
    fun up(): Boolean {
        val dd = d ?: return false; d = null; var menu = false
        when (dd.m) {
            "xlscr" -> { if (!dd.moved) { a = dd.cell!!; f = a; if (System.currentTimeMillis() - dd.down >= 380) menu = true } }
            "xlfl" -> { val t = dd.t; val s = dd.src!!
                if (t != null && (t.r > s.r1 || t.c > s.c1)) {
                    val useR = t.r > s.r1 && (t.r - s.r1 >= (if (t.c > s.c1) t.c - s.c1 else 0)); h.snap()
                    if (useR) XlO.fillTo(o, s, t.r, s.c1) else XlO.fillTo(o, s, s.r1, t.c)
                    a = XPos(s.r0, s.c0); f = if (useR) XPos(t.r, s.c1) else XPos(s.r1, t.c); dirty() } }
            "xlpt" -> {}
            "xlmv", "xlrs", "xlcw", "xlrw" -> dirty()
        }
        bump(); h.redraw(); if (menu) { pop = "ctx"; bump() }
        return menu
    }
    val dragging get() = d != null
    fun abort() { d = null }

    // ---- editing a cell
    fun edit(init: String?, fromBar: Boolean) {
        val t = TL(a.r, a.c); a = t; f = t; val raw = init ?: XlO.raw(o, t.r, t.c)
        ed = XEdit(t.r, t.c, init != null); tfv = TextFieldValue(raw, TextRange(raw.length)); if (!fromBar) focusReq++
        pop = null; bump(); h.redraw()
    }
    fun typed(v: TextFieldValue) {
        if (ed == null) edit(null, true)
        val changed = v.text != tfv.text; tfv = v; if (changed) ed?.ins = null else { val i = ed?.ins; if (i != null && (v.selection.start != i.e || v.selection.end != i.e)) ed?.ins = null }
        bump(); h.redraw()
    }
    fun commit(mv: IntArray?) {
        val E = ed ?: return; clip?.rg = null; ed = null
        val nv = tfv.text; val old = XlO.raw(o, E.r, E.c); tfv = TextFieldValue("")
        if (nv != old) { h.snap(); XlO.setV(o, E.r, E.c, nv); XlPaint.forget(o); val q = XlO.cell(o, E.r, E.c); if (q != null && q.optInt("wr") == 1) XlPaint.fit(o, E.r); h.changed(o) }
        if (mv != null) { val p = clampPos(E.r + mv[0], E.c + mv[1]); val t = TL(p.r, p.c); a = t; f = t; reveal() }
        bump(); h.redraw()
    }
    fun cancel() { if (ed == null) return; ed = null; tfv = TextFieldValue(""); bump(); h.redraw() }
    fun insertF(fs: String) {
        val name = fs.substringBefore("("); pop = null
        if (ed == null) edit(null, true)
        val t = tfv.text; val ins = "$name("; val nt: String; val pos: Int
        if (t.startsWith("=")) { val s = tfv.selection.min; val e = tfv.selection.max; nt = t.substring(0, s) + ins + t.substring(e); pos = s + ins.length } else { nt = "=$ins"; pos = nt.length }
        ed?.ins = null; tfv = TextFieldValue(nt, TextRange(pos)); focusReq++; bump(); h.redraw()
    }
    fun bar(): String {
        val s = sel(); val m = XlO.mg(o, s.r0, s.c0)
        return if ((s.r0 == s.r1 && s.c0 == s.c1) || (m != null && m[0] == s.r0 && m[2] == s.r1 && m[3] == s.c1 && m[1] == s.c0)) XlEngine.keyOf(s.r0, s.c0) else XlEngine.keyOf(s.r0, s.c0) + ":" + XlEngine.keyOf(s.r1, s.c1)
    }
    fun formulaText(): String = if (ed != null) tfv.text else XlO.raw(o, a.r, a.c)

    // ---- format buttons
    fun q(): JSONObject? = XlO.cell(o, a.r, a.c)
    fun btn(k: String) {
        if (ed != null && k != "fn") commit(null)
        val s = sel(); val q = q()
        when {
            k == "dn" -> h.close()
            k == "ws" -> { XlWs.on = !XlWs.on; XlWs.persist?.invoke(XlWs.on); bump(); h.toast(if (XlWs.on) "The mouse wheel now scrolls inside the sheet (slowly)." else "The mouse wheel now moves the page. Use the arrow keys inside the sheet.") }
            k == "b" -> change { XlO.setF(it, s, "b", if (q?.optInt("b") == 1) 0 else 1) }
            k == "wr" -> { val v = if (q?.optInt("wr") == 1) 0 else 1; change { XlO.setF(it, s, "wr", v); for (r in s.r0..s.r1) XlPaint.fit(it, r) } }
            k.startsWith("al-") -> { val v = k.substring(3); change { XlO.setF(it, s, "al", if (q?.optString("al") == v) "" else v) } }
            k == "mg" -> {
                val m = XlO.mg(o, s.r0, s.c0)
                change { oo ->
                    if (m != null && m[0] == s.r0 && m[1] == s.c0 && m[2] == s.r1 && m[3] == s.c1) {
                        val old = oo.optJSONArray("mg"); val n = JSONArray(); if (old != null) for (i in 0 until old.length()) { val z = old.optJSONArray(i); if (!(z != null && z.optInt(0) == m[0] && z.optInt(1) == m[1] && z.optInt(2) == m[2] && z.optInt(3) == m[3])) n.put(z) }
                        if (n.length() == 0) oo.remove("mg") else oo.put("mg", n)
                    } else if (s.r0 != s.r1 || s.c0 != s.c1) {
                        val old = oo.optJSONArray("mg"); val n = JSONArray()
                        if (old != null) for (i in 0 until old.length()) { val z = old.optJSONArray(i) ?: continue; if (!(z.optInt(0) <= s.r1 && z.optInt(2) >= s.r0 && z.optInt(1) <= s.c1 && z.optInt(3) >= s.c0)) n.put(z) }
                        n.put(JSONArray().put(s.r0).put(s.c0).put(s.r1).put(s.c1)); oo.put("mg", n)
                        for (r in s.r0..s.r1) for (c in s.c0..s.c1) if (r != s.r0 || c != s.c0) XlO.setV(oo, r, c, "")
                    }
                }
                a = XPos(s.r0, s.c0); f = XPos(s.r1, s.c1)
            }
            k == "fill" || k == "tc" || k == "nf" || k == "sz" || k == "fn" -> { pop = if (pop == k) null else k; bump() }
            k == "clr" -> change { XlO.clear(it, s) }
            k == "copy" -> { copy(false); h.toast("Copied") }
            k == "cut" -> { copy(true); h.toast("Cut: paste it where you want it") }
            k == "paste" -> paste(h.clipGet())
            k == "fd" -> { val s2 = if (s.r1 == s.r0) s.copy(r1 = s.r0 + 1) else s; change { XlO.fill(it, s2, 'd') } }
            k == "fr" -> { val s2 = if (s.c1 == s.c0) s.copy(c1 = s.c0 + 1) else s; change { XlO.fill(it, s2, 'r') } }
        }
        if (k == "mg" || k == "clr" || k == "copy" || k == "cut" || k == "paste" || k == "fd" || k == "fr") { pop = null; bump() }
    }
    fun pickColour(k: String, c: String) { val s = sel(); change { XlO.setF(it, s, if (k == "fill") "fc" else "tc", if (c == "#ffffff" && k == "fill") "" else c) }; pop = null; bump() }
    fun pickFormat(c: String) { val s = sel(); change { XlO.setF(it, s, "nf", if (c == "g") "" else c) }; pop = null; bump() }
    fun clamp(): Boolean {
        val pw = h.pageW(); val ph = h.pageH(); if (pw <= 0) return false
        val a0 = doubleArrayOf(o.optDouble("x"), o.optDouble("y"), o.optDouble("w"), o.optDouble("h"))
        val w = min(o.optDouble("w"), pw.toDouble()); val hh = min(o.optDouble("h"), ph.toDouble()); val x = max(0.0, min(o.optDouble("x"), pw - w)); val y = max(0.0, min(o.optDouble("y"), ph - hh))
        o.put("w", w); o.put("h", hh); o.put("x", x); o.put("y", y)
        return a0[0] != x || a0[1] != y || a0[2] != w || a0[3] != hh
    }
    fun size(k: String) {
        val m = 24f; val pw = h.pageW(); val ph = h.pageH(); val W: Float; val H: Float; val X0: Float; val Y0: Float
        if (pw > 0) { W = pw; H = ph; X0 = m; Y0 = m } else { val v = h.visible(); W = v.width(); H = v.height(); X0 = v.left + m; Y0 = v.top + m }
        fun cl(a: Float, b: Float) = max(160f, a - b)
        h.snap()
        o.put("x", X0.toDouble()); o.put("y", Y0.toDouble())
        when (k) { "l" -> { o.put("w", cl(W / 2, m * 1.5f).toDouble()); o.put("h", cl(H, m * 2).toDouble()) }; "t" -> { o.put("w", cl(W, m * 2).toDouble()); o.put("h", cl(H / 2, m * 1.5f).toDouble()) }
            "q" -> { o.put("w", cl(W / 2, m * 1.5f).toDouble()); o.put("h", cl(H / 2, m * 1.5f).toDouble()) }; else -> { o.put("w", cl(W, m * 2).toDouble()); o.put("h", cl(H, m * 2).toDouble()) } }
        pop = null; dirty()
    }

    // ---- copy, cut, paste
    fun copy(cut: Boolean): String {
        val s = sel(); val ctx = ctx(); val rows = ArrayList<List<String>>()
        for (r in s.r0..s.r1) rows.add((s.c0..s.c1).map { c -> XlPaint.show(o, ctx, r, c).t })
        val tsv = rows.joinToString("\n") { rw -> rw.joinToString("\t") { x -> if (x.any { it == '\t' || it == '\n' || it == '"' }) "\"" + x.replace("\"", "\"\"") + "\"" else x } }
        val cells = (s.r0..s.r1).map { r -> (s.c0..s.c1).map { c -> XlO.cell(o, r, c)?.let { JSONObject(it.toString()) } } }
        clip = XClip(tsv, cells, s.r0, s.c0, s, id, if (cut) s else null); h.clipSet(tsv); bump(); h.redraw(); return tsv
    }
    fun paste(text: String?) {
        val s = sel(); val t0 = XPos(s.r0, s.c0); val K = clip
        if (K != null && (text == null || text.replace("\r", "") == K.tsv.replace("\r", ""))) {
            h.snap(); val dr = t0.r - K.r0; val dc = t0.c - K.c0; val hh = K.cells.size; val w = K.cells[0].size
            if (K.cut != null && K.oid == id) XlO.clear(o, K.cut)
            val cs = XlO.cells(o)
            for (i in 0 until hh) for (j in 0 until w) {
                val r = t0.r + i; val c = t0.c + j; if (r >= XlEngine.MAXR || c >= XlEngine.MAXC) continue
                val q = K.cells[i][j]; val k = XlEngine.keyOf(r, c)
                if (q != null && q.has("v") && !q.isNull("v")) { val nq = JSONObject(q.toString()); nq.put("v", if (K.cut != null) q.get("v") else XlEngine.shiftF(q.get("v").toString(), dr, dc)); cs.put(k, nq) }
                else if (q != null) cs.put(k, JSONObject(q.toString())) else cs.remove(k)
            }
            if (K.cut != null) clip = null
            a = XPos(t0.r, t0.c); f = XPos(min(XlEngine.MAXR - 1, t0.r + hh - 1), min(XlEngine.MAXC - 1, t0.c + w - 1)); dirty(); h.redraw(); return
        }
        val rows = XlO.parseTSV(text ?: ""); if (rows.isEmpty()) return
        h.snap()
        rows.forEachIndexed { i, row -> row.forEachIndexed { j, v -> val r = t0.r + i; val c = t0.c + j; if (r < XlEngine.MAXR && c < XlEngine.MAXC) XlO.setV(o, r, c, v) } }
        a = XPos(t0.r, t0.c); f = XPos(min(XlEngine.MAXR - 1, t0.r + rows.size - 1), min(XlEngine.MAXC - 1, t0.c + (rows.maxOfOrNull { it.size } ?: 1) - 1)); dirty(); h.redraw()
    }

    // ---- where the typing box goes, in page units, clipped to the sheet window
    fun editBox(): RectF? {
        val E = ed ?: return null; val m = XlO.mg(o, E.r, E.c); val rc = XlPaint.rect(o, m?.get(0) ?: E.r, m?.get(1) ?: E.c, m?.get(2) ?: E.r, m?.get(3) ?: E.c)
        val W = o.optDouble("w").toFloat(); val H = o.optDouble("h").toFloat()
        val vx0 = max(rc.left, XD.hw); val vy0 = max(rc.top, XD.hh); val vx1 = min(rc.right, W); val vy1 = min(rc.bottom, H)
        val q = XlO.cell(o, E.r, E.c); val lines = tfv.text.split("\n"); var tw = 0f; for (l in lines) tw = max(tw, XlPaint.measure(q, l))
        val w = max(20f, max(vx1 - vx0, min(tw + 16, W - vx0))); val hh = max(16f, max(vy1 - vy0, min(lines.size * (XD.fs + 4) + 8, H - vy0)))
        val x = o.optDouble("x").toFloat() + vx0; val y = o.optDouble("y").toFloat() + vy0
        return RectF(x, y, x + w, y + hh)
    }
}
