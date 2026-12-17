
'use strict';
const $=id=>document.getElementById(id);
const all=query=>Array.from(document.querySelectorAll(query));
const icon=id=>`<svg aria-hidden="true"><use href="#${id}"/></svg>`;
const txt=s=>String(s).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
const pressed=(el,v)=>el.setAttribute('aria-pressed',String(v));
const setIcon=(id,name)=>$(id).querySelector('use').setAttribute('href','#'+name);
const label=(el,s)=>{el.title=s;el.setAttribute('aria-label',s);};
const feed=$('feed'),stage=$('stage'),panel=$('panel'),content=$('content');
const modes=all('[data-mode]'),factors=all('[data-factor]');
const kit=CameraKit;
const requested=!!window.LumaCapture;
if(requested){
  modes.forEach(el=>el.hidden=el.dataset.mode!=='photo');
  $('gallery').innerHTML=icon('x');
  label($('gallery'),'Cancel request');
  $('gallery').removeAttribute('aria-haspopup');
}
let current='preferred2', devices=[], results=new Map(), track=null, pending, micRequest;
let state='idle',mode='photo',timer=0,torch=false,zoom=1,digital=1,changingZoom=false;
let countdown,clock,recorder,starting=false,busy=false,stopping=false,toastTimer;
let fault='',offerAndroid=false,settings={grid:false,review:true,sound:false,previewOnly:false,quality:'auto'};
const shots=[], maxBytes=160*1024*1024;
const spaceLeft=()=>maxBytes-shots.reduce((n,s)=>n+s.blob.size,0);
const names={preferred2:'Camera 2 · Back',environment:'Default back',user:'Default front',default:'System camera'};
const savedPhotos=new Set();
const firstChoice=()=>settings.nativePreferred?'@android':settings.preferred||'preferred2';
function cameraName(label){
  const simple=/^camera\s*#?\s*(\d+)\s*,?\s*(?:facing\s+)?(front|back|rear)$/i.exec(label||'');
  return simple?'Camera '+simple[1]+' · '+(simple[2].toLowerCase()==='front'?'Front':'Back'):label;
}
function activeDevice(){
  if(!track)return null;
  const raw=track.getSettings().deviceId;
  if(raw)return kit.deviceKey(raw);
  return devices.some(d=>d.id===current)?current:null;
}
function titleFor(id){
  if(id==='@android' && mode==='video')return names.preferred2;
  if(id==='@android')return (settings.nativePreferred?.label||'Camera')+' · Android';
  const i=devices.findIndex(d=>d.id===id);
  return names[id] || (i>=0?cameraName(devices[i].label)||'Unnamed input '+(i+1):'') ||
    (id===settings.preferred?cameraName(settings.preferredLabel)||'Saved camera':'Camera');
}
try{Object.assign(settings,JSON.parse(localStorage.getItem('luma-preferences-v1')||'{}'));}catch{}
current=firstChoice();
let savingNow=false,waitingForPhone,permissionPromise,retryExact=false;
window.phoneResult=allowed=>{
  const done=waitingForPhone;
  waitingForPhone=null;permissionPromise=null;
  if(done)done(allowed);
};
function cameraPermission(){
  if(permissionPromise)return permissionPromise;
  const promise=permissionPromise=new Promise(done=>{waitingForPhone=done;});
  LumaPhone.requestCamera();
  return promise;
}
function savePrefs(){try{localStorage.setItem('luma-preferences-v1',JSON.stringify(settings));}catch{}}
function toast(s) {
  clearTimeout(toastTimer);
  $('toast').textContent=s;
  $('toast').hidden=false;
  toastTimer=setTimeout(()=>$('toast').hidden=true,3600);
}
// Send a bounded crop of the live preview to the offline decoder. Until Android
// returns or the watchdog fires, no more frames cross the WebView bridge.
let qrPaused=false,qrFlight=0,qrSequence=0,qrTimer,qrWatchdog,qrCanvas;
const scanning=()=>mode==='qr' && state==='live' && track && !document.hidden &&
  !panel.open && !qrPaused && !changingZoom;
