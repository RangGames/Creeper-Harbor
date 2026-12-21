// Run from the repository root with the bold Korean font path as argument.
const fs=require('fs'),{createCanvas,GlobalFonts,loadImage}=require('../../build/forge-tools/node_modules/@napi-rs/canvas')
GlobalFonts.registerFromPath(process.argv[2],'Ko')
const cv=createCanvas(768,1536),g=cv.getContext('2d')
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
const guide=['','2단계   빈 바닥을 클릭해 진열대를 놓으세요','3단계   각 진열대를 클릭해 판매할 빵을 고르세요','4단계   아래 오븐을 열고 등록한 빵을 구우세요','굽는 중    재고가 차면 다음 빵을 선택하세요','준비 완료    다른 매장을 기다리고 있어요','곧 문을 엽니다    판매는 자동으로 진행돼요','영업 중    손님이 직접 빵을 구입합니다','철거할 가구를 클릭하세요','자금이 부족해요    직원 메뉴에서 대출을 확인하세요','입구에서 진열대까지 통로를 남겨 주세요','재고가 있어요    먼저 판매하거나 폐기하세요','재고가 찼어요    하단에서 준비를 누르세요',...['벽','화분','책장','트리','가로등','연꽃','의자','신문 가판대'].map(n=>n+' 배치    빈 바닥을 클릭하세요')]
guide.forEach((v,i)=>text(v,384,432+i*50+25,29,cream))
fs.writeFileSync(path+'_menu.png',cv.toBuffer('image/png'))
const source='harbor-mahjong/src/main/java/wiki/creeper/harbor/mahjong/'
let chars=[...new Set(['BakeryGame','BoutiqueMenus'].map(f=>fs.readFileSync(source+f+'.java','utf8')).join('').match(/[가-힣·]/g))].sort()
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
