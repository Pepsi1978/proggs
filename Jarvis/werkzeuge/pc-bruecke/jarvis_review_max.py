"""
Zusatzvorgaben für das sehr gründliche Code-Review (Franks Vorgabe vom 01.12.2026, Auftrag SAX7L, Nachtrag N7F895).

Wählt Frank nach einem Programmierauftrag in Jarvis (Handy oder Tablet, beide über denselben Relay-Weg /geraet/antwort ->
/pc/antwort) bei der Review-Frage „Ja, sehr ausführlich (bis 100 Befunde)“, ergänzt jarvis_hook.antwort_aus_jarvis die Antwort
um review_max_antwort(): Die Sitzung startet wie bisher selbst /code-review, mit der Review-Stufe max (Effort des Reviews; die
Sitzung bleibt auf ihrem Effort) und --max-findings 100, dazu als Argument die Vorgaben unten. Befundzahl und Fixes laufen wie
bisher über die Sitzung.

Standard (Franks Vorgabe vom 22.12.2026): „Ja, Standard“ bekommt über review_standard_antwort() genau zwei Agenten mit Effort high:
/code-review high --max-findings 20 mit Zusatz Logikfehler, danach einen frischen Agenten für Gegenprüfung und Lückensuche.
"""
import re

MAX_BEFUNDE = 100

VORGABEN = ("sehr gründliches, ausführliches Code-Review, alles gründlich durchdenken. Vollständiges normales Code-Review aller "
            "Fehlerarten (Code- und Korrektheitsfehler, Abstürze, Nebenläufigkeit, Sicherheit, Datenverlust, Ressourcen, falsche "
            "API-Nutzung, Verstöße gegen CLAUDE.md und AGENTS.md) und ZUSÄTZLICH ausdrücklich Logikfehler: fachliche Logik, "
            "Zustandsübergänge, Randfälle und Fehlerpfade. Prüfbereich: alle Commits dieses Programmierauftrags <HASHES>, "
            "Schwerpunkt auf dem letzten Commit. Über den reinen Diff hinaus: bestehenden Code und frühere Commits einbeziehen, "
            "soweit sie für das Verhalten der betroffenen Bereiche, ihre Abhängigkeiten oder mögliche Regressionen relevant sind. "
            f"Höchstens {MAX_BEFUNDE} Befunde insgesamt, eine Obergrenze, kein Soll: nur konkrete, nachvollziehbare Befunde, nach "
            "Schweregrad priorisiert, ohne Dopplungen. Pro Befund Fundstelle (Datei:Zeile), konkrete Auswirkung und nachvollziehbare "
            "Begründung.")


def ist_sehr_ausfuehrlich(antwort: str) -> bool:
    """Franks Auswahl „Ja, sehr ausführlich (bis 100 Befunde)“ oder dasselbe frei gesprochen; nie Nein oder Standard."""
    a = str(antwort or "").strip()
    # Von Jarvis selbst entschieden (Frank hat nicht gewählt) zählt nicht als Franks Auswahl.
    if not a or re.match(r"(?i)^(?:nein|no)\b", a) or re.search(r"(?i)standard|von jarvis|keine antwort", a):
        return False
    return bool(re.search(r"(?i)ausf(?:ü|ue)hrlich|gr(?:ü|ue)ndlich|\b100\b|hundert|\bmax\b", a))


def review_max_antwort(antwort: str, fremde_cli: str = "") -> str:
    """Franks Antwort plus die Anweisung, das gewohnte /code-review mit Stufe max und den Zusatzvorgaben zu starten.
    Weicht seine Antwort vom Optionstext ab (Freitext, etwa ein Schwerpunkt), steht sie zusätzlich in den Vorgaben."""
    standard = re.fullmatch(r"(?i)ja,?\s*sehr ausführlich(?:\s*\(bis 100 befunde\))?", antwort.strip())
    zusatz = "" if standard else f" Franks Zusatz: „{antwort.strip()[:500]}“."
    # Der Prüfbereich gilt statt „nur die in dieser Sitzung geänderten Stellen“ aus Profilregel 22.
    bereich = "(der Prüfbereich unten ersetzt für dieses Review „nur die in dieser Sitzung geänderten Stellen“ aus Profilregel 22) "
    abschluss = (" Danach wie bisher Befundzahl melden, die Befunde beheben, Version, Commit, Push; erst danach genau einmal bauen und "
                 "installieren (ohne erneute Review- oder Tablet-Frage).")
    if fremde_cli:
        # OpenCode und andere CLIs haben kein /code-review und keine Review-Stufe max: nie still niedriger, sondern melden.
        return (f"{antwort} → In dieser CLI ({fremde_cli}) gibt es /code-review mit Stufe max nicht. Melde Frank das zuerst klar "
                "(Effort Max für das Review hier nicht verfügbar), dann führe selbst eine sehr gründliche Prüfung durch "
                f"{bereich}mit diesen Vorgaben: {VORGABEN}{zusatz} (<HASHES> = die Commit-Hashes dieses Auftrags).{abschluss}")
    return (f"{antwort} → Starte jetzt hier in der Sitzung wie gewohnt den Skill /code-review {bereich}mit genau diesen Argumenten: "
            f"max --max-findings {MAX_BEFUNDE} {VORGABEN}{zusatz} (<HASHES> durch die Commit-Hashes dieses Auftrags ersetzen). "
            "Die Stufe max ist der Effort des Reviews; die Sitzung selbst bleibt auf ihrem Effort." + abschluss)


