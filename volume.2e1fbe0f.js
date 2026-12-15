/* Lesson's world-space hulls. Surfaces contain no copy and never receive input. */
(() => {
  'use strict';
  const support = typeof CSS !== 'undefined' && CSS.supports('transform-style','preserve-3d');
  const reduce = matchMedia('(prefers-reduced-motion: reduce)');
  const contrast = matchMedia('(forced-colors: active)');
  const small = matchMedia('(max-width: 540px)');
  const low = !!navigator.connection?.saveData ||
    (Number(navigator.deviceMemory) > 0 && Number(navigator.deviceMemory) <= 2) ||
    (Number(navigator.hardwareConcurrency) > 0 && Number(navigator.hardwareConcurrency) <= 2);
  // Curved corners approximated only for the side wall; the original rounded SVG face is unchanged.
  const round = (x,y,w,h,r) => [[x+r,y],[x+w-r,y],[x+w,y+r],[x+w,y+h-r],
    [x+w-r,y+h],[x+r,y+h],[x,y+h-r],[x,y+r]];
  const oval = (x,y,rx,ry,n=12) => Array.from({length:n},(_,i)=>{
    const a=(i+.5)*Math.PI*2/n;return [x+rx*Math.cos(a),y+ry*Math.sin(a)];
  });
  const part = (path,deep,material='device',z=0,tone=0) => ({path,deep,material,z,tone});
  const slab = (x,y,w,h,r,deep,material='device',z=0,tone=0) => part(round(x,y,w,h,r),deep,material,z,tone);
  const spin = (points,cx,cy,a) => points.map(([x,y])=>{
    const t=a*Math.PI/180,s=Math.sin(t),c=Math.cos(t);return[cx+(x-cx)*c-(y-cy)*s,cy+(x-cx)*s+(y-cy)*c];
  });
  const profiles = {
    calc:()=>[slab(31,15,238,304,23,.182,'device')],
    graph:()=>[slab(30,28,240,281,16,.151,'device')],
    photomath:n=>n===2?[slab(38,40,224,261,16,.139,'device')]:[
      part(spin([[52,87],[99,78],[132,79],[162,77],[197,77],[248,79],[248,252],[52,252]],150,171,-5),.053,'paper')],
    scan:()=>[slab(38,44,224,255,11,.074,'paper'),part(spin(round(45,53,214,245,9),150,170,6),.047,'paper',-.038,-.13)],
    cards:()=>[slab(35,34,230,265,17,.068,'card'),
      part(spin(round(40,39,220,260,15),150,170,-12),.047,'card',-.036,-.18),
      part(spin(round(40,39,220,260,15),150,170,12),.045,'card',-.057,-.25)],
    library:()=>[part([[39,26],[212,26],[251,65],[251,297],[39,297]],.132,'book'),slab(36,49,13,241,3,.114,'book',-.019,-.2)],
    pdfSearch:()=>[part(spin(round(38,35,198,247,12),150,159,-7),.064,'paper')],
    ai:()=>[slab(40,26,222,286,24,.14,'device',0,.06)],
    geometry:()=>[part(oval(150,248,80,15),.078,'geometry',-.022)],
    aiModels:n=>n===1?[part([[46,182],[60,147],[100,128],[137,98],[188,105],[222,140],[247,151],[258,179],[245,205],[69,205]],.107,'rack')]:
      n===2?[part([[35,146],[91,124],[162,149],[162,182],[106,205],[35,177]],.154,'rack'),slab(180,130,87,71,14,.103,'device',-.015)]:
      [part([[82,87],[138,65],[209,90],[209,232],[153,254],[80,227]],.183,'rack')],
    study:()=>[slab(37,33,226,273,16,.14,'device',0,.09)],
    smartToday:()=>[slab(38,39,224,260,19,.137,'device',0,.11)],
    examPrep:()=>[slab(41,32,218,264,14,.067,'paper'),part(spin(round(29,53,221,234,13),148,174,-12),.045,'card',-.047,-.23)],
    plan:()=>[slab(32,37,236,267,14,.107,'board',0,.04)],
    focus:()=>[slab(31,48,238,246,32,.19,'device')],
    lessonCoach:()=>[slab(43,34,214,276,17,.134,'device',0,.035)],
    changes:()=>[slab(38,36,224,266,13,.068,'paper'),part(spin(round(53,45,213,255,10),152,177,13),.05,'paper',-.044,-.22)],
    absent:()=>[part(spin(round(49,42,202,251,14),150,166,-6),.105,'device'),slab(50,129,200,137,18,.054,'card',.012,-.2)],
    tasks:()=>[slab(37,35,226,272,16,.111,'board'),slab(95,18,110,49,11,.099,'board',.014,.08)],
    notes:()=>[slab(39,44,222,258,10,.112,'book')],
    grades:()=>[slab(30,41,240,260,19,.142,'device',0,.055)],
    alerts:()=>[part(oval(150,173,123,123),.211,'clock'),slab(138,34,24,50,5,.13,'clock',-.019,-.11)],
    widget:()=>[slab(46,39,208,265,19,.104,'device'),slab(31,98,239,127,15,.067,'board',.02,.16)],
    setup:()=>[slab(33,38,234,266,18,.133,'device',0,-.045)],
    backup:()=>[part([[42,155],[149,90],[257,155],[257,259],[149,314],[42,259]],.161,'box'),slab(86,30,129,98,10,.044,'paper',-.025)],
    updates:()=>[slab(42,39,216,262,20,.154,'device')],
    wear:()=>[slab(87,5,126,334,25,.062,'band',-.04),slab(53,47,194,244,33,.214,'watch',.024)]
  };
  // Matte green, graphite, paper and brushed alloy. Different materials let a side read on a dark set.
  const palette = {
    device:[[36,45,35],[116,136,103],[18,24,19]],
    board:[[63,78,50],[162,183,130],[24,35,24]],
    paper:[[112,121,90],[194,208,155],[61,74,47]],
    card:[[73,91,55],[157,181,111],[27,45,23]],
    book:[[52,73,45],[151,173,115],[27,37,22]],
    rack:[[58,76,47],[150,183,119],[25,35,24]],
    geometry:[[44,66,34],[142,167,101],[21,32,19]],
    clock:[[54,70,50],[164,176,128],[22,31,23]],
    box:[[57,77,42],[149,177,108],[26,42,24]],
    band:[[24,39,27],[97,120,84],[13,19,15]],
    watch:[[44,58,38],[151,171,118],[17,24,17]]
  };
  const cssColor=(rgb,k) => 'rgb('+rgb.map(v=>Math.max(0,Math.min(255,Math.round(v*k)))).join(',')+')';
  const unit=x=>'calc(var(--obj) * '+Number(x.toFixed(5))+')';
  const poly=(points,mirror=false)=>'polygon('+points.map(([x,y])=>((mirror?300-x:x)/3).toFixed(3)+'% '+(y/3.44).toFixed(3)+'%').join(',')+')';
  const templates=new Map(), state=new WeakMap();
  const layer=(name)=>{ const n=document.createElement('span');n.className=name;return n; };
  function makePart(p){
    const assembly=layer('lv-part lv-material-'+p.material), rear=layer('lv-rear');
    const colors=palette[p.material];
    rear.style.clipPath=poly(p.path,true);
    rear.style.setProperty('--lv-rear-tone',cssColor(colors[0],.73+p.tone));
    rear.style.setProperty('--lv-rear-line',cssColor(colors[1],.56+p.tone*.6));
    rear.style.transform='translateZ('+unit(p.z-p.deep)+') rotateY(180deg)';
    assembly.append(rear);
    p.path.forEach(([x,y],i)=>{
      const [X,Y]=p.path[(i+1)%p.path.length], dx=X-x,dy=Y-y;
      const length=Math.hypot(dx,dy);
      const rad=Math.atan2(dy,dx), angle=rad*180/Math.PI;
      const hue=.94+p.tone+.29*Math.cos(rad-.94);
      const side=layer('lv-side');
      side.style.left=x/3+'%';
      side.style.top=y/3.44+'%';
      side.style.width=unit((length+.34)/300);
      side.style.height=unit(p.deep);
      side.style.transform='translateZ('+unit(p.z-p.deep)+') rotateZ('+angle.toFixed(3)+'deg) rotateX(90deg)';
      side.style.setProperty('--lv-rim',cssColor(colors[1],hue));
      side.style.setProperty('--lv-wall',cssColor(colors[0],hue));
      side.style.setProperty('--lv-shade',cssColor(colors[2],hue));
      assembly.append(side);
    });
    return assembly;
  }
  function template(id,step){
    const important=['photomath','aiModels'].includes(id)?step:0;
    const key=id+':'+important;
    if(!templates.has(key)){
      const profile=profiles[id]?.(important); if(!profile)return null;
      const body=layer('lv-body');
      body.setAttribute('aria-hidden','true');
      body.dataset.volumeProfile=id;
      for(const part of profile)body.append(makePart(part));
      templates.set(key,body);
    }
    return templates.get(key);
  }
  let active=null, nominee=null, gallery=null, lastScroll=-Infinity, timer=0;
  // Never query media state after writing inline transforms in compose().
  // Blink can update viewport-dependent style synchronously on those reads.
  let enabled=support&&!low&&!reduce.matches&&!contrast.matches;
  let handheld=small.matches;
  let moving=false;
  const wait=510;
  function deactivate(){
    if(!active)return;
    const node=active, s=state.get(node);
    active=null;
    if(!s)return;
    s.body?.remove();
    s.face.style.opacity='';
    node._lessonVolumeActive=false;node.classList.remove('lv-solid');
    node.removeAttribute('data-volume');
    node.style.opacity=s.alpha ?? '1';
  }
  function activate(node){
    if(!node?.isConnected||node===active||!state.has(node))return;
    deactivate();
    const s=state.get(node);
    const body=s.body||(s.body=template(s.id,s.step));
    // Only the center object has material layers. Its front is never cloned.
    node.append(body);
    node._lessonVolumeActive=true;node.classList.add('lv-solid');
    node.setAttribute('data-volume','');
    node.style.opacity='';
    s.face.style.opacity=s.alpha??'1';
    active=node;
  }
  function mount(node,id,step){
    if(!enabled||!node.firstElementChild)return;
    if(active===node)deactivate();
    gallery ||= node.closest('[data-gallery]');
    if(!profiles[id]){state.delete(node);return;}
    state.set(node,{id,step,body:null,face:node.firstElementChild,alpha:null});
  }
  const focused=()=>gallery?.dataset.expanded==='true';
  function reconcile(){
    const pending=Math.ceil(wait-(performance.now()-lastScroll));
    if(pending>0){timer=setTimeout(reconcile,pending);return;}
    timer=0;moving=false;
    function trySettle(){if(enabled&&!moving)activate(nominee);}
    if(window.requestIdleCallback)requestIdleCallback(trySettle,{timeout:320});
    else trySettle();
  }
  function scroll(){
    if(!handheld||!enabled||!nominee?.isConnected||focused())return;
    moving=true;lastScroll=performance.now();
    if(active)deactivate();
    if(!timer)timer=setTimeout(reconcile,wait);
  }
  function paint(node,alpha,distance=0){
    const s=state.get(node);
    if(!enabled||!s){node.style.opacity=alpha;return;}
    // paint runs after the gallery has attached this button, unlike mount.
    gallery ||= node.closest('[data-gallery]');
    if(handheld&&moving&&!focused()){node.style.opacity=alpha;s.alpha=alpha;nominee=node;return;}
    if(s.alpha!==alpha){
      s.alpha=alpha;
      if(node===active)s.face.style.opacity=alpha;
      else node.style.opacity=alpha;
    }
    if(distance<.5 || (focused() && node.dataset.art===gallery.dataset.sceneId)){
      nominee=node;
      if(!moving||focused())activate(node);
    }
  }
  function updateMode(){
    enabled=support&&!low&&!reduce.matches&&!contrast.matches;
    deactivate();nominee=null;
    document.querySelectorAll('.fg-artwork [data-art]').forEach(n=>n.removeAttribute('data-drawn'));
    window.dispatchEvent(new Event('resize'));
  }
  // Native touch scroll has the same flat, fast preview path as the original.
  // As it settles, the central real model participates in the snap/reveal.
  addEventListener('scroll',scroll,{passive:true});
  small.addEventListener?.('change',()=>{handheld=small.matches;});
  reduce.addEventListener?.('change',updateMode);
  contrast.addEventListener?.('change',updateMode);
  window.LessonVolume=Object.freeze({mount,paint});
})();
