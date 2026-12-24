# Bug-Almanach: adb über WLAN (Wireless debugging, tcpip 5555, mDNS)

Stand: 23.09.2026 · Anker: platform-tools/adb 37.0.0 (Windows 11 26200), Android 17 (SDK 37, Samsung SM-F971B, One UI), UpdateStation 1.0.11
Gegenseite: `best-practices/android/adb-wlan-debugging.md` · Werkzeug: `Werkzeuge/adb-wlan/`
Quelle der Einträge: eigene Messungen am Gerät (23.09.2026) + Sonnet-5-Recherche (6 Researcher).

## 1. Nach PC-Neustart / kill-server ist das Handy weg
- **Symptom:** `adb devices` leer, obwohl Handy im WLAN und gepaart; `adb mdns services` zeigt `_adb-tls-connect`.
- **Ursache:** Der adb-Server merkt sich keine `adb connect`-Geräte. mDNS-Auto-Connect ist rein ereignisgesteuert (EndpointCreated/Updated) und greift bei schon laufend beworbenen Diensten nach Serverstart nicht zuverlässig – auch nicht mit `ADB_MDNS_AUTO_CONNECT=adb-tls-connect` (selbst gemessen). Ab 37.0.0 ist `libadbmdns` statt openscreen das Standard-Backend.
- **Versionen:** alle; gemessen mit 37.0.0.
- **Fix:** Wachhund, der aktiv `adb mdns services` abfragt und verbindet (`adb-wlan.ps1 -Leise`, Aufgabe `adb-wlan-wachhund`). Diagnose: `ADB_TRACE=mdns`. `ADB_MDNS_OPENSCREEN` wirkt seit platform-tools 37.0.1 (Juli 2026) nicht mehr, das openscreen-Backend ist entfernt (Nachtrag 02.11.2026, https://developer.android.com/tools/releases/platform-tools, nicht selbst gemessen).
- **Quelle:** https://android.googlesource.com/platform/packages/modules/adb/+/HEAD/client/transport_mdns.cpp · https://developer.android.com/tools/releases/platform-tools (offiziell)

## 2. Tote WLAN-Verbindung steht weiter als `device`
- **Symptom:** `adb devices` meldet `device`, Befehle hängen; ein Wachhund, der nur den Status liest, repariert nie.
- **Ursache:** TCP-Transport hat kein Trenn-Signal wie USB; adb erkennt den Abriss erst bei einem fehlschlagenden Befehl.
- **Fix:** Lebenszeichen mit Zeitlimit (`shell getprop ro.serialno`, 8 s), tote Einträge `adb disconnect`.
- **Quelle:** eigene Beobachtung; https://dev.to/hiyoyok/wi-fi-adb-lies-to-you-the-silent-disconnect-problem-no-one-talks-about-ii3 (extern)

## 3. Unterschiedliche adb-Versionen reißen alle WLAN-Verbindungen ab
- **Symptom:** "adb server version (X) doesn't match this client (Y); killing..." – danach alle `IP:port`-Geräte weg.
- **Ursache:** Ein Client anderer Version beendet den Server auf Port 5037; der neue Server kennt die TCP-Geräte nicht. Hier: winget-adb, SDK-adb (Gradle), scrcpy-adb.
- **Fix:** Eine adb für alles: SDK-platform-tools vorn im Benutzer-PATH, Benutzervariable `ADB` → SDK-adb (scrcpy), Skripte wählen fest `$env:ADB` → SDK → PATH; Android Studio: "ADB server lifecycle management" → "Use existing manually managed server".
- **Quelle:** https://github.com/Genymobile/scrcpy/issues/2856 · https://raw.githubusercontent.com/Genymobile/scrcpy/master/FAQ.md · https://issuetracker.google.com/issues/256232162

## 4. Port 5555 nach Handy-Neustart weg
- **Symptom:** `IP:5555` nicht erreichbar, TLS-Dienst ggf. schon.
- **Ursache:** `adb tcpip` gilt nur bis zum nächsten adbd-Neustart; `persist.adb.tcp.port` ohne Root nicht setzbar.
- **Fix:** Über die gepaarte TLS-Verbindung `adb -s <tls> tcpip 5555` (ohne Kabel, getestet), danach bis 12 s auf 5555 warten. TLS-Port wechselt dabei – nie speichern.
- **Quelle:** https://developer.android.com/tools/adb (offiziell) · https://xdaforums.com/t/how-to-make-adb-listen-to-tcpip-5555-after-reboot.1825359/

## 5. Debugging über WLAN nach Neustart aus
- **Symptom:** Nach Handy-Neustart kein `_adb-tls-connect` mehr.
- **Ursache:** Zustand in `AdbDebuggingManager` nur im RAM (by design); Android 17 „adb Wi-Fi 2.0“ schaltet in vertrauten Netzen (SSID+BSSID) wieder ein, ältere Versionen nicht.
- **Fix:** UpdateStation (WRITE_SECURE_SETTINGS per `pm grant`) setzt `adb_wifi_enabled=1` per WorkManager-Aufgabe mit Netzbedingung.
- **Quelle:** https://github.com/GrapheneOS/os-issue-tracker/issues/5807 · https://www.androidauthority.com/android-wireless-adb-auto-reconnect-3624945/

## 6. `adb_wifi_enabled=1` wird sofort wieder 0
- **Symptom:** App setzt den Wert beim Boot, kurz danach ist er 0.
- **Ursache:** Ohne WLAN-Verbindung mit IP setzt das Framework den Wert binnen ~1 s zurück; BOOT_COMPLETED kommt meist vor dem WLAN.
- **Fix:** Erst bei WLAN mit IPv4 schreiben, nach 3 s nachlesen, bei 0 begrenzt wiederholen (WorkManager `Result.retry()`, max. 5).
- **Quelle:** eigene Analyse + https://github.com/mouldybread/adb-auto-enable (extern)

## 7. PendingIntent-NetworkCallback verschwindet nach 5 s (Android 17, Samsung)
- **Symptom:** `registerNetworkCallback(request, PendingIntent)` erscheint in `dumpsys connectivity`, wird ~5 s nach Prozessstart RELEASEd; gleichzeitig Log "Destroyed live tcp sockets for uids".
- **Ursache:** Hängt mit dem Cached-Apps-Freezer (Android 14+) zusammen; genauer Mechanismus nicht belegt.
- **Fix:** Keinen NetworkCallback als Dauer-Trigger verwenden – WorkManager mit Netzbedingung.
- **Quelle:** eigene Messung 23.09.2026; https://source.android.com/docs/core/perf/cached-apps-freezer (offiziell, Kontext)

## 8. Endlosschleife durch Neu-Anmelden im Empfänger
- **Symptom:** ~760 Anmeldungen/s, App 57 % CPU, system_server 183 %.
- **Ursache:** Anmeldung eines Netz-Callbacks bei bestehendem Netz löst sofort den Empfänger aus; meldet der sich neu an → Schleife.
- **Fix:** Nie aus dem ausgelösten Empfänger heraus neu anmelden/planen; nur aus `Application.onCreate`. Nach Einbau immer CPU per `top` prüfen.
- **Quelle:** eigene Messung 23.09.2026

## 9. `unregisterNetworkCallback(pi)` vor `register` löscht die neue Anmeldung
- **Symptom:** REGISTER, 13 ms später RELEASE derselben ID.
- **Ursache:** Das Lösen wird asynchron verarbeitet und kommt nach dem Anmelden an.
- **Fix:** Nicht vorher lösen – gleiche PendingIntent ersetzt die alte Anmeldung ohnehin.
- **Quelle:** eigene Messung 23.09.2026

## 10. Autorisierung läuft nach 7 Tagen ab
- **Symptom:** Nach Urlaub `unauthorized`, Kabel + Tippen nötig.
- **Ursache:** `adb_allowed_connection_time` = 7 Tage; betrifft vermutlich auch WLAN-Verbindungen.
- **Fix:** Entwickleroption „ADB-Autorisierungstimeout deaktivieren“ (ab Android 12). Skript meldet `unauthorized` gezielt.
- **Quelle:** https://developer.android.com/tools/adb (offiziell)

## 11. Gerätesuche scheitert im fremden Netz
- **Symptom:** `adb mdns services` leer, kein Verbinden möglich.
- **Ursache:** Client-/AP-Isolation, Gäste-WLAN, blockiertes Multicast (UDP 5353); Windows-Firewall-Regel fehlt für die benutzte adb.exe.
- **Fix:** Anderes Netz oder Mesh-VPN (Tailscale/ZeroTier) mit fester IP; Firewall-Regel für die SDK-adb prüfen.
- **Quelle:** https://tailscale.com/compare/zerotier · https://keystoneintegration.us/blog/multicast-mdns-igmp-home-network/ (extern)

## 12. Logcat über WLAN/Tunnel hängt bis zum Zeitlimit (Exit 144)
- **Symptom:** `adb logcat -d | grep …` über den Tunnel endet nach Minuten im Zeitlimit; kein einziger Treffer kommt an.
- **Ursache 1:** Der ganze Puffer (main/system/crash, oft zig MB) wird übertragen und erst am Rechner gefiltert.
- **Ursache 2:** `logcat -T '<zeit>'` ohne `-d` beendet sich auf diesem Gerät nicht, sondern wartet auf neue Zeilen.
- **Ursache 3 (Exit 144):** `pkill -f "logcat -d"` traf auch die eigene Shell, deren Befehlszeile das Muster enthielt.
- **Fix:** Immer `Werkzeuge/logcat/logcat-lesen.sh` nutzen: filtert auf dem Handy (Zeitfenster, `--pid`, Tags, Muster, `tail`), immer mit `-d`, harte Zeitgrenze, Statuszeile `LOGCAT_STATUS`. Antwort in unter 1 s statt Zeitlimit. Hintergrundaufgaben nur mit TaskStop beenden, nie `pkill -f` mit einem Muster, das in der eigenen Befehlszeile steht.
- **Quelle:** eigene Messung 05.11.2026 (Fold 8 über 10.8.0.7:5555)

## 13. Zweites Gerät am Kabel verdrängt das Handy (Tablet angesteckt, Handy „nicht das gemerkte Handy“)
- **Symptom:** Nach dem Anstecken des Tablets trennt der Wachhund das Handy (`… ist nicht das gemerkte Handy – getrennt`), verbindet stattdessen das Tablet, und jedes Skript, das „das erste Netzgerät“ nimmt, trifft das Tablet.
- **Ursache:** `adb-wlan` merkte sich die Seriennummer des Geräts am Kabel als „unser Handy“ (`~/.adb-wlan-serial`); jedes angesteckte Gerät überschrieb sie.
- **Fix:** Feste Zuordnung in `Werkzeuge/adb-wlan/geraete.json` (handy, tablet, je Seriennummer und Tunnel-Adresse). `adb-wlan` läuft je Gerät (`-Geraet handy|tablet|alle`, Wachhund mit `alle`), eigene Merkdateien je Gerät; `jarvis-install -Ziel`, `logcat-lesen --geraet`, `handy.py` (`HANDY_GERAET`), `apk-update` und `logbuch-holen -Ziel` wählen über `getprop ro.serialno`. Nie „das erste Gerät aus adb devices“ nehmen.
- **Quelle:** eigene Messung 10.11.2026 (Fold 8 R3GL7073MLM, Tab S9 R52W800205N)

## 14. `unauthorized`, aber keine Freigabe-Abfrage am Gerät (Rechner nie freigegeben)
- **Symptom:** Tablet im WLAN erreichbar, Port 5555 offen, `adb connect` → „failed to authenticate“, `unauthorized`; „ADB-Autorisierungstimeout deaktivieren“ ist an, Auto Blocker aus. Neu verbinden lässt keine Abfrage erscheinen, auch nicht bei entsperrtem Bildschirm.
- **Ursache:** Das Gerät wurde von einem anderen Rechner eingerichtet (Tab S9 vom Mac) und hat den Schlüssel dieses Rechners nie gespeichert; über WLAN fragt es neue Rechner nicht nach. Kein Ablauf, kein Netzproblem.
- **Fix (30 Sekunden, nicht lange suchen):** Frank sofort um den Kopplungscode bitten (Entwickleroptionen › Drahtloses Debugging › Gerät mit Kopplungscode koppeln). Port per `adb mdns services` (`_adb-tls-pairing._tcp`), dann `adb pair <ip>:<port> <code>`. Danach ist der Rechner dauerhaft freigegeben, auch für Port 5555. Jarvis Mac OS liest Kopplungscodes bewusst nicht aus (Sicherheitsgrenze): nicht darüber versuchen.
- **Quelle:** eigene Messung 19.11.2026 (Windows-PC ↔ Tab S9 R52W800205N)

## 15. `grep` auf `dumpsys bluetooth_manager` findet nichts (macOS)
- **Symptom:** `adb shell dumpsys bluetooth_manager | grep …` bleibt leer, obwohl der Text drinsteht; die ersten Aufrufe klappen scheinbar zufällig.
- **Ursache:** Der Dump enthält Binärzeichen; BSD-grep behandelt ihn dann als Binärdatei und gibt nichts aus.
- **Fix:** `adb exec-out dumpsys bluetooth_manager > <scratchpad>/bt.txt` und `LC_ALL=C grep -a …` darauf. Profilereignisse: `grep -a "connection state changed"`.
- **Quelle:** eigene Messung 20.11.2026 (Fold 8, Anker-Auftrag CG73F)

## 16. Nach `svc wifi enable` meldet `-s 10.8.0.7:5555` „device not found“
- **Symptom:** WLAN am Handy per Tunnel eingeschaltet; ein späterer Lauf von `adb-wlan`/`jarvis-install` hängt das Handy unter seiner WLAN-Adresse (`192.168.0.x:5555`) an, der Tunnel-Eintrag verschwindet, `svc wifi disable` über 10.8.0.7 geht ins Leere.
- **Fix:** Vor dem Zurückschalten `adb devices` lesen, die Adresse per `getprop ro.serialno` gegen `geraete.json` prüfen und darüber schalten; danach `adb disconnect <WLAN-Adresse>`, `adb connect 10.8.0.7:5555`.
- **Quelle:** eigene Messung 20.11.2026 (Fold 8, Tenda-Auftrag ECU4X)

## 17. `Network.networkHandle` wiederholt sich nach jedem Neustart
- **Symptom:** Nach Neustart oder Kaltstart bleibt „Debugging über WLAN“ aus, obwohl das Gerät im WLAN ist; UpdateStation meldet nichts. Im Tunnel: `Connection refused`, TLS-Suche findet keinen Port (Fold 8 und Tab S9, 01.12.2026).
- **Ursache:** `networkHandle` = `(netId << 32) | 0xCAFED00D`, und netIds beginnen nach jedem Boot wieder bei 100. UpdateStation merkte sich das „schon bediente“ WLAN nur per Handle → nach dem Neustart bekam das WLAN dieselbe Kennung (gemessen: 441492361229 = netId 102 vor und nach dem Neustart) und wurde übersprungen.
- **Fix:** Kennung mit `Settings.Global.BOOT_COUNT` koppeln („Bootzähler:Handle“, UpdateStation 1.0.40). Gegenprobe: nach `adb reboot` war der Mac nach ~1 min ohne Zutun wieder verbunden.
- **Grenze bleibt:** Nur Mobilfunk nach einem Neustart → kein adbd-Port offen, auch nicht im Tunnel. Einmal irgendein WLAN ist Pflicht (ohne Root kein `persist.adb.tcp.port`).
- **Quelle:** eigene Messung 01.12.2026 · AOSP `Network.getNetworkHandle()`

## 18. Wachhund trennt den Tunnel mitten in einer Installation
- **Symptom:** `adb -s 10.8.0.8:5555 install` bricht ab mit „device '10.8.0.8:5555' not found“.
- **Ursache:** Der Wachhund sieht das Gerät im Heim-WLAN (mDNS), steigt auf die direkte Adresse um und trennt die Tunnelverbindung.
- **Fix:** Unmittelbar vor der Installation die Adresse aus `adb devices` neu lesen; bei diesem Fehler über die WLAN-Adresse wiederholen.

## 19. Mac: Voll-VPN (Windscribe) sperrt Heimnetz und Tunnel

- **Symptom:** Handy und Tablet beide weg, auch `10.8.0.1` und der Router antworten nicht, das Internet geht. `netstat -rn -f inet` zeigt `0/1` über ein `utun`.
- **Weg ohne Eingriff ins VPN (24.12.2026, beide Geräte):** `scp -i ~/SK/second-brain/id_ed25519 <apk> root@168.231.83.205:/tmp/x.apk` (35 s für 144 MB), `chmod 644`, dann per ssh `su - jarvis -c "bash ~/proggs/Werkzeuge/jarvis-install/jarvis-install.sh /tmp/x.apk --ziel handy"` (bzw. `tablet`, gleichzeitig möglich), danach die Datei dort löschen.
- **Dauerhaft:** Frank kann in Windscribe den LAN-Verkehr erlauben oder die Firewall abschalten; nie selbst umstellen.
