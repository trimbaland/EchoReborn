"""The app's own framing: 80 ms chunks through the mel and embedding models.
Work folder: /tmp/wake. See ../README.md."""
import numpy as np, onnxruntime as ort
def sess(p,n):
    o=ort.SessionOptions(); o.intra_op_num_threads=n; o.inter_op_num_threads=1; return ort.InferenceSession(p,sess_options=o,providers=["CPUExecutionProvider"])
class Feat:
    def __init__(s,threads=1):
        s.m=sess("/tmp/wake/mel.onnx",threads); s.e=sess("/tmp/wake/embedding_model.onnx",threads); s.mi=s.m.get_inputs()[0].name; s.ei=s.e.get_inputs()[0].name
        z=s.mel(np.zeros(1280*24,np.float32)); s.sil=z[-76:]
    def mel(s,x): # exactly as the app: each 80 ms chunk with 30 ms of overlap, on its own
        n=len(x)//1280; y=np.concatenate((np.zeros(480,np.float32),x[:n*1280].astype(np.float32)))
        return np.concatenate([s.m.run(None,{s.mi:y[k*1280:k*1280+1760][None]})[0].reshape(8,32) for k in range(n)])/10+2
    def emb(s,x,hist=None):
        m=np.concatenate((s.sil if hist is None else hist,s.mel(x))); k=(len(m)-76)//8
        w=np.lib.stride_tricks.sliding_window_view(m,(76,32))[8::8,0][:k]
        return np.concatenate([s.e.run(None,{s.ei:w[i:i+128,:,:,None].astype(np.float32)})[0].reshape(-1,96) for i in range(0,k,128)])
