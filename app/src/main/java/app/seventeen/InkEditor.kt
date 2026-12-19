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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt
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
    var onFail: ((String) -> Unit)? = null
    /** `base` is the live page of the editor, so the whole page is written. What is not yet confirmed by the cloud stays remembered, so it survives other devices' updates. */
    suspend fun flush() {
        if (!dirty()) return
        val a = added.keys.toSet(); val r = removed.toSet(); val u = updated.keys.toSet()
        InkRepo.saveWhole(uid, base, {
            a.forEach { added.remove(it) }; removed.removeAll(r); u.forEach { updated.remove(it) }
        }, { onFail?.invoke(it) })
    }
}

private fun cc(s: String) = Color(InkDraw.col(s, android.graphics.Color.WHITE))

@Composable
private fun TB(icon: String, on: Boolean = false, dim: Boolean = false, label: String = icon, onClick: () -> Unit) {
    Box(Modifier.size(38.dp).semantics { contentDescription = label }.clip(RoundedCornerShape(12.dp)).background(if (on) IT.acSoft else Color.Transparent).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        InkIcon(icon, 21.dp, if (on) InkAccent else if (dim) IT.barInk.copy(alpha = .35f) else IT.barInk)
    }
}
// website: on phones (coarse pointer, <=900) the bar has no gaps and no dividers, so back, pages, add, select, pen, eraser, lock, undo and redo all fit at 360 wide
@Composable private fun Sep() { if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp > 420) Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(22.dp).background(IT.barInk.copy(alpha = .14f))) }

