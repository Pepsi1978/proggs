"""Steuert Franks Govee-Lampen (Schlafzimmerlampe Govee H6022, Bluetooth-Name „Govee_H6022_…“) direkt per Bluetooth, ohne Govee-App.

Protokoll aus Govee Home 7.5.12 (Modul pact_h6020) nachgebaut: Die Lampe nimmt nur verschlüsselte Frames an (Flag 0x40 in den Herstellerdaten).
Ablauf je Verbindung: Notify auf …2b10, Handshake E7 01 (Antwort enthält den Sitzungsschlüssel in Byte 2..17) und E7 02, beide mit dem App-Schlüssel
„MakingLifeSmarte“; danach jeder 20-Byte-Frame mit dem Sitzungsschlüssel: Byte 0..15 AES-128-ECB, Byte 16..19 RC4. Die XOR-Prüfsumme (Byte 19)
gehört zum Klartext. Ohne Verkehr trennt die Lampe nach etwa 10 s, deshalb Keepalive „aa 01“ alle 2 s, solange eine Rampe läuft.

Das Handy baut die Klartext-Frames (govee/GoveeProtokoll.kt) und schickt sie über den Relay (POST /geraet/govee → GET /pc/mac-befehl):
  {"name": "Govee_H6022", "frames": ["330101…", …], "rampe": [{"nach": 9.0, "frames": [...]}, …], "lesen": true}
„nach“ = Sekunden ab Start der Rampe. Ausgabe (stdout, eine JSON-Zeile):
  {"ok": true, "gesehen": true, "an": true, "hell": 80, "modus": "0dffa307", "rssi": -77}

Aufruf:  python jarvis_govee.py '<auftrag als JSON>'
         python jarvis_govee.py an | aus | zustand          zum Ausprobieren am Rechner
Plattformneutral (bleak + cryptography): läuft am Mac (Brücke) und unter Windows.
"""

import asyncio
import json
import secrets
import sys
import time

if sys.platform == "win32":
    sys.coinit_flags = 0  # bleak unter Windows braucht MTA, sonst kommen WinRT-Rückmeldungen nie an

from bleak import BleakClient, BleakScanner
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

SCHREIB = "00010203-0405-0607-0809-0a0b0c0d2b11"
MELDE = "00010203-0405-0607-0809-0a0b0c0d2b10"
APP_SCHLUESSEL = b"MakingLifeSmarte"
SUCHE_S = 10.0


def _rc4(daten: bytes, schluessel: bytes) -> bytes:
    s = list(range(256))
    j = 0
    for i in range(256):
        j = (j + s[i] + schluessel[i % len(schluessel)]) & 0xFF
        s[i], s[j] = s[j], s[i]
    i = j = 0
    aus = bytearray()
    for v in daten:
        i = (i + 1) & 0xFF
        j = (j + s[i]) & 0xFF
        s[i], s[j] = s[j], s[i]
        aus.append(v ^ s[(s[i] + s[j]) & 0xFF])
    return bytes(aus)


def verschluesseln(frame: bytes, schluessel: bytes) -> bytes:
    e = Cipher(algorithms.AES(schluessel), modes.ECB()).encryptor()
    return e.update(frame[:16]) + e.finalize() + _rc4(frame[16:], schluessel)


def entschluesseln(frame: bytes, schluessel: bytes) -> bytes:
    d = Cipher(algorithms.AES(schluessel), modes.ECB()).decryptor()
    return d.update(frame[:16]) + d.finalize() + _rc4(frame[16:], schluessel)


def frame(*werte: int, zufall: bool = False) -> bytes:
    rumpf = bytes(werte) + (secrets.token_bytes(19 - len(werte)) if zufall else bytes(19 - len(werte)))
    x = 0
    for v in rumpf:
        x ^= v
    return rumpf + bytes([x])


class Sitzung:
    def __init__(self, client: BleakClient):
        self.c = client
        self.q: asyncio.Queue = asyncio.Queue()
        self.schluessel = APP_SCHLUESSEL
        self.zustand = {}

    def _melde(self, _, daten):
        roh = bytes(daten)
        if len(roh) < 3:
            return  # zu kurz für einen Govee-Rahmen
        try:
            klar = entschluesseln(roh, self.schluessel) if len(roh) == 20 else roh
        except Exception:
            return
        # ee 30 01 xx = Lampe meldet an/aus von sich aus
        if klar[:3] == b"\xee\x30\x01":
            self.zustand["an"] = klar[3] == 1
        self.q.put_nowait(klar)

    async def oeffnen(self) -> None:
        await self.c.start_notify(MELDE, self._melde)
        await self.c.write_gatt_char(SCHREIB, verschluesseln(frame(0xE7, 0x01, zufall=True), APP_SCHLUESSEL), response=False)
        antwort = await asyncio.wait_for(self.q.get(), 5)
        if antwort[:2] != b"\xe7\x01":
            raise RuntimeError("Handshake: unerwartete Antwort " + antwort.hex())
        sitzung = antwort[2:18]
        await self.c.write_gatt_char(SCHREIB, verschluesseln(frame(0xE7, 0x02, zufall=True), APP_SCHLUESSEL), response=False)
        try:
            await asyncio.wait_for(self.q.get(), 3)
        except asyncio.TimeoutError:
            pass
        self.schluessel = sitzung

    async def senden(self, roh: bytes) -> None:
        await self.c.write_gatt_char(SCHREIB, verschluesseln(roh, self.schluessel), response=False)

    async def fragen(self, *werte: int):
        while not self.q.empty():
            self.q.get_nowait()
        await self.senden(frame(*werte))
        ende = time.monotonic() + 2
        while time.monotonic() < ende:
            try:
                a = await asyncio.wait_for(self.q.get(), max(0.05, ende - time.monotonic()))
            except asyncio.TimeoutError:
                return None
            if len(a) >= 3 and a[0] == 0xAA and a[1] == werte[1]:
                return a
        return None


