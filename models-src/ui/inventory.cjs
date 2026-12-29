// Inventory glyphs. Coordinates use the design canvas, five pixels above the vanilla chest.
const {createCanvas,loadImage,GlobalFonts}=require('@napi-rs/canvas')
const fs=require('fs'),path=require('path'),assert=require('assert/strict')
const root=path.resolve(__dirname,'../..'),pack=root+'/harbor-common/src/main/resources/harbor-pack'
const dest=pack+'/assets/harbor',out=dest+'/textures/font/inventory',input=__dirname+'/inventory/'
const A={},slice=require('./inventory/slice.cjs'),providers=[],sprites=[],files=new Set()
const canvas=(w,h)=>{const c=createCanvas(w,h).getContext('2d');c.imageSmoothingEnabled=false;return c}
const json=(name,data)=>{fs.writeFileSync(dest+'/'+name,JSON.stringify(data,null,2)+'\n');files.add(name)}
const save=(name,img)=>{fs.writeFileSync(out+'/'+name+'.png',img.toBuffer('image/png'));files.add('textures/font/inventory/'+name+'.png')}
let id=0xe000
function register(name,ctx,ys){
 const {width:w,height:h}=ctx.canvas
 const data=ctx.getImageData(0,0,w,h).data
 let end=0
 for(let j=0;j<w*h;j++)if(data[4*j+3])end=Math.max(end,j%w+1)
 assert(end>0)
 save(name,ctx.canvas)
 for(const y of ys){
  assert(id<0xf800)
  providers.push({type:'bitmap',file:'harbor:font/inventory/'+name+'.png',height:h,ascent:18-y,chars:[String.fromCharCode(id)]})
  sprites.push([name,y,id++,end+1].join(' '))
 }
}
const rows=[23,41,59,77,95,113]
async function main(){
 fs.mkdirSync(out,{recursive:true})
 fs.mkdirSync(dest+'/font/inventory',{recursive:true})
 for(const file of fs.readdirSync(input))if(file.endsWith('.png'))A[file.slice(0,-4)]=await loadImage(input+file)
 for(let r=1;r<=6;r++){
  const H=33+18*r,g=canvas(176,H)
  g.globalAlpha=.2;slice(g,A,'shadow',0,7,176,H-7);g.globalAlpha=1
  slice(g,A,'base',0,5,176,H-7);slice(g,A,'inner',3,20,170,H-27)
  g.globalAlpha=.2;slice(g,A,'hs',3,2,170,18);g.globalAlpha=1;slice(g,A,'head',3,0,170,18)
  register('frame'+r,g,[0])
 }
 const cell=canvas(16,16)
 cell.drawImage(await loadImage(dest+'/textures/font/chest_6.png'),8,18,16,16,0,0,16,16)
 const d=cell.getImageData(0,0,16,16)
 for(let i=0;i<d.data.length;i+=4)if(d.data[i]===232&&d.data[i+1]===207&&d.data[i+2]===166)d.data[i+3]=0
 cell.putImageData(d,0,0)
 register('slot',cell,rows)
 function tile(style,w,h,ys,shadow=true){
  const c=canvas(w,h+(shadow?2:0))
  if(shadow){c.globalAlpha=.2;slice(c,A,'shadow',0,2,w,h);c.globalAlpha=1}
  slice(c,A,style,0,0,w,h)
  register(style+w+'_'+h,c,ys)
 }
 for(const style of ['a','b','sm','card','d']){
  for(const w of [16,32,34,36,44,46,50,52,54,56,58,70,74,84,86,92,94,100,104,160])
   tile(style,w,16,w===160?[22,...rows]:rows)
 }
 for(const style of ['card','a']){
  for(const w of [32,34,44,50])tile(style,w,35,[40,52,59,68,86])
 }
 for(const w of [32,34,160])tile('card',w,34,[23,59])
 for(const w of [26,28])tile('d',w,26,[26])
 tile('a',30,15,[39],false);tile('sm',160,15,[96])
 for(const key of ['switch0','switch1','empty']){
  const a=A[key],c=canvas(a.width,a.height);c.drawImage(a,0,0)
  register(key,c,key==='empty'?[98]:[44])
 }
 for(let i=1;i<=116;i++){
  const c=canvas(i,10);c.drawImage(A.full,0,0);register('fill'+i,c,[98])
 }
 const icons={
  31:'quick_rod quick_quill quick_calendar quick_book clock_12 bone shard ore_5 compass_16',
  56:'quick_social quick_creeper quick_nautilus name_tag',
  44:'string red_dye iron_nugget salmon cod tropical_fish pufferfish',
  63:'ore_5 stone',72:'enchanted_book lead name_tag heart_of_the_sea lily_pad coral_fragment quick_pier salmon cod tropical_fish pufferfish quick_rod quick_scale quick_fish',
  90:'lead name_tag heart_of_the_sea quick_pier lily_pad coral_fragment'
 }
 const places={}
 for(const [y,names] of Object.entries(icons))for(const name of names.split(' '))(places[name]??=[]).push(Math.floor(+y))
 for(const [name,ys] of Object.entries(places)){
  const c=canvas(16,16);c.drawImage(A['i_'+name],0,0)
  register(name,c,ys)
 }
 const lines=[9,31,34,40,46,49,56,61,66,70,75,78,80,85,90,94,99,103,112,121]
 for(const y of lines){
  json('font/inventory/text_'+y+'.json',{providers:[{type:'ttf',file:'minecraft:pretendard.ttf',size:7,oversample:8,shift:[0,y-15.5]}]})
 }
 // Keep the advances in sync with models-src/font/inventory_metrics.py.
 const namesY=[28,46,64,82,100]
 function small(kind,y,size){
  json('font/inventory/'+kind+'_'+y+'.json',{providers:[{type:'ttf',file:'minecraft:pretendard_small.ttf',size,oversample:8,shift:[0,y-12-size/2]}]})
 }
 for(const y of new Set([...lines,...namesY,...namesY.map(y=>y+6)]))small('compact',y,6)
 for(const y of [...namesY,78]){
  small('name',y,5)
  small('short',y,4)
  small('narrow',y,3.5)
 }
 json('font/inventory.json',{providers})
 json('items/ui/inventory_label.json',{model:{type:'minecraft:empty'}})
 fs.writeFileSync(root+'/harbor-core/src/main/resources/harbor-inventory.txt',sprites.join('\n')+'\n')
 const index=pack+'/index.txt', [header,...list]=fs.readFileSync(index,'utf8').trim().split(/\r?\n/)
 const names=new Set(list.filter(s=>!s.includes('/font/inventory/')))
 for(const file of files)names.add('assets/harbor/'+file)
 fs.writeFileSync(index,header+'\n'+[...names].sort().join('\n')+'\n')
 console.log('Registered',sprites.length,'sprites')
}
main().catch(e=>{console.error(e);process.exitCode=1})
