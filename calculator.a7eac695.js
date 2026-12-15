/* LessCalc: a small, offline, four-operation calculator for the Lesson gallery. */
(() => {
  'use strict';
  const limit = 120;
  const sample = '(8+4)*3';
  const symbols = {'*':'×', '/':'÷', '-':'−', '.':','};
  const pretty = text => text.replace(/[*\/.-]/g, c => symbols[c]);
  const error = message => { throw new Error(message); };
  const incomplete = 'Заверши пример';
  const tooLong = 'Слишком длинный пример';

  // Exact fractions keep 0.1 + 0.2 and chained 1 ÷ 3 × 3 free of float drift.
  function ratio(n, d = 1n) {
    if (!d) error('На ноль делить нельзя');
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
        if (text[pos++] !== ')') error('Закрой скобку');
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
    if (pos !== text.length) error(text[pos] === ')' ? 'Проверь скобки' : 'Проверь пример');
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
    ['C','Сбросить'],['(','Открыть скобку'],[')','Закрыть скобку'],['Backspace','Удалить последний символ'],
    ['7'],['8'],['9'],['/','Разделить'],['4'],['5'],['6'],['*','Умножить'],
    ['1'],['2'],['3'],['-','Минус'],['0'],['.','Запятая'],['=','Равно'],['+','Плюс']
  ];
  const operators = '+-*/';
  const aliases = {',':'.','×':'*','÷':'/','−':'-',x:'*',X:'*','х':'*','Х':'*',Enter:'=',Delete:'C',c:'C','с':'C','С':'C'};
  const backIcon = '<svg aria-hidden="true" width="26" height="22" viewBox="0 0 26 22" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M9 3h13a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H9l-7-8Z"/><path d="m12 8 6 6m-6 0 6-6"/></svg>';
  let active;
  function unmount() {
    if (!active) return;
    active.controller.abort();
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
    root.setAttribute('aria-label', 'Калькулятор LessCalc');
    root.innerHTML = '<div class="lc-shell"><div class="lc-screen" role="status" aria-live="polite" aria-atomic="true"><div data-calc-caption></div><div data-calc-display></div></div><div class="lc-pad"></div></div>';
    const display = root.querySelector('[data-calc-display]');
    const caption = root.querySelector('[data-calc-caption]');
    const keypad = root.querySelector('.lc-pad');
    const buttons = new Map();
    let input = sample, example = true, done = false, answer = null, memory = null, fault = '';
    const visible = () => pretty(input.replace('@', memory ? decimal(memory).text : ''));
    function draw() {
      const previous = visible();
      const result = done && decimal(answer);
      caption.textContent = fault || (example ? 'Введи свой пример' : done ? previous + (result.rounded ? ' ≈' : ' =') : 'LessCalc');
      display.textContent = done ? pretty(result.text) : previous || '0';
      root.toggleAttribute('data-calc-error', !!fault);
      root.toggleAttribute('data-calc-result', done);
      display.dataset.size = display.textContent.length > 11 ? 's' : display.textContent.length > 7 ? 'm' : 'l';
      for (const line of [caption,display]) {
        line.scrollLeft = line.scrollWidth;
        line.title = line.textContent;
      }
    }
    function press(key) {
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
            fault = 'Проверь скобки'; draw(); return;
          }
        } else if (operators.includes(key)) {
          if (!input || input.endsWith('(')) {
            if (key !== '-' && key !== '+') { fault = 'Сначала введи число'; draw(); return; }
          } else if (/[+*\/-]$/.test(input) && key !== '-') {
            next = input.replace(/[+*\/-]+$/, '');
            if (!next || next.endsWith('(')) { fault = 'Сначала введи число'; draw(); return; }
          }
        } else if (input.endsWith(')')) next += '*';
        if (next.length + key.length > limit) fault = tooLong;
        else input = next + key;
      }
      draw();
    }
    const controller = new AbortController(), options = {signal:controller.signal};
    for (const [key, label] of keys) {
      const button = document.createElement('button');
      button.type = 'button';
      button.dataset.calcKey = key;
      button.className = 'lc-key' + (key === '=' ? ' lc-equal' : operators.includes(key) ? ' lc-op' : keys.slice(0,4).some(([k])=>k===key) ? ' lc-fn' : '');
      if (label) button.setAttribute('aria-label', label);
      if (key === 'Backspace') button.innerHTML = backIcon;
      else button.textContent = pretty(key);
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
      const button = buttons.get(key);
      if (!matchMedia('(prefers-reduced-motion:reduce)').matches && button.animate) {
        button.animate([{transform:'translateY(2px) scale(.95)'},{transform:'none'}],{duration:165,easing:'ease-out'});
      }
    }, options);
    root.addEventListener('paste', event => {
      // Parse only text explicitly pasted here. Never request clipboard access.
      const raw = event.clipboardData?.getData('text/plain');
      if (!raw) return;
      event.preventDefault();
      const value = raw.slice(0,limit * 4).replace(/\s/g,'').replace(/[,×÷−xXхХ]/g, ch => aliases[ch]).replace(/=$/,'');
      if (raw.length > limit * 4 || value.length > limit) fault = tooLong;
      else if (!/^[0-9.()+*\/-]+$/.test(value)) fault = 'Проверь пример';
      else {input = value; fault = ''; memory = null; example = done = false;}
      draw();
    }, options);
    host.append(root);
    active = {root,controller};
    draw();
    root.focus({preventScroll:true});
    return root;
  }
  window.LessonCalculator = Object.freeze({mount, unmount});
})();
