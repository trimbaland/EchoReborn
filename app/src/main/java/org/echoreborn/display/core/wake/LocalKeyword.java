package org.echoreborn.display.core.wake;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Experimental, enrolled keyword detector, not speaker authentication.
 * Works on whole short utterances separated by silence; no pretrained vocabulary,
 * no raw recordings retained, no network or native runtime. All limits fixed.
 */
public final class LocalKeyword {
    public static final int RATE=16000, FRAME=320, DIM=12, MIN=12, MAX=80, PER_VOICE=3, MAX_TEMPLATES=9;
    private static final int FFT=512, BANDS=24;
    private static final double[] WINDOW=new double[FRAME];
    private static final int[] EDGE=new int[BANDS+2];
    static{
        for(int i=0;i<FRAME;i++)WINDOW[i]=0.54-0.46*Math.cos(2*Math.PI*i/(FRAME-1));
        double lo=2595*Math.log10(1+180.0/700),hi=2595*Math.log10(1+7600.0/700);
        for(int i=0;i<EDGE.length;i++){
            double hz=700*(Math.pow(10,(lo+(hi-lo)*i/(EDGE.length-1))/2595)-1);
            EDGE[i]=(int)Math.round(hz*FFT/RATE);
        }
    }
    private LocalKeyword(){}
    private static double rms(short[] pcm){
        double sum=0;for(short x:pcm)sum+=(double)x*x;return Math.sqrt(sum/pcm.length);
    }

