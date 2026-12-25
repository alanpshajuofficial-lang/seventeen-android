"""Every button of the real app outside Ink, in an Android emulator, against a pretend database on this machine (never the real one)."""
import datetime, json, os, re, subprocess, sys, time, urllib.request
OUT = sys.argv[1]; os.makedirs(OUT, exist_ok=True)
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "live_e2e.py")).read()
exec(src[:src.index("P = subprocess.Popen")]); exec(src[src.index("def until("):src.index("random.seed(")])
B = "http://localhost:8080/v1/projects/seventeen-progress/databases/(default)/documents"
def rq(m, p, d=None):
    r = urllib.request.Request(B + p, method=m, data=json.dumps(d).encode() if d is not None else None, headers={"Authorization": "Bearer owner", "Content-Type": "application/json"})
    try: return json.loads(urllib.request.urlopen(r, timeout=20).read() or "{}")
    except urllib.error.HTTPError as e: return {"err": e.code}
def enc(v):
    if v is None: return {"nullValue": None}
    if isinstance(v, bool): return {"booleanValue": v}
    if isinstance(v, int): return {"integerValue": str(v)}
    if isinstance(v, float): return {"doubleValue": v}
    if isinstance(v, str): return {"stringValue": v}
    if isinstance(v, list): return {"arrayValue": {"values": [enc(x) for x in v]}}
    return {"mapValue": {"fields": {k: enc(x) for k, x in v.items()}}}
def dec(v):
    k, x = next(iter(v.items()))
    return {"integerValue": lambda: int(x), "arrayValue": lambda: [dec(y) for y in x.get("values", [])], "mapValue": lambda: {a: dec(b) for a, b in x.get("fields", {}).items()}}.get(k, lambda: x)()
def get(p): return {k: dec(v) for k, v in rq("GET", p).get("fields", {}).items()}
def put(p, d, only=True): return rq("PATCH", p + ("?" + "&".join("updateMask.fieldPaths=" + k for k in d) if only else ""), {"fields": {k: enc(v) for k, v in d.items()}})
def K(o=0): return (datetime.date.fromisoformat(sh("date +%Y-%m-%d").strip()) + datetime.timedelta(days=o)).isoformat()
H = 3600000; NM = "Aud" + str(int(time.time()))[-6:]
def launch(create, extra=""): sh("am force-stop app.seventeen"); time.sleep(1); sh(f"am start -n app.seventeen/.MainActivity --es shot_emu 10.0.2.2 --es shot_name {NM} --es shot_pass ShotPass123 --ez shot_create {'true' if create else 'false'} {extra}"); time.sleep(12)
def texts(): return [n[0] for n in nodes() if n[0]]
def has(t): return any(t.lower() in x.lower() for x in texts())
def down(n=1):
    for _ in range(n): sh("input swipe 70 1700 70 900 250"); time.sleep(.6)
def up(n=8):
    for _ in range(n): sh("input swipe 70 900 70 2000 250"); time.sleep(.15)
    time.sleep(.6)
def seek(t, exact=True, n=14, top=700, bottom=2150):
    for _ in range(n):
        f = find(t, exact)
        if f and top < f[2] < bottom: return f
        if f and f[2] >= bottom: sh("input swipe 70 1500 70 1100 250")
        elif f and f[2] <= top: sh("input swipe 70 1100 70 1500 250")
        else: sh("input swipe 70 1700 70 1000 250")
        time.sleep(.7)
    return find(t, exact)
def press(t, exact=True, wait=1.0, **k):
    f = seek(t, exact, **k)
    if not f: say("MISSING", t, texts()[:40]); return False
    sh(f"input tap {f[1]} {f[2]}"); time.sleep(wait); return True
ONLY = os.path.join(HERE, "only.txt") # a short run while working on one thing: part names, one per line
ONLY = [l.strip() for l in open(ONLY)] if os.path.exists(ONLY) else []
def part(name):
    def w(f):
        if ONLY and name not in ONLY: return
        # every part starts from a clean app: internet on, the app in front, no sheet left open
        sh("cmd connectivity airplane-mode disable; cmd statusbar collapse")
        if "app.seventeen" not in sh("dumpsys activity activities | grep -i resumed"): sh("am start -n app.seventeen/.MainActivity"); time.sleep(5)
        for _ in range(3):
            if not (find("Save day") or find("Cancel")): break
            tap("Cancel", wait=1.5)
        try: calm(); f()
        except Exception as e:
            ok(name + " [stopped]", False, repr(e)); shot("stopped_" + re.sub(r"\W+", "_", name))
            if "app.seventeen" not in sh("dumpsys activity activities | grep -i resumed"): # the app is gone: say why, and open it again for the next part
                why = sh("logcat -d -b crash | tail -60") + sh("logcat -d -b events | grep -E 'am_(crash|anr|kill|proc_died|finish_activity|destroy_activity|pause_activity)|wm_(finish|destroy|pause|stop)_activity' | grep -i seventeen | tail -15") + sh("dumpsys activity exit-info app.seventeen | head -30")
                say("     THE APP IS GONE:", why); sh("am start -n app.seventeen/.MainActivity"); time.sleep(8)
    return w
