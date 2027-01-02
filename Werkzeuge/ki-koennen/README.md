# KI-Können: Was kann welches Modell, und wo ist es schwach?

Projektübergreifende Datenbank mit geprüften Erfahrungen. Jeder Harness und jedes Projekt darf sie lesen und ergänzen.

| Datei | Inhalt |
|---|---|
| `UEBERSICHT.md` | für Menschen: wer eignet sich wofür, Stärken, Schwächen, wie man fragt |
| `koennen.json` | dieselben Daten für Programme |
| `ki_koennen.py` | lesen, auswählen, melden (Aufrufe stehen im Kopf der Datei) |
| `groesse.py` | lernt je Modell und Aufgabenart, wie groß ein Auftrag sein darf |
| `aufnahme/` | Prüfplan und Ablauf für neue Modelle |

**Für einen neuen Harness:**
```python
import sys; sys.path.insert(0, '<proggs>/Werkzeuge/ki-koennen'); import ki_koennen as k
k.waehle('codepruefung', 3, kostenlos=True)      # beste zuerst: quote, geprueft, beleg, geeignet
k.melde('gemini-neon', 'planung', 4, True, 'mein-projekt')      # ein geprüftes Ergebnis
```

**Regeln**
1. Nur geprüfte Ergebnisse eintragen. Eine ordentlich formulierte Antwort ist noch kein gutes Ergebnis.
2. Übung und echte Arbeit immer trennen (`uebung=True`). Am 02.01.2027 fand ein kleines Modell in Übungen 100 % der eingebauten Fehler, in echtem Code waren nur 18 % seiner Meldungen richtig. Ein Teil davon lag an unvollständigen Unterlagen, siehe Regel 6.
3. Ab 75 % guter Ergebnisse gilt ein Modell als geeignet, belegt ab 20 geprüften Ergebnissen.
4. Ein Projekt übergibt mit `setze()` seinen Gesamtstand, dadurch wird nichts doppelt gezählt.
5. Nur neutrale Angaben: keine Auftragstexte, Pfade, Namen, Schlüssel. Das Programm lehnt sie ab.
6. Nur werten, wenn das Modell alles hatte, was es brauchte. Fehlten Unterlagen, `vorbehalt` setzen und wiederholen.
7. Erscheint eine neue Modellversion, bekommt sie eine eigene Kennung und fängt bei null an.
