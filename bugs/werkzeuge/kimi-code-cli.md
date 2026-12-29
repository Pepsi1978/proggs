# Kimi Code CLI (`@moonshot-ai/kimi-code`) – Bekannte Fallen und Workarounds

Stand: 29.12.2026. Anker: `@moonshot-ai/kimi-code` 2.11.1 (Node.js ≥ 24.15.0, Windows 11, Git Bash), Modell `kimi-code/k3.2-flash`.  
Quellen: lokale Prüfung (`kimi --help`, `dist/main.mjs`), echte Praxisläufe und 5 blinde Proben vom 29.12.2026 [E], sowie Hersteller-/Community-Befunde [R].

## 1. `-p` zusammen mit `--auto`, `--yolo` oder `--plan` bricht sofort ab [E]
- **Symptom:** `kimi -p ... --auto` endet sofort mit Exit-Code `1` und `error: Cannot combine --prompt with --auto.` (ebenso für `--yolo` und `--plan`).
- **Ursache:** Im nicht-interaktiven Prompt-Modus (`-p`) setzt `runV2Print` intern automatisch `permission.setMode("auto")`; `validateOptions()` verbietet die Kombination ausdrücklich (`dist/main.mjs`).
- **Workaround:** Im nicht-interaktiven Aufruf **nur** `-p --file <datei>` (oder `-p --stdin`) verwenden, niemals `--auto`/`--yolo`/`--plan` anhängen.

## 2. „Model … is not configured in config.toml“ bedeutet: nicht angemeldet [E]
- **Symptom:** `kimi -m kimi-code/k3.2-flash -p ...` scheitert mit `Model "kimi-code/k3.2-flash" is not configured in config.toml.` (oder `No model configured. Run kimi and use /login`).
- **Ursache:** Fehlen aktive OAuth-Anmeldedaten bzw. ist das verwaltete Kimi-Code-Konto noch nicht eingeloggt, steht der `kimi-code/*`-Modellalias nicht in `config.toml`. Die Meldung klingt wie ein Tippfehler im Modellnamen, ist aber fast immer eine fehlende/abgelaufene Anmeldung.
- **Workaround:** Im Wrapper und Kontingentwächter diese Meldung gezielt als **`nicht angemeldet`** erkennen, sofort Alarm auslösen, die Schlange pausieren (nicht 6× sinnlos wiederholen) und den Besitzer `kimi login` ausführen lassen.

## 3. `--agent-file` darf nicht zusammen mit `-S` / `-c` übergeben werden [E]
- **Symptom:** Beim Fortsetzen einer Sitzung mit `kimi -S <id> --agent-file <datei>` bricht die CLI mit `OptionConflictError` ab (`Cannot combine --agent/--agent-file with --session/--continue`).
- **Ursache:** Das Agent-Profil wird beim Anlegen der Sitzung gebunden und bei `-S` automatisch wiederhergestellt (`dist/main.mjs`).
- **Workaround:** `--agent-file` nur bei **neuer** Sitzung (ohne `-S`) mitgeben; zum dauerhaften, sitzungsübergreifenden Sperren von Schreib- und Shell-Werkzeugen zusätzlich **bei jedem Aufruf** `KIMI_CODE_TOOLS_DISABLED=Bash,Write,Edit,TowerExec,Agent,AgentSwarm,CronCreate,CronDelete,CreateGoal,UpdateGoal,SetGoalBudget` setzen.

