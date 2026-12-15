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

  registry.graph = (host, ctx) => {
    const t = (r,e) => loc(ctx,r,e);
    caption(host,t('Введи функцию от x. Поддерживаются степени, скобки, sin(x), cos(x), sqrt(x) и abs(x).', 'Enter a function of x. Powers, parentheses, sin(x), cos(x), sqrt(x), and abs(x) work here.'));
    let expr = parse('x²−4'), name = 'x² − 4', extent = 6;
    const form = formFor(ctx, host, () => {
      try {
        const cleaned = input.value.replace(/^\s*y\s*=\s*/i, '');
        const next = parse(cleaned);
        expr = next; name = cleaned;
        status.textContent = t('Построено: y = ', 'Plotted: y = ') + name;
        draw(); stage(ctx, 1);
      } catch (_) {
        status.textContent = t('Не удалось прочитать функцию. Проверь скобки и знаки. Пример: x² − 4.', 'Could not read that function. Check the parentheses and operators. Try x² − 4.');
      }
    });
    const input = textField(form,t('Функция y =','Function y ='),name);
    const act = actions(form);
    button(ctx,act,t('Построить','Plot'),null,'submit');
    const zoom = add => {
      extent = Math.max(1.5, Math.min(24, extent * add));
      draw(); status.textContent = t('Масштаб изменён. ', 'Zoom changed. ') + desc.textContent; stage(ctx, 2);
    };
    const zin = button(ctx,act,t('Приблизить +','Zoom in +'),()=>zoom(.5));
    const zout = button(ctx,act,t('Отдалить −','Zoom out −'),()=>zoom(2));
    const figure = node('figure');
    figure.className = 'fg-try-study-plot';
    figure.style.margin = '0';
    const chart = svg('svg',{width:'100%',height:'205',viewBox:'0 0 360 205',role:'img'});
    const desc = node('figcaption');
    figure.append(chart,desc);
    host.append(figure);
    const status = out(host,true);
    const plotRect = [26, 13, 328, 173];
    function draw() {
      zin.disabled = extent <= 1.5; zout.disabled = extent >= 24;
      const [l,top,w,h]=plotRect;
      const X = x => l+w*(x+extent)/(2*extent);
      const Y = y => top+h*(extent-y)/(2*extent);
      chart.replaceChildren(svg('rect',{x:0,y:0,width:360,height:205,rx:12,fill:'#101711'}));
      const step = extent >= 24 ? 6 : extent >= 12 ? 4 : extent >= 6 ? 2 : extent >= 3 ? 1 : .5;
      for (let i=-extent; i<=extent+.001; i+=step) {
        const x = X(i), y = Y(i), axis = Math.abs(i) < epsilon;
        chart.append(svg('path',{d:'M '+x+' '+top+' v '+h+' M '+l+' '+y+' h '+w,
          stroke:axis?'#698067':'#2b382c','stroke-width':axis?'1.05':'.7',fill:'none'}));
        if (!axis && x >= l+11 && x <= l+w-10) chart.append(svg('text',{x,y:199,fill:'#bdc9b9','font-size':10,'text-anchor':'middle'},num(ctx,i,1)));
      }
      chart.append(svg('text',{x:341,y:Y(0)-4,fill:'#b8ccad','font-size':11},'x'),
                   svg('text',{x:X(0)+7,y:24,fill:'#b8ccad','font-size':11},'y'));
      let p='', prevN=null, prevV=null, connected=false, finite=false, lastRoot=-Infinity;
      const roots=[];
      for (let i=0;i<=400;i++) {
        const x=-extent + 2*extent*i/400, v=evaluate(expr,x);
        const valid=Number.isFinite(v);
        finite ||= valid;
        if (valid && prevV !== null) {
          let root = null;
          if (Math.abs(v) < epsilon && Math.abs(prevV) >= epsilon) root=x;
          else if (v*prevV < 0 && Math.min(Math.abs(v),Math.abs(prevV)) < extent) {
            const estimate=prevN+(x-prevN)*(-prevV)/(v-prevV);
            const val=evaluate(expr,estimate);
            if (Number.isFinite(val) && Math.abs(val)<Math.max(.004,.1*(Math.abs(v)+Math.abs(prevV)))) root=estimate;
          }
          if (root !== null && root-lastRoot > extent/100) { roots.push(root); lastRoot=root; }
        }
        prevN=x; prevV=valid?v:null;
        if (!valid || Math.abs(v)>extent) {connected=false;continue;}
        p+=(connected ? 'L':'M')+X(x).toFixed(2)+' '+Y(v).toFixed(2)+' ';connected=true;
      }
      if (roots.length) roots.slice(0,12).forEach(r => chart.append(svg('circle',{cx:X(r),cy:Y(0),r:3.6,fill:'#182018',stroke:'#d2efad','stroke-width':1.3})));
      if (p) chart.append(svg('path',{d:p,stroke:'#c5f195',fill:'none','stroke-width':1.9,'stroke-linejoin':'round','stroke-linecap':'round'}));
      let d=t('Видимый интервал x и y: ','Visible x and y range: ')+display('−'+num(ctx,extent,1))+'…'+num(ctx,extent,1)+'.';
      if (!finite) d+=' '+t('На этом интервале функция не определена.','The function is undefined in this range.');
      else if (!p) d+=' '+t('Кривая вне рамки. Попробуй отдалить график.','The curve is outside this view. Try zooming out.');
      else if (roots.length) d+=' '+t('Видимые пересечения с осью x: ≈ ','Visible x-intercepts: ≈ ')+roots.slice(0,6).map(x=>num(ctx,x,2)).join('; ')+'.';
      desc.textContent=d;
      chart.setAttribute('aria-label', 'y = '+name+'. '+d);
    }
    draw();
  };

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
  function pagePreview(ctx,host,page) {
    const doc = node('article',null,'fg-try-study-paper');
    doc.setAttribute('aria-label',sampleName(ctx)+' · '+pageText(ctx,page.p));
    line(doc,sampleName(ctx)+' · '+pageText(ctx,page.p));
    doc.append(node('h4',copy(ctx,page.title)));
    line(doc,copy(ctx,page.body));
    line(doc,copy(ctx,page.tip));
    host.replaceChildren(doc);
  }

  registry.photomath = (host,ctx) => {
    const t=(r,e)=>loc(ctx,r,e);
    const samples=[
      {name:t('Тетрадь · № 1','Notebook · No. 1'), shown:'3x + 6 = 18', ocr:'3x + 6 = 18'},
      {name:t('Тетрадь · № 2','Notebook · No. 2'), shown:'2x − 5 = 9', ocr:'2x − S = 9'},
      {name:t('Тетрадь · № 3','Notebook · No. 3'), shown:'x² − 4 = 0', ocr:'x² − 4 = 0'}
    ];
    caption(host,t('На сайте — примеры снимков, без камеры и настоящего распознавания. Сверь формулу с образцом и реши её или введи свою.', 'The website uses sample captures, not a camera or real OCR. Check the formula against the sample, then solve it or enter your own.'));
    const choice=select(host,t('Снимок задачи','Problem capture'),samples.map((x,i)=>[String(i),x.name]));
    const photo=node('div',null,'fg-try-study-paper'); host.append(photo);
    const pull=actions(host);
    const form=formFor(ctx,host,()=>{
      const text=input.value.trim();
      try {
        const s=solve(text);
        const norm=expression(ctx,[[s.a,2],[s.b,1],[s.c,0]])+' = 0';
        const root=x=>'x = '+num(ctx,x);
        solved.replaceChildren(node('strong',t('Разбор уравнения','Equation breakdown')));
        if(s.type==='linear') {
          const moved=expression(ctx,[[s.b,1]])+' = '+num(ctx,-s.c);
          line(solved,t('Собери члены с x слева, числа справа: ','Collect x terms on the left and constants on the right: ')+moved);
          line(solved,t('Раздели обе части на ','Divide both sides by ')+num(ctx,s.b)+': '+root(s.roots[0])+'.');
          status.textContent=root(s.roots[0]);
        } else if(s.type==='any'||s.type==='none') {
          line(solved,t('После приведения: ','After simplifying: ')+norm+'.');
          const m=s.type==='any'?t('Подходит любое действительное x.','Every real x works.'):t('Решений нет.','There are no solutions.');
          line(solved,m); status.textContent=m;
        } else {
          line(solved,t('Перенеси всё в левую часть: ','Move all terms to the left: ')+norm+'.');
          line(solved,t('Дискриминант D = b² − 4ac = ','Discriminant D = b² − 4ac = ')+num(ctx,s.d)+'.');
          const m=s.roots?s.roots.map(root).join(t(' или ',' or ')):t('Нет действительных корней.','No real roots.');
          line(solved,m); status.textContent=m;
        }
        stage(ctx,2);
      } catch (_) {
        solved.replaceChildren();
        status.textContent=t('Проверь запись по снимку. Здесь решаются уравнения первой и второй степени, например 3x + 6 = 18.', 'Check the formula against the sample. This demo solves linear and quadratic equations, for example 3x + 6 = 18.');
      }
    });
    const input=textField(form,t('Проверенная формула','Checked formula'),'');
    input.placeholder='3x + 6 = 18';
    const a=actions(form);
    button(ctx,a,t('Решить уравнение','Solve equation'),null,'submit');
    const solved=out(host);
    const status=out(host,true);
    const current=()=>samples[Number(choice.value)];
    function preview() {
      const s=current();
      photo.replaceChildren(node('strong',s.name),node('p',s.shown),node('small',t('Учебный образец','Sample capture')));
    }
    function reset() { input.value=''; solved.replaceChildren(); status.textContent=''; preview(); stage(ctx,0); }
    button(ctx,pull,t('Показать распознанный пример','Load sample OCR text'),()=>{
      input.value=current().ocr;
      solved.replaceChildren();
      status.textContent=t('Образец загружен. Если есть опечатка, исправь её в поле.','Sample loaded. Correct any typo in the text field.');
      stage(ctx,1);
    });
    event(ctx,choice,'change',reset); preview();
  };

  registry.scan = (host,ctx) => {
    const t=(r,e)=>loc(ctx,r,e);
    caption(host,t('Учебный снимок, не настоящая камера. В этом демо можно исправить распознанные строки и добавить только выбранные задания.', 'A sample capture, not a live camera. Correct the sample OCR lines and add only the assignments you select.'));
    const fixtures=[
      [t('Геометрия','Geometry'),t('стр. 42, № 7','p. 42, No. 7'),t('стр. 47, № 7','p. 47, No. 7')],
      [t('История','History'),t('§ 9','§ 9'),t('§ 9','§ 9')]
    ];
    const paper=host.appendChild(node('article',null,'fg-try-study-paper'));
    paper.append(node('h4',t('Образец дневника','Sample homework diary')));
    fixtures.forEach(([n,v])=>line(paper,n+': '+v));
    const controls=actions(host);
    const form=formFor(ctx,host,()=>{
      const selected=fields.filter(x=>x.keep.checked);
      if (!selected.length) { status.textContent=t('Выбери хотя бы одну строку.','Select at least one line.'); return; }
      if (selected.some(x=>!x.value.value.trim())) { status.textContent=t('Заполни пустую строку перед добавлением.','Fill in any blank selected line before adding.'); return; }
      const rows=selected.map(x=>[x.name,x.value.value.trim()]);
      saved.replaceChildren(node('strong',t('Добавлено в пробный список заданий','Added to the demo assignment list')));
      const list=node('ul');
      rows.forEach(([name,value])=>list.appendChild(node('li',name+': '+value)));
      saved.append(list); saved.hidden=false;
      status.textContent=t('Добавлено заданий: ','Assignments added: ')+rows.length+'.';
      stage(ctx,2);
    });
    form.hidden=true;
    const fields=fixtures.map(([name,_,raw],i)=>{
      const g=node('fieldset'); g.append(node('legend',name)); form.append(g);
      return {name, raw, value:textField(g,t('Текст задания','Assignment text'),raw), keep:checked(g,t('Добавить эту строку','Include this line'),i===0)};
    });
    const a=actions(form);
    button(ctx,a,t('Добавить выбранные','Add selected lines'),null,'submit');
    const status=out(host,true), saved=out(host); saved.hidden=true;
    const reset=()=>{
      fields.forEach((x,i)=>{x.keep.checked=i===0; x.value.value=x.raw;});
      saved.hidden=true; saved.replaceChildren(); status.textContent='';
    };
    button(ctx,controls,t('Показать распознанный образец','Show sample OCR text'),()=>{
      reset(); form.hidden=false;
      status.textContent=t('Сверь строки и отметь нужные.','Check the text and select which assignments to add.');
      stage(ctx,1);
    });
    button(ctx,a,t('Начать заново','Start over'),()=>{
      reset(); form.hidden=true; stage(ctx,0);
      controls.firstElementChild?.focus();
    });
  };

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
  registry.cards = (host,ctx) => {
    const t=(r,e)=>loc(ctx,r,e);
    let i=0, revealed=false, rated=false;
    const grades=new Map();
    caption(host,t('Пролистай три карточки и оцени, что помнишь. Сроки ниже — учебный пример, не расчёт FSRS.', 'Review three cards and rate your recall. The example intervals here are illustrative, not an FSRS calculation.'));
    const panel=out(host);
    const row=actions(host);
    const flip=button(ctx,row,t('Показать ответ','Show answer'),()=>{
      if (revealed) return;
      revealed=true; draw(); status.textContent=t('Ответ открыт. Теперь оцени свой ответ.','Answer revealed. Rate your recall.');
      ratingButtons[0].focus(); stage(ctx,1);
    });
    const next=button(ctx,row,t('Следующая карточка','Next card'),()=>{
      i=(i+1)%cards.length; revealed=false; rated=false; draw(); status.textContent='';
      flip.focus(); stage(ctx,0);
    });
    const rr=actions(host);
    const ratings=[
      [t('Снова','Again'),t('через 10 минут','in 10 minutes')],
      [t('Трудно','Hard'),t('завтра','tomorrow')],
      [t('Хорошо','Good'),t('через 2 дня','in 2 days')],
      [t('Легко','Easy'),t('через 4 дня','in 4 days')]
    ];
    const ratingButtons=ratings.map(([label,when])=>button(ctx,rr,label,()=>{
      grades.set(i,when); rated=true; draw();
      status.textContent=t('Пример следующего повтора: ','Example next review: ')+when+'.';
      next.focus(); stage(ctx,2);
    }));
    const status=out(host,true);
    function draw() {
      panel.replaceChildren(node('span',t('Карточка ','Card ')+(i+1)+' / '+cards.length),
                            node('h4',copy(ctx,cards[i].q)));
      if (revealed) line(panel,copy(ctx,cards[i].a));
      if (rated) line(panel,t('Следующий повтор: ','Next review: ')+grades.get(i)+'.');
      line(panel,t('Оценено: ','Rated: ')+grades.size+' / '+cards.length);
      flip.disabled=revealed;
      rr.hidden=!revealed || rated;
      next.disabled=!rated;
    }
    draw();
  };

  registry.library = (host,ctx) => {
    const t=(r,e)=>loc(ctx,r,e);
    caption(host,t('Оригинальный учебный пример, четыре страницы. Сохрани ссылку на текущую страницу в пробную заметку и открой её позже.', 'An original four-page teaching sample. Save the current page link in a demo note, then reopen it later.'));
    let index=pages.findIndex(x=>x.p===42), bookmark=null;
    const choice=select(host,t('Страница учебника','Sample book page'),pages.map(p=>[String(p.p),pageText(ctx,p.p)+' · '+copy(ctx,p.title)]), '42');
    const paper=host.appendChild(node('div'));
    const nav=actions(host);
    const back=button(ctx,nav,t('Предыдущая','Previous page'),()=>go(index-1));
    const forward=button(ctx,nav,t('Следующая','Next page'),()=>go(index+1));
    const form=formFor(ctx,host,()=>{
      bookmark={p:pages[index].p, text:note.value.trim()};
      drawNote();
      status.textContent=t('Ссылка сохранена в пробной заметке: стр. ','Page saved in the demo note: p. ')+bookmark.p+'.';
      stage(ctx,2);
    });
    const note=textField(form,t('Текст заметки (по желанию)','Note text (optional)'),'');
    note.placeholder=t('Повторить перед контрольной','Review before the quiz');
    const act=actions(form);
    button(ctx,act,t('Сохранить ссылку в заметку','Save page link to note'),null,'submit');
    const saved=out(host); saved.hidden=true;
    const title=node('strong',t('Пробная заметка','Demo note'));
    const noteText=node('p');
    const restore=button(ctx,saved,'',()=>{
      go(pages.findIndex(p=>p.p===bookmark.p));
      status.textContent=t('Открыта страница из заметки: ','Opened the bookmarked page: ')+bookmark.p+'.';
    });
    saved.prepend(title,noteText);
    const status=out(host,true);
    function go(i) {
      if(i<0 || i>=pages.length) return;
      index=i; draw();
      status.textContent=t('Открыта страница ','Opened page ')+pages[index].p+'.';
      stage(ctx,1);
    }
    function draw() {
      choice.value=String(pages[index].p); back.disabled=index===0; forward.disabled=index===pages.length-1;
      pagePreview(ctx,paper,pages[index]);
    }
    function drawNote() {
      saved.hidden=false; noteText.hidden=!bookmark.text; noteText.textContent=bookmark.text;
      restore.textContent=sampleName(ctx)+' · '+pageText(ctx,bookmark.p);
    }
    event(ctx,choice,'change',()=>go(pages.findIndex(p=>p.p===+choice.value)));
    draw();
  };

  registry.pdfSearch = (host,ctx) => {
    const t=(r,e)=>loc(ctx,r,e);
    caption(host,t('Поиск идёт по тексту четырёх страниц учебного примера. Файлы не загружаются.', 'Search across four sample textbook pages. No files are uploaded.'));
    const form=formFor(ctx,host,search);
    const q=textField(form,t('Термин или фраза','Term or phrase'),t('медиана','median'),80);
    const a=actions(form); button(ctx,a,t('Найти в учебнике','Search sample book'),null,'submit');
    const hits=out(host), status=out(host,true), preview=host.appendChild(node('div'));
    hits.hidden=true;
    function search() {
      const query=fold(q.value);
      preview.replaceChildren(); hits.replaceChildren(); hits.hidden=true;
      if (!query) { status.textContent=t('Введи хотя бы одно слово.','Enter at least one word.'); return; }
      const matching=pages.map(p=>({p, body:copy(ctx,p.body),title:copy(ctx,p.title),tip:copy(ctx,p.tip)}))
        .filter(x=>[x.title,x.body,x.tip].some(s=>fold(s).includes(query)));
      status.textContent=matching.length?t('Страниц найдено: ','Pages found: ')+matching.length+'.':t('В образце ничего не найдено. Попробуй другой термин.','No sample pages match. Try a different term.');
      if (!matching.length) return;
      hits.hidden=false; const ul=node('ul'); hits.append(ul);
      matching.forEach(x=>{
        const li=node('li');
        const open=button(ctx,li,pageText(ctx,x.p.p)+' · '+x.title,()=>{
          pagePreview(ctx,preview,x.p);
          status.textContent=t('Открыта страница ','Opened page ')+x.p.p+'.';
          stage(ctx,2);
        });
        open.setAttribute('aria-label',t('Открыть ','Open ')+open.textContent);
        line(li,fold(x.body).includes(query)?x.body:fold(x.tip).includes(query)?x.tip:x.title);
        ul.append(li);
      });
      stage(ctx,1);
    }
  };


  function questionFor(ctx, p) {
    return p===27 ? loc(ctx,'Зачем нужна медиана?','What does a median do?')
      : loc(ctx,'Почему делим на два?','Why do we divide by two?');
  }
  function localAnswer(ctx, p, value) {
    const t=(r,e)=>loc(ctx,r,e);
    const q=fold(value);
    const area=/площад|дели|треугольник|формул|area|divid|half|triangle|formula/.test(q);
    const median=/медиан|середин|median|midpoint/.test(q);
    const height=/высот|основан|angle|height|base|perpendic/.test(q);
    const practice=/упражнен|пример|задач|practice|example|exercis/.test(q);
    if (p===27 && (median || practice)) {
      const page=byPage(27);
      return {source:page, text: practice
        ? t('Попробуй: сторона BC = 14 см. Медиана идёт в точку M. Чему равны BM и MC? Подсказка: раздели сторону пополам.',
           'Try this: side BC is 14 cm. The median goes to point M. How long are BM and MC? Hint: halve the side.')
        : copy(ctx,page.body)+' '+copy(ctx,page.tip)};
    }
    if (p===42 && (area || practice || height)) {
      const page=byPage(42);
      return {source:page,text:practice
        ? t('Найди площадь при основании 8 см и высоте 5 см. Подсказка: произведение 8 × 5 ещё нужно разделить на два.',
           'Find the area with a base of 8 cm and a height of 5 cm. Hint: divide 8 × 5 by two.')
        : height ? copy(ctx,byPage(41).body)+' '+copy(ctx,page.body) : copy(ctx,page.tip)};
    }
    return {source:null, text:t('Для такого вопроса в локальном примере нет ответа. Выбери вопрос-подсказку или другую страницу.',
                               'This local sample has no answer to that question. Try a suggested question or a different page.')};
  }
  function chat(host, ctx, isCoach) {
    const t=(r,e)=>loc(ctx,r,e);
    caption(host,t('Демо отвечает только по двум учебным страницам. ИИ здесь не запускается; текст никуда не отправляется.',
                   'This demo answers from two sample pages. It does not run a model or send your text anywhere.'));
    const context=isCoach ? select(host,t('Тема активного урока','Current lesson topic'),
      [['27',t('Геометрия · медиана','Geometry · medians')],['42',t('Геометрия · площадь','Geometry · area')]],'27') : null;
    const source=select(host,t('Страница источника','Source page'),
      [27,42].map(n=>[String(n),sampleName(ctx)+' · '+pageText(ctx,n)]),isCoach?'27':'42');
    const pview=host.appendChild(node('div')); pview.hidden=true;
    const references=actions(host);
    const peek=button(ctx,references,t('Открыть источник','Open source page'),()=>{
      pview.hidden=!pview.hidden; peek.setAttribute('aria-expanded',String(!pview.hidden));
      if(pview.hidden) return;
      pagePreview(ctx,pview,byPage(source.value)); stage(ctx,0);
    });
    peek.setAttribute('aria-expanded','false');
    let history=[];
    const form=formFor(ctx,host,()=>{
      const value=q.value.trim();
      if(!value) {status.textContent=t('Введи вопрос или выбери подсказку.','Enter a question or choose a suggestion.');return;}
      const answer=localAnswer(ctx,+source.value,value);
      history=[...history,{q:value,a:answer}].slice(-4);
      drawHistory();
      status.textContent=answer.source?t('Пример ответа по странице ','Sample answer from page ')+answer.source.p+'.':answer.text;
      stage(ctx,answer.source?2:1);
    });
    const q=textField(form,t('Твой вопрос','Your question'),questionFor(ctx,+source.value),180);
    const suggestions=actions(form);
    const prompt=button(ctx,suggestions,questionFor(ctx,+source.value),()=>{
      q.value=prompt.textContent; q.focus(); stage(ctx,1);
    });
    button(ctx,suggestions,t('Дай упражнение','Give me an exercise'),()=>{
      q.value=t('Дай упражнение по этой странице','Give me a practice question for this page'); q.focus(); stage(ctx,1);
    });
    const send=actions(form);
    button(ctx,send,t('Посмотреть пример ответа','Show sample answer'),null,'submit');
    const recap=out(host); recap.hidden=true;
    const clear=button(ctx,send,t('Очистить диалог','Clear conversation'),()=>{
      history=[]; drawHistory(); status.textContent=t('Диалог очищен.','Conversation cleared.'); stage(ctx,0); q.focus();
    });
    clear.disabled=true;
    const status=out(host,true);
    function drawHistory() {
      recap.hidden=!history.length; clear.disabled=!history.length;
      recap.replaceChildren();
      history.forEach(turn=>{
        const article=node('article');
        article.append(node('h4',turn.q));
        line(article,turn.a.text);
        if (turn.a.source) line(article,sampleName(ctx)+' · '+pageText(ctx,turn.a.source.p));
        recap.append(article);
      });
    }
    function sync() {
      const p=+source.value;
      prompt.textContent=questionFor(ctx,p);
      q.value=prompt.textContent;
      if(!pview.hidden) pagePreview(ctx,pview,byPage(p));
      stage(ctx,0);
    }
    event(ctx,source,'change',sync);
    if (context) event(ctx,context,'change',()=>{source.value=context.value; sync();});
  }
  registry.ai = (host,ctx)=> chat(host,ctx,false);
  registry.lessonCoach = (host,ctx)=> chat(host,ctx,true);

  registry.aiModels = (host,ctx) => {
    const t=(r,e)=>loc(ctx,r,e);
    caption(host,t('Проверь маршрут на образце. Этот сайт не загружает модели, не просит ключи и никуда не отправляет запросы.',
                   'Try model routing with a sample. This website does not load models, ask for keys, or send requests.'));
    const form=formFor(ctx,host,()=>{
      if (mode.value==='cloud' && !ok.checked) {
        result(details,t('Не отправлено','Not sent'),t('Для облачного маршрута в приложении сначала требуется согласие. Здесь можно лишь проверить пример.',
                 'The app requires consent before sending to a cloud provider. Here you can only test the sample flow.'));
        status.textContent=t('Отметь согласие для проверки примера.','Enable sample consent to check this route.');
        stage(ctx,1); return;
      }
      if (kind.value==='photo' && model.value!=='vision') {
        result(details,t('Для фото нужна модель Vision','Photos require a vision model'),
          t('Выбранная модель рассчитана только на текст. Выбери текстовый запрос или облачную Vision-модель.',
            'The selected model handles text only. Use a text request or select a cloud vision model.'));
        status.textContent=t('Маршрут требует модели Vision.','This route requires a vision model.'); stage(ctx,1); return;
      }
      if (mode.value==='local') {
        result(details,t('Локальный маршрут подходит','Local route matches'),
          t('В Lesson текст останется на устройстве, если есть совместимая модель и телефон. Это проверка примера, не загрузка модели.',
            'In Lesson, text stays on the device when a compatible model and phone are available. This is a routing example, not a loaded model.'));
      } else {
        result(details,t('Облачный маршрут подходит','Cloud route matches'),
          kind.value==='photo' ? t('Для фото выбрана Vision-модель. В приложении нужно подключение и свой провайдер. Отправки здесь нет.',
                                    'A vision model is selected for the photo. The app needs a provider and internet access. Nothing was sent.')
                               : t('Для текста профиль подходит. Для настоящего ответа в Lesson настрой совместимый провайдер и доступ.',
                                    'This profile can handle text. A real answer in Lesson still needs a compatible provider and access.'));
      }
      status.textContent=t('Проверка примера завершена. Данные не отправлялись.','Sample check complete. Nothing was sent.');
      stage(ctx,2);
    });
    const mode=select(form,t('Где отвечать','Where to answer'),[['local',t('На устройстве','On device')],['cloud',t('Облачный провайдер','Cloud provider')]]);
    const model=select(form,t('Профиль модели (пример)','Sample model profile'),[['device',t('Совместимая .task · текст','Compatible .task · text')]]);
    const kind=select(form,t('Тип запроса','Request type'),[['text',t('Текст','Text')],['photo',t('Фото задачи','Problem photo')]]);
    const consent=node('div');form.append(consent);
    const ok=checked(consent,t('Согласен проверить облачный маршрут без отправки данных','Check this cloud route without sending any data'));
    const act=actions(form);button(ctx,act,t('Проверить маршрут','Check route'),null,'submit');
    const details=out(host), status=out(host,true);
    const redact=()=>{details.replaceChildren();status.textContent='';stage(ctx,0);};
    function modeChanged() {
      const isCloud=mode.value==='cloud';
      consent.hidden=!isCloud; ok.checked=false;
      model.replaceChildren();
      const options=isCloud ? [['cloud-text',t('Облачная · текст','Cloud · text')],['vision',t('Облачная Vision · текст и фото','Cloud vision · text and image')]]
        : [['device',t('Совместимая .task · текст','Compatible .task · text')]];
      options.forEach(([v,k])=>{const o=node('option',k);o.value=v;model.append(o);});
      redact();
    }
    event(ctx,mode,'change',modeChanged);
    event(ctx,model,'change',redact);
    event(ctx,kind,'change',redact);
    event(ctx,ok,'change',redact);
    modeChanged();
  };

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
  registry.study = (host, ctx) => {
    const t=(r,e)=>loc(ctx,r,e);
    let pack=null, i=0, ci=0, pane='notes', revealed=false, checkedAnswer=false;
    caption(host,t('Собери пробный учебный набор: конспект, карточки и два упражнения. Здесь материалы заранее подготовлены, модель не нужна.',
                   'Assemble a sample study pack: notes, cards, and two exercises. The materials here are prewritten, so no model is needed.'));
    const parameters=formFor(ctx,host,()=>{
      pack=packs.find(x=>x.id===topic.value);
      i=0;ci=0;pane='notes';revealed=false;checkedAnswer=false;
      answer.value=''; feedback.textContent='';
      work.hidden=false; draw();
      status.textContent=t('Набор готов: ','Pack ready: ')+copy(ctx,pack.name)+'.';
      stage(ctx,1);
    });
    const topic=select(parameters,t('Тема на 15 минут','Topic for 15 minutes'),packs.map(p=>[p.id,copy(ctx,p.name)]));
    button(ctx,actions(parameters),t('Собрать учебный набор','Build study pack'),null,'submit');
    const status=out(host,true);
    const work=host.appendChild(node('section'));work.hidden=true;
    const switcher=actions(work);
    const choices=[['notes',t('Конспект','Notes')],['cards',t('Карточки','Cards')],['exercise',t('Практика','Practice')]];
    const tabs=choices.map(([k,n])=>button(ctx,switcher,n,()=>{pane=k;draw();stage(ctx,k==='exercise'?2:1);}));
    const summary=out(work);
    const card=work.appendChild(node('div'));
    const cardQuestion=node('h4'); const cardAnswer=node('p');
    card.append(cardQuestion,cardAnswer);
    const ca=actions(card);
    const show=button(ctx,ca,t('Показать ответ','Show answer'),()=>{revealed=!revealed;drawCard();});
    button(ctx,ca,t('Следующая карточка','Next card'),()=>{ci=(ci+1)%pack.cards.length;revealed=false;drawCard();});
    const answerForm=formFor(ctx,work,()=>{
      const attempt=decimal(answer.value);
      if (!Number.isFinite(attempt)) {feedback.textContent=t('Введи число без единицы измерения.','Enter a number without a unit.');return;}
      const e=pack.exercises[i];
      checkedAnswer=true;
      feedback.textContent=Math.abs(attempt-e.a)<epsilon ? t('Верно: ','Correct: ')+copy(ctx,[e.work,e.en])+'.'
        : t('Пока не так. Разбор: ','Not quite. Here is the calculation: ')+copy(ctx,[e.work,e.en])+'.';
      practiceNext.disabled=false;
      stage(ctx,2);
    });
    const exTitle=answerForm.appendChild(node('h4'));
    const answer=textField(answerForm,t('Числовой ответ','Numeric answer'),'');
    answer.inputMode='decimal';
    const aa=actions(answerForm);
    button(ctx,aa,t('Проверить ответ','Check answer'),null,'submit');
    const practiceNext=button(ctx,aa,t('Следующее упражнение','Next exercise'),()=>{
      checkedAnswer=false;i=(i+1)%pack.exercises.length;answer.value='';feedback.textContent='';drawExercise();answer.focus();
    });
    const feedback=out(answerForm,true);
    function drawCard() {
      const x=cards[pack.cards[ci]];
      cardQuestion.textContent=(ci+1)+' / '+pack.cards.length+' · '+copy(ctx,x.q);
      cardAnswer.hidden=!revealed;
      cardAnswer.textContent=copy(ctx,x.a);
      show.textContent=revealed ? t('Скрыть ответ','Hide answer') : t('Показать ответ','Show answer');
      show.setAttribute('aria-expanded',String(revealed));
    }
    function drawExercise() {
      exTitle.textContent=(i+1)+' / '+pack.exercises.length+' · '+copy(ctx,pack.exercises[i].q);
      practiceNext.disabled=!checkedAnswer;
    }
    function draw() {
      for(let j=0;j<tabs.length;j++)tabs[j].setAttribute('aria-pressed',String(choices[j][0]===pane));
      summary.hidden=pane!=='notes';card.hidden=pane!=='cards';answerForm.hidden=pane!=='exercise';
      const page=byPage(pack.p);
      if(pane==='notes') {
        pagePreview(ctx,summary,page);
        line(summary,t('5 мин теория · 10 мин практика','5 min notes · 10 min practice'));
      } else if(pane==='cards') drawCard();
      else drawExercise();
    }
  };

  registry.smartToday = (host, ctx) => {
    const t=(r,e)=>loc(ctx,r,e);
    caption(host,t('План собирается из пробных заданий и материалов, пока они помещаются в доступное время.',
                   'This plan uses sample assignments and material that fit the time available.'));
    const tasks=[
      {name:t('Геометрия · решить № 7 на стр. 42','Geometry · solve No. 7 on p. 42'), mins:10},
      {name:t('LessCards · повторить формулу площади','LessCards · review the area formula'), mins:5},
      {name:t('Учебник · прочитать про медианы на стр. 27','Textbook · read about medians on p. 27'), mins:5},
      {name:t('Практика · проверить площадь на двух примерах','Practice · check area with two examples'), mins:10}
    ];
    let chosen=[], mins=15, running=false, total=0;
    const form=formFor(ctx,host,()=>{
      mins=+limit.value; total=0; running=false;
      chosen=tasks.filter(x=>{if (total+x.mins>mins) return false; total+=x.mins; return true;});
      start.disabled=!chosen.length;
      start.hidden=false; rows.hidden=false; done=new Set(); makeList();
      end.disabled=true; end.hidden=true;
      status.textContent=t('Собран план на ','Plan built for ')+total+t(' мин. Резерв: ',' min. Unused time: ')+(mins-total)+t(' мин.',' min.');
      stage(ctx,0);
    });
    const minuteLabels=[5,10,15,20,25,30,35];
    const limit=select(form,t('Сколько времени есть','Time available'),minuteLabels.map(n=>[String(n),n+t(' мин',' min')]),'15');
    button(ctx,actions(form),t('Собрать план','Build plan'),null,'submit');
    const rows=out(host), status=out(host,true);
    rows.hidden=true;
    const wa=actions(host);
    const start=button(ctx,wa,t('Начать план','Start plan'),()=>{
      running=true;start.hidden=true;end.hidden=false; makeList();
      status.textContent=t('План начат. Отмечай задачи после выполнения.','Plan started. Check off each task when finished.');
      rows.querySelector('input')?.focus(); stage(ctx,1);
    });
    const end=button(ctx,wa,t('Посмотреть итоги','Show summary'),()=>{
      const completed=chosen.filter((_,i)=>done.has(i));
      const spent=completed.reduce((s,x)=>s+x.mins,0);
      status.textContent=t('Готово: ','Completed: ')+completed.length+' / '+chosen.length+t(' шагов · ',' steps · ')+spent+t(' из ',' of ')+total+t(' мин плана.',' planned min.');
      stage(ctx,2);
    });
    start.hidden=true;end.hidden=true;
    let done=new Set();
    let inputs=[];
    event(ctx,rows,'change',e=>{
      const k=inputs.indexOf(e.target);
      if(k<0 || !running) return;
      if(e.target.checked) done.add(k); else done.delete(k);
      end.disabled=!done.size;
      status.textContent=t('Отмечено: ','Checked off: ')+done.size+' / '+chosen.length+'.';
    });
    function makeList() {
      rows.replaceChildren(node('strong',t('Шаги подготовки','Study steps')));
      inputs=[];
      const list=node('ol');
      chosen.forEach((x,i)=>{
        const li=node('li');
        const title=x.name+' · '+x.mins+t(' мин',' min');
        if (running) inputs.push(checked(li,title,done.has(i)));else li.textContent=title;
        list.append(li);
      });
      rows.append(list);
    }
  };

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
  registry.examPrep = (host,ctx) => {
    const t=(r,e)=>loc(ctx,r,e);
    caption(host,t('Три задачи. После проверки увидишь балл и можешь потренировать тему, в которой ошибся.',
                   'Three questions. Check your score and practice a topic you got wrong.'));
    let weak=[];
    const f=formFor(ctx,host,()=>{
      const values=inputs.map(x=>decimal(x.value));
      if(values.some(x=>!Number.isFinite(x))) {status.textContent=t('Заполни все три ответа числами.','Enter a number for each of the three answers.');return;}
      weak=exam.filter((x,i)=>Math.abs(x.a-values[i])>=epsilon);
      const n=exam.length-weak.length;
      score.hidden=false;
      score.replaceChildren(node('strong',t('Результат: ','Score: ')+n+' / '+exam.length));
      const list=node('ol');
      exam.forEach((x,i)=>list.append(node('li',(Math.abs(x.a-values[i])<epsilon?t('Верно. ','Correct. '):t('Ошибка. ','Not correct. '))+copy(ctx,x.why))));
      score.append(list);
      retryButton.hidden=!weak.length;
      retry.hidden=true; msg.textContent=''; tried.value='';
      status.textContent=t('Проверено: ','Checked: ')+n+' / '+exam.length+'.';
      stage(ctx,1);
    });
    const inputs=exam.map((x,i)=>{
      const a=textField(f,(i+1)+'. '+copy(ctx,x.q),''); a.inputMode='decimal'; return a;
    });
    const act=actions(f);
    button(ctx,act,t('Проверить тест','Check quiz'),null,'submit');
    button(ctx,act,t('Начать заново','Start over'),()=>{
      inputs.forEach(x=>x.value=''); score.hidden=true; retry.hidden=true; retryButton.hidden=true; weak=[]; weakI=0;
      status.textContent=t('Ответы сброшены.','Answers reset.'); inputs[0].focus(); stage(ctx,0);
    });
    const status=out(host,true), score=out(host);score.hidden=true;
    let weakI=0, drill=null;
    const extra=actions(host);
    const retryButton=button(ctx,extra,t('Потренировать слабую тему','Practice a missed topic'),()=>{
      if(!weak.length) return;
      drill=weak[weakI%weak.length].retry; weakI++; retry.hidden=false;
      tried.value=''; msg.textContent='';
      retryPrompt.textContent=copy(ctx,drill[0]); tried.focus(); stage(ctx,2);
    });
    retryButton.hidden=true;
    const retry=formFor(ctx,host,()=>{
      if(!drill) return;
      const x=decimal(tried.value);
      if(!Number.isFinite(x)){msg.textContent=t('Введи число.','Enter a number.');return;}
      msg.textContent=(Math.abs(x-drill[1])<epsilon?t('Верно. ','Correct. '):t('Пока не так. ','Not quite. '))+copy(ctx,drill[2]);
      stage(ctx,2);
    });
    retry.hidden=true;
    const retryPrompt=retry.appendChild(node('h4'));
    const tried=textField(retry,t('Ответ на тренировку','Practice answer'),''); tried.inputMode='decimal';
    button(ctx,actions(retry),t('Проверить упражнение','Check practice answer'),null,'submit');
    const msg=out(retry,true);
  };

  window.LessonTryStudy = Object.freeze(registry);
})();

