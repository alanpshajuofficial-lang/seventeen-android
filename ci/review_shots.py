"""Full side-by-side review: every screen, panel and option of the app, at whatever screen size the emulator has (wm size).
Navigation is by text and labels only, so it works on phones, tablets and laptop-sized screens."""
import subprocess, time, re, os, sys, random, hashlib, xml.etree.ElementTree as ET
OUT = sys.argv[1] if len(sys.argv) > 1 else "/tmp/shots"
os.makedirs(OUT, exist_ok=True)
N = [0]
def sh(cmd): return subprocess.run(["adb", "shell", cmd], capture_output=True, text=True).stdout
def cap():
    return subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout
m = re.findall(r"(\d+)x(\d+)", sh("wm size"))
W, H = map(int, m[-1]) if m else (1080, 2400)
print("screen", W, H, flush=True)
LAST = [b""]
def dismiss():
    """system 'isn't responding' boxes (the launcher on a slow test machine) cover the app: press Wait"""
    for _ in range(3):
        ns = nodes()
        if not any("isn't responding" in n[0] for n in ns): return
        w = [n for n in ns if n[0] == "Wait"]
        if w: tap_xy(w[0][1], w[0][2]); time.sleep(1.2)
def shot(name, settle=1.3):
    time.sleep(settle)
    dismiss()
    for _ in range(3):
        d = cap()
        if len(d) > 40000: break
        time.sleep(1.5)
    N[0] += 1
    open(f"{OUT}/{N[0]:03d}_{name}.png", "wb").write(d)
    print("shot", name, len(d), flush=True)
    LAST[0] = d
    return d
def dump():
    for _ in range(3):
        sh("uiautomator dump /sdcard/u.xml")
        x = sh("cat /sdcard/u.xml")
        if "<hierarchy" in x:
            try: return ET.fromstring(x[x.index("<hierarchy"):])
            except Exception: pass
        time.sleep(1)
    return None
