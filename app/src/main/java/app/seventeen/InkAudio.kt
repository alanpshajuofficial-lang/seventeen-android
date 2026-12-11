package app.seventeen

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Voice recordings and replays kept on the phone. Each one is a file plus a small description. */
object AudioStore {
    fun dir(c: Context) = File(c.filesDir, "inkaudio").also { it.mkdirs() }
    fun file(c: Context, id: String) = File(dir(c), id)
    private fun metaFile(c: Context, id: String) = File(dir(c), "$id.json")
    fun rpFile(c: Context, id: String) = File(dir(c), "$id.rp")
    fun has(c: Context, id: String) = file(c, id).exists()
    fun hasRp(c: Context, id: String) = rpFile(c, id).exists()
    fun meta(c: Context, id: String): JSONObject? = try { metaFile(c, id).takeIf { it.exists() }?.let { JSONObject(it.readText()) } } catch (e: Exception) { null }
    fun saveMeta(c: Context, id: String, m: JSONObject) { try { metaFile(c, id).writeText(m.put("id", id).toString()) } catch (e: Exception) { } }
    fun delete(c: Context, id: String) { file(c, id).delete(); metaFile(c, id).delete(); rpFile(c, id).delete() }
    fun all(c: Context): List<JSONObject> = (dir(c).listFiles() ?: emptyArray()).filter { it.name.endsWith(".json") }.mapNotNull { try { JSONObject(it.readText()) } catch (e: Exception) { null } }.filter { it.optString("k") == "a" }
    fun mb(n: Long) = InkRepo.bytes(n)
    fun fmt(sec: Int) = "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"
}

/** Moves recordings to and from your account, in the same pieces the website uses so both see the same files. */
object AudioCloud {
    private const val CH = 700000
    private val db get() = FirebaseFirestore.getInstance()
    private fun doc(uid: String, id: String) = db.collection("users").document(uid).collection("ink_media").document(id)
    private fun col(uid: String) = db.collection("users").document(uid).collection("ink_media")

    suspend fun up(uid: String, id: String, bytes: ByteArray, m: JSONObject) {
        if (bytes.size > 50 * 1048576) return
        val t = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val n = maxOf(1, (t.length + CH - 1) / CH)
        for (i in 0 until n) doc(uid, id).collection("c").document(i.toString()).set(mapOf("i" to i, "d" to t.substring(i * CH, minOf(t.length, (i + 1) * CH)))).await()
        val j = JSONObject().put("ok", 1).put("n", n).put("mime", m.optString("mime")).put("name", m.optString("name")).put("dur", m.optInt("dur")).put("size", bytes.size).put("k", m.optString("k", "a")).put("ts", m.optLong("ts")).put("note", m.optString("note"))
        doc(uid, id).set(mapOf("j" to j.toString(), "ts" to m.optLong("ts"), "by" to InkRepo.BY)).await()
    }

    /** Fetches one file. Returns its bytes and the description saved with it, or null when it is not in the account. */
    suspend fun down(uid: String, id: String): Pair<ByteArray, JSONObject>? {
        val d = doc(uid, id).get().await()
        if (!d.exists()) return null
        val j = JSONObject(d.getString("j") ?: return null)
        if (j.optInt("ok") != 1) return null
        val n = j.optInt("n", 1)
        val ch = doc(uid, id).collection("c").get().await().documents.sortedBy { it.getLong("i") ?: 0L }
        if (ch.size < n) return null
        val sb = StringBuilder(); ch.forEach { sb.append(it.getString("d") ?: "") }
        return Base64.decode(sb.toString(), Base64.DEFAULT) to j
    }

    suspend fun remove(uid: String, id: String) {
        try { doc(uid, id).collection("c").get().await().documents.forEach { it.reference.delete() } } catch (e: Exception) { }
        try { doc(uid, id).delete().await() } catch (e: Exception) { }
    }

    suspend fun rename(uid: String, id: String, name: String) {
        try { val d = doc(uid, id).get().await(); val j = JSONObject(d.getString("j") ?: return); j.put("name", name); doc(uid, id).set(mapOf("j" to j.toString(), "ts" to System.currentTimeMillis(), "by" to InkRepo.BY)).await() } catch (e: Exception) { }
    }

