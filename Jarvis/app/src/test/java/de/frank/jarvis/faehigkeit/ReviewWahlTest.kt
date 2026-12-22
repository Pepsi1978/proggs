package de.frank.jarvis.faehigkeit

import org.junit.Assert.assertEquals
import org.junit.Test

/** Review-Befunde vom 22.12.2026: „maximal“ ist die Stufe, „maximal 10“ eine Obergrenze, „Standard“ geht vor. */
class ReviewWahlTest {
    @Test fun wort() {
        for (s in listOf("ja, maximal", "maximales review bitte", "maximal 50 befunde", "sehr ausführlich", "mit 50 befunden")) assertEquals(s, "sehr_ausfuehrlich", ProgrammierFaehigkeit.reviewWort(s))
        for (s in listOf("standard", "standard, maximal 10 befunde", "nicht maximal, standard")) assertEquals(s, "standard", ProgrammierFaehigkeit.reviewWort(s))
        for (s in listOf("gründlich", "ja, sehr gründlich", "nicht maximal, sondern gründlich", "gründlich, maximal 35 befunde", "nicht 50, sondern 35", "lieber gründlich als maximal", "gründlich statt maximal", "35 befunde")) assertEquals(s, "gruendlich", ProgrammierFaehigkeit.reviewWort(s))
        assertEquals("nein", ProgrammierFaehigkeit.reviewWort("nein, kein review"))
        for (s in listOf("nicht maximal", "nicht so gründlich und ausführlich", "nicht besonders gründlich", "weniger gründlich", "modus gründlich bitte", "räum die epigenetik-app gründlich auf")) assertEquals(s, null, ProgrammierFaehigkeit.reviewWort(s))
        assertEquals("ja", ProgrammierFaehigkeit.reviewWort("ja bitte"))
        assertEquals("nein", ProgrammierFaehigkeit.reviewWort("ohne review"))
    }

    @Test fun knopfwort() {
        for (s in listOf("ja, maximal", "maximales review", "maximal 50")) assertEquals(s, "sehr_ausfuehrlich", ModellGehoert.antwort(s, "review"))
        for (s in listOf("ja, maximal 10", "maximal fünf")) assertEquals(s, "", ModellGehoert.antwort(s, "review"))
        for (st in listOf("review", "review_umfang")) for (s in listOf("gründlich", "sehr gründlich", "gründliches review")) assertEquals("$st: $s", "gruendlich", ModellGehoert.antwort(s, st))
        assertEquals("sehr_ausfuehrlich", ModellGehoert.antwort("sehr ausführlich", "review_umfang"))
        assertEquals("standard", ModellGehoert.antwort("standard", "review_umfang"))
    }
}
