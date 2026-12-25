const {createCanvas,loadImage,GlobalFonts}=require('@napi-rs/canvas'),fs=require('fs')
const dir=process.env.HARBOR_ASSETS+'/textures/font/'
GlobalFonts.registerFromPath(process.env.FACE,'Harbor')
const cream='#fff1c7',ink='#553220',tan='#f2d59d',gold='#f5ba4b',dark='#48271e',marine='#164c55'
let c,coin,ship,fish
const plate=require('./plate.cjs')
function label(x,y,str,col=ink,size=7,align='center'){
 c.font=(size*2)+'px Harbor';c.textAlign=align;c.textBaseline='middle';c.fillStyle=col;c.fillText(str,x*2,y*2)}
function tab(x,y,t,sel=false){
 plate.tab(c,x,y,34,sel);label(x+17,y+8,t,cream,7)}
function draw(type,preset=-1,active=false,intensity=2,scaleValue=0,bits=0){
 const cv=createCanvas(352,282);c=cv.getContext('2d');c.imageSmoothingEnabled=false
 if(type==='home'){c.drawImage(plate.A.home,0,0);return cv}
 const shader=type==='shader'
 plate.copy(c,shader?'base2':'base3',0,0,176,141)
 label(88,9,shader?'쉐이더 설정':'소리 설정',cream,8)
 if(shader){
 const xs=[8,44,98,134]
 const names=['빛번짐','하늘','안개','물결','입자','빛줄기','굴절','흔들림','타격','날씨','낚시','보스','스토리','HUD']
 ;['높음','보통','낮음','끄기'].forEach((t,i)=>tab(xs[i],23,t,i===preset))
 names.forEach((t,i)=>{const x=xs[i%4],y=41+18*Math.floor(i/4)
 c.fillStyle='#ffebbc';c.fillRect((x+18)*2,(y+2)*2,28,22);label(x+10,y+8,t,ink,6);plate.copy(c,'switch'+Number(active),0,0,13,10,x+19,y+3)})
 label(115,103,'강도  '+intensity,cream,7);label(151,103,'배율 '+(scaleValue||'자동'),cream,7)
 }else{

 plate.copy(c,'base3',8,23,160,4,8,23)
 for(let y=27;y<53;y++)plate.copy(c,'base3',8,27,160,1,8,y)
 plate.copy(c,'base3',8,39,160,6,8,53)
 c.fillStyle=marine;c.fillRect(24,52,304,58)
 plate.copy(c,'base3',16,25,16,16,16,32)
 label(39,40,'전체 소리',cream,7.5,'left')
 for(const [y,t,icon] of [[59,'선박 소리',ship],[77,'낚시 신기록',fish],[95,'NPC 등장 효과음',coin]]){
 plate.copy(c,'base3',8,79,160,3,8,y)
 for(let j=3;j<13;j++)plate.copy(c,'base3',8,90,160,1,8,y+j)
 plate.copy(c,'base3',8,106,160,5,8,y+13)
 c.fillStyle='#ffebbc';c.fillRect(22,(y+1)*2,306,24)
 c.drawImage(icon,32,(y-(icon===coin?1:0))*2,32,32)
 label(39,y+7.5,t,ink,7.5,'left')
 }
 ;[40,66,84,102].forEach((y,i)=>{
 const on=!(bits & (1<<i))
 label(137,y,on?'켜짐':'꺼짐',i?(on?marine:'#874929'):'#a6e3cf',6.5)
 c.fillStyle=i?'#ffebbc':'#164c55';c.fillRect(296,(y-6)*2,30,24);plate.copy(c,'switch'+Number(on),0,0,13,10,149,y-5)
 })
 }
 ;['환경 설정',shader?'낚시 설정':'모두 켜기',shader?'소리 설정':'쉐이더 설정'].forEach((t,i)=>label(34+i*54,121,t,cream))
 return cv
}
;(async()=>{
 await plate.load()
 fish=await loadImage(__dirname+"/inventory/i_quick_fish.png")
 ship=createCanvas(16,16);ship.getContext("2d").drawImage(plate.A.base3,15,55,16,11,0,2,16,11);const sc=ship.getContext('2d');for(let y=0;y<16;y++)for(let x=0;x<16;x++)if(sc.getImageData(x,y,1,1).data[0]===242)sc.clearRect(x,y,1,1)
 coin=await loadImage(__dirname+'/inventory/i_gold_ingot.png')
 // A chest title begins at (8,6) with a 7 px baseline. Each bitmap advances width + 1.
 const root=process.env.HARBOR_ASSETS,advances={},providers=[{type:'space',advances}]
 const glyph=String.fromCharCode
 const folder=dir+'settings/'
 fs.mkdirSync(folder,{recursive:true})
 function put(cv,name,id,x,y,w,h){
   const tile=createCanvas(w*2,h*2),ctx=tile.getContext('2d')
   ctx.drawImage(cv,-2*x,-2*y)
   const edge=ctx.getImageData(w*2-1,0,1,h*2).data
   if(!edge.some((v,i)=>i%4===3 && v))throw Error(name)
   fs.writeFileSync(folder+name+'.png',tile.toBuffer('image/png'))
   providers.push({type:'bitmap',file:'harbor:font/settings/'+name+'.png',height:h,ascent:18-y,chars:[glyph(id)]})
 }
 const panel=(cv,name,id)=>{for(let i=0;i<2;i++)put(cv,name+i,id+i,88*i,3,88,127)}
 panel(draw('home'),'home',0xe100)
 panel(draw('shader'),'shader',0xe102)
 for(let i=0;i<16;i++)panel(draw('sound',-1,false,2,0,i),'audio_'+i+'_',i<8?0xe104+2*i:0xe160+2*(i-8))
 // Only draw active buttons above the neutral plate.
 for(let i=0;i<18;i++)put(draw('shader',i,true),'button_'+i,0xe120+i,[8,44,98,134][i%4],23+18*Math.floor(i/4),34,16)
 for(let i=0;i<3;i++)put(draw('shader',-1,false,i),'intensity_'+i,0xe140+i,98,95,34,16)
 for(let i=0;i<9;i++)put(draw('shader',-1,false,2,i),'scale_'+i,0xe150+i,134,95,34,16)
 for(const [i,n] of [-8,-1,-177,8,44,98,134,-43,-79,-133,-169].entries()) advances[glyph(0xe000+i)]=n
 fs.writeFileSync(root+'/font/settings.json',JSON.stringify({providers},null,2)+'\n')
 const index=root+'/../../index.txt', [header,...files]=fs.readFileSync(index,'utf8').trim().split(/\r?\n/)
 fs.writeFileSync(index,header+'\n'+[...new Set([...files,'assets/harbor/font/settings.json',...fs.readdirSync(folder).map(f=>'assets/harbor/textures/font/settings/'+f)])].sort().join('\n')+'\n')
})()
