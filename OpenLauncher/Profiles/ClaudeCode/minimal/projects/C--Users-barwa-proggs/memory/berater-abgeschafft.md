---
name: berater-abgeschafft
description: Frank will keinen Berater (Advisor) mehr, nirgends; nur normales Modell und Code-Reviews
metadata:
  type: feedback
---

Frank, 22.12.2026: Den Berater (Werkzeug `advisor`, Einstellung `advisorModel`) überall entfernen, „auch in Zukunft nicht mehr“. Er macht „alles nur noch über das normale Modell und Code-Reviews“.

**Why:** Anthropic schaltet den Advisor im Abo am 05.01.2027 ab (code.claude.com/docs/en/advisor); am 22.12.2026 liefen zwei Aufrufe je 6 Minuten ins Zeitlimit.

**How to apply:** `advisorModel` nie wieder eintragen, auch nicht beim Angleichen der Profile oder bei neuen Modellen, und `CLAUDE_CODE_ENABLE_DEPRECATED_ADVISOR` nicht setzen. In Aufträge, Skills und Prompts keinen Berater-Schritt schreiben und keinen Fable-Agenten als Ersatz starten. Taucht noch irgendwo einer auf: entfernen.
