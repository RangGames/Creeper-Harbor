#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:globals.glsl>

uniform sampler2D MainSampler;
uniform sampler2D MdsSampler;
uniform sampler2D MenuSampler;
layout(std140) uniform SamplerInfo { vec2 OutSize; vec2 MainSize; vec2 MdsSize; vec2 MenuSize; };
layout(location = 0) out vec4 fragColor;

// Pixel coordinates in a virtual 1000-unit-high harbour. Positive y points down.
vec3 ink;
float aa;
float seconds;
const vec3 ivory = vec3(1.0,0.965,0.84);
const vec3 foam = vec3(0.48,0.97,0.92);
const vec3 sun = vec3(1.0,0.77,0.36);
const vec3 deep = vec3(0.025,0.090,0.166);

int readByte(int i) {
    return int(texelFetch(MdsSampler,ivec2(i,0),0).r*255.0+0.5);
}
ivec4 groupAt(int i) {
    return ivec4(texelFetch(MdsSampler,ivec2(i,0),0)*255.0+0.5);
}
int stamp(ivec4 v){return v.x+256*v.y;}
int counter(int i) {
    ivec4 v=groupAt(i);
    return stamp(v)+v.z*65536+v.w*16777216;
}
float box(vec2 p, vec2 b, float radius) {
    vec2 d=abs(p)-b+radius;
    return min(max(d.x,d.y),0.0)+length(max(d,0.0))-radius;
}
void paint(float d, vec3 color) {
    ink=mix(ink,color,1.0-smoothstep(-aa,aa,d));
}
float noiseAt(vec2 p) {
    vec3 h=fract(vec3(p.xyx)*vec3(0.1031,0.1030,0.0973));
    h+=dot(h,h.yzx+33.33);
    return fract((h.x+h.y)*h.z);
}

// Each glyph has five columns of seven bits, most significant ink at the bottom.
// 0-9, A-Z.
const int face[180]=int[180](
62,65,65,65,62, 0,66,127,64,0, 98,81,73,73,70, 34,65,73,73,54,
24,20,18,127,16, 39,69,69,69,57, 62,73,73,73,50, 1,1,113,13,3,
54,73,73,73,54, 38,73,73,73,62,
126,9,9,9,126, 127,73,73,73,54, 62,65,65,65,34, 127,65,65,65,62,
127,73,73,73,65, 127,9,9,9,1, 62,65,73,73,122, 127,8,8,8,127,
0,65,127,65,0, 32,64,65,63,1, 127,8,20,34,65, 127,64,64,64,64,
127,2,12,2,127, 127,4,8,16,127, 62,65,65,65,62, 127,9,9,9,6,
62,65,81,33,94, 127,9,25,41,70, 38,73,73,73,50, 1,1,127,1,1,
63,64,64,64,63, 31,32,64,32,31, 127,32,24,32,127, 99,20,8,20,99,
3,4,120,4,3, 97,81,73,69,67);

