# UpdateZentrale: drei stille Fehler, gefunden beim Optimierer-Lauf vom 27.12.2026

> Behoben: Hook `e9d143870`, Stempel-Angleich 1.3.184, Netzabfrage 1.3.186. Mac: Hook gilt dort mit, die anderen beiden dort prüfen.

## 1. Reparierter Git-Hook wirkte nicht: zwei Kopien, die falsche war aktiv
- **Symptom:** Jeder Push der Update-Werkzeuge ins Buch (ein `commit-tree`-Commit, nicht HEAD) stashte und rebasete weiter den gemeinsamen
  Arbeitsbaum, obwohl der Hook seit `3e7854098` repariert war. Folge: Konfliktmarker und verwaiste Stashes.
- **Ursache:** `core.hooksPath` zeigt auf `.githooks/`, repariert wurde `.git/hooks/pre-push` bzw. dessen Vorlage.
- **Regel:** Vor einer Hook-Reparatur `git config core.hooksPath` lesen. Nur eine Quelle; jede weitere Stelle ruft sie auf (`exec sh …`).

## 2. `  modified:` nie gefunden: die Hilfsfunktion trimmt die Ausgabe
- **Symptom:** Kollidierte nur die Zeitstempel-Zeile einer Gedächtnisnotiz, blieb das Vorspulen blockiert, obwohl genau dafür ein Angleich
  existierte. Der Test dazu war seit dem 24.12. rot und galt als „bekannt“.
- **Ursache:** Die Befehlsausgabe wird am Rand getrimmt, die eingerückte erste Zeile verlor ihre Einrückung, der Vergleich scheiterte.
- **Regel:** Zeilen mit Einrückung über `git grep -n` holen (die Zeilennummer steht vorn). Ein roter Test ist ein Befund, nie „bekannt“.

## 3. Der Gewinner eines Verbindungs-Wettlaufs wurde im `finally` geschlossen
- **Symptom:** Jede Versionsabfrage scheiterte mit „The SSL connection could not be established“ oder „Cannot access a disposed object“
  (1.3.182 bis 1.3.185, nie installiert). `curl` zur selben Adresse ging.
- **Ursache:** Der schnelle Weg gab `laufend[0].Result` zurück, ohne die Aufgabe aus der Liste zu nehmen; das `finally` entsorgt alles, was
  noch in der Liste steht. Die Tests prüften nur, wer gewinnt, nicht, ob die Verbindung danach noch offen ist.
- **Regel:** In Wettläufen mit `IDisposable` prüft ein Test auch, dass der Gewinner offen bleibt, und einer geht den ganzen Weg durch den
  echten Client (lokaler `TcpListener`). Nach jeder Änderung am Netzweg eine Live-Prüfung einiger Karten.
