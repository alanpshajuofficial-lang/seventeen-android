package app.seventeen

import android.graphics.Bitmap
import android.graphics.Canvas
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
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** The pen guard: the calligraphy pen gives the website's ink, finished ink never moves while writing, and every pen really writes on the page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CalTest {
    private fun cases() = JSONArray(javaClass.getResource("/cal_cases.json")!!.readText()).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    private fun pts(c: JSONObject) = c.getJSONArray("pts").let { a -> (0 until a.length()).map { i -> a.getJSONArray(i).let { p -> doubleArrayOf(p.getDouble(0), p.getDouble(1), p.getDouble(2)) } } }

    @Test fun sameInkAsTheWebsite() {
        for (c in cases()) {
            Cal.tall = c.optDouble("h", 0.0); val p = pts(c); val s = Cal(p[0][0], p[0][1], p[0][2], c.getDouble("w"), c.getDouble("z"))
            for (q in p.drop(1)) s.feed(q[0], q[1], q[2])
            s.end(); val t = s.tail(true); val out = s.out.p + t.p; val pr = s.out.pr + t.pr; val w = c.getJSONArray("p"); val wp = c.getJSONArray("pr")
            val nm = c.getString("name"); assertTrue("$nm: ${wp.length()} spots, here ${pr.size}", abs(wp.length() - pr.size) <= 2); assertEquals(nm, out.size, 2 * pr.size)
            if (pr.isEmpty()) continue
            if (wp.length() == 1) { assertEquals(nm, w.getDouble(0), out[0], .02); assertEquals(nm, w.getDouble(1), out[1], .02); assertEquals(nm, wp.getDouble(0), pr[0], .2); continue }
            assertEquals(nm + " start", w.getDouble(0), out[0], .02); assertEquals(nm + " end", w.getDouble(w.length() - 2), out[out.size - 2], .02)
            // a rounding difference may slide a spot a little along the line, so what counts is how far it is from the website's line (straight pieces between its spots, so a tight curve bulges up to 0.12), and how thick it is there
            for (i in pr.indices) {
                val x = out[2 * i]; val y = out[2 * i + 1]; var best = 1e9; var th = 0.0
                for (k in max(0, i - 6)..min(wp.length() - 2, i + 6)) {
                    val ax = w.getDouble(2 * k); val ay = w.getDouble(2 * k + 1); val bx = w.getDouble(2 * k + 2); val by = w.getDouble(2 * k + 3); val l = (bx - ax) * (bx - ax) + (by - ay) * (by - ay)
                    val t = if (l > 0) (((x - ax) * (bx - ax) + (y - ay) * (by - ay)) / l).coerceIn(0.0, 1.0) else 0.0; val d = hypot(x - ax - t * (bx - ax), y - ay - t * (by - ay))
                    if (d < best) { best = d; th = wp.getDouble(k) + t * (wp.getDouble(k + 1) - wp.getDouble(k)) }
                }
                assertTrue("$nm spot $i is $best away from the website's line", best < .3); assertTrue("$nm spot $i thickness ${pr[i]}, website $th", abs(th - pr[i]) <= 2.5)
            }
        }
    }

    private fun view(): InkView {
        val c = RuntimeEnvironment.getApplication(); val v = InkView(c); v.ts = ToolState(c)
        v.page = JSONObject().put("id", "p1").put("w", 1000).put("h", 700).put("bg", "#000000").put("tp", "blank").put("o", JSONArray())
        v.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1000, 700)
        v.ts.tool = "pen"; v.ts.pen.c = "#ffffff"; return v
    }
    private var t0 = 1000L
    private fun ev(v: InkView, a: Int, x: Double, y: Double, p: Double) {
        t0 += 8; val pp = MotionEvent.PointerProperties().also { it.id = 0; it.toolType = MotionEvent.TOOL_TYPE_STYLUS }; val pc = MotionEvent.PointerCoords().also { it.x = x.toFloat(); it.y = y.toFloat(); it.pressure = p.toFloat(); it.size = .1f }
        val e = MotionEvent.obtain(1000L, t0, a, 1, arrayOf(pp), arrayOf(pc), 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_STYLUS, 0); v.dispatchTouchEvent(e); e.recycle()
    }
    private fun pic(v: InkView): Bitmap { val b = Bitmap.createBitmap(1000, 700, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); return b }
    private fun save(b: Bitmap, n: String) { val d = File("build/pens"); d.mkdirs(); File(d, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun px(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    @Test fun everyPenWrites() {
        val p = pts(cases().first { it.getString("name") == "big, shaky" })
        for (k in listOf("ink", "brush", "pl", "cal")) {
            Cal.tall = 0.0; val v = view(); v.ts.pt = k; v.ts.pen.w = 8f; var o: JSONObject? = null; v.onAdded = { o = it }
            ev(v, MotionEvent.ACTION_DOWN, p[0][0] + 60, p[0][1] + 60, p[0][2]); var before: IntArray? = null; var worst = 0
            p.drop(1).forEachIndexed { i, q ->
                ev(v, MotionEvent.ACTION_MOVE, q[0] + 60, q[1] + 60, q[2])
                if (k == "cal" && i % 12 == 0) { val now = px(pic(v)); before?.let { b -> worst = maxOf(worst, b.indices.count { (b[it] and 255) > 200 && (now[it] and 255) < 60 }) }; before = now }
            }
            val live = pic(v); ev(v, MotionEvent.ACTION_UP, p.last()[0] + 60, p.last()[1] + 60, p.last()[2]); val done = pic(v); save(done, k); if (k == "cal") save(live, "cal_live")
            val s = o ?: throw AssertionError("$k: nothing was added to the page"); assertEquals(k, s.optString("k")); assertEquals(s.getJSONArray("p").length(), 2 * s.getJSONArray("pr").length())
            val ink = px(done).count { (it and 255) > 200 }; assertTrue("$k: ink on the page: $ink", ink > 3000)
            if (k == "cal") { println("ink that went away while writing, worst frame: $worst of $ink"); assertTrue("finished ink moved: $worst", worst < ink / 150) }
        }
    }
}
