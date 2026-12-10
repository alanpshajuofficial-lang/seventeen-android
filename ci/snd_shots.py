import subprocess, time, os, sys
OUT = sys.argv[1] if len(sys.argv) > 1 else "/tmp/shots"
os.makedirs(OUT, exist_ok=True)
def sh(cmd): return subprocess.run(["adb", "shell", cmd], capture_output=True, text=True).stdout
sh("am start -n app.seventeen/.MainActivity"); time.sleep(8)
IDS = ["fire", "fire-rain", "rain-light", "storm", "pink-soft", "bin-14", "car-drops"]
for i in IDS:
    sh(f"am broadcast -a app.seventeen.SNDTEST --es id {i} --ed secs 20.0 -p app.seventeen")
    f = f"{OUT}/snd_{i}.wav"
    for _ in range(200):
        time.sleep(3)
        data = subprocess.run(["adb", "exec-out", f"run-as app.seventeen cat files/snd_{i}.wav"], capture_output=True).stdout
        if len(data) > 100000: open(f, "wb").write(data); print("got", i, len(data), flush=True); break
    else: print("missing", i, flush=True)

print(subprocess.run(["adb","logcat","-d","-s","SNDPERF:I"],capture_output=True,text=True).stdout, flush=True)