sh("settings put global hide_error_dialogs 1"); sh("settings put secure immersive_mode_confirmations confirmed"); sh("settings put secure anr_show_background 0")
def calm():
    """the pretend phone's own "isn't responding" pop-ups cover the app: close them"""
    for _ in range(6):
        w = [n for n in nodes() if n[0] == "Wait"]
        if not w: return
        sh(f"input tap {w[0][1]} {w[0][2]}"); time.sleep(4)
sh("am force-stop com.google.android.apps.nexuslauncher"); time.sleep(25); calm()
sh("pm grant app.seventeen android.permission.POST_NOTIFICATIONS"); launch(True, "--ez shot_setup true"); calm(); shot("first_question"); ok("a new account is asked for a starting point", has("Pick a starting point"), texts()[:20])
time.sleep(3); tap("Freelancer"); down(2); press("Start", n=3, top=200, bottom=2380); time.sleep(4); shot("today")
U = [d["name"].split("/")[-1] for d in rq("GET", "/users?pageSize=50").get("documents", []) if dec(d["fields"].get("name", {"stringValue": ""})) == NM][0]; A = f"/users/{U}"; D = lambda o=0: f"{A}/days/{K(o)}"
a = get(A); ok("the choice is saved", a.get("setupDone") is True and [c["name"] for c in a["cfg"]["cats"]] == ["Client work", "Admin & pitching", "Learning"], a.get("cfg"))
put(A, {"cfg": {"v": 1, "catMode": "default", "chk": 40, "cats": [{"id": "study", "name": "Study", "hours": 7.0, "weight": 3.0}, {"id": "prod", "name": "Productive", "hours": 4.0, "weight": 1.0}], "waste": {"on": True, "mode": "default", "v": 2}, "idle": {"on": False}}})
def day(o, t, **k): return {"key": K(o), "t": t, "ck": {}, "t0": t, "k0": {}, "rn": {}, "tv": 2, **k}
def plan(): return {"locked": True, "at": 1, "tasks": [{"id": "c1", "kind": "counter", "text": "water", "weight": 5.0, "target": 30, "count": 0, "done": False}, {"id": "c2", "kind": "counter", "text": "pray", "weight": 5.0, "target": 2, "count": 2, "done": False}, {"id": "t1", "kind": "task", "text": "video", "weight": 10.0, "target": 0, "count": 0, "done": False}]}
cn = lambda i: [t for t in get(D())["plan"]["tasks"] if t["id"] == i][0]

@part("counters")
def _():
    put(D(), day(0, {}, plan=plan()), False); time.sleep(3)
    m = seek("Take one off water"); p = seek("Add one to water"); m = find("Take one off water"); shot("counters")
    sh(f"input tap {p[1]} {p[2]}"); time.sleep(1.5); ok("plus: 0 to 1", cn("c1")["count"] == 1, cn("c1")); sh(f"input tap {m[1]} {m[2]}"); time.sleep(1.5); ok("minus right after plus: 1 to 0 (this was broken)", cn("c1")["count"] == 0, cn("c1"))
    sh("; ".join([f"input tap {p[1]} {p[2]}"] * 12)); time.sleep(12); a1 = cn("c1")["count"]; ok("12 quick taps: what you see is what is saved", str(a1) in texts() and 9 <= a1 <= 12, (a1, texts()[:12])); say("     taps the pretend phone passed on:", a1, "of 12")
    sh("; ".join([f"input tap {m[1]} {m[2]}"] * 5)); time.sleep(8); a2 = cn("c1")["count"]; ok("5 quick minus: seen and saved are the same", str(a2) in texts() and a1 - 5 <= a2 < a1, (a1, a2, texts()[:12]))
    x = plan(); put(D(), {"plan": x}); time.sleep(2); [sh(f"input tap {p[1]} {p[2]}") for _ in range(10)]; time.sleep(3); ok("10 taps one after another: exactly 10", cn("c1")["count"] == 10, cn("c1"))
    x = plan(); x["tasks"][0]["count"] = 20; put(D(), {"plan": x}); time.sleep(2.5); sh(f"input tap {m[1]} {m[2]}"); time.sleep(1.5); ok("minus after another device changed it: 19", cn("c1")["count"] == 19, cn("c1"))
    sh(f"input swipe {p[1]} {p[2]} {p[1]} {p[2]} 3000"); time.sleep(2); ok("holding plus stops at the target", cn("c1")["count"] == 30, cn("c1")); sh(f"input swipe {m[1]} {m[2]} {m[1]} {m[2]} 14000"); time.sleep(2); ok("holding minus stops at zero", cn("c1")["count"] == 0, cn("c1"))
    press("Take one off pray", wait=1.5); ok("a full counter goes back", cn("c2")["count"] == 1, cn("c2")); press("video", wait=1.5); ok("tick a task", cn("t1")["done"] is True); press("video", wait=1.5); ok("untick it", cn("t1")["done"] is False); shot("counters_after")

