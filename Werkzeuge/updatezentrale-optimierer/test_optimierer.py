#!/usr/bin/env python3
"""Tests des UpdateZentrale-Optimierers ohne Netz und ohne git: Buch als Datei (UZOPT_SIM), gefälschte models.json."""
import datetime as dt
import io
import json
import os
import shutil
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

SIM = Path(tempfile.mkdtemp(prefix="uzopt-test-"))
os.environ["UZOPT_SIM"] = str(SIM)
os.environ.pop("UZOPT_HOST", None)
MODELS = SIM / "models.json"
MODELS.write_text(json.dumps([{"ProviderId": "anthropic", "Models": [{"Slug": "claude-opus-5-6[1m]", "IsHidden": False}]}]), encoding="utf-8")
os.environ["UZOPT_MODELS"] = str(MODELS)
os.environ["UZOPT_JSON"] = str(SIM / "ausgabe.json")
sys.path.insert(0, str(Path(__file__).resolve().parent))
import optimierer as uz  # noqa: E402


def vor(stunden=0) -> str:
    return (dt.datetime.now().astimezone() - dt.timedelta(hours=stunden)).isoformat(timespec="seconds")


class Optimierer(unittest.TestCase):
    def setUp(self):
        shutil.rmtree(SIM / "daten", ignore_errors=True)
        self.echt = uz.socket.gethostname
        uz.socket.gethostname = lambda: "Mac.lan"
        uz._HOST = "MacBook-Air-von-Frank"  # der stabile LocalHostName

    def tearDown(self):
        uz.socket.gethostname = self.echt
        uz._HOST = ""

    def buch(self, stand):
        (SIM / "daten").mkdir(exist_ok=True)
        (SIM / "daten" / "stand.json").write_text(json.dumps(stand), encoding="utf-8")

    def lauf(self, *argv) -> int:
        with redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
            return uz.main(list(argv))

    def test_netzwechsel_zwischen_starten_und_melden_schliesst_den_eigenen_anspruch(self):
        self.assertEqual(self.lauf("starten"), 0)
        self.assertEqual(uz.stand_lesen()["host"], "MacBook-Air-von-Frank")
        uz.socket.gethostname = lambda: "MacBook-Air-von-Frank.fritz.box"  # anderes WLAN, anderer DHCP-Name
        self.assertEqual(self.lauf("melden", "--ergebnis", "erledigt", "--zusammenfassung", "x"), 0)
        self.assertEqual(uz.stand_lesen()["status"], "erledigt")

    def test_alter_anspruch_unter_gethostname_gilt_als_eigener(self):
        self.buch({"status": "in_arbeit", "zeit": vor(1), "host": "Mac.lan", "versuch": 1})
        self.assertEqual(self.lauf("melden", "--ergebnis", "erledigt", "--zusammenfassung", "x"), 0)
        self.assertEqual(uz.stand_lesen()["status"], "erledigt")

    def test_fremder_anspruch_bleibt_stehen(self):
        self.buch({"status": "in_arbeit", "zeit": vor(1), "host": "Power-PC", "versuch": 1})
        self.assertEqual(self.lauf("melden", "--ergebnis", "fehler", "--grund", "x"), 1)
        self.assertEqual(self.lauf("freigeben", "--grund", "x"), 0)
        self.assertEqual((uz.stand_lesen()["status"], uz.stand_lesen()["host"]), ("in_arbeit", "Power-PC"))

    def test_gleichzeitiger_anspruch_des_konsolidierers_gewinnt_nur_einmal(self):
        # Beide Karten im selben Sammellauf: Beim ersten Blick ist das andere Buch noch frei, beim Schreiben nicht mehr.
        blicke = []

        def andere():
            blicke.append(1)
            return "" if len(blicke) == 1 else "Der Flaschenhals-Konsolidierer auf HP"
        echt, uz.anderer_lauf = uz.anderer_lauf, andere
        try:
            self.assertEqual(self.lauf("starten"), 0)
        finally:
            uz.anderer_lauf = echt
        self.assertNotEqual(uz.stand_lesen().get("status"), "in_arbeit")
        self.assertFalse(json.loads((SIM / "ausgabe.json").read_text(encoding="utf-8"))["gestartet"]["ok"])

    def test_naechste_pruefung_beginnt_beim_stand_des_anspruchs(self):
        # Was andere während des Laufs pushen, muss der nächste Lauf sehen.
        os.environ["UZOPT_COMMIT"] = "aaaaaaaaa"
        try:
            self.lauf("starten")
            os.environ["UZOPT_COMMIT"] = "bbbbbbbbb"
            self.assertEqual(self.lauf("melden", "--ergebnis", "erledigt", "--zusammenfassung", "x"), 0)
        finally:
            del os.environ["UZOPT_COMMIT"]
        letzte = uz.stand_lesen()["letztePruefung"]
        self.assertEqual(letzte["commit"], "aaaaaaaaa")
        self.assertIn("aaaaaaaaa..origin/main", uz.aenderungs_befehl(letzte))

    def test_auftrag_ist_vollstaendig_ersetzt(self):
        text = uz.auftrag_text("claude-opus-5-6[1m]", {})
        self.assertNotIn("{{", text)
        self.assertNotRegex(text, r"(?i)advisor|berater")  # Frank, 22.12.2026: kein Berater mehr


if __name__ == "__main__":
    try:
        unittest.main()
    finally:
        shutil.rmtree(SIM, ignore_errors=True)
