package de.frank.stacklabor.werftstudio.data.tageslog

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.withTransaction
import de.frank.stacklabor.werftstudio.data.local.StackLaborDatabase
import de.frank.stacklabor.werftstudio.data.repository.toDomain
import de.frank.stacklabor.werftstudio.domain.model.Darreichungsform
import de.frank.stacklabor.werftstudio.domain.model.DosisVariante
import de.frank.stacklabor.werftstudio.domain.model.Einheit
import de.frank.stacklabor.werftstudio.domain.model.FrequenzTyp
import de.frank.stacklabor.werftstudio.domain.model.Mittel
import de.frank.stacklabor.werftstudio.domain.model.Stack
import de.frank.stacklabor.werftstudio.domain.model.StackEintrag
import de.frank.stacklabor.werftstudio.domain.model.StackEintragDosis
import de.frank.stacklabor.werftstudio.domain.model.darreichungsformAnzeige
import de.frank.stacklabor.werftstudio.domain.model.dosisMitBeistoffen
import de.frank.stacklabor.werftstudio.domain.model.einheitAnzeige
import de.frank.stacklabor.werftstudio.domain.model.intervallHinweis
import de.frank.stacklabor.werftstudio.domain.model.istNachBedarf
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Das Einnahme-Protokoll: was Frank an welchem Tag genommen hat.
 *
 * - Hakt er an einem Tag etwas an (Datumsknopf im Kopf), gilt für diesen Tag genau das Angehakte als genommen.
 * - Hakt er nichts an, gilt der Standard dieses Tages: alle Mittel, die an dem Tag im Plan aktiv waren.
 * - Sagt er ausdrücklich, dass er nichts genommen hat, steht dafür eine Marke ([NICHTS]): ein selbst erfasster Tag ohne Mittel.
 *
 * Gespeichert wird nur, was Frank selbst tut: seine Haken ([TagesHakenEntity]) und jeder Stand seines Plans
 * ([TagesPlanEntity], je Tag mit Änderung eine Zeile). Der Standard eines Tages ist der letzte Planstand bis zu diesem Tag;
 * spätere Planänderungen verändern alte Tage deshalb nie. Bewusst KEIN Schreiben um Mitternacht: Der Geräteabgleich
 * (Handy ↔ Tablet) übernimmt immer den jüngeren Stand als Ganzes, ein selbsttätig schreibendes Tablet würde Franks Haken
 * vom Handy überschreiben.
 *
 * Keine Fremdschlüssel auf Stack oder Mittel: Das Protokoll bleibt, auch wenn beides später gelöscht wird.
 */
@Entity(tableName = "tageslog_plan")
data class TagesPlanEntity(@PrimaryKey val datum: String, val inhalt: String)

@Entity(tableName = "tageslog_haken", primaryKeys = ["datum", "stackId", "mittelId"])
data class TagesHakenEntity(
    val datum: String,
    val stackId: String,
    val mittelId: String,
    val variante: DosisVariante,
    val angehaktUm: Long,
    val inhalt: String,
)

@Dao
interface TagesLogDao {
    @Query("SELECT * FROM tageslog_plan ORDER BY datum") suspend fun plaene(): List<TagesPlanEntity>
    @Query("SELECT * FROM tageslog_plan ORDER BY datum DESC LIMIT 1") suspend fun letzterPlan(): TagesPlanEntity?
    @Upsert suspend fun speicherePlan(plan: TagesPlanEntity)
    @Query("SELECT * FROM tageslog_haken WHERE datum = :datum") fun beobachteHaken(datum: String): Flow<List<TagesHakenEntity>>
    @Query("SELECT * FROM tageslog_haken WHERE datum BETWEEN :von AND :bis") suspend fun haken(von: String, bis: String): List<TagesHakenEntity>
    @Upsert suspend fun speichereHaken(haken: List<TagesHakenEntity>)
    @Query("DELETE FROM tageslog_haken WHERE datum = :datum AND stackId = :stackId AND mittelId = :mittelId")
    suspend fun entferneHaken(datum: String, stackId: String, mittelId: String): Int
    @Query("SELECT * FROM tageslog_haken ORDER BY datum, stackId, mittelId") suspend fun alleHaken(): List<TagesHakenEntity>
    @Query("DELETE FROM tageslog_haken WHERE datum = :datum") suspend fun entferneTag(datum: String)
    @Query("DELETE FROM tageslog_haken WHERE mittelId = :mittelId") suspend fun entferneMittel(mittelId: String)
    @Query("DELETE FROM tageslog_haken WHERE datum = :datum AND stackId = :stackId") suspend fun entferneStackHaken(datum: String, stackId: String)
}

