import subprocess, time, os, sys
OUT = sys.argv[1] if len(sys.argv) > 1 else "/tmp/shots"
os.makedirs(OUT, exist_ok=True)
def sh(cmd): return subprocess.run(["adb", "shell", cmd], capture_output=True, text=True).stdout
sh("am start -n app.seventeen/.MainActivity"); time.sleep(8)
for key in ["rain-light", "rain-window"]:
    sh(f"am broadcast -a app.seventeen.SNDTEST --es id dec:{key} --ed secs 20.0 -p app.seventeen")
    f = f"{OUT}/dec_{key}.wav"
    for _ in range(40):
        time.sleep(3)
        data = subprocess.run(["adb", "exec-out", f"run-as app.seventeen cat files/snd_dec:{key}.wav"], capture_output=True).stdout
        if len(data) > 100000: open(f, "wb").write(data); print("got", key, len(data), flush=True); break
    else: print("missing", key, flush=True)
