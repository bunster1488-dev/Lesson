/* Lens and paper controls are attached to the original WebGL object.
 * Coordinates follow mesh-engine: X right, Y up, Z toward the viewer.
 * A plane's right/down vectors span its full physical authored extent.
 * Rear-camera X is reversed to read correctly from the back.
 */
(() => {
 'use strict';
 const plane=(origin,right,down,width,height)=>Object.freeze({
  origin:Object.freeze(origin),right:Object.freeze(right),down:Object.freeze(down),width,height
 });
 const framing=(yaw,pitch,roll,focus,sizeByWidth,sizeByHeight,maxSize)=>
  Object.freeze({yaw,pitch,roll,focus:Object.freeze(focus),sizeByWidth,sizeByHeight,maxSize});
 window.LessonCockpitCameraPlanes=Object.freeze({
  photomath:Object.freeze({
   main:plane([.209,.143,-.188],[-.540,0,0],[0,-.334,0],320,198),
   // The button is the middle of the three original rear pucks.
   // Its click area extends a little beyond its physical cap.
   shutter:plane([.388,.066,-.213],[-.116,0,0],[0,-.118,0],52,52),
   frame:framing(-171,-5,-1.6,[.024,-.024,-.193],1.174,1.53,820)
  }),
  scan:Object.freeze({
   // At rest the physical carriage is below the sheet. Sweep positions
   // are measured along the same world axis in both mesh and DOM projection.
   main:plane([-.281,.277,.167],[.562,0,0],[0,-.404,0],330,235),
   shutter:Object.freeze({...plane([-.289,-.113,.262],[.578,0,0],[0,-.099,0],340,52),
    sweep:Object.freeze([.382,.022])}),
   frame:framing(-8,-3,-1.6,[0,.033,.185],1.43,1.74,815)
  })
 });
})();
