(() => {
  'use strict';
  const story = document.querySelector('[data-story]');
  if (!story) return;
  const rail = story.querySelector('.device-rail');
  const stage = story.querySelector('[data-stage]');
  const phone = stage.querySelector('[data-phone]');
  const tilt = stage.querySelector('.scroll-tilt');
  const picker = story.querySelector('.picker');
  const buttons = [...picker.querySelectorAll('[data-scene-button]')];
  const beats = [...story.querySelectorAll('[data-beat]')];
  const announcer = document.querySelector('#selection-announcer');
  const names = ['before', 'active', 'after'];
  const media = {
    before: ['01 / 03', 'Перед уроком', '08:53', '09:00 / Биология', 'Следующая — биология.', 'В 09:00, кабинет 204. На экране «Сегодня» сразу видно расписание.'],
    active: ['02 / 03', 'Во время урока', '32:36', 'Дальше / Алгебра', 'Биология уже идёт.', 'До звонка 32 минуты. Внизу кнопка «Выйти из режима урока».'],
    after: ['03 / 03', 'Назад к расписанию', '09:12', '09:55 / Алгебра', 'Дальше — алгебра.', 'В 09:55. Если биология ещё идёт, в режим урока можно вернуться.'],
  };
  const fields = ['number', 'context', 'time', 'detail', 'title', 'caption'].map(id => document.getElementById('scene-' + id));
  const screens = new Map([...phone.querySelectorAll('img')].map(img => [img.id.slice(7), img]));
  const reduce = matchMedia('(prefers-reduced-motion: reduce)');
  const fine = matchMedia('(hover:hover) and (pointer:fine)');
  let current = 'before', anchor = null, frame = 0, hoverFrame = 0, sizeDirty = true, layout;
  const clamp = (x, min, max) => Math.max(min, Math.min(max, x));
  const lerp = (a, b, w) => a + (b - a) * w;
  // Each pose has a separate position, camera angle and scale. Interpolate pose,
  // not event count, so smooth scrolling works the same for touch, wheel and keys.
  // [beat distance, x%, ypx, x°, y°, z°, scale, rail depth]
  const poses = [
    [0, .12, 9, 12, -31, -11, .91, -22],
    [.24, -.21, -8, -6, 27, -4, .93, 15],
    [.70, -.13, 0, 4, 14, 6, .98, 5],
    [1, 0, 0, 0, 0, 0, 1.14, 0],
    [1.31, .02, 0, 0, -4, 0, 1.12, -3],
    [1.70, .04, 0, 1, -5, 1, 1.11, -4],
    [1.88, .11, -3, 4, -11, -2, 1.04, -10],
    [2, -.11, 4, 6, 26, 8, .96, 17],
    [2.6, -.03, 1, -2, 13, 4, .98, 4],
  ];
  const manualPose = {before: poses[0], active: poses[3], after: poses[7]};
  function pick(scene, announce = false) {
    if (!Object.hasOwn(media, scene)) return;
    if (current !== scene) {
      current = scene;
      stage.dataset.scene = scene;
      media[scene].forEach((text, i) => { fields[i].textContent = text; });
      for (const [key, img] of screens) img.classList.toggle('visible', key === scene);
      buttons.forEach(button => button.setAttribute('aria-pressed', String(button.dataset.sceneButton === scene)));
    }
    if (announce) announcer.textContent = media[scene][4] + ' ' + media[scene][5];
  }
  function applyPose(pose) {
    const [, x, y, rx, ry, rz, scale, ground] = pose;
    const compact = layout?.width < 500;
    tilt.style.setProperty('--sx', (x * (compact ? 37 : 70)).toFixed(2) + '%');
    tilt.style.setProperty('--sy', y.toFixed(2) + 'px');
    tilt.style.setProperty('--rx', rx.toFixed(2) + 'deg');
    tilt.style.setProperty('--ry', ry.toFixed(2) + 'deg');
    tilt.style.setProperty('--rz', rz.toFixed(2) + 'deg');
    tilt.style.setProperty('--scale', scale.toFixed(3));
    stage.style.setProperty('--gx', ground.toFixed(2) + 'px');
    stage.style.setProperty('--lift', (ground * .34).toFixed(2) + 'px');
    stage.style.setProperty('--shadow', (.73 - (scale - .85) * .28).toFixed(2));
  }
  function measure() {
    const y = window.scrollY;
    const range = beats.map(beat => y + beat.getBoundingClientRect().top);
    const railHeight = rail.offsetHeight, view = window.innerHeight;
    layout = {y, range, view, width: stage.clientWidth, railHeight,
      end: y + story.getBoundingClientRect().bottom, mobile: getComputedStyle(story).display !== 'grid'};
    const mayTrack = !reduce.matches && view >= 530 && stage.clientWidth >= 264 && railHeight <= view - 90;
    story.classList.toggle('track', mayTrack);
    // Mobile tracking adds chapter dwell heights, so measure them after the toggle.
    layout.range = beats.map(beat => y + beat.getBoundingClientRect().top);
    layout.end = y + story.getBoundingClientRect().bottom;
    layout.track = mayTrack && getComputedStyle(rail).position === 'sticky';
    sizeDirty = false;
  }
  function update() {
    frame = 0;
    if (sizeDirty || !layout) measure();
    if (reduce.matches) return;
    if (!layout.track) {
      applyPose(manualPose[current]);
      return;
    }
    const [first, second, third] = layout.range;
    const y = window.scrollY;
    const gate = y + layout.view * (layout.mobile ? .70 : .49);
    if (anchor && Math.abs(y - anchor.y) < Math.max(105, layout.view * .23)) {
      applyPose(manualPose[anchor.scene]);
      return;
    }
    anchor = null;
    let progress;
    if (gate < first) progress = 0;
    else if (gate < second) progress = (gate - first) / (second - first);
    else if (gate < third) progress = 1 + (gate - second) / (third - second);
    else progress = 2 + Math.min(.60, (gate - third) / Math.max(1, layout.end - third));
    const scene = progress >= 1.89 ? 'after' : progress >= .91 ? 'active' : 'before';
    pick(scene);
    const index = poses.findIndex(item => item[0] >= progress);
    if (index <= 0) applyPose(poses[index === 0 ? 0 : poses.length - 1]);
    else {
      const a = poses[index - 1], b = poses[index];
      const u = clamp((progress - a[0]) / (b[0] - a[0]), 0, 1);
      applyPose(a.map((value, i) => lerp(value, b[i], u * u * (3 - 2 * u))));
    }
  }
  function schedule() {
    if (!frame) frame = requestAnimationFrame(update);
  }
  function invalidate() { sizeDirty = true; schedule(); }
  function manual(scene) {
    anchor = {scene, y: window.scrollY};
    pick(scene, true);
    schedule();
  }
  picker.hidden = false;
  buttons.forEach(button => button.addEventListener('click', () => manual(button.dataset.sceneButton)));
  picker.addEventListener('keydown', event => {
    const index = buttons.indexOf(event.target);
    const keys = {ArrowLeft: -1, ArrowRight: 1};
    if (index < 0 || (!Object.hasOwn(keys, event.key) && event.key !== 'Home' && event.key !== 'End')) return;
    const next = event.key === 'Home' ? 0 : event.key === 'End' ? buttons.length - 1 : (index + keys[event.key] + buttons.length) % buttons.length;
    event.preventDefault();
    buttons[next].focus({preventScroll: true});
    manual(buttons[next].dataset.sceneButton);
  });
  for (const link of story.querySelectorAll('[data-jump]')) {
    link.addEventListener('click', event => {
      const scene = link.dataset.jump;
      const button = buttons.find(button => button.dataset.sceneButton === scene);
      if (!button) return;
      event.preventDefault();
      const bounds = rail.getBoundingClientRect();
      if (bounds.top < 0 || bounds.bottom > window.innerHeight) {
        const top = bounds.top + window.scrollY - 10;
        window.scrollTo({top, behavior: 'instant'});
      }
      button.focus({preventScroll: true});
      manual(scene);
    });
  }
  const clearHover = () => {
    if (hoverFrame) cancelAnimationFrame(hoverFrame);
    hoverFrame = 0;
    phone.style.removeProperty('--rx');
    phone.style.removeProperty('--ry');
  };
  stage.addEventListener('pointermove', event => {
    if (reduce.matches || !fine.matches || event.pointerType !== 'mouse') return;
    if (hoverFrame) cancelAnimationFrame(hoverFrame);
    const {clientX, clientY} = event;
    hoverFrame = requestAnimationFrame(() => {
      const bounds = stage.getBoundingClientRect();
      phone.style.setProperty('--ry', (clamp((clientX - bounds.left) / bounds.width - .5, -.5, .5) * 5).toFixed(2) + 'deg');
      phone.style.setProperty('--rx', (clamp(.5 - (clientY - bounds.top) / bounds.height, -.5, .5) * 4).toFixed(2) + 'deg');
      hoverFrame = 0;
    });
  }, {passive:true});
  stage.addEventListener('pointerleave', clearHover, {passive:true});
  reduce.addEventListener('change', () => { clearHover(); invalidate(); });
  fine.addEventListener('change', clearHover);
  addEventListener('scroll', schedule, {passive: true});
  addEventListener('resize', invalidate, {passive: true});
  document.fonts.ready.then(invalidate);
  if ('ResizeObserver' in window) {
    const resize = new ResizeObserver(invalidate);
    resize.observe(rail);
    resize.observe(story);
  }
  schedule();
})();

