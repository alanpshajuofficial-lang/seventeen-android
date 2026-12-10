package app.seventeen

import android.os.Bundle
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import kotlin.math.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Test hook for the automatic screenshot run: only works in debug builds started from the command line. */
object ShotAuto { var name: String? = null; var pass: String? = null; var create = false }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            ShotAuto.name = intent.getStringExtra("shot_name"); ShotAuto.pass = intent.getStringExtra("shot_pass"); ShotAuto.create = intent.getBooleanExtra("shot_create", false)
        }
        enableEdgeToEdge()
        if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            val rc = object : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context?, i: android.content.Intent?) {
                val id = i?.getStringExtra("id") ?: return; val secs = i.getDoubleExtra("secs", 20.0)
                Thread { try { val trim = mapOf("fire" to 1.5, "fire-rain" to 1.5, "storm" to 1.0, "rain-light" to 11.0, "pink-soft" to 0.9, "bin-14" to 0.62, "car-drops" to 3.5)[id] ?: 1.0
                    WA.renderOffline(applicationContext, id, secs, trim, 0.0225, java.io.File(filesDir, "snd_$id.wav")) } catch (e: Throwable) { android.util.Log.e("app.seventeen", "snd render failed", e) } }.start()
            } }
            androidx.core.content.ContextCompat.registerReceiver(this, rc, android.content.IntentFilter("app.seventeen.SNDTEST"), androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        }
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(background = T.Bg, surface = Color(0xFF0B0C10), surfaceContainerHigh = Color(0xFF14161C), surfaceContainer = Color(0xFF101217), primary = T.C2, onBackground = T.Ink, onSurface = T.Ink),
                typography = seventeenTypography(),
                shapes = androidx.compose.material3.Shapes(extraSmall = RoundedCornerShape(12.dp), small = RoundedCornerShape(16.dp), medium = RoundedCornerShape(22.dp), large = RoundedCornerShape(28.dp), extraLarge = RoundedCornerShape(32.dp))
            ) {
                Surface(Modifier.fillMaxSize(), color = T.Bg) { Root() }
            }
        }
    }
}

class Loaded(val acct: Map<String, Any?>, val days: List<Pair<String, Map<String, Any?>>>)

fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

suspend fun loadAll(uid: String): Loaded {
    val db = FirebaseFirestore.getInstance()
    val acct = db.collection("users").document(uid).get().await().data ?: emptyMap()
    val snap = db.collection("users").document(uid).collection("days").orderBy("key", Query.Direction.DESCENDING).limit(400).get().await()
    return Loaded(acct, snap.documents.map { it.id to (it.data ?: emptyMap()) })
}

fun friendly(e: Exception): String {
    val c = (e as? FirebaseAuthException)?.errorCode ?: ""
    return when {
        c.contains("INVALID_CREDENTIAL") || c.contains("WRONG_PASSWORD") || c.contains("USER_NOT_FOUND") || c.contains("INVALID_EMAIL") -> "That name and password do not match. Check them, or create the account."
        c.contains("EMAIL_ALREADY") -> "That name is already taken. Try logging in instead."
        c.contains("WEAK_PASSWORD") -> "Use a password with at least 6 characters."
        c.contains("TOO_MANY") -> "Too many tries. Wait a minute and try again."
        c.contains("NETWORK") -> "No connection right now. Check your internet and try again."
        else -> "Something went wrong: " + (e.message ?: c).take(160)
    }
}

private fun freshAcct(name: String): Map<String, Any?> = mapOf(
    "v" to 3L, "name" to name.trim().replace(Regex("\\s+"), " ").take(40), "created" to System.currentTimeMillis(),
    "cfg" to mapOf(
        "cats" to listOf(mapOf("id" to "study", "name" to "Study", "hours" to 7.0, "weight" to 3.0), mapOf("id" to "prod", "name" to "Productive", "hours" to 4.0, "weight" to 1.0)),
        "waste" to mapOf("on" to true, "v" to 2L), "idle" to mapOf("on" to false), "chk" to 40L
    ),
    "setupDone" to true, "ncDefault" to false, "timers" to emptyList<Any>(),
    "sw" to mapOf("base" to 0L, "running" to false, "t0" to 0L, "cat" to "", "mark" to 0L, "rs" to 0L, "laps" to emptyList<Any>(), "lastLap" to 0L)
)

