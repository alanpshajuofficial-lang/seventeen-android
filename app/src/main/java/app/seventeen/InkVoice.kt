package app.seventeen

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun VB(icon: String, desc: String, size: androidx.compose.ui.unit.Dp = 34.dp, bg: Color = IT.line, tint: Color = IT.ink, enabled: Boolean = true, onClick: () -> Unit) {
    // in the lists and windows the website uses a rounded pill (36 tall, 14 px icon); the recording bar keeps round buttons
    val pill = size.value >= 36f
    val shape = if (pill) RoundedCornerShape(50) else CircleShape
    val dng = bg == VDanger
    Box((if (pill) Modifier.height(36.dp).widthIn(min = 46.dp) else Modifier.size(size)).clip(shape).background(bg).semantics { contentDescription = desc }.clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        InkIcon(icon, if (pill) 14.dp else size * 0.5f, if (dng) Color.White else if (enabled) tint else Color(0x44FFFFFF))
    }
}
val VDanger = Color(0xFFD92D20)

/** The bar that shows while something is recording: pause or stop it from anywhere in the note. */
@Composable
fun RecBar(modifier: Modifier = Modifier, onOpen: () -> Unit) {
    if (Rec.st == "idle") return
    @Suppress("UNUSED_VARIABLE") val tk = Rec.tick
    val ctx = LocalContext.current
    val paused = Rec.st == "pause"
    Row(modifier.background(IT.dock, RoundedCornerShape(50)).border(1.dp, if (paused) Color(0x66FFD23F) else Color(0x88FF4D4F), RoundedCornerShape(50)).padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(if (paused) Color(0xFFFFD23F) else Color(0xFFFF4D4F)))
        Text(if (paused) "Paused" else if (Rec.target?.rp == true) "Recording replay" else "Recording", style = ix(13f, FontWeight.SemiBold), modifier = Modifier.clickable { onOpen() })
        Text(AudioStore.fmt((Rec.elapsed() / 1000).toInt()), style = ix(13f, FontWeight.Bold, Plex))
        VB(if (paused) "play" else "pause", if (paused) "Resume recording" else "Pause recording", 34.dp) { Rec.pause() }
        VB("stop", "Stop and save", 34.dp, Color(0x33FF4D4F)) { Rec.stop(ctx) }
        if (Rec.target?.rp != true) Text("Studio", style = ix(12.5f, FontWeight.SemiBold, color = IT.ink.copy(alpha = .65f)), modifier = Modifier.clip(RoundedCornerShape(50)).semantics { contentDescription = "Open the Studio" }.clickable { onOpen() }.padding(horizontal = 10.dp, vertical = 8.dp))
    }
}

/** The small player that appears while a voice button is playing. */
/** website #apl: a small pill next to the thing that is playing (under a voice marker, below the badge of anything else), following
 *  zoom and scroll: sound bars (open the voice recorder), play/pause, stop, speed, and "1/2" when there are several recordings. */
