(() => {
  'use strict';
  const story = document.querySelector('[data-story]');
  if (!story) return;
  const track = story.querySelector('.demo-track');
  const rail = track.querySelector('.device-rail');
  const stage = rail.querySelector('[data-stage]');
  const camera = stage.querySelector('.scroll-tilt');
  const titlePlane = stage.querySelector('.reel-word');
  const caption = rail.querySelector('.caption');
  const mainView = stage.querySelector('.motion-window');
  const phone = stage.querySelector('[data-phone]');
  const chassis = phone.closest('.phone-wrap');
  const picker = story.querySelector('.picker');
  const buttons = [...picker.querySelectorAll('[data-scene-button]')];
  const announcer = story.querySelector('#selection-announcer');
  const english = document.documentElement.lang === 'en';
  const media = english ? {
    before: ['01 / 03','Before class','09:00 / Biology','Biology is next.','09:00, room 204. See what’s on your timetable at a glance in Today.'],
    active: ['02 / 03','In class','Next / Algebra','Biology is in progress.','Demo: follow the countdown. Swipe up three times for the exit menu.'],
    after: ['03 / 03','Schedule excerpt','09:55 / Algebra','Algebra is next.','Algebra starts at 09:55. This web demo shows an excerpt of the Today screen.'],
  } : {
    before: ['01 / 03','Перед уроком','09:00 / Биология','Следующая — биология.','В 09:00, кабинет 204. На экране «Сегодня» сразу видно расписание.'],
    active: ['02 / 03','Во время урока','Дальше / Алгебра','Биология уже идёт.','Демо: видно, сколько до звонка. Три свайпа вверх — меню выхода.'],
    after: ['03 / 03','Фрагмент расписания','09:55 / Алгебра','Дальше — алгебра.','Алгебра в 09:55. В веб-демо показан фрагмент экрана «Сегодня».'],
  };
  const fields = ['number','context','detail','title','caption'].map(id => document.getElementById('scene-' + id));
  const screens = [...phone.querySelectorAll('img')];
  const reduce = matchMedia('(prefers-reduced-motion: reduce)');
  const fine = matchMedia('(hover:hover) and (pointer:fine)');
  const desktopReel = matchMedia('(min-width:48rem) and (hover:hover) and (pointer:fine)');
  const shots = new Map([...story.querySelectorAll('.chapter-shot')].map((node, i) => [
    node, {device:node.querySelector('.chapter-phone'), strength:i===1 ? .56 : 1}
  ]));
  const archive = document.querySelector('.fg-archive');
  const activeShots = new Set();
  let heroInView = false;
  const observer = 'IntersectionObserver' in window ? new IntersectionObserver(entries => {
    if (reduce.matches) return;
    for (const entry of entries) {
      if (entry.target === track) heroInView = entry.isIntersecting;
      else if (entry.isIntersecting) activeShots.add(entry.target);
      else activeShots.delete(entry.target);
    }
    listenForScroll();
    schedule();
  }, {rootMargin:'12px 0px'}) : null;
  let frame = 0, hoverFrame = 0, inset = 12, railHeight = 0, geometryDirty = true, manualScrollY = null;
  // Pointer events update a destination only. One continuous damped spring
  // carries its velocity through quick changes and eases back on leave.
  let pointerSample = null, hoverTime = 0;
  const turnX = {value:0, velocity:0, target:0}, turnY = {value:0, velocity:0, target:0};
  let centered = false, scrolling = false, lastProgress = NaN, lastMain = NaN;
  const clamp = value => Math.max(-1, Math.min(1, value));
  function scene(sceneKey, manual = true) {
    if (!Object.hasOwn(media, sceneKey)) return;
    const order=['before','active','after'];
    const changed = stage.dataset.scene !== sceneKey;
    const direction=Math.sign(order.indexOf(sceneKey)-order.indexOf(stage.dataset.scene))||1;
    stage.dataset.scene = sceneKey;
    if(changed && manual && !reduce.matches && typeof chassis.animate==='function'){
      chassis.getAnimations().forEach(a=>a.cancel());
      chassis.animate([{rotate:'y 0deg',scale:'1'},{rotate:'y '+(direction*16)+'deg',scale:'.975',offset:.33},{rotate:'y '+(direction*-4)+'deg',scale:'1.024',offset:.73},{rotate:'y 0deg',scale:'1'}],{duration:430,easing:'cubic-bezier(.27,.72,.25,1)'});
    }
    if(changed && !reduce.matches && typeof caption.animate==='function') {
      caption.getAnimations().forEach(a=>a.cancel());
      caption.animate([{opacity:.4,transform:'translateY(5px)'},{opacity:1,transform:'translateY(0)'}],{duration:240,easing:'ease-out'});
    }
    media[sceneKey].forEach((value, index) => { fields[index].textContent = value; });
    for (const screen of screens) screen.classList.toggle('visible', screen.id === 'screen-' + sceneKey);
    for (const button of buttons) button.setAttribute('aria-pressed', String(button.dataset.sceneButton === sceneKey));
    if (manual) {
      manualScrollY = window.scrollY;
      announcer.textContent = media[sceneKey][3] + ' ' + media[sceneKey][4];
    }
  }
  picker.hidden = false;
  for (const button of buttons) button.addEventListener('click', () => scene(button.dataset.sceneButton));
  picker.addEventListener('keydown', event => {
    const index = buttons.indexOf(event.target);
    const keys = {ArrowLeft:-1, ArrowRight:1};
    if (index < 0 || (!Object.hasOwn(keys,event.key) && event.key !== 'Home' && event.key !== 'End')) return;
    event.preventDefault();
    const next = event.key === 'Home' ? 0 : event.key === 'End' ? buttons.length - 1 : (index + keys[event.key] + buttons.length) % buttons.length;
    buttons[next].focus({preventScroll:true});
    scene(buttons[next].dataset.sceneButton);
  });
  function position(node, height) {
    const bounds = node.getBoundingClientRect();
    if (bounds.bottom <= 0 || bounds.top >= height) return null;
    return clamp(((bounds.top + bounds.bottom) / 2 - height / 2) / (height * .63));
  }
  function hasVisibleMotion(){
    return !observer || heroInView || (activeShots.size > 0 && archive?.open !== false);
  }
  function listenForScroll(){
    const enabled = !reduce.matches && hasVisibleMotion();
    if(enabled === scrolling)return;
    scrolling = enabled;
    if(enabled)addEventListener('scroll', schedule, {passive:true});
    else removeEventListener('scroll', schedule);
  }
  function render() {
    frame = 0;
    const height = window.innerHeight;
    if (geometryDirty) {
      const availableHeight = window.visualViewport?.height || height;
      const measured = rail.getBoundingClientRect().height;
      const next = availableHeight >= 515 && measured <= availableHeight - 26;
      const nextInset = Math.max(12, (availableHeight - measured) / 2);
      railHeight = Math.round(measured);
      if(track.dataset.centered !== String(next))track.dataset.centered = String(next);
      if(!track.style.getPropertyValue('--center-inset') || nextInset !== inset)
        track.style.setProperty('--center-inset', nextInset.toFixed(2) + 'px');
      centered = next;
      inset = nextInset;
      geometryDirty = false;
      lastProgress = lastMain = NaN;
    }

    // Read visible geometry as one batch before writing any animations.
    let progress = null, main = null, desired = null;
    if(!observer || heroInView){
      if(centered){
        const box = track.getBoundingClientRect();
        if(box.bottom > 0 && box.top < height){
          const raw = (inset - box.top) / Math.max(1, box.height - railHeight);
          progress = Math.max(0, Math.min(1, raw));
          if (raw >= -.02 && raw <= 1.02 && (manualScrollY === null || Math.abs(window.scrollY - manualScrollY) >= 54)) {
            manualScrollY = null;
            // On desktop each shot gets a deliberate pause before the camera
            // changes chapters. This shifts only the native-scroll landmarks.
            const desktop = desktopReel.matches;
            desired = progress < (desktop ? .31 : .28) ? 'before' :
              progress < .70 ? 'active' : 'after';
          }
        }
      } else main = position(mainView, height);
    }
    const visibleShots = [];
    if(archive?.open !== false){
      for (const node of observer ? activeShots : shots.keys()) {
        const own = position(node, height);
        if(own !== null)visibleShots.push([shots.get(node),own]);
      }
    }

    const changed = desired && stage.dataset.scene !== desired;
    if(changed)scene(desired,false);
    if(progress !== null && (progress !== lastProgress || changed)){
      lastProgress = progress;
      const sweep = Math.sin(progress * Math.PI * 2);
      // Approach, turn, then return to reading distance as the lesson ends.
      const reach = Math.sin(progress * Math.PI);
      const desktop = desktopReel.matches;
      // Enlarge at the optical surface, not by upscaling a compressed layer.
      // A shallow camera sweep keeps the readable foreground in the window.
      camera.style.setProperty('--dolly', (1 + reach * (desktop ? .052 : .115)).toFixed(3));
      const pitch = desktop ? Math.cos(progress * Math.PI * 2)*4.5 - 1.4 : Math.cos(progress * Math.PI * 2)*7 - 2;
      camera.style.setProperty('--hero-pitch', (pitch * reach).toFixed(1)+'deg');
      const fade = Math.min(1,progress*2.65);
      titlePlane.style.setProperty('--word-fade', (1-fade).toFixed(3));
      titlePlane.style.setProperty('--word-drift', (progress * -42).toFixed(1)+'px');
      const face = stage.dataset.scene === 'active' ? .52 : 1;
      camera.style.setProperty('--sx', (sweep * -13 * face).toFixed(1) + 'px');
      camera.style.setProperty('--ry', (((desktop ? -12 : -9)-sweep * (desktop ? 15 : 24)) * face).toFixed(1) + 'deg');
      camera.style.setProperty('--rz', (sweep * (desktop ? -3.9 : -5.8) * face).toFixed(1) + 'deg');
      if(desktop)camera.style.setProperty('--rim-light', (50 - sweep * 14).toFixed(1)+'%');
      else camera.style.removeProperty('--rim-light');
    }
    if(main !== null && main !== lastMain){
      lastMain = main;
      camera.style.setProperty('--dolly', '1');
      camera.style.setProperty('--hero-pitch', (main*4).toFixed(1)+'deg');
      titlePlane.style.setProperty('--word-fade','0');
      camera.style.setProperty('--sx', (main * -14).toFixed(1) + 'px');
      camera.style.setProperty('--ry', (main * -25).toFixed(1) + 'deg');
      camera.style.setProperty('--rz', (main * -6).toFixed(1) + 'deg');
    }
    for (const [{device,strength},own] of visibleShots) {
      device.style.setProperty('--my', (own * -12 * strength).toFixed(1) + 'deg');
      device.style.setProperty('--mz', (own * 4 * strength).toFixed(1) + 'deg');
    }
  }
  function invalidateGeometry() { geometryDirty = true; schedule(); }
  function schedule(){
    if(!reduce.matches && !frame && (geometryDirty || hasVisibleMotion()))frame = requestAnimationFrame(render);
  }
  function spring(axis, dt) {
    const offset = axis.value - axis.target;
    const carry = axis.velocity + 24 * offset;
    const decay = Math.exp(-24 * dt);
    axis.value = axis.target + (offset + carry * dt) * decay;
    axis.velocity = (axis.velocity - 24 * carry * dt) * decay;
    if (Math.abs(axis.value - axis.target) < .003 && Math.abs(axis.velocity) < .045) {
      axis.value = axis.target;
      axis.velocity = 0;
    }
  }
  function styleHover(name, value) {
    if (chassis.style.getPropertyValue(name) !== value) chassis.style.setProperty(name, value);
  }
  function followHover(now) {
    hoverFrame = 0;
    if (reduce.matches || !fine.matches || document.hidden) { resetHover(); return; }
    if (pointerSample) {
      const bounds = mainView.getBoundingClientRect();
      if (bounds.width > 1 && bounds.height > 1) {
        turnY.target = clamp((pointerSample.x - bounds.left) / bounds.width * 2 - 1) * 7;
        turnX.target = clamp(1 - (pointerSample.y - bounds.top) / bounds.height * 2) * 4.25;
      }
      pointerSample = null;
    }
    const dt = hoverTime ? Math.max(.001, Math.min(.034, (now - hoverTime) / 1000)) : 1 / 60;
    hoverTime = now;
    spring(turnX, dt);
    spring(turnY, dt);
    styleHover('--rx', turnX.value.toFixed(2) + 'deg');
    styleHover('--ry', turnY.value.toFixed(2) + 'deg');
    if (desktopReel.matches) styleHover('--rim-light', (Math.round((50 + clamp(turnY.value / 7) * 25) * 2) / 2) + '%');
    if (turnX.velocity || turnY.velocity || turnX.value !== turnX.target || turnY.value !== turnY.target) {
      hoverFrame = requestAnimationFrame(followHover);
    } else {
      hoverTime = 0;
      if (turnX.target === 0 && turnY.target === 0) resetHover();
    }
  }
  function resetHover() {
    if (hoverFrame) cancelAnimationFrame(hoverFrame);
    hoverFrame = hoverTime = 0;
    pointerSample = null;
    for (const axis of [turnX,turnY]) axis.value = axis.velocity = axis.target = 0;
    chassis.style.removeProperty('--rx');
    chassis.style.removeProperty('--ry');
    chassis.style.removeProperty('--rim-light');
  }
  function releaseHover() {
    pointerSample = null;
    turnX.target = turnY.target = 0;
    if (!hoverFrame && (turnX.value || turnY.value)) hoverFrame = requestAnimationFrame(followHover);
  }
  function setMotion() {
    removeEventListener('resize', invalidateGeometry);
    window.visualViewport?.removeEventListener('resize', invalidateGeometry);
    observer?.disconnect();
    activeShots.clear();
    heroInView = false;
    listenForScroll();
    if (reduce.matches) {
      if (frame) cancelAnimationFrame(frame);
      frame = 0;
      resetHover();
      track.dataset.centered = 'false';
    } else {
      observer?.observe(track);
      for(const node of shots.keys())observer?.observe(node);
      addEventListener('resize', invalidateGeometry, {passive:true});
      window.visualViewport?.addEventListener('resize', invalidateGeometry, {passive:true});
      invalidateGeometry();
    }
  }
  archive?.addEventListener('toggle',()=>{
    listenForScroll();
    schedule();
  });
  stage.addEventListener('pointermove', event => {
    if (reduce.matches || !fine.matches || event.pointerType !== 'mouse' || event.buttons) return;
    pointerSample = {x:event.clientX, y:event.clientY};
    if (!hoverFrame) hoverFrame = requestAnimationFrame(followHover);
  }, {passive:true});
  stage.addEventListener('pointerleave', releaseHover, {passive:true});
  stage.addEventListener('pointercancel', releaseHover, {passive:true});
  window.addEventListener('blur', resetHover);
  document.addEventListener('visibilitychange', () => { if (document.hidden) resetHover(); });
  fine.addEventListener('change', resetHover);
  desktopReel.addEventListener('change', () => { resetHover(); invalidateGeometry(); });
  reduce.addEventListener('change', setMotion);
  document.fonts.ready.then(invalidateGeometry);
  if ('ResizeObserver' in window) new ResizeObserver(invalidateGeometry).observe(rail);
  setMotion();
})();

