package io.github.cryosimorgh.ghostmic;

import android.content.Context;
import android.graphics.*;
import android.view.View;

final class SpectrogramView extends View implements AutoCloseable {
    private static final int W=200,H=192;
    private final Bitmap history=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
    private final NativeSpectrum fft=new NativeSpectrum();
    private final float[] samples=new float[SpectrumBuffer.SIZE], bins=new float[SpectrumBuffer.SIZE/2+1];
    private final int[] colors=new int[256], stripe=new int[H];
    private final Paint paint=new Paint();
    private final Rect src=new Rect(); private final RectF dst=new RectF();
    private SpectrumBuffer session;
    private boolean raw, hasData;
    private int range=-1,column,maxHz=4000,cutoffHz;
    private long sequence;
    SpectrogramView(Context context) {
        super(context); setContentDescription("Live microphone spectrogram");
        for(int i=0;i<256;i++) { float t=i/255f; colors[i]=Color.rgb(channel(3*t-1),channel(3*t-.8f),channel(3*t)); }
        reset();
    }
    private static int channel(float x) { return (int)(255*Math.max(0,Math.min(1,x))); }
    private void reset() { history.eraseColor(Color.BLACK); sequence=0; column=0; hasData=false; }
    void update(SpectrumBuffer data,boolean raw,int range,int cutoff) {
        if(session!=data || this.raw!=raw || this.range!=range) { session=data; this.raw=raw; this.range=range; reset(); }
        maxHz=range==0?4000:range==1?8000:24000; cutoffHz=cutoff;
        if(data!=null) {
            long next=data.copy(raw,samples,sequence);
            if(next!=sequence) {
                sequence=next; fft.calculate(samples,bins);
                for(int y=0;y<H;y++) {
                    int low=(int)Math.floor((H-1-y)*(double)maxHz/H*SpectrumBuffer.SIZE/48000);
                    int high=Math.min(bins.length-1,(int)Math.ceil((H-y)*(double)maxHz/H*SpectrumBuffer.SIZE/48000));
                    float db=-120; for(int i=low;i<=high;i++) db=Math.max(db,bins[i]);
                    stripe[y]=colors[channel((db+90)/90)];
                }
                history.setPixels(stripe,0,1,column,0,1,H); column=(column+1)%W; hasData=true;
            }
        }
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas); float density=getResources().getDisplayMetrics().density;
        float left=38*density,top=12*density,right=getWidth()-6*density,bottom=getHeight()-40*density;
        if(right<=left || bottom<=top) return;
        float split=left+(right-left)*(W-column)/W;
        paint.setFilterBitmap(false);
        src.set(column,0,W,H); dst.set(left,top,split,bottom); canvas.drawBitmap(history,src,dst,paint);
        if(column>0) { src.set(0,0,column,H); dst.set(split,top,right,bottom); canvas.drawBitmap(history,src,dst,paint); }
        paint.setColor(Color.LTGRAY); paint.setTextSize(11*density); paint.setAntiAlias(true);
        for(int i=0;i<=4;i++) { int hz=maxHz*i/4; canvas.drawText(hz==0?"0 Hz":hz/1000+"k",0,bottom-(bottom-top)*i/4+4*density,paint); }
        if(cutoffHz>0 && cutoffHz<=maxHz) {
            float y=bottom-(bottom-top)*cutoffHz/maxHz; paint.setColor(Color.WHITE);
            canvas.drawLine(left,y,right,y,paint); canvas.drawText(cutoffHz+" Hz",left+4*density,Math.max(top+12*density,y-3*density),paint);
        }
        paint.setColor(Color.LTGRAY); canvas.drawText("Older · ~10 s",left,bottom+14*density,paint); canvas.drawText("Now",right-25*density,bottom+14*density,paint);
        canvas.drawText("−90",left,bottom+29*density,paint); canvas.drawText("0 dBFS",right-42*density,bottom+29*density,paint);
        float a=left+28*density,b=right-46*density;
        for(int i=0;i<256 && b>a;i++) { paint.setColor(colors[i]); canvas.drawRect(a+(b-a)*i/256,bottom+19*density,a+(b-a)*(i+1)/256+1,bottom+29*density,paint); }
        if(!hasData) { paint.setColor(Color.WHITE); canvas.drawText("Start microphone capture",left+8*density,top+18*density,paint); }
    }
    public void close() { fft.close(); }
}
