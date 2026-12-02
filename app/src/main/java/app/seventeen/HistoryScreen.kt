package app.seventeen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun HistoryScreen(uid: String, data: Loaded?, busy: Boolean, err: String) {
    var open by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = open != null) { open = null }
    if (err.isNotEmpty()) Text(err, color = T.Danger, modifier = Modifier.padding(bottom = 8.dp))
    if (data == null) { if (busy) Text("Loading your days…", color = T.Ink3); return }
    val today = todayKey()
    val now = System.currentTimeMillis()
    if (open != null) { DayDetail(uid, data.acct, open!!, today) { open = null }; return }

    val scores = remember(data) { data.days.associate { (k, d) -> k to breakdownAt(d, cfgAt(data.acct, k, today), now) } }
    val ent = scores.mapNotNull { (k, b) -> if (b.started) Triple(k, b.total, streakActive(k, b)) else null }
    val st = computeStats(ent, today)
    var ym by remember { mutableStateOf(YearMonth.now()) }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().card().padding(16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            for ((v, l) in listOf((st.avg7?.toString() ?: "–") to "Last 7 days", (st.bestScore?.toString() ?: "–") to "Best day", st.streak.toString() to "Day streak"))
                Column(horizontalAlignment = Alignment.CenterHorizontally) { GradText(v, 30f); Text(l, color = T.Ink3, fontSize = 12.sp) }
        }
        // ---- month calendar
        Column(Modifier.fillMaxWidth().card().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { ym = ym.minusMonths(1) }) { Text("‹", fontSize = 22.sp, color = T.Ink2) }
                Text(ym.month.name.lowercase().replaceFirstChar { it.uppercase() } + " " + ym.year, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                TextButton(onClick = { ym = ym.plusMonths(1) }) { Text("›", fontSize = 22.sp, color = T.Ink2) }
            }
            Row(Modifier.fillMaxWidth()) { for (d in listOf("M", "T", "W", "T", "F", "S", "S")) Text(d, Modifier.weight(1f), color = T.Ink3, fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            val first = ym.atDay(1); val lead = first.dayOfWeek.value - 1; val len = ym.lengthOfMonth()
            val rows = (lead + len + 6) / 7
            for (r in 0 until rows) Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                for (c in 0 until 7) {
                    val dnum = r * 7 + c - lead + 1
                    Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                        if (dnum in 1..len) {
                            val key = ym.atDay(dnum).toString()
                            val b = scores[key]
                            val has = b != null && b.started
                            val isToday = key == today
                            val future = key > today
                            Box(Modifier.fillMaxSize().background(if (has) spectrum(b!!.total).copy(alpha = 0.85f) else T.Tile, CircleShape)
                                .then(if (isToday) Modifier.border(2.dp, T.C1, CircleShape) else Modifier)
                                .clickable(enabled = !future) { open = key }, contentAlignment = Alignment.Center) {
                                Text(dnum.toString(), fontSize = 12.sp, color = if (has) Color.Black else if (future) T.Edge else T.Ink3, fontWeight = if (has) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                }
            }
        }
        // ---- chart of the last 14 days
        val last = (13 downTo 0).map { LocalDate.now().minusDays(it.toLong()).toString() }
        Column(Modifier.fillMaxWidth().card().padding(16.dp)) {
            Text("Last 14 days", fontWeight = FontWeight.SemiBold)
            val vals = last.map { k -> scores[k]?.takeIf { it.started }?.total }
            Canvas(Modifier.fillMaxWidth().height(120.dp).padding(top = 12.dp)) {
                val n = vals.size; val gap = 6.dp.toPx(); val bw = (size.width - gap * (n - 1)) / n
                drawLine(T.Edge, Offset(0f, size.height * 0.25f), Offset(size.width, size.height * 0.25f), 1f)
                drawLine(T.Edge, Offset(0f, size.height * 0.5f), Offset(size.width, size.height * 0.5f), 1f)
                drawLine(T.Edge, Offset(0f, size.height * 0.75f), Offset(size.width, size.height * 0.75f), 1f)
                vals.forEachIndexed { i, v ->
                    val h = if (v == null) 4.dp.toPx() else size.height * (v / 100f).coerceAtLeast(0.03f)
                    drawRoundRect(if (v == null) T.Edge else spectrum(v), Offset(i * (bw + gap), size.height - h), Size(bw, h), CornerRadius(4.dp.toPx()))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(last.first().takeLast(5), color = T.Ink3, fontSize = 11.sp); Text(last.last().takeLast(5), color = T.Ink3, fontSize = 11.sp)
            }
        }
        // ---- recent days
        Text("Recent days", color = T.Ink2, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
        if (data.days.isEmpty()) Text("No days yet. Log hours and they show here.", color = T.Ink3)
        data.days.take(40).forEach { (k, _) ->
            val b = scores[k] ?: return@forEach
            Row(Modifier.fillMaxWidth().card().clickable { open = k }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (k == today) "Today · $k" else k, fontWeight = FontWeight.SemiBold)
                    Text(tierOf(b) + " · " + fmtHM(b.tracked) + " tracked", color = T.Ink3, fontSize = 13.sp)
                }
                GradText(if (b.started) b.total.toString() else "–", 28f)
            }
        }
    }
}

@Suppress("UNCHECKED_CAST")
@Composable
fun DayDetail(uid: String, acct: Map<String, Any?>, key: String, today: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var day by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var addFor by remember { mutableStateOf<String?>(null) }
    var txt by remember { mutableStateOf("") }
    DisposableEffect(uid, key) {
        val l: ListenerRegistration = Repo.dayRef(uid, key).addSnapshotListener { s, _ -> if (s != null) { day = s.data; loaded = true } }
        onDispose { l.remove() }
    }
    val cfg = cfgAt(acct, key, today)
    val now = System.currentTimeMillis()
    val b = breakdownAt(day, cfg, now)
    val locked = day?.get("nc") == true
    val cats = cfg.cats.map { it.id to it.name } + (if (cfg.wasteOn) listOf(WASTE to "Wasted") else emptyList())
    val tally = partsOf(day).t()
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(onClick = onBack) { Text("‹ All days", color = T.Ink2) }
        Column(Modifier.fillMaxWidth().card().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(key + (if (locked) " · no-cheat" else ""), color = T.Ink3, fontSize = 13.sp); Spacer(Modifier.height(10.dp))
            ScoreRing(b.total, b.started, 170.dp); Spacer(Modifier.height(8.dp)); Text(tierOf(b), color = T.Ink2)
        }
        if (!loaded) Text("Loading…", color = T.Ink3)
        cats.forEachIndexed { i, (id, name) ->
            val part = if (id == WASTE) null else b.parts.getOrNull(i)
            Column(Modifier.fillMaxWidth().card().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(9.dp).background(catColor(i, id), CircleShape)); Spacer(Modifier.width(8.dp)); Text(name, fontWeight = FontWeight.SemiBold) }
                    Text(if (part != null) "${fmtHM(part.ms)} / ${fmtHM(part.target)}" else fmtHM(((tally[WASTE] ?: 0L)).toDouble()) + (if (b.idle > 0) " + " + fmtHM(b.idle) + " idle" else ""), color = if (id == WASTE) T.Waste else T.Ink3)
                }
                if (part != null) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { (part.got / (if (part.max > 0) part.max else 1.0)).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(6.dp), trackColor = T.Edge, color = catColor(i, id))
                    Text("${Math.round(part.got * 10) / 10.0} of ${Math.round(part.max * 10) / 10.0} points", color = T.Ink3, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                } else Text("−${b.penalty} points", color = T.Waste, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                if (!locked) OutlinedButton(onClick = { txt = ""; addFor = id }, modifier = Modifier.padding(top = 8.dp)) { Text("Add or remove time") }
            }
        }
        val tasks = ((day?.get("plan") as? Map<String, Any?>)?.get("tasks") as? List<*>)?.mapNotNull { it as? Map<String, Any?> } ?: emptyList()
        if (tasks.isNotEmpty()) Column(Modifier.fillMaxWidth().card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row { Text("Checklist", Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Text("${b.planDone} of ${b.planCount} done" + (if (b.checkMax > 0) " · ${Math.round(b.check * 10) / 10.0} pts" else ""), color = T.Ink3) }
            tasks.forEach { t ->
                val counter = t["kind"] == "counter"
                val fin = if (counter) num(t["count"]) >= num(t["target"]) && num(t["target"]) > 0 else t["done"] == true
                Text((if (fin) "✓  " else "○  ") + (t["text"] as? String).orEmpty() + (if (counter) "  (${num(t["count"]).toInt()}/${num(t["target"]).toInt()})" else ""), color = if (fin) T.Ink else T.Ink2)
            }
        }
        if (msg.isNotEmpty()) Text(msg, color = T.Danger, fontSize = 13.sp)
        if (locked) Text("A no-cheat day: recorded by the clocks only, so hours cannot be added by hand.", color = T.Ink3, fontSize = 12.sp)
    }
    if (addFor != null) {
        val id = addFor!!
        AlertDialog(onDismissRequest = { addFor = null }, title = { Text("Add or remove time") }, text = {
            Column { Text("Minutes (use a minus to take some away)", color = T.Ink3, fontSize = 13.sp); OutlinedTextField(txt, { txt = it }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) }
        }, confirmButton = {
            TextButton(onClick = {
                val m = txt.trim().toDoubleOrNull(); addFor = null
                if (m != null && m != 0.0) scope.launch { try { Repo.addMillis(uid, acct, key, id, (m * 60000).toLong()); msg = "" } catch (e: Exception) { msg = "Could not save: " + (e.message ?: "").take(120) } }
            }) { Text("Save") }
        }, dismissButton = { TextButton(onClick = { addFor = null }) { Text("Cancel") } })
    }
}
