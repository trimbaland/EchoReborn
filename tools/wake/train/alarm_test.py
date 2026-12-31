"""Is "Hey Pepe" heard over the ringing alarm, and can the alarm set it off?
Needs only mel.onnx, embedding_model.onnx and two voices from fetch.sh, and a JDK, which makes
the app's own chime. About 50 s; "old" as well compares the chime used before 0.9.1. See ../README.md."""
import os,struct,sys,subprocess,tempfile
import numpy as np
from scipy.signal import fftconvolve,resample_poly
from features import Feat; from tts import V
SR=16000;HERE=os.path.dirname(os.path.abspath(__file__));ROOT=os.path.join(HERE,"../../..")
b=open(os.path.join(HERE,"../model/head.bin"),"rb").read();N,I,H=struct.unpack("<iii",b[4:16]);f=np.frombuffer(b[28:],"<f4").astype(float);at=0
def tk(*s):
    global at;n=int(np.prod(s));at+=n;return f[at-n:at].reshape(s)
m,s,fw,fb,hw,hb,ow,ob=tk(96),tk(96),tk(96,I),tk(I),tk(N*I,H),tk(H),tk(H),tk(1)[0]
F=Feat(2);q=F.emb(np.zeros(1280*30,np.float32))[-1];r=np.random.default_rng(3)
def score(x):
    e=np.concatenate((np.repeat(q[None],N,0),F.emb(x)));g=np.maximum(0,((e-m)*s)@fw+fb);W=np.lib.stride_tricks.sliding_window_view(g,(N,I))[1:,0].reshape(-1,N*I)
    return 1/(1+np.exp(-np.clip(np.maximum(0,W@hw+hb)@ow+ob,-60,60)))
fire=lambda p,t:bool(((p[1:]>=t)&(p[:-1]>=t)).any())
def chime():
    with tempfile.TemporaryDirectory() as d:
        open(d+"/Dump.java","w").write("package org.echoreborn.display.core.audio;public class Dump{public static void main(String[] a)throws Exception{var o=new java.io.DataOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(a[0])));for(short s:Chime.pcm())o.writeShort(s);o.close();}}")
        subprocess.run(["javac","-d",d,ROOT+"/app/src/main/java/org/echoreborn/display/core/audio/Chime.java",d+"/Dump.java"],check=True)
        subprocess.run(["java","-cp",d,"org.echoreborn.display.core.audio.Dump",d+"/pcm"],check=True)
        return resample_poly(np.fromfile(d+"/pcm",">i2").astype(float),320,441)
def old():
    x=np.zeros(int(SR*3.2));t=np.arange(int(.2*SR))/SR;e=np.minimum(1,np.minimum(t/.008,(.2-t)/.05))
    for a in range(2):
        for n,f in enumerate((880,1108.7,1318.5)): k=int((a*.8+n*.25)*SR);x[k:k+len(t)]=e*(np.sin(2*np.pi*f*t)*.8+np.sin(4*np.pi*f*t)*.2)
    return x
L=int(.4*SR);h=r.normal(0,1,L)*np.exp(-6.9*np.arange(L)/SR/.4);h[:60]=0;h*=.45/np.sqrt((h**2).sum());h[0]=1
room=lambda x:fftconvolve(x,h)[:len(x)]
en,es=V("en_GB-vctk-medium",2),V("es_ES-miro-high",2);C=[]
for i in range(56): C.append((en.ph(("hˈeɪ pˈɛpeɪ","ˈɔɪjeɪ pˈɛpeɪ")[i%2],int(i*1.9),r) if i%7<4 else es.text(("Oye Pepe,","Hola Pepe,")[i%2],0,r)).astype(float))
for name,a in [("chime",chime())]+[("chime before 0.9.1",old())]*("old" in sys.argv):
    for peak in (3000,8000,20000):
        hit=np.zeros(3);loop=np.tile(a,int(np.ceil(9*SR/len(a)))+1)
        for c in C:
            v=room(np.concatenate((np.zeros(int(2.5*SR)),c,np.zeros(int(1.2*SR)))));v*=5000/np.abs(v).max();o=int(r.integers(len(a)))
            bed=room(loop[o:o+len(v)]);p=score(np.clip(v+bed*peak/np.abs(bed).max()+r.normal(0,40,len(v)),-32768,32767).astype(np.float32));hit+=[fire(p,t) for t in (.5,.8,.95)]
        bed=room(np.tile(a,int(900*SR/len(a))));p=score(np.clip(bed*peak/np.abs(bed).max()+r.normal(0,40,len(bed)),-32768,32767).astype(np.float32))
        print("%-18s peak %5d, voice 5000: heard at High, Balanced, Low %s | set off alone in 15 min %s"%(name,peak," ".join("%3d%%"%(100*x/len(C)) for x in hit),[fire(p,t) for t in (.5,.8,.95)]),flush=True)
