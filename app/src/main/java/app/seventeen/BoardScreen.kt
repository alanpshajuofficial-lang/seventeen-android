package app.seventeen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class BoardLine(val name: String, val today: Int, val dk: String, val avg7: Int, val days: Int, val nc: Boolean, val me: Boolean, val uid: String = "", val sh: Int = 0, val ncd: Int = 0, val at: Double = 0.0, val ft: List<*>? = null, val fa: List<*>? = null) {
    /** the same line, moved along its forecast to this moment */
    fun at(now: Long, today: String) = if (dk != today) this else BoardLine(name, boardInterp(at, now, this.today, ft), dk, boardInterp(at, now, avg7, fa), days, nc, me, uid, sh, ncd)
}
class GroupBoard(val code: String, val name: String, val lines: List<BoardLine>, val error: String)

private fun lineOf(uid: String, d: com.google.firebase.firestore.DocumentSnapshot): BoardLine {
    val x = d.data ?: emptyMap()
    return BoardLine((x["name"] as? String) ?: "?", num(x["today"]).toInt(), (x["dk"] as? String) ?: "", num(x["avg7"]).toInt(), num(x["days"]).toInt(), x["nc"] == true, (x["u"] as? String) == uid || d.id.startsWith(uid), (x["u"] as? String) ?: d.id.substringBefore("_"), num(x["sh"]).toInt().coerceIn(0, 2), num(x["ncd"]).toInt(), num(x["at"]), x["ft"] as? List<*>, x["fa"] as? List<*>)
}

