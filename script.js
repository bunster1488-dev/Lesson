(() => {
  const stage = document.querySelector('[data-stage]');
  const phone = document.querySelector('[data-phone]');
  const picker = document.querySelector('.picker');
  const buttons = [...picker.querySelectorAll('button')];
  const media = {
    before: ['01 / 03', 'Перед уроком', '08:53', '09:00 / Биология', 'Следующая — биология.', 'В 09:00, кабинет 204. На экране «Сегодня» видно и следующий урок, и расписание целиком.'],
    active: ['02 / 03', 'Во время урока', '32:36', 'Дальше / Алгебра', 'Биология уже идёт.', 'До звонка 32 минуты. Внизу есть кнопка «Выйти из режима урока», которая возвращает к расписанию.'],
    after: ['03 / 03', 'Назад к расписанию', '09:12', '09:55 / Алгебра', 'Дальше — алгебра.', 'После выхода видно расписание. Если урок ещё идёт, к нему можно вернуться кнопкой вверху.'],
  };
  const fields = ['number', 'context', 'time', 'detail', 'title', 'caption'].map(id => document.getElementById('scene-' + id));
  const screens = new Map([...stage.querySelectorAll('img')].map(img => [img.id.slice(7), img]));
  let current = 'before';
  const choose = (scene) => {
    if (!Object.hasOwn(media, scene) || scene === current) return;
    current = scene;
    stage.dataset.scene = scene;
    media[scene].forEach((text, i) => { fields[i].textContent = text; });
    for (const [key, img] of screens) img.classList.toggle('visible', key === scene);
    buttons.forEach(button => button.setAttribute('aria-pressed', String(button.dataset.sceneButton === scene)));
  };
  picker.hidden = false;
  buttons.forEach((button) => button.addEventListener('click', () => choose(button.dataset.sceneButton)));
  picker.addEventListener('keydown', (event) => {
    const currentIndex = buttons.indexOf(event.target);
    if (currentIndex === -1) return;
    const move = {'ArrowLeft': -1, 'ArrowRight': 1};
    const delta = move[event.key];
    if (delta === undefined && event.key !== 'Home' && event.key !== 'End') return;
    event.preventDefault();
    const next = event.key === 'Home' ? 0 : event.key === 'End' ? buttons.length - 1 : (currentIndex + delta + buttons.length) % buttons.length;
    buttons[next].focus();
    choose(buttons[next].dataset.sceneButton);
  });
  for (const link of document.querySelectorAll('[data-jump]')) {
    link.addEventListener('click', () => {
      const scene = link.dataset.jump;
      choose(scene);
      const button = buttons.find(entry => entry.dataset.sceneButton === scene);
      if (button) requestAnimationFrame(() => button.focus({preventScroll: true}));
    });
  }
  const fine = matchMedia('(hover: hover) and (pointer: fine) and (prefers-reduced-motion: no-preference)');
  let frame = 0;
  const reset = () => {
    if (frame) cancelAnimationFrame(frame);
    frame = 0;
    phone.style.removeProperty('--rx');
    phone.style.removeProperty('--ry');
  };
  stage.addEventListener('pointermove', (event) => {
    if (!fine.matches || event.pointerType !== 'mouse') return;
    if (frame) cancelAnimationFrame(frame);
    const {clientX, clientY} = event;
    frame = requestAnimationFrame(() => {
      const bounds = stage.getBoundingClientRect();
      phone.style.setProperty('--ry', `${((clientX - bounds.left) / bounds.width - .5) * 13}deg`);
      phone.style.setProperty('--rx', `${(.5 - (clientY - bounds.top) / bounds.height) * 11}deg`);
      frame = 0;
    });
  }, {passive: true});
  stage.addEventListener('pointerleave', reset, {passive: true});
  fine.addEventListener('change', reset);
  if ('IntersectionObserver' in window && !matchMedia('(prefers-reduced-motion: reduce)').matches) {
    const observer = new IntersectionObserver(entries => {
      for (const entry of entries) if (entry.isIntersecting) {
        entry.target.classList.add('in-view');
        observer.unobserve(entry.target);
      }
    }, {threshold: .21});
    document.querySelectorAll('[data-reveal]').forEach(element => observer.observe(element));
  }
})();

