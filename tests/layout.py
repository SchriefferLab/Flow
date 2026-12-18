from pathlib import Path
from playwright.sync_api import sync_playwright

mock = Path('tests/ui.py').read_text(encoding='utf8').split('mock="""')[1].split('"""')[0]
with sync_playwright() as w:
    browser = w.chromium.launch(channel="msedge")
    p = browser.new_page()
    errors = []
    p.on("pageerror",lambda e:errors.append(str(e)))
    p.set_default_timeout(3000)
    p.set_content(Path('assets/index.html').read_text(encoding='utf8').replace('<body>','<body>'+mock))
    p.evaluate('applyInset(28)')
    def check_stats(visible):
        for part in ['.connectionStats','.connectionStats .label','.rates','[data-rate=down]','[data-rate=up]','.site']:
            assert p.locator(part).count()==1 and p.locator(part).is_visible()==visible,part
    check_stats(False)
    p.evaluate("vpnState(0,true,{},'demo')")
    check_stats(False)
    p.evaluate("vpnState(100,false,{},'demo','线路可用')")
    check_stats(True)
    p.wait_for_timeout(400)
    for x,y in [(320,568),(360,780),(412,915),(780,360),(568,320),(600,800),(768,1024),(1024,768),(1280,800),(820,1180)]:
        p.set_viewport_size({'width':x,'height':y})
        dims=p.evaluate("""()=>{
         const h=document.querySelector('#flow-ios>div:first-child')
         const box=s=>h.querySelector(s).getBoundingClientRect()
         return [h.scrollWidth-innerWidth,h.scrollHeight-innerHeight,Math.round(box('.site').bottom-innerHeight),box('.power').right>box('.homeOptions').left&&box('.power').bottom>box('.homeOptions').top]
        }""")
        print(x,y,dims)
        assert max(dims[:3])<=0 and not dims[3]
    p.evaluate("vpnState(0,false,{},'demo');traffic(0,0,12,34)")
    check_stats(False)
    def loc(a):return p.locator('[data-a='+a+']').last
    def act(a):
        loc(a).click()
        p.wait_for_timeout(450)
    p.evaluate("FlowNative.longPressTimeout=()=>300")
    def hold(a):
        b=loc(a)
        b.scroll_into_view_if_needed()
        b.hover()
        p.mouse.down()
        p.wait_for_timeout(155)
        assert not p.locator('.assist').is_visible()
        p.wait_for_timeout(240)
        p.mouse.up()
        assert p.locator('.assist').is_visible() and len(p.locator('.explain p').inner_text())>10,a
        p.wait_for_timeout(390)
        a1=b.bounding_box()
        a2=p.locator('.bubble').bounding_box()
        assert min(abs(a1['y']-a2['y']-a2['height']-14),abs(a2['y']-a1['y']-a1['height']-14))<2,(a,a1,a2)
        assert a2['y']>=28 and a2['y']+a2['height']<p.viewport_size['height']
        p.locator('.explain button').click()
        p.locator('.assist').wait_for(state='hidden')
    p.evaluate("window.calls=[]; FlowNative.tool=k=>calls.push(k);FlowNative.openAuthor=()=>calls.push('author'); homeOpened()")
    assert p.evaluate('calls')==[]
    check_stats(False)
    p.evaluate("vpnState(100,false,{},'demo','线路可用');homeOpened()")
    assert p.evaluate("calls")==['home']
    assert '检测中' in p.locator('.site').inner_text()
    p.evaluate("vpnState(100,false,{},'demo','验证失败')")
    assert p.locator('.site').inner_text().endswith('不可用')
    p.evaluate("vpnState(100,false,{},'demo','线路可用')")
    assert p.locator('.site').inner_text().endswith('· 可用')
    act('settings')
    act('close')
    assert p.evaluate('calls')==['home','home']
    p.evaluate("vpnState(0,false,{},'demo')")
    # A system long press starts the original animations once, without waiting for the fallback.
    assert loc('settings').evaluate("""el=>{
        const event=name=>el.dispatchEvent(new PointerEvent(name,{bubbles:true,isPrimary:true,pointerType:'touch'}))
        event('pointerdown')
        event('contextmenu')
        event('contextmenu')
        event('pointerup')
        return [...document.querySelectorAll('.assist,.bubble')].map(e=>e.getAnimations().map(a=>a.effect.getTiming().duration))
    }""")==[[360],[420]]
    p.wait_for_timeout(500)
    assert p.locator('.assist').is_visible()
    assert not p.locator('.bubble').evaluate('e=>e.getAnimations().length')
    p.locator('.explain button').click()
    p.locator('.assist').wait_for(state='hidden')
    loc('settings').evaluate("""el=>{
        for(const name of ['pointerdown','pointercancel','contextmenu'])
            el.dispatchEvent(new PointerEvent(name,{bubbles:true,isPrimary:true,pointerType:'touch'}))
    }""")
    p.wait_for_timeout(500)
    assert p.locator('.assist').is_hidden()
    hold('settings')
    act('settings')
    hold('line')
    assert 'SchriefferLab' in loc('author').inner_text()
    hold('author')
    act('author')
    assert p.evaluate('calls')==['home','home','author']
    for x,y in [(1024,768),(320,568),(568,320),(360,780)]:
        p.set_viewport_size({'width':x,'height':y})
        assert p.locator('.pageBody').evaluate('e=>e.scrollWidth<=e.clientWidth')
        loc('dark').scroll_into_view_if_needed()
        assert loc('dark').bounding_box()['y']<y-25
    for target in ['dark','light']:
        colors=p.evaluate("""async target=>{
         const read=()=>['.brand path+path','[data-a=line] svg','[data-a=settings] svg','.power svg'].map((s,i)=>getComputedStyle(document.querySelector(s))[i?'color':'fill'])
         let a=read()
         document.querySelector('[data-a='+target+']').click()
         await new Promise(r=>setTimeout(r,155))
         let b=read()
         await new Promise(r=>setTimeout(r,370))
         return [a,b,read()]
        }""",target)
        print(colors)
        assert all(len(set(c))==3 for c in zip(*colors))
    act('line')
    hold('auto')
    hold('v6')
    hold('multi')
    assert loc('auto').get_attribute('aria-checked')=='false'
    for _ in range(2):
        n=p.evaluate("""async()=>{
         document.querySelector('[data-a=auto]').click()
         await new Promise(r=>setTimeout(r,95))
         return new DOMMatrix(getComputedStyle(document.querySelector('[data-a=auto] i')).transform).m41
        }""")
        print('thumb',n)
        assert 0<n<18
        p.wait_for_timeout(300)
    act('close')
    act('import')
    p.locator('#url').focus()
    assert p.locator('#url').evaluate('e=>getComputedStyle(e).outlineStyle')=='none'
    act('close')
    act('policy')
    act('new')
    hold('proxy')
    assert not errors,errors
    print('Layout and motion passed')
