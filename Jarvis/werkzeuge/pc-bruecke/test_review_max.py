"""Nachweis (SAX7L, N7F895): Franks Auswahl „Ja, sehr ausführlich“ aus Jarvis (Handy und Tablet antworten beide über
/geraet/antwort -> /pc/antwort, ohne Gerätezweig) kommt in der Sitzung als Anweisung an, das gewohnte /code-review mit Stufe max,
--max-findings 50 und allen Zusatzvorgaben zu starten; „Ja, Standard“ als Anweisung für zwei Agenten (high, 20 Befunde); Nein bleibt unverändert."""
import os
import pathlib
import sys
import tempfile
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
                                                                {"label": "Ja, gründliches Review (bis 35 Befunde)"},
                                                                {"label": "Ja, maximales Review (bis 50 Befunde)"}]}]


class ReviewMax(unittest.TestCase):
    def antwort(self, review, tablet="Nein"):
        return jarvis_hook.antwort_aus_jarvis({"antworten": {TABLET: tablet, REVIEW: review}}, FRAGEN)

    def test_sehr_ausfuehrlich_startet_code_review_max_mit_vorgaben(self):
        a = self.antwort("Ja, maximales Review (bis 50 Befunde)")[REVIEW]
        self.assertTrue(a.startswith("Ja, maximales Review (bis 50 Befunde) → "))
        self.assertIn("mit genau diesen Argumenten: max --max-findings 50 ", a)
        self.assertIn("den Skill /code-review", a)
        self.assertIn("max --max-findings 50 <HASHES> Alle Fehlerarten prüfen und zusätzlich ausdrücklich Logikfehler. Prüfbereich: ", a)
        self.assertIn("Die Gegenprüfung auf 2 Agenten bündeln", a)
        self.assertNotIn("10 Agenten", a)
        # Der alte Knopftext aus einer noch laufenden Sitzung gilt weiter.
        self.assertIn("max --max-findings 50", self.antwort("Ja, sehr ausführlich (bis 100 Befunde)")[REVIEW])
        self.assertNotIn("Franks Zusatz", self.antwort("Ja, sehr ausführlich (bis 100 Befunde)")[REVIEW])
        for satz in ("Ja, maximal", "ja maximales Review bitte", "Ja, Max-Review", "Ja, maximal 50 Befunde", "Ja, mit fünfzig Befunden", "Ja, max 50"):
            self.assertTrue(rm.ist_sehr_ausfuehrlich(satz), satz)
        for satz in ("Ja, aber maximal 5 Befunde", "Ja, aber maximal zehn Befunde", "Ja, maximal die Datei X", "Ja, aber nicht so ausführlich",
                     "Ja, nicht zu ausführlich", "ohne maximales Review", "Standard, maximal 10 Befunde"):
            self.assertFalse(rm.ist_sehr_ausfuehrlich(satz), satz)
        self.assertNotIn("Franks Zusatz", a)

    def test_andere_optionen_unveraendert(self):
        self.assertEqual(self.antwort("Nein")[REVIEW], "Nein")
        self.assertEqual(self.antwort("Ja", tablet="Ja")[TABLET], "Ja")
        self.assertEqual(self.antwort("Ja, maximales Review (bis 50 Befunde)")[TABLET][:4], "Nein")

    def test_gruendlich_xhigh_35_vier_agenten(self):
        a = self.antwort("Ja, gründliches Review (bis 35 Befunde)")[REVIEW]
        self.assertIn("mit genau diesen Argumenten: xhigh --max-findings 35 <HASHES> Alle Fehlerarten prüfen", a)
        self.assertIn("Mit genau 4 Unteragenten arbeiten: 2 suchen, 1 prüft alle Befunde gegen, 1 sucht danach nach Lücken; nie ein eigener Agent je Verdacht.", a)
        self.assertNotIn("Franks Zusatz", a)
        self.assertEqual(jarvis_hook.nur_antworten({"a": a}), "Ja, gründliches Review (bis 35 Befunde)")
        for satz in ("ja, gründlich", "Ja, sehr gründlich", "Ja, nicht maximal, sondern gründlich", "Ja, gründlich, maximal 35 Befunde"):
            self.assertIn("xhigh --max-findings 35", self.antwort(satz)[REVIEW], satz)
        for satz in ("Ja, Standard", "Ja, maximal", "Nein", "Ja, nicht so gründlich"):
            self.assertNotIn("xhigh", self.antwort(satz)[REVIEW], satz)
        self.assertEqual(self.antwort("Ja", tablet="Ja, gründliches Review (bis 35 Befunde)")[TABLET][:4], "Nein")
        self.assertIn("gibt es /code-review nicht", rm.review_gruendlich_antwort("Ja, gründliches Review (bis 35 Befunde)", "opencode"))

    def test_standard_zwei_agenten_high_20_befunde(self):
        a = self.antwort("Ja, Standard")[REVIEW]
        for teil in ("Ja, Standard → ", "genau zwei Agenten", "high --max-findings 20 <HASHES>", "Logikfehler", "genau EIN frischer Agent",
                     "widerlegen", "übersehenen Fehlern"):
            self.assertIn(teil, a)
        self.assertNotIn("Franks Zusatz", a)
        self.assertNotIn("max --max-findings 50", a)
        self.assertIn("Franks Zusatz (geht vor): „Ja, Standard, nur Datei X“", self.antwort("Ja, Standard, nur Datei X")[REVIEW])
        self.assertIn("gibt es /code-review nicht", rm.review_standard_antwort("Ja, Standard", "opencode"))
        self.assertFalse(rm.ist_standard("Ja, Standard (von Jarvis entschieden)"))
        self.assertEqual(jarvis_hook.nur_antworten({"a": a, "b": "Nein"}), "Ja, Standard; Nein")
        # Franks Zusatz steht in den Argumenten von Agent 1 und in der Vorgabe für Agent 2.
        self.assertEqual(self.antwort("Ja, Standard, nur Datei X")[REVIEW].count("Franks Zusatz"), 2)

    def test_freie_antworten(self):
        erwartet = {
            "maximal": ("Standard reicht nicht, mach es sehr ausführlich", "Ja, mit 50 Befunden", "ja, 50", "Ja, maximal und gründlich", "Nicht gründlich, sondern maximal"),
            "gruendlich": ("Ja, gründlich, vor allem Zeile 100 in relay.py", "Ja, gründliches Review, die Befunde ausführlich erklären", "Nicht 50, sondern 35",
                           "lieber gründlich als maximal", "gründlich statt maximal", "Ja, 35 Befunde", "Ja, gründlich, aber nicht die Tests"),
            "standard": ("Ja, nur Zeile 35 bis 60", "Ja, Version 1.0.35", "Ja", "Standard, maximal 10 Befunde", "Nicht maximal, Standard", "Ja, maximal die Datei X",
                         "Ja, die Befunde ausführlich erklären", "Ja, Modus gründlich", "Ja, Standard (Recommended)"),
            "": ("Nein", "Ja, nicht besonders gründlich", "Ja, weniger gründlich", "ohne maximales Review", "Ja, kein Review", "Ja, maximal (von Jarvis entschieden)", ""),
        }
        for stufe, saetze in erwartet.items():
            for satz in saetze:
                self.assertEqual(rm.review_stufe(satz), stufe, satz)

    def test_standard_nur_beim_review_angebot(self):
        for satz in ("Ja, aufs Tablet, aber kein Review", "Ja, aufs Tablet", "Ja, nicht so gründlich und ausführlich", "Ja, nicht so gründlich, höchstens 50 Befunde"):
            self.assertEqual(self.antwort(satz)[REVIEW], satz)
        frage = "Das Code-Review hat 3 Befunde, sollen sie behoben werden?"
        fragen = [{"question": frage, "header": "Review", "options": [{"label": "Ja"}, {"label": "Nein"}]}]
        self.assertEqual(jarvis_hook.antwort_aus_jarvis({"antworten": {frage: "Ja"}}, fragen)[frage], "Ja")
        self.assertEqual(jarvis_hook.antwort_aus_jarvis({"antworten": {frage: "Ja, alle 35 Befunde"}}, fragen)[frage], "Ja, alle 35 Befunde")

    def test_sprache_und_freitext(self):
        a = jarvis_hook.antwort_aus_jarvis({"text": "ja, maximal, vor allem Datei X"}, FRAGEN)
        self.assertIn("max --max-findings 50", a[REVIEW])
        self.assertIn("Franks Zusatz: „ja, maximal, vor allem Datei X“", a[REVIEW])
        self.assertNotIn("max --max-findings", a[TABLET])

    def test_opencode_meldet_fehlendes_max(self):
        a = rm.review_max_antwort("Ja, maximales Review (bis 50 Befunde)", "opencode")
        self.assertIn("Effort Max für das Review hier nicht verfügbar", a)
        self.assertNotIn("Starte jetzt hier in der Sitzung den Skill", a)
        self.assertIn("zusätzlich ausdrücklich Logikfehler", a)

    def test_ohne_franks_auswahl_kein_max(self):
        antworten = jarvis_hook.ohne_antwort({"questions": FRAGEN}, FRAGEN, "abgelaufen")["hookSpecificOutput"]["updatedInput"]["answers"]
        self.assertNotIn("max --max-findings", antworten[REVIEW])
        self.assertFalse(rm.ist_sehr_ausfuehrlich("Ja, sehr ausführlich (automatisch von Jarvis entschieden)"))

    def test_empfehlung(self):
        ja = REVIEW + "\nEmpfehlung: Code-Review JA – Tablet-Installation betroffen, Befunde beheben"
        self.assertEqual((rm.empfehlung(ja), rm.empfehlung(REVIEW + "\nEmpfehlung: Code-Review NEIN"), rm.empfehlung(REVIEW)), ("JA", "NEIN", ""))
        self.assertEqual(rm.ohne_empfehlung(ja), REVIEW)
        # Der Grund bestimmt nie, welche Frage es ist.
        self.assertFalse(jarvis_hook.ist_tablet_frage(ja))
        fragen = [FRAGEN[0], {**FRAGEN[1], "question": ja}]
        self.assertTrue(jarvis_hook.ist_review_frage(fragen[1]))
        a = jarvis_hook.antwort_aus_jarvis({"antworten": {TABLET: "Nein", ja: "Ja, Standard"}}, fragen)
        self.assertIn("high --max-findings 20", a[ja])
        self.assertIn("Entscheide selbst", jarvis_hook.ohne_antwort({}, fragen, "x")["hookSpecificOutput"]["updatedInput"]["answers"][ja])

    def test_empfehlung_mehrzeilig_und_vor_der_frage(self):
        for grund in ("\nGrund: Tablet-Abgleich und Installationsskript geändert", "\n- Fehler beheben im Abgleich"):
            q = REVIEW + "\nEmpfehlung: Code-Review JA" + grund
            fragen = [FRAGEN[0], {**FRAGEN[1], "question": q}]
            self.assertEqual(rm.ohne_empfehlung(q), REVIEW)
            self.assertEqual(jarvis_hook.tablet_fragen(fragen), {TABLET})
            self.assertTrue(jarvis_hook.ist_review_frage(fragen[1]))
            self.assertIn("high --max-findings 20", jarvis_hook.antwort_aus_jarvis({"antworten": {TABLET: "Nein", q: "Ja, Standard"}}, fragen)[q])
        vorn = "Empfehlung: Code-Review NEIN – nur Text, Tablet-Installation. " + REVIEW
        self.assertEqual(rm.ohne_empfehlung(vorn), vorn)
        self.assertEqual(jarvis_hook.tablet_fragen([{**FRAGEN[1], "question": vorn}]), set())
        self.assertEqual(rm.ohne_empfehlung("Empfehlung: Code-Review JA\n" + REVIEW).strip(), REVIEW)

    def test_freie_review_frage_bleibt_rueckfrage(self):
        frei = "Fertig.\n\nZusätzliches Code-Review?\nEmpfehlung: Code-Review JA – mehrere Abläufe"
        self.assertTrue(rm.ohne_empfehlung(frei).rstrip().endswith("?"))
        optionen, auswahl = jarvis_hook.optionen_im_text(rm.ohne_empfehlung(frei + "\nA) Nein\nB) Ja, Standard", nur_zeile=True))
        self.assertTrue(auswahl)
        self.assertEqual([o["label"] for o in optionen], ["Nein", "Ja, Standard"])

    def test_empfehlung_einmal_verlangt(self):
        with tempfile.TemporaryDirectory() as ordner, mock.patch.object(jarvis_hook, "ZUSTAND", pathlib.Path(ordner) / "z.json"):
            mit = [FRAGEN[0], {**FRAGEN[1], "question": REVIEW + "\nEmpfehlung: Code-Review NEIN"}]
            self.assertFalse(jarvis_hook.empfehlung_verlangen([{"question": "Welche App?", "options": []}]))
            self.assertTrue(jarvis_hook.empfehlung_verlangen(FRAGEN))
            self.assertFalse(jarvis_hook.empfehlung_verlangen(FRAGEN))
            self.assertTrue(jarvis_hook.empfehlung_verlangen(FRAGEN))
            self.assertFalse(jarvis_hook.empfehlung_verlangen(mit))


if __name__ == "__main__":
    unittest.main()
