"""Prüft die Entscheidung des CLI-Aufräumens (jarvis_cli_aufraeumen.bewerte) und die Planung: python3 test_cli_aufraeumen.py"""
import time
import unittest

import jarvis_cli_aufraeumen as a

JETZT = 1_800_000_000.0
START = "Sat Nov 21 08:12:00 2026"


def sitzung(**neu):
    s = {"cli": "claude", "start": START, "register": {"kind": "interactive", "procStart": START, "status": "idle"},
         "werkzeug_laeuft": False, "cpu_delta": 0.0, "frage_offen": False, "zug": "fertig", "letzte": JETZT - 2 * 3600,
         "terminal": JETZT - 2 * 3600}
    for k, v in neu.items():
        if k == "status":
            s["register"] = {**s["register"], "status": v}
        else:
            s[k] = v
    return s


class Bewertung(unittest.TestCase):
    def test_beispiel_zehn_sitzungen(self):
        # 4 aktiv, 2 seit 40 Minuten ungenutzt, 4 seit mehr als einer Stunde inaktiv: 6 bleiben offen.
        alle = [sitzung(status="busy", letzte=JETZT - 60) for _ in range(4)] + \
               [sitzung(letzte=JETZT - 40 * 60) for _ in range(2)] + [sitzung(letzte=JETZT - (2 + i) * 3600) for i in range(4)]
        zustaende = [a.bewerte(s, JETZT)[0] for s in alle]
        self.assertEqual(zustaende.count("inaktiv"), 4)
        self.assertEqual(len(zustaende) - zustaende.count("inaktiv"), 6)

    def test_grenze_eine_stunde(self):
        self.assertEqual(a.bewerte(sitzung(letzte=JETZT - 59 * 60), JETZT)[0], "kuerzlich")
        self.assertEqual(a.bewerte(sitzung(letzte=JETZT - 3600), JETZT)[0], "kuerzlich")
        self.assertEqual(a.bewerte(sitzung(letzte=JETZT - 61 * 60), JETZT)[0], "inaktiv")

    def test_unklar_bleibt_offen(self):
        for s in (sitzung(cli="codex"), sitzung(register=None), sitzung(status="was-neues"), sitzung(status=None),
                  sitzung(start="Fri Nov 20 01:00:00 2026"), sitzung(zug="unklar"), sitzung(letzte=None), sitzung(cpu_delta=None)):
            self.assertNotEqual(a.bewerte(s, JETZT)[0], "inaktiv", s)

    def test_aktiv_und_wartend_bleibt_offen(self):
        for s in (sitzung(werkzeug_laeuft=True), sitzung(cpu_delta=3.0), sitzung(frage_offen=True), sitzung(zug="offen"),
                  sitzung(auftrag="WA99R", auftrag_fertig=False), sitzung(status="waiting")):
            self.assertNotEqual(a.bewerte(s, JETZT)[0], "inaktiv", s)
        self.assertEqual(a.bewerte(sitzung(auftrag="WA99R", auftrag_fertig=True), JETZT)[0], "inaktiv")


