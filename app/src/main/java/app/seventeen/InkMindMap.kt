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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
private class MmI(val t: MmT, val x: Float, val y: Float, val d: Int, val par: MmI?, val i: Int)

/** One node, made ready once: its colours, its label already measured (so panning never measures text again) and its line to the parent. */
private class MmN(val it: MmI, val w: Float, val fill: Color, val txt: Color, val lay: androidx.compose.ui.text.TextLayoutResult, val link: Path?, val match: Boolean, val dim: Boolean)

private val MM_POP = androidx.compose.animation.core.CubicBezierEasing(.2f, .9f, .3f, 1.1f)
private val MM_OUT = androidx.compose.animation.core.CubicBezierEasing(0f, 0f, .58f, 1f)

/**
 * The mind map, like the website's: folders, notes and (optionally) pages laid out as a tree around the centre. Tap to open, drag to move, pinch to zoom.
 * Everything is measured once; moving and zooming only moves the picture on the graphics chip, so it never stutters. Lines grow out and nodes pop in, 22 ms apart.
 */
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
    val den = androidx.compose.ui.platform.LocalDensity.current

    fun pages(n: JSONObject): List<MmT> = if (showPages || n.optString("id") == curNote) (0 until (n.optJSONArray("pg")?.length() ?: 0)).map { MmT(n.optString("id") + "#" + it, "Page " + (it + 1), "p", emptyList()) } else emptyList()
    fun kids(id: String, d: Int): List<MmT> = nodes.filter { it.optString("p") == id }
        .sortedWith(compareBy({ if (it.optString("k") == "f") 0 else 1 }, { it.optString("name").lowercase() }))
        .map { n -> val f = n.optString("k") == "f"; MmT(n.optString("id"), n.optString("name"), if (f) "f" else "n", if (f) (if (scopeAll || d < 1) kids(n.optString("id"), d + 1) else emptyList()) else pages(n)) }
    val rootNode = byId[root]
    val tree = remember(root, scopeAll, showPages, nodes) { MmT(root, rootNode?.optString("name") ?: "My Notes", "f", kids(root, 0)) }
    fun leaves(t: MmT): Int = if (t.ch.isEmpty()) 1 else t.ch.sumOf { leaves(it) }
    val items = remember(tree) {
        val out = ArrayList<MmI>(); val tot = max(1, tree.ch.sumOf { leaves(it) }); val R = 190f + max(0, tot - 10) * 16f
        val r0 = MmI(tree, 0f, 0f, 0, null, 0); out.add(r0)
        fun place(t: MmT, a0: Double, a1: Double, d: Int, par: MmI) {
            val a = (a0 + a1) / 2; val me = MmI(t, (cos(a) * R * d).toFloat(), (sin(a) * R * d).toFloat(), d, par, out.size); out.add(me)
            val tt = max(1, t.ch.sumOf { leaves(it) }); var c0 = a0
            t.ch.forEach { c -> val sp = (a1 - a0) * leaves(c) / tt; place(c, c0, c0 + sp, d + 1, me); c0 += sp }
        }
        var a0 = -Math.PI / 2; tree.ch.forEach { c -> val sp = 2 * Math.PI * leaves(c) / tot; place(c, a0, a0 + sp, 1, r0); a0 += sp }
        out
    }
    LaunchedEffect(root, scopeAll, showPages) { pan = Offset.Zero; k = 1f }
    val q = query.trim().lowercase()
    val measurer = rememberTextMeasurer()
    val fs = with(den) { 13.dp.toSp() }
    // measured once per layout (not per frame): the label, the colours and the curved line to the parent, all in pixels
    val ready = remember(items, q, den.density, IT.name) {
        val d = den.density
        items.map { it0 ->
            val f = it0.t.kind == "f"; val nm = if (it0.t.name.length > 22) it0.t.name.take(21) + "…" else it0.t.name
            val match = q.isNotEmpty() && it0.t.name.lowercase().contains(q); val dim = q.isNotEmpty() && !match
            val fill = if (it0.d == 0) IT.ink else if (f) Color(android.graphics.Color.parseColor(InkRepo.pasFor(it0.t.id))) else IT.soft
            val tc = if (it0.d == 0) IT.bg else if (f) Color(0xFF1B1B1B) else IT.ink
            val lay = measurer.measure(nm, TextStyle(color = tc, fontSize = fs, fontWeight = FontWeight.Medium, fontFamily = ISans))
            val link = it0.par?.let { a -> val dx = it0.x - a.x; val dy = it0.y - a.y
                Path().apply { moveTo(a.x * d, a.y * d); quadraticBezierTo(((a.x + it0.x) / 2 - dy * .12f) * d, ((a.y + it0.y) / 2 + dx * .12f) * d, it0.x * d, it0.y * d) } }
            MmN(it0, nodeW(it0.t), fill, tc, lay, link, match, dim)
        }
    }
    // growing lines and popping nodes, 22 ms apart (website .mml .5 s ease-out, .mmn .42 s)
    val clock = remember(items) { androidx.compose.animation.core.Animatable(0f) }
    val totalMs = items.size * 22f + 520f
    LaunchedEffect(items) { clock.snapTo(0f); clock.animateTo(totalMs, androidx.compose.animation.core.tween(totalMs.toInt(), easing = androidx.compose.animation.core.LinearEasing)) }
    val enter = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, androidx.compose.animation.core.tween(240, easing = androidx.compose.animation.core.CubicBezierEasing(.2f, .8f, .2f, 1f))) }
    val results = if (q.isEmpty()) emptyList() else nodes.filter { it.optString("name").lowercase().contains(q) || mmPath(nodes, it).lowercase().contains(q) }.take(10)
    val pill = RoundedCornerShape(50)
    val pn = if (IT.name == "seventeen") Color(0x0BFFFFFF) else IT.soft

    Column(Modifier.fillMaxSize().background(IT.bg).statusBarsPadding().graphicsLayer { alpha = enter.value; translationY = 8f * density * (1 - enter.value) }) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth > 640.dp
            @Composable fun back() = Row(Modifier.height(36.dp).clip(pill).background(pn, pill).border(1.dp, InkEdge, pill).clickable { onBack() }.padding(horizontal = 12.dp).semantics { contentDescription = "Back to library" }, verticalAlignment = Alignment.CenterVertically) { InkIcon("back", 18.dp, IT.ink); Spacer(Modifier.width(6.dp)); Text("Back", style = ix(13f)) }
            @Composable fun up() { if (root.isNotEmpty()) Row(Modifier.height(36.dp).clip(pill).background(pn, pill).border(1.dp, InkEdge, pill).clickable { root = rootNode?.optString("p") ?: "" }.padding(horizontal = 12.dp).semantics { contentDescription = "Up one folder" }, verticalAlignment = Alignment.CenterVertically) { InkIcon("fr", 18.dp, IT.ink); Spacer(Modifier.width(6.dp)); Text("Up", style = ix(13f)) } }
            @Composable fun search(m: Modifier) = Box(m.height(36.dp).clip(pill).background(pn, pill).border(1.dp, InkEdge, pill).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text("Search files…", style = ix(14f, color = InkMuted))
                androidx.compose.foundation.text.BasicTextField(query, { query = it }, singleLine = true, textStyle = ix(14f), cursorBrush = androidx.compose.ui.graphics.SolidColor(IT.ink), modifier = Modifier.fillMaxWidth())
            }
            @Composable fun pagesBox() = Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { showPages = !showPages }.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) { InkCheck(showPages, null); Text("Pages", style = ix(13f)) }
            @Composable fun scope() = Box {
                Row(Modifier.height(36.dp).clip(pill).background(pn, pill).border(1.dp, InkEdge, pill).clickable { scopeMenu = true }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { Text(if (scopeAll) "Everything inside" else "This folder only", style = ix(14f)); Spacer(Modifier.width(8.dp)); InkIcon("chd", 14.dp, InkMuted) }
                DropdownMenu(scopeMenu, { scopeMenu = false }, Modifier.background(IT.dlg)) {
                    DropdownMenuItem(text = { Text("This folder only", style = ix(14f)) }, onClick = { scopeAll = false; scopeMenu = false })
                    DropdownMenuItem(text = { Text("Everything inside", style = ix(14f)) }, onClick = { scopeAll = true; scopeMenu = false })
                }
            }
            Column(Modifier.fillMaxWidth().drawBehind { drawLine(InkEdge, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1f) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (wide) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    back(); up(); Text("Mind map · " + tree.name, style = ix(17f, FontWeight.Bold, Syne), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                    search(Modifier.weight(1f).widthIn(min = 120.dp, max = 320.dp)); pagesBox(); scope()
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        back(); up(); Text("Mind map · " + tree.name, style = ix(17f, FontWeight.Bold, Syne), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { search(Modifier.weight(1f)); pagesBox(); scope() }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            Canvas(Modifier.fillMaxSize().graphicsLayer { transformOrigin = androidx.compose.ui.graphics.TransformOrigin(.5f, .5f); translationX = pan.x; translationY = pan.y; scaleX = k; scaleY = k }) {
                val d = density; val t = clock.value
                val cx = size.width / 2f; val cy = size.height / 2f
                withTransform({ translate(cx, cy) }) {
                    // lines first, growing out from the parent
                    val seg = androidx.compose.ui.graphics.PathMeasure(); val part = Path()
                    ready.forEach { r ->
                        val lk = r.link ?: return@forEach
                        val u = ((t - r.it.i * 22f) / 500f).coerceIn(0f, 1f); if (u <= 0f) return@forEach
                        val a = if (r.dim) 0.6f * 0.18f else 0.6f
                        if (u >= 1f) drawPath(lk, IT.mut.copy(alpha = a), style = Stroke(1.6f * d, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                        else { seg.setPath(lk, false); part.reset(); seg.getSegment(0f, seg.length * MM_OUT.transform(u), part, true); drawPath(part, IT.mut.copy(alpha = a), style = Stroke(1.6f * d, cap = androidx.compose.ui.graphics.StrokeCap.Round)) }
                    }
                    ready.forEach { r ->
                        val i = r.it
                        val u = ((t - i.i * 22f) / 420f).coerceIn(0f, 1f); if (u <= 0f) return@forEach
                        val e = MM_POP.transform(u); val al = e.coerceIn(0f, 1f) * (if (r.dim) 0.18f else 1f)
                        val w = r.w * d; val h = 36f * d; val sc = .5f + .5f * e
                        val px = i.x * d * e; val py = i.y * d * e
                        withTransform({ translate(px, py); scale(sc, sc, Offset.Zero) }) {
                            drawRoundRect(r.fill.copy(alpha = r.fill.alpha * al), Offset(-w / 2, -h / 2), Size(w, h), CornerRadius(h / 2, h / 2))
                            val hot = r.match || i.t.id == curNote
                            drawRoundRect((if (hot) InkAccent else InkEdge).copy(alpha = (if (hot) InkAccent else InkEdge).alpha * al), Offset(-w / 2, -h / 2), Size(w, h), CornerRadius(h / 2, h / 2), style = Stroke((if (hot) 3f else 1f) * d))
                            drawText(r.lay, topLeft = Offset(-r.lay.size.width / 2f, -r.lay.size.height / 2f), alpha = al)
                        }
                    }
                }
            }
            // taps and drags sit on a box that does not move, so they feel the same at any zoom
            Box(Modifier.fillMaxSize().pointerInput(ready) {
                detectTransformGestures { _, p, z, _ -> pan += p; k = (k * z).coerceIn(0.25f, 3f) }
            }.pointerInput(ready) {
                detectTapGestures { tap ->
                    val d = density; val c = Offset(size.width / 2f + pan.x, size.height / 2f + pan.y)
                    val hit = ready.asReversed().firstOrNull { r -> val w = r.w * d / 2f; val px = size.width / 2f + pan.x + (r.it.x * d) * k; val py = size.height / 2f + pan.y + (r.it.y * d) * k; kotlin.math.abs(tap.x - px) <= w * k && kotlin.math.abs(tap.y - py) <= 18f * d * k }
                    if (hit != null) {
                        val t = hit.it.t
                        if (t.kind == "p") { val (nid, ix) = t.id.split("#"); onOpen(nid, ix.toInt()) }
                        else if (t.kind == "f") { if (t.id != root) root = t.id } else onOpen(t.id, -1)
                    }
                }
            })
            if (results.isNotEmpty()) Column(Modifier.align(Alignment.TopStart).padding(horizontal = 16.dp, vertical = 4.dp).widthIn(max = 420.dp).fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState()).background(IT.dlg, RoundedCornerShape(14.dp)).border(1.dp, InkEdge, RoundedCornerShape(14.dp)).padding(4.dp)) {
                results.forEach { n -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                    query = ""
                    if (n.optString("k") == "f") root = n.optString("id") else onOpen(n.optString("id"), -1)
                }.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) { InkIcon(if (n.optString("k") == "f") "folder" else "note", 16.dp, IT.ink2); Spacer(Modifier.width(8.dp)); Column { Text(n.optString("name"), style = ix(14f)); Text(mmPath(nodes, n), style = ix(12f, color = InkMuted)) } } }
            }
            if (nodes.isEmpty()) Text("Nothing here yet. Make a note or folder first.", style = ix(13f, color = InkMuted), modifier = Modifier.align(Alignment.Center))
        }
    }
}

private fun mmPath(all: List<JSONObject>, x: JSONObject, d: Int = 0): String { val par = all.firstOrNull { it.optString("id") == x.optString("p") }; return if (par == null || d > 30) x.optString("name") else mmPath(all, par, d + 1) + "  ›  " + x.optString("name") }
private fun nodeW(t: MmT): Float = if (t.kind == "p") 64f else max(76f, min(t.name.length, 22) * 8f + 34f)
