package de.frank.jarvis.ui

import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Code
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.frank.jarvis.tunnel.Tunnel
import de.frank.jarvis.ui.theme.JarvisTheme
import de.frank.jarvis.ui.theme.LocalBewegung
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.antippen
import de.frank.jarvis.ui.theme.glas
import de.frank.jarvis.ui.theme.knopf3d
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import androidx.lifecycle.repeatOnLifecycle

@Composable
fun JarvisApp(vm: AppViewModel, activity: ComponentActivity) {
    JarvisTheme(vm.einstellungen.modus, vm.einstellungen.design) {
        val f = LocalFarben.current
        val tunnel by Tunnel.zustand.collectAsState()
        var fensterBreite by remember { mutableIntStateOf(0) }
        // Der Grundverlauf steckt mit den Lichtflecken in Hintergrund(): eine gemeinsame, zwischengespeicherte Fläche statt zweier Vollbild-Füllungen je Bild.
        Box(Modifier.fillMaxSize().onSizeChanged { fensterBreite = it.width }) {
            Hintergrund()
            // Zurück-Geste auf Ablage, Aktivität oder Einstellungen: vorheriger Reiter, sonst Jarvis-Start, nie App schließen.
            // Steht vor dem Inhalt, damit die Zurück-Behandlung innerer Ansichten (Ablage, Merkliste, Gedächtnis) Vorrang hat.
            androidx.activity.compose.BackHandler(enabled = vm.reiter != Reiter.JARVIS && !vm.gesperrt) { vm.reiterZurueck() }
            // Zurück-Geste in einer Session: zum Startbildschirm mit der Tagesauswertung; erst dort beendet die nächste Geste die App.
            // Die Session bleibt in der Seitenleiste.
            // Läuft eine von Hand gestartete Aufnahme, bleibt die Session offen und die Aufnahme läuft weiter (zurueckInSession).
            androidx.activity.compose.BackHandler(enabled = vm.reiter == Reiter.JARVIS && !vm.gesperrt && (vm.gespraech.isNotEmpty() || vm.sitzungId != null)) { vm.zurueckInSession() }
            // Session nicht mehr zu sehen (anderer Reiter oder Vollbild): Ein laufendes Diktat der Eingabeblase läuft als
            // mitgenommene Aufnahme weiter, oben eingeblendet; andere Bereiche können parallel aufnehmen.
            val sessionSichtbar = vm.reiter == Reiter.JARVIS && vm.merkOffen == null && !GedaechtnisAnsicht.offen && !FunktionenAnsicht.offen && !de.frank.jarvis.bio.presentation.BioAnsicht.offen && !ListenAnsicht.offen && !de.frank.jarvis.atem.AtemSitzung.offen && ToolsAnsicht.tool != "mentalitaet" && !de.frank.jarvis.cad.CadAnsicht.offen
            androidx.compose.runtime.LaunchedEffect(sessionSichtbar) { vm.sessionSichtbar = sessionSichtbar; if (!sessionSichtbar) vm.mitnehmen("Bereich gewechselt") }
            val schublade = rememberGespraecheSchublade(fensterBreite)
            // Gesprächsleiste über die ganze Höhe wie in Geniale Ideen; wischen öffnet sie nur auf dem Jarvis-Reiter.
            val wischen = vm.reiter == Reiter.JARVIS && !vm.gesperrt && vm.merkOffen == null && !GedaechtnisAnsicht.offen && !FunktionenAnsicht.offen && !de.frank.jarvis.bio.presentation.BioAnsicht.offen && !ListenAnsicht.offen && !de.frank.jarvis.atem.AtemSitzung.offen && ToolsAnsicht.tool != "mentalitaet" && !de.frank.jarvis.cad.CadAnsicht.offen
            GespraecheSchublade(vm, schublade, wischen) {
            Box(Modifier.fillMaxSize()) {
            // Biomarker-Bereich als Vollbild über die ganze Breite (Kartenraster auf Fold und Tablet), statt der Spalte.
            // Zahnrad im Biomarker-Bereich: Die Einstellungen liegen in Jarvis' Einstellungen, Reiter „Biomarker“.
            androidx.compose.runtime.LaunchedEffect(de.frank.jarvis.bio.presentation.BioAnsicht.zuEinstellungen) {
                if (!de.frank.jarvis.bio.presentation.BioAnsicht.zuEinstellungen) return@LaunchedEffect
                de.frank.jarvis.bio.presentation.BioAnsicht.zuEinstellungen = false
                de.frank.jarvis.bio.presentation.BioAnsicht.schliessen()
                vm.einstellungsVerlauf = emptyList()
                vm.einstellungsReiter = "biomarker"
                vm.reiter = Reiter.EINSTELLUNGEN
            }
            // Listen wohnen im Bereich „Tools“: Von außen geöffnet (Widget, Sprache), geht es direkt dorthin.
            androidx.compose.runtime.LaunchedEffect(ListenAnsicht.offen, ListenAnsicht.liste) {
                if (ListenAnsicht.offen) {
                    vm.reiter = Reiter.TOOLS
                    ToolsAnsicht.bearbeiten = null
                    ToolsAnsicht.tool = "listen"
                }
            }
            if (!vm.gesperrt && de.frank.jarvis.atem.AtemSitzung.offen) {
                // Laufende Atemübung im echten Vollbild, ohne Leiste.
                AtemSitzungBildschirm(Modifier.fillMaxSize())
            } else if (!vm.gesperrt && vm.reiter == Reiter.TOOLS && ToolsAnsicht.tool == "mentalitaet") {
                // Vollbildansicht „Mentalität“ auf Handy und Tablet, ohne untere Leiste.
                MentalitaetBildschirm(vm, Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding())
            } else if (!vm.gesperrt && vm.reiter == Reiter.TOOLS && ToolsAnsicht.tool == "entscheidungen") {
                // Vollbildansicht „Entscheidungen“ auf Handy und Tablet, ohne untere Leiste.
                EntscheidungenBildschirm(vm, Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding())
            } else if (!vm.gesperrt && vm.reiter == Reiter.TOOLS && ToolsAnsicht.tool == "langzeitgedaechtnis") {
                // Vollbildansicht „Langzeitgedächtnis“: Fragen von Cortex beantworten, Gemerktes ansehen und zurücknehmen.
                LangzeitBildschirm(vm, Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding())
            } else if (!vm.gesperrt && ListenAnsicht.offen && ListenAnsicht.liste != null) {
                // Geöffnete Liste im Vollbild ohne Leiste, scrollbar; die Zurück-Geste führt zur Listen-Übersicht unter Tools.
                ListenBildschirm(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding())
            } else if (!vm.gesperrt && de.frank.jarvis.cad.CadAnsicht.offen) {
                // CAD Skill im Vollbild über die ganze Breite (Tablet und Fold: Ansichten zweispaltig).
                CadBildschirm(vm, Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding())
            } else if (!vm.gesperrt && de.frank.jarvis.bio.presentation.BioAnsicht.offen) {
                de.frank.jarvis.bio.presentation.BioBereich(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding())
            } else
            // Auf dem aufgeklappten Fold bleibt der Inhalt eine gut lesbare Spalte in der Mitte.
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
                    .widthIn(max = 640.dp).align(Alignment.TopCenter),
            ) {
                if (vm.gesperrt) {
                    Column(Modifier.weight(1f).fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Kern(120.dp, f.primaer, aktiv = false)
                        Text("Jarvis ist gesperrt", color = f.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp))
                        // Nach „Hey Jarvis“ über dem Sperrbildschirm: Jarvis hört und antwortet, zeigt aber nichts vom Gespräch.
                        val vorlesen by vm.vorleser.stand.collectAsState()
                        val status = vm.sprachStatus(vorlesen.zustand != de.frank.jarvis.speech.VorleseZustand.AUS)
                        if (status != null) Text(status, color = f.primaer, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                        Text("Im Hintergrund arbeitet Jarvis weiter und bleibt für ChatGPT erreichbar.", color = f.textLeise, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, bottom = 22.dp))
                        // Ein klingelnder Timer lässt sich auch ohne Entsperren ausschalten.
                        KlingelndeTimer(Modifier.padding(bottom = 18.dp))
                        Knopf("Entsperren") { vm.entsperrenAnfragen() }
                    }
                    return@Column
                }
                if (FunktionenAnsicht.offen) {
                    // Vollbild über allem: geöffnet aus dem Live-Gedächtnis oder den Einstellungen, zurück landet wieder dort.
                    FunktionenBildschirm(Modifier.weight(1f))
                    return@Column
                }
                vm.merkOffen?.let { liste ->
                    // Vollbild: ohne die Reiter-Leiste, zurück mit dem Pfeil oder der Zurück-Geste.
                    MerkBildschirm(vm, liste, Modifier.weight(1f))
                    return@Column
                }
                if (GedaechtnisAnsicht.offen) {
                    GedaechtnisBildschirm(Modifier.weight(1f))
                    return@Column
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AnimatedContent(vm.reiter, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "reiter") { reiter ->
                        when (reiter) {
                            Reiter.JARVIS -> StartBildschirm(vm, tunnel, activity, schublade)
                            Reiter.ABLAGE -> AblageBildschirm(vm, activity)
                            Reiter.TOOLS -> ToolsBildschirm(vm)
                            Reiter.AKTIVITAET -> AktivitaetBildschirm(vm)
                            Reiter.EINSTELLUNGEN -> EinstellungenBildschirm(vm, tunnel, activity)
                        }
                    }
                }
                Leiste(vm)
            }
            }
            }
            if (!vm.gesperrt) PromptAnsichtEbene(vm)
            if (!vm.gesperrt) PromptEbene(vm)
            if (!vm.gesperrt) PromptLoeschenFrage(vm)
            if (!vm.gesperrt) ErinnerungAnsichtEbene(vm)
            if (!vm.gesperrt) ErinnerungEbene(vm)
            if (!vm.gesperrt) OpenLauncherWahlEbene(vm)
            // Rückfrage einer Programmier-Sitzung im Vollbild, über allem außer der kurzen Meldung.
            if (!vm.gesperrt) RueckfrageEbene(vm)
            RueckfrageNachlauf(vm)
            if (!vm.gesperrt) TokenlimitFenster(vm)
            if (!vm.gesperrt && vm.mitnahme != null && !(sessionSichtbar && vm.mitnahmeHier)) MitnahmeLeiste(vm, Modifier.align(Alignment.TopCenter).statusBarsPadding())
            Meldung(vm, Modifier.align(Alignment.TopCenter).statusBarsPadding())
        }
    }
}

