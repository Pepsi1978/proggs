package de.frank.jarvis.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.frank.jarvis.cad.*
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.antippen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val GEMESSEN = Color(0xFF2E9E5B)
private val GESCHAETZT = Color(0xFFE08A1E)
private val OFFEN = Color(0xFFD64545)
private val SCHNITT = Color(0xFFD64545)
private val SCHRIFT = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD; color = android.graphics.Color.WHITE }
private val FUELLUNG = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
private val DRAHT = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE }

/**
 * Das 3D-Modell mit Zeichenbrett, Maßanzeige (Schalter), Auswahl per Antippen und Vollbild. Der Zustand liegt in [blick]:
 * inline und im Vollbild zeigt dieselbe Ansicht denselben Blick, dieselben Maße und dieselbe Auswahl.
 * [entwurf] liefert die Beschriftung der Maße; Passproben gibt es nur für den Arbeitsstand bzw. die gewählte Version.
 */
@Composable
fun CadModell3D(entwurf: Entwurf, geo: Geometrie, blick: Blick, modifier: Modifier, entwurfOrdner: File) {
    val f = LocalFarben.current
    val netz by produceState<Netz?>(null, geo) { value = withContext(Dispatchers.Default) { netz(geo) } }
    val merkmale = remember(geo) { merkmale(geo) }
    val linien = remember(geo) { masslinien3D(geo) }
    // Auswahl, die nach einer Maßänderung nicht mehr existiert, fällt weg.
    LaunchedEffect(merkmale) { val ids = merkmale.map { it.id }.toSet(); if (!ids.containsAll(blick.auswahl)) blick.auswahl = blick.auswahl.filter { it in ids }.toSet() }
    var probe by remember { mutableStateOf<PassprobeErgebnis?>(null) }
    var kalibrieren by remember { mutableStateOf(false) }
    val density = LocalDensity.current.density
    val ctx = LocalContext.current
    val draht by produceState<FloatArray?>(null, geo, netz) { value = netz?.let { n -> withContext(Dispatchers.Default) { drahtlinien(geo, n) } } }
    var ausschnitt by remember { mutableStateOf(false) }
    // Kalibrierung außerhalb des Zeichnens laden (auch nach Auf-/Zuklappen mit anderer Pixeldichte).
    val dpi = androidx.compose.ui.platform.LocalConfiguration.current.densityDpi
    LaunchedEffect(dpi) { CadKalibrierung.pxProMm(ctx) }

    Box(modifier.clip(RoundedCornerShape(14.dp))) {
        Modell3DFlaeche(netz, blick, f.dunkel, Modifier.fillMaxSize(), tippen = { abb, x, y ->
            val n = netz ?: return@Modell3DFlaeche
            val id = treffer(n, merkmale, abb, x.toDouble(), y.toDouble(), 28.0 * density)
            if (id >= 0) blick.umschalten(id)
        }) { abb ->
            if (blick.draht) draht?.let { drahtZeichnen(abb, it, f.dunkel) }
            // Erst alle Linien, dann alle Beschriftungen: Endpunkte überdecken nie einen Wert.
            if (blick.masseAn) { linien.forEach { l -> masslinie(abb, l, massText(entwurf, l), false) }; linien.forEach { l -> masslinie(abb, l, massText(entwurf, l), true) } }
            if (blick.einsZuEins) netz?.let { n -> val passt = Raum3D.passtGanz(abb, n.grenzen()); if (ausschnitt == passt) ausschnitt = !passt }
        }
        // Schalter oben links (je einzeln an/aus), Vollbild oben rechts, Ansicht zurücksetzen unten rechts
        Column(Modifier.align(Alignment.TopStart).padding(8.dp).padding(end = 52.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KleinerKnopf("Maße", Icons.Rounded.Straighten, blick.masseAn) { blick.masseAn = !blick.masseAn }
                KleinerKnopf("1:1", Icons.Rounded.AspectRatio, blick.einsZuEins) { blick.einsZuEins = !blick.einsZuEins }
                KleinerKnopf("Draht", Icons.Rounded.ViewInAr, blick.draht) { blick.draht = !blick.draht }
            }
            if (blick.einsZuEins) {
                Row(Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xCC2A2D34)).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text((if (CadKalibrierung.kalibriert) "Maßstab 1:1 (kalibriert)" else "≈ 1:1, ungefähr (nicht kalibriert)") + if (ausschnitt) " · Ausschnitt" else "",
                        color = Color.White, fontSize = 12.sp)
                    Text("Kalibrieren", color = Color(0xFF8ADFFF), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 8.dp).antippen { kalibrieren = true })
                }
            }
        }
        RundKnopf(if (blick.vollbild) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, if (blick.vollbild) "Vollbild verlassen" else "Vollbild",
            Modifier.align(Alignment.TopEnd).padding(8.dp)) { blick.vollbild = !blick.vollbild }
        RundKnopf(Icons.Rounded.CenterFocusStrong, "Ansicht zurücksetzen", Modifier.align(Alignment.BottomEnd).padding(8.dp)) { blick.zuruecksetzen() }
        if (blick.auswahl.isNotEmpty()) {
            Column(Modifier.align(Alignment.BottomStart).padding(8.dp).padding(end = 56.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xE61B1D22)).padding(10.dp)) {
                Text(merkmale.filter { it.id in blick.auswahl }.joinToString(", ") { it.titel }, color = Color.White, fontSize = 13.sp)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KleinerKnopf("Passprobe …", null, true) { probe = passprobe(entwurf, blick.auswahl) }
                    KleinerKnopf("Auswahl aufheben", null, false) { blick.auswahl = emptySet() }
                }
            }
        }
    }
    probe?.let { erg -> PassprobeDialog(erg, netz, entwurfOrdner) { probe = null } }
    if (kalibrieren) KalibrierDialog { kalibrieren = false }
}

