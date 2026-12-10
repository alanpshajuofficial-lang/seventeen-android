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
        val was = state
        when {
            rulesErr -> { state = "error"; kind = "rules"; if (msg.isEmpty()) msg = "Not saving to your account yet." }
            pend && !online -> { state = "error"; kind = "offline"; msg = "Offline. Your changes are kept and will save when you are back." }
            pend -> { state = "saving"; kind = ""; msg = "" }
            else -> { state = "ok"; kind = ""; msg = ""; if (was != "ok") at = System.currentTimeMillis() }
        }
    }

    fun clear() { pendAcct = false; pendDay = false; rulesErr = false; state = "ok"; kind = ""; msg = "" }

    fun line(): String {
        if (state == "error") return msg
        if (state == "saving") return "Saving…"
        val t = if (at > 0) " Last saved " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(at)) + "." else ""
        return "Live: changes from your other devices appear on their own.$t"
    }

    fun detail(): String = when (kind) {
        "rules" -> "Your account could not be written to. Check that the Firestore rules are published (the file firestore.rules from the site folder), then come back here. Everything you did meanwhile is kept on this device and uploads by itself."
        "offline" -> "Nothing is lost. This device keeps your changes and sends them as soon as the connection returns."
        else -> line()
    }

    @Composable
    fun Watch(ctx: Context) {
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
