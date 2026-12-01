package app.seventeen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private val InkCard = Color(0xFF111114)
private val InkMute = Color(0xFF9A9AA5)
private val InkBad = Color(0xFFFF7A7A)

/** Collects what changed on a page and saves it a moment after you stop drawing. */
class PageSaver(val uid: String, val pid: String, val base: JSONObject) {
    val added = LinkedHashMap<String, JSONObject>(); val removed = HashSet<String>(); val updated = LinkedHashMap<String, JSONObject>()
    fun add(o: JSONObject) { removed.remove(o.optString("id")); added[o.optString("id")] = o }
    fun remove(l: List<JSONObject>) { l.forEach { val id = it.optString("id"); added.remove(id); updated.remove(id); removed.add(id) } }
    fun update(o: JSONObject) { val id = o.optString("id"); if (added.containsKey(id)) added[id] = JSONObject(o.toString()) else updated[id] = JSONObject(o.toString()) }
    fun dirty() = added.isNotEmpty() || removed.isNotEmpty() || updated.isNotEmpty()
    suspend fun flush() {
        if (!dirty()) return
        val a = added.values.toList(); val r = removed.toSet(); val u = updated.toMap()
        InkRepo.commit(uid, pid, base, a, r, u)
        a.forEach { added.remove(it.optString("id")) }; removed.removeAll(r); u.keys.forEach { updated.remove(it) }
    }
}

@Composable
fun InkScreen(uid: String, onFull: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<JSONObject>?>(null) }
    var msg by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<JSONObject?>(null) }
    var dlg by remember { mutableStateOf("") }
    var nameTxt by remember { mutableStateOf("") }
    fun load() { scope.launch { try { all = InkRepo.listNodes(uid); msg = "" } catch (e: Exception) { msg = "Could not load your notes: " + (e.message ?: "").take(140) } } }
    LaunchedEffect(uid) { load() }
    LaunchedEffect(open) { onFull(open != null) }

    if (open != null) { NoteEditor(uid, open!!, onBack = { open = null; load() }); return }

    val nodes = all
    val path = ArrayList<JSONObject>()
    run { var c = folder; var g = 0; while (c.isNotEmpty() && g++ < 30) { val n = nodes?.firstOrNull { it.optString("id") == c } ?: break; path.add(0, n); c = n.optString("p") } }
    BackHandler(enabled = folder.isNotEmpty()) { folder = path.lastOrNull()?.optString("p") ?: "" }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (folder.isNotEmpty()) OutlinedButton(onClick = { folder = path.lastOrNull()?.optString("p") ?: "" }) { Text("Up") }
            Text(if (path.isEmpty()) "Ink notes" else path.joinToString(" / ") { it.optString("name") }, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Button(onClick = { nameTxt = ""; dlg = "nb" }) { Text("New") }
            OutlinedButton(onClick = { nameTxt = ""; dlg = "f" }) { Text("Folder") }
        }
        if (msg.isNotEmpty()) Text(msg, color = InkBad)
        if (nodes == null) { if (msg.isEmpty()) Text("Loading notes…", color = InkMute); return@Column }
        val kids = nodes.filter { it.optString("p") == folder }.sortedWith(compareBy({ if (it.optString("k") == "f") 0 else 1 }, { -it.optLong("ts", 0) }))
        if (kids.isEmpty()) Text("Nothing here yet. Tap New to make a notebook.", color = InkMute)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(kids, key = { it.optString("id") }) { n ->
                val isF = n.optString("k") == "f"
                Row(Modifier.fillMaxWidth().card().clickable { if (isF) folder = n.optString("id") else open = n }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(n.optString("name", "Untitled"), fontWeight = FontWeight.SemiBold)
                        Text(if (isF) "Folder" else (n.optJSONArray("pg")?.length() ?: 0).toString() + " page" + (if ((n.optJSONArray("pg")?.length() ?: 0) == 1) "" else "s"), color = InkMute, fontSize = 12.sp)
                    }
                    Text(if (isF) "›" else "", color = InkMute, fontSize = 22.sp)
                }
            }
        }
    }
    if (dlg.isNotEmpty()) {
        AlertDialog(onDismissRequest = { dlg = "" }, title = { Text(if (dlg == "nb") "New notebook" else "New folder") },
            text = { OutlinedTextField(nameTxt, { nameTxt = it }, label = { Text("Name") }, singleLine = true) },
            confirmButton = { TextButton(onClick = {
                val kind = dlg; dlg = ""
                scope.launch { try { if (kind == "nb") { val n = InkRepo.createNotebook(uid, folder, nameTxt); open = n } else { InkRepo.createFolder(uid, folder, nameTxt); load() } } catch (e: Exception) { msg = "Could not create it: " + (e.message ?: "").take(140) } }
            }) { Text("Create") } },
            dismissButton = { TextButton(onClick = { dlg = "" }) { Text("Cancel") } })
    }
}

