---
name: jarvis-rueckfrage-nie-stehen-bleiben
description: "Rückfragen von Jarvis-Aufträgen stehen sofort am PC UND in Jarvis, beide 5 Minuten; am Rechner gestartete Sitzungen fragen nur am Rechner (24.12.2026); danach entscheidet die Sitzung selbst – nie offener Dialog"
metadata:
  node_type: memory
  type: feedback
  originSessionId: db1f27e1-357c-4d86-8086-88c4c181fd05
  modified: 2026-11-07T13:41:46.014Z
---

**Seit 24.12.2026 nur noch für Aufträge, die Jarvis (Handy) gestartet hat.** Rückfragen direkt am Rechner gestarteter Sitzungen bleiben am Rechner und gehen nie an Jarvis; unter Windows und in tmux weiter mit Frist von 5 Minuten, in Terminal.app ohne Frist.

Franks Vorgabe 07.11.2026 (ersetzt 23.10.2026): Jede Rückfrage, auch „Zusätzliches Code-Review?“, erscheint sofort im Dialog am Rechner und sofort in Jarvis am Handy; beide 5 Minuten beantwortbar, erste Antwort gewinnt (Antwort am PC schließt sie in Jarvis, Antwort in Jarvis wird in die Sitzung getippt). Ohne Antwort entscheidet die KI nach 5 Minuten selbst, was sinnvoll ist (auch beim Review, nicht mehr pauschal Nein), und arbeitet weiter.

**Why:** Früher wartete der Hook `jarvis_hook.py frage` selbst, Claude Code öffnet den Dialog erst danach. Eine Maus-/Tastaturberührung am PC (`am_rechner`, Schonfrist 15 s) schloss die Frage in Jarvis nach 41 s, während Frank am Handy noch überlegte (07.11.2026, Sitzung 8Y64L).

**How to apply:**
- Windows: Hook antwortet sofort mit `ask` + Frist im Fragetext und startet den abgekoppelten `frage-warter`; der tippt per WriteConsoleInputW ESC + Antwort + Enter. Diagnose: `%LOCALAPPDATA%\JarvisPcBruecke\hook.log` (`Frage-Warter …`).
- macOS: dasselbe in tmux (OpenLauncherMac „Terminal: tmux“). In Terminal.app ohne tmux, auf dem Server und in OpenCode wartet der Hook selbst; die Frage steht dann 5 min nur in Jarvis, danach entscheidet die Sitzung.
- Der Ablauf darf nie in einem offenen Dialog enden.
- Almanach: `bugs/claude-tooling/claude-hooks.md` §16.9. Verwandt: [[gestartetes-programm-erbt-agenten-pipe]].
