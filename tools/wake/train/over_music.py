"""How often the wake words are heard over the display's own music, as it is and with the music taken out
by the app's own Java (MusicRemover). Needs a JDK and what loud_music.py needs.
over_music.py head.bin [phrases, default 20]: about two minutes. See ../README.md."""
import sys,os,subprocess,tempfile
phrases=int(sys.argv[2]) if len(sys.argv)>2 else 20; sys.argv=sys.argv[:2]
from loud_music import *
from scipy.signal import butter,sosfilt
ROOT=os.path.join(os.path.dirname(os.path.abspath(__file__)),"../../.."); D=tempfile.mkdtemp()
RUN='''import org.echoreborn.display.core.audio.MusicRemover;import java.nio.*;import java.nio.file.*;
public class Run{static short[] rd(String f)throws Exception{ByteBuffer b=ByteBuffer.wrap(Files.readAllBytes(Paths.get(f))).order(ByteOrder.LITTLE_ENDIAN);short[] s=new short[b.remaining()/2];b.asShortBuffer().get(s);return s;}
public static void main(String[] a)throws Exception{for(int k=0;k<a.length;k++){short[] m=rd(a[k]+"m"),r=rd(a[k]+"r"),c=new short[1280];MusicRemover q=new MusicRemover();ByteBuffer o=ByteBuffer.allocate(m.length*2).order(ByteOrder.LITTLE_ENDIAN);
for(int i=0;i+1280<=m.length;i+=1280){q.playing(java.util.Arrays.copyOfRange(r,i,i+1280),1280);System.arraycopy(m,i,c,0,1280);q.clean(c);for(short v:c)o.putShort(v);}Files.write(Paths.get(a[k]+"o"),o.array());}}}'''
open(D+"/Run.java","w").write(RUN); J=ROOT+"/app/src/main/java/org/echoreborn/display/core/audio/"
subprocess.run(["javac","-d",D,J+"Fourier.java",J+"EchoCanceller.java",J+"MusicRemover.java",D+"/Run.java"],check=True,stderr=subprocess.DEVNULL)
def speaker(x,drive):
    """A small speaker that bends at loud moments, and its way to the microphone: 5 cm of air, then the kitchen."""
    s=sosfilt(butter(2,180,"high",fs=16000,output="sos"),x/32768.); s=s/np.sqrt(np.mean(s**2)+1e-9)*.12*drive; s=np.tanh(s+.15*s*s)
    t=np.arange(6400)/16000; h=r.normal(0,1,6400)*np.exp(-6.9*t/.35); h*=.5/np.sqrt((h**2).sum()); h[:12]=0; h[4]=1; h[9]=-.35; h[17]=.2; return fftconvolve(s,h)[:len(x)]
head=heads[0]; names=[]; levels=((1000,.5),(2000,1),(3500,1.5),(7000,2))
for k in range(phrases):
    c=C[int(r.integers(len(C)))]; sp=np.concatenate((np.zeros(144000+int(r.integers(1280)),np.float32),c,np.zeros(14000,np.float32))); n=len(sp)//1280*1280; sp=far(sp[:n]); sp=sp/np.max(np.abs(sp))*5000
    v=A.sung(n); ref=np.clip(v/np.sqrt(np.mean(v**2))*3000,-32768,32767); late=int(r.integers(300,4000))
    for level,drive in levels:
        e=np.concatenate((np.zeros(late),speaker(ref,drive)))[:n]; b=f"{D}/{k}_{level}_"; names.append((b,level))
        np.clip(e/np.sqrt(np.mean(e**2))*level+sp+r.normal(0,15,n),-32768,32767).astype("<i2").tofile(b+"m"); ref.astype("<i2").tofile(b+"r")
subprocess.run(["java","-cp",D,"Run"]+[b for b,_ in names],check=True,stderr=subprocess.DEVNULL)
print(phrases,"phrases; columns are Low, Balanced, High")
for level,_ in levels:
    row=[]
    for w in "mo":
        P=[head(F.emb(np.fromfile(b+w,"<i2").astype(np.float32)[112000:])) for b,l in names if l==level]; row.append(" ".join("%3d%%"%(100*np.mean([fires(p,t)>0 for p in P])) for t in head.th))
    print("music %4d  as it is %s   |   taken out %s"%(level,*row),flush=True)
