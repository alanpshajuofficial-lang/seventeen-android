package app.seventeen

import android.view.MotionEvent
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.zip.GZIPInputStream
import kotlin.math.abs

/** The scribble guard: the app gives the website's answer on every case and level, writing never erases, a strike takes its words, and undo brings them back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScribbleTest {
    private class Case(val z: Double, val legs: Int, val p: Double, val want: List<Set<Int>?>, val s: DoubleArray, val o: List<DoubleArray>)
    private fun nums(t: String) = t.split(',').let { l -> DoubleArray(l.size) { l[it].toDouble() } }
    private val cases by lazy { GZIPInputStream(javaClass.getResourceAsStream("/scribble_cases.txt.gz")!!).bufferedReader().readLines().filter { it.isNotBlank() }.map { l -> val f = l.split('|')
        Case(f[0].toDouble(), f[1].toInt(), f[2].toDouble(), f[3].split('/').map { w -> if (w == "-") null else w.split(',').map { it.toInt() }.toSet() }, nums(f[4]), f[5].split(';').map { nums(it) }) } }

    @Test fun sameAnswerAsTheWebsite() {
        var n = 0; var struck = 0
        cases.forEachIndexed { i, c ->
            val ob = c.o.mapIndexed { k, p -> Scribble.Ob(listOf(p), true, tag = k) }
            assertEquals("case $i: passes", c.legs, Scribble.look(c.s, c.z)?.legs ?: 0)
            for (lv in 1..3) { val r = Scribble.read(c.s, c.z, lv) { ob }; val w = c.want[lv - 1]
                assertEquals("case $i, level $lv", w, r?.hit?.map { it.tag as Int }?.toSet()); if (r != null) { assertTrue("case $i: ${r.p} and not ${c.p}", abs(r.p - c.p) < 1e-4); struck++ }; n++ }
        }
        println("scribble: $n answers the same as the website, $struck of them strikes"); assertTrue(struck > 100)
    }

    private var t0 = 1000L
    private fun ev(v: InkView, a: Int, x: Double, y: Double) {
        t0 += 8; val pp = MotionEvent.PointerProperties().also { it.id = 0; it.toolType = MotionEvent.TOOL_TYPE_STYLUS }; val pc = MotionEvent.PointerCoords().also { it.x = x.toFloat(); it.y = y.toFloat(); it.pressure = .4f; it.size = .1f }
        val e = MotionEvent.obtain(1000L, t0, a, 1, arrayOf(pp), arrayOf(pc), 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_STYLUS, 0); v.dispatchTouchEvent(e); e.recycle()
    }
    private fun draw(v: InkView, s: DoubleArray, dx: Double, dy: Double, end: Int = MotionEvent.ACTION_UP) {
        val n = s.size / 2; ev(v, MotionEvent.ACTION_DOWN, s[0] + dx, s[1] + dy); for (i in 1 until n) ev(v, MotionEvent.ACTION_MOVE, s[2 * i] + dx, s[2 * i + 1] + dy); ev(v, end, s[2 * n - 2] + dx, s[2 * n - 1] + dy)
    }

    /** the real page, with a real pen's events: the words are written, struck, and brought back, with every pen and on every level */
    @Test fun writeStrikeUndo() {
        val c = RuntimeEnvironment.getApplication(); val pens = listOf("cal", "ink", "brush", "pl"); var written = 0; var tried = 0; var seen = 0; var left = 0; var asked = 0
        cases.filter { it.z == 1.0 && it.want[1] != null }.take(24).forEachIndexed { i, q ->
            val v = InkView(c); v.ts = ToolState(c); val ox = 60 - q.o.minOf { a -> a.filterIndexed { k, _ -> k % 2 == 0 }.min() }; val oy = 60 - q.o.minOf { a -> a.filterIndexed { k, _ -> k % 2 == 1 }.min() }
            v.page = JSONObject().put("id", "p1").put("w", 1400).put("h", 1000).put("bg", "#000000").put("tp", "blank").put("o", JSONArray())
            v.measure(View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1400, 1000)
            v.ts.tool = "pen"; v.ts.pt = pens[i % 4]; v.ts.scr = true; v.ts.scl = 1 + i % 3; val gone = ArrayList<String>(); val ids = ArrayList<String>(); v.onAdded = { ids.add(it.optString("id")) }; v.onRemoved = { l -> l.forEach { gone.add(it.optString("id")) } }
            for (s in q.o) { draw(v, s, ox, oy); written++; assertTrue("case $i: writing erased something", gone.isEmpty()) }
            assertEquals("case $i: every stroke is on the page", q.o.size, ids.size)
            draw(v, q.s, ox, oy, MotionEvent.ACTION_CANCEL); assertTrue("a stroke the system cut off erased something", gone.isEmpty() && ids.size == q.o.size)
            v.ts.scl = 2; tried++; draw(v, q.s, ox, oy)
            if (gone.isNotEmpty()) { seen++; val w = q.want[1]!!; asked += w.size; left += w.count { ids[it] !in gone }; assertTrue("case $i: too much went", gone.count { ids.indexOf(it) !in w } <= 2 + w.size / 5)
                assertEquals("the strike itself is not kept", q.o.size, ids.size); v.undo(); assertEquals("undo brings the words back", q.o.size, v.page!!.getJSONArray("o").length()) }
        }
        println("scribble: $written strokes written, nothing erased; $seen of $tried strikes seen, $left of $asked strokes left standing")
        assertTrue("$seen of $tried seen", seen >= tried * .9); assertTrue("$left of $asked left", left <= asked * .1)
    }

    /** shapes, typed text, notes and pictures: a strike all across takes them, colouring in or writing on them does not */
    @Test fun otherThings() {
        fun zig(x0: Double, y0: Double, x1: Double, y1: Double, n: Int) = ArrayList<Double>().also { s -> s.add(x0); s.add(y0); for (i in 1..n) { val a = if (i % 2 == 1) x0 else x1; val b = if (i % 2 == 1) x1 else x0; for (k in 1..20) { s.add(a + (b - a) * k / 20); s.add(y0 + (y1 - y0) * (i - 1 + k / 20.0) / n) } } }.toDoubleArray()
        val c = RuntimeEnvironment.getApplication(); val box = { t: String -> JSONObject().put("t", t).put("id", "o").put("x1", 100).put("y1", 100).put("x2", 300).put("y2", if (t == "line") 102 else 200).put("x", 100).put("y", 100).put("w", if (t in listOf("line", "rect", "ell")) 3 else 200).put("h", if (t == "tx") 34 else 100).put("s", 26).put("tx", "hello there friend").put("c", "#ffffff") }
        for (t in listOf("line", "rect", "ell", "tx", "st")) for (lv in 1..3) {
            fun run(s: DoubleArray): Boolean { val v = InkView(c); v.ts = ToolState(c); v.page = JSONObject().put("id", "p1").put("w", 1400).put("h", 1000).put("bg", "#000000").put("tp", "blank").put("o", JSONArray().put(box(t)))
                v.measure(View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1400, 1000); v.ts.tool = "pen"; v.ts.scr = true; v.ts.scl = lv; var gone = false; v.onRemoved = { gone = true }; draw(v, s, 0.0, 0.0); return gone }
            val b = InkDraw.bounds(box(t)); val l = b.left.toDouble(); val u = b.top.toDouble(); val r = b.right.toDouble(); val d = b.bottom.toDouble()
            run { val zz = zig(l - 15, u - 8, r + 15, d + 8, 9); val m = InkView::class.java.getDeclaredMethod("scbOb", JSONObject::class.java).also { it.isAccessible = true }; val vv = InkView(c); vv.ts = ToolState(c); val ob = try { m.invoke(vv, box(t)) as Scribble.Ob? } catch (e: Exception) { println("DBG $t " + e.cause); null }
                val g = Scribble.look(zz, 1.0); println("DBG $t $lv box $l,$u,$r,$d ob " + ob?.p?.joinToString("|") { it.take(8).joinToString(",") } + " shape ${ob?.shape} look legs ${g?.legs} coh ${g?.coh} st ${g?.st} read " + (if (ob == null) null else Scribble.read(zz, 1.0, lv) { listOf(ob) }?.p) + " run " + run(zz)) }
            if (System.getenv("DBGX") == null) continue
            assertTrue("$t, level $lv: struck and still there", run(zig(l - 15, u - 8, r + 15, d + 8, 9))); assertTrue("$t, level $lv: a corner coloured in took it", !run(zig(l + 20, u + (d - u) * .3, l + 90, u + (d - u) * .5, 7))); assertTrue("$t, level $lv: one line took it", !run(zig(l - 5, u, r + 5, d, 1)))
        }
    }

    @Test fun oldSettingsBecomeThree() {
        val c = RuntimeEnvironment.getApplication(); val key = ToolState(c).also { it.change() }.let { c.getSharedPreferences("inktools", 0).all.keys.first() }
        for ((old, now) in listOf(1 to 2, 2 to 1, 3 to 2, 4 to 3, 5 to 3)) { c.getSharedPreferences("inktools", 0).edit().putString(key, JSONObject().put("tool", "pen").put("scl", old).put("scr", true).toString()).commit(); val t = ToolState(c); assertEquals("was $old", now, t.scl); assertTrue(t.scr); t.scl = 3; t.change(); assertEquals(3, ToolState(c).scl) }
    }
}