@Composable
fun Root() {
    val auth = remember { FirebaseAuth.getInstance() }
    var uid by remember { mutableStateOf(auth.currentUser?.uid) }
    var data by remember { mutableStateOf<Loaded?>(null) }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun refresh() {
        val u = uid ?: return
        scope.launch {
            busy = true; err = ""
            try { data = loadAll(u) } catch (e: Exception) { err = "Could not load your days. " + (e.message ?: "").take(160) }
            busy = false
        }
    }
    LaunchedEffect(uid) { if (uid != null) refresh() }
    Box(Modifier.fillMaxSize()) {
        if (uid == null) {
            GlowBackground {
                Gate { name, pass, create, onFail ->
                    scope.launch {
                        try {
                            val slug = slugFor(name)
                            if (create) {
                                val r = auth.createUserWithEmailAndPassword("$slug@seventeen.app", pass).await()
                                val u = r.user?.uid ?: throw IllegalStateException("No account id")
                                FirebaseFirestore.getInstance().collection("users").document(u).set(freshAcct(name)).await()
                                uid = u
                            } else {
                                val r = auth.signInWithEmailAndPassword("$slug@seventeen.app", pass).await()
                                uid = r.user?.uid
                            }
                        } catch (e: Exception) { onFail(friendly(e)) }
                    }
                }
            }
        } else {
            Home(uid!!, data, busy, err, onRefresh = { refresh() }, onSignOut = { auth.signOut(); uid = null; data = null })
        }
        CelebrationHost()
        ToastHost(Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

@Composable
fun Gate(onGo: (String, String, Boolean, (String) -> Unit) -> Unit) {
    var create by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val n = ShotAuto.name; val pw = ShotAuto.pass
        if (n != null && pw != null) { ShotAuto.name = null; busy = true; onGo(n, pw, ShotAuto.create) { m -> msg = m; busy = false } }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 760.dp
        val bigSize = (maxWidth.value * 0.098f).coerceAtMost(230f)
        val form: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().glass(30.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.border(1.dp, T.Edge, RoundedCornerShape(50)).padding(3.dp)) {
                    for ((k, l) in listOf(false to "Log in", true to "Create account")) {
                        val on = create == k
                        Box(Modifier.height(36.dp).background(if (on) Color(0xFFF4F5F8) else Color.Transparent, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).clickable { create = k; msg = "" }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                            Text(l, style = sx(13f, FontWeight.Medium, color = if (on) T.Dark else T.Ink2))
                        }
                    }
                }
                OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") })
                OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (create) Text("Use a name only you would pick and a password of 6 or more characters. There is no email, so keep your password safe.", style = sx(12f, color = T.Ink3))
                if (msg.isNotEmpty()) Text(msg, style = sx(13f, color = T.Danger))
                Spacer(Modifier.height(6.dp))
                Cta(if (busy) "One moment…" else if (create) "Create account" else "Log in", {
                    if (busy) return@Cta
                    if (name.isBlank() || pass.isEmpty()) { msg = "Type your name and password."; return@Cta }
                    if (create && pass.length < 6) { msg = "Use a password with at least 6 characters."; return@Cta }
                    busy = true; msg = ""
                    onGo(name, pass, create) { m -> msg = m; busy = false }
                }, Modifier.fillMaxWidth())
                Text("Your days are saved to your account and sync between the website and this app.", style = sx(12f, color = T.Ink3), modifier = Modifier.padding(top = 4.dp))
            }
        }
        val pitch: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Syn("Seventeen hours.\nOne honest score.", if (wide) 40f else 30f, weight = FontWeight.Bold)
                Text("Your day, scored out of 100, counting only the time you really tracked.", style = sx(if (wide) 21f else 17f, color = T.Ink2))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1.8f).height(12.dp).background(Brush.horizontalGradient(listOf(Color(0xFF4F7CC8), T.Study)), RoundedCornerShape(50)))
                    Box(Modifier.weight(0.9f).height(12.dp).background(Brush.horizontalGradient(listOf(Color(0xFF8C73D8), Color(0xFFB196FF))), RoundedCornerShape(50)))
                    Box(Modifier.weight(0.7f).height(12.dp).background(Brush.horizontalGradient(listOf(Color(0xFFE0703C), T.Waste)), RoundedCornerShape(50)))
                    Box(Modifier.weight(0.7f).height(12.dp).background(Color(0xFF1A1A1C), RoundedCornerShape(50)))
                }
                Text("Study, work, a project, time with your family: track anything with hours. Change anything later in Profile.", style = sx(14f, color = T.Ink2))
                Text("Free. No ads. No email needed.", style = sx(12f, color = T.Ink3))
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 20.dp, vertical = 20.dp)) {
            GradText("Seventeen", bigSize, FontWeight.ExtraBold, Modifier.fillMaxWidth(), softWrap = false)
            Spacer(Modifier.height(if (wide) 40.dp else 24.dp))
            if (wide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.Bottom) { Box(Modifier.weight(1f)) { pitch() }; Box(Modifier.weight(1f)) { form() } }
            else { pitch(); Spacer(Modifier.height(24.dp)); form() }
        }
    }
}

