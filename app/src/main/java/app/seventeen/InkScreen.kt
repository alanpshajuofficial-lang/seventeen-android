package app.seventeen

import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInteropFilter
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.lazy.grid.GridCells
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.firebase.firestore.DocumentChange
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val InkPanel: Color get() = IT.dlg
val InkFill: Color get() = IT.ctl
val InkEdge: Color get() = IT.line
val InkAccent: Color get() = IT.ac
val InkMuted: Color get() = IT.mut

/** The little settings the website keeps for Ink. Anything that limits storage is OFF by default: notes live on this device and your account. */
object InkSet {
    private fun p(c: android.content.Context) = c.getSharedPreferences("inkset", android.content.Context.MODE_PRIVATE)
    fun theme(c: android.content.Context) = p(c).getString("theme", "seventeen") ?: "seventeen"
    fun setTheme(c: android.content.Context, v: String) = p(c).edit().putString("theme", v).apply()
    fun pause(c: android.content.Context) = p(c).getBoolean("pause", false)
    fun setPause(c: android.content.Context, v: Boolean) = p(c).edit().putBoolean("pause", v).apply()
    /** photo quality in percent; 100 = untouched */
    fun quality(c: android.content.Context) = p(c).getInt("iq", 100)
    fun setQuality(c: android.content.Context, v: Int) = p(c).edit().putInt("iq", v).apply()
    /** longest side in px; 0 = original size */
    fun maxSide(c: android.content.Context) = p(c).getInt("im", 0)
    fun setMaxSide(c: android.content.Context, v: Int) = p(c).edit().putInt("im", v).apply()
    /** read my handwriting: makes handwriting searchable and lets Write to text work (off until turned on) */
    fun hw(c: android.content.Context) = p(c).getBoolean("hw", false)
    fun setHw(c: android.content.Context, v: Boolean) = p(c).edit().putBoolean("hw", v).apply()
    /** "mouse wheel scrolls inside the sheet" button of tables (website default: off) */
    fun xws(c: android.content.Context) = p(c).getBoolean("xws", false)
    fun setXws(c: android.content.Context, v: Boolean) = p(c).edit().putBoolean("xws", v).apply()
    /** voice recording quality: h, m or l (same names as the website) */
    fun audioQ(c: android.content.Context) = p(c).getString("aq", "m") ?: "m"
    fun setAudioQ(c: android.content.Context, v: String) = p(c).edit().putString("aq", v).apply()
    /** paper edges for new notebooks: 1 = fill the screen, 0 = show page edges (website default) */
    fun fill(c: android.content.Context) = p(c).getInt("fl", 0)
    fun setFill(c: android.content.Context, v: Int) = p(c).edit().putInt("fl", v).apply()
    /** scrolling for new notebooks: p, v or h (website default v) */
    fun scroll(c: android.content.Context) = p(c).getString("sc", "v") ?: "v"
    fun setScroll(c: android.content.Context, v: String) = p(c).edit().putString("sc", v).apply()
    fun ask(c: android.content.Context) = p(c).getBoolean("ask", false)
    fun setAsk(c: android.content.Context, v: Boolean) = p(c).edit().putBoolean("ask", v).apply()
}

@Composable
fun InkIcon(name: String, size: Dp = 20.dp, color: Color = IT.ink2, fill: Boolean = false, width: Float = 1.7f, modifier: Modifier = Modifier) {
    Ico(InkIc.all[name] ?: "", size, color, width, fill, modifier)
}

@Composable
fun InkDialog(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.systemBarsPadding().imePadding().padding(16.dp).widthIn(max = 460.dp).fillMaxWidth().background(InkPanel, RoundedCornerShape(26.dp)).border(1.dp, InkEdge, RoundedCornerShape(26.dp)).verticalScroll(rememberScrollState()).padding(20.dp), content = content)
    }
}

@Composable
fun InkBtn(text: String, primary: Boolean = false, onClick: () -> Unit, modifier: Modifier = Modifier, danger: Boolean = false) {
    Box(modifier.height(40.dp).clip(RoundedCornerShape(50)).background(if (primary) IT.priBg else InkFill).clickable(onClick = onClick).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
        Text(text, style = ix(14f, FontWeight.Medium, color = if (primary) IT.priInk else if (danger) T.Danger else IT.ink))
    }
}

@Composable
fun InkAsk(title: String, initial: String, ok: String, onDismiss: () -> Unit, colour: String? = null, onOk: (String, String) -> Unit) {
    // website ask(): <h2>, a "Name" row with the field on the right, a "Colour" row for folders, then Cancel / OK
    var v by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(initial, androidx.compose.ui.text.TextRange(0, initial.length))) }
    var sc by remember { mutableStateOf(colour ?: "") }
    var pick by remember { mutableStateOf(false) }
    var need by remember { mutableStateOf(false) }
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(120); try { fr.requestFocus() } catch (e: Exception) { } }
    InkDialog(onDismiss) {
        Text(title, style = ix(19f, FontWeight.Bold, Syne))
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Name", style = ix(14.5f))
            val sh = RoundedCornerShape(10.dp)
            val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val foc by src.collectIsFocusedAsState()
            androidx.compose.foundation.text.BasicTextField(v, { v = it; need = false }, singleLine = true, interactionSource = src, textStyle = ix(14.5f), cursorBrush = androidx.compose.ui.graphics.SolidColor(IT.ink),
                modifier = Modifier.weight(1f).widthIn(max = 220.dp).height(36.dp).focusRequester(fr).background(IT.soft, sh).border(if (foc || need) 2.dp else 1.dp, if (need) T.Danger else if (foc) InkAccent else InkEdge, sh),
                decorationBox = { inner -> Box(Modifier.fillMaxSize().padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) { inner() } })
        }
        if (need) Text("Please fill out this field.", style = ix(12.5f, color = T.Danger), modifier = Modifier.align(Alignment.End))
        if (colour != null) Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Colour", style = ix(14.5f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                InkRepo.PAS.forEach { c ->
                    val on = sc.equals(c, true)
                    Box(Modifier.size(24.dp).then(if (on) Modifier.border(2.dp, InkAccent, CircleShape).padding(3.dp) else Modifier).background(Color(android.graphics.Color.parseColor(c)), CircleShape).border(1.dp, Color(0x80808080), CircleShape).clip(CircleShape).clickable { sc = c })
                }
                val custom = sc.isNotEmpty() && InkRepo.PAS.none { it.equals(sc, true) }
                Box(Modifier.size(24.dp).then(if (custom) Modifier.border(2.dp, InkAccent, CircleShape).padding(3.dp) else Modifier).clip(CircleShape)
                    .background(androidx.compose.ui.graphics.Brush.sweepGradient(listOf(Color(0xFFFF5D5D), Color(0xFFFFD84D), Color(0xFF5DDC6B), Color(0xFF5AA9FF), Color(0xFFC5B0F4), Color(0xFFFF5D5D))), CircleShape)
                    .border(1.dp, Color(0x40FFFFFF), CircleShape).clickable { pick = true })
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            InkBtn("Cancel", onClick = onDismiss)
            InkBtn(ok, true, { if (v.text.isBlank()) need = true else onOk(v.text.trim().ifEmpty { "Untitled" }, sc) })
        }
    }
    if (pick) Dialog(onDismissRequest = { pick = false }) {
        Box(Modifier.background(InkPanel, RoundedCornerShape(22.dp)).border(1.dp, InkEdge, RoundedCornerShape(22.dp)).padding(16.dp)) {
            InkColourPicker(if (sc.isEmpty()) "#a9b9ff" else sc, InkRepo.PAS, { sc = it }, { pick = false })
        }
    }
}

