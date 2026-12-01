package app.seventeen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.FirebaseFirestore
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
    var boards by remember { mutableStateOf<List<GroupBoard>?>(null) }
    var msg by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(uid, tick) {
        try {
            val a = Repo.acctRef(uid).get().await().data ?: emptyMap()
            boards = loadBoards(uid, a, todayKey()); msg = ""
        } catch (e: Exception) { msg = "Could not load the board: " + (e.message ?: "").take(120) }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Groups you joined on the website", color = Color(0xFF9A9AA5), fontSize = 12.sp, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { tick++ }) { Text("Refresh") }
        }
        if (msg.isNotEmpty()) Text(msg, color = Color(0xFFFF7A7A))
        val b = boards
        if (b == null) { if (msg.isEmpty()) Text("Loading…", color = Color(0xFF9A9AA5)); return@Column }
        if (b.isEmpty()) { Text("You are not in a group yet. Join or make one on the website (Profile), and it shows here.", color = Color(0xFF9A9AA5)); return@Column }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(b, key = { it.code }) { g ->
                Column(Modifier.fillMaxWidth().background(Color(0xFF111114), RoundedCornerShape(16.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(g.name, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                    if (g.error.isNotEmpty()) Text(g.error, color = Color(0xFFFF7A7A), fontSize = 12.sp)
                    g.lines.forEachIndexed { i, l ->
                        val fresh = l.dk == todayKey()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${i + 1}", color = Color(0xFF9A9AA5), modifier = Modifier.width(26.dp))
                            Column(Modifier.weight(1f)) {
                                Text(l.name + if (l.me) " (you)" else "", fontWeight = if (l.me) FontWeight.Bold else FontWeight.Normal)
                                Text("7-day average ${l.avg7}" + (if (l.nc) " · no-cheat" else ""), color = Color(0xFF9A9AA5), fontSize = 12.sp)
                            }
                            Text(if (fresh) l.today.toString() else "–", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (fresh) Color(0xFF7C9CFF) else Color(0xFF55555F))
                        }
                    }
                    Text("A score shows once that person has opened Seventeen today.", color = Color(0xFF55555F), fontSize = 11.sp)
                }
            }
        }
    }
}
