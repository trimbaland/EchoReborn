"""Piper speech with varied speed and expression.
Work folder: /tmp/wake. See ../README.md."""
import numpy as np, glob, json
from piper import PiperVoice, SynthesisConfig
from scipy.signal import resample_poly
from math import gcd
import onnxruntime as ort
class V:
    def __init__(s,name,threads=1):
        mo=glob.glob(f"/tmp/wake/v/vits-piper-{name}/*.onnx")[0]; s.name=name
        s.v=PiperVoice.load(mo,config_path=mo+".json"); o=ort.SessionOptions(); o.intra_op_num_threads=threads; o.inter_op_num_threads=1; o.enable_cpu_mem_arena=False; o.enable_mem_pattern=False
        s.v.session=ort.InferenceSession(mo,sess_options=o,providers=["CPUExecutionProvider"]); s.n=s.v.config.num_speakers; s.sr=s.v.config.sample_rate
    def _cfg(s,sid,rng): return SynthesisConfig(speaker_id=sid if s.n>1 else None,length_scale=float(rng.uniform(.8,1.25)),noise_scale=float(rng.uniform(.5,.9)),noise_w_scale=float(rng.uniform(.6,1.0)))
    def _out(s,x):
        x=np.asarray(x,np.float32).reshape(-1); g=gcd(16000,s.sr); x=resample_poly(x,16000//g,s.sr//g) if s.sr!=16000 else x
        m=np.max(np.abs(x))+1e-9; h=np.where(np.abs(x)>m*.02)[0]; x=x[max(0,h[0]-200):h[-1]+400]/m
        return (x*30000).astype(np.int16)
    def text(s,t,sid,rng): return s._out(np.concatenate([c.audio_float_array for c in s.v.synthesize(t,s._cfg(sid,rng))]))
    def ph(s,p,sid,rng):
        ids=s.v.phonemes_to_ids([c for c in p if c in s.v.config.phoneme_id_map]); r=s.v.phoneme_ids_to_audio(ids,s._cfg(sid,rng)); return s._out(r[0] if isinstance(r,tuple) else r)
