from site_h import *
import random
seed=int(sys.argv[1]); random.seed(seed); H=3600000
PICK="""(skip)=>{const m=[...document.querySelectorAll('button,input,select,[role=switch],[role=radio],a[href="#"]')].filter(e=>{const r=e.getBoundingClientRect();if(!r.width||!r.height||e.disabled)return false;const t=(e.id+' '+(e.getAttribute('aria-label')||'')+' '+e.textContent).toLowerCase();return !skip.some(s=>t.includes(s))});window.__m=m;return m.map(e=>(e.id||e.getAttribute('aria-label')||e.dataset.a||e.textContent||e.className||'').slice(0,40))}"""
with sync_playwright() as p:
    b=p.chromium.launch(channel='chrome',args=['--no-sandbox','--use-fake-device-for-media-stream','--use-fake-ui-for-media-stream'])
    # Seventeen
    D["users/U1"]=acct(groups=[{"code":"S17-ABCDEFGHJK","name":"gang"}]); 
    for o in range(1,9): D[DK(-o)]={"key":key(-o),"t":{"study":o*H},"ck":{},"t0":{"study":o*H},"k0":{},"rn":{},"tv":2}
    g=dev(b,'http://localhost:8765/index.html',(412,915) if seed%2 else (1200,900)); g.set_default_timeout(1500); log=[]
    g.on('dialog',lambda d:d.dismiss())
    for i in range(450):
        L=g.evaluate(PICK,['log out','logout','reload','ink notebooks','open ink'])
        if not L: g.keyboard.press('Escape'); g.wait_for_timeout(200); continue
        k=random.randrange(len(L)); log.append(L[k]); n=len(g.errs)
        g.evaluate("([k,v])=>{const e=__m[k];if(!e||!e.isConnected)return;if(e.tagName=='INPUT'&&!['checkbox','radio','range'].includes(e.type)){e.focus();const S=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;S.call(e,e.type=='date'?'2026-12-0'+(1+v%9):e.type=='time'?'0'+(v%9)+':30':e.type=='number'||e.inputMode=='numeric'?String(v%70):'word '+v);e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));e.blur()}else{for(const t of['pointerdown','pointerup'])e.dispatchEvent(new PointerEvent(t,{bubbles:true,pointerId:1,button:0}));e.click()}}",[k,random.randrange(1000)]); g.wait_for_timeout(random.choice((15,60,250)))
        if len(g.errs)>n: print('   error after',log[-4:],g.errs[n:])
        if i%60==59:
            bad_day=[k2 for k2,v in D.items() if '/days/' in k2 and any(x<0 for x in (v.get('t') or {}).values())]; bad_day and ok('hours never negative',False,bad_day)
    dom=g.evaluate("!document.getElementById('app').hidden"); ok(f'Seventeen: {len(log)} random presses, no error',not g.errs and dom,g.errs[:3]); g.context.close()
    # Ink
    c=b.new_context(viewport={"width":1180,"height":800}); g=c.new_page(); e=[]; g.on('pageerror',lambda x:e.append(str(x)[:250])); g.goto('http://localhost:8791/'); g.wait_for_timeout(1500); g.set_default_timeout(1500); log=[]; g.on('dialog',lambda d:d.dismiss())
    g.evaluate("()=>{const n={id:uid(),p:'',k:'n',name:'M',c:Date.now(),ts:0,inf:false,cv:0,sc:'v',fl:0,pg:[],th:''};for(let i=0;i<2;i++){const q=mkPage({size:'A5',or:'l',bg:'#000000',tp:'g',sp:24,rw:6,cl:4},n.id);pc.set(q.id,q);tpg(q);n.pg.push(q.id)}nodes.push(n);tn(n);return openNote(n.id)}"); g.wait_for_timeout(600)
    for i in range(550):
        if random.random()<.3 and g.evaluate("!!cur&&!dlg.open"):
            x,y=random.randint(150,1000),random.randint(150,700); g.mouse.move(x,y); g.mouse.down()
            for _ in range(8): x+=random.randint(-40,60); y+=random.randint(-30,40); g.mouse.move(x,y)
            g.mouse.up(); log.append('draw'); n=len(e)
        else:
            L=g.evaluate(PICK,['install','export','download','pdf','import']); 
            if not L: g.keyboard.press('Escape'); continue
            k=random.randrange(len(L)); log.append(L[k]); n=len(e); g.evaluate("k=>{const e=__m[k];if(!e||!e.isConnected||e.type=='file')return;if(e.tagName=='INPUT'&&e.type=='text'){e.value='w';e.dispatchEvent(new Event('input',{bubbles:true}))}else e.click()}",k); g.wait_for_timeout(random.choice((10,40,160)))
        if len(e)>n: print('   ink error after',log[-4:],e[n:])
    g.wait_for_timeout(800); ok(f'Ink Notes: {len(log)} random presses, no error',not e,e[:3]); b.close()
print(bad or 'all good')
