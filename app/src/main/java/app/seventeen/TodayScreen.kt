package app.seventeen

import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.floor
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

private val Bad = Color(0xFFFF8F8F)

@Suppress("UNCHECKED_CAST")
private fun mapOfAny(v: Any?): Map<String, Any?> = (v as? Map<String, Any?>) ?: emptyMap()

/** The little message pill at the bottom of the screen. */
object Toasts {
    var msg by mutableStateOf<String?>(null)
    fun show(s: String) { msg = s }
}

@Composable
fun ToastHost(modifier: Modifier = Modifier) {
    val m = Toasts.msg
    LaunchedEffect(m) { if (m != null) { delay(3400); if (Toasts.msg == m) Toasts.msg = null } }
    Box(modifier.fillMaxWidth().padding(bottom = 28.dp), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(visible = m != null, enter = fadeIn(tween(300)) + expandVertically(), exit = fadeOut(tween(300)) + shrinkVertically()) {
            Box(Modifier.padding(horizontal = 20.dp).background(Color(0xF0101218), RoundedCornerShape(50)).border(1.dp, T.Edge2, RoundedCornerShape(50)).padding(horizontal = 22.dp, vertical = 13.dp)) {
                Text(m ?: "", style = sx(14f, color = T.Ink), textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * The website's .dlg: a dark glass panel (max 420px, 460px for explanations), 26px padding, 28px corners, over a 60% black backdrop.
 * It rises 16px and grows from 98% while it fades in (0.5 s / 0.35 s, the website's ease).
 */
@Composable
fun SevDialog(onDismiss: () -> Unit, wide: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        val ease = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
        val t = remember { androidx.compose.animation.core.Animatable(0f) }
        val o = remember { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(Unit) { launch { o.animateTo(1f, tween(350, easing = ease)) }; t.animateTo(1f, tween(500, easing = ease)) }
        (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.setDimAmount(0.6f)
        Box(Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onDismiss).padding(16.dp), contentAlignment = Alignment.Center) {
            val sh = RoundedCornerShape(28.dp)
            // never taller than the screen: long text scrolls inside while the buttons stay visible
            val maxH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp - 56.dp
            Column(Modifier.widthIn(max = if (wide) 460.dp else 420.dp).fillMaxWidth().heightIn(max = maxH)
                .graphicsLayer { alpha = o.value; translationY = (1f - t.value) * 16.dp.toPx(); val sc = 0.98f + 0.02f * t.value; scaleX = sc; scaleY = sc }
                .clip(sh).background(Color(0xEB0A0B10), sh).border(1.dp, T.Edge, sh)
                .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}
                .padding(26.dp), content = content)
        }
    }
}
@Composable
private fun DlgTitle(t: String) = Text(t, style = sx(24f, FontWeight.ExtraBold, Syne).copy(lineHeight = 26.4.sp, letterSpacing = (-0.48).sp), modifier = Modifier.padding(bottom = 10.dp))
@Composable
private fun DlgActions(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically, content = content)

@Composable
fun InfoDialog(title: String, body: String, onClose: () -> Unit) {
    SevDialog(onClose, wide = true) {
        DlgTitle(title)
        Text(body, style = sx(14f, color = T.Ink2), modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()))
        DlgActions { Cta("Got it", onClose, height = 46.dp, padX = 22.dp) }
    }
}

@Composable
fun ConfirmDialog(title: String, body: String, yes: String, no: String, onYes: () -> Unit, onNo: () -> Unit) {
    SevDialog(onNo) {
        DlgTitle(title)
        Text(body, style = sx(14f, color = T.Ink2))
        DlgActions { Ghost(no, onNo, height = 46.dp); Cta(yes, onYes, height = 46.dp, padX = 22.dp) }
    }
}

/** The website's "How your score works": a lead line and a few bold-headed rows, worked out from your own goals and rules. */
@Composable
fun ScoreInfoDialog(cfg: Cfg, withPlan: Boolean, onClose: () -> Unit) {
    val sum = cfg.cats.sumOf { it.weight }.let { if (it > 0) it else 1.0 }
    val chk = cfg.chk.roundToInt(); val timeMax = if (withPlan) 100.0 - chk else 100.0
    val r = cfg.rule
    val rows = ArrayList<Pair<String, String>>()
    rows.add("Time." to ("Each goal has a daily target. The more of it you track, the more of its points you earn. " + cfg.cats.joinToString(", ") { it.name + " up to " + fmtPts(timeMax * it.weight / sum) + " pts (" + fmtH(it.hours) + ")" } + "."))
    rows.add("Your plan." to "Write a plan for the day and lock it, and it is worth $chk points. Time then counts for ${100 - chk}. Skip the plan and time is worth all 100.")
    rows.add("Worth." to "Each item has a Worth number. It only says how much that item matters next to the others. Seventeen turns it into points for you, so there is no maths to do.")
    if (cfg.wasteOn) rows.add("Wasted time." to ("It takes points off once it passes " + fmtH(r.start) + ": 1 point every " + (if (r.z2 > r.start) trimNum(r.r1) + " minutes, then every " + trimNum(r.r2) + " minutes after " + fmtH(r.z2) else trimNum(r.r2) + " minutes") + "."))
    rows.add("Only tracked time counts." to "Time you do not track earns nothing. That is what makes the score honest.")
    SevDialog(onClose, wide = true) {
        DlgTitle("How your score works")
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Text("Every day is scored out of 100.", style = sx(17f, FontWeight.Bold, Syne).copy(lineHeight = 22.1.sp, letterSpacing = (-0.17).sp), modifier = Modifier.padding(bottom = 4.dp))
            rows.forEach { (h, t) ->
                Text(androidx.compose.ui.text.buildAnnotatedString { pushStyle(androidx.compose.ui.text.SpanStyle(color = T.Ink, fontWeight = FontWeight.SemiBold)); append("$h "); pop(); append(t) }, style = sx(14f, color = T.Ink2), modifier = Modifier.padding(top = 12.dp))
            }
        }
        DlgActions { Cta("Got it", onClose, height = 46.dp, padX = 22.dp) }
    }
}

const val SCORE_INFO = "\u0001score"

fun hms(sec: Long): String { val s = if (sec < 0) 0 else sec; return "%02d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) }

fun scoreInfo(cfg: Cfg): String {
    val tot = cfg.cats.sumOf { it.weight }
    val parts = cfg.cats.joinToString(" ") { "${it.name}: ${trimNum(it.hours)}h a day." }
    return "Your day is scored out of 100. Each goal gets a share of the points, and you earn that share as you reach its hours. $parts " +
        "With a locked checklist, ${cfg.chk.toInt()} points come from the plan and the rest from time. " +
        (if (cfg.wasteOn) "Wasted time costs points once it passes ${trimNum(cfg.rule.start)} hours." else "Wasted time is switched off.") + " Only time you really tracked counts."
}

@Suppress("UNCHECKED_CAST")
@Composable
fun TodayScreen(uid: String, onAdjust: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dev = remember { Clocks.devId(ctx) }
    val slug = remember { (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.email ?: "").substringBefore("@") }
    val key by produceState(todayKey()) { while (true) { delay(30000); value = todayKey() } }
    var acct by remember { mutableStateOf(LiveCache.acct(uid)) }
    var day by remember { mutableStateOf(LiveCache.day(uid, todayKey())) }
    var dayLoaded by remember { mutableStateOf(LiveCache.hasDay(uid, todayKey())) }
    var msg by remember { mutableStateOf("") }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var info by remember { mutableStateOf<String?>(null) }
    var adj by remember { mutableStateOf<String?>(null) } // website: "Adjust hours" opens the day sheet for today, right here
    var ncAsk by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { Amb.init(ctx) }
    DisposableEffect(Unit) { onDispose { Celeb.numRect = null } }

    DisposableEffect(uid, key) {
        val l1: ListenerRegistration = Repo.acctRef(uid).addSnapshotListener { s, e -> if (s != null) { acct = s.data ?: emptyMap(); LiveCache.putAcct(uid, acct) } else if (e != null) msg = "Could not read your account: " + (e.message ?: "").take(120) }
        val l2: ListenerRegistration = Repo.dayRef(uid, key).addSnapshotListener { s, e -> if (s != null) { day = s.data; dayLoaded = true; LiveCache.putDay(uid, key, s.data) } else if (e != null) msg = "Could not read today: " + (e.message ?: "").take(120) }
        onDispose { l1.remove(); l2.remove() }
    }

    fun act(op: String, kind: String, id: String, cat: String? = null) {
        scope.launch { try { Clocks.act(uid, dev, op, kind, id, cat); msg = "" } catch (e: Exception) { msg = "Could not save: " + (e.message ?: "").take(120) } }
    }

    val a = acct
    val swMap = mapOfAny(a?.get("sw"))
    val timerList = ((a?.get("timers") as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<String, Any?> }
    val anyRunning = a != null && (swMap["running"] == true || timerList.any { it["running"] == true })

    LaunchedEffect(anyRunning) { while (true) { now = System.currentTimeMillis(); delay(if (anyRunning) 1000 else 1000) } }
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
            try {
                Clocks.act(uid, dev, "finish", "timer", t["id"] as? String ?: "")
                Aurora.pulseMood(1f)
                val only = (mapOfAny(a?.get("sound"))["only"] as? String).orEmpty()
                if (only.isEmpty() || only == dev) Chimes.timer((mapOfAny(a?.get("sound"))["timer"] as? String) ?: "glass")
                Toasts.show((t["name"] as? String)?.ifBlank { null }?.let { "$it is done." } ?: "Timer finished.")
            } catch (e: Exception) { finishing.remove(fk) }
        }
    }
    LaunchedEffect(acct != null, dayLoaded, key) {
        val a0 = acct ?: return@LaunchedEffect
        if (!dayLoaded) return@LaunchedEffect
        try {
            applyRecurring(uid, a0, key)
            val c0 = parseCfg(a0["cfg"])
        } catch (e: Exception) { }
    }
    // website: a missing idle window for today is put back every 5 seconds (at the set time, or from the first running clock)
    val acctNow by rememberUpdatedState(acct); val dayNow by rememberUpdatedState(day)
    LaunchedEffect(dayLoaded, key) {
        if (!dayLoaded) return@LaunchedEffect
        while (true) { val a1 = acctNow; if (a1 != null) try { planIdle(uid, a1, dayNow, key, System.currentTimeMillis()) } catch (e: Exception) { }; delay(5000) }
    }
    // The focus sound can follow the clocks (never Wasted).
    val nonWasteRun = a != null && ((swMap["running"] == true && Clocks.linked(a, swMap) && swMap["cat"] != WASTE) || timerList.any { it["running"] == true && Clocks.linked(a, it) && it["cat"] != WASTE })
    val soundOnly = (mapOfAny(a?.get("sound"))["only"] as? String).orEmpty()
    LaunchedEffect(nonWasteRun, soundOnly) { Amb.clocks(nonWasteRun, soundOnly.isEmpty() || soundOnly == dev) }

    if (a == null || !dayLoaded) {
        Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) { if (msg.isNotEmpty()) Text(msg, style = sx(14f, color = Bad)) }
        return
    }
    val cfg = cfgAt(a, key, key)
    val liveDay = Clocks.withLive(day, a, key, now)
    val bd = breakdownAt(liveDay, cfg, now)
    val anyRun = swMap["running"] == true || timerList.any { it["running"] == true }
    LaunchedEffect(bd.total, bd.started, anyRun) { Aurora.setToday(bd.total, bd.started, anyRun) }
    // Milestones: a goal reached, or the score first reaching 75. Each shows once per day (the day remembers which ones).
    val shownCel = remember(key) { HashSet<String>() }
    val seenCel = ((day?.get("cel") as? List<*>) ?: emptyList<Any>()).map { it.toString() }
    LaunchedEffect(now / 1000, bd.total, dayLoaded) {
        val ms = ArrayList<Pair<String, String>>()
        bd.parts.forEachIndexed { i, p -> if (p.target > 0 && p.ms >= p.target) ms.add("g-" + cfg.cats[i].id to cfg.cats[i].name + " goal complete") }
        if (bd.started && bd.total >= 75) ms.add("p75" to bd.total.toString() + "% today")
        val fresh = ms.filter { it.first !in seenCel && it.first !in shownCel }
        if (fresh.isEmpty()) return@LaunchedEffect
        shownCel.addAll(fresh.map { it.first })
        if (day != null) try { Repo.dayRef(uid, key).set(mapOf("cel" to (seenCel + fresh.map { it.first.replace(Regex("[^A-Za-z0-9_-]"), "").take(24) }).takeLast(12)), com.google.firebase.firestore.SetOptions.merge()).await() } catch (e: Exception) { }
        Celeb.request(fresh.sortedBy { if (it.first == "p75") 0 else 1 }.map { it.second })
    }
    val locked = day?.get("nc") == true
    val cats = cfg.cats.map { it.id to it.name } + (if (cfg.wasteOn) listOf(WASTE to "Wasted") else emptyList())
    val swRunning = swMap["running"] == true
    val swCat = (swMap["cat"] as? String).orEmpty()
    val swElapsed = (num(swMap["base"]) + (if (swRunning) now - num(swMap["t0"]) else 0.0)).toLong()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val mw = this.maxWidth
        val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp > 1000 // website .row2: side by side only above 1000px
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = LocalTopInset.current, bottom = 90.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (msg.isNotEmpty()) Text(msg, style = sx(13f, color = Bad), modifier = Modifier.padding(top = 8.dp))
            Box(Modifier.enter(0)) { Hero(mw, locked) { ncAsk = 1 } }
            if (wide) Row(Modifier.enter(1).fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Box(Modifier.weight(1.05f).fillMaxHeight()) { ScoreCard(bd, (((day?.get("plan") as? Map<*, *>)?.get("tasks") as? List<*>)?.size ?: 0), cfg, cats, key, swRunning, swCat, swElapsed, locked, mw, onInfo = { info = SCORE_INFO }, onAdjust = { adj = key }) }
                Box(Modifier.weight(0.95f).fillMaxHeight()) { PlanCard(uid, a, key, day, bd, locked, onInfo = { info = SCORE_INFO }, msg = { msg = it }) }
            } else {
                Box(Modifier.enter(1)) { ScoreCard(bd, (((day?.get("plan") as? Map<*, *>)?.get("tasks") as? List<*>)?.size ?: 0), cfg, cats, key, swRunning, swCat, swElapsed, locked, mw, onInfo = { info = SCORE_INFO }, onAdjust = { adj = key }) }
                Box(Modifier.enter(1)) { PlanCard(uid, a, key, day, bd, locked, onInfo = { info = SCORE_INFO }, msg = { msg = it }) }
            }
            Box(Modifier.enter(2)) { StopwatchCard(uid, a, swMap, swRunning, swCat, swElapsed, cats, ::act, mw) }
            Box(Modifier.enter(3)) { TimersCard(uid, dev, a, timerList, cats, now, mw) }
            Box(Modifier.enter(4)) { SoundsCard() }
            LaunchedEffect(Unit) { EnterAnim.played = true }
        }
        ToastHost(Modifier.align(Alignment.BottomCenter))
    }
    adj?.let { k -> acct?.let { a0 -> DaySheet(uid, a0, if (k == key) day else null, k, key, onClose = { adj = null }, onSaved = {}, onPick = { adj = it }) } }
    info?.let { if (it == SCORE_INFO) ScoreInfoDialog(parseCfg(acct?.get("cfg")), ((day?.get("plan") as? Map<*, *>)?.get("locked") == true), { info = null }) else InfoDialog("How your score works", it) { info = null } }
    if (ncAsk == 1) {
        // website requestNoCheat(): mentions the hand-added hours that will go, if there are any
        val tt = (day?.get("t") as? Map<*, *>) ?: emptyMap<Any, Any>(); val ck = (day?.get("ck") as? Map<*, *>) ?: emptyMap<Any, Any>()
        val hand = tt.entries.sumOf { (k, v) -> max(0.0, num(v) - num(ck[k])) }
        ConfirmDialog("Turn on no-cheat for today?", (if (hand >= MINUTE) "Hours you added by hand today (" + fmtHM(hand) + ") will be removed. Only time recorded by your timers and stopwatch stays. " else "From now on, hours can only come from your running timers and stopwatch. ") + "Once you have started, goals and penalty rules lock too. Are you really sure?", "Yes, continue", "Not now", { ncAsk = 2 }, { ncAsk = 0 })
    }
    if (ncAsk == 2) ConfirmDialog("Are you really sure?", "You cannot change it for the day. It resets tomorrow.", "Yes, turn it on", "Go back", {
        ncAsk = 0
        scope.launch { try { Clocks.saveRunning(uid, dev, a, System.currentTimeMillis()); Repo.setNoCheat(uid, a, key); Toasts.show("No-cheat is on for today.") } catch (e: Exception) { msg = "Could not turn it on: " + (e.message ?: "").take(100) } }
    }, { ncAsk = 0 })
}

