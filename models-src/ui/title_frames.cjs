// Run from the repo root. Gradle invokes this when the title catalog changes.
// npm ci --prefix models-src/ui && node models-src/ui/title_frames.cjs /path/to/pretendard.ttf
// Each atlas row keeps the approved half-pixel grid and bakes in the original title colour.
const {createCanvas,GlobalFonts}=require('@napi-rs/canvas'),fs=require('fs')
if (!GlobalFonts.registerFromPath(process.argv[2],'pack')) throw Error('Missing pack font')
const colors={D:'091d29',K:'111942',n:'202a6b',b:'293a85',B:'1a67b5',u:'1f99ca',t:'4ccfcf',i:'99fff7',w:'ffffff',s:'175780',e:'0e3b4a',l:'167070',c:'1ab8b8',j:'3beba1',a:'ffefbf',g:'ffff80',y:'f7cb58',o:'d19944',r:'ad5635',k:'4c2424',q:'674649',L:'9bcdd4',p:'b777c7',v:'734cbf',m:'584a88',V:'301754',X:'85aeff'}
const icons=[
`..............oooyyy
...........ooyaaaoor
.........oyaor......
.......kygo.........
....o...oo....o.....
...oya...r...oy.....
..oyiao.....oya.....
.oyiwiao...oyo......
oyitttyao.oyo.......
.rouulor..or........
..rosor....ro.......
...ror......yo......
....r...or...yo.....
.......roy....o.....
.........oryor......
...........rroooorrr
..............rrrooo`,
`....................
.............iiitttt
...........iitttuuuu
..........itubbb....
.........iubn.......
...iiii..tb.........
..ittuti.b...ii.....
.itubn.i....itt.....
.iuKn......itub.....
.tbKn....iituB......
..ubn..iittuBb..it..
i..BtitttuBbn..itu..
ti..uuttBBnn..itu...
utt...BBnn..iituB...
.ButtiiiiitttuBBuuuu
..BBuuttttuuBBbbbnnn
....nbbbbbbbnn......`,
`.....................
.................yyy
.........a....oyyaoo
..a.....aya..oyr....
..ya...aygya.o......
..oya...ayo..r......
...rya...o......a...
....ryo....a...aya..
.a...ro...aya...o...
.ya...o....o........
.oya....ro....oy....
..rya...oyo..oya....
...ryya..oyooyo.....
.....ryyaaoyyo...ooo
.......royyyo..ooyyy
..........rrooorrroo
.....................`,
`....................
............Ltciiiii
..........LtwLttllll
.........wtiLle.....
.....t...ilt........
....tit..le...cc....
...tijit.e...cii....
..tijljit...cit.....
.tijleljiL.llte.....
..ljlelcl...le......
...lclcl.e...lc.....
....lcl..le...ll....
.....l...ell........
.........tcleee.....
..........lttcclllll
............ellleeee
....................`
]
function txt(c,t,x,y,size,col,font='body',align='left'){
 c.font=size+'px '+font;c.textAlign=align;c.fillStyle=col;c.fillText(t,x,y)
}
function pixel(c,x,y,r,w,h=1){c.fillStyle='#'+r;c.fillRect(x,y,w,h)}
function gem(c,i,x,y,w){
 const grid=icons[i].split('\n')
 grid.forEach((r,j)=>[...r].forEach((ch,k)=>{if(ch!=='.'){pixel(c,x+k,y+j,colors[ch],1);pixel(c,x+w-1-k,y+j,colors[ch],1)}}))
}
function width(t){let c=createCanvas(1,1).getContext('2d');c.font='14px pack';return Math.ceil(c.measureText(t).width)}
function render(t,i,col){
 const space=[40,42,43,40][i],w=width(t)+space,cv=createCanvas(w,18),c=cv.getContext('2d')
 let shades=[['302331','201c28','d19944','923c2f'],['193855','122241','4ccfcf','293a85'],['40304b','251f3a','f7cb58','ad5635'],['10404c','08222e','1ab8b8','167070']][i]
 for(let y=1;y<16;y++){
 let inset=[0,17,14,12,11,10,9,8,7,7,8,9,10,11,12,14,17][y]
 if(i===2)inset=Math.max(inset,11)
 pixel(c,inset,y,y<8?shades[0]:shades[1],w-2*inset)
 }
 for(let y of [1,15])pixel(c,18,y,shades[y==1?2:3],w-36)
 if(i===1){pixel(c,19,2,'1a67b5',w-38);pixel(c,19,14,'1a67b5',w-38)}
 if(i===2){pixel(c,19,2,'ad5635',w-38);pixel(c,19,14,'d19944',w-38)}
 gem(c,i,0,0,w)
 return cv}