@Composable
fun AudioPlayerAt(view: InkView?, onOpen: () -> Unit) {
    if (ClipPlayer.owner.isEmpty() || view == null) return
    val ctx = LocalContext.current
    val d = androidx.compose.ui.platform.LocalDensity.current.density
    var anc by remember { mutableStateOf<FloatArray?>(null) }
    var sz by remember { mutableStateOf(androidx.compose.ui.unit.IntSize(150, 36)) }
    LaunchedEffect(ClipPlayer.owner) { while (true) { androidx.compose.runtime.withFrameNanos { }; anc = view.aplAnchor(ClipPlayer.owner) } }
    val a = anc ?: return
    val W = view.width.toFloat(); val H = view.height.toFloat()
    val w = if (sz.width > 0) sz.width.toFloat() else 150 * d; val h = if (sz.height > 0) sz.height.toFloat() else 36 * d
    val left = maxOf(6 * d, minOf(W - w - 6 * d, a[0] - w + 22 * d)); val top = maxOf(6 * d, minOf(H - h - 6 * d, a[1] + (if (a[2] > 0f) 8 else 18) * d))
    val ap = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(ClipPlayer.owner) { ap.snapTo(0f); ap.animateTo(1f, androidx.compose.animation.core.tween(180, easing = androidx.compose.animation.core.CubicBezierEasing(.2f, .8f, .2f, 1f))) }
    Row(Modifier.offset { androidx.compose.ui.unit.IntOffset(left.toInt(), top.toInt()) }.onSizeChanged { sz = it }
        .graphicsLayer { alpha = ap.value; val s = .94f + .06f * ap.value; scaleX = s; scaleY = s }
        .shadow(12.dp, RoundedCornerShape(50)).height(36.dp).background(IT.dock, RoundedCornerShape(50)).border(1.dp, InkEdge, RoundedCornerShape(50))
        .padding(start = 3.dp, end = 5.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        Row(Modifier.size(34.dp, 30.dp).clip(RoundedCornerShape(50)).background(IT.acSoft).semantics { contentDescription = "Open the voice recorder" }.clickable { onOpen() },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.5.dp, Alignment.CenterHorizontally)) {
            repeat(5) { Box(Modifier.size(2.5.dp, 10.dp).background(IT.ac, RoundedCornerShape(2.dp))) }
        }
        Box(Modifier.size(30.dp).clip(CircleShape).semantics { contentDescription = if (ClipPlayer.playing) "Pause" else "Play" }.clickable { ClipPlayer.toggle() }, contentAlignment = Alignment.Center) { InkIcon(if (ClipPlayer.playing) "pause" else "play", 15.dp, IT.ink) }
        Box(Modifier.size(30.dp).clip(CircleShape).semantics { contentDescription = "Stop" }.clickable { ClipPlayer.stop() }, contentAlignment = Alignment.Center) { InkIcon("stop", 13.dp, IT.ink) }
        val sp = ClipPlayer.spd
        Box(Modifier.height(30.dp).widthIn(min = 36.dp).clip(RoundedCornerShape(50)).semantics { contentDescription = "Speed $sp x, tap to change" }.clickable { ClipPlayer.cycleSpeed(ctx) }.padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
            Text((if (sp % 1f == 0f) sp.toInt().toString() else sp.toString()) + "×", style = ix(11f, FontWeight.SemiBold, Plex, InkMuted))
        }
        if (ClipPlayer.total > 1) Text("${ClipPlayer.idx + 1}/${ClipPlayer.total}", style = ix(10.5f, FontWeight.Medium, Plex, InkMuted), modifier = Modifier.padding(start = 2.dp, end = 6.dp))
    }
}

@Composable
fun AudioChip(modifier: Modifier = Modifier, onOpen: () -> Unit) {
    if (ClipPlayer.owner.isEmpty()) return
    val ctx = LocalContext.current
    Row(modifier.background(IT.dock, RoundedCornerShape(50)).border(1.dp, InkEdge, RoundedCornerShape(50)).padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(34.dp).clip(CircleShape).semantics { contentDescription = "Open the voice recorder" }.clickable { onOpen() }, contentAlignment = Alignment.Center) { InkIcon("mic", 18.dp, if (ClipPlayer.playing) InkAccent else IT.ink) }
        VB(if (ClipPlayer.playing) "pause" else "play", if (ClipPlayer.playing) "Pause" else "Play", 34.dp) { ClipPlayer.toggle() }
        VB("stop", "Stop", 34.dp) { ClipPlayer.stop() }
        val sp = ClipPlayer.spd
        Box(Modifier.height(34.dp).clip(RoundedCornerShape(50)).background(IT.line).semantics { contentDescription = "Speed $sp times, tap to change" }.clickable { ClipPlayer.cycleSpeed(ctx) }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Text((if (sp % 1f == 0f) sp.toInt().toString() else sp.toString()) + "×", style = ix(13f, FontWeight.SemiBold, Plex)) }
        if (ClipPlayer.total > 1) Text("${ClipPlayer.idx + 1}/${ClipPlayer.total}", style = ix(12f, color = InkMuted), modifier = Modifier.padding(end = 6.dp))
    }
}

private fun cleanName(s: String) = s.take(60)

@Composable
private fun NameField(value: String, desc: String, onCommit: (String) -> Unit, modifier: Modifier = Modifier) {
    var t by remember(value) { mutableStateOf(value) }
    BasicTextField(t, { t = it.take(60); onCommit(t) }, textStyle = ix(14f), singleLine = true, cursorBrush = SolidColor(IT.ink),
        modifier = modifier.semantics { contentDescription = desc }.background(IT.line, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 9.dp))
}

