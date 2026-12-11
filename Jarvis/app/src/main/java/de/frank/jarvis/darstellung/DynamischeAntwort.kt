package de.frank.jarvis.darstellung

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material.icons.rounded.TrendingFlat
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.frank.jarvis.darstellung.A2uiLayout.Knoten
import de.frank.jarvis.ui.AntwortText
import de.frank.jarvis.ui.theme.Farben
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.glas

/**
 * Eine Antwort im dynamischen Design: oben die geprüfte Darstellung [wurzel], darunter aufklappbar der vollständige Text
 * (derselbe wie im klassischen Design; Kopieren und Vorlesen nutzen ihn unverändert). Die Breite entscheidet, nicht das Gerät:
 * Außendisplay schmal (Vergleiche wischbar), geöffnetes Fold und Tablet breit (Vergleiche nebeneinander).
 * Entsteht die Oberfläche noch ([entwurf], [wurzel] null), wächst sie hier Baustein für Baustein; das Endlayout ersetzt sie an
 * derselben Stelle, ohne Umbau. Kam der Text vor dem ersten Baustein, bleibt er offen und klappt nicht von selbst zu.
 */
@Composable
fun DynamischeAntwort(layout: String, wurzel: Knoten?, text: String, modifier: Modifier = Modifier, entwurf: A2uiEntwurf? = null) {
    val f = LocalFarben.current
    // Ist genau dieses Layout schon einmal beim Zeichnen abgestürzt, bleibt die Antwort klassisch (Grund steht im Logbuch).
    if (wurzel != null && A2uiSchutz.gesperrt(layout)) { AntwortText(text, modifier); return }
    // Früh gestaltete Oberflächen zeigen nur Daten (Jarvis' Bewertung steht im Text): Text dann offen lassen, ebenso wenn er vor dem ersten Baustein kam.
    var textOffen by rememberSaveable(text) { mutableStateOf(entwurf != null && (entwurf.wurzel == null || entwurf.frueh)) }
    Column(modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (wurzel != null) FertigeFlaeche(layout, wurzel, f)
        else if (entwurf != null) EntstehendeFlaeche(entwurf)
        Row(
            Modifier.clip(RoundedCornerShape(12.dp))
                .semantics { contentDescription = if (textOffen) "Volltext ausblenden" else "Volltext anzeigen" }
                .tippbar { textOffen = !textOffen }.padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (textOffen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = f.textLeise, modifier = Modifier.size(18.dp))
            Text(if (textOffen) "Volltext ausblenden" else "Volltext anzeigen", color = f.textLeise, fontSize = 13.5.sp, modifier = Modifier.padding(start = 4.dp))
        }
        if (textOffen) AntwortText(text)
    }
}

/** Das geprüfte Endlayout, mit Absturzschutz über die offizielle A2UI-Laufzeit gezeichnet. */
@Composable
private fun FertigeFlaeche(layout: String, wurzel: Knoten, f: Farben) {
    // Absturzschutz: Solange diese Antwort gezeichnet wird, gilt ihr Layout als aktiv (nur im Speicher, ohne Plattenzugriff).
    val schluessel = remember(layout) { A2uiSchutz.schluessel(layout) }
    remember(schluessel) { A2uiSchutz.aktiv(schluessel) }
    androidx.compose.runtime.DisposableEffect(schluessel) { onDispose { A2uiSchutz.inaktiv(schluessel) } }
    // Gezeichnet über die offizielle A2UI-Laufzeit (androidx.a2ui.compose); bis die Fläche bereit ist und nach einem Fehler
    // der Bibliothek zeichnet der eigene Weg dieselben Bausteine.
    A2uiBibliothekFlaeche(layout) { Baustein(wurzel, f) }
}

/**
 * Die Oberfläche, während der Gestalter sie schreibt: Fortschrittszeile (Bausteine, Sekunden) und darunter, was schon fertig ist,
 * über den eigenen Zeichenweg (Zwischenstände gehen nie an die Bibliothek und werden nie gespeichert). Noch fehlende, schon
 * genannte Bausteine stehen als pulsierende Platzhalter da.
 */
