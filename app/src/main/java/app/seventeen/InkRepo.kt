package app.seventeen

import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.async
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

/** Ink notes live in the same Firestore collections as the website: users/<uid>/ink_nodes and ink_pages, each document is {j: json text, ts, by}. */
object InkRepo {
    /** website auL/setAu: a voice marker keeps its recordings in "cl", any other thing in "au" */
    fun auList(o: JSONObject): List<String> { val a = o.optJSONArray(if (o.optString("t") == "vo") "cl" else "au") ?: return emptyList(); return (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() } }
    fun setAu(o: JSONObject, l: List<String>) { val k = if (o.optString("t") == "vo") "cl" else "au"; if (l.isEmpty() && k == "au") o.remove("au") else o.put(k, org.json.JSONArray(l)) }

    private val db get() = FirebaseFirestore.getInstance()
    private fun nodes(uid: String) = db.collection("users").document(uid).collection("ink_nodes")
    private fun pages(uid: String) = db.collection("users").document(uid).collection("ink_pages")
    val BY = "android-" + newId()

    /**
     * Sync an offline note now, with the same rules as the website: every thing is compared three ways (base = how the note looked the last time
     * this device was in step with the cloud, this device, the cloud). Deleted here and untouched there = deleted; changed on one side = that change;
     * new on either side = kept; changed on both, or new things from both landing on top of each other = the cloud's version goes on a "conflict copy"
     * page right after. A thing lives on one page only. Returns the merged note, or null if the cloud could not be reached (the writing stays safe here).
     */
    suspend fun offSync(uid: String, note: JSONObject, goOn: Boolean): JSONObject? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val nid = note.optString("id"); InkOff.lastCf = 0; PageWrite.idle()
        try { kotlinx.coroutines.coroutineScope {
            val src = com.google.firebase.firestore.Source.SERVER
            val ln = InkOff.readNode(nid) ?: note
            // the note and all its pages are asked for at the same moment, so a long note takes as long as one page
            fun ask(id: String) = async { val ps = pages(uid).document(id).get(src).await(); if (ps.exists()) ps.getString("j")?.let { JSONObject(it) } else null }
            val asked = HashMap<String, kotlinx.coroutines.Deferred<JSONObject?>>()
            ln.optJSONArray("pg")?.let { a -> for (i in 0 until a.length()) { val id = a.optString(i); if (id.isNotEmpty() && !asked.containsKey(id)) asked[id] = ask(id) } }
            val rd = nodes(uid).document(nid).get(src).await().getString("j")?.let { try { JSONObject(it) } catch (e: Exception) { null } }
            val bn = InkOff.readBaseNode(nid); val dirty = InkOff.dirty(nid)
            fun ids(o: JSONObject?): List<String> { val a = o?.optJSONArray("pg") ?: return emptyList(); return (0 until a.length()).map { a.optString(it) } }
            val LL = ids(ln); val RL = ids(rd); val BL = if (bn != null) ids(bn) else null
            if (rd != null && rd.has("bin") && !rd.isNull("bin") && rd.optLong("bin") != 0L && !dirty) { InkOff.clear(nid, LL + RL); InkOff.clearBase(nid, LL + RL); InkOff.remove(nid); return@coroutineScope rd }
            val rp = HashMap<String, JSONObject>(); val bp = HashMap<String, JSONObject>(); val lp = HashMap<String, JSONObject>()
            for (id in RL) if (!asked.containsKey(id)) asked[id] = ask(id)
            for (id in LinkedHashSet(LL + RL)) {
                // a cloud page that cannot be read stops the sync (nothing is lost; try again later) instead of the page being left out of the note
                if (RL.contains(id)) asked[id]?.await()?.let { rp[id] = it }
                InkOff.readBasePage(id)?.let { bp[id] = it }
                // what this device has: its offline copy, or (untouched here) the base it last saw, or the cloud copy
                (InkOff.readPage(id) ?: bp[id] ?: rp[id])?.let { lp[id] = it }
            }
            val res = ArrayList<String>()
            for (id in LL) { if (BL != null && BL.contains(id) && !RL.contains(id) && rd != null && InkOff.pgSame(lp[id], bp[id])) continue; res.add(id) }
            for ((i, id) in RL.withIndex()) {
                if (res.contains(id)) continue
                if (BL != null && BL.contains(id) && InkOff.pgSame(rp[id], bp[id])) continue
                var at = 0; for (j in i - 1 downTo 0) { val k = res.indexOf(RL[j]); if (k >= 0) { at = k + 1; break } }
                res.add(at, id)
            }
            val out = ArrayList<JSONObject>(); val seen = HashSet<String>()
            for (id in res) {
                val l0 = lp[id]; val b0 = bp[id]; val r0 = rp[id]
                // nobody else changed this page since the last sync: what is here is right as it is. Not touched here: the cloud's page is right as it is. Only when both changed is everything compared.
                val m: Pair<JSONObject?, List<JSONObject>> = if (l0 != null && b0 != null && r0 != null && b0.optLong("ts") == r0.optLong("ts")) JSONObject(l0.toString()) to emptyList()
                    else if (l0 != null && b0 != null && r0 != null && !InkOff.pageDirty(nid, id)) JSONObject(r0.toString()) to emptyList() else InkOff.merge3(b0, l0, r0)
                val p = m.first ?: continue
                p.put("n", nid); val a = p.optJSONArray("o") ?: JSONArray(); val keep = JSONArray()
                for (k in 0 until a.length()) { val o = a.optJSONObject(k) ?: continue; if (seen.add(o.optString("id"))) keep.put(o) }
                p.put("o", keep); out.add(p)
                if (m.second.isNotEmpty()) { InkOff.lastCf++; out.add(InkOff.cfPage(p, rp[id]?.optJSONArray("o")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }?.takeIf { it.isNotEmpty() } ?: m.second, nid)) }
            }
            if (out.isEmpty() && (LL.isNotEmpty() || RL.isNotEmpty())) throw Exception("nothing to keep")
            val base = if (rd != null && rd.optLong("ts") > ln.optLong("ts")) JSONObject(rd.toString()) else JSONObject(ln.toString())
            if (dirty) { base.remove("bin"); base.remove("bg") }
            base.put("pg", JSONArray(out.map { it.getString("id") }))
            base.put("ts", maxOf(System.currentTimeMillis(), ln.optLong("ts") + 1, (rd?.optLong("ts") ?: 0L) + 1))
            // only the pages that really differ from the cloud are sent, all in one go together with the note
            val snd = ArrayList<Triple<String, String, Long>>()
            for (p in out) {
                val id = p.getString("id"); val r0 = rp[id]
                if (r0 != null && same(r0, p)) { p.put("ts", r0.optLong("ts")); continue }
                val ts = max(System.currentTimeMillis(), p.optLong("ts", 0) + 1); p.put("ts", ts); snd.add(Triple(id, fit(p), ts))
            }
            val nodeMap = mapOf("j" to base.toString(), "ts" to base.optLong("ts"), "by" to BY)
            if (snd.size < 400 && snd.sumOf { it.second.length } < 7000000) {
                val b = db.batch(); for ((id, j, ts) in snd) { Wq.add(); b.set(pages(uid).document(id), mapOf("j" to j, "ts" to ts, "by" to BY)) }
                Wq.add(); b.set(nodes(uid).document(nid), nodeMap); b.commit().await()
            } else {
                snd.map { (id, j, ts) -> async { Wq.add(); pages(uid).document(id).set(mapOf("j" to j, "ts" to ts, "by" to BY)).await() } }.forEach { it.await() }
                Wq.add(); nodes(uid).document(nid).set(nodeMap).await()
            }
            val all = LinkedHashSet(LL + RL + out.map { it.getString("id") }).toList()
            // what was written while the sync was running is kept, and waits for the next one
            PageWrite.idle(); val late = ArrayList<JSONObject>()
            for (p in out) {
                val id = p.getString("id"); val was = lp[id] ?: continue; val nw = InkOff.readPage(id) ?: continue; if (nw.optLong("ts") == was.optLong("ts")) continue
                val had = HashSet<String>(); was.optJSONArray("o")?.let { a -> for (k in 0 until a.length()) had.add(a.optJSONObject(k)?.optString("id") ?: "") }
                val q = JSONObject(p.toString()); val qa = q.optJSONArray("o") ?: JSONArray().also { q.put("o", it) }; var any = false
                nw.optJSONArray("o")?.let { a -> for (k in 0 until a.length()) { val o = a.optJSONObject(k) ?: continue; if (!had.contains(o.optString("id"))) { qa.put(o); any = true } } }
                if (any) { q.put("ts", max(System.currentTimeMillis(), p.optLong("ts") + 1)); late.add(q) }
            }
            InkOff.clear(nid, all)
            if (goOn) { InkOff.remove(nid); InkOff.clearBase(nid, all) } else { InkOff.clearBase(nid, all); out.forEach { InkOff.saveBasePage(it) }; InkOff.saveBaseNode(base) }
            for (q in late) { val j = fit(q); if (goOn) { Wq.add(); setPageText(uid, q.getString("id"), j, q.optLong("ts"), {}, {}) } else InkOff.savePageText(nid, q.getString("id"), j) }
            base
        } } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException && !isActive) throw e; null }
    }
    /** the same page apart from the time it was saved */
    private fun same(a: JSONObject, b: JSONObject): Boolean {
        if (a.length() != b.length()) return false
        for (k in a.keys()) { if (k == "ts") continue; if (!b.has(k) || a.get(k).toString() != b.get(k).toString()) return false }
        return true
    }
    /** switching a note to Offline: what it looks like now (in step with the cloud) becomes its base */
    suspend fun offStart(uid: String, note: JSONObject, ids: List<String>) {
        kotlinx.coroutines.coroutineScope { ids.map { id -> async(kotlinx.coroutines.Dispatchers.IO) { try { loadPage(uid, id, fast = true)?.let { InkOff.saveBasePage(it) } } catch (e: Exception) { } } }.forEach { it.await() } }
        InkOff.saveBaseNode(note); InkOff.add(note.optString("id"))
    }

    fun pageDoc(uid: String, id: String) = pages(uid).document(id)
    fun nodeDoc(uid: String, id: String) = nodes(uid).document(id)
    fun opsCol(uid: String) = db.collection("users").document(uid).collection("ink_ops")

    /** Presence (same as the website's ink_here): a stroke is streamed only while another of your devices has this same note open, because nobody else would read it. */
    object Pres {
        private val peers = HashMap<String, Pair<String, Long>>()
        @Volatile var ok = false
        fun peerOn(noteId: String): Boolean {
            if (!ok) return true
            val t = System.currentTimeMillis()
            synchronized(peers) { return peers.any { (k, v) -> k != BY && v.first == noteId && t - v.second < 720000 } }
        }
        fun here(uid: String) = InkRepo.db.collection("users").document(uid).collection("ink_here")
        fun set(uid: String, noteId: String?) {
            try {
                val r = here(uid).document(BY)
                if (noteId != null) r.set(hashMapOf("n" to noteId, "ts" to System.currentTimeMillis(), "by" to BY)) else r.delete()
            } catch (e: Exception) { }
        }
        fun listen(uid: String): com.google.firebase.firestore.ListenerRegistration {
            return here(uid).addSnapshotListener { sn, err ->
                if (sn == null || err != null) { ok = false; return@addSnapshotListener }
                ok = true
                for (c in sn.documentChanges) {
                    val id = c.document.id
                    if (c.type == com.google.firebase.firestore.DocumentChange.Type.REMOVED) { synchronized(peers) { peers.remove(id) }; continue }
                    val ts = c.document.getLong("ts") ?: 0L
                    synchronized(peers) { peers[id] = (c.document.getString("n") ?: "") to ts }
                    if (id != BY && System.currentTimeMillis() - ts > 3600000) c.document.reference.delete()
                }
            }
        }
        fun clear() { synchronized(peers) { peers.clear() }; ok = false }
    }

    /** A live message for your other devices: a stroke, or a piece of one that is still being drawn. They remove it after a minute. */
    fun sendOp(uid: String, noteId: String, pageId: String, sid: String?, json: String) {
        if (json.length > 150000 || Wq.level() > 1 || !Pres.peerOn(noteId)) return
        val m = hashMapOf<String, Any>("n" to noteId, "pg" to pageId, "j" to json, "by" to BY, "ts" to System.currentTimeMillis())
        if (sid != null) m["sid"] = sid
        val d = opsCol(uid).document()
        Wq.add(); d.set(m)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ d.delete() }, 60000)
    }

    /** the website's folder colours and its pick for a folder with none: PAS[parseInt(id, 36) % 6], worked out exactly as the browser does */
    val PAS = listOf("#dceeb1", "#c5b0f4", "#f4ecd6", "#efd4d4", "#c8e6cd", "#f3c9b6")
    fun jsInt36(id: String): Double {
        var r = 0.0; var i = 0; val t = id.trim(); var any = false
        if (t.isEmpty()) return Double.NaN
        var done = false
        while (!done) {
            var part = 0L; var mul = 1L
            while (true) {
                if (i >= t.length) { done = true; break }
                val d = Character.digit(t[i], 36); if (d < 0) { done = true; break }
                val m = mul * 36; if (m > 0xFFFFFFFFL / 36) break
                part = part * 36 + d; mul = m; any = true; i++
            }
            r = r * mul.toDouble() + part.toDouble()
        }
        return if (any) r else Double.NaN
    }
    fun pasFor(id: String): String { val v = jsInt36(id); if (v.isNaN()) return PAS[0]; val k = (v % 6.0).toInt(); return PAS[k.coerceIn(0, 5)] }
    fun newId(): String { val c = "0123456789abcdefghijklmnopqrstuvwxyz"; return (1..8).map { c[(Math.random() * c.length).toInt()] }.joinToString("") }

    fun nodesCol(uid: String) = nodes(uid)
    /** website lzCloud: the laser also shows on your other devices that have the same note open */
    fun laserCol(uid: String) = db.collection("users").document(uid).collection("ink_laser")
    private var lzQ = 0
    fun sendLaser(uid: String, noteId: String, op: JSONObject) {
        val n = lzQ++
        laserCol(uid).document(BY + "_" + (n % 12)).set(hashMapOf("j" to op.toString(), "ts" to System.currentTimeMillis(), "by" to BY, "q" to System.currentTimeMillis() * 100 + n % 100, "n" to noteId))
    }
    fun parseNodes(docs: List<com.google.firebase.firestore.DocumentSnapshot>): List<JSONObject> = docs.mapNotNull { d ->
        try { val o = JSONObject(d.getString("j") ?: return@mapNotNull null); if (!o.has("id")) o.put("id", d.id); o } catch (e: Exception) { null }
    }
    fun isBin(o: JSONObject) = o.has("bin") && !o.isNull("bin") && o.optLong("bin", 0) != 0L

    /** every note and folder, with this device's Offline copies on top (a new notebook starts Offline, so it is only on this phone until synced);
     *  a slow or missing connection falls back to this phone's copy instead of failing */
    suspend fun listNodes(uid: String): List<JSONObject> {
        val docs = try { kotlinx.coroutines.withTimeout(9000) { nodes(uid).get().await() } }
            catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e; nodes(uid).get(com.google.firebase.firestore.Source.CACHE).await() }
        return InkOff.overlay(parseNodes(docs.documents)).filter { !isBin(it) }
    }

    suspend fun deleteNodeDoc(uid: String, id: String) { nodes(uid).document(id).delete().await() }
    suspend fun deletePageDoc(uid: String, id: String) { pages(uid).document(id).delete().await() }

    /** Opens a page at once from this phone's copy (like the website reads its own storage first); the page's live listener then brings in
     *  anything newer from the account. Only a page this phone has never seen waits for the network. */
    /** pages read ahead while the library is on screen, so tapping a note opens it without waiting (taken out when used, so an open note owns its copy) */
    private val ahead = LinkedHashMap<String, Pair<Long, JSONObject>>()
    private val aheadBusy = HashSet<String>()
    private val aheadScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    fun prefetch(uid: String, ids: List<String>) {
        for (id in ids.take(10)) {
            if (id.isEmpty()) continue
            // an entry that has waited a while is read again, so a note you come back to is always ready (before, a stale entry blocked the refresh and the tap fell back to the slow read)
            val go = synchronized(ahead) { val old = ahead[id]; (old == null || System.currentTimeMillis() - old.first > 120000) && aheadBusy.add(id) }
            if (!go) continue
            aheadScope.launch {
                try {
                    val c = pages(uid).document(id).get(com.google.firebase.firestore.Source.CACHE).await()
                    val cj = c.getString("j")
                    if (c.exists() && cj != null) { val o = JSONObject(cj); synchronized(ahead) { ahead[id] = System.currentTimeMillis() to o; while (ahead.size > 10) ahead.remove(ahead.keys.first()) } }
                } catch (e: Exception) { } finally { synchronized(ahead) { aheadBusy.remove(id) } }
            }
        }
    }

    suspend fun loadPage(uid: String, id: String, fast: Boolean = false): JSONObject? {
        InkLive.page(id)?.let { return it } // a page of a running live session has one copy that everything shares
        PageWrite.idle() // a page that is just being stored is read after that, never before
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            InkOff.readPage(id) ?: InkOff.readJournal(id)?.let { jn ->
                // the app was closed before this page's last writing went to the cloud: send it now, unless the cloud copy is newer
                val ct = try { kotlinx.coroutines.withTimeout(5000) { pages(uid).document(id).get().await() }.getLong("ts") ?: 0L } catch (e: kotlinx.coroutines.TimeoutCancellationException) { 0L } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { 0L }
                InkOff.dropJournal(id)
                if (jn.optLong("ts") > ct && jn.has("o")) { setPageText(uid, id, fit(jn), jn.optLong("ts"), {}, {}); jn } else null
            }
        }?.let { return it }
        if (fast) {
            // a read that is already under way is waited for (a few ms) instead of starting a second, slower one
            var waited = 0
            while (waited < 2500 && synchronized(ahead) { aheadBusy.contains(id) && !ahead.containsKey(id) }) { kotlinx.coroutines.delay(10); waited += 10 }
            val hit = synchronized(ahead) { ahead.remove(id) }
            if (hit != null && System.currentTimeMillis() - hit.first < 600000) return hit.second
        }
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (fast) try {
                val c = pages(uid).document(id).get(com.google.firebase.firestore.Source.CACHE).await()
                val cj = c.getString("j")
                if (c.exists() && cj != null) return@withContext try { JSONObject(cj) } catch (e: Exception) { null }
            } catch (e: Exception) { }
            // the cloud read can hang on a weak signal or while the connection is still coming up: give it 9 s, then use this phone's own copy
            val d = try { kotlinx.coroutines.withTimeout(9000) { pages(uid).document(id).get().await() } }
                catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    val c = try { pages(uid).document(id).get(com.google.firebase.firestore.Source.CACHE).await() } catch (x: Exception) { null }
                    val cj = c?.takeIf { it.exists() }?.getString("j")
                    if (cj != null) return@withContext try { JSONObject(cj) } catch (x: Exception) { null }
                    // the copy kept when the note went Offline
                    InkOff.readBasePage(id)?.let { return@withContext it }
                    throw Exception("Could not reach the cloud")
                }
            val j = d.getString("j") ?: return@withContext InkOff.readBasePage(id)
            try { JSONObject(j) } catch (e: Exception) { null }
        }
    }

    suspend fun putNode(uid: String, n: JSONObject) {
        val ts = max(System.currentTimeMillis(), n.optLong("ts", 0) + 1); n.put("ts", ts)
        if (InkOff.isOff(n.optString("id"))) { InkOff.saveNode(n); return }
        putNodeCloud(uid, n)
    }
    private suspend fun putNodeCloud(uid: String, n: JSONObject) {
        val ts = n.optLong("ts")
        nodes(uid).document(n.getString("id")).set(mapOf("j" to n.toString(), "ts" to ts, "by" to BY)).await()
    }

    /** Same as the website: when a page gets heavy, the pen-pressure numbers are dropped first (the strokes look the same); only past 950 000 characters is it too big. */
    /** pages saved by early builds hold numbers like 123.4000015258789; shorten them (one decimal is what the pen records) so old pages stop being "too big" */
    private fun shorten(pg: JSONObject) {
        val arr = pg.optJSONArray("o") ?: return
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            for (k in listOf("p", "pr")) {
                val a = o.optJSONArray(k) ?: continue
                for (n in 0 until a.length()) {
                    val v = a.optDouble(n, Double.NaN); if (v.isNaN()) continue
                    val t = v.toString(); if (t.length > 8) a.put(n, Math.round(v * 10.0) / 10.0)
                }
            }
        }
    }

    fun fit(pg: JSONObject): String {
        var j = pg.toString()
        if (j.length > 300000) { shorten(pg); j = pg.toString() }
        if (j.length > 900000 && pg.has("o")) {
            val c = JSONObject(j); val arr = c.optJSONArray("o")
            if (arr != null) for (i in 0 until arr.length()) arr.optJSONObject(i)?.remove("pr")
            j = c.toString()
        }
        if (j.length > 950000 && pg.has("o")) {
            // earlier app builds recorded about 2.6 times more points per stroke than the website (screen-pixel spacing).
            // Thin those strokes back to the website's spacing (points closer than 1 unit apart are dropped), which looks the same.
            val c = JSONObject(j); val arr = c.optJSONArray("o")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue; val a = o.optJSONArray("p") ?: continue; if (a.length() < 8) continue
                val out = org.json.JSONArray(); var lx = a.optDouble(0); var ly = a.optDouble(1); out.put(lx); out.put(ly)
                var k = 2
                while (k + 1 < a.length()) {
                    val x = a.optDouble(k); val y = a.optDouble(k + 1)
                    if (k + 2 >= a.length() - 1 || Math.hypot(x - lx, y - ly) >= 1.0) { out.put(x); out.put(y); lx = x; ly = y }
                    k += 2
                }
                o.put("p", out)
            }
            j = c.toString()
        }
        if (j.length > 950000) throw IllegalStateException("This page is too big to save.")
        return j
    }

    suspend fun putPage(uid: String, p: JSONObject) {
        val ts = max(System.currentTimeMillis(), p.optLong("ts", 0) + 1); p.put("ts", ts); InkLive.wrote(p)
        val j = fit(p)
        if (InkOff.isOff(p.optString("n"))) { InkOff.savePage(p, j); return }
        pages(uid).document(p.getString("id")).set(mapOf("j" to j, "ts" to ts, "by" to BY)).await()
    }

    /** The write goes into the phone's own queue at once, so drawing on a weak signal is never lost; `onAck` runs when the cloud has really got it. */
    fun setPageText(uid: String, pid: String, j: String, ts: Long, onAck: () -> Unit, onFail: (String) -> Unit) {
        pages(uid).document(pid).set(mapOf("j" to j, "ts" to ts, "by" to BY)).addOnSuccessListener { onAck() }.addOnFailureListener { onFail(it.message ?: "") }
    }

    /** Save changes to a page on top of the newest cloud copy: add the strokes I drew, remove the ones I erased, keep everything else as it is. */
    suspend fun commit(uid: String, pid: String, base: JSONObject, added: List<JSONObject>, removed: Set<String>, updated: Map<String, JSONObject> = emptyMap()) {
        val ref = pages(uid).document(pid)
        db.runTransaction { tx ->
            val s = tx.get(ref)
            // a page that is not in the cloud (made while Offline) is never replaced by a bare page with only the friends' changes
            val j = s.getString("j") ?: return@runTransaction null
            val pg = JSONObject(j)
            val old = pg.optJSONArray("o") ?: JSONArray()
            val have = HashSet<String>(); val out = JSONArray()
            for (i in 0 until old.length()) { val o = old.optJSONObject(i) ?: continue; val id = o.optString("id"); if (removed.contains(id)) continue; have.add(id); out.put(updated[id] ?: o) }
            for (a in added) { val id = a.optString("id"); if (!have.contains(id) && !removed.contains(id)) { have.add(id); out.put(a) } }
            pg.put("o", out)
            val ts = max(System.currentTimeMillis(), pg.optLong("ts", 0) + 1); pg.put("ts", ts)
            val txt = fit(pg)
            tx.set(ref, mapOf("j" to txt, "ts" to ts, "by" to BY))
            null
        }.await()
    }

    fun newPage(noteId: String, landscape: Boolean = true): JSONObject = JSONObject().apply {
        put("id", newId()); put("n", noteId); put("ts", 0); put("bg", "#000000"); put("tp", "g"); put("sp", 24); put("rw", 8); put("cl", 6)
        put("w", if (landscape) 794 else 559); put("h", if (landscape) 559 else 794); put("o", JSONArray())
    }

    class NbOpts(val name: String = "", val size: String = "A5", val land: Boolean = true, val bg: String = "#000000", val tp: String = "g", val sp: Int = 24, val rw: Int = 8, val cl: Int = 6, val fl: Int = 0, val sc: String = "v", val count: Int = 1, val canvas: Boolean = false, val doc: Boolean = false, val online: Boolean = false)
    val SZ = mapOf("A4" to (794 to 1123), "A5" to (559 to 794), "A3" to (1123 to 1587), "A2" to (1587 to 2245), "Letter" to (816 to 1056), "Slide 16:9" to (1280 to 720))

    suspend fun createNotebook(uid: String, parent: String, o: NbOpts): JSONObject {
        val id = newId(); val inf = o.size == "Infinite canvas"
        if (InkOff.ON && !o.online) InkOff.add(id)
        val ids = JSONArray()
        val n = o.count.coerceIn(1, 50).let { if (inf) 1 else it }
        for (i in 0 until n) {
            val pg = JSONObject().apply {
                put("id", newId()); put("n", id); put("ts", 0); put("bg", o.bg); put("tp", o.tp); put("sp", o.sp); put("rw", o.rw); put("cl", o.cl)
                if (inf) { put("w", 0); put("h", 0) } else { val (a, b) = SZ[o.size] ?: (559 to 794); val lo = minOf(a, b); val hi = maxOf(a, b); put("w", if (o.land) hi else lo); put("h", if (o.land) lo else hi) }
                if (o.doc && !inf) put("mg", 1)
                put("o", JSONArray())
            }
            putPage(uid, pg); ids.put(pg.getString("id"))
        }
        val node = JSONObject().apply {
            put("id", id); put("p", parent); put("k", "n"); put("name", o.name.ifBlank { "Untitled" }); put("c", System.currentTimeMillis()); put("ts", 0)
            put("inf", inf); put("cv", if (o.canvas) 1 else 0); if (o.doc && !inf) put("doc", 1); put("sc", if (inf) "" else o.sc); put("fl", if (inf) 0 else o.fl); put("pg", ids); put("th", "")
        }
        if (InkOff.isOff(id)) InkOff.saveBaseNode(JSONObject(node.toString()).put("pg", JSONArray()))
        putNode(uid, node); return node
    }

    /** Move a note or folder (and what is inside it) to the recycle bin, like the website: they stay in the same collection with a "bin" time. */
    suspend fun trash(uid: String, all: List<JSONObject>, root: JSONObject) {
        val ids = HashSet<String>(); fun walk(id: String) { ids.add(id); all.filter { it.optString("p") == id }.forEach { walk(it.optString("id")) } }
        walk(root.optString("id")); val t = System.currentTimeMillis()
        for (x in all.filter { ids.contains(it.optString("id")) }) { x.put("bin", t); x.put("bg", root.optString("id")); x.remove("live"); x.remove("lexp"); putNode(uid, x) }
    }
    suspend fun restore(uid: String, bin: List<JSONObject>, rid: String) {
        val grp = bin.filter { it.optString("bg") == rid || it.optString("id") == rid }
        val root = grp.firstOrNull { it.optString("id") == rid } ?: return
        for (x in grp) { x.remove("bin"); x.remove("bg") }
        val p = root.optString("p"); if (p.isNotEmpty() && grp.none { it.optString("id") == p }) { /* parent may be gone: checked by caller */ }
        for (x in grp) putNode(uid, x)
    }
    suspend fun purge(uid: String, items: List<JSONObject>) {
        for (x in items) { for (i in 0 until (x.optJSONArray("pg")?.length() ?: 0)) try { deletePageDoc(uid, x.getJSONArray("pg").optString(i)) } catch (e: Exception) { }; deleteNodeDoc(uid, x.optString("id")) }
    }

    suspend fun createFolder(uid: String, parent: String, name: String, color: String = "") {
        val n = JSONObject().apply { put("id", newId()); put("p", parent); put("k", "f"); put("name", name.ifBlank { "Folder" }); put("c", System.currentTimeMillis()); put("ts", 0); if (color.isNotEmpty()) put("fc", color) }
        putNode(uid, n)
    }

    /** a new empty page with the same paper (size, colour, template, spacing, table, margin) as [src], put right after page [after] */
    suspend fun addPageLike(uid: String, node: JSONObject, src: JSONObject, after: Int): String {
        val pg = JSONObject().apply { put("id", newId()); put("n", node.getString("id")); put("ts", 0); listOf("bg", "tp", "sp", "rw", "cl", "w", "h", "mg").forEach { k -> if (src.has(k)) put(k, src.get(k)) }; put("o", JSONArray()) }
        putPage(uid, pg)
        val old = node.optJSONArray("pg") ?: JSONArray(); val list = (0 until old.length()).map { old.optString(it) }.toMutableList()
        list.add((after + 1).coerceIn(0, list.size), pg.getString("id")); node.put("pg", JSONArray(list)); putNode(uid, node)
        return pg.getString("id")
    }
    suspend fun addPage(uid: String, node: JSONObject): JSONObject {
        val pg = newPage(node.getString("id")); putPage(uid, pg)
        val arr = node.optJSONArray("pg") ?: JSONArray(); arr.put(pg.getString("id")); node.put("pg", arr); putNode(uid, node)
        return pg
    }

    /** How much the writing and the photos take (the saved text of every page). */
    suspend fun pagesSnapshot(uid: String): List<Pair<String, String>> = pages(uid).get().await().documents.mapNotNull { d -> d.getString("j")?.let { d.id to it } }
    suspend fun usage(uid: String): Pair<Long, Long> {
        var w = 0L; var ph = 0L
        for (d in pages(uid).get().await().documents) {
            val j = d.getString("j") ?: continue; var pic = 0L
            try { val o = JSONObject(j).optJSONArray("o"); if (o != null) for (k in 0 until o.length()) { val x = o.optJSONObject(k) ?: continue; if (x.optString("t") == "img") pic += x.optString("d").length } } catch (e: Exception) { }
            ph += pic; w += j.length - pic
        }
        return w to ph
    }
    fun bytes(n: Long): String = when { n < 1024 -> "$n B"; n < 1024 * 1024 -> "%.1f KB".format(n / 1024.0); n < 1024L * 1024 * 1024 -> "%.1f MB".format(n / 1048576.0); else -> "%.2f GB".format(n / 1073741824.0) }

    /** A separate copy: new note, new pages. */
    /** website dupNode(): a note gets " copy"; a folder is copied with everything inside it */
    suspend fun duplicate(uid: String, all: List<JSONObject>, n: JSONObject) {
        val root = n.optString("id")
        val ids = mutableListOf(root)
        if (n.optString("k") == "f") { var i = 0; while (i < ids.size) { val cur = ids[i]; all.filter { it.optString("p") == cur && !isBin(it) }.forEach { ids.add(it.optString("id")) }; i++ } }
        val map = ids.associateWith { newId() }
        for (id in ids) {
            val x = all.firstOrNull { it.optString("id") == id } ?: continue
            val c = JSONObject(x.toString()); c.put("id", map[id]); c.put("p", if (id == root) n.optString("p") else (map[x.optString("p")] ?: x.optString("p")))
            if (id == root) c.put("name", n.optString("name") + " copy")
            c.put("c", System.currentTimeMillis()); c.put("ts", 0)
            (InkLive.LFK + listOf("bin", "bg")).forEach { c.remove(it) }
            if (c.optString("k") == "n") {
                val ids2 = JSONArray(); val src = x.optJSONArray("pg") ?: JSONArray()
                for (i in 0 until src.length()) { val pg = JSONObject((loadPage(uid, src.optString(i)) ?: continue).toString()); pg.put("id", newId()); pg.put("n", c.getString("id")); pg.put("ts", 0); pg.remove("lv"); putPage(uid, pg); ids2.put(pg.getString("id")) }
                c.put("pg", ids2)
            }
            putNode(uid, c)
        }
    }

    /** website pageDlg "Create new pages": [count] pages with the chosen paper, put right after page [after]. Returns the new ids in order. */
    suspend fun addPages(uid: String, node: JSONObject, o: NbOpts, after: Int): List<String> {
        val made = ArrayList<String>(); val nid = node.getString("id")
        for (i in 0 until o.count.coerceIn(1, 50)) {
            val pg = JSONObject().apply {
                put("id", newId()); put("n", nid); put("ts", 0); put("bg", o.bg); put("tp", o.tp); put("sp", o.sp); put("rw", o.rw); put("cl", o.cl)
                val (a, b) = SZ[o.size] ?: (559 to 794); val lo = minOf(a, b); val hi = maxOf(a, b); put("w", if (o.land) hi else lo); put("h", if (o.land) lo else hi)
                if (node.optInt("doc") == 1) put("mg", 1)
                put("o", JSONArray())
            }
            putPage(uid, pg); made.add(pg.getString("id"))
        }
        val old = node.optJSONArray("pg") ?: JSONArray(); val list = (0 until old.length()).map { old.optString(it) }.toMutableList()
        list.addAll((after + 1).coerceIn(0, list.size), made)
        node.put("pg", JSONArray(list)); putNode(uid, node)
        return made
    }

    /** website overview() thumbnails: a 160 x 110 picture (drawn at [k]x), the stage colour behind, the page fitted into 150 x 100 */
    fun pageThumb(page: JSONObject, stage: Int, k: Float = 2f): android.graphics.Bitmap {
        val W = (160 * k).toInt(); val H = (110 * k).toInt()
        val bmp = android.graphics.Bitmap.createBitmap(W, H, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(bmp)
        c.drawColor(stage); InkImages.ready(page.optJSONArray("o"))
        try {
            val bg = InkDraw.col(page.optString("bg"), android.graphics.Color.BLACK)
            var pw = page.optDouble("w", 0.0).toFloat(); var ph = page.optDouble("h", 0.0).toFloat(); var ox = 0f; var oy = 0f
            val objs = page.optJSONArray("o")
            if (pw <= 0f || ph <= 0f) {
                var r: android.graphics.RectF? = null
                if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; val b = android.graphics.RectF(InkDraw.bounds(o)); if (r == null) r = b else r.union(b) }
                if (r == null) { pw = 800f; ph = 550f } else { ox = r.left - 20; oy = r.top - 20; pw = r.width() + 40; ph = r.height() + 40 }
            }
            val z = minOf(150f / pw, 100f / ph) * k
            c.translate((W - pw * z) / 2 - ox * z, (H - ph * z) / 2 - oy * z); c.scale(z, z)
            c.drawRect(ox, oy, ox + pw, oy + ph, android.graphics.Paint().apply { color = bg })
            InkDraw.template(c, page, bg, ox, oy, ox + pw, oy + ph, z)
            if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; InkDraw.drawObj(c, o, z) }
        } catch (e: Exception) { }
        return bmp
    }

    /** website renderPage(): the whole page at [scale] (kept under about [maxPx] pixels), for PDF and picture export */
    fun renderPage(page: JSONObject, scale: Float, maxPx: Float = 36e6f): android.graphics.Bitmap? {
        var pw = page.optDouble("w", 0.0).toFloat(); var ph = page.optDouble("h", 0.0).toFloat(); var ox = 0f; var oy = 0f
        val objs = page.optJSONArray("o")
        if (pw <= 0f || ph <= 0f) {
            var r: android.graphics.RectF? = null
            if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; val b = android.graphics.RectF(InkDraw.bounds(o)); if (r == null) r = b else r.union(b) }
            if (r == null) return null
            ox = r.left - 30; oy = r.top - 30; pw = r.width() + 60; ph = r.height() + 60
        }
        val sc = minOf(scale, kotlin.math.sqrt(maxPx / (pw * ph)))
        val bmp = android.graphics.Bitmap.createBitmap((pw * sc).toInt().coerceAtLeast(1), (ph * sc).toInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp); val bg = InkDraw.col(page.optString("bg"), android.graphics.Color.BLACK); c.drawColor(bg); InkImages.ready(objs)
        c.scale(sc, sc); c.translate(-ox, -oy)
        InkDraw.template(c, page, bg, ox, oy, ox + pw, oy + ph, sc)
        if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; InkDraw.drawObj(c, o, sc) }
        return bmp
    }

    /** The small picture shown on the note's card, same size as the website's. */
    fun thumbnail(page: JSONObject): String {
        return try {
            val W = 240; val H = 160
            val bmp = android.graphics.Bitmap.createBitmap(W, H, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(bmp)
            val bg = InkDraw.col(page.optString("bg"), android.graphics.Color.BLACK); c.drawColor(bg)
            var pw = page.optDouble("w", 0.0).toFloat(); var ph = page.optDouble("h", 0.0).toFloat(); var ox = 0f; var oy = 0f
            val objs = page.optJSONArray("o")
            if (pw <= 0f || ph <= 0f) {
                var r: android.graphics.RectF? = null
                if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; val b = android.graphics.RectF(InkDraw.bounds(o)); if (r == null) r = b else r.union(b) }
                if (r == null) { pw = 800f; ph = 533f } else { ox = r.left - 20; oy = r.top - 20; pw = r.width() + 40; ph = r.height() + 40 }
            }
            val z = minOf(228f / pw, 148f / ph, 1.5f)
            c.save(); c.translate((W - pw * z) / 2 - ox * z, (H - ph * z) / 2 - oy * z); c.scale(z, z)
            InkDraw.template(c, page, bg, ox, oy, ox + pw, oy + ph, z)
            if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; InkDraw.drawObj(c, o, z) }
            c.restore()
            val bo = java.io.ByteArrayOutputStream(); bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 60, bo)
            "data:image/jpeg;base64," + android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP)
        } catch (e: Exception) { "" }
    }
}

