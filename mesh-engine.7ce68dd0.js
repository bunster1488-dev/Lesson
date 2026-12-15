/* Lesson: parametric studio objects. World coordinates are X-right, Y-up, Z-front.
   No textures, network requests, continuous loops or DOM-owned compositing. */
(() => {
'use strict';
const TAU=2*Math.PI;
const mat=(r,g,b,rough=.5,metal=.3)=>[r,g,b,rough,metal];
// Close-up finish classes reuse the existing RGBA/roughness layout. Pack the
// class and hundredth-scale roughness into one exactly representable integer;
// the vertex shader restores the original roughness before any lighting.
const studioFinish=Object.freeze({
 satin:1, paper:2, ink:3, polymer:4, elastomer:5, ceramic:6,
 lens:7, screen:8, foil:9, wood:10, textile:11, stock:12, bookcloth:13, coneFace:14, coneRim:15, coneVolume:16
});
function finish(c,kind){
 const amount=c[3]<1?Math.round(c[3]*100):c[3]%128;
 return [c[0],c[1],c[2],studioFinish[kind]*128+amount,c[4]];
}
const glassFinish=(c,screen=false)=>finish(c,screen?'screen':'lens');
const graphite=finish(mat(.15,.18,.16,.4,.7),'satin'), frame=finish(mat(.44,.5,.44,.33,.83),'satin');
const black=finish(mat(.051,.075,.061,.26,.38),'polymer'), rubber=finish(mat(.12,.23,.162,.71,.03),'elastomer');
const green=finish(mat(.34,.60,.26,.39,.47),'ceramic'), lime=finish(mat(.66,.88,.45,.44,.17),'polymer');
const slate=finish(mat(.27,.39,.37,.4,.67),'ceramic'), silvery=finish(mat(.57,.64,.58,.35,.91),'satin');
const copper=finish(mat(.67,.48,.29,.39,.78),'foil');
const paper=finish(mat(.75,.81,.65,.83,.02),'paper'), edge=finish(mat(.55,.66,.43,.65,.08),'paper');
const linen=finish(mat(.23,.41,.27,.72,.09),'textile'), ink=finish(mat(.108,.20,.137,.74,.02),'ink');

const pi=Math.PI;
const clamp=(x,l,h)=>Math.max(l,Math.min(x,h));
const cross=(a,b)=>[a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]];
const minus=(a,b)=>a.map((v,i)=>v-b[i]);
const norm=a=>{const h=Math.hypot(...a)||1;return a.map(v=>v/h);};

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
    const paint=st===bands+1?(opts.core||m):opts.rim&&st>1&&st<bands*2+1?opts.rim:m;
    // Paper consists of several slightly uneven cut layers with real edge
    // normals. Only stock and the hardcover book opt into extra rings.
    const plies=st===bands+1&&opts.plies;
    if(plies){
     let low=prev,k=0;
     for(const tint of plies){
      const t=++k/plies.length;
      const high=t===1?points:points.map((p,j)=>{
       const [x,y,nx,ny]=local[j],wave=Math.sin(y*19+x*7+k*1.9)*.00042;
       const tooth=Math.sin(x*27-y*17+k*2.6)*.00062;
       return [p[0]+nx*tooth,p[1]+ny*tooth,prev[j][2]+t*(p[2]-prev[j][2])+wave];
      });
      for(let j=0,k=local.length-1;j<local.length;k=j++){
       tri(low[k],low[j],high[j],tint,prevN[k],prevN[j],normals[j]);
       tri(low[k],high[j],high[k],tint,prevN[k],normals[j],normals[k]);
      }
      low=high;
     }
    }else for(let j=0,k=local.length-1;j<local.length;k=j++){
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
 function mark(x1,y1,x2,y2,z,w,c){
  const length=Math.hypot(y2-y1,x1-x2)||1,u=(y2-y1)*w*.5/length,v=(x1-x2)*w*.5/length;
  quad([x1+u,y1+v,z],[x2+u,y2+v,z],[x2-u,y2-v,z],[x1-u,y1-v,z],c,[out,out,out,out]);
 }
 return {get data(){return view||(view=data.subarray(0,used));},slab,puck,sphere,mark,tri,quad,disk,inlay,rod};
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
const glass=finish(mat(.69,.93,.52,.68,-.57),'screen'),numeral=finish(mat(.046,.075,.052,.85,.015),'ink');
const aluminum=finish(mat(.51,.57,.53,.28,.81),'satin'),anodized=finish(mat(.28,.33,.30,.47,.57),'satin');
const spring=finish(mat(.72,1.01,.49,.43,.09),'polymer'),shadow=finish(mat(.026,.035,.027,.84,.02),'polymer');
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
 b.inlay(0,0,.116,.696,.892,.081,finish(mat(.154,.19,.17,.58,.34),'polymer'));
 // Recessed rubber mat and a narrow polished metal gasket.
 b.inlay(0,-.116,.117,.642,.608,.061,shadow);
 b.slab(0,.305,.118,.648,.238,.033,black,{r:.047,b:.010,rim:frame,bands:2});
 b.inlay(0,.305,.136,.613,.204,.032,glass);
 const z=.138;
 logotype(b,-.245,.35,z,.045,numeral);
 const exp='(8+4)×3';
 for(let i=0;i<exp.length;i++)legend(b,exp[i],-.25+i*.043,.264,z,.035,numeral);
 for(let i=0;i<2;i++)legend(b,'36'[i],.134+i*.092,.303,z,.083,numeral);
 b.mark(.071,.241,.071,.367,z,.003,finish(mat(.36,.51,.31,.92,0),'ink'));
 const caps=['C','(',')','⌫','7','8','9','÷','4','5','6','×','1','2','3','−','0',',','=','+'];
 const key=finish(mat(.265,.304,.274,.65,.16),'polymer'),aux=finish(mat(.52,.57,.49,.59,.34),'polymer'),op=finish(mat(.47,.69,.31,.57,.16),'polymer');
 for(let i=0;i<20;i++){
  const row=Math.floor(i/4),col=i%4,g=caps[i],x=(col-1.5)*.152,y=.119-row*.117;
  const skin=g==='='?spring:row===0?aux:col===3?op:key;
  const tint=skin===key?lettering:numeral;
  // Rounded gum keys with a shadow well and a satin chamfer.
  b.slab(x,y,.143,.132,.097,.052,skin,{r:.026,b:.015,precision:4,bands:2});
  if(g!=='⌫'){
   const size='÷×+−='.includes(g)?.055:'()'.includes(g)?.034:g===','?.064:.042;
   legend(b,g,x,y-(g===','?.014:0),.170,size,tint);
   if(g==='5') b.slab(x,y-.034,.169,.026,.007,.005,anodized,{r:.0028,b:.0016,bands:1,precision:1});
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
 b.inlay(0,.178,-.113,.128,.033,.013,shadow,0,true);
 b.inlay(0,.181,-.114,.084,.009,.004,anodized,0,true);
 for(const p of [-1,1])for(const q of [-1,1])b.puck(p*.256,q*.395,-.114,.032,.016,black,graphite,frame,14);
}


// Thin pressed-paper witness lines and actual folded surfaces, not
// rectangles pretending to be thickness. Helpers keep details compact.
const creditCardCore=finish(mat(.78,.81,.67,.87,.04),'paper');
function stackSeams(b,x,y0,y1,z0,z1,count) {
 const side=[1,0,0];
 for(let i=0;i<count;i++){
  const t=z0+(z1-z0)*(i+.5)/count,g=.009*(i%3);
  b.quad([x,y0+g,t],[x,y1-g,t-.0006],[x,y1-g,t+.0015],[x,y0+g,t+.0015],
    i%3?edge:paper,[side,side,side,side]);
 }
}
function foldedPage(b,x,y,z,w,c) {
 const a=[x-w,y,z],d=[x,y+w*.82,z],p=[x-w*.31,y+w*.28,z+w*.21];
 const n=norm(cross(minus(p,a),minus(d,a)));
 b.tri(a,d,p,c,n);
 b.tri(a,[x,y,z],d,ink,face);
 b.mark(a[0],a[1],d[0],d[1],z-.0001,.003,paper);
}
function screw(b,x,y,z,r,back=false) {
 const s=back?-1:1,n=[0,0,s],q=[x,y,z+s*.0018];
 let prior;
 for(let i=0;i<=12;i++){
  const t=i*TAU/12,p=[x+Math.cos(t)*r,y+Math.sin(t)*r,z];
  if(prior)b.tri(q,prior,p,aluminum,n);
  prior=p;
 }
 const a=.51*r,u=.13*r,c=.866,k=-.5;
 const t=(p,q)=>[x+p*c-q*k,y+p*k+q*c,z+s*.0022];
 b.quad(t(-a,-u),t(a,-u),t(a,u),t(-a,u),shadow,[n,n,n,n]);
}
function port(b,x,y,z,w,h,back=false) {
 const s=back?-1:1;
 b.inlay(x,y,z,w+.014,h+.014,h*.35,aluminum,0,back);
 b.inlay(x,y,z+.001*s,w,h,h*.40,shadow,0,back);
 b.inlay(x,y,z+.002*s,w*.64,h*.22,h*.095,slate,0,back);
}
function stitches(b,x0,x1,y,z,col,num) {
 for(let i=0;i<num;i++){
  const x=x0+(x1-x0)*(i+.2)/num;
  b.mark(x,y,x+(x1-x0)*.42/num,y,z,.0038,col);
 }
}

function card(b,x,y,z,w,h,turn,col){
 b.slab(x,y,z,w,h,.052,col,{r:.066,b:.009,turn,steps:3,core:col===paper?edge:creditCardCore});
}
function clipboard(b,tint=linen){
 b.slab(0,0,0,.74,.91,.14,tint,{r:.063,b:.023,rim:green,steps:3});
 for(let i=0;i<3;i++)card(b,.004+i*.005,-.009-i*.009,.077+i*.016,.64,.80,i-1,paper);
 b.slab(0,.405,.13,.254,.121,.085,frame,{r:.037,rim:silvery,b:.021,steps:3});
 return .161;
}

// The same r:h = 1:2 solid as the chat example, shown opened up at half
// height. The gap, sight line and brass pins are a teaching instrument.
function solids(b){
 const mint=finish(mat(.54,.90,.45,.30,.47),'ceramic'),shell=finish(mat(.31,.69,.46,.35,.57),'ceramic');
 const cut=finish(mat(.80,1.04,.56,.48,.07),'ceramic'),brass=finish(mat(.96,.69,.31,.36,.67),'foil');
 const inside=finish(mat(.17,.34,.25,.65,.26),'ceramic'),base=-.289,r=.34,gap=.049,slice=base+r,top=slice+r+gap;
 const sectionFace=finish(inside,'coneFace'),sectionRim=finish(cut,'coneRim');
 const solidRim=finish(slate,'coneVolume'),solidFace=finish(graphite,'coneVolume');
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
  const footing=y===base;
  const color=footing?solidRim:sectionRim,face=footing?solidFace:sectionFace;
  const underside=footing?solidFace:finish(graphite,'coneFace');
  b.disk(0,y,0,[[0,-.004,-1,underside],[radius,-.004,-.72,graphite],
   [radius+.003,.001,0,color],[radius-.001,.008,.82,color],[radius-.006,.009,1,color],
   [radius-.018,.009,1,face],[0,.009,1]],color,56,true);
 }
 const o=[0,base+.011,0],rad=pt(.386,r-.012,base+.011);
 b.rod(o,[0,top,0],.011,brass,14);b.rod(o,rad,.009,brass,12);
 for(const a of [.3,2.39,4.48]) {
  const c=pt(a,.358,-.297),e=pt(a,.369,-.297);
  b.quad([c[0]-.011,c[1],c[2]-.011],[e[0]-.011,e[1],e[2]-.011],
    [e[0]+.011,e[1],e[2]+.011],[c[0]+.011,c[1],c[2]+.011],foil,[up,up,up,up]);
 }
 for(let i=1;i<=4;i++){
  const y=base+.011+i*.054, j=pt(.386,.025,y);
  b.rod([0,y,0],j,i===2?.0038:.0026,cut,5);
 }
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
 const oxide=finish(mat(.23,.32,.29,.51,.50),'satin'),grip=finish(mat(.102,.134,.118,.82,.06),'elastomer');
 const barrel=finish(mat(.17,.19,.18,.32,.68),'satin'),chrome=finish(mat(.65,.70,.65,.23,.9),'satin');
 const optic=finish(mat(.06,.18,.19,.14,.83),'lens'),iris=finish(mat(.12,.42,.36,.26,.74),'satin');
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
 b.inlay(.291,.272,.105,.032,.021,.009,copper);
 b.quad([-.321,.363,-.035],[-.268,.363,-.035],[-.268,.363,-.026],[-.321,.363,-.026],graphite,Array(4).fill([0,1,0]));
 for(let i=0;i<72;i++){
  const a=i*TAU/72,c=Math.cos(a),s=Math.sin(a),n=[c,s,0],f=[0,0,1];
  const p=(r,t,z)=>[x+c*r-s*t,y+s*r+c*t,z];
  b.quad(p(.27,-.004,.154),p(.27,.004,.154),p(.27,.004,.216),p(.27,-.004,.216),i%9===0?slate:graphite,[n,n,n,n]);
  if(i%3===0)b.quad(p(.241,-.003,.296),p(.241,.003,.296),p(.224,.003,.296),p(.224,-.003,.296),i%18===0?spring:frame,[f,f,f,f]);
 }
 // The picture on the rear display matches the example in the worked demo.
 for(const p of [-1,1])screw(b,p*.298,.162,-.181,.018,true);
 b.inlay(-.061,-.024,-.181,.635,.422,.04,shadow,0,true);
 b.inlay(-.061,-.024,-.183,.578,.368,.024,oxide,0,true);
 b.inlay(-.061,-.024,-.185,.43,.244,.015,glassFinish(lettering,true),0,true);
 for(let i=0;i<3;i++)b.puck(.33,-.13+i*.137,-.19,.039,.039,barrel,slate,chrome,16);
 for(const [i,g] of [...'3x+6=18'].entries())legend(b,g,.091-i*.05,-.024,-.187,.042,numeral,true);
}

function deck(b){
 // LessCards use pressed color-through stock, not lime shell plastic.
 // Soft matte pulp on the face, three visibly cut tab edges and a foil
 // index in the margin. The UI prints over the exposed physical paper.
 const cream=finish(mat(.88,.86,.72,.91,.0),'stock'),deep=finish(mat(.69,.73,.53,.95,.0),'stock');
 const pale=finish(mat(.83,.81,.66,.94,.0),'stock'),pine=finish(mat(.101,.196,.137,.8,.01),'ink');
 const mint=finish(mat(.647,.779,.445,.88,.02),'stock'),backing=finish(mat(.72,.793,.509,.90,.0),'stock');
 const blueStock=finish(mat(.32,.45,.405,.86,.03),'stock'),greenStock=finish(mat(.32,.53,.348,.88,.02),'stock');
 const pressed=(x,y,z,w,h,turn,col,back=col)=>b.slab(x,y,z,w,h,.052,col,
   {r:.066,b:.009,turn,bands:2,precision:6,front:col,back,plies:[deep,pale,cream,pale,deep]});
 pressed(-.095,-.066,-.098,.596,.75,-18,blueStock);
 pressed(.114,-.031,-.017,.596,.75,13,greenStock);
 const leafBegin=b.data.length/11;
 pressed(.011,.014,.081,.607,.785,-4,mint,backing);
 // Everything printed on the leaf tilts and turns with the paper. The blank
 // center remains 3D paper in Try, where real text/controls are registered.
 const start=b.data.length,z=.109,n=[0,0,1];
 logotype(b,-.211,.307,z,.059,pine);
 b.mark(-.215,.263,.216,.263,z,.0032,deep);
 b.mark(-.215,-.247,.216,-.247,z,.0032,deep);
 const m=[-.195,-.319,z],q=[-.158,-.319,z],s=[-.182,-.286,z];
 b.tri(m,q,s,fern,n);
 b.mark(-.135,-.304,-.025,-.304,z,.0044,pine);
 for(const x of [.142,.175,.208])faceDot(b,x,-.304,z,.0059,pine);
 type(b,'01',.172,.308,z,.038,pine);
 // Subtle laid lines along the free short edge, away from mounted copy.
 for(let j=0;j<9;j++){
  const x=-.155+j*.035;
  b.mark(x,-.359,x+.014,-.359,z,.0016,deep);
 }
 const angle=-4*pi/180,c=Math.cos(angle),sine=Math.sin(angle);
 for(let i=start;i<b.data.length;i+=11)for(const j of [i,i+3]){
  const x=b.data[j],y=b.data[j+1];b.data[j]=x*c-y*sine+(j===i?.011:0);b.data[j+1]=x*sine+y*c+(j===i?.014:0);
 }
 const leafEnd=b.data.length/11;
 logotype(b,-.095,-.066,-.126,.121,cream,true);
 return {leafBegin,leafEnd};
}

function scanner(b){
 // A ruled diary under a floating optical bar. Page numbers and marked
 // rows are drawn as geometry, so they stay sharp at inspection zoom.
 const sheet=finish(mat(.88,.92,.77,.84,.04),'paper'),pen=finish(mat(.12,.18,.15,.78,.06),'ink');
 const page=clipboard(b,slate)+.003;
 for(let i=0;i<8;i++)b.mark(-.246,.178-i*.056,.246,.178-i*.056,page,.003,frame);
 b.mark(-.167,.227,-.167,-.289,page,.005,finish(mat(.65,.37,.22,.8,0),'ink'));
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
 const z=.234,barBegin=b.data.length/11;
 for(const p of [-1,1])b.slab(p*.329,-.162,.146,.082,.086,.19,graphite,{r:.021,rim:anodized,b:.01,bands:2});
 b.slab(0,-.162,z,.69,.058,.051,anodized,{r:.021,b:.012,rim:aluminum,bands:2});
 b.inlay(0,-.162,z+.027,.618,.019,.009,litLime);
 b.inlay(0,-.162,z+.026,.644,.035,.014,glassFinish(fern,true));
 for(const p of [-1,1])screw(b,p*.32,-.162,z+.027,.0105);
 const barEnd=b.data.length/11;
 stackSeams(b,.304,-.33,.298,.089,.14,4);
 b.inlay(0,-.205,page+.004,.542,.011,.005,green);
 b.inlay(0,.398,.174,.139,.017,.008,graphite);
 logotype(b,0,.02,-.072,.16,paper,true);
 return {barBegin,barEnd};
}

function band(b){
 // A curved strap rather than a rigid rectangular block behind the dial.
 b.slab(0,0,-.060,.389,.975,.097,finish(rubber,'elastomer'),{r:.071,rim:graphite,b:.022});
 for(let i=0;i<4;i++)b.inlay(0,-.316-i*.036,-.009,.074,.017,.0085,shadow);
 for(let i=0;i<6;i++)for(const p of [-1,1])b.mark(p*.112-.027,.333+i*.018,p*.112+.027,.333+i*.018,-.0095,.007,fern);
 for(let i=0;i<b.data.length;i+=11){
  const y=b.data[i+1],t=Math.max(0,Math.abs(y)-.255);
  b.data[i+2]-=1.55*t*t;
  const n=norm([b.data[i+3],b.data[i+4]+Math.sign(y)*3.1*t*b.data[i+5],b.data[i+5]]);
  b.data[i+3]=n[0];b.data[i+4]=n[1];b.data[i+5]=n[2];
 }
 b.slab(0,.024,.036,.522,.622,.20,graphite,{r:.129,rim:aluminum,b:.038});
 b.slab(0,.024,.134,.501,.6,.039,black,{r:.12,rim:frame,b:.012});
 b.inlay(0,.024,.154,.457,.555,.093,finish(mat(.032,.06,.05,.29,.22),'screen'));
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
 b.inlay(0,.017,-.153,.033,.033,.016,glassFinish(slate));
 for(const p of [-1,1]){
  b.inlay(p*.05,.017,-.153,.044,.029,.009,green,0,true);
  b.inlay(p*.041,-.167,-.113,.033,.033,.016,copper,0,true);
 }
}

// Printed parts use much less geometry than housings. Move the physical
// part and its print as a unit, rotating normals as well as positions.
const chalk=finish(mat(.88,.92,.78,.85,-.32),'paper'),fern=finish(mat(.15,.36,.26,.65,.11),'ceramic');
const foil=finish(mat(.95,.65,.31,.39,.68),'foil'),chamomile=finish(mat(.93,.73,.4,.41,.32),'foil');
const face=[0,0,1],rear=[0,0,-1];
function mount(b,draw,x=0,y=0,z=0,angle=0,axis=2){
 const start=b.data.length;draw();
 const points=b.data,c=Math.cos(angle*pi/180),s=Math.sin(angle*pi/180);
 const a=(axis+1)%3,d=(a+1)%3;
 for(let i=start;i<points.length;i+=11){
  for(const j of [i,i+3]){
   const u=points[j+a],v=points[j+d];points[j+a]=u*c-v*s;points[j+d]=u*s+v*c;
  }
  points[i]+=x;points[i+1]+=y;points[i+2]+=z;
 }
}
function type(b,t,x,y,z,h,paint,spacing=1.105){
 const width=k=>(k===':'?.45:k==='1'?.80:spacing)*h;
 const chars=Array.from(t);
 let left=x-.5*chars.reduce((s,k)=>s+width(k),0);
 for(const k of chars){
  const mid=left+.5*width(k);
  if(k===':')for(const p of [-1,1])b.inlay(mid,y+p*h*.22,z,h*.18,h*.18,h*.085,paint);
  else legend(b,k,mid,y,z,h,paint);
  left+=width(k);
 }
}
function faceDot(b,x,y,z,r,m){
 b.inlay(x,y,z,2*r,2*r,r,m);
}
function tickMark(b,x,y,z,w,c){
 b.mark(x-.39*w,y,x-.09*w,y-.31*w,z,.145*w,c);
 b.mark(x-.18*w,y-.31*w,x+.405*w,y+.29*w,z+.0002,.145*w,c);
}
function spine(b,x,y,z,w,h,d,cover){
 // Linen bookcloth, two boards and the page block in between.
 const a=d*.5;
 b.slab(x+.007,y,z,w-.043,h-.047,d-.036,chalk,{r:.019,b:.004,bands:1,precision:3});
 for(const p of [-1,1]){
  b.slab(x,y,z+p*(a-.012),w,h,.024,cover,{r:.032,b:.006,bands:1,precision:4});
 }
 b.slab(x-w*.5+.024,y,z,.056,h-.006,d+.006,cover,{r:.026,b:.022,bands:2,precision:3});
 const q=x+w*.5-.014;
 stackSeams(b,q,y-h*.5+.05,y+h*.5-.05,z-(d*.5-.025),z+(d*.5-.025),9);
  for(const u of [-1,1]){
   const t=y+u*(h*.5-.023),n=[0,u,0];
   for(let i=-3;i<=3;i++){
    const r=z+i*(d-.056)*.117;
    b.quad([x-w*.45,t,r],[x+w*.42,t,r],[x+w*.42,t,r+.0018],[x-w*.45,t,r+.0018],edge,[n,n,n,n]);
   }
  }
 return z+a;
}
function pencil(b,x,y,z,angle){
 // Turned cedar body and a sharpened graphite point.
 mount(b,()=>b.disk(0,0,0,[[0,-.384,-1,graphite],[.009,-.356,-.32,chalk],[.037,-.269,-.32,foil],
  [.037,.218,0,silvery],[.038,.224,0,foil],[.038,.238,0,anodized],[.038,.244,0,foil],
  [.038,.282,0,copper],[.035,.29,.58,spring],[.035,.334,0,spring],[.031,.339,.7,spring],[0,.339,1]],foil,16,true),x,y,z,angle);
}
function rings(b,x,y,z,axis=2){
 // Bent wire of a real spiral binding, visible from both sides.
 mount(b,()=>{
  const n=14,t=5,r=.067,w=.009;
  const row=a=>{
   const ring=[];
   for(let j=0;j<t;j++){
    const e=j*TAU/t,u=Math.cos(e),v=Math.sin(e),c=Math.cos(a),s=Math.sin(a);
    ring.push({p:[w*v,c*(r+w*u),s*(r+w*u)],n:[v,c*u,s*u]});
   }
   return ring;
  };
  let before=row(0);
  for(let j=1;j<=n;j++){
   const now=row(j*TAU/n);
   for(let l=0,k=t-1;l<t;k=l++){
    const a=before[k],d=before[l],v=now[l],u=now[k];
    b.quad(a.p,d.p,v.p,u.p,aluminum,[a.n,d.n,v.n,u.n]);
   }
   before=now;
  }
 },x,y,z,axis===2?0:90);
}
// A ceramic dial with a programmable sweep. Angles count from 12 clockwise.
function arc(b,x,y,z,r,w,a0,a1,paint){
 const count=Math.ceil(Math.abs(a1-a0)*100);
 let hi,lo;
 for(let i=0;i<=count;i++){
  const a=(a0+(a1-a0)*i/count)*TAU,c=Math.cos(a),s=Math.sin(a);
  const p=[x+s*r,y+c*r,z],q=[x+s*(r-w),y+c*(r-w),z];
  if(hi)b.quad(hi,p,q,lo,paint,[face,face,face,face]);
  hi=p;lo=q;
 }
}
function dial(b,x,y,z,r,m){
 b.disk(x,y,z,[[0,-.127,-1,graphite],[r-.04,-.127,-1,anodized],[r-.018,-.121,-.71,graphite],
  [r,-.089,0,graphite],[r,.076,0,aluminum],[r-.01,.089,.78,frame],
  [r-.038,.093,1,black],[r-.048,.089,.44,glassFinish(m,true)],[0,.089,1]],graphite,60);
 b.inlay(x,y,z-.129,r*1.44,r*1.44,r*.72-.001,rubber,0,true);
 logotype(b,x,y,z-.13,r*.33,aluminum,true);
 return z+.09;
}
// Bevel the contour of a flat object while keeping the inlaid top flat.
// Inward offsets meet at the miter of consecutive edges; a smooth transition
// to the face keeps the rim bright as the camera turns. CCW local outline.
function relief(b,p,faces,d,r,c,rim){
 const n=p.map(([x,y],i)=>{
  const [u,v]=p[(i+1)%p.length];return norm([v-y,x-u,0]);
 });
 const miter=n.map((q,i)=>{
  const v=n[(i+n.length-1)%n.length],s=1+v[0]*q[0]+v[1]*q[1];
  return [(q[0]+v[0])/s,(q[1]+v[1])/s];
 });
 let prev;
 for(const sign of [-1,1])for(let j=0;j<=3;j++){
  const a=(sign<0?3-j:j)*pi/6,u=Math.cos(a),v=Math.sin(a);
  const row=p.map(([x,y],i)=>[x-miter[i][0]*r*(1-u),y-miter[i][1]*r*(1-u),sign*(d*.5-r+r*v)]);
  if(!prev||sign>0&&j===3)for(const [i,k,t] of faces)b.tri(row[i],row[k],row[t],c,sign>0?face:rear);
  if(prev)for(let k=0;k<n.length;k++){
   const t=(k+1)%n.length,x=n[k][0],y=n[k][1],lo=[x*prev.u,y*prev.u,prev.v],hi=[x*u,y*u,sign*v];
   b.quad(prev.row[k],prev.row[t],row[t],row[k],j===0?rim:c,[lo,lo,hi,hi]);
  }
  prev={row,u,v:sign*v};
 }
}
function arrow(b,w,h,d,c,rim){
 const t=w*.5,u=h*.5,neck=t-h*.37;
 const p=[[-t,-u*.51],[neck,-u*.51],[neck,-u],[t,0],[neck,u],[neck,u*.51],[-t,u*.51]];
 relief(b,p,[[0,1,5],[0,5,6],[2,3,4]],d,Math.min(.019,d*.25),c,rim);
}
function bubble(b,side,c){
 const p=[],faces=[];
 for(let k=0;k<4;k++){
  for(let j=0;j<=11;j++){
   const a=(k+j/11)*pi*.5;
   p.push([(k===0||k===3?.227:-.227)+.113*Math.cos(a),(k<2?.074:-.074)+.113*Math.sin(a)]);
  }
  if(k===2){
   // The stem is part of the same extruded outline, not a pasted triangle.
   p.push([.084,-.187],[.233,-.282],[.201,-.187]);
  }
 }
 for(let i=1;i<p.length-1;i++){
  if(i===36){faces.push([36,37,38],[0,36,38]);i++;}
  else faces.push([0,i,i+1]);
 }
 mount(b,()=>relief(b,p,faces,.146,.021,c,c),0,0,0,side===-1?180:0,1);
 logotype(b,0,0,-.076,.09,c===spring?fern:chalk,true);
}
// Round-section handle or padlock shackle; there is space behind the handle.
function arch(b,x,y,z,r,leg,t,c){
 const n=32,m=10;
 let prev;
 for(let i=-1;i<=n+1;i++){
  const a=pi*clamp(i,0,n)/n,v=Math.cos(a),w=Math.sin(a),row=[];
  for(let j=0;j<m;j++){
   const s=TAU*j/m,h=Math.cos(s),u=Math.sin(s);
   row.push({p:[x+(r+t*h)*v,y+(r+t*h)*w-(i<0||i>n?leg:0),z+t*u],n:[h*v,h*w,u]});
  }
  if(prev)for(let j=0,k=m-1;j<m;k=j++){
   const p=prev[k],q=prev[j],a=row[j],g=row[k];
   b.quad(p.p,q.p,a.p,g.p,c,[p.n,q.n,a.n,g.n]);
  }
  prev=row;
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
 b.slab(0,.134,.117,.815,.482,.018,finish(mat(.061,.118,.089,.28,.34),'screen'),{r:.049,b:.006,rim:slate});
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
 for(const x of [-.071,.071])port(b,x,.055,-.092,.092,.025,true);
 for(const x of [-.206,.206])screw(b,x,.142,-.122,.014,true);
 for(let i=0;i<5;i++)b.inlay(-.125+i*.062,.143,-.123,.032,.061,.011,shadow,0,true);
 },
 photomath:camera,
 scan:scanner,
 cards:deck,
 library(b){
  const cloth=finish(mat(.196,.329,.244,.88,.01),'bookcloth'),clothDark=finish(mat(.123,.225,.174,.90,.01),'bookcloth');
  const greyCloth=finish(mat(.241,.343,.319,.91,.02),'bookcloth');
  const ivory=finish(mat(.885,.842,.707,.94,0),'stock'),vellum=finish(mat(.842,.819,.697,.94,0),'stock');
  const cream=finish(mat(.915,.874,.746,.90,0),'stock'),cut=finish(mat(.765,.740,.605,.96,0),'stock');
  const binding=finish(mat(.568,.616,.442,.94,0),'stock'),piping=finish(mat(.321,.432,.317,.88,.0),'bookcloth');
  const stamp=finish(mat(.73,.602,.327,.61,.42),'foil');
  mount(b,()=>{
   const z=spine(b,0,0,0,.557,.80,.137,greyCloth)+.002;
   for(const y of [-.296,.296])b.mark(-.264,y,.14,y,z,.014,stamp);
   logotype(b,0,0,-z,.133,vellum,true);
  },-.108,.008,-.101,11);
  mount(b,()=>{
   // Sewn headband, bevel-cut paper block and stationary rear board.
   b.slab(0,0,-.076,.610,.823,.026,clothDark,{r:.032,b:.005,bands:2,precision:5});
   const reverse=-.090;
   logotype(b,-.020,-.011,reverse,.112,binding,true);
   b.slab(.011,0,-.006,.553,.768,.150,ivory,
     {r:.022,b:.003,bands:2,precision:5,plies:[binding,vellum,ivory,cut,cream,cut,ivory]});
   b.slab(-.279,0,-.006,.053,.818,.162,cloth,{r:.025,b:.017,bands:2,precision:6});
   b.slab(-.231,0,.064,.068,.763,.013,binding,{r:.017,b:.004,bands:1,precision:3});
   b.inlay(.012,0,.072,.515,.735,.021,cream);
   // True page copy supplies the current number; the folded trim stays.
   b.mark(.244,.298,.244,-.274,.073,.0024,vellum);
   foldedPage(b,.254,-.341,.073,.040,vellum);
   for(const p of [-1,1]){
    b.slab(-.226,p*.374,.054,.064,.021,.032,piping,{r:.008,b:.003,bands:1,precision:3});
    for(let i=0;i<7;i++){
     const x=-.25+i*.008;
     b.mark(x,p*.368,x+.002,p*.380,.071,.0022,i%2?cream:stamp);
    }
   }
   // Woven bookmark exits the book at the foot; the tail reveals itself
   // in oblique views (not printed on the lid).
   const tape=finish(mat(.647,.431,.241,.83,.01),'bookcloth');
   b.slab(.162,-.397,.019,.058,.126,.006,tape,{r:.004,b:.001,bands:1});
   b.mark(.14,-.405,.183,-.405,.023,.003,stamp);
  },.055,.016,.075,-4);
  const coverBegin=b.data.length/11;
  mount(b,()=>{
   // One composite hinge leaf with an actual cloth board, cover corners,
   // bookplate, emboss and endpaper. This exact range opens in ‘Try’.
   const z=.098;
   b.slab(.011,0,.08725,.586,.824,.0205,cloth,{r:.031,b:.005,bands:2,precision:6,
     back:clothDark,core:piping,plies:[clothDark,piping,cloth]});
   b.inlay(.02,0,.076,.502,.746,.021,vellum,0,true);
   b.inlay(-.207,0,.075,.035,.746,.007,binding,0,true);
   b.inlay(.025,.213,.074,.271,.126,.011,ivory,0,true);
   logotype(b,-.062,.213,.073,.045,binding,true);
   b.inlay(-.235,0,z,.013,.738,.005,clothDark);
   b.inlay(-.226,0,z+.0008,.004,.739,.002,piping);
   for(const y of [-.290,.265]){
    b.mark(-.181,y,.246,y,z,.0048,stamp);
    b.mark(-.181,y+.011,.246,y+.011,z,.0016,piping);
   }
   logotype(b,-.139,.323,z,.058,cream);
   type(b,'42',.168,.322,z,.051,stamp);
   const a=[-.15,-.174,z],d=[.203,-.174,z],q=[.203,.143,z];
   for(const [u,v] of [[a,d],[d,q],[q,a]])b.mark(u[0],u[1],v[0],v[1],z,.009,stamp);
   b.mark(.161,-.174,.161,-.132,z+.0005,.004,cream);
   b.mark(.161,-.132,.203,-.132,z+.0005,.004,cream);
   for(const [x,y] of [a,d,q])faceDot(b,x,y,z+.001,.012,stamp);
   for(const v of [-1,1])b.mark(.244,v*.373,.275,v*.342,z,.0044,piping);
  },.055,.016,.075,-4);
  return {coverBegin,coverEnd:b.data.length/11};
 },
 pdfSearch(b){
  const z=spine(b,-.03,0,-.070,.63,.844,.125,slate)+.002;
  b.inlay(-.018,0,z,.535,.769,.015,chalk);
  logotype(b,-.212,.305,z+.002,.051,fern);
  type(b,'27',.157,.301,z+.002,.053,ink);
  for(let i=0;i<10;i++){
   const y=.218-i*.057;
   b.mark(-.239,y,.2-.047*(i%3),y,z+.001,i===0?.019:.010,i===0?ink:edge);
  }
  logotype(b,-.03,0,-.135,.15,chalk,true);
  // A loupe on a brass ferrule, over the median in the example on page 27.
  const x=-.065,y=.067;
  b.rod([x+.138,y-.141,.091],[.295,-.32,.091],.032,foil,16);
  b.rod([x+.182,y-.194,.091],[.319,-.347,.091],.052,graphite,22);
  for(const f of [.017,.188])b.rod([x+.182+f,y-.194-f*1.064,.091],[x+.196+f,y-.209-f*1.064,.091],.053,foil,22);
  b.disk(x,y,.079,[[0,-.055,-1,slate],[.21,-.055,-1,frame],[.229,-.042,-.5,graphite],
   [.232,-.033,0,anodized],[.232,.047,0,aluminum],[.227,.054,.7,frame],[.218,.057,1,foil],
   [.205,.057,1,graphite],[.195,.052,.72,black],[.19,.04,.1,black],[.181,.029,.2,finish(mat(.27,.44,.40,.21,.58),'lens')],
   [.142,.036,.96,finish(mat(.3,.48,.43,.23,.51),'lens')],[0,.045,1]],frame,56);
  for(const a of [.63,2.68,4.73])screw(b,x+.224*Math.cos(a),y+.224*Math.sin(a),.136,.0075);
  foldedPage(b,.224,-.345,z+.002,.047,edge);
  const q=.125,a=[x-.124,y-.074,q],d=[x+.124,y-.074,q],p=[x-.042,y+.123,q];
  for(const [u,v] of [[a,d],[d,p],[p,a]])b.mark(u[0],u[1],v[0],v[1],q,.011,lettering);
  b.mark(p[0],p[1],x,a[1],q+.001,.012,litLime);
  for(const v of [a,d,p,[x,a[1]]])faceDot(b,v[0],v[1],q+.002,.013,litLime);
 },
 ai(b){
  // The question and the answer sit at different depths. Reading from the
  // front, a rectangle divided along its diagonal becomes 24 ÷ 2 = 12.
  mount(b,()=>{
   bubble(b,-1,slate);
   const a=[-.197,-.076,.076],d=[.197,-.076,.076],p=[.197,.076,.076],q=[-.197,.076,.076];
   b.tri(a,d,p,spring,face);b.tri(a,p,q,fern,face);
   for(const [u,v] of [[a,d],[d,p],[p,q],[q,a],[a,p]])b.mark(u[0],u[1],v[0],v[1],.077,.009,chalk);
   b.inlay(.211,.119,.078,.136,.065,.019,fern);
   type(b,'42',.211,.119,.079,.035,chalk);
  },-.1,.226,-.093,4);
  mount(b,()=>{
   bubble(b,1,spring);type(b,'24÷2=12',0,0,.076,.073,numeral);
   tickMark(b,.204,-.101,.078,.063,fern);
  },.105,-.133,.087,-5);
 },

 geometry:solids,
 aiModels(b){
  // The die, its copper traces and peripheral leads are real separate parts.
  b.slab(0,0,-.034,.752,.752,.096,fern,{r:.036,rim:edge,b:.01,bands:2});
  b.slab(0,0,.052,.572,.572,.091,black,{r:.061,b:.025,bands:2});
  b.slab(0,0,.108,.451,.451,.055,aluminum,{r:.037,rim:frame,b:.014,bands:2});
  b.inlay(0,0,.136,.382,.382,.039,slate);
  b.inlay(0,0,.137,.344,.344,.03,finish(mat(.083,.176,.153,.22,.64),'ceramic'));
  logotype(b,0,.009,.138,.156,spring);
  faceDot(b,-.144,.138,.139,.012,chamomile);
  for(const y of [-.185,.185]){
   b.mark(-.088,y,.088,y,.1375,.006,anodized);
   for(const x of [-.113,.113])faceDot(b,x,y,.139,.008,foil);
  }
  for(let k=0;k<4;k++)mount(b,()=>{
   faceDot(b,.324,.324,.015,.023,foil);
   faceDot(b,.324,.324,.016,.016,black);
   for(let i=0;i<9;i++){
    const x=(i-4)*.064;
    b.mark(x*.84,.272,x,.315,.016,.01,foil);
    b.mark(x,.315,x,.349,.016,.012,foil);
    // Rectangular traces terminate on bent, metal leads. Nothing visible
    // from the underside relies on the front artwork.
    const a=x-.013,u=x+.013,v=.372,w=.444;
    const strip=(z,n)=>b.quad([a,v,z],[u,v,z],[u,w,z],[a,w,z],foil,[n,n,n,n]);
    strip(-.004,face);strip(-.042,rear);
    b.quad([a,w,-.004],[u,w,-.004],[u,w,-.042],[a,w,-.042],copper,Array(4).fill([0,1,0]));
    for(const d of [-1,1]){
     const q=x+.013*d;
     b.quad([q,v,-.004],[q,w,-.004],[q,w,-.042],[q,v,-.042],copper,Array(4).fill([d,0,0]));
    }
   }
  },0,0,0,k*90);
  b.inlay(0,0,-.083,.66,.66,.03,rubber,0,true);
  for(let i=-4;i<=4;i++)for(let j=-4;j<=4;j++){
   if(Math.abs(i)<2&&Math.abs(j)<2)continue;
   const x=.071*i,y=.071*j,r=.018;
   b.quad([x-r,y-r,-.084],[x+r,y-r,-.084],[x+r,y+r,-.084],[x-r,y+r,-.084],foil,[rear,rear,rear,rear]);
  }
  logotype(b,0,0,-.084,.105,aluminum,true);
 },
 study(b){
  // Two reference sheets and one formula card in a project wallet.
  b.slab(0,-.024,-.104,.725,.677,.125,fern,{r:.052,rim:slate,b:.018,bands:2});
  b.slab(-.174,.30,-.106,.371,.164,.086,fern,{r:.041,b:.013,bands:2});
  logotype(b,0,0,-.168,.118,aluminum,true);
  for(const i of [-1,1])mount(b,()=>{
   b.slab(0,0,0,.408,.57,.031,i===1?slate:chalk,{r:.043,b:.009,bands:2});
   for(let j=0;j<4;j++)b.mark(-.146,.208-j*.054,j%2?.059:.143,.208-j*.054,.017,.018,i===1?chalk:edge);
   if(i===-1)foldedPage(b,.172,-.238,.017,.047,edge);
  },.129*i,.092,.023+i*.023,-12*i);
  b.slab(0,-.179,.074,.733,.401,.071,fern,{r:.062,b:.018,rim:slate,bands:2});
  b.inlay(0,-.17,.111,.665,.298,.047,rubber);
  for(const y of [-.31,-.046]) stitches(b,-.283,.283,y,.112,linen,19);
  b.inlay(-.263,-.175,.113,.036,.078,.01,foil);
  type(b,'8×5÷2',-.036,-.128,.112,.072,lettering);
  b.mark(-.201,-.22,.201,-.22,.113,.009,fern);
  b.mark(-.201,-.22,-.048,-.22,.114,.009,spring);
  pencil(b,.315,.015,.163,-13);
 },
 smartToday(b){
  const z=dial(b,0,0,0,.406,rubber);
  // A 15 minute plan split into a 10 minute task and 5 minute recall.
  arc(b,0,0,z,.333,.091,.007,2/3-.007,litLime);
  arc(b,0,0,z,.333,.091,2/3+.007,.993,chamomile);
  for(let i=0;i<15;i++){
   const c=Math.cos(i*TAU/15),s=Math.sin(i*TAU/15);
   b.mark(.216*s,.216*c,.232*s,.232*c,z+.001,.008,aluminum);
  }
  type(b,'15',0,.006,z+.002,.153,lettering);
  type(b,'10',.247,-.15,z+.003,.039,numeral);
  type(b,'5',-.247,.15,z+.003,.040,numeral);
  b.slab(0,-.383,-.032,.446,.081,.345,frame,{r:.034,b:.014,bands:2});
  b.slab(0,-.418,-.034,.48,.032,.354,graphite,{r:.014,b:.01,bands:2});
 },
 examPrep(b){
  const z=.065;
  b.slab(0,0,-.079,.678,.83,.139,anodized,{r:.06,rim:aluminum,b:.026,bands:3});
  b.slab(0,-.014,.014,.607,.747,.075,paper,{r:.026,b:.012,bands:2});
  b.inlay(0,-.01,.052,.58,.711,.021,chalk);
  b.slab(0,.353,.065,.259,.13,.093,copper,{r:.039,b:.019,rim:foil,bands:2});
  b.inlay(0,.361,.113,.143,.021,.01,graphite);
  logotype(b,0,0,-.15,.103,aluminum,true);
  const a=[-.216,.041,z],v=[.215,.041,z],p=[-.082,.208,z];
  b.tri(a,v,p,edge,face);
  for(const [u,q] of [[a,v],[v,p],[p,a]])b.mark(u[0],u[1],q[0],q[1],z+.001,.013,fern);
  b.mark(p[0],p[1],p[0],a[1],z+.003,.009,fern);
  type(b,'8×3=',-.096,-.061,z,.057,ink);
  type(b,'24',.125,-.061,z,.057,ink);
  b.mark(.046,-.105,.208,-.026,z+.001,.012,copper);
  b.inlay(.003,-.222,z,.48,.144,.027,fern);
  type(b,'12',-.059,-.222,z+.001,.071,lettering);
  tickMark(b,.126,-.222,z+.002,.103,spring);
  foldedPage(b,.275,-.337,.055,.073,edge);
  stackSeams(b,.305,-.310,.27,-.011,.045,5);
  screw(b,-.075,.379,.113,.011);screw(b,.075,.379,.113,.011);
 },

 plan(b){
  // A standing tear-off calendar; the date matches the Monday scenario.
  b.slab(0,-.386,-.014,.766,.067,.398,graphite,{r:.024,b:.014,bands:2});
  for(const p of [-1,1])mount(b,()=>{
   b.slab(0,0,0,.706,.749,.045,fern,{r:.039,b:.01,bands:2});
   if(p<0)logotype(b,0,-.045,-.024,.143,chalk,true);
   else {
    b.slab(0,-.029,.036,.669,.663,.072,paper,{r:.042,b:.012,bands:2});
    b.inlay(0,-.029,.073,.642,.636,.032,chalk);
    b.inlay(0,.206,.074,.642,.168,.032,fern);
    stackSeams(b,.335,-.318,.276,.013,.06,7);
    stitches(b,-.279,.278,.126,.0755,linen,24);
    b.mark(-.321,.143,.321,.143,.075,.047,fern);
    logotype(b,-.25,.202,.076,.065,litLime);
    type(b,'12',.21,.198,.076,.073,chalk);
    type(b,'14',-.013,-.064,.075,.223,numeral);
    for(let i=-3;i<=3;i++)faceDot(b,i*.08,-.266,.075,i===-3?.022:.015,i===-3?fern:edge);
   }
  },0,-.027,p*.08,-p*14,0);
  for(const x of [-.214,-.142,.142,.214])rings(b,x,.362,-.003);
 },
 focus(b){
  const z=dial(b,0,-.026,0,.394,black);
  mount(b,()=>b.slab(0,0,0,.093,.065,.118,anodized,{r:.019,rim:aluminum,b:.013,bands:2}),.281,.259,-.014,-35);
  b.disk(0,.349,0,[[.046,0,.0,graphite],[.046,.04,.0,aluminum],[.092,.04,-1,frame],
   [.099,.048,-.57,aluminum],[.099,.09,.0,anodized],[.091,.099,.68,spring],[0,.099,1]],frame,28,true);
  for(let i=0;i<24;i++){
   const s=Math.sin(i*TAU/24),c=Math.cos(i*TAU/24);
   b.rod([s*.098,.405,c*.098],[s*.098,.433,c*.098],.004,frame,5);
  }
  const sweep=(32*60+36)/(45*60);
  arc(b,0,-.026,z,.317,.037,.006,sweep,litLime);arc(b,0,-.026,z,.317,.037,sweep+.006,.994,slate);
  for(let i=0;i<45;i++){
   const c=Math.cos(i*TAU/45),s=Math.sin(i*TAU/45),r=i%5?.26:.241;
   b.mark(r*s,r*c-.026,.272*s,.272*c-.026,z+.001,i%5?.005:.01,i%5?frame:paper);
  }
  type(b,'32:36',0,-.026,z+.002,.088,lettering);
  // A small three-stroke cue for the three swipes to quick access.
  for(const y of [-.20,-.176,-.152]){
   b.mark(-.029,y,0,y+.015,z+.002,.008,spring);
   b.mark(0,y+.015,.029,y,z+.002,.008,spring);
  }
 },
 lessonCoach(b){
  // A three-legged anatomy of a median. Matching strokes mark equal halves.
  const wood=finish(mat(.54,.38,.23,.55,.13),'wood');
  b.rod([0,.314,-.113],[.006,-.407,-.247],.026,wood,10);
  for(const sign of [-1,1])b.rod([sign*.115,.39,-.029],[sign*.304,-.414,.085],.03,wood,10);
  b.slab(0,.093,.06,.843,.566,.115,wood,{r:.044,b:.015,rim:foil,bands:2});
  b.inlay(0,.093,.119,.784,.507,.021,slate);
  b.inlay(0,.093,.12,.755,.483,.013,rubber);
  b.slab(0,-.161,.149,.815,.037,.17,wood,{r:.017,b:.005,bands:2});
  b.rod([.154,-.122,.178],[.328,-.122,.178],.019,chalk,14);
  b.slab(-.22,-.118,.173,.176,.049,.105,linen,{r:.018,rim:wood,b:.01,bands:2});
  b.inlay(-.22,-.118,.226,.139,.024,.009,wood);
  const a=[-.268,-.069],d=[.268,-.069],p=[-.105,.241];
  for(const [u,v] of [[a,d],[a,p],[d,p]])b.mark(...u,...v,.122,.014,chalk);
  b.mark(...p,0,a[1],.123,.014,litLime);
  for(const u of [a,d,p,[0,a[1]]])faceDot(b,...u,.124,.017,spring);
  for(const s of [-1,1])b.mark(s*.135-.011,-.046,s*.135+.011,-.093,.125,.01,chalk);
  type(b,'27',.268,.244,.122,.06,chalk);
  logotype(b,-.277,.244,.122,.059,spring);
  b.inlay(0,.092,-.001,.768,.49,.031,fern,0,true);
  logotype(b,0,.092,-.002,.112,chalk,true);
  for(const p of [-1,1])screw(b,p*.354,.301,-.002,.012,true);
 },
 changes(b){
  // The old room is crossed out; the new room is the bright pointer.
  b.disk(0,0,-.077,[[0,-.43,-1,graphite],[.242,-.43,-1,slate],[.249,-.421,-.51,graphite],
   [.246,-.378,.1,aluminum],[.221,-.369,.85,graphite],[.065,-.369,.85,frame],
   [.051,-.338,.22,slate],[.051,.393,.03,aluminum],[.045,.407,.7,frame],[0,.411,1]],graphite,40,true);
  b.sphere(0,.407,-.077,.056,foil,16,8);
  for(const i of [-1,1])mount(b,()=>{
   const old=i===-1;
   b.slab(0,0,0,.782,.232,.115,old?slate:spring,{r:.037,b:.016,rim:aluminum,bands:2});
   const paint=old?chalk:ink;
   type(b,old?'312':'205',-i*.095,.0,.059,.105,paint);
   if(old)b.mark(-.097,-.065,.28,.061,.061,.014,foil);
   mount(b,()=>arrow(b,.135,.16,.014,paint,anodized),i*.259,0,.061,old?180:0);
   for(const x of [-.352,.352])faceDot(b,x,0,.059,.009,anodized);
   for(const x of [-.32,.32])screw(b,x,-.067,.06,.012);
   logotype(b,0,0,-.059,.082,paint,true);
   b.slab(-i*.037,0,-.081,.15,.082,.068,anodized,{r:.024,rim:aluminum,b:.014,bands:2});
  },i*.038,.092-i*.142,.018,i<0?2:-2);
 },
 absent(b){
  // Rest day: a closed, paused school case with a stitched pocket.
  arch(b,0,.3,-.012,.122,.102,.027,fern);
  b.slab(0,-.04,-.079,.731,.628,.241,fern,{r:.139,b:.064,bands:3,precision:7});
  b.slab(0,-.04,.031,.727,.619,.064,graphite,{r:.132,b:.021,bands:2,precision:7});
  b.slab(0,-.04,.086,.726,.615,.116,slate,{r:.137,b:.034,bands:3,precision:7});
  b.slab(0,-.066,.145,.573,.429,.074,rubber,{r:.081,b:.024,bands:2});
  for(let i=-13;i<=13;i++)b.mark(i*.015-.004,.108+(i%2?.004:0),i*.015+.004,.108+(i%2?.004:0),.184,.009,frame);
  b.slab(.211,.084,.187,.042,.073,.021,copper,{r:.014,b:.005,turn:-11,bands:2,precision:2});
  b.inlay(.214,.076,.198,.019,.031,.007,ink,-11);
  for(let i=0;i<18;i++)for(const y of [.116,-.247]){
   const x=(i-8.5)*.022;b.mark(x-.006,y,x+.006,y,.184,.005,anodized);
  }
  b.disk(0,-.066,.184,[[.137,-.009,.03,frame],[.137,.009,.05,green],
   [.131,.015,.69,litLime],[.127,.016,1,litLime],[0,.016,1]],spring,40);
  for(const x of [-.039,.039])b.inlay(x,-.066,.201,.042,.138,.009,graphite);
  for(const x of [-.248,.248])b.slab(x,.175,.145,.049,.121,.058,copper,{r:.018,b:.009,bands:2});
  logotype(b,0,-.044,-.202,.123,chalk,true);
  for(const x of [-.20,.20])b.slab(x,-.038,-.197,.102,.479,.077,rubber,{r:.047,b:.022,bands:2});
 },
 tasks(b){
  b.slab(0,0,0,.701,.841,.171,slate,{r:.083,b:.029,rim:aluminum,bands:3});
  b.inlay(0,0,.087,.641,.777,.061,chalk);
  b.mark(-.232,-.352,.232,-.352,.089,.007,edge);
  logotype(b,-.226,.292,.089,.061,fern);
  type(b,'2',.075,.292,.089,.071,numeral);
  b.mark(.118,.245,.164,.338,.089,.01,fern);
  type(b,'3',.207,.292,.089,.071,fern);
  b.inlay(0,.187,.089,.522,.015,.007,edge);
  b.inlay(-.087,.187,.09,.348,.015,.007,fern);
  for(let i=0;i<3;i++){
   const y=.079-.167*i;
   const done=i<2;
   b.slab(0,y,.106,.562,.139,.041,done?linen:paper,{r:.026,b:.012,bands:2});
   faceDot(b,-.184,y,.128,.047,done?spring:fern);
   if(done)tickMark(b,-.184,y,.13,.078,numeral);
   else faceDot(b,-.184,y,.129,.036,chalk);
   b.mark(-.084,y+.019,.206-.056*(i%2),y+.019,.129,.017,done?chalk:ink);
   b.mark(-.084,y-.022,.105+.067*(i%2),y-.022,.129,.01,done?edge:fern);
   b.inlay(.231,y,.129,.021,.068,.009,done?fern:edge);
  }
  logotype(b,0,.011,-.086,.151,aluminum,true);
 },
 notes(b){
  b.slab(0,0,-.039,.635,.771,.073,slate,{r:.038,b:.014,bands:2});
  b.slab(.009,.006,.022,.597,.724,.067,paper,{r:.025,b:.012,bands:2});
  b.inlay(.01,.009,.057,.572,.706,.018,chalk);
  for(let i=0;i<6;i++)rings(b,-.307,-.285+i*.114,0,1);
  for(let i=0;i<6;i++)faceDot(b,-.271,-.285+i*.114,.058,.009,ink);
  stackSeams(b,.307,-.301,.301,.005,.049,6);
  logotype(b,0,0,-.077,.108,aluminum,true);
  logotype(b,-.158,.262,.058,.051,fern);
  b.mark(-.184,.221,.181,.221,.059,.007,edge);
  type(b,'1',.152,.267,.059,.036,fern);
  for(let i=0;i<3;i++)b.mark(-.173,-.166-i*.056,.192-.06*i,-.166-i*.056,.059,.019,i?edge:fern);
  // A cell, nucleus and membrane in the biology note, not generic text.
  let prior;
  for(let j=0;j<=54;j++){
   const t=j*TAU/54,f=1+.07*Math.cos(3*t)+.04*Math.sin(5*t);
   const v=[-.035+f*(.169*Math.cos(t)-.021*Math.sin(t)),.04+f*(.045*Math.cos(t)+.122*Math.sin(t)),.059];
   if(prior){
    b.tri([-.035,.04,.059],prior,v,edge,face);
    b.mark(prior[0],prior[1],v[0],v[1],.06,.011,fern);
   }
   prior=v;
  }
  faceDot(b,-.062,.039,.061,.055,fern);
  faceDot(b,-.077,.055,.062,.022,chalk);
  for(const [x,y,t] of [[.055,.091,-20],[-.139,-.021,20],[.047,-.018,17]])b.inlay(x,y,.063,.056,.024,.011,linen,t);
  for(const [x,y] of [[-.144,.071],[.018,.038],[-.074,.126],[-.096,-.039],[.084,.02],[.03,.139],[-.011,-.04]])faceDot(b,x,y,.064,.008,fern);
  b.mark(-.046,.037,.207,.154,.064,.006,ink);faceDot(b,.207,.154,.065,.013,ink);
  b.mark(.102,.02,.169,-.063,.064,.006,ink);faceDot(b,.169,-.063,.065,.013,ink);
  pencil(b,.269,.008,.119,-14);
 },
 grades(b){
  b.slab(0,-.324,0,.827,.121,.406,graphite,{r:.053,b:.028,rim:aluminum,bands:3});
  for(const i of [-1,0,1]){
   const grade=9+i,h=.058*grade;
   const c=i===1?spring:i===0?fern:slate;
   b.slab(i*.239,-.27+h*.5,.005,.196,h,.212,c,{r:.039,b:.024,rim:i===1?green:frame,bands:2});
   type(b,String(grade),i*.239,h-.357,.112,.067,i===1?numeral:chalk);
   for(let k=1;k<grade-2;k++)b.mark(i*.239-.051,-.27+k*.058,i*.239-.019,-.27+k*.058,.112,.006,i===1?fern:aluminum);
  }
  type(b,'27÷3=9',0,-.324,.205,.051,litLime);
  const datum=-.27+9*.058;
  b.rod([-.382,datum,-.13],[.381,datum,-.13],.009,foil,10);
  for(const x of [-.369,.369])b.rod([x,-.27,-.13],[x,datum+.009,-.13],.010,anodized,8);
  screw(b,-.307,-.324,.204,.017);screw(b,.307,-.324,.204,.017);
  logotype(b,0,-.324,-.205,.069,aluminum,true);
 },
 alerts(b){
  const y=-.047,q=dial(b,0,y,0,.325,ink);
  for(let i=0;i<60;i++){
   const c=Math.cos(i*TAU/60),s=Math.sin(i*TAU/60),r=i%5?.241:.219;
   b.mark(s*r,y+c*r,s*.256,y+c*.256,q+.001,i%5?.005:.012,i%5?frame:litLime);
  }
  for(const [str,x,h] of [['3',.181,0],['6',0,-.184],['9',-.181,0]])type(b,str,x,y+h,q+.002,.041,chalk);
  type(b,'12',0,y+.182,q+.002,.041,chalk);
  for(const x of [-.185,.185])screw(b,x,.173,.092,.015);
  // Seven o'clock, the weekday AlarmLess demo.
  b.mark(0,y-.021,0,y+.202,q+.003,.013,litLime);
  b.mark(.013,y+.02,-.063,y-.109,q+.004,.023,lettering);
  b.puck(0,y,q+.01,.023,.021,foil,chamomile,copper,12);
  b.rod([0,.248,0],[0,.397,0],.014,frame,14);
  b.rod([-.062,.399,0],[.062,.399,0],.024,aluminum,14);
  for(const p of [-1,1]){
   b.rod([p*.149,-.308,-.017],[p*.238,-.421,.026],.025,foil,12);
   mount(b,()=>{
    b.rod([0,-.119,0],[0,.146,0],.025,frame,12);
    b.disk(0,0,0,[[0,-.034,-1,slate],[.137,-.034,-1,anodized],[.15,-.027,-.63,aluminum],
     [.15,-.009,0,copper],[.14,0,.15,foil],[.131,.048,.36,copper],
     [.106,.083,.61,foil],[.061,.111,.92,foil],[0,.117,1]],copper,32,true);
   },p*.193,.289,-.027,-p*24);
  }
 },

 widget(b){
  // Lift a compact Lesson tile out of the launcher rather than showing a
  // second, unrelated full screen. Wallpaper layers remain on the phone.
  b.slab(0,.002,-.079,.524,.921,.126,graphite,{r:.112,b:.034,rim:aluminum,bands:3});
  b.inlay(0,0,-.014,.477,.878,.083,ink);
  b.slab(.261,.131,-.058,.022,.147,.038,anodized,{r:.009,rim:aluminum,b:.004,bands:1,precision:2});
  b.inlay(0,0,-.013,.452,.851,.071,glassFinish(rubber,true));
  for(let j=0;j<8;j++)arc(b,-.005,-.012,-.012,.157+j*.019,.01,.432-j*.002,.562+j*.002,j<4?fern:linen);
  faceDot(b,0,.401,-.011,.014,shadow);
  for(let i=-1;i<=1;i++)b.inlay(i*.123,-.318,-.01,.079,.079,.024,[slate,paper,fern][i+1]);
  b.inlay(0,-.397,-.011,.111,.009,.004,edge);
  logotype(b,0,0,-.144,.084,aluminum,true);
  b.slab(.134,.301,-.147,.162,.222,.043,slate,{r:.067,b:.013,bands:2});
  for(const y of [.254,.346]){
   b.inlay(.137,y,-.171,.082,.082,.041,black,0,true);
   b.inlay(.137,y,-.172,.042,.042,.021,fern,0,true);
  }
  b.slab(0,.071,.128,.741,.352,.097,fern,{r:.082,b:.029,rim:aluminum,bands:3});
  b.inlay(0,.071,.178,.679,.291,.056,spring);
  logotype(b,-.246,.071,.18,.083,numeral);
  type(b,'32:36',.061,.108,.18,.085,numeral);
  b.inlay(.061,.003,.18,.398,.019,.009,linen);
  b.inlay(.006,.003,.181,.288,.019,.009,numeral);
  type(b,'1',-.05,-.043,.18,.029,numeral);
  b.mark(-.025,-.054,-.01,-.032,.181,.003,numeral);
  type(b,'4',.011,-.043,.18,.029,numeral);
  b.inlay(0,.071,.078,.673,.287,.049,graphite,0,true);
  logotype(b,0,.071,.077,.09,aluminum,true);
 },
 setup(b){
  // Three independent controls: colour, language choice and grade scale.
  b.slab(0,-.012,0,.692,.83,.211,graphite,{r:.081,b:.037,rim:aluminum,bands:3});
  b.inlay(0,-.012,.107,.613,.747,.061,anodized);
  b.inlay(0,-.012,.108,.586,.723,.051,graphite);
  logotype(b,-.201,.269,.11,.061,litLime);
  for(let j=0;j<3;j++){
   faceDot(b,.059+j*.076,.267,.109,j?.022:.032,[litLime,chamomile,slate][j]);
  }
  for(let i=0;i<3;i++){
   const y=.124-i*.183;
   const x=[-.101,.038,.157][i];
   b.inlay(0,y,.11,.474,.063,.031,shadow);
   b.mark(-.194,y,x,y,.111,.01,i===1?chamomile:litLime);
   for(let k=-5;k<=5;k++){
    const u=.043*k;b.mark(u,y+.046,u,y+(k%5?.061:.075),.111,.006,k%5?frame:paper);
   }
   b.disk(x,y,.125,[[0,-.021,-1,graphite],[.066,-.021,-1,slate],[.073,-.014,-.31,anodized],
    [.073,.031,0,aluminum],[.067,.037,.71,frame],[.062,.039,1,black],
    [.055,.039,1,i===1?chamomile:spring],[0,.039,1]],frame,28);
   b.mark(x,y-.018,x,y+.041,.165,.009,graphite);
   for(const d of [-1,1])b.mark(x+d*.019,y-.009,x+d*.019,y+.025,.165,.004,fern);
  }
  b.inlay(0,0,-.107,.503,.625,.042,rubber,0,true);
  type(b,'5',-.222,-.331,.11,.031,paper);
  type(b,'10',.221,-.331,.11,.031,paper);
  logotype(b,0,0,-.108,.141,aluminum,true);
  for(const p of [-1,1])for(const q of [-1,1])b.inlay(.249*p,.321*q,-.109,.043,.043,.021,shadow,0,true);
 },
 backup(b){
  // Stacked files in a weather-sealed case. A keyhole and a real curved
  // shackle make the encrypted-backup option clear even in silhouette.
  b.slab(0,-.168,0,.74,.423,.322,fern,{r:.069,b:.027,rim:slate,bands:3});
  b.slab(0,.054,.007,.785,.109,.358,graphite,{r:.037,b:.017,rim:aluminum,bands:2});
  b.inlay(0,.054,.189,.568,.023,.01,rubber);
  for(const x of [-.335,.335])screw(b,x,.052,.188,.016);
  for(let i=-1;i<=1;i++)mount(b,()=>{
   b.slab(0,0,0,.469,.342,.038,[slate,fern,chalk][i+1],{r:.029,b:.007,bands:1});
   if(i===1){
    logotype(b,-.162,.094,.021,.047,fern);
    b.mark(-.097,.094,.176,.094,.021,.019,fern);
    b.mark(-.175,.021,.132,.021,.021,.013,edge);
    foldedPage(b,.213,-.137,.022,.051,edge);
   }
  },i*.064,.222,-.028+i*.068,-i*9);
  for(const p of [-1,1]){
   b.slab(p*.286,-.072,.166,.053,.205,.033,anodized,{r:.018,b:.009,bands:2});
   b.slab(p*.286,-.011,.184,.075,.081,.043,aluminum,{r:.019,b:.008,bands:1});
  }
  arch(b,0,.003,.208,.093,.119,.022,aluminum);
  b.slab(0,-.169,.21,.293,.216,.121,foil,{r:.048,b:.018,rim:copper,bands:3});
  faceDot(b,0,-.149,.272,.031,ink);
  b.inlay(0,-.183,.273,.025,.069,.008,ink);
  logotype(b,0,-.164,-.163,.126,chalk,true);
 },
 updates(b){
  // A three-dimensional download arrow clears the slot of the receiving
  // drive. No version number is baked into the mesh.
  b.slab(0,-.278,0,.789,.266,.438,slate,{r:.078,b:.032,rim:aluminum,bands:3});
  b.slab(0,-.234,.007,.802,.038,.442,graphite,{r:.018,b:.008,bands:2});
  b.inlay(0,-.31,.221,.437,.034,.014,black);
  b.inlay(0,-.31,.222,.352,.012,.006,anodized);
  port(b,.105,-.28,-.222,.106,.034,true);
  faceDot(b,.276,-.31,.222,.017,litLime);
  b.slab(0,-.148,0,.511,.042,.211,black,{r:.017,b:.009,bands:2});
  mount(b,()=>arrow(b,.519,.588,.127,spring,fern),0,.178,0,-90);
  logotype(b,0,.277,.065,.097,ink);
  logotype(b,0,.277,-.065,.097,ink,true);
  for(const p of [-1,1]){
   b.inlay(p*.272,-.325,-.222,.092,.039,.01,graphite,0,true);
   b.slab(p*.234,-.409,0,.112,.03,.288,rubber,{r:.014,b:.009,bands:2});
  }
  logotype(b,0,-.311,-.223,.063,aluminum,true);
 },

 wear:band,
};
const vertex=`
attribute vec3 p,n,c;
attribute vec2 surface;
uniform mat3 turn;
uniform vec2 center, viewport;
uniform vec3 partShift;
uniform float size, layer, focal;
varying vec3 normal,color,point;
varying vec2 material;
varying float finishId;
varying vec3 objectPlane;
void main(){
 vec3 q=turn*p+partShift;
 normal=turn*n; color=c; point=q; objectPlane=p;
 finishId=floor(surface.x/128.);
 material=vec2(finishId>.5?(surface.x-finishId*128.)/100.:surface.x,surface.y);
 float w=1.0-q.z*focal;
 vec2 offset=vec2(q.x,-q.y)*size;
 vec2 pos=(((center*w+offset)/viewport)*2.0-vec2(w))*vec2(1.,-1.);
 gl_Position=vec4(pos,layer*w-.15*q.z,w);
}`;
const fragment=`
precision mediump float;
varying vec3 normal,color,point;
varying vec2 material;
varying float finishId;
varying vec3 objectPlane;
uniform float alpha, studio, modelSamples;
uniform vec2 geometryInk;
const vec3 warm=vec3(1.0,.98,.90);
const vec3 jade=vec3(.69,1.0,.79);
const vec3 key=vec3(-.43,.64,.632);
const vec3 bounce=vec3(.716,.196,-.67);
// Object-space fibers, with no frame seed or texture. Interpolated cell
// noise is band-limited in low pixel density or at grazing viewing angles.
// High precision for fiber coordinates only; existing shading and
// all unmodified materials still use their original ES 1.0 precision.
#ifdef GL_FRAGMENT_PRECISION_HIGH
#define FIBER_FP highp
#else
#define FIBER_FP mediump
#endif
FIBER_FP float looseFiber(FIBER_FP vec2 cell) {
 FIBER_FP vec3 q=fract(vec3(cell.x,cell.y,cell.x)*vec3(.1031,.1127,.0923));
 q+=dot(q,q.yzx+23.71);
 return fract((q.x+q.y)*q.z);
}
FIBER_FP float felt(FIBER_FP vec2 uv) {
 FIBER_FP vec2 c=floor(uv);
 FIBER_FP vec2 f=fract(uv);
 f=f*f*(3.-2.*f);
 return mix(mix(looseFiber(c),looseFiber(c+vec2(1.,0.)),f.x),
            mix(looseFiber(c+vec2(0.,1.)),looseFiber(c+vec2(1.,1.)),f.x),f.y)-.5;
}
float stockTooth(vec3 loc, float resolution) {
 float tooth=0.;
 if(resolution>79.){
  // Tight cellulose clumps are low-contrast; the elongated laid fibers
  // are distinct threads, not a blown-up noise tile or a polished coating.
  FIBER_FP vec2 p=vec2(loc.x+.261*loc.y,loc.y-.327*loc.x)+vec2(.318,.194);
  tooth=felt(p*vec2(92.,112.))*.058*smoothstep(79.,250.,resolution);
  if(resolution>265.){
   tooth+=felt(p*vec2(112.,338.))*.085*smoothstep(265.,722.,resolution);
  }
  if(resolution>557.){
   FIBER_FP vec2 s=vec2(loc.x-.46*loc.y,loc.y+.28*loc.x)*vec2(62.,226.);
   FIBER_FP vec2 f=fract(s)-.5,c=floor(s);
   float seed=looseFiber(c);
   float filament=1.-smoothstep(.23,.43,length(vec2(f.x*1.19,(f.y-.16*f.x)*3.5)));
   tooth+=filament*(seed<.49?-.067:.057)*smoothstep(.64,.89,abs(seed*2.-1.))*smoothstep(557.,1040.,resolution);
  }
 }
 return tooth;
}
float coverWeave(vec3 loc, float resolution) {
 if(resolution<103.)return 0.;
 FIBER_FP vec2 yarn=loc.xy*vec2(288.,397.);
 float shade=(sin(yarn.x)*sin(yarn.y));
 return shade*.062*smoothstep(103.,420.,resolution);
}
float paperSeed(vec2 cell) {
 vec3 v=fract(vec3(cell.x,cell.y,cell.x)*.1031);
 v+=dot(v,v.yzx+31.32);
 return fract((v.x+v.y)*v.z);
}
float paperNoise(vec2 uv) {
 vec2 c=floor(uv),f=fract(uv);
 f=f*f*(3.-2.*f);
 return mix(mix(paperSeed(c),paperSeed(c+vec2(1.,0.)),f.x),
            mix(paperSeed(c+vec2(0.,1.)),paperSeed(c+vec2(1.,1.)),f.x),f.y)-.5;
}
float paperTooth(vec2 uv,float sampleDensity) {
 float pulp=paperNoise(uv*vec2(41.,47.))*smoothstep(45.,136.,sampleDensity);
 vec2 fiber=vec2(uv.x+uv.y*.35,uv.y-uv.x*.22);
 float fibre=paperNoise(fiber*vec2(66.,109.))*smoothstep(179.,426.,sampleDensity);
 return .041*pulp+.114*fibre;
}
void main(){
 vec3 n=normalize(normal), v=normalize(vec3(0.,0.,5.)-point), r=reflect(-v,n);
 float rough=material.x, metal=max(0.,material.y);
 float emit=max(0.,-material.y);
 float diff=max(0.,dot(n,key));
 float fill=max(0.,dot(n,bounce));
 float horizon=.29+.103*n.y;
 float right=max(0.,dot(n,vec3(.76,.245,.60)));
 float grazing=1.-clamp(dot(n,v),0.,1.);
 float fresnel=grazing*grazing*grazing;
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
 // The same colors and bevels are lit as a close-up, not swapped for a
 // different model. Only a true cover/lens receives the sharp softbox;
 // other surfaces retain broad, energy-conserving reflections.
 if(studio>0. && finishId>.5) {
  const float HALF=.5;
  float kind=floor(finishId+HALF);
  vec3 study=lit;
  if(kind==7. || kind==8.) {
   float screen=kind-7.;
   float stripWidth=.242+rough*.13+screen*.08;
   float softbox=1.-smoothstep(.037,stripWidth,abs(r.x+.32+.15*r.y));
   softbox*=softbox*smoothstep(-.47,.27,r.y)*smoothstep(.12,.47,r.z);
   float opposite=(1.-smoothstep(.095,.35,abs(r.x-.31)))*smoothstep(.03,.64,r.y);
   float ff=fresnel*grazing*grazing;
   float strength=mix(.39,.26,screen);
   float coat=(softbox*strength+opposite*.07+ff*.15)*(1.-rough*.59)*(1.-emit*.62);
   vec3 coatedLight=mix(vec3(.95,.99,.94),vec3(.78,.98,.91),min(.67,ff*2.3));
   study=mix(lit,coatedLight,min(.28,coat));
  }else if(kind==1. || kind==9.) {
   // Machined metal and brass favor a long soft brush, not a reflected
   // rectangular window. The original metal color remains in the lobe.
   float grainAxis=r.x+.24+.14*r.y;
   float sweep=(1.-smoothstep(.09,.66,abs(grainAxis)))*smoothstep(-.68,.39,r.y);
   float body=(1.-smoothstep(.28,.98,abs(r.x-.18)))*smoothstep(.03,.43,r.z);
   study=lit-shine*.40 + reflectance*(sweep*.069+body*.033)*(.65+metal*.35);
  }else if(kind==2. || kind==3. || kind==10. || kind==11.) {
   // Fiber absorbs narrow reflections; a tiny bit of diffuse return
   // separates warm paper, printed ink, timber and bookcloth.
   float fiber=kind==3.?.68:kind==2.?.83:.76;
   vec3 scatter=kind==10.?vec3(.035,.022,.014):kind==11.?vec3(.021,.035,.022):vec3(.029,.031,.026);
   study=lit-shine*fiber + color*scatter*(.53+.47*diff);
   if(kind==2.){
    float density=modelSamples*max(.06,1.-grazing);
    float tooth=paperTooth(objectPlane.xy,density);
    study*=1.+tooth;
   }
  }else if(kind==12. || kind==13.) {
   // Dry paper has broad directional scatter and no rectangular sheen.
   // Bookcloth's warp/weft stays on the board and catches grazing light.
   float density=modelSamples*max(.042,1.-grazing);
   float fiber=kind==12.?stockTooth(objectPlane,density):coverWeave(objectPlane,density);
   float soft=kind==12.?.024:.045;
   study=(base+color*(.031+soft*fresnel+.030*right)+shine*(kind==12.?.095:.24))*(1.+fiber);
  }else if(kind==5.) {
   // Silicone/elastomer: dark, soft rim under grazing light, no sparkle.
   study=lit-shine*.80 + color*fresnel*.055;
  }else if(kind==6. || kind==14. || kind==15. || kind==16.) {
   // Painted ceramic/powder-coated material wants a wide satin return.
   study=lit-shine*.57 + color*(.026*fill+.024*right);
  }else {
   // Molded matte caps and panel surfaces have only a well-broken sheen.
   study=lit-shine*.45 + color*(right*.016);
  }
  lit=mix(lit,study,studio);
 }
 // These coats are packed only into the real circular cone slices and base,
 // so the light follows the solid and never bleeds onto its stand or UI.
 if(geometryInk.x>.001) {
  if(abs(finishId-14.)<.25) lit=mix(lit,vec3(.50,.82,.36),geometryInk.x*(.57+.16*diff));
  else if(abs(finishId-15.)<.25) lit=mix(lit,vec3(.86,.99,.47),geometryInk.x*.78);
 }
 if(geometryInk.y>.001 && abs(finishId-16.)<.25) {
  lit=mix(lit,vec3(.83,.59,.27),geometryInk.y*(.47+.24*fresnel));
 }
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
// Rotate only the packed range of the physical top flashcard. Keep its
// embedded roll, and lift enough to clear the two stationary cards at 90°.
function turnLeaf(turn,degrees){
 const tilt=rotation(0,0,4),untilt=rotation(0,0,-4),spin=rotation(degrees,0,0);
 const multiply=(a,b)=>b.map((_,i)=>{
  const row=i%3,j=i-row;
  return a[row]*b[j]+a[row+3]*b[j+1]+a[row+6]*b[j+2];
 });
 const move=(a,p)=>[0,1,2].map(i=>a[i]*p[0]+a[i+3]*p[1]+a[i+6]*p[2]);
 const local=multiply(multiply(tilt,spin),untilt);
 const pivot=[.011,.014,.081],moved=move(local,pivot);
 const edge=Math.abs(Math.sin(degrees*pi/180));
 const shift=pivot.map((v,i)=>v-moved[i]+(i===2?.245*edge:i===1?.028*edge:0));
 return [multiply(turn,local),move(turn,shift)];
}
// A hardcover opens around the actual seam. Compose a local-Y rotation
// within the baked −4° roll, then place the axis back on its physical spine.
const bookTilt=rotation(0,0,4),bookUntilt=rotation(0,0,-4);
const bookHinge=[.055-.282*bookTilt[0],.016-.282*bookTilt[1],.1523];
function turnBook(turn,degrees){
 const multiply=(a,b)=>b.map((_,i)=>{
  const row=i%3,j=i-row;
  return a[row]*b[j]+a[row+3]*b[j+1]+a[row+6]*b[j+2];
 });
 const move=(a,p)=>[0,1,2].map(i=>a[i]*p[0]+a[i+3]*p[1]+a[i+6]*p[2]);
 const local=multiply(multiply(bookTilt,rotation(-degrees,0,0)),bookUntilt);
 const moved=move(local,bookHinge);
 return [multiply(turn,local),move(turn,bookHinge.map((v,i)=>v-moved[i]))];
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
 const uniforms={};for(const key of ['turn','center','viewport','size','layer','focal','alpha','studio','modelSamples','partShift','geometryInk'])uniforms[key]=gl.getUniformLocation(program,key);
 const buffers=new Map();
 let disposed=false,lost=false;
 const contextLost=e=>{e.preventDefault();lost=true;};
 canvas.addEventListener('webglcontextlost',contextLost);
 const mesh=id=>{
  if(!Object.hasOwn(models,id))return null;
  if(buffers.has(id))return buffers.get(id);
  const b=builder();const parts=models[id](b);const v=gl.createBuffer();gl.bindBuffer(gl.ARRAY_BUFFER,v);
  gl.bufferData(gl.ARRAY_BUFFER,b.data,gl.STATIC_DRAW);
  const result={v,count:b.data.length/11,parts};buffers.set(id,result);return result;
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
   const {id,x,y,size,yaw=0,pitch=0,roll=0,alpha=1,studio=0,cardFlip=0,bookOpen=0,scanOffset=0,geometryInk=null}=list[i];const m=mesh(id);
   if(!m)continue;
   gl.bindBuffer(gl.ARRAY_BUFFER,m.v);
   let j=0;
   for(const [name,width] of [['p',3],['n',3],['c',3],['surface',2]]){
    gl.vertexAttribPointer(attribute[name],width,gl.FLOAT,false,44,j*4);gl.enableVertexAttribArray(attribute[name]);j+=width;
   }
   const turn=rotation(yaw,pitch,roll);
   gl.uniformMatrix3fv(uniforms.turn,false,turn);
   gl.uniform2f(uniforms.center,x,y);gl.uniform1f(uniforms.size,size);gl.uniform1f(uniforms.alpha,clamp(alpha,0,1));
   gl.uniform1f(uniforms.studio,clamp(Number(studio)||0,0,1));
   gl.uniform1f(uniforms.modelSamples,Math.min(2048,size*dpr));
   gl.uniform2f(uniforms.geometryInk,id==='geometry'?clamp(geometryInk?.[0]||0,0,1):0,
    id==='geometry'?clamp(geometryInk?.[1]||0,0,1):0);
   gl.uniform1f(uniforms.layer,.75-i*1.5/Math.max(1,list.length-1));
   gl.uniform1f(uniforms.focal,Math.min(.5,size/1100));
   const angle=Number(cardFlip)%360;
   if(id==='scan'&&m.parts&&Number.isFinite(scanOffset)&&Math.abs(scanOffset)>.001){
    const {barBegin,barEnd}=m.parts;
    gl.drawArrays(gl.TRIANGLES,0,barBegin);
    gl.drawArrays(gl.TRIANGLES,barEnd,m.count-barEnd);
    gl.uniform3f(uniforms.partShift,turn[3]*scanOffset,turn[4]*scanOffset,turn[5]*scanOffset);
    gl.drawArrays(gl.TRIANGLES,barBegin,barEnd-barBegin);
    gl.uniform3f(uniforms.partShift,0,0,0);
   }else if(id==='cards'&&m.parts&&Number.isFinite(angle)&&Math.abs(angle)>.001){
    const {leafBegin,leafEnd}=m.parts;
    gl.drawArrays(gl.TRIANGLES,0,leafBegin);
    gl.drawArrays(gl.TRIANGLES,leafEnd,m.count-leafEnd);
    const [matrix,shift]=turnLeaf(turn,angle);
    gl.uniformMatrix3fv(uniforms.turn,false,matrix);
    gl.uniform3f(uniforms.partShift,shift[0],shift[1],shift[2]);
    gl.drawArrays(gl.TRIANGLES,leafBegin,leafEnd-leafBegin);
    gl.uniform3f(uniforms.partShift,0,0,0);
   }else if(id==='library'&&m.parts&&Number.isFinite(bookOpen)&&bookOpen>.001){
    const {coverBegin,coverEnd}=m.parts;
    gl.drawArrays(gl.TRIANGLES,0,coverBegin);
    if(coverEnd<m.count)gl.drawArrays(gl.TRIANGLES,coverEnd,m.count-coverEnd);
    const [matrix,shift]=turnBook(turn,clamp(bookOpen,0,145));
    gl.uniformMatrix3fv(uniforms.turn,false,matrix);
    gl.uniform3f(uniforms.partShift,shift[0],shift[1],shift[2]);
    gl.drawArrays(gl.TRIANGLES,coverBegin,coverEnd-coverBegin);
    gl.uniform3f(uniforms.partShift,0,0,0);
   }else gl.drawArrays(gl.TRIANGLES,0,m.count);
  }
  return true;
 }
 function draw(id,yaw=0,pitch=0,roll=0,opts={}){
  const width=opts.width??(canvas.clientWidth||canvas.width),height=opts.height??(canvas.clientHeight||canvas.height);
  return drawScene([{id,yaw,pitch,roll,x:opts.x??width*.5,y:opts.y??height*.5,size:opts.size??Math.min(width,height)*.93,alpha:opts.alpha??1,studio:opts.studio??0,cardFlip:opts.cardFlip??0,bookOpen:opts.bookOpen??0,geometryInk:opts.geometryInk??null,scanOffset:opts.scanOffset??0,depth:0}],width,height,opts.dpr??1);
 }
 function dispose(){
  if(disposed)return;disposed=true;
  canvas.removeEventListener('webglcontextlost',contextLost);
  for(const {v} of buffers.values())gl.deleteBuffer(v);
  buffers.clear();gl.deleteProgram(program);
 }
 return Object.freeze({drawScene,draw,dispose,supports:id=>Object.hasOwn(models,id),get available(){return !disposed&&!lost&&!gl.isContextLost();}});
}
// Close-up compositions use the very same model IDs and cached buffers as
// the gallery. Each still is a framing suggestion; the controller does not
// reset the model for demo steps, and no pose starts a render loop.
const closeups={
 calc:       [-24,-7,-5,.945],
 graph:      [-21,-9,-4,.94],
 photomath:  [-26,-10,-4,.935],
 scan:       [-26,-7,-5,.94],
 cards:      [-23,-8,-4,.945],
 library:    [-25,-8,-5,.95],
 pdfSearch:  [-25,-9,-7,.965],
 ai:         [-26,-8,-2,.965],
 geometry:   [-31,-12,-4,.92],
 aiModels:   [-32,-12,-4,.965],
 study:      [-27,-8,-6,.95],
 smartToday: [-26,-10,-5,.955],
 examPrep:   [-23,-8,-5,.95],
 plan:       [-26,-10,-5,.945],
 focus:      [-25,-8,-5,.955],
 lessonCoach:[-23,-8,-4,.95],
 changes:    [-25,-7,-4,.945],
 absent:     [-29,-10,-4,.975],
 tasks:      [-22,-8,-4,.97],
 notes:      [-23,-10,-5,.963],
 grades:     [-26,-13,-4,.94],
 alerts:     [-26,-9,-3,.95],
 widget:     [-24,-9,-4,.97],
 setup:      [-27,-11,-4,.967],
 backup:     [-26,-12,-5,.965],
 updates:    [-29,-13,-4,.937],
 wear:       [-26,-8,-4,.96]
};
for(const id of Object.keys(closeups)){
 const [yaw,pitch,roll,scale]=closeups[id];closeups[id]=Object.freeze({yaw,pitch,roll,scale});
}
Object.freeze(closeups);
function demoPose(id){
 return Object.hasOwn(closeups,id)?closeups[id]:null;
}

window.LessonMeshes=Object.freeze({create,demoPose,cardFlip:true,bookOpen:true,ids:Object.freeze(Object.keys(models))});
})();
