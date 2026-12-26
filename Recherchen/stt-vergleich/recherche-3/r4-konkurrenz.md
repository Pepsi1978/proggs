# Speech-to-Text-APIs außerhalb von Google: Änderungen seit 22.10.2026 (Stand 26.12.2026)

Einsatzzweck: kurze deutsche Diktate, fertige Aufnahme per REST hochladen. Preise in US-Dollar je Audiostunde. Umrechnungen aus Minuten- oder Sekundenpreisen sind eigene Rechnung.

## 1. Groq

- Preise unverändert: whisper-large-v3-turbo 0,04 $, whisper-large-v3 0,111 $. https://console.groq.com/docs/speech-to-text
- Abgerechnet werden mindestens 10 Sekunden je Anfrage. https://console.groq.com/docs/speech-to-text
- Dateigrenze 25 MB (Free), 100 MB (Dev). https://console.groq.com/docs/speech-to-text
- WICHTIG: Gratis-Limits stark gekürzt. Free-Plan je Whisper-Modell jetzt 10 Anfragen/Minute, 100 Anfragen/Tag, 1.800 Audiosekunden/Stunde, 7.200 Audiosekunden/Tag (2 Std.). Developer-Plan: 300 bzw. 400 Anfragen/Minute. Die Werte stehen im HTML der offiziellen Seite in den getrennten Tabellen freeRows und devRows. https://console.groq.com/docs/rate-limits
- Vorher: 20 RPM, 2.000 Anfragen/Tag, 8 Std./Tag. Wirksam seit 14.12.2026 laut Drittquelle, die eine Groq-Mail vom 01.12.2026 zitiert (keine offizielle Ankündigung gefunden). https://klymentiev.com/blog/groq-pricing
- Textfalle: Auf der Seite steht der Satz "the limits shown below are the base limits for the Developer plan", darunter erscheinen (auch im Markdown-Export) die Free-Zeilen. https://console.groq.com/docs/rate-limits.md
- Kein neues STT-Modell; die API nennt nur die zwei Whisper-Modelle. https://console.groq.com/docs/rate-limits
- Changelog: letzter Eintrag 21.09., nichts zu Whisper. https://console.groq.com/docs/changelog

## 2. OpenAI

- gpt-transcribe 0,0045 $/min = 0,27 $/Std., unverändert; gpt-live-transcribe 0,017 $/min; kein Gratisteil auf der Preisseite genannt. https://developers.openai.com/api/docs/pricing
- Kein neues Transkriptionsmodell seit Oktober im Changelog gefunden (gelesen: erste 100.000 von rund 112.000 Zeichen). https://developers.openai.com/api/docs/changelog
- Abschaltung am 26.02.2027: whisper-1, gpt-4o-transcribe, gpt-4o-mini-transcribe, gpt-4o-transcribe-diarize (angekündigt 26.08.2026). Ersatz: gpt-transcribe bzw. gpt-live-transcribe. Snapshot gpt-4o-mini-transcribe-2025-03-20 schon am 20.01.2027. https://developers.openai.com/api/docs/deprecations

## 3. Mistral

- NEU 21.12.2026: Voxtral 3.1 (Public Preview). https://docs.mistral.ai/resources/changelogs
- voxtral-mini-transcribe-3-1: 0,0035 $/min = 0,21 $/Std.; voxtral-small-transcribe-3-1: 0,004 $/min = 0,24 $/Std.; 54 Sprachen. Preise wie bei Version 3. https://docs.mistral.ai/resources/release-notes/2026-12-21-voxtral-3-1-audio-family
- Preisseite nennt für die Transkriptionsmodelle keinen Gratisteil; Version 3 steht noch auf der Preisliste. https://docs.mistral.ai/inference/pricing

## 4. Microsoft

- NEU 03.12.2026: MAI-Transcribe-2.5 (Public Preview), 0,10 $/Std., 65 Sprachen. https://techcommunity.microsoft.com/blog/azure-ai-foundry-blog/mai-transcribe-2-5-1-on-multilingual-accuracy-and-speed-at-0-10-per-hour-of-audi/4578746
- Die Modellseite nennt für 2.5 0,10 $ ohne Befristung (befristet ist dort nur das Streaming-Modell mit 0,54 $). https://microsoft.ai/models/mai-transcribe-2-5/
- Deutsch (de) unterstützt; Aufruf über Fast Transcription `speechtotext/transcriptions:transcribe?api-version=2025-10-15` mit `enhancedMode.model`; Regionen u. a. westeurope, swedencentral, northeurope. https://learn.microsoft.com/en-us/azure/ai-services/speech-service/mai-transcribe
- MAI-Transcribe-2: 0,10 $, "Limited-time promotional offer till 12/31/2026". Für 2.5 hat die Azure-Preisseite noch keine Zeile. https://azure.microsoft.com/en-us/pricing/details/speech/
- Preis nach dem 31.12.2026: offiziell nicht gefunden.

