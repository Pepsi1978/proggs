# Govee-Geräte in eigene Systeme integrieren (Stand 02.12.2026)

Versions-Anker: Govee Home Android 7.5.12, Govee H6022 FW 1.00.10/HW 3.05.01; Quellen-Stand Dezember 2026. Markierung: [offiziell] Govee-Doku, [extern] Community, [gemessen] eigener Test.

## Transportwege
- BLE [gemessen]: Dienst 00010203-0405-0607-0809-0a0b0c0d1910, schreiben 2b11 (ohne Antwort), Meldungen 2b10. 20-Byte-Rahmen, XOR-Prüfsumme über Byte 0..18 (Klartext). V1-Verschlüsselung siehe Bug-Almanach B1.
- LAN-API [offiziell]: Multicast 239.255.255.250:4001 `scan`, Antwort Port 4002, Befehle 4003 (turn, brightness, colorwc, devStatus); pro Gerät „LAN Control“ in der App einschalten. https://app-h5.govee.com/user-manual/wlan-guide
- Platform-API v2 [offiziell]: https://developer.govee.com (Key per App; Limits 2/s je Gerät, 12/s je Konto; H6022 gelistet). Keine Timer-Capability.
- Inoffizielle App-API/AWS-IoT [extern]: `ptReal` reicht base64-BLE-Rahmen durch; Login mit 2FA, nicht für Google-Konten.

## Protokoll H6022 [gemessen]
| Zweck | Klartext |
|---|---|
| an/aus | 33 01 01 / 33 01 00 |
| Helligkeit | 33 04 01..64 |
| Farbe | 33 05 0D R G B 00 00 00 00 00 |
| Weißton | 33 05 0D 00 00 00 Khi Klo Rw Gw Bw (2700–6500 K) |
| Szene | a3-Mehrpaket aus scenceParam (41→58 5A, 00→04), dann 33 05 04 lo hi |
| Musik | 33 05 13 <39 energetisch, 38 Rhythmus, 54 Spektrum, 63 Rollen, 55, 33, 64, 65> <0..100> |
| Status | aa 01 (an), aa 04 (Helligkeit), aa 05 01 (Modus), aa 06 (FW), aa 0f (Segmente) |
| Meldungen | ee 30 01 <an>, ee 11 <0 = WLAN ok> |
| WLAN setzen | a1 11 00 <n> 00 … / a1 11 <i> <16 B> / a1 11 ff; Nutzlast len+SSID, len+PW, Laufmodus 0, UTC-Stunden, IoT-Version 0, Minuten |

## Architektur (Jarvis, umgesetzt 1.8.989)
- Eine Zentrale je Lampe: Handy zuerst, sonst Mac-Brücke über Relay (`/geraet/govee` → `/pc/mac-befehl` → `jarvis_govee.py`); nie beide zugleich.
- Live-Regler: Verbindung halten, nur jüngsten Wunsch senden (CONFLATED), Keepalive in Pausen, Ende → endgültig setzen.
- Wecklicht: Startzeit aus Genialer Wecker (+Versatz), Rampe 1 %→100 %, 2700→4500 K; am Mac als ganze Rampe in einem Prozess.
- Umkreis-Aus beim Verlassen über den Mac (Handy außer Reichweite).
- Quellen: teh-hippo/ha-govee-led-ble #622/#707, AlgoClaw/Govee model_specific_parameters.json, lasswellt/govee-homeassistant, bwp91/homebridge-govee.
