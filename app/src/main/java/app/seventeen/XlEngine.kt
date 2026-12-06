package app.seventeen

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import kotlin.math.*

/** The spreadsheet formula engine, a line-by-line port of the website's, so both give the same answers. */
class XlErr(val e: String) { override fun toString() = e }
object XlU                       // "undefined": an argument that was left out
class XlRg(val r0: Int, val c0: Int, val r1: Int, val c1: Int, val v: List<List<Any?>>)
class XlThrow(val e: String, val err: XlErr? = null) : RuntimeException(e, null, false, false)
class XlParseErr(val kind: String) : RuntimeException(kind, null, false, false)

private class Tk(val k: String, val v: String = "", val a: String = "", val b: String = "", val n: Double = 0.0, val p: Int, val q: Int)
class XlRef(val r: Int, val c: Int, val ac: Boolean, val ar: Boolean)
sealed class XN {
    class Num(val n: Double) : XN(); class Str(val s: String) : XN(); class Bool(val b: Boolean) : XN(); object Empty : XN()
    class Ref(val ref: XlRef) : XN(); class Rng(val r0: Int, val c0: Int, val r1: Int, val c1: Int, val whole: Boolean) : XN()
    class Pc(val x: XN) : XN(); class Neg(val x: XN) : XN(); class Op(val op: String, val l: XN, val r: XN) : XN(); class Fn(val f: String, val a: List<XN>) : XN()
}

interface XlCtx { fun get(r: Int, c: Int): Any?; val maxR: Int; val maxC: Int }

object XlEngine {
    const val MAXR = 500
    const val MAXC = 52
    val D0 = LocalDate.of(1899, 12, 30)
    const val D0MS = -2209161600000.0

    fun colN(s: String): Int { var n = 0; for (ch in s) n = n * 26 + (ch.code - 64); return n - 1 }
    fun colL(n0: Int): String { var s = ""; var n = n0 + 1; while (n > 0) { val m = (n - 1) % 26; s = (65 + m).toChar() + s; n = (n - 1) / 26 }; return s }
    fun keyOf(r: Int, c: Int) = colL(c) + (r + 1)
    private val REFRE = Regex("^(\\$?)([A-Za-z]{1,3})(\\$?)(\\d{1,5})$")
    fun pref(s: String): XlRef? { val m = REFRE.find(s) ?: return null; return XlRef(m.groupValues[4].toInt() - 1, colN(m.groupValues[2].uppercase()), m.groupValues[1].isNotEmpty(), m.groupValues[3].isNotEmpty()) }
    fun isE(v: Any?) = v is XlErr
    private fun fail(e: String): Nothing = throw XlThrow(e)
    private fun thr(x: XlErr): Nothing = throw XlThrow(x.e, x)

    // ---------- dates and numbers
    fun ser(y: Int, m: Int, d: Int): Double = (LocalDate.of(y, 1, 1).plusMonths((m - 1).toLong()).plusDays((d - 1).toLong()).toEpochDay() - D0.toEpochDay()).toDouble()
    fun ymd(s: Double): IntArray { val d = D0.plusDays(floor(s).toLong()); return intArrayOf(d.year, d.monthValue, d.dayOfMonth) }
    private val MN = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

    fun prec(v: Double, p: Int): Double = toPrec(v, p).toDouble()
    private fun toPrec(v: Double, p: Int): BigDecimal = if (v == 0.0) BigDecimal.ZERO else BigDecimal(v).round(MathContext(p, RoundingMode.HALF_UP))
    /** JavaScript's own way of writing a number as text */
    fun jsNum(d: Double): String {
        if (d.isNaN()) return "NaN"; if (d.isInfinite()) return if (d > 0) "Infinity" else "-Infinity"; if (d == 0.0) return "0"
        val a = abs(d); val bd = BigDecimal(d.toString()).stripTrailingZeros()
        if (a >= 1e-6 && a < 1e21) return bd.toPlainString()
        val u = bd.unscaledValue().abs().toString(); val exp = u.length - 1 - bd.scale()
        val mant = if (u.length > 1) u[0] + "." + u.substring(1) else u
        return (if (d < 0) "-" else "") + mant + "e" + (if (exp >= 0) "+" else "-") + abs(exp)
    }
    private fun toExp5(v: Double): String {
        val b = BigDecimal(v).round(MathContext(6, RoundingMode.HALF_UP)); val u = b.unscaledValue().abs().toString().padEnd(6, '0'); val exp = b.precision() - 1 - b.scale()
        return (if (v < 0) "-" else "") + u[0] + "." + u.substring(1, 6) + "e" + (if (exp >= 0) "+" else "-") + abs(exp)
    }
    fun gen(v: Any?): String {
        if (v !is Double) return jsStr(v)
        if (v.isNaN() || v.isInfinite()) return "#NUM!"
        if (v == 0.0) return "0"
        val a = abs(v)
        if (a >= 1e11 || a < 1e-9) return toExp5(v).replaceFirst(Regex("\\.?0+e"), "e").replaceFirst("e", "E")
        return jsNum(toPrec(v, 11).toDouble())
    }
    fun jsStr(v: Any?): String = when (v) { null -> "null"; is Double -> jsNum(v); is Boolean -> v.toString(); else -> v.toString() }
    fun rnd(x: Double, n: Int, mode: String? = null): Double {
        val p = 10.0.pow(n); val y = toPrec(abs(x) * p, 15).toDouble()
        val r = when (mode) { "up" -> ceil(y - 1e-9); "down" -> floor(y + 1e-9); else -> Math.floor(y + 0.5) }
        return sign(x) * r / p
    }
    private fun toFixed(v: Double, dec: Int) = BigDecimal(v).setScale(dec, RoundingMode.HALF_UP).toPlainString()
    fun fmtNum(v0: Double, f: String?): String {
        if (f == null || f == "" || f == "General") return gen(v0)
        var v = v0
        val dm = Regex("[ymd]", RegexOption.IGNORE_CASE).containsMatchIn(f.replace(Regex("\"[^\"]*\""), "")) && !Regex("[0#]").containsMatchIn(f)
        if (dm) {
            val (y, m, d) = ymd(v).toList()
            var s = f.replace(Regex("yyyy", RegexOption.IGNORE_CASE), y.toString()).replace(Regex("yy", RegexOption.IGNORE_CASE), y.toString().takeLast(2))
                .replace(Regex("mmmm", RegexOption.IGNORE_CASE), MN[m - 1]).replace(Regex("mmm", RegexOption.IGNORE_CASE), MN[m - 1].take(3))
                .replace(Regex("mm", RegexOption.IGNORE_CASE), m.toString().padStart(2, '0')).replace(Regex("dd", RegexOption.IGNORE_CASE), d.toString().padStart(2, '0'))
                .replace(Regex("\\bm\\b", RegexOption.IGNORE_CASE), m.toString()).replace(Regex("\\bd\\b", RegexOption.IGNORE_CASE), d.toString())
            return s
        }
        val mm = Regex("^([^0#.,%]*)([0#.,%]+)(.*)$", RegexOption.DOT_MATCHES_ALL).find(f.replace("\"", "")) ?: return gen(v)
        val pre = mm.groupValues[1]; val core = mm.groupValues[2]; val suf = mm.groupValues[3]
        val pct = core.contains('%'); if (pct) v *= 100
        val dec = (core.split('.').getOrElse(1) { "" }).replace("%", "").length; val th = core.contains(',')
        val x = abs(v); var s = toFixed(rnd(x, dec), dec)
        if (th) s = s.replace(Regex("\\B(?=(\\d{3})+(?!\\d))"), ",")
        if (!core.replace("%", "").contains('0') && !Regex("^0\\.").containsMatchIn(s) && (s.toDoubleOrNull() ?: 1.0) == 0.0 && dec > 0) s = s.replaceFirst(Regex("^0"), "")
        return (if (v < 0 && (s.replace(",", "").toDoubleOrNull() ?: 0.0) != 0.0) "-" else "") + pre + s + (if (pct) "%" else "") + suf
    }

