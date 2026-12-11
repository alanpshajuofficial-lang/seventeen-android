package app.seventeen

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** One big thing kept for Ink: a photo on a page, or a voice / replay (website bigFiles()). */
data class BigFile(val key: String, val kind: String, val name: String, val where: String, val size: Long, val pid: String = "", val oid: String = "", val id: String = "")

/** Website storageDlg(): how much is used (writing, photos, audio), the Large files list (largest first or A to Z, view/play, delete),
 *  and the Google Drive section. */
object InkStorage {
    data class Scan(val writing: Long, val photos: Long, val audio: Long, val big: List<BigFile>, val pages: Map<String, JSONObject>)

    suspend fun scan(ctx: Context, uid: String, nodes: List<JSONObject>): Scan = withContext(Dispatchers.IO) {
        val owner = HashMap<String, Pair<String, Int>>()
        for (n in nodes) { val pg = n.optJSONArray("pg") ?: continue; for (i in 0 until pg.length()) owner[pg.optString(i)] = n.optString("name", "Untitled") to i }
        val out = ArrayList<BigFile>(); val where = HashMap<String, String>(); val pages = HashMap<String, JSONObject>()
        var w = 0L; var ph = 0L
        for (d in InkRepo.pagesSnapshot(uid)) {
            val j = d.second; val pg = try { JSONObject(j) } catch (e: Exception) { continue }
            pages[d.first] = pg
            val ow = owner[d.first]; val wh = if (ow != null) ow.first + " · page " + (ow.second + 1) else "a page that no longer exists"
            var pic = 0L
            val o = pg.optJSONArray("o")
            if (o != null) for (k in 0 until o.length()) {
                val x = o.optJSONObject(k) ?: continue
                if (x.optString("t") == "img" && x.optString("d").isNotEmpty()) {
                    val len = x.optString("d").length.toLong(); pic += len
                    out.add(BigFile("i:${d.first}:${x.optString("id")}", "Photo", x.optString("name").ifEmpty { "Photo" }, wh, Math.round(len * .75), pid = d.first, oid = x.optString("id")))
                }
                for (c in InkRepo.auList(x)) if (!where.containsKey(c)) where[c] = wh
            }
            ph += pic; w += j.length - pic
        }
        // voices and replays: the ones on this phone and the ones kept in the account
        val metas = LinkedHashMap<String, JSONObject>()
        for (m in AudioStore.all(ctx)) { val id = m.optString("id"); if (id.isNotEmpty()) metas[id] = m }
        val cloud = AudioCloud.list(uid).toMap()
        for ((id, m) in cloud) if (!id.endsWith(".rp") && !metas.containsKey(id)) metas[id] = m
        var au = 0L
        for ((id, m) in metas) {
            if (id.endsWith(".rp")) continue
            val f = AudioStore.file(ctx, id)
            var sz = if (f.exists()) f.length() else m.optLong("size", 0)
            val rp = m.optBoolean("rp") || AudioStore.hasRp(ctx, id) || cloud.containsKey("$id.rp")
            if (rp) { val rf = AudioStore.rpFile(ctx, id); sz += if (rf.exists()) rf.length() else (cloud["$id.rp"]?.optLong("size", 0) ?: 0L) }
            if (sz <= 0) continue
            au += sz
            val kind = if (rp) "Replay" else if (m.optString("k") == "i") "Photo" else "Voice"
            val wh = where[id] ?: nodes.firstOrNull { it.optString("id") == m.optString("note") }?.optString("name") ?: ""
            out.add(BigFile("a:$id", kind, m.optString("name").ifEmpty { "Voice" }, wh, sz, id = id))
        }
        Scan(w, ph, au, out, pages)
    }

