package app.seventeen

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** A friend's link (site/?live=CODE): the code waits here until the person is logged in, then Ink offers the shared notes. */
object PendingLive {
    const val BASE = "https://progress-seventeen.netlify.app"
    var code by mutableStateOf<String?>(null)
    private var at = 0L
    fun fromIntent(i: Intent?) {
        try {
            val d = i?.data ?: return
            if (d.host != "progress-seventeen.netlify.app") return
            val c = (d.getQueryParameter("live") ?: return).uppercase().filter { it.isLetterOrDigit() }
            if (c.length == 6) { code = c; at = System.currentTimeMillis() }
        } catch (e: Exception) { }
    }
    fun take(): String? { val c = code; if (c != null && System.currentTimeMillis() - at > 86_400_000L) { code = null; return null }; return c }
    fun link(code: String) = "$BASE/?live=$code"
    fun send(ctx: android.content.Context, code: String) {
        try {
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "SEVENTEEN notes")
                .putExtra(Intent.EXTRA_TEXT, "Join my notes on SEVENTEEN. Open the link and log in: " + link(code))
            ctx.startActivity(Intent.createChooser(i, "Send link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { Toasts.show("Could not open the share sheet") }
    }
}

@Composable
fun LiveLinkDialog(uid: String, folder: String, code: String, onDismiss: () -> Unit, onOpen: (JSONObject) -> Unit) {
    val scope = rememberCoroutineScope()
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun go() { if (busy) return; busy = true; err = ""; scope.launch { val (n, e) = InkLive.join(uid, code, folder); busy = false; if (n != null) { PendingLive.code = null; onDismiss(); onOpen(n) } else err = e } }
    InkDialog({ if (!busy) { PendingLive.code = null; onDismiss() } }) {
        Text("Open shared notes?", style = ix(19f, FontWeight.Bold, Syne))
        Text("A friend sent you notes through a link. Open them now? What you can do (look only, or also edit) is set by your friend.", style = ix(13.5f, color = InkMuted), modifier = Modifier.padding(top = 6.dp))
        if (err.isNotEmpty()) Text(err, style = ix(13f, color = T.Danger), modifier = Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            InkBtn("Not now", onClick = { if (!busy) { PendingLive.code = null; onDismiss() } })
            InkBtn(if (busy) "Opening…" else "Open", true, { go() })
        }
    }
}
