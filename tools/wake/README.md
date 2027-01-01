# Pepe wake word

Wakes on a greeting followed by the name: **"Oye Pepe", "Hey Pepe", "Hola Pepe"**.
"Pepe" alone no longer wakes the display. Two short syllables are too close to
*papá*, *bebé*, *paper* and *pepper* to separate reliably: even when trained as
a target, it was heard less than half the time.

Audio stays on the device. Each 80 ms frame goes through openWakeWord's
pretrained mel and speech-embedding models (Apache-2.0), then through a small
head trained here (`model/head.bin`, 840 KB since 0.9.4, read by `WakeHead.java`,
about 0.08 ms per frame on a desktop). Two consecutive frames above the threshold wake it.

## Results

The two tables below are for the head of 23 December 2026, one of the four now averaged
(see Shouting).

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

### Music taken out first (0.9.5)

`core/audio/MusicRemover` and `EchoCanceller` subtract the display's own sound before the
wake word hears it. The copy comes from `SpeakerCopy` (Android's playback capture of this
app). Simulated with `train/over_music.py`: generated songs bent by a small loud speaker, a
kitchen's echo, a voice at peak 5000, 80 phrases no version was trained on, at Balanced:

| Music at the microphone (RMS) | As it is | Music taken out |
|---|---|---|
| 1000 | 25% | 89% |
| 2000 | 9% | 80% |
| 3500 | 4% | 64% |
| 7000, overloading the microphone | 0% | 18% |

False wakes at Balanced, 0.7 h of talk over songs: 4 as it is, 5 with the music taken out;
0.3 h of songs alone: 1 and 1. Real speakers and real songs may do worse. Others on this
hardware report 8 to 16 dB taken off with a hardware copy of the sound
([Brutus-GTC6245](https://github.com/Brutus-GTC6245/EchoShow8gen1-aec-shim), Show 8) and 10 of 10 wakes at 55% volume
instead of 3 ([jxlarrea](https://github.com/jxlarrea/lineageos-echo-kiosk-satellite), this Echo). The hardware copy needs a changed system image or root, so the app does not use it.

### Shouting (0.9.4)

The owner reported shouted "Hey Pepe" missed while an ordinary voice was heard. A shout
is higher, stronger between 1 and 4 kHz, and close to the display can go over the top of
the microphone's scale. `train/shout.py` makes that from ordinary voices. In simulation
pitch and tone cost little; being cut off flat costs most.

The head is now the average of four (`train/blend.py`): the 23 December one, one retrained
on loud music, and two retrained on shouts and loud music. No single retrained head was
better in everything. The average is less often fooled, so its thresholds could come down.
Both heads at Balanced, same audio, 184 phrases from voices no version was trained on,
made after the thresholds were chosen:

| "Hey Pepe" | Before | 0.9.4 |
|---|---|---|
| Ordinary voice | 93% | 96% |
| Ordinary voice, heavily cut off | 78% | 85% |
| Shouted, within the scale | 94% | 96% |
| Shouted, heavily cut off | 74% | 85% |
| Shouted over music (RMS 2000) | 71% | 81% |
| Ordinary voice over music (RMS 450) | 54% | 62% |

False wakes, Balanced, in non-stop speech no version was trained on: lookalike phrases
(3.9 h) 48 before and 62 now; ordinary talk (1.75 h) 4 and 2; talk over music (4.2 h) 13
and 9; real recordings and household noise (1.4 h) none. The thresholds were chosen on
this same speech, so read it as "about the same".

Simulated shouts are a guess at the owner's. The app logs each near miss in numbers only
(`adb logcat -d -s EchoRebornPepe`): the best score, the loudest sample out of 32768 and
how much was cut off.

### Loud music (0.9.2)

`train/loud_music.py`: 74 wake phrases from voices no version was trained on, at one
loudness (peak 5000), with generated songs, usually with a singer, getting louder at
the microphone. The 23 December head at Balanced heard 93% at RMS 60, 59% at 450, 25% at
1000 and 4% at 2000. Retraining on loud music alone gained at most 7 points. The voice is
simply buried: halving the music does far more than teaching the detector, so the app
limits how loud its own music gets while it listens (`DeviceControls.roomStep`).
Beyond that, the music has to be taken out of the microphone's signal, which depends
on what this Echo's two microphones give an app: DAY-ONE-ACCEPTANCE X1 measures it.

0.8.7 to 0.9.3 turned the music down for four seconds when a phrase was half heard (a score
of 0.2). Singing and kitchen talk reached that too, and the owner saw the music dip
when nobody had spoken, so 0.9.4 took it out. Do not bring it back.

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
python3 export.py /tmp/wake/pepe.pkl 0.95 0.80 0.50 /tmp/wake/new.bin
# Shouts: for s in 0 1 2 3; do python3 prepare_shouts.py $s; done, then train again with other seeds.
# Join them: python3 blend.py 0.80 0.50 0.30 ../model/head.bin old.bin new.bin ...
```

These are the scripts used for the shipped head, tidied afterwards and not rerun
end to end; training is random, so check the results before shipping a new head.

Then update `HEAD_SHA` in `prepare_pepe.py`. The cloud build repeats the Python
calculation and compares it with the app's Java on an Android 11 emulator.

`prepare_pepe.py` also changes the mel model's default input shape from [1,1] to
[1,1760], because Android allocates before it can be resized (openWakeWord issue 223).
