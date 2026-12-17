"""Pixel scenes for the upper part of each Harbor chest. Run with Python 3."""
import json
import math
import random
from marine import Canvas, CLEAR, icons, mix, png
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PACK = ROOT / 'harbor-common/src/main/resources/harbor-pack'
FONT = PACK / 'assets/harbor/textures/font'
SCREENS = [line.split() for line in (ROOT / 'harbor-core/src/main/resources/harbor-menu-art.txt').read_text().splitlines()]
INK, GOLD, IVORY, MINT = '172138', 'ffc76a', 'fff2c9', '80f8da'
PALETTES = {
    'guild deck tide': ('233653','edac75','4198ac','f7d791'),
    'reef shoal coral pearl': ('10294e','46cfc9','16618e','54fbda'),
    'reed wood': ('24373e','9fc871','458674','eddc90'),
    'auction market coin forge': ('482438','d96b46','994049','ffca64'),
    'moon constellation stars ruins': ('1b193a','564084','27366d','8df1ff'),
    'rose velvet dye': ('462441','df7991','944778','ffc69b'),
    'scroll ledger ink mail': ('432d34','e5bf82','af7359','ffdc88'),
    'lens chat': ('1e3450','569cd1','3b5c91','85f1ee'),
    'piano crown cup': ('2b213f','a16883','604675','ffce6c'),
}