@Composable
fun NoteEditor(uid: String, note: JSONObject, onBack: () -> Unit, onOpenOther: (JSONObject) -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { SyncPlayer.stop() } }
    val ts = remember { ToolState(ctx) }
    @Suppress("UNUSED_VARIABLE") val rev = ts.rev
    var pageIdx by remember { mutableStateOf(run { val sp = ctx.getSharedPreferences("inkpg", 0); val k = note.optString("id"); val v = sp.getInt(k, -1); if (v >= 0) sp.edit().remove(k).apply(); v.coerceAtLeast(0) }) }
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
    var xlS by remember { mutableStateOf<XlState?>(null) }
    var wpOpen by remember { mutableStateOf(false) }
    var wpRev by remember { mutableStateOf(0) }
    var wpi by remember { mutableStateOf(-1) }
    var vqOpen by remember { mutableStateOf(false) }
    var lens by remember { mutableStateOf(false) }
    var curtain by remember { mutableStateOf(-1f) }
    var hidCols by remember { mutableStateOf(setOf<String>().let { _ -> (0 until (note.optJSONArray("hid")?.length() ?: 0)).map { note.optJSONArray("hid")!!.optString(it).lowercase() }.toSet() }) }
    var vlock by remember { mutableStateOf(false) }
    var fly by remember { mutableStateOf("") }
    var barBottom by remember { mutableStateOf(150f) }
    val pos = remember { HashMap<String, Float>() }
    var pagesDlg by remember { mutableStateOf(false) }
    var addDlg by remember { mutableStateOf(false) }
    var shareMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var colorDlg by remember { mutableStateOf(false) }
    var mmOpen by remember { mutableStateOf(false) }
    var helpDlg by remember { mutableStateOf(false) }
    var pageSet by remember { mutableStateOf(false) }
    var findDlg by remember { mutableStateOf(false) }
    var calc by ts::calcOpen
    var toast by remember { mutableStateOf("") }
    var liveDlg by remember { mutableStateOf("") }
    val liveS = InkLive.active(note.optString("id"))
    val roNow = note.optInt("ro") == 1 || liveS?.ro == true
    var shotCmd by remember { mutableStateOf("") }
    var voDlg by remember { mutableStateOf<JSONObject?>(null) }
    var voTargets by remember { mutableStateOf<List<JSONObject>?>(null) }
    var selColour by remember { mutableStateOf(false) }
    var linkDlg by remember { mutableStateOf(false) }
    var openUrl by remember { mutableStateOf<String?>(null) }
    var allVoices by remember { mutableStateOf(false) }
    var voMenu by remember { mutableStateOf(false) }
    var micTarget by remember { mutableStateOf<RecTarget?>(null) }
    val pidNow by rememberUpdatedState(ids.getOrNull(pageIdx))
    var undoable by remember { mutableStateOf(false) }
    val sent = remember { HashMap<String, Int>() }
    val liveSent = remember { HashMap<String, Int>() }
    val nid = note.optString("id")

    // test hook for the automatic screenshot runs: only exists in debuggable builds
    DisposableEffect(Unit) {
        val dbg = (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val rc = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context?, i: android.content.Intent?) {
                val t = i?.getStringExtra("tool"); if (t != null) { ts.tool = t; fly = ""; ts.change() }
                i?.getStringExtra("pt")?.let { k -> ts.pt = k; if (k == "pl" && !ts.plw) { ts.plw = true; val w0 = ToolState.v2w("pen", 20f); ts.pen.w = w0; ts.pen.ps[ts.pen.wi.coerceIn(0, ts.pen.ps.size - 1)] = w0 }; ts.change() }
                liveDlg = ""; lens = false; wpOpen = false; colorDlg = false; pagesDlg = false; pageSet = false; findDlg = false; calc = false; curtain = -1f; moreMenu = false
                when (i?.getStringExtra("panel")) {
                    "lens" -> lens = true
                    "curtain" -> curtain = (view?.height ?: 900) * 0.45f
                    "views" -> wpOpen = true
                    "colours" -> colorDlg = true
                    "sharemenu" -> shareMenu = true
                    "pages" -> pagesDlg = true
                    "pageset" -> pageSet = true
                    "find" -> findDlg = true
                    "calc" -> calc = true
                    "more" -> moreMenu = true
                    "livestart" -> liveDlg = "start"
                    "zoom" -> { view?.testMode = 0; view?.testPinch() }
                    "zoomold" -> { view?.testMode = 1; view?.testPinch() }
                    "zoomfb" -> { view?.testMode = 2; view?.testPinch() }
                    "liveinfo" -> liveDlg = "info"
                    "livesettings" -> liveDlg = "settings"
                    "type" -> fly = "type"
                    "size" -> fly = "size"
                    "scp" -> fly = "scp"
                    "voice", "allvoices", "replaydlg", "rpplay", "voplay", "voopen", "xl", "xldemo", "xlfill", "xlwheel", "xlnf", "xlfn", "xlctx", "xledit", "xlsize", "xlsel" -> shotCmd = i.getStringExtra("panel") ?: ""
                }
            }
        }
        if (dbg) androidx.core.content.ContextCompat.registerReceiver(ctx, rc, android.content.IntentFilter("app.seventeen.SHOT"), androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        onDispose { if (dbg) try { ctx.unregisterReceiver(rc) } catch (e: Exception) { } }
    }
    fun wpArr(): JSONArray = note.optJSONArray("wp") ?: JSONArray().also { note.put("wp", it) }
    LaunchedEffect(wpRev) { if (wpRev > 0) { delay(600); try { InkRepo.putNode(uid, note) } catch (e: Exception) { } } }
    LaunchedEffect(wpOpen, wpRev, pageIdx, page, view) {
        val pid = ids.getOrNull(pageIdx)
        view?.wpRects = if (!wpOpen || pid == null) emptyList() else (0 until wpArr().length()).mapNotNull { wpArr().optJSONObject(it) }.filter { it.optString("pg") == pid }.map { android.graphics.RectF(it.optDouble("x").toFloat(), it.optDouble("y").toFloat(), (it.optDouble("x") + it.optDouble("w")).toFloat(), (it.optDouble("y") + it.optDouble("h")).toFloat()) }
    }
    suspend fun flushNow() { try { if (!InkSet.pause(ctx)) saver?.flush(); saved = true; msg = "" } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { msg = "Could not save: " + (e.message ?: "").take(140) } }
    fun queue() { saved = false; undoable = view?.canUndo() == true; job?.cancel(); job = scope.launch { delay(500); flushNow() } }
    fun leave(next: JSONObject? = null) { scope.launch {
        flushNow()
        try { val p0 = if (pageIdx == 0) page else null; if (p0 != null) { note.put("th", InkRepo.thumbnail(p0)); InkRepo.putNode(uid, note) } } catch (e: Exception) { }
        if (next != null) onOpenOther(next) else onBack() } }
    BackHandler { if (fly.isNotEmpty()) fly = "" else if (sel.isNotEmpty()) view?.clearSelection() else leave() }
    LaunchedEffect(toast) { if (toast.isNotEmpty()) { delay(2200); toast = "" } }

    val stackMode = if (note.optBoolean("inf") || note.optInt("cv") == 1) "" else note.optString("sc").let { if (it == "v" || it == "h") it else "" }
    val pgCache = remember(nid) { HashMap<String, JSONObject>() }
    val loadedId = remember(nid) { arrayOf("") }
    var pgRev by remember(nid) { mutableIntStateOf(0) }
    /** the page the pen landed on (or that came to the middle of the screen) takes over editing, without the picture jumping */
    fun switchPage(j: Int) {
        val id = ids.getOrNull(j) ?: return; val p = pgCache[id] ?: return
        val old = saver; job?.cancel()
        scope.launch { try { if (!InkSet.pause(ctx)) old?.flush() } catch (e: Exception) { } }
        saver = PageSaver(uid, id, p).also { it.onFail = { m -> msg = "Could not save: " + m.take(140) } }; loadedId[0] = id; page = p; pageIdx = j; undoable = false
        view?.switchTo(j, p)
    }
    LaunchedEffect(pageIdx, ids, stackMode) {
        if (stackMode.isNotEmpty() && page != null && loadedId[0] == ids.getOrNull(pageIdx)) return@LaunchedEffect
        flushNow(); page = null
        val id = ids.getOrNull(pageIdx) ?: return@LaunchedEffect
        try {
            val p = pgCache[id] ?: InkRepo.loadPage(uid, id, fast = true) ?: InkRepo.newPage(nid).also { it.put("id", id) }
            pgCache[id] = p; loadedId[0] = id
            page = p; saver = PageSaver(uid, id, p).also { it.onFail = { m -> msg = "Could not save: " + m.take(140) } }
        } catch (e: Exception) { msg = "Could not open the page: " + (e.message ?: "").take(140) }
    }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }
    LaunchedEffect(pageIdx, ids, stackMode, page) {
        if (stackMode.isEmpty() || page == null) return@LaunchedEffect
        val order = (1..3).flatMap { listOf(pageIdx + it, pageIdx - it) }
        var any = false
        for (k in order) { val id = ids.getOrNull(k) ?: continue; if (pgCache.containsKey(id)) continue
            try { val q = InkRepo.loadPage(uid, id, fast = true) ?: InkRepo.newPage(nid).also { it.put("id", id) }; pgCache[id] = q; any = true; pgRev++ } catch (e: Exception) { } }
    }
    LaunchedEffect(nid) { InkLive.openNote(uid, note) }
    // presence: tell your other devices this note is open here (and listen for theirs) so strokes are streamed only when someone can see them
    DisposableEffect(uid) { val reg = InkRepo.Pres.listen(uid); onDispose { reg.remove(); InkRepo.Pres.clear() } }
    run {
        val lcp = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
        DisposableEffect(uid, nid) {
            val ob = androidx.lifecycle.LifecycleEventObserver { _, e ->
                if (e == androidx.lifecycle.Lifecycle.Event.ON_START) InkRepo.Pres.set(uid, nid)
                else if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) InkRepo.Pres.set(uid, null)
            }
            lcp.addObserver(ob)
            if (lcp.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) InkRepo.Pres.set(uid, nid)
            onDispose { lcp.removeObserver(ob); InkRepo.Pres.set(uid, null) }
        }
        LaunchedEffect(uid, nid) { while (true) { delay(240000); if (lcp.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) InkRepo.Pres.set(uid, nid) } }
    }
    // website cols.z: lasers from your other devices on this same note (newer than 6 s, never your own, each slot only moves forward)
    DisposableEffect(nid) {
        val lastQ = HashMap<String, Long>()
        val reg = InkRepo.laserCol(uid).addSnapshotListener { sn, _ ->
            sn?.documentChanges?.forEach { c ->
                if (c.type == com.google.firebase.firestore.DocumentChange.Type.REMOVED) return@forEach
                val d = c.document
                if (d.getString("by") == InkRepo.BY || d.getString("n") != nid) return@forEach
                if (System.currentTimeMillis() - (d.getLong("ts") ?: 0L) > 6000) return@forEach
                val q = d.getLong("q") ?: 0L; if ((lastQ[d.id] ?: 0L) >= q) return@forEach; lastQ[d.id] = q
                try { view?.remoteLaser(JSONObject(d.getString("j") ?: return@forEach)) } catch (e: Exception) { }
            }
        }
        onDispose { reg.remove() }
    }
    LaunchedEffect(roNow) { if (roNow) { ts.tool = "none"; fly = ""; ts.change() } }
    DisposableEffect(nid) {
        val h = LiveHook({ ids.getOrNull(pageIdx) }, { sid, j -> view?.remoteOp(sid, j) }, { id -> view?.remoteDelete(id) }, { op -> view?.remoteLaser(op) })
        InkLive.hook = h
        onDispose { if (InkLive.hook === h) InkLive.hook = null }
    }
    DisposableEffect(uid, nid, pageIdx) {
        var first = true
        val reg = InkRepo.opsCol(uid).addSnapshotListener { snap, _ ->
            if (snap == null) return@addSnapshotListener
            if (InkOff.isOff(nid)) return@addSnapshotListener
            val f = first; first = false
            if (f) { for (c in snap.documentChanges) if (c.type == DocumentChange.Type.ADDED && System.currentTimeMillis() - (c.document.getLong("ts") ?: 0L) > 300000) c.document.reference.delete(); return@addSnapshotListener }
            if (InkSet.pause(ctx)) return@addSnapshotListener
            for (c in snap.documentChanges.filter { it.type == DocumentChange.Type.ADDED }.sortedBy { it.document.getLong("ts") ?: 0L }) {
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
            if (s == null || !s.exists() || InkSet.pause(ctx) || InkOff.isOff(nid)) return@addSnapshotListener
            val t = s.getLong("ts") ?: 0L
            if (s.getString("by") == InkRepo.BY || t <= seen) { seen = maxOf(seen, t); return@addSnapshotListener }
            seen = t
            val raw = s.getString("j") ?: return@addSnapshotListener
            try {
                val remote = JSONObject(raw).optJSONArray("o") ?: return@addSnapshotListener
                view?.replaceObjects {
                    val sv = saver; val out = JSONArray(); val have = HashSet<String>()
                    for (i in 0 until remote.length()) { val o = remote.optJSONObject(i) ?: continue; val id = o.optString("id"); if (sv != null && sv.removed.contains(id)) continue; have.add(id); out.put(sv?.updated?.get(id) ?: o) }
                    sv?.added?.values?.forEach { if (!have.contains(it.optString("id"))) out.put(it) }
                    out
                }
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

    suspend fun exportPages(list: List<String>, pdf: Boolean, get: suspend (String) -> JSONObject?) {
        toast = if (pdf) "Making the PDF…" else "Making the pictures…"
        if (!exportPagesTo(ctx, note.optString("name", "note"), ids, list, pdf, get)) toast = "Nothing to export yet."
    }
    // ---- voice recorder
    fun startRec(t: RecTarget) { if (Rec.start(ctx, t)) toast = if (t.rp) "Recording your voice and movements. Stop it from the bar." else "Recording. You can pause or stop it from the bar." else toast = "Could not start the microphone." }
    val micPerm = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> val t = micTarget; micTarget = null; if (ok && t != null) startRec(t) else if (!ok) toast = "Allow the microphone to record." }
    val notifPerm = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { _ -> micPerm.launch(android.Manifest.permission.RECORD_AUDIO) }
    fun askMic(t: RecTarget) {
        if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) { startRec(t); return }
        micTarget = t
        val sp = ctx.getSharedPreferences("inkset", 0)
        if (android.os.Build.VERSION.SDK_INT >= 33 && !sp.getBoolean("notifAsked", false) && androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) { sp.edit().putBoolean("notifAsked", true).apply(); notifPerm.launch(android.Manifest.permission.POST_NOTIFICATIONS) } else micPerm.launch(android.Manifest.permission.RECORD_AUDIO)
    }
    /** One tap on a voice marker: start recording at once. Only the small bar shows; the Studio is one tap away on it. */
    fun quickRec(o: JSONObject) {
        if (Rec.st != "idle") { val t = Rec.target; if (t != null && t.ids.contains(o.optString("id"))) voDlg = o else toast = "Another recording is running. Stop it first."; return }
        askMic(RecTarget(uid, ids.getOrNull(pageIdx) ?: "", nid, false, "Voice " + (InkRepo.auList(o).size + 1), listOf(o.optString("id"))))
    }
    fun addMarker(studio: Boolean = false) {
        val v = view ?: return; val sp = v.newMarkerSpot()
        val o = JSONObject().put("t", "vo").put("id", InkRepo.newId()).put("q", System.currentTimeMillis()).put("x", sp[0].d()).put("y", sp[1].d()).put("w", sp[2].d()).put("h", sp[2].d()).put("name", "").put("cl", JSONArray())
        v.addObject(o); if (studio) voDlg = o else quickRec(o)
    }
    fun playMarker(o: JSONObject) {
        val ids2 = InkRepo.auList(o)
        if (ClipPlayer.owner == o.optString("id")) { ClipPlayer.toggle(); return }
        scope.launch {
            val ok = withContext(kotlinx.coroutines.Dispatchers.IO) { ids2.map { AudioCloud.ensure(ctx, uid, it) } }
            if (ok.none { it }) toast = "That recording is not on this phone yet." else ClipPlayer.start(ctx, o.optString("id"), ids2) { }
        }
    }
    var rpDlg by remember { mutableStateOf(false) }
    var rpPlay by remember { mutableStateOf<String?>(null) }
    fun playReplay(id: String) { if (Rec.st != "idle") { toast = "Stop recording first."; return }; ClipPlayer.stop(); rpPlay = id }
    fun startReplay() {
        if (Rec.st != "idle") { toast = "A recording is already running. Stop it from the bar."; return }
        val pid = ids.getOrNull(pageIdx) ?: return
        val d = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        askMic(RecTarget(uid, pid, nid, true, "Replay · $d"))
    }
    val dens = androidx.compose.ui.platform.LocalDensity.current.density
    LaunchedEffect(Unit) {
        val sp = ctx.getSharedPreferences("inkrp", 0); val pend = sp.getString("pending", null)
        if (pend != null) { sp.edit().remove("pending").apply(); delay(900); playReplay(pend) }
    }
    LaunchedEffect(Rec.st, view, page) {
        while (Rec.st == "rec" && ReplayRec.on) { val v = view; val p = page; if (v != null && p != null) ReplayRec.tick(Rec.elapsed(), v, p, dens); delay(50) }
    }
    DisposableEffect(Unit) {
        Rec.onStarted = { t -> val v = view; val p = page; if (t.rp && v != null && p != null) ReplayRec.begin(v, p, note, v.width / dens, v.height / dens) }
        onDispose { Rec.onStarted = null }
    }
    DisposableEffect(Unit) {
        Rec.listener = { r ->
            if (r.target.rp) {
                val v = view; val data = ReplayRec.end()
                if (data == null) { AudioSync.kill(ctx, uid, r.id); true } else {
                    try { AudioStore.rpFile(ctx, r.id).writeText(data.toString()) } catch (e: Exception) { }
                    AudioSync.upload(ctx, uid, r.id + ".rp")
                    val sp = v?.newMarkerSpot()
                    if (v != null && sp != null && r.target.pid == pidNow) {
                        val mk = JSONObject().put("t", "vo").put("id", InkRepo.newId()).put("q", System.currentTimeMillis()).put("x", sp[0].d()).put("y", sp[1].d()).put("w", sp[2].d()).put("h", sp[2].d()).put("name", r.meta.optString("name")).put("cl", JSONArray().put(r.id)).put("rpl", r.id)
                        v.addObject(mk)
                    } else AudioSync.addMarkerDirect(uid, r.target.pid, r.id, r.meta.optString("name"))
                    toast = "Replay saved · " + AudioStore.fmt(r.meta.optInt("dur")) + ". Tap its play button on the page to watch it."; true
                }
            }
            else if (r.target.pid == pidNow) {
                val v = view; val mk = v?.list()?.firstOrNull { r.target.ids.contains(it.optString("id")) }
                if (mk != null) { InkRepo.setAu(mk, InkRepo.auList(mk) + r.id); v.changed(mk); toast = "Saved · " + AudioStore.fmt(r.meta.optInt("dur")) + " · " + InkRepo.bytes(r.meta.optLong("size")); true } else false
            } else false
        }
        onDispose { if (Rec.st != "idle" && Rec.target?.rp == true) Rec.stop(ctx); Rec.listener = null }
    }
    LaunchedEffect(Unit) { AudioSync.flush(ctx, uid) }
    LaunchedEffect(shotCmd) {
        when (shotCmd) { "voice" -> addMarker(); "allvoices" -> allVoices = true; "replaydlg" -> rpDlg = true; "voplay" -> { val o = view?.list()?.firstOrNull { it.optJSONArray("cl")?.length() ?: 0 > 0 && !it.has("rpl") }; if (o != null) playMarker(o) }
            "voopen" -> { val o = view?.list()?.firstOrNull { it.optString("t") == "vo" && !it.has("rpl") }; if (o != null) voDlg = o }
            "rpplay" -> { val v = view; if (v != null) { val o = v.list().firstOrNull { it.has("rpl") }; if (o != null) playReplay(o.optString("rpl")) } } }
        run {
            val v = view
            if (v != null && shotCmd.startsWith("xl")) {
                if (v.xl == null) v.toggleSheet()
                val st = v.xl
                if (st != null) when (shotCmd) {
                    "xldemo" -> {
                        st.change { o ->
                            val d = listOf("A1" to "Item", "B1" to "Qty", "C1" to "Price", "D1" to "Total", "A2" to "Pens", "B2" to "12", "C2" to "1.5", "D2" to "=B2*C2", "A3" to "Books", "B3" to "3", "C3" to "12.99", "D3" to "=B3*C3", "A4" to "Ink", "B4" to "5", "C4" to "4.25", "D4" to "=B4*C4", "A6" to "Total", "D6" to "=SUM(D2:D3)", "A7" to "NPV", "D7" to "=NPV(10%,100,200,300)", "A8" to "A long text that runs over the empty cells", "A9" to "Merged title")
                            for ((k, vv) in d) { val m = Regex("^([A-Z]+)(\\d+)$").find(k)!!; XlO.setV(o, m.groupValues[2].toInt() - 1, XlEngine.colN(m.groupValues[1]), vv) }
                            XlO.setF(o, XSel(0, 0, 0, 3), "b", 1); XlO.setF(o, XSel(0, 0, 0, 3), "fc", "#bfdbfe"); XlO.setF(o, XSel(1, 2, 3, 2), "nf", "n"); XlO.setF(o, XSel(1, 3, 6, 3), "nf", "c"); XlO.setF(o, XSel(8, 0, 8, 3), "al", "c"); XlO.setF(o, XSel(8, 0, 8, 3), "fc", "#fde68a")
                            o.put("mg", org.json.JSONArray().put(org.json.JSONArray().put(8).put(0).put(8).put(3)))
                        }
                        st.a = XPos(1, 1); st.f = XPos(2, 2); st.bump()
                    }
                    "xlfill" -> st.btn("fill"); "xlnf" -> st.btn("nf"); "xlfn" -> st.btn("fn"); "xlsize" -> st.btn("sz")
                    "xlctx" -> { st.pop = "ctx"; st.bump() }
                    "xledit" -> { st.a = XPos(1, 3); st.f = st.a; st.edit("=SUM(B2:", false) }
                    "xlwheel" -> { val s0 = st.sc().copyOf(); val vis = XlWs.on; val r = st.wheel(60f, 60f, 0f, 100f, false); android.util.Log.i("XLWHEEL", "on=$vis handled=$r before=${s0.toList()} after=${st.sc().toList()}") ; v.invalidate() }
                    "xlsel" -> { st.a = XPos(1, 0); st.f = XPos(3, 3); st.bump(); v.invalidate() }
                }
            }
        }
        shotCmd = ""
    }

    fun wpSave() { wpRev++ }
    fun goWP(i: Int) {
        val w = wpArr().optJSONObject(i) ?: return
        wpi = i; vqOpen = false
        val k = ids.indexOf(w.optString("pg")); if (k >= 0 && k != pageIdx) pageIdx = k
        scope.launch { delay(if (k >= 0 && k != pageIdx) 350 else 0); view?.fitRect(w.optDouble("x").toFloat(), w.optDouble("y").toFloat(), w.optDouble("w").toFloat(), w.optDouble("h").toFloat()); toast = "View ${i + 1}" + (w.optString("name").let { if (it.isEmpty()) "" else " · $it" }) }
    }
    fun pick(t: String) { if (roNow) return; fly = ""; if (ts.tool == t) { ts.tool = "none" } else { ts.tool = t }; ts.change(); view?.clearSelection() }
    fun toolTap(k: String) { when (k) { "im" -> photoPick.launch("image/*"); "vo" -> voMenu = true; "tb" -> { moreMenu = false; ts.tbAsk = true }; "h1", "h2", "h3" -> { moreMenu = false; if (ts.heading(k[1] - '0')) view?.clearSelection() }; else -> pick(k) } }

    Column(Modifier.fillMaxSize().background(IT.stage)) {
        // ---- the single top toolbar, exactly like the site: fixed back, a sideways-scrolling middle with the tools and the strip of the active tool, fixed undo/redo
        val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600
        val hasStrip = ts.tool in listOf("pen", "hl", "er", "lz", "cn", "sh", "tx", "st", "sel")
        Column(Modifier.fillMaxWidth().onGloballyPositioned { barBottom = it.boundsInWindow().bottom }.background(IT.bar)) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.padding(start = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp > 420) 6.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) { TB("back", label = "Back to library") { leave() }; Sep() }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                TB("grid", label = "All pages") { pagesDlg = true }
                if (!roNow) {
                if (!note.optBoolean("inf")) TB("plus", label = "Add pages") { addDlg = true }
                Sep()
                TB("sel", ts.tool == "sel", label = "Select") { pick("sel") }
                // website bar(): the starred tools in the user's order, then More tools (+), then the voice recorder if starred
                @Suppress("UNUSED_VARIABLE") val dkRev = ts.rev
                for (k in ts.dk.filter { it != "vo" }) ToolBtn(k, ts.tool) { toolTap(k) }
                Box { TB("plus", moreMenu, label = "More tools") { moreMenu = !moreMenu; fly = "" }
                    if (moreMenu) ToolMenu(ts, { moreMenu = false }) { k -> moreMenu = false; toolTap(k) }
                }
                if (ts.dk.contains("vo")) TB("vo", Rec.st != "idle" || ClipPlayer.owner.isNotEmpty(), label = "Voice recorder") { voMenu = true }
                TB("rpl", Rec.st != "idle" && Rec.target?.rp == true, label = "Replay") { rpDlg = true }
                }
                Sep()
                TB("calc", calc, label = "Calculator") { calc = !calc }
                if (!roNow) TB("xl", xlS != null, label = "Spreadsheet") { view?.toggleSheet() }
                TB("search", label = "Find in note") { findDlg = true }
                TB("mm", label = "Mind map") { mmOpen = true }
                TB("pin", wpOpen, label = "Numbered views") { wpOpen = !wpOpen; lens = false }
                Sep()
                // website .bs: the active tool's strip sits in the same sideways row, after the tools, then a divider
                if (!roNow && hasStrip) { ToolStrip(ts, view, fly, { fly = it }, pos, { colorDlg = true }) { toast = it }; Sep() }
                if (liveS != null) LivePill { liveDlg = "info" } else if (!roNow) TB("users", label = "Share live") { liveDlg = "start" }
                TB("share", label = "Share or export") { shareMenu = true }
                TB("eye", lens, label = "Study tools") { lens = !lens; wpOpen = false }
                if (!roNow) TB(if (ts.fg) "hand" else "handoff", ts.fg, label = "Finger drawing " + (if (ts.fg) "on" else "off")) { ts.fg = !ts.fg; ts.fo = ts.fg; ts.change(); toast = if (!ts.fg) "Finger drawing is off. Only your stylus draws. Fingers move and zoom the page." else "Finger drawing is on." }
                if (ids.size > 0) {
                    Sep()
                    Box(Modifier.size(38.dp).clip(CircleShape).semantics { contentDescription = "Previous page" }.clickable(enabled = pageIdx > 0) { pageIdx-- }, contentAlignment = Alignment.Center) { InkIcon("chl", 20.dp, if (pageIdx > 0) IT.ink else Color(0x44FFFFFF)) }
                    Text("${pageIdx + 1} / ${ids.size}", style = ix(13f, FontWeight.SemiBold, Plex), modifier = Modifier.padding(horizontal = 4.dp))
                    Box(Modifier.size(38.dp).clip(CircleShape).semantics { contentDescription = "Next page" }.clickable(enabled = pageIdx < ids.size - 1) { pageIdx++ }, contentAlignment = Alignment.Center) { InkIcon("chr", 20.dp, if (pageIdx < ids.size - 1) IT.ink else Color(0x44FFFFFF)) }
                }
                if (!roNow && InkOff.ON) SyncChip(uid, note, nid, view, saved, pageIdx, { flushNow() }, { l -> ids = l; pgCache.clear() }, { toast = it }, { ids.getOrNull(pageIdx) }, ids)
                if (ts.docIs(note)) TB("hds", ts.hdOpen, label = "Headings") { ts.hdOpen = !ts.hdOpen }
                TB("cfg", label = "Page settings") { pageSet = true }
                TB(if (vlock) "lock" else "unlock", vlock, label = if (vlock) "Unlock page position" else "Lock page position") { vlock = !vlock; view?.viewLocked = vlock; toast = if (vlock) "Page locked. It will not move or zoom until you unlock it." else "Page unlocked." }
                Spacer(Modifier.width(6.dp))
            }
            Row(Modifier.padding(end = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp > 420) 6.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!roNow) Sep()
                if (!roNow) TB("undo", dim = !undoable, label = "Undo") { if (view?.undo() == true) queue() }
                if (!roNow) TB("redo", label = "Redo") { if (view?.redoLast() == true) queue() }
            }
        }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                InkView(c).also { v ->
                    v.ts = ts
                    v.onSwitch = { j -> switchPage(j) }
                    v.onAdded = { o -> if (!InkSet.pause(ctx) && !InkOff.isOff(nid)) InkRepo.sendOp(uid, nid, ids.getOrNull(pageIdx) ?: "", null, o.toString()); InkLive.upsert(nid, ids.getOrNull(pageIdx) ?: "", o); saver?.add(o); queue() }
                    v.onRemoved = { l -> InkLive.delete(nid, ids.getOrNull(pageIdx) ?: "", l.map { it.optString("id") }); saver?.remove(l); queue() }
                    v.onUpdated = { o -> InkLive.upsert(nid, ids.getOrNull(pageIdx) ?: "", o); saver?.update(o); queue() }
                    v.onCarryText = { car -> val at = pageIdx; val cur0 = page; scope.launch { try { carryOn(uid, note, cur0, at, ids, car, { ids = it }, { q -> pgCache[q.optString("id")] = q; pgRev++ }) } catch (e: Exception) { } } }
                    v.onFlowText = { oo, carry -> scope.launch { try { val o2 = flowToNextPage(uid, note, oo, carry, page, pageIdx, ids, { flushNow() }, { l, i -> ids = l; pageIdx = i }, { view }); if (o2 != null) textEdit = o2 to true } catch (e: Exception) { msg = "Could not continue on the next page." } } }
                    v.onEditText = { o, isNew -> if (o.optString("t") == "xl") v.openSheet(o) else if (o.optString("t") == "tb") ts.tbEdit = o else textEdit = o to isNew }
                    v.onXl = { xlS = it }
                    v.onXlTick = { xlS?.bump() }
                    v.clipGet = { try { (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() } catch (e: Exception) { null } }
                    v.clipSet = { t -> try { (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("cells", t)) } catch (e: Exception) {} }
                    v.onSelection = { l, r -> sel = l; selRect = r }
                    v.onZoom = { zoom = it }
                    v.onToast = { toast = it }
                    v.onToolSwitch = { fly = "" }
                    v.lzRoute = { if (InkLive.canSendLaser(nid)) 1 else if (!InkSet.pause(ctx)) 2 else 0 }
                    v.onLzSend = { op, cloud -> if (cloud) InkRepo.sendLaser(uid, nid, op) else InkLive.sendLaserOp(nid, ids.getOrNull(pageIdx) ?: "", op) }
                    v.onLaser = { ph, x, y -> if (ReplayRec.on && Rec.st == "rec") ReplayRec.laser(Rec.elapsed(), ph, x, y, ts.lz.c, ts.lz.w, ts.lzMode, ids.getOrNull(pageIdx) ?: "") }
                    v.onBadgeTap = { o -> if (ClipPlayer.owner == o.optString("id") && voDlg == null) { voTargets = listOf(o); voDlg = o } else playMarker(o) }
                    v.onFollowLink = { l -> if (l.optString("t") == "p") { val n = l.optInt("n", 0); if (n in 1..ids.size) switchPage(n - 1) else toast = "That page does not exist any more." } else { val u = l.optString("u"); if (note.opt("live") != null && !note.optBoolean("lh")) openUrl = u else try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u))) } catch (e: Exception) { toast = "Could not open that link." } } }
                    v.onVoTap = { o -> if (o.has("rpl")) playReplay(o.optString("rpl")) else if ((o.optJSONArray("cl")?.length() ?: 0) > 0) playMarker(o) else quickRec(o) }
                    v.onLive = { sid, xs, prs, first, spec ->
                        run { val lo = JSONObject(); val lf = if (first) 0 else (liveSent[sid] ?: 0); lo.put("f", lf); lo.put("p", JSONArray(xs.map { it.d() })); if (prs.isNotEmpty()) lo.put("r", JSONArray(prs.map { it.d() })); if (spec != null) lo.put("s", spec); liveSent[sid] = lf + xs.size; InkLive.partial(nid, ids.getOrNull(pageIdx) ?: "", sid, lo) }
                        if (!InkSet.pause(ctx) && !InkOff.isOff(nid)) {
                            val op = JSONObject(); val from = if (first) 0 else (sent[sid] ?: 0)
                            op.put("f", from); op.put("p", JSONArray(xs.map { it.d() })); if (prs.isNotEmpty()) op.put("r", JSONArray(prs.map { it.d() })); if (spec != null) op.put("s", spec)
                            sent[sid] = from + xs.size
                            InkRepo.sendOp(uid, nid, ids.getOrNull(pageIdx) ?: "", sid, op.toString())
                        }
                    }
                    v.setHidden(hidCols)
                    view = v
                }
            }, update = { v -> pgRev; v.setStack(stackMode, note.optInt("fl") == 1, pageIdx, if (stackMode.isEmpty()) emptyList() else ids.indices.map { i -> if (page != null && loadedId[0] == ids[i]) page else pgCache[ids[i]] }); if (v.page !== page) v.page = page; v.readOnly = roNow; v.extraZoom = ts.xz; v.darkNote = note.optInt("dk") == 1; v.applyZoomCap() })
            // zoom pill
            Row(Modifier.align(if (xlS != null) Alignment.BottomEnd else Alignment.TopEnd).padding(12.dp).background(IT.dock, RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TB("minus") { view?.zoomStep(1f / 1.25f) }
                Text("$zoom%", style = ix(13f, FontWeight.SemiBold, Plex), modifier = Modifier.widthIn(min = 46.dp).clickable { view?.refit() }, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                TB("plus") { view?.zoomStep(1.25f) }
            }
            xlS?.let { XlBar(it, Modifier.align(Alignment.TopCenter)); XlCellEditor(it, view) }
            if (calc) InkCalculator(Modifier.align(Alignment.TopEnd).padding(top = 64.dp, end = 12.dp)) { calc = false }
            // tool options
            if (wpOpen) Column(Modifier.align(Alignment.TopStart).padding(10.dp).widthIn(max = 340.dp).background(IT.dock, RoundedCornerShape(20.dp)).border(1.dp, InkEdge, RoundedCornerShape(20.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Numbered views", style = ix(14f, FontWeight.Bold, Syne))
                val wl = remember(wpRev) { (0 until wpArr().length()).mapNotNull { wpArr().optJSONObject(it) } }
                if (wl.isEmpty()) Text("No views yet.", style = ix(12f, color = InkMuted))
                wl.forEachIndexed { i, w ->
                    var nm by remember(w.optString("id")) { mutableStateOf(w.optString("name")) }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${i + 1}", style = ix(13f, FontWeight.Bold, Plex), modifier = Modifier.width(20.dp))
                        androidx.compose.foundation.text.BasicTextField(nm, { nm = it.take(40); w.put("name", nm); wpSave() }, textStyle = ix(13f), singleLine = true, cursorBrush = androidx.compose.ui.graphics.SolidColor(IT.ink), modifier = Modifier.weight(1f).background(IT.line, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 8.dp), decorationBox = { f -> if (nm.isEmpty()) Text("Name (optional)", style = ix(13f, color = InkMuted)); f() })
                        Box(Modifier.size(34.dp).clip(CircleShape).semantics { contentDescription = "Go to view ${i + 1}" }.clickable { goWP(i) }, contentAlignment = Alignment.Center) { InkIcon("next", 16.dp, IT.ink) }
                        Box(Modifier.size(34.dp).clip(CircleShape).semantics { contentDescription = "Delete view ${i + 1}" }.clickable { val a = JSONArray(); for (j in 0 until wpArr().length()) if (j != i) a.put(wpArr().get(j)); note.put("wp", a); if (wpi >= a.length()) wpi = -1; wpSave() }, contentAlignment = Alignment.Center) { InkIcon("x", 14.dp, IT.ink2) }
                    }
                }
                Text(if (sel.isNotEmpty()) "The round button saves the area you circled." else "The round button saves what you can see now. To save only part of the page, circle it with the lasso first.", style = ix(11.5f, color = InkMuted))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(IT.acSoft).border(1.dp, InkAccent, CircleShape).semantics { contentDescription = "Add view" }.clickable {
                        val pid = ids.getOrNull(pageIdx) ?: return@clickable
                        if (wpArr().length() >= 20) { toast = "You can save up to 20 views."; return@clickable }
                        var r: android.graphics.RectF? = null
                        if (sel.isNotEmpty()) { sel.forEach { val b = android.graphics.RectF(InkDraw.bounds(it)); if (r == null) r = b else r!!.union(b) }; r!!.inset(-20f, -20f) } else r = view?.visibleRect()
                        val rr = r ?: return@clickable
                        val o = JSONObject().put("id", InkRepo.newId()).put("pg", pid).put("x", rr.left.d()).put("y", rr.top.d()).put("w", maxOf(20f, rr.width()).d()).put("h", maxOf(20f, rr.height()).d()).put("name", "")
                        wpArr().put(o); wpSave() }, contentAlignment = Alignment.Center) { InkIcon("plus", 18.dp, IT.ink) }
                    Text("Add view", style = ix(13f), modifier = Modifier.weight(1f))
                    Box(Modifier.size(36.dp).clip(CircleShape).background(IT.line).clickable { val n = wpArr().length(); if (n > 0) goWP((wpi - 1 + n) % n) }, contentAlignment = Alignment.Center) { InkIcon("back", 16.dp, IT.ink) }
                    Box(Modifier.size(36.dp).clip(CircleShape).background(IT.line).clickable { val n = wpArr().length(); if (n > 0) goWP((wpi + 1) % n) }, contentAlignment = Alignment.Center) { InkIcon("next", 16.dp, IT.ink) }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { note.put("vq", if (note.optInt("vq", 1) == 0) 1 else 0); wpSave() }) {
                    InkCheck(note.optInt("vq", 1) != 0, null)
                    Text("Quick switcher on the page", style = ix(12.5f, color = InkMuted))
                }
            }
            if (!wpOpen && !lens && curtain < 0f && note.optInt("vq", 1) != 0 && wpArr().length() > 0) { val n = wpArr().length(); key(wpRev) {
                Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp).background(IT.dock, RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).clip(CircleShape).semantics { contentDescription = "Previous view" }.clickable(enabled = n > 1) { goWP((wpi - 1 + n) % n) }, contentAlignment = Alignment.Center) { InkIcon("chl", 20.dp, if (n > 1) IT.ink else Color(0x44FFFFFF)) }
                    Box(Modifier.clip(RoundedCornerShape(50)).semantics { contentDescription = "Choose a numbered view" }.clickable { vqOpen = !vqOpen }.padding(horizontal = 8.dp, vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) { InkIcon("pin", 16.dp, IT.ink2); Text(if (wpi in 0 until n) "${wpi + 1}" else "–", style = ix(13f, FontWeight.Bold, Plex)); Text("of $n", style = ix(12f, color = InkMuted)) }
                        androidx.compose.material3.DropdownMenu(vqOpen, { vqOpen = false }, Modifier.background(IT.dlg)) { for (i in 0 until n) androidx.compose.material3.DropdownMenuItem(text = { Text("${i + 1}  " + wpArr().getJSONObject(i).optString("name").ifEmpty { "View ${i + 1}" }, style = ix(13.5f)) }, onClick = { goWP(i) }) }
                    }
                    Box(Modifier.size(38.dp).clip(CircleShape).semantics { contentDescription = "Next view" }.clickable(enabled = n > 1) { goWP((wpi + 1) % n) }, contentAlignment = Alignment.Center) { InkIcon("chr", 20.dp, if (n > 1) IT.ink else Color(0x44FFFFFF)) }
                }
            } }
            if (lens) Column(Modifier.align(Alignment.TopStart).padding(10.dp).widthIn(max = 320.dp).background(IT.dock, RoundedCornerShape(20.dp)).border(1.dp, InkEdge, RoundedCornerShape(20.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Colour lens", style = ix(14f, FontWeight.Bold, Syne))
                val cols = remember(lens, rev, page, sel, hidCols) { view?.usedColours() ?: emptyList() }
                if (cols.isEmpty()) Text("Write something first", style = ix(12.5f, color = InkMuted))
                else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    cols.forEach { c -> val off = hidCols.contains(c)
                        Box(Modifier.size(30.dp).semantics { contentDescription = "Show or hide $c" }.background(cc(c).copy(alpha = if (off) 0.25f else 1f), CircleShape).border(if (off) 1.dp else 2.dp, if (off) Color(0x44FFFFFF) else Color.White, CircleShape).clickable {
                            hidCols = if (off) hidCols - c else hidCols + c; view?.setHidden(hidCols)
                            note.put("hid", JSONArray(hidCols.toList())); scope.launch { try { InkRepo.putNode(uid, note) } catch (e: Exception) { } } })
                    }
                }
                Text("Curtain", style = ix(14f, FontWeight.Bold, Syne))
                InkBtn(if (curtain >= 0) "Remove sheet" else "Add curtain / reference sheet", onClick = { curtain = if (curtain >= 0) -1f else (view?.height ?: 900) * 0.45f })
            }
            if (curtain >= 0f) InkCurtain(uid, note, curtain, { curtain = it }, { curtain = -1f }, Modifier.align(Alignment.TopStart))
            if (fly.isNotEmpty()) Flyout(ts, fly, pos[fly] ?: 200f, barBottom, { fly = "" })
            // selection bar
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RecBar { val t = Rec.target; if (t != null && !t.rp) view?.list()?.firstOrNull { t.ids.contains(it.optString("id")) }?.let { voDlg = it } else toast = "Recording " + AudioStore.fmt((Rec.elapsed() / 1000).toInt()) }
            }
            if (SyncPlayer.on) SyncBar()
            AudioPlayerAt(view) { val o = view?.list()?.firstOrNull { it.optString("id") == ClipPlayer.owner }; ClipPlayer.stop(); if (o != null) { voTargets = listOf(o); voDlg = o } }
            textEdit?.let { (o, isNew) -> if (o.optString("t") != "st") InlineText(o, isNew, view, ts) { textEdit = null; queue() } }
            TableUi(ts, view)
            if (ts.hdOpen && note.optInt("doc") == 1) HeadingsPanel(uid, ids, pageIdx, pgCache, view, ts)
            if (sel.isNotEmpty() && ts.tool == "sel" && textEdit == null) SelectionMenu(sel, selRect, view, openColour = { selColour = true }, onEdit = { o -> if (o.optString("t") == "xl") view?.openSheet(o) else if (o.optString("t") == "tb") { ts.tbCell[0] = 0; ts.tbCell[1] = 0; ts.tbEdit = o } else if (o.optString("t") == "tx" || o.optString("t") == "st") textEdit = o to false else toast = "Select one text or sticky note to edit it." }, onLink = { linkDlg = true }, onAudio = { voTargets = sel; voDlg = sel.first() }, onSync = {
                val q = sel.minOfOrNull { it.optLong("q") } ?: 0L
                val f = if (q > 0L) Sy.find(ctx, note.optString("id"), q) else null
                if (f == null) toast = "No voice was recording when this was written."
                else scope.launch { if (!AudioStore.has(ctx, f.first)) AudioCloud.ensure(ctx, uid, f.first); val v = view; if (AudioStore.has(ctx, f.first) && v != null) SyncPlayer.start(ctx, f.first, f.second, q, v) else toast = "That recording is not on this phone yet." }
            }, toast = { toast = it }) { queue() }
            if (msg.isNotEmpty()) Text(msg, style = ix(12.5f, color = T.Danger), modifier = Modifier.align(Alignment.BottomStart).padding(12.dp).background(IT.dock, RoundedCornerShape(12.dp)).padding(10.dp))
            if (toast.isNotEmpty()) Text(toast, style = ix(13.5f), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 70.dp).background(Color(0xF022242C), RoundedCornerShape(50)).padding(horizontal = 18.dp, vertical = 10.dp))
            Text(if (saved) "" else "Saving…", style = ix(11f, family = Plex, color = Color(0xFFC9CBD6)), modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp))
        }
    }

    textEdit?.takeIf { it.first.optString("t") == "st" }?.let { (o, isNew) ->
        val sticky = o.optString("t") == "st"
        var t by remember(o) { mutableStateOf(o.optString("tx")) }
        InkDialog({ textEdit = null; if (isNew) { /* nothing was added */ } }) {
            Text(if (sticky) "Sticky note" else "Text", style = ix(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(12.dp))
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
        var sp by remember { mutableStateOf(spName(pg.optInt("sp", 24)) + ":" + spPct(pg.optInt("sp", 24))) }
        var edges by remember { mutableStateOf(if (note.optInt("fl", 0) == 1) "Fill the screen" else "Show page edges") }
        var scroll by remember { mutableStateOf(when (note.optString("sc")) { "" -> "One page at a time"; "h" -> "Scroll sideways"; else -> "Scroll down" }) }
        val inf = pg.optDouble("w", 0.0) <= 0
        var dk by remember { mutableStateOf(if (note.optInt("dk") == 1) "On" else "Off") }
        InkDialog({ pageSet = false }) {
            Column(Modifier.heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.78f).dp).verticalScroll(rememberScrollState())) {
                Text("Page settings", style = ix(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(8.dp))
                Text("ALL PAGES", style = ix(11f, family = Plex, color = InkMuted, spacing = 1f))
                SelRow("Dark mode", dk, listOf("Off", "On")) { dk = it }
                Text("Light pages show dark on this screen. White ink you write is saved as black, so prints stay black on white.", style = ix(12f, color = InkMuted))
                if (!inf) { SelRow("Paper edges", edges, listOf("Fill the screen", "Show page edges")) { edges = it }; SelRow("Scrolling", scroll, listOf("One page at a time", "Scroll down", "Scroll sideways")) { scroll = it } }
                Spacer(Modifier.height(10.dp))
                Text("THIS PAGE", style = ix(11f, family = Plex, color = InkMuted, spacing = 1f))
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) { Text("Size", style = ix(14.5f), modifier = Modifier.weight(1f)); Text(if (inf) "Infinite canvas" else (note.optString("size").ifEmpty { "${pg.optInt("w")} × ${pg.optInt("h")}" }), style = ix(13.5f, color = InkMuted)) }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Background", style = ix(14.5f), modifier = Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { NB_BG.forEach { c -> Box(Modifier.size(28.dp).background(cc(c), CircleShape).border(if (bg == c) 2.dp else 1.dp, if (bg == c) InkAccent else InkEdge, CircleShape).clickable { bg = c }) } }
                }
                SelRow("Template", tp, tpNames.values.toList()) { tp = it }
                if (tp != "Blank" && !tp.startsWith("Table")) SpacingRow(sp.substringBefore(":"), sp.substringAfter(":").toIntOrNull() ?: 25, { sp = it + ":" + sp.substringAfter(":") }, { sp = sp.substringBefore(":") + ":" + it })
                Spacer(Modifier.height(8.dp))
                Text("The page size, orientation and table size are locked after the page is made, so your writing always stays where you put it.", style = ix(12f, color = InkMuted))
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    InkBtn("Cancel", onClick = { pageSet = false })
                    InkBtn("Apply", true, {
                        pageSet = false
                        pg.put("bg", bg); pg.put("tp", tpNames.entries.firstOrNull { it.value == tp }?.key ?: "g"); pg.put("sp", spVal(sp.substringBefore(":"), sp.substringAfter(":").toIntOrNull() ?: 25, pg.optInt("sp", 24)))
                        note.put("fl", if (edges == "Fill the screen") 1 else 0); if (dk == "On") note.put("dk", 1) else note.remove("dk"); note.put("sc", if (inf) "" else when (scroll) { "One page at a time" -> ""; "Scroll sideways" -> "h"; else -> "v" })
                        view?.redraw(); pgRev++
                        scope.launch { try { flushNow(); InkRepo.putPage(uid, pg); InkRepo.putNode(uid, note) } catch (e: Exception) { msg = "Could not save the page settings." } }
                    })
                }
            }
        }
    }
    @Composable fun EditorDialogs() {
    when (liveDlg) {
        "start" -> LiveStartDialog(uid, nid, { liveDlg = "" }, { liveDlg = "info" })
        "info" -> LiveInfoDialog({ liveDlg = "" }, { liveDlg = "settings" })
        "settings" -> LiveSettingsDialog { liveDlg = "info" }
    }
    if (findDlg) {
        var q by remember { mutableStateOf("") }
        val hits = remember(q, page) { if (q.isBlank()) emptyList() else (view?.list() ?: emptyList()).filter { (it.optString("t") == "tx" || it.optString("t") == "st") && it.optString("tx").contains(q, true) } }
        InkDialog({ findDlg = false }) {
            Text("Find in note", style = ix(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(10.dp))
            OutlinedTextField(q, { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            val cellHits = remember(q, page) { if (q.isBlank()) emptyList() else (view?.list() ?: emptyList()).filter { it.optString("t") == "xl" }.flatMap { xo ->
                val out = ArrayList<Triple<JSONObject, XPos, String>>(); val cs = xo.optJSONObject("cells"); val cx = XlPaint.ctx(xo)
                if (cs != null) { val ks = cs.keys(); while (ks.hasNext()) { val k = ks.next(); val m = Regex("^([A-Z]+)(\\d+)$").find(k) ?: continue; val r = m.groupValues[2].toInt() - 1; val c = XlEngine.colN(m.groupValues[1])
                    val shown = try { XlPaint.show(xo, cx, r, c).t } catch (e: Exception) { "" }; val raw = XlO.raw(xo, r, c)
                    if (shown.contains(q, true) || raw.contains(q, true)) out.add(Triple(xo, XPos(r, c), k + ": " + (shown.ifEmpty { raw }).take(50))) } }
                out } }
            cellHits.take(8).forEach { (xo, p, label) -> Text("Sheet " + label, style = ix(14f), modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { findDlg = false; view?.openSheet(xo); view?.xl?.let { st -> st.a = p; st.f = p; st.reveal(); st.bump() } }.padding(10.dp)) }
            if (q.isNotBlank() && hits.isEmpty() && cellHits.isEmpty()) Text("No typed text matches on this page. Handwriting can’t be searched.", style = ix(13f, color = InkMuted))
            hits.take(8).forEach { h -> Text(h.optString("tx").replace("\n", " ").take(60), style = ix(14f), modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { findDlg = false; view?.setSelection(listOf(h)); view?.centerOn(InkDraw.boundsR(h)) }.padding(vertical = 10.dp, horizontal = 6.dp)) }
            Spacer(Modifier.height(10.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Close", true, { findDlg = false }) }
        }
    }
    if (mmOpen) {
        var all by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
        LaunchedEffect(Unit) { try { all = InkRepo.listNodes(uid) } catch (e: Exception) { } }
        Box(Modifier.fillMaxSize().background(IT.bg)) {
            InkMindMap(all, note.optString("p"), note.optString("id"), true, { mmOpen = false }) { id, pg ->
                if (id == note.optString("id")) { if (pg in ids.indices) pageIdx = pg; mmOpen = false }
                else { val n = all.firstOrNull { it.optString("id") == id }; if (n != null) { if (pg >= 0) ctx.getSharedPreferences("inkpg", 0).edit().putInt(id, pg).apply(); mmOpen = false; leave(n) } }
            }
        }
    }
    if (rpDlg) ReplayStartDialog(uid, nid, { rpDlg = false; startReplay() }, { rpDlg = false; playReplay(it) }, { id -> val v = view; if (v != null) v.removeObjects(v.list().filter { it.optString("t") == "vo" && it.optString("rpl") == id }) }, { rpDlg = false })
    rpPlay?.let { ReplayPlayer(uid, it, { rpPlay = null }) { toast = it } }
    DelAskDialog { queue() }
    if (voMenu) InkMenuDialog("Voice recorder", listOfNotNull("Record a voice marker here (quick)" to { addMarker() }, "Open the Studio (record and edit)" to { addMarker(true) }, if (sel.isNotEmpty()) ("Record a voice for the selected things" to { voTargets = sel; voDlg = sel.first() }) else null, "All voices…" to { allVoices = true })) { voMenu = false }
    LaunchedEffect(ClipPlayer.owner) { view?.badgeOn = ClipPlayer.owner; view?.invalidate() }
    voDlg?.let { m -> VoiceStudio(uid, m, nid, ids.getOrNull(pageIdx) ?: "", { askMic(it) }, { o -> view?.changed(o) }, { voDlg = null; voTargets = null }, targets = voTargets ?: listOf(m)) { toast = it } }
    // website selbar "col": the colour wheel, applied live to the selection
    if (selColour) {
        val q = sel.firstOrNull(); val c0 = q?.let { if (it.optString("t") == "st") it.optString("f") else it.optString("c") }?.ifEmpty { null } ?: "#ffffff"
        view?.beginEditSel()
        InkColourPicker(c0, ts.pal, { c -> view?.colorSelected(c, false) }) { selColour = false; view?.finishWidth(); queue() }
    }
    if (linkDlg) InkLinkDialog(sel.firstOrNull()?.optJSONObject("lk"), ids.size, { linkDlg = false }) { lk -> linkDlg = false; view?.setLinkSelected(lk); queue() }
    openUrl?.let { u -> InkOpenLinkDialog(u, { openUrl = null }) { openUrl = null; try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u))) } catch (e: Exception) { toast = "Could not open that link." } } }
    if (allVoices) AllVoicesDialog(uid, { n, rp -> allVoices = false; if (n.optString("id") == nid) { if (rp != null) playReplay(rp) } else { if (rp != null) ctx.getSharedPreferences("inkrp", 0).edit().putString("pending", rp).apply(); leave(n) } },
        { id -> val v = view; if (v != null) { val gone = ArrayList<JSONObject>(); for (o in v.list()) { if (o.optString("t") != "vo") continue; if (o.optString("rpl") == id) { gone.add(o); continue }; val cl = o.optJSONArray("cl") ?: continue; val n2 = JSONArray(); var ch = false; for (i in 0 until cl.length()) if (cl.optString(i) != id) n2.put(cl.optString(i)) else ch = true; if (ch) { o.put("cl", n2); v.changed(o) } }; v.removeObjects(gone) } },
        { allVoices = false }) { toast = it }
    if (helpDlg) InkDialog({ helpDlg = false }) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Quick guide", style = ix(18f, FontWeight.Bold, Syne)); Spacer(Modifier.height(10.dp))
            Text("Pen, highlighter and eraser: draw and rub out. Text: tap the page and type. Shapes: lines, boxes and circles. Tip: draw a rough circle or line and hold the pen still before lifting. It snaps neat. Select: loop or box things, then move, resize or turn them. The hand button turns finger drawing on or off. With it off (hand crossed out) only your stylus draws and fingers move and zoom the page. The padlock locks the page position so nothing moves or zooms by accident. The eye opens study tools. Tap the tool you are using again to turn it off. Then you can drag the page around with a finger, pen or mouse.", style = ix(13.5f, color = IT.ink2))
            Spacer(Modifier.height(14.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Close", primary = true, onClick = { helpDlg = false }) }
        }
    }
    if (colorDlg) {
        // website colorDlg(): edits the colour slot you tapped again; every change applies at once
        val slot = remember { ts.rec.indexOfFirst { it.equals(ts.color(), true) }.let { if (it < 0) 0 else it } }
        InkColourPicker(ts.rec.getOrElse(slot) { ts.color() }, ts.pal, { c -> ts.rec[slot] = c; ts.setColor(c) }) { colorDlg = false; ts.change() }
    }
    // website A.add(): "Create new pages" with the paper of the page you are on; the new pages go right after it and the first one opens
    if (addDlg) NewNotebookDialog(canvas = false, onDismiss = { addDlg = false }, addFrom = page ?: JSONObject()) { o ->
        addDlg = false
        scope.launch { try { flushNow(); val at = pageIdx; val made = InkRepo.addPages(uid, note, o, at); made.forEach { id -> try { InkRepo.loadPage(uid, id)?.let { pgCache[id] = it } } catch (e: Exception) { } }; val l = ids.toMutableList(); l.addAll((at + 1).coerceIn(0, l.size), made); ids = l; pgRev++; pageIdx = (at + 1).coerceAtMost(ids.size - 1) } catch (e: Exception) { msg = "Could not add pages." } }
    }
    if (shareMenu) ShareMenu(!note.optBoolean("inf"), onDismiss = { shareMenu = false },
        onPrint = { shareMenu = false; toast = "Getting the pages ready to print…"; scope.launch { flushNow(); if (!printPages(ctx, note.optString("name", "Note"), ids.toList()) { id -> if (id == loadedId[0] && page != null) page else pgCache[id] ?: InkRepo.loadPage(uid, id, fast = true)?.also { pgCache[id] = it } }) toast = "Nothing to print yet." } },
        onPage = { shareMenu = false; exportPage(true) },
        onPdf = { shareMenu = false; scope.launch { flushNow(); exportPages(ids.toList(), true) { id -> if (id == loadedId[0] && page != null) page else pgCache[id] ?: InkRepo.loadPage(uid, id, fast = true)?.also { pgCache[id] = it } } } })
    if (pagesDlg) PagesDialog(ids, pageIdx, roNow, note.optBoolean("inf"),
        getPage = { id -> if (id == loadedId[0] && page != null) page else pgCache[id] ?: InkRepo.loadPage(uid, id, fast = true)?.also { pgCache[id] = it } },
        onOpen = { i -> pagesDlg = false; if (i != pageIdx) { if (stackMode.isNotEmpty() && pgCache.containsKey(ids[i])) switchPage(i) else pageIdx = i } },
        onDup = { list ->
            flushNow()
            val made = ArrayList<String>(); val l = ids.toMutableList()
            for (id in list) {
                val src = (if (id == loadedId[0] && page != null) page else pgCache[id] ?: InkRepo.loadPage(uid, id, fast = true)) ?: continue
                val q = JSONObject(src.toString()); q.put("id", InkRepo.newId()); q.put("n", nid); q.put("ts", 0); q.remove("lv")
                InkRepo.putPage(uid, q); pgCache[q.getString("id")] = q
                l.add(l.indexOf(id) + 1, q.getString("id")); made.add(q.getString("id"))
            }
            note.put("pg", JSONArray(l)); InkRepo.putNode(uid, note); val curId = ids.getOrNull(pageIdx); ids = l; pageIdx = l.indexOf(curId).coerceAtLeast(0)
            made
        },
        onDel = { list ->
            flushNow()
            val curId = ids.getOrNull(pageIdx); val l = ids.filter { it !in list }
            note.put("pg", JSONArray(l)); InkRepo.putNode(uid, note)
            for (id in list) { try { InkRepo.deletePageDoc(uid, id) } catch (e: Exception) { }; pgCache.remove(id) }
            val keep = l.indexOf(curId); ids = l; pageIdx = if (keep >= 0) keep else pageIdx.coerceAtMost(l.size - 1)
        },
        onExport = { list, pdf -> flushNow(); exportPages(list, pdf) { id -> if (id == loadedId[0] && page != null) page else pgCache[id] ?: InkRepo.loadPage(uid, id, fast = true) } },
        toast = { toast = it }, onDismiss = { pagesDlg = false })
    }
    // the dialogs live in their own function: one very large function is rejected by some Android versions
    EditorDialogs()
}