private val TABS = listOf("Today", "History", "Board")

/** Route numbers: 0 Today, 1 History, 2 Board, 3 Profile, 4 Ink Notes. */
@Suppress("UNCHECKED_CAST")
@Composable
fun Home(uid: String, data: Loaded?, busy: Boolean, err: String, onRefresh: () -> Unit, onSignOut: () -> Unit) {
    var route by remember { mutableStateOf(0) }
    var prev by remember { mutableStateOf(0) }
    var full by remember { mutableStateOf(false) }
    var acct by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var menu by remember { mutableStateOf(false) }
    var sheetFor by remember { mutableStateOf<String?>(null) }
    var pfStart by remember { mutableStateOf(emptyList<String>()) }
    fun go(r: Int) { if (r != route) { prev = route; route = r; if (r == 1) onRefresh(); if (r != 3) pfStart = emptyList() } }
    DisposableEffect(uid) {
        Sync.clear()
        val l = Repo.acctRef(uid).addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { s, e ->
            if (e != null) Sync.failed(e) else if (s != null) { acct = s.data ?: emptyMap(); Sync.pending(true, s.metadata.hasPendingWrites()) }
        }
        val l2 = Repo.dayRef(uid, todayKey()).addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { s, e ->
            if (e != null) Sync.failed(e) else if (s != null) Sync.pending(false, s.metadata.hasPendingWrites())
        }
        onDispose { l.remove(); l2.remove() }
    }
    Sync.Watch(androidx.compose.ui.platform.LocalContext.current)
    var syncInfo by remember { mutableStateOf(false) }
    val name = (acct?.get("name") as? String).orEmpty().ifEmpty { "You" }
    val quick = acct?.get("inkQuick") == true
    BackHandler(enabled = route != 0) { go(if (route == 4) 3 else 0) }
    val hide = route == 4 && full
    var markR by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    var barB by remember { mutableFloatStateOf(0f) }
    var splash by remember { mutableStateOf(false) }

    GlowBackground {
      Box(Modifier.fillMaxSize()) {
        val topDp = with(LocalDensity.current) { barB.toDp() }
        Box(Modifier.fillMaxSize().then(if (route == 4 && !hide) Modifier.padding(top = topDp) else Modifier)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalTopInset provides (if (route == 4 || hide) 0.dp else topDp)) {
            Box(Modifier.fillMaxSize()) {
                AnimatedContent(targetState = route, transitionSpec = { (fadeIn(tween(320)) + slideInVertically(tween(320)) { it / 40 }) togetherWith fadeOut(tween(160)) }, label = "route") { r ->
                    Box(Modifier.fillMaxSize().then(if (r == 4) Modifier.background(IT.bg) else Modifier), contentAlignment = Alignment.TopCenter) {
                        if (r == 4) InkStatusBar()
                        Box(Modifier.widthIn(max = if (r == 4) 4000.dp else 1240.dp).fillMaxSize().padding(horizontal = if (r == 4 && full) 0.dp else 16.dp)) {
                            when (r) {
                                0 -> Box(Modifier.fillMaxSize()) { TodayScreen(uid) { go(3) } }
                                1 -> HistoryScreen(uid, data, busy, err, onRefresh, sheetFor, { sheetFor = null }, header = {
                                    PageTitle("History", "Every day you have tracked, newest first.", right = { Cta("Log a day", {
                                        val td = data?.days?.firstOrNull { it.first == todayKey() }?.second
                                        sheetFor = if (td?.get("nc") == true) java.time.LocalDate.now().minusDays(1).toString() else todayKey()
                                    }, height = 52.dp, small = true) })
                                })
                                2 -> BoardScreen(uid, header = { PageTitle("Board", "You and your friends, side by side.") }) { pfStart = listOf("board", "leader"); go(3) }
                                3 -> ProfileScreen(uid, name, data, pfStart, onOpenBoard = { go(2) }, onOpenInk = { go(4) }, onSignOut = onSignOut)
                                else -> InkScreen(uid, onExit = { go(0) }) { full = it }
                            }
                        }
                    }
                }
            }
            }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (!hide) {
                BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp)) {
                    val narrow = maxWidth < 600.dp
                    val tiny = maxWidth <= 388.dp
                    val title: @Composable () -> Unit = {
                        Box {
                            Text("Seventeen", style = sx(22f, FontWeight.ExtraBold, Syne, spacing = -0.44f), modifier = Modifier.onGloballyPositioned { markR = it.boundsInWindow() }.clip(RoundedCornerShape(10.dp)).clickable(enabled = quick) { menu = true }.padding(vertical = 4.dp))
                        }
                    }
                    val profile: @Composable () -> Unit = {
                        Row(Modifier.clip(RoundedCornerShape(50)).background(if (route == 3) Color(0x17FFFFFF) else Color(0x08FFFFFF), RoundedCornerShape(50)).border(1.dp, if (route == 3) Color(0x80FFFFFF) else T.Edge, RoundedCornerShape(50)).clickable { go(3) }.padding(start = 6.dp, end = if (tiny) 6.dp else 17.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(36.dp).background(Brush.linearGradient(listOf(T.C1, T.C2), start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite), CircleShape), contentAlignment = Alignment.Center) {
                                Text(name.take(1).uppercase(), style = sx(15f, FontWeight.ExtraBold, Syne, Color(0xFF05060A)))
                                Box(Modifier.align(Alignment.TopStart).offset(23.dp, 24.dp).size(12.dp).background(when (Sync.state) { "saving" -> Color(0xFFFFB347); "error" -> Color(0xFFFF6B6B); else -> Color(0xFF62D6C0) }, CircleShape).border(2.dp, Color(0xFF0B0C11), CircleShape))
                            }
                            if (!tiny) Column { Text("PROFILE", style = sx(11f, FontWeight.Normal, color = T.Ink3, spacing = 0.88f)); Text(name.take(14), style = sx(14f, FontWeight.Medium)) }
                        }
                    }
                    if (narrow) Column(Modifier.fillMaxWidth().onGloballyPositioned { barB = it.boundsInWindow().bottom }.topbarGlass(28.dp).padding(start = 18.dp, top = 10.dp, end = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { title(); Spacer(Modifier.weight(1f)); profile() }
                        TabPill(TABS, if (route in 0..2) route else -1, true) { go(it) }
                    } else Row(Modifier.fillMaxWidth().onGloballyPositioned { barB = it.boundsInWindow().bottom }.topbarGlass(40.dp).padding(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        title()
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { TabPill(TABS, if (route in 0..2) route else -1, false) { go(it) } }
                        profile()
                    }
                }
            }
            if (!hide && Sync.state == "error") Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp), contentAlignment = Alignment.TopCenter) {
                val sh16 = RoundedCornerShape(16.dp)
                Row(Modifier.widthIn(max = 760.dp).fillMaxWidth().background(Color(0x1AFF6B6B), sh16).border(1.dp, Color(0x73FF6B6B), sh16).padding(start = 16.dp, end = 10.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(8.dp).background(Color(0xFFFF6B6B), CircleShape))
                    Text(if (Sync.kind == "rules") "Not saving to your account yet. Tap for the fix." else Sync.msg, style = sx(13f).copy(lineHeight = 17.5.sp), modifier = Modifier.weight(1f))
                    Box(Modifier.height(34.dp).clip(RoundedCornerShape(50)).background(Color(0x0FFFFFFF)).border(1.dp, T.Edge2, RoundedCornerShape(50)).clickable { syncInfo = true }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text("Details", style = sx(13f, FontWeight.Medium)) }
                }
            }
            HistSync(uid)
        }
        if (syncInfo) InfoDialog("Saving to your account", Sync.detail()) { syncInfo = false }
        if (menu) QuickMenu(markR, barB, { menu = false }) { menu = false; splash = true }
        if (splash) QuickSplash(markR.center.x, markR.center.y, IT.bg, T.Glow, onOpen = { go(4) }, onDone = { splash = false })
      }
    }
}