// Resolve exact cell boundaries the same way on drivers that fuse multiply-adds.
// Snap only the bitmap glyph grid. Lane motion and hit timing stay continuous.
ivec2 gridCell(vec2 p){return ivec2(floor(p+0.0001));}
void glyph(ivec2 ij,int code,vec3 color) {
    if(ij.x<0||ij.x>=5||ij.y<0||ij.y>=7||code<0||code>=36)return;
    if((face[code*5+ij.x] & (1<<ij.y))!=0)ink=color;
}
void numberAt(vec2 p,int n,float size,vec3 color) {
    if(abs(p.y)>3.5*size+0.001)return;
    int count=1;
    for(int v=n;v>=10;v/=10)count++;
    ivec2 q=gridCell(p/size+vec2(float(count)*3.0-0.5,3.5));
    if(q.x<0||q.x>=count*6)return;
    int col=q.x/6;
    for(int i=col+1;i<count;i++)n/=10;
    glyph(ivec2(q.x%6,q.y),n%10,color);
}
void night(vec2 p) {
    float t=seconds;
    vec2 l=p-vec2(545,78);
    if(p.y>225.0) {
        float y=p.y-225.0;
        float wave=sin(p.x*0.021+t+y*0.076)+0.6*sin(p.x*0.035-t*1.4+y*0.055);
        float row=y+wave*(1.0+0.022*y);
        float light=noiseAt(floor(vec2((p.x+wave*8.0)/41.0,row/5.0)));
        ink=mix(vec3(0.055,0.40,0.51),deep,smoothstep(0.0,276.0,y));
        ink+=vec3(0.19,0.52,0.55)*smoothstep(0.7,1.0,light)*0.55;
        ink+=sun*exp(-abs(l.x+wave*20.0)/(18.0+0.24*y))*light*0.95;
        return;
    }
    float h=smoothstep(-490.0,225.0,p.y);
    ink=mix(vec3(0.033,0.064,0.16),vec3(0.11,0.49,0.59),h*h);
    vec2 moon=p-vec2(468,-348);
    ink+=vec3(0.12,0.28,0.29)*exp(-length(moon)*0.008);
    vec2 star=p/43.0;
    float seed=noiseAt(floor(star));
    vec2 sp=fract(star)-0.15-0.7*vec2(seed,fract(seed*31.0));
    if(seed>0.57)ink+=ivory*(0.55+0.34*sin(4.0*t+seed*68.0))*exp(-length(sp)*46.0);
    paint(length(moon)-43.0,ivory);
    float ridge=185.0+17.0*sin(p.x*0.024)+25.0*cos(p.x*0.011)+6.0*sin(p.x*0.073);
    paint(ridge-p.y,vec3(0.065,0.265,0.36));
    // The turning light, balcony, striped tower and lantern.
    if(l.x>0.0)ink+=sun*0.32*(1.0-smoothstep(0.0,16.0+0.18*l.x,abs(l.y+l.x*(0.32+0.22*sin(t)))));
    paint(box(l-vec2(0,81),vec2(17.0+0.07*max(0.0,l.y),63),2.0),mod(l.y,52.0)>26.0?ivory:vec3(0.94,0.31,0.24));
    paint(box(l,vec2(19,18),2.0),deep);
    paint(box(l,vec2(14,12),1.0),sun);
    paint(box(l-vec2(0,18),vec2(28,4),1.0),deep);
    paint(max(abs(l.x)*0.69-l.y-34.0,l.y+16.0),deep);
    ink+=sun*exp(-length(l)*0.056);
    paint(224.0-57.0*exp(-abs(l.x)*0.009)+6.0*cos(p.x*0.08)-p.y,deep);
}

