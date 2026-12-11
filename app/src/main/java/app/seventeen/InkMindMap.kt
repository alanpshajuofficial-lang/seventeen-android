package app.seventeen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private class MmT(val id: String, val name: String, val kind: String, val ch: List<MmT>)
private class MmI(val t: MmT, val x: Float, val y: Float, val d: Int, val par: MmI?)

private val PAS = listOf("#dceeb1", "#c5b0f4", "#f4ecd6", "#efd4d4", "#c8e6cd", "#f3c9b6").map { Color(android.graphics.Color.parseColor(it)) }

/** The mind map: folders, notes and (optionally) pages laid out as a tree around the centre. Tap to open, drag to move, pinch to zoom. */
@Composable
fun InkMindMap(nodes: List<JSONObject>, startRoot: String, curNote: String, fromEditor: Boolean, onBack: () -> Unit, onOpen: (id: String, page: Int) -> Unit) {
    var root by remember { mutableStateOf(startRoot) }
    var scopeAll by remember { mutableStateOf(true) }
    var showPages by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var k by remember { mutableStateOf(1f) }
    var scopeMenu by remember { mutableStateOf(false) }
    val byId = remember(nodes) { nodes.associateBy { it.optString("id") } }
    BackHandler { onBack() }

    fun pages(n: JSONObject): List<MmT> = if (showPages || n.optString("id") == curNote) (0 until (n.optJSONArray("pg")?.length() ?: 0)).map { MmT(n.optString("id") + "#" + it, "Page " + (it + 1), "p", emptyList()) } else emptyList()
    fun kids(id: String, d: Int): List<MmT> = nodes.filter { it.optString("p") == id }
        .sortedWith(compareBy({ if (it.optString("k") == "f") 0 else 1 }, { it.optString("name").lowercase() }))
        .map { n -> val f = n.optString("k") == "f"; MmT(n.optString("id"), n.optString("name"), if (f) "f" else "n", if (f) (if (scopeAll || d < 1) kids(n.optString("id"), d + 1) else emptyList()) else pages(n)) }
    val rootNode = byId[root]
    val tree = remember(root, scopeAll, showPages, nodes) { MmT(root, rootNode?.optString("name") ?: "My Notes", "f", kids(root, 0)) }
    fun leaves(t: MmT): Int = if (t.ch.isEmpty()) 1 else t.ch.sumOf { leaves(it) }
    val items = remember(tree) {
        val out = ArrayList<MmI>(); val tot = max(1, tree.ch.sumOf { leaves(it) }); val R = 190f + max(0, tot - 10) * 16f
        val r0 = MmI(tree, 0f, 0f, 0, null); out.add(r0)
        fun place(t: MmT, a0: Double, a1: Double, d: Int, par: MmI) {
            val a = (a0 + a1) / 2; val me = MmI(t, (cos(a) * R * d).toFloat(), (sin(a) * R * d).toFloat(), d, par); out.add(me)
            val tt = max(1, t.ch.sumOf { leaves(it) }); var c0 = a0
            t.ch.forEach { c -> val sp = (a1 - a0) * leaves(c) / tt; place(c, c0, c0 + sp, d + 1, me); c0 += sp }
        }
        var a0 = -Math.PI / 2; tree.ch.forEach { c -> val sp = 2 * Math.PI * leaves(c) / tot; place(c, a0, a0 + sp, 1, r0); a0 += sp }
        out
    }
    LaunchedEffect(root, scopeAll, showPages) { pan = Offset.Zero; k = 1f }
    val q = query.trim().lowercase()
    val results = if (q.isEmpty()) emptyList() else nodes.filter { it.optString("name").lowercase().contains(q) }.take(10)
    val measurer = rememberTextMeasurer()
    val ink = Color.White; val panel = Color(0xFF14151B)

    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(40.dp).clip(CircleShape).semantics { contentDescription = "Back" }.clickable { onBack() }, contentAlignment = Alignment.Center) { InkIcon("back", 22.dp, T.Ink2) }
            Text("Mind map · " + tree.name, style = sx(16f, FontWeight.SemiBold, Syne), maxLines = 1, modifier = Modifier.weight(1f))
            if (root.isNotEmpty()) Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0x14FFFFFF)).clickable { root = rootNode?.optString("p") ?: "" }.padding(horizontal = 14.dp, vertical = 8.dp)) { Text("Up", style = sx(13f)) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(50)).background(Color(0x0DFFFFFF)).border(1.dp, DkEdge, RoundedCornerShape(50)).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text("Search the map…", style = sx(14f, color = DkMuted))
                androidx.compose.foundation.text.BasicTextField(query, { query = it }, singleLine = true, textStyle = sx(14f, color = T.Ink), cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White), modifier = Modifier.fillMaxWidth())
            }
            Box { Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0x14FFFFFF)).clickable { scopeMenu = true }.padding(horizontal = 14.dp, vertical = 10.dp)) { Text(if (scopeAll) "All levels" else "One level", style = sx(13f)) }
                DropdownMenu(scopeMenu, { scopeMenu = false }, Modifier.background(IT.dlg)) { DropdownMenuItem(text = { Text("All levels") }, onClick = { scopeAll = true; scopeMenu = false }); DropdownMenuItem(text = { Text("One level") }, onClick = { scopeAll = false; scopeMenu = false }) } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clickable { showPages = !showPages }, verticalAlignment = Alignment.CenterVertically) { InkCheck(showPages, null); Text("Show every page", style = sx(13f, color = DkMuted)) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Canvas(Modifier.fillMaxSize().pointerInput(items) {
                detectTransformGestures { _, p, z, _ -> pan += p; k = (k * z).coerceIn(0.25f, 3f) }
            }.pointerInput(items) {
                detectTapGestures { tap ->
                    val c = Offset(size.width / 2f + pan.x, size.height / 2f + pan.y)
                    val hit = items.firstOrNull { it.d > 0 || it.t.kind != "f" }?.let { _ -> items.reversed().firstOrNull { val w = nodeW(it.t) / 2f; val px = c.x + it.x * k; val py = c.y + it.y * k; kotlin.math.abs(tap.x - px) <= w * k && kotlin.math.abs(tap.y - py) <= 18f * k } }
                    if (hit != null) {
                        val t = hit.t
                        if (t.kind == "p") { val (nid, ix) = t.id.split("#"); onOpen(nid, ix.toInt()) }
                        else if (t.kind == "f") { if (t.id != root) root = t.id } else onOpen(t.id, -1)
                    }
                }
            }) {
                withTransform({ translate(size.width / 2f + pan.x, size.height / 2f + pan.y); scale(k, k, Offset.Zero) }) {
                    items.forEach { it.par?.let { a -> val dx = it.x - a.x; val dy = it.y - a.y
                        val p = Path().apply { moveTo(a.x, a.y); quadraticBezierTo((a.x + it.x) / 2 - dy * .12f, (a.y + it.y) / 2 + dx * .12f, it.x, it.y) }
                        drawPath(p, Color(0x99888A94), style = Stroke(1.6f)) } }
                    items.forEach {
                        val n = byId[it.t.id]; val f = it.t.kind == "f"; val w = nodeW(it.t)
                        val nm = if (it.t.name.length > 22) it.t.name.take(21) + "…" else it.t.name
                        val match = q.isNotEmpty() && it.t.name.lowercase().contains(q); val dim = q.isNotEmpty() && !match
                        val a = if (dim) 0.18f else 1f
                        val fill = if (it.d == 0) Color.White else if (f) Color(android.graphics.Color.parseColor(InkRepo.pasFor(it.t.id))) else if (it.t.kind == "p") Color(0xFF2A2B33) else Color(0xFF1B1C22)
                        drawRoundRect(fill.copy(alpha = a), Offset(it.x - w / 2, it.y - 18f), Size(w, 36f), CornerRadius(18f, 18f))
                        drawRoundRect(if (match || it.t.id == curNote) Color(0xFFB196FF) else Color(0x33FFFFFF), Offset(it.x - w / 2, it.y - 18f), Size(w, 36f), CornerRadius(18f, 18f), style = Stroke(if (match || it.t.id == curNote) 3f else 1f))
                        val tc = if (it.d == 0) Color.Black else if (f) Color(0xFF1B1B1B) else Color.White
                        val lay = measurer.measure(nm, TextStyle(color = tc.copy(alpha = a), fontSize = 12.sp, fontWeight = FontWeight.Medium))
                        drawText(lay, topLeft = Offset(it.x - lay.size.width / 2f, it.y - lay.size.height / 2f))
                    }
                }
            }
            if (results.isNotEmpty()) Column(Modifier.align(Alignment.TopStart).padding(12.dp).fillMaxWidth().background(panel, RoundedCornerShape(16.dp)).border(1.dp, DkEdge, RoundedCornerShape(16.dp))) {
                results.forEach { n -> Row(Modifier.fillMaxWidth().clickable {
                    query = ""
                    if (n.optString("k") == "f") root = n.optString("id") else onOpen(n.optString("id"), -1)
                }.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { InkIcon(if (n.optString("k") == "f") "folder" else "note", 16.dp, T.Ink2); Spacer(Modifier.width(10.dp)); Text(n.optString("name"), style = sx(14f)) } }
            }
            if (nodes.isEmpty()) Text("Nothing here yet. Make a note or folder first.", style = sx(13f, color = DkMuted), modifier = Modifier.align(Alignment.Center))
        }
    }
}

private fun nodeW(t: MmT): Float = if (t.kind == "p") 64f else max(76f, min(t.name.length, 22) * 8f + 34f)
