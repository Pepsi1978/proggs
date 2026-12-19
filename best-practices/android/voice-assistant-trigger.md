# Android Voice-Assistant-Auslösung + Wake-Word + Mikrofon — Best Practices

**Stand:** 2026-10-17 (Erstlauf 2026-06-11, 7 Researcher; §2.3–§2.5 2026-10-17, 10-Researcher-Schwarm, Jarvis 1.8.130,
sherpa-onnx 1.13.8, ORT 1.31, Galaxy Fold 8).
**Anlass:** App, die per Weckwort den ChatGPT-Sprachmodus startet (Wake-Word → Assist-Geste).
**Versions-Anker:**
- **Zielgeraet:** Samsung Galaxy S23 Ultra, **One UI 6.1.1 / Android 14 (API 34)**.
- **ChatGPT-App:** ab **v1.2025.070** als Standard-Assistent setzbar (Assist-Geste startet Advanced Voice Mode direkt).
- **Wake-Word:** **sherpa-onnx KWS** (Apache-2.0, gleiche Engine wie der Windows-VoiceAgent + BestJournalAndroid native `.so`), Plan B **openWakeWord**.

> **Zweite Seite der Medaille zum Bug-Almanach** ([`bugs/android/voice-assistant-trigger.md`](../../bugs/android/voice-assistant-trigger.md)):
> der Almanach sagt *was schiefgeht und wie man es umgeht*, diese Datei sagt *wie man es von vornherein
> richtig macht*. Quellen-Rangordnung: offizielle Android/Google-Quelle (developer.android.com, AOSP) =
> Grundwahrheit (`offiziell`), Community/Blogs = `extern` (sekundaer).
> **Abgrenzung:** Reines Framework/Service/Permission-Verhalten steht zusaetzlich in
> [`best-practices-android-platform.md`](best-practices-android-platform.md). Diese Datei fokussiert das
> SPEZIAL-Thema „fremden Sprachassistenten per Weckwort ausloesen".

---

## ⚡ Kurzcheck (Stufe A — vor der Arbeit lesen)

> **Digest-Modell** (`bugs/SYSTEM.md` §11): Kurzcheck = Stufe-A-Pflichtlektüre (`Read` mit `limit=80`).

| # | Situation | Best Practice (Kurzform) | Volltext |
|---|-----------|--------------------------|----------|
| 1 | Fremden Default-Assistant per App ausloesen | Geht NICHT aus normalem App-Code (System-only). Nur via Shizuku (keyevent 219) ODER Accessibility-UI-Automation | §1 |
| 2 | Persistenz-Anspruch (24/7, ueberlebt Reboot/Sperren) | Accessibility > Shizuku (Shizuku ohne Root nicht persistent; One UI 6.1.1 stoppt es beim Sperren) | §1.3 |
| 3 | Wake-Word-Engine waehlen | sherpa-onnx KWS (frei, open-vocab); Plan B openWakeWord; Silero-VAD davorschalten | §2 |
| 4 | Wake-Rate des eigenen Worts | VOR dem Bau live testen + Threshold/Boosting tunen (EN-Modelle wecken teils schwach auf) | §2.2 |
| 5 | Dauerhaft am Mic lauschen (Android 14) | Foreground-Service `foregroundServiceType="microphone"` + `FOREGROUND_SERVICE_MICROPHONE` | §3.1 |
| 6 | Service starten | AUS DEM VORDERGRUND starten (RECORD_AUDIO ist while-in-use); `START_STICKY` + Watchdog | §3.2 |
| 7 | Samsung One UI killt den Dienst | Akku „Uneingeschraenkt" + aus Tiefschlaf-Liste raus + Adaptiver Akku AUS (In-App-Setup-Screen) | §3.3 |
| 8 | Mikrofon an ChatGPT uebergeben | `stop()` → `release()` → **300–500 ms warten** → DANN Assist ausloesen | §4 |
| 9 | Wake-Word-App `setPrivacySensitive` | NIEMALS `true` (sperrt ChatGPT vom Mic aus) | §4.2 |
| 10 | Fremde Voice-Session WIEDER beenden | `KEYCODE_HEADSETHOOK` an ChatGPTs Media-Session (`AudioManager.dispatchMediaKeyEvent`); Erkennung via `mode == MODE_IN_COMMUNICATION`, nicht via `micSilenced` | §1.4 |
| 11 | Dauer-Lauschen ohne Akkufresser/Waerme | Zweistufige Pipeline: WebRTC-VAD (`VERY_AGGRESSIVE`!) gate't die ASR; Pre-Roll ~300 ms; Silence-Hangover > ASR-Endpoint (~800 ms); Gate-Statistik-Sonde ins Log | §6 |
| 12 | Eigene Phrase mit sherpa-KWS auf Recall trimmen | `numTrailingBlanks=0`, `maxActivePaths=8`, Schwelle/Boost je Zeile, Teilphrase ohne Auftakt + Lautvarianten (nur Tokens aus `tokens.txt`), leise Rufe vor dem Spotter in Float verstaerken (Begrenzer, nicht im Laerm) | §2.3 |
| 13 | Weckwort + Sprecherverifikation fuer kurze Rufe | Anlernen auch schnell/leise mit lockerem Spotter; Mehrfach-Templates (max(Zentroid, Top-3)); Schwelle je Empfindlichkeit + Sprachdauer; Dauer protokollieren | §2.4 |
| 14 | Wake-Word fuer deutschen Sprecher langfristig | Open-Vocab-EN-Modell bleibt Notloesung: eigenes Modell (livekit-wakeword / openWakeWord) mit ECHTEN Aufnahmen trainieren, gegen Hold-out messen; ASR-Zweitstufe (Canary-180M-Flash, sherpa) optional | §2.5 |
| 15 | Claude auf Android per Weckwort | App-Link für neuen Chat plus Bedienungshilfe, Mikrofon bis Gesprächsende freigeben. | §7 |

