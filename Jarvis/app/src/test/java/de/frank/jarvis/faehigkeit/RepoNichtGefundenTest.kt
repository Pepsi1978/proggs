package de.frank.jarvis.faehigkeit

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression zu „Jarvis-Fehler: ChatGPT: Repo lesen“ (15.12.2026): ein geratener Pfad (404) ist eine Antwort mit Korrekturhilfe, kein Jarvis-Fehler. */
class RepoNichtGefundenTest {
    private val repo = "a/b"

    private val baumAufgaben = """{"truncated":false,"tree":[
        {"path":"app","type":"tree"},
        {"path":"app/src/main/java/de/frank/aufgaben/audio","type":"tree"},
        {"path":"app/src/main/java/de/frank/aufgaben/audio/Diktat.kt","type":"blob"},
        {"path":"app/src/main/java/de/frank/aufgaben/audio/GroqTranscriber.kt","type":"blob"},
        {"path":"app/src/main/java/de/frank/aufgaben/text/OfflineDiktat.kt","type":"blob"}]}"""

    private fun antworten(vararg paare: Pair<String, () -> String>): (String) -> String {
        val m = paare.toMap()
        return { p -> (m[p] ?: { throw GithubAbfrage.GithubFehler(404, "nicht gefunden") })() }
    }

    @Test fun geratenerDateipfadNenntPfadOrdnerUndGleichnamige() {
        val abgefragt = mutableListOf<String>()
        val holen = antworten("/repos/a/b/git/trees/main:Aufgaben?recursive=1" to { baumAufgaben })
        val text = RepoNichtGefunden.hinweis(repo, "main", "Aufgaben/app/src/main/java/de/frank/aufgaben/audio/OfflineDiktat.kt") { abgefragt += it; holen(it) }
        assertTrue(text!!, text.contains("„Aufgaben/app/src/main/java/de/frank/aufgaben/audio/OfflineDiktat.kt“ gibt es auf Zweig main nicht"))
        assertTrue(text, text.contains("Nächster vorhandener Ordner „Aufgaben/app/src/main/java/de/frank/aufgaben/audio“ enthält: Diktat.kt, GroqTranscriber.kt"))
        assertTrue(text, text.contains("Gleichnamig an anderer Stelle: Aufgaben/app/src/main/java/de/frank/aufgaben/text/OfflineDiktat.kt"))
        assertEquals("höchstens eine Zusatzabfrage", 1, abgefragt.size)
    }

    @Test fun hinweisIstAlsNichtGelesenErkennbar() {
        // Der Prüfer im Lernlauf darf einen nicht gefundenen Pfad nicht als gelesenen Beleg zählen.
        val holen = antworten("/repos/a/b/git/trees/main:Aufgaben?recursive=1" to { baumAufgaben })
        assertTrue(RepoNichtGefunden.istHinweis(RepoNichtGefunden.hinweis(repo, "main", "Aufgaben/app/Fehlt.kt", holen)!!))
        assertTrue(RepoNichtGefunden.istHinweis(RepoNichtGefunden.hinweis(repo, "main", "Aufgaben/app/src/main/java/de/frank/aufgaben/audio/diktat.kt", holen)!!))
        assertFalse(RepoNichtGefunden.istHinweis("Aufgaben/app/Diktat.kt (Zweig main), Zeilen 1 bis 3 von 3:\n\nfoo"))
        assertFalse(RepoNichtGefunden.istHinweis("„Zitat“ gibt es auf Zweig main nicht (GitHub: nicht gefunden).".drop(1)))
    }

    @Test fun andereSchreibweiseWirdGenannt() {
        val holen = antworten("/repos/a/b/git/trees/main:Aufgaben?recursive=1" to { baumAufgaben })
        val text = RepoNichtGefunden.hinweis(repo, "main", "Aufgaben/app/src/main/java/de/frank/aufgaben/audio/diktat.kt", holen)!!
        assertTrue(text, text.contains("Gleicher Pfad in anderer Schreibweise: Aufgaben/app/src/main/java/de/frank/aufgaben/audio/Diktat.kt"))
    }

    @Test fun fehlenderProjektordnerZeigtObersteEbene() {
        val holen = antworten("/repos/a/b/contents?ref=main" to { """[{"name":"Aufgaben","type":"dir"},{"name":"Jarvis","type":"dir"},{"name":"README.md","type":"file"}]""" })
        val text = RepoNichtGefunden.hinweis(repo, "main", "Aufgabe/README.md", holen)!!
        assertTrue(text, text.contains("Oberste Ebene enthält: Aufgaben/, Jarvis/, README.md"))
    }

    @Test fun fehlenderZweigOderRepoBleibtFehler() {
        // Auch die oberste Ebene 404: falscher Zweig, falscher Repo-Name oder Schlüssel ohne Zugriff → ursprünglicher Fehler.
        assertNull(RepoNichtGefunden.hinweis(repo, "gibtsnicht", "Aufgaben/x.kt", antworten()))
    }

    @Test fun abfragegrenzeOderNetzBeimNachsehenBleibtFehler() {
        assertNull(RepoNichtGefunden.hinweis(repo, "main", "Aufgaben/x.kt") { throw GithubAbfrage.GithubFehler(403, "Abfragegrenze") })
        assertNull(RepoNichtGefunden.hinweis(repo, "main", "README.md") { throw IOException("weg") })
        // Baum 404, oberste Ebene scheitert an der Grenze: kein Hinweis.
        var n = 0
        assertNull(RepoNichtGefunden.hinweis(repo, "main", "X/y.kt") { n++; throw GithubAbfrage.GithubFehler(if (n == 1) 404 else 403, "") })
    }

    @Test fun kodiertSonderzeichenImPfad() {
        assertEquals("Ordner%20mit/%C3%BCber.kt", RepoNichtGefunden.kodiert("Ordner mit/über.kt"))
        assertFalse(RepoNichtGefunden.kodiert("a b").contains("+"))
    }
}