    // ---------- normal distribution
    fun ncdf(x: Double): Double {
        val X = abs(x); val C: Double
        if (X > 37) C = 0.0 else {
            val ex = exp(-X * X / 2)
            if (X < 7.07106781186547) {
                var b = 3.52624965998911E-02 * X + 0.700383064443688; b = b * X + 6.37396220353165; b = b * X + 33.912866078383; b = b * X + 112.079291497871; b = b * X + 221.213596169931; b = b * X + 220.206867912376
                var c = ex * b
                b = 8.83883476483184E-02 * X + 1.75566716318264; b = b * X + 16.064177579207; b = b * X + 86.7807322029461; b = b * X + 296.564248779674; b = b * X + 637.333633378831; b = b * X + 793.826512519948; b = b * X + 440.413735824752
                C = c / b
            } else { var b = X + 0.65; b = X + 4 / b; b = X + 3 / b; b = X + 2 / b; b = X + 1 / b; C = ex / b / 2.506628274631 }
        }
        return if (x > 0) 1 - C else C
    }
    fun ninv(p: Double): Double {
        if (p <= 0 || p >= 1) return Double.NaN
        val a = doubleArrayOf(-3.969683028665376e+01, 2.209460984245205e+02, -2.759285104469687e+02, 1.383577518672690e+02, -3.066479806614716e+01, 2.506628277459239e+00)
        val b = doubleArrayOf(-5.447609879822406e+01, 1.615858368580409e+02, -1.556989798598866e+02, 6.680131188771972e+01, -1.328068155288572e+01)
        val c = doubleArrayOf(-7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e+00, -2.549732539343734e+00, 4.374664141464968e+00, 2.938163982698783e+00)
        val d = doubleArrayOf(7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e+00, 3.754408661907416e+00)
        var x: Double
        if (p < 0.02425) { val q = sqrt(-2 * ln(p)); x = (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1) }
        else if (p > 1 - 0.02425) { val q = sqrt(-2 * ln(1 - p)); x = -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1) }
        else { val q = p - .5; val r = q * q; x = (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q / (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1) }
        for (i in 0 until 2) { val e = ncdf(x) - p; val u = e * 2.5066282746310002 * exp(x * x / 2); x = x - u / (1 + x * u / 2) }
        return x
    }

    // ---------- finance
    private fun pvf(r: Double, n: Double, pm: Double, fv: Double, ty: Double) = if (r == 0.0) -(fv + pm * n) else -(fv + pm * (1 + r * ty) * ((1 + r).pow(n) - 1) / r) / (1 + r).pow(n)
    private fun fvf(r: Double, n: Double, pm: Double, pv: Double, ty: Double) = if (r == 0.0) -(pv + pm * n) else -(pv * (1 + r).pow(n) + pm * (1 + r * ty) * ((1 + r).pow(n) - 1) / r)
    private fun pmtf(r: Double, n: Double, pv: Double, fv: Double, ty: Double) = if (r == 0.0) -(pv + fv) / n else -(r * (pv * (1 + r).pow(n) + fv)) / ((1 + r * ty) * ((1 + r).pow(n) - 1))
    private fun ipmtf(r: Double, per: Double, n: Double, pv: Double, fv: Double, ty: Double): Double { val p = pmtf(r, n, pv, fv, ty); if (ty == 1.0) { if (per == 1.0) return 0.0; return fvf(r, per - 2, p, pv, 1.0) * r }; return fvf(r, per - 1, p, pv, 0.0) * r }
    private fun root(f: (Double) -> Double, g0: Double, df: ((Double) -> Double)? = null): Double? {
        var x = g0
        for (i in 0 until 100) {
            val y = f(x); if (!y.isFinite()) break
            val d = if (df != null) df(x) else (f(x + 1e-7) - y) / 1e-7
            if (d == 0.0 || d.isNaN() || !d.isFinite()) break
            val nx = x - y / d
            if (abs(nx - x) < 1e-12 * max(1.0, abs(x))) { x = nx; return if (x.isFinite()) x else null }
            x = nx
        }
        return null
    }
    private fun bis(f: (Double) -> Double, lo: Double, hi: Double): Double? {
        var a = lo; var b = hi; var fa = f(a); val fb = f(b)
        if (!fa.isFinite() || !fb.isFinite() || fa * fb > 0) return null
        for (i in 0 until 300) { val m = (a + b) / 2; val fm = f(m); if (fa * fm <= 0) { b = m } else { a = m; fa = fm }; if (abs(b - a) < 1e-14) break }
        return (a + b) / 2
    }
    private fun irrf(v: List<Double>, guess: Double): Double? {
        if (!(v.any { it > 0 } && v.any { it < 0 })) return null
        val f = { r: Double -> var s = 0.0; for (i in v.indices) s += v[i] / (1 + r).pow(i); s }
        val df = { r: Double -> var s = 0.0; for (i in 1 until v.size) s -= i * v[i] / (1 + r).pow(i + 1); s }
        var r = root(f, guess, df); if (r != null && r > -1) return r
        for ((lo, hi) in listOf(-.99 to .5, .5 to 5.0, 5.0 to 100.0, -.999999 to -.99)) { r = bis(f, lo, hi); if (r != null) return r }
        return null
    }
    private fun xnpvf(r: Double, v: List<Double>, d: List<Double>): Double { var s = 0.0; for (i in v.indices) s += v[i] / (1 + r).pow((d[i] - d[0]) / 365); return s }
    private fun xirrf(v: List<Double>, d: List<Double>, guess: Double): Double? {
        if (!(v.any { it > 0 } && v.any { it < 0 })) return null
        val f = { r: Double -> xnpvf(r, v, d) }
        var r = root(f, guess); if (r != null && r > -1) return r
        for ((lo, hi) in listOf(-.99 to .5, .5 to 5.0, 5.0 to 100.0)) { r = bis(f, lo, hi); if (r != null) return r }
        return null
    }

