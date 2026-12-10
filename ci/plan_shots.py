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


import json, hashlib, urllib.request, urllib.error, datetime
KEY = "AIzaSyCACn9H7cAb6FBIz-_bYvd6chcqjOROT7I"; PROJ = "seventeen-progress"
def http(url, body=None, method=None, tok=None):
    req = urllib.request.Request(url, data=(json.dumps(body).encode() if body is not None else None), method=method or ("POST" if body is not None else "GET"))
    req.add_header("Content-Type", "application/json")
    if tok: req.add_header("Authorization", "Bearer " + tok)
    try:
        with urllib.request.urlopen(req, timeout=30) as r: return json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        print("HTTP", e.code, e.read()[:300], flush=True); return None
def V(x):
    if isinstance(x, bool): return {"booleanValue": x}
    if isinstance(x, int): return {"integerValue": str(x)}
    if isinstance(x, float): return {"doubleValue": x}
    if isinstance(x, str): return {"stringValue": x}
    if isinstance(x, list): return {"arrayValue": {"values": [V(i) for i in x]}}
    return {"mapValue": {"fields": {k: V(v) for k, v in x.items()}}}
sh("settings put global hide_error_dialogs 1"); time.sleep(20)
sh("am start -n app.seventeen/.MainActivity"); time.sleep(8)
sh("am force-stop app.seventeen"); time.sleep(1)
NAME = "ShotTester" + "".join(random.choice("abcdefghjkmnpqrstuvwxyz") for _ in range(6))
sh("am start -n app.seventeen/.MainActivity --es shot_name %s --es shot_pass ShotPass123 --ez shot_create true" % NAME)
time.sleep(16)
norm = " ".join(NAME.strip().lower().split())
slug = "a" + hashlib.sha256(("seventeen:" + norm).encode()).hexdigest()[:32]
auth = http("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=" + KEY, {"email": slug + "@seventeen.app", "password": "ShotPass123", "returnSecureToken": True})
uid, tok = auth["localId"], auth["idToken"]
key = datetime.date.today().isoformat()
doc = f"https://firestore.googleapis.com/v1/projects/{PROJ}/databases/(default)/documents/users/{uid}/days/{key}"
def put(plan):
    d = {"key": key, "t": {}, "ck": {}, "t0": {}, "k0": {}, "rn": {}, "plan": plan}
    r = http(doc, {"fields": {k: V(v) for k, v in d.items()}}, method="PATCH", tok=tok)
    print("put", bool(r), flush=True)
def task(i, kind, text, w, tg=0, cnt=0, done=False): return {"id": "t%d" % i, "kind": kind, "text": text, "weight": w, "target": tg, "count": cnt, "done": done}
def plan_view(name):
    top()
    for _ in range(3): swipe_up(0.75)
    shot(name)
top(); shot("today_top")
for i in range(1, 4):
    swipe_up(0.75); shot("today_s%d" % i)
plan_view("plan_none")
draft = [task(1, "task", "Read FR chapter 4", 5), task(2, "counter", "40 push-ups", 5, 40), task(3, "task", "Revise audit notes", 3)]
put({"locked": False, "at": 0, "tasks": draft}); time.sleep(5)
plan_view("plan_draft")
locked = [task(1, "task", "Read FR chapter 4", 5, done=True), task(2, "counter", "40 push-ups", 5, 40, 12), task(3, "task", "Revise audit notes", 3)]
put({"locked": True, "at": int(time.time() * 1000), "tasks": locked}); time.sleep(5)
plan_view("plan_locked")
locked[1]["count"] = 40; locked[2]["done"] = True
put({"locked": True, "at": int(time.time() * 1000), "tasks": locked}); time.sleep(6)
plan_view("plan_all_done")
print("done", flush=True)