function stopFrames(){
  clearTimeout(qrTimer);clearTimeout(qrWatchdog);
  qrTimer=null;qrFlight=0;
  if(qrCanvas){qrCanvas.width=1;qrCanvas=null;}
}
function queueFrame(delay=255){
  if(!scanning()||qrTimer||qrFlight)return;
  qrTimer=setTimeout(()=>{
    qrTimer=null;
    if(!scanning())return;
    const w=feed.videoWidth,h=feed.videoHeight;
    if(!w||!h||feed.readyState<2||track.muted){queueFrame();return;}
    // Match the yellow guide and include a margin for the QR quiet zone.
    const crop=Math.min(w,h)*.9/digital;
    const size=Math.max(128,Math.min(640,Math.round(crop)));
    try{
      if(!qrCanvas)qrCanvas=document.createElement('canvas');
      if(qrCanvas.width!==size||qrCanvas.height!==size)qrCanvas.width=qrCanvas.height=size;
      qrCanvas.getContext('2d',{alpha:false}).drawImage(feed,(w-crop)/2,(h-crop)/2,crop,crop,0,0,size,size);
      const frame=qrCanvas.toDataURL('image/jpeg',.9).split(',')[1];
      const token=qrFlight=++qrSequence;
      qrWatchdog=setTimeout(()=>{if(qrFlight===token){qrFlight=0;queueFrame();}},2800);
      LumaPhone.scanFrame(token,frame);
    }catch{
      stopFrames();qrPaused=true;render();
      toast('Couldn’t scan this preview. Try Android photo mode or select an image.');
    }
  },delay);
}
window.qrFrameRead=(token,found)=>{
  if(!qrFlight||token!==qrFlight)return false;
  clearTimeout(qrWatchdog);qrFlight=0;
  if(!scanning())return false;
  if(!found){queueFrame();return false;}
  qrPaused=true;stopFrames();render();
  return true;
};
window.qrResume=()=>{
  if(mode!=='qr'||!track)return;
  qrPaused=false;render();
};
function renderScan(){
  const qr=mode==='qr',live=state==='live';
  document.body.classList.toggle('reading',qr);
  $('imageQR').hidden=!qr;
  $('imageQR').disabled=state==='loading';
  $('delay').hidden=$('gridBtn').hidden=qr;
  $('qrGuide').hidden=!qr||!live;
  $('qrHint').hidden=!qr||!live;
  $('qrHint').textContent=qrPaused?'Tap the shutter to scan again':'Center a QR code';
  $('shutter').classList.toggle('paused',qr&&qrPaused);
  if(qr){
    $('guides').hidden=true;
    label($('shutter'),!live?'Start scanning':qrPaused?'Resume scanning':'Pause scanning');
  }
  if(scanning())queueFrame(110);
  else stopFrames();
}
$('imageQR').onclick=()=>{
  stopFrames();turnOff();LumaPhone.pickQrImage();
};

function hidePanel(){
  if(savingNow)return;
  if(panel.open)panel.close();
  content.replaceChildren();
  queueFrame();
}
function showPanel(title,html,cls='') {
  stopFrames();
  $('toast').hidden=true;
  $('panelTitle').textContent=title;
  panel.className=cls;
  content.innerHTML=html;
  if(!panel.open) panel.showModal();
  panel.scrollTop=0;
}
$('closeBtn').onclick=hidePanel;
panel.oncancel=e=>{e.preventDefault();hidePanel();};
panel.onclick=e=>{
  if(e.target!==panel)return;
  const r=panel.getBoundingClientRect();
  if(e.clientX<r.left || e.clientX>r.right || e.clientY<r.top || e.clientY>r.bottom)hidePanel();
};
function updateFrame() {
  const frame=$('frame');
  if(!track||!feed.videoWidth||!feed.videoHeight) {
    frame.style.width=frame.style.height='100%';return;
  }
  const ratio=Math.min(stage.clientWidth/feed.videoWidth, stage.clientHeight/feed.videoHeight);
  frame.style.width=Math.round(feed.videoWidth*ratio)+'px';
  frame.style.height=Math.round(feed.videoHeight*ratio)+'px';
}
feed.addEventListener('resize',updateFrame);
new ResizeObserver(updateFrame).observe(stage);