@Composable
fun EntstehendeFlaeche(entwurf: A2uiEntwurf) {
    val f = LocalFarben.current
    // Absturzschutz: Stürzt ein Zwischenstand ab, zählt das als Absturz, ohne fremde, schon gespeicherte Layouts zu sperren.
    val schluessel = remember { A2uiSchutz.ENTWURF + System.nanoTime() }
    remember(schluessel) { A2uiSchutz.aktiv(schluessel) }
    androidx.compose.runtime.DisposableEffect(schluessel) { onDispose { A2uiSchutz.inaktiv(schluessel) } }
    var jetzt by remember { mutableStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(entwurf) { while (true) { jetzt = System.currentTimeMillis(); kotlinx.coroutines.delay(1_000) } }
    val sekunden = ((jetzt - entwurf.beginn) / 1_000).coerceAtLeast(0)
    Column(Modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!entwurf.fertig) Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), color = f.primaer, strokeWidth = 2.dp)
            val n = entwurf.bausteine
            Text((if (n == 0) "Jarvis gestaltet die Oberfläche" else "Oberfläche entsteht · $n Bausteine") + (if (sekunden >= 2) " · $sekunden s" else " …"),
                color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
        }
        entwurf.wurzel?.let { Baustein(it, f) }
    }
}

/** Ein schon genannter, noch nicht geschriebener Baustein: ruhig pulsierende Fläche, bis er da ist. */
@Composable
private fun PlatzhalterBaustein(f: Farben) {
    val puls = androidx.compose.animation.core.rememberInfiniteTransition(label = "platzhalter")
    val alpha by puls.animateFloat(0.04f, 0.12f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900),
        androidx.compose.animation.core.RepeatMode.Reverse), label = "puls")
    Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).background(f.text.copy(alpha = alpha)))
}

private fun Modifier.tippbar(aktion: () -> Unit): Modifier = this.clickable(onClick = aktion)

/** Ein Baustein samt Kindern, ohne Bibliothek (Rückfall und Platzhalter, solange die A2UI-Fläche lädt). */
@Composable
internal fun Baustein(k: Knoten, f: Farben) {
    when (k) {
        is A2uiLayout.Spalte -> Untereinander(k.kinder.size) { Baustein(k.kinder[it], f) }
        is A2uiLayout.Liste -> if (k.waagerecht) Nebeneinander(k.kinder.size) { Baustein(k.kinder[it], f) } else Untereinander(k.kinder.size) { Baustein(k.kinder[it], f) }
        is A2uiLayout.Zeile -> Nebeneinander(k.kinder.size) { Baustein(k.kinder[it], f) }
        is A2uiLayout.Karte -> KartenRahmen(f, k.ton) { Baustein(k.kind, f) }
        else -> Blatt(k, f)
    }
}

@Composable
internal fun Untereinander(anzahl: Int, kind: @Composable (Int) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { repeat(anzahl) { kind(it) } }
}

/**
 * Eine Karte: ohne [ton] die Glaskarte des Jarvis-Designs, mit Ton farbig hinterlegt (Verlauf und Rand in der Bedeutungsfarbe),
 * damit sie sich deutlich vom klassischen Chattext abhebt.
 */
@Composable
internal fun KartenRahmen(f: Farben, ton: A2uiLayout.Ton? = null, inhalt: @Composable () -> Unit) {
    if (ton == null) { Box(Modifier.fillMaxWidth().glas(f, 16.dp, erhoeht = 0.35f).padding(14.dp)) { inhalt() }; return }
    val farbe = tonFarbe(f, ton)
    val form = RoundedCornerShape(18.dp)
    val staerke = if (f.dunkel) 0.30f else 0.18f
    Box(
        Modifier.fillMaxWidth().clip(form)
            .background(Brush.linearGradient(listOf(farbe.copy(alpha = staerke), farbe.copy(alpha = staerke * 0.35f))))
            .border(1.dp, farbe.copy(alpha = 0.45f), form)
            .padding(14.dp),
    ) { inhalt() }
}

