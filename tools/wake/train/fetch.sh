#!/usr/bin/env bash
# Downloads the public voices, texts and recordings used for training into /tmp/wake.
mkdir -p /tmp/wake/data /tmp/wake/v /tmp/wake/g
cd /tmp/wake/data
for r in karolpiczak/ESC-50 MycroftAI/Precise-Community-Data Picovoice/wake-word-benchmark; do GIT_LFS_SKIP_SMUDGE=1 git clone -q --depth 1 https://github.com/$r $(basename $r) && echo "ok $r"; done
B=https://raw.githubusercontent.com/nltk/nltk_data/gh-pages/packages/corpora
for c in conll2002 brown webtext; do curl -fsSL -o $c.zip $B/$c.zip && unzip -q -o $c.zip && echo ok $c; done
cd /tmp/wake/v; T=https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models
for m in vits-piper-en_GB-vctk-medium vits-piper-es_ES-davefx-medium vits-piper-es_ES-sharvard-medium vits-piper-es_MX-ald-medium vits-piper-es_MX-claude-high vits-piper-es_ES-carlfm-x_low vits-piper-es_AR-daniela-high vits-piper-es-glados-medium vits-piper-en_US-libritts_r-medium vits-piper-es_ES-miro-high vits-piper-en_GB-alan-medium vits-piper-en_GB-jenny_dioco-medium vits-piper-en_GB-northern_english_male-medium vits-piper-en_GB-cori-high vits-piper-en_GB-semaine-medium vits-piper-en_GB-aru-medium; do curl -fsSL $T/$m.tar.bz2 | tar xj && echo ok $m; done; cd /tmp/wake; O=https://github.com/dscripka/openWakeWord/releases/download/v0.5.1; K=https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0
curl -fsSL -o mel.onnx $O/melspectrogram.onnx; curl -fsSL -o embedding_model.onnx $O/embedding_model.onnx
curl -fsSL -o kokoro.onnx $K/kokoro-v1.0.int8.onnx; curl -fsSL -o voices.bin $K/voices-v1.0.bin