function render(){
  const loading=state==='loading',live=state==='live';
  const locked=!!(recorder||countdown||starting||busy||loading||changingZoom);
  $('camera').dataset.state=state;
  let sourceText=titleFor(current);
  if (live) {

    sourceText=cameraName(track.label)||sourceText;
  }
  $('sourceLabel').textContent=sourceText;
  $('source').title=live ? track.label||sourceText : 'Choose camera';
  $('spinner').hidden=!loading;
  $('powerBtn').hidden=!live || !!(recorder||countdown||busy||starting);
  $('clock').hidden=!recorder;
  $('count').hidden=!countdown;
  $('sound').hidden=mode!=='video'||loading||state==='error'||!!countdown;
  $('guides').hidden=!settings.grid || state==='error'||loading;
  pressed($('gridBtn'),settings.grid);
  pressed($('torch'),torch);
  pressed($('sound'),settings.sound);
  setIcon('sound',settings.sound?'mic':'mute');
  setIcon('torch',torch?'bolt':'nobolt');
  label($('sound'),settings.sound?'Mute video':'Record sound');
  label($('torch'),torch?'Turn off flashlight':'Turn on flashlight');
  $('seconds').textContent=timer?timer+'s':'';
  $('delay').classList.toggle('active',!!timer);
  document.body.classList.toggle('video',mode==='video');
  modes.forEach(el=>pressed(el,el.dataset.mode===mode));
  factors.forEach(el=>pressed(el,Number(el.dataset.factor)===zoom));
  for(const el of [...modes,...factors,...['source','delay','switchBtn','gallery','prefs','sound','helpBtn'].map($)]) el.disabled=locked;
  $('torch').disabled=!!(loading||busy||starting||changingZoom);
  $('shutter').disabled=!!(busy||loading||stopping||changingZoom);
  $('shutter').classList.toggle('stop',!!(recorder||countdown||starting));
  label($('shutter'),recorder?'Stop recording':countdown||starting?'Cancel':!live?'Enable camera with shutter':mode==='photo'?'Take photo':'Record video');
  renderScan();
}
function message(status,heading,body,action='',second=''){
  state=status;
  $('title').textContent=heading;
  $('details').textContent=body;
  $('enable').querySelector('span').textContent=action;
  $('enable').hidden=!action;
  $('recover').hidden=!second;
  $('recover').textContent=second;
  render();
}
function idle(){
  fault='';offerAndroid=false;
  message('idle','Camera is off',requested?'Take a photo and review it before returning it to the requesting app.':mode==='qr'?'Scan a code or choose From image.':'Photos and videos stay on your device.','Enable camera','Choose camera');
}
function failed(e){
  fault=e.name;
  const issues={
    Unavailable:['Preview unavailable','Try Android photo mode or update Android System WebView.'],
    PolicyError:['Camera access is blocked','Try Android photo mode from the camera menu.'],
    NotAllowedError:['Camera permission needed','Allow Camera for Luma Beta in Android Settings, then try again.'],
    SecurityError:['Camera access is blocked','Check the camera permission for Luma in Android Settings.'],
    NotFoundError:['No camera found','Check your camera permissions or choose a different input.'],
    WrongCamera:['Different camera detected','Android returned another input. Try choosing a different camera.'],
    NoFrame:['No preview received','The camera opened but didn’t send an image. Try another input or Android photo mode.'],
    OpenTimeout:['Camera did not respond','Check the permission prompt, close any other camera apps and try again.'],
    OverconstrainedError:['Camera unavailable','This camera or resolution isn’t available. Try another input or set the video quality to Auto.'],
    NotReadableError:['Couldn’t start the camera','Close other camera apps and tabs. You can also try each available camera in turn.']
  };
  const [title,detail]=issues[fault]||['Camera interrupted','Try again or select another camera. Close any other apps using the camera.'];
  message('error',title,detail,'Try again',fault==='NotAllowedError'?'Camera help':'Choose camera');
}
function cancelDelay(){
  clearInterval(countdown);countdown=null;
  micRequest?.abort();micRequest=null;
  starting=false;
  render();
}
function release(){
  stopFrames();qrPaused=false;
  pending?.abort();pending=null;
  if(countdown || starting)cancelDelay();
  if(recorder)endRecording();
  if(track)track.onended=track.onmute=track.onunmute=null;
  kit.stop(feed.srcObject);
  feed.srcObject=null; track=null;
  torch=false;digital=1;
  feed.style.removeProperty('--scale');
  updateFrame();
}
function turnOff(){
  release();
  retryExact=false;current=firstChoice();idle();
}
async function start(key=current,scan=false,{manual=false,allInputs=false}={}) {
  if(!scan && key==='@android' && settings.nativePreferred && mode!=='video')
    return direct(settings.nativePreferred.id);
  if(key==='@android')key='preferred2';
  hidePanel();
  const wasLive=!!track, previous=current;
  const wasRear=track && (track.getSettings().facingMode||kit.side(track.label))==='environment';
  release();
  if(zoom!==1 && wasLive)zoom=1;
  const controller=new AbortController();
  const signal=controller.signal;
  pending=controller;
  current=key; retryExact=manual; fault='';offerAndroid=false;
  message('loading',scan?'Finding a camera':'Opening camera','Allow camera access if prompted.','','Cancel');
  try {
    const ok=await cameraPermission();
    if(signal.aborted)return;
    if(!ok)throw new DOMException('Camera permission needed','NotAllowedError');
    const result=await kit.connect({el:feed,key,scan,signal,quality:scan?'auto':settings.quality,
      manual,allInputs,savedLabel:settings.preferred===key?settings.preferredLabel||'':'',
      onList:list=>{if(list.length)devices=list;},
      onTry:id=>{
        if(scan){
          current=id;
          $('sourceLabel').textContent=titleFor(id);
          $('details').textContent='Trying '+titleFor(id)+'…';
        }
      },
      onResult:(id,success)=>results.set(id,success)
    });
    if(signal.aborted){result.track.stop();return;}
    current=result.id; track=result.track;
    const thisTrack=track;
    const id=track.getSettings().deviceId;
    if(id)results.set(kit.deviceKey(id),true);
    if(settings.preferred===key && !scan && id && !manual && settings.preferredLabel && track.label===settings.preferredLabel){
      settings.preferred=current;savePrefs();
    }
    if(key==='preferred2'&&!scan && !kit.preferred(track.label))toast('Using '+(track.label||'the available rear camera')+'.');
    else if(!scan && result.quality!==settings.quality)toast('Using automatic quality for this camera.');
    track.onended=()=>{if (thisTrack===track){results.set(current,false);release();failed({name:'NoFrame'});}};
    let silence;
    track.onmute=()=>{silence=setTimeout(()=>{if(track===thisTrack && track.muted && !document.hidden)track.onended();},6500);};
    track.onunmute=()=>clearTimeout(silence);
    pending=null;
    state='live';updateFrame();render();
    if(zoom!==1)await changeZoom(zoom);
    const found=await kit.list();
    if(thisTrack===track && found.length){devices=found;render();}
  } catch(e) {
    if(signal.aborted)return;
    pending=null;
    const restore=wasLive && (scan?(allInputs||wasRear):key!==previous);
    if(scan && !restore && !['NotAllowedError','SecurityError','PermissionDeniedError'].includes(e.name)){
      fault=e.name;offerAndroid=true;
      message('error','No preview in this mode','Android photo mode may offer more cameras. You can also choose one manually.','Android photo','Choose camera');
    }else failed(e);
    if(restore && !['NotAllowedError','PolicyError','SecurityError','PermissionDeniedError'].includes(e.name)) {
      toast('Unable to switch. Reopening the previous camera.');
      await start(previous,false,{manual:true});
    }
  }
}
function enable(){
  if(state==='error' && offerAndroid)return cameras('android');
  return start(current,false,{manual:retryExact});
}
$('enable').onclick=enable;
$('recover').onclick=()=>{
  if(state==='loading')turnOff();
  else if($('recover').textContent==='Camera help')help();
  else cameras();
};
$('powerBtn').onclick=turnOff;
$('source').onclick=()=>cameras();

