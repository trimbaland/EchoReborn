"""Joins several trained heads into one that answers with the average of their certainty (the mean of
the values before the final squash). Same file format, so the app needs no change.
blend.py low balanced high out.bin head.bin head.bin ... See ../README.md."""
import sys,struct
import numpy as np
def read(path):
    b=open(path,"rb").read(); N,I,H=struct.unpack("<iii",b[4:16]); f=np.frombuffer(b[28:],"<f4").astype(float); o=0; w=[]
    for n in ((96,),(96,),(96,I),(I,),(N*I,H),(H,),(H,),(1,)): k=int(np.prod(n)); w.append(f[o:o+k].reshape(n)); o+=k
    return N,I,H,w
def blend(heads):
    N=heads[0][0]; I=sum(h[1] for h in heads); H=sum(h[2] for h in heads); fw=np.zeros((96,I)); fb=np.zeros(I); hw=np.zeros((N,I,H)); i=k=0; hb=[]; ow=[]; ob=0
    for n,a,c,(m,s,w,b,x,y,z,o) in heads:
        assert n==N; fw[:,i:i+a]=w*s[:,None]; fb[i:i+a]=b-(m*s)@w; hw[:,i:i+a,k:k+c]=x.reshape(N,a,c); hb.append(y); ow.append(z/len(heads)); ob+=o[0]/len(heads); i+=a; k+=c
    return N,I,H,(np.zeros(96),np.ones(96),fw,fb,hw,np.concatenate(hb),np.concatenate(ow),np.array([ob]))
if __name__=="__main__":
    N,I,H,w=blend([read(p) for p in sys.argv[5:]])
    with open(sys.argv[4],"wb") as f:
        f.write(b"PEP2"+struct.pack("<iiifff",N,I,H,*map(float,sys.argv[1:4])))
        for a in w: f.write(np.asarray(a,"<f4").tobytes())
    print("frames",N,"inner",I,"hidden",H)
