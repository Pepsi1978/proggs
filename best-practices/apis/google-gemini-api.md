# Google Gemini API — Best Practices (Stand 2026-07-02)

> Gegenstueck zu `bugs/apis/google-gemini-api.md`. Offiziell empfohlen (Quellen). (Researcher-Recherche 2026-06-09, Re-Recherche 2026-07-02.)
> Update 2026-07-02: Keine neuen belegten SDK-/Thinking-/FinishReason-Regeln; Deprecation-Seite weiter aktiv vor jedem Release pruefen und stabile Modell-IDs pinnen.
> Update 2026-07-08: §9 Embeddings modell-differenziert — `gemini-embedding-2` (GA ~30.04.2026) aggregiert eine Liste zu EINEM Vektor (NICHT N), `task_type` ist entfernt (→ Text-Präfixe), Default 3072 Dim / 8192 Token. Fallen im Bug-Almanach §J. (Recherche 2026-07-08, Firecrawl+MiniMax, offizielle Google-Doku.)

## ⚡ Kurzcheck (Stufe A — vor der Arbeit lesen)

> **Digest-Modell** (`bugs/SYSTEM.md` §11): Kurzcheck = Stufe-A-Pflichtlektüre
> (`Read` mit `limit=80`). Volltext bei Fehlern im Bereich (Stufe B) und vor
> Hochrisiko-Arbeit (Stufe C).

| # | Situation | Best Practice (Kurzform) | Volltext |
|---|-----------|--------------------------|----------|
| 1 | SDK & Client | Nur `google-genai`; Key per `x-goog-api-key` | §1 |
| 2 | Modellwahl | Stabile IDs pinnen, nie `-latest`; flash default | §2 |
| 3 | Thinking-Budget | `maxOutputTokens` hoch; einfache Tasks niedrig | §3 |
| 4 | Structured Output | `responseMimeType` + `responseSchema`, beide noetig | §4 |
| 5 | Function Calling | OpenAPI-Subset, ~10-20 Tools, klare Description | §5 |
| 6 | Antwortpruefung | 200 OK ≠ Text: block/finishReason erst pruefen | §6 |
| 7 | Caching/Token | Wiederkehrendes an Prompt-Anfang; `system_instruction` | §7 |
| 8 | Streaming/Limits | `?alt=sse`; Backoff bei 429; Billing aktiv | §8 |
| 9 | Embeddings (mehrere Texte) | **Modell-abhängig!** `-001`: `contents=[…]` batchen → N Vektoren. `gemini-embedding-2`: Liste → 1 AGGREGIERTER Vektor → pro Text 1 Call; `task_type` weg → Text-Präfixe | §9 |
| 15 | Embedding-Modell wechseln (z. B. auf lokales EmbeddingGemma 2) | Erst am eigenen Bestand messen; `gemini-embedding-2` liegt 8,5 MTEB-Punkte vorn und kostet bei kleinem Bestand < 1 $/Monat; Wechsel = neue Collection + alles neu einbetten | §11 |
| 16 | Bilder, Videos, Code oder Seiten durchsuchbar machen | `gemini-embedding-2` reicht (kein besseres Modell belegt); Code mit Präfix `task: code retrieval`; Video in 20–30-s-Abschnitten plus Transkript; Fotos plus Beschreibung in Worten | §12 |

## 1. SDK & Client
- Ausschliesslich das einheitliche SDK `google-genai` (Py) / `@google/genai` (JS) / `google.golang.org/genai` (Go) verwenden; Init ueber `client = genai.Client(api_key=...)` bzw. `genai.Client(vertexai=True, project=..., location=...)`. Altes SDK ist deprecated. Quelle: https://ai.google.dev/gemini-api/docs/libraries · offiziell
- API-Key per Header `x-goog-api-key` uebergeben (nicht `?key=` im Query — landet in Logs); Quota-Projekt ggf. via `x-goog-user-project`. Quelle: https://ai.google.dev/gemini-api/docs/libraries · offiziell

## 2. Modelle & Versionierung
- In Produktion stabile, versionierte Modell-IDs pinnen (z. B. `gemini-2.5-flash`, `gemini-3.5-flash`), NIE `-latest`; Deprecation-Seite ueberwachen (1.0/1.5 weg, 2.0-flash Shutdown 01.06.2026). Quelle: https://ai.google.dev/gemini-api/docs/deprecations · offiziell
- Default-Wahl: `flash`-Modelle fuer hohen Durchsatz/niedrige Kosten, `pro` nur fuer komplexes Reasoning. Quelle: https://ai.google.dev/gemini-api/docs/interactions/whats-new-gemini-3.5 · offiziell

