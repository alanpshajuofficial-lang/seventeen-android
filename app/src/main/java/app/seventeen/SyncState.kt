package app.seventeen

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.runtime.*
import com.google.firebase.firestore.FirebaseFirestoreException

/** Mirrors the website's save status: the dot on the profile chip, the red bar, and the line on the Profile card. */
object Sync {
    var state by mutableStateOf("ok")          // ok | saving | error
    var kind by mutableStateOf("")             // offline | rules | other
    var msg by mutableStateOf("")
    var at by mutableLongStateOf(0L)
    var online by mutableStateOf(true)
    private var pendAcct = false
    private var pendDay = false
    private var rulesErr = false
    private var pendAt = 0L

    fun pending(isAcct: Boolean, p: Boolean) {
        if (isAcct) pendAcct = p else pendDay = p
        recompute()
    }

    fun failed(e: Exception) {
        val denied = (e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
        if (denied) { rulesErr = true; kind = "rules"; msg = "Not saving to your account yet." } else { rulesErr = false }
        recompute()
    }

    fun netChanged(v: Boolean) { online = v; recompute() }

    private fun recompute() {
        val pend = pendAcct || pendDay
        val t = android.os.SystemClock.elapsedRealtime()
        if (!pend || !online) pendAt = 0L else if (pendAt == 0L) pendAt = t
        val was = state
        when {
            rulesErr -> { state = "error"; kind = "rules"; if (msg.isEmpty()) msg = "Not saving to your account yet." }
            pend && !online -> { state = "error"; kind = "offline"; msg = "Offline. Your changes are kept and will save when you are back." }
            // online, yet nothing gets through for a while: say so instead of letting two devices quietly drift apart
            pend && t - pendAt > 40000 -> { state = "error"; kind = "wait"; msg = "Your latest changes have not reached the cloud yet, so other devices do not show them. They are safe here and upload by themselves." }
            pend -> { state = "saving"; kind = ""; msg = "" }
            else -> { state = "ok"; kind = ""; msg = ""; if (was != "ok") at = System.currentTimeMillis() }
        }
    }

    /** called every few seconds, so a save that is stuck is noticed */
    fun tick() { if (pendAcct || pendDay) recompute() }

    fun clear() { pendAt = 0L; pendAcct = false; pendDay = false; rulesErr = false; state = "ok"; kind = ""; msg = "" }

    fun line(): String {
        if (state == "error") return msg
        if (state == "saving") return "Saving…"
        val t = if (at > 0) " Last saved " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(at)) + "." else ""
        return "Live: changes from your other devices appear on their own.$t"
    }

    fun detail(): String = when (kind) {
        "rules" -> "Your account could not be written to. Check that the Firestore rules are published (the file firestore.rules from the site folder), then come back here. Everything you did meanwhile is kept on this device and uploads by itself."
        "wait" -> "Nothing is lost. The usual reason is that the database's free daily limit was reached. It starts fresh once a day (early afternoon in India), and then everything uploads by itself."
        "offline" -> "Nothing is lost. This device keeps your changes and sends them as soon as the connection returns."
        else -> line()
    }

    @Composable
    fun Watch(ctx: Context) {
        LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(5000); tick() } }
        DisposableEffect(Unit) {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { netChanged(true) }
                override fun onLost(network: Network) { netChanged(false) }
            }
            try { cm?.registerDefaultNetworkCallback(cb) } catch (e: Exception) { }
            onDispose { try { cm?.unregisterNetworkCallback(cb) } catch (e: Exception) { } }
        }
    }
}
