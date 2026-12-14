package de.frank.jarvis.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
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
    val density = LocalDensity.current.density

    Box(modifier.clip(RoundedCornerShape(14.dp))) {
        Modell3DFlaeche(netz, blick, f.dunkel, Modifier.fillMaxSize(), tippen = { abb, x, y ->
            val n = netz ?: return@Modell3DFlaeche
            val id = treffer(n, merkmale, abb, x.toDouble(), y.toDouble(), 28.0 * density)
            if (id >= 0) blick.umschalten(id)
        }) { abb ->
            if (blick.masseAn) linien.forEach { l -> masslinie(abb, l, massText(entwurf, l)) }
        }
        // Maßschalter oben links, Vollbild oben rechts, Ansicht zurücksetzen unten rechts
        Row(Modifier.align(Alignment.TopStart).padding(8.dp)) {
            KleinerKnopf(if (blick.masseAn) "Maße an" else "Maße aus", Icons.Rounded.Straighten, blick.masseAn) { blick.masseAn = !blick.masseAn }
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
                aktuellesTippen(Abbildung(n.grenzen(), blick.gier, blick.nick, blick.abstand, groesse.width.toDouble(), groesse.height.toDouble()), x, y)
            }.also { ansicht = it }
        }, modifier = Modifier.fillMaxSize(), update = { v ->
            // Liest den Blick: jede Änderung (Ziehen, Zoom, Knöpfe) zeichnet genau einmal neu.
            blick.gier; blick.nick; blick.abstand
            v.requestRender()
        })
        val n = netz
        if (n != null) {
            val grenzen = remember(n) { n.grenzen() }
            Canvas(Modifier.fillMaxSize()) {
                ueber(Abbildung(grenzen, blick.gier, blick.nick, blick.abstand, size.width.toDouble(), size.height.toDouble()))
            }
        }
    }
}

private fun DrawScope.masslinie(abb: Abbildung, l: Masslinie3D, t: MassText) {
    val a = abb.bild(l.a[0], l.a[1], l.a[2]) ?: return
    val b = abb.bild(l.b[0], l.b[1], l.b[2]) ?: return
    val farbe = when (t.status) { MassStatus.GEMESSEN -> GEMESSEN; MassStatus.GESCHAETZT -> GESCHAETZT; MassStatus.FEHLT -> OFFEN }
    val pa = Offset(a[0].toFloat(), a[1].toFloat()); val pb = Offset(b[0].toFloat(), b[1].toFloat())
    drawLine(farbe, pa, pb, strokeWidth = 2.dp.toPx())
    drawCircle(farbe, 3.dp.toPx(), pa); drawCircle(farbe, 3.dp.toPx(), pb)
    val mitte = Offset((pa.x + pb.x) / 2, (pa.y + pb.y) / 2)
    drawIntoCanvas { c ->
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 12.sp.toPx(); typeface = android.graphics.Typeface.DEFAULT_BOLD; color = Color.White.toArgb() }
        val w = p.measureText(t.text)
        val h = 18.dp.toPx(); val pad = 5.dp.toPx()
        val hint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = farbe.toArgb() }
        c.nativeCanvas.drawRoundRect(mitte.x - w / 2 - pad, mitte.y - h / 2, mitte.x + w / 2 + pad, mitte.y + h / 2, h / 2, h / 2, hint)
        c.nativeCanvas.drawText(t.text, mitte.x - w / 2, mitte.y + p.textSize * 0.35f, p)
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
    Dialog(onDismissRequest = { blick.vollbild = false }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CadModell3D(entwurf, geo, blick, Modifier.fillMaxSize(), entwurfOrdner)
    }
}
