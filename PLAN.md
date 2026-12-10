# Seventeen Android — work plan (handoff between Opus and Sonnet)

Read this whole file before doing anything. Then work through "Tasks" top to bottom, ticking each one here (`[x]`) and committing.

## Who the user is and how to talk to him
- Non-technical ACCA student. Short, simple bullet replies, plain words. No jargon.
- **Start every reply with the progress line**, e.g. `**Progress: app ≈89%, Ink ≈87%.**` Be honest: lower it if you find new gaps.
- Do everything yourself. Only ask him for steps that need his own login or device, and say why and whether it is mandatory.
- Never write the Ink motto anywhere ("ink follows the pen in real time, zero latency, flows like butter"). It is the goal, not text.

## The standard
- **The website is the ideal standard.** The app must look AND feel exactly like it: fonts, sizes, colours, spacing, wording, animations, smoothness. "100%, no excuse."
- Never guess. Before changing a screen, read the site's code/CSS for it (see "Website files") or take a site screenshot. Copy exact numbers.
- Do not change anything the user did not ask about. Do not touch the website unless he asks, and then change BOTH the artifact and the zip.

## Model switching (the user switches; you tell him when)
- **Sonnet 5.5** does: tasks below that say exactly what to change, build fixes, screenshot rounds, comparing pairs that are clearly different.
- Tell him **"Switch to Opus 5.5, high effort"** when any of these happen:
  1. Every task below is ticked (Opus runs the 3 final audits and judges 100%).
  2. Something feels/looks wrong and you cannot find the cause in the site code within 2 tries (example: the zoom bug was the view painting grey over the toolbar).
  3. A fix touches Firebase data shape, syncing between devices, scoring maths, or Ink drawing/zoom internals (InkView.kt, InkDraw.kt, Repo.kt, Clocks.kt).
  4. The user reports a bug you cannot reproduce.
- Opus, when its review is done, tells him **"Switch back to Sonnet 5.5"** and adds new tasks here first.

## Repo, builds, screenshots
- Repo: `alanpshajuofficial-lang/seventeen-android` (public for now; **remind the user at the very end to make it private again**: GitHub → Settings → Danger Zone → Change visibility → Make private).
- Clone: `/home/claude/seventeen-android`; code in `app/src/main/java/app/seventeen/`.
- This sandbox cannot build Android. Push, then CI "Build Android" builds (`[skip ci]` in the message skips it). Compile errors:
  `R=alanpshajuofficial-lang/seventeen-android; J=$(gh api repos/$R/actions/runs/<id>/jobs --jq '.jobs[0].id'); gh api repos/$R/actions/jobs/$J/logs | grep -E "^[0-9T:.\-]+Z e: "`
- Commit trailers (always):
  `Co-Authored-By: Claude <your model name, e.g. Sonnet 5.5> <noreply@anthropic.com>` and `Claude-Session: https://claude.ai/code/session_01TxSH6S32Fg8izqGGTvfD5A`
- Screenshot runs (emulator, any size): `gh api repos/$R/actions/workflows/shots.yml/dispatches -f ref=main -f 'inputs[script]=review_shots.py' -f 'inputs[tag]=NAME' -f 'inputs[wm]=WxH@DPI'` → results on branch `shots-NAME` (`git clone -q --depth 1 -b shots-NAME https://github.com/$R.git /tmp/app_NAME`). Takes ~35–60 min.
  - Sizes: phone `""`, phone_small `720x1280@320`, phone_large `1290x2796@480`, tab7 `1200x1920@320`, tab10 `1600x2560@320`, tab10_land `2560x1600@320`, laptops `1366x768@160`, `1440x900@160`, `1920x1080@160`.
  - Round 2 runs were started with tag prefix `r2_` (e.g. `shots-r2_phone`). Use those first.
- Pinch-zoom film test: `inputs[script]=zoom_shots.py` → mp4 files; frames every 0.2 s: `ffmpeg -i X.mp4 -vf fps=5 f/%02d.png`.
- Website side (local): serve the site `cd <site dist> && python3 -m http.server 8777`; Playwright helpers in `/tmp/sitecmp` (`site_review.py W H DPR OUT`, `compose.py SITE APP OUT LABEL`, `site_zoom.py OUT`). Site shots per size are in `/tmp/rev/site_<size>` (may be lost if the sandbox restarted; re-run `site_review.py`).
  - Sizes: phone 411x914@2.625, phone_small 360x640@2, phone_large 430x932@3, tab7 600x960@2, tab10 800x1280@2, tab10_land 1280x800@2, laptop_1366 1366x768@1, laptop_1440 1440x900@2, laptop_1920 1920x1080@1.
