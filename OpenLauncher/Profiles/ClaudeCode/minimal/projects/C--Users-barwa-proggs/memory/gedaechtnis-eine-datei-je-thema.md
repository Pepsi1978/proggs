---
name: gedaechtnis-eine-datei-je-thema
description: "Doppelte Gedächtnisdateien zum selben Thema: immer nur eine behalten, die neueste, und die vollständig machen"
metadata:
  node_type: memory
  type: feedback
  modified: 2026-12-12T13:40:30.000Z
---

Gibt es zu einem Thema mehrere Gedächtnisdateien, bleibt immer nur eine: die neueste. Sie bekommt den vollständigen Inhalt
aller anderen (nichts weglassen, Widersprüche zugunsten des neueren Stands auflösen), die übrigen werden gelöscht und alle
Verweise (`[[name]]`, Zeile in `MEMORY.md`) auf die verbleibende umgestellt.

**Why:** Frank am 12.12.2026, als drei OpenLauncher-Dateien dasselbe regelten: „Immer nur eine, die letzte, die soll immer
vollständig sein.“

**How to apply:** Beim Anlegen erst nach einer vorhandenen Datei zum Thema suchen und diese ergänzen. Findet sich trotzdem eine
Dublette, nach `modified` die neueste bestimmen und so zusammenführen. Beispiel: [[openlauncher-update-dialog-immer]].
