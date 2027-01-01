"""More examples for prepare.py's: raised and shouted voices, some of them over the top of the microphone's scale.
Shouted talk and lookalikes are included, so that loudness by itself never counts. Run for 0, 1, 2 and 3.
Work folder: /tmp/wake. See ../README.md."""
import sys,pickle,time,os;sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
import numpy as np
from augment import Aug; from features import Feat; from shout import shout
part=int(sys.argv[1]); sh=part%2; r=np.random.default_rng(4000+part); A=Aug(r); H=Aug(np.random.default_rng(5000+part),held=True); F=Feat(1); t0=time.time()
g="/tmp/wake/g/"; L=lambda n: pickle.load(open(g+n,"rb"))
W=(L(f"words_{sh}.pkl")+L(f"kok_{sh}.pkl"))[part//2::2]; T=L(f"talk_train_{sh}.pkl")[part//2::2]; TH=L(f"talk_held_{sh}.pkl")[part//2::2]; A.babble=[t[4] for t in T[:200]]; H.babble=[t[4] for t in TH[:100]]
E=[];Y=[];M=[]
def over(y,G): # a shout near the display: up to six times louder than it can measure, then room, music and noise as usual
    peak=float(np.exp(r.uniform(np.log(4000),np.log(200000)))); z=G.finish(y,peak=min(peak,32000),loud=.45 if r.random()<.6 else 0); return np.clip(z*max(1,peak/32000),-32768,32767).astype(np.float32)
def put(x,end,kind,lang,held):
    x=x[:len(x)//1280*1280]; e=F.emb(x).astype(np.float16); t=(np.arange(len(e))+1)*.08; l=np.zeros(len(e),np.int8)
    if end is not None: l[(t>=end-.28)&(t<=end+.62)]=-1; l[(t>=end-.04)&(t<=end+.36)]=1 if kind=="pos" else 2
    l[:6]=-1; E.append(e); Y.append(l); M.append((kind,lang,held,end))
for kind,lang,held,spk,x,_ in W:
    for _ in range({"pos":3,"bare":1,"adv":2}[kind]):
        try: w=shout(x,r)
        except Exception: continue
        y=np.concatenate((np.zeros(int(r.uniform(.9,1.6)*16000),np.float32),w,np.zeros(int(r.uniform(.7,1)*16000),np.float32)))
        put(over(y,H if held else A),(len(y)*0+np.nonzero(y)[0][-1]+1-400)/16000 if kind!="adv" else None,kind,lang,held)
print("words",part,len(E),round(time.time()-t0),flush=True)
for items,G,held in ((T,A,False),(TH,H,True)):
    for k in range(0,len(items)//3,5):
        parts=[]
        for t in items[k:k+5]: parts+=[shout(t[4],r)*r.uniform(.5,1),np.zeros(int(r.uniform(.1,.9)*16000),np.float32)]
        put(over(np.concatenate(parts),G),None,"talk",items[k][1],held)
off=np.cumsum([0]+[len(e) for e in E]); np.savez(g+f"feat_{part+2}.npz",E=np.concatenate(E),L=np.concatenate(Y),off=off); pickle.dump(M,open(g+f"meta_{part+2}.pkl","wb")); print("DONE",part,len(E),round(off[-1]*.08/3600,2),"h",round(time.time()-t0),flush=True)