/**
 * Das vom CAD Skill im CLI zurückgeschickte Modell ([datei]: 3MF oder STL) mit den beschrifteten Maßlinien A, B, C …
 * Ist ein Maß gewählt ([auswahl]), steht nur dieses am Modell, bis Frank es abwählt (waehlen mit null).
 * Derselbe [blick] inline und im Vollbild; die Werte der Beschriftung kommen aus [entwurf].
 */
@Composable
fun DruckModell3D(entwurf: Entwurf, modell: DruckModell, datei: File?, blick: Blick, modifier: Modifier, auswahl: String? = null, waehlen: (String?) -> Unit = {}) {
    val f = LocalFarben.current
    val geladen by produceState<Result<Netz>?>(null, datei?.path) {
        value = withContext(Dispatchers.Default) { runCatching { NetzLeser.lesen(datei ?: throw IllegalStateException("Die Modelldatei liegt nicht mehr auf dem Handy.")) } }
    }
    val netz = geladen?.getOrNull()
    val alleLinien = remember(modell) { masslinien3D(modell) }
    val gewaehlt = alleLinien.firstOrNull { it.buchstabe == auswahl }
    val linien = if (gewaehlt != null) listOf(gewaehlt) else alleLinien
    val hilfen = remember(modell, gewaehlt) { modell.linien.filter { l -> (gewaehlt == null || l.buchstabe == gewaehlt.buchstabe) && l.versatz.size == 3 && l.versatz.any { it != 0.0 } } }
    var groesse by remember { mutableStateOf(IntSize(0, 0)) }
    // Die gewählte Maßlinie und ihre Messstellen am Teil.
    val stellen = gewaehlt?.let { g -> listOf(g.a, g.b) + modell.linien.filter { it.buchstabe == g.buchstabe }.flatMap { listOf(it.von.toDoubleArray(), it.bis.toDoubleArray()) } }.orEmpty()
    fun heranholen(n: Netz) = blick.heranholen(stellen, n.grenzen(), if (groesse.height > 0) groesse.width.toDouble() / groesse.height else 1.0)
    // Per Sprache gewünschtes Heranholen, sobald Modell, Ansicht und genau dieses Maß da sind.
    val wunsch = CadAnsicht.heranholen
    LaunchedEffect(netz, gewaehlt?.buchstabe, wunsch, CadAnsicht.ansicht, groesse) {
        if (wunsch == null || netz == null || groesse.height == 0 || CadAnsicht.ansicht != null || wunsch != (entwurf.id to gewaehlt?.buchstabe)) return@LaunchedEffect
        heranholen(netz); CadAnsicht.heranholen = null
    }
    var kalibrieren by remember { mutableStateOf(false) }
    var ausschnitt by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val dpi = androidx.compose.ui.platform.LocalConfiguration.current.densityDpi
    LaunchedEffect(dpi) { CadKalibrierung.pxProMm(ctx) }
    // Liegt ein neu gewähltes Maß außerhalb des Bilds (nach dem Heranholen eines anderen), kommt es ins Bild: Sonst stünde gar kein Maß am Modell.
    LaunchedEffect(netz != null, gewaehlt?.buchstabe) {
        val g = gewaehlt ?: return@LaunchedEffect
        if (netz == null || groesse.height == 0) return@LaunchedEffect
        val abb = blick.abbildung(netz.grenzen(), groesse.width.toDouble(), groesse.height.toDouble(), CadKalibrierung.pxProMm(ctx))
        if (listOf(g.a, g.b).any { p -> abb.bild(p[0], p[1], p[2]).let { it == null || it[0] < 0 || it[1] < 0 || it[0] > abb.breite || it[1] > abb.hoehe } }) heranholen(netz)
    }

    Box(modifier.clip(RoundedCornerShape(14.dp)).onSizeChanged { groesse = it }) {
        // Bei vielen Maßen (Figuren, große Teile) stehen am Modell nur die Buchstaben; der Wert steht beim gewählten Maß.
        val viele = linien.size > 12
        val dichte = LocalDensity.current.density
        // Wo die Schilder gerade stehen (Buchstabe → x, y, Breite, Höhe): Ein Tipp trifft genau das Schild, das Frank sieht.
        val schilder = remember { HashMap<String, FloatArray>() }
        Modell3DFlaeche(netz, blick, f.dunkel, Modifier.fillMaxSize(), tippen = { _, x, y ->
            // Abstand zum Rand des Schilds (0 = darauf getippt): Nach der Mitte gewänne neben einem breiten Schild das Nachbarmaß.
            if (blick.masseAn) schilder.map { (b, r) -> b to kotlin.math.hypot(maxOf(r[0] - x, 0f, x - r[0] - r[2]), maxOf(r[1] - y, 0f, y - r[1] - r[3])) }.minByOrNull { it.second }?.takeIf { it.second < 24 * dichte }?.let { waehlen(it.first) }
        }) { abb ->
            if (blick.masseAn) {
                // Das gewählte Maß kräftig unterlegt, damit es zwischen vielen Linien sofort auffällt.
                linien.firstOrNull { it.buchstabe == auswahl }?.let { l ->
                    val a = abb.bild(l.a[0], l.a[1], l.a[2]); val b = abb.bild(l.b[0], l.b[1], l.b[2])
                    if (a != null && b != null) drawLine(Color(0xFFC026D3), Offset(a[0].toFloat(), a[1].toFloat()), Offset(b[0].toFloat(), b[1].toFloat()), strokeWidth = 6.dp.toPx())
                }
                // Hilfslinien vom Körper zur weggeschobenen Maßlinie, dann alle Linien, zuletzt die Beschriftungen.
                hilfen.forEach { l ->
                    listOf(l.von, l.bis).forEach { p ->
                        val a = abb.bild(p[0], p[1], p[2]); val b = abb.bild(p[0] + l.versatz[0], p[1] + l.versatz[1], p[2] + l.versatz[2])
                        if (a != null && b != null) drawLine(Color(0x99FFFFFF), Offset(a[0].toFloat(), a[1].toFloat()), Offset(b[0].toFloat(), b[1].toFloat()), strokeWidth = (if (gewaehlt != null) 2.dp else 1.dp).toPx(),
                            pathEffect = if (gewaehlt != null) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null)
                    }
                }
                // Beim gewählten Maß ein Punkt genau dort, wo am Teil gemessen wird.
                if (gewaehlt != null) modell.linien.firstOrNull { it.buchstabe == gewaehlt.buchstabe }?.let { l ->
                    listOf(l.von, l.bis).forEach { p -> abb.bild(p[0], p[1], p[2])?.let { drawCircle(Color(0xFFC026D3), 5.dp.toPx(), Offset(it[0].toFloat(), it[1].toFloat())) } }
                }
                fun schrift(l: Masslinie3D) = massText(entwurf, l).let { t -> if (viele && l.buchstabe != auswahl) MassText(l.buchstabe, t.status) else t }
                // Von der Stirnseite gesehen ist eine Maßlinie nur ein Punkt: Dort sagt sie nichts und verdeckt nur (außer sie ist gewählt).
                val zeigen = linien.filter { l ->
                    val a = abb.bild(l.a[0], l.a[1], l.a[2]); val b = abb.bild(l.b[0], l.b[1], l.b[2])
                    a != null && b != null && (l.buchstabe == auswahl || kotlin.math.hypot(b[0] - a[0], b[1] - a[1]) > 4 * dichte)
                }
                zeigen.forEach { l -> masslinie(abb, l, schrift(l), false) }
                // Das gewählte Maß bekommt zuerst seinen Platz, die übrigen weichen aus.
                schilder.clear()
                zeigen.sortedByDescending { it.buchstabe == auswahl }.forEach { l -> massschild(abb, l, schrift(l), schilder, frei = if (l === gewaehlt) modell.linien.firstOrNull { it.buchstabe == l.buchstabe } else null) }
            }
            if (blick.einsZuEins) netz?.let { n -> val passt = Raum3D.passtGanz(abb, n.grenzen()); if (ausschnitt == passt) ausschnitt = !passt }
        }
        val stand = geladen
        when {
            stand == null -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), strokeWidth = 2.dp)
            stand.isFailure -> Text("Das Modell lässt sich nicht anzeigen: " + (stand.exceptionOrNull()?.message ?: "unbekannter Fehler"), color = Color.White, fontSize = 14.sp,
                modifier = Modifier.align(Alignment.Center).padding(24.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xE6B3261E)).padding(12.dp))
        }
        Column(Modifier.align(Alignment.TopStart).padding(8.dp).padding(end = 52.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KleinerKnopf("Maße", Icons.Rounded.Straighten, blick.masseAn) { blick.masseAn = !blick.masseAn }
                KleinerKnopf("1:1", Icons.Rounded.AspectRatio, blick.einsZuEins) { blick.einsZuEins = !blick.einsZuEins }
            }
            if (gewaehlt != null) {
                Text(gewaehlt.buchstabe + " · " + (entwurf.mass(gewaehlt.buchstabe)?.name ?: "Maß"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xFFC026D3)).padding(horizontal = 10.dp, vertical = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    KleinerKnopf("Heranholen", null, false) { netz?.let { heranholen(it) } }
                    KleinerKnopf("Alle Maße zeigen", null, false) { waehlen(null); blick.ganzesTeil() }
                }
            }
            if (blick.einsZuEins) {
                Row(Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xCC2A2D34)).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text((if (CadKalibrierung.kalibriert) "Maßstab 1:1 (kalibriert)" else "≈ 1:1, ungefähr (nicht kalibriert)") + if (ausschnitt) " · Ausschnitt" else "",
                        color = Color.White, fontSize = 12.sp)
                    Text("Kalibrieren", color = Color(0xFF8ADFFF), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 8.dp).antippen { kalibrieren = true })
                }
            }
        }
        RundKnopf(if (blick.vollbild) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, if (blick.vollbild) "Vollbild verlassen" else "Vollbild",
            Modifier.align(Alignment.TopEnd).padding(8.dp)) { blick.vollbild = !blick.vollbild }
        // Feste Ansichten: ein Tipp dreht das Teil gerade; „Schräg“ ist die Ausgangslage samt Abstand.
        Row(Modifier.align(Alignment.BottomStart).padding(8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Raum3D.ANSICHTEN.forEach { (name, w) ->
                KleinerKnopf(name, null, Raum3D.winkel(blick.gier) == Raum3D.winkel(w.first) && Raum3D.winkel(blick.nick) == Raum3D.winkel(w.second)) {
                    blick.ansicht(name)
                }
            }
        }
    }
    if (kalibrieren) KalibrierDialog { kalibrieren = false }
}

