package app.seventeen

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The pen list guard: calligraphy first and the pen you start with, four pens in one line, every name readable, your own choice stays. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PenListTest {
    private fun root(v: android.view.View): RootForTest? { if (v is RootForTest) return v; if (v is android.view.ViewGroup) for (i in 0 until v.childCount) root(v.getChildAt(i))?.let { return it }; return null }

    private fun row(wide: Int) {
        RuntimeEnvironment.setQualifiers("w${wide}dp-h800dp-xhdpi"); val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        val a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get(); val ts = ToolState(app)
        a.setContent { Box(Modifier.background(Color(0xFF101014)).width(minOf(420, wide - 16).dp).padding(12.dp)) { PenTypes(ts) {} } }
        shadowOf(Looper.getMainLooper()).idle(); val d = a.window.decorView; val px = wide * 2
        d.measure(android.view.View.MeasureSpec.makeMeasureSpec(px, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(400, android.view.View.MeasureSpec.EXACTLY)); d.layout(0, 0, px, 400); shadowOf(Looper.getMainLooper()).idle()
        val b = Bitmap.createBitmap(px, 400, Bitmap.Config.ARGB_8888); d.draw(Canvas(b)); File("build/pens").mkdirs(); File("build/pens/list_$wide.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val t = root(d)!!.semanticsOwner.getAllSemanticsNodes(false).filter { it.config.getOrNull(SemanticsProperties.Text) != null }.sortedBy { it.boundsInRoot.left }
        assertEquals("$wide", listOf("Calligraphy", "Ink pen", "Brush", "Smooth pen"), t.map { it.config.getOrNull(SemanticsProperties.Text)!!.joinToString("") { s -> s.text } })
        assertEquals("$wide: one line", 1, t.map { it.boundsInRoot.top.toInt() }.distinct().size)
        for (n in t) { val l = ArrayList<TextLayoutResult>(); n.config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!.invoke(l); assertEquals(1, l[0].lineCount); val w = l[0].getLineRight(0) - l[0].getLineLeft(0); val room = n.parent!!.boundsInRoot.width; assertTrue("$wide: ${l[0].layoutInput.text} needs $w, its button has $room", w > 20 && w <= room) }
    }
    @Test fun oneLineOnThePad() = row(1200)
    @Test fun oneLineOnAPhone() = row(360)

    @Test fun calligraphyIsTheStartPen() {
        val c = RuntimeEnvironment.getApplication(); val p = c.getSharedPreferences("inktools", Context.MODE_PRIVATE); p.edit().clear().commit()
        assertEquals("cal", ToolState(c).pt)
        p.edit().putString("t", JSONObject().put("pt", "ink").toString()).commit(); val s = ToolState(c); assertEquals("cal", s.pt) // saved by an older version
        for (k in listOf("brush", "ink", "pl", "cal")) { s.pt = k; s.save(); assertEquals(k, ToolState(c).pt) }
    }

    private fun sizes(t: ToolState) = t.pen.ps.map { ToolState.w2v("pen", it) } + t.pen.wi + ToolState.w2v("pen", t.pen.w)
    @Test fun newAccountsStartWith15And30And45() {
        val c = RuntimeEnvironment.getApplication(); val p = c.getSharedPreferences("inktools", Context.MODE_PRIVATE); p.edit().clear().commit()
        try {
            // the account that was already here keeps its own sizes, also after it signs in again
            p.edit().putString("t", JSONObject().put("pt", "brush").put("d4", 1).put("pen", JSONObject().put("c", "#ff4d4f").put("w", 5.0).put("wi", 2).put("ps", org.json.JSONArray(listOf(1.5, 3.0, 5.0)))).toString()).commit()
            ToolState.who = "old"; val o = ToolState(c); assertEquals(listOf(1.5f, 3f, 5f), o.pen.ps.toList()); assertEquals(5f, o.pen.w); assertEquals("#ff4d4f", o.pen.c); assertEquals("brush", o.pt)
            ToolState.who = "new"; val n = ToolState(c); assertEquals(listOf(15, 30, 45, 1, 30), sizes(n)); assertEquals("cal", n.pt)
            n.pen.ps[0] = 9f; n.save(); assertEquals(9f, ToolState(c).pen.ps[0])
            ToolState.who = "old"; assertEquals(listOf(1.5f, 3f, 5f), ToolState(c).pen.ps.toList())
        } finally { ToolState.who = "" }
    }
}
