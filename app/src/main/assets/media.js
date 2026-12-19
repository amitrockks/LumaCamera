'use strict';
// Hardware and capture paths. Only browser media APIs touch a camera or microphone.
const CameraKit = (() => {
  const wait = ms => new Promise(r => setTimeout(r,ms));
  const stop = stream => stream?.getTracks().forEach(track => track.stop());
  const error = name => new DOMException(name, name);
  const blocked = e => ['NotAllowedError','SecurityError','PermissionDeniedError','PolicyError','Unavailable','Cancelled'].includes(e.name);
  function deadline(promise,ms,name,signal,onLate) {
    return new Promise((resolve,reject) => {
      let over = false;
      function done(callback,v) {
        if (over) return;
        over = true;
        clearTimeout(timer);
        signal?.removeEventListener('abort',cancel);
        callback(v);
      }
      const cancel = () => done(reject,error('Cancelled'));
      const timer = setTimeout(()=>done(reject,error(name)),ms);
      signal?.addEventListener('abort',cancel,{once:true});
      promise.then(v=>over ? onLate?.(v) : done(resolve,v),e=>done(reject,e));
      if (signal?.aborted) cancel();
    });
  }

  function check() {
    if (!window.isSecureContext || !navigator.mediaDevices?.getUserMedia) throw error('Unavailable');
    const policy = document.permissionsPolicy || document.featurePolicy;
    if (policy?.allowsFeature && !policy.allowsFeature('camera')) throw error('PolicyError');
  }
  // Keep browser IDs opaque, even when they coincide with one of our shortcuts.
  const special = ['environment','user','preferred2','default'];
  const deviceKey = id => special.includes(id) || (id.startsWith('device:') || id.startsWith('@')) ? 'device:'+id : id;
  function side(label='') {
    if (/back|environment|rear|world/i.test(label)) return 'environment';
    if (/front|\buser\b|facetime|selfie/i.test(label)) return 'user';
    if (/external|\busb\b|webcam/i.test(label)) return 'external';
    return '';
  }
  async function list() {
    try {
      const inputs = await deadline(navigator.mediaDevices.enumerateDevices(),3000,'OpenTimeout');
      const found=new Map();
      for (const d of inputs) {
        if(d.kind!=='videoinput'||!d.deviceId)continue;
        const id=deviceKey(d.deviceId), label=d.label||'';
        if(!found.has(id)||label) found.set(id,{id,label,side:side(label)});
      }
      return [...found.values()];
    } catch { return []; }
  }
  function constraints(key,quality='auto') {
    const video = {};
    if(key==='environment'||key==='user') video.facingMode={exact:key};
    else if(key!=='default') video.deviceId={exact:key.replace(/^device:/,'')};
    if (quality!=='auto') {
      video.width = {ideal:Math.round(Number(quality)*16/9)};
      video.height = {ideal:Number(quality)};
    }
    return {video:Object.keys(video).length?video:true,audio:false};
  }
  async function open(el,params,signal,scan) {
    if(signal.aborted) throw error('Cancelled');
    const stream = await deadline(navigator.mediaDevices.getUserMedia(params),scan?8500:18000,'OpenTimeout',signal,stop);
    try {
      const track = stream.getVideoTracks()[0];
      if (!track || signal.aborted) throw error(signal.aborted ? 'Cancelled' : 'NoFrame');
      const info=track.getSettings?.()||{};
      const facing=params.video.facingMode?.exact;
      const id=params.video.deviceId?.exact;
      if(id && info.deviceId && info.deviceId!==id)throw error('WrongCamera');
      if(facing && [info.facingMode,side(track.label)].some(s=>s && s!==facing))throw error('WrongCamera');
      el.srcObject = stream;
      el.muted = true;
      await deadline(Promise.resolve(el.play()),5700,'NoFrame',signal);
      for(let i=0;i<55;i++) {
        if (signal.aborted) throw error('Cancelled');
        if (track.readyState!=='live') break;
        if (!track.muted && el.readyState>=2 && el.videoWidth && el.videoHeight) return track;
        await wait(60);
      }
      throw error('NoFrame');
    } catch(e) {
      if (el.srcObject===stream) el.srcObject=null;
      stop(stream);
      throw e;
    }
  }
  function preferred(label) {
    return side(label)==='environment' && /\bcamera\s*#?\s*0*2\b/i.test(label);
  }

  // Automatic starts stay rear-only. A separate, explicit choice enables other inputs.
  // A manual tap must never silently substitute another device.
  async function connect({el,key,quality='auto',signal,scan=false,allInputs=false,manual=false,
                          avoid=[],validate=null,savedLabel='',onTry=()=>{},onResult=()=>{},onList=()=>{}}) {
    check();
    let listed=await list();
    if(signal.aborted)throw error('Cancelled');
    onList(listed);
    const queue=[], tested=new Set();
    let auto=key==='preferred2'||scan, refreshed=false, lastError;
    function add(id,q='auto',expected=''){
      const marker=JSON.stringify([id,q]);
      if(id && !tested.has(marker)) { tested.add(marker); queue.push({id,q,expected}); }
    }
    function schedule(devices) {
      const rear=devices.filter(d=>d.side==='environment');
      const usable=rear.filter(d=>!avoid.includes(d.id));
      const choices=usable.length?usable:rear;
      if(scan && choices.some(d=>d.id===key))add(key,'auto','environment');
      for(const d of choices.filter(d=>preferred(d.label))) {
        add(d.id,quality,'environment');add(d.id,'auto','environment');
      }
      choices.forEach(d=>add(d.id,'auto','environment'));
      if(!usable.length||usable.length===rear.length){
        add('environment',quality,'environment');add('environment','auto','environment');
      }
      if(scan && allInputs){
        devices.filter(d=>d.side!=='environment').forEach(d=>add(d.id,'auto',d.side));
        add('user');add('default');
      }
    }
    function knownCamera() {
      const exact=listed.find(d=>d.id===key);
      if(exact || !savedLabel)return exact;
      const same=listed.filter(d=>d.label===savedLabel);
      return same.length===1?same[0]:undefined;
    }
    let preferredKnown=listed.some(d=>preferred(d.label));
    const savingChoice=!manual && !auto && !special.includes(key);
    if(!auto){
      const match=knownCamera();
      if(!manual && avoid.includes(match?.id||key) && listed.some(d=>d.side==='environment'&&!avoid.includes(d.id)))auto=true;
      else if(manual || special.includes(key) || match || !listed.some(d=>d.label)){
        const target=manual?key:match?.id||key;
        const expected=manual?listed.find(d=>d.id===key)?.side:side(savedLabel)||match?.side;
        add(target,quality,expected);add(target,'auto',expected);
      } else auto=true;
    }
    if(auto)schedule(listed);
    while(queue.length){
      if(signal.aborted)throw error('Cancelled');
      const {id,q,expected}=queue.shift();
      onTry(id);
      let live;
      try{
        live=await open(el,constraints(id,q),signal,scan);
        const info=live.getSettings?.()||{};
        if (expected && ['user','environment'].includes(expected) &&
            [side(live.label),info.facingMode].some(s=>s&&s!==expected))throw error('WrongCamera');
        if(signal.aborted)throw error('Cancelled');
        // WebView can hide names until the first stream. Keep this stream as a
        // fallback if trying the freshly discovered Camera 2 fails.
        if(auto && !preferredKnown && !refreshed && !preferred(live.label)){
          refreshed=true;
          listed=await list();
          if(signal.aborted)throw error('Cancelled');
          onList(listed);
          const match=listed.find(d=>preferred(d.label)&&!avoid.includes(d.id));
          if(match && match.id!==(info.deviceId?deviceKey(info.deviceId):id)){
            live.stop();live=null;el.srcObject=null;
            const remaining=queue.splice(0);
            add(match.id,quality,'environment');add(match.id,'auto','environment');
            queue.push({id,q,expected}, ...remaining);
            schedule(listed);
            await wait(290);
            continue;
          }
        }
        const actual=info.deviceId?deviceKey(info.deviceId):id;
        if(validate)await validate(live);
        if(signal.aborted)throw error('Cancelled');
        onResult(id,true);
        return {track:live,id:actual,quality:q};
      }catch(err){
        if(live){
          live.stop();
          if(el.srcObject?.getVideoTracks()[0]===live)el.srcObject=null;
        }
        if(signal.aborted)throw error('Cancelled');
        if(blocked(err))throw err;
        onResult(id,false);lastError=err;
      }
      if(!queue.length && !refreshed && (auto||savingChoice)){
        refreshed=true;
        listed=await list();
        if(signal.aborted)throw error('Cancelled');
        onList(listed);
        if(savingChoice){
          // IDs can change between WebView sessions. Re-resolve only a unique
          // saved label, then fall back to a back camera if possible.
          const match=knownCamera();
          if(match && match.id!==key)add(match.id,'auto',side(savedLabel)||match.side);
        }
        schedule(listed);
      }
      if(queue.length)await wait(280);
    }
    throw lastError||error('NotFoundError');
  }

  function crop(ctx,img,factor=1) {
    const w=img.videoWidth||img.width,h=img.videoHeight||img.height;
    const cw=w/factor,ch=h/factor;
    ctx.drawImage(img,(w-cw)/2,(h-ch)/2,cw,ch,0,0,ctx.canvas.width,ctx.canvas.height);
  }
  function canvasFor(el,limit=Infinity) {
    const width=el.videoWidth||el.width,height=el.videoHeight||el.height;
    if (!width || !height) throw error('NoFrame');
    const ratio=Math.min(1,limit/Math.max(width,height));
    const canvas=document.createElement('canvas');
    canvas.width=Math.max(2,Math.round(width*ratio/2)*2);
    canvas.height=Math.max(2,Math.round(height*ratio/2)*2);
    return canvas;
  }
  function jpeg(canvas) {
    return new Promise((resolve,reject)=>canvas.toBlob(blob=>blob?.size ? resolve(blob) : reject(error('EmptyImage')),'image/jpeg',.96));
  }
  function thumbnail(el,zoom=1) {
    const canvas=canvasFor(el,168);
    crop(canvas.getContext('2d'),el,zoom);
    return canvas.toDataURL('image/jpeg',.8);
  }
  async function photo(video,track,zoom,previewOnly,jpegOnly=false) {
    // Preserve a usable frame even if the camera stalls in takePhoto().
    const canvas=canvasFor(video);
    crop(canvas.getContext('2d'),video,zoom);
    const fallback=()=>jpeg(canvas).then(blob=>({blob,usedPreview:true}));
    if (previewOnly || !window.ImageCapture) return fallback();
    try {
      const camera=new ImageCapture(track);
      let opts;
      if(camera.getPhotoCapabilities) {
        try {
          const caps=await deadline(camera.getPhotoCapabilities(),550,'PhotoTimeout');
          if(caps.imageWidth?.max>0) opts={imageWidth:caps.imageWidth.max};
        } catch {}
      }
      const blob=await deadline(camera.takePhoto(opts),3400,'PhotoTimeout');
      if(!blob?.size) throw error('EmptyImage');
      if(zoom===1 && (!jpegOnly || blob.type==='image/jpeg') && ['image/jpeg','image/png','image/webp'].includes(blob.type)) return {blob,usedPreview:false};
      const bitmap=await createImageBitmap(blob);
      try {
        const full=canvasFor(bitmap);
        crop(full.getContext('2d'),bitmap,zoom);
        return {blob:await jpeg(full),usedPreview:false};
      } finally {bitmap.close();}
    } catch {return fallback();}
  }

  async function microphone(signal) {
    return deadline(navigator.mediaDevices.getUserMedia({audio:true,video:false}),24000,'OpenTimeout',signal,stop);
  }
  // Only use a canvas when digital zoom is needed. 1× records the native video track.
  const avcTypes=['video/mp4;codecs=avc1','video/mp4;codecs=avc1.42E01F'];
  const supportsAVC=()=>avcTypes.some(t=>MediaRecorder.isTypeSupported(t));
  function record(video,track,zoom,mic,finish,remaining,requireAVC=false) {
    let canvasStream,request,recorder,ended=false,total=0,reason='';
    const parts=[];
    const clean=()=>{
      if(request) cancelAnimationFrame(request);
      stop(canvasStream);
      stop(mic);
    };
    const terminate=(msg='')=>{
      if(msg) reason=msg;
      if(recorder && recorder.state!=='inactive') recorder.stop();
    };
    const done=()=>{
      if(ended) return;
      ended=true; clean();
      const type=parts[0]?.type || recorder.mimeType || 'video/webm';
      finish(new Blob(parts,{type}),reason);
    };
    try {
      let source=track;
      if(zoom!==1) {
        const canvas=canvasFor(video,1920),ctx=canvas.getContext('2d',{alpha:false});
        const draw=()=>{
          if (video.readyState>=2) crop(ctx,video,zoom);
          request=requestAnimationFrame(draw);
        };
        draw();
        canvasStream=canvas.captureStream(30);
        source=canvasStream.getVideoTracks()[0];
      }
      const stream=new MediaStream([source,...(mic?.getAudioTracks()||[])]);
      const types=requireAVC?avcTypes:mic?
        ['video/mp4;codecs=avc1,mp4a.40.2','video/mp4;codecs=avc1,opus','video/webm;codecs=vp8,opus','video/webm','']:
        [...avcTypes,'video/mp4','video/webm;codecs=vp8','video/webm',''];
      for(const mimeType of types) {
        if (mimeType && !MediaRecorder.isTypeSupported(mimeType)) continue;
        try {
          recorder=new MediaRecorder(stream,mimeType?{mimeType}:{});
          recorder.ondataavailable=e=>{
            if(!e.data.size || ended)return;
            parts.push(e.data); total+=e.data.size;
            if(total>=remaining) terminate('Session limit reached. Save your video before continuing.');
          };
          recorder.onstop=done;
          recorder.onerror=()=>terminate('Recording was interrupted. Check the clip before saving.');
          recorder.start(4000);
          return {stop:terminate};
        } catch {
          if(recorder) recorder.onstop=recorder.onerror=recorder.ondataavailable=null;
        }
      }
      throw error('RecordingFailed');
    } catch(e) {clean();throw e;}
  }
  return {probe:(el,id,signal)=>open(el,constraints(id),signal,true),deviceKey,list,stop,side,preferred,connect,photo,record,supportsAVC,microphone,thumbnail,constraints};
})();

