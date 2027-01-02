package de.frank.jarvis.bio.domain.usecase

import de.frank.jarvis.bio.data.diagnostics.Diag
import de.frank.jarvis.bio.data.diagnostics.DiagnosticArea
import de.frank.jarvis.bio.data.local.AppDatabase
import de.frank.jarvis.bio.data.remote.oauth.OAuthService
import de.frank.jarvis.bio.data.remote.oauth.WhoopReauthRequiredException
import de.frank.jarvis.bio.data.repository.AmazfitRepository
import de.frank.jarvis.bio.data.repository.OuraRepository
import de.frank.jarvis.bio.data.repository.WhoopRepository
import de.frank.jarvis.bio.data.repository.ZeppBodyRepository
import de.frank.jarvis.bio.data.settings.AppSettings
import de.frank.jarvis.bio.data.settings.EncryptedSecretsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.HttpException

/**
 * Der Biomarker-Abgleich von Jarvis (aus Entropie Reductor übernommen, dort ebenso benannt). Holt Whoop, Oura, Waage (Zepp)
 * und Trainings (Health Connect) gleichzeitig, jede Quelle mit eigenem Zeitlimit, und hält das Ergebnis je Quelle fest
 * ([ApiSyncBericht]). Wer dazukommt, während ein Abgleich läuft, wartet auf dessen Ergebnis.
 *
 * In Jarvis gibt es bewusst KEINEN Hintergrund-Abgleich (Franks Vorgabe vom 11.11.2026): Ausgelöst wird nur von
 * [de.frank.jarvis.bio.BioAbruf] (Biomarker-Bereich öffnen, ausdrücklicher Wunsch auch per Sprache, vor der Tagesauswertung).
 * Ob Whoop gefragt wird, entscheidet weiter allein [WhoopAbrufPlan]: Whoop tauscht bei jedem Token-Refresh den Refresh-Token,
 * jeder unnötige Abruf ist ein Risiko für die Anmeldung.
 *
 * Neu gegenüber Entropie Reductor: Je Quelle wird festgehalten, ob der Abruf NEUE Messwerte brachte (Vergleich eines
 * Fingerabdrucks der jüngsten Daten vor und nach dem Abruf) und wann die neueste Messung war. Pausierte Quellen werden nicht
 * gefragt und melden keine Störung.
 */
