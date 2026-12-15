(() => {
  'use strict';

  // Deliberately isolated from accounts, data files, and the installed app.
  const SUBJECTS = {
    biology: ['Биология', 'Biology', 'Biologie'],
    algebra: ['Алгебра', 'Algebra', 'Algebră'],
    history: ['История', 'History', 'Istorie'],
    english: ['Английский', 'English', 'Engleză'],
    chemistry: ['Химия', 'Chemistry', 'Chimie']
  };
  const DAYS = [['Понедельник', 'Monday'], ['Вторник', 'Tuesday'], ['Среда', 'Wednesday'], ['Четверг', 'Thursday'], ['Пятница', 'Friday']];
  const INITIAL_LESSONS = [
    ['a1', 0, 'biology', '09:00', '204'], ['a2', 0, 'algebra', '09:55', '312'],
    ['a3', 0, 'history', '10:50', '108'], ['b1', 1, 'algebra', '09:00', '312'],
    ['b2', 1, 'chemistry', '09:55', '205'], ['c1', 2, 'history', '09:00', '108'],
    ['d1', 3, 'english', '09:00', '215'], ['e1', 4, 'biology', '09:00', '204']
  ].map(([id, day, topic, time, room]) => ({ id, day, topic, title: '', time, room }));
  const ACCENTS = { mint: '#bced8f', ice: '#a9d8ff', plum: '#d2bcff' };
  const SKINS = { amoled: '#0c0e0d', graphite: '#222825', light: '#f4f6ef' };
  const APP_LANGUAGE = { ru: 0, en: 1, ro: 2 };
  const clean = value => value.trim().replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/g, '');
  const timePattern = /^([01][0-9]|2[0-3]):[0-5][0-9]$/;
  const toMinutes = value => Number(value.slice(0, 2)) * 60 + Number(value.slice(3));
  const pad = n => String(n).padStart(2, '0');
  const asTime = n => pad(Math.floor(n / 60)) + ':' + pad(n % 60);
  const copy = value => JSON.parse(JSON.stringify(value));
  const own = (obj, key) => Object.prototype.hasOwnProperty.call(obj, key);
  const state = {
    lessons: copy(INITIAL_LESSONS), changes: new Map(), nextId: 1, absent: false,
    note: ['', ''], draft: null, tasks: { checks: [false, false, false], extra: [] },
    grades: [8, 9, 9], goal: 9, reminder: { item: null, now: 510 },
    prefs: { theme: 'amoled', accent: 'mint', language: 'auto', scale: 10 },
    layout: { size: 'wide', visible: ['clock', 'room', 'next'], order: ['clock', 'room', 'next'] },
    wear: { online: false, source: { time: '09:55', room: '312' }, cached: { time: '09:55', room: '312' }, queue: null, token: 0, lastToken: 0, applied: 0 },
    focus: { duration: 20, left: 20, end: 0 },
    undo: null
  };

  function element(doc, tag, text, className) {
    const node = doc.createElement(tag);
    if (text != null) node.textContent = text;
    if (className) node.className = className;
    return node;
  }

  let fieldSerial = 0;
  function frame(host, ctx, intro) {
    if (ctx.signal?.aborted) return null;
    const doc = host.ownerDocument;
    const controller = new AbortController();
    const disposer = [];
    const abort = () => {
      if (controller.signal.aborted) return;
      controller.abort();
      ctx.signal?.removeEventListener('abort', abort);
      for (const cleanup of disposer.splice(0)) cleanup();
    };
    ctx.signal?.addEventListener('abort', abort, { once: true });
    const t = (ru, en) => ctx.lang === 'en' ? en : ru;
    const lang = ctx.lang === 'en' ? 'en' : 'ru';
    const make = (tag, text = null, css = '') => element(doc, tag, text, css);
    const root = make('div', null, 'lesson-life');
    root.dataset.life = ctx.id;
    const body = make('div', null, 'lesson-life__body');
    const tip = make('p', intro(t), 'lesson-life__tip');
    const feedback = make('p', '', 'fg-try-result lesson-life__feedback');
    feedback.setAttribute('role', 'status');
    feedback.setAttribute('aria-atomic', 'true');
    root.append(tip, body, feedback);
    host.replaceChildren(root);

    function on(target, type, callback) {
      target.addEventListener(type, callback, { signal: controller.signal });
    }
    function announce(text, error = false) {
      feedback.textContent = text;
      feedback.dataset.tone = error ? 'error' : 'plain';
    }
    function button(title, click, { primary, disabled, type = 'button' } = {}) {
      const b = make('button', title, 'lesson-life__button');
      b.type = type;
      if (primary) b.dataset.primary = '';
      b.disabled = Boolean(disabled);
      if (click) on(b, 'click', click);
      return b;
    }
    function row(...elements) {
      const p = make('div', null, 'fg-try-actions lesson-life__actions');
      p.append(...elements);
      return p;
    }
    function grid(...elements) {
      const p = make('div', null, 'lesson-life__grid');
      p.append(...elements);
      return p;
    }
    function field(label, control) {
      const node = make('label', null, 'fg-try-field lesson-life__field');
      const caption = make('span', label);
      caption.id = 'lesson-life-label-' + ++fieldSerial;
      control.id = caption.id + '-control';
      control.setAttribute('aria-labelledby', caption.id);
      node.htmlFor = control.id;
      node.append(caption, control);
      return node;
    }
    function select(opts, value) {
      const s = make('select');
      fieldOptions(s, opts, String(value));
      return s;
    }
    function input(kind, init = '', attrs = {}) {
      const i = make('input');
      i.type = kind;
      for (const [key, value] of Object.entries(attrs)) i.setAttribute(key, value);
      i.value = init;
      return i;
    }
    function area(value, rows = 3, limit = 1800) {
      const input = make('textarea');
      input.value = value;
      input.rows = rows;
      input.maxLength = limit;
      return input;
    }
    function submit(form, action) {
      on(form, 'submit', event => { event.preventDefault(); action(); });
    }
    function step(index) { if (typeof ctx.setStep === 'function') ctx.setStep(index); }
    function output(name, text = '') {
      const out = make('output', text, 'lesson-life__output');
      out.dataset.value = name;
      return out;
    }
    function pair(key, value) {
      const cell = make('div', null, 'lesson-life__pair');
      cell.append(make('span', key), make('strong', value));
      return cell;
    }
    function renderRows(target, rows, empty) {
      target.replaceChildren();
      if (!rows.length) target.append(make('p', empty, 'lesson-life__empty'));
      else for (const [key, value, status] of rows) {
        const cell = pair(key, value);
        if (status) cell.dataset.status = status;
        target.append(cell);
      }
    }
    return { doc, lang, root, body, t, make, field, grid, input, area, select,
      announce, button, row, renderRows, submit, on, step, output, pair, dispose: hook => disposer.push(hook), abort };
  }

  function topic(lesson, lang) {
    return lesson?.title || SUBJECTS[lesson?.topic]?.[APP_LANGUAGE[lang]] || '';
  }
  function school(day, effective = false) {
    return state.lessons.filter(l => l.day === day)
      .map(row => effective ? { ...row, ...state.changes.get(row.id) } : row)
      .sort((a, b) => a.time.localeCompare(b.time));
  }
  function liveSchool(day = 0) { return school(day, true).filter(l => !l.cancelled); }
  function roomText(room, t) { return room ? t('Каб. ', 'Room ') + room : t('Кабинет не указан', 'No room set'); }
  function dayOptions(t) { return DAYS.map(([ru, en], i) => [i, t(ru, en)]); }
  function fieldOptions(menu, entries, value) {
    menu.replaceChildren();
    for (const [key, name] of entries) {
      const o = element(menu.ownerDocument, 'option', name);
      o.value = key;
      menu.append(o);
    }
    if ([...menu.options].some(o => o.value === value)) menu.value = value;
  }

  function plan(V) {
    const { t, lang, body, make, grid, select, input, field, row, button, on, renderRows, submit, step, announce } = V;
    const day = select(dayOptions(t), 0);
    const pick = select([], '');
    const title = input('text', '', { required: '', maxlength: 40 });
    const time = input('time', '', { required: '' });
    const room = input('text', '', { maxlength: 16 });
    const list = make('div', null, 'lesson-life__list');
    const form = make('form', null, 'lesson-life__group');
    const remove = button(t('Удалить из плана', 'Remove from timetable'), () => {
      const item = state.lessons.find(l => l.id === pick.value);
      if (!item) return;
      const name = topic(item, lang);
      state.lessons = state.lessons.filter(l => l.id !== item.id);
      state.changes.delete(item.id);
      paint('new');
      announce(t('Удалено из демо: ', 'Removed from the demo: ') + name + '.');
      step(2);
    });
    form.append(grid(field(t('День', 'Day'), day), field(t('Урок', 'Class'), pick)),
      field(t('Предмет', 'Subject'), title),
      grid(field(t('Начало', 'Starts at'), time), field(t('Кабинет', 'Room'), room)),
      row(button(t('Сохранить в демо', 'Save to demo'), null, { primary: true, type: 'submit' }), remove));
    body.append(list, form);

    function loadEditor() {
      const current = state.lessons.find(l => l.id === pick.value);
      title.value = topic(current, lang);
      time.value = current?.time || '11:45';
      room.value = current?.room || '';
      remove.disabled = !current;
    }
    function paint(selected = pick.value) {
      const index = Number(day.value);
      const rows = school(index, true);
      renderRows(list, rows.map(l => [
        l.time, topic(l, lang) + ' · ' + (l.cancelled ? t('Отменён', 'Cancelled') : roomText(l.room, t)),
        l.cancelled ? 'cancelled' : ''
      ]), t('На этот день уроков нет.', 'No classes on this day.'));
      fieldOptions(pick, [...school(index).map(l => [l.id, l.time + ' · ' + topic(l, lang)]),
        ['new', t('+ Новый урок', '+ Add a class')]], selected);
      loadEditor();
    }
    on(day, 'change', () => paint());
    on(pick, 'change', loadEditor);
    submit(form, () => {
      const name = clean(title.value);
      if (!name || !timePattern.test(time.value)) return announce(t('Укажи предмет и время.', 'Enter a subject and time.'), true);
      const index = Number(day.value);
      if (school(index).some(l => l.id !== pick.value && l.time === time.value))
        return announce(t('В это время уже начинается другой урок.', 'Another class starts at that time.'), true);
      const actual = state.lessons.findIndex(l => l.id === pick.value);
      if (actual < 0 && state.lessons.length >= 32)
        return announce(t('В демо помещается 32 урока.', 'The demo can hold 32 classes.'), true);
      const before = state.lessons[actual];
      while (state.lessons.some(l => l.id === 'demo-' + state.nextId)) state.nextId++;
      const id = before?.id || 'demo-' + state.nextId++;
      const item = { id, day: index, topic: before?.topic || 'biology', title: before && name === topic(before, lang) ? before.title : name,
        time: time.value, room: clean(room.value) };
      if (before) state.lessons[actual] = item;
      else state.lessons.push(item);
      paint(id);
      announce(t('В плане демо: ', 'In this demo timetable: ') + item.time + ' · ' + name + '.');
      step(before ? 1 : 2);
    });
    paint();
  }

  function changes(V) {
    const { t, lang, body, make, grid, select, input, field, row, on, button, submit, step, announce, renderRows } = V;
    const day = select(dayOptions(t), 0);
    const lesson = select([], '');
    const action = select([
      ['room', t('Сменить кабинет', 'Change room')], ['subject', t('Заменить предмет', 'Replace subject')],
      ['cancel', t('Отменить урок', 'Cancel class')]
    ], 'room');
    const entered = input('text', '', { maxlength: 40 });
    const label = field(t('Новый кабинет', 'New room'), entered);
    const summary = make('div', null, 'lesson-life__list');
    const form = make('form', null, 'lesson-life__group');
    const apply = button(t('Применить на этот день', 'Apply to this day'), null, { primary: true, type: 'submit' });
    const clear = button(t('Отменить замену', 'Undo this change'), () => {
      if (!state.changes.delete(lesson.value)) return;
      paint();
      announce(t('Восстановлено исходное расписание.', 'Original timetable restored.'));
      step(0);
    });
    form.append(grid(field(t('День', 'Day'), day), field(t('Урок', 'Class'), lesson)),
      field(t('Что изменить', 'Change'), action), label, row(apply, clear));
    body.append(form, summary);
    function paint() {
      const current = state.lessons.find(l => l.id === lesson.value);
      const override = state.changes.get(lesson.value);
      const isRoom = action.value === 'room';
      label.firstChild.textContent = isRoom ? t('Новый кабинет', 'New room') : t('Предмет на замену', 'Replacement subject');
      label.hidden = action.value === 'cancel';
      entered.maxLength = isRoom ? 16 : 40;
      entered.value = current ? isRoom ? (override?.room ?? current.room) : topic({ ...current, ...override }, lang) : '';
      apply.disabled = !current;
      clear.disabled = !override;
      renderRows(summary, school(Number(day.value), true).map(l => [
        l.time, topic(l, lang) + ' · ' + (l.cancelled ? t('Отменён', 'Cancelled') : roomText(l.room, t)),
        l.cancelled ? 'cancelled' : ''
      ]), t('Нет уроков, которые можно заменить.', 'No classes to change on this day.'));
    }
    function choose() {
      fieldOptions(lesson, school(Number(day.value)).map(l => [l.id, l.time + ' · ' + topic(l, lang)]), lesson.value);
      paint();
    }
    on(day, 'change', choose);
    on(lesson, 'change', paint);
    on(action, 'change', paint);
    submit(form, () => {
      const current = state.lessons.find(l => l.id === lesson.value);
      if (!current) return;
      const value = clean(entered.value);
      if (action.value !== 'cancel' && !value)
        return announce(t('Добавь значение для замены.', 'Enter a replacement value.'), true);
      const old = state.changes.get(current.id) || {};
      state.changes.set(current.id, action.value === 'cancel' ? { ...old, cancelled: true } :
        { ...old, cancelled: false, [action.value === 'room' ? 'room' : 'title']: value });
      announce(t('День: ', 'Changed day: ') + day.selectedOptions[0].textContent + ' · ' + current.time + '.');
      paint();
      step(action.value === 'cancel' ? 2 : 1);
    });
    choose();
  }

  function focus(V) {
    const { t, lang, body, make, output, button, field, select, row, on, step, announce, dispose } = V;
    const timer = state.focus;
    const key = output('timer');
    key.classList.add('lesson-life__timer');
    key.setAttribute('aria-live', 'off');
    const group = make('div', null, 'lesson-life__clock');
    const title = make('p', '', 'lesson-life__eyebrow');
    const next = make('p', '');
    const duration = select([[10, t('10 секунд', '10 seconds')], [20, t('20 секунд', '20 seconds')], [45, t('45 секунд', '45 seconds')]], timer.duration);
    const progress = make('progress');
    progress.setAttribute('aria-label', t('Прошло времени', 'Time elapsed'));
    let running = 0;
    const update = (silent = false) => {
      if (timer.end) timer.left = Math.max(0, Math.ceil((timer.end - performance.now()) / 1000));
      const time = asTime(timer.left);
      if (key.textContent !== time) key.textContent = time;
      const elapsed = timer.duration - timer.left;
      if (progress.value !== elapsed) progress.value = elapsed;
      if (timer.end && timer.left === 0) {
        halt();
        if (!silent) {
          announce(t('Звонок в демо. Следующий предмет показан ниже.', 'Demo bell. The next class is shown below.'));
          step(2);
        }
      }
    };
    function halt() {
      clearInterval(running);
      running = 0;
      timer.end = 0;
      start.disabled = state.absent || !liveSchool()[0] || timer.left === 0;
      pause.disabled = true;
    }
    const start = button(t('Старт', 'Start'), () => {
      if (timer.end || !timer.left || state.absent || !liveSchool()[0]) return;
      timer.end = performance.now() + timer.left * 1000;
      start.disabled = true;
      pause.disabled = false;
      running = setInterval(update, 150);
      update();
      announce(t('Таймер запущен.', 'Timer started.'));
      step(1);
    }, { primary: true });
    const pause = button(t('Пауза', 'Pause'), () => {
      update();
      halt();
      announce(t('Таймер на паузе.', 'Timer paused.'));
    });
    function reset() {
      halt();
      timer.duration = Number(duration.value);
      timer.left = timer.duration;
      progress.max = timer.duration;
      start.disabled = state.absent || !liveSchool()[0];
      update();
    }
    const restart = button(t('Сбросить', 'Reset'), () => {
      reset();
      announce(t('Таймер сброшен.', 'Timer reset.'));
      step(0);
    });
    on(duration, 'change', reset);
    const [first, upcoming] = liveSchool();
    title.textContent = state.absent ? t('Занятия сегодня на паузе', 'Classes paused today') :
      first ? topic(first, lang) + ' · ' + roomText(first.room, t) : t('Сегодня уроков нет', 'No classes today');
    next.textContent = upcoming ? t('Дальше: ', 'Next: ') + topic(upcoming, lang) : t('Дальше нет уроков.', 'No more classes.');
    group.append(title, key, progress, next);
    body.append(group, field(t('Длина демо-урока', 'Demo lesson length'), duration), row(start, pause, restart));
    progress.max = timer.duration;
    halt();
    update();
    dispose(() => { update(true); halt(); });
  }

  function absent(V) {
    const { t, lang, body, make, output, button, row, renderRows, step, announce } = V;
    const out = output('attendance');
    const rows = make('div', null, 'lesson-life__list');
    const toggle = button('', () => {
      state.absent = !state.absent;
      if (state.absent) {
        state.focus.end = 0;
        announce(t('Записи сохранены. Таймер демо на паузе.', 'Classes are kept. The demo timer is paused.'));
        step(1);
      } else {
        announce(t('Занятия снова видны в демо.', 'Classes are visible in the demo again.'));
        step(2);
      }
      paint();
    }, { primary: true });
    body.append(out, rows, row(toggle));
    function paint() {
      out.textContent = state.absent ? t('Демо-день на паузе', 'Demo day paused') : t('Обычный учебный день', 'Normal school day');
      toggle.textContent = state.absent ? t('Я выздоровел', 'I’m back') : t('Я болею сегодня', 'I’m home sick');
      toggle.setAttribute('aria-pressed', String(state.absent));
      renderRows(rows, school(0, true).map(l => [
        l.time, topic(l, lang) + ' · ' + (l.cancelled ? t('Отменён', 'Cancelled') : state.absent ? t('На паузе', 'Paused') : roomText(l.room, t)),
        l.cancelled ? 'cancelled' : state.absent ? 'paused' : ''
      ]), t('Сегодня уроков нет.', 'No classes today.'));
    }
    paint();
  }

  function tasks(V) {
    const { t, body, make, field, row, output, select, input, on, button, step, announce, submit } = V;
    const picker = select(state.draft ? [['main', t('Клетка · к пятнице', 'The cell · due Friday')],
      ['draft', state.draft.title + t(' · черновик', ' · draft')]] :
      [['main', t('Клетка · к пятнице', 'The cell · due Friday')]], 'main');
    const out = output('task-progress');
    const items = make('div', null, 'lesson-life__list');
    const stepInput = input('text', '', { maxlength: 80 });
    const form = make('form', null, 'lesson-life__group');
    const add = button(t('Добавить шаг', 'Add step'), null, { type: 'submit' });
    let last = null;
    const task = () => picker.value === 'draft' && state.draft ? state.draft : state.tasks;
    const seed = () => picker.value === 'draft' ? [] : [
      t('Прочитать § 12', 'Read section 12'), t('Нарисовать схему клетки', 'Draw the cell diagram'),
      t('Подписать части клетки', 'Label each part of the cell')
    ];
    const complete = button(t('Отметить всё', 'Complete all'), () => {
      const selected = task();
      last = { checks: [...selected.checks], target: selected };
      selected.checks.fill(true);
      sync();
      announce(t('Все шаги отмечены. Можно отменить.', 'All steps checked. You can undo this.'));
      step(2);
    }, { primary: true });
    const undo = button(t('Отменить отметку всех', 'Undo complete all'), () => {
      if (last?.target !== task()) return;
      last.target.checks = [...last.checks];
      last = null;
      sync();
      announce(t('Восстановлены предыдущие отметки.', 'Previous checkmarks restored.'));
      step(1);
    });
    function sync() {
      const model = task();
      const done = model.checks.filter(Boolean).length;
      const total = model.checks.length;
      out.textContent = done + t(' из ', ' of ') + total + t(' готово', ' done');
      complete.disabled = !total || total === done;
      undo.disabled = last?.target !== model;
      add.disabled = total >= 10;
      for (const box of items.querySelectorAll('input[type=checkbox]')) box.checked = model.checks[Number(box.dataset.index)];
    }
    function paint() {
      const model = task();
      items.replaceChildren(...[...seed(), ...model.extra].map((name, index) => {
        const box = input('checkbox');
        box.dataset.index = index;
        const slot = make('label', null, 'lesson-life__check');
        slot.append(box, make('span', name));
        return slot;
      }));
      if (!model.checks.length) items.append(make('p', t('В черновике пока нет шагов.', 'This draft has no steps yet.'), 'lesson-life__empty'));
      sync();
    }
    on(items, 'change', event => {
      const index = Number(event.target?.dataset?.index);
      if (!Number.isInteger(index)) return;
      task().checks[index] = event.target.checked;
      last = null;
      sync();
      step(task().checks.every(Boolean) ? 2 : 1);
    });
    on(picker, 'change', () => { last = null; paint(); });
    submit(form, () => {
      const text = clean(stepInput.value);
      const selected = task();
      if (!text) return announce(t('Напиши следующий шаг.', 'Enter a step first.'), true);
      if (selected.checks.length >= 10) return;
      last = null;
      selected.extra.push(text);
      selected.checks.push(false);
      stepInput.value = '';
      paint();
      announce(t('Шаг добавлен: ', 'Step added: ') + text + '.');
    });
    form.append(field(t('Новый шаг', 'New step'), stepInput), row(add));
    body.append(field(t('Задание', 'Assignment'), picker), out, items, row(complete, undo), form);
    paint();
  }

  function notes(V) {
    const { t, body, make, field, input, area, row, output, button, on, submit, step, announce } = V;
    const title = input('text', state.note[0], { maxlength: 48 });
    const text = area(state.note[1], 3, 1000);
    const count = output('note-count');
    const snapshot = make('p', '', 'lesson-life__muted');
    const form = make('form', null, 'lesson-life__group');
    function refresh() {
      const words = clean(text.value).split(/\s+/u).filter(Boolean).length;
      count.textContent = new Intl.NumberFormat(V.lang).format(words) + t(' · слов в заметке', ' · words in this note');
      snapshot.textContent = state.note[0] || state.note[1] ? t('Сохранено в демо: ', 'Saved in the demo: ') +
        (state.note[0] || t('Без названия', 'Untitled')) : t('Ещё не сохранено.', 'Not saved yet.');
    }
    function save() {
      const next = [clean(title.value), clean(text.value)];
      if (!next.some(Boolean)) {
        announce(t('Напиши название или текст заметки.', 'Enter a title or write a note.'), true);
        return null;
      }
      state.note = next;
      refresh();
      return next;
    }
    const seed = button(t('Вставить пример', 'Load sample'), () => {
      if (title.value || text.value) return;
      title.value = t('Строение клетки', 'Parts of a cell');
      text.value = t('Ядро хранит ДНК.\nМембрана отделяет клетку.\nНарисовать схему по § 12.',
        'The nucleus contains DNA.\nThe membrane encloses the cell.\nDraw the diagram from section 12.');
      seed.disabled = true;
      refresh();
    }, { disabled: Boolean(title.value || text.value) });
    const draft = button(t('Сделать черновик задания', 'Make assignment draft'), () => {
      const saved = save();
      if (!saved) return;
      const key = JSON.stringify(saved);
      if (!state.draft || state.draft.key !== key) {
        if (state.draft?.checks.some(Boolean)) {
          announce(t('Текущий черновик уже содержит отметки. Он оставлен без изменений.',
            'The current draft contains completed steps. It was left unchanged.'), true);
          return;
        }
        const phrases = saved[1].split('\n').map(clean).filter(Boolean).slice(0, 5).map(s => s.slice(0, 80));
        state.draft = { key, title: saved[0] || t('Задание из заметки', 'Assignment from note'),
          extra: phrases, checks: phrases.map(() => false) };
      }
      announce(t('Черновик доступен в «Заданиях». Исходная заметка сохранена.',
        'Draft available in Assignments. The original note is kept.'));
      step(2);
    });
    form.append(field(t('Название', 'Title'), title), field(t('Текст заметки', 'Note text'), text), count,
      row(button(t('Сохранить заметку', 'Save note'), null, { primary: true, type: 'submit' }), seed, draft), snapshot);
    on(text, 'input', () => { seed.disabled = Boolean(title.value || text.value); refresh(); });
    on(title, 'input', () => { seed.disabled = Boolean(title.value || text.value); });
    submit(form, () => {
      if (!save()) return;
      announce(t('Заметка сохранена для этой вкладки.', 'Note saved for this tab.'));
      step(1);
    });
    body.append(form);
    refresh();
  }

  function grades(V) {
    const { t, lang, body, make, grid, field, input, output, row, button, on, step, announce, submit } = V;
    const scale = state.prefs.scale;
    const mean = output('average');
    const forecast = output('forecast');
    const chips = make('div', null, 'lesson-life__chips');
    chips.setAttribute('role', 'group');
    chips.setAttribute('aria-label', t('Оценки для редактирования', 'Grades to edit'));
    let editing = -1;
    const form = make('form', null, 'lesson-life__group');
    const mark = input('number', '', { min: 1, max: scale, step: 1, required: '', inputmode: 'numeric' });
    const target = input('number', String(state.goal), { min: 1, max: scale, step: '0.1', inputmode: 'decimal' });
    const add = button(t('Добавить оценку', 'Add grade'), null, { primary: true, type: 'submit' });
    const remove = button(t('Убрать последнюю', 'Remove last grade'), () => {
      state.grades.pop();
      editing = -1;
      mark.value = '';
      announce(t('Последняя оценка удалена.', 'Last grade removed.'));
      update();
      step(1);
    });
    const cancel = button(t('Отменить правку оценки', 'Cancel grade edit'), () => {
      editing = -1;
      mark.value = '';
      update();
    });
    const fmt = n => new Intl.NumberFormat(lang, { maximumFractionDigits: 2 }).format(n);
    function update() {
      const total = state.grades.length;
      const sum = state.grades.reduce((a, b) => a + b, 0);
      const required = Math.ceil(state.goal * (total + 1) - sum - 1e-9);
      // Reuse chips so editing and forecast changes do not drop keyboard focus.
      while (chips.children.length > total) chips.lastElementChild.remove();
      state.grades.forEach((value, index) => {
        let chip = chips.children[index];
        if (!chip) {
          chip = button('', () => { editing = index; mark.value = state.grades[index]; update(); });
          chips.append(chip);
        }
        chip.textContent = String(value);
        chip.setAttribute('aria-label', t('Изменить оценку ', 'Edit grade ') + (index + 1) + ': ' + value);
        chip.setAttribute('aria-pressed', String(index === editing));
      });
      mean.textContent = total ? t('Средний балл: ', 'Average: ') + fmt(sum / total) + ' / ' + scale : t('Оценок пока нет.', 'No grades yet.');
      forecast.textContent = required > scale ? t('Одной оценкой до цели не дойти.', 'One more grade won’t reach the target.') :
        required <= 1 ? t('Следующая оценка может быть любой.', 'Any next grade will meet the target.') :
        t('Следующая оценка: не ниже ', 'Next grade needed: at least ') + required + '.';
      add.textContent = editing < 0 ? t('Добавить оценку', 'Add grade') : t('Сохранить оценку', 'Save grade');
      add.disabled = editing < 0 && total >= 12;
      cancel.hidden = editing < 0;
      remove.disabled = !total;
    }
    function readGoal() {
      const goal = target.valueAsNumber;
      if (Number.isFinite(goal) && goal >= 1 && goal <= scale && target.validity.valid) state.goal = goal;
      update();
    }
    on(target, 'input', readGoal);
    on(target, 'change', () => { if (!target.validity.valid || !target.value) target.value = String(state.goal); });
    submit(form, () => {
      const value = mark.valueAsNumber;
      if (!Number.isInteger(value) || value < 1 || value > scale || (editing < 0 && state.grades.length >= 12)) return;
      const updateExisting = editing >= 0;
      if (updateExisting) state.grades[editing] = value;
      else state.grades.push(value);
      editing = -1;
      mark.value = '';
      update();
      announce((updateExisting ? t('Оценка изменена: ', 'Grade changed: ') : t('Добавлена оценка: ', 'Grade added: ')) + value + '.');
      step(2);
    });
    form.append(grid(field(t('Оценка (1–', 'Grade (1–') + scale + ')', mark), field(t('Цель по среднему', 'Target average'), target)), row(add, remove, cancel));
    body.append(mean, chips, form, forecast);
    update();
  }

  function alerts(V) {
    const { t, body, make, field, grid, input, output, row, button, submit, step, announce } = V;
    const demo = state.reminder;
    const form = make('form', null, 'lesson-life__group');
    const title = input('text', demo.item?.title || t('Домашнее задание', 'Homework'), { required: '', maxlength: 48 });
    const time = input('time', demo.item ? asTime(demo.item.due % 1440) : '08:35', { required: '' });
    const clock = output('demo-clock');
    const alert = output('demo-reminder');
    const go = button(t('Довести часы до сигнала', 'Advance to reminder'), () => {
      if (!demo.item) return;
      demo.now = demo.item.due;
      paint();
      announce(t('Сигнал появился только в этом демо.', 'The reminder appeared in this demo only.'));
      step(2);
    });
    const postpone = button(t('Отложить на 5 минут', 'Snooze for 5 minutes'), () => {
      if (!demo.item || demo.now < demo.item.due) return;
      demo.item.due = demo.now + 5;
      paint();
      announce(t('Новое время: ', 'New time: ') + asTime(demo.item.due % 1440));
      step(1);
    });
    const clear = button(t('Отменить сигнал', 'Cancel reminder'), () => {
      demo.item = null;
      paint();
      announce(t('Сигнал удалён из демо.', 'Reminder removed from the demo.'));
      step(0);
    });
    function paint() {
      const item = demo.item;
      const due = item && demo.now >= item.due;
      const laterDay = item && Math.floor(item.due / 1440) > Math.floor(demo.now / 1440);
      clock.textContent = t('Часы демо · ', 'Demo clock · ') + asTime(demo.now % 1440);
      alert.textContent = !item ? t('Нет запланированного сигнала.', 'No reminder scheduled.') :
        due ? t('Пора: ', 'Due: ') + item.title :
        t('Ожидается: ', 'Scheduled: ') + item.title + ' · ' + asTime(item.due % 1440) + (laterDay ? t(' завтра', ' tomorrow') : '');
      postpone.disabled = !due;
      go.disabled = !item || Boolean(due);
      clear.disabled = !item;
    }
    submit(form, () => {
      const name = clean(title.value);
      if (!name || !timePattern.test(time.value)) return announce(t('Укажи название и время.', 'Enter a title and time.'), true);
      const day = Math.floor(demo.now / 1440) * 1440;
      const target = day + toMinutes(time.value);
      demo.item = { title: name, due: target < demo.now ? target + 1440 : target };
      paint();
      announce(t('Сигнал поставлен только внутри демо.', 'Reminder scheduled inside the demo only.'));
      step(1);
    });
    form.append(grid(field(t('Название', 'Title'), title), field(t('Время сигнала', 'Reminder time'), time)),
      row(button(t('Поставить сигнал', 'Schedule reminder'), null, { primary: true, type: 'submit' })));
    body.append(clock, form, alert, row(go, postpone, clear));
    paint();
  }

  const widgetWords = {
    ru: ['Следующий урок', 'Кабинет', 'До звонка', 'На паузе', 'Уроков нет', 'Сегодня'],
    en: ['Next class', 'Room', 'Time left', 'Paused', 'No classes', 'Today'],
    ro: ['Următoarea lecție', 'Sala', 'Timp rămas', 'Pauză', 'Nicio lecție', 'Astăzi']
  };
  function drawWidget(V, card) {
    const prefs = state.prefs;
    const layout = state.layout;
    const lang = prefs.language === 'auto' ? V.lang : prefs.language;
    const words = widgetWords[lang];
    const [first, later] = liveSchool();
    card.lang = lang;
    card.dataset.light = String(prefs.theme === 'light');
    card.dataset.size = layout.size;
    card.style.setProperty('--local-surface', SKINS[prefs.theme]);
    card.style.setProperty('--local-accent', ACCENTS[prefs.accent]);
    const values = {
      clock: [words[2], state.absent ? words[3] : first ? asTime(state.focus.left) : '—'],
      room: [words[1], first?.room || '—'],
      next: [words[0], topic(later, lang) || '—']
    };
    card.replaceChildren(V.make('span', words[5], 'lesson-life__eyebrow'),
      V.make('strong', topic(first, lang) || words[4], 'lesson-life__preview-heading'));
    for (const key of layout.order) {
      if (!layout.visible.includes(key)) continue;
      const item = V.pair(...values[key]);
      item.dataset.block = key;
      card.append(item);
    }
  }

  function widget(V) {
    const { t, body, make, field, select, input, on, row, grid, button, step, announce } = V;
    const layout = state.layout;
    const card = make('div', null, 'lesson-life__preview');
    const names = { clock: t('Таймер', 'Timer'), room: t('Кабинет', 'Room'), next: t('Следующий урок', 'Next class') };
    const options = Object.entries(names).map(([key, name]) => [key, name]);
    const pick = select(options, 'clock');
    const size = select([['wide', t('Широкий', 'Wide')], ['compact', t('Компактный', 'Compact')]], layout.size);
    const choices = make('div', null, 'lesson-life__list');
    const move = delta => {
      const index = layout.order.indexOf(pick.value);
      const swap = index + delta;
      if (swap < 0 || swap >= layout.order.length || index < 0) return;
      [layout.order[index], layout.order[swap]] = [layout.order[swap], layout.order[index]];
      paint();
      announce(t('Блок «', 'Moved ') + names[pick.value] + t('» перемещён.', '.'));
      step(2);
    };
    const up = button(t('Выше', 'Move up'), () => move(-1));
    const down = button(t('Ниже', 'Move down'), () => move(1));
    for (const [key, label] of options) {
      const box = input('checkbox');
      box.checked = layout.visible.includes(key);
      const option = make('label', null, 'lesson-life__check');
      option.append(box, make('span', label));
      choices.append(option);
      on(box, 'change', () => {
        if (box.checked) layout.visible.push(key);
        else layout.visible = layout.visible.filter(id => key !== id);
        paint();
        announce(t('Предпросмотр обновлён.', 'Widget preview updated.'));
        step(1);
      });
    }
    function paint() {
      drawWidget(V, card);
      const index = layout.order.indexOf(pick.value);
      up.disabled = index <= 0;
      down.disabled = index >= layout.order.length - 1;
    }
    on(size, 'change', () => { layout.size = size.value; paint(); step(1); });
    on(pick, 'change', paint);
    body.append(card, choices, grid(field(t('Размер', 'Size'), size), field(t('Блок для перемещения', 'Block to move'), pick)), row(up, down));
    paint();
  }

  function setup(V) {
    const { t, body, make, field, grid, select, on, announce, step } = V;
    const prefs = state.prefs;
    const skin = select([['amoled', 'AMOLED'], ['graphite', t('Графит', 'Graphite')], ['light', t('Светлая', 'Light')]], prefs.theme);
    const accent = select([['mint', t('Фирменный зелёный', 'Lesson green')], ['ice', t('Голубой', 'Ice blue')],
      ['plum', t('Сиреневый', 'Lilac')]], prefs.accent);
    const language = select([['auto', t('Как на сайте', 'Match website')], ['ru', 'Русский'], ['en', 'English'], ['ro', 'Română']], prefs.language);
    const scale = select([[10, t('10 баллов', '10 points')], [5, t('5 баллов', '5 points')]], prefs.scale);
    const card = make('div', null, 'lesson-life__preview');
    body.append(card, grid(field(t('Тема', 'Theme'), skin), field(t('Акцент', 'Accent'), accent),
      field(t('Язык превью', 'Preview language'), language), field(t('Шкала оценок', 'Grading scale'), scale)));
    function paint() { drawWidget(V, card); }
    on(skin, 'change', () => { prefs.theme = skin.value; paint(); step(1); });
    on(accent, 'change', () => { prefs.accent = accent.value; paint(); step(1); });
    on(language, 'change', () => { prefs.language = language.value; paint(); step(1); });
    on(scale, 'change', () => {
      const num = Number(scale.value);
      if (num === prefs.scale) return;
      const ratio = num / prefs.scale;
      state.grades = state.grades.map(n => Math.max(1, Math.round(n * ratio)));
      state.goal = Math.min(num, Math.max(1, Math.round(state.goal * ratio * 10) / 10));
      prefs.scale = num;
      announce(t('Оценки пересчитаны только в демо.', 'Grades rescaled in this demo only.'));
      step(2);
    });
    paint();
  }

  const WORK = 'lesson-web-demo';
  const DUMP_VERSION = 1;
  const backupData = () => ({ lessons: copy(state.lessons), note: [...state.note], grades: [...state.grades], scale: state.prefs.scale });
  const backupState = () => JSON.stringify([backupData(), [...state.changes]]);
  const backupText = data => JSON.stringify({ kind: WORK, version: DUMP_VERSION, data }, null, 2);
  const exact = (object, names) => object && typeof object === 'object' && !Array.isArray(object) &&
    Object.keys(object).length === names.length && names.every(key => own(object, key));
  const boundedText = (str, size) => typeof str === 'string' && str.length <= size && str === clean(str);

  function parseBackup(raw) {
    if (raw.length > 12000) return null;
    let wrapped;
    try { wrapped = JSON.parse(raw); } catch (_) { return null; }
    if (!exact(wrapped, ['kind', 'version', 'data']) || wrapped.kind !== WORK || wrapped.version !== DUMP_VERSION) return null;
    const data = wrapped.data;
    if (!exact(data, ['lessons', 'note', 'grades', 'scale']) || ![5, 10].includes(data.scale) ||
        !Array.isArray(data.lessons) || data.lessons.length > 32 || !Array.isArray(data.note) || data.note.length !== 2 ||
        !boundedText(data.note[0], 48) || !boundedText(data.note[1], 1000) || !Array.isArray(data.grades) ||
        data.grades.length > 12 || !data.grades.every(g => Number.isInteger(g) && g >= 1 && g <= data.scale)) return null;
    const ids = new Set();
    const times = new Set();
    for (const lesson of data.lessons) {
      if (!exact(lesson, ['id', 'day', 'topic', 'title', 'time', 'room']) ||
          typeof lesson.id !== 'string' || !/^[a-z][a-z0-9-]{0,30}$/.test(lesson.id) || ids.has(lesson.id) ||
          !Number.isInteger(lesson.day) || lesson.day < 0 || lesson.day > 4 ||
          typeof lesson.topic !== 'string' || !own(SUBJECTS, lesson.topic) ||
          !boundedText(lesson.title, 40) || !boundedText(lesson.room, 16) || typeof lesson.time !== 'string' ||
          !timePattern.test(lesson.time) || times.has(lesson.day + ':' + lesson.time)) return null;
      ids.add(lesson.id); times.add(lesson.day + ':' + lesson.time);
    }
    // Construct from allowed fields so input never mutates a prototype.
    return { lessons: data.lessons.map(l => ({ id: l.id, day: l.day, topic: l.topic, title: l.title, time: l.time, room: l.room })),
      note: [...data.note], grades: [...data.grades], scale: data.scale };
  }

  function restoreDemo(data, changes) {
    state.lessons = data.lessons;
    state.note = data.note;
    state.grades = data.grades;
    state.prefs.scale = data.scale;
    state.goal = Math.min(state.goal, data.scale);
    state.changes = changes || new Map();
    while (state.lessons.some(l => l.id === 'demo-' + state.nextId)) state.nextId++;
  }

  function backup(V) {
    const { t, root, body, make, output, area, field, row, button, on, step, announce, dispose } = V;
    const raw = area('', 4, 12000);
    raw.spellcheck = false;
    raw.classList.add('lesson-life__json');
    raw.placeholder = t('Нажми «Показать пример»', 'Select “Show example”');
    const preview = output('backup-count');
    let verified = null;
    const pendingUrls = new Map();
    const exampleData = () => ({ lessons: copy(INITIAL_LESSONS).slice(0, 3),
      note: [t('Клетка', 'The cell'), t('Повторить роль ядра.', 'Review what the nucleus does.')], grades: [8, 9, 10], scale: 10 });
    const exportButton = button(t('Скачать пример JSON', 'Download example JSON'), () => {
      const stream = new Blob([backupText(exampleData()) + '\n'], { type: 'application/json;charset=utf-8' });
      const link = make('a');
      const url = URL.createObjectURL(stream);
      link.href = url;
      link.download = 'lesson-demo-example.json';
      link.hidden = true;
      root.append(link);
      link.click();
      link.remove();
      const id = setTimeout(() => { URL.revokeObjectURL(url); pendingUrls.delete(url); }, 1500);
      pendingUrls.set(url, id);
      announce(t('Пример JSON подготовлен к скачиванию.', 'The example JSON is ready to download.'));
      step(0);
    });
    dispose(() => {
      for (const [url, id] of pendingUrls) { clearTimeout(id); URL.revokeObjectURL(url); }
      pendingUrls.clear();
    });
    const sample = button(t('Показать пример', 'Show example'), () => {
      raw.value = backupText(exampleData());
      invalidate();
      announce(t('Можно изменить пример и проверить его.', 'Edit the example, then validate it.'));
      step(0);
    });
    function invalidate() {
      verified = null;
      preview.textContent = '';
      apply.disabled = true;
    }
    const validate = button(t('Проверить JSON', 'Validate JSON'), () => {
      const parsed = parseBackup(raw.value);
      invalidate();
      if (!parsed) {
        announce(t('Ожидается JSON-пример этого сайта. Проверь формат, даты и оценки.',
          'This expects the website’s example format. Check the JSON, class times, and grades.'), true);
        return;
      }
      verified = { parsed, raw: raw.value };
      preview.textContent = t('Уроков: ', 'Classes: ') + parsed.lessons.length +
        t(' · Заметок: ', ' · Notes: ') + Number(parsed.note.some(Boolean)) + t(' · Оценок: ', ' · Grades: ') + parsed.grades.length;
      apply.disabled = false;
      announce(t('Пример проверен. Демо пока не изменилось.', 'Example validated. Demo data has not changed.'));
      step(1);
    }, { primary: true });
    const apply = button(t('Заменить данные демо', 'Replace demo data'), () => {
      if (!verified || verified.raw !== raw.value) return;
      const before = backupData();
      const changes = new Map(state.changes);
      const goal = state.goal;
      restoreDemo(verified.parsed);
      state.undo = { before, changes, goal, after: backupState() };
      undo.disabled = false;
      invalidate();
      announce(t('Заменены уроки, заметка и оценки только на этой странице.',
        'Classes, the note and grades were replaced only on this page.'));
      step(2);
    }, { disabled: true });
    const undo = button(t('Отменить замену', 'Undo replacement'), () => {
      const saved = state.undo;
      if (!saved || backupState() !== saved.after) {
        undo.disabled = true;
        state.undo = null;
        announce(t('После замены данные изменились. Они оставлены без изменений.',
          'Demo data changed after the replacement. Your newer changes were kept.'), true);
        return;
      }
      restoreDemo(saved.before, saved.changes);
      state.goal = saved.goal;
      state.undo = null;
      undo.disabled = true;
      invalidate();
      announce(t('Восстановлены предыдущие данные демо.', 'Previous demo data restored.'));
      step(0);
    }, { disabled: !state.undo });
    on(raw, 'input', invalidate);
    body.append(row(sample, exportButton), field(t('JSON-пример', 'Example JSON'), raw), preview, row(validate, apply, undo));
  }

  function updates(V) {
    const { t, body, make, grid, select, field, row, output, button, on, step } = V;
    const releases = {
      '9.15': [
        ['school', t('Срок задания к следующему уроку с учётом замен и отмен.', 'Set homework due for the next class, accounting for changes and cancellations.')],
        ['school', t('Черновик задания из заметки без автоматического срока.', 'Make an assignment draft from a note without setting a due date.')],
        ['school', t('Передача именно выбранной страницы PDF в чат после подтверждения.', 'Send the exact selected PDF page to chat after confirming.')],
        ['device', t('LessWear: офлайн-правка в очереди до подтверждения телефона.', 'LessWear can queue an offline edit until confirmed by the phone.')]
      ],
      '9.16': [
        ['device', t('Анимация Lesson Fold начинается после системной заставки.', 'The Lesson Fold animation starts after the Android splash screen.')],
        ['school', t('На экране урока больше нет нижней кнопки выхода; меню открывают три свайпа вверх.', 'Lesson mode hides the bottom exit button; three upward swipes open the quick menu.')],
        ['device', t('Системный «Назад» и действие TalkBack сохранены.', 'System Back and the TalkBack action still work.')],
        ['device', t('LessWear остаётся на 0.2.58, iOS-пакета в этом выпуске нет.', 'LessWear stays at 0.2.58. This release does not include an iOS package.')]
      ]
    };
    const version = select([['9.16', '9.16'], ['9.15', '9.15']], '9.16');
    const filter = select([['all', t('Все изменения', 'All changes')], ['school', t('Учёба', 'School')], ['device', t('Устройства', 'Devices')]], 'all');
    const comparison = output('version-compare');
    const list = make('ul', null, 'lesson-life__bullets');
    const compare = button(t('Сравнить с 9.15', 'Compare with 9.15'), () => {
      comparison.textContent = version.value === '9.16' ?
        t('9.16 новее 9.15. Для Android это обновление заставки и режима урока.',
          '9.16 is newer than 9.15. Its Android changes focus on startup and lesson mode.') :
        t('Выбрана базовая версия 9.15. Выбери 9.16 для сравнения.', '9.15 is the reference version. Select 9.16 to compare.');
      step(2);
    }, { primary: true });
    const paint = () => {
      list.replaceChildren(...releases[version.value].filter(([type]) => filter.value === 'all' || filter.value === type)
        .map(([, note]) => make('li', note)));
      comparison.textContent = t('Предварительная версия Android ', 'Android preview release ') + version.value;
    };
    on(version, 'change', () => { paint(); step(1); });
    on(filter, 'change', paint);
    body.append(grid(field(t('Версия', 'Version'), version), field(t('Показать', 'Show'), filter)),
      comparison, list, row(compare));
    paint();
  }

  function wear(V) {
    const { t, body, make, field, input, output, grid, row, button, renderRows, submit, step, announce } = V;
    const link = state.wear;
    const queue = output('wear-queue');
    const previews = make('div', null, 'lesson-life__list');
    const stats = make('div', null, 'lesson-life__list');
    const form = make('form', null, 'lesson-life__group');
    const time = input('time', link.cached.time, { required: '' });
    const room = input('text', link.cached.room, { maxlength: 16, required: '' });
    function send() {
      if (!link.online || !link.queue) return false;
      const pending = link.queue;
      link.queue = null;
      if (pending.token <= link.lastToken) return false;
      link.lastToken = pending.token;
      link.source = { ...pending.value };
      link.applied++;
      return true;
    }
    const connection = button('', () => {
      link.online = !link.online;
      const sent = send();
      paint();
      announce(sent ? t('Правка применена один раз к макету телефона.', 'The edit was applied once to the phone preview.') :
        link.online ? t('Демо-телефон подключён, нет новой правки.', 'Demo phone connected. No new edit to apply.') :
          t('Демо-телефон отключён. Расписание осталось на браслете.', 'Demo phone disconnected. The band preview kept its timetable.'));
      step(link.online ? 2 : 1);
    });
    const resend = button(t('Повторить передачу', 'Retry transfer'), () => {
      if (!link.online) return;
      const sent = send();
      paint();
      announce(sent ? t('Очередь передана в макет телефона.', 'Queued edit sent to the phone preview.') :
        t('Новой правки нет. Дубликат не записан.', 'No new edit. No duplicate recorded.'));
      step(2);
    });
    function paint() {
      const p = link.source;
      const local = link.cached;
      queue.textContent = (link.online ? t('Демо-связь включена', 'Demo connection on') : t('Демо без телефона', 'Demo phone offline')) +
        t(' · В очереди: ', ' · Queued: ') + Number(Boolean(link.queue));
      renderRows(previews, [
        [t('Браслет · Алгебра', 'Band · Algebra'), local.time + ' · ' + roomText(local.room, t)],
        [t('Телефон · Алгебра', 'Phone · Algebra'), p.time + ' · ' + roomText(p.room, t)]
      ]);
      renderRows(stats, [[t('Записей на макете телефона', 'Writes to phone preview'), String(link.applied)]]);
      connection.textContent = link.online ? t('Отключить демо-телефон', 'Disconnect demo phone') :
        t('Подключить демо-телефон', 'Connect demo phone');
      connection.setAttribute('aria-pressed', String(link.online));
      resend.disabled = !link.online || !link.lastToken;
    }
    submit(form, () => {
      const value = { time: time.value, room: clean(room.value) };
      if (!value.room || !timePattern.test(value.time)) {
        announce(t('Укажи время и кабинет.', 'Enter a start time and room.'), true);
        return;
      }
      if (link.cached.time === value.time && link.cached.room === value.room) {
        announce(t('Расписание не изменилось.', 'The timetable did not change.'));
        return;
      }
      link.cached = value;
      link.queue = link.source.time !== value.time || link.source.room !== value.room ?
        { value, token: ++link.token } : null;
      const sent = send();
      paint();
      announce(sent ? t('Макет телефона получил это изменение.', 'The phone preview received this edit.') : link.queue ?
        t('Правка сохранена на макете браслета, но ещё не отправлена.', 'Saved on the band preview, not sent yet.') :
        t('Возвращено исходное расписание. Очередь очищена.', 'Original timetable restored. The queue is empty.'));
      step(sent ? 2 : 1);
    });
    form.append(grid(field(t('Начало урока', 'Class start'), time), field(t('Кабинет', 'Room'), room)),
      row(button(t('Сохранить на браслете', 'Save on band'), null, { primary: true, type: 'submit' })));
    body.append(queue, previews, form, row(connection, resend), stats);
    paint();
  }

  const handlers = {
    plan: [plan, t => t('Измени урок или добавь новый. Это пример недели для этой вкладки.', 'Edit or add a class in this tab’s sample week.')],
    focus: [focus, t => t('Запусти короткий таймер. Он остановится, если закрыть демо.', 'Start a short countdown. Closing the demo pauses it.')],
    changes: [changes, t => t('Измени кабинет или отмени отдельный урок. Остальные дни не изменятся.', 'Change a room or cancel one class without affecting the other days.')],
    absent: [absent, t => t('Пауза выключает таймер демо на сегодня, но не удаляет уроки.', 'Pause the demo timer for today without deleting the timetable.')],
    tasks: [tasks, t => t('Отмечай шаги, добавляй свои или открой черновик из «Заметок».', 'Check off steps, add your own, or open a draft from Notes.')],
    notes: [notes, t => t('Напиши короткую заметку. Черновик можно открыть в демо «Задания».', 'Write a note. A draft can be opened in the Assignments demo.')],
    grades: [grades, t => t('Среднее пересчитывается по оценкам в демо. Прогноз смотрит на одну следующую оценку.', 'The demo recalculates the average. The forecast assumes one more grade.')],
    alerts: [alerts, t => t('Это часы демо. Телефон не прозвонит и уведомлений не будет.', 'These are demo clocks. Your device will not ring or post notifications.')],
    widget: [widget, t => t('Переставляй блоки в предпросмотре. На телефон ничего не устанавливается.', 'Reorder blocks in this preview. Nothing is installed on your phone.')],
    setup: [setup, t => t('Применяется только к демо: сайт и настройки телефона не меняются.', 'Only the demo changes, not this website or your phone settings.')],
    backup: [backup, t => t('Работает только с JSON-примером сайта. Не вставляй настоящую копию Lesson.', 'Use only the website’s example JSON. Don’t paste a real Lesson backup.')],
    updates: [updates, t => t('Два опубликованных предрелиза в примере. Проверки интернета и установки нет.', 'Two published preview releases in this example. No online check or installation.')],
    wear: [wear, t => t('Макет браслета и телефона в браузере. Реальной связи и Bluetooth нет.', 'Band and phone previews in your browser. No actual connection or Bluetooth.')]
  };
  window.LessonTryLife = Object.freeze(Object.fromEntries(Object.entries(handlers).map(([id, [render, intro]]) => [
    id, (host, ctx) => {
      const view = frame(host, ctx, intro);
      if (!view) return;
      try { render(view); } catch (error) { view.abort(); throw error; }
      return view.abort;
    }
  ])));
})();
