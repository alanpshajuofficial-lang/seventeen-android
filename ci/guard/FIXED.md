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
