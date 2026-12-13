package io.github.cryosimorgh.ghostmic;

// Adapted from vovanphuc/HarmoChrono runtime.py, Apache-2.0 (b2ef6a98e0115055b6eba9e98d025c60a1f8c579).
import ai.onnxruntime.*;
import java.nio.*;
import java.util.*;
import java.io.File;

final class HarmoChrono implements AutoCloseable {
    static final int N=2048,HOP=480,BINS=1025,PAD=N-HOP;
    static final String MODEL="harmochrono-int8.onnx";
    private final Map<String,OnnxTensor> inputs=new LinkedHashMap<>(), outputs=new LinkedHashMap<>();
    private final Map<String,FloatBuffer> in=new LinkedHashMap<>(), out=new LinkedHashMap<>();
    private final Map<String,long[]> shapes=new HashMap<>();
    private final List<String> names=new ArrayList<>();
    private OrtSession session;
    private int layers,attention,half,lookahead=2;
    private int[] slots;
    private long position;
    private float[] raw;
    private final float[] window=new float[N], inv=new float[HOP], history=new float[N], ola=new float[N];
    private final double[] re=new double[N],im=new double[N];
    private float[][] delay;
    HarmoChrono(File model) throws OrtException {
        if(!model.isFile()) throw new IllegalStateException("Import a HarmoChrono streaming INT8 model first.");
        OrtEnvironment env=OrtEnvironment.getEnvironment();
        try {
            try(OrtSession.SessionOptions opts=new OrtSession.SessionOptions()) {
                opts.setIntraOpNumThreads(4); opts.setInterOpNumThreads(1);
                opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
                session=env.createSession(model.getAbsolutePath(),opts);
            }
            for(Map.Entry<String,NodeInfo> e:session.getInputInfo().entrySet()) {
                add(env,e.getKey(),e.getValue(),inputs,in);
                if(e.getKey().startsWith("ssm_")) layers++;
                if(e.getKey().startsWith("k_cache_")) attention++;
            }
            for(Map.Entry<String,NodeInfo> e:session.getOutputInfo().entrySet()) {
                names.add(e.getKey()); add(env,e.getKey(),e.getValue(),outputs,out);
            }
            require(Arrays.equals(shapes.get("x_in_ri"),new long[]{1,1,BINS,2}) && Arrays.equals(shapes.get("x_apply_ri"),new long[]{1,1,BINS,2}),"Not a 10 ms streaming model");
            require(layers>0 && attention>0 && names.size()==1+2*layers+2*attention && !outputs.containsKey("out_conv_0"),"Unsupported state layout");
            half=in.get("rope_cos").capacity();
            require(in.get("rope_sin").capacity()==half && out.get(names.get(0)).capacity()==BINS*2,"Unsupported spectrum");
            String metadata=session.getMetadata().getCustomMetadata().get("lookahead_frames");
            if(metadata!=null) lookahead=Integer.parseInt(metadata);
            require(lookahead>=0 && lookahead<=8,"Unsupported lookahead");
            slots=new int[attention]; delay=new float[lookahead+1][BINS*2]; raw=new float[PAD+(1+lookahead)*HOP];
            for(int i=0;i<N;i++) window[i]=(float)(0.5-0.5*Math.cos(2*Math.PI*i/N));
            for(int i=0;i<HOP;i++) { double sum=0; for(int k=i;k<N;k+=HOP) sum+=window[k]*window[k]; inv[i]=(float)(1/Math.max(sum,1e-12)); }
            for(int i=0;i<layers;i++) {
                long[] c=shapes.get("conv_"+i);
                require(c.length==3 && c[0]==1 && c[2]>0 && c[1]==out.get(names.get(1+i)).capacity(),"Unsupported conv state");
                require(in.get("ssm_"+i).capacity()==out.get(names.get(1+layers+i)).capacity(),"Unsupported SSM state");
            }
            for(int j=0;j<attention;j++) {
                long[] k=shapes.get("k_cache_"+j);
                require(k.length==4 && k[0]==1 && k[2]>0 && Arrays.equals(k,shapes.get("v_cache_"+j)) && k[2]==in.get("kv_valid_"+j).capacity(),"Unsupported attention state");
                require(k[1]*k[3]==out.get(names.get(1+2*layers+2*j)).capacity() && k[1]*k[3]==out.get(names.get(2+2*layers+2*j)).capacity(),"Unsupported KV output");
            }
        } catch(OrtException | RuntimeException | LinkageError e) { close(); throw e; }
    }
    private static void require(boolean v,String m) { if(!v) throw new IllegalArgumentException(m); }
    private void add(OrtEnvironment env,String name,NodeInfo node,Map<String,OnnxTensor> tensors,Map<String,FloatBuffer> buffers) throws OrtException {
        require(node.getInfo() instanceof TensorInfo,"Non-tensor model value");
        TensorInfo info=(TensorInfo)node.getInfo(); long[] shape=info.getShape(); long size=1;
        require(info.type==OnnxJavaType.FLOAT,"Expected float32 model I/O");
        for(long d:shape) { require(d>0 && d<=16000000 && size<=16000000/d,"Invalid tensor size"); size*=d; }
        FloatBuffer buffer=ByteBuffer.allocateDirect(Math.toIntExact(size*4)).order(ByteOrder.nativeOrder()).asFloatBuffer();
        tensors.put(name,OnnxTensor.createTensor(env,buffer,shape)); buffers.put(name,buffer); shapes.put(name,shape);
    }
    void reset() {
        position=0; Arrays.fill(history,0); Arrays.fill(ola,0); Arrays.fill(raw,0); Arrays.fill(slots,0);
        for(float[] d:delay) Arrays.fill(d,0);
        for(FloatBuffer b:in.values()) for(int i=0;i<b.capacity();i++) b.put(i,0);
    }
    void process(float[] frame) throws OrtException {
        require(frame.length==HOP,"Expected 480 samples");
        System.arraycopy(history,HOP,history,0,PAD); System.arraycopy(frame,0,history,PAD,HOP);
        for(int i=0;i<N;i++) { re[i]=history[i]*window[i]; im[i]=0; }
        fft(re,im,false);
        float[] current=delay[(int)(position%delay.length)];
        FloatBuffer x=in.get("x_in_ri"), apply=in.get("x_apply_ri");
        for(int i=0;i<BINS;i++) { current[2*i]=(float)re[i]; current[2*i+1]=(float)im[i]; x.put(2*i,current[2*i]); x.put(2*i+1,current[2*i+1]); }
        boolean emit=position>=lookahead;
        float[] delayed=delay[(int)((position+delay.length-lookahead)%delay.length)];
        for(int i=0;i<BINS*2;i++) apply.put(i,emit?delayed[i]:0);
        System.arraycopy(raw,HOP,raw,0,raw.length-HOP); System.arraycopy(frame,0,raw,raw.length-HOP,HOP);
        FloatBuffer cos=in.get("rope_cos"), sin=in.get("rope_sin");
        for(int i=0;i<half;i++) { double angle=(position*Math.pow(10000.0,-(double)i/half))%(2*Math.PI); cos.put(i,(float)Math.cos(angle)); sin.put(i,(float)Math.sin(angle)); }
        position++;
        try(OrtSession.Result ignored=session.run(inputs,outputs)) {
            for(int i=0;i<layers;i++) {
                String name="conv_"+i; FloatBuffer c=in.get(name), u=out.get(names.get(1+i)); int width=(int)shapes.get(name)[2];
                for(int row=0;row<u.capacity();row++) { int start=row*width; for(int k=0;k<width-1;k++) c.put(start+k,c.get(start+k+1)); c.put(start+width-1,u.get(row)); }
                copy(out.get(names.get(1+layers+i)),in.get("ssm_"+i));
            }
            for(int j=0;j<attention;j++) {
                long[] shape=shapes.get("k_cache_"+j); int heads=(int)shape[1],past=(int)shape[2],dim=(int)shape[3],slot=slots[j];
                for(int v=0;v<2;v++) {
                    FloatBuffer src=out.get(names.get(1+2*layers+2*j+v)), dst=in.get((v==0?"k_cache_":"v_cache_")+j);
                    for(int h=0;h<heads;h++) for(int d=0;d<dim;d++) dst.put((h*past+slot)*dim+d,src.get(h*dim+d));
                }
                in.get("kv_valid_"+j).put(slot,1); slots[j]=(slot+1)%past;
            }
            if(!emit) { Arrays.fill(frame,0); return; }
            FloatBuffer delta=out.get(names.get(0));
            for(int i=0;i<BINS;i++) { re[i]=delta.get(2*i); im[i]=delta.get(2*i+1); }
            im[0]=im[N/2]=0;
            for(int i=1;i<N/2;i++) { re[N-i]=re[i]; im[N-i]=-im[i]; }
            fft(re,im,true);
            for(int i=0;i<N;i++) ola[i]+=(float)re[i]*window[i];
            for(int i=0;i<HOP;i++) { float y=raw[i]+ola[i]*inv[i]; if(!Float.isFinite(y)) throw new IllegalStateException("Invalid model audio"); frame[i]=Math.max(-1,Math.min(1,y)); }
            System.arraycopy(ola,HOP,ola,0,PAD); Arrays.fill(ola,PAD,N,0);
        }
    }
    private static void copy(FloatBuffer src,FloatBuffer dst) { for(int i=0;i<src.capacity();i++) dst.put(i,src.get(i)); }
    static void fft(double[] re,double[] im,boolean inverse) {
        int n=re.length;
        for(int i=1,j=0;i<n;i++) { int b=n>>1; for(; (j&b)!=0;b>>=1) j^=b; j^=b; if(i<j) { double t=re[i];re[i]=re[j];re[j]=t;t=im[i];im[i]=im[j];im[j]=t; } }
        for(int len=2;len<=n;len<<=1) {
            double angle=(inverse?2:-2)*Math.PI/len, wr0=Math.cos(angle), wi0=Math.sin(angle);
            for(int off=0;off<n;off+=len) { double wr=1,wi=0; for(int k=0;k<len/2;k++) {
                int a=off+k,b=a+len/2; double r=re[b]*wr-im[b]*wi,m=re[b]*wi+im[b]*wr;
                re[b]=re[a]-r; im[b]=im[a]-m; re[a]+=r; im[a]+=m;
                double next=wr*wr0-wi*wi0; wi=wr*wi0+wi*wr0; wr=next;
            } }
        }
        if(inverse) for(int i=0;i<n;i++) { re[i]/=n; im[i]/=n; }
    }
    public void close() {
        for(OnnxTensor t:inputs.values()) t.close(); for(OnnxTensor t:outputs.values()) t.close();
        inputs.clear(); outputs.clear(); in.clear(); out.clear();
        if(session!=null) { try { session.close(); } catch(OrtException ignored) {} session=null; }
    }
}