@Serializable
data class LogDosis(val stueck: String, val menge: String? = null, val einheit: Int? = null, val einheitText: String? = null)

/**
 * Momentaufnahme eines Mittels in einem Stack. Nur Rohwerte, Texte entstehen erst beim Lesen: Der gespeicherte Planstand wird
 * mit dem aktuellen verglichen, und zwei Geräte mit verschiedenen App-Fassungen dürfen sich dabei nie gegenseitig überschreiben.
 * Felder deshalb nur zusammen mit einer neuen Datenbankversion ändern (dann verweigert der Abgleich gemischte Stände).
 */
@Serializable
data class LogZeile(
    val stackId: String,
    val stack: String,
    val mittelId: String,
    val mittel: String,
    val form: Int,
    val formText: String? = null,
    val beistoffe: String = "",
    val frequenz: Int = 0,
    val alleNTage: Int? = null,
    val frequenzText: String? = null,
    val frei: LogDosis? = null,
    val dienst: LogDosis? = null,
    /** Wechselt sich im selben Stack mit einem anderen Mittel ab: An einem Standard-Tag ist offen, welches dran war. */
    val imWechsel: Boolean = false,
) {
    private fun mittelDomain() = Mittel(
        id = mittelId,
        name = mittel,
        darreichungsform = Darreichungsform.entries.firstOrNull { it.code == form } ?: Darreichungsform.SONSTIGE,
        darreichungsformText = formText,
    )

    private fun eintragDomain() = StackEintrag(
        id = "", stackId = stackId, mittelId = mittelId, reihenfolge = 0, dosen = emptyList(),
        frequenzTyp = FrequenzTyp.entries.firstOrNull { it.code == frequenz } ?: FrequenzTyp.TAEGLICH,
        alleNTage = alleNTage, frequenzText = frequenzText,
    )

    val nachBedarf: Boolean get() = eintragDomain().istNachBedarf()

    /** „alle 3 Tage“, „1x wöchentlich“ …; leer bei täglicher Einnahme. */
    val intervall: String get() = listOfNotNull(eintragDomain().intervallHinweis()?.ifBlank { null }, "im Wechsel".takeIf { imWechsel }).joinToString(", ")

    /** Weder täglich noch nach Bedarf: An einem Standard-Tag ist offen, ob es genau dieser Tag war. */
    val nichtTaeglich: Boolean get() = !nachBedarf && intervall.isNotEmpty()

    /** Stückzahl der gewählten Variante („2“); null, wenn keine Dosis hinterlegt ist. */
    fun stueck(variante: DosisVariante): String? = ((if (variante == DosisVariante.DIENST) dienst else null) ?: frei)?.stueck

    /** Dieselbe Einnahme mit anderer Stückzahl; die Menge je Stück bleibt. */
    fun mitStueck(stueck: String): LogZeile = copy(frei = (frei ?: LogDosis(stueck)).copy(stueck = stueck), dienst = dienst?.copy(stueck = stueck))

    private fun text(d: LogDosis): String {
        val dosis = StackEintragDosis("", DosisVariante.FREI, BigDecimal(d.stueck), d.menge?.let(::BigDecimal), d.einheit?.let { c -> Einheit.entries.firstOrNull { it.code == c } }, d.einheitText)
        val stueck = "${dosis.stueckzahl.stripTrailingZeros().toPlainString()} ${mittelDomain().darreichungsformAnzeige(dosis.stueckzahl)}"
        val menge = dosis.mengeJeStueck?.multiply(dosis.stueckzahl)?.stripTrailingZeros()?.toPlainString()?.replace('.', ',')
        return if (menge == null) stueck else "$menge ${dosis.einheitAnzeige().ifBlank { "Stück" }} · $stueck"
    }

    /** Dosis der gewählten Variante; ohne Variante (Standard-Tag) die freie Dosis und, falls anders, die an Diensttagen. */
    fun dosisText(variante: DosisVariante?): String {
        val f = frei?.let(::text).orEmpty()
        val d = dienst?.let(::text)
        val dosis = when {
            variante == DosisVariante.DIENST -> d ?: f
            variante == null && d != null && d != f -> "$f, an Diensttagen $d"
            else -> f
        }
        return dosisMitBeistoffen(dosis, beistoffe)
    }
}

