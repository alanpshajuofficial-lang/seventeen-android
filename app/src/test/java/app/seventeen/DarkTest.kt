package app.seventeen

import android.view.MotionEvent
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The dark mode guard: ink is saved in the website's colour, so black is never lost on a dark page and never grey on a light one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DarkTest {
    @Test fun sameColoursAsTheWebsite() {
        val c = RuntimeEnvironment.getApplication(); var n = 0; var t = 1000L
        javaClass.getResource("/dark_cases.txt")!!.readText().lines().filter { it.isNotBlank() }.forEach { l ->
            val (bg, dk, ink, want) = l.split(' '); val v = InkView(c); v.ts = ToolState(c)
            v.page = JSONObject().put("id", "p1").put("w", 1000).put("h", 700).put("bg", bg).put("tp", "blank").put("o", JSONArray()); v.darkNote = dk == "1"
            v.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1000, 700)
            v.ts.tool = "pen"; v.ts.pen.c = ink; var got = ""; v.onAdded = { got = it.optString("c") }
            fun ev(a: Int, x: Float) { t += 8; val pp = MotionEvent.PointerProperties().also { it.id = 0; it.toolType = MotionEvent.TOOL_TYPE_STYLUS }; val pc = MotionEvent.PointerCoords().also { it.x = x; it.y = 300f; it.pressure = .5f }
                val e = MotionEvent.obtain(1000L, t, a, 1, arrayOf(pp), arrayOf(pc), 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_STYLUS, 0); v.dispatchTouchEvent(e); e.recycle() }
            ev(MotionEvent.ACTION_DOWN, 300f); for (i in 1..12) ev(MotionEvent.ACTION_MOVE, 300f + i * 9); ev(MotionEvent.ACTION_UP, 410f)
            assertEquals("page $bg, dark $dk, pen $ink", want, got.lowercase()); n++
        }
        println("dark mode: $n colours the same as the website")
    }
}
