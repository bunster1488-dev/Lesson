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
  const picker = story.querySelector('.picker');
  const buttons = [...picker.querySelectorAll('[data-scene-button]')];
  const announcer = story.querySelector('#selection-announcer');
  const media = {
    before: ['01 / 03','Перед уроком','09:00 / Биология','Следующая — биология.','В 09:00, кабинет 204. На экране «Сегодня» сразу видно расписание.'],
    active: ['02 / 03','Во время урока','Дальше / Алгебра','Биология уже идёт.','До звонка 32 минуты. Внизу кнопка «Выйти из режима урока».'],
    after: ['03 / 03','Назад к расписанию','09:55 / Алгебра','Дальше — алгебра.','В 09:55. Если биология ещё идёт, в режим урока можно вернуться.'],
  };
  const fields = ['number','context','detail','title','caption'].map(id => document.getElementById('scene-' + id));
  const screens = [...phone.querySelectorAll('img')];
  const reduce = matchMedia('(prefers-reduced-motion: reduce)');
  const fine = matchMedia('(hover:hover) and (pointer:fine)');
  const shots = [...story.querySelectorAll('.chapter-shot')].map(node => ({node, device:node.querySelector('.chapter-phone')}));
  let frame = 0, hoverFrame = 0, inset = 12, geometryDirty = true, manualScrollY = null;
  const clamp = value => Math.max(-1, Math.min(1, value));
  function scene(sceneKey, manual = true) {
    if (!Object.hasOwn(media, sceneKey)) return;
    const changed = stage.dataset.scene !== sceneKey;
    stage.dataset.scene = sceneKey;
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
  function render() {
    frame = 0;
    const height = window.innerHeight;
    if (geometryDirty) {
      const availableHeight = window.visualViewport?.height || height;
      const railHeight = rail.getBoundingClientRect().height;
      const ready = availableHeight >= 515 && railHeight <= availableHeight - 26;
      track.dataset.centered = String(ready);
      inset = Math.max(12, (availableHeight - railHeight) / 2);
      track.style.setProperty('--center-inset', inset.toFixed(2) + 'px');
      geometryDirty = false;
    }
    const main = position(mainView, height);
    const box = track.getBoundingClientRect();
    if (track.dataset.centered === 'true') {
      const travel = Math.max(1, box.height - rail.offsetHeight);
      const raw = (inset - box.top) / travel;
      if (box.bottom > 0 && box.top < height) {
        const progress = Math.max(0, Math.min(1, raw));
        if (raw >= -.02 && raw <= 1.02 && (manualScrollY === null || Math.abs(window.scrollY - manualScrollY) >= 54)) {
          manualScrollY = null;
          const desired = progress < .28 ? 'before' : progress < .70 ? 'active' : 'after';
          if (stage.dataset.scene !== desired) scene(desired, false);
        }
        const sweep = Math.sin(progress * Math.PI * 2);
        // Approach, turn, then return to reading distance as the lesson ends.
        const reach = Math.sin(progress * Math.PI);
        camera.style.setProperty('--dolly', (1 + reach * .115).toFixed(3));
        titlePlane.style.setProperty('--word-fade', Math.max(0,1-progress*2.65).toFixed(3));
        titlePlane.style.setProperty('--word-blur', (Math.min(1,progress*2.65)*3.75).toFixed(2)+'px');
        titlePlane.style.setProperty('--word-drift', (progress * -42).toFixed(1)+'px');
        const face = stage.dataset.scene === 'active' ? .52 : 1;
        camera.style.setProperty('--sx', (sweep * -13 * face).toFixed(1) + 'px');
        camera.style.setProperty('--ry', (sweep * -19 * face).toFixed(1) + 'deg');
        camera.style.setProperty('--rz', (sweep * -5 * face).toFixed(1) + 'deg');
      }
    }
    if (main !== null && track.dataset.centered !== 'true') {
      camera.style.setProperty('--dolly', '1');
      titlePlane.style.setProperty('--word-fade','0');
      camera.style.setProperty('--sx', (main * -14).toFixed(1) + 'px');
      camera.style.setProperty('--ry', (main * -17).toFixed(1) + 'deg');
      camera.style.setProperty('--rz', (main * -6).toFixed(1) + 'deg');
    }
    for (const [index, shot] of shots.entries()) {
      const own = position(shot.node, height);
      if (own === null) continue;
      const strength = index === 1 ? .56 : 1;
      shot.device.style.setProperty('--my', (own * -12 * strength).toFixed(1) + 'deg');
      shot.device.style.setProperty('--mz', (own * 4 * strength).toFixed(1) + 'deg');
    }
  }
  function invalidateGeometry() { geometryDirty = true; schedule(); }
  function schedule(){if (!reduce.matches && !frame) frame = requestAnimationFrame(render);}
  function resetHover() {
    if (hoverFrame) cancelAnimationFrame(hoverFrame);
    hoverFrame = 0;
    phone.style.removeProperty('--rx');
    phone.style.removeProperty('--ry');
  }
  function setMotion() {
    removeEventListener('scroll', schedule);
    removeEventListener('resize', invalidateGeometry);
    window.visualViewport?.removeEventListener('resize', invalidateGeometry);
    if (reduce.matches) {
      if (frame) cancelAnimationFrame(frame);
      frame = 0;
      resetHover();
      track.dataset.centered = 'false';
    } else {
      addEventListener('scroll', schedule, {passive:true});
      addEventListener('resize', invalidateGeometry, {passive:true});
      window.visualViewport?.addEventListener('resize', invalidateGeometry, {passive:true});
      invalidateGeometry();
    }
  }
  stage.addEventListener('pointermove', event => {
    if (reduce.matches || !fine.matches || event.pointerType !== 'mouse') return;
    if (hoverFrame) cancelAnimationFrame(hoverFrame);
    const {clientX, clientY} = event;
    hoverFrame = requestAnimationFrame(() => {
      const bounds = mainView.getBoundingClientRect();
      phone.style.setProperty('--ry', (clamp((clientX - bounds.left) / bounds.width * 2 - 1) * 5).toFixed(1) + 'deg');
      phone.style.setProperty('--rx', (clamp(1 - (clientY - bounds.top) / bounds.height * 2) * 4).toFixed(1) + 'deg');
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
