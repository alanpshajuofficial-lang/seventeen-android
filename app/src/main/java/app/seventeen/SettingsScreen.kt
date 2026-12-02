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
            if (s != null) acct = s.data ?: emptyMap()
            if (s != null && !filled) {
                val a = s.data ?: emptyMap()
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
        acct?.let { a ->
            TrackingSection(uid, a)
            RecurringSection(uid, a)
        }
    }
}


fun trimNum(d: Double): String = if (d == Math.floor(d)) d.toLong().toString() else d.toString()


@Composable
private fun NumField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, decimal: Boolean = true) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number), modifier = modifier)
}

@Composable
fun TrackingSection(uid: String, acct: Map<String, Any?>) {
    val scope = rememberCoroutineScope()
    val c = remember(acct["cfg"]) { parseCfg(acct["cfg"]) }
    var wasteOn by remember(c) { mutableStateOf(c.wasteOn) }
    var custom by remember(c) { mutableStateOf(c.custom) }
    var start by remember(c) { mutableStateOf(trimNum(c.rule.start)) }
    var r1 by remember(c) { mutableStateOf(trimNum(c.rule.r1)) }
    var z2 by remember(c) { mutableStateOf(trimNum(c.rule.z2)) }
    var r2 by remember(c) { mutableStateOf(trimNum(c.rule.r2)) }
    var idleOn by remember(c) { mutableStateOf(c.idleOn) }
    var idleMode by remember(c) { mutableStateOf(c.idleMode) }
    var at by remember(c) { mutableStateOf(c.idleAt) }
    var end by remember(c) { mutableStateOf(c.idleEnd) }
    var msg by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Tracking and rules", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Row(verticalAlignment = Alignment.CenterVertically) { Switch(checked = wasteOn, onCheckedChange = { wasteOn = it }); Text("  Track wasted time", color = T.Ink2) }
        if (wasteOn) {
            Text("Wasted time costs points once it passes a limit.", color = T.Ink3, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!custom) Button(onClick = {}) { Text("Standard") } else OutlinedButton(onClick = { custom = false }) { Text("Standard") }
                if (custom) Button(onClick = {}) { Text("Custom") } else OutlinedButton(onClick = { custom = true }) { Text("Custom") }
            }
            if (!custom) Text("Standard: no cost for the first ${trimNum(c.rule.start)} hours, then 1 point every ${trimNum(c.rule.r1)} minutes, and after ${trimNum(c.rule.z2)} hours 1 point every ${trimNum(c.rule.r2)} minutes.", color = T.Ink3, fontSize = 12.sp)
            else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { NumField(start, { start = it }, "Free hours", Modifier.weight(1f)); NumField(r1, { r1 = it }, "1 point every (min)", Modifier.weight(1f), false) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { NumField(z2, { z2 = it }, "Faster after (h)", Modifier.weight(1f)); NumField(r2, { r2 = it }, "1 point every (min)", Modifier.weight(1f), false) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) { Switch(checked = idleOn, onCheckedChange = { idleOn = it }); Text("  Count idle time as wasted", color = T.Ink2) }
        if (idleOn) {
            Text("Time in your day when no timer runs counts as wasted.", color = T.Ink3, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (idleMode == "first") Button(onClick = {}) { Text("After my first timer") } else OutlinedButton(onClick = { idleMode = "first" }) { Text("After my first timer") }
                if (idleMode == "time") Button(onClick = {}) { Text("From a set time") } else OutlinedButton(onClick = { idleMode = "time" }) { Text("From a set time") }
            }
            if (idleMode == "time") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(at, { at = it }, label = { Text("Start (HH:MM)") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(end, { end = it }, label = { Text("End (HH:MM, optional)") }, singleLine = true, modifier = Modifier.weight(1f))
            }
        }
        if (msg.isNotEmpty()) Text(msg, color = if (ok) T.Good else T.Danger, fontSize = 13.sp)
        Button(onClick = {
            val hh = Regex("^\\d{2}:\\d{2}$")
            if (idleOn && idleMode == "time" && !hh.matches(at)) { ok = false; msg = "Write the start time like 05:00."; return@Button }
            if (idleOn && idleMode == "time" && end.isNotEmpty() && !hh.matches(end)) { ok = false; msg = "Write the end time like 23:00, or leave it empty."; return@Button }
            scope.launch {
                try {
                    saveTracking(uid, todayKey(), wasteOn, custom, start.toDoubleOrNull() ?: 5.0, (r1.toDoubleOrNull() ?: 12.0).toInt(), z2.toDoubleOrNull() ?: 8.0, (r2.toDoubleOrNull() ?: 6.0).toInt(), idleOn, idleMode, if (hh.matches(at)) at else "05:00", if (idleMode == "time" && hh.matches(end)) end else "")
                    ok = true; msg = "Saved. It shows on the website too."
                } catch (e: Exception) { ok = false; msg = (e.message ?: "Could not save.").take(160) }
            }
        }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Save") }
    }
}

private val DOW = listOf("S", "M", "T", "W", "T", "F", "S")

@Suppress("UNCHECKED_CAST")
@Composable
fun RecurringSection(uid: String, acct: Map<String, Any?>) {
    val scope = rememberCoroutineScope()
    val list = (acct["recurring"] as? List<*>)?.mapNotNull { it as? Map<String, Any?> } ?: emptyList()
    var text by remember { mutableStateOf("") }
    var weight by remember { mutableStateOf("5") }
    var counter by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf("10") }
    var sched by remember { mutableStateOf("d") }
    val days = remember { mutableStateListOf<Int>() }
    var every by remember { mutableStateOf("3") }
    var msg by remember { mutableStateOf("") }
    fun label(r: Map<String, Any?>): String {
        val wd = (r["wd"] as? List<*>)?.map { num(it).toInt() }
        val names = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        return if (wd != null && wd.isNotEmpty()) "Every " + wd.sortedBy { (it + 6) % 7 }.joinToString(", ") { names[it] } else if (num(r["n"]) >= 2) "Every ${num(r["n"]).toInt()} days" else "Every day"
    }
    Column(Modifier.fillMaxWidth().card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Repeating items", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Text("Things you do again and again. They land in Today's checklist on the days they are due.", color = T.Ink3, fontSize = 12.sp)
        list.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text((r["text"] as? String).orEmpty())
                    Text(label(r) + " · worth ${trimNum(num(r["weight"]))}" + (if (r["kind"] == "counter") " · count to ${num(r["target"]).toInt()}" else ""), color = T.Ink3, fontSize = 12.sp)
                }
                TextButton(onClick = { scope.launch { try { saveRecurring(uid, list.filter { it["id"] != r["id"] }); msg = "Removed. Today's checklist keeps it." } catch (e: Exception) { msg = "Could not save: " + (e.message ?: "").take(100) } } }) { Text("Remove", color = T.Danger) }
            }
        }
        if (list.size >= 10) Text("You have 10 repeating items, the most there is room for.", color = T.Ink3, fontSize = 12.sp)
        else {
            OutlinedTextField(text, { text = it }, label = { Text(if (counter) "e.g. 30 pull-ups" else "e.g. Wash the dishes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                NumField(weight, { weight = it }, "Worth", Modifier.weight(1f))
                if (counter) NumField(target, { target = it }, "Count to", Modifier.weight(1f), false)
                Switch(checked = counter, onCheckedChange = { counter = it }); Text(" Counter", color = T.Ink3, fontSize = 12.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((k, l) in listOf("d" to "Every day", "w" to "Some days", "n" to "Every N days")) if (sched == k) Button(onClick = {}, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(l, fontSize = 12.sp) } else OutlinedButton(onClick = { sched = k }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(l, fontSize = 12.sp) }
            }
            if (sched == "w") Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (d in listOf(1, 2, 3, 4, 5, 6, 0)) { val on = days.contains(d); if (on) Button(onClick = { days.remove(d) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(38.dp)) { Text(DOW[d]) } else OutlinedButton(onClick = { days.add(d) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(38.dp)) { Text(DOW[d]) } }
            }
            if (sched == "n") NumField(every, { every = it }, "Every how many days (2 to 365)", Modifier.fillMaxWidth(), false)
            if (msg.isNotEmpty()) Text(msg, color = T.Ink2, fontSize = 13.sp)
            Button(onClick = {
                val tx = text.replace(Regex("\\s+"), " ").trim()
                if (tx.isEmpty()) { msg = "Write the item first."; return@Button }
                val tg = if (counter) (target.toIntOrNull() ?: 0) else 0
                if (counter && tg < 1) { msg = "Give the counter a target of at least 1."; return@Button }
                val m = mutableMapOf<String, Any?>("id" to "r" + java.util.UUID.randomUUID().toString().replace("-", "").take(8), "kind" to (if (counter) "counter" else "task"), "text" to tx.take(80),
                    "weight" to (Math.round((weight.toDoubleOrNull()?.takeIf { it > 0 } ?: 5.0) * 2) / 2.0).coerceIn(0.5, 100.0), "target" to tg.coerceIn(0, 9999).toLong())
                if (sched == "w" && days.isNotEmpty() && days.size < 7) m["wd"] = days.sorted().map { it.toLong() }
                else if (sched == "n") { val n = every.toIntOrNull() ?: 0; if (n !in 2..365) { msg = "Pick a number from 2 to 365."; return@Button }; m["n"] = n.toLong(); m["from"] = todayKey() }
                text = ""
                scope.launch {
                    try { val nl = list + m; saveRecurring(uid, nl); applyRecurring(uid, acct + ("recurring" to nl), todayKey()); msg = "Added. " + label(m) + "." }
                    catch (e: Exception) { msg = "Could not save: " + (e.message ?: "").take(100) }
                }
            }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Add repeating item") }
        }
    }
}
