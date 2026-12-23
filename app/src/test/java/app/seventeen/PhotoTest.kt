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
import java.io.ByteArrayOutputStream
import java.io.File

/** The photo guard: a photo added on the website (the page holds only its "mid") shows in the app, not a grey box. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoTest {
    private fun jpg(c: Int, w: Int = 400, h: Int = 300): ByteArray { val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(c); return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray() }
    private fun img(mid: String) = JSONObject().put("t", "img").put("id", "o$mid").put("mid", mid).put("x", 100.0).put("y", 100.0).put("w", 400.0).put("h", 300.0)
    private fun near(a: Int, b: Int) = Math.abs(Color.red(a) - Color.red(b)) < 12 && Math.abs(Color.green(a) - Color.green(b)) < 12 && Math.abs(Color.blue(a) - Color.blue(b)) < 12
    private fun waitFor(what: String, f: () -> Boolean) { val t = System.currentTimeMillis(); while (!f()) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20); assertTrue("$what: never happened", System.currentTimeMillis() - t < 8000) } }
    private fun mid(o: JSONObject): Int { val b = Bitmap.createBitmap(600, 500, Bitmap.Config.ARGB_8888); b.eraseColor(Color.BLACK); InkImages.draw(Canvas(b), o); return b.getPixel(300, 250) }

    @Test fun aPhotoFromTheWebsiteShows() {
        val c = RuntimeEnvironment.getApplication(); InkImages.open(c, "u1"); var asked = 0; var told = 0
        val hook: () -> Unit = { told++ }; InkImages.views.add(hook); val was = InkImages.fetch
        try {
            InkImages.fetch = { asked++; assertEquals("site1", it); jpg(Color.rgb(220, 60, 40)) }
            val o = img("site1"); assertFalse("grey while it is on its way", near(mid(o), Color.rgb(220, 60, 40)))
            waitFor("the page is told") { told > 0 }
            assertTrue("the photo itself", near(mid(o), Color.rgb(220, 60, 40))); repeat(5) { mid(o) }; assertEquals("fetched once", 1, asked)
            // reopened later without internet: it comes from this device
            InkImages.open(c, "u2"); InkImages.fetch = { asked++; null }; mid(o); waitFor("from this device") { InkImages.has(o) }; assertEquals(1, asked)
        } finally { InkImages.fetch = was; InkImages.views.remove(hook) }
    }

    @Test fun aPhotoThatFailedIsTriedAgain() {
        val c = RuntimeEnvironment.getApplication(); InkImages.open(c, "u3"); var n = 0; val was = InkImages.fetch
        try {
            InkImages.fetch = { n++; if (n < 2) throw java.io.IOException("no internet") else jpg(Color.BLUE) }
            val o = img("late"); mid(o); waitFor("first try") { n == 1 }; Thread.sleep(100); mid(o); Thread.sleep(100); assertEquals("not hammered", 1, n)
            waitFor("second try") { mid(o); InkImages.has(o) }; assertTrue(near(mid(o), Color.BLUE))
        } finally { InkImages.fetch = was }
    }

    @Test fun bigPhotosAndPagePictures() {
        val c = RuntimeEnvironment.getApplication(); InkImages.open(c, "u4"); val was = InkImages.fetch
        try {
            InkImages.fetch = { if (it == "gone") null else jpg(Color.GREEN, 4200, 1000) }
            val page = JSONObject().put("w", 800).put("h", 600).put("bg", "#000000").put("tp", "b").put("o", JSONArray().put(img("big1")).put(img("app1").put("x", 550.0).put("w", 200.0).put("d", "data:image/jpeg;base64," + android.util.Base64.encodeToString(jpg(Color.MAGENTA), android.util.Base64.NO_WRAP))))
            var b: Bitmap? = null; val t = Thread { b = InkRepo.renderPage(page, 1f) }; t.start(); t.join(10000)
            assertTrue("the website's photo in an export", near(b!!.getPixel(300, 250), Color.GREEN)); assertTrue("the app's own photo", near(b!!.getPixel(650, 250), Color.MAGENTA))
            File("build/pens").mkdirs(); File("build/pens/photos.png").outputStream().use { b!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
            var all = true; val t2 = Thread { all = InkImages.ready(JSONArray().put(img("gone"))) }; t2.start(); t2.join(5000); assertFalse("a missing one is reported", all)
        } finally { InkImages.fetch = was }
    }
}