/** Vollbild des Modells vom CAD Skill: derselbe [blick]. */
@Composable
fun DruckModell3DVollbild(entwurf: Entwurf, modell: DruckModell, datei: File?, blick: Blick, auswahl: String? = null, waehlen: (String?) -> Unit = {}) {
    Dialog(onDismissRequest = { blick.vollbild = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        DruckModell3D(entwurf, modell, datei, blick, Modifier.fillMaxSize(), auswahl, waehlen)
    }
}

/** Drahtmodell: alle Linien vorn wie hinten, in einem Zug gezeichnet (flüssig auch bei vielen Linien). */
private fun DrawScope.drahtZeichnen(abb: Abbildung, l: FloatArray, dunkel: Boolean) {
    val pkt = FloatArray(l.size / 6 * 4)
    var n = 0
    var i = 0
    while (i + 5 < l.size) {
        val a = abb.bild(l[i].toDouble(), l[i + 1].toDouble(), l[i + 2].toDouble())
        val b = abb.bild(l[i + 3].toDouble(), l[i + 4].toDouble(), l[i + 5].toDouble())
        if (a != null && b != null) { pkt[n++] = a[0].toFloat(); pkt[n++] = a[1].toFloat(); pkt[n++] = b[0].toFloat(); pkt[n++] = b[1].toFloat() }
        i += 6
    }
    drawIntoCanvas { c ->
        val p = DRAHT.apply { color = if (dunkel) 0xFF8ADFFF.toInt() else 0xFF1E5FB8.toInt(); strokeWidth = 1.2.dp.toPx() }
        c.nativeCanvas.drawLines(pkt, 0, n, p)
    }
}

/** Kalibrierung des Bildschirmmaßes: Eine Bankkarte (85,6 mm) oder ein Lineal anlegen und die Linie gleich lang stellen. */
@Composable
private fun KalibrierDialog(schliessen: () -> Unit) {
    val ctx = LocalContext.current
    val f = LocalFarben.current
    val basis = remember { CadKalibrierung.pxProMm(ctx) / CadKalibrierung.faktor }
    var faktor by remember { mutableStateOf(CadKalibrierung.faktor) }
    val dichte = LocalDensity.current.density
    Dialog(onDismissRequest = schliessen, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxWidth(0.96f).clip(RoundedCornerShape(18.dp)).background(f.hgUnten).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Bildschirmmaß kalibrieren", color = f.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Passt die Kartenbreite nicht (Außendisplay des Fold), dient die Kartenhöhe als Referenz.
            val platz = constraints.maxWidth * 0.95
            val bezug = if (85.6 * basis * 1.25 <= platz) 85.6 else 53.98
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (bezug > 60) "Lege eine Bankkarte (85,6 mm breit) oder ein Lineal an die Linie und ziehe den Regler, bis die Linie genau 85,6 mm lang ist."
                else "Lege eine Bankkarte hochkant (53,98 mm hoch) oder ein Lineal an die Linie und ziehe den Regler, bis die Linie genau 53,98 mm lang ist.", color = f.textLeise, fontSize = 14.sp)
            val laengePx = (bezug * basis * faktor).toFloat()
            Box(Modifier.fillMaxWidth().height(56.dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    val y = size.height / 2
                    drawLine(Color(0xFFE08A1E), Offset(0f, y), Offset(laengePx, y), strokeWidth = 3 * dichte)
                    drawLine(Color(0xFFE08A1E), Offset(0f, y - 14 * dichte), Offset(0f, y + 14 * dichte), strokeWidth = 2 * dichte)
                    drawLine(Color(0xFFE08A1E), Offset(laengePx, y - 14 * dichte), Offset(laengePx, y + 14 * dichte), strokeWidth = 2 * dichte)
                }
            }
            Slider(value = faktor.toFloat(), onValueChange = { faktor = it.toDouble() }, valueRange = 0.8f..1.25f)
            Text("Korrektur: ${mm((faktor - 1) * 100)} %", color = f.textSchwach, fontSize = 12.sp)
            }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Knopf("Zurücksetzen", Modifier.weight(1f), haupt = false) { CadKalibrierung.zuruecksetzen(ctx); schliessen() }
                Knopf("Abbrechen", Modifier.weight(1f), haupt = false) { schliessen() }
                Knopf("Übernehmen", Modifier.weight(1f)) { CadKalibrierung.speichern(ctx, faktor); schliessen() }
            }
        }
    }
}

