package de.frank.jarvis.faehigkeit

import org.json.JSONObject

/**
 * KI-Aufbereitung jedes Nachtrags vor der Übermittlung (Franks Auftrag ZL6E4, 04.12.2026): Aus Franks eingesprochenen oder getippten
 * Worten wird eine präzise, vollständige, professionell formulierte Programmieranweisung auf Deutsch, in derselben Qualität wie ein
 * neuer Auftrag ([ProgrammierFaehigkeit.AUFTRAGS_REGELN]). Grundlage sind der ursprüngliche Auftrag, frühere Nachträge und das Gespräch.
 * Gesendet und angezeigt wird nur das Ergebnis; scheitert die Aufbereitung, geht nichts raus. Rein und ohne Android.
 */
object NachtragsAufbereitung {
    /** So lange darf die Aufbereitung höchstens dauern; danach gilt sie als gescheitert und nichts wird gesendet. */
    const val ZEITLIMIT_MS = 40_000L

    /** Höchstlänge eines Nachtrags (wie im Auftragsbuch): Angezeigt und gesendet wird genau dieser Text. */
    const val HOECHSTENS = 4_000

    val ANWEISUNG = "Du bereitest für Jarvis, Franks Assistenten, einen NACHTRAG zu einem laufenden Programmierauftrag auf, bevor er an den " +
        "Programmierer geht (eine KI-Programmiersitzung wie Claude Code oder Codex, die nur diesen Text, den ursprünglichen Auftrag und frühere " +
        "Nachträge kennt). Frank hat den Nachtrag meist eingesprochen: Die Mitschrift ist umgangssprachlich, unstrukturiert und kann " +
        "Spracherkennungsfehler enthalten.\n" +
        "ZIEL: eine präzise, vollständige, verständliche und professionell formulierte Programmieranweisung auf Deutsch, die Franks tatsächliche " +
        "Absicht genau trifft, damit der Programmierer ohne Rückfrage versteht, was umgesetzt werden soll. Nicht nur sprachlich glätten, sondern " +
        "als optimale Anweisung aufbereiten.\n" +
        "REGELN:\n" +
        "1. Franks eigene Worte sind maßgeblich. Ein ENTWURF des Gesprächsmodells ist nur Hilfe; widerspricht er Franks Worten, gelten Franks Worte. " +
        "Sind Franks Worte nur eine Bestätigung („ja, mach das“), gilt der Inhalt aus Entwurf und Gespräch.\n" +
        "2. Nutze URSPRÜNGLICHEN AUFTRAG, FRÜHERE NACHTRÄGE und GESPRÄCH, um Bezüge aufzulösen („das da“, „wie vorhin“, „der Knopf“) und eindeutige " +
        "Spracherkennungsfehler zu korrigieren (falsch gehörte App-, Funktions- und Fachbegriffe, die aus dem Kontext eindeutig sind). Eigennamen " +
        "nie durch ähnlich klingende ersetzen; Franks Programmiermodelle heißen ${ProgrammiererVorlage.MODELL_OPTIONEN.joinToString(", ") { it.second }} " +
        "(„Sol“ ist Sol 6.2, nie „Sonnet“).\n" +
        "3. Erhalte jede Anforderung, jeden Wunsch, jedes Detail, jede Einschränkung, jede Zahl, jeden Namen und jeden genannten Zusammenhang. " +
        "Lass nichts Inhaltliches weg, auch keine Nebenbemerkung, die das Ergebnis beeinflusst.\n" +
        "4. Ergänze nur, was sich aus dem Kontext eindeutig ergibt. Erfinde keine Anforderungen, ändere Franks Absicht nicht, gib keine Lösungswege, " +
        "Umsetzungsschritte oder Dateipfade vor, die Frank nicht selbst nennt. Vermutungen nur als „Vermutung:“ markiert.\n" +
        "5. Streiche Füllwörter, Wiederholungen, Versprecher und Selbstkorrekturen (es gilt Franks letzte Fassung), Anreden an Jarvis und Floskeln " +
        "zur Übermittlung („schick das als Nachtrag“, „sag dem Programmierer“).\n" +
        "6. Verbessere Grammatik, Rechtschreibung, Satzbau und Ausdruck. Gliedere: zuerst in einem Satz, was zusätzlich oder anders werden soll; " +
        "dann die Anforderungen, bei mehreren als kurze Liste mit „- “; zuletzt, wenn Frank ein bestehendes Verhalten erkennbar behalten will, " +
        "„Unverändert lassen: …“. Woran man erkennt, dass es fertig ist, nur wenn Frank es sagt oder es eindeutig folgt.\n" +
        "7. Allgemein für Programmieraufträge gilt: " + ProgrammierFaehigkeit.AUFTRAGS_REGELN + "\n" +
        "8. Trennt Frank eigenständige Aufgaben mit „ ; “, bleiben sie getrennt, in derselben Reihenfolge, jeweils durch „ ; “ getrennt; sonst kein „ ; “.\n" +
        "9. Schreib als direkte Anweisung an den Programmierer, ohne Überschrift, Anrede, Fettdruck oder Kommentar zur Aufbereitung. Höchstens " +
        "$HOECHSTENS Zeichen. Anhänge (Fotos, Dateien) gehen von selbst mit; erwähne sie nur, wo Frank sich darauf bezieht.\n" +
        "10. Rückfrage nur im Ausnahmefall: wenn Franks Absicht auch mit dem Kontext nicht erkennbar ist und jede Formulierung raten müsste. " +
        "Kleinere Unklarheiten löst du mit der naheliegenden Deutung.\n" +
        "Antworte ausschließlich mit JSON ohne Codeblock: {\"nachtrag\":\"<der aufbereitete Nachtrag>\"} oder nur im Ausnahmefall " +
        "{\"rueckfrage\":\"<eine kurze Frage an Frank>\"}."