/** The Today / History / Board pill with a thumb that slides to the chosen tab. */
@Composable
private fun TabPill(tabs: List<String>, sel: Int, narrow: Boolean, onPick: (Int) -> Unit) {
    val d = LocalDensity.current
    val xs = remember { mutableStateListOf(*Array(tabs.size) { 0 }) }
    val ws = remember { mutableStateListOf(*Array(tabs.size) { 0 }) }
    val i = if (sel < 0) 0 else sel
    val x by animateDpAsState(with(d) { xs[i].toDp() }, tween(420), label = "thumbx")
    val w by animateDpAsState(with(d) { ws[i].toDp() }, tween(420), label = "thumbw")
    val sh = RoundedCornerShape(50)
    Box((if (narrow) Modifier.fillMaxWidth() else Modifier).border(1.dp, T.Edge, sh).background(Color(0x08FFFFFF), sh).padding(3.dp)) {
        if (sel >= 0 && ws[i] > 0) Box(Modifier.offset(x = x).width(w).height(36.dp).background(Color(0xFFF4F5F8), sh))
        Row(if (narrow) Modifier.fillMaxWidth() else Modifier) {
            tabs.forEachIndexed { k, t ->
                Box((if (narrow) Modifier.weight(1f) else Modifier).height(36.dp).clip(sh).clickable { onPick(k) }.onGloballyPositioned { xs[k] = it.positionInParent().x.toInt(); ws[k] = it.size.width }.padding(horizontal = if (narrow) 0.dp else 20.dp), contentAlignment = Alignment.Center) {
                    Text(t, style = sx(if (narrow) 14f else 14f, FontWeight.Medium, color = if (sel == k) T.Dark else T.Ink2))
                }
            }
        }
    }
}