/** Einblendung der mitgenommenen Session-Aufnahme in allen anderen Bereichen: Dauer, Beenden und zurück zur Session. */
@Composable
private fun MitnahmeLeiste(vm: AppViewModel, modifier: Modifier) {
    val f = LocalFarben.current
    val m = vm.mitnahme ?: return
    var jetzt by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(m, m.laeuft) { while (m.laeuft) { jetzt = System.currentTimeMillis(); delay(1_000) } }
    val sek = ((jetzt - m.beginn) / 1000).coerceAtLeast(0)
    val text = when {
        m.laeuft -> "Aufnahme für die Session · %d:%02d".format(sek / 60, sek % 60)
        m.schreibt -> "Schreibe die Aufnahme mit …"
        else -> "Mitschrift wartet in der Session"
    }
    Row(
        modifier.padding(top = 6.dp, start = 16.dp, end = 16.dp).glas(f, 18.dp, erhoeht = 1.4f, fuellung = menueFlaeche(f).copy(alpha = 0.97f))
            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (m.laeuft) Box(Modifier.size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(f.gefahr))
        Text(text, Modifier.padding(start = 8.dp, end = 6.dp), color = f.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        androidx.compose.material3.TextButton(onClick = { vm.mitnahmeZurSession() }) { Text("Zur Session", color = f.primaer, fontSize = 14.sp) }
        if (m.laeuft) androidx.compose.material3.TextButton(onClick = { vm.mitnahmeBeenden("oben beendet") }) { Text("Beenden", color = f.gefahr, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        else if (m.text != null) androidx.compose.material3.TextButton(onClick = { vm.mitnahmeVerwerfen("oben verworfen") }) { Text("Verwerfen", color = f.gefahr, fontSize = 14.sp) }
    }
}

/**
 * Grundverlauf und ruhig treibende Lichtflecken hinter dem Glas, als zwischengespeicherte Fläche (Offscreen-Ebene):
 * Beim Scrollen und im Stillstand wird sie nur noch als fertiges Bild eingeblendet, statt in jedem Bild Verlauf und drei
 * bildschirmgroße Kreisverläufe neu zu rechnen (das hielt die Grafik auf 120 Bildern je Sekunde und ließ das Scrollen ruckeln).
 * Die Flecken wandern weiter, aber in groben Schritten von etwa 10 je Sekunde (rund 2 Pixel je Schritt, nicht sichtbar);
 * zwischen den Schritten fordert der Hintergrund kein Bild an. Die Bildtaktung pausiert im Hintergrund der App von selbst.
 */
@Composable
private fun Hintergrund() {
    val f = LocalFarben.current
    val bewegt = LocalBewegung.current
    // Startwert aus derselben Uhr wie die Bildtaktung (System.nanoTime): Das erste Bild springt so nicht zur nächsten Phase.
    val phase = remember { mutableFloatStateOf(phaseJetzt(System.nanoTime() / 1_000_000L)) }
    if (bewegt) LaunchedEffect(Unit) {
        while (true) {
            withFrameMillis { ms -> phase.floatValue = phaseJetzt(ms) }
            delay(100)
        }
    }
    // Der Wert wird erst beim Zeichnen gelesen: Jeder Schritt zeichnet nur die Ebene neu, nichts wird neu zusammengesetzt.
    Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        drawRect(Brush.verticalGradient(listOf(f.hgOben, f.hgUnten)))
        lichtflecken(f, if (bewegt) phase.floatValue else 0.2f)
    }
}

/** Lage der Lichtflecken im 46-Sekunden-Umlauf (0 bis 1) zur Zeit [ms]. */
private fun phaseJetzt(ms: Long): Float = (ms % 46_000L) / 46_000f

private fun DrawScope.lichtflecken(f: de.frank.jarvis.ui.theme.Farben, phase: Float) {
    val w = (phase * 2 * PI).toFloat()
    fun fleck(farbe: Color, x: Float, y: Float, r: Float, alpha: Float) {
        val mitte = Offset(size.width * x, size.height * y)
        drawCircle(Brush.radialGradient(listOf(farbe.copy(alpha = alpha), Color.Transparent), mitte, size.minDimension * r), size.minDimension * r, mitte)
    }
    val staerke = if (f.dunkel) 0.34f else 0.55f
    fleck(f.blob1, 0.18f + 0.06f * cos(w), 0.12f + 0.04f * sin(w), 0.85f, staerke)
    fleck(f.blob2, 0.88f + 0.05f * sin(w), 0.42f + 0.06f * cos(w), 0.70f, staerke * 0.7f)
    fleck(f.blob3, 0.30f + 0.07f * sin(w + 1.3f), 0.92f + 0.03f * cos(w), 0.95f, staerke)
}

@Composable
private fun Leiste(vm: AppViewModel) {
    val f = LocalFarben.current
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().height(62.dp).glas(f, 31.dp, erhoeht = 1.2f, fuellung = f.flaecheStark).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Reihenfolge: Reiter, Einstellungen ganz rechts.
        // Die Listen liegen über den Reitern: Jeder Tipp in der Leiste schließt sie, sonst bliebe der neue Reiter dahinter verdeckt.
        val listenOffen = ListenAnsicht.offen
        @Composable fun RowScope.reiterKnopf(r: Reiter) {
            val aktiv = vm.reiter == r
            val icon = when (r) {
                Reiter.JARVIS -> Icons.Rounded.AutoAwesome; Reiter.ABLAGE -> Icons.Rounded.Folder; Reiter.TOOLS -> Icons.Rounded.Handyman
                Reiter.AKTIVITAET -> Icons.Rounded.History; Reiter.EINSTELLUNGEN -> Icons.Rounded.Tune
            }
            val grund = if (aktiv) Modifier.knopf3d(f.primaer, f.tertiaer, 25.dp, f.dunkel) else Modifier
            Row(
                Modifier.weight(if (aktiv) 1.9f else 1f).height(50.dp).then(grund).antippen {
                    // In einer offenen Liste führt der Tools-Reiter erst zur Listen-Übersicht zurück, von dort zur Tools-Übersicht.
                    if (r == Reiter.TOOLS && vm.reiter == r && listenOffen && ListenAnsicht.liste != null) { ListenAnsicht.liste = null; return@antippen }
                    if (r != Reiter.TOOLS) ListenAnsicht.schliessen()
                    if (r == Reiter.TOOLS && vm.reiter == r) { ToolsAnsicht.bearbeiten = null; ToolsAnsicht.tool = null; ListenAnsicht.schliessen() }
                    vm.reiter = r
                }
                    .semantics { contentDescription = r.anzeige },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, null, tint = if (aktiv) f.aufPrimaer else f.textLeise, modifier = Modifier.size(20.dp))
                if (aktiv) Text(r.kurz, Modifier.padding(start = 7.dp), color = f.aufPrimaer, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        reiterKnopf(Reiter.JARVIS)
        reiterKnopf(Reiter.ABLAGE)
        // Tools: Atemübungen, Mentalität, Listen und Veränderungen.
        reiterKnopf(Reiter.TOOLS)
        // Statt „Aktivität“ (jetzt unter Einstellungen): Programmierung öffnet die Seitenleiste direkt mit der Liste der
        // Programmier-Sessions. Arbeitet eine, blinkt derselbe orange Punkt wie am Reiter „Programmierung“ in der Leiste.
        val arbeitende = arbeitendeProgrammierungen()
        val projektIds = remember(vm.projekte) { vm.projekte.map { it.id }.toSet() }
        val programmiertGerade = LeistenReiter.PROGRAMMIERUNG in
            aktiveReiter(arbeitende, vm.laufende.keys, vm.sitzungen, projektIds, vm.sitzungId, vm.sitzungProgrammierung, vm.sitzungProjekt)
        Box(
            Modifier.weight(1f).height(50.dp).antippen { ListenAnsicht.schliessen(); vm.reiter = Reiter.JARVIS; LeistenWunsch.reiter = LeistenReiter.PROGRAMMIERUNG }
                .semantics { contentDescription = "Programmierung" },
            contentAlignment = Alignment.Center,
        ) {
            Box {
                Icon(Icons.Rounded.Code, null, tint = f.textLeise, modifier = Modifier.size(20.dp))
                if (programmiertGerade) ArbeitsPunkt(Modifier.align(Alignment.TopEnd).offset(x = 7.dp, y = (-5).dp))
            }
        }
        // Die Fernwartung selbst steht im Schwebestapel (FernwartungsSymbol). Ihre Farbe wird weiter hier in allen Reitern geprüft:
        // alle 10 s, solange Jarvis vorn ist, damit sie beim Zurückkehren und Aufklappen sofort stimmt und das Logbuch lückenlos bleibt.
        val lebenszyklus = androidx.lifecycle.compose.LocalLifecycleOwner.current
        androidx.compose.runtime.LaunchedEffect(lebenszyklus) {
            lebenszyklus.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                while (true) { de.frank.jarvis.fernsteuerung.RechnerStatus.pruefen(); kotlinx.coroutines.delay(10_000) }
            }
        }
        reiterKnopf(Reiter.EINSTELLUNGEN)
    }
}

/** Rückfrage, wenn eine Chat-Aufgabe Franks Tokenlimit ausgeschöpft hat. Tippen daneben entscheidet nichts. */
@Composable
private fun TokenlimitFenster(vm: AppViewModel) {
    val f = LocalFarben.current
    val frage = vm.tokenlimitFrage ?: return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = {},
        containerColor = menueFlaeche(f), titleContentColor = f.text, textContentColor = f.text,
        title = { Text("Aufgabe weitermachen?") },
        text = { Text(frage.text) },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { vm.tokenlimitEntscheiden(true) }) { Text("Weiter") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { vm.tokenlimitEntscheiden(false) }) { Text("Abbrechen", color = f.gefahr) } },
    )
}

