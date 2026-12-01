#include "dsp.h"
#include <assert.h>
#include <stdio.h>
static float tone(int freq,int cutoff,int gain,int enabled) {
 GhostDsp d; ghost_reset(&d); float sum=0;
 for(int i=0;i<48000;i++) { float x=.05f*sinf(6.28318530718f*freq*i/48000.f);
 float y=ghost_sample(&d,x,0,.00208116f,0,powf(10,gain/20.f),expf(-6.28318530718f*cutoff/48000),enabled,1);
 assert(isfinite(y)); if(i>=24000)sum+=y*y; }
 return sqrtf(sum/24000);
}
int main(void) { assert(tone(100,500,0,1)<tone(100,80,0,1)*.35f); assert(tone(1000,80,12,1)>tone(1000,80,0,0)*3.5f); assert(tone(1000,80,96,1)<.892f); puts("PASS: DSP cutoff, gain and ceiling"); }
