package app.seventeen

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private val CurtainBlue = Color(0xFF4C8DFF)

/** The study curtain / reference sheet: covers the lower part of the page. Cover, Files (PDF or photo), Note (another note) or Write. */
@Composable
fun InkCurtain(uid: String, note: JSONObject, top: Float, onTop: (Float) -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cu = remember { note.optJSONObject("cu") ?: JSONObject().put("m", "cover").put("refs", JSONArray()).put("ri", 0).put("nid", "").put("txt", "").also { note.put("cu", it) } }
    var mode by remember { mutableStateOf(cu.optString("m", "cover")) }
    var ri by remember { mutableStateOf(cu.optInt("ri", 0)) }
    var nid by remember { mutableStateOf(cu.optString("nid")) }
    var txt by remember { mutableStateOf(cu.optString("txt")) }
    var refs by remember { mutableStateOf(cu.optJSONArray("refs") ?: JSONArray()) }
    var msg by remember { mutableStateOf("") }
    fun save() { scope.launch { try { InkRepo.putNode(uid, note) } catch (e: Exception) { } } }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            try {
                val r = withContext(Dispatchers.IO) {
                    val mime = ctx.contentResolver.getType(uri) ?: "application/pdf"
                    var name = "file"; ctx.contentResolver.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) { val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME); if (i >= 0) name = c.getString(i) } }
                    val id = InkRepo.newId(); val dir = File(ctx.filesDir, "inkref"); dir.mkdirs(); val f = File(dir, id)
                    ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                    if (f.length() > 20L * 1048576) { f.delete(); null } else JSONObject().put("id", id).put("name", name).put("mime", mime).put("size", f.length())
                }
                if (r == null) msg = "That file is over 20 MB. Please use a smaller one." else {
                    val a = JSONArray(); for (i in 0 until refs.length()) a.put(refs.get(i)); a.put(r)
                    refs = a; cu.put("refs", a); ri = a.length() - 1; cu.put("ri", ri); mode = "doc"; cu.put("m", "doc"); msg = ""; save()
                }
            } catch (e: Exception) { msg = "Could not add that file." }
        }
    }
    var notes by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    LaunchedEffect(Unit) { try { notes = InkRepo.listNodes(uid).filter { it.optString("k") == "n" && it.optString("id") != note.optString("id") } } catch (e: Exception) { } }
    LaunchedEffect(txt) { if (txt != cu.optString("txt")) { delay(700); cu.put("txt", txt); save() } }

    Column(modifier.fillMaxSize().offset { IntOffset(0, top.toInt()) }.background(Color(0xFA17181D)).pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { } } } }.clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { }) {
        Box(Modifier.fillMaxWidth().height(30.dp).background(Color(0xFF22242C)).pointerInput(Unit) { detectVerticalDragGestures { _, d -> onTop((top + d).coerceAtLeast(0f)) } }, contentAlignment = Alignment.Center) {
            Box(Modifier.width(54.dp).height(5.dp).background(CurtainBlue, RoundedCornerShape(50)))
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((k, l) in listOf("cover" to "Cover", "doc" to "Files", "note" to "Note", "write" to "Write"))
                Box(Modifier.clip(RoundedCornerShape(50)).background(if (mode == k) Color(0x33B196FF) else Color(0x14FFFFFF)).border(1.dp, if (mode == k) DkAccent else DkEdge, RoundedCornerShape(50)).clickable { mode = k; cu.put("m", k); save() }.padding(horizontal = 14.dp, vertical = 7.dp)) { Text(l, style = sx(12.5f, FontWeight.Medium)) }
            if (mode == "doc") Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0x14FFFFFF)).border(1.dp, DkEdge, RoundedCornerShape(50)).clickable { pick.launch("*/*") }.padding(horizontal = 14.dp, vertical = 7.dp)) { Text("+ PDF or photo", style = sx(12.5f, FontWeight.Medium)) }
            Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0x14FFFFFF)).border(1.dp, DkEdge, RoundedCornerShape(50)).clickable(onClick = onRemove).padding(horizontal = 14.dp, vertical = 7.dp)) { Text("✕ Remove", style = sx(12.5f, FontWeight.Medium)) }
        }
        if (msg.isNotEmpty()) Text(msg, style = sx(12f, color = T.Danger), modifier = Modifier.padding(horizontal = 12.dp))
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp)) {
            when (mode) {
                "cover" -> Text("Study curtain: it hides the page below. Drag the blue handle to peek. Switch to Files to put a PDF or photo here, Note to show another note, or Write for your own steps.", style = sx(13f, color = DkMuted), modifier = Modifier.padding(top = 8.dp))
                "doc" -> Column {
                    if (refs.length() == 0) Text("Tap “+ PDF or photo”. It stays out of your note.", style = sx(13f, color = DkMuted), modifier = Modifier.padding(top = 8.dp))
                    else {
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            for (i in 0 until refs.length()) { val r = refs.getJSONObject(i)
                                Box(Modifier.clip(RoundedCornerShape(50)).background(if (ri == i) Color(0x33B196FF) else Color(0x14FFFFFF)).clickable { ri = i; cu.put("ri", i); save() }.padding(horizontal = 12.dp, vertical = 6.dp)) { Text(r.optString("name").take(22), style = sx(12f)) }
                                Box(Modifier.size(28.dp).clip(RoundedCornerShape(50)).semantics { contentDescription = "Remove " + r.optString("name") }.clickable {
                                    try { File(File(ctx.filesDir, "inkref"), r.optString("id")).delete() } catch (e: Exception) { }
                                    val a = JSONArray(); for (j in 0 until refs.length()) if (j != i) a.put(refs.get(j)); refs = a; cu.put("refs", a); ri = 0; cu.put("ri", 0); save() }, contentAlignment = Alignment.Center) { InkIcon("x", 12.dp, T.Ink2) }
                            }
                        }
                        val r = refs.optJSONObject(ri.coerceIn(0, (refs.length() - 1).coerceAtLeast(0)))
                        if (r != null) RefView(File(File(ctx.filesDir, "inkref"), r.optString("id")), r.optString("mime"))
                    }
                }
                "note" -> Column {
                    var open by remember { mutableStateOf(false) }
                    val cur = notes.firstOrNull { it.optString("id") == nid }
                    Box { Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x14FFFFFF)).border(1.dp, DkEdge, RoundedCornerShape(12.dp)).clickable { open = true }.padding(horizontal = 14.dp, vertical = 9.dp)) { Text(cur?.optString("name") ?: "Choose a note…", style = sx(13f)) }
                        androidx.compose.material3.DropdownMenu(open, { open = false }, Modifier.background(IT.dlg)) { notes.forEach { n -> androidx.compose.material3.DropdownMenuItem(text = { Text(n.optString("name"), style = sx(13.5f)) }, onClick = { open = false; nid = n.optString("id"); cu.put("nid", nid); save() }) } }
                    }
                    Spacer(Modifier.height(8.dp))
                    val n = cur
                    if (n != null) NotePages(uid, n)
                }
                else -> OutlinedTextField(txt, { txt = it }, modifier = Modifier.fillMaxSize().padding(top = 6.dp, bottom = 10.dp), placeholder = { Text("Type your steps or answers here…") })
            }
        }
    }
}

