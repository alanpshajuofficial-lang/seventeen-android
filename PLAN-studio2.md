# Plan: Studio 2 — simple quick record + Apple-Voice-Memos-easy Studio (site + app)

User's test (12 Dec) and his Voice Memos video are the standard: a new user must manage without help. Same features on the website (apps/ink/ink.js + ink.css) and the app (InkStudio.kt, InkAudio.kt, InkEdit.kt, InkVoice.kt). Keep every recording and every existing data field working (old clips, flags/markers, `sy` timeline, cloud meta).

## 1. Two ways to record

**Quick record (default from the page's voice button / voice marker):**
- Tapping the voice tool or "Record" on a marker starts recording at once (mic permission asked if needed). No Studio.
- A small floating pill: red dot, time, live level bars, **Pause/Resume**, **Stop (saves)**, and a small "Open in Studio" icon. Nothing else.
- Stop saves the clip to the marker like today. "Open in Studio" stops nothing: it opens Studio on the running recording.
- Long-press the voice tool (or its little menu) → "Open Studio" for the advanced recorder / list.

**Studio (advanced):** the full recorder and editor below; also where every simple recording can be edited later.

## 2. Studio recorder/editor = one screen, like Voice Memos

- Big waveform, **fixed centre playhead**; the audio scrolls under it. Time ruler above, big time readout, small overview strip under it with a draggable window.
- **Moving the playhead** (always, whenever not actively recording): finger drag, **trackpad two-finger scroll and mouse wheel** (horizontal or vertical delta both scroll time), click/tap on the overview strip, ←/→ keys (±1 s, Shift ±5 s). Pinch / Ctrl+wheel zooms.
- **One main round button**: Record (red) → while recording it shows Pause → when paused it shows Record again (label "Resume" / "Record here").
  - Paused with playhead at the end → continues at the end.
  - Playhead moved into the middle → recording **replaces from the playhead** (overwrites only as long as you talk; whatever comes after the recorded length stays). Text under the time says "Recording will replace from 0:12".
  - Secondary small toggle next to it (only shown when the playhead is in the middle): "Replace ▾ / Insert". Default Replace (like Apple).
- **Same for an old recording**: open any clip in Studio → move playhead → Record → replaces that part. This is the core feature. Implementation: decode clip to PCM (editor `E.d` / `EdState.d` already exists), record mic chunk, decode chunk to PCM, splice at playhead (overwrite or insert), short crossfade (~12 ms) at both joins, keep markers/`sy` right (replace = shift nothing after the replaced span if lengths equal; if the new take runs past the old end, extend).
- **Play**: play/pause, back 15 s, forward 15 s, under the waveform. Playing shows the moving waveform under the fixed playhead (smooth, one render loop, no flicker/glow).
- **Top bar**: ✕/Back, title (tap to rename), Undo, Redo, Trim, ⋯ (Enhance, Split here, Add audio file, Duplicate, Share audio, Delete), **Done**.
- **Trim**: tapping Trim immediately shows yellow handles at both ends of the clip (or around the visible region) — drag them. Bar shows **Trim** (keep inside), **Delete** (cut inside), **Silence**, **Cancel**. Remove "Start here / End here" and the hidden disabled tiles.
- **Done**: if the clip was changed → small sheet "Save" / "Save as new recording" / "Cancel" (Apple style). Unchanged → just closes.
- **Enhance (decision: keep, make it real and audible)**: one tap applies a voice clean-up to the whole clip (or the trim selection): high-pass ~80 Hz (rumble), noise reduction by gating below the measured noise floor with smooth attack/release, gentle compression + loudness normalisation to about −16 LUFS / −1 dBFS peak. Toast "Voice enhanced · Undo". It must be clearly audible on a noisy phone recording; if test shows no audible change, remove the button instead.
- **Markers**: Marker button visible while recording (count badge), shown as yellow ticks on waveform/overview; tap a tick to jump.

## 3. Recording list (Studio home) — selection

- Each row: mic icon, name, length · size · date, tap = open, small ⋯ for row actions (Rename, Share audio, Duplicate, Delete).
- **Select**: a "Select" button in the header; **long-press a row** also enters selection mode. In selection mode each row shows a round checkbox on the left, header shows "3 selected", **Select all / Clear**, ✕ to leave.
- **Bottom action bar in selection mode** (thumb reach, replaces "Import audio…"): **Share** (exports all selected; site: `navigator.share` with files, else downloads each), **Merge** (2+ selected → one new recording in list order, original kept; asks order? no — uses the order shown, newest first reversed to oldest→newest; toast says which order), **Delete** (confirm: "Delete 3 recordings?").
- Keep "Import audio…" at the bottom when not selecting. Keep search. Big primary red **Record** button stays visible at the bottom in the normal list (it was missing in the user's screenshot when recordings exist "Elsewhere in this note": fix — the record button must always be there).

## 4. Bugs to fix (user-reported)

- After Pause → Record again the waveform freezes until the next pause, though audio records. Cause to find in the record loop (likely the analyser/rAF loop stops on pause and isn't restarted on resume, or the segment buffer index). One state machine: `idle → rec → pause → rec … → saving`; rAF loop runs while state is rec or playing.
- "Tap to record sometimes doesn't work" after pause/record cycles: double-toggle (`recPause` toggles; a resume path calls it twice, or a click lands during async start). Make the button send explicit `start/pause/resume` actions, ignore taps while a transition is in flight (show it), never toggle blindly.
- Playback animation "glowing/moving weird": a single draw per frame from the audio clock (`currentTime`), no CSS transitions on the bars, no redraw from two loops.
- Trackpad/wheel doesn't move the waveform while paused during recording: wheel handler must work in paused state (site `c.onwheel` exists in edit view only).

## 5. Checks

Site: Playwright with fake mic — record, pause, scroll back with wheel events, record (replace), resume at end, markers, play (screenshots mid-play), trim drag, enhance, Done → Save / Save as new, open an old clip and replace a part, list select/long-press, select all, merge 2, share fallback, delete. App: CI + emulator script covering the same taps. Check old clips (no `sy`, no flags) still open and play.

## Order
1. Bugs (§4) — small, safe. 2. Quick record pill (§1). 3. Studio screen rebuild (§2). 4. List selection (§3). Ship site + app together; one zip at the end.
