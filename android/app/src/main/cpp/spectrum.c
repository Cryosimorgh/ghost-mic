#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <math.h>
#include "rnnoise/src/kiss_fft.h"

#define N 4096
typedef struct {
    kiss_fft_state *fft;
    kiss_fft_cpx input[N], output[N];
    float samples[N], window[N], bins[N/2+1], scale;
} spectrum_state;

JNIEXPORT jlong JNICALL Java_io_github_cryosimorgh_ghostmic_NativeSpectrum_create(JNIEnv *env,jclass cls) {
    spectrum_state *s=calloc(1,sizeof(*s));
    if(!s) return 0;
    s->fft=opus_fft_alloc(N,NULL,NULL,0);
    if(!s->fft) { free(s); return 0; }
    float sum=0;
    for(int i=0;i<N;i++) { s->window[i]=(float)(0.5-0.5*cos(6.283185307179586*i/(N-1))); sum+=s->window[i]; }
    s->scale=N/sum;
    return (jlong)(intptr_t)s;
}
JNIEXPORT void JNICALL Java_io_github_cryosimorgh_ghostmic_NativeSpectrum_destroy(JNIEnv *env,jclass cls,jlong handle) {
    spectrum_state *s=(spectrum_state *)(intptr_t)handle;
    if(s) { opus_fft_free(s->fft,0); free(s); }
}
JNIEXPORT void JNICALL Java_io_github_cryosimorgh_ghostmic_NativeSpectrum_calculate(JNIEnv *env,jclass cls,jlong handle,jfloatArray pcm,jfloatArray bins) {
    spectrum_state *s=(spectrum_state *)(intptr_t)handle;
    if(!s || (*env)->GetArrayLength(env,pcm)!=N || (*env)->GetArrayLength(env,bins)!=N/2+1) {
        (*env)->ThrowNew(env,(*env)->FindClass(env,"java/lang/IllegalArgumentException"),"Invalid spectrum buffers"); return;
    }
    (*env)->GetFloatArrayRegion(env,pcm,0,N,s->samples);
    for(int i=0;i<N;i++) { s->input[i].r=s->samples[i]*s->window[i]; s->input[i].i=0; }
    opus_fft_c(s->fft,s->input,s->output);
    for(int i=0;i<=N/2;i++) {
        float a=hypotf(s->output[i].r,s->output[i].i)*s->scale;
        if(i>0 && i<N/2) a*=2;
        s->bins[i]=20*log10f(fmaxf(a,1e-6f));
    }
    (*env)->SetFloatArrayRegion(env,bins,0,N/2+1,s->bins);
}