@Composable
private fun RefView(f: File, mime: String) {
    val w = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val px = (w * androidx.compose.ui.platform.LocalDensity.current.density).toInt()
    if (mime == "application/pdf") {
        var pages by remember(f.path) { mutableStateOf(0) }
        LaunchedEffect(f.path) { pages = withContext(Dispatchers.IO) { try { android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use { it.pageCount } } catch (e: Exception) { 0 } } }
        if (pages == 0) Text("That PDF could not be opened.", style = sx(13f, color = DkMuted))
        else LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(pages) { i ->
                val bmp by produceState<android.graphics.Bitmap?>(null, f.path, i) {
                    value = withContext(Dispatchers.IO) { try { android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use { r -> r.openPage(i).use { p -> val b = android.graphics.Bitmap.createBitmap(px, (px * p.height.toFloat() / p.width).toInt(), android.graphics.Bitmap.Config.ARGB_8888); b.eraseColor(android.graphics.Color.WHITE); p.render(b, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); b } } } catch (e: Exception) { null } }
                }
                bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth) } ?: Box(Modifier.fillMaxWidth().height(200.dp))
            }
        }
    } else {
        val bmp by produceState<android.graphics.Bitmap?>(null, f.path) { value = withContext(Dispatchers.IO) { try { val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }; android.graphics.BitmapFactory.decodeFile(f.path, o) } catch (e: Exception) { null } } }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth) } ?: Text("This file is not on this device yet.", style = sx(13f, color = DkMuted)) }
    }
}

@Composable
private fun NotePages(uid: String, n: JSONObject) {
    val w = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val px = (w * androidx.compose.ui.platform.LocalDensity.current.density).toInt()
    val ids = remember(n.optString("id")) { val a = n.optJSONArray("pg"); (0 until (a?.length() ?: 0)).map { a!!.optString(it) } }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ids.size) { i ->
            val bmp by produceState<android.graphics.Bitmap?>(null, ids[i]) { value = withContext(Dispatchers.IO) { try { InkRepo.loadPage(uid, ids[i])?.let { InkRender.page(it, px) } } catch (e: Exception) { null } } }
            bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth) } ?: Box(Modifier.fillMaxWidth().height(160.dp))
        }
    }
}
