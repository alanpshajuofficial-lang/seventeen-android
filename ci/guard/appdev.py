"""The app's live engine as a device in the pretend database (fakefire.py). Needs a Kotlin compiler: build(kotlinc folder, folder with org.json classes)."""
import json, os, queue, random, subprocess, threading, time
HERE = os.path.dirname(os.path.abspath(__file__)); SRC = os.path.join(HERE, "../../app/src/main/java/app/seventeen")
def build(kc, js, out="/tmp/applive"):
    f = [os.path.join(SRC, "InkLiveFmt.kt"), os.path.join(SRC, "InkLiveCore.kt"), os.path.join(HERE, "AppLive.kt")]; st = os.path.join(out, "ok"); cp = f"{kc}/lib/kotlin-stdlib.jar:{js}"
    if not (os.path.exists(st) and all(os.path.getmtime(x) < os.path.getmtime(st) for x in f)):
        r = subprocess.run(["java", "-cp", f"{kc}/lib/*", "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-no-stdlib", "-no-reflect", "-cp", cp, "-d", out, *f], capture_output=True, text=True)
        if r.returncode: raise SystemExit(r.stdout + r.stderr)
        open(st, "w").write("1")
    return f"{out}:{cp}"
def uid(): return "".join(random.choice("abcdefghijklmnopqrstuvwxyz0123456789") for _ in range(8))
class App:
    def __init__(self, server, user, cp, lat=90, skew=0):
        self.S = server; self.uid = user; self.lat = lat / 1000; self.skew = skew; self.offline = False; self.dead = False; self.errs = []; self.q = []; self.lk = threading.RLock(); self.at = 0; self.live = None; self.stop = False; self.gen = 0; self.cid = uid()
        self.p = subprocess.Popen(["java", "-Xmx300m", "-cp", cp, "AppLiveKt"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, bufsize=1); self.t = threading.Thread(target=self.loop, daemon=True); self.t.start()
    def do(self, c, **k):
        with self.lk:
            self.p.stdin.write(json.dumps({"c": c, **k}) + "\n"); r = json.loads(self.p.stdout.readline())
            if r.get("err"): self.errs.append((c, r["err"][:700]))
            now = time.time()
            for d, j in r["send"]: self.q.append([now, d, {"j": j, "ts": int(now * 1000 + self.skew), "by": self.cid, "st": {"__sv": 1}}])
            for k2 in r["del"]: self.q.append([now, "/pg/" + k2, None])
            return r.get("r")
    def op(self, **o): return json.loads(self.S.op(self.uid, json.dumps(o)) or "{}")
    def loop(self):
        nx = 0
        while not self.stop:
            time.sleep(.03)
            try:
                with self.lk:
                    if self.p.poll() is not None: return
                    self.do("info")
                    if self.offline or self.dead or not self.live: continue
                    now = time.time()
                    while self.q and now - self.q[0][0] > self.lat * .9:
                        _, d, v = self.q[0]; p = f"live/{self.live}" + (d if v is None else "/ops/" + d); r = self.op(op="w", l=[{"p": p, "d": v}]); self.q.pop(0)
                        if r.get("err") and v is not None: self.do("fail", id=d)
                    if now < nx: continue
                    nx = now + self.lat * random.uniform(.4, 1.2); self.pull()
            except Exception as e: self.errs.append(("loop", repr(e)[:300]))
    def ops(self, l, first):
        r = []
        for p, d in l:
            if d is None or "/ops/" not in p: continue
            st = d.get("st"); u = st["__ts"] if st else None; r.append([p.split("/")[-1], d["j"], None if u is None else u // 1000000, 0 if u is None else (u % 1000000) * 1000, d["ts"], d["by"] == self.cid])
        r.sort(key=lambda x: (x[2] if x[2] is not None else x[4] // 1000, x[3] if x[2] is not None else (x[4] % 1000) * 1000000)); self.do("ops", l=r, first=first)
    def pull(self):
        if self.first:
            r = self.op(op="list", p=f"live/{self.live}/ops")
            if r.get("err"): return
            self.first = False; self.at = r["n"]; self.ops(r["d"].items(), True); self.do("ready", p=self.pages()); return
        r = self.op(op="since", n=self.at, o=[], c=[f"live/{self.live}/ops"])
        if r: self.at = r["n"]; self.ops(r["l"], False)
    def pages(self):
        P, parts = {}, []
        for p, d in self.op(op="list", p=f"live/{self.live}/pg")["d"].items():
            if d.get("of"): parts.append(d)
            else: P[p.split("/")[-1]] = [p.split("/")[-1], d["i"], d["ni"], json.loads(d["j"])]
        for d in sorted(parts, key=lambda d: d["n"]):
            if d["of"] in P: P[d["of"]][3].setdefault("o", []).extend(json.loads(d["j"])["o"])
        return sorted(P.values(), key=lambda x: x[1])
    def attach(self, code, host, ro=False):
        with self.lk: self.gen += 1; self.code = code; self.host = host; self.do("attach", host=host, img=True, aud=False, ro=ro, tag=self.cid + str(self.gen)); self.first = True; self.live = code
    def join(self, code):
        self.live = None; d = self.op(op="get", p="live/" + code)["d"]; self.live = code; P = self.pages(); self.live = None; ns = []
        for i in range(len(d["notes"])):
            nid = uid(); l = []
            for key, _, ni, q in P:
                if ni == i: l.append({**q, "id": uid(), "n": nid, "lv": key})
            ns.append([nid, l])
        self.do("open", notes=ns); self.attach(code, False)
    def host_note(self, code, notes):
        """notes: [[page objects]...]"""
        ns = [[uid(), [{"id": uid(), "bg": "#000000", "tp": "g", "sp": 24, "rw": 6, "cl": 4, "w": 794, "h": 559, "o": o} for o in pg]] for pg in notes]; self.do("open", notes=ns); self.op(op="w", l=[{"p": "live/" + code, "d": {"exp": int(time.time() * 1000) + 3600000, "host": self.uid, "mode": "edit", "img": 1, "aud": 0, "keep": 1, "notes": [{"name": "App note", "inf": 0, "cv": 0, "sc": "v", "fl": 0} for _ in ns], "name": "App note"}}]); i = 0
        for ni, (nid, pg) in enumerate(ns):
            for q in pg:
                ps = self.do("parts", id=q["id"], img=True, aud=False); hd = {k: q[k] for k in ("bg", "tp", "sp", "rw", "cl", "w", "h")}
                for k, t in enumerate(ps): self.op(op="w", l=[{"p": f"live/{code}/pg/{q['id']}" + (f"~{k}" if k else ""), "d": {"of": q["id"], "n": k, "j": '{"o":[' + t + "]}", "i": 99999, "ni": 999, "ts": 0} if k else {"j": json.dumps(hd)[:-1] + ',"o":[' + t + "]}", "i": i, "ni": ni, "ts": 0}}])
                i += 1
        self.do("startbase", img=True, aud=False); self.attach(code, True)
    def reload(self):
        with self.lk: self.live = None; self.do("reload"); self.q = []; self.attach(self.code, self.host)
    def raw(self): return self.do("state") or []
    def close(self): self.stop = True; self.p.kill()
