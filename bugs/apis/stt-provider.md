# STT-Provider (Speech-to-Text, Deutsch) — Bug-Almanach

Stand: 21.10.2026, ergänzt 22.10.2026 10:01, ergänzt 26.12.2026 23:04 (Systemzeit 22:20) · Quelle: Studie `Recherchen/stt-vergleich` (Berichte r1–r10, Messplatz `messung/`).
Verwandt: `bugs/desktop/groq-transkription.md`, `bugs/desktop/whisper-stt-lokal.md`, `best-practices/apis/stt-provider.md`.

## S1 — Gemini 3.5 Transcribe: Free Tier nur 25 Anfragen/Tag
- **Symptom:** HTTP 429 `Rate limit exceeded for model gemini-3.5-transcribe (limit: 3 requests per minute on Free Tier)` bzw. `(limit: 25 requests per day on Free Tier). Please retry in 10h49m…`.
- **Ursache:** Free-Tier-Limits 3 RPM / 25 RPD (in der Doku nicht veröffentlicht, nur im AI-Studio-Dashboard).
- **Betroffen:** `gemini-3.5-transcribe`, Interactions API, Stand 21.10.2026. TVO/CVO mit Engine `gemini` fallen nach 25 Diktaten still auf Groq zurück.
- **Fix:** bezahlter Schlüssel mit Prepay + Limit, oder bewusst als Erstversuch mit Groq-Rückfall; Limits unter https://aistudio.google.com/rate-limit prüfen.
- **Quelle:** eigener Messplatz 21.10.2026 (`messung/grenzen.json`).
- **Nachtrag 26.12.2026 23:04:** Nachfolger `gemini-transcribe-1` hat gratis 30/Min. und 300/Tag, gleicher Aufruf.

## S2 — Groq: Modell auf Organisationsebene gesperrt
- **Symptom:** 403 `The model whisper-large-v3 is blocked at the organization level … code: model_permission_blocked_org`.
- **Fix:** https://console.groq.com/settings/limits → Modell freischalten. Funktionserhaltend: Turbo bleibt als Rückfall.
- **Quelle:** Messplatz 21.10.2026.

## S3 — Groq blockt Python-urllib-User-Agent
- **Symptom:** 403 Forbidden auf `GET /openai/v1/models` bzw. Transkription aus Python `urllib` ohne eigenen UA.
- **Fix:** Header `User-Agent` setzen (z. B. `curl/8.0`).
- **Quelle:** Messplatz 21.10.2026.

## S4 — Whisper gibt bei Stille den Prompt aus
- **Symptom:** Bei 12 s leisem Rauschen liefert Groq Turbo mit `prompt="Fachbegriffe: …"` den Text „Fachbegriffe, WLAN, APK, HRV.“ (ohne Prompt nur „...“).
- **Betroffen:** `whisper-large-v3-turbo` (Groq), ebenso gpt-4o-*-transcribe laut r9.
- **Fix:** VAD-Sperre vor dem Upload; Ausgabe, die überwiegend aus Prompt-Wörtern besteht, verwerfen (WhisperHallucinationFilter erweitern).
- **Quelle:** Messplatz; r9.

## S5 — Gemini-LLM als STT erfindet Text bei Stille
- **Symptom:** `gemini-3.8-flash` per `generateContent` mit Audio und Anweisung „wortgetreu, bei Stille leer“ liefert bei Rauschen ohne Sprache ganze Sätze („Guten Tag, Herr Schneider. Ich wollte mich kurz … bedanken.“; mit Vokabelliste ein Satz über den Bug-Almanach).
- **Betroffen:** `gemini-3.8-flash`, 21.10.2026; `gemini-3.5-flash-lite` und `gemini-3.5-transcribe` blieben leer.
- **Fix:** dedizierte Transcribe-Modelle nutzen; LLM-STT nur hinter VAD-Sperre.
- **Quelle:** Messplatz.

