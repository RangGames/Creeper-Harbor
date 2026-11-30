import zlib, struct
def read(path):
    data=open(path,'rb').read(); pos=8; idat=b''; plte=None; trns=None
    while pos<len(data):
        ln=struct.unpack('>I',data[pos:pos+4])[0]; t=data[pos+4:pos+8]; c=data[pos+8:pos+8+ln]; pos+=12+ln
        if t==b'IHDR': w,h,bd,ct,_,_,il=struct.unpack('>IIBBBBB',c)
        elif t==b'PLTE': plte=[tuple(c[i:i+3]) for i in range(0,len(c),3)]
        elif t==b'tRNS': trns=list(c)
        elif t==b'IDAT': idat+=c
    raw=zlib.decompress(idat)
    ch={0:1,2:3,3:1,4:2,6:4}[ct]; bpp_bits=ch*bd; stride=(w*bpp_bits+7)//8; bpp=max(1,bpp_bits//8)
    rows=[]; prev=bytearray(stride); i=0
    for y in range(h):
        f=raw[i]; i+=1; line=bytearray(raw[i:i+stride]); i+=stride
        for x in range(stride):
            a=line[x-bpp] if x>=bpp else 0; b=prev[x]; cc=prev[x-bpp] if x>=bpp else 0
            if f==1: line[x]=(line[x]+a)&255
            elif f==2: line[x]=(line[x]+b)&255
            elif f==3: line[x]=(line[x]+(a+b)//2)&255
            elif f==4:
                p=a+b-cc; pa,pb,pc=abs(p-a),abs(p-b),abs(p-cc)
                line[x]=(line[x]+(a if pa<=pb and pa<=pc else b if pb<=pc else cc))&255
        rows.append(bytes(line)); prev=line
    px=[]
    for y in range(h):
        r=rows[y]; row=[]
        for x in range(w):
            if ct==3:
                if bd==8: idx=r[x]
                else:
                    per=8//bd; byte=r[x//per]; sh=8-bd*(x%per+1); idx=(byte>>sh)&((1<<bd)-1)
                rgb=plte[idx]; a=trns[idx] if trns and idx<len(trns) else 255; row.append(rgb+(a,))
            elif ct==6: row.append(tuple(r[x*4:x*4+4]))
            elif ct==2: row.append(tuple(r[x*3:x*3+3])+(255,))
            elif ct==4: row.append((r[x*2],)*3+(r[x*2+1],))
            else: row.append((r[x],)*3+(255,))
        px.append(row)
    return w,h,px
def write(path,w,h,px):
    raw=b''.join(b'\0'+b''.join(bytes(p) for p in row) for row in px)
    def chunk(t,d): return struct.pack('>I',len(d))+t+d+struct.pack('>I',zlib.crc32(t+d)&0xffffffff)
    open(path,'wb').write(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',w,h,8,6,0,0,0))+chunk(b'IDAT',zlib.compress(raw,9))+chunk(b'IEND',b''))
