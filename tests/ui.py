from pathlib import Path
from playwright.sync_api import sync_playwright
with sync_playwright() as w:
    browser=w.chromium.launch(channel="msedge")
    p=browser.new_page(viewport={"width":360,"height":780})
    p.set_default_timeout(2400)
    errors=[]
    p.on("pageerror",lambda e:errors.append(str(e)))
    mock="""<script>
    var saved='{}', names=[]
    var FlowNative={state:()=>saved,store:x=>saved=x,apps:()=>JSON.stringify([['a.a','A'],['b.b','B']]),nodes:()=>JSON.stringify(names),
    pickFile:()=>{names=['Local'];setTimeout(()=>importDone(true),20)},
    links:()=>names.filter(n=>n!=='Local').length,
    measure:()=>setTimeout(()=>measured([150,151,-1]),30),
    deleteNodes:(json,j)=>{
        const ids=JSON.parse(json)
        if(window.rejectDelete){setTimeout(()=>deleted(false),20);return}
        names=names.filter((n,i)=>!ids.includes(i))
        setTimeout(()=>deleted(true,Math.max(0,Math.min(j-ids.filter(i=>i<j).length,names.length-1))),20)
    },
    applyUpdate:ok=>{if(ok){names=['Tokyo','Hong Kong','Local'];setTimeout(()=>importDone(true),20)}},
    download:()=>setTimeout(()=>previewUpdate({local:false,added:2,removed:0,total:2}),20)}
    </script>"""
    def act(*names):
        for name in names:p.locator('[data-a='+name+']').click()
    ui=Path('assets/index.html').read_text(encoding='utf8')
    p.set_content(ui.replace('<body>','<body>'+mock))
    assert not p.locator('#flow-ios.night').count()
    act('settings','share','usbLink')
    assert p.locator('[data-a=tetherSettings]').count()
    p.evaluate("vpnState(Date.now(),false,{usbLink:'192.168.42.1'},'demo','线路可用')")
    assert '192.168.42.1:27890' in p.locator('.sheet').inner_text()
    assert not p.locator('[data-a=rotate]').count()
    assert not p.locator('[data-a=connect]').count()
    act('usb','adb')
    p.evaluate("vpnState(Date.now(),false,{adb:'127.0.0.1'},'demo','线路可用')")
    assert '127.0.0.1:17897' in p.locator('.sheet').inner_text()
    p.evaluate("vpnState(Date.now(),false,{},'demo');vpnState(0,false,{},'demo')")
    assert p.locator('[data-a=usb]').get_attribute('aria-checked')=='false'
    assert p.locator('[data-a=adb]').get_attribute('aria-checked')=='false'
    assert p.locator('[data-a=usbLink]').get_attribute('aria-checked')=='false'
    act('keepSharing','hot','usb','adb','usbLink')
    p.evaluate("vpnState(Date.now(),false,{},'demo');vpnState(0,false,{},'demo')")
    for key in ['usb','hot','adb','usbLink']:
        assert p.locator('[data-a='+key+']').get_attribute('aria-checked')=='true'
    assert '分钟' not in p.locator('.sheet').inner_text()
    act('usbLink','adb','usb','hot','keepSharing','close','close')
    act('nodes')
    assert p.evaluate('goBack()')
    p.locator('.sheet').wait_for(state='hidden')
    act('power','close')
    p.locator('.sheet').wait_for(state='hidden')
    act('settings','import','close','dark')
    assert p.locator('#flow-ios.night').count()
    act('light','close')
    assert not p.locator('#flow-ios.night').count()
    act('nodes','file','pick0')
    assert 'Local' in p.locator('[data-a=nodes]').inner_text()
    act('settings','import')
    p.locator('#url').fill('https://example.invalid/')
    act('add')
    p.locator('[data-a=accept]').wait_for()
    act('close')
    assert p.evaluate('names')==['Local']
    p.locator('#url').fill('https://example.invalid/')
    act('add','accept','test')
    p.wait_for_selector('.failed')
    assert [p.locator('.sheet .'+x).inner_text() for x in ['fast','fair','failed']]==['150 ms','151 ms','超时']
    assert '本地文件 · 1' in p.locator('.pageBody:not(.slideOut)').inner_text()
    assert '链接订阅 · 2' in p.locator('.pageBody:not(.slideOut)').inner_text()
    act('pick1')
    assert '151 ms' in p.locator('[data-a=nodes] .fair').inner_text()
    act('settings','policy','usePolicy')
    assert p.locator('[data-a=followGroups]').is_disabled()
    act('usePolicy','followGroups')
    assert p.evaluate('JSON.parse(saved).followGroups && JSON.parse(saved).usePolicy')
    act('followGroups','close','line','stack','stack_system')
    assert p.evaluate('JSON.parse(saved).stack==="system"')
    act('stack','stack_mips','auto','failover','v6','doh','multi')
    assert p.locator('[data-a=via0]').inner_text().find("Tokyo")>=0
    assert not p.locator('[data-a=via1]').count()
    assert not p.evaluate('JSON.parse(saved).multi')
    assert p.evaluate('goBack()')
    assert p.locator('[data-a=multi]').get_attribute('aria-checked')=='false'
    act('multi','via0')
    assert p.evaluate('JSON.parse(saved).multi && JSON.parse(saved).entry===0')
    act('entry','close','close','tools')
    p.evaluate("vpnState(Date.now(),false,{},'demo','线路可用',1,'验证通过','',60);traffic(2048,4096,123,234)")
    assert '4.0 KB' in p.locator('.pageBody:not(.slideOut)').inner_text()
    assert p.locator('[data-rate=up] b').text_content()=='123'
    assert p.locator('[data-rate=down] b').text_content()=='234'
    p.evaluate("vpnState(0,false,{},'demo')")
    assert p.locator('.connectionStats').is_hidden()
    act('close','apps','split','app1')
    assert p.locator('.appIcon').count()==2
    assert 'b.b' not in p.locator('[data-a=app1]').inner_text()
    act('close','close')
    assert p.evaluate("JSON.parse(saved).selected[0]")=='b.b'
    assert p.evaluate("JSON.parse(saved).node")==1
    saved=p.evaluate("saved")
    act('nodes')
    assert p.locator('[data-a=manage]').bounding_box()['x'] < p.locator('[data-a=test]').bounding_box()['x']
    act('manage')
    assert p.locator('[data-a=erase]').is_disabled()
    act('groupMark0')
    assert p.locator('.nodeTitle[aria-checked=true]').count()==2
    act('markAll')
    assert p.locator('.nodeTitle[aria-checked=true]').count()==3
    act('markAll','groupMark2','mark0','erase','cancelDelete')
    assert p.evaluate('names')==['Tokyo','Hong Kong','Local']
    assert p.locator('.nodeTitle[aria-checked=true]').count()==2
    act('manage','manage')
    assert p.locator('.nodeTitle[aria-checked=true]').count()==0
    act('mark2','mark0','erase')
    assert p.evaluate("goBack()")
    assert p.locator('[data-a=erase]').inner_text()=='删除 (2)'
    p.evaluate('window.rejectDelete=true')
    act('erase','confirmDelete')
    p.locator("[data-a=confirmDelete]").wait_for(state="hidden")
    assert p.locator('.nodeTitle[aria-checked=true]').count()==2
    p.evaluate('window.rejectDelete=false')
    act('erase','confirmDelete')
    p.locator("[data-a=confirmDelete]").wait_for(state="hidden")
    assert p.evaluate('names')==['Hong Kong']
    assert p.evaluate('!JSON.parse(saved).multi && JSON.parse(saved).node===0')
    assert 'Hong Kong' in p.locator('[data-a=nodes]').inner_text()
    assert '151 ms' in p.locator('[data-a=nodes] .fair').inner_text()
    act('mark0','erase','confirmDelete')
    p.locator('.sheet').wait_for(state='hidden')
    assert '添加订阅' in p.locator('[data-a=nodes]').inner_text()
    p.set_content(ui.replace('<body>','<body>'+mock.replace("saved='{}', names=[]","saved='"+saved+"',names=['Tokyo','Hong Kong']")))
    assert 'Hong Kong' in p.locator('[data-a=nodes]').inner_text()
    assert not errors,errors
    print('UI regression passed')
    browser.close()
