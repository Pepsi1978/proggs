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


_ZAHL = r"(?:50|100|35|f(?:ü|ue)nfzig|hundert|f(?:ü|ue)nfunddrei(?:ß|ss)ig)\b"
_STUFE = r"(?:standard\w*|gr(?:ü|ue)ndlich\w*|(?:sehr\s+)?ausf(?:ü|ue)hrlich\w*|max(?:imal\w*)?\b|" + _ZAHL + ")"
# Abgelehnte Stufen: „nicht so gründlich und ausführlich“, „statt maximal“, „weniger gründlich“, „Standard reicht nicht“.
_ABGELEHNT = re.compile(r"\b(?:kein\w*|nicht|ohne|statt|anstatt|weniger|kaum)\s+(?:(?!sondern|aber|lieber|dann|nur)\w+\s+){0,3}?" + _STUFE
                        + r"(?:\s+(?:und|oder)\s+(?:so\s+|sehr\s+)?" + _STUFE + r")*|" + _STUFE + r"\s+(?:reicht|gen(?:ü|ue)gt|langt)\s+(?:\w+\s+)?nicht\b")
_ENDE = r"(?=[\s.-]*(?:$|[,;.!?()]|bitte\b|und\b|aber\b|(?:code[\s-]*)?review))"
# Zahlen zählen nur als Umfang („50 Befunde“, „maximal 50“, allein), nie als Zeile, Version oder Obergrenze („höchstens 50“).
_GENANNT = re.compile(r"(?P<standard>\bstandard)|(?P<gruendlich>\bgr(?:ü|ue)ndlich)|(?P<maximal>\b(?:ausf(?:ü|ue)hrlich\w*|max(?:imal(?:e[mnrs]?)?)?\b)" + _ENDE + r")"
                      r"|(?:\bmax(?:imal)?\s+(?P<a>" + _ZAHL + r")(?=\s*(?:$|[,;.!?()]|befund|finding))|(?<!höchstens )\b(?P<b>" + _ZAHL + r")(?=\s+(?:befund|finding))"
                      r"|^(?:ja|sondern|lieber|mit|nur|bis|die|\W)*\b(?P<c>" + _ZAHL + r")\W*$)")


def review_stufe(antwort: str) -> str:
    """Die Stufe aus Franks Antwort auf das Review-Angebot (Knopf oder frei gesprochen): standard, gruendlich, maximal oder leer.
    Abgelehnte Stufen fallen zuerst weg, dann zählt die zuerst genannte; der übrige Wortlaut geht als Franks Zusatz mit. Leer heißt:
    unverändert an die Sitzung. Gegenstück in der App: ProgrammierFaehigkeit.reviewWort."""
    a = str(antwort or "").strip().lower()
    # Von Jarvis selbst entschieden (Frank hat nicht gewählt) zählt nicht als Franks Auswahl.
    if not a or re.match(r"(?:nein|no)\b", a) or re.search(r"von jarvis|keine antwort", a):
        return ""
    a = re.sub(r"\b(?:modus|effort|profil)\s+\S+|\bgründlichen\s+modus\b", " ", a)
    a = re.sub(r"(" + _STUFE + r"(?:\s+review)?)\s+als\s+" + _STUFE, r"\1", a)
    rest = _ABGELEHNT.sub(" ", a)
    m = _GENANNT.search(rest)
    if m:
        for stufe in ("standard", "gruendlich", "maximal"):
            if m.group(stufe):
                return stufe
        return "gruendlich" if re.match(r"35|f(?:ü|ue)nfund", m.group("a") or m.group("b") or m.group("c")) else "maximal"
    # Ein Ja ohne Stufe heißt Standard; mit Verneinung („kein Review“) oder nur zum Tablet geht der Wortlaut unverändert an die Sitzung.
    if rest != a or re.search(r"\b(?:kein\w*|ohne|nicht|nein)\b", a) or ("tablet" in a and "review" not in a):
        return ""
    return "standard" if re.match(r"(?:ja|yes)\b", a) else ""


def ist_sehr_ausfuehrlich(antwort: str) -> bool:
    """„Ja, maximales Review“ (früher „sehr ausführlich“) oder dasselbe frei gesprochen."""
    return review_stufe(antwort) == "maximal"


