import subprocess, time, re, os, sys, random, xml.etree.ElementTree as ET
OUT = sys.argv[1] if len(sys.argv) > 1 else "/tmp/shots"
os.makedirs(OUT, exist_ok=True)
N = [0]
def adb(*a, out=False):
    r = subprocess.run(["adb", *a], capture_output=True)
    return r.stdout if out else None
def sh(cmd): return subprocess.run(["adb", "shell", cmd], capture_output=True, text=True).stdout
def dismiss():
    n = find("Wait")
    if n and find("isn't responding", exact=False): tap_xy(n[1], n[2]); time.sleep(1)
def shot(name):
    time.sleep(1.2)
    dismiss()
    N[0] += 1
    data = adb("exec-out", "screencap", "-p", out=True)
    open(f"{OUT}/{N[0]:02d}_{name}.png", "wb").write(data)
    print("shot", name, len(data), flush=True)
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
            res.append((n.get("text", "") or n.get("content-desc", ""), (x1 + x2) // 2, (y1 + y2) // 2, x1, y1, x2, y2, n.get("class", "")))
    return res
def find(text, exact=True, last=False):
    m = [n for n in nodes() if (n[0] == text if exact else text.lower() in n[0].lower()) and n[0]]
    if not m: return None
    return m[-1] if last else m[0]
def tap_xy(x, y): sh(f"input tap {x} {y}")
def tap(text, exact=True, last=False, wait=1.0):
    n = find(text, exact, last)
    if not n: print("MISSING", text, flush=True); return False
    tap_xy(n[1], n[2]); time.sleep(wait); return True
def swipe_up(frac=0.6):
    sh(f"input swipe 540 {int(2000*0.8)} 540 {int(2000*(0.8-frac))} 400"); time.sleep(0.8)
def swipe_down(): sh("input swipe 540 700 540 1900 300"); time.sleep(0.8)
def typ(text):
    for ch in text.replace(" ", "%s").replace("%s", "\n").split("\n")[0:0]: pass
    sh("input text " + text.replace(" ", "%s"))
def back(): sh("input keyevent 4"); time.sleep(1)
def top(): 
    for _ in range(6): swipe_down()
def scroll_shots(name, n=6):
    top(); shot(name + "_a")
    for i in range(n):
        swipe_up(0.7); shot(f"{name}_{chr(98+i)}")

sh("settings put global hide_error_dialogs 1"); time.sleep(20)
print(sh("wm size"), sh("wm density"))
sh("am start -n app.seventeen/.MainActivity"); time.sleep(8)
shot("gate")
tap("Create account"); time.sleep(1); shot("gate_create")
nm = "Shot Tester " + "".join(random.choice("abcdefghjkmnpqrstuvwxyz") for _ in range(6))
sh("am force-stop app.seventeen"); time.sleep(1)
sh("am start -n app.seventeen/.MainActivity --es shot_name ShotTester%s --es shot_pass ShotPass123 --ez shot_create true".replace("%s", "".join(random.choice("abcdefghjkmnpqrstuvwxyz") for _ in range(6))))
time.sleep(14)
nm = "S"
def fg():
    return "app.seventeen" in sh("dumpsys window | grep mCurrentFocus")
def ensure():
    if not fg():
        print("RELAUNCH", flush=True); sh("am start -n app.seventeen/.MainActivity"); time.sleep(8)
def goback(label):
    ensure(); tap(label, exact=True, wait=1.2)
shot("today_top")
for i in range(3): swipe_up(0.7); shot(f"today_{i}")
for i in range(4): swipe_up(0.9)
shot("today_bottom")
tap("Countdown timers", exact=False, wait=1.5); shot("timers_open")
swipe_up(0.5); tap("Focus sounds", exact=False, last=True, wait=1.5); swipe_up(0.8); shot("sounds_open"); swipe_up(0.8); shot("sounds_open2")
for i in range(8): swipe_down()
# start stopwatch
for i in range(3): swipe_up(0.7)
tap("Start", wait=2); shot("stopwatch_running"); tap("Pause", wait=1)
for i in range(8): swipe_down()
# history
tap("History"); time.sleep(3); shot("history")
if tap("Log a day"): time.sleep(2); shot("log_day"); sh("input keyevent 4"); time.sleep(1)
ensure()
tap("Board"); time.sleep(3); shot("board")
tap("PROFILE"); time.sleep(2); shot("profile")
def page(title, subs, name):
    ensure()
    if not tap(title, exact=False, wait=1.5): return
    shot("pf_" + name)
    for s in subs:
        if tap(s, exact=False, last=False, wait=1.5):
            shot("pf_" + name + "_" + re.sub(r"\W+", "_", s)[:14]); goback(title)
    ensure(); goback("Profile")
page("Tracking and rules", ["What you track", "Repeating items", "Wasted time", "Idle time", "No-cheat"], "track")
page("Board, history and calendar", ["Leaderboard", "History sharing", "Google Calendar"], "board")
page("Sounds", [], "sounds")
page("Report and data", [], "report")
page("More Productivity Apps", [], "apps")
swipe_up(0.8); shot("profile_bottom")
print("done", flush=True)
