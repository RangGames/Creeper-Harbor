"""Build original slot-aligned piano panels and the client-only keystroke light."""
import json
import sys
from pathlib import Path
from marine import Canvas, CLEAR, png

PAPER, BRASS, AQUA, INK = 'fff1cd','eab766','80f5d5','101825'
FONT = dict(zip('0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ#+-',
    '75557 26227 71747 71717 55711 74717 74757 71111 75757 75717 '
    '25755 65656 34443 65556 74647 74644 34553 55755 72227 11152 '
    '55655 44447 57755 57775 25552 65644 25573 65655 34216 72222 '
    '55557 55552 55775 55255 55222 71247 57575 02720 00700'.split()))


def label(c,x,y,word,color):
    for letter in word:
        for dy,bits in enumerate(FONT.get(letter,'')):
            for dx in range(3):
                if int(bits)&(4>>dx):
                    c.rect(x+dx,y+dy,1,1,color)
        x+=4


# Seven-pixel capitals have an open counter and a separate octave subscript.
NOTES = {
    'C': [15,16,16,16,16,16,15],
    'D': [30,17,17,17,17,17,30],
    'E': [31,16,16,30,16,16,31],
    'F': [31,16,16,30,16,16,16],
    'G': [15,16,16,23,17,17,15],
    'A': [14,17,17,31,17,17,17],
    'B': [30,17,17,30,17,17,30],
}


def capital(c,x,y,letter,color):
    for dy,bits in enumerate(NOTES[letter]):
        for dx in range(5):
            if bits & (16>>dx):
                c.rect(x+dx,y+dy,1,1,color)


def keyboard():
    # Four rows: naturals, raised, and their lit variants.
    c=Canvas(8*22,4*26)
    for row in range(4):
        pressed=row>=2
        raised=row%2
        notes='C# D# F F# G# A# C C#' if raised else 'C D E F G A B C'
        for i,note in enumerate(notes.split()):
            x,y=i*22,row*26
            edge='98ffed' if pressed else 'dcac69'
            fill='75f6dc' if pressed else ('1b2e4a' if raised else 'fff1d6')
            ink='0c2031' if pressed or not raised else 'fff5dc'
            c.box(x,y,22,26,INK,3)
            c.box(x+1,y+1,20,24,edge,2)
            c.box(x+2,y+2,18,21,fill,2)
            c.box(x+4,y+3,14,8,INK,2)
            label(c,x+10,y+4,str(i+1),AQUA if pressed else PAPER)
            left=x+(6 if len(note)==2 else 9)
            capital(c,left,y+13,note[0],ink)
            if len(note)==2:
                label(c,x+13,y+12,'#',ink)
            if pressed:
                c.rect(x+5,y+23,12,2,'ffffff')
    return c.img


