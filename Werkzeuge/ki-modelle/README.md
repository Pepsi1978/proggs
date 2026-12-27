# KI-Modell-Updater

Hält Franks bezahlte KI-Modelle (OpenAI, Google Gemini, Anthropic, Moonshot Kimi) überall aktuell. Gemeinsame
Logik der Karte **„KI-Modelle“** in beiden Update-Zentralen (Windows `UpdateZentrale`, Mac `UpdaterZentrale-macOS`).

## Ablauf

1. **Prüfen** (beim Prüfen in der Zentrale): Eingebaut ist, was sichtbar in `OpenLauncher/models.json` auf
   `origin/main` steht (Gruppen `anthropic`, `openai`, `google`, `kimi-code-plan-global`). Verfügbar ist, was
   [models.dev](https://models.dev/api.json) und [OpenRouter](https://openrouter.ai/api/v1/models) listen.
   Jeder Slug wird einer **Familie** zugeordnet (GPT Astra/Sol/Terra/Luna, Claude Opus/Sonnet/Haiku/Fable,
   Gemini Argon/Carbon/Neon/Hydrogen/Flash, Kimi Pro/Pro Highspeed …).
2. **Auslöser** sind zwei Fälle:
   - **Ersetzen:** eine höhere Version einer schon eingebauten Familie (GPT-6.3 Astra → GPT-6.4 Astra); nur deren
     direkter Vorgänger wird entfernt.
   - **Hinzufügen:** ein neu erschienenes Modell mit neuem Namen, auch ohne Versionsnummer (Google benennt neue Modelle
     nur noch mit Namen, z. B. `gemini-helium`; ohne Nummer zählt Version 0, ein späteres `gemini-helium-2` ersetzt es
     dann wie gewohnt). Es wird zusätzlich eingebaut, nichts wird entfernt. Voraussetzung: models.dev führt es unter dem
     Anbieter selbst, es ist höchstens `neueFamilieTage` (60) Tage alt (ohne Datum: Hauptversion mindestens wie die
     höchste eingebaute), und `models.json` kennt die Familie noch nicht (weder sichtbar noch versteckt noch in
     `KnownSyncedModelSlugs` – Ausgeblendetes baut der Updater nie wieder ein). Sonst bleibt es ein Hinweis, ebenso
     frische Modelle mit unbekanntem Namensschema (`musterWeitere` in `konfig.json` erweitern).
   Varianten (`-pro`, `-mini`, `-healthcare`, `preview`, `latest`, Datumsanhänge, `:batch`) zählen nie.
3. **Aktualisieren** (Knopf oder Sammellauf): `starten` beansprucht die neuen Modelle atomar per Push ins Buch
   `daten/` – ein abgelehnter Push heißt, ein anderer Rechner war schneller. Nur der Gewinner startet **eine**
   OpenLauncher-Sitzung: neuestes Opus aus `models.json`, Profil minimal, Schnellmodus, Effort high, mit dem
   Auftrag als erster Nachricht (`REVIEW: ja`, `TABLET: ja`).
4. Die Sitzung baut das Modell **zuerst in Jarvis auf dem Fold 8** ein (Einstellungen und OpenLauncher-Modellwahl
   beim Programmier-Knopf), dann in OpenLauncher Win/Mac, Server-Konsole, opencode-setup, JarvisWindows/JarvisMac
   und allen anderen Apps. Landkarte sind frühere Einbauten derselben Art (`konfig.json` → `vorbildCommits`: OpenAI-Wechsel,
   Ersatz, neues Modell).
5. **Fertig** ist ein Modell, sobald die Sitzung `melden --ergebnis erledigt` ruft. Stirbt sie vorher, entscheidet nach Ablauf
   des Anspruchs die Restsuche: Nennt keine Datei mehr nur das alte Modell, bucht die Zentrale es selbst als erledigt; sonst zeigt
   die Karte „Unvollständig“ und bietet eine Fortsetzung an. `reste` listet auch Umzugstabellen (gekennzeichnet) sowie Skills und
   Regeln unter `OpenLauncher/Profiles`, nicht aber Berichte, Bücher, Lernnotizen und Messwerte.

Ohne models.dev (Ausfall oder Anbieter fehlt in der Antwort) heißt der Zustand „unbekannt“, nie „aktuell“: Neue Namen stehen nur dort.
Fällt nur OpenRouter aus, bleibt es „aktuell“ mit Hinweis. Beide Kataloge werden bei jeder Prüfung gleichzeitig mit `git fetch` gefragt
(gzip; models.dev antwortet auf den gemerkten ETag mit 304), der Zwischenspeicher überbrückt nur einen Ausfall von höchstens zehn Minuten.

## Android-Apps

Zusätzlich prüft jede Prüfung alle eigenen Android-Apps des Repos (Ordner mit `app/src/main/assets/versionslog.json`)
gegen `OpenLauncher/models.json` – ohne Netz, per `git grep` auf `origin/main`. Veraltet ist ein Slug einer eingebauten
Familie mit kleinerer Version, der in models.json nicht mehr sichtbar steht, **und nur, wenn die App das aktuelle Modell
dieser Familie nirgends nennt** (Umzugstabellen alt → neu wie in Jarvis lösen so nie erneut aus). Doku, Audits und Protokolle
außerhalb von `src/` zählen nicht. Alle Funde bilden einen
Eintrag `android__apps__<hash>` im Buch; `starten` beansprucht ihn wie ein Modell, der Auftrag listet je App alt → neu.
`reste`/`melden` prüfen bei diesem Schlüssel nur die beanspruchten Apps.

## Manueller Start

`starten --manuell` (Knopf „Manuell starten“ auf den Karten der Gruppe „Eigene Werkzeuge“) holt den Katalog frisch und
versucht ein „später“ wartendes Modell sofort. Konsolidierer, Optimierer und Portierer kennen denselben Schalter: Er
überspringt Intervall, Ruhezeit und Fehlerpause; laufende Sitzungen und der atomare Anspruch gelten weiter.

## Buch (`daten/<anbieter>__<familie>__<version>.json`)

| Status | Bedeutung | Was die Zentrale tut |
|---|---|---|
| `in_arbeit` | eine Sitzung läuft (Rechner, Zeit, Versuch) | wartet; nach `claimStunden` neuer Versuch, nach `maxVersuche` → `fehler` |
| `spaeter` | Modell für Franks Zugang noch nicht nutzbar | neuer Versuch nach `spaeterStunden`, bei jeder weiteren Meldung doppelt so lange, höchstens `spaeterMaxStunden` (1, 2, 4, 7, 7 … Tage) |
| `erledigt` | eingebaut, `reste` sauber oder begründet | nichts |
| `fehler` / `uebersprungen` | dauerhaft gescheitert bzw. von Frank nicht gewollt | Karte „aktuell“ mit Hinweis; `zuruecksetzen` gibt es wieder frei |
| `frei` | Launcher-Start gescheitert | neuer Start, der Versuchszähler bleibt |

Jeder Anspruch trägt eine Kennung (`anspruch`); der Auftrag gibt sie der Sitzung mit, und `melden --anspruch <kennung>`
lehnt unbekannte Schlüssel und fremde (neuere) Ansprüche ab. Der Auftrag enthält nie freien Katalogtext (models.dev ist
gemeinschaftsgepflegt): Namen bildet das Skript selbst aus Familie und Version, Kennungen werden auf sichere Zeichen gekürzt.

## Befehle

```
python -X utf8 Werkzeuge/ki-modelle/ki_modelle.py pruefen|status|starten [--json] [--ohne-holen]
python -X utf8 Werkzeuge/ki-modelle/ki_modelle.py melden --schluessel openai__astra__6.4 --ergebnis erledigt|spaeter|fehler [--grund …]
python -X utf8 Werkzeuge/ki-modelle/ki_modelle.py freigeben|zuruecksetzen --schluessel …
```

Am Mac `python3` statt `python -X utf8` (läuft mit dem Systempython 3.9). Die letzte Zeile
`KI_MODELLE_STATUS=aktuell|neu|laeuft|blockiert|gestartet|unbekannt|fehler` fasst zusammen; die Karten lesen das
JSON aus der Datei in `KI_MODELLE_JSON`.

## Verlauf

`verlauf.log` im Zustandsordner (`%LOCALAPPDATA%\KiModelle`, am Mac `~/Library/Application Support/KiModelle`) hält jeden Fehlschlag in
einer Zeile mit Ursache fest (Quelle, HTTP-Code oder Ausnahme, git-Meldung, Dauer) und jeden Schritt über 5 s. Über 1 MB fällt die
ältere Hälfte weg.

## Tests

`python -X utf8 Werkzeuge/ki-modelle/test_ki_modelle.py` – ohne Netz und ohne git (Testschalter `KI_MODELLE_SIM`,
`KI_MODELLE_KATALOG`, `KI_MODELLE_MODELS`).
