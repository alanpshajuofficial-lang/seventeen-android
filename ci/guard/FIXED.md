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
- The water in the notification is drawn by `ci/water.py` (one animated picture per goal colour) and moved by the phone itself: a "busy" bar may animate in a notification, code may not. A thin line with water around it, not a thick tube (his words: like Spotify's line, water flowing out of the line and back in). How far it is = the padding on the right of `n_fill`, with `clipToPadding=false` or the front edge is cut straight.
- History: a day's row takes its goals' names and colours from the score it shows (`Part.id`), never by position from another copy of the settings: changing goals and then opening History crashed.
