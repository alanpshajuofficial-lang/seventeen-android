import subprocess,time,io,re,os,sys
from PIL import Image
O='/tmp/shots'; os.makedirs(O,exist_ok=True); L=open(O+'/result.txt','w')
sys.argv=['x',O]
def say(*a): print(*a,flush=True); print(*a,file=L,flush=True)
def sh(c): return subprocess.run(['adb','shell',c],capture_output=True,text=True,timeout=90).stdout
def pic(): return Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('L')
def dark(im):
    w,h=im.size; q=im.crop((int(w*.02),int(h*.2),int(w*.98),int(h*.8))).resize((200,120)); return sum(1 for p in q.getdata() if p<8)/24000
src=open('ci/ink_e2e.py').read(); i=src.index('sh("cmd connectivity'); k=src.index('def make('); m=src.index('t = make('); ns={'__file__':'ci/ink_e2e.py','__name__':'x'}
exec(src[:i].replace('/result.txt','/part.txt')+src[k:m].replace('sh(f"input tap {int(w[0] * .9)} {int(w[1] * .925)}")','tap("New")').replace('n[1] + 380','n[1] + 200'),ns)
sh('settings put global hide_error_dialogs 1'); say('chrome',re.findall('versionName=\\S+',sh('dumpsys package com.android.chrome'))[:1], sh('wm size').strip(), sh('wm density').strip())
sh('pm grant com.android.chrome android.permission.POST_NOTIFICATIONS'); subprocess.run(['adb','reverse','tcp:8080','tcp:8080']); srv=subprocess.Popen([sys.executable,'-m','http.server','8080','-d','ci/black'])
sh("echo 'chrome --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line; am set-debug-app --persistent com.android.chrome")
for k in ('one','soft','softold','new','old'):
    v=[]
    for i in range(4):
        sh(f"am start -n com.android.chrome/com.google.android.apps.chrome.Main -a android.intent.action.VIEW -d 'http://localhost:8080/{k}.html?{i}{time.time()}'"); time.sleep(9 if i==0 else 4); [ns['tap'](t,tries=1) for t in ('No thanks','No, thanks') if i==0 and ns['find'](t)]; time.sleep(1); im=pic(); v.append(round(dark(im),2))
    im.save(f'{O}/chrome_{k}.png'); say('browser,',k,'way: share of the page that is black:',v)
srv.kill()
