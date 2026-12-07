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

class BoardLine(val name: String, val today: Int, val dk: String, val avg7: Int, val days: Int, val nc: Boolean, val me: Boolean, val uid: String = "", val sh: Int = 0)
class GroupBoard(val code: String, val name: String, val lines: List<BoardLine>, val error: String)

suspend fun loadBoards(uid: String, acct: Map<String, Any?>, todayK: String): List<GroupBoard> {
    val db = FirebaseFirestore.getInstance()
    val groups = (acct["groups"] as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()
    return groups.mapNotNull { g ->
        val code = g["code"] as? String ?: return@mapNotNull null
        val gname = (g["name"] as? String)?.ifBlank { null } ?: code
        try {
            val snap = db.collection("groups").document(code).collection("board").get().await()
            val lines = snap.documents.map { d ->
                val x = d.data ?: emptyMap()
                BoardLine((x["name"] as? String) ?: "?", num(x["today"]).toInt(), (x["dk"] as? String) ?: "", num(x["avg7"]).toInt(), num(x["days"]).toInt(), x["nc"] == true, (x["u"] as? String) == uid || d.id.startsWith(uid), (x["u"] as? String) ?: d.id.substringBefore("_"), num(x["sh"]).toInt().coerceIn(0, 2))
            }.sortedWith(compareByDescending<BoardLine> { it.dk == todayK }.thenByDescending { if (it.dk == todayK) it.today else it.avg7 }.thenByDescending { it.avg7 })
            GroupBoard(code, gname, lines, "")
        } catch (e: Exception) { GroupBoard(code, gname, emptyList(), "Could not read this group: " + (e.message ?: "").take(100)) }
    }
}

@Composable
fun BoardScreen(uid: String, onOpenGroups: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val slug = remember { (FirebaseAuth.getInstance().currentUser?.email ?: "").substringBefore("@") }
    var boards by remember { mutableStateOf<List<GroupBoard>?>(null) }
    var msg by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var sort by remember { mutableStateOf("avg") }
    var myAcct by remember { mutableStateOf<Map<String, Any?>>(emptyMap()) }
    var calOf by remember { mutableStateOf<Pair<CalTarget, BoardLine>?>(null) }

    LaunchedEffect(uid, tick) {
        try {
            try { publishBoard(uid, slug) } catch (e: Exception) { msg = "Your score could not be shared just now. It will retry when you reopen the page." }
            val a = Repo.acctRef(uid).get().await().data ?: emptyMap()
            myAcct = a
            boards = loadBoards(uid, a, todayKey()); if (!msg.startsWith("Your")) msg = ""
        } catch (e: Exception) { msg = "Could not load the latest scores. They will appear when the connection is back." }
    }
    // while the board is open, my line is refreshed and everybody's is re-read every 20 seconds
    LaunchedEffect(uid) { while (true) { delay(20000); tick++ } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 100.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (msg.isNotEmpty()) Text(msg, style = sx(13f, color = T.Waste))
        val b = boards
        if (b == null) { if (msg.isEmpty()) Text("Loading…", style = sx(14f, color = T.Ink3)); return@Column }
        if (b.isEmpty()) {
            Column(Modifier.fillMaxWidth().glass().padding(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Syn("No group yet", 24f)
                Text("Start a group or join a friend's with their code. Both are one tap away.", style = sx(14f, color = T.Ink2))
                Box(Modifier.padding(top = 6.dp)) { Cta("Open Profile", onOpenGroups, small = true) }
            }
            return@Column
        }
        val today = todayKey()
        b.forEach { g ->
            val lines = if (sort == "today") g.lines.sortedWith(compareByDescending<BoardLine> { it.dk == today }.thenByDescending { it.today }.thenByDescending { it.avg7 }) else g.lines.sortedWith(compareByDescending<BoardLine> { it.avg7 }.thenBy { it.name })
            Column(Modifier.fillMaxWidth().glass().padding(horizontal = 20.dp, vertical = 22.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Syn(g.name, 22f)
                        Text(g.lines.size.toString() + (if (g.lines.size == 1) " person" else " people") + " · code " + g.code, style = sx(12f, color = T.Ink3, family = Plex), modifier = Modifier.padding(top = 6.dp))
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.border(1.dp, T.Edge, RoundedCornerShape(50)).padding(3.dp).align(Alignment.End)) {
                    for ((k, l) in listOf("avg" to "7-day avg", "today" to "Today")) {
                        val on = sort == k
                        Box(Modifier.height(34.dp).background(if (on) Color(0xFFF4F5F8) else Color.Transparent, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).clickable { sort = k }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) { Text(l, style = sx(13f, FontWeight.Medium, color = if (on) T.Dark else T.Ink2)) }
                    }
                }
                if (g.error.isNotEmpty()) Text(g.error, style = sx(12f, color = T.Danger), modifier = Modifier.padding(top = 8.dp))
                Column(Modifier.padding(top = 10.dp)) {
                    lines.forEachIndexed { i, l ->
                        val fresh = l.dk == today
                        val medal = when (i) { 0 -> Color(0xFFE9C46A); 1 -> Color(0xFFC9CED8); 2 -> Color(0xFFD08A5B); else -> null }
                        val canCal = l.me || l.sh > 0
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable {
                            if (canCal) calOf = CalTarget(l.me, l.uid, l.name, g.code, g.name, if (l.me) HistShare.level(myAcct) else l.sh) to l else Toasts.show(l.name + " has not shared a history calendar.")
                        }.padding(vertical = 14.dp).then(if (l.me) Modifier.background(Color(0x0DFFFFFF), RoundedCornerShape(16.dp)).padding(horizontal = 8.dp) else Modifier), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(34.dp).then(if (medal != null) Modifier.background(Brush.linearGradient(listOf(medal.copy(alpha = 0.95f), medal.copy(alpha = 0.55f))), CircleShape) else Modifier.border(1.dp, T.Edge2, CircleShape)), contentAlignment = Alignment.Center) {
                                Text("${i + 1}", style = sx(14f, FontWeight.Bold, Syne, if (medal != null) T.Dark else T.Ink2))
                            }
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(l.name + if (l.me) " (you)" else "", style = sx(16f, FontWeight.SemiBold), modifier = Modifier.weight(1f, fill = false))
                                    if (canCal) Ico(Ic.Cal, 13.dp, T.Ink3, 1.4f, modifier = Modifier.padding(start = 7.dp))
                                }
                                Text(l.days.toString() + " of 7 days tracked", style = sx(12f, color = T.Ink3), modifier = Modifier.padding(top = 2.dp))
                            }
                            Column(Modifier.padding(start = 8.dp), horizontalAlignment = Alignment.End) {
                                Text(if (fresh) l.today.toString() else "–", style = sx(22f, FontWeight.ExtraBold, Syne))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (l.nc && fresh) Box(Modifier.padding(end = 4.dp).size(6.dp).background(T.C2, CircleShape))
                                    Text("today", style = sx(11f, color = T.Ink3))
                                }
                            }
                            Column(Modifier.width(66.dp), horizontalAlignment = Alignment.End) {
                                Text(l.avg7.toString(), style = sx(22f, FontWeight.ExtraBold, Syne))
                                Text("7-day avg", style = sx(11f, color = T.Ink3))
                            }
                        }
                        if (i < lines.size - 1) Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge))
                    }
                }
                Text("Copy invite for friends", style = sx(13f, color = T.C1).copy(textDecoration = TextDecoration.Underline), modifier = Modifier.padding(top = 14.dp).clickable {
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("invite", inviteText(g))); Toasts.show("Invite copied. Send it to your friends.")
                })
            }
        }
        Text("Tap a name with a calendar icon to see their history. The orange dot marks a no-cheat day: hours came only from the clock. The 7-day average counts days not tracked as 0. Scores update on their own while this page is open.", style = sx(12f, color = T.Ink3), modifier = Modifier.padding(horizontal = 4.dp))
        calOf?.let { (t, l) -> CalendarSheet(t, if (!t.self && l.dk == today) l.today else null) { calOf = null } }
    }
}

fun inviteText(g: GroupBoard) = "Join my Seventeen group \"" + g.name + "\" and let's compete.\nOpen https://progress-seventeen.netlify.app (or the Seventeen app), log in, then go to Profile, Leaderboard and enter this code:\n" + g.code

fun inviteText(name: String, code: String) = "Join my Seventeen group \"" + name + "\" and let's compete.\nOpen https://progress-seventeen.netlify.app (or the Seventeen app), log in, then go to Profile, Leaderboard and enter this code:\n" + code
