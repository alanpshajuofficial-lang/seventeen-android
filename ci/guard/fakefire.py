"""A pretend Firestore shared by several browsers, for the live sharing guard. No real database is touched.
Like the real one: writes show on the writer at once and reach the others later, the server's own clock orders them, the security rules of the live rooms are applied,
documents over 1 MB are refused, a device can be offline (its writes wait) or have a dead link (nothing arrives and nothing says so)."""
import json, time, threading

class Server:
    def __init__(self): self.D = {}; self.log = []; self.n = 0; self.w = {}; self.deny = []; self.clock = 0; self.reads = 0; self.lock = threading.Lock()
    def now(self): self.clock = max(self.clock + 1, int(time.time() * 1e6)); return self.clock          # microseconds, never the same twice
    def room(self, p): return self.D.get("/".join(p.split("/")[:2]))
    def allowed(self, op, p, uid):
        s = p.split("/")
        if s[0] == "users": return s[1] == uid
        if s[0] != "live": return True
        if len(s) == 2: return op != "del" or (self.D.get(p) or {}).get("host") == uid
        r = self.room(p)
        if not r: return False
        host = r.get("host") == uid; opened = r.get("exp", 0) > time.time() * 1000
        if op == "read": return opened
        if s[2] == "ops": return (host or (opened and r.get("mode") == "edit")) if op == "add" else host if op == "del" else False
        return host
    def op(self, uid, s):
        with self.lock:
            o = json.loads(s); k = o["op"]
            if k == "w":
                for x in o["l"]:
                    p = x["p"]; ex = p in self.D; kind = "del" if x["d"] is None else ("set" if ex else "add")
                    if not self.allowed(kind, p, uid) or (p.startswith("live/") and "/ops/" in p and x["d"] is not None and len(x["d"]) > 4): self.deny.append((uid, kind, p)); return json.dumps({"err": "permission-denied"})
                    if x["d"] is not None and len(json.dumps(x["d"])) > 1048576: self.deny.append((uid, "too big", p)); return json.dumps({"err": "invalid-argument"})
                for x in o["l"]:
                    p, d = x["p"], x["d"]; q = p.split("/"); t = q[2] if len(q) > 2 else q[0]; self.w[t] = self.w.get(t, 0) + 1
                    if d is None: self.D.pop(p, None)
                    else:
                        if x.get("m"): d = {**(self.D.get(p) or {}), **d}
                        for f, v in d.items():
                            if isinstance(v, dict) and v.get("__sv"): d[f] = {"__ts": self.now()}
                        self.D[p] = d
                    self.n += 1; self.log.append((self.n, p, d))
                return json.dumps({"n": self.n})
            if k == "get": return json.dumps({"d": self.D.get(o["p"])} if self.allowed("read", o["p"], uid) else {"err": "permission-denied"})
            if k == "list":
                if not self.allowed("read", o["p"] + "/x", uid): return json.dumps({"err": "permission-denied"})
                r = {q: v for q, v in self.D.items() if q.rsplit("/", 1)[0] == o["p"]}; self.reads += len(r); return json.dumps({"n": self.n, "d": r})
            if k == "since":
                return json.dumps({"n": self.n, "l": [(p, d) for n, p, d in self.log[o["n"]:] if p in o["o"] or p.rsplit("/", 1)[0] in o["c"]]}) if self.n > o["n"] else ""

