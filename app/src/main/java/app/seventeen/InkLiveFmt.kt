package app.seventeen

import org.json.JSONArray
import org.json.JSONObject

/** "Draw together": the same sessions as the website (Firestore live/<code>), so a friend on the site and a friend on the phone can draw on one note. */
object LiveFmt {
    private val HEX = Regex("^#[0-9a-fA-F]{6}$")
    private val CELL = Regex("^[A-Z]{1,2}\\d{1,3}$")
    private val NUMK = Regex("^\\d{1,3}$")
    private val TY = setOf("s", "line", "rect", "ell", "tx", "st", "cn", "img", "vo", "xl", "tb")
    private fun num(o: JSONObject, k: String): Double { val v = o.optDouble(k, 0.0); return if (v.isNaN() || v.isInfinite()) 0.0 else v + 0.0 }

    private fun flag(o: JSONObject, k: String): Boolean = when (val v = o.opt(k)) { is Boolean -> v; is Number -> v.toDouble() != 0.0; is String -> v.isNotEmpty(); else -> false }

    /** the same checks the website makes on everything a friend sends */
    fun sane(o: JSONObject?, img: Boolean, aud: Boolean): JSONObject? {
        if (o == null) return null
        val t = o.optString("t"); val id = o.optString("id")
        if (t !in TY || id.isEmpty()) return null
        if (t == "img" && !img) return null
        if (t == "vo" && !aud) return null
        val n = JSONObject(); n.put("t", t); n.put("id", id.take(24)); n.put("q", num(o, "q"))
        fun nn(vararg ks: String) = ks.forEach { n.put(it, num(o, it)) }
        fun cc(vararg ks: String) = ks.forEach { k -> val v = o.optString(k); if (HEX.matches(v)) n.put(k, v) }
        if (num(o, "r") != 0.0) n.put("r", num(o, "r"))
        when (t) {
            "s" -> {
                val p = o.optJSONArray("p") ?: return null
                if (p.length() > 120000) return null
                val pa = JSONArray(); for (i in 0 until p.length()) pa.put(p.optDouble(i, 0.0).let { if (it.isNaN() || it.isInfinite()) 0.0 else it + 0.0 }); n.put("p", pa)
                nn("w"); val k = o.optString("k"); if (k == "ink" || k == "brush" || k == "pencil" || k == "pl" || k == "cal") n.put("k", k)
                val a = o.optDouble("a", 1.0); n.put("a", if (a > 0 && a <= 1) a else 1.0)
                cc("c")
                val pr = o.optJSONArray("pr")
                if (pr != null && pr.length() * 2 == p.length()) { val q = JSONArray(); for (i in 0 until pr.length()) q.put(pr.optDouble(i, 0.0).let { if (it.isNaN()) 0.0 else it }.coerceIn(0.0, 200.0)); n.put("pr", q) }
            }
            "tx", "st" -> { nn("x", "y", "w", "h", "s"); n.put("tx", o.optString("tx").take(20000)); cc("c", "f"); n.put("b", if (flag(o, "b")) 1 else 0); n.put("i", if (flag(o, "i")) 1 else 0); n.put("u", if (flag(o, "u")) 1 else 0); if (t == "tx" && o.optDouble("fw", 0.0) > 0) { n.put("fw", Math.min(5000.0, o.optDouble("fw"))); val a = o.optString("al"); if (a == "c" || a == "r") n.put("al", a) }; if (t == "tx") {
                fun fin(k: String) { if (o.has(k) && !o.isNull(k)) { val v = o.optDouble(k, Double.NaN); if (!v.isNaN() && !v.isInfinite()) n.put(k, v + 0.0) } }
                for (k in listOf("g", "wl", "lh", "ind")) fin(k); if (flag(o, "ln")) n.put("ln", 1); val hd = o.optInt("hd"); if (hd in 1..3) n.put("hd", hd); for (k in listOf("s0", "b0")) fin(k) } }
            "img" -> {
                nn("x", "y", "w", "h"); n.put("mid", o.optString("mid").take(24))
                val d = o.optString("d"); if (d.startsWith("data:image/") && d.length < 200000) n.put("d", d)
                if (n.optString("mid").isEmpty() && !n.has("d")) return null
            }
            "xl" -> {
                nn("x", "y", "w", "h")
                val cs = JSONObject(); var kc = 0; val src = o.optJSONObject("cells")
                if (src != null) { val it = src.keys(); while (it.hasNext()) {
                    val key = it.next(); if (!CELL.matches(key) || ++kc > 4000) continue
                    val c = src.optJSONObject(key) ?: continue; val q = JSONObject()
                    val v = c.opt("v"); if (v != null && !c.isNull("v") && v.toString() != "") q.put("v", v.toString().take(600))
                    if (flag(c, "b")) q.put("b", 1)
                    if (HEX.matches(c.optString("fc"))) q.put("fc", c.optString("fc")); if (HEX.matches(c.optString("tc"))) q.put("tc", c.optString("tc"))
                    val al = c.optString("al"); if (al == "l" || al == "c" || al == "r") q.put("al", al)
                    if (flag(c, "wr")) q.put("wr", 1)
                    val nf = c.optString("nf"); if (nf.length == 1 && "ginpcd".contains(nf)) q.put("nf", nf)
                    if (q.length() > 0) cs.put(key, q)
                } }
                n.put("cells", cs)
                for (f in listOf("cw", "rh")) {
                    val m = JSONObject(); var kk = 0; val s = o.optJSONObject(f)
                    if (s != null) { val it = s.keys(); while (it.hasNext()) { val key = it.next(); if (++kk > 300) break; val v = s.optDouble(key, 0.0); if (NUMK.matches(key) && v > 8 && v < 2000) m.put(key, Math.round(v)) } }
                    if (m.length() > 0) n.put(f, m)
                }
                val mg = o.optJSONArray("mg")
                if (mg != null) { val out = JSONArray(); for (i in 0 until minOf(mg.length(), 300)) { val m = mg.optJSONArray(i) ?: continue; if (m.length() != 4) continue; var ok = true; for (j in 0 until 4) { val v = m.optInt(j, -1); if (v < 0 || v >= 1000) ok = false }; if (ok) out.put(m) }; n.put("mg", out) }
            }
            "vo" -> {
                nn("x", "y", "w", "h"); n.put("name", o.optString("name").take(60))
                val cl = o.optJSONArray("cl"); val out = JSONArray(); if (cl != null) for (i in 0 until minOf(cl.length(), 30)) out.put(cl.optString(i).take(24)); n.put("cl", out)
                val rpl = if (o.isNull("rpl")) "" else o.optString("rpl"); if (rpl.isNotEmpty()) n.put("rpl", rpl.take(24))
            }
            "tb" -> {
                nn("x", "y", "w", "h", "s"); cc("c"); if (flag(o, "hd")) n.put("hd", 1)
                val cw = o.optJSONArray("cw"); val cl = o.optJSONArray("cl"); if (cw == null || cl == null || cw.length() == 0 || cl.length() == 0) return null
                val nc = minOf(20, cw.length()); val nr = minOf(60, cl.length())
                fun lim(v: Double, a: Double, b: Double) = minOf(b, maxOf(a, if (v.isNaN()) 0.0 else v))
                n.put("cw", JSONArray().also { for (i in 0 until nc) it.put(lim(cw.optDouble(i, 0.0), 8.0, 3000.0)) })
                n.put("cl", JSONArray().also { for (i in 0 until nr) { val row = cl.optJSONArray(i); val rr = JSONArray(); for (k in 0 until nc) rr.put((if (row == null || row.isNull(k)) "" else row.optString(k)).take(4000)); it.put(rr) } })
                for (f in listOf("rh", "rm")) { val a = o.optJSONArray(f); if (a != null && a.length() == nr) n.put(f, JSONArray().also { for (i in 0 until nr) it.put(lim(a.optDouble(i, 0.0), 0.0, 5000.0)) }) }
            }
            else -> {
                nn("x1", "y1", "x2", "y2", "w"); cc("c")
                if (t == "cn") {
                    n.put("a", if (o.opt("a") is String) o.optString("a") else JSONObject.NULL); n.put("b", if (o.opt("b") is String) o.optString("b") else JSONObject.NULL)
                    n.put("ar", when (o.optInt("ar", 0)) { 2 -> 2; 0 -> 0; else -> 1 }); val st = o.optString("st"); n.put("st", if (st == "e" || st == "c") st else "s")
                    val sa = o.optString("sa"); n.put("sa", if (sa.length == 1 && "trbl".contains(sa)) sa else JSONObject.NULL)
                    val ea = o.optString("ea"); n.put("ea", if (ea.length == 1 && "trbl".contains(ea)) ea else JSONObject.NULL)
                } else {
                    val a = o.optDouble("a", 1.0); if (a > 0 && a < 1) n.put("a", a); cc("fl"); val rd = num(o, "rd"); if (rd > 0) n.put("rd", minOf(100.0, rd)); if (o.optString("cp") == "butt") n.put("cp", "butt")
                }
            }
        }
        if (aud && t != "vo") { val au = o.optJSONArray("au"); if (au != null) { val out = JSONArray(); for (i in 0 until minOf(au.length(), 30)) out.put(au.optString(i).take(24)); n.put("au", out) } }
        val lk = o.optJSONObject("lk")
        if (lk != null) {
            if (lk.optString("t") == "p") n.put("lk", JSONObject().put("t", "p").put("n", maxOf(1, lk.optInt("n", 1))))
            else if (lk.optString("t") == "w") { val u = lk.optString("u"); if ((u.startsWith("https://") || u.startsWith("http://")) && u.length < 2000) n.put("lk", JSONObject().put("t", "w").put("u", u)) }
        }
        return n
    }