/** website A.share(): the share button's menu */
@Composable
private fun ShareMenu(paged: Boolean, onDismiss: () -> Unit, onPrint: () -> Unit, onPage: () -> Unit, onPdf: () -> Unit) {
    InkDialog(onDismiss) {
        Text("Share or export", style = ix(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (paged) InkBtn("Print on A4 paper…", true, onPrint, Modifier.fillMaxWidth())
            InkBtn("Share this page as a picture…", onClick = onPage, modifier = Modifier.fillMaxWidth())
            InkBtn("Share the whole note as PDF…", onClick = onPdf, modifier = Modifier.fillMaxWidth())
            InkBtn("Cancel", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Print: each page drawn sharp and fitted onto its own A4 sheet (portrait or landscape to match the pages), then Android's print screen opens */
private suspend fun printPages(ctx: android.content.Context, name: String, list: List<String>, get: suspend (String) -> JSONObject?): Boolean {
    val pages = list.mapNotNull { get(it) }.filter { it.optDouble("w", 0.0) > 0 }
    if (pages.isEmpty()) return false
    val land = pages.count { it.optDouble("w") > it.optDouble("h") } * 2 > pages.size
    val W = if (land) 842 else 595; val H = if (land) 595 else 842
    val f = java.io.File(java.io.File(ctx.cacheDir, "ink").also { it.mkdirs() }, "print.pdf")
    val doc = android.graphics.pdf.PdfDocument()
    try {
        var n = 0
        for (p in pages) {
            val b = withContext(kotlinx.coroutines.Dispatchers.Default) { InkRepo.renderPage(p, 3f, 24e6f) } ?: continue
            val pg = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(W, H, ++n).create())
            val k = minOf(W.toFloat() / b.width, H.toFloat() / b.height); val dw = b.width * k; val dh = b.height * k
            pg.canvas.drawColor(android.graphics.Color.WHITE)
            pg.canvas.drawBitmap(b, null, android.graphics.RectF((W - dw) / 2, (H - dh) / 2, (W + dw) / 2, (H + dh) / 2), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            doc.finishPage(pg); b.recycle()
        }
        if (n == 0) return false
        withContext(kotlinx.coroutines.Dispatchers.IO) { java.io.FileOutputStream(f).use { doc.writeTo(it) } }
    } finally { doc.close() }
    val jobName = name.ifBlank { "Note" }
    val adapter = object : android.print.PrintDocumentAdapter() {
        override fun onLayout(o: android.print.PrintAttributes?, nw: android.print.PrintAttributes, cs: android.os.CancellationSignal?, cb: LayoutResultCallback, ex: android.os.Bundle?) {
            if (cs?.isCanceled == true) { cb.onLayoutCancelled(); return }
            cb.onLayoutFinished(android.print.PrintDocumentInfo.Builder("$jobName.pdf").setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
        }
        override fun onWrite(r: Array<out android.print.PageRange>?, dest: android.os.ParcelFileDescriptor, cs: android.os.CancellationSignal?, cb: WriteResultCallback) {
            try { java.io.FileInputStream(f).use { i -> java.io.FileOutputStream(dest.fileDescriptor).use { o -> i.copyTo(o) } }; cb.onWriteFinished(arrayOf(android.print.PageRange.ALL_PAGES)) } catch (e: Exception) { cb.onWriteFailed(e.message) }
        }
    }
    val pm = ctx.getSystemService(android.content.Context.PRINT_SERVICE) as android.print.PrintManager
    val a4 = android.print.PrintAttributes.MediaSize.ISO_A4
    pm.print(jobName, adapter, android.print.PrintAttributes.Builder().setMediaSize(if (land) a4.asLandscape() else a4).setMinMargins(android.print.PrintAttributes.Margins.NO_MARGINS).build())
    return true
}

/** website exportPages(): every chosen page drawn in full, as one PDF or as pictures, then the share sheet */
private suspend fun exportPagesTo(ctx: android.content.Context, name: String, all: List<String>, list: List<String>, pdf: Boolean, get: suspend (String) -> JSONObject?): Boolean {
    val nm = name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "note" }
    val dir = java.io.File(ctx.cacheDir, "ink"); dir.mkdirs()
    val files = ArrayList<java.io.File>()
    if (pdf) {
        val doc = android.graphics.pdf.PdfDocument(); var n = 0
        try {
            for (id in list) {
                val p = get(id) ?: continue
                val b = withContext(kotlinx.coroutines.Dispatchers.Default) { InkRepo.renderPage(p, 3f, 30e6f) } ?: continue
                val w = (if (p.optDouble("w", 0.0) > 0) p.optDouble("w") else b.width / 3.0).toInt().coerceAtLeast(1); val h = (if (p.optDouble("h", 0.0) > 0) p.optDouble("h") else b.height / 3.0).toInt().coerceAtLeast(1)
                val pg = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(w, h, ++n).create())
                pg.canvas.drawBitmap(b, null, android.graphics.Rect(0, 0, w, h), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                doc.finishPage(pg); b.recycle()
            }
            if (n == 0) return false
            val f = java.io.File(dir, nm + (if (list.size == 1) "-page" + (all.indexOf(list[0]) + 1) else "-pages") + ".pdf")
            withContext(kotlinx.coroutines.Dispatchers.IO) { java.io.FileOutputStream(f).use { doc.writeTo(it) } }; files.add(f)
        } finally { doc.close() }
    } else {
        for (id in list) {
            val p = get(id) ?: continue
            val b = withContext(kotlinx.coroutines.Dispatchers.Default) { InkRepo.renderPage(p, 4f, 36e6f) } ?: continue
            val f = java.io.File(dir, nm + "-page" + (all.indexOf(id) + 1) + ".png")
            withContext(kotlinx.coroutines.Dispatchers.IO) { java.io.FileOutputStream(f).use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }; b.recycle(); files.add(f)
        }
        if (files.isEmpty()) return false
    }
    val uris = ArrayList(files.map { androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", it) })
    val i = if (uris.size == 1) android.content.Intent(android.content.Intent.ACTION_SEND).setType(if (pdf) "application/pdf" else "image/png").putExtra(android.content.Intent.EXTRA_STREAM, uris[0])
        else android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).setType("image/png").putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, uris)
    i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(android.content.Intent.createChooser(i, if (pdf) "Export PDF" else "Export pictures"))
    return true
}

/** website overview(): "Pages" — a picture of every page; tap opens it, press and hold (or Select) picks pages to duplicate, delete or export */
@Composable
private fun PagesDialog(ids: List<String>, cur: Int, ro: Boolean, inf: Boolean, getPage: suspend (String) -> JSONObject?, onOpen: (Int) -> Unit,
                        onDup: suspend (List<String>) -> List<String>, onDel: suspend (List<String>) -> Unit, onExport: suspend (List<String>, Boolean) -> Unit,
                        toast: (String) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val hap = androidx.compose.ui.platform.LocalHapticFeedback.current
    val sel = remember { mutableStateListOf<String>() }
    var sm by remember { mutableIntStateOf(0) } // 0 = tap opens, 1 = Select pressed, 2 = started by press and hold
    var delAsk by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val thumbs = remember { mutableStateMapOf<String, androidx.compose.ui.graphics.ImageBitmap>() }
    val stage = IT.stage.toArgb()
    val dens = androidx.compose.ui.platform.LocalDensity.current.density
    LaunchedEffect(ids) {
        for (id in ids) {
            if (thumbs.containsKey(id)) continue
            val p = try { getPage(id) } catch (e: Exception) { null } ?: continue
            thumbs[id] = withContext(kotlinx.coroutines.Dispatchers.Default) { InkRepo.pageThumb(p, stage, dens.coerceIn(1.5f, 3f)) }.asImageBitmap()
        }
    }
    LaunchedEffect(delAsk) { if (delAsk) { delay(4000); delAsk = false } }
    fun tog(id: String) { if (sel.contains(id)) sel.remove(id) else sel.add(id); if (sel.isEmpty() && sm == 2) sm = 0 }
    val picked = ids.filter { sel.contains(it) }
    InkDialog(onDismiss) {
        Text("Pages", style = ix(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(6.dp))
        Text(if (sm > 0) "${sel.size} selected" else "Tap a page to open it. Press and hold a page to select pages.", style = ix(13.5f, color = InkMuted))
        Spacer(Modifier.height(12.dp))
        val rows = ids.indices.chunked(if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 560) 3 else 2)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (r in rows) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (i in r) {
                    val id = ids[i]; val on = sel.contains(id)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().then(if (on) Modifier.border(2.dp, InkAccent, RoundedCornerShape(12.dp)) else Modifier).clip(RoundedCornerShape(12.dp)).background(if (on) IT.acSoft else Color.Transparent)
                            .pointerInput(id, sm) { detectTapGestures(onLongPress = { hap.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); if (sm == 0) sm = 2; tog(id) }, onTap = { if (sm > 0) tog(id) else onOpen(i) }) }
                            .padding(4.dp).semantics { contentDescription = "Page ${i + 1}" + if (on) ", selected" else "" }) {
                            val t = thumbs[id]
                            if (t != null) Image(t, null, Modifier.fillMaxWidth().aspectRatio(160f / 110f).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.FillBounds)
                            else Box(Modifier.fillMaxWidth().aspectRatio(160f / 110f).clip(RoundedCornerShape(8.dp)).background(IT.stage))
                            if (sm > 0) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).background(if (on) InkAccent else Color(0x59000000), CircleShape).border(2.dp, if (on) InkAccent else Color(0xCCFFFFFF), CircleShape), contentAlignment = Alignment.Center) {
                                if (on) InkIcon("chk", 13.dp, Color.White, width = 2.4f)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("${i + 1}", style = ix(12.5f, color = if (i == cur) InkAccent else InkMuted))
                    }
                }
                repeat((if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 560) 3 else 2) - r.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Spacer(Modifier.height(14.dp))
        @Composable fun Pill(t: String, enabled: Boolean = true, danger: Boolean = false, on: Boolean = false, m: Modifier, f: () -> Unit) {
            Box(m.height(40.dp).alpha(if (enabled) 1f else 0.4f).clip(RoundedCornerShape(50)).background(if (danger) Color(0xFFC0392B) else if (on) IT.acSoft else InkFill).clickable(enabled = enabled && !busy, onClick = f).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(t, style = ix(14f, FontWeight.Medium, color = if (danger) Color.White else if (on) InkAccent else IT.ink), maxLines = 1)
            }
        }
        if (sm > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(if (sel.size == ids.size) "None" else "All", m = Modifier.weight(1f)) { if (sel.size == ids.size) sel.clear() else { sel.clear(); sel.addAll(ids) } }
                Pill("Duplicate", sel.isNotEmpty() && !ro, m = Modifier.weight(1f)) { busy = true; scope.launch { try { val made = onDup(picked); sel.clear(); sel.addAll(made); sm = 2; toast("Duplicated " + made.size + (if (made.size == 1) " page." else " pages.")) } catch (e: Exception) { toast("Could not duplicate.") }; busy = false } }
                Pill(if (delAsk) "Tap again to delete" else "Delete", sel.isNotEmpty() && !ro && !inf, danger = delAsk, m = Modifier.weight(1f)) {
                    if (picked.size >= ids.size) { toast("A notebook needs at least one page."); return@Pill }
                    if (!delAsk) { delAsk = true; return@Pill }
                    delAsk = false; busy = true
                    scope.launch { try { onDel(picked); toast("Deleted " + picked.size + (if (picked.size == 1) " page." else " pages.")); sel.clear(); sm = 0 } catch (e: Exception) { toast("Could not delete.") }; busy = false }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Export PDF", sel.isNotEmpty(), m = Modifier.weight(1f)) { busy = true; scope.launch { try { onExport(picked, true) } catch (e: Exception) { toast("Could not export.") }; busy = false; onDismiss() } }
                Pill(if (sel.size > 1) "Export pictures" else "Export picture", sel.isNotEmpty(), m = Modifier.weight(1f)) { busy = true; scope.launch { try { onExport(picked, false) } catch (e: Exception) { toast("Could not export.") }; busy = false; onDismiss() } }
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(if (sm > 0) "Cancel" else "Select", on = sm > 0, m = Modifier.weight(1f)) { sm = if (sm > 0) 0 else 1; sel.clear(); delAsk = false }
            Spacer(Modifier.weight(1f))
            Pill("Close", m = Modifier.widthIn(min = 96.dp)) { onDismiss() }
        }
        if (busy) Text("Working…", style = ix(12.5f, color = InkMuted), modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun Chip2(text: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(if (on) IT.acSoft else InkFill).border(1.dp, if (on) InkAccent else InkEdge, RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(text, style = ix(13f, FontWeight.Medium, color = if (on) IT.ink else IT.ink2))
    }
}

@Composable
private fun SizeDots(ts: ToolState, tool: String, fly: String, setFly: (String) -> Unit, pos: MutableMap<String, Float>) {
    val cfg = ts.cfg(tool) ?: return
    if (cfg.ps.size != 3) return
    for (i in 0..2) {
        val d = (4 + ToolState.w2v(tool, cfg.ps[i]) / 100f * 14f).dp
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(if (cfg.wi == i) IT.acSoft else Color.Transparent)
            .onGloballyPositioned { if (cfg.wi == i) pos["size"] = it.boundsInWindow().center.x }
            .semantics { contentDescription = "Size " + ToolState.w2v(tool, cfg.ps[i]) }
            .clickable { if (cfg.wi == i) setFly(if (fly == "size") "" else "size") else { setFly(""); cfg.wi = i; cfg.w = cfg.ps[i]; ts.change() } }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(d).background(if (cfg.wi == i) InkAccent else IT.ink, CircleShape))
        }
    }
}

@Composable
private fun ColourDots(ts: ToolState, openColor: () -> Unit) {
    val cur = ts.color()
    ts.rec.forEach { c ->
        val on = c.equals(cur, true)
        Box(Modifier.size(34.dp).semantics { contentDescription = "Colour $c" }.clickable { if (on) openColor() else ts.setColor(c) }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(24.dp).background(cc(c), CircleShape).border(if (on) 2.5.dp else 1.dp, if (on) Color.White else Color(0x44FFFFFF), CircleShape))
        }
    }
}

@Composable
private fun StripBtn(text: String, on: Boolean, label: String = text, onClick: () -> Unit) {
    Box(Modifier.padding(horizontal = 2.dp).height(34.dp).clip(RoundedCornerShape(10.dp)).background(if (on) IT.acSoft else IT.line).semantics { contentDescription = label }.clickable(onClick = onClick).padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
        Text(text, style = ix(12.5f, FontWeight.Medium, color = if (on) IT.ink else IT.ink2))
    }
}

/** The options of the active tool, sitting inside the toolbar like on the site. */
@Composable
private fun ToolStrip(ts: ToolState, view: InkView?, fly: String, setFly: (String) -> Unit, pos: MutableMap<String, Float>, openColor: () -> Unit, toast: (String) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val rev = ts.rev
    val t = ts.tool
    when (t) {
        "pen" -> {
            Box(Modifier.onGloballyPositioned { pos["type"] = it.boundsInWindow().center.x }) { TB(if (ts.pt == "brush") "brush" else "inkp", label = "Pen type: " + (if (ts.pt == "brush") "Brush" else if (ts.pt == "pl") "Smooth pen" else "Ink pen"), on = fly == "type") { setFly(if (fly == "type") "" else "type") } }
            Sep(); SizeDots(ts, t, fly, setFly, pos); Sep(); ColourDots(ts, openColor); Sep()
        }
        "hl" -> { SizeDots(ts, t, fly, setFly, pos); Sep(); ColourDots(ts, openColor); Sep() }
        "er" -> {
            SizeDots(ts, t, fly, setFly, pos); Sep()
            StripBtn("Scribble", ts.scr, "Scribble to erase") { ts.scr = !ts.scr; ts.change(); toast(if (ts.scr) "Scribble over your writing with the pen to erase it." else "Scribble to erase is off.") }
            Box(Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).onGloballyPositioned { pos["scp"] = it.boundsInWindow().center.x }.semantics { contentDescription = "Scribble sensitivity" }.clickable { setFly(if (fly == "scp") "" else "scp") }, contentAlignment = Alignment.Center) { InkIcon("chd", 15.dp, IT.ink) }
            Sep()
        }
        "lz" -> {
            StripBtn("Fade", ts.lzMode != "h", "Fades as you draw") { ts.lzMode = "f"; ts.change() }
            StripBtn("Stay", ts.lzMode == "h", "Stays until you lift") { ts.lzMode = "h"; ts.change() }
            Sep(); ColourDots(ts, openColor); Sep()
        }
        "cn" -> {
            for ((k, ic) in listOf("s" to "cns", "e" to "cne", "c" to "cnc")) TB(ic, ts.cnSt == k, label = mapOf("s" to "Straight connector", "e" to "Elbow connector", "c" to "Curved connector")[k]!!) { ts.cnSt = k; ts.change() }
            TB("arw", ts.cnAr != 0, label = "Arrowheads") { ts.cnAr = if (ts.cnAr != 0) 0 else 1; ts.change(); toast(if (ts.cnAr != 0) "Arrowhead at the end" else "No arrowheads") }
            Sep(); SizeDots(ts, t, fly, setFly, pos); Sep(); ColourDots(ts, openColor); Sep()
        }
        "sh" -> {
            for ((k, n) in listOf("line" to "Line", "rect" to "Rectangle", "sq" to "Square", "ell" to "Ellipse", "circ" to "Circle")) TB(k, ts.shK == k, label = n) { ts.shK = k; ts.change() }
            Sep(); SizeDots(ts, t, fly, setFly, pos); Sep(); ColourDots(ts, openColor); Sep()
        }
        "tx" -> {
            TB("wol", ts.wl, label = "Write on lines") { ts.wl = !ts.wl; ts.change(); toast(if (ts.wl) "Write on lines is on. Tap anywhere and your writing sits on the lines." else "Write on lines is off. Text goes exactly where you tap.") }
            Sep()
            TB("b", ts.txB, label = "Bold") { ts.txB = !ts.txB; ts.change() }
            TB("i", ts.txI, label = "Italic") { ts.txI = !ts.txI; ts.change() }
            TB("u", ts.txU, label = "Underline") { ts.txU = !ts.txU; ts.change() }
            Sep()
            for (k in 1..3) { val on = (if (ts.txEdH >= 0) ts.txEdH else ts.hdn) == k
                Box(Modifier.size(38.dp).semantics { contentDescription = "Heading $k" }.clip(RoundedCornerShape(12.dp)).background(if (on) IT.acSoft else Color.Transparent).clickable { ts.hdTap(k) }, contentAlignment = Alignment.Center) { Text("H$k", style = ix(13f, FontWeight.Bold, color = if (on) InkAccent else IT.barInk)) } }
            Sep()
            // size of the text being written (or of the next text): minus, the number, plus
            val curS = ts.txCur().roundToInt()
            TB("minus", label = "Smaller text") { ts.txSet(curS - 1f) }
            Text("$curS", style = ix(14f, FontWeight.SemiBold, Plex, color = IT.barInk), modifier = Modifier.widthIn(min = 26.dp).semantics { contentDescription = "Text size $curS" }, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            TB("plus", label = "Bigger text") { ts.txSet(curS + 1f) }
            Sep(); ColourDots(ts, openColor); Sep()
        }
        "st" -> {
            ToolState.STC.forEach { c -> Box(Modifier.size(34.dp).semantics { contentDescription = "Sticky colour" }.clickable { ts.stF = c; ts.change() }, contentAlignment = Alignment.Center) { Box(Modifier.size(24.dp).background(cc(c), CircleShape).border(if (ts.stF == c) 2.5.dp else 1.dp, if (ts.stF == c) Color.White else Color(0x44FFFFFF), CircleShape)) } }
            Sep()
        }
        "sel" -> {
            TB("lasso", ts.sm != "r", label = "Lasso select") { ts.sm = "l"; ts.change() }
            TB("rsel", ts.sm == "r", label = "Box select") { ts.sm = "r"; ts.change() }
            Sep()
            TB("trash", dim = view?.selectionEmpty() != false, label = "Delete") { askDel(view) }
            TB("copy", dim = view?.selectionEmpty() != false, label = "Copy") { view?.copySelected() }
            @Suppress("UNUSED_VARIABLE") val clipRev = InkClip.rev
            val ctxC = LocalContext.current; LaunchedEffect(Unit) { InkClip.load(ctxC) }
            TB("paste", dim = InkClip.items.isEmpty(), label = "Paste") { view?.pasteClip() }
            TB("dup", dim = view?.selectionEmpty() != false, label = "Duplicate") { view?.duplicateSelected() }
            Sep()
        }
    }
}

private val TD = linkedMapOf("pen" to ("Pen" to "pen"), "hl" to ("Highlighter" to "hl"), "er" to ("Eraser" to "er"), "lz" to ("Laser" to "laser"), "tx" to ("Text" to "tx"), "sh" to ("Shapes" to "sh"), "st" to ("Sticky note" to "st"), "cn" to ("Connector" to "cn"), "im" to ("Photo" to "im"), "vo" to ("Voice recorder" to "vo"), "tb" to ("Table" to "tbl"), "h1" to ("Heading 1" to "tx"), "h2" to ("Heading 2" to "tx"), "h3" to ("Heading 3" to "tx"))

@Composable
private fun ToolBtn(k: String, cur: String, onClick: () -> Unit) { val d = TD[k] ?: return; TB(d.second, cur == k, label = d.first, onClick = onClick) }

/** website menuHTML: "In your toolbar" (starred, drag the dots to reorder) and "More tools"; tap a tool to use it, tap a star to keep or remove it */
@Composable
private fun ToolMenu(ts: ToolState, dismiss: () -> Unit, use: (String) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val rev = ts.rev
    val d = androidx.compose.ui.platform.LocalDensity.current.density
    androidx.compose.ui.window.Popup(alignment = Alignment.TopCenter, offset = androidx.compose.ui.unit.IntOffset(0, (46 * d).toInt()), onDismissRequest = dismiss, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
        val sh = RoundedCornerShape(18.dp)
        Column(Modifier.width(300.dp).shadow(16.dp, sh).background(IT.dock, sh).border(1.dp, InkEdge, sh).padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val st = ts.dk.toList(); val rest = TD.keys.filter { it !in st }
            var dragK by remember { mutableStateOf<String?>(null) }; var dragY by remember { mutableStateOf(0f) }
            @Composable fun Row1(k: String, on: Boolean, idx: Int) {
                val info = TD[k] ?: return
                val isDrag = dragK == k
                Row(Modifier.fillMaxWidth().zIndex(if (isDrag) 2f else 0f).graphicsLayer { translationY = if (isDrag) dragY else 0f }
                    .then(if (isDrag) Modifier.shadow(12.dp, RoundedCornerShape(12.dp)).background(IT.acSoft, RoundedCornerShape(12.dp)) else Modifier).clip(RoundedCornerShape(12.dp)), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).height(44.dp).clickable { use(k) }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        InkIcon(info.second, 20.dp, IT.ink); Text(info.first, style = ix(14f, FontWeight.Medium))
                    }
                    Box(Modifier.size(36.dp).clip(CircleShape).semantics { contentDescription = if (on) "Remove from the toolbar" else "Keep in the toolbar" }.clickable { if (on) ts.dk.remove(k) else ts.dk.add(k); ts.change() }, contentAlignment = Alignment.Center) {
                        InkIcon("star", 18.dp, if (on) Color(0xFFFFC53D) else InkMuted, fill = on)
                    }
                    Box(Modifier.size(30.dp, 36.dp).then(if (on) Modifier.pointerInput(k) {
                        detectDragGestures(onDragStart = { dragK = k; dragY = 0f }, onDragEnd = {
                            val step = 46f * d; val to = (idx + Math.round(dragY / step)).coerceIn(0, ts.dk.size - 1)
                            if (to != idx) { ts.dk.removeAt(idx); ts.dk.add(to, k); ts.change() }; dragK = null; dragY = 0f
                        }, onDragCancel = { dragK = null; dragY = 0f }) { ch, amt -> ch.consume(); dragY += amt.y }
                    } else Modifier), contentAlignment = Alignment.Center) { if (on) InkIcon("grip", 18.dp, InkMuted) }
                }
            }
            Text("IN YOUR TOOLBAR", style = ix(11f, FontWeight.SemiBold, color = InkMuted).copy(letterSpacing = 0.88.sp), modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp))
            if (st.isEmpty()) Text("Nothing here yet. Tap a star below.", style = ix(12f, color = InkMuted), modifier = Modifier.padding(8.dp))
            st.forEachIndexed { i, k -> key(k) { Row1(k, true, i) } }
            if (rest.isNotEmpty()) {
                Text("MORE TOOLS", style = ix(11f, FontWeight.SemiBold, color = InkMuted).copy(letterSpacing = 0.88.sp), modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp))
                rest.forEach { k -> key(k) { Row1(k, false, -1) } }
            }
            Text("Tap a star to keep a tool in your toolbar. Drag the dots to put them in your order.", style = ix(12f, color = InkMuted).copy(lineHeight = 17.4.sp), modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp))
        }
    }
}