class Antigravity(unittest.TestCase):
    """Vorfall WUG8D (01.12.2026): ruhende agy-Sitzungen von Jarvis-Aufträgen galten für immer als „nicht bestimmbar“."""

    def agy(self, **neu):
        s = {"cli": "antigravity", "start": START, "auftrag": "N7RGY", "agy_eigen": True, "cpu_delta": 0.0, "frage_offen": False,
             "ruht": True, "auftrag_fertig": True, "kinder": 0, "letzte": JETZT - 13 * 3600, "terminal": JETZT - 13 * 3600}
        s.update(neu)
        return s

    def test_ruhend_seit_ueber_einer_stunde(self):
        self.assertEqual(a.bewerte(self.agy(), JETZT)[0], "inaktiv")

    def test_bleibt_offen(self):
        for s in (self.agy(auftrag=None), self.agy(agy_eigen=False), self.agy(ruht=False), self.agy(frage_offen=True),
                  self.agy(auftrag_fertig=False), self.agy(cpu_delta=2.0), self.agy(cpu_delta=None), self.agy(start=""),
                  self.agy(kinder=1), self.agy(kinder=None),
                  self.agy(letzte=JETZT - 30 * 60), self.agy(terminal=JETZT - 30 * 60), self.agy(terminal=None)):
            self.assertNotEqual(a.bewerte(s, JETZT)[0], "inaktiv", s)


    def test_nur_echte_meldungen(self):
        import json, tempfile, pathlib
        p = pathlib.Path(tempfile.mkdtemp()) / "transcript.jsonl"
        rahmen = 'melde mit python3 "/x/jarvis_hook.py" melde fertig "<Sätze>"'
        zeilen = [{"source": "MODEL", "tool_calls": [{"name": "run_command", "args": {"CommandLine": 'python3 "/x/jarvis_hook.py" melde laeuft "a"'}}]},
                  {"source": "SYSTEM_SDK", "type": "USER_INPUT", "content": rahmen},
                  {"source": "MODEL", "content": "ich melde fertig", "tool_calls": [{"name": "run_command", "args": {"CommandLine": "grep melde jarvis_hook.py"}}]}]
        p.write_text("\n".join(json.dumps(z) for z in zeilen) + "\n")
        self.assertEqual(a.agy_meldung(p), "laeuft")
        with open(p, "a") as f:
            f.write(json.dumps({"source": "MODEL", "tool_calls": [{"name": "run_command", "args": {"CommandLine": 'python3 "/x/jarvis_hook.py" melde fertig "b"'}}]}) + "\n")
        self.assertEqual(a.agy_meldung(p), "fertig")


class Terminal(unittest.TestCase):
    def test_terminal_schuetzt_zaehlt_aber_nicht_als_aktivitaet(self):
        s = sitzung(terminal=JETZT - 10 * 60)
        self.assertEqual(a.bewerte(s, JETZT), ("kuerzlich", "Terminal in der letzten Stunde berührt"))
        self.assertEqual(a.kurz({**s, "zustand": "kuerzlich"}, JETZT)["inaktiv_min"], 120)
        self.assertNotEqual(a.bewerte(sitzung(terminal=None), JETZT)[0], "inaktiv")


