/* Lesson on-object surfaces. Pure counterpart of the mesh vertex shader:
   same up-positive rotation, CSS-pixel centers and q.z focal denominator. */
(() => {
  'use strict';
  const rad=Math.PI/180;
  const clamp=(n,a,b)=>Math.max(a,Math.min(b,n));
  const lerp=(a,b,k)=>a+(b-a)*k;
  const smooth=(x,a,b)=>{const t=clamp((x-a)/(b-a),0,1);return t*t*(3-2*t);};
  function rotation({yaw=0,pitch=0,roll=0}){
    const y=yaw*rad,x=-pitch*rad,z=-roll*rad,c=Math.cos,s=Math.sin;
    const cy=c(y),sy=s(y),cx=c(x),sx=s(x),cz=c(z),sz=s(z);
    return [cy*cz+sy*sx*sz,cx*sz,-sy*cz+cy*sx*sz,
      -cy*sz+sy*sx*cz,cx*cz,sy*sz+cy*sx*cz,sy*cx,-sx,cy*cx];
  }
  const turn=([x,y,z],r)=>[r[0]*x+r[3]*y+r[6]*z,r[1]*x+r[4]*y+r[7]*z,r[2]*x+r[5]*y+r[8]*z];
  const sum=(x,y,k=1)=>x.map((v,i)=>v+y[i]*k);
  const length=a=>Math.hypot(...a);
  function point(item,p){
    const [x,y,z]=turn(p,rotation(item)),k=1-z*Math.min(.5,item.size/1100);
    return [item.x+x*item.size/k,item.y-y*item.size/k,k];
  }
  function plane(item,def,pixelsW,pixelsH){
    if(!item||item.size<=0||!(pixelsW>0&&pixelsH>0))return null;
    const pose=def.reference==='entry'&&item.entry?{...item,...item.entry}:item;
    const r=rotation(pose),focal=Math.min(.5,item.size/1100);
    const O=turn(def.origin,r), U=turn(def.right.map(x=>x/pixelsW),r), V=turn(def.down.map(x=>x/pixelsH),r);
    const coeff=([X,Y,Z],base=0)=>{
      const W=base-focal*Z;
      return [item.x*W+item.size*X,item.y*W-item.size*Y,0,W];
    };
    const a=coeff(U),b=coeff(V),c=coeff(O,1);
    const pts=[[0,0],[pixelsW,0],[pixelsW,pixelsH],[0,pixelsH]].map(([u,v])=>{
      const k=c[3]+a[3]*u+b[3]*v;
      return [(c[0]+a[0]*u+b[0]*v)/k,(c[1]+a[1]*u+b[1]*v)/k,k];
    });
    const area=pts.reduce((n,p,i)=>{const q=pts[(i+1)%4];return n+p[0]*q[1]-p[1]*q[0];},0)/2;
    if(!(area>0.5)||pts.some(p=>p[2]<.2||!p.every(Number.isFinite)))return null;
    const matrix=[...a,...b,0,0,1,0,...c].map(x=>Number(x.toFixed(8)));
    return {matrix,corners:pts.map(([x,y])=>[x,y]),area};
  }
  const rect=(x,y,z,w,h,finish='glass',width=280,height=238)=>({
    origin:[x,y,z],right:[w,0,0],down:[0,-h,0],finish,width,height
  });
  const around=(cx,cy,z,w,h,rotate,finish)=>{
    const a=rotate*rad,s=Math.sin(a),c=Math.cos(a),q=rect(0,0,z,w,h,finish);
    q.right=[w*c,w*s,0];q.down=[h*s,-h*c,0];
    q.origin=sum(sum([cx,cy,z],q.right,-.5),q.down,-.5);return q;
  };
  const projectionCenter=p=>sum(sum(p.origin,p.right,.5),p.down,.5);
  const centerAt=(p,item)=>point(item,projectionCenter(p));
  const shells={
    calc:{main:rect(-.31,.408,.171,.62,.821,'keys'),
      case:{...rect(-.371,.469,0,.742,.938,'case',430,550),flatOnly:true},
      display:rect(-.291,.396,.146,.584,.183,'lcd',360,116),
      keypad:rect(-.304,.1775,.174,.608,.585,'keys',360,330),
      frame:{yaw:-3,pitch:-1,roll:0,focus:[0,0,.163],sizeByWidth:1.18,sizeByHeight:1.13,sizeByHeightTall:.90,maxSize:800}},
    graph:{main:rect(-.386,.356,.141,.772,.434,'glass',440,241),
      frame:{sizeByWidth:1.0,sizeByHeightTall:1.02}},
    photomath:{main:rect(-.19,.188,.25,.42,.36,'glass')},
    scan:{main:rect(-.278,.269,.169,.556,.374,'glass')},
    cards:{main:around(.011,.044,.114,.498,.432,-4,'card'),
      frame:{sizeByWidth:1.50,sizeByHeightTall:1.08}},
    library:{main:around(.07,.339,.174,.447,.585,6,'paper')},
    pdfSearch:{main:rect(-.235,.338,.065,.449,.676,'paper')},
    ai:{main:around(.105,-.014,.166,.52,.25,-5,'card')},
    aiModels:{main:rect(-.302,.299,.154,.604,.598,'metal')},
    study:{main:rect(-.306,.072,.115,.612,.376,'glass')},
    smartToday:{main:rect(-.243,.242,.13,.486,.484,'dial')},
    examPrep:{main:rect(-.264,.319,.078,.528,.611,'paper')},
    plan:{main:rect(-.294,.263,.107,.588,.577,'paper')},
    focus:{main:rect(-.246,.198,.145,.492,.455,'dial')},
    lessonCoach:{main:rect(-.351,.306,.131,.702,.426,'glass')},
    changes:{main:rect(-.244,.291,.176,.488,.516,'dial')},
    absent:{main:rect(-.266,.127,.193,.53,.389,'metal')},
    tasks:{main:rect(-.293,.358,.095,.586,.701,'paper')},
    notes:{main:rect(-.238,.345,.127,.484,.65,'paper')},
    grades:{main:rect(-.267,.195,.113,.534,.33,'glass')},
    alerts:{main:rect(-.221,.162,.133,.442,.419,'dial')},
    widget:{main:rect(-.304,.204,.181,.608,.265,'card',470,175)},
    setup:{main:rect(-.27,.321,.115,.54,.657,'glass')},
    backup:{main:rect(-.35,-.019,.269,.70,.309,'metal',445,186)},
    updates:{main:rect(-.331,-.154,.225,.662,.251,'metal',445,181)},
    wear:{main:rect(-.208,.273,.158,.416,.505,'glass')},
    geometry:{main:{...rect(-.36,-.185,.39,.72,.431,'metal',310,186),reference:'entry'},
      frame:{yaw:-8,pitch:-12,roll:0,focus:[0,-.112,.14],sizeByWidth:1.08,sizeByHeight:.96,maxSize:690}}
  };
  const geometrySide={
    ...shells.geometry,side:true,
    main:{...rect(.25,.108,.32,.72,.431,'metal',310,186),reference:'entry'},
    frame:{yaw:-8,pitch:-9,roll:0,focus:[.24,-.032,.17],sizeByWidth:1.08,
      sizeByHeight:.93,maxSize:690,witness:[[-.39,-.414,.19],[.39,-.414,.19],[0,.425,.11]]}
  };
  shells.geometry.frame.witness=[[-.39,-.414,.2],[.39,-.414,.2],[0,.425,.11]];
  const framed=new WeakMap();
  function definition(id,width=0,height=0){
    const external=window.LessonCockpitCameraPlanes?.[id]||window.LessonCockpitStudyPlanes?.[id]||
      window.LessonCockpitLifePlanes?.[id]||window.LessonCockpitGeometryPlanes?.[id];
    if(external)return external;
    if(id==='geometry'&&width>=510&&height>0&&height<=420&&width>height*1.27)return geometrySide;
    return shells[id]||null;
  }
  function controlPoints(spec){
    return Object.values(spec).filter(p=>p?.origin&&!p.flatOnly).flatMap(p=>[
      p.origin,sum(p.origin,p.right),sum(p.origin,p.down),sum(sum(p.origin,p.right),p.down)
    ]);
  }
  function range(points){
    const l=Math.min(...points.map(p=>p[0])),r=Math.max(...points.map(p=>p[0]));
    const t=Math.min(...points.map(p=>p[1])),b=Math.max(...points.map(p=>p[1]));
    return {l,r,t,b,w:r-l,h:b-t};
  }
  function fitFrame(spec,w,h){
    let bySize=framed.get(spec);
    if(!bySize){bySize=new Map();framed.set(spec,bySize);}
    const key=w+':'+h;
    if(bySize.has(key))return bySize.get(key);
    if(bySize.size>10)bySize.clear();
    const main=spec.main,f=spec.frame||{};
    const wide=h>=470;
    const wanted=Math.min(w*(f.sizeByWidth??.90/length(main.right)),
      h*((wide?f.sizeByHeightTall:undefined)??f.sizeByHeight??.82/length(main.down)),f.maxSize??970);
    const target={x:0,y:0,size:wanted,yaw:f.yaw??-5,pitch:f.pitch??-2,roll:f.roll??0};
    const coordinates=controlPoints(spec).concat(f.witness||[]);
    const inset=Math.min(10,Math.max(5,w*.02),h*.035);
    for(let j=0;j<4;j++){
      const box=range(coordinates.map(p=>point(target,p)));
      const cap=Math.min(1,(w-2*inset)/box.w,(h-2*inset)/box.h);
      if(cap>.999)break;
      target.size*=cap*.998;
    }
    const bounds=range(coordinates.map(p=>point(target,p)));
    const focus=point(target,f.focus??projectionCenter(main));
    target.x=clamp(w*.5-focus[0],inset-bounds.l,w-inset-bounds.r);
    target.y=clamp(h*.5-focus[1],inset-bounds.t,h-inset-bounds.b);
    bySize.set(key,target);
    return target;
  }
  function frame(item,spec,width,height,zoom=1){
    if(!spec||width<1||height<1)return item;
    // Geometry, mounting-point and rear-shutter bounds are fitted once for
    // this stage size. Live projection never reads layout for pointer motion.
    const target=fitFrame(spec,width,height);
    const turnProgress=smooth(zoom,.04,.76),inProgress=smooth(zoom,.29,1);
    const entry={yaw:lerp(item.yaw,target.yaw,turnProgress),
      pitch:lerp(item.pitch,target.pitch,turnProgress),roll:lerp(item.roll,target.roll,turnProgress)};
    return {...item,...entry,size:lerp(item.size,target.size,inProgress),entry,
      x:lerp(item.x,target.x,inProgress),y:lerp(item.y,target.y,inProgress)};
  }
  function flat(spec,width,height,id){
    const form=spec.main,cone=id==='geometry',side=!!spec.side;
    const shallow=['widget','backup','updates'].includes(id);
    const requested=Math.min(width*(cone?(side?.38:.87):shallow?.94:.81)/length(form.right),
      height*(cone?.45:.75)/length(form.down),850);
    const bounds=range(controlPoints(spec)),mx=4,my=5;
    const k=Math.min(requested,(width-2*mx)/bounds.w,(height-2*my)/bounds.h);
    const target={x:0,y:0,size:k,yaw:0,pitch:0,roll:0};
    const c=centerAt(form,target);
    target.x=clamp(width*(side?.70:.5)-c[0],mx-k*bounds.l,width-mx-k*bounds.r);
    target.y=clamp(height*(cone&&!side?.623:.5)-c[1],my+k*bounds.b,height-my+k*bounds.t);
    return target;
  }
  function frontRect(d){
    return {...d,origin:[d.origin[0],d.origin[1],0],right:[length(d.right),0,0],down:[0,-length(d.down),0]};
  }
  window.LessonCockpit=Object.freeze({point,plane,definition,frame,flat,frontRect,length,rotation});
})();
