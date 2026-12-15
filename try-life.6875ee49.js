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
    focus: { duration: 20, left: 20, end: 0, phase: 'ready' },
    undo: null
  };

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

  const widgetWords = {
    ru: ['Следующий урок', 'Кабинет', 'До звонка', 'На паузе', 'Уроков нет', 'Сегодня'],
    en: ['Next class', 'Room', 'Time left', 'Paused', 'No classes', 'Today'],
    ro: ['Următoarea lecție', 'Sala', 'Timp rămas', 'Pauză', 'Nicio lecție', 'Astăzi']
  };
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

  // 260×224 logical px projected by the gallery. Every page lives on the same face.
  function element(doc, tag, text = '', name = '') {
    const node = doc.createElement(tag);
    if (text) node.textContent = text;
    if (name) node.className = name;
    return node;
  }
  let labelSerial = 0;
  function cockpit(host, ctx) {
    const controller = new AbortController();
    if (ctx.signal?.aborted) return null;
    const doc = host.ownerDocument;
    const cc = (kind, text = '', name = '') => element(doc,kind,text,name);
    const lang = ctx.lang === 'en' ? 'en' : 'ru';
    const t = (r,e) => lang === 'ru' ? r : e;
    const root = cc('section','','life-cockpit');
    root.dataset.life = ctx.id;
    root.lang = lang;
    const screens = cc('div','','lc-life-screens');
    const toast = cc('p','','lc-life-toast');
    toast.setAttribute('role','status');
    toast.setAttribute('aria-atomic','true');
    root.append(screens,toast);
    host.replaceChildren(root);
    const pages = new Map();
    const handlers = [];
    let active = null;
    let toastTimer = 0;
    function cleanup() {
      if (controller.signal.aborted) return;
      controller.abort();
      ctx.signal?.removeEventListener('abort',cleanup);
      clearTimeout(toastTimer);
      for (const dispose of handlers) dispose();
    }
    ctx.signal?.addEventListener('abort',cleanup,{once:true});
    function on(el, event, fn) { el.addEventListener(event,fn,{signal:controller.signal}); }
    function result(message, error = false) {
      toast.textContent = message;
      toast.dataset.tone = error ? 'error' : 'normal';
      toast.dataset.shown = '';
      clearTimeout(toastTimer);
      toastTimer = setTimeout(() => { delete toast.dataset.shown; },error ? 3400 : 2300);
    }
    function page(id, ...nodes) {
      const render = cc('div','','lc-life-page');
      render.dataset.page = id;
      render.hidden = true;
      render.append(...nodes);
      pages.set(id,render);
      screens.append(render);
      return render;
    }
    function show(id, updateFocus = false) {
      const before = doc.activeElement;
      active = pages.get(id);
      if (!active) return;
      for (const [name,node] of pages) node.hidden = name !== id;
      root.dataset.page = id;
      if (updateFocus && before && root.contains(before) && !active.contains(before)) {
        active.querySelector('button:not(:disabled),select,input,textarea')?.focus({preventScroll:true});
      }
    }
    function btn(id,label,fn,{text=label, primary=false, type='button'}={}) {
      const b=cc('button',text,'lc-life-btn');
      b.type=type;
      b.dataset.action=id;
      b.setAttribute('aria-label',label);
      if (primary) b.dataset.primary='';
      if (fn) on(b,'click', e => fn(e.detail === 0));
      return b;
    }
    function setLabel(node, label, text = label) {
      node.textContent = text;
      node.setAttribute('aria-label',label);
    }
    function field(label, input, compact=false) {
      const wrap=cc('label','','lc-life-field');
      if (compact) wrap.classList.add('lc-life-compact-field');
      const span=cc('span',label);
      span.id='lesson-obj-field-'+(++labelSerial);
      input.id=span.id+'-input';
      input.setAttribute('aria-labelledby',span.id);
      wrap.htmlFor=input.id;
      wrap.append(span,input);
      return wrap;
    }
    function input(kind, val='', max) {
      const node=cc('input');
      node.type=kind;
      node.value=val;
      if (max) node.maxLength=max;
      return node;
    }
    function select(opts,val) {
      const node=cc('select');
      fieldOptions(node,opts,String(val));
      return node;
    }
    function group(className,...nodes) {
      const node=cc('div','','lc-life-'+className);
      node.append(...nodes);
      return node;
    }
    function form(id,nodes,fn) {
      const node=cc('form','','lc-life-form');
      node.dataset.form=id;
      node.noValidate=true;
      node.append(...nodes);
      on(node,'submit',e=>{e.preventDefault();fn();});
      return node;
    }
    function value(id, text='') {
      const node=cc('output',text,'lc-life-value');
      node.dataset.value=id;
      return node;
    }
    function back(fn) { return btn('back',t('Назад','Back'),fn,{text:'‹'}); }
    const step = index => ctx.setStep?.(index);
    return { cc,root,doc,t,lang,on,result,page,show,btn,setLabel,field,input,select,group,form,value,back,step,
      cleanup,dispose:f=>handlers.push(f) };
  }
  const names=(V,rows)=>rows.map(([id,r,e])=>[id,V.t(r,e)]);
  const labels=[
    ['Пн','Mon'],['Вт','Tue'],['Ср','Wed'],['Чт','Thu'],['Пт','Fri']
  ];
  function calendarDate(V, read, write) {
    const current=V.value('current-day');
    const choose=(n)=>write((read()+n+5)%5,n,draw);
    const previous=V.btn('previous-day',V.t('Предыдущий день','Previous day'),()=>choose(-1),{text:'‹'});
    const next=V.btn('next-day',V.t('Следующий день','Next day'),()=>choose(1),{text:'›'});
    function draw(){
      const index=read();
      current.textContent=V.lang==='ru'?labels[index][0]:labels[index][1];
      current.setAttribute('aria-label',DAYS[index][V.lang==='ru'?0:1]);
    }
    draw();
    return {node:V.group('day',previous,current,next),draw};
  }
  function describeRow(item,V) {
    const name=topic(item,V.lang);
    return item.time + ' · ' + name + (item.cancelled ? V.t(' · Отменён',' · Cancelled') :
      item.room ? ' · ' + roomText(item.room,V.t) : '');
  }
  // Calendar leaves are in the projected model face, not over the carousel.
  // The reverse side is actual 3-D CSS geometry: same hinge, opposite normal.
  function calendarLeaves(V, thread, list) {
    const {root,cc,on,dispose}=V;
    const quiet=matchMedia('(prefers-reduced-motion: reduce)');
    let active=null;
    function clear() {
      if (!active) return;
      const old=active; active=null;
      clearTimeout(old.deadline);
      for (const animation of old.animations) animation.cancel();
      old.setup.remove();
      delete root.dataset.leafTurn;
    }
    function snapshot(host) {
      const mirror=thread.cloneNode(true);
      mirror.hidden=false;
      mirror.classList.add('lc-calendar-print');
      mirror.inert=true;
      for(const element of [mirror,...mirror.querySelectorAll('[id],[data-action],[data-value],[data-page]')])
        for(const key of ['id','data-action','data-value','data-page'])element.removeAttribute(key);
      host.append(mirror);
      const copied=mirror.querySelector('.lc-life-list');
      if(copied)copied.scrollTop=list.scrollTop;
    }
    function leaf(stack) {
      const leaf=cc('div','','lc-calendar-leaf');
      const face=cc('div','','lc-calendar-front');
      const reverse=cc('div','','lc-calendar-reverse');
      leaf.append(face,reverse);stack.append(leaf);
      snapshot(face);
      return leaf;
    }
    function turn(direction, apply, closing=false) {
      clear();
      if(quiet.matches || typeof HTMLElement.prototype.animate!=='function'){
        apply();return;
      }
      const setup=cc('div','','lc-calendar-stack');
      setup.inert=true;setup.setAttribute('aria-hidden','true');
      root.append(setup);
      let sheet, under;
      // New live data is committed immediately. Only a non-interactive printed
      // copy of the old/new page is animated, so a quick repeat cannot lose a day.
      if(direction<0&&!closing){
        under=cc('div','','lc-calendar-under');setup.append(under);snapshot(under);
        apply();sheet=leaf(setup);
      } else {
        sheet=leaf(setup);apply();
      }
      root.dataset.leafTurn=closing?'close':direction<0?'previous':'next';
      const keyframes=[
        {transform:'rotateX(0deg) translateZ(.7px)',offset:0},
        {transform:'rotateX(-37deg) translateZ(1.6px)',offset:.33},
        {transform:'rotateX(-92deg) translateZ(1.6px)',offset:.66},
        {transform:'rotateX(-128deg) translateZ(1px)',offset:1}
      ];
      const duration=closing?232:322;
      const animation=sheet.animate(keyframes,{
        duration,direction:direction<0&&!closing?'reverse':'normal',
        easing:'cubic-bezier(.34,.13,.16,1)',fill:'both'
      });
      const animations=[animation];
      if(under)animations.push(under.animate([{opacity:1},{opacity:1,offset:.72},{opacity:0}],{duration,fill:'both'}));
      const session=active={setup,animations,deadline:0};
      const done=()=>{if(active===session)clear();};
      // Covered even if compositor finish is lost after a context or tab transition.
      session.deadline=setTimeout(done,duration+144);
      return animation.finished.then(done,done);
    }
    // Accessibility changes or a parent abort never leave a leaf in midair.
    on(quiet,'change',e=>{if(e.matches)clear();});
    dispose(clear);
    return {turn,close:apply=>turn(-1,apply,true)};
  }
  function lessonsView(V, edits) {
    const {cc,t,lang,on,result,page,show,btn,field,input,select,group,form,back,step}=V;
    let day=0, chosen=null, folds=null;
    const list=group('list');
    list.setAttribute('aria-label',t('Уроки выбранного дня','Classes on selected day'));
    const note=cc('p','','lc-life-empty');
    const sort=()=>school(day,true);
    const calendar=calendarDate(V,()=>day,(index,direction,draw)=>{
      const update=()=>{day=index;paint();list.scrollTop=0;draw();};
      if(folds)folds.turn(direction,update);
      else update();
    });
    const openAdder=btn('add-class',t('Добавить урок','Add class'),key=>start(null,key),{text:'+ '+t('Урок','Class'),primary:true});
    const footer=edits?openAdder:cc('p',t('Нажми урок для замены','Tap a class to make a change'),'lc-life-note');
    const title=input('text','',40), time=input('time'), room=input('text','',16);
    const type=select(names(V,[['room','Кабинет','Room'],['title','Предмет','Subject'],['cancel','Отменить урок','Cancel class']]),'room');
    const replace=input('text','',40);
    const replaceField=field(t('Заменить на','Replace with'),replace);
    const remove=btn(edits?'remove-class':'undo-change',edits?t('Удалить урок','Remove class'):t('Отменить замену','Undo change'),key=>{
      if (!chosen) return;
      if (edits) state.lessons=state.lessons.filter(l=>l.id!==chosen);
      state.changes.delete(chosen);
      paint();
      show('main',key);
      step(2);
    },{text:'−'});
    const save=btn('save',t('Сохранить','Save'),null,{type:'submit',primary:true});
    const editor=edits ?
      form('class',[field(t('Предмет','Subject'),title),group('pair',field(t('Время','Time'), time),field(t('Кабинет','Room'),room)),
        group('foot',back(key=>show('main',key)),save,remove)],()=>{
        const item=state.lessons.find(l=>l.id===chosen);
        const subject=clean(title.value);
        if (!subject || !timePattern.test(time.value)) return result(t('Укажи предмет и время.','Enter subject and time.'),true);
        if (school(day).some(l=>l.id!==chosen&&l.time===time.value))
          return result(t('Такое время занято.','This start time is taken.'),true);
        if (!item && state.lessons.length>=32) return result(t('До 32 уроков в демо.','Demo limit: 32 classes.'),true);
        while (state.lessons.some(l=>l.id==='demo-'+state.nextId)) state.nextId++;
        const id=item?.id||'demo-'+state.nextId++;
        const val={id,day,topic:item?.topic||'biology',title:item&&subject===topic(item,lang)?item.title:subject,time:time.value,room:clean(room.value)};
        if(item) Object.assign(item,val);
        else state.lessons.push(val);
        paint();
        show('main',true);
        result(t('Сохранено в плане.','Saved to timetable.'));
        step(item?1:2);
      }) :
      form('change',[field(t('Что изменить','Change'),type),replaceField,
        group('foot',back(key=>show('main',key)),save,remove)],()=>{
        const original=state.lessons.find(l=>l.id===chosen);
        if(!original) return;
        const word=clean(replace.value);
        if(type.value!=='cancel'&&!word) return result(t('Добавь значение.','Enter a value.'),true);
        const prior=state.changes.get(chosen)||{};
        const next=type.value==='cancel'?{...prior,cancelled:true}:{...prior,cancelled:false,[type.value]:word};
        state.changes.set(chosen,next);
        paint();
        show('main',true);
        result(t('Только на этот день.','Applied to this day only.'));
        step(type.value==='cancel'?2:1);
      });
    function fillChange() {
      const original=state.lessons.find(l=>l.id===chosen);
      const row={...original,...state.changes.get(chosen)};
      replaceField.hidden=type.value==='cancel';
      replace.maxLength=type.value==='room'?16:40;
      replace.value=type.value==='room'?row.room||'':topic(row,lang);
    }
    on(type,'change',fillChange);
    function start(item,key) {
      chosen=item?.id||null;
      const original=state.lessons.find(l=>l.id===chosen);
      if(edits) {
        title.value=topic(original,lang);
        time.value=original?.time||'11:45';
        room.value=original?.room||'';
        remove.hidden=!original;
      } else {
        type.value='room';
        fillChange();
        remove.hidden=!state.changes.has(chosen);
      }
      show('edit',key);
    }
    function paint() {
      const rows=sort();
      const nodes=rows.map(item=>{
        const b=btn('class-'+item.id,describeRow(item,V),key=>start(item,key),{text:''});
        b.classList.add('lc-life-lesson');
        if(item.cancelled)b.dataset.cancelled='';
        b.replaceChildren(cc('b',item.time),cc('span',topic(item,lang)),
          cc('small',item.cancelled?t('Отмена','Cancel'):item.room||'·'));
        return b;
      });
      note.textContent=t('Уроков нет.','No classes.');
      list.replaceChildren(...(nodes.length?nodes:[note]));
    }
    const main=page('main',calendar.node,list,footer);
    main.classList.add('lc-life-planner');
    page('edit',editor);
    paint();
    show('main');
    if(edits){
      folds=calendarLeaves(V,main,list);
      V.cleanup.beforeClose=()=>{
        show('main');
        return folds.close(()=>{day=0;paint();list.scrollTop=0;calendar.draw();});
      };
    }
  }

  function focus(V) {
    const {cc,t,root,lang,on,result,page,show,btn,select,field,group,value,step,dispose}=V;
    const timer=state.focus;
    const classes=liveSchool();
    const [first,next]=classes;
    const picked=cc('strong','','lc-life-heading');
    const phaseReadout=value('lesson-phase');
    const clock=value('timer');clock.setAttribute('aria-live','off');
    const action=cc('small');
    const room=cc('span','','lc-classroom');
    room.setAttribute('aria-hidden','true');
    const camera=cc('span','','lc-classroom-camera');
    const wall=cc('span','','lc-classroom-wall');
    const door=cc('span','','lc-classroom-door');
    const sunlight=cc('span','','lc-classroom-window');
    const board=cc('span','','lc-classroom-board');
    const boardName=cc('b');
    const boardRoom=cc('small');
    board.append(boardName,boardRoom);
    wall.append(door,sunlight,board);
    const floor=cc('span','','lc-classroom-floor');
    const seats=cc('span','','lc-classroom-seats');
    for(let i=0;i<6;i++){
      const desk=cc('span','','lc-classroom-desk');
      desk.style.setProperty('--desk-column',String(i%3));
      desk.style.setProperty('--desk-row',String(Math.floor(i/3)));
      desk.append(cc('span','','lc-classroom-desktop'),cc('span','','lc-classroom-deskfoot'));
      seats.append(desk);
    }
    camera.append(wall,floor,seats);
    room.append(camera);
    const dial=cc('span','','lc-classroom-dial');
    dial.append(clock,action);
    let tick=0;
    const wheel=btn('timer-toggle',t('Старт','Start'),()=>{
      if(state.absent||!first||!timer.left)return;
      if(timer.end){
        halt();return;
      }
      timer.phase='class';
      timer.end=performance.now()+timer.left*1000;
      tick=setInterval(paint,140);
      paint();
      step(1);
    },{text:''});
    wheel.classList.add('lc-classroom-button');
    wheel.append(room,dial);
    const duration=select(names(V,[[10,'10 сек.','10 sec'],[20,'20 сек.','20 sec'],[45,'45 сек.','45 sec']]),timer.duration);
    const reset=btn('reset',t('Сбросить таймер','Reset timer'),()=>{restore();step(0);},{text:'↺'});
    function updateRemaining(){
      if(timer.end)timer.left=Math.max(0,Math.ceil((timer.end-performance.now())/1000));
    }
    function halt(silent=false){
      updateRemaining();
      clearInterval(tick);tick=0;
      if(timer.end)timer.phase=timer.left===0?'bell':'paused';
      timer.end=0;
      if(!silent)paint();
    }
    function restore(){
      halt(true);
      timer.duration=Number(duration.value);
      timer.left=timer.duration;
      timer.phase='ready';
      paint();
    }
    const setText=(node,text)=>{if(node.textContent!==text)node.textContent=text;};
    function paint(){
      updateRemaining();
      if(timer.end&&timer.left===0){
        halt(true);
        result(t('Звонок в демо.','Demo bell.'));
        step(2);
      }
      const phase=state.absent?'absent':!first?'empty':timer.phase||'ready';
      const word=phase==='class'?t('Пауза','Pause'):phase==='paused'?t('Продолжить','Resume'):
        phase==='bell'?t('Звонок','Bell'):t('Старт','Start');
      const note=phase==='class'?t('Идёт урок','Class in progress'):phase==='paused'?t('Урок на паузе','Class paused'):
        phase==='bell'?t('Перемена','Break'):phase==='absent'?t('День на паузе','Day paused'):
        phase==='empty'?t('Уроков нет','No classes'):t('До урока','Before class');
      const subject=phase==='bell'?next:first;
      const title=topic(subject,lang);
      const stamp=asTime(timer.left);
      if(root.dataset.roomPhase!==phase)root.dataset.roomPhase=phase;
      setText(clock,stamp);
      setText(action,word);
      setText(picked,phase==='bell'&&title?t('Дальше: ','Next: ')+title:topic(first,lang)||note);
      setText(phaseReadout,note);
      setText(boardName,title||note);
      setText(boardRoom,subject?.room?roomText(subject.room,t):'');
      const label=word+' · '+stamp;
      if(wheel.getAttribute('aria-label')!==label)wheel.setAttribute('aria-label',label);
      wheel.disabled=Boolean(state.absent||!first||!timer.left);
      const fraction=String(timer.left/timer.duration);
      if(dial.style.getPropertyValue('--lesson-progress')!==fraction)dial.style.setProperty('--lesson-progress',fraction);
    }
    on(duration,'change',restore);
    page('main',picked,wheel,phaseReadout,group('foot',field(t('Длина урока','Length'),duration,true),reset))
      .classList.add('lc-life-clock','lc-room-layout');
    show('main');
    paint();
    dispose(()=>halt(true));
  }

  function absent(V) {
    const {cc,t,lang,result,page,show,btn,value,group,step}=V;
    const status=value('attendance');
    const first=cc('b','','lc-life-heading');
    const count=cc('p','','lc-life-note');
    const toggle=btn('attendance-toggle',t('Поставить день на паузу','Pause school day'),()=>{
      state.absent=!state.absent;
      if(state.absent)state.focus.end=0;
      paint();
      result(state.absent?t('Записи остались в плане.','Classes stay on the timetable.'):
        t('День снова активен.','School day resumed.'));
      step(state.absent?1:2);
    },{primary:true});
    function paint(){
      const classes=liveSchool();
      status.textContent=state.absent?t('На паузе','Paused'):t('Учебный день','School day');
      first.textContent=topic(classes[0],lang)||t('Уроков нет','No classes');
      count.textContent=t('В плане: ','In timetable: ')+classes.length;
      toggle.textContent=state.absent?t('Я выздоровел','I’m back'):t('Я болею сегодня','I’m home sick');
      toggle.setAttribute('aria-label',toggle.textContent);
      toggle.setAttribute('aria-pressed',String(state.absent));
    }
    page('main',group('hero',status,first,count),toggle).classList.add('lc-life-center');
    show('main');
    paint();
  }

  function tasks(V) {
    const {cc,t,on,result,page,show,btn,select,field,input,group,form,value,back,step}=V;
    const pick=select(state.draft?[['main',t('Клетка','The cell')],['draft',state.draft.title]]:[['main',t('Клетка','The cell')]],'main');
    const checks=group('list');
    const text=input('text','',80);
    const progress=value('task-progress');
    let last=null;
    const current=()=>pick.value==='draft'?state.draft:state.tasks;
    const labels=()=>pick.value==='draft'?current().extra:
      [...[t('Прочитать § 12','Read section 12'),t('Нарисовать схему','Draw the diagram'),t('Подписать части клетки','Label cell parts')],...current().extra];
    const complete=btn('all',t('Отметить всё','Complete all'),()=>{
      if(last?.target===current()) {
        current().checks=[...last.checks];last=null;step(1);
      } else {
        last={target:current(),checks:[...current().checks]};
        current().checks.fill(true);step(2);
      }
      sync();
    },{primary:true});
    const add=btn('new-step',t('Добавить шаг','Add step'),key=>{text.value='';show('add',key);},{text:'+'});
    function sync(){
      const model=current();
      const done=model.checks.filter(Boolean).length;
      progress.textContent=done+'/'+model.checks.length;
      progress.setAttribute('aria-label',done+t(' из ',' of ')+model.checks.length+t(' готово',' done'));
      complete.disabled=(!model.checks.length||done===model.checks.length)&&last?.target!==model;
      complete.textContent=last?.target===model?t('Отменить','Undo'):t('Всё готово','All done');
      complete.setAttribute('aria-label',last?.target===model?t('Отменить отметку всех','Undo complete all'):t('Отметить всё','Complete all'));
      add.disabled=model.checks.length>=10;
      for(const node of checks.querySelectorAll('input'))node.checked=model.checks[node.dataset.check];
    }
    function paint(){
      checks.replaceChildren(...labels().map((text,i)=>{
        const label=cc('label','','lc-life-check');
        const box=input('checkbox'); box.dataset.check=i;
        label.append(box,cc('span',text)); return label;
      }));
      if(!checks.children.length)checks.append(cc('p',t('Шагов пока нет','No steps yet'),'lc-life-note'));
      sync();
    }
    on(pick,'change',()=>{last=null;paint();});
    on(checks,'change',e=>{
      if(e.target.type!=='checkbox'||!own(e.target.dataset,'check'))return;
      last=null;current().checks[e.target.dataset.check]=e.target.checked;sync();step(current().checks.every(Boolean)?2:1);
    });
    const addForm=form('task',[field(t('Новый шаг','Step name'),text),
      group('foot',back(key=>show('main',key)),btn('save-step',t('Добавить','Add'),null,{type:'submit',primary:true}))],()=>{
      const word=clean(text.value);
      if(!word)return result(t('Напиши шаг.','Name the step.'),true);
      if(current().checks.length>=10)return;
      last=null;current().extra.push(word);current().checks.push(false);paint();show('main',true);step(1);
    });
    page('main',group('strip',field(t('Задание','Assignment'),pick,true),progress),checks,group('foot',complete,add)).classList.add('lc-life-planner');
    page('add',addForm);
    show('main');paint();
  }

  function notes(V) {
    const {cc,t,on,result,page,show,btn,input,field,group,form,step}=V;
    const title=input('text',state.note[0],48);
    const text=cc('textarea');text.value=state.note[1];text.maxLength=1000;text.rows=2;
    text.placeholder=t('Напиши сюда…','Write here…');
    const seed=btn('sample',t('Вставить пример','Load sample'),()=>{
      if(title.value||text.value)return;
      title.value=t('Строение клетки','Parts of a cell');
      text.value=t('Ядро хранит ДНК.\nНарисовать схему.','The nucleus contains DNA.\nDraw the diagram.');
      seed.disabled=true;
    },{text:'⋯'});
    function save(){
      const note=[clean(title.value),clean(text.value)];
      if(!note.some(Boolean)){result(t('Напиши заметку.','Write a note.'),true);return null;}
      state.note=note;
      return note;
    }
    const draft=btn('assignment-draft',t('Сделать черновик задания','Make assignment draft'),()=>{
      const content=save();
      if(!content)return;
      const key=JSON.stringify(content);
      if(!state.draft||state.draft.key!==key){
        if(state.draft?.checks.some(Boolean)){
          result(t('Готовый черновик сохранён.','Kept the completed draft.'),true);return;
        }
        const extra=content[1].split('\n').map(clean).filter(Boolean).slice(0,5).map(line=>line.slice(0,80));
        state.draft={key,title:content[0]||t('Из заметки','From note'),extra,checks:extra.map(()=>false)};
      }
      result(t('В «Заданиях» есть черновик.','Draft available in Assignments.'));
      step(2);
    },{text:'→'});
    on(title,'input',()=>{seed.disabled=Boolean(title.value||text.value);});
    on(text,'input',()=>{seed.disabled=Boolean(title.value||text.value);});
    seed.disabled=Boolean(title.value||text.value);
    const compose=form('notes',[field(t('Название','Title'),title),field(t('Страница','Page'),text),
      group('foot',seed,btn('save',t('Сохранить заметку','Save note'),null,{text:t('Записать','Save'),type:'submit',primary:true}),draft)],()=>{
      if(save()){result(t('Записано в блокнот.','Saved in the notebook.'));step(1);}
    });
    page('main',compose);
    show('main');
  }

  function grades(V) {
    const {cc,t,lang,on,result,page,show,btn,input,field,value,group,form,back,setLabel,step}=V;
    const scale=state.prefs.scale;
    const avg=value('average');
    const forecast=value('forecast');
    const bars=group('bars');
    bars.setAttribute('aria-label',t('Оценки','Grades'));
    const mark=input('number');
    mark.min='1';mark.max=String(scale);mark.step='1';mark.inputMode='numeric';
    const target=input('number',String(state.goal));
    target.min='1';target.max=String(scale);target.step='.1';target.inputMode='decimal';
    let choice=-1;
    const remove=btn('remove-grade',t('Удалить оценку','Remove grade'),key=>{
      if(choice>=0)state.grades.splice(choice,1);
      paint(); show('main',key);step(1);
    },{text:'−'});
    const add=btn('new-grade',t('Добавить оценку','Add grade'),key=>edit(-1,key),{text:'+'});
    const goal=btn('forecast',t('Изменить цель','Set target'),key=>{
      target.value=String(state.goal);show('target',key);
    },{text:t('Цель','Target')});
    function edit(index,key) {
      choice=index;
      mark.value=index<0?'':String(state.grades[index]);
      remove.hidden=index<0;
      show('edit',key);
    }
    function paint() {
      const n=state.grades.length;
      const sum=state.grades.reduce((a,b)=>a+b,0);
      const shown=new Intl.NumberFormat(lang,{maximumFractionDigits:2});
      const required=Math.ceil((n+1)*state.goal-sum-1e-9);
      avg.textContent=n?shown.format(sum/n)+' / '+scale:'— / '+scale;
      avg.setAttribute('aria-label',t('Средний балл: ','Average: ')+avg.textContent);
      forecast.textContent=required>scale?t('Цель выше одной оценки','Needs more than one grade'):
        t('Следующая: ','Next grade: ')+(required<=1?t('любая','any'):required+'+');
      bars.replaceChildren(...state.grades.map((g,i)=>{
        const b=btn('grade-'+i,t('Изменить оценку ','Edit grade ')+(i+1)+': '+g,key=>edit(i,key),{text:String(g)});
        b.style.setProperty('--grade-level',100*g/scale+'%');
        return b;
      }));
      add.disabled=n>=12;
    }
    const editForm=form('grade',[field(t('Оценка 1–','Grade 1–')+scale,mark),
      group('foot',back(key=>show('main',key)),btn('save-grade',t('Сохранить оценку','Save grade'),null,{text:t('Сохранить','Save'),type:'submit',primary:true}),remove)],()=>{
      const g=mark.valueAsNumber;
      if(!Number.isInteger(g)||g<1||g>scale||(choice<0&&state.grades.length>=12))
        return result(t('Целая оценка от 1 до ','Whole grade from 1 to ')+scale,true);
      if(choice<0)state.grades.push(g);else state.grades[choice]=g;
      paint();show('main',true);step(2);
    });
    const targetForm=form('target',[field(t('Цель по среднему','Target average'),target),
      group('foot',back(key=>show('main',key)),btn('save-target',t('Применить цель','Apply target'),null,{text:t('Применить','Apply'),type:'submit',primary:true}))],()=>{
      const g=target.valueAsNumber;
      if(!target.validity.valid||!Number.isFinite(g)||g<1||g>scale)return result(t('Проверь цель.','Check the target.'),true);
      state.goal=g;paint();show('main',true);step(1);
    });
    page('main',avg,bars,forecast,group('foot',goal,add)).classList.add('lc-life-grades');
    page('edit',editForm);page('target',targetForm);
    show('main');paint();
  }

  function alerts(V) {
    const {cc,t,page,show,btn,result,value,input,field,group,form,step,back}=V;
    const alarm=state.reminder;
    const clock=value('demo-clock');
    const stamp=cc('small',t('Часы демо','Demo clock'));
    const reminder=value('demo-reminder');
    const title=input('text',alarm.item?.title||t('Домашнее задание','Homework'),48);
    const when=input('time',alarm.item?asTime(alarm.item.due%1440):'08:35');
    const dial=btn('clock-dial',t('Настроить сигнал','Set a reminder'),key=>show('set',key),{text:''});
    dial.classList.add('lc-life-wheel');dial.append(clock,stamp);
    const mode=btn('advance',t('Довести часы до сигнала','Advance to reminder'),()=>{
      if(!alarm.item)return;
      if(alarm.now>=alarm.item.due) {
        alarm.item.due=alarm.now+5;step(1);
        result(t('Отложено на 5 минут.','Snoozed for 5 minutes.'));
      } else {
        alarm.now=alarm.item.due;step(2);
        result(t('Только демо, без звука.','Demo only, no sound.'));
      }
      paint();
    },{text:'→',primary:true});
    const clear=btn('cancel',t('Удалить сигнал','Cancel reminder'),()=>{alarm.item=null;paint();step(0);},{text:'×'});
    function paint(){
      const due=Boolean(alarm.item&&alarm.now>=alarm.item.due);
      clock.textContent=asTime(alarm.now%1440);
      reminder.textContent=alarm.item?due?t('Пора: ','Due: ')+alarm.item.title:
        asTime(alarm.item.due%1440)+' · '+alarm.item.title:t('Нет сигнала','No reminder');
      const label=due?t('Отложить на 5 минут','Snooze for 5 minutes'):t('Довести часы до сигнала','Advance to reminder');
      mode.setAttribute('aria-label',label);
      mode.textContent=due?'+5':t('К сигналу','Advance');
      mode.disabled=clear.disabled=!alarm.item;
      dial.setAttribute('data-due',String(due));
    }
    const edit=form('alarm',[field(t('Название','Title'),title),field(t('Время сигнала','Reminder time'),when),
      group('foot',back(key=>show('main',key)),btn('set-alarm',t('Поставить сигнал','Schedule reminder'),null,{text:t('Поставить','Schedule'),type:'submit',primary:true}))],()=>{
      const name=clean(title.value);
      if(!name||!timePattern.test(when.value))return result(t('Укажи название и время.','Enter title and time.'),true);
      const target=Math.floor(alarm.now/1440)*1440+toMinutes(when.value);
      alarm.item={title:name,due:target<alarm.now?target+1440:target};
      paint();show('main',true);step(1);
    });
    page('main',dial,reminder,group('foot',mode,clear)).classList.add('lc-life-clock');
    page('set',edit);show('main');paint();
  }

  function liveWidget(V) {
    const {cc,t,lang,on,result,page,show,btn,field,select,value,group,back,step}=V;
    const layout=state.layout;
    const chosen=()=>layout.order.find(key=>key===selection);
    let selection='clock';
    const first=value('widget-subject');
    const blocks=group('list');
    const vbutton=btn('layout',t('Размер и видимость','Size and visibility'),key=>show('layout',key),{text:'⚙'});
    const moving=value('widget-moving');
    const size=select(names(V,[['wide','Широко','Wide'],['compact','Компактно','Compact']]),layout.size);
    const visibility=group('list');
    const icons={clock:'◴',room:'#',next:'→'};
    function move(delta){
      const index=layout.order.indexOf(chosen());
      const to=index+delta;
      if(index<0||to<0||to>=layout.order.length)return;
      [layout.order[index],layout.order[to]]=[layout.order[to],layout.order[index]];
      paint();show('main',true);step(2);
    }
    const up=btn('move-up',t('Выше','Move up'),()=>move(-1),{text:'↑'});
    const down=btn('move-down',t('Ниже','Move down'),()=>move(1),{text:'↓'});
    function paint(){
      const L=state.prefs.language==='auto'?lang:state.prefs.language;
      const words=widgetWords[L];
      const [now,next]=liveSchool();
      const names={ clock:words[2], room:words[1], next:words[0] };
      const text={clock:state.absent?words[3]:now?asTime(state.focus.left):'—',room:now?.room||'—',next:topic(next,L)||'—'};
      first.textContent=topic(now,L)||words[4];first.lang=L;
      blocks.dataset.size=layout.size;blocks.lang=L;
      blocks.replaceChildren(...layout.order.filter(key=>layout.visible.includes(key)).map(key=>{
        const b=btn('widget-'+key,names[key]+' · '+text[key],keyboard=>{
          selection=key;moving.textContent=names[key];syncSelection();show('move',keyboard);
        },{text:icons[key]+' '+text[key]});
        b.dataset.block=key;
        return b;
      }));
      if (!blocks.children.length) blocks.append(cc('p',t('Блоки скрыты','Blocks hidden'),'lc-life-note'));
      syncSelection();
    }
    function syncSelection(){
      const enabled=layout.visible.includes(selection);
      const index=layout.order.indexOf(selection);
      for(const b of blocks.querySelectorAll('button'))b.setAttribute('aria-pressed',String(b.dataset.block===selection));
      up.disabled=!enabled||index<1;
      down.disabled=!enabled||index<0||index>=layout.order.length-1;
    }
    for(const [key,name] of Object.entries({clock:t('Таймер','Timer'),room:t('Кабинет','Room'),next:t('Дальше','Next')})){
      const row=btn('toggle-'+key,name,()=>{
        if(layout.visible.includes(key))layout.visible=layout.visible.filter(k=>k!==key);
        else layout.visible.push(key);
        row.setAttribute('aria-pressed',String(layout.visible.includes(key)));
        paint();step(1);
      });
      row.setAttribute('aria-pressed',String(layout.visible.includes(key)));visibility.append(row);
    }
    on(size,'change',()=>{layout.size=size.value;paint();step(1);});
    page('main',group('strip',first,vbutton),blocks).classList.add('lc-life-widget');
    page('move',moving,group('foot',back(key=>show('main',key)),up,down)).classList.add('lc-life-widget-options');
    page('layout',group('foot',back(key=>show('main',key)),field(t('Размер','Size'),size,true)),visibility)
      .classList.add('lc-life-widget-options');
    show('main');paint();
  }

  function setup(V) {
    const {cc,t,lang,on,result,page,show,btn,field,select,value,group,step,root}=V;
    const prefs=state.prefs;
    const theme=select(names(V,[['amoled','AMOLED','AMOLED'],['graphite','Графит','Graphite'],['light','Светлая','Light']]),prefs.theme);
    const accent=select(names(V,[['mint','Фирменный','Lesson green'],['ice','Голубой','Ice blue'],['plum','Сиреневый','Lilac']]),prefs.accent);
    const language=select(names(V,[['auto','Авто','Auto'],['ru','Русский','Russian'],['en','Английский','English'],['ro','Română','Română']]),prefs.language);
    const scale=select([[10,'10'],[5,'5']],prefs.scale);
    const header=value('setup-preview');
    function paint(){
      const code=prefs.language==='auto'?lang:prefs.language;
      const first=liveSchool()[0];
      header.lang=code;
      header.textContent=topic(first,code)||widgetWords[code][4];
      header.style.setProperty('--setup-surface',SKINS[prefs.theme]);
      header.style.setProperty('--setup-accent',ACCENTS[prefs.accent]);
      header.dataset.light=String(prefs.theme==='light');
    }
    on(theme,'change',()=>{prefs.theme=theme.value;paint();step(1);});
    on(accent,'change',()=>{prefs.accent=accent.value;paint();step(1);});
    on(language,'change',()=>{prefs.language=language.value;paint();step(1);});
    on(scale,'change',()=>{
      const pick=Number(scale.value);
      if(pick===prefs.scale)return;
      const ratio=pick/prefs.scale;
      state.grades=state.grades.map(g=>Math.max(1,Math.round(g*ratio)));
      state.goal=Math.min(pick,Math.max(1,Math.round(state.goal*ratio*10)/10));
      prefs.scale=pick;
      result(t('Шкала изменена в демо.','Demo scale updated.'));
      step(2);
    });
    page('main',header,group('pair',field(t('Тема','Theme'),theme),field(t('Акцент','Accent'),accent)),
      group('pair',field(t('Язык','Language'),language),field(t('Шкала','Scale'),scale))).classList.add('lc-life-setup');
    show('main');paint();
  }

  function backup(V) {
    const {doc,root,cc,t,on,result,page,show,btn,field,group,value,back,step,dispose}=V;
    const fake=()=>({lessons:copy(INITIAL_LESSONS).slice(0,3),note:[t('Клетка','The cell'),t('Повторить роль ядра.','Review the nucleus.')],grades:[8,9,10],scale:10});
    const raw=cc('textarea');raw.maxLength=12000;raw.rows=3;raw.spellcheck=false;
    raw.placeholder=t('Только пример сайта','Website example only');
    const count=value('backup-count');
    const summary=value('backup-state',t('Данные демо','Demo data'));
    const sample=btn('show-json',t('Показать пример JSON','Show example JSON'),key=>{
      raw.value=backupText(fake());verified=null;show('json',key);
    },{text:t('Открыть копию','Open sample'),primary:true});
    const urls=new Map();
    const download=btn('download-json',t('Скачать пример JSON','Download example JSON'),()=>{
      const creating=new Blob([backupText(fake())+'\n'],{type:'application/json;charset=utf-8'});
      const href=URL.createObjectURL(creating);
      const link=doc.createElement('a');link.hidden=true;link.href=href;link.download='lesson-demo-example.json';
      root.append(link);link.click();link.remove();
      urls.set(href,setTimeout(()=>{URL.revokeObjectURL(href);urls.delete(href);},1800));
      result(t('Пример скачивается.','Downloading the example.'));
    },{text:'↓'});
    const validate=btn('validate-json',t('Проверить JSON','Validate JSON'),key=>{
      const data=parseBackup(raw.value);
      verified=null;
      if(!data)return result(t('Нужен пример этого сайта.','Use this website’s example.'),true);
      verified={data,text:raw.value};count.textContent=
        t('Уроков: ','Classes: ')+data.lessons.length+' · '+t('Оценок: ','Grades: ')+data.grades.length;
      show('verify',key);step(1);
    },{text:t('Проверить','Validate'),primary:true});
    let verified=null;
    const apply=btn('apply-json',t('Заменить только данные демо','Replace demo data only'),key=>{
      if(!verified||verified.text!==raw.value)return;
      const before=backupData(),changes=new Map(state.changes),goal=state.goal;
      restoreDemo(verified.data);
      state.undo={before,changes,goal,after:backupState()};
      verified=null;
      summary.textContent=t('Копия принята','Sample restored');
      sync();show('main',key);result(t('Изменилось только демо.','Only the demo changed.'));step(2);
    },{text:t('Заменить','Replace'),primary:true});
    const undo=btn('undo-json',t('Отменить замену','Undo replacement'),()=>{
      const backup=state.undo;
      state.undo=null;sync();
      if(!backup||backup.after!==backupState())return result(t('Новые правки сохранены.','Kept your newer edits.'),true);
      restoreDemo(backup.before,backup.changes);state.goal=backup.goal;
      summary.textContent=t('Отмена выполнена','Replacement undone');
      step(0);
    },{text:'↶'});
    function sync(){undo.disabled=!state.undo;}
    on(raw,'input',()=>{verified=null;});
    dispose(()=>{for(const [href,id] of urls){clearTimeout(id);URL.revokeObjectURL(href);} urls.clear();});
    page('main',group('hero',summary,cc('p',t('Не копия приложения','Not an app backup'),'lc-life-note')),
      group('foot',sample,download,undo));
    page('json',field(t('Пример JSON','Example JSON'),raw,true),
      group('foot',back(key=>show('main',key)),validate)).classList.add('lc-life-editor');
    page('verify',group('hero',count,cc('p',t('Сначала проверь пример','Review before replacing'),'lc-life-note')),
      group('foot',back(key=>show('json',key)),apply)).classList.add('lc-life-center');
    sync();show('main');
  }

  function updates(V) {
    const {cc,t,on,page,show,btn,select,field,group,value,step}=V;
    const entries={
      '9.15':[
        t('ДЗ к следующему уроку','Homework due next class'),
        t('Заметка → черновик задания','Note → assignment draft'),
        t('Точная страница PDF в чате','Exact PDF page to chat'),
        t('Очередь правок LessWear','LessWear edit queue')
      ],
      '9.16':[
        t('Новая заставка Lesson Fold','New Lesson Fold splash'),
        t('Три свайпа в режиме урока','Three swipes in Lesson mode'),
        t('Системный «Назад» доступен','System Back still available'),
        t('LessWear остаётся 0.2.58','LessWear remains 0.2.58')
      ]
    };
    const version=select([['9.16','9.16'],['9.15','9.15']],'9.16');
    const detail=value('release-note');
    const counter=cc('span','','lc-life-mini');
    let item=0;
    const change=delta=>{item=(item+delta+entries[version.value].length)%entries[version.value].length;paint();step(item?1:0);};
    const prev=btn('previous-change',t('Предыдущее изменение','Previous change'),()=>change(-1),{text:'‹'});
    const next=btn('next-change',t('Следующее изменение','Next change'),()=>change(1),{text:'›',primary:true});
    const more=btn('compare',t('Сравнить две версии','Compare the releases'),key=>{show('compare',key);step(2);},{text:t('Сравнить','Compare')});
    function paint(){
      const rows=entries[version.value];
      counter.textContent=(item+1)+'/'+rows.length;
      detail.textContent=rows[item];
    }
    on(version,'change',()=>{item=0;paint();step(1);});
    page('main',group('pair',field(t('Предрелиз Android','Android preview'),version,true),group('hero',detail,counter)),group('foot',prev,more,next)).classList.add('lc-life-cartridge');
    page('compare',group('hero',cc('strong','9.15 → 9.16'),cc('p',t('Заставка и режим урока. Без установки.','Startup and lesson mode. No installation.'),'lc-life-note')),
      btn('back',t('Вернуться к изменениям','Back to changes'),key=>show('main',key),{text:t('Назад','Back')})).classList.add('lc-life-cartridge');
    paint();show('main');
  }

  function wear(V) {
    const {cc,t,result,page,show,btn,input,field,value,group,form,back,step}=V;
    const link=state.wear;
    const glance=value('band-time');
    const roomLabel=value('band-room');
    const indicator=value('wear-queue');
    const phone=value('phone-time');
    const writes=value('phone-writes');
    const time=input('time',link.cached.time);
    const room=input('text',link.cached.room,16);
    const screen=btn('band-face',t('Изменить урок на браслете','Edit class on band'),key=>{
      time.value=link.cached.time;room.value=link.cached.room;show('edit',key);
    },{text:''});
    screen.classList.add('lc-life-wear-face');
    screen.append(glance,roomLabel);
    function transfer(){
      if(!link.online||!link.queue)return false;
      const edit=link.queue;link.queue=null;
      if(edit.token<=link.lastToken)return false;
      link.lastToken=edit.token;
      link.source={...edit.value};link.applied++;
      return true;
    }
    const connect=btn('connect',t('Подключить демо-телефон','Connect demo phone'),()=>{
      link.online=!link.online;
      const synced=transfer();
      paint();
      result(synced?t('Передана одна правка.','One edit transferred.'):
        link.online?t('Демо-связь включена.','Demo connection on.'):t('Без телефона.','Without a phone.'));
      step(link.online?2:1);
    });
    const resend=btn('retry',t('Повторить передачу','Retry transfer'),()=>{
      if (!link.online) return;
      const sent=transfer();paint();
      result(sent?t('Правка передана.','Edit transferred.'):t('Дубля нет.','No duplicate.'));
      step(2);
    },{text:'↻'});
    const phonePage=btn('phone',t('Открыть макет телефона','Open phone preview'),key=>show('phone',key),{text:t('Телефон','Phone')});
    const details=form('wear-edit',[field(t('Начало урока','Class start'),time),field(t('Кабинет','Room'),room),
      group('foot',back(key=>show('main',key)),btn('save-band',t('Сохранить на браслете','Save on band'),null,{text:t('На браслет','Save to band'),type:'submit',primary:true}))],()=>{
      const next={time:time.value,room:clean(room.value)};
      if(!next.room||!timePattern.test(next.time))return result(t('Укажи время и кабинет.','Set time and room.'),true);
      if(next.time===link.cached.time&&next.room===link.cached.room)return result(t('Без изменений.','Nothing changed.'));
      link.cached=next;
      link.queue=next.time===link.source.time&&next.room===link.source.room?null:{token:++link.token,value:next};
      const synced=transfer();paint();show('main',true);
      result(synced?t('Сохранено в макете.','Saved in the demo.'):link.queue?t('Ожидает связи.','Waiting for demo connection.'):
        t('Очередь пуста.','Queue cleared.'));
      step(synced?2:1);
    });
    function paint(){
      glance.textContent=link.cached.time;
      roomLabel.textContent=roomText(link.cached.room,t);
      indicator.textContent=(link.online?t('Демо-связь','Demo link'):t('Демо без связи','Demo offline'))+' · '+t('Очередь ','Queue ')+Number(Boolean(link.queue));
      phone.textContent=link.source.time+' · '+roomText(link.source.room,t);
      writes.textContent=t('Правок: ','Edits: ')+link.applied;
      connect.textContent=link.online?t('Отключить','Disconnect'):t('Подключить','Connect');
      connect.setAttribute('aria-label',link.online?t('Отключить демо-телефон','Disconnect demo phone'):
        t('Подключить демо-телефон','Connect demo phone'));
      connect.setAttribute('aria-pressed',String(link.online));
      resend.disabled=!link.online||!link.lastToken;
    }
    page('main',indicator,screen,phonePage).classList.add('lc-life-wear');
    page('edit',details);
    page('phone',group('hero',phone,writes,cc('small',t('Без Bluetooth','No Bluetooth'))),
      group('foot',back(key=>show('main',key)),connect,resend));
    show('main');paint();
  }

  const surfaces={
    plan: V=>lessonsView(V,true), focus, changes:V=>lessonsView(V,false), absent,
    tasks, notes, grades, alerts, widget:liveWidget, setup, backup, updates, wear
  };
  window.LessonTryLife=Object.freeze(Object.fromEntries(Object.entries(surfaces).map(([id,create])=>[
    id,(host,ctx)=>{
      const V=cockpit(host,ctx);
      if(!V)return;
      try {create(V);}catch(error){V.cleanup();throw error;}
      return V.cleanup;
    }
  ])));
})();
