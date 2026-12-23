// Shared PSD artwork for the six dynamic plates.
const {createCanvas,loadImage}=require('@napi-rs/canvas')
const slice=require('./inventory/slice.cjs')
const A={}
async function load(){
 for(const k of ['home','base2','base3','base4','base5','base6','a','b','switch0','switch1','empty','full'])A[k]=await loadImage(__dirname+'/inventory/'+k+'.png')
}
function tab(c,x,y,w,active){
 const canvas=createCanvas(w,16)
 slice(canvas.getContext('2d'),A,active?'a':'b',0,0,w,16)
 c.drawImage(canvas,x*2,y*2,w*2,32)
}
function copy(c,key,x,y,w,h,dx=0,dy=0){
 c.drawImage(A[key],x,y,w,h,dx*2,dy*2,w*2,h*2)
}
module.exports={A,load,tab,copy}
