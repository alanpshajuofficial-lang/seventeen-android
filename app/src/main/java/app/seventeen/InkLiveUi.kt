package app.seventeen

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** the "what friends can do / what is shared / more" block, the same words as the website */
class LiveForm(md: String = "view", img: Boolean = true, aud: Boolean = false, rep: Boolean = false, keep: Boolean = false, nz: Boolean = true) {
    var md by mutableStateOf(md); var img by mutableStateOf(img); var aud by mutableStateOf(aud); var rep by mutableStateOf(rep); var keep by mutableStateOf(keep); var nz by mutableStateOf(nz)
}

@Composable
private fun LiveOpt(kind: String, on: Boolean, title: String, sub: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = onClick).padding(vertical = 7.dp), verticalAlignment = Alignment.Top) {
        val sh = if (kind == "radio") CircleShape else RoundedCornerShape(5.dp)
        Box(Modifier.padding(top = 2.dp).size(20.dp).clip(sh).background(if (on) InkAccent else Color.Transparent).border(1.5.dp, if (on) InkAccent else InkMuted, sh), contentAlignment = Alignment.Center) {
            if (on) { if (kind == "radio") Box(Modifier.size(7.dp).clip(CircleShape).background(IT.priInk)) else InkIcon("chk", 13.dp, IT.priInk, width = 2.4f) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = ix(14.5f, FontWeight.Medium, color = if (enabled) IT.ink else InkMuted))
            Text(sub, style = ix(12f, color = InkMuted))
        }
    }
}

@Composable
private fun LiveHead(t: String) { Text(t, style = ix(11f, FontWeight.SemiBold, family = Plex, color = InkMuted, spacing = 0.8f), modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)) }

@Composable
fun LiveOptions(f: LiveForm) {
    LiveHead("WHAT FRIENDS CAN DO")
    LiveOpt("radio", f.md != "edit", "View only", "They can look and move around, but cannot change anything.") { f.md = "view" }
    LiveOpt("radio", f.md == "edit", "View and edit", "They can draw, write and change things with you.") { f.md = "edit" }
    LiveHead("WHAT IS SHARED")
    LiveOpt("check", f.img, "Photos", "Friends can see the photos in the shared notes.") { f.img = !f.img }
    LiveOpt("check", f.aud, "Audio", "Friends can hear the voice recordings in the shared notes.") { f.aud = !f.aud; if (!f.aud) f.rep = false }
    LiveOpt("check", f.rep && f.aud, "Replays", "Do you also want to share the replay? Friends can watch the writing move while the voice plays. Needs Audio on.", enabled = f.aud) { f.rep = !f.rep }
    LiveHead("MORE")
    LiveOpt("check", f.keep, "Have them have a copy", "When the session ends, friends keep their copy of the notes. If this is off, their copy disappears when you stop or the time runs out.") { f.keep = !f.keep }
    LiveOpt("check", f.nz, "Show drawing and laser as it happens", "Friends see each line while you are still drawing it. This uses more of your free daily Firebase allowance, so turn it off for very long sessions.") { f.nz = !f.nz }
}

@Composable
private fun Pick(label: String, value: String, items: List<Pair<String, String>>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 10.dp)) {
        Text(label, style = ix(12f, color = InkMuted))
        Box {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(12.dp)).background(InkFill).border(1.dp, InkEdge, RoundedCornerShape(12.dp)).clickable { open = true }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(items.firstOrNull { it.first == value }?.second ?: "", style = ix(14.5f), modifier = Modifier.weight(1f), maxLines = 1)
                InkIcon("chd", 16.dp, InkMuted)
            }
            DropdownMenu(open, { open = false }, Modifier.background(IT.dlg)) { items.forEach { (k, t) -> DropdownMenuItem(text = { Text(t, style = ix(14f)) }, onClick = { open = false; onPick(k) }) } }
        }
    }
}

private fun pathOf(all: List<JSONObject>, id: String): String {
    val out = ArrayList<String>(); var cur = all.firstOrNull { it.optString("id") == id }; var n = 0
    while (cur != null && n++ < 20) { out.add(0, cur.optString("name")); val p = cur.optString("p"); cur = if (p.isEmpty()) null else all.firstOrNull { it.optString("id") == p } }
    return out.joinToString(" › ")
}
private fun descNotes(all: List<JSONObject>, fid: String): List<String> {
    val out = ArrayList<String>()
    fun walk(id: String) { all.filter { it.optString("p") == id }.forEach { if (it.optString("k") == "f") walk(it.optString("id")) else if (it.optInt("ro") == 0) out.add(it.optString("id")) } }
    walk(fid); return out
}

