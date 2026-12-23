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
    fun delete(c: Context, id: String) { file(c, id).delete(); metaFile(c, id).delete(); rpFile(c, id).delete(); AdvStore.delete(c, id) }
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

    suspend fun up(uid: String, id: String, bytes: ByteArray, m: JSONObject) = up(doc(uid, id), bytes, m)
    /** the host of a live session puts a photo or a recording into the room */
    suspend fun upLive(code: String, id: String, bytes: ByteArray, m: JSONObject) = up(db.document("live/$code/media/$id"), bytes, m)
    /** a friend who keeps a copy: the file goes from the room into the friend's own account (once) */
    suspend fun adopt(uid: String, code: String, id: String) { if (doc(uid, id).get().await().exists()) return; val r = down(db.document("live/$code/media/$id")) ?: return; up(uid, id, r.first, r.second) }
    /** a recording that came in pieces from a friend */
    fun store(c: Context, id: String, b: ByteArray, m: JSONObject) { if (id.endsWith(".rp")) AudioStore.rpFile(c, id.removeSuffix(".rp")).writeBytes(unzip(b)) else { AudioStore.file(c, id).writeBytes(b); AudioStore.saveMeta(c, id, JSONObject(m.toString()).put("k", "a")) } }
    /** the bytes of a recording (or, with .rp, of a replay) and what is known about it */
    suspend fun bytes(c: Context, uid: String, id: String): Pair<ByteArray, JSONObject>? {
        val rp = id.endsWith(".rp"); val f = if (rp) AudioStore.rpFile(c, id.removeSuffix(".rp")) else AudioStore.file(c, id)
        if (f.exists()) return f.readBytes() to (if (rp) JSONObject().put("k", "rp").put("mime", "application/json") else JSONObject((AudioStore.meta(c, id) ?: JSONObject()).toString()).put("k", "a"))
        return down(uid, id)
    }
    private fun unzip(b: ByteArray): ByteArray = if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) java.util.zip.GZIPInputStream(b.inputStream()).readBytes() else b
    private suspend fun up(ref: com.google.firebase.firestore.DocumentReference, bytes: ByteArray, m: JSONObject) {
        if (bytes.size > 50 * 1048576) return
        val t = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val n = maxOf(1, (t.length + CH - 1) / CH)
        for (i in 0 until n) ref.collection("c").document(i.toString()).set(mapOf("i" to i, "d" to t.substring(i * CH, minOf(t.length, (i + 1) * CH)))).await()
        val j = JSONObject().put("ok", 1).put("n", n).put("mime", m.optString("mime")).put("name", m.optString("name")).put("dur", m.optInt("dur")).put("size", bytes.size).put("k", m.optString("k", "a")).put("ts", m.optLong("ts")).put("note", m.optString("note")).also { if (m.has("sy")) it.put("sy", m.optJSONArray("sy")) }
        ref.set(mapOf("j" to j.toString(), "ts" to m.optLong("ts"), "by" to InkRepo.BY)).await()
    }

    /** Fetches one file. Returns its bytes and the description saved with it, or null when it is not in the account. */
    suspend fun down(uid: String, id: String): Pair<ByteArray, JSONObject>? = down(doc(uid, id))
    /** a photo the website put on a page; in a live session it can sit with the session instead */
    suspend fun picture(uid: String, mid: String, live: String?): ByteArray? {
        val a = if (uid.isEmpty()) null else try { down(uid, mid) } catch (e: Exception) { null }
        return (a ?: live?.let { down(db.document("live/$it/media/$mid")) })?.first
    }
    private suspend fun down(ref: com.google.firebase.firestore.DocumentReference): Pair<ByteArray, JSONObject>? {
        val d = ref.get().await()
        if (!d.exists()) return null
        val j = JSONObject(d.getString("j") ?: return null)
        if (j.optInt("ok") != 1) return null
        val n = j.optInt("n", 1)
        val ch = ref.collection("c").get().await().documents.sortedBy { it.getLong("i") ?: 0L }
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
            val r = down(uid, id) ?: InkLive.cur?.code?.let { down(db.document("live/$it/media/$id")) } ?: return false
            AudioStore.file(c, id).writeBytes(r.first)
            val j = r.second; j.put("k", j.optString("k", "a"))
            AudioStore.saveMeta(c, id, j); true
        } catch (e: Exception) { false }
    }

    /** Replays are saved as id + ".rp" in the account. */
    suspend fun ensureRp(c: Context, uid: String, id: String): Boolean {
        if (AudioStore.hasRp(c, id)) return true
        return try {
            val r = down(uid, "$id.rp") ?: InkLive.cur?.code?.let { down(db.document("live/$it/media/$id.rp")) } ?: return false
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
    /** The take so far. It is a streaming AAC file, so it can be played back while the recording is paused. */
    val file: File? get() = out
    /** Turns the streaming file into a normal .m4a without re-encoding (so nothing is lost). */
    private fun remuxed(ctx: Context, f: File): File { val o = File(ctx.cacheDir, "rec-${System.currentTimeMillis()}.m4a"); return if (AudioEd.remux(f, o)) { f.delete(); o } else { o.delete(); f } }
    private var seg = 0L
    private var acc = 0L
    private var app: Context? = null
    private val h = Handler(Looper.getMainLooper())
    val flags = ArrayList<Float>()
    /** when the recorder really ran: [wallStartMs, wallEndMs (-1 while running), rawStartSec] */
    private val ws = ArrayList<DoubleArray>()
    /** How loud the voice was every 40 ms while recording (0..1), so the Studio can draw the waveform live. Entry i is always time i × 40 ms (it catches up when the phone is busy). */
    val levels = ArrayList<Float>()
    var lvTick by mutableStateOf(0)
    private val lv = object : Runnable { override fun run() { if (st == "idle") return; if (st == "rec") { val a = try { mr?.maxAmplitude ?: 0 } catch (e: Exception) { 0 }; val v = minOf(1f, a / 32768f); val want = maxOf(levels.size + 1, (elapsed() / 40).toInt()); while (levels.size < want) levels.add(v); lvTick++ }; h.postDelayed(this, 40) } }
    /** The note editor hooks in here to put the finished recording on the page. */
    var listener: ((RecResult) -> Boolean)? = null
    var onStopped: ((RecResult) -> Unit)? = null
    var onStarted: ((RecTarget) -> Unit)? = null

    fun elapsed(): Long = acc + if (st == "rec") System.currentTimeMillis() - seg else 0L
    private val loop = object : Runnable { override fun run() { if (st == "idle") return; tick = System.currentTimeMillis(); if (elapsed() >= 600000) { app?.let { stop(it) }; return }; h.postDelayed(this, 250) } }

    fun start(c: Context, t: RecTarget): Boolean {
        if (st != "idle") return false
        val ctx = c.applicationContext; app = ctx
        val f = File(ctx.cacheDir, "rec-${System.currentTimeMillis()}.aac")
        val q = InkSet.audioQ(ctx)
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC); r.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS); r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1); r.setAudioSamplingRate(if (q == "l") 22050 else 44100); r.setAudioEncodingBitRate(when (q) { "h" -> 128000; "l" -> 24000; else -> 64000 })
            r.setOutputFile(f.absolutePath); r.prepare()
            ContextCompat.startForegroundService(ctx, Intent(ctx, RecService::class.java))
            r.start()
        } catch (e: Exception) { try { r.release() } catch (x: Exception) { }; ctx.stopService(Intent(ctx, RecService::class.java)); return false }
        mr = r; out = f; target = t; acc = 0; seg = System.currentTimeMillis(); flags.clear(); st = "rec"
        ws.clear(); ws.add(doubleArrayOf(seg.toDouble(), -1.0, 0.0))
        pc.clear(); val p0 = floatArrayOf(0f, -1f); pc.add(p0); cur = p0; hist.clear(); pcSet = false
        h.removeCallbacks(loop); h.post(loop)
        levels.clear(); lvTick = 0; h.removeCallbacks(lv); h.post(lv)
        onStarted?.invoke(t)
        return true
    }

    private var togRetry = false
    fun pause() {
        val r = mr ?: return
        try {
            if (st == "rec") { r.pause(); acc += System.currentTimeMillis() - seg; st = "pause"; closeAll(); ws.lastOrNull()?.let { if (it[1] < 0) it[1] = System.currentTimeMillis().toDouble() } }
            else if (st == "pause") { if (!pcSet) contEnd(now()); pcSet = false; try { r.resume() } catch (e: Exception) { pcSet = true; throw e }; seg = System.currentTimeMillis(); st = "rec"; ws.add(doubleArrayOf(seg.toDouble(), -1.0, acc / 1000.0)) }
            togRetry = false
        } catch (e: Exception) {
            // the microphone was not ready yet (a very quick tap): try the same tap once more instead of ignoring it
            if (!togRetry) { togRetry = true; h.postDelayed({ pause() }, 160) } else togRetry = false
        }
        tick = System.currentTimeMillis()
    }

    fun flag() { if (st != "idle") { flags.add(vEnd()); tick = System.currentTimeMillis() } }

    /** Stops, keeps the file and tells the editor (or saves straight to the page when no editor is open). */
    /** Takes being joined after a retake, replace or insert (a few seconds of work in the background). */
    var joining by mutableStateOf(false)
    fun stop(c: Context): RecResult? {
        val r = mr ?: return null; val t = target ?: return null; val f = out ?: return null
        val ctx = c.applicationContext
        closeAll()
        if (st == "rec") acc += System.currentTimeMillis() - seg
        ws.lastOrNull()?.let { if (it[1] < 0) it[1] = System.currentTimeMillis().toDouble() }
        val pcs = if (!t.rp && edited()) pc.map { it.copyOf() } else null
        val sy = try { Sy.build(ws.map { it.copyOf() }, pcs) } catch (e: Exception) { emptyList() }
        val dur = maxOf(1, Math.round(acc / 1000.0).toInt())
        try { r.stop() } catch (e: Exception) { }
        try { r.release() } catch (e: Exception) { }
        mr = null; st = "idle"; h.removeCallbacks(loop); h.removeCallbacks(lv); acc = 0
        ctx.stopService(Intent(ctx, RecService::class.java))
        val fl = flags.toList()
        if (pcs != null) {
            joining = true
            val ws0 = ws.map { it.copyOf() }
            val br = when (InkSet.audioQ(ctx)) { "h" -> 128000; "l" -> 24000; else -> 64000 }
            AudioSync.scope.launch {
                val tmp = File(ctx.cacheDir, "join-${System.currentTimeMillis()}.m4a")
                val d2 = try { AudioJoin.join(f, pcs, tmp, br) } catch (e: Exception) { null }
                h.post { joining = false; if (d2 != null) { f.delete(); finish(ctx, t, tmp, d2, fl, sy) } else finish(ctx, t, remuxed(ctx, f), dur, fl, Sy.build(ws0, null)) }
            }
            return null
        }
        return finish(ctx, t, remuxed(ctx, f), dur, fl, sy)
    }
    private fun finish(ctx: Context, t: RecTarget, f: File, dur: Int, fl: List<Float>, sy: List<DoubleArray> = emptyList()): RecResult? {
        val id = InkRepo.newId() + InkRepo.newId().take(4)
        val dest = AudioStore.file(ctx, id)
        try { f.copyTo(dest, true); f.delete() } catch (e: Exception) { return null }
        val m = JSONObject().put("mime", "audio/mp4").put("dur", dur).put("ts", System.currentTimeMillis()).put("k", "a").put("note", t.note).put("size", dest.length())
        m.put("name", t.label.ifEmpty { "Voice" })
        if (fl.isNotEmpty()) m.put("flags", JSONArray(fl.map { Math.round(it * 10f) / 10.0 }))
        if (sy.isNotEmpty()) m.put("sy", Sy.json(sy))
        AudioStore.saveMeta(ctx, id, m)
        val res = RecResult(id, m, t, fl)
        val handled = try { listener?.invoke(res) == true } catch (e: Exception) { false }
        if (!handled) AudioSync.attachDirect(ctx, res)
        AudioSync.upload(ctx, t.uid, id)
        onStopped?.invoke(res)
        return res
    }

    // ---- the recording as pieces: [from, to] stretches of the raw take in seconds (to = -1 while recording), so you can retake, replace or insert before saving
    val pc = ArrayList<FloatArray>()
    var cur: FloatArray? = null
    private val hist = ArrayList<Triple<List<FloatArray>, List<Float>, Int>>()
    private var pcSet = false
    val canUndo get() = hist.isNotEmpty()
    fun now() = elapsed() / 1000f
    fun len(p: FloatArray) = if (p[1] < 0) now() - p[0] else p[1] - p[0]
    fun vTotal(): Float { if (st == "rec") ow(); var a = 0f; for (p in pc) a += len(p); return a }
    fun vEnd(): Float { if (st == "rec") ow(); var a = 0f; for (p in pc) { a += len(p); if (p === cur) return a }; return a }
    fun vRaw(tv: Float): Float { var a = 0f; for (p in pc) { val l = len(p); if (tv < a + l) return p[0] + (tv - a); a += l }; return -1f }
    private fun snap() { hist.add(Triple(pc.map { it.copyOf() }, flags.toList(), pc.indexOfFirst { it === cur })); if (hist.size > 40) hist.removeAt(0) }
    private fun closeAll() { val n = now(); for (p in pc) if (p[1] < 0) p[1] = n; owEnd() }
    // while replacing, the old audio right after the new take gets shorter by exactly what has been recorded, so the waveform shows the change live
    private var owN: FloatArray? = null; private var owV = 0f; private val owTail = ArrayList<FloatArray>()
    private var owT = 0L
    private fun ow(force: Boolean = false) {
        val n = owN ?: return
        if (!force && n[1] < 0) { val t = System.nanoTime(); if (t - owT < 8_000_000L) return; owT = t }
        val i = pc.indexOfFirst { it === n }; if (i < 0) { owN = null; return }
        var c = (if (n[1] < 0) now() else n[1]) - n[0]; val t = ArrayList<FloatArray>()
        for (p in owTail) { val l = p[1] - p[0]; if (c >= l - .001f) { c -= l; continue }; t.add(floatArrayOf(p[0] + c, p[1])); c = 0f }
        while (pc.size > i + 1) pc.removeAt(pc.size - 1); pc.addAll(t)
    }
    private fun owEnd() { val n = owN ?: return; ow(true); val a = owV; val b = a + ((if (n[1] < 0) now() else n[1]) - n[0]); flags.removeAll { it in a..b }; owN = null; owTail.clear() }
    private fun edited(): Boolean = pc.size > 1 || (pc.isNotEmpty() && (pc[0][0] > .02f || Math.abs(len(pc[0]) - acc / 1000f) > .08f))
    /** where the last sentence started: the last quiet stretch (0.6 s, else 0.3 s) in the last 30 s; with no pause it goes back 5 s */
    private fun retakeRaw(): Float {
        val L = levels; val th = .025f; val lo = maxOf(0, L.size - 750)
        for (need in intArrayOf(15, 8)) {
            var i = L.size - 1; while (i >= lo && L[i] < th) i--
            var q = 0; var fnd = -1
            while (i >= lo) { if (L[i] < th) { q++; if (q >= need) { fnd = i + q; break } } else q = 0; i-- }
            if (fnd >= 0) return fnd * .04f
        }
        return maxOf(0, L.size - 125) * .04f
    }
    /** Retake: throws away the sentence you are saying and keeps recording from where it started. Returns that point, or -1. */
    fun retake(): Float {
        val c = cur ?: return -1f; if (st != "rec") return -1f
        val rr = maxOf(retakeRaw(), c[0]); snap()
        val vs = vEnd() - len(c); val v = vs + (rr - c[0])
        val idx = pc.indexOfFirst { it === c }
        val n = floatArrayOf(now(), -1f)
        if (rr - c[0] < .05f) { pc.removeAt(idx); pc.add(idx, n) } else { c[1] = rr; pc.add(idx + 1, n) }
        cur = n; flags.removeAll { it > v }; tick = System.currentTimeMillis(); return v
    }
    /** After a pause: "end" carries on at the end, "rep" replaces everything after V, "ins" inserts at V. */
    fun resume(mode: String, V: Float) {
        if (st != "pause") return
        val n0 = now(); snap(); pcSet = true
        owN = null; owTail.clear()
        if (mode == "rep") {
            // Replace from here writes over only as much as you record: 15 to 20 s of a 30 s take changes those 5 s, and 20 to 30 s stays
            var a = 0f; val head = ArrayList<FloatArray>(); val tail = ArrayList<FloatArray>()
            for (p in pc) { val l = len(p)
                if (a + l <= V + .001f) head.add(p) else if (a >= V - .001f) tail.add(p.copyOf())
                else { val c = V - a; if (c > .02f) head.add(floatArrayOf(p[0], p[0] + c)); tail.add(floatArrayOf(p[0] + c, p[1])) }
                a += l }
            val n = floatArrayOf(n0, -1f)
            pc.clear(); pc.addAll(head); pc.add(n); pc.addAll(tail); cur = n
            owN = n; owV = V; for (t in tail) owTail.add(t.copyOf())
        } else if (mode == "ins") {
            var a = 0f; var k = -1; var cut = 0f
            for (i in pc.indices) { val l = len(pc[i]); if (V < a + l - .001f) { k = i; cut = V - a; break }; a += l }
            val n = floatArrayOf(n0, -1f)
            if (k < 0) pc.add(n) else { val p = pc[k]; val r = p[0] + cut; if (cut < .02f) pc.add(k, n) else { val tail = floatArrayOf(r, p[1]); p[1] = r; pc.add(k + 1, n); pc.add(k + 2, tail) } }
            cur = n
        } else contEnd(n0)
        pause()
    }
    private fun contEnd(n0: Float) { val last = pc.lastOrNull(); if (last != null && last === cur && Math.abs(last[1] - n0) < .002f) last[1] = -1f else { val n = floatArrayOf(n0, -1f); pc.add(n); cur = n } }
    fun undo(): Boolean {
        val h0 = hist.removeLastOrNull() ?: return false
        owN = null; owTail.clear()
        pc.clear(); pc.addAll(h0.first); flags.clear(); flags.addAll(h0.second)
        val n = now(); for (p in pc) if (p[1] < 0) p[1] = n
        cur = pc.getOrNull(h0.third) ?: pc.lastOrNull(); tick = System.currentTimeMillis(); return true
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


/** Joins the kept pieces of a recording into a new .m4a: decode to sound, cut, fade each join for 12 ms so there is no click, encode again. Returns the length in seconds. */
object AudioJoin {
    fun join(src: File, pcs: List<FloatArray>, out: File, bitrate: Int): Int? {
        val ex = android.media.MediaExtractor()
        var sr = 44100; var pcm: ShortArray
        try {
            ex.setDataSource(src.absolutePath)
            var ti = -1; var fmt: android.media.MediaFormat? = null
            for (i in 0 until ex.trackCount) { val tf = ex.getTrackFormat(i); if ((tf.getString(android.media.MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { ti = i; fmt = tf; break } }
            if (ti < 0 || fmt == null) return null
            ex.selectTrack(ti)
            val dec = android.media.MediaCodec.createDecoderByType(fmt.getString(android.media.MediaFormat.KEY_MIME)!!)
            dec.configure(fmt, null, null, 0); dec.start()
            if (fmt.containsKey(android.media.MediaFormat.KEY_SAMPLE_RATE)) sr = fmt.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
            var ch = if (fmt.containsKey(android.media.MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT) else 1
            val info = android.media.MediaCodec.BufferInfo(); var inDone = false; var outDone = false
            var buf = ShortArray(sr * 10); var n = 0
            while (!outDone) {
                if (!inDone) { val ii = dec.dequeueInputBuffer(5000); if (ii >= 0) { val ib = dec.getInputBuffer(ii)!!; val sz = ex.readSampleData(ib, 0); if (sz < 0) { dec.queueInputBuffer(ii, 0, 0, 0, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true } else { dec.queueInputBuffer(ii, 0, sz, ex.sampleTime, 0); ex.advance() } } }
                val oi = dec.dequeueOutputBuffer(info, 5000)
                if (oi >= 0) {
                    val ob = dec.getOutputBuffer(oi)
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset); ob.limit(info.offset + info.size)
                        val sb = ob.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer(); val tot = sb.remaining(); var i = 0
                        while (i + ch <= tot) { var v = 0; for (c in 0 until ch) v += sb.get(i + c).toInt(); if (n == buf.size) buf = buf.copyOf(n * 2); buf[n++] = (v / ch).toShort(); i += ch }
                    }
                    dec.releaseOutputBuffer(oi, false)
                    if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                } else if (oi == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = dec.outputFormat
                    if (of.containsKey(android.media.MediaFormat.KEY_SAMPLE_RATE)) sr = of.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
                    if (of.containsKey(android.media.MediaFormat.KEY_CHANNEL_COUNT)) ch = of.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
            try { dec.stop() } catch (e: Exception) { }; try { dec.release() } catch (e: Exception) { }
            pcm = buf.copyOf(n)
        } finally { try { ex.release() } catch (e: Exception) { } }
        // keep the pieces, in order, with short fades at every join
        val F = (sr * .012f).toInt(); val parts = ArrayList<IntArray>()
        for (p in pcs) { val a = maxOf(0, Math.round(p[0] * sr)); val b = minOf(pcm.size, Math.round(p[1] * sr)); if (b > a) parts.add(intArrayOf(a, b)) }
        val total = parts.sumOf { it[1] - it[0] }; if (total <= 0) return null
        val o = ShortArray(total); var w = 0
        for (q in parts) {
            val len = q[1] - q[0]; System.arraycopy(pcm, q[0], o, w, len)
            for (k in 0 until minOf(F, len / 2)) { val g = k.toFloat() / F; o[w + k] = (o[w + k] * g).toInt().toShort(); o[w + len - 1 - k] = (o[w + len - 1 - k] * g).toInt().toShort() }
            w += len
        }
        // encode as AAC in an .m4a, like the recorder does
        val mf = android.media.MediaFormat.createAudioFormat("audio/mp4a-latm", sr, 1)
        mf.setInteger(android.media.MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        mf.setInteger(android.media.MediaFormat.KEY_BIT_RATE, bitrate); mf.setInteger(android.media.MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        val enc = android.media.MediaCodec.createEncoderByType("audio/mp4a-latm")
        enc.configure(mf, null, null, android.media.MediaCodec.CONFIGURE_FLAG_ENCODE); enc.start()
        val mux = android.media.MediaMuxer(out.absolutePath, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1; var started = false; var pos = 0; var inDone = false; val info = android.media.MediaCodec.BufferInfo()
        try {
            while (true) {
                if (!inDone) {
                    val ii = enc.dequeueInputBuffer(10000)
                    if (ii >= 0) {
                        val ib = enc.getInputBuffer(ii)!!; ib.clear()
                        val k = minOf(ib.capacity() / 2, total - pos)
                        val pts = pos.toLong() * 1_000_000L / sr
                        if (k <= 0) { enc.queueInputBuffer(ii, 0, 0, pts, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { ib.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().put(o, pos, k); enc.queueInputBuffer(ii, 0, k * 2, pts, 0); pos += k }
                    }
                }
                val oi = enc.dequeueOutputBuffer(info, 10000)
                if (oi == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = mux.addTrack(enc.outputFormat); mux.start(); started = true }
                else if (oi >= 0) {
                    val ob = enc.getOutputBuffer(oi)
                    if (info.flags and android.media.MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (ob != null && info.size > 0 && started) { ob.position(info.offset); ob.limit(info.offset + info.size); mux.writeSampleData(track, ob, info) }
                    enc.releaseOutputBuffer(oi, false)
                    if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            try { enc.stop() } catch (e: Exception) { }; try { enc.release() } catch (e: Exception) { }
            try { if (started) mux.stop() } catch (e: Exception) { }; try { mux.release() } catch (e: Exception) { }
        }
        return if (out.exists() && out.length() > 0) maxOf(1, Math.round(total.toFloat() / sr)) else null
    }
}
