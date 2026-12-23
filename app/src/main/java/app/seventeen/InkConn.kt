package app.seventeen

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.util.Base64
import org.json.JSONObject
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.*

/** Connectors (straight, elbow, curved) that stay glued to the shapes they join. */
object InkConn {
    var lookup: (String) -> JSONObject? = { null }
    class P2(val k: String, val a: FloatArray, val b: FloatArray, val pts: List<FloatArray>, val c1: FloatArray?, val c2: FloatArray?, val ea: Float, val sa2: Float)
    private val SD = mapOf("t" to floatArrayOf(0f, -1f), "b" to floatArrayOf(0f, 1f), "l" to floatArrayOf(-1f, 0f), "r" to floatArrayOf(1f, 0f))
    fun ctr(o: JSONObject): FloatArray { val b = InkDraw.boundsR(o); return floatArrayOf(b.centerX(), b.centerY()) }
    fun sideP(o: JSONObject, sd: String): FloatArray { val b = InkDraw.boundsR(o); return when (sd) { "t" -> floatArrayOf(b.centerX(), b.top); "b" -> floatArrayOf(b.centerX(), b.bottom); "l" -> floatArrayOf(b.left, b.centerY()); else -> floatArrayOf(b.right, b.centerY()) } }
    fun edge(o: JSONObject, t: FloatArray): FloatArray {
        val b = InkDraw.boundsR(o); val c = ctr(o); val dx = t[0] - c[0]; val dy = t[1] - c[1]
        if (dx == 0f && dy == 0f) return c
        val k = min(b.width() / 2 / abs(if (dx == 0f) 1e-9f else dx), b.height() / 2 / abs(if (dy == 0f) 1e-9f else dy))
        return floatArrayOf(c[0] + dx * k, c[1] + dy * k)
    }
    fun autoSide(o: JSONObject, t: FloatArray): String {
        val c = ctr(o); val b = InkDraw.boundsR(o); val dx = t[0] - c[0]; val dy = t[1] - c[1]
        return if (abs(dx) * b.height() > abs(dy) * b.width()) (if (dx > 0) "r" else "l") else (if (dy > 0) "b" else "t")
    }
    fun nearSide(o: JSONObject, x: Float, y: Float, z: Float): String? { for (sd in listOf("t", "r", "b", "l")) { val q = sideP(o, sd); if (hypot(x - q[0], y - q[1]) <= 16 / z) return sd }; return null }

