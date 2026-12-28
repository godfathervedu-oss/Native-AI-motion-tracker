import * as THREE from 'three';
const V=(a=0,b=0,c=0)=>new THREE.Vector3(a,b,c), X=V(1,0,0), Y=V(0,1,0), Z=V(0,0,1);
const Q=()=>new THREE.Quaternion(), arc=(a,b)=>Q().setFromUnitVectors(a,b);
function frame(a,b){const x=a.clone().normalize(), y=b.clone().addScaledVector(x,-b.dot(x));
  if(y.lengthSq()<1e-6){const r=Math.abs(x.y)<.9?Y:Z; y.copy(r).addScaledVector(x,-r.dot(x));}
  y.normalize(); return Q().setFromRotationMatrix(new THREE.Matrix4().makeBasis(x,y,V().crossVectors(x,y)));}
const delta=(rp,rs,tp,ts)=>frame(tp,ts).multiply(frame(rp,rs).invert());
const MIX={pelvis:'Hips',spine_01:'Spine',spine_02:'Spine1',spine_03:'Spine2',neck_01:'Neck',Head:'Head'};
const PART={clavicle:'Shoulder',upperarm:'Arm',lowerarm:'ForeArm',hand:'Hand',thigh:'UpLeg',calf:'Leg',foot:'Foot',ball:'ToeBase'};
function mixamo(n){ if(MIX[n])return MIX[n]; let m=n.match(/^(\w+?)_(l|r)$/); const side=k=>k==='l'?'Left':'Right';
  if(m&&PART[m[1]])return side(m[2])+PART[m[1]];
  m=n.match(/^(thumb|index|middle|ring|pinky)_0(\d)_(l|r)$/);
  return m?side(m[3])+'Hand'+m[1][0].toUpperCase()+m[1].slice(1)+m[2]:null; }
export function createRig(scene){
  scene.updateMatrixWorld(true);
  const bones=[], by={}, rest=new Map();
  scene.traverse(o=>{if(o.isBone)bones.push(o)});
  for(const b of bones){by[b.name]=b; rest.set(b,{n:b.name,q:b.getWorldQuaternion(Q()),p:b.getWorldPosition(V()),lq:b.quaternion.clone()});}
  const at=n=>rest.get(by[n]).p, dir=(a,b)=>at(b).clone().sub(at(a)).normalize();
  for(const b of bones){const m=mixamo(b.name); if(m)b.name='mixamorig:'+m;}
  const feet=['foot_l','foot_r','ball_l','ball_r'], low=()=>Math.min(...feet.map(n=>by[n].getWorldPosition(V()).y));
  const restLow=Math.min(...feet.map(n=>at(n).y));
  function solve(p,turning){
    const j=i=>V(p[i*4],-p[i*4+1],-p[i*4+2]);
    let yaw=0; if(!turning){const h=j(23).sub(j(24)); yaw=Math.atan2(h.z,h.x);}
    const J=i=>j(i).applyAxisAngle(Y,yaw), d=(a,b)=>J(b).sub(J(a)).normalize(), mid=(a,b)=>J(a).add(J(b)).multiplyScalar(.5);
    const up=mid(11,12).sub(mid(23,24)), D={};
    D.pelvis=D.spine_01=delta(Y,X,up,d(24,23));
    const chest=D.spine_03=delta(Y,X,up,d(12,11));
    D.spine_02=D.pelvis.clone().slerp(chest,.5);
    D.Head=delta(Y,X,Y.clone().applyQuaternion(chest),d(8,7));
    D.neck_01=chest.clone().slerp(D.Head,.5);
    function limb(n1,n2,n3,a,b,c,par,sign){
      const r1=dir(n1,n2), u=d(a,b), l=d(b,c);
      const back=Z.clone().applyQuaternion(par).applyQuaternion(arc(r1.clone().applyQuaternion(par),u));
      const bend=l.clone().addScaledVector(u,-l.dot(u)), w=Math.min(1,bend.length()*1.5);
      const sec=bend.normalize().multiplyScalar(sign*w).addScaledVector(back,1-w);
      D[n1]=delta(r1,Z,u,sec);
      D[n2]=delta(dir(n2,n3),Z,l,sec.clone().applyQuaternion(arc(u,l)));
    }
    ['l','r'].forEach((s,a)=>{
      D['clavicle_'+s]=chest;
      limb('upperarm_'+s,'lowerarm_'+s,'hand_'+s,11+a,13+a,15+a,chest,1);
      const palm=delta(dir('hand_'+s,'middle_01_'+s),Z,mid(17+a,19+a).sub(J(15+a)),d(17+a,19+a));
      D['hand_'+s]=D['lowerarm_'+s].clone().slerp(palm,.6);
      limb('thigh_'+s,'calf_'+s,'foot_'+s,23+a,25+a,27+a,D.pelvis,-1);
      D['foot_'+s]=D['ball_'+s]=delta(dir('foot_'+s,'ball_'+s),Y,d(27+a,31+a),d(27+a,25+a));
    });
    return D;
  }
  /* move = {x, y} in metres from the first frame */
  function apply(p,o,move){
    const D=solve(p,o.turning), world=new Map();
    for(const b of bones){const r=rest.get(b);
      const par=world.get(b.parent)||b.parent.getWorldQuaternion(Q());
      const w=D[r.n]?D[r.n].clone().multiply(r.q):par.clone().multiply(r.lq);
      b.quaternion.copy(par.clone().invert().multiply(w)); world.set(b,w);}
    const hip=by.pelvis, t=at('pelvis').clone(); t.x+=move.x; if(!o.floor)t.y+=move.y;
    const place=()=>{hip.parent.updateWorldMatrix(true,false); hip.position.copy(hip.parent.worldToLocal(t.clone())); scene.updateMatrixWorld(true);};
    place(); if(o.floor){t.y+=restLow-low(); place();}
  }
  function clip(name,poses,fps){
    const hip=by.pelvis, times=poses.map((_,i)=>i/fps), rot=bones.map(()=>[]), pos=[];
    for(const f of poses){apply(f.p,f.o,f.move); bones.forEach((b,i)=>rot[i].push(...b.quaternion.toArray())); pos.push(...hip.position.toArray());}
    return new THREE.AnimationClip(name,-1,[new THREE.VectorKeyframeTrack(hip.uuid+'.position',times,pos),
      ...bones.map((b,i)=>new THREE.QuaternionKeyframeTrack(b.uuid+'.quaternion',times,rot[i]))]);
  }
  return {apply,clip,bones};
}
