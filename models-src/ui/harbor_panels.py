"""Draw the Harbor Guide and daily log at native inventory resolution. Run with Python 3."""
import json
import math
import random
import struct
import zlib
from pathlib import Path

PACK = Path(__file__).resolve().parents[2] / 'harbor-common/src/main/resources/harbor-pack'
ASSETS = PACK / 'assets/harbor'
INK, GOLD, WHITE = '19253f', 'ffc876', 'fff1c5'


def png(path, pixels, scale=1):
    def chunk(tag, data):
        return struct.pack('>I', len(data)) + tag + data + struct.pack('>I', zlib.crc32(tag + data))
    header = struct.pack('>IIBBBBB', len(pixels[0])*scale, len(pixels)*scale, 8, 2, 0, 0, 0)
    body = b''.join((b'\0' + b''.join(bytes.fromhex(c)*scale for c in row))*scale for row in pixels)
    path.write_bytes(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', header)
                     + chunk(b'IDAT', zlib.compress(body, 9)) + chunk(b'IEND', b''))


def scene(theme):
    log = theme == 3
    night = theme == 2
    market = theme == 1
    h = 90 if log else 108
    rnd = random.Random(1701 + theme)
    image = [[INK]*176 for _ in range(h)]

    def rect(x, y, w, height, color):
        for j in range(max(0, y), min(h, y+height)):
            for i in range(max(0, x), min(176, x+w)):
                image[j][i] = color

    def box(x, y, w, height, color):
        rect(x+2, y, w-4, height, color)
        rect(x+1, y+1, w-2, height-2, color)
        rect(x, y+2, w, height-4, color)

    def disc(x, y, r, color):
        for dy in range(-r, r+1):
            dx = math.isqrt(r*r-dy*dy)
            rect(x-dx, y+dy, 2*dx+1, 1, color)

    def star(x, y, color):
        rect(x-1, y, 3, 1, color)
        rect(x, y-2, 1, 5, color)
        rect(x, y, 1, 1, WHITE)

    sky, horizon, land, sea, deep, foam, accent = [
        ('4baac9','ffe2a3','497d85','258aab','154064','76ddda','81f4db'),
        ('e98859','ffdf89','a0524e','ad5861','492e46','f3a466','ffd376'),
        ('29285d','b06493','4a3874','4e4b91','172445','958edd','d4afff'),
        ('7397bb','ffca95','7c6580','397799','193254','85ced5','ffdc90'),
    ][theme % 4]

    def fade(a, b, t):
        return bytes(round(x+(y-x)*t) for x,y in zip(bytes.fromhex(a), bytes.fromhex(b))).hex()

    for y in range(16, h):
        rect(0, y, 176, 1, fade(sky,horizon,(y-16)//4/10) if y<56
             else fade(sea,deep,(y-56)//4*4/(h-56)))
    sun = 140 if not log else 87
    disc(sun, 33 if not log else 27, 10, WHITE)
    if night:
        disc(sun-4, 29, 9, '453673')
        for _ in range(60):
            rect(rnd.randrange(176),rnd.randrange(17,44),1,1,WHITE)
        for x,y in [(10,29),(65,32),(154,22),(120,42),(27,20)]:
            star(x,y,GOLD)
    else:
        for _ in range(14):
            x,y = rnd.randrange(176),rnd.randrange(20,47)
            rect(x,y,rnd.randrange(8,22),2,WHITE)
            rect(x+4,y-2,6,2,WHITE)
        for x,y in [(12,26),(19,23),(131,20),(156,36),(110,24)]:
            for i in range(4):
                rect(x-i,y-i//2,1,1,INK)
                rect(x+i,y-i//2,1,1,INK)
    for x in range(176):
        top = 50 + round(3*math.sin(x*.12)+2*math.cos(x*.28))+rnd.randrange(2)
        rect(x,top,1,56-top,land)
    for _ in range(132):
        x,y = rnd.randrange(176),rnd.randrange(56,h)
        rect(x,y,rnd.randrange(1,8),1,rnd.choice([deep,foam,sea]))
    for y in range(56,h-2,2):
        rect(sun+rnd.randrange(-10,5),y,rnd.randrange(3,14),1,WHITE if y%6 else GOLD)

    # Quayside silhouette, lit windows, and a striped lighthouse.
    for x in list(range(2,44,8))+list(range(149,172,7)):
        y = rnd.randrange(41,51)
        rect(x,y,8,58-y,INK)
        for i in range(4):
            rect(x+i,y-i,8-2*i,1,INK)
        rect(x+2,y+2,2,3,GOLD)
        rect(x+5,y+2,1,3,WHITE)
    for i in range(25):
        w = 4+i//9
        rect(26-w,31+i,2*w+1,1,INK)
        rect(27-w,31+i,2*w-2,1,WHITE if i//6%2==0 else 'de5453')
    rect(21,23,11,9,INK)
    rect(23,25,7,5,GOLD)
    rect(25,25,3,5,WHITE)
    for i in range(5):
        rect(20+i,23-i,13-i*2,1,INK)
    rect(26,17,1,4,INK)
    rect(19,31,15,2,INK)
    rect(25,46,2,4,INK)

    # Sails and hull.
    for x,y in [(65,66),(156,74),(106,63)]:
        rect(x,y-17,1,18,INK)
        for i in range(12):
            rect(x-i//2-1,y-14+i,i//2+1,1,WHITE)
            rect(x+2,y-11+i,1+i//2,1,accent)
        rect(x-9,y,20,2,INK)
        rect(x-7,y+2,15,2,INK)
        rect(x-8,y+4,20,1,foam)
    if market:
        for x in [4,167]:
            rect(x,17,5,85,'5b3340')
            rect(x+1,17,1,85,GOLD)
        for i in range(16):
            c = 'cf4742' if i%2 else 'ffe3a5'
            x = i*11
            rect(x,16,11,9,c)
            box(x,22,11,7,'743441')
            box(x,21,11,6,c)
            rect(x,18,11,1,'ed7960' if i%2 else WHITE)
        for x in [6,20,139,153]:
            for y in [81,94]:
                rect(x,y,15,13,INK)
                rect(x+1,y+1,13,11,'9d5542')
                for i in range(11):
                    rect(x+2+i,y+1+i,2,1,GOLD)
                for dy in [1,10]:
                    rect(x+1,y+dy,13,2,'eb9653')
    else:
        for x in [4,15,154,165]:
            y = h-rnd.randrange(11,22)
            rect(x,y,7,25,INK)
            rect(x+1,y,3,25,'855250')
            rect(x,y,7,2,GOLD)
            rect(x,y+4,7,2,'dc9162')
        for x in [2,142]:
            rect(x,h-10,32,10,INK)
            rect(x,h-10,32,2,'b17255')
        if night:
            for x in range(3,173):
                y = 18+round(10*abs(math.sin(x*.04)))
                rect(x,y,1,1,INK)
                if x%9 == 0:
                    disc(x,y+2,2,GOLD)
                    rect(x,y+2,1,1,WHITE)

    rect(0,0,176,17,INK)
    rect(1,15,174,1,accent)
    for i in range(3):
        star(146+i*10,8,accent if i==theme else '677a92')
    for x in [0,173]:
        rect(x,0,3,h,INK)
        rect(x+1,2,1,h-3,GOLD)
    rect(0,h-2,176,2,INK)

    def socket(cx,cy,edge,fill):
        box(cx-11,cy-9,22,18,INK)
        box(cx-10,cy-9,20,17,edge)
        box(cx-9,cy-8,18,16,fill)
        rect(cx-7,cy+7,14,1,'a97855')
        rect(cx-7,cy-8,14,1,WHITE)

    if theme == 4:
        # A folded nautical chart, with a dotted route and a brass compass.
        rect(3,17,170,89,'dfb777')
        for y in range(19,104):
            rect(5+rnd.randrange(2),y,165+rnd.randrange(2),1,'ffdfa1')
        for x in range(8,170,12):
            rect(x,20,1,83,'e9c88f')
        for y in range(21,105,12):
            rect(6,y,164,1,'e9c88f')
        for x in [46,88,130]:
            rect(x,18,1,87,'cfa671')
            rect(x+1,18,1,87,WHITE)
        for _ in range(72):
            x,y=rnd.randrange(6,165),rnd.randrange(22,102)
            rect(x,y,4,1,'d8ab70')
            rect(x+2,y-1,3,1,'d8ab70')
        for i in range(7):
            cx,cy=34+i*18,44 if i%2==0 else 80
            for r,c in [(15,'e5ad72'),(13,WHITE),(12,'5ca09a'),(10,'7c9953')]:
                disc(cx,cy,r,c)
                disc(cx+6,cy-5,r//2+2,c)
                disc(cx-6,cy+5,r//2+1,c)
            if i<6:
                for k in range(2,18,2):
                    disc(cx+k,cy+(2 if i%2==0 else -2)*k,1,'aa4438')
        for i in range(7):
            socket(34+18*i,44 if i%2==0 else 80,'ac643d',WHITE)
        for x,y in [(18,71),(158,71)]:
            disc(x,y,9,INK)
            disc(x,y,8,GOLD)
            disc(x,y,7,'326280')
            for k in range(-7,8):
                w=(7-abs(k))//3
                rect(x-w,y+k,1+2*w,1,'d55438' if k<0 else WHITE)
                rect(x+k,y,1,1,WHITE)
            disc(x,y,1,GOLD)
        for x in [34,142]:
            box(x-9,89,18,16,'ae7546')
            box(x-8,90,16,14,'ffd687')
        star(88,27,'a84c33')
    elif log:
        for x in [34,70,106,142]:
            socket(x,44,GOLD,'f7dca6')
        for x in [70,106]:
            socket(x,80,accent,'d2e8d8')
    else:
        for i,x in enumerate([52,88,124]):
            socket(x,26,accent if i==theme else '647590', accent if i==theme else '909cb0')
            if i==theme:
                for dx in [-13,13]:
                    star(x+dx,26,accent)
            for y in [44,80]:
                socket(x,y,GOLD,'f9e4bd')
        socket(88,98,accent,'f9e4bd')
    return image


panels = [scene(i) for i in range(5)]
providers = [{'type':'space','advances':{'\ue000':-8,'\ue007':-169}}]
for i, panel in enumerate(panels):
    name = 'harbor_' + ['catch','market','social','log','chart'][i]
    png(ASSETS / ('textures/font/'+name+'.png'),panel)
    providers.append(dict(type='bitmap',file='harbor:font/'+name+'.png',height=len(panel),
                          ascent=13,chars=[chr(0xe001+i)]))
(ASSETS/'font/harbor_panels.json').write_text(json.dumps(dict(providers=providers),indent=2)+'\n')
