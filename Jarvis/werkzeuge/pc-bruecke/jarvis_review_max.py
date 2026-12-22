"""
Befehlszeilen für das Code-Review nach Franks Auswahl in Jarvis (Handy oder Tablet, beide über denselben Relay-Weg /geraet/antwort ->
/pc/antwort). jarvis_hook.antwort_aus_jarvis hängt sie an seine Antwort an. Franks Vorgabe vom 22.12.2026: kurz, ohne Beispiele, denn die
lenken die Suche; wortgleich in der Profilregel „Abschlussrunde vor Bau und Installation“ (Antwort am Rechner).

„Ja, Standard“: /code-review high --max-findings 20, danach ein frischer Agent für Gegenprüfung und Lückensuche.
„Ja, gründliches Review (bis 35 Befunde)“: /code-review xhigh --max-findings 35 mit vier Unteragenten.
„Ja, maximales Review (bis 50 Befunde)“, früher „Ja, sehr ausführlich (bis 100 Befunde)“: /code-review max --max-findings 50, die
Suche ohne Agentengrenze, die Gegenprüfung gebündelt (sonst startet jeder Verdacht einen eigenen Agenten, bis etwa 56). Beide Namen gelten weiter, intern heißt die Wahl „sehr_ausfuehrlich“.
"""
import re

PRUEFUNG = ("Alle Fehlerarten prüfen und zusätzlich ausdrücklich Logikfehler. Prüfbereich: alle Änderungen dieser Aufgabe und ihre Auswirkungen "
            "auf bestehenden Code.")

MAX_BEFUNDE = 50

MAX_GEGENPRUEFUNG = "Die Gegenprüfung auf 2 Agenten bündeln, nie ein eigener Agent je Verdacht."


GRUENDLICH_BEFUNDE = 35

GRUENDLICH_AGENTEN = ("Mit genau 4 Unteragenten arbeiten: 2 suchen, 1 prüft alle Befunde gegen, 1 sucht danach nach Lücken; "
                      "nie ein eigener Agent je Verdacht.")


def ist_sehr_ausfuehrlich(antwort: str) -> bool:
    """Franks Auswahl „Ja, maximales Review“ (früher „sehr ausführlich“) oder dasselbe frei gesprochen; nie Nein oder Standard."""
    a = str(antwort or "").strip()
    # Von Jarvis selbst entschieden (Frank hat nicht gewählt) zählt nicht als Franks Auswahl.
    if not a or re.match(r"(?i)^(?:nein|no)\b", a) or re.search(r"(?i)standard|von jarvis|keine antwort", a):
        return False
    if re.search(r"(?i)\b(?:kein\w*|nicht|ohne)\s+(?:(?:so|sehr|das|zu|ganz|allzu|unbedingt|eine?n?)\s+)*(?:ausf|max)", a):
        return False
    # „maximal“ zählt nur allein oder vor „Review“ und der Zahl des Knopfs; „maximal zehn Befunde“, „maximal die Datei X“ sind Grenzen.
    return bool(re.search(r"(?i)ausf(?:ü|ue)hrlich|\b(?:50|100)\b|f(?:ü|ue)nfzig|hundert|"
                          r"\bmax(?:imal(?:e[mnrs]?)?)?\b(?=[\s.-]*(?:$|[,;!?(]|bitte\b|(?:code[\s-]*)?review))", a))


def ist_gruendlich(antwort: str) -> bool:
    """Franks Auswahl „Ja, gründliches Review“ oder dasselbe frei gesprochen; nie Nein, Standard oder maximal."""
    a = str(antwort or "").strip()
    if not a or re.match(r"(?i)^(?:nein|no)\b", a) or re.search(r"(?i)standard|von jarvis|keine antwort", a) or ist_sehr_ausfuehrlich(a):
        return False
    if re.search(r"(?i)\b(?:kein\w*|nicht|ohne)\s+(?:(?:so|sehr|das|zu|ganz|allzu|unbedingt|eine?n?)\s+)*gr(?:ü|ue)nd", a):
        return False
    return bool(re.search(r"(?i)gr(?:ü|ue)ndlich|\b35\b|f(?:ü|ue)nfunddrei(?:ß|ss)ig", a))


def review_gruendlich_antwort(antwort: str, fremde_cli: str = "") -> str:
    """Franks Antwort plus die Anweisung für das gründliche Review (xhigh, 35 Befunde, vier Unteragenten)."""
    schlicht = re.fullmatch(r"(?i)ja,?\s*gründlich(?:es review)?(?:\s*\(bis 35 befunde\))?", antwort.strip())
    zusatz = "" if schlicht else f" Franks Zusatz: „{antwort.strip()[:500]}“."
    abschluss = (" Danach Befundzahl melden, die Befunde beheben, Version, Commit, Push; erst danach genau einmal bauen und "
                 "installieren (ohne erneute Review- oder Tablet-Frage).")
    if fremde_cli:
        return (f"{antwort} → In dieser CLI ({fremde_cli}) gibt es /code-review nicht: Prüfe die Commits dieses Auftrags selbst gründlich, höchstens "
                f"{GRUENDLICH_BEFUNDE} Befunde: {PRUEFUNG} {GRUENDLICH_AGENTEN} Gibt es keine Unteragenten, dieselben Schritte als eigene "
                f"Durchgänge.{zusatz}{abschluss}")
    return (f"{antwort} → Starte jetzt hier in der Sitzung den Skill /code-review mit genau diesen Argumenten: "
            f"xhigh --max-findings {GRUENDLICH_BEFUNDE} <HASHES> {PRUEFUNG} {GRUENDLICH_AGENTEN}{zusatz} (<HASHES> durch die Commit-Hashes dieses "
            "Auftrags ersetzen)." + abschluss)