class ForegroundSyncManager(
    private val secrets: EncryptedSecretsStore,
    private val oauth: OAuthService,
    private val whoop: WhoopRepository,
    private val oura: OuraRepository,
    private val amazfit: AmazfitRepository,
    private val zeppBodyRepository: ZeppBodyRepository,
    private val appSettings: AppSettings,
    private val applicationScope: CoroutineScope,
    private val datenbank: () -> AppDatabase,
    /** Ist die Quelle in Jarvis' Einstellungen eingeschaltet? (whoop, oura, waage, training) */
    private val aktiv: (String) -> Boolean = { true },
) {
    private val apiMutex = Mutex()

    @Volatile private var letzterBericht: ApiSyncBericht? = null
    @Volatile private var letzterAnlass: WhoopAbrufPlan.Anlass? = null

    /** Läuft gerade ein Abgleich? Für die Anzeige. */
    val laeuft: Boolean get() = apiMutex.isLocked

    /**
     * Voller Abgleich. Läuft schon einer, wartet der Aufrufer und übernimmt dessen Ergebnis, sofern der Whoop mindestens so
     * gründlich behandelt hat (ein ausdrücklicher Wunsch fragt immer selbst).
     */
    suspend fun syncApisNow(
        reason: String = "Biomarker-Bereich",
        anlass: WhoopAbrufPlan.Anlass = WhoopAbrufPlan.Anlass.VORDERGRUND,
    ): ApiSyncBericht {
        val angefragtMs = System.currentTimeMillis()
        // Lief beim Anfragen schon ein Abruf, ist dessen Ergebnis frisch genug, auch für einen ausdrücklichen Wunsch
        // (Tagesauswertung und Knopf gleichzeitig): sonst liefe direkt danach ein zweiter, voller Abruf.
        val lief = apiMutex.isLocked
        return apiMutex.withLock {
            val frisch = letzterBericht?.takeIf {
                it.versuchMs >= angefragtMs && (lief || (anlass != WhoopAbrufPlan.Anlass.AUSDRUECKLICH && rang(letzterAnlass) >= rang(anlass)))
            }
            if (frisch != null) {
                Diag.i(DiagnosticArea.APP, "BioAbgleich", "Abgleich ($reason): Ergebnis des gerade beendeten Laufs übernommen")
                frisch
            } else {
                fuehreApiSyncAus(reason, anlass)
            }
        }
    }

    /** Im app-weiten Bereich: Läuft die Wartezeit des Aufrufers ab, arbeitet der Abgleich trotzdem zu Ende. */
    fun starteApiSync(reason: String, anlass: WhoopAbrufPlan.Anlass): Deferred<ApiSyncBericht> =
        applicationScope.async { syncApisNow(reason, anlass) }

    /** Whoop-Stand ohne Netz: wann zuletzt abgerufen, bis wann der neueste Schlaf reicht, ob er fertig berechnet ist. */
    suspend fun whoopUebersicht(): WhoopUebersicht {
        val stand = appSettings.whoopAbrufStandFlow.first()
        val jetzt = System.currentTimeMillis()
        val e = WhoopAbrufPlan.entscheide(
            stand, WhoopAbrufPlan.Anlass.VORDERGRUND, jetzt, java.time.LocalDate.now().toString(),
            ouraSchlafEndeMs(), oauth.whoopNeedsReauth(),
        )
        return WhoopUebersicht(
            letzterErfolgMs = maxOf(stand.letzterErfolgMs, appSettings.lastWhoopSyncMsFlow.first()),
            schlafEndeMs = stand.schlafEndeMs,
            schlafVollstaendig = stand.schlafVollstaendig,
            naechsterAbrufFruehestensMs = if (e.abrufen) jetzt else e.fruehestensMs,
            grund = e.grund,
        )
    }

    private suspend fun ouraSchlafEndeMs(): Long = runCatching {
        val heute = java.time.LocalDate.now()
        listOf(heute, heute.minusDays(1))
            .flatMap { oura.observeSleepDetailsForDay(it.toString()).first() }
            .filter { (it.totalSleepSeconds ?: 0) >= 3 * 3600 }
            .mapNotNull { s -> s.bedtimeEnd?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() } }
            .maxOrNull() ?: 0L
    }.getOrDefault(0L)

    /** Den zwischengespeicherten Bericht vergessen (das Tablet hat einen neuen Stand vom Handy eingespielt). */
    fun vergiss() { letzterBericht = null }

    /** Ergebnis des letzten Abgleichs (auch aus einem früheren Prozess), null = noch nie gelaufen. */
    suspend fun letzterStand(): ApiSyncBericht? {
        val gespeichert = letzterBericht
            ?: ApiSyncBericht.ausJson(appSettings.biomarkerSyncStatusFlow.first())?.also { letzterBericht = it }
            ?: return null
        return gespeichert.mitSpaeteremWhoopErfolg(
            letzterOkMs = appSettings.lastWhoopSyncMsFlow.first(),
            anmeldungAbgelaufen = oauth.whoopNeedsReauth(),
            fehlversuche = appSettings.whoopAbrufStandFlow.first().fehlversuche,
        )
    }

    private suspend fun fuehreApiSyncAus(reason: String, anlass: WhoopAbrufPlan.Anlass): ApiSyncBericht {
        Diag.i(DiagnosticArea.APP, "BioAbgleich", "Abgleich START ($reason)")
        val vorher = letzterStand()
        // Dasselbe Zeitfenster vor und nach dem Abruf: Sonst zählte eine Zeile, die währenddessen herausfällt, als neu.
        val fensterMs = System.currentTimeMillis() - 10L * 86_400_000L
        val fensterTag = java.time.LocalDate.now().minusDays(10).toString()
        val fingerVorher = fingerabdruecke(fensterMs, fensterTag)
        val whoopVerbunden = aktiv(QUELLE_WHOOP) && oauth.loadWhoopAuthState().isAuthorized
        val letzterWhoopOkMs = appSettings.lastWhoopSyncMsFlow.first()
        val whoopReauth = oauth.whoopNeedsReauth()
        val whoopAbrufStand = appSettings.whoopAbrufStandFlow.first()
        val whoopEntscheidung = if (whoopVerbunden) {
            WhoopAbrufPlan.entscheide(
                stand = whoopAbrufStand, anlass = anlass, jetztMs = System.currentTimeMillis(),
                heute = java.time.LocalDate.now().toString(), hinweisSchlafEndeMs = ouraSchlafEndeMs(), anmeldungAbgelaufen = whoopReauth,
            )
        } else null
        // Ohne nutzbares Internet Whoop und Oura nicht fragen: alter Stand bleibt, nachgeholt beim nächsten Abgleich mit Netz.
        val internet = de.frank.jarvis.observability.Netzlage.nutzbar()
        if (!internet) de.frank.jarvis.observability.Logbuch.netz("Biomarker: Cloud-Abruf zurückgestellt", "Kein nutzbares Internet; Waage und Trainings laufen lokal weiter")
        val whoopAbfragen = whoopEntscheidung?.abrufen == true && internet
        Diag.i(
            DiagnosticArea.WHOOP, "BioAbgleich",
            if (whoopEntscheidung == null) "Whoop nicht verbunden oder pausiert"
            else "Whoop ${if (whoopAbfragen) "abfragen" else "übersprungen"} ($anlass): ${whoopEntscheidung.grund}",
        )
        val ouraEingerichtet = aktiv(QUELLE_OURA) && oura.isTokenConfigured()
        val ouraVerbunden = ouraEingerichtet && internet
        val waageAktiv = aktiv(QUELLE_WAAGE)
        val trainingAktiv = aktiv(QUELLE_TRAINING)
        val ergebnisse = coroutineScope {
            val body = async { if (waageAktiv) quelle { runCatchingCancellable { zeppBodyRepository.syncToCache() } } else null }
            val wh = async {
                // Das Zeitlimit bricht den Abruf ab, ohne dass WhoopRepository den Fehlschlag verbuchen kann: hier nachholen. Sonst galt der
                // Versuch als geglückt, Whoop stand danach ohne Störung da, und der Knopf blieb zehn Minuten wirkungslos (26.12.2026).
                if (whoopAbfragen) quelle({ runCatchingCancellable { appSettings.aendereWhoopAbrufStand { WhoopAbrufPlan.nachFehler(it) } } }) { whoop.syncLastDays(365) } else null
            }
            val ou = async { if (ouraVerbunden) quelle { oura.syncLastDays(365).map { it.values.sum() } } else null }
            val tr = async {
                if (!trainingAktiv) null else quelle {
                    runCatchingCancellable {
                        if (appSettings.isPolarFullResyncV1Done()) amazfit.mergeFromHealthConnect(days = 30)
                        else amazfit.mergeFromHealthConnect(days = AmazfitRepository.FULL_HISTORY_DAYS).also { appSettings.setPolarFullResyncV1Done(true) }
                    }
                }
            }
            listOf(wh.await(), ou.await(), body.await(), tr.await())
        }
        val jetzt = System.currentTimeMillis()
        val fingerNachher = fingerabdruecke(fensterMs, fensterTag)

        fun stand(id: String, name: String, ergebnis: Result<Int>?, bisherOkMs: Long, pausiert: Boolean = !aktiv(id)): QuellenStand {
            val fehler = ergebnis?.exceptionOrNull()
            val alt = vorher?.quellen?.firstOrNull { it.id == id }
            val neu = ergebnis?.isSuccess == true && fingerNachher[id]?.first != fingerVorher[id]?.first
            return QuellenStand(
                id = id, name = name, verbunden = ergebnis != null, ok = ergebnis?.isSuccess == true,
                anzahl = ergebnis?.getOrNull() ?: 0, fehler = fehler?.let(::fehlerText),
                zuletztOkMs = if (ergebnis?.isSuccess == true) jetzt else maxOf(alt?.zuletztOkMs ?: 0L, bisherOkMs),
                eingriffNoetig = fehler is WhoopReauthRequiredException || (fehler as? HttpException)?.code() == 401,
                pausiert = pausiert,
                gefragt = ergebnis != null,
                neueWerte = neu,
                neuesteMessungMs = fingerNachher[id]?.second ?: alt?.neuesteMessungMs ?: 0L,
                zuletztNeuMs = if (neu) jetzt else alt?.zuletztNeuMs ?: 0L,
            )
        }
        // Whoop diesmal bewusst nicht gefragt: den letzten Stand weiterführen (ehrlich: „nicht gefragt“, mit Grund und Datum).
        val whoopStand = if (whoopVerbunden && !whoopAbfragen) {
            val alt = vorher?.quellen?.firstOrNull { it.id == QUELLE_WHOOP && it.verbunden }
            QuellenStand(
                id = QUELLE_WHOOP, name = "Whoop", verbunden = true,
                ok = !whoopReauth && whoopAbrufStand.fehlversuche == 0,
                anzahl = 0,
                fehler = when {
                    whoopReauth -> fehlerText(WhoopReauthRequiredException())
                    whoopAbrufStand.fehlversuche > 0 -> "letzter Abruf gescheitert (${whoopAbrufStand.fehlversuche}× in Folge), Pause bis zum nächsten erlaubten Versuch"
                    else -> null
                },
                zuletztOkMs = maxOf(alt?.zuletztOkMs ?: 0L, letzterWhoopOkMs), eingriffNoetig = whoopReauth,
                gefragt = false, nichtGefragtGrund = if (!internet && whoopEntscheidung?.abrufen == true) "kein nutzbares Internet" else whoopEntscheidung?.grund,
                neuesteMessungMs = fingerNachher[QUELLE_WHOOP]?.second ?: alt?.neuesteMessungMs ?: 0L,
                zuletztNeuMs = alt?.zuletztNeuMs ?: 0L,
            )
        } else {
            stand(QUELLE_WHOOP, "Whoop", ergebnisse[0], letzterWhoopOkMs, pausiert = !aktiv(QUELLE_WHOOP))
        }
        val quellen = listOf(
            whoopStand,
            if (ouraEingerichtet && !internet) {
                // Ohne Internet nicht gefragt: letzten Stand weiterführen, nicht als „nicht verbunden“ oder gestört zeigen.
                val alt = vorher?.quellen?.firstOrNull { it.id == QUELLE_OURA }
                QuellenStand(
                    id = QUELLE_OURA, name = "Oura", verbunden = true, ok = alt?.ok ?: true, anzahl = 0, fehler = alt?.fehler,
                    zuletztOkMs = maxOf(alt?.zuletztOkMs ?: 0L, secrets.ouraLastSyncEpochMs), eingriffNoetig = alt?.eingriffNoetig ?: false,
                    gefragt = false, nichtGefragtGrund = "kein nutzbares Internet",
                    neuesteMessungMs = fingerNachher[QUELLE_OURA]?.second ?: alt?.neuesteMessungMs ?: 0L, zuletztNeuMs = alt?.zuletztNeuMs ?: 0L,
                )
            } else stand(QUELLE_OURA, "Oura", ergebnisse[1], secrets.ouraLastSyncEpochMs),
            stand(QUELLE_WAAGE, "Waage (Zepp)", ergebnisse[2], 0L),
            stand(QUELLE_TRAINING, "Trainings (Health Connect)", ergebnisse[3], 0L),
        )
        // Franks Auftrag 19.12.2026: Nach dem Trainings-Abgleich prüfen, ob die jüngsten Läufe vollständig sind. Teildaten einer
        // anderen App (etwa Zepp) verdecken so keinen fehlenden Polar-Abgleich mehr; die Lücke steht bei der Quelle „Trainings“.
        val laufLuecken = if (trainingAktiv && ergebnisse[3]?.isSuccess == true) {
            runCatchingCancellable {
                de.frank.jarvis.bio.LaufVollstaendigkeit.pruefe(
                    amazfit.trainingsSeit(jetzt - de.frank.jarvis.bio.LaufVollstaendigkeit.POLAR_ERWARTET_MS), jetzt, internet,
                    nachfristAbMs = de.frank.jarvis.observability.Netzlage.wiederDaSeit(),
                )
            }.onFailure { Diag.w(DiagnosticArea.AMAZFIT, "BioAbgleich", "Vollständigkeitsprüfung der Läufe gescheitert", it) }.getOrNull()
        } else null
        val laufFehler = laufLuecken.orEmpty().filter { it.zustand == de.frank.jarvis.bio.LaufVollstaendigkeit.Zustand.FEHLER }
        val laufRechte = if (laufFehler.isEmpty()) emptyList() else runCatchingCancellable { amazfit.fehlendeTrainingsRechte() }.getOrDefault(emptyList())
        val quellenGeprueft = if (laufLuecken == null) quellen else quellen.map { q ->
            if (q.id != QUELLE_TRAINING) return@map q
            val offen = laufLuecken.filter { it.zustand != de.frank.jarvis.bio.LaufVollstaendigkeit.Zustand.FEHLER }
            val hinweis = offen.joinToString(" · ") { de.frank.jarvis.bio.LaufVollstaendigkeit.hinweis(it) }.ifEmpty { null }
            if (laufFehler.isEmpty()) q.copy(hinweis = hinweis)
            else q.copy(
                ok = false,
                fehler = "Laufdaten unvollständig – " + laufFehler.joinToString(" ") { de.frank.jarvis.bio.LaufVollstaendigkeit.wasFehlt(it) } +
                    laufFehler.flatMap { de.frank.jarvis.bio.LaufVollstaendigkeit.relevanteRechte(it, laufRechte) }.distinct().let { r ->
                        if (r.isNotEmpty()) " Health Connect: Leseberechtigung fehlt für ${r.joinToString(", ")}." else " Bitte Synchronisierung in ${if (laufFehler.any { it.polarFehlt }) "Polar Flow" else laufFehler.first().quelle} prüfen und danach aktualisieren."
                    },
                hinweis = hinweis,
            )
        }
        val bericht = ApiSyncBericht(versuchMs = jetzt, anlass = reason, quellen = quellenGeprueft)
        letzterBericht = bericht
        letzterAnlass = anlass
        runCatchingCancellable { appSettings.setBiomarkerSyncStatus(bericht.alsJson().toString()) }
            .onFailure { Diag.w(DiagnosticArea.APP, "BioAbgleich", "Abgleich-Stand nicht gespeichert", it) }
        runCatchingCancellable { appSettings.setLastRefreshFooter(bericht.kurzfassung(), jetzt) }
        if (laufLuecken != null) runCatchingCancellable { meldeLaufLuecken(laufLuecken, laufRechte, internet) }
            .onFailure { Diag.w(DiagnosticArea.AMAZFIT, "BioAbgleich", "Meldung unvollständiger Läufe gescheitert", it) }
        // Eine Waagen-Störung meldet ZeppBodyRepository schon selbst (eine Fehlermeldung); hier nicht ein zweites Mal als Fehler.
        val ohneWaage = bericht.copy(quellen = bericht.quellen.filter { it.id != QUELLE_WAAGE }).probleme
        when {
            bericht.probleme.isEmpty() -> Diag.i(DiagnosticArea.APP, "BioAbgleich", "Abgleich FERTIG ($reason): ${bericht.kurzfassung()}")
            ohneWaage.isEmpty() -> Diag.i(DiagnosticArea.APP, "BioAbgleich", "Abgleich FERTIG, nur Waage gestört ($reason): ${bericht.probleme.joinToString(" | ")}")
            // Nur Verbindungsstörungen: mit der Ursache an die zentrale Einordnung (Netzunterbrechung ohne Meldung, Anbieterstörung mit Meldung).
            ergebnisse.filterNotNull().mapNotNull { it.exceptionOrNull() }.let { f -> f.isNotEmpty() && f.all { de.frank.jarvis.observability.NetzEinordnung.internetTransport(it) } } ->
                de.frank.jarvis.observability.Logbuch.fehler("Biomarker ${DiagnosticArea.APP.displayName}", ergebnisse.filterNotNull().firstNotNullOf { it.exceptionOrNull() },
                    "BioAbgleich: Abgleich FERTIG mit Problemen ($reason): ${bericht.probleme.joinToString(" | ")}",
                    // Whoop und Oura haben ihren Fehlschlag schon selbst gemeldet, außer das Zeitlimit hat sie abgebrochen: keine zweite Meldung.
                    melden = ergebnisse.withIndex().any { (i, r) -> r?.exceptionOrNull()?.let { i > 1 || it is QuellenZeitlimit } == true })
            else -> Diag.w(DiagnosticArea.APP, "BioAbgleich", "Abgleich FERTIG mit Problemen ($reason): ${bericht.probleme.joinToString(" | ")}")
        }
        return bericht
    }

    /**
     * Löst für jede NEUE unvollständige Laufaufzeichnung genau einmal die bestehende Fehlerbenachrichtigung aus (Tipp → Reparaturauftrag
     * mit Diagnose an den Programmierer). Gemerkt wird dauerhaft je Lücke ([LaufVollstaendigkeit.Luecke.schluessel]): dieselbe
     * ungelöste Lücke meldet sich nicht wieder, auch nicht nach einem Neustart oder während einer Netzunterbrechung. Ist eine Lücke
     * geschlossen, fällt sie aus dem Gedächtnis; eine spätere neue Lücke meldet sich dann wieder.
     */
    private suspend fun meldeLaufLuecken(
        luecken: List<de.frank.jarvis.bio.LaufVollstaendigkeit.Luecke>,
        rechte: List<String>,
        internet: Boolean,
    ) {
        val gemeldet = appSettings.gemeldeteLaufLuecken()
        val alleSchluessel = luecken.map { it.schluessel }.toSet()
        val neu = mutableSetOf<String>()
        for (l in luecken) {
            if (l.zustand != de.frank.jarvis.bio.LaufVollstaendigkeit.Zustand.FEHLER || l.schluessel in gemeldet) continue
            val diagnose = "Diagnose: trackId=${l.trackId}, Quelle=${l.quelle}, fehlende Felder=${l.fehlt.ifEmpty { listOf("keine") }.joinToString("/")}, " +
                "Polar fehlt=${l.polarFehlt}, VO2max=${l.vo2Grund ?: "berechenbar"}, Internet=$internet, " +
                "fehlende Health-Connect-Rechte (alle)=${rechte.ifEmpty { listOf("keine") }.joinToString("/")}"
            // Je Lauf ein eigener Funktionsname: Die Sperre der Fehlerbenachrichtigung (Funktion + Fehlerart) schluckt so nie
            // die Meldung eines zweiten Laufs derselben Sportart.
            de.frank.jarvis.observability.Logbuch.fehler(
                de.frank.jarvis.bio.LaufVollstaendigkeit.meldeName(l), null,
                de.frank.jarvis.bio.LaufVollstaendigkeit.meldung(l, rechte) + " | " + diagnose,
            )
            neu += l.schluessel
        }
        val erledigt = gemeldet - alleSchluessel
        if (erledigt.isNotEmpty()) {
            de.frank.jarvis.observability.Logbuch.system("Biomarker: Laufdaten vervollständigt", erledigt.joinToString(", ") { it.substringBefore('|') })
        }
        val bleibt = (gemeldet intersect alleSchluessel) + neu
        if (bleibt != gemeldet) appSettings.setGemeldeteLaufLuecken(bleibt)
    }

    /**
     * Je Quelle ein Fingerabdruck der jüngsten Daten (ändert sich nur, wenn neue oder geänderte Messwerte ankamen) und der
     * Zeitpunkt der neuesten Messung. Abrufzeiten fließen bewusst nicht ein: Ein Abruf ohne neue Messung bleibt gleich.
     */
    private fun fingerabdruecke(grenze: Long, grenzTag: String): Map<String, Pair<String, Long>> = runCatching {
        val db = datenbank().openHelper.readableDatabase
        fun zeile(sql: String): List<String> = db.query(sql).use { c -> if (c.moveToFirst()) (0 until c.columnCount).map { c.getString(it) ?: "" } else emptyList() }
        fun ms(text: String?): Long = text?.toDoubleOrNull()?.toLong() ?: 0L
        // Nur abgeschlossene Messungen (Schlaf, Erholung, HRV, Ruhepuls, Readiness, Schlafscore): Belastung, Energie, Schritte und
        // der Aktivitätsscore wachsen über den Tag und würden sonst jeden Abruf als „neu“ melden.
        val wh = zeile("SELECT COUNT(*), MAX(capturedAt), TOTAL(recoveryScore), TOTAL(hrvMs), TOTAL(restingHeartRate), TOTAL(sleepTotalMinutes), TOTAL(sleepDeepMinutes) FROM biomarker_snapshots WHERE capturedAt >= $grenze")
        val whNeu = zeile("SELECT MAX(capturedAt) FROM biomarker_snapshots").firstOrNull()
        val ou = zeile("SELECT (SELECT COUNT(*) || ':' || TOTAL(score) FROM oura_daily_readiness WHERE day >= '$grenzTag'), (SELECT COUNT(*) || ':' || TOTAL(score) FROM oura_daily_sleep WHERE day >= '$grenzTag'), (SELECT COUNT(*) FROM oura_daily_resilience WHERE day >= '$grenzTag'), (SELECT COUNT(*) FROM oura_sleep_detail WHERE day >= '$grenzTag')")
        val ouNeu = zeile("SELECT MAX(day) FROM oura_daily_readiness").firstOrNull()
        val wa = zeile("SELECT COUNT(*), MAX(timestampMs), TOTAL(value) FROM hc_value_cache WHERE metric LIKE 'zepp_%'")
        val tr = zeile("SELECT COUNT(*), MAX(startMs), TOTAL(COALESCE(distanceMeters, 0)) FROM amazfit_workouts")
        val zone = java.time.ZoneId.systemDefault()
        mapOf(
            QUELLE_WHOOP to (wh.joinToString("|") to ms(whNeu)),
            QUELLE_OURA to (ou.joinToString("|") to (ouNeu?.let { runCatching { java.time.LocalDate.parse(it).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull() } ?: 0L)),
            QUELLE_WAAGE to (wa.joinToString("|") to ms(wa.getOrNull(1))),
            QUELLE_TRAINING to (tr.joinToString("|") to ms(tr.getOrNull(1))),
        )
    }.getOrElse { Diag.w(DiagnosticArea.APP, "BioAbgleich", "Fingerabdruck nicht lesbar", it); emptyMap() }

    /** [beiAblauf] läuft nur, wenn das Zeitlimit den Abruf beendet hat. Die übrigen Quellen laufen davon unberührt zu Ende. */
    private suspend fun quelle(beiAblauf: suspend () -> Unit = {}, block: suspend () -> Result<Int>): Result<Int> =
        withTimeoutOrNull(QUELLEN_ZEITLIMIT_MS) { block() }
            ?: beiAblauf().let { Result.failure(QuellenZeitlimit("Zeitüberschreitung nach ${QUELLEN_ZEITLIMIT_MS / 1000} Sekunden", java.net.SocketTimeoutException("Quelle antwortete nicht"))) }

    private fun rang(a: WhoopAbrufPlan.Anlass?): Int = when (a) {
        WhoopAbrufPlan.Anlass.OHNE_WHOOP, null -> 0
        WhoopAbrufPlan.Anlass.AUTOMATIK -> 1
        WhoopAbrufPlan.Anlass.VORDERGRUND -> 2
        WhoopAbrufPlan.Anlass.AUSDRUECKLICH -> 3
    }

    private fun fehlerText(fehler: Throwable): String = when {
        fehler is WhoopReauthRequiredException -> "Anmeldung abgelaufen, neue Anmeldung in Jarvis nötig (Biomarker → Einstellungen → Whoop)"
        fehler is HttpException && fehler.code() == 401 -> "Zugang abgelehnt (401), Zugang in Jarvis unter Biomarker → Einstellungen prüfen"
        fehler is HttpException && fehler.code() == 429 -> "Abruflimit erreicht (429)"
        fehler is de.frank.jarvis.bio.data.repository.WhoopAbruflimitException -> fehler.message ?: "Abruflimit erreicht (429)"
        fehler is HttpException -> "Serverfehler ${fehler.code()}"
        fehler is java.net.UnknownHostException -> "keine Internetverbindung"
        fehler is java.io.InterruptedIOException -> "Dienst antwortet nicht (Zeitüberschreitung)"
        else -> fehler.message ?: fehler.javaClass.simpleName
    }

    companion object {
        /** Zeitlimit je Quelle. Eine hängende Quelle darf den Abgleich (und die Tagesauswertung) nicht festhalten. */
        const val QUELLEN_ZEITLIMIT_MS = 75_000L

        const val QUELLE_WHOOP = "whoop"
        const val QUELLE_OURA = "oura"
        const val QUELLE_WAAGE = "waage"
        const val QUELLE_TRAINING = "training"
    }

    private suspend inline fun <T> runCatchingCancellable(crossinline block: suspend () -> T): Result<T> =
        try { Result.success(block()) } catch (c: CancellationException) { throw c } catch (e: Exception) { Result.failure(e) }
}