/** Ink has its own look: the status bar area and its icons follow the Ink theme (black for Seventeen), never the Seventeen aurora. */
@Composable
fun InkStatusBar() {
    val view = androidx.compose.ui.platform.LocalView.current
    val light = IT.bar.luminance() > .5f
    androidx.compose.runtime.DisposableEffect(light) {
        val w = (view.context as? android.app.Activity)?.window
        val c = w?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        c?.isAppearanceLightStatusBars = light
        onDispose { c?.isAppearanceLightStatusBars = false }
    }
}


/** The small drop-down under the Seventeen title (Quick switch), same look as the website. */
@Composable
fun QuickMenu(mark: androidx.compose.ui.geometry.Rect, barBottom: Float, onDismiss: () -> Unit, onInk: () -> Unit) {
    val d = LocalDensity.current
    val prog = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { prog.animateTo(1f, tween(240, easing = androidx.compose.animation.core.CubicBezierEasing(.22f, 1f, .36f, 1f))) }
    val pos = remember(mark, barBottom) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize, layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize): androidx.compose.ui.unit.IntOffset {
                val left = max(with(d) { 8.dp.roundToPx() }, min(windowSize.width - with(d) { 216.dp.roundToPx() }, (mark.left - with(d) { 8.dp.toPx() }).toInt()))
                return androidx.compose.ui.unit.IntOffset(left, (barBottom + with(d) { 8.dp.toPx() }).toInt())
            }
        }
    }
    androidx.compose.ui.window.Popup(pos, onDismissRequest = onDismiss, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
        val p = prog.value
        val sh = RoundedCornerShape(18.dp)
        Column(Modifier.widthIn(min = 200.dp).graphicsLayer { alpha = min(1f, p * 1.5f); val sc = .94f + .06f * p; scaleX = sc; scaleY = sc; translationY = (-8f * (1 - p)) * density; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.14f, 0f) }
            .background(Color(0xE60A0C12), sh).border(1.dp, T.Edge2, sh).padding(6.dp)) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).clickable { onInk() }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(34.dp).background(T.Glow.copy(alpha = .16f), RoundedCornerShape(11.dp)).border(1.dp, T.Edge, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                    Ico("M4 20l1-5L16 4l4 4L9 19z M14 6l4 4", 19.dp, T.Ink, 1.7f)
                }
                Column { Text("Ink Notes", style = sx(15f, FontWeight.SemiBold)); Text("Handwritten notes", style = sx(12f, color = T.Ink3)) }
            }
        }
    }
}