async def ausfuehren(auftrag: dict) -> dict:
    name = auftrag.get("name") or "Govee_H6022"
    staerke = {}

    def passt(geraet, werbung):
        n = werbung.local_name or geraet.name or ""
        if n.startswith(name):
            staerke["rssi"] = werbung.rssi
            return True
        return False

    geraet = await BleakScanner.find_device_by_filter(passt, timeout=SUCHE_S)
    if geraet is None:
        return {"ok": False, "gesehen": False, "fehler": "Lampe nicht in Reichweite"}
    letzter_fehler = ""
    beginn = time.monotonic()  # Rampenzeit zählt ab dem ersten Versuch, auch nach einem Abbruch
    for versuch in range(2):
        try:
            async with BleakClient(geraet, timeout=12.0) as client:
                s = Sitzung(client)
                await s.oeffnen()
                if not (auftrag.get("rampe") and versuch > 0):
                    for hexwert in auftrag.get("frames") or []:
                        await s.senden(bytes.fromhex(hexwert))
                        await asyncio.sleep(0.06)
                rampe = auftrag.get("rampe") or []
                if rampe and versuch > 0:
                    # Nach einem Abbruch: zuletzt fällige Stufe sofort setzen, dann ab der nächsten weiter (nicht wieder bei 1 %).
                    verstrichen = time.monotonic() - beginn
                    faellig = [r for r in rampe if float(r.get("nach", 0)) <= verstrichen]
                    if faellig:
                        for hexwert in faellig[-1].get("frames") or []:
                            await s.senden(bytes.fromhex(hexwert))
                            await asyncio.sleep(0.06)
                    rampe = [r for r in rampe if float(r.get("nach", 0)) > verstrichen]
                if rampe:
                    naechster_puls = time.monotonic() + 2
                    for schritt in rampe:
                        ziel = beginn + float(schritt.get("nach", 0))
                        while time.monotonic() < ziel:
                            await asyncio.sleep(min(0.5, max(0.0, ziel - time.monotonic())))
                            if time.monotonic() >= naechster_puls:
                                await s.senden(frame(0xAA, 0x01))
                                naechster_puls = time.monotonic() + 2
                        for hexwert in schritt.get("frames") or []:
                            await s.senden(bytes.fromhex(hexwert))
                            await asyncio.sleep(0.06)
                        naechster_puls = time.monotonic() + 2
                ergebnis = {"ok": True, "gesehen": True, "rssi": staerke.get("rssi")}
                if auftrag.get("lesen", True):
                    await asyncio.sleep(0.3)
                    a = await s.fragen(0xAA, 0x01)
                    if a is not None:
                        ergebnis["an"] = a[2] == 1
                    a = await s.fragen(0xAA, 0x04)
                    if a is not None:
                        ergebnis["hell"] = a[2]
                    a = await s.fragen(0xAA, 0x05, 0x01)
                    if a is not None:
                        ergebnis["modus"] = a[2:9].hex()
                if "an" not in ergebnis and "an" in s.zustand:
                    ergebnis["an"] = s.zustand["an"]
                return ergebnis
        except Exception as fehler:
            letzter_fehler = str(fehler)[:200]
            print(f"Versuch {versuch + 1}: {letzter_fehler}", file=sys.stderr)
            await asyncio.sleep(1.0)
    return {"ok": False, "gesehen": True, "rssi": staerke.get("rssi"), "fehler": letzter_fehler or "Verbindung gescheitert"}


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    arg = sys.argv[1]
    if arg in ("an", "aus"):
        auftrag = {"frames": [frame(0x33, 0x01, 1 if arg == "an" else 0).hex()]}
    elif arg == "zustand":
        auftrag = {"frames": []}
    else:
        auftrag = json.loads(arg)
    print(json.dumps(asyncio.run(ausfuehren(auftrag)), ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