    // ---------- reading a formula
    private fun tok(s: String): List<Tk> {
        val t = ArrayList<Tk>(); var i = 0; val n = s.length
        val refRe = Regex("^\\$?[A-Za-z]{1,3}\\$?\\d{1,5}(?![A-Za-z0-9_.(])")
        val rngTail = Regex("^:\\$?[A-Za-z]{1,3}\\$?\\d{1,5}(?![A-Za-z0-9_.(])")
        val colRe = Regex("^\\$?[A-Za-z]{1,3}:\\$?[A-Za-z]{1,3}(?![A-Za-z0-9_.(])")
        val idRe = Regex("^[A-Za-z_][A-Za-z0-9_.]*")
        val numRe = Regex("^(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?")
        while (i < n) {
            val c = s[i]
            if (c == ' ' || c == '\t' || c == '\n') { i++; continue }
            if (c == '"') { var j = i + 1; val sb = StringBuilder(); while (true) { if (j >= n) throw XlParseErr("syntax"); if (s[j] == '"') { if (j + 1 < n && s[j + 1] == '"') { sb.append('"'); j += 2; continue }; break }; sb.append(s[j++]) }; t.add(Tk("s", v = sb.toString(), p = i, q = j + 1)); i = j + 1; continue }
            if (c.isDigit() || c == '.') { val m = numRe.find(s.substring(i)) ?: throw XlParseErr("syntax"); t.add(Tk("n", n = m.value.toDouble(), p = i, q = i + m.value.length)); i += m.value.length; continue }
            if (c.isLetter() && c.code < 128 || c == '_' || c == '$') {
                val rest = s.substring(i)
                var m = refRe.find(rest)
                if (m != null) {
                    val r2 = rngTail.find(rest.substring(m.value.length))
                    if (r2 != null) { t.add(Tk("rng", a = m.value, b = r2.value.substring(1), p = i, q = i + m.value.length + r2.value.length)); i += m.value.length + r2.value.length }
                    else { t.add(Tk("ref", v = m.value, p = i, q = i + m.value.length)); i += m.value.length }
                    continue
                }
                m = colRe.find(rest)
                if (m != null) { val (a, b) = m.value.split(":"); t.add(Tk("col", a = a, b = b, p = i, q = i + m.value.length)); i += m.value.length; continue }
                m = idRe.find(rest) ?: throw XlParseErr("syntax"); t.add(Tk("id", v = m.value, p = i, q = i + m.value.length)); i += m.value.length; continue
            }
            val two = if (i + 2 <= n) s.substring(i, i + 2) else ""
            if (two == "<=" || two == ">=" || two == "<>") { t.add(Tk("op", v = two, p = i, q = i + 2)); i += 2; continue }
            if ("+-*/^&=<>(),;%".indexOf(c) >= 0) { t.add(Tk("op", v = if (c == ';') "," else c.toString(), p = i, q = i + 1)); i++; continue }
            throw XlParseErr("syntax")
        }
        return t
    }
    private val PC = HashMap<String, XN>()
    fun parse(src: String): XN {
        PC[src]?.let { return it }
        val T = tok(src); var i = 0
        fun isop(v: String) = i < T.size && T[i].k == "op" && T[i].v == v
        lateinit var cmp: () -> XN
        fun prim(): XN {
            val t = T.getOrNull(i++) ?: throw XlParseErr("syntax")
            when (t.k) {
                "n" -> return XN.Num(t.n); "s" -> return XN.Str(t.v)
                "ref" -> return XN.Ref(pref(t.v)!!)
                "rng" -> { val a = pref(t.a)!!; val b = pref(t.b)!!; return XN.Rng(min(a.r, b.r), min(a.c, b.c), max(a.r, b.r), max(a.c, b.c), false) }
                "col" -> { val a = colN(t.a.replace("$", "").uppercase()); val b = colN(t.b.replace("$", "").uppercase()); return XN.Rng(0, min(a, b), MAXR - 1, max(a, b), true) }
                "id" -> {
                    if (isop("(")) {
                        i++; val a = ArrayList<XN>()
                        if (isop(")")) { i++; return XN.Fn(t.v.uppercase(), a) }
                        while (true) {
                            if (isop(",")) { a.add(XN.Empty); i++; if (isop(")")) { a.add(XN.Empty); i++; break }; continue }
                            if (isop(")")) { i++; break }
                            a.add(cmp())
                            if (isop(",")) { i++; if (isop(")")) { a.add(XN.Empty); i++; break }; continue }
                            if (isop(")")) { i++; break }
                            throw XlParseErr("syntax")
                        }
                        return XN.Fn(t.v.uppercase(), a)
                    }
                    val u = t.v.uppercase(); if (u == "TRUE") return XN.Bool(true); if (u == "FALSE") return XN.Bool(false); throw XlParseErr("name")
                }
                "op" -> if (t.v == "(") { val x = cmp(); if (!isop(")")) throw XlParseErr("syntax"); i++; return x }
            }
            throw XlParseErr("syntax")
        }
        fun post(): XN { var x = prim(); while (isop("%")) { i++; x = XN.Pc(x) }; return x }
        fun un(): XN { if (isop("-")) { i++; return XN.Neg(un()) }; if (isop("+")) { i++; return un() }; return post() }
        fun pw(): XN { var x = un(); while (isop("^")) { i++; x = XN.Op("^", x, un()) }; return x }
        fun mul(): XN { var x = pw(); while (isop("*") || isop("/")) { val o = T[i++].v; x = XN.Op(o, x, pw()) }; return x }
        fun add(): XN { var x = mul(); while (isop("+") || isop("-")) { val o = T[i++].v; x = XN.Op(o, x, mul()) }; return x }
        fun cat(): XN { var x = add(); while (isop("&")) { i++; x = XN.Op("&", x, add()) }; return x }
        cmp = { var x = cat(); while (i < T.size && T[i].k == "op" && T[i].v in listOf("=", "<>", "<", ">", "<=", ">=")) { val o = T[i++].v; x = XN.Op(o, x, cat()) }; x }
        val ast = cmp()
        if (i < T.size) throw XlParseErr("syntax")
        if (PC.size > 3000) PC.clear(); PC[src] = ast
        return ast
    }

    /** shift the relative references of a formula (copy/paste, fill) */
    fun shiftF(f: String, dr: Int, dc: Int): String {
        if (f.isEmpty() || f[0] != '=') return f
        val T = try { tok(f.substring(1)) } catch (e: Exception) { return f }
        val reA = Regex("^(\\$?)([A-Za-z]{1,3})(\\$?)(\\d{1,5})$"); val reC = Regex("^(\\$?)([A-Za-z]{1,3})$")
        fun sh(s: String): String { val m = reA.find(s) ?: return s; var c = colN(m.groupValues[2].uppercase()); var r = m.groupValues[4].toInt() - 1; if (m.groupValues[1].isEmpty()) c += dc; if (m.groupValues[3].isEmpty()) r += dr; if (c < 0 || r < 0 || c >= MAXC * 2 || r >= 99999) return "#REF!"; return m.groupValues[1] + colL(c) + m.groupValues[3] + (r + 1) }
        fun shc(s: String): String { val m = reC.find(s) ?: return s; var c = colN(m.groupValues[2].uppercase()); if (m.groupValues[1].isEmpty()) c += dc; if (c < 0) return "#REF!"; return m.groupValues[1] + colL(c) }
        val sb = StringBuilder(); var last = 0; val src = f.substring(1)
        for (t in T) {
            val rep: String? = when (t.k) { "ref" -> sh(t.v); "rng" -> sh(t.a) + ":" + sh(t.b); "col" -> shc(t.a) + ":" + shc(t.b); else -> null }
            if (rep != null) { sb.append(src, last, t.p).append(rep); last = t.q }
        }
        return "=" + sb + src.substring(last)
    }

    // ---------- the engine
    private val NUMRE = Regex("^[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?$")
    private val THOU = Regex("^[+-]?\\d{1,3}(,\\d{3})+(\\.\\d+)?$")
    private val PCT = Regex("^[+-]?(\\d+\\.?\\d*|\\.\\d+)%$")
    /** What a typed-in cell means: a number, true/false, or text. Text that starts with ' is shown without it. */
    fun lit(raw: Any?): Any? {
        if (raw == null) return null
        if (raw is Double || raw is Boolean || raw is XlErr || raw is XlRg) return raw
        val s = raw.toString(); if (s.isEmpty()) return null; if (s[0] == '\'') return s.substring(1)
        val t = s.trim()
        if (NUMRE.matches(t)) return t.toDouble()
        if (THOU.matches(t)) return t.replace(",", "").toDouble()
        if (PCT.matches(t)) return t.dropLast(1).toDouble() / 100
        if (t.equals("true", true)) return true; if (t.equals("false", true)) return false
        return s
    }
    private fun ty(x: Any?) = when (x) { is Double -> "number"; is String -> "string"; is Boolean -> "boolean"; else -> "object" }

    fun ctxOf(cells: Map<String, String>): XlCtx = Ctx(cells)

