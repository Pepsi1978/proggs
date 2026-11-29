# Updater-Zentrale macOS: Android-Studio-Update „nicht verifiziert“, brew meldet „no newer app version was detected“ (29.11.2026)

> Behoben in Updater-Zentrale macOS 1.0.65 (1.0.64 mit unwirksamem `install --force`).

## Symptom

Das Cask bot `2026.2.2.11,rabbit2-patch3` an, installiert war `2026.2.2.10,rabbit2-patch2` (über Homebrew).
`brew upgrade --cask android-studio` endete mit Exit 0 und nur dieser Zeile:

```
Warning: Not upgrading android-studio, no newer app version was detected
```

Der Stand blieb 2026.2.2.10, die Zentrale meldete „Nicht verifiziert – dasselbe Update wird weiter angeboten“.

## Ursache

- Homebrew 7 (`cask/upgrade.rb`, `Cask#auto_updates_bundle_outdated?`) behandelt Casks mit `auto_updates true`
  bei einem ausdrücklich genannten Cask besonders: Es aktualisiert nur, wenn die Bundle-Version der installierten
  App älter aussieht als die des Casks. Sonst nimmt es an, die App habe sich selbst aktualisiert, und überspringt.
- Die Info.plist von Android Studio nennt für alle Patch-Stände eines Release dieselbe Kurzversion („2026.2“).
  brew kann den Patch-Stand daraus nicht ablesen und hält die App für aktuell. `--greedy` ändert daran nichts.
- Betroffen ist die ganze Fehlerart: jedes `auto_updates`-Cask, dessen Bundle-Version gröber ist als die Cask-Version.

## Vorbeugung

- `BrewAktualisierer.aktualisierenOhneNacharbeit`: Meldet `brew upgrade --cask` „no newer app version was detected“
  (`ueberspringtSelbstUpdater`), folgt sofort `brew reinstall --cask <cask>`. Das installiert die aktuelle
  Cask-Version ohne Bundle-Vergleich, aus dem Cache, falls `brew fetch` sie schon geladen hat. Einstellungen
  bleiben, `zap` läuft nicht.
- Falle: `brew install --cask --force <cask>` hilft NICHT. `cmd/install.rb` schickt installierte Casks durch
  `Cask::Upgrade.outdated_casks` und überspringt mit derselben Warnung (in 1.0.64 erst so eingebaut, in 1.0.65
  auf `reinstall` korrigiert). Auch `HOMEBREW_UPGRADE_AUTO_UPDATES_CASKS` und `--greedy` umgehen den Bundle-Vergleich nicht.
- Downgrade-Schutz (`appNachBrewGeaendert`): Für brew heißt die Warnung „die App hat sich selbst aktualisiert“.
  Ist die Info.plist der App jünger als `Caskroom/<cask>/.metadata/INSTALL_RECEIPT.json` (brew verschiebt die App
  unverändert aus dem DMG, ein Selbst-Update schreibt sie neu), läuft kein reinstall, sondern eine klare Fehlermeldung.
- Überspringt auch der Ersatzlauf, gibt es eine Fehlermeldung statt „Update installiert“; das Protokoll enthält beide Läufe.
- Nachgeprüft 29.11.2026: `brew reinstall --cask android-studio` brachte 2026.2.2.11 (Build 2622.17032966).
- Windows (UpdateZentrale) nutzt winget, nicht brew: dort gibt es diese Fehlerart nicht, kein Mitziehen nötig.

## Dateien

- `UpdaterZentrale-macOS/UpdaterZentrale/Providers/BrewAktualisierer.swift`