    /** the website writes "no side chosen" as null, which must not be read as the word "null" */
    private fun str(o: JSONObject, k: String): String? = (o.opt(k) as? String)?.takeIf { it.isNotEmpty() }
    fun path(o: JSONObject): P2 {
        val A = str(o, "a")?.let { lookup(it) }; val B = str(o, "b")?.let { lookup(it) }
        val st = o.optString("st", "s").ifEmpty { "s" }
        val fa = floatArrayOf(o.optDouble("x1").toFloat(), o.optDouble("y1").toFloat()); val fb = floatArrayOf(o.optDouble("x2").toFloat(), o.optDouble("y2").toFloat())
        val ca = if (A != null) ctr(A) else fa; val cb = if (B != null) ctr(B) else fb
        if (st == "s") {
            val a = if (A != null) (str(o, "sa")?.let { sideP(A, it) } ?: edge(A, cb)) else fa
            val b = if (B != null) (str(o, "ea")?.let { sideP(B, it) } ?: edge(B, ca)) else fb
            val an = atan2(b[1] - a[1], b[0] - a[0])
            return P2("s", a, b, listOf(a, b), null, null, an, an + Math.PI.toFloat())
        }
        var sa: String? = null; var sb: String? = null
        val a: FloatArray; val b: FloatArray
        if (A != null) { sa = str(o, "sa") ?: autoSide(A, cb); a = sideP(A, sa) } else a = fa
        if (B != null) { sb = str(o, "ea") ?: autoSide(B, ca); b = sideP(B, sb) } else b = fb
        if (sa == null) sa = if (abs(b[0] - a[0]) > abs(b[1] - a[1])) (if (b[0] > a[0]) "r" else "l") else (if (b[1] > a[1]) "b" else "t")
        if (sb == null) sb = if (abs(b[0] - a[0]) > abs(b[1] - a[1])) (if (b[0] > a[0]) "l" else "r") else (if (b[1] > a[1]) "t" else "b")
        if (st == "e") {
            val hz = { q: String -> q == "l" || q == "r" }
            val pts: List<FloatArray> = if (hz(sa) && hz(sb)) { val mx = (a[0] + b[0]) / 2; listOf(a, floatArrayOf(mx, a[1]), floatArrayOf(mx, b[1]), b) }
            else if (!hz(sa) && !hz(sb)) { val my = (a[1] + b[1]) / 2; listOf(a, floatArrayOf(a[0], my), floatArrayOf(b[0], my), b) }
            else if (hz(sa)) listOf(a, floatArrayOf(b[0], a[1]), b) else listOf(a, floatArrayOf(a[0], b[1]), b)
            val n = pts.size; val l = pts[n - 1]; val pl = pts[n - 2]; val f = pts[0]; val nx = pts[1]
            return P2("e", a, b, pts, null, null, atan2(l[1] - pl[1], l[0] - pl[0]), atan2(f[1] - nx[1], f[0] - nx[0]))
        }
        val k = max(40f, hypot(b[0] - a[0], b[1] - a[1]) * .4f)
        val c1 = floatArrayOf(a[0] + SD[sa]!![0] * k, a[1] + SD[sa]!![1] * k); val c2 = floatArrayOf(b[0] + SD[sb]!![0] * k, b[1] + SD[sb]!![1] * k)
        return P2("c", a, b, listOf(a, b), c1, c2, atan2(b[1] - c2[1], b[0] - c2[0]), atan2(a[1] - c1[1], a[0] - c1[0]))
    }
    fun pts(o: JSONObject, unused: Any?): List<FloatArray> {
        val P = path(o); if (P.k != "c") return P.pts
        val out = ArrayList<FloatArray>()
        for (i in 0..20) { val t = i / 20f; val u = 1 - t; val c1 = P.c1!!; val c2 = P.c2!!
            out.add(floatArrayOf(u * u * u * P.a[0] + 3 * u * u * t * c1[0] + 3 * u * t * t * c2[0] + t * t * t * P.b[0], u * u * u * P.a[1] + 3 * u * u * t * c1[1] + 3 * u * t * t * c2[1] + t * t * t * P.b[1])) }
        return out
    }
    fun draw(c: Canvas, o: JSONObject, p: Paint, unused: Any?) {
        val Q = path(o); val w = o.optDouble("w", 2.5).toFloat()
        val path = Path(); path.moveTo(Q.a[0], Q.a[1])
        if (Q.k == "c") path.cubicTo(Q.c1!![0], Q.c1[1], Q.c2!![0], Q.c2[1], Q.b[0], Q.b[1])
        else if (Q.k == "e") {
            val pts = Q.pts
            for (i in 1 until pts.size) path.lineTo(pts[i][0], pts[i][1])
        } else path.lineTo(Q.b[0], Q.b[1])
        p.style = Paint.Style.STROKE; c.drawPath(path, p)
        val ar = o.optInt("ar", 1)
        fun head(pt: FloatArray, an: Float) { val L = max(10f, w * 4.5f); val h = Path(); h.moveTo(pt[0] - L * cos(an - .45f), pt[1] - L * sin(an - .45f)); h.lineTo(pt[0], pt[1]); h.lineTo(pt[0] - L * cos(an + .45f), pt[1] - L * sin(an + .45f)); c.drawPath(h, p) }
        if (ar >= 1) head(Q.b, Q.ea)
        if (ar == 2) head(Q.a, Q.sa2)
    }
}

