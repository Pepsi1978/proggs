"""
Sehr gründliches Code-Review mit wirksamem Effort Max (Franks Vorgabe vom 01.12.2026, Auftrag SAX7L).

Wählt Frank nach einem Programmierauftrag in Jarvis (Handy oder Tablet, beide über denselben Relay-Weg /pc/antwort) bei der
Review-Frage „Ja, sehr ausführlich (bis 100 Befunde)“, ersetzt jarvis_hook.antwort_aus_jarvis die Antwort durch
review_max_antwort(): Die Sitzung startet dann genau dieses Skript. Es ruft Claude Code als eigenes Review-CLI auf, mit
--effort max als Prozessargument (gilt für den ganzen Lauf, nicht bloß als Wunsch im Prompt) und
/code-review max --max-findings 100 samt allen Vorgaben. Kennt das CLI Max nicht, bricht es mit klarer Meldung ab,
statt still eine niedrigere Stufe zu nehmen.

Aufruf: python jarvis_review_max.py --von <Commit vor dem ersten Commit des Auftrags> [--bis HEAD]
Letzte Zeile: REVIEW_MAX_STATUS=fertig | nicht_unterstuetzt | fehler, davor der Bericht.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

EFFORT = "max"
MAX_BEFUNDE = 100
MODELL = os.environ.get("JARVIS_REVIEW_MODELL", "claude-opus-5-5[1m]")
SKRIPT = Path(__file__).resolve()


def ist_sehr_ausfuehrlich(antwort: str) -> bool:
    """Franks Auswahl „Ja, sehr ausführlich (bis 100 Befunde)“ oder dasselbe frei gesprochen; nie Nein oder Standard."""
    a = str(antwort or "").strip()
    # Von Jarvis selbst entschieden (Frank hat nicht gewählt) zählt nicht als Franks Auswahl.
    if not a or re.match(r"(?i)^(?:nein|no)\b", a) or re.search(r"(?i)standard|von jarvis|keine antwort", a):
        return False
    return bool(re.search(r"(?i)ausf(?:ü|ue)hrlich|gr(?:ü|ue)ndlich|\b100\b|hundert|\bmax\b", a))


def review_max_antwort(antwort: str) -> str:
    """Die Antwort an die Sitzung: knapp, die vollständigen Vorgaben stecken im Skript und gehen von dort an das CLI."""
    befehl = f'"{sys.executable}" -X utf8 "{SKRIPT}" --von <SHA>'
    return (f"{antwort} → VERBINDLICH (ersetzt für dieses Review die Profilregel „nur die in dieser Sitzung geänderten Stellen“): "
            f"Starte das Review NICHT selbst mit /code-review, sondern im Hintergrund genau mit: {befehl} "
            "(<SHA> = der Commit direkt vor dem ersten Commit dieses Programmierauftrags, so dass alle Commits des Auftrags geprüft "
            "werden). Das Skript startet Claude Code mit --effort max und /code-review max --max-findings 100 samt allen Vorgaben. "
            "Lauf jede Minute mit minute.py prüfen. Endet es mit REVIEW_MAX_STATUS=fertig: die Befunde aus dem Bericht beheben und "
            "den Pflicht-Abschluss wiederholen. Bei REVIEW_MAX_STATUS=nicht_unterstuetzt oder =fehler: Frank das mit dem Grund "
            "klar melden (programmier_fortschritt) und KEIN Review mit niedrigerer Stufe als Ersatz starten.")


def schwerpunkt(von: str, bis: str, commits: list[str]) -> str:
    """Alle Vorgaben aus Franks Auftrag, als Argument von /code-review (bis zum tatsächlichen CLI-Aufruf übergeben)."""
    letzter = commits[0] if commits else bis
    liste = ", ".join(commits[:40]) + (" …" if len(commits) > 40 else "")
    return (f"Prüfbereich: der gesamte Commit-Bereich {von}..{bis} dieses Programmierauftrags ({len(commits)} Commits: {liste}), "
            f"Schwerpunkt auf dem letzten Commit {letzter}. "
            "Prüftiefe: sehr gründliches, ausführliches Code-Review mit Effort Max. Vollständiges normales Code-Review aller "
            "Fehlerarten (Code- und Korrektheitsfehler, Abstürze, Nebenläufigkeit, Sicherheit, Datenverlust, Ressourcen, falsche "
            "API-Nutzung, Verstöße gegen CLAUDE.md und AGENTS.md) und ZUSÄTZLICH ausdrücklich Logikfehler: fachliche Logik, "
            "Zustandsübergänge, Randfälle und Fehlerpfade. "
            "Über den reinen Diff hinaus: bestehenden Code und frühere Commits einbeziehen, soweit sie für das Verhalten der "
            "betroffenen Bereiche, ihre Abhängigkeiten oder mögliche Regressionen relevant sind. "
            f"Obergrenze: insgesamt höchstens {MAX_BEFUNDE} Befunde; die {MAX_BEFUNDE} sind eine Höchstgrenze, kein Soll. Nur "
            "konkrete, nachvollziehbare Befunde, nach Schweregrad priorisiert, ohne Dopplungen. "
            "Pro Befund: Fundstelle (Datei:Zeile), konkrete Auswirkung und nachvollziehbare Begründung. Nichts am Code ändern.")


def effort_max_unterstuetzt(claude: str) -> tuple[bool, str]:
    """Liest die Effort-Stufen aus der Hilfe des installierten CLI, nie aus dem Gedächtnis."""
    try:
        hilfe = subprocess.run([claude, "--help"], capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=30).stdout
    except Exception as fehler:
        return False, f"Hilfe von Claude Code nicht lesbar: {type(fehler).__name__}"
    m = re.search(r"--effort\s+<level>[\s\S]{0,300}?\(([^)]*)\)", hilfe)
    if not m:
        return False, "Claude Code kennt die Option --effort nicht"
    stufen = [s.strip() for s in m.group(1).split(",")]
    return (EFFORT in stufen), f"Claude Code kennt nur die Effort-Stufen {', '.join(stufen)}, nicht {EFFORT}"


def aufruf(claude: str, text: str) -> list[str]:
    return [claude, "-p", "--effort", EFFORT, "--model", MODELL, "--dangerously-skip-permissions", "--output-format", "text",
            f"/code-review {EFFORT} --max-findings {MAX_BEFUNDE} {text}"]


def umgebung() -> dict:
    """Der Review-Lauf ist keine eigene Jarvis-Sitzung: ohne Auftragsnummer und als SDK-Lauf, damit der Jarvis-Hook weder an
    Jarvis meldet noch eine eigene Review-Frage stellt (lokal() endet bei CLAUDE_CODE_ENTRYPOINT != cli)."""
    env = {k: v for k, v in os.environ.items() if k not in ("JARVIS_AUFTRAG_ID", "JARVIS_CLI", "JARVIS_ELTERN_PID", "CLAUDE_PID")}
    env["CLAUDE_CODE_ENTRYPOINT"] = "sdk-cli"
    return env


def main(argv=None) -> int:
    p = argparse.ArgumentParser()
    p.add_argument("--von", required=True)
    p.add_argument("--bis", default="HEAD")
    a = p.parse_args(argv)
    repo = Path(subprocess.run(["git", "rev-parse", "--show-toplevel"], capture_output=True, text=True).stdout.strip() or ".")
    log = subprocess.run(["git", "-C", str(repo), "log", "--format=%h", f"{a.von}..{a.bis}"], capture_output=True, text=True)
    commits = log.stdout.split()
    if log.returncode != 0 or not commits:
        print(f"Kein Commit im Bereich {a.von}..{a.bis}: {log.stderr.strip()[:200]}")
        print("REVIEW_MAX_STATUS=fehler")
        return 1
    claude = shutil.which("claude")
    if not claude:
        print("Claude Code (Review-CLI) ist auf diesem Rechner nicht installiert.")
        print("REVIEW_MAX_STATUS=fehler")
        return 1
    ok, grund = effort_max_unterstuetzt(claude)
    if not ok:
        print(f"Effort Max nicht verfügbar: {grund}. Kein Review mit niedrigerer Stufe gestartet.")
        print("REVIEW_MAX_STATUS=nicht_unterstuetzt")
        return 2
    befehl = aufruf(claude, schwerpunkt(a.von, a.bis, commits))
    # Der Nachweis: genau diese Argumente gehen an das CLI.
    print("REVIEW_MAX_AUFRUF=" + " ".join(befehl[:-1]) + " " + repr(befehl[-1]), flush=True)
    ergebnis = subprocess.run(befehl, cwd=str(repo), env=umgebung(), text=True, encoding="utf-8", errors="replace")
    print("REVIEW_MAX_STATUS=" + ("fertig" if ergebnis.returncode == 0 else f"fehler (Exit {ergebnis.returncode})"), flush=True)
    return ergebnis.returncode


if __name__ == "__main__":
    sys.exit(main())
