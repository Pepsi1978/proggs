# Gemini Transcribe 1 / Transcribe Live 1 – Recherche, Stand 26.12.2026

Markierung: **[O]** = offizielle Google-Quelle, **[X]** = extern (Forum, GitHub, Blog), **[R]** = eigene Rechnung.
Hinweis: `ai.google.dev/gemini-api/docs/...` leitet per 301 auf `aistudio.google.com/docs/...` um.

## 1. Name, Datum, Status

- Offizielle Namen: **Gemini Transcribe 1** (`gemini-transcribe-1`) und **Gemini Transcribe Live 1** (`gemini-transcribe-live-1`). [O] https://aistudio.google.com/docs/changelog
- Erschienen am **10.12.2026**. [O] https://aistudio.google.com/docs/changelog , https://blog.google/innovation-and-ai/models-and-research/gemini-models/gemini-transcribe-1/
- Status: Beide Modellseiten führen die Modelle als **Stable** (kein Preview-Zusatz). [O] https://aistudio.google.com/docs/models/gemini-transcribe-1 , https://aistudio.google.com/docs/models/gemini-transcribe-live-1
- Der Blog vergibt ein ausdrückliches "generally available" nur für Gemini for business; für Entwickler steht dort "available today". [O] Blog-URL oben
- Die Cloud-Doku (Vertex/Gemini Enterprise) hat kein GA/Preview-Schild; einzelne Funktionen (Sprecherzuordnung ab 3, Smart, Voice Editing, manche Sprachen) heißen dort "Experimental". [O] https://docs.cloud.google.com/gemini/platform/models/gemini/transcribe-1
- Model Card: veröffentlicht 10.12.2026. [O] https://deepmind.google/models/model-cards/gemini-transcribe-1/

## 2. Wortfehlerrate

### Gesamt (Artificial Analysis, AA-WER)
| Modell | 1 | 3.5 |
|---|---|---|
| Batch | 2,2 % | 2,6 % |
| Streaming | 2,6 % | 4,0 % |

[O] https://storage.googleapis.com/deepmind-media/gemini/gemini_transcribe_1_model_evaluation.pdf (S. 5 und 6)
AA-WER enthält kein Deutsch (VoxPopuli-Teil ausdrücklich Englisch, Deutsch wird nirgends genannt). [X] https://artificialanalysis.ai/speech-to-text/methodology

### Deutsch (FLEURS de-DE)
- Transcribe 1 (Batch): **2,99 %**
- Transcribe Live 1 (Streaming): **3,34 %**

[O] Eval-PDF, S. 8 (URL oben)
- Für 3.5 gibt es **keinen offiziellen Deutsch-Wert**, nur Mittelwerte über alle Sprachen (Batch 5,04 %, Live 5,50 %). [O] https://storage.googleapis.com/deepmind-media/gemini/gemini_3-5_transcribe_model_evaluation.pdf (S. 3)

### Achtung FLEURS-Mittel
Ungewichtetes Mittel der 25 Werte aus der neuen Tabelle: Transcribe 1 **5,15 %**, Live 1 **5,54 %** [R] – gegenüber 5,04 % / 5,50 % bei 3.5 (gleiche 25 Locales laut Fußnote; der Fließtext dort sagt 26). Gewichtung, Normalisierung und Messzeitpunkt sind nicht bekannt, die Werte sind also nicht sicher vergleichbar. Ein Gewinn gegenüber 3.5 lässt sich für FLEURS damit **nicht belegen**.

### Weitere Vergleiche
- Voice Arena Streaming: Live 1 6,1 % WER / 72,7 % Entity; 3.5 Live 7,0 % / 71,6 %. [O] Eval-PDF S. 3
- Störgeräusche (SVQ, 12 Locales, ohne Deutsch), WER Live 1 vs. 3.5 Live: sauber 10,34/10,82, Hintergrundsprache 11,88/14,39, Medien 11,18/12,21, Verkehr 13,78/14,88. [O] Eval-PDF S. 7
- Externer Einzeltest Deutsch (ca. 3 min FLEURS, über Vertex): 3,90 %. [X] https://computingforgeeks.com/gemini-transcribe-1-api-test/

## 3. Geschwindigkeit
- Batch: ca. **30 % schneller** als 3.5 Transcribe. [O] Blog
- Live: "geringere Turn-Taking-Latenz", keine Zahl in Blog/Doku. [O] https://aistudio.google.com/docs/changelog
- Kundenaussagen: finale Transkripte unter 420 ms (8-kHz-Telefonie), 0,4 s Median-Latenz. [O-Seite, Kundenangabe] https://deepmind.google/models/gemini-audio/ai-transcription/
- Externer Test: 30-s-Clip unter 1 s, 3-min-Deutsch-Clip 3,4 s. [X] computingforgeeks-URL

## 4. Preise (bezahlt, je 1 Mio. Token Audio-Eingabe / Text-Ausgabe)
| Modell | Preis | ca. je Minute |
|---|---|---|
| gemini-transcribe-1 | 1,25 / 7,50 USD | 0,0032 USD |
| gemini-3.5-transcribe | 2,00 / 12,00 USD | 0,005 USD |
| gemini-transcribe-live-1 | 2,50 / 15,00 USD | 0,0064 USD |
| gemini-3.5-transcribe-live | 3,50 / 21,00 USD | 0,009 USD |

