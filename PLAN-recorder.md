# Seventeen Studio — the new voice recorder (site + app, identical)

Approved by the user (11 Dec 2026): all four parts. Build in this order, site first then app for each phase.
Website = the standard; the app must match it exactly (look, timings, sounds, data).

## What exists today (review)
- Site `apps/ink/ink.js`:
  - `voiceDlg(T2)` (~line 2115): a plain dialog listing clips on a voice marker / selection (play, rename, delete, pencil = editor, import, "More").
  - `REC` + `recUI()` + `recStart()` (~1990-2112): one background MediaRecorder; `#recbar` red pill (Recording / pause / stop). Replay recording (`tg.rp`) records pen movements too.
  - `audioEd(id,T2,back)` (~2150-2260): full-screen editor `#aed`: waveform canvas (white = old, red = new), zoom, play, speed, skip silence, flags, screens `main` / `trim` / `add`, Replace/Resume recording inside the editor (`recGo('rep'|'end')`), save as new / replace original, MP3 via lamejs (vendor/lame.min.js), WAV fallback. Undo depth 8 (`hist`).
  - Clip storage: IndexedDB store `a` {blob,mime,dur,ts,k:'a',note,name,flags}; cloud via `mediaUp/mediaDown`; objects reference clips with `auL(o)` / `setAu(o,list)`.
- App: `InkVoice.kt` (RecBar, VoiceDialog, AllVoicesDialog, AudioPlayerAt), `InkAudio.kt` (AudioStore, AudioCloud, Rec + RecService foreground service, ClipPlayer, AudioSync). AAC .m4a. **No editor at all** (no replace/trim/flags/speed).
- Problems: recording and editing are separate worlds; you cannot fix a mistake while recording; dialogs look like settings; no live waveform while recording; app lacks the editor.

## Phase 1 — Studio screen
One full-screen surface (replaces voiceDlg + audioEd entry points; recbar pill stays as the minimised state).
- Layout: tablet/desktop = left column list of recordings (search, grouped: this note / this page / all notes, date, length), right = the open recording. Phone = list, tap opens detail (slide transition).
- Detail: title (tap to rename, Syne), date · length · size; big waveform with a FIXED centre playhead and the audio scrolling under it (Voice Memos style), 60/120 fps, pinch/zoom on the waveform, overview strip under it (existing `aO`).
- Transport: −15 s, play/pause, +15 s; speed chip (0.5–2×); skip-silence toggle; time in big IBM Plex Mono tabular.
- Record orb: large red circle, breathing glow scaled by live input level; tap = record, tap again = pause; long-press or "Done" = stop & save. While recording the waveform is drawn live in red from the mic analyser (40 ms buckets like `R.lv`).
- Minimise (chevron) → recording continues; the existing pill bar shows time + level + pause/stop; tapping it reopens Studio.
- Look: dark glass panel (site tokens: `--panel`, `--edge`, accent `#B196FF`), red `#ff453a`, yellow markers `#ffd60a`; haptic tick on markers (app); all motion 200–300 ms ease-out; no layout jumps.

## Phase 2 — Edit while recording
Recording is a timeline you can steer without stopping:
- **Retake** button (while recording): finds the start of the last sentence (last silence ≥ 0.6 s before now, using the `silAt` method) and keeps recording from there, replacing what came after. One tap; Undo restores.
- **Marker** button: drops a flag at now (named "Marker n", rename later); flags show on the waveform and in the list as chapters.
- Pause, drag the waveform back to any point, then choose **Replace from here** (overwrite, like Voice Memos) or **Insert here** (push the rest later) or **Continue at end**.
- **Mark to cut**: tap once to start, again to end → a red-hatched range that is removed on save (can be un-marked).
- Everything is non-destructive until Save; Undo/Redo (depth 40).

## Phase 3 — Full editor (same screen, Edit mode)
- Trim (yellow handles), Cut selection, Delete selection, Split at playhead (→ two recordings), Join recordings (drag to order in the list), Replace, Insert, Duplicate, volume normalise ("Enhance": loudness + light noise gate), fade in/out on cuts (10 ms crossfade so no clicks).
- Save: "Save" (replace original) / "Save as new" / "Discard"; export / share as MP3 (site lamejs) / M4A (app).
- App gets the whole editor for the first time (decode with MediaExtractor+MediaCodec to PCM, edit as FloatArray at 22050 Hz mono like the site, encode AAC with MediaCodec+MediaMuxer).

## Phase 4 — Ink sync
- At record start store on the clip `t0` (epoch ms) and `seg` = list of [startMs, endMs] of actual recording (pauses excluded). Every stroke already carries `q` (creation time).
- Tap any stroke/text with the hand/select tool while a page has synced audio → offer "Play from here" (or a small ▶ badge): offset = map `q` through `seg`.
- During playback, strokes written at or before the playhead are drawn normally, later ones dimmed (30%), so the page "writes itself" in step with the voice; the current stroke gets a soft glow.
- Edits that cut/insert audio update `seg` mapping so sync stays right.

## Not doing (honest)
- Speech-to-text / word search: needs a paid or online speech service; skip unless the user asks.

## Data compatibility
- Keep clip ids, `auL`, cloud paths, names, `flags` exactly; new fields (`t0`, `seg`, `cuts`, `mk` names) are optional so old clips still open on both.
