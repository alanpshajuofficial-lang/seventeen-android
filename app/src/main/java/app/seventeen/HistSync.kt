package app.seventeen

import androidx.compose.runtime.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Keeps the shared history calendar in step while the app is open: when the account or today changes, and every few minutes. */
@Composable
fun HistSync(uid: String) {
    val slug = remember { (FirebaseAuth.getInstance().currentUser?.email ?: "").substringBefore("@") }
    var acct by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var tick by remember { mutableStateOf(0) }
    val key by produceState(todayKey()) { while (true) { delay(30000); value = todayKey() } }
    DisposableEffect(uid, key) {
        val l1: ListenerRegistration = Repo.acctRef(uid).addSnapshotListener { s, _ -> if (s != null) acct = s.data ?: emptyMap() }
        var first = true
        val l2: ListenerRegistration = Repo.dayRef(uid, key).addSnapshotListener { s, _ -> if (s != null) { if (first) first = false else tick++ } }
        onDispose { l1.remove(); l2.remove() }
    }
    LaunchedEffect(uid) { while (true) { delay(300000); tick++ } }
    val a = acct
    val sig = a?.let { "${it["share"]}|${HistShare.groupCodes(it)}|${it["name"]}|${it["setupDone"]}|${it["histDrop"]}" }
    var lastSig by remember { mutableStateOf("") }
    var lastKick by remember { mutableStateOf(0) }
    LaunchedEffect(sig, tick, HistShare.kick) {
        val cur = acct ?: return@LaunchedEffect
        delay(2500)
        val force = sig != lastSig || HistShare.kick != lastKick
        lastSig = sig ?: ""; lastKick = HistShare.kick
        try { HistShare.publish(uid, slug, cur, force) } catch (e: CancellationException) { throw e } catch (e: Exception) { }
    }
}