/** Small pop-outs that open from the strip: pen type, size slider, scribble sensitivity. */
@Composable
private fun Flyout(ts: ToolState, fly: String, x: Float, y: Float, dismiss: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val rev = ts.rev
    val provider = remember(x, y) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize, layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize): androidx.compose.ui.unit.IntOffset =
                androidx.compose.ui.unit.IntOffset((x - popupContentSize.width / 2f).toInt().coerceIn(8, (windowSize.width - popupContentSize.width - 8).coerceAtLeast(8)), y.toInt() + 8)
        }
    }
    androidx.compose.ui.window.Popup(provider, onDismissRequest = dismiss, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
        Column(Modifier.widthIn(min = 150.dp, max = 300.dp).background(IT.dock, RoundedCornerShape(18.dp)).border(1.dp, InkEdge, RoundedCornerShape(18.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (fly) {
                "type" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((k, n, ic) in listOf(Triple("ink", "Ink pen", "inkp"), Triple("brush", "Brush", "brush"), Triple("pl", "Smooth pen", "inkp")))
                        Column(Modifier.clip(RoundedCornerShape(12.dp)).background(if (ts.pt == k) IT.acSoft else IT.line).clickable { ts.pt = k; if (k == "pl" && !ts.plw) { ts.plw = true; val w0 = ToolState.v2w("pen", 20f); ts.pen.w = w0; ts.pen.ps[ts.pen.wi.coerceIn(0, ts.pen.ps.size - 1)] = w0 }; ts.change(); dismiss() }.padding(horizontal = 16.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            InkIcon(ic, 22.dp, if (ts.pt == k) InkAccent else IT.ink); Text(n, style = ix(11.5f, color = IT.ink2))
                        }
                }
                "size" -> {
                    val tool = ts.tool; val cfg = ts.cfg(tool)
                    if (cfg != null) Row(Modifier.width(240.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Size", style = ix(12.5f, color = InkMuted), modifier = Modifier.width(36.dp))
                        InkSlider(ToolState.w2v(tool, cfg.w).toFloat(), { v -> val w = ToolState.v2w(tool, v); cfg.w = w; if (cfg.ps.size > cfg.wi) cfg.ps[cfg.wi] = w; ts.rev++ }, valueRange = 1f..100f, onValueChangeFinished = { ts.change() }, modifier = Modifier.weight(1f))
                        Text(ToolState.w2v(tool, cfg.w).toString(), style = ix(12.5f, family = Plex), modifier = Modifier.padding(start = 6.dp))
                    }
                }
                "scp" -> {
                    val names = listOf("Very low", "Low", "Medium", "High", "Very high")
                    Text("Scribble sensitivity", style = ix(12.5f, FontWeight.SemiBold))
                    Row(Modifier.width(250.dp), verticalAlignment = Alignment.CenterVertically) {
                        InkSlider(ts.scl.toFloat(), { v -> ts.scl = v.toInt().coerceIn(1, 5); ts.rev++ }, valueRange = 1f..5f, steps = 3, onValueChangeFinished = { ts.change() }, modifier = Modifier.weight(1f))
                    }
                    Text(names[(ts.scl - 1).coerceIn(0, 4)], style = ix(12f, family = Plex, color = InkMuted))
                }
            }
        }
    }
}

/** website #selbtn + #selbar + #wpop: a ⋮ button at the selection's top-left; it opens a column of options (colour, edit text,
 *  line width scaling, connector style, arrowheads, link, audio). Width scaling opens a small slider (0.2 to 4). */
@Composable
private fun SelectionMenu(sel: List<JSONObject>, rect: android.graphics.RectF?, view: InkView?, openColour: () -> Unit, onEdit: (JSONObject) -> Unit, onLink: () -> Unit, onAudio: () -> Unit, onSync: () -> Unit, toast: (String) -> Unit, changed: () -> Unit) {
    val r = rect ?: return
    val d = androidx.compose.ui.platform.LocalDensity.current.density
    var open by remember { mutableStateOf(false) }
    var wid by remember { mutableStateOf(false) }
    var wf by remember { mutableStateOf(1f) }
    var shpPick by remember { mutableStateOf(0) } // 1 = outline colour, 2 = inside colour (shapes only)
    var wo by remember { mutableStateOf<List<Pair<JSONObject, Float>>>(emptyList()) }
    val ids = sel.map { it.optString("id") }
    LaunchedEffect(ids) { open = false; if (wid) { wid = false; view?.finishWidth(); changed() } }
    val x = maxOf(4f * d, r.left - 46f * d); val y = maxOf(4f * d, r.top)
    val sh10 = RoundedCornerShape(10.dp); val sh12 = RoundedCornerShape(12.dp)
    if (!wid) Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(x.toInt(), y.toInt()) }.size(36.dp).shadow(10.dp, sh10).background(IT.dock, sh10).border(1.dp, InkEdge, sh10).clip(sh10)
        .semantics { contentDescription = "Selection options" }.clickable { open = !open }, contentAlignment = Alignment.Center) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp), horizontalAlignment = Alignment.CenterHorizontally) { repeat(3) { Box(Modifier.size(4.dp).background(IT.ink, CircleShape)) } }
    }
    if (open && !wid) {
        val a = remember { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(Unit) { a.animateTo(1f, androidx.compose.animation.core.tween(180, easing = androidx.compose.animation.core.CubicBezierEasing(.2f, .8f, .2f, 1f))) }
        val one = sel.singleOrNull(); val t1 = one?.optString("t")
        val canEdit = one != null && (t1 == "tx" || t1 == "st" || t1 == "xl" || t1 == "tb")
        val canWid = sel.any { it.has("w") && it.optString("t") !in setOf("tx", "img", "st", "xl", "tb") }
        val canCn = sel.any { it.optString("t") == "cn" }
        val q = sel.firstOrNull(); val col = q?.let { if (it.optString("t") == "st") it.optString("f") else it.optString("c") }?.ifEmpty { null } ?: "#ffffff"
        Column(Modifier.offset { androidx.compose.ui.unit.IntOffset(x.toInt(), (y + 40f * d).toInt()) }.graphicsLayer { alpha = a.value; translationX = 12f * d * (1f - a.value) }
            .shadow(10.dp, sh12).background(IT.dock, sh12).border(1.dp, InkEdge, sh12).padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            @Composable fun B(desc: String, enabled: Boolean = true, onClick: () -> Unit, content: @Composable () -> Unit) {
                if (enabled) Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).semantics { contentDescription = desc }.clickable { onClick() }, contentAlignment = Alignment.Center) { content() } // only what applies to the selection is shown
            }
            val shp = sel.isNotEmpty() && sel.all { it.optString("t") == "rect" || it.optString("t") == "ell" }
            if (shp) { // shapes: only the two colours, outside and inside
                val fl = q?.optString("fl").orEmpty()
                B("Outline colour", onClick = { view?.beginEditSel(); shpPick = 1; open = false }) { Box(Modifier.size(22.dp).border(3.dp, cc(col), CircleShape)) }
                B("Fill colour", onClick = { view?.beginEditSel(); shpPick = 2; open = false }) { Box(Modifier.size(22.dp).background(if (fl.isEmpty()) Color.Transparent else cc(fl), CircleShape).border(2.dp, Color(0xFF888888), CircleShape)) }
            } else {
            B("Change colour", onClick = { openColour() }) { Box(Modifier.size(22.dp).background(cc(col), CircleShape).border(2.dp, Color(0xFF888888), CircleShape)) }
            B("Edit text", canEdit, { one?.let(onEdit) }) { InkIcon("edit", 22.dp, IT.ink) }
            B("Line width scaling", canWid, { view?.beginEditSel(); wo = sel.filter { it.has("w") && it.optString("t") !in setOf("tx", "img", "tb") }.map { it to it.optDouble("w", 1.0).toFloat() }; wf = 1f; wid = true }) { InkIcon("wid", 22.dp, IT.ink) }
            B("Connector style", canCn, { view?.cycleConnector("style"); changed(); toast("Connector style changed") }) { InkIcon("cnst", 22.dp, IT.ink) }
            B("Arrowheads", canCn, { view?.cycleConnector("ar"); changed() }) { InkIcon("cnar", 22.dp, IT.ink) }
            B("Link", onClick = { onLink() }) { InkIcon("lnk", 22.dp, IT.ink) }
            B("Audio", onClick = { onAudio() }) { InkIcon("mic", 22.dp, IT.ink) }
            B("Play from here", onClick = { onSync() }) { InkIcon("rpl", 22.dp, IT.ink) }
            }
        }
    }
    if (shpPick != 0) {
        val q = sel.firstOrNull(); val ink = q?.optString("c").orEmpty().ifEmpty { "#ffffff" }; val c0 = if (shpPick == 2) q?.optString("fl").orEmpty().ifEmpty { ink } else ink
        InkColourPicker(c0, view?.ts?.pal ?: emptyList(), { c -> if (shpPick == 2) view?.fillSelected(c) else view?.colorSelected(c, false) }) { shpPick = 0; view?.finishWidth(); changed() }
    }
    if (wid) {
        Column(Modifier.offset { androidx.compose.ui.unit.IntOffset((x + 46f * d).toInt(), y.toInt()) }.width(220.dp).shadow(10.dp, sh12).background(IT.dock, sh12).border(1.dp, InkEdge, sh12).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Width scaling", style = ix(12f)); Text(String.format("%.1f", wf), style = ix(12f)) }
            InkSlider(wf, { f -> wf = (Math.round(f / .05f) * .05f).coerceIn(.2f, 4f); view?.scaleWidthSelected(wf, wo) }, valueRange = .2f..4f)
            Box(Modifier.align(Alignment.End).height(30.dp).clip(RoundedCornerShape(50)).background(IT.line).clickable { wid = false; view?.finishWidth(); changed() }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text("Done", style = ix(13f, FontWeight.Medium, color = InkAccent)) }
        }
    }
}

