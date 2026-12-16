"""Pixel canvas, brass frame, inventory and nautical controls for the menu atlas."""
import json
import math
import random
import struct
import zlib
from functools import lru_cache

CLEAR = '00000000'
BLACK, EDGE, GOLD, HI, FOAM = '071322','583d36','e7ad60','ffdf9a','fff1cf'


@lru_cache(None)
def rgba(c):
    return bytes.fromhex(c+'ff' if len(c)==6 else c)


def png(path, pixels, scale=1):
    def chunk(name,data):
        return struct.pack('>I',len(data))+name+data+struct.pack('>I',zlib.crc32(name+data))
    hdr=struct.pack('>IIBBBBB',len(pixels[0])*scale,len(pixels)*scale,8,6,0,0,0)
    data=b''.join((b'\0'+b''.join(rgba(c)*scale for c in row))*scale for row in pixels)
    path.write_bytes(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',hdr)+chunk(b'IDAT',zlib.compress(data,9))+chunk(b'IEND',b''))


@lru_cache(65536)
def mix(a,b,t):
    return bytes(round(x+(y-x)*t) for x,y in zip(rgba(a)[:3],rgba(b)[:3])).hex()


class Canvas:
    def __init__(self,w,h,left=0,up=0):
        self.w,self.h,self.left,self.up=w,h,left,up
        self.img=[[CLEAR]*w for _ in range(h)]

    def rect(self,x,y,w,h,c):
        x,y=x+self.left,y+self.up
        l,r=max(x,0),min(x+w,self.w)
        if l>=r: return
        for j in range(max(0,y),min(self.h,y+h)):
            self.img[j][l:r]=[c]*(r-l)

    def box(self,x,y,w,h,c,r=2):
        for i in range(r):
            self.rect(x+r-i,y+i,w-2*(r-i),1,c)
            self.rect(x+r-i,y+h-i-1,w-2*(r-i),1,c)
        self.rect(x,y+r,w,h-2*r,c)

    def dot(self,x,y,r,c):
        for j in range(-r,r+1):
            k=math.isqrt(r*r-j*j)
            self.rect(x-k,y+j,2*k+1,1,c)

    def diamond(self,x,y,r,c):
        for i in range(-r,r+1):
            k=r-abs(i)
            self.rect(x-k,y+i,k*2+1,1,c)

    def star(self,x,y,c):
        self.rect(x-2,y,5,1,c)
        self.rect(x,y-3,1,7,c)
        self.rect(x,y,1,1,FOAM)

    def edge(self,y0,y1,shade):
        for x,dx in [(-12,1),(187,-1)]:
            for k,c in enumerate([BLACK,EDGE,GOLD,'b17749',BLACK,shade]):
                self.rect(x+k*dx,y0,1,y1-y0,c)

    def rivet(self,x,y):
        self.diamond(x,y,4,BLACK)
        self.diamond(x,y,3,GOLD)
        self.diamond(x,y,2,EDGE)
        self.diamond(x,y,1,HI)

    def inventory(self):
        r=self.rect
        self.box(-12,-6,200,105,BLACK,6)
        self.box(-11,-6,198,104,EDGE,5)
        self.box(-10,-6,196,103,GOLD,5)
        self.box(-9,-6,194,102,'192f43',5)
        self.box(-8,-6,192,101,'102237',5)
        self.edge(0,88,'31465a')
        for x in [-10,185]:
            self.rivet(x,6)
            self.rivet(x,88)
        for x in [-4,179]:
            for y in [20,36,52,80]:
                self.diamond(x,y,2,'40566c')
                self.diamond(x,y,1,'708391')
        for a,b in [(-6,76),(99,182)]:
            r(a,5,b-a,1,'7e6353')
            r(a,6,b-a,1,'29374a')
        self.diamond(88,5,4,GOLD)
        self.diamond(88,5,3,EDGE)
        self.diamond(88,5,2,'56e6cb')
        for x in [79,97]:self.diamond(x,5,1,HI)
        for y in [22,40,58,80]:
            for x in range(16,161,18):
                hot=y==80
                self.box(x-9,y-9,18,18,BLACK,2)
                self.box(x-8,y-8,16,16,'3f5261' if hot else '2f4355',1)
                r(x-7,y-8,14,1,'27384a' if hot else '203449')
                r(x-7,y+7,14,1,'8b7861' if hot else '425c6b')
        r(9,90,158,1,'986e49')
        self.rect(84,96,8,2,GOLD)
        return self.img

    def head(self,h,accent):
        r=self.rect
        self.box(-12,-7,200,h+17,BLACK,6)
        self.box(-11,-6,198,h+16,EDGE,6)
        self.box(-10,-5,196,h+15,GOLD,6)
        self.box(-9,-4,194,h+14,'142841',6)
        self.edge(1,h,'34576a')
        self.box(-7,-2,190,19,'102033',4)
        r(-3,16,182,1,'966a46')
        r(0,15,176,1,'3f4548')
        for x in [-10,185]:
            self.rivet(x,9)
        for x in [-1,176]:
            self.diamond(x,7,3,EDGE)
            self.diamond(x,7,2,GOLD)
            self.diamond(x,7,1,FOAM)
        for x in [145,165]:
            self.diamond(x,7,1,accent)
        for x in [149,161]:
            r(x,7,2,1,GOLD)
        self.diamond(155,7,5,'835841')
        self.diamond(155,7,4,HI)
        self.diamond(155,7,3,'122642')
        self.diamond(155,7,2,accent)
        r(154,6,2,1,FOAM)
        for x in [-5,170]:
            r(x,-3,11,1,HI)

    def reef(self,h,rng):
        r=self.rect
        for y in range(17,h):
            t=(y-17)//3*3/max(1,h-17)
            r(-6,y,188,1,mix('328f9a','092641',min(1,t*1.24)))
            for x,w in [(8,7),(22,3),(75,15),(101,4),(163,9),(181,3)]:
                r(x-(y-17)//3,y,w,1,mix('44a5ac','102d48',min(1,t*1.3)))
        for _ in range(20):
            x,y=rng.randrange(1,174),rng.randrange(17,h)
            r(x,y,1,1,'92ddd3')
        for side in [1,-1]:
            def xx(n):
                return n if side==1 else 175-n
            for j in range(4):
                x=xx(1+j*4)
                top=h-rng.randrange(19,46)
                for y in range(max(20,top),h):
                    u=x+round(2*math.sin(y*.3))
                    r(u,y,2,1,'0a5866')
                    if y%6==0:
                        self.box(u-2,y,5,4,'269386')
                        r(u-1,y,3,1,'58cbaa')
            for j in range(5):
                x=xx(j*4)
                self.dot(x,h-14,7,'13213f')
                self.dot(x,h-16,5,'304066')
            for j in [2,9,15]:
                x=xx(j)
                y=h-26-j//2
                for dx,n in [(0,12),(-3,8),(3,5)]:
                    r(x+dx,y-n,2,n,'e96565')
                    r(x+dx,y-n,2,2,'ffc08a')
                r(x-3,y-2,8,2,'f58976')
            for i in range(6):
                x=xx(rng.randrange(0,16))
                y=38+i*8+rng.randrange(5)
                if y>=h-32:break
                self.dot(x,y,2,'60bdc1')
                self.dot(x,y,1,'276a83')
                r(x-1,y-1,1,1,FOAM)

    def case(self,x,y,sea,accent):
        r=self.rect
        self.box(x-16,y-9,32,18,BLACK,3)
        self.box(x-15,y-8,30,16,'24566b' if sea else '593738',2)
        self.box(x-14,y-7,28,14,'183e55' if sea else '432d34',2)
        r(x-12,y-8,24,1,accent)
        r(x-11,y-7,6,1,mix(accent,FOAM,.3))
        r(x-11,y+6,22,1,'31637a' if sea else '7f514b')
        r(x+12,y+4,1,2,accent)
        r(x-13,y-5,1,2,accent)


def icons(pack):
    root=pack/'assets/harbor'
    for key in ['undiscovered','pearl_lit','pearl_next','pearl_dim','reef_filter','reef_chest','reef_book','reef_log','reef_shell']:
        a=Canvas(16,16)
        r=a.rect
        if key=='undiscovered':
            for j,line in enumerate(['.###.','##.##','...##','..##.','.##..','.....','.##..']):
                for i,ch in enumerate(line):
                    if ch=='#':r(6+i,4+j,1,1,'75a6b7')
        elif key.startswith('pearl'):
            tone={'pearl_lit':'66f7c3','pearl_next':'ffce6d','pearl_dim':'496779'}[key]
            for size,c in [(5,BLACK),(4,tone),(3,mix(tone,BLACK,.5)),(2,tone)]:a.dot(8,8,size,c)
            r(6,6,2,1,FOAM if key!='pearl_dim' else '89a2ae')
            if key=='pearl_next':a.star(12,4,HI)
        elif key=='reef_filter':
            for y,k in [(4,6),(8,10),(12,5)]:
                r(2,y,13,2,BLACK)
                r(2,y,12,1,HI)
                a.dot(k,y,2,BLACK)
                a.dot(k,y,1,'67eedb')
        elif key=='reef_shell':
            for x in [3,6,9,12]:
                a.dot(x,7 if x in [3,12] else 5,3,BLACK)
                a.dot(x,7 if x in [3,12] else 5,2,'e88983')
            for i in range(6):
                r(1+i,7+i,14-2*i,1,'ffb486')
            a.dot(8,9,4,'aa505c')
            a.dot(8,9,3,'73e3de')
            a.dot(7,8,1,FOAM)
        elif key=='reef_chest':
            a.box(1,3,14,11,BLACK)
            a.box(2,4,12,9,'9f5745',1)
            r(3,5,10,2,'e3955f')
            for x in [3,11]:r(x,4,2,9,GOLD)
            r(2,8,12,1,BLACK)
            a.box(6,7,4,4,HI,1)
            r(7,8,2,2,'24747e')
        else:
            a.box(2,1,12,14,BLACK)
            a.box(3,2,10,12,'337487' if key=='reef_book' else 'ba6b45',1)
            r(4,2,1,11,HI)
            r(5,12,8,1,FOAM)
            if key=='reef_book':
                a.diamond(9,7,3,HI)
                a.diamond(9,7,1,'50ded1')
            else:
                for y in [4,6,8]:r(6,y,5,1,FOAM)
        ref='harbor:item/ui/'+key
        png(root/('textures/item/ui/'+key+'.png'),a.img)
        (root/('items/ui/'+key+'.json')).write_text(json.dumps({'model':{'type':'minecraft:model','model':ref}},indent=2)+'\n')
        (root/('models/item/ui/'+key+'.json')).write_text(json.dumps({'parent':'minecraft:item/generated','textures':{'layer0':ref}},indent=2)+'\n')
