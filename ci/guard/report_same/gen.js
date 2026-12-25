const fs=require('fs'),S='/home/claude/site/progress-seventeen/';let L=fs.readFileSync(S+'logic.js','utf8'),A=fs.readFileSync(S+'app.js','utf8');
const cut=(a,b)=>{const i=A.indexOf(a),j=A.indexOf(b,i);if(i<0||j<0)throw a;return A.slice(i,j)};
const src=L+'\nlet S={acct:null,days:{},today:""};const MAX_TASKS=20,uid=()=>"u",sources=()=>[],isLinked=()=>false;'+cut('  const cfg = () => S.acct.cfg;','  /* No-cheat belongs')+cut('  const tallyOf','  function setDayTotal')+cut('  function cleanItem(t)','  /* A recurring item')+cut('  function cleanDay(key, d)','  const newSW')+'const cleanCat=(c)=>String(c||"").replace(/[^A-Za-z0-9_-]/g,"").slice(0,20);'+cut('  function breakdownFor','  const anyTracking').replace('liveT(key, now)','(S.days[key]||{t:{}}).t')+cut('  function trackedIn(t, c)','  /* With a set start')+cut('  function recDue','  function recLabel')+'const HOSTED=true,SHARE_URL="https://progress-seventeen.netlify.app";'+cut('  function weekStats(','  const shortDay')+cut('  const addDays = ','  function setPreset')+cut('  const hrs2','  function buildJson')+cut('  function reportDays','  const labelOf')+';const rep={from:"0000",to:"9999"};return {rep,reportDays,buildCsv,weekStats,computeStats,S,cleanCfg,cleanDay,breakdownFor,streakActive,recDue,keyOf,nextPenaltyIn,ruleOf,cfgAt}';
const M=new Function(src)();let sd=+process.argv[2]||7;const R=()=>(sd=sd*48271%2147483647)/2147483647,I=(a,b)=>a+Math.floor(R()*(b-a+1)),pick=a=>a[I(0,a.length-1)],H=3600000;
const inp=[],out=[],bad=0;const cfg=()=>{const n=I(1,4),cats=[];for(let i=0;i<n;i++)cats.push({id:'c'+i,name:'G'+i,hours:pick([.25,.5,1,2.5,4,7,16]),weight:pick([.5,1,2,3,7.5,20])});const w=pick([{on:false},{on:true,mode:'default',v:2},{on:true,mode:'default',v:0},{on:true,mode:'default'},{on:true,mode:'custom',v:2,start:pick([0,1.25,3,5,16]),r1:I(1,120),z2:pick([0,2,4.5,8,17]),r2:I(1,120)}]);return{catMode:'custom',chk:pick([10,35,40,45,90]),cats,waste:w,idle:{on:R()<.5,mode:pick(['first','time']),at:'05:00',end:pick(['','23:00','00:00']),since:0}}};

const fs2=fs;const NM=['Study','Client, "big" work','Maths','പഠനം','C'];
const RealNow=Date.now;
for(let q=0;q<400;q++){const base=new Date(2026,I(0,11),I(1,28)),td=M.keyOf(base),now=+base+I(1,24*H-1);
 const mk=()=>{const c=cfg();c.cats.forEach((x,i)=>{x.id='c'+I(0,2)*4+i;x.name=pick(NM)+i});return c};
 const c0=mk(),c1=mk();const acct={cfg:c0,cfgLog:R()<.6?[{id:M.keyOf(new Date(+base-I(1,20)*864e5)),cfg:c1}]:[]};
 const days=[];for(let o=0;o<I(1,30);o++){if(R()<.35)continue;const dt=new Date(base);dt.setDate(dt.getDate()-o);const key=M.keyOf(dt),ds=+dt,t0={},rn={};
  for(const i of [...c0.cats,...c1.cats].map(x=>x.id).concat('w'))if(R()<.5)t0[i]=I(0,6*H);
  if(R()<.5){const a=ds+I(0,10*H);rn[c0.cats[0].id+'@w'+a]=[c0.cats[0].id,a,a+I(1,2*H)]}
  const day={key,t:{},ck:{},t0,k0:{},rn,tv:2};if(R()<.3)day.nc=true;if(R()<.3){const a=ds+I(0,9*H);day.win=[a,Math.min(a+17*H,ds+24*H),0]}
  if(R()<.6)day.plan={locked:R()<.7,at:1,tasks:Array.from({length:I(0,5)},(_,i)=>R()<.5?{id:'t'+i,kind:'counter',text:'a',weight:pick([.5,1,5,100]),target:7,count:I(0,7),done:false}:{id:'t'+i,kind:'task',text:'b',weight:pick([1,2.5,9]),target:0,count:0,done:R()<.5})};
  days.push(day)}
 inp.push(JSON.stringify({acct,today:td,now,days}));const x=JSON.parse(inp[q]);
 M.S.acct={cfg:M.cleanCfg(x.acct.cfg),cfgLog:x.acct.cfgLog.map(e=>({id:e.id,cfg:M.cleanCfg(e.cfg)}))};M.S.today=td;M.S.days={};x.days.forEach(d=>M.S.days[d.key]=M.cleanDay(d.key,d));
 Date.now=()=>now;const rows=M.reportDays(now);const es=rows.map(r=>({key:r.key,score:r.bd.total,active:M.streakActive(r.key,r.bd)}));const st=M.computeStats(es,td);
 out.push(M.buildCsv(rows)+'AVG '+st.avg7+' '+st.avg7Count+' '+M.weekStats(td,now).avg);
}
fs.writeFileSync('in.json',inp.join('\n'));fs.writeFileSync('js.txt',out.join('\n')+'\n');