"""Build the stove pack into a server pack directory. Run: python kitchen.py <pack>."""
from pathlib import Path
import json
import sys
from marine import Canvas, png, CLEAR, mix

ROOT = Path(__file__).resolve().parents[2]
PACK = Path(sys.argv[1]) / 'assets/harbor'
for folder in ['font','textures/font','textures/item/food','models/item/food','items/food']:
    (PACK/folder).mkdir(parents=True,exist_ok=True)

def save(path, data):
    (PACK/path).write_text(json.dumps(data,indent=2)+'\n')

ink='331e28'
gold='eda64d'
cream='ffedbd'
herb='8bb753'
red='c74937'
jade='277773'
pot='354351'
eggs='fff399'

def panel(prep):
    c=Canvas(192,234,8,8)
    b,r,d=c.box,c.rect,c.dot
    for a,col in enumerate([ink,'945136',gold,'612f27','281d2b']):
        b(-8+a,-8+a,192-2*a,234-2*a,col,6)
    for i in range(12):
        r(-3,2+10*i,182,9,['784331','6c392e','753c2c'][i%3])
        for j in range(4):
            r((i*83+j*41)%145,4+10*i+j,14,1,'854d33')
    for x in [-5,180]:
        for y in [4,118,216]:
            d(x,y,2,ink);d(x,y,1,gold)
    # Cream bakery awning and copper title plate
    for x in range(0,176,11):
        b(x,-4,11,21,ink,2)
        b(x,-4,11,19,red if x%22 else cream,2)
    b(3,2,170,13,ink,3);b(4,1,168,13,cream,2)
    for i in range(3):
        d(156+i*5,7,2,red if i!=1 else gold)
        r(156+i*5,4,2,1,herb)
    # Top shelf with a skillet, hanging herbs and spice jars
    for x in (10,39,119,144):
        r(x,16,14,1,ink)
        for i in range(3):
            u=x+i*5
            r(u,17,1,4,gold)
            b(u-1,20,4,6+i,ink,1)
            r(u,20,2,5+i,[herb,red,gold][i])
            r(u-1,20,4,1,'53894f')
    for x in (29,57,110,161):
        b(x-4,22,9,10,ink,2);b(x-3,23,7,7,jade if x%2 else red,2)
        r(x-2,20,5,2,gold);r(x-2,24,1,3,cream)
    r(0,32,176,2,'47212a')
    r(0,32,176,1,'bc794a')
    d(88,25,12,ink);d(88,25,11,gold);d(88,25,10,'174746')
    if not prep:
        for x in (6,131):
            b(x,37,39,68,ink,4);b(x+1,38,37,65,'ad6642',3);b(x+2,39,35,63,'e3ad70',3)
            for y in range(42,101,6):r(x+4,y,30,1,'d69862')
        # A copper pot over a small fire, steam curls and a pepper mill
        for x in (16,23,30):
            r(x,50+(x%3),2,6,cream);r(x+2,47+x%3,2,4,cream)
        b(9,65,33,6,ink,2);b(12,61,27,20,ink,4);b(14,63,23,15,'ab4932',4)
        r(15,65,21,2,'f78f40');r(16,68,2,6,'ed904c')
        b(10,58,30,5,ink,2);r(12,59,26,2,gold);b(22,55,7,4,ink,1)
        for x in (15,21,27,33):
            b(x,83,5,8,red,2);r(x+1,85,3,4,'ffba40')
        r(12,91,27,3,ink)
        # Cutting board, fish and garnish
        b(137,49,27,39,ink,4);b(138,50,25,37,'bb7145',3)
        b(146,44,10,9,ink,2);r(148,45,6,7,'bb7145')
        for y in range(56,85,5):r(142,y,18,1,'965539')
        b(144,54,13,21,ink,5);b(145,55,11,18,'5fb2a1',4)
        r(147,56,4,14,'b2f2c4');r(148,59,2,2,ink)
        for y in range(6):r(150-y,73+y,1+2*y,1,jade)
        d(158,81,4,'ffe867');d(158,81,2,cream)
        b(42,34,92,57,ink,4)
        for x in range(50,127,18):
            b(x-6,95,15,2,'a96d44',1)
        for x in [73,88,103]:
            c.diamond(x,98,3,gold)
            c.diamond(x,98,1,cream)
    else:
        b(3,34,170,75,'40252c',3)
    for y in ([44,62,80,98] if prep else [44,62,80]):
        for x in (range(16,161,18) if prep else range(52,125,18)):
            b(x-9,y-9,18,18,'693e36' if prep else 'c58448',2)
            b(x-8,y-8,16,16,'382832' if prep else '214042',2)
            r(x-6,y-8,12,1,'1d1d29')
    r(0,107,176,17,'293a40')
    for x in ([16,52,88,124,160] if prep else [16,88,124,160]):
        b(x-9,107,18,18,ink,3);b(x-8,108,16,16,'966144' if x!=88 else jade,2)
    # Inventory with hotbar in warm oak
    b(-3,126,182,95,ink,4);b(-2,127,180,93,'513338',3)
    for y in (139,211):r(5,y-4,166,1,'754639')
    for y in [148,166,184,206]:
        for x in range(16,161,18):
            b(x-9,y-9,18,18,'2d2029',2)
            b(x-8,y-8,16,16,'83503b' if y==206 else '634039',1)
            r(x-6,y+7,12,1,'c38455')
    for x in range(18,170,20):r(x,132,12,1,'a97653')
    c.diamond(88,132,4,gold);c.diamond(88,132,2,jade)
    r(183,115,1,1,gold)
    return c.img

recipes=[]
inside=False
for row in (ROOT/'content/balance.yml').read_text().splitlines():
    if row=='kitchen:':inside=True
    elif inside and row and not row.startswith(' '):break
    elif inside and '{method: ' in row:
        recipes.append((row.strip().split(':')[0],row.split('{method: ')[1].split(',')[0]))
# Preserve the hand-authored icons, supplied separately in the server pack.
for key, _ in recipes:
    icon = PACK / f'textures/item/food/{key}.png'
    if not icon.is_file():
        raise FileNotFoundError(f'Place the approved kitchen icon in the pack first: {icon}')
    save(f'items/food/{key}.json',{'model':{'type':'minecraft:model','model':'harbor:item/food/'+key}})
    save(f'models/item/food/{key}.json',{'parent':'minecraft:item/generated','textures':{'layer0':'harbor:item/food/'+key}})
providers=[{'type':'space','advances':{'\ue000':-16,'\ue003':-177}}]
for n in range(2):
    name=['cookbook','pantry'][n]
    png(PACK/f'textures/font/{name}.png',panel(n))
    providers.append({'type':'bitmap','file':f'harbor:font/{name}.png','height':234,'ascent':21,'chars':[chr(0xe001+n)]})
save('font/kitchen.json',{'providers':providers})
