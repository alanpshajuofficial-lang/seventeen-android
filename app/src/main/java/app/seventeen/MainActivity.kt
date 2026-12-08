package app.seventeen

import android.os.Bundle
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
    DisposableEffect(uid) { val l = Repo.acctRef(uid).addSnapshotListener { s, _ -> if (s != null) acct = s.data ?: emptyMap() }; onDispose { l.remove() } }
    val name = (acct?.get("name") as? String).orEmpty().ifEmpty { "You" }
    val quick = acct?.get("inkQuick") == true
    BackHandler(enabled = route != 0) { go(if (route == 4) 3 else 0) }
    val hide = route == 4 && full

    GlowBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (!hide) {
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
                    val narrow = maxWidth < 600.dp
                    val title: @Composable () -> Unit = {
                        Box {
                            Text("Seventeen", style = sx(if (narrow) 20f else 24f, FontWeight.ExtraBold, Syne, spacing = -0.6f), modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = quick) { menu = true }.padding(vertical = 4.dp))
                            DropdownMenu(menu, { menu = false }, modifier = Modifier.background(Color(0xFF12141A))) {
                                DropdownMenuItem(text = { Text("Seventeen", style = sx(14f)) }, onClick = { menu = false; if (route == 4) go(0) })
                                DropdownMenuItem(text = { Text("Ink Notes", style = sx(14f)) }, onClick = { menu = false; go(4) })
                            }
                        }
                    }
                    val profile: @Composable () -> Unit = {
                        Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0x0DFFFFFF), RoundedCornerShape(50)).border(1.dp, if (route == 3) T.Edge2 else T.Edge, RoundedCornerShape(50)).clickable { go(3) }.padding(start = 5.dp, end = 16.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(34.dp).background(Brush.linearGradient(listOf(T.C1, T.C2)), CircleShape), contentAlignment = Alignment.Center) {
                                Text(name.take(1).uppercase(), style = sx(14f, FontWeight.Bold, Syne, T.Dark))
                            }
                            Column { Text("PROFILE", style = sx(10f, FontWeight.Medium, color = T.Ink3, spacing = 1.4f)); Text(name.take(14), style = sx(14f, FontWeight.SemiBold)) }
                        }
                    }
                    if (narrow) Column(Modifier.fillMaxWidth().glass(32.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { title(); Spacer(Modifier.weight(1f)); profile() }
                        TabPill(TABS, if (route in 0..2) route else -1, true) { go(it) }
                    } else Row(Modifier.fillMaxWidth().glass(40.dp).padding(horizontal = 22.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        title()
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { TabPill(TABS, if (route in 0..2) route else -1, false) { go(it) } }
                        profile()
                    }
                }
            }
            HistSync(uid)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AnimatedContent(targetState = route, transitionSpec = { (fadeIn(tween(320)) + slideInVertically(tween(320)) { it / 40 }) togetherWith fadeOut(tween(160)) }, label = "route") { r ->
                    Box(Modifier.fillMaxSize().then(if (r == 4) Modifier.background(IT.bg) else Modifier), contentAlignment = Alignment.TopCenter) {
                        if (r == 4) InkStatusBar()
                        Box(Modifier.widthIn(max = if (r == 4) 4000.dp else 1240.dp).fillMaxSize().padding(horizontal = if (r == 4 && full) 0.dp else 16.dp)) {
                            when (r) {
                                0 -> Box(Modifier.fillMaxSize()) { TodayScreen(uid) { go(3) } }
                                1 -> Column(Modifier.fillMaxSize()) {
                                    PageTitle("History", "Every day you have tracked, newest first.", right = { Cta("Log a day", {
                                        val td = data?.days?.firstOrNull { it.first == todayKey() }?.second
                                        sheetFor = if (td?.get("nc") == true) java.time.LocalDate.now().minusDays(1).toString() else todayKey()
                                    }, height = 52.dp, small = true) })
                                    Box(Modifier.weight(1f)) { HistoryScreen(uid, data, busy, err, onRefresh, sheetFor) { sheetFor = null } }
                                }
                                2 -> Column(Modifier.fillMaxSize()) {
                                    PageTitle("Board", "You and your friends, side by side.")
                                    Box(Modifier.weight(1f)) { BoardScreen(uid) { pfStart = listOf("board", "leader"); go(3) } }
                                }
                                3 -> ProfileScreen(uid, name, data, pfStart, onOpenBoard = { go(2) }, onOpenInk = { go(4) }, onSignOut = onSignOut)
                                else -> InkScreen(uid, onExit = { go(0) }) { full = it }
                            }
                        }
                    }
                }
            }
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
        if (sel >= 0 && ws[i] > 0) Box(Modifier.offset(x = x).width(w).height(38.dp).background(Color(0xFFF4F5F8), sh))
        Row(if (narrow) Modifier.fillMaxWidth() else Modifier) {
            tabs.forEachIndexed { k, t ->
                Box((if (narrow) Modifier.weight(1f) else Modifier).height(38.dp).clip(sh).clickable { onPick(k) }.onGloballyPositioned { xs[k] = it.positionInParent().x.toInt(); ws[k] = it.size.width }.padding(horizontal = if (narrow) 0.dp else 18.dp), contentAlignment = Alignment.Center) {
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
