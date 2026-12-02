# Govee (BLE, LAN, Cloud) – Kurzcheck (Stand 02.12.2026, Govee Home 7.5.12, H6022 FW 1.00.10)
- B1 Klartext-Befehle werden quittiert, aber ignoriert (Flag 0x40 im Herstellerbyte, z. B. 0x43): V1-Handshake E7 01/E7 02 nötig.
- B2 „Keine 2b12-Characteristic = Klartext“ ist falsch (H6022/H6097/H61F5 sind V1 ohne 2b12).
- B3 Lampe trennt nach ~10 s ohne Verkehr; Keepalive aa 01 alle 2 s (verschlüsselt).
- B4 Nur eine BLE-Zentrale: Govee-App oder eigenes Skript hält die Lampe besetzt.
- B5 Weißton mit RGB FFFFFF wird zu 6500 K; RGB 00 00 00 + Kelvin senden.
- B6 WLAN-Einrichtung hängt bei „Warten auf WLAN“: Router-MAC-Filter prüfen (Lampe stand fälschlich auf der Sperrliste); Lampe meldet ee 11 01/00.
- B7 Inoffizielle App-API: seit 03/2026 E-Mail-2FA (Status 454), kein Google-Login-Weg.
- B8 LAN Control bei H6022 laut Issue #518 teils Ursache für unbedienbare Lampe.
Volltext: bugs/peripherie/govee.md