@Composable
private fun Hero(width: Dp, locked: Boolean, onNc: () -> Unit) {
    var t by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { t = System.currentTimeMillis(); delay(250) } }
    val c = Calendar.getInstance().also { it.timeInMillis = t }
    val h12 = (c.get(Calendar.HOUR) .let { if (it == 0) 12 else it })
    val pm = c.get(Calendar.AM_PM) == Calendar.PM
    val vw = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat()
    val phone = vw <= 559f
    // website: --w: clamp(26px, 9vw, 116px); on phones min((100vw - 70px) / 7.5, 116px)
    val w = (if (phone) minOf((vw - 70f) / 7.5f, 116f) else (vw * 0.09f).coerceIn(26f, 116f)).dp
    Column(Modifier.fillMaxWidth().padding(top = (vw * 0.05f).coerceIn(28f, 60f).dp, bottom = ((vw * 0.04f).coerceIn(24f, 44f) - 16f).dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Row(Modifier.widthIn(max = 980.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (phone) 10.dp else 12.dp)) {
            if (phone) Column(Modifier.weight(1f)) {
                Text(SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(t)), style = sx(13f, color = T.Ink2, spacing = 0.13f), modifier = Modifier.padding(bottom = 2.dp))
                Syn(bestDate("dMMMM", t), (vw * 0.054f).coerceIn(17f, 23f))
            } else Syn(bestDate("EEEEdMMMM", t), (vw * 0.022f).coerceIn(18f, 26f), Modifier.weight(1f))
            val sh = RoundedCornerShape(50)
            Row(Modifier.height(34.dp).border(1.dp, T.Edge2, sh).clickable(enabled = !locked, onClick = onNc).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(13.dp).drawBehind { if (locked) drawCircle(Brush.radialGradient(listOf(T.Glow.copy(alpha = 0.55f), Color.Transparent), radius = 11.dp.toPx())) }) { Ico(Ic.Shield, 13.dp, if (locked) T.Ink else T.Ink3, 1.7f) }
                Text(if (locked) "No-cheat on" else "No-cheat", style = sx(13f, FontWeight.Medium, color = if (locked) T.Ink else T.Ink3))
            }
        }
        Box(Modifier.fillMaxWidth().graphicsLayer { rotationY = (Aurora.px - 0.5f) * 7f; rotationX = (0.5f - Aurora.py) * 4f; cameraDistance = 1500f * density }, contentAlignment = Alignment.Center) { FlipFace("%02d".format(h12), "%02d".format(c.get(Calendar.MINUTE)), "%02d".format(c.get(Calendar.SECOND)), pm, w, balance = !phone) }
    }
}

