(() => {
  'use strict';
  const story = document.querySelector('[data-story]');
  if (!story) return;
  const stage = story.querySelector('[data-stage]');
  const camera = stage.querySelector('.scroll-tilt');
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
  let frame = 0, hoverFrame = 0;
  const clamp = value => Math.max(-1, Math.min(1, value));
  function scene(sceneKey) {
    if (!Object.hasOwn(media, sceneKey)) return;
    stage.dataset.scene = sceneKey;
    media[sceneKey].forEach((value, index) => { fields[index].textContent = value; });
    for (const screen of screens) screen.classList.toggle('visible', screen.id === 'screen-' + sceneKey);
    for (const button of buttons) button.setAttribute('aria-pressed', String(button.dataset.sceneButton === sceneKey));
    announcer.textContent = media[sceneKey][3] + ' ' + media[sceneKey][4];
  }
  picker.hidden = false;
  for (const button of buttons) button.addEventListener('click', () => scene(button.dataset.sceneButton));
  picker.addEventListener('keydown', event => {
    const index = buttons.indexOf(event.target);
    const keys = {ArrowLeft:-1, ArrowRight:1};
    if (index < 0 || (!Object.hasOwn(keys,event.key) && event.key !== 'Home' && event.key !== 'End')) return;
    event.preventDefault();
    const next = event.key === 'Home' ? 0 : event.key === 'End' ? buttons.length - 1 : (index + keys[event.key] + buttons.length) % buttons.length;
    buttons[next].focus();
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
    const main = position(mainView, height);
    if (main !== null) {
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
  function schedule(){if (!reduce.matches && !frame) frame = requestAnimationFrame(render);}
  function resetHover() {
    if (hoverFrame) cancelAnimationFrame(hoverFrame);
    hoverFrame = 0;
    phone.style.removeProperty('--rx');
    phone.style.removeProperty('--ry');
  }
  function setMotion() {
    removeEventListener('scroll', schedule);
    removeEventListener('resize', schedule);
    if (reduce.matches) {
      if (frame) cancelAnimationFrame(frame);
      frame = 0;
      resetHover();
    } else {
      addEventListener('scroll', schedule, {passive:true});
      addEventListener('resize', schedule, {passive:true});
      schedule();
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
  document.fonts.ready.then(schedule);
  setMotion();
})();
