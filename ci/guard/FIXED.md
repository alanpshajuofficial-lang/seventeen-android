# Already fixed: must stay fixed

Read this before changing anything. Every line here broke once and the owner had to report it.
Checked by itself on every app build (a failing check means no app is built):
- Score counts a running stopwatch or timer at once; the app and the website count the same hours (ScoreTest, site_score.js).
- Two devices never take each other's minutes away; lost minutes come back (ScoreTest, site_two_devices.py).
- All four pens write; the calligraphy ink is the same on both sides and finished ink never moves (CalTest, site_cal.js).

Run before every website zip:
    node ci/guard/site_score.js <site>/app.js
    node ci/guard/site_cal.js <site>/apps/ink/ink.js
    python3 ci/guard/site_two_devices.py http://localhost:8765/index.html

    python3 ci/guard/site_ipad.py http://localhost:8765/apps/ink/index.html     (Apple Pencil: every quick stroke arrives, a resting palm does nothing; other devices unchanged)

    python3 ci/guard/site_reconnect.py     (after a long sleep the site makes its own link again: no logout needed, nothing waiting is lost)

    python3 ci/guard/site_pens.py http://localhost:8765/apps/ink/index.html     (calligraphy pen first and the start pen, four pens in one line, own choice stays; a new account starts with sizes 15, 30, 45, everyone else keeps theirs; the app: PenListTest)

    PhotoTest (app)     (a photo added on the website shows in the app, comes back without internet, is in exports)

Look at by hand when the file named is touched:
- InkView.kt drawing: zooming never shows a stretched, blurry or cut-out page (frame limit stays 24 ms); zoom stops at 750% without Extra zoom.
- InkRepo/InkSave: pages never duplicate, vanish or swap; writing survives closing the app; few cloud writes.
- Pop-ups fill the screen edge to edge; the selected colour has its ring with a gap.
- Stopwatch shows the same second everywhere; "Only this device" for sound names the other device.
- No handwriting reader. His private handwriting never goes into this repo.

