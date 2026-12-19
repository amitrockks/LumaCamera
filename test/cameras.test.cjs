
const {test}=require('node:test');
const assert=require('node:assert/strict');
const vm=require('node:vm');
const fs=require('node:fs');
const path=require('node:path');
const assets=path.join(__dirname,'../app/src/main/assets');
const source=fs.readFileSync(path.join(assets,'media.js'),'utf8');
const script=fs.readFileSync(path.join(assets,'app.js'),'utf8');
const devices=[
  ['selfie','camera 1, facing front'],['normal','camera 0, facing back'],['working','camera 2, facing back']
].map(([deviceId,label])=>({deviceId,label,kind:'videoinput'}));
function fixture({hidden=false,custom=devices,skip=[],blocked=false,unexpectedFront=false,noFrame=false}={}){
  const tries=[],streams=[];
  const mediaDevices={
    enumerateDevices:async()=>hidden && !tries.length?[]:custom,
    getUserMedia:async({video,audio})=>{
      assert.equal(audio,false);
      const id=video.deviceId?.exact||(video.facingMode?.exact==='user'?'selfie':'normal');
      if(!video.deviceId && video!==true)assert.ok(['user','environment'].includes(video.facingMode.exact));
      tries.push(id);
      if(blocked)throw new DOMException('denied','NotAllowedError');
      if(skip.includes(id))throw new DOMException('failed','NotReadableError');
      const t={label:custom.find(d=>d.deviceId===id)?.label,readyState:'live',muted:false,
        getSettings:()=>({deviceId:id,facingMode:unexpectedFront||id==='selfie'?'user':id==='normal'||id==='working'?'environment':undefined}),
        stop(){this.readyState='ended';}};
      streams.push(t);
      return {getVideoTracks:()=>[t],getTracks:()=>[t]};
    }
  };
  const env={window:{isSecureContext:true},document:{},navigator:{mediaDevices},DOMException,AbortController,setTimeout,clearTimeout};
  const kit=vm.runInNewContext(source+'\nCameraKit',env);
  const el={videoWidth:noFrame?0:640,videoHeight:480,readyState:4,play:async()=>{}};
  const ctrl=new AbortController();
  const start=(props={})=>kit.connect({key:'preferred2',el,signal:ctrl.signal,...props});
  return {el,tries,streams,start,kit,env};
}
test('matches exact back camera 2, not front, 20, or a device-list index',async()=>{
  const f=fixture();
  assert.ok(f.kit.preferred('camera 2, facing back'));
  assert.ok(!f.kit.preferred('camera 2, facing front'));
  assert.ok(!f.kit.preferred('camera 20, facing back'));
  assert.equal((await f.start()).id,'working');
  assert.deepEqual(f.tries,['working']);
});
test('switches to correct lens once WebView reveals device names',async()=>{
  const f=fixture({hidden:true});
  assert.equal((await f.start()).id,'working');
  assert.deepEqual(f.tries,['normal','working']);
  assert.equal(f.streams[0].readyState,'ended');
});
test('unreadable initial default recovers after names are revealed',async()=>{
  const f=fixture({hidden:true,skip:['normal']});
  assert.equal((await f.start()).id,'working');
});
test('explicit scan does not request a selfie stream when both rear cameras fail',async()=>{
  const f=fixture({skip:['normal','working']});
  await assert.rejects(f.start({scan:true}),{name:'NotReadableError'});
  assert.ok(!f.tries.includes('selfie'));
});
test('if WebView sends a front stream, release it',async()=>{
  const f=fixture({unexpectedFront:true});
  await assert.rejects(f.start(),{name:'WrongCamera'});
  assert.ok(f.streams.every(s=>s.readyState==='ended'));
});
test('denied permission stops retries',async()=>{
  const f=fixture({blocked:true});
  await assert.rejects(f.start(),{name:'NotAllowedError'});
  assert.equal(f.tries.length,1);
});
test('missing saved id falls back to preferred label',async()=>{
  const f=fixture();
  assert.equal((await f.start({key:'obsolete'})).id,'working');
});
test('stalled input is released',async()=>{
  const f=fixture({noFrame:true});
  await assert.rejects(f.start({key:'working'}),{name:'NoFrame'});
  assert.equal(f.streams[0].readyState,'ended');
});
test('session save sends a non-aligned binary clip over the bridge in ordered, bounded base64 chunks',async()=>{
  const expected=require('node:crypto').randomBytes(1024*1024+109);
  const s={blob:new Blob([expected],{type:'video/mp4'}),video:true,downloaded:false};
  const parts=[];
  class Reader{
    async readAsDataURL(b){this.result='data:;base64,'+Buffer.from(await b.arrayBuffer()).toString('base64');this.onload();}
  }
  const LumaGallery={
    begin:(type,n)=>type==='video/mp4'&&n===expected.length,
    append:chunk=>{parts.push(Buffer.from(chunk,'base64'));return chunk.length<=300000;},
    finish:()=>true,savedKey:()=>'first',abort:()=>assert.fail('abort')
  };
  const save=script.slice(script.indexOf('async function transfer('),script.indexOf('function setThumb('))+
    script.slice(script.indexOf('async function saveBatch('),script.indexOf('function inspect('));
  const ctx={FileReader:Reader,LumaGallery,savedPhotos:new Set()};
  vm.runInNewContext(save,ctx);
  await ctx.saveBatch([s],()=>{});
  assert.ok(s.downloaded);
  assert.equal(s.key,'first');
  assert.deepEqual(Buffer.concat(parts),expected);
});
test('a partial batch save can be retried without duplicating a saved photo',async()=>{
  const batch=['image/jpeg','video/webm;codecs=vp8','image/png'].map((type,i)=>({
    blob:new Blob([String(i)],{type}),input:'camera'+i,video:i===1,downloaded:false
  }));
  const calls=[];
  const ctx={
    async transfer(blob,type){calls.push([await blob.text(),type]);if(calls.length===2)throw Error('No space');},
    LumaGallery:{savedKey:()=>'id'+calls.length},savedPhotos:new Set()
  };
  vm.runInNewContext(script.slice(script.indexOf('async function saveBatch('),script.indexOf('function inspect(')),ctx);
  await assert.rejects(ctx.saveBatch(batch,()=>{}),/No space/);
  assert.deepEqual(batch.map(s=>s.downloaded),[true,false,false]);
  await ctx.saveBatch(batch,()=>{});
  assert.deepEqual(calls,[['0','image/jpeg'],['1','video/webm'],['1','video/webm'],['2','image/png']]);
  assert.deepEqual(batch.map(s=>s.key),['id1','id3','id4']);
  assert.deepEqual([...ctx.savedPhotos],['camera0','camera2']);
});
test('local HTML and JS can be combined as a single WebView document',()=>{
  const html=fs.readFileSync(path.join(assets,'index.html'),'utf8');
  assert.equal(html.match(/<!--CODE-->/g)?.length,1);
  assert.equal(html.match(/<!--STYLE-->/g)?.length,1);
  assert.ok(!(source+script).includes('</script>'));
  new vm.Script(source+'\n'+script);
});

