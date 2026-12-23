"""Wake phrases, lookalikes and long speech from Piper voices. Run once per shard: 0 and 1.
Work folder: /tmp/wake. See ../README.md."""
# generates training + held-out clips. arg = shard 0/1
import sys,pickle,random,glob,re,time;sys.path.insert(0,__import__("os").path.dirname(__import__("os").path.abspath(__file__)))
import numpy as np;from tts import *
sh=int(sys.argv[1]); rng=np.random.default_rng(100+sh); R=random.Random(100+sh); t0=time.time()
HOLD_VCTK=set(range(0,109,6)); HOLD_LIB=set(range(0,904,12)); HOLD_ES={"es_MX-claude-high","es_ES-miro-high"}; HOLD_EN={"en_GB-aru-medium","en_GB-northern_english_male-medium","en_GB-jenny_dioco-medium"}
ENP=["hˈeɪ pˈɛpeɪ","hˈeɪ, pˈɛpeɪ","hˈeɪ pˈɛpɛ","hˈaɪ pˈɛpeɪ","əʊkˈeɪ pˈɛpeɪ","ˈɔɪjeɪ pˈɛpeɪ","ˈɔɪ pˈɛpeɪ","ˈəʊlə pˈɛpeɪ","ˈɒlə pˈɛpeɪ"]
ENB=["pˈɛpeɪ","pˈɛpɛ","pˈɛpeɪ?"]
EST=["Oye Pepe.","Oye, Pepe.","¡Oye Pepe!","Hola Pepe.","Hola, Pepe.","¡Hola Pepe!","Ey Pepe.","Hey Pepe.","Oye Pepe?","Oye Pepe,"]
ESB=["Pepe.","¡Pepe!","Pepe,"]
ADV_EN=["Hey baby.","Hey people.","Hey pepper.","Hey paper.","Hey poppy.","Hey papa.","Hey puppy.","Hey buddy.","Hey Betty.","Hey Becky.","Hey Beth.","Hey Pete.","Hey Peter.","Hey there.","Hey wait.","Hey pay me.","Hey, pet the dog.","Okay baby.","Okay people.","Okay maybe.","Hi baby.","Hi everybody.","Hey Siri.","Hey Google.","Alexa.","pepper","paper","people","papa","poppy","puppy","baby","happy","peppermint","pepperoni","purple","pay pay","peg","pet","pop","maybe","Hey, happy birthday.","Hey pop it in the oven.","hey day","Okay papa.","Hello baby.","Hello people.","heavy paper","every day","a baby","a paper","pay day","play date","hey, play it","hey, say it","they paid"]
ADV_ES=["Oye papá.","Oye bebé.","Oye mamá.","Oye Pedro.","Oye Pablo.","Oye pero.","Oye, ¿puedes venir?","Oye, ¿qué pasa?","Oye, ven.","Oye, pues nada.","Oye, por favor.","Oye, para.","Oye, espera.","Oye, pero qué dices.","Hola papá.","Hola bebé.","Hola mamá.","Hola Pedro.","Hola a todos.","Hola, ¿qué tal?","Hola, buenas.","papá","bebé","papel","papas","pepino","pimienta","Pedro","pero","pelo","pesa","peque","Pipo","popa","pase","pele","tele","leche","nene","que pese","de peces","se puede","a ver","ya veré","el bebé","mi papá","el papel","Oye, ¿y el bebé?","Oye, el papel.","peces","mece","cena","Ey papá.","Ey tío.","Ey bebé.","hoy puede","voy a pie","hoy llueve","oye esto","llave","oye ese"]
def corpus():
    en=[];es=[]
    for f in glob.glob("data/brown/c*"):
        for l in open(f,errors="ignore"):
            s=" ".join(w.rsplit("/",1)[0] for w in l.split()); 
            if 25<len(s)<160: en.append(re.sub(r"\s([,.?!;:])",r"\1",s.replace("``","").replace("''","")))
    for f in glob.glob("data/webtext/*.txt"):
        for l in open(f,errors="ignore"):
            l=l.strip()
            if 20<len(l)<160: en.append(l)
    for f in ("data/conll2002/esp.train","data/conll2002/esp.testa"):
        s=[]
        for l in open(f,encoding="latin1"):
            w=l.split()
            if not w:
                t=re.sub(r"\s([,.?!;:])",r"\1"," ".join(s)); s=[]
                if 25<len(t)<170: es.append(t)
            else: s.append(w[0])
    return en,es
en,es=corpus(); R2=random.Random(7); R2.shuffle(en); R2.shuffle(es)
bad=re.compile(r"\bpep[eai]\b",re.I); en=[x for x in en if not bad.search(x)]; es=[x for x in es if not bad.search(x)]
ne,ns=int(len(en)*.85),int(len(es)*.85); print(len(en),len(es),flush=True)
out=[]
def add(kind,lang,held,spk,x,txt=""): out.append((kind,lang,held,spk,x,txt))
def save(tag):
    global out
    pickle.dump(out,open(f"g/{tag}_{sh}.pkl","wb")); print(tag,sh,len(out),round(sum(len(o[4]) for o in out)/16000/60,1),"min audio",round(time.time()-t0),"s",flush=True); out=[]
EN=[("en_GB-vctk-medium",range(109)),("en_US-libritts_r-medium",range(904)),("en_GB-aru-medium",range(12)),("en_GB-semaine-medium",range(4)),("en_GB-alan-medium",[0]*6),("en_GB-jenny_dioco-medium",[0]*6),("en_GB-northern_english_male-medium",[0]*6),("en_GB-cori-high",[0]*6)]
ESV=["es_ES-davefx-medium","es_ES-sharvard-medium","es_MX-ald-medium","es_MX-claude-high","es_ES-carlfm-x_low","es_AR-daniela-high","es-glados-medium","es_ES-miro-high"]
VV={}
def get(n):
    if n not in VV: VV[n]=V(n,1)
    return VV[n]
def held(n,s): return n in HOLD_ES or n in HOLD_EN or (n=="en_GB-vctk-medium" and s in HOLD_VCTK) or (n=="en_US-libritts_r-medium" and s in HOLD_LIB)
# positives and lookalikes
for n,sids in EN:
    v=get(n); reps={"en_GB-vctk-medium":8,"en_US-libritts_r-medium":2,"en_GB-aru-medium":10}.get(n,14)
    for i,s in enumerate(sids):
        if i%2!=sh: continue
        s=s%v.n; h=held(n,s)
        for r in range(reps):
            try:
                add("pos","en",h,n+str(s),v.ph(R.choice(ENP),s,rng))
                if r%2==0: add("bare","en",h,n+str(s),v.ph(R.choice(ENB),s,rng))
                add("adv","en",h,n+str(s),v.text(R.choice(ADV_EN),s,rng))
            except Exception as e: pass
for n in ESV:
    v=get(n)
    for r in range(130):
        s=int(rng.integers(v.n)); h=held(n,s)
        try:
            add("pos","es",h,n+str(s),v.text(R.choice(EST),s,rng)); 
            if r%2==0: add("bare","es",h,n+str(s),v.text(R.choice(ESB),s,rng))
            add("adv","es",h,n+str(s),v.text(R.choice(ADV_ES),s,rng))
        except Exception as e: pass
save("words")
print("DONE",sh,flush=True)
