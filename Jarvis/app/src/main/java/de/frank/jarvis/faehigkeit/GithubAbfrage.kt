package de.frank.jarvis.faehigkeit

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Der eine, nur lesende Weg zur GitHub-API (repo_lesen und das OpenLauncher-Angebot). Ohne Context, damit Tests ihn
 * mit einem Testserver prüfen können. Der Schlüssel selbst steht nie in einer Meldung.
 *
 * Hintergrund (11.12.2026): Ein eingetragener Schlüssel ließ jede Abfrage mit 401 scheitern, auch das vorher anonym
 * mögliche Lesen. Darum wird ein mitkopiertes Beiwerk (Anführungszeichen, „Bearer “, Zeilenumbrüche, unsichtbare
 * Zeichen) entfernt und bei 401 gesagt, ob der Wert überhaupt die Form eines GitHub-Schlüssels hat.
 */
object GithubAbfrage {
    const val API = "https://api.github.com"
    const val JSON = "application/vnd.github+json"
    const val ROH = "application/vnd.github.raw+json"

    /** [code] 0 = gar nicht gesendet (Schlüssel nicht sendbar). */
    class GithubFehler(val code: Int, text: String) : Exception(text)

    const val UNGUELTIG = "Der GitHub-Schlüssel von Jarvis ist ungültig oder abgelaufen. Frank muss ihn in den Einstellungen erneuern."
    const val FORM_HINWEIS = " Der eingetragene Wert hat nicht die Form eines GitHub-Schlüssels (beginnt mit ghp_ oder github_pat_), vermutlich unvollständig oder falsch kopiert."
    const val NICHT_SENDBAR = "Der eingetragene GitHub-Schlüssel enthält Zeichen, die in keinem GitHub-Schlüssel vorkommen (vermutlich beim Kopieren mitgekommen). " +
        "Frank muss ihn in den Einstellungen unter Konten und APIs neu einfügen."

    /** Zeichen, die beim Kopieren aus Apps oder Webseiten mitkommen und unsichtbar sind (kein Leerraum im Sinne von Kotlin). */
    private val UNSICHTBAR = setOf('​', '‌', '‍', '⁠', '﻿', '­')
    private val VORSATZ = Regex("^(authorization\\s*:\\s*)?(bearer|token)\\s+", RegexOption.IGNORE_CASE)
    private val ANFUEHRUNG = "\"'`„“”‚‘’«»"
    private val FORM = Regex("gh[pousr]_[A-Za-z0-9]{30,251}|github_pat_[A-Za-z0-9_]{40,245}")

    /**
     * Der Schlüssel, wie GitHub ihn erwartet: ohne Anführungszeichen, ohne vorangestelltes „Bearer “/„token “
     * (auch „Authorization: Bearer …“), ohne Leerraum, Zeilenumbrüche, Steuer- und unsichtbare Zeichen.
     */
    fun schluessel(roh: String): String {
        var t = roh.filterNot { it in UNSICHTBAR }.trim().trim { it in ANFUEHRUNG }.trim()
        t = VORSATZ.replace(t, "").trim().trim { it in ANFUEHRUNG }
        return t.filterNot { it.isWhitespace() || it.isISOControl() }
    }

    /** Hat [t] die Form eines GitHub-Schlüssels (klassisch ghp_…, OAuth/App gho_/ghu_/ghs_/ghr_, fein granular github_pat_…)? */
    fun formPasst(t: String): Boolean = FORM.matches(t)

    /** Nur GET: Jarvis schreibt nie ins Repo. Netzfehler kommen unverändert als IOException (zentral als Netzunterbrechung eingeordnet). */
    fun abfragen(client: OkHttpClient, pfad: String, tokenRoh: String, akzeptiere: String = JSON, basis: String = API): String {
        val token = schluessel(tokenRoh)
        if (token.any { it < '!' || it > '~' }) throw GithubFehler(0, NICHT_SENDBAR)
        val anfrage = Request.Builder().url(basis + pfad)
            .header("Accept", akzeptiere).header("X-GitHub-Api-Version", "2022-11-28").header("User-Agent", "Jarvis")
            .apply { if (token.isNotEmpty()) header("Authorization", "Bearer $token") }
            .get().build()
        client.newCall(anfrage).execute().use { antwort ->
            val text = antwort.body?.string().orEmpty()
            if (antwort.isSuccessful) return text
            val grund = runCatching { JSONObject(text).optString("message") }.getOrDefault("").take(200)
            throw GithubFehler(antwort.code, when {
                antwort.code == 401 -> UNGUELTIG + (if (token.isNotEmpty() && !formPasst(token)) FORM_HINWEIS else "") + (if (grund.isNotEmpty()) " (GitHub: $grund)" else "")
                (antwort.code == 403 || antwort.code == 429) && antwort.header("x-ratelimit-remaining") == "0" ->
                    "Die Abfragegrenze von GitHub ist erreicht" + (if (token.isEmpty()) " (ohne Schlüssel 60 Abfragen je Stunde; mit GitHub-Schlüssel in den Einstellungen sind es 5000)." else ". In einigen Minuten erneut versuchen.")
                antwort.code == 403 -> "GitHub verweigert das; dem Schlüssel fehlt vermutlich die Berechtigung ($grund)."
                antwort.code == 404 -> "Auf GitHub nicht gefunden (Pfad oder Zweig prüfen)."
                else -> "GitHub meldet Fehler ${antwort.code}: $grund"
            })
        }
    }
}