fun nodeThumb(th: String?): androidx.compose.ui.graphics.ImageBitmap? {
    if (th.isNullOrEmpty() || !th.startsWith("data:")) return null
    return try { val b = Base64.decode(th.substringAfter(","), Base64.DEFAULT); BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() } catch (e: Exception) { null }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
/** website lib(): the card caption is the date in the phone's own style (Intl.DateTimeFormat weekday, day, month, hour, minute), upper case,
 *  and for a note also how fresh it is: exp(-(now - last review or creation) / day / (st or 2)). */
fun libCaption(n: JSONObject, folder: Boolean): String {
    val t = n.optLong("ts", 0).let { if (it == 0L) n.optLong("c") else it }
    val loc = Locale.getDefault()
    // website: Intl 'Fri 11 Dec, 08:05' (English, 24-hour, two-digit day)
    val pat = if (loc.language == "en") "EEE dd MMM, HH:mm" else android.text.format.DateFormat.getBestDateTimePattern(loc, "EEEddMMMjjmm")
    var s = SimpleDateFormat(pat, loc).format(Date(t))
    if (!folder) {
        val base = n.optLong("rv", 0).takeIf { it > 0 } ?: n.optLong("c", 0)
        val st = n.optDouble("st", 2.0).takeIf { it > 0 } ?: 2.0
        val ret = Math.exp(-Math.max(0.0, (System.currentTimeMillis() - base).toDouble()) / 864e5 / st)
        s += " · " + Math.round(ret * 100) + "% fresh"
    }
    return s.uppercase(loc)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun InkScreen(uid: String, onExit: () -> Unit, onFull: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf(InkCache.get(uid)) }
    var err by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<JSONObject?>(null) }
    var dlg by remember { mutableStateOf("") }
    val linkCode = PendingLive.code
    LaunchedEffect(linkCode) { if (linkCode != null && PendingLive.take() != null && dlg == "") dlg = "livelink" }
    // test builds only: a broadcast makes a plain notebook so screenshots do not depend on tapping through the dialog
    DisposableEffect(Unit) {
        val dbg = (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val rc = object : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context?, i: android.content.Intent?) { scope.launch { try { open = InkRepo.createNotebook(uid, folder, InkRepo.NbOpts("Shot note", "A5", true, "#000000", "g", 24, 8, 6, 0, "v", 1, false)) } catch (e: Exception) { } } } }
        val rt = object : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context?, i: android.content.Intent?) { IT.name = i?.getStringExtra("theme") ?: "seventeen"; if (i?.hasExtra("dark") == true) IT.forceDark = i.getBooleanExtra("dark", true) } }
        if (dbg) androidx.core.content.ContextCompat.registerReceiver(ctx, rc, android.content.IntentFilter("app.seventeen.SHOTNB"), androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        if (dbg) androidx.core.content.ContextCompat.registerReceiver(ctx, rt, android.content.IntentFilter("app.seventeen.SHOTTHEME"), androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        onDispose { if (dbg) try { ctx.unregisterReceiver(rc); ctx.unregisterReceiver(rt) } catch (e: Exception) { } }
    }
    var query by remember { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<JSONObject?>(null) }
    var renameFor by remember { mutableStateOf<JSONObject?>(null) }
    var moveFor by remember { mutableStateOf<JSONObject?>(null) }
    var mmRoot by remember { mutableStateOf<String?>(null) }
    var liveFor by remember { mutableStateOf<JSONObject?>(null) }
    var mm by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }
    var undoBin by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { onFull(true) }
    // left inside a note: come back into that same note (website inkResume)
    val rsp = remember { ctx.getSharedPreferences("inkused", 0) }
    var resumed by remember { mutableStateOf(false) }
    LaunchedEffect(all) {
        if (resumed) return@LaunchedEffect
        val l = all ?: return@LaunchedEffect
        resumed = true
        val id = rsp.getString("note:" + uid, null) ?: return@LaunchedEffect
        if (open == null) l.firstOrNull { it.optString("id") == id && !InkRepo.isBin(it) }?.let { open = it }
    }
    LaunchedEffect(open?.optString("id")) { if (resumed) rsp.edit().apply { val id = open?.optString("id"); if (id != null) putString("note:" + uid, id) else remove("note:" + uid) }.apply() }
    DisposableEffect(uid) {
        val reg = InkRepo.nodesCol(uid).addSnapshotListener { s, e ->
            if (e != null) { err = "Could not load your notes: " + (e.message ?: "").take(120) }
            if (s != null) { val l = InkRepo.parseNodes(s.documents); all = l; err = ""; InkLive.sweep(uid, l.filter { !InkRepo.isBin(it) }) }
        }
        onDispose { reg.remove() }
    }
    LaunchedEffect(toast) { if (toast.isNotEmpty()) { kotlinx.coroutines.delay(3500); toast = ""; undoBin = null } }

    if (open != null) { Box(Modifier.fillMaxSize()) { key(open!!.optString("id")) { NoteEditor(uid, open!!, onBack = { open = null }, onOpenOther = { open = it }) }; Box(Modifier.fillMaxSize().zIndex(5f)) { InkMiniTimer(uid, onExit) } }; return }
    if (mm) { InkMindMap(all?.filter { !InkRepo.isBin(it) } ?: emptyList(), mmRoot ?: folder, "", false, { mm = false; mmRoot = null }) { id, pg -> val n = all?.firstOrNull { it.optString("id") == id }; if (n != null) { if (pg >= 0) ctx.getSharedPreferences("inkpg", 0).edit().putInt(id, pg).apply(); mm = false; open = n } }; return }

    val everything = all
    val nodes = everything?.filter { !InkRepo.isBin(it) } ?: emptyList()
    val bin = everything?.filter { InkRepo.isBin(it) } ?: emptyList()
    val path = ArrayList<JSONObject>()
    run { var c = folder; var g = 0; while (c.isNotEmpty() && g++ < 30) { val n = nodes.firstOrNull { it.optString("id") == c } ?: break; path.add(0, n); c = n.optString("p") } }
    BackHandler(enabled = dlg.isEmpty()) { if (folder.isNotEmpty()) folder = path.lastOrNull()?.optString("p") ?: "" else onExit() }
    val q = query.trim().lowercase()
    var riseOn by remember { mutableStateOf(true) }
    LaunchedEffect(folder) { riseOn = true; delay(700); riseOn = false }
    val kids = nodes.filter { if (q.isNotEmpty()) it.optString("name").lowercase().contains(q) else it.optString("p") == folder }
        .sortedWith(compareBy({ if (it.optString("k") == "f") 0 else 1 }, { -it.optLong("ts", 0) }))

    InkThemeSync()
    Box(Modifier.fillMaxSize().background(IT.bg)) {
        Box(Modifier.fillMaxSize().zIndex(5f)) { InkMiniTimer(uid, onExit) }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            // website #lh on phones: [back] My Notes / [Share live | Join] voices bin mind-map storage settings / search; padding 10 12, gap 8
            val goUp = { if (folder.isNotEmpty()) folder = path.lastOrNull()?.optString("p") ?: "" else onExit() }
            @Composable fun Hb(ic: String, desc: String, onClick: () -> Unit) {
                Box(Modifier.size(36.dp).semantics { contentDescription = desc }.clip(CircleShape).background(IT.soft).border(1.dp, InkEdge, CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) { InkIcon(ic, 18.dp, IT.ink) }
            }
            // website #lh above 720px: one row. [Seventeen] My Notes ... [Share live | Join] voices [Bin] [Mind map] [0 B used] settings [Search]
            val wideHdr = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp > 720
            var usedTxt by remember { mutableStateOf("0 B") }
            LaunchedEffect(everything?.size) { try { val u = InkRepo.usage(uid); val n = u.first + u.second; usedTxt = if (n < 1024) "$n B" else if (n < 1048576) "%.${if (n < 10240) 1 else 0}f KB".format(n / 1024.0) else if (n < 1073741824L) "%.${if (n < 10485760) 2 else 1}f MB".format(n / 1048576.0) else "%.2f GB".format(n / 1073741824.0) } catch (e: Exception) { } }
            @Composable fun HbL(ic: String, label: String, desc: String, onClick: () -> Unit) {
                Row(Modifier.height(36.dp).semantics { contentDescription = desc }.clip(RoundedCornerShape(50)).background(IT.soft).border(1.dp, InkEdge, RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    InkIcon(ic, if (ic == "folder") 16.dp else 18.dp, IT.ink); Text(label, style = ix(13f), maxLines = 1, softWrap = false)
                }
            }
            if (wideHdr) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (folder.isEmpty()) HbL("back", "Seventeen", "Back to Seventeen") { goUp() } else Hb("back", "Up one folder") { goUp() }
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    Text("My Notes", style = ix(18f, FontWeight.SemiBold, Syne, if (folder.isEmpty()) IT.ink else IT.mut).copy(letterSpacing = (-0.18).sp), modifier = Modifier.clickable { folder = "" })
                    path.forEach { n -> Text(" › ", style = ix(18f, color = IT.mut)); Text(n.optString("name"), style = ix(18f, FontWeight.SemiBold, Syne).copy(letterSpacing = (-0.18).sp), modifier = Modifier.clickable { folder = n.optString("id") }) }
                }
                Row(Modifier.height(36.dp).clip(RoundedCornerShape(50)).background(IT.soft).border(1.dp, InkEdge, RoundedCornerShape(50)), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.fillMaxHeight().semantics { contentDescription = "Share live with a code" }.clickable { dlg = if (InkLive.cur != null) "liveinfo" else "livestart" }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { InkIcon("users", 18.dp, IT.ink); Text("Share live", style = ix(13f), maxLines = 1, softWrap = false) }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(InkEdge))
                    Box(Modifier.fillMaxHeight().semantics { contentDescription = "Join a live drawing session with a code" }.clickable { dlg = "livejoin" }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Text("Join", style = ix(13f)) }
                }
                Hb("vo", "Voices and replays") { dlg = "voices" }
                HbL("trash", "Bin", "bin") { dlg = "bin" }
                HbL("mm", "Mind map", "mindmap") { mm = true }
                HbL("folder", "$usedTxt used", "storage") { dlg = "storage" }
                Hb("cfg", "settings") { dlg = "settings" }
                Row(Modifier.height(36.dp).clip(RoundedCornerShape(50)).background(IT.soft).border(1.dp, InkEdge, RoundedCornerShape(50)).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    InkIcon("search", 16.dp, InkMuted)
                    Box(Modifier.width(140.dp)) {
                        if (query.isEmpty()) Text("Search notes…", style = ix(15f, color = InkMuted), maxLines = 1)
                        androidx.compose.foundation.text.BasicTextField(query, { query = it }, singleLine = true, textStyle = ix(15f, color = IT.ink), cursorBrush = androidx.compose.ui.graphics.SolidColor(IT.ink), modifier = Modifier.fillMaxWidth())
                    }
                }
            } else
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Hb("back", if (folder.isNotEmpty()) "Up one folder" else "Back to Seventeen") { goUp() }
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                        Text("My Notes", style = ix(18f, FontWeight.SemiBold, Syne, if (folder.isEmpty()) IT.ink else IT.mut).copy(letterSpacing = (-0.18).sp), modifier = Modifier.clickable { folder = "" })
                        path.forEach { n -> Text(" › ", style = ix(18f, color = IT.mut)); Text(n.optString("name"), style = ix(18f, FontWeight.SemiBold, Syne).copy(letterSpacing = (-0.18).sp), modifier = Modifier.clickable { folder = n.optString("id") }) }
                    }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.height(36.dp).clip(RoundedCornerShape(50)).background(IT.soft).border(1.dp, InkEdge, RoundedCornerShape(50)), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.fillMaxHeight().semantics { contentDescription = "Share live with a code" }.clickable { dlg = if (InkLive.cur != null) "liveinfo" else "livestart" }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { InkIcon("users", 18.dp, IT.ink); Spacer(Modifier.width(6.dp)); Text(if (InkLive.cur?.host == true) "● " + InkLive.fmtLeft(InkLive.left) else "Share live", style = ix(13f)) }
                        Box(Modifier.width(1.dp).fillMaxHeight().background(InkEdge))
                        Box(Modifier.fillMaxHeight().semantics { contentDescription = "Join a live drawing session with a code" }.clickable { dlg = "livejoin" }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Text("Join", style = ix(13f)) }
                    }
                    Hb("vo", "Voices and replays") { dlg = "voices" }
                    Hb("trash", "bin") { dlg = "bin" }
                    Hb("mm", "mindmap") { mm = true }
                    Hb("folder", "storage") { dlg = "storage" }
                    Hb("cfg", "settings") { dlg = "settings" }
                }
                Box(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(50)).background(IT.soft).border(1.dp, InkEdge, RoundedCornerShape(50)).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        InkIcon("search", 16.dp, InkMuted); Spacer(Modifier.width(6.dp))
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) Text("Search notes…", style = ix(15f, color = InkMuted))
                            androidx.compose.foundation.text.BasicTextField(query, { query = it }, singleLine = true, textStyle = ix(15f, color = IT.ink), cursorBrush = androidx.compose.ui.graphics.SolidColor(IT.ink), modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            // read the first page of the notes on screen ahead of time, so tapping one opens it at once
            LaunchedEffect(kids, uid) { val sp = ctx.getSharedPreferences("inkpg", 0); InkRepo.prefetch(uid, kids.filter { it.optString("k") != "f" }.take(10).map { n -> val pg = n.optJSONArray("pg"); if (pg == null || pg.length() == 0) "" else pg.optString(minOf(sp.getInt(n.optString("id"), 0), pg.length() - 1)) }) }
            Box(Modifier.fillMaxWidth().height(1.dp).background(IT.line))
            if (err.isNotEmpty()) Text(err, style = ix(13f, color = T.Danger), modifier = Modifier.padding(16.dp))
            // search inside your handwriting (words read by this phone or your other devices)
            @Suppress("UNUSED_VARIABLE") val hwr = Hw.rev
            val hwOn = remember(query) { InkSet.hw(ctx) }
            LaunchedEffect(uid, hwOn) { if (hwOn) { Hw.load(ctx); Hw.pull(ctx, uid) } }
            LaunchedEffect(q.length >= 2) { if (hwOn && q.length >= 2) Hw.pull(ctx, uid) }
            val hwRes = remember(q, hwr, everything, hwOn) { if (!hwOn || q.length < 2) emptyList() else nodes.filter { it.optString("k") == "n" }.flatMap { n -> val pg = n.optJSONArray("pg") ?: org.json.JSONArray(); (0 until pg.length()).flatMap { i -> Hw.pageHits(pg.optString(i), q).map { Triple(n, i, it) } } }.sortedByDescending { it.third.first.score }.take(25) }
            if (hwRes.isNotEmpty()) Column(Modifier.fillMaxWidth().heightIn(max = if (kids.isEmpty()) 2000.dp else 280.dp).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
                Text("IN YOUR HANDWRITING", style = ix(11f, family = Plex, color = InkMuted, spacing = 1f)); Spacer(Modifier.height(6.dp))
                hwRes.forEach { (n, i, h) -> val (hit, snip) = h
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(IT.soft, RoundedCornerShape(12.dp)).clickable {
                        ctx.getSharedPreferences("inkpg", 0).edit().putInt(n.optString("id"), i).apply()
                        Hw.pendHl = (n.optJSONArray("pg")?.optString(i) ?: "") to hit.box; open = n
                    }.padding(horizontal = 12.dp, vertical = 9.dp)) {
                        Text(n.optString("name") + " · page " + (i + 1), style = ix(13.5f, FontWeight.SemiBold)); Text(snip.take(80), style = ix(13f, color = InkMuted), maxLines = 1)
                    }
                    Spacer(Modifier.height(6.dp)) }
            }
            if (everything == null) { }
            else if (kids.isEmpty()) { if (hwRes.isEmpty()) Box(Modifier.fillMaxWidth().padding(top = 80.dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.Center) {
                Text(if (q.isNotEmpty()) "No matches." else "Nothing here yet — tap New to add a folder or a note.", style = ix(15f, color = InkMuted), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            } } else {
                LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 100.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    itemsIndexed(kids, key = { _, it -> it.optString("id") }) { i, n ->
                        val f = n.optString("k") == "f"
                        val col = n.optString("fc").ifEmpty { InkRepo.pasFor(n.optString("id")) }
                        // website .card: panel colour, theme radius (--r), 10 padding, 8 gap; .vis is 4:3 with radius r-6 and a faint fill
                        val r = when (IT.name) { "clean" -> 14; "original" -> 16; else -> 22 }
                        val pn = when (IT.name) { "seventeen" -> Color(0x0BFFFFFF); else -> IT.soft }
                        // website #grid.anim .card: rise .3s, 30 ms apart (up to 10), each time you go into a folder
                        val rise = remember(folder, q.isEmpty()) { androidx.compose.animation.core.Animatable(if (riseOn) 0f else 1f) }
                        LaunchedEffect(rise) { if (rise.value < 1f) { delay(30L * minOf(i, 10)); rise.animateTo(1f, androidx.compose.animation.core.tween(300, easing = androidx.compose.animation.core.CubicBezierEasing(.2f, .8f, .2f, 1f))) } }
                        Box(Modifier.fillMaxWidth().graphicsLayer { val v = rise.value; alpha = v; translationY = 14f * density * (1 - v); val sc = .97f + .03f * v; scaleX = sc; scaleY = sc }
                            .background(pn, RoundedCornerShape(r.dp)).border(1.dp, InkEdge, RoundedCornerShape(r.dp)).clip(RoundedCornerShape(r.dp)).clickable { if (f) { folder = n.optString("id"); query = "" } else open = n }) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape((r - 6).dp)).background(Color(0x08FFFFFF)), contentAlignment = Alignment.Center) {
                                    if (f) InkIcon("folder", 84.dp, Color(android.graphics.Color.parseColor(col)), true)
                                    else { val bm = remember(n.optString("th")) { nodeThumb(n.optString("th")) }; if (bm != null) Image(bm, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) else InkIcon("note", 40.dp, InkMuted) }
                                }
                                Text(n.optString("name", "Untitled"), style = ix(14f, FontWeight.Medium), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(end = 34.dp))
                                Text(libCaption(n, f), style = ix(12f, family = Plex, color = InkMuted, spacing = 0.72f), maxLines = 3, modifier = Modifier.padding(end = 34.dp))
                            }
                            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(30.dp).semantics { contentDescription = "Options for " + n.optString("name") }.clip(CircleShape).clickable { menuFor = n }, contentAlignment = Alignment.Center) {
                                InkIcon("more", 18.dp, IT.ink2)
                            }
                        }
                    }
                }
            }
        }
        // saved pill + New button
        Row(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 12.dp, bottom = 18.dp).clip(RoundedCornerShape(50)).background(IT.soft).border(1.dp, InkEdge, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).background(T.Good, CircleShape)); Spacer(Modifier.width(7.dp))
            Text(if (InkSet.pause(ctx)) "SYNC PAUSED" else "SAVED · SYNCED", style = ix(10.5f, family = Plex, color = InkMuted, spacing = 0.6f))
        }
        Row(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 14.dp, bottom = 14.dp).height(52.dp).clip(RoundedCornerShape(50)).background(IT.priBg).clickable { dlg = "new" }.padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            InkIcon("plus", 20.dp, IT.priInk, width = 2f); Spacer(Modifier.width(8.dp)); Text("New", style = ix(16f, FontWeight.SemiBold, color = IT.priInk))
        }
        if (toast.isNotEmpty()) Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 86.dp, start = 16.dp, end = 16.dp).background(IT.ctl, RoundedCornerShape(50)).padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(toast, style = ix(13.5f), modifier = Modifier.weight(1f, false))
            val ub = undoBin
            if (ub != null) { Spacer(Modifier.width(12.dp)); Text("Undo", style = ix(13.5f, FontWeight.SemiBold, color = InkAccent), modifier = Modifier.clickable { scope.launch { try { InkRepo.restore(uid, bin, ub); toast = "Restored" ; undoBin = null } catch (e: Exception) { } } }) }
        }
    }

    when (dlg) {
        "new" -> InkDialog({ dlg = "" }) {
            Text("Create", style = ix(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(12.dp))
            for ((ic, lab, k) in listOf(Triple("folder", "New folder", "folder"), Triple("note", "New note", "kind"))) {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(50)).background(InkFill).clickable { dlg = k }.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    InkIcon(ic, 19.dp, IT.ink); Spacer(Modifier.width(14.dp)); Text(lab, style = ix(15f))
                }
            }
            Spacer(Modifier.height(8.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Cancel", onClick = { dlg = "" }) }
        }
        "folder" -> InkAsk("New folder", "", "Create", { dlg = "" }, colour = "") { nm, fc -> dlg = ""; scope.launch { try { InkRepo.createFolder(uid, folder, nm.trim().ifEmpty { "Folder" }, fc) } catch (e: Exception) { err = "Could not create the folder." } } }
        "kind" -> InkDialog({ dlg = "" }) {
            Text("What do you need?", style = ix(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(12.dp))
            for (row in listOf(Triple("Notebook", "Pages like paper: lined, grid, dots or tables. Great for lessons.", "nb"), Triple("Canvas", "An endless board with sticky notes and arrows that follow. Great for planning.", "cv"), Triple("Document", "White A4 pages that print exactly on paper, like Word. Lined, grid, dots or plain.", "dc")).chunked(2)) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((t, d, k) in row) {
                    Column(Modifier.weight(1f).heightIn(min = 124.dp).background(IT.bg, RoundedCornerShape(16.dp)).border(1.dp, InkEdge, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).clickable { dlg = k }.padding(14.dp)) {
                        Text(t, style = ix(15.5f, FontWeight.Bold)); Spacer(Modifier.height(8.dp)); Text(d, style = ix(12f, color = InkMuted))
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Cancel", onClick = { dlg = "" }) }
        }
        "nb", "cv", "dc" -> NewNotebookDialog(canvas = dlg == "cv", doc = dlg == "dc", onDismiss = { dlg = "" }) { o -> dlg = ""; scope.launch { try { open = InkRepo.createNotebook(uid, folder, o) } catch (e: Exception) { err = "Could not create the note: " + (e.message ?: "").take(100) } } }
        "livestart" -> LiveStartDialog(uid, liveFor?.takeIf { it.optString("k") == "n" }?.optString("id"), { dlg = ""; liveFor = null }, { dlg = "liveinfo"; liveFor = null }, startFolder = liveFor?.takeIf { it.optString("k") == "f" }?.optString("id"))
        "liveinfo" -> LiveInfoDialog({ dlg = "" }, { dlg = "livesettings" })
        "livesettings" -> LiveSettingsDialog { dlg = "liveinfo" }
        "livejoin" -> LiveJoinDialog(uid, folder, { dlg = "" }) { n -> open = n }
        "livelink" -> LiveLinkDialog(uid, folder, PendingLive.code ?: "", { dlg = "" }) { n -> open = n }
        "bin" -> BinDialog(uid, bin, { dlg = "" })
        "voices" -> AllVoicesDialog(uid, { n, rp -> dlg = ""; if (rp != null) ctx.getSharedPreferences("inkrp", 0).edit().putString("pending", rp).apply(); open = n }, { }, { dlg = "" }) { toast = it }
        "storage" -> InkStorageDialog(uid, nodes) { dlg = "" }
        "settings" -> InkSettingsDialog(onStorage = { dlg = "storage" }) { dlg = "" }
    }
    moveFor?.let { n ->
        val ban = HashSet<String>(); fun walk(id: String) { ban.add(id); nodes.filter { it.optString("p") == id }.forEach { walk(it.optString("id")) } }; walk(n.optString("id"))
        fun pathOf(x: JSONObject, d: Int = 0): String { val par = nodes.firstOrNull { it.optString("id") == x.optString("p") }; return if (par == null || d > 30) x.optString("name") else pathOf(par, d + 1) + "  ›  " + x.optString("name") }
        val targets = nodes.filter { it.optString("k") == "f" && !ban.contains(it.optString("id")) }.sortedBy { pathOf(it) }
        InkDialog({ moveFor = null }) {
            Text("Move “${n.optString("name")}” to", style = ix(18f, FontWeight.Bold, Syne)); Spacer(Modifier.height(10.dp))
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                for ((id, label) in listOf("" to "My Notes (top level)") + targets.map { it.optString("id") to pathOf(it) }) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { moveFor = null; scope.launch { try { n.put("p", id); InkRepo.putNode(uid, n); toast = "Moved" } catch (e: Exception) { toast = "Could not move that." } } }.padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        InkIcon("folder", 18.dp, IT.ink2); Spacer(Modifier.width(10.dp)); Text(label, style = ix(14.5f), maxLines = 1)
                        if (n.optString("p") == id) { Spacer(Modifier.weight(1f)); Text("here", style = ix(11.5f, color = InkMuted)) }
                    }
                }
            }
            Spacer(Modifier.height(10.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Cancel", onClick = { moveFor = null }) }
        }
    }
    // website card menu(): a panel titled with the item's name; Mind map (folders), Share live…, Rename, Duplicate, Move to…, Delete
    menuFor?.let { n ->
        val f = n.optString("k") == "f"
        InkDialog({ menuFor = null }) {
            Text(n.optString("name", "Untitled"), style = ix(19f, FontWeight.Bold, Syne), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis); Spacer(Modifier.height(12.dp))
            val items = buildList<Pair<String, () -> Unit>> {
                if (f) add("Mind map" to { menuFor = null; mmRoot = n.optString("id"); mm = true })
                add("Share live…" to { menuFor = null; liveFor = n; dlg = if (InkLive.cur != null) "liveinfo" else "livestart" })
                add("Rename" to { menuFor = null; renameFor = n })
                add("Duplicate" to { menuFor = null; scope.launch { try { InkRepo.duplicate(uid, nodes, n); toast = "Duplicated \u201c${n.optString("name")}\u201d" } catch (e: Exception) { toast = "Could not duplicate that." } } })
                add("Move to…" to { menuFor = null; moveFor = n })
                add("Delete" to { menuFor = null; scope.launch { try { InkRepo.trash(uid, nodes, n); toast = "Moved \u201c${n.optString("name")}\u201d to the Recycle bin"; undoBin = n.optString("id") } catch (e: Exception) { toast = "Could not delete that." } } })
            }
            items.forEach { (lab, act) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(50)).background(InkFill).clickable(onClick = act).padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) { Text(lab, style = ix(15f)) }
            }
            Spacer(Modifier.height(8.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Cancel", onClick = { menuFor = null }) }
        }
    }
    renameFor?.let { n -> InkAsk("Rename", n.optString("name"), "Save", { renameFor = null }, colour = if (n.optString("k") == "f") n.optString("fc") else null) { nm, fc -> renameFor = null; scope.launch { try { n.put("name", nm.trim().ifEmpty { n.optString("name") }); if (n.optString("k") == "f") { if (fc.isNotEmpty()) n.put("fc", fc) else n.remove("fc") }; InkRepo.putNode(uid, n) } catch (e: Exception) { err = "Could not rename that." } } } }
}

@Composable
fun SelRow(label: String, value: String, options: List<String>, onPick: (String) -> Unit) {
    var m by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = ix(14.5f), modifier = Modifier.weight(1f))
        Box {
            Row(Modifier.height(36.dp).clip(RoundedCornerShape(10.dp)).background(if (IT.name == "seventeen") Color(0x0FFFFFFF) else IT.bg).border(1.dp, InkEdge, RoundedCornerShape(10.dp)).clickable { m = true }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(value, style = ix(14f)); Spacer(Modifier.width(8.dp)); InkIcon("chd", 14.dp, InkMuted)
            }
            DropdownMenu(m, { m = false }, Modifier.background(IT.dlg)) { options.forEach { o -> DropdownMenuItem(text = { Text(o, style = ix(14f)) }, onClick = { m = false; onPick(o) }) } }
        }
    }
}