/** Voice recorder for one voice button on the page. */
@Composable
fun VoiceDialog(uid: String, marker: JSONObject, noteId: String, pageId: String, askMic: (RecTarget) -> Unit, onChanged: (JSONObject) -> Unit, onDismiss: () -> Unit, targets: List<JSONObject> = listOf(marker), toast: (String) -> Unit) {
    val isM = marker.optString("t") == "vo"
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var rev by remember { mutableStateOf(0) }
    var mname by remember { mutableStateOf(marker.optString("name")) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            var n = 0
            for (u in uris) {
                try {
                    val r = withContext(Dispatchers.IO) { importAudio(ctx, u, noteId) }
                    if (r == null) { toast("That file is not audio, or it is over 40 MB."); continue }
                    targets.forEach { o -> InkRepo.setAu(o, InkRepo.auList(o) + r) }; n++
                    AudioSync.upload(ctx, uid, r)
                } catch (e: Exception) { toast("Could not import that file.") }
            }
            if (n > 0) { targets.forEach { onChanged(it) }; rev++; toast("Imported $n audio file" + if (n > 1) "s" else "") }
        }
    }
    LaunchedEffect(Rec.st) { rev++ }
    InkDialog({ onDismiss() }) {
        Column(Modifier.heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.78f).dp).verticalScroll(rememberScrollState())) {
            Text("Voice recorder", style = ix(20f, FontWeight.Bold, Syne))
            Spacer(Modifier.height(4.dp)); Text(if (isM) "Recordings on this voice marker." else "Recordings for the selected things.", style = ix(12.5f, color = InkMuted))
            if (isM) {
                Spacer(Modifier.height(10.dp))
                Text("Name", style = ix(12f, color = InkMuted)); Spacer(Modifier.height(4.dp))
                NameField(mname, "Marker name", { mname = it; marker.put("name", it); onChanged(marker) }, Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(12.dp))
            val ids = remember(rev) { InkRepo.auList(marker) }
            if (ids.isEmpty()) Text("No recordings yet. Press Record to add one.", style = ix(13f, color = InkMuted))
            for (id in ids) key(id) {
                val m = remember(rev, id) { AudioStore.meta(ctx, id) }
                var missing by remember(id) { mutableStateOf(!AudioStore.has(ctx, id)) }
                LaunchedEffect(id) { if (missing) { missing = !withContext(Dispatchers.IO) { AudioCloud.ensure(ctx, uid, id) }; rev++ } }
                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val playingThis = ClipPlayer.owner == id
                        VB(if (playingThis && ClipPlayer.playing) "pause" else "play", "Play", 36.dp, enabled = !missing) { if (playingThis) ClipPlayer.toggle() else ClipPlayer.start(ctx, id, listOf(id)) { toast("That recording is not on this phone yet.") } }
                        NameField(m?.optString("name") ?: "Voice", "Recording name", { AudioSync.rename(ctx, uid, id, cleanName(it).ifEmpty { "Voice" }) }, Modifier.weight(1f))
                        VB("trash", "Delete recording", 36.dp, VDanger) {
                            targets.forEach { o -> InkRepo.setAu(o, InkRepo.auList(o).filter { it != id }); onChanged(o) }; if (ClipPlayer.owner == id) ClipPlayer.stop(); AudioSync.kill(ctx, uid, id); rev++
                        }
                    }
                    Text(if (missing) "Fetching from your account…" else (m?.optInt("dur", 0)?.takeIf { it > 0 }?.let { AudioStore.fmt(it) + " · " } ?: "") + AudioStore.mb(AudioStore.file(ctx, id).length()), style = ix(11.5f, color = InkMuted), modifier = Modifier.padding(start = 42.dp, top = 2.dp))
                    if (ClipPlayer.owner == id) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            InkSlider(ClipPlayer.pos.toFloat(), { ClipPlayer.seek(it.toInt()) }, valueRange = 0f..maxOf(1, ClipPlayer.dur).toFloat(), modifier = Modifier.weight(1f))
                            Text(AudioStore.fmt(ClipPlayer.pos) + " / " + AudioStore.fmt(ClipPlayer.dur), style = ix(11.5f, family = Plex, color = InkMuted))
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp)); Box(Modifier.fillMaxWidth().height(1.dp).background(IT.line)); Spacer(Modifier.height(10.dp))
            val q = InkSet.audioQ(ctx)
            Text("Saved as AAC (.m4a) · " + (when (q) { "h" -> "High"; "l" -> "Low"; else -> "Medium" }) + " quality, about " + (when (q) { "h" -> "0.9"; "l" -> "0.2"; else -> "0.5" }) + " MB per minute. You can change this in Settings.", style = ix(12f, color = InkMuted))
            Spacer(Modifier.height(10.dp))
            val rec = Rec.st != "idle"
            @Suppress("UNUSED_VARIABLE") val tk = Rec.tick
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(AudioStore.fmt((Rec.elapsed() / 1000).toInt()), style = ix(26f, FontWeight.Bold, Plex), color = if (Rec.st == "rec") Color(0xFFFF4D4F) else IT.ink)
                Spacer(Modifier.weight(1f))
                if (rec) { InkBtn(if (Rec.st == "pause") "Resume" else "Pause", false, { Rec.pause() }); Spacer(Modifier.width(8.dp)) }
                // website #abtn (.pill): dot icon + " Record" in red when idle, stop icon + " Stop and save" while recording (no text bullet, which some fonts draw oddly)
                Row(Modifier.height(40.dp).clip(RoundedCornerShape(50)).background(InkFill).clickable { if (rec) Rec.stop(ctx) else askMic(RecTarget(uid, pageId, noteId, false, "Voice " + (ids.size + 1), targets.map { it.optString("id") })) }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (rec) InkIcon("stop", 16.dp, IT.ink) else Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFE5484D))) }
                    Text(if (rec) "Stop and save" else "Record", style = ix(14f, FontWeight.Medium, color = if (rec) IT.ink else Color(0xFFE5484D)))
                }
            }
            if (rec) { Spacer(Modifier.height(6.dp)); Text("You can close this window. The recording keeps going in the bar at the top, where you can pause or stop it.", style = ix(12f, color = InkMuted)) }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                InkBtn("Import audio…", false, { picker.launch("audio/*") })
                Spacer(Modifier.weight(1f))
                InkBtn(if (rec) "Keep recording in the background" else "Done", true, { onDismiss() })
            }
        }
    }
}

