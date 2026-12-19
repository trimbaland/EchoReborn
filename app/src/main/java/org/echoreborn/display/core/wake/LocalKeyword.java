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
    private static final int FFT=512, BANDS=24, FORMAT=0x4a563032;
    public static final int LOW=0, BALANCED=1, HIGH=2;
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

    /** One shared extraction pipeline for enrolment and runtime. */
    public static final class Capture {
        public static final int FRAMES=130;
        private final List<short[]> pcm=new ArrayList<>();
        public boolean accept(short[] frame){
            if(frame.length!=FRAME||pcm.size()>=FRAMES)return true;
            pcm.add(frame.clone());return pcm.size()==FRAMES;
        }
        public double level(){return pcm.isEmpty()?0:rms(pcm.get(pcm.size()-1));}
        public float[][] finish(){return pcm.size()==FRAMES?extract(pcm):null;}
    }
    private static float[][] extract(List<short[]> pcm){
        int n=pcm.size();if(n<MIN)return null;
        double[] energy=new double[n];for(int i=0;i<n;i++)energy[i]=rms(pcm.get(i));
        double[] sorted=energy.clone();java.util.Arrays.sort(sorted);
        double noise=sorted[n/5],peak=sorted[n-1];
        if(peak<18||peak<noise*1.35+5)return null;
        double threshold=Math.max(16,Math.max(noise*1.4+4,peak*0.025));
        int first=-1,last=-1,voiced=0,bestFirst=-1,bestLast=-1,bestVoiced=0,total=0;
        for(int i=0;i<n;i++){
            if(energy[i]>=threshold){
                total++;
                if(last>=0&&i-last>12){
                    if(voiced>bestVoiced){bestFirst=first;bestLast=last;bestVoiced=voiced;}
                    first=-1;voiced=0;
                }
                if(first<0)first=i;
                last=i;voiced++;
            }
        }
        if(voiced>bestVoiced){bestFirst=first;bestLast=last;bestVoiced=voiced;}
        int len=bestLast-bestFirst+1;
        if(bestVoiced<8||len<MIN||len>MAX||bestVoiced<0.65*total)return null;
        // Estimate per-band ambient power from quiet frames, then subtract it
        // consistently in both paths. Avoid normalising silence as speech.
        double[] floor=new double[BANDS];int quiet=0;
        for(int i=0;i<n;i++)if(energy[i]<=Math.max(noise*1.25+3,16)&&quiet<32){
            double[] mel=melPowers(pcm.get(i));for(int j=0;j<BANDS;j++)floor[j]+=mel[j];quiet++;
        }
        for(int j=0;j<BANDS;j++)floor[j]/=Math.max(1,quiet);
        float[][] out=new float[len][];
        for(int i=0;i<len;i++)out[i]=features(pcm.get(bestFirst+i),floor);
        // Three-frame smoothing reduces hop alignment and pitch variation.
        float[][] smoothed=new float[len][DIM];
        for(int i=0;i<len;i++){
            double norm=0;
            for(int d=0;d<DIM;d++){
                float v=out[i][d]*2+out[Math.max(0,i-1)][d]+out[Math.min(len-1,i+1)][d];
                smoothed[i][d]=v;norm+=v*v;
            }
            norm=Math.sqrt(norm+1e-6);for(int d=0;d<DIM;d++)smoothed[i][d]/=norm;
        }
        return smoothed;
    }
    /** Adaptive energy gate. Bounded pre-roll keeps initial consonants; the exact
     * same extractor trims trailing silence and normalises enrollment/detection. */
    public static final class Segmenter {
        private final short[][] before=new short[20][FRAME];
        private int beforePos,beforeCount;
        private final List<short[]> active=new ArrayList<>();
        private final double[] history=new double[80];
        private final int sensitivity;
        private int historySize,historyPos,frameCount,quiet;
        private boolean tooLong;
        private double noise=12;
        public Segmenter(){this(BALANCED);}
        public Segmenter(int sensitivity){this.sensitivity=Math.max(LOW,Math.min(HIGH,sensitivity));}
        public double noise(){return noise;}
        public float[][] accept(short[] pcm){
            if(pcm.length!=FRAME)return null;
            double rms=rms(pcm);
            history[historyPos]=rms;historyPos=(historyPos+1)%history.length;historySize=Math.min(historySize+1,history.length);
            if(++frameCount%8==0&&(active.isEmpty()||tooLong)){
                double[] recent=java.util.Arrays.copyOf(history,historySize);java.util.Arrays.sort(recent);
                double measured=recent[Math.max(0,historySize/5)];noise=Math.max(1,measured);
            }
            double ratio=sensitivity==HIGH?1.30:sensitivity==LOW?1.85:1.52;
            double gate=Math.max(sensitivity==HIGH?15:22,noise*ratio+4);
            boolean speech=rms>gate;
            if(frameCount<=12){remember(pcm);return null;}
            if(active.isEmpty()&&!tooLong){
                if(!speech){remember(pcm);return null;}
                for(int i=0;i<beforeCount;i++)active.add(before[(beforePos-beforeCount+i+before.length)%before.length].clone());
                beforeCount=0;quiet=0;
            }
            if(!tooLong){
                active.add(pcm.clone());
                if(active.size()>Capture.FRAMES){active.clear();tooLong=true;}
            }
            quiet=speech?0:quiet+1;
            if(quiet<15)return null;
            float[][] word=tooLong?null:extract(active);
            active.clear();tooLong=false;quiet=0;remember(pcm);return word;
        }
        private void remember(short[] pcm){System.arraycopy(pcm,0,before[beforePos],0,FRAME);beforePos=(beforePos+1)%before.length;beforeCount=Math.min(beforeCount+1,before.length);}
    }
    static float[] features(short[] pcm){return features(pcm,new double[BANDS]);}
    private static double[] melPowers(short[] pcm){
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
            mel[b]=sum;
        }
        return mel;
    }
    private static float[] features(short[] pcm,double[] floor){
        double[] mel=melPowers(pcm);double max=1;
        for(int b=0;b<BANDS;b++){mel[b]=Math.max(0,mel[b]-floor[b]*1.1);max=Math.max(max,mel[b]);}
        // Dynamic floor keeps gain changes from shifting spectral shape.
        for(int b=0;b<BANDS;b++)mel[b]=Math.log(Math.max(max*0.0003,Math.max(floor[b]*0.07,mel[b])));
        float[] out=new float[DIM];double norm=0;
        for(int c=1;c<=DIM;c++){
            double sum=0;
            for(int b=0;b<BANDS;b++)sum+=mel[b]*Math.cos(Math.PI*c*(b+0.5)/BANDS);
            sum*=c<=4?1.0:c<=8?0.78:0.48;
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
        if(!valid(a)||!valid(b)||a.length<0.53*b.length||a.length>1.88*b.length)return Double.POSITIVE_INFINITY;
        int n=a.length,m=b.length;
        double[] prev=new double[m+1],cur=new double[m+1];
        int[] pn=new int[m+1],cn=new int[m+1];
        java.util.Arrays.fill(prev,Double.POSITIVE_INFINITY);prev[0]=0;
        for(int i=1;i<=n;i++){
            java.util.Arrays.fill(cur,Double.POSITIVE_INFINITY);java.util.Arrays.fill(cn,0);
            for(int j=1;j<=m;j++){
                if(Math.abs(i/(double)n-j/(double)m)>0.35)continue;
                double best=prev[j-1];int count=pn[j-1];
                if(prev[j]+0.04<best){best=prev[j]+0.04;count=pn[j];}
                if(cur[j-1]+0.04<best){best=cur[j-1]+0.04;count=cn[j-1];}
                double early=i<=Math.max(4,n/3)&&j<=Math.max(4,m/3)?2.6:1.0;
                cur[j]=best+early*frame(a[i-1],b[j-1]);cn[j]=count+1;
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
    /** Compute thresholds once per armed microphone, not on every utterance. */
    public static final class Matcher {
        private final List<float[][]> samples;
        private final double[] thresholds;
        public Matcher(List<float[][]> samples,int sensitivity){
            this.samples=new ArrayList<>(samples);
            thresholds=new double[samples.size()/PER_VOICE];
            for(int group=0;group<thresholds.length;group++){
                List<float[][]> p=this.samples.subList(group*PER_VOICE,group*PER_VOICE+PER_VOICE);
                if(!consistent(p)){thresholds[group]=-1;continue;}
                double cross=0;
                for(int i=0;i<3;i++)for(int j=i+1;j<3;j++)cross=Math.max(cross,distance(p.get(i),p.get(j)));
                double lower=sensitivity==HIGH?0.235:sensitivity==LOW?0.15:0.19;
                double upper=sensitivity==HIGH?0.265:sensitivity==LOW?0.21:0.245;
                thresholds[group]=Math.max(lower,Math.min(upper,cross*1.3+0.07));
            }
        }
        public double score(float[][] word){
            double best=Double.POSITIVE_INFINITY;
            for(int group=0;group<thresholds.length;group++){
                if(thresholds[group]<=0)continue;
                double[] d=new double[3];
                for(int j=0;j<3;j++)d[j]=distance(word,samples.get(group*3+j));
                java.util.Arrays.sort(d);
                // Require two independent examples, not just one lucky match.
                best=Math.min(best,d[1]/thresholds[group]);
            }
            return best;
        }
        public boolean matches(float[][] word){return score(word)<=1.0;}
    }
    public static boolean matches(float[][] word,List<float[][]> samples){return new Matcher(samples,BALANCED).matches(word);}
    /** Encoded features only. Raw PCM is never persisted. */
    public static byte[] encode(List<float[][]> profiles){
        int count=profiles.size();
        if(count==0)return new byte[0];
        if(count>MAX_TEMPLATES||count%PER_VOICE!=0)throw new IllegalArgumentException();
        int bytes=8;
        for(float[][] a:profiles){if(!valid(a))throw new IllegalArgumentException();bytes+=4+a.length*DIM*4;}
        ByteBuffer out=ByteBuffer.allocate(bytes).putInt(FORMAT).putInt(count);
        for(float[][] a:profiles){out.putInt(a.length);for(float[] f:a)for(float x:f)out.putFloat(x);}
        return out.array();
    }
    public static List<float[][]> decode(byte[] bytes){
        List<float[][]> out=new ArrayList<>();
        if(bytes==null||bytes.length==0||bytes.length>MAX_TEMPLATES*(4+MAX*DIM*4)+8)return out;
        try{
            ByteBuffer in=ByteBuffer.wrap(bytes);if(in.getInt()!=FORMAT)return new ArrayList<>();int n=in.getInt();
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