@Composable
private fun ScoreCard(bd: Breakdown, planTasks: Int, cfg: Cfg, cats: List<Pair<String, String>>, key: String, swRunning: Boolean, swCat: String, swElapsed: Long, locked: Boolean, width: Dp,
                      onInfo: () -> Unit, onAdjust: () -> Unit) {
    val dateTxt = remember(key) { bestDate("dMMMM") }
    val vw = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat()
    val phone = vw <= 559f
    val big = if (phone) ((vw - 112f) / 2.9f).coerceIn(64f, 130f) else (vw * 0.13f).coerceIn(96f, 170f)
    val pad = (vw * 0.028f).coerceIn(18f, 32f).dp
    val pctSz = (vw * 0.036f).coerceIn(26f, 48f)
    val scoreShown by androidx.compose.animation.core.animateFloatAsState(bd.total.toFloat(), tween(900), label = "score")
    Column(Modifier.fillMaxSize().glass().padding(pad)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(if (vw >= 350f && phone) 10.dp else 0.dp)) {
            Column(Modifier.weight(1f)) { Syn("Today's score", if (vw >= 350f && phone) (vw * 0.052f).coerceIn(17f, 22f) else 21f); Text(dateTxt, style = sx(13f, color = T.Ink3), modifier = Modifier.padding(top = 6.dp)) }
            ScorePill(onClick = onInfo)
        }
        Row(Modifier.fillMaxWidth().padding(top = (vw * 0.02f).coerceIn(10f, 22f).dp, bottom = (vw * 0.024f).coerceIn(14f, 26f).dp).onGloballyPositioned { val o = it.positionInRoot(); Celeb.numRect = androidx.compose.ui.geometry.Rect(o.x, o.y, o.x + it.size.width, o.y + it.size.height) }.graphicsLayer { translationX = (Aurora.px - 0.5f) * -18f * density; translationY = (Aurora.py - 0.5f) * -10f * density }, verticalAlignment = Alignment.Top, horizontalArrangement = if (vw <= 559f) Arrangement.Center else Arrangement.Start) {
            GradText(scoreShown.roundToInt().toString(), big, FontWeight.ExtraBold, Modifier.padding(start = 0.dp, end = (big * 0.06f).dp, top = (big * 0.04f).dp, bottom = (big * 0.06f).dp), ls = -0.05f, lineHeightEm = 0.82f)
            Syn("%", pctSz, Modifier.padding(top = (pctSz * 0.3f).dp, start = 1.dp), T.Ink2)
        }
        val free = max(0.0, DAY_TARGET - bd.tracked)
        Row(Modifier.fillMaxWidth().height(14.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            bd.parts.forEachIndexed { i, p -> if (p.ms > 0) Box(Modifier.weight((p.ms / DAY_TARGET).toFloat().coerceAtLeast(0.001f)).fillMaxHeight().background(catColor(i, cfg.cats[i].id), RoundedCornerShape(50))) }
            if (cfg.wasteOn && bd.wasted > 0) Box(Modifier.weight((bd.wasted / DAY_TARGET).toFloat().coerceAtLeast(0.001f)).fillMaxHeight().background(T.Waste, RoundedCornerShape(50)))
            Box(Modifier.weight(max(0.001f, (free / DAY_TARGET).toFloat())).fillMaxHeight().background(Color(0x1FFFFFFF), RoundedCornerShape(50)))
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("17-hour day", style = sx(13f, color = T.Ink3)); Text(fmtHM(free) + " not tracked", style = sx(13f, color = T.Ink3))
        }
        Column(Modifier.padding(top = 18.dp)) {
            // website paintScore(): exact texts, and each bar shows time against the goal (not points)
            bd.parts.forEachIndexed { i, p ->
                Ledger(cfg.cats[i].name, fmtHM(p.ms) + " of " + fmtH(p.target / HOUR), p.got.roundToInt().toString(), "/ " + fmtPts(p.max), (if (p.target > 0) p.ms / p.target else 0.0).toFloat(), catColor(i, cfg.cats[i].id), false, swRunning && swCat == cfg.cats[i].id)
            }
            val hasPlan = bd.checkMax > 0
            Ledger("Checklist",
                if (hasPlan) bd.planDone.toString() + " of " + bd.planCount + (if (bd.planCount == 1) " item done" else " items done") else if (planTasks > 0) "Plan not locked yet, so it is not scored" else "No plan today. Time carries the full score",
                if (hasPlan) fmtPts(bd.check) else "–", if (hasPlan) "/ " + fmtPts(bd.checkMax) else "", if (hasPlan) (bd.check / bd.checkMax).toFloat() else 0f, T.List, false, false)
            if (cfg.wasteOn) {
                val r = cfg.rule
                val fullH = max(r.z2, r.start + 0.5)
                val stage2 = bd.wasted >= fullH * HOUR
                var detail = fmtHM(bd.wasted) + " wasted" + (if (bd.idle > 0) " (" + fmtHM(bd.idle) + " idle)" else "")
                detail += if (bd.wasted < r.start * HOUR) ". Points come off after " + fmtH(r.start) else ". Next −1 in " + max(1, ceil(nextPenaltyIn(bd.wasted, r) / MINUTE).toInt()) + "m" + (if (stage2) ", now every " + trimNum(r.r2) + " min" else "")
                Ledger("Wasted time", detail, if (bd.penalty > 0) "−${bd.penalty}" else "0", "", (bd.wasted / (fullH * HOUR)).toFloat(), T.Waste, bd.penalty > 0, swRunning && swCat == WASTE, tick = (r.start / fullH).toFloat().coerceIn(0f, 1f))
            }
        }
        Spacer(Modifier.weight(1f, fill = true))
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Timers below add to this score as they run.", style = sx(13f, color = T.Ink3), modifier = Modifier.weight(1f))
            if (!locked) Text("Adjust hours", style = sx(13f, color = T.Ink2).copy(textDecoration = TextDecoration.Underline), modifier = Modifier.padding(start = 12.dp).clickable(onClick = onAdjust))
        }
    }
}

@Composable
private fun Ledger(name: String, detail: String, pts: String, small: String, frac: Float, color: Color, neg: Boolean, live: Boolean, tick: Float = -1f) {
    // website .lrow: border-top, padding 14 0, grid [name | pts] [detail | pts] [bar], row gap 6, column gap 16; bar 4px (+4 top margin), 0.8 s ease
    val ease = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    val p by androidx.compose.animation.core.animateFloatAsState(frac.coerceIn(0f, 1f), tween(800, easing = ease), label = "lbar")
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge))
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(8.dp).background(color, CircleShape)); Text(name, style = sx(15f, FontWeight.Medium)); if (live) PulseDot(color)
                    }
                    Text(detail, style = sx(13f, color = T.Ink3))
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(pts, style = sx(24f, FontWeight.Bold, Syne, if (neg) T.Waste else T.Ink).copy(lineHeight = 24.sp, letterSpacing = (-0.48).sp))
                    if (small.isNotEmpty()) Text(small, style = sx(13f, FontWeight.Medium, color = T.Ink3).copy(lineHeight = 15.sp), modifier = Modifier.padding(start = 4.dp, bottom = 1.dp))
                }
            }
            Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(Color(0x14FFFFFF))) {
                Box(Modifier.fillMaxWidth(p).fillMaxHeight().clip(RoundedCornerShape(50)).background(if (tick >= 0f && frac >= 1f) color.copy(red = min(1f, color.red * 1.25f), green = min(1f, color.green * 1.25f), blue = min(1f, color.blue * 1.25f)) else color))
                if (tick >= 0f) Box(Modifier.fillMaxWidth(tick).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) { Box(Modifier.offset(x = 1.dp).width(2.dp).fillMaxHeight().background(Color(0x80FFFFFF))) }
            }
        }
    }
}

fun fmtPts(n: Double): String = trimNum(Math.round(n * 10) / 10.0)
/** website fmtH: hours rounded to 2 decimals, then "h" (7 -> "7h", 7.5 -> "7.5h") */
fun fmtH(h: Double): String = trimNum(Math.round(h * 100) / 100.0) + "h"
/** website nextPenaltyIn: time until the next point comes off */
fun nextPenaltyIn(w: Double, r: Rule): Double {
    val s = r.start * HOUR; val z = max(r.z2, r.start) * HOUR; val a = r.r1 * MINUTE; val b = r.r2 * MINUTE
    if (w < z) { val first = if (w < s) s + a else s + (floor((w - s) / a) + 1) * a; return if (first <= z) first - w else z + b - w }
    return z + (floor((w - z) / b) + 1) * b - w
}
private fun ptsLabel(pts: Double): String = fmtPts(pts).let { it + (if (it == "1") " pt" else " pts") }

/** The small tally symbol button: turns an item into a counter. */
@Composable
internal fun KindBtn(on: Boolean, size: Dp, radius: Dp, icon: Dp, onClick: () -> Unit) {
    val sh = RoundedCornerShape(radius)
    Box(Modifier.size(size).clip(sh).background(if (on) T.Ink else Color(0x0DFFFFFF), sh).border(1.dp, if (on) T.Ink else T.Edge, sh).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Ico("M5.4 5.4v13.2M9.6 5.4v13.2M13.8 5.4v13.2M18 5.4v13.2M3 16.8l18-7.2", icon, if (on) T.Dark else T.Ink3, 1.7f)
    }
}

/** A minus / number / plus control. Tapping is easier than typing, and typing still works. */
@Composable
internal fun NumStepper(value: Double, min: Double, max: Double, onValue: (Double) -> Unit) {
    var text by remember(value) { mutableStateOf(trimNum(value)) }
    fun put(v: Double) { val x = (Math.round(v * 2) / 2.0).coerceIn(min, max); text = trimNum(x); onValue(x) }
    val cur = text.toDoubleOrNull() ?: value
    val sh = RoundedCornerShape(50)
    Row(Modifier.height(40.dp).background(Color(0x0AFFFFFF), sh).border(1.dp, T.Edge, sh).padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).alpha(if (cur > min) 1f else 0.3f).clip(CircleShape).clickable(enabled = cur > min) { put(cur - 1) }, contentAlignment = Alignment.Center) { Text("−", style = sx(20f, color = T.Ink2)) }
        androidx.compose.foundation.text.BasicTextField(text, { t -> text = t.filter { it.isDigit() || it == '.' }.take(5); t.toDoubleOrNull()?.let { v -> if (v in min..max) onValue(Math.round(v * 2) / 2.0) } },
            Modifier.width(40.dp).onFocusChanged { if (!it.isFocused) put(text.toDoubleOrNull() ?: min) },
            singleLine = true, textStyle = sx(15f, FontWeight.SemiBold, Plex, T.Ink).copy(textAlign = TextAlign.Center), cursorBrush = SolidColor(T.C2),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        Box(Modifier.size(34.dp).alpha(if (cur < max) 1f else 0.3f).clip(CircleShape).clickable(enabled = cur < max) { put(cur + 1) }, contentAlignment = Alignment.Center) { Text("+", style = sx(20f, color = T.Ink2)) }
    }
}

@Composable
private fun PtsChip(text: String) {
    val sh = RoundedCornerShape(50)
    Box(Modifier.height(28.dp).widthIn(min = 46.dp).background(T.Glow.copy(alpha = 0.12f), sh).border(1.dp, T.Glow.copy(alpha = 0.32f), sh).padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
        Text(text, style = sx(12.5f, FontWeight.SemiBold, color = T.Ink))
    }
}

