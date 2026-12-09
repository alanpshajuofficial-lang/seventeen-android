@file:Suppress("UNCHECKED_CAST")
package app.seventeen

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

/** The tiny Seventeen timer inside Ink (only if switched on in Seventeen settings): tap = pause or resume, double tap = next goal, triple tap = back to Seventeen. Drag it anywhere. */
@Composable
fun InkMiniTimer(uid: String, onClose: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val d = LocalDensity.current
    var acct by remember { mutableStateOf<Map<String, Any?>?>(null) }
    DisposableEffect(uid) { val l: ListenerRegistration = Repo.acctRef(uid).addSnapshotListener { s, _ -> if (s != null && s.exists()) acct = s.data }; onDispose { l.remove() } }
    val prefs = remember { ctx.getSharedPreferences("inkmini", 0) }
    val a = acct ?: return
    val on = (a["inkTmr"] as? Boolean) ?: prefs.getBoolean("on", false)
    if (!on) return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    val cfg = parseCfg(a["cfg"]); val sw = (a["sw"] as? Map<String, Any?>) ?: emptyMap()
    val timers = ((a["timers"] as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<String, Any?> }
    class Src(val kind: String, val o: Map<String, Any?>)
    val srcs = timers.map { Src("timer", it) } + Src("sw", sw)
    var last by remember { mutableStateOf<Pair<String, String>?>(null) }
    val run = srcs.firstOrNull { Clocks.linked(a, it.o) }
    if (run != null) last = run.kind to (run.o["id"] as? String ?: "")
    val src = run ?: last?.let { l -> srcs.firstOrNull { it.kind == l.first && (it.kind == "sw" || it.o["id"] == l.second) } } ?: return
    val all = cfg.cats.map { it.id to it.name } + (if (cfg.wasteOn) listOf(WASTE to "Wasted") else emptyList())
    val ci = all.indexOfFirst { it.first == src.o["cat"] }
    val running = src.o["running"] == true
    val secs = if (src.kind == "timer") (if (running) max(0.0, (num(src.o["endAt"]) - now) / 1000.0) else num(src.o["left"])) else (num(sw["base"]) + (if (running) now - num(sw["t0"]) else 0.0)) / 1000.0
    val name = if (ci >= 0) all[ci].second else if (src.kind == "timer") ((src.o["name"] as? String)?.ifEmpty { null } ?: "Timer") else "Stopwatch"
    val col = if (ci >= 0) catColor(ci, all[ci].first) else Color(0xFF9696A0)
    val dev = remember { Clocks.devId(ctx) }

    fun toggle() { scope.launch { try { if (src.kind == "timer") Clocks.act(uid, dev, if (running) "pause" else "start", "timer", src.o["id"] as? String ?: "") else Clocks.act(uid, dev, if (running) "pause" else "start", "sw", "sw", if (running) null else (sw["cat"] as? String)) } catch (e: Exception) { } } }
    fun next() {
        if (all.size < 2 || ci < 0) { android.widget.Toast.makeText(ctx, "There is no other goal to switch to.", android.widget.Toast.LENGTH_SHORT).show(); return }
        val nx = all[(ci + 1) % all.size]
        scope.launch { try { if (src.kind == "timer") ClockOps.setCat(uid, dev, src.o["id"] as? String ?: "", nx.first, running) else Clocks.act(uid, dev, "start", "sw", "sw", nx.first); android.widget.Toast.makeText(ctx, "Now counting toward " + nx.second + ".", android.widget.Toast.LENGTH_SHORT).show() } catch (e: Exception) { } }
    }
    val toggleNow by rememberUpdatedState({ toggle() }); val nextNow by rememberUpdatedState({ next() }); val closeNow by rememberUpdatedState(onClose)
    var hit by remember { mutableStateOf(false) }
    var px by remember { mutableFloatStateOf(prefs.getFloat("tx", .985f)) }; var py by remember { mutableFloatStateOf(prefs.getFloat("ty", .16f)) }
    var box by remember { mutableStateOf(androidx.compose.ui.unit.IntSize(1, 1)) }; var pill by remember { mutableStateOf(androidx.compose.ui.unit.IntSize(1, 1)) }
    var taps by remember { mutableIntStateOf(0) }; var job by remember { mutableStateOf<Job?>(null) }; var down by remember { mutableStateOf(false) }
    val m4 = with(d) { 4.dp.toPx() }
    BoxWithConstraints(Modifier.fillMaxSize().onSizeChanged { box = it }) {
        val ox = (m4 + px * max(0f, box.width - pill.width - 2 * m4)).roundToInt(); val oy = (m4 + py * max(0f, box.height - pill.height - 2 * m4)).roundToInt()
        Row(Modifier.offset { IntOffset(ox, oy) }.onSizeChanged { pill = it }.scale(if (hit) .94f else if (down) 1.06f else 1f).alpha(if (down || hit) .95f else if (running) .55f else .4f).clip(RoundedCornerShape(50)).background(Color(0x8C121216))
            .semantics { contentDescription = "Seventeen timer: tap to pause or resume, double tap for the next goal, triple tap to go back to Seventeen" }
            .pointerInput(Unit) { detectDragGestures(onDragStart = { down = true }, onDragEnd = { down = false; prefs.edit().putFloat("tx", px).putFloat("ty", py).apply() }, onDragCancel = { down = false }) { ch, drag ->
                ch.consume(); val ow = max(1f, box.width - pill.width - 2 * m4); val oh = max(1f, box.height - pill.height - 2 * m4)
                px = (px + drag.x / ow).coerceIn(0f, 1f); py = (py + drag.y / oh).coerceIn(0f, 1f) } }
            .pointerInput(Unit) { detectTapGestures(onPress = { down = true; tryAwaitRelease(); down = false }, onTap = {
                taps++; job?.cancel()
                if (taps >= 3) { taps = 0; hit = true; scope.launch { delay(160); hit = false }; closeNow() } else job = scope.launch { delay(290); val n = taps; taps = 0; hit = true; scope.launch { delay(160); hit = false }; if (n == 2) nextNow() else toggleNow() } }) }
            .padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(6.dp).alpha(if (running) 1f else .5f).background(col, androidx.compose.foundation.shape.CircleShape))
            Text(name.take(12), style = ix(11f, FontWeight.Medium, color = Color(0x9DFFFFFF)), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 64.dp))
            Text(hms(secs.toLong()), style = ix(11f, FontWeight.Bold, color = Color(0xD1FFFFFF)), modifier = Modifier.alpha(if (running) 1f else .6f))
        }
    }
}
