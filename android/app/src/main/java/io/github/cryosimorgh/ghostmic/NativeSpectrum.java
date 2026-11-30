package io.github.cryosimorgh.ghostmic;

final class NativeSpectrum implements AutoCloseable {
    static { System.loadLibrary("ghost_denoiser"); }
    private long handle=create();
    NativeSpectrum() { if(handle==0) throw new IllegalStateException("FFT initialization failed"); }
    void calculate(float[] pcm,float[] bins) { calculate(handle,pcm,bins); }
    public void close() { if(handle!=0) { destroy(handle); handle=0; } }
    private static native long create();
    private static native void destroy(long handle);
    private static native void calculate(long handle,float[] pcm,float[] bins);
}
