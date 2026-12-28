import * as THREE from 'three';
import {GLTFLoader} from 'three/examples/jsm/loaders/GLTFLoader.js';
import {GLTFExporter} from 'three/examples/jsm/exporters/GLTFExporter.js';
import {OrbitControls} from 'three/examples/jsm/controls/OrbitControls.js';
import {createRig} from './rig.js';
const $=id=>document.getElementById(id), say=t=>$('status').textContent=t;
const view=$('view'), renderer=new THREE.WebGLRenderer({canvas:view,antialias:true}), scene=new THREE.Scene(), cam=new THREE.PerspectiveCamera(40,1,.05,100);
scene.background=new THREE.Color(0x181a24); cam.position.set(1.2,1.4,3.6);
const orbit=new OrbitControls(cam,view); orbit.target.set(0,.95,0); orbit.update();
const sun=new THREE.DirectionalLight(0xffffff,2); sun.position.set(2,4,3);
scene.add(sun,new THREE.HemisphereLight(0xffffff,0x333344,1.5),new THREE.GridHelper(6,24,0x555577,0x333344));
let rig,model,raw=[],poses=[],live=false,clock=0,playing=true,last=0;
new GLTFLoader().load('mannequin.glb',g=>{model=g.scene; scene.add(model); rig=createRig(model);},undefined,e=>say('Mannequin failed: '+e.message));
const LINKS=[11,12,11,13,13,15,12,14,14,16,11,23,12,24,23,24,23,25,25,27,24,26,26,28,27,31,28,32];
window.onFrame=(jpg,s,t)=>{const img=new Image(); img.onload=()=>{const c=$('src'), g=c.getContext('2d');
  c.width=img.width; c.height=img.height; g.drawImage(img,0,0); g.lineWidth=4;
  if(s)for(let k=0;k<LINKS.length;k+=2){const a=LINKS[k]*2,b=LINKS[k+1]*2; g.strokeStyle=s.w[LINKS[k+1]*4+3]>.5?'#3f6':'#f44';
    g.beginPath(); g.moveTo(s.v[a]*c.width,s.v[a+1]*c.height); g.lineTo(s.v[b]*c.width,s.v[b+1]*c.height); g.stroke();}};
  img.src='data:image/jpeg;base64,'+jpg;
  if(s){raw.push({t,p:s.w,x:s.x,y:s.y,k:s.k}); if(rig&&live){const o=opts(); rig.apply(s.w,o,movement(raw[raw.length-1],raw[0],o));} say(`Tracking ${t.toFixed(1)}s, ${raw.length} frames`);}
  else say('No person in view');};
const opts=()=>({turning:$('turning').checked,floor:$('floor').checked,travel:$('travel').checked});
const movement=(s,f,o)=>o.travel?{x:(s.x-f.x)*s.k*($('mirror').checked?-1:1),y:(f.y-s.y)*s.k}:{x:0,y:0};
function mirrored(p){const out=p.slice(); const swap=i=>i===0?0:i<7?(i<4?i+3:i-3):i%2?i+1:i-1;
  for(let i=0;i<33;i++){const j=swap(i); for(let k=0;k<4;k++)out[i*4+k]=p[j*4+k]*(k?1:-1);} return out;}
