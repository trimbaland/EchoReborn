"""Writes the trained head in the format WakeHead.java reads: export.py model.pkl low balanced high out.bin
Work folder: /tmp/wake. See ../README.md."""
import sys,pickle,struct
import numpy as np
p=pickle.load(open(sys.argv[1],"rb")); th=[float(v) for v in sys.argv[2:5]]; IN=p["fw"].shape[1]; HID=p["hw"].shape[1]; N=p["hw"].shape[0]//IN
with open(sys.argv[5],"wb") as f:
    f.write(b"PEP2"); f.write(struct.pack("<iiifff",N,IN,HID,*th))
    for k in ("m","s","fw","fb","hw","hb","ow","ob"): f.write(np.asarray(p[k],"<f4").tobytes())
print("frames",N,"inner",IN,"hidden",HID,"thresholds",th)
