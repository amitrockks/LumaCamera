'use strict';
// Keep only routing hints locally. Test frames and report contents are never persisted.
function rememberRear(id,label){
  if(!id||names[id])return;
  settings.lastRear=id;settings.lastRearLabel=label||'';savePrefs();
}
function coolingInputs(){
  return (settings.failures||[]).filter(r=>r.count>=2&&Date.now()-r.time<600000).map(r=>r.id);
}
function recordCheck(id,passed){
  if(requested||!id||names[id])return;
  const now=Date.now(),recent=(settings.failures||[]).filter(r=>now-r.time<600000);
  const old=recent.find(r=>r.id===id);
  settings.failures=recent.filter(r=>r.id!==id);
  if(!passed)settings.failures.push({id,count:(old?.count||0)+1,time:now});
  savePrefs();
}
function frameVerdict(peak,changed,advanced){
  if(!advanced)return 'Stalled';
  if(peak<10)return 'Very dark';
  if(!changed)return 'Still image';
  return 'Working';
}
async function checkFrames(el,t,signal){
  const canvas=document.createElement('canvas');
  canvas.width=48;canvas.height=36;
  const ctx=canvas.getContext('2d',{willReadFrequently:true});
  let peak=0,previous,changed=false;
  const frames=()=>el.getVideoPlaybackQuality?.().totalVideoFrames;
  const initial=frames(),time=el.currentTime;
  for(let n=0;n<7;n++){
    await new Promise(resolve=>setTimeout(resolve,180));
    if(signal.aborted)throw new DOMException('Stopped','AbortError');
    if(t.readyState!=='live')throw new DOMException('Ended','NoFrame');
    ctx.drawImage(el,0,0,48,36);
    const px=ctx.getImageData(0,0,48,36).data;
    let total=0;
    for(let i=0;i<px.length;i+=4){
      total+=(px[i]+2*px[i+1]+px[i+2])/4;
      if(previous&&Math.abs(px[i+1]-previous[i+1])>3)changed=true;
    }
    peak=Math.max(peak,total/(48*36));previous=px;
  }
  const end=frames();
  return frameVerdict(peak,changed,!t.muted&&(end||initial?end>initial:el.currentTime>time));
}
async function checkSnapshot(el,t,signal){
  // Exercise the same still capture path without adding a gallery item.
  const shot=await kit.photo(el,t,1,settings.previewOnly,false);
  if(signal.aborted)return;
  const bitmap=await createImageBitmap(shot.blob);
  try{
    if(!bitmap.width||!bitmap.height)throw Error();
    const canvas=document.createElement('canvas');
    canvas.width=canvas.height=12;
    const ctx=canvas.getContext('2d');
    ctx.drawImage(bitmap,0,0,12,12);
    const pixels=ctx.getImageData(0,0,12,12).data;
    const dark=pixels.every((v,i)=>i%4===3||v<10);
    return {dark,fallback:shot.usedPreview&&!settings.previewOnly&&!!window.ImageCapture,text:(shot.usedPreview?'Preview JPEG':'Photo')+' '+bitmap.width+' × '+bitmap.height+(dark?' · dark':'')};
  }finally{bitmap.close();}
}
function checkInfo(el,t){
  const facts=[el.videoWidth+' × '+el.videoHeight];
  try{
    const s=t.getSettings(),c=t.getCapabilities?.()||{};
    if(s.frameRate)facts.push(Math.round(s.frameRate)+' fps');
    if(c.zoom)facts.push('Zoom '+c.zoom.min+'–'+c.zoom.max+'×');
    if(typeof c.torch==='boolean')facts.push(c.torch?'Torch supported':'No torch control');
    if(c.focusMode?.length)facts.push(c.focusMode.every(m=>m==='manual'||m==='none')?'No browser autofocus reported':'Browser focus '+c.focusMode.join(', '));
  }catch{}
  return facts.join(' · ');
}
const healthNotes={
  'Working':'Preview advanced and a test image decoded.',
  'Very dark':'Uncover the lens and try more light.',
  'Still image':'Move the phone slightly and retest.',
  'Stalled':'No advancing frames. Retry this lens.',
  'Preview only':'Full photo capture fell back to a preview image.',
  'Capture failed':'Try Use preview for photos in Settings.',
  'NoFrame':'No usable preview arrived.',
  'OpenTimeout':'Camera did not open in time.',
  'WrongCamera':'Android returned a different camera.',
  'NotReadableError':'Close other camera apps and retry.',
  'NotFoundError':'Camera no longer listed.',
  'NotAllowedError':'Allow camera access in Android Settings.',
  'Unavailable':'No preview available.',
  'Testing':'Checking preview and capture…'
};
const healthGrade=s=>s==='Working'?'good':['Very dark','Still image','Stalled','Testing','Preview only'].includes(s)?'warn':'bad';
function healthName(d,i){
  return cameraName(d.label)||'Camera '+(i+1);
}
function healthReport(rows,specs,date,device){
  const text=['Luma Camera 1.8.1 — Camera health',date,device,'',
    'Photo & video tests. Results describe this session only. A dark or still scene can affect results.'];
  rows.forEach((r,i)=>{
    const label=healthName(r,i);
    // Omit arbitrary hardware names, opaque device IDs and raw exception text.
    const name=/^Camera \d+ · (Back|Front)$/.test(label)?label:'Input '+(i+1)+' ('+r.side+')';
    text.push('',name+' — '+r.state,r.info||'',r.photo||'',healthNotes[r.state]||'');
  });
  if(specs.length)text.push('','Android photo — reported specifications only');
  specs.forEach((d,i)=>text.push((/^(Back|Front|Camera|External) \d+( via \d+)?$/.test(d.label)?d.label:'Android input '+(i+1))+' — '+(d.specs||'Details unavailable')));
  return text.join('\n').replace(/\n{3,}/g,'\n\n');
}
let healthSession=null;
window.stopHealth=()=>healthSession?.cancel();
window.addEventListener('pagehide',()=>window.stopHealth());
function healthDashboard(back=null){
  if(requested||recorder||starting||busy||pending||countdown)return;
  showPanel('Camera health',`
    <div class="healthHero">
      <div class="healthMark">${icon('pulse')}</div>
      <div><strong id="healthTitle">Check your cameras</strong>
      <small id="healthStatus" role="status">Test preview movement and photo capture, one lens at a time.</small></div>
      <video id="testFeed" autoplay muted playsinline hidden></video>
    </div>
    <div id="healthMeter" hidden><i></i></div>
    <div id="healthSetup">
      <label class="setting"><span>Include front &amp; other inputs</span><input type="checkbox" id="healthAll" role="switch"></label>
      <p>Point at a well-lit scene and move the phone slightly. Testing stops the current preview. Test photos are discarded.</p>
    </div>
    <button id="testNow" class="primary wide pill">${icon('pulse')}Test rear cameras</button>
    <div id="healthRows"></div>
    <button class="wide pill subtle" id="exportHealth" hidden>${icon('download')}Save report</button>
    <small id="exportHint" hidden>Text only. Includes phone model, Android version, test results and specifications. No photos or device identifiers.</small>
    <div id="healthSpecs"></div>
    <button class="wide pill subtle" id="resetHealth" hidden>Clear automatic camera history</button>
    <small class="about">Conditions can affect results. This test cannot confirm hardware damage.</small>`,'healthPanel',back);
  const video=$('testFeed'),list=$('healthRows'),scope=$('healthAll'),run=$('testNow');
  const status=$('healthStatus'),title=$('healthTitle'),meter=$('healthMeter');
  const valid=()=>panel.open&&video===$('testFeed');
  let rows=[],specs=[],date='',controller=null;
  const updateButton=()=>run.innerHTML=icon('pulse')+(scope.checked?'Test all cameras':'Test rear cameras');
  scope.onchange=updateButton;
  function renderRows(){
    if(!valid())return;
    const skip=coolingInputs();
    list.innerHTML=rows.map((r,i)=>`<div class="resultCard">
      <div class="resultHead"><strong>${txt(healthName(r,i))}</strong><b class="${healthGrade(r.state)}">${txt(r.state.replace('NotReadableError','Failed to open').replace('OpenTimeout','Timed out').replace('NoFrame','No preview'))}</b></div>
      ${[r.info,r.photo,healthNotes[r.state],skip.includes(r.id)?'Temporarily skipped in automatic search.':''].filter(Boolean).map(v=>'<small>'+txt(v)+'</small>').join('')}
      ${controller?'':`<div class="resultActions"><button data-test="${i}">Retest</button><button data-use="${i}">Open camera ${icon('next')}</button></div>`}
    </div>`).join('');
    all('[data-test]').forEach(b=>b.onclick=()=>test(rows[+b.dataset.test]));
    all('[data-use]').forEach(b=>b.onclick=()=>{
      const r=rows[+b.dataset.use];
      mode='photo';start(r.id,false,{manual:true});
    });
    $('resetHealth').hidden=!!controller||!(settings.lastRear||settings.failures?.length);
  }
  function releaseTest(){
    kit.stop(video.srcObject);video.srcObject=null;video.hidden=true;
  }
  function finish(message){
    releaseTest();
    controller=null;healthSession=null;
    if(!valid())return;
    const good=rows.filter(r=>['Working','Preview only'].includes(r.state)).length;
    title.textContent=rows.length?good+' of '+rows.length+' usable':'Camera check';
    status.textContent=message;
    meter.hidden=true;$('healthSetup').hidden=false;
    $('exportHealth').hidden=$('exportHint').hidden=!rows.length;
    updateButton();renderRows();
  }
  function cancel(){
    if(!controller)return;
    controller.abort();
    rows=rows.filter(r=>r.state!=='Testing');
    finish('Test stopped. Completed results are shown below.');
  }
  async function test(single){
    if(controller)return;
    if(track)turnOff();
    panel.scrollTop=0;
    if(!single){rows=[];specs=[];$('healthSpecs').innerHTML='';}
    date=new Date().toISOString();
    controller=new AbortController();
    const signal=controller.signal;
    healthSession={cancel};
    const active=()=>valid()&&!signal.aborted;
    title.textContent='Checking cameras';status.textContent='Waiting for camera access…';
    $('healthSetup').hidden=$('exportHealth').hidden=$('exportHint').hidden=true;
    run.innerHTML=icon('x')+'Stop test';renderRows();
    try{
      const granted=await cameraPermission();
      if(!active())return;
      if(document.hidden)return cancel();
      if(!granted)return finish(healthNotes.NotAllowedError);
      const stamp=++inputRequest;
      window.androidInputs=(token,native)=>{
        if(token!==stamp||stamp!==inputRequest||!active())return;
        specs=native;
        $('healthSpecs').innerHTML=native.length?`<h3>Android photo · specifications</h3><p>Reported by Android. These inputs may use different numbers and are not tested here.</p><div class="group">${native.map(d=>'<details><summary>'+txt(d.label)+icon('down')+'</summary><p>'+txt(d.specs||d.hint)+'</p></details>').join('')}</div>`:'';
      };
      LumaPhone.listCameras(stamp);
      let inputs=await kit.list();
      if(!active())return;
      if(!single&&!inputs.some(d=>d.label)){
        // Some WebViews reveal input labels only after the first stream.
        try{await kit.probe(video,'environment',signal);}
        catch(e){if(e.name==='NotAllowedError')throw e;}
        if(!active())return;
        inputs=await kit.list();releaseTest();
      }
      if(!active())return;
      devices=inputs;
      const queue=single?[single]:inputs.filter(d=>scope.checked||d.side==='environment');
      if(!queue.length)return finish('No matching inputs. Try including other inputs or open Android photo.');
      meter.hidden=false;
      for(const [i,d] of queue.entries()){
        if(!active())return;
        const row={id:d.id,label:d.label,side:d.side,state:'Testing'};
        if(single)rows[rows.indexOf(single)]=row;else rows.push(row);
        meter.firstChild.style.width=(100*i/queue.length)+'%';
        title.textContent='Testing '+(i+1)+' of '+queue.length;
        status.textContent=healthName(d,i);
        renderRows();video.hidden=false;
        try{
          const t=await kit.probe(video,d.id,signal);
          if(!active())return;
          row.info=checkInfo(video,t);
          const verdict=await checkFrames(video,t,signal);
          if(!active())return;
          try{
            const snapshot=await Promise.race([checkSnapshot(video,t,signal),
              new Promise((_,reject)=>setTimeout(()=>reject(Error()),6500))]);
            if(!active())return;
            row.photo=snapshot.text;
            row.state=snapshot.dark?'Very dark':verdict==='Working'&&snapshot.fallback?'Preview only':verdict;
          }catch{if(active())row.state='Capture failed';}
        }catch(e){
          if(!active())return;
          row.state=Object.prototype.hasOwnProperty.call(healthNotes,e.name)?e.name:'Unavailable';
          if(['NotAllowedError','SecurityError','PolicyError'].includes(e.name))return finish(healthNotes.NotAllowedError);
        }finally{if(active())releaseTest();}
        if(!active())return;
        if(!['Very dark','Still image'].includes(row.state))recordCheck(row.id,['Working','Preview only'].includes(row.state));
        results.set(row.id,healthGrade(row.state)!=='bad');
        renderRows();
        if(i+1<queue.length)await new Promise(resolve=>setTimeout(resolve,280));
      }
      if(!active())return;
      const best=rows.find(r=>r.state==='Working'&&r.side==='environment'&&r.id===settings.lastRear)
        ||rows.find(r=>r.state==='Working'&&r.side==='environment')
        ||rows.find(r=>r.state==='Preview only'&&r.side==='environment');
      if(best&&!settings.preferred&&!settings.nativePreferred){
        rememberRear(best.id,best.label);current=firstChoice();idle();
      }
      finish(best?'Try '+healthName(best,rows.indexOf(best))+' for photos.':'Review the results or try Android photo mode.');
    }catch(e){if(active())finish(healthNotes[e.name]||'Couldn’t complete this test. Try again.');}
  }
  run.onclick=()=>controller?cancel():test();
  $('exportHealth').onclick=()=>LumaPhone.exportReport(healthReport(rows,specs,date,LumaPhone.deviceSummary()));
  $('resetHealth').onclick=()=>{
    delete settings.failures;delete settings.lastRear;delete settings.lastRearLabel;
    savePrefs();if(!track){current=firstChoice();idle();}
    status.textContent='History cleared. Bookmarks are unchanged.';renderRows();
  };
  renderRows();
}