    private class Ctx(val cells: Map<String, String>) : XlCtx {
        val memo = HashMap<String, Any?>(); val stack = HashSet<String>()
        override var maxR = -1; override var maxC = -1
        val NOERR = setOf("ISERROR", "ISNA", "ISNUMBER", "ISTEXT", "ISBLANK", "ISLOGICAL", "COUNT", "COUNTA", "COUNTBLANK", "IFERROR", "IFNA", "COUNTIF", "COUNTIFS")
        init { for ((k, v) in cells) { if (v.isEmpty()) continue; val m = REFRE.find(k); if (m != null) { maxR = max(maxR, m.groupValues[4].toInt() - 1); maxC = max(maxC, colN(m.groupValues[2].uppercase())) } } }
        override fun get(r: Int, c: Int): Any? {
            if (r < 0 || c < 0 || r >= 99999) return XlErr("#REF!")
            val k = keyOf(r, c); if (memo.containsKey(k)) return memo[k]
            val raw = cells[k]; var v: Any?
            if (raw != null && raw.length > 1 && raw[0] == '=') {
                if (k in stack) return XlErr("#CIRC!")
                stack.add(k)
                v = try { ev(parse(raw.substring(1))) }
                catch (e: XlParseErr) { XlErr("#NAME?") }
                catch (e: XlThrow) { e.err ?: XlErr(e.e) }
                catch (e: StackOverflowError) { XlErr("#CIRC!") }
                catch (e: Exception) { XlErr("#VALUE!") }
                stack.remove(k)
                if (v is XlRg) v = if (v.v.size == 1 && v.v[0].size == 1) v.v[0][0] else XlErr("#VALUE!")
                if (v === XlU) v = null
            } else v = lit(raw)
            memo[k] = v; return v
        }
        fun rg(r0: Int, c0: Int, r1x: Int, c1: Int, whole: Boolean): XlRg { var r1 = r1x; if (whole) r1 = min(r1, max(maxR, 0)); val v = ArrayList<List<Any?>>(); for (r in r0..r1) { val row = ArrayList<Any?>(); for (c in c0..c1) row.add(get(r, c)); v.add(row) }; return XlRg(r0, c0, r1, c1, v) }
        fun sc(v: Any?): Any? { if (v is XlRg) { if (v.v.size == 1 && v.v[0].size == 1) return v.v[0][0]; fail("#VALUE!") }; return v }
        fun ck(v: Any?): Any? { if (v is XlErr) thr(v); return v }
        fun num(v0: Any?): Double { val v = ck(sc(v0)); if (v == null || v === XlU) return 0.0; if (v is Boolean) return if (v) 1.0 else 0.0; if (v is Double) return v; val x = lit(v.toString().trim()); if (x is Double) return x; fail("#VALUE!") }
        fun str(v0: Any?): String { val v = ck(sc(v0)); if (v == null || v === XlU) return ""; if (v is Boolean) return if (v) "TRUE" else "FALSE"; if (v is Double) return gen(v); return v.toString() }
        fun bool(v0: Any?): Boolean { val v = ck(sc(v0)); if (v == null || v === XlU) return false; if (v is Boolean) return v; if (v is Double) return v != 0.0; val s = v.toString(); if (s.equals("true", true)) return true; if (s.equals("false", true)) return false; fail("#VALUE!") }
        fun ints(v: Any?, d: Int): Int = if (v === XlU) d else num(v).let { if (it.isNaN()) 0 else it.toInt().let { _ -> (if (it < 0) ceil(it) else floor(it)).toInt() } }
        fun ints1(v: Any?): Int = ints(v, 0)
        fun nn(v: Any?, d: Double) = if (v === XlU) d else num(v)
        fun nums(args: List<Any?>): List<Double> {
            val o = ArrayList<Double>()
            for (a in args) {
                if (a === XlU) continue
                if (a is XlRg) { for (row in a.v) for (x in row) { if (x is XlErr) thr(x); if (x is Double) o.add(x) } }
                else { val x = ck(a); if (x == null) continue; if (x is Boolean) o.add(if (x) 1.0 else 0.0) else if (x is Double) o.add(x) else { val y = lit(x.toString().trim()); if (y is Double) o.add(y) else fail("#VALUE!") } }
            }
            return o
        }
        fun flat(a: Any?): List<Any?> { val o = ArrayList<Any?>(); if (a is XlRg) { for (row in a.v) o.addAll(row) } else o.add(a); return o }
        fun rv(a: Any?): XlRg { if (a !is XlRg) fail("#VALUE!"); return a }
        fun cmpv(a0: Any?, b0: Any?): Int {
            var a = a0; var b = b0
            fun t(x: Any?) = when (x) { null -> 0; is Double -> 1; is String -> 2; else -> 3 }
            if (a == null && b != null) a = if (b is String) "" else if (b is Boolean) false else 0.0
            if (b == null && a != null) b = if (a is String) "" else if (a is Boolean) false else 0.0
            if (a == null && b == null) return 0
            val ta = t(a); val tb = t(b); if (ta != tb) return if (ta < tb) -1 else 1
            if (ta == 2) { a = (a as String).lowercase(); b = (b as String).lowercase(); return jsCmp(a, b) }
            if (ta == 1) { val x = a as Double; val y = b as Double; return if (x < y) -1 else if (x > y) 1 else 0 }
            val x = if (a as Boolean) 1 else 0; val y = if (b as Boolean) 1 else 0; return x.compareTo(y)
        }
        fun jsCmp(a: String, b: String): Int { val n = min(a.length, b.length); for (i in 0 until n) { if (a[i] != b[i]) return if (a[i] < b[i]) -1 else 1 }; return if (a.length < b.length) -1 else if (a.length > b.length) 1 else 0 }
        fun crit(c0: Any?): (Any?) -> Boolean {
            val c = ck(sc(c0))
            if (c is Double || c is Boolean) return { x -> (ty(x) == ty(c) && x == c) || (c is Double && x is String && lit(x) == c) }
            var s = if (c == null) "" else c.toString(); var op = "="
            val m = Regex("^(<=|>=|<>|<|>|=)(.*)$", RegexOption.DOT_MATCHES_ALL).find(s)
            if (m != null) { op = m.groupValues[1]; s = m.groupValues[2] }
            val n = lit(s.trim())
            val wild = (s.contains('*') || s.contains('?')) && (op == "=" || op == "<>")
            val re = if (wild) { val sb = StringBuilder("^"); for (ch in s) when { ch == '*' -> sb.append(".*"); ch == '?' -> sb.append("."); ".+^\${}()|[]\\".indexOf(ch) >= 0 -> sb.append('\\').append(ch); else -> sb.append(ch) }; sb.append("$"); Regex(sb.toString(), setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)) } else null
            return fun(x: Any?): Boolean {
                if (isE(x)) return false
                val r: Int
                if (n is Double && re == null) {
                    if (x !is Double) { return op == "<>" }
                    val d = x - n; r = if (d < 0) -1 else if (d > 0) 1 else 0
                } else if (re != null) { val t = if (x == null) "" else jsStr2(x); val mt = re.matches(t); return if (op == "=") mt else !mt }
                else {
                    if (x is Double || x is Boolean) { return op == "<>" }
                    val a = (if (x == null) "" else x.toString()).lowercase(); val b = s.lowercase(); r = jsCmp(a, b)
                }
                return when (op) { "=" -> r == 0; "<>" -> r != 0; "<" -> r < 0; ">" -> r > 0; "<=" -> r <= 0; else -> r >= 0 }
            }
        }
        fun jsStr2(x: Any?) = if (x is Double) jsNum(x) else x.toString()
        fun arr1(a: Any?) = flat(a).filterIsInstance<Double>()
        class Lin(val n: Int, val mx: Double, val my: Double, val sxx: Double, val sxy: Double, val syy: Double)
        fun lin(ys0: Any?, xs0: Any?): Lin {
            val ys = flat(ys0); val xs = flat(xs0); if (ys.size != xs.size) fail("#N/A")
            val p = ArrayList<DoubleArray>(); for (i in ys.indices) if (ys[i] is Double && xs[i] is Double) p.add(doubleArrayOf(xs[i] as Double, ys[i] as Double))
            if (p.size < 2) fail("#DIV/0!")
            val n = p.size; val mx = p.sumOf { it[0] } / n; val my = p.sumOf { it[1] } / n
            var sxx = 0.0; var sxy = 0.0; var syy = 0.0
            for (q in p) { sxx += (q[0] - mx).pow(2); sxy += (q[0] - mx) * (q[1] - my); syy += (q[1] - my).pow(2) }
            if (sxx == 0.0) fail("#DIV/0!")
            return Lin(n, mx, my, sxx, sxy, syy)
        }
        fun varf(a: List<Any?>, pop: Boolean): Double { val v = nums(a); val n = v.size; if (n < (if (pop) 1 else 2)) fail("#DIV/0!"); val m = v.sum() / n; return v.sumOf { (it - m).pow(2) } / (if (pop) n else n - 1) }
        fun mif(sumR: XlRg?, pairs: List<Pair<XlRg, Any?>>): List<Any?> {
            val out = ArrayList<Any?>(); val R0 = pairs[0].first; val h = R0.v.size; val w = R0.v[0].size
            for ((r, _) in pairs) if (r.v.size != h || r.v[0].size != w) fail("#VALUE!")
            if (sumR != null && (sumR.v.size != h || sumR.v[0].size != w)) fail("#VALUE!")
            val ps = pairs.map { it.first to crit(it.second) }
            for (i in 0 until h) for (j in 0 until w) { if (ps.all { (r, f) -> f(r.v[i][j]) }) out.add(if (sumR != null) sumR.v[i][j] else R0.v[i][j]) }
            return out
        }
        fun p1(a: List<Any?>, i: Int): Any? = if (i < a.size) a[i] else XlU
        fun tbl(a: Any?): List<List<Any?>> = rv(a).v
        fun isDouble(x: Any?) = x is Double
        fun typeEq(a: Any?, b: Any?) = ty(a) == ty(b)