/** Eine Quelle hat ihr Zeitlimit im Abgleich überschritten und wurde abgebrochen. */
private class QuellenZeitlimit(text: String, ursache: Throwable) : java.io.IOException(text, ursache)

/** Whoop-Stand ohne Netz, für Jarvis und Anzeige (siehe [ForegroundSyncManager.whoopUebersicht]). */
data class WhoopUebersicht(
    val letzterErfolgMs: Long,
    val schlafEndeMs: Long,
    val schlafVollstaendig: Boolean,
    val naechsterAbrufFruehestensMs: Long,
    val grund: String,
)

/** Zustand einer Biomarker-Quelle nach dem letzten Abgleich. */
data class QuellenStand(
    val id: String,
    val name: String,
    /** false = gar nicht eingerichtet oder pausiert (kein Fehler). */
    val verbunden: Boolean,
    val ok: Boolean,
    val anzahl: Int,
    val fehler: String?,
    /** Letzter geglückter Abruf dieser Quelle (ms), 0 = unbekannt. */
    val zuletztOkMs: Long,
    /** true = heilt nicht von selbst, Frank muss etwas tun (neu anmelden, Token prüfen). */
    val eingriffNoetig: Boolean,
    /** In Jarvis' Einstellungen pausiert: nicht gefragt, keine Störung. */
    val pausiert: Boolean = false,
    /** Diesmal wirklich abgefragt (Whoop kann bewusst ausgelassen werden). */
    val gefragt: Boolean = true,
    val nichtGefragtGrund: String? = null,
    /** Hat dieser Abruf neue oder geänderte Messwerte gebracht? */
    val neueWerte: Boolean = false,
    /** Zeitpunkt der neuesten gespeicherten Messung dieser Quelle (ms), 0 = keine. */
    val neuesteMessungMs: Long = 0L,
    /** Wann zuletzt ein Abruf neue Werte brachte (ms), 0 = unbekannt. */
    val zuletztNeuMs: Long = 0L,
    /** Kein Fehler, aber noch offen (z. B. Lauf wartet auf die Polar-Übertragung). */
    val hinweis: String? = null,
)

