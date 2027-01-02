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

    /** [code] 0 = gar nicht gesendet (Schlüssel nicht sendbar). [warteMs]: Abfragegrenze, so lange noch (null = keine oder unbekannt). */
    class GithubFehler(val code: Int, text: String, val warteMs: Long? = null) : Exception(text)

    /** Einer für die ganze App: Das Kontingent gilt je Schlüssel, nicht je Aufrufer. */
    private val TAKT = GithubTakt(uhr = { android.os.SystemClock.elapsedRealtime() })

    const val ORT = "in den Einstellungen unter Konten und APIs → GitHub"
    const val UNGUELTIG = "Der GitHub-Schlüssel von Jarvis ist ungültig oder abgelaufen. Frank muss ihn $ORT erneuern."
    const val FORM_HINWEIS = " Der eingetragene Wert hat nicht die Form eines GitHub-Schlüssels (beginnt mit ghp_ oder github_pat_), vermutlich unvollständig oder falsch kopiert."
    const val NICHT_SENDBAR = "Der eingetragene GitHub-Schlüssel enthält Zeichen, die in keinem GitHub-Schlüssel vorkommen (vermutlich beim Kopieren mitgekommen). " +
        "Frank muss ihn $ORT neu einfügen."

    /**
     * Nur GET: Jarvis schreibt nie ins Repo. Netzfehler kommen unverändert als IOException (zentral als Netzunterbrechung eingeordnet).
     * [ohneSchluessel] != null: Lehnt GitHub den Schlüssel ab (401) oder ist er nicht sendbar, wird einmal ohne Schlüssel gelesen
     * (öffentliches Repo). Gelingt das, bekommt [ohneSchluessel] den ursprünglichen Fehler; scheitert es, kommt der ursprüngliche Fehler.
     * Ist die Abfragegrenze erreicht, wartet der Aufruf bis zu gut einer Minute auf das nächste Kontingent ([GithubTakt]); [beiPause] erfährt es.
     * [takt] = null: nie warten. Ohne Schlüssel gilt das immer: Dort zählt GitHub je IP-Adresse, nach einem Netzwechsel ist wieder Platz.
     */
    fun abfragen(
        client: OkHttpClient, pfad: String, tokenRoh: String, akzeptiere: String = JSON, basis: String = API,
        ohneSchluessel: ((GithubFehler) -> Unit)? = null, takt: GithubTakt? = TAKT, beiPause: (Long) -> Unit = {},
    ): String {
        val token = GithubSchluessel.bereinigt(tokenRoh)
        fun senden(t: String): String {
            if (takt == null || t.isEmpty()) return senden(client, basis + pfad, t, akzeptiere) {}
            val topf = GithubTakt.topf(pfad, t)
            return takt.ausfuehren(topf, { GithubFehler(429, grenzText(t, it), it) }, beiPause) { senden(client, basis + pfad, t, akzeptiere) { takt.merke(topf, it) } }
        }
        try {
            if (token.any { it < '!' || it > '~' }) throw GithubFehler(0, NICHT_SENDBAR)
            return senden(token)
        } catch (f: GithubFehler) {
            if (ohneSchluessel == null || token.isEmpty() || (f.code != 401 && f.code != 0)) throw f
            val text = try { senden("") } catch (_: GithubFehler) { throw f } catch (_: java.io.IOException) { throw f }
            ohneSchluessel(f)
            return text
        }
    }

    private fun grenzText(token: String, warteMs: Long?): String = "Die Abfragegrenze von GitHub ist erreicht" + when {
        token.isEmpty() -> " (ohne Schlüssel 60 Abfragen je Stunde; mit GitHub-Schlüssel in den Einstellungen sind es 5000)."
        warteMs == null -> ". In einigen Minuten erneut versuchen."
        warteMs < 90_000L -> ". Wieder möglich in etwa ${(warteMs + 999) / 1000} Sekunden."
        else -> ". Wieder möglich in etwa ${(warteMs + 59_999) / 60_000} Minuten."
    }

    /** [aufgebraucht] bekommt nach einer erfolgreichen Antwort die Wartezeit, wenn sie die letzte des Kontingents war. */
    private fun senden(client: OkHttpClient, url: String, token: String, akzeptiere: String, aufgebraucht: (Long) -> Unit): String {
        val anfrage = Request.Builder().url(url)
            .header("Accept", akzeptiere).header("X-GitHub-Api-Version", "2022-11-28").header("User-Agent", "Jarvis")
            .apply { if (token.isNotEmpty()) header("Authorization", "Bearer $token") }
            .get().build()
        client.newCall(anfrage).execute().use { antwort ->
            val text = antwort.body?.string().orEmpty()
            val warteMs = GithubTakt.warteMs(antwort.headers, System.currentTimeMillis())
            if (antwort.isSuccessful) { warteMs?.let(aufgebraucht); return text }
            val grund = runCatching { JSONObject(text).optString("message") }.getOrDefault("").trim().take(200)
            val grenze = antwort.header("x-ratelimit-remaining") == "0" || antwort.code == 429 || antwort.header("retry-after") != null ||
                grund.contains("rate limit", ignoreCase = true)
            throw GithubFehler(antwort.code, when {
                antwort.code == 401 -> UNGUELTIG + (if (token.isNotEmpty() && !GithubSchluessel.formPasst(token)) FORM_HINWEIS else "") + (if (grund.isNotEmpty()) " (GitHub: $grund)" else "")
                (antwort.code == 403 || antwort.code == 429) && grenze -> grenzText(token, warteMs)
                antwort.code == 403 -> "GitHub verweigert das; dem Schlüssel fehlt vermutlich die Berechtigung" + (if (grund.isNotEmpty()) " ($grund)." else ".")
                antwort.code == 404 -> "Auf GitHub nicht gefunden (Pfad oder Zweig prüfen)."
                else -> "GitHub meldet Fehler ${antwort.code}" + (if (grund.isNotEmpty()) ": $grund" else ".")
            }, warteMs.takeIf { (antwort.code == 403 || antwort.code == 429) && grenze })
        }
    }
}