// An illustrative countdown over the 9.16 screen. One path update per elapsed
// visible second. This clock never listens to scroll or drives a render frame.
(() => {
  'use strict';
  const overlay=document.querySelector('.demo-track .hero-clock');
  const image=document.getElementById('screen-active');
  if (!overlay || !image || !('IntersectionObserver' in window)) return;
  const stage=overlay.closest('[data-stage]'), path=overlay.querySelector('path');
  const reduced=matchMedia('(prefers-reduced-motion: reduce)');
  // Outlines from Lesson Fold Display at the same size/weight as the capture.
  // The five fixed positions stop narrow digits from shifting their neighbors.
  const glyphs=["m0 1.24q-10.63 0 -18.38 -4.03q-7.74 -4.13 -11.98 -11.56q-4.23 -7.54 -4.23 -17.45q0 -9.91 4.23 -17.35q4.24 -7.43 11.98 -11.56q7.75 -4.13 18.38 -4.13q10.63 0 18.38 4.13q7.74 4.13 11.98 11.56q4.23 7.44 4.23 17.35q0 9.91 -4.23 17.45q-4.24 7.43 -11.98 11.56q-7.75 4.03 -18.38 4.03zm0 -11.67q9.6 0 14.87 -5.57q5.37 -5.68 5.37 -15.8q0 -10.12 -5.37 -15.69q-5.27 -5.68 -14.87 -5.68q-9.5 0 -14.87 5.68q-5.37 5.57 -5.37 15.69q0 10.22 5.37 15.8q5.37 5.57 14.87 5.57z","m14.15 -63.6l0 63.6l-14.25 0l0 -58.85l7.12 6.5l-27.05 4.75l0 -11.25l23.54 -4.75l10.64 0z","m-31.23 -41.2q0.51 -7.33 4.75 -12.59q4.23 -5.27 11.25 -8.16q7.02 -2.89 15.9 -2.89q8.47 0 14.77 2.58q6.4 2.58 9.91 7.23q3.61 4.64 3.61 10.84q0 4.75 -2.48 8.88q-2.37 4.03 -7.84 8.16q-5.37 4.13 -14.25 8.87l-19.21 10.54l-1.13 -3.82l46.77 0l0 11.56l-61.12 0l0 -10.22l27.25 -15.9q6.82 -3.93 10.64 -6.71q3.82 -2.89 5.37 -5.27q1.65 -2.48 1.65 -5.26q0 -3 -1.65 -5.27q-1.55 -2.27 -4.75 -3.51q-3.2 -1.34 -8.06 -1.34q-5.67 0 -9.29 1.65q-3.61 1.65 -5.47 4.44q-1.86 2.79 -2.17 6.19l-14.45 0z","m-30.36 -43.47q0.52 -5.99 4.24 -10.84q3.82 -4.85 10.74 -7.64q6.91 -2.89 16.72 -2.89q8.57 0 14.77 2.27q6.3 2.17 9.7 6.09q3.51 3.82 3.51 9.19q0 4.34 -2.58 7.85q-2.58 3.51 -8.05 5.57q-5.37 2.07 -13.63 1.97l0 -1.55q8.05 -0.42 13.73 1.24q5.78 1.65 8.88 5.16q3.1 3.41 3.1 8.67q0 5.68 -3.62 10.12q-3.51 4.44 -10.42 7.02q-6.82 2.48 -16.73 2.48q-9.5 0 -16.62 -2.69q-7.13 -2.68 -11.15 -7.53q-3.93 -4.96 -4.34 -11.67l14.45 0q0.62 5.16 5.06 7.85q4.44 2.68 12.6 2.68q8.05 0 12.08 -2.37q4.03 -2.48 4.03 -6.92q0 -2.58 -1.35 -4.34q-1.34 -1.86 -4.64 -2.68q-3.2 -0.93 -8.78 -0.93l-11.25 0l0 -10.12l11.25 0q7.23 0 10.33 -2.17q3.2 -2.27 3.2 -5.68q0 -3.92 -3.62 -5.99q-3.51 -2.16 -10.73 -2.16q-7.33 0 -11.57 2.58q-4.13 2.58 -4.95 7.43l-14.36 0z","m21.84 -63.6l0 63.6l-14.25 0l0 -57.41l4.85 0l-34.69 38.52l-0.21 -4.75l55.14 0l0 11.04l-65.87 0l0 -10.22l36.75 -40.78l18.28 0z","m-22.97 -63.6l48.21 0l0 11.05l-43.77 0l5.88 -3l-3.61 24.88l-3.82 0q1.96 -3.09 5.16 -5.67q3.3 -2.69 8.05 -4.24q4.75 -1.65 10.95 -1.65q8.26 0 14.04 2.79q5.89 2.79 8.98 7.54q3.1 4.75 3.1 10.84q0 6.6 -3.61 11.56q-3.62 4.96 -10.33 7.85q-6.71 2.89 -16 2.89q-9.09 0 -15.9 -2.58q-6.82 -2.69 -10.64 -7.33q-3.82 -4.75 -4.54 -10.43l14.35 0q1.03 4.23 5.27 6.61q4.33 2.37 11.46 2.37q4.75 0 8.26 -1.24q3.51 -1.34 5.37 -3.82q1.96 -2.48 1.96 -5.88q0 -3.31 -1.65 -5.78q-1.66 -2.48 -4.96 -3.83q-3.3 -1.34 -8.26 -1.34q-4.03 0 -7.33 0.93q-3.3 0.93 -5.68 2.38q-2.27 1.44 -3.82 3.09l-12.29 0l5.17 -37.99z","m1.76 -64.84q7.95 0 14.04 2.37q6.09 2.38 9.91 6.51q3.92 4.13 4.75 9.29l-13.63 0q-1.24 -2.99 -4.65 -5.06q-3.4 -2.06 -10.01 -2.06q-6.92 0 -11.46 2.58q-4.44 2.58 -6.61 7.43q-2.07 4.75 -2.07 11.46q0 7.23 2.38 12.29q2.37 5.06 6.92 7.64q4.64 2.58 11.35 2.58q4.86 0 8.16 -1.34q3.31 -1.45 4.96 -3.72q1.75 -2.37 1.75 -5.37q0 -2.89 -1.55 -5.16q-1.54 -2.27 -4.75 -3.51q-3.09 -1.24 -7.84 -1.24q-6.4 0 -12.08 3q-5.58 2.89 -9.71 8.05l-5.26 -3.72q2.68 -5.26 7.02 -9.39q4.33 -4.13 10.12 -6.51q5.88 -2.48 13.11 -2.48q7.74 0 13.42 2.58q5.68 2.48 8.78 7.13q3.09 4.65 3.09 10.84q0 6.4 -3.51 11.36q-3.51 4.95 -10.11 7.74q-6.51 2.79 -15.8 2.79q-11.26 0 -18.9 -4.13q-7.64 -4.23 -11.46 -11.67q-3.82 -7.54 -3.82 -17.24q0 -9.6 3.82 -17.04q3.82 -7.53 11.26 -11.77q7.53 -4.23 18.38 -4.23z","m-19.62 0l35.21 -56.06l-0.1 4.13l-45.43 0l0 -11.67l58.54 0l0 11.56l-32.11 52.04l-16.11 0z","m0.05 -64.84q14.87 0 22.82 4.65q8.05 4.64 8.05 13.11q0 7.54 -7.12 11.56q-7.13 4.03 -19.82 3.62l0 -1.76q13.83 -0.93 21.47 3.3q7.64 4.13 7.64 12.81q0 9.08 -8.57 13.94q-8.46 4.85 -24.47 4.85q-16 0 -24.57 -4.85q-8.57 -4.86 -8.57 -13.94q0 -8.68 7.64 -12.81q7.64 -4.23 21.47 -3.3l0 1.76q-12.59 0.41 -19.82 -3.62q-7.12 -4.02 -7.12 -11.56q0 -8.47 7.95 -13.11q8.05 -4.65 23.02 -4.65zm0 54.93q9.09 0 13.84 -2.17q4.75 -2.27 4.75 -6.61q0 -4.33 -4.75 -6.4q-4.75 -2.17 -13.84 -2.17q-9.08 0 -13.94 2.17q-4.75 2.07 -4.75 6.4q0 4.34 4.75 6.61q4.86 2.17 13.94 2.17zm0 -27.78q5.27 0 8.98 -0.82q3.72 -0.93 5.58 -2.69q1.96 -1.86 1.96 -4.54q0 -3.82 -4.33 -5.88q-4.24 -2.07 -12.19 -2.07q-7.95 0 -12.29 2.07q-4.33 2.06 -4.33 5.88q0 2.68 1.86 4.54q1.96 1.76 5.68 2.69q3.71 0.82 9.08 0.82z","m-1.86 1.24q-7.74 0 -13.94 -2.38q-6.09 -2.37 -9.91 -6.5q-3.82 -4.13 -4.75 -9.29l13.63 0q1.24 2.99 4.65 5.16q3.4 2.06 10.01 2.06q7.02 0 11.46 -2.58q4.44 -2.58 6.51 -7.43q2.17 -4.85 2.17 -11.56q0 -7.34 -2.38 -12.29q-2.37 -4.96 -7.02 -7.54q-4.54 -2.68 -11.25 -2.68q-4.86 0 -8.16 1.44q-3.31 1.34 -5.06 3.72q-1.65 2.27 -1.65 5.27q0 2.89 1.55 5.16q1.54 2.27 4.75 3.61q3.2 1.24 7.84 1.24q6.4 0 11.98 -2.99q5.68 -3 9.71 -8.16l5.36 3.72q-2.58 5.26 -7.02 9.39q-4.33 4.13 -10.22 6.61q-5.78 2.37 -13.01 2.37q-7.74 0 -13.42 -2.47q-5.68 -2.58 -8.78 -7.13q-3.09 -4.64 -3.09 -10.84q0 -6.5 3.51 -11.46q3.51 -4.96 10.11 -7.74q6.61 -2.79 15.8 -2.79q11.26 0 18.9 4.23q7.64 4.13 11.46 11.67q3.82 7.43 3.82 17.14q0 9.7 -3.82 17.14q-3.82 7.43 -11.36 11.67q-7.43 4.23 -18.38 4.23z","m-0.05 -32.94q-9.19 0 -9.19 -6.5q0 -6.51 9.19 -6.51l6.19 0q3 0 3 2.17l0 4.34q0 6.5 -9.19 6.5zm0 33.46q-9.19 0 -9.19 -6.41q0 -6.6 9.19 -6.6l6.19 0q3 0 3 2.06l0 4.54q0 6.41 -9.19 6.41z"];
  const slots=[50,126,179,232,308], start=32*60+11;
  let inView=false,pageAway=false,timer=0,from=null,elapsed=0,shown=start;
  function reconcile() {
    const now=performance.now();
    const visible=inView && !pageAway && !document.hidden && !reduced.matches &&
      stage.dataset.scene==='active' && image.complete && image.naturalWidth===540 && image.naturalHeight===1164;
    if (!visible) {
      clearTimeout(timer);timer=0;
      if (from!==null) { elapsed+=now-from;from=null; }
      return;
    }
    if (timer || !shown) return;
    from ??= now;
    const visibleMs=elapsed+now-from, seconds=Math.floor(visibleMs/1000);
    const next=Math.max(0,start-seconds);
    if (next!==shown) {
      const mm=String(Math.floor(next/60)).padStart(2,'0'), ss=String(next%60).padStart(2,'0');
      const digits=mm+'0'+ss;
      path.setAttribute('d',slots.map((x,i)=>'M'+x+' 92'+glyphs[i===2?10:Number(digits[i])]).join(''));
      shown=next;
    }
    if (shown) timer=setTimeout(()=>{timer=0;reconcile();},Math.ceil((seconds+1)*1000-visibleMs));
  }
  new IntersectionObserver(([entry]) => {
    inView=entry.isIntersecting && entry.intersectionRatio>=.85;
    reconcile();
  },{threshold:.85}).observe(overlay);
  new MutationObserver(reconcile).observe(stage,{attributes:true,attributeFilter:['data-scene']});
  image.addEventListener('load',reconcile,{once:true});
  reduced.addEventListener('change',reconcile);
  document.addEventListener('visibilitychange',reconcile);
  addEventListener('pagehide',()=>{pageAway=true;reconcile();});
  addEventListener('pageshow',()=>{pageAway=false;reconcile();});
})();
