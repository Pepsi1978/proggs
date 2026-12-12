# UpdateZentrale: `bun upgrade` scheiterte an geerbtem PSModulePath, und die WinGet-Verknüpfung galt als „leer“ (12.12.2026)

> Behoben in UpdateZentrale (Windows) 1.3.139. macOS ist nicht betroffen: Windows PowerShell 5.1 gibt es dort nicht,
> und `attributesOfItem` liefert bei einem Symlink die Größe des Links (nie 0); ein kaputter Link fällt schon bei
> `fileExists` als „fehlt“ auf.

## Symptom

Sammellauf, Karte Bun: „Bun ist nach dem Update unvollständig (…\WinGet\Links\bun.exe ist leer) – bitte neu
installieren. Vorheriger Befund: Endete mit Code 1.“ Im Protokoll von `bun.exe upgrade`:

```
Für "ExtractToDirectory" und die folgende Argumenteanzahl kann keine Überladung gefunden werden: "3".
In C:\program files\powershell\7\Modules\Microsoft.PowerShell.Archive\Microsoft.PowerShell.Archive.psm1:1162
error: Failed to verify Bun (code: ENOENT)
```

Bun 1.4.4 lief danach unverändert weiter; nichts war kaputt.

## Ursache (zwei Fehler)

1. **PSModulePath-Leck.** `update-zentrale.ps1` startet die App aus pwsh 7, die App erbt dessen `PSModulePath`
   (pwsh-7-Modulordner vorn). `bun upgrade` entpackt unter Windows mit `powershell.exe` (5.1) und `Expand-Archive`.
   PowerShell 5.1 lädt dann das Archive-Modul von pwsh 7, das eine .NET-Core-Überladung von
   `ZipFileExtensions.ExtractToDirectory` mit 3 Argumenten aufruft, die es in .NET Framework nicht gibt.
   Trifft jedes Werkzeug, das aus einem pwsh-7-Kind heraus Windows PowerShell startet.
2. **Symlink-Länge.** `WinGet\Links\*.exe` sind symbolische Links; `FileInfo.Length` eines Links ist immer 0.
   `Programmpruefung.Vollstaendig` hielt damit jedes portable WinGet-Programm nach einem gescheiterten Update für leer
   und verlangte eine Neuinstallation.

## Vorbeugung

- `Kommandozeile.FrischeUmgebung` setzt für jeden Kindprozess `PSModulePath` auf den Registry-Wert (Benutzer, sonst
  Maschine), wie ihn ein frisch gestartetes Programm sieht; ohne Wert wird die Variable entfernt, dann baut jede
  PowerShell ihre eigene Vorgabe. Gilt für alle Update-Wege, nicht nur Bun.
- `Programmpruefung` folgt Symlinks (`ResolveLinkTarget(true)`) und misst das Ziel; ein Link ins Leere heißt „fehlt“.

## Merksatz

Umgebung, die eine Shell setzt (PSModulePath, JAVA_HOME, PATH), nie an Updater weiterreichen; Dateigrößen nur am
aufgelösten Ziel prüfen.