internal fun importAudio(ctx: android.content.Context, uri: android.net.Uri, noteId: String): String? {
    val cr = ctx.contentResolver
    val mime = cr.getType(uri) ?: ""
    var name = "Audio"; var size = 0L
    cr.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) { val ni = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME); val si = c.getColumnIndex(android.provider.OpenableColumns.SIZE); if (ni >= 0) name = c.getString(ni) ?: name; if (si >= 0) size = c.getLong(si) } }
    val okExt = Regex(".*\\.(mp3|m4a|wav|ogg|opus|aac|webm|flac)$", RegexOption.IGNORE_CASE).matches(name)
    if (!mime.startsWith("audio/") && !okExt) return null
    if (size > 40_000_000) return null
    val id = InkRepo.newId() + InkRepo.newId().take(4)
    val f = AudioStore.file(ctx, id)
    cr.openInputStream(uri)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } } ?: return null
    var dur = 0
    try { val r = android.media.MediaMetadataRetriever(); r.setDataSource(f.absolutePath); dur = ((r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000).toInt(); r.release() } catch (e: Exception) { }
    AudioStore.saveMeta(ctx, id, JSONObject().put("mime", if (mime.isNotEmpty()) mime else "audio/mpeg").put("dur", dur).put("ts", System.currentTimeMillis()).put("k", "a").put("note", noteId).put("size", f.length()).put("name", name.substringBeforeLast('.').take(60)))
    return id
}

