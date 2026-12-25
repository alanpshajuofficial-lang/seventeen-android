package app.seventeen

import android.os.Bundle
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.drawscope.clipPath
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.semantics.clearAndSetSemantics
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
object ShotAuto { var name: String? = null; var pass: String? = null; var create = false; var on = false; var setup = false }

class MainActivity : ComponentActivity() {
    /** where the last finger or pen went down, in window pixels: the colour panel opens next to it */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean { if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) { CpAnchor.x = ev.x; CpAnchor.y = ev.y }; return super.dispatchTouchEvent(ev) }
    /** Many phones keep apps at 60 FPS unless asked: pick the display's fastest mode at the same screen size (90, 120, 144 ... whatever it has). */
    private fun askForFastestRefresh() {
        try {
            @Suppress("DEPRECATION") val d = windowManager.defaultDisplay
            val cur = d.mode
            val best = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }.maxByOrNull { it.refreshRate } ?: return
            val lp = window.attributes
            if (lp.preferredDisplayModeId != best.modeId) { lp.preferredDisplayModeId = best.modeId; lp.preferredRefreshRate = best.refreshRate; window.attributes = lp }
        } catch (e: Throwable) { }
    }
    /** keyboard shortcuts for notes; key presses going into a text box are left alone */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        try { if ((InkKeys.rec != null || currentFocus !is android.widget.EditText) && InkKeys.handle(event)) return true } catch (e: Exception) { }
        return super.dispatchKeyEvent(event)
    }
    override fun onResume() { super.onResume(); askForFastestRefresh(); Tm.sync(this) }
    override fun onStart() { super.onStart(); Fore.on = true; ClockNote.seen(this) }
    override fun onStop() { super.onStop(); Fore.on = false; ClockNote.refresh() }
    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); setIntent(intent); PendingLive.fromIntent(intent); if (intent.action == "app.seventeen.CLOCK") Jump.open++ }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        askForFastestRefresh()
        PendingLive.fromIntent(intent)
        if (savedInstanceState == null && intent.action == "app.seventeen.CLOCK") Jump.open++
        if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            // test builds only: a pretend database on the test machine instead of the real one
            intent.getStringExtra("shot_emu")?.let { h -> InkLive.trace = true; getSharedPreferences("emu", 0).edit().putString("h", h).commit(); (application as SeventeenApp).useEmu(h) }
            ShotAuto.name = intent.getStringExtra("shot_name"); ShotAuto.pass = intent.getStringExtra("shot_pass"); ShotAuto.create = intent.getBooleanExtra("shot_create", false); ShotAuto.on = ShotAuto.name != null; ShotAuto.setup = intent.getBooleanExtra("shot_setup", false)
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
        c.contains("INVALID_CREDENTIAL") || c.contains("WRONG_PASSWORD") || c.contains("USER_NOT_FOUND") || c.contains("INVALID_EMAIL") -> "That name and password do not match. Check them, or create an account."
        c.contains("EMAIL_ALREADY") -> "That name is taken. Log in, or pick another."
        c.contains("WEAK_PASSWORD") -> "Use at least 6 characters for the password."
        c.contains("TOO_MANY") -> "Too many tries. Wait a minute and try again."
        c.contains("NETWORK") -> "No connection right now. Check your internet and try again."
        c.contains("OPERATION_NOT_ALLOWED") || c.contains("CONFIGURATION_NOT_FOUND") -> "Sign-in is not switched on for this site yet. The owner needs to enable Email/Password in Firebase."
        else -> "Something went wrong. Try again."
    }
}

