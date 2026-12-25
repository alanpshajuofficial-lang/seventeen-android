package app.seventeen

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.tween
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlin.math.roundToInt

@Composable
private fun PfBack(label: String, onClick: () -> Unit) {
    // website .pf-back: full-width pill (as it renders), min-height 40, padding 0 14 0 8, tile fill, edge border, 14px text
    val sh = RoundedCornerShape(50)
    Row(Modifier.fillMaxWidth().height(40.dp).background(T.Tile, sh).border(1.dp, T.Edge, sh).clip(sh).clickable(onClick = onClick).padding(start = 8.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Ico(Ic.Back, 18.dp, T.Ink2, 2f); Text(label, style = sx(14f, FontWeight.Medium, color = T.Ink2))
    }
}

@Composable
private fun PfRow(icon: String, title: String, hint: String, last: Boolean, onClick: () -> Unit) {
    // website .pf-row: min-height 64, padding 12 14, gap 14; rows after the first have a 1px line on top
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (icon.isNotEmpty()) Box(Modifier.size(38.dp).background(T.Tile, RoundedCornerShape(12.dp)).border(1.dp, T.Edge, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { Ico(icon, 20.dp, T.Ink2, 1.7f) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { Text(title, style = sx(15f, FontWeight.SemiBold)); Text(hint, style = sx(12.5f, color = T.Ink3).copy(lineHeight = 16.875.sp)) }
            Ico(Ic.ChevR, 18.dp, T.Ink3, 2f)
        }
        if (!last) PfLine()
    }
}

/** One row of the Profile menu list, with the website's hairline above every row but the first. */
@Composable
private fun PfLine() { Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge)) }

@Composable
private fun Seg(options: List<Pair<String, String>>, sel: String, onPick: (String) -> Unit) {
    val sh = RoundedCornerShape(50)
    // website seg(): .authtabs.sm — 3px padding, 2px gaps, 30px buttons, 12px sides, 13px text
    Row(Modifier.border(1.dp, T.Edge, sh).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEach { (k, l) ->
            val on = k == sel
            val bg by androidx.compose.animation.animateColorAsState(if (on) T.Ink else Color.Transparent, tween(300), label = "sg")
            Box(Modifier.height(30.dp).background(bg, sh).clip(sh).clickable { if (!on) onPick(k) }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(l, style = sx(13f, FontWeight.Medium, color = if (on) T.Dark else T.Ink2))
            }
        }
    }
}

@Composable
private fun Stepper(value: String, onMinus: () -> Unit, onPlus: () -> Unit, enabled: Boolean = true) {
    // website .stp: 40px pill, edge border, 4% white; 34px round − and + buttons; the number in 15px Plex Mono 600, 40px wide
    Row(Modifier.height(40.dp).alpha(if (enabled) 1f else 0.4f).background(Color(0x0AFFFFFF), RoundedCornerShape(50)).border(1.dp, T.Edge, RoundedCornerShape(50)).padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onMinus), contentAlignment = Alignment.Center) { Text("−", style = sx(20f, color = T.Ink2)) }
        Text(value, style = sx(15f, FontWeight.SemiBold, Plex), modifier = Modifier.width(40.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Box(Modifier.size(34.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onPlus), contentAlignment = Alignment.Center) { Text("+", style = sx(20f, color = T.Ink2)) }
    }
}

/** website .in: 42px field, 14px corners, edge border, 5% white; the score colour and a soft ring while typing */
@Composable
private fun SInput(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, mono: Boolean = false, center: Boolean = false, number: Boolean = false, height: Dp = 42.dp, enabled: Boolean = true, onBlur: () -> Unit = {}) {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    LaunchedEffect(focused) { if (!focused) onBlur() }
    val sh = RoundedCornerShape(14.dp)
    androidx.compose.foundation.text.BasicTextField(value, onChange, singleLine = true, enabled = enabled, interactionSource = src,
        textStyle = sx(14f, family = if (mono) Plex else ISans, color = T.Ink).copy(textAlign = if (center) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start),
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text), cursorBrush = androidx.compose.ui.graphics.SolidColor(T.Ink),
        modifier = modifier.height(height).alpha(if (enabled) 1f else 0.5f).background(if (focused) Color(0x12FFFFFF) else Color(0x0DFFFFFF), sh).border(1.dp, if (focused) Aurora.c2 else T.Edge, sh),
        decorationBox = { inner -> Box(Modifier.fillMaxSize().padding(horizontal = if (center) 6.dp else 12.dp), contentAlignment = if (center) Alignment.Center else Alignment.CenterStart) { inner() } })
}

@Composable
private fun Note(t: String, modifier: Modifier = Modifier) = Text(t, style = sx(13f, color = T.Ink3).copy(lineHeight = 18.85.sp), modifier = modifier.widthIn(max = 420.dp))

@Composable
private fun Tile(title: String, hint: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val sh = RoundedCornerShape(16.dp)
    Column(modifier.heightIn(min = 70.dp).background(if (on) Color(0x2282A0FF) else Color(0x0AFFFFFF), sh).border(1.dp, if (on) T.C2.copy(alpha = 0.8f) else T.Edge, sh).clip(sh).clickable(onClick = onClick).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = sx(14f, FontWeight.SemiBold)); Text(hint, style = sx(12f, color = T.Ink3))
    }
}

@Composable
private fun Msg(text: String, ok: Boolean) { if (text.isNotEmpty()) Text(text, style = sx(13f, color = if (ok) T.Good else T.Danger)) }