val NB_BG = listOf("#000000", "#1e1e1e", "#ffffff", "#f3ead7", "#d8eab0", "#cbb8f5")

@Composable
fun NewNotebookDialog(canvas: Boolean, onDismiss: () -> Unit, addFrom: JSONObject? = null, doc: Boolean = false, onMake: (InkRepo.NbOpts) -> Unit) {
    // addFrom = the page you are on: website A.add() opens the same form as "Create new pages", filled in from that page, with no name
    val af = addFrom
    val afW = af?.optInt("w") ?: 0; val afH = af?.optInt("h") ?: 0
    val afSize = if (af == null) null else InkRepo.SZ.entries.firstOrNull { (k, v) -> !k.startsWith("Slide") && minOf(v.first, v.second) == minOf(afW, afH) && maxOf(v.first, v.second) == maxOf(afW, afH) }?.key
        ?: InkRepo.SZ.entries.firstOrNull { (_, v) -> (v.first == afW && v.second == afH) || (v.first == afH && v.second == afW) }?.key ?: "A5"
    val tpBack = mapOf("b" to "Blank", "l" to "Lined", "g" to "Grid", "d" to "Dots", "t" to "Table (rows × columns)")
    var name by remember { mutableStateOf("") }
    var need by remember { mutableStateOf(false) } // website: the name is required ("Please fill out this field.")
    val ctxNb = LocalContext.current
    var size by remember { mutableStateOf(afSize ?: if (canvas) "Infinite canvas" else if (doc) "A4" else "A5") }
    var land by remember { mutableStateOf(if (af != null) afW > afH else !doc) }
    var bg by remember { mutableStateOf(af?.optString("bg")?.ifEmpty { null } ?: if (canvas) "#1e1e1e" else if (doc) "#ffffff" else "#000000") }
    var tp by remember { mutableStateOf(af?.let { tpBack[it.optString("tp", "b")] } ?: if (canvas) "Dots" else if (doc) "Lined" else "Grid") }
    var sp by remember { mutableStateOf(af?.let { when (it.optInt("sp", 24)) { in 0..27 -> "Small"; in 28..38 -> "Medium"; else -> "Large" } } ?: if (doc) "Medium" else "Small") }
    var edges by remember { mutableStateOf(if (doc) "Show page edges" else if (InkSet.fill(ctxNb) == 1) "Fill the screen" else "Show page edges") }
    var scroll by remember { mutableStateOf(if (doc) "Scroll down" else when (InkSet.scroll(ctxNb)) { "p" -> "One page at a time"; "h" -> "Scroll sideways"; else -> "Scroll down" }) }
    var count by remember { mutableStateOf("1") }
    var rows by remember { mutableStateOf(af?.optInt("rw", 8)?.toString() ?: "8") }; var cols by remember { mutableStateOf(af?.optInt("cl", 6)?.toString() ?: "6") }
    var pickBg by remember { mutableStateOf(false) }
    if (pickBg) BgPicker({ bg = it; pickBg = false }) { pickBg = false }
    val tpMap = mapOf("Blank" to "b", "Lined" to "l", "Grid" to "g", "Dots" to "d", "Table (rows × columns)" to "t")
    InkDialog(onDismiss) {
        Column(Modifier.heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.72f).dp).verticalScroll(rememberScrollState())) {
            Text(if (af != null) "Create new pages" else if (canvas) "New canvas" else if (doc) "New document" else "New notebook", style = ix(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(8.dp))
            if (af == null) Row(verticalAlignment = Alignment.CenterVertically) { Text("Name", style = ix(14.5f), modifier = Modifier.width(90.dp)); Column(Modifier.weight(1f)) { OutlinedTextField(name, { name = it; need = false }, singleLine = true, modifier = Modifier.fillMaxWidth()); if (need) Text("Please fill out this field.", style = ix(12.5f, color = T.Danger), modifier = Modifier.padding(top = 4.dp)) } }
            if (!canvas) SelRow("Size", if (size == "Infinite canvas") size else if (size.startsWith("Slide")) size else "$size · ${if (land) "landscape" else "portrait"}", listOf("A4", "A5", "A3", "A2", "Letter").flatMap { listOf("$it · landscape", "$it · portrait") } + (if (af != null) listOf("Slide 16:9") else listOf("Slide 16:9", "Infinite canvas"))) { v -> size = v.substringBefore(" · "); land = !v.endsWith("portrait") }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Background", style = ix(14.5f), softWrap = false, maxLines = 1)
                Spacer(Modifier.weight(1f))
                Row(Modifier.weight(10f, fill = false).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { NB_BG.forEach { c -> Box(Modifier.size(28.dp).background(Color(android.graphics.Color.parseColor(c)), CircleShape).border(if (bg == c) 2.dp else 1.dp, if (bg == c) InkAccent else InkEdge, CircleShape).clickable { bg = c }) }
                    Box(Modifier.size(28.dp).background(androidx.compose.ui.graphics.Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)), CircleShape).border(if (bg !in NB_BG) 2.dp else 1.dp, if (bg !in NB_BG) InkAccent else InkEdge, CircleShape).clickable { pickBg = true }) }
            }
            SelRow("Template", tp, tpMap.keys.toList()) { tp = it }
            if (tp.startsWith("Table")) { Row(verticalAlignment = Alignment.CenterVertically) { Text("Rows × columns", style = ix(14.5f), modifier = Modifier.weight(1f)); OutlinedTextField(rows, { rows = it.filter(Char::isDigit).take(2) }, singleLine = true, modifier = Modifier.width(70.dp)); Text("  ×  ", style = ix(14f)); OutlinedTextField(cols, { cols = it.filter(Char::isDigit).take(2) }, singleLine = true, modifier = Modifier.width(70.dp)) } }
            else if (tp != "Blank") SelRow("Spacing", sp, listOf("Small", "Medium", "Large")) { sp = it }
            if (!canvas && size != "Infinite canvas") {
                if (af == null) {
                SelRow("Paper edges", edges, listOf("Fill the screen", "Show page edges")) { edges = it }
                SelRow("Scrolling", scroll, listOf("One page at a time", "Scroll down", "Scroll sideways")) { scroll = it }
                }
                PagePreview(bg, tpMap[tp] ?: "g", when (sp) { "Medium" -> 32; "Large" -> 44; else -> 24 }, rows.toIntOrNull() ?: 8, cols.toIntOrNull() ?: 6, size, land)
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) { Text("Number to create", style = ix(14.5f), modifier = Modifier.weight(1f)); OutlinedTextField(count, { count = it.filter(Char::isDigit).take(2) }, singleLine = true, modifier = Modifier.width(80.dp)) }
            }
        }
        Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                InkBtn("Cancel", onClick = onDismiss)
                InkBtn("Create", true, {
                    if (af == null && name.isBlank()) { need = true; return@InkBtn }
                    val spN = when (sp) { "Medium" -> 32; "Large" -> 44; else -> 24 }
                    onMake(InkRepo.NbOpts(name.trim(), size, land, bg, tpMap[tp] ?: "g", spN, rows.toIntOrNull() ?: 8, cols.toIntOrNull() ?: 6, if (edges == "Fill the screen") 1 else 0, when (scroll) { "One page at a time" -> ""; "Scroll sideways" -> "h"; else -> "v" }, count.toIntOrNull() ?: 1, canvas, doc))
                })
            }
    }
}