@Suppress("UNCHECKED_CAST")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanCard(uid: String, acct: Map<String, Any?>, key: String, day: Map<String, Any?>?, bd: Breakdown, dayLocked: Boolean, onInfo: () -> Unit, msg: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val plan = day?.get("plan") as? Map<String, Any?>
    val tasks = ((plan?.get("tasks") as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<String, Any?> }
    val locked = plan?.get("locked") == true
    val cfg = parseCfg(acct["cfg"])
    var text by remember { mutableStateOf("") }
    var weight by remember { mutableStateOf(5.0) }
    var counter by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf("10") }
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) { if (armed) { delay(4500); armed = false } }
    fun go(f: (MutableMap<String, Any?>, MutableList<MutableMap<String, Any?>>) -> Unit) {
        scope.launch { try { Repo.changePlan(uid, acct, key, f); msg("") } catch (e: Exception) { msg("Could not save the checklist: " + (e.message ?: "").take(120)) } }
    }
    val total = tasks.sumOf { maxOf(0.0, num(it["weight"])) }
    val chk = if (cfg.chk > 0) cfg.chk else 40.0
    fun itemPts(t: Map<String, Any?>): Double = if (total > 0) chk * maxOf(0.0, num(t["weight"])) / total else 0.0
    val tickOn = mapOfAny(acct["sound"])["tick"] != false
    fun frac(t: Map<String, Any?>) = if (t["kind"] == "counter") (if (num(t["target"]) > 0) (num(t["count"]) / num(t["target"])).coerceIn(0.0, 1.0) else 0.0) else if (t["done"] == true) 1.0 else 0.0
    fun reward(full: Boolean) { if (tickOn) Chimes.tick(full) }
    fun planDone() { Aurora.pulseMood(1f); reward(true); Toasts.show("Plan complete. All ${trimNum(cfg.chk)} checklist points are yours.") }
    // "Start from your last plan": the newest earlier day that had a plan
    var lastPlan by remember(key) { mutableStateOf<Pair<String, List<Map<String, Any?>>>?>(null) }
    LaunchedEffect(key, plan == null) {
        if (plan != null) return@LaunchedEffect
        try {
            val q = Repo.acctRef(uid).collection("days").whereLessThan(com.google.firebase.firestore.FieldPath.documentId(), key).orderBy(com.google.firebase.firestore.FieldPath.documentId(), com.google.firebase.firestore.Query.Direction.DESCENDING).limit(40).get().await()
            for (d in q.documents) {
                val ts = ((mapOfAny(d.get("plan"))["tasks"] as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<String, Any?> }
                if (ts.isNotEmpty()) { lastPlan = d.id to ts; break }
            }
        } catch (e: Exception) { }
    }
    val pad = (LocalConfiguration.current.screenWidthDp * 0.028f).coerceIn(18f, 32f).dp
    val narrow = LocalConfiguration.current.screenWidthDp < 560

    Column(Modifier.fillMaxSize().glass().padding(pad)) {
        // header: title, "n of m done", Score?
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Syn("Today's plan", 22f, Modifier.weight(1f))
            if (locked) Text("${tasks.count { frac(it) >= 1.0 }} of ${tasks.size} done", style = sx(13f, color = T.Ink3), modifier = Modifier.padding(end = 10.dp))
            ScorePill(onClick = onInfo)
        }
        val note = if (locked) "Locked at " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(num(plan?.get("at")).toLong())) + ". Tick tasks and tap counters as you go."
            else if (tasks.isEmpty()) "Write what you will do today. Tap the tally symbol to make a counter, like 40 push-ups. With no plan, time carries the whole score."
            else "Not locked yet, so it does not count. Set how much each item is worth, then lock your plan."
        Text(note, style = sx(14f, color = if (!locked && tasks.isNotEmpty()) T.Ink else T.Ink2), modifier = Modifier.widthIn(max = 322.dp).padding(bottom = 16.dp))
        val lp = lastPlan
        if (tasks.isEmpty() && plan == null && lp != null) Text("Start from your last plan", style = sx(13f, color = T.Ink2).copy(textDecoration = TextDecoration.Underline), modifier = Modifier.padding(bottom = 14.dp).clickable {
            val copy = lp.second.map { t -> t.toMutableMap().also { it["id"] = java.util.UUID.randomUUID().toString().replace("-", "").take(8); it["count"] = 0L; it["done"] = false } }
            go { p, l -> if (l.isEmpty()) { l.addAll(copy.map { it.toMutableMap() }); p["locked"] = false } }
            val d = try { java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(lp.first) } catch (e: Exception) { null }
            Toasts.show("Copied from " + (d?.let { java.text.SimpleDateFormat("d MMM", Locale.getDefault()).format(it) } ?: lp.first) + ". Counts and ticks start fresh.")
        })
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            tasks.forEach { t ->
                val id = t["id"] as? String ?: return@forEach
                val isCounter = t["kind"] == "counter"
                val tg = num(t["target"]).toInt(); val cnt = num(t["count"]).toInt()
                val label = (t["text"] as? String).orEmpty()
                val tile = RoundedCornerShape(20.dp)
                if (!locked) {
                    // a draft: one compact block per item until the plan is locked
                    Column(Modifier.fillMaxWidth().background(T.Tile, tile).border(1.dp, T.Edge, tile).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            KindBtn(isCounter, 30.dp, 10.dp, 16.dp) { go { p, l -> if (p["locked"] != true) l.firstOrNull { it["id"] == id }?.let { if (isCounter) { it["kind"] = "task"; it["target"] = 0L; it["count"] = 0L } else { it["kind"] = "counter"; it["target"] = 10L; it["count"] = 0L; it["done"] = false } } } }
                            Text(label, style = sx(15f, FontWeight.Medium), modifier = Modifier.weight(1f))
                            Box(Modifier.size(32.dp).clip(CircleShape).clickable { go { p, l -> if (p["locked"] != true) l.removeAll { it["id"] == id } } }, contentAlignment = Alignment.Center) { Text("×", style = sx(18f, color = T.Ink3)) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isCounter) Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Count to", style = sx(12f, color = T.Ink3))
                                var tt by remember(id, tg) { mutableStateOf(tg.toString()) }
                                androidx.compose.foundation.text.BasicTextField(tt, { v -> tt = v.filter { it.isDigit() }.take(4); tt.toIntOrNull()?.let { n -> if (n >= 1) go { p, l -> l.firstOrNull { it["id"] == id }?.set("target", n.coerceIn(1, 9999).toLong()) } } },
                                    Modifier.width(66.dp).height(36.dp).background(Color(0x0DFFFFFF), RoundedCornerShape(10.dp)).border(1.dp, T.Edge, RoundedCornerShape(10.dp)).wrapContentHeight(Alignment.CenterVertically),
                                    singleLine = true, textStyle = sx(14f, FontWeight.Medium, Plex, T.Ink).copy(textAlign = TextAlign.Center), cursorBrush = SolidColor(T.C2), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                            }
                            Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Worth", style = sx(12f, color = T.Ink3))
                                NumStepper(num(t["weight"]), 1.0, 100.0) { v -> go { p, l -> l.firstOrNull { it["id"] == id }?.set("weight", v) } }
                            }
                            Box(Modifier.align(Alignment.CenterVertically)) { PtsChip(ptsLabel(itemPts(t))) }
                        }
                    }
                } else if (!isCounter) {
                    val done = t["done"] == true
                    Row(Modifier.fillMaxWidth().background(if (done) Color(0x05FFFFFF) else T.Tile, tile).border(1.dp, T.Edge, tile).clip(tile)
                        .clickable { val on = !done; go { _, l -> l.firstOrNull { it["id"] == id }?.set("done", on) }
                            if (on) { Aurora.pulseMood(0.6f); if (tasks.all { it["id"] == id || frac(it) >= 1.0 }) planDone() else reward(false) } }
                        .padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Checkbox(done, null)
                            Text(label, style = sx(15f, FontWeight.Medium, color = if (done) T.Ink3 else T.Ink).copy(textDecoration = if (done) TextDecoration.LineThrough else null, lineHeight = 20.sp), modifier = Modifier.weight(1f))
                        }
                        Text("+" + fmtPts(itemPts(t)), style = sx(13f, FontWeight.Medium, Plex, if (done) T.Ink else T.Ink3))
                    }
                } else {
                    val hit = cnt >= tg
                    var extra by remember(id) { mutableStateOf(0) }
                    LaunchedEffect(cnt) { extra = 0 }
                    val shown = (cnt + extra).coerceIn(0, tg)
                    fun bump(d: Int): Boolean {
                        val before = (cnt + extra).coerceIn(0, tg); val after = (before + d).coerceIn(0, tg)
                        if (after == before) return false
                        extra = after - cnt
                        go { _, l -> l.firstOrNull { it["id"] == id }?.let { it["count"] = (num(it["count"]).toInt() + d).coerceIn(0, tg).toLong() } }
                        if (d > 0 && before < tg && after >= tg) {
                            if (tasks.all { it["id"] == id || frac(it) >= 1.0 }) planDone() else { reward(false); Aurora.pulseMood(1f); Toasts.show("Target hit: $label") }
                        } else if (d > 0) Aurora.pulseMood(0.25f)
                        return true
                    }
                    val shownHit = shown >= tg
                    val bumpS = remember(id) { androidx.compose.animation.core.Animatable(1f) }
                    LaunchedEffect(shown) { if (shown != cnt || true) { bumpS.snapTo(1f); bumpS.animateTo(1.14f, tween(144)); bumpS.animateTo(1f, tween(216)) } }
                    val hitBg = if (shownHit) Brush.verticalGradient(listOf(T.List.copy(alpha = 0.09f), T.List.copy(alpha = 0.015f))) else SolidColor(T.Tile)
                    Column(Modifier.fillMaxWidth().background(hitBg, tile).border(1.dp, if (shownHit) T.List.copy(alpha = 0.5f) else T.Edge, tile).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(label, style = sx(15f, FontWeight.Medium).copy(lineHeight = 20.sp), modifier = Modifier.weight(1f))
                            val cs by androidx.compose.animation.core.animateFloatAsState(if (shownHit) 1f else 0f, tween(450), label = "cchk")
                            Box(Modifier.size(22.dp).graphicsLayer { scaleX = cs; scaleY = cs }.background(T.Ink, CircleShape), contentAlignment = Alignment.Center) { Ico(Ic.Check, 12.dp, T.Dark, 2.6f) }
                            val mx = itemPts(t)
                            Text(fmtPts(mx * (shown.toDouble() / tg)) + " / " + ptsLabel(mx), style = sx(13f, FontWeight.Medium, Plex, T.Ink3))
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                                Text(shown.toString(), style = sx(if (narrow) 44f else 52f, FontWeight.ExtraBold, Syne, T.Ink, if (narrow) -1.32f else -1.56f), modifier = Modifier.graphicsLayer { scaleX = bumpS.value; scaleY = bumpS.value })
                                Text("/ $tg", style = sx(16f, FontWeight.Medium, color = T.Ink3), modifier = Modifier.padding(bottom = 6.dp))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                val dn = shown > 0; val up = shown < tg
                                Box(Modifier.size(42.dp).alpha(if (dn) 1f else 0.3f).border(1.dp, T.Edge2, CircleShape).clip(CircleShape).let { if (dn) it.holdableStep { bump(-1) } else it }, contentAlignment = Alignment.Center) { Ico(Ic.Minus, 16.dp, T.Ink, 2f) }
                                Box(Modifier.size(if (narrow) 58.dp else 62.dp).alpha(if (up) 1f else 0.3f).clip(CircleShape).background(T.Ink, CircleShape).let { if (up) it.holdableStep { bump(1) } else it }, contentAlignment = Alignment.Center) { Ico(Ic.Plus, 24.dp, T.Dark, 2f) }
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)).background(Color(0x14FFFFFF))) {
                            val bw by androidx.compose.animation.core.animateFloatAsState((shown.toFloat() / tg).coerceIn(0f, 1f), tween(500), label = "cbar")
                            Box(Modifier.fillMaxWidth(bw).fillMaxHeight().background(Brush.horizontalGradient(listOf(T.List.copy(alpha = 0.35f), T.List)), RoundedCornerShape(50)))
                        }
                        Text(if (shownHit) "Target hit" else "${tg - shown} to go", style = sx(13f, color = if (shownHit) T.Ink2 else T.Ink3), modifier = Modifier.offset(y = (-4).dp))
                    }
                }
            }
        }
        if (!locked && tasks.size < 20) {
            Column(Modifier.padding(top = 18.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top, modifier = Modifier.padding(top = 6.dp)) {
                    OutlinedTextField(text, { text = it.take(80) }, Modifier.weight(1f), singleLine = true, placeholder = { Text(if (counter) "40 push-ups" else "Study 2 chapters of FR ACCA") })
                    KindBtn(counter, 48.dp, 14.dp, 20.dp) { counter = !counter }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    if (counter) Column(Modifier.align(Alignment.Bottom), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Count to", style = sx(12f, color = T.Ink3))
                        OutlinedTextField(target, { target = it.filter { c -> c.isDigit() }.take(4) }, Modifier.width(88.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    Column(Modifier.align(Alignment.Bottom), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Worth", style = sx(12f, color = T.Ink3))
                        NumStepper(weight, 1.0, 100.0) { weight = it }
                    }
                    if (counter) Text("Tap + to count as you go.", style = sx(12f, color = T.Ink3), modifier = Modifier.widthIn(min = 110.dp).align(Alignment.CenterVertically))
                    Box(Modifier.weight(1f))
                    Box(Modifier.align(Alignment.Bottom)) { PlusBtn({
                        val tx = text.replace(Regex("\\s+"), " ").trim()
                        if (tx.isEmpty()) { Toasts.show("Write the " + (if (counter) "counter" else "task") + " first."); return@PlusBtn }
                        val tg = if (counter) (target.toIntOrNull() ?: 0) else 0
                        if (counter && tg < 1) { Toasts.show("Give the counter a target of at least 1."); return@PlusBtn }
                        val item = java.util.UUID.randomUUID().toString().replace("-", "").take(8)
                        val w = (Math.round(weight * 2) / 2.0).coerceIn(0.5, 100.0)
                        val isC = counter
                        text = ""
                        go { p, l ->
                            if (p["locked"] == true) throw IllegalStateException("The plan is already locked.")
                            if (l.size >= 20) throw IllegalStateException("That is the limit of 20 items for one day.")
                            l.add(mutableMapOf("id" to item, "kind" to (if (isC) "counter" else "task"), "text" to tx.take(80), "weight" to w, "target" to tg.coerceIn(1, 9999).toLong().let { if (isC) it else 0L }, "count" to 0L, "done" to false))
                        }
                    }) }
                }
            }
        }
        Spacer(Modifier.weight(1f, fill = true))
        if (!locked) FlowRow(Modifier.padding(top = 20.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Cta(if (armed) "Tap again to lock" else "Lock plan", {
                if (!armed) armed = true
                else { armed = false; go { p, l -> if (l.isNotEmpty() && p["locked"] != true) { p["locked"] = true; p["at"] = System.currentTimeMillis() } }; Toasts.show("Plan locked for today.") }
            }, Modifier.align(Alignment.CenterVertically), enabled = tasks.isNotEmpty(), small = true)
            Text(if (tasks.isEmpty()) "Add at least one item to lock your plan." else if (armed) "It cannot change after you lock it." else "Locking fixes your plan for today.", style = sx(13f, color = T.Ink3), modifier = Modifier.weight(1f).widthIn(min = 200.dp).align(Alignment.CenterVertically))
        } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge))
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                Text(fmtPts(bd.check), style = sx(44f, FontWeight.ExtraBold, Syne, T.Ink, -1.32f))
                Text("points earned from your plan", style = sx(14f, color = T.Ink2), modifier = Modifier.padding(bottom = 6.dp))
            }
            Bar(if (bd.checkMax > 0) (bd.check / bd.checkMax).toFloat() else 0f, T.C2, height = 6.dp, brush = T.BarGrad)
            val left = bd.planCount - bd.planDone
            Text(if (left > 0) "$left " + (if (left == 1) "item left" else "items left") else "Every item is done", style = sx(13f, color = T.Ink3))
        }
    }
}