/** Ergebnis eines Abgleichs über alle Quellen. Wird gespeichert und geht an die Anzeige und an Jarvis' Werkzeuge. */
data class ApiSyncBericht(val versuchMs: Long, val anlass: String, val quellen: List<QuellenStand>) {

    /** Lesbare Probleme, eine Zeile je gestörter (nicht pausierter) Quelle. Leer = alles in Ordnung. */
    val probleme: List<String>
        get() = quellen.filter { it.verbunden && !it.ok && !it.pausiert }.map { q ->
            "${q.name}: ${q.fehler ?: "Fehler"}" + (if (q.zuletztOkMs > 0L) ", letzter geglückter Abruf am ${uhr(q.zuletztOkMs)} Uhr" else "")
        }

    /** Eine Zeile für Fußzeile und Logbuch. */
    fun kurzfassung(): String = quellen.joinToString(" · ") { q ->
        q.name.substringBefore(" (") + " " + when {
            q.pausiert -> "pausiert"
            !q.verbunden -> "nicht verbunden"
            !q.gefragt -> "nicht gefragt"
            q.ok && q.hinweis != null -> (if (q.neueWerte) "neu, " else "") + "Hinweis: " + q.hinweis
            q.ok && q.neueWerte -> "neu"
            q.ok && q.id == ForegroundSyncManager.QUELLE_WAAGE && q.neuesteMessungMs > 0L -> "ohne neue Messung (letzte vom ${de.frank.jarvis.bio.WaagenRegeln.messdatum(q.neuesteMessungMs)})"
            q.ok -> "ohne neue Messung"
            q.eingriffNoetig -> "⚠ neu anmelden"
            else -> "⚠ " + (q.fehler ?: "Fehler")
        }
    }

