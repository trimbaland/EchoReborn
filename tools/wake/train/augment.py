"""Room echo, microphone colour, distance, household noise, babble and simple music.
Work folder: /tmp/wake. See ../README.md."""
import numpy as np, glob, soundfile as sf
from scipy.signal import resample_poly, fftconvolve
class Aug:
    def __init__(s,rng,held=False):
        s.r=rng; fs=sorted(glob.glob("/tmp/wake/data/ESC-50/audio/*.wav")); s.esc=[f for f in fs if (f.split("/")[-1][0]=="5")==held]; s.c={}; s.music=[s._song() for _ in range(6 if held else 24)]; s.babble=[]
    def esc_clip(s,f=None):
        f=f or s.esc[s.r.integers(len(s.esc))]
        if f not in s.c:
            if len(s.c)>260: s.c.pop(next(iter(s.c)))
            x,_=sf.read(f,dtype="float32"); s.c[f]=resample_poly(x,160,441).astype(np.float32)
        return s.c[f]
    def _song(s): # simple synthetic pop: chords, bass, melody, drums
        r=s.r; sr=16000; bpm=r.uniform(70,135); beat=int(60/bpm*sr); n=beat*32; y=np.zeros(n+sr,np.float32); root=r.integers(45,58); prog=r.permutation([0,5,7,9])[:4]
        def note(m,d,kind):
            t=np.arange(d)/sr; f=440*2**((m-69)/12); h=r.integers(3,9); w=sum(np.sin(2*np.pi*f*(k+1)*t+r.uniform(0,6))/(k+1)**r.uniform(.7,1.6) for k in range(h) if f*(k+1)<7500); return (w*np.exp(-t*r.uniform(.8,6))*np.minimum(1,t*200)).astype(np.float32)
        for b in range(32):
            c=root+prog[(b//4)%4]; i=b*beat
            if b%4==0:
                for q in (0,4 if r.random()<.6 else 3,7): x=note(c+12+q,min(beat*4,n-i),0); y[i:i+len(x)]+=x*.25
            x=note(c-12,beat,0); y[i:i+len(x)]+=x*.4
            for q in range(2):
                if r.random()<.7: x=note(c+24+r.choice([0,2,4,7,9]),beat//2,0); y[i+q*beat//2:i+q*beat//2+len(x)]+=x*.35
                h=int(.05*sr); y[i+q*beat//2:i+q*beat//2+h]+=r.normal(0,.12,h)*np.linspace(1,0,h)**2
            k=int(.18*sr); t=np.arange(k)/sr; y[i:i+k]+=np.sin(2*np.pi*(50*t+3*np.exp(-t*30)))*np.exp(-t*18)*.8 if b%2==0 else r.normal(0,.35,k)*np.exp(-t*25)
        return y/np.max(np.abs(y))
    def noise(s,n):
        r=s.r; k=r.random()
        if k<.5: src=s.esc_clip()
        elif k<.7: src=s.music[r.integers(len(s.music))]
        elif k<.88 and s.babble: 
            y=np.zeros(n,np.float32)
            for _ in range(r.integers(1,5)):
                b=s.babble[r.integers(len(s.babble))].astype(np.float32)/30000; o=r.integers(0,max(1,len(b)-1)); b=np.resize(np.concatenate((b[o:],np.zeros(4000,np.float32),b[:o])),n); y+=b*r.uniform(.3,1)
            return y/(np.max(np.abs(y))+1e-6)
        else:
            w=np.fft.rfft(r.normal(0,1,n)); f=np.arange(len(w))+1; y=np.fft.irfft(w/f**r.uniform(0,.9),n).astype(np.float32); return y/np.max(np.abs(y))
        o=r.integers(0,len(src)); y=np.resize(np.concatenate((src[o:],src[:o])),n); return y/(np.max(np.abs(y))+1e-6)
    def speed(s,x,lo=.86,hi=1.2):
        if s.r.random()<.5: return x.astype(np.float32)
        k=int(s.r.uniform(lo,hi)*100); return resample_poly(x.astype(np.float32),100,k).astype(np.float32)
    def room(s,x):
        r=s.r; n=len(x)
        if r.random()<.75:
            rt=r.uniform(.1,.65); L=int(rt*16000); t=np.arange(L)/16000; h=r.normal(0,1,L)*np.exp(-6.9*t/rt); h[:int(r.uniform(16,120))]=0; h/=np.sqrt(np.sum(h**2))+1e-9; h*=10**(-r.uniform(-3,14)/20); h[0]=1
            x=fftconvolve(x,h.astype(np.float32))[:n]
        X=np.fft.rfft(x); f=np.fft.rfftfreq(n,1/16000); g=np.interp(np.log2(np.maximum(f,40)),np.linspace(np.log2(40),13,7),r.uniform(-7,7,7)); hp=r.uniform(40,260); lp=r.uniform(3400,9000); g=10**(g/20)/np.sqrt(1+(hp/np.maximum(f,1))**4)/np.sqrt(1+(f/lp)**8)
        return np.fft.irfft(X*g,n).astype(np.float32)
    def sung(s,n): # a song, usually with somebody else's voice as its singer
        v=np.array(s.music[s.r.integers(len(s.music))]); v=np.resize(np.roll(v,-s.r.integers(len(v))),n)
        if s.babble and s.r.random()<.7:
            b=s.babble[s.r.integers(len(s.babble))].astype(np.float32)/30000; b=resample_poly(b,100,int(s.r.uniform(.75,1.3)*100)); v=v+np.resize(np.concatenate((b,np.zeros(int(s.r.uniform(.2,2)*16000)))),n)*s.r.uniform(.3,1)
        return v/(np.max(np.abs(v))+1e-6)
    def finish(s,x,peak=None,snr=None,clean=.12,loud=.35):
        r=s.r
        if r.random()<loud: # the display's own music, louder at the microphone than whoever is calling
            x=s.room(x); peak=peak or float(np.exp(r.uniform(np.log(800),np.log(12000)))); x=x/(np.max(np.abs(x))+1e-6)*peak
            on=np.abs(x)>peak*.05; v=s.room(s.sung(len(x))); v*=np.sqrt(np.mean(x[on]**2)+1e-6)/10**(r.uniform(-12,6)/20)/(np.sqrt(np.mean(v**2))+1e-6)
            return np.clip(x+v+r.normal(0,r.uniform(4,40),len(x)),-32768,32767).astype(np.float32)
        x=s.room(x); peak=peak or float(np.exp(r.uniform(np.log(500),np.log(22000)))); x=x/(np.max(np.abs(x))+1e-6)*peak
        rms=np.sqrt(np.mean(x[np.abs(x)>peak*.05]**2)+1e-6) if np.any(np.abs(x)>peak*.05) else peak*.1
        if r.random()>clean:
            v=s.noise(len(x)); snr=r.uniform(0,30) if snr is None else snr; v*=rms/10**(snr/20)/(np.sqrt(np.mean(v**2))+1e-6); x=x+v
        return np.clip(x+r.normal(0,r.uniform(4,40),len(x)),-32768,32767).astype(np.float32)