@Composable
private fun RoundBtn(label: String, step: () -> Boolean) {
    val st = androidx.compose.runtime.rememberUpdatedState(step)
    Box(Modifier.size(34.dp).border(1.dp, T.Edge2, CircleShape).clip(CircleShape).holdable { st.value() }, contentAlignment = Alignment.Center) { Text(label, style = sx(18f, color = T.Ink)) }
}

/** Press once to step; keep holding (after 0.45 s) to repeat every 0.09 s, up to 250 steps, until `fn` says stop. Same as the website. */
fun Modifier.holdableStep(fn: () -> Boolean): Modifier = this.holdable(fn)

fun Modifier.holdable(fn: () -> Boolean): Modifier = this.pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        if (!fn()) { waitForUpOrCancellation(); return@awaitEachGesture }
        var wait = 450L; var ticks = 0
        while (true) {
            val ev = withTimeoutOrNull(wait) { awaitPointerEvent() }
            if (ev == null) { wait = 90L; if (++ticks > 250 || !fn()) { waitForUpOrCancellation(); break } }
            else if (ev.changes.none { it.pressed }) break
        }
    }
}


@Composable
private fun CatChips(cats: List<Pair<String, String>>, sel: String, tall: Boolean, onPick: (String) -> Unit) {
    @OptIn(ExperimentalLayoutApi::class)
    // website .cats / .cat: flex-wrap with 6px gaps, each chip flex: 1 1 auto (its own width plus an equal share of the spare room)
    FlexGrowRow(6.dp) {
        cats.forEachIndexed { i, (id, name) -> Chip(name, sel == id, { onPick(if (sel == id) "" else id) }, tint = catColor(i, id), height = if (tall) 36.dp else 32.dp, fontSize = if (tall) 13f else 12f, padX = 12.dp) }
    }
}

@Composable
private fun StopwatchCard(uid: String, acct: Map<String, Any?>, sw: Map<String, Any?>, running: Boolean, cat: String, elapsed: Long, cats: List<Pair<String, String>>, act: (String, String, String, String?) -> Unit, width: Dp) {
    val scope = rememberCoroutineScope()
    val laps = ((sw["laps"] as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<*, *> }
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp > 820 // website .sw: two columns above 820px
    var fast by remember { mutableStateOf(elapsed) }
    val base = num(sw["base"]); val t0 = num(sw["t0"])
    LaunchedEffect(running, elapsed) { fast = elapsed; while (running) { fast = (base + System.currentTimeMillis() - t0).toLong(); delay(40) } }
    val sec = fast / 1000; val cs = (fast % 1000) / 10
    val vwS = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat()
    val fs = (vwS * 0.076f).coerceIn(44f, 108f)
    val ci = cats.indexOfFirst { it.first == cat }
    val tint = if (running && ci >= 0) catColor(ci, cat) else T.Glow
    var fsOpen by remember { mutableStateOf(false) }
    if (fsOpen) {
        val nm0 = cats.firstOrNull { it.first == cat }?.second
        val last = laps.lastOrNull()
        FullClock("Stopwatch", nm0 ?: "Not counted in your score", tint, hms(sec), "." + "%02d".format(cs), if (last != null) "Lap " + laps.size + "  " + hmsc(num(last["split"]).toLong()).take(8) else "", running, false,
            if (running) "Pause" else "Start", true, { act(if (running) "pause" else "start", "sw", "sw", if (running) null else cat) }, true, running, { scope.launch { try { ClockOps.lap(uid, fast) } catch (e: Exception) { } } },
            elapsed > 0 || running, { act("reset", "sw", "sw", null) }, cats, cat, { pick ->
                if (running) { if (pick.isNotEmpty()) act("start", "sw", "sw", pick) }
                else scope.launch { try { Repo.acctRef(uid).update(FieldPath.of("sw", "cat"), pick).await() } catch (e: Exception) { } } }, { fsOpen = false })
    }
    Column(Modifier.fillMaxWidth().glass().padding(blockPad())) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) { Syn("Stopwatch", 22f, Modifier.weight(1f)); Box(Modifier.size(28.dp).semantics { contentDescription = "Full screen" }.clickable { fsOpen = true }, contentAlignment = Alignment.Center) { Ico(Ic.Full, 18.dp, T.C2) } }
        val face: @Composable () -> Unit = {
            Column {
                Row(verticalAlignment = Alignment.Top) {
                    Text(hms(sec), style = sx(fs, FontWeight.Medium, Plex, T.Ink, -0.045f * fs).copy(lineHeight = (fs * 1.05f).sp, shadow = if (running) androidx.compose.ui.graphics.Shadow(tint.copy(alpha = 0.55f), blurRadius = 36f) else null))
                    val csz = (vwS * 0.022f).coerceIn(18f, 28f)
                    Text("." + "%02d".format(cs), style = sx(csz, FontWeight.Medium, Plex, T.Ink3), modifier = Modifier.padding(top = (csz * 0.22f).dp, start = (csz * 0.08f).dp))
                }
                // website .sw-actions: on phones a grid 1.45fr / 1fr / 1fr with 8px gaps (the buttons fill it); wider screens: buttons side by side, 10px apart
                val phoneSw = vwS <= 559f
                Row(Modifier.padding(top = 24.dp).then(if (phoneSw) Modifier.fillMaxWidth() else Modifier), horizontalArrangement = Arrangement.spacedBy(if (phoneSw) 8.dp else 10.dp), verticalAlignment = Alignment.Top) {
                    val goLabel = if (running) "Pause" else if (elapsed > 0) "Resume" else "Start"
                    Cta(goLabel, { act(if (running) "pause" else "start", "sw", "sw", if (running) null else cat) }, if (phoneSw) Modifier.weight(1.45f) else Modifier, height = 52.dp, padX = if (phoneSw) 8.dp else 28.dp)
                    Ghost("Lap", { scope.launch { try { ClockOps.lap(uid, fast) } catch (e: Exception) { } } }, if (phoneSw) Modifier.weight(1f) else Modifier, enabled = running, height = 48.dp, padX = if (phoneSw) 8.dp else 22.dp)
                    Ghost("Reset", { act("reset", "sw", "sw", null) }, if (phoneSw) Modifier.weight(1f) else Modifier, enabled = elapsed > 0 || running, height = 48.dp, padX = if (phoneSw) 8.dp else 22.dp)
                }
                Column(Modifier.padding(top = 22.dp).widthIn(max = 420.dp)) {
                    CatChips(cats, cat, true) { pick ->
                        if (running) { if (pick.isNotEmpty()) act("start", "sw", "sw", pick) }
                        else scope.launch { try { Repo.acctRef(uid).update(FieldPath.of("sw", "cat"), pick).await() } catch (e: Exception) { } }
                    }
                    val nm = cats.firstOrNull { it.first == cat }?.second
                    Text(if (nm == null) "Not counted in your score. Pick a goal to count it." else "Counting toward $nm.", style = sx(13f, color = T.Ink3).copy(lineHeight = 18.2.sp), modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        val lapsUi: @Composable () -> Unit = {
            Column(Modifier.heightIn(max = 300.dp)) {
                if (laps.isEmpty()) Text("Laps you mark show up here, newest first.", style = sx(14f, color = T.Ink3), modifier = Modifier.padding(top = 33.dp))
                else {
                    val splits = laps.map { num(it["split"]) }
                    val best = splits.minOrNull(); val worst = splits.maxOrNull()
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        laps.asReversed().forEachIndexed { i, l ->
                            val sp = num(l["split"])
                            Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("Lap ${laps.size - i}", style = sx(14f, color = T.Ink3, family = Plex), modifier = Modifier.width(64.dp))
                                Text(hmsc(num(l["total"]).toLong()), style = sx(14f, color = T.Ink, family = Plex), modifier = Modifier.weight(1f))
                                Text(hmsc(sp.toLong()).take(8), style = sx(14f, color = if (laps.size > 1 && sp == best) Color(0xFF9FF0C4) else if (laps.size > 1 && sp == worst) Color(0xFFFFB0A0) else T.Ink2, family = Plex))
                            }
                            Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge))
                        }
                    }
                }
            }
        }
        if (wide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * 0.034f).coerceIn(22f, 44f).dp)) { Box(Modifier.weight(1.1f)) { face() }; Box(Modifier.weight(0.9f)) { lapsUi() } }
        else { face(); lapsUi() }
    }
}

private fun hmsc(ms: Long): String { val s = ms / 1000; return "%02d:%02d:%02d.%02d".format(s / 3600, (s / 60) % 60, s % 60, (ms % 1000) / 10) }

