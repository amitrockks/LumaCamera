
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
if(!requested){
  const intro=$('intro');
  intro.querySelector('img').src=document.querySelector('.brand img').src;
  intro.hidden=false;
  const dismiss=()=>intro.remove();
  setTimeout(dismiss,1450);
  document.addEventListener('pointerdown',dismiss,{once:true});
}
if(requested){
  document.body.classList.add('request');
  modes.forEach(el=>el.hidden=el.dataset.mode!=='photo');
  $('gallery').innerHTML=icon('x');
  label($('gallery'),'Cancel request');
  $('gallery').removeAttribute('aria-haspopup');
}
let current='preferred2', devices=[], results=new Map(), track=null, pending, micRequest;
let state='idle',mode='photo',timer=0,torch=false,zoom=1,digital=1,changingZoom=false;
let countdown,clock,recorder,starting=false,busy=false,stopping=false,toastTimer;
let fault='',offerAndroid=false,settings={grid:false,review:true,sound:true,previewOnly:false,quality:'auto'};
const shots=[], maxBytes=160*1024*1024;
const spaceLeft=()=>maxBytes-shots.reduce((n,s)=>n+s.blob.size,0);
const names={preferred2:'Camera 2 · Back',environment:'Default back',user:'Default front',default:'System camera'};
const savedPhotos=new Set();
const firstChoice=()=>settings.nativePreferred?'@android':settings.preferred||settings.lastRear||'preferred2';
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
    (id===settings.preferred?cameraName(settings.preferredLabel)||'Saved camera':id===settings.lastRear?cameraName(settings.lastRearLabel)||'Last rear camera':'Camera');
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
    const crop=Math.min(w,h)*(qrSequence%2===0 ? 0.9 : 1)/digital;
    const size=Math.max(128,Math.min(1024,Math.round(crop)));
    try{
      if(!qrCanvas)qrCanvas=document.createElement('canvas');
      if(qrCanvas.width!==size||qrCanvas.height!==size)qrCanvas.width=qrCanvas.height=size;
      qrCanvas.getContext('2d',{alpha:false}).drawImage(feed,(w-crop)/2,(h-crop)/2,crop,crop,0,0,size,size);
      let frame=qrCanvas.toDataURL('image/jpeg',.94).split(',')[1];
      if(frame.length>1350000)frame=qrCanvas.toDataURL('image/jpeg',.78).split(',')[1];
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
  $('delay').hidden=qr;
  $('gridBtn').hidden=qr||mode==='video';
  $('qrGuide').hidden=!qr||!live;
  $('qrHint').hidden=!qr||!live;
  $('qrHint').textContent=qrPaused?'Tap the shutter to scan again':'Center a QR code';
  $('shutter').classList.toggle('paused',qr&&qrPaused);
  if(qr){
    setIcon('shutter',qrPaused?'qricon':'pauseBars');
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
  if(panel.open){window.stopHealth?.();panel.close();}
  content.replaceChildren();
  queueFrame();
}
function goBack(){
  if(savingNow)return;
  if(!$('backBtn').hidden)$('backBtn').click();
  else hidePanel();
}
function showPanel(title,html,cls='',back=null) {
  window.stopHealth?.();
  stopFrames();
  $('toast').hidden=true;
  $('panelTitle').textContent=title;
  panel.className=cls;
  $('backBtn').hidden=!back;
  $('backBtn').onclick=back;
  content.innerHTML=html;
  if(!panel.open)panel.showModal();
  panel.scrollTop=0;
  $('closeBtn').focus({preventScroll:true});
}
$('closeBtn').onclick=hidePanel;
panel.oncancel=e=>{e.preventDefault();goBack();};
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
  // Move the same controls between the launch layout and the compact live toolbar.
  const lensSlot=$(live?'liveLens':'startLens'), gallerySlot=$(live?'thumbSlot':'librarySlot');
  if($('source').parentElement!==lensSlot)lensSlot.append($('source'));
  if($('gallery').parentElement!==gallerySlot)gallerySlot.append($('gallery'));
  const sourceText=(live && cameraName(track?.label))||titleFor(current);
  $('sourceLabel').textContent=sourceText;
  const device=activeDevice();
  const remembered=!!(live ? device&&settings.preferred===device :
    (current==='@android'&&settings.nativePreferred&&mode!=='video')||current===settings.preferred);
  document.body.classList.toggle('recording',!!recorder);
  label($('source'),'Choose camera, '+sourceText+(remembered?', saved':''));
  pressed($('quickPin'),remembered);
  label($('quickPin'),remembered?'Forget saved camera':'Remember current camera');
  $('quickPin').disabled=!device||locked;
  $('gridBtn').disabled=locked;
  $('helpBtn').hidden=requested||mode==='qr';
  $('spinner').hidden=!loading;
  $('powerBtn').hidden=!live || !!(recorder||countdown||busy||starting);
  $('clock').hidden=!recorder;
  $('count').hidden=!countdown;
  $('sound').hidden=mode!=='video'||loading||state==='error'||!!countdown;
  $('guides').hidden=!settings.grid || !live;
  pressed($('gridBtn'),settings.grid);
  pressed($('torch'),torch);
  const audible=recorder?recordingSound:settings.sound;
  $('enableSound').hidden=mode!=='video'||!live||locked||settings.sound;
  pressed($('sound'),audible);
  setIcon('sound',audible?'mic':'mute');
  setIcon('torch',torch?'bolt':'nobolt');
  label($('sound'),audible?'Mute video':'Record sound');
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
  $('recover').querySelector('span').textContent=second;
  setIcon('recover',status==='idle'?'find':status==='loading'?'x':second==='Camera help'?'help':'lenses');
  setIcon('enable',action==='Try again'?'flip':mode==='qr'?'qricon':mode==='video'?'movie':'cam');
  render();
}
function idle(){
  fault='';offerAndroid=false;
  const detail=requested?'Review your photo before returning it to the requesting app.':
    mode==='qr'?'Scan a code with the camera or tap From image.':
    mode==='video'&&settings.nativePreferred?'Video uses Photo & video mode. Your Android photo choice is unchanged.':'';
  message('idle',requested?'Photo request':(settings.preferred || (settings.nativePreferred&&mode!=='video'))?'Saved camera':'Camera off',
    detail,mode==='qr'?'Start scanning':mode==='video'?'Open video camera':'Open camera','Find working camera');
}
function failed(e){
  fault=e.name;
  const issues={
    Unavailable:['Preview unavailable','Try Android photo mode or update Android System WebView.'],
    PolicyError:['Camera access is blocked','Try Android photo mode from the camera menu.'],
    NotAllowedError:['Camera permission needed','Allow Camera for Luma Camera in Android Settings, then try again.'],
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
async function start(key=current,scan=false,{manual=false,allInputs=false,recovery=''}={}) {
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
    let finding='';
    const missed=new Set();
    const result=await kit.connect({el:feed,key,scan,signal,quality:mode==='qr'?'1080':scan?'auto':settings.quality,
      manual,allInputs,savedLabel:settings.preferred===key?settings.preferredLabel||'':key===settings.lastRear?settings.lastRearLabel||'':'',
      avoid:manual?[]:[...coolingInputs(),recovery].filter(Boolean),
      validate:scan?async t=>{
        finding=await checkFrames(feed,t,signal);
        if(finding==='Stalled')throw new DOMException('Stalled','NoFrame');
      }:null,
      onList:list=>{if(list.length)devices=list;},
      onTry:id=>{
        if(scan){
          current=id;
          $('sourceLabel').textContent=titleFor(id);
          $('details').textContent='Trying '+titleFor(id)+'…';
        }
      },
      onResult:(id,success)=>{
        results.set(id,success);
        if(!success&&!missed.has(id)){
          missed.add(id);recordCheck(id,false);
        }
      }
    });
    if(signal.aborted){result.track.stop();return;}
    current=result.id; track=result.track;
    if(mode==="qr")tuneQr(track);
    if(settings.failures?.some(r=>r.id===current))recordCheck(current,true);
    if(!requested && kit.side(track.label)!=='user' && (!finding||finding==='Working') && track.getSettings().facingMode==='environment' && !settings.preferred && !settings.nativePreferred)
      rememberRear(current,track.label);
    const thisTrack=track;
    const id=track.getSettings().deviceId;
    if(id)results.set(kit.deviceKey(id),true);
    if(settings.preferred===key && !scan && id && !manual && settings.preferredLabel && track.label===settings.preferredLabel){
      settings.preferred=current;savePrefs();
    }
    if(recovery)toast('Preview interrupted. Switched to '+titleFor(current)+'.');
    else if(finding&&finding!=='Working')toast(healthNotes[finding]);
    else if(key==='preferred2'&&!scan && !kit.preferred(track.label))toast('Using '+(track.label||'the available rear camera')+'.');
    else if(!scan && result.quality!==settings.quality)toast('Using automatic quality for this camera.');
    track.onended=()=>{
      if(thisTrack!==track)return;
      const lost=current;
      const retry=!recovery&&!manual&&!requested&&!document.hidden&&!panel.open&&!recorder&&!busy&&!countdown&&!starting
        &&thisTrack.getSettings().facingMode==='environment'
        &&devices.some(d=>d.side==='environment'&&d.id!==lost);
      results.set(lost,false);recordCheck(lost,false);release();
      if(retry)start('preferred2',true,{recovery:lost});
      else failed({name:'NoFrame'});
    };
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
  if(state==='idle')start(settings.preferred||settings.lastRear||'preferred2',true);
  else if(state==='loading')turnOff();
  else if(fault==='NotAllowedError')help();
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
  delete settings.lastRear;delete settings.lastRearLabel;
  savePrefs();
  if(!track){current=firstChoice();retryExact=false;idle();}
  else render();
}
function remember(){
  const id=activeDevice();
  if(!id)return;
  delete settings.nativePreferred;
  settings.preferred=id;
  settings.preferredLabel=track.label||'';
  savePrefs();render();
}
$('quickPin').onclick=()=>{
  if(!activeDevice())return;
  if(settings.preferred===activeDevice()){
    forget();toast('Camera preference removed.');
  }else{
    remember();toast('Luma will try this camera first.');
  }
};

function cameras(tab='web',back=null){
  const native=tab==='android';
  const stamp=++inputRequest;
  showPanel('Choose camera',`
    <div class="paths" role="group" aria-label="Camera mode">
      <button id="webPath" aria-pressed="${!native}">Photo &amp; video</button>
      <button id="nativePath" aria-pressed="${native}">Android photo</button>
    </div>
    <div class="findBlock">
      <button class="pill primary" id="scan">${icon('find')}Find working camera</button>
      <label class="setting" for="includeAll"><span>Include front &amp; other cameras</span><input id="includeAll" type="checkbox" role="switch"></label>
    </div>
    <div id="choices" aria-live="polite"></div>
    <div class="pathHint">
      <small>${native?'Open Lens & quality in Android photo for full JPEG or enhanced preview. A lens marked “via” opens through a camera group.':'Missing a lens? Android photo may list more cameras with different numbers.'}</small>
      <button id="alternate">${native?'Back to photo & video':'View Android cameras'}${icon('flip')}</button>
    </div>
    ${track?'<button class="wide pill subtle" id="turnOff">Turn camera off</button>':''}`,'cameraMenu',back);
  const root=$('choices');
  const valid=()=>panel.open && stamp===inputRequest && root===$('choices');
  $('webPath').onclick=()=>{if(native)cameras('web',back);};
  $('nativePath').onclick=()=>{if(!native)cameras('android',back);};
  $('alternate').onclick=()=>cameras(native?'web':'android',back);
  if($('turnOff'))$('turnOff').onclick=()=>{turnOff();hidePanel();};
  $('scan').onclick=()=>{
    const include=$('includeAll').checked;
    if(native)direct(include?'@all':'@rear');
    else start(settings.preferred||settings.lastRear||'preferred2',true,{allInputs:include});
  };
  function draw(list) {
    if(!valid())return;
    const pin=native?settings.nativePreferred?.id:settings.preferred;
    const activeId=track&&!native?activeDevice():null;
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
      return `<button class="cameraRow ${active?'on':''} ${!native && results.get(d.id)===false?'missed':''}" data-input="${index}" aria-pressed="${active}">
        <span class="lensIcon">${icon(d.side==='user'?'flip':'lens')}</span>
        <span class="text">${txt(d.label)}${notes.length?`<small>${txt(notes.join(' · '))}</small>`:''}</span>
        ${active?icon('check'):saved?icon('bookmark'):icon('next')}</button>`;
    };
    let html='';
    if(!native && activeDevice()){
      const saved=pin===activeId;
      html+=`<button class="memory" id="pinNow">${icon('bookmark')}${saved?'Forget saved camera':'Remember current camera'}</button>`;
    }
    for(const [side,heading] of [['environment','Back'],['user','Front'],['external','External'],['unknown','Other inputs']]){
      const rows=entries.map((d,i)=>d.side===side?row(d,i):'').join('');
      if(rows)html+='<h3>'+heading+'</h3><div class="group">'+rows+'</div>';
    }
    if(native && !list.length){
      html+='<p class="emptyHint">No Android cameras listed. Check camera access and refresh the list.</p>';
    }else if(!native){
      if(!entries.length || !entries.some(d=>d.label && d.side!=='unknown')){
        html+='<p class="emptyHint">Camera names may appear after the first preview. You can choose a direction now.</p>';
      }
      html+='<h3>Quick choices</h3><div class="shortcuts">';
      if(!list.some(d=>kit.preferred(d.label)))html+='<button data-key="preferred2">Prefer Camera 2 · Back</button>';
      html+='<button data-key="environment">Default back</button><button data-key="user">Default front</button></div>';
    }
    html+='<button class="refresh" id="refresh">'+icon('flip')+'Refresh list</button>';
    root.innerHTML=html;
    $('refresh').onclick=()=>cameras(tab,back);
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
      root.innerHTML='<p class="emptyHint">Allow Camera for Luma Camera in Android Settings to list inputs.</p><button id="access" class="pill wide subtle">Try again</button>';
      $('access').onclick=()=>cameras('android',back);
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
  showPanel('Self-timer','<div class="timers">'+[0,3,5,10].map(v=>`<button class="pill" aria-pressed="${timer===v}" data-time="${v}">${v===0?'Off':v+'s'}</button>`).join('')+'</div>');
  all('[data-time]').forEach(b=>b.onclick=()=>{timer=+b.dataset.time;hidePanel();render();});
};
$('enableSound').onclick=()=>$('sound').click();
$('sound').onclick=()=>{settings.sound=!settings.sound;savePrefs();render();toast(settings.sound?'Microphone requested when recording starts.':'Video sound off');};
async function tuneQr(t){
  try{
    const focus=t.getCapabilities?.().focusMode;
    const opts={...t.getConstraints(),width:{ideal:1920},height:{ideal:1080}};
    if(focus?.includes('continuous'))opts.advanced=[...(opts.advanced||[]),{focusMode:'continuous'}];
    await t.applyConstraints(opts);
  }catch{ /* Keep the working stream on cameras with limited controls. */ }
}
modes.forEach(b=>b.onclick=()=>{
  mode=b.dataset.mode;qrPaused=false;
  if(mode==='qr' && track)tuneQr(track);
  if(!track && settings.nativePreferred)current=mode==='video'?'preferred2':firstChoice();
  if(state==='idle')idle();else render();
  if(mode==='qr' && !track && state!=='loading')enable();
});


// Only a deliberate single-finger horizontal move counts. Never turn a
// scroll, pinch, or button press into a camera change.
function swipe(el,move){
  let origin=null;
  el.addEventListener('touchstart',e=>{
    origin=e.touches.length===1&&!e.target.closest('button')?e.touches[0]:null;
  },{passive:true});
  el.addEventListener('touchcancel',()=>origin=null);
  el.addEventListener('touchend',e=>{
    const point=origin;origin=null;
    if(!point||e.touches.length||!e.changedTouches.length)return;
    const dx=e.changedTouches[0].clientX-point.clientX,dy=e.changedTouches[0].clientY-point.clientY;
    if(Math.abs(dx)>54&&Math.abs(dx)>2*Math.abs(dy))move(dx<0?1:-1);
  },{passive:true});
}
swipe(stage,step=>{
  if(requested||state!=='live'||panel.open)return;
  const next=modes[modes.findIndex(b=>b.dataset.mode===mode)+step];
  if(next&&!next.disabled)next.click();
});

function clockText(secs){
  return [Math.floor(secs/60),secs%60].map(v=>String(v).padStart(2,'0')).join(':');
}
let micSerial=0,pendingMic=null,nativeSound=false,recordingSound=false;
window.micResult=(token,ok)=>{
  if(pendingMic?.token===token)pendingMic.done(ok);
};
function requestSound(signal){
  return new Promise((resolve,reject)=>{
    const token=++micSerial;
    const cancel=()=>done(false);
    const timeout=setTimeout(cancel,60000);
    const done=ok=>{
      clearTimeout(timeout);
      signal.removeEventListener('abort',cancel);
      pendingMic=null;
      if(ok)resolve();else reject(new DOMException('Microphone access needed','NotAllowedError'));
    };
    pendingMic={token,done};
    signal.addEventListener('abort',cancel,{once:true});
    LumaAudio.request(token);
  });
}
function microphoneHelp(denied,t){
  const detail=denied?'Allow Microphone under Permissions in Luma Camera’s app settings.':
    'Check the phone’s Microphone access switch and close apps using the mic. Then try again.';
  showPanel(denied?'Microphone permission needed':'Microphone unavailable',
    '<p>'+detail+'</p><button id="retryMic" class="wide pill primary">Try again</button>'+
    (window.LumaAudio?'<button id="micSettings" class="wide pill subtle">Open app settings</button>':'')+
    '<button id="silent" class="wide pill subtle">Record silently this time</button>');
  if($('micSettings'))$('micSettings').onclick=()=>{hidePanel();LumaAudio.settings();};
  $('retryMic').onclick=()=>{hidePanel();if(track===t)beginVideo();};
  $('silent').onclick=()=>{hidePanel();if(track===t)beginVideo(false);};
}
function readSound(){
  try{
    const size=LumaAudio.stop();
    if(!size)throw Error('Empty audio');
    const data=new Uint8Array(size);
    for(let pos=0;pos<size;){
      const part=atob(LumaAudio.read());
      if(!part.length||pos+part.length>size)throw Error('Incomplete audio');
      for(let i=0;i<part.length;i++)data[pos++]=part.charCodeAt(i);
    }
    return data;
  }finally{LumaAudio.clear();}
}
function endRecording(){
  if(!recorder||stopping)return;
  stopping=true;render();
  recorder.stop();
  if(nativeSound)LumaAudio.stop();
}
async function finishVideo(blob,thumb,reason,webAudio){
  clearInterval(clock);
  const hasAAC=nativeSound;
  nativeSound=false;recorder=null;stopping=false;busy=true;render();
  const warn=s=>{reason=[reason,s].filter(Boolean).join(' ');};
  try{
    let audio;
    if(hasAAC){
      try{audio=readSound();}catch{warn('This video has no sound. Check the microphone and try a longer recording.');}
    }
    if(!blob.size)return toast('No video was received. Try 1× zoom and Auto quality.');
    if(!webAudio&&blob.type.startsWith('video/mp4')){
      try{blob=await Movie.finalize(blob,audio);}
      catch{
        try{
          if(!audio)throw Error();
          blob=await Movie.finalize(blob);
          warn('Audio could not be added. This video is silent.');
        }catch{warn('Kept the original video stream. Playback may vary in other apps.'+(audio?' Audio could not be added.':''));}
      }
    }else if(!blob.type.startsWith('video/mp4')){
      warn('This device recorded WebM. Some apps may not play it correctly.');
    }
    addShot(blob,thumb,reason);
  }finally{busy=false;render();}
}
async function beginVideo(withSound=settings.sound){
  if(!window.MediaRecorder)return toast('Video recording is unavailable. Update Android System WebView.');
  const t=track,z=digital;
  let mic,thumb;
  try{
    thumb=kit.thumbnail(feed,z);
    if(withSound){
      starting=true;render();
      micRequest=new AbortController();
      const signal=micRequest.signal;
      try{
        if(window.LumaAudio)await requestSound(signal);
        if(signal.aborted||track!==t)return;
        if(window.LumaAudio&&kit.supportsAVC()){
          if(!LumaAudio.start())throw Error('Microphone busy');
          nativeSound=true;
        }else mic=await kit.microphone(signal);
      }catch(e){
        if(signal.aborted)return;
        starting=false;micRequest=null;render();
        microphoneHelp(e.name==='NotAllowedError',t);
        return;
      }
      if(signal.aborted||track!==t){kit.stop(mic);return;}
      micRequest=null;starting=false;
    }
    const startTime=Date.now();
    recordingSound=withSound;
    recorder=kit.record(feed,t,z,mic,(blob,reason)=>finishVideo(blob,thumb,reason,!!mic),
      spaceLeft()*(nativeSound ? .94 : 1),nativeSound);
    const tick=()=>{
      $('clock').lastElementChild.textContent=clockText(Math.floor((Date.now()-startTime)/1000))+
        (withSound?' · Mic on':' · Sound off');
    };
    tick();clock=setInterval(tick,250);
    render();
  }catch{
    starting=false;
    if(nativeSound){LumaAudio.clear();nativeSound=false;}
    kit.stop(mic);
    toast('Couldn’t record this preview. Try 1× zoom or a different camera.');
    render();
  }
}
const looks=['Original','Natural','Enhanced','Document'];
const photoStyle=()=>looks.includes(settings.look)?looks.indexOf(settings.look):0;
async function renderPhoto(blob,style){
  const bridge=window.LumaPhotos;
  if(!bridge||blob.size>24000000)throw Error('No processor');
  try{
    await transfer(blob,'image/jpeg',{
      begin:(m,n)=>bridge.begin(m,n),append:p=>bridge.append(p),
      finish:()=>bridge.process(style),abort:()=>bridge.abort()
    });
    const deadline=Date.now()+30000;
    let size;
    while((size=bridge.size())===0){
      if(Date.now()>deadline)throw Error('Timeout');
      await new Promise(done=>setTimeout(done,60));
    }
    if(size<1||size>48000000)throw Error('No output');
    const parts=[];
    for(let n=0;n<size;){
      const raw=atob(bridge.read());
      if(!raw.length||n+raw.length>size)throw Error('Incomplete photo');
      const block=new Uint8Array(raw.length);
      for(let j=0;j<raw.length;j++)block[j]=raw.charCodeAt(j);
      parts.push(block);n+=block.length;
      if(parts.length%6===0)await new Promise(done=>setTimeout(done,0));
    }
    const result=new Blob(parts,{type:'image/jpeg'});
    const image=await createImageBitmap(result,{resizeWidth:168});
    try{return {blob:result,thumb:kit.thumbnail(image)};}
    finally{image.close();}
  }finally{bridge.abort();}
}
function exposureControl(){
  if(!track||requested||mode!=='photo')return '';
  try{
    const range=track.getCapabilities().exposureCompensation;
    if(!range||!Number.isFinite(range.min)||!Number.isFinite(range.max)||range.min>=range.max)return '';
    const current=track.getSettings().exposureCompensation??0;
    return `<label class="setting">${icon('lens')}<span>Exposure <output id="evLabel">${current.toFixed(1)} EV</output>
      <input id="evLevel" type="range" min="${range.min}" max="${range.max}" step="${range.step||0.1}" value="${current}"></span></label>`;
  }catch{return '';}
}
function wireExposure(){
  const slider=$('evLevel'),t=track;
  if(!slider)return;
  const output=$('evLabel');
  slider.oninput=()=>output.textContent=Number(slider.value).toFixed(1)+' EV';
  slider.onchange=async()=>{
    slider.disabled=true;
    const value=Number(slider.value),prev=t.getSettings().exposureCompensation??0;
    try{
      const opts=t.getConstraints();
      await t.applyConstraints({...opts,advanced:[...(opts.advanced||[]).filter(c=>!('exposureCompensation' in c)),{exposureCompensation:value}]});
      const actual=t.getSettings().exposureCompensation;
      if(!Number.isFinite(actual)||Math.abs(actual-value)>Number(slider.step)*.51)throw Error();
      slider.value=actual;
    }catch{slider.value=prev;toast('This camera couldn’t apply that exposure.');}
    finally{slider.oninput();slider.disabled=false;}
  };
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
    const style=requested?0:photoStyle(),pair=style&&settings.keepOriginal;
    const shot=await kit.photo(feed,track,digital,settings.previewOnly,requested||style>0);
    if(requested){
      await transfer(shot.blob,'image/jpeg',LumaCapture);
      return;
    }
    if(!style)return addShot(shot.blob,thumb,'',shot.usedPreview,'Original');
    toast('Processing '+looks[style]+'…');
    let edited;
    try{edited=await renderPhoto(shot.blob,style);}
    catch{return addShot(shot.blob,thumb,'Enhancement unavailable. Your original is ready to save.',shot.usedPreview,'Original');}
    if(edited.blob.size+(pair?shot.blob.size:0)>spaceLeft())
      return addShot(shot.blob,thumb,'Low session space. Kept the original only.',shot.usedPreview,'Original');
    const group=pair?{}:null;
    if(pair)addShot(shot.blob,thumb,'',shot.usedPreview,'Original',group,true);
    addShot(edited.blob,edited.thumb,'',shot.usedPreview,looks[style],group);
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
const unsavedCount=()=>shots.filter(s=>!s.downloaded).length;
function setThumb(){
  const count=unsavedCount();
  $('thumb').style.backgroundImage=shots.length?`url('${shots[0].thumb}')`:'';
  $('unsaved').hidden=!count;
  $('unsaved').textContent=count>99?'99+':count;
  label($('gallery'),shots.length?`Open gallery, ${shots.length} captures, ${count} unsaved`:'Open gallery');
}
function addShot(blob,thumb,reason,usedPreview=false,look='',group=null,quiet=false) {
  const video=blob.type.startsWith('video/');
  const ext=({'video/webm':'webm','video/mp4':'mp4','image/webp':'webp','image/jpeg':'jpg','image/png':'png'})[blob.type.split(';')[0]]||(video?'webm':'jpg');
  const name='Luma-'+new Date().toISOString().replace(/[-:]/g,'').replace('T','-').replace('.','-').slice(0,-1)+'.'+ext;
  shots.unshift({blob,thumb,video,name,look,group,input:current,usedPreview,reason,url:URL.createObjectURL(blob),downloaded:false});
  setThumb();
  if(quiet)return;
  if(settings.review||reason)gallery();
  else toast('Added to gallery. Save the capture to keep it.');
}
// Publish in order. A failure leaves earlier saves intact and the rest retryable.
async function saveBatch(batch,progress){
  for(const [i,shot] of batch.entries()){
    if(shot.downloaded)continue;
    const mime=shot.blob.type.split(';')[0]||(shot.video?'video/webm':'image/jpeg');
    if(shot.look && LumaGallery.photoLabel)LumaGallery.photoLabel(looks.indexOf(shot.look));
    await transfer(shot.blob,mime,LumaGallery,n=>progress(i+1,n));
    shot.key=LumaGallery.savedKey();
    shot.downloaded=true;
    if(!shot.video && shot.input)savedPhotos.add(shot.input);
  }
}
function inspect(i){
  const s=shots[i];
  showPanel('Photo',`
    <div class="inspection"><button id="magnify" aria-label="Zoom in"><img src="${s.url}" alt="Captured photo"></button></div>
    <button class="pill subtle" id="zoomReview">${icon('expand')}Zoom in</button>`,'inspectionPanel',()=>gallery(i));
  const box=content.querySelector('.inspection');
  function toggle(e){
    const photo=$('magnify'),rect=photo.getBoundingClientRect();
    const x=e.currentTarget===photo&&e.detail?(e.clientX-rect.left)/rect.width:.5;
    const y=e.currentTarget===photo&&e.detail?(e.clientY-rect.top)/rect.height:.5;
    const zoomed=box.classList.toggle('magnified');
    const action=zoomed?'Fit photo':'Zoom in';
    label(photo,action);
    $('zoomReview').innerHTML=icon(zoomed?'shrink':'expand')+action;
    box.scrollLeft=photo.clientWidth*x-box.clientWidth/2;
    box.scrollTop=photo.clientHeight*y-box.clientHeight/2;
  }
  $('zoomReview').onclick=$('magnify').onclick=toggle;
}
function gallery(i=0){
  if(savingNow)return;
  if(!shots.length){
    showPanel('Gallery',`<div class="empty">${icon('album')}<h3>No captures yet</h3><p>This gallery shows photos and videos from this session. Find saved files in DCIM/Luma on your phone.</p></div><button class="pill primary wide" id="backCam">Back to camera</button>`);
    $('backCam').onclick=hidePanel;return;
  }
  const s=shots[i];
  const film=shots.map((item,j)=>`<button class="tile" aria-pressed="${j===i}" style="background-image:url('${item.thumb}')" data-shot="${j}">${item.video?icon('play'):''}</button>`).join('');
  showPanel(shots.length>1?`Gallery · ${i+1} of ${shots.length}`:'Gallery',`
    <div class="reviewStage">
      ${s.video?`<video id="review" playsinline controls src="${s.url}" poster="${s.thumb}"></video>`:`<img id="review" alt="Captured photo" src="${s.url}"><button id="inspect" class="icon glass" aria-label="Inspect photo">${icon('expand')}</button>`}
    </div>
    <div class="reviewBar"><small id="stats"></small><button id="saveAll"></button></div>
    ${shots.length>1?`<div class="film" aria-label="Captures">${film}</div>`:''}
    ${s.reason?`<p class="warning">${txt(s.reason)}</p>`:''}
    <div class="saver">
      <button id="discard" class="icon" aria-label="Remove from gallery" title="Remove from gallery">${icon('trash')}</button>
      <button id="save" class="pill primary">${icon('download')}<span>Save to gallery</span></button>
    </div>
    <button id="share" class="pill subtle wide">${icon('shareIcon')}<span>Save &amp; share</span></button>
    <small id="reminder" role="status"></small>`,'viewer');
  const preview=$('review'),stats=$('stats');
  function dimensions(){
    const w=s.video?preview.videoWidth:preview.naturalWidth;
    const h=s.video?preview.videoHeight:preview.naturalHeight;
    const size=s.blob.size>1e6?(s.blob.size/1e6).toFixed(1)+' MB':Math.ceil(s.blob.size/1000)+' KB';
    stats.textContent=[s.look,s.usedPreview?'Preview':s.look?'':s.name.split('.').pop().toUpperCase(),w&&h?w+' × '+h:'',s.video&&Number.isFinite(preview.duration)?clockText(Math.round(preview.duration)):'',size].filter(Boolean).join(' · ');
  }
  preview.onload=preview.onloadedmetadata=dimensions;dimensions();
  preview.onerror=()=>{stats.textContent='Preview unavailable. Check the saved file.';};
  if(!s.video){
    $('inspect').onclick=()=>{if(!savingNow)inspect(i);};
    swipe(preview,step=>{if(shots[i+step])gallery(i+step);});
  }
  const tiles=all('[data-shot]');
  tiles.forEach((b,j)=>b.onclick=()=>gallery(j));
  const tile=tiles[i];
  if(tile)tile.parentElement.scrollLeft=tile.offsetLeft-(tile.parentElement.clientWidth-tile.offsetWidth)/2;

  const paired=()=>s.group?shots.filter(item=>item.group===s.group&&!item.downloaded):[];
  const save=$('save'),share=$('share'),batch=$('saveAll'),note=$('reminder');
  function sync(){
    setThumb();
    tiles.forEach((b,j)=>{
      const item=shots[j];
      b.classList.toggle('pending',!item.downloaded);
      label(b,`View ${item.video?'video':'photo'} ${j+1}, ${item.downloaded?'saved':'unsaved'}`);
    });
    const n=unsavedCount();
    batch.hidden=n<2&&!(s.downloaded&&n);
    batch.textContent=`Save all (${n})`;
    save.disabled=s.downloaded;
    save.lastElementChild.textContent=s.downloaded?'Saved':paired().length>1?'Save both':'Save to gallery';
    setIcon('save',s.downloaded?'check':'download');
    share.lastElementChild.textContent=s.downloaded?'Share':'Save & share';
    note.textContent=s.downloaded?'Saved in DCIM/Luma':'Only in this session. Save before leaving Luma.';
    note.className=s.downloaded?'saved':'';
  }
  sync();
  save.onclick=()=>publish(false);
  share.onclick=()=>publish(true);
  batch.onclick=()=>publish(false,true);
  async function publish(send,every=false){
    if(savingNow)return;
    if(!every&&s.downloaded){if(send)LumaPhone.share(s.key);return;}
    const list=every?shots.filter(item=>!item.downloaded):!send&&paired().length>1?paired():[s];
    const controls=all('#panel button');
    savingNow=true;
    controls.forEach(b=>b.disabled=true);
    try{
      await saveBatch(list,(number,n)=>{
        save.lastElementChild.textContent=list.length>1?`Saving ${number} of ${list.length}`:`Saving ${n}%`;
        note.textContent='Saving to DCIM/Luma…';
      });
    }catch{
      sync();
      note.className='warning';
      note.textContent=`Save stopped. ${unsavedCount()} unsaved. Check available storage.`;
      return;
    }finally{
      savingNow=false;
      controls.forEach(b=>b.disabled=false);
      save.disabled=s.downloaded;
    }
    sync();
    if(send && s.downloaded)LumaPhone.share(s.key);
  }
  $('discard').onclick=()=>{
    if(savingNow)return;
    const kind=s.video?'video':'photo';
    showPanel('Remove '+kind+'?',`<p>${s.downloaded?'The saved file will stay on your phone.':'This '+kind+' has not been saved. Removing it will permanently discard it.'}</p><button id="remove" class="pill danger wide">Remove from session</button><button class="pill subtle wide" id="keep">Cancel</button>`,'confirm',()=>gallery(i));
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
  const toggle=(name,symbol,title,sub)=>`<label class="setting">${icon(symbol)}<span>${title}<small>${sub}</small></span><input type="checkbox" role="switch" data-option="${name}" ${settings[name]?'checked':''}></label>`;
  const choices=[['auto','Auto'],['720','720p'],['1080','1080p'],['2160','4K']].map(([id,title])=>`<option value="${id}" ${settings.quality===id?'selected':''}>${title}</option>`).join('');
  const saved=settings.nativePreferred?.label||cameraName(settings.preferredLabel||settings.lastRearLabel||'')||'Camera 2 · Back';
  const hasChoice=settings.preferred||settings.nativePreferred||settings.lastRear;
  showPanel('Settings',`
    <h3>Camera</h3>
    <div class="group">
      <button class="row" id="lensRow">${icon('lenses')}<span class="text">Choose camera<small>${hasChoice?'Saved':'First choice'} · ${txt(saved)}</small></span>${icon('next')}</button>
      ${deviceId||hasChoice?`<button id="prefer" class="row">${icon('bookmark')}<span class="text">${!deviceId||isSaved?'Forget saved camera':'Remember this camera'}<small>${!deviceId||isSaved?'Try Camera 2 · Back first again.':txt(titleFor(current))}</small></span></button>`:''}
      ${toggle('grid','grid','Grid lines','Show the rule of thirds.')}
    </div>
    ${track?`<small class="note">Live · ${feed.videoWidth} × ${feed.videoHeight} · ${txt(cameraName(track.label)||titleFor(current))}</small>`:''}
    <h3>Capture</h3>
    <div class="group">
      ${requested?'':`<label class="setting">${icon('lens')}<span>Photo style<small>Photo &amp; Video</small></span><span class="select"><select id="photoStyle">${looks.map((name,i)=>`<option value="${i}" ${i===photoStyle()?'selected':''}>${name}</option>`).join('')}</select>${icon('down')}</span></label>
      ${toggle('keepOriginal','album','Keep original too','Review both versions and choose Save both.')}
      ${exposureControl()}`}
      ${toggle('previewOnly','cam','Use preview for photos','Try this if full-size photos fail or look black.')}
      ${requested?'':toggle('review','album','Review after capture','Show each shot before taking the next.')}
      ${requested?'':`<label class="setting">${icon('movie')}<span>Video quality<small>Auto works on most cameras.</small></span><span class="select"><select id="quality">${choices}</select>${icon('down')}</span></label>
      ${toggle('sound','mic','Record sound','Use the microphone for video.') }`}
    </div>
    <h3>Support</h3>
    <div class="group">
      ${requested?'':'<button class="row" id="healthRow">'+icon('pulse')+'<span class="text">Camera health<small>Test lenses and export results</small></span>'+icon('next')+'</button>'}
      <button class="row" id="helpRow">${icon('help')}<span class="text">Camera help</span>${icon('next')}</button>
      <button class="row" id="direct">${icon('cam')}<span class="text">Android photo mode<small>Try additional lenses.</small></span>${icon('next')}</button>
    </div>
    ${track?`<button class="pill wide subtle" id="offRow">${icon('power')}Turn camera off</button>`:''}
    <small class="about">Recover what works. Enhance what's possible.<br>Luma Camera · v1.7.0</small>`,'settings');
  all('[data-option]').forEach(box=>box.onchange=()=>{settings[box.dataset.option]=box.checked;savePrefs();render();});
  wireExposure();
  if($('photoStyle'))$('photoStyle').onchange=e=>{settings.look=looks[Number(e.target.value)];savePrefs();};
  if($('prefer'))$('prefer').onclick=()=>{
    if(isSaved||!deviceId)forget();else remember();
    hidePanel();render();
    toast(settings.preferred?'Camera preference saved on this device.':'Camera preference removed.');
  };
  if($('quality'))$('quality').onchange=e=>{
    settings.quality=e.target.value;savePrefs();hidePanel();
    if(track)start(current,false,{manual:true});else toast('Quality will apply when you open the camera.');
  };
  if($('healthRow'))$('healthRow').onclick=()=>healthDashboard(prefs);
  $('helpRow').onclick=()=>help(prefs);
  $('lensRow').onclick=()=>cameras('web',prefs);
  $('direct').onclick=()=>cameras('android',prefs);
  if($('offRow'))$('offRow').onclick=()=>{hidePanel();turnOff();};
}
$('prefs').onclick=prefs;
function help(back=null){
  const topic=(title,detail,open=false)=>`<details ${open?'open':''}><summary>${title}${icon('down')}</summary><p>${detail}</p></details>`;
  showPanel('Camera help',`
    ${fault?`<p class="warning">${icon('warning')}${txt(fault)}</p>`:''}
    <button class="pill primary wide" id="tryInput">${icon('lenses')}Choose camera</button>
    <button class="pill subtle wide" id="direct">${icon('cam')}Android photo mode</button>
    <h3>Common questions</h3>
    <div class="group">
      ${topic('Why won’t the camera open?','Close other camera apps and browser tabs. In Android Settings, open Apps, then Luma Camera, Permissions and allow Camera. If access is already on, try Android photo mode.',!!fault)}
      ${topic('How do I find a working camera?','Tap Find working camera to try rear cameras. To include other lenses, tap the camera name, turn on Include front &amp; other cameras, then run the search. The search detects frames but can stop at a black or frozen picture. Try another lens if it does.',!fault)}
      ${topic('How do I keep my camera choice?','Check a saved photo, then tap the bookmark on the live preview. A yellow bookmark means Luma will try that camera first. Tap it again to forget it. In Android photo, tap Remember and go Back.')}
      ${topic('Why is my saved photo black?','If the preview moves but photos look black, turn on Use preview for photos in Settings. Photos will match the preview resolution.')}
      ${topic('Where are my photos and videos?','The gallery in Luma only shows this session. Tap Save to gallery or Save all before leaving. Saved files are in DCIM/Luma. When the 160 MB session fills up, remove saved items from this session. Android photo saves directly unless another app requests a picture.')}
      ${topic('How can I share a capture?','Tap Save &amp; share in the session gallery, then choose a destination. Cancelling the share keeps the saved file. For an app request, check the picture and the requesting package before confirming.')}
      ${topic('How does video work?','Tap Video, then the red shutter. Use the microphone button to enable sound before recording. Leaving Luma stops recording. If a recording fails, try 1× zoom and Auto quality.')}
      ${topic('How do I scan a QR code?','Tap Scan to open the scanner. Fit the entire QR code inside the corners. Tap the image button at the top for a screenshot. The offline scanner uses ZXing Core 3.5.4. For payments, save the QR image and select it in your payment app’s scanner.')}
    </div>
    <small class="about">Recover what works. Enhance what's possible.<br>Luma Camera · v1.7.0 · Works offline</small>`,'helpPanel',back);
  $('tryInput').onclick=()=>cameras('web',()=>help(back));
  $('direct').onclick=()=>cameras('android',()=>help(back));
}
$('helpBtn').onclick=()=>healthDashboard();
window.handlePhoneBack=()=>{
  if(savingNow||busy)return 'handled';
  if(panel.open){goBack();return 'handled';}
  if(recorder){endRecording();return 'handled';}
  if(countdown||starting){cancelDelay();return 'handled';}
  if(track||pending||state==='error'){turnOff();return 'handled';}
  return shots.some(s=>!s.downloaded)?'unsaved':'leave';
};
window.addEventListener('pagehide',turnOff);
document.addEventListener('visibilitychange',()=>{
  if(document.hidden&&!waitingForPhone)window.stopHealth?.();
  if(document.hidden && (track || pending) && !waitingForPhone && !micRequest)turnOff();
});
idle();

