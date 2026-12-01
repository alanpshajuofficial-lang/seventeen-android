package app.seventeen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch

class CatEdit(val id: String, name: String, hours: String, weight: String) {
    var name by mutableStateOf(name); var hours by mutableStateOf(hours); var weight by mutableStateOf(weight)
}

@Composable
fun SettingsScreen(uid: String) {
    val scope = rememberCoroutineScope()
    var acct by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var msg by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(false) }
    val cats = remember { mutableStateListOf<CatEdit>() }
    var chk by remember { mutableStateOf("40") }
    var nc by remember { mutableStateOf(false) }
    var filled by remember { mutableStateOf(false) }
    DisposableEffect(uid) {
        val l: ListenerRegistration = Repo.acctRef(uid).addSnapshotListener { s, _ ->
            if (s != null && !filled) {
                val a = s.data ?: emptyMap(); acct = a
                val c = parseCfg(a["cfg"])
                cats.clear(); c.cats.forEach { cats.add(CatEdit(it.id, it.name, trimNum(it.hours), trimNum(it.weight))) }
                chk = c.chk.toInt().toString(); nc = a["ncDefault"] == true; filled = true
            }
        }
        onDispose { l.remove() }
    }
    if (!filled) { Text("Loading…", color = Color(0xFF9A9AA5)); return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.fillMaxWidth().card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Your goals", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            Text("Hours is the daily target. Weight is how much of the score it is worth, compared with the others. Changes apply from today, older days keep their old rules.", color = Color(0xFF9A9AA5), fontSize = 12.sp)
            cats.forEachIndexed { i, c ->
                OutlinedTextField(c.name, { c.name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(c.hours, { c.hours = it }, label = { Text("Hours a day") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(c.weight, { c.weight = it }, label = { Text("Weight") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    if (cats.size > 1) TextButton(onClick = { cats.removeAt(i) }) { Text("Remove", color = Color(0xFFFF7A7A)) }
                }
            }
            if (cats.size < 4) OutlinedButton(onClick = { cats.add(CatEdit("c" + java.util.UUID.randomUUID().toString().replace("-", "").take(6), "New goal", "1", "1")) }) { Text("Add a goal (${cats.size} of 4)") }
            else Text("You have the most goals allowed (4). Remove one to add another.", color = Color(0xFF9A9AA5), fontSize = 12.sp)
        }
        Column(Modifier.fillMaxWidth().card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Checklist", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            OutlinedTextField(chk, { chk = it }, label = { Text("Checklist points (10 to 90)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(checked = nc, onCheckedChange = { nc = it }); Text("  No-cheat by default", color = Color(0xFF9A9AA5)) }
        }
        if (msg.isNotEmpty()) Text(msg, color = if (ok) Color(0xFF7CE0A0) else Color(0xFFFF7A7A))
        Button(onClick = {
            val outCats = cats.map { c ->
                mapOf("id" to c.id, "name" to c.name.replace(Regex("\\s+"), " ").trim().take(24), "hours" to (c.hours.toDoubleOrNull() ?: 1.0).coerceIn(0.25, 16.0), "weight" to (c.weight.toDoubleOrNull() ?: 1.0).coerceIn(0.5, 20.0))
            }.filter { (it["name"] as String).isNotEmpty() }
            if (outCats.isEmpty()) { ok = false; msg = "Give at least one goal a name."; return@Button }
            val c = (chk.toIntOrNull() ?: 40).coerceIn(10, 90)
            scope.launch {
                try { saveSettings(uid, todayKey(), outCats, c, nc); ok = true; msg = "Saved. It shows on the website too." }
                catch (e: Exception) { ok = false; msg = (e.message ?: "Could not save.").take(160) }
            }
        }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Save") }
    }
}

fun trimNum(d: Double): String = if (d == Math.floor(d)) d.toLong().toString() else d.toString()