- Never trust an old screenshot: check the commit time vs the run time.

## Website files
- Netlify build: `/tmp/claude-0/-home-claude/9c683150-871c-5e88-b0d4-309040abccf2/scratchpad/dist/progress-seventeen` (app.js, logic.js, index.html CSS, apps/ink/ink.js, apps/ink/ink.css). Latest zip sent: v56.
- Breakpoints: ≤559 phone; timer grid 5/3/2/1 columns (>1000/>819/>559); score+plan side by side >1000; stopwatch 2 columns >820.
- Ink measures in CSS px: app uses `zc = z/dp`.

## Done this session (do not redo)
- Profile → Tracking and rules: goals / wasted time / idle time / repeating items save instantly, site layout; site toggle, segmented control, section titles.
- Ink: folder colours (site palette + exact id→colour maths), New folder/Rename dialog with Name + Colour, card ⋯ menu as the site's panel (Mind map, Share live…, Rename, Duplicate incl. folders, Move to…, Delete), stage colours (#05060a Seventeen; #46464c / #b5b5bb behind paper), dialogs scroll, sliders like the site.
- Ink zoom: drawn fresh every frame while pinching/panning (like the site), pinch anchored like the site, toolbar no longer painted over, heavy pages keep a whole-page picture so no gaps. Verified on films.

## Tasks (top to bottom)
1. [~] (phone_small r2 reviewed: Today, History, Profile, Tracking pages match; fixed dialogs-fit-screen, day sheet title, Ink header wrap, Background label. Remaining: other sizes + re-shoot phone_small) Fetch the 9 `shots-r2_*` branches. For each size: `compose.py` site vs app, make contact sheets, compare EVERY pair. Write every difference as a new task below with exact site values. (Sonnet can do this; anything unclear → Opus.)
2. [x] (done: header now wraps like the site; script scrolls to Create) Fix the review script: Ink "Share live" shot is missing (`ink_share`), and on phone_small the Ink header buttons were not found (header may overflow at 360 wide — check the site at 360 wide and match).
3. [ ] Ink: compare the New notebook dialog after the stage-colour fix (site preview stage is #05060a; buttons must not be cut off on phone_small).
4. [ ] Today: re-check score dialog, Adjust hours sheet, timer title "Countdown timers", sign-up form in the r2 shots (fixed in code, not yet seen in shots).
5. [ ] Remaining earlier items: mini-timer behaviour vs site; replay button parity; two-device sync of strokes/shapes (needs the user's two devices — ask him only at handover).
6. [ ] Re-run all 9 sizes after fixes; build a proof page (artifact) with every website/app pair, labelled by size and screen, plus the list of differences found and fixed. **→ then tell the user "Switch to Opus 5.5, high effort" for the 3 final audits.**
7. [ ] (Opus) 3 full audits, midnight clock-split test, risk list for handover.
8. [ ] Before release: remove test hooks (SHOT / SHOTNB / SHOTTHEME / SNDTEST broadcasts, ShotAuto, `testPinch`, `testMode`, `dec:` branch). Play Store: his $25 account, closed testing, signing.
9. [ ] Remind him: make the repo private again.

## Found in r3 review (laptop_1366, phone_small) - still to do
- Ink Storage dialog: site has "LARGE FILES" (largest first / name A to Z, delete) and a Google Drive section; app has only the totals.
- Ink dialogs still use stock Material Checkbox / RadioButton / DropdownMenu / Slider (InkScreen settings, InkEditor, InkReplay, InkMindMap, InkCurtain): restyle like the site.
- Today: per-sound mix sliders (stock Slider), "Save this mix" AlertDialog, checklist Checkbox (stock) -> site look.
- Smoothness: test APK is now a RELEASE build (fixed test key ci/test.keystore) with a baseline profile; app asks for the display's top refresh rate. Real-phone feel must be checked by the user.
