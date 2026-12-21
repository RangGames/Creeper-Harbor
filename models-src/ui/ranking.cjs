const {createCanvas,loadImage,GlobalFonts}=require('@napi-rs/canvas'),fs=require('fs'),assert=require('assert')
const base=process.argv[2]+'/assets/minecraft/'
GlobalFonts.registerFromPath(base+'font/pretendard.ttf','H')
const S=2,W=197,H=255,navy='#0c172c',ink='#081224',sky='#83eced',gold='#ffda7d',pale='#fff1bc',metal='#b4773e',white='#ebf6ff'
let c,g,txt,items,chest
function r(x,y,w,h,k){g.fillStyle=k;g.fillRect(x,y,w,h)}
function b(x,y,w,h,k,d=2){for(let i=0;i<h;i++){let q=Math.max(0,d-Math.min(i,h-i-1));r(x+q,y+i,w-q*2,1,k)}}
function frame(x,y,w,h,edge,inside){b(x,y,w,h,ink,3);b(x+1,y+1,w-2,h-2,edge);b(x+2,y+2,w-4,h-4,inside,1)}
function label(t,x,y,size=7,k=white){txt.push([t,x,y,size,k])}
function star(x,y,k=gold){r(x-1,y,3,1,k);r(x,y-2,1,5,k);r(x,y,1,1,pale)}
function leaves(x,y,s,k){for(let j=0;j<6;j++){let a=x+s*[0,3,5,6,6,5][j],h=y-j*2;r(a,h,2,2,k);r(a+2*s,h-1,2,1,k);r(a-s,h-2,1,2,pale)}}
function trophy(x,y){let p={a:metal,g:gold,w:pale,d:'#784128',t:sky};['..ggggggggg..','ggawgggggaaag','g.awgggggaa.g','g.awgggggaa.g','.gaaggggaagg.','..gawggaag...','....aggaa....','.....aga.....','.....aga.....','....ggggg....','...aaaaaaa...','..ggggggggg..'].forEach((l,j)=>[...l].forEach((v,i)=>{if(p[v])r(x+i,y+j,1,1,p[v])}))}
function top(title){
frame(7,5,180,245,metal,navy);b(10,8,174,148,'#172e4a');b(11,9,172,33,'#11213f')
for(let i=0;i<23;i++)r(14+i*7,12+((i*17)%21),1,1,'#597690')
for(let [x,y] of [[36,15],[25,24],[151,17],[167,11],[132,30]])star(x,y)
for(let i=0;i<4;i++){r(11,32+i*2,172,2,['#214965','#1e6179','#19506a','#14344c'][i]);for(let j=0;j<12;j++)r(12+(j*43+i*17)%164,32+i*2,3+j%5,1,i===1?'#55acc1':'#32728a')}
for(let x of [7,177]){for(let y of [5,240]){frame(x,y,10,10,gold,'#9c5b30');b(x+3,y+3,4,4,pale,1);r(x+4,y+4,2,2,metal)}}
r(18,6,158,1,gold);r(12,40,170,1,metal);r(13,41,168,1,gold)
for(let s of [-1,1])leaves(97+s*42,31,s,gold)
trophy(62,17);label(title,106,23,8.4,pale)
for(let i=0;i<3;i++){r(19+i,22-i*2,6-2*i,2,'#eb7254');r(20,24+i*3,4,3,i===1?'#de6855':'#e2d6ad')}
r(19,22,6,1,ink);r(20,23,4,3,gold);r(21,23,2,2,'#fffef1');r(18,26,8,1,ink);b(15,32,15,3,'#0b223e',1)
r(167,18,1,14,metal);for(let i=0;i<10;i++){r(166-i,21+i,i+1,1,'#efd49d');r(169,22+i,Math.ceil(i*.65),1,'#b45b40')}b(156,32,22,4,'#102238');r(166,18,6,2,'#ff8060')
for(let side of [9,183]){r(side,43,1,197,'#865538');for(let y=48;y<235;y+=18)r(side,y,1,5,gold)}
r(12,161,170,1,metal);r(13,162,168,1,gold);b(77,157,40,10,navy);label('소지품',97,161.5,6.5,gold)
for(let y of [169,187,205,227])for(let x=17;x<=161;x+=18)g.drawImage(chest,8,18,16,16,x,y,16,16)
r(18,247,158,1,gold)
}
function btn(x,y,w,t,on=false){frame(x-w/2,y-8,w,16,on?gold:'#41658a',on?'#175366':'#213956');r(x-w/2+3,y-6,w-6,1,on?'#348c93':'#335070');label(t,x,y,7,on?pale:white)}
function main(all){
top('크리퍼랜드 랭킹')
let labels=['캐릭터 레벨','도감 완성률','수족관 기여도','누적 획득 골드','부두 좋아요','부두 방문자','인기도','쓰레기 포획']
for(let i=0;i<8;i++){
let x=43+i%4*36,y=56+Math.floor(i/4)*36
let e=['#d2a958','#53afb8','#598bcb','#e9ab4c','#d3767a','#5eaab1','#af82d4','#899bb5'][i]
frame(x-17,y-11,35,34,e,'#203b58');b(x-15,y+10,31,11,'#12233c',1)
b(x-10,y-9,21,18,'#172e48',4);g.drawImage(items[i],0,0,items[i].width,items[i].width,x-8,y-8,16,16)
label(labels[i],x+.5,y+15.5,i===3?4.9:5.3,white)
}
for(let x of [18,176]){star(x,79);r(x,58,1,16,'#365777');r(x,85,1,16,'#365777')}
label('기록 기간',97,125,6.5,'#a2c4dd')
btn(61,146,52,'시즌 랭킹',!all);btn(133,146,52,'역대 랭킹',all)
}
function detail(title,all){
top(title)
for(let i of [1,0,2]){
let x=[97,61,133][i],e=[gold,'#c2deed','#f79563'][i],y=i?46:43
frame(x-15,y,31,77-y,e,i?'#233f59':'#584127');
b(x-12,65,25,10,e,1);label((i+1)+'위',x,70,6.7,navy)
}
for(let s of [-1,1]){leaves(97+s*55,69,s,metal);star(97+s*63,51)}
for(let i=0;i<10;i++){
let x=61+i%5*18,y=92+Math.floor(i/5)*18
frame(x-9,y-9,18,18,'#40617b','#142941');

}
label(all?'역대':'시즌',29,93,6,sky)
r(18,122,158,1,'#48607a');
btn(25,146,18,'◀',true);btn(61,146,40,'내 순위',true);btn(133,146,40,'목록');btn(169,146,18,'▶',true)
}
// Run from the repository root with the server pack folder and extracted chest_6.png as arguments.
const root='harbor-common/src/main/resources/harbor-pack/',out=root+'assets/harbor/textures/font/ranking/'
fs.mkdirSync(out,{recursive:true})
const providers=[],advances={}
providers.push({type:'space',advances})
const glyph=n=>String.fromCharCode(n)
for(let i=-300;i<=300;i++)advances[glyph(0xe800+i)]=i
function bitmap(img,name,code,height,y){
 const a=img.getContext('2d')
 // Preserve the exact glyph advance even when the frame margin is transparent.
 a.fillStyle='rgba(255,255,255,0.03)';a.fillRect(img.width-1,0,1,1)
 fs.writeFileSync(out+name+'.png',img.toBuffer('image/png'))
 providers.push({type:'bitmap',file:'harbor:font/ranking/'+name+'.png',height,ascent:43-y,chars:[glyph(code)]})
}
function draw(fn){
 c=createCanvas(W,H);g=c.getContext('2d');g.imageSmoothingEnabled=false;txt=[];fn()
 const big=createCanvas(W*S,H*S),q=big.getContext('2d');q.imageSmoothingEnabled=false;q.drawImage(c,0,0,W*S,H*S)
 for(let [t,x,y,z,k] of txt){q.font=z*S+'px H';q.textAlign='center';q.textBaseline='middle';q.fillStyle=k;q.fillText(t,x*S,y*S)}
 return big
}
function tile(src,id,x,y,w,h){
 const a=createCanvas(w*S,h*S)
 a.getContext('2d').drawImage(src,x*S,y*S,w*S,h*S,0,0,w*S,h*S)
 bitmap(a,'part_'+id,0xe000+id,h,y)
}
function pair(src,id,y,h){tile(src,id,0,y,98,h);tile(src,id+1,98,y,99,h)}
;(async()=>{
chest=await loadImage(process.argv[3])
items=await Promise.all(['nether_star','knowledge_book','tropical_fish_bucket','gold_ingot','heart_of_the_sea','oak_boat','golden_helmet','bone'].map(x=>loadImage(base+'textures/item/'+x+'.png')))
items[4]=await loadImage(base+'textures/gui/sprites/hud/heart/full.png')
let names=['캐릭터 레벨','도감 완성률','수족관 기여도','누적 획득 골드','부두 좋아요','부두 방문자','인기도','쓰레기 포획']
for(let i=0;i<2;i++){
 const m=draw(()=>main(i));pair(m,i*4,0,127);pair(m,i*4+2,127,128)
 const d=draw(()=>detail(names[0],i));pair(d,8+i*4,43,84);pair(d,10+i*4,127,128)
}
names.forEach((n,i)=>pair(draw(()=>detail(n,false)),16+i*2,0,43))
for(let row=0;row<2;row++){
 const text='0123456789.,·/GLv%내순위까지동점기록없음아직이습니다개명종하트경험치'
 const str=row?Array.from({length:11},(_,i)=>glyph(0xe500+i)).join(''):text
 const im=createCanvas(24*str.length,32),k=im.getContext('2d')
 k.font='24px H';k.textAlign='center';k.textBaseline='middle'
 for(let i=0;i<str.length;i++){
  const w=i<17?12:24
  k.fillStyle=sky;k.fillText(row?'0123456789/'[i]:str[i],24*i+w/2,16,w)
  k.fillStyle='rgba(255,255,255,0.03)';k.fillRect(24*i+w-1,0,1,1)
 }
 const name=row?'page':'stats'
 fs.writeFileSync(out+name+'.png',im.toBuffer('image/png'))
 providers.push({type:'bitmap',file:'harbor:font/ranking/'+name+'.png',height:8,ascent:row?-46:-82,chars:[str]})
}
// Bottom-left badges are separate from the player heads, including the three-digit last rank.
for(let row=0;row<2;row++){
 const im=createCanvas(10*30,10*21),q=im.getContext('2d'),chars=[]
 q.font='16px H';q.textAlign='center';q.textBaseline='middle'
 for(let j=0;j<10;j++){
  let line=''
  for(let i=0;i<10;i++){
   const n=10*j+i+1,x=30*i,y=21*j
   line+=glyph(0xe200+row*100+n-1)
   q.fillStyle=navy;q.fillRect(x,y,30,21);q.fillStyle=pale;q.fillText(String(n),x+15,y+10,28)
  }
  chars.push(line)
 }
 fs.writeFileSync(out+'ranks'+row+'.png',im.toBuffer('image/png'))
 providers.push({type:'bitmap',file:'harbor:font/ranking/ranks'+row+'.png',height:7,ascent:-51-18*row,chars})
}
fs.writeFileSync(root+'assets/harbor/font/ranking.json' ,JSON.stringify({providers},null,2)+'\n')
let [header,...list]=fs.readFileSync(root+'index.txt','utf8').trimEnd().split('\n')
list.push('assets/harbor/items/ui/rank_head.json','assets/harbor/models/item/ui/rank_head.json','assets/harbor/font/ranking.json',...fs.readdirSync(out).map(n=>'assets/harbor/textures/font/ranking/'+n))
fs.writeFileSync(root+'index.txt',[header,...new Set(list.sort())].join('\n')+'\n')
})()