/** Die reine GL-Fläche mit Überlagerung; [ueber] zeichnet in Bildpunkten mit der Abbildung des aktuellen Blicks. */
@Composable
private fun Modell3DFlaeche(netz: Netz?, blick: Blick, dunkel: Boolean, modifier: Modifier, tippen: (Abbildung, Float, Float) -> Unit, ueber: DrawScope.(Abbildung) -> Unit) {
    var groesse by remember { mutableStateOf(IntSize(1, 1)) }
    var ansicht by remember { mutableStateOf<Vorschau3D?>(null) }
    val aktuellesTippen by rememberUpdatedState(tippen)
    val aktuellesNetz by rememberUpdatedState(netz)
    LaunchedEffect(ansicht, netz, blick.auswahl) { ansicht?.setzeNetz(netz, blick.auswahl) }
    Box(modifier.onSizeChanged { groesse = it }) {
        AndroidView(factory = { c ->
            Vorschau3D(c, dunkel, blick) { x, y ->
                val n = aktuellesNetz ?: return@Vorschau3D
                aktuellesTippen(blick.abbildung(n.grenzen(), groesse.width.toDouble(), groesse.height.toDouble(), CadKalibrierung.pxProMm(c)), x, y)
            }.also { ansicht = it }
        }, modifier = Modifier.fillMaxSize(), update = { v ->
            // Liest den Blick: jede Änderung (Ziehen, Zoom, Knöpfe) zeichnet genau einmal neu.
            blick.gier; blick.nick; blick.abstand; blick.lupe; blick.fokus; blick.einsZuEins; blick.draht; CadKalibrierung.faktor
            v.requestRender()
        })
        val n = netz
        if (n != null) {
            val grenzen = remember(n) { n.grenzen() }
            val ctx = LocalContext.current
            Canvas(Modifier.fillMaxSize()) {
                ueber(blick.abbildung(grenzen, size.width.toDouble(), size.height.toDouble(), CadKalibrierung.pxProMm(ctx)))
            }
        }
    }
}

