package app.seventeen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** Whose calendar is open: mine (read from my own account) or a friend's (read from the group). */
class CalTarget(val self: Boolean, val uid: String, val name: String, val code: String, val group: String, val sh: Int)

private val Pal = listOf(Color(110, 168, 255), Color(177, 150, 255), Color(98, 214, 192), Color(255, 127, 181))
private val WasteC = Color(255, 143, 79)
private fun hi(s: Int): Color = lerp(spectrum(s), Color.White, 0.5f)
private fun monthTitle(ym: String): String = YearMonth.parse(ym).format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault()))
private fun dayTitle(k: String): String = LocalDate.parse(k).format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault()))
private fun dayShort(k: String): String = LocalDate.parse(k).format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault()))
private fun mins(m: Int): String = fmtHM(m * 60000.0)
private fun pts(n: Double): String = trimNum(Math.round(n * 10) / 10.0)

/** The steps for the one-time database rules update (the same as on the website). */
@Composable
fun RulesFix(onCheck: () -> Unit) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("The calendar needs a one-time update to your database rules. This is the same step as when the site was first set up:", style = sx(14f, color = T.Ink2))
        listOf("Tap Copy rules below.", "Open console.firebase.google.com and pick your project, then Build, Firestore Database, and the Rules tab.", "Delete what is there, paste, and press Publish.", "Come back and tap Check again.")
            .forEachIndexed { i, t -> Text("${i + 1}. $t", style = sx(13.5f, color = T.Ink2)) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Ghost("Copy rules", {
                try {
                    val txt = ctx.assets.open("firestore.rules").bufferedReader().readText()
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("rules", txt))
                    Toasts.show("Rules copied. Paste them into Firebase.")
                } catch (e: Exception) { Toasts.show("Could not copy the rules.") }
            }, height = 40.dp)
            Ghost("Check again", onCheck, height = 40.dp)
        }
    }
}

@Composable
private fun Lbl(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = sx(12f, FontWeight.SemiBold, color = T.Ink3, spacing = 0.96f), modifier = modifier)
}

@Composable
private fun SumTile(v: String, label: String, color: Color?, modifier: Modifier) {
    Column(modifier.background(T.Tile, RoundedCornerShape(16.dp)).border(1.dp, T.Edge, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(v, style = sx(24f, FontWeight.Bold, color = color ?: T.Ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = sx(11.5f, color = T.Ink3))
    }
}

@Composable
private fun BarRow(name: String, frac: Float, color: Color, value: String, nameW: androidx.compose.ui.unit.Dp = 108.dp) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(name, style = sx(13.5f, color = T.Ink2), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(nameW))
        Box(Modifier.weight(1f).height(8.dp).background(Color(0x14FFFFFF), CircleShape)) { Box(Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).fillMaxHeight().background(color, CircleShape)) }
        Text(value, style = sx(13.5f, color = T.Ink), modifier = Modifier.widthIn(min = 50.dp), textAlign = TextAlign.End)
    }
}

