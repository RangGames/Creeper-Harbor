#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:globals.glsl>

uniform sampler2D MainSampler;
uniform sampler2D MdsSampler;
uniform sampler2D ShopSampler;
uniform sampler2D SpritesSampler;
uniform sampler2D LabelsSampler;
layout(std140) uniform SamplerInfo {
    vec2 OutSize; vec2 MainSize; vec2 MdsSize; vec2 ShopSize; vec2 SpritesSize; vec2 LabelsSize;
};
layout(location=0) out vec4 fragColor;

vec3 ink;
vec2 p;
const vec3 gold=vec3(1.0,0.78,0.38);
const vec3 dark=vec3(0.18,0.077,0.054);
int rd(int address) {
    return int(texelFetch(MdsSampler,ivec2(address,0),0).r*255.0+0.5);
}
int num(int i){return rd(i)+rd(i+1)*256+rd(i+2)*65536+rd(i+3)*16777216;}
void over(vec4 c){ink=mix(ink,c.rgb,c.a);}
void panel(vec2 center,vec2 size,bool chosen){
    vec2 d=0.5*size-abs(p-center);
    float r=min(min(d.x,d.y),d.x+d.y-6.0);
    if(r<0.0)return;
    vec3 wood=vec3(0.32,0.151,0.094)+0.013*sin(p.y*0.87+sin(p.x*0.053));
    ink=r<2.0?dark:r<4.0?(chosen?vec3(1):gold*0.79):r<7.0?dark:
        (chosen?vec3(0.025,0.45,0.445):wood)*(1.09-(p.y-center.y)*0.004);
}
void label(int id,vec2 center,float scale){
    vec2 uv=(p-center)/scale;
    if(abs(uv.x)>127.0||abs(uv.y)>23.0)return;
    over(texture(LabelsSampler,(uv+vec2(128,24+id*48))/vec2(256,2048)));
}
void digit(int id,vec2 center,float scale){
    vec2 uv=(p-center)/scale;
    if(abs(uv.x)>15.0||abs(uv.y)>23.0)return;
    over(texture(LabelsSampler,(uv+vec2(16+32*(id%8),1944+48*(id/8)))/vec2(256,2048)));
}
void number(int value,vec2 right,float scale){
    if(abs(p.y-right.y)>24.0*scale)return;
    bool negative=value<0;
    for(int i=0;i<10;i++){
        digit(abs(value%10),right,scale);
        right.x-=22.0*scale;
        value/=10;
        if(value==0)break;
    }
    if(negative)digit(11,right,scale);
}
void sprite(int index, vec2 center,vec2 size,bool mirror){
    vec2 uv=(p-center)/size;
    if(mirror)uv.x=-uv.x;
    if(max(abs(uv.x),abs(uv.y))>0.493)return;
    over(texture(SpritesSampler,(uv+0.5+vec2(index%4,index/4))*0.25));
}
vec2 cell(int i){return vec2(144+164*(i%9),430+99*(i/9));}
void floorCell(int i){
    if(i<0||i>=36)return;
    vec2 c=cell(i);
    vec2 d=abs(p-c);
    int offset=24+i*4;
    int kind=rd(offset);
    if(kind>0){
        if(length((p-c-vec2(0,36))/vec2(67,12))<1.0)ink*=0.69;
        if(kind!=1)sprite(kind+3,c-vec2(0,8),vec2(116,115),false);
        else{
            sprite(4,c,vec2(178,112),false);
            int bread=rd(offset+1);
            int qty=rd(offset+2)+256*rd(offset+3);
            for(int n=0;n<min(8,(qty+12)/13);n++){
                int art=bread==2?14+n%2:bread==8?15:bread==7?14:13;
                sprite(art,c+vec2(-48+(n%4)*32,-28+(n/4)*18),vec2(52,47),false);
            }
            panel(c+vec2(0,24),vec2(145,36),false);
            label(bread==0?35:22+bread,c+vec2(-22,24),bread==7||bread==8?0.425:0.5);
            number(qty,c+vec2(54,24),0.51);
        }
    }
}
void guests(float t){
    vec4 stamp=texelFetch(MdsSampler,ivec2(340,0),0);
    float age=mod(GameTime*24000.0-round(stamp.g*255.0)-256.0*round(stamp.b*255.0)+24000.5,24000.0);
    int count=min(42,rd(17));
    for(int j=0;j<count;j++){
        int k=168+4*j;
        int from=rd(k),to=rd(k+1);
        vec2 c=mix(cell(from),cell(to),smoothstep(0.0,7.5,age));
        c.x+=float(j%3-1)*16.0;
        if(abs(p.x-c.x)>80.0||abs(p.y-c.y)>135.0)continue;
        if(length((p-c-vec2(0,29))/vec2(39,10))<1.0)ink*=0.62;
        c.y-=29.0+abs(sin(12.0*t+float(j)))*4.0;
        sprite(rd(k+2),c,vec2(135),to>from&&to-from==1);
        if(j==0&&rd(k+3)==0){
            vec2 b=c+vec2(43,-72);
            float r=length((p-b)/vec2(36,25));
            if(r<1.0)ink=r<0.92?vec3(1.0,0.98,0.9):dark;
            sprite(13,b,vec2(47),false);
        }
    }
}
// Only menu frames carry dialog geometry. The transparent floor uses its own layout.
void dialogSign(vec2 pos, vec2 size){
    vec2 d=size*0.5-abs(pos);
    float edge=min(d.x,d.y);
    if(edge<0.0)return;
    vec3 wood=vec3(48,26,20);
    vec3 trim=edge<1.5?vec3(27,13,8):edge<2.5?vec3(203,144,74):
        edge<4.0?vec3(99,54,34):wood;
    if(min(d.x,d.y)>=7.0&&max(d.x,d.y)<9.0)trim=vec3(217,164,83);
    ink=trim/255.0;
}
void main(){
    vec2 uv=gl_FragCoord.xy/OutSize;
    p=(gl_FragCoord.xy-0.5*OutSize)*vec2(1,-1)/min(OutSize.x/1600.0,OutSize.y/900.0)+vec2(800,450);
    // BoutiqueMouse: 306x162 text, four pixels of padding, 33px header/footer.
    // Dialog content starts 30px after the header unless pushed up by the footer.
    int setting=rd(2);
    if(rd(0)==82){
        bool menu=setting==255;
        bool wide=setting>=16;
        if(menu)setting=rd(18);
        setting=setting&15;
        float maxScale=max(1.0,floor(min(OutSize.x/320.0,OutSize.y/240.0)));
        // Same default as uiScale in fx_hud_pixel. Mode 9 explicitly follows vanilla Auto.
        float limit=min(8.0,maxScale);
        float preferred=min(limit,max(2.0,floor((limit+1.0)*0.5)));
        float unit=setting==0?preferred:(setting==9?maxScale:min(maxScale,float(setting)));
        vec2 gui=ceil(OutSize/unit);
        if(menu){
            ink=mix(texture(ShopSampler,vec2(uv.x,1.0-uv.y)).rgb,vec3(23,13,10)/255.0,2.0/3.0);
            vec2 pos=vec2(gl_FragCoord.x,OutSize.y-gl_FragCoord.y)/unit;
            pos.x-=gui.x*0.5;
            dialogSign(pos-vec2(0,16.5),vec2(202,28));
            float content=min(float(rd(19)+256*rd(20)),gui.y-66.0);
            float start=min(63.0,gui.y-33.0-content);
            float top=max(31.0,start-10.5);
            float bottom=min(gui.y-29.0,start+content+12.5);
            dialogSign(pos-vec2(0,(top+bottom)*0.5),vec2(314,bottom-top));
            fragColor=vec4(ink,1.0);
            return;
        }
        vec2 origin=wide?vec2(floor((gui.x-467.0)*0.5)+4.0,min(63.0,gui.y-284.0)+4.0)
                        :vec2(floor(gui.x*0.5)-153.0,min(63.0,gui.y-203.0)+4.0);
        vec2 q=vec2(gl_FragCoord.x,OutSize.y-gl_FragCoord.y)/unit-origin;
        // Wide dialog uses 27 text lines. Match each of the three bands independently.
        if(wide){
            q.x/=1.5;
            q.y=q.y<198.0?63.0+(q.y-90.0)/1.5:
                q.y<216.0?135.0+(q.y-198.0)*0.5:
                144.0+(q.y-216.0)/1.5;
        }
        p.x=q.x*(1600.0/306.0);
        // Rows 7..14 are four 18px floor lanes. Row 15 is the threshold.
        // Rows 16 and 17 cover the entire toolbar.
        p.y=q.y<135.0?380.5+(q.y-63.0)*5.5:
            q.y<144.0?776.5+(q.y-135.0)*(45.5/9.0):
            822.0+(q.y-144.0)*(78.0/18.0);
    }
    float t=GameTime*1200.0;
    vec2 bg=(p-vec2(0,68))/vec2(1600,756);
    if(bg.x>0.32&&bg.x<0.7&&bg.y>0.26&&bg.y<0.323)bg.x+=0.001*sin(bg.y*430.0+t*3.0);
    ink=texture(ShopSampler,clamp(bg,0.001,0.999)).rgb;
    if(rd(0)!=82)ink=mix(ink,texture(MainSampler,uv).rgb,0.01);

    if(p.x<0.0||p.x>1600.0||p.y<0.0||p.y>900.0){
        vec2 edge=max(-p,p-vec2(1600,900));
        float gap=max(edge.x,edge.y);
        vec2 back=vec2(uv.x,1.0-uv.y);
        ink=gap<4.0?gold*0.8:mix(dark*0.52,texture(ShopSampler,back).rgb,0.19);
    }
    else if(p.y<72.0){
        panel(vec2(800,36),vec2(1600,72),false);
        label(0,vec2(147,36),1.0);
        number(max(1,rd(4)),vec2(348,36),1.0);
        label(19,vec2(402,36),0.92);
        label(1+rd(3),vec2(571,36),0.9);
        int s=rd(5);
        for(int j=0;j<5;j++)digit(j==2?10:j==0?s/600:j==1?s/60%10:j==3?s%60/10:s%10,vec2(722+j*23,36),1.0);
        number(num(6),vec2(1140,36),0.95);
        label(21,vec2(1177,36),0.93);
        sprite(13,vec2(1260,36),vec2(59),false);
        label(20,vec2(1320,36),0.91);
        number(num(10),vec2(1502,36),0.95);
        label(22,vec2(1540,36),0.91);
    }else if(p.y>=822.0){
        int j=clamp(int(p.x/177.778),0,8);
        vec2 c=vec2((float(j)+0.5)*177.778,861);
        panel(c,vec2(178,78),j==7&&rd(15)>0);
        const int icons[9]=int[9](4,11,13,7,1,12,8,14,9);
        sprite(icons[j],c-vec2(49,0),vec2(66),false);
        label(j==7?(rd(15)>0?18:16):9+j,c+vec2(26,0),j==8?0.83:0.92);
    }else{
        vec2 flame=(p-vec2(206,284))/vec2(52,37);
        ink+=vec3(0.38,0.19,0.045)*exp(-dot(flame,flame))*(0.73+0.22*sin(16.0*t)+0.12*sin(33.0*t));
        if(rd(14)>0){
            panel(vec2(310,190),vec2(245,48),true);
            label(22+rd(14),vec2(262,190),0.59);
            label(36,vec2(376,190),0.56);
        }
        if(p.y>336.0&&p.y<798.0){
            int x=int(floor((p.x-62.0)/164.0));
            int y=int(floor((p.y-380.5)/99.0));
            if(x>=0&&x<9){
                floorCell((y-1)*9+x);
                floorCell(y*9+x);
                floorCell((y+1)*9+x);
            }
        }
        if(p.y>280.0)guests(t);
    }
    fragColor=vec4(ink,1.0);
}