private fun DrawScope.masslinie(abb: Abbildung, l: Masslinie3D, t: MassText, beschriften: Boolean) {
    val a = abb.bild(l.a[0], l.a[1], l.a[2]) ?: return
    val b = abb.bild(l.b[0], l.b[1], l.b[2]) ?: return
    val farbe = when (t.status) { MassStatus.GEMESSEN -> GEMESSEN; MassStatus.GESCHAETZT -> GESCHAETZT; MassStatus.FEHLT -> OFFEN }
    val pa = Offset(a[0].toFloat(), a[1].toFloat()); val pb = Offset(b[0].toFloat(), b[1].toFloat())
    if (!beschriften) {
        drawLine(farbe, pa, pb, strokeWidth = 2.dp.toPx())
        drawCircle(farbe, 3.dp.toPx(), pa); drawCircle(farbe, 3.dp.toPx(), pb)
        return
    }
    drawIntoCanvas { c ->
        // Wiederverwendete Pinsel: kein Anlegen je Bild beim Drehen.
        val p = SCHRIFT.apply { textSize = 13.sp.toPx() }
        val w = p.measureText(t.text)
        val h = 20.dp.toPx(); val pad = 6.dp.toPx()
        // Kurze Linien und Durchmesser (Beschriftung läge über der Bohrung): Wert seitlich neben die Linie, nach oben.
        val dx = pb.x - pa.x; val dy = pb.y - pa.y
        val laenge = kotlin.math.hypot(dx, dy)
        var nx = 0f; var ny = -1f
        if (laenge > 1f) { nx = -dy / laenge; ny = dx / laenge; if (ny > 0) { nx = -nx; ny = -ny } }
        val versatz = if (l.durchmesser || laenge < w + 2 * pad + 12.dp.toPx()) h * 0.5f + 6.dp.toPx() + kotlin.math.abs(nx) * (w / 2 + pad) else 0f
        val mitte = Offset((pa.x + pb.x) / 2 + nx * versatz, (pa.y + pb.y) / 2 + ny * versatz)
        val hint = FUELLUNG.apply { color = farbe.toArgb() }
        c.nativeCanvas.drawRoundRect(mitte.x - w / 2 - pad, mitte.y - h / 2, mitte.x + w / 2 + pad, mitte.y + h / 2, h / 2, h / 2, hint)
        c.nativeCanvas.drawText(t.text, mitte.x - w / 2, mitte.y + p.textSize * 0.35f, p)
    }
}

