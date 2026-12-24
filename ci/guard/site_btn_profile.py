from site_h import *
U='http://localhost:8765/index.html'
A=lambda:D["users/U1"]; T=lambda o=0:D.get(DK(o),{})
def step(n):
    def w(f):
        try: f()
        except Exception as e: ok(n+' [crashed]',False,' '.join(str(e).split('\n')[:6])[:350])
    return w
with sync_playwright() as p:
    b=p.chromium.launch(channel='chrome',args=['--no-sandbox'])
    D["users/U1"]=acct(); g=dev(b,U); g.set_default_timeout(6000); W=g.wait_for_timeout; tst=lambda:g.evaluate("(document.querySelector('#toast')||{}).textContent||''")
    lab=lambda s,exact=True:g.get_by_label(s,exact=exact)
    def prof(a,i=None):
        if not g.is_visible('#vProfile') : g.click('#whoBtn'); W(400)
        while g.locator('.pf-back').count(): g.locator('.pf-back').first.click(); W(200)
        g.locator('.pf-row',has_text=a).click(); W(300)
        if i: g.locator('.pf-row',has_text=i).first.click(); W(300)
    @step('draft')
    def _():
        g.fill('#taskText','a'); g.click('#addForm [type=submit]'); g.fill('#taskText','b'); g.click('#addForm [type=submit]'); W(700)
        lab('More: Worth of a').click(); W(700); ok('worth +',T()['plan']['tasks'][0]['weight']==6,T()['plan']['tasks'][0]); lab('Less: Worth of a').click(); lab('Less: Worth of a').click(); W(700); ok('worth −',T()['plan']['tasks'][0]['weight']==4,T()['plan']['tasks'][0])
        lab('a is a task. Tap to make it a counter').click(); W(300); lab('Target for a').fill('12'); W(800); ok('turn into a counter to 12',T()['plan']['tasks'][0]['target']==12 and T()['plan']['tasks'][0]['kind']=='counter',T()['plan']['tasks'][0]); lab('Target for a').fill(''); W(200); lab('Target for a').blur(); W(700); ok('empty target does not break',T()['plan']['tasks'][0]['target']>=1 and lab('Target for a').input_value()!='',(T()['plan']['tasks'][0],lab('Target for a').input_value()))
        lab('Remove b').click(); W(800); ok('remove an item',len(T()['plan']['tasks'])==1); lab('Remove a').click(); W(800); ok('last one removed: no plan left',not (T().get('plan') or {}).get('tasks'),T())
    @step('goals')
    def _():
        prof('Tracking and rules','What you track'); g.get_by_role('button',name='Custom',exact=True).click(); W(700); ok('custom goals',A()['cfg']['catMode']=='custom'); lab('Goal 1 name').fill('ACCA'); W(700); ok('rename',A()['cfg']['cats'][0]['name']=='ACCA'); lab('Hours a day for Study').fill('6.5'); W(700); ok('hours',A()['cfg']['cats'][0]['hours']==6.5,A()['cfg']['cats'])
        g.get_by_role('button',name='+ Add a goal').click(); W(700); ok('add goal',len(A()['cfg']['cats'])==3); g.get_by_role('button',name='+ Add a goal').click(); W(600); ok('max four',len(A()['cfg']['cats'])==4 and g.get_by_role('button',name='+ Add a goal').count()==0); lab('Remove Goal 4').click(); W(600); ok('remove goal',len(A()['cfg']['cats'])==3)
        lab('More: Worth of Goal 3').click(); W(700); ok('goal worth',A()['cfg']['cats'][2]['weight']==3,A()['cfg']['cats'][2]); lab('More: Checklist share of the score, in percent').click(); W(700); ok('checklist share',A()['cfg']['chk']==45,A()['cfg']['chk'])
        ids=[c['id'] for c in A()['cfg']['cats']]; g.get_by_role('button',name='Default',exact=True).click(); W(500); g.get_by_role('button',name='Custom',exact=True).click(); W(700); ok('Default and back keeps my goals',[c['id'] for c in A()['cfg']['cats']]==ids,A()['cfg']['cats'])
        g.get_by_role('button',name='Default',exact=True).click(); W(900); g.reload(); W(2500); prof('Tracking and rules','What you track'); g.get_by_role('button',name='Custom',exact=True).click(); W(900); ok('Default, close the site, back to Custom keeps my goals',[c['name'] for c in A()['cfg']['cats']][:1]==['ACCA'],[c['name'] for c in A()['cfg']['cats']])
    @step('repeating')
    def _():
        prof('Tracking and rules','Repeating items'); lab('Repeating item').fill('dishes'); lab('Add to repeating items').click(); W(900); ok('repeating item added and in the plan',len(A()['recurring'])==1 and T()['plan']['tasks'][0]['text']=='dishes',T()); g.locator('#profBody').get_by_label('Make this a counter').click(); lab('Repeating item').fill('water'); g.locator('#profBody').get_by_label('Count to').fill('8'); lab('Add to repeating items').click(); W(900); ok('repeating counter',A()['recurring'][1]['kind']=='counter' and A()['recurring'][1]['target']==8,A()['recurring'])
        g.locator('.rc-item .rep-btn').first.click(); W(300); g.locator('.rc-item .rep button',has_text='week').first.click(); W(700); ok('days of the week',len(A()['recurring'][0].get('wd',[]))==1,A()['recurring'][0]); 
        for d in ('Monday','Tuesday','Wednesday'): 
            x=lab(d); x.click() if x.get_attribute('aria-pressed')=='false' else None; W(200)
        W(600); ok('pick more days',len(A()['recurring'][0]['wd'])>=3,A()['recurring'][0]); g.locator('.rc-item .rep button',has_text='few days').first.click(); W(500); lab('Number of days between').fill('5'); W(700); ok('every 5 days',A()['recurring'][0].get('n')==5,A()['recurring'][0]); g.locator('.rc-item .rep button',has_text='Every day').first.click(); W(600); ok('every day again','n' not in A()['recurring'][0] and 'wd' not in A()['recurring'][0]); g.locator('#profBody').get_by_label('Remove dishes').click(); W(700); ok('repeating item removed',len(A()['recurring'])==1)
    @step('waste')
    def _():
        prof('Tracking and rules','Wasted time'); s=g.get_by_role('switch',name='Track wasted time'); s.click(); W(600); ok('wasted off',A()['cfg']['waste']['on']==False); g.get_by_role('switch',name='Track wasted time').click(); W(600); ok('wasted on',A()['cfg']['waste']['on']); g.get_by_role('button',name='Custom',exact=True).click(); W(500); lab('start').fill('3'); W(600); w=A()['cfg']['waste']; ok('start 3 moves the second stage',w['start']==3 and w['z2']==6,w); lab('r1').fill('10'); lab('r2').fill('5'); lab('z2').fill('4'); W(700); w=A()['cfg']['waste']; ok('all rules saved',(w['r1'],w['r2'],w['z2'])==(10,5,4),w); lab('z2').fill('1'); lab('z2').blur(); W(600); w=A()['cfg']['waste']; ok('second stage never before the first',w['z2']>=w['start'] and float(lab('z2').input_value())==w['z2'],(w,lab('z2').input_value()))
    @step('idle')
    def _():
        prof('Tracking and rules','Idle time'); g.get_by_role('switch',name='Count idle time as wasted').click(); W(900); ok('idle on',A()['cfg']['idle']['on'],A()['cfg']['idle']); g.get_by_role('button',name='From a set time').click(); W(400); lab('Start wasted time at').fill('00:01'); g.dispatch_event('[aria-label="Start wasted time at"]','change'); W(600); ok('start time',A()['cfg']['idle']['at']=='00:01'); W(6000); ok('idle window exists today',isinstance(T().get('win'),list),T().get('win')); lab('Stop wasted time at').fill('23:30'); g.dispatch_event('[aria-label="Stop wasted time at"]','change'); W(700); ok('end time',A()['cfg']['idle']['end']=='23:30'); lab('Remove the end time').click(); W(900); ok('clear end',A()['cfg']['idle']['end']=='',A()['cfg']['idle']); g.get_by_role('switch',name='Count idle time as wasted').click(); W(700); ok('idle off freezes',not A()['cfg']['idle']['on'] and len(T()['win'])==4,T().get('win'))
    @step('sounds')
    def _():
        prof('Sounds'); r=g.get_by_role('radiogroup',name='Which device plays sound').get_by_role('radio'); r.nth(1).click(); W(600); ok('only this device',bool(A()['sound'].get('only'))); r.nth(0).click(); W(600); ok('all devices',not A()['sound'].get('only')); q=g.get_by_role('radiogroup',name='Timer finished sound').get_by_role('radio'); n=q.count(); seen=set()
        for i in range(n): q.nth(i).click(); W(250); 
        for i in range(n): q.nth(i).click(); W(650); seen.add(A()['sound']['timer'])
        ok(f'{n} finish sounds can be chosen',len(seen)==n,seen); t=g.get_by_role('switch',name='Tick when',exact=False); t.click(); W(600); ok('tick sound off',A()['sound']['tick']==False); t.click()
    @step('report')
    def _():
        prof('Report and data'); 
        for x in ('This month','Last month','All time','Last 30 days'): g.locator('.rp-chips button',has_text=x).click(); W(200); ok('report '+x,g.locator('.rp-chips button',has_text=x).get_attribute('aria-pressed')=='true')
        print('   report buttons:',g.evaluate("[...document.querySelectorAll('.rp-out button')].map(b=>b.textContent)"))
        for bt in g.locator('.rp-out button').all():
            n=bt.inner_text()
            try:
                with g.expect_download(timeout=2500) as d: bt.click()
                print('   download',n,d.value.suggested_filename)
            except Exception: print('   no download from',repr(n),'| toast:',tst())
        lab('From').fill(key(0)); g.dispatch_event('[aria-label=From]','change'); lab('To').fill(key(-3)); g.dispatch_event('[aria-label=To]','change'); W(300); print('   from after to:',g.inner_text('.rp-out')[:160].replace('\n',' | '))
    @step('groups')
    def _():
        prof('Board, history and calendar','Leaderboard'); lab('Group name').fill('gang'); g.get_by_role('button',name='Start group').click(); W(1500); ok('group started',len(A()['groups'])==1,A()['groups']); lab('Group code').fill('nonsense'); g.get_by_role('button',name='Join').click(); W(300); ok('bad code explained','S17-' in tst(),tst()); lab('Group code').fill('S17-ABCDEFGHJK'); g.get_by_role('button',name='Join').click(); W(1500); ok('joined',len(A()['groups'])==2); g.click('#tabBoard'); W(900); print('   board:',g.inner_text('#vBoard')[:300].replace('\n',' | ')); print('   board buttons:',g.evaluate("[...document.querySelectorAll('#vBoard button')].map(b=>b.textContent||b.getAttribute('aria-label'))"))
        prof('Board, history and calendar','Leaderboard'); g.locator('[aria-label^="Leave "]').first.click(); W(400); g.click('#dlgNo'); W(400); ok('stay',len(A()['groups'])==2); g.locator('[aria-label^="Leave "]').first.click(); W(400); g.click('#dlgYes'); W(900); ok('leave',len(A()['groups'])==1)
        prof('Board, history and calendar','History sharing'); print('   share:',g.evaluate("[...document.querySelectorAll('#profBody button')].map(b=>b.textContent)")); 
    @step('apps')
    def _():
        prof('More Productivity Apps'); print('   apps:',g.evaluate("[...document.querySelectorAll('#profBody button')].map(b=>(b.getAttribute('aria-label')||b.textContent))"))
    @step('no-cheat')
    def _():
        g.click('#tabToday'); W(300); g.click('#adjustBtn'); W(500); g.locator('#sheetEntries input').nth(0).fill('2'); g.click('#saveBtn'); W(1000); g.click('#ncBtn'); W(400); g.click('#dlgYes'); W(500); ok('asks twice',g.is_visible('#dlgYes')); g.click('#dlgYes'); W(1200); ok('no-cheat on, hand hours gone',T().get('nc') and not T().get('t',{}).get('ACCA') and sum(T()['t'].values())<60000,T().get('t')); ok('adjust is locked',not g.is_visible('#adjustBtn') or g.is_disabled('#adjustBtn')); prof('Tracking and rules','What you track'); ok('goals locked',g.locator('.pp-lock').count()==1 and lab('Goal 1 name').is_disabled())
    ok('no errors',not g.errs,g.errs); print(bad or 'all good'); g.screenshot(path='t3.png'); b.close()
