"""How well "Hey Pepe" gets through ever louder music, and how often songs look like it.
Needs only mel.onnx, embedding_model.onnx and two voices from fetch.sh; about a minute. See ../README.md."""
import struct,sys,os
import numpy as np
from features import Feat; from augment import Aug; from tts import V
from scipy.signal import fftconvolve
b=open(os.path.join(os.path.dirname(os.path.abspath(__file__)),"../model/head.bin"),"rb").read();N,I,H=struct.unpack("<iii",b[4:16]);f=np.frombuffer(b[28:],"<f4").astype(float);at=0
def tk(*s):
    global at;n=int(np.prod(s));at+=n;return f[at-n:at].reshape(s)
m,s,fw,fb,hw,hb,ow,ob=tk(96),tk(96),tk(96,I),tk(I),tk(N*I,H),tk(H),tk(H),tk(1)[0]
F=Feat(2);q=F.emb(np.zeros(1280*30,np.float32))[-1]
def sc(x):
    e=np.concatenate((np.repeat(q[None],N,0),F.emb(x)));g=np.maximum(0,((e-m)*s)@fw+fb);W=np.lib.stride_tricks.sliding_window_view(g,(N,I))[1:,0].reshape(-1,N*I)
    return 1/(1+np.exp(-np.clip(np.maximum(0,W@hw+hb)@ow+ob,-60,60)))
r=np.random.default_rng(7);A=Aug(np.random.default_rng(5),held=True)
def far(x):
    x=x.astype(np.float32);L=5600;t=np.arange(L)/16000;h=r.normal(0,1,L)*np.exp(-6.9*t/.35);h[:60]=0;h*=.6/np.sqrt((h**2).sum());h[0]=1;return fftconvolve(x,h.astype(np.float32))[:len(x)]
def mix(x,peak,lvl):
    if peak: x=far(x);x=x/np.max(np.abs(x))*peak
    v=A.music[r.integers(len(A.music))];v=np.resize(np.roll(v,-r.integers(len(v))),len(x));v=v/np.sqrt(np.mean(v**2));return np.clip(x+v*lvl+r.normal(0,15,len(x)),-32768,32767).astype(np.float32)
en,es=V("en_GB-vctk-medium",2),V("es_ES-miro-high",2)
C=[]
for i in range(48): C.append(en.ph("hˈeɪ pˈɛpeɪ",int(i*2),r) if i%3 else es.text("Oye Pepe,",0,r))
near=(.05,.1,.2,.3)
fire=lambda p,t:bool(((p[1:]>=t)&(p[:-1]>=t)).any())
for lvl in (60,450,1000,2000,3500,5000):
    P=[]
    for c in C:
        lead=np.zeros(16000+int(r.integers(1280)),np.int16);P.append(sc(mix(np.concatenate((lead,c,np.zeros(12000,np.int16))),5000,lvl))[10:])
    print("music rms",lvl,"balanced %d%% high %d%%"%tuple(100*np.mean([fire(p,t) for p in P]) for t in (.8,.5)),"near",{t:"%d%%"%(100*np.mean([p.max()>=t for p in P])) for t in near},flush=True)
def rate(p,t,cool=190): # events with 15 s between
    n=0;i=10
    while i<len(p):
        if p[i]>=t:n+=1;i+=cool
        else:i+=1
    return n
sent=["you know I never wanted to let you go","baby tell me where you have been tonight","the paper is on the table by the pepper","we were dancing in the rain till the morning","hey people put your hands up in the air","papa said there would be days like this","can you pass me the plates please","oh baby baby how was I supposed to know","happy birthday to you my friend","hey baby come on over"]
ses=["yo te quiero más que a nada en el mundo","papá dónde está el bebé","dame un beso antes de salir","oye pero qué pasa contigo","hola bebé cómo estás","quiero bailar contigo toda la noche"]
for name,pk in (("music alone",0),("music with words over it",4000)):
  for lvl in (1000,3500):
    p=[];mins=0
    for k in range(12):
        if pk:
            parts=[]
            for j in range(12): parts+=[en.text(sent[(j+k)%10],int(r.integers(109)),r) if j%3 else es.text(ses[(j+k)%6],0,r),np.zeros(6000,np.int16)]
            x=np.concatenate(parts)
        else:x=np.zeros(16000*45,np.float32)
        y=sc(mix(x,pk,lvl));p.append(y);mins+=len(x)/960000
    print(name,lvl,"%.1f min"%mins,"wakes balanced",sum(fire(y,.8) for y in p),"near events per hour",{t:round(sum(rate(y,t) for y in p)*60/mins,1) for t in near},flush=True)