@Composable
fun BgPicker(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val cols = listOf("#000000", "#0a0a0f", "#1e1e1e", "#2b2d3a", "#102a43", "#14301f", "#3b1e2b", "#ffffff", "#f5f5f5", "#f3ead7", "#fff4c2", "#d8eab0", "#cfe8ff", "#cbb8f5", "#ffd6e0", "#ffe0b8")
    InkDialog(onDismiss) {
        Text("Background colour", style = ix(18f, FontWeight.Bold, Syne)); Spacer(Modifier.height(12.dp))
        for (row in cols.chunked(8)) Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) { row.forEach { c -> Box(Modifier.size(32.dp).background(Color(android.graphics.Color.parseColor(c)), CircleShape).border(1.dp, Color(0x55FFFFFF), CircleShape).clickable { onPick(c) }) } }
        Spacer(Modifier.height(8.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Cancel", onClick = onDismiss) }
    }
}

@Composable
fun PagePreview(bg: String, tp: String, sp: Int, rows: Int, cols: Int, sizeName: String, land: Boolean) {
    val (a, b) = InkRepo.SZ[sizeName] ?: (794 to 1123); val lo = minOf(a, b).toFloat(); val hi = maxOf(a, b).toFloat()
    val pw = if (land) hi else lo; val ph = if (land) lo else hi
    val bgi = try { android.graphics.Color.parseColor(bg) } catch (e: Exception) { android.graphics.Color.BLACK }
    // website: <canvas id="pv" width="320" height="180">, stage colour behind, the page fitted into 300 x 160 and painted by the real template code
    val page = remember(tp, sp, rows, cols, pw, ph) { org.json.JSONObject().put("w", pw.toDouble()).put("h", ph.toDouble()).put("tp", tp).put("sp", sp).put("rw", rows).put("cl", cols) }
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().padding(vertical = 8.dp).aspectRatio(320f / 180f)) {
        drawRect(IT.stage)
        val s = size.width / 320f
        val z = minOf(300f / pw, 160f / ph)
        drawIntoCanvas { cv ->
            val c = cv.nativeCanvas
            c.save(); c.scale(s, s); c.translate((320f - pw * z) / 2f, (180f - ph * z) / 2f); c.scale(z, z)
            c.drawRect(0f, 0f, pw, ph, android.graphics.Paint().apply { color = bgi })
            InkDraw.template(c, page, bgi, 0f, 0f, pw, ph, z)
            c.restore()
        }
    }
}