@Suppress("UNCHECKED_CAST")
@Composable
fun ProfileScreen(uid: String, name: String, data: Loaded?, initial: List<String> = emptyList(), onOpenBoard: () -> Unit, onOpenInk: () -> Unit, onSignOut: () -> Unit, onTour: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var acct by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var path by remember { mutableStateOf(initial) }
    DisposableEffect(uid) { val l: ListenerRegistration = Repo.acctRef(uid).addSnapshotListener { s, _ -> if (s != null) acct = s.data ?: emptyMap() }; onDispose { l.remove() } }
    BackHandler(enabled = path.isNotEmpty()) { path = path.dropLast(1) }
    val a = acct
    if (a == null) return
    val cfg = parseCfg(a["cfg"])
    val cur = path.lastOrNull() ?: ""
    fun nav(p: String) { path = path + p }
    val parentLabel = when (cur) { "goals", "repeat", "waste", "idle", "nocheat" -> "Tracking and rules"; "leader", "hist", "cal" -> "Board, history and calendar"; else -> "Profile" }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = LocalTopInset.current, bottom = 100.dp)) {
        PageTitle("Profile", "Your account and your settings.")
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().align(Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (cur.isNotEmpty()) PfBack(parentLabel) { path = path.dropLast(1) }
            when (cur) {
                "" -> {
                    Column(Modifier.fillMaxWidth().glass().padding(blockPad())) {
                        Syn("You", 20f); Syn(name, 24f, Modifier.padding(top = 19.dp)); Text(Sync.line(), style = sx(13f, color = T.Ink3).copy(lineHeight = 18.85.sp), modifier = Modifier.padding(top = 6.dp))
                        // website secYou: only when saving fails, a "Try again" button and a "Why is it not saving?" link
                        if (Sync.state == "error") {
                            var info by remember { mutableStateOf(false) }
                            val sc2 = rememberCoroutineScope()
                            Ghost("Try again", { sc2.launch { try { com.google.firebase.firestore.FirebaseFirestore.getInstance().enableNetwork().await(); com.google.firebase.firestore.FirebaseFirestore.getInstance().waitForPendingWrites().await() } catch (e: Exception) { } } }, Modifier.padding(top = 12.dp), height = 36.dp)
                            Text("Why is it not saving?", style = sx(13f, color = T.Ink2).copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline), modifier = Modifier.padding(top = 10.dp).clickable { info = true })
                            if (info) InfoDialog("Saving to your account", Sync.detail()) { info = false }
                        }
                    }
                    Column(Modifier.fillMaxWidth().glass(24.dp).padding(6.dp)) {
                        PfRow(Ic.Sliders, "Tracking and rules", "What you track, repeating items, wasted time, idle time, no-cheat", false) { nav("track") }
                        PfRow(Ic.Bars, "Board, history and calendar", "Leaderboard, history sharing, Google Calendar", false) { nav("board") }
                        PfRow(Ic.Speaker, "Sounds", "Focus sounds and the finish sound", false) { nav("sounds") }
                        PfRow(Ic.Doc, "Report and data", "Export, report and clear your data", false) { nav("report") }
                        PfRow(Ic.Apps, "More Productivity Apps", "Ink Notebooks and more", false) { nav("apps") }
                    }
                    Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(52.dp).background(Color(0x12FF8F8F), RoundedCornerShape(18.dp)).border(1.dp, Color(0x61FF8F8F), RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).clickable(onClick = onSignOut), contentAlignment = Alignment.Center) {
                        Text("Log out", style = sx(15f, FontWeight.SemiBold, color = Color(0xFFFF8F8F)))
                    }
                }
                "track" -> {
                    Column { Syn("Tracking and rules", 24f); Text("What you track, repeating items, wasted time, idle time, no-cheat", style = sx(13f, color = T.Ink3), modifier = Modifier.padding(top = 4.dp)) }
                    val rec = (a["recurring"] as? List<*>)?.size ?: 0
                    Column(Modifier.fillMaxWidth().glass(24.dp).padding(6.dp)) {
                        PfRow("", "What you track", if (cfg.cats.size == 2 && cfg.cats[0].name == "Study" && cfg.cats[0].hours == 7.0 && cfg.cats[1].hours == 4.0) "Default goals" else cfg.cats.joinToString(", ") { it.name }, false) { nav("goals") }
                        PfRow("", "Repeating items", if (rec == 0) "None yet" else "$rec set", false) { nav("repeat") }
                        PfRow("", "Wasted time", if (cfg.wasteOn) "On" else "Off", false) { nav("waste") }
                        PfRow("", "Idle time", if (cfg.idleOn) "On" else "Off", false) { nav("idle") }
                        PfRow("", "No-cheat", if (a["ncDefault"] == true) "On by default" else "Off by default", true) { nav("nocheat") }
                    }
                }
                "goals" -> GoalsPage(uid, a, cfg)
                "repeat" -> RepeatPage(uid, a)
                "waste" -> WastePage(uid, cfg)
                "idle" -> IdlePage(uid, cfg)
                "nocheat" -> {
                    var nc by remember(a["ncDefault"]) { mutableStateOf(a["ncDefault"] == true) }
                    // website secNc(): .glass.block.nc-block (padding 14 / clamp(16,2.4vw,24)); .nc-row 44 min, shield 15, b 13/500, span 12; note 13 with 25 left
                    val vw = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat()
                    Column(Modifier.fillMaxWidth().glass().padding(horizontal = (vw * 0.024f).coerceIn(16f, 24f).dp, vertical = 14.dp)) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(15.dp).then(if (nc) Modifier.drawBehind { drawCircle(Brush.radialGradient(listOf(T.Glow.copy(alpha = 0.5f), Color.Transparent), radius = 10.dp.toPx())) } else Modifier)) { Ico(Ic.Shield, 15.dp, if (nc) T.Ink else T.Ink3) }
                            Column(Modifier.weight(1f)) {
                                Text("No-cheat by default", style = sx(13f, FontWeight.Medium, color = T.Ink2).copy(lineHeight = 17.55.sp))
                                Text(if (nc) "Every new day starts locked: hours only from your clocks." else "Off. You can still lock any single day from Today.", style = sx(12f, color = if (nc) T.Ink2 else T.Ink3).copy(lineHeight = 16.2.sp))
                            }
                            Switch(nc, { v -> nc = v; scope.launch { try { saveSettings(uid, todayKey(), cfg.cats.map { mapOf("id" to it.id, "name" to it.name, "hours" to it.hours, "weight" to it.weight) }, cfg.chk.toInt(), v, if (((a["cfg"] as? Map<*, *>)?.get("catMode") as? String) == "default") "default" else "custom") } catch (e: Exception) { Toasts.show("Could not save: " + (e.message ?: "").take(80)) } } })
                        }
                        Text("A day that is locked stays locked until tomorrow. It locks hours, goals and penalty rules. Idle time is not affected.", style = sx(13f, color = T.Ink3).copy(lineHeight = 18.85.sp), modifier = Modifier.padding(start = 25.dp, bottom = 4.dp).widthIn(max = 420.dp))
                    }
                }
                "board" -> {
                    Column { Syn("Board, history and calendar", 24f); Text("Leaderboard, history sharing, Google Calendar", style = sx(13f, color = T.Ink3), modifier = Modifier.padding(top = 4.dp)) }
                    Column(Modifier.fillMaxWidth().glass(24.dp).padding(6.dp)) {
                        PfRow("", "Leaderboard", "Groups and codes", false) { nav("leader") }
                        PfRow("", "History sharing", when (HistShare.level(a)) { 2 -> "Scores and checklist"; 1 -> "Scores only"; else -> "Off" }, false) { nav("hist") }
                        PfRow("", "Google Calendar", "On the website", true) { nav("cal") }
                    }
                }
                "leader" -> LeaderPage(uid, a, onOpenBoard)
                "hist" -> HistPage(uid, a)
                "cal" -> Section("Google Calendar") { Note("The Calendar tab and calendar-to-checklist import are set up on the website. They need your Google sign-in there.") }
                "sounds" -> SoundsPage(uid, a)
                "report" -> ReportPage(uid, data, a)
                "apps" -> AppsPage(uid, a, onOpenInk, onTour)
            }
        }
    }
}

