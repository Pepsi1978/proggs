# OpenLauncher-Update: „Launcher über die geplante Aufgabe nicht gestartet“, weil der Laptop auf Akku lief (05.12.2026)

> Behoben in OpenLauncher 1.24.136 (`OpenLauncher/update-launcher.ps1`). macOS nicht betroffen (kein Aufgabenplaner, `update-launcher.sh` startet direkt).

## Symptom

Sammellauf der UpdateZentrale am 05.12.2026, 04:36 (mit Administratorrechten). `update-launcher.ps1`: Klick auf Ja, Release-Build grün (1.24.135), danach Exit 1:
`Der aktualisierte Launcher wurde ueber die geplante Aufgabe (ohne Admin-Rechte) nicht gestartet.`
Gebaut war die neue Fassung, es lief aber kein OpenLauncher mehr. Am 05.11.2026 lief derselbe Weg fehlerfrei.

## Ursache

- Läuft das Skript erhöht, startet es den Launcher bewusst über eine einmalige geplante Aufgabe mit `RunLevel Limited`, damit TVO/CVO in die CLI einfügen dürfen (UIPI).
- `Register-ScheduledTask` ohne `-Settings` übernimmt die Windows-Standards: **„Nur starten, wenn an Netzstrom“** (`DisallowStartIfOnBatteries`), „bei Akkubetrieb beenden“ und 72 h Laufzeitgrenze.
- Der Laptop war um 04:32 aus dem Standby aufgeklappt worden (Kernel-Power 507, „Lid“), das Netzteil kam erst um 04:40 (Kernel-Power 105, `AcOnline=true`). Um 04:37 lief er also auf Akku, und der Aufgabenplaner verweigerte den Start still. Nach 10 s Warten warf das Skript.

## Vorbeugung (ganze Fehlerart: Aufgabenplaner startet die einmalige Aufgabe nicht)

1. Die Aufgabe bekommt eigene Einstellungen: `New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -ExecutionTimeLimit 0`.
2. Startet sie trotzdem nichts, liest das Skript `LastTaskResult` (fürs Protokoll) und startet die Exe über `explorer.exe` (läuft ohne Admin-Rechte, keine geerbte Pipe). Erst wenn auch das scheitert, endet es mit Exit 1 und nennt `LastTaskResult`.

## Merksatz

Jede per PowerShell registrierte geplante Aufgabe braucht `-Settings` mit `-AllowStartIfOnBatteries -DontStopIfGoingOnBatteries`. Sonst startet sie auf einem Laptop im Akkubetrieb nie, ohne Fehlermeldung. Die übrigen `Register-ScheduledTask`-Aufrufe im Repo setzen das schon (Stand 05.12.2026).
