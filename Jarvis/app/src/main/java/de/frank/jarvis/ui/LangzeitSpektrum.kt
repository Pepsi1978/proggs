package de.frank.jarvis.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.frank.jarvis.gedaechtnis.Cortex
import de.frank.jarvis.gedaechtnis.LangzeitSpeicher
import de.frank.jarvis.ui.theme.Farben
import de.frank.jarvis.ui.theme.LocalBewegung
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.antippen
import de.frank.jarvis.ui.theme.glas
import java.util.Locale

/** Die Farben der Kategorien, wie im Dashboard der Cortex-App: Platz in der Reihenfolge = Farbe, so unterscheiden sich Nachbarn immer. */
private val SPEKTRUM = listOf(
    0xFF7B7BF5, 0xFF4FD1B0, 0xFFF08A5A, 0xFFF2698E, 0xFF5AB0F2, 0xFFF2B65A, 0xFFB68CF5, 0xFF3FD0D6, 0xFFE25555, 0xFF9BD05A, 0xFF5A7BF2, 0xFFF25AC0, 0xFFD0C45A,
).map { Color(it) }

enum class LangzeitSortierung(val wort: String) { AKTUALITAET("Aktualität"), MENGE("Menge"), ALPHABET("Alphabet") }

/** Eine Kategorie im Spektrum: [pfad] vollständig („KI/Arbeitsweise“), [neueste]: jüngste inhaltliche Änderung darin. */
internal data class SpektrumTeil(val pfad: String, val anzahl: Int, val neueste: Long) { val name get() = pfad.substringAfterLast('/').replaceFirstChar { it.titlecase(Locale.GERMANY) } }

private fun gleich(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)

/** Steht der Eintrag unter [pfad] oder darunter? */
internal fun LangzeitSpeicher.Zeile.unter(pfad: String): Boolean =
    if (kategorien.isEmpty()) gleich(pfad, Cortex.OHNE_KATEGORIE) else kategorien.any { gleich(it, pfad) || it.trim().startsWith("${pfad.trim()}/", ignoreCase = true) }

/** Die Kategorien eine Ebene unter [pfad] (leer = die obersten). Jeder Eintrag zählt je Kategorie einmal, auch mit mehreren Unterkategorien. */
internal fun spektrum(zeilen: List<LangzeitSpeicher.Zeile>, pfad: String, sortierung: LangzeitSortierung): List<SpektrumTeil> {
    val namen = LinkedHashMap<String, String>(); val anzahl = HashMap<String, Int>(); val neueste = HashMap<String, Long>()
    val tiefe = if (pfad.isEmpty()) 0 else pfad.count { it == '/' } + 1
    for (z in zeilen) {
        val hier = (if (z.kategorien.isEmpty()) listOf(Cortex.OHNE_KATEGORIE) else z.kategorien).mapNotNull { k ->
            if (pfad.isNotEmpty() && !k.trim().startsWith("${pfad.trim()}/", ignoreCase = true)) return@mapNotNull null
            k.split('/').map { it.trim() }.filter { it.isNotEmpty() }.takeIf { it.size > tiefe }?.take(tiefe + 1)?.joinToString("/")
        }.distinctBy { it.lowercase() }
        for (k in hier) { val s = k.lowercase(); namen.putIfAbsent(s, k); anzahl.merge(s, 1, Int::plus); neueste.merge(s, z.geaendert, ::maxOf) }
    }
    val teile = namen.map { (s, n) -> SpektrumTeil(n, anzahl.getValue(s), neueste.getValue(s)) }
    val abc = compareBy<SpektrumTeil, String>(java.text.Collator.getInstance(Locale.GERMANY) as Comparator<in String>) { it.name }
    return when (sortierung) {
        LangzeitSortierung.AKTUALITAET -> teile.sortedWith(compareByDescending<SpektrumTeil> { it.neueste }.then(abc))
        LangzeitSortierung.MENGE -> teile.sortedWith(compareByDescending<SpektrumTeil> { it.anzahl }.then(abc))
        LangzeitSortierung.ALPHABET -> teile.sortedWith(abc)
    }
}

