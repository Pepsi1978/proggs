#!/usr/bin/env python3
"""Tests des Flaschenhals-Konsolidierers ohne Netz und ohne git: Buch als Datei (FLASCHENHALS_SIM), gefälschte models.json."""
import datetime as dt
import io
import json
import os
import shutil
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

SIM = Path(tempfile.mkdtemp(prefix="flaschenhals-test-"))
os.environ["FLASCHENHALS_SIM"] = str(SIM)
os.environ["FLASCHENHALS_HOST"] = "testrechner"
MODELS = SIM / "models.json"
MODELS.write_text(json.dumps([{"ProviderId": "anthropic", "Models": [
    {"Slug": "claude-opus-5-6[1m]", "DisplayName": "Claude Opus 5.6", "IsHidden": False},
    {"Slug": "claude-opus-6[1m]", "DisplayName": "Claude Opus 6", "IsHidden": True},
    {"Slug": "claude-fable-5-2[1m]", "DisplayName": "Claude Fable 5.2", "IsHidden": False}]}]), encoding="utf-8")
os.environ["FLASCHENHALS_MODELS"] = str(MODELS)
sys.path.insert(0, str(Path(__file__).resolve().parent))
import konsolidierer as fk  # noqa: E402


def vor(tage=0, stunden=0) -> str:
    return (dt.datetime.now().astimezone() - dt.timedelta(days=tage, hours=stunden)).isoformat(timespec="seconds")


