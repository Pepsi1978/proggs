# Gemini Sprache-zu-Text: Preise und Free Tier (Stand 26.12.2026)

## Quellenkürzel

| Kürzel | URL |
|---|---|
| P | https://aistudio.google.com/docs/pricing (ai.google.dev/gemini-api/docs/pricing leitet mit 301 dorthin) |
| R | https://aistudio.google.com/docs/rate-limits |
| B | https://aistudio.google.com/docs/billing |
| T | https://aistudio.google.com/docs/terms (gültig ab 23.03.2026) |
| M | https://aistudio.google.com/docs/models |
| TOK | https://aistudio.google.com/docs/tokens |
| AU | https://aistudio.google.com/docs/audio |
| C | https://aistudio.google.com/docs/changelog |
| D | https://aistudio.google.com/docs/deprecations |
| AIS | https://aistudio.google.com/rate-limit (angemeldetes Dashboard, am 26.12.2026 selbst abgelesen, nur gelesen) |
| F | https://discuss.ai.google.dev/t/tier-2-gemini-3-5-transcribe-shows-10-000-rpd-but-api-enforces-100-rpd/183223 |

## 1. Kurzfazit

- Günstigstes Transkriptionsmodell: `gemini-transcribe-1`, rund 0,19 USD je Audiostunde, im Free Tier 30/min, 100.000 Tokens/min, 300/Tag (P, R, AIS).
- `gemini-3.5-transcribe`: Der alte Messwert vom 21.10.2026 (3/min, 25/Tag) gilt laut Dashboard weiterhin; dazu 10.000 Tokens/min (AIS).
- `gemini-4-neon` und `gemini-4-carbon` sind nicht im Free Tier (P, AIS).
- Die Modell-ID heißt `gemini-helium`, nicht `gemini-4-helium` (M, P).
- `gemini-4-argon` ist abgekündigt: seit 15.12.2026 werden Anfragen bestehender Projekte auf `gemini-4-carbon` zu Carbon-Preisen umgeleitet, neue Projekte können Argon nicht aufrufen (M).

## 2. Preise (Standard-Tarif, USD je 1 Mio. Tokens)

| Modell | Audio-Eingabe | Text-Ausgabe | Audio-Tokens/s | je Audiostunde | Quelle |
|---|---|---|---|---|---|
| gemini-transcribe-1 | 1,25 | 7,50 | 25 | 0,19 | P |
| gemini-transcribe-live-1 | 2,50 | 15,00 | 25 | 0,38 | P |
| gemini-3.5-transcribe | 2,00 | 12,00 | 25 | 0,31 | P |
| gemini-3.5-transcribe-live | 3,50 | 21,00 | 25 | 0,54 | P |
| gemini-3.8-flash bis 31.12.2026 | 0,75 | 3,75 | 32 | 0,13 | P, TOK |
| gemini-3.8-flash ab 01.01.2027 | 1,50 | 7,50 | 32 | 0,25 | P, TOK |
| gemini-3.5-flash-lite | 0,30 | 2,50 | 32 | 0,06 | P, TOK |
| gemini-helium | 1,50 | 7,50 | 32 | 0,25 | P, TOK |
| gemini-4-hydrogen | 1,50 | 7,50 | 32 | 0,25 | P, TOK |
| gemini-4-neon | 3,00 | 15,00 | 32 | 0,50 | P, TOK |
| gemini-4-carbon | 4,00 | 20,00 | 32 | 0,67 | P, TOK |

### Rechenweg

Audio-Tokens je Stunde: Transkriptionsmodelle 25 x 3.600 = 90.000 (P); allgemeine Modelle 32 x 3.600 = 115.200 (TOK, AU).
Ausgabe: 175 Text-Tokens je Minute = 10.500 je Stunde. Diese Annahme nennt P nur für die Transkriptionsmodelle; für die allgemeinen Modelle habe ich sie übertragen.
Preis = Audio-Tokens x Eingabepreis / 1 Mio. + 10.500 x Ausgabepreis / 1 Mio.

| Modell | Eingabe | Ausgabe | Summe |
|---|---|---|---|
| transcribe-1 | 0,1125 | 0,0788 | 0,1913 |
| transcribe-live-1 | 0,2250 | 0,1575 | 0,3825 |
| 3.5-transcribe | 0,1800 | 0,1260 | 0,3060 |
| 3.5-transcribe-live | 0,3150 | 0,2205 | 0,5355 |
| 3.8-flash (2026) | 0,0864 | 0,0394 | 0,1258 |
| 3.8-flash (2027) | 0,1728 | 0,0788 | 0,2515 |
| 3.5-flash-lite | 0,0346 | 0,0263 | 0,0608 |
| helium, hydrogen | 0,1728 | 0,0788 | 0,2515 |
| neon | 0,3456 | 0,1575 | 0,5031 |
| carbon | 0,4608 | 0,2100 | 0,6708 |