@Composable
private fun DayCard(k: String, r: DayRec, self: Boolean, today: String) {
    val c = spectrum(r.s); val cl = hi(r.s)
    val sh = RoundedCornerShape(22.dp)
    Column(Modifier.fillMaxWidth().padding(top = 16.dp).background(Brush.linearGradient(listOf(c.copy(alpha = 0.16f), Color(0x08FFFFFF))), sh).border(1.dp, c.copy(alpha = 0.35f), sh).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(74.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val sw = 7.dp.toPx(); val d = size.minDimension - sw
                    drawArc(Color(0x17FFFFFF), -90f, 360f, false, topLeft = Offset(sw / 2, sw / 2), size = Size(d, d), style = Stroke(sw))
                    drawArc(c, -90f, 3.6f * r.s.coerceIn(0, 100), false, topLeft = Offset(sw / 2, sw / 2), size = Size(d, d), style = Stroke(sw, cap = StrokeCap.Round))
                }
                Text(r.s.toString(), style = sx(24f, FontWeight.ExtraBold, color = cl))
            }
            Column(Modifier.weight(1f)) {
                Text(dayTitle(k), style = sx(18f, FontWeight.Bold))
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (r.n) Box(Modifier.padding(end = 8.dp).size(6.dp).background(WasteC, CircleShape))
                    Text(if (r.n) "No-cheat day: hours came only from the clock" else if (k == today) "Today so far" else "Score out of 100", style = sx(12.5f, color = T.Ink2))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable fun Tile(v: String, label: String, m: Modifier) {
                Column(m.background(Color(0x47000000), RoundedCornerShape(14.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(v, style = sx(16f, FontWeight.Bold)); Text(label, style = sx(11f, color = T.Ink3))
                }
            }
            Tile(mins(r.k), "tracked", Modifier.weight(1f))
            Tile(mins(r.w) + (if (r.pe > 0) " · −${r.pe}" else ""), if (r.pe > 0) "wasted · points" else "wasted", Modifier.weight(1f))
            Tile(if (r.tt > 0) "${r.td} of ${r.tt}" else "–", "tasks done", Modifier.weight(1f))
        }
        val cats = r.c
        if (!cats.isNullOrEmpty()) {
            Column(Modifier.padding(top = 16.dp)) {
                Lbl("Where the time went", Modifier.padding(bottom = 9.dp))
                val total = (cats.sumOf { it.m } + r.w).coerceAtLeast(1)
                cats.forEachIndexed { i, x -> BarRow(x.n, maxOf(0.03f, x.m.toFloat() / total), Pal[i % Pal.size], mins(x.m)) }
                if (r.w > 0) BarRow("Wasted", maxOf(0.03f, r.w.toFloat() / total), WasteC, mins(r.w))
            }
        }
        val items = r.l
        if (!items.isNullOrEmpty()) {
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Lbl("Checklist", Modifier.padding(bottom = 2.dp))
                items.forEach { it ->
                    val done = it.f >= 1
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val bc = if (done) Color(78, 150, 255) else if (it.f > 0) Color(255, 170, 70) else Color(0x47FFFFFF)
                            Box(Modifier.size(18.dp).background(if (done) Color(0x384E96FF) else Color.Transparent, CircleShape).border(1.5.dp, bc, CircleShape), contentAlignment = Alignment.Center) {
                                if (done) Ico(Ic.Check, 11.dp, Color(175, 226, 255), 2.2f)
                                else if (it.f > 0) Box(Modifier.size(6.dp).background(Color(255, 170, 70), CircleShape))
                            }
                            Text(it.x, style = sx(14f, color = if (done) T.Ink else T.Ink2), modifier = Modifier.weight(1f))
                            if (it.g > 0) Text("${it.v} / ${it.g}", style = sx(12f, color = T.Ink3)) else if (it.p > 0) Text((if (done) "+" else "") + pts(it.p) + " pts", style = sx(12f, color = T.Ink3))
                        }
                        if (it.g > 0 && it.f > 0 && it.f < 1) Box(Modifier.padding(start = 28.dp, top = 6.dp).fillMaxWidth().height(4.dp).background(Color(0x14FFFFFF), CircleShape)) {
                            Box(Modifier.fillMaxWidth(it.f.toFloat()).fillMaxHeight().background(Color(245, 170, 70), CircleShape))
                        }
                    }
                }
            }
        } else if (!self && r.tt > 0) Text("The names of the tasks stay private.", style = sx(13f, color = T.Ink3), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
    }
}

