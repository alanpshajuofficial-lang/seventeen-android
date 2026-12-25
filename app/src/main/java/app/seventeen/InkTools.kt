package app.seventeen

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

class ToolCfg(var c: String, var w: Float, var ps: FloatArray, var wi: Int)

/** Everything the toolbar remembers: the same defaults as the website (three sizes per tool, four recent colours...). */
class ToolState(private val ctx: Context) {
    var rev by mutableStateOf(0)
    var tool by mutableStateOf("pen")
    var pt = "cal"
    /** the smooth pen starts at size 20 the first time it is picked */
    var plw = false
    /** a new account starts with pen sizes 15, 30 and 45, the middle one picked */
    val pen = floatArrayOf(v2w("pen", 15f), v2w("pen", 30f), v2w("pen", 45f)).let { ToolCfg("#ffffff", it[1], it, 1) }
    val hl = ToolCfg("#ffd84d", 16f, floatArrayOf(10f, 16f, 24f), 1)
    val er = ToolCfg("", 20f, floatArrayOf(10f, 20f, 40f), 1)
    val sh = ToolCfg("#ffffff", 3f, floatArrayOf(1.5f, 3f, 5f), 1)
    val cn = ToolCfg("#ffffff", 2.5f, floatArrayOf(1.5f, 2.5f, 4f), 1)
    val lz = ToolCfg("#ff3b30", 6f, floatArrayOf(), 0)
    var shK = "rect"; var shFill = ""; var shRd = 0; var shCap = "round"
    var cnSt = "s"; var cnAr = 1
    /** size of the text being written right now (0 = none open); the box bar and the top toolbar both change it */
    var txEdS by mutableFloatStateOf(0f)
    /** Headings: the level of the text being written (0 = normal), the level for the next new text, a request from the toolbar, and the Headings panel */
    var txEdH by mutableStateOf(-1)
    var hdn by mutableStateOf(0)
    var hdAsk by mutableStateOf(0)
    var hdAskN by mutableStateOf(0)
    var hdOpen by mutableStateOf(false)
    /** this note is a document (lists and the six-dot handle), and the calculator panel (so a keyboard shortcut can open it) */
    var isDoc = false
    var calcOpen by mutableStateOf(false)
    fun docIs(n: org.json.JSONObject): Boolean { isDoc = n.optInt("doc") == 1; return isDoc }
    /** from the More tools list: turns the open text box into that heading, or picks the text tool so the next box is one (true = tool switched) */
    fun heading(k: Int): Boolean { if (txEdH >= 0) { hdTap(k); return false }; tool = "tx"; hdn = k; change(); return true }
    /** the eraser's filter: kinds listed here are NOT erased (pen, hl, tx, sh, cn, im, st, tb); voice markers are never erased */
    var erf = ""
    fun erKind(o: org.json.JSONObject): String = when (o.optString("t")) { "s" -> if (o.has("a") && o.optDouble("a", 1.0) < 1) "hl" else "pen"; "tx" -> "tx"; "st" -> "st"; "img" -> "im"; "cn" -> "cn"; "tb" -> "tb"; "rect", "ell", "line" -> "sh"; else -> "" }
    fun erOK(o: org.json.JSONObject): Boolean { val k = erKind(o); return k.isEmpty() || !erf.split(',').contains(k) }
    fun hdTap(k: Int) { if (txEdH >= 0) { hdAsk = k; hdAskN++ } else hdn = if (hdn == k) 0 else k }
    /** Write on lines: text sits on the page's ruled lines by itself. wlS = the size you chose for each line gap (otherwise it fits the gap automatically). */
    var wl by mutableStateOf(true)
    var wlS = HashMap<Int, Int>()
    /** line gap of the page on screen, and of the text being written (0 = free text, not on the lines) */
    var wlGap = 32
    var txEdG = 0
    fun wlSize(g: Int): Int = wlS[g] ?: InkDraw.wlAuto(g)
    fun txCur(): Float = if (txEdS > 0f) txEdS else if (wl) wlSize(wlGap).toFloat() else txS
    fun txSet(n: Float) { val v = n.roundToInt().coerceIn(1, 64); if (txEdS > 0f) { if (txEdG > 0) wlS[txEdG] = v else txS = v.toFloat(); txEdS = v.toFloat() } else if (wl) wlS[wlGap] = v else txS = v.toFloat(); change() }
    fun txStep(up: Boolean) { val cur = txCur(); val c = cur.roundToInt(); txSet((if (up) TXS.firstOrNull { it > c } ?: 64 else TXS.lastOrNull { it < c } ?: 8).toFloat()) }
    var txC = "#ffffff"; var txS = 28f; var txB = false; var txI = false; var txU = false
    var stF = "#dceeb1"; var stS = 18f
    var lzMode = "f"
    var rec = mutableListOf("#ffffff", "#ff4d4f", "#ffd23f", "#4cc3ff")
    var pal = mutableListOf("#ffffff", "#1b1b1b", "#ff4d4f", "#ff8a3d", "#ffd23f", "#9be15d", "#2fc971", "#19b6a6", "#4cc3ff", "#3b82f6", "#6c5ce7", "#b07cf0", "#ff6fb5", "#a8714a", "#9aa0a6", "#1e3a8a")
    var ps = .8f; var sbf = "tog"; var sbb = "col"; var na = false; var fo = false; var xz = false
    var hs = true; var scr = false; var scl = 2; var pe = true; var fg = true; var fg2 = true; var sm = "l"
    /** website T.dk: the tools kept in the toolbar, in order (DK0 by default); the rest sit under More tools */
    var dk = mutableListOf("pen", "er", "lz", "sh", "cn", "im", "vo")
    var dpX = -1f; var dpY = -1f
    /** Word-style table: the Insert dialog, and the table whose cell is being typed in */
    var tbAsk by mutableStateOf(false)
    var tbEdit by mutableStateOf<org.json.JSONObject?>(null)
    val tbCell = intArrayOf(0, 0)