    fun mitSpaeteremWhoopErfolg(letzterOkMs: Long, anmeldungAbgelaufen: Boolean, fehlversuche: Int): ApiSyncBericht {
        val whoop = quellen.firstOrNull { it.id == ForegroundSyncManager.QUELLE_WHOOP && it.verbunden } ?: return this
        if (letzterOkMs <= whoop.zuletztOkMs) return this
        val neu = when {
            whoop.ok -> whoop.copy(zuletztOkMs = letzterOkMs)
            letzterOkMs > versuchMs && !anmeldungAbgelaufen && fehlversuche == 0 -> whoop.copy(ok = true, fehler = null, eingriffNoetig = false, zuletztOkMs = letzterOkMs)
            else -> return this
        }
        return copy(quellen = quellen.map { if (it === whoop) neu else it })
    }

    fun alsJson(): JSONObject = JSONObject()
        .put("versuch_ms", versuchMs)
        .put("anlass", anlass)
        .put("quellen", JSONArray(quellen.map { q ->
            JSONObject().put("id", q.id).put("name", q.name).put("verbunden", q.verbunden).put("ok", q.ok)
                .put("anzahl", q.anzahl).put("fehler", q.fehler ?: JSONObject.NULL)
                .put("zuletzt_ok_ms", q.zuletztOkMs).put("eingriff_noetig", q.eingriffNoetig)
                .put("pausiert", q.pausiert).put("gefragt", q.gefragt).put("nicht_gefragt_grund", q.nichtGefragtGrund ?: JSONObject.NULL)
                .put("neue_werte", q.neueWerte).put("neueste_messung_ms", q.neuesteMessungMs).put("zuletzt_neu_ms", q.zuletztNeuMs)
                .put("hinweis", q.hinweis ?: JSONObject.NULL)
        }))

