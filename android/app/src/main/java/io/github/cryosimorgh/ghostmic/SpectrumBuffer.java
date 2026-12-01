package io.github.cryosimorgh.ghostmic;

import java.util.Arrays;
import java.util.concurrent.locks.ReentrantLock;

final class SpectrumBuffer {
    static final int SIZE=4096;
    private final float[] raw=new float[SIZE], processed=new float[SIZE];
    private final ReentrantLock lock=new ReentrantLock();
    private int next,count;
    private long sequence;
    void push(short[] input,float[] output) {
        if(!lock.tryLock()) return;
        try {
            for(int i=0;i<output.length;i++) { raw[next]=input[i]/32768f; processed[next]=output[i]; next=(next+1)%SIZE; }
            count=Math.min(SIZE,count+output.length); sequence+=output.length;
        } finally { lock.unlock(); }
    }
    long copy(boolean input,float[] dest,long last) {
        lock.lock();
        try {
            if(count<SIZE || sequence==last) return last;
            float[] src=input?raw:processed;
            System.arraycopy(src,next,dest,0,SIZE-next); System.arraycopy(src,0,dest,SIZE-next,next);
            return sequence;
        } finally { lock.unlock(); }
    }
    void clear() {
        lock.lock();
        try { Arrays.fill(raw,0); Arrays.fill(processed,0); next=count=0; sequence=0; }
        finally { lock.unlock(); }
    }
}
