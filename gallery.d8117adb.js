/* Lesson 3D geometry illustration. Original local browser demo; not an AI response. */
(() => {
  'use strict';

  const PI = Math.PI;
  const TAU = 2 * PI;
  const START = { yaw: -0.42, pitch: 0.32 };
  const RADIUS = 65;
  const BASE_Y = 60;
  const APEX_Y = -80;
  const COUNT = 40;
  const mesh = Array.from({ length: COUNT }, (_, i) => {
    const a = TAU * i / COUNT;
    return [RADIUS * Math.cos(a), BASE_Y, RADIUS * Math.sin(a)];
  });
  const apex = [0, APEX_Y, 0];
  const center = [0, BASE_Y, 0];
  const section = mesh.map(([x, , z]) => [x / 2, (BASE_Y + APEX_Y) / 2, z / 2]);
  const polyLight = [-0.42, -0.55, 0.72];
  const limited = (x, min, max) => Math.min(max, Math.max(min, x));
  const fmt = n => n.toFixed(1);
  const xy = ([x, y]) => fmt(x) + ',' + fmt(y);
  const pts = vertices => vertices.map(xy).join(' ');
  const meanDepth = vertices => vertices.reduce((sum, p) => sum + p[2], 0) / vertices.length;

  function project(yaw, pitch) {
    const cy = Math.cos(yaw), sy = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch);
    const rotate = ([x, y, z]) => {
      const x1 = x * cy + z * sy;
      const z1 = z * cy - x * sy;
      return [x1, y * cp + z1 * sp, z1 * cp - y * sp];
    };
    const point = p => {
      const [x, y, z] = rotate(p);
      const scale = 410 / (410 - z);
      return [150 + x * scale, 158 + y * scale, z];
    };
    return { rotate, point };
  }

  function normal(a) {
    const rise = BASE_Y - APEX_Y;
    return [Math.cos(a) * rise, -RADIUS, Math.sin(a) * rise];
  }
  function shade(n, rotate) {
    const [x, y, z] = rotate(n);
    const f = Math.max(0, (x * polyLight[0] + y * polyLight[1] + z * polyLight[2]) / Math.hypot(x, y, z));
    const rgb = [36 + 133 * f, 55 + 151 * f, 33 + 104 * f].map(Math.round);
    return 'rgb(' + rgb.join(',') + ')';
  }
  const poly = (v,c,attr='') => '<polygon points="' + pts(v) + '" fill="' + c + '" ' + attr + '/>';
  const stroke = (a,b,c,dash='') => '<path d="M' + xy(a) + 'L' + xy(b) + '" fill="none" stroke="' + c + '" stroke-width="1.5" stroke-linecap="round"' + (dash ? ' stroke-dasharray="' + dash + '"' : '') + '/>';
  const dot = p => '<circle cx="' + fmt(p[0]) + '" cy="' + fmt(p[1]) + '" r="2.5" fill="#d7ffb0"/>';
  const tag = (p,s) => '<text x="' + fmt(p[0]) + '" y="' + fmt(p[1]) + '" fill="#eeffd7" stroke="#1a2414" stroke-width="3" stroke-linejoin="round" paint-order="stroke" font-size="13" font-weight="750">' + s + '</text>';
  const adds = (p,q,dx,dy) => [(p[0]+q[0])/2+dx, (p[1]+q[1])/2+dy];

  function stage(step, yaw, pitch) {
    const view = project(yaw, pitch);
    const ring = mesh.map(view.point);
    const tip = view.point(apex);
    const middle = view.point(center);
    const outline = poly(ring,'none','stroke="#e4fac9" stroke-opacity=".50" stroke-width="1.3"');
    const triangles = ring.map((a, i) => {
      const b = ring[(i + 1) % COUNT];
      const path = [a, b, tip];
      const color = shade(normal((i + .5) * TAU / COUNT), view.rotate);
      return [meanDepth(path), poly(path, color, 'stroke="' + color + '" stroke-width="1.1" opacity="' + (step === 1 ? '.8' : '1') + '"')];
    });
    triangles.push([meanDepth(ring), poly(ring, '#385538')]);
    triangles.sort((a,b) => a[0] - b[0]);
    const material = triangles.map(([, svg]) => svg).join('');
    const azimuth = TAU * 6 / COUNT;
    const marked = ring[6];
    const front = view.rotate(normal(azimuth))[2] > 0;
    const wire = front ? stroke(tip, marked, '#ddfba9') : stroke(tip, marked, '#c2dfa3', '3 5');
    const measure = step === 1 ? (() => {
      const plane = section.map(view.point);
      return poly(plane, '#d1faa2', 'fill-opacity=".45" stroke="#e8ffc9" stroke-width="1.8" stroke-dasharray="4 3"') +
        stroke(tip, middle, '#edffd9', '4 5') + stroke(middle, marked, '#efffda') +
        dot(tip) + dot(middle) + dot(marked) + tag(adds(tip,middle,8,-4),'h') + tag(adds(middle,marked,-1,15),'r');
    })() : '';
    const footer = step === 2
      ? '<text x="150" y="295" fill="#bced8f" text-anchor="middle" font-size="21" font-weight="750">18π см³</text><text x="150" y="316" fill="#b5c6a8" text-anchor="middle" font-size="12">V = πr²h / 3</text>'
      : '<text x="150" y="305" fill="#b5c6a8" text-anchor="middle" font-size="12" letter-spacing="1.7">' + (step === 1 ? 'r = 3 см · h = 6 см' : 'КОНУС · 3D') + '</text>';
    return '<ellipse cx="150" cy="249" rx="92" ry="14" fill="#09140a" opacity=".53"/>' +
      material + outline + wire + measure + footer;
  }

  const copies = new WeakMap();
  const groups = new WeakMap();
  const slides = [0,1,2].map(n => stage(n, START.yaw, START.pitch));
  function render(n) {
    const step = [0,1,2].includes(n) ? n : 0;
    return '<g data-lgm-model="' + String(step) + '">' + slides[step] + '</g>';
  }

  function mount(svg, controls = null) {
    if (!svg) return null;
    const model = svg.querySelector('[data-lgm-model]');
    if (!model) return null;
    if (groups.has(model)) return groups.get(model);
    const step = Number(model.getAttribute('data-lgm-model'));
    const wrapper = svg.closest('[data-lgm-view]') || svg.closest('[data-art]') || svg;
    const previous = copies.get(wrapper) || START;
    let yaw = previous.yaw, pitch = previous.pitch, frame = 0, pointer = null, suppressClick = false;

    const draw = () => {
      frame = 0;
      model.innerHTML = stage(step, yaw, pitch);
      model.dataset.yaw = fmt(yaw * 180 / PI);
      model.dataset.pitch = fmt(pitch * 180 / PI);
      copies.set(wrapper, {yaw, pitch});
    };
    const update = (dyaw, dpitch) => {
      yaw = ((yaw + dyaw) % TAU + TAU) % TAU;
      if (yaw > PI) yaw -= TAU;
      pitch = limited(pitch + dpitch, -1.06, 1.06);
      if (!frame) frame = requestAnimationFrame(draw);
    };
    const turn = (command) => {
      const amount = PI / 12;
      if (command === 'left') update(-amount, 0);
      else if (command === 'right') update(amount, 0);
      else if (command === 'up') update(0, -amount);
      else if (command === 'down') update(0, amount);
      else if (command === 'reset') { yaw = START.yaw; pitch = START.pitch; update(0,0); }
      else return false;
      return true;
    };

    svg.style.touchAction = 'pan-y pinch-zoom';
    svg.addEventListener('pointerdown', event => {
      if (!event.isPrimary || event.button !== 0) return;
      pointer = { id: event.pointerId, x: event.clientX, y: event.clientY, startX: event.clientX, startY: event.clientY, active: false };
      suppressClick = false;
      event.stopPropagation();
    }, { passive: true });
    svg.addEventListener('pointermove', event => {
      if (!pointer || pointer.id !== event.pointerId) return;
      const dx = event.clientX - pointer.x, dy = event.clientY - pointer.y;
      if (!pointer.active) {
        const allX = event.clientX - pointer.startX, allY = event.clientY - pointer.startY;
        const distance = Math.hypot(allX, allY);
        if (distance < 5 || (event.pointerType === 'touch' && Math.abs(allX) < Math.abs(allY))) return;
        pointer.active = true;
        suppressClick = true;
        svg.setPointerCapture?.(event.pointerId);
        svg.dataset.lgmDragging = '';
      }
      pointer.x = event.clientX;
      pointer.y = event.clientY;
      update(dx * .014, dy * .012);
      event.stopPropagation();
    }, { passive: true });
    const release = event => {
      if (!pointer || event.pointerId !== pointer.id) return;
      pointer = null;
      delete svg.dataset.lgmDragging;
      if (suppressClick) event.stopPropagation();
    };
    svg.addEventListener('pointerup', release, { passive: true });
    svg.addEventListener('pointercancel', release, { passive: true });
    svg.addEventListener('lostpointercapture', release, { passive: true });
    svg.addEventListener('click', event => {
      if (suppressClick && event.detail) {
        suppressClick = false;
        event.preventDefault();
        event.stopPropagation();
      }
    });
    if (controls) {
      controls.querySelectorAll('button[data-lgm-turn]').forEach(button => {
        button.onclick = () => {
          turn(button.dataset.lgmTurn);
          const status = controls.querySelector('[data-lgm-status]');
          if (status) status.textContent = 'Поворот ' + Math.round(yaw * 180 / PI) + '°, наклон ' + Math.round(pitch * 180 / PI) + '°.';
        };
      });
    }
    if (previous !== START) draw();

    const api = {turn};
    groups.set(model, api);
    return api;
  }

  window.LessonGalleryGeometry = Object.freeze({render, mount});
})();