def review_max_antwort(antwort: str, fremde_cli: str = "") -> str:
    """Franks Antwort plus die Anweisung für das maximale Review. Weicht seine Antwort vom Optionstext ab (Freitext, etwa ein
    Schwerpunkt), steht sie zusätzlich in den Argumenten."""
    schlicht = re.fullmatch(r"(?i)ja,?\s*(?:sehr ausführlich|maximal(?:es review)?)(?:\s*\(bis (?:50|100) befunde\))?", antwort.strip())
    zusatz = "" if schlicht else f" Franks Zusatz: „{antwort.strip()[:500]}“."
    abschluss = (" Danach Befundzahl melden, die Befunde beheben, Version, Commit, Push; erst danach genau einmal bauen und "
                 "installieren (ohne erneute Review- oder Tablet-Frage).")
    if fremde_cli:
        # OpenCode und andere CLIs haben kein /code-review und keine Review-Stufe max: nie still niedriger, sondern melden.
        return (f"{antwort} → In dieser CLI ({fremde_cli}) gibt es /code-review mit Stufe max nicht. Melde Frank das zuerst klar "
                "(Effort Max für das Review hier nicht verfügbar), dann prüfe selbst sehr gründlich die Commits dieses Auftrags, höchstens "
                f"{MAX_BEFUNDE} Befunde: {PRUEFUNG} {MAX_GEGENPRUEFUNG}{zusatz}{abschluss}")
    return (f"{antwort} → Starte jetzt hier in der Sitzung den Skill /code-review mit genau diesen Argumenten: "
            f"max --max-findings {MAX_BEFUNDE} <HASHES> {PRUEFUNG} {MAX_GEGENPRUEFUNG}{zusatz} (<HASHES> durch die Commit-Hashes dieses Auftrags "
            "ersetzen)." + abschluss)


STANDARD_BEFUNDE = 20

GEGENPRUEFUNG = ("Er bekommt die Commit-Hashes und alle Befunde, ändert nichts und startet keine weiteren Agenten. Zuerst versucht er, jeden Befund "
                 "am Code zu widerlegen, und urteilt je Befund „bestätigt“, „möglich“ oder „widerlegt“ mit der entscheidenden Codezeile. Danach liest er "
                 "die Änderung noch einmal, sucht nur nach übersehenen Fehlern, Logikfehler eingeschlossen (auch wenn es keine Befunde gab), und stuft "
                 "seine neuen Funde ebenso als „bestätigt“ oder „möglich“ ein.")


def ist_standard(antwort: str) -> bool:
    """Franks Auswahl „Ja, Standard“ oder ein Ja (auch gesprochen); nie Nein, gründlich, maximal oder von Jarvis entschieden. Mit einer
    Verneinung („Ja, aufs Tablet, aber kein Review“) oder nur zum Tablet geht der Wortlaut unverändert an die Sitzung."""
    a = str(antwort or "").strip()
    if ist_sehr_ausfuehrlich(a) or ist_gruendlich(a) or re.search(r"(?i)von jarvis|keine antwort|\b(?:kein\w*|ohne|nicht|nein)\b", a):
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
                  f"{STANDARD_BEFUNDE} Befunde. {PRUEFUNG}{zusatz}")
        zweiter = "ein frischer Unteragent (gibt es keinen, ein eigener zweiter Durchgang)"
    else:
        erster = (f"Starte den Skill /code-review mit genau diesen Argumenten: high --max-findings {STANDARD_BEFUNDE} <HASHES> {PRUEFUNG}{zusatz} "
                  "(<HASHES> durch die Commit-Hashes dieses Auftrags ersetzen)")
        zweiter = "genau EIN frischer Agent über das Agent-Werkzeug (general-purpose, effort high)"
    return (f"{antwort} → Standard-Review mit genau zwei Agenten, am Ende höchstens {STANDARD_BEFUNDE} Befunde: die schwersten, "
            "widerlegte zählen nicht mit. "
            f"Agent 1, Suche: {erster}. Agent 2, Gegenprüfung nach dem Ergebnis: {zweiter}. {GEGENPRUEFUNG}{zusatz} "
            "Danach bestätigte Befunde und Funde beheben, mögliche vorher selbst am Code prüfen, widerlegte weglassen; Zahl der bestätigten, möglichen und "
            "widerlegten Befunde melden, Version, Commit, Push; erst danach genau einmal bauen und installieren (ohne erneute Review- oder Tablet-Frage).")
