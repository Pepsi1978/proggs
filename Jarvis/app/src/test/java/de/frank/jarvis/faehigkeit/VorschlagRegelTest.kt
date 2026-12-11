package de.frank.jarvis.faehigkeit

import de.frank.jarvis.faehigkeit.VorschlagRegel.Zug
import org.junit.Assert.assertEquals
import org.junit.Test

class VorschlagRegelTest {
    private fun frank(t: String) = Zug(true, "antwort", t)
    private fun jarvis(t: String, art: String = "antwort") = Zug(false, art, t)
    private val angebot = "Die Darstellung ließe sich verbessern. Soll ich das an den Programmierer übergeben als Auftrag?"

    @Test fun zustimmungAufAngebotStartetOpus() {
        assertEquals(VorschlagRegel.ZUGESTIMMT, VorschlagRegel.stand(listOf(frank("Wie sehen die Antworten aus?"), jarvis(angebot), frank("Ja, mach das bitte ; "))))
        assertEquals(VorschlagRegel.ZUGESTIMMT, VorschlagRegel.stand(listOf(jarvis(angebot), frank("Gerne, übergib es an den Programmierer"))))
    }

    @Test fun direkterAuftragBehaeltKarte() {
        assertEquals(VorschlagRegel.KEIN, VorschlagRegel.stand(listOf(frank("Programmiere in Jarvis einen Filter für Termine"))))
        // Frank erteilt den Auftrag selbst, Jarvis fragt nur zur Bestätigung.
        assertEquals(VorschlagRegel.KEIN, VorschlagRegel.stand(listOf(frank("Programmiere in Jarvis einen Filter"), jarvis("Soll ich das so an den Programmierer geben?"), frank("Ja"))))
        // Ohne Angebot ist ein Ja nichts.
        assertEquals(VorschlagRegel.KEIN, VorschlagRegel.stand(listOf(jarvis("Das Wetter ist gut."), frank("Ja"))))
    }

    @Test fun vorbehaltIstOffen() {
        assertEquals(VorschlagRegel.OFFEN, VorschlagRegel.stand(listOf(jarvis(angebot), frank("Ja, aber denk auch an das Tablet"))))
        assertEquals(VorschlagRegel.KEIN, VorschlagRegel.stand(listOf(jarvis(angebot), frank("Nein, schick das an den Programmierer erst morgen"))))
    }

    @Test fun verbrauchtNachStartOderKarte() {
        assertEquals(VorschlagRegel.KEIN, VorschlagRegel.stand(listOf(jarvis(angebot), jarvis("Gestartet", ProgrammierChat.ART_STATUS), frank("Ja"))))
        assertEquals(VorschlagRegel.KEIN, VorschlagRegel.stand(listOf(jarvis(angebot), frank("Ja"), jarvis("Opus oder Sol?", ProgrammierChat.ART_MODELLWAHL), frank("Ja"))))
    }

    @Test fun rueckfrageDazwischen() {
        assertEquals(VorschlagRegel.ZUGESTIMMT, VorschlagRegel.stand(listOf(jarvis(angebot), frank("Ja"), jarvis("Für welche App genau?"), frank("Jarvis"))))
        assertEquals(VorschlagRegel.KEIN, VorschlagRegel.stand(listOf(jarvis(angebot), frank("Ja"), jarvis("Für welche App genau?"), frank("Programmiere lieber in Aufgaben einen Filter"))))
    }

    @Test fun einstiegIstImmerDirekt() {
        assertEquals(VorschlagRegel.KEIN, VorschlagRegel.stand(listOf(jarvis(angebot), frank(ProgrammiererVorlage.VORSPANN_OPUS + " Ja"))))
    }
}