    /** the paper of a page, always written the same way (same as the website's lvSet0) */
    fun paper(q: JSONObject): JSONObject {
        val p = JSONObject(); if (flag(q, "mg")) p.put("mg", 1)
        p.put("bg", if (HEX.matches(q.optString("bg"))) q.optString("bg") else "#000000")
        val tp = q.optString("tp"); p.put("tp", if (tp.length == 1 && "bldgt".contains(tp)) tp else "b")
        fun v(k: String, d: Double) = num(q, k).let { if (it == 0.0) d else it }
        p.put("sp", v("sp", 32.0)); p.put("rw", v("rw", 6.0)); p.put("cl", v("cl", 4.0)); p.put("w", minOf(5000.0, num(q, "w"))); p.put("h", minOf(5000.0, num(q, "h")))
        return p
    }
    fun sanePage(q: JSONObject, img: Boolean, aud: Boolean): JSONObject {
        val p = paper(q); val o = JSONArray(); val src = q.optJSONArray("o"); if (src != null) for (i in 0 until src.length()) sane(src.optJSONObject(i), img, aud)?.let { o.put(it) }
        p.put("o", o); return p
    }
    fun inShare(o: JSONObject, img: Boolean, aud: Boolean): Boolean { val t = o.optString("t"); return if (t == "img") img else if (t == "vo") aud else t in TY }

    /** what leaves this device: no big photos inline, no editing helpers */
    fun shareObj(o: JSONObject, img: Boolean, aud: Boolean, rep: Boolean): JSONObject? {
        val t = o.optString("t")
        if (t == "img" && !img) return null
        if (t == "vo" && !aud) return null
        val c = JSONObject(o.toString())
        if (t == "img" && c.has("mid") && c.optString("mid").isNotEmpty() && c.optString("d").length > 60000) c.remove("d")
        c.remove("rv"); c.remove("sb")
        if (t == "vo" && c.has("rpl") && !rep) c.remove("rpl")
        if (t != "vo") { val l = audios(o); if (aud && l.isNotEmpty()) c.put("au", JSONArray(l)) else c.remove("au") }
        return c
    }
    /** the recordings that hang on a thing (old notes hold a single name instead of a list) */
    fun audios(o: JSONObject): List<String> {
        val a = o.opt(if (o.optString("t") == "vo") "cl" else "au")
        return if (a is JSONArray) (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() } else if (a is String && a.isNotEmpty()) listOf(a) else emptyList()
    }
}
