"""A raised voice made from an ordinary one, and how well shouts are heard.
Loud speech is not just more of the same: the pitch rises, the strength moves up into 1-4 kHz, vowels
lengthen, and close to the display it goes over the top of the microphone's scale and is cut off flat.
shout.py head.bin [other.bin ...]: voices no version was trained on. About a minute. See ../README.md."""
import sys,os;sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
import numpy as np, pyworld
def shout(x,r,how=None):
    """int16 in, float peak 1 out. how: 0 a little raised to 1 a full shout."""
    how=r.uniform(.2,1) if how is None else how; x=x.astype(np.float64)/32768; f0,t=pyworld.harvest(x,16000,f0_floor=60,f0_ceil=500); sp=pyworld.cheaptrick(x,f0,t,16000); ap=pyworld.d4c(x,f0,t,16000)
    v=f0>0
    if v.any(): m=np.median(f0[v]); up=1+how*r.uniform(.25,.9); f0=np.where(v,np.minimum(600,m*up*(f0/m)**r.uniform(.8,1.4)),0)
    f=np.fft.rfftfreq((sp.shape[1]-1)*2,1/16000); lift=how*(np.interp(f,[0,300,900,1500,4000,8000],[-8,-5,2,9,8,3])+r.uniform(-2,2)); sp=sp*10**(lift/10); w=1+how*r.uniform(.02,.12)
    k=np.fft.rfftfreq((sp.shape[1]-1)*2); sp=np.array([np.interp(f/w,f,s) for s in sp]); y=pyworld.synthesize(f0,sp,ap**(1/(1+how)),16000,5*(1+how*r.uniform(0,.35))); 
    e=np.maximum(1e-4,np.sqrt(np.convolve(y*y,np.ones(800)/800,"same"))); y=y*(e/e.max())**(-.3*how); return (y/(np.max(np.abs(y))+1e-9)).astype(np.float32)
if __name__=="__main__":
    from loud_music import Head,fires,far,C,r,F,heads,A
    def ear(x,peak,music,gap=.35):
        y=np.concatenate((np.zeros(24000+int(r.integers(1280)),np.float32),x,np.zeros(12000,np.float32))); y=far(y); y=y/np.max(np.abs(y))*peak; 
        if music: v=A.sung(len(y)); y=y+v/np.sqrt(np.mean(v**2))*music
        return np.clip(y+r.normal(0,15,len(y)),-32768,32767).astype(np.float32)
    print(len(C),"wake phrases; columns are Low, Balanced, High for each head")
    S={"ordinary":[c/np.max(np.abs(c)) for c in C],"raised":[shout(c,r,.45) for c in C],"shouted":[shout(c,r,1) for c in C]}
    for name,peak,music in (("ordinary",5000,0),("ordinary",20000,0),("ordinary",65000,0),("ordinary",200000,0),("raised",20000,0),("shouted",5000,0),("shouted",20000,0),("shouted",65000,0),("shouted",200000,0),("shouted",20000,2000),("shouted",65000,2000)):
        E=[F.emb(ear(x,peak,music)) for x in S[name]]
        print("%-8s peak %6d music %4d  "%(name,peak,music)+"   |   ".join(" ".join("%3d%%"%(100*np.mean([fires(p,t)>0 for p in P])) for t in h.th) for h in heads for P in [[h(e) for e in E]]),flush=True)