## 5. Azure Speech (klassisch)

- Listenpreise westeurope: Echtzeit (S1) 1,00 $, Fast Transcription 0,36 $, Batch 0,18 $; zusätzlich Zähler "Fast Transcription Promo" 0,10 $ (seit 01.09.2026). https://prices.azure.com/api/retail/prices?$filter=armRegionName%20eq%20'westeurope'%20and%20contains(meterName,%20'Speech')
- F0: 5 Audiostunden/Monat für Echtzeit (geteilt mit Custom), Batch nicht enthalten. https://azure.microsoft.com/en-us/pricing/details/speech/
- F0: Fast Transcription und LLM Speech "Not applicable". https://learn.microsoft.com/en-us/azure/ai-services/speech-service/speech-services-quotas-and-limits
- REST API for short audio: höchstens 60 s, WAV PCM 16 kHz mono oder OGG Opus, Parameter `language` Pflicht; sie steht in den Quoten unter Echtzeit. https://learn.microsoft.com/en-us/azure/ai-services/speech-service/rest-speech-to-text-short und https://learn.microsoft.com/en-us/azure/ai-services/speech-service/speech-services-quotas-and-limits
- Schlussfolgerung (nicht getestet): Im Gratiskontingent ist für Diktate die Short-Audio-REST-API der passende Weg.

## 6. ElevenLabs

- NEU 10.11.2026: Scribe v3 (`scribe_v3`), laut Anbieter 27 % weniger Wortfehler als v2, Deutsch 42 % besser (FLEURS, Eigenmessung). https://elevenlabs.io/blog/scribe-v3
- Batch 0,20 $/Std. (v3 und v2), Echtzeit 0,22 $; Keyterms 0,05 $, Transkript-Bearbeitung 0,066 $ je Std. extra. https://elevenlabs.io/pricing/api
- Gratis: "4.5 hours of Scribe batch, and 2.5 hours of realtime" (Zeitraum im Satz nicht genannt). https://elevenlabs.io/pricing/api
- scribe_v1 veraltet (ohne Abschaltdatum), scribe_v2 bleibt verfügbar. https://elevenlabs.io/docs/overview/models

## 7. AssemblyAI

- NEU: AssemblyAI-STT-3.7 (`assemblyai-stt-3-7`), 0,21 $/Std., 32 Sprachen. https://www.assemblyai.com/pricing
- Changelog-Eintrag 18.11.2026. https://www.assemblyai.com/changelog
- Deutsch enthalten. https://www.assemblyai.com/llms/models.md
- Universal-3.5 Pro (vorab aufgenommen) veraltet seit 17.11.2026, Ende 01.03.2027; im Sync-API bereits ersetzt durch universal-3-6-pro. https://www.assemblyai.com/docs/getting-started/model-versions-and-deprecations
- Universal-2 0,15 $/Std.; 50 $ Startguthaben ohne Karte. https://www.assemblyai.com/pricing
- Sync API (eine Anfrage, Antwort direkt): 0,30 $/Std. https://www.assemblyai.com/pricing.md ; POST /v1/transcribe, Beispiele mit universal-3-6-pro. https://www.assemblyai.com/docs/sync-stt/getting-started
- Deutsch im Sync API: nicht belegt.
- Universal-4: nichts gefunden.

## 8. Deepgram

- Nova-3 vorab aufgenommen: einsprachig 0,0043 $/min = 0,258 $/Std. (für language=de), mehrsprachig 0,0052 $/min = 0,312 $/Std.; 200 $ Startguthaben. https://deepgram.com/pricing
- Kein Nova-4. Deutsche Nova-3-Modelle am 15.12. und 23.12.2026 aktualisiert; Flux STT v1.5 (17.12.) ist für Streaming. https://developers.deepgram.com/changelog

## 9. Alibaba

- qwen3-asr-flash 0,000035 $/s = 0,126 $/Std. (International), unverändert, "No free quota". https://www.alibabacloud.com/help/en/model-studio/model-pricing
- qwen-audio-3.0-asr-flash: gleicher Preis. qwen-audio-3.1-asr-flash: tokenbasiert 0,15 $ Eingabe / 0,47 $ Ausgabe je 1 Mio. Token, 1 Mio. Token gratis (90 Tage); Stundenpreis mangels Token-je-Sekunde-Angabe nicht berechenbar. https://www.alibabacloud.com/help/en/model-studio/model-pricing
- Veröffentlichung der 3.1-Reihe am 23.09. nur laut Drittquelle, Deutsch nicht belegt. https://www.alibabacloud.com/help/en/model-studio/qwen-audio-3-1-asr-flash

## Nicht geprüft

Weitere Anbieter außerhalb unserer Liste (z. B. Soniox, Speechmatics) wurden nicht systematisch geprüft. Keine Testaufrufe gegen die APIs.
