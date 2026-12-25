"""Build the lava depot residents with the approved harbor head and body templates."""
from pathlib import Path
import sys
from npc_skins import CHARACTERS, build

def patch(face, x, y, *rows):
    return [('jacket',face,x,y+i,row) for i,row in enumerate(rows)]

def costume(base,ramp_hair,coat,trim,eyes,shirt,details,**opts):
    spec=CHARACTERS[base].copy()
    pal=spec['pal'].copy()
    for symbols,ramp in [('HhgDdL',ramp_hair),('NnMO',coat),('CcE',trim),('JI',eyes),('TtuU',shirt)]:
        pal.update(zip(symbols,ramp.split(),strict=True))
    pal.update(opts.pop('palette',{}))
    return dict(spec,**opts,pal=pal,details=details,flower=False,hairpin=False)

AMBER='e07a32 ffaf4a b14a24'
ASH='423b51 625977 332d43 282134'
CREAM='ffe7be fff4d8 f1be8d c38964'
TEAL='287c7c 43a297 1e595e 183848'
BRICK='a93536 d5513e 802632 562035'
SLATE='41445d 575d7b 34374c 24273b'
CAST={
    'signal':costume('seori','90302e c54d34 ed7941 672233 42182c 622033',BRICK,
        'ffc14c ffe18a d9822c','16585c 43b696',SLATE,
        patch('back',2,3,'.YY.','YccY','.yy.')+patch('front',0,6,'YY','yy'),
        hair='long',collar='scarf'),
    'smith':costume('bawi','a59387 cdbfb0 eddfc8 786967 524550 594648',ASH,
        AMBER,'824029 d67c3c','a54a31 d26b39 702f29 451e26',
        patch('front',0,8,'QQQYyQQQ')+patch('back',0,8,'QQQQQQQQ')+
        patch('front',5,3,'RRR','QrQ','QQQ'), hair='messy',stripes=False,
        palette={'B':'af9e8d','b':'deceb6','q':'756363','R':'915037','r':'bb7249','Q':'553137'}),
    'cook':costume('tackle_keeper','542933 7e3942 a74a46 3e1f2a 28182a 592132',
        'edb263 ffd790 c67a3d 92412f','bb4632 e26337 8e312c','6a372c d4884a',
        'bc4935 e75e40 8f2c2a 6a202b',patch('front',2,6,'OyyO','MnnM','MMMM')+
        patch('back',1,8,'CCYYCC','.c..c.'),hair='bun',stripes=False,strap='R'),
    'trade':costume('fish_market','293047 3a4c62 507689 1a2239 131830 3d2930',
        TEAL,'f39b4e ffd078 c86032','2b7284 68c2c0',CREAM,
        patch('front',0,7,'rrRRRrrR','QQQYyQQQ')+patch('front',2,3,'..cc','cCcE','.EE.')+
        patch('back',0,8,'QQQQQQQQ'),hair='tufted',beard=None,strap='R'),
    'tackle':costume('aquarium_keeper','e0a359 f8c373 ffde9d b8673d 884332 653137',
        '613441 844550 462433 36192a','67cdbc 9be7cb 299489','137576 5fd5b9',
        '42aba2 72d5c5 27787c 214e60',patch('front',5,7,'YYY','RrR','QQQ')+
        patch('back',2,5,'y..y','.YY.','y..y'),hair='bob',shorts=False,boot_ring=True),
    'scribe':costume('iseul','523c67 705280 986692 3c2a57 231d3c 4b2541',
        'ece1ca fff3db cbb699 9d7667','874965 c16a79 6a3455','603761 bc7292',
        '934768 ba6685 733152 4d243a',patch('front',0,5,'RRR','tTY','uuy')+
        patch('back',2,8,'RRRR','yYYy'),hair='long'),
    'wright':costume('reo','75452a 995734 c77b42 572e23 361f23 532427',
        '805134 a66f3b 603328 40232a','44828c 76bec1 285467','794324 d58a37',
        'dfbc83 f5d89d ba864a 925936',patch('front',5,3,'rr','RR')+
        patch('front',0,8,'RRRYYRRR','QQQyyQQQ')+patch('back',2,2,'t..t','.uu.','.uu.','u..u'),
        hair='short',gloves=True),
}

# Trouser, boot and cuff shades continue under the jacket overlay.
for role, trousers, boots in [
    ('signal','30334e 434b67 27273c 1e1d31','613438 874339 3b2530'),
    ('cook','664035 844637 562f2e 392231','683427 905135 482325'),
    ('smith','524352 6f5660 453744 362733','492931 774331 302127'),
    ('wright','424b61 58637c 373c51 282737','663624 935332 442421'),
    ('trade','473043 593d4c 351f33 28172a','353040 514458 251e30'),
    ('tackle','204952 336378 173541 132834','754030 965437 492534'),
]:
    look=CAST[role]
    look['pal'].update(zip("PpZzAaG",(trousers+' '+boots).split(),strict=True))
    look['boots']='boots'
    look['boot_ring']=False
CAST['wright']['cuffs']=False
CAST['signal']['details']+=patch('front',0,7,'RrRYYRrR','QQQyyQQQ')
CAST['smith']['details']+=patch('front',0,2,'rR....Rr','RY....YR','QR....RQ')
CAST['tackle']['details']+=patch('front',0,7,'RRRYYRRR','QQQyyQQQ')
CAST['cook']['details']+=patch('front',0,8,'CCMnnMCC','EEMMMMEE')
CAST['trade']['details']+=patch('front',0,0,'RR....RR','rR....Rr','nY....Yn')
CAST['wright']['details']+=patch('front',0,4,'Y....YY.','yy...MM.','Rr....rr','QRRRRRRQ')
CAST['signal']['details']+=patch('front',0,3,'M......M','Y......Y','M......M')

if __name__=='__main__':
    folder=Path(sys.argv[1])
    folder.mkdir(exist_ok=True,parents=True)
    for key,spec in CAST.items():
        build(spec,folder/('lava_'+key+'.png'))