/** Kurze Rückmeldung oben, verschwindet von selbst. */
@Composable
private fun Meldung(vm: AppViewModel, modifier: Modifier) {
    val f = LocalFarben.current
    val text = vm.meldung
    LaunchedEffect(text) {
        // Längere Meldungen (etwa die Rückfrage, welche Session gemeint ist) bleiben länger stehen.
        if (text != null) { delay(maxOf(2_800L, text.length * 60L)); if (vm.meldung == text) vm.meldung = null }
    }
    AnimatedVisibility(text != null, modifier, enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
        Text(
            text.orEmpty(),
            Modifier.padding(top = 10.dp, start = 24.dp, end = 24.dp).glas(f, 18.dp, erhoeht = 1.4f, fuellung = menueFlaeche(f).copy(alpha = 0.96f)).padding(horizontal = 18.dp, vertical = 12.dp),
            color = f.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
        )
    }
}

// ---------------------------------------------------------------- Bausteine

/** Der Leuchtkern: zwei gegenläufige Ringe um einen pulsierenden Mittelpunkt. [aktiv] = schneller und heller. */
@Composable
fun Kern(groesse: Dp, farbe: Color, aktiv: Boolean, modifier: Modifier = Modifier) {
    // key: InfiniteTransition übernimmt ein geändertes Tempo nicht, deshalb wird sie beim Wechsel von [aktiv] neu angelegt.
    if (LocalBewegung.current) androidx.compose.runtime.key(aktiv) {
        val lauf = rememberInfiniteTransition(label = "kern")
        val dreh = lauf.animateFloat(0f, 360f, infiniteRepeatable(tween(if (aktiv) 2_600 else 9_000, easing = LinearEasing)), label = "dreh")
        val puls = lauf.animateFloat(0.78f, 1f, infiniteRepeatable(tween(if (aktiv) 620 else 1_900), RepeatMode.Reverse), label = "puls")
        // Drehung und Puls erst beim Zeichnen lesen, auf eigener Ebene: kein Neuaufbau der Umgebung in jedem Bild.
        Canvas(modifier.size(groesse).graphicsLayer()) { kernZeichnen(farbe, dreh.value, puls.value) }
    } else {
        Canvas(modifier.size(groesse)) { kernZeichnen(farbe, 30f, 0.9f) }
    }
}