    /** Eine Zeile des Gesprächs als Kontext: wer ([frank] oder Jarvis/Programmierer) und was. */
    data class Zeile(val frank: Boolean, val text: String)

    /** Was die Aufbereitung liefert. */
    sealed interface Antwort {
        data class Text(val text: String) : Antwort
        data class Rueckfrage(val frage: String) : Antwort
    }

    /** Ohne Inhalt (nur Anhänge) gibt es nichts aufzubereiten. */
    const val NUR_ANHAENGE = "Siehe die Anhänge."

    /** Braucht [roh] eine Aufbereitung? Nicht der Platzhalter für reine Anhänge. */
    fun noetig(roh: String): Boolean = roh.trim() != NUR_ANHAENGE && roh.any { it.isLetterOrDigit() }

    private fun block(titel: String, inhalt: String) = if (inhalt.isBlank()) "" else "$titel\n${inhalt.trim()}\n\n"

    /**
     * Die Eingabe ans Modell. [roh] = Franks eigene Worte, [entwurf] = Fassung des Gesprächsmodells (null über den Knopf), [auftrag] = der
     * ungekürzte ursprüngliche Auftrag, [fruehere] = frühere Nachträge (älteste zuerst), [sitzung] und [aufruf] = Gesprächszeilen der
     * Programmier-Session bzw. des Gesprächs, aus dem der Nachtrag kommt (leer, wenn dasselbe), [anhaenge] = Zahl der Anhänge.
     */
    fun eingabe(roh: String, entwurf: String?, app: String, auftrag: String, fruehere: List<String>, sitzung: List<Zeile>, aufruf: List<Zeile>, anhaenge: Int): String {
        fun verlauf(z: List<Zeile>, max: Int): String {
            val zeilen = z.filter { it.text.isNotBlank() }.map { (if (it.frank) "Frank: " else "Jarvis/Programmierer: ") + it.text.trim().take(1_200) }
            val sb = ArrayList<String>()
            var summe = 0
            for (t in zeilen.asReversed()) { if (summe + t.length > max) break; sb += t; summe += t.length }
            return sb.asReversed().joinToString("\n")
        }
        return "APP: $app\n\n" +
            block("URSPRÜNGLICHER AUFTRAG:", auftrag.take(8_000)) +
            block("FRÜHERE NACHTRÄGE (älteste zuerst):", fruehere.takeLast(8).joinToString("\n") { "- " + it.trim().take(1_500).replace("\n", " ") }) +
            block("GESPRÄCH DER PROGRAMMIER-SESSION (neueste zuletzt, nur Kontext):", verlauf(sitzung, 5_000)) +
            block("GESPRÄCH, AUS DEM DER NACHTRAG KOMMT (neueste zuletzt, nur Kontext):", verlauf(aufruf, 2_500)) +
            (if (anhaenge > 0) "ANHÄNGE: $anhaenge Datei(en) gehen mit dem Nachtrag mit.\n\n" else "") +
            block("ENTWURF DES GESPRÄCHSMODELLS (nur Hilfe):", entwurf.orEmpty().takeIf { it.trim() != roh.trim() }.orEmpty()) +
            "FRANKS EIGENE WORTE (maßgeblich, aufzubereiten):\n${roh.trim()}"
    }

    /** Liest die Modellantwort; null = unbrauchbar (leer, kaputtes JSON ohne Text), dann wird nichts gesendet. */
    fun auswerten(antwort: String?): Antwort? {
        val t = antwort?.trim()?.removePrefix("```json")?.removePrefix("```")?.removeSuffix("```")?.trim().orEmpty()
        if (t.isEmpty()) return null
        val a = t.indexOf('{')
        val b = t.lastIndexOf('}')
        val j = if (a >= 0 && b > a) runCatching { JSONObject(t.substring(a, b + 1)) }.getOrNull() else null
        // Ohne gültiges JSON gilt die Aufbereitung als gescheitert: Erklärungen oder Fragen des Modells gehen nie als Nachtrag raus.
        if (j == null) return null
        j.optString("rueckfrage").trim().takeIf { it.length >= 3 }?.let { return Antwort.Rueckfrage(it) }
        // Nie still kürzen: Ist die Fassung zu lang, entscheidet der Aufrufer (Fehler statt fehlender Anforderungen).
        return j.optString("nachtrag").trim().takeIf { it.length >= 3 }?.let { Antwort.Text(it) }
    }

    /** Vergleichsschlüssel der Rohfassung: Dieselben Worte binnen 30 Minuten werden nicht neu aufbereitet, sondern wie zuvor gesendet (kein Doppel). */
    fun rohSchluessel(roh: String, entwurf: String?): String =
        (roh + "\n" + entwurf.orEmpty()).lowercase().replace(Regex("\\s+"), " ").trim()
}