    /** website killClip / photo delete: the thing goes, and every page that pointed at the recording forgets it */
    suspend fun delete(ctx: Context, uid: String, x: BigFile, pages: Map<String, JSONObject>) {
        if (x.pid.isNotEmpty()) {
            val base = pages[x.pid] ?: InkRepo.loadPage(uid, x.pid) ?: return
            InkRepo.commit(uid, x.pid, base, emptyList(), setOf(x.oid))
            return
        }
        AudioSync.kill(ctx, uid, x.id)
        for ((pid, pg) in pages) {
            val o = pg.optJSONArray("o") ?: continue
            val removed = HashSet<String>(); val updated = HashMap<String, JSONObject>()
            for (k in 0 until o.length()) {
                val q = o.optJSONObject(k) ?: continue
                if (q.optString("t") == "vo" && q.optString("rpl") == x.id) { removed.add(q.optString("id")); continue }
                val l = InkRepo.auList(q)
                if (l.contains(x.id)) { val c = JSONObject(q.toString()); InkRepo.setAu(c, l.filter { it != x.id }); updated[q.optString("id")] = c }
            }
            if (removed.isNotEmpty() || updated.isNotEmpty()) try { InkRepo.commit(uid, pid, pg, emptyList(), removed, updated) } catch (e: Exception) { }
        }
    }
}

