# Unabhängige Speech-to-Text-Ranglisten, Schwerpunkt Deutsch (Abruf 26.12.2026)

## 1. Hugging Face Open ASR Leaderboard, Deutsch

### Zugang (geändert)
- Die Rohdatei multilingual_de.csv antwortet heute mit HTTP 401. Das Datenset fehlt auch in der öffentlichen Liste der Organisation. https://huggingface.co/datasets/hf-audio/multilingual_evals/resolve/main/multilingual_de.csv und https://huggingface.co/api/datasets?author=hf-audio
- Das Datum des letzten Commits der CSV ist deshalb nicht lesbar.
- Ersatz: Die Werte unten stammen aus dem laufenden Space, Abfrage der deutschen Ansicht über dessen Gradio-API (Version "latest"). https://hf-audio-open-asr-leaderboard.hf.space/gradio_api/info
- Letzter Release-Commit des Space: 23.12.2026, 17:43 UTC (v1.21.0, neu Türkisch, Polnisch, Nepali, Koreanisch). https://huggingface.co/spaces/hf-audio/open_asr_leaderboard/commits/main
- Diese Version pinnt multilingual_evals auf Revision 1e410c7f29f6ecfd78957788dc16efa70c0b45dd. https://huggingface.co/spaces/hf-audio/open_asr_leaderboard/blob/main/init.py

### Top 12 Deutsch (WER in %, Schnitt aus FLEURS und MCV; 62 Einträge)
Quelle: https://huggingface.co/spaces/hf-audio/open_asr_leaderboard (Reiter Multilingual, German)

| Rang | Modell | Schnitt | FLEURS | MCV |
|---|---|---|---|---|
| 1 | microsoft/azure-speech-09-2026 | 1,78 | 1,62 | 1,93 |
| 2 | assemblyai/assemblyai-stt-3-7 (NEW) | 2,00 | 2,00 | 1,99 |
| 3 | CohereLabs/cohere-transcribe-2.0 (offen) | 2,03 | 1,90 | 2,16 |
| 4 | eesi-ai/nur-v1 | 2,07 | 2,03 | 2,11 |
| 5 | SperoAI/odesa-1-pro (Ensemble) | 2,28 | 2,18 | 2,37 |
| 6 | elevenlabs/scribe_v2 | 2,28 | 2,39 | 2,18 |
| 7 | mistralai/Voxtral-Small-24B-2507 (offen) | 2,58 | 1,98 | 3,19 |
| 8 | gemini/gemini-transcribe-1 (NEW) | 2,60 | 2,01 | 3,19 |
| 9 | sprag/symphony | 2,63 | 2,24 | 3,02 |
| 10 | yoob/yoob-asr-pro-v1 | 2,65 | 3,02 | 2,28 |
| 11 | speechmatics/melia-1 (NEW) | 2,76 | 2,89 | 2,62 |
| 12 | speechmatics/enhanced | 2,78 | 3,57 | 1,99 |

Vergleichswerte: openai/gpt-transcribe Rang 14 (2,84; 2,33/3,34), whisper-large-v3 Rang 31 (4,00; 3,20/4,79), whisper-large-v3-turbo Rang 49 (6,12; 3,67/8,58).
"NEW" heißt laut Leaderboard: in den letzten zwei Wochen dazugekommen.

### Vergleich mit Stand Oktober (Version 17-10-2026, gleiche API)
Die Version 17-10-2026 liefert exakt die bekannten Werte (Azure 07-2026 1,83/2,01; Scribe v2 2,30/2,19; U3.5 Pro 2,17/2,69; gpt-transcribe 2,34/3,34; Whisper 3,20/4,79; Turbo 3,67/8,58). https://huggingface.co/spaces/hf-audio/open_asr_leaderboard

- Neu in Deutsch (Auswahl): azure-speech-09-2026, assemblyai-stt-3-7, cohere-transcribe-2.0 und -nano, nur-v1, odesa-1-pro, gemini-transcribe-1, yoob-asr-pro-v1, melia-1, NVIDIA-Nemotron-3.5-Transcribe-30B-A4B (und FP8), reson8 rumble-2 und Flash, GigaAM-Multilingual-v2, qvac TranscribePsy2, Luciole-8B-Audio, fluid-speech-pro, parakeet-ultra, ribbon-1, SOV-Transcribe-1, BuzzASR/german, seamless-m4t-v2-large, Phonon-2.5, TinyASR, lokutor conv-2.0, Trelis streaming-transcription-1.
- Nicht mehr gelistet: azure-speech-06/07-2026, universal-3-pro und 3-5-pro, cohere-transcribe-03-2026, resonant-1, sophea asr-k1. Die facebook/omniASR-Einträge laufen jetzt unter hf-audio/omniasr-*.
- Scribe v2 FLEURS 2,30 auf 2,39 (MCV 2,19 auf 2,18): Sprung zwischen Version 02-11-2026 und 06-11-2026. Letztere nennt einen Normalizer-Fix für Sprach-/Geräusch-Tags; der Zusammenhang ist meine Schlussfolgerung. https://huggingface.co/spaces/hf-audio/open_asr_leaderboard/blob/main/init.py
- Gemini: genau ein Eintrag, gemini-transcribe-1, aufgenommen mit v1.19.1 am 15.12.2026. Gemini 3.5 Transcribe steht nicht in der deutschen Tabelle. https://huggingface.co/spaces/hf-audio/open_asr_leaderboard/blob/main/init.py
- Google hat Gemini Transcribe 1 am 10.12.2026 angekündigt (93 Sprachen; Deutsch wird im Beitrag nicht namentlich genannt). https://blog.google/innovation-and-ai/models-and-research/gemini-models/gemini-transcribe-1/

