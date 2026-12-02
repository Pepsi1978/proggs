package de.frank.jarvis.govee

import android.content.Context
import java.io.File
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Bluetooth-Protokoll der Govee-Lampen, aus Govee Home 7.5.12 (Modul pact_h6020) nachgebaut und am 02.12.2026 an Franks H6022 bestätigt.
 *
 * Rahmen: 20 Byte `[Kennung][Befehl][Daten …][XOR über Byte 0..18]`; 0x33 schreibt, 0xAA liest (Antwort mit gleichem Befehl), 0xEE meldet von selbst
 * (`ee 30 01 <an>` an/aus, `ee 11 <0=ok>` WLAN), 0xA3 sind Mehrteil-Szenen.
 * Verschlüsselung (Flag 0x40 in den Herstellerdaten; Klartext wird quittiert, aber ignoriert): Handshake `E7 01` und `E7 02` mit dem App-Schlüssel
 * „MakingLifeSmarte“, die Antwort auf `E7 01` trägt in Byte 2..17 den Sitzungsschlüssel. Je Rahmen Byte 0..15 AES-128-ECB, Byte 16..19 RC4 (neu je Rahmen).
 * Die Prüfsumme gehört zum Klartext. Ohne Verkehr trennt die Lampe nach etwa 10 s; Keepalive `aa 01` alle 2 s.
 */
object GoveeProtokoll {
    val DIENST: UUID = UUID.fromString("00010203-0405-0607-0809-0a0b0c0d1910")
    val SCHREIB: UUID = UUID.fromString("00010203-0405-0607-0809-0a0b0c0d2b11")
    val MELDE: UUID = UUID.fromString("00010203-0405-0607-0809-0a0b0c0d2b10")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private val APP_SCHLUESSEL = "MakingLifeSmarte".toByteArray(Charsets.US_ASCII)
    private val zufall = SecureRandom()

    const val KELVIN_MIN = 2700
    const val KELVIN_MAX = 6500

    fun rahmen(vararg werte: Int, zufaellig: Boolean = false): ByteArray {
        val b = ByteArray(20)
        werte.forEachIndexed { i, v -> if (i < 19) b[i] = v.toByte() }
        if (zufaellig) for (i in werte.size until 19) b[i] = zufall.nextInt(256).toByte()
        var x = 0
        for (i in 0 until 19) x = x xor (b[i].toInt() and 0xFF)
        b[19] = x.toByte()
        return b
    }

    private fun rc4(daten: ByteArray, schluessel: ByteArray): ByteArray {
        val s = IntArray(256) { it }
        var j = 0
        for (i in 0 until 256) { j = (j + s[i] + (schluessel[i % schluessel.size].toInt() and 0xFF)) and 0xFF; val t = s[i]; s[i] = s[j]; s[j] = t }
        var i = 0; j = 0
        return ByteArray(daten.size) { n ->
            i = (i + 1) and 0xFF; j = (j + s[i]) and 0xFF
            val t = s[i]; s[i] = s[j]; s[j] = t
            (daten[n].toInt() xor s[(s[i] + s[j]) and 0xFF]).toByte()
        }
    }

    private fun aes(modus: Int, block: ByteArray, schluessel: ByteArray): ByteArray =
        Cipher.getInstance("AES/ECB/NoPadding").apply { init(modus, SecretKeySpec(schluessel, "AES")) }.doFinal(block)

    fun verschluesseln(r: ByteArray, schluessel: ByteArray = APP_SCHLUESSEL): ByteArray =
        aes(Cipher.ENCRYPT_MODE, r.copyOfRange(0, 16), schluessel) + rc4(r.copyOfRange(16, 20), schluessel)

    fun entschluesseln(r: ByteArray, schluessel: ByteArray = APP_SCHLUESSEL): ByteArray =
        if (r.size != 20) r else aes(Cipher.DECRYPT_MODE, r.copyOfRange(0, 16), schluessel) + rc4(r.copyOfRange(16, 20), schluessel)

    fun handshake1() = verschluesseln(rahmen(0xE7, 0x01, zufaellig = true))
    fun handshake2() = verschluesseln(rahmen(0xE7, 0x02, zufaellig = true))

    // ------------------------------------------------------------------ Befehle (Klartext)