def key(c,x,y,n):
    note='C C# D D# E F F# G G# A A# B'.split()[n%12]
    sharp=len(note)==2
    accent=n%12==0
    c.box(x,y,16,17,'080f1b',2)
    c.box(x,y,16,16,'343356' if sharp else 'b58857',2)
    c.box(x,y,16,14,'52607e' if sharp else 'fffcdf',2)
    c.box(x+1,y+1,14,12,'192039' if sharp else 'f4e6c9',1)
    if accent:
        c.box(x+1,y+1,14,12,'a1eee2',1)
    c.rect(x+2,y+13,12,1,'354365' if sharp else 'dfc39c')
    c.rect(x+3,y,10,1,'9eaad5' if sharp else 'ffffff')
    ink='ffffff' if sharp else '081c31'
    capital(c,x+(1 if sharp else 3),y+3,note[0],ink)
    if sharp:
        label(c,x+7,y+2,'#',AQUA)
    label(c,x+(11 if sharp else 10),y+6,str(n//12-1),ink)
    if n==60:
        c.rect(x+4,y+11,8,2,'c13c27')


def panel(grand):
    h=222 if grand else 144
    c=Canvas(176,h)
    for inset,col in enumerate(['080d1a','a57643','f9d490','4b2d32','271c28','151b2b']):
        c.box(inset,inset,176-2*inset,h-2*inset,col,5 if inset<3 else 3)
    for y in range(19,h-8,4):
        c.rect(5,y,166,2,'201d31')
    for x in [6,169]:
        for y in [6,h-7]:
            c.diamond(x,y,2,BRASS)
            c.rect(x,y,1,1,PAPER)
    c.rect(9,15,158,2,'9f4046')
    for x in (12,121):
        for k in range(14):
            height=[1,2,4,3,1,3,2][k%7]
            c.rect(x+3*k,10-height,2,2*height-1,BRASS if k%3 else AQUA)
    label(c,59,7,'HARBOR   GRAND' if grand else 'HARBOR   STUDIO',PAPER)
    c.diamond(86,9,2,AQUA)
    if grand:
        c.box(7,126,162,12,'0c1523',3)
        label(c,13,129,'L NOTE   R MAJOR   SHIFT R MINOR',AQUA)
        c.star(158,131,BRASS)
        for i in range(88):
            row,col=divmod(i,9)
            y=18+18*row if row<6 else (140+18*(row-6) if row<9 else 198)
            key(c,8+18*col,y,21+i)
        for col,word in [(7,'P-'),(8,'F+')]:
            x=8+18*col
            c.box(x,198,16,16,BRASS,3)
            c.box(x+1,199,14,14,'3d2635',2)
            label(c,x+4,203,word,PAPER)
    else:
        for i in range(3):
            y=18+36*i
            label(c,12,y+6,'C'+str(i+3),BRASS)
            c.star(160,y+7,AQUA)
            for col,offset in enumerate([0,2,4,5,7,9,11]):
                key(c,26+18*col,y+18,48+i*12+offset)
            for col,offset in [(2,1),(3,3),(5,6),(6,8),(7,10)]:
                key(c,8+18*col,y,48+i*12+offset)
            for x in (16,160):
                c.rect(x-4,y+25,9,1,BRASS)
                c.diamond(x,y+25,2,PAPER)
        label(c,24,130,'L NOTE   R MAJOR   SHIFT R MINOR',AQUA)
    return c.img


def build(pack):
    root=pack/'assets/harbor'
    for directory in ['font','textures/font','textures/item/ui','items/ui','models/item/ui']:
        (root/directory).mkdir(parents=True,exist_ok=True)
    providers=[dict(type='space',advances={'\ue000':-8,'\ue003':-169})]
    for i,kind in enumerate(['studio','grand']):
        art=panel(i==1)
        path='font/concert_'+kind+'.png'
        png(root/('textures/'+path),art)
        providers.append(dict(type='bitmap',file='harbor:'+path,height=len(art),ascent=13,chars=[chr(0xe001+i)]))
    png(root/'textures/font/live_keys.png',keyboard())
    providers.append(dict(type='bitmap',file='harbor:font/live_keys.png',height=26,ascent=21,
                          chars=[''.join(chr(0xe100+r*8+i) for i in range(8)) for r in range(4)]))
    glow=Canvas(16,16)
    glow.box(0,0,16,16,'ffea87',2)
    glow.box(1,1,14,14,'50ffd8',2)
    glow.box(2,2,12,12,CLEAR,2)
    glow.rect(5,14,6,2,'ffffe7')
    png(root/'textures/item/ui/piano_light.png',glow.img)
    for name,data in [
        ('font/concert',dict(providers=providers)),
        ('items/ui/piano_light',dict(model=dict(type='minecraft:model',model='harbor:item/ui/piano_light'))),
        ('models/item/ui/piano_light',dict(parent='minecraft:item/generated',textures=dict(layer0='harbor:item/ui/piano_light')))]:
        (root/(name+'.json')).write_text(json.dumps(data,indent=2)+'\n')


if __name__=='__main__':
    build(Path(sys.argv[1]))
