package de.frank.wecker

import android.content.ContentProvider
import android.os.Process
import android.os.Binder
import android.content.pm.PackageManager
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Brücke zur App „Jarvis“ (de.frank.jarvis): Wecker lesen UND stellen. Nur Apps mit demselben Signierschlüssel
 * kommen durch; die Prüfung steht im Code ([nurEigeneSignatur]), nicht als Erlaubnis im Manifest.
 *
 * Aufruf: `ContentResolver.call(content://de.frank.genialerwecker.jarvis, methode, null, Bundle("json" → Anfrage))`,
 * Antwort im Bundle unter "json". Fachliche Fehler kommen als `{"fehler": "..."}` zurück.
 *
 * Methoden: `lesen`, `optionen`, `stellen` (neu oder, mit `id`, ändern), `schalten`, `auslassen`, `loeschen`.
 *
 * Gespeichert und geplant wird über den [AlarmScheduler] — derselbe Weg wie der Speichern-Knopf der App,
 * mit denselben Prüfungen. Braucht der Weckablauf Sprache (Aufgaben, Ideen, eigener Text), stößt die Brücke
 * danach die Sprachvorbereitung im Hintergrund an.
 */
class JarvisBruecke : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        nurEigeneSignatur()
        val antwort = runCatching {
            val anfrage = extras?.getString("json")?.takeIf { it.isNotBlank() }?.let(::JSONObject) ?: JSONObject()
            verarbeite(method, anfrage)
        }.getOrElse { fehler -> JSONObject().put("fehler", fehler.message ?: fehler.javaClass.simpleName) }
        return Bundle().apply { putString("json", antwort.toString()) }
    }

    private fun verarbeite(methode: String, a: JSONObject): JSONObject {
        val ctx = context?.applicationContext ?: return fehler("App nicht bereit.")
        val store = AlarmStore.get(ctx)
        val planer = AlarmScheduler(ctx)
        return when (methode) {
            "lesen" -> {
                val alle = store.all().sortedWith(compareBy({ !it.enabled }, { if (it.nextAt > 0) it.nextAt else Long.MAX_VALUE }, { it.hour * 60 + it.minute }))
                JSONObject().put("jetzt", Instant.now().atZone(ZoneId.systemDefault()).toLocalDateTime().toString().take(16))
                    .put("wecker", JSONArray(alle.map { alsJson(it, store) }))
            }

            "optionen" -> JSONObject()
                .put("ablauf", JSONArray(SCHRITTE.map { (kurz, schritt) -> JSONObject().put("id", kurz).put("name", schritt.title).put("beschreibung", BESCHREIBUNG.getValue(schritt)) }))
                .put("toene", JSONArray(Tones.names.map { (id, name) -> JSONObject().put("id", id).put("name", name) }))
                .put("wiederholung", JSONArray(listOf("einmalig", "taeglich", "wochentage (Liste)", "alle X Tage ab einem Startdatum", "monatlich", "jaehrlich")))
                .put("vorgabe_ablauf", JSONArray(if (standardMusik(store) != null) listOf("musik") else listOf("ton", "aufgaben")))
                .put("standard_musik", standardMusik(store)?.musicName ?: JSONObject.NULL)

            "stellen" -> {
                val alt = a.optString("id").takeIf { it.isNotBlank() }?.let { store.get(it) ?: return fehler("Keinen Wecker mit dieser id gefunden.") }
                // „In X Stunden wecken“: Dauer ab genau jetzt, als einmaliger Schlafzeitwecker.
                // 0 oder leer heißt bei vielen Modellen „nicht angegeben“.
                val inMinuten = a.optInt("in_minuten", 0).takeIf { it > 0 }?.also { if (it > IN_MINUTEN_MAX) return fehler("in_minuten darf höchstens $IN_MINUTEN_MAX sein.") }
                if (inMinuten != null && a.optString("uhrzeit").isNotBlank()) return fehler("Entweder uhrzeit oder in_minuten angeben, nicht beides.")
                // Einen wiederholenden oder Sonnenwecker nie still zum einmaligen umbauen: dafür gibt es den eigenen Schlafzeitwecker.
                if (inMinuten != null && alt != null && (alt.repeats || alt.sunMode.isNotBlank()))
                    return fehler("„${alt.name}“ wiederholt sich und bliebe danach dauerhaft einmalig. Für „in X Stunden“ ohne id und suche aufrufen, dann stellt die App den eigenen Schlafzeitwecker.")
                // Kurze Dauern (Nickerchen) bekommen einen eigenen Wecker ohne Lampe und überschreiben nie den nächtlichen Schlafzeitwecker.
                val kurz = inMinuten != null && inMinuten < Schlafzeit.MIN
                val eigenerName = if (inMinuten != null) (if (kurz) KURZ_NAME else SCHLAF_NAME) else null
                val nameFrei = !a.has("name") || a.optString("name").isBlank() || a.optString("name").trim() == eigenerName
                // Ohne eigenen Namen nimmt „in X Stunden“ den bisherigen Wecker gleicher Art wieder, statt die Liste zu füllen.
                val wiederverwendet = if (alt == null && eigenerName != null && nameFrei)
                    store.all().firstOrNull { it.name == eigenerName && it.schlafzeit && it.id !in store.ringing() } else null
                val ersetzt = wiederverwendet?.takeIf { it.enabled && it.schlafzeitAktiv && it.schlafzeitBis > System.currentTimeMillis() }
                val vorhanden = alt ?: wiederverwendet
                val standard = standardMusik(store)
                // Neue Wecker per Sprache wecken mit Franks Standard-MP3 (die des Sonnenaufgangsweckers); ohne sie wie bisher.
                val basis = vorhanden ?: Alarm(steps = if (standard != null) listOf(Step.MUSIC) else listOf(Step.TONE, Step.TASKS)).let { neu ->
                    standard?.let { neu.copy(music = it.music, musicName = it.musicName, musicQuelle = it.musicQuelle) } ?: neu
                }.let { if (eigenerName != null) it.copy(name = eigenerName, wecklicht = if (kurz) false else null) else it }
                var w = basis

                if (a.has("name") && !(eigenerName != null && nameFrei)) w = w.copy(name = a.optString("name").trim().take(60).ifEmpty { basis.name })
                if (a.optString("uhrzeit").isNotBlank()) {
                    val treffer = Regex("^\\s*([01]?\\d|2[0-3])[:.]([0-5]\\d)").find(a.optString("uhrzeit")) ?: return fehler("Uhrzeit nicht verstanden: ${a.optString("uhrzeit")}. Format HH:MM.")
                    // Eine feste Uhrzeit beendet einen Sonnenwecker.
                    w = w.copy(hour = treffer.groupValues[1].toInt(), minute = treffer.groupValues[2].toInt(), sunMode = "", sunOffsetMinutes = 0, schlafzeit = false, schlafzeitBis = 0)
                } else if (vorhanden == null && inMinuten == null) return fehler("Für einen neuen Wecker fehlt die Uhrzeit (oder in_minuten).")

                // Wiederholung: Wird eine der Angaben gemacht, ersetzt sie den bisherigen Rhythmus vollständig.
                if (a.has("wiederholung") || a.has("wochentage") || a.has("datum") || a.has("intervall_tage")) {
                    val art = a.optString("wiederholung", if (a.has("wochentage")) "wochentage" else if (a.has("intervall_tage")) "intervall" else "einmalig").lowercase(Locale.GERMAN)
                    val datum = if (a.has("datum")) (datumAus(a.optString("datum")) ?: return fehler("Datum nicht verstanden: ${a.optString("datum")}.")) else null
                    w = w.copy(days = emptySet(), startDate = "", endDate = "", intervalDays = 0, repeatUnit = "", repeatEvery = 0, schlafzeit = false, schlafzeitBis = 0)
                    w = when (art) {
                        "einmalig", "einmal", "" -> w.copy(startDate = datum?.toString().orEmpty())
                        "taeglich", "täglich" -> w.copy(days = (1..7).toSet())
                        "werktags" -> w.copy(days = (1..5).toSet())
                        "wochenende" -> w.copy(days = setOf(6, 7))
                        "wochentage" -> w.copy(days = tageAus(a.optJSONArray("wochentage")).ifEmpty { return fehler("Für wiederholung=wochentage fehlt die Liste wochentage.") })
                        "intervall" -> w.copy(intervalDays = a.optInt("intervall_tage", 0).takeIf { it in 1..365 } ?: return fehler("intervall_tage muss zwischen 1 und 365 liegen."), startDate = (datum ?: LocalDate.now()).toString())
                        "monatlich" -> w.copy(repeatUnit = Alarm.MONTHLY, repeatEvery = 1, startDate = (datum ?: return fehler("Für monatlich fehlt das Startdatum (datum).")).toString())
                        "jaehrlich", "jährlich" -> w.copy(repeatUnit = Alarm.YEARLY, repeatEvery = 1, startDate = (datum ?: return fehler("Für jährlich fehlt das Startdatum (datum).")).toString())
                        else -> return fehler("Unbekannte Wiederholung: $art.")
                    }
                }

                if (a.has("ablauf")) {
                    val liste = a.optJSONArray("ablauf") ?: JSONArray()
                    val schritte = (0 until liste.length()).map { n ->
                        val kurz = liste.optString(n).trim().lowercase(Locale.GERMAN)
                        SCHRITTE[kurz] ?: return fehler("Unbekannter Weckschritt: $kurz. Möglich: ${SCHRITTE.keys.joinToString()}.")
                    }.distinct()
                    if (schritte.isEmpty()) return fehler("Der Weckablauf braucht mindestens einen Schritt.")
                    w = w.copy(steps = schritte)
                    // Musik ohne eigene Datei: Franks Standard-MP3 statt des klassischen Wecktons.
                    if (Step.MUSIC in schritte && standard != null && (w.music.isBlank() || !java.io.File(w.music).exists()))
                        w = w.copy(music = standard.music, musicName = standard.musicName, musicQuelle = standard.musicQuelle)
                }
                if (a.has("text")) w = w.copy(text = a.optString("text").trim(), originalText = "")
                if (Step.TEXT in w.steps && w.text.isBlank()) return fehler("Für den Schritt „Eigener Text“ fehlt der Text, den der Wecker vorlesen soll.")
                if (a.has("ton")) w = w.copy(tone = a.optString("ton").takeIf { it in Tones.names } ?: return fehler("Unbekannter Ton. Möglich: ${Tones.names.keys.joinToString()}."))
                if (a.has("lautstaerke")) w = w.copy(volume = a.optInt("lautstaerke", w.volume).coerceIn(1, 100))
                if (a.has("lampe")) w = w.copy(wecklicht = a.optBoolean("lampe"))
                if (a.has("vibration")) w = w.copy(vibrate = a.optBoolean("vibration"))
                if (a.has("schlummer_minuten")) w = w.copy(snoozeMinutes = a.optInt("schlummer_minuten", w.snoozeMinutes).coerceIn(1, 60))
                // Ein neuer Wecker ist an. Beim Ändern bleibt der Zustand, außer aktiv wird ausdrücklich genannt.
                // Zuletzt, damit Wiederholung und Uhrzeit oben den einmaligen Zeitpunkt nicht überschreiben.
                if (inMinuten != null) w = Schlafzeit.stelle(w, inMinuten, System.currentTimeMillis())
                w = w.copy(enabled = if (a.has("aktiv")) a.optBoolean("aktiv") else if (inMinuten != null) true else alt?.enabled ?: true)

                val geplant = planer.save(w, create = vorhanden == null)
                val gespeichert = store.get(w.id) ?: return fehler("Speichern fehlgeschlagen.")
                if (gespeichert.needsSpeech) runCatching { PreparationWorker.enqueue(ctx) }
                JSONObject().put("wecker", alsJson(gespeichert, store)).put("geplant", geplant)
                    .put("hinweis", listOfNotNull(
                        ersetzt?.let { "Der bisher gestellte „${it.name}“ (${Instant.ofEpochMilli(it.schlafzeitBis).atZone(ZoneId.systemDefault()).toLocalDateTime().toString().take(16).replace('T', ' ')}) wurde ersetzt." },
                        if (gespeichert.needsSpeech) "Die Sprachfassungen für den Weckablauf werden im Hintergrund vorbereitet." else null,
                    ).joinToString(" "))
            }

            "schalten" -> {
                val id = a.optString("id")
                store.get(id) ?: return fehler("Keinen Wecker mit dieser id gefunden.")
                val geplant = planer.setEnabled(id, a.optBoolean("aktiv", true))
                store.get(id)?.takeIf { it.enabled && it.needsSpeech }?.let { runCatching { PreparationWorker.enqueue(ctx) } }
                JSONObject().put("wecker", alsJson(store.get(id)!!, store)).put("geplant", geplant)
            }

            "auslassen" -> {
                val (neu, geplant) = planer.skipNext(a.optString("id"))
                JSONObject().put("wecker", alsJson(neu, store)).put("geplant", geplant)
            }

            "loeschen" -> {
                val wecker = store.get(a.optString("id")) ?: return fehler("Keinen Wecker mit dieser id gefunden.")
                require(wecker.id !in store.ringing()) { "Dieser Wecker klingelt gerade. Beende ihn zuerst." }
                // Erst aus dem Speicher, dann die Planung: wie beim Löschen in der App.
                store.delete(wecker.id); planer.cancel(wecker.id)
                SnoozeNotice.cancel(ctx, wecker.id)
                JSONObject().put("geloescht", alsJson(wecker, store))
            }

            else -> fehler("Unbekannte Methode: $methode")
        }
    }

    private fun alsJson(w: Alarm, store: AlarmStore): JSONObject = JSONObject()
        .put("id", w.id)
        .put("name", w.name)
        .put("uhrzeit", w.timeLabel)
        .put("weckzeit_nach_sonne", if (w.sunMode.isBlank()) JSONObject.NULL else "${SonnenWecker.bezeichnung(w)} am Standort des Handys, täglich angepasst")
        .put("aktiv", w.enabled)
        .put("schlafzeitwecker", w.schlafzeitAktiv)
        .put("lampe", w.lampe)
        .put("naechstes_klingeln", if (w.enabled && w.nextAt > 0) Instant.ofEpochMilli(w.nextAt).atZone(ZoneId.systemDefault()).toLocalDateTime().toString().take(16) else JSONObject.NULL)
        .put("wiederholung", wiederholung(w))
        .put("ablauf", JSONArray(w.steps.map { it.title }))
        .put("text", w.text)
        .put("ton", Tones.names[w.tone] ?: w.tone)
        .put("musik", if (Step.MUSIC in w.steps) w.musicName else "")
        .put("lautstaerke", w.volume)
        .put("vibration", w.vibrate)
        .put("schlummern", "${w.snoozeMinutes} Minuten, höchstens ${w.snoozeLimit}-mal")
        .put("ausgelassen_bis", w.skippedThrough)
        .put("hinweis", store.issues.value[w.id].orEmpty().ifEmpty { w.preparationError })

    private fun wiederholung(w: Alarm): String = when {
        w.repeatUnit == Alarm.MONTHLY -> "jeden ${if (w.repeatEvery > 1) "${w.repeatEvery}. " else ""}Monat ab ${w.startDate}"
        w.repeatUnit == Alarm.YEARLY -> "jedes ${if (w.repeatEvery > 1) "${w.repeatEvery}. " else ""}Jahr ab ${w.startDate}"
        w.intervalDays > 0 -> "alle ${w.intervalDays} Tage ab ${w.startDate}"
        w.days.size == 7 -> "täglich"
        w.days == (1..5).toSet() -> "werktags (Montag bis Freitag)"
        w.days.isNotEmpty() -> w.days.sorted().joinToString(", ") { TAGE[it - 1] }
        w.startDate.isNotBlank() -> "einmalig am ${w.startDate}"
        else -> "einmalig"
    } + if (w.endDate.isNotBlank()) ", bis ${w.endDate}" else ""

    private fun datumAus(wert: String): LocalDate? = when (val w = wert.trim().lowercase(Locale.GERMAN)) {
        "heute" -> LocalDate.now()
        "morgen" -> LocalDate.now().plusDays(1)
        "uebermorgen", "übermorgen" -> LocalDate.now().plusDays(2)
        else -> runCatching { LocalDate.parse(w.take(10)) }.getOrNull()
    }

    /** Wochentage als Zahlen 1 (Montag) bis 7 (Sonntag) oder als Namen bzw. Kürzel. */
    private fun tageAus(liste: JSONArray?): Set<Int> {
        liste ?: return emptySet()
        return (0 until liste.length()).mapNotNull { n ->
            val roh = liste.opt(n)?.toString()?.trim()?.lowercase(Locale.GERMAN).orEmpty()
            roh.toIntOrNull()?.takeIf { it in 1..7 } ?: TAGE.indexOfFirst { it.lowercase(Locale.GERMAN).startsWith(roh.take(2)) && roh.length >= 2 }.takeIf { it >= 0 }?.plus(1)
        }.toSet()
    }

    private fun fehler(text: String) = JSONObject().put("fehler", text)

    /** Franks Standard-MP3: die Datei des Sonnenaufgangsweckers („Frei wie Morgenlicht“), sonst null. */
    private fun standardMusik(store: AlarmStore): Alarm? {
        val alle = store.all().filter { Step.MUSIC in it.steps && it.music.isNotBlank() && java.io.File(it.music).exists() }
        return alle.firstOrNull { it.sunMode.isNotBlank() && it.musicName.contains("Morgenlicht", ignoreCase = true) }
            ?: alle.firstOrNull { it.musicName.contains("Frei wie Morgenlicht", ignoreCase = true) }
            ?: alle.firstOrNull { it.sunMode.isNotBlank() }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private companion object {
        const val SCHLAF_NAME = "Schlafzeitwecker"
        const val KURZ_NAME = "Kurzwecker"
        const val IN_MINUTEN_MAX = 2880
        val TAGE = listOf("Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag")

        /** Kurzname für Jarvis → Weckschritt. Die Reihenfolge der Liste ist die Reihenfolge im Weckablauf. */
        val SCHRITTE = linkedMapOf("ton" to Step.TONE, "aufgaben" to Step.TASKS, "ideen" to Step.IDEAS, "text" to Step.TEXT, "musik" to Step.MUSIC)
        val BESCHREIBUNG = mapOf(
            Step.TONE to "kurzes Klingelzeichen (Standard-Piepton) zum Wachwerden",
            Step.TASKS to "liest die Aufgaben des Tages aus Geniale Aufgaben vor",
            Step.IDEAS to "liest die offenen Ideen aus Geniale Ideen vor",
            Step.TEXT to "liest einen eigenen Text vor (Feld text nötig)",
            Step.MUSIC to "spielt den Weckton bzw. die in der App gewählte MP3",
        )
    }
}

/**
 * Nur Apps mit Franks Signierschlüssel kommen durch. Die Prüfung steht hier im Code und nicht als `android:permission`
 * am Provider: Die geteilte Erlaubnis `de.frank.jarvis.permission.BRUECKE` gehört im System der App, die sie zuerst
 * deklariert hat, und verschwindet mit deren Deinstallation; dann wären alle Brücken zu (11.11.2026, Entropy Reducer).
 */
private fun ContentProvider.nurEigeneSignatur() {
    val pm = context?.packageManager ?: throw SecurityException("App nicht bereit.")
    if (pm.checkSignatures(Binder.getCallingUid(), Process.myUid()) != PackageManager.SIGNATURE_MATCH)
        throw SecurityException("Nur Apps mit demselben Signierschlüssel.")
}
