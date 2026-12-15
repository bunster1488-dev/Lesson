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
    active: ['02 / 03','In class','Next / Algebra','Biology is in progress.','32 minutes until the bell. Swipe up three times for the exit menu.'],
    after: ['03 / 03','Back to the timetable','09:55 / Algebra','Algebra is next.','09:55. If biology is still in progress, you can return to Lesson Mode.'],
  } : {
    before: ['01 / 03','Перед уроком','09:00 / Биология','Следующая — биология.','В 09:00, кабинет 204. На экране «Сегодня» сразу видно расписание.'],
    active: ['02 / 03','Во время урока','Дальше / Алгебра','Биология уже идёт.','До звонка 32 минуты. Три свайпа вверх открывают меню с выходом.'],
    after: ['03 / 03','Назад к расписанию','09:55 / Алгебра','Дальше — алгебра.','В 09:55. Если биология ещё идёт, в режим урока можно вернуться.'],
  };
  const fields = ['number','context','detail','title','caption'].map(id => document.getElementById('scene-' + id));
  const screens = [...phone.querySelectorAll('img')];
  const reduce = matchMedia('(prefers-reduced-motion: reduce)');
  const fine = matchMedia('(hover:hover) and (pointer:fine)');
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
            desired = progress < .28 ? 'before' : progress < .70 ? 'active' : 'after';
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
      camera.style.setProperty('--dolly', (1 + reach * .115).toFixed(3));
      camera.style.setProperty('--hero-pitch', ((Math.cos(progress * Math.PI * 2)*7 - 2) * reach).toFixed(1)+'deg');
      const fade = Math.min(1,progress*2.65);
      titlePlane.style.setProperty('--word-fade', (1-fade).toFixed(3));
      titlePlane.style.setProperty('--word-drift', (progress * -42).toFixed(1)+'px');
      const face = stage.dataset.scene === 'active' ? .52 : 1;
      camera.style.setProperty('--sx', (sweep * -13 * face).toFixed(1) + 'px');
      camera.style.setProperty('--ry', ((-9+sweep * -24) * face).toFixed(1) + 'deg');
      camera.style.setProperty('--rz', (sweep * -5.8 * face).toFixed(1) + 'deg');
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
  function resetHover() {
    if (hoverFrame) cancelAnimationFrame(hoverFrame);
    hoverFrame = 0;
    chassis.style.removeProperty('--rx');
    chassis.style.removeProperty('--ry');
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
    if (reduce.matches || !fine.matches || event.pointerType !== 'mouse') return;
    if (hoverFrame) cancelAnimationFrame(hoverFrame);
    const {clientX, clientY} = event;
    hoverFrame = requestAnimationFrame(() => {
      const bounds = mainView.getBoundingClientRect();
      chassis.style.setProperty('--ry', (clamp((clientX - bounds.left) / bounds.width * 2 - 1) * 8).toFixed(1) + 'deg');
      chassis.style.setProperty('--rx', (clamp(1 - (clientY - bounds.top) / bounds.height * 2) * 5).toFixed(1) + 'deg');
      hoverFrame = 0;
    });
  }, {passive:true});
  stage.addEventListener('pointerleave', resetHover, {passive:true});
  fine.addEventListener('change', resetHover);
  reduce.addEventListener('change', setMotion);
  document.fonts.ready.then(invalidateGeometry);
  if ('ResizeObserver' in window) new ResizeObserver(invalidateGeometry).observe(rail);
  setMotion();
})();