data class LogEintrag(val zeile: LogZeile, val variante: DosisVariante? = null, val angehaktUm: Long? = null)

/** Ein Tag im Protokoll. [selbst]: Frank hat angehakt; sonst gilt der Standard dieses Tages. */
data class TagesProtokoll(
    val datum: LocalDate,
    val selbst: Boolean,
    val genommen: List<LogEintrag>,
    /** Im Plan aktiv, aber an diesem Tag nicht angehakt (nur bei [selbst]). */
    val ausgelassen: List<LogZeile>,
    /** Aktive Mittel „nach Bedarf“ an einem Standard-Tag: ob genommen, ist unbekannt; sie zählen nicht als genommen. */
    val nachBedarf: List<LogZeile>,
)

class TagesLog(
    private val database: StackLaborDatabase,
    val heute: () -> LocalDate = LocalDate::now,
    private val jetzt: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.tagesLogDao()
    private val stackDao = database.stackDao()
    private val json = Json { ignoreUnknownKeys = true }

    /** Angehakte Mittel des Tages als Paare aus Stack und Mittel; null, solange der Tag unberührt ist. */
    fun beobachteHaken(datum: LocalDate): Flow<Set<Pair<String, String>>?> = beobachteTag(datum).map { it?.keys }.distinctUntilChanged()

    /** Wie [beobachteHaken], dazu je Haken die Momentaufnahme mit der wirklich genommenen Dosis. */
    fun beobachteTag(datum: LocalDate): Flow<Map<Pair<String, String>, LogEintrag>?> = dao.beobachteHaken(datum.toString())
        .map { liste ->
            if (liste.isEmpty()) null
            else liste.filter { it.stackId != NICHTS }.associate { (it.stackId to it.mittelId) to LogEintrag(json.decodeFromString<LogZeile>(it.inhalt), it.variante, it.angehaktUm) }
        }
        .distinctUntilChanged()

    /** Hält den heutigen Planstand fest, wenn er sich geändert hat; ohne Änderung wird nichts geschrieben. */
    suspend fun sicherePlan() {
        database.withTransaction {
            val zeilen = alleZeilen().filter { it.second.aktiv }.map { it.first }
            val letzter = dao.letzterPlan()
            if (letzter == null && zeilen.isEmpty()) return@withTransaction
            val inhalt = json.encodeToString(zeilen)
            if (letzter?.inhalt != inhalt) dao.speicherePlan(TagesPlanEntity(heute().toString(), inhalt))
        }
    }

    /**
     * Hakt ein Mittel für den Tag an oder wieder ab; der Plan bleibt unberührt. Das Mittel darf auch aus einem anderen Stack
     * stammen. [stueck]: abweichende Stückzahl für heute, sonst gilt die aus dem Plan.
     */
    suspend fun schalteUm(datum: LocalDate, stackId: String, mittelId: String, variante: DosisVariante, stueck: String? = null) {
        database.withTransaction {
            if (dao.entferneHaken(datum.toString(), stackId, mittelId) == 0) hakeAn(datum, setOf(stackId to mittelId), variante, stueck)
        }
    }

    /** Ändert die Stückzahl eines gesetzten Hakens; ohne Haken geschieht nichts. */
    suspend fun setzeStueck(datum: LocalDate, stackId: String, mittelId: String, stueck: String) {
        database.withTransaction {
            val tag = datum.toString()
            val haken = dao.haken(tag, tag).firstOrNull { it.stackId == stackId && it.mittelId == mittelId } ?: return@withTransaction
            dao.speichereHaken(listOf(haken.copy(inhalt = json.encodeToString(json.decodeFromString<LogZeile>(haken.inhalt).mitStueck(stueck)))))
        }
    }

    /**
     * Setzt mehrere Haken auf einmal (Jarvis). Abhaken an einem noch unberührten Tag heißt „alles außer diesen“: Dann zählt
     * zuerst der ganze Standard als angehakt.
     */
    suspend fun setze(datum: LocalDate, ziele: Set<Pair<String, String>>, genommen: Boolean, variante: DosisVariante) {
        database.withTransaction {
            val tag = datum.toString()
            // Die Marke „nichts genommen“ zählt hier mit: Der Tag ist dann nicht mehr unberührt.
            val vorhanden = dao.haken(tag, tag).mapTo(mutableSetOf()) { it.stackId to it.mittelId }
            if (genommen) {
                hakeAn(datum, ziele - vorhanden, variante)
            } else {
                if (vorhanden.isEmpty()) {
                    val standard = alleZeilen().filter { it.second.aktiv && !it.first.nachBedarf }.mapTo(linkedSetOf()) { it.first.stackId to it.first.mittelId }
                    hakeAn(datum, standard - ziele, variante)
                }
                ziele.forEach { (stackId, mittelId) -> dao.entferneHaken(tag, stackId, mittelId) }
                // Ausdrücklich zurückgenommen: Bleibt nichts übrig, war es ein Tag ohne Einnahme, nicht der Standard.
                if (dao.haken(tag, tag).isEmpty()) markiereNichts(tag, variante)
            }
        }
    }

    /** „Heute habe ich gar nichts genommen“: nimmt alle Haken weg und hält den Tag als selbst erfasst ohne Mittel fest. */
    suspend fun setzeNichtsGenommen(datum: LocalDate, variante: DosisVariante) {
        database.withTransaction {
            dao.entferneTag(datum.toString())
            markiereNichts(datum.toString(), variante)
        }
    }

    private suspend fun markiereNichts(tag: String, variante: DosisVariante) =
        dao.speichereHaken(listOf(TagesHakenEntity(tag, NICHTS, NICHTS, variante, jetzt(), "")))

    /** Zwei Mittel wurden zusammengeführt: Das Protokoll führt die alten Tage unter dem behaltenen Mittel weiter. */
    suspend fun ersetzeMittel(alt: String, neu: String) {
        database.withTransaction {
            val alle = dao.alleHaken()
            val belegt = alle.filter { it.mittelId == neu }.mapTo(hashSetOf()) { it.datum to it.stackId }
            val umgehaengt = alle.filter { it.mittelId == alt && (it.datum to it.stackId) !in belegt }
                .map { it.copy(mittelId = neu, inhalt = json.encodeToString(json.decodeFromString<LogZeile>(it.inhalt).copy(mittelId = neu))) }
            dao.entferneMittel(alt)
            if (umgehaengt.isNotEmpty()) dao.speichereHaken(umgehaengt)
            dao.plaene().forEach { plan ->
                val zeilen = json.decodeFromString<List<LogZeile>>(plan.inhalt)
                if (zeilen.any { it.mittelId == alt }) {
                    val ersetzt = zeilen.map { if (it.mittelId == alt) it.copy(mittelId = neu) else it }.distinctBy { it.stackId to it.mittelId }
                    dao.speicherePlan(plan.copy(inhalt = json.encodeToString(ersetzt)))
                }
            }
        }
    }

    /** Ein Mittel zieht in einen anderen Stack um: Der heutige Haken zieht mit, frühere Tage bleiben, wie sie waren. */
    suspend fun verschiebeHaken(quellStackId: String, zielStackId: String, zielStackName: String, mittelId: String) {
        database.withTransaction {
            val tag = heute().toString()
            val heutige = dao.haken(tag, tag).filter { it.mittelId == mittelId }
            val haken = heutige.firstOrNull { it.stackId == quellStackId } ?: return@withTransaction
            dao.entferneHaken(tag, quellStackId, mittelId)
            var zeile = json.decodeFromString<LogZeile>(haken.inhalt).copy(stackId = zielStackId, stack = zielStackName)
            // Im Ziel-Stack heute schon angehakt: Beide Einnahmen zählen, die Stückzahlen werden addiert.
            heutige.firstOrNull { it.stackId == zielStackId }?.let { dort ->
                val summe = listOf(zeile.stueck(haken.variante), json.decodeFromString<LogZeile>(dort.inhalt).stueck(dort.variante)).sumOf { it?.toBigDecimalOrNull() ?: BigDecimal.ONE }
                zeile = zeile.mitStueck(summe.toPlainString())
            }
            dao.speichereHaken(listOf(haken.copy(stackId = zielStackId, inhalt = json.encodeToString(zeile))))
        }
    }

    suspend fun exportiere(): Pair<List<TagesPlanEntity>, List<TagesHakenEntity>> = dao.plaene() to dao.alleHaken()

    /** Übernimmt ein gesichertes Protokoll. Der heutige Tag bleibt, wie er hier schon erfasst ist. */
    suspend fun uebernehme(plaene: List<TagesPlanEntity>, haken: List<TagesHakenEntity>) {
        database.withTransaction {
            val tag = heute().toString()
            plaene.filter { it.datum < tag }.forEach { dao.speicherePlan(it) }
            val heuteErfasst = dao.haken(tag, tag).isNotEmpty()
            haken.groupBy { it.datum }.filterKeys { it < tag || (it == tag && !heuteErfasst) }.forEach { (datum, zeilen) ->
                dao.entferneTag(datum)
                dao.speichereHaken(zeilen)
            }
        }
    }

    /** Nimmt alle Haken eines Stacks für den Tag weg und liefert sie fürs Rückgängigmachen. */
    suspend fun entferneAlle(datum: LocalDate, stackId: String): List<TagesHakenEntity> = database.withTransaction {
        val weg = dao.haken(datum.toString(), datum.toString()).filter { it.stackId == stackId }
        if (weg.isNotEmpty()) dao.entferneStackHaken(datum.toString(), stackId)
        weg
    }

    suspend fun stelleWiederHer(haken: List<TagesHakenEntity>) = dao.speichereHaken(haken)

    suspend fun beginn(): LocalDate? = dao.plaene().firstOrNull()?.let { LocalDate.parse(it.datum) }

    /** Alle Tage von [von] bis [bis] (höchstens heute, frühestens ab Beginn des Protokolls), ältester zuerst. */
    suspend fun lies(von: LocalDate, bis: LocalDate): List<TagesProtokoll> {
        val (plaene, haken) = database.withTransaction { dao.plaene() to dao.haken(von.toString(), bis.toString()) }
        val planStaende = plaene.map { LocalDate.parse(it.datum) to json.decodeFromString<List<LogZeile>>(it.inhalt) }
        val erster = planStaende.firstOrNull()?.first ?: return emptyList()
        val hakenJeTag = haken.groupBy { it.datum }
        val ende = minOf(bis, heute())
        var tag = maxOf(von, erster)
        return buildList {
            while (!tag.isAfter(ende)) {
                val plan = planStaende.last { !it.first.isAfter(tag) }.second
                val angehakt = hakenJeTag[tag.toString()].orEmpty()
                add(if (angehakt.isEmpty()) standardTag(tag, plan) else selbstTag(tag, plan, angehakt))
                tag = tag.plusDays(1)
            }
        }
    }

    private fun standardTag(tag: LocalDate, plan: List<LogZeile>): TagesProtokoll {
        val (bedarf, regulaer) = plan.partition { it.nachBedarf }
        return TagesProtokoll(tag, selbst = false, genommen = regulaer.map { LogEintrag(it) }, ausgelassen = emptyList(), nachBedarf = bedarf)
    }

    private fun selbstTag(tag: LocalDate, plan: List<LogZeile>, haken: List<TagesHakenEntity>): TagesProtokoll {
        val folge = plan.withIndex().associate { (i, z) -> (z.stackId to z.mittelId) to i }
        val stackFolge = plan.map { it.stackId }.distinct().withIndex().associate { (i, id) -> id to i }
        val genommen = haken.filter { it.stackId != NICHTS }.map { LogEintrag(json.decodeFromString<LogZeile>(it.inhalt), it.variante, it.angehaktUm) }
            .sortedWith(compareBy({ stackFolge[it.zeile.stackId] ?: Int.MAX_VALUE }, { it.zeile.stackId }, { folge[it.zeile.stackId to it.zeile.mittelId] ?: Int.MAX_VALUE }, { it.angehaktUm }))
        val schluessel = haken.mapTo(hashSetOf()) { it.stackId to it.mittelId }
        // In einem anderen Stack genommen als geplant: Jede solche Einnahme ersetzt eine geplante, sie gilt nicht als ausgelassen.
        val ersatz = haken.filter { (it.stackId to it.mittelId) !in folge }.groupingBy { it.mittelId }.eachCount().toMutableMap()
        val ausgelassen = plan.filter { (it.stackId to it.mittelId) !in schluessel && !it.nachBedarf }.filter { z ->
            val rest = ersatz[z.mittelId] ?: 0
            if (rest > 0) ersatz[z.mittelId] = rest - 1
            rest == 0
        }
        return TagesProtokoll(tag, selbst = true, genommen = genommen, ausgelassen = ausgelassen, nachBedarf = emptyList())
    }

    private suspend fun hakeAn(datum: LocalDate, ziele: Set<Pair<String, String>>, variante: DosisVariante, stueck: String? = null) {
        if (ziele.isEmpty()) return
        dao.entferneHaken(datum.toString(), NICHTS, NICHTS)
        val zeit = jetzt()
        val alle = alleZeilen()
        val eigene = alle.map { it.first }.filter { (it.stackId to it.mittelId) in ziele }
        // Mittel aus einem anderen Stack: Die Dosis kommt von dort (aktiver Eintrag zuerst), gezählt wird es im gewählten Stack.
        val fremde = (ziele - eigene.map { it.stackId to it.mittelId }.toSet()).mapNotNull { (stackId, mittelId) ->
            val stack = stackDao.holeAlleStacks().map { it.toDomain() }.firstOrNull { it.id == stackId } ?: return@mapNotNull null
            val vorlage = alle.filter { it.first.mittelId == mittelId }.let { l -> l.firstOrNull { it.second.aktiv } ?: l.firstOrNull() } ?: return@mapNotNull null
            vorlage.first.copy(stackId = stackId, stack = stack.name, imWechsel = false)
        }
        dao.speichereHaken(
            (eigene + fremde).map { if (stueck == null) it else it.mitStueck(stueck) }
                .map { TagesHakenEntity(datum.toString(), it.stackId, it.mittelId, variante, zeit, json.encodeToString(it)) },
        )
    }

    /** Alle Einträge aller Stacks (auch ausgeschaltete) in der Reihenfolge der App. */
    private suspend fun alleZeilen(): List<Pair<LogZeile, StackEintrag>> {
        val mittel = database.katalogDao().holeAlle().associate { it.mittel.id to it.toDomain() }
        return stackDao.holeAlleStacks().map { it.toDomain() }.flatMap { stack ->
            val eintraege = stackDao.holeEintraege(stack.id).map { it.toDomain() }
            // Ein Wechsel ist oft nur an einem der beiden Mittel hinterlegt und zählt nur, wenn beide im Stack aktiv sind.
            val aktiv = eintraege.filter { it.aktiv }
            val imWechsel = aktiv.flatMap { e ->
                e.alternationsPartnerMittelIds.filter { p -> p != e.mittelId && aktiv.any { it.mittelId == p } }.flatMap { listOf(e.mittelId, it) }
            }.toSet()
            eintraege.mapNotNull { e -> mittel[e.mittelId]?.let { zeile(stack, e, it, e.mittelId in imWechsel) to e } }
        }
    }

    private fun zeile(stack: Stack, e: StackEintrag, m: Mittel, imWechsel: Boolean): LogZeile {
        fun dosis(v: DosisVariante) = e.dosen.firstOrNull { it.variante == v }
            ?.let { LogDosis(it.stueckzahl.toPlainString(), it.mengeJeStueck?.toPlainString(), it.einheit?.code, it.einheitText) }
        return LogZeile(
            stackId = stack.id, stack = stack.name, mittelId = m.id, mittel = m.name,
            form = m.darreichungsform.code, formText = m.darreichungsformText, beistoffe = m.beistoffe,
            frequenz = e.frequenzTyp.code, alleNTage = e.alleNTage, frequenzText = e.frequenzText,
            frei = dosis(DosisVariante.FREI), dienst = dosis(DosisVariante.DIENST),
            imWechsel = imWechsel,
        )
    }

    private companion object {
        /** Stack- und Mittel-Kennung der Marke „heute nichts genommen“. */
        const val NICHTS = ""
    }
}