private fun freshAcct(name: String): Map<String, Any?> = mapOf(
    "v" to 3L, "name" to name.trim().replace(Regex("\\s+"), " ").take(40), "created" to System.currentTimeMillis(),
    "cfg" to mapOf(
        "cats" to listOf(mapOf("id" to "study", "name" to "Study", "hours" to 7.0, "weight" to 3.0), mapOf("id" to "prod", "name" to "Productive", "hours" to 4.0, "weight" to 1.0)),
        "waste" to mapOf("on" to true, "v" to 2L), "idle" to mapOf("on" to false), "chk" to 40L
    ),
    "setupDone" to (ShotAuto.on && !ShotAuto.setup), "ncDefault" to false, "timers" to emptyList<Any>(),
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
            val tc = androidx.compose.ui.platform.LocalContext.current; remember(uid) { ToolState.adopt(tc, uid!!); uid }
            // under the big clock the page is there but not reachable, not for a screen reader either
            Box(if (FullScreen.ui != null) Modifier.fillMaxSize().clearAndSetSemantics { } else Modifier.fillMaxSize()) { Home(uid!!, data, busy, err, onRefresh = { refresh() }, onSignOut = { auth.signOut(); EnterAnim.played = false; uid = null; data = null }) }
            FullScreenHost()
        }
        CelebrationHost()
        ToastHost(Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

@Composable
fun Gate(onGo: (String, String, Boolean, (String) -> Unit) -> Unit) {
    LaunchedEffect(Unit) { Aurora.setToday(0, false, false) } // website showScreen('gate'); setMood(0, false, false)
    var create by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val n = ShotAuto.name; val pw = ShotAuto.pass
        if (n != null && pw != null) { ShotAuto.name = null; busy = true; onGo(n, pw, ShotAuto.create) { m -> msg = m; busy = false } }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 760.dp
        val vw = maxWidth.value
        val padX = 16f
        // website .giant: font-size = container width / 8.5, line-height .92, letter-spacing -.035em
        val bigSize = ((vw - 2 * padX) / 8.5f).coerceIn(34f, 150f)
        val hBox = maxHeight
        val form: @Composable () -> Unit = {
            // website .glass.panel: padding clamp(20, 3vw, 30), gap 14, radius 28
            Column(Modifier.fillMaxWidth().glass(28.dp).padding((vw * 0.03f).coerceIn(20f, 30f).dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.border(1.dp, T.Edge, RoundedCornerShape(50)).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    for ((k, l) in listOf(false to "Log in", true to "Create account")) {
                        val on = create == k
                        val bg by androidx.compose.animation.animateColorAsState(if (on) T.Ink else Color.Transparent, tween(300, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)), label = "at")
                        val fg by androidx.compose.animation.animateColorAsState(if (on) T.Dark else T.Ink2, tween(300, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)), label = "af")
                        Box(Modifier.height(38.dp).clip(RoundedCornerShape(50)).background(bg).clickable { create = k; msg = "" }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                            Text(l, style = sx(14f, FontWeight.Medium, color = fg))
                        }
                    }
                }
                GateField("Name", name, { name = it.take(40) }, false)
                GateField("Password", pass, { pass = it.take(100) }, true)
                // website: signing up asks for the password twice, with a hint about keeping it
                if (create) GateField("Confirm password", pass2, { pass2 = it.take(100) }, true)
                if (create) Text("Pick a password you will remember. There is no reset, because no email is kept.", style = sx(13f, color = T.Ink3).copy(lineHeight = 18.2.sp))
                Text(msg, style = sx(13f, color = T.Danger).copy(lineHeight = 18.2.sp), modifier = Modifier.heightIn(min = 18.2.dp))
                Cta(if (busy) "One moment…" else if (create) "Create account" else "Log in", {
                    if (busy) return@Cta
                    if (name.isBlank()) { msg = "Enter your name."; return@Cta }
                    if (pass.isEmpty()) { msg = "Enter your password."; return@Cta }
                    if (create && pass.length < 6) { msg = "Use at least 6 characters for the password."; return@Cta }
                    if (create && pass != pass2) { msg = "The two passwords do not match."; return@Cta }
                    busy = true; msg = ""
                    onGo(name, pass, create) { m -> msg = m; busy = false }
                }, Modifier.fillMaxWidth())
                Text("Your days sync to your account, on any device.", style = sx(13f, color = T.Ink3).copy(lineHeight = 18.2.sp))
            }
        }
        val pitch: @Composable () -> Unit = {
            Column {
                // website .motto: 700 clamp(24, 3.1vw, 38) / 1.08 Syne, -.02em, max 18ch, mb 14
                Text("Seventeen hours. One honest score.", style = sx((vw * 0.031f).coerceIn(24f, 38f), FontWeight.Bold, Syne).copy(lineHeight = ((vw * 0.031f).coerceIn(24f, 38f) * 1.08f).sp, letterSpacing = ((vw * 0.031f).coerceIn(24f, 38f) * -0.02f).sp, lineBreak = androidx.compose.ui.text.style.LineBreak.Heading), modifier = Modifier.widthIn(max = ((vw * 0.031f).coerceIn(24f, 38f) * 0.62f * 18f).dp).padding(bottom = 14.dp))
                // website .gate .lede: clamp(16, 1.7vw, 20) / 1.45, ink-2, max 38ch, mb 26
                val ls = (vw * 0.017f).coerceIn(16f, 20f)
                Text("Your day, scored out of 100, counting only the time you really tracked.", style = sx(ls, color = T.Ink2).copy(lineHeight = (ls * 1.45f).sp, lineBreak = androidx.compose.ui.text.style.LineBreak.Heading), modifier = Modifier.widthIn(max = (ls * 0.5f * 38f).dp).padding(bottom = 26.dp))
                Column(Modifier.widthIn(max = 470.dp)) {
                    // website #idealBar: 7h study, 4h productive, 3h wasted, 3h free; 14px tall, 3px gaps, each a gradient from 72% to full colour
                    Row(Modifier.fillMaxWidth().height(14.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        for ((w, c) in listOf(7f to T.Study, 4f to T.Prod, 3f to T.Waste)) Box(Modifier.weight(w).fillMaxHeight().background(Brush.horizontalGradient(listOf(c.copy(alpha = 0.72f), c)), RoundedCornerShape(50)))
                        Box(Modifier.weight(3f).fillMaxHeight().background(Color(0x1FFFFFFF), RoundedCornerShape(50)))
                    }
                    Text(androidx.compose.ui.text.buildAnnotatedString {
                        append("Study, work, a project, time with your family: track anything with hours. Answer two quick questions to start, and change anything later in ")
                        pushStyle(androidx.compose.ui.text.SpanStyle(color = T.Ink, fontWeight = FontWeight.SemiBold)); append("Profile"); pop(); append(".")
                    }, style = sx(14f, color = T.Ink2), modifier = Modifier.padding(top = 14.dp))
                    Text("Free. No ads. No email needed.", style = sx(13f, color = T.Ink3), modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
        // website .gate: full height, giant word at the top, the rest at the bottom (space-between), padding-block clamp(20, 4vw, 40), gap clamp(28, 6vw, 64)
        val pb = (vw * 0.04f).coerceIn(20f, 40f).dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = padX.dp)) {
            Column(Modifier.fillMaxWidth().heightIn(min = hBox - WindowInsets.systemBars.asPaddingValues().calculateTopPadding() - WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()).padding(vertical = pb), verticalArrangement = Arrangement.SpaceBetween) {
                GradText("Seventeen", bigSize, FontWeight.ExtraBold, Modifier.fillMaxWidth().padding(bottom = (bigSize * 0.04f).dp), softWrap = false, ls = -0.035f, lineHeightEm = 0.92f)
                Spacer(Modifier.height((vw * 0.06f).coerceIn(28f, 64f).dp))
                if (wide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((vw * 0.05f).coerceIn(28f, 72f).dp), verticalAlignment = Alignment.Bottom) { Box(Modifier.weight(1.1f)) { pitch() }; Box(Modifier.weight(0.9f)) { form() } }
                else Column(verticalArrangement = Arrangement.spacedBy((vw * 0.05f).coerceIn(28f, 72f).dp)) { pitch(); form() }
            }
        }
    }
}

/** website .field: a 13px label above a 52px input (.in: radius 14, edge border, 5% white; on focus the score colour border and a soft ring) */
@Composable
private fun GateField(label: String, value: String, onChange: (String) -> Unit, secret: Boolean) {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val ease = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    val bc by androidx.compose.animation.animateColorAsState(if (focused) Aurora.c2 else T.Edge, tween(300, easing = ease), label = "fb")
    val ring by androidx.compose.animation.core.animateFloatAsState(if (focused) 1f else 0f, tween(300, easing = ease), label = "fr")
    val sh = RoundedCornerShape(14.dp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = sx(13f, color = T.Ink2))
        androidx.compose.foundation.text.BasicTextField(value, onChange, singleLine = true, interactionSource = src,
            textStyle = sx(16f, color = T.Ink), cursorBrush = androidx.compose.ui.graphics.SolidColor(T.Ink),
            visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = if (secret) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words, autoCorrect = false),
            modifier = Modifier.fillMaxWidth().height(52.dp)
                .drawBehind { if (ring > 0f) drawRoundRect(Aurora.glow.copy(alpha = 0.18f * ring), topLeft = androidx.compose.ui.geometry.Offset(-4.dp.toPx(), -4.dp.toPx()), size = androidx.compose.ui.geometry.Size(size.width + 8.dp.toPx(), size.height + 8.dp.toPx()), cornerRadius = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx())) }
                .background(if (focused) Color(0x12FFFFFF) else Color(0x0DFFFFFF), sh).border(1.dp, bc, sh),
            decorationBox = { inner -> Box(Modifier.fillMaxSize().padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) { inner() } })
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
    var acct by remember { mutableStateOf(LiveCache.acct(uid)) }
    var menu by remember { mutableStateOf(false) }
    var tour by remember { mutableStateOf(0) }
    var tourReq by remember { mutableStateOf(0) }
    var itemR by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    var sheetFor by remember { mutableStateOf<String?>(null) }
    var pfStart by remember { mutableStateOf(emptyList<String>()) }
    fun go(r: Int) { if (r != route) { prev = route; route = r; if (r == 1 || r == 3) onRefresh(); if (r != 3) pfStart = emptyList() } }
    DisposableEffect(uid) {
        Sync.clear()
        val l = Fast.listen(Repo.acctRef(uid), true) { s, e ->
            if (e != null) Sync.failed(e) else if (s != null) { acct = s.data ?: emptyMap(); LiveCache.putAcct(uid, acct); LiveCache.fresh = !s.metadata.isFromCache; Sync.pending(true, s.metadata.hasPendingWrites()) }
        }
        val l2 = Fast.listen(Repo.dayRef(uid, todayKey()), true) { s, e ->
            if (e != null) Sync.failed(e) else if (s != null) Sync.pending(false, s.metadata.hasPendingWrites())
        }
        onDispose { l.remove(); l2.remove(); LiveCache.fresh = false }
    }
    Sync.Watch(androidx.compose.ui.platform.LocalContext.current)
    // a new account first picks a starting point, like on the website
    if (acct != null && acct!!.isNotEmpty() && acct!!["setupDone"] != true) {
        GlowBackground { SetupScreen(uid, onSignOut) { adjust -> onRefresh(); if (adjust) { pfStart = listOf("track", "goals"); go(3) } } }
        return
    }
    TodayEngine(uid)
    var syncInfo by remember { mutableStateOf(false) }
    val name = (acct?.get("name") as? String).orEmpty().ifEmpty { "You" }
    val quick = acct?.get("inkQuick") == true
    // website: Ink is a full-screen layer over Seventeen (.ink-ov). Opening fades it in over 0.12 s, closing fades it out over 0.14 s
    // and only hides it, so the next open is instant and you are back where you were. Closing returns to the page you came from.
    val ctx0 = androidx.compose.ui.platform.LocalContext.current
    var inkOpen by remember { mutableStateOf(false) }
    var inkAlive by remember { mutableStateOf(false) }
    fun openInk() { inkAlive = true; inkOpen = true; try { ctx0.getSharedPreferences("inkused", 0).edit().putBoolean("u", true).apply() } catch (e: Exception) { } }
    val pendLive = PendingLive.code
    LaunchedEffect(pendLive, uid) { if (pendLive != null && PendingLive.take() != null) openInk() }
    // website warmInk(): once Ink has been used (or Quick switch is on), its notes are listened to from just after start, so Ink opens with the folders already there
    val quickOn = acct?.get("inkQuick") == true
    LaunchedEffect(uid, quickOn) {
        val used = try { ctx0.getSharedPreferences("inkused", 0).getBoolean("u", false) } catch (e: Exception) { false }
        // website warmInk(): Ink is built in the background (hidden) so it is ready the moment the splash opens it, no blank frames
        if (used || quickOn) { kotlinx.coroutines.delay(1500); InkCache.warm(uid); inkAlive = true }
    }
    DisposableEffect(uid) { onDispose { InkCache.stop() } }
    LaunchedEffect(inkOpen) { if (inkOpen) { kotlinx.coroutines.delay(160); Aurora.paused = true } else Aurora.paused = false }
    // website inkResume(): if the app was left with Ink open, it comes back straight into Ink (and into the same note, see InkScreen)
    LaunchedEffect(uid) {
        val was = try { ctx0.getSharedPreferences("inkused", 0).getBoolean("open:" + uid, false) } catch (e: Exception) { false }
        if (was) { inkAlive = true; inkOpen = true }
    }
    LaunchedEffect(inkOpen, inkAlive) { if (inkAlive) try { ctx0.getSharedPreferences("inkused", 0).edit().putBoolean("open:" + uid, inkOpen).apply() } catch (e: Exception) { } }
    // the running-clock notification was tapped: show the clock (an open note stays open)
    LaunchedEffect(Jump.open) { if (Jump.open != Jump.opened) { Jump.opened = Jump.open; val k = acct?.let { Clocks.counting(it) }; if (!inkOpen) { go(0); Jump.timer = k?.first == "timer"; Jump.clock++ } } }
    BackHandler(enabled = route != 0 && !inkOpen) { go(0) }
    val hide = false
    var markR by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    var barB by remember { mutableFloatStateOf(0f) }
    var barT by remember { mutableFloatStateOf(0f) }
    var splash by remember { mutableStateOf(false) }
    // website qkTour: shown when Quick switch is switched on (or "Show me how"); step 1 the title, step 2 the Ink Notes row once the menu has dropped
    LaunchedEffect(tourReq) { if (tourReq > 0) { kotlinx.coroutines.delay(350); if (quickOn && !splash) { menu = false; tour = 1 } } }
    LaunchedEffect(menu) { if (menu && tour == 1) { kotlinx.coroutines.delay(290); if (tour == 1) tour = 2 } }
    LaunchedEffect(quickOn) { if (!quickOn) { tour = 0; menu = false } }
    BackHandler(enabled = tour > 0) { }

    GlowBackground {
      Box(Modifier.fillMaxSize()) {
        val topDp = with(LocalDensity.current) { barB.toDp() }
        Box(Modifier.fillMaxSize()) {
            androidx.compose.runtime.CompositionLocalProvider(LocalTopInset provides topDp) {
            Box(Modifier.fillMaxSize()) {
                // website setTab(): the page swaps at once (no cross-fade) and the window scrolls to the top; only the tab thumb glides
                run { val r = route
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Box(Modifier.widthIn(max = 1240.dp).fillMaxSize().imePadding().padding(horizontal = 16.dp)) { // what you type in stays above the keyboard
                            when (r) {
                                0 -> Box(Modifier.fillMaxSize()) { TodayScreen(uid) { go(3) } }
                                1 -> HistoryScreen(uid, data, busy, err, onRefresh, sheetFor, { sheetFor = null }, header = {
                                    PageTitle("History", "Every day you have tracked, newest first.", right = { Cta("Log a day", {
                                        val td = data?.days?.firstOrNull { it.first == todayKey() }?.second
                                        sheetFor = if (td?.get("nc") == true) java.time.LocalDate.now().minusDays(1).toString() else todayKey()
                                    }, height = 52.dp) })
                                })
                                2 -> BoardScreen(uid, header = { PageTitle("Board", "You and your friends, side by side.") }) { pfStart = listOf("board", "leader"); go(3) }
                                3 -> ProfileScreen(uid, name, data, pfStart, onOpenBoard = { go(2) }, onOpenInk = { openInk() }, onSignOut = onSignOut, onTour = { go(0); menu = false; tourReq++ })
                                else -> {}
                            }
                        }
                    }
                }
            }
            }
        }
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class) Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)) { // stays where it is when the big clock hides the bars
            if (!hide) {
                // website .app: max-width 1240, centred; the bar sits inside it
                BoxWithConstraints(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 1272.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp)) {
                    val narrow = maxWidth < 600.dp
                    val tiny = maxWidth <= 388.dp
                    val title: @Composable () -> Unit = {
                        Box {
                            Text("Seventeen", style = sx(22f, FontWeight.ExtraBold, Syne, spacing = -0.44f), modifier = Modifier.onGloballyPositioned { markR = it.boundsInWindow() }.clip(RoundedCornerShape(10.dp)).clickable(enabled = quick) { menu = !menu; if (menu) { InkCache.warm(uid); inkAlive = true } }.padding(vertical = 4.dp))
                        }
                    }
                    val profile: @Composable () -> Unit = {
                        Row(Modifier.clip(RoundedCornerShape(50)).background(if (route == 3) Color(0x17FFFFFF) else Color(0x08FFFFFF), RoundedCornerShape(50)).border(1.dp, if (route == 3) Color(0x80FFFFFF) else T.Edge, RoundedCornerShape(50)).semantics { contentDescription = "Profile and settings" }.clickable { go(3) }.padding(start = 6.dp, end = if (tiny) 6.dp else 17.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(36.dp).background(Brush.linearGradient(listOf(T.C1, T.C2), start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite), CircleShape), contentAlignment = Alignment.Center) {
                                Text(name.take(1).uppercase(), style = sx(15f, FontWeight.ExtraBold, Syne, Color(0xFF05060A)))
                                Box(Modifier.align(Alignment.TopStart).offset(23.dp, 24.dp).size(12.dp).background(when (Sync.state) { "saving" -> Color(0xFFFFB347); "error" -> Color(0xFFFF6B6B); else -> Color(0xFF62D6C0) }, CircleShape).border(2.dp, Color(0xFF0B0C11), CircleShape))
                            }
                            if (!tiny) Column { Text("PROFILE", style = sx(11f, FontWeight.Normal, color = T.Ink3, spacing = 0.88f)); Text(name.take(14), style = sx(14f, FontWeight.Medium)) }
                        }
                    }
                    if (narrow) Column(Modifier.fillMaxWidth().onGloballyPositioned { barB = it.boundsInWindow().bottom; barT = it.boundsInWindow().top }.topbarGlass(28.dp).padding(start = 18.dp, top = 10.dp, end = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { title(); Spacer(Modifier.weight(1f)); profile() }
                        TabPill(TABS, if (route in 0..2) route else -1, true) { go(it) }
                        TrackPill(uid, acct, Modifier.fillMaxWidth()) { go(0) }
                    } else Row(Modifier.fillMaxWidth().onGloballyPositioned { barB = it.boundsInWindow().bottom; barT = it.boundsInWindow().top }.topbarGlass(40.dp).padding(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        title()
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { TabPill(TABS, if (route in 0..2) route else -1, false) { go(it) } }
                        TrackPill(uid, acct, Modifier.padding(end = 10.dp)) { go(0) }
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
        if (menu) QuickMenu(markR, barB, tour > 0, { menu = false }, { itemR = it }) { menu = false; tour = 0; splash = true }
        if (tour > 0) QuickTour(tour, markR, itemR)
        if (inkAlive) InkLayer(inkOpen) { InkScreen(uid, onExit = { inkOpen = false }) { full = it } }
        if (splash) QuickSplash(markR.center.x, (barT + barB) / 2f, IT.bg, T.Glow, onOpen = { openInk() }, onDone = { splash = false })
      }
    }
}

/**
 * The website's .ink-ov: a black full-screen layer above everything. On: opacity to 1 in 0.12 s. Off: opacity to 0 in 0.14 s, then it is only
 * hidden (not destroyed), so Ink keeps its place and opens instantly next time. While hidden it takes no touches and no back presses.
 */
@Composable
fun InkLayer(open: Boolean, content: @Composable () -> Unit) {
    val a by androidx.compose.animation.core.animateFloatAsState(if (open) 1f else 0f, tween(if (open) 120 else 140, easing = androidx.compose.animation.core.CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)), label = "inkov")
    val shown = open || a > 0.001f
    val lc = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    val real = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
    val dummy = remember(lc) { object : androidx.activity.OnBackPressedDispatcherOwner { val d = androidx.activity.OnBackPressedDispatcher(); override val onBackPressedDispatcher get() = d; override val lifecycle get() = lc } }
    Box(Modifier.fillMaxSize()
        .layout { m, c -> val p = m.measure(c); layout(p.width, p.height) { if (shown) p.placeWithLayer(0, 0) { alpha = a } } }
        .background(IT.bg)) {
        // the same call site either way, so Ink keeps all its state; only where back presses go changes
        androidx.compose.runtime.CompositionLocalProvider(androidx.activity.compose.LocalOnBackPressedDispatcherOwner provides (if (open && real != null) real else dummy)) { content() }
        if (shown) InkStatusBar()
    }
}

/** The Today / History / Board pill with a thumb that slides to the chosen tab. */
@Composable
private fun TabPill(tabs: List<String>, sel: Int, narrow: Boolean, onPick: (Int) -> Unit) {
    val d = LocalDensity.current
    val xs = remember { mutableStateListOf(*Array(tabs.size) { 0 }) }
    val ws = remember { mutableStateListOf(*Array(tabs.size) { 0 }) }
    val i = if (sel < 0) 0 else sel
    val ease = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    // website .tab-thumb: transform and width 0.5 s var(--ease); tab text colour 0.35 s
    val x by animateDpAsState(with(d) { xs[i].toDp() }, tween(500, easing = ease), label = "thumbx")
    val w by animateDpAsState(with(d) { ws[i].toDp() }, tween(500, easing = ease), label = "thumbw")
    val sh = RoundedCornerShape(50)
    Box((if (narrow) Modifier.fillMaxWidth() else Modifier).border(1.dp, T.Edge, sh).background(Color(0x08FFFFFF), sh).padding(3.dp)) {
        if (sel >= 0 && ws[i] > 0) Box(Modifier.offset(x = x).width(w).height(36.dp).background(Color(0xFFF4F5F8), sh))
        Row(if (narrow) Modifier.fillMaxWidth() else Modifier) {
            tabs.forEachIndexed { k, t ->
                Box((if (narrow) Modifier.weight(1f) else Modifier).height(36.dp).clip(sh).clickable { onPick(k) }.onGloballyPositioned { xs[k] = it.positionInParent().x.toInt(); ws[k] = it.size.width }.padding(horizontal = if (narrow) 0.dp else 20.dp), contentAlignment = Alignment.Center) {
                    val tc by androidx.compose.animation.animateColorAsState(if (sel == k) T.Dark else T.Ink2, tween(350, easing = ease), label = "tc")
                    Text(t, style = sx(14f, FontWeight.Medium, color = tc))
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


/** The small drop-down under the Seventeen title (Quick switch), same look as the website. It sits inside the page (under the tour's dim), like the website's .qk-menu. */
@Composable
fun QuickMenu(mark: androidx.compose.ui.geometry.Rect, barBottom: Float, touring: Boolean, onDismiss: () -> Unit, onItemRect: (androidx.compose.ui.geometry.Rect) -> Unit, onInk: () -> Unit) {
    val d = LocalDensity.current
    // website .qk-menu: opacity .16s ease, transform .24s cubic-bezier(.2,.8,.2,1) from translateY(-8px) scale(.94); origin (mark centre - left, 0)
    val prog = remember { androidx.compose.animation.core.Animatable(0f) }
    val fade = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { fade.animateTo(1f, tween(160, easing = androidx.compose.animation.core.CubicBezierEasing(.25f, .1f, .25f, 1f))) }
        prog.animateTo(1f, tween(240, easing = androidx.compose.animation.core.CubicBezierEasing(.2f, .8f, .2f, 1f)))
    }
    val winW = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat()
    val leftDp = max(8f, min(winW - 216f, with(d) { mark.left.toDp().value } - 8f))
    val oxDp = max(12f, with(d) { mark.center.x.toDp().value } - leftDp)
    androidx.activity.compose.BackHandler(enabled = !touring) { onDismiss() }
    Box(Modifier.fillMaxSize()) {
        if (!touring) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onDismiss() } })
        val p = prog.value
        val sh = RoundedCornerShape(18.dp)
        Column(Modifier.offset { androidx.compose.ui.unit.IntOffset((leftDp * density).toInt(), (barBottom + 8f * density).toInt()) }.width(androidx.compose.foundation.layout.IntrinsicSize.Max).widthIn(min = 200.dp)
            .graphicsLayer { alpha = fade.value; val sc = .94f + .06f * p; scaleX = sc; scaleY = sc; translationY = (-8f * (1 - p)) * density; transformOrigin = androidx.compose.ui.graphics.TransformOrigin((oxDp / 200f).coerceIn(0f, 1f), 0f) }
            .shadow(28.dp, sh, ambientColor = Color.Black, spotColor = Color.Black).background(Color(0xF70A0C12), sh).border(1.dp, T.Edge2, sh).padding(6.dp)) {
            Row(Modifier.fillMaxWidth().onGloballyPositioned { onItemRect(it.boundsInWindow()) }.clip(RoundedCornerShape(13.dp)).clickable { onInk() }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(34.dp).background(T.Glow.copy(alpha = .16f), RoundedCornerShape(11.dp)).border(1.dp, T.Edge, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                    Ico("M4 20l1-5L16 4l4 4L9 19z M14 6l4 4", 19.dp, T.Ink, 1.7f)
                }
                Column { Text("Ink Notes", style = sx(15f, FontWeight.SemiBold)); Text("Handwritten notes", style = sx(12f, color = T.Ink3), modifier = Modifier.padding(top = 2.dp)) }
            }
        }
    }
}

/** The website's qkTour: a dim with a hole around the Seventeen title (step 1) and then the Ink Notes row (step 2), a drawn arrow and a small card. Only the hole takes taps. */
@Composable
fun QuickTour(step: Int, mark: androidx.compose.ui.geometry.Rect, item: androidx.compose.ui.geometry.Rect) {
    val d = LocalDensity.current; val den = d.density
    val ease = androidx.compose.animation.core.CubicBezierEasing(.2f, .8f, .2f, 1f)
    var last by remember { mutableStateOf(mark) }
    val want = if (step == 1) mark else item
    if (want.width > 0f) last = want
    val pad = (if (step == 1) 10f else 4f) * den
    val tx = last.left - pad; val ty = last.top - pad; val tw = last.width + 2 * pad; val th = last.height + 2 * pad
    val spec = tween<Float>(380, easing = ease)
    val x by androidx.compose.animation.core.animateFloatAsState(tx, spec, label = "hx"); val y by androidx.compose.animation.core.animateFloatAsState(ty, spec, label = "hy")
    val w by androidx.compose.animation.core.animateFloatAsState(tw, spec, label = "hw"); val h by androidx.compose.animation.core.animateFloatAsState(th, spec, label = "hh")
    val rad by androidx.compose.animation.core.animateFloatAsState((if (step == 1) 16f else 15f) * den, spec, label = "hr")
    var nudge by remember { mutableStateOf(0) }
    val shake = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(nudge) { if (nudge > 0) { shake.snapTo(0f); shake.animateTo(1f, androidx.compose.animation.core.keyframes { durationMillis = 340; 0f at 0; -7f at 68; 6f at 153; -3f at 238; 0f at 340 }) } }
    val enter = remember { androidx.compose.animation.core.Animatable(0f) }
    val draw = remember { androidx.compose.animation.core.Animatable(0f) }
    val head = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(step) {
        enter.snapTo(0f); draw.snapTo(0f); head.snapTo(0f)
        launch { enter.animateTo(1f, tween(320, easing = ease)) }
        launch { delay(80); draw.animateTo(1f, tween(500, easing = ease)) }
        launch { delay(480); head.animateTo(1f, tween(200)) }
    }
    val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "qp").animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(1500, easing = androidx.compose.animation.core.CubicBezierEasing(0f, 0f, .58f, 1f))), label = "pp")
    val glow = T.Glow
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val W = constraints.maxWidth.toFloat(); val H = constraints.maxHeight.toFloat()
        val bx = tx; val by = ty
        @Composable fun blk(l: Float, t: Float, ww: Float, hh: Float) {
            Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(l.toInt(), t.toInt()) }.size(with(d) { maxOf(0f, ww).toDp() }, with(d) { maxOf(0f, hh).toDp() })
                .pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); if (e.changes.any { it.pressed && !it.previousPressed }) nudge++; e.changes.forEach { it.consume() } } } })
        }
        blk(0f, 0f, W, by); blk(0f, by + th, W, H - by - th); blk(0f, by, bx, th); blk(bx + tw, by, W - bx - tw, th)
        Canvas(Modifier.fillMaxSize()) {
            val hole = androidx.compose.ui.graphics.Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(x, y, x + w, y + h, rad, rad)) }
            clipPath(hole, androidx.compose.ui.graphics.ClipOp.Difference) { drawRect(Color(0xC704060B)) }
            drawRoundRect(glow.copy(alpha = .9f), androidx.compose.ui.geometry.Offset(x - den, y - den), androidx.compose.ui.geometry.Size(w + 2 * den, h + 2 * den), androidx.compose.ui.geometry.CornerRadius(rad + den), style = androidx.compose.ui.graphics.drawscope.Stroke(2f * den))
            val u = pulse.value; val sX = 1f + .3f * u; val sY = 1f + .5f * u
            val rw = (w + 4 * den) * sX; val rh = (h + 4 * den) * sY; val cx = x + w / 2; val cy = y + h / 2
            drawRoundRect(glow.copy(alpha = .75f * (1f - u) / .9f * .9f), androidx.compose.ui.geometry.Offset(cx - rw / 2, cy - rh / 2), androidx.compose.ui.geometry.Size(rw, rh), androidx.compose.ui.geometry.CornerRadius(rad + 2 * den), style = androidx.compose.ui.graphics.drawscope.Stroke(2f * den))
        }
        // card
        val cwDp = min(300f, with(d) { W.toDp().value } - 24f)
        val xDp = with(d) { x.toDp().value }; val yDp = with(d) { y.toDp().value }; val wDp = with(d) { w.toDp().value }; val hDp = with(d) { h.toDp().value }
        val Hdp = with(d) { H.toDp().value }; val Wdp = with(d) { W.toDp().value }
        val leftDp = max(12f, min(Wdp - cwDp - 12f, xDp + wDp / 2 - cwDp / 2))
        var chDp by remember { mutableStateOf(96f) }
        val topDp = max(yDp + hDp + 40f, min(yDp + hDp + 84f, Hdp - chDp - 12f))
        val sh = RoundedCornerShape(18.dp)
        Column(Modifier.offset(leftDp.dp, topDp.dp).width(cwDp.dp).graphicsLayer { alpha = enter.value; translationY = 8f * (1 - enter.value) * den; translationX = shake.value * den }
            .onSizeChanged { chDp = it.height / den }.background(Color(0xF20A0C12), sh).border(1.dp, T.Edge2, sh).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("STEP $step OF 2", style = sx(11f, FontWeight.SemiBold, color = T.Ink3, spacing = 0.99f))
            Text(if (step == 1) "Tap \u201cSeventeen\u201d" else "Now tap Ink Notes", style = sx(19f, FontWeight.Bold, Syne).copy(lineHeight = 22.8.sp))
            Text(if (step == 1) "The name at the top. Go on, tap it." else "A drop will carry you straight in.", style = sx(13f, color = T.Ink3).copy(lineHeight = 18.2.sp))
        }
        // arrow
        Canvas(Modifier.fillMaxSize()) {
            val ex = x + w / 2; val ey = y + h + 7f * den
            val cw = cwDp * den; val left = leftDp * den; val top = topDp * den
            val sX = max(left + 28f * den, min(left + cw - 28f * den, ex + 26f * den)); val sY = top - 7f * den
            val c2x = ex + 30f * den; val c2y = ey + 40f * den
            val path = androidx.compose.ui.graphics.Path().apply { moveTo(sX, sY); cubicTo(sX - 44f * den, sY - 30f * den, c2x, c2y, ex, ey) }
            val pm = androidx.compose.ui.graphics.PathMeasure(); pm.setPath(path, false)
            val part = androidx.compose.ui.graphics.Path(); pm.getSegment(0f, pm.length * draw.value, part, true)
            val ang = kotlin.math.atan2(ey - c2y, ex - c2x)
            fun hd(da: Float) = androidx.compose.ui.geometry.Offset(ex + 12f * den * cos(ang + PI.toFloat() + da), ey + 12f * den * sin(ang + PI.toFloat() + da))
            val st = androidx.compose.ui.graphics.drawscope.Stroke(2.6f * den, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            val glowSt = androidx.compose.ui.graphics.drawscope.Stroke(7f * den, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            drawPath(part, glow.copy(alpha = .3f), style = glowSt); drawPath(part, Color(0xFFC4D4FF), style = st)
            if (head.value > 0f) {
                val hp = androidx.compose.ui.graphics.Path().apply { val a1 = hd(-.5f); moveTo(a1.x, a1.y); lineTo(ex, ey); val a2 = hd(.5f); lineTo(a2.x, a2.y) }
                drawPath(hp, glow.copy(alpha = .3f * head.value), style = glowSt); drawPath(hp, Color(0xFFC4D4FF).copy(alpha = head.value), style = st)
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
            val R = hypot(max(cx, W - cx), max(cy, H - cy)) / d + 60f
            val p = (bt / 520f).coerceIn(0f, 1f); val r = R * (1 - (1 - p).pow(3.4f))
            val fade = if (bt > 520f) 1f - outEase.transform(((bt - 520f) / 220f).coerceIn(0f, 1f)) else 1f
            if (r > 6f && fade > 0f) {
                val rr = (r + 52) 
                drawRect(Brush.radialGradient(
                    0f to bg, ((r - 5) / rr) to bg, ((r - 4) / rr) to Color.White, ((r - 1) / rr) to glow.copy(alpha = .95f), 1f to glow.copy(alpha = 0f),
                    center = androidx.compose.ui.geometry.Offset(cx, cy), radius = rr * d), alpha = fade)
            }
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
        }
    }
}
