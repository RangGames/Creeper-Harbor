"""Original 1:1 pixel scenes for six-row menus. Run directly with Python 3."""
import json
import math
import random
import re
from pathlib import Path
from marine import Canvas, mix, png, CLEAR

ROOT = Path(__file__).resolve().parents[2]
PACK = ROOT / 'harbor-common/src/main/resources/harbor-pack'
ART = PACK / 'assets/harbor/textures/font/story'
INK, CREAM, SUN, RED, SEA = '10182f', 'fff1be', 'ffbc55', 'e75353', '5de5cb'
# Night ink, zenith, horizon, water or floor, enamel.
PALETTE = {
    'fish':'08233d 148da5 58dcc9 0c4464 61f8cf',
    'history':'301d38 663959 ca7869 513044 f09d75',
    'available':'153147 2583a0 ffda86 287c85 ffe386',
    'completed':'401d36 983755 f8ae53 62324a ffcd64',
    'detail':'231f38 483758 a96765 643e4b ffb878',
    'preview':'172945 494a98 ff9d96 295886 95e8ff',
    'archive':'24213d 544778 b27684 372e57 bfa5ff',
    'requests':'332337 93555a e6a77a 634446 ffcc79',
    'offer':'311f3b 4c3457 cd7b80 773951 fb96a4',
    'daily':'1b393e 41afb4 fde89f 509477 fff373',
    'weekly':'151e42 202556 9164ae 343465 a4c6ff',
    'collect':'102745 226499 49b9bd 192f52 8bebff',
    'affinity':'38213f aa5174 ffb7a5 943f6a ff9aaf',
    'scores':'342139 8e4452 e7a657 662b3c ffdb70',
    'journal':'412335 815343 deb274 815040 ffd684',
    'board':'2c2531 743e39 ad6352 5c3436 ffbd56',
    'npc':'2d2245 744a91 ff9e80 4d3d6b ffa271',
    'airship':'183358 427dd1 ffe7b0 4160a1 ffcd72',
    'house':'132f35 72b9ba f9e59e 568660 aced8b',
    'friend':'202945 616cc1 f8a5aa 2b5e90 92dfec',
    'praise':'422248 ab547e fdb986 924667 ffd880',
    'rod':'101f3c 29316c 427db0 176182 65f6eb',
    'job':'261c42 403377 a064b8 554487 fbc268',
    'pet':'333143 7ac5af ffe6a3 90b55c ffc580',
    'mahjong':'182d36 225545 438c6c 216151 ffc274',
}


