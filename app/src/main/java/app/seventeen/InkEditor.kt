package app.seventeen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.firebase.firestore.DocumentChange
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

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

private fun cc(s: String) = Color(InkDraw.col(s, android.graphics.Color.WHITE))

@Composable
private fun TB(icon: String, on: Boolean = false, dim: Boolean = false, label: String = icon, onClick: () -> Unit) {
    Box(Modifier.size(38.dp).semantics { contentDescription = label }.clip(RoundedCornerShape(12.dp)).background(if (on) Color(0x33B196FF) else Color.Transparent).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        InkIcon(icon, 21.dp, if (on) InkAccent else if (dim) Color(0x55FFFFFF) else T.Ink)
    }
}
@Composable private fun Sep() { Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(22.dp).background(Color(0x22FFFFFF))) }

@Composable
fun NoteEditor(uid: String, note: JSONObject, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val ts = remember { ToolState(ctx) }
    @Suppress("UNUSED_VARIABLE") val rev = ts.rev
    var pageIdx by remember { mutableStateOf(0) }
    var ids by remember { mutableStateOf((0 until (note.optJSONArray("pg")?.length() ?: 0)).map { note.optJSONArray("pg")!!.optString(it) }) }
    var page by remember { mutableStateOf<JSONObject?>(null) }
    var saver by remember { mutableStateOf<PageSaver?>(null) }
    var msg by remember { mutableStateOf("") }
    var view by remember { mutableStateOf<InkView?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var saved by remember { mutableStateOf(true) }
    var zoom by remember { mutableStateOf(100) }
    var sel by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var selRect by remember { mutableStateOf<android.graphics.RectF?>(null) }
    var textEdit by remember { mutableStateOf<Pair<JSONObject, Boolean>?>(null) }
    var opts by remember { mutableStateOf("") }
    var pagesDlg by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var colorDlg by remember { mutableStateOf(false) }
    var pageSet by remember { mutableStateOf(false) }
    var findDlg by remember { mutableStateOf(false) }
    var calc by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }
    var undoable by remember { mutableStateOf(false) }
    val sent = remember { HashMap<String, Int>() }
    val nid = note.optString("id")

    suspend fun flushNow() { try { if (!InkSet.pause(ctx)) saver?.flush(); saved = true; msg = "" } catch (e: Exception) { msg = "Could not save: " + (e.message ?: "").take(140) } }
    fun queue() { saved = false; undoable = view?.canUndo() == true; job?.cancel(); job = scope.launch { delay(500); flushNow() } }
    fun leave() { scope.launch {
        flushNow()
        try { val p0 = if (pageIdx == 0) page else null; if (p0 != null) { note.put("th", InkRepo.thumbnail(p0)); InkRepo.putNode(uid, note) } } catch (e: Exception) { }
        onBack() } }
    BackHandler { if (opts.isNotEmpty()) opts = "" else if (sel.isNotEmpty()) view?.clearSelection() else leave() }
    LaunchedEffect(toast) { if (toast.isNotEmpty()) { delay(2200); toast = "" } }

    LaunchedEffect(pageIdx, ids) {
        flushNow(); page = null
        val id = ids.getOrNull(pageIdx) ?: return@LaunchedEffect
        try {
            val p = InkRepo.loadPage(uid, id) ?: InkRepo.newPage(nid).also { it.put("id", id) }
            page = p; saver = PageSaver(uid, id, JSONObject(p.toString()))
        } catch (e: Exception) { msg = "Could not open the page: " + (e.message ?: "").take(140) }
    }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }
    DisposableEffect(uid, nid, pageIdx) {
        var first = true
        val reg = InkRepo.opsCol(uid).addSnapshotListener { snap, _ ->
            if (snap == null) return@addSnapshotListener
            val f = first; first = false
            if (f || InkSet.pause(ctx)) return@addSnapshotListener
            for (c in snap.documentChanges) {
                if (c.type != DocumentChange.Type.ADDED) continue
                val d = c.document
                if (d.getString("by") == InkRepo.BY || d.getString("n") != nid || d.getString("pg") != ids.getOrNull(pageIdx)) continue
                if (System.currentTimeMillis() - (d.getLong("ts") ?: 0L) > 300000) continue
                view?.remoteOp(d.getString("sid"), d.getString("j") ?: continue)
            }
        }
        onDispose { reg.remove() }
    }
    DisposableEffect(uid, ids.getOrNull(pageIdx)) {
        val pid = ids.getOrNull(pageIdx); var seen = 0L
        val reg = if (pid == null) null else InkRepo.pageDoc(uid, pid).addSnapshotListener { s, _ ->
            if (s == null || !s.exists() || InkSet.pause(ctx)) return@addSnapshotListener
            val t = s.getLong("ts") ?: 0L
            if (s.getString("by") == InkRepo.BY || t <= seen) { seen = maxOf(seen, t); return@addSnapshotListener }
            seen = t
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

    val photoPick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            try {
                val r = withContext(kotlinx.coroutines.Dispatchers.IO) { InkPhoto.prepare(ctx, uri) }
                if (r == null) toast = "Could not open that photo." else { view?.placeImage(r.first, r.second, r.third); toast = "Photo added" }
            } catch (e: Exception) { toast = "Could not add that photo." }
        }
    }
    fun exportPage(png: Boolean) {
        val b = view?.exportBitmap() ?: run { toast = "Nothing to export yet."; return }
        scope.launch {
            try {
                val f = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val dir = java.io.File(ctx.cacheDir, "ink"); dir.mkdirs(); val file = java.io.File(dir, (note.optString("name", "note").replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "note" }) + "-page" + (pageIdx + 1) + ".png")
                    java.io.FileOutputStream(file).use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }; file }
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
                val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/png").putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                ctx.startActivity(android.content.Intent.createChooser(i, "Share page"))
            } catch (e: Exception) { toast = "Could not export that page." }
        }
    }

    fun pick(t: String) { if (ts.tool == t) { opts = if (opts == t) "" else t } else { ts.tool = t; opts = ""; ts.change(); view?.clearSelection() } }

    Column(Modifier.fillMaxSize().background(Color(0xFF47474D))) {
        // ---- the single top toolbar, scrolls sideways on narrow screens
        Row(Modifier.fillMaxWidth().background(Color(0xFF05060A)).statusBarsPadding().height(54.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TB("back", label = "Back to library") { leave() }
            Sep(); TB("grid", label = "All pages") { pagesDlg = true }
            TB("plus", label = "Add page") { scope.launch { try { flushNow(); val p = InkRepo.addPage(uid, note); ids = ids + p.getString("id"); pageIdx = ids.size - 1; toast = "Page added" } catch (e: Exception) { msg = "Could not add a page." } } }
            Sep()
            TB("sel", ts.tool == "sel", label = "Select") { pick("sel") }
            TB("pen", ts.tool == "pen" || ts.tool == "hl", label = "Pen") { pick(if (ts.tool == "hl") "hl" else "pen") }
            TB("er", ts.tool == "er", label = "Eraser") { pick("er") }
            TB("laser", ts.tool == "lz", label = "Laser") { pick("lz") }
            TB("sh", ts.tool == "sh", label = "Shapes") { pick("sh") }
            TB("cn", ts.tool == "cn", label = "Connector") { pick("cn") }
            Box { TB("plus", ts.tool == "tx" || ts.tool == "st" || ts.tool == "hl", label = "More tools") { moreMenu = true }
                androidx.compose.material3.DropdownMenu(moreMenu, { moreMenu = false }) {
                    for ((t, lab) in listOf("hl" to "Highlighter", "tx" to "Text", "st" to "Sticky note")) androidx.compose.material3.DropdownMenuItem(text = { Text(lab, style = sx(14f)) }, onClick = { moreMenu = false; ts.tool = t; opts = t; ts.change() })
                }
            }
            val cfg = ts.cfg(ts.tool)
            if (cfg != null && cfg.ps.isNotEmpty()) {
                Sep()
                if (ts.tool == "pen") TB("dot", false) { ts.pt = if (ts.pt == "ink") "brush" else "ink"; ts.change(); toast = if (ts.pt == "ink") "Ink pen" else "Brush pen" }
                for (i in 0..2) {
                    val sz = (5 + i * 3.5f).dp
                    Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(if (cfg.wi == i) Color(0x33B196FF) else Color.Transparent).clickable { cfg.wi = i; cfg.w = cfg.ps[i]; ts.change() }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(sz).background(if (cfg.wi == i) InkAccent else T.Ink, CircleShape))
                    }
                }
            }
            if (ts.tool in listOf("pen", "hl", "sh", "cn", "lz", "tx")) {
                Sep()
                val cur = ts.color()
                ts.rec.forEach { c ->
                    Box(Modifier.padding(horizontal = 3.dp).size(26.dp).background(cc(c), CircleShape).border(if (c.equals(cur, true)) 2.5.dp else 1.dp, if (c.equals(cur, true)) Color.White else Color(0x44FFFFFF), CircleShape).clickable { ts.setColor(c) })
                }
                TB("more", label = "More colours") { colorDlg = true }
            }
            TB("im", label = "Photo") { photoPick.launch("image/*") }
            Sep()
            TB("share", label = "Share or export") { exportPage(true) }
            TB("calc", calc, label = "Calculator") { calc = !calc }
            TB("search", label = "Find in note") { findDlg = true }
            TB("cfg", label = "Page settings") { pageSet = true }
            TB("stylus", !ts.fg) { ts.fg = !ts.fg; ts.change(); toast = if (ts.fg) "Finger drawing on" else "Finger drawing off: use the pen" }
            TB("undo", dim = !undoable, label = "Undo") { if (view?.undo() == true) queue() }
            TB("redo", label = "Redo") { if (view?.redoLast() == true) queue() }
            Spacer(Modifier.width(8.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                InkView(c).also { v ->
                    v.ts = ts
                    v.onAdded = { o -> if (!InkSet.pause(ctx)) InkRepo.sendOp(uid, nid, ids.getOrNull(pageIdx) ?: "", null, o.toString()); saver?.add(o); queue() }
                    v.onRemoved = { l -> saver?.remove(l); queue() }
                    v.onUpdated = { o -> saver?.update(o); queue() }
                    v.onEditText = { o, isNew -> textEdit = o to isNew }
                    v.onSelection = { l, r -> sel = l; selRect = r }
                    v.onZoom = { zoom = it }
                    v.onToast = { toast = it }
                    v.onToolSwitch = { opts = "" }
                    v.onLive = { sid, xs, prs, first, spec ->
                        if (!InkSet.pause(ctx)) {
                            val op = JSONObject(); val from = if (first) 0 else (sent[sid] ?: 0)
                            op.put("f", from); op.put("p", JSONArray(xs.map { it.toDouble() })); if (prs.isNotEmpty()) op.put("r", JSONArray(prs.map { it.toDouble() })); if (spec != null) op.put("s", spec)
                            sent[sid] = from + xs.size
                            InkRepo.sendOp(uid, nid, ids.getOrNull(pageIdx) ?: "", sid, op.toString())
                        }
                    }
                    view = v
                }
            }, update = { v -> if (v.page !== page) v.page = page })
            if (page == null && msg.isEmpty()) Text("Opening the page…", style = sx(14f, color = Color(0xFFC9CBD6)), modifier = Modifier.align(Alignment.Center))
            // zoom pill
            Row(Modifier.align(Alignment.TopEnd).padding(12.dp).background(Color(0xE6101116), RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TB("minus") { view?.zoomStep(1f / 1.25f) }
                Text("$zoom%", style = sx(13f, FontWeight.SemiBold, Plex), modifier = Modifier.widthIn(min = 46.dp).clickable { view?.refit() }, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                TB("plus") { view?.zoomStep(1.25f) }
            }
            if (calc) InkCalculator(Modifier.align(Alignment.TopEnd).padding(top = 64.dp, end = 12.dp)) { calc = false }
            // page switcher
            if (ids.size > 1) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp).background(Color(0xE6101116), RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).clip(CircleShape).clickable(enabled = pageIdx > 0) { pageIdx-- }, contentAlignment = Alignment.Center) { InkIcon("chl", 20.dp, if (pageIdx > 0) T.Ink else Color(0x44FFFFFF)) }
                Text("${pageIdx + 1} / ${ids.size}", style = sx(13f, FontWeight.SemiBold, Plex), modifier = Modifier.padding(horizontal = 8.dp))
                Box(Modifier.size(38.dp).clip(CircleShape).clickable(enabled = pageIdx < ids.size - 1) { pageIdx++ }, contentAlignment = Alignment.Center) { InkIcon("chr", 20.dp, if (pageIdx < ids.size - 1) T.Ink else Color(0x44FFFFFF)) }
            }
            // tool options
            if (opts.isNotEmpty()) ToolOptions(ts, opts, Modifier.align(Alignment.TopStart).padding(10.dp)) { opts = "" }
            // selection bar
            if (sel.isNotEmpty()) SelectionBar(ts, sel, view, Modifier.align(Alignment.TopCenter).padding(top = 10.dp).padding(end = 120.dp), onEdit = { o -> textEdit = o to false }) { queue() }
            if (msg.isNotEmpty()) Text(msg, style = sx(12.5f, color = T.Danger), modifier = Modifier.align(Alignment.BottomStart).padding(12.dp).background(Color(0xE6101116), RoundedCornerShape(12.dp)).padding(10.dp))
            if (toast.isNotEmpty()) Text(toast, style = sx(13.5f), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 70.dp).background(Color(0xF022242C), RoundedCornerShape(50)).padding(horizontal = 18.dp, vertical = 10.dp))
            Text(if (saved) "" else "Saving…", style = sx(11f, family = Plex, color = Color(0xFFC9CBD6)), modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp))
        }
    }

    textEdit?.let { (o, isNew) ->
        val sticky = o.optString("t") == "st"
        var t by remember(o) { mutableStateOf(o.optString("tx")) }
        InkDialog({ textEdit = null; if (isNew) { /* nothing was added */ } }) {
            Text(if (sticky) "Sticky note" else "Text", style = sx(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(12.dp))
            OutlinedTextField(t, { t = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp))
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                InkBtn("Cancel", onClick = { textEdit = null })
                InkBtn("Done", true, { textEdit = null; view?.commitText(o, t, isNew); queue() })
            }
        }
    }
    if (pageSet) page?.let { pg ->
        var bg by remember { mutableStateOf(pg.optString("bg", "#000000")) }
        val tpNames = mapOf("b" to "Blank", "l" to "Lined", "g" to "Grid", "d" to "Dots", "t" to "Table (rows × columns)")
        var tp by remember { mutableStateOf(tpNames[pg.optString("tp", "g")] ?: "Grid") }
        var sp by remember { mutableStateOf(when (pg.optInt("sp", 24)) { in 0..27 -> "Small"; in 28..38 -> "Medium"; else -> "Large" }) }
        var edges by remember { mutableStateOf(if (note.optInt("fl", 0) == 1) "Fill the screen" else "Show page edges") }
        var scroll by remember { mutableStateOf(when (note.optString("sc")) { "" -> "One page at a time"; "h" -> "Scroll sideways"; else -> "Scroll down" }) }
        val inf = pg.optDouble("w", 0.0) <= 0
        InkDialog({ pageSet = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 600.dp)) {
                Text("Page settings", style = sx(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) { Text("Size", style = sx(14.5f), modifier = Modifier.weight(1f)); Text(if (inf) "Infinite canvas" else (note.optString("size").ifEmpty { "${pg.optInt("w")} × ${pg.optInt("h")}" }), style = sx(13.5f, color = InkMuted)) }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Background", style = sx(14.5f), modifier = Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { NB_BG.forEach { c -> Box(Modifier.size(28.dp).background(cc(c), CircleShape).border(if (bg == c) 2.dp else 1.dp, if (bg == c) InkAccent else InkEdge, CircleShape).clickable { bg = c }) } }
                }
                SelRow("Template", tp, tpNames.values.toList()) { tp = it }
                if (tp != "Blank" && !tp.startsWith("Table")) SelRow("Spacing", sp, listOf("Small", "Medium", "Large")) { sp = it }
                if (!inf) { SelRow("Paper edges", edges, listOf("Fill the screen", "Show page edges")) { edges = it }; SelRow("Scrolling", scroll, listOf("One page at a time", "Scroll down", "Scroll sideways")) { scroll = it } }
                Spacer(Modifier.height(8.dp))
                Text("The page size, orientation and table size are locked after the page is made, so your writing always stays where you put it.", style = sx(12f, color = InkMuted))
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    InkBtn("Cancel", onClick = { pageSet = false })
                    InkBtn("Apply", true, {
                        pageSet = false
                        pg.put("bg", bg); pg.put("tp", tpNames.entries.firstOrNull { it.value == tp }?.key ?: "g"); pg.put("sp", when (sp) { "Medium" -> 32; "Large" -> 44; else -> 24 })
                        note.put("fl", if (edges == "Fill the screen") 1 else 0); note.put("sc", if (inf) "" else when (scroll) { "One page at a time" -> ""; "Scroll sideways" -> "h"; else -> "v" })
                        view?.redraw()
                        scope.launch { try { flushNow(); InkRepo.putPage(uid, pg); InkRepo.putNode(uid, note) } catch (e: Exception) { msg = "Could not save the page settings." } }
                    })
                }
            }
        }
    }
    if (findDlg) {
        var q by remember { mutableStateOf("") }
        val hits = remember(q, page) { if (q.isBlank()) emptyList() else (view?.list() ?: emptyList()).filter { (it.optString("t") == "tx" || it.optString("t") == "st") && it.optString("tx").contains(q, true) } }
        InkDialog({ findDlg = false }) {
            Text("Find in note", style = sx(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(10.dp))
            OutlinedTextField(q, { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            if (q.isNotBlank() && hits.isEmpty()) Text("No typed text matches on this page. Handwriting can’t be searched.", style = sx(13f, color = InkMuted))
            hits.take(8).forEach { h -> Text(h.optString("tx").replace("\n", " ").take(60), style = sx(14f), modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { findDlg = false; view?.setSelection(listOf(h)); view?.centerOn(InkDraw.boundsR(h)) }.padding(vertical = 10.dp, horizontal = 6.dp)) }
            Spacer(Modifier.height(10.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Close", true, { findDlg = false }) }
        }
    }
    if (colorDlg) InkDialog({ colorDlg = false }) {
        Text("Colour", style = sx(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(12.dp))
        for (row in ts.pal.chunked(8)) Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            row.forEach { c -> Box(Modifier.size(32.dp).background(cc(c), CircleShape).border(1.dp, Color(0x55FFFFFF), CircleShape).clickable { ts.pushRecent(c); ts.setColor(c); colorDlg = false }) }
        }
        Spacer(Modifier.height(8.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Close", true, { colorDlg = false }) }
    }
    if (pagesDlg) InkDialog({ pagesDlg = false }) {
        Text("All pages", style = sx(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(12.dp))
        LazyVerticalGrid(GridCells.Adaptive(76.dp), Modifier.heightIn(max = 360.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(ids) { i, _ ->
                Box(Modifier.aspectRatio(1.2f).background(if (i == pageIdx) Color(0x33B196FF) else InkFill, RoundedCornerShape(12.dp)).border(1.dp, if (i == pageIdx) InkAccent else InkEdge, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).clickable { pageIdx = i; pagesDlg = false }, contentAlignment = Alignment.Center) { Text("${i + 1}", style = sx(16f, FontWeight.SemiBold)) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            if (ids.size > 1) InkBtn("Delete this page", danger = true, onClick = {
                val pid = ids[pageIdx]; pagesDlg = false
                scope.launch { try { flushNow(); val arr = JSONArray(); ids.filter { it != pid }.forEach { arr.put(it) }; note.put("pg", arr); InkRepo.putNode(uid, note); InkRepo.deletePageDoc(uid, pid); ids = ids.filter { it != pid }; pageIdx = pageIdx.coerceAtMost(ids.size - 1) } catch (e: Exception) { msg = "Could not delete the page." } }
            })
            InkBtn("Close", true, { pagesDlg = false })
        }
    }
}

@Composable
private fun Chip2(text: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(if (on) Color(0x33B196FF) else InkFill).border(1.dp, if (on) InkAccent else InkEdge, RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(text, style = sx(13f, FontWeight.Medium, color = if (on) T.Ink else T.Ink2))
    }
}

@Composable
private fun ToolOptions(ts: ToolState, tool: String, modifier: Modifier, close: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val rev = ts.rev
    Column(modifier.widthIn(max = 340.dp).background(Color(0xF2101116), RoundedCornerShape(20.dp)).border(1.dp, InkEdge, RoundedCornerShape(20.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val title = mapOf("sel" to "Select", "pen" to "Pen", "hl" to "Highlighter", "er" to "Eraser", "lz" to "Laser", "sh" to "Shapes", "cn" to "Connector", "tx" to "Text", "st" to "Sticky note")[tool] ?: ""
        Row(verticalAlignment = Alignment.CenterVertically) { Text(title, style = sx(15f, FontWeight.Bold, Syne), modifier = Modifier.weight(1f)); Box(Modifier.size(30.dp).clip(CircleShape).clickable(onClick = close), contentAlignment = Alignment.Center) { InkIcon("x", 16.dp, T.Ink2) } }
        if (tool == "sel") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip2("Lasso", ts.sm != "r") { ts.sm = "l"; ts.change() }; Chip2("Box", ts.sm == "r") { ts.sm = "r"; ts.change() } }
        if (tool == "pen") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip2("Ink pen", ts.pt == "ink") { ts.pt = "ink"; ts.change() }; Chip2("Brush pen", ts.pt == "brush") { ts.pt = "brush"; ts.change() } }
        if (tool == "sh") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((k, l) in listOf("rect" to "Rectangle", "sq" to "Square", "ell" to "Oval", "circ" to "Circle", "line" to "Line")) Chip2(l, ts.shK == k) { ts.shK = k; ts.change() } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip2("No fill", ts.shFill.isEmpty()) { ts.shFill = ""; ts.change() }; Chip2("Filled", ts.shFill.isNotEmpty()) { ts.shFill = ts.sh.c; ts.change() }; if (ts.shK == "rect") Chip2("Rounded", ts.shRd > 0) { ts.shRd = if (ts.shRd > 0) 0 else 16; ts.change() } }
        }
        if (tool == "cn") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((k, l) in listOf("s" to "Straight", "e" to "Elbow", "c" to "Curve")) Chip2(l, ts.cnSt == k) { ts.cnSt = k; ts.change() }; Chip2("Arrow", ts.cnAr == 1) { ts.cnAr = if (ts.cnAr == 1) 0 else 1; ts.change() } }
        if (tool == "lz") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip2("Fades", ts.lzMode == "f") { ts.lzMode = "f"; ts.change() }; Chip2("Holds", ts.lzMode == "h") { ts.lzMode = "h"; ts.change() } }
        if (tool == "er") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip2("Scribble to erase", ts.scr) { ts.scr = !ts.scr; ts.change() } }
        if (tool == "pen") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip2("Hold to snap shapes", ts.hs) { ts.hs = !ts.hs; ts.change() } }
        val cfg = ts.cfg(tool)
        if (cfg != null && tool != "lz") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Size", style = sx(13f, color = InkMuted), modifier = Modifier.width(44.dp))
                androidx.compose.material3.Slider(ToolState.w2v(tool, cfg.w).toFloat(), { v -> val w = ToolState.v2w(tool, v); cfg.w = w; if (cfg.ps.size > cfg.wi) cfg.ps[cfg.wi] = w; ts.rev++ }, valueRange = 1f..100f, onValueChangeFinished = { ts.change() }, modifier = Modifier.weight(1f))
                Text(if (cfg.w < 10) "%.1f".format(cfg.w) else cfg.w.toInt().toString(), style = sx(12.5f, family = Plex), modifier = Modifier.padding(start = 8.dp))
            }
        }
        if (tool == "tx") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Size", style = sx(13f, color = InkMuted), modifier = Modifier.width(44.dp))
                androidx.compose.material3.Slider(ts.txS, { ts.txS = it; ts.rev++ }, valueRange = 10f..120f, onValueChangeFinished = { ts.change() }, modifier = Modifier.weight(1f))
                Text(ts.txS.toInt().toString(), style = sx(12.5f, family = Plex), modifier = Modifier.padding(start = 8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip2("Bold", ts.txB) { ts.txB = !ts.txB; ts.change() }; Chip2("Italic", ts.txI) { ts.txI = !ts.txI; ts.change() }; Chip2("Underline", ts.txU) { ts.txU = !ts.txU; ts.change() } }
        }
        if (tool == "st") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ToolState.STC.forEach { c -> Box(Modifier.size(30.dp).background(cc(c), CircleShape).border(if (ts.stF == c) 2.5.dp else 1.dp, if (ts.stF == c) Color.White else Color(0x44FFFFFF), CircleShape).clickable { ts.stF = c; ts.change() }) } }
        if (tool in listOf("pen", "hl", "sh", "cn", "lz", "tx")) {
            val cur = ts.color()
            for (row in ts.pal.chunked(8)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { c -> Box(Modifier.size(30.dp).background(cc(c), CircleShape).border(if (c.equals(cur, true)) 2.5.dp else 1.dp, if (c.equals(cur, true)) Color.White else Color(0x44FFFFFF), CircleShape).clickable { ts.pushRecent(c); ts.setColor(c) }) }
            }
        }
    }
}

@Composable
private fun SelectionBar(ts: ToolState, sel: List<JSONObject>, view: InkView?, modifier: Modifier, onEdit: (JSONObject) -> Unit, changed: () -> Unit) {
    Row(modifier.horizontalScroll(rememberScrollState()).background(Color(0xF2101116), RoundedCornerShape(50)).border(1.dp, InkEdge, RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val one = sel.singleOrNull()
        if (one != null && (one.optString("t") == "tx" || one.optString("t") == "st")) TB("edit") { onEdit(one) }
        for (c in ts.rec) Box(Modifier.padding(horizontal = 3.dp).size(24.dp).background(cc(c), CircleShape).border(1.dp, Color(0x55FFFFFF), CircleShape).clickable { view?.colorSelected(c, true); changed() })
        Sep()
        TB("copy") { view?.copySelected() }
        TB("dup") { view?.duplicateSelected(); changed() }
        TB("fr") { view?.order(true); changed() }
        TB("bk") { view?.order(false); changed() }
        TB("trash") { view?.deleteSelected(); changed() }
    }
}
