package app.seventeen

import android.os.Looper
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** The guard for offline Inknotes: what is written stays on this phone and is still there after the app is closed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NoteBoxTest {
    private val dir get() = File(RuntimeEnvironment.getApplication().filesDir, "boxtest")
    private fun fresh() { dir.deleteRecursively(); NoteBox.init(dir) }
    private fun line(id: String) = JSONObject().put("t", "s").put("id", id).put("p", JSONArray(listOf(1, 2, 3, 4)))

    @Test fun notesStayAfterClosing() = runBlocking {
        fresh(); val n = InkRepo.createNotebook("me", "", InkRepo.NbOpts(name = "Maths")); InkRepo.createFolder("me", "", "School")
        val pid = n.getJSONArray("pg").getString(0); val p = InkRepo.loadPage("me", pid)!!; p.getJSONArray("o").put(line("a")).put(line("b"))
        var fail = ""; PageWrite.save("me", p, null, {}, { fail = it }); PageWrite.idle(); assertEquals("", fail)
        NoteBox.init(dir) // the app is closed and opened again
        assertEquals(listOf("Maths", "School"), InkRepo.listNodes("me").map { it.getString("name") }.sorted())
        assertEquals(2, InkRepo.loadPage("me", pid)!!.getJSONArray("o").length())
    }
    @Test fun binAndBackAndGone() = runBlocking {
        fresh(); val n = InkRepo.createNotebook("me", "", InkRepo.NbOpts(name = "A")); val pid = n.getJSONArray("pg").getString(0)
        InkRepo.trash("me", InkRepo.listNodes("me"), n); assertTrue(InkRepo.listNodes("me").isEmpty())
        InkRepo.restore("me", NoteBox.nodes(), n.getString("id")); assertEquals(1, InkRepo.listNodes("me").size)
        InkRepo.duplicate("me", InkRepo.listNodes("me"), n); assertEquals(2, InkRepo.listNodes("me").size); assertEquals(2, NoteBox.pages().size)
        InkRepo.purge("me", listOf(n)); assertEquals(1, InkRepo.listNodes("me").size); assertNull(NoteBox.page(pid))
    }
    @Test fun aSaveThatWasCutOff() {
        fresh(); NoteBox.putPage("x", "{\"id\":\"x\",\"v\":1}"); val f = File(dir, "pages/x.json")
        File(f.path + ".new").writeText("{\"id\":\"x\",\"v\""); NoteBox.init(dir); assertEquals(1, JSONObject(NoteBox.page("x")!!).getInt("v")) // half a new file: the old one counts
        f.delete(); File(f.path + ".new").writeText("{\"id\":\"x\",\"v\":2}"); assertEquals(2, JSONObject(NoteBox.page("x")!!).getInt("v")) // complete, only the last step was missing
        assertEquals(listOf("x"), NoteBox.pages().map { it.first })
    }
    @Test fun aPageReadAheadIsNeverOld() = runBlocking {
        fresh(); val p = JSONObject().put("id", "p1").put("n", "n").put("o", JSONArray()); InkRepo.putPage("me", p)
        for (i in 1..60) { InkRepo.prefetch("me", listOf("p1")); p.getJSONArray("o").put(line("l$i")); if (i % 3 == 0) Thread.sleep(2); InkRepo.putPage("me", p); assertEquals(i, InkRepo.loadPage("me", "p1")!!.getJSONArray("o").length()) }
    }
    @Test fun theLibraryHearsAboutChanges() {
        fresh(); var last = -1; val stop = NoteBox.watch { last = it.size }
        fun wait(n: Int) { val t = System.currentTimeMillis(); while (last != n) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10); assertTrue("library shows $last, not $n", System.currentTimeMillis() - t < 5000) } }
        wait(0); NoteBox.putNode("a", "{\"id\":\"a\"}"); wait(1); NoteBox.putNode("b", "{\"id\":\"b\"}"); wait(2); NoteBox.dropNode("a"); wait(1); stop()
    }
}
