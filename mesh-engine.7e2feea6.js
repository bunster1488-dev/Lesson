/* Lesson: low-poly studio models. World coordinates are X-right, Y-up, Z-front.
   No textures, network requests, continuous loops or DOM-owned compositing. */
(() => {
'use strict';
const TAU=2*Math.PI;
const mat=(r,g,b,rough=.5,metal=.3)=>[r,g,b,rough,metal];
const graphite=mat(.15,.18,.16,.4,.7), frame=mat(.44,.5,.44,.33,.83);
const black=mat(.051,.075,.061,.26,.38), rubber=mat(.12,.23,.162,.71,.03);
const green=mat(.34,.60,.26,.39,.47), lime=mat(.66,.88,.45,.44,.17);
const slate=mat(.27,.39,.37,.4,.67), silvery=mat(.57,.64,.58,.35,.91);
const violet=mat(.38,.36,.50,.41,.58), copper=mat(.67,.48,.29,.39,.78);
const paper=mat(.75,.81,.65,.83,.02), edge=mat(.55,.66,.43,.65,.08);
const linen=mat(.23,.41,.27,.72,.09), ink=mat(.108,.20,.137,.74,.02);
const led=mat(.51,.77,.37,.45,.17);
const pi=Math.PI;
const clamp=(x,l,h)=>Math.max(l,Math.min(x,h));
const cross=(a,b)=>[a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]];
const minus=(a,b)=>a.map((v,i)=>v-b[i]);
const norm=a=>{const h=Math.hypot(...a)||1;return a.map(v=>v/h);};
const rot=(a,t)=>{const c=Math.cos(t),s=Math.sin(t);return[c*a[0]-s*a[1],s*a[0]+c*a[1],a[2]];};
function builder(){
 const data=[]; const put=(p,n,c)=>data.push(...p,...n,...c);
 const tri=(a,b,c,m,na,nb,nc)=>{const n=norm(cross(minus(b,a),minus(c,a))); put(a,na||n,m);put(b,nb||n,m);put(c,nc||n,m);};
 const quad=(a,b,c,d,m,ns)=>{tri(a,b,c,m,ns?.[0],ns?.[1],ns?.[2]);tri(a,c,d,m,ns?.[0],ns?.[2],ns?.[3]);};
 function rr(w,h,r,steps){
  const points=[];
  for(let side=0;side<4;side++){
   const a=side*pi/2, x=(side===0||side===3?1:-1)*(w/2-r), y=(side<2?1:-1)*(h/2-r);
   for(let i=0;i<=steps;i++){
    const angle=a+pi*.5*i/steps;
    points.push([x+r*Math.cos(angle),y+r*Math.sin(angle),angle]);
   }
  }
  return points;
 }
 // Five continuous bevel rings with actual face, bevel and wall normals.
 function slab(x,y,z,w,h,d,m,opts={}){
  const r=clamp(opts.r??.05,.001,Math.min(w,h)/2-.001);
  // The outer radius gets an actual smooth arc; keep micro-engraving inexpensive.
  const steps=Math.max(opts.steps??2,r>.085?10:r>.047?7:r>.019?5:2);
  const b=Math.min(opts.b??.021,r*.64,d*.33);
  const local=rr(w,h,r,steps), angle=(opts.turn??0)*pi/180;
  const pos=(p,inset,k)=>{const a=rot([p[0]-inset*Math.cos(p[2]),p[1]-inset*Math.sin(p[2]),k],angle);return[a[0]+x,a[1]+y,a[2]+z];};
  const bands=r>.04?5:3;
  const bevel=(side,i)=>{
    const t=(i/bands)*pi*.5;
    return [side*(d*.5-b+b*Math.sin(t)),b*(1-Math.cos(t)),side*Math.sin(t)];
  };
  const rings=[...Array.from({length:bands+1},(_,i)=>bevel(-1,bands-i)),
               ...Array.from({length:bands+1},(_,i)=>bevel(1,i))];
  const nn=(p,f)=>rot([Math.cos(p[2])*Math.sqrt(1-f*f),Math.sin(p[2])*Math.sqrt(1-f*f),f],angle);
  for(let j=0;j<local.length;j++){
   const a=local[j],c=local[(j+1)%local.length];
   for(let k=0;k<rings.length-1;k++){
    const [az,ai,af]=rings[k], [bz,bi,bf]=rings[k+1];
    quad(pos(a,ai,az),pos(c,ai,az),pos(c,bi,bz),pos(a,bi,bz),
      (k>1&&k<bands)||(k>bands+1&&k<bands*2)?(opts.rim||m):m,[nn(a,af),nn(c,af),nn(c,bf),nn(a,bf)]);
   }
   const f=[0,0,1],l=[0,0,-1];
   tri([x,y,z+d*.5],pos(a,b,d*.5),pos(c,b,d*.5),opts.front||m,f,f,f);
   tri([x,y,z-d*.5],pos(c,b,-d*.5),pos(a,b,-d*.5),opts.back||m,l,l,l);
  }
 }
 // A turned surface around local Z. rings: frontward ordered [radius, z, outward-Z normal].
 function disk(x,y,z,rings,m,segments=24){
  for(let i=0;i<segments;i++){
   const a=i*TAU/segments,b=(i+1)*TAU/segments;
   const p=(s,t)=>[x+s[0]*Math.cos(t),y+s[0]*Math.sin(t),z+s[1]];
   const n=(s,t)=>[Math.cos(t)*Math.sqrt(1-s[2]*s[2]),Math.sin(t)*Math.sqrt(1-s[2]*s[2]),s[2]];
   for(let j=0;j<rings.length-1;j++){const s=rings[j],t=rings[j+1];
    quad(p(s,a),p(s,b),p(t,b),p(t,a),s[3]||m,[n(s,a),n(s,b),n(t,b),n(t,a)]);
   }
  }
 }
 function puck(x,y,z,r,d,m,front=m,rim=m,segments=24){
  segments=Math.max(segments,r>.13?52:r>.055?32:r>.027?22:12);
  const b=Math.min(r*.13,d*.34), dn=d*.5;
  const rings=[[0,-dn,-1]];
  for(let i=5;i>=0;i--){const t=i*pi/10;rings.push([r-b+b*Math.cos(t),-dn+b-b*Math.sin(t),-Math.sin(t),i===0?m:rim]);}
  for(let i=0;i<=5;i++){const t=i*pi/10;rings.push([r-b+b*Math.cos(t),dn-b+b*Math.sin(t),Math.sin(t),i===5?front:i===0?m:rim]);}
  rings.push([0,dn,1,front]);disk(x,y,z,rings,m,segments);
 }
 function sphere(x,y,z,r,m,s=24,t=13){
  for(let j=0;j<t;j++){
   const a=-pi/2+j*pi/t,b=-pi/2+(j+1)*pi/t;
   for(let i=0;i<s;i++){
    const c=i*TAU/s,d=(i+1)*TAU/s;
    const n=(p,q)=>[Math.cos(p)*Math.cos(q),Math.sin(p),Math.cos(p)*Math.sin(q)];
    const ns=[n(a,c),n(a,d),n(b,d),n(b,c)];
    quad(...ns.map(v=>[x+r*v[0],y+r*v[1],z+r*v[2]]),m,ns);
   }
  }
 }
 function cone(x,y,z,r,h,m,s=52){
  for(let i=0;i<s;i++){
   const a=i*TAU/s,b=(i+1)*TAU/s;
   const p=t=>[x+r*Math.cos(t),y,z+r*Math.sin(t)];
   const n=t=>norm([Math.cos(t),r/h,Math.sin(t)]);
   tri(p(a),p(b),[x,y+h,z],m,n(a),n(b),n((a+b)/2));
   const down=[0,-1,0];
   tri([x,y,z],p(b),p(a),ink,down,down,down);
  }
 }
 const line=(x1,y1,x2,y2,z,w,c)=>{
  const dx=x2-x1,dy=y2-y1;
  slab((x1+x2)/2,(y1+y2)/2,z,Math.hypot(dx,dy)+w*.25,w,.012,c,{r:w*.4,b:.002,turn:180*Math.atan2(dy,dx)/pi,steps:1});
 };
 function platform(y,r,d){
  const start=data.length;
  puck(0,0,0,r,d,graphite,slate,silvery,26);
  for(let i=start;i<data.length;i+=11){
    const yp=data[i+1],yn=data[i+4];
    data[i+1]=data[i+2]+y;data[i+2]=-yp;data[i+4]=data[i+5];data[i+5]=-yn;
  }
 }
 function mark(x1,y1,x2,y2,z,w,c){
   const ff=norm([y2-y1,x1-x2,0]),u=ff[0]*w*.5,v=ff[1]*w*.5,n=[0,0,1];
   quad([x1+u,y1+v,z],[x2+u,y2+v,z],[x2-u,y2-v,z],[x1-u,y1-v,z],c,[n,n,n,n]);
 }
 return {data,slab,puck,sphere,cone,line,platform,mark};
}

function devices(b,{w=.72,h=.90,d=.22,tint=frame}={}){
 b.slab(0,0,0,w,h,d,graphite,{r:.105,rim:tint,back:rubber,b:.034,steps:4});
 b.slab(0,0,d*.51,w-.045,h-.045,.016,black,{r:.085,steps:3});
 b.slab(-.1,-h*.5-.009,-.01,.096,.016,.082,silvery,{r:.005,b:.002,steps:1});
 return d*.53;
}
function screen(b,x,y,z,w,h,tint=lime){
 b.slab(x,y,z+.009,w+.034,h+.034,.024,frame,{r:.037,b:.006});
 b.slab(x,y,z+.025,w,h,.016,tint,{r:.033,b:.004});
}
const bar=(b,x,y,z,w,h,tint=lime)=>b.slab(x,y,z,w,h,.014,tint,{r:h*.34,b:.003,steps:1});
function ticks(b,x,y,z,n,span){
 for(let i=0;i<n;i++)bar(b,x,y-i*.075,z,span*(1-i*.13),.018,i===0?green:edge);
}
const glyphs={
  0:'abcdef',1:'bc',2:'abged',3:'abgcd',4:'fgbc',5:'afgcd',6:'afegcd',7:'abc',8:'abcdefg',9:'abfgcd',
  '+':'gh', '−':'g', '×':'ij', '=':'kl', '.':'m'
};
const segments={a:[-.32,.5,.32,.5],b:[.35,.49,.35,.035],c:[.35,-.035,.35,-.49],d:[-.32,-.5,.32,-.5],e:[-.35,-.49,-.35,-.035],f:[-.35,.035,-.35,.49],g:[-.32,0,.32,0],h:[0,-.345,0,.345],i:[-.31,-.34,.31,.34],j:[-.31,.34,.31,-.34],k:[-.32,.125,.32,.125],l:[-.32,-.125,.32,-.125],m:[-.03,-.48,.035,-.48]};
function glyph(b,g,x,y,z,size,c,thick=.072){
 for(const a of glyphs[g]||''){const [x1,y1,x2,y2]=segments[a];
  b.mark(x+x1*size,y+y1*size,x+x2*size,y+y2*size,z,size*thick,c);
 }
}
function keys(b,t,z){
 const keys=['7','8','9','+','4','5','6','−','1','2','3','×','0','.','0','='];
 for(let row=0;row<4;row++) for(let col=0;col<4;col++){
  const x=(col-1.5)*.135,y=t-row*.119,cap=col===3?(row===3?lime:green):mat(.186,.251,.198,.55,.16);
  b.slab(x,y,z,.107,.092,.053,cap,{r:.027,rim:col===3?edge:slate,b:.014,steps:4});
  glyph(b,keys[row*4+col],x,y,z+.027,.044,col===3?ink:paper,.099);
 }
}
function book(b,{color=linen,w=.70,h=.91,d=.19}={}){
 b.slab(.014,0,0,w-.035,h-.046,d,paper,{r:.043,steps:1});
 for(let i=0;i<5;i++) b.slab(w/2-.014,0,-d*.38+i*d*.19,.008,h-.086,.006,edge,{r:.001,b:.001,steps:1});
 for(const p of [-1,1])b.slab(0,0,p*(d*.5+.005),w,h,.035,color,{r:.057,rim:green,b:.009,steps:3});
 b.slab(-w/2+.042,0,0,.101,h-.012,d+.052,color,{r:.048,rim:green,steps:3});
 return d*.5+.045;
}
function card(b,x,y,z,w,h,turn,col){
 b.slab(x,y,z,w,h,.052,col,{r:.066,b:.009,turn,steps:3});
}
function clipboard(b,tint=linen){
 b.slab(0,0,0,.74,.91,.14,tint,{r:.063,b:.023,rim:green,steps:3});
 for(let i=0;i<3;i++)card(b,.004+i*.005,-.009-i*.009,.077+i*.016,.64,.80,i-1,paper);
 b.slab(0,.405,.13,.254,.121,.085,frame,{r:.037,rim:silvery,b:.021,steps:3});
 return .161;
}
function star(b,x,y,z,s,col){
 for(let i=0;i<4;i++){const a=i*pi/4;b.line(x-Math.cos(a)*s,y-Math.sin(a)*s,x+Math.cos(a)*s,y+Math.sin(a)*s,z,.017,col);}
}
const models={
 calc(b){
  const z=devices(b,{w:.74,h:.91,d:.247,tint:silvery});
  screen(b,0,.285,z,.574,.164,mat(.60,.79,.41,.49,.23));
  const numbers=['0','1','9','2'],dp=z+.035;
  for(let i=0;i<4;i++)glyph(b,numbers[i],-.111+i*.086,.29,dp,.077,ink,.083);
  glyph(b,'.',.025,.29,dp,.078,ink,.080);
  bar(b,-.224,.344,dp,.043,.010,ink);
  keys(b,.095,z+.03);
  for(const x of [-.21,.21])b.puck(x,.379,-.124,.025,.012,graphite,silvery,slate);
 },
 graph(b){
 // Desktop graph instrument: wide screen, exposed pedestal and anodized foot.
 b.slab(0,-.379,.044,.64,.081,.443,graphite,{r:.038,rim:silvery,b:.025,steps:5});
 b.slab(0,-.248,-.084,.19,.258,.155,slate,{r:.046,rim:frame,b:.025,steps:6,turn:-3});
 b.slab(0,.128,0,.91,.577,.182,graphite,{r:.069,rim:slate,b:.029,steps:6});
 b.slab(0,.128,.097,.854,.517,.028,silvery,{r:.057,rim:frame,b:.008});
 b.slab(0,.134,.117,.815,.482,.018,mat(.061,.118,.089,.28,.34),{r:.049,b:.006,rim:slate});
 const q=.127;
 for(let i=-4;i<=4;i++){const x=i*.076,grid=i===0?silvery:slate;
   b.mark(x,-.07,x,.334,q,i===0?.014:.005,grid);
   if(Math.abs(i)<4){const y=i*.062+.128;
      b.mark(-.341,y,.341,y,q,i===0?.013:.005,grid);}
 }
 for(let i=-18;i<18;i++){const a=i*.0166,v=x=>-.044+x*x*3.77;
  b.mark(a,v(a),a+.0166,v(a+.0166),q+.001,.021,lime);}
 b.puck(0,-.044,q+.008,.016,.011,lime,paper,edge,20);
 for(const x of [-.286,.286]) b.puck(x,-.124,.112,.025,.018,slate,x<0?green:silvery,frame,20);
 b.slab(0,.142,-.099,.477,.105,.044,slate,{r:.042,rim:frame,b:.014,steps:3});
 for(let i=0;i<4;i++)b.mark(-.122,.115+i*.02,.122,.115+i*.02,-.123,.008,ink);
 },
 photomath(b){const z=devices(b,{w:.71,h:.79,d:.29,tint:slate}); b.puck(0,.03,z+.038,.238,.113,frame,black,silvery);b.puck(0,.03,z+.110,.16,.085,slate,mat(.22,.40,.37,.17,.81),green);
 b.puck(0,.03,z+.172,.087,.042,black,black,slate);b.puck(-.25,.285,z+.02,.043,.035,lime);},
 scan(b){const z=clipboard(b,slate); for(let i=0;i<4;i++){let x=(i%2-.5)*.42,y=(i<2?.23:-.27); b.line(x,y,x+(x<0?.10:-.10),y,z,.018,green);b.line(x,y,x,y+(y<0?.085:-.085),z,.018,green);}ticks(b,0,.104,z,3,.27);b.line(-.27,-.11,.27,-.11,z+.026,.024,lime);},
 cards(b){card(b,-.13,-.054,-.09,.59,.77,-14,slate);card(b,.12,-.024,-.005,.59,.77,16,linen);card(b,0,.01,.10,.60,.79,-4,mat(.48,.64,.33,.74,.11));b.puck(0,.06,.141,.122,.026,green,ink,frame);
 b.puck(0,.06,.156,.103,.015,ink,ink,mat(.51,.66,.39,.43,.32));star(b,0,.06,.17,.058,lime);
 b.mark(-.175,-.185,.145,-.163,.13,.014,ink);b.mark(-.139,-.233,.096,-.217,.13,.012,ink);
 for(const x of [-.224,.218]) b.puck(x,.277,.134,.017,.008,edge,edge,green,14);},
 library(b){b.slab(-.25,0,-.055,.238,.873,.241,slate,{r:.045,rim:silvery,steps:3,turn:9}); const z=book(b,{w:.57,d:.20}); b.slab(.17,.03,z+.018,.113,.75,.022,green,{r:.017,steps:2});star(b,-.055,.10,z+.014,.095,lime);bar(b,-.058,-.106,z+.01,.204,.019,paper);},
 pdfSearch(b){const z=book(b,{color:slate});b.puck(.06,.03,z+.054,.213,.073,silvery,black,frame);b.puck(.06,.03,z+.106,.168,.034,slate,mat(.32,.50,.42,.18,.75));b.slab(.235,-.192,z+.049,.083,.30,.084,graphite,{r:.033,turn:38,rim:silvery,steps:3});},
 ai(b){ const z=devices(b,{w:.72,h:.83,tint:silvery}); b.slab(-.055,.12,z+.061,.48,.28,.093,green,{r:.096,b:.02,steps:3});b.slab(.093,-.145,z+.08,.39,.24,.09,rubber,{r:.087,b:.019,rim:frame});ticks(b,-.034,.155,z+.116,2,.264);star(b,.091,-.14,z+.134,.053,lime);},
 geometry(b){b.platform(-.343,.365,.103);b.cone(0,-.29,-.027,.27,.73,green);b.sphere(.274,-.218,.093,.073,copper);b.sphere(-.27,-.235,.104,.056,silvery);},
 aiModels(b){b.slab(0,0,0,.65,.76,.25,slate,{r:.093,rim:silvery,b:.031,steps:4}); for(let i=0;i<3;i++){const y=(i-1)*.211;b.slab(0,y,.159,.52,.164,.071,graphite,{r:.04,rim:frame,b:.013,steps:2});bar(b,-.055,y,.203,.245,.019,slate);b.puck(.165,y,.204,.023,.017,lime);}},
 study(b){const z=book(b,{color:linen});card(b,.114,.013,z+.037,.397,.51,13,paper); card(b,-.111,-.046,z+.083,.374,.46,-13,lime);star(b,-.11,-.032,z+.118,.070,ink);},
 smartToday(b){const z=devices(b,{w:.66,h:.81,tint:copper});b.puck(0,.096,z+.037,.204,.051,copper,black,frame);star(b,0,.096,z+.079,.12,lime);ticks(b,0,-.198,z+.021,2,.316);},
 examPrep(b){const z=clipboard(b,copper);for(let i=0;i<4;i++){const y=.221-i*.128;b.slab(-.18,y,z,.05,.05,.026,i<3?green:rubber,{r:.009,steps:1});bar(b,.047,y,z,.29,.019,edge);}},
 plan(b){b.slab(0,0,0,.79,.78,.183,graphite,{r:.078,rim:silvery,steps:3});card(b,0,-.021,.112,.67,.64,0,paper);for(let i=-1;i<=1;i++)for(let j=-1;j<=1;j++)b.slab(i*.177,j*.139-.034,.151,.106,.076,.027,i+j===0?green:edge,{r:.017,steps:1});for(const x of [-.203,.203])b.slab(x,.352,.14,.069,.159,.074,frame,{r:.032,b:.016,steps:3});},
 focus(b){const z=devices(b,{w:.68,h:.93});b.puck(0,.075,z+.045,.218,.085,green,black,silvery);b.puck(0,.075,z+.099,.152,.019,black);
 b.line(0,.074,.074,.161,z+.118,.024,lime);b.line(-.042,.037,0,.074,z+.119,.019,lime);bar(b,0,-.271,z+.027,.263,.02,lime);},
 lessonCoach(b){const z=devices(b,{w:.72,h:.87,tint:slate});b.slab(0,.074,z+.041,.53,.336,.115,slate,{r:.081,b:.024,rim:silvery,steps:3});star(b,0,.07,z+.108,.101,lime);ticks(b,0,-.22,z+.02,2,.34);},
 changes(b){const z=clipboard(b,linen);b.line(-.23,.04,.2,.04,z+.029,.051,green);b.line(.08,.151,.2,.04,z+.029,.041,green);b.line(.2,.04,.08,-.073,z+.029,.041,green);bar(b,0,-.19,z+.01,.312,.022,edge);},
 absent(b){const z=devices(b,{w:.67,h:.85,tint:copper});b.puck(0,.05,z+.053,.216,.094,green,lime,frame);for(const x of [-.054,.054]) b.slab(x,.05,z+.11,.056,.189,.036,rubber,{r:.016,steps:2});},
 tasks(b){const z=clipboard(b); for(let i=0;i<3;i++){let y=.196-i*.147;b.puck(-.199,y,z+.012,.042,.035,i===2?edge:green);b.line(-.21,y,-.2,y-.01,z+.036,.011,paper);b.line(-.20,y-.01,-.181,y+.011,z+.036,.011,paper);bar(b,.035,y,z+.014,.28,.019,edge);}},
 notes(b){const z=book(b,{color:slate});for(let i=0;i<4;i++)bar(b,.025,.18-i*.081,z+.023,.33,.018,paper); b.slab(.28,-.083,z+.073,.075,.67,.079,copper,{r:.035,rim:silvery,turn:-20,steps:3});},
 grades(b){const z=devices(b,{w:.72,h:.81,tint:copper});for(let i=0;i<4;i++){const h=.16+i*.104;b.slab((i-1.5)*.125,-.254+h/2,z+.039,.09,h,.071,i===3?lime:green,{r:.017,rim:frame,b:.012,steps:2});}star(b,.216,.271,z+.048,.072,copper);},
 alerts(b){
 b.puck(0,0,0,.363,.294,frame,black,silvery,52);
 b.puck(0,0,.145,.313,.046,slate,black,silvery);
 b.puck(0,0,.163,.287,.023,black,mat(.041,.093,.072,.36,.25),green);
 for(let i=0;i<48;i++){const a=i*TAU/48,c=Math.cos(a),s=Math.sin(a),f=i%4===0?.225:.246;
   b.mark(c*f,s*f,c*.266,s*.266,.177,i%4===0?.015:.006,i%4===0?paper:edge);}
 glyph(b,'1',-.024,.195,.178,.044,paper);glyph(b,'2',.018,.195,.178,.044,paper);
 b.mark(-.015,-.018,.106,.136,.190,.020,lime);b.mark(-.025,-.013,-.146,.046,.19,.024,silvery);
 b.mark(.019,.020,.131,-.155,.192,.007,copper);
 b.puck(0,0,.186,.033,.020,frame,copper,silvery);
 for(const x of [-.195,.195]){
  b.puck(x,.338,-.056,.089,.096,copper,copper,silvery,32);
  b.puck(x,.338,-.066,.052,.119,graphite,copper,frame,24);
 }
 },
 widget(b){const z=devices(b,{w:.71,h:.88,tint:slate});b.slab(0,.059,z+.053,.735,.368,.097,green,{r:.078,rim:frame,b:.024,steps:4});bar(b,0,.118,z+.109,.46,.06,lime);bar(b,-.08,-.005,z+.109,.254,.028,paper);},
 setup(b){const z=devices(b,{w:.72,h:.85});for(let i=0;i<3;i++){const y=(i-1)*.195; b.slab(0,y,z+.028,.494,.069,.039,rubber,{r:.031,steps:2});b.puck((i-1)*.112,y,z+.065,.061,.056,i===1?copper:frame,lime,silvery);}},
 backup(b){b.slab(0,-.117,0,.71,.544,.357,linen,{r:.068,rim:green,b:.031,steps:3});b.slab(0,.15,.01,.758,.14,.386,graphite,{r:.041,rim:silvery,steps:2});card(b,0,.273,-.015,.448,.34,-8,paper);b.slab(0,-.078,.188,.255,.14,.054,frame,{r:.030,rim:silvery,steps:2});bar(b,0,-.075,.219,.132,.022,black);},
 updates(b){ const z=devices(b,{w:.72,h:.85,tint:green});b.puck(0,.014,z+.039,.211,.093,green,black,silvery);b.line(0,.145,0,-.086,z+.097,.044,lime);b.line(-.1,.004,0,-.093,z+.097,.037,lime);b.line(.1,.004,0,-.093,z+.097,.037,lime);},
 wear(b){b.slab(0,0,-.08,.389,1.0,.135,rubber,{r:.081,rim:frame,b:.026,steps:4});for(let i=0;i<4;i++)bar(b,0,-.313-i*.039,.002,.072,.011,black);
 b.slab(0,.035,.044,.573,.637,.234,graphite,{r:.125,rim:silvery,b:.037,steps:5});b.slab(.283,.043,.051,.065,.111,.093,frame,{r:.031,steps:2});screen(b,0,.035,.161,.477,.529,black);
 b.puck(0,.075,.199,.175,.023,green,black,frame);
 for(let i=0;i<48;i++){const a=i*TAU/48,c=Math.cos(a),s=Math.sin(a),r=i%4===0?.136:.149;
   b.mark(c*r,.075+s*r,c*.162,.075+s*.162,.214,i%4===0?.012:.005,i%4===0?lime:slate);}
 b.mark(0,.075,.060,.131,.217,.013,lime);b.mark(-.048,.039,0,.075,.217,.013,silvery);
 b.puck(0,.075,.215,.019,.013,slate,silvery,copper);
 for(const [i,g] of [...'0932'].entries())glyph(b,g,-.092+i*.060,-.142,.213,.058,lime,.085);
 for(let i=0;i<4;i++)b.mark(.312,.005+i*.022,.312,.013+i*.022,.099,.009,black);},
};
const vertex=`
attribute vec3 p,n,c;
attribute vec2 surface;
uniform mat3 turn;
uniform vec2 center, viewport;
uniform float size, layer, focal;
varying vec3 normal,color,point;
varying vec2 material;
void main(){
 vec3 q=turn*p;
 normal=turn*n; color=c; material=surface; point=q;
 float w=1.0-q.z*focal;
 vec2 offset=vec2(q.x,-q.y)*size;
 vec2 pos=(((center*w+offset)/viewport)*2.0-vec2(w))*vec2(1.,-1.);
 gl_Position=vec4(pos,layer*w-.15*q.z,w);
}`;
const fragment=`
precision mediump float;
varying vec3 normal,color,point;
varying vec2 material;
uniform float alpha;
const vec3 warm=vec3(1.0,.98,.90);
const vec3 jade=vec3(.69,1.0,.79);
const vec3 key=vec3(-.43,.64,.632);
const vec3 bounce=vec3(.716,.196,-.67);
void main(){
 vec3 n=normalize(normal), v=normalize(vec3(0.,0.,5.)-point), r=reflect(-v,n);
 float rough=material.x, metal=material.y;
 float diff=max(0.,dot(n,key));
 float fill=max(0.,dot(n,bounce));
 float horizon=.27+.12*n.y;
 float fresnel=pow(1.-max(0.,dot(n,v)),3.);
 vec3 base=color*(horizon+warm*diff*.66+jade*.31*fill);
 // A narrow window softbox, a broad overhead source and a fern rim.
 // Lobe direction stays fixed in camera space while the model rotates.
 float px=(r.x+.39)/(rough*.46+.10), py=(r.y-.51)/(.49+rough*.2);
 float py2=py*py;
 float panel=exp(-px*px-py2*py2);
 float gate=smoothstep(.03,.25,r.z);
 float reflectedStrip=max(0.,1.-abs(r.x-.33)/(rough*.18+.055));
 reflectedStrip=reflectedStrip*reflectedStrip*smoothstep(-.38,.48,r.y)*smoothstep(.12,.48,r.z);
 float sky=pow(max(0.,dot(r,vec3(.2,.82,.54))),9.+(1.-rough)*18.);
 float rim=pow(max(0.,dot(r,vec3(.76,.24,.602))),4.+(1.-rough)*22.);
 vec3 reflectance=mix(vec3(.61,.64,.57),mix(color,vec3(.73,.78,.65),.48),metal);
 float amt=(.20+metal*.43)*(1.-rough*.43);
 vec3 shine=reflectance*amt*(panel*gate*warm*1.10+sky*.72*warm+rim*.62*jade+reflectedStrip*(.26+metal*.48)*jade);
 shine+=pow(max(0.,dot(r,vec3(-.42,.62,.665))),22.+(1.-rough)*48.)*(.04+.09*metal)*warm;
 vec3 lit=base+shine+fresnel*(.075+.06*metal)*mix(warm,jade,.49);
 gl_FragColor=vec4(min(lit,vec3(1.)),alpha);
}`;
// Numeric rotation is CSS rotateY(yaw) rotateX(pitch) rotateZ(roll) converted
// into up-positive 3D. Return column-major for WebGL.
function rotation(yaw,pitch,roll){
 const s=pi/180, c=Math.cos,sn=Math.sin, y=yaw*s,x=-pitch*s,z=-roll*s;
 const cy=c(y), sy=sn(y), cx=c(x), sx=sn(x), cz=c(z), sz=sn(z);
 return [
 cy*cz+sy*sx*sz,cx*sz,-sy*cz+cy*sx*sz,
 -cy*sz+sy*sx*cz,cx*cz,sy*sz+cy*sx*cz,
 sy*cx,-sx,cy*cx
 ];
}
function create(canvas){
 let gl;
 try{gl=canvas.getContext('webgl',{alpha:true,antialias:true,depth:true,premultipliedAlpha:true,powerPreference:'low-power'});}
 catch{return null;}
 if(!gl)return null;
 const shaders=[];
 function compile(kind,code){const s=gl.createShader(kind);shaders.push(s);gl.shaderSource(s,code);gl.compileShader(s);
  if(!gl.getShaderParameter(s,gl.COMPILE_STATUS))throw new Error(gl.getShaderInfoLog(s)||'Lesson shader did not compile');return s;
 }
 const program=gl.createProgram();
 try{
  gl.attachShader(program,compile(gl.VERTEX_SHADER,vertex));
  gl.attachShader(program,compile(gl.FRAGMENT_SHADER,fragment));
  gl.linkProgram(program);
  if(!gl.getProgramParameter(program,gl.LINK_STATUS))throw new Error(gl.getProgramInfoLog(program)||'Lesson shader did not link');
 }catch(e){for(const s of shaders)gl.deleteShader(s);gl.deleteProgram(program);console.warn('Lesson 3D:',e.message);return null;}
 for(const s of shaders){gl.detachShader(program,s);gl.deleteShader(s);}
 const attribute={};for(const key of ['p','n','c','surface'])attribute[key]=gl.getAttribLocation(program,key);
 const uniforms={};for(const key of ['turn','center','viewport','size','layer','focal','alpha'])uniforms[key]=gl.getUniformLocation(program,key);
 const buffers=new Map();
 let disposed=false,lost=false;
 const contextLost=e=>{e.preventDefault();lost=true;};
 canvas.addEventListener('webglcontextlost',contextLost);
 const mesh=id=>{
  if(!Object.hasOwn(models,id))return null;
  if(buffers.has(id))return buffers.get(id);
  const b=builder();models[id](b);const v=gl.createBuffer();gl.bindBuffer(gl.ARRAY_BUFFER,v);
  gl.bufferData(gl.ARRAY_BUFFER,new Float32Array(b.data),gl.STATIC_DRAW);
  const result={v,count:b.data.length/11};buffers.set(id,result);return result;
 };
 function drawScene(items,cssWidth,cssHeight,dpr=1){
  if(disposed||lost||gl.isContextLost()||!(cssWidth>0&&cssHeight>0))return false;
  dpr=clamp(Number(dpr)||1,1,3.5);
  const w=Math.max(1,Math.round(cssWidth*dpr)),h=Math.max(1,Math.round(cssHeight*dpr));
  if(canvas.width!==w)canvas.width=w;if(canvas.height!==h)canvas.height=h;
  gl.viewport(0,0,w,h);
  gl.clearColor(0,0,0,0);gl.clearDepth(1);gl.clear(gl.COLOR_BUFFER_BIT|gl.DEPTH_BUFFER_BIT);
  gl.enable(gl.DEPTH_TEST);gl.depthFunc(gl.LEQUAL);
  gl.enable(gl.BLEND);gl.blendFuncSeparate(gl.SRC_ALPHA,gl.ONE_MINUS_SRC_ALPHA,gl.ONE,gl.ONE_MINUS_SRC_ALPHA);
  gl.useProgram(program);gl.uniform2f(uniforms.viewport,cssWidth,cssHeight);
  const list=items.filter(q=>q.size>0&&(q.alpha??1)>.001).sort((a,b)=>(a.depth||0)-(b.depth||0));
  for(let i=0;i<list.length;i++){
   const {id,x,y,size,yaw=0,pitch=0,roll=0,alpha=1}=list[i];const m=mesh(id);
   if(!m)continue;
   gl.bindBuffer(gl.ARRAY_BUFFER,m.v);
   let j=0;
   for(const [name,width] of [['p',3],['n',3],['c',3],['surface',2]]){
    gl.vertexAttribPointer(attribute[name],width,gl.FLOAT,false,44,j*4);gl.enableVertexAttribArray(attribute[name]);j+=width;
   }
   gl.uniformMatrix3fv(uniforms.turn,false,rotation(yaw,pitch,roll));
   gl.uniform2f(uniforms.center,x,y);gl.uniform1f(uniforms.size,size);gl.uniform1f(uniforms.alpha,clamp(alpha,0,1));
   gl.uniform1f(uniforms.layer,.75-i*1.5/Math.max(1,list.length-1));
   gl.uniform1f(uniforms.focal,Math.min(.5,size/1100));gl.drawArrays(gl.TRIANGLES,0,m.count);
  }
  return true;
 }
 function draw(id,yaw=0,pitch=0,roll=0,opts={}){
  const width=opts.width??(canvas.clientWidth||canvas.width),height=opts.height??(canvas.clientHeight||canvas.height);
  return drawScene([{id,yaw,pitch,roll,x:opts.x??width*.5,y:opts.y??height*.5,size:opts.size??Math.min(width,height)*.93,alpha:opts.alpha??1,depth:0}],width,height,opts.dpr??1);
 }
 function dispose(){
  if(disposed)return;disposed=true;
  canvas.removeEventListener('webglcontextlost',contextLost);
  for(const {v} of buffers.values())gl.deleteBuffer(v);
  buffers.clear();gl.deleteProgram(program);
 }
 return Object.freeze({drawScene,draw,dispose,supports:id=>Object.hasOwn(models,id),get available(){return !disposed&&!lost&&!gl.isContextLost();}});
}
window.LessonMeshes=Object.freeze({create,ids:Object.freeze(Object.keys(models))});
})();
