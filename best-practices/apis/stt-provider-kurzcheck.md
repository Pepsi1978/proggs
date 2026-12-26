# STT-Provider (Speech-to-Text, Deutsch) Kurzcheck

> **Nur der Kurzcheck (Stufe A).** Treffen Punkte auf deine konkrete Aufgabe zu — oder tritt in
> diesem Bereich ein Fehler auf — dann lies den ENTSCHEIDENDEN Abschnitt im VOLLTEXT (gleicher
> Titel ohne "Kurzcheck"), nicht nur diese Kurzfassung.

Stand: 21.10.2026, ergänzt 22.10.2026 10:01, ergänzt 26.12.2026 23:04 · Quelle: Studie `Recherchen/stt-vergleich` (10 Berichte + eigener Messplatz)

## ⚡ Kurzcheck (Stufe A — vor der Arbeit lesen)

| # | Situation | Best Practice (Kurzform) | Volltext |
|---|-----------|--------------------------|----------|
| 1 | Deutsch-Qualität eines STT-Modells beurteilen | Nur HF Open ASR Leaderboard `multilingual_de.csv` (unabhängig); Artificial Analysis ist englischlastig; Herstellerzahlen nie quer vergleichen | §1 |
| 2 | Groq Turbo vs. large-v3 | large-v3 auf Deutsch belegt besser (HF CV 4,79 vs 8,58), gleiches Freikontingent; ggf. erst in der Groq-Konsole für die Org freischalten | §2 |
| 3 | Großes Gratis-Kontingent gesucht | Groq seit 14.12.2026 nur noch 100 Anfragen/2 h je Tag (§12); dauerhaft groß: Gemini Transcribe 1 (300/Tag) und Cloudflare Turbo (≈ 214 Min./Tag); alle besseren Anbieter nur einmalige Startguthaben | §3 |
| 4 | Gemini 3.5 Transcribe gratis (überholt, siehe 16) | Free Tier = 3 RPM / 25 RPD (429-Meldung 21.10.2026) → nur als Bezahlweg oder mit Rückfall | §4 |
| 5 | Eigennamen / Fachbegriffe | Vokabelliste mitschicken (Whisper `prompt`, Gemini `custom_vocabulary`, Deepgram je Begriff ein `keyterm`) — halbiert die Eigennamen-Fehler | §5 |
| 6 | Stille / leere Aufnahme | IMMER VAD-Sperre vor dem Upload: Whisper+Prompt gibt den Prompt aus, Gemini-LLM erfindet Sätze | §6 |
| 7 | LLM als STT (generateContent mit Audio) | Nur mit Stille-Sperre und Verbatim-Anweisung; dedizierte Transcribe-Modelle bevorzugen | §6 |
| 8 | Neuen Anbieter einbauen | Datei-Upload mit einem REST-Aufruf, Rückfall auf Groq bei Netz/429/5xx/leerer 200 | §7 |
| 9 | Messung eigener Kandidaten | Messplatz `Recherchen/stt-vergleich/messung/messen.py` + `seite/bauen.py` (WER mit deutscher Zahlen-/Abkürzungs-Normalisierung) | §8 |
| 10 | Datenschutz | Deepgram `mip_opt_out=true`; Gemini Free Tier: Apps für Dritte nur Paid; Mistral Free Mode trainiert | §9 |
| 11 | Lokal / offline | Parakeet v3 (sherpa-onnx/onnx-asr) ist auf Deutsch nur etwa Turbo-Niveau, bei Zahlen und Rauschen schwächer | §10 |
| 12 | Artificial-Analysis-Rangliste als Deutsch-Beleg | AA misst NUR Englisch; Deutsch nur HF/eigene Messung (Stand 22.10.2026) | §11 |
| 13 | Neue Kandidaten MAI-Transcribe-2 / Voxtral 3 / Grok Voice 2.0 | Englisch Top 6, Deutsch unbelegt → erst selbst messen; MAI-Preis 0,10 $/h nur bis 31.12.2026 | §11 |
| 14 | Wartezeit für ein Diktat abschätzen | AA-Speed-Factor ist nur Untergrenze; Netz dominiert → selbst messen (Groq ≈ 0,5 s, Gemini 2–4 s je 30 Wörter) | §11 |
| 15 | Startguthaben statt Dauer-Gratis | Deepgram 200 $, Speechmatics 100 $, AssemblyAI 50 $, Gladia 50 €, Alibaba 10 h/90 Tage (nur Singapur, nur Echtzeit) | §11 |
| 16 | Gemini als STT wählen | `gemini-transcribe-1` statt 3.5: gleicher Aufruf, 0,19 statt 0,31 $/h, gratis 30/Min. und 300/Tag, Eigennamen besser, 1 s schneller | §12 |
| 17 | Gemini-Transkription ausfallsicher machen | Kette: Modell mit Schlüssel 1 → bei 429/401/403 Schlüssel 2 → anderes Modell → Groq; `store:false`; ab 60 s Wort-Zeitstempel | §12 |
