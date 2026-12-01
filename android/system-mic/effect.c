#include "effect_abi.h"
#include "dsp.h"
#include <errno.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#ifdef __ANDROID__
#include <sys/system_properties.h>
#endif
#define PROPERTY "persist.vendor.audio.ghostmic"
#define UUID {0xe8ab05a1,0x5b35,0x46a6,0x81f8,{0xe9,0xf7,0xd6,0xad,0xb2,0x01}}
static const effect_descriptor_t descriptor={UUID,UUID,0x20000,3,10,1,"Ghost Mic System","Ghost Mic"};
typedef struct {
 struct effect_interface_s *iface;
 effect_config_t cfg;
 GhostDsp dsp;
 int channels,configured,active;
 atomic_uint settings;
 atomic_bool stop;
 pthread_t poller;
} State;
static unsigned pack(int enabled,int filter,int gain,int hz) {
 return (unsigned)enabled | ((unsigned)filter<<1) | ((unsigned)(gain+24)<<2) | ((unsigned)hz<<9);
}
static void *poll(void *arg) {
 State *s=arg;
 while(!atomic_load(&s->stop)) {
  unsigned settings=pack(0,1,0,80);
#ifdef __ANDROID__
  char value[PROP_VALUE_MAX]={0}; int e,f,g,h; char extra;
  if(__system_property_get(PROPERTY,value)>0 && sscanf(value,"%d,%d,%d,%d%c",&e,&f,&g,&h,&extra)==4 &&
      (e==0||e==1)&&(f==0||f==1)&&g>=-24&&g<=96&&h>=20&&h<=1000) settings=pack(e,f,g,h);
#endif
  atomic_store(&s->settings,settings);
  struct timespec wait={0,200000000}; nanosleep(&wait,NULL);
 }
 return NULL;
}
static int32_t process(effect_handle_t handle,audio_buffer_t *in,audio_buffer_t *out) {
 State *s=(State*)handle;
 if(!s||!s->configured) return -EINVAL;
 if(!s->active) return -ENODATA;
 if(!in||!out||!in->raw||!out->raw||in->frameCount!=out->frameCount) return -EINVAL;
 unsigned p=atomic_load(&s->settings);
 int enabled=p&1,filter=(p>>1)&1,g=(int)((p>>2)&127)-24,h=(int)(p>>9);
 float rate=(float)s->cfg.inputCfg.samplingRate;
 float gain=powf(10.f,g/20.f),hp=expf(-6.28318530718f*h/rate),step=1-expf(-100.f/rate);
 int pcm=s->cfg.inputCfg.format==PCM_16;
 int accumulate=s->cfg.outputCfg.accessMode==ACCESS_ACCUMULATE;
 for(size_t i=0;i<in->frameCount;i++) for(int ch=0;ch<s->channels;ch++) {
  size_t j=i*s->channels+ch;
  float x=pcm?in->s16[j]/32768.f:in->f32[j];
  float y=ghost_sample(&s->dsp,x,ch,step,0,gain,hp,enabled,filter);
  if(accumulate && in->raw!=out->raw) y+=pcm?out->s16[j]/32768.f:out->f32[j];
  if(pcm) out->s16[j]=(int16_t)lrintf(fmaxf(-32768.f,fminf(32767.f,y*32768.f)));
  else out->f32[j]=y;
 }
 return 0;
}
static int32_t status(uint32_t *size,void *reply,int32_t value) {
 if(!size||!reply||*size<sizeof(value)) return -EINVAL;
 memcpy(reply,&value,sizeof(value)); *size=sizeof(value); return 0;
}
static int32_t command(effect_handle_t handle,uint32_t code,uint32_t size,void *data,uint32_t *rs,void *reply) {
 State *s=(State*)handle; if(!s) return -EINVAL;
 switch(code) {
 case CMD_INIT: ghost_reset(&s->dsp); return status(rs,reply,0);
 case CMD_CONFIG: {
  if(!data||size!=sizeof(effect_config_t)) return -EINVAL;
  effect_config_t c; memcpy(&c,data,sizeof(c));
  unsigned channels=c.inputCfg.channels & 0x3fffffffu;
  int n=__builtin_popcount(channels);
  if(s->active||n<1||n>8||c.inputCfg.channels!=c.outputCfg.channels||
     c.inputCfg.samplingRate<8000||c.inputCfg.samplingRate>192000||c.inputCfg.samplingRate!=c.outputCfg.samplingRate||
     c.inputCfg.format!=c.outputCfg.format||(c.inputCfg.format!=PCM_16&&c.inputCfg.format!=PCM_FLOAT)||
     (c.outputCfg.accessMode!=ACCESS_WRITE&&c.outputCfg.accessMode!=ACCESS_ACCUMULATE))
    return status(rs,reply,-EINVAL);
  s->cfg=c; s->channels=n; s->configured=1; ghost_reset(&s->dsp); return status(rs,reply,0);
 }
 case CMD_RESET: ghost_reset(&s->dsp); return 0;
 case CMD_ENABLE: if(!s->configured) return status(rs,reply,-EINVAL); s->active=1; return status(rs,reply,0);
 case CMD_DISABLE: s->active=0; return status(rs,reply,0);
 case CMD_GET_CONFIG: if(!reply||!rs||*rs<sizeof(s->cfg)) return -EINVAL; memcpy(reply,&s->cfg,sizeof(s->cfg)); *rs=sizeof(s->cfg); return 0;
 case 9: case 11: case 13: case 19: return 0;
 default: return -EINVAL;
 }
}
static int32_t get(effect_handle_t h,effect_descriptor_t *d) { if(!h||!d)return -EINVAL; *d=descriptor; return 0; }
static struct effect_interface_s iface={process,command,get,NULL};
static int32_t lookup(const effect_uuid_t *id,effect_descriptor_t *d) {
 if(!id||!d||memcmp(id,&descriptor.uuid,sizeof(*id))) return -EINVAL; *d=descriptor; return 0;
}
static int32_t create(const effect_uuid_t *id,int32_t session,int32_t io,effect_handle_t *out) {
 (void)session;(void)io;
 if(!out||!id||memcmp(id,&descriptor.uuid,sizeof(*id))) return -EINVAL;
 State *s=calloc(1,sizeof(*s)); if(!s)return -ENOMEM;
 s->iface=&iface; ghost_reset(&s->dsp);
 atomic_init(&s->settings,pack(0,1,0,80)); atomic_init(&s->stop,false);
 if(pthread_create(&s->poller,NULL,poll,s)!=0) { free(s); return -ENOMEM; }
 *out=(effect_handle_t)s; return 0;
}
static int32_t destroy(effect_handle_t h) {
 if(!h)return -EINVAL; State *s=(State*)h; atomic_store(&s->stop,true); pthread_join(s->poller,NULL); free(s); return 0;
}
__attribute__((visibility("default"))) audio_effect_library_t AELI={0x41454c54,0x30000,"Ghost Mic System","Ghost Mic",create,destroy,lookup};
