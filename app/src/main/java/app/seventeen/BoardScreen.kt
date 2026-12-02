package app.seventeen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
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

class BoardLine(val name: String, val today: Int, val dk: String, val avg7: Int, val days: Int, val nc: Boolean, val me: Boolean)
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
                BoardLine((x["name"] as? String) ?: "?", num(x["today"]).toInt(), (x["dk"] as? String) ?: "", num(x["avg7"]).toInt(), num(x["days"]).toInt(), x["nc"] == true, (x["u"] as? String) == uid || d.id.startsWith(uid))
            }.sortedWith(compareByDescending<BoardLine> { it.dk == todayK }.thenByDescending { if (it.dk == todayK) it.today else it.avg7 }.thenByDescending { it.avg7 })
            GroupBoard(code, gname, lines, "")
        } catch (e: Exception) { GroupBoard(code, gname, emptyList(), "Could not read this group: " + (e.message ?: "").take(100)) }
    }
}

@Composable
fun BoardScreen(uid: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val slug = remember { (FirebaseAuth.getInstance().currentUser?.email ?: "").substringBefore("@") }
    var boards by remember { mutableStateOf<List<GroupBoard>?>(null) }
    var msg by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var showNew by remember { mutableStateOf(false) }
    var showJoin by remember { mutableStateOf(false) }
    var txt by remember { mutableStateOf("") }
    var leave by remember { mutableStateOf<GroupBoard?>(null) }
    var sort by remember { mutableStateOf("avg") }

    LaunchedEffect(uid, tick) {
        try {
            try { publishBoard(uid, slug) } catch (e: Exception) { msg = "Your score could not be shared: " + (e.message ?: "").take(100) }
            val a = Repo.acctRef(uid).get().await().data ?: emptyMap()
            boards = loadBoards(uid, a, todayKey()); if (!msg.startsWith("Your")) msg = ""
        } catch (e: Exception) { msg = "Could not load the board: " + (e.message ?: "").take(120) }
    }
    // while the board is open, my line is refreshed and everybody's is re-read every 20 seconds
    LaunchedEffect(uid) { while (true) { delay(20000); tick++ } }

    fun invite(g: GroupBoard) = "Join my Seventeen group \"" + g.name + "\" and let's compete.\nOpen https://progress-seventeen.netlify.app (or the Seventeen app), log in, then go to Leaderboard and enter this code: " + g.code
    fun share(g: GroupBoard) {
        val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, invite(g)) }
        ctx.startActivity(Intent.createChooser(i, "Send the invite").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { txt = ""; showNew = true }) { Text("Start group") }
            OutlinedButton(onClick = { txt = ""; showJoin = true }) { Text("Join with code") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { tick++ }) { Text("Refresh", color = T.Ink2) }
        }
        Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(sort == "avg", { sort = "avg" }, label = { Text("7-day average") })
            FilterChip(sort == "today", { sort = "today" }, label = { Text("Today") })
        }
        if (msg.isNotEmpty()) Text(msg, color = T.Danger, fontSize = 13.sp)
        val b = boards
        if (b == null) { if (msg.isEmpty()) Text("Loading…", color = T.Ink3); return@Column }
        if (b.isEmpty()) { Text("You are not in a group yet. Start one and send the code to your friends, or join theirs.", color = T.Ink3); return@Column }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(b, key = { _, g -> g.code }) { _, g ->
                val today = todayKey()
                val lines = if (sort == "today") g.lines.sortedWith(compareByDescending<BoardLine> { it.dk == today }.thenByDescending { it.today }) else g.lines.sortedByDescending { it.avg7 }
                Column(Modifier.fillMaxWidth().card().padding(16.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(g.name, fontWeight = FontWeight.SemiBold, fontSize = 18.sp); Text(g.code, color = T.Ink3, fontSize = 11.sp) }
                        TextButton(onClick = {
                            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("invite", invite(g))); msg = "Invite copied."
                        }) { Text("Copy", color = T.Ink2) }
                        TextButton(onClick = { share(g) }) { Text("Send", color = T.C1) }
                        TextButton(onClick = { leave = g }) { Text("Leave", color = T.Ink3) }
                    }
                    if (g.error.isNotEmpty()) Text(g.error, color = T.Danger, fontSize = 12.sp)
                    lines.forEachIndexed { i, l ->
                        val fresh = l.dk == today
                        val shown = if (sort == "today") (if (fresh) l.today.toString() else "–") else l.avg7.toString()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(26.dp).background(if (i == 0) T.C1 else T.Tile, CircleShape), contentAlignment = Alignment.Center) { Text("${i + 1}", color = if (i == 0) androidx.compose.ui.graphics.Color.Black else T.Ink3, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(l.name + if (l.me) " (you)" else "", fontWeight = if (l.me) FontWeight.Bold else FontWeight.Normal)
                                Text((if (sort == "today") "7-day average ${l.avg7}" else "Today " + (if (fresh) l.today.toString() else "–")) + (if (l.nc) " · no-cheat" else ""), color = T.Ink3, fontSize = 12.sp)
                            }
                            GradText(shown, 24f)
                        }
                    }
                    Text("Only the name, today's score and the 7-day average are shared, and only with people who have the code.", color = T.Ink3, fontSize = 11.sp)
                }
            }
        }
    }

    if (showNew) AlertDialog(onDismissRequest = { showNew = false }, title = { Text("Start a group") }, text = {
        OutlinedTextField(txt, { txt = it.take(30) }, label = { Text("Group name, e.g. ACCA gang") }, singleLine = true)
    }, confirmButton = { TextButton(onClick = {
        val n = txt.replace(Regex("\\s+"), " ").trim().take(30)
        if (n.isNotEmpty()) { showNew = false; scope.launch {
            try {
                val code = newGroupCode()
                var full = false
                changeGroups(uid) { l -> if (l.size >= 5) full = true else l.add(mutableMapOf("code" to code, "name" to n)) }
                if (full) msg = "You are in 5 groups, the most for now." else { msg = "Group started. Tap Send to share the code."; tick++ }
            } catch (e: Exception) { msg = "Could not start the group: " + (e.message ?: "").take(100) }
        } }
    }) { Text("Start") } }, dismissButton = { TextButton(onClick = { showNew = false }) { Text("Cancel") } })

    if (showJoin) AlertDialog(onDismissRequest = { showJoin = false }, title = { Text("Join with a code") }, text = {
        OutlinedTextField(txt, { txt = it }, label = { Text("Code, e.g. S17-AB12CD34EF") }, singleLine = true)
    }, confirmButton = { TextButton(onClick = {
        val code = parseGroupCode(txt)
        showJoin = false
        if (code.isEmpty()) msg = "That does not look like a group code. It starts with S17-."
        else scope.launch {
            try {
                var already = false; var full = false
                changeGroups(uid) { l -> if (l.any { it["code"] == code }) already = true else if (l.size >= 5) full = true else l.add(mutableMapOf("code" to code, "name" to "")) }
                msg = if (already) "You are already in that group." else if (full) "You are in 5 groups, the most for now." else "Joined."
                tick++
            } catch (e: Exception) { msg = "Could not join: " + (e.message ?: "").take(100) }
        }
    }) { Text("Join") } }, dismissButton = { TextButton(onClick = { showJoin = false }) { Text("Cancel") } })

    leave?.let { g -> AlertDialog(onDismissRequest = { leave = null }, title = { Text("Leave ${g.name}?") }, text = { Text("You will disappear from its board. You can join again with the code.") }, confirmButton = {
        TextButton(onClick = { leave = null; scope.launch {
            try { changeGroups(uid) { l -> l.removeAll { it["code"] == g.code } }; publishBoard(uid, slug); msg = "You left the group."; tick++ } catch (e: Exception) { msg = "Could not leave: " + (e.message ?: "").take(100) }
        } }) { Text("Leave") }
    }, dismissButton = { TextButton(onClick = { leave = null }) { Text("Stay") } }) }
}