/** website rmSel/sure2: deleting things that carry voice recordings asks twice */
object DelAsk { var n by mutableStateOf(0); var step by mutableStateOf(0); var v: InkView? = null }
fun askDel(v: InkView?) { v ?: return; val n = v.selectedAudio(); if (n > 0) { DelAsk.n = n; DelAsk.step = 1; DelAsk.v = v } else v.deleteSelected() }
@Composable
fun DelAskDialog(changed: () -> Unit) {
    if (DelAsk.step == 0) return
    val n = DelAsk.n; val one = n == 1
    InkDialog({ DelAsk.step = 0 }) {
        Text(if (DelAsk.step == 1) "Delete the audio too?" else "Are you really sure?", style = ix(19f, FontWeight.Bold, Syne))
        Text(if (DelAsk.step == 1) "This has $n voice recording${if (one) "" else "s"}. Deleting it removes ${if (one) "it" else "them"} as well. Do you want to delete the audio?" else "The recording${if (one) "" else "s"} will be gone for good. This cannot be brought back.", style = ix(12.5f, color = InkMuted), modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            InkBtn("No, keep it", onClick = { DelAsk.step = 0 })
            InkBtn(if (DelAsk.step == 1) "Yes, delete" else "Yes, delete for good", onClick = { if (DelAsk.step == 1) DelAsk.step = 2 else { DelAsk.step = 0; DelAsk.v?.deleteSelected(); changed() } }, danger = true)
        }
    }
}

