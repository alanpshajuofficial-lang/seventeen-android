package app.seventeen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** One heading in the Headings panel: which page it is on and the text object itself */
private class HdE(val k: Int, val id: String, val lv: Int, val text: String, val o: JSONObject)

/**
 * Word-style Headings panel (documents): every heading of every page, in order. Tap = go there, the arrow folds what is under it,
 * long-press = rename, the box at the top searches. It refreshes by itself while you write.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HeadingsPanel(uid: String, ids: List<String>, pageIdx: Int, pgCache: MutableMap<String, JSONObject>, view: InkView?, ts: ToolState) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<HdE>>(emptyList()) }
    var q by remember { mutableStateOf("") }
    var fold by remember { mutableStateOf(setOf<String>()) }
    var ren by remember { mutableStateOf<HdE?>(null) }
    val idsNow by rememberUpdatedState(ids); val piNow by rememberUpdatedState(pageIdx)
    LaunchedEffect(Unit) {
        while (true) {
            val out = ArrayList<HdE>()
            for ((k, id) in idsNow.withIndex()) {
                val p = (if (k == piNow) view?.page else null) ?: pgCache[id] ?: try { InkRepo.loadPage(uid, id, fast = true)?.also { pgCache[id] = it } } catch (e: Exception) { null } ?: continue
                val a = p.optJSONArray("o") ?: continue
                val hs = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("t") == "tx" && it.optInt("hd") > 0 && it.optString("tx").isNotBlank() }
                    .sortedWith(compareBy({ it.optDouble("y") }, { it.optDouble("x") }))
                hs.forEach { out.add(HdE(k, it.optString("id"), it.optInt("hd"), it.optString("tx").lines().first(), it)) }
            }
            list = out; delay(800)
        }
    }
    fun jump(e: HdE) {
        scope.launch {
            val v = view ?: return@launch
            if (e.k != piNow) { v.onSwitch?.invoke(e.k); var w = 0; while (v.page?.optString("id") != idsNow.getOrNull(e.k) && w < 60) { delay(40); w++ } }
            val o = v.list().firstOrNull { it.optString("id") == e.id } ?: e.o
            v.centerOn(InkDraw.boundsR(o))
        }
    }
    Box(Modifier.fillMaxHeight().padding(8.dp).widthIn(max = 300.dp).fillMaxWidth(.72f).clip(RoundedCornerShape(14.dp)).background(IT.dlg).border(1.dp, InkEdge, RoundedCornerShape(14.dp)).clickable(enabled = false) {}) {
        Column(Modifier.fillMaxSize().padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Headings", style = ix(15f, FontWeight.Bold), modifier = Modifier.weight(1f))
                Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).semantics { contentDescription = "Close headings" }.clickable { ts.hdOpen = false }, contentAlignment = Alignment.Center) { Text("✕", style = ix(14f, color = InkMuted)) }
            }
            Spacer(Modifier.height(6.dp))
            BasicTextField(q, { q = it }, singleLine = true, textStyle = ix(13.5f), cursorBrush = SolidColor(InkAccent),
                modifier = Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(9.dp)).border(1.dp, InkEdge, RoundedCornerShape(9.dp)).semantics { contentDescription = "Search headings" },
                decorationBox = { inner -> Box(Modifier.fillMaxSize().padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) { if (q.isEmpty()) Text("Search headings", style = ix(13.5f, color = InkMuted)); inner() } })
            Spacer(Modifier.height(6.dp))
            val ql = q.trim().lowercase()
            val shown = ArrayList<Pair<HdE, Boolean>>(); var hideUnder = 99
            list.forEachIndexed { i, e ->
                if (ql.isNotEmpty()) { if (e.text.lowercase().contains(ql)) shown.add(e to false); return@forEachIndexed }
                if (e.lv > hideUnder) return@forEachIndexed; hideUnder = 99
                val kids = list.getOrNull(i + 1)?.let { it.lv > e.lv } == true
                if (kids && fold.contains(e.id)) hideUnder = e.lv
                shown.add(e to kids)
            }
            if (list.isEmpty()) Text("No headings yet. In the Text tool, tap H1, H2 or H3, then write, or tap into a text and pick one.", style = ix(12.5f, color = InkMuted))
            else if (shown.isEmpty()) Text("No heading matches.", style = ix(12.5f, color = InkMuted))
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown.size) { n -> val (e, kids) = shown[n]
                    Row(Modifier.fillMaxWidth().padding(start = ((e.lv - 1) * 16).dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(24.dp).then(if (kids) Modifier.clickable { fold = if (fold.contains(e.id)) fold - e.id else fold + e.id }.semantics { contentDescription = if (fold.contains(e.id)) "Show the headings under this one" else "Hide the headings under this one" } else Modifier), contentAlignment = Alignment.Center) {
                            if (kids) Text(if (fold.contains(e.id)) "▸" else "▾", style = ix(12f, color = InkMuted)) }
                        Text(e.text, style = ix(13.5f, if (e.lv == 1) FontWeight.Bold else if (e.lv == 2) FontWeight.SemiBold else FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(7.dp)).combinedClickable(onClick = { jump(e) }, onLongClick = { ren = e }).padding(horizontal = 6.dp, vertical = 8.dp))
                    }
                }
            }
        }
    }
    ren?.let { e ->
        InkAsk("Rename heading", e.text, "Rename", { ren = null }) { nm, _ ->
            ren = null; val nn = nm.trim(); if (nn.isEmpty()) return@InkAsk
            val lines = e.o.optString("tx").lines().toMutableList(); if (lines.isEmpty()) lines.add(nn) else lines[0] = nn; val tx = lines.joinToString("\n")
            val v = view
            if (v != null && v.page?.optString("id") == idsNow.getOrNull(e.k)) v.renameText(e.id, tx)
            else scope.launch { try { val id = idsNow.getOrNull(e.k) ?: return@launch; val p = pgCache[id] ?: InkRepo.loadPage(uid, id) ?: return@launch; val a = p.optJSONArray("o") ?: return@launch
                for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; if (o.optString("id") == e.id) { o.put("tx", tx); InkDraw.measureText(o) } }
                pgCache[id] = p; InkRepo.putPage(uid, p) } catch (x: Exception) { } }
        }
    }
}
