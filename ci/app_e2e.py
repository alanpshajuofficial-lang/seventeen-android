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
    for _ in range(n): sh("input swipe 540 1700 540 900 250"); time.sleep(.6)
def up(n=8):
    for _ in range(n): sh("input swipe 540 900 540 2000 120"); time.sleep(.15)
    time.sleep(.6)
def seek(t, exact=True, n=14, top=700, bottom=2150):
    for _ in range(n):
        f = find(t, exact)
        if f and top < f[2] < bottom: return f
        if f and f[2] >= bottom: sh("input swipe 540 1500 540 1100 250")
        elif f and f[2] <= top: sh("input swipe 540 1100 540 1500 250")
        else: sh("input swipe 540 1700 540 1000 250")
        time.sleep(.7)
    return find(t, exact)
def press(t, exact=True, wait=1.0, **k):
    f = seek(t, exact, **k)
    if not f: say("MISSING", t, texts()[:40]); return False
    sh(f"input tap {f[1]} {f[2]}"); time.sleep(wait); return True
def part(name):
    def w(f):
        try: calm(); f()
        except Exception as e: ok(name + " [stopped]", False, repr(e)); shot("stopped_" + re.sub(r"\W+", "_", name))
    return w
sh("settings put global hide_error_dialogs 1"); sh("settings put secure immersive_mode_confirmations confirmed"); sh("settings put secure anr_show_background 0")
def calm():
    """the pretend phone's own "isn't responding" pop-ups cover the app: close them"""
    for _ in range(6):
        w = [n for n in nodes() if n[0] == "Wait"]
        if not w: return
        sh(f"input tap {w[0][1]} {w[0][2]}"); time.sleep(4)
sh("am force-stop com.google.android.apps.nexuslauncher"); time.sleep(25); calm()
launch(True, "--ez shot_setup true"); calm(); shot("first_question"); ok("a new account is asked for a starting point", has("Pick a starting point"), texts()[:20])
tap("Freelancer"); down(2); press("Start", n=3, top=200, bottom=2380); time.sleep(4); shot("today")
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
cr = subprocess.run(["adb", "logcat", "-d", "-b", "crash"], capture_output=True, text=True).stdout; ok("no crash", "app.seventeen" not in cr, cr[:1500])
say("app buttons: " + ("all good" if not bad else f"{len(bad)} bad: {bad}"))
