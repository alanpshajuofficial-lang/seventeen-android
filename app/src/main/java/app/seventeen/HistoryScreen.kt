package app.seventeen

import android.app.DatePickerDialog
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private class Entry(val key: String, val bd: Breakdown, val day: Map<String, Any?>?, val active: Boolean)

private fun parse(k: String): LocalDate = LocalDate.parse(k)
private fun longDay(k: String): String { val d = parse(k); return d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + ", " + d.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + d.dayOfMonth }
private fun shortDay(k: String): String { val d = parse(k); return d.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + d.dayOfMonth }
private fun addDays(k: String, n: Long): String = parse(k).plusDays(n).toString()
private fun plainDur(ms: Double): String {
    val m = Math.round(max(0.0, ms) / MINUTE).toInt(); val h = m / 60; val mm = m % 60
    return if (h == 0) "$mm min" else if (mm > 0) "$h h $mm min" else if (h == 1) "1 hour" else "$h hours"
}

private class WeekStat(val days: Int, val avg: Int, val wasted: Double, val goalMs: Double, val nc: Int, val from: String, val to: String)

@Suppress("UNCHECKED_CAST")
@Composable
fun HistoryScreen(uid: String, data: Loaded?, busy: Boolean, err: String, onRefresh: () -> Unit = {}, sheetFor: String? = null, onSheetClosed: () -> Unit = {}, header: @Composable () -> Unit = {}) {
    val today = todayKey()
    val now = Tm.now()
    var sheet by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sheetFor) { if (sheetFor != null) sheet = sheetFor }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = LocalTopInset.current, bottom = 100.dp)) {
        header()
        if (err.isNotEmpty()) Text(err, style = sx(13f, color = T.Danger), modifier = Modifier.padding(bottom = 8.dp))
        if (data == null) return@Column
        val acct = data.acct
        val byKey = remember(data) { data.days.toMap() }
        val keys = remember(data) { (data.days.map { it.first } + today).distinct().sorted() }
        val entries = remember(data) {
            keys.mapNotNull { k ->
                val d = byKey[k]; val bd = breakdownAt(d, cfgAt(acct, k, today), now)
                if (bd.started) Entry(k, bd, d, streakActive(k, bd)) else null
            }
        }
        val st = computeStats(entries.map { Triple(it.key, it.bd.total, it.active) }, today)
        val cfgNow = parseCfg(acct["cfg"])

        val vw = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat()
        Column(Modifier.fillMaxWidth().glass().padding((vw * 0.04f).coerceIn(20f, 44f).dp)) {
            // ---- three numbers
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (vw <= 559f) 10.dp else 16.dp)) {
                Stat(st.avg7?.toString(), "Last 7 days", if (st.avg7Count > 0) st.avg7Count.toString() + (if (st.avg7Count == 1) " day tracked" else " days tracked") else "No days yet", Modifier.weight(1f), pc = st.avg7 != null)
                Stat(st.bestScore?.toString(), "Best day", st.bestKey?.let { shortDay(it) } ?: "No days yet", Modifier.weight(1f), pc = st.bestScore != null)
                Stat(st.streak.toString(), "Day streak", entries.size.toString() + (if (entries.size == 1) " day" else " days") + " in total", Modifier.weight(1f))
            }
            Spacer(Modifier.height(28.dp))
            Proof(entries, byKey, acct, today, now, cfgNow)
            Spacer(Modifier.height(38.dp))
            Syn("Score over time", 20f)
            Spacer(Modifier.height(8.dp))
            Chart(entries)
            Spacer(Modifier.height(30.dp))
            Syn("Days", 20f)
            if (entries.isEmpty()) Text("Days you track show up here, newest first.", style = sx(14f, color = T.Ink3), modifier = Modifier.fillMaxWidth().padding(vertical = 34.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            else Column(Modifier.padding(top = 10.dp)) {
                entries.reversed().forEachIndexed { i, e ->
                    DayRow(e, cfgAt(acct, e.key, today)) { sheet = e.key }
                    if (i < entries.size - 1) Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge))
                }
            }
            Spacer(Modifier.height(28.dp))
            var info by remember { mutableStateOf(false) }
            Text("How is my score worked out?", style = sx(13f, color = T.Ink2).copy(textDecoration = TextDecoration.Underline), modifier = Modifier.clickable { info = true })
            if (info) ScoreInfoDialog(cfgNow, false) { info = false }
            Spacer(Modifier.height(12.dp))
            RulesNote(if (acct["ncDefault"] == true) "starts on for every new day." else "is off by default; turn it on for a day from Today.")
            Text("Your days are saved to your account and sync between the website and this app.", style = sx(13f, color = T.Ink3), modifier = Modifier.padding(top = 8.dp))
        }
    }
    val sk = sheet
    if (sk != null && data != null) DaySheet(uid, data.acct, data.days.toMap()[sk], sk, today, onClose = { sheet = null; onSheetClosed() }, onSaved = onRefresh, onPick = { sheet = it })
}

