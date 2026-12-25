package de.frank.jarvis.faehigkeit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReviewEmpfehlungTest {
    @Test fun liestJaUndNeinMitGrund() {
        assertEquals(ReviewEmpfehlung(false, "nur ein Textfehler (eine Stelle)"), ReviewEmpfehlung.aus("Zusätzliches Code-Review?\nEmpfehlung: Code-Review NEIN – nur ein Textfehler (eine Stelle)"))
        assertEquals(ReviewEmpfehlung(true, "Abgleich betroffen"), ReviewEmpfehlung.aus("Zusätzliches Code-Review? **Empfehlung: Code-Review JA** (Abgleich betroffen)"))
        assertEquals("Empfehlung: Code-Review JA", ReviewEmpfehlung.aus("Empfehlung: Code-Review JA")?.titel)
    }

    @Test fun ohneEmpfehlungBleibtDieFrage() {
        assertNull(ReviewEmpfehlung.aus("Zusätzliches Code-Review?"))
        assertEquals("Zusätzliches Code-Review?", ReviewEmpfehlung.ohne("Zusätzliches Code-Review?"))
        assertEquals("Zusätzliches Code-Review?", ReviewEmpfehlung.ohne("Zusätzliches Code-Review?\nEmpfehlung: Code-Review JA – Tablet-Installation und Fehler behoben"))
    }
}