        val FN: Map<String, (List<Any?>) -> Any?> by lazy { buildFn() }
        fun buildFn(): Map<String, (List<Any?>) -> Any?> {
            val m = HashMap<String, (List<Any?>) -> Any?>()
            fun a0(a: List<Any?>) = p1(a, 0)
            m["SUM"] = { a -> nums(a).sum() }
            m["AVERAGE"] = { a -> val v = nums(a); if (v.isEmpty()) fail("#DIV/0!"); v.sum() / v.size }
            m["MIN"] = { a -> val v = nums(a); if (v.isNotEmpty()) v.min() else 0.0 }
            m["MAX"] = { a -> val v = nums(a); if (v.isNotEmpty()) v.max() else 0.0 }
            m["COUNT"] = { a -> var n = 0; for (x in a) { if (x === XlU) continue; if (x is XlRg) { for (row in x.v) for (y in row) if (y is Double) n++ } else if (!isE(x) && x != null && (x is Double || x is Boolean || lit(x.toString().trim()) is Double)) n++ }; n.toDouble() }
            m["COUNTA"] = { a -> var n = 0; for (x in a) { if (x === XlU) continue; if (x is XlRg) { for (row in x.v) for (y in row) if (y != null && y != "") n++ } else n++ }; n.toDouble() }
            m["COUNTBLANK"] = { a -> var n = 0; for (row in rv(a0(a)).v) for (y in row) if (y == null || y == "") n++; n.toDouble() }
            m["PRODUCT"] = { a -> val v = nums(a); if (v.isNotEmpty()) v.fold(1.0) { s, x -> s * x } else 0.0 }
            m["MEDIAN"] = { a -> val v = nums(a).sorted(); if (v.isEmpty()) fail("#NUM!"); val k = v.size shr 1; if (v.size % 2 == 1) v[k] else (v[k - 1] + v[k]) / 2 }
            m["MODE"] = { a -> val v = nums(a); val c = LinkedHashMap<Double, Int>(); v.forEach { c[it] = (c[it] ?: 0) + 1 }; var b: Double? = null; var bc = 1; for (x in v) { if (c[x]!! > bc) { bc = c[x]!!; b = x } }; b ?: fail("#N/A") }
            m["LARGE"] = { a -> val v = arr1(a0(a)).sortedDescending(); val k = ints1(p1(a, 1)); if (k < 1 || k > v.size) fail("#NUM!"); v[k - 1] }
            m["SMALL"] = { a -> val v = arr1(a0(a)).sorted(); val k = ints1(p1(a, 1)); if (k < 1 || k > v.size) fail("#NUM!"); v[k - 1] }
            m["RANK"] = { a -> val x = num(a0(a)); val v = arr1(p1(a, 1)); val o = nn(p1(a, 2), 0.0); if (!v.contains(x)) fail("#N/A"); (1 + v.count { y -> if (o != 0.0) y < x else y > x }).toDouble() }
            m["STDEV"] = { a -> sqrt(varf(a, false)) }; m["VAR"] = { a -> varf(a, false) }; m["STDEVP"] = { a -> sqrt(varf(a, true)) }; m["VARP"] = { a -> varf(a, true) }
            m["CORREL"] = { a -> val r = lin(a0(a), p1(a, 1)); if (r.syy == 0.0) fail("#DIV/0!"); r.sxy / sqrt(r.sxx * r.syy) }
            m["SLOPE"] = { a -> val r = lin(a0(a), p1(a, 1)); r.sxy / r.sxx }
            m["INTERCEPT"] = { a -> val r = lin(a0(a), p1(a, 1)); r.my - r.sxy / r.sxx * r.mx }
            m["RSQ"] = { a -> val r = lin(a0(a), p1(a, 1)); if (r.syy == 0.0) fail("#DIV/0!"); r.sxy * r.sxy / (r.sxx * r.syy) }
            m["FORECAST"] = { a -> val x = num(a0(a)); val r = lin(p1(a, 1), p1(a, 2)); val b = r.sxy / r.sxx; r.my + b * (x - r.mx) }
            m["ROUND"] = { a -> rnd(num(a0(a)), ints(p1(a, 1), 0)) }; m["ROUNDUP"] = { a -> rnd(num(a0(a)), ints(p1(a, 1), 0), "up") }; m["ROUNDDOWN"] = { a -> rnd(num(a0(a)), ints(p1(a, 1), 0), "down") }
            m["ABS"] = { a -> abs(num(a0(a))) }; m["INT"] = { a -> floor(num(a0(a))) }; m["TRUNC"] = { a -> rnd(num(a0(a)), ints(p1(a, 1), 0), "down") }; m["SIGN"] = { a -> sign(num(a0(a))) }
            m["SQRT"] = { a -> val x = num(a0(a)); if (x < 0) fail("#NUM!"); sqrt(x) }; m["EXP"] = { a -> exp(num(a0(a))) }
            m["LN"] = { a -> val x = num(a0(a)); if (x <= 0) fail("#NUM!"); ln(x) }; m["LOG10"] = { a -> val x = num(a0(a)); if (x <= 0) fail("#NUM!"); log10(x) }
            m["LOG"] = { a -> val x = num(a0(a)); val b = nn(p1(a, 1), 10.0); if (x <= 0 || b <= 0 || b == 1.0) fail("#NUM!"); ln(x) / ln(b) }
            m["POWER"] = { a -> val r = num(a0(a)).pow(num(p1(a, 1))); if (!r.isFinite()) fail(if (r.isNaN()) "#NUM!" else "#DIV/0!"); r }
            m["MOD"] = { a -> val x = num(a0(a)); val y = num(p1(a, 1)); if (y == 0.0) fail("#DIV/0!"); x - y * floor(x / y) }
            m["CEILING"] = { a -> val x = num(a0(a)); val s = nn(p1(a, 1), 1.0); if (s == 0.0) 0.0 else ceil(toPrec(x / s, 14).toDouble()) * s }
            m["FLOOR"] = { a -> val x = num(a0(a)); val s = nn(p1(a, 1), 1.0); if (s == 0.0) 0.0 else floor(toPrec(x / s, 14).toDouble()) * s }
            m["PI"] = { _ -> PI }; m["RAND"] = { _ -> Math.random() }
            m["RANDBETWEEN"] = { a -> val l = num(a0(a)); val h = num(p1(a, 1)); floor(l + Math.random() * (h - l + 1)) }
            m["FACT"] = { a -> val n = floor(num(a0(a))); if (n < 0 || n > 170) fail("#NUM!"); var r = 1.0; var i = 2; while (i <= n) { r *= i; i++ }; r }
            m["SUMPRODUCT"] = { a -> val r = a.map { rv(it) }; val h = r[0].v.size; val w = r[0].v[0].size; for (q in r) if (q.v.size != h || q.v[0].size != w) fail("#VALUE!"); var s = 0.0; for (i in 0 until h) for (j in 0 until w) { var p = 1.0; for (q in r) { val x = q.v[i][j]; if (x is XlErr) thr(x); p *= if (x is Double) x else 0.0 }; s += p }; s }
            m["SUMIF"] = { a -> val R = rv(a0(a)); val S = if (p1(a, 2) !== XlU) rv(p1(a, 2)) else R; val f = crit(p1(a, 1)); var s = 0.0; for (i in R.v.indices) for (j in R.v[0].indices) if (f(R.v[i][j])) { val x = S.v.getOrNull(i)?.getOrNull(j); if (x is XlErr) thr(x); if (x is Double) s += x }; s }
            fun pairsOf(a: List<Any?>, from: Int): List<Pair<XlRg, Any?>> { val p = ArrayList<Pair<XlRg, Any?>>(); var i = from; while (i + 1 < a.size) { p.add(rv(a[i]) to a[i + 1]); i += 2 }; return p }
            m["SUMIFS"] = { a -> mif(rv(a0(a)), pairsOf(a, 1)).filterIsInstance<Double>().sum() }
            m["COUNTIF"] = { a -> val R = rv(a0(a)); val f = crit(p1(a, 1)); var n = 0; for (row in R.v) for (x in row) if (f(x)) n++; n.toDouble() }
            m["COUNTIFS"] = { a -> mif(null, pairsOf(a, 0)).size.toDouble() }
            m["AVERAGEIF"] = { a -> val R = rv(a0(a)); val S = if (p1(a, 2) !== XlU) rv(p1(a, 2)) else R; val f = crit(p1(a, 1)); val v = ArrayList<Double>(); for (i in R.v.indices) for (j in R.v[0].indices) if (f(R.v[i][j])) { val x = S.v.getOrNull(i)?.getOrNull(j); if (x is Double) v.add(x) }; if (v.isEmpty()) fail("#DIV/0!"); v.sum() / v.size }
            m["AVERAGEIFS"] = { a -> val v = mif(rv(a0(a)), pairsOf(a, 1)).filterIsInstance<Double>(); if (v.isEmpty()) fail("#DIV/0!"); v.sum() / v.size }
            m["MAXIFS"] = { a -> val v = mif(rv(a0(a)), pairsOf(a, 1)).filterIsInstance<Double>(); if (v.isNotEmpty()) v.max() else 0.0 }
            m["MINIFS"] = { a -> val v = mif(rv(a0(a)), pairsOf(a, 1)).filterIsInstance<Double>(); if (v.isNotEmpty()) v.min() else 0.0 }
            m["AND"] = { a -> var r = true; var any = false; for (x in a) { if (x === XlU) continue; for (y in flat(x)) { if (y is XlErr) thr(y); if (y == null || y is String) continue; any = true; if (!bool(y)) r = false } }; if (!any) fail("#VALUE!"); r }
            m["OR"] = { a -> var r = false; var any = false; for (x in a) { if (x === XlU) continue; for (y in flat(x)) { if (y is XlErr) thr(y); if (y == null || y is String) continue; any = true; if (bool(y)) r = true } }; if (!any) fail("#VALUE!"); r }
            m["NOT"] = { a -> !bool(a0(a)) }
            m["XOR"] = { a -> flat(a).filter { it != null && it !is String }.fold(false) { s, x -> s != bool(x) } }
            m["TRUE"] = { _ -> true }; m["FALSE"] = { _ -> false }
            m["ISNUMBER"] = { a -> sc(a0(a)) is Double }; m["ISTEXT"] = { a -> sc(a0(a)) is String }; m["ISBLANK"] = { a -> sc(a0(a)).let { it == null || it === XlU } }
            m["ISERROR"] = { a -> isE(sc(a0(a))) }; m["ISNA"] = { a -> val v = sc(a0(a)); v is XlErr && v.e == "#N/A" }; m["ISLOGICAL"] = { a -> sc(a0(a)) is Boolean }
            m["ISEVEN"] = { a -> floor(abs(num(a0(a)))) % 2 == 0.0 }; m["ISODD"] = { a -> floor(abs(num(a0(a)))) % 2 == 1.0 }
            m["LEN"] = { a -> str(a0(a)).length.toDouble() }; m["UPPER"] = { a -> str(a0(a)).uppercase() }; m["LOWER"] = { a -> str(a0(a)).lowercase() }
            m["PROPER"] = { a -> Regex("(^|[^a-z])([a-z])").replace(str(a0(a)).lowercase()) { it.groupValues[1] + it.groupValues[2].uppercase() } }
            m["TRIM"] = { a -> str(a0(a)).trim().replace(Regex("\\s+"), " ") }
            m["LEFT"] = { a -> val n = ints(p1(a, 1), 1); if (n < 0) fail("#VALUE!"); str(a0(a)).take(n) }
            m["RIGHT"] = { a -> val n = ints(p1(a, 1), 1); if (n < 0) fail("#VALUE!"); if (n != 0) str(a0(a)).takeLast(n) else "" }
            m["MID"] = { a -> val s = str(a0(a)); val st = ints1(p1(a, 1)); val n = ints1(p1(a, 2)); if (st < 1 || n < 0) fail("#VALUE!"); val b = st - 1; if (b >= s.length) "" else s.substring(b, min(s.length, b + n)) }
            m["CONCAT"] = { a -> a.joinToString("") { x -> flat(x).joinToString("") { str(it) } } }; m["CONCATENATE"] = { a -> a.joinToString("") { str(it) } }
            m["TEXTJOIN"] = { a -> val d = str(a0(a)); val ig = bool(p1(a, 1)); val v = ArrayList<String>(); for (x in a.drop(2)) for (y in flat(x)) { if (y is XlErr) thr(y); val s = if (y == null) "" else str(y); if (ig && s == "") continue; v.add(s) }; v.joinToString(d) }
            m["SUBSTITUTE"] = { a -> val s = str(a0(a)); val f = str(p1(a, 1)); val t = str(p1(a, 2)); if (f == "") s else if (p1(a, 3) === XlU) s.split(f).joinToString(t) else { val n = ints1(p1(a, 3)); var c = 0; var i = 0; val o = StringBuilder(); while (true) { val j = s.indexOf(f, i); if (j < 0) { o.append(s.substring(i)); break }; c++; o.append(s, i, j).append(if (c == n) t else f); i = j + f.length }; o.toString() } }
            m["REPT"] = { a -> val n = ints1(p1(a, 1)); if (n < 0) fail("#VALUE!"); str(a0(a)).repeat(n) }; m["EXACT"] = { a -> str(a0(a)) == str(p1(a, 1)) }
            m["FIND"] = { a -> val st = max(0, ints(p1(a, 2), 1) - 1); val i = str(p1(a, 1)).indexOf(str(a0(a)), st); if (i < 0) fail("#VALUE!"); (i + 1).toDouble() }
            m["SEARCH"] = { a -> val st = max(0, ints(p1(a, 2), 1) - 1); val i = str(p1(a, 1)).lowercase().indexOf(str(a0(a)).lowercase(), st); if (i < 0) fail("#VALUE!"); (i + 1).toDouble() }
            m["VALUE"] = { a -> val v = sc(a0(a)); if (v is Double) v else { val x = lit(str(v).trim()); if (x is Double) x else fail("#VALUE!") } }
            m["TEXT"] = { a -> val v = sc(a0(a)); if (v is Double) fmtNum(v, str(p1(a, 1))) else str(v) }
            m["VLOOKUP"] = { a ->
                val x = sc(a0(a)); val T = tbl(p1(a, 1)); val c = ints1(p1(a, 2)); val ap = if (p1(a, 3) === XlU) true else bool(p1(a, 3))
                if (x is XlErr) thr(x); if (c < 1 || c > T[0].size) fail("#REF!")
                if (!ap) { var res: Any? = XlU; for (row in T) if (row[0] != null && cmpv(row[0], x) == 0 && typeEq(row[0], x)) { res = ck(row[c - 1]); break }; if (res === XlU) fail("#N/A"); res }
                else { var best = -1; for (i in T.indices) { val y = T[i][0]; if (y == null || !typeEq(y, x)) continue; if (cmpv(y, x) <= 0) best = i else break }; if (best < 0) fail("#N/A"); ck(T[best][c - 1]) }
            }
            m["HLOOKUP"] = { a ->
                val x = sc(a0(a)); val T = tbl(p1(a, 1)); val r = ints1(p1(a, 2)); val ap = if (p1(a, 3) === XlU) true else bool(p1(a, 3))
                if (r < 1 || r > T.size) fail("#REF!"); val h = T[0]
                if (!ap) { var res: Any? = XlU; for (j in h.indices) if (h[j] != null && typeEq(h[j], x) && cmpv(h[j], x) == 0) { res = ck(T[r - 1][j]); break }; if (res === XlU) fail("#N/A"); res }
                else { var best = -1; for (j in h.indices) { if (h[j] == null || !typeEq(h[j], x)) continue; if (cmpv(h[j], x) <= 0) best = j else break }; if (best < 0) fail("#N/A"); ck(T[r - 1][best]) }
            }
            m["INDEX"] = { a -> val T = tbl(a0(a)); var r = ints(p1(a, 1), 0); var c = ints(p1(a, 2), 0); if (T.size == 1 && p1(a, 2) === XlU) { c = r; r = 1 }; if (r == 0) r = 1; if (c == 0) c = 1; if (r < 1 || c < 1 || r > T.size || c > T[0].size) fail("#REF!"); ck(T[r - 1][c - 1]) }
            m["MATCH"] = { a ->
                val x = sc(a0(a)); val v = flat(p1(a, 1)); val t = nn(p1(a, 2), 1.0)
                if (t == 0.0) { var res = -1; for (i in v.indices) if (v[i] != null && typeEq(v[i], x) && cmpv(v[i], x) == 0) { res = i + 1; break }; if (res < 0) fail("#N/A"); res.toDouble() }
                else if (t > 0) { var b = -1; for (i in v.indices) { if (v[i] == null || !typeEq(v[i], x)) continue; if (cmpv(v[i], x) <= 0) b = i else break }; if (b < 0) fail("#N/A"); (b + 1).toDouble() }
                else { var b = -1; for (i in v.indices) { if (v[i] == null || !typeEq(v[i], x)) continue; if (cmpv(v[i], x) >= 0) b = i else break }; if (b < 0) fail("#N/A"); (b + 1).toDouble() }
            }
            m["XLOOKUP"] = { a ->
                val x = sc(a0(a)); val L = flat(p1(a, 1)); val R = rv(p1(a, 2)); val vert = rv(p1(a, 1)).v[0].size == 1
                var res: Any? = XlU
                for (i in L.indices) if (L[i] != null && typeEq(L[i], x) && cmpv(L[i], x) == 0) { res = ck(if (vert) R.v[i][0] else R.v[0][i]); break }
                if (res !== XlU) res else if (p1(a, 3) !== XlU) p1(a, 3) else fail("#N/A")
            }
            m["ROWS"] = { a -> rv(a0(a)).v.size.toDouble() }; m["COLUMNS"] = { a -> rv(a0(a)).v[0].size.toDouble() }
            m["TODAY"] = { _ -> floor((System.currentTimeMillis() - D0MS) / 864e5) }
            m["NOW"] = { _ -> val now = System.currentTimeMillis(); (now + java.util.TimeZone.getDefault().getOffset(now) - D0MS) / 864e5 }
            m["DATE"] = { a -> var y = ints1(a0(a)); val mo = ints1(p1(a, 1)); val d = ints1(p1(a, 2)); if (y < 1900) y += 1900; ser(y, mo, d) }
            m["YEAR"] = { a -> ymd(num(a0(a)))[0].toDouble() }; m["MONTH"] = { a -> ymd(num(a0(a)))[1].toDouble() }; m["DAY"] = { a -> ymd(num(a0(a)))[2].toDouble() }
            m["EDATE"] = { a -> val (y, mo, d) = ymd(num(a0(a))).toList(); val k = ints1(p1(a, 1)); val t = LocalDate.of(y, 1, 1).plusMonths((mo - 1 + k).toLong()); ser(t.year, t.monthValue, min(d, t.lengthOfMonth())) }
            m["EOMONTH"] = { a -> val (y, mo, _) = ymd(num(a0(a))).toList(); val k = ints1(p1(a, 1)); val t = LocalDate.of(y, 1, 1).plusMonths((mo + k - 1).toLong()); ser(t.year, t.monthValue, t.lengthOfMonth()) }
            m["DAYS"] = { a -> floor(num(a0(a))) - floor(num(p1(a, 1))) }
            m["WEEKDAY"] = { a -> val s = floor(num(a0(a))); val t = ints(p1(a, 1), 1); val d = (((s % 7) + 7) % 7 + 6) % 7; (if (t == 2) d + 1 else if (t == 3) d else ((d + 1) % 7) + 1) }
            m["NPV"] = { a -> val r = num(a0(a)); if (r == -1.0) fail("#DIV/0!"); val v = nums(a.drop(1)); var s = 0.0; v.forEachIndexed { i, x -> s += x / (1 + r).pow(i + 1) }; s }
            m["IRR"] = { a -> val v = nums(listOf(a0(a))); irrf(v, nn(p1(a, 1), .1)) ?: fail("#NUM!") }
            m["MIRR"] = { a -> val v = nums(listOf(a0(a))); val fr = num(p1(a, 1)); val rr = num(p1(a, 2)); val n = v.size; if (!(v.any { it > 0 } && v.any { it < 0 })) fail("#DIV/0!"); var pos = 0.0; var neg = 0.0; v.forEachIndexed { i, x -> if (x > 0) pos += x * (1 + rr).pow(n - 1 - i) else neg += x / (1 + fr).pow(i) }; (pos / -neg).pow(1.0 / (n - 1)) - 1 }
            m["XNPV"] = { a -> val r = num(a0(a)); val v = nums(listOf(p1(a, 1))); val d = nums(listOf(p1(a, 2))); if (v.size != d.size) fail("#NUM!"); xnpvf(r, v, d) }
            m["XIRR"] = { a -> val v = nums(listOf(a0(a))); val d = nums(listOf(p1(a, 1))); if (v.size != d.size) fail("#NUM!"); xirrf(v, d, nn(p1(a, 2), .1)) ?: fail("#NUM!") }
            fun ty1(a: List<Any?>, i: Int) = if (nn(p1(a, i), 0.0) != 0.0) 1.0 else 0.0
            m["PMT"] = { a -> pmtf(num(a0(a)), num(p1(a, 1)), num(p1(a, 2)), nn(p1(a, 3), 0.0), ty1(a, 4)) }
            m["PV"] = { a -> pvf(num(a0(a)), num(p1(a, 1)), num(p1(a, 2)), nn(p1(a, 3), 0.0), ty1(a, 4)) }
            m["FV"] = { a -> fvf(num(a0(a)), num(p1(a, 1)), num(p1(a, 2)), nn(p1(a, 3), 0.0), ty1(a, 4)) }
            m["NPER"] = { a -> val r = num(a0(a)); val p = num(p1(a, 1)); val pv = num(p1(a, 2)); val fv = nn(p1(a, 3), 0.0); val t = ty1(a, 4); if (r == 0.0) { if (p == 0.0) fail("#NUM!"); -(pv + fv) / p } else { val x = (p * (1 + r * t) - fv * r) / (p * (1 + r * t) + pv * r); if (!(x > 0) || !x.isFinite()) fail("#NUM!"); ln(x) / ln(1 + r) } }
            m["RATE"] = { a ->
                val n = num(a0(a)); val p = num(p1(a, 1)); val pv = num(p1(a, 2)); val fv = nn(p1(a, 3), 0.0); val t = ty1(a, 4); val g = nn(p1(a, 5), .1)
                val f = { r: Double -> if (r == 0.0) pv + p * n + fv else pv * (1 + r).pow(n) + p * (1 + r * t) * ((1 + r).pow(n) - 1) / r + fv }
                var r0: Double? = root(f, g)
                if (r0 == null || r0 <= -1) { r0 = null; for ((lo, hi) in listOf(-.99 to .5, .5 to 5.0, -.99999 to -.99)) { r0 = bis(f, lo, hi); if (r0 != null) break } }
                r0 ?: fail("#NUM!")
            }
            m["IPMT"] = { a -> val r = num(a0(a)); val per = num(p1(a, 1)); val n = num(p1(a, 2)); if (per < 1 || per > n) fail("#NUM!"); ipmtf(r, per, n, num(p1(a, 3)), nn(p1(a, 4), 0.0), ty1(a, 5)) }
            m["PPMT"] = { a -> val r = num(a0(a)); val per = num(p1(a, 1)); val n = num(p1(a, 2)); val pv = num(p1(a, 3)); val fv = nn(p1(a, 4), 0.0); val t = ty1(a, 5); if (per < 1 || per > n) fail("#NUM!"); pmtf(r, n, pv, fv, t) - ipmtf(r, per, n, pv, fv, t) }
            m["CUMIPMT"] = { a -> val r = num(a0(a)); val n = num(p1(a, 1)); val pv = num(p1(a, 2)); val s = num(p1(a, 3)); val e = num(p1(a, 4)); val t = if (num(p1(a, 5)) != 0.0) 1.0 else 0.0; if (r <= 0 || n <= 0 || pv <= 0 || s < 1 || e < s || e > n) fail("#NUM!"); var x = 0.0; var k = s; while (k <= e) { x += ipmtf(r, k, n, pv, 0.0, t); k++ }; x }
            m["CUMPRINC"] = { a -> val r = num(a0(a)); val n = num(p1(a, 1)); val pv = num(p1(a, 2)); val s = num(p1(a, 3)); val e = num(p1(a, 4)); val t = if (num(p1(a, 5)) != 0.0) 1.0 else 0.0; if (r <= 0 || n <= 0 || pv <= 0 || s < 1 || e < s || e > n) fail("#NUM!"); var x = 0.0; var k = s; while (k <= e) { x += pmtf(r, n, pv, 0.0, t) - ipmtf(r, k, n, pv, 0.0, t); k++ }; x }
            m["EFFECT"] = { a -> val r = num(a0(a)); val k = floor(num(p1(a, 1))); if (r <= 0 || k < 1) fail("#NUM!"); (1 + r / k).pow(k) - 1 }
            m["NOMINAL"] = { a -> val r = num(a0(a)); val k = floor(num(p1(a, 1))); if (r <= 0 || k < 1) fail("#NUM!"); k * ((1 + r).pow(1 / k) - 1) }
            m["RRI"] = { a -> val n = num(a0(a)); val pv = num(p1(a, 1)); val fv = num(p1(a, 2)); if (n <= 0 || pv == 0.0) fail("#NUM!"); (fv / pv).pow(1 / n) - 1 }
            m["SLN"] = { a -> val l = num(p1(a, 2)); if (l == 0.0) fail("#DIV/0!"); (num(a0(a)) - num(p1(a, 1))) / l }
            m["SYD"] = { a -> val c = num(a0(a)); val s = num(p1(a, 1)); val l = num(p1(a, 2)); val p = num(p1(a, 3)); if (l <= 0 || p < 1 || p > l) fail("#NUM!"); (c - s) * (l - p + 1) * 2 / (l * (l + 1)) }
            m["DDB"] = { a -> val c = num(a0(a)); val s = num(p1(a, 1)); val l = num(p1(a, 2)); val p = num(p1(a, 3)); val f = nn(p1(a, 4), 2.0); if (c < 0 || s < 0 || l <= 0 || p < 1 || p > l || f <= 0) fail("#NUM!"); var tot = 0.0; var d = 0.0; var i = 1; while (i <= ceil(p)) { d = min((c - tot) * (f / l), max(c - s - tot, 0.0)); tot += d; i++ }; d }
            m["DB"] = { a -> val c = num(a0(a)); val s = num(p1(a, 1)); val l = num(p1(a, 2)); val p = num(p1(a, 3)); val mo = nn(p1(a, 4), 12.0); if (c < 0 || s < 0 || l <= 0 || p < 1 || mo < 1 || mo > 12 || p > l + (if (mo < 12) 1 else 0)) fail("#NUM!"); val r = rnd(1 - (s / c).pow(1 / l), 3); var tot = 0.0; var d = 0.0; var i = 1; while (i <= p) { d = if (i == 1) c * r * mo / 12 else if (i.toDouble() == l + 1) (c - tot) * r * (12 - mo) / 12 else (c - tot) * r; tot += d; i++ }; d }
            m["NORM.S.DIST"] = { a -> val z = num(a0(a)); if (bool(p1(a, 1))) ncdf(z) else exp(-z * z / 2) / sqrt(2 * PI) }; m["NORMSDIST"] = { a -> ncdf(num(a0(a))) }
            m["NORM.DIST"] = { a -> val x = num(a0(a)); val mu = num(p1(a, 1)); val s = num(p1(a, 2)); if (s <= 0) fail("#NUM!"); val z = (x - mu) / s; if (bool(p1(a, 3))) ncdf(z) else exp(-z * z / 2) / sqrt(2 * PI) / s }; m["NORMDIST"] = m["NORM.DIST"]!!
            m["NORM.S.INV"] = { a -> val p = num(a0(a)); if (p <= 0 || p >= 1) fail("#NUM!"); ninv(p) }; m["NORMSINV"] = m["NORM.S.INV"]!!
            m["NORM.INV"] = { a -> val p = num(a0(a)); val mu = num(p1(a, 1)); val s = num(p1(a, 2)); if (p <= 0 || p >= 1 || s <= 0) fail("#NUM!"); mu + s * ninv(p) }; m["NORMINV"] = m["NORM.INV"]!!
            m["STDEV.S"] = m["STDEV"]!!; m["STDEV.P"] = m["STDEVP"]!!; m["VAR.S"] = m["VAR"]!!; m["VAR.P"] = m["VARP"]!!; m["MODE.SNGL"] = m["MODE"]!!
            m["FORECAST.LINEAR"] = m["FORECAST"]!!; m["AVERAGEA"] = m["AVERAGE"]!!; m["RANK.EQ"] = m["RANK"]!!
            return m
        }

