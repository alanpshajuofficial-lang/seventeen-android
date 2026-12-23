// The score guard, site half. Takes the real functions out of the website's app.js.
//   node ci/guard/site_score.js <site>/app.js            checks the site against the shared cases
//   node ci/guard/site_score.js <site>/app.js --write    makes the shared cases again (the app is then checked against them by ScoreTest)
const fs=require('fs'),path=require('path');const f=process.argv[2],s=fs.readFileSync(f,'utf8'),OUT=path.join(__dirname,'../../app/src/test/resources/score_cases.json');
const cut=(a,b)=>{const i=s.indexOf(a);if(i<0)throw Error('missing '+a);const j=s.indexOf(b,i);if(j<0)throw Error('missing '+b);return s.slice(i,j)};
const src=cut('const tallyOf =','/* Set a category')+cut('  function cleanDay(key, d) {','  const newSW')+cut('  const isTallyPath','  /* The idle window that opened')+cut('  function newerClocks','  function receive')+"const cleanItem=(t)=>t;const cleanCat=(c)=>String(c||'');const cl=(o)=>JSON.parse(JSON.stringify(o));";
const m=new Function('S','clamp','MAX_TASKS',src+';return{cleanDay,newerClocks,mergeRuns}')({days:{},acct:{}},(v,a,b)=>Math.min(b,Math.max(a,v)),40);
const M=60000,T=Date.parse('2026-12-23T04:00:00Z'),r=(c,a,b)=>[c,T+a*M,T+b*M];
const A=r('study',0,13),B=r('study',20,60);
const named=[
 ['both devices ran the stopwatch, one saved an old total',{t:{study:40*M},ck:{study:40*M},t0:{},k0:{},rn:{a:A,b:B}},{study:53*M}],
 ['the same, new way of saving',{tv:2,t:{study:40*M},ck:{study:40*M},t0:{},k0:{},rn:{a:A,b:B}},{study:53*M}],
 ['a day that already lost minutes gets them back',{t:{study:40*M},ck:{study:40*M},t0:{study:-13*M},k0:{study:-13*M},rn:{a:A,b:B}},{study:53*M}],
 ['a day lowered by hand stays lowered',{t:{study:45*M},ck:{study:53*M},t0:{study:-8*M},k0:{},rn:{a:A,b:B}},{study:45*M}],
 ['hours added by hand stay',{t:{study:83*M},ck:{study:53*M},t0:{study:30*M},k0:{},rn:{a:A,b:B}},{study:83*M}],
 ['a very old day keeps its hours',{t:{study:120*M},ck:{study:60*M}},{study:120*M}],
 ['hours added by a very old version still count',{t:{study:63*M},ck:{study:53*M},t0:{},k0:{},rn:{a:A,b:B}},{study:63*M}]];
let bad=0;const same=(a,b)=>JSON.stringify(Object.entries(a).sort())===JSON.stringify(Object.entries(b).sort());
for(const [n,d,w] of named){const g=m.cleanDay('2026-12-23',d).t;if(!same(g,w)){bad++;console.log('FAIL',n,g,'should be',w)}}
const now=Date.now(),clk=(rv,x)=>({sw:{rv,x},timers:[]});
if(m.newerClocks(clk(now-60000,'new'),clk(now-600000,'old'))?.sw.x!=='new'){bad++;console.log('FAIL a late old stopwatch state replaced the newer one')}
if(m.newerClocks(clk(now-600000,'old'),clk(now,'new'))){bad++;console.log('FAIL a newer stopwatch state was refused')}
if(process.argv[3]==='--write'){let sd=7;const R=n=>{sd=sd*48271%2147483647;return sd%n},C=['study','other','waste'],cases=named.map(([name,d])=>({name,d}));
 const tl=(neg)=>{const o={};C.forEach(c=>{if(R(3)==0)o[c]=(R(120)-(neg?40:0))*M});return o};
 for(let i=0;i<400;i++){const rn={};for(let k=0;k<R(5);k++){const a=R(600);rn[C[R(3)]+'@w'+(T+a*M)]=null;const key=Object.keys(rn).pop();rn[key]=r(key.split('@')[0],a,a+1+R(90))}
  const d={rn};if(R(5)){d.t0=tl(1);d.k0=tl(R(4)==0)}if(R(6))d.t=tl(0);if(R(6))d.ck=tl(0);if(R(2))d.tv=2;cases.push({name:'random '+i,d})}
 cases.forEach(c=>{const x=m.cleanDay('2026-12-23',c.d);c.t=x.t;c.ck=x.ck});fs.writeFileSync(OUT,JSON.stringify(cases));console.log('wrote',cases.length,'cases')}
else{const cs=JSON.parse(fs.readFileSync(OUT));cs.forEach(c=>{const x=m.cleanDay('2026-12-23',c.d);if(!same(x.t,c.t)||!same(x.ck,c.ck)){bad++;if(bad<6)console.log('FAIL',c.name)}});console.log(cs.length,'shared cases')}
console.log(bad?bad+' FAILED':'site score: all good');process.exit(bad?1:0);
