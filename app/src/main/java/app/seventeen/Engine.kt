@file:Suppress("UNCHECKED_CAST")
package app.seventeen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.FieldPath
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max

private fun mp(v: Any?): Map<String, Any?> = (v as? Map<String, Any?>) ?: emptyMap()
private fun timersOf(a: Map<String, Any?>?): List<Map<String, Any?>> = ((a?.get("timers") as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<String, Any?> }

/** Ask the Today page to show the running clock. */
object Jump { var clock by mutableIntStateOf(0); var done = 0; var timer = false; var open by mutableIntStateOf(0); var opened = 0 }

/**
 * Everything that must keep going whatever page is open, like on the website: timers finish and ring, running clocks are saved, idle time starts,
 * repeating items land in the plan, the focus sound follows the clocks, and friends see the newest score. It used to live in the Today page, so it stopped on every other page.
 */
@Composable
fun TodayEngine(uid: String) {
    val ctx = LocalContext.current
    val dev = remember { Clocks.devId(ctx) }
    val slug = remember { (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.email ?: "").substringBefore("@") }
    val key by produceState(todayKey()) { while (true) { delay(1000); value = todayKey() } }
    var acct by remember { mutableStateOf(LiveCache.acct(uid)) }
    var day by remember(key) { mutableStateOf(LiveCache.day(uid, key)) }
    var loaded by remember(key) { mutableStateOf(LiveCache.hasDay(uid, key)) }
    LaunchedEffect(Unit) { Amb.init(ctx) }
    DisposableEffect(uid, key) {
        val l1 = Fast.listen(Repo.acctRef(uid)) { s, _ -> if (s != null) { acct = s.data ?: emptyMap(); LiveCache.putAcct(uid, acct) } }
        val l2 = Fast.listen(Repo.dayRef(uid, key)) { s, _ -> if (s != null) { day = s.data; loaded = true; LiveCache.putDay(uid, key, s.data) } }
        onDispose { l1.remove(); l2.remove() }
    }
    val aSeen by rememberUpdatedState(acct); val dSeen by rememberUpdatedState(day); val lSeen by rememberUpdatedState(loaded)
    // Straight from the listeners: with the app in the background the page is asleep and its own copy is old, and an old copy would go on counting a clock that was paused elsewhere.
    fun aNow() = LiveCache.acct(uid) ?: aSeen
    fun dNow() = if (LiveCache.hasDay(uid, key)) LiveCache.day(uid, key) else dSeen
    fun lNow() = lSeen || LiveCache.hasDay(uid, key)
    // every second: a timer that reached zero is finished, once, and rings
    LaunchedEffect(uid) {
        while (true) {
            val a = aNow(); val now = Tm.now()
            // in the background the phone's alarm rings on time (ClockReceiver) after asking the account; this only steps in if that did not come
            if (a != null) for (t in timersOf(a)) if (t["running"] == true && num(t["endAt"]) > 0 && now >= TimerEnd.due(t, dev) + (if (Fore.on) 0 else 6000)) AppScope.s.launch { TimerEnd.run(ctx, uid, dev, a, t) }
            delay(1000)
        }
    }
    // the running clock outside the app: notification, alarms, and sounds that go on
    val clocksOn = acct.let { a -> a != null && (mp(a["sw"])["running"] == true || timersOf(a).any { it["running"] == true }) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ClockNote.refresh() }
    LaunchedEffect(uid) { ClockNote.watch(ctx, uid) }
    LaunchedEffect(Amb.playing, Amb.mix.map { it.id }) { ClockNote.refresh() }
    LaunchedEffect(clocksOn || Amb.playing) { // asked once, at the moment it is useful
        val sp = ctx.getSharedPreferences("clocknote", 0)
        if ((clocksOn || Amb.playing) && android.os.Build.VERSION.SDK_INT >= 33 && !sp.getBoolean("asked", false) && !ClockNote.allowed(ctx)) { sp.edit().putBoolean("asked", true).apply(); delay(600); try { ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) } catch (e: Exception) { } }
    }
    // every 5 seconds: idle time (website planIdle) and repeating items that are due and not in today's plan yet
    LaunchedEffect(uid, key) {
        var tried = 0L
        while (true) {
            val a = aNow(); val dn = dNow()
            if (a != null && lNow()) {
                try { planIdle(uid, a, dn, key, Tm.now()) } catch (e: Exception) { }
                val seen = ((dn?.get("rec") as? List<*>) ?: emptyList<Any>()).map { it.toString() }
                val due = ((a["recurring"] as? List<*>) ?: emptyList<Any>()).any { r -> val m = r as? Map<String, Any?>; m != null && m["id"].toString() !in seen && recDue(m, key) }
                val t = android.os.SystemClock.elapsedRealtime()
                if (due && (tried == 0L || t - tried > 20000)) { tried = t; try { applyRecurring(uid, a, key) } catch (e: Exception) { } } // without internet it is tried again later
            }
            delay(5000)
        }
    }
    val a = acct
    val anyRunning = a != null && (mp(a["sw"])["running"] == true || timersOf(a).any { it["running"] == true })
    // running clocks are saved every 30 seconds
    LaunchedEffect(anyRunning) { while (anyRunning) { delay(30000); val c = aNow() ?: continue; try { Clocks.saveRunning(uid, dev, c, Tm.now()) } catch (e: Exception) { } } }
    // friends see a new score a moment after it changes (nothing is written when nothing changed)
    var total by remember { mutableIntStateOf(-1) }
    LaunchedEffect(uid, key) { while (true) { val c = aNow(); if (c != null && lNow() && c["setupDone"] == true) { val n = Tm.now(); total = breakdownAt(Clocks.withLive(dNow(), c, key, n), cfgAt(c, key, key), n).total }; delay(5000) } }
    val inGroup = (a?.get("groups") as? List<*>)?.isNotEmpty() == true
    LaunchedEffect(total, key, inGroup, anyRunning, day?.get("nc")) { if (inGroup && total >= 0) { delay(3000); AppScope.s.launch { try { publishBoard(uid, slug) } catch (e: Exception) { } } } }
    // the focus sound can follow the clocks (never Wasted)
    val good = a != null && ((mp(a["sw"]).let { Clocks.linked(a, it) && it["cat"] != WASTE }) || timersOf(a).any { Clocks.linked(a, it) && it["cat"] != WASTE })
    val only = (mp(a?.get("sound"))["only"] as? String).orEmpty()
    if (a != null) LaunchedEffect(good, only) { Amb.clocks(good, only.isEmpty() || only == dev) }
}

