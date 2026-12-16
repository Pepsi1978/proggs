# UpdateZentrale: Zeitstempel „modified:“ einer liegengebliebenen Notiz blockierte jedes Update (15.12.2026)

> Behoben in UpdateZentrale (Windows) und UpdaterZentrale-macOS (ungebaut, Mac baut nach).

## Symptom

Selbst-Update der UpdateZentrale (Art `reposkript`) schlug wiederholt fehl:
„Das Repo ließ sich nicht vorspulen (lokale Änderungen stehen im Konflikt mit den neuen Commits – nichts angefasst).
Das Update-Skript wurde nicht gestartet.“ Genannt war
`OpenLauncher/Profiles/ClaudeCode/minimal/projects/C--Users-barwa-proggs/memory/dieser-rechner-installationswege.md`.
Jeder neue Versuch scheiterte gleich: Die Ursache räumt sich nie von selbst weg.

## Ursache

- Claude-Sitzungen schreiben Gedächtnisnotizen ins Repo und committen sie oft nicht. Jede Notiz trägt im Frontmatter
  `modified: <Zeit>`, das bei jedem Schreiben neu gesetzt wird.
- Hier lag eine lokale Änderung vom 23.10.2026 unbemerkt im Arbeitsbaum. Ein Commit vom 14.12.2026 (anderer Rechner)
  änderte dieselbe Notiz: Rumpf an anderer Stelle, aber ebenfalls die Zeile `modified:`.
- Die Vorhersage vor dem Autostash (`git stash create` + `git merge-tree --merge-base=HEAD <stash> @{u}`, eingebaut am
  12.12.2026) meldete deshalb zu Recht einen Konflikt, und die Zentrale verweigerte das Vorspulen (Schutz vor
  Konfliktmarkern in fremder Arbeit). Inhaltlich gab es keinen echten Konflikt, nur den Zeitstempel.
- Die Änderungszeiten der Dateien helfen nicht beim Erkennen liegengebliebener Arbeit: Ein `stash pop` setzt sie für
  alle lokal geänderten Dateien auf denselben Zeitpunkt.

## Behebung

- `RepoAbgleich.VorspulenAsync` (Windows) bzw. `RepoAbgleich.vorspulen` (macOS): Nennt die Vorhersage kollidierende
  `.md`-Dateien, wird in ihnen nur die erste `modified:`-Zeile des führenden Frontmatters auf den Wert aus `HEAD`
  gesetzt. Danach läuft die Vorhersage erneut:
  - Kein Konflikt mehr: Es wird normal mit Autostash vorgespult. Der übrige lokale Inhalt bleibt im Arbeitsbaum, die
    Notiz trägt den eingehenden Zeitstempel.
  - Weiter Konflikt: Die angeglichenen Dateien bekommen ihre genauen Bytes zurück (nur wenn sie inzwischen niemand
    geschrieben hat), und es bleibt bei „nichts angefasst“.
- macOS hatte die Vorhersage per `merge-tree` noch gar nicht (offener Punkt vom 12.12.2026). Sie ist jetzt mitportiert,
  ebenso die Stash-Konflikterkennung für git 2.56 („resulted in conflicts“). Ein git ohne `--merge-base` (älteres Apple-git)
  liefert keine Vorhersage, dann gilt das alte Verhalten.
- Härtung nach dem Review (1.3.153 / macOS 1.0.88): Die Vorhersage trennt „kann nicht sagen“ (null) von „sauber“; ohne
  Beweis bekommen die Dateien ihre Bytes zurück. Strenges UTF-8 (sonst U+FFFD statt Umlaut), Schreiben ohne Abbruch-Token
  mit Wiederherstellung im finally, `-c core.quotePath=false` bei merge-tree, und von HEAD nur die Stempelzeile per
  `git grep -h -m 1` statt `git show` (jede Befehlsausgabe landet im Diagnoseprotokoll).
- Tests: `RepoVorspulenTests.Kollidiert_nur_der_modified_Stempel_einer_Notiz_spult_es_vor_und_behaelt_den_Inhalt` und
  `Echter_Inhaltskonflikt_neben_dem_Stempel_bleibt_abgelehnt_und_die_Datei_unveraendert`.

## Einmalige Reparatur am 15.12.2026

Notiz gesichert, lokale `modified:`-Zeile auf den HEAD-Wert gesetzt, Vorhersage erneut (Exit 0), dann
`git merge --ff-only --autostash @{u}`: keine Konfliktdateien, Stash-Liste unverändert, beide Inhalte in der Notiz.

## Vorbeugung / Erkennen

- Eine Verweigerung „lokale Änderungen stehen im Konflikt“, die bei jedem Lauf gleich wiederkommt, ist fast immer
  liegengebliebene Arbeit, keine laufende Sitzung. Zuerst `git merge-tree` ungefiltert fahren und den Konflikt ansehen.
- Rein technische Konfliktzeilen (Zeitstempel, Laufzeitdateien) gezielt auflösen, statt den ganzen Schutz zu lockern.
- Größere, allgemeine Lösung (offen): Die eigenen Werkzeuge aus einem sauberen origin-Schnappschuss bauen statt aus dem
  geteilten Arbeitsbaum. Dann blockiert fremde lokale Arbeit kein Update mehr.

## Nachtrag 16.12.2026: zweiter Rechner, alter Bau

- Derselbe Fehler kam am 16.12.2026 auf dem Windows-Rechner „barwa“ (Sammellauf, Selbst-Update) erneut: dort lag seit
  01.11.2026 eine eigene uncommittete Ergänzung derselben Notiz, wieder kollidierte nur `modified:`.
- Der Fix (1.3.152/1.3.153) war schon in der Quelle, installiert war aber noch 1.3.130. **Ein Selbst-Update kann einen
  Fehler in seinem eigenen Vorspulen nicht selbst ausliefern**: Der alte Bau verweigert das Vorspulen, das Update-Skript
  startet nie, der neue Bau mit dem Fix entsteht nie.
- Weg heraus: Fix-Sitzung repariert den Arbeitsbaum einmal von Hand (Notiz sichern, auschecken, `git pull --rebase
  --autostash`, Inhalt in die eingehende Fassung einarbeiten, committen) und baut die Zentrale per
  `update-zentrale.ps1` neu.
- Erkennen: Bei wiederkehrender Verweigerung zuerst im Protokoll „gebaut: X | Quelle: Y“ vergleichen. Liegt der Fix
  zwischen X und Y, ist kein neuer Code nötig, nur Handreparatur und Neubau.
- Vorbeugung: Gedächtnisnotizen nach dem Schreiben committen; liegengebliebene Notiz hier mit committet.