private fun DrawScope.kernZeichnen(farbe: Color, winkel: Float, p: Float) {
    val r = size.minDimension / 2
    drawCircle(Brush.radialGradient(listOf(farbe.copy(alpha = 0.34f * p), Color.Transparent), center, r), r)
    val strich = r * 0.085f
    val aussen = r * 0.74f
    drawCircle(farbe.copy(alpha = 0.22f), aussen, style = Stroke(strich * 0.5f))
    for (i in 0 until 3) {
        drawArc(farbe.copy(alpha = 0.95f), winkel + i * 120f, 62f, false, Offset(center.x - aussen, center.y - aussen), androidx.compose.ui.geometry.Size(aussen * 2, aussen * 2), style = Stroke(strich, cap = StrokeCap.Round))
    }
    val innen = r * 0.50f
    for (i in 0 until 6) {
        drawArc(farbe.copy(alpha = 0.6f), -winkel * 1.6f + i * 60f, 26f, false, Offset(center.x - innen, center.y - innen), androidx.compose.ui.geometry.Size(innen * 2, innen * 2), style = Stroke(strich * 0.8f, cap = StrokeCap.Round))
    }
    drawCircle(Brush.radialGradient(listOf(Color.White, farbe, farbe.copy(alpha = 0f)), center, r * 0.34f * p), r * 0.34f * p)
}