@Composable
private fun MonthView(days: Map<String, DayRec>, ym: String, today: String, self: Boolean, sel: String, fd: Int, onSel: (String) -> Unit) {
    val keys = days.keys.sorted()
    val n = YearMonth.parse(ym).lengthOfMonth()
    val gap = 5.dp
    Column {
        if (keys.isEmpty()) Text(if (self) "Nothing tracked in this month." else "Nothing shared for this month.", style = sx(14f, color = T.Ink3), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 26.dp))
        else {
            val rv = monthReview(days, ym, today, null)!!
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SumTile(rv.avg.toString(), "average", hi(rv.avg), Modifier.weight(1f))
                SumTile(rv.tracked.toString() + (if (rv.span > 0) " of ${rv.span}" else ""), "days tracked", null, Modifier.weight(1f))
                SumTile(rv.best.toString(), "best day", hi(rv.best), Modifier.weight(1f))
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
            for (i in 0 until 7) Text(DayOfWeek.of((fd - 1 + i) % 7 + 1).getDisplayName(TextStyle.NARROW, Locale.getDefault()).uppercase(), style = sx(11f, color = T.Ink3, spacing = 0.66f), textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        }
        val lead = (YearMonth.parse(ym).atDay(1).dayOfWeek.value - fd + 7) % 7
        val cells = (0 until lead).map { 0 } + (1..n).toList()
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            cells.chunked(7).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (i in 0 until 7) {
                        val d = row.getOrNull(i) ?: 0
                        val m = Modifier.weight(1f).aspectRatio(1f / 1.08f)
                        if (d == 0) { Box(m); continue }
                        val k = "%s-%02d".format(ym, d); val r = days[k]; val future = k > today
                        val shp = RoundedCornerShape(13.dp)
                        if (r == null) {
                            Box(m.then(if (future) Modifier.background(Color.Transparent) else Modifier).drawBehind {
                                drawRoundRect(Color(0x0FFFFFFF), cornerRadius = CornerRadius(13.dp.toPx()), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))))
                            }) {
                                Text(d.toString(), style = sx(10.5f, color = T.Ink3.copy(alpha = if (future) 0.4f else 0.8f)), modifier = Modifier.padding(start = 7.dp, top = 5.dp))
                                if (k == today) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(4.dp).background(Color.White.copy(alpha = 0.45f), CircleShape))
                            }
                        } else {
                            val on = k == sel
                            Box(m.background(Brush.linearGradient(listOf(spectrum(r.s - 8), spectrum(r.s + 12))), shp)
                                .border(if (on) 1.5.dp else 1.dp, if (on) Color.White else spectrum(r.s).copy(alpha = 0.9f), shp).clip(shp)
                                .semantics { contentDescription = dayTitle(k) + ". Score " + r.s + " percent." + (if (r.tt > 0) " ${r.td} of ${r.tt} tasks done." else "") + (if (r.n) " No-cheat day." else "") }
                                .clickable { onSel(if (on) "" else k) }, contentAlignment = Alignment.Center) {
                                Text(d.toString(), style = sx(10.5f, color = Color(0xB3080A10)), modifier = Modifier.align(Alignment.TopStart).padding(start = 7.dp, top = 5.dp))
                                Text(r.s.toString(), style = sx(17f, FontWeight.Bold, color = Color(0xFF080A10)), modifier = Modifier.padding(top = 4.dp))
                                if (r.n) Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp).size(6.dp).background(WasteC, CircleShape))
                                if (k == today) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(4.dp).background(Color.White.copy(alpha = 0.85f), CircleShape))
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, start = 2.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("0", style = sx(11.5f, color = T.Ink3))
            Box(Modifier.weight(1f).height(8.dp).background(Brush.horizontalGradient(listOf(spectrum(0), spectrum(25), spectrum(50), spectrum(75), spectrum(100))), CircleShape))
            Text("100", style = sx(11.5f, color = T.Ink3))
            if (keys.any { days[it]!!.n }) Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.padding(end = 7.dp).size(6.dp).background(WasteC, CircleShape)); Text("no-cheat day", style = sx(11.5f, color = T.Ink3))
            }
        }
        val s = days[sel]
        if (sel.isNotEmpty() && s != null) DayCard(sel, s, self, today)
        else if (keys.isNotEmpty()) Text("Tap a day to see how it went.", style = sx(13f, color = T.Ink3), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
    }
}

