package app.seventeen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Keeps the open note in step with your other devices (same account):
 *  - a live session started on another device shows here too, and you can draw, erase and change friends' drawings from here;
 *  - when it is stopped on another device, this device stops following it;
 *  - pages added, removed or moved on another device appear here, so the page list never points at a page that is gone.
 */
@Composable
fun NoteWatch(uid: String, note: JSONObject, ids: List<String>, onIds: (List<String>) -> Unit) {
    val nid = note.optString("id")
    val curIds by rememberUpdatedState(ids)
    val setIds by rememberUpdatedState(onIds)
    var ask by remember(nid) { mutableStateOf(false) }
    var asked by remember(nid) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    DisposableEffect(uid, nid) {
        val hook: (String, List<String>) -> Unit = { id, l -> if (id == nid) setIds(l) }
        PageLoad.synced = hook
        val reg = try { InkRepo.nodeDoc(uid, nid).addSnapshotListener { s, _ ->
            if (s == null || !s.exists()) return@addSnapshotListener
            if (s.getString("by") == InkRepo.BY) return@addSnapshotListener   // this device's own save
            val n = try { JSONObject(s.getString("j") ?: return@addSnapshotListener) } catch (e: Exception) { return@addSnapshotListener }
            if (InkRepo.isBin(n)) return@addSnapshotListener
            val code = n.optString("live")
            val liveOn = code.isNotEmpty() && n.optLong("lexp") > System.currentTimeMillis()
            if (InkOff.isOff(nid)) {
                // Offline on this device: nothing from the cloud is taken in, but a live session from your other device is offered once
                if (liveOn && InkLive.cur?.code != code && asked != code) { asked = code; ask = true }
                return@addSnapshotListener
            }
            for (k in InkLive.LFK) if (n.has(k)) note.put(k, n.get(k)) else note.remove(k)
            if (liveOn) InkLive.openNote(uid, note) else InkLive.endedElsewhere(nid)
            val pg = n.optJSONArray("pg")
            // while a live session runs the room says which pages there are: an older list saved by my other device never takes one away or brings one back
            if (InkLive.active(nid)?.core?.ready != true && pg != null && pg.length() > 0) {
                val l = (0 until pg.length()).map { pg.optString(it) }
                if (l != curIds) { note.put("pg", pg); setIds(l) }
            }
        } } catch (e: Exception) { null }
        onDispose { reg?.remove(); if (PageLoad.synced === hook) PageLoad.synced = null }
    }
    if (ask) InkDialog({ if (!busy) ask = false }) {
        Text("Shared live from your other device", style = ix(18f, FontWeight.Bold, Syne))
        Text("This note is being shared live from another of your devices, but it is set to Offline here. Switch it to Online to see and change the live drawing from this device too. Your offline writing is synced first.", style = ix(13f, color = InkMuted), modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            InkBtn("Not now", onClick = { if (!busy) ask = false })
            InkBtn(if (busy) "Switching…" else "Switch to Online", true, {
                if (!busy) { busy = true
                    scope.launch {
                        val m = try { InkRepo.offSync(uid, note, true) } catch (e: Exception) { null }
                        busy = false; ask = false
                        if (m == null) { Toasts.show("Could not switch to Online. Check your internet."); return@launch }
                        for (k in m.keys().asSequence().toList()) note.put(k, m.get(k))
                        val pg = m.optJSONArray("pg"); if (pg != null && pg.length() > 0) setIds((0 until pg.length()).map { pg.optString(it) })
                        InkLive.openNote(uid, note)
                        Toasts.show("This note is online now.")
                    }
                }
            })
        }
    }
}
