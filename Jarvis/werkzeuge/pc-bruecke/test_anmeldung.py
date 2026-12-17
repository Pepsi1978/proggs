"""Prüft den Anmeldestand der Mac-Brücke (jarvis_pc_bruecke.anmeldestand): python3 test_anmeldung.py"""
import unittest
from datetime import datetime

from jarvis_pc_bruecke import anmeldestand

ABLAUF = "2026-12-17T01:03:00.000Z"
T = datetime.fromisoformat("2026-12-17T01:03:00+00:00").timestamp()
STUNDE = 3600


class Anmeldestand(unittest.TestCase):
    def test_vorfall_17_12_login_seit_stunden_abgelaufen(self):
        # 12:42 Uhr: loggedIn war noch true, die Sitzung stand sofort bei „Login reached its time limit“.
        self.assertEqual(anmeldestand({"loggedIn": True, "loginExpiresAt": ABLAUF}, T + 10.6 * STUNDE), "abgemeldet")

    def test_gueltige_anmeldung(self):
        self.assertEqual(anmeldestand({"loggedIn": True, "loginExpiresAt": ABLAUF}, T - 1), "lokal")

    def test_letztes_zugriffstoken_kann_noch_gelten(self):
        self.assertEqual(anmeldestand({"loggedIn": True, "loginExpiresAt": ABLAUF}, T + 7.9 * STUNDE), "lokal")

    def test_ohne_oder_mit_unlesbarem_feld_wie_bisher(self):
        for wert in ({}, {"loginExpiresAt": None}, {"loginExpiresAt": ""}, {"loginExpiresAt": "bald"}, {"loginExpiresAt": 5}):
            self.assertEqual(anmeldestand({"loggedIn": True, **wert}, T), "lokal")

    def test_abgemeldet_und_unbekannt(self):
        self.assertEqual(anmeldestand({"loggedIn": False, "loginExpiresAt": "2099-01-01T00:00:00Z"}, T), "abgemeldet")
        self.assertEqual(anmeldestand({}, T), "unbekannt")


if __name__ == "__main__":
    unittest.main()