def draw(index, rows):
    name, theme = SCREENS[index]
    rand = random.Random(index+123)
    dark, sky, water, light = next((p for k,p in PALETTES.items() if theme in k.split()),PALETTES['guild deck tide'])
    sky = mix(sky, light, (index%6)*.035)
    h = 18+18*rows
    pic = [[dark]*176 for _ in range(h)]

    def rect(x,y,w,n,c):
        l,r = max(0,x),min(176,x+w)
        if r<=l: return
        for j in range(max(0,y),min(h,y+n)):
            pic[j][l:r]=[c]*(r-l)

    def box(x,y,w,n,c):
        rect(x+2,y,w-4,n,c)
        rect(x+1,y+1,w-2,n-2,c)
        rect(x,y+2,w,n-4,c)

    def dot(x,y,r,c):
        for j in range(-r,r+1):
            w=math.isqrt(r*r-j*j)
            rect(x-w,y+j,2*w+1,1,c)

    def spark(x,y,c):
        rect(x-2,y,5,1,c)
        rect(x,y-2,1,5,c)
        rect(x,y,1,1,IVORY)

    def emblem(x,y,c):
        dot(x,y,6,dark)
        dot(x,y,5,light)
        dot(x,y,4,dark)
        spark(x,y,c)

    def fish(x,y,c):
        for i in range(4):
            rect(x-7+i,y-3+i,1,7-2*i,c)
        box(x-4,y-2,10,5,c)
        rect(x+3,y-1,1,1,INK)
        rect(x-2,y-3,4,1,c)

    def sail(x,y):
        rect(x,y-19,1,19,dark)
        for k in range(14):
            rect(x+2,y-16+k,k//2+1,1,IVORY)
            rect(x-k//2-1,y-15+k,k//2+1,1,GOLD)
        rect(x-10,y,21,2,dark)
        rect(x-8,y+2,17,2,dark)
        rect(x-6,y+5,15,1,IVORY)

    def socket(x,y,c=IVORY):
        box(x-10,y-9,20,18,INK)
        box(x-9,y-9,18,17,light)
        box(x-8,y-8,16,16,c)
        rect(x-6,y-8,12,1,IVORY)
        rect(x-6,y+7,12,1,mix(c,dark,.35))

    for y in range(16,h):
        rect(0,y,176,1,mix(sky,dark,((y-16)//4)*4/(h-16)))
    if theme in ('reef','shoal','coral','pearl','reed'):
        for x in range(-12,200,23):
            for y in range(17,h-4):
                rect(x-(y-17)//3,y,7,1,mix(sky,water,(y-17)/(h-17)))
        for _ in range(37):
            x,y=rand.randrange(6,170),rand.randrange(17,h)
            dot(x,y,2,light)
            dot(x,y,1,water)
            rect(x-1,y-1,1,1,IVORY)
        for x in range(0,180,4):
            y=h-rand.randrange(5,12)
            dot(x,y,4,water)
            rect(x,y,5,h-y,dark)
        for x in [6,13,19,156,163,170]:
            for i in range(rand.randrange(10,29)):
                xx=x+round(2*math.sin(i*.35))
                rect(xx,h-2-i,2,3,'41aa94')
                if i%5==1:
                    box(xx-(4 if i%2 else 0),h-i,6,3,'82e3ae')
        for x in [10,164]:
            for j in [1,-1]:
                for k in range(9):
                    y=h-10-k
                    rect(x+k//3*j,y,3,2,'ef7865')
                    rect(x+4*j,y-4,2,2,'ffb88d')
        fish(13,35,GOLD)
        fish(160,49,'fe9074')
    elif theme in ('guild','deck','tide'):
        y0=16+(h-16)//2
        dot(132,y0-16,12,IVORY)
        for i in range(19):
            x,y=rand.randrange(176),rand.randrange(17,max(18,y0))
            rect(x,y,rand.randrange(5,19),2,IVORY)
        rect(0,y0,176,h-y0,water)
        for _ in range(110):
            rect(rand.randrange(176),rand.randrange(y0,h),rand.randrange(2,12),1,rand.choice([light,dark,sky]))
        for x in range(0,176,7):
            y=y0-rand.randrange(4,15)
            rect(x,y,7,y0-y,dark)
            for k in range(4):
                rect(x+k,y-k,7-k*2,1,dark)
            rect(x+2,y+1,2,2,GOLD)
        sail(19,h-24)
        sail(151,h-31)
        for x in [3,10,159,166]:
            rect(x,h-23,6,25,dark)
            rect(x,h-23,6,2,GOLD)
            rect(x,h-18,6,2,'a86650')
        if theme=='guild':
            for r,c in [(29,INK),(27,GOLD),(25,dark),(22,water),(20,dark)]:
                dot(88,62,r,c)
            for i in range(8):
                a=i*math.pi/4
                for k in range(19):
                    r=(19-k)//5
                    dot(round(88+k*math.cos(a)),round(62+k*math.sin(a)),r,IVORY if i%2 else GOLD)
            dot(88,62,6,INK)
            dot(88,62,4,MINT)
            for x,y in [(88,26),(52,62),(124,62),(52,98),(124,98),(88,116)]:
                socket(x,y)
    elif theme in ('auction','market','coin','forge'):
        for x in range(0,176,11):
            c=IVORY if x%22 else 'df5340'
            rect(x,16,11,10,c)
            box(x,21,11,9,dark)
            box(x,19,11,9,c)
            rect(x,17,11,1,GOLD)
        for x in [6,163]:
            rect(x,29,7,h-29,dark)
            rect(x+1,29,2,h-29,'ab6540')
            for y in range(34,h,20):
                box(x-2,y,11,9,INK)
                box(x-1,y+1,9,7,GOLD)
                rect(x+2,y+2,3,5,IVORY)
        for y in range(52,h,18):
            rect(17,y,142,3,dark)
            rect(17,y,142,1,GOLD)
        for x in [15,151]:
            for y in range(h-13,h-4,3):
                rect(x,y,10,2,GOLD)
                rect(x+2,y,4,1,IVORY)
    elif theme in ('scroll','ledger','ink','mail'):
        rect(6,16,164,h-17,'f9dba2')
        for y in range(20,h,6):
            rect(9,y,158,1,'dcad77')
        for x in [6,86,166]:
            rect(x,16,4,h-17,'c29065')
            rect(x+1,16,1,h-17,IVORY)
        for x in [10,161]:
            for y in range(21,h,13):
                box(x,y,6,4,dark)
                rect(x-2,y+1,10,1,light)
        dot(152,h-15,10,'af483e')
        dot(152,h-15,7,'e8694f')
        spark(152,h-15,IVORY)
    elif theme in ('moon','stars','constellation','ruins'):
        for _ in range(180):
            rect(rand.randrange(176),rand.randrange(16,h),1,1,rand.choice([IVORY,light,water]))
        for _ in range(10):
            spark(rand.randrange(176),rand.randrange(16,h),light)
        dot(144,42,14,GOLD)
        dot(138,38,13,sky)
        for x in range(0,176):
            y=h-13-round(4*math.cos(x*.14)+3*math.sin(x*.21))
            rect(x,y,1,h-y,INK)
        if theme=='constellation':
            for x in [70,106]:
                rect(x,44,1,37,light)
                for y in [44,62,80]:
                    rect(min(x,88),y,19,1,light)
                    spark(x,y,IVORY)
            for y in [44,62,80]:
                spark(88,y,GOLD)
                for x in [8,158]:
                    for i in range((y-44)//18+1):
                        rect(x+i*4,y-2,2,5,light)
            for x in [34,88,142]:
                socket(x,116)
    elif theme in ('rose','velvet','dye','wood'):
        for y in range(16,h,12):
            rect(0,y,176,2,dark)
            rect(0,y+2,176,1,sky)
        for x in [9,165]:
            for y in range(23,h,12):
                dot(x+3,y,4,'5e9578')
                dot(x-3,y+4,4,'94bf84')
                dot(x,y,4,'cf516f')
                dot(x,y,2,'ffc8a0')
    else:
        for x in range(-h,176,16):
            for y in range(16,h):
                rect(x+y,y,2,1,water)
        for x in [9,166]:
            for y in range(24,h,16):
                emblem(x,y,light)
        if theme=='piano':
            for x in range(4,169,8):
                rect(x,h-17,7,16,IVORY)
                if x%24!=4: rect(x-2,h-17,4,10,INK)
    # Individual emblems are lightly inlaid behind the central items.
    cx, cy = 88, (h+16)//2
    if rows>=3 and theme not in ('guild','constellation','auction','reef','shoal','scroll'):
        before = [row[:] for row in pic]
        if theme in ('cup','crown','coin'):
            if theme=='cup':
                for x in [cx-14,cx+14]:
                    dot(x,cy-4,9,light)
                    dot(x,cy-4,6,dark)
                box(cx-13,cy-13,26,21,GOLD)
                rect(cx-3,cy+7,6,6,GOLD)
                rect(cx-10,cy+13,20,3,GOLD)
            elif theme=='crown':
                for x in range(-20,21):
                    y=cy-14+abs((x+10)%20-10)
                    rect(cx+x,y,1,cy+9-y,GOLD)
                rect(cx-20,cy+10,41,3,light)
            else:
                for r,c in [(20,GOLD),(18,dark),(16,GOLD),(12,water)]:
                    dot(cx,cy,r,c)
            spark(cx,cy-3,IVORY)
        elif theme in ('chat','mail'):
            box(cx-24,cy-14,49,29,dark)
            box(cx-22,cy-12,45,25,IVORY)
            if theme=='chat':
                for x in [cx-11,cx,cx+11]:
                    dot(x,cy,3,water)
                for k in range(9):
                    rect(cx-13,cy+12+k,10-k,1,IVORY)
            else:
                for x in range(-22,23):
                    rect(cx+x,cy+2-abs(x)//2,1,2,water)
                dot(cx,cy+2,5,'bb4639')
        elif theme in ('rose','velvet'):
            for x in [-9,9]:
                dot(cx+x,cy-6,11,light)
            for i in range(20):
                rect(cx-19+i,cy-3+i,39-i*2,1,light)
        elif theme in ('wood','forge','ruins'):
            for i in range(19):
                rect(cx-i,cy-19+i,2*i+1,1,light)
            rect(cx-14,cy,29,15,light)
            rect(cx-4,cy+4,9,11,dark)
        elif theme in ('pearl','coral','reed'):
            for x in [-16,-8,0,8,16]:
                dot(cx+x,cy-6+abs(x)//2,9,light)
            for i in range(18):
                rect(cx-22+i,cy+i,45-i*2,1,light)
            dot(cx,cy+4,10,water)
            dot(cx,cy+4,8,IVORY)
        elif theme in ('moon','stars','lens','piano','dye'):
            for i in range(8):
                a=i*math.pi/4
                dot(cx+round(21*math.cos(a)),cy+round(21*math.sin(a)),2,IVORY)
            for x in range(-16,17):
                w=round(17/(1+abs(x)*.45))
                rect(cx+x,cy-w,1,2*w+1,light)
        for y in range(17,h):
            for x in range(58,119):
                if pic[y][x]!=before[y][x]:
                    pic[y][x]=mix(before[y][x],pic[y][x],.46)
    panel=Canvas(204,h+8,14,8)
    panel.head(h,light)
    r=panel.rect
    gallery=name in {'AuctionMenu#show','AuctionMenu#showHistory','AquariumMenu#open','CollectionMenu#open','RecordsMenu#pick','QuestBook#open','MarketBoard#show'}
    marine=theme in ('reef','shoal','pearl','coral','reed')
    if marine:
        # Clip the kelp and light shafts to the inside of the brass frame.
        frame=[(row[:8],row[-8:]) for row in panel.img]
        panel.reef(h,rand)
        for row,(left,right) in zip(panel.img,frame):
            row[:8],row[-8:]=left,right
    else:
        # Dim the scene behind item silhouettes, keeping the edges lit.
        for y in range(17,h):
            for x in range(-6,182):
                c=pic[y][min(175,max(0,x))]
                t=.08 if theme in ('guild','constellation') else (.32 if x<7 or x>=169 else .55)
                panel.img[y+8][x+14]=mix(c,'0e1e32',t)
    if rows==6 and gallery:
        if name=='AquariumMenu#open':
            panel.box(20,17,136,18,'0e3046',5)
            panel.box(42,20,92,12,'092336',5)
            r(51,25,74,1,'5d8d91')
            r(51,26,74,1,'334f62')
        elif name!='MarketBoard#show':
            panel.box(23,17,130,18,mix(dark,'061121',.5),4)
        for y in [44,62,80,98]:
            for x in [34,70,106,142]:
                panel.case(x,y,marine or theme=='tide','63c3c1' if marine else light)
        if theme in ('auction','coin','ledger'):
            for x in [-2,165]:
                for j in range(3):
                    r(x+2*j,h-26-3*j,10,3,'a5653f')
                    r(x+2*j,h-26-3*j,10,1,GOLD)
    if rows>=3 and theme not in ('guild','constellation','framed'):
        panel.box(-5,h-19,186,19,'102236',4)
        r(0,h-19,176,1,mix('102236',light,.47))
        for x in [-1,176]:
            panel.diamond(x,h-10,2,light)
    if theme=='constellation':
        panel.box(18,17,140,18,'141b39',5)
        for y in [44,62,80]:
            for x in [70,106]:
                panel.dot(x,y,9,INK)
                panel.dot(x,y,8,'34436d')
                panel.dot(x,y,7,'20294e')
        for x in [34,88,142]:
            panel.box(x-10,107,20,18,'121e37',3)
            panel.box(x-9,108,18,16,'42527b',3)
    if theme=='guild':
        for x,y in [(88,26),(52,62),(124,62),(52,98),(124,98),(88,116)]:
            panel.box(x-10,y-9,20,18,INK,3)
            panel.box(x-9,y-8,18,16,'4a5966',2)
            r(x-6,y-8,12,1,GOLD)
    if theme=='almanac':
        for y in range(17,h):
            r(-5,y,186,1,mix('132747','125268',(y-17)/(h-17)))
        for x in (3,173):
            for y in range(22,h,8):
                panel.star(x,y,'6fc5cc' if y%3 else GOLD)
        for row in range(rows):
            for col in range(7):
                panel.box(26+18*col,18+18*row,16,16,'112338',3)
        for x in (16,160):
            for y in (26,62,98,116):
                if y<h: panel.box(x-9,y-9,18,18,'15233c',4)
        if rows==6:
            panel.dot(16,116,6,GOLD)
            panel.dot(18,114,5,'15233c')
            panel.star(19,115,IVORY)
    if theme=='framed':
        # The existing guide and chart already supply the illustration inside their frames.
        for y in range(0,h):
            r(0,y,176,1,CLEAR)
    return panel.img


def dates():
    # A full-width tile advances 17px. The calendar adds one pixel between columns.
    digits=['75557','26227','71747','71717','55711','74717','74757','71111','75757','75717']
    atlas=Canvas(128,128)
    for index in range(62):
        x,y=index%8*16,index//8*16
        event=index>=31
        atlas.box(x,y,16,16,'979797' if event else '515151',3)
        atlas.box(x+1,y+1,14,14,'373737' if event else '212121',2)
        atlas.rect(x+4,y+1,8,1,'5b5b5b' if event else '333333')
        label=str(index%31+1)
        for col,d in enumerate(label):
            for j,bits in enumerate(digits[int(d)]):
                for i in range(3):
                    if int(bits)&(4>>i):
                        atlas.rect(x+9-4*len(label)+col*8+i*2,y+3+j*2,2,2,'ffffff')
        if event:
            atlas.rect(x+6,y+14,4,2,'ffffff')
    png(FONT/'calendar.png',atlas.img)
    providers=[dict(type='space',advances={'\ue000':18,'\ue001':1,'\ue002':-126,'\ue003':-18})]
    for row in range(6):
        chars=[chr(0xe100+64*row+i) if i<62 else chr(0) for i in range(64)]
        providers.append(dict(type='bitmap',file='harbor:font/calendar.png',height=16,ascent=-5-18*row,
                         chars=[''.join(chars[i:i+8]) for i in range(0,64,8)]))
    (PACK/'assets/harbor/font/calendar.json').write_text(json.dumps(dict(providers=providers),indent=2)+'\n')


def build():
    dates()
    assert len(SCREENS)<=128 and len(set(k for k,t in SCREENS))==len(SCREENS)
    icons(PACK)
    png(FONT/'menu_inventory.png',Canvas(204,101,14,0).inventory())
    providers=[dict(type='space',advances={chr(0xe000):-22,chr(0xe007):-183})]
    for rows in range(1,7):
        height=18*(rows+1)+8
        chars=[]
        atlas=[]
        for start in range(0,len(SCREENS),8):
            tiles=[]
            line=''
            for i in range(start,start+8):
                if i<len(SCREENS):
                    tiles.append(draw(i,rows))
                    line+=chr(0xe100+(rows-1)*128+i)
                else:
                    tiles.append([[CLEAR]*204]*height)
                    line+=chr(0)
            chars.append(line)
            atlas.extend([sum(parts,[]) for parts in zip(*tiles)])
        name='menu_art_'+str(rows)+'.png'
        png(FONT/name,atlas)
        providers.append(dict(type='bitmap',file='harbor:font/'+name,height=height,ascent=21,chars=chars))
        providers.append(dict(type='bitmap',file='harbor:font/menu_inventory.png',height=101,
                              ascent=13-18*(rows+1),chars=[chr(0xe010+rows)]))
    (PACK/'assets/harbor/font/menu_art.json').write_text(json.dumps(dict(providers=providers),indent=2)+'\n')
    index=PACK/'index.txt'
    lines=index.read_text().splitlines()
    assets={p.relative_to(PACK).as_posix() for p in PACK.rglob('*') if p.is_file() and p!=index}
    index.write_text(lines[0]+'\n'+'\n'.join(sorted(assets))+'\n')


if __name__=='__main__':
    build()
