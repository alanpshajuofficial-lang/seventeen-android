from site_h import *
U='http://localhost:8765/index.html'
with sync_playwright() as p:
    b=p.chromium.launch(channel='chrome',args=['--no-sandbox']); H=3600000
    D["users/U1"]=acct(groups=[{"code":"S17-ABCDEFGHJK","name":"A very long group name here"}],recurring=[{"id":"rA","kind":"counter","text":"drink two big glasses of water after lunch","weight":5,"target":800}],timers=[{"id":"t1","name":"A long timer name for ACCA","total":600,"left":600}])
    D[DK()]={"key":key(),"t":{"study":7*H,"w":9*H},"ck":{},"t0":{"study":7*H,"w":9*H},"k0":{},"rn":{},"tv":2}
    for w,h in((320,640),(360,780),(412,915),(600,960),(820,1180),(1024,768),(1440,900)):
        g=dev(b,U,(w,h),True); g.set_default_timeout(5000); W=g.wait_for_timeout
        OV="""()=>{const W=innerWidth,o=[];if(document.documentElement.scrollWidth>W+1)o.push('page '+document.documentElement.scrollWidth);document.querySelectorAll('button,input,h1,h2,b,span,p,a').forEach(e=>{const r=e.getBoundingClientRect();if(r.width&&r.height&&getComputedStyle(e).visibility!='hidden'&&(r.right>W+2||r.left<-2)&&!e.closest('[hidden]')&&!e.closest('.ink-ov'))o.push((e.id||e.className||e.tagName)+':'+e.textContent.slice(0,20))});return o.slice(0,6)}"""
        def chk(n): W(350); o=g.evaluate(OV); ok(f"{w}px {n}",not o,o)
        chk('today'); g.click('#tabHist'); chk('history'); g.click('#tabBoard'); W(500); chk('board'); g.click('#whoBtn'); chk('profile')
        for a,its in(('Tracking and rules',('What you track','Repeating items','Wasted time','Idle time','No-cheat')),('Board, history',('Leaderboard','History sharing','Google Calendar')),('Sounds',()),('Report and data',()),('More Productivity',())):
            while g.locator('.pf-back').count(): g.locator('.pf-back').first.click(); W(120)
            g.locator('.pf-row',has_text=a).first.click(); W(150); chk(a)
            for i in its: g.locator('.pf-row',has_text=i).first.click(); chk(i); g.locator('.pf-back').first.click(); W(120)
        g.context.close()
    b.close()
print(bad or 'all good')