/** Bedeutungsfarben aus dem Jarvis-Design; Warnung als festes Bernstein, das hell wie dunkel lesbar bleibt. */
internal fun tonFarbe(f: Farben, ton: A2uiLayout.Ton): Color = when (ton) {
    A2uiLayout.Ton.POSITIV -> f.erfolg
    A2uiLayout.Ton.NEGATIV -> f.gefahr
    // Im hellen Design dunkleres Bernstein, damit Text in Warnfarbe genug Kontrast hat.
    A2uiLayout.Ton.WARNUNG -> if (f.dunkel) Color(0xFFF59E0B) else Color(0xFFB45309)
    A2uiLayout.Ton.INFO -> f.primaer
    A2uiLayout.Ton.AKZENT -> f.tertiaer
    A2uiLayout.Ton.NEUTRAL -> f.textLeise
}

/** Bausteine ohne Kinder; beide Wege (Bibliothek und Rückfall) zeichnen sie mit genau dieser Funktion. */
@Composable
internal fun Blatt(k: Knoten, f: Farben) {
    when (k) {
        is A2uiLayout.Text -> TextBaustein(k, f)
        is A2uiLayout.Spalte, is A2uiLayout.Liste, is A2uiLayout.Zeile, is A2uiLayout.Karte -> Baustein(k, f)
        A2uiLayout.Platzhalter -> PlatzhalterBaustein(f)
        A2uiLayout.Trenner -> Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).height(1.dp).background(f.textLeise.copy(alpha = 0.25f)))
        is A2uiLayout.Bild -> BildBaustein(k, f)
        is A2uiLayout.Tabelle -> TabellenBaustein(k, f)
        is A2uiLayout.Diagramm -> when (k.art) {
            A2uiLayout.DiagrammArt.LINIE -> LinienDiagramm(k, f)
            A2uiLayout.DiagrammArt.BALKEN -> BalkenDiagramm(k, f)
            A2uiLayout.DiagrammArt.KREIS, A2uiLayout.DiagrammArt.RING -> KreisDiagramm(k, f)
        }
        is A2uiLayout.Kennzahl -> KennzahlBaustein(k, f)
        is A2uiLayout.Fortschritt -> if (k.ring) FortschrittRing(k, f) else FortschrittBalken(k, f)
        is A2uiLayout.Plakette -> {
            val farbe = tonFarbe(f, k.ton)
            Text(k.text, Modifier.clip(RoundedCornerShape(50)).background(farbe.copy(alpha = if (f.dunkel) 0.28f else 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp),
                color = if (k.ton == A2uiLayout.Ton.NEUTRAL) f.text else farbe, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        is A2uiLayout.Merkmale -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            k.eintraege.forEach { (l, w) ->
                Row(Modifier.fillMaxWidth()) {
                    Text(l, Modifier.weight(0.42f).padding(end = 8.dp), color = f.textLeise, fontSize = 14.sp, lineHeight = 19.sp)
                    Text(w, Modifier.weight(0.58f), color = f.text, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        is A2uiLayout.Hinweis -> {
            val farbe = tonFarbe(f, k.ton)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(12.dp)).background(farbe.copy(alpha = if (f.dunkel) 0.20f else 0.12f))) {
                Box(Modifier.width(4.dp).fillMaxHeight().background(farbe))
                Text(k.text, Modifier.padding(horizontal = 12.dp, vertical = 10.dp), color = f.text, fontSize = 15.sp, lineHeight = 21.sp)
            }
        }
        is A2uiLayout.Quelle -> QuellenBaustein(k, f)
    }
}

/** Große Kennzahl: Wert groß in der Tonfarbe, Trendpfeil daneben, Bezeichnung und Vergleich darunter. */
@Composable
private fun KennzahlBaustein(k: A2uiLayout.Kennzahl, f: Farben) {
    val farbe = k.ton?.let { tonFarbe(f, it) } ?: f.primaer
    // Schmale Karten (drei nebeneinander) bekommen eine kleinere Zahl statt einer abgeschnittenen.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val gross = when { maxWidth < 150.dp -> 22.sp; maxWidth < 200.dp -> 26.sp; else -> 32.sp }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (k.bezeichnung.isNotEmpty()) Text(k.bezeichnung.uppercase(), color = f.textLeise, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(k.wert, color = farbe, fontSize = gross, fontWeight = FontWeight.Bold, lineHeight = gross * 1.15f, maxLines = 2, modifier = Modifier.weight(1f, fill = false))
            k.trend?.let { t ->
                val icon = when (t) { A2uiLayout.Trend.HOCH -> Icons.Rounded.TrendingUp; A2uiLayout.Trend.RUNTER -> Icons.Rounded.TrendingDown; A2uiLayout.Trend.GLEICH -> Icons.Rounded.TrendingFlat }
                Icon(icon, when (t) { A2uiLayout.Trend.HOCH -> "steigend"; A2uiLayout.Trend.RUNTER -> "fallend"; A2uiLayout.Trend.GLEICH -> "gleichbleibend" }, tint = farbe, modifier = Modifier.padding(start = 6.dp).size(26.dp))
            }
        }
        if (k.zusatz.isNotEmpty()) Text(k.zusatz, color = f.textLeise, fontSize = 13.sp, lineHeight = 17.sp)
    }
    }
}

