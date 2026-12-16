"""Pixel scenes for the upper part of each Harbor chest. Run with Python 3."""
import json
import math
import random
import struct
import zlib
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


def png(path, rows, scale=1):
    def chunk(name, data):
        return struct.pack('>I', len(data)) + name + data + struct.pack('>I',zlib.crc32(name+data))
    hdr = struct.pack('>IIBBBBB', len(rows[0])*scale, len(rows)*scale, 8, 2, 0, 0, 0)
    data = b''.join((b'\0'+b''.join(bytes.fromhex(c)*scale for c in row))*scale for row in rows)
    path.write_bytes(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',hdr)+chunk(b'IDAT',zlib.compress(data,9))+chunk(b'IEND',b''))


def mix(a,b,t):
    return bytes(round(x+(y-x)*t) for x,y in zip(bytes.fromhex(a),bytes.fromhex(b))).hex()


def draw(index, rows):
    name, theme = SCREENS[index]
    rand = random.Random(index+123)
    dark, sky, water, light = next(p for k,p in PALETTES.items() if theme in k.split())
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
    # The outer gold fillet and the parchment label stay clear of the player inventory.
    for x in [0,173]:
        rect(x,0,3,h,INK)
        rect(x+1,2,1,h-3,light)
    rect(0,0,176,16,dark)
    box(3,2,170,13,'ffebc1')
    rect(0,h-2,176,2,INK)
    rect(3,h-2,170,1,light)
    if theme in ('shoal','reef','tide','coral','reed'):
        fish(162,8,water)
    else:
        emblem(164,8,light)
    # Catalogue panes leave the illustrated side rails and navigation strip exposed.
    if rows==6 and name in ('AuctionMenu#show','AuctionMenu#showHistory','AquariumMenu#open','CollectionMenu#open','QuestBook#open'):
        for row in range(4):
            for col in range(7):
                x,y=34+col*18,44+row*18
                box(x-9,y-9,18,18,dark)
                box(x-8,y-8,16,16,mix(water,IVORY,.22 if (col+row)%2 else .29))
                rect(x-6,y-8,12,1,mix(light,IVORY,.55))
        for x in ([70,106] if name=='AuctionMenu#showHistory' else range(34,143,18)):
            box(x-8,18,16,16,mix(dark,sky,.45))
        for x in ([16,88,160] if name=='AuctionMenu#showHistory' else [16,52,88,124,160]):
            socket(x,116,mix(IVORY,light,.3))
    elif theme not in ('guild','constellation') and rows>=2:
        # Light bevels give dense listings a readable grid while retaining the scene.
        for y in range(26,h,18):
            for x in range(16,170,18):
                rect(x-8,y-8,2,1,mix(pic[y-8][x-8],light,.42))
                rect(x+6,y+7,2,1,mix(pic[y+7][x+6],dark,.45))
    # Each screen has a tiny maritime pennant beside the title seal.
    for k in range(7):
        tone = water if index & (1<<k) else light
        rect(143+k*2,3,2,3+k%2,tone)
    return pic


def build():
    assert len(SCREENS)<=128 and len(set(k for k,t in SCREENS))==len(SCREENS)
    providers=[dict(type='space',advances={'\ue000':-8,'\ue007':-169})]
    for rows in range(1,7):
        height=18*(rows+1)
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
                    tiles.append([[INK]*176]*height)
                    line+='\0'
            chars.append(line)
            atlas.extend([sum(parts,[]) for parts in zip(*tiles)])
        name='menu_art_'+str(rows)+'.png'
        png(FONT/name,atlas)
        providers.append(dict(type='bitmap',file='harbor:font/'+name,height=height,ascent=13,chars=chars))
    (PACK/'assets/harbor/font/menu_art.json').write_text(json.dumps(dict(providers=providers),indent=2)+'\n')
    index=PACK/'index.txt'
    lines=index.read_text().splitlines()
    assets={p.relative_to(PACK).as_posix() for p in PACK.glob('assets/harbor/**/menu_art*')}
    index.write_text(lines[0]+'\n'+'\n'.join(sorted(set(lines[1:])|assets))+'\n')


if __name__=='__main__':
    build()