$('switchBtn').onclick=()=>cameras();
let inputRequest=0;
function direct(request='@rear'){
  hidePanel(); turnOff();
  LumaPhone.openPhoto(request,settings.nativePreferred?.id||'',mode==='qr');
}
window.androidPreference=(id,label)=>{
  if(id){
    settings.nativePreferred={id,label};
    delete settings.preferred;delete settings.preferredLabel;
  }else delete settings.nativePreferred;
  savePrefs();current=firstChoice();idle();
};
function forget(){
  delete settings.preferred;delete settings.preferredLabel;delete settings.nativePreferred;
  if(!track){current=firstChoice();retryExact=false;}
  savePrefs();render();
}
function remember(){
  const id=activeDevice();
  if(!id)return;
  delete settings.nativePreferred;
  settings.preferred=id;
  settings.preferredLabel=track.label||'';
  savePrefs();render();
}
function cameras(tab='web'){
  if(typeof tab!=='string')tab='web';
  const native=tab==='android';
  const stamp=++inputRequest;
  showPanel('Choose camera',`
    <div class="paths" role="group" aria-label="Camera mode">
      <button id="webPath" aria-pressed="${!native}">Photo &amp; video</button>
      <button id="nativePath" aria-pressed="${native}">Android photo</button>
    </div>
    <div class="findBlock">
      <button class="pill primary" id="scan">${icon('lens')}Find working camera</button>
      <label class="setting" for="includeAll"><span>Include front &amp; other cameras</span><input id="includeAll" type="checkbox" role="switch"></label>
    </div>
    <div id="choices" aria-live="polite"></div>
    <div class="pathHint">
      <small>${native?'This mode saves a JPEG from the preview. A lens listed as “via” opens through a camera group. Some phones restrict these lenses.':'Missing a camera? Android photo mode can list additional lenses. Camera numbers may differ between modes.'}</small>
      <button id="alternate">${native?'Back to photo & video':'View Android cameras'}${icon('flip')}</button>
    </div>
    ${track?'<button class="wide pill subtle" id="turnOff">Turn camera off</button>':''}`,'cameraMenu');
  const root=$('choices');
  const valid=()=>panel.open && stamp===inputRequest && root===$('choices');
  $('webPath').onclick=()=>{if(native)cameras('web');};
  $('nativePath').onclick=()=>{if(!native)cameras('android');};
  $('alternate').onclick=()=>cameras(native?'web':'android');
  if($('turnOff'))$('turnOff').onclick=()=>{turnOff();hidePanel();};
  $('scan').onclick=()=>{
    const include=$('includeAll').checked;
    if(native)direct(include?'@all':'@rear');
    else start(settings.preferred||'preferred2',true,{allInputs:include});
  };
  function draw(list) {
    if(!valid())return;
    const pin=native?settings.nativePreferred?.id:settings.preferred;
    const activeId=track&&!native?current:null;
    const entries=list.map((d,i)=>({
      ...d,
      label:(native?d.label:cameraName(d.label))||'Unnamed input '+(i+1),
      side:d.side||kit.side(d.label)||'unknown'
    }));
    const row=(d,index)=>{
      const active=activeId===d.id;
      const notes=[];
      const saved=d.id===pin;
      if(!native && entries.filter(x=>x.label===d.label).length>1)notes.push('Input '+(index+1));
      if(saved)notes.push('Remembered');
      if(d.hint)notes.push(d.hint);
      if(active)notes.push('Live');
      if(!native){
        if(savedPhotos.has(d.id))notes.push('Photo saved');
        if(results.has(d.id)&&(!active || !results.get(d.id)))
          notes.push(results.get(d.id)?'Preview seen':'No preview');
      }
      return `<button class="cameraRow ${active?'on':''}" data-input="${index}" aria-pressed="${active}">
        <span class="lensIcon">${icon(d.side==='user'?'flip':'lens')}</span>
        <span class="text">${txt(d.label)}${notes.length?`<small>${txt(notes.join(' · '))}</small>`:''}</span>
        ${active?icon('check'):icon('down')}</button>`;
    };
    let html='';
    if(!native && activeDevice()){
      const saved=pin===activeId;
      html+=`<button class="memory" id="pinNow">${icon(saved?'check':'lock')}${saved?'Forget saved camera':'Remember current camera'}</button>`;
    }
    for(const [side,heading] of [['environment','Back'],['user','Front'],['external','External'],['unknown','Other inputs']]){
      const rows=entries.map((d,i)=>d.side===side?row(d,i):'').join('');
      if(rows)html+='<h3>'+heading+'</h3>'+rows;
    }
    if(native && !list.length){
      html+='<p class="emptyHint">No Android cameras listed. Check camera access and refresh the list.</p>';
    }else if(!native){
      if(!entries.length || !entries.some(d=>d.label && d.side!=='unknown')){
        html+='<p class="emptyHint">Camera names may appear after the first preview. You can choose a direction now.</p>';
      }
      html+='<h3>Quick choices</h3><div class="shortcuts">';
      if(!entries.some(d=>kit.preferred(d.label)))html+='<button data-key="preferred2">Prefer Camera 2 · Back</button>';
      html+='<button data-key="environment">Default back</button><button data-key="user">Default front</button></div>';
    }
    html+='<button class="refresh" id="refresh">'+icon('flip')+'Refresh list</button>';
    root.innerHTML=html;
    $('refresh').onclick=()=>cameras(tab);
    if($('pinNow'))$('pinNow').onclick=()=>{
      if(pin===activeId)forget();else remember();draw(list);
    };
    all('[data-input]').forEach(b=>b.onclick=()=>{
      const id=entries[Number(b.dataset.input)].id;
      if(native)direct(id);
      else if(track&&current===id)hidePanel();
      else start(id,false,{manual:true});
    });
    all('[data-key]').forEach(b=>b.onclick=()=>start(b.dataset.key,false,{manual:true}));
  }
  if(!native){
    draw(devices);
    kit.list().then(list=>{
      if(valid() && JSON.stringify(list)!==JSON.stringify(devices)){
        devices=list;draw(list);
      }
    });
    return;
  }
  root.innerHTML='<p class="emptyHint">Checking camera access…</p>';
  $('scan').disabled=true;
  window.androidInputs=(token,list)=>{
    if(token!==stamp || !valid())return;
    $('scan').disabled=false;
    draw(list);
  };
  cameraPermission().then(ok=>{
    if(!valid())return;
    if(ok) {
      root.innerHTML='<p class="emptyHint">Reading the camera list…</p>';
      LumaPhone.listCameras(stamp);
      setTimeout(()=>{
        if(valid()&&$('scan').disabled)window.androidInputs(stamp,[]);
      },5500);
    }else{
      root.innerHTML='<p class="emptyHint">Allow Camera for Luma Beta in Android Settings to list inputs.</p><button id="access" class="pill wide subtle">Try again</button>';
      $('access').onclick=()=>cameras('android');
    }
  });
}
async function changeZoom(factor){
  if(changingZoom)return;
  const t=track;
  if(!t){zoom=factor;render();toast(factor+'× selected for your next preview');return;}
  changingZoom=true;render();
  try{
    const caps=t.getCapabilities?.()||{};
    const old=t.getSettings().zoom||1;
    let real=1;
    if(caps.zoom?.min<=1&&caps.zoom?.max>=1) {
      const desired=factor<=caps.zoom.max ? factor : 1;
      if(desired!==old) {
        try {await t.applyConstraints({...t.getConstraints(),advanced:[{zoom:desired,...(torch?{torch:true}:{})}]});}
        catch{}
      }
      real=t.getSettings().zoom||1;
    }
    if(t!==track)return;
    if(real>factor+0.05) {toast('Couldn’t reduce zoom. Reopen this camera to reset it.');return;}
    zoom=factor;
    digital=Math.max(1,factor/real);
    feed.style.setProperty('--scale',digital);
  } finally {changingZoom=false;render();}
}
factors.forEach(b=>b.onclick=()=>changeZoom(+b.dataset.factor));
$('torch').onclick=async()=>{
  const t=track;
  if(!t)return toast('Enable the camera to check flashlight support.');
  if(!t.getCapabilities?.().torch)return toast('Flashlight control is unavailable on this camera.');
  const on=!torch;
  try{
    const z=t.getSettings().zoom;
    await t.applyConstraints({...t.getConstraints(),advanced:[{torch:on,...(z?{zoom:z}:{})}]});
    if(track===t)torch=t.getSettings().torch??on;
    if(torch!==on)toast('Couldn’t change the flashlight on this camera.');
  }catch{toast('Couldn’t change the flashlight on this camera.');}
  render();
};
$('gridBtn').onclick=()=>{settings.grid=!settings.grid;savePrefs();render();};
$('delay').onclick=()=>{
  showPanel('Self-timer',[0,3,5,10].map(v=>`<button class="row ${timer===v?'on':''}" data-time="${v}">${v===0?'Off':v+' seconds'}${timer===v?icon('check'):''}</button>`).join(''));
  all('[data-time]').forEach(b=>b.onclick=()=>{timer=+b.dataset.time;hidePanel();render();});
};
$('sound').onclick=()=>{settings.sound=!settings.sound;savePrefs();render();toast(settings.sound?'Microphone requested when recording starts.':'Video sound off');};
modes.forEach(b=>b.onclick=()=>{
  mode=b.dataset.mode;qrPaused=false;
  if(!track && settings.nativePreferred)current=mode==='video'?'preferred2':firstChoice();
  if(state==='idle')idle();else render();
  if(mode==='qr' && !track && state!=='loading')enable();
});


