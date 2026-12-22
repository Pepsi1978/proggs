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
    val intervall: String get() = eintragDomain().intervallHinweis().orEmpty()

    /** Weder täglich noch nach Bedarf: An einem Standard-Tag ist offen, ob es genau dieser Tag war. */
    val nichtTaeglich: Boolean get() = !nachBedarf && intervall.isNotEmpty()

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

    /** Heute angehakte Mittel als Paare aus Stack und Mittel. */
    fun beobachteHaken(datum: LocalDate): Flow<Set<Pair<String, String>>> = dao.beobachteHaken(datum.toString())
        .map { liste -> liste.mapTo(linkedSetOf()) { it.stackId to it.mittelId } as Set<Pair<String, String>> }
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

    /** Hakt ein Mittel für den Tag an oder wieder ab; der Plan bleibt unberührt. */
    suspend fun schalteUm(datum: LocalDate, stackId: String, mittelId: String, variante: DosisVariante) {
        database.withTransaction {
            if (dao.entferneHaken(datum.toString(), stackId, mittelId) == 0) hakeAn(datum, setOf(stackId to mittelId), variante)
        }
    }

    /**
     * Setzt mehrere Haken auf einmal (Jarvis). Abhaken an einem noch unberührten Tag heißt „alles außer diesen“: Dann zählt
     * zuerst der ganze Standard als angehakt.
     */
    suspend fun setze(datum: LocalDate, ziele: Set<Pair<String, String>>, genommen: Boolean, variante: DosisVariante) {
        database.withTransaction {
            val tag = datum.toString()
            val vorhanden = dao.haken(tag, tag).mapTo(mutableSetOf()) { it.stackId to it.mittelId }
            if (genommen) {
                hakeAn(datum, ziele - vorhanden, variante)
            } else {
                if (vorhanden.isEmpty()) {
                    val standard = alleZeilen().filter { it.second.aktiv && !it.first.nachBedarf }.mapTo(linkedSetOf()) { it.first.stackId to it.first.mittelId }
                    hakeAn(datum, standard - ziele, variante)
                }
                ziele.forEach { (stackId, mittelId) -> dao.entferneHaken(tag, stackId, mittelId) }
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
        val genommen = haken.map { LogEintrag(json.decodeFromString<LogZeile>(it.inhalt), it.variante, it.angehaktUm) }
            .sortedWith(compareBy({ stackFolge[it.zeile.stackId] ?: Int.MAX_VALUE }, { it.zeile.stackId }, { folge[it.zeile.stackId to it.zeile.mittelId] ?: Int.MAX_VALUE }, { it.angehaktUm }))
        val schluessel = haken.mapTo(hashSetOf()) { it.stackId to it.mittelId }
        return TagesProtokoll(tag, selbst = true, genommen = genommen, ausgelassen = plan.filter { (it.stackId to it.mittelId) !in schluessel && !it.nachBedarf }, nachBedarf = emptyList())
    }

    private suspend fun hakeAn(datum: LocalDate, ziele: Set<Pair<String, String>>, variante: DosisVariante) {
        if (ziele.isEmpty()) return
        val zeit = jetzt()
        dao.speichereHaken(
            alleZeilen().map { it.first }.filter { (it.stackId to it.mittelId) in ziele }
                .map { TagesHakenEntity(datum.toString(), it.stackId, it.mittelId, variante, zeit, json.encodeToString(it)) },
        )
    }

    /** Alle Einträge aller Stacks (auch ausgeschaltete) in der Reihenfolge der App. */
    private suspend fun alleZeilen(): List<Pair<LogZeile, StackEintrag>> {
        val mittel = database.katalogDao().holeAlle().associate { it.mittel.id to it.toDomain() }
        return stackDao.holeAlleStacks().map { it.toDomain() }.flatMap { stack ->
            stackDao.holeEintraege(stack.id).map { it.toDomain() }.mapNotNull { e -> mittel[e.mittelId]?.let { zeile(stack, e, it) to e } }
        }
    }

    private fun zeile(stack: Stack, e: StackEintrag, m: Mittel): LogZeile {
        fun dosis(v: DosisVariante) = e.dosen.firstOrNull { it.variante == v }
            ?.let { LogDosis(it.stueckzahl.toPlainString(), it.mengeJeStueck?.toPlainString(), it.einheit?.code, it.einheitText) }
        return LogZeile(
            stackId = stack.id, stack = stack.name, mittelId = m.id, mittel = m.name,
            form = m.darreichungsform.code, formText = m.darreichungsformText, beistoffe = m.beistoffe,
            frequenz = e.frequenzTyp.code, alleNTage = e.alleNTage, frequenzText = e.frequenzText,
            frei = dosis(DosisVariante.FREI), dienst = dosis(DosisVariante.DIENST),
        )
    }
}
