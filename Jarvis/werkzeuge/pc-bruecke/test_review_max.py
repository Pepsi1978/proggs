"""Nachweis (SAX7L): Franks Auswahl „Ja, sehr ausführlich“ aus Jarvis (Handy und Tablet antworten beide über /pc/antwort,
ohne Gerätezweig) führt bis zum CLI-Aufruf zu --effort max und allen Review-Vorgaben; Nein und Standard bleiben unverändert."""
import os
import sys
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
os.environ.setdefault("JARVIS_AUFTRAG_ID", "TEST")
import jarvis_hook  # noqa: E402
import jarvis_review_max as rm  # noqa: E402

TABLET = "Soll Jarvis auch auf dem Tablet installiert werden?"
REVIEW = "Zusätzliches Code-Review?"
FRAGEN = [{"question": TABLET, "header": "Tablet", "options": [{"label": "Ja"}, {"label": "Nein"}]},
          {"question": REVIEW, "header": "Review", "options": [{"label": "Nein"}, {"label": "Ja, Standard"},
                                                                {"label": "Ja, sehr ausführlich (bis 100 Befunde)"}]}]


class ReviewMax(unittest.TestCase):
    def antwort(self, review, tablet="Nein"):
        return jarvis_hook.antwort_aus_jarvis({"antworten": {TABLET: tablet, REVIEW: review}}, FRAGEN)

    def test_sehr_ausfuehrlich_startet_skript(self):
        a = self.antwort("Ja, sehr ausführlich (bis 100 Befunde)")
        self.assertIn("jarvis_review_max.py", a[REVIEW])
        self.assertIn("Effort Max", a[REVIEW])
        self.assertNotIn("--zusatz", a[REVIEW])
        self.assertIn("KEIN Review mit niedrigerer Stufe", a[REVIEW])
        self.assertEqual(a[TABLET][:4], "Nein")

    def test_andere_optionen_unveraendert(self):
        self.assertEqual(self.antwort("Nein")[REVIEW], "Nein")
        self.assertEqual(self.antwort("Ja, Standard")[REVIEW], "Ja, Standard")
        self.assertEqual(self.antwort("Ja", tablet="Ja")[TABLET], "Ja")

    def test_sprache_fuer_die_ganze_runde(self):
        a = jarvis_hook.antwort_aus_jarvis({"text": "ja, sehr gründlich"}, FRAGEN)
        self.assertIn("jarvis_review_max.py", a[REVIEW])
        self.assertNotIn("jarvis_review_max.py", a[TABLET])

    def test_ohne_franks_auswahl_kein_max(self):
        antworten = jarvis_hook.ohne_antwort({"questions": FRAGEN}, FRAGEN, "abgelaufen")["hookSpecificOutput"]["updatedInput"]["answers"]
        self.assertNotIn("jarvis_review_max.py", antworten[REVIEW])
        self.assertFalse(rm.ist_sehr_ausfuehrlich("Ja, sehr ausführlich (automatisch von Jarvis entschieden)"))

    def test_cli_aufruf_traegt_effort_max_und_vorgaben(self):
        befehl = rm.aufruf("claude", rm.schwerpunkt("abc1234", "HEAD", ["fff0001", "eee0002"]))
        self.assertEqual(befehl[befehl.index("--effort") + 1], "max")
        # Vorrang vor ~/proggs/.claude/settings.json (env CLAUDE_CODE_EFFORT_LEVEL=high), auch für Subagenten.
        self.assertIn('"CLAUDE_CODE_EFFORT_LEVEL": "max"', befehl[befehl.index("--settings") + 1])
        self.assertIn('"CLAUDE_CODE_SUBAGENT_EFFORT": "max"', befehl[befehl.index("--settings") + 1])
        text = befehl[-1]
        self.assertTrue(text.startswith("/code-review max --max-findings 100 "))
        for teil in ("abc1234..HEAD", "Schwerpunkt auf dem letzten Commit fff0001", "ZUSÄTZLICH ausdrücklich Logikfehler",
                     "aller Fehlerarten", "Zustandsübergänge", "Randfälle", "Fehlerpfade", "frühere Commits", "Höchstgrenze, kein Soll",
                     "ohne Dopplungen", "Schweregrad", "Fundstelle", "Auswirkung", "Begründung"):
            self.assertIn(teil, text)

    def test_freitext_geht_als_zusatz_mit(self):
        a = self.antwort("Ja, sehr gründlich, vor allem die Datei X")
        self.assertIn('--zusatz "Ja, sehr gründlich, vor allem die Datei X"', a[REVIEW])
        self.assertIn("Franks Zusatz", rm.schwerpunkt("a", "HEAD", ["b"], "vor allem X"))

    def test_max_fehlt_klare_meldung(self):
        hilfe = mock.Mock(stdout="  --effort <level>   Effort level (low, medium, high)\n")
        with mock.patch("subprocess.run", return_value=hilfe):
            ok, grund = rm.effort_max_unterstuetzt("claude")
        self.assertFalse(ok)
        self.assertIn("nicht max", grund)

    def test_review_lauf_meldet_nicht_an_jarvis(self):
        with mock.patch.dict(os.environ, {"JARVIS_AUFTRAG_ID": "X", "CLAUDE_CODE_ENTRYPOINT": "cli"}):
            env = rm.umgebung()
        self.assertNotIn("JARVIS_AUFTRAG_ID", env)
        self.assertEqual(env["CLAUDE_CODE_ENTRYPOINT"], "sdk-cli")


if __name__ == "__main__":
    unittest.main()