function clockText(secs){
  return [Math.floor(secs/60),secs%60].map(v=>String(v).padStart(2,'0')).join(':');
}
function endRecording(){
  if(!recorder||stopping)return;
  stopping=true;render();
  recorder.stop();
}
async function beginVideo(){
  if(!window.MediaRecorder)return toast('Video recording is unavailable. Try the browser version of Luma.');
  const t=track,z=digital;
  let mic,thumb;
  try{
    thumb=kit.thumbnail(feed,z);
    if(settings.sound){
      starting=true;render();
      micRequest=new AbortController();
      const signal=micRequest.signal;
      try{mic=await kit.microphone(signal);}
      catch{
        if(signal.aborted)return;
        starting=false;micRequest=null;render();
        showPanel('Microphone unavailable',`<p>Allow the microphone in Android Settings or record this video without sound.</p><button id="silent" class="wide pill primary">Record silently</button>`);
        $('silent').onclick=()=>{settings.sound=false;savePrefs();hidePanel();render();if(track===t)beginVideo();};
        return;
      }
      if(signal.aborted||track!==t){kit.stop(mic);return;}
      micRequest=null;starting=false;
    }
    const startTime=Date.now();
    recorder=kit.record(feed,t,z,mic,(blob,reason)=>{
      clearInterval(clock);
      recorder=null;stopping=false;
      render();
      if(blob.size) addShot(blob,thumb,reason);
      else toast('No video was received. Try 1× zoom and Auto quality.');
    },spaceLeft());
    $('clock').lastElementChild.textContent='00:00';
    clock=setInterval(()=>{
      $('clock').lastElementChild.textContent=clockText(Math.floor((Date.now()-startTime)/1000));
    },250);
    render();
  }catch{
    starting=false;
    kit.stop(mic);
    toast('Couldn’t record this preview. Try 1× zoom or a different camera.');
    render();
  }
}
async function shoot(){
  if(!track || !feed.videoWidth || feed.readyState<2)return toast('Wait for a live preview, or try another camera.');
  if(mode==='video')return beginVideo();
  busy=true;render();
  try {
    const thumb=requested?null:kit.thumbnail(feed,digital);
    const flash=document.querySelector('.flash');
    flash.hidden=false;
    setTimeout(()=>flash.hidden=true,260);
    const shot=await kit.photo(feed,track,digital,settings.previewOnly,requested);
    if(requested){
      await transfer(shot.blob,'image/jpeg',LumaCapture);
      return;
    }
    addShot(shot.blob,thumb,'',shot.usedPreview);
  }catch{toast('Couldn’t take a photo. Try the preview-only option in Settings.');}
  finally{busy=false;render();}
}
$('shutter').onclick=()=>{
  if(recorder)return endRecording();
  if(countdown||starting)return cancelDelay();
  if(!track)return enable();
  if(mode==='qr'){qrPaused=!qrPaused;render();return;}
  if(spaceLeft()<5*1024*1024){
    showPanel('Gallery is full',`<p>Save the photos and videos you want to keep, then remove some from this session.</p><button id="viewGallery" class="wide pill primary">Open gallery</button>`);
    $('viewGallery').onclick=()=>gallery();
    return;
  }
  if(!timer)return shoot();
  let left=timer;
  $('count').textContent=left;
  countdown=setInterval(()=>{
    left--;
    $('count').textContent=left;
    if(left<=0){cancelDelay();shoot();}
  },1000);
  render();
};
async function transfer(blob,mime,sink,progress=()=>{}){
  const chunk=192*1024;
  try{
    if(!sink.begin(mime,blob.size))throw Error();
    for(let offset=0;offset<blob.size;offset+=chunk){
      const packet=await new Promise((resolve,reject)=>{
        const reader=new FileReader();
        reader.onerror=reject;
        reader.onload=()=>resolve(reader.result.split(',')[1]);
        reader.readAsDataURL(blob.slice(offset,offset+chunk));
      });
      if(!sink.append(packet))throw Error();
      progress(Math.min(100,Math.ceil((offset+chunk)*100/blob.size)));
    }
    if(!sink.finish())throw Error();
  }catch(error){sink.abort();throw error;}
}
function setThumb(){
  $('thumb').style.backgroundImage=shots.length?`url('${shots[0].thumb}')`:'';
  label($('gallery'),shots.length?'Open gallery, '+shots.length+(shots.length===1?' capture':' captures'):'Open gallery');
}
function addShot(blob,thumb,reason,usedPreview=false) {
  const video=blob.type.startsWith('video/');
  const ext=({'video/webm':'webm','video/mp4':'mp4','image/webp':'webp','image/jpeg':'jpg','image/png':'png'})[blob.type.split(';')[0]]||(video?'webm':'jpg');
  const name='Luma-'+new Date().toISOString().replace(/[-:]/g,'').replace('T','-').replace('.','-').slice(0,-1)+'.'+ext;
  shots.unshift({blob,thumb,video,name,input:current,usedPreview,reason,url:URL.createObjectURL(blob),downloaded:false});
  setThumb();
  if(settings.review||reason)gallery();
  else toast('Added to gallery. Save the capture to keep it.');
}
function gallery(i=0){
  if(savingNow)return;
  if(!shots.length){
    showPanel('Gallery',`<div class="empty">${icon('album')}<h3>No captures yet</h3><p>Your photos and videos will appear here during this session.</p></div><button class="pill primary wide" id="backCam">Back to camera</button>`);
    $('backCam').onclick=hidePanel;return;
  }
  const s=shots[i];
  const film=shots.map((item,j)=>`<button aria-label="View ${item.video?'video':'photo'} ${shots.length-j}" class="${j===i?'selected':''}" style="background-image:url('${item.thumb}')" data-shot="${j}">${item.video?icon('play'):''}</button>`).join('');
  showPanel('Gallery',`
    ${s.video?`<video id="review" playsinline controls src="${s.url}" poster="${s.thumb}"></video>`:`<img id="review" alt="Captured photo" src="${s.url}">`}
    ${shots.length>1?`<div class="film">${film}</div>`:''}
    <div class="saver">
      <button id="discard" class="icon" aria-label="Remove from gallery" title="Remove from gallery">${icon('trash')}</button>
      <button id="save" class="pill primary" ${s.downloaded?'disabled':''}>${icon('download')}<span>${s.downloaded?'Saved':'Save to gallery'}</span></button>
    </div>
    <button id="share" class="pill subtle wide">${icon('shareIcon')}<span>${s.downloaded?'Share':'Save &amp; share'}</span></button>
    ${s.reason?`<p class="note warning">${txt(s.reason)}</p>`:''}
    <small class="note" id="stats"></small>
    <small id="reminder">${s.downloaded?'Saved in DCIM/Luma.':'Save before leaving the app.'}</small>`, 'viewer');
  const preview=$('review'),stats=$('stats');
  function dimensions(){
    const w=s.video?preview.videoWidth:preview.naturalWidth;
    const h=s.video?preview.videoHeight:preview.naturalHeight;
    const size=s.blob.size>1e6?(s.blob.size/1e6).toFixed(1)+' MB':Math.ceil(s.blob.size/1000)+' KB';
    stats.textContent=[s.usedPreview?'Preview frame':s.name.split('.').pop().toUpperCase(),w&&h?w+' × '+h:'',size].filter(Boolean).join(' · ');
  }
  preview.onload=preview.onloadedmetadata=dimensions;dimensions();
  preview.onerror=()=>{stats.textContent='Preview unavailable. Save the file and check Gallery.';};
  all('[data-shot]').forEach(b=>b.onclick=()=>gallery(+b.dataset.shot));
  const selected=content.querySelector('.selected');
  if(selected)selected.parentElement.scrollLeft=selected.offsetLeft-100;

  const share=$('share');
  $('save').onclick=()=>publish(false);
  share.onclick=()=>publish(true);
  async function publish(send){
    if(savingNow)return;
    if(s.downloaded){if(send)LumaPhone.share(s.key);return;}
    const save=$('save'),text=save.lastElementChild,alert=$('reminder');
    savingNow=true;save.disabled=share.disabled=true;
    const mime=s.blob.type.split(';')[0]|| (s.video?'video/webm':'image/jpeg');
    try{
      await transfer(s.blob,mime,LumaGallery,n=>text.textContent='Saving '+n+'%');
      s.key=LumaGallery.savedKey();
      s.downloaded=true;
      if(!s.video && s.input)savedPhotos.add(s.input);
      text.textContent='Saved';alert.textContent='Saved in DCIM/Luma.';
      share.lastElementChild.textContent='Share';
    }catch{
      save.disabled=false;
      text.textContent='Try saving again';alert.textContent='Couldn’t save. Check your available storage.';
    }finally{savingNow=false;share.disabled=false;}
    if(send && s.downloaded)LumaPhone.share(s.key);
  }

  $('discard').onclick=()=>{
    if(savingNow)return;
    showPanel('Remove this '+(s.video?'video':'photo')+'?',`<p>This removes it from this session. Saved files stay on your device.</p><button id="remove" class="pill primary wide">Remove from gallery</button><button class="pill subtle wide" id="keep">Cancel</button>`);
    $('keep').onclick=()=>gallery(i);
    $('remove').onclick=()=>{
      if(s.key)LumaGallery.forgetKey(s.key);
      shots.splice(i,1);
      URL.revokeObjectURL(s.url);setThumb();
      if(shots.length)gallery(Math.min(i,shots.length-1));else hidePanel();
    };
  };
}
$('gallery').onclick=()=>requested?LumaPhone.cancelCapture():gallery();