@Composable
fun BoardScreen(uid: String, header: @Composable () -> Unit = {}, onOpenGroups: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val slug = remember { (FirebaseAuth.getInstance().currentUser?.email ?: "").substringBefore("@") }
    var boards by remember { mutableStateOf<List<GroupBoard>?>(null) }
    var msg by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var sort by remember { mutableStateOf("avg") }
    var myAcct by remember { mutableStateOf<Map<String, Any?>>(emptyMap()) }
    var calOf by remember { mutableStateOf<Pair<CalTarget, BoardLine>?>(null) }

    var now by remember { mutableStateOf(Tm.now()) }
    LaunchedEffect(Unit) { while (true) { delay(5000); now = Tm.now() } } // people with a clock running keep climbing
    DisposableEffect(uid) { val l = Fast.listen(Repo.acctRef(uid)) { s, _ -> if (s != null) myAcct = s.data ?: emptyMap() }; onDispose { l.remove() } }
    val mine = ((myAcct["groups"] as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<*, *> }.mapNotNull { g -> (g["code"] as? String)?.let { c -> c to ((g["name"] as? String)?.ifBlank { null } ?: c) } }
    // my line first, then every group is listened to: a friend's new score shows the moment it arrives
    LaunchedEffect(uid, tick) { try { publishBoard(uid, slug); msg = "" } catch (e: Exception) { msg = "Your score could not be shared just now. It will be tried again." }; delay(30000); tick++ }
    var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(boards) { if (boards?.any { it.error.isNotEmpty() } == true) { delay(8000); again++ } }
    DisposableEffect(uid, mine, myAcct.isEmpty(), again) {
        val got = LinkedHashMap<String, GroupBoard>()
        fun show() { if (mine.all { got.containsKey(it.first) }) boards = mine.map { got[it.first]!! } }
        val regs = mine.map { (code, name) ->
            FirebaseFirestore.getInstance().collection("groups").document(code).collection("board").addSnapshotListener { s, e ->
                if (s != null) got[code] = GroupBoard(code, name, s.documents.map { lineOf(uid, it) }.filter { it.at <= 0 || Tm.now() - it.at < 30 * 86400000.0 }, "")
                else if (e != null) got[code] = GroupBoard(code, name, got[code]?.lines ?: emptyList(), "Could not read this group. It will be tried again.")
                show()
            }
        }
        if (myAcct.isNotEmpty()) show()
        onDispose { regs.forEach { it.remove() } }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = LocalTopInset.current, bottom = 100.dp)) {
        header()
        Column(Modifier.widthIn(max = 860.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy((androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * 0.024f).coerceIn(16f, 28f).dp)) {
        if (msg.isNotEmpty()) Text(msg, style = sx(13f, color = T.Waste))
        val b = boards
        if (b == null) return@Column
        if (b.isEmpty()) {
            Column(Modifier.fillMaxWidth().glass().padding(blockPad()), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.Start) {
                Syn("No group yet", 22f)
                Text("Start a group or join a friend’s with their code. Both are one tap away.", style = sx(13f, color = T.Ink3).copy(lineHeight = 18.85.sp))
                Cta("Open Profile", onOpenGroups, small = true)
            }
            return@Column
        }
        val today = todayKey()
        b.forEach { g0 ->
            val g = GroupBoard(g0.code, g0.name, g0.lines.map { it.at(now, today) }, g0.error)
            val lines = if (sort == "today") g.lines.sortedWith(compareByDescending<BoardLine> { it.dk == today }.thenByDescending { it.today }.thenByDescending { it.avg7 }) else g.lines.sortedWith(compareByDescending<BoardLine> { it.avg7 }.thenBy { it.name })
            val vw = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat()
            val phone = vw <= 559f
            Column(Modifier.fillMaxWidth().glass().padding(blockPad())) {
                // website .p-head: title + meta on the left, the 7-day / Today switch on the right (top aligned), 20 below
                Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(bottom = 20.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(if (phone) 10.dp else 12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Syn(g.name, if (phone) 20f else 22f)
                        Text(g.lines.size.toString() + (if (g.lines.size == 1) " person" else " people") + " · code " + g.code, style = sx(13f, color = T.Ink3), modifier = Modifier.padding(top = 6.dp))
                    }
                    Row(Modifier.border(1.dp, T.Edge, RoundedCornerShape(50)).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for ((k, l) in listOf("avg" to (if (phone) "7-day avg" else "7-day average"), "today" to "Today")) {
                            val on = sort == k
                            Box(Modifier.height(30.dp).background(if (on) Color(0xFFF4F5F8) else Color.Transparent, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).clickable { sort = k }.padding(horizontal = if (phone) 10.dp else 12.dp), contentAlignment = Alignment.Center) { Text(l, style = sx(13f, FontWeight.Medium, color = if (on) T.Dark else T.Ink2)) }
                        }
                    }
                }
                if (g.error.isNotEmpty()) Text(g.error, style = sx(12f, color = T.Danger), modifier = Modifier.padding(bottom = 8.dp))
                Column(Modifier.padding(bottom = 10.dp)) {
                    lines.forEachIndexed { i, l ->
                        val fresh = l.dk == today
                        val canCal = l.me || l.sh > 0
                        val top3 = i < 3
                        val sh14 = RoundedCornerShape(14.dp)
                        val tint = when (i) { 0 -> Color(0xFFF0C050); 1 -> Color(0xFFC8D2E4); 2 -> Color(0xFFD68E54); else -> null }
                        val tintA = when (i) { 0 -> 0.13f; 1 -> 0.10f; else -> 0.11f }
                        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge))
                        Row(Modifier.fillMaxWidth().clip(sh14)
                            .then(if (tint != null) Modifier.background(Brush.horizontalGradient(0f to tint.copy(alpha = tintA), 0.62f to tint.copy(alpha = 0f), 1f to Color.Transparent)) else Modifier)
                            .then(if (l.me) Modifier.background(Color(0x0DFFFFFF), sh14).border(1.dp, Color(0x1FFFFFFF), sh14) else Modifier)
                            .clickable {
                                if (canCal) calOf = CalTarget(l.me, l.uid, l.name, g.code, g.name, if (l.me) HistShare.level(myAcct) else l.sh) to l else Toasts.show(l.name + " has not shared a history calendar.")
                            }.padding(vertical = if (phone) 12.dp else 14.dp, horizontal = if (phone) 4.dp else 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (phone) 8.dp else 12.dp)) {
                            val rk = if (phone) 28.dp else 34.dp
                            Box(Modifier.width(if (phone) 32.dp else 38.dp), contentAlignment = Alignment.Center) {
                                val (c1, c2, c3, ink, ring) = when (i) {
                                    0 -> listOf(Color(0xFFFFF3C4), Color(0xFFECC15A), Color(0xFFB98A24), Color(0xFF2B1E03), Color(0x8CFFE496))
                                    1 -> listOf(Color(0xFFF7F9FC), Color(0xFFC3CAD6), Color(0xFF8F98A9), Color(0xFF1A202A), Color(0x80DCE3F0))
                                    2 -> listOf(Color(0xFFF8D6B4), Color(0xFFD58F55), Color(0xFF9A5A2B), Color(0xFF2B1606), Color(0x80ECAA74))
                                    else -> listOf(Color.Transparent, Color.Transparent, Color.Transparent, T.Ink3, Color.Transparent)
                                }
                                Box(Modifier.size(rk).then(if (top3) Modifier.background(Brush.linearGradient(0f to c1, 0.48f to c2, 1f to c3, start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset(rk.value * 0.5f * 3f, rk.value * 0.866f * 3f)), CircleShape).border(1.dp, ring, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
                                    Text("${i + 1}", style = sx(if (phone) 14f else 16f, if (top3) FontWeight.Bold else FontWeight.SemiBold, color = ink))
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(l.name + if (l.me) " (you)" else "", style = sx(15f, if (top3) FontWeight.SemiBold else FontWeight.Medium), modifier = Modifier.weight(1f, fill = false))
                                    if (canCal) Ico(Ic.Cal, 15.dp, T.Ink3.copy(alpha = 0.85f), 1.4f, modifier = Modifier.padding(start = 7.dp))
                                }
                                Text(l.days.toString() + " of 7 days tracked" + (if (l.ncd > 0) " · " + l.ncd + " no-cheat" else ""), style = sx(12f, color = T.Ink3))
                            }
                            Column(Modifier.width(if (phone) 48.dp else 64.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(if (fresh) l.today.toString() else "–", style = sx(if (phone) 20f else 24f, FontWeight.ExtraBold, Syne, spacing = if (phone) -0.4f else -0.48f).copy(lineHeight = (if (phone) 20f else 24f).sp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (l.nc && fresh) Box(Modifier.padding(end = 6.dp, bottom = 1.dp).size(7.dp).background(Color(0xFFFF8F4F), CircleShape))
                                    Text("today", style = sx(11f, color = T.Ink3))
                                }
                            }
                            Column(Modifier.width(if (phone) 62.dp else 76.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(l.avg7.toString(), style = sx(if (phone) 20f else 24f, FontWeight.ExtraBold, Syne, spacing = if (phone) -0.4f else -0.48f).copy(lineHeight = (if (phone) 20f else 24f).sp))
                                Text("7-day avg", style = sx(11f, color = T.Ink3))
                            }
                        }
                    }
                }
                Text("Copy invite for friends", style = sx(13f, color = T.Ink2).copy(textDecoration = TextDecoration.Underline), modifier = Modifier.padding(vertical = 6.dp).clickable {
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("invite", inviteText(g))); Toasts.show("Invite copied. Send it to your friends.")
                })
            }
        }
        Text("Tap a name with a calendar icon to see their history. The orange dot marks a no-cheat day: hours came only from the clock. The 7-day average counts days not tracked as 0. Scores update live, and keep climbing for anyone with a clock running.", style = sx(13f, color = T.Ink3).copy(lineHeight = 18.85.sp), modifier = Modifier.padding(top = 0.dp))
        calOf?.let { (t, l) -> CalendarSheet(t, if (!t.self && l.dk == today) l.today else null) { calOf = null } }
        }
    }
}

fun inviteText(g: GroupBoard) = "Join my Seventeen group \"" + g.name + "\" and let's compete.\nOpen https://progress-seventeen.netlify.app (or the Seventeen app), log in, then go to Profile, Leaderboard and enter this code:\n" + g.code

fun inviteText(name: String, code: String) = "Join my Seventeen group \"" + name + "\" and let's compete.\nOpen https://progress-seventeen.netlify.app (or the Seventeen app), log in, then go to Profile, Leaderboard and enter this code:\n" + code