test('picker retains external, front and unnamed video inputs in addition to rear ones',async()=>{
  const f=fixture({custom:devices.concat([
    {kind:'videoinput',deviceId:'usb-id',label:'USB webcam'},
    {kind:'videoinput',deviceId:'blank',label:''},
    {kind:'videoinput',deviceId:'blank',label:''},
    {kind:'videoinput',deviceId:'',label:''},
    {kind:'audioinput',deviceId:'mic',label:'Microphone'}
  ])});
  const list=await f.kit.list();
  assert.deepEqual(Array.from(list,x=>x.side),['user','environment','environment','external','']);
  assert.equal((await f.start({key:'blank',manual:true})).id,'blank');
  assert.equal((await f.start({key:'usb-id',manual:true})).id,'usb-id');
  assert.deepEqual(f.tries,['blank','usb-id']);
});
test('front is available by exact selection, facing shortcut and saved preference',async()=>{
  const f=fixture();
  assert.equal((await f.start({key:'selfie',manual:true})).id,'selfie');
  assert.equal((await f.start({key:'user',manual:true})).id,'selfie');
  assert.equal((await f.start({key:'selfie'})).id,'selfie');
  assert.deepEqual(f.tries,['selfie','selfie','selfie']);
});
test('broad search tries the back cameras before opening the front',async()=>{
  const f=fixture({skip:['normal','working']});
  assert.equal((await f.start({scan:true,allInputs:true})).id,'selfie');
  assert.equal(f.tries[0],'working');
  assert.ok(f.tries.indexOf('normal')<f.tries.indexOf('selfie'));
});
test('a remembered front input never overrides a rear-only search',async()=>{
  const f=fixture();
  assert.equal((await f.start({key:'selfie',scan:true})).id,'working');
  assert.deepEqual(f.tries,['working']);
});
test('failed manual choice never silently substitutes a different device',async()=>{
  const f=fixture({skip:['missing']});
  await assert.rejects(f.start({key:'missing',manual:true}),{name:'NotReadableError'});
  assert.deepEqual(f.tries,['missing']);
});
test('a single exact label resolves a saved choice after the browser changes its ID',async()=>{
  const f=fixture();
  assert.equal((await f.start({key:'old',savedLabel:'camera 1, facing front'})).id,'selfie');
  assert.deepEqual(f.tries,['selfie']);
});
test('device IDs can even match an app shortcut',async()=>{
  const f=fixture({custom:[{kind:'videoinput',deviceId:'user',label:'USB input'}]});
  const [c]=await f.kit.list();
  assert.deepEqual(f.kit.constraints(c.id).video.deviceId.exact,'user');
  assert.equal((await f.start({key:c.id,manual:true})).id,c.id);
});
test('late reply after cancellation releases the camera and never starts another request',async()=>{
  const f=fixture();
  let late,stopped=false;
  f.env.navigator.mediaDevices.getUserMedia=()=>new Promise(resolve=>late=resolve);
  const ctrl=new AbortController();
  const p=f.start({scan:true,signal:ctrl.signal});
  await new Promise(r=>setImmediate(r));
  ctrl.abort();
  await assert.rejects(p,{name:'Cancelled'});
  late({getTracks:()=>[{stop(){stopped=true;}}]});
  await new Promise(r=>setImmediate(r));
  assert.ok(stopped);
});
test('a timed-out camera does not end the whole search', async()=>{
  const f=fixture();
  const real=f.env.navigator.mediaDevices.getUserMedia;
  let late,stopped=false;
  f.env.setTimeout=(fn,ms)=>setTimeout(fn,ms===8500?3:ms);
  f.env.navigator.mediaDevices.getUserMedia=opts=>opts.video.deviceId?.exact==='working'
    ?new Promise(r=>late=r):real(opts);
  assert.equal((await f.start({scan:true})).id,'normal');
  late({getTracks:()=>[{stop(){stopped=true;}}]});
  await new Promise(r=>setImmediate(r));
  assert.ok(stopped);
  assert.equal(f.el.srcObject.getVideoTracks()[0].readyState,'live');
});
test('an obsolete remembered device with initially hidden names is retried by exact label',async()=>{
  const f=fixture({hidden:true,skip:['obsolete']});
  const r=await f.start({key:'obsolete',savedLabel:'camera 1, facing front'});
  assert.equal(r.id,'selfie');assert.deepEqual(f.tries,['obsolete','selfie']);
});