Einschränkungen:
- Bei allgemeinen Modellen zählen Denk-Tokens als Ausgabe (P). Sie sind oben nicht eingerechnet, der echte Preis liegt also höher.
- P nennt für `gemini-3.5-flash-lite` Audio ausdrücklich beim Eingabepreis. Bei 3.8-flash und den Gemini-4-Modellen steht nur ein einziger Eingabepreis ohne Aufteilung nach Art; dass er für Audio gilt, ist meine Folgerung (P).
- Die 25 Tokens/s gelten laut P für die Transkriptionsmodelle, die 32 Tokens/s ist die allgemeine Angabe (TOK, AU). Nicht selbst nachgemessen.

### Audio-Eingabe
Carbon, Neon, Helium, Hydrogen, 3.8-flash und 3.5-flash-lite nehmen Audio an (M und die jeweilige Seite unter https://aistudio.google.com/docs/models/<modell-id>).

## 3. Free Tier: enthalten und Grenzen

Werte aus dem Dashboard eines Projekts auf "Kostenlose Stufe" (AIS, 26.12.2026). "unbegr." heißt: Dashboard zeigt keine Grenze.

| Modell | Free | Anfragen/min | Tokens/min | Anfragen/Tag | Quelle |
|---|---|---|---|---|---|
| gemini-transcribe-1 | ja | 30 | 100.000 | 300 | P, R, AIS |
| gemini-transcribe-live-1 | ja | unbegr. | 50.000 | unbegr. | P, R, AIS |
| gemini-3.5-transcribe | ja | 3 | 10.000 | 25 | P, AIS |
| gemini-3.5-transcribe-live | ja | unbegr. | 20.000 | unbegr. | P, AIS |
| gemini-3.8-flash | ja | 5 | 250.000 | 20 | P, AIS |
| gemini-3.5-flash-lite | ja | 15 | 250.000 | 500 | P, AIS |
| gemini-helium | ja | 5 | 250.000 | 20 | P, AIS |
| gemini-4-hydrogen | ja | 5 | 250.000 | 20 | P, AIS |
| gemini-4-neon | nein | 0 | 0 | 0 | P, AIS |
| gemini-4-carbon | nein | 0 | 0 | 0 | P, AIS |

- Die offizielle Doku nennt Zahlen nur für die neuen Transkriptionsmodelle und einige andere; für 3.5-transcribe und die allgemeinen Modelle verweist sie auf das Dashboard (R).
- Grenzen gelten je Projekt, nicht je API-Schlüssel; das Tageskontingent setzt um Mitternacht Pacific Time zurück (R).
- Die Grenzen sind nicht garantiert (R).
- Transcribe 1 unterstützt weder Batch noch Flex noch Priority (R).

### Folgerung zu Tokens/min (nicht getestet)
Bei 25 Tokens/s entsprechen 10.000 Tokens rund 6,7 Minuten Audio (3.5-transcribe, Free), 100.000 rund 66 Minuten (transcribe-1, Free). Ob eine einzelne größere Datei abgelehnt wird, habe ich nicht geprüft.

### Dauergrenzen der Transkriptionsmodelle
- transcribe-1: bis 8 h je Anfrage, mit Sprechertrennung bis 15 min (https://aistudio.google.com/docs/models/gemini-transcribe-1).
- transcribe-live-1: bis 10 min je Sitzung (https://aistudio.google.com/docs/models/gemini-transcribe-live-1).
- 3.5-transcribe: bis 1 h, mit Sprechertrennung oder Wortzeitstempeln bis 30 min (https://aistudio.google.com/docs/models/gemini-3.5-transcribe).
- 3.5-transcribe und -live gelten als Vorgänger, ein Abschaltdatum ist nicht angekündigt (D). Die neuen Modelle erschienen am 10.12.2026 (C).

## 4. Datennutzung

- Free Tier: Inhalte werden laut Preisseite zur Produktverbesserung genutzt, Paid nicht (P).
- Unbezahlte Dienste: Google darf Eingaben und Antworten zur Verbesserung und Entwicklung nutzen; menschliche Prüfer können sie lesen, vorher von Konto, Schlüssel und Projekt getrennt. Google rät davon ab, vertrauliche oder persönliche Daten einzugeben (T).
- EWR, Schweiz, Vereinigtes Königreich: Dort gelten die Datenregeln der bezahlten Dienste auch für die kostenlose Nutzung (AI Studio und Gratis-Kontingent). Also keine Nutzung zur Produktverbesserung (T).
- Auch bei bezahlten Diensten werden Eingaben und Antworten befristet protokolliert (Missbrauchserkennung, gesetzliche Pflichten) (T).
- Getrennt davon: Wer API-Anwendungen Nutzern im EWR, in der Schweiz oder im UK bereitstellt, darf dafür nur bezahlte Dienste verwenden. Wortlaut: "use only Paid Services when making API Clients available to users" (T). Ob rein private Eigennutzung darunter fällt, sagt die Seite nicht ausdrücklich; keine Rechtsberatung.
- Die Verfügbarkeit des Free Tier im EWR bejaht die Abrechnungsseite (B).

## 5. Hängt Free/Paid am Projekt?

- Ja. Ein Projekt wird bezahlt, indem man ein Abrechnungskonto verknüpft; Trennen der Verknüpfung führt zurück ins Free Tier (B).
- API-Schlüssel haben keine eigene Abrechnung, sie erben Stufe und Grenzen ihres Projekts (B).
- Die Stufe (Tier 1 bis 3) und die Ausgabendeckel werden je Abrechnungskonto bestimmt und an alle verknüpften Projekte vererbt (B, R).
- Manche Projekte brauchen vor der Gratisnutzung eine Verifizierung (B, R).
- Befund im Konto (AIS): Es gibt zwei Projekte. "Google AI Studio" steht auf Preisstufe 2 (kostenpflichtig), "Default Gemini Project" auf Kostenlose Stufe. Welcher Schlüssel in welcher App steckt, habe ich nicht geprüft. Ein Schlüssel aus dem ersten Projekt wird abgerechnet.

## 6. Forenhinweis zu 3.5-transcribe im Bezahltarif (F)

Nutzer meldeten ab 16.09.2026: Dashboard zeigt 10.000 Anfragen/Tag, die API bricht bei 100 ab (Tier 2 und Tier 1). Antwort am 12.10.2026: sollte behoben sein. Am 02.12.2026 meldet ein Tier-1-Nutzer weiterhin 100/Tag. Nicht selbst nachgestellt.

## 7. Nicht belegt

- Kein Test mit echten API-Aufrufen; alle Grenzen sind Anzeige- oder Doku-Werte.
- Offizielle Doku-Zahlen zum Free Tier für 3.5-transcribe, 3.5-transcribe-live, 3.8-flash, 3.5-flash-lite, helium, hydrogen: keine gefunden, nur Dashboard.
- Ausdrückliche Angabe, dass der einheitliche Eingabepreis der Gemini-4-Modelle und von 3.8-flash für Audio gilt.
- Echte Ausgabe-Tokens (inkl. Denk-Tokens) der allgemeinen Modelle beim Transkribieren.
- Erkennungsqualität: nicht Teil dieser Recherche.

## BEST-PRACTICES-KANDIDATEN

1. Für Dateitranskription `gemini-transcribe-1` statt `gemini-3.5-transcribe` verwenden: billiger (0,19 statt 0,31 USD/h) und im Free Tier 30/300 statt 3/25 (P, R, AIS).
2. Free-Tier-Grenzen im Dashboard je Projekt prüfen (Auswahl "Vergleichen: Kostenlose Stufe" bzw. Gratisprojekt wählen), nicht aus Blogs übernehmen (R, AIS).
3. Vor Kostenannahmen die Stufe des Projekts prüfen, dem der Schlüssel gehört (B).

## BUG-KANDIDATEN

1. Modell-ID `gemini-4-helium` existiert laut Doku nicht; richtig ist `gemini-helium` (M). Den Fehlercode bei falscher ID habe ich nicht getestet.
2. `gemini-4-argon` wird bei Bestandsprojekten still auf Carbon umgeleitet und zu Carbon-Preisen berechnet (M).
3. 3.5-transcribe (bezahlt): durchgesetzte Tagesgrenze 100 trotz angezeigter 10.000 (Forenmeldung, F).
4. Unbestätigt: Free-Tier-TPM kann lange Audiodateien lange vor der Modell-Dauergrenze blockieren.