private fun anteil(k: A2uiLayout.Fortschritt) = (k.wert / k.max).toFloat().coerceIn(0f, 1f)

@Composable
private fun FortschrittBalken(k: A2uiLayout.Fortschritt, f: Farben) {
    val farbe = tonFarbe(f, k.ton ?: A2uiLayout.Ton.INFO)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(k.bezeichnung, Modifier.weight(1f), color = f.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${(k.wert / k.max * 100).roundToIntSicher()} %", color = farbe, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(farbe.copy(alpha = 0.18f))) {
            Box(Modifier.fillMaxWidth(anteil(k)).height(12.dp).clip(RoundedCornerShape(6.dp)).background(Brush.horizontalGradient(listOf(farbe.copy(alpha = 0.75f), farbe))))
        }
        if (k.zusatz.isNotEmpty()) Text(k.zusatz, color = f.textLeise, fontSize = 12.5.sp)
    }
}

private fun Double.roundToIntSicher(): Int = if (isFinite()) kotlin.math.round(this).toInt() else 0

/** Ring mit Prozentzahl in der Mitte, Bezeichnung und Vergleich darunter. */
@Composable
private fun FortschrittRing(k: A2uiLayout.Fortschritt, f: Farben) {
    val farbe = tonFarbe(f, k.ton ?: A2uiLayout.Ton.INFO)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(104.dp).semantics { contentDescription = "${k.bezeichnung}: ${(k.wert / k.max * 100).roundToIntSicher()} Prozent" }) {
                val dicke = 11.dp.toPx()
                val innen = Size(size.width - dicke, size.height - dicke)
                val start = Offset(dicke / 2, dicke / 2)
                drawArc(farbe.copy(alpha = 0.18f), -90f, 360f, false, start, innen, style = Stroke(dicke))
                drawArc(farbe, -90f, 360f * anteil(k), false, start, innen, style = Stroke(dicke, cap = StrokeCap.Round))
            }
            Text("${(k.wert / k.max * 100).roundToIntSicher()} %", color = f.text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        }
        if (k.bezeichnung.isNotEmpty()) Text(k.bezeichnung, color = f.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (k.zusatz.isNotEmpty()) Text(k.zusatz, color = f.textLeise, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Kreis- oder Ringdiagramm mit Legende samt Anteilen in Prozent. */
@Composable
private fun KreisDiagramm(k: A2uiLayout.Diagramm, f: Farben) {
    val werte = k.reihen.first().werte
    val summe = werte.sum().takeIf { it > 0 } ?: 1.0
    val farben = reihenFarben(f)
    val ring = k.art == A2uiLayout.DiagrammArt.RING
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (k.titel.isNotEmpty()) Text(k.titel, color = f.text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(128.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(128.dp).semantics { contentDescription = k.titel.ifEmpty { "Kreisdiagramm" } }) {
                    var winkel = -90f
                    val dicke = 22.dp.toPx()
                    werte.forEachIndexed { i, w ->
                        val bogen = (w / summe * 360.0).toFloat()
                        if (ring) { if (bogen > 1.5f) drawArc(farben[i % farben.size], winkel, bogen - 1.5f, false, Offset(dicke / 2, dicke / 2), Size(size.width - dicke, size.height - dicke), style = Stroke(dicke)) }
                        else if (bogen > 0f) drawArc(farben[i % farben.size], winkel, bogen, true)
                        winkel += bogen
                    }
                }
                if (ring) Text(zahl(summe, k.einheit), color = f.text, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                k.beschriftungen.forEachIndexed { i, l ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(farben[i % farben.size]))
                        Text(l, Modifier.weight(1f).padding(start = 6.dp), color = f.text, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${(werte[i] / summe * 100).roundToIntSicher()} %", color = f.textLeise, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun TextBaustein(k: A2uiLayout.Text, f: Farben) {
    val (groesse, gewicht) = when (k.art) {
        A2uiLayout.TextArt.H1 -> 21.sp to FontWeight.Bold
        A2uiLayout.TextArt.H2 -> 19.sp to FontWeight.Bold
        A2uiLayout.TextArt.H3 -> 17.5.sp to FontWeight.SemiBold
        A2uiLayout.TextArt.H4 -> 16.5.sp to FontWeight.SemiBold
        A2uiLayout.TextArt.H5 -> 15.5.sp to FontWeight.SemiBold
        A2uiLayout.TextArt.CAPTION -> 13.5.sp to FontWeight.Normal
        A2uiLayout.TextArt.BODY -> 16.sp to FontWeight.Normal
    }
    val farbe = if (k.art == A2uiLayout.TextArt.CAPTION) f.textLeise else f.text
    Text(k.text, color = farbe, fontSize = groesse, fontWeight = gewicht, lineHeight = groesse * 1.4f)
}

/**
 * Bausteine nebeneinander, wenn jeder mindestens [MIN_SPALTE] breit sein kann (geöffnetes Fold, Tablet); sonst als wischbare
 * Reihe fester Breite (Außendisplay), damit Vergleichskarten lesbar bleiben statt zu schmalen Streifen zu werden.
 */
@Composable
internal fun Nebeneinander(anzahl: Int, kind: @Composable (Int) -> Unit) {
    if (anzahl == 1) { kind(0); return }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val passt = maxWidth >= MIN_SPALTE * anzahl + 10.dp * (anzahl - 1)
        if (passt) {
            // Ohne IntrinsicSize: Verschachtelte Reihen messen per BoxWithConstraints, das verträgt keine Intrinsic-Messung.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(anzahl) { Box(Modifier.weight(1f)) { kind(it) } }
            }
        } else {
            val breite = minOf(maxWidth * 0.86f, 340.dp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(anzahl) { Box(Modifier.width(breite)) { kind(it) } }
            }
        }
    }
}

private val MIN_SPALTE = 160.dp

@Composable
private fun BildBaustein(k: A2uiLayout.Bild, f: Farben) {
    val stand by produceState(BildLader.stand(k.url), k.url) { if (value == BildLader.Stand.Laedt) value = BildLader.laden(k.url) }
    // Kein Bild (Ladefehler, kein Bildtyp): Das Element verschwindet, die Beschreibung steht als kleine Zeile da.
    if (stand == BildLader.Stand.Fehler) {
        if (k.beschreibung.isNotEmpty()) Text(k.beschreibung, color = f.textSchwach, fontSize = 12.5.sp)
        return
    }
    val hoehe: Dp = when (k.art) {
        A2uiLayout.BildArt.ICON -> 32.dp
        A2uiLayout.BildArt.AVATAR -> 48.dp
        A2uiLayout.BildArt.KLEIN -> 120.dp
        A2uiLayout.BildArt.MITTEL -> 180.dp
        A2uiLayout.BildArt.GROSS -> 240.dp
        A2uiLayout.BildArt.KOPF -> 200.dp
    }
    val klein = k.art == A2uiLayout.BildArt.ICON || k.art == A2uiLayout.BildArt.AVATAR
    val form = if (k.art == A2uiLayout.BildArt.AVATAR) CircleShape else RoundedCornerShape(12.dp)
    val m = (if (klein) Modifier.size(hoehe) else Modifier.fillMaxWidth().height(hoehe)).clip(form)
        .semantics { contentDescription = k.beschreibung.ifEmpty { "Bild" } }
    when (val st = stand) {
        is BildLader.Stand.Fertig -> Image(st.bild, k.beschreibung.ifEmpty { null }, m, contentScale = ContentScale.Crop)
        else -> Box(m.background(f.flaeche))
    }
}

@Composable
private fun TabellenBaustein(k: A2uiLayout.Tabelle, f: Farben) {
    // Feste Breite je Spalte nach dem längsten Inhalt, damit Kopf und Zeilen untereinander stehen; breite Tabellen wischen seitlich.
    val breiten = remember(k) {
        k.spalten.indices.map { s -> ((listOf(k.spalten[s]) + k.zeilen.map { it[s] }).maxOf { it.length } * 8 + 24).coerceIn(72, 230).dp }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(f.flaeche).horizontalScroll(rememberScrollState())) {
        Row(Modifier.background(f.flaecheStark)) {
            k.spalten.forEachIndexed { s, t -> Text(t, Modifier.width(breiten[s]).padding(horizontal = 10.dp, vertical = 8.dp), color = f.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp) }
        }
        k.zeilen.forEachIndexed { z, zeile ->
            Row(Modifier.background(if (z % 2 == 1) f.text.copy(alpha = 0.035f) else Color.Transparent)) {
                zeile.forEachIndexed { s, t -> Text(t, Modifier.width(breiten[s]).padding(horizontal = 10.dp, vertical = 7.dp), color = f.text, fontSize = 14.sp, lineHeight = 19.sp) }
            }
        }
    }
}

/**
 * Reihen- und Segmentfarben: Designfarbe zuerst, danach feste, klar unterscheidbare Farben. Primär, Sekundär und Tertiär liegen
 * im Gold-Design zu nah beieinander (zwei braune Kreissegmente sahen gleich aus).
 */
private fun reihenFarben(f: Farben) = listOf(f.primaer, f.erfolg, Color(0xFF3B82F6), f.gefahr, Color(0xFF8B5CF6), Color(0xFFF59E0B), Color(0xFF14B8A6))

private val ZAHL = java.text.NumberFormat.getNumberInstance(java.util.Locale.GERMANY).apply { maximumFractionDigits = 2 }
private fun zahl(d: Double, einheit: String) = ZAHL.format(d) + if (einheit.isEmpty()) "" else " $einheit"

@Composable
private fun Legende(k: A2uiLayout.Diagramm, f: Farben) {
    if (k.reihen.size < 2) return
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        k.reihen.forEachIndexed { i, r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(reihenFarben(f).let { it[i % it.size] }))
                Text(r.name.ifEmpty { "Reihe ${i + 1}" }, Modifier.padding(start = 5.dp), color = f.textLeise, fontSize = 12.5.sp)
            }
        }
    }
}