@Composable
private fun TimersCard(uid: String, dev: String, acct: Map<String, Any?>, timers: List<Map<String, Any?>>, cats: List<Pair<String, String>>, now: Long, width: Dp) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    val running = timers.count { it["running"] == true }
    fun run(f: suspend () -> Unit) { scope.launch { try { f() } catch (e: Exception) { Toasts.show("Could not save: " + (e.message ?: "").take(80)) } } }
    Column(Modifier.fillMaxWidth().glass().padding(blockPad()).animateContentSize(tween(400))) {
        CollapseHead("Countdown timers", open, { open = !open }, right = {
            // website #tCount: "2 running" / "0 of 5"; on phones the short form "2 live" / "0/5" (13px, tabular); hidden under 340px; + is 40px on phones
            val vwT = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
            val phoneT = vwT <= 559
            if (vwT >= 340) Text(if (phoneT) (if (running > 0) "$running live" else "${timers.size}/5") else (if (running > 0) "$running running" else "${timers.size} of 5"), style = sx(13f, color = T.Ink3).copy(fontFeatureSettings = "tnum"), modifier = Modifier.padding(end = if (open) (if (phoneT) 8.dp else 14.dp) else 0.dp))
            if (open) PlusBtn({ run { ClockOps.addTimer(uid) } }, enabled = timers.size < 5, size = if (phoneT) 40.dp else 48.dp)
        })
        if (open) {
            // website .tgrid: 5 columns, 3 at <=1000px, 2 at <=819px, 1 at <=559px (screen width)
            val sw = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
            val cols = if (sw > 1000) 5 else if (sw > 819) 3 else if (sw > 559) 2 else 1
            val total = timers.size + (if (timers.size < 5) 1 else 0)
            Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                (0 until total).chunked(cols).forEach { row ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        row.forEach { idx ->
                            val m = Modifier.weight(1f).fillMaxHeight()
                            if (idx < timers.size) TimerTile(uid, dev, timers[idx], cats, now, m) { f -> run(f) }
                            else Column(m.heightIn(min = 140.dp).dashed().clickable { run { ClockOps.addTimer(uid) } }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Ico(Ic.Plus, 22.dp, T.Ink3); Text("Add a timer", style = sx(14f, FontWeight.Medium, color = T.Ink3), modifier = Modifier.padding(top = 10.dp))
                            }
                        }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Text("Tap + to add a timer. Link a timer to one of your goals and its time goes straight into today's score.", style = sx(13f, color = T.Ink3), modifier = Modifier.padding(top = 14.dp))
        }
    }
}

private fun Modifier.dashed(): Modifier = this.drawBehindDashed()

private fun Modifier.drawBehindDashed(): Modifier = this.drawBehind {
    val sw = 1.dp.toPx()
    drawRoundRect(Color(0x38FFFFFF), cornerRadius = androidx.compose.ui.geometry.CornerRadius(22.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(sw, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
}

@Composable
private fun TimerTile(uid: String, dev: String, t: Map<String, Any?>, cats: List<Pair<String, String>>, now: Long, modifier: Modifier, run: (suspend () -> Unit) -> Unit) {
    val id = t["id"] as? String ?: return
    val isRun = t["running"] == true
    val total = num(t["total"]); val left = if (isRun) max(0.0, (num(t["endAt"]) - now) / 1000.0) else num(t["left"])
    val cat = (t["cat"] as? String).orEmpty()
    val ci = cats.indexOfFirst { it.first == cat }
    val tint = if (ci >= 0) catColor(ci, cat) else T.Glow
    val done = t["done"] == true && !isRun
    var armed by remember { mutableStateOf(false) }
    var fsOpen by remember { mutableStateOf(false) }
    if (fsOpen) {
        val scopeT = rememberCoroutineScope()
        FullClock((t["name"] as? String).orEmpty().ifBlank { "Timer" }, if (done) "Time is up" else if (ci >= 0) cats[ci].second else "Not counted in your score", tint, hms(Math.ceil(left).toLong()), null, "", isRun, done,
            if (isRun) "Pause" else if (done) "Restart" else if (left < total) "Resume" else "Start", true, { run { if (isRun) Clocks.act(uid, dev, "pause", "timer", id) else if (done || left <= 0) { if (total <= 0) Toasts.show("Set a time first.") else { ClockOps.editTimer(uid, id) { t -> t["left"] = t["total"]; t["done"] = false }; Clocks.act(uid, dev, "start", "timer", id) } } else Clocks.act(uid, dev, "start", "timer", id) } }, false, false, {},
            isRun || left < total || done, { run { ClockOps.resetTimer(uid, dev, id) } }, cats, cat, { pick -> run { ClockOps.setCat(uid, dev, id, pick, isRun) } }, { fsOpen = false })
    }
    var name by remember(t["name"]) { mutableStateOf((t["name"] as? String).orEmpty()) }
    LaunchedEffect(armed) { if (armed) { delay(3000); armed = false } }
    val sh = RoundedCornerShape(22.dp)
    Column(modifier.background(if (isRun) Brush2(tint) else Brush2(null), sh).border(1.dp, if (isRun) tint.copy(alpha = 0.55f) else T.Edge, sh).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicTextField(name, { name = it.take(28) }, Modifier.fillMaxWidth(), singleLine = true, textStyle = sx(14f, FontWeight.Medium), cursorBrush = SolidColor(T.C2),
                    decorationBox = { inner -> Box { if (name.isEmpty()) Text("Name", style = sx(14f, FontWeight.Medium, color = T.Ink3)); inner() } },
                    keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { run { ClockOps.editTimer(uid, id) { it["name"] = name.trim().take(28) } } }))
                Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(1.dp).background(T.Edge))
            }
            Box(Modifier.size(32.dp).semantics { contentDescription = "Full screen" }.clickable { fsOpen = true }, contentAlignment = Alignment.Center) { Ico(Ic.Full, 18.dp, T.C2) }
            Box(Modifier.defaultMinSize(minWidth = 28.dp, minHeight = 28.dp).clip(CircleShape).clickable { if (armed) { run { ClockOps.removeTimer(uid, dev, id, isRun) } } else armed = true }.padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                if (armed) Text("Remove?", style = sx(12f, color = T.Danger)) else Ico(Ic.X, 14.dp, T.Ink3)
            }
        }
        Box(Modifier.fillMaxWidth().heightIn(min = 52.dp), contentAlignment = Alignment.Center) {
            if (isRun || left <= 0.0 || done) Text(hms(Math.ceil(left).toLong()), style = sx(28f, FontWeight.SemiBold, Plex, if (done) T.Ink else T.Ink, -0.6f), maxLines = 1)
            else TimeEdit(left.toLong()) { secs -> run { ClockOps.setTotal(uid, id, secs) } }
        }
        Bar(if (total > 0) (1f - (left / total).toFloat()) else 0f, tint, height = 3.dp, brush = Brush2h(tint))
        CatChips(cats, cat, false) { pick -> run { ClockOps.setCat(uid, dev, id, pick, isRun) } }
        Text(if (ci >= 0) "Counting toward ${cats[ci].second}." else "Not counted in your score.", style = sx(12f, color = T.Ink3), modifier = Modifier.offset(y = (-6).dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).height(40.dp).background(T.Ink, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).clickable { run { if (isRun) Clocks.act(uid, dev, "pause", "timer", id) else if (done || left <= 0) { if (total <= 0) Toasts.show("Set a time first.") else { ClockOps.editTimer(uid, id) { t -> t["left"] = t["total"]; t["done"] = false }; Clocks.act(uid, dev, "start", "timer", id) } } else Clocks.act(uid, dev, "start", "timer", id) } }, contentAlignment = Alignment.Center) {
                Text(if (isRun) "Pause" else if (done) "Restart" else if (left < total) "Resume" else "Start", style = sx(13f, FontWeight.Medium, color = T.Dark))
            }
            Box(Modifier.weight(1f).height(40.dp).alpha(if (isRun || left < total || done) 1f else 0.35f).border(1.dp, T.Edge2, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).clickable(enabled = isRun || left < total || done) { run { ClockOps.resetTimer(uid, dev, id) } }, contentAlignment = Alignment.Center) {
                Text("Reset", style = sx(13f, FontWeight.Medium, color = T.Ink2))
            }
        }
    }
}

private fun Brush2(tint: Color?): androidx.compose.ui.graphics.Brush =
    if (tint == null) androidx.compose.ui.graphics.Brush.verticalGradient(listOf(T.Tile, T.Tile)) else androidx.compose.ui.graphics.Brush.verticalGradient(listOf(tint.copy(alpha = 0.10f), tint.copy(alpha = 0.02f)))

private fun Brush2h(tint: Color): androidx.compose.ui.graphics.Brush = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(tint.copy(alpha = 0.5f), tint))

/** The hours : minutes : seconds boxes of a timer that is not running. Like the site: a box selects all when tapped, is never rewritten while you type in it, and pads to two digits when you leave it. */
@Composable
private fun TimeEdit(totalSec: Long, onCommit: (Long) -> Unit) {
    fun two(v: Long) = "%02d".format(v)
    val vals = listOf(two(totalSec / 3600), two((totalSec / 60) % 60), two(totalSec % 60))
    val tf = remember { List(3) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) } }
    val focus = remember { mutableStateListOf(false, false, false) }
    // follow the saved time, but never the box being typed in
    for (i in 0..2) LaunchedEffect(vals[i], focus[i]) { if (!focus[i]) tf[i].value = androidx.compose.ui.text.input.TextFieldValue(vals[i]) }
    fun commit() {
        val h = (tf[0].value.text.toLongOrNull() ?: 0).coerceIn(0, 99)
        val m = (tf[1].value.text.toLongOrNull() ?: 0).coerceIn(0, 59)
        val s = (tf[2].value.text.toLongOrNull() ?: 0).coerceIn(0, 59)
        onCommit(h * 3600 + m * 60 + s)
    }
    // save a moment after you stop typing (the box you are in stays untouched)
    LaunchedEffect(tf[0].value.text, tf[1].value.text, tf[2].value.text) {
        delay(600)
        val h = (tf[0].value.text.toLongOrNull() ?: 0).coerceIn(0, 99); val m = (tf[1].value.text.toLongOrNull() ?: 0).coerceIn(0, 59); val s = (tf[2].value.text.toLongOrNull() ?: 0).coerceIn(0, 59)
        if (h * 3600 + m * 60 + s != totalSec) commit()
    }
    @Composable fun box(i: Int) {
        BasicTextField(tf[i].value, { n ->
            val d = n.text.filter { c -> c.isDigit() }.take(2)
            tf[i].value = n.copy(text = d, selection = if (d.length < n.text.length) androidx.compose.ui.text.TextRange(d.length) else n.selection)
        }, Modifier.width(38.dp).onFocusChanged { f ->
            if (f.isFocused && !focus[i]) { focus[i] = true; tf[i].value = tf[i].value.copy(selection = androidx.compose.ui.text.TextRange(0, tf[i].value.text.length)) }
            else if (!f.isFocused && focus[i]) { focus[i] = false; tf[i].value = androidx.compose.ui.text.input.TextFieldValue(two(tf[i].value.text.toLongOrNull() ?: 0)); commit() }
        }, singleLine = true, textStyle = sx(26f, FontWeight.SemiBold, Plex, T.Ink).copy(textAlign = TextAlign.Center), cursorBrush = SolidColor(T.C2),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = androidx.compose.ui.text.input.ImeAction.Done), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { commit() }))
    }
    Row(verticalAlignment = Alignment.CenterVertically) { box(0); Text(":", style = sx(24f, family = Plex, color = T.Ink3)); box(1); Text(":", style = sx(24f, family = Plex, color = T.Ink3)); box(2) }
}

