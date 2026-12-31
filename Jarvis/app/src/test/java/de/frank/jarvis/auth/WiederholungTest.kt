package de.frank.jarvis.auth

import java.net.SocketException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wann eine abgerissene Modellantwort neu geholt wird. */
class WiederholungTest {
    private val abbruch = SocketException("Software caused connection abort")

    @Test fun abgerisseneAntwortWirdNeuGeholtSolangeNiemandTextGesehenHat() {
        assertTrue(darfWiederholen(abbruch, versuch = 0, ausgeliefert = false))
        assertFalse(darfWiederholen(abbruch, versuch = 0, ausgeliefert = true))
        assertFalse(darfWiederholen(abbruch, versuch = CodexAuthManager.TRANSIENT_RETRY_DELAYS_MS.size, ausgeliefert = false))
    }

    @Test fun anmeldeUndProgrammfehlerWerdenNieWiederholt() {
        assertFalse(darfWiederholen(CodexAuthException(AuthErrorKind.REAUTH, "Bitte neu anmelden."), versuch = 0, ausgeliefert = false))
        assertFalse(darfWiederholen(IllegalStateException("x"), versuch = 0, ausgeliefert = false))
    }
}