## 3. Thinking / Reasoning (Budget-Disziplin)
- Gemini 3.x: `thinkingLevel` (`minimal`/`low`/`medium`/`high`) statt `thinkingBudget`; Gemini 2.5: `thinkingBudget` (Tokenzahl). Bei einfachen Tasks (Fact/Klassifikation) niedrig/`thinkingBudget:0`, bei Math/Code hoch. Quelle: https://ai.google.dev/gemini-api/docs/thinking · offiziell
- Thinking-Tokens zaehlen gegen die Antwort → `maxOutputTokens` grosszuegig setzen, sonst `finishReason: MAX_TOKENS` + leerer Text. `thoughtsTokenCount` fuer Kostenkontrolle pruefen. Quelle: https://ai.google.dev/gemini-api/docs/thinking · offiziell
- Gemini 3: Thought-Signatures bei Multi-Turn unveraendert komplett zurueckspielen (Parts nicht zusammenfuehren/mergen). Quelle: https://ai.google.dev/gemini-api/docs/thinking · offiziell

## 4. Structured Output (JSON)
- `responseMimeType: "application/json"` + `responseSchema` setzen (beide noetig). Bei einfachen Schemata `responseSchema`, bei komplexen mit `$ref`/Nesting `responseJsonSchema`. Quelle: https://ai.google.dev/gemini-api/docs/structured-output · offiziell
- Starke Typen nutzen (`integer`/`string`/`enum`), `enum` bei fixen Wertemengen; `description` je Property pflegen; bei Gemini 2.5+ wird Key-Reihenfolge bewahrt (2.0 braucht explizites `propertyOrdering`). Quelle: https://ai.google.dev/gemini-api/docs/structured-output · offiziell
- Python `Pydantic` / JS `Zod` direkt als Schema-Quelle nutzen (Auto-Konvertierung); Werte trotz syntaktisch korrektem JSON serverseitig semantisch validieren. Quelle: https://blog.google/innovation-and-ai/technology/developers-tools/gemini-api-structured-outputs/ · offiziell

## 5. Function Calling / Tools
- Funktions-`description` extrem klar/spezifisch, starke Typen + `enum` fuer fixe Werte. Function-Calling-Mode bewusst waehlen: `AUTO` (Default), `ANY` (Funktion erzwingen), `NONE` (aus), `VALIDATED` (Default bei Multi-Tool). Quelle: https://ai.google.dev/gemini-api/docs/function-calling · offiziell
- Nur relevante Tools mitgeben (ideal 10-20 max) fuer hoehere Trefferquote; Schema nur OpenAPI-Subset (kein `default`/`oneOf`), Nesting begrenzt halten. Quelle: https://ai.google.dev/gemini-api/docs/function-calling · offiziell
- Gemini 3: `temperature` auf Default 1.0 lassen (niedrigere Werte koennen Verhalten stoeren); 3.5+ unterstuetzt parallele und kompositionelle Calls (IDs zum Zurueckmappen). Quelle: https://ai.google.dev/gemini-api/docs/function-calling · offiziell

## 6. Safety Settings & robuste Antwortpruefung
- 200 OK ≠ Text: VOR `response.text` `promptFeedback.blockReason`, `candidate.finishReason` (SAFETY/RECITATION/MAX_TOKENS) und `safetyRatings` pruefen, sauberen Fallback liefern. Quelle: https://ai.google.dev/gemini-api/docs/safety-settings · offiziell
- Schwellen pro Kategorie (Harassment/HateSpeech/SexuallyExplicit/Dangerous) bewusst setzen; harte Child-Safety-Schicht bleibt immer aktiv (auch bei `BLOCK_NONE`/`OFF`). Quelle: https://ai.google.dev/gemini-api/docs/safety-settings · offiziell

## 7. Context Caching & Token-Effizienz
- Grosse, wiederkehrende Inhalte (System-Instructions, Dokumente, Code) AN DEN PROMPT-ANFANG stellen → erhoeht Implicit-Cache-Trefferquote (2.5+ automatisch, Schwelle ~2.048-4.096 Tokens je Modell, 3.5 Flash: 4.096). Quelle: https://ai.google.dev/gemini-api/docs/caching · offiziell
- Bei garantierter Ersparnis Explicit Caching mit TTL nutzen; `usage_metadata`/`cachedContentTokenCount` monitoren. `system_instruction` fuer stabile Rolle/Regeln statt Wiederholung im User-Prompt. Quelle: https://ai.google.dev/gemini-api/docs/caching · offiziell

