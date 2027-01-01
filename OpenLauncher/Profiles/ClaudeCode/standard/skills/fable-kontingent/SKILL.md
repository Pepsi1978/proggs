---
name: fable-kontingent
description: >
  Vollständiger Ablauf, um ein teures Spitzenmodell (Claude Fable oder ein späteres Modell mit eigenem Anteil am Wochenlimit) bis
  genau 100 % seines Limits zu nutzen und dann kostenlos zurücksetzen zu lassen: Regeln, Kontingentrechnung, Auswahl und Form der
  Aufträge, Überwachung, Meldung bei 100 %, Fortsetzen danach. IMMER nutzen bei „Wir nutzen jetzt Fable“, „ich kann das Kontingent
  wieder kostenlos zurücksetzen“, „Fable zurücksetzen“, „Fable-Kontingent“, „ich habe das Kontingent zurückgesetzt“, in jedem Projekt
  (Spiele, Apps, Werkzeuge). NICHT für die gewöhnliche Frage, wie viel Kontingent noch da ist.
---

# Spitzenmodell bis 100 % nutzen, dann kostenlos zurücksetzen

Erprobt am 31.12.2026 und 01.01.2027: 88 Aufträge in 25 Stunden, Gesamtverbrauch danach 33,0 statt 82,9 %. Zahlen und Lehren: [references/erfahrung.md](references/erfahrung.md).

**Warum das lohnt:** Das Zurücksetzen gibt genau den Anteil zurück, den das Modell am Wochenlimit verbraucht hat (höchstens 50 %). Alles, was es bis dahin leistet, ist also geschenkt. Ohne kostenloses Zurücksetzen ist es für normale Arbeit zu teuer.

Franks Satz „Wir nutzen jetzt Fable, weil ich das Kontingent wieder kostenlos zurücksetzen kann“ ist die Freigabe für den ganzen Ablauf bis 100 %. Zurücksetzen kann nur er selbst.

Das Rechenprogramm: `python -X utf8 <Skill-Ordner>/scripts/aktion.py` (unten `aktion.py`). Sein Merker liegt in `~/.claude/state/kontingent_aktion.json` und übersteht Neustart, neue Sitzung und Komprimierung. **Jede Sitzung, die hier einsteigt, ruft zuerst `aktion.py lage` auf** und macht beim passenden Schritt weiter.

## 1. Regeln nachlesen und Lage holen (5 Minuten)
1. Kurz prüfen, ob die Regeln noch gelten: Anthropic-Hilfeseiten 17506494, 15424964 und 17007452 (support.claude.com). Stand 01.01.2027: höchstens 50 % des Wochenlimits, kein Zusatz; zurück kommt genau der Modellanteil; der Zeitpunkt des wöchentlichen Zurücksetzens bleibt; einmalig und nicht umkehrbar; geht nur im Browser oder in der App unter Einstellungen, Nutzung.
2. Echten Stand lesen: Jarvis `kontingente_lesen` mit `anbieter=claude, frisch=true`. Es nennt Wochenlimit, Modellanteil, „mit der Zurücksetzung“ und die Rücksetzzeit. Ohne Jarvis: Frank um die drei Zahlen aus Einstellungen, Nutzung bitten.
3. Verfällt die kostenlose Zurücksetzung? Datum bei Frank erfragen, falls es nirgends steht.
4. `aktion.py start --ende <nächstes wöchentliches Zurücksetzen> [--modell fable] [--deckel 50]`. Ist schon etwas verbraucht, gleich `aktion.py eichen <echter Anteil am Wochenlimit>`.

## 2. Rechnen (macht `aktion.py stand`, hier zum Nachprüfen)
- **Modellanteil** M = Summe der gewichteten Token × Umrechnung. Gewicht: Eingabe 1, Zwischenspeicher schreiben 2 (bei 5 Minuten 1,25), lesen 0,1, Ausgabe 5. Umrechnung 0,1823 % je Million (Max-Plan, auf 0,1 genau bestätigt); bei anderem Abo, Preis oder Modell neu eichen.
- **Eigenes Limit** = M ÷ Deckel × 100. Beispiel: 48,65 ÷ 50 = 97,3 %. Achtung Verwechslung: 50 % des Wochenlimits SIND 100 % des eigenen Limits.
- **Gesamt nach dem Zurücksetzen** = Gesamt − M. Beispiel: 82,9 − 50,0 = 32,9 %.
- **Planung:** M zählt im Wochenplan nicht als verbraucht, denn es kommt zurück. Erlaubt ist bis zum Zurücksetzen (100 − Gesamt + M) ÷ Reststunden.
- **Gefahr:** Gesamt erreicht 100 %, bevor M den Deckel erreicht. Dann steht alles still. Die übrige Claude-Arbeit darf in dieser Woche also nicht mehr als 50 % brauchen; ab 80 % gesamt alle 20 Minuten nachrechnen.
- **Tempo:** Ein Helfer braucht rund 1,2 % des Wochenlimits je Stunde, ein Auftrag im Mittel 0,57 % und 27 Minuten. Nötige Helfer zugleich = (50 − M) ÷ 1,2 ÷ (Stunden bis zum Wunschzeitpunkt).