    suspend fun list(uid: String): List<Pair<String, JSONObject>> = try {
        col(uid).get().await().documents.mapNotNull { d -> try { d.id to JSONObject(d.getString("j") ?: return@mapNotNull null) } catch (e: Exception) { null } }
    } catch (e: Exception) { emptyList() }

    /** Makes sure a clip is on this phone, fetching it from the account when needed. */
    suspend fun ensure(c: Context, uid: String, id: String): Boolean {
        if (AudioStore.has(c, id)) return true
        return try {
            val r = down(uid, id) ?: return false
            AudioStore.file(c, id).writeBytes(r.first)
            val j = r.second; j.put("k", j.optString("k", "a"))
            AudioStore.saveMeta(c, id, j); true
        } catch (e: Exception) { false }
    }

    /** Replays are saved as id + ".rp" in the account. */
    suspend fun ensureRp(c: Context, uid: String, id: String): Boolean {
        if (AudioStore.hasRp(c, id)) return true
        return try {
            val r = down(uid, "$id.rp") ?: return false
            var b = r.first
            if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) b = java.util.zip.GZIPInputStream(b.inputStream()).readBytes()
            AudioStore.rpFile(c, id).writeBytes(b); true
        } catch (e: Exception) { false }
    }
}

class RecTarget(val uid: String, val pid: String, val note: String, val rp: Boolean, val label: String = "", val ids: List<String> = emptyList())

class RecResult(val id: String, val meta: JSONObject, val target: RecTarget, val flags: List<Float>)

/** One recording at a time. It keeps going when you leave the note or the app, in a small notification. */
object Rec {
    var st by mutableStateOf("idle")
    var tick by mutableStateOf(0L)
    var target: RecTarget? = null
    private var mr: MediaRecorder? = null
    private var out: File? = null
    private var seg = 0L
    private var acc = 0L
    private var app: Context? = null
    private val h = Handler(Looper.getMainLooper())
    val flags = ArrayList<Float>()
    /** How loud the voice was every 40 ms while recording (0..1), so the Studio can draw the waveform live. */
    val levels = ArrayList<Float>()
    var lvTick by mutableStateOf(0)
    private val lv = object : Runnable { override fun run() { if (st == "idle") return; if (st == "rec") { val a = try { mr?.maxAmplitude ?: 0 } catch (e: Exception) { 0 }; levels.add(minOf(1f, a / 32768f)); lvTick++ }; h.postDelayed(this, 40) } }
    /** The note editor hooks in here to put the finished recording on the page. */
    var listener: ((RecResult) -> Boolean)? = null
    var onStopped: ((RecResult) -> Unit)? = null
    var onStarted: ((RecTarget) -> Unit)? = null

    fun elapsed(): Long = acc + if (st == "rec") System.currentTimeMillis() - seg else 0L
    private val loop = object : Runnable { override fun run() { if (st == "idle") return; tick = System.currentTimeMillis(); if (elapsed() >= 600000) { app?.let { stop(it) }; return }; h.postDelayed(this, 250) } }

