#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:globals.glsl>

uniform sampler2D MainSampler;
uniform sampler2D MdsSampler;
layout(std140) uniform SamplerInfo { vec2 OutSize; vec2 MainSize; vec2 MdsSize; };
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
int counter(int i) {
    return readByte(i) + readByte(i+1)*256 + readByte(i+2)*65536 + readByte(i+3)*16777216;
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

void glyph(vec2 p,int code,vec3 color) {
    ivec2 ij=ivec2(floor(p));
    if(ij.x<0||ij.x>=5||ij.y<0||ij.y>=7)return;
    if((face[code*5+ij.x] & (1<<ij.y))!=0)ink=color;
}
void numberAt(vec2 p,int n,float size,vec3 color) {
    if(abs(p.y)>3.5*size)return;
    int count=1;
    for(int v=n;v>=10;v/=10)count++;
    vec2 q=p/size+vec2(float(count)*3.0-0.5,3.5);
    int col=int(floor(q.x/6.0));
    if(col<0||col>=count)return;
    for(int i=col+1;i<count;i++)n/=10;
    glyph(vec2(mod(q.x,6.0),q.y),n%10,color);
}
void word(vec2 p,ivec4 codes,int last,float size,vec3 c) {
    vec2 q=p/size+vec2(last<0?13.0:16.5,3.5);
    if(q.y<0.0||q.y>=7.0||q.x<0.0)return;
    int k=int(q.x/7.0);
    if(k>4 || (k==4 && last<0))return;
    glyph(vec2(mod(q.x,7.0),q.y),k==4?last:codes[min(3,k)],c);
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

const vec3 gems[12]=vec3[12](
vec3(0.0),vec3(0.78,0.97,0.90),vec3(0.39,0.91,0.87),vec3(0.25,0.74,0.98),
vec3(0.37,0.48,0.96),vec3(0.62,0.40,0.95),vec3(0.88,0.35,0.72),
vec3(0.99,0.39,0.40),vec3(1.0,0.57,0.24),vec3(1.0,0.76,0.22),
vec3(1.0,0.88,0.44),vec3(1.0,0.96,0.72));

vec2 centre(int i){return (vec2(i%4,i/4)-1.5)*127.0;}
void gem(vec2 p,int k,float scale,float flash){
    if(k<1 || scale<0.01)return;
    p/=scale;
    if(max(abs(p.x),abs(p.y))>63.0)return;
    vec3 c=gems[min(11,k)];
    float d=box(p,vec2(58,56),13.0);
    paint(box(p-vec2(0,4),vec2(58,56),13.0),c*0.53);
    paint(d,mix(c,ivory,0.45));
    paint(d+1.8,c*(0.98-p.y*0.0015)+flash*0.22);
    if(d<0.0){
        float shine=p.x+0.45*p.y-mod(seconds*140.0,480.0)+240.0;
        if(k>=8)ink+=vec3(0.18)*exp(-abs(shine)*0.055);
        int value=1<<min(17,k);
        float s=k<4?8.0:k<7?7.5:k<10?5.4:k<14?4.1:k<17?3.3:2.8;
        numberAt(p,value,s,k>=4 && k<=7?ivory:deep);
    }
}

void grid(vec2 p,float age,int spawn,int flags) {
    if(max(abs(p.x),abs(p.y))>292.0)return;
    paint(box(p-vec2(0,7),vec2(271),28.0),deep*0.7);
    paint(box(p,vec2(271),28.0),(flags&1)!=0?sun:foam*0.72);
    paint(box(p,vec2(268),26.0),deep);
    paint(box(p,vec2(261),21.0),vec3(0.053,0.18,0.26));
    ivec2 cell=ivec2(floor(p/127.0+2.0));
    if(any(lessThan(cell,ivec2(0)))||any(greaterThan(cell,ivec2(3))))return;
    int i=cell.x+4*cell.y;
    vec2 local=p-centre(i);
    paint(box(local,vec2(58),13.0),vec3(0.035,0.119,0.192));
    paint(box(local-vec2(0,2),vec2(58,56),12.0),vec3(0.068,0.222,0.287));
    if(spawn>=0 && age<2.0){
        float f=1.0-pow(max(0.0,1.0-age*0.5),3.0);
        for(int j=0;j<16;j++){
            int old=readByte(32+j);
            if(old==0)continue;
            vec2 at=mix(centre(j),centre(readByte(48+j)),f);
            gem(p-at,old,1.0,0.0);
        }
    }else{
        float pop=spawn<0?0.0:sin(3.14159*clamp((age-2.0)/3.0,0.0,1.0));
        float hit=float(readByte(64+i))*pop;
        float scale=i==spawn?smoothstep(2.0,4.0,age):1.0+hit*0.077;
        gem(local,readByte(16+i),scale,hit);
    }
}

void stats(vec2 p,int flags) {
    if(abs(p.x)>168.0)return;
    word(p+vec2(0,239),ivec4(29,18,13,14),-1,6.5,ivory);
    numberAt(p+vec2(0,182),2048,5.0,sun);
    vec2 q=p+vec2(0,22);
    paint(box(q,vec2(146,123),21.0),foam*0.63);
    paint(box(q,vec2(144,121),20.0),deep);
    paint(box(q,vec2(118,0.9),0.8),foam*0.45);
    word(q+vec2(0,88),ivec4(28,12,24,27),14,2.6,foam);
    numberAt(q+vec2(0,42),counter(4),6.0,ivory);
    word(q-vec2(0,32),ivec4(11,14,28,29),-1,2.6,sun);
    numberAt(q-vec2(0,76),counter(8),6.0,sun);
    vec2 r=p-vec2(0,149);
    paint(box(r,vec2(134,27),14.0),deep);
    word(r+vec2(60,0),ivec4(22,24,31,14),28,2.25,foam);
    numberAt(r-vec2(56,0),counter(12),3.2,ivory);
    vec2 u=p-vec2(0,219);
    paint(box(u,vec2(91,23),12.0),deep);
    word(u+vec2(24,0),ivec4(30,23,13,24),-1,2.4,ivory);
    numberAt(u-vec2(49,0),(flags&4)==0?1:0,3.4,sun);
}

// The middle column is reserved for the mouse dialog when the controls byte is zero.
void keycap(vec2 p,int letter,bool activeKey) {
    vec2 b=vec2(31.0);
    paint(box(p-vec2(0,4),b,9.0),deep);
    paint(box(p,b,9.0),activeKey?sun:foam*0.8);
    paint(box(p,b-2.0,7.0),activeKey?sun:deep);
    glyph(p/4.0+vec2(2.5,3.5),letter,activeKey?deep:ivory);
}

void controls(vec2 p,int mode,float age) {
    if(mode==0||abs(p.x)>118.0||abs(p.y)>143.0)return;
    int pressed=age<3.5?mode-1:0;
    keycap(p+vec2(0,93),32,pressed==1);
    keycap(p+vec2(72,21),10,pressed==2);
    keycap(p+vec2(0,21),28,pressed==3);
    keycap(p+vec2(-72,21),13,pressed==4);
    paint(box(p-vec2(0,65),vec2(103,24),8.0),sun);
    paint(box(p-vec2(0,65),vec2(101,22),7.0),deep);
    word(p-vec2(0,65),ivec4(28,25,10,12),14,3.3,sun);
    word(p-vec2(0,116),ivec4(22,14,23,30),-1,2.8,ivory);
}

void main(){
    float unit=min(OutSize.y,OutSize.x/1.45)/1000.0;
    vec2 p=(gl_FragCoord.xy-0.5*OutSize)*vec2(1,-1)/unit;
    aa=0.69/unit;
    seconds=GameTime*1200.0;
    // Keep the main input active while the camera locks onto the calibration row.
    night(p);
    if(readByte(0)!=73){
        vec2 uv=gl_FragCoord.xy/OutSize;
        fragColor=vec4(ink+0.025*texture(MainSampler,uv).rgb,1.0);
        return;
    }
    vec4 clockPixel=texelFetch(MdsSampler,ivec2(340,0),0);
    int start=int(clockPixel.g*255.0+0.5)+256*int(clockPixel.b*255.0+0.5);
    float age=mod(GameTime*24000.0-float(start)+24000.5,24000.0);
    int flags=readByte(3);
    grid(p+vec2(418,0),age,readByte(2)-1,flags);
    stats(p-vec2(348,0),flags);
    controls(p,readByte(80),age);
    fragColor=vec4(ink,1.0);
}