## 4. `Read`/`Glob`/`Grep` lesen standardmäßig auch außerhalb von `cwd` [E]
- **Symptom:** In einer blinden Fehlersuche-Probe (29.12.2026) las Kimi trotz eigenem Themenordner Dateien im übergeordneten Projekt und fand dort die fertige Lösung.
- **Ursache:** In `dist/main.mjs` gilt `DEFAULT_WORKSPACE_ACCESS_POLICY = { guardMode: "absolute-outside-allowed", checkSensitive: true }`. Die CLI sperrt absolute Lese-Pfade außerhalb von `cwd`/`--add-dir` nicht hart (nur sensitive Basenames wie `.env`, `credentials`, `id_rsa`).
- **Workaround:** Kein pauschales `--add-dir` auf das ganze Projekt; mit `--output-format stream-json` starten und nach jedem Lauf alle `tool_calls`-Dateipfade automatisch gegen die explizit erlaubten Ordner prüfen (`KIMI LESEN AUSSERHALB`), kombiniert mit einem SHA-256-Prüfsummenvergleich von `Source`/`Config`/`Werkzeug` vor und nach dem Lauf (`KIMI SCHREIBVERSTOSS`).

## 5. Denkstufe `max` verursacht 3,4× Verbosity; globaler `config.toml`-Edit stört parallele Sitzungen [R][E]
- **Symptom:** Auf Standard-`max` erzeugt `k3.2-flash` teils 277K–297K Output-Token je Aufgabe (3,4× ggü. `k3.1-pro`) und zehrt das 5-Stunden-Fenster unnötig auf. Zudem hat `kimi` keinen `--effort`-CLI-Schalter; ein Editieren von `~/.kimi-code/config.toml` beeinträchtigt parallele Sitzungen.
- **Workaround:** Denkstufe immer **pro Prozess** über `KIMI_MODEL_THINKING_EFFORT=high` (erlaubt: `low`, `high`, `max`) übergeben — schreibt nie in `config.toml`.

## 6. Kein nicht-interaktiver `kimi usage`-Befehl & Trainingsklausel im Privat-Abo [E][R]
- **Symptom:** `kimi usage` existiert nicht; `kimi -p "/usage"` schickt `/usage` als Prompt ans Modell statt das Kontingent auszulesen. Zudem erlaubt die Standard-Privat-Abo-Richtlinie Modelltraining auf Eingaben (ohne einfachen UI-Schalter).
- **Workaround:** Kontingent im Wächter standardmäßig über Regelprüfungs-Einträge (`kontingent_kimi.csv`, 5h + Monat mit echten Rücksetzzeiten) führen; den undokumentierten CLI-Endpunkt `GET https://api.kimi.ai/coding/v1/usages` erst nach ausdrücklicher Freigabe durch die Leitung einschalten. Keine MetaHuman-/Personenbilder und keine Zugangsdaten an Kimi senden.

## 7. Fehlalarme mit hoher Scheinsicherheit bei Bildkritik [E]
- **Symptom:** In der blinden Bildkritik-Probe (29.12.2026) meldete Kimi neben 4 echten Mängeln 2 klare Fehlalarme, einen davon mit „98 % Sicherheit“. In einer zweiten Probe (Triebwerk einer Dampflok) waren drei „schwere“ Funde mit 90 bis 95 % falsch.
- **Workaround:** `bildkritik` bleibt für Kimi gesperrt (Neon bleibt Erstwahl); Kimi nur für bestandene Aufgabenarten (`codepruefung`, `datenrechnung`, `recherche`) freigeben, jedes Ergebnis als `ungeprüft` führen und nach 2 nicht bestandenen Abnahmen je Art automatisch sperren.

## 8. Anmeldung ohne offenes Fenster: Gerätecode [E]
- **Lage:** `region.json` steht auf `"authState":"logged-out"`, `kimi provider list` meldet „No providers configured“, `kimi doctor` meldet trotzdem nur „OK“.
- **Weg:** `kimi login --region global` (kimi.ai) oder `mainland-cn` (kimi.com) im Hintergrund starten, Ausgabe in eine Datei. Sie nennt Adresse und Code (30 Minuten gültig); der Kontoinhaber bestätigt selbst im Browser, auch am Handy. Danach stehen die Modelle in `config.toml`; offene Kimi-Fenster neu starten.