def nodes():
    r = dump(); res = []
    if r is None: return res
    for n in r.iter("node"):
        b = re.findall(r"\d+", n.get("bounds", ""))
        if len(b) == 4:
            x1, y1, x2, y2 = map(int, b)
            res.append(((n.get("text", "") or n.get("content-desc", "")).strip(), (x1 + x2) // 2, (y1 + y2) // 2, x1, y1, x2, y2, n.get("class", "")))
    return res
def find(text, exact=True, last=False):
    ns = [n for n in nodes() if n[0] and (n[0] == text if exact else text.lower() in n[0].lower())]
    ns = [n for n in ns if 0 <= n[2] < H]
    if not ns: return None
    return ns[-1] if last else ns[0]
def tap_xy(x, y): sh(f"input tap {x} {y}")
def tap(text, exact=True, last=False, wait=1.2, tries=2):
    dismiss()
    for _ in range(tries):
        n = find(text, exact, last)
        if n: tap_xy(n[1], n[2]); time.sleep(wait); return True
        time.sleep(1.5)
    print("MISSING", text, flush=True); return False
def seek(text, exact=True, maxs=8):
    """scroll down until the text is on screen, then tap it"""
    for _ in range(maxs):
        n = find(text, exact)
        if n and n[2] < H * 0.92: tap_xy(n[1], n[2]); time.sleep(1.3); return True
        swipe_up(0.45)
    print("MISSING (scrolled)", text, flush=True); return False
def swipe_up(frac=0.6):
    x = W // 2; sh(f"input swipe {x} {int(H*0.8)} {x} {int(H*(0.8-frac))} 450"); time.sleep(0.9)
def swipe_down():
    x = W // 2; sh(f"input swipe {x} {int(H*0.3)} {x} {int(H*0.95)} 250"); time.sleep(0.6)
def top():
    for _ in range(7): swipe_down()
def back(): sh("input keyevent 4"); time.sleep(1.2)
def sig():
    """what text is on screen and where: the same after a swipe means the page did not move"""
    return tuple((n[0], n[2]) for n in nodes() if n[0] and not re.match(r"^[0-9: .APM]+$", n[0]))
def page(name, maxn=7):
    """the whole page from the top, one screen at a time, until it stops moving"""
    top(); shot(name + "_p1"); prev = sig()
    for i in range(2, maxn + 1):
        swipe_up(0.65)
        cur = sig()
        if cur == prev: break
        shot(f"{name}_p{i}", 0.4); prev = cur

sh("settings put global hide_error_dialogs 1")
for pk in ["com.google.android.apps.nexuslauncher", "com.android.launcher3"]: sh("pm disable-user --user 0 " + pk)
time.sleep(15)

# ---------- sign-in screen ----------
sh("pm clear app.seventeen"); time.sleep(2)
sh("am start -n app.seventeen/.MainActivity"); time.sleep(18)
page("gate", 3)
tap("Create account"); shot("gate_create")
sh("am force-stop app.seventeen"); time.sleep(1)

# ---------- sign in (throwaway test account) ----------
NAME = "ShotTester" + "".join(random.choice("abcdefghjkmnpqrstuvwxyz") for _ in range(6))
sh("am start -n app.seventeen/.MainActivity --es shot_name %s --es shot_pass ShotPass123 --ez shot_create true" % NAME)
time.sleep(22)

# ---------- Today ----------
page("today")
top()
if seek("Score?"): shot("today_score_info"); back()
top()
if tap("No-cheat"): shot("today_nocheat_ask"); back()
top()
if seek("Adjust hours"): shot("today_adjust_sheet"); back()
top()
if seek("Countdown timers"): shot("today_timers_open")
if seek("Focus sounds"): shot("today_sounds_open")
page("today_open")

# ---------- History ----------
top(); tap("History", wait=2.5)
page("history")
top()
if seek("This week and last week"): shot("history_week_open")
top()
if tap("Log a day", wait=2): shot("history_log_sheet"); back()

# ---------- Board ----------
top(); tap("Board", wait=2.5)
page("board", 3)

# ---------- Profile ----------
top(); tap("Profile and settings", wait=2.5)
page("profile")
SUB = {
    "Tracking and rules": ["What you track", "Repeating items", "Wasted time", "Idle time", "No-cheat"],
    "Board, history and calendar": ["Leaderboard", "History sharing", "Google Calendar"],
    "Sounds": [], "Report and data": [], "More Productivity Apps": [], "Use it as an app": [],
}
for row, kids in SUB.items():
    top()
    if not seek(row): continue
    slug = re.sub(r"[^a-z]+", "_", row.lower()).strip("_")
    page("profile_" + slug, 4)
    for k in kids:
        top()
        if seek(k):
            page("profile_" + slug + "_" + re.sub(r"[^a-z]+", "_", k.lower()).strip("_"), 4)
            back()
    back()

# ---------- Ink ----------
top(); tap("Profile and settings", wait=2)
top(); seek("More Productivity Apps"); tap("Open", wait=3)
shot("ink_library")
tap("New", last=True); shot("ink_new_menu")
tap("New folder"); shot("ink_new_folder")
ed = [n for n in nodes() if n[7].endswith("EditText")]
if ed: tap_xy(ed[0][1], ed[0][2]); time.sleep(0.5)
sh("input text ACCA"); time.sleep(0.6); tap("Create", wait=2); shot("ink_library_folder")
tap("New", last=True); tap("New note"); shot("ink_kind")
tap("Notebook", exact=False); shot("ink_new_notebook")
ed = [n for n in nodes() if n[7].endswith("EditText")]
if ed: tap_xy(ed[0][1], ed[0][2]); time.sleep(0.6); sh("input text Lesson"); sh("input keyevent 111"); time.sleep(0.6)
shot("ink_new_notebook_named", 0.3)
seek("Create", maxs=4); time.sleep(3.5); shot("ink_editor")
x = W // 2; y = H // 2
sh(f"input swipe {int(W*0.2)} {y} {int(W*0.8)} {y+120} 500"); sh(f"input swipe {int(W*0.25)} {y+200} {int(W*0.7)} {y+260} 500"); shot("ink_editor_strokes")
def bc(tool=None, panel=None):
    c = "am broadcast -a app.seventeen.SHOT"
    if tool: c += f" --es tool {tool}"
    if panel: c += f" --es panel {panel}"
    sh(c); time.sleep(1.4)
bc("pen"); shot("ink_tool_pen")
for p in ["type", "size", "colours", "more", "lens", "curtain", "views", "pages", "pageset", "find", "calc"]:
    bc("pen", p); shot("ink_panel_" + p)
bc("pen", "none")
for t in ["er", "hl", "sh", "cn", "tx", "st", "lz", "sel"]:
    bc(t); shot("ink_tool_" + t)
bc("pen", "none"); bc("pen")
tap("Back to library", wait=3); shot("ink_library_note")
for b, nm in [("settings", "ink_settings"), ("bin", "ink_bin"), ("storage", "ink_storage"), ("Voices and replays", "ink_voices"), ("Join a live drawing session with a code", "ink_join"), ("Share live with a code", "ink_share")]:
    if tap(b, wait=1.6): shot(nm); back()
print("done", flush=True)