## 8. Streaming, Rate-Limits & Resilienz
- `streamGenerateContent` mit `?alt=sse` aufrufen und zeilenweise parsen (Default ist fortlaufendes JSON-Array); letzten Chunk auf `finishReason` pruefen. Quelle: https://ai.google.dev/gemini-api/docs/deprecations · offiziell
- Clientseitiges Rate-Limiting + Exponential-Backoff bei 429 (Free ~60 RPM/Modell); Billing aktivieren (auch fuer Free-Tier) und Timeout/Retry im SDK konfigurieren. Quelle: https://ai.google.dev/gemini-api/docs/libraries · offiziell

## 9. Embeddings: Batch-Verhalten ist MODELL-ABHÄNGIG (Stand 2026-07-08)
> **KRITISCH:** `gemini-embedding-001` und `gemini-embedding-2` verhalten sich bei einer Liste GEGENSÄTZLICH. Nie die Batch-Logik ungeprüft vom einen aufs andere übertragen (Aggregations-Falle → `bugs/apis/google-gemini-api.md §J23`).
- **`gemini-embedding-001` (Text, 1536 default):** `embed_content` nimmt MEHRERE `contents` in EINEM Call; `resp.embeddings` kommt in Eingabe-Reihenfolge zurück (N Vektoren). N Chunks NIE seriell — ein 150-Chunk-Dokument macht sonst 150 Round-Trips (Minuten) statt ~10 Batches (Sekunden). `task_type` (RETRIEVAL_DOCUMENT/RETRIEVAL_QUERY) als API-Parameter. Batch-Größe konservativ (z.B. 16), Vektor-ANZAHL gegen Eingabe prüfen, bei Mismatch HART abbrechen. Quelle: ai.google.dev/gemini-api/docs/embeddings · offiziell; live verifiziert 2026-07-02 (brain-api 1.20.0 `embed_many`).
- **`gemini-embedding-2` (multimodal, 3072 default, GA seit ~30.04.2026):** eine Liste `contents=[…]` liefert EINEN AGGREGIERTEN Vektor (NICHT N!) — für N separate Vektoren pro Text EINEN Call (parallelisierbar über ThreadPool) ODER die asynchrone Batch API (`asyncBatchEmbedContent`, ~halber Preis). `task_type` ist ENTFERNT → Absicht als Text-Präfix: Dokument `title: {Titel} | text: {Inhalt}` (ohne Titel `title: none`), Query `task: search result | query: {Suchtext}` (weitere: question answering / fact checking / code retrieval; symmetrisch: classification / clustering / sentence similarity). Default 3072 (empf. 768/1536/3072, MRL); <3072 wird NICHT auto-normalisiert (bei Cosine egal — Qdrant normalisiert intern). Input-Limit 8192 Token (4× `-001`). Dimensionswechsel erzwingt neue Vektor-Collection (bugs/server/qdrant.md §2). Quelle: ai.google.dev/gemini-api/docs/embeddings (NOTE + „Task types with Embeddings 2") · offiziell; Recherche 2026-07-08.

## 10. Sprache-zu-Text: Modellwahl und Live-API (Stand 2026-08-29)

**Erst das richtige Modell waehlen — das entscheidet mehr als jede Feineinstellung.**

| Aufgabe | Modell | Weg |
|---|---|---|
| Fertige Aufnahme (Datei liegt vor) | `gemini-transcribe-1` (seit 10.12.2026, Vorgaenger `gemini-3.5-transcribe`; Details `stt-provider.md` §12) | `POST /v1beta/interactions` |
| Echtzeit ab Mikrofon, Live-Untertitel | `gemini-transcribe-live-1` | WebSocket `bidiGenerateContent` |

Google verweist im Live-Guide selbst weg vom Streaming: *"Read the Gemini Transcribe documentation
for non-streaming audio files."* Gemessen an derselben 64,5-s-Aufnahme: **4,4 s gegen 15,1 s**,
Wortfehlerrate **2,6 % gegen 4,0 %** (Groq Whisper large-v3-turbo: 4,6 %, aber ~7× guenstiger).
Ein Diktier-Overlay hat beim Transkribieren IMMER eine fertige Datei — dort ist der Live-Weg das
falsche Werkzeug und handelt sich nur dessen Pausen-Probleme ein.

**Batch-Weg (`interactions`) — die Regeln:**
- Audio **inline** als `data` (Base64) mitschicken statt ueber die Files-API: spart einen Roundtrip
  (4,4 s statt 5,7 s) und die Aufnahmen landen nicht fuer 48 h auf Google-Servern. Files-API erst
  bei grossen Dateien.
- `transcription_config.mode` auf `verbatim`, wenn Wortgetreue zaehlt — `smart` entfernt zwar
  Fuellwoerter und setzt Absaetze, laesst aber auch Woerter weg. Tempo ist identisch.
- Fachbegriffe ueber `custom_vocabulary` (bis 1000 Begriffe, laut Google beste Ergebnisse bis ~100).
- Antworttext steht in `steps[].content[].text`; `output_text` gibt es nur in den SDKs.

**Live-Weg — die Regeln, falls Streaming wirklich noetig ist:**
- Sprechpausen-Erkennung abschalten und Aktivitaet selbst markieren, sonst schneidet die API bei
  jeder Denkpause ab (Almanach §K26). Nicht auf `silenceDurationMs` verlassen.
- Sprache und Vokabular an `inputAudioTranscription`: `languageCodes` (ARRAY, BCP-47) und
  `customVocabulary`. `speechConfig` gibt es dort nicht.
- Zwischenstand (`interimInputTranscription`, kumulativ) und Endergebnis (`inputTranscription`)
  getrennt halten. `finished` ist kaputt — auf `generationComplete`/`turnComplete` plus
  Stille-Fenster setzen.
- 16 kHz / 16 bit / mono PCM ist das native Format; hoehere Abtastraten werden intern
  heruntergerechnet und bringen nichts.

**Ausfallsicherheit:** Free-Tier-Limits sind fuer diese Modelle nicht dokumentiert; 429 kann
jederzeit kommen. Einen zweiten Anbieter als Rueckfall vorsehen — aber nur bei TECHNISCHEN Fehlern.
Eine Aufnahme ohne Sprachinhalt ist ein gueltiges Ergebnis und darf nicht weitergereicht werden,
sonst liefert der Zweitanbieter eine halluzinierte Floskel. Dafuer eine eigene Ausnahmeklasse.

**Audioqualitaet:** Google nennt keinen dBFS-Zielbereich, nur qualitativ — Stoergeraeusche niedrig
halten, Mikro naeher ans Gesicht, Uebersteuerung vermeiden ("avoid severe clipping"). Reine
Lautstaerke-Normalisierung hebt Nutzsignal UND Rauschen und bringt wenig; echte Rauschunterdrueckung
bzw. AGC vor der Aufnahme ist der eigentliche Hebel.

## 11. Embedding-Modellwahl: gemini-embedding-2 (gehostet) gegen EmbeddingGemma 2 (lokal) (Stand 08.10.2026)

> Recherche 08.10.2026 (Engine C, Sonnet-Schwarm). Alle Benchmark-Werte sind Google-Angaben;
> unabhängige Messungen lagen zwei Tage nach Erscheinen von EmbeddingGemma 2 nicht vor.

| | `gemini-embedding-2` | `google/embeddinggemma-2` |
|---|---|---|
| Art | gehostete API (GA 22.04.2026) | offenes Modell zum Selberbetreiben (06.10.2026), keine gehostete Variante |
| Größe | nicht veröffentlicht | 740M Parameter, Text-Kern 270M (GGUF Q8_0 310 MB) |
| Dimensionen | 3072 (128–3072 wählbar) | 768 (kürzbar 512/256/128) |
| Eingabe | 8.192 Token; Text, Bild, Audio, Video, PDF | 8.192 Token; Text, Code, Bild, Video, Audio, kein PDF belegt |
| MTEB multilingual | 69,9 (Retrieval 70,0) | 61,36 (Retrieval nicht veröffentlicht) |
| MTEB Code | 84,0 | 78,68 |
| Kosten | 0,20 $ / 1 Mio Token Text (Batch 0,10 $) | nur eigener Server |
| Lizenz/Daten | Paid-Tarif: keine Nutzung zum Training; im EWR gelten nur die Paid-Regeln | Apache 2.0, Texte verlassen den Server nicht |

**Regeln:**
- Bei kleinen Beständen (wenige tausend Einträge) entscheidet die Qualität, nicht der Preis: die API kostet dort unter 1 $ im Monat. Der Abstand von 8,5 MTEB-Punkten spricht für `gemini-embedding-2`. (offiziell: arXiv 2605.27295, https://huggingface.co/google/embeddinggemma-2)
- Für Deutsch gibt es zu beiden Modellen keine Retrieval-Zahlen (GermanQuAD, MIRACL-de). Vor einem Wechsel am eigenen Bestand messen: 30–100 echte Fragen, Recall@10, MRR, nDCG@10 (`ranx`), Messlatte vorab festlegen. (extern: https://www.openlayer.com/blog/post/embedding-model-evaluation-own-data)
- Die Text-Präfixe beider Modelle sind wortgleich (`task: search result | query: …` / `title: … | text: …`), das Eingabelimit auch. Ein Wechsel ändert Stückelung und Präfix-Logik nicht.
- Vektoren verschiedener Modelle sind nie mischbar: Wechsel = alles neu einbetten in eine NEUE Qdrant-Collection, per Alias umschalten, alte Collection erst nach Beobachtungsphase löschen. Löschungen während des Nachladens gehen sonst verloren. (offiziell: https://qdrant.tech/documentation/tutorials-operations/embedding-model-migration/)
- Modellname, Revision und Präfix-Version je Collection als Metadaten ablegen und beim Start prüfen.
- Matryoshka-Kürzung kostet bei EmbeddingGemma 2 wenig (512: −0,19, 256: −0,95, 128: −3,47 Punkte); nach dem Kürzen neu normalisieren, Anfrage und Dokument in gleicher Dimension.
- Offene Alternative nahe an `gemini-embedding-2`: Qwen3-Embedding-8B (70,58) bzw. -4B; deutlich größer als EmbeddingGemma 2.
- Fallen beim lokalen Betrieb: `bugs/apis/local-openai-compatible.md` §22–§26.

## 12. Marktstand Embeddings und multimodale Suche mit gemini-embedding-2 (Stand 08.10.2026)

> Recherche 08.10.2026 (Engine C, Sonnet-Schwarm, 6 Researcher). Fast alle Benchmark-Werte sind
> Herstellerangaben auf unterschiedlichen Metriken; deutsche Suchanfragen hat niemand gemessen.
> Board-Version immer mitnennen, Zahlen verschiedener Boards nie mischen.

**Marktstand (kein Wechselgrund):**
- Google hat keinen Nachfolger von `gemini-embedding-2` veröffentlicht. Einzige unabhängige Messung gehosteter Modelle (englisch, 01.10.2026): Voyage 4 Large 0,851, Cohere Embed 5 Pro 0,850, Gemini Embedding 2 0,830 nDCG@10 — statistisch gleichauf. (extern: https://aimultiple.com/embedding-models)
- Offene Modelle mit höherem MTEB multilingual sind zu groß für einen Server ohne Grafikkarte: Harrier-OSS-v1-27B 74,3, KaLM-Gemma3-12B 72,32, Qwen3-Embedding-8B 70,58. Klein genug und gleichwertig: Harrier-0.6B 69,0, Qwen3-Embedding-4B 69,45. (offiziell: Modellkarten auf Hugging Face)
- Text-zu-Video laut Google: Vatex 68,8 (Voyage multimodal-3.5 55,2, Nova 60,3), MSR-VTT 68,0, YouCook2 52,5; Fotos Flickr30k 89,1 (Voyage 89,9). Herausforderer nur mit Herstellerzahlen: Mixedbread Wholembed v3 (Video), Cohere Embed 5 (Text-Bild-Dokumente, kein Video), TwelveLabs Marengo 3.0 (Video bis 4 h, nennt Deutsch), Qwen3-VL-Embedding-8B (offen).
- Bei kleinen Beständen bringt ein Reranker hinter der Mischsuche vermutlich mehr als ein Modellwechsel.

**Code-Schnipsel:**
- `gemini-embedding-2` ist für Code geeignet (MTEB Code 84,0). Anfrage mit `task: code retrieval | query: …`, Dokument `title: <Titel oder Dateiname> | text: <Code>`; Präfixe bei Index und Anfrage gleich halten. (offiziell: https://ai.google.dev/gemini-api/docs/embeddings)
- Ein Schnipsel pro Punkt; lange Dateien nach Funktion statt nach Zeichenzahl trennen (cAST: +4,3 Recall@5, https://arxiv.org/abs/2506.15655); Sprache und Dateiname als Payload; kurze deutsche Beschreibung mit einbetten.
- Mischsuche für Bezeichner: Sparse-Vektor `qdrant/bm25` MIT `modifier: idf` plus RRF; ohne den Modifier verschlechtert sich das Ranking still. (offiziell: https://qdrant.tech/documentation/concepts/hybrid-queries/)

**Fotos:**
- Kosten: 0,00012 $ je Bild (10.000 Fotos 1,20 $, 50.000 Fotos 6 $, Batch halb). (offiziell: https://ai.google.dev/gemini-api/docs/pricing)
- Zweite Spur: Beschreibung in Worten von einem Sprachmodell erzeugen und als Text mit durchsuchen (feine Merkmale, Farbe-Objekt-Bindung). Bestimmtes Tier: 10–30 Referenzfotos und Bild-zu-Bild-Suche.
- Private Fotos nur über die bezahlte Stufe senden; Vektoren sind nicht anonym (Rückrechnung gezeigt, https://arxiv.org/html/2508.00756v3). Lokale Alternative: SigLIP 2 bzw. Immich (`ViT-B-16-SigLIP2__webli`, 84,25 % Recall für deutsche Anfragen, https://docs.immich.app/features/searching).

**Video:**
- Abgerechnet wird je Bild (0,00079 $, etwa 66 Token): eine Stunde 0,76 $ (120-s-Abschnitte) bis 3,41 $ (30 s mit 5 s Überlappung), Batch halb.
- Bauweise: Abschnitte von 20–30 s mit 5 s Überlappung visuell einbetten, dazu das Transkript als Text; beides als benannte Vektoren, Abfrage per `prefetch` + RRF, Gruppierung je Video mit `query_points_groups`. Payload: `video_id`, `start_sec`, `end_sec`, Kanal, Modell + Version, `thumb_path` (Vorschaubild als Datei, nie Base64).
- Vor der Gesamtindexierung ein Probelauf mit eigenen deutschen Fragen (Recall@5) und Score-Schwelle kalibrieren, weil die Suche immer einen nächsten Treffer liefert.

**Weitere Medien und Tempo:**
- Seiten und Bildschirmfotos: einzeln als Bild bzw. PDF-Seite einbetten (eine Seite je Aufruf), zusätzlich den Volltext. Mehrere Teile in einer `contents`-Liste ergeben EINEN Vektor.
- Late Interaction (ColPali/ColQwen, in Qdrant nativ per MaxSim) kostet rund 170-mal so viel Speicher je Seite; erst lohnend, wenn eigene Testfragen mit einem Einzelvektor scheitern.
- Bei wenigen tausend Punkten sucht Qdrant ohnehin erschöpfend; Quantisierung spart dort Speicher, kaum Zeit. Einfacher Hebel ist die Matryoshka-Kürzung auf 1536 oder 768.
- Fallen: `bugs/apis/google-gemini-api.md` §L35–§L39.

## 13. Live-Sprachdialog (native audio): Modelle, Protokoll, Kosten, Schlüssel (Stand 17.10.2026)

> Quellen (abgerufen 17.10.2026, offiziell soweit nicht markiert): ai.google.dev/gemini-api/docs/models, /models/gemini-3.8-live,
> /models/gemini-3.8-live-extended-thinking, /models/gemini-3.1-flash-live-preview, /live-api/capabilities, /live-api/thinking,
> /live-api/session-management, /live-api/best-practices, /pricing, /api-key, /ephemeral-tokens, https://ai.google.dev/api/live.
> Umgesetzt in Jarvis 1.8.132 (`Jarvis/app/src/main/java/de/frank/jarvis/live/LiveGespraech.kt`, `LiveOptionen.kt`); noch nicht am Gerät gemessen.

**Modelle (Developer API):**

| Modell-ID | Status | Denken | Werkzeuge |
|---|---|---|---|
| `gemini-3.8-live` | GA seit 15.09.2026, Standard | keine Stufe: `thinkingConfig` MUSS fehlen | async `NON_BLOCKING` (Standard) oder `BLOCKING`; Antwort mit `scheduling` INTERRUPT / WHEN_IDLE / SILENT |
| `gemini-3.8-live-extended-thinking` | GA, eigenes Modell | `thinkingLevel` low / medium / high (kein minimal) | NUR `NON_BLOCKING`; Leerlauf über `serverContent.interactionStatus` (IDLE), nicht über `turnComplete` |
| `gemini-3.1-flash-live-preview` | Preview/legacy, Abschaltung frühestens 17.11.2026 | `thinkingLevel` minimal (Standard) bis high; „Flash Live High“ = `high` | nur synchron, kein async |

Ein „Gemini 3 Flash Live“ gibt es nicht; gemeint ist 3.1 Flash Live. Proactive Audio ist bei 3.8 fest an (`proactiveAudio:false` = Fehler), Affective Dialog bei 3.8 aus der API entfernt, bei 3.1 nicht unterstützt.

**Protokoll (roher WebSocket, z. B. OkHttp):**
- `wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=…` (Key in der Adresse ist hier der belegte Weg; Ephemeral: `BidiGenerateContentConstrained?access_token=`). Das Extended-Thinking-Rohbeispiel nutzt v1alpha: v1beta zuerst, bei Ablehnung v1alpha.
- Erste Nachricht `{"setup":{model:"models/<id>", generationConfig:{responseModalities:["AUDIO"], speechConfig:{voiceConfig:{prebuiltVoiceConfig:{voiceName}}}, thinkingConfig?}, systemInstruction:{parts:[{text}]}, tools:[{functionDeclarations:[…]}], realtimeInputConfig:{automaticActivityDetection:{startOfSpeechSensitivity, endOfSpeechSensitivity, prefixPaddingMs, silenceDurationMs}, activityHandling}, inputAudioTranscription:{}, outputAudioTranscription:{}, contextWindowCompression:{slidingWindow:{}, triggerTokens}, sessionResumption:{handle?}}}`, danach auf `setupComplete` warten.
- **Server schickt JSON als Binär-Frame** (auch `setupComplete`): `onMessage(ByteString)` mit `utf8()` behandeln (extern: ax-llm PR 692).
- Audio hinein `{"realtimeInput":{"audio":{"data":b64,"mimeType":"audio/pcm;rate=16000"}}}` (PCM16 mono LE 16 kHz; 24-kHz-Mikrofon 3:2 umrechnen), Text hinein `realtimeInput.text`. Heraus: `serverContent.modelTurn.parts[].inlineData` = PCM16 24 kHz.
- `serverContent.interrupted` = Barge-in: Wiedergabepuffer sofort leeren. `toolCall.functionCalls[] {id,name,args}` → `{"toolResponse":{"functionResponses":[{id,name,response:{result},scheduling?}]}}`.
- **Sprache:** Native-Audio-Modelle nehmen KEIN `languageCode` (1007-Abbruch). Deutsch per systemInstruction, Googles Formel: „RESPOND IN GERMAN. YOU MUST RESPOND UNMISTAKABLY IN GERMAN.“
- **Sitzung:** Audio ohne Kompression 15 Min, Verbindung etwa 10 Min, vorher `goAway{timeLeft}`. Mit `sessionResumption` die Kennung aus `sessionResumptionUpdate.newHandle` merken (gültig 2 h) und auf neuer Verbindung weitermachen.
- Keine serverseitige Echounterdrückung: am Lautsprecher eigene AEC + Echosperre. Hört das Modell sich selbst, kommen seine
  Worte als `inputTranscription` zurück, als hätte der Nutzer gesprochen (Forum, auch mit 3.8 am Smartphone, 21.09.2026:
  discuss.ai.google.dev/t/…/144332); Proactive Audio verhindert nur die Antwort, nicht die Mitschrift. Die Sperre muss bis zum
  **hörbaren** Ende halten: Bei Bluetooth liegt es weit hinter `playbackHeadPosition` (Jarvis 1.8.194, `live/EchoSperre.kt`,
  Bug-Fall `bugs/bug-cases/2026-10-20-jarvis-gemini-live-phantom-mitschrift.md`). `prefixPaddingMs` ist in Guide und Referenz
  verschieden beschrieben; Werte um 20 ms lassen kurze Geräusche als Sprachbeginn durch [Schluss].

**Kosten (USD je 1 Mio. Tokens, alle drei 3.x-Live-Modelle gleich):** Audio 3,00 ein / 12,00 aus (≈ 0,005 $/Min hören, 0,018 $/Min sprechen), Text 0,75 / 4,50, Bild/Video 1,00 ein; Denk-Tokens wie Ausgabe. Kein Cache, kein Batch/Flex/Priority. **Jede Antwort rechnet den ganzen bisherigen Verlauf (auch altes Audio) neu als Eingabe** → Kosten wachsen quadratisch; `contextWindowCompression.triggerTokens` klein halten (Jarvis: 16.000). `usageMetadata` (Felder `promptTokenCount`, `responseTokenCount` statt `candidatesTokenCount`, `thoughtsTokenCount`, `promptTokensDetails`/`responseTokensDetails` je Modality) ist kumulativ je Antwort: je Antwort den größten Stand nehmen, über Antworten summieren.

**Schlüssel und Gratis-Kontingent:** Ein normaler AI-Studio-Schlüssel reicht, kein eigener Live-Schlüssel. Alle Live-Modelle haben ein kostenloses Kontingent; dort Daten fürs Training (im EWR laut Terms Paid-Regeln, Preisseite widerspricht). Free/Paid hängt am **Projekt** (Billing, ≥ 5 $ Prepay), nicht am Schlüssel; Limits pro Projekt, für Live nicht veröffentlicht. Ausweichen vom kostenlosen auf den bezahlten Schlüssel bei Kontingent-Abbruch ist technisch möglich (Jarvis macht es automatisch). Verbrauch: AI Studio → Usage / Billing / Spend Caps.

**Externer Agent als „Gehirn“, Gemini nur als Stimme (Stand 20.10.2026, umgesetzt in Jarvis 1.8.192, `live/JarvisWeiche.kt`; am Gerät noch nicht gemessen):**
- Per Anweisung allein nicht verlässlich: `gemini-3.8-live` und `-extended-thinking` haben **Proactive Audio fest an** (das Modell darf auf Eingaben, die es für unwichtig hält, gar nicht reagieren), und `BidiGenerateContentSetup` hat **kein `toolConfig`** (kein erzwungener Werkzeugaufruf wie `mode: ANY`). Quellen: ai.google.dev/gemini-api/docs/models/gemini-3.8-live, /live-api/best-practices, ai.google.dev/api/live (abgerufen 20.10.2026).
- Bewährter Aufbau: Der Client gibt jeden abgeschlossenen Beitrag selbst an den Agenten (Inhalt = endgültige `inputTranscription`, `interimInputTranscription` nur als „spricht noch“), Abschluss bei Werkzeugaufruf, eigener Ausgabe, `turnComplete` oder Ruhezeit (Pause + ~1,2 s); Mitschrift läuft dem `toolCall` hinterher (~350 ms Nachlauf). Modell-Ton nur hörbar, solange es das Agenten-Ergebnis spricht (Tonsperre); Ergebnis als `toolResponse`, sonst als markierte `clientContent`-Eingabe (`turnComplete: true` bricht eine laufende Erzeugung ab → erst nach `interrupted`/`turnComplete` den Ton freigeben). Erneute Werkzeugaufrufe ohne neue Mitschrift aus dem Speicher beantworten (keine doppelten Aktionen).
- **Funktionsaufrufe bei 3.8 sind standardmäßig `NON_BLOCKING`:** Wer warten will, muss `behavior: "BLOCKING"` ausdrücklich setzen (bei Extended Thinking verboten, bei 3.1 Flash nicht dokumentiert, dort weglassen). `scheduling` (INTERRUPT/WHEN_IDLE/SILENT) steht laut Doku-Beispiel im `response`-Objekt der FunctionResponse.
- Text mitten in der Sitzung: bei 3.8 `clientContent` (Rollen user/model, in Reihenfolge); `realtimeInput.text` ist schneller, aber ohne feste Reihenfolge; 3.1 Flash nur `realtimeInput.text`.
- **Natürlich statt wörtlich (Jarvis 1.8.193):** Native Audio hat nur AUDIO als Antwort-Modalität; Text gibt es nur als `outputTranscription`, die dem Ton hinterherläuft (die letzte Mitschrift eines Zugs kommt vor `generationComplete`/`interrupted`, dann `turnComplete`; ai.google.dev/api/live, abgerufen 20.10.2026). Folge: Eigene Modell-Äußerungen lassen sich nur prüfen, wenn man ihren Ton puffert und erst nach der Mitschrift freigibt (Jarvis: neutrale Signale aus fester Wortliste, ≤ 3 s, Entscheidung 400 ms nach `toolCall`/`turnComplete`, ohne Mitschrift stumm). Die gesprochene Agenten-Antwort selbst ist vor dem Abspielen **nicht** prüfbar, ohne die ganze Antwort zu verzögern: Treue der Ausformulierung hängt an der Anweisung. Am Gerät offen: ob 3.8 bei `BLOCKING` vor dem `toolCall` überhaupt Ton erzeugt und wie weit die Mitschrift dann nachläuft.

**Stimmen:** 30 (Zephyr, Puck, Charon, Kore, Fenrir, Leda, Orus, Aoede, Callirrhoe, Autonoe, Enceladus, Iapetus, Umbriel, Algieba, Despina, Erinome, Algenib, Rasalgethi, Laomedeia, Achernar, Alnilam, Schedar, Gacrux, Pulcherrima, Achird, Zubenelgenubi, Vindemiatrix, Sadachbia, Sadaltager, Sulafat), gelten für alle Live-Modelle und sprechen jede Sprache. Standardstimme undokumentiert → `voiceName` immer setzen. Hörprobe: einmal je Stimme erzeugen und zwischenspeichern.

## 🔗 Bezug zum Bug-Almanach
| Best-Practice | Bug-Abschnitt (`bugs/apis/google-gemini-api.md`) |
|---|---|
| 1 SDK & Client | A1, A2, A3, C8 |
| 2 Modelle & Versionierung | G17, G18 |
| 3 Thinking / Reasoning | B4, B5, F16 |
| 4 Structured Output | E13 |
| 5 Function Calling / Tools | E11, E12, E13 |
| 6 Safety & Antwortpruefung | D9, D10, B5 |
| 7 Context Caching & Token-Effizienz | (praeventiv, kein Bug) |
| 8 Streaming, Rate-Limits & Resilienz | I21, I22, C7, F15, H19, H20 |
| 9 Embeddings (modell-abhängig) | J23, J24, J25 |
| 11 Embedding-Modellwahl | `bugs/apis/local-openai-compatible.md` §22–§26 |
| 12 Marktstand und multimodale Suche | L35, L36, L37, L38, L39 |
| 13 Live-Sprachdialog | M40, M41, M42, M43, M44, M45, M46 |