@Composable
private fun RulesNote(tail: String) {
    val t = androidx.compose.ui.text.buildAnnotatedString {
        pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold, color = T.Ink)); append("No-cheat "); pop()
        append(tail + " A day with a glowing dot was recorded by the clocks only, with its goals and rules locked.")
    }
    Text(t, style = sx(13f, color = T.Ink2))
}

@Composable
private fun Stat(n: String?, label: String, sub: String, modifier: Modifier, pc: Boolean = false) {
    val vw = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat()
    val fs = if (vw <= 559f) (vw * 0.07f).coerceIn(20f, 34f) else (vw * 0.05f).coerceIn(30f, 56f)
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            GradText(n ?: "–", fs, FontWeight.ExtraBold, family = Syne, softWrap = false, lineHeightEm = 1f)
            if (pc && n != null) Text("%", style = sx(fs * 0.5f, FontWeight.Bold, Syne, T.Ink2), modifier = Modifier.padding(start = (fs * 0.1f).dp))
        }
        Text(label, style = sx(13f, color = T.Ink2), modifier = Modifier.padding(top = 10.dp))
        Text(sub, style = sx(12f, color = T.Ink3))
    }
}

private fun weekStat(entries: Map<String, Entry>, end: String): WeekStat {
    var days = 0; var sum = 0; var wasted = 0.0; var goal = 0.0; var nc = 0
    for (i in 0 until 7) {
        val k = addDays(end, -i.toLong()); val e = entries[k] ?: continue
        days++; sum += e.bd.total; wasted += e.bd.wasted; goal += e.bd.parts.sumOf { it.ms }
        if (e.day?.get("nc") == true) nc++
    }
    return WeekStat(days, if (days > 0) (sum.toDouble() / days).roundToInt() else 0, wasted, goal, nc, addDays(end, -6), end)
}

