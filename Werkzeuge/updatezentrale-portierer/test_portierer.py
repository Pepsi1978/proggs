#!/usr/bin/env python3
"""Tests des UpdateZentrale-Portierers ohne Netz: Buch als Datei (UZPORT_SIM), Kandidaten und frühere Ports aus der Umgebung."""
import io
import json
import os
import shutil
import sys
import tempfile
import time
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

SIM = Path(tempfile.mkdtemp(prefix="uzport-test-"))
os.environ["UZPORT_SIM"] = str(SIM)
os.environ["UZPORT_HOST"] = "testrechner"
MODELS = SIM / "models.json"
MODELS.write_text(json.dumps([{"ProviderId": "anthropic", "Models": [{"Slug": "claude-opus-5-6[1m]", "IsHidden": False}]}]), encoding="utf-8")
os.environ["UZPORT_MODELS"] = str(MODELS)
os.environ["UZPORT_JSON"] = str(SIM / "ausgabe.json")
sys.path.insert(0, str(Path(__file__).resolve().parent))
import portierer as up  # noqa: E402

KANDIDAT = [{"commit": "aaaaaaaaa", "zeit": int(time.time()) - 7200, "betreff": "UpdaterZentrale-macOS (1.0.1): neuer Knopf"}]


class Portierer(unittest.TestCase):
    def setUp(self):
        shutil.rmtree(SIM / "daten", ignore_errors=True)
        os.environ["UZPORT_KANDIDATEN"] = json.dumps(KANDIDAT)
        os.environ.pop("UZPORT_SCHON_PORTIERT", None)

    def auftrag(self, richtung="mac-nach-windows") -> str:
        with redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
            self.assertEqual(up.main(["starten", "--richtung", richtung]), 0)
        d = json.loads((SIM / "ausgabe.json").read_text(encoding="utf-8"))
        self.assertTrue(d["gestartet"]["ok"], d["gestartet"]["text"])
        return Path(d["gestartet"]["auftrag"]).read_text(encoding="utf-8")

    def test_auftrag_nennt_ports_frueherer_sitzungen_ohne_meldung(self):
        os.environ["UZPORT_SCHON_PORTIERT"] = json.dumps([{"commit": "bbbbbbbbb", "zeit": int(time.time()),
                                                           "betreff": "UpdateZentrale (1.3.143): Fernsteuerung (Portierung von macOS)"}])
        text = self.auftrag()
        self.assertIn("SCHON PORTIERT", text)
        self.assertIn("bbbbbbbbb", text)
        self.assertNotIn("{{", text)

    def test_ohne_fruehere_ports_kein_abschnitt(self):
        for richtung in up.RICHTUNGEN:
            with self.subTest(richtung):
                shutil.rmtree(SIM / "daten", ignore_errors=True)
                text = self.auftrag(richtung)
                self.assertNotIn("SCHON PORTIERT", text)
                self.assertIn("stand.json", text)
                self.assertNotRegex(text, r"(?i)advisor|berater")  # Frank, 22.12.2026: kein Berater mehr
                self.assertNotIn("{{", text)


if __name__ == "__main__":
    try:
        unittest.main()
    finally:
        shutil.rmtree(SIM, ignore_errors=True)
