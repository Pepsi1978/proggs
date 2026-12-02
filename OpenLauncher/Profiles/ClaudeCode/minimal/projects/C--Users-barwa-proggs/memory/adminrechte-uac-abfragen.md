---
name: adminrechte-uac-abfragen
description: "Fehlen Adminrechte (Zugriff verweigert), UAC-Abfrage selbst starten und ankündigen, nie mit Umgehung/Sperre drumherum bauen"
metadata:
  node_type: memory
  type: feedback
  originSessionId: 9595b205-3ae2-4ba3-b6d3-874df15a130e
  modified: 2026-12-02T07:57:23.314Z
---

Meldet ein Befehl „Zugriff verweigert“, weil etwas mit Adminrechten angelegt wurde (z. B. Aufgaben der als Administrator laufenden UpdateZentrale), den Befehl selbst erhöht starten: `Start-Process pwsh -Verb RunAs -Wait -ArgumentList '-NoProfile','-Command',...` (Ausgabe in eine Datei umleiten, im Hintergrund laufen lassen) und Frank vorher sagen: „Gleich kommt ein UAC-Fenster, bitte auf Ja klicken.“

**Why:** Frank am 02.12.2026: Eine Sperre im Skript, die das nicht löschbare Altobjekt nur ins Leere laufen lässt, ist „nicht die Lösung“. Er bestätigt die UAC-Abfrage lieber selbst.

**How to apply:** Erst die richtige Lösung mit UAC, Workarounds höchstens zusätzlich und ausdrücklich als solche benannt. Siehe [[installation-immer-im-vordergrund]].