@Suppress("UNCHECKED_CAST")
@Composable
private fun Proof(entries: List<Entry>, byKey: Map<String, Map<String, Any?>>, acct: Map<String, Any?>, today: String, now: Long, cfg: Cfg) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(ctx.getSharedPreferences("ui", 0).getBoolean("proofOpen", false)) }
    val rot by animateFloatAsState(if (open) 180f else 0f, tween(300), label = "pr")
    val map = entries.associateBy { it.key }
    val cur = weekStat(map, today); val prev = weekStat(map, addDays(today, -7))
    val ready = cur.days > 0 && prev.days > 0
    val sh = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().background(Color(0x0DFFFFFF), sh).border(1.dp, T.Edge, sh).animateContentSize(tween(300))) {
        Row(Modifier.fillMaxWidth().clickable { open = !open; ctx.getSharedPreferences("ui", 0).edit().putBoolean("proofOpen", open).apply() }.padding(horizontal = 22.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("This week and last week", style = sx(16f, FontWeight.Bold, Syne))
            Box(Modifier.padding(start = 8.dp).rotate(rot)) { Ico(Ic.Chev, 14.dp, T.Ink3) }
        }
        if (open) Column(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!ready) {
                Text("See your real day in 7 days.", style = sx(15f, FontWeight.Medium))
                Text("Track for a week and this card shows how it compares with the week before: wasted time, time on your goals and your average score." + (if (cur.days > 0) " So far this week: " + cur.days + (if (cur.days == 1) " day" else " days") + " tracked." else ""), style = sx(13f, color = T.Ink3))
            } else {
                Text(shortDay(cur.from) + " – " + shortDay(cur.to) + " against " + shortDay(prev.from) + " – " + shortDay(prev.to), style = sx(12f, color = T.Ink3))
                val wd = cur.wasted - prev.wasted; val gd = cur.goalMs - prev.goalMs; val sd = cur.avg - prev.avg
                val head = if (cfg.wasteOn && wd <= -30 * MINUTE) "You wasted " + plainDur(-wd) + " less than the week before."
                else if (sd >= 3) "Your average score is up $sd points on the week before."
                else if (gd >= 30 * MINUTE) "You put " + plainDur(gd) + " more into your goals than the week before."
                else if (cfg.wasteOn && wd >= 30 * MINUTE) "Wasted time is up " + plainDur(wd) + " on the week before."
                else if (sd <= -3) "Your average score is down ${-sd} points on the week before."
                else if (gd <= -30 * MINUTE) "You put " + plainDur(-gd) + " less into your goals than the week before."
                else "This week is level with the week before."
                Text(head, style = sx(15f, FontWeight.Medium))
                @Composable fun row(label: String, now: String, was: String, d: Double, text: String, better: Double) {
                    val tone = if (better > 0) T.Good else if (better < 0) T.Danger else T.Ink3
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(label, style = sx(13f, color = T.Ink2)); Text("was $was", style = sx(11f, color = T.Ink3, family = Plex)) }
                        Column(horizontalAlignment = Alignment.End) { Text(now, style = sx(16f, FontWeight.SemiBold, Plex)); Text(text, style = sx(12f, color = tone)) }
                    }
                }
                val dur = { d: Double -> if (abs(d) < MINUTE) 0.0 else d }
                row("Average score", cur.avg.toString() + "%", prev.avg.toString() + "%", (cur.avg - prev.avg).toDouble(), if (cur.avg == prev.avg) "No change" else (if (cur.avg > prev.avg) "+" else "−") + abs(cur.avg - prev.avg) + (if (abs(cur.avg - prev.avg) == 1) " point" else " points"), (cur.avg - prev.avg).toDouble())
                if (cfg.wasteOn) { val d = dur(cur.wasted - prev.wasted); row("Wasted time", fmtHM(cur.wasted), fmtHM(prev.wasted), d, if (d == 0.0) "No change" else plainDur(abs(d)) + (if (d < 0) " less" else " more"), -d) }
                val g = dur(cur.goalMs - prev.goalMs); row("Time on your goals", fmtHM(cur.goalMs), fmtHM(prev.goalMs), g, if (g == 0.0) "No change" else plainDur(abs(g)) + (if (g > 0) " more" else " less"), g)
                if (cur.nc > 0 || prev.nc > 0) row("No-cheat days", cur.nc.toString(), prev.nc.toString(), (cur.nc - prev.nc).toDouble(), if (cur.nc == prev.nc) "No change" else (if (cur.nc > prev.nc) "+" else "−") + abs(cur.nc - prev.nc), (cur.nc - prev.nc).toDouble())
                Text("Counts only time you tracked: " + cur.days + (if (cur.days == 1) " day" else " days") + " this week, " + prev.days + " last week.", style = sx(12f, color = T.Ink3))
            }
        }
    }
}