/** Every recording and replay in your account, in two tabs, like the website. */
@Composable
fun AllVoicesDialog(uid: String, onOpenNote: (JSONObject, String?) -> Unit, onKilled: (String) -> Unit, onDismiss: () -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var rev by remember { mutableStateOf(0) }
    var tab by remember { mutableStateOf(ctx.getSharedPreferences("inkset", 0).getString("vtab", "v") ?: "v") }
    var loading by remember { mutableStateOf(true) }
    var clips by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var rps by remember { mutableStateOf<Set<String>>(emptySet()) }
    var notes by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var del by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(rev) {
        withContext(Dispatchers.IO) {
            val m = LinkedHashMap<String, JSONObject>(); val rp = HashSet<String>()
            AudioStore.all(ctx).forEach { m[it.optString("id")] = it; if (AudioStore.hasRp(ctx, it.optString("id"))) rp.add(it.optString("id")) }
            try { notes = InkRepo.listNodes(uid) } catch (e: Exception) { }
            for ((id, j) in AudioCloud.list(uid)) { if (id.endsWith(".rp")) rp.add(id.removeSuffix(".rp")) else if (j.optString("k") == "a" && !m.containsKey(id)) m[id] = JSONObject(j.toString()).put("id", id).put("cloud", true) }
            clips = m.values.sortedByDescending { it.optLong("ts") }; rps = rp
        }
        loading = false
    }
    InkDialog({ onDismiss() }) {
        Column(Modifier.heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.78f).dp)) {
            Text("Voices and replays", style = ix(20f, FontWeight.Bold, Syne)); Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((k, t) in listOf("v" to "Voices (${clips.size})", "r" to "Replays (${clips.count { rps.contains(it.optString("id")) }})")) {
                    Box(Modifier.clip(RoundedCornerShape(50)).background(if (tab == k) IT.acSoft else IT.line).border(1.dp, if (tab == k) InkAccent else InkEdge, RoundedCornerShape(50)).clickable { tab = k; ctx.getSharedPreferences("inkset", 0).edit().putString("vtab", k).apply() }.padding(horizontal = 14.dp, vertical = 8.dp)) { Text(t, style = ix(13f, FontWeight.SemiBold)) }
                }
            }
            Spacer(Modifier.height(8.dp))
            val shown = if (tab == "r") clips.filter { rps.contains(it.optString("id")) } else clips
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (loading) Text("Looking…", style = ix(13f, color = InkMuted))
                else if (shown.isEmpty()) Text(if (tab == "r") "No replays yet. A replay is your voice plus your movements. Start one from the replay button at the top of a note." else "No voice recordings yet.", style = ix(13f, color = InkMuted))
                for (c in shown) key(c.optString("id")) {
                    val id = c.optString("id"); val n = notes.firstOrNull { it.optString("id") == c.optString("note") }
                    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (tab == "r") VB("rpl", "Play replay", 36.dp, enabled = n != null) { n?.let { onOpenNote(it, id) } }
                            else { val pl = ClipPlayer.owner == id
                                VB(if (pl && ClipPlayer.playing) "pause" else "play", "Play", 36.dp) {
                                    if (pl) ClipPlayer.toggle() else scope.launch {
                                        val ok = withContext(Dispatchers.IO) { AudioCloud.ensure(ctx, uid, id) }
                                        if (ok) ClipPlayer.start(ctx, id, listOf(id)) { } else toast("That recording is not available.")
                                    }
                                }
                            }
                            NameField(c.optString("name", "Voice"), if (tab == "r") "Replay name" else "Recording name", { AudioSync.rename(ctx, uid, id, cleanName(it).ifEmpty { "Voice" }) }, Modifier.weight(1f))
                            if (n != null) VB("next", "Open note", 36.dp) { onOpenNote(n, null) }
                            VB("trash", "Delete", 36.dp, VDanger) { del = id }
                        }
                        Text((if (tab == "v" && rps.contains(id)) "Replay voice · " else "") + (n?.optString("name")?.let { "$it · " } ?: "") + (c.optInt("dur").takeIf { it > 0 }?.let { AudioStore.fmt(it) + " · " } ?: "") + (c.optLong("size").takeIf { it > 0 }?.let { AudioStore.mb(it) } ?: ""), style = ix(11.5f, color = InkMuted), modifier = Modifier.padding(start = 42.dp, top = 2.dp))
                    }
                }
            }
            if (ClipPlayer.owner.isNotEmpty() && tab == "v") Row(verticalAlignment = Alignment.CenterVertically) {
                InkSlider(ClipPlayer.pos.toFloat(), { ClipPlayer.seek(it.toInt()) }, valueRange = 0f..maxOf(1, ClipPlayer.dur).toFloat(), modifier = Modifier.weight(1f))
                Text(AudioStore.fmt(ClipPlayer.pos) + " / " + AudioStore.fmt(ClipPlayer.dur), style = ix(11.5f, family = Plex, color = InkMuted))
            }
            Spacer(Modifier.height(8.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Close", true, { if (ClipPlayer.owner.isNotEmpty()) ClipPlayer.stop(); onDismiss() }) }
        }
    }
    del?.let { id ->
        ConfirmDialog(if (rps.contains(id)) "Delete this replay and its voice?" else "Delete this recording?", "It is removed from its page as well. This cannot be brought back.", "Delete", "Cancel",
            { if (ClipPlayer.owner == id) ClipPlayer.stop(); AudioSync.kill(ctx, uid, id); onKilled(id); del = null; scope.launch { kotlinx.coroutines.delay(600); rev++ } }, { del = null })
    }
}
