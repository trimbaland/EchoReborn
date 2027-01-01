"""Trains and scores the small wake head.
Work folder: /tmp/wake. See ../README.md."""
import sys,pickle,time,struct,json;sys.path.insert(0,__import__("os").path.dirname(__import__("os").path.abspath(__file__)))
import numpy as np, jax, jax.numpy as jnp
from features import Feat
N,IN,HID=16,24,32
def load():
    Es=[];Ls=[];M=[];lens=[]
    for sh in range(6):
        if not __import__("os").path.exists(f"/tmp/wake/g/meta_{sh}.pkl"): continue
        z=np.load(f"/tmp/wake/g/feat_{sh}.npz"); Es.append(z["E"]);Ls.append(z["L"]);lens+=list(np.diff(z["off"]));M+=pickle.load(open(f"/tmp/wake/g/meta_{sh}.pkl","rb"))
    off=np.cumsum([0]+lens); return np.concatenate(Es),np.concatenate(Ls),off,M
def fwd(p,x,key=None):
    h=jax.nn.relu(((x-p["m"])*p["s"])@p["fw"]+p["fb"]); 
    if key is not None: k1,k2=jax.random.split(key); h=h*jax.random.bernoulli(k1,.85,h.shape)/.85
    h=h.reshape(h.shape[0],-1); h=jax.nn.relu(h@p["hw"]+p["hb"])
    if key is not None: h=h*jax.random.bernoulli(k2,.75,h.shape)/.75
    return h@p["ow"]+p["ob"]
class Data:
    def __init__(s,E,L,off,M):
        s.E=E;s.L=L;s.off=off;s.M=M; f=Feat(1); s.q=f.emb(np.zeros(1280*30,np.float32))[-1].astype(np.float32)
        s.EP=np.concatenate((E,s.q[None].astype(np.float16))); s.pad=len(E); s.start=np.repeat(off[:-1],np.diff(off)); s.clip=np.repeat(np.arange(len(M)),np.diff(off))
    def win(s,idx):
        g=idx[:,None]+np.arange(-N+1,1)[None]; return s.EP[np.where(g<s.start[idx][:,None],s.pad,g)].astype(np.float32)
