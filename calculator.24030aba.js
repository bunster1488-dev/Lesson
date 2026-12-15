/* LessCalc: a small, offline, four-operation calculator for the Lesson gallery. */
(() => {
  'use strict';
  const limit = 120;
  const sample = '(8+4)*3';
  const english = /^en(?:-|$)/i.test(document.documentElement.lang);
  const labels = english ? {
    name:'LessCalc calculator', own:'Enter an expression',
    incomplete:'Finish the expression', long:'Expression is too long', zero:'Cannot divide by zero',
    closeMissing:'Close the parenthesis', checkBrackets:'Check the parentheses', check:'Check the expression',
    numberFirst:'Enter a number first',
    clear:'Clear', open:'Open parenthesis', close:'Close parenthesis', remove:'Delete last character',
    divide:'Divide', multiply:'Multiply', minus:'Minus', decimal:'Decimal point', equals:'Equals', plus:'Plus'
  } : {
    name:'Калькулятор LessCalc', own:'Введи свой пример',
    incomplete:'Заверши пример', long:'Слишком длинный пример', zero:'На ноль делить нельзя',
    closeMissing:'Закрой скобку', checkBrackets:'Проверь скобки', check:'Проверь пример',
    numberFirst:'Сначала введи число',
    clear:'Сбросить', open:'Открыть скобку', close:'Закрыть скобку', remove:'Удалить последний символ',
    divide:'Разделить', multiply:'Умножить', minus:'Минус', decimal:'Запятая', equals:'Равно', plus:'Плюс'
  };
  const symbols = {'*':'×', '/':'÷', '-':'−', '.':english ? '.' : ','};
  const pretty = text => text.replace(/[*\/.-]/g, c => symbols[c]);
  const error = message => { throw new Error(message); };
  const incomplete = labels.incomplete;
  const tooLong = labels.long;

  // Exact fractions keep 0.1 + 0.2 and chained 1 ÷ 3 × 3 free of float drift.
  function ratio(n, d = 1n) {
    if (!d) error(labels.zero);
    if (d < 0n) { n = -n; d = -d; }
    let a = n < 0n ? -n : n, b = d;
    while (b) [a,b] = [b,a%b];
    n /= a; d /= a;
    if (n.toString().length + d.toString().length > limit * 2) error(tooLong);
    return {n,d};
  }
  function calculate(text, saved) {
    if (text.length > limit) error(tooLong);
    let pos = 0;
    function factor() {
      let negative = false;
      while (text[pos] === '+' || text[pos] === '-') {
        if (text[pos++] === '-') negative = !negative;
      }
      let value;
      if (text[pos] === '(') {
        ++pos;
        value = sum();
        if (text[pos++] !== ')') error(labels.closeMissing);
      } else if (text[pos] === '@' && saved) {
        ++pos;
        value = saved;
      } else {
        const num = /^(?:\d+(?:\.\d*)?|\.\d+)/.exec(text.slice(pos))?.[0];
        if (!num) error(incomplete);
        pos += num.length;
        const fraction = num.split('.')[1] || '';
        value = ratio(BigInt(num.replace('.', '')), 10n ** BigInt(fraction.length));
      }
      return negative ? ratio(-value.n, value.d) : value;
    }
    function product() {
      let left = factor();
      while (text[pos] === '*' || text[pos] === '/') {
        const operation = text[pos++], right = factor();
        left = operation === '*'
          ? ratio(left.n * right.n, left.d * right.d)
          : ratio(left.n * right.d, left.d * right.n);
      }
      return left;
    }
    function sum() {
      let left = product();
      while (text[pos] === '+' || text[pos] === '-') {
        const sign = text[pos++] === '+' ? 1n : -1n;
        const right = product();
        left = ratio(left.n * right.d + sign * right.n * left.d, left.d * right.d);
      }
      return left;
    }
    const result = sum();
    if (pos !== text.length) error(text[pos] === ')' ? labels.checkBrackets : labels.check);
    return result;
  }
  function decimal({n,d}) {
    const sign = n < 0n ? '-' : '';
    if (n < 0n) n = -n;
    if (n % d === 0n) return {text: sign + n/d, rounded:false};
    // Keep 14 meaningful decimal places even for a very small non-zero result.
    let places = 14;
    if (n < d) places += Math.max(0, d.toString().length - n.toString().length - 1);
    const scaled = n * 10n ** BigInt(places);
    const digits = ((scaled + d/2n) / d).toString().padStart(places+1, '0');
    const text = (digits.slice(0,-places) + '.' + digits.slice(-places)).replace(/0+$/, '').replace(/\.$/, '');
    return {text:sign + text, rounded:scaled % d !== 0n};
  }

  const keys = [
    ['C',labels.clear],['(',labels.open],[')',labels.close],['Backspace',labels.remove],
    ['7'],['8'],['9'],['/',labels.divide],['4'],['5'],['6'],['*',labels.multiply],
    ['1'],['2'],['3'],['-',labels.minus],['0'],['.',labels.decimal],['=',labels.equals],['+',labels.plus]
  ];
  const operators = '+-*/';
  const aliases = {',':'.','×':'*','÷':'/','−':'-',x:'*',X:'*','х':'*','Х':'*',Enter:'=',Delete:'C',c:'C','с':'C','С':'C'};
  const backIcon = '<svg aria-hidden="true" width="26" height="22" viewBox="0 0 26 22" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M9 3h13a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H9l-7-8Z"/><path d="m12 8 6 6m-6 0 6-6"/></svg>';
  let active;
  function unmount() {
    if (!active) return;
    active.controller.abort();
    active.cancelFeedback();
    active.root.remove();
    active = null;
  }
  function mount(host) {
    if (!host) return;
    if (active?.root.parentNode === host) return active.root;
    unmount();
    const root = document.createElement('div');
    root.className = 'lesscalc';
    root.tabIndex = -1;
    root.setAttribute('role', 'group');
    root.setAttribute('aria-label', labels.name);
    root.innerHTML = '<div class="lc-shell"><div class="lc-screen" role="status" aria-live="polite" aria-atomic="true"><div data-calc-caption></div><div data-calc-display></div><i class="lc-signal" aria-hidden="true"></i></div><div class="lc-pad"></div></div>';
    const display = root.querySelector('[data-calc-display]');
    const caption = root.querySelector('[data-calc-caption]');
    const keypad = root.querySelector('.lc-pad');
    const signal = root.querySelector('.lc-signal');
    const buttons = new Map();
    const motion = matchMedia('(prefers-reduced-motion:no-preference)');
    const effects = new Map();
    let revealFrame = 0;
    const controller = new AbortController(), options = {signal:controller.signal};
    function cancelFeedback() {
      for (const item of effects.values()) item.cancel();
      effects.clear();
    }
    motion.addEventListener('change', () => { if (!motion.matches) cancelFeedback(); }, options);
    function effect(group, el, frames, duration, easing = 'cubic-bezier(.22,.8,.25,1)') {
      if (!motion.matches || !el.animate) return;
      effects.get(group)?.cancel();
      const current = el.animate(frames, {duration,easing});
      effects.set(group,current);
      current.onfinish = () => { if (effects.get(group)===current) effects.delete(group); };
    }
    function keyFeedback(key) {
      const cap = buttons.get(key)?.firstElementChild;
      if (!cap) return;
      effect('key',cap,[
        {transform:'translateY(2.5px) scale(.966)'},
        {transform:'translateY(-.6px) scale(1.012)',offset:.69},
        {transform:'none'}
      ],145);
    }
    function announceFeedback(kind, tail) {
      effects.get('signal')?.cancel();
      effects.delete('signal');
      effects.get('number')?.cancel();
      effects.delete('number');
      effects.get('message')?.cancel();
      effects.delete('message');
      if (kind==='error') {
        effect('message',caption,[{transform:'none'},{transform:'translateX(3px)',offset:.22},{transform:'translateX(0)',offset:.48},{transform:'translateX(2px)',offset:.67},{transform:'none'}],255);
        effect('signal',signal,[{opacity:.86,transform:'scaleX(1)'},{opacity:0,transform:'scaleX(1)'}],410);
      } else if (kind==='result') {
        // Keep the animated box inside the display's clipped scrollport.
        effect('number',tail,[{opacity:.62,transform:'translateY(.072em) scale(.85)'},{opacity:1,transform:'none'}],230);
        effect('signal',signal,[{opacity:.89,transform:'scaleX(.055)'},{opacity:.93,transform:'scaleX(1)',offset:.56},{opacity:0,transform:'scaleX(1)'}],475);
      } else if (tail) {
        effect('number',tail,[{opacity:.58,transform:'translateY(.033em) scale(.925)'},{opacity:1,transform:'none'}],151);
      }
    }
    let input = sample, example = true, done = false, answer = null, memory = null, fault = '';
    const visible = () => pretty(input.replace('@', memory ? decimal(memory).text : ''));
    function draw(feedback) {
      const previous = visible(), result = done && decimal(answer);
      const phrase = fault || (example ? labels.own : done ? previous + (result.rounded ? ' ≈' : ' =') : 'LessCalc');
      const value = done ? pretty(result.text) : previous || '0';
      const old = display.textContent;
      if (caption.textContent!==phrase) caption.textContent=phrase;
      let tail;
      const kind = !feedback ? '' : fault ? 'error' : done ? 'result' : 'edit';
      if (value!==old || kind==='result') {
        if (motion.matches && (kind==='edit' || kind==='result')) {
          // Only the freshly typed tail of an expression moves; existing digits stay put.
          const end = kind==='edit' && old && value.length>old.length && value.startsWith(old) ? old.length : 0;
          tail=document.createElement('span');
          tail.className='lc-digits';
          tail.textContent=value.slice(end);
          display.replaceChildren(value.slice(0,end),tail);
        } else display.textContent=value;
      }
      root.toggleAttribute('data-calc-error', !!fault);
      root.toggleAttribute('data-calc-result', done);
      display.dataset.size = display.textContent.length > 11 ? 's' : display.textContent.length > 7 ? 'm' : 'l';
      caption.title = phrase;
      display.title = value;
      // For long expressions, reveal the right edge once per frame without
      // reading layout dimensions or forcing an intermediate geometry query.
      if ((phrase.length > 16 || value.length > 11) && !revealFrame) {
        revealFrame = requestAnimationFrame(() => {
          revealFrame = 0;
          if (caption.textContent.length > 16) caption.scrollLeft = 8192;
          if (display.textContent.length > 11) display.scrollLeft = 8192;
        });
      }
      if (kind && (tail || kind==='error')) announceFeedback(kind,tail);
    }
    function press(key) {
      keyFeedback(key);
      if (fault === tooLong && key !== 'C' && key !== 'Backspace') return;
      const failed = !!fault;
      fault = '';
      if (key === 'C') {
        input = ''; memory = null; done = false; example = false;
      } else if (key === '=') {
        if (done) return;
        try {
          answer = calculate(input || '0', memory);
          if (!input) input = '0';
          done = true;
          example = false;
        } catch (e) { fault = e.message; }
      } else if (key === 'Backspace') {
        if (done) { done = false; } // Restore the expression before editing.
        else input = input.slice(0,-1);
        example = false;
      } else {
        if ((example || failed || done) && (/^[0-9.(]$/.test(key) || ((failed || example) && key === '-'))) {
          input = ''; memory = null;
        } else if (done) {
          memory = answer;
          input = '@';
        }
        done = false;
        example = false;
        // Deleting an operator after an answer makes that answer editable again.
        if (input === '@' && /^[0-9.]$/.test(key)) {
          input = decimal(memory).text;
          memory = null;
        }
        let next = input;
        if (key === '.') {
          if (/(\d*\.\d*)$/.test(input)) return;
          if (input.endsWith(')')) next += '*';
          if (!/\d$/.test(next)) next += '0';
        } else if (key === '(') {
          if (/[\d.)@]$/.test(input)) next += '*';
        } else if (key === ')') {
          if (!/[\d.)@]$/.test(input) || input.split('(').length <= input.split(')').length) {
            fault = labels.checkBrackets; draw(true); return;
          }
        } else if (operators.includes(key)) {
          if (!input || input.endsWith('(')) {
            if (key !== '-' && key !== '+') { fault = labels.numberFirst; draw(true); return; }
          } else if (/[+*\/-]$/.test(input) && key !== '-') {
            next = input.replace(/[+*\/-]+$/, '');
            if (!next || next.endsWith('(')) { fault = labels.numberFirst; draw(true); return; }
          }
        } else if (input.endsWith(')')) next += '*';
        if (next.length + key.length > limit) fault = tooLong;
        else input = next + key;
      }
      draw(true);
    }
    for (const [key, label] of keys) {
      const button = document.createElement('button');
      button.type = 'button';
      button.dataset.calcKey = key;
      button.className = 'lc-key' + (key === '=' ? ' lc-equal' : operators.includes(key) ? ' lc-op' : keys.slice(0,4).some(([k])=>k===key) ? ' lc-fn' : '');
      button.setAttribute('aria-label',label || pretty(key));
      const cap = document.createElement('span');
      cap.className = 'lc-cap';
      cap.setAttribute('aria-hidden','true');
      if (key === 'Backspace') cap.innerHTML = backIcon;
      else cap.textContent = pretty(key);
      button.append(cap);
      button.addEventListener('click', event => {
        // Enter after a pointer tap means equals. Keyboard navigation via Tab
        // keeps focus on the individual button, so Enter can still activate it.
        if (event.detail) root.focus({preventScroll:true});
        press(key);
      }, options);
      buttons.set(key,button);
      keypad.append(button);
    }
    root.addEventListener('keydown', event => {
      if (event.ctrlKey || event.metaKey || event.altKey || event.isComposing) return;
      if (event.key === 'Enter' && event.target.closest('button') && event.target.matches(':focus-visible')) return;
      const key = Object.hasOwn(aliases,event.key) ? aliases[event.key] : event.key;
      if (!buttons.has(key)) return;
      event.preventDefault();
      event.stopPropagation();
      if (event.repeat && key !== 'Backspace') return;
      root.focus({preventScroll:true});
      press(key);
    }, options);
    root.addEventListener('paste', event => {
      // Parse only text explicitly pasted here. Never request clipboard access.
      const raw = event.clipboardData?.getData('text/plain');
      if (!raw) return;
      event.preventDefault();
      const value = raw.slice(0,limit * 4).replace(/\s/g,'').replace(/[,×÷−xXхХ]/g, ch => aliases[ch]).replace(/=$/,'');
      if (raw.length > limit * 4 || value.length > limit) fault = tooLong;
      else if (!/^[0-9.()+*\/-]+$/.test(value)) fault = labels.check;
      else {input = value; fault = ''; memory = null; example = done = false;}
      draw(true);
    }, options);
    host.append(root);
    active = {root,controller,cancelFeedback:() => { cancelAnimationFrame(revealFrame); cancelFeedback(); }};
    draw();
    root.focus({preventScroll:true});
    return root;
  }
  window.LessonCalculator = Object.freeze({mount, unmount});
})();