function prefs(){
  const deviceId=activeDevice();
  const isSaved=deviceId&&deviceId===settings.preferred;
  const toggle=(name,title,sub)=>`<label class="setting"><span>${title}<small>${sub}</small></span><input type="checkbox" role="switch" data-option="${name}" ${settings[name]?'checked':''}></label>`;
  const choices=[['auto','Auto'],['720','720p'],['1080','1080p'],['2160','4K']].map(([id,title])=>`<option value="${id}" ${settings.quality===id?'selected':''}>${title}</option>`).join('');
  showPanel('Settings',`
    <label class="setting"><span>Video quality<small>Auto is the most compatible.</small></span><span class="select"><select id="quality">${choices}</select><svg class="small"><use href="#down"/></svg></span></label>
    ${toggle('previewOnly','Use preview for photos','Try this if full-resolution photos fail or appear black.')}
    ${toggle('review','Review after capture','Open the gallery after each shot.')}
    ${toggle('sound','Record sound','Ask for the microphone when recording video.')}
    ${toggle('grid','Grid lines','Show a rule-of-thirds grid.')}
    ${deviceId||settings.preferred||settings.nativePreferred?`<button id="prefer" class="row"><span class="text">${!deviceId||isSaved?'Forget saved camera':'Remember this camera'}<small>${!deviceId||isSaved?'Go back to preferring Camera 2, facing back.':'Try this input first next time you enable the camera.'}</small></span>${isSaved?icon('check'):''}</button>`:''}
    ${track?`<small class="note">Live preview · ${feed.videoWidth} × ${feed.videoHeight} · ${txt(track.label||titleFor(current))}</small>`:''}
    <button class="row" id="helpRow">${icon('help')}<span class="text">Camera help</span></button>
    <button class="row" id="direct">${icon('cam')}<span class="text">Android photo mode</span></button>
    ${track?`<button class="pill wide subtle" id="offRow">${icon('power')}Turn camera off</button>`:''}`);
  all('[data-option]').forEach(box=>box.onchange=()=>{settings[box.dataset.option]=box.checked;savePrefs();render();});
  if($('prefer'))$('prefer').onclick=()=>{
    if(isSaved||!deviceId)forget();else remember();
    hidePanel();render();
    toast(settings.preferred?'Camera preference saved on this device.':'Camera preference removed.');
  };
  $('quality').onchange=e=>{
    settings.quality=e.target.value;savePrefs();hidePanel();
    if(track)start(current,false,{manual:true});else toast('Quality will apply when you enable the camera.');
  };
  $('helpRow').onclick=help;
  $('direct').onclick=()=>cameras('android');
  if($('offRow'))$('offRow').onclick=()=>{hidePanel();turnOff();};
}
$('prefs').onclick=prefs;

