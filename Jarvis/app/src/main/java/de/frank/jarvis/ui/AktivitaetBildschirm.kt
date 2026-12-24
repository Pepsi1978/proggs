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
    // Angetippter Eintrag, gemerkt über seine Zeit: Die Liste zeigt nur eine Vorschau, das Vollbild den ganzen Text.
    var offen by rememberSaveable { mutableStateOf<Long?>(null) }
    eintraege.firstOrNull { it.zeit == offen }?.let { e -> EintragVollbild(vm, e) { offen = null } }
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
        // Fehler unabhängig von ihrem Alter gesammelt ganz oben, darunter alles Übrige in zeitlicher Reihenfolge (Nachtrag vom 24.12.2026).
        val (normale, fehler) = remember(eintraege) { eintraege.partition { it.ok } }
        val staende by AktivitaetsAuftrag.staende.collectAsState()
        val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
        androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AktivitaetsAuftrag.sicher(app) } }
        LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (fehler.isNotEmpty()) {
                item {
                    Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Blinkpunkt(12.dp)
                        Text(if (fehler.size == 1) "1 fehlgeschlagene Aktivität" else "${fehler.size} fehlgeschlagene Aktivitäten", Modifier.padding(start = 10.dp), color = f.gefahr, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
                items(fehler) { e -> FehlerKarte(e, staende?.get(AktivitaetsAuftrag.schluessel(e))) { offen = e.zeit } }
                if (normale.isNotEmpty()) item { Text("Weitere Aktivitäten", Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp), color = f.textLeise, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            }
            items(normale) { e ->
                val farbe = when {
                    e.quelle == Quelle.CHATGPT -> f.erfolg
                    else -> f.primaer
                }
                Column(Modifier.fillMaxWidth().glas(f, erhoeht = 0.7f, toenung = farbe).antippen { offen = e.zeit }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).glas(f, 4.dp, 0f, farbe, rand = false))
                        Text(e.werkzeug, Modifier.weight(1f).padding(start = 8.dp), color = f.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(e.quelle.anzeige + " · " + zeitKurz(e.zeit), color = f.textSchwach, fontSize = 12.sp)
                    }
                    Text(e.text, color = f.textLeise, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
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

/** Fehlgeschlagene Aktivität: roter Rahmen und blinkendes „Fehlgeschlagen“; ist sie schon beim Programmierer, steht das da, ohne Blinken. */
@Composable
private fun FehlerKarte(e: Eintrag, stand: AktivitaetsAuftrag.Stand?, oeffnen: () -> Unit) {
    val f = LocalFarben.current
    val uebergeben = stand?.phase == AktivitaetsAuftrag.Phase.UEBERGEBEN
    Column(
        Modifier.fillMaxWidth().glas(f, erhoeht = 0.9f, toenung = f.gefahr).background(f.gefahr.copy(alpha = 0.10f), RoundedCornerShape(f.radius))
            .border(2.dp, f.gefahr, RoundedCornerShape(f.radius)).antippen { oeffnen() }.padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (uebergeben) Box(Modifier.size(10.dp).background(f.gefahr, CircleShape)) else Blinkpunkt(10.dp)
            Text(if (uebergeben) "Fehlgeschlagen · an Programmierer übergeben" else "Fehlgeschlagen · antippen", Modifier.weight(1f).padding(start = 8.dp), color = f.gefahr, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(e.quelle.anzeige + " · " + zeitKurz(e.zeit), color = f.textSchwach, fontSize = 12.sp)
        }
        Text(e.werkzeug, Modifier.padding(top = 4.dp), color = f.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(e.text, Modifier.padding(top = 2.dp), color = f.gefahr, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
    }
}

/** Ein Eintrag im Vollbild, ungekürzt und scrollbar; Zurück oder der Pfeil führt zur Liste. */
@Composable
private fun EintragVollbild(vm: AppViewModel, e: Eintrag, zurueck: () -> Unit) {
    val f = LocalFarben.current
    Dialog(zurueck, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(f.hgOben, f.hgUnten))).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Rundknopf(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", aktion = zurueck)
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(e.werkzeug, color = f.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(e.quelle.anzeige + " · " + zeitLang(e.zeit) + if (e.ok) "" else " · Fehler", color = if (e.ok) f.textSchwach else f.gefahr, fontSize = 13.sp)
                }
            }
            SelectionContainer(Modifier.weight(1f).fillMaxWidth()) {
                Text(
                    e.text, color = if (e.ok) f.text else f.gefahr, fontSize = 16.sp, lineHeight = 23.sp,
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
            if (!e.ok) FehlerSenden(vm, e, zurueck)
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
    // Stand der übergebenen Session, solange der Eintrag offen ist (bestätigt, fertig, gescheitert).
    val lage by androidx.compose.runtime.produceState<ProgrammierFaehigkeit.Companion.UebergabeLage?>(null, stand) {
        value = null
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AktivitaetsAuftrag.sicher(app) }
        while (stand?.phase == AktivitaetsAuftrag.Phase.UEBERGEBEN) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ProgrammierFaehigkeit.uebergabeLage(app, stand.nummer) }
            kotlinx.coroutines.delay(4_000)
        }
    }
    val laeuft = stand?.phase == AktivitaetsAuftrag.Phase.VORBEREITEN || stand?.phase == AktivitaetsAuftrag.Phase.SENDEN
    val uebergeben = stand?.phase == AktivitaetsAuftrag.Phase.UEBERGEBEN
    val gescheitert = stand?.phase == AktivitaetsAuftrag.Phase.GESCHEITERT
    Column(
        Modifier.align(Alignment.CenterHorizontally).widthIn(max = 560.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (stand != null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            if (laeuft) androidx.compose.material3.CircularProgressIndicator(Modifier.padding(end = 10.dp).size(18.dp), color = f.primaer, strokeWidth = 2.dp)
            Text(AktivitaetsAuftrag.standText(stand, lage), color = if (gescheitert || lage?.wiederholbar == true) f.gefahr else if (uebergeben) f.erfolg else f.textLeise, fontSize = 14.sp, lineHeight = 19.sp)
        }
        if (uebergeben && lage?.gespraech?.isNotEmpty() == true)
            Knopf("Auftrag ansehen", Modifier.fillMaxWidth(), haupt = false) { zurueck(); vm.aktivitaetAuftragOeffnen(stand!!.nummer) }
        // Erst nach dem Laden der gemerkten Übergaben, sonst böte ein schon gesendeter Fehler den Knopf kurz noch einmal an.
        if (staende != null && !laeuft && (!uebergeben || lage?.wiederholbar == true))
            Knopf(if (stand == null) "Fehler an Programmierer senden" else "Erneut an Programmierer senden", Modifier.fillMaxWidth(), icon = Icons.Rounded.Code) { AktivitaetsAuftrag.starten(app, e) }
    }
}

private fun zeitLang(millis: Long): String =
    java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy, HH:mm:ss 'Uhr'", java.util.Locale.GERMAN))