class Konsolidierer(unittest.TestCase):
    def setUp(self):
        shutil.rmtree(SIM / "daten", ignore_errors=True)
        self.json = SIM / "ausgabe.json"
        os.environ["FLASCHENHALS_JSON"] = str(self.json)

    def buch(self, stand):
        (SIM / "daten").mkdir(exist_ok=True)
        (SIM / "daten" / "stand.json").write_text(json.dumps(stand), encoding="utf-8")

    def lauf(self, *argv) -> dict:
        with redirect_stdout(io.StringIO()):
            self.assertEqual(fk.main(list(argv)), 0)
        return json.loads(self.json.read_text(encoding="utf-8")) if self.json.exists() else {}

    def test_nie_konsolidiert_ist_faellig(self):
        d = fk.lage({})
        self.assertEqual(d["zustand"], "faellig")
        self.assertIn("Noch nie", d["text"])
        self.assertEqual(d["fingerabdruck"], "nie|-|-")

    def test_innerhalb_der_woche_aktuell_mit_naechstem_termin(self):
        d = fk.lage({"status": "erledigt", "zeit": vor(3), "letzteKonsolidierung": {"zeit": vor(3), "host": "POWERPC"}})
        self.assertEqual(d["zustand"], "aktuell")
        self.assertIn("POWERPC", d["text"])
        self.assertIn("nächste ab", d["text"])

    def test_ueberfaellig_nach_pause_des_rechners(self):
        d = fk.lage({"status": "erledigt", "letzteKonsolidierung": {"zeit": vor(11), "host": "MAC"}})
        self.assertEqual(d["zustand"], "faellig")
        self.assertIn("4 Tage überfällig", d["text"])

    def test_offline_nie_faellig_sondern_unbekannt(self):
        self.assertEqual(fk.lage({}, online=False)["zustand"], "unbekannt")

    def test_frischer_anspruch_laeuft_alter_verfaellt(self):
        self.assertEqual(fk.lage({"status": "in_arbeit", "zeit": vor(stunden=1), "host": "HP"})["zustand"], "laeuft")
        self.assertEqual(fk.lage({"status": "in_arbeit", "zeit": vor(stunden=13), "host": "HP"})["zustand"], "faellig")

    def test_fehler_pausiert_einen_tag(self):
        self.assertEqual(fk.lage({"status": "fehler", "zeit": vor(stunden=2)})["zustand"], "blockiert")
        self.assertEqual(fk.lage({"status": "fehler", "zeit": vor(stunden=25)})["zustand"], "faellig")

    def test_starten_beansprucht_mit_neuestem_sichtbarem_opus_und_effort_aus_konfig(self):
        d = self.lauf("starten")
        g = d["gestartet"]
        self.assertTrue(g["ok"])
        self.assertEqual(g["modell"], "claude-opus-5-6[1m]")  # Opus 6 ist ausgeblendet
        self.assertEqual((g["profil"], g["modus"], g["effort"]), ("minimal", "schnell", "high"))
        text = Path(g["auftrag"]).read_text(encoding="utf-8")
        self.assertIn("REVIEW: Ja, Standard", text)
        self.assertIn("/code-review high --max-findings 20", text)
        self.assertIn("TABLET: nein", text)
        self.assertNotRegex(text, r"(?i)advisor|berater")  # Frank, 22.12.2026: kein Berater mehr
        self.assertNotIn("{{", text)
        self.assertEqual(json.loads((SIM / "daten" / "stand.json").read_text(encoding="utf-8"))["status"], "in_arbeit")
        # Zweiter Start (anderer Rechner) läuft ins Leere.
        self.json.unlink()
        self.assertFalse(self.lauf("starten")["gestartet"]["ok"])

    def test_nicht_faellig_startet_nichts(self):
        self.buch({"status": "erledigt", "letzteKonsolidierung": {"zeit": vor(1), "host": "MAC"}})
        self.assertFalse(self.lauf("starten")["gestartet"]["ok"])

    def test_melden_erledigt_macht_aktuell_und_aendert_fingerabdruck(self):
        self.lauf("starten")
        vorher = fk.lage(fk.stand_lesen())["fingerabdruck"]
        with redirect_stdout(io.StringIO()):
            self.assertEqual(fk.main(["melden", "--ergebnis", "erledigt", "--zusammenfassung", "12 geprüft, 3 zurückgenommen"]), 0)
        d = fk.lage(fk.stand_lesen())
        self.assertEqual(d["zustand"], "aktuell")
        self.assertNotEqual(d["fingerabdruck"], vorher)
        self.assertIn("3 zurückgenommen", " ".join(d["zeilen"]))

    def test_freigeben_macht_wieder_faellig_ohne_versuch_zu_zaehlen(self):
        self.lauf("starten")
        with redirect_stdout(io.StringIO()):
            fk.main(["freigeben", "--grund", "OpenLauncher fehlt"])
        stand = fk.stand_lesen()
        self.assertEqual(stand["versuch"], 0)
        self.assertEqual(fk.lage(stand)["zustand"], "faellig")

    def test_fingerabdruck_bewegt_sich_schon_beim_anspruch(self):
        vorher = fk.lage(fk.stand_lesen())["fingerabdruck"]
        self.lauf("starten")
        self.assertNotEqual(fk.lage(fk.stand_lesen())["fingerabdruck"], vorher)

    def test_push_zeitueberschreitung_die_doch_ankam_zaehlt_als_gewonnen(self):
        echt = fk.stand_schreiben

        def schreiben(bauen, nachricht):  # Runde 1 schreibt, meldet aber Zeitüberschreitung; Runde 2 sieht den eigenen Stand
            erst = bauen(fk.stand_lesen())
            self.assertIsInstance(erst, dict)
            self.buch(erst)
            zweit = bauen(fk.stand_lesen())
            self.assertEqual(zweit, erst)
            return True, "unverändert"
        fk.stand_schreiben = schreiben
        try:
            self.assertTrue(self.lauf("starten")["gestartet"]["ok"])
        finally:
            fk.stand_schreiben = echt

    def test_verspaetete_fehlermeldung_ueberschreibt_keinen_fremden_anspruch(self):
        self.buch({"status": "in_arbeit", "zeit": vor(stunden=1), "host": "MAC", "versuch": 1})
        with redirect_stdout(io.StringIO()):
            self.assertEqual(fk.main(["melden", "--ergebnis", "fehler", "--grund", "alte Sitzung"]), 1)
        self.assertEqual(fk.stand_lesen()["status"], "in_arbeit")
        self.assertEqual(fk.stand_lesen()["host"], "MAC")

    def test_eigene_meldung_bei_eigenem_anspruch_geht_durch(self):
        self.buch({"status": "in_arbeit", "zeit": vor(stunden=1), "host": "testrechner", "versuch": 1})
        with redirect_stdout(io.StringIO()):
            self.assertEqual(fk.main(["melden", "--ergebnis", "fehler", "--grund", "x"]), 0)
        self.assertEqual(fk.stand_lesen()["status"], "fehler")

    def test_laufender_optimierer_verhindert_den_start(self):
        os.environ["FLASCHENHALS_OPTIMIERER_HOST"] = "HP"
        try:
            d = self.lauf("starten")
        finally:
            del os.environ["FLASCHENHALS_OPTIMIERER_HOST"]
        self.assertFalse(d["gestartet"]["ok"])
        self.assertIn("Optimierer", d["gestartet"]["text"])
        self.assertNotEqual(fk.stand_lesen().get("status"), "in_arbeit")

    def test_gleichzeitiger_anspruch_des_optimierers_gewinnt_nur_einmal(self):
        blicke = []

        def andere():  # beim ersten Blick frei, beim Schreiben hat der andere schon beansprucht
            blicke.append(1)
            return "" if len(blicke) == 1 else "Der UpdateZentrale-Optimierer auf HP"
        echt, fk.anderer_lauf = fk.anderer_lauf, andere
        try:
            d = self.lauf("starten")
        finally:
            fk.anderer_lauf = echt
        self.assertFalse(d["gestartet"]["ok"])
        self.assertNotEqual(fk.stand_lesen().get("status"), "in_arbeit")

    def test_laufender_portierer_verhindert_den_start(self):
        os.environ["FLASCHENHALS_PORTIERER_HOST"] = "HP (mac-nach-windows)"
        try:
            d = self.lauf("starten")
        finally:
            del os.environ["FLASCHENHALS_PORTIERER_HOST"]
        self.assertFalse(d["gestartet"]["ok"])
        self.assertIn("Portierer", d["gestartet"]["text"])
        self.assertNotEqual(fk.stand_lesen().get("status"), "in_arbeit")

    def test_ref_sperre_beim_holen_ist_nicht_offline(self):
        echt, schlaf, sim, rufe = fk.git, fk.time.sleep, fk.SIM, []

        def git(*a, **k):
            rufe.append(a)
            if len(rufe) == 1:
                raise RuntimeError("cannot lock ref 'refs/remotes/origin/main'")
            return ""
        fk.git, fk.time.sleep, fk.SIM = git, lambda s: None, ""
        try:
            self.assertTrue(fk.holen())
        finally:
            fk.git, fk.time.sleep, fk.SIM = echt, schlaf, sim
        self.assertEqual(len(rufe), 2)

    def test_fremden_anspruch_nie_freigeben(self):
        self.buch({"status": "in_arbeit", "zeit": vor(stunden=1), "host": "MAC", "versuch": 1})
        with redirect_stdout(io.StringIO()):
            self.assertEqual(fk.main(["freigeben", "--grund", "x"]), 0)
        self.assertEqual(fk.stand_lesen()["host"], "MAC")
        self.assertEqual(fk.stand_lesen()["status"], "in_arbeit")

    def test_pause_ueberschreibt_keine_inzwischen_gemeldete_konsolidierung(self):
        alt = {"status": "in_arbeit", "zeit": vor(stunden=13), "host": "HP", "versuch": 2}
        gemeldet = {**alt, "status": "erledigt", "zeit": vor(stunden=0), "letzteKonsolidierung": {"zeit": vor(), "host": "HP"}}
        echt = fk.stand_lesen
        aufrufe = []

        def lesen():  # erster Blick: verfallener Anspruch; beim Schreiben ist schon die Meldung da
            aufrufe.append(1)
            return alt if len(aufrufe) == 1 else gemeldet
        fk.stand_lesen = lesen
        try:
            self.buch(gemeldet)
            self.assertFalse(self.lauf("starten")["gestartet"]["ok"])
        finally:
            fk.stand_lesen = echt
        self.assertIn("letzteKonsolidierung", fk.stand_lesen())
        self.assertEqual(fk.stand_lesen()["status"], "erledigt")

    def test_hoeheres_sichtbares_opus_wird_genommen_datumsslugs_nicht(self):
        alt = MODELS.read_text(encoding="utf-8")
        try:
            MODELS.write_text(json.dumps([{"ProviderId": "anthropic", "Models": [
                {"Slug": "claude-opus-4-20250514", "IsHidden": False},
                {"Slug": "claude-opus-5-6[1m]", "IsHidden": False},
                {"Slug": "claude-opus-6[1m]", "IsHidden": False}]},
                {"ProviderId": "openrouter", "Models": [{"Slug": "anthropic/claude-opus-9", "IsHidden": False}]}]), encoding="utf-8")
            self.assertEqual(fk.sitzungs_modell(), "claude-opus-6[1m]")
        finally:
            MODELS.write_text(alt, encoding="utf-8")

    def test_zu_viele_fehlstarts_pausieren(self):
        self.buch({"status": "in_arbeit", "zeit": vor(stunden=13), "host": "HP", "versuch": 2})
        self.assertFalse(self.lauf("starten")["gestartet"]["ok"])
        self.assertEqual(fk.stand_lesen()["status"], "fehler")


if __name__ == "__main__":
    unittest.main()
