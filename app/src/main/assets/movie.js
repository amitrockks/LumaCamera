'use strict';
// Finalize Chromium's single-track fragmented AVC recording and Android's
// AAC-LC frames as a seekable MP4. Encoded video stays in Blob slices.
const Movie=(()=>{
  const bytes=(...v)=>new Uint8Array(v);
  const text=s=>new TextEncoder().encode(s);
  const zero=n=>new Uint8Array(n);
  const view=b=>new DataView(b.buffer,b.byteOffset,b.byteLength);
  const read=(b,i)=>view(b).getUint32(i);
  function words(values){
    const out=zero(4*values.length),d=view(out);
    values.forEach((v,i)=>d.setUint32(i*4,v));
    return out;
  }
  const u=(...v)=>words(v);
  function join(...parts){
    const out=zero(parts.reduce((n,p)=>n+p.length,0));
    let at=0;
    for(const part of parts){out.set(part,at);at+=part.length;}
    return out;
  }
  function box(name,...parts){
    const data=join(...parts);
    return join(u(8+data.length),text(name),data);
  }
  const full=(name,...parts)=>box(name,u(0),...parts);
  function check(ok){if(!ok)throw Error('Unsupported recording layout');}
  function child(parent,type){
    for(let at=8;at+8<=parent.length;){
      const size=read(parent,at);
      check(size>=8&&at+size<=parent.length);
      if(String.fromCharCode(...parent.subarray(at+4,at+8))===type)return parent.slice(at,at+size);
      at+=size;
    }
    throw Error('Missing '+type);
  }
  const slice=async(blob,at,n)=>new Uint8Array(await blob.slice(at,at+n).arrayBuffer());
  function fragment(moof,base,samples){
    const traf=child(moof,'traf'),head=child(traf,'tfhd'),run=child(traf,'trun');
    const flags=read(run,8)&0xffffff,count=read(run,12);
    // Chromium writes explicit duration, size and moof-relative offsets.
    check((flags&0x301)===0x301 && count<=run.length/8);
    let pos=20,at=base+read(run,16);
    const first=flags&4?read(run,pos):0;
    if(flags&4)pos+=4;
    const defaults=read(head,8)&32?read(head,head.length-4):0;
    for(let i=0;i<count;i++){
      const duration=read(run,pos),size=read(run,pos+4);pos+=8;
      const f=flags&0x400?read(run,pos):i===0&&flags&4?first:defaults;
      if(flags&0x400)pos+=4;
      const offset=flags&0x800?view(run).getInt32(pos):0;
      if(flags&0x800)pos+=4;
      check(size>0);
      samples.push({at,size,duration:duration||1,offset,key:!(f&65536)});
      at+=size;
    }
    check(pos===run.length);
  }
  async function video(blob){
    let moov;
    const samples=[];
    for(let at=0;at<blob.size;){
      const header=await slice(blob,at,8),n=read(header,0);
      const type=String.fromCharCode(...header.slice(4));
      check(n>=8&&at+n<=blob.size);
      if(type==='moov')moov=await slice(blob,at,n);
      if(type==='moof')fragment(await slice(blob,at,n),at,samples);
      at+=n;
    }
    check(moov&&samples.length&&samples[0].key);
    const trak=child(moov,'trak'),mdia=child(trak,'mdia'),mdhd=child(mdia,'mdhd');
    const stsd=child(child(child(mdia,'minf'),'stbl'),'stsd');
    const scale=read(mdhd,mdhd[8]?28:20);
    const tkhd=child(trak,'tkhd');
    check(scale&&samples.every(s=>s.at+s.size<=blob.size));
    return {samples,scale,blob,stsd,transform:tkhd.slice(-44,-8),dimensions:tkhd.slice(-8)};
  }
  function audio(data){
    const samples=[];
    let config,scale,channels;
    for(let i=0;i<data.length;){
      check(data[i]===255&&(data[i+1]&246)===240);
      const rate=(data[i+2]>>2)&15,ch=((data[i+2]&1)<<2)|(data[i+3]>>6);
      const n=((data[i+3]&3)<<11)|(data[i+4]<<3)|(data[i+5]>>5);
      const h=data[i+1]&1?7:9;
      check(n>h&&i+n<=data.length&&(data[i+2]>>6)===1&&(data[i+6]&3)===0);
      const asc=(2<<11)|(rate<<7)|(ch<<3);
      check(!config||config===asc);
      config=asc;channels=ch;scale=[96000,88200,64000,48000,44100,32000,24000,22050,16000,12000,11025,8000][rate];
      samples.push({at:i+h,size:n-h,duration:1024});i+=n;
    }
    check(samples.length&&scale&&scale<65536&&channels);
    const esds=full('esds',bytes(3,25,0,2,0,4,17,64,21,0,0,0),u(128000,96000),
                    bytes(5,2,config>>8,config,6,1,2));
    const entry=box('mp4a',u(0,1,0,0,channels*65536+16,0,scale*65536),esds);
    return {samples,scale,data,stsd:full('stsd',u(1),entry)};
  }
  const matrix=u(65536,0,0,0,65536,0,0,0,1073741824);
  function track(t,id){
    const v=!!t.blob,s=t.samples;
    const durations=[],keys=[];
    for(let i=0;i<s.length;i++){
      const d=s[i].duration;
      if(durations.at(-1)===d)durations[durations.length-2]++;
      else durations.push(1,d);
      if(s[i].key)keys.push(i+1);
    }
    const runs=[];
    t.chunks.forEach((c,i)=>{if(runs.at(-2)!==c.count)runs.push(i+1,c.count,1);});
    const ctts=v&&s.some(f=>f.offset)?
      box('ctts',u(0x01000000,s.length),words(s.flatMap(f=>[1,f.offset]))):zero(0);
    const stbl=box('stbl',t.stsd,full('stts',u(durations.length/2),words(durations)),ctts,
      v?full('stss',u(keys.length),words(keys)):zero(0),
      full('stsc',u(runs.length/3),words(runs)),full('stsz',u(0,s.length),words(s.map(f=>f.size))),
      full('stco',u(t.chunks.length),words(t.chunks.map(c=>c.offset))));
    const dinf=box('dinf',full('dref',u(1),box('url ',u(1))));
    const minf=box('minf',v?box('vmhd',u(1,0,0)):full('smhd',u(0)),dinf,stbl);
    const mdia=box('mdia',full('mdhd',u(0,0,t.scale,t.ticks,0x55c40000)),
      full('hdlr',u(0),text(v?'vide':'soun'),zero(13)),minf);
    const tkhd=box('tkhd',u(3,0,0,id,0,t.ms,0,0,0,v?0:0x01000000),t.transform||matrix,t.dimensions||zero(8));
    return box('trak',tkhd,mdia);
  }
  async function finalize(blob,aac){
    const tracks=[await video(blob)];
    if(aac)tracks.push(audio(aac));
    const chunks=[];
    for(const t of tracks){
      t.ticks=0;t.chunks=[];
      let c;
      for(const s of t.samples){
        const time=t.ticks/t.scale;
        if(!c||time-c.time>=.5||(t.blob&&c.end!==s.at)){
          c={time,at:s.at,count:0,offset:0,frames:[],t};
          chunks.push(c);t.chunks.push(c);
        }
        c.count++;c.end=s.at+s.size;
        if(!t.blob)c.frames.push(t.data.subarray(s.at,c.end));
        t.ticks+=s.duration;
      }
      t.ms=Math.round(1000*t.ticks/t.scale);
    }
    const ftyp=box('ftyp',text('isom'),u(512),text('isomiso2avc1mp41'));
    const mvhd=full('mvhd',u(0,0,1000,Math.max(...tracks.map(t=>t.ms)),65536,0x01000000,0,0),matrix,zero(24),u(3));
    const movie=()=>box('moov',mvhd,...tracks.map((t,i)=>track(t,i+1)));
    const start=ftyp.length+movie().length+8;
    let offset=start;
    const payload=chunks.sort((a,b)=>a.time-b.time).map(c=>{
      c.offset=offset;
      const part=c.t.blob?c.t.blob.slice(c.at,c.end):new Blob([join(...c.frames)]);
      offset+=part.size;return part;
    });
    return new Blob([ftyp,movie(),u(offset-start+8),text('mdat'),...payload],{type:'video/mp4'});
  }
  return {finalize};
})();