/** Höhe, über die Verlauf und Glanz einer Karte laufen; etwa eine zugeklappte Tagesauswertung, deren Wirkung so bleibt. */
private val KARTEN_VERLAUF = 160.dp

@Composable
fun Karte(modifier: Modifier = Modifier, toenung: Color? = null, inhalt: @Composable ColumnScope.() -> Unit) {
    val f = LocalFarben.current
    // Feste Verlaufshöhe: Kurze und lange Karten (Biomarker, heutige Aufgaben …) haben dieselbe Hintergrundwirkung.
    Column(modifier.fillMaxWidth().glas(f, toenung = toenung, verlaufHoehe = KARTEN_VERLAUF).padding(18.dp), content = inhalt)
}

/** Aufklappbarer Einstellungsbereich: Kopfzeile antippen klappt den Inhalt auf und zu. Startet zugeklappt (oder offen mit [startOffen]); mit [aufklappbar] = false immer offen. */
@Composable
fun Bereich(titel: String, aufklappbar: Boolean = true, startOffen: Boolean = false, kopf: (@Composable () -> Unit)? = null, inhalt: @Composable ColumnScope.() -> Unit) {
    val f = LocalFarben.current
    var offen by androidx.compose.runtime.saveable.rememberSaveable(titel, startOffen) { mutableStateOf(!aufklappbar || startOffen) }
    val drehung by androidx.compose.animation.core.animateFloatAsState(if (offen) 180f else 0f, label = "pfeil")
    Column(Modifier.fillMaxWidth().glas(f)) {
        Row(
            Modifier.fillMaxWidth().then(if (aufklappbar) Modifier.antippen { offen = !offen } else Modifier).padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(titel, Modifier.weight(1f), color = f.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            kopf?.invoke()
            if (aufklappbar) Icon(Icons.Rounded.KeyboardArrowDown, if (offen) "Zuklappen" else "Aufklappen", Modifier.size(26.dp).graphicsLayer { rotationZ = drehung }, tint = f.textLeise)
        }
        AnimatedVisibility(offen, enter = androidx.compose.animation.expandVertically() + fadeIn(), exit = androidx.compose.animation.shrinkVertically() + fadeOut()) {
            Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 18.dp), content = inhalt)
        }
    }
}

