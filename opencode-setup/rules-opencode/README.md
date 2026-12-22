# rules-opencode — verkleinerte Regeln fuer OpenCode

Dieser Ordner ist die **einzige Quelle** der Arbeitsregeln fuer OpenCode: `AGENTS-global.md` laesst sie zu Session-Beginn direkt
von hier lesen. Bis zum 22.12.2026 lagen sie zusaetzlich im zweiten Gehirn (Cortex, Kategorie `Programmierung/Rules`); dort steht
seitdem kein Programmierwissen mehr, und der Skill `cortex-update` ist geloescht. **Claude Code nutzt weiterhin die VOLLEN
Regeln aus `~/.claude/rules/`** (diese hier ersetzen die nicht). Ausnahme: `anti-halluzination.md` ist eine OpenCode-spezifische
Regel ohne Original dort — ihre Vollfassung/Belege liegen in `best-practices/agents/anti-halluzination-regeln.md`.

## BEWUSST AUSGESCHLOSSEN — NICHT wieder anlegen (Frank 2026-07-07)
`commit-before-build.md` und `git-workflow.md` gehoeren **absichtlich NICHT** in diesen Ordner.
Grund: ChatGPT 5.5 im High-Modus hat sehr gute
eigene Regeln und erkennt Grenzfaelle selbst — diese beiden Regeln haben das OpenCode-System nur
durcheinandergebracht. Sie wurden hier entfernt. **Diese zwei Dateien NIEMALS wieder in
`rules-opencode/` erzeugen**. Claude Code
selbst nutzt die Vollregeln in `~/.claude/rules/` weiterhin — betroffen ist NUR die OpenCode-Weitergabe.

> Hinweis: `commit-push-jede-aufgabe-vor-build.md` ist eine OpenCode-spezifische Regel (kein
> `~/.claude/rules/`-Original). Sie schaerft `commit-before-build.md` fuer OpenCode: gilt fuer JEDES
> Modell und verlangt Commit+Push nach JEDER einzelnen Aufgabe (auch bei Multi-Task-Prompts).

## Grundsatz der Verkleinerung
Verkleinert heisst: alle Handlungsregeln, MUSS-/NIEMALS-Punkte und konkreten Befehle/Formate
bleiben erhalten — nur Vorfall-Anekdoten, Quellenangaben (arXiv etc.), "Zusammenspiel mit anderen
Regeln"-Tabellen, ausfuehrliche Code-Beispiele und Wiederholungen sind entfernt. Reicht eine Regel
im Einzelfall inhaltlich nicht aus, gilt die Vollfassung in `~/.claude/rules/<gleicher-dateiname>`.
