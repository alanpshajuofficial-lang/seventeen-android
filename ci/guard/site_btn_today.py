from site_h import *
import traceback
U='http://localhost:8765/index.html'
A=lambda:D["users/U1"]; T=lambda o=0:D.get(DK(o),{})
def step(n):
    def w(f):
        try: f()
        except Exception as e: ok(n+' [crashed]',False,str(e).split('\n')[0]+' | '+' '.join(str(e).split('\n')[1:4])[:200])
    return w
with sync_playwright() as p:
    b=p.chromium.launch(channel='chrome',args=['--no-sandbox'])
    D["users/U1"]=acct(); g=dev(b,U); W=g.wait_for_timeout
    def tst(): return g.evaluate("(document.querySelector('#toast')||{}).textContent||''")
    @step('plan')
    def _():
        g.fill('#taskText','read ch 1'); g.click('#addForm .plus, #addForm [type=submit]'); W(300); ok('add a task',g.locator('#tasks li').count()==1)
        g.click('#kindBtn'); g.fill('#taskText','push ups'); g.fill('#taskTarget','40'); g.click('#addForm [type=submit]'); W(1200); P=T()['plan']['tasks']; ok('add a counter',len(P)==2 and P[1]['kind']=='counter' and P[1]['target']==40,P)
        print('   draft html:',g.evaluate("document.querySelector('#tasks li').innerText.replace(/\\n/g,' | ')"), g.evaluate("[...document.querySelectorAll('#tasks li button,#tasks li input')].map(e=>(e.getAttribute('aria-label')||e.textContent)).join(' ; ')"))
        g.get_by_label('Remove read ch 1').click(); 
        W(900); ok('remove a draft item',len(T()['plan']['tasks'])==1,T()['plan'])
        L=g.locator('#tasks li').nth(0); 
        for lab in ('Less','More','Lower','Raise'): pass
        btn=L.locator('.step button, .stepper button'); print('   stepper buttons',btn.count())
        g.click('#lockBtn'); W(200); ok('lock asks again',g.inner_text('#lockBtn')=='Tap again to lock'); W(4700); ok('lock question goes away',g.inner_text('#lockBtn')=='Lock plan')
        g.click('#lockBtn'); g.click('#lockBtn'); W(900); ok('locked',T()['plan']['locked']==True and not g.is_visible('#addForm'))
    @step('score popup')
    def _():
        g.locator('[data-score-info]').first.click(); W(500); ok('Score? opens',g.is_visible('#infoOk')); g.click('#infoOk'); W(600); ok('Got it closes',not g.is_visible('#infoOk'))
    @step('stopwatch')
    def _():
        g.click('#swCats .cat >> nth=0'); W(700); ok('goal picked',A()['sw']['cat']=='study'); g.click('#swGo'); W(1500); ok('running',A()['sw']['running'] and g.is_visible('#trackPill'))
        g.click('#swLap'); W(300); g.click('#swLap'); W(900); ok('laps',len(A()['sw']['laps'])==2 and g.locator('#laps li').count()==2)
        g.click('#swCats .cat >> nth=1'); W(900); ok('switch goal while running',A()['sw']['cat']=='prod' and A()['sw']['running'] and any(r[0]=='study' for r in T()['rn'].values()),T().get('rn'))
        g.dblclick('#trackPill'); W(1200); ok('double tap on the pill: next goal',A()['sw']['cat']=='w',A()['sw']['cat'])
        g.click('#tabHist'); W(400); g.click('#trackPill'); W(900); ok('one tap on the pill: back to today',g.is_visible('#vToday'))
        g.click('#swFs'); W(900); ok('full screen opens',g.is_visible('#fsGo')); g.click('#fsGo'); W(700); ok('full screen pause',not A()['sw']['running'],A()['sw']); g.click('#fsGo'); W(700); ok('full screen resume',A()['sw']['running']); n=len(A()['sw']['laps']); g.click('#fsLapBtn'); W(800); ok('full screen lap',len(A()['sw']['laps'])==n+1)
        cats=g.evaluate("[...document.querySelectorAll('#fs button, .fs button')].map(b=>b.id+'/'+(b.textContent||b.getAttribute('aria-label')))"); print('   fs:',cats)
        g.click('#fsRst'); W(800); ok('full screen reset',A()['sw']['base']==0 and not A()['sw']['running']); g.click('#fsClose'); W(900); ok('full screen closes',not g.is_visible('#fsGo'))
        g.click('#swGo'); W(1200); g.click('#swGo'); W(500); ok('pause',not A()['sw']['running'] and g.inner_text('#swGo')=='Resume'); g.click('#swRst'); W(800); ok('reset',A()['sw']['base']==0 and g.inner_text('#swGo')=='Start' and g.is_disabled('#swRst'))
    @step('timers')
    def _():
        if not g.is_visible('#addBtn'): g.click('#tToggle'); W(300)
        g.click('#addBtn'); W(700); ok('add timer',len(A()['timers'])==1); c=g.locator('.tcard').first; c.locator('.t-name').fill('FR'); c.locator('.eh').fill('0'); c.locator('.em').fill('0'); c.locator('.es').fill('4'); W(900); t=A()['timers'][0]; ok('name and time saved',t['name']=='FR' and t['total']==4,t)
        c.locator('.cat').nth(0).click(); c.locator('.t-go').click(); W(1500); ok('timer runs',A()['timers'][0]['running']); c.locator('.t-go').click(); W(700); ok('timer pauses',not A()['timers'][0]['running'] and c.locator('.t-go').inner_text()=='Resume'); c.locator('.t-go').click(); W(4000); t=A()['timers'][0]; ok('timer finishes',t['done'] and not t['running'],t); ok('4 seconds counted',3900<=sum(r[2]-r[1] for k,r in T()['rn'].items() if '@t' in k)<=4100,T()['rn'])
        ok('restart offered',c.locator('.t-go').inner_text()=='Restart'); c.locator('.t-go').click(); W(600); ok('restart works',A()['timers'][0]['running']); c.locator('.t-rst').click(); W(700); t=A()['timers'][0]; ok('reset',t['left']==4 and not t['running'] and not t['done'],t)
        c.locator('.t-fs').click(); W(800); ok('timer full screen',g.is_visible('#fsClose')); g.click('#fsClose'); W(700)
        for i in range(4): g.click('#addBtn'); W(250)
        ok('five timers is the limit',g.is_disabled('#addBtn') and g.locator('.tcard').count()==5)
        x=g.locator('.tcard').nth(4).locator('.t-x'); x.click(); W(200); ok('remove asks',x.inner_text()=='Sure?'); x.click(); W(800); ok('removed',len(A()['timers'])==4)
        # only one tracked clock at a time
        c.locator('.em').fill('9'); g.click('#swCats .cat >> nth=1'); g.click('#swGo'); W(500); c.locator('.t-go').click(); W(900); ok('starting a timer pauses the stopwatch',A()['timers'][0]['running'] and not A()['sw']['running']); c.locator('.t-go').click(); W(500); g.click('#tToggle'); W(300); ok('timers fold',not g.is_visible('.tcard'))
    @step('adjust')
    def _():
        g.click('#adjustBtn'); W(700); ok('sheet opens',g.is_visible('#saveBtn')); i=g.locator('#sheetEntries input'); i.nth(0).fill('3'); i.nth(1).fill('30'); i.nth(4).fill('6'); sc=g.inner_text('#liveScore'); g.click('#saveBtn'); W(1200); ok('hours saved',abs(sum((T()['t'].get(k,0)) for k in('study',))-3.5*3600000)<2,T()['t']); ok('live score is the saved score',g.evaluate("breakdownX=0")==0 and sc in tst(),(sc,tst()))
        g.click('#adjustBtn'); W(600); g.click('#cancelBtn'); W(600); ok('cancel',not g.is_visible('#saveBtn')); g.click('#adjustBtn'); W(600); g.keyboard.press('Escape'); W(600); ok('escape closes',not g.is_visible('#saveBtn'))
    @step('history')
    def _():
        g.click('#tabHist'); W(600); g.click('#logBtn'); W(600); g.fill('#fDate',key(-2)); g.dispatch_event('#fDate','change'); W(300); g.locator('#sheetEntries input').nth(0).fill('7'); g.click('#saveBtn'); W(1200); ok('a past day is logged',T(-2).get('t',{}).get('study')==7*3600000,T(-2)); ok('it is in the list',g.locator('#dayList .row').count()==2)
        g.locator('#dayList .row').nth(1).click(); W(700); ok('opens for editing',g.inner_text('#sheetTitle')=='Edit day'); g.click('#delBtn'); ok('delete asks',g.inner_text('#delBtn')=='Tap again to delete'); g.click('#delBtn'); W(1000); ok('day deleted',DK(-2) not in D,list(D)); ok('gone from the list',g.locator('#dayList .row').count()==1)
        t=g.locator('#proof button').first; t.click(); W(400); ok('this week and last week opens',g.evaluate("document.querySelector('#proof button').getAttribute('aria-expanded')")=='true'); t.click()
    ok('no errors',not g.errs,g.errs); print(bad or 'all good'); g.screenshot(path='t2.png'); b.close()