@Composable
fun Abschnitt(titel: String, modifier: Modifier = Modifier) {
    Text(titel.uppercase(), modifier.padding(start = 6.dp, top = 6.dp, bottom = 2.dp), color = LocalFarben.current.textSchwach, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
}

/** Hauptknopf (plastisch, gefüllt) oder Nebenknopf (Glas). */
@Composable
fun Knopf(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, haupt: Boolean = true, farbe: Color? = null, unterdruecken: (() -> Boolean)? = null, zeilen: Int = 1, aktion: () -> Unit) {
    val f = LocalFarben.current
    val c = farbe ?: f.primaer
    val grund = if (haupt) Modifier.knopf3d(c, if (farbe == null) f.tertiaer else c.copy(alpha = 0.8f), 16.dp, f.dunkel) else Modifier.glas(f, 16.dp, erhoeht = 0.5f)
    Row(
        // Mindesthöhe statt fester Höhe: Bei großer Schrift wächst der Knopf mit, statt dass Text und Nachbarn überlappen.
        modifier.heightIn(min = 48.dp).then(grund).antippen(unterdruecken = unterdruecken, aktion = aktion).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = if (haupt) f.aufPrimaer else c, modifier = Modifier.padding(end = 8.dp).size(18.dp))
        Text(text, color = if (haupt) f.aufPrimaer else f.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = zeilen, overflow = TextOverflow.Ellipsis,
            textAlign = if (zeilen > 1) androidx.compose.ui.text.style.TextAlign.Center else null)
    }
}