    /**
     * Explicit 2.6-second enrollment sample; no need to cross an absolute VAD gate
     * to advance the dialog. Relative energy picks a short utterance out of quiet
     * background and rejects silence, sustained noise and overlong speech.
     * PCM lives only in this temporary capture and is discarded after conversion.
     */
    public static final class Capture {
        public static final int FRAMES=130;
        private final short[][] pcm=new short[FRAMES][];
        private final double[] energy=new double[FRAMES];
        private int count;
        public boolean accept(short[] frame){
            if(frame.length!=FRAME||count>=FRAMES)return true;
            pcm[count]=frame.clone();energy[count]=rms(frame);count++;
            return count==FRAMES;
        }
        public double level(){return count>0?energy[count-1]:0;}
        public float[][] finish(){
            if(count!=FRAMES)return null;
            double[] sorted=energy.clone();java.util.Arrays.sort(sorted);
            double noise=sorted[FRAMES/5],peak=sorted[FRAMES*94/100];
            if(peak<28||peak<noise*1.5+8)return null;
            double threshold=Math.max(24,Math.max(noise*1.5+6,peak*0.10));
            int first=-1,last=-1,voiced=0,bestFirst=-1,bestLast=-1,bestVoiced=0;
            for(int i=0;i<FRAMES;i++){
                if(energy[i]>=threshold){
                    if(last>=0&&i-last>10){
                        if(voiced>bestVoiced){bestFirst=first;bestLast=last;bestVoiced=voiced;}
                        first=-1;voiced=0;
                    }
                    if(first<0)first=i;
                    last=i;voiced++;
                }
            }
            if(voiced>bestVoiced){bestFirst=first;bestLast=last;bestVoiced=voiced;}
            int len=bestLast-bestFirst+1;
            if(bestVoiced<8||len<MIN||len>MAX)return null;
            // Reject multiple distinct speech bursts of similar size (e.g. repeating twice).
            if(bestVoiced<0.65*java.util.Arrays.stream(energy).filter(x->x>=threshold).count())return null;
            float[][] out=new float[len][];
            for(int i=0;i<len;i++)out[i]=features(pcm[bestFirst+i]);
            return out;
        }
    }
    /** VAD collects a short word plus internal gaps; waits for ~180 ms silence. */
    public static final class Segmenter {
        private final List<float[]> frames=new ArrayList<>();
        private int quiet;
        private boolean tooLong;
        private double noise=20;
        private int calibrate=12;
        public float[][] accept(short[] pcm){
            if(pcm.length!=FRAME)return null;
            double rms=rms(pcm);
            if(calibrate>0){noise=0.7*noise+0.3*rms;calibrate--;return null;}
            boolean speech=rms>Math.max(28,noise*1.8+8);
            if(speech){
                quiet=0;
                if(!tooLong){
                    if(frames.size()>=MAX){frames.clear();tooLong=true;}
                    else frames.add(features(pcm));
                }
                return null;
            }
            if(frames.isEmpty()&&!tooLong){noise=0.95*noise+0.05*Math.min(rms,noise*2+20);return null;}
            quiet++;
            if(quiet<9){
                if(!tooLong&&frames.size()<MAX)frames.add(features(pcm));
                return null;
            }
            float[][] result=null;
            if(!tooLong){
                int size=Math.max(0,frames.size()-8);
                if(size>=MIN&&size<=MAX)result=frames.subList(0,size).toArray(new float[0][]);
            }
            frames.clear();quiet=0;tooLong=false;return result;
        }
    }
    static float[] features(short[] pcm){
        double[] re=new double[FFT],im=new double[FFT];
        for(int i=0;i<FRAME;i++)re[i]=WINDOW[i]*(pcm[i]-(i>0?0.95*pcm[i-1]:0));
        for(int i=1,j=0;i<FFT;i++){
            int bit=FFT>>1;for(; (j&bit)!=0;bit>>=1)j^=bit;j^=bit;
            if(i<j){double tmp=re[i];re[i]=re[j];re[j]=tmp;}
        }
        for(int len=2;len<=FFT;len<<=1){
            double angle=-2*Math.PI/len,wr0=Math.cos(angle),wi0=Math.sin(angle);
            for(int i=0;i<FFT;i+=len){
                double wr=1,wi=0;
                for(int k=0;k<len/2;k++){
                    int a=i+k,b=a+len/2;
                    double tr=wr*re[b]-wi*im[b],ti=wr*im[b]+wi*re[b];
                    re[b]=re[a]-tr;im[b]=im[a]-ti;re[a]+=tr;im[a]+=ti;
                    double nr=wr*wr0-wi*wi0;wi=wr*wi0+wi*wr0;wr=nr;
                }
            }
        }
        double[] mel=new double[BANDS];
        for(int b=0;b<BANDS;b++){
            int a=EDGE[b],m=EDGE[b+1],z=EDGE[b+2];
            double sum=0;
            for(int k=a;k<=z;k++){
                double w=k<=m?(k-a)/(double)Math.max(1,m-a):(z-k)/(double)Math.max(1,z-m);
                sum+=w*(re[k]*re[k]+im[k]*im[k]);
            }
            mel[b]=Math.log1p(sum);
        }
        float[] out=new float[DIM];double norm=0;
        for(int c=1;c<=DIM;c++){
            double sum=0;
            for(int b=0;b<BANDS;b++)sum+=mel[b]*Math.cos(Math.PI*c*(b+0.5)/BANDS);
            out[c-1]=(float)sum;norm+=sum*sum;
        }
        norm=Math.sqrt(norm+1e-6);
        for(int i=0;i<DIM;i++)out[i]/=norm;
        return out;
    }
    private static double frame(float[] a,float[] b){
        double d=0;for(int i=0;i<DIM;i++){double x=a[i]-b[i];d+=x*x;}return d/2;
    }
    /** Whole-utterance DTW, bounded length and warp, normalized by path length. */
    public static double distance(float[][] a,float[][] b){
        if(!valid(a)||!valid(b)||a.length<0.60*b.length||a.length>1.67*b.length)return Double.POSITIVE_INFINITY;
        int n=a.length,m=b.length;
        double[] prev=new double[m+1],cur=new double[m+1];
        int[] pn=new int[m+1],cn=new int[m+1];
        java.util.Arrays.fill(prev,Double.POSITIVE_INFINITY);prev[0]=0;
        for(int i=1;i<=n;i++){
            java.util.Arrays.fill(cur,Double.POSITIVE_INFINITY);java.util.Arrays.fill(cn,0);
            for(int j=1;j<=m;j++){
                if(Math.abs(i/(double)n-j/(double)m)>0.28)continue;
                double best=prev[j-1];int count=pn[j-1];
                if(prev[j]+0.04<best){best=prev[j]+0.04;count=pn[j];}
                if(cur[j-1]+0.04<best){best=cur[j-1]+0.04;count=cn[j-1];}
                cur[j]=best+frame(a[i-1],b[j-1]);cn[j]=count+1;
            }
            double[] t=prev;prev=cur;cur=t;int[] u=pn;pn=cn;cn=u;
        }
        return pn[m]==0?Double.POSITIVE_INFINITY:prev[m]/pn[m];
    }
    private static boolean valid(float[][] a){
        if(a==null||a.length<MIN||a.length>MAX)return false;
        for(float[] f:a){
            if(f==null||f.length!=DIM)return false;
            for(float x:f)if(!Float.isFinite(x)||Math.abs(x)>1.001f)return false;
        }
        return true;
    }
    public static boolean consistent(List<float[][]> samples){
        if(samples.size()!=PER_VOICE)return false;
        for(int i=0;i<PER_VOICE;i++)for(int j=i+1;j<PER_VOICE;j++)
            if(distance(samples.get(i),samples.get(j))>0.38)return false;
        return true;
    }
    public static boolean matches(float[][] word,List<float[][]> samples){
        for(int k=0;k+PER_VOICE<=samples.size();k+=PER_VOICE){
            List<float[][]> group=samples.subList(k,k+PER_VOICE);
            if(!consistent(group))continue;
            double cross=0;
            for(int i=0;i<3;i++)for(int j=i+1;j<3;j++)cross=Math.max(cross,distance(group.get(i),group.get(j)));
            double cutoff=Math.max(0.12,Math.min(0.32,cross*1.25+0.035));
            int hits=0;
            for(float[][] template:group)if(distance(word,template)<=cutoff)hits++;
            if(hits>=2)return true;
        }
        return false;
    }
    /** Encoded features only. Raw PCM is never persisted. */
    public static byte[] encode(List<float[][]> profiles){
        int count=profiles.size();
        if(count==0)return new byte[0];
        if(count>MAX_TEMPLATES||count%PER_VOICE!=0)throw new IllegalArgumentException();
        int bytes=4;
        for(float[][] a:profiles){if(!valid(a))throw new IllegalArgumentException();bytes+=4+a.length*DIM*4;}
        ByteBuffer out=ByteBuffer.allocate(bytes).putInt(count);
        for(float[][] a:profiles){out.putInt(a.length);for(float[] f:a)for(float x:f)out.putFloat(x);}
        return out.array();
    }
    public static List<float[][]> decode(byte[] bytes){
        List<float[][]> out=new ArrayList<>();
        if(bytes==null||bytes.length==0||bytes.length>MAX_TEMPLATES*(4+MAX*DIM*4)+4)return out;
        try{
            ByteBuffer in=ByteBuffer.wrap(bytes);int n=in.getInt();
            if(n<=0||n>MAX_TEMPLATES||n%PER_VOICE!=0)return new ArrayList<>();
            for(int i=0;i<n;i++){
                int len=in.getInt();if(len<MIN||len>MAX)return new ArrayList<>();
                float[][] a=new float[len][DIM];for(float[] f:a)for(int j=0;j<DIM;j++)f[j]=in.getFloat();
                if(!valid(a))return new ArrayList<>();out.add(a);
            }
            if(in.hasRemaining())return new ArrayList<>();
            return out;
        }catch(RuntimeException ignored){return new ArrayList<>();}
    }
}
