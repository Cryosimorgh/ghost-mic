#pragma once
#include <math.h>
#include <string.h>
typedef struct { float x[8],y[8],gain,hp,mix,limiter; } GhostDsp;
static inline void ghost_reset(GhostDsp *d) { memset(d,0,sizeof(*d)); d->gain=d->limiter=1; }
static inline float ghost_sample(GhostDsp *d,float x,int ch,float step,float release,float gain,float hp,int enabled,int filter) {
 if(!isfinite(x)) x=0;
 if(ch==0) { d->gain+=(gain-d->gain)*step; d->hp+=(hp-d->hp)*step; d->mix+=((enabled?1.f:0.f)-d->mix)*step; }
 float y=d->hp*(d->y[ch]+x-d->x[ch]); d->x[ch]=x; d->y[ch]=y;
 float v=(filter?y:x)*d->gain;
 // Instant peak ceiling, no lookahead or extra buffering.
 v=fmaxf(-.89125094f,fminf(.89125094f,v));
 return x+(v-x)*d->mix;
}
