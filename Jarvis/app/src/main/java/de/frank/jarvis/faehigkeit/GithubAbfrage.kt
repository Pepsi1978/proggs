package de.frank.jarvis.faehigkeit

import de.frank.jarvis.data.GithubSchluessel
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Der eine, nur lesende Weg zur GitHub-API (repo_lesen und das OpenLauncher-Angebot). Ohne Context, damit Tests ihn
 * mit einem Testserver prüfen können. Der Schlüssel selbst steht nie in einer Meldung.
 *
 * Hintergrund (11.12.2026): Ein eingetragener Schlüssel ließ jede Abfrage mit 401 scheitern, auch das vorher anonym
 * mögliche Lesen. Darum wird mitkopiertes Beiwerk entfernt ([GithubSchluessel.bereinigt]), bei 401 gesagt, ob der Wert
 * überhaupt die Form eines GitHub-Schlüssels hat, und wo erlaubt einmal ohne Schlüssel gelesen. Der abgelehnte
 * Schlüssel wird dabei nie verschwiegen: Der Aufrufer bekommt den Fehler über `ohneSchluessel` und meldet ihn.
 */
object GithubAbfrage {
    const val API = "https://api.github.com"
    const val JSON = "application/vnd.github+json"
    const val ROH = "application/vnd.github.raw+json"

    /** [code] 0 = gar nicht gesendet (Schlüssel nicht sendbar). */
    class GithubFehler(val code: Int, text: String) : Exception(text)

    const val ORT = "in den Einstellungen unter Konten und APIs → GitHub"
    const val UNGUELTIG = "Der GitHub-Schlüssel von Jarvis ist ungültig oder abgelaufen. Frank muss ihn $ORT erneuern."
    const val FORM_HINWEIS = " Der eingetragene Wert hat nicht die Form eines GitHub-Schlüssels (beginnt mit ghp_ oder github_pat_), vermutlich unvollständig oder falsch kopiert."
    const val NICHT_SENDBAR = "Der eingetragene GitHub-Schlüssel enthält Zeichen, die in keinem GitHub-Schlüssel vorkommen (vermutlich beim Kopieren mitgekommen). " +
        "Frank muss ihn $ORT neu einfügen."

    /**
     * Nur GET: Jarvis schreibt nie ins Repo. Netzfehler kommen unverändert als IOException (zentral als Netzunterbrechung eingeordnet).
     * [ohneSchluessel] != null: Lehnt GitHub den Schlüssel ab (401) oder ist er nicht sendbar, wird einmal ohne Schlüssel gelesen
     * (öffentliches Repo). Gelingt das, bekommt [ohneSchluessel] den ursprünglichen Fehler; scheitert es, kommt der ursprüngliche Fehler.
     */
    fun abfragen(
        client: OkHttpClient, pfad: String, tokenRoh: String, akzeptiere: String = JSON, basis: String = API,
        ohneSchluessel: ((GithubFehler) -> Unit)? = null,
    ): String {
        val token = GithubSchluessel.bereinigt(tokenRoh)
        try {
            if (token.any { it < '!' || it > '~' }) throw GithubFehler(0, NICHT_SENDBAR)
            return senden(client, basis + pfad, token, akzeptiere)
        } catch (f: GithubFehler) {
            if (ohneSchluessel == null || token.isEmpty() || (f.code != 401 && f.code != 0)) throw f
            val text = try { senden(client, basis + pfad, "", akzeptiere) } catch (_: Exception) { throw f }
            ohneSchluessel(f)
            return text
        }
    }

    private fun senden(client: OkHttpClient, url: String, token: String, akzeptiere: String): String {
        val anfrage = Request.Builder().url(url)
            .header("Accept", akzeptiere).header("X-GitHub-Api-Version", "2022-11-28").header("User-Agent", "Jarvis")
            .apply { if (token.isNotEmpty()) header("Authorization", "Bearer $token") }
            .get().build()
        client.newCall(anfrage).execute().use { antwort ->
            val text = antwort.body?.string().orEmpty()
            if (antwort.isSuccessful) return text
            val grund = runCatching { JSONObject(text).optString("message") }.getOrDefault("").trim().take(200)
            val grenze = antwort.header("x-ratelimit-remaining") == "0" || antwort.code == 429 || antwort.header("retry-after") != null ||
                grund.contains("rate limit", ignoreCase = true)
            throw GithubFehler(antwort.code, when {
                antwort.code == 401 -> UNGUELTIG + (if (token.isNotEmpty() && !GithubSchluessel.formPasst(token)) FORM_HINWEIS else "") + (if (grund.isNotEmpty()) " (GitHub: $grund)" else "")
                (antwort.code == 403 || antwort.code == 429) && grenze ->
                    "Die Abfragegrenze von GitHub ist erreicht" + (if (token.isEmpty()) " (ohne Schlüssel 60 Abfragen je Stunde; mit GitHub-Schlüssel in den Einstellungen sind es 5000)." else ". In einigen Minuten erneut versuchen.")
                antwort.code == 403 -> "GitHub verweigert das; dem Schlüssel fehlt vermutlich die Berechtigung" + (if (grund.isNotEmpty()) " ($grund)." else ".")
                antwort.code == 404 -> "Auf GitHub nicht gefunden (Pfad oder Zweig prüfen)."
                else -> "GitHub meldet Fehler ${antwort.code}" + (if (grund.isNotEmpty()) ": $grund" else ".")
            })
        }
    }
}