@Composable
private fun Chart(entries: List<Entry>) {
    val list = entries.takeLast(30)
    val h = 210.dp
    val tm = rememberTextMeasurer()
    val d = LocalDensity.current
    var sel by remember(list.size) { mutableStateOf(-1) }
    if (list.size < 2) {
        Box(Modifier.fillMaxWidth().height(h), contentAlignment = Alignment.Center) {
            Text(if (list.isNotEmpty()) "Track one more day and the line appears." else "Your scores draw a line here once you track two days.", style = sx(14f, color = T.Ink3), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(h)) {
        val wPx = with(d) { maxWidth.toPx() }; val hPx = with(d) { h.toPx() }
        val pl = with(d) { 36.dp.toPx() }; val pr = with(d) { 16.dp.toPx() }; val pt = with(d) { 14.dp.toPx() }; val pb = with(d) { 28.dp.toPx() }
        val iw = wPx - pl - pr; val ih = hPx - pt - pb
        val t0 = dayNum(list.first().key); val t1 = dayNum(list.last().key)
        val pts = list.map { e -> Offset(pl + (dayNum(e.key) - t0).toFloat() / (t1 - t0) * iw, pt + ih - e.bd.total / 100f * ih) }
        fun nearest(x: Float): Int { var b = 0; var bd = Float.MAX_VALUE; pts.forEachIndexed { i, p -> val dd = abs(p.x - x); if (dd < bd) { bd = dd; b = i } }; return b }
        Canvas(Modifier.fillMaxSize().pointerInput(pts) { awaitEachGesture { val down = awaitFirstDown(); sel = nearest(down.position.x); do { val ev = awaitPointerEvent(); val c = ev.changes.firstOrNull() ?: break; if (c.pressed) sel = nearest(c.position.x) } while (ev.changes.any { it.pressed }); sel = -1 } }) {
            val line = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 0 until pts.size - 1) {
                    val p0 = pts.getOrElse(i - 1) { pts[i] }; val p1 = pts[i]; val p2 = pts[i + 1]; val p3 = pts.getOrElse(i + 2) { p2 }
                    val c1y = (p1.y + (p2.y - p0.y) / 6).coerceIn(pt, pt + ih); val c2y = (p2.y - (p3.y - p1.y) / 6).coerceIn(pt, pt + ih)
                    cubicTo(p1.x + (p2.x - p0.x) / 6, c1y, p2.x - (p3.x - p1.x) / 6, c2y, p2.x, p2.y)
                }
            }
            val area = Path().apply { addPath(line); lineTo(pts.last().x, pt + ih); lineTo(pts.first().x, pt + ih); close() }
            for (v in listOf(0, 50, 100)) {
                val y = pt + ih - v / 100f * ih
                drawLine(Color.White.copy(alpha = if (v == 100) 0.18f else 0.08f), Offset(pl, y), Offset(wPx - pr, y), 1f, pathEffect = if (v == 100) androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 12f)) else null)
                val tl = tm.measure(v.toString(), sx(11f, color = T.Ink3, family = Plex))
                drawText(tl, topLeft = Offset(pl - 8.dp.toPx() - tl.size.width, y - tl.size.height / 2f))
            }
            drawPath(area, Brush.verticalGradient(listOf(Color(0x4D8EA8FF), Color(0x008EA8FF)), startY = pt, endY = pt + ih))
            drawPath(line, Brush.horizontalGradient(listOf(Color(0xFFFF9A5A), Color(0xFFB196FF), Color(0xFF6EA8FF)), startX = pl, endX = wPx - pr), style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            pts.dropLast(1).forEach { p -> drawCircle(Color(0xFF0B0C10), 3.dp.toPx(), p); drawCircle(Color(0xFFDFE3EE), 3.dp.toPx(), p, style = Stroke(1.5.dp.toPx())) }
            drawCircle(Color(0x33B196FF), 11.dp.toPx(), pts.last()); drawCircle(Color.White, 5.dp.toPx(), pts.last())
            val a = tm.measure(shortDay(list.first().key), sx(11f, color = T.Ink3, family = Plex)); val b = tm.measure(shortDay(list.last().key), sx(11f, color = T.Ink3, family = Plex))
            drawText(a, topLeft = Offset(pl, hPx - 6.dp.toPx() - a.size.height)); drawText(b, topLeft = Offset(wPx - pr - b.size.width, hPx - 6.dp.toPx() - b.size.height))
            if (sel >= 0) { val p = pts[sel]; drawLine(Color.White.copy(alpha = 0.3f), Offset(p.x, pt), Offset(p.x, pt + ih), 1f); drawCircle(Color.White, 6.dp.toPx(), p); drawCircle(Color(0xFF6EA8FF), 6.dp.toPx(), p, style = Stroke(2.dp.toPx())) }
        }
        if (sel >= 0) {
            val p = pts[sel]; val e = list[sel]
            val dd = parse(e.key)
            val label = dd.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + ", " + dd.dayOfMonth + " " + dd.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + "  " + e.bd.total + "%"
            Box(Modifier.offset { IntOffset((p.x - 70.dp.toPx()).coerceIn(0f, wPx - 140.dp.toPx()).roundToInt(), (if (p.y < 52.dp.toPx()) p.y + 14.dp.toPx() else p.y - 46.dp.toPx()).roundToInt()) }.width(140.dp).background(Color(0xF2111319), RoundedCornerShape(50)).border(1.dp, T.Edge2, RoundedCornerShape(50)).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(label, style = sx(12f, FontWeight.Medium))
            }
        }
    }
}

