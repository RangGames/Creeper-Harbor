// Replay Java fixture titles with the actual advances, glyph widths and chest from a built pack.
const {createCanvas,loadImage}=require('@napi-rs/canvas')
const fs=require('fs'),path=require('path'),assert=require('node:assert/strict')
const root=path.resolve(__dirname,'../..')
const pack=process.argv[2]||root+'/harbor-common/src/main/resources/harbor-pack'
const out=process.argv[3]||root+'/harbor-jobs/build/job-panels'
const titles=fs.readFileSync(root+'/harbor-jobs/build/job-panels/titles.txt','utf8').trim().split(/\r?\n/)
const index=fs.readFileSync(root+'/harbor-common/src/main/resources/harbor-pack/index.txt','utf8').split(/\r?\n/)
const font=async name=>{
 const file='assets/harbor/font/'+name+'.json'
 assert(index.includes(file))
 const data=JSON.parse(fs.readFileSync(pack+'/'+file))
 const map=new Map()
 for(const p of data.providers){
  if(p.type==='space'){
   for(const [key,advance] of Object.entries(p.advances))map.set(key,{advance})
   continue
  }
  const src='assets/harbor/textures/'+p.file.split(':')[1]
  assert(index.includes(src))
  const image=await loadImage(pack+'/'+src)
  const width=image.width/p.chars[0].length,height=image.height/p.chars.length
  assert(Number.isInteger(width)&&Number.isInteger(height))
  const tile=createCanvas(image.width,image.height).getContext('2d')
  tile.drawImage(image,0,0)
  const data=tile.getImageData(0,0,image.width,image.height),pixels=data.data
  for(let r=0;r<p.chars.length;r++)for(let i=0;i<p.chars[r].length;i++){
   const ch=p.chars[r][i]
   if(ch==='\0')continue
   const sx=i*width,sy=r*height
   // Only lettering and the tier badge may cover the original panel.
   if(/jobs\/(job|quality|level|exp|exp_state|overflow|count|next|goal|progress|points|median|(?:rank|locked|week|gap|bonus)_\d)\.png$/.test(src)){
    assert(pixels[(sy*image.width+sx)*4+3]<25,src+' has an opaque text background')
    assert(pixels[(sy*image.width+sx+width-1)*4+3]<25,src+' has a visible advance marker')
   }
   let end=0
   for(let y=sy;y<sy+height;y++)for(let x=sx+width-1;x>=sx+end;x--){
    if(pixels[(y*image.width+x)*4+3]){end=x-sx+1;break}
   }
   const w=width*p.height/height
   assert.equal(end,width,src)
   assert(!map.has(ch))
   map.set(ch,{advance:Math.round(w)+1,draw:(g,x)=>g.drawImage(tile.canvas,sx,sy,width,height,x*2,(13-p.ascent)*2,w*2,p.height*2)})
  }
  // Simulate the client alpha cutoff after measuring advances.
  for(let i=3;i<pixels.length;i+=4)if(pixels[i]<26)pixels[i]=0
  tile.putImageData(data,0,0)
 }
 return map
}
async function run(){
 fs.mkdirSync(out,{recursive:true})
 const chest=await font('chest'),jobs=await font('jobs')
 const sheet=createCanvas(352*3+24,442*2+12)
 const ctx=sheet.getContext('2d')
 const labels=['jobs','skills','admin','first','max','ultimate']
 assert.equal(titles.length,labels.length)
 for(let i=0;i<titles.length;i++){
  const cv=createCanvas(352,442),g=cv.getContext('2d')
  g.imageSmoothingEnabled=false
  let x=8
  const draw=(str,map)=>{
   for(const ch of str){
    const s=map.get(ch)
    assert(s,'Missing '+ch.charCodeAt(0))
    if(s.draw){assert(x>=0&&x+s.advance<=177);s.draw(g,x)}
    x+=s.advance
   }
  }
  draw('\ue000\ue006\ue007',chest)
  assert.equal(x,8)
  const lower=g.getImageData(0,254,352,188).data
  draw(titles[i],jobs)
  if(['jobs','first','max'].includes(labels[i])){
   // The three value insets and both horizontal highlights must be continuous.
   for(const [x,y,w] of [[43,19,120],[10,92,156],...[10,64,118].map(x=>[x,85,48])]){
    const edge=g.getImageData(x*2,y*2,w*2,2).data
    for(let j=4;j<edge.length;j++)assert.equal(edge[j],edge[j%4],labels[i]+' bevel at '+x+','+y)
   }
  }
  assert.deepEqual(g.getImageData(0,254,352,188).data,lower)
  ctx.drawImage(cv,i%3*364,Math.floor(i/3)*454)
  fs.writeFileSync(out+'/'+labels[i]+'.png',cv.toBuffer('image/png'))
 }
 fs.writeFileSync(out+'/panels.png',sheet.toBuffer('image/png'))
 console.log('Verified',titles.length,'screens and',jobs.size,'font entries')
}
run()
