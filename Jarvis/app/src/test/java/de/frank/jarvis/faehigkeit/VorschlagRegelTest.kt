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

class VorschlagRegelReviewTest {
    private fun frank(t: String) = Zug(true, "antwort", t)
    private fun jarvis(t: String) = Zug(false, "antwort", t)
    private val angebot = "Soll ich das an den Programmierer übergeben als Auftrag?"
    private fun stand(vararg z: Zug) = VorschlagRegel.stand(z.toList())

    @Test fun eigenesModellBehaeltWeg() {
        assertEquals(VorschlagRegel.KEIN, stand(jarvis(angebot), frank("Ja, mit Kimi")))
        assertEquals(VorschlagRegel.KEIN, stand(jarvis(angebot), frank("Ja, mit Flash")))
        assertEquals(VorschlagRegel.KEIN, stand(jarvis(angebot), frank("Gerne, schick es an Codex")))
        assertEquals(VorschlagRegel.KEIN, stand(jarvis(angebot), frank("Ja, mit Effort Max")))
        assertEquals(VorschlagRegel.ZUGESTIMMT, stand(jarvis(angebot), frank("Ja, mit Opus 5.6")))
    }

    @Test fun direkteAuftraegeAuchMitRueckfrage() {
        assertEquals(VorschlagRegel.KEIN, stand(frank("Mach in Jarvis einen Dunkelmodus-Knopf"), jarvis(angebot), frank("Ja")))
        assertEquals(VorschlagRegel.KEIN, stand(frank("Bau in Aufgaben einen Filter ein"), jarvis("Für Termine oder Aufgaben?"), frank("Aufgaben"), jarvis(angebot), frank("Ja")))
        assertEquals(VorschlagRegel.KEIN, stand(jarvis(angebot), frank("Okay Jarvis, programmiere stattdessen in Aufgaben einen Filter")))
        assertEquals(VorschlagRegel.ZUGESTIMMT, stand(frank("Gib mir ein Beispiel"), jarvis("Hier ist eins. " + angebot), frank("Ja")))
    }

    @Test fun absageNachRueckfrage() {
        assertEquals(VorschlagRegel.KEIN, stand(jarvis(angebot), frank("Ja"), jarvis("Für welche App genau?"), frank("Nein, vergiss es")))
    }

    @Test fun angebotsFormen() {
        assertEquals(VorschlagRegel.ZUGESTIMMT, stand(jarvis("Soll ich daraus einen Auftrag machen?"), frank("Ja")))
        assertEquals(VorschlagRegel.ZUGESTIMMT, stand(jarvis(angebot), frank("Lass das den Programmierer machen")))
        assertEquals(VorschlagRegel.ZUGESTIMMT, stand(jarvis(angebot), frank("Ja, mach das bitte in Jarvis")))
        assertEquals(VorschlagRegel.KEIN, stand(jarvis("Soll ich das als Nachtrag an den Programmierer schicken?"), frank("Ja")))
        assertEquals(VorschlagRegel.KEIN, stand(jarvis("Soll ich den Programmierer fragen, wie der Stand ist?"), frank("Ja")))
    }

    @Test fun zustimmungMitZusaetzen() {
        assertEquals(VorschlagRegel.ZUGESTIMMT, stand(jarvis(angebot), frank("Ja, das kannst du bitte übergeben an den Programmierer als Auftrag. Außerdem finde ich die Einstellung nirgendwo.")))
        assertEquals(VorschlagRegel.KEIN, stand(jarvis(angebot), frank("Ja. Aber programmiere stattdessen in Aufgaben einen Filter.")))
    }
}