    companion object {
        fun uhr(ms: Long): String {
            val z = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
            return "%02d.%02d. um %02d:%02d".format(z.dayOfMonth, z.monthValue, z.hour, z.minute)
        }

        fun ausJson(text: String): ApiSyncBericht? = runCatching {
            if (text.isBlank()) return null
            val json = JSONObject(text)
            val liste = json.getJSONArray("quellen")
            ApiSyncBericht(
                versuchMs = json.getLong("versuch_ms"),
                anlass = json.optString("anlass"),
                quellen = (0 until liste.length()).map { i ->
                    val q = liste.getJSONObject(i)
                    QuellenStand(
                        id = q.getString("id"), name = q.getString("name"), verbunden = q.optBoolean("verbunden"),
                        ok = q.optBoolean("ok"), anzahl = q.optInt("anzahl"),
                        fehler = if (q.isNull("fehler")) null else q.optString("fehler"),
                        zuletztOkMs = q.optLong("zuletzt_ok_ms"), eingriffNoetig = q.optBoolean("eingriff_noetig"),
                        pausiert = q.optBoolean("pausiert"), gefragt = q.optBoolean("gefragt", true),
                        nichtGefragtGrund = if (q.isNull("nicht_gefragt_grund")) null else q.optString("nicht_gefragt_grund").ifEmpty { null },
                        neueWerte = q.optBoolean("neue_werte"), neuesteMessungMs = q.optLong("neueste_messung_ms"), zuletztNeuMs = q.optLong("zuletzt_neu_ms"),
                        hinweis = if (q.isNull("hinweis")) null else q.optString("hinweis").ifEmpty { null },
                    )
                }.filter { it.id != "kalender" },
            )
        }.getOrNull()
    }
}
