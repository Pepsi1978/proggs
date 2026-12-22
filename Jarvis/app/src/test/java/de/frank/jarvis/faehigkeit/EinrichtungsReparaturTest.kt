package de.frank.jarvis.faehigkeit

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reparaturauftrag aus der Einrichtung: eigenständiger Text und Vermutungen für die Meldungen von AppBruecke. */
class EinrichtungsReparaturTest {
    private val ideen = EinrichtungsReparatur.bruecke("ideen")!!

    private fun adresse(installiert: Boolean = true, auffindbar: Boolean = true, nurDeaktiviert: Boolean = false, zustand: Int? = 0, signatur: Boolean? = true) =
        EinrichtungsReparatur.Adresse("content://de.frank.genialeideen.jarvis", "de.frank.genialeideen", installiert, auffindbar, nurDeaktiviert, zustand,
            if (installiert) "1.7.48 (versionCode 79)" else null, if (installiert) "18.11.2026 09:12" else null, if (installiert) signatur else null)

    private fun diagnose(meldung: String, adressen: List<EinrichtungsReparatur.Adresse>, tablet: Boolean = false, verlauf: List<String> = emptyList()) =
        EinrichtungsReparatur.Diagnose(ideen, meldung, meldung, "14.12.2026, 08:00 Uhr", "Angebunden: lesen und schreiben.", "1.8.1068 (versionCode 1079)",
            "samsung SM-F971B, Android 16 (SDK 36), Handy", tablet, adressen, verlauf)

    @Test fun deaktivierteAppWirdBenanntAlsVermutung() {
        val text = EinrichtungsReparatur.text(diagnose("Geniale Ideen ist nicht installiert oder zu alt (die Jarvis-Brücke fehlt).",
            listOf(adresse(auffindbar = false, nurDeaktiviert = true, zustand = 4))))
        assertTrue(text.contains("DISABLED_UNTIL_USED"))
        assertTrue(text.contains("nur als deaktiviert gefunden"))
        val vermutung = text.substringAfter("VERMUTUNGEN")
        assertTrue(vermutung.contains("deaktiviert"))
        // Beobachtung und Vermutung getrennt: Die Vermutung steht nicht bei den Beobachtungen.
        assertFalse(text.substringBefore("VERMUTUNGEN").contains("Samsungs automatisches Abschalten"))
    }

    @Test fun pflichtteileStehenImAuftrag() {
        val text = EinrichtungsReparatur.text(diagnose("Geniale Ideen antwortet nicht (Zeitlimit).", listOf(adresse())))
        listOf("Geniale Ideen", "GenialeIdeen", "de.frank.genialeideen.jarvis", "Erwartet:", "Tatsächlich:", "1.8.1068", "1.7.48", "REVIEW: Ja, Standard",
            "TABLET: Nein", "überprüfen", "Code-Review", "<<<DIAGNOSEDATEN", "<<<ENDE DIAGNOSEDATEN>>>").forEach { assertTrue(it, text.contains(it)) }
        assertTrue(text.contains("ins Zeitlimit"))
        assertFalse(text.contains("Advisor") || text.contains("Berater")) // Frank, 22.12.2026: kein Berater mehr
    }

    @Test fun tabletUebergabeInstalliertAuchAufsTablet() {
        assertTrue(EinrichtungsReparatur.text(diagnose("x", listOf(adresse()), tablet = true)).contains("TABLET: Ja"))
    }

    @Test fun weitereBrueckenfehler() {
        fun v(m: String, a: List<EinrichtungsReparatur.Adresse>) = EinrichtungsReparatur.vermutungen(m, a).joinToString(" ")
        assertTrue(v("Geniale Ideen ist nicht installiert oder zu alt (die Jarvis-Brücke fehlt).", listOf(adresse(installiert = false))).contains("nicht installiert"))
        assertTrue(v("Geniale Ideen ist nicht installiert oder zu alt (die Jarvis-Brücke fehlt).", listOf(adresse(auffindbar = false))).contains("keine Brücke"))
        assertTrue(v("Genialer Wecker ist installiert, kennt „optionen“ aber nicht. Genialer Wecker aktualisieren.", listOf(adresse())).contains("kennt den Aufruf nicht"))
        assertTrue(v("Epigenetik verweigert den Zugriff: …", listOf(adresse(signatur = false))).contains("Signatur"))
        assertTrue(v("Geniale Aufgaben ist installiert, aber Android startet die App gerade nicht.", listOf(adresse())).contains("Tiefschlaf"))
        assertTrue(v("Entropie Reductor ist nicht erreichbar: DeadObjectException", listOf(adresse())).contains("abgestürzt"))
        assertTrue(v("Der Server kann Google Drive nicht lesen.", emptyList()).contains("Berechtigung"))
        assertTrue(v("etwas ganz anderes", emptyList()).contains("Keine naheliegende Ursache"))
    }

    @Test fun zugangsdatenWerdenGeschwaerzt() {
        val text = EinrichtungsReparatur.text(diagnose("Fehler token=geheim123456 bei frank@example.com", listOf(adresse()),
            verlauf = listOf("08:00 Brücke Geniale Ideen.kategorien: Bearer abcdefghijklmnop")))
        assertFalse(text.contains("geheim123456"))
        assertFalse(text.contains("frank@example.com"))
        assertFalse(text.contains("abcdefghijklmnop"))
    }

    @Test fun alleZeilenDerChecklisteHabenEineBruecke() {
        listOf("aufgaben", "ideen", "wecker", "biomarker", "epigenetik", "tagebuch").forEach { assertTrue(it, EinrichtungsReparatur.bruecke(it) != null) }
    }
}