@Composable
fun NoteEditor(uid: String, note: JSONObject, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pageIdx by remember { mutableStateOf(0) }
    var ids by remember { mutableStateOf((0 until (note.optJSONArray("pg")?.length() ?: 0)).map { note.optJSONArray("pg")!!.optString(it) }) }
    var page by remember { mutableStateOf<JSONObject?>(null) }
    var saver by remember { mutableStateOf<PageSaver?>(null) }
    var msg by remember { mutableStateOf("") }
    var tool by remember { mutableStateOf("pen") }
    var color by remember { mutableStateOf("#ffffff") }
    var wd by remember { mutableStateOf(3f) }
    var finger by remember { mutableStateOf(true) }
    var view by remember { mutableStateOf<InkView?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var saved by remember { mutableStateOf(true) }
    var sel by remember { mutableStateOf<JSONObject?>(null) }
    var ask by remember { mutableStateOf<Triple<String, Float, Float>?>(null) }
    var editSel by remember { mutableStateOf(false) }
    var txt by remember { mutableStateOf("") }
    val sentSoFar = remember { HashMap<String, Int>() }

    suspend fun flushNow() { try { saver?.flush(); saved = true; msg = "" } catch (e: Exception) { msg = "Could not save: " + (e.message ?: "").take(140) } }
    fun leave() { scope.launch { flushNow(); onBack() } }
    BackHandler { leave() }

    LaunchedEffect(pageIdx, ids) {
        flushNow(); page = null
        val id = ids.getOrNull(pageIdx) ?: return@LaunchedEffect
        try {
            val p = InkRepo.loadPage(uid, id) ?: JSONObject().apply { put("id", id); put("n", note.optString("id")); put("ts", 0); put("bg", "#000000"); put("tp", "g"); put("sp", 24); put("w", 794); put("h", 559); put("o", JSONArray()) }
            page = p; saver = PageSaver(uid, id, JSONObject(p.toString()))
        } catch (e: Exception) { msg = "Could not open the page: " + (e.message ?: "").take(140) }
    }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }
    // Other devices: strokes arrive live, and saved pages are merged in.
    DisposableEffect(uid, note.optString("id")) {
        var first = true
        val reg = InkRepo.opsCol(uid).addSnapshotListener { snap, _ ->
            if (snap == null) return@addSnapshotListener
            val f = first; first = false
            if (f) return@addSnapshotListener
            for (c in snap.documentChanges) {
                if (c.type != com.google.firebase.firestore.DocumentChange.Type.ADDED) continue
                val d = c.document
                if (d.getString("by") == InkRepo.BY) continue
                if (d.getString("n") != note.optString("id") || d.getString("pg") != ids.getOrNull(pageIdx)) continue
                if (System.currentTimeMillis() - (d.getLong("ts") ?: 0L) > 300000) continue
                view?.remoteOp(d.getString("sid"), d.getString("j") ?: continue)
            }
        }
        onDispose { reg.remove() }
    }
    DisposableEffect(uid, ids.getOrNull(pageIdx)) {
        val pid = ids.getOrNull(pageIdx)
        var seen = 0L
        val reg = if (pid == null) null else InkRepo.pageDoc(uid, pid).addSnapshotListener { s, _ ->
            if (s == null || !s.exists()) return@addSnapshotListener
            val ts = s.getLong("ts") ?: 0L
            if (s.getString("by") == InkRepo.BY || ts <= seen) { seen = maxOf(seen, ts); return@addSnapshotListener }
            seen = ts
            try {
                val remote = JSONObject(s.getString("j") ?: return@addSnapshotListener).optJSONArray("o") ?: return@addSnapshotListener
                val sv = saver; val out = JSONArray(); val have = HashSet<String>()
                for (i in 0 until remote.length()) { val o = remote.optJSONObject(i) ?: continue; val id = o.optString("id"); if (sv != null && sv.removed.contains(id)) continue; have.add(id); out.put(sv?.updated?.get(id) ?: o) }
                sv?.added?.values?.forEach { if (!have.contains(it.optString("id"))) out.put(it) }
                view?.replaceObjects(out)
            } catch (e: Exception) { }
        }
        onDispose { reg?.remove() }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { leave() }) { Text("Back") }
            Text(note.optString("name"), modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(if (saved) "Saved" else "Saving…", color = InkMute, fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((t, label) in listOf("pen" to "Pen", "hl" to "Marker", "eraser" to "Eraser", "line" to "Line", "rect" to "Box", "ell" to "Oval", "text" to "Text", "sticky" to "Sticky", "sel" to "Select")) {
                if (tool == t) Button(onClick = {}, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(label, fontSize = 13.sp) } else OutlinedButton(onClick = { tool = t; view?.tool = t; if (t != "sel") view?.clearSelection() }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(label, fontSize = 13.sp) }
            }
            OutlinedButton(onClick = { view?.undoLast() }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Undo", fontSize = 13.sp) }
            OutlinedButton(onClick = { view?.refit() }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Fit", fontSize = 13.sp) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for (c in listOf("#ffffff", "#ff5a5a", "#ffd24a", "#5be08a", "#5aa9ff", "#ff7ad9", "#000000")) {
                Box(Modifier.size(28.dp).background(Color(android.graphics.Color.parseColor(c)), CircleShape).clickable { color = c; view?.color = c; if (tool == "eraser") { tool = "pen"; view?.tool = "pen" } }.then(if (color == c) Modifier.background(Color.Transparent) else Modifier))
            }
            for ((w, l) in listOf(2f to "S", 4f to "M", 8f to "L")) {
                if (wd == w) Button(onClick = {}, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.height(32.dp)) { Text(l, fontSize = 12.sp) } else OutlinedButton(onClick = { wd = w; view?.penW = w }, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.height(32.dp)) { Text(l, fontSize = 12.sp) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(checked = finger, onCheckedChange = { finger = it; view?.fingerDraws = it }, modifier = Modifier.height(28.dp)); Text(" Finger", color = InkMute, fontSize = 12.sp) }
        }
        if (msg.isNotEmpty()) Text(msg, color = InkBad, modifier = Modifier.padding(horizontal = 8.dp), fontSize = 12.sp)
        if (sel != null) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { view?.deleteSelected() }) { Text("Delete", color = InkBad) }
            OutlinedButton(onClick = { view?.duplicateSelected() }) { Text("Duplicate") }
            if (sel?.optString("t") == "tx" || sel?.optString("t") == "st") OutlinedButton(onClick = { txt = sel?.optString("tx") ?: ""; editSel = true }) { Text("Edit text") }
            Text(" Drag to move", color = InkMute, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterVertically))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                InkView(ctx).also { v ->
                    v.tool = tool; v.color = color; v.penW = wd; v.fingerDraws = finger
                    v.onAdded = { o -> InkRepo.sendOp(uid, note.optString("id"), ids.getOrNull(pageIdx) ?: "", null, o.toString()); saver?.add(o); saved = false; job?.cancel(); job = scope.launch { delay(500); flushNow() } }
                    v.onRemoved = { l -> saver?.remove(l); saved = false; job?.cancel(); job = scope.launch { delay(500); flushNow() } }
                    v.onUpdated = { o -> saver?.update(o); saved = false; job?.cancel(); job = scope.launch { delay(500); flushNow() } }
                    v.onAskText = { k, x, y -> txt = ""; ask = Triple(k, x, y) }
                    v.onSelection = { o -> sel = o }
                    v.onLive = { sid, pts, first, hl ->
                        val op = JSONObject(); op.put("k", "a"); op.put("f", 0)
                        val arr = JSONArray(); pts.forEach { arr.put(it.toDouble()) }; op.put("p", arr)
                        if (first) { val sp = JSONObject(); sp.put("c", v.color); sp.put("w", if (hl) maxOf(v.penW, 14f).toDouble() else v.penW.toDouble()); sp.put("a", if (hl) 0.38 else 1); op.put("s", sp) } else op.put("f", sentSoFar[sid] ?: 0)
                        sentSoFar[sid] = (sentSoFar[sid] ?: 0) + pts.size
                        InkRepo.sendOp(uid, note.optString("id"), ids.getOrNull(pageIdx) ?: "", sid, op.toString())
                    }
                    view = v
                }
            }, update = { v -> if (v.page !== page) v.page = page })
            if (page == null && msg.isEmpty()) Text("Opening the page…", color = InkMute, modifier = Modifier.align(Alignment.Center))
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(enabled = pageIdx > 0, onClick = { pageIdx-- }) { Text("‹") }
            Text("Page ${pageIdx + 1} of ${ids.size}", color = InkMute)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { scope.launch { try { flushNow(); val p = InkRepo.addPage(uid, note); ids = ids + p.getString("id"); pageIdx = ids.size - 1 } catch (e: Exception) { msg = "Could not add a page: " + (e.message ?: "").take(140) } } }) { Text("+ Page") }
                OutlinedButton(enabled = pageIdx < ids.size - 1, onClick = { pageIdx++ }) { Text("›") }
            }
        }
    }
    if (ask != null || editSel) {
        AlertDialog(onDismissRequest = { ask = null; editSel = false }, title = { Text(if (editSel) "Edit text" else if (ask?.first == "sticky") "Sticky note" else "Text") },
            text = { OutlinedTextField(txt, { txt = it }, label = { Text("Type here") }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = {
                val a = ask; val es = editSel; val t = txt; ask = null; editSel = false
                if (es) view?.setSelectedText(t) else if (a != null) view?.addText(a.first, a.second, a.third, t)
            }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { ask = null; editSel = false }) { Text("Cancel") } })
    }
}