/** website menu(): a title, a list of wide pill buttons, Cancel */
@Composable
fun InkMenuDialog(title: String, items: List<Pair<String, () -> Unit>>, dismiss: () -> Unit) {
    InkDialog(dismiss) {
        Text(title, style = ix(19f, FontWeight.Bold, Syne))
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { (l, f) -> Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(50)).background(InkFill).clickable { dismiss(); f() }.padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) { Text(l, style = ix(14f, FontWeight.Medium)) } }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Cancel", onClick = dismiss) }
    }
}

/** website linkDlg: None / Page link / Web link, a page number or web address, Cancel / OK */
@Composable
fun InkLinkDialog(cur: JSONObject?, pages: Int, onDismiss: () -> Unit, onOk: (JSONObject?) -> Unit) {
    var mode by remember { mutableStateOf(cur?.optString("t")?.ifEmpty { null } ?: "n") }
    var pn by remember { mutableStateOf(if (cur?.optString("t") == "p") cur.optInt("n").toString() else "") }
    var url by remember { mutableStateOf(cur?.optString("u") ?: "") }
    var err by remember { mutableStateOf("") }
    InkDialog(onDismiss) {
        Text("Link", style = ix(19f, FontWeight.Bold, Syne))
        Text("Link a selected thing to another page of this note, or to a website. Later, in Move mode, just tap the thing to follow the link. In Select mode, tap it once to select it, then tap it again.", style = ix(12.5f, color = InkMuted), modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            for ((v, l) in listOf("n" to "None", "p" to "Page link", "w" to "Web link")) Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { mode = v; err = "" }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(18.dp).border(2.dp, if (mode == v) InkAccent else InkMuted, CircleShape), contentAlignment = Alignment.Center) { if (mode == v) Box(Modifier.size(9.dp).background(InkAccent, CircleShape)) }
                Text(l, style = ix(14f))
            }
        }
        @Composable fun Field(label: String, value: String, ph: String, kb: androidx.compose.ui.text.input.KeyboardType, set: (String) -> Unit) {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(label, style = ix(14.5f))
                val sh = RoundedCornerShape(10.dp)
                androidx.compose.foundation.text.BasicTextField(value, { set(it); err = "" }, singleLine = true, textStyle = ix(14.5f), cursorBrush = androidx.compose.ui.graphics.SolidColor(IT.ink),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = kb),
                    modifier = Modifier.weight(1f).height(36.dp).background(IT.soft, sh).border(1.dp, InkEdge, sh),
                    decorationBox = { inner -> Box(Modifier.fillMaxSize().padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) { if (value.isEmpty() && ph.isNotEmpty()) Text(ph, style = ix(14.5f, color = InkMuted)); inner() } })
            }
        }
        if (mode == "p") Field("Page number", pn, "", androidx.compose.ui.text.input.KeyboardType.Number) { pn = it }
        if (mode == "w") Field("Web address", url, "youtube.com", androidx.compose.ui.text.input.KeyboardType.Uri) { url = it }
        if (err.isNotEmpty()) Text(err, style = ix(12.5f, color = T.Danger))
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            InkBtn("Cancel", onClick = onDismiss)
            InkBtn("OK", true, {
                when (mode) {
                    "p" -> { val n = Regex("\\d+").find(pn)?.value?.toIntOrNull(); if (n == null || n < 1 || n > pages) err = "Type a page number from 1 to $pages." else onOk(JSONObject().put("t", "p").put("n", n)) }
                    "w" -> { val u = normUrl(url); if (u == null) err = "That does not look like a web address." else onOk(JSONObject().put("t", "w").put("u", u)) }
                    else -> onOk(null)
                }
            })
        }
    }
}

