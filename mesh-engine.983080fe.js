/* Lesson: parametric studio objects. World coordinates are X-right, Y-up, Z-front.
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
 // Flat, tightly packed vertices. Bake each ring vertex once, then reuse the
 // four corner references for both triangles instead of rebuilding normals.
 let data=new Float32Array(33*5184),used=0,view=null;
 function put(p,n,c){
  if(used+11>data.length){
   const next=new Float32Array(data.length*2);next.set(data);data=next;
  }
  view=null;
  data[used++]=p[0];data[used++]=p[1];data[used++]=p[2];
  data[used++]=n[0];data[used++]=n[1];data[used++]=n[2];
  data[used++]=c[0];data[used++]=c[1];data[used++]=c[2];data[used++]=c[3];data[used++]=c[4];
 }
 const tri=(a,b,c,m,na,nb=na,nc=na)=>{put(a,na,m);put(b,nb,m);put(c,nc,m);};
 const quad=(a,b,c,d,m,ns)=>{tri(a,b,c,m,ns[0],ns[1],ns[2]);tri(a,c,d,m,ns[0],ns[2],ns[3]);};
 const up=[0,1,0],down=[0,-1,0],out=[0,0,1],back=[0,0,-1];
 function rr(x,y,w,h,r,angle,steps){
  const points=[],ca=Math.cos(angle),sa=Math.sin(angle);
  for(let side=0;side<4;side++){
   const cx=(side===0||side===3?1:-1)*(w*.5-r),cy=(side<2?1:-1)*(h*.5-r);
   const xx=x+cx*ca-cy*sa,yy=y+cx*sa+cy*ca;
   for(let i=0;i<=steps;i++){
    const a=angle+(side+i/steps)*pi*.5,nx=Math.cos(a),ny=Math.sin(a);
    points.push([xx+r*nx,yy+r*ny,nx,ny]);
   }
  }
  return points;
 }
 function seal(center,ring,m,n){
  for(let i=0,k=ring.length-1;i<ring.length;k=i++)tri(center,ring[k],ring[i],m,n);
 }
 // A flat inlay, not a separate beveled housing. Useful for recessed key beds.
 function inlay(x,y,z,w,h,r,m,turn=0,reverse=false){
  const pts=rr(x,y,w,h,Math.min(r,w*.5-.0001,h*.5-.0001),turn*pi/180,r>.055?7:4);
  seal([x,y,z],pts.map(p=>[p[0],p[1],z]),m,reverse?back:out);
 }
 function slab(x,y,z,w,h,d,m,opts={}){
  const r=clamp(opts.r??.05,.001,Math.min(w,h)*.5-.001);
  const steps=opts.precision??Math.max(opts.steps??2,r>.085?10:r>.047?7:r>.019?5:2);
  const b=Math.min(opts.b??.021,r*.64,d*.33);
  const local=rr(x,y,w,h,r,(opts.turn??0)*pi/180,steps);
  const bands=opts.bands??(r>.04?4:3);
  let prev,prevN,st=0;
  for(const sign of [-1,1])for(let i=0;i<=bands;i++){
   const t=(sign===-1?bands-i:i)*pi*.5/bands,s=Math.sin(t),c=Math.cos(t);
   const depth=z+sign*(d*.5-b+b*s),inset=b*(1-c);
   const points=[],normals=[];
   for(const p of local){
    points.push([p[0]-inset*p[2],p[1]-inset*p[3],depth]);
    normals.push([p[2]*c,p[3]*c,sign*s]);
   }
   if(!prev)seal([x,y,depth],points,opts.back||m,back);
   else {
    const paint=st!==bands+1&&(opts.rim&&st>1&&st<bands*2+1)?opts.rim:m;
    for(let j=0,k=local.length-1;j<local.length;k=j++){
     tri(prev[k],prev[j],points[j],paint,prevN[k],prevN[j],normals[j]);
     tri(prev[k],points[j],points[k],paint,prevN[k],normals[j],normals[k]);
    }
   }
   prev=points;prevN=normals;st++;
  }
  seal([x,y,z+d*.5],prev,opts.front||m,out);
 }
 // A turned profile about local Z, optionally about Y. Zero-radius end rings
 // are fans, not degenerate quads. Each profile row controls its own material.
 function disk(x,y,z,rings,m,segments=24,vertical=false){
  const cs=[],ss=[];
  for(let i=0;i<segments;i++){const a=i*TAU/segments;cs.push(Math.cos(a));ss.push(Math.sin(a));}
  let prev,prevN,prior;
  for(const row of rings){
   const [radius,h,ny]=row,r=Math.sqrt(Math.max(0,1-ny*ny));
   const points=[],normals=[];
   for(let i=0;i<segments;i++){
    const c=cs[i],s=ss[i];
    points.push(vertical?[x+radius*c,y+h,z+radius*s]:[x+radius*c,y+radius*s,z+h]);
    normals.push(vertical?[r*c,ny,r*s]:[r*c,r*s,ny]);
   }
   if(prev){
    const paint=prior[3]||m;
    for(let j=0,k=segments-1;j<segments;k=j++){
     if(prior[0])tri(prev[k],prev[j],points[j],paint,prevN[k],prevN[j],normals[j]);
     if(radius)tri(prev[k],points[j],points[k],paint,prevN[k],normals[j],normals[k]);
    }
   }
   prev=points;prevN=normals;prior=row;
  }
 }
 function puck(x,y,z,r,d,m,front=m,rim=m,segments=24){
  segments=Math.max(segments,r>.13?52:r>.055?32:r>.027?22:12);
  const b=Math.min(r*.13,d*.34),dn=d*.5,bands=r>.09?5:r>.036?3:2;
  const rings=[[0,-dn,-1]];
  for(let i=bands;i>=0;i--){const t=i*pi/(bands*2);rings.push([r-b+b*Math.cos(t),-dn+b-b*Math.sin(t),-Math.sin(t),i===0?m:rim]);}
  for(let i=0;i<=bands;i++){const t=i*pi/(bands*2);rings.push([r-b+b*Math.cos(t),dn-b+b*Math.sin(t),Math.sin(t),i===bands?front:i===0?m:rim]);}
  rings.push([0,dn,1,front]);disk(x,y,z,rings,m,segments);
 }
 function sphere(x,y,z,r,m,s=18,t=10){
  const rings=Array.from({length:t+1},(_,i)=>{
   const a=-pi*.5+i*pi/t;return [!i||i===t?0:r*Math.cos(a),r*Math.sin(a),Math.sin(a)];
  });
  disk(x,y,z,rings,m,s,true);
 }
 // Cylindrical rods for actual 3D height, radius and callouts on a cut surface.
 function rod(a,b,r,m,s=10){
  const axis=norm(minus(b,a)),u=norm(cross(axis,Math.abs(axis[1])<.92?up:out)),v=cross(axis,u);
  let last;
  for(let i=0;i<=s;i++){
   const t=i*TAU/s,ct=Math.cos(t),st=Math.sin(t);
   const n=u.map((q,j)=>q*ct+v[j]*st);
   const p=a.map((q,j)=>q+r*n[j]),q=b.map((q,j)=>q+r*n[j]);
   if(last){
    quad(last.p,p,q,last.q,m,[last.n,n,n,last.n]);
    tri(a,last.p,p,m,axis.map(k=>-k));tri(b,q,last.q,m,axis);
   }
   last={p,q,n};
  }
 }
 const line=(x1,y1,x2,y2,z,w,c)=>{
  const dx=x2-x1,dy=y2-y1;
  slab((x1+x2)*.5,(y1+y2)*.5,z,Math.hypot(dx,dy)+w*.25,w,.012,c,{r:w*.4,b:.002,turn:180*Math.atan2(dy,dx)/pi,steps:1});
 };
 function mark(x1,y1,x2,y2,z,w,c){
  const length=Math.hypot(y2-y1,x1-x2)||1,u=(y2-y1)*w*.5/length,v=(x1-x2)*w*.5/length;
  quad([x1+u,y1+v,z],[x2+u,y2+v,z],[x2-u,y2-v,z],[x1-u,y1-v,z],c,[out,out,out,out]);
 }
 return {get data(){return view||(view=data.subarray(0,used));},slab,puck,sphere,line,mark,tri,quad,disk,inlay,rod};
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
// Front-face legends triangulated from the site’s Lesson Fold Sans subset.
// See assets/FONT-LICENSE.txt (OFL). Each record is [width, height, pairs of 9-bit coordinates, triangle indices].
const legends={
 "0":[757,742,"gAAWwIO4gIpGD55BC3AEABFID-GIu5O_fW33gH_pP3xHf3W58GG-9I_8A-638B53RGxAgpIIgBIo5Uvp4zyy1MAz1NvuHo-rgG3XGrQeHMNNK0AMKyQZ4XBU","GkjGjilkGlGFlFElEDlDClCBBAXBXWBWVBVUUTSUSRURQUQPUPOONMOMLOLKOKJOJIIHGIGiIihmlBOIhOhgOgfOfeOednmBUOdUdcUcbUbaUaZYnBBUZBZY"],
 "1":[357,716,"pewAGTAHau______4ApYA","AGFAFEAEDADCACB"],
 "2":[673,729,"AFJBl9E-pJ_OQXpYH5gv_o36v_r13T6Oz8-M91f9M87cb4L7zjbtK4kySUJK_5K_4AAoAApAdjCkbipj9tUWv8sx1bv-KtmdqOrl20gW3aOzVOoReXOuAMFJ","BAnBnmBmlBlkBkjYXWWVUWUTWTSWSRWRQWQPWPOWONWNMMLKMKJMJIMIHMHGMGFFEDFDCFCBFBjFjiFihFhgFgfZYWZWMMFfMfeMedMdcMcbMbaMaZ"],
 "3":[683,742,"B9eDWJGewLHRRXqY_6iH_qH7xHu2vb6_A9mf-d591Z7s84UjzcRvUJzsD47y8za_K7_6X_Bt8RJ3wqxoTqAFgwAXoFPwVJQuEhPBR3ACmL6mNx9R5fYRNgxHpJNvJeyx5z6dyTFwLTs7dobkirmWjmWkmismp0rus6xlRyduxeNuWkpGzhe4ZuyT2hP2EN1e","BA_B_-B-9B98zyxzxwzwvzvuzutkjikihkhgkgfkfekeddcbdbadaZdZYdYXdXWWVUWUTWTSWSRRQPRPORONRNMRMLRLKRKJJIHJHGJGFJFEJEDJDCCB8C870zt0tslkdJC7J76J65J54J43J32mldRJ2R21R10R0snmdWRsWsrWrqWqponddWpdpo"],
 "4":[718,716,"pBsABsACtmH_0X_0S0_60_5s0Rs0QApAAMq0pC0pGw","CLNMLCMCBMBAAKJAJIIHGIGFFEDDCNMAIMIFFDNFNM"],
 "5":[668,729,"If_6f_6e4Q-4OEaPsnYdId9SkFVsVQzM_4sl8sD_Da_6s-598BT3YxxQWpoGgoAXoFQAVJwtE5NBpzACdMCdOZ6SxfY5OgpImBLqxUuhjxZ3zKQzyszTJxzhvT1r8EncNh0QY0HR7xNLVDDV","AvucbacaZcZYcYXcXWcWVcVUUTSUSRURQUQPUPOONMOMLOLKOKJOJIOIHHGFHFEDCBDBAdcUEDAEAuEutEtsEsredUHErHrqHqpHpofeUOHoOonOnmOmlOlkOkjOjigfUUOiUihUhg"],
 "6":[694,742,"LjvNUAYM0etCl9HtVCzs040d8r9_LW_6p_B68RR4AvyIVrAFioAYIIPggIxHD57BC5AEABFGD-EIu4PXfXv3hv_pH7vnt1HZ5e98uc-V3y93w-Qtmlo2zh-3a2yVGhQuHNtjL83LcCNKxOCeRR5VxebpNipIsZUyR10KmybUtD0o79jsAcT5VjkPjE","Vu9V98V87vuVvVUvUTvTSvSRRQPRPORONRNMRMLLKJLJILIHLHGLGFLFEEDCECBEBAkjikihkhgkgfkfekedkdccbacaZcZYcYXXWVwvRlkcxwRmlcyxRnmczyRonc0zR0RLpocpcX10LqpX21LrqXrXV32L3LEsrV43EtsV54EAtVAV7A7665E6EA"],
 "7":[636,716,"MwAym0AG0AH_____-2aQA","BAGBGFBFEBEDBDC"],
 "8":[721,742,"QsLJkeENFCd5EexKPcTf2gH_sn213c7mx9l571F2kevUL4T0-DK_6R_Bm8RC3omtgJgAASYJIYmDxCA5mACRB7LHr0gBGo5LvRazRy0qVzS4vTRo7fgDkXLfQrRMq4LSVMpyQpaXJLgEop8wwNIx1bydxxOQtmnn21gG5YW1SenO2QNlxONbP1IWEw","D65D5476D7DC7CB7BAAdcAcbbqpbporqbrbaraZrZYrYXXWVXVUXUTXTSSRQSQPSPOONMOMLOLKKJIKIHKHGKGFFEDFD4F43F32F2187AAboAonAnmAmlsrXKF1K10K0zKzyKyxKxw98A9Al9lktsXOKwOwvOvuOu9O9kOkjetXSOjSjiSihShgSgffeXfXS"],
 "9":[694,742,"eQAW4EQYSK4mGhCDZjBqINCIPBvSZaXJMeBIlJNq5evR4ySc0DJ0j90cQyr_nzLhS9aC4Sq9MTLHLjDUCA0pAFWA-FDuuIHQN3qVH6dX_n33wff3O48GF_FH_8A_C58B73RIwohoQIy1Px9iuuGqOhkWydW3YG0TmrNuKL1ZNksS8LXECcUAjsGqcbwc7","c32c2143c4cb4ba4aZ4ZY4YX4XWWVUWUTWTSIHGIGFIFEIEDIDCICBIBAAtsAsrArqAqpponpnmpmlplkpkjjihjhgjgfjfejeddc1d1054WJIAjd0j0zjzyjyxjxwjwv65WKJApjvpvupu-76W7WSLKA87SMLA98SNMANAp-9SONpp-SpSRpRQpQPpPO"],
 "C":[654,748,"kQAcwFV4UPwsKZLGByCyeArQAEGAs7C1rGGWKe6P3XV_tc36kX_pf9uX2y3r23c6nJ9-z3-O1OhyWwvO8r3EoPJkXKffIa3AWe0SeiPGMMVxKNRI8tIcGI7eKK6MSZPB8SZlWZSaxEfY7kQ5qw-wZN1Zl56D_5Z8hB4or0IZvQLp4D","BA5B54B43B32B21B100zy0yx0xwYXWYWVYVUYUTYTSYSRYRQQPOQONQNMQMLQLKKJIKIHKHGKGFKFEKEDDCBB0wBwvBvuButBtsBsrBrqZYQDBqDqpDpoaZQKDoKonKnmKmlKlkKkjKjiKihKhgbaQQKgQgfQfeQedQdcQcb"],
 "(":[240,916,"vYAnQVfAuXBLPxrJaNEazBLaAEEBMuEdVJd5P2aXG3fHSnXqvf___m1PKrWpi2FcNcX0xWcEXzXcKriyBrRa1I3_4Z","BAdBdcBcbBbaBaZBZYSRQSQPSPOSONSNMSMLSLKSKJJIHJHGJGFJFEJEDJDCJCBJBYJYXJXWJWVJVUJUTJTS"],
 ")":[240,916,"QgAAAZKw3UpadKBjyroLXpkEoMxj1cdOFUupK3KAHmQn_bXjmHBwOa4dt-E7_8E-za7iz2iNwJro5Lg4uYoV","BAbBbaBaZBZYBYXBXWWVUWUTWTSWSRWRQWQPWPOONMOMLOLKOKJCBWWOJWJIWIHWHGWGFWFEWEDWDC"],
 "×":[428,414,"Y8ACPEJf_gU65P___EnD_9w72gAfrFGwAAA7","ALKAKJAJIAIHAHGAGFFEDDCBDBADAF"],
 "÷":[444,513,"b4EZAQXQkWxAXRdZBxb59gCBmKBoZ8pJspJAookm4QkAEgAA_8h-bfADfBkhZGPXWjW2_XXbZHvb_7gH_mP_of6pPrpO_oujm-PkGDgF_b-D","BAPBPOBONBNMBMLBLKBKJBJIBIHBHGBGFBFEBEDBDCRQTRTSVUjVjiVihVhgVgfVfeVedVdcVcbVbaVaZVZYVYXVXW"],
 "+":[444,445,"azaADaBkmbMmcX_mX_lMm_8m-bakzajoAZoA","ALKAKJJIHJHGGFEGEDDCBDBADAJDJG"],
 ",":[135,234,"TYAAA7ZjwKsZDVxMPWhv_tv03PW9mp_9x-E-5UMyra","BANBNMBMLBLKBKJJIHJHGJGFJFEJEDJDCJCB"],
 "−":[444,66,"AAABn____-YA","BADBDC"],
 "=":[456,260,"BaA_6A-gAAAABf____-l_AF_","BADBDCFEHFHG"],
 "x":[461,523,"ZEDAn_N__gNBxv__n_msD_4AyIAf7FNwAAAA","ALKAKJJIHJHGJGFJFEJEDJDCJCBJBA"],
};
const atlas='ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_';
const litLime=mat(.73,.96,.51,.52,-.82);
const glass=mat(.69,.93,.52,.68,-.57),numeral=mat(.046,.075,.052,.85,.015);
const aluminum=mat(.51,.57,.53,.28,.81),anodized=mat(.28,.33,.30,.47,.57);
const spring=mat(.72,1.01,.49,.43,.09),shadow=mat(.026,.035,.027,.84,.02);
const lettering=mat(.96,1.,.91,.84,-.56);
function legend(b,s,x,y,z,h,c,reverse=false){
 const [width,height,xy,ix]=legends[s],v=[],n=[0,0,reverse?-1:1];
 for(let i=0;i<xy.length;i+=3){
  const a=atlas.indexOf(xy[i]),d=atlas.indexOf(xy[i+1]),e=atlas.indexOf(xy[i+2]);
  v.push([x+(((a<<3)|(d>>3))/511-.5)*width*h/716*(reverse?-1:1),
          y+((((d&7)<<6)|e)/511-.5)*height*h/716,z]);
 }
 for(let i=0;i<ix.length;i+=3)b.tri(v[atlas.indexOf(ix[i])],v[atlas.indexOf(ix[i+1])],v[atlas.indexOf(ix[i+2])],c,n);
}
function logotype(b,x,y,z,w,c,reverse=false){
 // Inlaid Lesson monogram, proportioned exactly like assets/lesson.svg.
 const n=[0,0,reverse?-1:1],u=w/50;
 const pt=(i,j)=>[x+(reverse?54-i:i-54)*u,y+(54-j)*u,z];
 for(const [i,j,a,d] of [[29,25,42,71],[29,71,79,83],[52,25,79,37],[52,45,73,55]]){
  b.quad(pt(i,j),pt(a,j),pt(a,d),pt(i,d),c,[n,n,n,n]);
 }
}
function calculator(b){
 // The same legends/order as the live keypad. Resolve the question on the
 // folded LCD rather than using unrelated decorative digits.
 b.slab(0,0,-.042,.733,.936,.134,graphite,{r:.098,rim:anodized,b:.042});
 b.slab(0,0,.018,.712,.912,.046,black,{r:.084,b:.007,bands:2});
 b.slab(0,0,.073,.741,.94,.084,anodized,{r:.099,rim:aluminum,b:.025});
 b.inlay(0,0,.116,.696,.892,.081,mat(.154,.19,.17,.58,.34));
 // Recessed rubber mat and a narrow polished metal gasket.
 b.inlay(0,-.116,.117,.642,.608,.061,shadow);
 b.slab(0,.305,.118,.648,.238,.033,black,{r:.047,b:.010,rim:frame,bands:2});
 b.inlay(0,.305,.136,.613,.204,.032,glass);
 const z=.138;
 logotype(b,-.245,.35,z,.045,numeral);
 const exp='(8+4)×3';
 for(let i=0;i<exp.length;i++)legend(b,exp[i],-.25+i*.043,.264,z,.035,numeral);
 for(let i=0;i<2;i++)legend(b,'36'[i],.134+i*.092,.303,z,.083,numeral);
 b.mark(.071,.241,.071,.367,z,.003,mat(.36,.51,.31,.92,0));
 const caps=['C','(',')','⌫','7','8','9','÷','4','5','6','×','1','2','3','−','0',',','=','+'];
 const key=mat(.265,.304,.274,.65,.16),aux=mat(.52,.57,.49,.59,.34),op=mat(.47,.69,.31,.57,.16);
 for(let i=0;i<20;i++){
  const row=Math.floor(i/4),col=i%4,g=caps[i],x=(col-1.5)*.152,y=.119-row*.117;
  const skin=g==='='?spring:row===0?aux:col===3?op:key;
  const tint=skin===key?lettering:numeral;
  // Rounded gum keys with a shadow well and a satin chamfer.
  b.slab(x,y,.143,.132,.097,.052,skin,{r:.026,b:.015,precision:4,bands:2});
  if(g!=='⌫'){
   const size='÷×+−='.includes(g)?.055:'()'.includes(g)?.034:g===','?.064:.042;
   legend(b,g,x,y-(g===','?.014:0),.170,size,tint);
  }else{
   const path=[[-.032,0],[-.014,.02],[.029,.02],[.029,-.02],[-.014,-.02],[-.032,0]];
   for(let k=1;k<path.length;k++)b.mark(x+path[k-1][0],y+path[k-1][1],x+path[k][0],y+path[k][1],.17,.005,tint);
   for(const p of [-1,1])b.mark(x-.004,y+p*.010,x+.016,y-p*.010,.17,.005,tint);
  }
 }
 // The camera can go all the way round: inset back plate, feet and logo.
 b.inlay(0,-.069,-.11,.586,.608,.047,black,0,true);
 b.inlay(0,-.069,-.111,.574,.596,.043,rubber,0,true);
 logotype(b,0,-.069,-.112,.16,aluminum,true);
 for(const p of [-1,1])for(const q of [-1,1])b.puck(p*.256,q*.395,-.114,.032,.016,black,graphite,frame,14);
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
// The same r:h = 1:2 solid as the chat example, shown opened up at half
// height. The gap, sight line and brass pins are a teaching instrument.
function solids(b){
 const mint=mat(.54,.90,.45,.30,.47),shell=mat(.31,.69,.46,.35,.57);
 const cut=mat(.80,1.04,.56,.48,.07),brass=mat(.96,.69,.31,.36,.67);
 const inside=mat(.17,.34,.25,.65,.26),base=-.289,r=.34,gap=.049,slice=base+r,top=slice+r+gap;
 const up=[0,1,0],down=[0,-1,0];
 // Turned dial with an anodized rim and cardinal index marks.
 b.disk(0,0,0,[[0,-.414,-1,black],[.365,-.414,-1,graphite],[.383,-.405,-.61,graphite],
  [.393,-.393,-.1,graphite],[.393,-.357,0,aluminum],[.4,-.35,-.58,silvery],
  [.404,-.341,0,slate],[.404,-.316,0,aluminum],[.396,-.304,.71,frame],
  [.381,-.299,1,graphite],[.34,-.299,1,inside],[0,-.299,1]],graphite,64,true);
 for(let i=0;i<60;i++){
  const a=TAU*i/60,c=Math.cos(a),s=Math.sin(a),l=i%5===0?.033:.018;
  const p=(r,q)=>[c*r-s*q,-.298,s*r+c*q];
  b.quad(p(.379,-.0028),p(.379,.0028),p(.379-l,.0028),p(.379-l,-.0028),i%5===0?cut:frame,[up,up,up,up]);
 }
 const start=1.54,end=TAU-.35,pt=(a,r,y)=>[Math.cos(a)*r,y,Math.sin(a)*r];
 const normal=a=>norm([Math.cos(a),.5,Math.sin(a)]);
 // The polished shell has an actual concentric inside and an exposed lip.
 function section(y0,y1,r0,r1,skin){
  const count=56;
  for(let i=0;i<count;i++){
   const a=start+(end-start)*i/count,d=start+(end-start)*(i+1)/count;
   const q=pt(a,r0,y0),u=pt(d,r0,y0),v=pt(d,r1,y1),w=pt(a,r1,y1);
   const n=normal(a),t=normal(d);
   b.tri(q,u,v,skin,n,t,r1?t:normal((a+d)/2));
   if(r1)b.tri(q,v,w,skin,n,t,n);
   const q1=pt(a,r0-.013,y0),u1=pt(d,r0-.013,y0);
   const v1=pt(d,Math.max(0,r1-.013),y1),w1=pt(a,Math.max(0,r1-.013),y1);
   const l=n.map(k=>-k),k=t.map(k=>-k);
   b.tri(q1,u1,v1,inside,l,k,k);
   if(r1)b.tri(q1,v1,w1,inside,l,k,l);
   b.quad(q1,u1,u,q,skin,[down,down,down,down]);
   if(r1)b.quad(v,w,w1,v1,cut,[up,up,up,up]);
  }
  for(const a of [start,end])b.rod(pt(a,r0-.006,y0),pt(a,Math.max(0,r1-.006),y1),.008,cut,10);
 }
 section(base,slice,r,r*.5,shell);section(slice+gap,top,r*.5,0,mint);
 // Horizontal section and base remain visibly circular at a grazing angle.
 for(const [y,radius] of [[base,r],[slice,.5*r],[slice+gap,.5*r]]){
  const color=y===base?slate:cut;
  b.disk(0,y,0,[[0,-.004,-1,graphite],[radius,-.004,-.72,graphite],
   [radius+.003,.001,0,color],[radius-.001,.008,.82,color],[radius-.006,.009,1,color],
   [radius-.018,.009,1,y===base?graphite:inside],[0,.009,1]],color,56,true);
 }
 const o=[0,base+.011,0],rad=pt(.386,r-.012,base+.011);
 b.rod(o,[0,top,0],.011,brass,14);b.rod(o,rad,.009,brass,12);
 for(const p of [o,rad,[0,top,0]])b.sphere(...p,.019,brass,14,7);
 const corner=pt(.386,.064,base+.075);
 b.rod(pt(.386,.064,base+.011),corner,.004,cut,8);
 b.rod([0,base+.075,0],corner,.004,cut,8);
 // Tilt just the instrument: the page camera and its interaction stay shared.
 const angle=.228,c=Math.cos(angle),s=Math.sin(angle);
 for(let i=0;i<b.data.length;i+=11)for(const j of [i+1,i+4]){
  const y=b.data[j],z=b.data[j+1];b.data[j]=y*c-z*s;b.data[j+1]=y*s+z*c;
 }
}

function camera(b){
 // A mirrorless camera, not a recycled phone rectangle. Lens and knurling are
 // machined along Z; the shutter dial is a separate vertical turned surface.
 const oxide=mat(.23,.32,.29,.51,.50),grip=mat(.102,.134,.118,.82,.06);
 const barrel=mat(.17,.19,.18,.32,.68),chrome=mat(.65,.70,.65,.23,.9);
 const optic=mat(.06,.18,.19,.14,.83),iris=mat(.12,.42,.36,.26,.74);
 b.slab(0,-.04,-.036,.878,.586,.287,oxide,{r:.084,rim:anodized,b:.038});
 b.slab(0,.226,-.04,.873,.15,.28,aluminum,{r:.049,b:.031});
 b.slab(-.318,-.06,.082,.22,.50,.183,grip,{r:.058,b:.036,rim:graphite,bands:3});
 b.slab(.053,.306,-.048,.305,.185,.245,oxide,{r:.052,rim:anodized,b:.027,bands:3});
 b.inlay(.054,.344,.076,.166,.045,.01,shadow);
 b.inlay(.054,.344,.077,.13,.03,.009,lettering);
 b.inlay(.314,.232,.102,.105,.062,.019,graphite);
 b.inlay(.314,.232,.104,.073,.044,.01,optic);
 logotype(b,-.297,.224,.105,.056,numeral);
 b.disk(-.294,.299,-.03,[[.09,0,0,graphite],[.09,.038,0,chrome],[.084,.045,1,barrel],[.059,.045,1,lime],
   [.059,.058,0,spring],[.053,.063,1,spring],[0,.063,1]],barrel,32,true);
 for(let i=0;i<10;i++)b.inlay(-.371+i*.0115,-.059,.175,.004,.35,.0019,barrel);
 const x=.071,y=-.034;
 b.disk(x,y,0,[
  [0,.087,-1,graphite],[.282,.087,-1,slate],[.287,.113,0,aluminum],[.278,.132,.77,black],
  [.265,.135,.98,graphite],[.267,.15,0,barrel],[.269,.219,0,chrome],[.263,.224,.75,graphite],
  [.263,.24,0,green],[.264,.249,0,barrel],[.266,.282,0,aluminum],[.26,.292,.73,graphite],
  [.245,.295,1,barrel],[.217,.295,1,chrome],[.211,.289,.75,black],[.203,.254,.04,graphite],
  [.184,.244,.96,iris],[.176,.244,1,optic],[.164,.252,.89,optic],[.149,.257,.98,iris],
  [.135,.264,.93,optic],[.117,.271,.95,optic],[.084,.278,.99,black],[.071,.280,.99,shadow],
  [0,.283,1]
 ],barrel,64);
 // Knurled focus collar and aperture indices turn with the glass.
 for(let i=0;i<72;i++){
  const a=i*TAU/72,c=Math.cos(a),s=Math.sin(a),n=[c,s,0],f=[0,0,1];
  const p=(r,t,z)=>[x+c*r-s*t,y+s*r+c*t,z];
  b.quad(p(.27,-.004,.154),p(.27,.004,.154),p(.27,.004,.216),p(.27,-.004,.216),i%9===0?slate:graphite,[n,n,n,n]);
  if(i%3===0)b.quad(p(.241,-.003,.296),p(.241,.003,.296),p(.224,.003,.296),p(.224,-.003,.296),i%18===0?spring:frame,[f,f,f,f]);
 }
 // The picture on the rear display matches the example in the worked demo.
 b.inlay(-.061,-.024,-.181,.635,.422,.04,shadow,0,true);
 b.inlay(-.061,-.024,-.183,.578,.368,.024,oxide,0,true);
 b.inlay(-.061,-.024,-.185,.43,.244,.015,lettering,0,true);
 for(let i=0;i<3;i++)b.puck(.33,-.13+i*.137,-.19,.039,.039,barrel,slate,chrome,16);
 for(const [i,g] of [...'3x+6=18'].entries())legend(b,g,.091-i*.05,-.024,-.187,.042,numeral,true);
}

function deck(b){
 const ivory=mat(.87,.91,.74,.89,.0),pine=mat(.098,.20,.165,.76,.07);
 card(b,-.095,-.066,-.098,.596,.75,-18,slate);
 card(b,.114,-.031,-.017,.596,.75,13,linen);
 card(b,.011,.014,.081,.607,.785,-4,spring);
 // Bind the foil and print to the same physical tilt as the front card.
 const start=b.data.length,z=.111,n=[0,0,1];
 b.inlay(0,.03,z,.518,.449,.026,pine);
 logotype(b,-.212,.307,z,.056,pine);
 legend(b,'0',.155,.307,z,.049,pine);legend(b,'1',.203,.307,z,.049,pine);
 b.mark(-.23,-.234,.23,-.234,z,.005,pine);
 b.mark(-.231,-.293,.009,-.293,z,.02,pine);
 b.mark(.111,-.293,.231,-.293,z,.02,pine);
 const a=[-.189,-.102,z+.001],d=[.192,-.102,z+.001],p=[-.041,.17,z+.001];
 b.tri(a,d,p,mat(.38,.68,.45,.52,.11),n);
 for(const [u,v] of [[a,d],[d,p],[p,a]])b.mark(u[0],u[1],v[0],v[1],z+.002,.013,ivory);
 for(let i=0;i<7;i++)b.mark(-.041,-.094+i*.037,-.041,-.073+i*.037,z+.003,.008,pine);
 b.mark(-.041,-.05,.008,-.05,z+.003,.008,pine);
 b.mark(.008,-.05,.008,-.10,z+.003,.008,pine);
 for(const [x,y] of [a,d,p])b.puck(x,y,z+.008,.016,.015,frame,ivory,copper,14);
 const angle=-4*pi/180,c=Math.cos(angle),s=Math.sin(angle);
 for(let i=start;i<b.data.length;i+=11)for(const j of [i,i+3]){
  const x=b.data[j],y=b.data[j+1];b.data[j]=x*c-y*s+(j===i?.011:0);b.data[j+1]=x*s+y*c+(j===i?.014:0);
 }
 logotype(b,-.095,-.066,-.126,.121,ivory,true);
}

function scanner(b){
 // A ruled diary under a floating optical bar. Page numbers and marked
 // rows are drawn as geometry, so they stay sharp at inspection zoom.
 const sheet=mat(.88,.92,.77,.84,.04),pen=mat(.12,.18,.15,.78,.06);
 const page=clipboard(b,slate)+.003;
 for(let i=0;i<8;i++)b.mark(-.246,.178-i*.056,.246,.178-i*.056,page,.003,frame);
 b.mark(-.167,.227,-.167,-.289,page,.005,mat(.65,.37,.22,.8,0));
 for(let i=0;i<2;i++){
  const y=.107-i*.171;
  for(let j=0;j<2;j++)b.inlay(-.027-j*.026,y-j*.052,page+.002,.202-j*.051,.016,.008,pen);
  b.inlay(.166,y-.016,page+.001,.124,.082,.015,green);
  if(!i){
   legend(b,'4',.143,y-.017,page+.004,.041,sheet);
   legend(b,'2',.192,y-.017,page+.004,.041,sheet);
  }else legend(b,'9',.166,y-.017,page+.004,.041,sheet);
  b.mark(-.243,y-.011,-.224,y-.028,page+.003,.009,green);
  b.mark(-.224,y-.028,-.193,y+.013,page+.003,.009,green);
 }
 for(let i=0;i<4;i++){
  const x=(i%2-.5)*.534,y=(i<2?.237:-.285);
  b.mark(x,y,x+(x<0?.105:-.105),y,page+.002,.014,pen);
  b.mark(x,y,x,y+(y<0?.084:-.084),page+.002,.014,pen);
 }
 const z=.234;
 for(const p of [-1,1])b.slab(p*.329,-.162,.146,.082,.086,.19,graphite,{r:.021,rim:anodized,b:.01,bands:2});
 b.slab(0,-.162,z,.69,.058,.051,anodized,{r:.021,b:.012,rim:aluminum,bands:2});
 b.inlay(0,-.162,z+.027,.618,.019,.009,litLime);
 b.inlay(0,-.205,page+.004,.542,.011,.005,green);
 b.inlay(0,.398,.174,.139,.017,.008,graphite);
 logotype(b,0,.02,-.072,.16,paper,true);
}

function band(b){
 // A curved strap rather than a rigid rectangular block behind the dial.
 b.slab(0,0,-.060,.389,.975,.097,rubber,{r:.071,rim:graphite,b:.022});
 for(let i=0;i<4;i++)b.inlay(0,-.316-i*.036,-.009,.074,.017,.0085,shadow);
 for(let i=0;i<b.data.length;i+=11){
  const y=b.data[i+1],t=Math.max(0,Math.abs(y)-.255);
  b.data[i+2]-=1.55*t*t;
  const n=norm([b.data[i+3],b.data[i+4]+Math.sign(y)*3.1*t*b.data[i+5],b.data[i+5]]);
  b.data[i+3]=n[0];b.data[i+4]=n[1];b.data[i+5]=n[2];
 }
 b.slab(0,.024,.036,.522,.622,.20,graphite,{r:.129,rim:aluminum,b:.038});
 b.slab(0,.024,.134,.501,.6,.039,black,{r:.12,rim:frame,b:.012});
 b.inlay(0,.024,.154,.457,.555,.093,mat(.032,.06,.05,.29,.22));
 b.inlay(.012,.274,.157,.023,.009,.004,litLime);
 // 09:12:24 -> 32:36 until 09:45, matching the LessWear example.
 const center=.063;
 for(let i=0;i<60;i++){
  const a=i*TAU/60,c=Math.cos(a),s=Math.sin(a),r=i%5===0?.14:.157;
  b.mark(c*r,center+s*r,c*.171,center+s*.171,.156,i%5===0?.012:.005,i%5===0?litLime:frame);
 }
 const hand=(t,len,z,w,c)=>b.mark(0,center,Math.sin(t*TAU)*len,center+Math.cos(t*TAU)*len,z,w,c);
 hand((9+12.4/60)/12,.101,.158,.017,lettering);
 hand(12.4/60,.122,.160,.013,litLime);
 hand(24/60,.128,.162,.006,copper);
 b.puck(0,center,.165,.015,.016,slate,spring,copper,16);
 for(const [i,g] of [...'0912'].entries())legend(b,g,[-.122,-.057,.06,.118][i],-.162,.157,.053,litLime);
 for(const y of [-.173,-.152])b.inlay(.001,y,.158,.011,.011,.005,litLime);
 // Contact plate, optical module and charging points on the reverse.
 b.puck(0,.017,-.118,.134,.038,graphite,black,frame,32);
 b.puck(0,.017,-.14,.099,.023,black,black,slate,28);
 for(const p of [-1,1]){
  b.inlay(p*.05,.017,-.153,.044,.029,.009,green,0,true);
  b.inlay(p*.041,-.167,-.113,.033,.033,.016,copper,0,true);
 }
}

const models={
 calc:calculator,
 graph(b){
 // Desktop graph instrument: wide screen, exposed pedestal and anodized foot.
 b.slab(0,-.379,.044,.64,.081,.443,graphite,{r:.038,rim:silvery,b:.025,steps:5});
 b.slab(0,-.248,-.084,.19,.258,.155,slate,{r:.046,rim:frame,b:.025,steps:6,turn:-3});
 b.slab(0,.128,0,.91,.577,.182,graphite,{r:.069,rim:slate,b:.029,steps:6});
 b.slab(0,.128,.097,.854,.517,.028,silvery,{r:.057,rim:frame,b:.008});
 b.slab(0,.134,.117,.815,.482,.018,mat(.061,.118,.089,.28,.34),{r:.049,b:.006,rim:slate});
 // y = x² − 4 with exact crossings at −2 and +2. Connected triangle strip:
 // no little gaps between the straight strokes when enlarged in the viewer.
 const q=.127,xy=mat(.51,.66,.57,.57,-.37),grid=mat(.24,.39,.31,.57,-.35);
 const dx=.089,dy=.043,axis=.128;
 for(let i=-4;i<=4;i++){
  if(Math.abs(i)<4)b.mark(i*dx,-.07,i*dx,.334,q,i===0?.009:.004,i===0?xy:grid);
  b.mark(-.341,axis+i*dy,.341,axis+i*dy,q,i===0?.009:.004,i===0?xy:grid);
 }
 const y=x=>axis+dy*(x*x-4),n=[0,0,1];
 let previous;
 for(let j=-28;j<=28;j++){
  const x=j/10,l=2*dy*x/dx,m=.010/Math.hypot(l,1);
  const lo=[x*dx+l*m,y(x)-m,q+.001],hi=[x*dx-l*m,y(x)+m,q+.001];
  if(previous)b.quad(previous.lo,lo,hi,previous.hi,litLime,[n,n,n,n]);
  previous={lo,hi};
 }
 for(const sign of [-1,1]){
  const x=2*sign*dx;
  b.puck(x,axis,q+.006,.019,.010,green,litLime,spring,16);
  b.inlay(x,axis,q+.012,.014,.014,.007,shadow);
  legend(b,'2',x+sign*.054,axis-.042,q+.005,.035,lettering);
  if(sign<0)legend(b,'−',x-.086,axis-.042,q+.005,.035,lettering);
 }
 b.puck(0,y(0),q+.008,.015,.011,green,spring,edge,16);

 for(const x of [-.286,.286]) b.puck(x,-.124,.112,.025,.018,slate,x<0?green:silvery,frame,20);
 b.slab(0,.142,-.099,.477,.105,.044,slate,{r:.042,rim:frame,b:.014,steps:3});
 for(let i=0;i<4;i++)b.mark(-.122,.115+i*.02,.122,.115+i*.02,-.123,.008,ink);
 },
 photomath:camera,
 scan:scanner,
 cards:deck,
 library(b){b.slab(-.25,0,-.055,.238,.873,.241,slate,{r:.045,rim:silvery,steps:3,turn:9}); const z=book(b,{w:.57,d:.20}); b.slab(.17,.03,z+.018,.113,.75,.022,green,{r:.017,steps:2});star(b,-.055,.10,z+.014,.095,lime);bar(b,-.058,-.106,z+.01,.204,.019,paper);},
 pdfSearch(b){const z=book(b,{color:slate});b.puck(.06,.03,z+.054,.213,.073,silvery,black,frame);b.puck(.06,.03,z+.106,.168,.034,slate,mat(.32,.50,.42,.18,.75));b.slab(.235,-.192,z+.049,.083,.30,.084,graphite,{r:.033,turn:38,rim:silvery,steps:3});},
 ai(b){ const z=devices(b,{w:.72,h:.83,tint:silvery}); b.slab(-.055,.12,z+.061,.48,.28,.093,green,{r:.096,b:.02,steps:3});b.slab(.093,-.145,z+.08,.39,.24,.09,rubber,{r:.087,b:.019,rim:frame});ticks(b,-.034,.155,z+.116,2,.264);star(b,.091,-.14,z+.134,.053,lime);},
 geometry:solids,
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
 wear:band,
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
 float rough=material.x, metal=max(0.,material.y);
 float emit=max(0.,-material.y);
 float diff=max(0.,dot(n,key));
 float fill=max(0.,dot(n,bounce));
 float horizon=.29+.103*n.y;
 float right=max(0.,dot(n,vec3(.76,.245,.60)));
 float fresnel=pow(1.-max(0.,dot(n,v)),3.);
 vec3 base=color*max(vec3(emit),horizon+warm*diff*.62+jade*.30*fill+vec3(.17,.18,.20)*right);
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
 float amt=(.19+metal*.46)*(1.-rough*.43)*(1.-emit*.70);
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