@part("draft")
def _():
    put(D(), {"plan": {"locked": False, "at": 0, "tasks": [{"id": "h1", "kind": "task", "text": "half", "weight": 0.5, "target": 0, "count": 0, "done": False}]}}); time.sleep(4); up(); seek("half"); time.sleep(3); ok("just looking at a draft changes nothing", cn("h1")["weight"] == 0.5, cn("h1"))
    l = seek("Lock plan"); sh(f"input tap {l[1]} {l[2]}; sleep 0.6; input tap {l[1]} {l[2]}"); time.sleep(2.5); ok("lock the plan", get(D())["plan"]["locked"] is True, get(D())["plan"])

@part("stopwatch and pill")
def _():
    up(); f = seek("Pick a goal", False); press("Study", n=3, wait=1.5, top=900) if not find("Resume") else None
    sw = lambda: get(A).get("sw", {})
    f = [n for n in nodes() if n[0] == "Study"]; 
    if sw().get("cat") != "study" and f: sh(f"input tap {f[-1][1]} {f[-1][2]}"); time.sleep(1.5)
    ok("goal chosen", sw().get("cat") == "study", sw()); s = [n for n in nodes() if n[0] == "Start"]; sh(f"input tap {s[0][1]} {s[0][2]}"); time.sleep(3); ok("stopwatch runs", sw().get("running") is True, sw()); up(); shot("pill")
    q = find("is counting", False); ok("the header shows the running clock", q is not None, texts()[:15]); sh(f"input tap {q[1]} {q[2]}; input tap {q[1]} {q[2]}"); time.sleep(3); ok("two taps on it: next goal", sw().get("cat") == "prod" and sw().get("running") is True, sw())
    tap("History"); time.sleep(2); q = find("is counting", False); ok("it also shows on History", q is not None); sh(f"input tap {q[1]} {q[2]}"); time.sleep(3); ok("one tap goes to the clock", has("Stopwatch"), texts()[:25]); shot("jumped"); press("Pause", wait=2); ok("paused", sw().get("running") is False); ok("both goals got their time", {r[0] for r in get(D())["rn"].values()} == {"study", "prod"}, get(D()).get("rn")); press("Reset", wait=2); ok("reset", sw().get("base") == 0, sw())

@part("timers")
def _():
    T = lambda: get(A)["timers"]
    seek("Countdown timers"); 
    if not find("Add a timer"): press("Countdown timers", wait=1.2)
    press("Add a timer", wait=2); ok("add a timer", len(T()) == 1, T()); press("Name", wait=.8); sh("input text FR"); time.sleep(.3); shot("timer_name"); sh("input keyevent 4"); time.sleep(2); ok("the name is saved without pressing Done", T()[0]["name"] == "FR", T()[0])
    fr = find("FR"); b = [n for n in nodes() if re.fullmatch(r"\d\d", n[0]) and n[2] > fr[2]][:3]; ok("three boxes", len(b) == 3, texts()[:30]); sh(f"input tap {b[1][1]} {b[1][2]}"); time.sleep(.8); sh("input keyevent 67"); time.sleep(1.8); shot("timer_cleared"); ok("the timer stays above the keyboard", find("FR") is not None and find("FR")[2] < 1500, find("FR")); sh("input text 7"); time.sleep(.3); sh("input keyevent 4"); time.sleep(2); tap("FR"); time.sleep(1); sh("input keyevent 4"); time.sleep(1); ok("clear the minutes, wait, type 7: seven minutes", T()[0]["total"] == 420, T()[0])
    seek("FR"); fr = find("FR"); b = [n for n in nodes() if re.fullmatch(r"\d\d", n[0]) and n[2] > fr[2]]; y = [n for n in b if n[0] == "07"][0]; sh(f"input tap {y[1]} {y[2]}"); time.sleep(.8); shot("timer_box"); sh("input text 9"); time.sleep(2.2); ok("tap a box and type 9: it replaces the old number", T()[0]["total"] == 540, T()[0]); sh("input keyevent 4"); time.sleep(1); x = T(); x[0].update(total=8, left=8, cat="study"); put(A, {"timers": x}); time.sleep(2.5); seek("FR"); s = [n for n in nodes() if n[0] == "Start"]; sh(f"input tap {s[-1][1]} {s[-1][2]}"); time.sleep(1.5); ok("timer runs", T()[0]["running"] is True, T()[0]); up(); tap("Board"); time.sleep(11); shot("rings_on_board"); t = T()[0]; ok("a timer finishes on another page too", t["done"] is True and t["running"] is False, t); ok("its 8 seconds are counted", any("@t" in k and 7500 < r[2] - r[1] < 8500 for k, r in get(D())["rn"].items()), get(D())["rn"])
    tap("Today"); time.sleep(1.5); x = T(); x[0].update(total=90); put(A, {"timers": x}); time.sleep(2); press("Restart", wait=1.5); ok("restart", T()[0]["running"] is True, T()[0]); r = [n for n in nodes() if n[0] == "Reset"]; sh(f"input tap {r[-1][1]} {r[-1][2]}"); time.sleep(2); ok("reset", T()[0]["left"] == 90 and T()[0]["done"] is False and T()[0]["running"] is False, T()[0])

