"""How well the wake words get through ever louder music, and how often songs look like them.
Only voices, sentences and tunes no version was trained on. Needs g/talk_held_*.pkl from generate_talk.py.
loud_music.py head.bin [other.bin ...]: every head hears exactly the same audio. About two minutes. See ../README.md."""
import struct,sys,os,pickle;sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
import numpy as np
from features import Feat; from augment import Aug; from tts import V; from scipy.signal import fftconvolve
class Head:
    def __init__(s,path):
        b=open(path,"rb").read(); s.N,s.I,H=struct.unpack("<iii",b[4:16]); s.th=struct.unpack("<3f",b[16:28]); f=np.frombuffer(b[28:],"<f4").astype(float); o=0; s.w=[]
        for n in ((96,),(96,),(96,s.I),(s.I,),(s.N*s.I,H),(H,),(H,),(1,)): k=int(np.prod(n)); s.w.append(f[o:o+k].reshape(n)); o+=k
    def __call__(s,e):
        m,sc,fw,fb,hw,hb,ow,ob=s.w; e=np.concatenate((np.repeat(Q[None],s.N,0),e)); g=np.maximum(0,((e-m)*sc)@fw+fb); W=np.lib.stride_tricks.sliding_window_view(g,(s.N,s.I))[1:,0].reshape(-1,s.N*s.I)
        return 1/(1+np.exp(-np.clip(np.maximum(0,W@hw+hb)@ow+ob,-60,60)))
F=Feat(4); Q=F.emb(np.zeros(1280*30,np.float32))[-1]; heads=[Head(p) for p in sys.argv[1:]]; r=np.random.default_rng(77); A=Aug(np.random.default_rng(5),held=True)
talk=[t for i in (0,1) for t in pickle.load(open(f"/tmp/wake/g/talk_held_{i}.pkl","rb"))]; A.babble=[t[4] for t in talk[:300]]
def far(x):
    t=np.arange(5600)/16000; h=r.normal(0,1,5600)*np.exp(-6.9*t/.35); h[:60]=0; h*=.6/np.sqrt((h**2).sum()); h[0]=1; return fftconvolve(x.astype(np.float32),h.astype(np.float32))[:len(x)]
def over(x,level):
    if np.any(x): x=far(x); x=x/np.max(np.abs(x))*5000
    v=A.sung(len(x)); return np.clip(x+v/np.sqrt(np.mean(v**2))*level+r.normal(0,15,len(x)),-32768,32767).astype(np.float32)
def fires(p,t,dt=25):
    c=h=n=0
    for v in p[8:]:
        if h: h-=1; c=0; continue
        c=c+1 if v>=t else 0
        if c==2: n+=1; h=dt; c=0
    return n
C=[]
for n,ids in (("en_GB-vctk-medium",range(0,109,6)),("en_GB-aru-medium",(1,5)),("en_GB-northern_english_male-medium",(0,0)),("en_GB-jenny_dioco-medium",(0,0))):
    v=V(n,4); C+=[v.ph(p,i,r) for i in ids for p in ("hˈeɪ pˈɛpeɪ","ˈɔɪjeɪ pˈɛpeɪ")]
for n in ("es_ES-miro-high","es_MX-claude-high"): v=V(n,4); C+=[v.text(p,0,r) for p in ("Oye Pepe,","Hola Pepe,","Hey Pepe,")*4]
if __name__=="__main__":
    print(len(C),"wake phrases, peak 5000; columns are Low, Balanced, High, then at least 0.2 (half heard)")
    for level in (60,450,1000,2000,3500):
        E=[F.emb(over(np.concatenate((np.zeros(24000+int(r.integers(1280)),np.int16),c,np.zeros(12000,np.int16))),level)) for c in C]
        print("music %4d  "%level+"   |   ".join(" ".join("%3d%%"%(100*np.mean([fires(p,t)>0 for p in P])) for t in h.th)+"  %3d%%"%(100*np.mean([p[8:].max()>=.2 for p in P])) for h in heads for P in [[h(e) for e in E]]),flush=True)
    for name,level,said in (("songs only",1500,0),("household talk over quiet music",300,1),("talk over loud music",1500,1)):
        n=0;S=[[0,0,0,0] for _ in heads]
        for k in range(40):
            x=np.concatenate([np.concatenate((t[4],np.zeros(5000,np.int16))) for t in (talk[300+(k*6+j)%(len(talk)-300)] for j in range(6))]) if said else np.zeros(16000*30,np.float32)
            e=F.emb(over(x,level)); n+=len(x)
            for q,h in zip(S,heads):
                p=h(e)
                for i,t in enumerate(h.th): q[i]+=fires(p,t)
                q[3]+=fires(p,.2,187)
        print("%s, %.2f h: "%(name,n/57.6e6)+"   |   ".join(str(q) for q in S),flush=True)
