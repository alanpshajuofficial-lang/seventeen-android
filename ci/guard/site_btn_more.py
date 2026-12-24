from site_h import *
U='http://localhost:8765/index.html'; H=3600000
A=lambda:D["users/U1"]; T=lambda o=0:D.get(DK(o),{})
def step(n):
    def w(f):
        try: f()
        except Exception as e: ok(n+' [crashed]',False,' '.join(str(e).split('\n')[:6])[:350])
    return w
def cats(*n): return [{"id":"c%d"%i,"name":x,"hours":4,"weight":2} for i,x in enumerate(n)]
with sync_playwright() as p:
    b=p.chromium.launch(channel='chrome',args=['--no-sandbox'])
    # an account whose goals were changed yesterday: older days were scored with other goals
    old={"v":1,"catMode":"custom","chk":40,"cats":[{"id":"math","name":"Maths","hours":4,"weight":1}],"waste":{"on":True,"mode":"default","v":2,"start":5,"r1":12,"z2":8,"r2":6},"idle":{"on":False,"mode":"first","at":"05:00","end":"","since":0}}
    D["users/U1"]=acct(cfgLog=[{"id":key(-2),"cfg":old}],groups=[{"code":"S17-ABCDEFGHJK","name":"gang"}])
    def day(o,t): return {"key":key(o),"t":t,"ck":{},"t0":t,"k0":{},"rn":{},"tv":2}
    for o in range(-9,-2): D[DK(o)]=day(o,{"math":(10+o)*H//2,"w":H})
    D[DK(-40)]=day(-40,{"math":4*H}); D[DK(-1)]=day(-1,{"study":7*H,"prod":2*H}); D[DK()]=day(0,{"study":H})
    g=dev(b,U); g.set_default_timeout(6000); W=g.wait_for_timeout; tst=lambda:g.evaluate("(document.querySelector('#toast')||{}).textContent||''"); lab=lambda s,exact=True:g.get_by_label(s,exact=exact)
    def prof(a,i=None):
        if not g.is_visible('#vProfile') : g.click('#whoBtn'); W(400)
        while g.locator('.pf-back').count(): g.locator('.pf-back').first.click(); W(200)
        g.locator('.pf-row',has_text=a).click(); W(300)
        if i: g.locator('.pf-row',has_text=i).first.click(); W(300)
    @step('old day')
    def _():
        g.click('#tabHist'); W(500); r=g.locator(f'.row[data-key="{key(-3)}"]'); sc=r.locator('.r-score').inner_text(); r.click(); W(600); live=g.inner_text('#liveScore'); names=g.inner_text('#sheetEntries').replace('\n',' '); ok('editing an older day shows that day\'s own goals and score',live==sc.replace('%','') and 'Maths' in names,{'list':sc,'sheet':live,'goals':names}); g.click('#cancelBtn'); W(600)
    @step('chart')
    def _():
        bx=g.locator('#chart, .chart').first.bounding_box(); g.mouse.move(bx['x']+bx['width']*.6,bx['y']+60); W(300); g.locator('#rules [data-score-info]').click(); W(400); g.click('#infoOk')
    @step('board')
    def _():
        g.click('#tabBoard'); W(900); bt=g.locator('#vBoard button'); bt.filter(has_text='Today').first.click(); W(400); ok('board: today',bt.filter(has_text='Today').first.get_attribute('aria-pressed')=='true'); g.locator('#vBoard button').first.click(); W(300); g.locator('#vBoard button',has_text='Copy invite').first.click(); W(400); print('   ',tst())
    @step('share')
    def _():
        prof('Board, history and calendar','History sharing'); g.locator('#profBody button',has_text='Scores only').click(); W(500); print('   asks:',g.inner_text('#dlg')[:200].replace(chr(10),' | ')); g.is_visible('#dlgYes') and g.click('#dlgYes'); W(2500); ok('share scores',A().get('share')==1); g.locator('#profBody button',has_text='Scores and checklist').click(); W(500); g.is_visible('#dlgYes') and g.click('#dlgYes'); W(2500); ok('share items',A().get('share')==2,A().get('share')); hist=[k for k in D if 'hist' in k]; ok('history published for the group',len(hist)>0,list(D)[:20]); g.locator('#profBody button',has_text='Open my calendar').click(); W(1500); ok('calendar opens',g.is_visible('#calRev')); g.click('#calPrev'); W(600); g.click('#calNext'); W(600); g.click('#calRev'); W(700); print('   review:',g.inner_text('#cal, .cal')[:200].replace('\n',' | ') if g.locator('#cal, .cal').count() else ''); g.click('#calRev'); W(300)
        d=g.locator('[role=gridcell] button, .cal-d, #cal button[data-k], #cal [data-key]'); print('   day cells',d.count()); 
        g.click('#calClose'); W(700); ok('calendar closes',not g.is_visible('#calRev')); g.locator('#profBody button',has_text='Off').first.click(); W(500); g.is_visible('#dlgYes') and g.click('#dlgYes'); W(2500); ok('sharing off removes it',A().get('share')==0 and not [k for k in D if 'hist' in k],[k for k in D if 'hist' in k])
    @step('repeating')
    def _():
        prof('Tracking and rules','Repeating items'); q=g.locator('#profBody'); q.get_by_label('Repeating item',exact=True).fill('dishes'); q.get_by_label('Add to repeating items').click(); W(900); q.get_by_label('Make this a counter').click(); q.get_by_label('Repeating item',exact=True).fill('water'); q.get_by_label('Count to').fill('8'); q.get_by_label('Add to repeating items').click(); W(900); ok('repeating counter',A()['recurring'][1]['kind']=='counter' and A()['recurring'][1]['target']==8,A()['recurring'])
        g.locator('.rc-item .rep-btn').first.click(); W(300); g.locator('.rc-item .rep button',has_text='Days of the week').first.click(); W(800); ok('days of the week',len(A()['recurring'][0].get('wd',[]))==1,A()['recurring'][0])
        for d in ('Monday','Tuesday','Wednesday'):
            x=q.get_by_label(d,exact=True); x.get_attribute('aria-pressed')=='false' and x.click(); W(200)
        W(700); ok('pick more days',len(A()['recurring'][0]['wd'])>=3,A()['recurring'][0]); g.locator('.rc-item .rep button',has_text='Every few days').first.click(); W(700); q.get_by_label('Number of days between').fill('5'); W(800); ok('every 5 days',A()['recurring'][0].get('n')==5,A()['recurring'][0]); g.locator('.rc-item .rep button',has_text='Every day').first.click(); W(800); ok('every day again','n' not in A()['recurring'][0] and 'wd' not in A()['recurring'][0]); q.get_by_label('Remove dishes').click(); W(800); ok('repeating item removed',len(A()['recurring'])==1); print('   plan now:',[t['text'] for t in T()['plan']['tasks']])
        # not due any more after a schedule change: still in today's plan?
    @step('idle')
    def _():
        prof('Tracking and rules','Idle time'); g.get_by_role('switch',name='Count idle time as wasted').click(); W(900); ok('idle on',A()['cfg']['idle']['on']); lab('Stop wasted time at').fill('23:58'); g.dispatch_event('[aria-label="Stop wasted time at"]','change'); W(800); lab('Remove the end time').click(); W(900); ok('clear end',A()['cfg']['idle']['end']=='',A()['cfg']['idle']); g.get_by_role('switch',name='Count idle time as wasted').click(); W(500)
    @step('nc default')
    def _():
        prof('Tracking and rules','No-cheat'); g.get_by_role('switch',name='No-cheat by default').click(); W(800); ok('no-cheat by default',A()['ncDefault']); ok('today stays open',not T().get('nc')); g.get_by_role('switch',name='No-cheat by default').click(); W(800); ok('off again',not A()['ncDefault'])
    @step('apps')
    def _():
        prof('More Productivity Apps'); g.get_by_role('switch',name='Mini timer',exact=False).click(); W(800); ok('mini timer on',A().get('inkTmr')==True); g.get_by_role('switch',name='Quick switch',exact=False).click(); W(1200); ok('quick switch on',A().get('inkQuick')==True); g.screenshot(path='tour.png'); g.keyboard.press('Escape'); W(500); print('   tour nodes:',g.evaluate("[...document.querySelectorAll('[class*=qk]')].map(e=>e.className+':'+e.textContent.slice(0,60))"))
    ok('no errors',not g.errs,g.errs); print(bad or 'all good'); b.close()