    /** the account these tools belong to, like the website: each account keeps its own sizes and colours */
    private val key = keyOf(who)

    companion object {
        /** the account that is signed in; "" = none known */
        var who = ""
        private fun keyOf(u: String) = if (u.isEmpty()) "t" else "t_$u"
        /** older versions kept one set per device: the account that is signed in then takes it over, once */
        fun adopt(ctx: Context, u: String) {
            if (u.isEmpty()) return; val p = ctx.getSharedPreferences("inktools", Context.MODE_PRIVATE); val old = p.getString("t", null) ?: return
            p.edit().also { if (!p.contains(keyOf(u))) it.putString(keyOf(u), old) }.remove("t").apply()
        }
        val WR = mapOf("pen" to floatArrayOf(.35f, 27f), "hl" to floatArrayOf(3f, 80f), "er" to floatArrayOf(4f, 200f), "sh" to floatArrayOf(.35f, 27f), "cn" to floatArrayOf(.35f, 27f), "lz" to floatArrayOf(1.5f, 24f))
        val TXS = listOf(8, 10, 12, 14, 16, 18, 20, 24, 28, 32, 36, 40, 48, 56, 64)
        val STC = listOf("#dceeb1", "#c5b0f4", "#f4ecd6", "#efd4d4", "#c8e6cd", "#f3c9b6", "#ffd84d")
        fun w2v(k: String, w: Float): Int { val r = WR[k] ?: WR["pen"]!!; return (1 + 99 * ln(max(r[0], w) / r[0]) / ln(r[1] / r[0])).roundToInt().coerceIn(1, 100) }
        fun v2w(k: String, v: Float): Float { val r = WR[k] ?: WR["pen"]!!; val w = r[0] * (r[1] / r[0]).pow((v.coerceIn(1f, 100f) - 1) / 99f); return if (w < 2) (w * 100).roundToInt() / 100f else if (w < 10) (w * 10).roundToInt() / 10f else w.roundToInt().toFloat() }
    }
    fun cfg(t: String): ToolCfg? = when (t) { "pen" -> pen; "hl" -> hl; "er" -> er; "sh" -> sh; "cn" -> cn; "lz" -> lz; else -> null }
    fun color(): String = when (tool) { "pen" -> pen.c; "hl" -> hl.c; "sh" -> sh.c; "cn" -> cn.c; "lz" -> lz.c; "tx" -> txC; else -> pen.c }
    fun setColor(c: String) {
        when (tool) { "pen" -> pen.c = c; "hl" -> hl.c = c; "sh" -> sh.c = c; "cn" -> cn.c = c; "lz" -> lz.c = c; "tx" -> txC = c }
        change()
    }
    fun pushRecent(c: String) { if (c in rec) return; rec.removeAt(rec.size - 1); rec.add(0, c) }
    fun change() { rev++; save() }

