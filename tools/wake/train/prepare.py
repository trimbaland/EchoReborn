"""Mixes everything and stores embeddings with labels.
Work folder: /tmp/wake. See ../README.md."""
# augment + extract features. arg: shard 0/1
import sys,pickle,glob,random,time;sys.path.insert(0,__import__("os").path.dirname(__import__("os").path.abspath(__file__)))
import numpy as np, soundfile as sf
from augment import Aug; from features import Feat
sh=int(sys.argv[1]); rng=np.random.default_rng(900+sh); A=Aug(rng); H=Aug(np.random.default_rng(1900+sh),held=True); F=Feat(1); t0=time.time(); r=rng
W=pickle.load(open(f"g/words_{sh}.pkl","rb"))+(pickle.load(open(f"g/kok_{sh}.pkl","rb")) if glob.glob(f"g/kok_{sh}.pkl") else [])
T=pickle.load(open(f"g/talk_train_{sh}.pkl","rb")); TH=pickle.load(open(f"g/talk_held_{sh}.pkl","rb"))
A.babble=[t[4] for t in T[:400]]; H.babble=[t[4] for t in TH[:200]]
E=[];L=[];M=[]   # features, labels (1 pos,0 neg,-1 ignore), meta
def put(x,lab_end,kind,lang,held,start=None):
    n=len(x)//1280*1280; x=x[:n]; e=F.emb(x).astype(np.float16); t=(np.arange(len(e))+1)*.08; l=np.zeros(len(e),np.int8)
    if lab_end is not None:
        l[(t>=lab_end-.28)&(t<=lab_end+.62)]=-1
        if kind!="bare": l[(t>=lab_end-.04)&(t<=lab_end+.36)]=1
        else: l[(t>=lab_end-.04)&(t<=lab_end+.36)]=2
    l[:6]=-1 if lab_end is None else l[:6]
    E.append(e);L.append(l);M.append((kind,lang,held,lab_end))
def follow(G,talk,lang):
    c=[k for k in talk if k[1]==lang]; b=c[r.integers(len(c))][4].astype(np.float32); return b[:int(r.uniform(.8,2.2)*16000)]
for kind,lang,held,spk,x,txt in W:
    G=H if held else A; talk=TH if held else T; reps={"pos":4,"bare":3,"adv":2}[kind] if not held else (3 if kind!="adv" else 2)
    for _ in range(reps):
        w=G.speed(x); w=w/np.max(np.abs(w)); lead=np.zeros(int(r.uniform(.9,1.9)*16000),np.float32)
        if r.random()<.25: q=follow(G,talk,lang)/30000*r.uniform(.3,1); q=q[:len(lead)-3200] if len(lead)>6400 else q[:0]; lead[:len(q)]=q
        tail=np.zeros(int(r.uniform(.7,1.0)*16000),np.float32)
        if r.random()<.55: q=follow(G,talk,lang)/30000*r.uniform(.7,1.1); tail=np.concatenate((np.zeros(int(r.uniform(0,.3)*16000),np.float32),q))
        y=np.concatenate((lead,w,tail)); end=(len(lead)+len(w)-400)/16000
        put(G.finish(y),end if kind!="adv" else None,kind,lang,held)
print("words",sh,len(E),round(time.time()-t0),flush=True)
def stream(items,G,kind,held,reps=1):
    for _ in range(reps):
        i=0; items=list(items); random.Random(int(r.integers(1e9))).shuffle(items)
        while i<len(items):
            parts=[];n=0;lang=items[i][1]
            while i<len(items) and n<16000*20:
                w=G.speed(items[i][4]).astype(np.float32); w=w/(np.max(np.abs(w))+1e-6)*r.uniform(.4,1); g=np.zeros(int(r.uniform(.05,.9)*16000),np.float32); parts+= [w,g]; n+=len(w)+len(g); i+=1
            put(G.finish(np.concatenate(parts)),None,kind,lang,held)
stream(T,A,"talk",False,2); stream(TH,H,"talk",True,1); print("talk",sh,len(E),round(time.time()-t0),flush=True)
real=sorted(glob.glob("data/wake-word-benchmark/audio/*/*.*"))+sorted(glob.glob("data/Precise-Community-Data/**/*.wav",recursive=True)); real=[f for f in real if "multiple" not in f][sh::2]
RT=[];RH=[]
for k,f in enumerate(real):
    try: x,sr=sf.read(f,dtype="int16")
    except Exception: continue
    if sr!=16000 or len(x)<8000: continue
    (RH if (hash(f.split("/")[-1][:12])%3==0 if False else k%3==0) else RT).append(("real","mix",k%3==0,f,x[:16000*30],""))
for f_,items,held in ((0,RH,True),(1,RT,False)):
    for it in items: put(np.clip(it[4].astype(np.float32),-32768,32767),None,"real","mix",held) if len(it[4])>16000 else None
stream(RT,A,"real",False,1)
for G,held in ((A,False),(H,True)):
    for f in G.esc[sh::2]: 
        x=G.esc_clip(f); put(np.clip(x/(np.max(np.abs(x))+1e-6)*np.exp(r.uniform(np.log(300),np.log(20000)))+r.normal(0,8,len(x)),-32768,32767).astype(np.float32),None,"noise","x",held)
    for m in G.music: put((m*np.exp(r.uniform(np.log(500),np.log(15000)))).astype(np.float32),None,"music","x",held)
off=np.cumsum([0]+[len(e) for e in E]); np.savez(f"g/feat_{sh}.npz",E=np.concatenate(E),L=np.concatenate(L),off=off); pickle.dump(M,open(f"g/meta_{sh}.pkl","wb")); print("DONE",sh,len(E),round(off[-1]*.08/3600,2),"h",round(time.time()-t0),flush=True)
