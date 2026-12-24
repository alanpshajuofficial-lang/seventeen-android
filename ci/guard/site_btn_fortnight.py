from site_h import *
import datetime as dt
U='http://localhost:8765/index.html'; H=3600000
A=lambda:D["users/U1"]
with sync_playwright() as p:
    b=p.chromium.launch(channel='chrome',args=['--no-sandbox']); c=b.new_context(viewport={"width":1200,"height":900}); c.expose_function("pyop",op); c.add_init_script(MOCK); c.route("**/gstatic.com/**",lambda r:r.fulfill(body="",content_type="text/javascript")); c.route("**/version.json*",lambda r:r.abort())
    g=c.new_page(); errs=[]; g.on("pageerror",lambda e:errs.append(str(e)[:200])); start=dt.datetime(2026,11,30,8,0,0); g.clock.install(time=start)
    a=acct(recurring=[{"id":"rA","kind":"counter","text":"water","weight":5,"target":8},{"id":"rB","kind":"task","text":"bath","weight":5,"target":0,"n":5,"from":"2026-11-30"},{"id":"rC","kind":"task","text":"church","weight":5,"target":0,"wd":[0]}])
    a["cfg"]["idle"]={"on":True,"mode":"time","at":"07:00","end":"23:00","since":0}; D["users/U1"]=a
    g.goto(U); 
    def go(ms):
        ms=int(ms)
        while ms>0: s=min(ms,20000 if ms<=60000 else 600000); g.clock.fast_forward(s) if s>20000 else g.clock.run_for(s); ms-=s; g.wait_for_timeout(12)
    def now(): return g.evaluate("Date.now()")
    go(9000); K=lambda d:(dt.date(2026,11,30)+dt.timedelta(days=d)).isoformat(); day=lambda d:D.get("users/U1/days/"+K(d),{})
    g.click('#swCats .cat >> nth=0')
    for d in range(14):
        P=day(d).get("plan") or {}; names=[t["text"] for t in P.get("tasks",[])]; want=["water"]+(["bath"] if d%5==0 else [])+(["church"] if (dt.date(2026,11,30)+dt.timedelta(days=d)).weekday()==6 else [])
        ok(f"{K(d)}: the right repeating items",sorted(names)==sorted(want),(names,want))
        ok(f"{K(d)}: yesterday's ticks are gone",all(t["count"]==0 and not t["done"] for t in P.get("tasks",[])))
        g.click('#lockBtn'); g.click('#lockBtn'); go(1500)
        for _ in range(8): g.click('#tasks .up')
        go(1500); g.click('#swGo'); go(3*H); g.click('#swGo'); go(3000)
        s=int(g.evaluate("document.querySelector('#scoreNum,#score,.score b')?.textContent||0") or 0) if 0 else 0
        rn=day(d).get("rn",{}); tr=sum(r[2]-r[1] for r in rn.values() if r[2]>0); ok(f"{K(d)}: 3 hours counted",abs(sum(r[2]-r[1] for r in rn.values())-3*H-(PC if d else 0))<60000,round(sum(r[2]-r[1] for r in rn.values())/H,3)) if d==0 or True else 0
        # leave the clock running over midnight every third day
        CARRY=0; t=dt.datetime.fromtimestamp(now()/1000); mid=(dt.datetime(t.year,t.month,t.day)+dt.timedelta(days=1)-t).total_seconds()*1000; CARRY=0
        if d%3==2:
            go(mid-H); g.click('#swGo'); go(H+2*H); g.click('#swGo'); go(3000); x=sum(r[2]-r[1] for r in day(d+1).get("rn",{}).values()); ok(f"{K(d)}: a clock over midnight is split: 1 h + 2 h",abs(x-2*H)<60000 and abs(sum(r[2]-r[1] for r in day(d)["rn"].values())-4*H-(PC if d else 0))<120000,(round(x/H,2),)); CARRY=2*H; t=dt.datetime.fromtimestamp(now()/1000); go((dt.datetime(t.year,t.month,t.day,8)-t).total_seconds()*1000)
        else: go(mid+8*H)
        PC=CARRY; go(12000)
        w=day(d).get("win"); ok(f"{K(d)}: idle time from 7 to 23",w and dt.datetime.fromtimestamp(w[0]/1000).hour==7 and dt.datetime.fromtimestamp(w[1]/1000).hour==23,w)
    g.click('#tabHist'); go(2000); st=g.inner_text('#stats').replace('\n',' '); print(st); ok("streak of 14 days or 15",'14 Day streak' in st or '15 Day streak' in st,st); ok("14 days in the list",g.locator('#dayList .row').count() in (14,15),g.locator('#dayList .row').count())
    sc=g.evaluate("[...document.querySelectorAll('#dayList .r-score')].map(e=>parseInt(e.textContent))"); print('scores',sc); g.reload(); go(9000); g.click('#tabHist'); go(2000); sc2=g.evaluate("[...document.querySelectorAll('#dayList .r-score')].map(e=>parseInt(e.textContent))"); ok("the same scores after closing and opening",sc[1:]==sc2[1:],(sc,sc2)); ok("no errors",not errs,errs); b.close()
print(bad or 'all good')