/** Was die Ansicht „Einträge“ gerade zeigt; eine Stelle für Finger und Sprache. Beim Öffnen immer nach Aktualität und ohne Auswahl. */
object LangzeitStand {
    var sortierung by mutableStateOf(LangzeitSortierung.AKTUALITAET)
    var pfad by mutableStateOf("")
    var suche by mutableStateOf("")
    var zoom by mutableFloatStateOf(1f)
    /** Der geöffnete Eintrag. */
    var offen by mutableStateOf<String?>(null)
    /** Neue Liste: oben beginnen statt mittendrin zu stehen. */
    val liste = LazyListState()

    fun zuruecksetzen() { sortierung = LangzeitSortierung.AKTUALITAET; pfad = ""; suche = ""; offen = null; liste.requestScrollToItem(0) }
    /** Danach wieder oben beginnen: Balken, Rückweg und die ersten Einträge der Auswahl sind dann zusammen zu sehen. */
    fun waehle(neu: String) { pfad = neu; offen = null; liste.requestScrollToItem(0) }
}

/** Reiter „Einträge“: das Dashboard der Cortex-App. Spektrum, Kategorien, Suche und darunter die Einträge. */
@Composable
internal fun SpektrumAnsicht(b: LangzeitSpeicher.Bestand?, fehler: String, nochmal: () -> Unit) {
    val f = LocalFarben.current
    val st = LangzeitStand
    if (b == null) {
        if (fehler.isEmpty()) Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = f.primaer, strokeWidth = 3.dp) }
        else Column(Modifier.padding(top = 12.dp)) {
            Text("Das Langzeitgedächtnis ist gerade nicht erreichbar: $fehler", color = f.textLeise, fontSize = 15.sp, lineHeight = 21.sp)
            Knopf("Erneut versuchen", Modifier.padding(top = 12.dp).fillMaxWidth(), haupt = false) { nochmal() }
        }
        return
    }
    // Farben hängen an der obersten Ebene in der gewählten Reihenfolge; Unterkategorien und Karten nehmen sie von dort.
    val oben = remember(b.zeilen, st.sortierung) { spektrum(b.zeilen, "", st.sortierung) }
    val farbe = remember(oben) { oben.withIndex().associate { (i, t) -> t.pfad.lowercase() to SPEKTRUM[i % SPEKTRUM.size] } }
    fun farbeVon(k: String) = farbe[k.substringBefore('/').trim().lowercase()] ?: SPEKTRUM[0]
    val unter = remember(b.zeilen, st.sortierung, st.pfad) { if (st.pfad.isEmpty()) emptyList() else spektrum(b.zeilen, st.pfad, st.sortierung) }
    val worte = remember(st.suche) { st.suche.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() } }
    val gezeigt = remember(b.zeilen, st.pfad, worte, st.sortierung) {
        when {
            worte.isEmpty() && st.pfad.isEmpty() && st.sortierung != LangzeitSortierung.AKTUALITAET -> emptyList()
            else -> b.zeilen.filter { z -> (st.pfad.isEmpty() || z.unter(st.pfad)) && worte.all { it in z.klein } }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = st.liste, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)) {
        item(key = "spektrum", contentType = "spektrum") { SpektrumKarte(b.zeilen.size, oben, unter, farbe) }
        item(key = "suche", contentType = "suche") { Eingabe(st.suche, { st.suche = it }, "Im Gedächtnis suchen", Modifier.fillMaxWidth()) }
        if (fehler.isNotEmpty()) item(key = "fehler", contentType = "text") { Text("Keine Verbindung ($fehler). Stand von ${zeitKurz(b.zeit)} Uhr.", color = f.textSchwach, fontSize = 13.sp) }
        if (st.pfad.isNotEmpty() || worte.isNotEmpty()) item(key = "zahl", contentType = "text") {
            Text(if (gezeigt.isEmpty()) "Nichts gefunden." else if (gezeigt.size == 1) "1 Eintrag" else "${zahl(gezeigt.size)} Einträge", color = f.textSchwach, fontSize = 13.sp)
        }
        items(gezeigt, key = { it.id }, contentType = { "eintrag" }) { z -> EintragKarte(z, ::farbeVon) { st.offen = z.id } }
    }
}

private val MONO = FontFamily.Monospace