---

## 1. Den fremden Sprachassistenten ausloesen — realistische Wege

**Grundwahrheit (`offiziell`, AOSP):** Die echte Assist-Geste (Long-Press) ist eine privilegierte
SystemUI-Operation. `SearchManager.launchAssist` ist `@SystemApi`; `VoiceInteractionService.showSession`
darf nur die aktive Default-Assist-App auf SICH selbst aufrufen. Eine normal signierte Play-Store-App
kann die Geste **nicht 1:1 nachbilden**. Plane nie damit, „einfach den Assistenten zu starten".

Drei gangbare Wege (mit ehrlichen Trade-offs):

### 1.1 Shizuku + `KEYCODE_ASSIST` (219) — der „echte", aber fragile Weg
- App nutzt die Shizuku-API (`dev.rikka.shizuku:api`), Shizuku laeuft als shell-UID (2000) und darf
  `input keyevent 219` bzw. `IInputManager.injectInputEvent()`. Das loest den eingestellten
  Default-Assistant (z.B. ChatGPT) aus — die sauberste, „echte" Geste.
- **Nur waehlen, wenn das Geraet Shizuku persistent halten kann** (Root, oder Nutzer akzeptiert
  Neustart nach Reboot). Auf One UI 6.1.1 ungeeignet (siehe Almanach #3).

### 1.2 Accessibility-Service (UI-Automatisierung) — der dauerhafte Weg (Default-Empfehlung)
- Der `AccessibilityService` ueberlebt Reboot und Bildschirm-Sperren (sobald einmal aktiviert).
- Ablauf: ChatGPT per Intent oeffnen → auf das UI warten → Voice-Button per `contentDescription`
  finden (`findAccessibilityNodeInfosByText`/`...ByViewId`) → `ACTION_CLICK`. Robust genug fuer eine
  private Single-User-App.
- **Nachteil:** fragil gegen ChatGPT-UI-Aenderungen → Button-Erkennung tolerant (mehrere Label-Varianten:
  „Voice", „Start voice mode", „Sprachmodus") + Fallback-Logging bauen.
- Accessibility kann KEIN `KEYCODE_ASSIST` injizieren — nur App-UI bedienen (Back/Home/Recents + Klicks).

### 1.3 Eigene App ALS Default-Assistant (`VoiceInteractionService`)
- Nur sinnvoll, wenn die App SELBST der Assistent sein soll. Loest das „fremden Assistenten starten"-
  Problem nicht (sie wuerde ChatGPT als Assistent ersetzen). Hier nicht der Weg.

**Persistenz-Faustregel:** Anspruch „jederzeit per Weckwort, ohne Gefummel" → **Accessibility (1.2)**.
Shizuku nur bei Root oder bewusst akzeptierter Reboot-Fummelei.

### 1.4 Eine laufende fremde Voice-Session (ChatGPT) WIEDER beenden — der saubere Weg

Spiegelbild zum Ausloesen. Am Galaxy Fold 6 (One UI 8 / Android 16) verifiziert (2026-06-11).
Reihenfolge der Robustheit:

1. **Bester Weg — Media-Button `KEYCODE_HEADSETHOOK` (kein Sonderrecht, `offiziell`):** ChatGPT-Voice
   meldet eine MediaSession `VoiceModeService` an. Ein Headsethook beendet die Session zuverlaessig
   (Audio → `MODE_NORMAL`). `PAUSE`/`STOP`/`PLAY_PAUSE` ignoriert ChatGPT.
   ```kotlin
   val am = ctx.getSystemService(AudioManager::class.java)
   if (am.mode == AudioManager.MODE_IN_COMMUNICATION) {       // nur wenn ChatGPT-Voice laeuft
       val t = SystemClock.uptimeMillis()
       am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_HEADSETHOOK, 0))
       am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP,   KeyEvent.KEYCODE_HEADSETHOOK, 0))
   }
   ```
   Teardown dauert 1–3 s → verzoegert ueber den Audio-Modus verifizieren, sonst zweiten Druck senden.
   (`developer.android.com/reference/android/media/AudioManager#dispatchMediaKeyEvent`)
2. **Erkennung „laeuft noch?":** `AudioManager.mode == MODE_IN_COMMUNICATION` (zuverlaessig). NICHT
   `AudioRecordingCallback.isClientSilenced`/`micSilenced` (flaky). Echtes GSM-Telefonat = `MODE_IN_CALL`
   → durch das `IN_COMMUNICATION`-Gate automatisch ausgenommen.
3. **Trigger „Kugel weggewischt":** `AccessibilityService` beobachtet `TYPE_WINDOW_STATE_CHANGED`/
   `TYPE_WINDOWS_CHANGED`; verschwindet ChatGPTs Fenster, waehrend `IN_COMMUNICATION` noch gilt →
   Headsethook senden. (Manueller Not-Aus-Knopf braucht KEINE Bedienungshilfe — `dispatchMediaKeyEvent`
   reicht.)
4. **Fallback, falls dispatch je OEM-blockiert:** `NotificationListenerService` +
   `MediaSessionManager.getActiveSessions(listener)` → Controller von `com.openai.chatgpt` →
   `controller.dispatchMediaButtonEvent(HEADSETHOOK)` (gezielt an die Session).
5. **Was NICHT zu empfehlen ist:** ChatGPTs UI-Knoepfe klicken (Kugel hat keinen Beenden-Knopf,
   In-App-„Beenden" stoppt die Aufnahme nicht zuverlaessig); Recents-Karte per A11y wegwischen
   (One-UI-Recents ist oft Secure-Window → Karten im A11y-Tree nicht lesbar, fragil); `force-stop`
   via Shizuku (zuverlaessig, aber One UI 8 haelt Shizuku ohne Root nicht persistent, siehe Almanach §3).

## 2. Wake-Word-Engine

### 2.1 Engine-Wahl
- **Primaer sherpa-onnx KWS** (`offiziell` k2-fsa): Apache-2.0, open-vocab (Weckwort ohne Retraining
  ueber Keyword-Datei + Threshold), offizielle vorgebaute Android-APKs, voll offline. Wissens-Uebertrag
  vom Windows-VoiceAgent (gleiche Keyword-Dateien).
- **Plan B openWakeWord**: Apache-2.0, fertige Kotlin-Libs, dokumentierte False-Accept-Rate ~0,18–1/h;
  Custom-Wort braucht ~1 h Colab-Training.
- **Porcupine** nur wenn maximale Genauigkeit > Kosten/Freiheit (Free-Tier nur 3 MAU, sonst Lizenz).
- **Vosk/Snowboy meiden** (schlechte Wake-Genauigkeit / eingestellt).
- **Immer Silero-VAD vorschalten**: spart Akku und senkt Fehlausloeser (nur bei Sprache aufwecken).

### 2.1a openWakeWord „Hey Jarvis“ in Kotlin (Jarvis, 12.10.2026, gegen die Python-Vorlage geprüft)
Fuer ein festes englisches Weckwort, fuer das openWakeWord ein fertiges Modell hat (`hey_jarvis`, `alexa`,
`hey_mycroft` …), ist das der kuerzeste Weg: kein Training, drei ONNX-Dateien (~3,7 MB) ins APK, ONNX Runtime.
Umsetzung: `Jarvis/app/src/main/java/de/frank/jarvis/weckwort/WeckwortErkenner.kt`.
- Modelle: Release v0.5.1 (`melspectrogram.onnx`, `embedding_model.onnx`, `hey_jarvis_v0.1.onnx`). Lizenz: Merkmals-
  modelle Apache-2.0, **Weckwort-Modelle CC BY-NC-SA 4.0** — nie in eine App, die verkauft wird.
- Pipeline je 80-ms-Block (1280 Werte, 16 kHz): Mel-Modell auf den **letzten 1760 Werten** (Block + 480 Vorlauf),
  Eingabe `[1, N]` = **rohe int16-Werte als float, NICHT auf ±1 normiert**; Ausgabe `x/10 + 2`, 8 neue Zeilen à 32.
  Mel-Puffer mit 76 Zeilen aus Einsen starten. Einbettung: letzte 76 Zeilen `[1,76,32,1]` → 96 Werte.
  Urteil: letzte 16 Einbettungen `[1,16,96]` → Wert 0..1. Eingabenamen nicht hartkodieren (`x.1` beim Weckwort-Modell),
  `session.inputNames.first()` nehmen; Ausgaben flach ueber `OnnxTensor.floatBuffer` lesen (keine 4D-Casts).
- Nachbau in Python Wert fuer Wert gleich wie `openwakeword.Model` (0.4.0). Messung mit Piper-Stimmen: Englisch
  0,996–0,999; deutsche Stimme (Thorsten) je nach Aussprache 0,07–0,998, „Hey Dschärwis“ ~0,42 → **fuer deutsche
  Aussprache Schwelle 0,3–0,5 einstellbar machen**. Fehlausloeser: „Mein Assistent **heißt Jarvis**“ → 0,99
  (klingt wie „hey Jarvis“); normale Saetze ohne Jarvis < 0,01.

### 2.1b openWakeWord und sherpa-onnx in EINER App (Jarvis, 14.10.2026)
- Die sherpa-onnx-AAR bringt ihre eigene `libonnxruntime.so` mit (1.13.8: ORT 1.28.2). Neben
  `com.microsoft.onnxruntime:onnxruntime-android` kollidiert der Pfad; `pickFirsts` wählt eine ZUFÄLLIGE Kopie.
- **SIGILL auf SME ohne SME2 (Fold 8 / SM8850):** ORT ab 1.22 rechnet auf ARM mit KleidiAI-Routinen, die SME2-Befehle
  (`ptrue pn9.b`) ausführen, obwohl die CPU nur SME hat → Absturz in `OrtSession.run`. Prüfen: `/proc/cpuinfo`
  Features `sme` ohne `sme2`. Abhilfe ohne alte Versionen: Session-Option `mlas.disable_kleidiai = 1` (ab ORT 1.28
  im Binary), nur auf solchen Geräten. Gilt bibliotheksweit, also nur sicher, wenn alle Nutzer DIESELBE ORT laden.
- **Eine ORT für beide:** sherpa-AAR ohne `libonnxruntime.so` einbinden und die Symbolversion von `OrtGetApiBase`
  (`VERS_<ort>`) in `libsherpa-onnx-jni.so` auf die Microsoft-ORT umschreiben (Name + ELF-Hash im `.gnu.version_r`).
  Sonst: `dlopen failed: cannot locate symbol "OrtGetApiBase"`. Skript: `Jarvis/app/libs/sherpa_anpassen.py`.
- **ORT 1.31 (Android) hat Telemetrie** an Microsoft (android_id, Netz, Akku) über den ContentProvider
  `ai.onnxruntime.TelemetryInitializer`, der beim App-Start läuft: im Manifest `tools:node="remove"`, zusätzlich
  `OrtEnvironment.getEnvironment().setTelemetry(false)`.
- Version der mitgelieferten ORT vor jedem AAR-Update prüfen (Regex `1\.\d\d\.\d` über die Bytes des .so).
- Umsetzung: `Jarvis/.../weckwort/PhrasenErkenner.kt` (KeywordSpotter aus Assets, Kotlin-Port des Unigram-Tokenizers
  aus `VoiceAgent/Core/SentencePieceUnigram.cs`), umschaltbar neben „Hey Jarvis“, weil das EN-Gigaspeech-Modell
  je nach Wort schwach aufweckt (Almanach §7).

### 2.2 Wake-Rate VOR dem Bau verifizieren
Englische Modelle (z.B. sherpa-onnx EN-Gigaspeech) wecken empirisch teils schwach auf (Almanach #7).
Daher: Aufweck-Rate fuers konkrete Weckwort LIVE testen, `keywords_threshold` + `keywords_score`
(Boosting) tunen, ggf. Modell wechseln. Nicht blind auf Default-Threshold 0.5 verlassen.

### 2.3 sherpa-onnx KWS auf Recall trimmen (Jarvis 1.8.130, 17.10.2026)
- **Kotlin-Vorgaben ueberschreiben** (`offiziell`, AAR 1.13.8 per javap): `numTrailingBlanks=0` (Vorgabe 2 verlangt
  eine Pause hinter der Phrase), `maxActivePaths=8` (Vorgabe 4), `keywordsThreshold`/`keywordsScore` auf die eigenen
  Werte. Almanach §15.
- Zeilen-Syntax `tokens :boost #schwelle`, Varianten mit `/`; nie `#0` (faellt auf global 0,25). Varianten: Teilphrase
  ohne Auftakt, deutsche Lautung in englischer Schreibung („HANDY" → HENDY/HENDI). Nur Tokens aus `tokens.txt`.
- Offizielle KWS-Modelle (Stand 10/2026): nur gigaspeech-3.3M (EN, BPE), wenetspeech-3.3M (ZH) und **zh-en-3M-2025-12-20**
  (EN ueber Phoneme) — A/B-Kandidat fuer Akzent. Kein deutsches KWS-Modell. (`extern`: github.com/k2-fsa/sherpa-onnx/releases/tag/kws-models)
- Leise Sprache: Log-Mel ist NICHT pegelinvariant, sherpa hat kein CMVN → vor dem Spotter in Float verstaerken
  (Ziel aus dem Rauschboden, max ~x6, Begrenzer sofort, Anstieg langsam), im Laerm nicht. AudioSource
  `VOICE_RECOGNITION` behalten (CDD 5.4.2: kein AGC/NS), keine `audiofx`-AGC. openWakeWord-Eingang nicht anfassen (int16-Skala).
- Bug #3990 (Reset nach Stille) abfangen: Strom nach eigener Stille-Erkennung neu anlegen (Almanach §16).

### 2.4 Sprecherverifikation fuer kurze Weckwort-Rufe (CAM++, 17.10.2026)
- Kurze Aeusserungen (< 1,5 s) liefern niedrigere Kosinuswerte; feste Schwellen um 0,6 sperren den Besitzer aus.
  ModelScope-Beispiel fuer CAM++: 0,31. Apple „Hey Siri": mehrere Einzel-Templates, Ergaenzung aus akzeptierten Rufen,
  Grauzone mit Nachpruefung an der Folge-Anfrage. (`extern`: machinelearning.apple.com/research/personalized-hey-siri)
- Rezept: Wert = max(Kosinus zum Zentroid, Mittel Top-3 Einzelproben); dieselbe Funktion fuer Leave-one-out-Schwelle;
  Abzug je Empfindlichkeit und Sprachdauer; Boden 0,45 (nicht 0,40: der max-Wert hebt auch Fremde leicht an). Anlernen mit lockerem Spotter + Varianten, damit schnelle/leise
  Proben ins Profil kommen. Sprachdauer + Wert protokollieren und Schwellen aus Besitzer-Quantilen nachziehen.
- Groessere SV-Modelle (ERes2NetV2, 71 MB, ~7x Rechenlast) nur per A/B am eigenen Protokoll; WeSpeaker `_LM`-Varianten meiden.

### 2.5 Langfristig: eigenes Weckwort-Modell (Recherche 17.10.2026)
- Einziger neutraler Mehr-Engine-Test (Jaco, EN): openWakeWord/Porcupine ~3–6 % FRR bei 1 FA/h, microWakeWord 34 %.
  Keine unabhaengigen Zahlen fuer DE-Sprecher. Home Assistant senkte FRR mit echten Mehrsprecher-Aufnahmen 18 % → 5 %.
- **livekit-wakeword** (Apache-2.0): gleiche Mel/Embedding-Modelle wie openWakeWord, ONNX-Export passt in dieselbe
  Kotlin-Pipeline (Klassifikator-Eingabe in Netron pruefen), 30 Sprachen ueber VoxCPM-TTS; Training auf GPU/WSL2.
  Eigene Aufnahmen als Positive + Hold-out, mindestens 3 h Umgebungsaudio als Negativ messen.
- Android-Hotword-API (`HotwordDetectionService`) bleibt fuer Dritt-Apps gesperrt (`MANAGE_HOTWORD_DETECTION`);
  EU-DMA-Entscheidung 16.07.2026: Oeffnung fuer Dritte ab Android 18 bis 01.08.2027. Porcupine: kein Free/Privat-Tarif mehr.
- ASR als Zweitstufe: Canary-180M-Flash int8 (DE-WER ~4,8, ~198 MB, CC-BY-4.0) laeuft in sherpa 1.13.8; Whisper tiny/base
  fuer DE zu schwach; Vosk small-de nur Notloesung.

## 3. Dauer-Mic-Foreground-Service (Android 14 / One UI 6)

### 3.1 Manifest (Pflicht)
```xml
<uses-permission android:name="android.permission.RECORD_AUDIO" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" /> <!-- API 34 Pflicht -->
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />
<uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
<service android:name=".WakeWordService"
    android:foregroundServiceType="microphone" android:exported="false" />
```
Fehlt `foregroundServiceType` + `FOREGROUND_SERVICE_MICROPHONE` → `MissingForegroundServiceTypeException` (Almanach #4).

### 3.2 Laufzeit
- RECORD_AUDIO zur Laufzeit anfordern und Grant pruefen, BEVOR der Service startet.
- Service AUS DEM VORDERGRUND starten (sichtbare Activity / Notification-Interaktion); Hintergrund-Start
  → `SecurityException` (while-in-use), Almanach #5. Akku-Ausnahme erlaubt zusaetzlich FGS-Start aus dem Hintergrund.
- `startForeground(...)` mit `ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE` binnen ~5 s.
- `onStartCommand` → `START_STICKY`; `onTaskRemoved` → Restart (Receiver/AlarmManager/WorkManager-Watchdog).
- `PARTIAL_WAKE_LOCK` halten. Dauer-Notification + gruener Privacy-Punkt sind Pflicht (nicht abschaltbar).
- Reboot: BOOT_COMPLETED darf den Mic-FGS NICHT direkt starten → Notification „Tippen zum Aktivieren".

### 3.3 Samsung One UI 6 — In-App-Setup-Screen (sonst Dienst gekillt)
Nutzer durch diese Schritte fuehren (Deep-Links anbieten): App-Akku „Uneingeschraenkt"; aus
„Apps im Ruhezustand/Tiefschlaf" entfernen; Adaptiver Akku AUS; „Nicht genutzte Apps schlafen legen" AUS;
`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`-Dialog. Quelle: dontkillmyapp.com/samsung.

## 4. Mikrofon-Uebergabe an ChatGPT (ohne Konflikt)

### 4.1 Ablauf (Reihenfolge ist alles)
```
1. Wake-Word erkannt
2. AudioRecord.stop()
3. AudioRecord.release()        // native Mic-Ressource freigeben (Pflicht)
4. 300–500 ms warten            // HAL-Flush ist ab Android 16 NICHT synchron (Almanach #8)
5. Assist/Voice ausloesen (Accessibility-Klick bzw. Shizuku keyevent)
6. Per AudioRecordingCallback/Lifecycle erkennen, wann ChatGPT fertig ist
7. AudioRecord neu erstellen + startRecording() → wieder lauschen
```

### 4.2 Stolperfallen
- `setPrivacySensitive(true)` auf der Wake-Word-App NIEMALS setzen — wuerde ChatGPT vom Mic aussperren.
- `AudioRecordingCallback.onRecordingConfigChanged` + `isClientSilenced()` nutzen, um sauber zu erkennen,
  wann die eigene Aufnahme stillgeschaltet wurde (guter Auto-Stop-Trigger).
- AudioFocus loest den Mic-Konflikt NICHT (regelt nur Wiedergabe) — nicht als Loesung einplanen.

## 5. ChatGPT-spezifisch (Stand 2026-06)
- Kein offizieller `chatgpt://`-Deep-Link in den Voice-Modus, kein eigenes Hotword („Hey ChatGPT" gibt es nicht).
- Es existieren ein Voice-Mode-Homescreen-Widget und teils eine Schnelleinstellungs-Kachel.
- Vor Architektur-Entscheidung am Geraet verifizieren:
  `adb shell dumpsys package com.openai.chatgpt` (Activities, Intent-Filter `ASSIST`/`VOICE_COMMAND`,
  `<data scheme="chatgpt">`), `adb shell cmd shortcut get-shortcuts com.openai.chatgpt`.

## 6. Low-Power Always-Listening — die „Ok Google"-Pipeline fuer normale Apps (NEU 2026-06-12)

> Live umgesetzt + gemessen in VoiceKey 0.6.0 (Fold 6): 70–78 % CPU → **3,5–10,7 %**.

### 6.1 Die Wahrheit ueber „Ok Google"
Das echte „Ok Google" laeuft auf einem **Low-Power-DSP** im SoC (SoundTrigger HAL) — das Mikro ist
fuer die CPU „aus". Die zugehoerige API (`AlwaysOnHotwordDetector`/`HotwordDetectionService`) ist
seit Android 12 **@SystemApi, nur fuer die Default-Assistant-App**. Eine normale App kann das NICHT
nutzen — ihr Mikro muss offen bleiben. (`offiziell`: source.android.com/docs/whatsnew/android-12-release)

### 6.2 Stand der Technik fuer Dritt-Apps: zweistufige Pipeline
```
AudioRecord (16 kHz mono, 100-ms-Chunks)
  └─> Stufe 1: WebRTC-VAD, Mode VERY_AGGRESSIVE   (GMM, µs pro Frame — quasi gratis)
        └─ Stille  -> NICHTS rechnen (das ist die Ersparnis), Pre-Roll-Ring pflegen
        └─ Sprache -> Stufe 2: ASR/KWS (Vosk-Grammatik o.ae.) fuettern
```
- **`Mode.VERY_AGGRESSIVE` ist Pflicht** — `NORMAL` laesst Raum-Rauschen als „Sprache" durch,
  das Gate ist dann dauernd offen und die Pipeline spart NICHTS (Almanach §13, selbst erlebt).
- **Pre-Roll-Puffer (~300 ms):** der VAD braucht ~50 ms zum Anschlagen; ohne Vorlauf fehlt der
  Wortanfang („…k chatty") und die Erkennung leidet.
- **Silence-Hangover > ASR-Endpoint:** Vosk finalisiert eine Aeusserung erst nach ~500 ms Stille —
  das Gate muss laenger offen bleiben (800 ms), sonst kommt das Ergebnis nie.
- **Gate-Statistik-Sonde** (Anteil offener Chunks pro 30 s) ins strukturierte Log — nur so ist
  belegbar, dass das Gate wirklich spart (observability-first).
- Lib: `com.github.gkonovalov.android-vad:webrtc:2.0.10` (MIT, 158 KB, JitPack — kein ONNX noetig).
  Silero-VAD (gleiche Lib, `:silero`) ist genauer, braucht aber ONNX Runtime; fuers Gate vor einer
  ASR reicht WebRTC voellig.

### 6.3 Engine-Matrix fuer FREI waehlbare Wake-Woerter (DE+EN, Stand 2026-06)
| Engine | Open-Vocab? | Deutsch? | Kosten/Risiko | Urteil |
|--------|------------|----------|---------------|--------|
| Picovoice Porcupine | Console-Training in Sekunden | ja | **Free Tier ENDET 30.06.2026** — Keys werden deaktiviert | fuer private Apps TOT |
| sherpa-onnx KWS | ja (Token-Datei) | **nein** (nur ZH/EN) | frei (Apache-2.0) | fuer DE-Woerter riskant |
| openWakeWord | nein (Colab-Training pro Wort) | trainierbar | frei | nur bei festem Wortschatz |
| **Vosk-Grammatik + VAD-Gate** | **ja** (beliebige Woerter) | **ja** | frei; nackt ein Akkufresser — NUR mit Gate | **Default fuer frei waehlbare Woerter** |

---

## 7. Neuen Claude-Sprachchat öffnen

Stand 19.12.2026, Android 17, Claude 1.261217.19. Der App-Link `https://claude.ai/new` löst auf dem
Fold 8 mit `ACTION_VIEW` und `setPackage("com.anthropic.claude")` zu Claude auf. Im entsperrten
Zustand über die Bedienungshilfe auf den neuen Chat warten. Nur einen eindeutigen sichtbaren Knopf
„Sprachmodus“ oder „Voice Mode“ aktivieren. Diktat und Systemassistent sind eigene Funktionen.
Das Weckwort-Mikrofon vorher freigeben und erst nach Ende der Aufnahme wieder öffnen.
Die App enthält einen Vordergrunddienst für den Sprachmodus. Ob ein Gespräch beim App-Wechsel weiterläuft,
muss im Betrieb beobachtet werden. Die Beschriftungen sind versionsabhängig.

Offiziell beschreiben [Anthropic](https://support.claude.com/en/articles/11101966-use-voice-mode) den manuellen Start und [Android](https://developer.android.com/reference/android/view/accessibility/AccessibilityNodeInfo.AccessibilityAction#ACTION_CLICK) die Klickaktion.
Externe Beispiele sind [Voice Relay](https://github.com/lperezmo/voice-relay-android/blob/f586984bd0383c514befe7aa12ab0731396e8893/app/src/main/kotlin/com/lperezmo/voicerelay/ClaudeVoicePress.kt) und [OK Claude](https://github.com/JunaidQadirB/okclaude).

## 🔗 Bezug zum Bug-Almanach ([`bugs/android/voice-assistant-trigger.md`](../../bugs/android/voice-assistant-trigger.md))

| Best-Practice (hier) | Verhindert Bug(s) im Almanach |
|----------------------|-------------------------------|
| §1 Realistische Auslöse-Wege | #1 (ACTION_ASSIST unzuverlässig), #2 (INJECT_EVENTS), #3 (Shizuku-Persistenz) |
| §2 Engine-Wahl + Wake-Rate-Test | #7 (schwache Wake-Rate) |
| §2.3 KWS-Tuning, §2.4 SV fuer kurze Rufe | #15 (Kotlin-Vorgaben), #16 (Reset nach Stille), #17 (Besitzer abgewiesen) |
| §3 FGS korrekt + Samsung-Setup | #4 (FGS-Type), #5 (Hintergrund-Start), #6 (Samsung killt) |
| §4 Mic-Übergabe | #8 (HAL-Delay), #9 (setPrivacySensitive) |
| §5 ChatGPT-Einstiegspunkte | #10 (kein Deep-Link/Hotword) |
| §6 Low-Power-Pipeline (VAD-Gate) | #13 (VAD NORMAL wirkungslos), #14 (Engine-Auswahl 2026) |

## Quellen
- Assist/Intents + VoiceInteractionService: developer.android.com/develop/devices/assistant; /reference/android/service/voice/VoiceInteractionService
- AOSP SearchManager.launchAssist (@SystemApi): android.googlesource.com/platform/frameworks/base SearchManager.java
- Shizuku: github.com/RikkaApps/Shizuku-API; shizuku.rikka.app; Issue #612 (One UI 6.1.1)
- sherpa-onnx KWS: k2-fsa.github.io/sherpa/onnx/kws · openWakeWord: github.com/dscripka/openWakeWord
- FGS microphone: developer.android.com/develop/background-work/services/fgs/service-types · Samsung: dontkillmyapp.com/samsung
- Mic-Sharing: developer.android.com/media/platform/sharing-audio-input
- ChatGPT als Default-Assistant: 9to5google.com/2025/03/14; howtogeek.com/set-chatgpt-default-voice-assistant-on-android
- Low-Power (§6, Stand 2026-06-12): source.android.com/docs/whatsnew/android-12-release (AlwaysOnHotwordDetector @SystemApi);
  github.com/gkonovalov/android-vad (WebRTC/Silero-VAD, Parameter); alphacephei.com/vosk/android (nicht fuer Always-on);
  community.home-assistant.io/t/1012744 (Porcupine-Free-Tier-Ende 30.06.2026); k2-fsa.github.io/sherpa/onnx/kws (nur ZH/EN);
  github.com/Re-MENTIA/openwakeword-android-kt