@Suppress("UNCHECKED_CAST")
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalsPage(uid: String, a: Map<String, Any?>, cfg: Cfg) {
    // website secCats(): every change saves at once (no Save button), like applyCfg
    val scope = rememberCoroutineScope()
    val rawMode = ((a["cfg"] as? Map<String, Any?>)?.get("catMode") as? String)
    var custom by remember { mutableStateOf(rawMode == "custom" || (rawMode == null && !(cfg.cats.size == 2 && cfg.cats[0].name == "Study" && cfg.cats[0].hours == 7.0 && cfg.cats[1].hours == 4.0))) }
    val cats = remember { mutableStateListOf<CatEdit>().also { l -> cfg.cats.forEach { l.add(CatEdit(it.id, it.name, trimNum(it.hours), trimNum(it.weight))) } } }
    val lock = rulesLocked(LiveCache.day(uid, todayKey()))
    var stash by remember { mutableStateOf(((a["goals0"] as? List<*>) ?: emptyList<Any>()).mapNotNull { x -> (x as? Map<String, Any?>)?.let { CatEdit(it["id"].toString(), (it["name"] as? String).orEmpty(), trimNum(num(it["hours"])), trimNum(num(it["weight"]))) } }.ifEmpty { null }) }
    var chk by remember { mutableStateOf(cfg.chk.toInt()) }
    var msg by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val PAL = listOf(T.Study, T.Prod, Color(0xFF62D6C0), Color(0xFFFFC46B))
    val defaults = listOf(CatEdit("study", "Study", "7", "3"), CatEdit("prod", "Productive", "4", "1"))
    fun save() {
        job?.cancel()
        job = scope.launch {
            kotlinx.coroutines.delay(350)
            val src = if (custom) cats.toList() else defaults
            val out = src.mapNotNull { c -> val nm = c.name.replace(Regex("\\s+"), " ").trim().take(24); if (nm.isEmpty()) null else mapOf("id" to c.id, "name" to nm, "hours" to (c.hours.toDoubleOrNull() ?: 1.0).coerceIn(0.25, 16.0), "weight" to (c.weight.toDoubleOrNull() ?: 1.0).coerceIn(1.0, 20.0)) }
            if (out.isEmpty()) return@launch
            try { saveSettings(uid, todayKey(), out, chk, a["ncDefault"] == true, if (custom) "custom" else "default"); msg = "" } catch (e: Exception) { msg = (e.message ?: "Could not save.").take(160) }
        }
    }
    Section("What you track", right = { Seg(listOf("default" to "Default", "custom" to "Custom"), if (custom) "custom" else "default") { m ->
        if (lock) return@Seg
        if (m == "default") { stash = cats.toList(); Fast.update(Repo.acctRef(uid), FieldPath.of("goals0"), cats.map { c -> mapOf("id" to c.id, "name" to c.name.trim(), "hours" to (c.hours.toDoubleOrNull() ?: 1.0), "weight" to (c.weight.toDoubleOrNull() ?: 1.0)) }); custom = false } else { custom = true; stash?.let { st -> cats.clear(); cats.addAll(st) } }
        save()
    } }) {
        Column {
            if (lock) Note("No-cheat is on for today, so goals and penalty rules are locked until tomorrow. Idle time stays free to change.", Modifier.padding(bottom = 12.dp))
            if (!custom) {
                Note("Study carries the most. Add your own goals to track anything else.")
                Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    defaults.forEachIndexed { i, c ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(8.dp).background(PAL[i], CircleShape)); Text(c.name, style = sx(15f), modifier = Modifier.weight(1f)); Text(c.hours + "h a day", style = sx(14f, FontWeight.Medium, Plex, T.Ink2))
                        }
                    }
                }
            } else {
                Note("Up to 4 goals. Worth says how much a goal matters next to the others. The percentage is its share of your time score.")
                val sum = cats.sumOf { it.weight.toDoubleOrNull() ?: 0.0 }.let { if (it > 0) it else 1.0 }
                Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    cats.forEachIndexed { i, c ->
                        // website .pp-row.goal on phones: dot, name and × on the first line; hours, Worth and the share on the next
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.padding(top = 17.dp).size(8.dp).background(PAL[i % PAL.size], CircleShape))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SInput(c.name, { c.name = it.take(24); if (it.isNotBlank()) save() }, Modifier.fillMaxWidth(), enabled = !lock, onBlur = { if (c.name.isBlank()) c.name = cfg.cats.firstOrNull { it.id == c.id }?.name ?: "Goal" })
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.width(84.dp).align(Alignment.CenterVertically)) {
                                        SInput(c.hours, { v -> c.hours = v.filter { ch -> ch.isDigit() || ch == '.' }.take(5); val d = c.hours.toDoubleOrNull(); if (d != null && d in 0.25..16.0) save() }, Modifier.fillMaxWidth(), mono = true, number = true, height = 40.dp, enabled = !lock, onBlur = { val d = c.hours.toDoubleOrNull(); if (d == null || d !in 0.25..16.0) c.hours = trimNum((d ?: 1.0).coerceIn(0.25, 16.0)) })
                                        Text("h", style = sx(12f, color = T.Ink3), modifier = Modifier.align(Alignment.CenterEnd).padding(end = 13.dp))
                                    }
                                    Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Worth", style = sx(13f, color = T.Ink3))
                                        val w = (c.weight.toDoubleOrNull() ?: 1.0).roundToInt()
                                        Stepper(w.toString(), { c.weight = (w - 1).coerceIn(1, 20).toString(); save() }, { c.weight = (w + 1).coerceIn(1, 20).toString(); save() }, enabled = !lock)
                                    }
                                    val pct = ((c.weight.toDoubleOrNull() ?: 0.0) / sum * 100).roundToInt()
                                    val g = Aurora.glow
                                    Box(Modifier.align(Alignment.CenterVertically).height(28.dp).widthIn(min = 46.dp).background(g.copy(alpha = 0.12f), RoundedCornerShape(50)).border(1.dp, g.copy(alpha = 0.32f), RoundedCornerShape(50)).padding(horizontal = 11.dp), contentAlignment = Alignment.Center) { Text("$pct%", style = sx(12.5f, FontWeight.SemiBold)) }
                                }
                            }
                            if (cats.size > 1 && !lock) Box(Modifier.padding(top = 5.dp).size(32.dp).clip(CircleShape).clickable { cats.removeAt(i); save() }, contentAlignment = Alignment.Center) { Text("×", style = sx(18f, color = T.Ink3)) }
                            else Spacer(Modifier.width(32.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
                    if (cats.size < 4 && !lock) Text("+ Add a goal", style = sx(13f, color = T.Ink2).copy(textDecoration = TextDecoration.Underline), modifier = Modifier.clickable { cats.add(CatEdit("c" + java.util.UUID.randomUUID().toString().replace("-", "").take(6), "Goal " + (cats.size + 1), "2", "2")); save() }.padding(vertical = 6.dp))
                }
                Note("Changes to goals reach today and the days after. Earlier days keep the goals and rules they were scored with.", Modifier.padding(top = 8.dp))
            }
            // website splitRow(): above a thin line, "Checklist counts for [stepper] %", the split in small mono, and the note
            Column(Modifier.padding(top = 18.dp).fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x12FFFFFF)))
                FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Checklist counts for", style = sx(13f, color = T.Ink.copy(alpha = 0.85f)), modifier = Modifier.align(Alignment.CenterVertically))
                    Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Stepper(chk.toString(), { chk = (chk - 5).coerceIn(10, 90); save() }, { chk = (chk + 5).coerceIn(10, 90); save() }, enabled = !lock); Text("%", style = sx(15f))
                    }
                }
                Text("TRACKING ${100 - chk}% · CHECKLIST $chk%".let { "Tracking ${100 - chk}% · Checklist $chk%" }, style = sx(11.5f, FontWeight.Medium, Plex, T.Ink.copy(alpha = 0.6f)).copy(letterSpacing = 0.46.sp), modifier = Modifier.padding(top = 10.dp))
                Note("On a day with a locked checklist, this share of the 100 points comes from the checklist and the rest from tracked time. With no checklist, time is worth all 100. Past days keep the split they had.", Modifier.padding(top = 8.dp))
            }
            if (msg.isNotEmpty()) Text(msg, style = sx(13f, color = T.Danger), modifier = Modifier.padding(top = 10.dp))
        }
    }
}

