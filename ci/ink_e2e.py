"""Inknotes in an Android emulator with the internet switched off."""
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

sh("settings put global hide_error_dialogs 1"); sh("settings put secure immersive_mode_confirmations confirmed")
def tree(): return " | ".join(n[0] for n in nodes() if n[0])
def opn(): sh("am force-stop app.inknotes"); time.sleep(1); sh("am start -n app.inknotes/app.seventeen.MainActivity"); time.sleep(6)
sh("cmd connectivity airplane-mode enable"); time.sleep(3); say("airplane mode:", sh("settings get global airplane_mode_on").strip())
perm = sh("dumpsys package app.inknotes"); ok("the app has no permission to use the internet at all", "android.permission.INTERNET" not in perm and "RECORD_AUDIO" in perm, re.findall(r"android.permission.\w+", perm))
opn(); t = tree(); shot("library"); ok("it opens straight into the notes, no log in", "My Notes" in t and "Log in" not in t, t)
ok("nothing online on the first screen", not [x for x in ("share live", "join", "sync", "seventeen") if x in t.lower()], t)
tap("settings"); time.sleep(1); shot("settings"); T = tree()
for _ in range(9): sh("input swipe 540 1500 540 500 200"); time.sleep(.3); T += tree()
shot("settings_end"); ok("nothing online in the settings", not [x for x in ("sync", "google drive", "log out", "account", "seventeen") if x in T.lower()], T); tap("Done")
def make(name):
    w = [int(v) for v in re.findall(r"\d+", sh("wm size"))][-2:]; sh(f"input tap {int(w[0] * .9)} {int(w[1] * .925)}"); time.sleep(2); tap("New note"); time.sleep(1.5); tap("Notebook"); time.sleep(2); t = tree()
    n = find("Name"); sh(f"input tap {n[1] + 380} {n[2]}"); time.sleep(1); sh("input text " + name); time.sleep(1); sh("input keyevent 111"); time.sleep(1); tap("Create", tries=3); time.sleep(4); return t
t = make("Test"); ok("no sync choice for a new note", "Sync" not in t, t); t = tree(); ok("the note is open", "New notebook" not in t and "My Notes" not in t, t); ok("nothing online in the note", not [x for x in ("live", "sync", "online", "offline") if x in t.lower()], t); shot("note")
def lines():
    from PIL import Image
    im = Image.open(io.BytesIO(pic())).convert("L"); w, h = im.size; return sum(1 for p in im.crop((60, int(h * .42), w - 60, int(h * .66))).getdata() if p > 125)
a = lines(); sh("input swipe 300 1100 800 1300 500"); sh("input swipe 300 1300 800 1100 500"); time.sleep(2); b = lines(); shot("drawn"); ok("writing works", b > a + 40, (a, b))
opn(); time.sleep(2); c = lines(); shot("reopened"); ok("closed and opened again: the note and the writing are there", c > a + 40, (a, b, c))
sh("input swipe 300 1200 800 1200 500"); time.sleep(.15); sh("am force-stop app.inknotes"); opn(); time.sleep(1); d = lines(); ok("the app also opens after being killed in the middle, nothing older is lost", d > a + 40, (a, c, d))
sh("input keyevent 4"); time.sleep(2); t = tree(); shot("library2"); ok("the note is in the library", "Test" in t, t)
tap("storage"); time.sleep(2); t = tree(); shot("storage"); ok("storage has no Google Drive", "Drive" not in t, t); tap("Done")
tap("Options for Test"); time.sleep(1.5); t = tree(); ok("no live sharing in the note's menu", "live" not in t.lower(), t); tap("Duplicate"); time.sleep(3); t = tree(); ok("duplicate works", "Test copy" in t, t)
for th in ("clean", "apple"): sh(f"am broadcast -a app.seventeen.SHOTTHEME --es theme {th}"); time.sleep(1.5); shot("theme_" + th)
cr = subprocess.run(["adb", "logcat", "-d", "-b", "crash"], capture_output=True, text=True).stdout; ok("no crash", "inknotes" not in cr, cr[:1500])
sh("input keyevent 4"); time.sleep(2); ok("back at the top leaves the app", "My Notes" not in tree())
say("inknotes app: " + ("all good" if not bad else f"{len(bad)} bad: {bad}"))
