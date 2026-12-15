/* Lesson 3D geometry illustration. Original local browser demo; not an AI response. */
(() => {
  'use strict';

  const PI = Math.PI;
  const en = document.documentElement.lang === 'en';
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
  const clampAngle=n=>limited(Number(n)||0,-90,90);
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
      ? '<text x="150" y="295" fill="#bced8f" text-anchor="middle" font-size="21" font-weight="750">' + (en?'18π cm³':'18π см³') + '</text><text x="150" y="316" fill="#b5c6a8" text-anchor="middle" font-size="12">V = πr²h / 3</text>'
      : '<text x="150" y="305" fill="#b5c6a8" text-anchor="middle" font-size="12" letter-spacing="1.7">' + (step === 1 ? (en?'r = 3 cm · h = 6 cm':'r = 3 см · h = 6 см') : (en?'CONE · 3D':'КОНУС · 3D')) + '</text>';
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

  function mount(svg, controls = null, onPose = null, paintVector = () => true) {
    if (!svg) return null;
    const model = svg.querySelector('[data-lgm-model]');
    if (!model) return null;
    if (groups.has(model)) return groups.get(model);
    const step = Number(model.getAttribute('data-lgm-model'));
    const wrapper = svg.closest('[data-lgm-view]') || svg.closest('[data-art]') || svg;
    const previous = copies.get(wrapper) || START;
    let yaw = previous.yaw, pitch = previous.pitch, frame = 0, pointer = null, suppressClick = false;
    let turnFrame=0, turnGoal=null;
    const instant=matchMedia('(prefers-reduced-motion: reduce)');

    const vector = () => { model.innerHTML = stage(step, yaw, pitch); };
    const angles = () => ({yaw:yaw*180/PI,pitch:pitch*180/PI});
    const draw = (notify = true) => {
      frame = 0;
      if (paintVector()) vector();
      model.dataset.yaw = fmt(yaw * 180 / PI);
      model.dataset.pitch = fmt(pitch * 180 / PI);
      copies.set(wrapper, {yaw, pitch});
      if (notify) onPose?.(angles());
    };
    const update = (dyaw, dpitch) => {
      yaw = ((yaw + dyaw) % TAU + TAU) % TAU;
      if (yaw > PI) yaw -= TAU;
      pitch = limited(pitch + dpitch, -1.06, 1.06);
      if (!frame) frame = requestAnimationFrame(draw);
    };
    function stopTurn(){
      if(turnFrame)cancelAnimationFrame(turnFrame);
      turnFrame=0;turnGoal=null;
    }
    const shortAngle=n=>((n+3*PI)%TAU+TAU)%TAU-PI;
    // Pointer drags remain 1:1. Buttons command a small, smoothly eased
    // orbit, and repeated presses build on the destination, not a stale pose.
    function steer(dy,dp,home=false){
      const prevGoal=turnGoal;
      stopTurn();
      const amountY=shortAngle((home?START.yaw:(prevGoal?.yaw??yaw)+dy)-yaw);
      const amountP=limited((home?START.pitch:(prevGoal?.pitch??pitch)+dp),-1.06,1.06)-pitch;
      const yawTarget=yaw+amountY,pitchTarget=pitch+amountP;
      if(instant.matches){update(amountY,amountP);return;}
      if(frame){cancelAnimationFrame(frame);frame=0;}
      const fromY=yaw,fromP=pitch;
      turnGoal={yaw:yawTarget,pitch:pitchTarget};
      const begun=performance.now();let previous=begun,progress=0;
      const duration=limited(230+180*Math.hypot(amountY,amountP),230,450);
      function animate(now){
        turnFrame=0;
        if(!model.isConnected){turnGoal=null;return;}
        progress=now-begun>=900?1:Math.min(1,progress+Math.max(1,Math.min(34,now-previous))/duration);previous=now;
        const e=progress*progress*(3-2*progress);
        yaw=shortAngle(fromY+amountY*e);pitch=fromP+amountP*e;
        draw();
        if(progress<1)turnFrame=requestAnimationFrame(animate);else turnGoal=null;
      }
      turnFrame=requestAnimationFrame(animate);
    }
    const turn = (command) => {
      const amount = PI / 12;
      if (command === 'left') steer(-amount, 0);
      else if (command === 'right') steer(amount, 0);
      else if (command === 'up') steer(0, -amount);
      else if (command === 'down') steer(0, amount);
      else if (command === 'reset') steer(0,0,true);
      else return false;
      return true;
    };

    svg.style.touchAction = 'pan-y pinch-zoom';
    svg.addEventListener('pointerdown', event => {
      if (!event.isPrimary || event.button !== 0) return;
      stopTurn();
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
      // A descendant can surrender implicit capture to the SVG while a
      // pointer is still down. That is not the end of a horizontal turn.
      if (event.type === 'lostpointercapture' && event.target !== svg) return;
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
          if (status) status.textContent = (en?'Rotation ':'Поворот ') + Math.round(yaw * 180 / PI) + (en?'°, tilt ':'°, наклон ') + Math.round(pitch * 180 / PI) + '°.';
        };
      });
    }
    if (previous !== START) draw(false);

    const api = {turn, angles, vector,
      rotate(dy,dp){steer(clampAngle(dy)*PI/180,clampAngle(dp)*PI/180);}
    };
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
  const en = document.documentElement.lang === 'en';
  const enWords = en ? {"Калькулятор":"Calculator","Откуда взялось 36?":"How did we get 36?","Введи пример или сфотографируй задачу. Проверь формулу и разбери решение по шагам.":"Type an expression or photograph a problem. Check the formula and follow the solution step by step.","Меню → Калькулятор → Решить задачу":"Menu → Calculator → Solve a problem","Пример":"Example","С чего начнёшь?":"Where do you start?","Сложение":"Addition","Умножение":"Multiplication","Скобки":"Parentheses","Сначала сложи числа в скобках.":"Add the numbers inside the parentheses first.","Шаг 1":"Step 1","Шаг 2":"Step 2","Ответ":"Answer","Теперь умножь сумму на три.":"Now multiply the sum by three.","Сумма":"Sum","Графики":"Graphs","LessCalc · функции":"LessCalc · functions","Вот как выглядит парабола":"See the parabola","Введи функцию. Приблизь участок графика, чтобы рассмотреть, где он пересекает ось.":"Enter a function, then zoom in to see where its graph crosses the axis.","Ввод":"Input","Построй график функции.":"Plot the function.","Функция":"Function","Вид":"Type","Квадратичная":"Quadratic","Построить":"Plot","Парабола":"Parabola","Рассмотри линию на координатной сетке.":"Follow the curve on the coordinate grid.","Вершина":"Vertex","Ветви":"Branches","Вверх":"Up","График":"Graph","Приблизить":"Zoom in","Два пересечения":"Two intercepts","На оси x значение y равно нулю.":"On the x-axis, y is zero.","Слева":"Left","Справа":"Right","Масштаб":"Zoom","Фото задачи":"Photo math","LessCalc · распознавание":"LessCalc · recognition","Не переписывай уравнение":"Skip rewriting the equation","Сними задачу, проверь, что распозналось, и открой разбор. Распознавание зависит от качества снимка.":"Take a picture, check what was recognized, and open the solution. Recognition depends on photo quality.","Меню → Калькулятор → Решить задачу → Фото":"Menu → Calculator → Solve a problem → Photo","Фото":"Photo","Возьми в кадр одну строку из тетради.":"Frame one line from your notebook.","Поля":"Margins","Уравнение целиком":"Whole equation","Кадр":"Frame","Одна задача":"One problem","Визир":"Viewfinder","Сверить":"Check","Проверь распознанное":"Check the recognized text","Поправь формулу, если символ прочитан неверно.":"Correct any symbols that were read incorrectly.","Снимок":"Photo","Перед разбором":"Before solving","Решить":"Solve","Вычти 6 из обеих частей и раздели на 3.":"Subtract 6 from both sides, then divide by 3.","Вычесть 6":"Subtract 6","Разделить на 3":"Divide by 3","Разбор":"Solution","Сканер":"Scanner","Фото дневника":"Planner photo","Из дневника в задания":"From planner to tasks","Сверь распознанные строки с фото и выбери, что сохранить. Локальный сканер работает без интернета.":"Compare the recognized lines with the photo, then choose what to save. The on-device scanner works offline.","Меню → Сканировать дневник":"Menu → Scan planner","Дневник":"Planner","На снимке две записи.":"The photo shows two entries.","Геометрия":"Geometry","стр. 42, № 7":"p. 42, #7","История":"History","Выбрать":"Select","Только геометрия":"Geometry only","Проверь страницу и номер задачи.":"Check the page and problem number.","✓ стр. 42, № 7":"✓ p. 42, #7","Пропустить":"Skip","1 из 2":"1 of 2","Подтвердить":"Confirm","Задание добавлено":"Task added","После твоего подтверждения.":"Only after you confirm.","Не добавлена":"Not added","1 задание":"1 task","Карточки":"Flashcards","Помнишь формулу?":"Remember the formula?","Переверни карточку и оцени свой ответ. От оценки зависит, когда ты снова увидишь вопрос.":"Flip the flashcard and rate your answer. Your rating decides when the question comes back.","Меню → LessCards":"Menu → LessCards","Вопрос":"Question","Площадь треугольника?":"Triangle area?","Попробуй вспомнить формулу.":"Try recalling the formula.","Основание":"Base","Высота":"Height","Показать ответ":"Show answer","Основание умножь на высоту и раздели на два.":"Multiply the base by the height and divide by two.","8 см":"8 cm","3 см":"3 cm","Площадь":"Area","12 см²":"12 cm²","Хорошо":"Good","Через 2 дня":"In 2 days","Тогда карточка вернётся в колоду для повторения.":"The card will return to your review deck then.","Первая оценка":"First rating","Следующий повтор":"Next review","Повторение":"Review","Библиотека":"Library","Учебники PDF и TXT":"PDF and TXT textbooks","Сразу на страницу 42":"Straight to page 42","Открой учебник, сохрани ссылку на страницу в заметку и возвращайся прямо к задаче.":"Open a textbook, save the page link to a note, and jump back to the problem later.","Меню → Библиотека":"Menu → Library","Учебник":"Textbook","Геометрия.pdf":"Geometry.pdf","Открой учебник с полки.":"Open a textbook from the shelf.","Раздел":"Section","Мои учебники":"My textbooks","Страница":"Page","Задача № 7":"Problem #7","Найди площадь треугольника.":"Find the area of the triangle.","стр. 42":"p. 42","В заметку":"Save to note","Нажми на ссылку в заметке, чтобы вернуться к задаче.":"Tap the link in your note to return to the problem.","Ссылка":"Link","Заметка":"Note","Поиск в PDF":"Search PDFs","Библиотека · поиск":"Library · search","Термин на нужной странице":"Find the right page","Ищи слово в текстовом слое учебника. Результат открывает нужную страницу PDF.":"Search the textbook's text layer. Open a match to jump to the right PDF page.","Меню → Библиотека → Поиск":"Menu → Library → Search","Найти":"Find","медиана":"median","Введи термин, а не номер страницы.":"Enter a term, not a page number.","Запрос":"Query","Поиск":"Search","Совпадение":"Match","Медиана треугольника":"Triangle median","Открой фрагмент из списка совпадений.":"Open an excerpt from the results.","Фрагмент":"Excerpt","Медиана соединяет…":"A median joins…","Результат":"Result","Перейти":"Go to page","Геометрия · стр. 27":"Geometry · p. 27","Медиана идёт из вершины к середине противоположной стороны.":"A median runs from a vertex to the midpoint of the opposite side.","Откуда":"From","Куда":"To","Середина стороны":"Midpoint","Чат с ИИ":"AI chat","Учебный помощник":"Study assistant","Почему делим на два?":"Why divide by two?","Выбери источник и задай вопрос по странице. Для ответа нужна настроенная модель, для облачной ещё и интернет.":"Choose a source and ask about the page. You need a configured model, and an internet connection for cloud models.","Меню → Чат с ИИ":"Menu → AI chat","Источник":"Source","К вопросу выбрана страница с задачей.":"The problem page is attached to your question.","Задача":"Problem","1 источник":"1 source","Почему делим на 2?":"Why divide by 2?","Разберём прямоугольный треугольник.":"Let's look at the right triangle.","Катеты":"Legs","8 см и 3 см":"8 cm and 3 cm","Формула":"Formula","Твой вопрос":"Your question","Две равные части":"Two equal halves","Диагональ делит прямоугольник на два равных треугольника.":"The diagonal divides the rectangle into two equal triangles.","Прямоугольник":"Rectangle","8 × 3 = 24 см²":"8 × 3 = 24 cm²","Треугольник":"Triangle","24 / 2 = 12 см²":"24 / 2 = 12 cm²","Пример ответа":"Example answer","3D в чате с ИИ":"3D in AI chat","Что у конуса внутри?":"What's inside a cone?","В чате с ИИ можно рассматривать объёмные фигуры. Здесь покрути конус и посмотри, где его радиус и высота. Это пример на сайте, а не ответ модели.":"View 3D figures in AI chat. Spin this cone to see its radius and height. This is a website demo, not a model response.","ИИ-чат → Визуализировать следующий ответ → Нарисуй конус":"AI chat → Visualize next reply → Draw a cone","Конус":"Cone","Поверни конус":"Turn the cone","Потяни за фигуру, чтобы увидеть основание.":"Drag the model to see the base.","Форма":"Shape","Круг":"Circle","Сечение":"Cross-section","Радиус и высота":"Radius and height","От вершины до центра основания 6 см. Радиус 3 см.":"The height is 6 cm and the radius is 3 cm.","Радиус":"Radius","6 см":"6 cm","Объём":"Volume","18π см³":"18π cm³","Умножь площадь основания на высоту и раздели на три.":"Multiply the base area by the height and divide by three.","Площадь основания":"Base area","9π см²":"9π cm²","9π × 6 / 3 = 18π см³":"9π × 6 / 3 = 18π cm³","Модели ИИ":"AI models","ИИ · настройки":"AI · settings","Выбирай, где модель отвечает":"Choose where AI runs","Для локального ответа нужна совместимая модель и подходящий телефон. Для облачного нужны провайдер, интернет и согласие.":"On-device answers need a compatible model and phone. Cloud answers require a provider, internet access, and consent.","Меню → Чат с ИИ → Настройки":"Menu → AI chat → Settings","Локально":"On device","Модель на телефоне":"Model on your phone","Импортируй совместимую текстовую модель.":"Import a compatible text model.","Файл":"File","Где работает":"Runs on","На устройстве":"On device","Облако":"Cloud","Свой провайдер":"Your own provider","Укажи адрес API, модель и ключ.":"Enter the API URL, model, and key.","Адрес":"Address","Ключ":"Key","Интернет":"Internet","Нужен":"Required","Выбери способ ответа":"Choose how to get answers","Облачная отправка требует согласия. Для фото нужна vision-модель.":"Sending to the cloud requires consent. Photos need a vision model.","Без отправки":"No upload","Спросить локально":"Ask on device","С согласием":"With consent","Спросить AI API":"Ask AI API","Перед отправкой":"Before sending","Учебный набор":"Study Pack","15 минут на геометрию":"15 minutes of geometry","Составь план на сегодня. В учебном наборе собери конспект, карточки и упражнения по теме. Для генерации нужна настроенная модель.":"Plan your day. Build a Study Pack with notes, flashcards, and practice. Generation needs a configured model.","Сегодня → Умный план на сегодня · Чат с ИИ → Учебный набор":"Today → Smart Today · AI chat → Study Pack","План":"Plan","15 минут":"15 minutes","Повтори тему перед контрольной.":"Review the topic before your test.","Теория":"Theory","5 мин":"5 min","Практика":"Practice","10 мин":"10 min","Набор":"Pack","Треугольники":"Triangles","Материалы по странице 42.":"Study material from page 42.","Конспект":"Notes","Упражнения":"Exercises","А если h = 5 см?":"What if h = 5 cm?","Подставь новую высоту в формулу.":"Plug the new height into the formula.","Расчёт":"Calculation","20 см²":"20 cm²","Задание 1 / 2":"Problem 1 / 2","Умный план":"Smart Today","Smart Today · подготовка":"Smart Today · review","Что успеть за 15 минут":"What fits in 15 minutes?","План предлагает шаги из твоих заданий и материалов. Запусти его, отмечай сделанное и посмотри итоги.":"Get a plan from your tasks and study material. Start it, mark off what you finish, and see your progress.","Сегодня → Умный план на сегодня":"Today → Smart Today","Собрать":"Build plan","Укажи, сколько времени есть сегодня.":"Set how much time you have today.","Геометрия № 7":"Geometry #7","Повтор карточки":"Flashcard review","План на сегодня":"Today's plan","Начать план":"Start plan","Сначала задание":"Task first","Когда решишь № 7, отметь его выполненным.":"Mark #7 as done once you've solved it.","Готово":"Done","Дальше":"Next","Карточка":"Flashcard","Итоги":"Summary","Всё по плану":"Plan complete","После повтора посмотри итоги подготовки.":"See how you did after reviewing the flashcard.","Задание":"Task","Выполнено":"Completed","Повторена":"Reviewed","2 из 2":"2 of 2","Контрольная":"Practice test","Study Pack · пробный тест":"Study Pack · mock test","Потренируйся на своих ошибках":"Practice your weak spots","Пройди пробную контрольную. Если ошибся, создай упражнения по слабой теме через настроенную модель.":"Take a mock test. If you miss a question, use a configured model to generate practice for that topic.","Чат с ИИ → Учебный набор → Пробная контрольная":"AI chat → Study Pack → Practice test","Ответить":"Answer","Найди площадь":"Find the area","У треугольника основание 8 см и высота 3 см.":"The triangle has a base of 8 cm and a height of 3 cm.","Твой ответ":"Your answer","24 см²":"24 cm²","В конце теста":"At the end","Пробная контрольная":"Practice test","Пропустил деление на два":"Forgot to halve it","Для треугольника нужен множитель ½.":"For a triangle, multiply by ½.","Верный ответ":"Correct answer","Работа над ошибкой":"Review mistake","Повторить":"Try again","Попробуй другой пример":"Try another problem","Теперь основание 6 см, а высота 4 см.":"Now the base is 6 cm and the height is 4 cm.","Проверка":"Check","Пример нового упражнения":"New practice problem","Расписание":"Schedule","Сегодня и календарь":"Today and calendar","Где следующий урок?":"Where's the next class?","До звонка видны предметы и кабинеты. На уроке крупный таймер отсчитывает время до перемены. В «Плане» можно внести замену, добавить занятие или отметить каникулы.":"See classes and rooms before the bell. In class, the timer counts down to the break. Edit swaps, add classes, or mark holidays in Plan.","Сегодня → План":"Today → Plan","До урока":"Before class","Пн, 14 декабря · неделя Б":"Mon, Dec 14 · Week B","Через 7 мин":"In 7 min","Биология · 204":"Biology · 204","Алгебра · 312":"Algebra · 312","История · 108":"History · 108","На уроке":"In class","Биология · урок 1":"Biology · Period 1","До звонка":"Until the bell","Кабинет":"Room","Перемена":"Break","Алгебра":"Algebra","09:55–10:40 · урок 2":"09:55–10:40 · Period 2","Каб. 312":"Room 312","Биология":"Biology","Режим урока":"Class mode","Полноэкранный таймер":"Full-screen timer","Осталось 32 минуты":"32 minutes left","В режиме урока видны таймер и следующий предмет. Чтобы вернуться к расписанию, трижды свайпни вверх и выбери выход в меню быстрого доступа.":"Lesson Mode shows the timer and the next class. To return to your timetable, swipe up three times and choose Exit in Quick Access.","Сегодня → Режим урока":"Today → Class mode","Открыть режим":"Open mode","Выйти":"Exit","Сегодня":"Today","Расписание рядом":"Your schedule","Действие":"Action","Выйти из режима урока":"Exit class mode","Сейчас":"Now","Потом":"Later","Вернуться":"Return","Таймер продолжается":"Timer keeps running","Вернуться в режим урока":"Return to class mode","До перемены":"Until the break","Режим урока · помощник":"Class mode · assistant","Объясни именно этот урок":"Explain this lesson","Помощник видит контекст текущего урока и подбирает связанные темы. Для ответа нужна настроенная модель.":"The assistant uses the current lesson to suggest related topics. Answers need a configured model.","Экран урока → Учебный помощник":"Class screen → Study assistant","Урок":"Lesson","Открой учебного помощника из урока.":"Open the study assistant from class mode.","Тема":"Topic","Медиана":"Median","Стр. 27":"Page 27","Текущий урок":"Current lesson","Подсказка":"Hint","Повтори тему":"Review the topic","Нажми чип темы, чтобы не печатать запрос с нуля.":"Tap a topic chip instead of typing a question from scratch.","По странице":"About a page","Спросить по странице":"Ask about a page","Выбери страницу, о которой хочешь спросить.":"Choose a page to ask about.","С контекстом":"With context","Замены":"Changes","Изменения расписания":"Timetable changes","Сегодня в другом кабинете":"A different room today","Запиши замену для своего класса и даты. Во вторник всё останется как раньше, а на понедельник таймер и расписание увидят новый кабинет и пропустят отменённый урок.":"Add a change for your class and date. Tuesday stays as planned. On Monday, the timer and timetable use the new room and skip the canceled lesson.","Меню → Замены уроков":"Menu → Schedule changes","Открыть день":"Open day","Пн, 14 дек.":"Mon 14 Dec","Класс 7А · исходный план":"Class 7A · original plan","4 урока":"4 lessons","Урок 2":"Lesson 2","Урок 3":"Lesson 3","Урок 4":"Lesson 4","Английский · 215":"English · 215","Внести замену":"Add change","Смена кабинета · урок 2":"Room change · lesson 2","Только 14 дек.":"Dec 14 only","Класс":"Class","7А":"7A","Новый кабинет":"New room","Отменить":"Cancel","Посмотреть план":"View plan","Каб. 205":"Rm. 205","Алгебра · 09:55":"Algebra · 09:55","3 урока":"3 lessons","Алгебра · 205":"Algebra · 205","Отмена":"Canceled","Английский · 11:45":"English · 11:45","Я болею":"Sick day","Пауза занятий":"Pause lessons","Если сегодня остаёшься дома":"Staying home today?","Поставь уроки на паузу на этот день: таймер, Live Update и тихий режим выключатся, но записи расписания не удалятся. Когда снова нужен учебный режим, нажми «Я выздоровел».":"Pause lessons for today. The timer, Live Update and quiet mode turn off without deleting your timetable. Tap “I'm better” when you're ready to return.","Меню → Я болею сегодня":"Menu → Sick day","До паузы":"Before pause","Обычный учебный день":"Regular school day","Пауза":"Pause","Сегодня дома":"Home today","Я болею сегодня":"I'm sick today","На этот день":"For today","Таймер урока":"Lesson timer","Приостановлен":"Paused","Сохранено":"Saved","Снять паузу":"Resume","Снова в школе":"Back at school","Я выздоровел":"I'm better","Снова по плану":"Back on track","Расписание вернулось":"Timetable restored","Ближайший урок":"Next lesson","Задания":"Assignments","Домашние и контрольные":"Homework and tests","Остался один шаг":"One step left","Разбей задание на шаги и отметь, что уже сделал. Если случайно закрыл всю задачу, нажми «Отменить». Для контрольной можно начать подготовку с ИИ.":"Break assignments into steps and check off what you've done. If you mark the whole task done by mistake, tap “Undo.” You can also start studying for a test with AI.","Сегодня → Задания":"Today → Assignments","Клетка":"Cell","Биология · к пятнице":"Biology · due Friday","Важно":"Important","Прочитать":"Read","Нарисовать":"Draw","Схему":"Diagram","Подписать":"Label","Части клетки":"Parts of a cell","По шагам":"Step by step","2 из 3":"2 of 3","Схема клетки · к пятнице":"Cell diagram · due Friday","В работе":"In progress","Параграф":"Section","Прочитан":"Read","Схема":"Diagram","Готова":"Done","Подписи":"Labels","Добавить":"Add","3 из 3":"3 of 3","Задание выполнено":"Assignment done","На месте":"Added","Заметки":"Notes","Записи с урока":"Class notes","Не потерять мысль":"Keep that thought","К конспекту можно прикрепить фото, а текст сохранить отдельным PDF через меню заметки.":"Attach a photo to your notes or save the text as a PDF from the note menu.","Меню → Библиотека → Конспекты":"Menu → Library → Notes","Написать":"Write","Строение клетки":"Cell structure","Биология · конспект":"Biology · notes","Текст":"Text","Ядро":"Nucleus","Хранит ДНК":"Stores DNA","Мембрана":"Membrane","Отделяет клетку":"Encloses the cell","Добавить фото":"Add photo","Схема клетки":"Cell diagram","Пример заметки с фото":"Example with a photo","Выбрать фото":"Choose photo","Подпись":"Caption","Рисунок из тетради":"Notebook drawing","Экспорт в PDF":"Export to PDF","Конспект.pdf":"Class notes.pdf","Из меню текстовой заметки":"From the text note menu","PDF сохранён":"PDF saved","Формат":"Format","Поделиться PDF":"Share PDF","Оценки":"Grades","Успехи и LessNotes":"Progress and LessNotes","Что нужно для девятки?":"What gets you to a 9?","Оценки 8 и 9 с одинаковым весом дают в среднем 8,5. Поставь цель и посмотри, как одна десятка изменит среднее. В профиле есть шкалы на 5 и 10 баллов.":"An 8 and a 9 with equal weight average 8.5. Set a goal and see how a 10 changes your average. Choose a 5- or 10-point scale in your profile.","Успехи · LessNotes":"Progress · LessNotes","Журнал":"Gradebook","Алгебра · средний балл":"Algebra · average","Устно":"Oral","Письменно":"Written","Цель":"Goal","Прогноз по алгебре":"Algebra forecast","Нужно":"Needed","Если 10":"With a 10","Алгебра · пример расчёта":"Algebra · sample calculation","Цель достигнута":"Goal reached","Среднее":"Average","Сигналы":"Alerts","AlarmLess и LessUpdate":"AlarmLess and LessUpdate","От подъёма до домашки":"From wake-up to homework","Поставь будильник, включи тихий режим на уроке и отложи напоминание о задании. Точность сигналов и показ Live Update зависят от версии Android и разрешений.":"Set an alarm, use quiet mode in class and snooze an assignment reminder. Alarm timing and Live Update availability depend on your Android version and permissions.","Будильники · Уведомления":"Alarms · Notifications","Утро":"Morning","Будильник · AlarmLess":"Alarm · AlarmLess","Подъём":"Wake-up","Повтор":"Repeat","По будням":"Weekdays","Будильник":"Alarm","Включён":"On","Биология · до звонка":"Biology · until the bell","Тихий режим":"Quiet mode","Вечер":"Evening","Домашнее задание":"Homework","Напоминание":"Reminder","Отложить":"Snooze","На 30 мин":"For 30 min","Виджет":"Widget","Главный экран Android":"Android home screen","Таймер без входа в Lesson":"See the timer without opening Lesson","Закрепи виджет расписания на главном экране Android. С разрешения лаунчера он будет показывать урок и отсчёт, а на перемене переключится на следующее занятие.":"Pin the timetable widget to your Android home screen. If your launcher allows it, the widget shows the lesson and countdown, then switches to the next lesson during the break.","Главный экран Android → Виджеты → Lesson":"Android home screen → Widgets → Lesson","Настроить":"Set up","Виджет Lesson":"Lesson widget","Блоки и размер":"Blocks and size","Настройка":"Setup","Таймер":"Timer","Показывать":"Show","Счётчик уроков":"Lesson count","Размер":"Size","Компактный":"Compact","Биология · до конца урока":"Biology · until class ends","Сейчас урок":"Class is on","1 из 4":"1 of 4","На перемене":"During break","Алгебра · до начала урока":"Algebra · until class starts","Следующий урок":"Next lesson","Настройки":"Settings","Виджеты и данные":"Widgets and data","Сначала самое нужное":"Start with the essentials","Выбери тему и язык, вынеси расписание на главный экран Android. Перед обновлением можно сохранить резервную копию учебных записей и потом восстановить их.":"Pick a theme and language, and add your timetable to the Android home screen. Before updating, back up your school records so you can restore them later.","Настройки → Обновления":"Settings → Updates","Оформление · профиль":"Appearance · profile","Акцент":"Accent","Зелёный":"Green","Язык":"Language","5 или 10":"5 or 10","Каб. 204":"Rm. 204","Данные":"Data","Резервная копия":"Backup","Офлайн":"Offline","Копия":"Backup","Сохранить":"Save","Из файла":"From file","Восстановить":"Restore","Обновления":"Updates","Проверить":"Check","Данные и резервные копии":"Data and backups","Перенеси записи на новый телефон":"Move your records to a new phone","Сохрани текущую копию перед восстановлением. Lesson покажет, что в выбранном файле, и заменит учебные данные только после подтверждения. Для последней замены есть отмена.":"Save your current backup before restoring. Lesson previews the chosen file and only replaces your school data after you confirm. You can undo the last replacement.","Настройки → Данные и резервные копии":"Settings → Data and backups","Копия Lesson":"Lesson backup","Сохранить резервную копию":"Save a backup","Пароль":"Password","Не менее 8 знаков":"8+ characters","Восстановить копию?":"Restore backup?","Предпросмотр учебных данных":"Preview school data","Нужно подтвердить":"Confirmation required","Уроки":"Lessons","Домашние":"Homework","Заменить данные":"Replace data","Копия восстановлена":"Backup restored","Данные из выбранного файла":"Data from the selected file","Учебные данные":"School data","Заменены":"Replaced","Последняя замена":"Last replacement","Можно отменить":"Can be undone","Версия и журнал изменений":"Version and changelog","Что нового в Lesson?":"What's new in Lesson?","Посмотри установленную версию и примечания к ней. По кнопке Lesson проверяет GitHub; доступный совместимый пакет можно установить с подтверждением в Android.":"See your installed version and its release notes. Tap to check GitHub, then confirm in Android to install an available compatible update.","Версия":"Version","Установленная версия":"Installed version","Проверить обновления":"Check for updates","Проверяем GitHub…":"Checking GitHub…","Ручная проверка":"Manual check","Нужен интернет":"Internet required","Выпуски Lesson":"Lesson releases","Статус":"Status","Что нового":"What's new","Примечания к установленной версии":"Notes for your installed version","Чтение":"Reading","Прямо в Lesson":"In Lesson","Расписание на запястье":"Your timetable on your wrist","Без телефона доступно последнее принятое расписание. Для синхронизации и заметок нужна связь с телефоном. Bluetooth этой версии ещё не проверен на реальном браслете.":"The last synced timetable is available without your phone. Sync and notes require a phone connection. Bluetooth in this version hasn't been tested on a physical band.","Меню → LessWear → Браслет":"Menu → LessWear → Band","До":"Until","Далее":"Up next","Последнее расписание":"Last synced timetable","Без телефона":"Without your phone","Предмет":"Subject","Конец":"Ends","Связь":"Connection","Для обмена нужен телефон":"Phone required to sync","Передача":"Transfer","Тема и язык":"Theme and language","С телефона":"From the phone","При связи":"When connected","+30 мин":"+30 min","09:55 · Алгебра":"09:55 · Algebra","1 из 4 · Алгебра":"1 of 4 · Algebra","10:50 · отменён":"10:50 · canceled","3 домашних":"3 tasks","5 мин + 10 мин":"5 min + 10 min","8 × 3 / 2 = 12 см²":"8 × 3 / 2 = 12 cm²","8 см × 3 см":"8 cm × 3 cm","h = 5 см":"h = 5 cm","Английский":"English","Версия приложения":"App version","Вершина (0; −4)":"Vertex (0, −4)","Внешняя мембрана":"Outer membrane","Выбери режим":"Choose a mode","Выйти из режима":"Exit Class mode","Жест":"Gesture","Дальше: алгебра":"Next: Algebra","Три свайпа вверх":"Swipe up three times","Геометрия · 27":"Geometry · 27","Геометрия · 42":"Geometry · 42","График функции":"Function graph","Дальше · Алгебра":"Next · Algebra","До 09:45":"Until 09:45","До перемены 09:45":"Break at 09:45","Добавить 1":"Add 1","Добавлено":"Added","Если получишь 10":"If you get 10","Задать вопрос":"Ask a question","Кабинет 204":"Room 204","Кабинет 205":"Room 205","Кабинет 312":"Room 312","Книжная полка":"Bookshelf","Корни: −2 и 2":"Roots: −2 and 2","Литература.txt":"Literature.txt","Медиана · стр. 27":"Median · p. 27","Новая цель":"New goal","Отменить урок 3":"Cancel period 3","Оформление":"Appearance","Показать таймер":"Show timer","Помощник урока":"Class assistant","Почему делим":"Why divide","Проверяем GitHub":"Checking GitHub","РАСПИСАНИЕ":"SCHEDULE","Раздели на два":"Divide by two","Режим урока доступен":"Class mode is ready","Средний балл":"Average grade","Страница 27":"Page 27","Телефон":"Phone","Уравнение":"Equation","Файл копии":"Backup file","Читать в Lesson":"Read in Lesson","Экспорт":"Export","Ядро хранит ДНК.":"Nucleus stores DNA.","минут":"minutes","на два?":"by two?","стр. 42, № 7 ↗":"p. 42, #7 ↗","треугольника?":"of a triangle?","через 2 дня":"in 2 days"} : null;
  const tr = value => {
    if(!en || typeof value !== 'string')return value;
    if(Object.hasOwn(enWords,value))return enWords[value];
    return value.replace(/^(-?\d+),(\d+)$/,'$1.$2').replace(/№\s*/g,'#');
  };
  // Keep the installed-version walkthrough aligned with the actual Android CTA.
  const demoVersion=document.querySelector('[data-download]')?.getAttribute('href')
    ?.match(/\/releases\/download\/v(\d+(?:\.\d+)+)\//)?.[1]||'9.16';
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
    {"id":"focus","section":"day","label":"Режим урока","eyebrow":"Полноэкранный таймер","title":"Осталось 32 минуты","description":"В режиме урока видны таймер и следующий предмет. Чтобы вернуться к расписанию, трижды свайпни вверх и выбери выход в меню быстрого доступа.","route":"Сегодня → Режим урока","visual":"focus","steps":[{"button":"Открыть режим","title":"32:36","subtitle":"Биология · урок 1","badge":"До звонка","rows":[{"key":"Дальше","value":"Алгебра","status":"green"},{"key":"Перемена","value":"09:45–09:55"}]},{"button":"Выйти","title":"Сегодня","subtitle":"Расписание рядом","badge":"09:12","rows":[{"key":"Жест","value":"Три свайпа вверх"},{"key":"Действие","value":"Выйти из режима урока"},{"key":"Сейчас","value":"Биология · 204"},{"key":"Потом","value":"Алгебра · 312"}]},{"button":"Вернуться","title":"32:22","subtitle":"Биология · урок 1","badge":"Таймер продолжается","rows":[{"key":"Действие","value":"Вернуться в режим урока","status":"green"},{"key":"До перемены","value":"09:45"}]}]},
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
    {"id":"updates","section":"device","label":"Обновления","eyebrow":"Версия и журнал изменений","title":"Что нового в Lesson?","description":"Посмотри установленную версию и примечания к ней. По кнопке Lesson проверяет GitHub; доступный совместимый пакет можно установить с подтверждением в Android.","route":"Настройки → Обновления","visual":"updates","steps":[{"button":"Версия","title":"Lesson "+demoVersion,"subtitle":"Установленная версия","badge":"Android","rows":[{"key":"Источник","value":"GitHub"},{"key":"Действие","value":"Проверить обновления","status":"green"}]},{"button":"Проверить","title":"Проверяем GitHub…","subtitle":"Ручная проверка","badge":"Нужен интернет","rows":[{"key":"Запрос","value":"Выпуски Lesson"},{"key":"Статус","value":"Проверка","status":"warm"}]},{"button":"Что нового","title":(en?"What's new in ":"Что нового в ")+demoVersion,"subtitle":"Примечания к установленной версии","badge":"Журнал","rows":[{"key":"Версия","value":demoVersion,"status":"green"},{"key":"Чтение","value":"Прямо в Lesson"}]}]},
    {"id":"wear","label":"LessWear","eyebrow":"Xiaomi Smart Band 9 Pro CN","title":"Расписание на запястье","description":"Без телефона доступно последнее принятое расписание. Для синхронизации и заметок нужна связь с телефоном. Bluetooth этой версии ещё не проверен на реальном браслете.","route":"Меню → LessWear → Браслет","visual":"wear","steps":[{"button":"Урок","title":"32:36","subtitle":"Биология · до звонка","badge":"Каб. 204","rows":[{"key":"Сейчас","value":"Биология","status":"green"},{"key":"До","value":"09:45"},{"key":"Далее","value":"Алгебра"}]},{"button":"Офлайн","title":"09:55","subtitle":"Последнее расписание","badge":"Без телефона","rows":[{"key":"Предмет","value":"Алгебра","status":"green"},{"key":"Кабинет","value":"312"},{"key":"Конец","value":"10:40"}]},{"button":"Связь","title":"LessWear","subtitle":"Для обмена нужен телефон","badge":"Bluetooth","rows":[{"key":"Расписание","value":"Передача"},{"key":"Тема и язык","value":"С телефона"},{"key":"Заметки","value":"При связи","status":"warm"}]}],"section":"device"}
  ];
  const q = selector => gallery.querySelector(selector);
  const art = q('.fg-artwork');
  const topicButtons = [...gallery.querySelectorAll('[data-topic]')];
  const topicRow=topicButtons[0].parentElement;
  const topicInk=document.createElement('span');
  topicInk.className='fg-topic-ink';topicInk.setAttribute('aria-hidden','true');
  topicRow.append(topicInk);
  let inkFrame=0,wantSpring=false,inkMotion=null,inkTarget=null;
  function placeInk(spring){
    const active=topicButtons.find(b=>b.getAttribute('aria-pressed')==='true');
    if(!active||!active.offsetWidth||!topicRow.clientWidth)return;
    const root=topicRow.getBoundingClientRect(),box=active.getBoundingClientRect();
    const range=document.createRange();range.selectNodeContents(active);
    const label=range.getBoundingClientRect();
    const left=Math.max(box.left+3,label.left-3,root.left);
    const right=Math.min(box.right-3,label.right+3,root.right);
    const target={x:left-root.left,y:box.bottom-root.top-1,w:Math.max(2,right-left)};
    if(inkTarget&&Math.abs(target.x-inkTarget.x)+Math.abs(target.y-inkTarget.y)+Math.abs(target.w-inkTarget.w)<.2)return;
    const from=topicInk.getBoundingClientRect(), hadInk=!!inkTarget;
    inkTarget=target;
    inkMotion?.cancel();inkMotion=null;
    topicInk.style.width=target.w.toFixed(2)+'px';
    topicInk.style.translate=target.x.toFixed(2)+'px '+target.y.toFixed(2)+'px';
    topicRow.setAttribute('data-ink','');
    if(!spring||!hadInk||reduce.matches||shaderContrast.matches||!topicInk.animate)return;
    const dx=from.left-root.left-target.x,dy=from.top-root.top-target.y;
    const width=from.width/target.w;
    const bounce=clamp(-dx*.065,-4.5,4.5);
    inkMotion=topicInk.animate([
      {transform:'translate3d('+dx.toFixed(2)+'px,'+dy.toFixed(2)+'px,0) scaleX('+width.toFixed(3)+')',easing:'cubic-bezier(.19,.72,.25,1)'},
      {transform:'translate3d('+bounce.toFixed(2)+'px,0,0) scaleX(1.026)',offset:.72,easing:'ease-out'},
      {transform:'translate3d(0,0,0) scaleX(1)'}
    ],{duration:316});
  }
  function queueInk(spring=false){
    wantSpring ||= spring;
    if(!inkFrame)inkFrame=requestAnimationFrame(()=>{
      inkFrame=0;
      const bounce=wantSpring;wantSpring=false;
      placeInk(bounce);
    });
  }
  q('[data-fg-total]').textContent=' / '+examples.length;
  q('[data-topic-total]').textContent=String(examples.length);
  const stepButtons = [...gallery.querySelectorAll('[data-step]')];
  const reduce = matchMedia('(prefers-reduced-motion: reduce)');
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
  const escapeText = text => String(text).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
  const text = (s,x,y,size=18,color=pale,anchor='middle',bold=false) => {
    const value=tr(s);
    const origin=value!==s?' data-fg-word="'+escapeText(s)+'"':'';
    return `<text x="${x}" y="${y}" font-size="${size}" text-anchor="${anchor}" fill="${color}" class="${bold?'fg-bold':''}"${origin}>${escapeText(value)}</text>`;
  };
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
        (n===0?group(rect(61,130,178,65,14,leaf)+title(demoVersion,150,174,38,ink)+text('Версия приложения',150,235,16,sub),'fg-slot'):
          n===1?group(ring(150,176,48,69)+path('M150 153v45m-14-16 14 16 14-16',lime,4)+text('Проверяем GitHub',150,263,16,pale),'fg-pop'):
            group(rect(61,121,178,122,14,paper)+title('Что нового',150,158,22,ink)+
              (demoVersion==='9.16'?
                text(en?'New splash screen':'Новая заставка',150,193,15,ink)+text(en?'Menu: 3 swipes ↑':'Меню: 3 свайпа ↑',150,217,15,ink):
                title(demoVersion,150,213,30,ink))+text('Читать в Lesson',150,273,16,lime),'fg-page'));
    },
    focus(n,s) {
      return block(31,48,238,246,44,paint('glass'))+
        path('M78 44h143m-4 254H82','#697961',1.8)+
        title(n===1?'Сегодня':'Биология',150,94,23,pale)+
        (n===1?group(rect(50,121,200,46,10,leaf)+title('09:00 · 204',150,151,20,ink)+
          rect(50,182,200,38,10,'#364530')+title('09:55 · Алгебра',150,208,17,pale)+text('Режим урока доступен',150,265,14,lime),'fg-slot'):
          group(ring(150,180,66,n===0?72:71)+title(s.title,150,181,34,lime)+text('До звонка',150,214,16,sub)+
            text(n===0?'Дальше: алгебра':'До перемены 09:45',150,273,16,pale),'fg-pop'));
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
        (n===1?group(rect(49,204,202,48,14,ink)+title('3x + 6 = 18',150,236,23,lime),'fg-slot')+group(rect(35,122,228,3,1.5,'#dfffbe'),'fg-scan'):'') :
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
        group(title(['Дневник','Проверка','Добавлено'][n],58,85,23,ink,'start')+
        rect(49,111,202,70,9,n?'#b5e48a':'#dcebbf','#668944',1.6)+
        title('Геометрия',62,137,19,ink,'start')+text('стр. 42, № 7',62,164,18,ink,'start')+
        (n?circle(228,135,14,ink)+mark(228,135,lime):'')+
        (done?group(circle(150,228,27,ink)+path('M136 228l10 10 19-22',lime,5,'none','fg-draw')+title('1 задание',150,281,18,ink),'fg-pop'):
          title('История',62,212,18,ink,'start')+text('§ 9',62,237,17,ink,'start')+
          (draft?rect(216,197,22,22,5,'none','#537043',2)+rect(85,253,130,33,16,ink)+title('Добавить 1',150,275,16,lime):'')),'fg-diary-illustration')+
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

  // A single carousel of physical objects. Only the visible arc enters the DOM.
  const section=gallery.closest('#features'), stage=q('.fg-stop'), track=q('.fg-journey');
  const proscenium=q('.fg-stage');
  for(const edge of ['left','right','top','bottom']){
    const veil=document.createElement('i');
    veil.className='fg-edge-veil';veil.dataset.edge=edge;
    veil.setAttribute('aria-hidden','true');proscenium.append(veil);
  }
  const modelCanvas=q('[data-mesh-canvas]'), inspectButton=q('[data-mesh-inspect]'), inspectHint=q('[data-mesh-hint]');
  const shaderContrast=matchMedia('(forced-colors: active)');
  let drawMesh=null, meshTried=false, meshInView=typeof IntersectionObserver==='undefined';
  let meshOn=false, meshH=1, meshPixelRatio=1, meshHandheld=false, inspecting=false, inspectYaw=0, inspectDrag=null;
  let meshFrame=null, meshQualityTimer=0, meshQuietAt=0, qualityFrame=0, bufferDensity=1;
  let inspectMoved=false;
  // Sharp static/inspection frames use the real device density where the pixel budget allows.
  // Native scrolling uses a smaller backbuffer, then redraws just once at rest.
  function stopQualityTimer(){
    clearTimeout(meshQualityTimer);cancelAnimationFrame(qualityFrame);
    qualityFrame=meshQualityTimer=0;meshFrame=null;
  }
  function meshDensity(working){
    const area=Math.max(1,width*meshH);
    const limit=meshHandheld?(working?570000:1650000):(working?1150000:2700000);
    const target=working?Math.min(meshPixelRatio,meshHandheld?1.8:1.75):
      Math.min(3.25,Math.max(1.28,meshPixelRatio));
    return Math.max(1,Math.min(target,Math.sqrt(limit/area)));
  }
  function redrawWhenQuiet(){
    meshQualityTimer=0;
    if(!meshFrame||!meshOn||document.hidden||qualityFrame)return;
    // A delayed timer can run just before the next input sample. Let native
    // scrolling and the snap animation update their state before resizing GL.
    qualityFrame=requestAnimationFrame(restoreDensity);
  }
  function restoreDensity(){
    qualityFrame=0;
    if(!meshFrame||!meshOn||!drawMesh||!meshInView||document.hidden)return;
    if(touchHeld)return;
    const moving=animation||modelFrame||cardFrame||bookTurn||scrollFrame||snapTimer||snapFrame||inspectDrag?.moved||contact?.drag;
    const left=Math.max(moving?90:0,meshQuietAt-performance.now());
    if(left>0){meshQualityTimer=setTimeout(redrawWhenQuiet,Math.ceil(left));return;}
    const {items,w,h}=meshFrame;meshFrame=null;
    try{
      const density=meshDensity(false);
      if(drawMesh.drawScene(items,w,h,density)===false)readyMesh(false);
      else bufferDensity=density;
    }catch(_){abandonMesh();}
  }
  function abandonMesh(){
    drawMesh?.dispose();drawMesh=null;readyMesh(false);resetInspect();inspectUi();
  }
  const readyMesh=(show)=>{
    if(!show)stopQualityTimer();
    if(meshOn===show)return;
    meshOn=show;
    art.toggleAttribute('data-mesh-ready',show);
    if(!show && expanded && examples[current].id==='geometry')geometryView?.vector();
  };
  function rotationHelp(button,show){
    if(show){
      button.setAttribute('aria-describedby',inspectHint.id);
      button.setAttribute('aria-keyshortcuts','ArrowLeft ArrowRight Home End');
    }else{
      button.removeAttribute('aria-describedby');
      button.removeAttribute('aria-keyshortcuts');
    }
  }
  function inspectUi(){
    if(!inspectButton)return;
    inspectButton.hidden=!drawMesh||!expanded||live||!!activeCockpit||calm()||shaderContrast.matches;
    inspectButton.setAttribute('aria-pressed',String(inspecting));
    inspectButton.textContent=inspecting?(en?'Back to demo':'К демонстрации'):(en?'Rotate model':'Повернуть модель');
    inspectHint.hidden=!inspecting||inspectButton.hidden;
    steps.hidden=!expanded||live||inspecting;
    rotationHelp(inspectButton,inspecting);
    gallery.toggleAttribute('data-inspecting',inspecting);
  }
  function resetInspect(){
    if(!inspecting)return;
    inspecting=false;inspectDrag=null;inspectYaw=0;inspectMoved=false;inspectUi();
  }
  function ensureMesh(){
    if(meshTried)return drawMesh;
    if(!modelCanvas||!meshInView||calm()||shaderContrast.matches||document.hidden)return null;
    meshTried=true;
    try{drawMesh=window.LessonMeshes?.create(modelCanvas)||null;}catch(_){drawMesh=null;}
    inspectUi();
    return drawMesh;
  }
  function displayMesh(items,mix=1,retainResolution=false) {
    if(!modelCanvas||!meshInView||calm()||shaderContrast.matches||document.hidden||!items.length||width<50||meshH<50){
      readyMesh(false);paintCockpit(null);return;
    }
    if(!ensureMesh()){readyMesh(false);paintCockpit(null);inspectUi();return;}
    try{
      const now=performance.now();
      // Only the quiet callback upgrades a moving buffer. A delayed snap
      // must not allocate a full-resolution canvas for a single frame.
      const moving=!!meshFrame || now-lastScroll<155 || !!animation || !!modelFrame || !!cardFrame || !!trySession?.sweeping || touchHeld || !!inspectDrag?.moved || !!contact?.drag ||
        gallery.dataset.motion==='opening'||gallery.dataset.motion==='closing';
      // Cursor/key micro-motion reuses the current backbuffer instead of
      // resizing it on hover and again at rest. A pre-existing quality
      // upgrade from opening/scrolling gets only the latest pose.
      const reuse=(retainResolution||!!bookTurn)&&meshOn;
      const density=reuse?bufferDensity:meshDensity(moving);
      if(drawMesh.drawScene(items,width,meshH,density)===false){readyMesh(false);paintCockpit(null);return;}
      bufferDensity=density;
      if(reuse?!!meshFrame:moving){
        meshFrame={items,w:width,h:meshH};meshQuietAt=now+225;
        if(!meshQualityTimer&&!qualityFrame)meshQualityTimer=setTimeout(redrawWhenQuiet,225);
      }else stopQualityTimer();
      readyMesh(true);
      if(trySession)paintCockpit(items.find(x=>x.id===trySession.id));
      const blend=mix.toFixed(3);
      if(art.style.getPropertyValue('--mesh-blend')!==blend)art.style.setProperty('--mesh-blend',blend);
    }catch(_){abandonMesh();}
  }
  if(modelCanvas){
    modelCanvas.addEventListener('webglcontextlost',event=>{
      event.preventDefault();drawMesh?.dispose();drawMesh=null;readyMesh(false);if(bookTurn)finishBook(bookTurn);resetInspect();inspectUi();layout();
    });
    modelCanvas.addEventListener('webglcontextrestored',()=>{drawMesh=null;meshTried=false;layout();});
    if(typeof IntersectionObserver!=='undefined')new IntersectionObserver(([entry])=>{
      meshInView=entry.isIntersecting;
      if(!meshInView){resetLook();stopLiveMotion();if(bookTurn)finishBook(bookTurn);}
      if(live&&meshInView&&!gallery.hasAttribute('data-live-model'))layout();else compose();
    },{rootMargin:'260px'}).observe(proscenium);
  }
  shaderContrast.addEventListener?.('change',()=>{if(bookTurn&&shaderContrast.matches)finishBook(bookTurn);resetInspect();inspectUi();layout();});
  const play=q('[data-fg-play]'), back=q('[data-fg-back]'), calcMode=q('[data-calc-mode]');
  const host=q('.fg-live-calculator'), turns=q('.fg-turns'), steps=q('.fg-controls');
  let groupIds=examples.map((_,i)=>i), topic='all', current=0, step=0;
  let expanded=false, live=false, playTimer=null, remaining=0;
  let span=1, width=1, size=1, lens=1, previousY=0, origin=0;
  let cursor=0, raw=0, zoom=0, scrollFrame=0, snapTimer=0, snapFrame=0, dragFrame=0, animation=0;
  let leanSpeed=0, openingArc=0, pendingCalc=false, lastTitle=0, titleTween=null;
  let openedAt=-Infinity, lastBeat=null, stageBridge=null;
  const pose=examples.map((item,i)=>({
    lift: .037*Math.sin((i%7)*2.3),
    roll: Math.sin(i*9.2-.8)*8.3-2.4,
    yaw: Math.sin(i*2.7)*7-5.5,
    pitch: Math.cos(i*1.4)*7.4-4.6,
    arc: ['geometry','wear','alerts','grades','aiModels','backup'].includes(item.id)?1.12:.87
  }));
  let lastScroll=-Infinity, liveGeometry=null, laidOut=false;
  let geometryView=null, geometryOrigin=null, geometryPose=null, focusPose=null;
  let modelFrame=0, liveNudge=0, liveUntil=0, manualTry=false, trySession=null;
  const fineLook=matchMedia('(hover:hover) and (pointer:fine)');
  let focusedItem=null, lookPointer=null, lookBounds=null, lookYaw=0, lookPitch=0;
  let lookTargetYaw=0, lookTargetPitch=0, lookSpeedYaw=0, lookSpeedPitch=0, lookTime=null;
  let slowLookFrames=0, pauseLook=false;
  const cockpit=window.LessonCockpit;
  let activeCockpit=null, cardTurn=null, cardFrame=0, cardAngle=0;
  let bookTurn=null, bookFrame=0, bookAngle=0, bookFraming=null;
  const cockpitLayer=document.createElement('div');
  cockpitLayer.className='fg-cockpit-layer';cockpitLayer.hidden=true;
  art.append(cockpitLayer);
  const tryPanel=document.createElement('section');
  tryPanel.className='fg-cockpit-plane';
  tryPanel.dataset.cockpitSlot='main';tryPanel.tabIndex=-1;
  tryPanel.setAttribute('aria-label',en?'Interactive example':'Интерактивный пример');
  for(const k of ['pointerdown','focusin','input'])cockpitLayer.addEventListener(k,stop,{passive:true});
  function setTryVisible(visible){
    cockpitLayer.hidden=!visible;
    gallery.toggleAttribute('data-try-active',visible);
    q('.fg-steps').hidden=visible;
  }
  function disposeTry(){
    if(!trySession)return;
    stopCardTurn(false);resetBook();
    cancelAnimationFrame(trySession.sweepFrame);
    const old=trySession;trySession=null;
    if(old.geometryFrame)cancelAnimationFrame(old.geometryFrame);
    old.control.abort();
    try{if(typeof old.cleanup==='function')old.cleanup();}catch(_){}
    tryPanel.replaceChildren();cockpitLayer.replaceChildren();
    setTryVisible(false);
    gallery.removeAttribute('data-cockpit-mode');
  }
  function prepareCockpit(id,manual){
    const spec=manual?cockpit?.definition(id,innerWidth,innerHeight-52):null;
    activeCockpit=spec?{id,spec}:null;
    gallery.toggleAttribute('data-cockpit-open',!!spec);
    gallery.toggleAttribute('data-cockpit-side',!!spec?.side);
  }
  function adaptCockpit(){
    if(!activeCockpit||!expanded)return;
    const old=activeCockpit;
    const spec=cockpit.definition(old.id,width,meshH);
    if(!spec||spec===old.spec)return;
    old.spec=spec;
    gallery.toggleAttribute('data-cockpit-side',!!spec.side);
    if(trySession&&trySession.id===old.id){
      trySession.spec=spec;
      for(const p of trySession.planes){
        p.def=spec[p.element.dataset.cockpitSlot]||p.def;p.dimensionKey=null;
      }
    }
  }
  function attachPlane(session,name,target,wrapped=false){
    const def=session.spec[name];
    if(!def?.origin)return null;
    const element=wrapped?document.createElement('div'):target;
    element.classList.add('fg-cockpit-plane');
    element.dataset.cockpitSlot=name;
    element.dataset.cockpitFinish=def.finish||'glass';
    if(wrapped)element.append(target);
    if(wrapped)cockpitLayer.append(element);
    session.planes.push({def,element,dimensionKey:null,width:0,height:0,transform:''});
    return element;
  }
  const sweepOffset=(def,p)=>def?.sweep?def.sweep[0]+(def.sweep[1]-def.sweep[0])*p:0;
  function sweepPlane(def,p){
    if(!def.sweep)return def;
    const [x,y,z]=def.origin;
    return {...def,origin:[x,y+sweepOffset(def,p),z]};
  }
  function diaryMotion(session,name,options){
    if(trySession!==session||session.control.signal.aborted||!expanded)return false;
    if(name==='diarySpan'&&session.sweepPose){
      const {item,def}=session.sweepPose;
      const middle=p=>{const box=sweepPlane(def,p);
        return cockpit.point(item,box.origin.map((n,i)=>n+(box.right[i]+box.down[i])*.5));};
      return Math.max(1,middle(1)[1]-middle(0)[1]);
    }
    if(name!=='diarySweep'||!Number.isFinite(options?.position))return false;
    session.scanPosition=clamp(options.position,0,1);
    if(options.active&&!session.sweeping)resetLook();
    session.sweeping=!!options.active;
    if(session.sweepFrame)return true;
    session.sweepFrame=requestAnimationFrame(()=>{
      session.sweepFrame=0;
      if(trySession!==session||!expanded)return;
      if(meshOn&&focusedItem)displayMesh([withLook(focusedItem)]);
      else paintCockpit(null);
    });
    return true;
  }
  function paintCockpit(item){
    const session=trySession;
    if(!session||cockpitLayer.hidden||!expanded||!(width>0&&meshH>0))return;
    const mode=meshOn&&item?'webgl':'flat';
    attr(gallery,'data-cockpit-mode',mode);
    const flatten=def=>{
      const s=Math.sign(session.spec.main.right[0])||1;
      return cockpit.frontRect({...def,origin:[def.origin[0]*s,def.origin[1],0],reference:null});
    };
    if(mode==='flat'){
      const spec={side:session.spec.side};
      for(const [name,def] of Object.entries(session.spec))if(def?.origin)spec[name]=flatten(def);
      item=cockpit.flat(spec,width,meshH,session.id);
    }
    for(const render of session.planes){
      if(render.def.flatOnly&&mode!=='flat'){render.element.hidden=true;continue;}
      const base=mode==='flat'?flatten(render.def):render.def;
      if(base.sweep)session.sweepPose={item,def:base};
      const def=sweepPlane(base,session.scanPosition??0);
      const key=mode+':'+width+':'+meshH;
      if(key!==render.dimensionKey){
        const authoredW=def.width||280,authoredH=def.height||230;
        const view=cockpit.plane(item,def,authoredW,authoredH);
        if(!view){render.element.hidden=true;continue;}
        const [a,b,c,d]=view.corners;
        const span=(p,q)=>Math.hypot(q[0]-p[0],q[1]-p[1]);
        const projectedWidth=(span(a,b)+span(d,c))*.5;
        const projectedHeight=(span(a,d)+span(b,c))*.5;
        // Size the live DOM against the actual close-up in both directions.
        // Independent authored caps stretch tall screens and magnify already
        // composited text. Use one scale for both axes; only perspective can
        // then change proportions, and the browser lays out text near 1:1.
        const edgeLimit=meshHandheld?620:920;
        const planeScale=Math.max(28/Math.max(1,Math.min(projectedWidth,projectedHeight)),
          Math.min(1,edgeLimit/Math.max(1,projectedWidth,projectedHeight)));
        render.width=Math.max(1,Math.round(projectedWidth*planeScale));
        render.height=Math.max(1,Math.round(projectedHeight*planeScale));
        render.element.style.width=render.width+'px';
        render.element.style.height=render.height+'px';
        render.dimensionKey=key;
      }
      const view=cockpit.plane(item,def,render.width,render.height);
      const rect=view?.corners;
      if(!rect||rect.every(p=>p[0]<-3||p[0]>width+3||p[1]<-3||p[1]>meshH+3)){
        render.element.hidden=true;continue;
      }
      if(render.element.hidden)render.element.hidden=false;
      const transform='matrix3d('+view.matrix.join(',')+')';
      if(transform!==render.transform){render.element.style.transform=transform;render.transform=transform;}
    }
  }
  function illuminateGeometry(session,n){
    const target=[n===1?1:0,n===2?1:0];
    if(session.geometryFrame)cancelAnimationFrame(session.geometryFrame);
    const from=session.geometryInk||[0,0];
    if(calm()||!meshOn){session.geometryInk=target;compose();return;}
    const begun=performance.now();let progress=0, previous=begun;
    function paint(now){
      session.geometryFrame=0;
      if(trySession!==session||session.control.signal.aborted)return;
      progress=now-begun>=780?1:Math.min(1,progress+Math.max(1,Math.min(42,now-previous))/260);previous=now;
      const e=progress*progress*(3-2*progress);
      session.geometryInk=target.map((x,i)=>from[i]+(x-from[i])*e);
      compose();
      if(progress<1)session.geometryFrame=requestAnimationFrame(paint);
    }
    session.geometryFrame=requestAnimationFrame(paint);
  }
  function mountTry(){
    if(!manualTry||!expanded||live||trySession||!activeCockpit)return;
    const {id,spec}=activeCockpit;
    const registry=[window.LessonCockpitGeometry,window.LessonCockpitCamera,window.LessonTryStudy,window.LessonTryLife]
      .find(r=>r&&Object.hasOwn(r,id));
    const factory=registry?.[id];
    const calculator=id==='calc'&&window.LessonCalculator;
    if(!calculator&&typeof factory!=='function'){
      prepareCockpit(id,false);layout();return;
    }
    const control=new AbortController(),session={control,id,spec,planes:[]};
    trySession=session;
    try{
      if(calculator){
        const container=document.createElement('div');
        container.className='fg-cockpit-calc-host';
        cockpitLayer.append(container);
        const instrument=calculator.mount(container);
        if(!instrument)throw new Error('No calculator');
        instrument.dataset.cockpitInstrument=id;
        const shell=document.createElement('i');
        shell.className='lc-cockpit-outline';shell.setAttribute('aria-hidden','true');
        instrument.querySelector('.lc-shell').prepend(shell);
        attachPlane(session,'case',shell);
        attachPlane(session,'display',instrument.querySelector('.lc-screen'));
        attachPlane(session,'keypad',instrument.querySelector('.lc-pad'));
        session.cleanup=()=>calculator.unmount();
        instrument.addEventListener('click',giveKeyFeedback,{capture:true,passive:true,signal:control.signal});
        instrument.addEventListener('keydown',giveKeyFeedback,{capture:true,passive:true,signal:control.signal});
      }else{
        cockpitLayer.append(tryPanel);
        attachPlane(session,'main',tryPanel);
        tryPanel.setAttribute('aria-label',(en?'Interactive example: ':'Интерактивный пример: ')+tr(examples[current].label));
        session.cleanup=factory(tryPanel,Object.freeze({
          id,lang:en?'en':'ru',signal:control.signal,get step(){return step;},
          mount(name,element){
            if(trySession!==session||control.signal.aborted||!element||name==='main')return null;
            return attachPlane(session,name,element,true);
          },
          setStep(n){
            if(trySession!==session||![0,1,2].includes(n))return;
            showStep(n,false,true);
            if(id==='geometry')illuminateGeometry(session,n);
          },
          rotate({yaw=0,pitch=0}={}){if(trySession===session&&id==='geometry')geometryView?.rotate(yaw,pitch);},
          resetPose(){if(trySession===session&&id==='geometry')geometryView?.turn('reset');},
          motion(name,options){
            if(id==='scan')return diaryMotion(session,name,options);
            if(id==='cards'&&name==='cardFlip')return startCardTurn(session,options?.midpoint);
            if(id==='library'&&name==='openBook')return startBookOpen(session,options);
            return false;
          }
        }));
      }
      setTryVisible(true);
      paintCockpit(focusedItem&&withLook(focusedItem));
      if(calculator)cockpitLayer.querySelector('.lesscalc')?.focus({preventScroll:true});
      else tryPanel.focus({preventScroll:true});
    }catch(_){
      disposeTry();prepareCockpit(id,false);layout();
    }
  }
  let savedScroll=null, touchHeld=false, heldPageMoved=false, nativeDirty=false;
  let manualTarget=null, scrollIntent=null, activation=null;
  let contact=null, suppress=false, returnY=0, starting=location.hash==='#features';
  const mod=(n,count)=>((n%count)+count)%count;
  // Each slot attracts gently, but the exact midpoint is neutral. The
  // map stays monotonic (slope .58…1.42), including during reversal.
  const magTau=2*Math.PI, magPull=.42;
  const magnet=n=>n-magPull*Math.sin(magTau*n)/magTau;
  function magnetRaw(n){
    let x=n;
    for(let k=0;k<3;k++)x-=(magnet(x)-n)/(1-magPull*Math.cos(magTau*x));
    return x;
  }
  const clamp=(v,a,b)=>Math.max(a,Math.min(b,v));
  const at=n=>groupIds[mod(Math.round(n),groupIds.length)];
  const travel=()=>clamp(window.scrollY-origin,0,span);
  const nodes=new Map();
  // Cache the accent and label elements. Scroll changes the headline only on
  // selection boundaries; the detailed fallback is filled when motion stops.
  const fields=Object.fromEntries(['current','total','kind','name','title','caption','explain','path','rows','enter','live','open'].map(key=>[key,q('[data-fg-'+key+']')]));
  let visible=new Set();
  const attr=(node,name,value)=>{if(node.getAttribute(name)!==String(value))node.setAttribute(name,value);};
  const word=(key,value)=>{value=tr(value);if(fields[key].textContent!==value)fields[key].textContent=value;};
  const property=(name,value)=>{if(section.style.getPropertyValue(name)!==value)section.style.setProperty(name,value);};
  const calm=()=>reduce.matches;
  const ease=n=>n*n*(3-2*n);
  const smooth=(n,a,b)=>ease(clamp((n-a)/(b-a),0,1));
  const easeOut=n=>1-Math.pow(1-n,3);
  function phase(name){
    if(name!=='focused')resetInspect();
    const transition=name==='opening'||name==='closing';
    for(const arrow of gallery.querySelectorAll('[data-move]'))arrow.disabled=transition;
    fields.open.disabled=transition;
    if(name)attr(gallery,'data-motion',name);
    else gallery.removeAttribute('data-motion');
  }
  // The same vector node and lit platform remain on screen when the layout
  // switches between its sticky runway and normal detail. Measure the two
  // viewport centers only across that explicit edge, never in the tween.
  function captureStage(){
    if(calm())return null;
    const rect=(live&&!gallery.hasAttribute('data-live-model')?host:art).getBoundingClientRect();
    return {x:rect.left+rect.width/2,y:rect.top+rect.height/2,width:rect.width};
  }
  function resetStage(){
    if(!stageBridge)return;
    stageBridge=null;
    proscenium.style.translate='';art.style.translate='';
    gallery.removeAttribute('data-camera-bridge');
  }
  function paintStage(progress){
    if(!stageBridge)return;
    stageBridge.fade=1-progress;
    (stageBridge.modelOnly?art:proscenium).style.translate=(stageBridge.x*stageBridge.fade).toFixed(2)+'px '+(stageBridge.y*stageBridge.fade).toFixed(2)+'px';
  }
  function bridgeStage(before,modelOnly=false){
    resetStage();
    if(!before||calm())return;
    const after=captureStage();
    const x=before.x-after.x,y=before.y-after.y;
    if(Math.abs(x)+Math.abs(y)+Math.abs(before.width-after.width)<.5)return;
    stageBridge={x:modelOnly?clamp(x,-Math.min(16,width*.03),Math.min(16,width*.03)):x,y:modelOnly?clamp(y,-14,14):y,
      width:before.width,fade:1,modelOnly};
    gallery.setAttribute('data-camera-bridge','');
    paintStage(0);
  }
  function settleStage(duration=216){
    if(!stageBridge)return;
    const began=performance.now();
    function frame(now){
      const p=clamp((now-began)/duration,0,1);
      paintStage(ease(p));
      if(p<1)animation=requestAnimationFrame(frame);
      else {animation=0;resetStage();}
    }
    animation=requestAnimationFrame(frame);
  }
  function beat(phase){
    const face=nodes.get(current)?.firstElementChild||null;
    const id=examples[current].id;
    if(phase==='close')lastBeat=null;
    else{
      if(lastBeat?.face===face&&lastBeat.id===id&&lastBeat.step===step)return;
      lastBeat={face,id,step};
    }
    gallery.dispatchEvent(new CustomEvent('lesson:beat',{detail:{phase,id,step,face}}));
  }
  gallery.insertAdjacentHTML('afterbegin','<svg width="0" height="0" aria-hidden="true" style="position:absolute"><defs>'+defs+'</defs></svg>');
  function make(i) {
    const node=document.createElement('button');
    node.type='button';
    node.dataset.art=examples[i].id;
    node.dataset.feature=examples[i].id;
    node.addEventListener('click',event=>{
      if(suppress)return;
      if(expanded){
        if(inspecting){
          // A keyboard or single tap is a real alternative to dragging.
          // Ignore a synthetic click following a completed drag.
          if(current===i&&(!event.detail||!inspectMoved)){inspectYaw+=15;compose();}
          return;
        }
        if(current===i&&trySession&&!cockpitLayer.hidden){
          (trySession.id==='calc'?cockpitLayer.querySelector('.lesscalc'):tryPanel)?.focus({preventScroll:true});return;
        }
        // A quick second tap on the object does not change the slide while
        // it is opening; dedicated step controls can still advance at once.
        if(current===i && gallery.dataset.motion!=='opening' && performance.now()-openedAt>=140)showStep((step+1)%3);
        return;
      }
      stop();openObject(i);
    });
    nodes.set(i,node);
    return node;
  }
  function draw(node,i,n){
    if(node.dataset.drawn===String(n))return;
    const example=examples[i];
    // The object already has a bevel drawn into its vectors. A single face
    // avoids rasterizing two extra copies of every text, path and gradient.
    const picture=product[example.visual](n,example.steps[n]);
    node.innerHTML='<svg class="fg-face" viewBox="0 0 300 344" aria-hidden="true"><g class="fg-object">'+picture+'</g></svg>';
    node.dataset.drawn=n;
  }
  function focusedAim(i, yaw, pitch, roll){
    if(i!==current||(!expanded&&activeCockpit?.id!==examples[i].id))return {yaw,pitch,roll};
    const entry=focusPose||{yaw,pitch,roll};
    if(activeCockpit?.id===examples[i].id)return entry;
    const a=geometryOrigin&&geometryPose&&examples[i].id==='geometry' ? geometryPose : null;
    return a?{yaw:entry.yaw+a.yaw-geometryOrigin.yaw,
      pitch:clamp(entry.pitch+a.pitch-geometryOrigin.pitch,-61,61),roll:entry.roll}:entry;
  }
  function liveModel(retainResolution=false){
    if(!gallery.hasAttribute('data-live-model')){readyMesh(false);return;}
    const entry=focusPose||{yaw:-27,pitch:-9,roll:-5};
    displayMesh([{id:'calc',x:width*.5,y:meshH*.5,
      size:Math.min(width*.88,meshH*.86,entry.size?entry.size*1.16:meshH*.86),
      yaw:entry.yaw+lookYaw+liveNudge*3,
      pitch:entry.pitch+lookPitch-liveNudge*1.4,roll:entry.roll+liveNudge,alpha:1,depth:0,studio:.82}],1,retainResolution);
  }
  function hoverAvailable(){
    return fineLook.matches && expanded && !inspecting && !playTimer && !cardTurn && !bookTurn && !pauseLook &&
      gallery.dataset.motion==='focused' && examples[current].id!=='geometry' &&
      meshOn && meshInView && !document.hidden && !calm() && !shaderContrast.matches;
  }
  function stopCardTurn(complete){
    cancelAnimationFrame(cardFrame);cardFrame=0;cardAngle=0;
    const turn=cardTurn;cardTurn=null;
    gallery.removeAttribute('data-cockpit-flipping');
    cockpitLayer.removeAttribute('aria-busy');
    if(complete&&turn&&!turn.revealed&&trySession===turn.session&&!turn.session.control.signal.aborted)turn.midpoint();
  }
  function startCardTurn(session,midpoint){
    if(trySession!==session||typeof midpoint!=='function')return false;
    if(calm()||!meshOn){midpoint();return true;}
    if(!window.LessonMeshes?.cardFlip||!meshInView||document.hidden)return false;
    if(cardTurn)return true;
    holdLook();
    const turn={session,midpoint,hadFocus:cockpitLayer.contains(document.activeElement),revealed:false,last:performance.now(),elapsed:0};
    cardTurn=turn;
    gallery.setAttribute('data-cockpit-flipping','');cockpitLayer.setAttribute('aria-busy','true');
    function next(now){
      cardFrame=0;
      if(cardTurn!==turn||trySession!==session||session.control.signal.aborted||!expanded)return;
      if(!meshOn||!meshInView||calm()||document.hidden){stopCardTurn(true);compose();return;}
      // A delayed first RAF (busy renderer/software fallback) must not
      // skip the physical turnover entirely. Normal displays stay at 324ms.
      turn.elapsed+=clamp(now-turn.last,0,90);turn.last=now;
      const p=clamp(turn.elapsed/324,0,1);
      cardAngle=ease(p)*360;
      if(p>=.5&&!turn.revealed){turn.revealed=true;midpoint();}
      if(p<1)cardFrame=requestAnimationFrame(next);
      else{
        stopCardTurn(false);
        if(turn.hadFocus&&!cockpitLayer.contains(document.activeElement)&&trySession===session)tryPanel.focus({preventScroll:true});
      }
      if(focusedItem)displayMesh([withLook(focusedItem)]);
    }
    cardFrame=requestAnimationFrame(next);
    return true;
  }

  const bookHingeLimit=145;
  function resetBook(){
    if(bookTurn)clearTimeout(bookTurn.watchdog);
    cancelAnimationFrame(bookFrame);bookFrame=0;bookTurn=null;bookAngle=0;bookFraming=null;
    gallery.removeAttribute('data-book-opening');gallery.removeAttribute('data-book-opened');
    cockpitLayer.removeAttribute('aria-busy');
  }
  function validBook(turn){
    return trySession===turn.session&&!turn.session.control.signal.aborted&&expanded;
  }
  function finishBook(turn){
    if(bookTurn!==turn||!validBook(turn))return;
    clearTimeout(turn.watchdog);cancelAnimationFrame(bookFrame);bookFrame=0;
    bookAngle=bookHingeLimit;bookTurn=null;
    const sheet=turn.session.planes.find(p=>p.element.dataset.cockpitSlot==='paper');
    if(sheet)sheet.dimensionKey=null;
    gallery.removeAttribute('data-book-opening');gallery.setAttribute('data-book-opened','');
    cockpitLayer.removeAttribute('aria-busy');
    // Paint the final perspective before exposing/focusing the reading
    // surface. Never expose controls at a stale transform after resize.
    if(focusedItem&&meshOn&&meshInView&&!calm()&&!document.hidden)
      displayMesh([withLook(focusedItem)],1,true);
    else paintCockpit(null);
    if(!turn.midDone){turn.midDone=true;turn.midpoint?.();}
    if(validBook(turn))turn.complete();
  }
  function startBookOpen(session,options){
    if(trySession!==session||typeof options?.complete!=='function'||!expanded)return false;
    if(bookTurn||bookAngle===bookHingeLimit)return true;
    if(meshOn&&!window.LessonMeshes?.bookOpen&&!calm())return false;
    holdLook();
    const turn={session,complete:options.complete,midpoint:typeof options.midpoint==='function'?options.midpoint:null,
      midDone:false,last:null,elapsed:0,progress:0,started:performance.now(),watchdog:0};
    bookTurn=turn;
    if(!meshOn||!meshInView||calm()||shaderContrast.matches||document.hidden){
      finishBook(turn);return true;
    }
    gallery.setAttribute('data-book-opening','');cockpitLayer.setAttribute('aria-busy','true');
    // If the browser is badly starved, showing the final real page takes
    // precedence over making the visitor wait through every paint.
    turn.watchdog=setTimeout(()=>finishBook(turn),1350);
    function next(now){
      bookFrame=0;
      if(bookTurn!==turn||!validBook(turn))return;
      if(!meshOn||!meshInView||calm()||shaderContrast.matches||document.hidden){finishBook(turn);return;}
      const first=turn.last===null, dt=first?1000/60:now-turn.last;
      // A delayed first frame still shows the physical lift first. If
      // following frames arrive late, advance the real hinge toward the
      // deadline without skipping more than 30% of its timeline at once.
      turn.last=now;turn.elapsed+=clamp(dt,0,72);
      const wall=first?0:clamp((now-turn.started)/1160,0,turn.progress+.30);
      const p=turn.progress=clamp(Math.max(turn.elapsed/456,wall),0,1);
      if(p===1){finishBook(turn);return;}
      bookAngle=bookHingeLimit*ease(p);
      if(p>=.52&&!turn.midDone){turn.midDone=true;turn.midpoint?.();}
      if(bookTurn!==turn||!validBook(turn))return;
      bookFrame=requestAnimationFrame(next);
      if(focusedItem)displayMesh([withLook(focusedItem)],1,true);
    }
    bookFrame=requestAnimationFrame(next);
    return true;
  }
  // Tight conservative authored boxes, in the hardcover's own coordinates
  // before its −4° roll. The two groups are the real stationary body/spine
  // and lid ranges; no separate front overlay or synthetic cover.
  const bookLidBox=[-.283,.305,-.413,.413,.073,.100];
  const bookBodyBox=[-.532,.306,-.471,.433,-.248,.082];
  const bookReadingWing=[-.287,.306,-.413,.413,.048,.102];
  const bookTurnScale=Math.PI/180,bookRollCos=Math.cos(-4*bookTurnScale),bookRollSin=Math.sin(-4*bookTurnScale);
  function bookCorners(box,angle=0){
    const t=angle*bookTurnScale,c=Math.cos(t),s=Math.sin(t),out=[];
    for(let i=0;i<8;i++){
      const x=box[i&1],y=box[2+(i>>1&1)],z=box[4+(i>>2&1)];
      const u=-.282+(x+.282)*c-(z-.0773)*s,v=.0773+(x+.282)*s+(z-.0773)*c;
      out.push([.055+bookRollCos*u-bookRollSin*y,.016+bookRollSin*u+bookRollCos*y,.075+v]);
    }
    return out;
  }
  const bookBodyCorners=bookCorners(bookBodyBox),bookWingCorners=bookCorners(bookReadingWing);
  function bookFit(item,paper,angle,wide){
    const add=(v,d)=>v.map((n,i)=>n+d[i]),{origin,right,down}=paper;
    const page=[origin,add(origin,right),add(origin,down),add(add(origin,right),down)];
    const lid=bookCorners(bookLidBox,angle);
    const full=bookBodyCorners.concat(lid,page);
    // Keep all paper/hinge and the right cover edge in view even on
    // 320 CSS px; only the opened lid's outer left wing may leave a phone.
    const line=wide?full:bookWingCorners.concat(page,angle<18?lid:[]);
    const margin=Math.min(14,Math.max(7,width*.022),meshH*.035);
    const rot=cockpit.rotation(item);
    function projected(points){
      const focus=Math.min(.5,item.size/1100);
      let l=Infinity,r=-Infinity,t=Infinity,b=-Infinity;
      for(const [u,v,w] of points){
        const d=1-focus*(rot[2]*u+rot[5]*v+rot[8]*w);
        const x=item.x+item.size*(rot[0]*u+rot[3]*v+rot[6]*w)/d;
        const y=item.y-item.size*(rot[1]*u+rot[4]*v+rot[7]*w)/d;
        l=Math.min(l,x);r=Math.max(r,x);t=Math.min(t,y);b=Math.max(b,y);
      }
      return {l,r,t,b};
    }
    for(let n=0;n<3;n++){
      const x=projected(line),y=line===full?x:projected(full);
      const ratio=Math.min(1,(width-2*margin)/(x.r-x.l),(meshH-2*margin)/(y.b-y.t));
      if(ratio>.999)break;
      item.size*=ratio*.999;
    }
    const h=projected(line),v=line===full?h:projected(full);
    item.x+=clamp(0,margin-h.l,width-margin-h.r);
    item.y+=clamp(0,margin-v.t,meshH-margin-v.b);
    return item;
  }
  function bookCamera(item,yawNudge=0,pitchNudge=0){
    const paper=activeCockpit?.spec.paper;
    if(!paper)return item;
    if(bookFraming?.width!==width||bookFraming?.height!==meshH||bookFraming?.paper!==paper){
      const wide=width>=660&&width>meshH*1.18;
      const target={x:0,y:0,yaw:-8,pitch:-3,roll:1,
        size:Math.min(width*(wide?.74:1.55),meshH*(wide?.98:1.04),820)};
      const center=paper.origin.map((v,i)=>v+(paper.right[i]+paper.down[i])/2);
      const at=cockpit.point(target,center);
      target.x=width*(wide?.68:.54)-at[0];
      target.y=meshH*.49-at[1];
      bookFraming={width,height:meshH,paper,target,wide};
    }
    const q=bookFraming.target,k=smooth(bookAngle,0,bookHingeLimit*.72);
    const blend=(a,b)=>a+(b-a)*k;
    return bookFit({...item,x:blend(item.x,q.x),y:blend(item.y,q.y),size:blend(item.size,q.size),
      yaw:blend(item.yaw,q.yaw)+yawNudge,pitch:blend(item.pitch,q.pitch)+pitchNudge,
      roll:blend(item.roll,q.roll),bookOpen:bookAngle},paper,bookAngle,bookFraming.wide);
  }
  function holdLook(){
    lookPointer=null;lookTime=null;
    lookTargetYaw=lookYaw;lookTargetPitch=lookPitch;
    lookSpeedYaw=lookSpeedPitch=0;
  }
  function resetLook(){
    cancelAnimationFrame(modelFrame);
    modelFrame=0;lookBounds=null;lookYaw=lookPitch=liveNudge=liveUntil=0;
    slowLookFrames=0;pauseLook=false;holdLook();
  }
  function easeLook(timestamp){
    const dy=lookYaw-lookTargetYaw,dp=lookPitch-lookTargetPitch;
    if(Math.abs(dy)+Math.abs(dp)<.045&&Math.abs(lookSpeedYaw)+Math.abs(lookSpeedPitch)<.001){
      lookYaw=lookTargetYaw;lookPitch=lookTargetPitch;
      lookSpeedYaw=lookSpeedPitch=0;lookTime=null;
      return false;
    }
    // Exact critically damped spring: new cursor samples move the target,
    // not the current angle, velocity, or start time. Bound late frames so
    // a busy browser doesn't make a large one-frame catch-up.
    const elapsed=lookTime===null?1000/60:timestamp-lookTime;
    slowLookFrames=elapsed>95?slowLookFrames+1:0;
    if(slowLookFrames>=3){
      // Optional cursor feedback must not compete indefinitely with real
      // inputs on a severely stalled browser. Keep the current pose and
      // retry only after a fresh visit to the artwork, not on every event.
      holdLook();pauseLook=true;return false;
    }
    const dt=clamp(elapsed,0,34),w=.026;
    lookTime=timestamp;
    const decay=Math.exp(-w*dt),sy=lookSpeedYaw+w*dy,sp=lookSpeedPitch+w*dp;
    lookYaw=lookTargetYaw+(dy+sy*dt)*decay;
    lookPitch=lookTargetPitch+(dp+sp*dt)*decay;
    lookSpeedYaw=(lookSpeedYaw-w*sy*dt)*decay;
    lookSpeedPitch=(lookSpeedPitch-w*sp*dt)*decay;
    return true;
  }
  function withLook(item){
    const key=trySession?.id==='calc'?liveNudge:0;
    const tilt=activeCockpit?.id===item.id ? .58 : 1;
    if(item.id==='library'&&activeCockpit?.id===item.id&&expanded)
      return bookCamera(item,tilt*lookYaw,tilt*lookPitch);
    const card=item.id==='cards'?cardAngle:0;
    const scan=item.id==='scan'&&activeCockpit?.id==='scan'?
      sweepOffset(activeCockpit.spec.shutter,trySession?.scanPosition??0)*clamp(zoom,0,1):0;
    return lookYaw||lookPitch||key||card||scan?{...item,yaw:item.yaw+tilt*lookYaw+key*1.1,
      pitch:item.pitch+tilt*lookPitch-key*.65,cardFlip:card,scanOffset:scan}:item;
  }
  function redrawModel(timestamp){
    modelFrame=0;
    if(!expanded||!meshOn||!meshInView||document.hidden||calm()||shaderContrast.matches){resetLook();return;}
    if(lookPointer!==null){
      if(lookPointer&&hoverAvailable()){
        const bounds=lookBounds ||= art.getBoundingClientRect();
        lookTargetYaw=10*clamp(2*(lookPointer.x-bounds.left)/Math.max(1,bounds.width)-1,-1,1);
        lookTargetPitch=-6*clamp(2*(lookPointer.y-bounds.top)/Math.max(1,bounds.height)-1,-1,1);
      }else lookTargetYaw=lookTargetPitch=0;
      lookPointer=null;
    }
    const oldYaw=lookYaw,oldPitch=lookPitch,oldNudge=liveNudge;
    const settling=easeLook(timestamp);
    const left=liveUntil-timestamp;
    const keyActive=live||trySession?.id==='calc';
    liveNudge=keyActive&&left>0?Math.sin(Math.PI*clamp(1-left/182,0,1)):0;
    if(settling||keyActive&&left>0)modelFrame=requestAnimationFrame(redrawModel);
    if(lookYaw!==oldYaw||lookPitch!==oldPitch||liveNudge!==oldNudge){
      if(live)liveModel(true);else if(focusedItem)displayMesh([withLook(focusedItem)],1,true);
    }
  }
  function queueModelFrame(){if(!modelFrame)modelFrame=requestAnimationFrame(redrawModel);}
  art.addEventListener('pointermove',e=>{
    if(e.pointerType!=='mouse'||e.buttons||!hoverAvailable())return;
    // The projected controls and surface share one tracking area. Moving
    // between them neither drops the sample nor restarts a tween.
    lookPointer={x:e.clientX,y:e.clientY};
    queueModelFrame();
  },{passive:true});
  art.addEventListener('pointerdown',e=>{
    if(e.pointerType==='mouse'&&e.button===0&&hoverAvailable())holdLook();
  },{capture:true,passive:true});
  art.addEventListener('pointerenter',e=>{
    if(e.pointerType==='mouse'){pauseLook=false;slowLookFrames=0;}
  },{passive:true});
  art.addEventListener('pointerleave',e=>{
    if(e.pointerType!=='mouse')return;
    lookBounds=null;
    if(!pauseLook&&(lookYaw||lookPitch||lookPointer||lookTime!==null)){
      lookPointer=false;queueModelFrame();
    }
  },{passive:true});
  fineLook.addEventListener?.('change',()=>{resetLook();if(expanded&&meshOn)compose();});
  function stopLiveMotion(){resetLook();}
  function giveKeyFeedback(event){
    if(!live&&trySession?.id!=='calc')return;
    if(!meshOn||!meshInView||document.hidden||calm()||shaderContrast.matches)return;
    if(event.type==='click'&&!event.target.closest('.lc-key'))return;
    if(event.type==='keydown'&&(modified(event)||event.repeat||!(/^[0-9+*\/\-.,=^%]$/.test(event.key)||['Enter','Backspace','Delete'].includes(event.key))))return;
    if(trySession?.id==='calc'){
      let pressed=event.target.closest('.lc-key');
      if(!pressed&&event.type==='keydown'){
        const code=event.key==='Enter'?'=':event.key===','?'.':event.key;
        pressed=[...cockpitLayer.querySelectorAll('[data-calc-key]')].find(b=>b.dataset.calcKey===code);
      }
      pressed?.firstElementChild?.animate?.([{opacity:.34,color:'transparent'},{opacity:0,color:'transparent'}],{
        duration:138,easing:'ease-out'
      });
    }
    liveUntil=performance.now()+182;queueModelFrame();
  }
  function compose(){
    if(live){liveModel();inspectUi();return;}
    const center=Math.round(cursor), chosen=at(center), count=groupIds.length;
    if(!expanded && current!==chosen){current=chosen;step=0;headline();}
    const viewWidth=stageBridge?Math.max(width,width+(stageBridge.width-width)*stageBridge.fade):width;
    const radius=Math.min(Math.floor((count-1)/2),Math.ceil(viewWidth/(1.4*size))+1);
    const limit=Math.max(1.78,.68*viewWidth/size+.66);
    const quiet=calm(),keep=new Set(),z=clamp(zoom,0,1);
    const restSpacing=width<560?.723:.765;
    const spacing=stageBridge?restSpacing+((stageBridge.width<560?.723:.765)-restSpacing)*stageBridge.fade:restSpacing;
    const falloff=1-z, parted=smooth(z,.05,.82);
    const meshItems=meshInView&&!quiet&&!shaderContrast.matches&&!document.hidden?[]:null;
    for(let p=center-radius;p<=center+radius;p++){
      const i=at(p), d=p-cursor, r=Math.abs(d);
      const selected=i===current;
      if(r>limit && !selected)continue;
      const node=nodes.get(i)||make(i);
      keep.add(i);draw(node,i,selected?step:0);
      if(!visible.has(i))art.append(node);
      const near=Math.min(1,r), stance=pose[i];
      const bend=d/(.71+r), sway=leanSpeed*(1-near*.53);
      const offset=d*size*spacing*(1+Math.min(.38,.088*r))*(1+parted*.92);
      const lift=quiet?0:size*((stance.lift+.073*near-.029*Math.max(0,r-1))*falloff+(!selected?parted*.11*near:openingArc*-.046));
      const twist=quiet?0:(stance.roll+12.8*d-7.4*sway)*falloff+openingArc*(selected?4.8:bend*-13.5);
      const centered=1-smooth(r,.035,.76);
      const litSide=stance.yaw>0?1:-1;
      const idleYaw=litSide*(20+6*clamp(Math.abs(stance.yaw)/12.5,0,1));
      const baseYaw=clamp(stance.yaw+(idleYaw-stance.yaw)*centered-57.5*stance.arc*bend+10.9*sway,-65,65)*falloff;
      const yaw=quiet?0:selected&&openingArc>0?baseYaw*(1-openingArc)+litSide*48*openingArc:
        baseYaw+openingArc*(selected?litSide*18:22.2*bend);
      const idlePitch=clamp(stance.pitch,-8,5);
      const xrot=quiet?0:(stance.pitch+(idlePitch-stance.pitch)*centered+(near*.2-sway)*8.2)*falloff+openingArc*(selected?8.9:-5.5);
      const press=selected&&zoom<0?zoom*.235:0;
      const restScale=1-.072*near-.055*Math.max(0,r-1);
      const targetSize=pendingCalc&&selected&&focusPose?.size?Math.min(lens,focusPose.size*1.16):lens;
      const scale=selected?restScale+(targetSize/size-restScale)*z+press:restScale*(1-.235*parted);
      const depth=-size*(Math.min(1.42,r*.51)+(selected?(quiet?0:-.115*z):.44*parted));
      node.style.transform='translate(-50%,-50%) translate3d('+offset.toFixed(2)+'px,'+lift.toFixed(2)+'px,'+depth.toFixed(1)+'px) rotateY('+yaw.toFixed(2)+'deg) rotateX('+xrot.toFixed(2)+'deg) rotateZ('+twist.toFixed(2)+'deg) scale('+scale.toFixed(4)+')';
      const fade=selected?1:1-parted;
      const shade=1-(.30*near+.12*Math.max(0,r-1))*falloff;
      const alpha=clamp(fade*shade,0,1).toFixed(3);
      node.style.opacity=alpha;
      if(selected&&expanded&&examples[i].id==='geometry'){
        const face=node.firstElementChild;
        if(liveGeometry!==face||!geometryView){
          liveGeometry=face;
          geometryView=window.LessonGalleryGeometry.mount(face,turns,angles=>{
            if(expanded&&!inspecting&&liveGeometry===face&&examples[current].id==='geometry'){
              geometryPose=angles;
              if(meshOn)compose();
            }
          },()=>!meshOn);
          geometryPose=geometryView?.angles();
          geometryOrigin ||= geometryPose;
        }
      }
      if((meshItems||selected&&expanded&&activeCockpit)&&Number(alpha)>.025){
        const perspective=1200/(1200-depth);
        const modelSize=size*scale*perspective, enlarged=selected&&(expanded||z>.01);
        const aim=focusedAim(i,yaw,xrot,twist);
        const focusY=selected&&expanded ? lift+size*openingArc*.046 : lift;
        let item={id:examples[i].id,x:width/2+offset*perspective,y:meshH/2+focusY*perspective,
          size:enlarged?Math.min(width*.88,meshH*.87,modelSize):modelSize,
          yaw:inspecting?inspectYaw:aim.yaw,pitch:inspecting?-12:aim.pitch,roll:inspecting?-4:aim.roll,
          alpha:Number(alpha),depth,studio:enlarged?z*.88:0};
        if(activeCockpit?.id===item.id&&selected&&(expanded||z>.01)){
          item=cockpit.frame(item,activeCockpit.spec,width,meshH,z);
          if(item.id==='geometry')item.geometryInk=trySession?.geometryInk||(step===1?[1,0]:step===2?[0,1]:[0,0]);
          if(item.id==='geometry'&&geometryOrigin&&geometryPose){
            item.yaw+=geometryPose.yaw-geometryOrigin.yaw;
            item.pitch=clamp(item.pitch+geometryPose.pitch-geometryOrigin.pitch,-59,59);
          }
        }
        if(!expanded)node._meshPose=item;
        if(expanded&&selected)focusedItem=item;
        meshItems?.push(expanded&&selected&&!inspecting?withLook(item):item);
      }
      // Only the two lightest properties vary at camera rate. Semantics,
      // hit-testing and layer order change only at a selected-index boundary.
      const slot=p-center;
      const accessible=(!expanded||selected)&&Math.abs(slot)<=Math.max(1,Math.floor(width/size/1.27));
      const docked=expanded&&!!activeCockpit;
      if(node._docked!==docked||node._slot!==slot || node._expanded!==expanded || node._step!==step || node._accessible!==accessible || node._inspecting!==inspecting){
        node._slot=slot;node._expanded=expanded;node._step=step;node._accessible=accessible;node._inspecting=inspecting;node._docked=docked;
        const rank=String(100-Math.abs(slot)*10);
        if(node.style.zIndex!==rank)node.style.zIndex=rank;
        attr(node,'data-position',slot);
        attr(node,'aria-hidden',!accessible);
        attr(node,'tabindex',selected&&!docked?0:-1);
        const events=expanded&&!selected?'none':'auto';
        if(node.style.pointerEvents!==events)node.style.pointerEvents=events;
        const rotating=selected&&inspecting;
        rotationHelp(node,rotating);
        const action=selected&&expanded&&trySession&&!tryPanel.hidden
          ? (en?'Open the interactive example':'Перейти к интерактивному примеру')
          : rotating?(en?'Turn right 15°':'Повернуть вправо на 15°'):selected&&expanded?(en?'Next: ':'Дальше: ')+tr(examples[i].steps[(step+1)%3].button):(en?'Open':'Открыть');
        attr(node,'aria-label',action+' · '+tr(examples[i].label));
      }
    }
    for(const i of visible)if(!keep.has(i))nodes.get(i).remove();
    visible=keep;
    displayMesh(meshItems||[]);
  }
  function headline(){
    const item=examples[current];
    if(gallery.dataset.sceneId!==item.id)gallery.dataset.sceneId=item.id;
    word('current',String(groupIds.indexOf(current)+1).padStart(2,'0'));
    word('total','/ '+groupIds.length);
    word('kind',item.eyebrow);
    word('name',item.label);
    word('title',item.title);
  }
  function labels(announce=true){
    const item=examples[current], state=item.steps[step];
    gallery.dataset.section=topic;
    gallery.dataset.expanded=String(expanded);
    gallery.dataset.sceneId=item.id;
    gallery.dataset.sceneStep=String(step);
    gallery.toggleAttribute('data-live',live);
    headline();word('caption',state.subtitle);word('explain',item.description);word('path',item.route);
    for(const [i,button] of stepButtons.entries()){
      button.querySelector('b').textContent=tr(item.steps[i].button);
      button.setAttribute('aria-pressed',String(i===step));
    }
    for(const button of topicButtons)button.setAttribute('aria-pressed',String(topic===button.dataset.topic));
    fields.rows.replaceChildren(...state.rows.flatMap(row=>{
      const key=document.createElement('dt'),value=document.createElement('dd');
      key.textContent=tr(row.key); value.textContent=tr(row.value);
      if(row.status)value.dataset.status=row.status;
      return [key,value];
    }));
    fields.enter.hidden=expanded;
    steps.hidden=!expanded||live;
    turns.hidden=!expanded||item.id!=='geometry';
    calcMode.hidden=!expanded||item.id!=='calc'||!window.LessonCalculator;
    calcMode.textContent=live?(en?'View example':'Разобрать пример'):(en?'Try the calculator':'Считать самому');
    back.hidden=!expanded;
    inspectUi();
    if(announce && !playTimer)word('live',expanded?[item.label,state.title,state.subtitle].map(tr).join('. '):item.label);
  }
  function applyScene(){ labels();compose(); }
  function cancel(keepLook=false){
    if(!keepLook)resetLook();
    cancelAnimationFrame(animation); animation=0;
    clearTimeout(snapTimer);cancelAnimationFrame(snapFrame);cancelAnimationFrame(dragFrame);
    snapTimer=snapFrame=dragFrame=0;
  }
  function finishOpen(){
    openedAt=performance.now();phase('focused');beat('reveal');
    if(!calm()&&fields.name.animate){
      titleTween?.cancel();
      titleTween=fields.name.animate(
        [{opacity:.66,transform:'translateY(5px)'},{opacity:1,transform:'translateY(0)'}],
        {duration:176,easing:'cubic-bezier(.19,.82,.22,1)'});
    }
  }
  function titleHandoff(){
    if(lastTitle===current)return;
    lastTitle=current;
    if(calm()||expanded||!fields.name.animate)return;
    titleTween?.cancel();
    titleTween=fields.name.animate(
      [{opacity:.53,transform:'translateY(4px)'},{opacity:1,transform:'translateY(0)'}],
      {duration:172,easing:'cubic-bezier(.22,.8,.2,1)'});
  }
  function settleNow(){
    cancel();resetStage();cursor=raw=Math.round(raw);zoom=expanded?1:0;leanSpeed=openingArc=0;compose();
    phase(expanded?'focused':null);
  }
  function tween(to,expand=false,after=null,quick=false){
    cancel();
    const from=cursor, scale=zoom, impulse=leanSpeed, closing=!expand&&scale>.03;
    const duration=calm()?0:expand?(quick?367:476):closing||stageBridge?384:Math.abs(from-to)<.015&&Math.abs(impulse)<.035?0:190;
    const t0=performance.now();
    function frame(now){
      const p=duration?clamp((now-t0)/duration,0,1):1;
      const run=expand?clamp((p-.095)/.815,0,1):p;
      const slide=expand?ease(run):easeOut(run);
      cursor=from+(to-from)*slide;
      leanSpeed=impulse*(1-easeOut(p));
      if(expand){
        // A quick physical press, travel into the light, then settle square
        // to the reader. Side objects peel away from the selected one.
        const push=clamp((p-.12)/.82,0,1);
        const pushZoom=easeOut(push);
        const anticipation=p<.14?-.25*Math.sin(Math.PI*p/.14):0;
        zoom=scale+(1-scale)*pushZoom+anticipation;
        openingArc=smooth(p,.105,.33)*(1-smooth(p,.46,.82));
      }else{
        zoom=scale*(1-easeOut(p));
        openingArc=closing&&p!==1?-Math.sin(Math.PI*p)*.38:0;
      }
      paintStage(expand?smooth(p,.10,.94):ease(p));
      if(p===1)resetStage();
      compose();
      if(p<1)animation=requestAnimationFrame(frame);
      else {animation=0;after?.();}
    }
    // A regular snap starts at the pose already on screen; don't repaint
    // it between input events before the first animation tick.
    if(duration&&!expand&&!closing&&!stageBridge)animation=requestAnimationFrame(frame);
    else frame(t0);
  }
  function clearLive(){
    if(!live)return;
    stopLiveMotion();
    window.LessonCalculator?.unmount();
    live=false;host.hidden=true;art.removeAttribute('aria-hidden');
    gallery.removeAttribute('data-live');gallery.removeAttribute('data-live-model');
  }
  function liveCalc(){
    if(!expanded || examples[current].id!=='calc'||playTimer||!window.LessonCalculator)return;
    if(live)return;
    resetInspect();disposeTry();
    const before=captureStage();
    beat('close');pendingCalc=false;cancel();resetStage();cursor=raw;zoom=1;openingArc=leanSpeed=0;
    live=true;host.hidden=false;art.setAttribute('aria-hidden','true');labels();
    phase('focused');
    window.LessonCalculator.mount(host);
    layout();
    if(gallery.hasAttribute('data-live-model'))bridgeStage(before,true);
    settleStage();
  }
  function openObject(i,withCalc=true){
    const node=nodes.get(i);
    const target=node?Math.round(cursor)+Number(node.dataset.position):groupIds.indexOf(i);
    const wasFocused=art.contains(document.activeElement)||document.activeElement===q('[data-fg-open]');
    const entering=!expanded;
    const before=captureStage();
    if(entering){
      returnY=scrollY-origin;
      savedScroll={y:scrollY,w:innerWidth,h:innerHeight,progress:pinnedFraction(returnY,span)};
    }
    if(!entering)beat('close');
    const chosen=node?._meshPose;
    focusPose=chosen?{yaw:chosen.yaw,pitch:chosen.pitch,roll:chosen.roll,size:chosen.size}:null;
    geometryPose=geometryOrigin=geometryView=null;
    disposeTry();manualTry=withCalc;nativeDirty=false;manualTarget=target;
    prepareCockpit(examples[i].id,withCalc);
    pendingCalc=withCalc&&!activeCockpit&&examples[i].id==='calc'&&Boolean(window.LessonCalculator);
    titleTween?.cancel();cancel();resetStage();clearLive();expanded=true;current=i;step=0;raw=target;labels();
    openingArc=0;
    phase(calm()?'focused':'opening');
    layout();
    // On explicit selection, switch the long gallery runway for a normal,
    // non-sticky detail. Save the user's place to return on Back.
    if(entering){
      const top=Math.max(5,(innerHeight-stage.offsetHeight)/2);
      window.scrollBy({top:stage.getBoundingClientRect().top-top,behavior:'instant'});
    }
    bridgeStage(before);
    tween(target,true,()=>{
      if(pendingCalc){liveCalc();return;}
      finishOpen();mountTry();
      if(!trySession&&wasFocused)nodes.get(current)?.focus({preventScroll:true});
    },pendingCalc);
  }
  function restore(){
    const inset=parseFloat(section.style.getPropertyValue('--fg-inset'))||0;
    const offset=savedScroll?.progress!=null && span>1 ? savedScroll.progress*span : returnY;
    const dy=track.getBoundingClientRect().top-inset+clamp(offset,-innerHeight,span+innerHeight);
    if(savedScroll&&savedScroll.w===innerWidth&&savedScroll.h===innerHeight)
      window.scrollTo({top:savedScroll.y,behavior:'instant'});
    else window.scrollBy({top:dy,behavior:'instant'});
    savedScroll=null;
    lastPageY=scrollY;previousY=travel();
  }
  function collapse(focus=false,allowSurfaceClose=true){
    const closing=trySession;
    if(allowSurfaceClose&&expanded&&closing?.id==='plan'&&!calm()&&typeof closing.cleanup?.beforeClose==='function'){
      if(closing.waitingForSurfaceClose)return;
      let pending;
      try{pending=closing.cleanup.beforeClose();}catch(_){}
      if(pending&&typeof pending.then==='function'){
        closing.waitingForSurfaceClose=true;
        let deadline=0;
        const finish=()=>{
          clearTimeout(deadline);
          if(trySession!==closing||!expanded||!closing.waitingForSurfaceClose)return;
          closing.waitingForSurfaceClose=false;
          collapse(focus,false);
        };
        closing.control.signal.addEventListener('abort',()=>clearTimeout(deadline),{once:true});
        deadline=setTimeout(finish,290);
        Promise.resolve(pending).then(finish,finish);
        return;
      }
    }
    const before=captureStage();
    beat('close');pendingCalc=false;
    disposeTry();manualTry=false;gallery.removeAttribute('data-cockpit-open');
    cancel();resetStage();stop();clearLive();expanded=false;step=0;
    phase(calm()?null:'closing');
    manualTarget=Math.round(raw);
    labels();layout();restore();raw=manualTarget;queueInk();
    bridgeStage(before);
    tween(raw,false,()=>{activeCockpit=null;phase(null);});
    if(focus)nodes.get(current)?.focus({preventScroll:true});
  }
  function showStep(n,autoplay=false,fromTry=false){
    if(!expanded||(!live&&n===step))return;
    if(!autoplay)stop();
    const before=live||stageBridge?captureStage():null;
    pendingCalc=false;clearLive();cancel(fromTry);resetStage();
    step=n;zoom=1;cursor=raw;openingArc=0;leanSpeed=0;
    if(fromTry){labels(false);compose();}else applyScene();
    layout();
    bridgeStage(before);settleStage();
    phase('focused');
    beat('step');
  }
  function browse(to,focus=false){
    const restoreOnExit=expanded;
    const before=restoreOnExit||stageBridge?captureStage():null;
    if(restoreOnExit)beat('close');
    pendingCalc=false;
    disposeTry();manualTry=false;
    stop();cancel();resetStage();clearLive();expanded=false;step=0;
    phase(restoreOnExit&&!calm()?'closing':null);
    if(restoreOnExit)gallery.removeAttribute('data-cockpit-open');
    raw=Math.round(to);manualTarget=raw;
    labels(false);layout();if(restoreOnExit){restore();queueInk();}
    bridgeStage(before);
    tween(raw,false,()=>{activeCockpit=null;phase(null);labels();titleHandoff();if(focus)nodes.get(current)?.focus({preventScroll:true});});
  }
  function switchTopic(next){
    const restart=travel()>1;
    pendingCalc=false;
    disposeTry();manualTry=false;prepareCockpit(null,false);
    cancel();resetStage();stop();clearLive();expanded=false;step=0;topic=next;
    groupIds=examples.map((e,i)=>i).filter(i=>topic==='all'||examples[i].section===topic);
    cursor=raw=Math.max(0,groupIds.indexOf(current));manualTarget=raw;current=at(raw);
    zoom=leanSpeed=openingArc=0;phase(null);applyScene();layout(true);
    savedScroll=null;
    if(restart){returnY=0;restore();}
    queueInk(true);
  }
  // A width change can cause the browser to adjust scrollY twice as text
  // and sticky sections reflow. Those adjustments are not carousel gestures.
  let pageWidth=innerWidth, pageHeight=innerHeight, lastPageY=scrollY, detailMid=0;
  let reflow=null;
  function pinnedFraction(offset,length){
    return length>1 && offset>=-1 && offset<=length+1 ? clamp(offset/length,0,1) : null;
  }
  function finishReflow(){
    if(!reflow)return;
    cancelAnimationFrame(reflow.frame);
    reflow.input.abort();reflow=null;
    lastPageY=scrollY;previousY=travel();
  }
  function beginReflow(restorePosition){
    // Re-anchor only a previously pinned gallery or a centered open detail.
    // Input always wins: scrolling elsewhere, or height-only browser chrome
    // changes, must keep the page entirely under native control.
    if(!reflow){
      const input=new AbortController();
      const progress=!restorePosition||expanded?null:pinnedFraction(lastPageY-origin,span);
      const detail=restorePosition&&expanded&&Math.abs(detailMid-lastPageY-pageHeight/2)<.25*pageHeight;
      reflow={input,progress,detail};
      for(const kind of ['wheel','pointerdown','touchstart','keydown'])
        addEventListener(kind,finishReflow,{capture:true,passive:true,signal:input.signal});
    }
    cancelAnimationFrame(reflow.frame);
    cancelAnimationFrame(scrollFrame);scrollFrame=0;
    reflow.frame=requestAnimationFrame(()=>{
      reflow.frame=requestAnimationFrame(()=>{
        const {progress,detail}=reflow;
        const target=expanded&&detail ? detailMid-stage.offsetHeight/2-
          Math.max(5,(innerHeight-stage.offsetHeight)/2) :
          !expanded&&progress!=null ? origin+progress*span : null;
        if(target!=null&&Math.abs(target-scrollY)>1)window.scrollTo({top:target,behavior:'instant'});
        finishReflow();
      });
    });
  }
  function layout(newGroup=false){
    const resized=pageWidth!==innerWidth;
    const idleHeight=pageHeight!==innerHeight&&performance.now()-lastScroll>200;
    if((resized||idleHeight)&&laidOut&&!starting&&!reduce.matches&&!contact&&!touchHeld&&!playTimer&&!newGroup)
      beginReflow(resized);
    pageWidth=innerWidth;pageHeight=innerHeight;
    const oldSpan=span, oldOrigin=origin, spent=travel();
    const enabled=!reduce.matches;
    section.toggleAttribute('data-glide',enabled);
    // 100vw includes a classic right-hand scrollbar in Chromium. Leave
    // the art full-bleed to the real content edges without sideways scroll.
    property('--fg-viewport',document.documentElement.clientWidth+'px');
    gallery.toggleAttribute('data-live-model',!!(live&&enabled&&!shaderContrast.matches&&(drawMesh||ensureMesh())));
    width=art.offsetWidth;
    meshH=art.offsetHeight;
    lookBounds=null;
    adaptCockpit();
    meshPixelRatio=devicePixelRatio||1;
    meshHandheld=width<720||matchMedia('(pointer:coarse)').matches;
    const probe=nodes.get(current)||nodes.values().next().value;
    size=Math.max(1,probe?.offsetWidth||width*.66);
    lens=expanded?Math.max(size,meshH/1.24):lens;
    const height=stage.offsetHeight;
    // Tall content can naturally advance to reveal the controls before pinning.
    const inset=Math.min((innerHeight-height)/2,innerHeight-height-6);
    const pad=parseFloat(getComputedStyle(section).paddingTop)+1;
    origin=scrollY+track.getBoundingClientRect().top-inset;
    detailMid=origin+inset+height/2;
    property('--fg-inset',inset+'px');
    property('--fg-margin',Math.max(0,inset-pad)+'px');
    const unit=clamp(innerHeight*.116,68,125);
    span=enabled ? (groupIds.length-1)*unit : 1;
    if(!newGroup && enabled && oldSpan>1 && spent>span && reflow?.progress==null)span=oldSpan;
    property('--fg-run',span+'px');
    if(!laidOut||newGroup)previousY=travel();
    else if(oldOrigin!==origin||oldSpan!==span){
      // Resize can race a pending scroll event. Rebase the last sample
      // without swallowing the input that was just queued.
      previousY=clamp(previousY+oldOrigin-origin,0,span);
    }
    laidOut=true;
    compose();
  }
  // Ordinary scroll stays native; the short sticky span drives the arc.
  // Opening and returning are explicit actions, never wheel/touch handlers.
  function updateFromPage(){
    scrollFrame=0;
    if(reduce.matches || expanded || starting)return;
    const next=travel(), delta=next-previousY;
    if(manualTarget!==null){previousY=next;return;}
    previousY=next;
    if(!delta){if(nativeDirty&&!touchHeld)scheduleNativeSnap();return;}
    if(contact?.drag||playTimer)return;
    cancel();resetStage();zoom=openingArc=0;
    if(gallery.hasAttribute('data-motion'))phase(null);
    const change=delta*(groupIds.length-1)/span;
    leanSpeed=clamp(change*5.7,-1,1);
    // Start from the image actually under the finger, not the pre-snap
    // fraction. This avoids moving backwards on the next forward gesture.
    raw=(nativeDirty?raw:magnetRaw(cursor))+change;
    cursor=magnet(raw);compose();nativeDirty=true;
    if(touchHeld)heldPageMoved=true;
    scheduleNativeSnap();
  }
  function scheduleNativeSnap(){
    if(!nativeDirty||touchHeld||contact?.drag||expanded||starting||playTimer||reduce.matches||document.hidden)return;
    clearTimeout(snapTimer);
    snapTimer=setTimeout(()=>{
      snapTimer=0;
      snapFrame=requestAnimationFrame(()=>{
        snapFrame=0;
        if(!nativeDirty||touchHeld||expanded||playTimer||contact?.drag||reduce.matches||document.hidden)return;
        if(scrollFrame){scheduleNativeSnap();return;}
        nativeDirty=false;
        tween(Math.round(cursor),false,()=>{raw=cursor;labels(false);titleHandoff();});
      });
    },168);
  }
  track.addEventListener('touchstart',()=>{
    if(expanded||reduce.matches||touchHeld)return;
    touchHeld=true;heldPageMoved=false;
    if(manualTarget!==null)return;
    nativeDirty ||= !!snapTimer||!!snapFrame||Math.abs(cursor-Math.round(cursor))>.015;
    cancel();raw=magnetRaw(cursor);
  },{capture:true,passive:true});
  function handoffToScroll(){
    if(manualTarget===null||expanded)return;
    manualTarget=null;activation=null;
    // A passive wheel event may see the compositor's already-moved scrollY.
    // Keep the last processed offset so its first delta is not erased.
    raw=magnetRaw(cursor);nativeDirty=false;
    cancel();resetStage();zoom=openingArc=0;
    if(gallery.dataset.motion==='closing')phase(null);
  }
  addEventListener('wheel',event=>{
    if(event.isTrusted&&!event.ctrlKey&&!event.defaultPrevented&&event.deltaY)handoffToScroll();
  },{passive:true});
  addEventListener('keydown',event=>{
    if(!event.isTrusted||event.defaultPrevented||modified(event))return;
    if(event.target instanceof Element&&event.target.closest('button,input,textarea,select,[contenteditable]'))return;
    if(['PageUp','PageDown','ArrowUp','ArrowDown','Home','End',' '].includes(event.key))handoffToScroll();
  });
  addEventListener('touchstart',event=>{
    if(manualTarget===null||expanded||event.touches.length!==1)return;
    const p=event.touches[0];scrollIntent={id:p.identifier,x:p.clientX,y:p.clientY};
  },{capture:true,passive:true});
  addEventListener('touchmove',event=>{
    if(!scrollIntent||manualTarget===null||expanded)return;
    const p=Array.from(event.touches).find(x=>x.identifier===scrollIntent.id);
    if(!p)return;
    const dx=p.clientX-scrollIntent.x,dy=p.clientY-scrollIntent.y;
    if(Math.abs(dy)>8&&Math.abs(dy)>Math.abs(dx)*1.08){scrollIntent=null;handoffToScroll();}
  },{capture:true,passive:true});
  function releaseNativeSettle(){
    touchHeld=heldPageMoved=false;scheduleNativeSnap();
    if(meshFrame&&!meshQualityTimer)redrawWhenQuiet();
  }
  function endNativeTouch(event){
    if(!event.touches.length){scrollIntent=null;if(touchHeld)releaseNativeSettle();}
  }
  addEventListener('touchend',endNativeTouch,{capture:true,passive:true});
  addEventListener('touchcancel',endNativeTouch,{capture:true,passive:true});
  // A compositor fling can omit TouchEvent end after pointercancel.
  // The browser's own viewport scrollend is authoritative, but don't
  // clear a new finger which hasn't moved this document yet.
  document.addEventListener('scrollend',event=>{
    if(event.target===document&&(!touchHeld||heldPageMoved)&&!contact?.drag)releaseNativeSettle();
  },{passive:true});
  addEventListener('scroll',()=>{
    if(reflow||innerWidth!==pageWidth||(pageHeight!==innerHeight&&performance.now()-lastScroll>200))return;
    lastPageY=scrollY;
    if(expanded){lookBounds=null;return;}
    if(reduce.matches)return;
    const offset=lastPageY-origin;
    if(manualTarget!==null){previousY=clamp(offset,0,span);return;}
    // Read only scrollY and cached geometry. An IntersectionObserver
    // delivery may be too late during a native touch on a slow phone.
    if(offset<-innerHeight||offset>span+innerHeight){
      previousY=clamp(offset,0,span);
      return;
    }
    lastScroll=performance.now();
    // Cancel a queued snap before it paints an obsolete pose in the very
    // frame in which scroll will supply the next one.
    if(!starting&&!contact?.drag&&!playTimer&&clamp(offset,0,span)!==previousY)cancel();
    if(!scrollFrame)scrollFrame=requestAnimationFrame(updateFromPage);
  },{passive:true});
  for(const button of topicButtons)button.addEventListener('click',()=>switchTopic(button.dataset.topic));
  for(const button of gallery.querySelectorAll('[data-move]'))button.addEventListener('click',()=>browse(Math.round(raw)+Number(button.dataset.move)));
  for(const [n,button] of stepButtons.entries())button.addEventListener('click',()=>showStep(n));
  back.addEventListener('click',()=>collapse(true));
  calcMode.addEventListener('click',()=>{stop();if(live)showStep(0);else liveCalc();});
  host.addEventListener('click',giveKeyFeedback,{capture:true,passive:true});
  host.addEventListener('keydown',giveKeyFeedback,{capture:true,passive:true});
  const openText=document.createElement('span');
  openText.textContent=fields.open.textContent;
  fields.open.replaceChildren(openText);
  for(const link of gallery.querySelectorAll('[data-fg-catalog],[data-fg-skip]')){
    const label=link.textContent.trim();
    if(!label.endsWith('↓'))continue;
    const arrow=document.createElement('span');
    arrow.className='fg-link-arrow';arrow.setAttribute('aria-hidden','true');arrow.textContent='↓';
    link.replaceChildren(label.slice(0,-1),arrow);
  }
  fields.open.addEventListener('pointerdown',event=>{
    if(!expanded&&event.isPrimary&&event.button===0){
      activation={id:current,time:performance.now()};
    }
  },{passive:true});
  fields.open.addEventListener('pointercancel',()=>{activation=null;},{passive:true});
  fields.open.addEventListener('click',event=>{
    if(expanded||gallery.dataset.motion==='closing')return;
    const saved=activation;activation=null;
    const id=event.detail&&saved&&performance.now()-saved.time<850&&groupIds.includes(saved.id)
      ?saved.id:current;
    stop();openObject(id);
  });
  turns.addEventListener('click',stop);
  if(inspectHint){
    inspectHint.id='fg-model-hint';
    inspectHint.textContent=en?'Drag, tap or use ←/→.':'Свайп, касание или ←/→.';
    inspectHint.append(document.createElement('br'),
      en?'Home: reset. End: back view.':'Home: сброс. End: вид сзади.');
  }
  inspectButton?.addEventListener('click',()=>{
    if(!drawMesh||!expanded||live)return;
    stop();
    if(inspecting){resetInspect();compose();return;}
    resetLook();inspecting=true;inspectYaw=-31;inspectUi();compose();
    // Only an explicit request to inspect may bring a clipped model back
    // into view. No scrolling or cancellation in the gesture handlers.
    const bounds=art.getBoundingClientRect();
    if(bounds.top<0||bounds.bottom>innerHeight){
      const anchor=stage.offsetHeight<=innerHeight?stage:art;
      anchor.scrollIntoView({block:'nearest',behavior:'instant'});
    }
  });
  // Keep browser history, OS shortcuts and IME input out of the gallery.
  const modified=e=>e.defaultPrevented||e.altKey||e.ctrlKey||e.metaKey||e.shiftKey||e.isComposing;
  function inspectKeys(e){
    if(!inspecting||modified(e))return false;
    if(e.key==='Escape'){e.preventDefault();e.stopPropagation();resetInspect();compose();inspectButton?.focus({preventScroll:true});return true;}
    if(!['ArrowLeft','ArrowRight','Home','End'].includes(e.key))return false;
    e.preventDefault();e.stopPropagation();
    inspectYaw=e.key==='Home'?-31:e.key==='End'?149:inspectYaw+(e.key==='ArrowRight'?15:-15);
    compose();return true;
  }
  inspectButton?.addEventListener('keydown',inspectKeys);
  art.addEventListener('pointerdown',e=>{
    if(inspecting&&e.isPrimary&&e.button===0){
      inspectMoved=false;
      inspectDrag={id:e.pointerId,x:e.clientX,y:e.clientY,yaw:inspectYaw,moved:false};
    }
  },{passive:true});
  let inspectFrame=0;
  art.addEventListener('pointermove',e=>{
    if(!inspecting||inspectDrag?.id!==e.pointerId)return;
    const dx=e.clientX-inspectDrag.x,dy=e.clientY-inspectDrag.y;
    if(!inspectDrag.moved){
      if(Math.abs(dx)<7||Math.abs(dx)<Math.abs(dy)*1.2)return;
      inspectMoved=inspectDrag.moved=true;
      try{art.setPointerCapture(e.pointerId);}catch(_){}
    }
    inspectYaw=inspectDrag.yaw+dx*.73;
    if(!inspectFrame)inspectFrame=requestAnimationFrame(()=>{inspectFrame=0;if(inspecting)compose();});
  },{passive:true});
  for(const event of ['pointerup','pointercancel','lostpointercapture'])art.addEventListener(event,e=>{
    // Transferring implicit touch capture from a child button to the art
    // surface also fires a bubbling lostpointercapture *from that child*.
    // Only the surface's own loss ends an inspection drag.
    if(e.type==='lostpointercapture'&&e.target!==art)return;
    if(inspectDrag?.id===e.pointerId)inspectDrag=null;
  },{passive:true});
  function keys(list,e){
    if(modified(e))return;
    const idx=list.indexOf(e.target),next={ArrowLeft:idx-1,ArrowRight:idx+1,Home:0,End:list.length-1};
    if(idx<0||!Object.hasOwn(next,e.key))return;
    e.preventDefault();const button=list[mod(next[e.key],list.length)];
    button.click();button.focus({preventScroll:true});
  }
  q('.fg-topics').addEventListener('keydown',e=>keys(topicButtons,e));
  q('.fg-steps').addEventListener('keydown',e=>keys(stepButtons,e));
  art.addEventListener('keydown',e=>{
    if(cockpitLayer.contains(e.target)||gallery.dataset.motion==='closing'||modified(e)||inspectKeys(e))return;
    if(e.repeat&&(e.key==='Enter'||e.key===' ')){e.preventDefault();return;}
    if(inspecting)return;
    const to={ArrowLeft:Math.round(raw)-1,ArrowRight:Math.round(raw)+1,Home:0,End:groupIds.length-1};
    if(!Object.hasOwn(to,e.key))return;
    e.preventDefault();
    if(e.key==='Home'||e.key==='End'){cursor=to[e.key];}
    browse(to[e.key],true);
  });
  gallery.addEventListener('keydown',e=>{
    if(e.key!=='Escape'||e.repeat||!expanded||modified(e)||inspectKeys(e))return;
    if(cockpitLayer.contains(e.target)&&e.target.closest('input,textarea,select,[contenteditable]'))return;
    e.preventDefault();collapse(true);
  });
  art.addEventListener('pointerdown',e=>{
    if(cockpitLayer.contains(e.target)||!!activeCockpit||live||inspecting||!e.isPrimary||e.button!==0||(expanded&&examples[current].id==='geometry'))return;
    suppress=false;contact={id:e.pointerId,x:e.clientX,y:e.clientY,from:cursor,
      rawFrom:e.pointerType==='touch'?magnetRaw(cursor):cursor,touch:e.pointerType==='touch',drag:false};
  },{passive:true});
  art.addEventListener('pointermove',e=>{
    if(!contact||e.pointerId!==contact.id)return;
    const dx=e.clientX-contact.x,dy=e.clientY-contact.y;
    if(!contact.drag){
      if(Math.abs(dx)<8||Math.abs(dx)<Math.abs(dy)*1.3)return;
      suppress=contact.drag=true;manualTarget=null;activation=null;
      if(expanded)collapse();
      stop();cancel();resetStage();art.setPointerCapture?.(e.pointerId);art.dataset.grab='';
    }
    const spacing=size*(contact.touch?(width<560?.723:.765)*1.044:.74);
    const next=contact.rawFrom-dx/spacing;
    const visual=contact.touch?magnet(next):next;
    leanSpeed=clamp((visual-cursor)*5.7,-1,1);
    raw=next;cursor=visual;zoom=openingArc=0;
    if(!dragFrame)dragFrame=requestAnimationFrame(()=>{dragFrame=0;if(contact?.drag)compose();});
  },{passive:true});
  function release(e){
    if(e.type==='lostpointercapture' && e.target!==art)return;
    if(!contact||e.pointerId!==contact.id)return;
    const gesture=contact;contact=null;delete art.dataset.grab;
    if(gesture.drag){
      if(e.type!=='pointerup'&&touchHeld){
        nativeDirty=true;raw=magnetRaw(cursor);setTimeout(()=>{suppress=false;},250);return;
      }
      nativeDirty=false;
      const dx=e.clientX-gesture.x;
      const snapped=Math.round(raw);
      // pointercancel has no meaningful clientX (often zero). A native
      // vertical pan must not count as a completed horizontal swipe.
      browse(e.type!=='pointerup'?Math.round(gesture.from):
        !gesture.touch && Math.abs(dx)>34 && snapped===Math.round(gesture.from)?snapped-Math.sign(dx):snapped);
      setTimeout(()=>{suppress=false;},250);
    }
  }
  for(const event of ['pointerup','pointercancel','lostpointercapture'])art.addEventListener(event,release,{passive:true});
  function stop(){
    if(!playTimer)return;
    clearTimeout(playTimer);playTimer=null;
    play.setAttribute('aria-pressed','false');play.innerHTML=en?'<span>Play </span>showcase':'<span>Смотреть </span>подборку';
    if(trySession)setTryVisible(true);
  }
  function playFrame(){
    if(remaining--<1){stop();return;}
    playTimer=setTimeout(playFrame,2800);
    if(step===2){raw=Math.round(raw)+1;openObject(at(raw),false);}
    else showStep(step+1,true);
  }
  play.addEventListener('click',()=>{
    if(playTimer){stop();return;}
    if(inspecting){resetInspect();compose();}
    resetLook();
    if(trySession){disposeTry();prepareCockpit(null,false);layout();}
    play.textContent=en?'Pause':'Пауза';play.setAttribute('aria-pressed','true');
    playTimer=setTimeout(playFrame,2800);remaining=groupIds.length*3-1-step;
    // A resumed tour continues from the displayed step, not from scene 0.
    if(live)showStep(0,true);
    else if(!expanded)openObject(current,false);
  });
  document.addEventListener('visibilitychange',()=>{
    if(document.hidden){touchHeld=false;nativeDirty=false;stop();stopCardTurn(true);if(bookTurn)finishBook(bookTurn);resetLook();stopLiveMotion();stopQualityTimer();}
    else if(meshInView)compose();
  });
  if('IntersectionObserver' in window)new IntersectionObserver(([e])=>{if(!e.isIntersecting)stop();}).observe(stage);
  for(const link of gallery.querySelectorAll('[data-fg-catalog],[data-fg-skip]'))link.addEventListener('click',()=>{document.querySelector('.fg-catalog').open=true;});
  document.querySelector('[data-gallery-fallback]').hidden=true;
  const archive = document.querySelector('.fg-archive');
  // The three original screenshots remain available without repeating a full phone per chapter.
  archive.open=false;
  archive.querySelector('summary').textContent=en?'App screenshots':'Скриншоты приложения';
  archive.querySelector('summary').after(document.querySelector('#episode'));
  document.querySelector('.fg-catalog').open=false;
  document.querySelector('#features').setAttribute('aria-label',en?'Lesson features':'Возможности Lesson');
  document.querySelector('#features').removeAttribute('aria-labelledby');
  if(en){
    // The shell localizes static HTML. Keep independent dynamic fallbacks
    // here so their labels remain English after gallery state changes.
    play.innerHTML='<span>Play </span>showcase';
    back.textContent='Back to features';
  }
  gallery.hidden=false;

  applyScene();
  layout();
  queueInk();
  document.fonts?.ready.then(()=>queueInk());
  if(typeof ResizeObserver==='function'){
    const inkResize=new ResizeObserver(()=>queueInk());
    inkResize.observe(topicRow);for(const button of topicButtons)inkResize.observe(button);
    const resize=new ResizeObserver(()=>layout());
    resize.observe(stage);
    const prior=section.previousElementSibling;
    if(prior)resize.observe(prior);
  }
  // Prepare hidden faces off the scroll path. Do not pre-render on a slow
  // device until the first arc has settled and the browser reports spare time.
  if(typeof requestIdleCallback==='function'){
    let warm=0;
    function prepare(deadline){
      if(document.hidden)return;
      if(deadline.timeRemaining()>8 && performance.now()-lastScroll>180){
        let count=0;
        while(warm<examples.length && count<3 && deadline.timeRemaining()>4){
          const i=warm++;
          if(!nodes.has(i)){draw(make(i),i,0);count++;}
        }
      }
      if(warm<examples.length)setTimeout(()=>requestIdleCallback(prepare),80);
    }
    setTimeout(()=>requestIdleCallback(prepare),850);
  }
  addEventListener('resize',()=>{resetLook();resetStage();layout();queueInk();},{passive:true});
  reduce.addEventListener('change',()=>{
    resetInspect();inspectUi();stopCardTurn(true);if(bookTurn&&calm())finishBook(bookTurn);inkMotion?.cancel();queueInk();
    stop();stopLiveMotion();titleTween?.cancel();
    if(expanded)beat('close');
    settleNow();layout();
    if(pendingCalc)liveCalc();
  });
  // Native fragment jumps may precede font/layout settling on a cold load.
  if(location.hash==='#features'){
    const pending = new AbortController();
    const unlock = ()=>{starting=false;previousY=travel();pending.abort();};
    const timeout = setTimeout(unlock,900);
    const cancel = ()=>{clearTimeout(timeout);unlock();};
    for(const name of ['pointerdown','touchstart','wheel','keydown'])addEventListener(name,cancel,{passive:true,once:true,signal:pending.signal});
    document.fonts.ready.then(()=>requestAnimationFrame(()=>requestAnimationFrame(()=>{
      if(!pending.signal.aborted && location.hash==='#features')document.querySelector('#features').scrollIntoView({behavior:'instant',block:'start'});
      cancel();
    }))).catch(cancel);
  }
})();