private val DOW = listOf("S", "M", "T", "W", "T", "F", "S")

@Suppress("UNCHECKED_CAST")
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RepeatPage(uid: String, acct: Map<String, Any?>) {
    // website secRecurring(): a plain list (dot or tally, the name, "Count to · Worth · [Every day ⌄]", ×) and the add form like Today's plan
    val scope = rememberCoroutineScope()
    val list = (acct["recurring"] as? List<*>)?.mapNotNull { it as? Map<String, Any?> } ?: emptyList()
    var text by remember { mutableStateOf("") }
    var weight by remember { mutableStateOf(5.0) }
    var counter by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf("10") }
    var sch by remember { mutableStateOf<Map<String, Any?>>(emptyMap()) }
    var formOpen by remember { mutableStateOf(false) }
    var openId by remember { mutableStateOf("") }
    val NAMES = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
    val ORDER = listOf(1, 2, 3, 4, 5, 6, 0)
    fun mode(r: Map<String, Any?>): String { val wd = r["wd"] as? List<*>; return if (wd != null && wd.isNotEmpty()) "w" else if (num(r["n"]) >= 2) "n" else "d" }
    fun label(r: Map<String, Any?>): String = when (mode(r)) {
        "n" -> "Every ${num(r["n"]).toInt()} days"
        "w" -> { val d = (r["wd"] as List<*>).map { num(it).toInt() }.sortedBy { ORDER.indexOf(it) }
            if (d.size == 1) "Every " + NAMES[d[0]] else if (d == listOf(1, 2, 3, 4, 5)) "Weekdays" else if (d == listOf(6, 0)) "Weekends" else d.joinToString(", ") { NAMES[it].take(3) } }
        else -> "Every day"
    }
    fun nextText(r: Map<String, Any?>): String {
        var d = java.time.LocalDate.parse(todayKey())
        val t0 = d
        for (i in 0 until 400) { if (recDue(r, d.toString())) return if (d == t0) "today" else if (d == t0.plusDays(1)) "tomorrow" else d.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM")); d = d.plusDays(1) }
        return ""
    }
    fun persist(nl: List<Map<String, Any?>>, done: String = "") { scope.launch { try { saveRecurring(uid, nl); applyRecurring(uid, acct + ("recurring" to nl), todayKey()); if (done.isNotEmpty()) Toasts.show(done) } catch (e: Exception) { Toasts.show("Could not save: " + (e.message ?: "").take(100)) } } }
    @Composable fun RepBtn(t: String, open: Boolean, onClick: () -> Unit) {
        val rot by androidx.compose.animation.core.animateFloatAsState(if (open) -135f else 45f, tween(200), label = "rb")
        Row(Modifier.clickable(onClick = onClick).drawBehind { drawLine(Color(if (open) 0x80FFFFFF else 0x47FFFFFF), androidx.compose.ui.geometry.Offset(0f, size.height - 1f), androidx.compose.ui.geometry.Offset(size.width, size.height - 1f), 1f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(1.5f, 2f))) }, verticalAlignment = Alignment.CenterVertically) {
            Text(t, style = sx(12f, family = Plex, color = if (open) T.Ink2 else T.Ink3))
            Box(Modifier.padding(start = 5.dp, end = 1.dp).size(4.dp).graphicsLayer { rotationZ = rot }.drawBehind { val c = (if (open) T.Ink2 else T.Ink3).copy(alpha = 0.7f); drawLine(c, androidx.compose.ui.geometry.Offset(size.width, 0f), androidx.compose.ui.geometry.Offset(size.width, size.height), 1f); drawLine(c, androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, size.height), 1f) })
        }
    }
    @Composable fun RepPanel(v: Map<String, Any?>, change: (Map<String, Any?>) -> Unit) {
        val m = mode(v)
        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Seg(listOf("d" to "Every day", "w" to "Days of the week", "n" to "Every few days"), m) { k ->
                change(when (k) { "d" -> emptyMap(); "w" -> mapOf("wd" to listOf((java.time.LocalDate.parse(todayKey()).dayOfWeek.value % 7).toLong())); else -> mapOf("n" to 3L, "from" to todayKey()) })
            }
            if (m == "w") {
                val wd = (v["wd"] as List<*>).map { num(it).toInt() }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ORDER.forEach { d ->
                        val on = wd.contains(d)
                        Box(Modifier.size(34.dp).clip(CircleShape).background(if (on) Color(0x248EA8FF) else Color(0x08FFFFFF), CircleShape).border(1.dp, if (on) Color(0x808EA8FF) else T.Edge, CircleShape).clickable {
                            val nx = if (on) wd - d else wd + d
                            if (nx.isNotEmpty()) change(if (nx.size == 7) emptyMap() else mapOf("wd" to nx.map { it.toLong() }))
                        }, contentAlignment = Alignment.Center) { Text(NAMES[d].take(1), style = sx(13f, FontWeight.Medium, color = if (on) T.Ink else T.Ink3)) }
                    }
                }
            } else if (m == "n") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Every", style = sx(14f, color = T.Ink2))
                    var nt by remember(v["n"]) { mutableStateOf(num(v["n"]).toInt().toString()) }
                    SInput(nt, { t -> nt = t.filter { it.isDigit() }.take(3); nt.toIntOrNull()?.let { n -> if (n in 2..365) change(mapOf("n" to n.toLong(), "from" to (v["from"] ?: todayKey()))) } }, Modifier.width(84.dp), mono = true, center = true, number = true, height = 48.dp, onBlur = { if ((nt.toIntOrNull() ?: 0) !in 2..365) nt = num(v["n"]).toInt().toString() })
                    Text("days", style = sx(14f, color = T.Ink2))
                }
            }
            if (m != "d") Text("Next: " + nextText(v).ifEmpty { "not soon" }, style = sx(12f, family = Plex, color = T.Ink3))
        }
    }
    Section("Repeating items") {
        Column {
            Note("Things you do again and again. They land in Today\u2019s plan on the days they are due, so you only plan what is new. Every day, unless you tap the small repeat label. Worth says how much an item matters next to the others.")
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (list.isEmpty()) Text("Nothing yet. Add 30 pull-ups, 8 glasses of water, washing the dishes, or a bath every 5 days.", style = sx(13f, color = T.Ink3), modifier = Modifier.padding(vertical = 6.dp))
                list.forEachIndexed { i, r ->
                    val id = r["id"].toString(); val isC = r["kind"] == "counter"
                    Column {
                        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge))
                        Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (isC) Ico("M5.4 5.4v13.2M9.6 5.4v13.2M13.8 5.4v13.2M18 5.4v13.2M3 16.8l18-7.2", 18.dp, T.Ink2, 1.7f) else Box(Modifier.size(8.dp).background(T.Ink3, CircleShape))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text((r["text"] as? String).orEmpty(), style = sx(15f, FontWeight.Medium))
                                FlowRow(verticalArrangement = Arrangement.Center) {
                                    Text((if (isC) "Count to ${num(r["target"]).toInt()} · " else "") + "Worth ${trimNum(num(r["weight"]))} · ", style = sx(12f, family = Plex, color = T.Ink3))
                                    RepBtn(label(r), openId == id) { openId = if (openId == id) "" else id }
                                }
                            }
                            Box(Modifier.size(32.dp).clip(CircleShape).clickable { if (openId == id) openId = ""; persist(list.filter { it["id"] != r["id"] }, "Removed from your repeating items. Today\u2019s plan keeps it.") }, contentAlignment = Alignment.Center) { Text("×", style = sx(18f, color = T.Ink3)) }
                        }
                        if (openId == id) Box(Modifier.padding(bottom = 10.dp)) { RepPanel(r) { nx -> val m2 = r.toMutableMap(); m2.remove("wd"); m2.remove("n"); m2.remove("from"); m2.putAll(nx); persist(list.map { if (it["id"] == r["id"]) m2 else it }) } }
                    }
                }
            }
            if (list.size >= 10) Note("You have 10 repeating items, the most there is room for.", Modifier.padding(top = 8.dp))
            else Column(Modifier.padding(top = 14.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge))
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(text, { text = it.take(80) }, Modifier.weight(1f), singleLine = true, placeholder = { Text(if (counter) "30 pull-ups" else "Wash the dishes") })
                    KindBtn(counter, 48.dp, 14.dp, 20.dp) { counter = !counter }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (counter) Column(Modifier.align(Alignment.Bottom), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Count to", style = sx(12f, color = T.Ink3))
                        OutlinedTextField(target, { target = it.filter { c -> c.isDigit() }.take(4) }, Modifier.width(88.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    Column(Modifier.align(Alignment.Bottom), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Worth", style = sx(12f, color = T.Ink3)); NumStepper(weight, 1.0, 100.0) { weight = it }
                    }
                    Box(Modifier.weight(1f))
                    Box(Modifier.align(Alignment.Bottom)) { PlusBtn({
                        val tx = text.replace(Regex("\\s+"), " ").trim()
                        if (tx.isEmpty()) { Toasts.show("Write the item first."); return@PlusBtn }
                        val tg = (target.toIntOrNull() ?: 10).let { if (it >= 1) it else 10 }
                        val m = mutableMapOf<String, Any?>("id" to "r" + java.util.UUID.randomUUID().toString().replace("-", "").take(8), "kind" to (if (counter) "counter" else "task"), "text" to tx.take(80), "weight" to (if (weight > 0) weight else 5.0), "target" to (if (counter) tg.coerceIn(1, 9999).toLong() else 0L))
                        m.putAll(sch)
                        text = ""; sch = emptyMap(); formOpen = false
                        persist(list + m, if (mode(m) == "d") "Added. It will be in Today\u2019s plan every day." else "Added. " + label(m) + ". Next in your plan: " + nextText(m) + ".")
                    }) }
                }
                Box { RepBtn(label(sch), formOpen) { formOpen = !formOpen } }
                if (formOpen) RepPanel(sch) { sch = it }
            }
        }
    }
}

