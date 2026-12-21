const {createCanvas,loadImage,GlobalFonts}=require('@napi-rs/canvas'),fs=require('fs')
const dir=process.env.HARBOR_ASSETS+'/textures/font/'
GlobalFonts.registerFromPath(process.env.FACE,'Harbor')
const cream='#fff1c7',ink='#553220',tan='#f2d59d',gold='#f5ba4b',dark='#48271e',marine='#164c55'
let c
function rect(x,y,w,h,color){c.fillStyle=color;c.fillRect(x*2,y*2,w*2,h*2)}
function box(x,y,w,h,color,r=1){rect(x+r,y,w-r*2,h,color);rect(x,y+r,w,h-r*2,color)}
function tile(x,y,w,h,fill,edge='#98552a',top=cream,base='#bd7843'){
 box(x,y,w,h,edge,2);box(x+1,y+1,w-2,h-2,fill);rect(x+2,y+1,w-4,1,top);rect(x+2,y+h-2,w-4,1,base)}
function label(x,y,str,col=ink,size=7,align='center'){
 c.font=(size*2)+'px Harbor';c.textAlign=align;c.textBaseline='middle';c.fillStyle=col;c.fillText(str,x*2,y*2)}
function toggle(x,y,on){
 tile(x,y,13,8,on?'#39a47e':'#99745d',on?'#145b4e':'#73503a',on?'#90e1ae':'#be9b76',on?'#23755a':'#755341')
 box(x+(on?6:2),y+1,5,6,cream);rect(x+(on?7:3),y+6,3,1,'#f4bc64')}
function stud(x,y){box(x,y,4,4,dark);rect(x+1,y+1,2,2,gold);rect(x+1,y+1,1,1,cream)}
function diamond(x,y){rect(x-1,y-3,2,6,gold);rect(x-2,y-1,4,2,gold);rect(x-1,y-1,2,2,cream)}
let icons={}
function icon(n,x,y){c.drawImage(icons[n],x*2,y*2,32,32)}
function frame(title){
 tile(0,0,176,127,'#bf7238',dark,'#fec068','#824024')
 tile(3,3,170,121,tan,'#763c25','#fff1bb','#d3924f')
 tile(2,1,172,16,marine,dark,'#459082','#103840')
 for(let i of [5,167])stud(i,7)
 for(let i of [54,122])diamond(i,9)
 for(let i of [14,139]){rect(i,8,23,1,'#4c978a');rect(i+3,10,17,1,'#367670')}
 label(88,9,title,cream,8)
}
function tab(x,y,w,t,sel=false){
 tile(x,y,w,16,sel?'#17675f':'#8e4a2b',dark,sel?'#68c5a6':'#cb7d44',sel?'#13423e':'#68321b')
 label(x+w/2,y+8,t,sel?'#fff4b6':cream,7)}
