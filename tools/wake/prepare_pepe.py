"""Package the pinned Pepe wake model and fix Android's eager tensor allocation.

Model weights and preprocessing are unchanged. The upstream mel model has a
dynamic input signature but default shape [1,1]. Android's Java interpreter
allocates during construction, before resizeInput() can run. Change only the
default input shape vector to [1,1760] and verify inference against the original.
"""
from pathlib import Path
import hashlib
import struct
import subprocess
import shutil
import numpy as np
from tflite_runtime.interpreter import Interpreter

OUT = Path("app/src/main/assets/pepe")
OUT.mkdir(parents=True, exist_ok=True)
TEST = Path("app/src/androidTest/assets")
TEST.mkdir(parents=True, exist_ok=True)
BASE = "https://github.com/dscripka/openWakeWord/releases/download/v0.5.1/"
MEL_SHA = "96fa0adccb6e8cf95cb14465409a1a2898ee4a96a85bb9ed3c7eb0e68bf163e8"
EMBED_SHA = "c0aea21eb84a4ce90a08c870da41b7a7173b45269e6a3207c71d67c40f3a59d8"
HEAD_SHA = "f4136d1f19559ef54650ca5292c1a8b1ba12f581f51b862783f939f351bd5da5"

def digest(data): return hashlib.sha256(data).hexdigest()

def fetch(name, sha):
    path = OUT / name
    subprocess.run(["curl", "-fsSL", "--retry", "3", BASE + name, "-o", str(path)], check=True)
    raw = path.read_bytes()
    assert digest(raw) == sha, f"{name} hash mismatch"
    return raw

def fix_default_input(original):
    # TensorFlow Lite FlatBuffer schema: Model.subgraphs[0].inputs[0] -> Tensor.shape.
    # Mutate exactly one int32 in a verified input model; no graph/weight change.
    b = bytearray(original)
    assert b[4:8] == b"TFL3" and digest(b) == MEL_SHA
    def u16(p): return struct.unpack_from("<H", b, p)[0]
    def u32(p): return struct.unpack_from("<I", b, p)[0]
    def i32(p): return struct.unpack_from("<i", b, p)[0]
    def field(table, slot):
        vtable = table-i32(table)
        off = 4+2*slot
        assert off < u16(vtable) and u16(vtable+off) != 0
        return table+u16(vtable+off)
    def vec(table, slot):
        p = field(table, slot)
        p += u32(p)
        return [p+4+4*i for i in range(u32(p))]
    root = u32(0)
    graphs = vec(root, 2); assert len(graphs) == 1
    graph = graphs[0]+u32(graphs[0])
    inputs = vec(graph, 1); assert len(inputs) == 1
    tensorpos = vec(graph, 0)[i32(inputs[0])]
    tensor = tensorpos+u32(tensorpos)
    shape = vec(tensor, 0)
    assert [i32(p) for p in shape] == [1,1]
    assert [i32(p) for p in vec(tensor, 7)] == [-1,-1]
    struct.pack_into("<i", b, shape[1], 1760)
    assert b[:shape[1]] == original[:shape[1]] and b[shape[1]+4:] == original[shape[1]+4:]
    return bytes(b)

def invoke(interpreter, value):
    interpreter.set_tensor(interpreter.get_input_details()[0]["index"],value)
    interpreter.invoke()
    return interpreter.get_tensor(interpreter.get_output_details()[0]["index"])

original = fetch("melspectrogram.tflite", MEL_SHA)
embed_bytes = fetch("embedding_model.tflite", EMBED_SHA)
head = Path("tools/wake/model/head.bin").read_bytes()
assert digest(head) == HEAD_SHA and head[:4] == b"PEP2"
(OUT/"head.bin").write_bytes(head)
shutil.copyfile("tools/wake/model/validation.txt", OUT/"validation.txt")
# Reproduce Java eager-allocation with original default.
broken = Interpreter(model_content=original,num_threads=1)
print("Original default input:",broken.get_input_details()[0]["shape"],flush=True)
try:
    broken.allocate_tensors()
    # Some kernels may allocate but still reject the invalid frame at inference.
    invoke(broken,np.zeros((1,1),np.float32))
except Exception as exc:
    print("Original eager-allocation/inference failure reproduced:", str(exc)[:400],flush=True)
else:
    print("Original default was accepted by Python; Android constructor remains incompatible",flush=True)
del broken
fixed = fix_default_input(original)
(OUT/"melspectrogram.tflite").write_bytes(fixed)
print("Fixed model sha256",digest(fixed),flush=True)
# Python training used dynamic resize before allocating. Compare with eager allocation
# of the fixed model, including a cross-runtime PCM reference for Java instrumentation.
ref = Interpreter(model_content=original,num_threads=1)
ref.resize_tensor_input(ref.get_input_details()[0]["index"],[1,1760]);ref.allocate_tensors()
mel = Interpreter(model_content=fixed,num_threads=1)
assert tuple(mel.get_input_details()[0]["shape"])==(1,1760)
mel.allocate_tensors() # no resize
embed=Interpreter(model_content=embed_bytes,num_threads=1);embed.allocate_tensors()
rng=np.random.default_rng(834)
samples=np.arange(48*1280,dtype=np.float64)/16000
pcm=(9000*np.sin(2*np.pi*173*samples)*np.sin(np.pi*samples/3)**2+
    3400*np.sin(2*np.pi*811*samples)+rng.normal(0,500,len(samples))).astype("<i2")
pcm[:1280*4]=0;pcm[1280*42:]=0
history=np.ones((76,32),np.float32);prev=np.zeros(480,np.float32)
# PEP2: frames, inner, hidden, three thresholds, then the weights in reading order.
N,IN,HID=struct.unpack_from("<iii",head,4)
flat=np.frombuffer(head,dtype="<f4",offset=28).astype(np.float64);at=0
def take(*shape):
    global at
    n=int(np.prod(shape));at+=n
    return flat[at-n:at].reshape(shape)
mean,scale,frame_w,frame_b=take(96),take(96),take(96,IN),take(IN)
hidden_w,hidden_b,out_w,out_b=take(N*IN,HID),take(HID),take(HID),take(1)[0]
assert at==len(flat)
summaries=np.zeros((N,IN))
scores=[]
for i in range(0,len(pcm),1280):
    frame=pcm[i:i+1280].astype(np.float32)
    x=np.concatenate((prev,frame))[None,:]
    expected=invoke(ref,x);actual=invoke(mel,x)
    assert actual.size==256 and np.all(np.isfinite(actual))
    np.testing.assert_allclose(expected,actual,rtol=1e-5,atol=1e-4)
    history=np.concatenate((history[8:],actual.reshape(8,32)/10+2));prev=frame[-480:]
    v=invoke(embed,history[None,:,:,None]).reshape(1,96)
    assert np.all(np.isfinite(v))
    summaries=np.concatenate((summaries[1:],np.maximum(0,((v-mean)*scale)@frame_w+frame_b)))
    z=float(np.maximum(0,summaries.flatten()@hidden_w+hidden_b)@out_w+out_b)
    scores.append(1/(1+np.exp(-z)))
assert np.all(np.isfinite(scores))
with (TEST/"pepe-reference.bin").open("wb") as f:
    f.write(struct.pack("<i",len(scores)));f.write(pcm.tobytes());f.write(np.array(scores,dtype="<f4").tobytes())
print("PASS: fixed input eagerly allocates; 48 streaming frames match original dynamic preprocessing.",flush=True)