@Composable
private fun NumF(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, decimal: Boolean = true) {
    OutlinedTextField(value, onChange, modifier, singleLine = true, label = { Text(label) }, keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WastePage(uid: String, c: Cfg) {
    // website secWaste(): the switch, Default/Custom, and in Custom three sentences with the numbers inside; saves at once
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(c.wasteOn) }
    var custom by remember { mutableStateOf(c.custom) }
    var start by remember { mutableStateOf(trimNum(c.rule.start)) }
    var r1 by remember { mutableStateOf(trimNum(c.rule.r1)) }
    var z2 by remember { mutableStateOf(trimNum(c.rule.z2)) }
    var r2 by remember { mutableStateOf(trimNum(c.rule.r2)) }
    var msg by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun save(now: Boolean = false) {
        job?.cancel()
        job = scope.launch {
            if (!now) kotlinx.coroutines.delay(400)
            try { saveTracking(uid, todayKey(), on, custom, (start.toDoubleOrNull() ?: 5.0).coerceIn(0.0, 16.0), (r1.toDoubleOrNull() ?: 12.0).toInt().coerceIn(1, 120), (z2.toDoubleOrNull() ?: 8.0).coerceIn(0.0, 17.0), (r2.toDoubleOrNull() ?: 6.0).toInt().coerceIn(1, 120), c.idleOn, c.idleMode, c.idleAt, c.idleEnd); msg = "" } catch (e: Exception) { msg = (e.message ?: "Could not save.").take(160) }
        }
    }
    val lock = rulesLocked(LiveCache.day(uid, todayKey()))
    Section("Wasted time", right = { Switch(on, { on = it; save(true) }, enabled = !lock) }) {
        Column {
            if (lock) Note("No-cheat is on for today, so goals and penalty rules are locked until tomorrow. Idle time stays free to change.", Modifier.padding(bottom = 12.dp))
            if (!on) { Note("Off. Nothing is wasted and no points come off.") }
            else {
                Seg(listOf("default" to "Default", "custom" to "Custom"), if (custom) "custom" else "default") { m -> if (lock) return@Seg; custom = m == "custom"; if (!custom) { start = "5"; r1 = "12"; z2 = "8"; r2 = "6" }; save(true) }
                if (!custom) Note("Points start coming off after ${start} hours of wasted time: 1 point every ${r1} minutes, then 1 point every ${r2} minutes after ${z2} hours.", Modifier.padding(top = 12.dp))
                else {
                    @Composable fun F(v: String, set: (String) -> Unit, min: Double, max: Double) = SInput(v, { t -> val f = t.filter { ch -> ch.isDigit() || ch == '.' }.take(5); set(f); val d = f.toDoubleOrNull(); if (d != null && d in min..max) save() }, Modifier.width(66.dp), mono = true, center = true, number = true, height = 36.dp, enabled = !lock)
                    @Composable fun Line(first: Boolean, content: @Composable RowScope.() -> Unit) = Column { if (!first) Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge)); FlowRow(Modifier.padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content(this) } }
                    Column(Modifier.padding(top = 16.dp)) {
                        Line(true) { Text("Points come off after", style = sx(14f, color = T.Ink2), modifier = Modifier.align(Alignment.CenterVertically)); F(start, { start = it; val s0 = it.toDoubleOrNull(); if (s0 != null) { val gap = maxOf(0.0, (c.rule.z2 - c.rule.start)); z2 = trimNum(minOf(17.0, s0 + gap)) } }, 0.0, 16.0); Text("hours", style = sx(14f, color = T.Ink2), modifier = Modifier.align(Alignment.CenterVertically)) }
                        Line(false) { Text("Then 1 point every", style = sx(14f, color = T.Ink2), modifier = Modifier.align(Alignment.CenterVertically)); F(r1, { r1 = it }, 1.0, 120.0); Text("min", style = sx(14f, color = T.Ink2), modifier = Modifier.align(Alignment.CenterVertically)) }
                        Line(false) { Text("After", style = sx(14f, color = T.Ink2), modifier = Modifier.align(Alignment.CenterVertically)); F(z2, { z2 = it }, 0.0, 17.0); Text("hours, 1 point every", style = sx(14f, color = T.Ink2), modifier = Modifier.align(Alignment.CenterVertically)); F(r2, { r2 = it }, 1.0, 120.0); Text("min", style = sx(14f, color = T.Ink2), modifier = Modifier.align(Alignment.CenterVertically)) }
                    }
                    Note("A change reaches today and the days after. Earlier days keep the rules they were scored with.", Modifier.padding(top = 12.dp))
                }
            }
            if (msg.isNotEmpty()) Text(msg, style = sx(13f, color = T.Danger), modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IdlePage(uid: String, c: Cfg) {
    // website secIdle(): switch (needs wasted time on), After my first timer / From a set time, start and end times, notes; saves at once
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val off = !c.wasteOn
    var on by remember { mutableStateOf(c.idleOn) }
    var mode by remember { mutableStateOf(c.idleMode) }
    var at by remember { mutableStateOf(c.idleAt) }
    var end by remember { mutableStateOf(c.idleEnd) }
    var msg by remember { mutableStateOf("") }
    fun save() { scope.launch { try { saveTracking(uid, todayKey(), c.wasteOn, c.custom, c.rule.start, c.rule.r1.toInt(), c.rule.z2, c.rule.r2.toInt(), on, mode, at, end); msg = "" } catch (e: Exception) { msg = (e.message ?: "Could not save.").take(160) } } }
    fun clock(hhmm: String): String { val p = hhmm.split(":"); val h = p[0].toInt(); val m = p.getOrElse(1) { "0" }.toInt(); return java.time.LocalTime.of(h, m).format(java.time.format.DateTimeFormatter.ofPattern("h:mm a")) }
    @Composable fun TimeBox(v: String, set: (String) -> Unit) {
        val sh = RoundedCornerShape(14.dp)
        Box(Modifier.width(132.dp).height(40.dp).background(Color(0x0DFFFFFF), sh).border(1.dp, T.Edge, sh).clip(sh).clickable {
            val p = (if (v.isEmpty()) "23:00" else v).split(":")
            android.app.TimePickerDialog(ctx, { _, h, m -> set("%02d:%02d".format(h, m)) }, p[0].toInt(), p[1].toInt(), false).show()
        }.padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) { Text(if (v.isEmpty()) "--:-- --" else clock(v), style = sx(14f, family = Plex, color = if (v.isEmpty()) T.Ink3 else T.Ink)) }
    }
    Section("Idle time", right = { Switch(on && !off, { on = it; save() }, enabled = !off) }) {
        Column {
            Note(if (off) "Turn on wasted time first." else "When no timer is running, the time that passes goes into wasted time. Off by default.")
            if (on && !off) Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Seg(listOf("first" to "After my first timer", "time" to "From a set time"), mode) { mode = it; save() }
                if (mode == "time") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("Starts every day at", style = sx(14f, color = T.Ink2), modifier = Modifier.align(Alignment.CenterVertically)); TimeBox(at) { at = it; save() } }
                    Note("If you meant to be up at ${clock(at)} and started later, that gap is already counted as wasted until you start a timer on one of your goals.")
                } else Note("Wasted time starts counting when you start your first timer each day, and keeps running whenever no timer is.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Ends every day at", style = sx(14f, color = T.Ink2), modifier = Modifier.align(Alignment.CenterVertically)); TimeBox(end) { end = it; save() }
                    if (end.isNotEmpty()) Ghost("Clear", { end = ""; save() }, Modifier.align(Alignment.CenterVertically), height = 38.dp)
                }
                Note(if (end.isNotEmpty()) (if (mode == "time" && end <= at && end != "00:00") "That end time is not later than the start, so it is ignored and idle time runs to midnight." else "Idle time stops counting at ${clock(end)} each day, so your sleep is not wasted time. A new end time also applies to today, unless it would remove idle time already recorded.") else "Not set: idle time counts for up to 17 hours, until midnight. Set an end time (for example when you go to bed) so sleep is not counted.")
                Note("Changes to the start take over from tomorrow. Idle time already recorded today stays as it is, even if you switch idle time off.")
            }
            if (msg.isNotEmpty()) Text(msg, style = sx(13f, color = T.Danger), modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Suppress("UNCHECKED_CAST")
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SoundsPage(uid: String, a: Map<String, Any?>) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dev = remember { Clocks.devId(ctx) }
    val snd = (a["sound"] as? Map<String, Any?>) ?: emptyMap()
    val only = (snd["only"] as? String).orEmpty()
    val timer = (snd["timer"] as? String) ?: "glass"
    val tick = snd["tick"] != false
    fun put(k: String, v: Any?) { scope.launch { try { Repo.acctRef(uid).update(FieldPath.of("sound", k), v).await() } catch (e: Exception) { try { Repo.acctRef(uid).update(FieldPath.of("sound"), mapOf("timer" to timer, "tick" to tick, k to v)).await() } catch (e2: Exception) { } } } }
    Section("Sounds") {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Note("Which device plays sound? Handy when your headphones are on only one of them.")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile("All my devices", "Every device that has Seventeen open plays the sound", only.isEmpty(), Modifier.weight(1f)) { put("only", "") }
                Tile("Only this device (Tablet or phone)", "Other devices stay silent for timers and focus sounds", only == dev, Modifier.weight(1f)) { put("only", dev); put("onlyName", "Tablet or phone") }
            }
            // website: when another device was chosen, say so here instead of leaving both choices empty
            if (only.isNotEmpty() && only != dev) Note("Right now only your ${((snd["onlyName"] as? String).orEmpty().ifEmpty { "other device" }).lowercase()} plays sound. This device is silent for timers and focus sounds (you can still tap play yourself). If that device is closed, nothing plays.")
            if (!ClockNote.allowed(ctx)) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Notifications are off for Seventeen, so a running clock is not shown outside the app.", style = sx(13f, color = T.Ink2), modifier = Modifier.weight(1f))
                Ghost("Turn on", { try { ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)) } catch (e: Exception) { } }, height = 40.dp)
            }
            Note("Timer finished. Each lasts about three seconds. Tap one to hear it. It also rings when you are in another app or the screen is off.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Chimes.LIST.forEach { (id, n, h) -> Tile(n, h, timer == id, Modifier.width(138.dp)) { put("timer", id); Chimes.timer(id) } }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Tick when you finish an item", style = sx(14f, FontWeight.Medium)); Text("A very soft, short sound on the checklist.", style = sx(12f, color = T.Ink3), modifier = Modifier.padding(top = 3.dp)) }
                Switch(tick, { put("tick", it) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportPage(uid: String, data: Loaded?, a: Map<String, Any?>) {
    val ctx = LocalContext.current
    var range by remember { mutableStateOf("30") }
    val today = todayKey()
    // today comes from the live copy, so the report never shows an older score than Today
    val live = LiveCache.day(uid, today)
    val all = (data?.days ?: emptyList()).let { l -> if (live == null) l else l.filter { it.first != today } + (today to live) }
    var from by remember { mutableStateOf("") }; var to by remember { mutableStateOf("") }
    val tn = dayNum(today)
    val pick = all.filter { (k, _) ->
        val n = dayNum(k)
        when (range) { "pick" -> (from.isEmpty() || k >= from) && (to.isEmpty() || k <= to); "30" -> n > tn - 30 && n <= tn; "month" -> k.take(7) == today.take(7); "last" -> { val c = java.time.LocalDate.now().minusMonths(1); k.take(7) == "%04d-%02d".format(c.year, c.monthValue) }; else -> true }
    }
    val now = Tm.now()
    // every day keeps the goals and rules it was scored with, and its idle time: the same numbers as History and the website
    val scored = pick.map { (k, d) -> Triple(k, breakdownAt(if (k == today) Clocks.withLive(d, a, k, now) else d, cfgAt(a, k, today), now), d) }.filter { it.second.started }
    Section("Report and data") {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Note("Pick any stretch of time, like last June, to see your best day, worst day and average. Download it all to keep or analyse.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("30" to "Last 30 days", "month" to "This month", "last" to "Last month", "all" to "All time").forEach { (k, l) -> Chip(l, range == k, { range = k }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf("From" to from, "To" to to).forEachIndexed { i, (l, v) ->
                    Ghost(l + " " + (if (range == "pick" && v.isNotEmpty()) java.time.LocalDate.parse(v).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")) else "…"), {
                        val d0 = if (v.isNotEmpty()) java.time.LocalDate.parse(v) else java.time.LocalDate.now()
                        val dp = android.app.DatePickerDialog(ctx, { _, y, m, dd -> val k = java.time.LocalDate.of(y, m + 1, dd).toString(); if (range != "pick") { from = ""; to = "" }; if (i == 0) from = k else to = k; range = "pick" }, d0.year, d0.monthValue - 1, d0.dayOfMonth)
                        dp.datePicker.maxDate = System.currentTimeMillis(); dp.show()
                    }, height = 40.dp)
                }
            }
            if (range == "pick" && from.isNotEmpty() && to.isNotEmpty() && from > to) Text("The start date is after the end date.", style = sx(13f, color = T.Danger))
            else if (scored.isEmpty()) Text("No tracked days in this range.", style = sx(13f, color = T.Ink3))
            else {
                val best = scored.maxByOrNull { it.second.total }!!; val worst = scored.minByOrNull { it.second.total }!!
                val avg = scored.sumOf { it.second.total }.toDouble() / scored.size
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for ((l, v, s) in listOf(Triple("Average", avg.roundToInt().toString(), "${scored.size} days"), Triple("Best day", best.second.total.toString(), best.first), Triple("Worst day", worst.second.total.toString(), worst.first)))
                        Column(Modifier.weight(1f).card().padding(14.dp)) { Text(l, style = sx(12f, color = T.Ink3)); GradText(v, if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp <= 559) 24f else 32f, FontWeight.ExtraBold, softWrap = false); Text(if (s.length == 10 && s[4] == '-') java.time.LocalDate.parse(s).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")) else s, style = sx(11f, color = T.Ink3, family = Plex)) }
                }
            }
            if (!(range == "pick" && from.isNotEmpty() && to.isNotEmpty() && from > to) && scored.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              Ghost("Copy for AI", {
                // the same text as the website's button: what every number means, then one line per day
                val byKey = all.toMap()
                val of = { k: String -> val d = byKey[k]; val b = breakdownAt(if (k == today) Clocks.withLive(d, a, k, now) else d, cfgAt(a, k, today), now); if (b.started) b to (d?.get("nc") == true) else null }
                val rows = scored.sortedBy { it.first }.map { (k, b, d) -> RepRow(k, b, d?.get("nc") == true, (d?.get("plan") as? Map<*, *>)?.get("locked") == true) }
                val txt = AiReport.text(parseCfg(a["cfg"]), rows, weekStat(today, of), weekStat(plusDays(today, -7), of))
                val done = try { (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Seventeen report", txt)); true } catch (e: Exception) { false }
                Toasts.show(if (done) "Copied. Paste it into Claude or ChatGPT." else "Could not copy here. Use Download CSV instead.")
              })
              Ghost("Download CSV", {
                val names = scored.flatMap { r -> r.second.parts.map { it.name } }.distinct() // goals can change over time: each gets its own column
                val sb = StringBuilder("date,score," + names.joinToString(",") { it.replace(",", " ") + " minutes" } + ",wasted minutes,checklist done,checklist total\n")
                for ((k, b, _) in scored.sortedBy { it.first }) sb.append(k).append(',').append(b.total).append(',').append(names.joinToString(",") { n -> b.parts.filter { it.name == n }.sumOf { it.ms }.let { (it / 60000).roundToInt().toString() } }).append(',').append((b.wasted / 60000).roundToInt()).append(',').append(b.planDone).append(',').append(b.planCount).append('\n')
                val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Seventeen report").putExtra(Intent.EXTRA_TEXT, sb.toString())
                ctx.startActivity(Intent.createChooser(i, "Share your report"))
              })
            }
            Note("Copy for AI starts with instructions that explain Seventeen and every number. Paste it into Claude or ChatGPT and ask for a review of your days.")
        }
    }
}

@Composable
private fun AppsPage(uid: String, a: Map<String, Any?>, onOpenInk: () -> Unit, onTour: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var quick by remember(a["inkQuick"]) { mutableStateOf(a["inkQuick"] == true) }
    var mini by remember(a["inkTmr"]) { mutableStateOf((a["inkTmr"] as? Boolean) ?: ctx.getSharedPreferences("inkmini", 0).getBoolean("on", false)) }
    Section("More Productivity Apps") {
        // website secApps(): pp-note, .app-card (radius 18, 14 pad), then .qk-row cards (radius 16, 12/14 pad, 12 apart)
        Column {
            Note("Handy tools that live inside Seventeen and use the same login.")
            Row(Modifier.padding(top = 12.dp).fillMaxWidth().background(T.Tile, RoundedCornerShape(18.dp)).border(1.dp, T.Edge, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).clickable { onOpenInk() }.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(46.dp).background(T.Glow.copy(alpha = 0.14f), RoundedCornerShape(14.dp)).border(1.dp, T.Edge, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { Ico("M4 20l1-5L16 4l4 4L9 19z M14 6l4 4", 24.dp, T.Ink, 1.7f) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) { Text("Ink Notebooks", style = sx(16f, FontWeight.SemiBold)); Text("Handwritten notes, mind maps, live sharing and voice recordings. Your notes sync to your account.", style = sx(12.5f, color = T.Ink3).copy(lineHeight = 17.5.sp)) }
                Box(Modifier.border(1.dp, T.Edge2, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 7.dp)) { Text("Open", style = sx(13f, FontWeight.SemiBold)) }
            }
            Row(Modifier.padding(top = 12.dp).fillMaxWidth().background(T.Tile, RoundedCornerShape(16.dp)).border(1.dp, T.Edge, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Quick switch", style = sx(14.5f, FontWeight.SemiBold))
                    Text("Tap the Seventeen title at the top to drop a small menu and jump into Ink Notes with a splash. Works on every device on this account.", style = sx(12.5f, color = T.Ink3).copy(lineHeight = 17.5.sp))
                    if (quick) Text("Show me how", style = sx(12.5f, color = Color(0xFF8FB0FF)).copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline), modifier = Modifier.clickable { onTour() })
                }
                Switch(quick, { quick = it; scope.launch { try { Repo.acctRef(uid).update("inkQuick", it).await() } catch (e: Exception) { } }; if (it) onTour() })
            }
            Row(Modifier.padding(top = 12.dp).fillMaxWidth().background(T.Tile, RoundedCornerShape(16.dp)).border(1.dp, T.Edge, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Mini timer in Ink Notes", style = sx(14.5f, FontWeight.SemiBold))
                    Text("A tiny movable timer inside Ink Notes. Tap: pause or resume. Double tap: next goal. Triple tap: back to Seventeen. Off by default.", style = sx(12.5f, color = T.Ink3).copy(lineHeight = 17.5.sp))
                }
                Switch(mini, { mini = it; ctx.getSharedPreferences("inkmini", 0).edit().putBoolean("on", it).apply(); scope.launch { try { Repo.acctRef(uid).update("inkTmr", it).await() } catch (e: Exception) { } } })
            }
        }
    }
}

@Suppress("UNCHECKED_CAST")
@Composable
private fun HistPage(uid: String, a: Map<String, Any?>) {
    val scope = rememberCoroutineScope()
    val lv = HistShare.level(a); val n = HistShare.groupCodes(a).size
    var ask by remember { mutableStateOf(0) }
    var cal by remember { mutableStateOf(false) }
    fun apply(v: Int) {
        scope.launch {
            try {
                val m = hashMapOf<String, Any?>("share" to v); if (v == 0) m["histDrop"] = true
                Repo.acctRef(uid).set(m, com.google.firebase.firestore.SetOptions.merge()).await()
                HistShare.err = ""; HistShare.kick++
            } catch (e: Exception) { Toasts.show("Could not save: " + (e.message ?: "").take(80)) }
        }
    }
    Section("History sharing") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Note("Let people in your groups open a calendar of your past days, coloured from red-orange (a rough day) through purple to icy blue (a great one). You choose how much they see. Off by default.")
            BoxWithConstraints {
                val wide = maxWidth > 440.dp
                Seg(listOf("0" to "Off", "1" to (if (wide) "Scores only" else "Scores"), "2" to (if (wide) "Scores and checklist" else "+ Checklist")), lv.toString()) { k -> val v = k.toInt(); if (v == lv) Unit else if (v > lv) ask = v else apply(v) }
            }
            if (lv == 1) Text("They see each day\u2019s score, hours tracked, wasted time and how many tasks you finished, but not what the tasks are.", style = sx(13f, color = T.Ink3))
            if (lv == 2) Text("They also see your checklist items and how your time was split across your goals. Items that came from your Google Calendar only show as \u201cCalendar event\u201d.", style = sx(13f, color = T.Ink3))
            when {
                lv == 0 -> Text("Nobody can open your calendar. You can still open your own, and friends who share theirs.", style = sx(13f, color = T.Ink3))
                n == 0 -> Text("Start or join a group above and your calendar becomes available to it.", style = sx(13f, color = T.Ink3))
                HistShare.err == "rules" -> RulesFix { HistShare.err = ""; HistShare.kick++ }
                HistShare.err == "net" && !HistShare.ok -> Text("Could not reach your account just now. This tries again by itself.", style = sx(13f, color = T.Danger))
                else -> Text(if (HistShare.ok) "Shared with $n " + (if (n == 1) "group" else "groups") + ". It updates as your day changes." else "Sharing\u2026", style = sx(13f, color = T.Ink3))
            }
            Text("Open my calendar", style = sx(13f, color = T.C1).copy(textDecoration = TextDecoration.Underline), modifier = Modifier.clickable { cal = true })
        }
    }
    if (ask > 0) ConfirmDialog(if (ask == 2) "Share scores and checklist?" else "Share your scores?",
        (if (ask == 2) "People in your groups will be able to open a calendar of your past days with each score, hours, wasted time, and the names of your checklist items." else "People in your groups will be able to open a calendar of your past days with each score, hours, wasted time and how many tasks you finished. They will not see what the tasks are.") + " You can switch it off any time and it disappears.",
        "Share", "Not now", { val v = ask; ask = 0; apply(v) }, { ask = 0 })
    if (cal) CalendarSheet(CalTarget(true, uid, (a["name"] as? String).orEmpty(), "", "", lv), null) { cal = false }
}

