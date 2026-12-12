package io.github.cryosimorgh.ghostmic;
import org.junit.Test;
import static org.junit.Assert.*;
public class HarmoChronoFftTest {
    @Test public void roundTrip() {
        double[] re=new double[2048], im=new double[2048], expected=new double[2048];
        for(int i=0;i<re.length;i++) expected[i]=re[i]=Math.sin(i*0.13)+Math.cos(i*0.023);
        HarmoChrono.fft(re,im,false); HarmoChrono.fft(re,im,true);
        for(int i=0;i<re.length;i++) { assertEquals(expected[i],re[i],1e-9); assertEquals(0,im[i],1e-9); }
    }
}
