# Plan: cut Firebase reads/writes/deletes (site + app), behaviour unchanged

Goal: stay far inside the free Firestore quota (50k reads / 20k writes / 20k deletes per day, whole project, resets 00:00 Pacific = 13:30 IST) without removing anything the user can see. Every change below must keep the same visible behaviour. Do them one at a time, test, then the next.

Site source: `.../scratchpad/dist/progress-seventeen` (app.js, apps/ink/ink.js). App: `app/src/main/java/app/seventeen`.

## Biggest costs found (12 Dec audit)

1. **Ink live stroke streaming** (`opStream` in ink.js, `InkRepo.sendOp` + `InkEditor.kt:488` in the app): while drawing, one new doc in `users/{uid}/ink_ops` every ~120 ms, each deleted 60 s later, plus one more op per finished stroke (`opSend`), plus the page save. A 2 s stroke ≈ 17 writes + 17 deletes, and every other open device reads every one. Runs even when no other device is open. **Most likely cause of the limit.**
2. **Website has no local Firestore cache** (`store.db.settings` at app.js:284, ink.js:106 — no `enablePersistence`). Every open/reload: full re-read of `ink_nodes`, `ink_pages`, `ink_media`, plus `getDays` (up to 1000 day docs, app.js:1175).
3. **20 s poll on top of live listeners** (`litePull`, app.js:1391/1420): 3 reads every 20 s per open tab ≈ 540 reads/hour, duplicates the onSnapshot listeners at app.js:1372/1380.
4. **Calendar refresh every 5–6 s** while open (`cal.timer`, app.js:5953 → `calLoad`).
5. **Board fallback poll every 8 s** (app.js:5560) — only when the live listener is silent; keep but slow down.
6. Each save = transaction (1 read + 1 write) — keep (it protects cross-device merges); only make sure saves are coalesced.
7. Focus heartbeat writes the account doc every 90 s while focus runs (app.js:3426) — every listening device reads it.
8. Audio/photos/replays stored in Firestore as 700 KB base64 chunks (`chunkPut`, ink.js:1991; app `AudioCloud`). Counts against the 1 GiB storage cap. → Phase B (Cloudflare R2), separate.

## Phase A — code fixes (no new services)

A1. **Stream strokes only when another device has the same note open.**
 - Presence: each device writes `users/{uid}/ink_here/{cid}` = `{n: noteId|null, ts}` on note open, on note close (`n:null`), on tab hide (`n:null`) and a refresh every 10 min while open. Listen to the `ink_here` collection (a handful of tiny docs).
 - `opStream`/mid-stroke sends (site + app) run only if some other `cid` has `n == current note` and `ts` within 15 min. Otherwise skip; the 60 ms page save still syncs the finished stroke.
 - Replace `.doc()` + delayed delete with a **ring of fixed ids per device**: `cid_(k%16)` overwritten with `set` (same as laser already does). No deletes, no pile-up. Receivers already dedupe by `ts/by` — check they ignore ops older than their join time and ops whose `ts` they have seen (overwrites arrive as `modified`, not `added`: handle both).
 - Keep the finished-stroke `opSend` only under the same presence rule.
 - Must stay identical when two devices are open: ink appears on the other device while drawing. Test with two browser contexts.
A2. **Turn on the website cache**: `firebase.firestore().enablePersistence({synchronizeTabs:true})` before any other Firestore call, in BOTH app.js (line ~284) and ink.js (line ~106) — they share the origin, so multi-tab is required. Wrap in try/catch; on `failed-precondition`/`unimplemented` just continue without cache (old behaviour). Note: cache stays on the device between sessions; fine for a personal device. Effect: re-opening within 30 min reads only changes; after longer, still a full re-read (Firestore rule) — so also:
A3. **`getDays` reads only what changed**: keep a local copy of days (localStorage/IDB already used for outbox) with the newest `ts` seen; on start query `where('ts','>', lastTs)` instead of `limit(1000)`. Needs a `ts` field on day docs — check it exists (writes set it?) before relying; if not, add it on write and fall back to the full read once.
A4. **Remove the 20 s `litePull` while the live listeners are healthy.** Keep it only as a fallback: run when a listener has errored / `sync.dead`, or once on `visibilitychange` → visible after > 5 min hidden. Keep the 30 s recovery loop at app.js:1567 as is.
A5. **Calendar**: refresh on open and on `visibilitychange`, plus every 60 s while open (was 5–6 s). Own data only changes from your own devices, which already update via listeners.
A6. **Board fallback poll**: 8 s → 30 s, and stop after the live listener delivers once.
A7. **Focus heartbeat**: 90 s → 5 min; check every reader of `focus.ts` treats "stale" as > 10 min (find the threshold and keep it > 2× the heartbeat).
A8. Android: Firestore cache is on by default — check `InkScreen` full-collection listener is not restarted on every recomposition / screen switch (a restart after > 30 min offline = full re-read). Same A1 change in `InkRepo.sendOp` + `InkEditor.kt:464/488`.
A9. **Usage meter (dev only)**: count our own reads/writes per session in a debug panel (Settings → Sync info) to measure before/after. No exact project-wide numbers are possible from the client; the Firebase console Usage tab is the source of truth.

Test after each step: site Playwright (two contexts, same account: draw on one, see it live on the other; reload; offline/online), app CI + emulator. Measure: count Firestore network requests / listener events for a scripted 5 min session before and after.

## Phase B — move audio/photos/replays to Cloudflare R2 (after A is verified)

- Needs the user's free Cloudflare account (his sign-up + an API token he creates — mandatory, I can't create accounts).
- One small Cloudflare Worker: `PUT/GET/DELETE /m/{uid}/{id}`; verifies the Firebase ID token (Google public keys, project `seventeen-progress`) and that the path uid == token uid. R2 bucket private; Worker serves the bytes.
- Firestore keeps only the small metadata doc in `ink_media` (adds `r2:true`). New uploads go to R2; downloads try R2 first, fall back to the old Firestore chunks, so every old recording still plays. Optional later: background copy of old chunks to R2, then delete chunks (frees the 1 GiB).
- Free limits to respect: R2 10 GB/month storage, 1M writes, 10M reads; Workers 100k requests/day. Worker returns a clear error when over; app shows "Audio backup paused" (never silent).

## Not doing
- No second database (D1) / automatic failover: two copies of notes = conflicts and duplicates, D1 and Workers have their own daily limits, and the app already keeps everything on the device when Firestore is paused.
- At sale time: Blaze plan + budget alerts (alerts don't cap spend).