## S6 — Gemini 3.8 Flash: 503 und schnell erschöpftes Free-Kontingent
- **Symptom:** 503 „This model is currently experiencing high demand“, danach 429 „You exceeded your current quota“ nach wenigen Aufrufen.
- **Fix:** Backoff (15–25 s), anderer Schlüssel/Paid.
- **Quelle:** Messplatz.

## S7 — Deepgram `keyterm` mit Komma: stiller Ausfall
- **Symptom:** Begriffe werden nicht verstärkt, kein Fehler.
- **Fix:** je Begriff ein eigener `keyterm=`-Parameter, ≤ 500 Tokens, keine Kommas/Gewichte.
- **Quelle:** https://developers.deepgram.com/docs/keyterm (Nova-3, 21.10.2026) via r5.

## S8 — Gemini Transcribe: smart lässt Wörter weg, 200 ohne Text
- **Fix:** `mode.type = "verbatim"`; leere 200-Antwort als „keine Sprache“ bzw. Rückfall behandeln.
- **Quelle:** TVO `GeminiBatchTranscribeClient.cs`; r9.

## S9 — Google Cloud STT: API-Key gesperrt / v2 braucht OAuth
- **Symptom:** 403 `Requests to this API speech.googleapis.com method google.cloud.speech.v1.Speech.Recognize are blocked` (API-Key-Einschränkung); v2 `recognize` akzeptiert keinen API-Key.
- **Fix:** v1 nur mit freigegebenem Key; v2 mit OAuth-Scope `cloud-platform`. Die 60 Freiminuten gelten nur für v1.
- **Quelle:** Messplatz; r3.

## S10 — OpenAI: Abschaltung alter Transkriptionsmodelle 26.02.2027
- `whisper-1`, `gpt-4o-transcribe`, `gpt-4o-mini-transcribe`, `gpt-4o-transcribe-diarize`, `/v1/audio/translations` → Ersatz `gpt-transcribe` (0,27 $/h) / `gpt-live-transcribe` (1,02 $/h). Jarvis Live führt `gpt-4o-mini-transcribe` noch als Wahl.
- **Quelle:** r2 (Ankündigung 26.08.2026).

## S11 — Messartefakt: WER-Zahlen nicht quer vergleichbar
- HF-Normalizer entfernt Umlaute und kennt keine deutschen Zahlen; dasselbe Modell streut je Quelle bis 2,7 Punkte; Hoster-Abweichung beim selben Modell bis ~6 Punkte.
- **Fix:** nur innerhalb einer Quelle vergleichen; eigene Messung mit eigener Normalisierung.
- **Quelle:** r8.

## S12 — Fun-ASR Realtime (Platz 1 bei AA) kann evtl. kein Deutsch
- **Symptom:** Bestes AA-Modell liefert für Deutsch Unsinn oder Fehler.
- **Ursache:** Snapshot `fun-asr-realtime-2026-02-28` unterstützt nur zh/en/ja; welche ID hinter „preview“ steckt, ist unbelegt. AA misst nur Englisch.
- **Fix:** Basis-`fun-asr-realtime` oder `qwen3-asr-flash` (Deutsch belegt) nehmen; vor Einbau selbst messen.
- **Quelle:** `Recherchen/stt-vergleich/recherche-2/r4-alibaba.md` (22.10.2026).

## S13 — Azure F0-Freistunden decken MAI-Transcribe nicht
- **Symptom:** Kosten trotz Free-Tier-Ressource bzw. Fehler mit F0.
- **Ursache:** F0 (5 h/Monat) gilt nur für Echtzeit-STT; Fast Transcription/MAI ist nur in S0 und nur in 6 Regionen.
- **Fix:** S0-Ressource in `northeurope` o. ä.; Aktionspreis 0,10 $/h endet 31.12.2026 → Budget-Limit setzen.
- **Quelle:** `recherche-2/r2-microsoft-mai.md`.