/** An ink drop rises to the title, bursts, and the screen opens into Ink (website's quick switch). */
@Composable
fun QuickSplash(cx: Float, cy: Float, bg: Color, glow: Color, onOpen: () -> Unit, onDone: () -> Unit) {
    val c1 = Color(0xFFB9A6FF); val c2 = Color(0xFF7FB2FF)
    class Dp(val vx: Float, val vy: Float, val life: Float, val r: Float, val c: Color)
    val drops = remember { List(14) { val a = PI * (-0.12 + Math.random() * 1.24); val v = 240 + Math.random() * 560; Dp((cos(a) * v).toFloat(), (sin(a) * v * 0.9).toFloat(), (480 + Math.random() * 340).toFloat(), (2 + Math.random() * 3.4).toFloat(), if (Math.random() < .5) c1 else c2) } }
    var t by remember { mutableFloatStateOf(0f) }
    var opened by remember { mutableStateOf(false) }
    val open by androidx.compose.runtime.rememberUpdatedState(onOpen)
    val done by androidx.compose.runtime.rememberUpdatedState(onDone)
    LaunchedEffect(Unit) {
        val t0 = withFrameNanos { it }
        while (true) { val n = withFrameNanos { it }; t = (n - t0) / 1e6f; if (!opened && t >= 300f + 520f * .8f) { opened = true; open() }; if (t > 1150f) break }
        if (!opened) open(); done()
    }
    val dropEase = androidx.compose.animation.core.CubicBezierEasing(.55f, 0f, .9f, .45f)
    val outEase = androidx.compose.animation.core.CubicBezierEasing(0f, 0f, .58f, 1f)
    Canvas(Modifier.fillMaxSize()) {
        val d = density; val W = size.width; val H = size.height
        if (t < 300f) {
            val p = dropEase.transform((t / 300f).coerceIn(0f, 1f)); val dy = (H / d + 70 - cy / d) * (1 - p) * d
            val bx = cx; val by = cy + dy
            drawRect(Brush.verticalGradient(listOf(Color(0xF27FB2FF), glow.copy(alpha = 0f)), startY = by + 4 * d, endY = by + 96 * d), topLeft = androidx.compose.ui.geometry.Offset(bx - 5 * d, by + 4 * d), size = androidx.compose.ui.geometry.Size(10 * d, 84 * d))
            drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = .9f), glow.copy(alpha = 0f)), center = androidx.compose.ui.geometry.Offset(bx, by), radius = 34 * d), 34 * d, androidx.compose.ui.geometry.Offset(bx, by))
            drawCircle(Brush.radialGradient(0f to Color.White, .6f to c2, 1f to c1, center = androidx.compose.ui.geometry.Offset(bx - 1.6f * d, by - 2.4f * d), radius = 14 * d), 8 * d, androidx.compose.ui.geometry.Offset(bx, by))
        } else {
            val bt = t - 300f
            if (bt < 240f) {
                val u = outEase.transform(bt / 240f); val sc = .5f + u; val al = .6f * (1 - u)
                drawCircle(Brush.radialGradient(0f to Color.White.copy(alpha = .8f * al), .35f to glow.copy(alpha = .45f * al), .7f to glow.copy(alpha = 0f), center = androidx.compose.ui.geometry.Offset(cx, cy), radius = 190 * d * sc), 190 * d * sc, androidx.compose.ui.geometry.Offset(cx, cy))
            }
            for (q in drops) {
                if (bt > q.life) continue
                val u = bt / q.life; val s = u * q.life / 1000f
                val al = if (u < .35f) 1f - .1f * (u / .35f) else if (u < .7f) .9f - .4f * ((u - .35f) / .35f) else .5f * (1 - (u - .7f) / .3f)
                val px = cx + q.vx * s * d; val py = cy + (q.vy * s + 520f * s * s) * d
                drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = .5f * al), glow.copy(alpha = 0f)), center = androidx.compose.ui.geometry.Offset(px, py), radius = (q.r + 10) * d), (q.r + 10) * d, androidx.compose.ui.geometry.Offset(px, py))
                drawCircle(q.c.copy(alpha = al), q.r * d, androidx.compose.ui.geometry.Offset(px, py))
            }
            val R = hypot(max(cx, W - cx), max(cy, H - cy)) / d + 60f
            val p = (bt / 520f).coerceIn(0f, 1f); val r = R * (1 - (1 - p).pow(3.4f))
            val fade = if (bt > 520f) (1 - (bt - 520f) / 220f).coerceIn(0f, 1f) else 1f
            if (r > 6f && fade > 0f) {
                val rr = (r + 52) 
                drawRect(Brush.radialGradient(
                    0f to bg, ((r - 5) / rr) to bg, ((r - 4) / rr) to Color.White, ((r - 1) / rr) to glow.copy(alpha = .95f), 1f to glow.copy(alpha = 0f),
                    center = androidx.compose.ui.geometry.Offset(cx, cy), radius = rr * d), alpha = fade)
            }
        }
    }
}
