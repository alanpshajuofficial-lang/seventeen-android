"""Pretend account + pretend cloud for the real website."""
import json, sys, time, copy, re
from playwright.sync_api import sync_playwright
D = {}; N = [0]; LOG = []
def op(s):
    o = json.loads(s); k = o["op"]
    if k == "set": D[o["p"]] = o["d"]; N[0] += 1; LOG.append(o["p"]); return "1"
    if k == "del": D.pop(o["p"], None); N[0] += 1; return "1"
    if k == "get": return json.dumps(D.get(o["p"]))
    if k == "list": return json.dumps({q: v for q, v in D.items() if q.rsplit("/", 1)[0] == o["p"]})
    if k == "n": return str(N[0])
MOCK = """(()=>{const C=o=>window.pyop(JSON.stringify(o));const L=[];
const snap=(p,d)=>({exists:d!=null,id:p.split('/').pop(),data:()=>d,metadata:{hasPendingWrites:false,fromCache:false},ref:null});
const doc=p=>({path:p,collection:c=>col(p+'/'+c),set:async(d,o)=>{if(o&&o.merge)d=Object.assign(JSON.parse(await C({op:'get',p}))||{},d);await C({op:'set',p,d})},delete:()=>C({op:'del',p}),get:async()=>snap(p,JSON.parse(await C({op:'get',p}))),
 onSnapshot(f){const s={p,f,one:1,last:undefined};L.push(s);return()=>L.splice(L.indexOf(s),1)}});
const col=p=>{const c={doc:i=>doc(p+'/'+i),where:()=>c,orderBy:()=>c,limit:()=>c,get:async()=>{const r=JSON.parse(await C({op:'list',p}));return{docs:Object.keys(r).map(k=>snap(k,r[k])),forEach(f){this.docs.forEach(f)}}},onSnapshot(f){const s={p,f,last:{}};L.push(s);return()=>L.splice(L.indexOf(s),1)}};return c};
let ln='';setInterval(async()=>{if(window.OFFLINE)return;const n=await C({op:'n'});if(n===ln&&L.every(s=>s.seen))return;ln=n;for(const s of L.slice()){s.seen=1;if(s.one){const d=await C({op:'get',p:s.p});if(d!==s.last){s.last=d;s.f(snap(s.p,JSON.parse(d)))}}else{const r=JSON.parse(await C({op:'list',p:s.p})),ch=[];for(const k in r){const j=JSON.stringify(r[k]);if(s.last[k]!==j){ch.push({type:s.last[k]?'modified':'added',doc:snap(k,r[k])});s.last[k]=j}}if(ch.length)s.f({docChanges:()=>ch,docs:Object.keys(r).map(k=>snap(k,r[k]))})}}},150);
let q=Promise.resolve();const db={collection:c=>col(c),runTransaction:f=>{if(window.OFFLINE)return Promise.reject({code:'unavailable'});return q=q.catch(()=>{}).then(async()=>{const w=[];const r=await f({get:x=>x.get(),set:(x,d)=>w.push(()=>x.set(d)),delete:x=>w.push(()=>x.delete())});for(const g of w)await g();return r})}};
const u={uid:'U1',email:'tester@x.y'},auth={currentUser:u,onAuthStateChanged(f){setTimeout(()=>f(u),0);return()=>{}},signOut:async()=>{}};const app={};
const FB={apps:[app],app:()=>app,initializeApp:()=>app,auth:()=>auth,firestore:()=>db};Object.defineProperty(window,'firebase',{get:()=>FB,set(){}})})();"""

bad=[]
def ok(n,c,x=""):
    print(("ok   " if c else "FAIL ")+n,"" if c else "=> "+str(x)[:400],flush=True)
    if not c: bad.append(n)
def acct(**k):
    now=int(time.time()*1000)
    a={"v":3,"name":"Tester","created":now,"setupDone":True,"ncDefault":False,"timers":[],"recurring":[],"groups":[],"cfg":{"v":1,"catMode":"default","chk":40,"cats":[{"id":"study","name":"Study","hours":7,"weight":3},{"id":"prod","name":"Productive","hours":4,"weight":1}],"waste":{"on":True,"mode":"default","v":2,"start":5,"r1":12,"z2":8,"r2":6},"idle":{"on":False,"mode":"first","at":"05:00","end":"","since":0}}}
    a.update(k); return a
def dev(b,url,size=(1200,900),touch=False,extra=""):
    c=b.new_context(viewport={"width":size[0],"height":size[1]},has_touch=touch,accept_downloads=True); c.expose_function("pyop",op); c.add_init_script(MOCK+extra); c.route("**/gstatic.com/**",lambda r:r.fulfill(body="",content_type="text/javascript")); c.route("**/*.googleapis.com/**",lambda r:r.abort()); c.route("**/accounts.google.com/**",lambda r:r.abort())
    g=c.new_page(); g.errs=[]; g.on("pageerror",lambda e:g.errs.append(str(e)[:300])); g.on("console",lambda m:m.type=="error" and "Failed to load" not in m.text and g.errs.append("console: "+m.text[:200])); g.goto(url); g.wait_for_timeout(2500); return g
def bump(): N[0]+=1
def key(off=0):
    import datetime; return (datetime.date.today()+datetime.timedelta(days=off)).isoformat()
DK=lambda o=0:"users/U1/days/"+key(o)
