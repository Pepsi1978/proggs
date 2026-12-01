"""
Sehr gründliches Code-Review mit wirksamem Effort Max (Franks Vorgabe vom 01.12.2026, Auftrag SAX7L).

Wählt Frank nach einem Programmierauftrag in Jarvis (Handy oder Tablet, beide über denselben Relay-Weg /pc/antwort) bei der
Review-Frage „Ja, sehr ausführlich (bis 100 Befunde)“, ersetzt jarvis_hook.antwort_aus_jarvis die Antwort durch
review_max_antwort(): Die Sitzung startet dann genau dieses Skript. Es ruft Claude Code als eigenes Review-CLI auf, mit
--effort max als Prozessargument (gilt für den ganzen Lauf, nicht bloß als Wunsch im Prompt) und
/code-review max --max-findings 100 samt allen Vorgaben. Kennt das CLI Max nicht, bricht es mit klarer Meldung ab,
statt still eine niedrigere Stufe zu nehmen.

Aufruf: python jarvis_review_max.py --commits <alle Commits des Auftrags, kommagetrennt> [--zusatz "<Franks Freitext>"]
Letzte Zeile: REVIEW_MAX_STATUS=fertig | nicht_unterstuetzt | fehler, davor der Bericht.
"""
import argparse
import json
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
    """Die Antwort an die Sitzung: knapp, die vollständigen Vorgaben stecken im Skript und gehen von dort an das CLI.
    Weicht Franks Antwort vom Optionstext ab (Freitext, etwa ein Schwerpunkt), geht sie als --zusatz mit."""
    zusatz = "" if re.fullmatch(r"(?i)ja,?\s*sehr ausführlich(?:\s*\(bis 100 befunde\))?", antwort.strip()) else \
        ' --zusatz "' + antwort.replace('"', "'").replace("\n", " ")[:500] + '"'
    befehl = f'"{sys.executable}" -X utf8 "{SKRIPT}" --commits <SHAS>{zusatz}'
    return (f"{antwort} → VERBINDLICH (ersetzt für dieses Review die Profilregel „nur die in dieser Sitzung geänderten Stellen“): "
            f"Starte das Review NICHT selbst mit /code-review, sondern im Hintergrund genau mit: {befehl} "
            "(<SHAS> = alle Commit-Hashes dieses Programmierauftrags, kommagetrennt; nur die eigenen, nie fremde Commits "
            "paralleler Sitzungen dazwischen). Das Skript startet Claude Code mit Effort Max (Hauptlauf und Subagenten) und /code-review max --max-findings 100 "
            "samt allen Vorgaben. Lauf jede Minute mit minute.py prüfen. Endet es mit REVIEW_MAX_STATUS=fertig: die Befunde aus dem "
            "Bericht beheben und den Pflicht-Abschluss wiederholen. Bei REVIEW_MAX_STATUS=nicht_unterstuetzt, =nicht_wirksam oder "
            "=fehler: Frank das mit dem Grund klar melden (programmier_fortschritt) und KEIN Review mit niedrigerer Stufe als Ersatz starten.")


def schwerpunkt(commits: list[str], zusatz: str = "") -> str:
    """Alle Vorgaben aus Franks Auftrag, als Argument von /code-review (bis zum tatsächlichen CLI-Aufruf übergeben).
    commits: neuester zuerst. Im Monorepo liegen fremde Commits paralleler Sitzungen dazwischen: deshalb eine Liste, kein Bereich."""
    liste = ", ".join(commits[:40]) + (" …" if len(commits) > 40 else "")
    return (f"Prüfbereich: alle {len(commits)} Commits dieses Programmierauftrags ({liste}), zusammen als ein Änderungsstand; "
            "Commits anderer Sitzungen dazwischen gehören nicht dazu. "
            f"Schwerpunkt auf dem letzten Commit {commits[0]}. "
            "Prüftiefe: sehr gründliches, ausführliches Code-Review mit Effort Max. Vollständiges normales Code-Review aller "
            "Fehlerarten (Code- und Korrektheitsfehler, Abstürze, Nebenläufigkeit, Sicherheit, Datenverlust, Ressourcen, falsche "
            "API-Nutzung, Verstöße gegen CLAUDE.md und AGENTS.md) und ZUSÄTZLICH ausdrücklich Logikfehler: fachliche Logik, "
            "Zustandsübergänge, Randfälle und Fehlerpfade. "
            "Über den reinen Diff hinaus: bestehenden Code und frühere Commits einbeziehen, soweit sie für das Verhalten der "
            "betroffenen Bereiche, ihre Abhängigkeiten oder mögliche Regressionen relevant sind. "
            f"Obergrenze: insgesamt höchstens {MAX_BEFUNDE} Befunde; die {MAX_BEFUNDE} sind eine Höchstgrenze, kein Soll. Nur "
            "konkrete, nachvollziehbare Befunde, nach Schweregrad priorisiert, ohne Dopplungen. "
            "Pro Befund: Fundstelle (Datei:Zeile), konkrete Auswirkung und nachvollziehbare Begründung. Nichts am Code ändern."
            + (f" Franks Zusatz zur Auswahl: „{zusatz}“." if zusatz else ""))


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


