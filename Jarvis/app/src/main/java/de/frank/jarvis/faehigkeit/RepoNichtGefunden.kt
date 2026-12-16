package de.frank.jarvis.faehigkeit

import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Antwort für repo_lesen, wenn eine angefragte Datei oder ein Ordner auf GitHub nicht existiert (404).
 *
 * Hintergrund (15.12.2026): ChatGPT las parallel mehrere Dateien und riet dabei einen Pfad, den es im Repo nicht gibt.
 * GitHub antwortete richtig mit 404, Jarvis meldete das aber als eigenen Fehler („Jarvis-Fehler: ChatGPT: Repo lesen“),
 * ohne den Pfad zu nennen. Ein falscher Pfad ist eine Eingabe des Modells, kein Fehler von Jarvis: Gibt es den Zweig
 * und den Ordner darüber, bekommt das Modell eine normale Antwort mit Pfad und den vorhandenen Einträgen zum Korrigieren.
 * Ist dagegen schon die oberste Ebene nicht lesbar (falscher Repo-Name, Zweig fehlt, Schlüssel ohne Zugriff, Abfragegrenze),
 * liefert [hinweis] null und der Aufrufer wirft den ursprünglichen Fehler weiter (er wird gemeldet wie bisher).
 * Höchstens zwei zusätzliche Abfragen (Baum des Projektordners, sonst die oberste Ebene), wegen 60 Abfragen je Stunde ohne Schlüssel.
 */
object RepoNichtGefunden {
    private const val EINTRAEGE = 40
    private const val ERSTE_ZEILE_ENDE = " nicht (GitHub: nicht gefunden)."
    private const val GLEICHNAMIG = 10

    /** [holen] fragt einen API-Pfad ab (JSON) und wirft bei Fehlern; [pfad] ist schon bereinigt (ohne führenden Schrägstrich). */
    fun hinweis(repo: String, zweig: String, pfad: String, holen: (String) -> String): String? = runCatching {
        val oben = pfad.substringBefore('/')
        if (pfad.contains('/')) {
            val baum = try {
                JSONObject(holen("/repos/$repo/git/trees/${kodiert(zweig)}:${kodiert(oben)}?recursive=1"))
            } catch (f: GithubAbfrage.GithubFehler) {
                if (f.code != 404) return null
                null
            }
            if (baum != null) {
                val t = baum.getJSONArray("tree")
                val eintraege = (0 until t.length()).map { t.getJSONObject(it) }
                    .map { "$oben/" + it.optString("path") to (it.optString("type") == "tree") } + (oben to true)
                return text(pfad, zweig, eintraege, baum.optBoolean("truncated"))
            }
        }
        val liste = JSONArray(holen("/repos/$repo/contents?ref=${kodiert(zweig)}"))
        val eintraege = (0 until liste.length()).map { liste.getJSONObject(it) }.map { it.optString("name") to (it.optString("type") == "dir") }
        text(pfad, zweig, eintraege, false)
    }.getOrNull()

    /** [eintraege]: vollständige Pfade ab Repo-Wurzel mit „ist Ordner“. */
    private fun text(pfad: String, zweig: String, eintraege: List<Pair<String, Boolean>>, gekuerzt: Boolean): String {
        val ordner = eintraege.filter { it.second }.map { it.first }.toSet()
        // Nächster vorhandener Ordner über dem Pfad; "" = oberste Ebene.
        val teile = pfad.split('/')
        val vorhanden = (teile.size - 1 downTo 1).map { teile.take(it).joinToString("/") }.firstOrNull { it in ordner } ?: ""
        val inhalt = eintraege.filter { (p, _) -> p != vorhanden && (if (vorhanden.isEmpty()) !p.contains('/') else p.startsWith("$vorhanden/") && !p.removePrefix("$vorhanden/").contains('/')) }
            .map { (p, dir) -> p.substringAfterLast('/') + if (dir) "/" else "" }.distinct().sorted()
        val name = teile.last()
        val schreibweise = eintraege.firstOrNull { it.first.equals(pfad, ignoreCase = true) && it.first != pfad }?.first
        val gleichnamig = eintraege.filter { it.first.substringAfterLast('/').equals(name, ignoreCase = true) && it.first != pfad && it.first != schreibweise }.map { it.first }.take(GLEICHNAMIG)
        return buildString {
            append("„$pfad“ gibt es auf Zweig $zweig$ERSTE_ZEILE_ENDE")
            if (schreibweise != null) append("\nGleicher Pfad in anderer Schreibweise: $schreibweise")
            if (gleichnamig.isNotEmpty()) append("\nGleichnamig an anderer Stelle: " + gleichnamig.joinToString(", "))
            append("\n" + (if (vorhanden.isEmpty()) "Oberste Ebene" else "Nächster vorhandener Ordner „$vorhanden“") + " enthält" +
                (if (inhalt.size > EINTRAEGE) " (die ersten $EINTRAEGE von ${inhalt.size})" else "") + ": " + inhalt.take(EINTRAEGE).joinToString(", ").ifEmpty { "nichts" })
            if (gekuerzt) append("\n(GitHub hat die Liste gekürzt; Unterordner mit aktion=dateien einzeln abfragen.)")
            append("\nWeiter mit einem vorhandenen Pfad (aktion=datei oder dateien) oder aktion=suche; nicht raten.")
        }
    }

    /**
     * true = [text] ist diese Nicht-gefunden-Antwort und kein gelesener Dateiinhalt. Wer aus einem fehlerfreien
     * `aktion=datei` schließt, dass die Datei gelesen wurde (Prüfer im [de.frank.jarvis.gedaechtnis.Lernlauf]), muss das ausschließen.
     */
    fun istHinweis(text: String): Boolean = text.startsWith("„") && text.substringBefore('\n').endsWith(ERSTE_ZEILE_ENDE)

    fun kodiert(p: String): String = p.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
}