@part("history and sheet")
def _():
    old = {"v": 1, "catMode": "custom", "chk": 40, "cats": [{"id": "math", "name": "Maths", "hours": 4.0, "weight": 1.0}], "waste": {"on": True, "mode": "default", "v": 2}, "idle": {"on": False}}
    put(A, {"cfgLog": [{"id": K(-1), "cfg": old}]}); put(D(-2), day(-2, {"math": 4 * H}), False); put(D(-3), day(-3, {"math": 1 * H}), False); put(D(-4), day(-4, {"math": 2 * H}, win=[int(time.time() * 1000) - 4 * 86400000 - 12 * H, int(time.time() * 1000) - 4 * 86400000, 0]), False)
    up(); tap("Board"); tap("History"); time.sleep(5); shot("history"); S = texts(); ok("old days keep their own goals and score", "100" in S, S); seek("Days"); down(2); shot("days"); f = find("4h 00m"); sh(f"input tap {f[1]} {f[2]}"); time.sleep(2.5); ok("the sheet shows that day's goal", has("Maths") and has("Maths 100 of 100"), texts()); shot("sheet"); d = find(K()[:4], False); sh(f"input tap {d[1]} {d[2]}"); time.sleep(2); n = str(int(K(-3)[8:])); tap(n, last=False); tap("OK", wait=3); shot("sheet_other_date"); ok("another date shows its own hours", has("Maths 25 of 100"), texts()); sh("input keyevent 4"); time.sleep(1.5)

@part("report")
def _():
    up(); tap("Profile and settings"); time.sleep(4); press("Report and data", wait=2); shot("report"); S = texts(); ok("the report scores old days with their own goals, like History", "100" in S, S)

@part("no-cheat by default")
def _():
    sh("input keyevent 4"); rq("DELETE", D()); put(A, {"ncDefault": True}); time.sleep(2); up(); tap("Today"); time.sleep(3); shot("nc_default"); ok("a day that starts locked has no Adjust hours", seek("Timers below add", False, n=6) is not None and find("Adjust hours") is None, texts()[:40]); put(A, {"ncDefault": False}); time.sleep(1)

@part("board")
def _():
    n = int(time.time() * 1000); put(A, {"groups": [{"code": "S17-ABCDEFGHJK", "name": "gang"}]}); put("/groups/S17-ABCDEFGHJK/members/" + U, {"uid": U, "name": NM, "at": n}, False); put("/groups/S17-ABCDEFGHJK/members/FRIEND", {"uid": "FRIEND", "name": "Anu", "at": n}, False)
    put("/groups/S17-ABCDEFGHJK/board/FRIEND_x", {"name": "Anu", "groups": ["S17-ABCDEFGHJK"], "today": 10, "dk": K(), "avg7": 5, "days": 1, "nc": False, "ncd": 0, "updated": n - 600000, "at": n - 600000, "u": "FRIEND", "s": "x", "sh": 0, "ft": [20, 33] + [40] * 15, "fa": [6, 8] + [9] * 15}, False)
    up(); tap("Board"); time.sleep(7); shot("board"); S = texts(); ok("a friend's score keeps climbing while his clock runs", "33" in S or "34" in S, S)
    put("/groups/S17-ABCDEFGHJK/board/FRIEND_x", {"today": 77, "at": int(time.time() * 1000), "ft": []}); time.sleep(4); ok("a friend's new score shows within seconds", "77" in texts(), texts())
    tap("Today"); put(D(), day(0, {"study": 7 * H}), False); time.sleep(14); l = [d for d in rq("GET", "/groups/S17-ABCDEFGHJK/board").get("documents", []) if "FRIEND" not in d["name"]]; ok("my new score reaches the board from Today", l and dec(l[0]["fields"]["today"]) == 75, l and l[0]["fields"].get("today"))

