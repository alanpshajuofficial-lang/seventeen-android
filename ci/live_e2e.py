"""The real app in an Android emulator, live with a friend, against a pretend database on this machine (never the real one)."""
import base64, io, json, math, os, random, re, subprocess, sys, time, xml.etree.ElementTree as ET
OUT = sys.argv[1] if len(sys.argv) > 1 else "/tmp/shots"; os.makedirs(OUT, exist_ok=True); HERE = os.path.dirname(os.path.abspath(__file__)); N = [0]; bad = []; LOG = open(OUT + "/result.txt", "w")
def say(*a): print(*a, flush=True); print(*a, file=LOG, flush=True)
def ok(n, c, x=""):
    say(("ok   " if c else "FAIL ") + n, "" if c else str(x)[:700]); c or bad.append(n)
def sh(c, t=60):
    try: return subprocess.run(["adb", "shell", c], capture_output=True, text=True, timeout=t).stdout
    except Exception as e: return ""
def pic():
    return subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout
def shot(n): N[0] += 1; d = pic(); open(f"{OUT}/{N[0]:02d}_{n}.png", "wb").write(d); return d
def nodes():
    for _ in range(5):
        sh("uiautomator dump /sdcard/u.xml"); x = sh("cat /sdcard/u.xml")
        if "<hierarchy" in x:
            try: r = ET.fromstring(x[x.index("<hierarchy"):]); break
            except Exception: pass
        time.sleep(1)
    else: return []
    res = []
    for n in r.iter("node"):
        b = [int(v) for v in re.findall(r"\d+", n.get("bounds", ""))]
        if len(b) == 4: res.append((n.get("text", "") or n.get("content-desc", ""), (b[0] + b[2]) // 2, (b[1] + b[3]) // 2, b))
    return res
def find(t, exact=True, last=False):
    m = [n for n in nodes() if n[0] and (n[0] == t if exact else t.lower() in n[0].lower())]; return (m[-1] if last else m[0]) if m else None
def tap(t, exact=True, last=False, wait=1.0, tries=4):
    for _ in range(tries):
        n = find(t, exact, last)
        if n: sh(f"input tap {n[1]} {n[2]}"); time.sleep(wait); return True
        time.sleep(1.5)
    say("MISSING", t, [n[0] for n in nodes() if n[0]][:30]); return False
P = subprocess.Popen(["node", HERE + "/live/peer.mjs"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=open(OUT + "/peer.txt", "w"), text=True, bufsize=1)
def peer(f, **k):
    P.stdin.write(json.dumps({"f": f, **k}) + "\n"); s = P.stdout.readline()
    if not s: raise SystemExit("peer died: " + open(OUT + "/peer.txt").read()[-800:])
    r = json.loads(s)
    if r.get("err"): say("PEER", f, r["err"])
    return r.get("r")
def uid(): return "".join(random.choice("abcdefghijklmnopqrstuvwxyz0123456789") for _ in range(8))
def stk(x, y, k="cal", n=30, c="#ffffff"): return {"t": "s", "id": uid(), "q": 1, "c": c, "w": 3, "a": 1, "k": k, "p": [round(v, 1) for i in range(n) for v in (x + i * 3, y + math.sin(i / 3) * 14)], "pr": [60 + i % 20 for i in range(n)]}
def bc(tool=None, panel=None): sh("am broadcast -a app.seventeen.SHOT" + (f" --es tool {tool}" if tool else "") + (f" --es panel {panel}" if panel else "")); time.sleep(1.3)
def smooth(f, rgb, n=12):
    """films the screen while f runs and counts the pixels of one colour: they may only grow"""
    v = []; f(0)
    for i in range(1, n): v.append(colour(pic(), rgb)); f(i)
    return v
def until(what, f, t=30):
    a = time.time(); r = None
    while time.time() - a < t:
        r = f()
        if r is True or (r and r[0] is True): ok(what + f" ({time.time() - a:.0f}s)", True); return True
        time.sleep(1.5)
    ok(what, False, r); return False
random.seed(int(time.time())); sh("settings put global hide_error_dialogs 1"); sh("settings put secure immersive_mode_confirmations confirmed"); sh("setprop debug.hwui.x 1"); PQ = {"bg": "#000000", "tp": "g", "sp": 24, "rw": 6, "cl": 4, "w": 559, "h": 794}
me = peer("login"); say("peer", me); NM = "Live" + uid()[:6]
def launch(create, extra=""):
    sh("am force-stop app.seventeen"); time.sleep(1); sh(f"am start -n app.seventeen/.MainActivity --es shot_emu 10.0.2.2 --es shot_name {NM} --es shot_pass ShotPass123 --ez shot_create {'true' if create else 'false'} {extra}"); time.sleep(12)
sh("settings put global hide_error_dialogs 1"); sh("settings put secure anr_show_background 0"); launch(True); shot("start")
if not find("Today"): launch(True)
us = [u for u in peer("users") if u != me]; ME = us[-1] if us else ""; ok("the app is logged in to the pretend database", bool(ME), us); shot("home")
def acc(): return peer("account", uid=ME) or {"pages": {}, "nodes": [], "media": []}
def norm(o):
    def v(x): return int(x) if isinstance(x, bool) else (int(x) if x == int(x) else round(x, 1)) if isinstance(x, float) else [v(y) for y in x] if isinstance(x, list) else {k: v(y) for k, y in x.items()} if isinstance(x, dict) else x
    return json.dumps({k: v(x) for k, x in o.items() if k not in ("q", "rv", "sb", "d") and x is not None and not (k in "biu" and not x)}, sort_keys=True)
def same(host=False):
    """the app's own copy of the note is what the room says"""
    R = peer("room") or {}; A = {}
    for i, q in acc()["pages"].items(): A[q.get("lv") or i] = {o["id"]: o for o in q.get("o", [])}
    out = []
    for k, T in R.items():
        if k not in A: out.append(f"page {k} missing"); continue
        m = [i for i in T if i not in A[k]]; e = [i for i in A[k] if i not in T]; d = [i for i in T if i in A[k] and norm(T[i]) != norm(A[k][i])]
        if m or e or d: out.append(f"{k}: {len(m)} missing {len(e)} extra {len(d)} different" + (f" {norm(T[d[0]])[:200]} / {norm(A[k][d[0]])[:200]}" if d else "") + (f" {[T[i]['t'] for i in m][:4]}" if m else ""))
    return (not out, out)
def swipe(x0, y0, x1, y1, ms=500): sh(f"input swipe {x0} {y0} {x1} {y1} {ms}"); time.sleep(.25)
def colour(d, rgb, tol=45):
    from PIL import Image
    im = Image.open(io.BytesIO(d)).convert("RGB"); im = im.resize((im.width // 4, im.height // 4)); return sum(1 for p in im.getdata() if all(abs(a - b) < tol for a, b in zip(p, rgb)))
def jpg(rgb):
    from PIL import Image
    b = io.BytesIO(); Image.new("RGB", (640, 480), rgb).save(b, "JPEG", quality=90); return base64.b64encode(b.getvalue()).decode()

# ---------- a friend on the site shares an old note, the app joins with the link
C1 = "ABC234"; a, b, c = uid(), uid(), uid(); photo = {"t": "img", "id": uid(), "q": 1, "x": 60, "y": 420, "w": 320, "h": 240, "mid": "photo1xx"}
big = [stk(10 + i % 12 * 44, 20 + i // 12 * 17, n=40) for i in range(500)]
peer("host", c=C1, notes=[{"name": "Old note", "inf": 0, "cv": 0, "sc": "", "fl": 0}], pages=[{"id": a, "q": PQ, "o": [stk(40, 60), stk(40, 120, "ink"), {"t": "tx", "id": uid(), "q": 1, "x": 40, "y": 200, "w": 300, "h": 50, "tx": "Text from the site", "c": "#44ff88", "s": 38, "b": 1, "i": 0, "u": 0}, photo]}, {"id": b, "q": PQ, "o": big, "parts": 2}, {"id": c, "q": {**PQ, "bg": "#ffffff"}, "o": []}], media=[{"id": "photo1xx", "mime": "image/jpeg", "d": jpg((30, 160, 230))}])
sh(f"am start -a android.intent.action.VIEW -d 'https://progress-seventeen.netlify.app/?live={C1}' app.seventeen"); time.sleep(3); shot("link")
for _ in range(3):
    if tap("Open", last=True, wait=8, tries=5): break
    tap("PROFILE", tries=1); tap("More Productivity Apps", exact=False, tries=1)
s = shot("joined"); until("joining by link: the whole old note is in the app (3 pages, 505 things)", lambda: same(), 40)
until("the text from the site shows on the screen", lambda: (colour(pic(), (0x44, 0xff, 0x88)) > 60, "no green"), 15); until("the photo from the site shows on the screen", lambda: (colour(pic(), (30, 160, 230)) > 800, "no blue"), 40); shot("photo")
def frames(w, sec=6):
    sh("dumpsys gfxinfo app.seventeen reset"); time.sleep(sec); g = sh("dumpsys gfxinfo app.seventeen"); say(w, "frames in", sec, "s:", re.findall(r"Total frames rendered: (\d+)", g)[:1]); return g
frames("     a note with nothing happening:")
if os.path.exists(HERE + "/live/lag"): # only measure: how long a friend's line takes, with and without anything to paint
    def flow(w, pg, sec=20, gap=.25):
        sh("logcat -c"); t0 = time.time(); k = 0; sh("dumpsys gfxinfo app.seventeen reset")
        while time.time() - t0 < sec:
            z = stk(20 + k % 2 * 260, 30 + k % 14 * 52, n=80, c="#00e5ff"); k += 1
            for f in range(0, 160, 40):
                op = {"k": "a", "pg": pg, "id": z["id"], "f": f, "p": z["p"][f:f + 40], "r": z["pr"][f // 2:f // 2 + 20]}
                if not f: op["s"] = {"c": z["c"], "w": 3, "a": 1, "k": "cal"}
                peer("op", op=op); time.sleep(gap)
            peer("op", op={"k": "u", "pg": pg, "id": z["id"], "o": z}); time.sleep(.3)
        g = sh("dumpsys gfxinfo app.seventeen"); lg = sh("logcat -d -s S17LIVE:I"); say(w, "lag", [int(x) for x in re.findall(r"(\d+)ms old", lg)][::4], "frames", re.findall(r"Total frames rendered: (\d+)", g)[:1]); say("   another friend's lag", (peer("wlag") or [])[::4]); time.sleep(20)
    def busy():
        pid = sh("pidof app.seventeen").strip(); return [l.strip() for l in sh(f"top -H -b -d 4 -n 2 -p {pid} -o %CPU,CMD -s 1").split("%CPU")[-1].splitlines()[1:12]]
    import threading
    def prof(w, pg):
        r = {}; pid = sh("pidof app.seventeen").strip()
        def bg(): time.sleep(5); r["busy"] = busy(); r["sp"] = sh(f"su 0 simpleperf record -p {pid} -g --duration 6 -o /data/local/tmp/p.data 2>&1 | tail -2; su 0 simpleperf report -i /data/local/tmp/p.data --sort comm,symbol 2>/dev/null | head -60; su 0 simpleperf report -i /data/local/tmp/p.data --sort comm 2>/dev/null | head -16", 120)
        t = threading.Thread(target=bg); t.start(); flow(w, pg, 24); t.join(); say("   busy", r.get("busy")); say(r.get("sp"))
    peer("watcher"); time.sleep(3); flow("page on screen", a); flow("another page", b); prof("page on screen again", a); say(sh("top -b -n 1 -m 14")); say(subprocess.run("nproc; top -b -n 1 | head -20", shell=True, capture_output=True, text=True).stdout); sys.exit()
# writing both ways
def part(o, pg):
    n = len(o["p"]); m = 40
    for f in range(0, n, m):
        op = {"k": "a", "pg": pg, "id": o["id"], "f": f, "p": o["p"][f:f + m], "r": o["pr"][f // 2:(f + m) // 2]}
        if not f: op["s"] = {"c": o["c"], "w": o["w"], "a": o["a"], "k": o["k"]}
        peer("op", op=op); time.sleep(.28)
o = stk(30, 640, n=170, c="#ff00ff"); part(o, a); mg = 0
for _ in range(6):
    s = pic(); mg = max(mg, colour(s, (255, 0, 255), 90))
    if mg > 20: break
shot("drawing"); ok("a line shows in the app while the friend is still drawing it", mg > 20, mg); ok("and it is not kept as a finished line yet", o["id"] not in json.dumps(acc()["pages"])); shot("while_drawing"); peer("op", op={"k": "u", "pg": a, "id": o["id"], "o": o})
n0 = len(peer("ops")); W = [int(v) for v in re.findall(r"\d+", sh("wm size"))[-2:]]; bc("pen"); X, Y = W
for i in range(4): swipe(int(X * .2), int(Y * (.35 + i * .04)), int(X * .75), int(Y * (.37 + i * .04)), 900)
until("what is drawn in the app reaches the friend (4 lines)", lambda: (sum(1 for x in peer("ops")[n0:] if x["k"] == "u") >= 4, [x["k"] for x in peer("ops")[n0:]]), 20); ks = [x["k"] for x in peer("ops")[n0:]]; ok("and long lines are sent while they are being drawn", "a" in ks, ks); shot("drawn")
bc("tx"); sh(f"input tap {int(X * .3)} {int(Y * .72)}"); time.sleep(2); n1 = len(peer("ops")); sh("input text HelloFriend"); until("words typed in the app show at the friend while typing", lambda: (any(x["k"] == "u" and "HelloFriend" in json.dumps(x["o"]) for x in peer("ops")[n1:]), peer("ops")[n1:]), 12); shot("typing"); sh("input keyevent 4"); time.sleep(1.5); bc("pen")
if not find("Back to library"): sh("input keyevent 4"); time.sleep(1)
bc("pen", "photo"); until("a photo added in the app goes to the friend in pieces", lambda: (any(x["k"] == "f" for x in peer("ops")), [x["k"] for x in peer("ops")]), 25); shot("app_photo")
for z in [{"k": "u", "pg": a, "id": "sticky01", "o": {"t": "st", "id": "sticky01", "q": 1, "x": 300, "y": 40, "w": 180, "h": 120, "tx": "Sticky", "c": "#111111", "f": "#ffee88", "s": 20, "b": 0, "i": 0, "u": 0}}, {"k": "m", "pg": a, "u": [stk(300, 300 + i * 20) for i in range(8)], "d": [o["id"]]}, {"k": "g", "pg": "newpage1", "id": "newpage1", "ni": 0, "q": {**PQ, "bg": "#223344"}}, {"k": "l", "id": "@0", "ni": 0, "l": [a, "newpage1", b, c]}, {"k": "u", "pg": "newpage1", "id": "np1", "o": {**stk(50, 50), "id": "np1"}}]: peer("op", op=z)
for _ in range(3): # the text box is closed by tapping beside it
    if any(n[0] == "HelloFriend" for n in nodes()): sh(f"input tap {int(X * .8)} {int(Y * .2)}"); time.sleep(1.5)
until("stickies, many at once, erasing and a new page arrive in the app", lambda: same(), 30); nd = [x for x in acc()["nodes"] if x.get("live") == C1]; pg = [acc()["pages"].get(i, {}).get("lv") for i in nd[0]["pg"]] if nd else []; ok("the pages are in the same order", pg == [a, "newpage1", b, c], pg); shot("all")
# a friend writes for a while: every new line shows within a moment, and the app stays quick
sh("logcat -c"); t0 = time.time()
for i in range(14):
    z = stk(20 + i % 2 * 260, 30 + i * 52, n=80, c="#00e5ff")
    for f in range(0, 160, 40):
        op = {"k": "a", "pg": a, "id": z["id"], "f": f, "p": z["p"][f:f + 40], "r": z["pr"][f // 2:f // 2 + 20]}
        if not f: op["s"] = {"c": z["c"], "w": 3, "a": 1, "k": "cal"}
        peer("op", op=op); time.sleep(.25)
    peer("op", op={"k": "u", "pg": a, "id": z["id"], "o": z}); time.sleep(.3)
time.sleep(1); lg = sh("logcat -d -s S17LIVE:I"); st = [int(x) for x in re.findall(r"STALL (\d+) ms", lg)]; tm = re.findall(r"TIME (\S+).*? (\d+) ms", lg); ag = [int(x) for x in re.findall(r"(\d+)ms old", lg)]; say(f"     from the friend to the app: {ag}"); say(f"     a friend wrote 14 lines in {time.time() - t0:.0f}s: long frames {st}, slowest work {sorted(((int(b), a) for a, b in tm), reverse=True)[:4]}"); ok("the app's own work for a friend's line takes no time you can feel", not [1 for a, b in tm if a == "show" and int(b) > 150], tm); shot("friend_wrote"); until("all of it is there", lambda: same(), 60)
# the internet goes away on the app
sh("svc wifi disable"); sh("svc data disable"); time.sleep(3)
for i in range(3): swipe(int(X * .2), int(Y * (.55 + i * .03)), int(X * .6), int(Y * (.55 + i * .03)), 300)
for i in range(4): peer("op", op={"k": "u", "pg": a, "id": f"offl{i}", "o": {**stk(100, 500 + i * 15), "id": f"offl{i}"}})
time.sleep(5); sh("svc wifi enable"); sh("svc data enable"); until("no internet for a while: nothing is lost on either side", lambda: (same()[0] and "offl3" in json.dumps(acc()["pages"]), same()[1]), 70)
# the app is closed in the middle
swipe(int(X * .2), int(Y * .8), int(X * .7), int(Y * .8), 300); time.sleep(.4); sh("am force-stop app.seventeen")
for i in range(4): peer("op", op={"k": "u", "pg": a, "id": f"away{i}", "o": {**stk(120, 560 + i * 15), "id": f"away{i}"}})
peer("op", op={"k": "d", "pg": a, "id": "sticky01"}); before = peer("room"); sh("am start -n app.seventeen/.MainActivity --es shot_emu 10.0.2.2"); time.sleep(12); shot("again")
for _ in range(3):
    if find("Old note", exact=False) or find("Back to library"): break
    tap("PROFILE", tries=1) or tap(NM, exact=False, tries=1); tap("More Productivity Apps", exact=False, tries=2); tap("Open", tries=2, wait=3)
find("Back to library") or tap("Old note", exact=False, wait=6); shot("reopened"); until("closed in the middle and opened again: the app has everything", lambda: (same()[0] and "away3" in json.dumps(acc()["pages"]), same()[1]), 60); af = peer("room"); lost = [i for i in before[a] if i not in af[a]]; ok("and it took nothing away from the friend", not lost, lost)
swipe(int(X * .25), int(Y * .3), int(X * .7), int(Y * .33), 500); time.sleep(3); ok("still in step after that", same()[0], same()[1]); shot("end_join")
peer("mode", mode="view"); time.sleep(4); n2 = len(peer("ops")); swipe(int(X * .25), int(Y * .4), int(X * .7), int(Y * .43), 500); time.sleep(3); ok("view only: the app cannot draw any more", not [x for x in peer("ops")[n2:] if x["k"] in "um"], peer("ops")[n2:]); shot("view_only")

# ---------- the app shares its own note, the friend on the site joins
sh("input keyevent 4"); time.sleep(3); shot("lib")
for _ in range(4):
    sh("am broadcast -a app.seventeen.SHOTNB"); time.sleep(6)
    if find("Back to library"): break
bc("pen"); [swipe(int(X * .2), int(Y * (.3 + i * .05)), int(X * .75), int(Y * (.32 + i * .05)), 500) for i in range(5)]; bc("pen", "photo"); bc("pen"); time.sleep(3); shot("own_note"); bc("pen", "livestart"); time.sleep(2); shot("start_dialog")
tap("Can edit", exact=False, tries=1) ; tap("Edit", exact=False, tries=1); shot("start_dialog2"); tap("Start", wait=10); shot("started"); bc("pen", "liveinfo"); time.sleep(2); C2 = ""
for n in nodes():
    m = re.search(r"\b[A-Z0-9]{3}-[A-Z0-9]{3}\b", n[0] or "")
    if m: C2 = m.group(0).replace("-", ""); break
shot("code"); ok("the app shows a code", bool(C2)); sh("input keyevent 4"); time.sleep(1); r = peer("join", c=C2) if C2 else None
if r:
    d = r["d"]; o0 = [z for x in r["pg"].values() for z in json.loads(x["j"]).get("o", [])]; ok("the friend gets the old note: 5 lines and the photo", sum(z["t"] == "s" for z in o0) == 5 and sum(z["t"] == "img" for z in o0) == 1, [z["t"] for z in o0]); say("room", {k: v for k, v in d.items() if k != "host"})
    mid = [z.get("mid") for z in o0 if z["t"] == "img"]; until("the photo's file is in the room", lambda: ([True, 0] if mid and mid[0] in (peer("join", c=C2) or {"media": {}})["media"] else [False, mid]), 25); key = [k for k, x in r["pg"].items() if not x.get("of")][0]; peer("op", op={"k": "h"})
    if d.get("mode") == "edit":
        peer("op", op={"k": "u", "pg": key, "id": "frtext01", "o": {"t": "tx", "id": "frtext01", "q": 1, "x": 60, "y": 300, "w": 300, "h": 50, "tx": "Text by a friend", "c": "#44ff88", "s": 40, "b": 1, "i": 0, "u": 0}}); peer("op", op={"k": "f", "id": "frphoto1", "i": 0, "n": 1, "d": jpg((240, 200, 20)), "m": {"mime": "image/jpeg", "k": "i"}}); peer("op", op={"k": "u", "pg": key, "id": "frimg001", "o": {"t": "img", "id": "frimg001", "q": 1, "x": 60, "y": 500, "w": 300, "h": 220, "mid": "frphoto1"}})
        until("the friend's text shows in the app", lambda: (colour(pic(), (0x44, 0xff, 0x88)) > 60, "no green"), 15); until("the friend's photo shows in the app", lambda: (colour(pic(), (240, 200, 20)) > 700, "no yellow"), 25); until("and both are kept in the account", lambda: ("frtext01" in json.dumps(acc()["pages"]) and "frphoto1" in acc()["media"], acc()["media"]), 30); shot("host_got")
        n3 = len(peer("ops")); swipe(int(X * .2), int(Y * .7), int(X * .8), int(Y * .72), 900); until("the host's new line reaches the friend", lambda: (any(x["k"] == "u" for x in peer("ops")[n3:]), [x["k"] for x in peer("ops")[n3:]]), 12); until("host and friend have the same", lambda: same(), 25)
    bc("pen", "liveinfo"); time.sleep(1.5); tap("Stop sharing", wait=6); until("stopped: the room is empty and gone", lambda: ((lambda q: (not q["room"] and not q["ops"] and not q["pg"] and not q["media"], q))(peer("left", c=C2))), 25); ok("the host keeps the note", "frtext01" in json.dumps(acc()["pages"])); shot("stopped")
cr = sh("logcat -d | grep -E 'FATAL EXCEPTION|Process: app.seventeen|AndroidRuntime: ' | head -30"); ok("the app never crashed", "app.seventeen" not in cr, cr); say(f"app live: {'all good' if not bad else str(len(bad)) + ' FAILED'}")