## S14 — Alibaba-Gratiskontingent greift nicht
- **Symptom:** Abrechnung trotz „10 h gratis“.
- **Ursache:** Freikontingent nur Region Singapur, nur Echtzeit-Aufrufe (Batch ausgeschlossen), je Modell einzeln freizuschalten, 90 Tage.
- **Fix:** Singapur-Endpunkt mit Workspace-ID, Modell aktivieren, Echtzeit-API nutzen.
- **Quelle:** `recherche-2/r4-alibaba.md`.

## S15 — „Gemini 3.8 Flash-Lite Transcribe“ existiert nicht
- **Symptom:** 404 / unbekanntes Modell.
- **Ursache:** 3.8 Flash-Lite gibt es nur als TTS (`gemini-3.8-flash-lite-tts`).
- **Fix:** `gemini-3.5-transcribe` bzw. `gemini-3.5-flash-lite` mit Audio-Prompt.
- **Quelle:** `recherche-2/r6-google.md` (Modellliste 21.10.2026).

## S16 — Groq Whisper: 429 nach 100 Anfragen am Tag
- **Symptom:** `Rate limit reached for model whisper-large-v3-turbo … on requests per day (RPD): Limit 100, Used 100`. In TVO scheitern Diktate nach drei Versuchen und rund 6 s Wartezeit; beide Whisper-Modelle haben ein eigenes 100er-Kontingent.
- **Ursache:** Gratis-Tarif gekürzt (vorher 2.000/Tag), laut Drittquelle ab 14.12.2026.
- **Betroffen:** alle Apps auf dem Groq-Gratis-Schlüssel, auch als Rückfall für Gemini; gesehen am 26.12.2026.
- **Fix:** Hauptweg `gemini-transcribe-1` (300/Tag gratis), Groq als Rückfall behalten oder Developer-Tarif. Bei „requests per day“ nicht wiederholen, sondern sofort ausweichen.
- **Quelle:** TVO `diag.log`; https://console.groq.com/docs/rate-limits; `Recherchen/stt-vergleich/recherche-3/r4-konkurrenz.md`.

## S17 — Gemini Transcribe: Text verschwindet still nach langen Pausen
- **Symptom:** HTTP 200 und „completed“, aber ein ganzer Abschnitt vor oder nach der Pause fehlt.
- **Gemessen 26.12.2026 23:24:** 130 s völlige Stille zwischen zwei Sätzen: `gemini-transcribe-1` verlor in 2 von 2 Läufen den ersten Teil, `gemini-3.5-transcribe` in 2 von 2 den zweiten. 20 und 75 s Pause blieben vollständig, ebenso 350 s durchgehende Sprache.
- **Fix:** bei `gemini-transcribe-1` `transcription_config.mode = {"type":"verbatim","timestamp_granularities":["word"]}` (7 von 7 Läufen vollständig, etwa 0,5 s langsamer, mit `custom_vocabulary` kombinierbar). Mit `smart` kommt HTTP 400 „Unknown parameter“. TVO setzt es ab 60 s Aufnahmelänge.
- **Quelle:** eigene Messung; https://discuss.ai.google.dev/t/gemini-transcribe-1-omits-a-speech-segment-across-a-60s-silence-gap-unless-timestamp-granularities-word-is-set/212511.

## S18 — Gemini Interactions API speichert Aufnahmen, wenn `store` fehlt
- **Symptom:** keines; Aufnahme und Text liegen bei Google (55 Tage bezahlt, 1 Tag gratis).
- **Ursache:** Vorgabe `store: true`, auch bei inline gesendetem Audio.
- **Fix:** `"store": false` in jede Anfrage; beide Transcribe-Modelle nehmen es an (gemessen 26.12.2026 23:24).
- **Quelle:** https://aistudio.google.com/docs/interactions-overview.

## S19 — Gemini Transcribe: stille Aufnahme liefert „completed“ ohne `steps`
- **Symptom:** Der Parser meldet eine unbekannte Antwortstruktur.
- **Fix:** „completed“ ohne `steps` als „keine Sprache“ werten (gemessen 26.12.2026 23:24, `gemini-transcribe-1`).