/** The day bar: one coloured piece for each goal, wasted time, then the free rest of the 17 hours. */
@Composable
private fun DayBar(bd: Breakdown, cfg: Cfg, modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 6.dp, extraMs: (String) -> Double = { 0.0 }) {
    val segs = cfg.cats.mapIndexed { i, c -> catColor(i, c.id) to max(0.0, bd.parts.getOrNull(i)?.ms ?: 0.0) } + (if (cfg.wasteOn) listOf(T.Waste to bd.wasted) else emptyList())
    val used = segs.sumOf { it.second }
    val free = max(0.0, 17 * HOUR - used)
    Row(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(Color(0x14FFFFFF)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        segs.forEach { (c, ms) -> if (ms > 0) Box(Modifier.weight((ms / HOUR).toFloat()).fillMaxHeight().background(Brush.horizontalGradient(listOf(c.copy(alpha = 0.72f), c)), RoundedCornerShape(50))) }
        if (free > 0) Box(Modifier.weight((free / HOUR).toFloat().coerceAtLeast(0.001f)).fillMaxHeight())
    }
}

@Composable
private fun DayRow(e: Entry, cfg: Cfg, onClick: () -> Unit) {
    val nc = e.day?.get("nc") == true
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 16.dp, horizontal = 4.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(longDay(e.key), style = sx(15f, color = T.Ink2))
                if (nc) { Box(Modifier.size(8.dp).background(T.C2, CircleShape)); Text("no-cheat day", style = sx(11f, color = T.Ink3)) }
            }
            DayBar(e.bd, cfg, Modifier.padding(top = 12.dp))
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                e.bd.parts.forEachIndexed { i, p -> Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(7.dp).background(catColor(i, cfg.cats[i].id), CircleShape)); Text(fmtHM(p.ms), style = sx(12.5f, family = Plex, color = T.Ink2), modifier = Modifier.padding(start = 6.dp)) } }
                if (cfg.wasteOn) Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(7.dp).background(T.Waste, CircleShape)); Text(fmtHM(e.bd.wasted), style = sx(12.5f, family = Plex, color = T.Ink2), modifier = Modifier.padding(start = 6.dp)) }
                if (e.bd.checkMax > 0) Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(7.dp).background(T.List, CircleShape)); Text(e.bd.planDone.toString() + "/" + e.bd.planCount, style = sx(12.5f, family = Plex, color = T.Ink2), modifier = Modifier.padding(start = 6.dp)) }
            }
        }
        Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.Bottom) {
            GradText(e.bd.total.toString(), 32f, FontWeight.ExtraBold)
            Text("%", style = sx(13f, FontWeight.Bold, Syne, T.Ink2), modifier = Modifier.padding(start = 2.dp, bottom = 5.dp))
        }
    }
}