@part("every settings page")
def _():
    up(); tap("Profile and settings"); time.sleep(2)
    for g, items in (("Tracking and rules", ("What you track", "Repeating items", "Wasted time", "Idle time", "No-cheat")), ("Board, history and calendar", ("Leaderboard", "History sharing", "Google Calendar")), ("Sounds", ()), ("More Productivity Apps", ())):
        press(g, wait=1.2, top=400); 
        for i in items: press(i, wait=1.5, top=400); shot("p_" + re.sub(r"\W+", "_", i)); sh("input keyevent 4"); time.sleep(1)
        if not items: shot("p_" + re.sub(r"\W+", "_", g))
        sh("input keyevent 4"); time.sleep(1)
    press("Tracking and rules", wait=1, top=400); press("What you track", wait=1.2, top=400); tap("Custom", wait=2); ok("custom goals", get(A)["cfg"]["catMode"] == "custom"); press("+ Add a goal", wait=2); ok("add a goal", len(get(A)["cfg"]["cats"]) == 3, get(A)["cfg"]["cats"]); up(3); tap("Default", wait=2.5); sh("input keyevent 4"); time.sleep(1); press("What you track", wait=1.5, top=400); tap("Custom", wait=2.5); ok("Default and back keeps my goals", len(get(A)["cfg"]["cats"]) == 3, get(A)["cfg"]["cats"])

@part("offline")
def _():
    put(D(), day(0, {}, plan=plan()), False); up(); tap("Today"); time.sleep(3); p = seek("Add one to water"); m = find("Take one off water"); sh("cmd connectivity airplane-mode enable"); time.sleep(4); sh("; ".join([f"input tap {p[1]} {p[2]}"] * 6 + [f"input tap {m[1]} {m[2]}"] * 2)); time.sleep(2); shot("offline"); ok("counting without internet: 4", "4" in texts(), texts()[:30]); sh("cmd connectivity airplane-mode disable"); until("it reaches the cloud when the internet is back", lambda: (cn("c1")["count"] == 4, cn("c1")), 60)
@part("copy for AI and the 7-day average")
def _():
    for o in range(0, 9): rq("DELETE", D(-o))
    put(A, {"cfgLog": [], "cfg": {"v": 1, "catMode": "default", "chk": 40, "cats": [{"id": "study", "name": "Study", "hours": 7.0, "weight": 3.0}, {"id": "prod", "name": "Productive", "hours": 4.0, "weight": 1.0}], "waste": {"on": True, "mode": "default", "v": 2}, "idle": {"on": False}}})
    put(D(-1), day(-1, {"study": 7 * H, "prod": 4 * H}), False); put(D(-3), day(-3, {"study": 7 * H}), False); time.sleep(2)
    up(); tap("Board"); time.sleep(5); tap("History"); time.sleep(5); shot("history_avg"); S = texts(); ok("History: 100 + 75 over seven days = 25", "25" in S and "2 of 7 tracked" in S, S[:30])
    tap("Profile and settings"); time.sleep(4); press("Report and data", wait=2); press("Copy for AI", wait=1); d = pic(); shot("copy_ai"); time.sleep(4); sh("input tap 900 900"); ok("Copy for AI is there and the phone shows the copied text", find("Copy for AI") is not None and find("Download CSV") is not None, texts()); sh("input keyevent 4")

BLUE = (110, 168, 255); VIOLET = (177, 150, 255); PLAIN = (157, 180, 255)
DEN = [2.625]
def white(k=BLUE):
    """the middle of the notification's big coloured button, found in the picture (a ticking clock never lets Android describe the screen in words): the widest plain row of the button, above or below its sign"""
    from PIL import Image
    im = Image.open(io.BytesIO(pic())).convert("RGB"); w, h = im.size; px = im.load(); hit = lambda q: all(abs(a - b) < 4 for a, b in zip(q, k)); d = DEN[0]; rows = []
    for y in range(400, int(h * .8), 2):
        x = 0
        while x < w:
            if hit(px[x, y]):
                e = x
                while e < w and hit(px[e, y]): e += 1
                if 20 * d < e - x < 56 * d: rows.append((e - x, x, e, y))
                x = e
            x += 2
    rows = [r for r in rows if sum(1 for q in rows if abs((q[1] + q[2]) - (r[1] + r[2])) < 8 and abs(q[3] - r[3]) < 56 * d) >= 8] # round and tall; the line only has thin rows of this colour
    if not rows: return None
    n = max(rows); col = [r for r in rows if abs((r[1] + r[2]) - (n[1] + n[2])) < 8 and abs(r[3] - n[3]) < 56 * d]; return (n[1] + n[2]) // 2, (min(r[3] for r in col) + max(r[3] for r in col)) // 2
def push(k=BLUE, dx=0):
    p = white(k)
    if p: sh(f"input tap {p[0] + dx} {p[1]}")
    return p
