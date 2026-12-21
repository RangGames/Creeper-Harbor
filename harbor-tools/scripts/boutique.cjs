// Run from the repository root with the bold Korean font path as argument.
const fs=require('fs'),{createCanvas,GlobalFonts,loadImage}=require('../../build/forge-tools/node_modules/@napi-rs/canvas')
GlobalFonts.registerFromPath(process.argv[2],'Ko')
const cv=createCanvas(1280,2304),g=cv.getContext('2d')
const box=(x,y,w,h,c)=>{g.fillStyle=c;g.fillRect(x,y,w,h)}
const text=(s,x,y,z,c,a='center')=>{g.font=z+'px Ko';g.textAlign=a;g.textBaseline='middle';g.fillStyle=c;g.fillText(s,x,y-2)}
const dark='#371810',ink='#542919',cream='#ffefd0',gold='#f2bf6c',green='#116761'
function tile(x,y,w,h,c,r=6){
g.fillStyle=c; g.beginPath();g.moveTo(x+r,y);for(let [u,v] of [[x+w-r,y],[x+w,y+r],[x+w,y+h-r],[x+w-r,y+h],[x+r,y+h],[x,y+h-r],[x,y+r]])g.lineTo(u,v);g.closePath();g.fill()}
function board(x,y,w,h){
tile(x,y+7,w,h,'#210e0bc9',12)
for(let [i,c] of [[0,'#281108'],[3,'#c78343'],[5,'#713318'],[10,'#401d10'],[12,'#e1a757'],[14,'#492317']])tile(x+i,y+i,w-i*2,h-i*2,c,10)
for(let i=19;i<h-16;i+=5)box(x+16,y+i,w-32,1,'#ffe1a508')
for(let a of [x+22,x+w-22])for(let b of [y+22,y+h-22])tile(a-3,b-3,6,6,gold,2)}
function btn(x,y,w,h,t,on=false){
tile(x,y+4,w,h,'#291108')
tile(x,y,w,h,on?'#70c8ad':'#ffe4af')
tile(x+2,y+3,w-4,h-6,on?green:'#f7d59f')
box(x+6,y+h-4,w-12,4,on?'#094843':'#d79b5d')
text(t,x+w/2,y+h/2,22,on?cream:ink)}
;(async()=>{
const root='harbor-common/src/main/resources/harbor-pack/assets/harbor'
let path=root+'/textures/effect/boutique'
let spr=await loadImage(path+'_sprites.png')
const icon=(i,x,y,w,h=w)=>{let n=spr.width/4; g.drawImage(spr,i%4*n+2,Math.floor(i/4)*n+2,n-4,n-4,x-w/2,y-h/2,w,h)}
g.save()
g.translate(-400,-144)
g.imageSmoothingEnabled=false
board(413,162,454,396)
for(let i=0;i<13;i++){
let x=419+i*34
tile(x,150+6,34,43,'#291408',5)
tile(x,150,34,42,i%2?'#cfa66d':'#135752',5)
box(x,151,34,27,i%2?'#ffebc0':'#32867a')
box(x+1,153,32,3,'#ffffff33')}
icon(13,640,230,78,68)
box(515,230,74,2,'#cc8c49');box(691,230,74,2,'#cc8c49')
text('크리퍼 부띠끄',640,290,42,cream)
btn(470,340,340,60,'새 방 만들기',true)
btn(470,416,340,54,'방 찾기')
text('환경 설정',573,508,17,'#f4d8ac');box(640,498,1,18,'#aa714a');text('닫기',704,508,17,'#f4d8ac')
g.restore()
const guide=['','2단계   빈 바닥을 클릭해 진열대를 놓으세요','3단계   각 진열대를 클릭해 판매할 빵을 고르세요','4단계   아래 오븐을 열고 등록한 빵을 구우세요','굽는 중    재고가 차면 다음 빵을 선택하세요','준비 완료    다른 매장을 기다리고 있어요','곧 문을 엽니다    판매는 자동으로 진행돼요','','철거할 가구를 클릭하세요','자금이 부족해요    직원 메뉴에서 대출을 확인하세요','입구에서 진열대까지 통로를 남겨 주세요','재고가 있어요    먼저 판매하거나 폐기하세요','재고가 찼어요    하단에서 준비를 누르세요',...['벽','화분','책장','트리','가로등','연꽃','의자','신문 가판대'].map(n=>n+' 배치    빈 바닥을 클릭하세요')]
guide.forEach((v,i)=>text(v,384,432+i*50+25,29,cream))
// Keep the district illustration and toolbar in the same sampler as the menu.
function harborMap(){
const cream='#fff0d1',gold='#ffc565',deep='#321711',br='#592d1e',sea='#11625f',hits=[]

let seed=120
function rng(n){seed=(seed*16807)%2147483647;return Math.floor(n*seed/2147483647)}
function box(x,y,w,h,c){g.fillStyle=c;g.fillRect(x,y,w,h)}
function tile(x,y,w,h,c,r=5){box(x+r,y,w-r*2,h,c);box(x,y+r,w,h-2*r,c);box(x+2,y+2,w-4,h-4,c)}
function txt(s,x,y,z=20,c=cream,align='center'){g.fillStyle=c;g.font='bold '+z+'px Ko,"Malgun Gothic",sans-serif';g.textAlign=align;g.textBaseline='middle';g.fillText(s,x,y-1)}
function panel(x,y,w,h,c=br){tile(x,y+4,w,h,deep);tile(x,y,w,h,deep);tile(x+2,y+2,w-4,h-4,'#d5974f');tile(x+4,y+4,w-8,h-8,c)}
const zones=['등대 부두','중앙 시장','꽃길 공원'],stats=['선원과 직장인이 많아요','다양한 손님이 고르게 와요','어린이 동반 손님이 많아요'],goods=['바게트','식빵 · 도넛','꽈배기'],colors=['#177c91','#b74728','#487932'],roof=[['#185374','#28849c','#49bbbe','#82e3cd'],['#873326','#bf4828','#e67940','#ffa35d'],['#305638','#55813a','#83ae3c','#bedb57']]

function pixel(x,y,w,h,c){box(x*2,y*2,w*2,h*2,c)}
function tree(x,y){
 const r=(a,b,w,h,c)=>pixel(x+a,y+b,w,h,c)
 r(-9,0,19,3,'#55342552');r(-2,-8,5,9,'#592f1d');r(-1,-5,2,5,'#a96532')
 for(let [a,b,k,c] of [[0,-13,11,'#24402a'],[0,-15,10,'#42692d'],[-1,-18,8,'#749334'],[-2,-21,5,'#aad248']]){
 r(a-k,b-k+4,k*2,k*2-8,c);r(a-k+3,b-k+1,k*2-6,k*2-2,c);r(a-k+1,b-k+2,k*2-2,k*2-4,c)}
 for(let j=0;j<16;j++)r(rng(15)-8,-rng(13)-10,2,1,['#b2d350','#67872c','#ecad3a'][rng(3)])
}
function wave(){
 for(let i=0;i<280;i++){const x=rng(640),y=rng(279)+29;pixel(x,y,rng(15)+2,1,['#3ac5c7','#0c899e','#0b8097','#73dace'][rng(4)])}
}
function boat(x,y){
 const r=(a,b,w,h,c)=>pixel(x+a,y+b,w,h,c)
 r(-19,1,38,2,'#70dce0');r(-11,3,26,1,'#dbffe7');r(-16,-4,32,4,deep);r(-13,-1,26,3,deep);r(-14,-3,28,2,'#da883e');r(-11,-1,23,2,'#aa552a');r(-1,-32,2,30,br)
 for(let i=0;i<19;i++){let k=Math.floor(i*.68)+1;r(-k-1,i-25,k,1,'#ffe5ae');r(1,i-25,k,1,i%7<2?'#ef8254':'#fff9d5')}
 r(0,-32,9,3,'#dd4e2a');r(0,-29,5,1,'#dd4e2a')
}
function coast(){
 box(0,0,1280,720,'#159eb0');wave()
 for(let i=0;i<640;i+=4){
 let k=Math.round(Math.sin(i/26)*4+Math.sin(i/11)*2)
 pixel(i,48+k,4,230,'#9eeacb');pixel(i,50+k,4,227,'#fff6ce');pixel(i,52+k,4,223,'#eabc78')
 pixel(i,55+k,4,216,'#b88048');pixel(i,56+k,4,213,'#829e37')
 }
 for(let z=0;z<3;z++){
 let u=22+z*202
 pixel(u,66,192,198,'#4b682e');pixel(u,66,192,195,['#91ad6a','#c78652','#7ea64a'][z])
 pixel(u+2,68,188,191,['#b9c78a','#e5b672','#9fc55c'][z])
 for(let i=0;i<480;i++)pixel(u+3+rng(183),70+rng(186),2+rng(2),1,['#f5e7a466','#5841252b'][rng(2)])
 for(let y of [76,157,239]){
 pixel(u+4,y,184,12,'#b97641');pixel(u+4,y,184,11,'#f2ce91')
 for(let j=0;j<35;j++)pixel(u+5+rng(174),y+rng(10),5,1,'#dfae71')
 }
 pixel(u+90,76,12,172,'#f2ce91')
 for(let i=0;i<36;i++)pixel(u+91+rng(9),80+rng(164),2,2,'#dfa96d')
 for(let x of [u+8,u+181])for(let y of [85,131,170,214,252])tree(x,y)
 for(let i=0;i<10;i++){
 const x=u+16+rng(160),y=249+rng(9)
 pixel(x,y,5,3,'#518238');pixel(x+1,y-1,2,2,i%2?'#fff6db':'#ec6762')
 }
 }
 for(let x of [219,421]){
 pixel(x-4,41,12,240,'#6f402c');pixel(x-3,41,10,239,'#a45b32')
 for(let i=0;i<48;i++)pixel(x-3,41+i*5,10,4,i%2?'#e39655':'#d58649')
 for(let i=0;i<13;i++)for(let off of [-5,6]){pixel(x+off,42+i*19,4,5,'#56321d');pixel(x+off,42+i*19,4,2,'#e1af63')}
 }
 for(let i=0;i<6;i++)tree(6+i*2,90+i*35)
 boat(62,286);boat(561,284);boat(378,57)
 for(let j=0;j<6;j++){let x=25+j*111;pixel(x,46,3,1,cream);pixel(x+3,47,2,1,cream);pixel(x+5,46,3,1,cream)}
}
function house(x,y,z,taken){
 const r=(a,b,w,h,c)=>pixel(x+a,y+b,w,h,c),pal=roof[z]
 r(-28,0,58,4,'#49212044')
 r(-24,-28,48,31,'#47221a');r(-22,-25,44,26,'#c78949');r(-20,-23,40,23,'#ffe6a0')
 r(10,-42,8,17,deep);r(11,-41,6,14,'#bc6240');r(9,-43,10,3,'#814329')
 for(let j=0;j<5;j++){
 const w=20+2*j
 r(-w,-42+4*j,2*w,6,deep);r(-w+1,-41+4*j,2*w-2,4,pal[0]);r(-w+1,-41+4*j,2*w-2,3,pal[1]);r(-w+2,-41+4*j,2*w-4,1,pal[2])
 for(let a=0;a<2*w-5;a+=6)r(-w+a+3,-41+4*j,1,2,pal[0])
 }
 r(-20,-43,40,2,pal[3]);r(-6,-16,12,18,deep);r(-4,-14,8,14,'#954624');r(-3,-13,6,6,'#512724');r(2,-5,1,2,gold)
 for(let a of [-19,9]){r(a,-17,11,13,br);r(a+1,-15,9,9,taken?'#ffcf4d':'#60afaf');r(a+2,-14,6,2,'#fff6cd');r(a+5,-16,1,11,br);r(a,-4,11,2,'#a1522b')}
 for(let j=0;j<9;j++){let a=-22+j*5;r(a,-22,5,7,j%2?'#e7b46e':pal[0]);r(a,-22,5,5,j%2?cream:pal[2]);r(a+1,-17,3,1,j%2?cream:pal[1])}
 if(taken){r(18,-50,1,20,br);r(19,-50,10,6,'#f5bd42');r(19,-49,9,3,cream)}
}

g.save()
g.beginPath();g.rect(0,1536,1280,520);g.clip()
g.translate(0,1472)
coast()
for(let z=0;z<3;z++){
 const cx=236+z*404
 panel(cx-116,89,232,61,colors[z]);txt(zones[z],cx,119,31)
 for(let i=0;i<4;i++)house((cx-84+(i%2)*168)/2,126+Math.floor(i/2)*82,z,false)
}
g.restore()
for(let [i,word] of ['매장','결산','순위','설정'].entries()){
 icon([4,12,8,7][i],320*i+92,2110,63)
 txt(word,320*i+199,2110,34)
}
for(let [i,word] of zones.entries())txt(word,120+240*i,2200,32)
txt('번점',805,2200,32)
txt('+',950,2200,34)
for(let [i,word] of ['부지 변경','진열대','오븐','준비'].entries()){
 icon([12,4,13,14][i],320*i+(i===0?54:88),2260,60)
 txt(word,320*i+(i===0?187:202),2260,34)
}
txt('취소',1130,2200,32)
}
harborMap()
fs.writeFileSync(path+'_menu.png' ,cv.toBuffer('image/png'))
const source='harbor-mahjong/src/main/java/wiki/creeper/harbor/mahjong/'
let chars=[...new Set(['BakeryGame','BoutiqueMenus','BoutiqueCustomers'].map(f=>fs.readFileSync(source+f+'.java','utf8')).join('').match(/[가-힣·]/g))].sort()
for(let i=33;i<127;i++)chars.push(String.fromCharCode(i))
let rows=Math.ceil(chars.length/32),font=createCanvas(32*28,36*rows),c=font.getContext('2d')
const {PNG}=require('../../build/forge-tools/node_modules/pngjs')
const sheet=new PNG({width:64*9,height:9*7})
const gaps=[]
for(let i=0;i<63;i++){
 if(i%9===0)gaps.push('')
 gaps[gaps.length-1]+=String.fromCharCode(0xe101+i)
 sheet.data[4*((i%9)*64+i+Math.floor(i/9)*9*sheet.width)+3]=1
}
fs.writeFileSync(root+'/textures/font/boutique_space.png',PNG.sync.write(sheet))
const letters=[]
chars.forEach((v,i)=>{
 if(i%32===0)letters.push('')
 letters[letters.length-1]+=v
 let x=i%32*28,y=Math.floor(i/32)*36,w=v.charCodeAt(0)<128?12:24
 c.save();c.beginPath();c.rect(x,y,w,36);c.clip()
 c.font=(w===12?22:25)+'px Ko';c.textBaseline='middle';c.textAlign='center';c.fillStyle='white'
 c.fillText(v,x+w/2,y+16,w);c.restore()
})
letters[rows-1]=letters[rows-1].padEnd(32,'\0')
const png=PNG.sync.read(font.toBuffer('image/png'))
chars.forEach((v,i)=>{let w=v.charCodeAt(0)<128?12:24; png.data[4*(i%32*28+w-1+Math.floor(i/32)*36*png.width)+3]=1})
fs.writeFileSync(root+'/textures/font/boutique_type.png',PNG.sync.write(png))
const bitmap=(id,chars)=>({type:'bitmap',file:'harbor:font/boutique_'+id+'.png',height:9,ascent:7,chars})
fs.writeFileSync(root+'/font/boutique_menu.json',JSON.stringify({providers:[bitmap('type',letters),bitmap('space',gaps),{type:'space',advances:{' ':3,'\ue100':1}}]},null,2)+'\n')
fs.writeFileSync(root+'/font/boutique_centered.json',JSON.stringify({providers:[{...bitmap('type',letters),ascent:2},bitmap('space',gaps),{type:'space',advances:{' ':3,'\ue100':1}}]},null,2)+'\n')
})()
