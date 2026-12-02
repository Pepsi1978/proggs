# Govee-Integration – Kurzcheck (Stand 02.12.2026, Govee Home 7.5.12, H6022)
- Reihenfolge der Wege: BLE (lokal, kein WLAN nötig) → LAN-API (UDP 4001/4002/4003) → offizielle Platform-API (Key, 2 req/s je Gerät).
- Vor dem ersten Befehl Flag-Byte prüfen; 0x40 = V1-Handshake (E7 01/02, „MakingLifeSmarte“, AES-ECB + RC4).
- Erfolg nur an entschlüsselter Antwort (aa 01/aa 04/aa 05 01) messen, nie an der ATT-Quittung.
- Befehle H6022: an 33 01 01, Helligkeit 33 04 <1..100>, Farbe 33 05 0D R G B 00 00 00 00 00, Weiß 33 05 0D 00 00 00 Khi Klo …, Szene a3-Mehrpaket + 33 05 04 <Code LE>, Musik 33 05 13 <Modus> <Empf.>.
- Szenenkatalog ohne Login: app2.govee.com/appsku/v1/light-effect-libraries?sku=<SKU> (Header AppVersion).
- Wecklicht selbst als Rampe (alle ~10 s Helligkeit/Kelvin), Govee ignoriert Übergangszeiten.
- Code: Jarvis/govee/*.kt, Jarvis/werkzeuge/pc-bruecke/jarvis_govee.py.
Volltext: best-practices/peripherie/govee.md
