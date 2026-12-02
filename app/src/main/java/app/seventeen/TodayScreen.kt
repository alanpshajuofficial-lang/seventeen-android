package app.seventeen

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlin.math.max
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.google.firebase.firestore.ListenerRegistration

private val CardC = Color(0xFF111114)
private val MuteC = Color(0xFF9A9AA5)
private val AccentC = Color(0xFF7C9CFF)
private val Bad = Color(0xFFFF7A7A)

@Suppress("UNCHECKED_CAST")
private fun mapOfAny(v: Any?): Map<String, Any?> = (v as? Map<String, Any?>) ?: emptyMap()

@Suppress("UNCHECKED_CAST")
@Composable
fun TodayScreen(uid: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dev = remember { Clocks.devId(ctx) }
    val slug = remember { (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.email ?: "").substringBefore("@") }
    val key by produceState(todayKey()) { while (true) { delay(30000); value = todayKey() } }
    var acct by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var day by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var dayLoaded by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var addFor by remember { mutableStateOf<String?>(null) }

    DisposableEffect(uid, key) {
        val l1: ListenerRegistration = Repo.acctRef(uid).addSnapshotListener { s, e -> if (s != null) acct = s.data ?: emptyMap() else if (e != null) msg = "Could not read your account: " + (e.message ?: "").take(120) }
        val l2: ListenerRegistration = Repo.dayRef(uid, key).addSnapshotListener { s, e -> if (s != null) { day = s.data; dayLoaded = true } else if (e != null) msg = "Could not read today: " + (e.message ?: "").take(120) }
        onDispose { l1.remove(); l2.remove() }
    }

    fun act(op: String, kind: String, id: String, cat: String? = null) {
        scope.launch { try { Clocks.act(uid, dev, op, kind, id, cat); msg = "" } catch (e: Exception) { msg = "Could not save: " + (e.message ?: "").take(120) } }
    }

    val a = acct
    val swMap = mapOfAny(a?.get("sw"))
    val timerList = ((a?.get("timers") as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<String, Any?> }
    val anyRunning = a != null && (swMap["running"] == true || timerList.any { it["running"] == true })

    // One tick a second while any clock runs (here or on another device); slower otherwise.
    LaunchedEffect(anyRunning) {
        while (true) { now = System.currentTimeMillis(); delay(if (anyRunning) 1000 else 15000) }
    }
    // Keeps the hours of clocks started on this phone safe in the cloud every 30 seconds, and ends timers that ran out.
    LaunchedEffect(a != null, anyRunning) {
        var lastPub = 0L
        while (anyRunning) {
            delay(30000)
            val cur = acct ?: continue
            val t = System.currentTimeMillis()
            try { Clocks.saveRunning(uid, dev, cur, t); msg = "" } catch (e: Exception) { msg = "Could not save the timer: " + (e.message ?: "").take(120) }
            if (t - lastPub >= 60000) { lastPub = t; try { publishBoard(uid, slug) } catch (e: Exception) { } }
        }
    }
    val finishing = remember { mutableSetOf<String>() }
    LaunchedEffect(now / 1000) {
        for (t in timerList) if (t["running"] == true && num(t["endAt"]) > 0 && now >= num(t["endAt"]) && (t["dev"] == dev || now >= num(t["endAt"]) + 20000)) {
            val fk = (t["id"] as? String ?: "") + "@" + num(t["endAt"]).toLong()
            if (!finishing.add(fk)) continue
            try { Clocks.act(uid, dev, "finish", "timer", t["id"] as? String ?: "") } catch (e: Exception) { finishing.remove(fk) }
        }
    }

    LaunchedEffect(acct != null, dayLoaded, key) {
        val a0 = acct ?: return@LaunchedEffect
        if (!dayLoaded) return@LaunchedEffect
        try {
            applyRecurring(uid, a0, key)
            val c0 = parseCfg(a0["cfg"])
            if (c0.wasteOn && c0.idleOn && c0.idleMode == "time" && day?.get("win") == null) ensureWin(uid, a0, key, maxOf(atTime(key, c0.idleAt), c0.idleSince.toLong()))
        } catch (e: Exception) { }
    }
    if (a == null || !dayLoaded) { Text(if (msg.isEmpty()) "Loading today…" else msg, color = if (msg.isEmpty()) MuteC else Bad); return }
    val cfg = cfgAt(a, key, key)
    val liveDay = Clocks.withLive(day, a, key, now)
    val bd = breakdownAt(liveDay, cfg, now)
    val locked = day?.get("nc") == true
    val cats = cfg.cats.map { it.id to it.name } + (if (cfg.wasteOn) listOf(WASTE to "Wasted") else emptyList())
    val swRunning = swMap["running"] == true
    val swCat = (swMap["cat"] as? String).orEmpty()
    val swElapsed = (num(swMap["base"]) + (if (swRunning) now - num(swMap["t0"]) else 0.0)).toLong()
    val liveTally = partsOf(liveDay).t()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (msg.isNotEmpty()) Text(msg, color = Bad)
        Column(Modifier.fillMaxWidth().card().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Today · $key", color = T.Ink3, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            ScoreRing(bd.total, bd.started, 190.dp)
            Spacer(Modifier.height(10.dp))
            Text(tierOf(bd), fontSize = 16.sp, color = T.Ink2)
            if (swRunning) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) { PulseDot(); Spacer(Modifier.width(8.dp)); Text("Stopwatch running" + (cats.firstOrNull { it.first == swCat }?.second?.let { " · $it" } ?: ""), color = T.Ink2, fontSize = 13.sp) }
                Spacer(Modifier.height(8.dp))
                FlipClock(swElapsed / 1000)
            }
            if (locked) Text("No-cheat day: timers and the checklist work, but adding time by hand is turned off.", color = MuteC, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
        cats.forEachIndexed { i, (id, name) ->
            val part = if (id == WASTE) null else bd.parts.getOrNull(i)
            Column(Modifier.fillMaxWidth().card().padding(16.dp).animateContentSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(9.dp).background(catColor(i, id), CircleShape)); Spacer(Modifier.width(8.dp)); Text(name, fontWeight = FontWeight.SemiBold) }
                        Text(if (part != null) "${fmtHM(part.ms)} of ${fmtHM(part.target)}" else (fmtHM(bd.wasted) + " wasted" + (if (bd.idle > 0) " (" + fmtHM(bd.idle) + " idle)" else "") + " · −${bd.penalty} points"), color = MuteC, fontSize = 13.sp)
                    }
                    if (swRunning && swCat == id) Text(hms(swElapsed / 1000), color = AccentC, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 10.dp))
                }
                if (part != null) {
                    Spacer(Modifier.height(8.dp))
                    val prog by animateFloatAsState((part.got / (if (part.max > 0) part.max else 1.0)).toFloat().coerceIn(0f, 1f), tween(600), label = "p")
                    LinearProgressIndicator(progress = { prog }, modifier = Modifier.fillMaxWidth().height(6.dp), trackColor = T.Edge, color = catColor(i, id))
                }
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val mine = swRunning && swCat == id
                    Button(onClick = {
                        if (mine) act("pause", "sw", "sw")
                        else {
                            val c1 = parseCfg(a["cfg"])
                            scope.launch { try { if (c1.wasteOn && c1.idleOn && c1.idleMode == "first") ensureWin(uid, a, key, System.currentTimeMillis()) } catch (e: Exception) { } }
                            act("start", "sw", "sw", id)
                        }
                    }) { Text(if (mine) "Stop" else "Start") }
                    OutlinedButton(enabled = !locked, onClick = { addFor = id }) { Text("Add time") }
                }
            }
        }
        if (timerList.isNotEmpty() || (swRunning && swCat.isEmpty())) Column(Modifier.fillMaxWidth().card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Timers and stopwatch", fontWeight = FontWeight.SemiBold)
            Text("These are the same clocks as on the website. Start or pause them here or there.", color = MuteC, fontSize = 12.sp)
            if (swRunning && swCat.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Stopwatch (not counted)"); Text(hms(swElapsed / 1000), color = AccentC) }
                OutlinedButton(onClick = { act("pause", "sw", "sw") }) { Text("Pause") }
            }
            timerList.forEach { t ->
                val id = t["id"] as? String ?: return@forEach
                val run = t["running"] == true
                val left = if (run) max(0.0, (num(t["endAt"]) - now) / 1000.0) else num(t["left"])
                val cn = cats.firstOrNull { it.first == (t["cat"] as? String) }?.second
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text((t["name"] as? String)?.ifBlank { null } ?: "Timer")
                        Text(hms(left.toLong()) + (if (t["done"] == true && !run) " · done" else "") + (if (cn != null) " · $cn" else " · not counted"), color = if (run) AccentC else MuteC, fontSize = 13.sp)
                    }
                    if (run) OutlinedButton(onClick = { act("pause", "timer", id) }) { Text("Pause") }
                    else if (left > 0) Button(onClick = { act("start", "timer", id) }) { Text("Start") }
                }
            }
        }
        PlanCard(uid, a, key, day, false, msg = { msg = it })
    }

    if (addFor != null) {
        var txt by remember { mutableStateOf("") }
        val id = addFor!!
        AlertDialog(onDismissRequest = { addFor = null }, title = { Text("Add time") }, text = {
            Column {
                Text("Minutes to add (use a minus to take some away)", color = MuteC, fontSize = 13.sp)
                OutlinedTextField(txt, { txt = it }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        }, confirmButton = {
            TextButton(onClick = {
                val m = txt.trim().toDoubleOrNull()
                addFor = null
                if (m != null && m != 0.0) scope.launch { try { Repo.addMillis(uid, a, key, id, (m * 60000).toLong()); msg = "" } catch (e: Exception) { msg = "Could not save: " + (e.message ?: "").take(120) } }
            }) { Text("Add") }
        }, dismissButton = { TextButton(onClick = { addFor = null }) { Text("Cancel") } })
    }
}

fun hms(sec: Long): String { val s = if (sec < 0) 0 else sec; return "%02d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) }

@Suppress("UNCHECKED_CAST")
@Composable
fun PlanCard(uid: String, acct: Map<String, Any?>, key: String, day: Map<String, Any?>?, dayLocked: Boolean, msg: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val plan = day?.get("plan") as? Map<String, Any?>
    val tasks = ((plan?.get("tasks") as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<String, Any?> }
    val locked = plan?.get("locked") == true
    val cfg = parseCfg(acct["cfg"])
    var text by remember { mutableStateOf("") }
    var weight by remember { mutableStateOf("5") }
    var counter by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf("5") }
    fun go(f: (MutableMap<String, Any?>, MutableList<MutableMap<String, Any?>>) -> Unit) {
        scope.launch { try { Repo.changePlan(uid, acct, key, f); msg("") } catch (e: Exception) { msg("Could not save the checklist: " + (e.message ?: "").take(120)) } }
    }
    val total = tasks.sumOf { num(it["weight"]) }
    Column(Modifier.fillMaxWidth().card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Checklist", fontWeight = FontWeight.SemiBold)
        Text(if (locked) "Locked in. Points are shared out by each item's weight (${cfg.chk.toInt()} points in total)." else "Add items, then lock the plan. Once locked, items can be ticked but not changed.", color = MuteC, fontSize = 12.sp)
        tasks.forEach { t ->
            val id = t["id"] as? String ?: return@forEach
            val isCounter = t["kind"] == "counter"
            val tg = num(t["target"]).toInt(); val cnt = num(t["count"]).toInt()
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!isCounter) Checkbox(checked = t["done"] == true, onCheckedChange = { on ->
                    go { _, l -> l.firstOrNull { it["id"] == id }?.set("done", on) }
                })
                Column(Modifier.weight(1f)) {
                    Text((t["text"] as? String).orEmpty())
                    val pts = if (locked && total > 0) " · " + (Math.round(cfg.chk * num(t["weight"]) / total * 10) / 10.0) + " pts" else " · weight ${num(t["weight"])}"
                    Text((if (isCounter) "$cnt of $tg" else "") + pts, color = MuteC, fontSize = 12.sp)
                }
                if (isCounter) {
                    TextButton(onClick = { go { _, l -> l.firstOrNull { it["id"] == id }?.let { it["count"] = (num(it["count"]).toInt() - 1).coerceIn(0, tg).toLong() } } }) { Text("−") }
                    TextButton(onClick = { go { _, l -> l.firstOrNull { it["id"] == id }?.let { it["count"] = (num(it["count"]).toInt() + 1).coerceIn(0, tg).toLong() } } }) { Text("+") }
                }
                if (!locked) TextButton(onClick = { go { _, l -> l.removeAll { it["id"] == id } } }) { Text("Remove", color = Bad) }
            }
        }
        if (!locked && !dayLocked) {
            OutlinedTextField(text, { text = it }, label = { Text(if (counter) "New counter" else "New task") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(weight, { weight = it }, label = { Text("Weight") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                if (counter) OutlinedTextField(target, { target = it }, label = { Text("Target") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = counter, onCheckedChange = { counter = it }); Text("  Counter", color = MuteC)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val tx = text.replace(Regex("\\s+"), " ").trim()
                    if (tx.isEmpty()) { msg("Write the item first."); return@Button }
                    val w = (Math.round((weight.toDoubleOrNull()?.takeIf { it > 0 } ?: 5.0) * 2) / 2.0).coerceIn(0.5, 100.0)
                    val tg = if (counter) (target.toIntOrNull() ?: 0).coerceIn(1, 9999) else 0
                    if (counter && (target.toIntOrNull() ?: 0) < 1) { msg("Give the counter a target of at least 1."); return@Button }
                    val item = java.util.UUID.randomUUID().toString().replace("-", "").take(8)
                    text = ""
                    go { p, l ->
                        if (p["locked"] == true) throw IllegalStateException("The plan is already locked.")
                        if (l.size >= 20) throw IllegalStateException("That is the limit of 20 items for one day.")
                        l.add(mutableMapOf("id" to item, "kind" to (if (counter) "counter" else "task"), "text" to tx.take(80), "weight" to w, "target" to tg.toLong(), "count" to 0L, "done" to false))
                    }
                }) { Text("Add") }
                if (tasks.isNotEmpty()) OutlinedButton(onClick = { go { p, l -> if (l.isNotEmpty() && p["locked"] != true) { p["locked"] = true; p["at"] = System.currentTimeMillis() } } }) { Text("Lock plan") }
            }
        }
    }
}