    fun an(an: Boolean) = rahmen(0x33, 0x01, if (an) 1 else 0)
    fun helligkeit(prozent: Int) = rahmen(0x33, 0x04, prozent.coerceIn(1, 100))
    fun keepalive() = rahmen(0xAA, 0x01)

    /** Farbe: Modus 0x0D, RGB, dann Kelvin 0 (kein Weiß). */
    fun farbe(rgb: Int) = rahmen(0x33, 0x05, 0x0D, (rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF, 0, 0, 0, 0, 0)

    /** Weißton: RGB muss 0 sein (mit Weiß-RGB setzt die Lampe 6500 K), Kelvin big-endian; die Weiß-Farbe berechnet die Lampe selbst. */
    fun weiss(kelvin: Int): ByteArray {
        val k = kelvin.coerceIn(KELVIN_MIN, KELVIN_MAX)
        val w = kelvinRgb(k)
        return rahmen(0x33, 0x05, 0x0D, 0, 0, 0, (k shr 8) and 0xFF, k and 0xFF, (w shr 16) and 0xFF, (w shr 8) and 0xFF, w and 0xFF)
    }

    /** Musikmodus der H6022 (eigene Kennungen, nicht die allgemeinen Govee-V3-Kennungen). Empfindlichkeit 0..100. */
    fun musik(modus: Int, empfindlichkeit: Int) = rahmen(0x33, 0x05, 0x13, modus, empfindlichkeit.coerceIn(0, 100))

    val MUSIK = listOf("Energetisch" to 0x39, "Rhythmus" to 0x38, "Spektrum" to 0x54, "Rollen" to 0x63, "Trennung" to 0x55, "Hüpfen" to 0x33, "Brunnen" to 0x64, "Meteor" to 0x65)

    /** Szene: Mehrteil-Paket aus dem Govee-Katalog (falls vorhanden) und danach die Auswahl `33 05 04 <Code LE>`. */
    fun szene(s: Szene): List<ByteArray> {
        val liste = mutableListOf<ByteArray>()
        val roh = s.param?.let { runCatching { android.util.Base64.decode(it, android.util.Base64.DEFAULT) }.getOrNull() }
        if (roh != null && roh.isNotEmpty()) {
            // H6022: 0x41 → „58 5A“ (Profi-/Graffiti-Szenen), 0x00 → „04“
            val daten = (if ((roh[0].toInt() and 0xFF) == 0x41) byteArrayOf(0x58, 0x5A) else byteArrayOf(0x04)) + roh.copyOfRange(1, roh.size)
            val n = (daten.size + 2 + 16) / 17
            val rumpf = byteArrayOf(0x01, n.toByte()) + daten
            for (i in 0 until n) {
                val teil = rumpf.copyOfRange(i * 17, minOf(rumpf.size, (i + 1) * 17))
                liste += rahmen(0xA3, if (i == n - 1) 0xFF else i, *teil.map { it.toInt() and 0xFF }.toIntArray())
            }
        }
        liste += rahmen(0x33, 0x05, 0x04, s.code and 0xFF, (s.code shr 8) and 0xFF)
        return liste
    }

    /** Ungefähre RGB-Darstellung eines Weißtons (für Anzeige und Weiß-Tripel). */
    fun kelvinRgb(kelvin: Int): Int {
        val t = kelvin / 100.0
        val r = if (t <= 66) 255.0 else (329.698727446 * Math.pow(t - 60, -0.1332047592)).coerceIn(0.0, 255.0)
        val g = (if (t <= 66) 99.4708025861 * Math.log(t) - 161.1195681661 else 288.1221695283 * Math.pow(t - 60, -0.0755148492)).coerceIn(0.0, 255.0)
        val b = (if (t >= 66) 255.0 else if (t <= 19) 0.0 else 138.5177312231 * Math.log(t - 10) - 305.0447927307).coerceIn(0.0, 255.0)
        return (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()
    }

    // ------------------------------------------------------------------ Zustand

    enum class Modus { FARBE, WEISS, SZENE, MUSIK, ANDERS }

    /** Antwort auf `aa 05 01`: `aa 05 <Untermodus> …`. */
    data class ModusInfo(val modus: Modus, val rgb: Int = 0, val kelvin: Int = 0, val szene: Int = 0, val musik: Int = 0)

    fun modusLesen(a: ByteArray): ModusInfo {
        fun u(i: Int) = a[i].toInt() and 0xFF
        return when (u(2)) {
            0x0D, 0x15 -> {
                val rgb = (u(3) shl 16) or (u(4) shl 8) or u(5)
                val k = (u(6) shl 8) or u(7)
                if (rgb == 0 && k > 0) ModusInfo(Modus.WEISS, kelvin = k) else ModusInfo(Modus.FARBE, rgb = rgb)
            }
            0x04 -> ModusInfo(Modus.SZENE, szene = u(3) or (u(4) shl 8))
            0x13 -> ModusInfo(Modus.MUSIK, musik = u(3))
            else -> ModusInfo(Modus.ANDERS)
        }
    }

    // ------------------------------------------------------------------ Szenen-Katalog

    data class Szene(val name: String, val kategorie: String, val code: Int, val param: String?)

    @Volatile private var katalogCache: List<Szene>? = null

    private fun katalogDatei(c: Context, sku: String) = File(c.applicationContext.filesDir, "govee_szenen_$sku.json")

    /** Katalog der Szenen (frei abrufbar bei Govee, ohne Anmeldung), einmal geladen und gespeichert. */
    fun szenen(c: Context, sku: String = "H6022", neu: Boolean = false, ohneNetz: Boolean = false): List<Szene> {
        if (!neu) katalogCache?.let { return it }
        val datei = katalogDatei(c, sku)
        var text = if (!neu && datei.exists()) runCatching { datei.readText() }.getOrNull() else null
        if (text == null && ohneNetz) return emptyList()
        if (text == null) {
            text = runCatching {
                OkHttpClient.Builder().callTimeout(java.time.Duration.ofSeconds(40)).build().newCall(
                    Request.Builder().url("https://app2.govee.com/appsku/v1/light-effect-libraries?sku=$sku").header("AppVersion", "7.5.12").header("User-Agent", "okhttp/4.12.0").build(),
                ).execute().use { it.body?.string() }
            }.getOrNull()?.takeIf { it.contains("\"categories\"") }
            text?.let { runCatching { datei.writeText(it) } }
        }
        val liste = mutableListOf<Szene>()
        runCatching {
            val kats = JSONObject(text ?: return emptyList()).getJSONObject("data").getJSONArray("categories")
            for (i in 0 until kats.length()) {
                val k = kats.getJSONObject(i)
                val sz = k.getJSONArray("scenes")
                for (j in 0 until sz.length()) {
                    val s = sz.getJSONObject(j)
                    val le = s.optJSONArray("lightEffects")?.optJSONObject(0) ?: continue
                    liste += Szene(s.optString("sceneName"), k.optString("categoryName"), le.optInt("sceneCode"), le.optString("scenceParam").takeIf { it.isNotBlank() })
                }
            }
        }
        return liste.also { if (it.isNotEmpty()) katalogCache = it }
    }

    /** Deutsche Namen der Kategorien für die Karte. */
    val KATEGORIEN = mapOf("Natural" to "Natur", "Life" to "Alltag", "Festival" to "Feste", "Sleep" to "Schlaf", "Starry Sky" to "Sternenhimmel", "Emotion" to "Stimmung")

    fun szeneSuchen(c: Context, text: String): Szene? {
        val t = text.trim().lowercase()
        if (t.isEmpty()) return null
        val alle = szenen(c)
        val deutsch = mapOf("sonnenaufgang" to "sunrise", "sonnenuntergang" to "sunset", "lesen" to "reading", "weißes licht" to "white light", "nachtlicht" to "night light",
            "sternenhimmel" to "starry sky", "kerze" to "candlelight", "kerzenlicht" to "candlelight", "feuer" to "fire", "wald" to "forest", "meer" to "ocean", "regenbogen" to "rainbow",
            "weihnachten" to "christmas", "schlafen" to "sleep", "entspannen" to "relax", "aurora" to "aurora", "polarlicht" to "aurora")
        val ziel = deutsch[t] ?: t
        return alle.firstOrNull { it.name.equals(ziel, true) } ?: alle.firstOrNull { it.name.lowercase().contains(ziel) }
    }
}