/** website normUrl: adds https:// when missing; only http(s) addresses with a dot in the host count */
fun normUrl(s0: String): String? {
    var s = s0.trim(); if (s.isEmpty()) return null
    if (!Regex("^[a-z][a-z0-9+.-]*:", RegexOption.IGNORE_CASE).containsMatchIn(s)) s = "https://$s"
    return try { val u = java.net.URI(s); if ((u.scheme == "http" || u.scheme == "https") && (u.host ?: "").contains('.')) u.toString() else null } catch (e: Exception) { null }
}

/** website followLink on a shared note: "Open link?" with the address, Copy link, Cancel, Open */
@Composable
fun InkOpenLinkDialog(url: String, onDismiss: () -> Unit, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    InkDialog(onDismiss) {
        Text("Open link?", style = ix(19f, FontWeight.Bold, Syne))
        Text("This link came from a shared note. You will be directed to:", style = ix(12.5f, color = InkMuted), modifier = Modifier.padding(top = 4.dp))
        Text(url, style = ix(13.5f, family = Plex), modifier = Modifier.padding(vertical = 10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InkBtn("Copy link", onClick = { try { (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("link", url)) } catch (e: Exception) { } })
            Spacer(Modifier.weight(1f))
            InkBtn("Cancel", onClick = onDismiss); InkBtn("Open", true, onOpen)
        }
    }
}

/** website colorDlg: a smooth colour wheel (hue around, strength outward), a brightness bar, a hex box and the 16 preset colours; OK closes. */
@Composable
fun InkColourPicker(init: String, pal: List<String>, apply: (String) -> Unit, done: () -> Unit) {
    fun hex2hsv(h: String): FloatArray { val n = try { android.graphics.Color.parseColor(h) } catch (e: Exception) { -1 }; val o = FloatArray(3); android.graphics.Color.colorToHSV(n, o); return o }
    fun hsvHex(h: Float, s: Float, v: Float): String = String.format("#%06x", android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)) and 0xFFFFFF)
    val st = remember { hex2hsv(init) }
    var h by remember { mutableStateOf(st[0]) }; var s by remember { mutableStateOf(st[1]) }; var v by remember { mutableStateOf(st[2]) }
    var hexTxt by remember { mutableStateOf(hsvHex(st[0], st[1], st[2])) }
    fun upd() { val c = hsvHex(h, s, v); hexTxt = c; apply(c) }
    val d = androidx.compose.ui.platform.LocalDensity.current.density
    val N = (240 * d).toInt()
    val wheel = remember(N) {
        val px = IntArray(N * N); val c0 = N / 2f; val rw = N / 2f - 2 * d; val hsv = FloatArray(3)
        for (y in 0 until N) for (x in 0 until N) {
            val dx = x + .5f - c0; val dy = c0 - y - .5f; val rr = kotlin.math.hypot(dx, dy); val al = (rw - rr + .5f).coerceIn(0f, 1f)
            if (al > 0f) { hsv[0] = ((Math.toDegrees(kotlin.math.atan2(dy, dx).toDouble()) + 360) % 360).toFloat(); hsv[1] = kotlin.math.min(1f, rr / rw); hsv[2] = 1f; px[y * N + x] = android.graphics.Color.HSVToColor((al * 255).toInt(), hsv) }
        }
        android.graphics.Bitmap.createBitmap(px, N, N, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    InkDialog(done) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                fun wp(o: Offset, w: Float) { val c0 = w / 2f; val rw = w / 2f - 2 * d * w / N; val x = o.x - c0; val y = c0 - o.y; h = ((Math.toDegrees(kotlin.math.atan2(y, x).toDouble()) + 360) % 360).toFloat(); s = kotlin.math.min(1f, kotlin.math.hypot(x, y) / rw); if (v < .08f) v = 1f; upd() }
                androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().aspectRatio(1f)
                    .pointerInput(Unit) { awaitEachGesture { val dn = awaitFirstDown(); wp(dn.position, size.width.toFloat()); while (true) { val e = awaitPointerEvent(); val ch = e.changes.firstOrNull() ?: break; if (!ch.pressed) break; ch.consume(); wp(ch.position, size.width.toFloat()) } } }) {
                    val k = size.width / N
                    drawImage(wheel, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()), filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
                    val c0 = size.width / 2f; val rw = c0 - 2 * d * k
                    drawCircle(Color(0x73808080), rw + .5f * k, Offset(c0, c0), style = Stroke(d * k))
                    val a = Math.toRadians(h.toDouble()); val rr = s * rw; val mx = c0 + (kotlin.math.cos(a) * rr).toFloat(); val my = c0 - (kotlin.math.sin(a) * rr).toFloat()
                    drawCircle(Color.Black, 8 * d * k, Offset(mx, my), style = Stroke(2 * d * k)); drawCircle(Color.White, 10 * d * k, Offset(mx, my), style = Stroke(1.6f * d * k))
                }
                fun vp(x: Float, w: Float) { val e = 7 * d; v = ((x - e) / (w - 2 * e)).coerceIn(0f, 1f); upd() }
                androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(22.dp)
                    .pointerInput(Unit) { awaitEachGesture { val dn = awaitFirstDown(); vp(dn.position.x, size.width.toFloat()); while (true) { val e = awaitPointerEvent(); val ch = e.changes.firstOrNull() ?: break; if (!ch.pressed) break; ch.consume(); vp(ch.position.x, size.width.toFloat()) } } }) {
                    val hh = size.height; val top = 2 * d; val bh = hh - 4 * d
                    drawRoundRect(Brush.horizontalGradient(listOf(Color.Black, Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, 1f))))), Offset(0f, top), androidx.compose.ui.geometry.Size(size.width, bh), androidx.compose.ui.geometry.CornerRadius(bh / 2))
                    val tx = 7 * d + v * (size.width - 14 * d); val r = hh / 2 - 1.5f * d
                    drawCircle(Color.White, r, Offset(tx, hh / 2)); drawCircle(Color(0x8C000000), r, Offset(tx, hh / 2), style = Stroke(1.5f * d))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("HEX", style = ix(10.5f, FontWeight.Medium, color = InkMuted).copy(letterSpacing = 0.8.sp))
                    androidx.compose.foundation.text.BasicTextField(hexTxt, { t -> hexTxt = t.take(7); var q = t.trim().removePrefix("#"); if (Regex("^[0-9a-fA-F]{3}$").matches(q)) q = q.map { "$it$it" }.joinToString(""); if (Regex("^[0-9a-fA-F]{6}$").matches(q)) { val o = hex2hsv("#" + q); h = o[0]; s = o[1]; v = o[2]; apply(hsvHex(h, s, v)) } },
                        singleLine = true, textStyle = ix(13f, family = Plex, color = IT.ink), cursorBrush = androidx.compose.ui.graphics.SolidColor(IT.ink),
                        modifier = Modifier.width(110.dp).height(32.dp).background(IT.bg, RoundedCornerShape(8.dp)).border(1.dp, InkEdge, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp),
                        decorationBox = { inner -> Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.CenterStart) { inner() } })
                }
            }
            val cur = hsvHex(h, s, v)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                pal.chunked(4).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { c ->
                    val on = c.equals(cur, true)
                    Box(Modifier.size(34.dp).clickable { val o = hex2hsv(c); h = o[0]; s = o[1]; v = o[2]; upd() }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(30.dp).then(if (on) Modifier.border(4.dp, IT.ac, CircleShape).padding(2.dp).border(2.dp, IT.dlg, CircleShape) else Modifier).background(cc(c), CircleShape))
                    }
                } } }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(Modifier.height(40.dp).clip(RoundedCornerShape(50)).background(IT.ac).clickable { done() }.padding(horizontal = 18.dp), contentAlignment = Alignment.Center) { Text("OK", style = ix(14f, FontWeight.Medium, color = Color(0xFF0B0C11))) }
        }
    }
}