/** Beschriftung einer Maßlinie an einem freien Platz; [schilder] sammelt die belegten Rechtecke; die Linien von [frei] verdeckt es nicht. */
private fun DrawScope.massschild(abb: Abbildung, l: Masslinie3D, t: MassText, schilder: HashMap<String, FloatArray>, frei: ModellLinie? = null) {
    val a = abb.bild(l.a[0], l.a[1], l.a[2]) ?: return
    val b = abb.bild(l.b[0], l.b[1], l.b[2]) ?: return
    val farbe = when (t.status) { MassStatus.GEMESSEN -> GEMESSEN; MassStatus.GESCHAETZT -> GESCHAETZT; MassStatus.FEHLT -> OFFEN }
    drawIntoCanvas { c ->
        val p = SCHRIFT.apply { textSize = 13.sp.toPx() }
        val h = 20.dp.toPx(); val pad = 6.dp.toPx()
        // Kleine Kästchen entlang der Maßlinie und ihrer Hilfslinien.
        val eigene = if (frei == null) emptyList() else buildList {
            fun strecke(p: DoubleArray, q: DoubleArray) {
                val n = kotlin.math.ceil(kotlin.math.hypot(q[0] - p[0], q[1] - p[1]) / pad).toInt().coerceIn(1, 60)
                for (i in 0..n) add(floatArrayOf((p[0] + (q[0] - p[0]) * i / n).toFloat() - pad / 2, (p[1] + (q[1] - p[1]) * i / n).toFloat() - pad / 2, pad, pad))
            }
            strecke(a, b)
            abb.bild(frei.von[0], frei.von[1], frei.von[2])?.let { strecke(it, a) }
            abb.bild(frei.bis[0], frei.bis[1], frei.bis[2])?.let { strecke(it, b) }
        }
        val r = Raum3D.schildPlatz(a[0].toFloat(), a[1].toFloat(), b[0].toFloat(), b[1].toFloat(), p.measureText(t.text) + 2 * pad, h, schilder.values.toList() + eigene, size.width, size.height, daneben = l.durchmesser)
        schilder[l.buchstabe] = r
        c.nativeCanvas.drawRoundRect(r[0], r[1], r[0] + r[2], r[1] + r[3], h / 2, h / 2, FUELLUNG.apply { color = farbe.toArgb() })
        c.nativeCanvas.drawText(t.text, r[0] + pad, r[1] + h / 2 + p.textSize * 0.35f, p)
    }
}

