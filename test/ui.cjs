// Local Chromium integration test. Camera streams and Android bridge responses are simulated.
const fs=require('node:fs');
const assert=require('node:assert/strict');
const path=require('node:path');
const {chromium}=require('playwright');
const load=(name,enc='utf8')=>fs.readFileSync(path.join(__dirname,'../app/src/main/assets',name),enc);
const data=(name,mime)=>'data:'+mime+';base64,'+load(name,'base64');
const css=load('style.css')
 .replaceAll('400Regular.woff',data('400Regular.woff','font/woff'))
 .replaceAll('700Bold.woff',data('700Bold.woff','font/woff'))
 .replaceAll('dusk-portrait.webp',data('dusk-portrait.webp','image/webp'))
 .replaceAll('dusk.webp',data('dusk.webp','image/webp'));
const body=load('index.html').replace('./aperture.svg',data('aperture.svg','image/svg+xml'))
 .replace('<!--STYLE-->','<style>'+css+'</style>')
 .replace('<!--CODE-->',()=>'<script>'+load('media.js')+'\n'+load('movie.js')+'\n'+load('app.js')+'\n'+load('health.js')+'</script>');
(async()=>{
 const exec=process.env.CHROME_BIN;
 const browser=await chromium.launch({headless:true,...exec?{executablePath:exec}:{}});
 try{
  const p=await browser.newPage({viewport:{width:384,height:780},isMobile:true,hasTouch:true});
  const failures=[];p.on('pageerror',err=>{failures.push(err.message);console.error(err);});
  await p.route('**/*',route=>route.fulfill({contentType:'text/html',body}));
  await p.exposeFunction('decodeQR',encoded=>{
    const run=require('node:child_process').spawnSync('java',['-cp',process.env.QR_TEST_CP,'app.luma.pocket.QrTest','stdin'],{
      input:Buffer.from(encoded,'base64'),encoding:'utf8'
    });
    assert.equal(run.status,0,run.stderr);return run.stdout;
  });
  await p.addInitScript(()=>{
   const devices=[['normal','camera 0, facing back'],['working','camera 2, facing back'],['selfie','camera 1, facing front'],['extra','USB Camera'],['other','']].map(([deviceId,label])=>({deviceId,label,kind:'videoinput'}));
   window.trials=[];window.fail=['selfie','normal'];window.calls=[];window.denied=false;
   window.resultsQR=[];window.samples=[];window.hold=false;window.picked=false;
   window.shared=[];
   window.LumaPhone={
     deviceSummary(){return 'Test phone · Android 15';},
     exportReport(s){window.report=s;},
     share(key){window.shared.push(key);},
     cancelCapture(){window.cancelled=true;},
     async scanFrame(token,base64){
       samples.push(token);
       if(window.hold)return;
       const result=await window.decodeQR(base64);
       if(window.qrFrameRead(token,!!result))resultsQR.push(result);
     },
     pickQrImage(){window.picked=true;},
     requestCamera(){setTimeout(()=>window.phoneResult(!window.denied),20);},
     listCameras(n){setTimeout(()=>window.androidInputs(n,[
       {label:'Back 2',id:'c1:2',side:'environment',hint:'Android camera · 1.8 mm'},
       {label:'Back 0',id:'c1:0',side:'environment',hint:'Camera group · 2 lenses'},
       {label:'Back 3 via 0',id:'c1:0#3',side:'environment',hint:'Individual lens · 6.2 mm'},
       {label:'Front 1',id:'c1:1',side:'user',hint:'Android camera · 3.2 mm'}]),20);},
     openPhoto(k,v,scan){window.lastNativeScan=scan;window.calls.push([k,v]);}
   };
   window.micDenied=true;window.micStarts=0;
   window.LumaAudio={
     request(token){setTimeout(()=>window.micResult(token,!window.micDenied),20);},
     start(){window.micStarts++;this.time=performance.now();this.payload=null;return true;},
     stop(){
       // Mono 48 kHz AAC-LC silence in ADTS frames.
       const frame=String.fromCharCode(255,241,76,64,1,127,252,1,24,32,7);
       this.payload??=frame.repeat(Math.ceil((performance.now()-this.time)*48/1024));
       return this.payload.length;
     },
     read(){return btoa(this.payload);},clear(){this.payload=null;},settings(){}
   };
   window.LumaGallery={
      savedKey(){return 'key-'+this.size;},forgetKey(){},
      begin(m,n){this.mime=m;this.size=n;this.bytes=0;this.chunks=[];return true;},
      append(s){this.chunks.push(s);this.bytes+=atob(s).length;return true;},
      finish(){return this.bytes===this.size&&this.bytes>100;},abort(){}
   };
   if(location.search==='?request'){
     window.LumaCapture={...LumaGallery,finish(){
        if(this.bytes!==this.size||this.mime!=='image/jpeg')return false;
        window.reviewed=this.size;return true;
     }};
     delete window.LumaGallery;
   }
   window.ImageCapture=class {
     constructor(t){this.t=t;}
     async takePhoto(){
       if(window.previewOnlyTest)throw Error('Still capture failed');
       return new Promise(resolve=>this.t.canvas.toBlob(resolve,'image/jpeg'));
     }
   };
   const media=navigator.mediaDevices;
   media.enumerateDevices=async()=>devices;
   media.getUserMedia=async({video})=>{
     const id=video.deviceId?.exact||(video.facingMode?.exact==='user'?'selfie':'normal');
     trials.push(id);
     if(fail.includes(id))throw new DOMException('Camera failed','NotReadableError');
     const c=document.createElement('canvas');c.width=640;c.height=480;
     const ctx=c.getContext('2d');
     const stream=c.captureStream(25),t=stream.getVideoTracks()[0];
     const draw=()=>{ctx.fillStyle='#455067';ctx.fillRect(0,0,c.width,c.height);
       ctx.fillStyle='#ffffff';ctx.font='bold 33px sans-serif';ctx.fillText(id+' · '+Date.now(),80,200);
       if(window.dark){ctx.fillStyle='#000';ctx.fillRect(0,0,640,480);}
       if(window.code?.complete){ctx.drawImage(window.code,204,124,232,232);}
       if(t.readyState==='live')requestAnimationFrame(draw);};draw();
     t.canvas=c;
     Object.defineProperty(t,'label',{value:devices.find(d=>d.deviceId===id)?.label||''});
     t.getSettings=()=>({deviceId:id,facingMode:id==='selfie'?'user':id==='working'||id==='normal'?'environment':''});
     return stream;
   };
  });
  const tap=s=>p.locator(s).click({timeout:4500});
  const shot=async k=>{if(process.env.SHOTS){await p.screenshot({path:path.join(process.env.SHOTS,k+'.png')});}};
  const active=async k=>p.waitForFunction(id=>document.querySelector('main').dataset.state==='live'&&document.querySelector('video').srcObject.getVideoTracks()[0].getSettings().deviceId===id,k,{timeout:6000});
  const prefs=()=>p.evaluate(()=>JSON.parse(localStorage.getItem('luma-preferences-v1')));
  await p.goto('https://appassets.androidplatform.net/');
  await p.evaluate(()=>document.fonts.ready);await shot('idle');
  await tap('#helpBtn');await shot('healthHome');
  assert.deepEqual(await p.evaluate(()=>trials),[]);
  await tap('#testNow');await p.waitForSelector('#exportHealth',{timeout:10000});
  await shot('healthResults');
  for(const [width,height] of [[320,568],[780,360]]){
    await p.setViewportSize({width,height});
    assert.ok(await p.evaluate(()=>document.querySelector('dialog').scrollWidth<=document.querySelector('dialog').clientWidth+1));
    await shot('health'+width);
  }
  await p.setViewportSize({width:384,height:780});
  assert.equal(await p.locator('#healthTitle').textContent(),'1 of 2 usable');
  assert.deepEqual(await p.evaluate(()=>trials),['normal','working']);
  assert.equal(await p.evaluate(()=>document.querySelector('#testFeed').srcObject),null);
  assert.equal(await p.evaluate(()=>shots.length),0);
  await tap('#exportHealth');
  const report=await p.evaluate(()=>window.report);
  assert.match(report,/Camera 2 · Back — Working/);
  assert.doesNotMatch(report,/working|normal|base64|c1:|selfie/);
  await tap('[data-test="0"]');await p.waitForSelector('#exportHealth');
  assert.deepEqual(await p.evaluate(()=>coolingInputs()),['normal']);
  await p.evaluate(()=>{window.fail=[];window.dark=true;});
  await tap('[data-test="0"]');await p.waitForSelector('#exportHealth');
  assert.match(await p.locator('#healthRows').textContent(),/Very dark/);
  await p.evaluate(()=>window.dark=false);await tap('[data-test="0"]');await p.waitForSelector('#exportHealth');
  assert.deepEqual(await p.evaluate(()=>coolingInputs()),[]);
  await p.evaluate(()=>window.previewOnlyTest=true);
  await tap('[data-test="1"]');await p.waitForSelector('#exportHealth');
  assert.match(await p.locator('#healthRows').textContent(),/Preview only/);
  assert.equal(await p.locator('#healthTitle').textContent(),'2 of 2 usable');
  await tap('#healthAll');await tap('#testNow');
  await p.waitForFunction(()=>window.trials.includes('selfie'));
  await tap('#testNow');
  assert.equal(await p.evaluate(()=>document.querySelector('#testFeed').srcObject),null);
  await tap('#resetHealth');await tap('#closeBtn');
  assert.equal((await prefs()).lastRear,undefined);
  await tap('#prefs');await tap('#healthRow');await tap('#testNow');
  await p.waitForFunction(()=>!!document.querySelector('#testFeed').srcObject);
  await tap('#closeBtn');
  assert.equal(await p.evaluate(()=>healthSession),null);
  await p.evaluate(()=>localStorage.clear());await p.reload();
  await p.evaluate(()=>window.fail=[]);
  await tap('#enable');await active('working');await tap('#quickPin');
  await p.evaluate(()=>document.querySelector('#feed').srcObject.getVideoTracks()[0].onended());
  await active('normal');
  assert.equal((await prefs()).preferred,'working');
  assert.deepEqual(await p.evaluate(()=>trials),['working','normal']);
  await p.evaluate(()=>localStorage.clear());await p.reload();
  console.log('PASS: interrupted automatic preview recovered on a different rear input without changing the bookmark.');
  console.log('PASS: rear scope, camera checks, dark input, cooldown, retest, report privacy and cancellation.');
  await tap('#source');await p.waitForSelector('[data-input="4"]');await shot('menu');
  assert.deepEqual(await p.evaluate(()=>trials),[]);
  await tap('#scan');await active('working');await tap('#source');await tap('#pinNow');
  assert.equal((await prefs()).preferred,'working');await shot('liveMenu');
  await tap('[data-input="2"]');await active('working');
  assert.deepEqual(await p.evaluate(()=>trials),['working','selfie','working']);
  await tap('#shutter');await tap('#save');
  await p.waitForFunction(()=>document.querySelector('#save span').textContent==='Saved',null,{timeout:7000});
  assert.equal(await p.evaluate(()=>LumaGallery.mime),'image/jpeg');
  await tap('#share');
  assert.ok(await p.evaluate(()=>shared[0]===LumaGallery.savedKey()));
  await tap('#closeBtn');await tap('#shutter');await p.waitForSelector('#share');await p.waitForTimeout(300);await shot('share');
  await p.evaluate(()=>{const f=LumaGallery.begin;LumaGallery.begin=()=>false;window.restoreBegin=()=>LumaGallery.begin=f;});
  await tap('#share');assert.equal(await p.evaluate(()=>shared.length),1);
  await p.evaluate(()=>restoreBegin());await tap('#share');
  await p.waitForFunction(()=>shared.length===2);
  assert.ok(await p.evaluate(()=>shared[1]===LumaGallery.savedKey()));
  await tap('#closeBtn');await tap('#switchBtn');await shot('savedMenu');
  assert.match(await p.locator('[data-input="1"]').textContent(),/Photo saved/);
  await tap('#nativePath');await p.waitForSelector('[data-input="3"]');await shot('android');
  await tap('[data-input="2"]');
  assert.deepEqual(await p.evaluate(()=>calls),[['c1:0#3','']]);
  await p.evaluate(()=>androidPreference('c1:0#3','Back 3 via 0'));
  await p.reload();await tap('#enable');
  assert.deepEqual(await p.evaluate(()=>calls),[['c1:0#3','c1:0#3']]);
  await p.evaluate(()=>androidPreference('',''));
  await tap('#enable');await active('working');
  await p.evaluate(()=>window.fail=[]);await tap('#source');await tap('[data-key="user"]');
  await active('selfie');await tap('#source');await tap('#pinNow');await tap('#closeBtn');
  await p.reload();await p.evaluate(()=>window.fail=[]);await tap('#enable');await active('selfie');
  assert.deepEqual(await p.evaluate(()=>trials),['selfie']);
  await tap('#switchBtn');await tap('#scan');await active('working');
  await tap('[data-mode="video"]');
  await tap('#sound');await p.waitForSelector('#enableSound');await tap('#enableSound');
  await tap('#shutter');await p.waitForSelector('#micSettings');
  assert.equal(await p.evaluate(()=>micStarts),0);
  await tap('#silent');await p.waitForTimeout(1550);await tap('#shutter');
  await p.waitForSelector('#save');await tap('#save');
  await p.waitForFunction(()=>document.querySelector('#save span').textContent==='Saved');
  const savedVideo=async name=>{
    const parts=await p.evaluate(()=>LumaGallery.chunks);
    const clip=Buffer.concat(parts.map(c=>Buffer.from(c,'base64')));
    assert.ok(clip.includes(Buffer.from('moov'))&&!clip.includes(Buffer.from('moof')));
    assert.equal(clip.includes(Buffer.from('mp4a')),name==='sound');
    if(process.env.SHOTS)fs.writeFileSync(path.join(process.env.SHOTS,name+'.mp4'),clip);
  };
  await savedVideo('silent');
  await tap('#closeBtn');await p.evaluate(()=>window.micDenied=false);
  await tap('#shutter');await p.waitForSelector('#clock');await p.waitForTimeout(6500);await tap('#shutter');
  await p.waitForSelector('#save',{timeout:5000});await tap('#save');
  await p.waitForFunction(()=>document.querySelector('#save span').textContent==='Saved',null,{timeout:5000});
  assert.equal(await p.evaluate(()=>LumaGallery.mime),'video/mp4');
  assert.equal(await p.evaluate(()=>micStarts),1);
  await savedVideo('sound');
  await p.waitForFunction(()=>document.querySelector('#review').duration>6);
  await tap('#share');assert.equal(await p.evaluate(()=>shared.at(-1)),await p.evaluate(()=>LumaGallery.savedKey()));
  console.log('PASS: microphone denial, one-time silent capture, audio retry, indexed MP4 over six seconds and sharing.');
  await tap('#closeBtn');await tap('#powerBtn');
  await p.evaluate(()=>window.denied=true);await tap('#enable');await p.waitForSelector('main[data-state="error"]');
  await shot('denied');await tap('#recover');await p.waitForSelector('.helpPanel');
  assert.equal(await p.evaluate(()=>handlePhoneBack()),'handled');
  assert.equal(await p.evaluate(()=>handlePhoneBack()),'handled');
  await p.waitForSelector('main[data-state="idle"]');await tap('#source');await tap('#nativePath');await p.waitForSelector('#access');
  await p.evaluate(()=>window.denied=false);await tap('#access');await p.waitForSelector('[data-input="0"]');
  await tap('#includeAll');await tap('#scan');assert.equal(await p.evaluate(()=>calls.at(-1)[0]),'@all');
  await p.reload();
  for(const [width,height] of [[320,568],[360,640],[780,360],[412,882]]){
    await p.setViewportSize({width,height});await shot('home'+width);
    await tap('#source');await p.waitForSelector('[data-input="3"]');await shot('menu'+width);
    assert.ok(await p.evaluate(()=>document.body.scrollWidth<=window.innerWidth && document.querySelector('dialog').scrollWidth<=document.querySelector('dialog').clientWidth+1));
    await tap('#closeBtn');
  }
  await p.setViewportSize({width:360,height:710});
  await p.evaluate(()=>window.fail=['working','normal']);
  await tap('#source');await tap('#scan');await p.waitForSelector('main[data-state="error"]');
  assert.ok(!(await p.evaluate(()=>trials)).includes('selfie'));
  await shot('scanFailed');await tap('#enable');await p.waitForSelector('#nativePath[aria-pressed="true"]');
  await p.waitForSelector('[data-input="2"]');await tap('#scan');assert.equal(await p.evaluate(()=>calls.at(-1)[0]),'@rear');
  await tap('#source');await tap('#includeAll');await tap('#scan');await active('selfie');
  await p.evaluate(()=>localStorage.clear());await p.reload();
  await p.setViewportSize({width:384,height:780});
  const qrMode='[data-mode="qr"]';
  await tap(qrMode);await active('working');
  await p.waitForFunction(()=>window.samples.length>0);
  assert.deepEqual(await p.evaluate(()=>trials),['working']);
  await tap('#shutter');const n=await p.evaluate(()=>samples.length);
  await p.waitForTimeout(450);assert.equal(await p.evaluate(()=>samples.length),n);
  assert.equal(await p.evaluate(()=>qrFrameRead(samples.at(-1),true)),false);
  const sample='data:image/png;base64,'+fs.readFileSync(path.join(__dirname,'fixtures','plain.png'),'base64');
  await p.evaluate(async src=>{
    window.code=new Image();code.src=src;await code.decode();
  },sample);
  await p.waitForTimeout(150);
  await tap('#shutter');
  await p.waitForFunction(()=>window.resultsQR.length>0,null,{timeout:12000});
  assert.equal(await p.evaluate(()=>resultsQR[0]),'Luma QR test 2048');
  assert.ok(await p.locator('#qrHint').textContent().then(t=>t.includes('again')));
  await shot('qrSuccess');
  await p.evaluate(()=>{window.hold=true;window.qrResume();});
  await p.waitForTimeout(410);await shot('qrLive');
  for(const [width,height] of [[320,568],[376,653],[393,830],[568,320],[780,360],[412,882]]){
    await p.setViewportSize({width,height});await p.waitForTimeout(180);await shot('qr'+width);
    assert.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth &&
      document.querySelector('#shutter').getBoundingClientRect().bottom<=window.innerHeight &&
      document.querySelector('#torch').getBoundingClientRect().width>=44));
  }
  await p.setViewportSize({width:384,height:780});
  await tap('[data-mode="photo"]');
  assert.equal(await p.evaluate(()=>qrFrameRead(samples.at(-1),true)),false);
  assert.ok(!await p.locator('#qrGuide').isVisible());
  await tap(qrMode);await tap('#imageQR');
  assert.equal(await p.evaluate(()=>window.picked),true);
  assert.equal(await p.locator('main').getAttribute('data-state'),'idle');
  await p.evaluate(()=>window.androidPreference('c1:2','Back 2'));
  await tap(qrMode);assert.equal(await p.evaluate(()=>window.lastNativeScan),true);
  await p.evaluate(()=>window.androidPreference('',''));
  await tap('[data-mode="photo"]');await tap('#enable');await active('working');
  await tap(qrMode);assert.deepEqual(await p.evaluate(()=>trials),['working','working']);
  await tap('#source');const last=await p.evaluate(()=>samples.length);
  await p.waitForTimeout(450);assert.equal(await p.evaluate(()=>samples.length),last);
  await tap('#closeBtn');await tap('#powerBtn');await shot('qrIdle');
  console.log('PASS: the camera canvas sent a JPEG to the real JVM decoder, found the test text, paused, resumed, ignored stale frames and supported image selection.');
  await p.evaluate(()=>localStorage.clear());
  await p.reload();
  assert.equal(await p.locator('#shutter').isVisible(),false);
  await tap('#recover');await active('working');
  assert.deepEqual(await p.evaluate(()=>trials),['working']);
  await tap('#quickPin');assert.equal((await prefs()).preferred,'working');
  await tap('#gridBtn');assert.equal(await p.locator('#guides').isVisible(),true);
  await tap('#delay');await tap('[data-time="5"]');await tap('#shutter');
  assert.ok(await p.locator('#count').isVisible());
  await tap('#shutter');assert.ok(!await p.locator('#count').isVisible());
  await tap('#delay');await tap('[data-time="0"]');
  const swipe=(selector,delta)=>p.locator(selector).evaluate((el,dx)=>{
    const finger=x=>new Touch({identifier:1,target:el,clientX:x,clientY:140});
    el.dispatchEvent(new TouchEvent('touchstart',{touches:[finger(160)],bubbles:true}));
    el.dispatchEvent(new TouchEvent('touchend',{changedTouches:[finger(160+dx)],bubbles:true}));
  },delta);
  await swipe('#stage',-100);
  assert.equal(await p.locator('[data-mode="video"]').getAttribute('aria-pressed'),'true');
  await swipe('#stage',100);
  assert.equal(await p.locator('[data-mode="photo"]').getAttribute('aria-pressed'),'true');
  await tap('#prefs');await tap('#helpRow');await tap('#backBtn');await tap('#closeBtn');
  await tap('#shutter');await p.waitForSelector('#save');await tap('#closeBtn');
  await tap('#shutter');await p.waitForSelector('#saveAll');await shot('gallery');
  assert.equal(await p.locator('#saveAll').textContent(),'Save all (2)');
  await swipe('#review',-100);
  assert.equal(await p.locator('[data-shot="1"]').getAttribute('aria-pressed'),'true');
  await tap('[data-shot="0"]');await tap('#inspect');await tap('#zoomReview');
  assert.ok(await p.locator('.magnified').isVisible());await tap('#backBtn');
  await p.evaluate(()=>{
    window.writes=0;
    const finish=LumaGallery.finish;
    LumaGallery.finish=function(){return ++window.writes!==2&&finish.call(this);};
  });
  await tap('#saveAll');
  await p.waitForFunction(()=>document.querySelector('#reminder').textContent.includes('Save stopped'));
  assert.equal(await p.locator('#unsaved').textContent(),'1');
  assert.equal(await p.locator('.pending').count(),1);
  await tap('#saveAll');
  await p.waitForFunction(()=>window.writes===3&&document.querySelector('#unsaved').hidden);
  assert.equal(await p.locator('#saveAll').isVisible(),false);
  await tap('#closeBtn');
  await p.evaluate(()=>{
    window.LumaPhotos={...LumaGallery,begin(){this.chunks=[];this.bytes=0;return true;},process(style){window.lastLook=style;return true;},
      size(){return this.bytes;},read(){return this.chunks.shift();},abort(){}};
    const cam=document.querySelector('video').srcObject.getVideoTracks()[0];
    const old=cam.getSettings;
    cam.getSettings=()=>({...old(),exposureCompensation:window.ev||0});
    cam.getCapabilities=()=>({exposureCompensation:{min:-2,max:2,step:.5}});
    cam.getConstraints=()=>({});
    cam.applyConstraints=async c=>{window.ev=c.advanced[0].exposureCompensation;};
  });
  await tap('#prefs');await p.selectOption('#photoStyle','2');await tap('[data-option="keepOriginal"]');
  await p.locator('#evLevel').fill('0.5');await p.waitForFunction(()=>window.ev===0.5);
  await shot('styles');await tap('#closeBtn');
  assert.equal((await prefs()).look,'Enhanced');
  await tap('#shutter');await p.waitForSelector('#save');
  assert.equal(await p.evaluate(()=>window.lastLook),2);
  assert.match(await p.locator('#stats').textContent(),/Enhanced/);
  assert.equal(await p.locator('#save span').textContent(),'Save both');
  await tap('#save');await p.waitForFunction(()=>document.querySelector('#unsaved').hidden);
  await tap('[data-shot="1"]');assert.match(await p.locator('#stats').textContent(),/Original/);
  await tap('#closeBtn');await p.evaluate(()=>window.LumaPhotos.process=()=>false);
  await tap('#shutter');await p.waitForSelector('#save');
  assert.match(await p.locator('#stats').textContent(),/Original/);
  assert.match(await p.locator('.warning').textContent(),/Enhancement unavailable/);
  await tap('#save');await p.waitForFunction(()=>document.querySelector('#unsaved').hidden);
  console.log('PASS: style persistence, live exposure, paired saves and fallback with simulated bridge.');
  await tap('#closeBtn');await tap('#powerBtn');
  assert.equal(await p.locator('#title').textContent(),'Saved camera');
  assert.equal(await p.locator('#guides').isVisible(),false);
  assert.equal(await p.evaluate(()=>handlePhoneBack()),'leave');
  console.log('PASS: one-tap rear camera search, bookmark, swipe modes, nested panels, gallery review and retry after a partial save.');
  await p.evaluate(()=>localStorage.clear());
  await p.goto('https://appassets.androidplatform.net/?request');
  assert.equal(await p.locator('[data-mode]:visible').count(),0);
  await shot('request');await tap('#enable');await active('working');
  await swipe('#stage',-100);
  assert.equal(await p.locator('[data-mode="photo"]').getAttribute('aria-pressed'),'true');
  assert.equal(await p.evaluate(()=>window.reviewed),undefined);
  await tap('#shutter');await p.waitForFunction(()=>window.reviewed>100);
  assert.equal(await p.locator('#save').count(),0);
  await tap('#gallery');assert.ok(await p.evaluate(()=>window.cancelled));
  console.log('PASS: share saved, save and share, failed save, request-only JPEG review, cancel.');
  assert.deepEqual(failures,[]);console.log('PASS: simulated picker, scan, failed switch recovery, gallery photo + video, native routing, saved choices, permissions and layouts.');
 }finally{await browser.close();}
})().catch(err=>{console.error(err);process.exitCode=1;});