/** Turns a chosen photo into the small data picture the page keeps. Nothing is limited by default: the only cap is what one saved page can hold. */
object InkPhoto {
    fun prepare(ctx: android.content.Context, uri: android.net.Uri): Triple<String, Int, Int>? {
        val opt = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opt) }
        if (opt.outWidth <= 0) return null
        val userSide = InkSet.maxSide(ctx); var side = if (userSide > 0) userSide else 2400
        var q = InkSet.quality(ctx).coerceIn(40, 100)
        var sample = 1; while (maxOf(opt.outWidth, opt.outHeight) / sample > side * 2) sample *= 2
        val raw = ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        var out: String
        var w: Int; var h: Int
        while (true) {
            val k = minOf(1f, side.toFloat() / maxOf(raw.width, raw.height)); w = (raw.width * k).toInt().coerceAtLeast(1); h = (raw.height * k).toInt().coerceAtLeast(1)
            val bmp = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(raw, w, h, true) else raw
            val bo = java.io.ByteArrayOutputStream(); bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, bo)
            out = "data:image/jpeg;base64," + android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP)
            if (out.length < 600000 || side < 300) break
            if (q > 70) q -= 10 else side = (side * 0.8f).toInt()
        }
        return Triple(out, w, h)
    }
}

/** Draws a whole page as a picture of the given width (used by the curtain to show another note). */
object InkRender {
    fun page(page: JSONObject, width: Int): android.graphics.Bitmap {
        var pw = page.optDouble("w", 0.0).toFloat(); var ph = page.optDouble("h", 0.0).toFloat(); var ox = 0f; var oy = 0f
        val objs = page.optJSONArray("o")
        if (pw <= 0f || ph <= 0f) {
            var r: android.graphics.RectF? = null
            if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; val b = android.graphics.RectF(InkDraw.bounds(o)); if (r == null) r = b else r.union(b) }
            if (r == null) { pw = 800f; ph = 533f } else { ox = r.left - 20; oy = r.top - 20; pw = r.width() + 40; ph = r.height() + 40 }
        }
        val z = (width / pw).coerceAtMost(3f)
        val bw = (pw * z).toInt().coerceAtLeast(1); val bh = (ph * z).toInt().coerceIn(1, 4000)
        val bmp = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(bmp)
        val bg = InkDraw.col(page.optString("bg"), android.graphics.Color.BLACK); c.drawColor(bg); InkImages.ready(objs)
        c.save(); c.scale(z, z); c.translate(-ox, -oy)
        InkDraw.template(c, page, bg, ox, oy, ox + pw, oy + ph, z)
        if (objs != null) for (i in 0 until objs.length()) { val o = objs.optJSONObject(i) ?: continue; InkDraw.drawObj(c, o, z) }
        c.restore()
        return bmp
    }
}