        fun ev(n: XN): Any? {
            when (n) {
                is XN.Num -> return n.n; is XN.Str -> return n.s; is XN.Bool -> return n.b; is XN.Empty -> return XlU
                is XN.Ref -> return get(n.ref.r, n.ref.c)
                is XN.Rng -> { if ((n.r1 - n.r0 + 1).toLong() * (n.c1 - n.c0 + 1) > 60000) fail("#VALUE!"); return rg(n.r0, n.c0, n.r1, n.c1, n.whole) }
                is XN.Pc -> return num(ev(n.x)) / 100
                is XN.Neg -> { val x = ev(n.x); return -num(x) }
                is XN.Op -> {
                    val o = n.op
                    if (o == "&") return str(ev(n.l)) + str(ev(n.r))
                    if (o == "=" || o == "<>" || o == "<" || o == ">" || o == "<=" || o == ">=") {
                        val a = ck(sc(ev(n.l))); val b = ck(sc(ev(n.r))); val c = cmpv(a, b)
                        return when (o) { "=" -> c == 0; "<>" -> c != 0; "<" -> c < 0; ">" -> c > 0; "<=" -> c <= 0; else -> c >= 0 }
                    }
                    val a = num(ev(n.l)); val b = num(ev(n.r)); val r: Double
                    if (o == "+") r = a + b else if (o == "-") r = a - b else if (o == "*") r = a * b
                    else if (o == "/") { if (b == 0.0) fail("#DIV/0!"); r = a / b }
                    else { if (a == 0.0 && b < 0) fail("#DIV/0!"); r = a.pow(b); if (r.isNaN()) fail("#NUM!") }
                    if (!r.isFinite()) fail("#NUM!"); return r
                }
                is XN.Fn -> {
                    val f = n.f; val A = n.a
                    when (f) {
                        "IF" -> { if (A.size < 2 || A.size > 3) fail("#VALUE!"); val c = bool(ev(A[0])); if (c) return if (A[1] is XN.Empty) 0.0 else ev(A[1]); return if (A.size > 2) (if (A[2] is XN.Empty) 0.0 else ev(A[2])) else false }
                        "IFERROR" -> { val v = try { sc(ev(A[0])) } catch (e: XlThrow) { return ev(A[1]) }; if (isE(v)) return ev(A[1]); return v }
                        "IFNA" -> { val v = try { sc(ev(A[0])) } catch (e: XlThrow) { if (e.e == "#N/A") return ev(A[1]); throw e }; if (v is XlErr && v.e == "#N/A") return ev(A[1]); return v }
                        "IFS" -> { var i = 0; while (i + 1 < A.size) { if (bool(ev(A[i]))) return ev(A[i + 1]); i += 2 }; fail("#N/A") }
                        "CHOOSE" -> { val x = num(ev(A[0])); val i = if (x < 0) ceil(x).toInt() else floor(x).toInt(); if (i < 1 || i >= A.size) fail("#VALUE!"); return ev(A[i]) }
                        "SWITCH" -> { val x = sc(ev(A[0])); var i = 1; while (i + 1 < A.size) { if (cmpv(x, sc(ev(A[i]))) == 0) return ev(A[i + 1]); i += 2 }; if (i < A.size) return ev(A[i]); fail("#N/A") }
                        "ROW" -> { val q = A.getOrNull(0); return when (q) { is XN.Ref -> (q.ref.r + 1).toDouble(); is XN.Rng -> (q.r0 + 1).toDouble(); else -> fail("#VALUE!") } }
                        "COLUMN" -> { val q = A.getOrNull(0); return when (q) { is XN.Ref -> (q.ref.c + 1).toDouble(); is XN.Rng -> (q.c0 + 1).toDouble(); else -> fail("#VALUE!") } }
                    }
                    val fn = FN[f] ?: fail("#NAME?")
                    val args = A.map { if (it is XN.Empty) XlU else ev(it) }
                    if (f !in NOERR) for (x in args) if (x is XlErr) thr(x)
                    return fn(args)
                }
            }
        }
    }
}