## 2. Artificial Analysis, nur Englisch

- Index AA-WER v2.2: AA-AgentTalk 50 %, VoxPopuli-Cleaned-AA 25 %, Earnings22-Cleaned-AA 25 %, alle englisch. https://artificialanalysis.ai/methodology/speech-to-text
- Preis: USD je 1.000 Minuten. Speed Factor: Audiolänge durch Antwortzeit. Gleiche Quelle.
- Die Seite trägt kein "Stand"-Datum; jüngstes Modell-Release in den Daten ist der 24.12.2026. https://artificialanalysis.ai/speech-to-text

### Top 12 (nicht streamend; aus den in der Seite eingebetteten 64 Datensätzen)
Quelle: https://artificialanalysis.ai/speech-to-text

| Rang | Modell | AA-WER % | USD/1.000 min | Speed |
|---|---|---|---|---|
| 1 | Seed ASR 2.5 (BytePlus) | 1,59 | 2,00 | 28x |
| 2 | Fun-Realtime-ASR-preview (Alibaba) | 1,67 | 2,82 | 21x |
| 3 | Scribe v3 | 1,87 | 3,33 | 108x |
| 4 | MAI-Transcribe-2.5 | 1,88 | 1,67 | 292x |
| 5 | Voxtral Small Transcribe 3.1 | 1,96 | 4,00 | 46x |
| 6 | MAI-Transcribe-2 | 1,97 | 1,67 | 352x |
| 7 | Zoom Scribe V2.1 Pro | 1,98 | 5,83 | 208x |
| 8 | Voxtral Mini Transcribe 3.1 | 1,98 | 3,50 | 94x |
| 9 | Scribe v2 | 2,11 | 3,67 | 100x |
| 10 | Gemini Transcribe 1 | 2,14 | 3,20 | 154x |
| 11 | Grok Voice Transcribe 2.0 | 2,23 | 1,67 | 127x |
| 12 | MAI-Transcribe-1.5 | 2,29 | 6,00 | 80x |

- Gemini 3.5 Transcribe: Rang 15, 2,54 %, 5,00 USD, 118x (Oktober: 2,6 %). https://artificialanalysis.ai/speech-to-text
- "Gemini Transcribe 1" existiert: Rang 10, Release 10.12.2026. Gleiche Quelle.
- Whisper large-v3-turbo bei Groq: 4,48 %, 0,67 USD, 272x. Gleiche Quelle.

## 3. Weitere Deutsch-Tests seit Oktober 2026

Kein voll unabhängiger, begutachteter Deutsch-Test mit kommerziellen APIs gefunden.

### Raven (eingeschränkt unabhängig: eigenes Modell in der Liste, Rang 31)
https://raven.ceo/benchmark/spracherkennung-deutsch
- Ranking vom 09.11.2026, Seite aktualisiert 04.12.2026. Vier Vorlese-/Parlaments-Sets (FLEURS, MLS, German Mixed, VoxPopuli).
- Cohere Transcribe 2.0 4,0 %; Qwen3-ASR-Flash 4,4 %; Scribe v2 4,5 %; MAI-Transcribe 2.5 4,6 %; Universal-3.5 Pro 4,9 % (n=200); Gemini 3.5 Transcribe 5,6 % (n=200); Whisper-LV3-Turbo über Groq 6,9 % (n=400).
- Stichproben sehr ungleich (200 bis 16.023), Ränge daher nur bedingt vergleichbar.

### Handy / transcribe.cpp (App-Entwickler, nur lokale Modelle, keine APIs)
https://models.handy.computer/languages/de
- FLEURS-Testsplit, Q8_0-Gewichte, 27 Modelle: Voxtral Small 24B 3,29 %; whisper-large-v3 4,13 %; Voxtral Mini 4B Realtime 4,24 %; Qwen3-ASR-1.7B 4,25 %; canary-1b-v2 4,46 %; whisper-large-v3-turbo 4,54 %.
- Die Seite trägt kein Datum. Laut Drittbeitrag am 23.11.2026 gelesen und seit 30.10.2026 unverändert. https://eurokommerz.at/blog/german-speech-recognition-accuracy-dialects/

### Schwach oder nicht unabhängig
- KolWrite (Anbieter, eigenes Produkt Rang 1, 22.11.2026, FLEURS 1,58 %; übrige Werte vom HF-Leaderboard übernommen). https://www.kolwrite.com/de/german-speech-to-text-benchmark/
- gradually.ai (eigener Kleintest, ohne Testdatum und Clip-Zahl: Scribe v2 3,6 %, GPT-Transcribe 6,7 %). https://www.gradually.ai/en/ai-transcription-software/
- Voice Arena: deutsche STT-Rangliste steht im Seitencode noch unter "coming soon". https://voicearena.com/assets/stt-leaderboard-DL-O62EX.js
- Coval/openbenchmarks: keine deutschen Werte. https://openbenchmarks.com/speech-to-text-benchmark-by-coval

## Nicht belegt
- Commit-Datum der CSV und seit wann sie nicht mehr öffentlich ist.
- Ein AA-Stand-Datum.
- Ein unabhängiger Deutsch-Test mit Dialekt, Telefonie oder Spontansprache seit Oktober 2026.