def ist_gruendlich(antwort: str) -> bool:
    """„Ja, gründliches Review“ oder dasselbe frei gesprochen."""
    return review_stufe(antwort) == "gruendlich"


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
    """„Ja, Standard“ oder ein Ja ohne Stufe."""
    return review_stufe(antwort) == "standard"


def bietet_standard(frage: dict) -> bool:
    """Das Review-Angebot selbst (Option „Ja, Standard“), nicht irgendeine Ja/Nein-Frage, in der „Review“ vorkommt."""
    return any(re.match(r"(?i)^ja\b.*\bstandard", str(o.get("label", "") if isinstance(o, dict) else o).strip()) for o in frage.get("options") or [])


# Franks Vorgabe vom 25.12.2026: Die Sitzung, die den Auftrag umgesetzt hat, hängt ihre Einschätzung als eigene Zeile an die Review-Frage.
# Gegenstück in der App: ReviewEmpfehlung.kt.
_EMPFEHLUNG = re.compile(r"(?i)\s*\**Empfehlung\**\s*:\s*\**\s*Code[- ]?Review\s*:?\s*\**\s*(JA|NEIN)\b[^\n]*")
# Dazu die Folgezeilen ohne Fragezeichen: Ein mehrzeiliger Grund gehört noch zur Empfehlung.
_EMPFEHLUNG_GANZ = re.compile(_EMPFEHLUNG.pattern + r"(?:\n(?![^\n]*\?)[^\n]*)*")

EMPFEHLUNG_FEHLT = (
    "In der Code-Review-Frage fehlt deine Empfehlung. Stelle dieselbe Fragerunde sofort noch einmal, Optionen unverändert, und hänge an den "
    "Text der Review-Frage eine neue Zeile an: „Empfehlung: Code-Review JA – <kurzer Grund>“ oder „Empfehlung: Code-Review NEIN – <kurzer Grund>“. "
    "Schätze das selbst anhand deiner tatsächlichen Änderungen ein, ohne dafür ein Review zu machen. Wichtigster Maßstab ist die logische "
    "und funktionale Korrektheit im Zusammenspiel mit der bestehenden Software, also das tatsächliche Risiko unentdeckter Logikfehler, nicht allein "
    "der Umfang: Komplexität der betroffenen Entscheidungslogik, Abhängigkeiten und Wechselwirkungen zwischen Funktionen, Zustandsübergänge, "
    "Sonderfälle, mögliche Widersprüche, unbeabsichtigte Auswirkungen auf bestehende Abläufe. Auch eine kleine Änderung in komplexer Logik ist JA, "
    "wenn sie schwer sicher zu beurteilen ist; einfache, unkritische Änderungen weiter differenziert beurteilen. NEIN nur, wenn die Änderung wirklich sehr klein, "
    "einfach, eng begrenzt, mit sehr hoher Sicherheit korrekt und kaum riskant ist; wenige geänderte Zeilen allein genügen nicht. Sonst und bei "
    "Unsicherheit JA. Der Grund nennt konkret, was das Risiko ausmacht (betroffener Ablauf, Zustand oder Wechselwirkung) oder warum es gering ist. "
    "Frank entscheidet: nie aufgrund der Empfehlung ein Review starten oder auslassen.")


def empfehlung(text: str) -> str:
    """JA oder NEIN aus der Empfehlungszeile der Review-Frage, sonst leer."""
    m = _EMPFEHLUNG.search(str(text or ""))
    return m.group(1).upper() if m else ""


def ohne_empfehlung(text: str, nur_zeile: bool = False) -> str:
    """Der Fragetext ohne die Empfehlung und ihren auch mehrzeiligen Grund: Er („Tablet-Installation“, „Fehler beheben“) darf nie bestimmen,
    welche Frage es ist. [nur_zeile] lässt Folgezeilen stehen (freie Rückfrage, dort folgt oft die Auswahl). Bliebe nichts übrig
    (Empfehlung vor der Frage in derselben Zeile), kommt der ganze Text zurück."""
    text = str(text or "")
    rest = (_EMPFEHLUNG if nur_zeile else _EMPFEHLUNG_GANZ).sub("", text)
    return rest if rest.strip() else text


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
