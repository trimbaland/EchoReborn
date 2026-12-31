# Pepe wake word

Wakes on a greeting followed by the name: **"Oye Pepe", "Hey Pepe", "Hola Pepe"**.
"Pepe" alone no longer wakes the display. Two short syllables are too close to
*papá*, *bebé*, *paper* and *pepper* to separate reliably: even when trained as
a target, it was heard less than half the time.

Audio stays on the device. Each 80 ms frame goes through openWakeWord's
pretrained mel and speech-embedding models (Apache-2.0), then through a small
head trained here (`model/head.bin`, 60 KB, read by `WakeHead.java`, about
0.04 ms per frame on a desktop). Two consecutive frames above the threshold wake it.

## Results

Old = the 0.3.8–0.5.0 head at Balanced. New = this head at Balanced. Both heard
exactly the same audio, using voices and sentences neither was trained on.

| Heard "Oye/Hey/Hola Pepe" | Old English | Old Spanish | New English | New Spanish |
|---|---|---|---|---|
| Close, quiet | 71% | 66% | 100% | 100% |
| Across the kitchen | 43% | 54% | 92% | 97% |
| Music playing | 43% | 50% | 92% | 83% |
| Tap or washing machine running | 28% | 14% | 71% | 58% |

| False wakes per hour of non-stop speech | Old | New |
|---|---|---|
| Kitchen talk with lookalike words (0.6 h) | 327 | 3 |
| News and book sentences (1.3 h) | 399 | 3 |
| Real human recordings of other words (0.9 h) | 32 | 0 |
| Household noise (0.6 h) | 20 | 0 |

English n = 69 and Spanish n = 48 per condition.

**What this does not show.** Every "Oye Pepe" above is a computer voice in a
simulated room; Spanish rests on only two held-out voices. No recording from the
Echo's microphone or from the household has been used. Treat the figures as a
comparison between models, not a promise about the kitchen. Field check:
**Settings → Pepe → Set up → Test microphone and Pepe**.

### Loud music (0.8.7)

`train/loud_music.py`: 48 computer voices at one loudness, with generated music at
the microphone getting louder. "Half heard" is a score of 0.2, at which the app turns
its own music down for four seconds so that a second try is heard.

| Music level (RMS) at the microphone | Wakes, Balanced | Wakes, High | At least half heard |
|---|---|---|---|
| 450 (the "music playing" row above) | 79% | 83% | 87% |
| 1000 | 47% | 56% | 75% |
| 2000 | 16% | 22% | 27% |
| 3500 | 2% | 2% | 4% |

So the detector alone cannot hear through very loud music: that needs the music taken
out of the microphone signal, or a lower volume. Music without words was never half
heard; non-stop sentences chosen to resemble the wake words, over music, were up to
97 times an hour, which is why each unanswered dip makes the next one wait longer
(at most 15 in an hour).

## Data

53 hours after mixing: about 18,000 wake-phrase clips from over 1,000 synthetic
speakers, 8,700 lookalike phrases, continuous English and Spanish speech, 3,700
real human recordings, 2,000 real household sounds, and simple generated music.
Clips are varied by distance, echo, microphone colour, speed, pitch and noise.

Sources: Piper and Kokoro voices; Brown, webtext and CoNLL-2002 text via NLTK;
ESC-50 sounds (CC BY-NC 3.0, so this head is for personal, non-commercial use);
Mycroft Precise community data; Picovoice wake-word benchmark. None of the audio
is included in the app or the repository.

## Retraining

Needs about 8 GB of memory and three hours on two CPU cores.

```bash
pip install piper-tts kokoro-onnx onnxruntime soundfile scipy "jax[cpu]"
cd tools/wake/train && bash fetch.sh
for s in 0 1; do python3 generate.py $s; python3 generate_talk.py $s; python3 blend_voices.py $s 420; python3 prepare.py $s; done
python3 - <<'PY'
import pickle; from train import *
D=Data(*load()); p=train(D,seed=1); show(*evaluate(p,D)); pickle.dump(p,open("/tmp/wake/pepe.pkl","wb"))
PY
python3 export.py /tmp/wake/pepe.pkl 0.95 0.80 0.50 ../model/head.bin
```

These are the scripts used for the shipped head, tidied afterwards and not rerun
end to end; training is random, so check the results before shipping a new head.

Then update `HEAD_SHA` in `prepare_pepe.py`. The cloud build repeats the Python
calculation and compares it with the app's Java on an Android 11 emulator.

`prepare_pepe.py` also changes the mel model's default input shape from [1,1] to
[1,1760], because Android allocates before it can be resized (openWakeWord issue 223).