/** small bar while the page writes itself in step with the voice ("Play from here") */
@Composable
fun BoxScope.SyncBar() {
    val sh = RoundedCornerShape(50)
    Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp).fillMaxWidth(.94f).widthIn(max = 380.dp).shadow(10.dp, sh).background(IT.dock, sh).border(1.dp, InkEdge, sh).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(IT.line).semantics { contentDescription = if (SyncPlayer.playing) "Pause" else "Play" }.clickable { SyncPlayer.toggle() }, contentAlignment = Alignment.Center) { InkIcon(if (SyncPlayer.playing) "pause" else "rpl", 20.dp, IT.ink) }
        InkSlider(SyncPlayer.pos, { SyncPlayer.seek(it) }, valueRange = 0f..maxOf(1f, SyncPlayer.dur), modifier = Modifier.weight(1f))
        Text(AudioStore.fmt(SyncPlayer.pos.toInt()), style = ix(12f, family = Plex, color = InkMuted))
        Box(Modifier.size(38.dp).clip(CircleShape).background(IT.line).semantics { contentDescription = "Stop" }.clickable { SyncPlayer.stop() }, contentAlignment = Alignment.Center) { InkIcon("x", 18.dp, IT.ink) }
    }
}

/** Write on lines: the text reached the last ruled line, so the rest goes on the next page (a new one with the same paper and spacing if there is none). Returns the new text box to type in. */
suspend fun flowToNextPage(uid: String, note: JSONObject, src: JSONObject, carry: String, cur: JSONObject?, at: Int, ids: List<String>, flush: suspend () -> Unit, setPage: (List<String>, Int) -> Unit, getView: () -> InkView?): JSONObject? {
    if (cur == null) return null
    flush()
    // the next page if there is one (its text is pushed down as you type), otherwise a new page with the same paper
    val nextId = ids.getOrNull(at + 1); val nxt = nextId?.let { InkRepo.loadPage(uid, it) }
    val target: String; var list = ids
    if (nextId != null && nxt != null && nxt.optDouble("w", 0.0) > 0) target = nextId
    else { target = InkRepo.addPageLike(uid, note, cur, at); list = ids.toMutableList().also { it.add((at + 1).coerceIn(0, it.size), target) } }
    setPage(list, at + 1)
    var w = 0; while (getView()?.page?.optString("id") != target && w < 120) { kotlinx.coroutines.delay(30); w++ }
    kotlinx.coroutines.delay(150)
    val v = getView() ?: return null; val pg = v.page ?: return null
    val g = pg.optInt("sp", 32)
    val o2 = v.mkText(src.optDouble("x").toFloat(), InkDraw.wlTop(pg, g) - g * .5f, if (src.optInt("ln") == 1) 0f else src.optDouble("fw", 0.0).toFloat())
    listOf("c", "s", "b", "i", "u", "al").forEach { k -> if (src.has(k)) o2.put(k, src.get(k)) }
    o2.put("tx", carry); InkDraw.wlFit(o2)
    return o2
}

/** Offline + Sync: the mode button and the Sync button of the toolbar (kept out of NoteEditor, which is already huge) */
@Composable
fun SyncChip(uid: String, note: JSONObject, nid: String, view: InkView?, saved: Boolean, pageIdx: Int, flush: suspend () -> Unit, onMerged: (List<String>) -> Unit, say: (String) -> Unit, curId: () -> String?, ids: List<String> = emptyList()) {
    val scope = rememberCoroutineScope()
    var offOn by remember(nid) { mutableStateOf(InkOff.isOff(nid)) }
    var offBusy by remember { mutableStateOf(false) }
    var offMenu by remember { mutableStateOf(false) }
    val offCnt = remember(offOn, offBusy, saved, pageIdx) { InkOff.count(nid) }
    fun doSync(goOn: Boolean) {
        if (offBusy) return; offBusy = true
        scope.launch {
            try {
                flush()
                val m = InkRepo.offSync(uid, note, goOn)
                if (m == null) say("Could not sync. Your writing is safe on this device.")
                else {
                    for (k in m.keys().asSequence().toList()) note.put(k, m.get(k))
                    onMerged((0 until (m.optJSONArray("pg")?.length() ?: 0)).map { m.optJSONArray("pg")!!.optString(it) })
                    // refresh the page on screen with its own merged copy (matched by its id, never by its place in the list)
                    val vid = view?.page?.optString("id")
                    if (vid != null) { val p = InkRepo.loadPage(uid, vid); if (p != null) view.replaceObjects { p.optJSONArray("o") ?: JSONArray() } }
                    offOn = !goOn; val c = InkOff.lastCf
                    say((if (goOn) "This note is online now." else "Synced.") + (if (c > 0) " $c conflict cop" + (if (c > 1) "ies were" else "y was") + " added after the page" + (if (c > 1) "s." else ".") else ""))
                }
            } catch (e: Exception) { say("Could not sync. Your writing is safe on this device.") } finally { offBusy = false }
        }
    }
    Box {
        Row(Modifier.padding(horizontal = 2.dp).height(34.dp).clip(RoundedCornerShape(17.dp)).border(1.dp, IT.barInk.copy(alpha = .25f), RoundedCornerShape(17.dp)).semantics { contentDescription = "Sync mode: " + (if (offOn) "Offline" else "Online") + ". Tap to change" }.clickable { offMenu = true }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(if (offOn) Color(0xFF8B8F98) else Color(0xFF1EA64A), CircleShape)); Spacer(Modifier.width(6.dp))
            Text(if (offOn) "Offline" else "Online", style = ix(12f, FontWeight.SemiBold, color = IT.barInk))
        }
        androidx.compose.material3.DropdownMenu(offMenu, { offMenu = false }, Modifier.background(IT.dlg)) {
            androidx.compose.material3.DropdownMenuItem(text = { Text("Offline + Sync" + (if (offOn) "  ✓" else ""), style = ix(14f)) }, onClick = { offMenu = false; if (!offOn) scope.launch { try { flush(); InkRepo.offStart(uid, note, ids); offOn = true; say("Offline: your writing stays on this device until you tap Sync.") } catch (e: Exception) { } } })
            androidx.compose.material3.DropdownMenuItem(text = { Text("Online" + (if (!offOn) "  ✓" else ""), style = ix(14f)) }, onClick = { offMenu = false; if (offOn) doSync(true) })
        }
    }
    if (offOn) Box(Modifier.padding(horizontal = 2.dp).height(34.dp).clip(RoundedCornerShape(17.dp)).background(InkAccent).semantics { contentDescription = "Sync this note now" }.clickable(enabled = !offBusy) { doSync(false) }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Text(if (offBusy) "Syncing…" else "Sync" + (if (offCnt > 0) " ($offCnt)" else ""), style = ix(12f, FontWeight.SemiBold, color = Color.White))
    }
}

/** Write on lines: texts pushed off a page continue at the top of the next page (a new page with the same paper if there is none), pushing that page's text down, page after page */
suspend fun carryOn(uid: String, note: JSONObject, cur: JSONObject?, at: Int, ids: List<String>, car0: List<JSONObject>, setIds: (List<String>) -> Unit, onPage: (JSONObject) -> Unit) {
    var src = cur ?: return; var list = ids; var idx = at; var car = car0; var guard = 0
    while (car.isNotEmpty() && guard++ < 30) {
        var q = list.getOrNull(idx + 1)?.let { InkRepo.loadPage(uid, it) }
        if (q == null || q.optDouble("w", 0.0) <= 0) {
            val id = InkRepo.addPageLike(uid, note, src, idx); list = list.toMutableList().also { it.add((idx + 1).coerceIn(0, it.size), id) }; setIds(list)
            q = InkRepo.loadPage(uid, id) ?: return
        }
        val arr = q.optJSONArray("o") ?: JSONArray(); val objs = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.toMutableList()
        val changed = ArrayList<JSONObject>()
        car = InkDraw.wlPlace(q, objs, car, changed)
        q.put("o", JSONArray().also { a -> objs.forEach { a.put(it) } }); InkRepo.putPage(uid, q); onPage(q)
        src = q; idx++
    }
}