STANDARD_BEFUNDE = 20

STANDARD_ZUSATZ = ("Zusätzlich zum normalen Review ausdrücklich Logikfehler prüfen: fachliche Logik, Zustandsübergänge, Randfälle, Fehlerpfade. "
                   "Nur diese Commits prüfen, je Befund Fundstelle (Datei:Zeile), Auswirkung und Begründung.")

GEGENPRUEFUNG = ("Er bekommt die Commit-Hashes und alle Befunde, ändert nichts und startet keine weiteren Agenten. Zuerst versucht er, jeden Befund "
                 "am Code zu widerlegen, und urteilt je Befund „bestätigt“, „möglich“ oder „widerlegt“ mit der entscheidenden Codezeile. Danach liest er "
                 "die Änderung noch einmal, sucht nur nach übersehenen Fehlern, Logikfehler eingeschlossen (auch wenn es keine Befunde gab), und stuft "
                 "seine neuen Funde ebenso als „bestätigt“ oder „möglich“ ein.")


def ist_standard(antwort: str) -> bool:
    """Franks Auswahl „Ja, Standard“ oder ein Ja (auch gesprochen); nie Nein, sehr ausführlich oder von Jarvis entschieden. Mit einer
    Verneinung („Ja, aufs Tablet, aber kein Review“) oder nur zum Tablet geht der Wortlaut unverändert an die Sitzung."""
    a = str(antwort or "").strip()
    if ist_sehr_ausfuehrlich(a) or re.search(r"(?i)von jarvis|keine antwort|\b(?:kein\w*|ohne|nicht|nein)\b", a):
        return False
    if re.search(r"(?i)tablet", a) and not re.search(r"(?i)standard|review", a):
        return False
    return bool(re.match(r"(?i)^(?:ja|yes|standard)\b", a))


def bietet_standard(frage: dict) -> bool:
    """Das Review-Angebot selbst (Option „Ja, Standard“), nicht irgendeine Ja/Nein-Frage, in der „Review“ vorkommt."""
    return any(re.match(r"(?i)^ja\b.*\bstandard", str(o.get("label", "") if isinstance(o, dict) else o).strip()) for o in frage.get("options") or [])


def nur_antwort(text: str) -> str:
    """Franks Antwort ohne die angehängte Anweisung, für die Anzeige in Jarvis."""
    return re.split(r" → (?=Standard-Review mit genau|Starte jetzt hier in der Sitzung|In dieser CLI \()", str(text), maxsplit=1)[0]


def review_standard_antwort(antwort: str, fremde_cli: str = "") -> str:
    """Franks Antwort plus die Anweisung für das Standard-Review: zwei Agenten, Effort high, zusammen höchstens 20 Befunde."""
    schlicht = re.fullmatch(r"(?i)(?:ja|yes)?[,.!]?\s*(?:standard)?[.!]?(?:\s*\((?:recommended|empfohlen)\))?", antwort.strip())
    zusatz = "" if schlicht else f" Franks Zusatz (geht vor): „{antwort.strip()[:500]}“."
    if fremde_cli:
        erster = (f"In dieser CLI ({fremde_cli}) gibt es /code-review nicht: Prüfe die Commits dieses Auftrags selbst gründlich, höchstens "
                  f"{STANDARD_BEFUNDE} Befunde. {STANDARD_ZUSATZ}{zusatz}")
        zweiter = "ein frischer Unteragent (gibt es keinen, ein eigener zweiter Durchgang)"
    else:
        erster = (f"Starte den Skill /code-review mit genau diesen Argumenten: high --max-findings {STANDARD_BEFUNDE} <HASHES> {STANDARD_ZUSATZ}{zusatz} "
                  "(<HASHES> durch die Commit-Hashes dieses Auftrags ersetzen)")
        zweiter = "genau EIN frischer Agent über das Agent-Werkzeug (general-purpose, effort high)"
    return (f"{antwort} → Standard-Review mit genau zwei Agenten, am Ende höchstens {STANDARD_BEFUNDE} Befunde: die schwersten, "
            "widerlegte zählen nicht mit. "
            f"Agent 1, Suche: {erster}. Agent 2, Gegenprüfung nach dem Ergebnis: {zweiter}. {GEGENPRUEFUNG}{zusatz} "
            "Danach bestätigte Befunde und Funde beheben, mögliche vorher selbst am Code prüfen, widerlegte weglassen; Zahl der bestätigten, möglichen und "
            "widerlegten Befunde melden, Version, Commit, Push; erst danach genau einmal bauen und installieren (ohne erneute Review- oder Tablet-Frage).")