const int letters[144]=int[144](29,18,13,14,11,14,10,29,22,24,24,23,21,18,29,-1,25,18,14,27,1,2,0,-1,11,25,22,28,-1,-1,-1,3,2,28,28,12,24,27,14,12,24,22,11,24,25,14,27,15,14,12,29,16,24,24,13,22,18,28,28,28,17,18,15,29,-1,-1,14,33,18,29,27,14,10,13,34,4,-1,20,14,34,-1,-1,-1,23,24,27,22,10,21,28,25,10,12,14,-1,-1,28,29,10,27,29,27,14,28,30,21,29,25,14,27,15,14,12,29,16,24,24,13,22,18,28,28,11,14,28,29,-1,12,24,22,11,24,28,25,10,12,14,-1,-1,27,14,29,27,34);
const vec3 lanes[4]=vec3[4](vec3(.37,.93,.86),vec3(.54,.71,1),vec3(1,.61,.76),vec3(1,.80,.42));
void label(vec2 p,float size,vec3 c,int start,int n){
    ivec2 q=gridCell(p/size+vec2(float(n)*3.-.5,0));
    if(q.y<0||q.y>=7||q.x<0||q.x>=n*6)return;
    int code=letters[start+q.x/6];
    glyph(ivec2(q.x%6,q.y),code,c);
}
float tip(vec2 p){
    return min(box(p+vec2(19,0),vec2(13,11),1.),max(-6.-p.x,(p.x+abs(p.y)*1.276-31.)*.62));
}
void arrow(vec2 p,int lane,bool outline){
    if(max(abs(p.x),abs(p.y))>51.)return;
    vec2 q=lane==0?-p:lane==1?p.yx:lane==2?-p.yx:p;
    vec3 c=lanes[lane];
    float d=tip(q);
    if(outline){paint(abs(d)-1.9,c);return;}
    ink+=.32*c*exp(-abs(d)*.13);
    paint(d+0.1,c);
    paint(tip(q/.67),ivory);
}
int pairAt(int at){return stamp(groupAt(at));}
void sprite(vec2 p,vec2 pos,vec2 src,vec2 size){
    vec2 q=p-pos;
    if(any(lessThan(q,vec2(0)))||any(greaterThanEqual(q,size)))return;
    vec4 v=textureLod(MenuSampler,(src+clamp(q,vec2(.5),size-.5))/vec2(1600,2048),0.);
    ink=mix(ink,v.rgb,v.a);
}
void selectSong(vec2 p,int track,int level){
    sprite(p,vec2(0),vec2(0),vec2(1152,648));
    numberAt(p-vec2(701,80),track+1,3.,foam);
    int row=int(floor((p.y-113.)/64.));
    if(row>=0&&row<5){
        int song=(track+16+row)%18;
        sprite(p,vec2(327,113+64*row),vec2(row==2?0:500,650+64*song),vec2(498,64));
    }
    sprite(p,vec2(425,440),vec2(0,1810+level*56),vec2(384,54));
    sprite(p,vec2(872,187),vec2(1340,110*track),vec2(249,108));
}
// Play one short burst per successful hit, using the same continuous clock as notes.
void strike(vec2 q,vec3 tint,int lane,float time){
    int a=176+3*lane;
    if(abs(q.y)>105.)return;
    ivec4 hit=groupAt(a);
    int kind=hit.z;
    if(kind==0)return;
    float t=max(0.,time-.01*float(stamp(hit)));
    float u=t/(kind==1?.46:.32);
    if(u>=1.)return;
    float fade=(1.-u)*(1.-u),r=length(q);
    vec3 light=mix(tint,ivory,.36);
    float radius=16.+34.*(1.-fade);
    ink+=tint*fade*(.83*exp(-r*.034)+.84*exp(-abs(q.y)*.22));
    ink+=light*(1.-u)*exp(-abs(r-radius)*.65);
    if(kind==1){
        ink+=ivory*fade*exp(-abs(r-radius+6.)*.77);
        for(int i=0;i<7;i++){
            float angle=2.4*float(i)+.45;
            vec2 d=vec2(cos(angle),sin(angle));
            vec2 s=abs(q-d*vec2(1.,1.05)*(20.+(1.-fade)*27.)+vec2(0,34.*u));
            float star=min(s.x+.19*s.y,s.y+.19*s.x);
            ink+=mix(tint,ivory,.66)*(1.-u)*(1.-smoothstep(.5,2.55,star));
        }
    }
}
void main(){
    float unit=min(OutSize.y/648.,OutSize.x/1152.);
    vec2 local=(gl_FragCoord.xy-.5*OutSize)*vec2(1,-1)/unit;
    aa=.69/(unit*.648);
    seconds=GameTime*1200.;
    vec2 p=local+vec2(576,324);
    int state=readByte(2);
    bool valid=readByte(0)==74;
    // The interior of an opaque lane hides the background, including during a flash.
    float laneX=414.+108.*clamp(floor((p.x-360.)/108.),0.,3.);
    bool covered=valid && state!=0 && abs(p.x-laneX)<52.-.69/unit && abs(p.y-292.5)<242.-.69/unit;
    if(!covered)night(local/.648);else ink=deep;
    if(!valid){fragColor=vec4(ink+.025*texture(MainSampler,gl_FragCoord.xy/OutSize).rgb,1);return;}
    aa=.69/unit;
    int track=readByte(26),level=readByte(27);
    if(state==0){selectSong(p,track,level);fragColor=vec4(ink,1);return;}
    float total=float(pairAt(24))*.01;
    vec3 clockRGB=texelFetch(MdsSampler,ivec2(341,0),0).rgb;
    float t=state==2?total:min(total,dot(round(clockRGB*255.),vec3(1,256,65536))*.0001);
    vec3 aqua=vec3(.46,1,.87);
    vec3 navy=vec3(.03,.09,.19);
    if(p.x<341.){
        label(p-vec2(171,86),9.0,aqua,0,4); label(p-vec2(171,163),9.0,ivory,4,4);
        float i=round((p.x-74.)/12.);
        if(i>=0.&&i<=16.){
            float h=4.+(1.+sin(i*1.6+t*6.))*7.+pow(clamp(1.-(t-.01*float(pairAt(284)))*3.,0.,1.),4.)*14.;
            paint(box(p-vec2(74.+i*12.,269.-h*.5),vec2(4,h*.5),2.),mod(i,3.)<.5?sun:aqua);
        }
        sprite(p,vec2(21,290),vec2(1010,650+42*track),vec2(300,40));
        sprite(p,vec2(21,337),vec2(500,1820+44*level),vec2(300,40));
        paint(box(p-vec2(171,401),vec2(111,4),4.),p.x<60.+222.*t/max(1.,total)?aqua:navy);
        numberAt(p-vec2(115,431),int(min(t,round(total))),2.,ivory);
        numberAt(p-vec2(221,431),int(round(total)),2.,ivory);
        paint(box(p-vec2(171,430),vec2(11,1),0.),aqua);
    }else if(p.x>811.){
        label(p-vec2(970,150),3.0,aqua,34,5);
        ivec2 digits=gridCell((p-vec2(865,183))/6.);
        if(digits.y>=0&&digits.y<7&&digits.x>=0&&digits.x<36){
            int score=max(0,counter(4));
            int col=digits.x/6;
            for(int i=col;i<5;i++)score/=10;
            glyph(ivec2(digits.x%6,digits.y),score%10,ivory);
        }
        label(p-vec2(970,251),3.0,aqua,39,5);
        numberAt(p-vec2(970,306),pairAt(8),6.,sun);
        int verdict=readByte(3);
        if(verdict>0){
            paint(box(p-vec2(970,498),vec2(115,31),15.),navy);
            vec3 rose=lanes[2];
            if(verdict==1)label(p-vec2(970,484),4.0,ivory,44,7);
            if(verdict==2)label(p-vec2(970,484),4.0,aqua,51,4);
            if(verdict==3)label(p-vec2(970,484),4.0,rose,55,4);
        }
        paint(box(p-vec2(968,587),vec2(84,21),10.),navy);
        label(p-vec2(968,580),2.0,ivory,59,11);
    }else{
        paint(box(p-vec2(576,324),vec2(234,305),24.),mix(ink,navy,.90));
        paint(abs(box(p-vec2(576,322),vec2(228,298),19.))-1.,vec3(.22,.39,.48));
        int lane=clamp(int((p.x-360.)/108.),0,3);
        float x=414.+float(lane)*108.;
        vec3 c=lanes[lane];
        float flash=float(readByte(16+lane))/23.;
        paint(box(p-vec2(x,292.5),vec2(52,252.5),10.),mix(lane%2==0?vec3(.067,.14,.24):vec3(.083,.16,.26),c,.4*flash));
        paint(box(p-vec2(x,41),vec2(49,2),2.),c);
        paint(box(p-vec2(x,579.5),vec2(27,23.5),8.),flash>0.?ivory:c);
        glyph(gridCell((p-vec2(x-10.,565))/4.),ivec4(10,28,32,13)[lane],navy);
        if(state==1){
            if(p.x>=360.&&p.x<792.&&p.y>=44.&&p.y<=544.){
                float speed=level==0?186.:level==1?216.:264.;
                float pos=t+(491.-p.y)/speed;
                int cell=int(floor((pos+.01)*10.));
                for(int j=-1;j<=0;j++){
                    int beat=pairAt(188+2*((cell+j+48)%48));
                    if(beat>0 && abs(pos-.01*float(beat))*speed<1.)ink+=vec3(.06,.1,.12);
                }
                if(abs(p.y-491.)<2.)ink=mix(ink,ivory,.45);
                arrow(p-vec2(x,491),lane,true);
                int idx=int(floor(pos*10.));
                for(int j=-2;j<=2;j++){
                    int a=32+3*((idx+j+48)%48);
                    ivec4 note=groupAt(a);
                    if(note.z==lane+1)
                        arrow(vec2(p.x-x,(float(stamp(note))*.01-pos)*speed),lane,false);
                }
            }
            if(abs(p.x-x)<53.)strike(p-vec2(x,491),c,lane,t);
            if(t<1.93)numberAt(p-vec2(576,441),4-int(t*2.),6.,sun);
        }else{
            paint(box(p-vec2(576,295),vec2(218,247),14.),navy);
            paint(box(p-vec2(576,464.5),vec2(162,32.5),12.),aqua);
            sprite(p,vec2(426,391),vec2(500,1970),vec2(300,40));
                vec3 rose=lanes[2];
                label(p-vec2(576,112),7.0,sun,101,6);
                label(p-vec2(524,225),4.0,aqua,107,7);numberAt(p-vec2(687,239),pairAt(12),4.,aqua);
                label(p-vec2(524,270),4.0,ivory,114,4);numberAt(p-vec2(687,284),pairAt(14),4.,ivory);
                label(p-vec2(524,315),4.0,rose,118,4);numberAt(p-vec2(687,329),pairAt(20),4.,rose);
                label(p-vec2(524,368),3.0,sun,122,10);numberAt(p-vec2(687,378),pairAt(10),3.,sun);
                label(p-vec2(576,450),4.0,navy,132,12);
        }
    }
    fragColor=vec4(ink,1);
}