@Composable
private fun SoundsCard() {
    Column(Modifier.fillMaxWidth().glass().padding(blockPad()).animateContentSize(tween(400))) {
        CollapseHead("Focus sounds", Amb.open, { Amb.open = !Amb.open; Amb.save() })
        if (Amb.open) {
            Column(Modifier.padding(top = 18.dp)) {
                ToggleRow("Mix several sounds", "Play up to 5 together, like rain, thunder and ocean waves, each with its own volume.", Amb.multi) { Amb.mixMode(it) }
                Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge))
                ToggleRow("Follow my timers and stopwatch", "Starts when a timer or the stopwatch starts, and fades out when the last one stops or ends.", Amb.link) { Amb.link = it; Amb.save() }
                Box(Modifier.fillMaxWidth().height(1.dp).background(T.Edge))
                SoundMixes()
                Amb.GROUPS.forEach { (g, title) ->
                    Text(title.uppercase(), style = sx(11f, FontWeight.Medium, Plex, T.Ink3, 1.1f), modifier = Modifier.padding(top = 20.dp, bottom = 10.dp))
                    // website .snd-list: grid of auto-fill columns at least 132px wide, 8px gaps; .snd: 10px 12px padding, 52px min height, 14px corners
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val cols = max(1, ((maxWidth.value + 8f) / 140f).toInt())
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Amb.LIST.filter { it.grp == g }.chunked(cols).forEach { row ->
                                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    row.forEach { s ->
                                        val on = Amb.mix.any { it.id == s.id }
                                        val sh = RoundedCornerShape(14.dp)
                                        val gl = Aurora.glow
                                        Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp).clip(sh).background(if (on) gl.copy(alpha = 0.12f) else Color(0x08FFFFFF), sh).border(1.dp, if (on) gl.copy(alpha = 0.85f) else T.Edge, sh).clickable { Amb.pick(s.id) }.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(s.name, style = sx(14f, FontWeight.SemiBold, color = T.Ink))
                                            Text(s.hint, style = sx(12f, color = T.Ink3).copy(lineHeight = 15.6.sp))
                                        }
                                    }
                                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
                Row(Modifier.padding(top = 22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (Amb.playing) Ghost("Stop", { Amb.toggle() }, height = 48.dp) else Cta("Play", { Amb.toggle() }, small = true, height = 48.dp)
                    Text("Volume", style = sx(13f, color = T.Ink3))
                    VolSlider(Amb.vol, { Amb.vol = it; Amb.levels() }, Modifier.weight(1f))
                    Text("${Amb.vol}%", style = sx(13f, color = T.Ink3, family = Plex), modifier = Modifier.width(48.dp), textAlign = TextAlign.End)
                }
            }
        }
    }
}

/** website .a-presets, .a-save and .a-mix: the row of mixes, the name form, and "Your mix" with its tags or per-sound sliders */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SoundMixes() {
    val glow = T.Glow; val pill = RoundedCornerShape(50); val scope = rememberCoroutineScope()
    FlowRow(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Amb.presets.toList().forEach { p ->
            val on = Amb.multi && Amb.sameMix(p); val sure = Amb.confirm == p.id
            Row(Modifier.height(36.dp).background(if (on) glow.copy(alpha = 0.12f) else Color(0x08FFFFFF), pill).border(1.dp, if (on) glow.copy(alpha = 0.85f) else T.Edge, pill).clip(pill), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.fillMaxHeight().clickable { Amb.presetTap(p) }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text(p.name, style = sx(13f, color = if (on) T.Ink else T.Ink2)) }
                if (Amb.edit || sure) Box(Modifier.padding(end = 4.dp).height(28.dp).clip(pill).then(if (sure) Modifier.background(Color(0x24FF7864)).padding(horizontal = 10.dp) else Modifier.width(28.dp))
                    .clickable { if (sure) Amb.deletePreset(p.id) else { Amb.confirm = p.id; scope.launch { delay(3000); if (Amb.confirm == p.id) Amb.confirm = null } } }, contentAlignment = Alignment.Center) {
                    Text(if (sure) "Delete?" else "\u00d7", style = sx(if (sure) 12f else 17f, color = if (sure) Color(0xFFFFB4A8) else T.Ink3))
                }
            }
        }
        Box(Modifier.height(36.dp).clip(pill).background(Color(0x08FFFFFF), pill).drawBehind { drawRoundRect(T.Edge, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))) }
            .clickable { Amb.openSave() }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text("+ New", style = sx(13f, color = T.Ink2)) }
        Box(Modifier.height(36.dp).clickable { Amb.edit = !Amb.edit; Amb.confirm = null }.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) { Text(if (Amb.edit) "Done" else "Edit", style = sx(12.5f, color = T.Ink3).copy(textDecoration = TextDecoration.Underline)) }
        if (Amb.edit && Amb.DEFAULTS.any { Amb.presetById(it.id) == null }) Box(Modifier.height(36.dp).clickable { Amb.restorePresets() }.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) { Text("Bring back the originals", style = sx(12.5f, color = T.Ink3).copy(textDecoration = TextDecoration.Underline)) }
    }
    if (Amb.saveOpen) {
        var nm by remember { mutableStateOf(Amb.presetById(Amb.presetId)?.name ?: "") }
        Column(Modifier.padding(top = 0.dp, bottom = 18.dp).fillMaxWidth().background(Color(0x06FFFFFF), RoundedCornerShape(16.dp)).border(1.dp, T.Edge, RoundedCornerShape(16.dp)).padding(14.dp)) {
            Text("Name this mix", style = sx(13f, color = T.Ink2), modifier = Modifier.padding(bottom = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Box(Modifier.widthIn(min = 160.dp).weight(1f).height(40.dp).background(Color(0x59000000), RoundedCornerShape(12.dp)).border(1.dp, T.Edge, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                    if (nm.isEmpty()) Text("For example, Library", style = sx(16f, color = T.Ink3))
                    androidx.compose.foundation.text.BasicTextField(nm, { nm = it.take(24) }, singleLine = true, textStyle = sx(16f), cursorBrush = androidx.compose.ui.graphics.SolidColor(T.Ink), modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { Amb.savePreset(nm) }))
                }
                Cta("Save", { Amb.savePreset(nm) }, height = 40.dp, small = true)
                Ghost("Cancel", { Amb.closeSave() }, height = 40.dp)
            }
            if (Amb.saveErr.isNotEmpty()) Text(Amb.saveErr, style = sx(12.5f, color = Color(0xFFFFB4A8)), modifier = Modifier.padding(top = 8.dp))
        }
    }
    if (Amb.multi && Amb.mix.isNotEmpty()) {
        val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp <= 480
        Column(Modifier.padding(bottom = 20.dp).fillMaxWidth().background(Color(0x06FFFFFF), RoundedCornerShape(16.dp)).border(1.dp, T.Edge, RoundedCornerShape(16.dp)).padding(14.dp)) {
            FlowRow(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.height(36.dp), contentAlignment = Alignment.CenterStart) { Text("YOUR MIX", style = sx(11f, FontWeight.SemiBold, Plex, T.Ink3, 1.1f)) }
                val sw by androidx.compose.animation.core.rememberInfiniteTransition(label = "adj").animateFloat(1f, 0f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(3400, easing = androidx.compose.animation.core.FastOutSlowInEasing)), label = "adjp")
                var tw by remember { mutableStateOf(200f) }
                Box(Modifier.height(36.dp).clip(pill).background(Color(0x08FFFFFF), pill).border(1.dp, T.Edge, pill).clickable { Amb.mixOpen = !Amb.mixOpen }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                    val br = Brush.linearGradient(0f to Color(0xFF8EA3C9), 0.34f to Color(0xFF8EA3C9), 0.47f to Color(0xFFD8CEFF), 0.5f to Color.White, 0.53f to Color(0xFFBCD4FF), 0.66f to Color(0xFF8EA3C9), 1f to Color(0xFF8EA3C9),
                        start = androidx.compose.ui.geometry.Offset(-1.6f * tw * sw, 0f), end = androidx.compose.ui.geometry.Offset(-1.6f * tw * sw + 2.6f * tw, 0f))
                    Text(if (Amb.mixOpen) "Hide the volume sliders" else "Adjust each sound's volume", style = sx(13f, FontWeight.Medium).copy(brush = br), onTextLayout = { tw = it.size.width.toFloat() })
                }
            }
            if (!Amb.mixOpen) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Amb.mix.toList().forEach { it ->
                    Row(Modifier.height(36.dp).background(glow.copy(alpha = 0.1f), pill).border(1.dp, glow.copy(alpha = 0.5f), pill).clip(pill).clickable { Amb.pick(it.id) }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(Amb.nameOf(it.id), style = sx(13f)); Text("\u00d7", style = sx(16f, color = T.Ink3))
                    }
                }
            }
            val cur = Amb.presetById(Amb.presetId); val changed = cur != null && !Amb.sameMix(cur)
            FlowRow(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.height(36.dp).clickable { Amb.openSave() }, contentAlignment = Alignment.Center) { Text("Save as preset", style = sx(13f, color = glow).copy(textDecoration = TextDecoration.Underline)) }
                if (changed) Box(Modifier.height(36.dp).clickable { Amb.updatePreset() }, contentAlignment = Alignment.Center) { Text("Update \u201c${cur!!.name}\u201d", style = sx(13f, color = glow).copy(textDecoration = TextDecoration.Underline)) }
            }
            if (Amb.mixOpen) Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Amb.mix.toList().forEach { it ->
                    val rm: @Composable () -> Unit = { Box(Modifier.size(36.dp).clip(CircleShape).border(1.dp, T.Edge, CircleShape).clickable { Amb.pick(it.id) }, contentAlignment = Alignment.Center) { Text("\u00d7", style = sx(18f, color = T.Ink3)) } }
                    if (narrow) Column(Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                        Text(Amb.nameOf(it.id), style = sx(13f), modifier = Modifier.padding(top = 8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MixRange(it.vol, { v -> it.vol = v; Amb.levels() }, Modifier.weight(1f))
                            Text("${it.vol}", style = sx(12f, color = T.Ink2, family = Plex), modifier = Modifier.widthIn(min = 24.dp), textAlign = TextAlign.End); rm()
                        }
                    } else Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(Amb.nameOf(it.id), style = sx(13f), modifier = Modifier.width(150.dp))
                        MixRange(it.vol, { v -> it.vol = v; Amb.levels() }, Modifier.weight(1f))
                        Text("${it.vol}", style = sx(12f, color = T.Ink2, family = Plex), modifier = Modifier.widthIn(min = 24.dp), textAlign = TextAlign.End); rm()
                    }
                }
            }
        }
    }
}