@Composable
fun BinDialog(uid: String, bin: List<JSONObject>, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val roots = bin.filter { it.optString("bg") == it.optString("id") }.sortedByDescending { it.optLong("bin") }
    InkDialog(onDismiss) {
        Text("Recycle bin", style = ix(19f, FontWeight.Bold, Syne)); Spacer(Modifier.height(4.dp))
        Text("Deleted notes stay here until you remove them for good.", style = ix(12.5f, color = InkMuted)); Spacer(Modifier.height(10.dp))
        if (roots.isEmpty()) Text("The bin is empty.", style = ix(14f, color = InkMuted), modifier = Modifier.padding(vertical = 18.dp))
        LazyColumn(Modifier.heightIn(max = 380.dp)) {
            lazyItems(roots, key = { it.optString("id") }) { r ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    InkIcon(if (r.optString("k") == "f") "folder" else "note", 20.dp, IT.ink2); Spacer(Modifier.width(10.dp))
                    Text(r.optString("name"), style = ix(14.5f), modifier = Modifier.weight(1f), maxLines = 1)
                    InkBtn("Restore", onClick = { scope.launch { try { InkRepo.restore(uid, bin, r.optString("id")) } catch (e: Exception) { } } })
                    Spacer(Modifier.width(6.dp))
                    InkBtn("Delete", danger = true, onClick = { scope.launch { try { InkRepo.purge(uid, bin.filter { it.optString("bg") == r.optString("id") || it.optString("id") == r.optString("id") }) } catch (e: Exception) { } } })
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            if (roots.isNotEmpty()) InkBtn("Empty bin", danger = true, onClick = { scope.launch { try { InkRepo.purge(uid, bin) } catch (e: Exception) { } } })
            InkBtn("Close", true, onDismiss)
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun InkSettingsDialog(onStorage: () -> Unit = {}, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val ts = remember { ToolState(ctx) }
    var rev by remember { mutableStateOf(0) }
    @Suppress("UNUSED_VARIABLE") val rr = rev
    var theme by remember { mutableStateOf(InkSet.theme(ctx)) }
    var pause by remember { mutableStateOf(InkSet.pause(ctx)) }
    var q by remember { mutableStateOf(InkSet.quality(ctx).toFloat()) }
    var side by remember { mutableStateOf(InkSet.maxSide(ctx)) }
    var ask by remember { mutableStateOf(InkSet.ask(ctx)) }
    var aq by remember { mutableStateOf(InkSet.audioQ(ctx)) }
    var fl by remember { mutableStateOf(InkSet.fill(ctx)) }
    var sc by remember { mutableStateOf(InkSet.scroll(ctx)) }
    var penLog by remember { mutableStateOf("Touch or press a button with your stylus here to test it.") }
    val acts = listOf("tog" to "Switch between pen and eraser", "col" to "Change colour", "lz" to "Laser pointer on or off", "undo" to "Undo", "no" to "Do nothing")
    fun apply(f: () -> Unit) { f(); ts.change(); rev++ }
    @Composable fun Sec(t: String) { Text(t, style = ix(11f, family = Plex, color = InkMuted, spacing = 1f)); Spacer(Modifier.height(8.dp)) }
    @Composable fun Rule() { Spacer(Modifier.height(12.dp)); Box(Modifier.fillMaxWidth().height(1.dp).background(IT.line)); Spacer(Modifier.height(12.dp)) }
    @Composable fun Chk(on: Boolean, title: String, sub: String, set: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().clickable { set(!on) }, verticalAlignment = Alignment.Top) {
            InkCheck(on) { set(it) }
            Column(Modifier.padding(start = 6.dp)) { Text(title, style = ix(15f)); if (sub.isNotEmpty()) Text(sub, style = ix(12f, color = InkMuted)) }
        }
    }
    InkDialog(onDismiss) {
        Column(Modifier.heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.78f).dp).verticalScroll(rememberScrollState())) {
            Text("Settings", style = ix(20f, FontWeight.Bold, Syne)); Spacer(Modifier.height(10.dp)); Box(Modifier.fillMaxWidth().height(1.dp).background(IT.line))
            Spacer(Modifier.height(12.dp)); Sec("LOOK")
            val looks = listOf(Triple("seventeen", "Seventeen", "The look of the Seventeen app: black, glass and violet."), Triple("clean", "Clean", "Light and quiet, with plenty of space."), Triple("original", "Original", "The first look of Ink Notebooks."), Triple("apple", "Apple", "Frosted glass, soft blue and the system look of an iPad or a Mac."))
            for (row in looks.chunked(2)) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((k, t, d) in row) Column(Modifier.weight(1f).heightIn(min = 130.dp).background(IT.soft, RoundedCornerShape(14.dp)).border(if (theme == k) 2.dp else 1.dp, if (theme == k) InkAccent else InkEdge, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).clickable { theme = k; IT.name = k; InkSet.setTheme(ctx, k) }.padding(10.dp)) {
                    val (a, b) = when (k) { "clean" -> Color(0xFFE9EAEE) to Color(0xFFFFFFFF); "original" -> Color(0xFF3A3A3F) to Color(0xFF26262B); "apple" -> Color(0xFFE6E7EC) to Color(0xFFFFFFFF); else -> Color(0xFF000000) to Color(0xFFA99CFF) }
                    Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp)).background(a), contentAlignment = Alignment.Center) { Box(Modifier.width(60.dp).height(14.dp).clip(RoundedCornerShape(50)).background(b)) }
                    Spacer(Modifier.height(8.dp)); Text(t, style = ix(14f, FontWeight.Bold)); Text(d, style = ix(11.5f, color = InkMuted))
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(4.dp)); Rule()
            Sec("STORAGE AND GOOGLE DRIVE")
            InkBtn("Open Storage", false, { onDismiss(); onStorage() })
            Rule()
            Sec("SYNC")
            Chk(pause, "Pause syncing", "Stops sending and receiving changes until you turn it back on. Your notes stay safe on this device and everything catches up when you resume. Nothing pauses by itself.") { pause = it; InkSet.setPause(ctx, it) }
            Rule()
            Sec("PHOTOS")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Quality", style = ix(15f), modifier = Modifier.width(110.dp))
                InkSlider(q, { q = it }, valueRange = 10f..100f, onValueChangeFinished = { InkSet.setQuality(ctx, q.toInt()) }, modifier = Modifier.weight(1f))
                Text("${q.toInt()}%", style = ix(14f), modifier = Modifier.padding(start = 8.dp))
            }
            SelRow("Longest side", if (side == 0) "Original" else "$side px", listOf("Original", "2400 px", "1600 px", "1200 px", "800 px")) { side = it.substringBefore(" px").toIntOrNull() ?: 0; InkSet.setMaxSide(ctx, side) }
            Chk(ask, "Ask me about compression for every photo", "Photos over 5 MB always ask.") { ask = it; InkSet.setAsk(ctx, it) }
            Rule()
            Sec("PEN")
            SelRow("Pressure strength", when { ts.ps < .6f -> "Low"; ts.ps < .95f -> "Medium"; else -> "High" }, listOf("Low", "Medium", "High")) { v -> apply { ts.ps = when (v) { "Low" -> .45f; "High" -> 1.1f; else -> .8f } } }
            Rule()
            Sec("STYLUS")
            SelRow("Front button", acts.first { it.first == ts.sbf }.second, acts.map { it.second }) { v -> apply { ts.sbf = acts.first { it.second == v }.first } }
            SelRow("Back button", acts.first { it.first == ts.sbb }.second, acts.map { it.second }) { v -> apply { ts.sbb = acts.first { it.second == v }.first } }
            Text(penLog, style = ix(12f, color = InkMuted), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).pointerInteropFilter { m ->
                if (m.getToolType(0) == android.view.MotionEvent.TOOL_TYPE_STYLUS || m.getToolType(0) == android.view.MotionEvent.TOOL_TYPE_ERASER) {
                    val b = m.buttonState
                    penLog = if (m.getToolType(0) == android.view.MotionEvent.TOOL_TYPE_ERASER) "Eraser end of the pen detected."
                        else if (b and android.view.MotionEvent.BUTTON_STYLUS_PRIMARY != 0) "Front button detected."
                        else if (b and android.view.MotionEvent.BUTTON_STYLUS_SECONDARY != 0) "Back button detected."
                        else if (m.actionMasked != android.view.MotionEvent.ACTION_UP) "Pen touching the screen." else "Pen detected."
                }
                false })
            Chk(!ts.na, "Turn finger drawing off by itself when a stylus is used", "Your hand can then rest on the screen. You can turn it back on with the hand button.") { v -> apply { ts.na = !v } }
            Rule()
            Sec("HANDWRITING")
            run {
                val sc2 = rememberCoroutineScope()
                var hwOn by remember { mutableStateOf(InkSet.hw(ctx)) }
                Chk(hwOn, "Read my handwriting", "Makes your handwriting searchable and turns on the Write to text tool. Reading happens on this phone (English, a one-time 20 MB download). The words are saved with your notes, so the website can search them too.") { v -> hwOn = v; InkSet.setHw(ctx, v); if (v) sc2.launch { Hw.ensure() } }
                if (hwOn) { val uid0 = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.padding(start = 34.dp), verticalAlignment = Alignment.CenterVertically) { InkBtn(if (Hw.allRunning()) "Reading…" else "Read all my notes now", onClick = { if (uid0 != null) Hw.readAll(ctx, uid0) }) }
                    if (Hw.allMsg.isNotEmpty()) Text(Hw.allMsg, style = ix(12f, color = InkMuted), modifier = Modifier.padding(start = 34.dp, top = 4.dp)) }
                if (hwOn) Text(when (Hw.state) { "ready" -> "The reader is ready."; "getting" -> "Downloading the reader…"; "failed" -> "The reader could not download. Check your internet, then turn this off and on."; else -> "The reader gets ready the first time it is needed." }, style = ix(12f, color = InkMuted), modifier = Modifier.padding(start = 34.dp, top = 2.dp))
            }
            Rule()
            Sec("ZOOM")
            Chk(ts.xz, "Extra zoom", "Zoom stops at 450%. Turn this on to zoom in up to 1600%.") { v -> apply { ts.xz = v } }
            Rule()
            Sec("FINGER GESTURE")
            Chk(ts.fg2, "Two-finger double tap undoes", "Tap twice quickly with two fingers to undo. Two fingers still zoom and move the page.") { v -> apply { ts.fg2 = v } }
            Rule()
            Sec("AUDIO RECORDING")
            for ((k, t, d) in listOf(Triple("h", "High", "about 0.9 MB per minute"), Triple("m", "Medium", "about 0.5 MB per minute"), Triple("l", "Low", "about 0.2 MB per minute")))
                Row(Modifier.fillMaxWidth().clickable { aq = k; InkSet.setAudioQ(ctx, k) }, verticalAlignment = Alignment.CenterVertically) {
                    InkRadio(aq == k) { aq = k; InkSet.setAudioQ(ctx, k) }; Text("$t ", style = ix(15f)); Text(d, style = ix(12f, color = InkMuted))
                }
            Text("Saved as AAC audio (.m4a), which every phone and browser can play.", style = ix(12f, color = InkMuted))
            Rule()
            Sec("NEW NOTEBOOKS")
            SelRow("Paper edges", if (fl == 1) "Fill the screen" else "Show page edges", listOf("Fill the screen", "Show page edges")) { fl = if (it == "Fill the screen") 1 else 0; InkSet.setFill(ctx, fl) }
            SelRow("Scrolling", when (sc) { "p" -> "One page at a time"; "h" -> "Scroll sideways"; else -> "Scroll down" }, listOf("One page at a time", "Scroll down", "Scroll sideways")) { sc = when (it) { "One page at a time" -> "p"; "Scroll sideways" -> "h"; else -> "v" }; InkSet.setScroll(ctx, sc) }
            Spacer(Modifier.height(14.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { InkBtn("Done", true, onDismiss) }
        }
    }
}


