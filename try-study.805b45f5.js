/* Lesson · local Try workspace. No SDK, remote inference, file upload or telemetry. */
(function () {
  'use strict';
  const registry = Object.create(null);
  const SVG = 'http://www.w3.org/2000/svg';
  let labelSerial = 0;
  const loc = (ctx, ru, en) => ctx.lang === 'en' ? en : ru;
  const node = (name, text, cls) => {
    const a = document.createElement(name);
    if (text !== undefined && text !== null) a.textContent = text;
    if (cls) a.className = cls;
    return a;
  };
  const svg = (tag, props, text) => {
    const a = document.createElementNS(SVG, tag);
    Object.entries(props).forEach(([k, v]) => a.setAttribute(k, v));
    if (text !== undefined) a.textContent = text;
    return a;
  };
  const caption = (host, text) => host.appendChild(node('p', text, 'fg-try-study-caption'));
  const out = (host, live = false) => {
    const block = node('div', null, 'fg-try-result');
    if (live) {
      block.setAttribute('role', 'status');
      block.setAttribute('aria-atomic', 'true');
    }
    host.append(block);
    return block;
  };
  const line = (host, text, cls) => host.appendChild(node('p', text, cls));
  const stage = (ctx, n) => { if (!ctx.signal.aborted) ctx.setStep(n); };
  const event = (ctx, a, k, f) => a.addEventListener(k, f, {signal: ctx.signal});
  const actions = host => host.appendChild(node('div', null, 'fg-try-actions'));
  const button = (ctx, host, text, f, type = 'button') => {
    const b = node('button', text);
    b.type = type;
    if (f) event(ctx, b, 'click', f);
    return host.appendChild(b);
  };
  const field = (host, label, name, value, opts = {}) => {
    const wrapper = node('label', null, 'fg-try-field');
    const text = node('span', label);
    const input = node(name);
    text.id = 'fg-study-label-' + (++labelSerial);
    input.setAttribute('aria-labelledby', text.id);
    Object.assign(input, opts);
    if (value !== undefined && value !== null) input.value = value;
    wrapper.append(text, input);
    host.append(wrapper);
    return input;
  };
  const select = (host, label, options, value) => {
    const a = field(host, label, 'select');
    options.forEach(([v, k]) => { const o = node('option', k); o.value = v; a.append(o); });
    a.value = value ?? options[0][0];
    return a;
  };
  const checked = (host, label, checked = false) => {
    const l = node('label', null, 'fg-try-study-check');
    const x = node('input');
    x.type = 'checkbox'; x.checked = checked; l.append(x, node('span', label)); host.append(l);
    return x;
  };
  const formFor = (ctx, host, f) => {
    const form = node('form');
    form.noValidate = true;
    event(ctx, form, 'submit', e => { e.preventDefault(); f(); });
    return host.appendChild(form);
  };
  const textField = (host, label, value, maxLength = 120) => field(host, label, 'input', value, {
    type: 'text', maxLength, autocomplete: 'off', spellcheck: false
  });
  const result = (host, title, detail) => {
    host.replaceChildren(node('strong', title));
    if (detail) line(host, detail);
  };
  const num = (ctx, n, d = 4) => new Intl.NumberFormat(ctx.lang === 'en' ? 'en' : 'ru', {
    maximumFractionDigits: d, useGrouping: false
  }).format(Math.abs(n) < 1e-10 ? 0 : n);
  const fold = s => s.normalize('NFKC').toLocaleLowerCase().replaceAll('ё', 'е').trim();
  const decimal = s => /^[+\u2212-]?(?:\d+(?:[.,]\d+)?|[.,]\d+)$/.test(s.trim())
    ? Number(s.trim().replace(',', '.').replace('\u2212', '-')) : NaN;
  const display = s => s.replace(/-/g, '\u2212');

  /* Bounded recursive parser. AST values may only refer to these local operators. */
  const math = Object.freeze({abs: Math.abs, sqrt: Math.sqrt, sin: Math.sin,
    cos: Math.cos, tan: Math.tan, exp: Math.exp, ln: Math.log, log: Math.log10});
  const normalize = raw => raw.trim().toLowerCase()
    .replace(/[\u2212\u2013\u2014]/g, '-').replace(/[×·⋅]/g, '*').replaceAll('÷', '/')
    .replace(/(\d),(\d)/g, '$1.$2').replaceAll('π', 'pi').replaceAll('х', 'x')
    .replaceAll('²', '^2').replaceAll('³', '^3').replace(/\s+/g, '');
  const bin = (op, a, b) => ({op, a, b});
  const parse = raw => {
    if (raw.length > 120) throw Error('limit');
    const source = normalize(raw);
    if (!source || source.length > 150) throw Error('empty');
    const ans = source.match(/\d+(?:\.\d*)?|\.\d+|[a-z]+|./g);
    if (!ans || ans.length > 96) throw Error('limit');
    let i = 0, depth = 0;
    const pop = () => ans[i++];
    const peek = () => ans[i];
    const need = s => { if (pop() !== s) throw Error('syntax'); };
    const positive = s => !!(s && /^(?:\d|\.|[a-z]|\()/.test(s));
    function atom() {
      if (++depth > 24) throw Error('limit');
      const t = pop();
      let a;
      if (t === '(') { a = sum(); need(')'); }
      else if (t === 'x') a = {op: 'x'};
      else if (t === 'pi' || t === 'e') a = {op: 'n', n: t === 'e' ? Math.E : Math.PI};
      else if (Object.hasOwn(math, t)) { need('('); a = {op: t, a: sum()}; need(')'); }
      else if (t && /^(?:\d+(?:\.\d*)?|\.\d+)$/.test(t) && Number.isFinite(+t)) a = {op: 'n', n: +t};
      else throw Error('syntax');
      depth--;
      return a;
    }
    function power() {
      const a = atom();
      if (peek() !== '^') return a;
      pop();
      return bin('^', a, signed());
    }
    function signed() {
      if (peek() === '+' || peek() === '-') {
        if (++depth > 24) throw Error('limit');
        const op = pop(), a = signed();
        depth--;
        return op === '-' ? {op: 'neg', a} : a;
      }
      return power();
    }
    function product() {
      let a = signed();
      while (peek() === '*' || peek() === '/' || positive(peek())) {
        const op = peek() === '*' || peek() === '/' ? pop() : '*';
        a = bin(op, a, signed());
      }
      return a;
    }
    function sum() {
      let a = product();
      while (peek() === '+' || peek() === '-') a = bin(pop(), a, product());
      return a;
    }
    const result = sum();
    if (i !== ans.length) throw Error('syntax');
    return result;
  };
  function evaluate(root, x) {
    if (root.op === 'x') return x;
    if (root.op === 'n') return root.n;
    const a = evaluate(root.a, x);
    if (root.op === 'neg') return -a;
    if (Object.hasOwn(math, root.op)) return math[root.op](a);
    const b = evaluate(root.b, x);
    switch (root.op) {
      case '+': return a + b;
      case '-': return a - b;
      case '*': return a * b;
      case '/': return a / b;
      case '^': return a ** b;
      default: throw Error('syntax');
    }
  }
  const epsilon = 1e-10;
  function poly(n) {
    const mul = (a, b) => {
      const result = [0, 0, 0, 0, 0];
      for (let i = 0; i < 3; i++) for (let j = 0; j < 3; j++) result[i + j] += a[i] * b[j];
      if (Math.abs(result[3]) > epsilon || Math.abs(result[4]) > epsilon) throw Error('degree');
      return result.slice(0, 3);
    };
    if (n.op === 'x') return [0, 1, 0];
    if (n.op === 'n') return [n.n, 0, 0];
    if (n.op === 'neg') return poly(n.a).map(x => -x);
    const a = poly(n.a);
    if (Object.hasOwn(math, n.op)) {
      if (!a[1] && !a[2]) return [math[n.op](a[0]), 0, 0];
      throw Error('degree');
    }
    const b = poly(n.b);
    if (n.op === '+') return a.map((x, i) => x + b[i]);
    if (n.op === '-') return a.map((x, i) => x - b[i]);
    if (n.op === '*') return mul(a, b);
    if (n.op === '/' && !b[1] && !b[2] && Math.abs(b[0]) > epsilon) return a.map(x => x / b[0]);
    if (n.op === '^' && !b[1] && !b[2]) {
      if (!a[1] && !a[2]) return [a[0] ** b[0], 0, 0];
      if (b[0] === 0) return [1, 0, 0];
      if (b[0] === 1) return a;
      if (b[0] === 2) return mul(a, a);
    }
    throw Error('degree');
  }
  function solve(text) {
    const split = text.split('=');
    if (split.length !== 2 || text.length > 120) throw Error('syntax');
    const left = poly(parse(split[0])), right = poly(parse(split[1]));
    let [c, b, a] = left.map((x, i) => x - right[i]);
    if ([a,b,c].some(x => !Number.isFinite(x) || Math.abs(x) > 1e12)) throw Error('range');
    if (Math.abs(a) <= epsilon) {
      if (Math.abs(b) <= epsilon) return {type: Math.abs(c) <= epsilon ? 'any' : 'none', a, b, c};
      return {type: 'linear', a, b, c, roots: [-c / b]};
    }
    const d = b*b - 4*a*c;
    if (d < -epsilon) return {type: 'negative', a, b, c, d};
    if (Math.abs(d) <= epsilon) return {type: 'double', a, b, c, d: 0, roots: [-b/(2*a)]};
    const q = -.5 * (b + (b < 0 ? -1 : 1) * Math.sqrt(d));
    return {type: 'quadratic', a, b, c, d, roots: [q/a, c/q].sort((x,y)=>x-y)};
  }
  function expression(ctx, terms) {
    let result = '';
    for (const [v, p] of terms) {
      if (Math.abs(v) < epsilon) continue;
      const val = Math.abs(v);
      const sign = v < 0 ? '\u2212' : '+';
      const coefficient = p && Math.abs(val-1) < epsilon ? '' : num(ctx, val);
      const main = coefficient + (p === 2 ? 'x²' : p === 1 ? 'x' : '');
      result += result ? ' ' + sign + ' ' + main : (v < 0 ? sign : '') + main;
    }
    return result || '0';
  }

  const pages = [
    {p:27, title:['Медиана треугольника','Median of a triangle'],
      body:['Медиана соединяет вершину треугольника с серединой противоположной стороны. Например, если сторона BC равна 10 см, то её середина M делит BC на BM = MC = 5 см.',
            'A median joins a vertex of a triangle to the midpoint of the opposite side. If side BC is 10 cm long, its midpoint M gives BM = MC = 5 cm.'],
      tip:['В каждом треугольнике три медианы. Они пересекаются в одной точке.',
           'Every triangle has three medians. They meet at one point.']},
    {p:41, title:['Основание и высота','Base and height'],
      body:['Основанием можно выбрать любую сторону. Высота — перпендикуляр из противоположной вершины к прямой этой стороны; она образует угол 90°.',
            'Any side can be chosen as the base. The height is perpendicular from the opposite vertex to the line of the chosen side, forming a 90° angle.'],
      tip:['При расчёте площади основание и высота должны соответствовать друг другу.',
           'Use the height that corresponds to the chosen base when finding the area.']},
    {p:42, title:['Площадь треугольника · № 7','Area of a triangle · No. 7'],
      body:['Основание треугольника — 8 см, высота — 3 см. Найди площадь. Площадь равна половине произведения основания и высоты: S = ah / 2.',
            'The triangle has a base of 8 cm and a height of 3 cm. Find its area. The area is half the product of the base and height: A = bh / 2.'],
      tip:['Прямоугольник 8 × 3 имеет площадь 24 см². Его диагональ делит его на два равных треугольника. У одного площадь 12 см².',
           'A rectangle 8 × 3 has an area of 24 cm². Its diagonal splits it into two equal triangles, so each has an area of 12 cm².']},
    {p:44, title:['Практика · № 9','Practice · No. 9'],
      body:['Найди площадь треугольника с основанием 6 см и высотой 4 см. Затем возьми основание 10 см и высоту 5 см.',
            'Find the area of a triangle with a base of 6 cm and a height of 4 cm. Then try a base of 10 cm and a height of 5 cm.'],
      tip:['Проверь деление на два. Ответы: 12 см² и 25 см².',
           'Remember to divide by two. The answers are 12 cm² and 25 cm².']}
  ];
  const sampleName = ctx => loc(ctx, 'Геометрия.pdf', 'Geometry.pdf');
  const copy = (ctx, v) => v[ctx.lang === 'en' ? 1 : 0];
  const byPage = p => pages.find(x => x.p === Number(p));
  const pageText = (ctx,p) => loc(ctx,'Страница ', 'Page ')+p;
  const cards = [
    {q:['Площадь треугольника?','Area of a triangle?'],
      a:['S = ah / 2. Умножь основание на высоту и раздели на два. Пример: 8 × 3 / 2 = 12 см².',
         'A = bh / 2. Multiply the base by its height and divide by two. Example: 8 × 3 / 2 = 12 cm².']},
    {q:['Куда приходит медиана?','Where does the median end?'],
      a:['В середину противоположной стороны. Она делит её на два равных отрезка.',
         'At the midpoint of the opposite side, dividing it into two equal segments.']},
    {q:['Под каким углом высота пересекает основание?','At what angle does the height meet the base?'],
      a:['90°. Высота перпендикулярна основанию или его продолжению.',
         '90°. The height is perpendicular to the base or to its extension.']}
  ];
  const packs = [
    {id:'area',name:['Площадь треугольника','Area of a triangle'],p:42, cards:[0,2],
      exercises:[
        {q:['Найди площадь: основание 8 см, высота 5 см.','Find the area: base 8 cm, height 5 cm.'],a:20,work:'8 × 5 / 2 = 20 см²',en:'8 × 5 / 2 = 20 cm²'},
        {q:['Найди площадь: основание 6 см, высота 4 см.','Find the area: base 6 cm, height 4 cm.'],a:12,work:'6 × 4 / 2 = 12 см²',en:'6 × 4 / 2 = 12 cm²'}
      ]},
    {id:'median',name:['Медиана треугольника','Median of a triangle'],p:27, cards:[1,2],
      exercises:[
        {q:['BC = 14 см, M — середина BC. Найди BM.','BC = 14 cm, and M is its midpoint. Find BM.'],a:7,work:'14 / 2 = 7 см',en:'14 / 2 = 7 cm'},
        {q:['Медиана разделила сторону на два отрезка по 6 см. Найди длину всей стороны.','The median splits a side into two segments of 6 cm. Find the whole side.'],a:12,work:'6 + 6 = 12 см',en:'6 + 6 = 12 cm'}
      ]}
  ];
  const exam = [
    {q:['Основание 8 см, высота 3 см. Найди площадь (см²).','Base 8 cm, height 3 cm. Find the area (cm²).'],a:12,
      why:['Площадь равна 8 × 3 / 2 = 12 см², а не 24 см².','Area is 8 × 3 / 2 = 12 cm², not 24 cm².'],
      retry:[['Основание 6 см, высота 4 см. Найди площадь (см²).','Base 6 cm, height 4 cm. Find the area (cm²).'],12,
        ['6 × 4 / 2 = 12 см².','6 × 4 / 2 = 12 cm².']]},
    {q:['Медиана делит сторону длиной 14 см. Найди длину одной части (см).','A median splits a 14 cm side. Find the length of one part (cm).'],a:7,
      why:['Медиана попадает в середину: 14 / 2 = 7 см.','The median meets the midpoint: 14 / 2 = 7 cm.'],
      retry:[['Сторона равна 18 см. Найди половину (см).','The side is 18 cm. Find half its length (cm).'],9,
        ['18 / 2 = 9 см.','18 / 2 = 9 cm.']]},
    {q:['Под каким углом высота пересекает прямую основания? (°)','What angle does the height make with the base line? (°)'],a:90,
      why:['Высота перпендикулярна основанию: угол 90°.','The height is perpendicular to the base: a 90° angle.'],
      retry:[['Один угол прямоугольного треугольника 36°. Найди второй острый угол (°).','One angle in a right triangle is 36°. Find the other acute angle (°).'],54,
        ['90° − 36° = 54°.','90° − 36° = 54°.']]}
  ];

  /* Actual controls are children of the projected physical face, not a second panel. */
  const sr = (h,text) => h.appendChild(node('span',text,'sr-only'));
  function lower(s){return s.replaceAll('−','-')}
  function cockpit(host,ctx,skin) {
    const w=(r,e)=>loc(ctx,r,e);
    const shell=host.appendChild(node('section',null,'stud-cockpit'));
    shell.dataset.cockpit=skin;
    shell.setAttribute('aria-label',w('Управление на объекте','Object controls'));
    const head=shell.appendChild(node('header',null,'stud-head'));
    const paper=shell.appendChild(node('div',null,'stud-pane'));
    const bar=shell.appendChild(node('div',null,'stud-buttons'));
    const say=sr(shell);
    say.setAttribute('role','status');
    return {
      shell, head, paper, bar, w,
      paint(label, badge, f, restore=true) {
        const had=restore&&shell.contains(document.activeElement);
        head.replaceChildren(node('span',label),node('small',badge));
        paper.replaceChildren();bar.replaceChildren();
        f(paper,bar);
        if (had) (bar.querySelector('button:not([disabled])')||paper.querySelector('button:not([disabled])'))?.focus({preventScroll:true});
      },
      announce(v) { say.textContent=v; },
      select(label,opts,current) { return select(paper,label,opts,current); },
      note(h,v,cls='stud-note'){ return line(h,v,cls); },
      hit(h,label,fn, opts={}) {
        const b=button(ctx,h,label,fn,opts.type||'button');
        if(opts.a11y)b.setAttribute('aria-label',opts.a11y);
        if(opts.primary)b.classList.add('stud-primary');
        return b;
      }
    };
  }
  function miniInput(host, name, value, max=120, decimalMode=false) {
    const a=textField(host,name,value,max);
    a.parentElement.classList.add('stud-field');
    a.parentElement.firstChild.classList.add('sr-only');
    if(decimalMode)a.inputMode='decimal';
    return a;
  }
  function miniselect(host,name,opts,value) {
    const a=select(host,name,opts,value);
    a.parentElement.classList.add('stud-field');
    a.parentElement.firstChild.classList.add('sr-only');
    return a;
  }
  const CENTERED='stud-msg';
  const ZERO='\u2212';

  registry.graph=(host,ctx)=>{
    const s=cockpit(host,ctx,'graph'),w=s.w;
    let extent=6, expr=parse('x²−4'), name='x² − 4', error='',draft=name, editing=false;
    function paint(rest=true){
      s.paint('LESSCALC',w('ГРАФИК','PLOT'),(p,b)=>{
        if(editing){
          const f=formFor(ctx,p,()=>{
            const value=input.value.replace(/^\s*y\s*=\s*/i,'').trim();
            try{expr=parse(value);}
            catch(_){error=w('Проверь формулу','Check the formula');p.dataset.error='true';msg.textContent=error;s.announce(error);return}
            name=value;draft=name;error='';delete p.dataset.error;editing=false;paint();s.announce(w('График построен','Graph plotted'));stage(ctx,1);
          });
          const input=miniInput(f,w('Функция y =','Function y ='),draft);input.placeholder='x² − 4';
          event(ctx,input,'input',()=>{draft=input.value;delete p.dataset.error;msg.textContent='y =';});
          const msg=s.note(p,error||'y =','stud-note');
          s.hit(b,w('Построить','Plot'),()=>f.requestSubmit(),{a11y:w('Построить график','Plot function'),primary:true});
          s.hit(b,w('Назад','Back'),()=>{editing=false;error='';draft=name;paint()});
          return;
        }
        const can=svg('svg',{role:'img',viewBox:'0 0 248 105',width:'100%',height:'100%'});
        can.classList.add('stud-plot');p.append(can);
        const msg=s.note(p,'','stud-note stud-graph-meta');
        const zoom=(factor)=>{extent=Math.max(1.5,Math.min(24,extent*factor));paint();s.announce(w('Диапазон: ','Range: ')+num(ctx,extent,1));stage(ctx,2)};
        s.hit(b,'−',()=>zoom(2),{a11y:w('Отдалить график','Zoom out')}).disabled=extent>=24;
        s.hit(b,'y =',()=>{editing=true;paint()},{a11y:w('Изменить функцию','Edit function'),primary:true});
        s.hit(b,'+',()=>zoom(.5),{a11y:w('Приблизить график','Zoom in')}).disabled=extent<=1.5;
        const x=v=>1+246*(v+extent)/(2*extent),y=v=>1+103*(extent-v)/(2*extent);
        can.replaceChildren(svg('rect',{width:248,height:105,rx:5,fill:'#101b17'}));
        const g=extent/3;
        for(let i=-3;i<=3;i++){
          const v=i*g;
          can.append(svg('path',{d:'M '+x(v)+' 0 v 105 M 0 '+y(v)+' h 248',stroke:i?'#35463d':'#83a78e','stroke-width':i?.7:1}));
        }
        let dp='',connected=false,previous=null,roots=[];
        for(let i=0;i<=360;i++){
          const p=-extent+2*extent*i/360,v=evaluate(expr,p);
          if(Number.isFinite(v)&&previous){
            let r=null;
            if(Math.abs(v)<epsilon&&Math.abs(previous.v)>epsilon)r=p;
            else if(v*previous.v<0){
              const z=previous.p+(p-previous.p)*(-previous.v)/(v-previous.v);
              if(Math.abs(evaluate(expr,z))<Math.max(.004,.14*(Math.abs(v)+Math.abs(previous.v))))r=z;
            }
            if(r!==null&&(!roots.length||r-roots.at(-1)>extent/70))roots.push(r);
          }
          previous=Number.isFinite(v)?{p,v}:null;
          if(!Number.isFinite(v)||Math.abs(v)>extent){connected=false;continue}
          dp+=(connected?'L':'M')+x(p).toFixed(2)+' '+y(v).toFixed(2)+' ';connected=true;
        }
        if(dp)can.append(svg('path',{d:dp,stroke:'#c6f392','stroke-width':1.65,fill:'none'}));
        roots.slice(0,9).forEach(r=>can.append(svg('circle',{cx:x(r),cy:y(0),r:2.5,fill:'#121811',stroke:'#d4f6b0'})));
        const range=ZERO+num(ctx,extent,1)+'…'+num(ctx,extent,1);
        const points=roots.length?' · x ≈ '+roots.slice(0,3).map(v=>num(ctx,v,2)).join(' / '):'';
        msg.textContent=dp?range+points:w('Кривая вне области просмотра','Curve outside this view');
        can.setAttribute('aria-label','y = '+name+'. '+w('Видимый диапазон: ','Visible range: ')+range+points+'.');
      },rest);
    }
    paint(false);
  };

  const scoreIntervals=[
    ['Снова','Again','10 мин','10 min'],
    ['Трудно','Hard','1 день','1 day'],
    ['Хорошо','Good','2 дня','2 days'],
    ['Легко','Easy','4 дня','4 days'],
  ];
  const cardCopy=[
    ['S = ah / 2','A = bh / 2'],
    ['Середина стороны','Midpoint'],
    ['90°','90°'],
  ];
  registry.cards=(host,ctx)=>{
    const s=cockpit(host,ctx,'card'), w=s.w;
    let i=0,state=0,rate=2,flip=null,turning=false;
    const graded=new Set();
    ctx.signal.addEventListener('abort',()=>flip?.cancel(),{once:true});
    function draw(rest=true){
      s.shell.dataset.cardFace=state===0?'question':'answer';
      s.paint('LESSCARDS',String(i+1)+' / '+cards.length,(p,b)=>{
        if(!state){
          p.appendChild(node('strong',copy(ctx,cards[i].q),CENTERED));
          s.hit(b,w('Перевернуть ↻','Flip card ↻'),()=>{
            if(flip || turning || state!==0)return;
            const reduced=matchMedia('(prefers-reduced-motion: reduce)').matches;
            function reveal(physical=false){
              if(ctx.signal.aborted)return;
              turning=false;state=1;draw();s.announce(copy(ctx,cardCopy[i]));stage(ctx,1);
              if(!physical&&!reduced){
                flip=s.shell.animate([{transform:'perspective(305px) rotateY(-83deg)',opacity:.18},
                  {transform:'perspective(305px) rotateY(0deg)',opacity:1}],{duration:142,easing:'ease-out'});
                flip.onfinish=()=>{flip=null};
              }
            }
            if(reduced){reveal(true);return;}
            turning=true;
            if(ctx.motion?.('cardFlip',{midpoint:()=>reveal(true)})===true)return;
            flip=s.shell.animate([{transform:'perspective(305px) rotateY(0deg)',opacity:1},
              {transform:'perspective(305px) rotateY(83deg)',opacity:.18}],{duration:123,easing:'ease-in'});
            flip.onfinish=()=>reveal(false);
          },{primary:true});
        }else if(state===1){
          p.appendChild(node('strong',copy(ctx,cardCopy[i]),'stud-hero'));
          const ratings=scoreIntervals.map((x,j)=>[String(j),w(x[0],x[1])]);
          const choice=miniselect(b,w('Оценка ответа','Recall rating'),ratings,String(rate));
          s.hit(b,w('Оценить','Rate'),()=>{
            rate=Number(choice.value);
            state=2;graded.add(i);draw();
            s.announce(w('Пример повтора: ','Example review: ')+w(scoreIntervals[rate][2],scoreIntervals[rate][3]));
            stage(ctx,2);
          },{primary:true});
        } else {
          p.appendChild(node('strong',w('Через ','After ')+w(scoreIntervals[rate][2],scoreIntervals[rate][3]),'stud-hero'));
          s.note(p,w('Пример повтора · ','Example review · ')+graded.size+' / '+cards.length);
          s.hit(b,w('Следующая →','Next card →'),()=>{i=(i+1)%cards.length;state=0;draw();stage(ctx,0);},{primary:true});
        }
      },rest);
    }
    draw(false);
  };

  const shortPage={
    27:['Медиана идёт к середине стороны. BC = 10 см → BM = MC = 5 см.','The median ends at the midpoint. BC = 10 cm → BM = MC = 5 cm.'],
    41:['Высота перпендикулярна выбранному основанию. Угол 90°.','The height is perpendicular to the chosen base, making a 90° angle.'],
    42:['Основание 8 см, высота 3 см. Найди площадь: S = ah / 2.','Base 8 cm, height 3 cm. Find the area: A = bh / 2.'],
    44:['Основание 6 см, высота 4 см. Проверь: 6 × 4 / 2 = 12 см².','Base 6 cm, height 4 cm. Check: 6 × 4 / 2 = 12 cm².']
  };
  function bookLine(p,ctx,n) {
    const article=node('article',null,'stud-leaf');
    article.setAttribute('aria-label',sampleName(ctx)+' · '+pageText(ctx,n));
    article.dataset.leaf=String(n);
    article.append(node('h4',copy(ctx,byPage(n).title)));
    line(article,copy(ctx,shortPage[n]));
    p.append(article);
  }
  registry.library=(host,ctx)=>{
    const s=cockpit(host,ctx,'book'),w=s.w;
    let n=42,mode='cover',bookmark=null,stored='';
    function goto(m){mode=m;draw();stage(ctx,m==='cover'?0:m==='page'?1:2)}
    function draw(rest=true){
      s.shell.dataset.book=mode;
      s.paint(w('УЧЕБНИК','TEXTBOOK'),mode==='cover'?'PDF':pageText(ctx,n),(p,b)=>{
        if(mode==='cover'){
          p.append(node('strong',sampleName(ctx),'stud-hero'));
          s.hit(b,w('Открыть книгу','Open book'),()=>goto('page'),{primary:true}); return;
        }
        if(mode==='page'){
          bookLine(p,ctx,n);
          const list=pages.map(a=>[String(a.p),w('Стр. ','p. ')+a.p]);
          const spot=miniselect(b,w('Номер страницы','Page number'),list,String(n));
          event(ctx,spot,'change',()=>{n=+spot.value;draw();s.announce(pageText(ctx,n));stage(ctx,1)});
          s.hit(b,w('Закладка','Bookmark'),()=>goto('bookmark'),{primary:true});return;
        }
        if(mode==='bookmark'){
          p.append(node('strong',w('Заметка · ','Note · ')+pageText(ctx,n),CENTERED));
          const f=formFor(ctx,p,()=>{
            bookmark=n;stored=write.value.trim();goto('saved');s.announce(w('Страница сохранена','Page bookmarked'));
          });
          const write=miniInput(f,w('Короткая заметка','Short note'),'',44);
          write.placeholder=w('Короткая заметка','Short note');
          const submit=s.hit(b,w('Сохранить','Save'),()=>f.requestSubmit(),{primary:true});
          if(bookmark!==null)s.hit(b,w('Моя ссылка','My bookmark'),()=>goto('saved'));
          else s.hit(b,w('Назад','Back'),()=>goto('page'));
          return;
        }
        p.append(node('strong',pageText(ctx,bookmark),'stud-hero'));
        if(stored)s.note(p,stored,'stud-note stud-elliptic');
        s.hit(b,w('К ссылке →','Open link →'),()=>{
          n=bookmark;goto('page');s.announce(pageText(ctx,n));
        },{primary:true});
        s.hit(b,w('Листать','Browse'),()=>goto('page'));
      },rest);
    }
    draw(false);
  };

  registry.pdfSearch=(host,ctx)=>{
    const s=cockpit(host,ctx,'pdf'),w=s.w;
    const key=()=>w('медиана','median');
    let phrase=key(),state='query',ix=0,hits=[],error='';
    function go(to){state=to;draw();stage(ctx,to==='query'?0:to==='match'?1:2)}
    function draw(rest=true){
      s.paint('PDF',w('ПОИСК','SEARCH'),(p,b)=>{
        if(state==='query'){
          const f=formFor(ctx,p,()=>{
            phrase=search.value.trim();
            const q=fold(phrase);
            hits=q?pages.filter(pg=>[pg.body,pg.tip,pg.title,shortPage[pg.p]].some(x=>fold(copy(ctx,x)).includes(q))):[];
            if(!hits.length){error=q?w('Нет совпадений','No matches'):w('Введи термин','Enter a term');draw();s.announce(error);return;}
            ix=0; error=''; go('match');s.announce(w('Страниц: ','Pages: ')+hits.length);
          });
          const search=miniInput(f,w('Термин или фраза','Term or phrase'),phrase,80);
          search.placeholder=key();
          s.note(p,error||sampleName(ctx));
          s.hit(b,w('Найти','Search'),()=>f.requestSubmit(),{primary:true});
          return;
        }
        const match=hits[ix];
        if(state==='page'){
          bookLine(p,ctx,match.p);
          s.hit(b,w('К результату','To match'),()=>go('match'));
          s.hit(b,w('Новый поиск','New search'),()=>go('query'),{primary:true});
          return;
        }
        p.append(node('strong',pageText(ctx,match.p),'stud-hero'));
        s.note(p,copy(ctx,match.title));
        s.hit(b,w('Открыть','Open page'),()=>go('page'),{primary:true});
        s.hit(b,hits.length>1?w('Ещё →','Next →'):w('Новый поиск','New search'),()=>{
          if(hits.length>1){ix=(ix+1)%hits.length;draw();s.announce(pageText(ctx,hits[ix].p))}
          else go('query');
        });
      },rest);
    }
    draw(false);
  };


  function promptFor(ctx,n){return n===27?loc(ctx,'Куда идёт медиана?','Where does the median go?'):loc(ctx,'Почему делим на два?','Why divide by two?')}
  function smallAnswer(ctx,n,q){
    const w=(r,e)=>loc(ctx,r,e), value=fold(q);
    const practice=/упражнен|пример|задач|practice|example|exercise/.test(value);
    const median=/медиан|середин|median|midpoint/.test(value);
    const area=/площад|формул|дели|треугольник|area|formula|divid|half|triangle/.test(value);
    if(n===27&&(median||practice))return {source:n,text:practice?w('BC = 14 см. Какой длины BM? Раздели BC пополам.','BC = 14 cm. What is BM? Halve BC.'):copy(ctx,shortPage[n])};
    if(n===42&&(area||practice))return {source:n,text:practice?w('Основание 8 см, высота 5 см. Найди площадь.','Base 8 cm, height 5 cm. Find the area.'):w('Диагональ делит 8 × 3 на два равных треугольника. 24 / 2 = 12 см².','The diagonal splits 8 × 3 into two equal triangles. 24 / 2 = 12 cm².')};
    return {source:null,text:w('В образце нет ответа. Спроси про площадь или медиану.','No sample answer. Ask about area or medians.')};
  }
  function chatCockpit(host,ctx,coach=false){
    const s=cockpit(host,ctx,coach?'board':'chat'),w=s.w;
    let pageno=coach?27:42, draft=promptFor(ctx,pageno), mode='ask', last=null, prev='ask';
    const shortLabel=n=>n===27?w('27 · Медиана','27 · Median'):w('42 · Площадь','42 · Area');
    function go(next,step){mode=next;draw();stage(ctx,step)}
    function draw(rest=true){
      s.paint(coach?w('НА УРОКЕ','IN CLASS'):w('ЧАТ','CHAT'),mode==='source'?pageText(ctx,pageno):w('ДЕМО · ОФЛАЙН','DEMO · OFFLINE'),(p,b)=>{
        if(mode==='source'){
          bookLine(p,ctx,pageno);
          s.hit(b,w('Назад','Back'),()=>go(prev,prev==='answer'?2:0),{primary:true});return;
        }
        if(mode==='answer'){
          const h=p.appendChild(node('div',last.text,'stud-chat-answer'));
          h.setAttribute('aria-label',w('Ответ из учебного примера','Answer from teaching sample'));
          s.hit(b,w('Новый вопрос','New question'),()=>go('ask',0),{primary:true});
          if(last.source)s.hit(b,w('К стр. ','To p. ')+last.source,()=>{prev='answer';go('source',2)});
          return;
        }
        if(mode==='pick'){
          const sel=miniselect(p,coach?w('Тема урока и страница','Lesson topic and page'):w('Страница источника','Source page'),[27,42].map(n=>[String(n),shortLabel(n)]),String(pageno));
          event(ctx,sel,'change',()=>{pageno=+sel.value;draft=promptFor(ctx,pageno);});
          s.hit(b,w('Готово','Done'),()=>go('ask',0),{primary:true});
          s.hit(b,w('Читать','Read'),()=>{prev='pick';go('source',0)});
          return;
        }
        const f=formFor(ctx,p,()=>{
          const q=prompt.value.trim();
          if(!q){s.announce(w('Введи вопрос','Enter a question'));prompt.setAttribute('aria-invalid','true');return;}
          draft=q;last=smallAnswer(ctx,pageno,q);go('answer',last.source?2:1);s.announce(last.text);
        });
        const prompt=miniInput(f,w('Вопрос по странице','Question about the page'),draft,140);
        prompt.placeholder=w('Твой вопрос','Your question');
        event(ctx,prompt,'input',()=>{draft=prompt.value;prompt.removeAttribute('aria-invalid')});
                s.hit(b,w('Спросить','Ask'),()=>f.requestSubmit(),{primary:true});
        s.hit(b,w('Страница','Page'),()=>go('pick',0));
      },rest);
    }
    draw(false);
  }
  registry.ai=(h,c)=>chatCockpit(h,c);
  registry.lessonCoach=(h,c)=>chatCockpit(h,c,true);

  registry.aiModels=(host,ctx)=>{
    const s=cockpit(host,ctx,'die'),w=s.w;
    let location='local',mode='where',payload='text',vision=false,consent=false,message='';
    function go(to,n){mode=to;draw();stage(ctx,n)}
    function decision(){
      if(payload==='photo'&&!vision){
        message=w('Фото требует Vision.','Photos need Vision.');
        go('result',1);return;
      }
      if(location==='cloud'&&!consent){go('consent',1);return;}
      message=location==='local'?w('Подходит. Текст остаётся на устройстве.','Matches. Text stays on device.'):w('Маршрут подходит. Ничего не отправлено.','Route matches. Nothing was sent.');
      go('result',2);s.announce(message);
    }
    function draw(rest=true){
      s.shell.dataset.terminal=location;
      s.paint('LESSAI',w('ДЕМО · БЕЗ СЕТИ','DEMO · OFFLINE'),(p,b)=>{
        if(mode==='where'){
          p.append(node('strong',w('Где ответить?','Where to answer?'),CENTERED));
          s.hit(b,w('На телефоне','On device'),()=>{location='local';vision=consent=false;go('kind',1)});
          s.hit(b,w('В облаке','Cloud'),()=>{location='cloud';vision=consent=false;go('kind',1)},{primary:true});
        }else if(mode==='kind'){
          const opts=[['text',w('Текстовый вопрос','Text request')],['photo',w('Фото задачи','Problem photo')]];
          const req=miniselect(p,w('Тип запроса','Request type'),opts,payload);
          s.hit(b,w('Назад','Back'),()=>go('where',0));
          s.hit(b,w('К модели','Choose model'),()=>{payload=req.value;go('model',1)},{primary:true});
        }else if(mode==='model'){
          const modelOpts=location==='local'?[['text',w('.task · текст','.task · text')]]:
            [['text',w('Модель · текст','Text model')],['vision',w('Модель Vision','Vision model')]];
          const model=miniselect(p,w('Профиль модели','Model profile'),modelOpts,vision?'vision':'text');
          s.hit(b,w('Назад','Back'),()=>go('kind',1));
          s.hit(b,w('Проверить','Check'),()=>{vision=model.value==='vision';decision()},{primary:true});
        }else if(mode==='consent'){
          p.append(node('strong',w('Согласие для облака','Consent for cloud'),CENTERED));
          s.note(p,w('На сайте отправки нет.','No data sent here.'));
          s.hit(b,w('Отмена','Cancel'),()=>go('kind',1));
          s.hit(b,w('Проверить пример','Check sample'),()=>{consent=true;decision()},{primary:true});
        }else{
          p.append(node('strong',message,CENTERED));
          s.hit(b,w('Другой маршрут','New route'),()=>go('where',0),{primary:true});
        }
      },rest);
    }
    draw(false);
  };

  registry.study=(host,ctx)=>{
    const s=cockpit(host,ctx,'study'),w=s.w;
    let pack=packs[0],mode='topic',current=0,card=0,revealed=false,answerMsg='';
    const kindOpts=[['notes',w('Конспект','Notes')],['cards',w('Карточки','Flashcards')],['exercise',w('Практика','Practice')]];
    function go(next,n){mode=next;draw();stage(ctx,n);}
    function chooser(p,b){
      const f=formFor(ctx,p,()=>{current=card=0;revealed=false;answerMsg='';go(pick.value,2)});
      const pick=miniselect(f,w('Часть набора','Pack section'),kindOpts,'notes');
      s.hit(b,w('Открыть','Open'),()=>f.requestSubmit(),{primary:true});
      s.hit(b,w('Темы','Topics'),()=>go('topic',0));
    }
    function exercises(p,b){
      const e=pack.exercises[current];
      p.append(node('p',copy(ctx,e.q),'stud-challenge'));
      const f=formFor(ctx,p,()=>{
        const a=decimal(input.value);
        if(!Number.isFinite(a)){s.announce(w('Введи число','Enter a number'));input.setAttribute('aria-invalid','true');return;}
        answerMsg=(Math.abs(e.a-a)<epsilon?w('Верно · ','Correct · '):w('Разбор · ','Review · '))+copy(ctx,[e.work,e.en]);
        go('checked',2);s.announce(answerMsg);
      });
      const input=miniInput(f,w('Числовой ответ','Numeric answer'),'',12,true);
      input.placeholder=w('Ответ','Answer');
      s.hit(b,w('Проверить','Check'),()=>f.requestSubmit(),{primary:true});
      s.hit(b,w('К набору','To pack'),()=>go('pack',1));
    }
    function draw(rest=true){
      s.paint(w('УЧЕБНЫЙ НАБОР','STUDY PACK'),w('ПРИМЕР','SAMPLE'),(p,b)=>{
        if(mode==='topic'){
          const pick=miniselect(p,w('Тема набора','Pack topic'),packs.map(x=>[x.id,copy(ctx,x.name)]),pack.id);
          s.note(p,w('5 мин разбор · 10 мин практика','5 min review · 10 min practice'));
          s.hit(b,w('Собрать набор','Build pack'),()=>{pack=packs.find(x=>x.id===pick.value);go('pack',1)},{primary:true});
        }else if(mode==='pack'){
          p.append(node('strong',copy(ctx,pack.name),CENTERED));
          chooser(p,b);
        }else if(mode==='notes'){
          bookLine(p,ctx,pack.p);s.hit(b,w('К набору','To pack'),()=>go('pack',1),{primary:true});
        }else if(mode==='cards'){
          const id=pack.cards[card];
          p.append(node('strong',revealed?copy(ctx,cardCopy[id]):copy(ctx,cards[id].q),CENTERED));
          s.hit(b,revealed?w('Дальше →','Next →'):w('Перевернуть','Flip'),()=>{
            if(revealed){card=(card+1)%pack.cards.length;revealed=false}
            else revealed=true;
            draw();
          },{primary:true});
          s.hit(b,w('К набору','To pack'),()=>go('pack',1));
        }else if(mode==='exercise')exercises(p,b);
        else if(mode==='checked'){
          p.append(node('strong',answerMsg,CENTERED));
          s.hit(b,w('Дальше →','Next →'),()=>{current=(current+1)%pack.exercises.length;go('exercise',2)},{primary:true});
          s.hit(b,w('К набору','To pack'),()=>go('pack',1));
        }
      },rest);
    }
    draw(false);
  };

  registry.smartToday=(host,ctx)=>{
    const s=cockpit(host,ctx,'clock'),w=s.w;
    const tasks=[
      [w('Геометрия № 7','Geometry No. 7'),10],
      [w('Повторить карточку','Review a flashcard'),5],
      [w('Прочитать стр. 27','Read page 27'),5],
      [w('Два примера','Two practice problems'),10]
    ];
    let picked=[],dur=15,mode='budget',j=0,done=new Set();
    const opts=[5,10,15,20,25,30,35].map(v=>[String(v),v+w(' мин',' min')]);
    const minutes=()=>picked.reduce((n,a)=>n+a[1],0);
    function go(m,n){mode=m;draw();stage(ctx,n);}
    function draw(rest=true){
      s.paint('SMART TODAY',mode==='task'?(j+1)+' / '+picked.length:w('ПЛАН','PLAN'),(p,b)=>{
        if(mode==='budget'){
          const pick=miniselect(p,w('Свободное время','Time available'),opts,String(dur));
          p.prepend(node('strong',w('Сколько минут?','How much time?'),CENTERED));
          s.hit(b,w('Собрать','Build plan'),()=>{
            dur=+pick.value;let total=0;picked=[];
            tasks.forEach(a=>{if(total+a[1]<=dur){picked.push(a);total+=a[1]}});
            j=0;done.clear();go('ready',0);
          },{primary:true});
        }else if(mode==='ready'){
          p.append(node('strong',minutes()+w(' мин',' min'),'stud-hero'));
          s.note(p,picked.length+w(' шага · резерв ',' steps · spare ')+(dur-minutes())+w(' мин',' min'));
          s.hit(b,w('Начать','Start'),()=>go('task',1),{primary:true});
          s.hit(b,w('Другое время','Edit time'),()=>go('budget',0));
        }else if(mode==='task'){
          p.append(node('strong',picked[j][0],CENTERED));
          s.note(p,picked[j][1]+w(' мин',' min')+(done.has(j)?' · ✓':''));
          s.hit(b,done.has(j)?w('Снять отметку','Undo check'):w('Готово ✓','Done ✓'),()=>{
            if(done.has(j))done.delete(j);else done.add(j);
            draw();s.announce(done.size+' / '+picked.length);
          },{primary:true});
          s.hit(b,j+1===picked.length?w('Итоги','Summary'):w('Дальше →','Next →'),()=>{
            if(j+1===picked.length)go('result',2);else {j++;draw();}
          });
        }else{
          const total=picked.filter((_,idx)=>done.has(idx)).reduce((n,a)=>n+a[1],0);
          p.append(node('strong',done.size+' / '+picked.length,'stud-hero'));
          s.note(p,total+w(' из ',' of ')+minutes()+w(' мин готово',' min done'));
          s.hit(b,w('К шагам','Review steps'),()=>{j=0;go('task',1)});
          s.hit(b,w('Новый план','New plan'),()=>go('budget',0),{primary:true});
        }
      },rest);
    }
    draw(false);
  };

  const quizQuestions=[
    ['Основание 8, высота 3. Площадь?','Base 8, height 3. Area?'],
    ['Сторона 14. Длина её половины?','Side 14. Half its length?'],
    ['Угол между высотой и основанием?','Angle between height and base?'],
  ];
  registry.examPrep=(host,ctx)=>{
    const s=cockpit(host,ctx,'quiz'),w=s.w;
    let values=[],j=0,mode='question',weak=[],retried='',weakAt=0;
    const mistakes=['8 × 3 ÷ 2 = 12','14 ÷ 2 = 7','90°'];
    function go(a,n){mode=a;draw();stage(ctx,n);}
    function reset(){values=[];j=0;weak=[];retried='';weakAt=0;go('question',0);}
    function draw(rest=true){
      s.paint(w('КОНТРОЛЬНАЯ','PRACTICE QUIZ'),mode==='question'?(j+1)+' / 3':w('ПРОВЕРКА','REVIEW'),(p,b)=>{
        if(mode==='question'){
          p.append(node('strong',copy(ctx,quizQuestions[j]),'stud-challenge'));
          const f=formFor(ctx,p,()=>{
            const a=decimal(value.value);
            if(!Number.isFinite(a)){s.announce(w('Нужен числовой ответ','Enter a numeric answer'));value.setAttribute('aria-invalid','true');return;}
            values[j]=a;
            if(j<2){j++; draw();}
            else{weak=[];exam.forEach((e,i)=>{if(Math.abs(values[i]-e.a)>=epsilon)weak.push(i)});go('score',1);}
          });
          const value=miniInput(f,w('Ответ','Answer'),values[j]===undefined?'':num(ctx,values[j]),16,true);
          value.placeholder=w('Ответ','Answer');
          s.hit(b,j<2?w('Дальше →','Next →'):w('Проверить','Check quiz'),()=>f.requestSubmit(),{primary:true});
          if(j>0)s.hit(b,w('Назад','Back'),()=>{j--;draw()});
        }else if(mode==='score'){
          p.append(node('strong',(3-weak.length)+' / 3','stud-hero'));
          s.note(p,weak.length?w('Разбор: ','Review: ')+mistakes[weak[weakAt%weak.length]]:w('Все ответы верны','All answers correct'));
          if(weak.length)s.hit(b,w('Упражнение','Practice'),()=>{retried='';go('drill',2)},{primary:true});
          s.hit(b,w('Новый тест','New quiz'),reset,{primary:!weak.length});
        }else if(mode==='drill'){
          const r=exam[weak[weakAt%weak.length]].retry;
          p.append(node('strong',copy(ctx,r[0]),'stud-challenge'));
          const f=formFor(ctx,p,()=>{
            const v=decimal(a.value);
            if(!Number.isFinite(v)){a.setAttribute('aria-invalid','true');s.announce(w('Введи число','Enter a number'));return;}
            retried=(Math.abs(v-r[1])<epsilon?w('Верно · ','Correct · '):w('Разбор · ','Review · '))+copy(ctx,r[2]);
            go('drillScore',2);s.announce(retried);
          });
          const a=miniInput(f,w('Ответ на тренировку','Practice answer'),'',16,true);
          a.placeholder=w('Ответ','Answer');
          s.hit(b,w('Проверить','Check'),()=>f.requestSubmit(),{primary:true});
          s.hit(b,w('К оценке','To score'),()=>go('score',1));
        }else{
          p.append(node('strong',retried,CENTERED));
          s.hit(b,w('К оценке','To score'),()=>{weakAt++;go('score',1)},{primary:true});
          s.hit(b,w('Новый тест','New quiz'),reset);
        }
      },rest);
    }
    draw(false);
  };


  /* Local specimen OCR: recognition consumes the actual rendered canvas pixels.
   * The viewfinder knows its two ruled bands; this is not a general photo/OCR model.
   * The finite alphabet plus confidence threshold deliberately exposes uncertain marks.
   */
  const specimenOCR=(()=>{
    const shortAlphabet='0123456789x=+−²()·/S.';
    const alph={
      ru:'абвгдежзийклмнопрстуфхцчшщъыьэюяё1234567890.,№§',
      en:'abcdefghijklmnopqrstuvwxyz1234567890.,#§',
    };
    const cfg={
      photo:{width:566,height:224,cols:14,cw:35,ch:73,x:38,y:[74],points:46},
      diary:{width:688,height:274,cols:20,cw:26,ch:50,x:52,y:[61,172],points:33},
    };
    const R=18,C=15;
    const ink='#28342a';
    const font=k=>'530 '+k.points+'px "Lesson Fold Sans", monospace';
    function glyph(c,k,ch,x,y,jitter=0){
      c.font=font(k);c.fillStyle=ink;c.textAlign='center';c.textBaseline='middle';
      c.fillText(ch,x+k.cw/2,y+k.ch/2+jitter,k.cw-3);
    }
    function sample(frame,k,x,y){
      const bit=new Uint8Array(R*C);
      let total=0;
      for(let r=0,i=0;r<R;r++)for(let col=0;col<C;col++,i++){
        let sum=0;
        const dx=x+Math.floor((col+.5)*k.cw/C),dy=y+Math.floor((r+.5)*k.ch/R);
        for(let j=0;j<2;j++)for(let l=0;l<2;l++){
          const a=((dy+j)*frame.width+dx+l)*4;
          if(frame.data[a]<92&&frame.data[a+1]<100&&frame.data[a+2]<94)sum++;
        }
        if(sum>=2){bit[i]=1;total++;}
      }
      return {bit,total};
    }
    function templates(k,charset){
      const tile=node('canvas');tile.width=k.cw+3;tile.height=k.ch+3;
      const c=tile.getContext('2d',{willReadFrequently:true});
      return [...new Set([...charset])].map(ch=>{
        c.fillStyle='#dce2c2';c.fillRect(0,0,tile.width,tile.height);
        glyph(c,k,ch,0,0);
        const bits=sample(c.getImageData(0,0,tile.width,tile.height),k,0,0);
        return {ch,...bits};
      });
    }
    function compare(a,b){
      let merit=0;
      // Their true pixel shapes may be slightly off the line with handwriting slant.
      for(let offset=-1;offset<=1;offset++){
        let same=0;
        for(let r=0;r<R;r++){
          const rr=r+offset;
          if(rr<0||rr>=R)continue;
          for(let c=0;c<C;c++)same+=a.bit[r*C+c]&b.bit[rr*C+c];
        }
        merit=Math.max(merit,2*same/(a.total+b.total));
      }
      return merit;
    }
    function paint(canvas,kind,lines,notes,language){
      const k=cfg[kind];
      canvas.width=k.width;canvas.height=k.height;
      const c=canvas.getContext('2d',{willReadFrequently:true});
      if(!c)return null;
      c.fillStyle='#dfe4c8';c.fillRect(0,0,k.width,k.height);
      const wash=c.createLinearGradient(0,10,k.width,k.height);
      wash.addColorStop(0,'#f1ecd5');wash.addColorStop(.64,'#dbe3c6');wash.addColorStop(1,'#c7d0ac');
      c.fillStyle=wash;c.fillRect(0,0,k.width,k.height);
      c.lineWidth=1;c.strokeStyle='#b7c5a777';
      c.beginPath();
      for(let x=18;x<k.width;x+=22){c.moveTo(x,0);c.lineTo(x,k.height);}
      for(let y=14;y<k.height;y+=22){c.moveTo(0,y);c.lineTo(k.width,y);}
      c.stroke();
      c.strokeStyle='#aa8b7299';c.beginPath();c.moveTo(29,6);c.lineTo(29,k.height-7);c.stroke();
      c.fillStyle='#668267';
      c.font='650 23px "Lesson Fold Sans", sans-serif';c.textAlign='left';c.textBaseline='alphabetic';
      notes.forEach((a,i)=>c.fillText(a,k.x,k.y[i]-12,k.width-68));
      c.strokeStyle='#8fa98b';c.beginPath();
      for(const top of k.y){c.moveTo(k.x,top+k.ch-1);c.lineTo(k.width-30,top+k.ch-1)}
      c.stroke();
      for(let j=0;j<lines.length;j++){
        [...lines[j]].slice(0,k.cols).forEach((ch,i)=>glyph(c,k,ch,k.x+k.cw*i,k.y[j],i%5===1?1.1:(i%4===2?-.8:0)));
      }
      const types=templates(k,kind==='photo'?shortAlphabet:alph[language]??alph.ru);
      return {
        snapshot:()=>c.getImageData(0,0,k.width,k.height),
        read(frame){
          return k.y.map(y=>{
            let text='',low=0;
            for(let i=0;i<k.cols;i++){
              const a=sample(frame,k,k.x+i*k.cw,y);
              if(a.total===0){text+=' ';continue;}
              let best=null,confidence=0;
              for(const b of types){
                if(!b.total)continue;
                const m=compare(a,b);
                if(m>confidence){best=b.ch;confidence=m}
              }
              if(confidence<.67){text+='?';low++}
              else text+=best;
            }
            return {text:text.trim(),low};
          });
        }
      };
    }
    return {paint};
  })();

  function ocrCockpit(host,ctx,kind) {
    const lang=ctx.lang, w=(r,e)=>loc(ctx,r,e),diary=kind==='diary';
    const photos=['3x + 6 = 18','2x − 5 = 9','x² − 4 = 0'];
    const names=diary?[w('Геометрия','Geometry'),w('История','History')]:[w('Из тетради','From a notebook')];
    const realLines=diary?[[w('стр. 42, № 7','p. 42, #7'), '§ 9']]:photos.map(z=>[z]);
    const wrap=host.appendChild(node('section',null,'lcd-pilot'));
    wrap.dataset.cockpitCamera=kind;
    const head=wrap.appendChild(node('header',null,'lc-head'));
    head.append(node('h3',diary?w('Дневник','Diary'):w('Видоискатель','Viewfinder')),
                node('span',w('Локальный образец','Local sample'),'lc-badge'));
    const live=wrap.appendChild(node('div',null,'lc-live'));
    const edit=wrap.appendChild(node('div',null,'lc-edit'));edit.hidden=true;
    const summary=wrap.appendChild(node('div',null,'lc-result'));summary.hidden=true;
    const status=wrap.appendChild(node('p',null,'lc-status'));
    status.setAttribute('role','status');
    const actions=wrap.appendChild(node('div',null,'lc-actions'));
    const shutterLabel=diary?w('Сканировать пример','Scan sample'):w('Сфотографировать пример','Take a sample photo');
    const shutter=node('button',null,'lc-shutter');
    shutter.type='button';shutter.id='study-shutter-'+(++labelSerial);
    shutter.dataset.cockpitCamera=kind;shutter.dataset.ocrAction='shutter';
    const shutterIcon=svg('svg',{viewBox:'0 0 24 24',width:'20',height:'20','aria-hidden':'true',fill:'none',stroke:'currentColor','stroke-width':1.6});
    shutterIcon.append(diary?svg('path',{d:'M4 8V4h4m8 0h4v4m0 8v4h-4m-8 0H4v-4M7 12h10'}):
                       svg('path',{d:'M4 8h4l2-3h4l2 3h4a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1z M15 13a3 3 0 1 1-6 0 3 3 0 0 1 6 0'}));
    shutterIcon.classList.add('lc-shutter-glyph');
    shutter.append(shutterIcon,node('span',shutterLabel,'lc-shutter-label'));
    shutter.setAttribute('aria-label',shutterLabel);
    if(typeof ctx.mount==='function')ctx.mount('shutter',shutter);
    const fallback=!shutter.parentNode;
    if(fallback){wrap.dataset.inlineShutter='true';wrap.append(shutter)}
    let mark=0, captureKit=null, phase='aim', timers=new Set();
    const dark=matchMedia('(prefers-reduced-motion: reduce)');
    const later=(f,n)=>{
      if(ctx.signal.aborted)return;
      if(dark.matches){f();return;}
      const ticket=setTimeout(()=>{timers.delete(ticket);if(!ctx.signal.aborted)f();},n);
      timers.add(ticket);
    };
    ctx.signal.addEventListener('abort',()=>{timers.forEach(clearTimeout);timers.clear();},{once:true});
    function state(k) {
      phase=k;wrap.dataset.cameraPhase=k;
      const work=k==='flash'||k==='scan';
      shutter.disabled=work;shutter.setAttribute('aria-busy',String(work));wrap.toggleAttribute('data-busy',work);
      live.hidden=k==='review'||k==='result';edit.hidden=k!=='review';summary.hidden=k!=='result';
      actions.hidden=k!=='aim'||diary;
    }
    function aim(rest=false){
      state('aim');capBeat(0);
      edit.replaceChildren();summary.replaceChildren();
      status.textContent=diary?w('Наведи на две строки','Frame two lines'):w('Пример ','Sample ')+(mark+1)+' / '+photos.length;
      const paper=node('canvas',null,'lc-paper');paper.setAttribute('role','img');
      paper.setAttribute('aria-label',w('Учебный образец. ','Teaching sample. ')+names.map((n,i)=>n+': '+realLines[mark][i]).join('. '));
      live.replaceChildren(paper);
      captureKit=specimenOCR.paint(paper,kind,realLines[mark],names,lang);
      if(!captureKit){shutter.disabled=true;status.textContent=w('Образец недоступен','Sample unavailable')}
      if(rest)shutter.focus({preventScroll:true});
    }
    const capBeat=n=>stage(ctx,n);
    if(!diary){
      const label=node('label',w('Сфотографировать','Take photo'),'lc-shutter-link');
      label.htmlFor=shutter.id;actions.append(label);
      const next=button(ctx,actions,w('Другой ↻','Next ↻'),()=>{mark=(mark+1)%photos.length;aim()},'button');
      next.dataset.ocrAction='next-sample';
      next.setAttribute('aria-label',w('Другой пример','Next sample'));
    }
    function showResult(title,rows){
      state('result');summary.replaceChildren(node('strong',title,'lc-big-result'));
      rows.forEach(t=>line(summary,t));
      capBeat(2);status.textContent=w('Готово · демо','Done · demo');
      shutter.focus({preventScroll:true});
    }
    function photoEdit(lines){
      const f=formFor(ctx,edit,()=>{
        try{
          const z=solve(formula.value);
          const norm=expression(ctx,[[z.a,2],[z.b,1],[z.c,0]])+' = 0';
          if(z.type==='linear'){
            showResult('x = '+num(ctx,z.roots[0]),[expression(ctx,[[z.b,1]])+' = '+num(ctx,-z.c),
              w('Раздели на ','Divide by ')+num(ctx,z.b)+'.']);
          }else if(z.roots){
            showResult(z.roots.map(v=>'x = '+num(ctx,v)).join(' / '),[norm,'D = '+num(ctx,z.d)]);
          }else showResult(z.type==='any'?w('Любое x','Any x'):w('Нет корней','No roots'),[norm]);
        }catch(_){formula.setAttribute('aria-invalid','true');status.textContent=w('Проверь формулу','Check the formula');}
      });
      const row=f.appendChild(node('div',null,'lc-edit-row'));
      const formula=miniInput(row,w('Проверенная формула','Checked formula'),lines[0].text,120);
      formula.dataset.ocrField='equation';
      formula.placeholder='3x + 6 = 18';
      const a=f.appendChild(node('div',null,'lc-actions'));
      button(ctx,a,w('Решить','Solve'),null,'submit').dataset.ocrAction='solve';
      event(ctx,formula,'input',()=>formula.removeAttribute('aria-invalid'));
    }
    function diaryEdit(lines){
      const f=formFor(ctx,edit,()=>{
        const picked=keep.filter(z=>z.box.checked);
        if(!picked.length){status.textContent=w('Выбери строку','Select a line');return;}
        if(picked.some(z=>!z.x.value.trim())){status.textContent=w('Заполни строку','Fill in the line');return;}
        showResult(w('Добавлено: ','Added: ')+picked.length,picked.map((z,i)=>z.name+': '+z.x.value.trim()));
      });
      const keep=lines.map((s,i)=>{
        const parent=f.appendChild(node('div',null,'lc-edit-row'));
        const box=checked(parent,w('Добавить эту строку','Include this line'),i===0);
        box.dataset.ocrField='include';
        const x=miniInput(parent,w('Текст задания','Assignment text'),s.text,80);
        x.dataset.ocrField='assignment';x.title=names[i];
        return {x,box,name:names[i]};
      });
      const a=f.appendChild(node('div',null,'lc-actions'));
      button(ctx,a,w('Добавить','Add selected'),null,'submit').dataset.ocrAction='confirm';
    }
    function onShutter(){
      if(!captureKit||phase==='scan'||phase==='flash')return;
      if(phase==='review'||phase==='result'){aim(true);return;}
      const frame=captureKit.snapshot();
      state('flash');status.textContent=w('Кадр сохранён','Sample captured');
      later(()=>{
        state('scan');status.textContent=w('Читаем пиксели…','Reading pixels…');capBeat(1);
        const lines=captureKit.read(frame);
        // Reveal only letters actually recognized in the frozen frame. No network backfill.
        later(()=>{status.textContent=lines[0].text||w('Слишком светло','Too faint')},280);
        if(diary)later(()=>{status.textContent=lines.map(z=>z.text).join(' · ')},540);
        later(()=>{
          state('review');
          edit.replaceChildren();edit.dataset.reveal='';
          if(diary)diaryEdit(lines);else photoEdit(lines);
          status.textContent=lines.some(x=>x.low)?w('Проверь знак «?»','Check the “?” mark'):w('Сверь и подтверди','Review and confirm');
          if(shutter===document.activeElement)edit.querySelector('button')?.focus({preventScroll:true});
        },770);
      },145);
    }
    event(ctx,shutter,'click',onShutter);
    aim();
  }

  registry.photomath=(host,ctx)=>ocrCockpit(host,ctx,'photo');
  registry.scan=(host,ctx)=>ocrCockpit(host,ctx,'diary');

  window.LessonTryStudy=Object.freeze(registry);
})();