/** Start a live session: one note, a folder, or everything */
@Composable
fun LiveStartDialog(uid: String, startNote: String?, onDismiss: () -> Unit, onStarted: () -> Unit, startFolder: String? = null) {
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<JSONObject>?>(null) }
    var kind by remember { mutableStateOf(if (startFolder != null) "folder" else if (startNote != null) "note" else "all") }
    var nid by remember { mutableStateOf(startNote ?: "") }
    var fid by remember { mutableStateOf(startFolder ?: "") }
    val f = remember { LiveForm() }
    var ms by remember { mutableStateOf(10800000L) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { try { all = InkRepo.listNodes(uid); val l = all!!; if (nid.isEmpty()) nid = l.firstOrNull { it.optString("k") == "n" && it.optInt("ro") == 0 }?.optString("id") ?: ""; if (fid.isEmpty()) fid = l.firstOrNull { it.optString("k") == "f" }?.optString("id") ?: "" } catch (e: Exception) { err = "Could not read your notes. Check your internet." } }
    val list = all ?: emptyList()
    val notes = list.filter { it.optString("k") == "n" && it.optInt("ro") == 0 }; val folders = list.filter { it.optString("k") == "f" }
    val ids = when (kind) { "note" -> if (nid.isEmpty()) emptyList() else listOf(nid); "folder" -> if (fid.isEmpty()) emptyList() else descNotes(list, fid); else -> notes.map { it.optString("id") } }
    val pg = ids.sumOf { id -> list.firstOrNull { it.optString("id") == id }?.optJSONArray("pg")?.length() ?: 0 }
    val bad = ids.isEmpty() || ids.size > 80 || pg > 250
    InkDialog({ if (!busy) onDismiss() }) {
        Column(Modifier.heightIn(max = 640.dp)) {
          Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Text("Draw together", style = ix(19f, FontWeight.Bold, Syne))
            Text("Choose what your friends can see. You can change all of this later while the session is running.", style = ix(13f, color = InkMuted), modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((k, t) in listOf("note" to "One note", "folder" to "A folder", "all" to "Everything")) {
                    Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(50)).background(if (kind == k) IT.acSoft else InkFill).border(1.dp, if (kind == k) InkAccent else InkEdge, RoundedCornerShape(50)).clickable { kind = k }, contentAlignment = Alignment.Center) { Text(t, style = ix(13f, FontWeight.Medium, color = if (kind == k) InkAccent else IT.ink)) }
                }
            }
            if (kind == "note") Pick("Note", nid, notes.map { it.optString("id") to pathOf(list, it.optString("id")) }) { nid = it }
            if (kind == "folder") Pick("Folder", fid, folders.map { it.optString("id") to pathOf(list, it.optString("id")) }) { fid = it }
            Text(if (all == null) "Loading your notes…" else if (ids.isEmpty()) "There is nothing to share here." else if (bad) "That is too much (${ids.size} notes, $pg pages). Choose a folder or a single note." else "Sharing ${ids.size} ${if (ids.size == 1) "note" else "notes"} · $pg ${if (pg == 1) "page" else "pages"}.", style = ix(12.5f, color = InkMuted), modifier = Modifier.padding(top = 8.dp))
            LiveOptions(f)
            Pick("Time limit", ms.toString(), InkLive.TIMES.map { it.first.toString() to it.second }) { ms = it.toLong() }
            if (err.isNotEmpty()) Text(err, style = ix(13f, color = T.Danger), modifier = Modifier.padding(top = 10.dp))
          }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                InkBtn("Cancel", onClick = { if (!busy) onDismiss() })
                InkBtn(if (busy) "Starting…" else "Start", true, {
                    if (!busy && !bad && all != null) { busy = true; err = ""
                        scope.launch { val e = InkLive.start(uid, ids, list, ms, f.md, f.img, f.aud, f.rep, f.keep, f.nz); busy = false; if (e.isEmpty()) onStarted() else err = e } }
                })
            }
        }
    }
}

/** the code, the time left and the way out */
@Composable
fun LiveInfoDialog(onDismiss: () -> Unit, onSettings: () -> Unit) {
    val s = InkLive.cur
    if (s == null) { LaunchedEffect(Unit) { onDismiss() }; return }
    val ctx = LocalContext.current
    InkDialog(onDismiss) {
        Text("Live session", style = ix(19f, FontWeight.Bold, Syne))
        Text("Tap Send link (WhatsApp, Telegram or anywhere). When your friend opens it, SEVENTEEN opens and, after they log in, they land on these notes. Or they can tap Join in the Ink library and type this code:", style = ix(13.5f, color = InkMuted), modifier = Modifier.padding(top = 6.dp))
        Text(InkLive.showCode(s.code), style = ix(36f, FontWeight.Bold, Syne, spacing = 4f), modifier = Modifier.padding(vertical = 12.dp).align(Alignment.CenterHorizontally))
        Text("Sharing ${s.notes.size} ${if (s.notes.size == 1) "note" else "notes"} · ${if (s.ro) "view only" else if (s.md == "edit") "view and edit" else "you can edit"} · photos ${if (s.img) "on" else "off"} · audio ${if (s.aud) "on" else "off"} · friends ${if (s.keep) "keep a copy" else "do not keep a copy"}", style = ix(13f, color = IT.ink2))
        Text("Time left: ${InkLive.fmtLeft(InkLive.left)}", style = ix(13f, FontWeight.SemiBold), modifier = Modifier.padding(top = 4.dp))
        if (!s.host) Text(if (s.keep) "The host lets you keep a copy when it ends." else "When this ends, your copy of these notes is removed.", style = ix(13f, color = InkMuted), modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(14.dp))
        @OptIn(ExperimentalLayoutApi::class) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InkBtn("Send link", true, { PendingLive.send(ctx, s.code) })
            InkBtn("Copy code", onClick = { try { (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("code", s.code)); Toasts.show("Code copied") } catch (e: Exception) { Toasts.show("Could not copy") } })
            if (s.host) InkBtn("Change settings", onClick = onSettings)
            InkBtn(if (s.host) "Stop sharing" else "Leave", onClick = { InkLive.stop(false); onDismiss() }, danger = true)
            InkBtn("Close", true, onDismiss)
        }
    }
}