class Transkript(unittest.TestCase):
    def schreib(self, namen_und_eingaben, zeit=None):
        import json, tempfile, pathlib
        d = tempfile.mkdtemp()
        p = pathlib.Path(d) / "t.jsonl"
        p.write_text("\n".join(json.dumps({"type": "assistant", **({"timestamp": zeit} if zeit else {}), "message": {"content": [{"type": "tool_use", "name": n, "input": e}]}})
                               for n, e in namen_und_eingaben) + "\n")
        return p

    def test_cron_und_weckruf(self):
        self.assertTrue(a.plant_weiter(self.schreib([("CronCreate", {}), ("ScheduleWakeup", {"stop": True})])))
        self.assertFalse(a.plant_weiter(self.schreib([("CronCreate", {}), ("CronDelete", {})])))
        self.assertTrue(a.plant_weiter(self.schreib([("ScheduleWakeup", {"delaySeconds": 600})])))
        self.assertFalse(a.plant_weiter(self.schreib([("ScheduleWakeup", {"delaySeconds": 600}), ("ScheduleWakeup", {"stop": True})])))
        # Längst ausgelöster Weckruf und alter Cron ohne CronDelete planen nichts mehr (Review 21.11.2026).
        alt = "2026-01-01T08:00:00Z"
        self.assertFalse(a.plant_weiter(self.schreib([("ScheduleWakeup", {"delaySeconds": 600})], zeit=alt)))
        self.assertFalse(a.plant_weiter(self.schreib([("CronCreate", {})], zeit=alt)))
        import datetime
        vor_zwei_tagen = (datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(days=2)).isoformat()
        self.assertFalse(a.plant_weiter(self.schreib([("CronCreate", {"recurring": False})], zeit=vor_zwei_tagen)))
        self.assertTrue(a.plant_weiter(self.schreib([("CronCreate", {})], zeit=vor_zwei_tagen)))
        # Einmal-Cron mit festem Zeitpunkt: gilt nur bis zum Auslösen plus Spielraum (Vorfall WUG8D).
        vor_einem_tag = datetime.datetime.now() - datetime.timedelta(hours=21)
        frueh = vor_einem_tag + datetime.timedelta(hours=2)
        ausdruck = f"{frueh.minute} {frueh.hour} {frueh.day} {frueh.month} *"
        self.assertFalse(a.plant_weiter(self.schreib([("CronCreate", {"cron": ausdruck, "recurring": False})],
                                                     zeit=vor_einem_tag.astimezone(datetime.timezone.utc).isoformat())))
        spaeter = datetime.datetime.now() + datetime.timedelta(hours=3)
        jetzt_utc = datetime.datetime.now(datetime.timezone.utc).isoformat()
        self.assertTrue(a.plant_weiter(self.schreib([("CronCreate", {"cron": f"{spaeter.minute} {spaeter.hour} {spaeter.day} {spaeter.month} *",
                                                                     "recurring": False})], zeit=jetzt_utc)))
        self.assertTrue(a.plant_weiter(self.schreib([("CronCreate", {"cron": "*/5 * * * *"})], zeit=jetzt_utc)))
        # Schon vergangener Zeitpunkt (sonst nächstes Jahr) und Wochentag: nur die Tagesgrenze, nie ein Jahr lang.
        erstellt = datetime.datetime(2026, 12, 1, 10, 5).timestamp()
        self.assertIsNone(a.einmal_ausloesung("0 10 1 12 *", erstellt))
        self.assertIsNone(a.einmal_ausloesung("0 9 15 12 1", erstellt))
        self.assertEqual(a.einmal_ausloesung("0 9 2 1 *", datetime.datetime(2026, 12, 31, 10, 0).timestamp()),
                         datetime.datetime(2027, 1, 2, 9, 0).timestamp())
        self.assertTrue(a.jarvis_abgeschlossen(self.schreib([("mcp__jarvis__programmier_fortschritt", {"stand": "fertig"})])))
        self.assertFalse(a.jarvis_abgeschlossen(self.schreib([("mcp__jarvis__programmier_fortschritt", {"stand": "laeuft"})])))


class Planung(unittest.TestCase):
    def test_aus_heisst_kein_lauf(self):
        self.assertFalse(a.faellig({"automatik": False, "naechster": JETZT - 10}, JETZT))
        self.assertFalse(a.faellig({"automatik": False, "naechster": None}, JETZT))
        self.assertTrue(a.faellig({"automatik": True, "naechster": JETZT - 10}, JETZT))
        self.assertFalse(a.faellig({"automatik": True, "naechster": JETZT + 10}, JETZT))

    def test_intervall_nur_1_bis_24(self):
        alt = a.EINSTELLUNG
        import tempfile, pathlib
        with tempfile.TemporaryDirectory() as d:
            a.EINSTELLUNG = pathlib.Path(d) / "e.json"
            try:
                for falsch in (0, 25, 1.5, True):
                    with self.assertRaises(ValueError):
                        a.setze_einstellung(None, falsch)
                e = a.setze_einstellung(True, 24)
                self.assertTrue(e["automatik"])
                self.assertAlmostEqual(e["naechster"], time.time() + 24 * 3600, delta=5)
                self.assertIsNone(a.setze_einstellung(False, None)["naechster"])
                self.assertEqual(a.lies_einstellung()["stunden"], 24)
            finally:
                a.EINSTELLUNG = alt


if __name__ == "__main__":
    unittest.main()