/** Eingabefeld. Mit [geheim] ist der Inhalt verdeckt; das Auge rechts zeigt ihn. */
@Composable
fun Eingabe(
    wert: String,
    beiAenderung: (String) -> Unit,
    platzhalter: String,
    modifier: Modifier = Modifier,
    geheim: Boolean = false,
    einzeilig: Boolean = true,
    senden: (() -> Unit)? = null,
    tastatur: androidx.compose.ui.text.input.KeyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
) {
    val f = LocalFarben.current
    var sichtbar by remember { mutableStateOf(false) }
    Row(modifier.glas(f, 16.dp, erhoeht = 0.3f, fuellung = f.flaecheStark).padding(start = 16.dp, end = if (geheim) 6.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
            if (wert.isEmpty()) Text(platzhalter, color = f.textSchwach, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                wert, beiAenderung, Modifier.fillMaxWidth(),
                textStyle = TextStyle(color = f.text, fontSize = 16.sp),
                cursorBrush = SolidColor(f.primaer),
                singleLine = einzeilig,
                maxLines = if (einzeilig) 1 else 5,
                visualTransformation = if (geheim && !sichtbar && wert.isNotEmpty()) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = tastatur, imeAction = if (senden != null) ImeAction.Send else ImeAction.Default),
                keyboardActions = KeyboardActions(onSend = { senden?.invoke() }),
            )
        }
        if (geheim) Box(Modifier.size(40.dp).antippen(haptik = false) { sichtbar = !sichtbar }, contentAlignment = Alignment.Center) {
            Icon(if (sichtbar) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (sichtbar) "Verbergen" else "Anzeigen", tint = f.textLeise, modifier = Modifier.size(20.dp))
        }
    }
}

/** Uhrzeit oder Datum eines Protokolleintrags, kurz. */
fun zeitKurz(millis: Long): String {
    val zeit = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault())
    val heute = java.time.LocalDate.now()
    val muster = if (zeit.toLocalDate() == heute) "HH:mm" else "d. MMM, HH:mm"
    return zeit.format(java.time.format.DateTimeFormatter.ofPattern(muster, java.util.Locale.GERMAN))
}
