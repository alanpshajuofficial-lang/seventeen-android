package app.seventeen

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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

private val Bg = Color(0xFF000000)
private val Card = Color(0xFF111114)
private val Line = Color(0xFF26262C)
private val Mute = Color(0xFF9A9AA5)
private val Accent = Color(0xFF7C9CFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = Card, primary = Accent, onBackground = Color.White, onSurface = Color.White)) {
                Surface(Modifier.fillMaxSize(), color = Bg) { Root() }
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
        c.contains("INVALID_CREDENTIAL") || c.contains("WRONG_PASSWORD") || c.contains("USER_NOT_FOUND") || c.contains("INVALID_EMAIL") -> "That name and password do not match. Check them, or create the account on the website first."
        c.contains("TOO_MANY") -> "Too many tries. Wait a minute and try again."
        c.contains("NETWORK") -> "No connection right now. Check your internet and try again."
        else -> "Something went wrong: " + (e.message ?: c).take(160)
    }
}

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
    if (uid == null) {
        GlowBackground { LoginScreen { name, pass, onFail ->
            scope.launch {
                try {
                    val slug = slugFor(name)
                    val r = auth.signInWithEmailAndPassword("$slug@seventeen.app", pass).await()
                    uid = r.user?.uid
                } catch (e: Exception) { onFail(friendly(e)) }
            }
        } }
    } else {
        HomeScreen(uid!!, data, busy, err, onRefresh = { refresh() }, onSignOut = { auth.signOut(); uid = null; data = null })
    }
}

@Composable
fun LoginScreen(onLogin: (String, String, (String) -> Unit) -> Unit) {
    var name by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(28.dp).statusBarsPadding(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        GradText("Seventeen", 46f)
        Text("Log in with your name and password", color = Mute, modifier = Modifier.padding(top = 6.dp, bottom = 28.dp))
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(pass, { pass = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
        if (msg.isNotEmpty()) Text(msg, color = Color(0xFFFF7A7A), modifier = Modifier.padding(top = 12.dp))
        Spacer(Modifier.height(20.dp))
        Button(onClick = {
            if (name.isBlank() || pass.isEmpty()) { msg = "Type your name and password."; return@Button }
            busy = true; msg = ""
            onLogin(name, pass) { m -> msg = m; busy = false }
        }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(if (busy) "Logging in…" else "Log in") }
    }
}

private val TABS = listOf("Today" to Icons.Filled.Home, "History" to Icons.Filled.Menu, "Ink" to Icons.Filled.Edit, "Board" to Icons.Filled.Star, "Settings" to Icons.Filled.Settings)

@Composable
fun HomeScreen(uid: String, data: Loaded?, busy: Boolean, err: String, onRefresh: () -> Unit, onSignOut: () -> Unit) {
    var tab by remember { mutableStateOf(0) }   // 0 Today, 1 History, 2 Ink, 3 Board, 4 Settings
    var full by remember { mutableStateOf(false) }
    val hide = tab == 2 && full
    GlowBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (!hide) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                GradText(TABS[tab].first, 28f, modifier = Modifier.weight(1f))
                if (tab == 1) TextButton(onClick = onRefresh) { Text(if (busy) "Loading…" else "Refresh", color = T.Ink2) }
                TextButton(onClick = onSignOut) { Text("Log out", color = T.Ink3) }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = if (hide) 0.dp else 16.dp)) {
                Crossfade(targetState = tab, animationSpec = tween(260), label = "tab") { tb ->
                when (tb) {
                    0 -> TodayScreen(uid)
                    1 -> HistoryScreen(data, busy, err)
                    2 -> InkScreen(uid) { full = it }
                    3 -> BoardScreen(uid)
                    else -> SettingsScreen(uid)
                }
                }
            }
            if (!hide) NavigationBar(containerColor = Color(0xCC0A0A0E), tonalElevation = 0.dp) {
                TABS.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i; if (i == 1) onRefresh() }, icon = { Icon(icon, contentDescription = label) }, label = { Text(label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = Color.Black, selectedTextColor = T.C1, indicatorColor = T.C1, unselectedIconColor = T.Ink3, unselectedTextColor = T.Ink3))
                }
            }
        }
    }
}

@Composable
fun HistoryScreen(data: Loaded?, busy: Boolean, err: String) {
    var open by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = open != null) { open = null }
    if (err.isNotEmpty()) Text(err, color = T.Danger, modifier = Modifier.padding(bottom = 8.dp))
    if (data == null) { if (busy) Text("Loading your days…", color = Mute); return }
    val today = todayKey()
    if (open == null) {
        val ent = data.days.mapNotNull { (k, d) -> val b = breakdown(d, cfgAt(data.acct, k, today)); if (b.started) Triple(k, b.total, streakActive(k, b)) else null }
        val st = computeStats(ent, today)
        Column {
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp).card().padding(16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                for ((v, l) in listOf((st.avg7?.toString() ?: "–") to "Last 7 days", (st.bestScore?.toString() ?: "–") to "Best day", st.streak.toString() to "Day streak"))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) { GradText(v, 30f); Text(l, color = T.Ink3, fontSize = 12.sp) }
            }
            if (data.days.isEmpty()) Text("No days yet. Log hours and they show here.", color = Mute)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(data.days, key = { it.first }) { (k, d) ->
                    val b = breakdown(d, cfgAt(data.acct, k, today))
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
    } else {
        val k = open!!
        val d = data.days.firstOrNull { it.first == k }?.second
        val cfg = cfgAt(data.acct, k, today)
        val b = breakdown(d, cfg)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(onClick = { open = null }) { Text("‹ All days", color = T.Ink2) }
            Column(Modifier.fillMaxWidth().card().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(k, color = T.Ink3, fontSize = 13.sp); Spacer(Modifier.height(10.dp))
                ScoreRing(b.total, b.started, 170.dp); Spacer(Modifier.height(8.dp)); Text(tierOf(b), color = T.Ink2)
            }
            b.parts.forEachIndexed { i, p ->
                Column(Modifier.fillMaxWidth().card().padding(16.dp)) {
                    Row { Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(9.dp).background(catColor(i, ""), CircleShape)); Spacer(Modifier.width(8.dp)); Text(p.name, fontWeight = FontWeight.SemiBold) }; Text("${fmtHM(p.ms)} / ${fmtHM(p.target)}", color = T.Ink3) }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { (p.got / (if (p.max > 0) p.max else 1.0)).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(6.dp), trackColor = T.Edge, color = catColor(i, ""))
                    Text("${Math.round(p.got * 10) / 10.0} of ${Math.round(p.max * 10) / 10.0} points", color = T.Ink3, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
            if (b.checkMax > 0) Row(Modifier.fillMaxWidth().card().padding(16.dp)) { Text("Checklist", Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Text("${b.planDone} of ${b.planCount} done · ${Math.round(b.check * 10) / 10.0} points", color = T.Ink3) }
            if (cfg.wasteOn) Row(Modifier.fillMaxWidth().card().padding(16.dp)) { Text("Wasted", Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Text("${fmtHM(b.wasted)} · −${b.penalty} points", color = T.Waste) }
            if (cfg.idleOn) Text("Idle-time tracking is on in your account. This app does not count it yet, so a score can differ slightly from the website.", color = T.Ink3, fontSize = 12.sp)
        }
    }
}
