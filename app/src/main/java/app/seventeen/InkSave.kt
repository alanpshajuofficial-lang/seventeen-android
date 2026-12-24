package app.seventeen

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Page saving that never makes the pen wait: the page's text is put together and stored on its own thread, one page after the other. */
object PageWrite {
    private val one = java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val LONG = Regex("\\.\\d{6,}")
    /** small files that must be written after the pages before them */
    suspend fun <T> side(f: () -> T): T = withContext(NonCancellable + one) { f() }
    /** waits until everything that was being saved is stored */
    suspend fun idle() = withContext(one) { }
    /** the page without the things on it (paper, size, id...) */
    private fun head(pg: JSONObject): String { val h = JSONObject(); for (k in pg.keys()) if (k != "o") h.put(k, pg.get(k)); return h.toString() }
    private fun text(head: String, strs: List<String>): String {
        val sb = StringBuilder(head.length + 16 + strs.sumOf { it.length + 1 }); sb.append(head, 0, head.length - 1); if (head.length > 2) sb.append(','); sb.append("\"o\":[")
        for (i in strs.indices) { if (i > 0) sb.append(','); sb.append(strs[i]) }
        return sb.append("]}").toString()
    }
    private fun small(j0: String): String = if (j0.length > 900000 || (j0.length > 300000 && LONG.containsMatchIn(j0))) InkRepo.fit(JSONObject(j0)) else j0
    /** strs = the text of every thing on the page as it is now (already known, so nothing has to be written out again); null = write the whole page out fresh */
    suspend fun save(uid: String, pg: JSONObject, strs: List<String>?, onAck: () -> Unit, onFail: (String) -> Unit) {
        val ts = maxOf(System.currentTimeMillis(), pg.optLong("ts", 0) + 1); pg.put("ts", ts)
        val pid = pg.optString("id"); val hd = if (strs != null) head(pg) else null
        withContext(NonCancellable) {
            try {
                withContext(one) { InkRepo.store(pid, small(if (hd != null && strs != null) text(hd, strs) else pg.toString())) }
                onAck()
            } catch (e: Exception) { onFail(e.message ?: "") }
        }
    }
}

/** Decides when a page is saved: half a second after you stop writing. */
class SaveTimer(private val scope: CoroutineScope) {
    private var job: Job? = null; private var busy = false; private var again = false
    fun kick(save: suspend () -> Unit) {
        if (busy) { again = true; return }
        job?.cancel()
        job = scope.launch { delay(500); busy = true; try { save() } finally { busy = false }; if (again) { again = false; kick(save) } }
    }
    fun cancel() { if (!busy) job?.cancel() }
}
