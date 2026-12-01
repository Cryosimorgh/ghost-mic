/* Minimal legacy effect ABI declarations, based on AOSP hardware/audio_effect.h
 * and system/audio_effect.h (Apache-2.0). See README for source links.
 * This is NOT the AIDL effect ABI. */
#pragma once
#include <stddef.h>
#include <stdint.h>
typedef struct { uint32_t timeLow; uint16_t timeMid,timeHiAndVersion,clockSeq; uint8_t node[6]; } effect_uuid_t;
typedef struct { effect_uuid_t type,uuid; uint32_t apiVersion,flags; uint16_t cpuLoad,memoryUsage; char name[64],implementor[64]; } effect_descriptor_t;
typedef struct { size_t frameCount; union { void *raw; float *f32; int16_t *s16; }; } audio_buffer_t;
typedef int32_t (*buffer_function_t)(void*,audio_buffer_t*);
typedef struct { buffer_function_t getBuffer,releaseBuffer; void *cookie; } buffer_provider_t;
typedef struct { audio_buffer_t buffer; uint32_t samplingRate,channels; buffer_provider_t bufferProvider; uint8_t format,accessMode; uint16_t mask; } buffer_config_t;
typedef struct { buffer_config_t inputCfg,outputCfg; } effect_config_t;
struct effect_interface_s;
typedef struct effect_interface_s **effect_handle_t;
struct effect_interface_s {
 int32_t (*process)(effect_handle_t,audio_buffer_t*,audio_buffer_t*);
 int32_t (*command)(effect_handle_t,uint32_t,uint32_t,void*,uint32_t*,void*);
 int32_t (*get_descriptor)(effect_handle_t,effect_descriptor_t*);
 int32_t (*process_reverse)(effect_handle_t,audio_buffer_t*,audio_buffer_t*);
};
typedef struct { uint32_t tag,version; const char *name,*implementor;
 int32_t (*create_effect)(const effect_uuid_t*,int32_t,int32_t,effect_handle_t*);
 int32_t (*release_effect)(effect_handle_t);
 int32_t (*get_descriptor)(const effect_uuid_t*,effect_descriptor_t*);
} audio_effect_library_t;
enum { CMD_INIT=0,CMD_CONFIG=1,CMD_RESET=2,CMD_ENABLE=3,CMD_DISABLE=4,CMD_GET_CONFIG=14 };
enum { PCM_16=1,PCM_FLOAT=5,ACCESS_WRITE=0,ACCESS_ACCUMULATE=2 };
_Static_assert(sizeof(effect_uuid_t)==16,"UUID layout");
_Static_assert(sizeof(effect_descriptor_t)==172,"descriptor layout");
