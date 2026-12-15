/* Lesson local teaching examples on native model faces. No provider, camera,
   service calls, fake remote output, storage or telemetry. */
(()=>{
'use strict';
if(!window.LessonTryStudy)return;
const old=window.LessonTryStudy;
const svgns='http://www.w3.org/2000/svg';
const l=(ctx,ru,en)=>ctx.lang==='en'?en:ru;
const n=(tag,txt,cls)=>{
  const e=document.createElement(tag);
  if(txt!==undefined&&txt!==null)e.textContent=txt;
  if(cls)e.className=cls;
  return e;
};
const sv=(tag,attrs,text)=>{
  const e=document.createElementNS(svgns,tag);for(const [k,v] of Object.entries(attrs))e.setAttribute(k,v);
  if(text!==undefined)e.textContent=text;return e;
};
const ev=(ctx,e,name,f)=>e.addEventListener(name,f,{signal:ctx.signal});
const stage=(ctx,s)=>{if(!ctx.signal.aborted)ctx.setStep(s);};
const noMotion=()=>matchMedia('(prefers-reduced-motion: reduce)').matches;
const num=(ctx,a)=>new Intl.NumberFormat(ctx.lang==='en'?'en':'ru',{maximumFractionDigits:3,useGrouping:false}).format(a);
const bounded=x=>Number.isFinite(x)&&x>0&&x<=10000;
const fold=s=>s.toLowerCase().replaceAll('ё','е').trim();
let uid=0;
function button(ctx,b,txt,fn,opts={}){
  const e=n('button',txt,opts.primary?'learn-action':''), label=opts.label||txt;
  e.type='button';e.dataset.learnAction=opts.key||'clicked';
  if(label)e.setAttribute('aria-label',label);
  if(opts.append)e.append(opts.append);
  if(fn)ev(ctx,e,'click',fn);b.append(e);return e;
}
function field(host,label,v,settings={}){
  const e=n(settings.name||'input');e.id='learn-field-'+(++uid);
  e.setAttribute('aria-label',label);
  Object.assign(e,settings.props||{});
  if(v!==undefined)e.value=v;host.append(e);return e;
}
function select(host,label,choices,v){
  const e=field(host,label,undefined,{name:'select'});
  for(const [a,b] of choices){const o=n('option',b);o.value=a;e.append(o);}
  e.value=v;return e;
}
function form(ctx,host,f){const e=n('form');ev(ctx,e,'submit',x=>{x.preventDefault();f()});host.append(e);return e;}
function status(host){
  const e=n('span',null,'sr-only');e.setAttribute('role','status');e.setAttribute('aria-atomic','true');host.append(e);return e;
}
function timer(ctx){
  const jobs=new Set();
  ctx.signal.addEventListener('abort',()=>{for(const id of jobs)clearTimeout(id);jobs.clear();},{once:true});
  return (fn,ms)=>{if(ctx.signal.aborted)return;if(noMotion()){fn();return;}
    const id=setTimeout(()=>{jobs.delete(id);if(!ctx.signal.aborted)fn();},ms);jobs.add(id);};
}
function manage(ctx,host,appearance) {
  const root=host.appendChild(n('section',null,'learn-device'));root.dataset.learnSkin=appearance;
  const bar=root.appendChild(n('header',null,'learn-run'));
  const body=root.appendChild(n('div',null,'learn-pane'));
  const foot=root.appendChild(n('footer',null,'learn-keys'));
  const live=status(root);
  function paint(title,badge,render,focus=true) {
    const preserve=focus&&root.contains(document.activeElement);
    const oldKey=preserve?document.activeElement.dataset.learnAction:null;
    bar.replaceChildren(n('b',title),n('small',badge));body.replaceChildren();foot.replaceChildren();
    render(body,foot);
    if(preserve){
      const choices=[...foot.querySelectorAll('button'),...body.querySelectorAll('button')].filter(b=>!b.disabled);
      (choices.find(b=>oldKey&&b.dataset.learnAction===oldKey)||choices[0])?.focus({preventScroll:true});
    }
  }
  return {root,bar,body,foot,paint,say:s=>{live.textContent=s},t:(ru,en)=>l(ctx,ru,en)};
}
function panelPlane(cx,cy,z,w,h,roll,finish='glass'){
  const a=roll*Math.PI/180,c=Math.cos(a),s=Math.sin(a);
  const right=[w*c,w*s,0],down=[h*s,-h*c,0];
  return {origin:[cx-(right[0]+down[0])/2,cy-(right[1]+down[1])/2,z],right,down,finish,
    width:340,height:Math.round(340*h/w)};
}
// These are actual extremal VBO points at the frontal approach poses. The
// common framer fits the object itself as well as the clickable inlays.
const meshEdge=Object.freeze({
  ai:[[-.44431,.29223,-.041],[-.44150,.29202,-.0305],[.45041,-.07279,.139],[.12953,.42835,-.041],[.31254,-.43423,.139]],
  aiModels:[[-.444,.269,-.004],[.444,.269,-.004],[.269,.444,-.004],[.269,-.444,-.004]],
  study:[[-.36650,-.04050,.0915],[.42424,.33257,.163],[.01734,.40495,.0525],[.30450,-.37950,.0915]]
});
window.LessonCockpitStudyPlanes=Object.freeze({
  ...(window.LessonCockpitStudyPlanes||{}),
  ai:{
    main:panelPlane(.104,-.132,.169,.576,.315,-5,'card'),
    question:panelPlane(-.095,.223,-.009,.568,.31,4,'glass'),
    frame:{yaw:-6,pitch:-2,roll:0,focus:[.005,.028,.103],sizeByWidth:1.4,sizeByHeight:1.12,maxSize:850,witness:meshEdge.ai}
  },
  aiModels:{main:panelPlane(0,0,.151,.643,.647,0,'metal'),
    frame:{yaw:-7,pitch:-3,roll:0,focus:[0,0,.151],sizeByWidth:1.38,sizeByHeight:1.06,maxSize:790,witness:meshEdge.aiModels}},
  study:{main:panelPlane(0,-.155,.118,.647,.347,0,'glass'),
    frame:{yaw:-7,pitch:-3,roll:0,focus:[0,-.08,.125],sizeByWidth:1.35,sizeByHeight:.96,maxSize:820,witness:meshEdge.study}}
});

const Qsource=(ctx,p)=>p===27?l(ctx,'Стр. 27 · Медиана','p. 27 · Median'):l(ctx,'Стр. 42 · Площадь','p. 42 · Area');
const Qdefault=(ctx,p)=>p===27?l(ctx,'Куда приходит медиана?','Where does the median meet the side?'):l(ctx,'Почему делим на два?','Why do we divide by two?');
const Qnext=(ctx,p)=>p===27?l(ctx,'А если сторона 18 см?','What if the side is 18 cm?'):l(ctx,'А если высота 5 см?','What if the height is 5 cm?');
function answer(ctx,p,question,memory) {
  const t=(a,b)=>l(ctx,a,b);
  const text=fold(question).replaceAll(',','.').replace(/[−\u2013]/g,'-');
  const find=re=>Number(text.match(re)?.[1]??NaN);
  const numRx='(-?\\d+(?:\\.\\d+)?)';
  const base=find(new RegExp('(?:основан[\\p{L}]*|base)\\D{0,15}'+numRx,'u'));
  const height=find(new RegExp('(?:высот[\\p{L}]*|height)\\D{0,15}'+numRx,'u'));
  const side=find(new RegExp('(?:сторон[\\p{L}]*|side|bc)\\D{0,15}'+numRx,'u'));
  const bad=([base,height,side].some(x=>Number.isFinite(x)&&!bounded(x))||/(?:−|-)\s*\d/.test(question));
  const practice=/упражнен|потренир|практик|practice|exercise/.test(text);
  const verify=/ответ|проверь|answer|check/.test(text)&&/\d/.test(text);
  const firstNumber=find(new RegExp(numRx,'u'));
  const median=/медиан|середин|median|midpoint/.test(text);
  const area=/площад|формул|делим|половин|area|formula|divide|half|основан|высот|base|height/.test(text);
  const format=x=>num(ctx,x);
  if(bad)return {ok:false,explain:t('Длины должны быть больше нуля. Выбери число до 10 000.','Use lengths greater than zero and no more than 10,000.')};
  if(verify&&memory.practice!==undefined){
    return {ok:true,explain:Math.abs(firstNumber-memory.practice)<.0001?
      t('Верно. Расчёт совпал: ','Correct. Your answer matches: ')+format(memory.practice)+'.':
      t('Давай сверим: верный результат ','Let’s check it: the result is ')+format(memory.practice)+'.',
      proof:memory.proof};
  }
  if(p===42&&(area||practice||bounded(base)||bounded(height))){
    const b=bounded(base)?base:memory.base||8;
    const h=bounded(height)?height:memory.height||3;
    if(practice){
      const use=bounded(height)?height:h+2, b0=bounded(base)?base:b;
      memory.practice=b0*use/2;memory.proof=format(b0)+' × '+format(use)+' ÷ 2';
      return {ok:true,explain:t('Найди площадь: основание ','Find the area: base ')+format(b0)+t(' см, высота ',' cm, height ')+format(use)+t(' см.',' cm.'),
        hint:t('Напиши «Мой ответ: …».','Write “My answer: …”.')};
    }
    memory.base=b;memory.height=h;
    return {ok:true,
      explain:bounded(base)||bounded(height)?t('Основание ','Base ')+format(b)+t(', высота ', ', height ')+format(h)+'.':
        t('Диагональ даёт два равных треугольника.','The diagonal makes two equal triangles.'),
      proof:format(b)+' × '+format(h)+' ÷ 2 = '+format(b*h/2)+t(' см²',' cm²')};
  }
  if(p===27&&(median||practice||bounded(side))){
    const a=bounded(side)?side:memory.side||10;
    if(practice){
      const use=bounded(side)?side:a+4;
      memory.practice=use/2;memory.proof=format(use)+' ÷ 2';
      return {ok:true,explain:'BC = '+format(use)+t(' см. Найди BM.',' cm. Find BM.'),
        hint:t('Ответь числом: «Мой ответ: …».','Try “My answer: …”.')};
    }
    memory.side=a;
    return {ok:true,explain:t('Медиана приходит в середину стороны.','The median meets the side at its midpoint.'),
      proof:'BM = MC = '+format(a)+' ÷ 2 = '+format(a/2)+t(' см',' cm')};
  }
  return {ok:false,explain:t('По этому вопросу нет примера на выбранной странице.','There is no sample for that question on this page.')};
}
function labChat(host,ctx){
  const m=manage(ctx,host,'assistant'),t=m.t, later=timer(ctx);
  let p=42,turns=[],focusIndex=0,mode='ask',draft=Qdefault(ctx,p),busy=false;
  const memory={};
  const question=n('section',null,'learn-question');
  if(typeof ctx.mount==='function')ctx.mount('question',question);
  if(!question.parentNode){host.prepend(question);question.dataset.inlineQuestion='true';}
  function renderQuestion(){
    const last=turns[focusIndex];
    question.replaceChildren();
    const head=question.appendChild(n('header',null,'learn-run'));
    head.append(n('b',t('ТЫ','YOU')),n('small',Qsource(ctx,p)));
    if(mode==='ask'){
      let input;
      const f=form(ctx,question,()=>send(input.value));
      f.className='learn-chat-compose';
      input=field(f,t('Вопрос по странице','Question about the page'),draft,{props:{maxLength:140,autocomplete:'off',spellcheck:false}});
      ev(ctx,input,'input',()=>{draft=input.value;input.removeAttribute('aria-invalid')});
      const sendKey=button(ctx,f,'↵',null,{label:t('Спросить','Ask'),primary:true,key:'send'});
      sendKey.type='submit';
    }else if(last){
      question.append(n('p',last.text,'learn-asked'));
    }else{
      question.append(n('p',t('Учебный вопрос','Study question'),'learn-asked'));
    }
  }
  function send(raw){
    if(busy)return;
    const text=raw.trim().slice(0,140);
    if(!text){question.querySelector('input')?.setAttribute('aria-invalid','true');m.say(t('Введи вопрос','Enter a question'));return;}
    busy=true;mode='thinking';stage(ctx,1);
    const result=answer(ctx,p,text,memory);
    turns.push({text,p,result:null});turns=turns.slice(-4);focusIndex=turns.length-1;
    const last=turns[focusIndex];renderQuestion();draw();
    later(()=>{
      if(ctx.signal.aborted)return;
      last.result=result;busy=false;mode='reply';
      renderQuestion();draw();m.say(result.proof||result.explain);stage(ctx,2);
    },310);
  }
  function ask(text){
    draft=text||Qnext(ctx,p);mode='ask';renderQuestion();draw();stage(ctx,0);
  }
  function draw(){
    const picked=turns[focusIndex];
    m.root.dataset.turn=mode;
    m.paint('LESSON',t('ДЕМО · ЛОКАЛЬНО','DEMO · LOCAL'),(b,f)=>{
      if(mode==='thinking'){
        const progress=n('p',t('Подбор примера','Matching sample'),'learn-typing');
        progress.append(n('i',null),n('i',null),n('i',null));b.append(progress);
      }else if(mode==='topic'){
        const page=select(b,t('Страница источника','Source page'),[['42',Qsource(ctx,42)],['27',Qsource(ctx,27)]],String(p));
        button(ctx,f,t('Открыть','Use page'),()=>{
          p=Number(page.value);turns=[];focusIndex=0;
          Object.keys(memory).forEach(k=>delete memory[k]);
          ask(Qdefault(ctx,p));
        },{primary:true,key:'set'});
        button(ctx,f,t('Назад','Back'),()=>ask(draft),{key:'back'});
      }else if(mode==='reply'&&picked?.result){
        const r=picked.result;
        const line=b.appendChild(n('p',r.explain,'learn-reply'));
        if(r.proof)b.append(n('output',r.proof,'learn-math'));
        if(r.hint)b.append(n('small',r.hint,'learn-small'));
        button(ctx,f,r.ok?t('Уточнить','Follow up'):t('Другой вопрос','Try another'),()=>ask(r.hint?t('Мой ответ: ','My answer: '):r.ok?Qnext(ctx,p):Qdefault(ctx,p)),{primary:true,key:'reply'});
        if(turns.length>1)button(ctx,f,'⌁',()=>{
          focusIndex=(focusIndex+turns.length-1)%turns.length;renderQuestion();draw();
        },{label:t('Предыдущий ход чата','Previous chat turn'),key:'history'});
        else button(ctx,f,t('Страница','Page'),()=>{mode='topic';renderQuestion();draw();},{key:'topic'});
      }else{
        b.append(n('p',turns.length?t('Продолжим этот пример?','Continue this example?'):t('Вопрос по учебнику','Ask about the textbook'),'learn-reply'));
        button(ctx,f,t('Упражнение','Practice'),()=>ask(t('Дай упражнение','Give me a practice question')),{key:'practice'});
        button(ctx,f,t('Страница','Page'),()=>{mode='topic';renderQuestion();draw();},{key:'topic'});
      }
    });
  }
  renderQuestion();draw();
}


function traceNetwork(ctx,kind){
  const root=n('div',null,'learn-network');root.dataset.routeKind=kind;
  const art=sv('svg',{viewBox:'0 0 200 71','aria-hidden':'true'});
  const cloud=kind==='cloud';
  const bend=cloud?'M20 52 H54 V20 H108 V44 H181':'M20 44 H97 H181';
  const wires=cloud?['M20 52 H54 V20 H108 V44 H181','M20 44 H48 V11 H114 V37 H181','M20 59 H60 V28 H102 V51 H181']:
    ['M20 44 H181','M20 36 H73 V21 H118 V36 H181','M20 51 H72 V64 H117 V51 H181'];
  for(const d of wires)art.append(sv('path',{d,fill:'none',stroke:'#628777a0','stroke-width':'1.4','stroke-linejoin':'round'}));
  const pulse=sv('path',{d:bend,fill:'none',stroke:'#d5f5a3','stroke-width':'2.7','stroke-linecap':'round','stroke-linejoin':'round',pathLength:100});
  pulse.classList.add('learn-net-pulse');art.append(pulse);
  const nodes=[[20,cloud?52:44],[cloud?83:98,cloud?20:44],[181,44]];
  for(const [index,[x,y]] of nodes.entries()){
    const c=sv('circle',{cx:x,cy:y,r:index===1?7:6,fill:'#223e36',stroke:'#a7cd89','stroke-width':'2'});
    c.dataset.learnNode=String(index);art.append(c);
  }
  const a=n('div',null,'learn-net-labels');
  a.append(n('span',l(ctx,'Вход','Input')),
    n('span',kind==='cloud'?l(ctx,'Облако','Cloud'):l(ctx,'На устройстве','On device')),
    n('span',l(ctx,'Результат','Result')));
  root.append(art,a);return root;
}
function routeModels(host,ctx){
  const m=manage(ctx,host,'chip'),t=m.t,later=timer(ctx);
  let location='local',format='text',profile='text',view='location',done='',consent=false,routeStep=0;
  function move(next,s){view=next;draw();stage(ctx,s);}
  function inspect(){
    if(format==='image'&&profile!=='vision'){
      done=t('Для фото нужна модель Vision.','Choose a vision model for photos.');
      move('error',1);m.say(done);return;
    }
    if(location==='cloud'&&!consent){move('consent',1);return;}
    routeStep=0;move('trace',1);
    later(()=>{routeStep=1;stepColor();m.say(t('Профиль подходит','Profile matches'));},245);
    later(()=>{
      routeStep=2;stepColor();
      done=location==='local'?t('Текст остаётся на устройстве.','Text stays on-device.'):
        format==='image'?t('Vision подошла. Фото не отправлено.','Vision matches. No image sent.'):
          t('Текстовый профиль подошёл. Ничего не отправлено.','Text profile matches. Nothing sent.');
      if(noMotion()){move('result',2);m.say(done);}
      else later(()=>{move('result',2);m.say(done)},170);
    },525);
  }
  function stepColor(){const a=m.body.querySelector('.learn-network');if(a)a.dataset.routeStep=String(routeStep);}
  function draw(){
    m.root.dataset.learnFlow=view;
    m.paint('LESSAI',t('УЧЕБНЫЙ МАРШРУТ','SAMPLE ROUTE'),(b,f)=>{
      if(view==='location'){
        b.append(traceNetwork(ctx,location));
        button(ctx,f,t('На телефоне','On device'),()=>{location='local';profile='text';consent=false;move('kind',1);},{primary:true,key:'local'});
        button(ctx,f,t('В облаке','Cloud'),()=>{location='cloud';profile='text';consent=false;move('kind',1);},{key:'cloud'});
      }else if(view==='kind'){
        b.append(n('b',location==='local'?t('Локальный маршрут','Local route'):t('Облачный маршрут','Cloud route'),'learn-small'));
        const kind=select(b,t('Тип запроса','Request type'),[['text',t('Текстовый вопрос','Text question')],['image',t('Пример фото','Sample photo')]],format);
        button(ctx,f,t('Назад','Back'),()=>move('location',0),{key:'back'});
        button(ctx,f,t('К модели','Choose model'),()=>{format=kind.value;move('model',1);},{key:'profiles',primary:true});
      }else if(view==='model'){
        const pick=select(b,t('Профиль модели','Model profile'),location==='cloud'?
          [['text',t('Текстовая модель','Text model')],['vision',t('Модель Vision','Vision model')]]:
          [['text','.task · '+t('текст','text')]],profile);
        b.prepend(n('b',format==='image'?t('Вход: фото','Input: photo'):t('Вход: текст','Input: text'),'learn-small'));
        button(ctx,f,t('Назад','Back'),()=>move('kind',1),{key:'back'});
        button(ctx,f,t('Проверить','Check'),()=>{profile=pick.value;inspect();},{primary:true,key:'check'});
      }else if(view==='consent'){
        b.append(n('b',t('Подтверди облачный выбор','Confirm cloud choice'),'learn-reply'),
          n('p',t('Сайт ничего не отправит.','The site sends nothing.'),'learn-small'));
        button(ctx,f,t('Отмена','Cancel'),()=>move('model',1),{key:'cancel'});
        button(ctx,f,t('Продолжить демо','Continue demo'),()=>{consent=true;inspect();},{primary:true,key:'confirm'});
      }else if(view==='trace'||view==='result'){
        b.append(traceNetwork(ctx,location));
        stepColor();
        if(view==='trace'){
          m.root.dataset.processing='true';
          f.append(n('span',t('Проверка совместимости','Checking compatibility'),'learn-small'));
        }else{
          m.root.removeAttribute('data-processing');
          b.append(n('output',done,'learn-small'));
          button(ctx,f,t('Другой маршрут','New route'),()=>move('location',0),{primary:true,key:'restart'});
        }
      }else{
        m.root.removeAttribute('data-processing');
        b.append(n('p',done,'learn-reply'));
        button(ctx,f,t('Сменить профиль','Change profile'),()=>move('model',1),{primary:true,key:'model'});
        button(ctx,f,t('Начать заново','Start over'),()=>move('location',0),{key:'restart'});
      }
    });
  }
  draw();
}

const studyData=[
  {id:'area',title:['Площадь треугольника','Triangle area'],page:42,formula:['S = a · h / 2','A = b · h / 2'],
   summary:['Умножь основание на высоту и раздели на два.','Multiply base by height, then divide by two.'],
   cards:[
     {q:['Как найти площадь?','How do you find the area?'],a:['S = ah / 2','A = bh / 2']},
     {q:['Какой угол у высоты?','What angle does the height make?'],a:['90°','90°']}
   ],
   practice:[
     {q:['Основание 8, высота 5','Base 8, height 5'],r:20,ex:'8 × 5 ÷ 2 = 20'},
     {q:['Основание 6, высота 4','Base 6, height 4'],r:12,ex:'6 × 4 ÷ 2 = 12'}
   ]},
  {id:'median',title:['Медиана треугольника','Triangle median'],page:27,formula:['BM = MC','BM = MC'],
   summary:['Медиана ведёт из вершины к середине противоположной стороны.','A median links a vertex to the midpoint of the opposite side.'],
   cards:[
     {q:['Куда идёт медиана?','Where does a median go?'],a:['К середине стороны','To the midpoint']},
     {q:['Сколько медиан?','How many medians?'],a:['Три','Three']}
   ],
   practice:[
     {q:['Найди половину 14 см','Find half of 14 cm'],r:7,ex:'14 ÷ 2 = 7'},
     {q:['Две половины по 6 см','Two halves of 6 cm each'],r:12,ex:'6 × 2 = 12'}
   ]}
];
function diagrams(kind){
  const art=sv('svg',{viewBox:'0 0 55 45','aria-hidden':'true',fill:'none',stroke:'currentColor','stroke-linecap':'round','stroke-linejoin':'round','stroke-width':1.4});
  if(kind==='notes'){
    art.append(sv('path',{d:'M11 6H37L44 13V39H11Z M37 6V13H44 M17 19H39 M17 24H36 M17 29H29 M17 34H35'}));
  }else if(kind==='cards'){
    art.append(sv('path',{d:'M16 15 42 9 48 32 22 37Z M8 13l27-6 4 21-27 6z M17 21l11-3'}));
  }else{
    art.append(sv('path',{d:'M9 35 24 10 45 35H9Z M24 11V35 M24 30H29V35'}));
  }
  return art;
}
function packStage(host,ctx){
  const m=manage(ctx,host,'wallet'),t=m.t;
  let subject=studyData[0],view='topic',card=0,act=0,known=false,response='',done=new Set();
  const tr=a=>a[ctx.lang==='en'?1:0];
  function show(v,s){view=v;draw();stage(ctx,s);}
  function draw(){
    m.root.dataset.learnPack=view;
    m.paint('STUDY PACK',view==='topic'?t('НАБОР','PACK'):t('СТР. ','P. ')+subject.page,(b,f)=>{
      if(view==='topic'){
        const x=select(b,t('Тема набора','Study topic'),studyData.map(q=>[q.id,tr(q.title)]),subject.id);
        button(ctx,f,t('Собрать набор','Open study pack'),()=>{
          subject=studyData.find(q=>q.id===x.value);card=act=0;known=false;response='';done=new Set();
          show('sheets',1);m.say(t('Три материала','Three materials'));
        },{key:'open',primary:true});
      }else if(view==='sheets'){
        const stack=b.appendChild(n('div',null,'learn-sheets'));
        const items=[['notes',t('Конспект','Notes')],['cards',t('Карточки','Flashcards')],['practice',t('Практика','Practice')]];
        for(const [k,name] of items){
          const page=button(ctx,stack,name,()=>show(k,2),{key:k,label:name,append:diagrams(k)});
          page.classList.add('learn-sheet');page.dataset.sheet=k;
          if(done.has(k))page.dataset.reviewed='';
        }
        button(ctx,f,t('Другая тема','Change topic'),()=>show('topic',0),{key:'other'});
      }else if(view==='notes'){
        const paper=b.appendChild(n('article',null,'learn-handout'));
        paper.append(n('strong',subject.formula[ctx.lang==='en'?1:0],'learn-math'),
                     n('p',tr(subject.summary),'learn-small'));
        done.add('notes');
        button(ctx,f,t('К материалам','To materials'),()=>show('sheets',1),{key:'materials',primary:true});
      }else if(view==='cards'){
        const pick=subject.cards[card],paper=b.appendChild(n('article',tr(known?pick.a:pick.q),'learn-handout'));
        paper.dataset.cardSide=known?'answer':'question';
        button(ctx,f,known?t('Следующая','Next card'):t('Перевернуть','Flip card'),()=>{
          if(!known){known=true;done.add('cards');m.say(tr(pick.a));}
          else{known=false;card=(card+1)%subject.cards.length;}
          draw();
        },{key:'flip',primary:true});
        button(ctx,f,t('К материалам','To materials'),()=>show('sheets',1),{key:'materials'});
      }else if(view==='practice'){
        const x=subject.practice[act];
        b.append(n('p',tr(x.q),'learn-question-short'));
        let a;
        const f0=form(ctx,b,()=>{
          const raw=a.value.trim().replace(',','.');
          if(!/^[+\u2212-]?(?:\d+(?:\.\d*)?|\.\d+)$/.test(raw)){a.setAttribute('aria-invalid','true');m.say(t('Введи число','Enter a number'));return;}
          const v=+raw.replace('\u2212','-');
          response=(Math.abs(v-x.r)<.0001?t('Верно: ','Correct: '):t('Проверь: ','Review: '))+x.ex;
          done.add('practice');show('checked',2);m.say(response);
        });
        a=field(f0,t('Числовой ответ','Numeric answer'),'',{props:{inputMode:'decimal',autocomplete:'off',maxLength:12,placeholder:t('Ответ','Answer')}});
        button(ctx,f,t('Проверить','Check answer'),()=>f0.requestSubmit(),{key:'check',primary:true});
        button(ctx,f,t('К материалам','To materials'),()=>show('sheets',1),{key:'materials'});
      }else{
        b.append(n('output',response,'learn-handout'));
        button(ctx,f,t('Следующее','Next exercise'),()=>{act=(act+1)%subject.practice.length;show('practice',2);},{key:'next',primary:true});
        button(ctx,f,t('К материалам','To materials'),()=>show('sheets',1),{key:'materials'});
      }
    });
  }
  draw();
}
window.LessonTryStudy=Object.freeze({...old,ai:labChat,aiModels:routeModels,study:packStage});
})();