/** Log a day, edit a day, or read a no-cheat day's report. The same sheet the website opens. */
@Suppress("UNCHECKED_CAST")
@Composable
internal fun DaySheet(uid: String, acct: Map<String, Any?>, firstDay: Map<String, Any?>?, firstKey: String, today: String, onClose: () -> Unit, onSaved: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(firstKey) }
    // another date starts empty until its own hours arrive: the hours of the date before must never stay on screen
    var day by remember(key) { mutableStateOf(if (key == firstKey) firstDay else null) }
    var loaded by remember(key) { mutableStateOf(key == firstKey) }
    DisposableEffect(uid, key) {
        val l: ListenerRegistration = Repo.dayRef(uid, key).addSnapshotListener { s, _ -> if (s != null) { day = s.data; loaded = true } }
        onDispose { l.remove() }
    }
    val cfg = cfgAt(acct, key, today)
    val cats = cfg.cats.map { it.id to it.name } + (if (cfg.wasteOn) listOf(WASTE to "Wasted") else emptyList())
    val locked = dayLocked(acct, key, day)
    val exists = day != null && (partsOf(day).t().isNotEmpty() || ((day?.get("plan") as? Map<String, Any?>)?.get("tasks") as? List<*>)?.isNotEmpty() == true)
    val vals = remember(key, loaded, day == null) { mutableStateMapOf<String, Long>().also { m -> val t = partsOf(day).t(); cats.forEach { (id, _) -> m[id] = t[id] ?: 0L } } }
    val touched = remember(key) { mutableStateListOf<String>() }
    var msg by remember { mutableStateOf("") }
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) { if (armed) { kotlinx.coroutines.delay(4000); armed = false } }
    val fake = (day ?: emptyMap()).toMutableMap().also { it["t"] = vals.toMap(); it.remove("t0"); it.remove("k0"); it.remove("rn"); it.remove("ck") }
    val bd = breakdownAt(fake, cfg, Tm.now())
    // website sheet live score: the background follows the day being edited (setMood(bd.total, bd.started, false)), and goes back to today after
    LaunchedEffect(bd.total, bd.started) { Aurora.setMood(bd.total, bd.started, false) }
    DisposableEffect(Unit) { onDispose { Aurora.backToToday() } }
    val untracked = max(0.0, 17 * HOUR - bd.tracked - bd.idle)
    val title = if (locked) "Day report" else if (exists) "Edit day" else "Log a day"

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FullWindow()
        Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { onClose() }, contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().heightIn(max = 760.dp).navigationBarsPadding().imePadding()
                .background(Color(0xF00A0B10), RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)).border(1.dp, T.Edge, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {}
                .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = sx(28f, FontWeight.ExtraBold, Syne).copy(lineHeight = 30.8.sp, letterSpacing = (-0.56).sp), modifier = Modifier.weight(1f))
                    Box(Modifier.size(44.dp).border(1.dp, T.Edge2, CircleShape).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) { Ico(Ic.X, 18.dp, T.Ink2) }
                }
                Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Date", style = sx(14f, color = T.Ink2))
                    val d = parse(key)
                    Box(Modifier.background(Color(0x0DFFFFFF), RoundedCornerShape(14.dp)).border(1.dp, T.Edge, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).clickable {
                        val dp = DatePickerDialog(ctx, { _, y, m, dd -> val k = LocalDate.of(y, m + 1, dd).toString(); if (k <= today) { key = k; onPick(k) } }, d.year, d.monthValue - 1, d.dayOfMonth)
                        dp.datePicker.maxDate = System.currentTimeMillis(); dp.show()
                    }.padding(horizontal = 16.dp, vertical = 11.dp)) { Text(d.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")), style = sx(15f)) }
                    if (locked) Row(Modifier.border(1.dp, T.Edge2, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Ico(Ic.Shield, 14.dp, T.Ink2); Text("No-cheat day", style = sx(12f, color = T.Ink2), modifier = Modifier.padding(start = 6.dp)) }
                }
                val note = if (locked) (if (!exists) "No-cheat day. Nothing recorded yet, and hours can only come from the clocks." else "No-cheat day. Recorded by the clocks, so nothing here can be edited.") else if (exists) "This date already has data. Saving replaces the hours you change." else ""
                if (note.isNotEmpty()) Text(note, style = sx(13f, color = T.Ink3), modifier = Modifier.padding(top = 12.dp))
                Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(1.dp).background(T.Edge))
                cats.forEachIndexed { i, (id, name) ->
                    val ms = vals[id] ?: 0L
                    val hh = ms / 3_600_000L; val mm = (ms % 3_600_000L) / 60_000L
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).background(catColor(i, id), CircleShape)); Text(name, style = sx(16f, FontWeight.Medium), modifier = Modifier.padding(start = 10.dp)) }
                        if (locked) Text(fmtHM(ms.toDouble()), style = sx(15f, family = Plex, color = T.Ink2))
                        else {
                            fun set(h: Long, m: Long) {
                                val others = vals.filter { it.key != id }.values.sum()
                                var v = h.coerceIn(0, 24) * 3_600_000L + m.coerceIn(0, 59) * 60_000L
                                if (v + others > 24 * 3_600_000L) v = max(0L, 24 * 3_600_000L - others)
                                vals[id] = v; if (!touched.contains(id)) touched.add(id)
                            }
                            HM(if (ms == 0L) "" else hh.toString(), "h") { t -> set(t.toLongOrNull() ?: 0L, mm) }
                            Spacer(Modifier.width(10.dp))
                            HM(if (ms == 0L) "" else mm.toString(), "m") { t -> set(hh, t.toLongOrNull() ?: 0L) }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge))
                }
                Spacer(Modifier.height(16.dp))
                DayBar(bd, cfg, height = 12.dp)
                Text((if (untracked > 0) fmtHM(untracked) + " of the 17 hours not tracked." else "All 17 hours are tracked.") + (if (bd.idle > 0) " " + fmtHM(bd.idle) + " idle time counted as wasted." else ""), style = sx(13f, color = T.Ink3), modifier = Modifier.padding(top = 10.dp))
                Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.Top) {
                    GradText(bd.total.toString(), 46f, FontWeight.ExtraBold)
                    Text("%", style = sx(20f, FontWeight.Bold, Syne, T.Ink2), modifier = Modifier.padding(start = 4.dp, top = 6.dp))
                }
                Text(bd.parts.joinToString(", ") { it.name + " " + it.got.roundToInt() + " of " + trimNum(Math.round(it.max * 10) / 10.0) } + (if (bd.checkMax > 0) ", checklist " + trimNum(Math.round(bd.check * 10) / 10.0) + " of " + trimNum(Math.round(bd.checkMax * 10) / 10.0) else "") + (if (bd.penalty > 0) ", wasted time −" + bd.penalty else "") + ".", style = sx(13f, color = T.Ink3), modifier = Modifier.padding(top = 6.dp))
                val tasks = ((day?.get("plan") as? Map<String, Any?>)?.get("tasks") as? List<*>)?.mapNotNull { it as? Map<String, Any?> } ?: emptyList()
                if (tasks.isNotEmpty()) Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if ((day?.get("plan") as? Map<String, Any?>)?.get("locked") == true) "Plan" else "Plan (never locked, not scored)", style = sx(15f, FontWeight.SemiBold, Syne))
                    tasks.forEach { t ->
                        val counter = t["kind"] == "counter"
                        val fin = if (counter) num(t["count"]) >= num(t["target"]) && num(t["target"]) > 0 else t["done"] == true
                        Text((if (fin) "✓  " else "○  ") + (t["text"] as? String).orEmpty() + (if (counter) "  (${num(t["count"]).toInt()} of ${num(t["target"]).toInt()})" else ""), style = sx(14f, color = if (fin) T.Ink else T.Ink2))
                    }
                    if (key == today) Text("Tick tasks and tap counters on the Today tab.", style = sx(12f, color = T.Ink3))
                }
                if (msg.isNotEmpty()) Text(msg, style = sx(13f, color = T.Danger), modifier = Modifier.padding(top = 12.dp))
                Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!locked) Cta("Save day", {
                        if (key > today) { msg = "Pick today or an earlier day."; return@Cta }
                        if (!exists && vals.values.sum() <= 0L) { msg = "Add some hours first."; return@Cta }
                        scope.launch {
                            try { Repo.setTotals(uid, acct, key, touched.associateWith { vals[it] ?: 0L }); Toasts.show("Saved " + longDay(key) + ": " + bd.total + "%"); Aurora.pulseMood(0.8f); onSaved(); onClose() }
                            catch (e: Exception) { msg = (e.message ?: "Could not save.").take(140) }
                        }
                    }, Modifier.height(52.dp), small = true)
                    Ghost(if (locked) "Close" else "Cancel", onClose, height = 52.dp)
                    if (!locked && exists) Ghost(if (armed) "Tap again to delete" else "Delete day", {
                        if (!armed) armed = true
                        else scope.launch { try { Repo.deleteDay(uid, key); onSaved(); onClose() } catch (e: Exception) { msg = (e.message ?: "Could not delete.").take(140) } }
                    }, height = 52.dp, color = T.Danger)
                }
            }
        }
    }
}

