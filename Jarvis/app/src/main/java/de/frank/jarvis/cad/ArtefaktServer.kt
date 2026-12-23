package de.frank.jarvis.cad

import android.content.Context
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.observability.Logbuch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Löscht das Artefakt eines gelöschten Teils auf Franks Server (Seite, Fotos, frühere Formen). Ohne Verbindung bleibt die Löschung vorgemerkt
 * und wird beim nächsten Öffnen des Drucker-Skills nachgeholt.
 */
object ArtefaktServer {
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val netz by lazy { OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build() }
    private fun merk(c: Context) = c.getSharedPreferences("cad_skill", Context.MODE_PRIVATE)

    private fun offen(c: Context): Set<String> = merk(c).getStringSet("server_loeschen", emptySet()).orEmpty().toSet()

    @Synchronized
    private fun aendern(c: Context, wie: (Set<String>) -> Set<String>) { merk(c).edit().putStringSet("server_loeschen", wie(offen(c))).commit() }

    fun loeschen(c: Context, id: String) { aendern(c) { it + id }; nachholen(c) }

    fun nachholen(c: Context) {
        val app = c.applicationContext
        bereich.launch {
            val e = Einstellungen.get(app)
            if (e.serverHost.isBlank() || e.geheimnis.isBlank()) return@launch
            offen(app).forEach { id ->
                runCatching {
                    netz.newCall(Request.Builder().url("https://${e.serverHost}/j/${e.geheimnis}/cad/projekt/$id").delete().build()).execute().use { r ->
                        // 404 mit „fehlt“ und 410: Dort liegt nichts (mehr).
                        if (r.isSuccessful || r.code == 410 || (r.code == 404 && r.body?.string().orEmpty().contains("fehlt"))) { aendern(app) { it - id }; Logbuch.aktion("Drucker-Skill", "Artefakt auf dem Server gelöscht") }
                    }
                }
            }
        }
    }
}
