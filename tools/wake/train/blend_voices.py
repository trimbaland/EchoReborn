"""Spanish wake phrases from blended Kokoro voices, for more speaker variety.
Work folder: /tmp/wake. See ../README.md."""
# Spanish pronunciation from blended voices, for speaker variety the eight Spanish Piper voices cannot give
import sys,pickle,random,time;sys.path.insert(0,__import__("os").path.dirname(__import__("os").path.abspath(__file__)))
import numpy as np, onnxruntime as ort
from kokoro_onnx import Kokoro
from scipy.signal import resample_poly
sh=int(sys.argv[1]); N=int(sys.argv[2]); r=np.random.default_rng(500+sh); R=random.Random(500+sh); t0=time.time()
o=ort.SessionOptions(); o.intra_op_num_threads=1; k=Kokoro.from_session(ort.InferenceSession("/tmp/wake/kokoro.onnx",sess_options=o,providers=["CPUExecutionProvider"]),"/tmp/wake/voices.bin")
allv=sorted(k.get_voices()); hold=set(["em_santa","if_sara","pm_alex","bf_lily","am_puck","jf_alpha","ff_siwis","hm_omega"])&set(allv); tr=[v for v in allv if v not in hold]
from words import EST,ESB,ADV_ES
out=[]
for i in range(N):
    held=i%7==0; pool=sorted(hold) if held else tr; vs=R.sample(pool,2); a=R.uniform(.25,.75); es=[v for v in pool if v[0]=="e"]
    if es and R.random()<.5: vs[0]=R.choice(es)
    st=(k.get_voice_style(vs[0])*a+k.get_voice_style(vs[1])*(1-a)).astype(np.float32)
    kind,txt=R.choice([("pos",R.choice(EST)),("pos",R.choice(EST)),("adv",R.choice(ADV_ES)),("bare",R.choice(ESB))])
    try: x,sr=k.create(txt,voice=st,lang="es",speed=R.uniform(.8,1.25))
    except Exception as e: continue
    x=resample_poly(x,2,3); m=np.max(np.abs(x))+1e-9; h=np.where(np.abs(x)>m*.02)[0]
    if len(h)<1500: continue
    x=x[max(0,h[0]-200):h[-1]+400]/m; out.append((kind,"es",held,"kok%d_%d"%(sh,i),(x*30000).astype(np.int16),txt))
pickle.dump(out,open(f"g/kok_{sh}.pkl","wb")); print("kok",sh,len(out),round(time.time()-t0),flush=True)
