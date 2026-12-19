"""Generate an experimental Pepe head using openWakeWord's pretrained embeddings.
All positive data are synthetic; held-out voices are not a field reliability test.
No household recordings or keys. Runtime and training share the exact framing.
"""
import os, pathlib, subprocess, tempfile, urllib.request, zipfile, random, struct
os.environ.setdefault("OMP_NUM_THREADS","1")
os.environ.setdefault("OPENBLAS_NUM_THREADS","1")
import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly
from sklearn.linear_model import LogisticRegression
from tflite_runtime.interpreter import Interpreter
from piper.voice import PiperVoice

out=pathlib.Path("app/src/main/assets/pepe"); out.mkdir(parents=True,exist_ok=True)
rng=np.random.default_rng(2027)
random.seed(2027)
root="https://github.com/dscripka/openWakeWord/releases/download/v0.5.1/"
def fetch(url,path):
    if not path.exists():
        print("Fetching",path.name,flush=True)
        subprocess.run(["curl","-fL","--retry","3","-o",str(path),url],check=True)
    return path
for name in ("melspectrogram.tflite","embedding_model.tflite"):
    fetch(root+name,out/name)
mel=Interpreter(model_path=str(out/"melspectrogram.tflite"),num_threads=1)
mi=mel.get_input_details()[0]["index"]
mel.resize_tensor_input(mi,[1,1760]);mel.allocate_tensors()
mo=mel.get_output_details()[0]["index"]
embed=Interpreter(model_path=str(out/"embedding_model.tflite"),num_threads=1)
ei=embed.get_input_details()[0]["index"];embed.allocate_tensors();eo=embed.get_output_details()[0]["index"]
def features(pcm):
    prev=np.zeros(480,np.float32); m=np.ones((76,32),np.float32)
    e=np.zeros((8,96),np.float32)
    feats=[]
    for i in range(0,len(pcm),1280):
        frame=pcm[i:i+1280].astype(np.float32)
        mel.set_tensor(mi,np.concatenate((prev,frame))[None,:]);mel.invoke()
        new=mel.get_tensor(mo).reshape(-1,32)/10+2
        assert new.shape==(8,32),new.shape
        m=np.concatenate((m[8:],new));prev=frame[-480:]
        embed.set_tensor(ei,m[None,:,:,None]);embed.invoke()
        e=np.concatenate((e[1:],embed.get_tensor(eo).reshape(1,96)))
        feats.append(e.flatten())
    return np.array(feats)
