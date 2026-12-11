package de.frank.jarvis.darstellung

import androidx.compose.animation.animateContentSize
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
import androidx.compose.ui.graphics.ImageBitmap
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
 */
@Composable
fun DynamischeAntwort(wurzel: Knoten, text: String, modifier: Modifier = Modifier) {
    val f = LocalFarben.current
    var textOffen by rememberSaveable(text) { mutableStateOf(false) }
    Column(modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Baustein(wurzel, f)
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

private fun Modifier.tippbar(aktion: () -> Unit): Modifier = this.clickable(onClick = aktion)

@Composable
private fun Baustein(k: Knoten, f: Farben) {
    when (k) {
        is A2uiLayout.Text -> TextBaustein(k, f)
        is A2uiLayout.Spalte -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { k.kinder.forEach { Baustein(it, f) } }
        is A2uiLayout.Liste -> if (k.waagerecht) Nebeneinander(k.kinder, f) else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { k.kinder.forEach { Baustein(it, f) } }
        is A2uiLayout.Zeile -> Nebeneinander(k.kinder, f)
        is A2uiLayout.Karte -> Box(Modifier.fillMaxWidth().glas(f, 16.dp, erhoeht = 0.35f).padding(14.dp)) { Baustein(k.kind, f) }
        A2uiLayout.Trenner -> Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).height(1.dp).background(f.textLeise.copy(alpha = 0.25f)))
        is A2uiLayout.Bild -> BildBaustein(k, f)
        is A2uiLayout.Tabelle -> TabellenBaustein(k, f)
        is A2uiLayout.Diagramm -> if (k.linie) LinienDiagramm(k, f) else BalkenDiagramm(k, f)
        is A2uiLayout.Kennzahl -> Column {
            Text(k.wert, color = f.primaer, fontSize = 24.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp)
            if (k.bezeichnung.isNotEmpty()) Text(k.bezeichnung, color = f.text, fontSize = 14.sp, lineHeight = 19.sp)
            if (k.zusatz.isNotEmpty()) Text(k.zusatz, color = f.textLeise, fontSize = 13.sp, lineHeight = 17.sp)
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
            val farbe = when (k.ton) { A2uiLayout.Ton.POSITIV -> f.erfolg; A2uiLayout.Ton.WARNUNG -> f.gefahr; A2uiLayout.Ton.INFO -> f.primaer }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(12.dp)).background(farbe.copy(alpha = 0.10f))) {
                Box(Modifier.width(4.dp).fillMaxHeight().background(farbe))
                Text(k.text, Modifier.padding(horizontal = 12.dp, vertical = 10.dp), color = f.text, fontSize = 15.sp, lineHeight = 21.sp)
            }
        }
        is A2uiLayout.Quelle -> QuellenBaustein(k, f)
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
private fun Nebeneinander(kinder: List<Knoten>, f: Farben) {
    if (kinder.size == 1) { Baustein(kinder.first(), f); return }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val passt = maxWidth >= MIN_SPALTE * kinder.size + 10.dp * (kinder.size - 1)
        if (passt) {
            // Ohne IntrinsicSize: Verschachtelte Reihen messen per BoxWithConstraints, das verträgt keine Intrinsic-Messung.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                kinder.forEach { Box(Modifier.weight(1f)) { Baustein(it, f) } }
            }
        } else {
            val breite = minOf(maxWidth * 0.86f, 340.dp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                kinder.forEach { Box(Modifier.width(breite)) { Baustein(it, f) } }
            }
        }
    }
}

private val MIN_SPALTE = 230.dp

@Composable
private fun BildBaustein(k: A2uiLayout.Bild, f: Farben) {
    val bild by produceState<ImageBitmap?>(BildLader.ausSpeicher(k.url), k.url) { if (value == null) value = BildLader.laden(k.url) }
    // Kein Bild (Ladefehler, kein Bildtyp): Das Element verschwindet, die Beschreibung steht als kleine Zeile da.
    if (bild == null && BildLader.scheitert(k.url)) {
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
    val b = bild
    if (b == null) Box(m.background(f.flaeche)) else Image(b, k.beschreibung.ifEmpty { null }, m, contentScale = ContentScale.Crop)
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

private fun reihenFarben(f: Farben) = listOf(f.primaer, f.erfolg, f.tertiaer, f.gefahr, f.sekundaer)

private val ZAHL = java.text.NumberFormat.getNumberInstance(java.util.Locale.GERMANY).apply { maximumFractionDigits = 2 }
private fun zahl(d: Double, einheit: String) = ZAHL.format(d) + if (einheit.isEmpty()) "" else " $einheit"

@Composable
private fun Legende(k: A2uiLayout.Diagramm, f: Farben) {
    if (k.reihen.size < 2) return
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        k.reihen.forEachIndexed { i, r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(reihenFarben(f)[i % 5]))
                Text(r.name.ifEmpty { "Reihe ${i + 1}" }, Modifier.padding(start = 5.dp), color = f.textLeise, fontSize = 12.5.sp)
            }
        }
    }
}

/** Waagerechte Balken: auf schmalen Displays gut lesbar, Beschriftung und Wert stehen ausgeschrieben daneben. */
@Composable
private fun BalkenDiagramm(k: A2uiLayout.Diagramm, f: Farben) {
    val max = k.reihen.flatMap { it.werte }.maxOf { kotlin.math.abs(it) }.takeIf { it > 0 } ?: 1.0
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (k.titel.isNotEmpty()) Text(k.titel, color = f.text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
        Legende(k, f)
        k.beschriftungen.forEachIndexed { i, l ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(l, color = f.textLeise, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                k.reihen.forEachIndexed { r, reihe ->
                    val w = reihe.werte[i]
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).height(12.dp)) {
                            Box(Modifier.fillMaxWidth((kotlin.math.abs(w) / max).toFloat().coerceIn(0.01f, 1f)).height(12.dp).clip(RoundedCornerShape(6.dp)).background(reihenFarben(f)[r % 5]))
                        }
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
    val min = alle.min()
    val max = alle.max().let { if (it == min) min + 1 else it }
    val farben = reihenFarben(f)
    val raster = f.textLeise.copy(alpha = 0.2f)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (k.titel.isNotEmpty()) Text(k.titel, color = f.text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
        Legende(k, f)
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.height(160.dp).padding(end = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(zahl(max, k.einheit), color = f.textLeise, fontSize = 11.5.sp)
                Text(zahl(min, k.einheit), color = f.textLeise, fontSize = 11.5.sp)
            }
            Canvas(Modifier.weight(1f).height(160.dp).semantics { contentDescription = k.titel.ifEmpty { "Liniendiagramm" } }) {
                val n = k.beschriftungen.size
                fun x(i: Int) = if (n == 1) size.width / 2 else size.width * i / (n - 1)
                fun y(v: Double) = (size.height - (v - min) / (max - min) * size.height).toFloat()
                for (s in 0..3) { val yy = size.height * s / 3; drawLine(raster, Offset(0f, yy), Offset(size.width, yy), strokeWidth = 1f) }
                k.reihen.forEachIndexed { r, reihe ->
                    val pfad = Path()
                    reihe.werte.forEachIndexed { i, v -> if (i == 0) pfad.moveTo(x(i), y(v)) else pfad.lineTo(x(i), y(v)) }
                    drawPath(pfad, farben[r % 5], style = Stroke(width = 3.dp.toPx()))
                    reihe.werte.forEachIndexed { i, v -> drawCircle(farben[r % 5], 3.5.dp.toPx(), Offset(x(i), y(v))) }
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