/* Lesson — self-contained, illustrated walkthroughs. No account, camera or model required. */
(() => {
  'use strict';
  const gallery = document.querySelector('[data-gallery]');
  if (!gallery) return;
  const examples = [
    {"id":"calc","label":"LessCalc","eyebrow":"Калькулятор","title":"Откуда взялось 36?","description":"Введи пример или сфотографируй задачу. Проверь формулу и разбери решение по шагам.","route":"Меню → Калькулятор → Решить задачу","visual":"calc","steps":[{"button":"Пример","title":"(8 + 4) × 3","subtitle":"С чего начнёшь?","rows":[{"key":"Сложение","value":"8 + 4","status":"green"},{"key":"Умножение","value":"× 3","status":"muted"}],"badge":"LessCalc"},{"button":"Скобки","title":"12 × 3","subtitle":"Сначала сложи числа в скобках.","rows":[{"key":"Шаг 1","value":"8 + 4 = 12","status":"green"},{"key":"Шаг 2","value":"12 × 3"}],"badge":"1 / 2"},{"button":"Ответ","title":"36","subtitle":"Теперь умножь сумму на три.","rows":[{"key":"Сумма","value":"12"},{"key":"Ответ","value":"12 × 3 = 36","status":"green"}],"badge":"2 / 2"}],"section":"study"},
    {"id":"graph","label":"Графики","eyebrow":"LessCalc · функции","title":"Вот как выглядит парабола","description":"Введи функцию. Приблизь участок графика, чтобы рассмотреть, где он пересекает ось.","route":"Меню → Калькулятор → Решить задачу","visual":"graph","section":"study","steps":[{"button":"Ввод","title":"y = x² − 4","subtitle":"Построй график функции.","rows":[{"key":"Функция","value":"x² − 4","status":"green"},{"key":"Вид","value":"Квадратичная"}],"badge":"LessCalc"},{"button":"Построить","title":"Парабола","subtitle":"Рассмотри линию на координатной сетке.","rows":[{"key":"Вершина","value":"(0; −4)","status":"green"},{"key":"Ветви","value":"Вверх"}],"badge":"График"},{"button":"Приблизить","title":"Два пересечения","subtitle":"На оси x значение y равно нулю.","rows":[{"key":"Слева","value":"x = −2","status":"green"},{"key":"Справа","value":"x = 2","status":"green"}],"badge":"Масштаб"}]},
    {"id":"photomath","label":"Фото задачи","eyebrow":"LessCalc · распознавание","title":"Не переписывай уравнение","description":"Сними задачу, проверь, что распозналось, и открой разбор. Распознавание зависит от качества снимка.","route":"Меню → Калькулятор → Решить задачу → Фото","visual":"photomath","section":"study","steps":[{"button":"Фото","title":"3x + 6 = 18","subtitle":"Возьми в кадр одну строку из тетради.","rows":[{"key":"Поля","value":"Уравнение целиком"},{"key":"Кадр","value":"Одна задача","status":"green"}],"badge":"Визир"},{"button":"Сверить","title":"Проверь распознанное","subtitle":"Поправь формулу, если символ прочитан неверно.","rows":[{"key":"Снимок","value":"3x + 6 = 18"},{"key":"Ввод","value":"3x + 6 = 18","status":"green"}],"badge":"Перед разбором"},{"button":"Решить","title":"x = 4","subtitle":"Вычти 6 из обеих частей и раздели на 3.","rows":[{"key":"Вычесть 6","value":"3x = 12"},{"key":"Разделить на 3","value":"x = 4","status":"green"}],"badge":"Разбор"}]},
    {"id":"scan","label":"Сканер","eyebrow":"Фото дневника","title":"Из дневника в задания","description":"Сверь распознанные строки с фото и выбери, что сохранить. Локальный сканер работает без интернета.","route":"Меню → Сканировать дневник","visual":"scan","steps":[{"button":"Фото","title":"Дневник","subtitle":"На снимке две записи.","rows":[{"key":"Геометрия","value":"стр. 42, № 7"},{"key":"История","value":"§ 9"}],"badge":"Фото"},{"button":"Выбрать","title":"Только геометрия","subtitle":"Проверь страницу и номер задачи.","rows":[{"key":"Геометрия","value":"✓ стр. 42, № 7","status":"green"},{"key":"История","value":"Пропустить","status":"muted"}],"badge":"1 из 2"},{"button":"Подтвердить","title":"Задание добавлено","subtitle":"После твоего подтверждения.","rows":[{"key":"Геометрия","value":"стр. 42, № 7","status":"green"},{"key":"История","value":"Не добавлена","status":"muted"}],"badge":"1 задание"}],"section":"study"},
    {"id":"cards","label":"LessCards","eyebrow":"Карточки","title":"Помнишь формулу?","description":"Переверни карточку и оцени свой ответ. От оценки зависит, когда ты снова увидишь вопрос.","route":"Меню → LessCards","visual":"cards","steps":[{"button":"Вопрос","title":"Площадь треугольника?","subtitle":"Попробуй вспомнить формулу.","rows":[{"key":"Основание","value":"a"},{"key":"Высота","value":"h"}],"badge":"Геометрия"},{"button":"Показать ответ","title":"S = ah / 2","subtitle":"Основание умножь на высоту и раздели на два.","rows":[{"key":"Основание","value":"8 см"},{"key":"Высота","value":"3 см"},{"key":"Площадь","value":"12 см²","status":"green"}],"badge":"Ответ"},{"button":"Хорошо","title":"Через 2 дня","subtitle":"Тогда карточка вернётся в колоду для повторения.","rows":[{"key":"Первая оценка","value":"Хорошо","status":"green"},{"key":"Следующий повтор","value":"Через 2 дня"}],"badge":"Повторение"}],"section":"study"},
    {"id":"library","label":"Библиотека","eyebrow":"Учебники PDF и TXT","title":"Сразу на страницу 42","description":"Открой учебник, сохрани ссылку на страницу в заметку и возвращайся прямо к задаче.","route":"Меню → Библиотека","visual":"library","steps":[{"button":"Учебник","title":"Геометрия.pdf","subtitle":"Открой учебник с полки.","rows":[{"key":"Раздел","value":"Мои учебники"},{"key":"Учебник","value":"Геометрия.pdf","status":"green"}],"badge":"PDF"},{"button":"Страница","title":"Задача № 7","subtitle":"Найди площадь треугольника.","rows":[{"key":"Основание","value":"8 см"},{"key":"Высота","value":"3 см"},{"key":"Площадь","value":"?","status":"warm"}],"badge":"стр. 42"},{"button":"В заметку","title":"Площадь","subtitle":"Нажми на ссылку в заметке, чтобы вернуться к задаче.","rows":[{"key":"Учебник","value":"Геометрия.pdf"},{"key":"Ссылка","value":"стр. 42, № 7","status":"green"}],"badge":"Заметка"}],"section":"study"},
    {"id":"pdfSearch","label":"Поиск в PDF","eyebrow":"Библиотека · поиск","title":"Термин на нужной странице","description":"Ищи слово в текстовом слое учебника. Результат открывает нужную страницу PDF.","route":"Меню → Библиотека → Поиск","visual":"pdfSearch","section":"study","steps":[{"button":"Найти","title":"медиана","subtitle":"Введи термин, а не номер страницы.","rows":[{"key":"Учебник","value":"Геометрия.pdf"},{"key":"Запрос","value":"медиана","status":"green"}],"badge":"Поиск"},{"button":"Совпадение","title":"Медиана треугольника","subtitle":"Открой фрагмент из списка совпадений.","rows":[{"key":"Фрагмент","value":"Медиана соединяет…"},{"key":"Страница","value":"27","status":"green"}],"badge":"Результат"},{"button":"Перейти","title":"Геометрия · стр. 27","subtitle":"Медиана идёт из вершины к середине противоположной стороны.","rows":[{"key":"Откуда","value":"Вершина"},{"key":"Куда","value":"Середина стороны","status":"green"}],"badge":"PDF · 27"}]},
    {"id":"ai","label":"Чат с ИИ","eyebrow":"Учебный помощник","title":"Почему делим на два?","description":"Выбери источник и задай вопрос по странице. Для ответа нужна настроенная модель, для облачной ещё и интернет.","route":"Меню → Чат с ИИ","visual":"ai","steps":[{"button":"Источник","title":"Геометрия.pdf","subtitle":"К вопросу выбрана страница с задачей.","rows":[{"key":"Страница","value":"42","status":"green"},{"key":"Задача","value":"№ 7"}],"badge":"1 источник"},{"button":"Вопрос","title":"Почему делим на 2?","subtitle":"Разберём прямоугольный треугольник.","rows":[{"key":"Катеты","value":"8 см и 3 см"},{"key":"Формула","value":"S = ah / 2","status":"warm"}],"badge":"Твой вопрос"},{"button":"Ответ","title":"Две равные части","subtitle":"Диагональ делит прямоугольник на два равных треугольника.","rows":[{"key":"Прямоугольник","value":"8 × 3 = 24 см²"},{"key":"Треугольник","value":"24 / 2 = 12 см²","status":"green"}],"badge":"Пример ответа"}],"section":"study"},
    {"id":"geometry","label":"Геометрия","visual":"geometry","eyebrow":"3D в чате с ИИ","title":"Что у конуса внутри?","description":"В чате с ИИ можно рассматривать объёмные фигуры. Здесь покрути конус и посмотри, где его радиус и высота. Это пример на сайте, а не ответ модели.","route":"ИИ-чат → Визуализировать следующий ответ → Нарисуй конус","steps":[{"button":"Конус","title":"Поверни конус","subtitle":"Потяни за фигуру, чтобы увидеть основание.","badge":"3D","rows":[{"key":"Форма","value":"Конус"},{"key":"Основание","value":"Круг"}]},{"button":"Сечение","title":"Радиус и высота","subtitle":"От вершины до центра основания 6 см. Радиус 3 см.","rows":[{"key":"Радиус","value":"3 см"},{"key":"Высота","value":"6 см"}]},{"button":"Объём","title":"18π см³","subtitle":"Умножь площадь основания на высоту и раздели на три.","rows":[{"key":"Площадь основания","value":"9π см²"},{"key":"Объём","value":"9π × 6 / 3 = 18π см³","status":"green"}]}],"section":"study"},
    {"id":"aiModels","label":"Модели ИИ","eyebrow":"ИИ · настройки","title":"Выбирай, где модель отвечает","description":"Для локального ответа нужна совместимая модель и подходящий телефон. Для облачного нужны провайдер, интернет и согласие.","route":"Меню → Чат с ИИ → Настройки","visual":"aiModels","section":"study","steps":[{"button":"Локально","title":"Модель на телефоне","subtitle":"Импортируй совместимую текстовую модель.","rows":[{"key":"Файл","value":"model.task"},{"key":"Где работает","value":"На устройстве","status":"green"}],"badge":"Локально"},{"button":"Облако","title":"Свой провайдер","subtitle":"Укажи адрес API, модель и ключ.","rows":[{"key":"Адрес","value":"HTTPS"},{"key":"Ключ","value":"••••••••","status":"muted"},{"key":"Интернет","value":"Нужен","status":"warm"}],"badge":"Облако"},{"button":"Запрос","title":"Выбери способ ответа","subtitle":"Облачная отправка требует согласия. Для фото нужна vision-модель.","rows":[{"key":"Без отправки","value":"Спросить локально","status":"green"},{"key":"С согласием","value":"Спросить AI API"}],"badge":"Перед отправкой"}]},
    {"id":"study","label":"Учебный набор","eyebrow":"Smart Today · Study Pack","title":"15 минут на геометрию","description":"Составь план на сегодня. В учебном наборе собери конспект, карточки и упражнения по теме. Для генерации нужна настроенная модель.","route":"Сегодня → Умный план на сегодня · Чат с ИИ → Учебный набор","visual":"study","steps":[{"button":"План","title":"15 минут","subtitle":"Повтори тему перед контрольной.","rows":[{"key":"Теория","value":"5 мин"},{"key":"Практика","value":"10 мин","status":"green"}],"badge":"Smart Today"},{"button":"Набор","title":"Треугольники","subtitle":"Материалы по странице 42.","rows":[{"key":"Конспект","value":"Площадь"},{"key":"Карточки","value":"3","status":"green"},{"key":"Упражнения","value":"2"}],"badge":"Study Pack"},{"button":"Практика","title":"А если h = 5 см?","subtitle":"Подставь новую высоту в формулу.","rows":[{"key":"Основание","value":"8 см"},{"key":"Расчёт","value":"8 × 5 / 2"},{"key":"Ответ","value":"20 см²","status":"green"}],"badge":"Задание 1 / 2"}],"section":"study"},
    {"id":"smartToday","label":"Умный план","eyebrow":"Smart Today · подготовка","title":"Что успеть за 15 минут","description":"План предлагает шаги из твоих заданий и материалов. Запусти его, отмечай сделанное и посмотри итоги.","route":"Сегодня → Умный план на сегодня","visual":"smartToday","section":"study","steps":[{"button":"Собрать","title":"15 минут","subtitle":"Укажи, сколько времени есть сегодня.","rows":[{"key":"Геометрия № 7","value":"10 мин"},{"key":"Повтор карточки","value":"5 мин","status":"green"}],"badge":"План на сегодня"},{"button":"Начать план","title":"Сначала задание","subtitle":"Когда решишь № 7, отметь его выполненным.","rows":[{"key":"Геометрия № 7","value":"Готово","status":"green"},{"key":"Дальше","value":"Карточка","status":"muted"}],"badge":"1 из 2"},{"button":"Итоги","title":"Всё по плану","subtitle":"После повтора посмотри итоги подготовки.","rows":[{"key":"Задание","value":"Выполнено","status":"green"},{"key":"Карточка","value":"Повторена","status":"green"}],"badge":"2 из 2"}]},
    {"id":"examPrep","label":"Контрольная","eyebrow":"Study Pack · пробный тест","title":"Потренируйся на своих ошибках","description":"Пройди пробную контрольную. Если ошибся, создай упражнения по слабой теме через настроенную модель.","route":"Чат с ИИ → Учебный набор → Пробная контрольная","visual":"examPrep","section":"study","steps":[{"button":"Ответить","title":"Найди площадь","subtitle":"У треугольника основание 8 см и высота 3 см.","rows":[{"key":"Твой ответ","value":"24 см²","status":"warm"},{"key":"Разбор","value":"В конце теста","status":"muted"}],"badge":"Пробная контрольная"},{"button":"Разбор","title":"Пропустил деление на два","subtitle":"Для треугольника нужен множитель ½.","rows":[{"key":"Твой ответ","value":"24 см²","status":"warm"},{"key":"Верный ответ","value":"12 см²","status":"green"}],"badge":"Работа над ошибкой"},{"button":"Повторить","title":"Попробуй другой пример","subtitle":"Теперь основание 6 см, а высота 4 см.","rows":[{"key":"Ввод","value":"6 × 4 / 2"},{"key":"Проверка","value":"12 см²","status":"green"}],"badge":"Пример нового упражнения"}]},
    {"id":"plan","label":"Расписание","eyebrow":"Сегодня и календарь","title":"Где следующий урок?","description":"До звонка видны предметы и кабинеты. На уроке крупный таймер отсчитывает время до перемены. В «Плане» можно внести замену, добавить занятие или отметить каникулы.","route":"Сегодня → План","visual":"plan","steps":[{"button":"До урока","title":"08:53","subtitle":"Пн, 14 декабря · неделя Б","badge":"Через 7 мин","rows":[{"key":"09:00","value":"Биология · 204","status":"green"},{"key":"09:55","value":"Алгебра · 312"},{"key":"10:50","value":"История · 108"}]},{"button":"На уроке","title":"32:36","subtitle":"Биология · урок 1","badge":"До звонка","rows":[{"key":"Кабинет","value":"204"},{"key":"Перемена","value":"09:45–09:55","status":"green"},{"key":"Дальше","value":"Алгебра"}]},{"button":"Перемена","title":"Алгебра","subtitle":"09:55–10:40 · урок 2","badge":"Каб. 312","rows":[{"key":"09:45","value":"Биология","status":"muted"},{"key":"09:55","value":"Алгебра","status":"green"},{"key":"10:50","value":"История"}]}],"section":"day"},
    {"id":"focus","section":"day","label":"Режим урока","eyebrow":"Полноэкранный таймер","title":"Осталось 32 минуты","description":"Режим урока показывает крупный отсчёт и следующий предмет. Если нужно посмотреть расписание, можно выйти на «Сегодня» и вернуться к отсчёту.","route":"Сегодня → Режим урока","visual":"focus","steps":[{"button":"Открыть режим","title":"32:36","subtitle":"Биология · урок 1","badge":"До звонка","rows":[{"key":"Дальше","value":"Алгебра","status":"green"},{"key":"Перемена","value":"09:45–09:55"}]},{"button":"Выйти","title":"Сегодня","subtitle":"Расписание рядом","badge":"09:12","rows":[{"key":"Действие","value":"Выйти из режима урока"},{"key":"Сейчас","value":"Биология · 204"},{"key":"Потом","value":"Алгебра · 312"}]},{"button":"Вернуться","title":"32:22","subtitle":"Биология · урок 1","badge":"Таймер продолжается","rows":[{"key":"Действие","value":"Вернуться в режим урока","status":"green"},{"key":"До перемены","value":"09:45"}]}]},
    {"id":"lessonCoach","label":"На уроке","eyebrow":"Режим урока · помощник","title":"Объясни именно этот урок","description":"Помощник видит контекст текущего урока и подбирает связанные темы. Для ответа нужна настроенная модель.","route":"Экран урока → Учебный помощник","visual":"lessonCoach","section":"day","steps":[{"button":"Урок","title":"Геометрия","subtitle":"Открой учебного помощника из урока.","rows":[{"key":"Тема","value":"Медиана","status":"green"},{"key":"Задание","value":"Стр. 27"}],"badge":"Текущий урок"},{"button":"Подсказка","title":"Повтори тему","subtitle":"Нажми чип темы, чтобы не печатать запрос с нуля.","rows":[{"key":"Тема","value":"Медиана","status":"green"},{"key":"Источник","value":"Геометрия.pdf"}],"badge":"Учебный помощник"},{"button":"По странице","title":"Спросить по странице","subtitle":"Выбери страницу, о которой хочешь спросить.","rows":[{"key":"Учебник","value":"Геометрия.pdf"},{"key":"Страница","value":"27","status":"green"}],"badge":"С контекстом"}]},
    {"id":"changes","section":"day","label":"Замены","eyebrow":"Изменения расписания","title":"Сегодня в другом кабинете","description":"Запиши замену для своего класса и даты. Во вторник всё останется как раньше, а на понедельник таймер и расписание увидят новый кабинет и пропустят отменённый урок.","route":"Меню → Замены уроков","visual":"changes","steps":[{"button":"Открыть день","title":"Пн, 14 дек.","subtitle":"Класс 7А · исходный план","badge":"4 урока","rows":[{"key":"Урок 2","value":"Алгебра · 312"},{"key":"Урок 3","value":"История · 108"},{"key":"Урок 4","value":"Английский · 215"}]},{"button":"Внести замену","title":"312 → 205","subtitle":"Смена кабинета · урок 2","badge":"Только 14 дек.","rows":[{"key":"Класс","value":"7А"},{"key":"Новый кабинет","value":"205","status":"green"},{"key":"Урок 3","value":"Отменить","status":"warm"}]},{"button":"Посмотреть план","title":"Каб. 205","subtitle":"Алгебра · 09:55","badge":"3 урока","rows":[{"key":"Урок 2","value":"Алгебра · 205","status":"green"},{"key":"10:50","value":"Отмена","status":"muted"},{"key":"Дальше","value":"Английский · 11:45"}]}]},
    {"id":"absent","section":"day","label":"Я болею","eyebrow":"Пауза занятий","title":"Если сегодня остаёшься дома","description":"Поставь уроки на паузу на этот день: таймер, Live Update и тихий режим выключатся, но записи расписания не удалятся. Когда снова нужен учебный режим, нажми «Я выздоровел».","route":"Меню → Я болею сегодня","visual":"absent","steps":[{"button":"До паузы","title":"Биология","subtitle":"Обычный учебный день","badge":"4 урока","rows":[{"key":"09:00","value":"Биология · 204","status":"green"},{"key":"09:55","value":"Алгебра · 312"}]},{"button":"Пауза","title":"Сегодня дома","subtitle":"Я болею сегодня","badge":"На этот день","rows":[{"key":"Таймер урока","value":"Приостановлен","status":"muted"},{"key":"Live Update","value":"Приостановлен","status":"muted"},{"key":"Расписание","value":"Сохранено"}]},{"button":"Снять паузу","title":"Снова в школе","subtitle":"Я выздоровел","badge":"Снова по плану","rows":[{"key":"Сегодня","value":"Расписание вернулось","status":"green"},{"key":"Ближайший урок","value":"Алгебра · 09:55"}]}]},
    {"id":"tasks","label":"Задания","eyebrow":"Домашние и контрольные","title":"Остался один шаг","description":"Разбей задание на шаги и отметь, что уже сделал. Если случайно закрыл всю задачу, нажми «Отменить». Для контрольной можно начать подготовку с ИИ.","route":"Сегодня → Задания","visual":"tasks","steps":[{"button":"Задание","title":"Клетка","subtitle":"Биология · к пятнице","badge":"Важно","rows":[{"key":"Прочитать","value":"§ 12"},{"key":"Нарисовать","value":"Схему"},{"key":"Подписать","value":"Части клетки"}]},{"button":"По шагам","title":"2 из 3","subtitle":"Схема клетки · к пятнице","badge":"В работе","rows":[{"key":"Параграф","value":"Прочитан","status":"green"},{"key":"Схема","value":"Готова","status":"green"},{"key":"Подписи","value":"Добавить","status":"warm"}]},{"button":"Готово","title":"3 из 3","subtitle":"Задание выполнено","badge":"Биология","rows":[{"key":"Параграф","value":"Прочитан","status":"green"},{"key":"Схема","value":"Готова","status":"green"},{"key":"Подписи","value":"На месте","status":"green"}]}],"section":"day"},
    {"id":"notes","section":"day","label":"Заметки","eyebrow":"Записи с урока","title":"Не потерять мысль","description":"К конспекту можно прикрепить фото, а текст сохранить отдельным PDF через меню заметки.","route":"Меню → Библиотека → Конспекты","visual":"notes","steps":[{"button":"Написать","title":"Строение клетки","subtitle":"Биология · конспект","badge":"Текст","rows":[{"key":"Ядро","value":"Хранит ДНК"},{"key":"Мембрана","value":"Отделяет клетку"}]},{"button":"Добавить фото","title":"Схема клетки","subtitle":"Пример заметки с фото","badge":"Фото","rows":[{"key":"Фото","value":"Выбрать фото","status":"green"},{"key":"Подпись","value":"Рисунок из тетради"}]},{"button":"Экспорт в PDF","title":"Конспект.pdf","subtitle":"Из меню текстовой заметки","badge":"PDF сохранён","rows":[{"key":"Формат","value":"PDF","status":"green"},{"key":"Действие","value":"Поделиться PDF"}]}]},
    {"id":"grades","label":"Оценки","eyebrow":"Успехи и LessNotes","title":"Что нужно для девятки?","description":"Оценки 8 и 9 с одинаковым весом дают в среднем 8,5. Поставь цель и посмотри, как одна десятка изменит среднее. В профиле есть шкалы на 5 и 10 баллов.","route":"Успехи · LessNotes","visual":"grades","steps":[{"button":"Журнал","title":"8,5","subtitle":"Алгебра · средний балл","badge":"85 %","rows":[{"key":"Устно","value":"8"},{"key":"Письменно","value":"9","status":"green"}]},{"button":"Цель","title":"9,0","subtitle":"Прогноз по алгебре","badge":"LessNotes","rows":[{"key":"Сейчас","value":"8,5","status":"muted"},{"key":"Цель","value":"9,0"},{"key":"Нужно","value":"10","status":"green"}]},{"button":"Если 10","title":"9,0","subtitle":"Алгебра · пример расчёта","badge":"Цель достигнута","rows":[{"key":"Оценки","value":"8 · 9 · 10"},{"key":"Сумма","value":"27"},{"key":"Среднее","value":"27 ÷ 3 = 9","status":"green"}]}],"section":"day"},
    {"id":"alerts","label":"Сигналы","eyebrow":"AlarmLess и LessUpdate","title":"От подъёма до домашки","description":"Поставь будильник, включи тихий режим на уроке и отложи напоминание о задании. Точность сигналов и показ Live Update зависят от версии Android и разрешений.","route":"Будильники · Уведомления","visual":"alerts","steps":[{"button":"Утро","title":"07:00","subtitle":"Будильник · AlarmLess","badge":"Подъём","rows":[{"key":"Повтор","value":"По будням"},{"key":"Будильник","value":"Включён","status":"green"}]},{"button":"Урок","title":"32:36","subtitle":"Биология · до звонка","badge":"Live Update","rows":[{"key":"Тихий режим","value":"Включён","status":"green"},{"key":"Перемена","value":"09:45"},{"key":"Дальше","value":"Алгебра"}]},{"button":"Вечер","title":"18:00","subtitle":"Домашнее задание","badge":"Напоминание","rows":[{"key":"Биология","value":"Схема клетки"},{"key":"Отложить","value":"На 30 мин","status":"green"},{"key":"Повтор","value":"18:30"}]}],"section":"device"},
    {"id":"widget","section":"device","label":"Виджет","eyebrow":"Главный экран Android","title":"Таймер без входа в Lesson","description":"Закрепи виджет расписания на главном экране Android. С разрешения лаунчера он будет показывать урок и отсчёт, а на перемене переключится на следующее занятие.","route":"Главный экран Android → Виджеты → Lesson","visual":"widget","steps":[{"button":"Настроить","title":"Виджет Lesson","subtitle":"Блоки и размер","badge":"Настройка","rows":[{"key":"Таймер","value":"Показывать","status":"green"},{"key":"Счётчик уроков","value":"Показывать"},{"key":"Размер","value":"Компактный"}]},{"button":"На уроке","title":"32:36","subtitle":"Биология · до конца урока","badge":"Сейчас урок","rows":[{"key":"Урок","value":"1 из 4"},{"key":"Дальше","value":"Алгебра","status":"green"}]},{"button":"На перемене","title":"07:30","subtitle":"Алгебра · до начала урока","badge":"Перемена","rows":[{"key":"Следующий урок","value":"09:55"},{"key":"Кабинет","value":"312","status":"green"}]}]},
    {"id":"setup","label":"Настройки","eyebrow":"Виджеты и данные","title":"Сначала самое нужное","description":"Выбери тему и язык, вынеси расписание на главный экран Android. Перед обновлением можно сохранить резервную копию учебных записей и потом восстановить их.","route":"Настройки → Обновления","visual":"setup","steps":[{"button":"Вид","title":"AMOLED","subtitle":"Оформление · профиль","badge":"Тема","rows":[{"key":"Акцент","value":"Зелёный","status":"green"},{"key":"Язык","value":"RU · RO · EN"},{"key":"Оценки","value":"5 или 10"}]},{"button":"Виджет","title":"Биология","subtitle":"Главный экран Android","badge":"Каб. 204","rows":[{"key":"До звонка","value":"32:36","status":"green"},{"key":"Дальше","value":"Алгебра"},{"key":"Урок","value":"1 из 4"}]},{"button":"Данные","title":"На устройстве","subtitle":"Резервная копия","badge":"Офлайн","rows":[{"key":"Копия","value":"Сохранить","status":"green"},{"key":"Из файла","value":"Восстановить"},{"key":"Обновления","value":"Проверить"}]}],"section":"device"},
    {"id":"backup","section":"device","label":"Копия","eyebrow":"Данные и резервные копии","title":"Перенеси записи на новый телефон","description":"Сохрани текущую копию перед восстановлением. Lesson покажет, что в выбранном файле, и заменит учебные данные только после подтверждения. Для последней замены есть отмена.","route":"Настройки → Данные и резервные копии","visual":"backup","steps":[{"button":"Сохранить","title":"Копия Lesson","subtitle":"Сохранить резервную копию","badge":"JSON","rows":[{"key":"Файл","value":"Lesson-2026-12-14.json"},{"key":"Пароль","value":"Не менее 8 знаков","status":"green"}]},{"button":"Проверить","title":"Восстановить копию?","subtitle":"Предпросмотр учебных данных","badge":"Нужно подтвердить","rows":[{"key":"Уроки","value":"4"},{"key":"Домашние","value":"3"},{"key":"Действие","value":"Заменить данные","status":"warm"}]},{"button":"Восстановить","title":"Копия восстановлена","subtitle":"Данные из выбранного файла","badge":"Готово","rows":[{"key":"Учебные данные","value":"Заменены","status":"green"},{"key":"Последняя замена","value":"Можно отменить"}]}]},
    {"id":"updates","section":"device","label":"Обновления","eyebrow":"Версия и журнал изменений","title":"Что нового в Lesson?","description":"Посмотри установленную версию и примечания к ней. По кнопке Lesson проверяет GitHub; доступный совместимый пакет можно установить с подтверждением в Android.","route":"Настройки → Обновления","visual":"updates","steps":[{"button":"Версия","title":"Lesson 9.14","subtitle":"Установленная версия","badge":"Android","rows":[{"key":"Источник","value":"GitHub"},{"key":"Действие","value":"Проверить обновления","status":"green"}]},{"button":"Проверить","title":"Проверяем GitHub…","subtitle":"Ручная проверка","badge":"Нужен интернет","rows":[{"key":"Запрос","value":"Выпуски Lesson"},{"key":"Статус","value":"Проверка","status":"warm"}]},{"button":"Что нового","title":"Что нового в 9.14","subtitle":"Примечания к установленной версии","badge":"Журнал","rows":[{"key":"Версия","value":"9.14","status":"green"},{"key":"Чтение","value":"Прямо в Lesson"}]}]},
    {"id":"wear","label":"LessWear","eyebrow":"Xiaomi Smart Band 9 Pro CN","title":"Расписание на запястье","description":"Без телефона доступно последнее принятое расписание. Для синхронизации и заметок нужна связь с телефоном. Bluetooth этой версии ещё не проверен на реальном браслете.","route":"Меню → LessWear → Браслет","visual":"wear","steps":[{"button":"Урок","title":"32:36","subtitle":"Биология · до звонка","badge":"Каб. 204","rows":[{"key":"Сейчас","value":"Биология","status":"green"},{"key":"До","value":"09:45"},{"key":"Далее","value":"Алгебра"}]},{"button":"Офлайн","title":"09:55","subtitle":"Последнее расписание","badge":"Без телефона","rows":[{"key":"Предмет","value":"Алгебра","status":"green"},{"key":"Кабинет","value":"312"},{"key":"Конец","value":"10:40"}]},{"button":"Связь","title":"LessWear","subtitle":"Для обмена нужен телефон","badge":"Bluetooth","rows":[{"key":"Расписание","value":"Передача"},{"key":"Тема и язык","value":"С телефона"},{"key":"Заметки","value":"При связи","status":"warm"}]}],"section":"device"}
  ];
  const q = selector => gallery.querySelector(selector);
  const art = q('.fg-artwork');
  const choices = q('.fg-choices');
  const topicButtons = [...gallery.querySelectorAll('[data-topic]')];
  const topics = Object.fromEntries(topicButtons.map(button=>[button.dataset.topic,button]));
  q('[data-fg-total]').textContent=' / '+examples.length;
  q('[data-topic-total]').textContent=String(examples.length);
  const stepButtons = [...gallery.querySelectorAll('[data-step]')];
  const reduce = matchMedia('(prefers-reduced-motion: reduce)');
  const wrap = n => (n + examples.length) % examples.length;
  // Inline vector parts keep the art readable on high-DPI phones. No image sprites.
  const lime = '#bced8f', pale = '#f3f3de', sub = '#c4c7b6', ink = '#172310', black = '#11140f';
  const paint = name => `url(#fg-${name})`;
  const metal=paint('metal'), body=paint('body'), key=paint('key'), leaf=paint('leaf'), paper=paint('paper');
  const gradient = (id, stops, axis = 'x2="1" y2="1"') => `<linearGradient id="fg-${id}" ${axis}>${stops.map((s,i)=>`<stop offset="${i/(stops.length-1)}" stop-color="${s}"/>`).join('')}</linearGradient>`;
  const defs = [
    gradient('metal',['#e7ead8','#707566','#343c2e','#11140e','#69705b','#d0d7be','#575c46']),
    gradient('body',['#43473b','#232821','#151a14']),
    gradient('leaf',['#dff7b6','#bced8f','#9fd373']),
    gradient('paper',['#ecf1d7','#c3ceb1']),
    gradient('key',['#45493e','#34392d'], 'x2="0" y2="1"'),
    gradient('band',['#242922','#474c42','#262b22','#393d31','#24291f'],'x2="1" y2="0"'),
    gradient('glass',['#1c2a1a','#0c140d','#070b07']),
  ].join('');
  const rect = (x,y,w,h,r,fill,stroke='none',sw=1) => `<rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${r}" fill="${fill}" stroke="${stroke}" stroke-width="${sw}"/>`;
  const circle = (x,y,r,fill,stroke='none',sw=1) => `<circle cx="${x}" cy="${y}" r="${r}" fill="${fill}" stroke="${stroke}" stroke-width="${sw}"/>`;
  const path = (d,stroke=lime,sw=3,fill='none',cls='') => `<path d="${d}" stroke="${stroke}" stroke-width="${sw}" fill="${fill}" stroke-linecap="round" stroke-linejoin="round" class="${cls}" pathLength="1"/>`;
  const text = (s,x,y,size=18,color=pale,anchor='middle',bold=false) => `<text x="${x}" y="${y}" font-size="${size}" text-anchor="${anchor}" fill="${color}" class="${bold?'fg-bold':''}">${s}</text>`;
  const title = (s,x,y,size=24,color=pale,anchor='middle') => text(s,x,y,size,color,anchor,true);
  const group = (content,cls='',transform='') => `<g class="${cls}" transform="${transform}">${content}</g>`;
  const mark = (x,y,color=ink) => path(`M${x-8} ${y}l6 6 10-13`,color,3.4,'none','fg-draw');
  const repeat = (n, fn) => Array.from({length:n},(_,i)=>fn(i)).join('');
  const block = (x,y,w,h,r,fill=body,edge=metal) => rect(x+2,y+7,w,h,r,'#0c0f0b','#51584a',1.5)+rect(x,y,w,h,r,edge)+rect(x+3,y+3,w-6,h-6,r-2,fill,'#10140d',1.2);
  const stripe = (x,y,w,color='#5e6751') => rect(x,y,w,4,2,color);
  const ring = (x,y,r,value,color=lime,sw=9) => circle(x,y,r,'none','#424a37',sw)+`<circle cx="${x}" cy="${y}" r="${r}" fill="none" stroke="${color}" stroke-width="${sw}" stroke-linecap="round" transform="rotate(-90 ${x} ${y})" pathLength="100" stroke-dasharray="${value} 100"/>`;
  const triangle = (x,y,scale,complete=false) => group(path('M0 80V0l154 80Z','#354727',2,'#8eba62')+(complete?path('M0 0H154V80Z','#e2fab5',2,'#cceb9f','fg-complete'):'')+path('M0 62h18v18','#3c5c2c',2)+path('M0 0l154 80','#354727',2.6), '', `translate(${x} ${y}) scale(${scale})`);
  const product = {
        // The added demos are separate mechanisms: not the same phone layout with new copy.
    changes(n,s) {
      const leafColour=n===0?'#c6d1b4':n===1?leaf:paper;
      return group(rect(53,45,213,255,13,'#6d7d5d','#829471'),'','rotate(13 152 177)')+
        group(rect(44,44,213,252,13,'#9aa98d','#c1d0ad'),'','rotate(-8 151 170)')+
        block(38,36,224,266,17,leafColour)+rect(48,48,204,37,12,ink)+
        title('РАСПИСАНИЕ',150,74,18,lime)+title(s.title,150,126,29,ink)+
        (n===0?
          repeat(3,i=>{const y=145+i*42;return rect(54,y,192,36,8,i===0?'#b4d098':'#dbe4c9')+text(['Алгебра','История','Английский'][i],64,y+23,15,ink,'start')+title(['312','108','215'][i],233,y+23,17,ink,'end');}):
          n===1?group(rect(58,148,184,53,11,'#dbecc4')+title('Кабинет 205',150,182,22,ink)+
            rect(58,214,184,55,11,'#9dc17f')+path('M69 238l8 9 15-18',ink,3)+text('Отменить урок 3',98,247,16,ink,'start'),'fg-slot'):
            group(rect(54,149,192,46,9,leaf)+title('Алгебра · 205',150,179,19,ink)+
              rect(54,204,192,57,9,'#b4bca2')+text('10:50 · отменён',150,239,18,'#343c2d')+path('M76 233h148','#52624b',1.6,'none','fg-draw'),'fg-pop'));
    },
    notes(n,s) {
      const coil = repeat(5,i=>rect(61+i*41,30,16,33,7,metal,key,1.5));
      const page = block(39,44,222,258,13,paper)+coil+
        repeat(5,i=>path('M57 '+(126+i*25)+'h186','#9cae8c',1.2));
      const pen = group(rect(233,126,18,174,9,metal)+rect(236,150,12,82,6,leaf)+path('M234 286h16l-8 26Z',ink,1.7,key), '', 'rotate(-21 243 293)');
      const cell = group(path('M70 194Q85 140 143 149 211 139 224 193 231 243 154 256 79 253 70 194Z', '#4a6d35',2.8,'#a0bd7e')+
        circle(154,200,28,'#d5e6ba','#668c4d',2)+circle(160,192,9,'#7fa65b')+
        path('M109 177q27 10 10 26t-8 16m64-62q20 9 13 37m-17 31q21 12 38-6','#638651',3));
      return page+title(n===0?'Конспект':n===1?'Фото':'Экспорт',65,105,22,ink,'start')+
        (n===0?text('Строение клетки',65,151,19,ink,'start')+text('Ядро хранит ДНК.',65,184,16,ink,'start')+text('Внешняя мембрана',65,214,16,ink,'start')+
          path('M64 219h143','#6b8f53',1.6,'none','fg-draw')+pen:
          n===1?group(rect(61,130,179,138,13,'#f4f7dc','#8da378',2)+cell,'fg-slot','rotate(-4 157 215)'):
            group(rect(85,124,132,135,12,ink)+path('M179 124v38h38','#9ec981',1.5,'#344829')+title('PDF',150,204,33,lime)+text('Конспект',150,235,16,pale),'fg-page'));
    },
    widget(n,s) {
      return block(46,39,208,265,26,paint('glass'))+
        repeat(12,i=>rect(65+i%4*43,67+Math.floor(i/4)*70,28,25,6,[ '#2e3b26','#33422c','#273020'][i%3]))+
        path('M109 283h82','#6a725d',3)+
        group(rect(31,104,239,127,19,'#0c120a')+rect(31,98,239,127,19,leaf,'#d6f6b7',1.3)+
          title(n===0?'Виджет Lesson':n===1?'Биология':'Перемена',49,126,20,ink,'start')+
          title(n===0?'Показать таймер':s.title,49,176,n===0?18:39,ink,'start')+
          (n===0?rect(185,157,62,26,13,ink)+circle(234,170,9,lime):'')+
          text(n===0?'Компактный':n===1?'1 из 4 · Алгебра':'Алгебра · 09:55',49,205,15,ink,'start'),n?'fg-slot':'');
    },
    backup(n) {
      const box=group(path('M42 155l107-65 108 65v104l-108 55-107-55Z','#596e4d',2,'#303e2b')+
        path('M42 155l107 66v93l-107-55Z','#677e55',1.4,'#47663b')+
        path('M149 220l107-65v104l-107 55Z','#7a955f',1.4,'#5a7d4a')+
        path('M43 155l106-66 106 66-106 63Z','#aacc8e',1.5,leaf)+
        path('M104 124l111 66v45l18-9v-47l-109-69Z','#a1c087',1,'#64854d'));
      const note = rect(86,30,129,98,13,paper,'#dbedbb',2)+title(n===0?'LESSON':n===1?'4 урока':'Готово',150,70,n===1?21:23,ink)+
        text(n===0?'Файл копии':n===1?'3 домашних':'Можно отменить',150,98,15,ink);
      return box+group(note,n===1?'fg-slot':n===2?'fg-pop':'')+(n===0?path('M149 123v44m-15-15 15 15 15-15',ink,4,'none','fg-draw'):
        n===1?path('M150 174v-40m-16 17 16-17 16 17',ink,4,'none','fg-draw'):circle(149,169,22,ink)+mark(149,171,lime));
    },
    updates(n,s) {
      return block(42,39,216,262,26,paint('glass'))+
        title('Lesson',150,97,24,pale)+
        (n===0?group(rect(61,130,178,65,14,leaf)+title('9.14',150,174,38,ink)+text('Версия приложения',150,235,16,sub),'fg-slot'):
          n===1?group(ring(150,176,48,69)+path('M150 153v45m-14-16 14 16 14-16',lime,4)+text('Проверяем GitHub',150,263,16,pale),'fg-pop'):
            group(rect(61,121,178,122,14,paper)+title('Что нового',150,158,22,ink)+
              stripe(79,184,144,'#719363')+stripe(79,202,114,'#719363')+stripe(79,220,129,'#719363')+text('Читать в Lesson',150,273,16,lime),'fg-page'));
    },
    focus(n,s) {
      return block(31,48,238,246,44,paint('glass'))+
        path('M78 44h143m-4 254H82','#697961',1.8)+
        title(n===1?'Сегодня':'Биология',150,94,23,pale)+
        (n===1?group(rect(50,121,200,46,10,leaf)+title('09:00 · 204',150,151,20,ink)+
          rect(50,182,200,38,10,'#364530')+title('09:55 · Алгебра',150,208,17,pale)+text('Режим урока доступен',150,265,14,lime),'fg-slot'):
          group(ring(150,180,66,n===0?72:71)+title(s.title,150,181,34,lime)+text('До звонка',150,214,16,sub)+
            text(n===0?'Выйти из режима':'До перемены 09:45',150,273,16,pale),'fg-pop'));
    },
    absent(n) {
      return group(block(49,42,202,251,19,paint('glass'))+
        rect(68,61,164,39,11,n===1?'#665337':leaf)+
        title(n===1?'Я болею':'Сегодня',150,89,21,n===1?'#ffe5c9':ink),'','rotate(-6 150 166)')+
        (n===1?group(rect(50,129,200,137,24,'#352f24','#8d7754')+
          circle(150,177,33,'#765c3d')+rect(137,162,8,31,3,'#ffe7c9')+rect(155,162,8,31,3,'#ffe7c9')+
          title('Сегодня дома',150,237,21,'#ffe5c9'),'fg-slot'):
          group(rect(50,129,200,137,24,paper,'#c5dcb0')+
            (n===2?circle(150,176,31,ink)+mark(150,179,lime)+title('Я выздоровел',150,236,20,ink):
              title('09:00',150,179,39,ink)+text('Биология · 204',150,218,19,ink)),'fg-pop'));
    },
    graph(n) {
      const xs=n===2?[74,226]:[89,211];
      return block(30,28,240,281,20,paint('glass'))+
        rect(47,44,206,36,10,n===0?leaf:'#2d3c2a')+title('y = x² − 4',150,69,21,n===0?ink:lime)+
        repeat(7,i=>path('M'+(56+i*31)+' 92v170','#394835',1))+
        repeat(6,i=>path('M46 '+(93+i*31)+'h207','#394835',1))+
        path('M46 170h209M150 93v171','#a3b393',1.8)+path('M246 164l8 6-8 5m-100-74 4-9 4 9','#a3b393',1.8)+
        (n===0?rect(81,137,138,64,14,'#1a2717','#46613b')+title('Построить',150,177,21,lime):
          path(n===1?'M61 98Q150 372 239 98':'M52 126Q150 344 248 126',lime,3.6,'none','fg-draw')+
          (n===1?circle(150,235,5,pale)+text('(0; −4)',158,254,13,pale,'start'):
            group(xs.map((x,i)=>circle(x,170,6,pale,'#5e844a',2)+rect(x-21,187,42,22,5,'#3f5e34')+title(i?'2':'−2',x,203,15,lime)).join(''),'fg-pop')))+
        text(['График функции','Вершина (0; −4)','Корни: −2 и 2'][n],150,289,17,pale);
    },
    photomath(n) {
      const note =
        path('M52 87 68 79 83 89 99 78 115 88 132 79 149 89 162 77 180 89 197 77 214 87 248 79v173H52Z','#b2b995',1.5,paper)+
        repeat(4,i=>path('M57 '+(127+i*29)+'h187','#a0af8f',1.1))+
        title('3x + 6 = 18',150,170,26,ink)+
        (n===0?text('Одна задача',150,219,17,ink):'');
      const framePath = 'M30 101V55h46m148 0h46v46m0 146v46h-46m-148 0H30v-46';
      return n<2 ? group(note,'','rotate(-5 150 171)')+path(framePath,lime,3.8)+
        (n===1?group(rect(49,204,202,48,14,ink)+title('3x + 6 = 18',150,236,23,lime),'fg-slot')+group(rect(35,122,228,3,1.5,'#dfffbe'),'fg-scan'):title('Фото задачи',150,278,17,ink)) :
        block(38,40,224,261,19,paint('glass'))+title('Уравнение',150,88,20,sub)+
        group(rect(55,116,190,45,11,key)+title('3x = 12',150,146,24,pale)+
          path('M149 178V205m-10-10 10 10 10-10',lime,3,'none','fg-draw')+
          title('x = 4',150,261,45,lime),'fg-pop');
    },
    pdfSearch(n) {
      const page = block(38,35,198,247,16,paper)+rect(54,51,78,29,10,ink)+title('PDF · 27',93,71,15,lime)+
        repeat(6,i=>stripe(59,124+i*24,[149,135,151,128,154,99][i],'#92a687'));
      return group(page,'','rotate(-7 150 159)')+
        (n===0?group(rect(42,161,220,53,25,ink,'#91b376',2)+circle(70,184,11,'none',lime,3)+path('M78 191l8 9',lime,3)+title('медиана',102,195,23,lime,'start'),'fg-slot'):
          n===1?group(rect(44,151,204,41,10,leaf,'#e0ffbb',1.6)+title('Медиана',60,179,22,ink,'start')+
            circle(223,171,12,ink)+text('1',223,176,13,lime)+path('M68 184h90','#68834b',2,'none','fg-draw'),'fg-slot'):
            group(rect(37,84,226,175,14,'#d0e5ae','#e3f1cc',1.4)+title('Медиана · стр. 27',150,116,19,ink)+
            path('M142 136 65 222h168Z',ink,3,'#a2c584')+path('M142 136l8 86','#183511',4,'none','fg-draw')+
            circle(150,222,5,ink)+path('M104 217v10m81-10v10',ink,2.4),'fg-page')) ;
    },
    lessonCoach(n) {
      return block(43,34,214,276,23,paint('glass'))+
        rect(59,51,182,33,12,n===0?leaf:'#2c3e28')+title('Помощник урока',150,73,17,n===0?ink:lime)+
        (n===0?text('Геометрия · 27',150,112,17,pale)+triangle(88,138,.81)+
           rect(60,231,180,53,15,key)+title('Медиана',150,265,23,pale):
          n===1?group(rect(60,112,182,69,15,leaf)+title('Повтори тему',150,141,18,ink)+text('Медиана',150,164,18,ink)+
            rect(72,199,168,72,15,key)+title('Геометрия.pdf',156,229,16,pale)+text('Страница 27',156,252,16,lime),'fg-speech'):
            group(path('M62 110h176v127H62Z','#cfebae',1.6,paper)+title('Страница 27',150,142,20,ink)+
              path('M143 153l-52 58h110Z',ink,2)+path('M143 153v58','#52723f',3,'none','fg-draw')+
              rect(52,250,196,36,16,leaf)+title('Задать вопрос',150,274,17,ink),'fg-page'));
    },
    aiModels(n) {
      const cable = (x,y,w=113)=>path('M'+x+' '+y+'h'+w,'#222d20',9);
      const box = (x,y,c) => group(path('M0 22 56 0l71 25-56 24Z','#9eac8a',1.5,c)+
        path('M0 22l71 27v32L0 53Z','#64795b',1.2,'#445d38')+
        path('M71 49l56-24v33L71 81Z','#a3bb88',1.3,'#6c8b52')+
        circle(23,46,4,lime)+circle(35,50,4,'#8fa783'), '', 'translate('+x+' '+y+')');
      return (n===0?group(box(82,65,leaf)+box(81,119,leaf)+box(80,173,leaf),'fg-slot'):
        n===1?group(path('M61 200q-24-10-15-42 12-37 45-28 18-46 62-42 45 2 63 41 30-3 37 22 16 34-16 49Z','#cbe9af',2.5,leaf)+
          cable(95,159)+path('M147 135v46','#24351b',4.3)+title('API',148,231,21,lime),'fg-cloud'):
          group(box(35,124,leaf)+rect(180,130,87,71,16,ink,'#638159',1.5)+title('API',224,171,22,lime)+
            path('M166 165h17m-8-8 8 8-8 8',lime,2.6,'none','fg-draw'),'fg-slot'))+
        title(['На устройстве','Свой провайдер','Выбери режим'][n],150,281,22,pale);
    },
    smartToday(n) {
      return block(38,39,224,260,26,paint('glass'))+
        rect(53,54,194,37,12,'#303f2d')+title('Умный план',150,78,20,lime)+
        (n===0?rect(60,112,180,18,9,'#3c4f34')+rect(60,112,121,18,9,leaf)+title('15 минут',150,177,37,lime):
          group(path('M60 121h180',lime,6,'none','fg-draw')+title(n===1?'1 из 2':'2 из 2',150,174,37,lime),'fg-pop'))+
        repeat(2,i=>{
          const done=i<n,y=198+i*42, label=['Задача № 7','Карточка'][i];
          return rect(56,y,188,36,8,done?leaf:key)+title(label,67,y+23,14,done?ink:pale,'start')+
            (done?mark(228,y+18,ink):text(i?'5':'10',233,y+23,14,pale));
        });
    },
    examPrep(n) {
      return group(block(29,53,221,234,17,key),'','rotate(-12 148 174)')+
        block(41,32,218,264,18,paper)+rect(54,48,192,38,11,ink)+title('Контрольная',150,73,20,lime)+
        (n===0?triangle(83,109,.86)+title('Твой ответ',150,216,19,ink)+rect(82,232,139,39,17,'#879c6d')+title('24 см²',151,258,22,ink):
          n===1?group(rect(57,108,185,50,11,'#d2b999')+title('24 см²',150,140,23,'#4c3323')+path('M111 136h79','#7f5038',2,'none','fg-draw')+
            rect(57,177,185,64,15,leaf)+title('12 см²',150,220,32,ink)+text('Раздели на два',150,270,17,ink),'fg-slot'):
            group(triangle(83,106,.86)+text('6 × 4 / 2',150,222,24,ink)+circle(150,260,19,ink)+mark(150,260,lime),'fg-page'));
    },

    geometry(n) { return window.LessonGalleryGeometry.render(n); },
    calc(n,s) {
      const keys = ['7','8','9','÷','4','5','6','×','1','2','3','−','0',',','=','+'];
      return block(31,15,238,304,30)+rect(46,31,208,89,17,paint('glass'),'#69745b')+
        text(['Пример','8 + 4 = 12','12 × 3 ='][n],62,56,16,sub,'start')+
        group(title(s.title,238,102,[34,39,50][n],lime,'end'),'fg-pop')+
        repeat(16,i=>{
          const x=48+i%4*52, y=135+Math.floor(i/4)*43, lit=[15,7,14][n]===i;
          return rect(x,y+4,47,36,11,'#0c100b')+rect(x,y,47,36,11,lit?leaf:i%4===3?'#536b3b':key,lit?'#d4ffb4':'#616656')+title(keys[i],x+23.5,y+25,22,lit?ink:i%4===3?lime:pale);
        });
    },
    scan(n) {
      const draft = n===1, done = n===2;
      return group(rect(45,53,214,245,12,'#839675','#a7ad96'),'','rotate(6 150 170)')+
        rect(38,44,224,255,14,paper,'#e5efd4')+
        repeat(8,i=>rect(53,102+i*24,194,1,0,'#a6b39a'))+
        title(['Дневник','Проверка','Добавлено'][n],58,85,23,ink,'start')+
        rect(49,111,202,70,9,n?'#b5e48a':'#dcebbf','#668944',1.6)+
        title('Геометрия',62,137,19,ink,'start')+text('стр. 42, № 7',62,164,18,ink,'start')+
        (n?circle(228,135,14,ink)+mark(228,135,lime):'')+
        (done?group(circle(150,228,27,ink)+path('M136 228l10 10 19-22',lime,5,'none','fg-draw')+title('1 задание',150,281,18,ink),'fg-pop'):
          title('История',62,212,18,ink,'start')+text('§ 9',62,237,17,ink,'start')+
          (draft?rect(216,197,22,22,5,'none','#537043',2)+rect(85,253,130,33,16,ink)+title('Добавить 1',150,275,16,lime):''))+
        path('M22 71V27h43m170 0h43v44m0 201v44h-43m-170 0H22v-44',lime,5)+
        (done?'':group(rect(24,122,252,4,2,'#507129')+rect(24,124,252,2,1,'#e3ffbf'),'fg-scan'));
    },
    cards(n) {
      const face = n===0 ? triangle(86,117,.83)+text('h',73,161,20,ink)+text('a',151,205,20,ink)+title('Площадь',150,237,23,ink)+title('треугольника?',150,267,22,ink) :
        n===1 ? triangle(91,113,.77)+title('S = ah / 2',150,224,34,ink)+text('8 × 3 / 2 = 12 см²',150,257,19,ink) :
          group(circle(150,155,36,ink)+path('M132 154l12 12 23-26',lime,5,'none','fg-draw')+text('Повторить',150,225,20,ink)+title('через 2 дня',150,260,27,ink),'fg-pop');
      return group(block(40,39,220,260,21,body),'','rotate(-12 150 170)')+
        group(block(40,39,220,260,21,key),'','rotate(12 150 170)')+
        rect(35,40,230,265,21,'#7c9165')+rect(35,34,230,265,21,n===1?paper:leaf,'#e1ffc3',2)+
        title(['Геометрия','Ответ','Хорошо'][n],55,73,18,ink,'start')+path('M221 58h18v23l-9-6-9 6Z',ink,2.2)+
        path('M54 91h192','#76945a',1.5)+face;
    },
    library(n) {
      return group(block(53,46,207,270,13,key),'','rotate(5 150 172)')+rect(46,33,212,272,11,'#8a9679')+
        group(path('M39 26h173l39 39v232H39Z','#d9e3be',2,paper)+path('M212 26v39h39','#7b8664',1,'#9eae8b')+
          rect(25,54,69,34,7,ink)+title(n===2?'TXT':'PDF',60,77,18,lime)+text('42',221,86,21,ink)+
          title(['Книжная полка','Задача № 7','Заметка'][n],59,121,n===0?17:23,ink,'start')+
          (n===0?rect(55,146,178,58,12,ink)+title('Геометрия.pdf',144,181,18,lime)+rect(55,217,178,52,12,'#bccba5')+text('Литература.txt',144,249,18,ink):
            n===1?triangle(78,145,.88)+text('8 см × 3 см',146,248,20,ink)+text('S = ?',146,276,20,ink):
              title('Площадь',59,157,20,ink,'start')+stripe(59,177,165)+stripe(59,194,130)+rect(54,219,183,47,10,ink)+title('стр. 42, № 7 ↗',145,249,19,lime)),n===1?'fg-page':'');
    },
    ai(n) {
      return block(40,26,222,286,30,paint('glass'))+rect(65,46,171,34,16,'#303e2b')+text('Геометрия · 42',150,69,17,lime)+
        (n===0?group(rect(60,95,179,136,14,paper)+title('Задача № 7',149,125,18,ink)+triangle(91,138,.76)+rect(60,248,179,40,19,leaf)+title('1 источник',150,274,18,ink),'fg-pop'):
          group(path('M75 92h190q11 0 11 11v42q0 11-11 11H103l-16 12v-12H75q-10 0-10-11v-42q0-11 10-11Z',lime,1,leaf)+title('Почему делим',170,117,19,ink)+title('на два?',170,145,19,ink),'fg-pop')+
          group(rect(22,178,217,115,17,key,'#69715c')+triangle(73,193,.75,n===2)+title(n===2?'24 / 2 = 12 см²':'S = ah / 2',130,278,20,lime),'fg-pop'));
    },
    study(n) {
      return group(rect(53,28,196,265,18,'#647759'),'','rotate(8 150 170)')+
        block(37,33,226,273,20)+rect(52,49,196,33,12,'#161c13')+title(['Smart Today','Study Pack','Практика'][n],150,72,18,lime)+
        (n===0?ring(150,170,65,66)+title('15',150,179,52,lime)+text('минут',150,211,16,sub)+text('5 мин + 10 мин',150,278,20,pale):
         n===1?group(repeat(3,i=>rect(53,101+i*61,194,50,12,i===1?leaf:key)+title(['Конспект','Карточки','Задания'][i],65,133+i*61,17,i===1?ink:pale,'start')+title(['1','3','2'][i],224,134+i*61,21,i===1?ink:lime)),'fg-pop'):
          triangle(84,108,.84)+text('h = 5 см',150,207,19,sub)+title('8 × 5 / 2',150,241,26,pale)+title('20 см²',150,282,30,lime));
    },
    plan(n,s) {
      return block(32,37,236,267,19)+rect(38,43,224,56,15,leaf)+
        repeat(4,i=>rect(63+i*51,21,19,41,9,metal,ink,1.5))+
        title(['До урока','Биология','Перемена'][n],150,86,21,ink)+
        (n===1?ring(150,198,79,72)+title('32:36',150,201,39,lime)+text('До звонка',150,229,16,pale):
          group(title(s.title,150,147,34,lime)+repeat(3,i=>{
            const y=164+i*41, row=s.rows[i],active=row.status==='green';
            return rect(45,y,210,36,10,active?leaf:'#343b2f')+title(row.key,52,y+24,14,active?ink:sub,'start')+
              title(row.value,247,y+24,14,active?ink:pale,'end');
          }),'fg-pop'));
    },
    tasks(n,s) {
      const count=[0,2,3][n];
      return block(37,35,226,272,20)+rect(51,54,198,234,11,paper)+
        rect(95,18,110,49,14,metal)+rect(101,24,98,34,9,key)+circle(150,40,8,'#0e120c')+
        title(s.title,150,107,26,ink)+rect(65,120,170,6,3,'#94a888')+
        (count?rect(65,120,170*count/3,6,3,'#406628'):'')+
        repeat(3,i=>{
          const y=147+i*45, done=i<count;
          return rect(66,y,25,25,6,done?ink:'none',ink,1.8)+(done?mark(78,y+12,lime):'')+
            title(['Параграф','Схема','Подписи'][i],104,y+19,19,ink,'start')+
            (done?path(`M103 ${y+12}h${[103,63,86][i]}`,'#466338',2,'none','fg-draw'):'');
        });
    },
    grades(n,s) {
      const values = n?[8,9,10]:[8,9];
      return block(30,41,240,260,26)+title(['Средний балл','Новая цель','Если получишь 10'][n],150,79,19,sub)+
        group(title(s.title,150,134,48,lime),'fg-pop')+
        repeat(4,i=>rect(52,166+i*34,196,1,0,'#4b5342'))+
        values.map((v,i)=>{
          const x=(values.length===3?62:91)+i*62,y=266-v*9;
          const bar=n===1&&i===2?`<rect x="${x}" y="${y}" width="49" height="${v*9}" rx="9" fill="none" stroke="${lime}" stroke-width="2" stroke-dasharray="4 4"/>`:rect(x,y,49,v*9,9,i===values.length-1?leaf:'#7c9868');
          return group(bar,'fg-fill')+title(v,x+24,y-9,19,pale);
        }).join('');
    },
    alerts(n,s) {
      return group(rect(43,44,75,39,18,leaf,ink,2),'','rotate(-34 80 64)')+
        group(rect(182,44,75,39,18,leaf,ink,2),'','rotate(34 220 64)')+
        path('M88 262l-26 37m149-37 26 37',metal,19)+rect(139,32,22,54,9,metal)+rect(124,25,52,18,7,key)+
        circle(150,173,124,metal)+circle(150,173,119,body)+circle(150,173,112,paint('glass'))+
        repeat(60,i=>group(rect(148,68,i%5===0?4:2,i%5===0?13:5,1,i%5===0?lime:'#6b705e'),'','rotate('+i*6+' 150 173)'))+
        text(['Будильник','До звонка','Задание'][n],150,135,18,sub)+
        group(title(s.title,150,188,44,lime)+text(['По будням','Тихий режим','+30 мин'][n],150,227,16,pale),'fg-pop');
    },
    setup(n) {
      return block(33,38,234,266,24,paint('glass'))+
        title(['Оформление','Виджет','Резервная копия'][n],150,83,21,pale)+
        (n===0?repeat(3,i=>{
          const y=107+i*57;
          return rect(50,y,200,45,14,'#2a3227')+title(['AMOLED','Акцент','Язык'][i],62,y+29,17,pale,'start')+
            (i===0?rect(178,y+7,58,31,16,leaf)+circle(220,y+22,12,ink):i===1?circle(218,y+22,14,lime):title('RU',219,y+29,18,lime));
        }):n===1?group(rect(51,107,198,123,18,leaf)+title('Биология',65,137,21,ink,'start')+title('32:36',65,184,39,ink,'start')+text('Кабинет 204',65,216,16,ink,'start')+text('Дальше · Алгебра',150,270,19,pale),'fg-pop'):
          group(path('M73 127h57l15 16h82v79H73Z','#a1c87c',2,'#698651')+path('M64 159h173l-14 69H78Z',lime,1,leaf)+path('M150 174v34m-14-14 14 14 14-14',ink,4)+title('На устройстве',150,269,19,lime),'fg-pop'));
    },
    wear(n,s) {
      return rect(87,5,126,334,33,paint('band'),'#63685b',2)+
        repeat(4,i=>rect(139,13+i*13,22,7,4,'#151b12','#656b58'))+
        rect(83,285,134,26,10,key,'#555f49')+block(53,47,194,244,47,paint('glass'))+
        circle(150,69,4,lime)+text(['Биология','Алгебра','Связь'][n],150,106,22,pale)+
        (n===2?group(path('M124 132l53 56-28 22v-98l29 22-54 56',lime,6)+title('Телефон',150,245,21,pale),'fg-pop'):
          group(title(s.title,150,163,45,lime)+text(n?'Кабинет 312':'Кабинет 204',150,201,17,sub)+
          rect(78,215,144,34,16,n?'#354230':leaf)+title(n?'Офлайн':'До 09:45',150,238,18,n?lime:ink),'fg-pop'));
    },
  };

  // Each object can unfold into a phone. Keep the illustration live in both modes.
  const safe = value => String(value).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;');
  function phone(example, state) {
    if(example.id==='geometry')return '';
    const label = safe(example.label);
    const fit = (str, max, width) => Math.min(max, width / Math.max(1,str.length) * 1.6);
    const bottom = state.rows.slice(0,3).map((row,i)=>{
      const y=254+i*23, color=row.status==='green'?lime:row.status==='warm'?'#ffc9a8':pale;
      const line=`${row.key} · ${row.value}`;
      return text(safe(line),150,y,fit(line,16,175),color);
    }).join('');
    return block(48,-5,204,347,31,paint('glass'))+rect(130,8,40,8,4,'#020301')+
      title(label,150,39,fit(label,18,171),lime)+
      title(safe(state.title),150,224,fit(state.title,20,154),pale)+
      stripe(118,232,64,'#394731')+bottom+rect(120,321,60,3.6,2,'#c0c9b4');
  }
  function svg(example,n) {
    const state=example.steps[n];
    return `<svg viewBox="0 0 300 344" aria-hidden="true"><g class="fg-shell">${phone(example,state)}</g><g class="fg-object">${product[example.visual](n,state)}</g></svg>`;
  }
  const draw = (button,example,n) => {
    if (button.dataset.drawn===String(n)) return;
    const previous = button.querySelector('.fg-object');
    const flip = example.id==='cards' && previous && n!==2 && !reduce.matches && typeof previous.animate==='function';
    button.innerHTML=svg(example,n);
    button.dataset.drawn=String(n);
    if(flip){
      const current=button.querySelector('.fg-object');
      const older=previous.cloneNode(true);
      current.before(older);
      // Two half-turns rather than mirrored or blurred text on the back.
      const front = current.parentElement;
      const oldLayer = document.createElementNS('http://www.w3.org/2000/svg','g');
      const newLayer = oldLayer.cloneNode();
      oldLayer.style.transformOrigin=newLayer.style.transformOrigin='150px 123px';
      front.append(oldLayer,newLayer);
      oldLayer.append(older);
      newLayer.append(current);
      const a = oldLayer.animate([{transform:'rotateY(0deg)'},{transform:'rotateY(90deg)'}],{duration:205,easing:'ease-in',fill:'forwards'});
      a.onfinish=()=>oldLayer.remove();
      const b = newLayer.animate([{transform:'rotateY(-90deg)'},{transform:'rotateY(0deg)'}],{duration:255,delay:205,easing:'ease-out',fill:'both'});
      b.onfinish=()=>newLayer.replaceWith(current);
    }
  };
  let current=0, step=0, expanded=false, playTimer=null, remaining=0, topic='study', flight=null;
  gallery.insertAdjacentHTML('afterbegin',`<svg width="0" height="0" aria-hidden="true" style="position:absolute"><defs>${defs}</defs></svg>`);
  const objects = examples.map((example,i)=>{
    const button=document.createElement('button');
    button.type='button';
    button.dataset.art=example.id;
    button.dataset.position='2';
    button.addEventListener('click',()=>{
      if(ignoreClick) return;
      stop();
      select(i,i===current && expanded ? (step+1)%3 : 0,true,i!==current || !expanded ? button : null);
    });
    art.append(button);
    return button;
  });
  const buttons=examples.map((example,i)=>{
    const button = document.createElement('button');
    button.type='button';
    button.dataset.feature=example.id;
    button.setAttribute('aria-controls','fg-panel');
    button.innerHTML=`<svg viewBox="0 0 300 344" aria-hidden="true">${product[example.id](0,example.steps[0])}</svg><span>${safe(example.label)}</span>`;
    button.addEventListener('click',()=>{ stop(); select(i,0,true,button); });
    choices.append(button);
    return button;
  });
  function center(button) {
    if(button.hidden)return;
    choices.scrollTo({left:button.offsetLeft-(choices.clientWidth-button.offsetWidth)/2,behavior:reduce.matches?'instant':'smooth'});
  }
  function filter(next) {
    topic=next;
    gallery.dataset.section=next;
    for(const button of topicButtons)button.setAttribute('aria-pressed',String(button.dataset.topic===next));
    for(const [i,button] of buttons.entries())button.hidden=next!=='all' && examples[i].section!==next;
  }
  function selectedSource(source) {
    if(!source || reduce.matches || typeof gallery.animate!=='function')return null;
    const image=source.querySelector('svg');
    if(!image)return null;
    const rect=image.getBoundingClientRect();
    if(rect.width<=0 || rect.height<=0 || rect.bottom<=0 || rect.top>=innerHeight || rect.right<=0 || rect.left>=innerWidth)return null;
    const icon=image.cloneNode(true);
    icon.querySelector('.fg-shell')?.remove();
    icon.style.transform='none'; icon.style.width='100%'; icon.style.height='100%';
    return {icon, rect};
  }
  function discardFlight(){
    if(!flight)return;
    const old=flight;
    flight=null;
    old.dispose();
  }
  function select(i,n,open,source=null){
    discardFlight();
    const next= wrap(i), target=objects[next];
    const moving = (next!==current || !expanded) && open;
    const src = moving && selectedSource(source);
    const oldArtwork = src && current!==next && selectedSource(objects[current]);
    if (src) target.dataset.fgArriving='';
    display(i,n,open);
    if(glide.matches)setupGlide();
    if(!src)return;
    // Hide only redundant art; controls and headings always stay live and in place.
    const targetRect = target.querySelector('svg').getBoundingClientRect();
    if(targetRect.bottom<=0 || targetRect.top>=innerHeight){delete target.dataset.fgArriving;return;}
    const stamp=document.createElement('div');
    stamp.dataset.fgFlight='incoming';
    stamp.setAttribute('aria-hidden','true');
    stamp.inert=true;
    stamp.append(src.icon);
    startStamp(stamp,src.rect);
    let ghost=null, exit=null;
    if(oldArtwork && oldArtwork.rect.bottom>0){
      ghost=document.createElement('div');
      ghost.dataset.fgFlight='outgoing';
      ghost.setAttribute('aria-hidden','true');
      ghost.inert=true;
      ghost.append(oldArtwork.icon);
      startStamp(ghost,oldArtwork.rect);
      exit=ghost.animate([{opacity:1,transform:'translateY(0) scale(1) rotateY(0)'},{opacity:0,transform:'translateY(-18px) scale(.82) rotateY(24deg)',filter:'blur(4px)'}],{duration:340,easing:'cubic-bezier(.29,.73,.42,1)',fill:'both'});
    }
    target.querySelector('svg').getAnimations().forEach(a=>a.cancel());
    const dx = targetRect.left + targetRect.width/2 - (src.rect.left + src.rect.width/2);
    const finalPosition = targetRect.top + targetRect.height*(examples[next].id==='geometry' ? .5 : .36);
    const dy = finalPosition - (src.rect.top + src.rect.height/2);
    const scale = Math.max(1,targetRect.width/src.rect.width);
    const finalZoom=examples[next].id==='geometry'?1.0:.52;
    const animation=stamp.animate([
      {offset:0,opacity:1,transform:'perspective(720px) translate3d(0,0,0) rotateY(0) rotateZ(-3deg) scale(1)'},
      {offset:.29,opacity:1,transform:'perspective(720px) translate3d('+dx*.4+'px,'+dy*.45+'px,0) rotateY(-33deg) rotateZ(-11deg) scale('+Math.max(1,scale*.41)+')'},
      {offset:.72,opacity:1,transform:'perspective(720px) translate3d('+dx+'px,'+dy+'px,0) rotateY(10deg) rotateZ(1deg) scale('+scale*finalZoom+')'},
      {offset:1,opacity:0,transform:'perspective(720px) translate3d('+dx+'px,'+dy+'px,0) rotateY(0deg) rotateZ(0deg) scale('+scale*finalZoom+')'}
    ],{duration:640,easing:'cubic-bezier(.2,.69,.28,1)',fill:'both'});
    const reveal=target.querySelector('svg').animate([{opacity:0},{opacity:0,offset:.48},{opacity:1}],{duration:615,fill:'both',easing:'linear'});
    const ticket={dispose(){
      delete target.dataset.fgArriving;
      animation.cancel();reveal.cancel();exit?.cancel();stamp.remove();ghost?.remove();
    }};
    flight=ticket;
    animation.finished.then(()=>{if(flight===ticket)discardFlight();}).catch(()=>{});
  }
  function startStamp(node,rect){
    Object.assign(node.style,{left:rect.left+'px',top:rect.top+'px',width:rect.width+'px',height:rect.height+'px'});
    document.body.append(node);
  }
  for (const input of ['wheel','touchmove','resize','orientationchange','scroll'])addEventListener(input,discardFlight,{passive:true});
  for (const button of topicButtons)button.addEventListener('click',()=>{
    stop();
    filter(button.dataset.topic);
    if(topic!=='all' && examples[current].section!==topic){
      const next=examples.findIndex(example=>example.section===topic);
      select(next,0,false);
    } else {
      if(glide.matches)setupGlide();
      center(buttons[current]);
    }
  });
  for(const arrow of gallery.querySelectorAll('[data-pan]'))arrow.addEventListener('click',()=>{
    const dir=Number(arrow.dataset.pan);
    const tile=choices.querySelector('[data-feature]:not([hidden])');
    const pageSize=tile ? Math.max(tile.offsetWidth,choices.clientWidth-tile.offsetWidth) : choices.clientWidth;
    choices.scrollBy({left:dir*pageSize,behavior:reduce.matches?'instant':'smooth'});
  });
  function display(index,n,open) {
    const previous=current, oldStep=step;
    current = wrap(index);
    step = n;
    expanded = open;
    const item=examples[current], state=item.steps[n];
    if(topic!=='all' && item.section!==topic)filter(item.section);
    gallery.dataset.expanded=String(open);
    gallery.dataset.sceneId=item.id;
    gallery.dataset.sceneStep=String(n);
    const fields = { current:String(current+1).padStart(2,'0'), kind:item.eyebrow, name:item.label,title:item.title,
      description:item.description, explain:item.description, route:item.route, path:item.route, caption:state.subtitle };
    for(const [key,value] of Object.entries(fields))q('[data-fg-'+key+']').textContent=value;
    if(!reduce.matches && typeof gallery.animate==='function') {
      const parts=previous!==current?[q('[data-fg-name]'),q('[data-fg-title]'),q('[data-fg-caption]')]:oldStep!==n?[q('[data-fg-caption]')]:[];
      for(const [i,part] of parts.entries()) {
        part.getAnimations().forEach(a=>a.cancel());
        part.animate([{opacity:.35,transform:'translateY(6px)'},{opacity:1,transform:'translateY(0)'}],{duration:280,delay:45*i,easing:'ease-out',fill:'backwards'});
      }
    }
    stepButtons.forEach((button,i)=>{
      button.querySelector('b').textContent=item.steps[i].button;
      button.setAttribute('aria-pressed',String(i===n));
    });
    buttons.forEach((button,i)=>button.setAttribute('aria-pressed',String(i===current)));
    const focusInArt=art.contains(document.activeElement);
    objects.forEach((obj,i)=>{
      const half=Math.floor(examples.length/2);
      const delta=wrap(i-current+half)-half;
      const active=i===current, near=Math.abs(delta)<=1;
      obj.dataset.position=String(Math.max(-2,Math.min(2,delta)));
      obj.setAttribute('aria-hidden',String(!near));
      obj.tabIndex=near?0:-1;
      if(!near)return;
      const data=examples[i];
      draw(obj,data,active?n:0);
      const label = active ? (open?'Дальше: '+item.steps[(n+1)%3].button:'Открыть пример') : 'Посмотреть';
      obj.setAttribute('aria-label',label+' · '+data.label);
    });
    const geometry=item.id==='geometry';
    const controls=q('.fg-turns');
    controls.hidden=!geometry;
    if(geometry){
      window.LessonGalleryGeometry.mount(objects[current].querySelector('svg'),controls);
      objects[current].setAttribute('aria-label','Конус · '+item.steps[(n+1)%3].button);
    }
    if(focusInArt && previous!==current)objects[current].focus({preventScroll:true});
    if(previous!==current)center(buttons[current]);
    q('[data-fg-rows]').replaceChildren(...state.rows.flatMap(row=>{
      const key=document.createElement('dt'), value=document.createElement('dd');
      key.textContent=row.key; value.textContent=row.value;
      if(row.status)value.dataset.status=row.status;
      return [key,value];
    }));
    q('[data-fg-back]').hidden=!expanded || geometry;
    q('[data-fg-enter]').hidden=expanded || geometry;
    if(!playTimer)q('[data-fg-live]').textContent=[item.label,state.title,state.subtitle,...state.rows.map(row=>row.key+': '+row.value)].join('. ');
  }
  function move(dir) { stop(); const i=wrap(current+dir); select(i,0,true,objects[i]); }
  for(const button of gallery.querySelectorAll('[data-move]'))button.addEventListener('click',()=>move(Number(button.dataset.move)));
  stepButtons.forEach((button,i)=>button.addEventListener('click',()=>{ stop(); select(current,i,true,!expanded?objects[current]:null); }));
  q('[data-fg-back]').addEventListener('click',()=>{
    stop(); select(current,0,false); objects[current].focus({preventScroll:true});
  });
  function keys(list,idx,event) {
    const next={ArrowRight:idx+1,ArrowLeft:idx-1,Home:0,End:list.length-1};
    if(idx<0 || !Object.hasOwn(next,event.key))return;
    event.preventDefault();
    const button=list[(next[event.key]+list.length)%list.length];
    button.focus({preventScroll:true});
    button.click();
    if(button.dataset.feature)center(button);
  }
  choices.addEventListener('keydown',event=>{
    const visible=buttons.filter(b=>!b.hidden);
    keys(visible,visible.indexOf(event.target),event);
  });
  q('.fg-topics').addEventListener('keydown',event=>keys(topicButtons,topicButtons.indexOf(event.target),event));
  q('.fg-steps').addEventListener('keydown',event=>keys(stepButtons,stepButtons.indexOf(event.target),event));
  art.addEventListener('keydown',event=>{
    if(event.key==='ArrowLeft'||event.key==='ArrowRight'){
      event.preventDefault(); move(event.key==='ArrowLeft'?-1:1);
      objects[current].focus({preventScroll:true});
    }
  });
  // Swipe only across the artwork. Native vertical scrolling is never intercepted.
  let start=null, ignoreClick=false;
  art.addEventListener('pointerdown',event=>{
    if(!event.isPrimary || event.button!==0)return;
    start={id:event.pointerId,x:event.clientX,y:event.clientY};
    ignoreClick=false;
  });
  art.addEventListener('pointercancel',()=>{start=null;});
  art.addEventListener('pointerup',event=>{
    if(!start||event.pointerId!==start.id)return;
    const dx=event.clientX-start.x,dy=event.clientY-start.y;
    start=null;
    if(Math.abs(dx)>42 && Math.abs(dx)>Math.abs(dy)*1.5){
      ignoreClick=true;
      move(dx<0?1:-1);
      setTimeout(()=>{ignoreClick=false;},300);
    }
  });
  gallery.addEventListener('pointerdown',event=>{if(event.target.closest('[data-lgm-turn], [data-art=geometry]'))stop();},{capture:true,passive:true});
  q('.fg-turns').addEventListener('click',stop);
  const play=q('[data-fg-play]');
  function stop(){
    if(playTimer!==null)clearTimeout(playTimer);
    playTimer=null;
    play.setAttribute('aria-pressed','false');
    play.textContent='Смотреть подборку';
  }
  function nextFrame(){
    if(!remaining){ stop(); return; }
    select(current+(step===2?1:0),(step+1)%3,true,step===2 ? objects[wrap(current+1)] : null);
    remaining--;
    playTimer=setTimeout(nextFrame,2800);
  }
  play.addEventListener('click',()=>{
    if(playTimer!==null){stop();return;}
    play.textContent='Пауза';
    play.setAttribute('aria-pressed','true');
    remaining=examples.length*3-1;
    playTimer=setTimeout(nextFrame,2800);
    select(current,step,true,objects[current]);
  });
  document.addEventListener('visibilitychange',()=>{if(document.hidden)stop();});
  if('IntersectionObserver' in window)new IntersectionObserver(([entry])=>{if(!entry.isIntersecting)stop();}).observe(art);
  q('[data-fg-catalog]').addEventListener('click',()=>{document.querySelector('.fg-catalog').open=true;});
  // Gentle relative motion, only when this stage is in view; never lock native scroll.
  let queued=0, visible=false;
  function depth(){
    queued=0;
    if (reduce.matches || !visible) return;
    const rect=art.getBoundingClientRect();
    const d = Math.max(-1,Math.min(1,(rect.top+rect.height/2-innerHeight/2)/(innerHeight*.7)));
    gallery.style.setProperty('--side-rise',(d*14).toFixed(1)+'px');
    gallery.style.setProperty('--orb-shift',(-d*18).toFixed(1)+'px');
    gallery.style.setProperty('--side-spin',(d*12).toFixed(1)+'deg');
  }
  function queue(){ if(!queued && !reduce.matches && visible)queued=requestAnimationFrame(depth); }
  if('IntersectionObserver' in window){
    new IntersectionObserver(([entry])=>{
      visible=entry.isIntersecting;
      removeEventListener('scroll',queue);
      if(visible){addEventListener('scroll',queue,{passive:true}); queue();}
    }).observe(art);
  }
  reduce.addEventListener('change',()=>{
    if(reduce.matches){discardFlight();stop();['--side-rise','--orb-shift','--side-spin'].forEach(key=>gallery.style.removeProperty(key));}
    else queue();
  });
  filter('study');
  display(0,0,false);
  document.querySelector('[data-gallery-fallback]').hidden=true;
  const archive = document.querySelector('.fg-archive');
  // The three original screenshots remain available without repeating a full phone per chapter.
  archive.open=false;
  archive.querySelector('summary').textContent='Скриншоты приложения';
  archive.querySelector('summary').after(document.querySelector('#episode'));
  document.querySelector('.fg-catalog').open=false;
  document.querySelector('#features').setAttribute('aria-label','Возможности Lesson');
  document.querySelector('#features').removeAttribute('aria-labelledby');
  gallery.hidden=false;

  // Scrub the strip, never the selected example. A swipe or tap can take over
  // at any point: subsequent page motion starts from the actual strip offset.
  const section=gallery.closest('#features'), journey=q('.fg-journey'), stage=q('.fg-stop');
  const glide=matchMedia('(max-width:45rem), (max-width:60rem) and (pointer:coarse) and (orientation:landscape)');
  let previous=0, glideFrame=0, cursor=0, inset=0, stripWidth=0;
  function glideProgress(){
    const track=journey.getBoundingClientRect(), view=stage.getBoundingClientRect();
    // On a short screen let the user reach the steps sooner. Complete the
    // sweep while the row is naturally moving toward the top of the screen.
    const beyond=Math.max(0,view.height+2*inset-innerHeight);
    const tail=Math.min(beyond,choices.getBoundingClientRect().top-view.top);
    const travel=Math.max(1,track.height-view.height+tail), pos=inset-track.top;
    return pos<1 ? 0 : pos>travel-1 ? 1 : pos/travel;
  }
  function slideTray(){
    glideFrame=0;
    const next=glideProgress(), delta=next-previous;
    previous=next;
    if(!delta || playTimer!==null || choices.querySelector(':focus-visible'))return;
    const range=choices.scrollWidth-choices.clientWidth;
    if(range<=0)return;
    if(Math.abs(choices.scrollLeft-cursor)>.6)cursor=choices.scrollLeft;
    cursor=Math.min(range,Math.max(0,cursor+delta*range));
    choices.scrollLeft=cursor;
  }
  function slideOnScroll(){
    if(!glideFrame)glideFrame=requestAnimationFrame(slideTray);
  }
  function setupGlide(){
    if(glideFrame)cancelAnimationFrame(glideFrame);
    glideFrame=0;
    removeEventListener('scroll',slideOnScroll);
    const width=choices.clientWidth;
    const enabled=glide.matches && !reduce.matches && choices.scrollWidth>width;
    section.toggleAttribute('data-glide',enabled);
    if(stripWidth && stripWidth!==width){
      const tile=buttons[current];
      choices.scrollLeft=tile.offsetLeft-(width-tile.offsetWidth)/2;
    }
    stripWidth=width;
    if(!enabled){section.style.removeProperty('--fg-half');return;}
    section.style.setProperty('--fg-half',stage.offsetHeight/2+'px');
    inset=parseFloat(getComputedStyle(stage).top);
    cursor=choices.scrollLeft;
    previous=glideProgress();
    addEventListener('scroll',slideOnScroll,{passive:true});
  }
  glide.addEventListener('change',setupGlide);
  reduce.addEventListener('change',setupGlide);
  if('ResizeObserver' in window)new ResizeObserver(setupGlide).observe(stage);
  addEventListener('resize',setupGlide,{passive:true});
  setupGlide();

  // Native fragment jumps may precede font/layout settling on a cold load.
  if(location.hash==='#features'){
    const pending = new AbortController();
    const cancel = ()=>pending.abort();
    for(const name of ['pointerdown','touchstart','wheel','keydown'])addEventListener(name,cancel,{passive:true,once:true,signal:pending.signal});
    document.fonts.ready.then(()=>requestAnimationFrame(()=>requestAnimationFrame(()=>{
      if(!pending.signal.aborted && location.hash==='#features')document.querySelector('#features').scrollIntoView({behavior:'instant',block:'start'});
      pending.abort();
    })));
  }
})();
