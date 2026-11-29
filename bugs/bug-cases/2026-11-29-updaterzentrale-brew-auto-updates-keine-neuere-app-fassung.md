# Updater-Zentrale macOS: Android-Studio-Update „nicht verifiziert“, brew meldet „no newer app version was detected“ (29.11.2026)

> Behoben in Updater-Zentrale macOS 1.0.64.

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
  (`ueberspringtSelbstUpdater`), folgt sofort `brew install --cask --force <cask>`. Das installiert die Cask-Version
  über die App, aus dem Cache, falls `brew fetch` sie schon geladen hat.
- Windows (UpdateZentrale) nutzt winget, nicht brew: dort gibt es diese Fehlerart nicht, kein Mitziehen nötig.

## Dateien

- `UpdaterZentrale-macOS/UpdaterZentrale/Providers/BrewAktualisierer.swift`