/** website input[type=checkbox] / [type=radio] with accent-color: the browser's own box or circle, filled with the theme accent */
@Composable
fun InkCheck(on: Boolean, set: ((Boolean) -> Unit)?) = androidx.compose.material3.Checkbox(on, set, colors = androidx.compose.material3.CheckboxDefaults.colors(checkedColor = IT.ac, uncheckedColor = IT.mut, checkmarkColor = Color.White))
@Composable
fun InkRadio(on: Boolean, pick: (() -> Unit)?) = androidx.compose.material3.RadioButton(on, pick, colors = androidx.compose.material3.RadioButtonDefaults.colors(selectedColor = IT.ac, unselectedColor = IT.mut))

/** the website's range slider (input[type=range]): 24px tall, a 4px rounded track in --ctlH, a 20px white knob with a soft shadow */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun InkSlider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier, valueRange: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0, onValueChangeFinished: (() -> Unit)? = null) {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    androidx.compose.material3.Slider(value, onValueChange, modifier.heightIn(min = 24.dp), valueRange = valueRange, steps = steps, onValueChangeFinished = onValueChangeFinished, interactionSource = src,
        thumb = { Box(Modifier.size(20.dp).shadow(3.dp, CircleShape).background(Color.White, CircleShape).border(1.dp, Color(0x2E000000), CircleShape)) },
        track = { Box(Modifier.fillMaxWidth().height(4.dp).background(IT.ctlH, RoundedCornerShape(4.dp))) })
}
