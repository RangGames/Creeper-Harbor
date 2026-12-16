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

def food(key,kind,idx):
    c=Canvas(32,32)
    b,r,d=c.box,c.rect,c.dot
    meat=['ec7645','fea447','ffc360','d75c38','a44d50','f49074'][idx%6]
    rim=['379798','be5734','3d6183','a96032','68824d'][idx%5]
    if kind in ('boil','brew'):
        b(5,15,22,14,ink,6);b(6,16,20,11,rim,5)
        r(9,21,14,2,cream);r(10,26,12,2,ink)
        if kind=='brew':
            b(22,12,9,10,ink,3);b(22,13,7,7,gold,2);b(23,15,4,4,CLEAR,1)
        b(3,10,25,11,ink,4);b(4,11,23,9,cream,4);b(6,12,19,7,meat,3)
        for x in (10,15,20):
            d(x,14+(idx+x)%3,2,herb if (x+idx)%2 else eggs)
            r(x-1,13+(idx+x)%3,2,1,cream)
        for x in [10,17]:
            r(x,6,2,4,cream);r(x+2,3,2,4,cream)
    else:
        b(1,11,30,17,ink,7);b(2,12,28,14,rim,6);b(3,12,26,12,cream,5)
        b(5,14,22,8,'d5a766',3)
        if kind in ('cut','fry','smoke'):
            for i in range(3):
                x=6+6*i;y=8+i%2*3
                b(x,y,8,13,ink,2);b(x+1,y+1,6,11,meat,2)
                for j in range(3):
                    r(x+2,y+3+3*j,4,1,eggs if kind=='fry' else cream)
                    if kind=='fry':d(x+1+j,y+1,1,gold)
                if kind=='smoke':r(x+1,y+2,1,8,'864630')
        else:
            b(5,9,19,13,ink,5);b(6,10,17,11,meat,4)
            for j in range(3):
                r(12+j*4,12,2,4,'873a2b');r(11+j*4,16,2,2,'873a2b')
            for i in range(5):r(22+i,15-i,1,1+2*i,'8f4630')
            d(9,14,1,ink);r(8,12,1,1,cream);r(10,19,10,1,eggs)
        d(23,21,3,'f1c634');d(23,21,2,cream)
        b(19,21,4,3,herb,1);b(17,19,4,3,'44864b',1)
    # Dish-specific silhouettes and garnishes
    if key=='salt_mackerel':
        b(5,9,18,12,ink,5);b(6,10,16,10,'bacacd',4)
        b(7,10,14,5,'39839e',2);r(9,13,2,2,ink)
        for x in [12,15,18]:r(x,11,1,5,'19527b')
        for x in [8,13,18]:d(x,17,1,'ffffff')
    if key in ['dock_skewer','reef_octopus']:
        b(3,8,26,15,cream,5)
        for i in range(2):
            a=10+9*i
            r(a,5,2,23,ink);r(a,7,1,20,gold)
            if key=='dock_skewer':
                b(a-4,8,10,11,ink,3);b(a-3,9,8,9,'fff9d3',2)
                for z in [11,14,17]:r(a-3,z,8,1,'b4573e')
                for z in [-3,0,3]:r(a+z,19,2,4,'ed8a53')
            else:
                b(a-3,6,7,14,ink,3);b(a-2,7,5,12,'b94f66',2)
                for z in range(10,23,4):d(a+2,z,2,'e68777');d(a+2,z,1,cream)
    if key=='crab_pot':
        for x in (2,23):
            d(x+3,9,4,ink);d(x+3,9,3,'f45025')
            r(x+3,5,2,4,CLEAR)
            r(x+2,13,3,4,'ec6c38')
        b(7,8,18,10,ink,4);b(8,9,16,8,'ec5134',4)
        r(12,10,7,1,'ffbb64')
        for x in (11,19):r(x,7,2,2,ink)
    if key=='fried_shrimp':
        for x in [7,13,19]:
            b(x,8,7,12,'b84d29',3);b(x+1,10,5,10,'ffbc44',2)
            r(x,5,3,5,'f85638');r(x+5,4,2,5,'ef4629')
            r(x+2,12,2,5,eggs)
    if key in ['ink_fritter','sweet_crisp','cinder_crisp']:
        for j,(x,y) in enumerate([(9,17),(16,17),(23,16),(13,11),(20,10)]):
            d(x,y,5,ink);d(x,y,4,{'ink_fritter':'484055','sweet_crisp':'c26228','cinder_crisp':'f3671e'}[key])
            r(x-2,y-2,3,1,cream);r(x+1,y+2,1,1,gold)
    if key in ['star_slice','sashimi_platter','island_sashimi','bay_slices','snapper_slices']:
        a={'star_slice':['bf8bed','7868d3','b0c4ef'],'sashimi_platter':['ed6c47','ffab62','f8ccb1'],
           'island_sashimi':['5cbab2','6da3c6','2d829e'],'bay_slices':['9ba8b5','77a4b0','9ba8b5'],
           'snapper_slices':['eb5d61','f07e74','f28b7a']}[key]
        for i in range(3):
            x=6+6*i
            b(x,9+i,8,12,ink,2);b(x+1,10+i,6,8,a[i],2)
            for j in range(3):r(x+2+j,12+i+j,2,1,'fffacd')
            r(x+1,18+i,6,2,cream)
    if key in ['smoked_salmon','salmon_pot','river_soup','abyss_pot','spicy_stew','fjord_soup']:
        chunks={'smoked_salmon':'f97e50','salmon_pot':'ff884d','river_soup':'95bd64','abyss_pot':'caa4eb','spicy_stew':'ec381c','fjord_soup':'ffefd2'}
        for x,y in [(8,14),(13,10),(18,13)]:
            b(x,y,6,5,ink,1);b(x+1,y,5,4,chunks[key],1);r(x+2,y+1,2,1,'fff6c7')
        r(13,8,2,4,herb);r(16,7,2,4,'89c148')
    if key in ['lucky_tea','void_stock','eel_tea','anchovy_broth']:
        tint={'lucky_tea':'9bd961','void_stock':'ae7ae3','eel_tea':'aa5e33','anchovy_broth':'ffc165'}[key]
        b(5,12,20,7,tint,3);r(9,13,7,1,cream);r(18,16,3,1,cream)
        if key=='lucky_tea':b(17,9,6,5,'478135',2);r(18,10,3,1,herb)
    if key in ['basalt_steak','sable_grill','trout_roast']:
        shade={'basalt_steak':'9b3940','sable_grill':'f0be8e','trout_roast':'d58855'}[key]
        b(6,9,21,13,ink,4);b(7,10,19,10,shade,4)
        for x in [12,16,20]:
            for i in range(6):r(x-i//2,12+i,2,1,'733327')
        if key=='trout_roast':
            r(21,8,3,5,cream);b(18,5,9,5,'aa462b',2);r(20,6,2,1,cream)
    if 'star' in key or 'lucky' in key or 'void' in key:
        c.diamond(24,6,3,'ffe565');c.diamond(24,6,1,'ffffff')
    return c.img

recipes=[]
inside=False
for row in (ROOT/'content/balance.yml').read_text().splitlines():
    if row=='kitchen:':inside=True
    elif inside and row and not row.startswith(' '):break
    elif inside and '{method: ' in row:
        recipes.append((row.strip().split(':')[0],row.split('{method: ')[1].split(',')[0]))
for i,(key,method) in enumerate(recipes):
    png(PACK/f'textures/item/food/{key}.png',food(key,method,i))
    save(f'items/food/{key}.json',{'model':{'type':'minecraft:model','model':'harbor:item/food/'+key}})
    save(f'models/item/food/{key}.json',{'parent':'minecraft:item/generated','textures':{'layer0':'harbor:item/food/'+key}})
providers=[{'type':'space','advances':{'\ue000':-16,'\ue003':-177}}]
for n in range(2):
    name=['cookbook','pantry'][n]
    png(PACK/f'textures/font/{name}.png',panel(n))
    providers.append({'type':'bitmap','file':f'harbor:font/{name}.png','height':234,'ascent':21,'chars':[chr(0xe001+n)]})
save('font/kitchen.json',{'providers':providers})
