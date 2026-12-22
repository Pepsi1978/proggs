"""REVIEW- und TABLET-Zeile eines Auftrags in CLIs ohne Rückfrageweg (Codex CLI, Kimi Code CLI, Antigravity CLI), gemeinsam für
Mac- und Server-Brücke (die Windows-Brücke hat dieselben Texte in jarvis-pc-bruecke.ps1).

Franks Wunsch vom 04.12.2026: Ein Bau und eine Installation je Gerät. Nach der Programmierung committen und pushen, dann das
gewählte Review samt Fix-Commit und Push, erst danach einmal bauen und installieren. Diese CLIs können während der Sitzung nicht
fragen, deshalb hat Frank Review und Tablet schon vor dem Start in Jarvis gewählt."""

ABLAUF = "nach Commit und Push, vor dem einen Bau und der Installation"


def review_zeile(auftrag: dict) -> str:
    """Frank hat vor dem Start in Jarvis gewählt: verbindlich, und die Sitzung darf am Ende nie danach fragen."""
    if not auftrag.get("review"):
        return ("REVIEW: Nein (von Frank vor dem Start in Jarvis entschieden, verbindlich: kein Review und keine Review-Frage; nach Commit und Push "
                "direkt einmal bauen und installieren)\n")
    umfang = auftrag.get("review_umfang")
    if umfang == "sehr_ausfuehrlich":
        return (f"REVIEW: Ja, maximal (von Frank vor dem Start in Jarvis gewählt, verbindlich: {ABLAUF} die Änderungen dieser Sitzung "
                "sehr gründlich auf alle Fehlerarten und ausdrücklich auf Logikfehler prüfen, höchstens 50 Befunde, die Befunde beheben, committen und pushen, erst danach einmal bauen "
                "und installieren; frag nicht nach einem Review)\n")
    if umfang == "gruendlich":
        return (f"REVIEW: Ja, gründlich (von Frank vor dem Start in Jarvis gewählt, verbindlich: {ABLAUF} die Änderungen dieser Sitzung gründlich auf "
                "alle Fehlerarten und ausdrücklich auf Logikfehler prüfen, höchstens 35 Befunde, "
                "möglichst mit vier Unteragenten (zwei suchen, einer prüft alle Befunde gegen, einer sucht danach nach Lücken), sonst als eigene Durchgänge, die Befunde beheben, "
                "committen und pushen, erst danach einmal bauen und installieren; frag nicht nach einem Review)\n")
    # Ohne Umfang (ältere App oder älterer Relay) stammt „Standard“ nicht von Frank: nicht als seine Wahl ausgeben, und in der Meldung nennen.
    herkunft = "von Frank vor dem Start in Jarvis gewählt" if umfang == "standard" else "Umfang nicht übermittelt, nenne das in der Fertig-Meldung"
    return (f"REVIEW: Ja, Standard ({herkunft}, verbindlich: {ABLAUF} den gesamten Diff gründlich auf Fehler und ausdrücklich auf "
            "Logikfehler prüfen, höchstens 20 Befunde, danach jeden Befund in einem zweiten, unabhängigen Durchgang (möglichst als Unteragent) am Code "
            "zu widerlegen versuchen und nach Übersehenem suchen, bestätigte Befunde beheben, mögliche vorher am Code prüfen, widerlegte weglassen, "
            "committen und pushen, erst danach einmal bauen und installieren; frag nicht nach einem Review)\n")


# Alter Name, damit eine noch laufende Brücke beim Import nicht scheitert.
antigravity_review_zeile = review_zeile


def ist_jarvis(app: str) -> bool:
    """Die Tablet-Frage gibt es nur für die App Jarvis; alle anderen Apps kommen ohnehin auf Handy und Tablet."""
    wort = (app or "").strip().replace("(", " ").replace("/", " ").split()
    return bool(wort) and wort[0].lower() == "jarvis"


def tablet_zeile(auftrag: dict) -> str:
    """Nur für Jarvis: Aufs Tablet nur nach Franks ausdrücklichem Ja vor dem Start; alles andere heißt Nein, ohne Tablet-Versuch."""
    if not ist_jarvis(auftrag.get("app") or ""):
        return ""
    if auftrag.get("tablet") is True:
        return ("TABLET: Ja (von Frank vor dem Start in Jarvis gewählt, verbindlich: dieselbe endgültige APK nach Handy auch aufs Tablet, mit "
                "Werkzeuge/jarvis-install und Ziel tablet; frag nicht danach)\n")
    grund = "von Frank vor dem Start in Jarvis entschieden" if auftrag.get("tablet") is False else "nicht gewählt"
    return f"TABLET: Nein ({grund}, verbindlich: nur aufs Handy, kein Verbindungs- oder Installationsversuch am Tablet; frag nicht danach)\n"
