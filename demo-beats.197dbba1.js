(() => {
  'use strict';
  const gallery = document.querySelector('[data-gallery]');
  if (!gallery || typeof Element.prototype.animate !== 'function') return;
  // When this runtime is present it is the sole animation driver inside the SVG.
  gallery.setAttribute('data-demo-beats','');
  const en = document.documentElement.lang === 'en';
  const reduce = matchMedia('(prefers-reduced-motion: reduce)');
  const svgNS = 'http://www.w3.org/2000/svg';
  const ease = 'cubic-bezier(.2,.7,.2,1)';
  let run = null, serial = 0;
  const pick = (root, selector) => root.querySelector(selector);
  const all = (root, selector) => [...root.querySelectorAll(selector)];
  const matching = (root, test) => all(root, 'text').find(node => test((node.getAttribute('data-fg-word')||node.textContent).trim()));
  function layer(kind, attrs = {}) {
    const node = document.createElementNS(svgNS, kind);
    for (const [key, value] of Object.entries(attrs)) node.setAttribute(key, value);
    node.setAttribute('aria-hidden', 'true');
    node.style.pointerEvents = 'none';
    return node;
  }
  function clear() {
    if (!run) return;
    for (const animation of run.animations) animation.cancel();
    for (const dispose of run.disposers.reverse()) dispose();
    run = null;
  }
  function style(node, values) {
    if (!node) return;
    for (const [key, value] of Object.entries(values)) {
      const old = node.style.getPropertyValue(key);
      const priority = node.style.getPropertyPriority(key);
      run.disposers.push(() => {
        if (old) node.style.setProperty(key, old, priority);
        else node.style.removeProperty(key);
      });
      node.style.setProperty(key, value);
    }
  }
  function play(node, keyframes, duration, delay = 0, easing = ease) {
    if (!node) return null;
    const animation = node.animate(keyframes, {duration, delay, easing, fill:'backwards'});
    run.animations.push(animation);
    return animation;
  }
  function once(animation, dispose) {
    if (!animation) return;
    run.disposers.push(dispose);
    animation.finished.then(dispose, () => {});
  }
  function slide(node, delay = 0, y = 11) {
    if (!node) return;
    style(node, {'animation-name':'none'});
    play(node, [{opacity:0,translate:'0 '+y+'px'},{opacity:1,translate:'0 0'}], 285, delay);
  }
  function pulse(node, delay = 0) {
    if (!node) return;
    style(node, {'animation-name':'none','transform-box':'fill-box','transform-origin':'center'});
    play(node, [{opacity:.7,scale:'.93'},{opacity:1,scale:'1.075',offset:.58},{scale:'1'}], 310, delay);
  }
  function turn(node, delay = 0) {
    if (!node) return;
    style(node, {'animation-name':'none','transform-box':'fill-box','transform-origin':'left center'});
    play(node, [{opacity:.35,rotate:'y -48deg'},{opacity:1,rotate:'y 0deg'}], 470, delay);
  }
  function sweep(node, delay = 0) {
    if (!node) return;
    style(node, {'animation-name':'none',opacity:'0'});
    play(node, [
      {opacity:0,translate:'0 -22px'},
      {opacity:.95,translate:'0 0',offset:.18},
      {opacity:.88,translate:'0 97px',offset:.8},
      {opacity:0,translate:'0 111px'}
    ], 430, delay, 'linear');
  }
  function plot(node, face) {
    if (!node) return;
    const id = 'lesson-beat-'+(++serial);
    const defs = layer('defs'), clip = layer('clipPath', {id,clipPathUnits:'userSpaceOnUse'});
    const shutter = layer('rect', {x:0,y:0,width:300,height:344});
    clip.append(shutter); defs.append(clip); face.prepend(defs);
    const original = node.getAttribute('clip-path');
    node.setAttribute('clip-path','url(#'+id+')');
    style(node, {'animation-name':'none','stroke-dasharray':'none'});
    style(shutter, {'transform-box':'fill-box','transform-origin':'left center'});
    once(play(shutter, [{scale:'0 1'},{scale:'1 1'}], 560, 40, 'linear'), () => {
      if (original === null) node.removeAttribute('clip-path');
      else node.setAttribute('clip-path', original);
      defs.remove();
    });
  }
  function ring(root, delay = 0) {
    const value = pick(root,'circle[pathLength][stroke-dasharray]');
    if (!value) return;
    style(value, {'transform-box':'fill-box','transform-origin':'center'});
    play(value, [{opacity:.3,rotate:'-28deg'},{opacity:1,rotate:'2deg',offset:.82},{rotate:'0deg'}], 440, delay);
  }
  // The real answer stays in the SVG, so hit targets and meaning never wait.
  // An aria-hidden copy rolls briefly over it, then gives way to the final value.
  function number(node, prior, delay = 0) {
    if (!node || !prior.length) return;
    const elapsed = 145 * prior.length;
    play(node, [{opacity:0,translate:'0 5px'},{opacity:0,offset:.64},{opacity:1,translate:'0 0'}], elapsed+130, delay);
    for (const [i,value] of prior.entries()) {
      const clone = node.cloneNode(true);
      clone.removeAttribute('id');
      clone.setAttribute('aria-hidden','true');
      clone.style.pointerEvents='none';
      clone.style.opacity='0';
      clone.textContent=value;
      node.after(clone);
      const anim=play(clone, [{opacity:0,translate:'0 6px'},{opacity:1,translate:'0 0',offset:.2},{opacity:1,offset:.69},{opacity:0,translate:'0 -5px'}],145,delay+145*i,'linear');
      once(anim,()=>clone.remove());
    }
  }
  function timer(root) {
    const value = matching(root, words=>/^\d\d:\d\d$/.test(words));
    if (!value) return;
    const [min,sec] = value.textContent.trim().split(':').map(Number);
    const t = min*60+sec;
    const time = v => String(Math.floor(v/60)).padStart(2,'0')+':'+String(v%60).padStart(2,'0');
    ring(root);
    number(value,[time(t+2),time(t+1)],90);
  }
  function reply(node, root, x = 68, y = 212) {
    if (!node) return;
    const dots = layer('g',{'data-lesson-reply':''});
    for (let i=0;i<3;i++)dots.append(layer('circle',{cx:x+i*14,cy:y,r:3.5,fill:'#bced8f'}));
    root.append(dots);dots.style.opacity='0';
    const anim = play(dots,[{opacity:0},{opacity:1,offset:.21},{opacity:.8,offset:.73},{opacity:0}],350,0,'linear');
    for (const [i,dot] of [...dots.children].entries())
      play(dot,[{translate:'0 0'},{translate:'0 -4px'},{translate:'0 0'}],205,i*60);
    once(anim,()=>dots.remove());
    slide(node,245,-6);
  }
  function apply(id, step, root, face) {
    const q = selector => pick(root,selector);
    const qa = selector => all(root,selector);
    const words = match => matching(root, match);
    const primary = q('.fg-slot,.fg-page,.fg-speech,.fg-cloud,.fg-pop') || q('text.fg-bold');
    switch(id){
      case 'scan':
      case 'photomath': {
        sweep(q('.fg-scan'),25);
        if(step===1){
          const result=id==='scan' ? q('rect[x="49"][y="111"]') : q('.fg-slot');
          if(id==='scan')pulse(result,260);else slide(result,245,8);
          if(id==='scan')slide(words(v=>v==='Добавить 1'),295,6);
        } else if(step===2)slide(primary,70,-6);
        else if(id==='photomath')pulse(words(v=>v==='3x + 6 = 18'),85);
        break;
      }
      case 'graph':
        if(step){
          plot(q('path.fg-draw'),face);
          const labels=qa('text').slice(step===1?-2:-3);
          labels.forEach((node,i)=>slide(node,340+i*50,8));
        } else pulse(words(v=>v==='Построить'),25);
        break;
      case 'cards':
        // The outer gallery owns the card turn; only its physical face contents settle here.
        slide(qa('text').at(-1),step?205:45,-7);
        if(step===2)pulse(q('path.fg-draw'),230);
        break;
      case 'grades':
        qa('.fg-fill').forEach((bar,i)=>{
          style(bar,{'animation-name':'none','transform-box':'fill-box','transform-origin':'center bottom'});
          play(bar,[{opacity:.5,scale:'1 .05'},{opacity:1,scale:'1 1'}],334,i*57);
        });
        if(step)number(words(v=>v==='9,0'),[en?'8.5':'8,5'],164);
        else slide(words(v=>v==='8,5'),155,7);
        break;
      case 'plan': case 'focus': case 'wear': case 'widget': case 'alerts': case 'setup': {
        const ticking = {plan:[1],focus:[0,2],wear:[0],widget:[1,2],alerts:[1],setup:[1]}[id];
        if(ticking?.includes(step))timer(root);
        else slide(primary,40,8);
        if(id==='wear')pulse(q('circle[cx="150"][cy="69"]'),140);
        break;
      }
      case 'ai':
        if(step)reply(qa('.fg-pop')[1],root,68,216);
        else slide(primary,55);
        break;
      case 'lessonCoach':
        if(step===1)reply(q('.fg-speech'),root,86,215);
        else if(step===2)turn(q('.fg-page'),65);
        else slide(qa('text').at(-1),65);
        break;
      case 'library': case 'pdfSearch': case 'notes': case 'examPrep':
        if(q('.fg-page'))turn(q('.fg-page'),50);
        else {
          slide(primary,40,8);
          if(id==='pdfSearch' && step===0)pulse(words(v=>v==='медиана'),190);
          if(id==='pdfSearch' && step===1)pulse(words(v=>v==='1'),180);
          if(id==='examPrep' && step===1)slide(words(v=>v==='12 см²'),130,-7);
        }
        break;
      case 'smartToday': case 'tasks':
        qa('path.fg-draw').slice(0,5).forEach((node,i)=>pulse(node,65+i*43));
        slide(primary,80,-7);
        break;
      case 'study':
        if(!step){ring(root,10);pulse(words(v=>v==='15'),130);}
        else slide(primary,35,9);
        break;
      case 'updates':
        if(step===1)ring(root);else if(step===2)turn(primary,40);else slide(primary,40);
        break;
      case 'changes':
        slide(primary,30,9);
        if(step===1)number(words(v=>v==='Кабинет 205'),[en?'Room 312':'Кабинет 312'],125);
        break;
      case 'backup': case 'aiModels': case 'absent':
        slide(primary,45,14);
        break;
      case 'calc':
        if(step===1)number(words(v=>v==='12 × 3'),['(8 + 4) × 3'],50);
        else if(step===2)number(words(v=>v==='36'),['12 × 3'],55);
        else pulse(primary,45);
        break;
      case 'geometry':
        // Do not transform the draggable cone or its mounted controls.
        slide(qa('text').at(-1),40,-4);
        break;
      default:
        slide(primary,40);
    }
  }
  gallery.addEventListener('lesson:beat', event => {
    const {phase,id,step,face} = event.detail || {};
    if (phase!=='close' && run && run.face===face && run.id===id && run.step===step) return;
    clear();
    if ((phase !== 'reveal' && phase !== 'step') || reduce.matches || document.hidden ||
        gallery.hasAttribute('data-live') || !face?.isConnected || !gallery.contains(face)) return;
    const object = pick(face,'.fg-object');
    if (!object) return;
    run = {animations:[],disposers:[],face,id,step};
    apply(id, Number(step), object, face);
    if (!run.animations.length) slide(all(object,'text').at(-1),55);
  });
  reduce.addEventListener('change',clear);
  document.addEventListener('visibilitychange',()=>{if(document.hidden)clear();});
})();