def geo(k=BLUE):
    """measures the open notification in the picture: the gaps left and right of the line, how far the button is from the middle of the card, and where the dot is (0..1)"""
    from PIL import Image
    p = white(k)
    if not p: return None
    im = Image.open(io.BytesIO(pic())).convert("RGB"); w, h = im.size; px = im.load(); d = DEN[0]; cx, cy = p
    near = lambda q, c, t: all(abs(a - b) <= t for a, b in zip(q, c)); L = [x for x in range(w) if near(px[x, cy], (8, 9, 12), 3)]; l, e = L[0], L[-1]
    lt = tuple(round(a + (255 - a) * .62) for a in k); best = (0, 0, 0)
    for y in range(int(cy - 95 * d), int(cy - 28 * d)):
        x = l
        while x < e:
            if near(px[x, y], lt, 3):
                z = x
                while z < e and near(px[z, y], lt, 3): z += 1
                if 16 <= z - x <= 40 and all(near(px[(x + z) // 2, y + q], lt, 3) for q in (-6, -3, 3, 6)): best = max(best, (z - x, y, (x + z) / 2)) # round, not the bright edge of a wave
                x = z
            x += 1
    n, y, dot = best
    if not n: return None
    on = [x for x in range(l + 20, e - 20) if sum(px[x, y]) - sum(px[x, y - int(4 * d)]) > 24 or near(px[x, y], k, 6)]; a, b = on[0], on[-1] + 1
    return {"left": a - l, "right": e + 1 - b, "off": round(cx - (l + e) / 2, 1), "f": (dot - a - 6 * d) / (b - a - 12 * d)}
NOTE = lambda: sh("dumpsys notification --noredact")
def notes():
    """the notifications of the app that are up now: id -> its block of text"""
    t = NOTE(); t = t[t.index("Notification List:"):] if "Notification List:" in t else t; o = {}
    for b in t.split("NotificationRecord(")[1:]:
        if "pkg=app.seventeen" in b[:200]:
            i = re.search(r" id=(-?\d+)", b[:300]); o[int(i.group(1)) if i else -1] = b[:6000]
    return o
@part("the big clock")
def _():
    from PIL import Image
    sh("cmd overlay enable com.android.internal.display.cutout.emulation.tall"); time.sleep(3)
    ms = int(time.time() * 1000); put(A, {"timers": [{"id": "t1", "name": "Focus", "total": 5400, "left": 5400, "running": True, "endAt": ms + 5300000, "done": False, "cat": "study", "mark": ms, "rs": ms, "rv": 0, "dev": "x"}], "sw": {"base": 0, "running": False, "t0": 0, "cat": "study", "mark": 0, "rs": 0, "laps": [], "lastLap": 0}})
    sh("am start -n app.seventeen/.MainActivity"); time.sleep(3); up(); tap("Today"); time.sleep(3)
    for _ in range(3): # an earlier part can leave the timers folded, and a slow phone can miss the first look: fold and unfold until the timer is there
        if seek("Focus", n=6): break
        press("Countdown timers", wait=2)
    f = seek("Focus"); full = [n for n in nodes() if n[0] == "Full screen" and f and abs(n[2] - f[2]) < 130]; ok("a timer has a full-screen button", bool(full), texts()[:30])
    if not full: return
    shot("big_before"); rec = subprocess.Popen(["adb", "shell", "screenrecord", "--time-limit", "9", "--bit-rate", "12000000", "/sdcard/big.mp4"]); time.sleep(2); sh(f"input tap {full[0][1]} {full[0][2]}"); time.sleep(2.2)
    im = Image.open(io.BytesIO(pic())).convert("RGB"); w, h = im.size; top = [im.getpixel((x, y)) for y in range(2, 60, 6) for x in range(10, w, 24)]; ok("nothing of the page shows at the top", max(max(p) for p in top) < 40, max(top)); shot("big_open")
    sh("input keyevent 4"); time.sleep(1.5); shot("big_closed"); rec.wait(); subprocess.run(["adb", "pull", "/sdcard/big.mp4", os.path.join(OUT, "big.mp4")])
    ok("back closes it and the page is as before", has("Board") and has("Countdown timers"), texts()[:20]); f = [n for n in nodes() if n[0] == "Full screen"]
    if f:
        # a ticking clock keeps Android from describing the screen, so Pause is tapped where the picture shows it; the first touch brings faded buttons back
        sh(f"input tap {full[0][1]} {full[0][2]}"); time.sleep(1.5); sh("input tap 540 700"); time.sleep(.7); shot("big_buttons"); sh("input tap 540 700"); time.sleep(.7); sh("input tap 394 2188"); time.sleep(3); shot("big_paused")
        ok("Pause on the big clock", get(A)["timers"][0]["running"] is False, get(A)["timers"][0]); t = texts(); ok("only the big clock can be reached", "Reset" in t and "Board" not in t, t); sh("input keyevent 4"); time.sleep(1.5); ok("closed", has("Board"), texts()[:20])
    sh("cmd overlay disable com.android.internal.display.cutout.emulation.tall"); time.sleep(3)
@part("outside the app")
def _():
    T = lambda: get(A)["timers"]; sw = lambda: get(A).get("sw", {}); home = lambda: (sh("input keyevent 3"), time.sleep(2.5))
    def back(): sh("am start -n app.seventeen/.MainActivity"); time.sleep(3)
    def shade(n): sh("cmd statusbar expand-notifications"); time.sleep(2.5); shot(n)
    def hide(): sh("cmd statusbar collapse"); time.sleep(1.2)
    def go(t="Focus"):
        if t == "Focus" and not seek(t, n=6): press("Countdown timers", wait=1.5)
        for _ in range(6):
            f = seek(t); s = [n for n in nodes() if n[0] == "Start" and f and f[2] < n[2] < 2250]
            if s: sh(f"input tap {s[0][1]} {s[0][2]}"); return
            sh("input swipe 70 1600 70 1150 300"); time.sleep(1)
            f = find(t); s = [n for n in nodes() if n[0] == "Start" and f and f[2] < n[2] < 2250]
            if s: sh(f"input tap {s[0][1]} {s[0][2]}"); return
    tm = lambda s, **k: {"id": "t1", "name": "Focus", "total": s, "left": s, "running": False, "endAt": 0, "done": False, "cat": "study", "mark": 0, "rs": 0, "rv": 0, "dev": "", **k}
    sh("pm grant app.seventeen android.permission.POST_NOTIFICATIONS"); put(D(), day(0, {"study": int(2.6 * H), "prod": int(2.1 * H)}), False); put(A, {"timers": [tm(600)], "sw": {"base": 0, "running": False, "t0": 0, "cat": "study", "mark": 0, "rs": 0, "laps": [], "lastLap": 0}}); up(); tap("Today"); time.sleep(3)
    go("Stopwatch"); time.sleep(3); n = notes(); ok("the stopwatch shows as a notification", 17 in n and "Study" in n[17], list(n)); ok("the app is kept awake", "ClockService" in sh("dumpsys activity services app.seventeen"))
    home(); shade("note_light"); hide(); sh("cmd uimode night yes"); time.sleep(3); shade("note_stopwatch"); time.sleep(3); shot("note_seconds_move"); [shot(f"water{i}") for i in range(4)]
    push(dx=186); time.sleep(3.5); ok("Next goal in the notification", sw().get("cat") == "prod" and sw().get("running") is True, sw()); shot("note_next_goal"); q = push(VIOLET); time.sleep(3.5); b0 = sw(); shot("note_paused"); ok("Pause in the notification pauses the clock", b0.get("running") is False and b0.get("base", 0) > 3000, (q, b0)); ok("it stays, paused, with Resume", 18 in notes() and 17 not in notes(), list(notes()))
    r0 = get(D())["rn"]; time.sleep(34); ok("a paused clock adds no more time in the background", get(D())["rn"] == r0, (r0, get(D())["rn"])); hide(); shade("note_paused2"); push(VIOLET); time.sleep(3); ok("Resume goes on", sw().get("running") is True and sw().get("base") == b0.get("base"), sw()); ok("and the running notification is back", 17 in notes() and 18 not in notes(), list(notes()))
    put(A, {"sw": {**sw(), "running": False, "base": 9000}}); time.sleep(4); ok("paused on another device: the notification goes too", 17 not in notes(), list(notes())); hide()
    def run(total, left): ms = int(time.time() * 1000); return tm(total, left=left, running=True, endAt=ms + left * 1000, dev="x", mark=ms, rs=ms)
    for left in (3600, 1800, 360): # the line must tell the truth, and everything must sit in the middle
        back(); put(A, {"timers": [run(3600, left)]}); time.sleep(6); home(); time.sleep(3); shot(f"statusbar_{left}"); shade(f"true_{left}"); g = geo(); f = 1 - (T()[0]["endAt"] / 1000 - time.time()) / 3600; ok(f"{left}s left of an hour: the dot is where it should be", g and abs(g["f"] - f) < .012, (g, round(f, 4))); ok("the same gap left and right, the button in the middle", g and abs(g["left"] - g["right"]) <= 3 and abs(g["off"]) <= 3, g)
        if left != 1800: hide()
        else:
            push(); time.sleep(3.5); shot("true_paused"); ok("paused at half", T()[0]["running"] is False, T()[0]); push(dx=186); time.sleep(3.5); shot("true_paused_next"); ok("Next goal while paused: the goal changes, the clock stays paused", T()[0]["cat"] == "prod" and T()[0]["running"] is False and 18 in notes(), (T()[0], list(notes()))); sh("cmd statusbar collapse"); time.sleep(1)
        if left == 360: shade("true_360b"); sh("input swipe 540 760 540 560 200"); time.sleep(1.5); shot("small"); hide()
    # other screens: narrow, a Samsung (72 on both sides), large, tablet. Without a word from the user the notification must be even on all of them
    for name, size, den, fake in (("narrow", "1080x2400", 480, 0), ("samsung", "1080x2340", 450, 20), ("wide", "1080x2400", 360, 0), ("tablet", "1600x2560", 320, 0)):
        for total, left in ((3600, 2160), (6000, 5400)):
            sh(f"settings put global s17_fake {fake}"); sh(f"wm size {size}"); sh(f"wm density {den}"); DEN[0] = den / 160; time.sleep(4); back(); put(A, {"timers": [run(total, left)]}); time.sleep(7); home(); time.sleep(9); shade(f"{name}_{left}"); g = geo(); f = 1 - (T()[0]["endAt"] / 1000 - time.time()) / total; ok(f"{name}, {left}s left of {total}: even and true", g and abs(g["left"] - g["right"]) <= 4 and abs(g["off"]) <= 4 and abs(g["f"] - f) < .012, (g, round(f, 4))); hide()
    sh("settings put global s17_fake 0"); sh("wm size reset"); sh("wm density reset"); DEN[0] = 2.625; time.sleep(3)
    # a second clock at the same time: the phone does not let us colour its card, so no box may be drawn in it
    back(); ms = int(time.time() * 1000); put(A, {"timers": [run(3600, 1500), {**run(1800, 600), "id": "t2", "name": "Break", "cat": ""}]}); time.sleep(7); home(); time.sleep(6); shade("two_dark"); sh("cmd uimode night no"); time.sleep(16); shot("two_light"); hide(); sh("cmd uimode night yes"); time.sleep(2)
    sh("wm size reset"); sh("wm density reset"); DEN[0] = 2.625; put(A, {"timers": [tm(25)]}); time.sleep(6)
    back(); put(A, {"timers": [tm(25)]}); time.sleep(2.5); go(); time.sleep(2); ok("timer runs", T()[0]["running"] is True, T()[0]); al = 1; ok("an exact alarm is set for its end", "app.seventeen.RING" in sh("dumpsys alarm")); home(); shade("note_timer"); hide()
    left = T()[0]["endAt"] / 1000 - time.time(); time.sleep(max(0, left) + 1.6); au = sh("dumpsys audio"); time.sleep(3); n = notes(); shade("note_done"); hide(); sh("cmd uimode night no"); time.sleep(2); shade("note_done_light"); hide(); ok("the timer finishes while the app is in the background", T()[0]["done"] is True and T()[0]["running"] is False, T()[0]); ok("a notification says so", 19 in n and "Focus is done" in n[19], list(n)); u = sh("pm list packages -U app.seventeen").strip().split("uid:")[-1]; pl = [l for l in au.splitlines() if "AudioPlaybackConfiguration" in l and f"u/pid:{u}/" in l]; ok("and the sound plays", any("state:started" in l for l in pl), pl[-4:]); ok("its 25 seconds are counted", any(24000 <= r[2] - r[1] <= 26000 for k, r in get(D())["rn"].items() if "@t" in k), get(D())["rn"])
    shade("note_done_again"); push(); time.sleep(3); ok("Start again in the notification", T()[0]["running"] is True, T()[0]); shot("note_again"); push(dx=-186); time.sleep(3); ok("Reset in the notification", T()[0]["running"] is False and T()[0]["left"] == 25 and 17 not in notes(), (T()[0], list(notes()))); hide(); back(); ok("opening the app clears it", 19 not in notes(), list(notes())); put(A, {"timers": [tm(40)]}); time.sleep(2.5); go(); time.sleep(2); home(); p0 = sh("pidof app.seventeen").strip(); sh("am stop-service app.seventeen/.ClockService"); sh("run-as app.seventeen kill -9 " + p0); time.sleep(1.5); say("     closed by the phone:", p0, "->", sh("pidof app.seventeen").strip())
    left = T()[0]["endAt"] / 1000 - time.time(); time.sleep(max(0, left) + 9); n = notes(); ok("a timer still finishes when the phone closed the app", T()[0]["done"] is True and 19 in n, (T()[0], list(n)))
    back(); time.sleep(8); put(A, {"timers": [tm(30)]}); time.sleep(2.5); go(); time.sleep(2); home(); x = T(); x[0].update(running=False, left=20); put(A, {"timers": x}); time.sleep(32); n = notes(); ok("paused elsewhere: no ring and nothing left behind", 19 not in n and 17 not in n and T()[0]["done"] is False, (list(n), T()[0]))
    back(); up(); seek("Focus sounds"); 
    if not find("Play"): press("Focus sounds", wait=1.5)
    press("Play", wait=4); ok("focus sounds show as a notification", 17 in notes(), list(notes())); home(); time.sleep(12); au = sh("dumpsys audio"); pl = [l for l in au.splitlines() if "AudioPlaybackConfiguration" in l and f"u/pid:{u}/" in l]; ok("they keep playing outside the app", any("state:started" in l for l in pl), pl[-4:]); shade("note_sound"); push(PLAIN); time.sleep(3); ok("Stop sound ends it", 17 not in notes(), list(notes())); hide(); back(); shot("back_in_app")
    ok("nothing left running", "ClockService" not in sh("dumpsys activity services app.seventeen"), sh("dumpsys activity services app.seventeen")[:600])

cr = subprocess.run(["adb", "logcat", "-d", "-b", "crash"], capture_output=True, text=True).stdout; ok("no crash", "app.seventeen" not in cr, cr[:1500])
say("app buttons: " + ("all good" if not bad else f"{len(bad)} bad: {bad}"))