Free Tier kostenlos, Daten dürfen dort zur Produktverbesserung genutzt werden. [O] https://aistudio.google.com/docs/pricing

## 5. Funktionen

| | Transcribe 1 | Transcribe Live 1 |
|---|---|---|
| Sprachen | bis 93 (Cloud-Doku: "mehr als 85") | 88 |
| Max. Länge | 8 h (mit Sprechern 15 min) | 10 min je Sitzung |
| custom_vocabulary | bis 1.000 | bis 1.000 |
| verbatim / smart | ja | ja |
| Sprecher | bis 8, nur bis 15 min | nein |
| Wort-Zeitstempel | ja (nur verbatim) | nein (400 INVALID_ARGUMENT) |
| Token Ein/Aus | 1.048.576 / 262.144 | 32.768 / 8.192 |
| Audio | Datei | PCM 16 bit, 8 oder 16 kHz |

[O] https://aistudio.google.com/docs/models/gemini-transcribe-1 , https://aistudio.google.com/docs/models/gemini-transcribe-live-1 , https://aistudio.google.com/docs/live-api/live-transcribe , https://docs.cloud.google.com/gemini/platform/models/gemini/transcribe-1

- smart kann nicht mit Zeitstempeln oder Diarisierung kombiniert werden; `source_text` (Voice Editing) nur smart, max. 64 KiB. [O] https://aistudio.google.com/docs/transcribe
- Neu gegenüber 3.5: custom_vocabulary ist jetzt **mit** Zeitstempeln und Diarisierung kombinierbar (bei 3.5 abgelehnt). [O] https://raw.githubusercontent.com/google-gemini/gemini-skills/main/skills/gemini-api-dev/references/migration.md , https://aistudio.google.com/docs/models/gemini-3.5-transcribe
- 3.5 Transcribe: max. 1 h, mit Zeitstempeln/Sprechern 30 min. [O] https://aistudio.google.com/docs/models/gemini-3.5-transcribe
- Nicht unterstützt: Batch API, Flex, Priority, Thinking, Function Calling, Caching. [O] Modellseiten

## 6. Endpunkte und Aufrufe

Drei Wege:

**a) Interactions API** (`POST /v1beta/interactions`) – nur Transcribe 1 (Datei). [O] https://aistudio.google.com/docs/transcribe
```json
{"model":"gemini-transcribe-1",
 "input":[{"type":"audio","uri":"...","mime_type":"audio/wav"}],
 "generation_config":{"transcription_config":{
   "mode":{"type":"verbatim","timestamp_granularities":["word"],"diarization_mode":"speaker"},
   "custom_vocabulary":["..."], "language_codes":["de-DE"]}}}
```
- `mode`: `"smart"` oder Objekt mit `type`. REST-Text unter `steps[0].content[0].text`, SDK `output_text`.
- 1 bis 8 h: `background=true`, dann `interactions.get` pollen. [O]
- `store` ist standardmäßig **true** (Aufbewahrung 55 Tage bezahlt, 1 Tag Free). [O] https://aistudio.google.com/docs/interactions-overview

**b) generateContent** (`POST /v1beta/models/gemini-transcribe-1:generateContent`). [O] https://aistudio.google.com/docs/transcribe?generate-content=true
- `generationConfig.audioTranscriptionConfig`: `languageCodes`, `customVocabulary`, `wordTimestamp`, `diarization`, `mode` ("VERBATIM" Standard / "SMART"), `sourceText`.
- Antwort kann auf **mehrere parts** verteilt sein: alle lesen und mit Leerzeichen verbinden; `response.text` klebt ohne Leerzeichen; bei smart kann `text` fehlen. [O] https://raw.githubusercontent.com/google-gemini/gemini-skills/main/skills/gemini-api-dev/SKILL.md
- Die ai.google.dev-Variante dieser Seite hieß im Suchtreffer "Generate Content API (Legacy)".

**c) Live**: `wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=...` [O] https://aistudio.google.com/docs/live-api/live-transcribe
- setup: `model: models/gemini-transcribe-live-1`, `generationConfig.responseModalities: ["TEXT"]`, `inputAudioTranscription {languageCodes, customVocabulary, mode, sourceText}`.
- `interimInputTranscription` = vorläufig; `inputTranscription` = final. **VERBATIM: Finals anhängen. SMART: Final ist der kumulierte Gesamttext, also ersetzen.**
- VAD automatisch (Standard), hybrid oder manuell (`activityStart`/`activityEnd`), Ende mit `audioStreamEnd`.
- Ephemere Token nur über `BidiGenerateContentConstrained`.

