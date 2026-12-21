// From the repository root: node models-src/ui/ranking-check.cjs <approved folder> <asset root> <output.png>
const {createCanvas,loadImage}=require('@napi-rs/canvas'),assert=require('node:assert/strict'),fs=require('fs')
const [preview,assets,output]=process.argv.slice(2)
const font=JSON.parse(fs.readFileSync(assets+'/harbor/font/ranking.json'))
const sprites=new Map()
const img=async path=>loadImage(path)
const draw=(w,h)=>{
 const g=createCanvas(w,h).getContext('2d')
 g.imageSmoothingEnabled=false
 return g
}
;(async()=>{
 const chest=await img(assets+'/harbor/textures/font/chest_6.png')
 const actual=draw(176,221);actual.drawImage(chest,0,0)
 for(const p of font.providers){
  if(p.type==='space')continue
  const pic=await img(assets+'/'+p.file.replace(':','/textures/'))
  const w=pic.width/p.chars[0].length,h=pic.height/p.chars.length
  assert(w<=256&&h<=256&&p.ascent<=p.height)
  const buf=draw(pic.width,pic.height);buf.drawImage(pic,0,0)
  p.chars.forEach((line,j)=>Array.from(line).forEach((ch,i)=>{
   const data=buf.getImageData(i*w,j*h,w,h).data
   let span=0
   for(let t=3;t<data.length;t+=4)if(data[t])span=Math.max(span,1+Math.floor(t/4)%w)
   const advance=Math.round(span*p.height/h)+1
   const code=ch.charCodeAt(0)
   const expected=code>=0xe500?4:code>=0xe200?11:code>=0xe000?99+code%2:ch==='·'||(code<128&&ch!=='%')?4:7
   assert.equal(advance,expected,ch+' width')
   sprites.set(ch,{advance,paint(g,x){g.drawImage(pic,i*w,j*h,w,h,x*4,(43-p.ascent)*4,w*p.height/h*4,p.height*4)}})
  }))
 }
 const canvas=draw(1600,1040);canvas.fillStyle='#314458';canvas.fillRect(0,0,1600,1040)
 const faces=await Promise.all(fs.readdirSync(preview+'/faces').sort().map(f=>img(preview+'/faces/'+f)))
 function text(g,line,center){
  let x=center-Array.from(line).reduce((sum,ch)=>sum+(ch===' '?2:sprites.get(ch).advance),0)/2
  for(const ch of line){if(ch===' '){x+=2;continue}const glyph=sprites.get(ch);glyph.paint(g,x);x+=glyph.advance}
 }
 const ch=String.fromCharCode
 for(const detail of [false,true]){
  const g=draw(788,1020)
  for(const id of detail?[22,8,10]:[0,2]){
    sprites.get(ch(0xe000+id)).paint(g,0)
    sprites.get(ch(0xe001+id)).paint(g,98)
  }
  const approved=draw(788,1020);approved.drawImage(await img(preview+(detail?'/detail.png':'/main.png')),0,0)
  for(const y of [169,187,205,227])for(let x=17;x<=161;x+=18){
    const slot=draw(16,16);slot.drawImage(g.canvas,x*4,y*4,64,64,0,0,16,16)
    assert.deepEqual(slot.getImageData(0,0,16,16).data,actual.getImageData(x-9,y-30,16,16).data)
    assert.deepEqual(g.getImageData(x*4,y*4,64,64).data,approved.getImageData(x*4,y*4,64,64).data)
  }
  if(detail){
   for(let i=0;i<13;i++){
    const x=i<3?[97,61,133][i]:61+(i-3)%5*18,y=i<3?56:92+Math.floor((i-3)/5)*18
    if(i>=3)sprites.get(ch(0xe200+i+(i>=8?100:0))).paint(g,x-9)
    let n=i<3?16:10
    for(const u of [8,40])g.drawImage(faces[i],u,8,8,8,4*(x-n/2+(i>=3?1:0)),4*(y-n/2-(i>=3?2.5:0)),n*4,n*4)
   }
   text(g,ch(0xe501,0xe50a,0xe501,0xe500),165)
   text(g,'내 순위 27위 · 26위까지 3,250 G',97)
   for(const t of ['아직 기록이 없습니다','내 기록 없음','내 순위 1위','내 순위 100위 · 동점'])text(draw(788,1020),t,97)
  }
  canvas.drawImage(g.canvas,detail?804:8,10)
 }
 fs.writeFileSync(output,canvas.canvas.toBuffer('image/png'))
 console.log('Checked '+sprites.size+' glyphs and 72 inventory slots')
})()