def normalize(pcm,rate):
    if rate!=16000:
        from math import gcd
        g=gcd(rate,16000);pcm=resample_poly(pcm.astype(np.float32),16000//g,rate//g)
    pcm=pcm.astype(np.float32)
    if pcm.ndim>1:pcm=pcm.mean(axis=1)
    hits=np.where(abs(pcm)>max(100,np.max(abs(pcm))*.025))[0]
    if len(hits):pcm=pcm[max(0,hits[0]-160):min(len(pcm),hits[-1]+161)]
    return pcm
def clip(pcm):
    n=38400
    p=int(rng.integers(14000,19000))
    pcm=pcm[:min(n-p-6400,22000)]
    # Level, mild echo and noise augmentations, including quiet far-field surrogates.
    if len(pcm):
        pcm=pcm/max(1,np.max(abs(pcm)))*rng.uniform(1400,24000)
    a=rng.normal(0,rng.uniform(10,220),n).astype(np.float32)
    a[p:p+len(pcm)]+=pcm
    delay=int(rng.integers(160,1100))
    a[p+delay:p+delay+len(pcm)]+=pcm*rng.uniform(0,.32)
    return np.clip(a,-32768,32767),p+len(pcm)
def make_voice(temp,voice_name,path):
    base="https://huggingface.co/rhasspy/piper-voices/resolve/5b44ec7bab7c5822cfec48fbd5aa99db71a823d6/"
    model=fetch(base+path+"/"+voice_name+".onnx",temp/(voice_name+".onnx"))
    fetch(base+path+"/"+voice_name+".onnx.json",temp/(voice_name+".onnx.json"))
    return PiperVoice.load(str(model))
def speech(voice,phrase,speaker=None):
    raw=b"".join(voice.synthesize_stream_raw(phrase,speaker_id=speaker,length_scale=float(rng.uniform(.85,1.18)),noise_scale=.667,noise_w=.8))
    return normalize(np.frombuffer(raw,dtype="<i2"),voice.config.sample_rate)
def espeak(temp,phrase,variant,rate):
    path=temp/"sample.wav"
    subprocess.run(["espeak-ng","-v",variant,"-s",str(rate),"-w",str(path),phrase],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
    sr,a=wavfile.read(path)
    return normalize(a,sr)
X=[];Y=[];hold=[]
def add(pcm,positive,held=False):
    a,end=clip(pcm);f=features(a)
    # Teach the head to activate around the completion of the word.
    indices=[i for i in range(10,len(f)) if end-500 <=(i+1)*1280<=end+4200]
    if positive and not indices:return
    if held:
        hold.append((f,indices,positive));return
    if positive:
        for i in indices:X.append(f[i]);Y.append(1)
        for i in range(10,max(10,min(indices)-3),3):X.append(f[i]);Y.append(0)
    else:
        for v in f[10::3]:X.append(v);Y.append(0)
neg_es=["papá","Pepa","Pipo","Pipi","poco","bebé","Pepito","Pepe no"][:-1]+["hola","por favor","enciende la luz","qué tiempo hace","patata","pase","Pedro","Pablo","pesa","papel","café"]
neg_en=["pepper","paper","people","Pippa","Poppy","purple","pay pay","baby","happy","papa","play music","hello there","turn on the lights","what time is it","peter","pencil","repeat"]
with tempfile.TemporaryDirectory() as t:
    temp=pathlib.Path(t)
    voices=[
      ("es_ES-davefx-medium","es/es_ES/davefx/medium",[None],False,False),
      ("es_ES-sharvard-medium","es/es_ES/sharvard/medium",[0,1],False,False),
      ("es_ES-carlfm-x_low","es/es_ES/carlfm/x_low",[None],True,False),
      ("en_GB-aru-medium","en/en_GB/aru/medium",[0,3,6,9],False,True),
      ("en_GB-aru-medium","en/en_GB/aru/medium",[1,2],True,True)]
    for name,path,speakers,held,en in voices:
        print("Extracting",name,speakers,"held",held,flush=True)
        voice=make_voice(temp,name,path)
        for sp in speakers:
            for j in range(18):
                add(speech(voice,("peh peh" if en else "Pepe"),sp),True,held)
            for phrase in (neg_en if en else neg_es):
                add(speech(voice,phrase,sp),False,held)
    for v in ("es+m1","es+m3","es+f2","es+f4","en-gb+m1","en-gb+f2"):
        for j in range(8):
            add(espeak(temp,"peh peh" if v.startswith("en") else "Pepe",v,int(rng.integers(125,190))),True)
        for word in (neg_en if v.startswith("en") else neg_es):
            add(espeak(temp,word,v,155),False)
    # Real speech negatives: held-out speaker files are not used for training.
    dataset=fetch("https://storage.googleapis.com/download.tensorflow.org/data/mini_speech_commands.zip",temp/"negatives.zip")
    with zipfile.ZipFile(dataset) as z:
        import io
        wavs=[i for i in z.namelist() if i.endswith(".wav") and "/._" not in i and "__MACOSX" not in i]
        random.shuffle(wavs)
        for n,filename in enumerate(wavs[:380]):
            sr,a=wavfile.read(io.BytesIO(z.read(filename)))
            add(normalize(a,sr),False,n>=280)
    for i in range(30):add(np.zeros(10000),False,i>=20)
print("Training",len(X),"windows",flush=True)
clf=LogisticRegression(C=.1,class_weight="balanced",max_iter=250,random_state=2027)
clf.fit(np.array(X),np.array(Y))
# Test clip-level two-frame activation against holdout voices and real-word negatives.
def consecutive_max(p):return float(np.max(np.minimum(p[:-1],p[1:])))
pos=[];neg=[]
for f,idx,positive in hold:
    score=clf.predict_proba(f)[:,1]
    if positive:
        pos.append(consecutive_max(score[max(0,min(idx)-1):max(idx)+2]))
    else:neg.append(consecutive_max(score[9:]))
thresholds=np.linspace(.30,.99,70)
candidates=[(t,float(np.mean(np.array(pos)>=t)),float(np.mean(np.array(neg)>=t))) for t in thresholds]
good=[x for x in candidates if x[1]>=.70 and x[2]<=.05]
best=max(good,key=lambda a:(a[1],-a[2],a[0])) if good else max(candidates,key=lambda a:a[1]-2*a[2])
t,recall,false=best
print(f"HELD OUT threshold={t:.3f} synthetic recall={recall:.3f} ({len(pos)} clips), negative trigger fraction={false:.3f} ({len(neg)} clips)",flush=True)
if not good:raise SystemExit("Lab gate failed: do not publish this experimental head")
# Magic, balanced threshold, high & low offsets, and 768 coefficients + intercept.
with (out/"head.bin").open("wb") as f:
    f.write(b"PEP1");f.write(struct.pack("<ff",float(t),float(clf.intercept_[0])))
    f.write(clf.coef_[0].astype("<f4").tobytes())
(out/"validation.txt").write_text(f"Holdout synthetic positive clips: {len(pos)}, recall {recall:.1%}; negative clips: {len(neg)}, triggered {false:.1%}. No real positive or far-field validation.\n")