## Live sharing (24 Dec 2026)
What was broken: an old or big note arrived with pages missing; pages added later were never shared; drawings went missing after weak internet; photos and recordings did not cross between the app and the site; undo took back friends' work; text, tables, fills and layer order were lost; the app flickered.
Now one engine in two languages: the website's `apps/ink/ink.js` (part "live sharing") and the app's `InkLiveCore.kt`. Change both or neither.
- `python3 ci/guard/site_live.py http://localhost:8765/apps/ink/index.html 60` (12 parts; with `KOTLINC` and `ORGJSON` set, parts 11 and 12 put the app's own engine in one room with the real website).
- `LiveTest.kt`: what friends do looks exactly like a page opened with it, never loses ink on the way, and undo leaves friends' work alone (runs with every app build).
- `.github/workflows/live.yml` (push to the branch `live-run`): the real app in an Android emulator against a pretend database; results on the branch `live-e2e`.
- Black page in Ink Notes on Android tablets (25 Dec 2026): the site must never ask for a `desynchronized` canvas. A see-through canvas with that setting is shown as solid black on some Android tablets and hides the page. No pen uses that layer any more, so it costs nothing. The page is also painted again after the tablet takes the picture away or the app comes back, and one damaged item can no longer blank a page.

## Every button (25 Dec 2026)
The app's minus did nothing after going from 0 to 1: the button kept the number it was first drawn with. Any touch handler that lives longer than one drawing must use `rememberUpdatedState`.
What must keep going on every page (timers ringing, saving, idle time, repeating items, the board, focus sound) lives in `Engine.kt`, never in one page. Saving the checklist, hours and clocks goes one at a time (`SaveLock`), so quick taps never get lost.
- `.github/workflows/buttons.yml` (push to the branch `app-check`): `ci/app_e2e.py` presses every button of the app in an emulator with a pretend database; results on the branch `app-e2e`.
- Site: `python3 ci/guard/site_btn_counters.py`, `_today`, `_profile`, `_more`, `_fortnight` (two weeks of everyday use), `_sizes` (7 screen sizes), `_monkey 1` (random presses) with the site served on port 8765.

## The clock outside the app, one average, Copy for AI (25 Dec 2026)
- `ClockNote.kt`: the running clock as a black notification with coloured buttons (reset, pause, next goal), kept by `ClockService`; the end of a timer comes from an exact alarm (`ClockReceiver`), so it rings with the app closed or the screen off. `TimerEnd` makes sure a timer rings once. Before ringing it asks the account, so a timer paused elsewhere stays quiet.
- With the app in the background the pages are asleep and their copy of the account is old. Loops that go on in the background (`TodayEngine`) must read `LiveCache`, never a remembered value: a clock paused elsewhere went on gaining time.
- The 7-day average is always the sum over 7 days divided by 7, on History, the Board and in reports. "Average over tracked days" is only used where the text says so (the report, the month review).
- Copy for AI is the same text in the site and the app: `ci/guard/report_same` compares them on random accounts. Older days fill in their own goals' columns.
- The phone test cannot read a screen with a ticking clock in words: it finds the notification's buttons by their colour.
- Everything that moves in the notification is drawn by `ci/water.py` (water, the light behind the card, small layouts, `WaterRes.kt`); `python3 ci/water.py out.html` shows the whole card as a web page. A "busy" bar may animate in a notification, code may not. His words: like Spotify's line, thin, water rising out of it and coming back.
- The line must tell the truth. `n_fill` shares out its own width (`setWeightSum` = 1 / share), so no width is ever guessed: with a guessed width 28 seconds of an hour looked like 5%. The times under the line come from the same numbers.
- The gaps left and right: every maker keeps other margins (Android 52 left and 16 right, Samsung 72 and 16). `ClockNote.measure` lays the card out once in this phone's own frame and adds the difference. Everything is then sized by the room that is left (`inner`). The phone test measures the picture on five screens, a pretend Samsung among them.
- The S in the notification (`ci/logo.py`): Android always paints a light circle behind the icon and cuts the icon to the square in its middle, so the circle cannot be hidden (six ways tried). Samsung shows the app's own icon instead, without a circle.
- The big clock (`FullScreen`) is drawn inside the app's own window, never as a pop-up: on his Samsung the pop-up jumped five times while the bars went away and left a strip of the page at the top. The page uses `statusBarsIgnoringVisibility`, so it does not move underneath.
- History: a day's row takes its goals' names and colours from the score it shows (`Part.id`), never by position from another copy of the settings: changing goals and then opening History crashed.
- His rule for the notification: never a card inside a card (a grey frame with a coloured box in it). Where Android does not allow a coloured card, the clock stands straight on the phone's own card, in readable colours for light and dark. Flat buttons, near-black card, the water is the only show (Spotify as the reference).

## Scribble to erase (25 Dec 2026)
- Site (`apps/ink/ink.js`, between the two "scribble to erase" marks) and app (`Scribble.kt`, `ScribbleModel.kt`) are the same engine with the same numbers: change both or neither. `ScribbleTest` holds 372 answers of the website that the app must give too.
- Three levels: low (6 passes), medium (4), high (3). Old five-step settings became three once (`d5`).
- It looks at what the hand did, before the pen's own smoothing (`D.rq`, `calRaw`, `rawPts`). A stroke the system cut off never erases.
- Writing must never erase: 72 real people, 61452 strokes, 0 on every level; a 524-word essay in four hands through the real page. `python3 ci/guard/site_scribble.py URL fixture.json` (the fixture is not in this public place).
- The page keeps ink a little smaller than the hand drew it. Test with the finished page, never only with the raw strokes: his longest strike was missed that way.

## Dark mode ink (25 Dec 2026)
- Black in the palette is #1b1b1b, not #000000. Dark mode flipped it to #e4e4e4 and saved that: invisible on the dark page after the pen lifted, grey with dark mode off.
- New ink goes through `INKO` (site) / `Dk.ink` (app). His rule: **the ink you pick is the ink you see**, always, also black on black and white on white. A first version swapped ink that could not be seen: he could no longer use black or white. Never swap a colour somebody picked.
- The layers above the page on the site (`OV`, `OF`, a friend's line) are not turned dark with it: draw there through `ovO`. Without it the line changed colour when the pen lifted.
- Guard: `python3 ci/guard/site_dark.py URL` (every page colour, pen and ink, while writing and after), `DarkTest`.