/** Waagerechte Balken: auf schmalen Displays gut lesbar, Beschriftung und Wert stehen ausgeschrieben daneben. */
@Composable
private fun BalkenDiagramm(k: A2uiLayout.Diagramm, f: Farben) {
    val max = k.reihen.flatMap { it.werte }.maxOf { kotlin.math.abs(it) }.takeIf { it > 0 } ?: 1.0
    // Mit negativen Werten zweiseitig um eine Nulllinie, sonst von links; 0 bekommt keinen Balken.
    val zweiseitig = k.reihen.any { r -> r.werte.any { it < 0 } }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (k.titel.isNotEmpty()) Text(k.titel, color = f.text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
        Legende(k, f)
        k.beschriftungen.forEachIndexed { i, l ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(l, color = f.textLeise, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                k.reihen.forEachIndexed { r, reihe ->
                    val w = reihe.werte[i]
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val anteil = (kotlin.math.abs(w) / max).toFloat().coerceIn(0f, 1f)
                        val farbe = reihenFarben(f).let { it[r % it.size] }
                        @Composable fun Balken(m: Modifier) { if (anteil > 0f) Box(m.fillMaxWidth(anteil).height(12.dp).clip(RoundedCornerShape(6.dp)).background(farbe)) }
                        if (zweiseitig) Row(Modifier.weight(1f).height(12.dp)) {
                            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { if (w < 0) Balken(Modifier) }
                            Box(Modifier.width(1.dp).height(12.dp).background(f.textLeise.copy(alpha = 0.5f)))
                            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { if (w > 0) Balken(Modifier) }
                        } else Box(Modifier.weight(1f).height(12.dp)) { Balken(Modifier) }
                        Text(zahl(w, k.einheit), Modifier.padding(start = 8.dp).width(88.dp), color = f.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Verlauf über die Beschriftungen; kleinster und größter Wert stehen links, erste und letzte Beschriftung darunter. */
@Composable
private fun LinienDiagramm(k: A2uiLayout.Diagramm, f: Farben) {
    val alle = k.reihen.flatMap { it.werte }
    val echtMin = alle.min()
    val echtMax = alle.max()
    // Gleichbleibende Werte: Bereich nur intern weiten, beschriftet werden nur echte Werte.
    val rand = if (echtMax == echtMin) maxOf(kotlin.math.abs(echtMin) * 0.1, 1.0) else 0.0
    val min = echtMin - rand
    val max = echtMax + rand
    val farben = reihenFarben(f)
    val raster = f.textLeise.copy(alpha = 0.2f)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (k.titel.isNotEmpty()) Text(k.titel, color = f.text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
        Legende(k, f)
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.height(160.dp).padding(end = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(zahl(echtMax, k.einheit), color = f.textLeise, fontSize = 11.5.sp)
                if (echtMin != echtMax) Text(zahl(echtMin, k.einheit), color = f.textLeise, fontSize = 11.5.sp)
            }
            Canvas(Modifier.weight(1f).height(160.dp).semantics { contentDescription = k.titel.ifEmpty { "Liniendiagramm" } }) {
                val n = k.beschriftungen.size
                fun x(i: Int) = if (n == 1) size.width / 2 else size.width * i / (n - 1)
                fun y(v: Double) = (size.height - (v - min) / (max - min) * size.height).toFloat()
                for (s in 0..3) { val yy = size.height * s / 3; drawLine(raster, Offset(0f, yy), Offset(size.width, yy), strokeWidth = 1f) }
                k.reihen.forEachIndexed { r, reihe ->
                    val pfad = Path()
                    reihe.werte.forEachIndexed { i, v -> if (i == 0) pfad.moveTo(x(i), y(v)) else pfad.lineTo(x(i), y(v)) }
                    drawPath(pfad, farben[r % farben.size], style = Stroke(width = 3.dp.toPx()))
                    reihe.werte.forEachIndexed { i, v -> drawCircle(farben[r % farben.size], 3.5.dp.toPx(), Offset(x(i), y(v))) }
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(k.beschriftungen.first(), Modifier.weight(1f), color = f.textLeise, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (k.beschriftungen.size > 1) Text(k.beschriftungen.last(), color = f.textLeise, fontSize = 12.sp, maxLines = 1)
        }
    }
}

@Composable
private fun QuellenBaustein(k: A2uiLayout.Quelle, f: Farben) {
    val uri = LocalUriHandler.current
    val host = remember(k.url) { runCatching { java.net.URI(k.url).host.removePrefix("www.") }.getOrDefault("") }
    // Öffnet nur auf Franks Tipp die Seite im Browser; https ist schon beim Prüfen sichergestellt.
    Row(Modifier.clip(RoundedCornerShape(10.dp)).tippbar { runCatching { uri.openUri(k.url) } }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Link, null, tint = f.primaer, modifier = Modifier.size(16.dp))
        Text(
            if (host.isNotEmpty() && host != k.titel) "${k.titel} · $host" else k.titel,
            Modifier.padding(start = 6.dp), color = f.primaer, fontSize = 13.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}