/** Pictures placed on a page. Small ones can travel inside the page ("d"); the website keeps the picture itself apart, in the account under its "mid", so those are fetched once and kept on this device. */
object InkImages {
    /** dark mode: photos are drawn flipped once more so they look normal on the flipped page */
    var inv: Paint? = null
    /** set when Ink opens: where fetched pictures are kept, and whose they are */
    @Volatile var app: android.content.Context? = null
    @Volatile var uid = ""
    /** goes up when a picture arrives, so a replay on screen paints it */
    var tick by mutableStateOf(0)
    /** the pages on screen: told when a picture arrives */
    val views: MutableSet<() -> Unit> = java.util.concurrent.CopyOnWriteArraySet()
    /** fetches the bytes of a picture from the account (or from the live session it was shared in) */
    var fetch: (String) -> ByteArray? = { mid -> kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(60000) { AudioCloud.picture(uid, mid, InkLive.cur?.code) } } }

    private class Pic(val bm: Bitmap) { @Volatile var seen = System.currentTimeMillis() }
    private const val SIDE = 3000
    private const val ROOM = 220L * 1048576
    private val mem = java.util.concurrent.ConcurrentHashMap<String, Pic>()
    private val busy = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    /** pictures that could not be fetched: how often, and when to try again */
    private val bad = java.util.concurrent.ConcurrentHashMap<String, LongArray>()
    private val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** the same picture used twice is kept once; one that has no "mid" goes by its own id */
    private fun key(o: JSONObject) = o.optString("mid").ifEmpty { o.optString("id") }
    fun has(o: JSONObject) = mem.containsKey(key(o))

    fun draw(c: Canvas, o: JSONObject) {
        val x = o.optDouble("x").toFloat(); val y = o.optDouble("y").toFloat(); val w = o.optDouble("w").toFloat(); val h = o.optDouble("h").toFloat()
        val m = mem[key(o)]
        if (m != null) { m.seen = System.currentTimeMillis(); c.drawBitmap(m.bm, null, RectF(x, y, x + w, y + h), inv); return }
        val p = Paint(); p.color = android.graphics.Color.argb(60, 150, 150, 160); c.drawRect(x, y, x + w, y + h, p)
        want(o)
    }

    private fun decode(b: ByteArray): Bitmap? = try {
        val q = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, q)
        var n = 1; while (max(q.outWidth, q.outHeight) / n > SIDE) n *= 2
        BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = n })
    } catch (e: Throwable) { null }

    private fun file(k: String): java.io.File? = app?.let { val d = java.io.File(it.cacheDir, "inkpics"); d.mkdirs(); java.io.File(d, k.filter { c -> c.isLetterOrDigit() || c == '-' || c == '_' }) }

    /** inside the page, then on this device, then (only when [net]) from the account */
    private fun load(k: String, d: String, mid: String, net: Boolean): Boolean {
        if (mem.containsKey(k)) return true
        var bm: Bitmap? = null
        if (d.startsWith("data:")) bm = try { decode(Base64.decode(d.substringAfter(","), Base64.DEFAULT)) } catch (e: Throwable) { null }
        if (bm == null && mid.isNotEmpty()) {
            val f = file(mid)
            if (f != null && f.exists()) { bm = decode(f.readBytes()); if (bm == null) f.delete() }
            if (bm == null && net) {
                val b = try { fetch(mid) } catch (e: Throwable) { null }
                if (b != null) { bm = decode(b); if (bm != null && f != null) try { val t = java.io.File(f.path + ".new"); t.writeBytes(b); t.renameTo(f) } catch (e: Exception) { } }
            }
        }
        if (bm == null) return false
        mem[k] = Pic(bm); bad.remove(k); trim(); return true
    }

    /** very many big pictures: the ones not looked at for a while make room, they come back from this device when needed */
    private fun trim() {
        var sum = mem.values.sumOf { it.bm.allocationByteCount.toLong() }; if (sum <= ROOM) return
        val now = System.currentTimeMillis()
        for ((k, p) in mem.entries.sortedBy { it.value.seen }) { if (sum <= ROOM || now - p.seen < 10000) return; mem.remove(k); sum -= p.bm.allocationByteCount }
    }

    private fun arrived() { main.post { tick++; views.forEach { it() } } }

    private fun want(o: JSONObject) {
        val k = key(o); val now = System.currentTimeMillis()
        bad[k]?.let { if (it[0] > 12 || now < it[1]) return }
        if (busy.putIfAbsent(k, true) != null) return
        val d = o.optString("d"); val mid = o.optString("mid")
        pool.execute {
            val ok = try { load(k, d, mid, true) } catch (e: Throwable) { false }
            if (!ok) { val n = (bad[k]?.get(0) ?: 0L) + 1; val wait = min(120000L, 4000L shl min(n - 1, 5L).toInt()); bad[k] = longArrayOf(n, System.currentTimeMillis() + wait); main.postDelayed({ if (!mem.containsKey(k)) { tick++; views.forEach { it() } } }, wait + 50) }
            busy.remove(k); if (ok) arrived()
        }
    }

    /** a photo arrived in the live room (or came in pieces): show it now instead of at the next try */
    fun again(mid: String) { if (bad.remove(mid) != null || !mem.containsKey(mid)) main.post { tick++; views.forEach { it() } } }
    /** keeps the bytes of a picture that did not come from the account */
    fun store(mid: String, b: ByteArray) { val f = file(mid) ?: return; try { val t = java.io.File(f.path + ".new"); t.writeBytes(b); t.renameTo(f) } catch (e: Exception) { } }
    /** the bytes of a picture: from the page, from this device, or from the account */
    fun bytes(mid: String, d: String): ByteArray? = try { if (d.startsWith("data:")) Base64.decode(d.substringAfter(","), Base64.DEFAULT) else file(mid)?.takeIf { it.exists() }?.readBytes() ?: fetch(mid)?.also { store(mid, it) } } catch (e: Throwable) { null }
    fun mime(b: ByteArray): String = if (b.size > 3 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte()) "image/png" else if (b.size > 12 && b[0] == 'R'.code.toByte() && b[8] == 'W'.code.toByte()) "image/webp" else if (b.size > 3 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte()) "image/gif" else "image/jpeg"
    fun smaller(b: ByteArray): ByteArray? = try { val m = decode(b); if (m == null) null else { val k = min(1f, 1800f / max(m.width, m.height)); val s = if (k < 1f) Bitmap.createScaledBitmap(m, (m.width * k).toInt().coerceAtLeast(1), (m.height * k).toInt().coerceAtLeast(1), true) else m; val o = java.io.ByteArrayOutputStream(); s.compress(Bitmap.CompressFormat.JPEG, 82, o); o.toByteArray().takeIf { it.size < b.size } } } catch (e: Throwable) { null }

    /** For a picture of a whole page (export, card, page list): waits until its photos are here. On the main thread it never waits for the internet. True when none is missing. */
    fun ready(a: org.json.JSONArray?): Boolean {
        if (a == null) return true
        val net = android.os.Looper.myLooper() != android.os.Looper.getMainLooper(); var all = true
        for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; if (o.optString("t") == "img" && !load(key(o), o.optString("d"), o.optString("mid"), net)) all = false }
        return all
    }

    /** a fresh start each time Ink opens: pictures that failed earlier are tried again */
    fun open(c: android.content.Context, u: String) { app = c.applicationContext; if (uid != u) { mem.clear(); uid = u }; bad.clear() }
}
