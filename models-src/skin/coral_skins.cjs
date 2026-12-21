// Compile the approved face templates and wardrobe into classic/slim Minecraft UVs.
// node coral_skins.cjs <template directory> <live wardrobe directory> <output>
const {PNG}=require('pngjs'),fs=require('fs'),assert=require('assert'),cp=require('child_process')
const [templates,source,out]=process.argv.slice(2)
const cast=[
['cook','tackle_keeper','bun','cook','72353d 954648 b86155 542630 401f2d 652e35 226555 55ba98','ff9871 e66b51 c34839 993036','ffae79 f77852 da493b a33132'],
['trade','shipwright','messy','shipwright','373044 53465b 745c69 2a2537 211d2d 422833 1c695d 56c9aa','f25d56 d13e3e b22e32 961a25','66dbb6 30ad97 1c8379 176064'],
['auction','iseul','long','iseul','f2b084 ffca97 ffe1b5 dd8367 a85049 824241 5b397c a96cba','6bc7d4 5aa8c0 4d92b2 3e739d 305c89','eab0dd c480ca 9a59ad 763e89 512963'],
['pilot','reo','tufted','hansol','654030 854e34 b86b3e 4e2c27 321f20 573020 215272 509cbc','608ac0 436aa4 315387 233767 ffcc9c ffbc84 eea16e de8b5e','488fba 286995 194671 162e51 ffd6ae ffc79f efab82 de906c'],
['tackle','tackle_keeper','bob','tackle_keeper','203951 2e5068 456f86 172739 121e2c 442d36 286269 43baba','71c4ba 439993 297773 1e5256 bd9051 ac7b43 92613c','69d9df 37abc0 247e9a 195471 ff9c6c ec694d b0473a'],
['artisan','shipwright','messy','moss_smith','95442a ba5b33 db7d45 6d3021 4e2421 673526 733a1c c57937','57b49f 398c80 256861 194449 ffd6ae ffc79f efab82 de906c','68abac 427e87 285765 173646 f6c390 e8a878 d08a5c b86e44'],
['smith','tackle_keeper','bun','moss_tackle','422637 60354d 854665 321e32 241526 532637 8e3929 f0923f','68c6b2 389f98 23787d 1c515d 7b96b1 677e9e 495f83 34476d','eb7865 bd4247 923444 662337 777492 56506b 403950 29263a']]
const recipe=JSON.parse(cp.execFileSync('python3',['-B','-c',`
import sys,json
sys.path.insert(0,sys.argv[1])
from npc_skins import CHARACTERS,head,BASE_PAL,parts
class Pattern:
 def __init__(self): self.faces={}
 def put(self,part,face,rows):self.faces[part+'_'+face]=rows
for_export=[]
for key,base,hair,*_ in json.loads(sys.argv[2]):
 spec=dict(CHARACTERS[base],hair=hair,flower=False,hairpin=False)
 if key=='artisan': spec.update(beard='short',bright_eyes=False)
 p=Pattern()
 head(p,spec)
 slim=bool(spec.get('female'))
 for_export.append([p.faces,dict(BASE_PAL,**spec['pal']),parts(3 if slim else 4),slim])
print(json.dumps(for_export))
`,templates,JSON.stringify(cast)]))
for(const [i,[id,base,hair,wear,colors,old,updated]] of cast.entries()){
 const [faces,pal,parts,slim]=recipe[i]
 ;[...'HhgDdLJI'].forEach((k,j)=>pal[k]=colors.split(' ')[j])
 if(id==='artisan')Object.assign(pal,{B:'853b27',b:'a54e2d',q:'60281f'})
 const skin=new PNG({width:64,height:64})
 const set=(x,y,v)=>skin.data.writeUInt32BE(v?parseInt(v+'ff',16):0,(y*64+x)*4)
 for(const [part,[u,v,w,h,d]] of Object.entries(parts)){
 const uv={top:[d,0,w,d],bottom:[d+w,0,w,d],right:[0,d,d,h],front:[d,d,w,h],left:[d+w,d,d,h],back:[2*d+w,d,w,h]}
 if(part!=='head'&&part!=='hat')continue
 for(const [face,[x,y,a,b]] of Object.entries(uv)){
 let rows=faces[part+'_'+face];if(!rows){assert(part==='hat');continue}
 rows.forEach((row,j)=>[...row].forEach((ch,k)=>{if(ch!=='.'){assert(pal[ch]);set(u+x+k,v+y+j,pal[ch])}}))
 }}
 const wardrobe=PNG.sync.read(fs.readFileSync(source+'/'+wear+'.png')).data
 const ramp=new Map(old.split(' ').map((v,j)=>[v,updated.split(' ')[j]]))
 for(let k=4096;k<wardrobe.length;k+=4){
 if(!wardrobe[k+3])continue
 const v=wardrobe.toString('hex',k,k+3)
 set(k/4%64,k>>8,ramp.get(v)||v)
 }
 if(slim)for(let j=0;j<4;j++)for(let x of [21,26])set(x,36+j,pal['HHDd'[j]])
 if(hair==='long')for(let j=0;j<5;j++)[...(j<4?'HhHDhH':'DHDDHD')].forEach((c,k)=>set(33+k,36+j,pal[c]))
 for(const part of ['head','body','rarm','larm','rleg','lleg']){
 const [u,v,w,h,d]=parts[part]
 for(let y=0;y<h+d;y++)for(let x=y<d?d:0;x<(y<d?d:2*d)+2*w;x++)assert(skin.data[((v+y)*64+u+x)*4+3]===255,id+part)
 }
 assert(!slim||faces.head_front[7]==='vvssssvv')
 console.log(id,slim?'slim':'classic',faces.head_front.slice(4).join('/'),faces.hat_front.slice(4).join('/'))
 fs.writeFileSync(out+'/coral_'+id+'.png',PNG.sync.write(skin))
}