function draw(type,preset=-1,active=false,intensity=2,scaleValue=0,bits=0){
 const cv=createCanvas(352,254);c=cv.getContext('2d');c.imageSmoothingEnabled=false
 if(type==='home'){
 frame('환경 설정')
 for(const [i,t,k,s] of [[0,'쉐이더','spyglass','화질 · 연출 · HUD'],[1,'소리','nautilus','전체 · 선박 · 신기록']]){
 let x=8+i*90
 tile(x,25,70,72,'#ffebbc')
 tile(x+20,30,30,26,marine,dark,'#479689','#0e3840')
 icon(k,x+27,35);label(x+35,64,t,ink,8);label(x+35,74,s,'#885637',6)
 tab(x+6,78,58,'열기',true)
 }
 label(88,112,'변경 사항은 자동으로 저장돼요','#875135',6.5)
 }else if(type==='shader'){
 frame('쉐이더 설정')
 const xs=[8,44,98,134]
 const names=['빛번짐','하늘','안개','물결','입자','빛줄기','굴절','흔들림','타격','날씨','낚시','보스','스토리','HUD']
 ;['높음','보통','낮음','끄기'].forEach((t,i)=>tab(xs[i],18,34,t,i===preset))
 rect(87,21,2,80,'#d59a59')
 for(let row=0;row<5;row++){box(84,22+18*row,8,8,'#aa6833',2);box(85,23+18*row,6,6,marine,1);diamond(88,26+18*row)}
 names.forEach((t,i)=>{let x=xs[i%4],y=36+18*Math.floor(i/4)
 tile(x,y,34,16,'#ffe8b7');label(x+10,y+8,t,ink,6);toggle(x+19,y+4,active)})
 tab(98,90,34,'강도  '+intensity);tab(134,90,34,'배율  '+(scaleValue||'자동'))
 tab(8,108,52,'환경 설정');tab(62,108,52,'낚시 설정');tab(116,108,52,'소리 설정',true)
 }else{
 frame('소리 설정')
 for(const [i,t,sub,k] of [[0,'전체 소리','서버에서 들리는 모든 소리','nautilus'],[1,'선박 소리','엔진 · 출항 · 충돌 · 수리','boat'],[2,'낚시 신기록','개인 기록 · 서버 최대어 · 낚시 1위','fish']]){
 const on=!(bits & (1<<i));const y=i===1?38:74
 if(!i){tile(8,18,160,17,'#205b60',dark,'#49958a','#144140');icon(k,15,18);label(39,27,t,cream,7.5,'left');label(138,27,on?'켜짐':'꺼짐','#baffda',6.5);toggle(149,22,on);continue}
 tile(8,y,160,31,i?'#ffebbf':'#205b60',i?'#ae6738':dark,i?cream:'#49958a',i?'#dca15b':'#144140')
 tile(12,y+5,22,21,i?tan:marine,i?'#c2834f':'#163943',i?cream:'#47877d',i?'#da9a53':'#133f3d')
 icon(k,15,y+7);label(39,y+11,t,i?ink:cream,7.5,'left');label(39,y+20,sub,i?'#875134':'#a6e3cf',6,'left')
 label(138,y+15,on?'켜짐':'꺼짐',i?on?'#10745b':'#975439':'#baffda',6.5);toggle(149,y+11,on)
 }
 tab(8,108,52,'환경 설정');tab(62,108,52,'모두 켜기');tab(116,108,52,'쉐이더 설정',true)
 }
 return cv
}
;(async()=>{
 for(const k of ['spyglass','nautilus','fish','boat'])icons[k]=await loadImage(dir+'quick_'+k+'.png')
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
   providers.push({type:'bitmap',file:'harbor:font/settings/'+name+'.png',height:h,ascent:13-y,chars:[glyph(id)]})
 }
 const panel=(cv,name,id)=>{for(let i=0;i<2;i++)put(cv,name+i,id+i,88*i,0,88,127)}
 panel(draw('home'),'home',0xe100)
 panel(draw('shader'),'shader',0xe102)
 for(let i=0;i<8;i++)panel(draw('sound',-1,false,2,0,i),'audio_'+i+'_',0xe104+2*i)
 // Only draw active buttons above the neutral plate.
 for(let i=0;i<18;i++)put(draw('shader',i,true),'button_'+i,0xe120+i,[8,44,98,134][i%4],18+18*Math.floor(i/4),34,16)
 for(let i=0;i<3;i++)put(draw('shader',-1,false,i),'intensity_'+i,0xe140+i,98,90,34,16)
 for(let i=0;i<9;i++)put(draw('shader',-1,false,2,i),'scale_'+i,0xe150+i,134,90,34,16)
 for(const [i,n] of [-8,-1,-177,8,44,98,134,-43,-79,-133,-169].entries()) advances[glyph(0xe000+i)]=n
 fs.writeFileSync(root+'/font/settings.json',JSON.stringify({providers},null,2)+'\n')
 const index=root+'/../../index.txt', [header,...files]=fs.readFileSync(index,'utf8').trim().split('\n')
 fs.writeFileSync(index,header+'\n'+[...new Set([...files,'assets/harbor/font/settings.json',...fs.readdirSync(folder).map(f=>'assets/harbor/textures/font/settings/'+f)])].sort().join('\n')+'\n')
})()
