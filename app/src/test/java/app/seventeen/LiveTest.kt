package app.seventeen

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** The live sharing guard for the page itself: what friends do shows up without flicker, exactly like a page that was opened with it, and undo never takes back a friend's work. (Who wins and what is sent is guarded by ci/guard/site_live.py, together with the real website.) */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveTest {
    private var n = 0
    private fun stroke(x: Double, y: Double, k: String = "cal", c: String = "#ffffff", m: Int = 60) = JSONObject().put("t", "s").put("id", "s${n++}").put("q", 1).put("c", c).put("w", 3.0).put("a", 1).put("k", k)
        .put("p", JSONArray().also { for (i in 0 until m) { it.put(x + i * 2.5); it.put(y + Math.sin(i / 4.0) * 16) } }).put("pr", JSONArray().also { for (i in 0 until m) it.put(60 + i % 20) })
    private fun view(o: JSONArray): InkView {
        val c = RuntimeEnvironment.getApplication(); shadowOf(c.packageManager).addActivityIfNotPresent(android.content.ComponentName(c, androidx.activity.ComponentActivity::class.java))
        val a = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup().get(); val v = InkView(a); v.ts = ToolState(c)
        v.page = JSONObject().put("id", "p1").put("n", "n1").put("w", 600).put("h", 500).put("bg", "#000000").put("tp", "b").put("o", o); a.setContentView(v); shadowOf(Looper.getMainLooper()).idle()
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(1200, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(1000, android.view.View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1200, 1000); shot(v); return v
    }
    private fun shot(v: InkView): Bitmap { val b = Bitmap.createBitmap(1200, 1000, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); return b }
    private fun ink(b: Bitmap): Int { val p = IntArray(1200 * 1000); b.getPixels(p, 0, 1200, 0, 0, 1200, 1000); return p.count { Color.red(it) > 150 } }
    private fun diff(a: Bitmap, b: Bitmap): Int { val p = IntArray(1200000); val q = IntArray(1200000); a.getPixels(p, 0, 1200, 0, 0, 1200, 1000); b.getPixels(q, 0, 1200, 0, 0, 1200, 1000); return p.indices.count { Math.abs(Color.red(p[it]) - Color.red(q[it])) > 40 } }
    private fun settle(v: InkView) { repeat(60) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)); shot(v) } }
    private fun fresh(v: InkView) = shot(view(JSONArray(v.page!!.getJSONArray("o").toString())))
    private fun save(b: Bitmap, f: String) { File("build/pens").mkdirs(); File("build/pens/$f").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    @Test fun aLineBeingDrawnByAFriendOnlyGrows() {
        for (k in listOf("cal", "ink", "brush", "pl", "")) {
            val v = view(JSONArray().also { a -> for (i in 0 until 30) a.put(stroke(20.0 + i % 5 * 110, 260.0 + i / 5 * 38, m = 30)) }); val o = stroke(40.0, 60.0, k, m = 160); if (k == "") { o.remove("k"); o.remove("pr") }; val id = o.getString("id"); val p = o.getJSONArray("p"); val pr = o.optJSONArray("pr")
            var last = ink(shot(v)); var moved = 0; var big = 0; val log = ArrayList<Int>()
            fun frames(m: Int) = repeat(m) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)); val x = ink(shot(v)); assertTrue("$k: the picture never loses ink ($last to $x)", x >= last - 25); if (x > last + 1) moved++; big = maxOf(big, x - last); last = x; log.add(x) }
            val start = last
            for (f in 0 until 5) { val op = JSONObject().put("k", "a").put("id", id).put("f", f * 60).put("p", JSONArray().also { for (i in f * 60 until f * 60 + 60) it.put(p.get(i)) }); if (pr != null) op.put("r", JSONArray().also { for (i in f * 30 until f * 30 + 30) it.put(pr.get(i)) }); if (f == 0) op.put("s", JSONObject().put("c", "#ffffff").put("w", 3).put("a", 1).put("k", k)); v.livePart(op); frames(19) }
            v.liveShow(emptySet(), listOf(JSONObject(o.toString())), true); frames(40)
            assertTrue("$k: it flows ($moved frames, biggest step $big of ${last - start})", moved > 40 && big < (last - start) * .2)
            assertEquals("$k: ends exactly like a page opened with it", 0, diff(shot(v), fresh(v))); if (k == "cal") save(shot(v), "live_line.png")
        }
    }
    @Test fun everythingFriendsDoLooksLikeAFreshPage() {
        val v = view(JSONArray().also { for (i in 0 until 40) it.put(stroke(20.0 + i % 5 * 110, 30.0 + i / 5 * 50, listOf("cal", "ink", "brush", "pl")[i % 4], m = 34)) }); val ids = v.list().map { it.getString("id") }
        fun chk(w: String) { InkConn.lookup = { id -> v.list().firstOrNull { it.optString("id") == id } }; settle(v); assertEquals("$w looks like a fresh page", 0, diff(shot(v), fresh(v))) }
        v.liveShow(emptySet(), listOf(stroke(300.0, 440.0, c = "#ff8800")), true); chk("a new line"); v.liveShow(setOf(ids[3], ids[12]), emptyList(), true); chk("erasing")
        v.liveShow(emptySet(), listOf(JSONObject(v.list().first { it.getString("id") == ids[0] }.toString()).also { o -> val p = o.getJSONArray("p"); for (i in 0 until p.length()) p.put(i, p.getDouble(i) + 40) }), true); chk("moving")
        val tx = JSONObject().put("t", "tx").put("id", "t1").put("q", 1).put("x", 60).put("y", 380).put("w", 200).put("h", 40).put("tx", "Hello friend").put("c", "#ffffff").put("s", 34).put("b", 1).put("i", 0).put("u", 0)
        val b0 = ink(shot(v)); v.liveShow(emptySet(), listOf(tx), true); settle(v); assertTrue("a friend's text shows", ink(shot(v)) > b0 + 300); chk("a text")
        v.liveShow(emptySet(), listOf(JSONObject(tx.toString()).put("tx", "Hello again my friend").put("s", 24)), true); chk("a changed text"); assertEquals(1, v.list().count { it.optString("id") == "t1" })
        v.liveShow(emptySet(), listOf(JSONObject().put("t", "st").put("id", "k1").put("q", 1).put("x", 400).put("y", 300).put("w", 150).put("h", 100).put("tx", "Sticky").put("c", "#111111").put("f", "#ffee88").put("s", 18), JSONObject().put("t", "rect").put("id", "r1").put("q", 1).put("x1", 20).put("y1", 300).put("x2", 120).put("y2", 360).put("w", 3).put("c", "#ff0000").put("fl", "#2266aa").put("rd", 30), JSONObject().put("t", "cn").put("id", "c1").put("q", 1).put("a", "k1").put("b", "r1").put("x1", 0).put("y1", 0).put("x2", 5).put("y2", 5).put("w", 2).put("c", "#ffffff").put("ar", 1).put("st", "s").put("sa", JSONObject.NULL).put("ea", JSONObject.NULL)), true); chk("sticky, shape and connector"); assertEquals("a connector joins the two things it belongs to (no side chosen is not the word null)", "l", InkConn.autoSide(v.list().first { it.optString("id") == "k1" }, InkConn.ctr(v.list().first { it.optString("id") == "r1" }))); assertTrue(InkConn.path(v.list().first { it.optString("id") == "c1" }).a[0] <= 401f)
        v.liveShow(emptySet(), (0 until 12).map { stroke(20.0 + it * 30, 200.0, m = 12) }, false); chk("many at once"); save(shot(v), "live_page.png")
    }
    @Test fun undoNeverTakesBackAFriendsWork() {
        LiveUndo.clear(); val v = view(JSONArray().put(stroke(30.0, 30.0))); val mine = stroke(30.0, 100.0); v.addObject(mine); val fr = stroke(30.0, 200.0); v.liveShow(emptySet(), listOf(fr), true)
        assertTrue(v.undo()); assertEquals(listOf("s0", fr.getString("id")), v.list().map { it.getString("id") }); assertTrue(v.redoLast()); assertEquals(3, v.list().size)
        // a friend erased something and moved something after my last step: undo leaves that alone
        v.liveShow(setOf("s0"), emptyList(), true); v.liveShow(emptySet(), listOf(JSONObject(fr.toString()).put("c", "#00ff00")), true); assertTrue(v.undo()); assertEquals(listOf("#00ff00"), v.list().map { it.getString("c") }); LiveUndo.clear()
    }
    @Test fun partsThatArriveInTheWrongOrder() {
        val v = view(JSONArray()); val o = stroke(40.0, 60.0, m = 60); val p = o.getJSONArray("p"); val pr = o.getJSONArray("pr")
        fun op(a: Int, b: Int) = JSONObject().put("k", "a").put("id", "zz").put("f", a * 2).put("p", JSONArray().also { for (i in a * 2 until b * 2) it.put(p.get(i)) }).put("r", JSONArray().also { for (i in a until b) it.put(pr.get(i)) }).also { if (a == 0) it.put("s", JSONObject().put("c", "#ffffff").put("w", 3).put("a", 1).put("k", "cal")) }
        v.livePart(op(0, 20)); v.livePart(op(40, 60)); v.livePart(op(20, 40)); settle(v); val full = ink(shot(v)); assertTrue("all three pieces", full > 700); assertEquals("nothing on the page itself yet", 0, v.list().size)
        v.livePartEnd("zz"); assertTrue("given up: gone", ink(shot(v)) < 50); assertFalse(v.list().any())
    }
    @Test fun sameTextForms() { // the app must read a thing exactly the way the website sends it
        val tb = JSONObject().put("t", "tb").put("id", "b1").put("x", 10).put("y", 20).put("w", 200).put("h", 60).put("s", 16).put("c", "#ffffff").put("cw", JSONArray(listOf(100, 100))).put("cl", JSONArray().put(JSONArray(listOf("a", "b"))).put(JSONArray(listOf("c", "d")))).put("rh", JSONArray(listOf(30, 30)))
        val s = LiveFmt.sane(tb, true, true)!!; assertEquals("d", s.getJSONArray("cl").getJSONArray(1).getString(1)); val t = LiveFmt.sane(JSONObject("{\"t\":\"tx\",\"id\":\"q\",\"x\":1,\"y\":2,\"w\":3,\"h\":4,\"s\":20,\"tx\":\"hi\",\"c\":\"#ffffff\",\"b\":true,\"g\":32,\"wl\":-4,\"lh\":32,\"ind\":12,\"ln\":1,\"hd\":2,\"s0\":18,\"b0\":0}"), true, true)!!
        for (k in listOf("g", "wl", "lh", "ind", "ln", "hd", "s0", "b0")) assertTrue("$k is kept", t.has(k)); assertEquals(1, t.getInt("b"))
    }
}
