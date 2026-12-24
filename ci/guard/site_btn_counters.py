from site_h import *
U='http://localhost:8765/index.html'
def plan(locked=True): return {"locked":locked,"at":int(time.time()*1000) if locked else 0,"tasks":[
 {"id":"c1","kind":"counter","text":"water","weight":5,"target":8,"count":0,"done":False},{"id":"c2","kind":"counter","text":"pray","weight":5,"target":2,"count":2,"done":False},{"id":"t1","kind":"task","text":"video","weight":10,"target":0,"count":0,"done":False}]}
with sync_playwright() as p:
    b=p.chromium.launch(channel='chrome',args=['--no-sandbox'])
    D["users/U1"]=acct(); D[DK()]={"key":key(),"t":{},"ck":{},"t0":{},"k0":{},"rn":{},"tv":2,"plan":plan()}
    g=dev(b,U); cnt=lambda i:g.inner_text(f'[data-id={i}] .c-num b'); saved=lambda i:[t for t in D[DK()]['plan']['tasks'] if t['id']==i][0]
    dn=lambda i:g.click(f'[data-id={i}] .down'); up=lambda i:g.click(f'[data-id={i}] .up')
    up('c1'); dn('c1'); ok('0 +1 -1 = 0',cnt('c1')=='0',cnt('c1'))
    for _ in range(5): up('c1')
    dn('c1'); dn('c1'); g.wait_for_timeout(1500); ok('+5 -2 = 3, saved',cnt('c1')=='3' and saved('c1')['count']==3,(cnt('c1'),saved('c1')))
    dn('c2'); g.wait_for_timeout(1500); ok('a full counter goes back down',cnt('c2')=='1' and saved('c2')['count']==1,(cnt('c2'),saved('c2')))
    # a change from the other device arrives, then the buttons are pressed
    x=copy.deepcopy(D[DK()]); x['plan']['tasks'][0]['count']=6; D[DK()]=x; bump(); g.wait_for_timeout(1500); ok('the other device counts: shows',cnt('c1')=='6',cnt('c1'))
    dn('c1'); g.wait_for_timeout(1500); ok('minus after a change from the other device',cnt('c1')=='5' and saved('c1')['count']==5,(cnt('c1'),saved('c1')))
    g.click('[data-id=t1] .ck'); g.wait_for_timeout(900); ok('tick',saved('t1')['done']); g.click('[data-id=t1] .ck'); g.wait_for_timeout(900); ok('untick',not saved('t1')['done'])
    # hold
    bx=g.locator('[data-id=c1] .up').bounding_box(); g.mouse.move(bx['x']+20,bx['y']+20); g.mouse.down(); g.wait_for_timeout(1300); g.mouse.up(); ok('hold plus fills to the target and stops',cnt('c1')=='8',cnt('c1'))
    bx=g.locator('[data-id=c1] .down').bounding_box(); g.mouse.move(bx['x']+10,bx['y']+10); g.mouse.down(); g.wait_for_timeout(2000); g.mouse.up(); ok('hold minus empties',cnt('c1')=='0',cnt('c1'))
    g.wait_for_timeout(1200); ok('saved after hold',saved('c1')['count']==0,saved('c1')); g.reload(); g.wait_for_timeout(2500); ok('after reload',cnt('c1')=='0' and cnt('c2')=='1',(cnt('c1'),cnt('c2')))
    ok('no errors',not g.errs,g.errs); b.close()
print(bad or 'all good')