@Composable
private fun LeaderPage(uid: String, a: Map<String, Any?>, onOpenBoard: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val slug = remember { (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.email ?: "").substringBefore("@") }
    val groups = (a["groups"] as? List<*>)?.mapNotNull { it as? Map<String, Any?> } ?: emptyList()
    var create by remember { mutableStateOf("") }
    var join by remember { mutableStateOf("") }
    var leave by remember { mutableStateOf<Map<String, Any?>?>(null) }
    fun gname(g: Map<String, Any?>) = ((g["name"] as? String)?.ifBlank { null }) ?: (g["code"] as? String ?: "")
    fun copy(g: Map<String, Any?>) {
        val code = g["code"] as? String ?: return
        (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("invite", inviteText(gname(g), code)))
        Toasts.show("Invite copied. Send it to your friends.")
    }
    Section("Leaderboard") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Note("Compete with friends. Start a group and send them the code, or join theirs. Only your name, today's score and 7-day average are shared, and only with people who have the code. Your history stays private unless you switch on History sharing below.")
            groups.forEach { g ->
                Row(Modifier.fillMaxWidth().card().padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(gname(g), style = sx(15f, FontWeight.SemiBold)); Text(g["code"] as? String ?: "", style = sx(11f, color = T.Ink3, family = Plex), modifier = Modifier.padding(top = 2.dp)) }
                    Text("Copy invite", style = sx(13f, color = T.C1).copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline), modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { copy(g) }.padding(10.dp))
                    Box(Modifier.size(40.dp).clip(CircleShape).clickable { leave = g }, contentAlignment = Alignment.Center) { Ico(Ic.X, 14.dp, T.Ink3) }
                }
            }
            if (groups.isNotEmpty()) Ghost("Open the Board", onOpenBoard, height = 44.dp)
            if (groups.size >= 5) Text("You are in 5 groups, the most for now.", style = sx(13f, color = T.Ink3))
            else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(create, { create = it.take(90) }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Group name, e.g. ACCA gang") })
                    Ghost("Start group", {
                        val n = create.replace(Regex("\\s+"), " ").trim().take(30)
                        if (n.isEmpty()) { Toasts.show("Give the group a name."); return@Ghost }
                        scope.launch { try { val code = newGroupCode(); changeGroups(uid) { l -> l.add(mutableMapOf("code" to code, "name" to n)) }; publishBoard(uid, slug); create = ""; (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("invite", inviteText(n, code))); Toasts.show("Group started. Invite copied, send it to your friends.") } catch (e: Exception) { Toasts.show("Could not start the group: " + (e.message ?: "").take(80)) } }
                    }, height = 48.dp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(join, { join = it.take(90) }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Paste a code, e.g. S17-AB12CD") })
                    Ghost("Join", {
                        val code = parseGroupCode(join)
                        if (code.isEmpty()) { Toasts.show("That does not look like a group code. It starts with S17-."); return@Ghost }
                        if (groups.any { it["code"] == code }) { Toasts.show("You are already in that group."); return@Ghost }
                        scope.launch { try { changeGroups(uid) { l -> l.add(mutableMapOf("code" to code, "name" to "")) }; publishBoard(uid, slug); join = ""; Toasts.show("Joined. Open Board to see everyone.") } catch (e: Exception) { Toasts.show("Could not join: " + (e.message ?: "").take(80)) } }
                    }, height = 48.dp)
                }
            }
        }
    }
    leave?.let { g ->
        ConfirmDialog("Leave " + gname(g) + "?", "You will disappear from its board. You can join again with the code.", "Leave", "Stay", { leave = null; scope.launch { try { (g["code"] as? String)?.let { c -> try { HistShare.dropMine(uid, c) } catch (e: Exception) {} }; changeGroups(uid) { l -> l.removeAll { it["code"] == g["code"] } }; publishBoard(uid, slug); Toasts.show("You left the group.") } catch (e: Exception) { Toasts.show("Could not leave: " + (e.message ?: "").take(80)) } } }, { leave = null })
    }
}