    fun start(c: Context, t: RecTarget): Boolean {
        if (st != "idle") return false
        val ctx = c.applicationContext; app = ctx
        val f = File(ctx.cacheDir, "rec-${System.currentTimeMillis()}.m4a")
        val q = InkSet.audioQ(ctx)
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC); r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4); r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1); r.setAudioSamplingRate(if (q == "l") 22050 else 44100); r.setAudioEncodingBitRate(when (q) { "h" -> 128000; "l" -> 24000; else -> 64000 })
            r.setOutputFile(f.absolutePath); r.prepare()
            ContextCompat.startForegroundService(ctx, Intent(ctx, RecService::class.java))
            r.start()
        } catch (e: Exception) { try { r.release() } catch (x: Exception) { }; ctx.stopService(Intent(ctx, RecService::class.java)); return false }
        mr = r; out = f; target = t; acc = 0; seg = System.currentTimeMillis(); flags.clear(); st = "rec"
        h.removeCallbacks(loop); h.post(loop)
        levels.clear(); lvTick = 0; h.removeCallbacks(lv); h.post(lv)
        onStarted?.invoke(t)
        return true
    }

    fun pause() {
        val r = mr ?: return
        try {
            if (st == "rec") { r.pause(); acc += System.currentTimeMillis() - seg; st = "pause" }
            else if (st == "pause") { r.resume(); seg = System.currentTimeMillis(); st = "rec" }
        } catch (e: Exception) { }
        tick = System.currentTimeMillis()
    }

    fun flag() { if (st != "idle") flags.add(elapsed() / 1000f) }

    /** Stops, keeps the file and tells the editor (or saves straight to the page when no editor is open). */
    fun stop(c: Context): RecResult? {
        val r = mr ?: return null; val t = target ?: return null; val f = out ?: return null
        val ctx = c.applicationContext
        if (st == "rec") acc += System.currentTimeMillis() - seg
        val dur = maxOf(1, Math.round(acc / 1000.0).toInt())
        try { r.stop() } catch (e: Exception) { }
        try { r.release() } catch (e: Exception) { }
        mr = null; st = "idle"; h.removeCallbacks(loop); h.removeCallbacks(lv); acc = 0
        ctx.stopService(Intent(ctx, RecService::class.java))
        val id = InkRepo.newId() + InkRepo.newId().take(4)
        val dest = AudioStore.file(ctx, id)
        try { f.copyTo(dest, true); f.delete() } catch (e: Exception) { return null }
        val m = JSONObject().put("mime", "audio/mp4").put("dur", dur).put("ts", System.currentTimeMillis()).put("k", "a").put("note", t.note).put("size", dest.length())
        m.put("name", t.label.ifEmpty { "Voice" })
        if (flags.isNotEmpty()) m.put("flags", JSONArray(flags.map { Math.round(it * 10f) / 10.0 }))
        AudioStore.saveMeta(ctx, id, m)
        val res = RecResult(id, m, t, flags.toList())
        val handled = try { listener?.invoke(res) == true } catch (e: Exception) { false }
        if (!handled) AudioSync.attachDirect(ctx, res)
        AudioSync.upload(ctx, t.uid, id)
        onStopped?.invoke(res)
        return res
    }
}

class RecService : Service() {
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, f: Int, s: Int): Int {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("rec", "Recording", NotificationManager.IMPORTANCE_LOW))
        val open = android.app.PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), android.app.PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "rec").setContentTitle("Seventeen is recording").setContentText("Tap to go back to your note").setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentIntent(open).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(7, n)
        return START_NOT_STICKY
    }
}

/** Plays one or more clips in a row, at a speed you choose, keeping the voice pitch. */
object ClipPlayer {
    val SPD = listOf(1f, 1.25f, 1.5f, 2f, 2.5f, 3f)
    var playing by mutableStateOf(false)
    var owner by mutableStateOf("")
    var idx by mutableStateOf(0)
    var total by mutableStateOf(0)
    var spd by mutableStateOf(1f)
    var pos by mutableStateOf(0)
    var dur by mutableStateOf(0)
    private var mp: MediaPlayer? = null
    private var ids: List<String> = emptyList()
    private val h = Handler(Looper.getMainLooper())
    private val tk = object : Runnable { override fun run() { val m = mp ?: return; try { pos = m.currentPosition / 1000; dur = m.duration / 1000 } catch (e: Exception) { }; h.postDelayed(this, 250) } }

    fun loadSpeed(c: Context) { spd = c.getSharedPreferences("inkset", 0).getFloat("aspd", 1f) }
    fun cycleSpeed(c: Context) { spd = SPD[(SPD.indexOf(spd) + 1) % SPD.size]; c.getSharedPreferences("inkset", 0).edit().putFloat("aspd", spd).apply(); apply() }
    private fun apply() { val m = mp ?: return; try { if (m.isPlaying) m.playbackParams = PlaybackParams().setSpeed(spd).setPitch(1f) } catch (e: Exception) { } }

    fun start(c: Context, owner: String, ids: List<String>, from: Int = 0, onMissing: () -> Unit) {
        stop(); if (ids.isEmpty()) return
        this.owner = owner; this.ids = ids; total = ids.size; loadSpeed(c); play(c, from, onMissing)
    }
    private fun play(c: Context, i: Int, onMissing: () -> Unit) {
        if (i >= ids.size) { stop(); return }
        val f = AudioStore.file(c, ids[i])
        if (!f.exists()) { onMissing(); play(c, i + 1, onMissing); return }
        val m = MediaPlayer()
        try {
            m.setDataSource(f.absolutePath); m.prepare(); mp = m; idx = i
            m.setOnCompletionListener { if (mp === m) { m.release(); mp = null; play(c, i + 1, onMissing) } }
            m.start(); apply(); playing = true; dur = m.duration / 1000; h.removeCallbacks(tk); h.post(tk)
        } catch (e: Exception) { try { m.release() } catch (x: Exception) { }; mp = null; play(c, i + 1, onMissing) }
    }
    fun toggle() { val m = mp ?: return; try { if (m.isPlaying) { m.pause(); playing = false } else { m.start(); apply(); playing = true } } catch (e: Exception) { } }
    fun seek(sec: Int) { try { mp?.seekTo(sec * 1000) } catch (e: Exception) { }; pos = sec }
    fun stop() { h.removeCallbacks(tk); try { mp?.release() } catch (e: Exception) { }; mp = null; playing = false; owner = ""; ids = emptyList(); total = 0; idx = 0; pos = 0; dur = 0 }
}