function build(){
  if(live||raw.length<2){poses=[];return;}
  const fps=+$('fps').value, t0=raw[0].t, n=Math.floor((raw[raw.length-1].t-t0)*fps)+1, o=opts();
  let a=0; const even=[];
  for(let i=0;i<n;i++){const t=t0+i/fps; while(a<raw.length-2&&raw[a+1].t<t)a++;
    const s=raw[a], e=raw[a+1], u=Math.min(1,Math.max(0,(t-s.t)/(e.t-s.t||1))), mix=(x,y)=>x+(y-x)*u;
    even.push({p:s.p.map((v,k)=>mix(v,e.p[k])),x:mix(s.x,e.x),y:mix(s.y,e.y),k:mix(s.k,e.k)});}
  /* bridge hidden joints from the nearest frames that saw them */
  for(let j=0;j<33;j++){let prev=-1;
    for(let i=0;i<=n;i++){ if(i<n&&even[i].p[j*4+3]<.5)continue;
      for(let h=prev+1;h<i;h++)for(let k=0;k<3;k++){const A=prev<0?null:even[prev].p[j*4+k], B=i<n?even[i].p[j*4+k]:null;
        if(A!==null||B!==null)even[h].p[j*4+k]=A===null?B:B===null?A:A+(B-A)*(h-prev)/(i-prev);}
      prev=i;}}
  const sig=+$('smooth').value*fps/30, R=Math.ceil(sig*2);
  const avg=(i,get)=>{let s=0,w=0; for(let d=-R;d<=R;d++){const f=even[i+d]; if(!f)continue; const g=sig?Math.exp(-d*d/(2*sig*sig)):1; s+=get(f)*g; w+=g;} return s/w;};
  const sm=even.map((_,i)=>({p:even[0].p.map((_,k)=>avg(i,f=>f.p[k])),x:avg(i,f=>f.x),y:avg(i,f=>f.y),k:avg(i,f=>f.k)}));
  poses=sm.map(s=>({p:$('mirror').checked?mirrored(s.p):s.p,o,move:movement(s,sm[0],o)}));
  for(const id of ['seek','in','out'])$(id).max=n-1;
}
function fresh(){build(); if(poses.length){$('in').value=0; $('out').value=poses.length-1; clock=0; playing=true;}}
const start=()=>{raw=[];poses=[];};
$('video').onclick=()=>{start(); live=false; Android.video(+$('from').value||0,+$('to').value||0,+$('rot').value);};
$('back').onclick=()=>{start(); live=true; Android.live(false);};
$('front').onclick=()=>{start(); live=true; Android.live(true);};
$('stop').onclick=()=>Android.stop();
window.onDone=msg=>{live=false; fresh(); say(msg||`${raw.length} frames tracked. Preview is playing.`);};
for(const id of ['smooth','travel','turning','floor','mirror','fps'])$(id).onchange=build;
$('play').onclick=()=>{playing=!playing; $('play').textContent=playing?'Pause':'Play';};
$('seek').oninput=()=>{playing=false; $('play').textContent='Play'; clock=$('seek').value/+$('fps').value;};
const range=()=>[+$('in').value,Math.max(+$('in').value,+$('out').value)];
$('export').onclick=()=>{
  if(!poses.length)return say('Track something first'); const [a,b]=range(); if(b-a<1)return say('Trim range is too short');
  say('Building GLB'); const name=$('name').value||'capture', clip=rig.clip(name,poses.slice(a,b+1),+$('fps').value);
  new GLTFExporter().parse(model,buf=>{const r=new FileReader(); r.onload=()=>Android.save(name+'.glb',r.result.split(',')[1]); r.readAsDataURL(new Blob([buf]));},
    e=>say('Export failed: '+e.message),{binary:true,animations:[clip]});
};
window.say=say;
renderer.setAnimationLoop(now=>{
  const dt=Math.min(.1,(now-last)/1000); last=now;
  if(poses.length){const fps=+$('fps').value,[a,b]=range(); if(playing)clock+=dt*+$('speed').value;
    let i=Math.floor(clock*fps); if(i<a||i>b){i=a; clock=a/fps;}
    rig.apply(poses[i].p,poses[i].o,poses[i].move); $('seek').value=i; $('time').textContent=(i/fps).toFixed(1)+'s';}
  const w=view.clientWidth,h=view.clientHeight; if(view.width!==Math.floor(w*devicePixelRatio)){renderer.setPixelRatio(devicePixelRatio); renderer.setSize(w,h,false); cam.aspect=w/h; cam.updateProjectionMatrix();}
  renderer.render(scene,cam);
});
