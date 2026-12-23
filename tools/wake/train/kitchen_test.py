# Fixed, realistic conditions; only voices and sentences no version was trained on. arg: model pickle
import sys,pickle;sys.path.insert(0,"/tmp/wake/s")
import numpy as np
from feat import Feat; from train import fires; from aug import Aug; from tts import V
p=pickle.load(open(sys.argv[1],"rb")); N=p["hw"].shape[0]//p["fw"].shape[1]; F=Feat(2); r=np.random.default_rng(77); q=F.emb(np.zeros(1280*30,np.float32))[-1]
b=open("/home/claude/trimbaland/echoreborn/tools/wake/model/head.bin","rb").read(); b0=np.frombuffer(b[8:12],"<f4")[0]; w=np.frombuffer(b[12:],"<f4").reshape(8,96)
def both(x):
    e=F.emb(x); e=np.concatenate((np.repeat(q[None],N,0),e)); W=np.lib.stride_tricks.sliding_window_view(e,(N,96))[1:,0]
    h=np.maximum(0,((W-p["m"])*p["s"])@p["fw"]+p["fb"]).reshape(len(W),-1); z=np.maximum(0,h@p["hw"]+p["hb"])@p["ow"]+p["ob"]; o=(W[:,-8:]*w).sum((1,2))+b0
    return 1/(1+np.exp(-np.clip(z,-60,60))),1/(1+np.exp(-np.clip(o,-60,60)))
H=Aug(np.random.default_rng(5),held=True)
def mix(x,peak,noise,lvl,far):
    x=x.astype(np.float32); 
    if far:
        rt=.35; L=int(rt*16000); t=np.arange(L)/16000; h=r.normal(0,1,L)*np.exp(-6.9*t/rt); h[:60]=0; h/=np.sqrt((h**2).sum()); h*=.6; h[0]=1; x=__import__('scipy.signal',fromlist=['x']).fftconvolve(x,h.astype(np.float32))[:len(x)]
    x=x/np.max(np.abs(x))*peak; v=r.normal(0,1,len(x)) if noise is None else H.esc_clip(noise) if isinstance(noise,str) else H.music[r.integers(len(H.music))]
    v=np.resize(v,len(x)); v=v/np.sqrt(np.mean(v**2)+1e-9); return np.clip(x+v*lvl+r.normal(0,15,len(x)),-32768,32767).astype(np.float32)
import glob; esc={c:[f for f in H.esc if f.endswith("-%d.wav"%k)] for c,k in (("water",18),("vacuum",36),("washing",35),("frying-like fire",12))}
print({k:len(v) for k,v in esc.items()})
conds=[("close, quiet",12000,None,20,False),("across the kitchen",2500,None,60,True),("tap or washing machine on",4000,"esc",350,True),("music playing",5000,1,450,True)]
en=[("en_GB-vctk-medium",s) for s in range(0,109,6)]+[("en_GB-northern_english_male-medium",0),("en_GB-jenny_dioco-medium",0),("en_GB-aru-medium",1),("en_GB-aru-medium",5)]
es=[("es_MX-claude-high",0),("es_ES-miro-high",0)]; VV={}
def get(n):
    if n not in VV: VV[n]=V(n,2)
    return VV[n]
rest_en=["what time is it?","set a timer for ten minutes","turn off the kitchen light","is it going to rain?"]; rest_es=["qué hora es","pon un temporizador de diez minutos","apaga la luz de la cocina","va a llover hoy"]
CL=[]
for lang,vs,gre,rest,reps in (("en",en,["Hey Pepe","Hi Pepe","Oye Pepe"],rest_en,3),("es",es,["Oye Pepe","Hola Pepe"],rest_es,24)):
    for n,s in vs:
        for k in range(reps):
            g=gre[k%len(gre)]; v=get(n); a=v.ph({"Hey Pepe":"hˈeɪ pˈɛpeɪ","Hi Pepe":"hˈaɪ pˈɛpeɪ","Oye Pepe":"ˈɔɪjeɪ pˈɛpeɪ"}[g],s,r) if lang=="en" else v.text(g+",",s,r); c=v.text(rest[k%4],s,r); CL.append((lang,a,c))
TH=(.35,.5,.6,.7,.8,.9)
print("RECALL            n   old(Balanced) old(High) | new at",TH)
for name,pk,nz,lv,far in conds:
    for lang in ("en","es"):
        A=[];O=[]
        for l,a,c in CL:
            if l!=lang: continue
            lead=np.zeros(16000+int(r.integers(1280)),np.int16); x=np.concatenate((lead,a,np.zeros(int(r.uniform(.05,.3)*16000),np.int16),c,np.zeros(6000,np.int16)))
            nn=nz if nz!="esc" else [esc["water"],esc["washing"]][r.integers(2)][r.integers(8)]
            s,o=both(mix(x,pk,nn,lv,far)); end=(len(lead)+len(a)-400)/16000; ok=lambda S,t: any(end-.4<=(i+1)*.08<=end+.75 for i in fires(S,t)); A.append([ok(s,t) for t in TH]); O.append([ok(o,.98),ok(o,.86)])
        print("%-26s %s %3d   %3d%% %3d%%   | "%(name,lang,len(A),*(100*np.mean(O,0)))+" ".join("%3d%%"%(100*v) for v in np.mean(A,0)),flush=True)
src=open("/tmp/wake/s/neg.py").read(); ns={}; exec(src[src.index('EN="""'):src.index("QEN=")],ns)
import pickle as pk_
held=[t for sh in (0,1) for t in pk_.load(open(f"/tmp/wake/g/talk_held_{sh}.pkl","rb"))]
tot=0;fn={t:0 for t in TH};fo=0;foh=0
for lang,sents in (("en",ns["EN"]+ns["CEN"]),("es",ns["ES"]+ns["CES"])):
    vs=en if lang=="en" else es
    for rep in range(6 if lang=="en" else 6):
        parts=[]
        for i,sx in enumerate(r.permutation(sents)):
            n,s=vs[(i+rep*7)%len(vs)]; parts+=[get(n).text(str(sx),s,r),np.zeros(int(r.uniform(.4,1.4)*16000),np.int16)]
        x=mix(np.concatenate(parts),4000,None,60,True); s,o=both(x); tot+=len(x)/16000/3600; fo+=len(fires(o,.98)); foh+=len(fires(o,.86))
        for t in TH: fn[t]+=len(fires(s,t))
print("KITCHEN TALK incl. lookalikes %.2f h: old balanced %.0f/h high %.0f/h | new "%(tot,fo/tot,foh/tot),{t:"%d (%.1f/h)"%(v,v/tot) for t,v in fn.items()})
tot=0;fn={t:0 for t in TH};fo=0
for i in range(0,len(held),20):
    x=np.concatenate([np.concatenate((t[4],np.zeros(9000,np.int16))) for t in held[i:i+20]]); s,o=both(mix(x,4000,None,60,True)); tot+=len(x)/16000/3600; fo+=len(fires(o,.98))
    for t in TH: fn[t]+=len(fires(s,t))
print("NEWS/BOOK SPEECH %.2f h: old %.0f/h | new "%(tot,fo/tot),{t:"%d (%.1f/h)"%(v,v/tot) for t,v in fn.items()})
