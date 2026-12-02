# Govee-Lampen ohne App: Bug-Almanach (Stand 02.12.2026)

Versions-Anker: Govee Home Android 7.5.12 (Modul pact_h6020), Govee H6022 Table Lamp 2 FW 1.00.10 / HW 3.05.01, bleak (macOS), Android 16.

## B1 Klartext wird quittiert, aber ignoriert
- Symptom: write_gatt_char auf …2b11 klappt, Lampe reagiert nicht, keine Antwort auf aa-Abfragen, Trennung nach ~10 s.
- Ursache: Firmware nimmt nur verschlüsselte Rahmen (Flag-Bit 0x40 im ersten Herstellerdatenbyte, Company 0x8843 → Rohbytes 43 88 EC 00 02 01 01).
- Fix: V1-Sitzung: Notify auf 2b10, `E7 01`+17 Zufallsbytes+XOR mit Schlüssel `MakingLifeSmarte` (AES-128-ECB Byte 0..15, RC4 Byte 16..19), Antwort Byte 2..17 = Sitzungsschlüssel, `E7 02` senden; danach jeder Rahmen mit Sitzungsschlüssel. Am Gerät bestätigt 02.12.2026.
- Quellen (extern): https://github.com/teh-hippo/ha-govee-led-ble/issues/392 , https://github.com/dwyschka/govee-h7140-ble , https://github.com/damient/govee-toolkit/pull/15

## B2 Fehlende 2b12 heißt nicht Klartext
- lasswellt `async_supports_encryption` prüft nur 2b12 (GCM-v2); V1-Geräte ohne 2b12 werden falsch als Klartext behandelt. Erkennung über das Flag-Byte.
- Quelle: https://raw.githubusercontent.com/lasswellt/govee-homeassistant/main/custom_components/govee/api/ble_crypto.py

## B3 Leerlauf-Trennung
- Ohne Verkehr trennt die Lampe nach ~10 s (HCI 0x13). Keepalive `aa 01` alle 2 s, ebenfalls verschlüsselt.

## B4 Eine Zentrale
- Govee-App, Mac-Skript und Handy können nicht gleichzeitig verbunden sein; parallele Läufe gegenseitig beenden, nie Handy und Mac zugleich schalten.

## B5 Weißton
- `33 05 0D FF FF FF <K> …` setzt 6500 K unabhängig vom Kelvin-Wert; richtig `33 05 0D 00 00 00 <K hi> <K lo> <Weiß-RGB>` (Weiß-RGB beliebig, Lampe rechnet selbst). Am Gerät gemessen.

## B6 WLAN-Einrichtung hängt („Warten auf WLAN-Verbindung“)
- Fall 02.12.2026: Lampen-MAC 98:17:3C:75:BF:16 stand mit Notiz „Kaffee“ auf der MAC-Sperrliste des Tenda 5G03 (Verwechslung bei einem Netzscan). Lampe meldet per BLE `ee 11 01` (fehlgeschlagen) bzw. `ee 11 00` (verbunden).
- Diagnose ohne App: WLAN-Daten per BLE senden (Mehrpaket `a1 11 00 <n>`, `a1 11 <i> <16 B>`, `a1 11 ff`; Nutzlast len+SSID, len+Passwort, `00 01 00 00`) und `ee 11` abwarten; Gegentest im Gästenetz.
- Leerzeichen/Punkt im SSID und WiFi 6 (ax) waren NICHT die Ursache.

## B7 Inoffizielle App-API
- Login `app2.govee.com/account/rest/account/v2/login` verlangt seit 03/2026 E-Mail-2FA (Status 454); Google-Login-Konten haben kein Passwort. Offizieller API-Key (App → Profil → Einstellungen) ist der saubere Cloud-Weg.
- Quellen: https://github.com/wez/govee2mqtt/issues/531 , homebridge-govee v11.41.0

## B8 LAN Control H6022
- Ein Nutzer meldet unbedienbare H6022 nach Einschalten von LAN Control (offen): https://github.com/wez/govee2mqtt/issues/518 ; LAN-Szenen brauchen Präfix 41→585a (PR #716).