@Composable
fun LiveSettingsDialog(onDismiss: () -> Unit) {
    val s = InkLive.cur
    if (s == null || !s.host) { LaunchedEffect(Unit) { onDismiss() }; return }
    val scope = rememberCoroutineScope()
    val f = remember { LiveForm(s.md, s.img, s.aud, s.rep, s.keep, s.nz) }
    var add by remember { mutableStateOf("0") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    InkDialog({ if (!busy) onDismiss() }) {
        Column(Modifier.heightIn(max = 640.dp)) {
          Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Text("Live settings", style = ix(19f, FontWeight.Bold, Syne))
            Text("Change anything while the session keeps running. Your friends keep the same code and nobody has to rejoin.", style = ix(13f, color = InkMuted), modifier = Modifier.padding(top = 6.dp))
            LiveOptions(f)
            Pick("Time left", add, listOf("0" to "Keep as it is (${InkLive.fmtLeft(InkLive.left)} left)") + InkLive.TIMES.map { it.first.toString() to "Set to ${it.second}" }) { add = it }
            if (err.isNotEmpty()) Text(err, style = ix(13f, color = T.Danger), modifier = Modifier.padding(top = 10.dp))
          }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                InkBtn("Cancel", onClick = { if (!busy) onDismiss() })
                InkBtn(if (busy) "Updating…" else "Save changes", true, {
                    if (!busy) { busy = true; err = ""
                        scope.launch { val e = InkLive.apply(f.md, f.img, f.aud, f.rep, f.keep, f.nz, add.toLong()); busy = false; if (e.isEmpty()) { Toasts.show("Live settings updated. Your friends keep the same code."); onDismiss() } else err = e } }
                })
            }
        }
    }
}

@Composable
fun LiveJoinDialog(uid: String, folder: String, onDismiss: () -> Unit, onOpen: (JSONObject) -> Unit) {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { delay(250); try { fr.requestFocus() } catch (e: Exception) { } }
    fun go() { if (busy) return; busy = true; err = ""; scope.launch { val (n, e) = InkLive.join(uid, code, folder); busy = false; if (n != null) { onDismiss(); onOpen(n) } else err = e } }
    InkDialog({ if (!busy) onDismiss() }) {
        Text("Join a live session", style = ix(19f, FontWeight.Bold, Syne))
        Text("Code", style = ix(12f, color = InkMuted), modifier = Modifier.padding(top = 12.dp))
        BasicTextField(code, { code = it.uppercase().filter { c -> c.isLetterOrDigit() || c == '-' }.take(7) }, singleLine = true, textStyle = ix(22f, FontWeight.SemiBold, Syne, spacing = 3f),
            cursorBrush = SolidColor(IT.ink), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = androidx.compose.ui.text.input.ImeAction.Go),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { go() }),
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).focusRequester(fr).clip(RoundedCornerShape(12.dp)).background(InkFill).border(1.dp, InkEdge, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
            decorationBox = { inner -> if (code.isEmpty()) Text("ABC-DEF", style = ix(22f, FontWeight.SemiBold, Syne, color = InkMuted, spacing = 3f)); inner() })
        if (err.isNotEmpty()) Text(err, style = ix(13f, color = T.Danger), modifier = Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            InkBtn("Cancel", onClick = { if (!busy) onDismiss() })
            InkBtn(if (busy) "Joining…" else "Join", true, { go() })
        }
    }
}

/** the red timer pill in the editor bar while a session runs */
@Composable
fun LivePill(onClick: () -> Unit) {
    InkLive.left
    Box(Modifier.padding(horizontal = 4.dp).height(30.dp).clip(RoundedCornerShape(50)).background(Color(0x29E5484D)).clickable(onClick = onClick).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Text("● " + InkLive.fmtLeft(InkLive.left), style = ix(11f, family = Plex, color = Color(0xFFFF8A8A)))
    }
}