@Composable
private fun ReviewView(days: Map<String, DayRec>, ym: String, today: String, prevAvg: Int?, self: Boolean, lv: Int) {
    val r = monthReview(days, ym, today, prevAvg)
    if (r == null) { Text(if (self) "Nothing tracked in this month." else "Nothing shared for this month.", style = sx(14f, color = T.Ink3), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 26.dp)); return }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 2.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(r.avg.toString(), style = sx(70f, FontWeight.ExtraBold, color = hi(r.avg), spacing = -3.5f))
            Column(Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("average over ${r.tracked} tracked ${if (r.tracked == 1) "day" else "days"}", style = sx(13f, color = T.Ink3))
                val dl = r.delta
                if (dl != null) {
                    val col = if (dl > 0) Color(175, 226, 255) else if (dl < 0) Color(255, 170, 140) else T.Ink2
                    val bc = if (dl > 0) Color(0x8C4E96FF) else if (dl < 0) Color(0x8CFF5C30) else T.Edge2
                    val bg = if (dl > 0) Color(0x1F4E96FF) else if (dl < 0) Color(0x1FFF5C30) else Color.Transparent
                    Text((if (dl > 0) "▲ +" else if (dl < 0) "▼ " else "● ") + dl + " vs " + YearMonth.parse(ym).minusMonths(1).month.getDisplayName(TextStyle.FULL, Locale.getDefault()),
                        style = sx(12.5f, FontWeight.SemiBold, color = col), modifier = Modifier.background(bg, RoundedCornerShape(50)).border(1.dp, bc, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(92.dp).drawBehind { drawLine(Color(0x1AFFFFFF), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }.padding(top = 6.dp, start = 2.dp, end = 2.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            r.bars.forEach { v ->
                if (v == null) Box(Modifier.weight(1f).height(4.dp).background(Color(0x14FFFFFF), RoundedCornerShape(2.dp)))
                else Box(Modifier.weight(1f).fillMaxHeight(maxOf(6, v) / 100f).background(Brush.verticalGradient(listOf(spectrum(v), spectrum(v).copy(alpha = 0.45f))), RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 1.dp, bottomEnd = 1.dp)))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("1", ((r.bars.size + 1) / 2).toString(), r.bars.size.toString()).forEach { Text(it, style = sx(10.5f, color = T.Ink3)) }
        }
        @Composable fun Tile(v: String, label: String, sub: String, c: Color?, m: Modifier) {
            Column(m.background(T.Tile, RoundedCornerShape(16.dp)).border(1.dp, T.Edge, RoundedCornerShape(16.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(v, style = sx(22f, FontWeight.Bold, color = c ?: T.Ink)); Text(label, style = sx(12f, color = T.Ink2)); if (sub.isNotEmpty()) Text(sub, style = sx(11.5f, color = T.Ink3))
            }
        }
        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile(r.best.toString(), "best day", dayShort(r.bestKey), hi(r.best), Modifier.weight(1f))
                Tile(r.worst.toString(), "toughest day", dayShort(r.worstKey), hi(r.worst), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile("${r.good} of ${r.tracked}", "days of 60 or more", if (r.streak > 1) "longest run ${r.streak} days" else "", null, Modifier.weight(1f))
                Tile(mins(r.minutes), "time tracked", if (r.wasted > 0) mins(r.wasted) + " wasted" else "", null, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile(if (r.tasksTotal > 0) "${r.tasksDone} of ${r.tasksTotal}" else "–", "tasks done", if (r.tasksTotal > 0) "${(r.tasksDone * 100.0 / r.tasksTotal).roundToInt()}% finished" else "", null, Modifier.weight(1f))
                Tile(r.nc.toString(), "no-cheat days", if (r.nc > 0) "clock-only hours" else "", null, Modifier.weight(1f))
            }
        }
        Column(Modifier.padding(top = 18.dp)) {
            Lbl("Week by week", Modifier.padding(bottom = 9.dp))
            r.weeks.forEach { w -> BarRow(w.from.toString() + (if (w.to > w.from) "–" + w.to else ""), (w.avg ?: 0) / 100f, if (w.avg != null) spectrum(w.avg) else Color.Transparent, w.avg?.toString() ?: "–", 54.dp) }
        }
        if (r.cats.isNotEmpty()) Column(Modifier.padding(top = 18.dp)) {
            Lbl("Where the time went", Modifier.padding(bottom = 9.dp))
            val total = (r.cats.sumOf { it.second } + r.wasted).coerceAtLeast(1)
            r.cats.forEachIndexed { i, c -> BarRow(c.first, maxOf(0.03f, c.second.toFloat() / total), Pal[i % Pal.size], mins(c.second)) }
        }
        if (r.kept.isNotEmpty() || r.missed.isNotEmpty()) Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            @Composable fun L(title: String, arr: List<Habit>) {
                if (arr.isEmpty()) return
                Lbl(title, Modifier.padding(top = 4.dp, bottom = 2.dp))
                arr.forEach { h -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(h.x, style = sx(14f, color = T.Ink2), modifier = Modifier.weight(1f)); Text("${h.done} of ${h.seen} days", style = sx(12f, color = T.Ink3)) } }
            }
            L("Kept most often", r.kept); L("Needs attention", r.missed)
        } else if (!self && r.tasksTotal > 0 && lv == 1) Text("Checklist details are private.", style = sx(13f, color = T.Ink3), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
    }
}

/** The history calendar pop-up: a month of coloured days, a card for the tapped day, and the monthly review. */
@Composable
fun CalendarSheet(t: CalTarget, liveToday: Int?, onClose: () -> Unit) {
    val today = todayKey(); val curYm = today.substring(0, 7)
    val firstYm = YearMonth.parse(curYm).minusMonths(HistShare.MONTHS - 1L).toString()
    var ym by remember { mutableStateOf(curYm) }
    var view by remember { mutableStateOf("cal") }
    var sel by remember { mutableStateOf("") }
    val docs = remember { mutableStateMapOf<String, MonthDoc?>() }
    var state by remember { mutableStateOf("loading") }
    var err by remember { mutableStateOf("") }
    var retry by remember { mutableStateOf(0) }
    val fd = remember { val f = java.util.Calendar.getInstance().firstDayOfWeek; if (f == 1) 7 else f - 1 }

    LaunchedEffect(ym, view, retry) {
        var quiet = false
        var acct: Map<String, Any?>? = null
        while (true) {
            val want = if (view == "rev") listOf(ym, YearMonth.parse(ym).minusMonths(1).toString()) else listOf(ym)
            if (!quiet || ym == curYm) {
                try {
                    if (t.self && acct == null) acct = Repo.acctRef(t.uid).get().await().data ?: emptyMap()
                    for (y in want) {
                        if (!quiet && docs.containsKey(y) && y != curYm && retry == 0) continue
                        docs[y] = if (t.self) HistShare.myMonth(t.uid, acct!!, y) else HistShare.friendMonth(t.code, t.uid, y)
                    }
                    state = "ok"; err = ""
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) { if (!quiet) { state = "err"; err = if (HistShare.deniedOf(e)) "rules" else "net" } }
            }
            quiet = true
            delay(if (t.self) 15000 else 8000)
        }
    }
    fun daysOf(y: String): Map<String, DayRec> {
        val m = (docs[y]?.days ?: emptyMap()).toMutableMap()
        if (y == curYm && state == "ok" && !t.self && liveToday != null) { val e = m[today]; m[today] = e?.copy(s = liveToday) ?: DayRec(liveToday, 0, 0, 0, false, 0, 0, null, null) }
        return m
    }
    val doc = docs[ym]
    val first = doc?.from?.takeIf { it.isNotEmpty() } ?: firstYm
    val canPrev = ym > first && ym > firstYm
    val canNext = ym < curYm
    fun step(n: Int) {
        val ny = YearMonth.parse(ym).plusMonths(n.toLong()).toString()
        if ((n < 0 && !canPrev) || (n > 0 && !canNext)) return
        ym = ny; sel = ""; state = if (docs.containsKey(ny)) "ok" else "loading"
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FullWindow()
        val noRipple = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Box(Modifier.fillMaxSize().background(Color(0xB3000000)).clickable(indication = null, interactionSource = noRipple) { onClose() }, contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.widthIn(max = 580.dp).fillMaxWidth().heightIn(max = 820.dp).navigationBarsPadding()
                .background(Color(0xFF0B0C10), RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).border(1.dp, T.Edge, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {}
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp)) {
                Row(Modifier.padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(42.dp).background(Brush.linearGradient(listOf(Color(0xFFB9A6FF), Color(0xFF7FB2FF))), CircleShape), contentAlignment = Alignment.Center) {
                        Text((t.name.trim().take(1).ifEmpty { "?" }).uppercase(), style = sx(18f, FontWeight.ExtraBold, Syne, Color(0xFF0B0C10)))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(if (t.self) t.name + " (you)" else t.name, style = sx(22f, FontWeight.ExtraBold, Syne, spacing = -0.44f))
                        Text(if (t.self) (if (t.sh == 0) "Your history. Not shared with your groups." else if (t.sh == 2) "Your history. Your groups see scores and checklist." else "Your history. Your groups see scores only.")
                            else t.group + " · " + (if (t.sh == 2) "scores and checklist" else "scores only"), style = sx(12.5f, color = T.Ink3), modifier = Modifier.padding(top = 3.dp))
                    }
                    Box(Modifier.size(44.dp).border(1.dp, T.Edge2, CircleShape).clip(CircleShape).clickable(onClick = onClose).semantics { contentDescription = "Close" }, contentAlignment = Alignment.Center) { Ico(Ic.X, 18.dp, T.Ink2) }
                }
                Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(36.dp).border(1.dp, T.Edge2, CircleShape).clip(CircleShape).clickable(enabled = canPrev) { step(-1) }.semantics { contentDescription = "Previous month" }, contentAlignment = Alignment.Center) { Ico(Ic.Back, 14.dp, if (canPrev) T.Ink else T.Ink3.copy(alpha = 0.4f)) }
                        Text(monthTitle(ym), style = sx(16f, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                        Box(Modifier.size(36.dp).border(1.dp, T.Edge2, CircleShape).clip(CircleShape).clickable(enabled = canNext) { step(1) }.semantics { contentDescription = "Next month" }, contentAlignment = Alignment.Center) { Ico(Ic.ChevR, 14.dp, if (canNext) T.Ink else T.Ink3.copy(alpha = 0.4f)) }
                    }
                    val rev = view == "rev"
                    Box(Modifier.height(36.dp).background(if (rev) Color(0x1AFFFFFF) else Color.Transparent, RoundedCornerShape(50)).border(1.dp, if (rev) T.Edge2 else T.Edge, RoundedCornerShape(50)).clip(RoundedCornerShape(50))
                        .clickable { view = if (rev) "cal" else "rev"; sel = "" }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                        Text(if (rev) "Calendar" else "Monthly review", style = sx(13.5f, FontWeight.Medium))
                    }
                }
                Box(Modifier.fillMaxWidth().heightIn(min = 300.dp)) {
                    when {
                        state == "loading" && doc == null -> Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            repeat(5) { Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { repeat(7) { Box(Modifier.weight(1f).aspectRatio(1f / 1.08f).background(Color(0x0FFFFFFF), RoundedCornerShape(13.dp))) } } }
                        }
                        state == "err" && doc == null -> Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (err == "rules") RulesFix { retry++; state = "loading" }
                            else { Text("Could not load this month. Check your connection.", style = sx(14f, color = T.Ink2)); Ghost("Try again", { retry++; state = "loading" }, height = 40.dp) }
                        }
                        view == "rev" -> {
                            val pd = docs[YearMonth.parse(ym).minusMonths(1).toString()]
                            val pa = pd?.let { monthReview(it.days, pd.ym, today, null)?.avg }
                            ReviewView(daysOf(ym), ym, today, pa, t.self, doc?.lv ?: 1)
                        }
                        else -> MonthView(daysOf(ym), ym, today, t.self, sel, fd) { sel = it }
                    }
                }
            }
        }
    }
}