private fun DrawScope.grenzlinien(abb: Abbildung, linien: List<DoubleArray>) {
    val strich = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx()))
    linien.forEach { s ->
        val a = abb.bild(s[0], s[1], s[2]) ?: return@forEach
        val b = abb.bild(s[3], s[4], s[5]) ?: return@forEach
        drawLine(SCHNITT, Offset(a[0].toFloat(), a[1].toFloat()), Offset(b[0].toFloat(), b[1].toFloat()), strokeWidth = 2.dp.toPx(), pathEffect = strich)
    }
}

@Composable
private fun KleinerKnopf(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, aktiv: Boolean, aktion: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(16.dp)).background(if (aktiv) Color(0xFF3B82F6) else Color(0xCC2A2D34)).antippen { aktion() }.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp).padding(end = 2.dp))
        Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = if (icon != null) 4.dp else 0.dp))
    }
}

@Composable
private fun RundKnopf(icon: androidx.compose.ui.graphics.vector.ImageVector, beschreibung: String, modifier: Modifier, aktion: () -> Unit) {
    Box(modifier.size(40.dp).clip(CircleShape).background(Color(0xCC2A2D34)).antippen { aktion() }.semantics { contentDescription = beschreibung }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

/** Vorschau der Passprobe: wo geschnitten wird, relevante Maße, Volumen; erst nach Bestätigung entsteht die 3MF-Datei. */
@Composable
private fun PassprobeDialog(erg: PassprobeErgebnis, original: Netz?, ordner: File, schliessen: () -> Unit) {
    val f = LocalFarben.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var datei by remember { mutableStateOf<File?>(null) }
    var fehler by remember { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = schliessen, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.92f).clip(RoundedCornerShape(18.dp)).background(f.hgUnten).padding(16.dp)) {
            Text("Passprobe", color = f.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            when (erg) {
                is PassprobeErgebnis.Abgelehnt -> {
                    Text(erg.grund, color = f.text, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp))
                    Spacer(Modifier.weight(1f))
                    Knopf("Schließen", Modifier.fillMaxWidth()) { schliessen() }
                }
                is PassprobeErgebnis.Ok -> {
                    val p = erg.probe
                    val probeNetz by produceState<Netz?>(null, p) { value = withContext(Dispatchers.Default) { netz(p.geometrie) } }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(p.name, color = f.textLeise, fontSize = 13.sp)
                        Row(Modifier.fillMaxWidth().height(220.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Links das Original mit den Schnittgrenzen, rechts das Probestück allein.
                            val b1 = remember { Blick() }
                            val b2 = remember { Blick() }
                            Column(Modifier.weight(1f)) {
                                Text("Original mit Schnittgrenzen", color = f.textSchwach, fontSize = 12.sp)
                                Modell3DFlaeche(original, b1, f.dunkel, Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)), tippen = { _, _, _ -> }) { abb -> grenzlinien(abb, p.grenzlinien) }
                            }
                            Column(Modifier.weight(1f)) {
                                Text("Probestück", color = f.textSchwach, fontSize = 12.sp)
                                Modell3DFlaeche(probeNetz, b2, f.dunkel, Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)), tippen = { _, _, _ -> }) { }
                            }
                        }
                        p.zeilen.forEach { Text("• $it", color = f.text, fontSize = 14.sp) }
                        Text("Schnittgrenzen", color = f.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                        p.schnitt.forEach { Text("• $it", color = f.text, fontSize = 14.sp) }
                        Text("Volumen: Original ${mm(p.volumenOriginal / 1000)} cm³, Probestück ${mm(p.volumenProbe / 1000)} cm³ (${Math.round(p.anteil * 100)} %).",
                            color = f.text, fontSize = 14.sp)
                        Text("Der Entwurf bleibt unverändert. Es wird nichts gedruckt; die 3MF-Datei (Einheit mm, Maßstab 1:1) öffnest du selbst im Slicer.",
                            color = f.textLeise, fontSize = 13.sp)
                        fehler?.let { Text(it, color = f.gefahr, fontSize = 14.sp) }
                        datei?.let { Text("Gespeichert: ${it.name}", color = f.erfolg, fontSize = 14.sp) }
                    }
                    val d = datei
                    if (d == null) {
                        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Knopf("Abbrechen", Modifier.weight(1f), haupt = false) { schliessen() }
                            Knopf("3MF erzeugen", Modifier.weight(1f)) {
                                scope.launch {
                                    runCatching {
                                        withContext(Dispatchers.IO) {
                                            val n = netz(p.geometrie)
                                            File(File(ordner, "passproben").apply { mkdirs() }, p.dateiname).apply { writeBytes(CadDateien.dreiMf(n, p.name)) }
                                        }
                                    }.onSuccess { datei = it }.onFailure { fehler = "Speichern fehlgeschlagen: ${it.message}" }
                                }
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Knopf("Teilen", Modifier.weight(1f), haupt = false) {
                                val i = Intent(Intent.ACTION_SEND).setType("model/3mf").putExtra(Intent.EXTRA_STREAM, CadExport.uri(ctx, d))
                                    .putExtra(Intent.EXTRA_SUBJECT, p.name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                ctx.startActivity(Intent.createChooser(i, "Passprobe teilen").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                            Knopf("Im Slicer öffnen", Modifier.weight(1f), haupt = false) {
                                val i = Intent(Intent.ACTION_VIEW).setDataAndType(CadExport.uri(ctx, d), "model/3mf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                try { ctx.startActivity(Intent.createChooser(i, "Passprobe öffnen").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                catch (_: ActivityNotFoundException) { fehler = "Keine App für 3MF gefunden. Über „Teilen“ weitergeben." }
                            }
                            Knopf("Fertig", Modifier.weight(1f)) { schliessen() }
                        }
                    }
                }
            }
        }
    }
}

/** Vollbild der 3D-Ansicht: derselbe [blick], also gleiche Drehung, Zoom, Maßanzeige und Auswahl. */
@Composable
fun CadModell3DVollbild(entwurf: Entwurf, geo: Geometrie, blick: Blick, entwurfOrdner: File) {
    Dialog(onDismissRequest = { blick.vollbild = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CadModell3D(entwurf, geo, blick, Modifier.fillMaxSize(), entwurfOrdner)
    }
}