/** The website's header pill: which goal is counting and for how long. One tap shows the clock, two quick taps move on to the next goal. */
@Composable
fun TrackPill(uid: String, acct: Map<String, Any?>?, modifier: Modifier, onShow: () -> Unit) {
    val a = acct ?: return
    val (kind, o) = Clocks.counting(a) ?: return
    val ctx = LocalContext.current; val dev = remember { Clocks.devId(ctx) }
    var now by remember { mutableLongStateOf(Tm.now()) }
    LaunchedEffect(Unit) { while (true) { now = Tm.now(); delay(250) } }
    val cfg = parseCfg(a["cfg"]); val i = cfg.cats.indexOfFirst { it.id == o["cat"] }
    val name = if (i >= 0) cfg.cats[i].name else "Wasted"; val col = if (i >= 0) catColor(i, cfg.cats[i].id) else T.Waste
    val secs = if (kind == "timer") max(0.0, (num(o["endAt"]) - now) / 1000.0) else (num(o["base"]) + now - num(o["t0"])) / 1000.0
    val show by rememberUpdatedState({ Jump.timer = kind == "timer"; Jump.clock++; onShow() })
    val next by rememberUpdatedState({ AppScope.s.launch { try { val n = Clocks.nextGoal(uid, dev, a); if (n != null) Toasts.show(if (n.isEmpty()) "There is no other goal to switch to." else "Now counting toward $n.") } catch (e: Exception) { } }; Unit })
    val sh = RoundedCornerShape(50)
    Row(modifier.height(34.dp).clip(sh).background(col.copy(alpha = 0.12f), sh).border(1.dp, col.copy(alpha = 0.45f), sh)
        .semantics { contentDescription = "$name is counting. Tap to show the clock, tap twice for the next goal" }
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { next() }, onTap = { show() }) }.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        Box(Modifier.size(8.dp).background(col, CircleShape))
        Text(name, style = sx(13f, FontWeight.Medium), maxLines = 1)
        Text(hms(secs.toLong()), style = sx(13f, FontWeight.Medium, Plex, T.Ink2))
    }
}