@Composable
private fun SpektrumKarte(gesamt: Int, oben: List<SpektrumTeil>, unter: List<SpektrumTeil>, farbe: Map<String, Color>) {
    val f = LocalFarben.current
    val st = LangzeitStand
    val kopf = st.pfad.substringBefore('/').trim().lowercase()
    BoxWithConstraints(Modifier.fillMaxWidth().glas(f, 20.dp, erhoeht = 0.6f).clip(RoundedCornerShape(20.dp))) {
        // Auf dem aufgeklappten Fold und dem Tablet stehen die Kategorien zweispaltig, sonst wäre der Weg zu den Einträgen sehr lang.
        val spalten = if (maxWidth > 520.dp) 2 else 1
        // Der Lichtschein oben rechts aus der Cortex-App, in der Farbe des Jarvis-Designs.
        Box(Modifier.align(Alignment.TopEnd).offset(x = 70.dp, y = (-90).dp).size(260.dp).background(Brush.radialGradient(listOf(f.primaer.copy(alpha = if (f.dunkel) 0.24f else 0.16f), Color.Transparent))))
        Column(Modifier.padding(18.dp)) {
            Text("GEDÄCHTNIS-SPEKTRUM", color = f.textLeise, fontFamily = MONO, fontSize = 11.sp, letterSpacing = 2.sp)
            Row(Modifier.padding(vertical = 6.dp).semantics(mergeDescendants = true) { contentDescription = if (gesamt == 1) "1 Eintrag" else "$gesamt Einträge" }, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Zaehler(gesamt)
                Text(if (gesamt == 1) "EINTRAG" else "EINTRÄGE", Modifier.padding(bottom = 7.dp), color = f.textLeise, fontFamily = MONO, fontSize = 11.sp, letterSpacing = 1.5.sp)
            }
            FlowRow(Modifier.padding(top = 6.dp, bottom = 13.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LangzeitSortierung.entries.forEach { s -> SortierKnopf(s.wort, st.sortierung == s, f) { st.sortierung = s; st.liste.requestScrollToItem(0) } }
            }
            Row(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(8.dp)).background(f.flaeche), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                oben.forEach { t ->
                    val gewaehlt = kopf.isEmpty() || t.pfad.lowercase() == kopf
                    val c = farbe.getValue(t.pfad.lowercase()).copy(alpha = if (gewaehlt) 1f else 0.22f)
                    Box(Modifier.weight(t.anzahl.toFloat()).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(Brush.verticalGradient(listOf(c, c.copy(alpha = c.alpha * 0.72f))))
                        .clickable(onClickLabel = "${t.name}, ${t.anzahl}") { st.waehle(if (t.pfad.lowercase() == kopf) "" else t.pfad) })
                }
            }
            if (st.pfad.isNotEmpty()) FlowRow(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.Center) {
                Krume("Alle", false, f) { st.waehle("") }
                val teile = st.pfad.split('/')
                teile.forEachIndexed { i, t ->
                    Text("›", Modifier.padding(vertical = 8.dp), color = f.textSchwach, fontSize = 14.sp)
                    Krume(t.trim().replaceFirstChar { it.titlecase(Locale.GERMANY) }, i == teile.lastIndex, f) { st.waehle(teile.take(i + 1).joinToString("/")) }
                }
            }
            val zeilen = if (st.pfad.isEmpty()) oben else unter
            if (zeilen.isNotEmpty()) Column(Modifier.padding(top = if (st.pfad.isEmpty()) 12.dp else 4.dp).zweiFingerZoom()) {
                val z = st.zoom
                // Spaltenweise gelesen: erst die linke Spalte von oben nach unten, dann die rechte.
                val hoehe = (zeilen.size + spalten - 1) / spalten
                for (y in 0 until hoehe) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    for (x in 0 until spalten) {
                        val i = x * hoehe + y
                        val t = zeilen.getOrNull(i)
                        if (t == null) { Spacer(Modifier.weight(1f)); continue }
                        Row(Modifier.weight(1f).antippen(haptik = false) { st.waehle(t.pfad) }.padding(vertical = (7f * z).dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size((11f * z).dp).clip(RoundedCornerShape((3f * z).dp)).background(if (st.pfad.isEmpty()) farbe.getValue(t.pfad.lowercase()) else SPEKTRUM[i % SPEKTRUM.size]))
                            Spacer(Modifier.width(10.dp))
                            Text(t.name, Modifier.weight(1f).padding(end = 10.dp), color = f.text, fontSize = (15f * z).sp)
                            Text(zahl(t.anzahl), color = f.textLeise, fontFamily = MONO, fontSize = (13f * z).sp)
                        }
                    }
                }
            }
        }
    }
}