**Migration 3.5 -> 1** [O]: Modellseite nennt "Drop-in, gleiches Schema" (https://aistudio.google.com/docs/models/gemini-transcribe-1). Die offizielle Checkliste (gemini-skills migration.md, URL oben) verlangt aber: veraltete Top-Level-Felder `timestamp_granularities`, `diarization_mode`, `adaptation_phrases` ins `mode`-Objekt bzw. `custom_vocabulary` verschieben; `v1beta`; Sprecherlabels `spk:0` statt `spk_1`; `start_index`/`end_index` sind **UTF-8-Byte-Offsets** (Umlaute!); rohes `audio/alaw`/`mulaw` gibt 400; `audio/l16` braucht `;rate=` auf Interactions.

## 7. Abschaltung der 3.5-Modelle
- **Kein Abschaltdatum** angekündigt für `gemini-3.5-transcribe` und `-live` (Release August 2026); empfohlener Ersatz sind die 1er-Modelle. [O] https://aistudio.google.com/docs/deprecations
- Preisseite führt 3.5 als Vorgängergeneration. [O] https://aistudio.google.com/docs/pricing

## 8. Bekannte Probleme

Transcribe 1:
1. [X, unbestätigt] Still unvollständige Transkripte ohne Fehler: 85-min-Datei bricht bei ca. 77 % ab; 29 min mit Diarisierung liefert nur die letzten ca. 30 s; leise Sprecher fehlen. 11.12.2026. Antwort vom 18.12. bestätigt nur, dass bei >15 min Diarisierung kein Fehler kommt. https://discuss.ai.google.dev/t/gemini-transcribe-1-returns-partial-transcripts-with-no-error-diarization-over-15-min-long-audio/212423
2. [X, unbestätigt] Nach 60 s Stille fehlt ein ganzer Sprachabschnitt (verbatim und smart); Umgehung: verbatim + `timestamp_granularities:["word"]`. 11.12.2026. https://discuss.ai.google.dev/t/gemini-transcribe-1-omits-a-speech-segment-across-a-60s-silence-gap-unless-timestamp-granularities-word-is-set/212511
3. [O] Model Card: mögliche Ungenauigkeiten/Halluzinationen, gelegentliche Latenz/Timeouts. https://deepmind.google/models/model-cards/gemini-transcribe-1/
4. [X] OpenAI-kompatibler Pfad `/v1beta/openai/audio/transcriptions` gibt 404. https://github.com/yetone/magpie/issues/10730
5. [X, Vertex] 429 am Starttag (computingforgeeks-URL); `global` wird nicht bedient, nur `us`/`eu`: https://github.com/livekit/agents/issues/9125

Live:
6. [X] Apps, die den Live-Namen durch Anhängen von `-live` bilden, finden `gemini-transcribe-live-1` nicht (Diktat behielt nur die ersten Wörter). https://github.com/TypeWhisper/typewhisper-mac/pull/2233 ; ähnlich https://github.com/wasi-master/wmkeyboard/issues/1956
7. [X] SMART: Finals angehängt statt ersetzt führt zu doppeltem Text. https://github.com/TypeWhisper/typewhisper-mac/pull/2280
8. [X, Ursache Hypothese] Warmgehaltener Socket läuft in Leerlauf-Timeout von ca. 120 s (1008), Ping/Pong zählt nicht. https://github.com/OpenWhispr/openwhispr/issues/3850
9. [O] SMART: 8.192 Token Ausgabe je Turn, Dokumente ab ca. 30 KiB können still abgeschnitten werden. https://aistudio.google.com/docs/live-api/live-transcribe
10. [O, Cloud] Erst auf `setupComplete` warten, sonst leere Transkripte möglich. https://docs.cloud.google.com/gemini/platform/models/gemini/transcribe-1

Nur bei 3.5 berichtet (für 1 nicht geprüft):
11. [X] 3.5 Live: SMART + customVocabulary ersetzt Positionsangaben ("the second one") durch Vokabeleinträge. https://discuss.ai.google.dev/t/gemini-3-5-transcribe-live-smart-mode-rewrites-position-phrases-the-second-one-into-customvocabulary-entries/197755
12. [X] 3.5 Batch: `language_codes` ohne `mode: smart` ergab leere Ausgabe (Usbekisch, 20.09.2026). https://github.com/SpekoAI/gateway/pull/78
13. [X, laut Google-Antwort behoben 09.10.2026] 400 "Thinking is not enabled". https://discuss.ai.google.dev/t/gemini-3-5-transcribe-returns-400-thinking-is-not-enabled-for-this-model-without-thinking-settings/187280

## 9. Nicht belegt / Widersprüche
- Offizieller Deutsch-WER für 3.5: nicht gefunden.
- Latenzzahl von Google für Live 1: nicht gefunden.
- GA-Aussage für die Entwickler-API: nur "Stable" auf den Modellseiten.
- Sprachen: 93 (Gemini API) gegenüber "mehr als 85" (Cloud).
- Max. Inline-Audiogröße für generateContent: nicht genannt.
- Kein eigener Forenbericht zu Deutsch-Problemen der 1er-Modelle gefunden.
- Kein eigener Test gegen die API durchgeführt; Seiten wurden über einen zusammenfassenden Abruf gelesen (die beiden Eval-PDFs direkt).
