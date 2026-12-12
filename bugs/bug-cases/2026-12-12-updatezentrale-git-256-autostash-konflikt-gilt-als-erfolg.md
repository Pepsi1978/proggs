# UpdateZentrale: kollidierender Autostash galt mit git 2.56 als gelungenes Vorspulen (12.12.2026)

> Behoben in UpdateZentrale (Windows) mit dem Optimierer-Lauf vom 12.12.2026. macOS hat denselben Fehler
> (`UpdaterZentrale-macOS/UpdaterZentrale/Services/RepoAbgleich.swift`, `stashKonflikt = "safe in the stash"`) und
> zieht nach, sobald der Mac baut (offener Punkt im Bericht `Werkzeuge/updatezentrale-optimierer/berichte/2026-12-12-Power-PC.md`).

## Symptom

Der Test `RepoVorspulenTests.Kollidierender_Autostash_gilt_als_Fehler_und_nennt_den_Stash` war rot (Exit 0 statt Fehler).
Im echten Betrieb: Ein Repo-Skript-Update (OpenLauncher, TVO, CVO, UpdateZentrale) spult `~/proggs` per
`git merge --ff-only --autostash @{u}` vor. Hat eine parallele Sitzung eine Datei geändert, die die neuen Commits auch
ändern, meldet die Zentrale „Repo ist auf dem Stand von origin“. In der Datei stehen danach Konfliktmarker, die Arbeit
der anderen Sitzung liegt nur noch im Stash.

## Ursache

- git bis 2.55 schrieb bei einem kollidierenden Autostash „Applying autostash resulted in conflicts. Your changes are
  safe in the stash.“; die Zentrale erkannte den Konflikt nur am Text „safe in the stash“.
- git 2.56 schreibt stattdessen „Your local changes are stashed, however applying them resulted in conflicts …“
  (umgebrochen) und endet weiter mit Exit 0. Damit fiel die Erkennung still weg.
- Grundfehler davor: Der Autostash lief überhaupt auf fremde, kollidierende Arbeit; auch mit erkanntem Konflikt blieben
  Marker in der Datei.

## Behebung (Windows)

- Vor dem Autostash: Schnittmenge aus `git diff --name-only HEAD @{u}` und `git diff --name-only HEAD` (ohne
  Laufzeitdateien). Ist sie nicht leer, wird nicht vorgespult und nichts gestasht („nichts angefasst“).
- Konflikterkennung nach dem Autostash über die offenen Konfliktdateien (`git diff --name-only --diff-filter=U`), nicht
  über den Text; als Zusatz die Merkmale „safe in the stash“ und „resulted in conflicts“ (beide git-Fassungen).
- Laufzeitdatei mit vollem Pfad `OpenLauncher/models.json` (wie am Mac); kollidiert nur sie, gewinnt der lokale Stand,
  der Stash wird verworfen und das Vorspulen gilt als gelungen.

## Vorbeugung / Erkennen

Nie den Erfolg eines git-Befehls an seinem englischen Freitext festmachen: Zustand nachfragen (Konfliktdateien, `stash
list`, `rev-parse`). Tests mit echtem git (`RepoVorspulenTests`) fangen solche Textwechsel bei jedem git-Update ab,
wenn sie auch tatsächlich laufen: Ein roter Test, der „schon vorher scheiterte“, ist ein Befund, kein Rauschen.
