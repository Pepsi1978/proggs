package de.frank.jarvis.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.frank.jarvis.data.Eintrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.frank.jarvis.data.Protokoll
import de.frank.jarvis.data.Quelle
import de.frank.jarvis.faehigkeit.AktivitaetsAuftrag
import de.frank.jarvis.faehigkeit.ProgrammierFaehigkeit
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.antippen
import de.frank.jarvis.ui.theme.glas

/** Alles, was Jarvis getan hat — egal ob ChatGPT oder der eigene Chat es ausgelöst hat. */
@Composable
fun AktivitaetBildschirm(vm: AppViewModel) {
    val f = LocalFarben.current
    val eintraege by Protokoll.eintraege.collectAsState()
    // Leeren ist endgültig: erst nach einer Rückfrage, damit ein versehentlicher Tipp nichts löscht.
    // rememberSaveable: Auf- oder Zuklappen des Fold schließt die Rückfrage nicht. Abbrechen, Zurück und Tippen daneben löschen nichts.
    var leerenFragen by rememberSaveable { mutableStateOf(false) }
    if (leerenFragen) androidx.compose.material3.AlertDialog(
        onDismissRequest = { leerenFragen = false },
        containerColor = menueFlaeche(f), titleContentColor = f.text, textContentColor = f.text,
        title = { Text("Alle Aktivitäten löschen?") },
        text = { Text("Möchtest du wirklich alle Aufzeichnungen im Bereich Aktivität löschen?") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { leerenFragen = false; vm.protokollLeeren() }) { Text("Alle löschen", color = f.gefahr) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { leerenFragen = false }) { Text("Abbrechen") } },
    )
    // Angetippter Eintrag, gemerkt über seinen Schlüssel (Zeit und Werkzeug): Die Liste zeigt nur eine Vorschau, das Vollbild den ganzen Text.
    var offen by rememberSaveable { mutableStateOf<String?>(null) }
    eintraege.firstOrNull { offen != null && AktivitaetsAuftrag.schluessel(it) == offen }?.let { e -> EintragVollbild(vm, e) { offen = null } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Aktivität", color = f.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text("Was Jarvis für dich erledigt hat", color = f.textLeise, fontSize = 14.sp)
            }
            if (eintraege.isNotEmpty()) {
                Box(Modifier.size(44.dp).glas(f, 22.dp, erhoeht = 0.5f).antippen { leerenFragen = true }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.DeleteSweep, "Verlauf leeren", tint = f.textLeise, modifier = Modifier.size(20.dp))
                }
            }
        }
        if (eintraege.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Kern(96.dp, f.primaer, aktiv = false)
                Text("Noch nichts passiert", color = f.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp))
                Text("Sobald ChatGPT oder du Jarvis etwas auftragt, steht es hier.", color = f.textLeise, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            }
            return
        }
        // Offene Fehler unabhängig von ihrem Alter rot ganz oben, darunter gelb die gerade beim Programmierer laufenden, dann alles Übrige zeitlich;
        // dort auch behobene, gescheiterte und von Frank abgehakte Fehler (Nachträge vom 24.12.2026).
        val staende by AktivitaetsAuftrag.staende.collectAsState()
        val plaetze = remember(eintraege, staende) { eintraege.groupBy { AktivitaetsAuftrag.platz(it, staende?.get(AktivitaetsAuftrag.schluessel(it))) } }
        val fehler = plaetze[AktivitaetsAuftrag.Platz.OFFEN].orEmpty()
        val inBearbeitung = plaetze[AktivitaetsAuftrag.Platz.IN_BEARBEITUNG].orEmpty()
        val normale = plaetze[AktivitaetsAuftrag.Platz.VERLAUF].orEmpty()
        val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
        androidx.compose.runtime.LaunchedEffect(Unit) {
            while (true) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AktivitaetsAuftrag.abgleichen(app) }
                kotlinx.coroutines.delay(4_000)
            }
        }
        // Erst mit den gemerkten Übergaben, sonst sprängen übergebene Fehler kurz nach oben.
        if (staende == null) return
        LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (fehler.isNotEmpty()) {
                item {
                    Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Blinkpunkt(12.dp)
                        Text(if (fehler.size == 1) "1 fehlgeschlagene Aktivität" else "${fehler.size} fehlgeschlagene Aktivitäten", Modifier.padding(start = 10.dp), color = f.gefahr, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
                item {
                    val offene = fehler.count { AktivitaetsAuftrag.sammelbar(it, staende?.get(AktivitaetsAuftrag.schluessel(it))) }
                    val unterwegs = fehler.count { staende?.get(AktivitaetsAuftrag.schluessel(it))?.phase in listOf(AktivitaetsAuftrag.Phase.VORBEREITEN, AktivitaetsAuftrag.Phase.SENDEN) }
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (unterwegs > 0) Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.CircularProgressIndicator(Modifier.padding(end = 10.dp).size(18.dp), color = f.primaer, strokeWidth = 2.dp)
                            Text(if (unterwegs == 1) "1 Fehler wird an den Programmierer übergeben …" else "$unterwegs Fehler werden an den Programmierer übergeben …", color = f.textLeise, fontSize = 14.sp)
                        }
                        // Nur wenn es etwas zu senden gibt; auf schmalem Bildschirm bricht die Beschriftung um.
                        if (offene > 0) Knopf("Alle Fehler direkt an den Programmierer schicken", Modifier.widthIn(max = 640.dp).fillMaxWidth(), icon = Icons.Rounded.Code, zeilen = 3) {
                            AktivitaetsAuftrag.alleStartenImHintergrund(app)
                        }
                    }
                }
                items(fehler) { e -> FehlerKarte(e, staende?.get(AktivitaetsAuftrag.schluessel(e))) { offen = AktivitaetsAuftrag.schluessel(e) } }
            }
            if (inBearbeitung.isNotEmpty()) {
                item {
                    Row(Modifier.padding(start = 4.dp, top = if (fehler.isEmpty()) 2.dp else 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).background(gelb(f), CircleShape))
                        Text("In Bearbeitung (${inBearbeitung.size})", Modifier.padding(start = 10.dp), color = gelb(f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
                items(inBearbeitung) { e -> FehlerKarte(e, staende?.get(AktivitaetsAuftrag.schluessel(e)), inBearbeitung = true) { offen = AktivitaetsAuftrag.schluessel(e) } }
            }
            if (normale.isNotEmpty() && (fehler.isNotEmpty() || inBearbeitung.isNotEmpty()))
                item { Text("Weitere Aktivitäten", Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp), color = f.textLeise, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            items(normale) { e ->
                val stand = staende?.get(AktivitaetsAuftrag.schluessel(e))
                val abgehakt = stand?.phase == AktivitaetsAuftrag.Phase.BEARBEITET
                val farbe = when {
                    abgehakt -> f.erfolg
                    !e.ok -> f.gefahr
                    e.quelle == Quelle.CHATGPT -> f.erfolg
                    else -> f.primaer
                }
                Column(Modifier.fillMaxWidth().glas(f, erhoeht = 0.7f, toenung = farbe).antippen { offen = AktivitaetsAuftrag.schluessel(e) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).glas(f, 4.dp, 0f, farbe, rand = false))
                        Text(e.werkzeug, Modifier.weight(1f).padding(start = 8.dp), color = f.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(e.quelle.anzeige + " · " + zeitKurz(e.zeit), color = f.textSchwach, fontSize = 12.sp)
                    }
                    if (e.istFehler && stand != null) Text(
                        AktivitaetsAuftrag.kartenText(stand), Modifier.padding(top = 4.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        color = when { abgehakt || stand.reparatur == AktivitaetsAuftrag.Reparatur.BEHOBEN -> f.erfolg; stand.reparatur == AktivitaetsAuftrag.Reparatur.GESCHEITERT -> f.gefahr; else -> f.primaer },
                    )
                    Text(e.text, color = if (e.ok || abgehakt) f.textLeise else f.gefahr, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

/** Blinkender roter Punkt; geblinkt wird beim Zeichnen, ohne die Liste neu aufzubauen. */
@Composable
private fun Blinkpunkt(groesse: androidx.compose.ui.unit.Dp) {
    val f = LocalFarben.current
    val deckkraft = rememberInfiniteTransition(label = "fehler").animateFloat(1f, 0.15f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "blinken")
    Box(Modifier.size(groesse).graphicsLayer { alpha = deckkraft.value }.background(f.gefahr, CircleShape))
}

/** Gelb für „In Bearbeitung“; auf hellem Grund dunkler, damit Schrift lesbar bleibt. */
private fun gelb(f: de.frank.jarvis.ui.theme.Farben) = if (f.dunkel) androidx.compose.ui.graphics.Color(0xFFFFD54A) else androidx.compose.ui.graphics.Color(0xFF9A6B00)

/** Offener Fehler: roter Rahmen, blinkender Punkt und was als Nächstes ansteht. [inBearbeitung]: gelb und ohne Blinken, der Auftrag läuft. */
@Composable
private fun FehlerKarte(e: Eintrag, stand: AktivitaetsAuftrag.Stand?, inBearbeitung: Boolean = false, oeffnen: () -> Unit) {
    val f = LocalFarben.current
    val farbe = if (inBearbeitung) gelb(f) else f.gefahr
    Column(
        Modifier.fillMaxWidth().glas(f, erhoeht = 0.9f, toenung = farbe).background(farbe.copy(alpha = 0.10f), RoundedCornerShape(f.radius))
            .border(2.dp, farbe, RoundedCornerShape(f.radius)).antippen { oeffnen() }.padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (inBearbeitung) Box(Modifier.size(10.dp).background(farbe, CircleShape)) else Blinkpunkt(10.dp)
            Text(AktivitaetsAuftrag.kartenText(stand), Modifier.weight(1f).padding(start = 8.dp), color = farbe, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(e.quelle.anzeige + " · " + zeitKurz(e.zeit), color = f.textSchwach, fontSize = 12.sp)
        }
        Text(e.werkzeug, Modifier.padding(top = 4.dp), color = f.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(e.text, Modifier.padding(top = 2.dp), color = if (inBearbeitung) f.textLeise else f.gefahr, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
    }
}

/** Ein Eintrag im Vollbild, ungekürzt und scrollbar; Zurück oder der Pfeil führt zur Liste. */
@Composable
private fun EintragVollbild(vm: AppViewModel, e: Eintrag, zurueck: () -> Unit) {
    val f = LocalFarben.current
    val staende by AktivitaetsAuftrag.staende.collectAsState()
    val stand = staende?.get(AktivitaetsAuftrag.schluessel(e))
    val abgehakt = stand?.phase == AktivitaetsAuftrag.Phase.BEARBEITET
    val rot = when { e.ok || abgehakt -> null; AktivitaetsAuftrag.platz(e, stand) == AktivitaetsAuftrag.Platz.IN_BEARBEITUNG -> gelb(f); else -> f.gefahr }
    Dialog(zurueck, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(f.hgOben, f.hgUnten))).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Rundknopf(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", aktion = zurueck)
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(e.werkzeug, color = f.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(e.quelle.anzeige + " · " + zeitLang(e.zeit) + if (e.istFehler && !abgehakt) " · Fehler" else "", color = rot ?: f.textSchwach, fontSize = 13.sp)
                }
            }
            SelectionContainer(Modifier.weight(1f).fillMaxWidth()) {
                Text(
                    e.text, color = if (rot == f.gefahr) f.gefahr else f.text, fontSize = 16.sp, lineHeight = 23.sp,
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
            if (e.istFehler) FehlerSenden(vm, e, zurueck)
        }
    }
}

/**
 * „Fehler an Programmierer senden“ unter einem Fehlereintrag (Franks Wunsch vom 24.12.2026): Ein Tipp lässt die KI den Reparaturauftrag formulieren
 * und startet ihn sofort ([AktivitaetsAuftrag]). Der Stand steht direkt hier, weil Hinweise der App hinter dem Vollbild lägen.
 */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.FehlerSenden(vm: AppViewModel, e: Eintrag, zurueck: () -> Unit) {
    val f = LocalFarben.current
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val staende by AktivitaetsAuftrag.staende.collectAsState()
    val stand = staende?.get(AktivitaetsAuftrag.schluessel(e))
    // Die Session dazu, falls Jarvis sie noch kennt. Den Stand selbst hält die Liste dahinter aktuell.
    val gespraech by androidx.compose.runtime.produceState("", stand?.nummer) {
        value = stand?.nummer?.takeIf { it.isNotEmpty() }?.let { n -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ProgrammierFaehigkeit.uebergabeLage(app, n)?.gespraech } }.orEmpty()
    }
    val laeuft = stand?.phase == AktivitaetsAuftrag.Phase.VORBEREITEN || stand?.phase == AktivitaetsAuftrag.Phase.SENDEN
    val uebergeben = stand?.phase == AktivitaetsAuftrag.Phase.UEBERGEBEN
    Column(
        Modifier.align(Alignment.CenterHorizontally).widthIn(max = 640.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (stand != null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            if (laeuft) androidx.compose.material3.CircularProgressIndicator(Modifier.padding(end = 10.dp).size(18.dp), color = f.primaer, strokeWidth = 2.dp)
            Text(AktivitaetsAuftrag.standText(stand), color = when {
                stand.sendbar -> f.gefahr
                stand.phase == AktivitaetsAuftrag.Phase.BEARBEITET || stand.reparatur == AktivitaetsAuftrag.Reparatur.BEHOBEN -> f.erfolg
                AktivitaetsAuftrag.platz(e, stand) == AktivitaetsAuftrag.Platz.IN_BEARBEITUNG -> gelb(f)
                else -> f.textLeise
            }, fontSize = 14.sp, lineHeight = 19.sp)
        }
        if (uebergeben && gespraech.isNotEmpty())
            Knopf("Auftrag ansehen", Modifier.fillMaxWidth(), haupt = false) { zurueck(); vm.aktivitaetAuftragOeffnen(stand!!.nummer) }
        // Erst nach dem Laden der gemerkten Übergaben, sonst böte ein schon gesendeter Fehler den Knopf kurz noch einmal an.
        if (staende != null && (stand == null || stand.sendbar)) androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val senden: @Composable (Modifier) -> Unit = { m -> Knopf(if (stand == null) "Fehler an Programmierer senden" else "Erneut an Programmierer senden", m, icon = Icons.Rounded.Code) { AktivitaetsAuftrag.starten(app, e) } }
            // Abhaken ohne Auftrag, etwa für Folgefehler; danach gleich zurück zur Liste für den nächsten.
            val abhaken: @Composable (Modifier) -> Unit = { m -> Knopf("Als bearbeitet markieren", m, icon = Icons.Rounded.Check, haupt = false) { if (AktivitaetsAuftrag.markieren(app, e) == null) zurueck() } }
            // Nebeneinander, wo beide Beschriftungen ganz hineinpassen (Tablet, aufgeklappt); auf schmalem Bildschirm untereinander.
            if (maxWidth >= 560.dp) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { senden(Modifier.weight(1.15f)); abhaken(Modifier.weight(1f)) }
            else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { senden(Modifier.fillMaxWidth()); abhaken(Modifier.fillMaxWidth()) }
        }
    }
}

private fun zeitLang(millis: Long): String =
    java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy, HH:mm:ss 'Uhr'", java.util.Locale.GERMAN))