/** Background work: sending recordings to your account (retried later if you were offline) and putting a recording on a page when no editor is open. */
object AudioSync {
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    private fun q(c: Context) = c.getSharedPreferences("inkaudioq", 0)
    private fun add(c: Context, uid: String, id: String) { val s = q(c).getStringSet("p", emptySet())!!.toMutableSet(); s.add("$uid|$id"); q(c).edit().putStringSet("p", s).apply() }
    private fun del(c: Context, uid: String, id: String) { val s = q(c).getStringSet("p", emptySet())!!.toMutableSet(); s.remove("$uid|$id"); q(c).edit().putStringSet("p", s).apply() }
    /** id may be a clip id, or clipId + ".rp" for a replay file */
    fun upload(c: Context, uid: String, id: String) {
        val ctx = c.applicationContext; add(ctx, uid, id)
        if (InkSet.pause(ctx)) return
        scope.launch {
            try {
                val rp = id.endsWith(".rp"); val base = id.removeSuffix(".rp")
                val f = if (rp) AudioStore.rpFile(ctx, base) else AudioStore.file(ctx, id)
                if (!f.exists()) { del(ctx, uid, id); return@launch }
                val m = (AudioStore.meta(ctx, base) ?: JSONObject()).let { JSONObject(it.toString()) }
                if (rp) m.put("k", "rp").put("mime", "application/json")
                AudioCloud.up(uid, id, f.readBytes(), m); del(ctx, uid, id)
            } catch (e: Exception) { }
        }
    }
    fun flush(c: Context, uid: String) {
        val ctx = c.applicationContext
        q(ctx).getStringSet("p", emptySet())!!.filter { it.startsWith("$uid|") }.forEach { upload(ctx, uid, it.substringAfter('|')) }
    }
    fun attachDirect(c: Context, r: RecResult) {
        if (r.target.rp || r.target.ids.isEmpty()) return
        scope.launch {
            try {
                val p = InkRepo.loadPage(r.target.uid, r.target.pid) ?: return@launch
                val a = p.optJSONArray("o") ?: return@launch
                for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; if (r.target.ids.contains(o.optString("id"))) { InkRepo.setAu(o, InkRepo.auList(o) + r.id); break } }
                InkRepo.putPage(r.target.uid, p)
            } catch (e: Exception) { }
        }
    }
    fun addMarkerDirect(uid: String, pid: String, id: String, name: String) {
        scope.launch {
            try {
                val p = InkRepo.loadPage(uid, pid) ?: return@launch
                val a = p.optJSONArray("o") ?: JSONArray().also { p.put("o", it) }
                val inf = p.optDouble("w", 0.0) <= 0; var x = 24.0; var y = 24.0
                val mk = JSONObject().put("t", "vo").put("id", InkRepo.newId()).put("q", System.currentTimeMillis()).put("x", x).put("y", y).put("w", 46).put("h", 46).put("name", name).put("cl", JSONArray().put(id)).put("rpl", id)
                a.put(mk); InkRepo.putPage(uid, p)
            } catch (e: Exception) { }
        }
    }
    fun kill(c: Context, uid: String, id: String) {
        val ctx = c.applicationContext; AudioStore.delete(ctx, id); del(ctx, uid, id); del(ctx, uid, "$id.rp")
        scope.launch { AudioCloud.remove(uid, id); AudioCloud.remove(uid, "$id.rp") }
    }
    fun rename(c: Context, uid: String, id: String, name: String) {
        val ctx = c.applicationContext
        AudioStore.meta(ctx, id)?.let { it.put("name", name); AudioStore.saveMeta(ctx, id, it) }
        scope.launch { AudioCloud.rename(uid, id, name) }
    }
}
