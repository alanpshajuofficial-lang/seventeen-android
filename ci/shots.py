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
def typ(text): sh("input text '" + text.replace(" ", "%s") + "'")
def back(): sh("input keyevent 4"); time.sleep(1)
def top(): 
    for _ in range(6): swipe_down()
def scroll_shots(name, n=6):
    top(); shot(name + "_a")
    for i in range(n):
        swipe_up(0.7); shot(f"{name}_{chr(98+i)}")

sh("settings put global hide_error_dialogs 1"); sh("settings put global window_animation_scale 0"); sh("settings put global transition_animation_scale 0"); sh("settings put global animator_duration_scale 0"); time.sleep(20)
print(sh("wm size"), sh("wm density"))
sh("am start -n app.seventeen/.MainActivity"); time.sleep(6)
shot("gate")
tap("Create account"); time.sleep(1); shot("gate_create")
nm = "Shot Tester " + "".join(random.choice("abcdefghjkmnpqrstuvwxyz") for _ in range(6))
edits = [n for n in nodes() if "EditText" in n[7]]
print("edits", edits, flush=True)
if len(edits) >= 2:
    tap_xy(edits[0][1], edits[0][2]); typ(nm); sh("input keyevent 61")
    n2 = [n for n in nodes() if "EditText" in n[7]]
    tap_xy(n2[1][1], n2[1][2]); typ("ShotPass123"); sh("input keyevent 4"); time.sleep(0.8)
shot("gate_filled")
n = find("Create account", last=True); 
if n: tap_xy(n[1], n[2])
time.sleep(9)
shot("today_top")
scroll_shots("today", 7)
# today: open sections
top()
for t in ["Countdown timers", "Focus sounds"]:
    if tap(t): pass
swipe_up(0.9); shot("today_sections_open"); swipe_up(0.7); shot("today_sections_open2")
top()
# tabs
tap("History"); time.sleep(2); shot("history"); swipe_up(); shot("history_b")
tap("Board"); time.sleep(2); shot("board")
# profile via avatar letter
av = [n for n in nodes() if n[0] == nm[:1].upper() and n[2] < 300]
if av: tap_xy(av[0][1], av[0][2]); time.sleep(2)
shot("profile")
pages = [("Tracking and rules", ["What you track", "Repeating items", "Wasted time", "Idle time", "No-cheat"]),
         ("Board, history and calendar", ["Leaderboard", "History sharing", "Google Calendar"]),
         ("Sounds", []), ("Report and data", []), ("More Productivity Apps", []), ("Use it as an app", [])]
for p, subs in pages:
    if tap(p, exact=False):
        time.sleep(1); shot("pf_" + re.sub(r"\W+", "_", p)[:20])
        for s in subs:
            if tap(s, exact=False):
                time.sleep(1); shot("pf_sub_" + re.sub(r"\W+", "_", s)[:20]); back()
        back(); time.sleep(1)
shot("profile_end")
tap("Ink Notes", exact=False) 
print("done", flush=True)