def train(D,bare_pos=False,steps=14000,seed=0,B=1024,pw=.2):
    held=np.array([m[2] for m in D.M]); tr=~held[D.clip]; pos=np.where(tr&((D.L==1)|((D.L==2)&bare_pos)))[0]; neg=np.where(tr&(D.L==0))[0]
    adv=np.array([m[0]=="adv" for m in D.M])[D.clip]; nadv=neg[adv[neg]]; r=np.random.default_rng(seed); samp=r.choice(np.where(tr)[0],60000)
    m=D.E[samp].astype(np.float32).mean(0); sd=D.E[samp].astype(np.float32).std(0)+1e-3; key=jax.random.PRNGKey(seed); k=jax.random.split(key,4)
    p=dict(fw=jax.random.normal(k[0],(96,IN))*.1,fb=jnp.zeros(IN),hw=jax.random.normal(k[1],(N*IN,HID))*.05,hb=jnp.zeros(HID),ow=jax.random.normal(k[2],(HID,))*.1,ob=jnp.zeros(())); fix=dict(m=jnp.array(m),s=jnp.array(1/sd))
    def loss(p,x,y,w,key): z=fwd({**p,**fix},x,key); return jnp.mean(w*(jnp.maximum(z,0)-z*y+jnp.log1p(jnp.exp(-jnp.abs(z)))))+2e-5*sum(jnp.sum(v**2) for v in p.values())
    @jax.jit
    def step(p,a,b,e,x,y,w,key,t,lr):
        g=jax.grad(loss)(p,x,y,w,key); a=jax.tree.map(lambda a,g:.9*a+.1*g,a,g); b=jax.tree.map(lambda b,g:.999*b+.001*g*g,b,g)
        p=jax.tree.map(lambda p,a,b:p-lr*(a/(1-.9**t))/(jnp.sqrt(b/(1-.999**t))+1e-8),p,a,b); return p,a,b,jax.tree.map(lambda e,p:.998*e+.002*p,e,p)
    a=jax.tree.map(jnp.zeros_like,p); b=a; e=p; hard=neg; np_=int(B*pw); score=jax.jit(lambda p,x:fwd(p,x))
    for t in range(1,steps+1):
        if t%2000==0 and t<steps-500:
            sub=r.choice(neg,min(len(neg),700000),replace=False); sc=np.concatenate([np.asarray(score({**e,**fix},D.win(sub[i:i+16384]))) for i in range(0,len(sub),16384)]); hard=sub[np.argsort(-sc)[:max(4000,len(sub)//60)]]
        nh=(B-np_)//3; na=(B-np_)//5; idx=np.concatenate((r.choice(pos,np_),r.choice(hard,nh),r.choice(nadv,na),r.choice(neg,B-np_-nh-na)))
        x=D.win(idx); x+=r.normal(0,.6,x.shape).astype(np.float32); y=np.zeros(B,np.float32); y[:np_]=1; w=np.ones(B,np.float32); w[np_:]=1+min(3,t/3000); lr=2e-3*min(1,t/300)*(.5*(1+np.cos(np.pi*t/steps))+.01)
        key,kk=jax.random.split(key); p,a,b,e=step(p,a,b,e,x,y,w,kk,t,lr)
    return {k:np.asarray(v) for k,v in {**e,**fix}.items()}
def scores(p,D,clips):
    f=jax.jit(lambda x:jax.nn.sigmoid(fwd(p,x))); idx=np.concatenate([np.arange(D.off[c],D.off[c+1]) for c in clips]); s=np.concatenate([np.asarray(f(D.win(idx[i:i+16384]))) for i in range(0,len(idx),16384)]); out=[];o=0
    for c in clips: n=D.off[c+1]-D.off[c]; out.append(s[o:o+n]); o+=n
    return out
def fires(s,t,warm=6):
    c=0;hold=0;at=[]
    for i,v in enumerate(s):
        if hold: hold-=1; c=0; continue
        c=c+1 if v>=t and i>=warm else 0
        if c==2: at.append(i); hold=25;c=0
    return at
def evaluate(p,D,held=True,ths=(.3,.4,.5,.6,.7,.8,.85,.9,.93,.95,.97,.98,.99,.995)):
    M=D.M; R={}
    for g,f in (("pos_en",lambda m:m[0]=="pos" and m[1]=="en"),("pos_es",lambda m:m[0]=="pos" and m[1]=="es"),("bare",lambda m:m[0]=="bare")):
        c=[i for i,m in enumerate(M) if m[2]==held and f(m)]; S=scores(p,D,c); R[g]=[np.mean([any(M[i][3]-.35<=(a+1)*.08<=M[i][3]+.75 for a in fires(s,t)) for i,s in zip(c,S)]) for t in ths]
    for g in ("adv","talk","real","noise","music"):
        c=[i for i,m in enumerate(M) if m[2]==held and m[0]==g]; S=scores(p,D,c); h=sum(len(s) for s in S)*.08/3600; R[g+"/h"]=[sum(len(fires(s,t)) for s in S)/h for t in ths]; R[g+"_hours"]=h; 
        if g=="adv": R["adv_frac"]=[np.mean([len(fires(s,t))>0 for s in S]) for t in ths]
    return ths,R
def show(ths,R):
    print("thr      "+" ".join("%6.3g"%t for t in ths))
    for k,v in R.items():
        if isinstance(v,list): print("%-9s"%k+" ".join("%6.3f"%x if not k.endswith("/h") else "%6.1f"%x for x in v))
    print({k:round(v,2) for k,v in R.items() if not isinstance(v,list)},flush=True)