private class Pre(val id: String, val name: String, val line: String, val waste: Boolean, vararg val cats: Triple<String, Double, Double>)
private val PRESETS = listOf(
    Pre("student", "Student", "Classes, revision and exams.", true, Triple("Study", 7.0, 3.0), Triple("Productive", 4.0, 1.0)),
    Pre("engineer", "Engineering student", "Lectures, labs and projects.", true, Triple("Study", 5.0, 5.0), Triple("Projects", 3.0, 3.0), Triple("Practice", 2.0, 2.0)),
    Pre("medic", "Medical student", "Heavy reading and question banks.", true, Triple("Study", 6.0, 6.0), Triple("Questions", 2.0, 3.0), Triple("Revision", 1.0, 1.0)),
    Pre("parent", "Working parent", "Long work days, with time for the kids kept safe.", false, Triple("Work", 10.0, 3.0), Triple("Kids", 0.5, 2.0)),
    Pre("freelancer", "Freelancer", "Client work, finding clients, and learning.", true, Triple("Client work", 6.0, 6.0), Triple("Admin & pitching", 2.0, 2.0), Triple("Learning", 1.0, 2.0)),
    Pre("side", "Side project", "A day job, and something you build after it.", true, Triple("Side project", 2.0, 4.0), Triple("Exercise", 1.0, 3.0), Triple("Reading", 1.0, 3.0)),
    Pre("own", "Build your own", "Start with one goal and name it yourself.", true, Triple("Goal 1", 2.0, 2.0)),
)

/** The website's first question for a new account: pick a starting point. "Adjust first" opens the goals right after. */
@Composable
fun SetupScreen(uid: String, onSignOut: () -> Unit, onDone: (Boolean) -> Unit) {
    var pick by remember { mutableStateOf("student") }
    var busy by remember { mutableStateOf(false) }
    fun finish(adjust: Boolean) {
        if (busy) return
        busy = true
        val p = PRESETS.first { it.id == pick }; val own = p.id == "own"
        val cats = if (p.id == "student") listOf(mapOf("id" to "study", "name" to "Study", "hours" to 7.0, "weight" to 3.0), mapOf("id" to "prod", "name" to "Productive", "hours" to 4.0, "weight" to 1.0))
            else p.cats.map { mapOf("id" to "c" + java.util.UUID.randomUUID().toString().replace("-", "").take(6), "name" to it.first, "hours" to it.second, "weight" to it.third) }
        Fast.update(Repo.acctRef(uid), FieldPath.of("cfg"), mapOf("catMode" to (if (p.id == "student") "default" else "custom"), "chk" to 40L, "cats" to cats, "waste" to mapOf("on" to p.waste, "mode" to "default", "v" to 2L), "idle" to mapOf("on" to false)), FieldPath.of("setupDone"), true)
        Toasts.show("All set. You can change this any time in Profile.")
        onDone(adjust || own)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().glass(28.dp).padding(blockPad()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Syn("Pick a starting point", 24f, Modifier.weight(1f))
                Text("Log out", style = sx(13f, color = T.Ink3), modifier = Modifier.clickable(onClick = onSignOut).padding(6.dp))
            }
            PRESETS.forEach { p ->
                val on = p.id == pick; val sh = RoundedCornerShape(18.dp)
                Column(Modifier.fillMaxWidth().clip(sh).background(if (on) T.Glow.copy(alpha = 0.12f) else T.Tile, sh).border(1.dp, if (on) T.Glow.copy(alpha = 0.85f) else T.Edge, sh).clickable { pick = p.id }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(p.name, style = sx(15f, FontWeight.SemiBold)); Text(p.line, style = sx(13f, color = T.Ink3))
                    Text(if (p.id == "own") "Up to 4 goals" else p.cats.joinToString(" · ") { it.first + " " + fmtH(it.second) }, style = sx(12.5f, color = T.Ink2, family = Plex).copy(lineHeight = 17.sp))
                }
            }
            val p = PRESETS.first { it.id == pick }
            Text("Wasted time " + (if (p.waste) "on" else "off") + ". You can change all of this later in Profile.", style = sx(13f, color = T.Ink3))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Cta("Start", { finish(false) }, enabled = !busy); if (p.id != "own") Ghost("Adjust first", { finish(true) }, enabled = !busy, height = 52.dp)
            }
        }
    }
}