function help(){
  showPanel('Camera help',`
    ${fault?`<p class="warning">Last error · ${txt(fault)}</p>`:''}
    <p>Close the browser camera first. Tap Enable camera and allow Camera. If permission was denied, open Android Settings, then Apps, Luma Beta, Permissions.</p>
    <h3>Camera 2, facing back</h3>
    <p>Luma tries this rear label first unless you remember another camera. Tap the top camera name to switch. Find working camera searches the back inputs first. Turn on Include front &amp; other cameras to widen the search.</p>
    <p>Search stops at a live preview. If it looks black or frozen, choose another input. Verify a saved picture before you remember a camera. Android photo mode may list lenses with different numbers.</p>
    <button class="pill subtle wide" id="tryInput">Choose camera</button>
    <button class="pill subtle wide" id="direct">Android photo mode</button>
    <h3>Scan a QR code</h3>
    <p>Select Scan and center the code inside the yellow corners. The shutter pauses or resumes scanning. From image reads a saved picture. You can copy a result or choose to open a website or compatible UPI link.</p>
    <p>QR recognition runs on the phone using ZXing Core 3.5.4. Luma never opens a link or payment app automatically.</p>
    <h3>Taking photos and videos</h3>
    <p>If a photo comes out black, enable Use preview for photos in Settings. This uses the live image for your shot. Torch support depends on the camera.</p>
    <p>Record sound is off by default. The microphone is requested only for videos with sound. Leaving Luma stops recording.</p>
    <h3>Share a capture</h3>
    <p>Open a capture and tap Save &amp; share. Choose the receiving app in Android. If an app asks Luma for a photo, review the picture and destination before confirming.</p>
    <h3>Keep your shots</h3>
    <p>Tap Save to gallery to keep a capture in DCIM/Luma. Unsaved captures are held in memory and can be lost on exit. Save and remove older items if the 160 MB session gallery fills up.</p>
    <p>Luma works offline. The app has no internet permission.</p>`);
  $('tryInput').onclick=cameras;
  $('direct').onclick=()=>cameras('android');
}
$('helpBtn').onclick=help;
window.handlePhoneBack=()=>{
  if(savingNow)return 'handled';
  if(panel.open){hidePanel();return 'handled';}
  if(recorder){endRecording();return 'handled';}
  if(countdown||starting){cancelDelay();return 'handled';}
  if(track||pending){turnOff();return 'handled';}
  return shots.some(s=>!s.downloaded)?'unsaved':'leave';
};
window.addEventListener('pagehide',turnOff);
document.addEventListener('visibilitychange',()=>{
  if(document.hidden && (track || pending) && !waitingForPhone && !micRequest)turnOff();
});
idle();

