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
_n = nodes
def nodes():
    r = _n()
    for _ in range(3): # the pretend phone's own home screen sometimes freezes: its message is closed
        w = [n for n in r if n[0] == "Wait"]
        if not w or not [n for n in r if "responding" in n[0]]: break
        sh(f"input tap {w[0][1]} {w[0][2]}"); time.sleep(3); r = _n()
    return r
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
    sh("am force-stop app.inknotes"); time.sleep(1); sh(f"am start -n app.inknotes/app.seventeen.MainActivity --es shot_emu 10.0.2.2 --es shot_name {NM} --es shot_pass ShotPass123 --ez shot_create {'true' if create else 'false'} {extra}"); time.sleep(12)
sh("settings put global hide_error_dialogs 1"); sh("settings put secure anr_show_background 0"); launch(True); shot("start")
if not find("My Notes"): launch(True)
us = [u for u in peer("users") if u != me]; ME = us[-1] if us else ""; ok("the app is logged in to the pretend database", bool(ME), us); shot("home")

ns = [n[0] for n in nodes() if n[0]]; say("on the first screen:", ns[:40])
ok("it opens straight into the notes", "My Notes" in ns, ns[:20]); ok("nothing of Seventeen is on the screen", not [x for x in ns if "seventeen" in x.lower()], ns)
def tree(): return " | ".join(n[0] for n in nodes() if n[0])
# an account with the Seventeen clock switched on and a goal running: it must not show in Inknotes
peer("acct", uid=ME, d={"inkTmr": True, "timers": [{"id": "study", "running": True, "t0": 1, "acc": 0}], "sw": {"running": True, "t0": 1, "base": 0, "cat": "study"}}); time.sleep(5)
t = tree(); ok("no Seventeen clock", "timer" not in t.lower(), t); shot("library")
tap("settings"); time.sleep(1); shot("settings"); t = tree(); ok("settings open", "LOOK" in t, t)
for _ in range(9): sh("input swipe 540 1500 540 500 200"); time.sleep(.3)
time.sleep(1); shot("settings_end"); t = tree(); ok("log out is in the settings", "Log out" in t, t)
tap("Done"); sh("input keyevent 4"); time.sleep(2); ok("back at the top leaves the app", "My Notes" not in tree(), tree()[:200])
launch(False); t = tree(); ok("still logged in after closing", "My Notes" in t, t); shot("again")
# the add button is the last clickable thing at the bottom right
say(t[:600]); w = [int(v) for v in re.findall(r"\d+", sh("wm size"))][-2:]; sh(f"input tap {int(w[0] * .9)} {int(w[1] * .925)}"); time.sleep(2); shot("add"); say(tree()[:500])
if tap("New note", exact=False, tries=2) or tap("Note", tries=1):
    time.sleep(2); shot("newnote"); say(tree()[:500]); tap("Notebook"); time.sleep(2); shot("nb"); say(tree()[:300]); n = find("Name"); sh(f"input tap {n[1] + 380} {n[2]}"); time.sleep(1); sh("input text Test"); time.sleep(1); sh("input keyevent 111"); time.sleep(1); tap("Create", tries=3); time.sleep(5); shot("note"); t = tree(); ok("no Seventeen clock inside a note", "timer" not in t.lower() and "seventeen" not in t.lower(), t)
    ok("the note is open", "What do you need?" not in t and "New notebook" not in t and "My Notes" not in t, t); say(t[:400]); sh("input swipe 300 1100 800 1300 500"); sh("input swipe 300 1300 800 1100 500"); time.sleep(1.5); shot("drawn"); time.sleep(8); q = [len(p.get("o", [])) for p in (peer("account", uid=ME) or {}).get("pages", {}).values()]; say("lines in the account:", q)
def plain(): sh("am force-stop app.inknotes"); time.sleep(1); sh("am start -n app.inknotes/app.seventeen.MainActivity --es shot_emu 10.0.2.2"); time.sleep(10)
plain(); shot("reopened"); 
for _ in range(3):
    if find("My Notes"): break
    sh("input keyevent 4"); time.sleep(1.5)
shot("library2")
if tap("settings", tries=2):
    for _ in range(9): sh("input swipe 540 1500 540 500 200"); time.sleep(.3)
    tap("Log out"); tap("Yes, log out"); time.sleep(3); shot("gate"); t = tree(); ok("log out brings back the log in screen", "Log in" in t and "Inknotes" in t, t)
sh("input keyevent 3"); time.sleep(1); sh("input swipe 540 1800 540 500 300"); time.sleep(2.5); shot("drawer")
cr = subprocess.run(["adb", "logcat", "-d", "-b", "crash"], capture_output=True, text=True).stdout; ok("no crash", "inknotes" not in cr, cr[:900])
say("inknotes app: " + ("all good" if not bad else f"{len(bad)} bad: {bad}")); P.kill()