const {parse} = require('yaml')
const {createHash} = require('node:crypto')
const root='harbor-common/src/main/resources/harbor-pack', assets=root+'/assets/harbor'
const catalog=fs.readFileSync('content/titles.yml','utf8').replace(/\r\n/g,'\n')
const digest=createHash('sha256').update(catalog).digest('hex')
const names=[...new Set(parse(catalog).map(row=>row.name))]
const palette={white:'ffffff',green:'55ff55',aqua:'55ffff',gold:'ffb446',yellow:'ffff55',gray:'aaaaaa',red:'ff5555',dark_green:'00aa00',light_purple:'ff55ff',black:'000000',dark_blue:'0000aa',dark_aqua:'00aaaa',dark_red:'aa0000',dark_purple:'aa00aa',dark_gray:'555555',blue:'5555ff'}

// Use the complete string for shaping and the same advances for the colour boundaries.
function title(name) {
  if(typeof name!=='string'||!name.trim()) throw Error('Missing title name')
  let col='#ffffff', text=''
  const runs=[]
  for(const part of name.split(/(<[^>]+>)/)) {
    if(!part) continue
    if(part.startsWith('<') && part.endsWith('>')) {
      const tag=part.slice(1,-1).toLowerCase()
      col=tag.startsWith('#')?tag:'#'+palette[tag]
      if(!/^#[a-f0-9]{6}$/i.test(col)) throw Error('Unsupported colour in '+name)
    } else {
      if(/[<>\r\n]/.test(part)) throw Error('Invalid title: '+name)
      runs.push({col,prefix:text})
      text+=part
    }
  }
  if(!text.trim()) throw Error('Empty title: '+name)
  return {text,runs}
}

function plaque(c,row,i,y,s) {
  const {text,runs,w}=row
  c.drawImage(render(text,i),0,y,w*s,18*s)
  const mid=w*s/2
  txt(c,text,mid+s*.5,y+13.7*s,12.5*s,"#060c1b","pack","center")
  let ink=runs[0].col
  if(runs.length>1) {
    const size=c.measureText(text).width
    ink=c.createLinearGradient(mid-size/2,0,mid+size/2,0)
    runs.forEach(({prefix,col},j)=>{
      const x=Math.min(1,c.measureText(prefix).width/size)
      if(j) ink.addColorStop(x,runs[j-1].col)
      ink.addColorStop(x,col)
    })
    ink.addColorStop(1,runs.at(-1).col)
  }
  txt(c,text,mid,y+13*s,12.5*s,ink,"pack","center")
}

const font={providers:[]}
const index=new Set(fs.readFileSync(root+'/index.txt','utf8').trimEnd().split(/\r?\n/))
const output=new Map()
function asset(file,data) {
  output.set(assets+'/'+file,data)
  index.add('assets/harbor/'+file)
}
if(!names.length||names.length>256) throw Error('Expected 1 to 256 distinct title labels')
const titles=names.map(title)
for(const [i,id] of ['compass','tide','laurel','deep'].entries()) {
  const rows=titles.map(({text,runs},j)=>{
    const w=render(text,i).width
    if(w>250) throw Error('Title too wide: '+text)
    return {text,runs,w,scale:w<=125?2:1,ch:String.fromCharCode(0xe000+i*256+j)}
  })
  for(const scale of [1,2]) {
    const batch=rows.filter(r=>r.scale===scale)
    if(!batch.length) continue
    const h=18*scale,canvas=createCanvas(Math.max(...batch.map(r=>r.w))*scale,h*batch.length),c=canvas.getContext('2d')
    c.imageSmoothingEnabled=false
    batch.forEach((row,j)=>plaque(c,row,i,j*h,scale))
    const file='font/frame_'+id+'_'+scale+'.png'
    asset('textures/'+file,canvas.toBuffer('image/png'))
    font.providers.push({type:'bitmap',file:'harbor:'+file,height:9,ascent:7,chars:batch.map(r=>r.ch)})
  }
}
asset('font/title_frames.json',JSON.stringify(font,null,2)+'\n')
output.set(root+'/index.txt',[...index].sort().join('\n')+'\n')
const source='harbor-shop/src/main/java/wiki/creeper/harbor/shop/cosmetic/TitleFrames.java'
const marker='// Generated by models-src/ui/title_frames.cjs'
const prefix=fs.readFileSync(source,'utf8').split(marker)[0]
if(!prefix.endsWith('    ')) throw Error('Missing title frame marker')
const labels=names.map(n=>'                    '+JSON.stringify(n)).join(',\n')
output.set(source,(prefix+marker+'\n    // Catalog '+digest+'\n    private static final List<String> ROWS =\n            List.of(\n'+labels+');\n}\n').replace(/\r?\n/g,'\r\n'))
for(const [file,data] of output) {
  if(!fs.existsSync(file)||!fs.readFileSync(file).equals(Buffer.from(data))) fs.writeFileSync(file,data)
}
console.log('Title frames: '+names.length+' titles, '+font.providers.flatMap(p=>p.chars).length+' glyphs')