## 3. Aufträge auswählen, bevor es losgeht
Liste in zwei Stufen: Wichtiges zuerst, Füller für die letzten Prozente zuletzt. Nur Aufgaben, bei denen das Modell den Unterschied macht:
- Ursachen, an denen andere gescheitert sind, bis in den Quelltext der Engine oder Bibliothek
- Bildrate und Geschwindigkeit, schwierige Umbauten, Prüfung fremder Schlüsse
- Nie: Zählen, Listen, Suchen, Texte, Recherche, leichte Programme. Das können günstigere Modelle.
Am Schluss lieber zu viel als zu wenig vorbereitet haben: Franks Wunsch ist, dass es ohne Leerlauf auf 100 % geht, aber keine Beschäftigung ohne Nutzen.

## 4. Auftragsform
- Ein frischer Helfer je Auftrag (`model=fable`, Denkstufe **high, nie xhigh**), eigener Ordner, unter 500.000 Token, keine weiteren Helfer.
- Auftrag als Datei: Ziel in Zahlen, was schon feststeht, was verboten ist, Lieferform (Paket mit Trockenlauf, Einbau, Rückweg), Messvorschrift, Länge des Berichts.
- **Pflichtsatz:** „Dein Kontingent kann jederzeit enden, schreib laufend Zwischenstände in den Bericht.“ Helfer ändern nichts am Projekt, die Leitung baut ein und misst.
- Bis 90 % zwei bis vier Aufträge zugleich. Ab 95 % drei kürzere zugleich, damit der Rest schnell weg ist und wenig mitten in der Arbeit hängt.

## 5. Überwachen
| Eigenes Limit | Tun |
|---|---|
| unter 90 % | `aktion.py stand` alle 20 Minuten (wiederkehrender Zeitplan), Aufträge nachlegen |
| ab 90 % | Uhrzeit für 100 % nennen, letzte Aufträge bereitlegen |
| ab 96 % | alle paar Minuten den echten Wert lesen, neu eichen |
| 100 % oder „You've hit your Fable limit“ (429) | sofort melden, Schritt 6 |
Uhrzeiten nur aus dem Tempo rechnen, nie schätzen, und als Spanne nennen.

## 6. Bei genau 100 %
1. Sofort im Gespräch melden, mit „Einstellungen, Nutzung“ und dem Stand vorher und nachher. Zusätzlich aufs Handy: tagsüber über Jarvis, nach 22 Uhr still, ohne Wecker und ohne Vorlesen.
2. `aktion.py gemeldet`. Abgebrochene Helfer notieren (Kennung, Ordner, letzter Stand). Keine Ersatzaufträge starten.
3. Auf Franks „zurückgesetzt“ warten. Nie behaupten, es sei erledigt, bevor der Wert frisch abgelesen ist.

## 7. Nach dem Zurücksetzen
1. Echten Stand lesen: Modellanteil 0 %, Gesamt = vorher − 50. Dann `aktion.py eingeloest` und in der laufenden Arbeit alle Schalter umlegen, die Fable erlauben.
2. Abgebrochene Aufträge zu Ende bringen, falls Frank zustimmt: in derselben Sitzung mit `SendMessage` an dieselbe Kennung („mach dort weiter, wo du warst“), nach einem Neustart mit einem frischen Helfer aus den Zwischenständen.
3. **Danach kein einziger neuer Auftrag an dieses Modell,** bis Frank von einer neuen kostenlosen Zurücksetzung berichtet. Die schweren Aufgaben übernimmt das zweitstärkste Modell (zuletzt Opus 5.6, high).
4. Alle Kontingente gegen den Plan prüfen und Frank in einer kleinen Tabelle sagen, ob ihr im Plan liegt.
5. Neue Zahlen und Lehren in references/erfahrung.md ergänzen, committen, pushen; die Erinnerung „fable-zuruecksetzung-einloesen“ nachführen.

## Andere Modelle und Projekte
- Anderes Modell mit eigenem Anteil: `--modell <Wort aus der Modellkennung>` und `--deckel <Prozent>`; Umrechnung eichen, sobald 2 bis 3 % verbraucht sind.
- Das Programm zählt alle Projekte und Profile auf diesem Rechner. Arbeit auf anderen Rechnern oder in der Cloud fehlt darin: dann zählt nur der abgelesene Wert.
- Schalter im Projekt „Schwedischer See“ (Unreal): references/erfahrung.md, letzter Abschnitt.