    private fun cj(k: ToolCfg) = JSONObject().put("c", k.c).put("w", k.w.toDouble()).put("wi", k.wi).put("ps", JSONArray(k.ps.map { it.toDouble() }))
    private fun rd(k: ToolCfg, o: JSONObject?) { if (o == null) return; k.c = o.optString("c", k.c); k.w = o.optDouble("w", k.w.toDouble()).toFloat(); k.wi = o.optInt("wi", k.wi).coerceIn(0, 2); val a = o.optJSONArray("ps"); if (a != null && a.length() == 3) k.ps = FloatArray(3) { a.optDouble(it).toFloat() } ; if (k.ps.size == 3) k.w = k.ps[k.wi] }
    fun save() {
        try {
            val o = JSONObject().put("tool", tool).put("pt", pt).put("d4", 1).put("d5", 1).put("plw", plw).put("pen", cj(pen)).put("hl", cj(hl)).put("er", cj(er)).put("sh", cj(sh)).put("cn", cj(cn)).put("lz", JSONObject().put("c", lz.c))
                .put("shK", shK).put("shFill", shFill).put("shRd", shRd).put("shCap", shCap).put("cnSt", cnSt).put("cnAr", cnAr)
                .put("wl", wl).put("wlS", JSONObject().also { j -> wlS.forEach { (k, v) -> j.put(k.toString(), v) } }).put("txC", txC).put("txS", txS.toDouble()).put("txB", txB).put("txI", txI).put("txU", txU).put("stF", stF).put("stS", stS.toDouble()).put("lzMode", lzMode)
                .put("rec", JSONArray(rec)).put("pal", JSONArray(pal)).put("hs", hs).put("scr", scr).put("erf", erf).put("scl", scl).put("pe", pe).put("fg", fg).put("fg2", fg2).put("ps", ps.toDouble()).put("sbf", sbf).put("sbb", sbb).put("na", na).put("fo", fo).put("xz", xz).put("sm", sm).put("dkv", 1).put("dk", JSONArray(dk))
            ctx.getSharedPreferences("inktools", Context.MODE_PRIVATE).edit().putString(key, o.toString()).apply()
        } catch (e: Exception) { }
    }
    init {
        try {
            adopt(ctx, who); val s = ctx.getSharedPreferences("inktools", Context.MODE_PRIVATE).getString(key, null)
            if (s != null) {
                val o = JSONObject(s)
                tool = o.optString("tool", "pen").let { if (it == "pen" || it == "hl" || it == "er" || it == "lz" || it == "sh" || it == "tx" || it == "st" || it == "cn" || it == "sel" || it == "none") it else "pen" }
                /* the calligraphy pen is the pen you start with: set once, after that your own choice stays */ pt = if (o.optInt("d4", 0) < 1) "cal" else o.optString("pt", "cal").let { if (it == "brush" || it == "pl" || it == "ink") it else "cal" }; plw = o.optBoolean("plw", false)
                rd(pen, o.optJSONObject("pen")); rd(hl, o.optJSONObject("hl")); rd(er, o.optJSONObject("er")); rd(sh, o.optJSONObject("sh")); rd(cn, o.optJSONObject("cn"))
                lz.c = o.optJSONObject("lz")?.optString("c", lz.c) ?: lz.c
                shK = o.optString("shK", shK); shFill = o.optString("shFill", shFill); shRd = o.optInt("shRd", 0); shCap = o.optString("shCap", "round"); cnSt = o.optString("cnSt", "s"); cnAr = o.optInt("cnAr", 1)
                wl = o.optBoolean("wl", true); o.optJSONObject("wlS")?.let { j -> j.keys().forEach { k -> k.toIntOrNull()?.let { g -> wlS[g] = j.optInt(k) } } }
                txC = o.optString("txC", txC); txS = o.optDouble("txS", 28.0).toFloat(); txB = o.optBoolean("txB"); txI = o.optBoolean("txI"); txU = o.optBoolean("txU"); stF = o.optString("stF", stF); stS = o.optDouble("stS", 18.0).toFloat(); lzMode = o.optString("lzMode", "f")
                o.optJSONArray("rec")?.let { if (it.length() == 4) rec = MutableList(4) { i -> it.optString(i) } }
                o.optJSONArray("pal")?.let { if (it.length() == 16) pal = MutableList(16) { i -> it.optString(i) } }
                hs = o.optBoolean("hs", true); scr = o.optBoolean("scr", false); erf = o.optString("erf", ""); /* five steps became three; medium is where everyone starts */ scl = o.optInt("scl", 2).let { if (o.optInt("d5", 0) < 1) (if (it > 3) 3 else if (it == 2) 1 else 2) else it }.coerceIn(1, 3); pe = o.optBoolean("pe", true); fg = o.optBoolean("fg", true); fg2 = o.optBoolean("fg2", true); ps = o.optDouble("ps", .8).toFloat(); sbf = o.optString("sbf", "tog"); sbb = o.optString("sbb", "col"); na = o.optBoolean("na", false); fo = o.optBoolean("fo", false); xz = o.optBoolean("xz", false); sm = o.optString("sm", "l")
                if (o.optInt("dkv", 0) >= 1) o.optJSONArray("dk")?.let { a -> val ok = setOf("pen", "hl", "er", "lz", "tx", "sh", "st", "cn", "im", "vo"); dk = (0 until a.length()).map { a.optString(it) }.filter { it in ok }.distinct().toMutableList() }
            }
        } catch (e: Exception) { }
    }
}