# ~/proggs/.claude/settings.json setzt per „env“ CLAUDE_CODE_EFFORT_LEVEL=high für jede Sitzung im Repo; das überstimmt --effort und
# die Prozessumgebung (Messung 01.12.2026: an die API ging „high“, auch Subagenten). Erst --settings (Vorrang vor Projekt-Settings)
# setzt Max wirksam für Hauptlauf und Subagenten.
EFFORT_SETTINGS = json.dumps({"env": {"CLAUDE_CODE_EFFORT_LEVEL": EFFORT, "CLAUDE_CODE_SUBAGENT_EFFORT": EFFORT}})


def aufruf(claude: str, text: str) -> list[str]:
    return [claude, "-p", "--effort", EFFORT, "--settings", EFFORT_SETTINGS, "--model", MODELL, "--dangerously-skip-permissions",
            "--output-format", "stream-json", "--verbose", f"/code-review {EFFORT} --max-findings {MAX_BEFUNDE} {text}"]


def umgebung() -> dict:
    """Der Review-Lauf ist keine eigene Jarvis-Sitzung: ohne Auftragsnummer und als SDK-Lauf, damit der Jarvis-Hook weder an
    Jarvis meldet noch eine eigene Review-Frage stellt (lokal() endet bei CLAUDE_CODE_ENTRYPOINT != cli)."""
    env = {k: v for k, v in os.environ.items() if k not in ("JARVIS_AUFTRAG_ID", "JARVIS_CLI", "JARVIS_ELTERN_PID", "CLAUDE_PID", "CLAUDE_EFFORT")}
    env["CLAUDE_CODE_ENTRYPOINT"] = "sdk-cli"
    env["CLAUDE_CODE_EFFORT_LEVEL"] = EFFORT
    env["CLAUDE_CODE_SUBAGENT_EFFORT"] = EFFORT
    return env


def gesendete_stufen(sitzung: str) -> dict:
    """Nachweis aus dem Transkript des Laufs: welche Effort-Stufen wirklich an die API gingen (Hauptlauf und Subagenten)."""
    basis = Path(os.environ.get("CLAUDE_CONFIG_DIR") or Path.home() / ".claude") / "projects"
    zaehler: dict = {}
    for datei in list(basis.glob(f"*/{sitzung}.jsonl")) + list(basis.glob(f"*/{sitzung}/subagents/*.jsonl")):
        for stufe in re.findall(r'"output_config":\{"effort":"(\w+)"', datei.read_text(encoding="utf-8", errors="replace")):
            zaehler[stufe] = zaehler.get(stufe, 0) + 1
    return zaehler


def main(argv=None) -> int:
    p = argparse.ArgumentParser()
    p.add_argument("--commits", required=True)
    p.add_argument("--zusatz", default="")
    a = p.parse_args(argv)
    repo = Path(subprocess.run(["git", "rev-parse", "--show-toplevel"], capture_output=True, text=True).stdout.strip() or ".")
    angegeben = [c for c in re.split(r"[\s,]+", a.commits) if c]
    # Neuester zuerst, damit der Schwerpunkt sicher auf dem letzten Commit liegt; unbekannte Hashes brechen ab.
    log = subprocess.run(["git", "-C", str(repo), "log", "--no-walk=sorted", "--format=%h", *angegeben], capture_output=True, text=True)
    commits = log.stdout.split()
    if log.returncode != 0 or not commits or len(commits) != len(set(angegeben)):
        print(f"Commits nicht eindeutig gefunden ({a.commits}): {log.stderr.strip()[:200]}")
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
    befehl = aufruf(claude, schwerpunkt(commits, a.zusatz))
    # Der Nachweis: genau diese Argumente gehen an das CLI.
    print("REVIEW_MAX_AUFRUF=" + " ".join(befehl[:-1]) + " " + repr(befehl[-1]), flush=True)
    sitzung, bericht = "", ""
    lauf = subprocess.Popen(befehl, cwd=str(repo), env=umgebung(), stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                            text=True, encoding="utf-8", errors="replace")
    for zeile in lauf.stdout:
        try:
            ereignis = json.loads(zeile)
        except ValueError:
            continue
        sitzung = ereignis.get("session_id") or sitzung
        if ereignis.get("type") == "result":
            bericht = str(ereignis.get("result") or "")
        elif ereignis.get("type") == "assistant":
            # Sichtbarer Fortschritt für minute.py: je Werkzeugschritt eine Zeile.
            for teil in (ereignis.get("message") or {}).get("content") or []:
                if isinstance(teil, dict) and teil.get("type") == "tool_use":
                    print(f"… Review: {teil.get('name')}", flush=True)
    lauf.wait()
    print(bericht, flush=True)
    stufen = gesendete_stufen(sitzung) if sitzung else {}
    print(f"REVIEW_MAX_EFFORT_GESENDET={stufen}", flush=True)
    if stufen and set(stufen) != {EFFORT}:
        print(f"REVIEW_MAX_STATUS=nicht_wirksam (an die API ging nicht nur {EFFORT}: {stufen})", flush=True)
        return 3
    print("REVIEW_MAX_STATUS=" + ("fertig" if lauf.returncode == 0 and bericht else f"fehler (Exit {lauf.returncode})"), flush=True)
    return lauf.returncode or (0 if bericht else 1)


if __name__ == "__main__":
    sys.exit(main())