/** Zwei Finger vergrößern nur die Kategorienliste (1,0 bis 1,35), ein Finger scrollt weiter die Seite. */
private fun Modifier.zweiFingerZoom() = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        while (true) {
            val e = awaitPointerEvent()
            if (e.changes.count { it.pressed } >= 2) {
                LangzeitStand.zoom = (LangzeitStand.zoom * e.calculateZoom()).coerceIn(ZOOM_MIN, ZOOM_MAX)
                e.changes.forEach { it.consume() }
            }
            if (e.changes.none { it.pressed }) break
        }
    }
}

const val ZOOM_MIN = 1f
const val ZOOM_MAX = 1.35f

/** Nur diese Zahl zeichnet sich beim Hochzählen neu. Danach springt sie bei jeder Änderung vom alten auf den neuen Stand. */
@Composable
private fun Zaehler(ziel: Int) {
    val f = LocalFarben.current
    val bewegt = LocalBewegung.current
    val wert = remember { Animatable(if (bewegt) 0f else ziel.toFloat()) }
    LaunchedEffect(ziel) { if (bewegt) wert.animateTo(ziel.toFloat(), tween(1100, easing = CubicBezierEasing(0.22f, 0.61f, 0.36f, 1f))) else wert.snapTo(ziel.toFloat()) }
    Text(zahl(Math.round(wert.value)), color = f.text, fontSize = 44.sp, lineHeight = 46.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun SortierKnopf(text: String, aktiv: Boolean, f: Farben, tippen: () -> Unit) {
    val c = if (aktiv) f.primaer else f.textLeise
    Row(Modifier.heightIn(min = 36.dp).clip(CircleShape).background(if (aktiv) f.primaer.copy(alpha = 0.18f) else Color.Transparent).border(1.dp, if (aktiv) f.primaer.copy(alpha = 0.55f) else f.textSchwach.copy(alpha = 0.45f), CircleShape)
        .antippen(haptik = false) { tippen() }.padding(horizontal = 13.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (aktiv) { Box(Modifier.size(6.dp).background(c, CircleShape)); Spacer(Modifier.width(6.dp)) }
        Text(text, color = c, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Krume(text: String, hier: Boolean, f: Farben, tippen: () -> Unit) {
    Text(text, Modifier.antippen(haptik = false) { tippen() }.padding(horizontal = 6.dp, vertical = 8.dp), color = if (hier) f.text else f.primaer, fontSize = 14.sp, fontWeight = if (hier) FontWeight.Bold else FontWeight.SemiBold)
}

@Composable
private fun EintragKarte(z: LangzeitSpeicher.Zeile, farbe: (String) -> Color, oeffnen: () -> Unit) {
    val f = LocalFarben.current
    Column(Modifier.fillMaxWidth().glas(f, 16.dp, erhoeht = 0.4f).antippen(haptik = false) { oeffnen() }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Text(Cortex.anzeigeTitel(z.titel).ifBlank { "Ohne Titel" }, Modifier.weight(1f).padding(end = 10.dp), color = f.text, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(zeitKurz(z.geaendert), Modifier.padding(top = 3.dp), color = f.textSchwach, fontSize = 12.sp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            z.kategorien.ifEmpty { listOf(Cortex.OHNE_KATEGORIE) }.forEach { k -> KategorieMarke(k, farbe(k)) }
        }
        if (z.text.isNotBlank()) Text(z.auszug, color = f.textLeise, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Farbige Marke einer Kategorie. Im hellen Design steht der Name in der Textfarbe, die Kategoriefarben wären dort zu blass. */
@Composable
private fun KategorieMarke(k: String, c: Color) {
    val f = LocalFarben.current
    Row(Modifier.background(c.copy(alpha = if (f.dunkel) 0.16f else 0.22f), RoundedCornerShape(7.dp)).padding(horizontal = 9.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).background(c, CircleShape))
        Text(k.substringAfterLast('/').replaceFirstChar { it.titlecase(Locale.GERMANY) }, Modifier.padding(start = 6.dp), color = if (f.dunkel) c else f.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
