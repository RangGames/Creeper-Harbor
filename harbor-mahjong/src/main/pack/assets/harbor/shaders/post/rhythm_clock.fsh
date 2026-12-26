#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:globals.glsl>
layout(location = 0) out vec4 fragColor;
layout(location = 0) flat in int boardValid;
uniform sampler2D RdSampler;
uniform sampler2D PrevSampler;
int rb(int i){return int(texelFetch(RdSampler,ivec2(i,0),0).r*255.+.5);}
vec4 previous(int i){return texelFetch(PrevSampler,ivec2(i,0),0);}
float clockValue(vec4 v){return dot(round(v.rgb*255.),vec3(1,256,65536))*.0001;}
vec4 packedTime(float t){
    int k=int(round(t*10000.));
    return vec4(k&255,(k>>8)&255,(k>>16)&255,255)/255.;
}
void main(){
    int x=int(gl_FragCoord.x);
    bool ok=boardValid!=0 && rb(0)==74;
    if(x<340){
        if(!ok){fragColor=previous(x);return;}
        // Preserve the raw byte in red. Adjacent bytes share one RGBA fetch for notes,
        // beats, hit bursts and counters. The last two clock cells stay independent.
        vec4 bytes=vec4(rb(x),rb(min(x+1,339)),rb(min(x+2,339)),rb(min(x+3,339)));
        fragColor=bytes/255.;
        return;
    }
    // Both timestamps are in the persistent target, independent of input and packet cadence.
    float now=GameTime*1200.;
    if(x==340){fragColor=packedTime(now);return;}
    float target=float(rb(22)+256*rb(23))*.01;
    if(ok && (rb(2)!=1 || int(round(previous(2).r*255.))!=1 || previous(341).a<.5)){
        fragColor=packedTime(target);return;
    }
    float dt=now-clockValue(previous(340));
    if(dt< -600.)dt+=1200.;
    dt=clamp(dt,0.,.25);
    float old=clockValue(previous(341));
    float play=old+dt;
    // Only correct on fresh snapshots, never rewind the judgement line.
    if(ok && rb(1)!=int(round(previous(1).r*255.))){
        float error=target-play;
        if(error>.45)play=target;
        else if(abs(error)>.025)play+=clamp(error*.07,-dt*.18,dt*.18);
    }
    fragColor=packedTime(max(play,old));
}