MOCK = """(()=>{const UID='%UID%',LAT=%LAT%,SKEW=%SKEW%;if(SKEW){const D0=Date,n0=D0.now.bind(D0);const D1=function(...a){return new.target?(a.length?new D0(...a):new D0(n0()+SKEW)):new D0(n0()+SKEW).toString()};D1.prototype=D0.prototype;D1.now=()=>n0()+SKEW;D1.parse=D0.parse;D1.UTC=D0.UTC;window.Date=D1}
const C=async o=>{const r=JSON.parse(await window.pyop(JSON.stringify(o))||'{}');if(r.err){const e=new Error(r.err);e.code=r.err;throw e}return r};const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const TS=u=>({seconds:Math.floor(u/1e6),nanoseconds:(u%1e6)*1000,toMillis:()=>Math.floor(u/1000)}),val=d=>{if(!d)return d;const o={};for(const k in d){const v=d[k];o[k]=v&&v.__ts?TS(v.__ts):v&&v.__sv?null:v}return o};
const SV={__sv:1},L=new Set(),PW=[];/* writes on their way */
const id20=()=>Array.from({length:20},()=>'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789'[Math.floor(Math.random()*62)]).join('');
const snap=(p,d,pend,fc)=>({exists:d!=null,id:p.split('/').pop(),data:o=>{const v=val(d);if(v&&o&&o.serverTimestamps=='estimate')for(const k in d)if(d[k]&&d[k].__sv)v[k]=TS(Date.now()*1000);return v},metadata:{hasPendingWrites:!!pend,fromCache:!!fc},ref:doc(p)});
const emit=(s,ch,fc)=>{if(s.dead)return;if(s.one){s.f(snap(s.p,s.docs.has(s.p)?s.docs.get(s.p).d:null,0,fc));return}
 const all=[...s.docs].map(([p,e])=>snap(p,e.d,e.pend,fc));s.f({docs:all,size:all.length,metadata:{fromCache:!!fc,hasPendingWrites:all.some(x=>x.metadata.hasPendingWrites)},docChanges:()=>ch.map(([type,p,e])=>({type,doc:snap(p,e.d,e.pend,fc)})),forEach(f){all.forEach(f)}})};
const parent=p=>p.slice(0,p.lastIndexOf('/'));
/* what a listener shows = what the server has, with this device's own unconfirmed writes on top */
const put=(s,p,d,pend,ch)=>{const e=s.docs.get(p);if(d==null){if(e){s.docs.delete(p);ch.push(['removed',p,e])}return}if(e&&!!e.pend==!!pend&&JSON.stringify(e.d)==JSON.stringify(d))return;const n={d,pend};s.docs.set(p,n);ch.push([e?'modified':'added',p,n])};
const isPend=p=>PW.some(w=>w.l.some(x=>x.p==p));
const local=l=>{for(const s of L){const ch=[];for(const x of l)if(s.one?s.p==x.p:s.p==parent(x.p))put(s,x.p,x.d,1,ch);if(ch.length&&s.ready)setTimeout(()=>emit(s,ch,window.OFFLINE),0)}};
const write=l=>{l=l.map(x=>JSON.parse(JSON.stringify(x)));return new Promise((res,rej)=>{const w={l,res,rej};PW.push(w);local(l);pump()})};
let pumping=0;const pump=async()=>{if(pumping)return;pumping=1;try{while(PW.length){if(window.OFFLINE||window.DEAD){await sleep(60);continue}
 /* several writes travel together, but they are confirmed in the order they were made, like the real one */
 const B=PW.slice(0,10);await sleep(LAT*(.5+Math.random()));if(window.OFFLINE||window.DEAD)continue;for(const w of B){let er=null,r=null;try{r=await C({op:'w',l:w.l})}catch(e){er=e}PW.shift();
  if(er){for(const s of L){const ch=[];for(const x of w.l)if(s.one?s.p==x.p:s.p==parent(x.p))put(s,x.p,s.srv.has(x.p)?s.srv.get(x.p):null,0,ch);if(ch.length)emit(s,ch)}w.rej(er)}else w.res()}}}finally{pumping=0}};
const start=async s=>{s.srv=new Map();s.docs=new Map();if(window.OFFLINE){s.ready=1;emit(s,[],1);while(window.OFFLINE)await sleep(100)}await sleep(LAT);while(window.DEAD)await sleep(100);if(s.dead)return;let r;try{r=s.one?{d:{[s.p]:(await C({op:'get',p:s.p})).d}}:await C({op:'list',p:s.p})}catch(e){s.dead=1;L.delete(s);s.e&&s.e(e);return}
 const ch=[];for(const p in r.d){if(r.d[p]==null)continue;s.srv.set(p,r.d[p]);put(s,p,r.d[p],0,ch)}for(const w of PW)for(const x of w.l)if(s.one?s.p==x.p:s.p==parent(x.p))put(s,x.p,x.d,1,ch);s.at=r.n;s.ready=1;emit(s,ch)};
let N=0;setInterval(async()=>{if(window.OFFLINE||window.DEAD||!L.size||window._pl)return;window._pl=1;try{const o=[],c=[];L.forEach(s=>s.one?o.push(s.p):c.push(s.p));const r=await C({op:'since',n:N,o,c});if(!r.l)return;const at=N;N=r.n;const lat=LAT*(.5+Math.random());setTimeout(()=>{if(window.DEAD){N=Math.min(N,at);return}
 for(const s of[...L]){if(!s.ready){s.miss=(s.miss||[]).concat(r.l);continue}const ch=[];for(const[p,d]of(s.miss||[]).concat(r.l)){if(s.one?s.p!=p:s.p!=parent(p))continue;d==null?s.srv.delete(p):s.srv.set(p,d);if(d!=null&&isPend(p)&&JSON.stringify(d).includes('__ts')==false)continue;put(s,p,d,0,ch)}s.miss=null;if(ch.length)emit(s,ch)}},Math.max(lat,(window._la||0)-performance.now()));window._la=performance.now()+lat}finally{window._pl=0}},40);
const listen=(p,one,a)=>{let[o,f,e]=typeof a[0]=='function'?[{},...a]:a;const s={p,one,f,e,docs:new Map(),srv:new Map()};L.add(s);start(s);return()=>{s.dead=1;L.delete(s)}};
const over=(p,d)=>{for(const w of PW)for(const x of w.l)if(x.p==p)d=x.d;return d};
const net=async()=>{const t=Date.now();while(window.DEAD)await sleep(100);if(window.OFFLINE){const e=new Error('unavailable');e.code='unavailable';throw e}await sleep(LAT)};
const doc=p=>({path:p,id:p.split('/').pop(),collection:c=>col(p+'/'+c),set:(d,o)=>write([{p,d,m:!!(o&&o.merge)}]),update:async d=>{await net();const r=(await C({op:'get',p})).d;return write([{p,d:{...r,...d}}])},delete:()=>write([{p,d:null}]),get:async()=>{await net();return snap(p,over(p,(await C({op:'get',p})).d))},onSnapshot:(...a)=>listen(p,1,a)});
const col=p=>{const c={path:p,doc:i=>doc(p+'/'+(i||id20())),add:async d=>{const r=doc(p+'/'+id20());await r.set(d);return r},where:()=>c,orderBy:()=>c,limit:()=>c,get:async()=>{await net();const r=(await C({op:'list',p})).d,m=Object.keys(r).map(k=>snap(k,r[k]));return{docs:m,size:m.length,empty:!m.length,forEach(f){m.forEach(f)}}},onSnapshot:(...a)=>listen(p,0,a)};return c};
let q=Promise.resolve();const db={doc,collection:col,batch:()=>{const l=[];return{set:(r,d)=>l.push({p:r.path,d}),delete:r=>l.push({p:r.path,d:null}),update(){},commit:()=>write(l)}},disableNetwork:async()=>{window.NETOFF=1;if(window.DEAD==1)window.DEAD=0},enableNetwork:async()=>{window.NETOFF=0},
 runTransaction:f=>q=q.catch(()=>{}).then(async()=>{const w=[];const r=await f({get:x=>x.get(),set:(x,d)=>w.push({p:x.path,d}),delete:x=>w.push({p:x.path,d:null})});if(w.length)await write(w);return r})};
const u={uid:UID,email:UID+'@x.y',getIdToken:async()=>'t'},auth={currentUser:u,onAuthStateChanged(f){setTimeout(()=>f(u),0);return()=>{}},signOut:async()=>{}},app={};const fs=()=>db;fs.FieldValue={serverTimestamp:()=>SV,delete:()=>null};
const FB={apps:[app],app:()=>app,initializeApp:()=>app,auth:()=>auth,firestore:fs};Object.defineProperty(window,'firebase',{get:()=>FB,set(){}});window.PWN=()=>PW.length})();"""

def device(browser, server, uid, url, lat=80, skew=0, size=(1100, 760), touch=False):
    c = browser.new_context(viewport={"width": size[0], "height": size[1]}); c.expose_function("pyop", lambda s: server.op(uid, s))
    c.add_init_script(MOCK.replace("%UID%", uid).replace("%LAT%", str(lat)).replace("%SKEW%", str(skew)))
    c.route("**/gstatic.com/**", lambda r: r.fulfill(body="", content_type="text/javascript"))
    g = c.new_page(); g.errs = []; g.uid = uid; g.on("pageerror", lambda e: g.errs.append(str(e)[:300])); g.on("console", lambda m: m.type == "error" and "draw failed" in m.text and g.errs.append(m.text[:300])); g.goto(url); g.wait_for_timeout(1800); return g