@Composable
fun InkStorageDialog(uid: String, nodes: List<JSONObject>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var scan by remember { mutableStateOf<InkStorage.Scan?>(null) }
    var rev by remember { mutableStateOf(0) }
    var by by remember { mutableStateOf("size") }
    var view by remember { mutableStateOf<BigFile?>(null) }
    var ask by remember { mutableStateOf<BigFile?>(null) }
    LaunchedEffect(rev) { scan = try { InkStorage.scan(ctx, uid, nodes) } catch (e: Exception) { InkStorage.Scan(0, 0, 0, emptyList(), emptyMap()) } }
    val maxH = (LocalConfiguration.current.screenHeightDp * .34f).dp

    val v = view; val a = ask
    if (v != null) {
        InkDialog({ ClipPlayer.stop(); view = null }) {
            Text(v.name, style = ix(19f, FontWeight.Bold, Syne))
            Text(v.kind + (if (v.where.isNotEmpty()) " · " + v.where else "") + " · " + InkRepo.bytes(v.size), style = ix(12.5f, color = InkMuted), modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            if (v.pid.isNotEmpty()) {
                val bm = remember(v.key) {
                    val o = scan?.pages?.get(v.pid)?.optJSONArray("o")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.firstOrNull { it.optString("id") == v.oid } }
                    try { val d = o?.optString("d") ?: ""; val b = android.util.Base64.decode(d.substringAfter(","), 0); android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() } catch (e: Exception) { null }
                }
                if (bm != null) Image(bm, "Photo", Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Fit)
                else Text("This photo could not be loaded.", style = ix(12.5f, color = InkMuted))
            } else {
                var miss by remember { mutableStateOf(false) }
                LaunchedEffect(v.key) { val ok = AudioCloud.ensure(ctx, uid, v.id); if (ok) ClipPlayer.start(ctx, "big:" + v.id, listOf(v.id)) { miss = true } else miss = true }
                if (miss) Text("This recording could not be loaded. It may still be downloading.", style = ix(12.5f, color = InkMuted))
                else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    InkBtn(if (ClipPlayer.playing) "Pause" else "Play", onClick = { ClipPlayer.toggle() })
                    Text(AudioStore.fmt(ClipPlayer.pos) + " / " + AudioStore.fmt(ClipPlayer.dur), style = ix(12.5f, family = Plex, color = InkMuted))
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Back", true, { ClipPlayer.stop(); view = null }) }
        }
        return
    }
    if (a != null) {
        InkDialog({ ask = null }) {
            Text(when (a.kind) { "Photo" -> "Delete this photo?"; "Replay" -> "Delete this replay and its voice?"; else -> "Delete this recording?" }, style = ix(19f, FontWeight.Bold, Syne))
            Text((if (a.where.isNotEmpty()) "It is removed from ${a.where} as well. " else "") + "This frees ${InkRepo.bytes(a.size)} and cannot be brought back.", style = ix(12.5f, color = InkMuted), modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                InkBtn("Cancel", onClick = { ask = null })
                InkBtn("Delete", onClick = { val p = scan?.pages ?: emptyMap(); ask = null; scope.launch { try { InkStorage.delete(ctx, uid, a, p) } catch (e: Exception) { }; rev++ } }, danger = true)
            }
        }
        return
    }

    InkDialog(onDismiss) {
        Text("Storage", style = ix(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(8.dp))
        val u = scan
        val tot = if (u == null) 0L else u.writing + u.photos + u.audio
        Text(if (u == null) "Counting…" else InkRepo.bytes(tot), style = ix(28f, FontWeight.Bold, Syne))
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(IT.ctl)) { Box(Modifier.fillMaxWidth(if (u == null) 0f else (tot / 1.0e9).toFloat().coerceIn(0.01f, 1f)).fillMaxHeight().background(InkAccent)) }
        Spacer(Modifier.height(10.dp))
        for ((l, n) in listOf("Writing and drawing" to (u?.writing ?: 0L), "Photos" to (u?.photos ?: 0L), "Audio and files" to (u?.audio ?: 0L)))
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) { Text(l, style = ix(13.5f, color = IT.ink2), modifier = Modifier.weight(1f)); Text(InkRepo.bytes(n), style = ix(13.5f, family = Plex, color = IT.ink2)) }

        // Large files
        Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(1.dp).background(InkEdge))
        Text("Large files", style = ix(15f, FontWeight.SemiBold), modifier = Modifier.padding(top = 12.dp))
        Text("Your biggest photos, voices and replays. Delete what you do not need to free space.", style = ix(12.5f, color = InkMuted), modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((k, l) in listOf("size" to "Largest first", "name" to "Name A to Z")) {
                val on = by == k
                Box(Modifier.height(34.dp).clip(RoundedCornerShape(50)).background(if (on) IT.acSoft else InkFill).clickable { by = k }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text(l, style = ix(13f, FontWeight.Medium, color = if (on) InkAccent else IT.ink)) }
            }
        }
        Column(Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(max = maxH).verticalScroll(rememberScrollState())) {
            if (u == null) Text("Looking…", style = ix(12.5f, color = InkMuted))
            else {
                val ls = u.big.sortedWith(if (by == "size") compareByDescending { it.size } else compareBy<BigFile, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenByDescending { it.size })
                if (ls.isEmpty()) Text("No photos, voices or replays are stored.", style = ix(12.5f, color = InkMuted))
                for (x in ls.take(200)) Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(x.name, style = ix(13.5f, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(x.kind + (if (x.where.isNotEmpty()) " · " + x.where else ""), style = ix(11.5f, color = InkMuted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(InkRepo.bytes(x.size), style = ix(12f, family = Plex, color = IT.ink2))
                    Box(Modifier.height(32.dp).clip(RoundedCornerShape(50)).background(InkFill).clickable { view = x }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Text(if (x.kind == "Photo") "View" else "Play", style = ix(12.5f, FontWeight.Medium)) }
                    Box(Modifier.height(32.dp).clip(RoundedCornerShape(50)).background(InkFill).clickable { ask = x }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Text("Delete", style = ix(12.5f, FontWeight.Medium, color = T.Danger)) }
                }
            }
        }

        // Google Drive
        Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(1.dp).background(InkEdge))
        Text("Google Drive", style = ix(15f, FontWeight.SemiBold), modifier = Modifier.padding(top = 12.dp))
        Text("Drive backup is on the website for now. Your notes are already saved in your Seventeen account and show up on every device you sign in on.", style = ix(12.5f, color = InkMuted), modifier = Modifier.padding(top = 2.dp))

        Spacer(Modifier.height(14.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Done", true, onDismiss) }
    }
}