test('automatic recovery skips a cooling lens and manual retest can open it',async()=>{
  const f=fixture();
  assert.equal((await f.start({key:'working',avoid:['working']})).id,'normal');
  assert.deepEqual(f.tries,['normal']);
  assert.equal((await f.start({key:'working',manual:true,avoid:['working']})).id,'working');
});
test('a stalled preview is released before trying the next rear camera',async()=>{
  const f=fixture();
  const result=await f.start({scan:true,validate:t=>{
    if(t.getSettings().deviceId==='working')throw new DOMException('Stalled','NoFrame');
  }});
  assert.equal(result.id,'normal');
  assert.equal(f.streams[0].readyState,'ended');
});

function diagnosticFixture(){
  const src=fs.readFileSync(path.join(assets,'health.js'),'utf8');
  let now=1;
  const context={settings:{},names:{},requested:false,savePrefs(){},cameraName:s=>s,
    window:{addEventListener(){}},Date:{now:()=>now}};
  vm.runInNewContext(src,context);
  return {context,advance:ms=>{now+=ms;}};
}
test('camera checks distinguish dark scenes, still images and stalled streams',()=>{
  const {frameVerdict}=diagnosticFixture().context;
  assert.equal(frameVerdict(2,false,true),'Very dark');
  assert.equal(frameVerdict(120,false,true),'Still image');
  assert.equal(frameVerdict(120,false,false),'Stalled');
  assert.equal(frameVerdict(120,true,true),'Working');
});
test('two failures temporarily defer a camera and success clears its history',()=>{
  const {context:c,advance}=diagnosticFixture();
  c.recordCheck('cam',false);
  assert.equal(c.coolingInputs().length,0);
  c.recordCheck('cam',false);
  assert.equal(c.coolingInputs()[0],'cam');
  advance(600001);
  assert.equal(c.coolingInputs().length,0);
  c.recordCheck('cam',false);c.recordCheck('cam',false);c.recordCheck('cam',true);
  assert.equal(c.coolingInputs().length,0);
});
test('export keeps capability facts while dropping opaque IDs and custom names',()=>{
  const c=diagnosticFixture().context;
  const output=c.healthReport([{label:'SECRET webcam',id:'SECRET-id',side:'external',state:'Working'}],
    [{label:'SECRET device',id:'SECRET-key',specs:'Sensor 90°'}],'Today','Test phone');
  assert.match(output,/Sensor 90°/);
  assert.doesNotMatch(output,/SECRET/);
});
