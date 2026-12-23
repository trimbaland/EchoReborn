# Is the wake word heard over a ringing alarm, and can the alarm set it off? Same voices as kitchen_test.py.
import sys,pickle;sys.path.insert(0,"/tmp/wake/s")
import numpy as np, scipy.signal as ss
from feat import Feat; from train import fires; from tts import V
p=pickle.load(open("/tmp/wake/g/m_big.pkl","rb")); N=p["hw"].shape[0]//p["fw"].shape[1]; F=Feat(2); r=np.random.default_rng(3); q=F.emb(np.zeros(1280*30,np.float32))[-1]
def score(x):
    e=F.emb(x); e=np.concatenate((np.repeat(q[None],N,0),e)); W=np.lib.stride_tricks.sliding_window_view(e,(N,96))[1:,0]
    h=np.maximum(0,((W-p["m"])*p["s"])@p["fw"]+p["fb"]).reshape(len(W),-1); z=np.maximum(0,h@p["hw"]+p["hb"])@p["ow"]+p["ob"]; return 1/(1+np.exp(-np.clip(z,-60,60)))
SR=16000
def tone(cycle,notes=(880,1108.7,1318.5),gap=.25):
    x=np.zeros(int(SR*cycle)); 
    for n,f in enumerate(notes):
        t=np.arange(int(.2*SR))/SR; e=np.minimum(1,np.minimum(t/.008,(.2-t)/.05)); s=int(n*gap*SR); x[s:s+len(t)]=e*(np.sin(2*np.pi*f*t)*.8+np.sin(4*np.pi*f*t)*.2)
    return x
def digital(cycle=1.0):
    x=np.zeros(int(SR*cycle)); 
    for k in range(4):
        t=np.arange(int(.07*SR))/SR; s=int(k*.13*SR); x[s:s+len(t)]=np.sign(np.sin(2*np.pi*2000*t))*.5
    return x
L=int(.4*SR); tt=np.arange(L)/SR; h=r.normal(0,1,L)*np.exp(-6.9*tt/.4); h[:60]=0; h/=np.sqrt((h**2).sum()); h*=.45; h[0]=1
def room(x): return ss.fftconvolve(x,h)[:len(x)]
def twice(cycle):
    x=np.zeros(int(SR*cycle)); a=tone(1.0)[:int(.75*SR)]; x[:len(a)]=a; x[int(.8*SR):int(.8*SR)+len(a)]=a; return x
A={"built-in chime":twice(3.2),"one phrase, 3 s":tone(3.0),"digital beeps":digital()}
en=[("en_GB-vctk-medium",s) for s in range(0,109,9)]+[("en_GB-northern_english_male-medium",0),("en_GB-jenny_dioco-medium",0),("en_GB-aru-medium",1)]; VV={}
def get(n):
    if n not in VV: VV[n]=V(n,2)
    return VV[n]
clips=[]
for n,s in en:
    for g in ("hˈeɪ pˈɛpeɪ","ˈɔɪjeɪ pˈɛpeɪ"): clips.append(get(n).ph(g,s,r).astype(np.float64))
for k in range(24): clips.append(get("es_ES-miro-high" if k%2 else "es_MX-claude-high").text(("Oye Pepe,","Hola Pepe,")[k//2%2],0,r).astype(np.float64))
print("clips",len(clips))
TH=(.5,.8,.95) # High, Balanced, Low
for name,a in A.items():
    for peak in (3000,8000,20000):
        lp=np.tile(a,int(np.ceil(8*SR/len(a)))+1)
        hit=np.zeros(3)
        for c in clips:
            v=room(np.concatenate((np.zeros(int(2.5*SR)),c,np.zeros(int(1.2*SR))))); v=v/np.abs(v).max()*5000
            o=int(r.integers(len(a))); bed=room(lp[o:o+len(v)]); bed=bed/np.abs(bed).max()*peak
            s=score(np.clip(v+bed+r.normal(0,40,len(v)),-32768,32767).astype(np.float32)); hit+=[len(fires(s,t))>0 for t in TH]
        bed=room(np.tile(a,int(900*SR/len(a)))); s=score(np.clip(bed/np.abs(bed).max()*peak+r.normal(0,40,len(bed)),-32768,32767).astype(np.float32))
        print("%-22s alarm peak %5d vs voice 5000: heard %s  | false in 15 min %s"%(name,peak," ".join("%3d%%"%(100*x/len(clips)) for x in hit),[len(fires(s,t)) for t in TH]),flush=True)