def scene(name):
    dark, sky, pale, floor, trim = PALETTE[name].split()
    c = Canvas(204,235,14,8)
    r,b,d,k = c.rect,c.box,c.dot,c.diamond
    rng = random.Random(name)
    ri = rng.randint
    def line(x,y,X,Y,color,w=1):
        n=max(abs(X-x),abs(Y-y),1)
        for i in range(n+1):
            r(round(x+(X-x)*i/n),round(y+(Y-y)*i/n),w,w,color)
    def slope(x,y,w,h,color):
        for j in range(h):
            a=round(w*j/h)
            r(x-a,y+j,2*a+1,1,color)
    def grad(y,Y,lo,hi):
        for j in range(y,Y):
            r(-6,j,188,1,mix(lo,hi,((j-y)//3)*3/(Y-y)))
    def starfield(n=46):
        for _ in range(n):
            x,y=ri(-3,178),ri(19,92)
            r(x,y,1,1,mix(trim,CREAM,ri(0,4)*.25))
        for _ in range(6): c.star(ri(1,175),ri(21,62),trim)
    def clouds(n=10):
        for _ in range(n):
            x,y=ri(1,166),ri(25,59)
            for j in range(3):
                b(x+ri(-8,8),y-j*2,ri(9,21),3,mix(pale,CREAM,.46),1)
    def hills(y=62):
        for i in range(3):
            co=mix(pale,dark,.32+i*.2)
            phase=ri(0,12)
            for x in range(-6,182,2):
                top=round(y+i*7+math.sin(x/10+phase)*4+math.cos(x/19+i)*6)
                r(x,top,2,90-top,co)
    def water(y=72):
        grad(y,126,floor,dark)
        for _ in range(110):
            x,j=ri(-5,175),ri(y,124)
            r(x,j,ri(1,10),1,mix(floor,trim,ri(1,5)*.09))
    def lantern(x,y):
        line(x,16,x,y,dark)
        b(x-6,y-2,13,18,dark,3)
        b(x-5,y-1,11,15,RED,2)
        b(x-3,y,7,12,SUN)
        r(x-1,y+1,3,9,CREAM)
        for t in [y-2,y+13]:r(x-4,t,9,2,'70403f')
        r(x,y+16,1,4,SUN)
        r(x-1,y+19,3,5,RED)
    def tree(x,y,h,color):
        r(x-1,y-h,3,h,dark)
        for i in range(3):
            slope(x,y-h+i*h//5,4+i*3,h//2,color)
    def roof(x,y,w,co):
        for i in range(9):
            a=w//2-8+i
            r(x-a,y+i,2*a,1,dark if i in (0,8) else co)
        r(x-w//2,y+7,w,1,mix(co,CREAM,.34))
    def home(x,y,w,co):
        b(x-w//2,y,w,22,dark)
        r(x-w//2+2,y+2,w-4,18,'db9962')
        r(x-3,y+9,6,13,dark)
        for j in [x-10,x+7]:
            r(j,y+8,5,7,dark)
            r(j+1,y+9,3,5,CREAM)
            r(j+2,y+9,1,5,'c5773f')
        r(x+6,y-10,5,12,dark)
        roof(x,y-5,w+8,co)
    def bloom(x,y,color):
        for dx,dy in [(-3,0),(3,0),(0,3),(0,-3)]:d(x+dx,y+dy,2,color)
        d(x,y,2,SUN)
        r(x,y-1,1,1,CREAM)
    def heart(x,y,color):
        for j,w in enumerate([3,5,6,6,6,5,4,3,2,1,0]):
            r(x-w,y+j,2*w+1,1,color)
        r(x-1,y,3,1,dark)
        r(x-4,y+2,2,2,CREAM)
    def book(x,y,w=16):
        for side in [-1,1]:
            for i in range(w):
                v=y+max(0,3-i//2)+i//10
                r(x+i*side,v,1,22,dark)
                r(x+i*side,v+1,1,18,'e5ad6a' if i<3 else CREAM)
                if 3<i<w-3:
                    for j in [5,8,11,14]:r(x+i*side,v+j,1,1,'ba8147')
        r(x,y+3,1,20,'925542')
        r(x+4,y+11,3,13,RED)
    def note(x,y,w=20,h=23):
        b(x-w//2+2,y+2,w,h,dark)
        b(x-w//2,y,w,h,'ce955d')
        b(x-w//2+1,y+1,w-2,h-3,CREAM)
        for j in range(y+6,y+h-5,4):r(x-w//2+3,j,w-7,1,'bd8155')
        d(x,y+1,2,RED)
        r(x-1,y,1,1,'ffffff')
    def envelope(x,y):
        b(x-12,y,25,17,dark)
        b(x-11,y+1,23,14,CREAM)
        for sign in [-1,1]:
            line(x+sign*10,y+2,x,y+10,'c68966',2)
        d(x,y+10,3,RED)
        r(x-1,y+9,2,1,SUN)
    def disc(x,y,n,co):
        for rad,col in [(n+3,dark),(n+2,trim),(n+1,'99534c'),(n,co)]:d(x,y,rad,col)
    def fish(x,y,co,sign=1):
        for j in range(7):r(x-sign*(12-j),y-5+j//2,1,11-j,co)
        b(x-6,y-5,17,11,co,4)
        b(x-4,y+2,12,3,CREAM,1)
        r(x-3,y-7,6,3,co)
        r(x+6*sign,y-2,2,2,dark)
        r(x-2,y-4,2,6,mix(co,CREAM,.6))
    def scroll(x,y):
        b(x-11,y,23,32,'ca9152')
        r(x-9,y+2,19,27,CREAM)
        for j in (y,y+28):
            b(x-14,j,29,5,dark,1)
            r(x-12,j+1,25,2,SUN)
        for i in range(4):r(x-6,y+9+i*3,12-i,1,'b1754b')
        d(x+5,y+23,3,RED)
    def trimwood(y=88):
        for j in range(y,126,8):
            r(-6,j,188,8,mix(floor,dark,.35))
            r(-6,j,188,1,dark)
            r(-6,j+1,188,1,mix(floor,pale,.4))
            for _ in range(11):r(ri(-5,172),j+ri(3,6),ri(3,10),1,floor)
    def clock(x,y):
        disc(x,y,13,CREAM)
        for i in range(12):
            a=i*math.pi/6
            d(x+round(11*math.cos(a)),y+round(11*math.sin(a)),1,'89534d')
        line(x,y,x+6,y+3,dark,2)
        line(x,y,x,y-8,dark,2)
        d(x,y,2,RED)
    def sail(x,y):
        line(x,y-26,x,y,dark,2)
        for j in range(18):
            r(x+3,y-22+j,j//2+1,1,CREAM)
            r(x-j//2-1,y-21+j,j//2+1,1,SUN)
        r(x+1,y-26,8,3,RED)
        for j in range(5):r(x-14+j,y+j,29-2*j,1,dark)
        r(x-11,y+1,23,1,'ab6343')
    def sparks(x,y):
        for i in range(12):
            a=math.pi*i/6
            line(x+round(7*math.cos(a)),y+round(7*math.sin(a)),
                 x+round(14*math.cos(a)),y+round(14*math.sin(a)),trim)
    grad(14,78,sky,pale)
    grad(78,126,floor,dark)

    if name=='fish':
        grad(15,126,sky,dark)
        for x in (17,47,112,157):
            for j in range(70):
                r(x-j//3,j+16,10-j//8,1,mix(sky,dark,j/88))
        for _ in range(28):
            x,y=ri(0,174),ri(25,115)
            d(x,y,2,'347a97');d(x,y,1,'145373');r(x,y-1,1,1,SEA)
        for x in [1,9,20,154,169,178]:
            co=ri(0,1) and 'ec7176' or '51d4ad'
            for j in range(ri(16,35)):
                X=x+round(math.sin(j/4)*2)
                r(X,120-j*2,3,4,co)
                if j%6==2:
                    line(X-5,114-j*2,X,120-j*2,co,2)
                    line(X+6,115-j*2,X,120-j*2,co,2)
        disc(88,62,28,'155275')
        d(88,62,25,'112f4b')
        for x in (68,108):
            for y in (42,82):d(x,y,2,SUN)
        fish(30,44,'ff885e');fish(142,55,'62d6d8',-1)
    elif name=='airship':
        clouds(17);hills(82)
        for x in (23,151):
            line(x-9,44,x-4,58,dark);line(x+10,44,x+4,58,dark)
            b(x-7,54,15,7,'814639');r(x-5,55,11,2,SUN)
            for rad,col in [(16,dark),(15,'d47550'),(12,CREAM),(8,RED),(4,'ffb34f')]:
                for i in range(-rad,rad+1):
                    h=int(11*math.sqrt(1-i*i/rad**2))
                    r(x+i,37-h,1,h*2+1,col)
            r(x-13,40,27,2,SUN)
        for i in range(32):
            x=26+i*4
            r(x,73+round(math.sin(i/6)*13),2,1,CREAM)
        for i in range(19):d(i*11,124,ri(8,15),mix(sky,'ffffff',.7))
    elif name in ('available','daily','house','pet','friend','preview'):
        sunx={'available':127,'daily':36,'house':110,'pet':51,'friend':141,'preview':27}[name]
        d(sunx,40,15,mix(pale,CREAM,.55));d(sunx,40,11,CREAM)
        clouds(7);hills()
        if name in ('house','pet','daily'):
            grad(74,128,floor,dark)
            for _ in range(80):
                x,y=ri(-6,181),ri(82,125)
                r(x,y,3,1,mix(floor,pale,.3))
            for x in [-2,7,161,175]:tree(x,84,ri(24,48),mix(floor,dark,.54))
        if name=='available':
            water()
            for x in (12,19,27):tree(x,70,ri(23,38),dark)
            r(32,42,4,39,'7b5140')
            for j in range(2):
                b(20,43+j*10,29,8,'965b3d')
                r(22,44+j*10,25,2,SUN)
                k(48-j*27,47+j*10,4,'945337')
            sail(137,75)
        elif name=='daily':
            home(134,52,30,RED)
            for x in (4,16,29,148,165,177):
                y=ri(82,112);r(x,y,2,126-y,'4f854a');bloom(x,y,CREAM)
            for x in (3,160):
                for i in range(5):
                    line(x+2*i,116,x+2*i+4,92+i,'e3be5c',2)
                    k(x+2*i+4,91+i,3,SUN)
        elif name=='house':
            home(35,48,36,'c75c40')
            for i in range(7):r(25+i*2,70+i*8,22+i,8,'d7ad77')
            for x in (0,122):
                for i in range(7):b(x+9*i,91,5,23,'f8dfaa')
                r(x,98,59,4,'c9905d')
            for x in (5,14,151,164,175):bloom(x,114,RED)
        elif name=='pet':
            b(128,52,32,27,'b5683e');roof(144,43,40,'de5948')
            b(136,60,16,20,dark,6)
            for x in (21,46,133,157):
                y=ri(89,115)
                d(x,y,4,CREAM)
                for i in (-1,0,1):d(x+i*5,y-6+abs(i),2,CREAM)
            for x in (17,161):
                for dx in (-6,6):slope(x+dx,37,5,9,'bb663f')
                b(x-10,43,21,15,'f9b65b',5)
                r(x-5,48,2,3,dark);r(x+4,48,2,3,dark)
                r(x-1,52,3,2,dark)
        elif name=='friend':
            water(73)
            for x in (24,150):
                r(x,48,5,48,'6b3635');b(x-10,35,26,20,dark,5)
                b(x-8,37,22,16,RED,4);r(x-5,41,16,3,dark)
                envelope(x+1,49)
            for i in range(29):
                r(30+i*4,40-round(math.sin(i/9)*14),2,1,CREAM)
            heart(88,98,'ff7396')
        else:
            water(72)
            for x in [8,166]:tree(x,88,54,dark)
            for x in [25,148]:
                for j in range(35):r(x-3-j//10,34+j,7+2*(j//10),1,RED if j//8%2 else CREAM)
                r(x-7,30,15,6,dark);r(x-3,23,7,7,SUN);slope(x,18,8,6,dark)
                for j in range(22):r(x+(j if x<80 else -j),25+j//3,2,j//3+2,'ffe4aa')
            sail(117,94)
    elif name in ('weekly','job','rod','archive'):
        grad(16,112,sky,floor);starfield(88)
        if name=='weekly':
            d(30,44,16,'ffe7a5');d(36,40,14,sky)
            for i in range(7):
                x=50+14*i;y=26+(i-3)**2
                d(x,y,4,CREAM);d(x+3-i,y,3,sky)
            clock(149,56)
            for x in range(-4,185,9):tree(x,123,ri(18,49),'191f43')
        elif name=='rod':
            water(79)
            for x in range(-3,181):
                r(x,46+int(8*math.sin(x/17)),1,4,'4272b0')
            line(9,107,28,44,SUN,3);line(28,44,49,27,'cc8979',2)
            line(49,27,54,76,'acd8d4');b(51,72,7,10,RED);r(51,76,7,3,CREAM)
            for x,y in [(141,43),(154,64),(125,102)]:k(x,y,7,SEA);k(x,y,4,'177694');c.star(x,y,CREAM)
            fish(147,99,'3adbdf')
        elif name=='job':
            for x,y in [(16,55),(43,32),(88,44),(129,30),(163,56)]:
                line(x,y,88,105,'a88bdb');disc(x,y,5,dark);c.star(x,y,SUN)
            for j in range(8):r(74-j*4,101+3*j,29+8*j,3,mix('a17fba',dark,j/8))
            for x in (0,163):
                r(x,47,13,78,'473963');r(x+2,47,3,75,'7f639c')
                for y in (42,109):b(x-3,y,19,5,SUN)
        else:
            for x in (6,32,123,149):
                r(x,23,23,100,dark)
                for j in range(4):
                    for v in range(4):r(x+v*5+2,30+j*23+ri(0,3),4,16,ri(0,1) and '916272' or '585093')
                    r(x,47+j*23,23,3,'be835e')
            clock(88,83)
            for x in (34,143):lantern(x,33)
    elif name=='collect':
        grad(16,126,'213657','217997')
        for x in (18,53,123,158):
            for j in (36,94):
                b(x-13,j-13,27,30,dark,5);b(x-11,j-11,23,26,'36a6b2',4)
                b(x-8,j-17,17,6,'c77e53')
                r(x-8,j-6,2,13,'99ffff')
                for _ in range(5):d(x+ri(-7,7),j+ri(-8,7),1,CREAM)
                fish(x,j+3,ri(0,1) and SUN or 'ff8978')
        for y in [51,109]:
            r(-5,y,187,6,dark);r(-5,y,187,2,'ac794c')
    elif name in ('praise','affinity'):
        if name=='affinity':
            grad(16,125,sky,floor)
            for x in (3,170):
                line(x,107,x+2,21,'51283e',5)
                for j in range(16):
                    u=x+ri(0,39)*(1 if x<50 else -1)
                    v=ri(17,51)
                    d(u,v,ri(6,12),'cd577d');d(u,v-4,7,'f6a0ae')
                    bloom(u,v,'ffccbb')
            for _ in range(55):r(ri(1,176),ri(25,119),2,2,'ffc0bf')
            heart(60,38,RED);heart(116,38,RED)
            for x in range(0,185,6):d(x,125,ri(5,13),'662e55')
        else:
            grad(16,126,sky,dark)
            for x in (21,152):
                sparks(x,46);heart(x,41,'ffd777')
                for j in range(5):b(x-17-j*2,99+j*5,35+j*4,5,'a74269')
            for _ in range(83):
                x=ri(-4,177);y=ri(17,122)
                r(x,y,ri(1,3),2,rng.choice([CREAM,SEA,SUN,RED]))
            for x in range(-5,179,12):
                y=22+int(5*math.sin(x/16))
                for j in range(7):r(x+j//2,y+j,9-j,1,trim if x%3 else RED)
    elif name in ('mahjong','scores','completed'):
        if name=='mahjong':
            grad(16,126,floor,'103f41')
            for x in (9,161):
                for dx in (-7,4):
                    for y in range(21,125,16):
                        b(x+dx,y,5,15,'589360',1);r(x+dx+1,y+1,1,13,'96bf65')
                        line(x+dx,y+5,x+dx+9,y-1,'b1b755',2)
            for x in (32,48,128,144):
                b(x-7,27,14,21,dark);b(x-6,28,12,17,CREAM)
                if x in (32,144):
                    k(x,36,4,RED);k(x,36,2,CREAM)
                else:
                    for j in (-3,3):d(x,36+j,2,'40846c')
            for y in (53,108):r(28,y,120,1,'729257')
        elif name=='scores':
            grad(16,126,'712542',dark)
            for x in (29,146):
                sparks(x,40)
                for j in range(14):
                    r(x-12+j//2,31+j,25-j,1,'f5b640')
                    r(x-9+j//2,31+j,3,1,CREAM)
                r(x-2,44,5,8,SUN);r(x-8,51,17,3,SUN)
            for x,y,col in [(88,70,SUN),(52,88,'aac3d1'),(124,88,'c97849')]:
                b(x-17,y,35,38,dark)
                r(x-15,y+1,31,33,mix(col,dark,.47))
                r(x-15,y+1,31,2,col)
            for x in (4,171):lantern(x,31)
        else:
            hills(80);water(86)
            for x in (20,56,118,152):sparks(x,ri(33,49))
            for i in range(18):
                x=i*11;y=ri(96,116)
                r(x,y,11,126-y,dark);slope(x+5,y-7,7,8,'7f3042')
                r(x+3,y+4,3,4,SUN)
            for x in (16,159):
                r(x,16,2,57,'672840');b(x-9,17,21,42,RED)
                k(x+1,59,10,RED);k(x+1,41,6,SUN);c.star(x+1,41,CREAM)
    elif name=='npc':
        hills(65)
        for x in (10,49,127,167):home(x,58,31,'403258')
        trimwood(83)
        for x in (11,163):
            r(x-5,18,10,102,'542d44');r(x-4,20,2,97,'a25448')
        for x in (19,43,132,156):lantern(x,ri(23,34))
        for i in range(17):r(i*11,16,10,7+(i%2)*3,'e59857' if i%2 else '982d44')
    else:
        trimwood(16)
        if name=='board':
            for x in [4,171]:
                r(x,17,6,109,'492b31');r(x,17,2,109,'ce7844')
            b(15,27,146,81,'402432',4);b(17,29,142,77,'ca8552')
            b(20,32,136,71,'99533b')
            for x,y in [(37,38),(61,42),(114,40),(138,38)]:note(x,y,18,23)
            for x in (33,144):lantern(x,19)
            for y in (69,98):r(26,y,124,2,'db9658')
        elif name=='requests':
            for x in (1,122):
                for j in range(3):
                    b(x,26+29*j,54,27,dark)
                    r(x+2,28+29*j,50,23,'a75848')
                    r(x+6,33+29*j,41,6,dark)
                    envelope(x+27,37+29*j)
            lantern(60,20);lantern(115,20)
        elif name=='offer':
            b(27,24,122,92,'b46753',6);b(30,26,116,87,'ffd789',6)
            b(33,29,110,81,'e7a666',4)
            for j in range(6):r(48,43+j*9,ri(63,84),2,'bc7953')
            for i in (41,135):
                r(i,26,2,85,'ca8954')
            disc(87,90,11,RED);k(87,90,5,CREAM)
            for x in (13,160):
                line(x-4,84,x+9,33,CREAM,2)
                for j in range(22):line(x+j//4,61-j,x+11+j//4,54-j,trim if j%3 else CREAM)
                b(x-6,82,13,14,dark)
        elif name=='journal':
            b(5,23,166,96,dark,6)
            for i in range(2):
                x=10+i*80
                b(x,27,77,86,'f4d498',5)
                for j in range(10):r(x+7,37+j*7,ri(38,64),1,'d5a469')
            r(86,29,5,83,'9b5540')
            r(109,24,9,33,RED);k(113,56,4,RED)
            for j in range(6):b(81,28+j*15,14,4,'a27545')
            for i in (21,151):d(i,95,8,'e3a96a');k(i,95,5,'9d5945')
        elif name=='detail':
            b(12,29,152,77,'e6ae6b',5)
            for i in range(47):
                x=ri(21,148);y=ri(36,90)
                b(x,y,ri(4,12),ri(3,9),'bb975b')
            for i in range(25):r(25+5*i,68+int(14*math.sin(i/4)),3,2,'963b39')
            for j in (25,103):b(5,j,166,8,'82452f');r(9,j,156,2,CREAM)
            disc(143,48,13,dark)
            line(136,55,150,41,RED,3);line(143,48,150,41,CREAM,3)
            for sign in [-1,1]:line(25,44+sign*6,37,44-sign*6,RED,3)
        elif name=='history':
            for j in range(4):
                for x in (11,137):
                    b(x,29+j*20,27,18,dark)
                    for t in range(4):r(x+5+t*5,30+j*20,1,16,'aa8353')
                    for t in range(4):b(x+3+t*5,32+j*20+t*2,5,7,SUN if t%2 else RED,1)
            book(88,82,38)
            for x in (18,156):lantern(x,17)
        else:
            raise ValueError(name)

    # Enamel border and inset inventory, with a palette taken from this scene.
    metal=mix(trim,'a05e39',.38)
    r(-7,-4,190,20,dark);r(-6,15,188,1,metal)
    r(-6,124,188,103,dark)
    for y in (124,126,217):r(-6,y,188,1,metal if y!=126 else INK)
    for x in (9,100):r(x,132,68,1,mix(dark,trim,.5))
    for x in (81,95,140,170):k(x,132 if x<100 else 6,1,trim)
    for x,y in [(88,132),(155,6)]:
        k(x,y,5,metal);k(x,y,4,trim);k(x,y,3,dark);k(x,y,2,trim);r(x-1,y-1,1,1,CREAM)
    for y in (148,166,184,206):
        for x in range(16,161,18):
            b(x-9,y-9,18,18,mix(dark,INK,.6),2)
            b(x-8,y-8,16,16,mix(dark,pale,.23 if y==206 else .14),1)
            r(x-7,y+7,14,1,metal if y==206 else mix(dark,trim,.34))
    for x in (-12,182):
        for i,col in enumerate([INK,metal,trim,metal,dark]):
            r(x+(i if x<0 else 5-i),-1,2,221,col)
    for i,col in enumerate([INK,metal,trim,metal,dark]):
        r(-7,-7+i,190,1,col);r(-7,224-i,190,1,col)
    for x in (-9,184):
        for y in (0,123,218):
            k(x,y,5,INK);k(x,y,4,metal);k(x,y,3,trim);k(x,y,2,dark);r(x,y,1,1,CREAM)
    return c.img


def socket(i):
    c=Canvas(18,18)
    edge,base=[('ffcf69','302843'),('8ac5c5','183046'),('dca772','3e293a')][i]
    c.box(0,0,18,18,INK,3)
    c.box(1,1,16,16,edge,2)
    c.box(2,2,14,14,base,2)
    c.rect(4,1,10,1,CREAM)
    c.rect(4,16,10,1,mix(edge,base,.45))
    return c.img


def build():
    source=ROOT/'harbor-core/src/main/java/wiki/creeper/harbor/core/gui/ChoiceMenu.java'
    codes=re.findall(r'^        ([A-Z_]+)[(]\s*([0-9]+),',source.read_text(),flags=re.M)
    order={int(code):key for key,code in codes}
    assert len(order)==len(codes)
    assert set(PALETTE)=={theme.lower() for theme in order.values()} and len(order)==len(PALETTE)
    ART.mkdir(parents=True,exist_ok=True)
    spaces={chr(0xe000):-22,chr(0xe001):-183}
    for col in range(9):
        spaces[chr(0xe010+col)]=col*18-1
        spaces[chr(0xe020+col)]=-18-col*18
    providers=[dict(type='space',advances=spaces)]
    for i,key in sorted(order.items()):
        name=key.lower()
        img=scene(name)
        assert any(row[-1]!=CLEAR for row in img)
        png(ART/(name+'.png'),img)
        providers.append(dict(type='bitmap',file='harbor:font/story/'+name+'.png',height=235,
                              ascent=21,chars=[chr(0xe100+i)]))
    png(ART/'sockets.png',[sum(parts,[]) for parts in zip(*(socket(i) for i in range(3)))])
    for row in range(6):
        providers.append(dict(type='bitmap',file='harbor:font/story/sockets.png',height=18,
                              ascent=-4-row*18,chars=[''.join(chr(0xe200+row*3+i) for i in range(3))]))
    target=PACK/'assets/harbor/font/story_panels.json'
    target.write_text(json.dumps(dict(providers=providers),indent=2)+'\n')
    index=PACK/'index.txt'
    lines=index.read_text().splitlines()
    extra=[p.relative_to(PACK).as_posix() for p in [target,*ART.glob('*.png')]]
    index.write_text(lines[0]+'\n'+'\n'.join(sorted(set(lines[1:]+extra)))+'\n')


if __name__=='__main__':
    build()