@Composable
private fun HM(value: String, unit: String, onChange: (String) -> Unit) {
    // website .hm .num: Syne 700 30px, 2.6em wide, right-aligned, underlined in edge-2 (score colour while typing); unit 14px, 6px gap
    var text by remember(value) { mutableStateOf(value) }
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    Row(verticalAlignment = Alignment.Bottom) {
        Box(Modifier.width(78.dp)) {
            androidx.compose.foundation.text.BasicTextField(text, { t -> val f = t.filter { c -> c.isDigit() }.take(2); text = f; onChange(f) }, singleLine = true, interactionSource = src,
                textStyle = sx(30f, FontWeight.Bold, Syne).copy(lineHeight = 33.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(T.C2),
                modifier = Modifier.fillMaxWidth().drawBehind { drawLine(if (focused) Aurora.c2 else T.Edge2, androidx.compose.ui.geometry.Offset(0f, size.height - 0.5f), androidx.compose.ui.geometry.Offset(size.width, size.height - 0.5f), 1.dp.toPx()) },
                decorationBox = { inner -> Box(Modifier.padding(vertical = 2.dp), contentAlignment = Alignment.CenterEnd) { if (text.isEmpty()) Text("0", style = sx(30f, FontWeight.Bold, Syne, T.Ink3).copy(lineHeight = 33.sp)); inner() } })
        }
        Text(unit, style = sx(14f, color = T.Ink3), modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp))
    }
}

private fun Modifier.drawUnderline(): Modifier = this.drawBehind { drawLine(Color(0x38FFFFFF), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