/** the browser's plain range bar in the theme glow (per-sound volume, 0 to 100) */
@Composable
private fun MixRange(value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val glow = T.Glow
    val cur by rememberUpdatedState(onChange)
    var w by remember { mutableStateOf(0f) }
    fun at(x: Float, d: Float): Int = (((x - 8f * d) / (w - 16f * d).coerceAtLeast(1f)).coerceIn(0f, 1f) * 100f).roundToInt()
    Box(modifier.height(28.dp).onSizeChanged { w = it.width.toFloat() }
        .pointerInput(Unit) { detectTapGestures { cur(at(it.x, density)) } }
        .pointerInput(Unit) { detectHorizontalDragGestures(onDragStart = { cur(at(it.x, density)) }) { c, _ -> cur(at(c.position.x, density)) } }) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val d = density; val tw = size.width - 16f * d; val cy = size.height / 2f; val th = 4f * d; val r = androidx.compose.ui.geometry.CornerRadius(2f * d)
            drawRoundRect(Color.White.copy(alpha = 0.2f), androidx.compose.ui.geometry.Offset(8f * d, cy - th / 2), androidx.compose.ui.geometry.Size(tw, th), r)
            val cx = 8f * d + tw * (value / 100f)
            drawRoundRect(glow, androidx.compose.ui.geometry.Offset(8f * d, cy - th / 2), androidx.compose.ui.geometry.Size(cx - 8f * d, th), r)
            drawCircle(glow, 8f * d, androidx.compose.ui.geometry.Offset(cx, cy))
        }
    }
}

/** website .a-vs: 30px tall, a 0-100 segment (a third of the width) and a 100-300 segment with a moving glow, 18px thumb with a glow ring */
@Composable
private fun VolSlider(value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val glow = T.Glow
    val sweep by androidx.compose.animation.core.rememberInfiniteTransition(label = "vs").animateFloat(1f, 0f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(2200, easing = androidx.compose.animation.core.LinearEasing)), label = "sw")
    val cur by rememberUpdatedState(onChange)
    var w by remember { mutableStateOf(0f) }
    fun at(x: Float, d: Float): Int = (((x - 9f * d) / (w - 18f * d).coerceAtLeast(1f)).coerceIn(0f, 1f) * 300f).roundToInt()
    Box(modifier.height(30.dp).onSizeChanged { w = it.width.toFloat() }
        .pointerInput(Unit) { detectTapGestures { cur(at(it.x, density)) } }
        .pointerInput(Unit) { detectHorizontalDragGestures(onDragStart = { cur(at(it.x, density)) }) { c, _ -> cur(at(c.position.x, density)) } }) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val d = density; val tw = size.width - 18f * d; val cy = size.height / 2f; val th = 6f * d; val r = androidx.compose.ui.geometry.CornerRadius(3f * d)
            val loW = tw / 3f - 2f * d; val hiX = 9f * d + loW + 4f * d; val hiW = 9f * d + tw - hiX
            drawRoundRect(Color.White.copy(alpha = 0.14f), androidx.compose.ui.geometry.Offset(9f * d, cy - th / 2), androidx.compose.ui.geometry.Size(loW, th), r)
            drawRoundRect(glow.copy(alpha = 0.1f), androidx.compose.ui.geometry.Offset(hiX, cy - th / 2), androidx.compose.ui.geometry.Size(hiW, th), r)
            val lf = minOf(value, 100) / 100f; val hf = maxOf(0, value - 100) / 200f
            if (lf > 0f) drawRoundRect(glow.copy(alpha = 0.9f), androidx.compose.ui.geometry.Offset(9f * d, cy - th / 2), androidx.compose.ui.geometry.Size(loW * lf, th), r)
            if (hf > 0f) {
                val fw = hiW * hf; val st = hiX - fw * sweep
                drawRoundRect(Brush.linearGradient(0f to glow.copy(alpha = 0.7f), 0.25f to Color.White.copy(alpha = 0.98f), 0.5f to glow.copy(alpha = 0.7f), 1f to glow.copy(alpha = 0.7f), start = androidx.compose.ui.geometry.Offset(st, 0f), end = androidx.compose.ui.geometry.Offset(st + fw * 2f, 0f)), androidx.compose.ui.geometry.Offset(hiX, cy - th / 2), androidx.compose.ui.geometry.Size(fw, th), r)
            }
            val cx = 9f * d + tw * (value / 300f)
            drawCircle(glow.copy(alpha = 0.25f), 13f * d, androidx.compose.ui.geometry.Offset(cx, cy))
            drawCircle(Color(0xFFF3F5FB), 9f * d, androidx.compose.ui.geometry.Offset(cx, cy))
        }
    }
}

@Composable
private fun ToggleRow(title: String, desc: String, on: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) { Text(title, style = sx(14f, FontWeight.Medium)); Text(desc, style = sx(12f, color = T.Ink3), modifier = Modifier.padding(top = 3.dp)) }
        Switch(on, set)
    }
}


/** Full screen: the stopwatch or one timer, and nothing else. It uses the same buttons as the page, so the score, the saving and the other devices behave exactly as before. */
@Composable
private fun FullClock(name: String, goal: String, tint: Color, main: String, cs: String?, lap: String, running: Boolean, done: Boolean,
                      goText: String, goOn: Boolean, onGo: () -> Unit, showLap: Boolean, lapOn: Boolean, onLap: () -> Unit, rstOn: Boolean, onRst: () -> Unit,
                      cats: List<Pair<String, String>>, cat: String, onCat: (String) -> Unit, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        val view = androidx.compose.ui.platform.LocalView.current
        SideEffect {
            (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
                w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK)); w.setDimAmount(0f)
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false)
                androidx.core.view.WindowInsetsControllerCompat(w, view).apply { hide(androidx.core.view.WindowInsetsCompat.Type.systemBars()); systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
            }
        }
        DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
        var idle by remember { mutableStateOf(false) }
        var wake by remember { mutableIntStateOf(0) }
        LaunchedEffect(wake, running, done) { idle = false; if (running && !done) { delay(3500); idle = true } }
        val ui by androidx.compose.animation.core.animateFloatAsState(if (idle) 0f else 1f, androidx.compose.animation.core.tween(500), label = "fsui")
        val glow by androidx.compose.animation.core.animateFloatAsState(if (running) 1f else 0f, androidx.compose.animation.core.tween(900), label = "fsglow")
        val blink by androidx.compose.animation.core.rememberInfiniteTransition(label = "fsdone").animateFloat(initialValue = 1f, targetValue = 0.35f, animationSpec = androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1200), androidx.compose.animation.core.RepeatMode.Reverse), label = "b")
        androidx.activity.compose.BackHandler { onClose() }
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); wake++ } } }) {
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(tint.copy(alpha = 0.17f * glow), Color.Transparent), radius = maxOf(constraints.maxWidth, constraints.maxHeight) * 0.55f)))
            val faceSz = minOf(maxWidth.value * (if (cs != null) 0.17f else 0.20f), maxHeight.value * (if (cs != null) 0.36f else 0.38f))
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.fillMaxWidth().alpha(ui), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(name, style = sx(22f, FontWeight.Bold, Syne, T.Ink, -0.2f))
                        Text(goal, style = sx(14f, color = tint))
                    }
                    Box(Modifier.size(44.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(0x14FFFFFF)).border(1.dp, T.Edge2, CircleShape).clickable(enabled = ui > 0.5f) { onClose() }, contentAlignment = Alignment.Center) { Ico(Ic.X, 16.dp, T.Ink) }
                }
                Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Row(verticalAlignment = Alignment.Top, modifier = Modifier.alpha(if (done) blink else 1f)) {
                        Text(main, maxLines = 1, softWrap = false, style = sx(faceSz, FontWeight.Medium, Plex, T.Ink, -0.045f * faceSz).copy(lineHeight = faceSz.sp, shadow = if (running) androidx.compose.ui.graphics.Shadow(tint.copy(alpha = 0.55f), blurRadius = 60f) else null))
                        if (cs != null) Text(cs, maxLines = 1, softWrap = false, style = sx(faceSz * 0.4f, FontWeight.Medium, Plex, T.Ink3), modifier = Modifier.padding(top = (faceSz * 0.1f).dp, start = (faceSz * 0.06f).dp))
                    }
                    if (lap.isNotEmpty()) Text(lap, style = sx(16f, FontWeight.Normal, Plex, T.Ink2), modifier = Modifier.padding(top = 18.dp))
                }
                Column(Modifier.fillMaxWidth().alpha(ui), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    if (cats.isNotEmpty()) @OptIn(ExperimentalLayoutApi::class) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.widthIn(max = 900.dp)) {
                        cats.forEachIndexed { i, (id, nm) -> Chip(nm, cat == id, { if (ui > 0.5f) onCat(if (cat == id) "" else id) }, tint = catColor(i, id), height = 40.dp) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
                        Cta(goText, { if (ui > 0.5f) onGo() }, Modifier.defaultMinSize(minWidth = 110.dp), enabled = goOn, height = 56.dp, small = true)
                        if (showLap) Ghost("Lap", { if (ui > 0.5f) onLap() }, Modifier.defaultMinSize(minWidth = 96.dp), enabled = lapOn, height = 56.dp)
                        Ghost("Reset", { if (ui > 0.5f) onRst() }, Modifier.defaultMinSize(minWidth = 96.dp), enabled = rstOn, height = 56.dp)
                    }
                }
            }
        }
    }
}


/** website .enter: when you arrive in the app, Today's blocks rise in one after another (opacity 0 to 1, 14px up, 0.9 s, 110 ms apart). Once per sign-in. */
object EnterAnim { var played = false }
@Composable
fun Modifier.enter(i: Int): Modifier {
    val go = remember { !EnterAnim.played }
    if (!go) return this
    val a = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(i * 110L); a.animateTo(1f, tween(900, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f))) }
    return this.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 14.dp.toPx() }
}


/** CSS flex-wrap with flex: 1 1 auto: lines are filled in order, then each line's spare width is shared equally between its items. */
@Composable
fun FlexGrowRow(gap: Dp, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content) { ms, c ->
        val g = gap.roundToPx(); val maxW = c.maxWidth
        val nat = ms.map { it.maxIntrinsicWidth(c.maxHeight).coerceAtMost(maxW) }
        val lines = ArrayList<MutableList<Int>>(); var cur = ArrayList<Int>(); var w = 0
        nat.forEachIndexed { i, nw -> val add = if (cur.isEmpty()) nw else w + g + nw; if (cur.isNotEmpty() && add > maxW) { lines.add(cur); cur = ArrayList(); w = nw; cur.add(i) } else { w = add; cur.add(i) } }
        if (cur.isNotEmpty()) lines.add(cur)
        val placed = ArrayList<Triple<androidx.compose.ui.layout.Placeable, Int, Int>>(); var y = 0
        for (ln in lines) {
            val used = ln.sumOf { nat[it] } + g * (ln.size - 1); val extra = if (maxW == androidx.compose.ui.unit.Constraints.Infinity) 0 else (maxW - used).coerceAtLeast(0)
            var x = 0; var lh = 0
            ln.forEachIndexed { k, i -> val ww = nat[i] + extra / ln.size + (if (k < extra % ln.size) 1 else 0); val p = ms[i].measure(androidx.compose.ui.unit.Constraints.fixedWidth(ww).copy(minHeight = 0, maxHeight = c.maxHeight)); placed.add(Triple(p, x, y)); x += ww + g; lh = maxOf(lh, p.height) }
            y += lh + g
        }
        val h = (y - g).coerceAtLeast(0)
        layout(if (maxW == androidx.compose.ui.unit.Constraints.Infinity) placed.maxOfOrNull { it.second + it.first.width } ?: 0 else maxW, h) { placed.forEach { (p, x, yy) -> p.place(x, yy) } }
    }
}
