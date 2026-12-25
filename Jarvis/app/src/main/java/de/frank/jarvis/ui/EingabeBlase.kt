package de.frank.jarvis.ui

import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import android.graphics.BitmapFactory
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.alpha
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DesktopMac
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import de.frank.jarvis.auth.CodexModel
import de.frank.jarvis.data.Anhang
import de.frank.jarvis.faehigkeit.AnthropicGuthabenFaehigkeit
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.antippen
import de.frank.jarvis.ui.theme.glas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.withContext

/** Das Orange der Live-Blase (wie in der ChatGPT-App). */
val LIVE_ORANGE = Color(0xFFF0876A)

/**
 * Ein Plugin (Skill) für das Plus-Menü und Einstellungen → Fähigkeiten. Mit [start] ist es ein eigener Arbeitsablauf, der nur auf
 * ausdrücklichen Aufruf öffnet; ohne [start] wird es für die nächste Frage an- und abgewählt.
 */
data class Plugin(val id: String, val titel: String, val beschreibung: String, val start: ((AppViewModel) -> Unit)? = null)

object Plugins {
    val alle: List<Plugin> = listOf(
        Plugin(
            "cad-skill", "Drucker-Skill",
            "Teile für den 3D-Druck: Fotos in Serie aufnehmen, Beschreibung einsprechen, abschicken. Der CAD Skill im CLI konstruiert und bereitet PrusaSlicer vor; das 3D-Modell kommt mit den Maßen A, B, C … zurück, die Werte gleichen sich mit seiner Seite ab.",
        ) { it.fotosZuCadStarten() },
    )
}

/**
 * Die Eingabeblase wie in der ChatGPT-App: oben das Textfeld („Mit Jarvis arbeiten“, die Tastatur kommt nur über den
 * Tastaturbutton oder beim Hineintippen), darunter Plus-Menü, Modell und Aufwand, das Diktier-Mikrofon und rechts die orange Live-Blase,
 * die zum Senden-Pfeil wird, sobald Text oder ein Anhang da ist. Die Live-Blase startet den Live-Modus (Gesprächsschleife wie nach „Hey Jarvis“).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EingabeBlase(vm: AppViewModel, modifier: Modifier = Modifier, platzOben: Dp = 0.dp) {
    val f = LocalFarben.current
    var plusOffen by remember { mutableStateOf(false) }
    var pluginsOffen by remember { mutableStateOf(false) }
    var modellOffen by remember { mutableStateOf(false) }
    val modell = vm.einstellungen.modell
    // Kein Abfragen im Leerlauf: Hier nur der gespeicherte Stand; frisch geholt wird beim Start und Ende einer Aufgabe.
    LaunchedEffect(vm, modell.istAnthropic) {
        if (modell.istAnthropic) vm.anthropicGuthabenZeigen()
    }
    LaunchedEffect(vm) { vm.anthropicConsoleLesen() }
    val konsole by AnthropicGuthabenFaehigkeit.verbunden.collectAsState()
    var konsoleAnmelden by remember { mutableStateOf(false) }
    if (konsoleAnmelden) ConsoleAnmeldung(onFertig = { konsoleAnmelden = false; vm.anthropicConsoleAnmeldungPruefen() })
    val guthabenStand = if (modell.istAnthropic) vm.anthropicGuthaben?.takeIf { it.hinweis == null } else null
    val guthabenUsd = guthabenStand?.restUsd
    // Unter 5 € (EZB-Tageskurs aus der Guthaben-Abfrage) rot, sonst grün; ohne Kurs bleibt es grün.
    val guthabenKnapp = guthabenUsd != null && guthabenStand?.kurs?.let { guthabenUsd * it < 5.0 } == true
    // Das Guthaben steht eine Schriftstufe kleiner und fett vor dem Modellnamen, getrennt durch „ · “.
    fun mitGuthaben(name: String) = buildAnnotatedString {
        if (guthabenUsd != null) {
            val stil = SpanStyle(color = if (guthabenKnapp) f.gefahr else f.erfolg, fontWeight = FontWeight.Bold, fontSize = 0.87.em)
            withStyle(stil) { append("(${AnthropicGuthabenFaehigkeit.betrag(guthabenUsd)} $") }
            // Was die letzte Aufgabe gekostet hat, als roter Abzug direkt hinter dem Guthaben; ohne Abzug kein „−0,00 $“.
            vm.anthropicKosten?.takeIf { it > 0.0 }?.let { k ->
                withStyle(stil.copy(color = f.gefahr)) { append(" −${AnthropicGuthabenFaehigkeit.betrag(k)} $") }
            }
            withStyle(stil) { append(")") }
            append(" · ")
        }
        append(name)
    }

    // Über sich lässt die Blase [platzOben] frei (den verdichteten Symbolstapel), aber nie weniger als ihre festen Teile brauchen:
    // Rand, Konsolenwarnung, Anhänge, Knopfzeile und eine Zeile Text. Darüber hinaus wird nur das Textfeld kürzer und scrollt in sich.
    val blaseMindest = 12.dp + (if (konsole == false) 56.dp else 0.dp) + (if (vm.anhaenge.isNotEmpty()) 76.dp else 0.dp) +
        (if (vm.eingabeKompakt) 56.dp else 102.dp)
    // Bearbeiten mit offener Tastatur: Die Blase darf dann den Platz des Symbolstapels mitnehmen (der Stapel blendet sich aus),
    // und das Textfeld wächst auf alles, was über der Tastatur frei ist. Vorher blieben bei langem Diktat nur ein bis zwei Zeilen.
    var feldFokus by remember { mutableStateOf(false) }
    val imeRand = androidx.compose.foundation.layout.WindowInsets.ime
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    // Nur der Wechsel offen/zu zählt, nicht jedes Bild der Tastatur-Animation.
    val tastaturOffen by remember(imeRand, dichte) { androidx.compose.runtime.derivedStateOf { imeRand.getBottom(dichte) > 0 } }
    // Eingeklappt gibt es kein Textfeld: ein beim Verschwinden nicht mehr gemeldeter Fokus gilt dann nicht.
    LaunchedEffect(vm.eingabeKompakt) { if (vm.eingabeKompakt) feldFokus = false }
    // Vergrößert (Zwei-Pfeile-Symbol im Textfeld, wie in der ChatGPT-App): Die Blase nimmt die ganze Höhe, das Textfeld füllt sie.
    // Nach dem Senden, beim Leeren und beim Einklappen wieder normal.
    var vergroessert by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(vm.entwurf.isEmpty(), vm.eingabeKompakt) { if (vm.entwurf.isEmpty() || vm.eingabeKompakt) vergroessert = false }
    // Schon im selben Bild wieder normal, wenn der Entwurf leer ist (nach dem Senden kein kurzes Vollbild ohne Text).
    val gross = vergroessert && vm.entwurf.isNotEmpty() && !vm.eingabeKompakt
    // Zurück-Geste verkleinert zuerst das Feld, statt die Seite zu verlassen (wie in der ChatGPT-App).
    androidx.activity.compose.BackHandler(enabled = gross) { vergroessert = false }
    val bearbeitet = (feldFokus && tastaturOffen && !vm.eingabeKompakt) || gross
    SideEffect { EingabeLage.bearbeitet = bearbeitet }
    DisposableEffect(Unit) { onDispose { EingabeLage.bearbeitet = false } }
    val platz = if (bearbeitet) 0.dp else platzOben
    val begrenzt = Modifier.layout { messbar, c ->
        val max = if (!c.hasBoundedHeight || platz <= 0.dp) c.maxHeight
        else (c.maxHeight - platz.roundToPx()).coerceAtLeast(blaseMindest.roundToPx()).coerceIn(c.minHeight, c.maxHeight)
        val p = messbar.measure(c.copy(maxHeight = max))
        layout(p.width, p.height) { p.place(0, 0) }
    }
    Column(modifier.then(begrenzt).then(if (gross) Modifier.fillMaxHeight() else Modifier).fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).glas(f, 28.dp, erhoeht = 0.8f, fuellung = f.flaecheStark)) {
        if (konsole == false) KonsolenWarnung(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp)) { konsoleAnmelden = true }

        if (vm.anhaenge.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                vm.anhaenge.forEach { a ->
                    Box {
                        AnhangKachel(a, 64.dp)
                        Box(Modifier.align(Alignment.TopEnd).padding(2.dp).size(20.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).antippen { vm.anhangWeg(a) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Close, "Anhang entfernen", tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }

        // Kompakt: nur die untere Zeile. Aufklappen per Tipp auf den freien Platz oder von selbst, sobald Text im Entwurf steht;
        // ein Anhang ändert nur die Anhangsliste (der Senden-Pfeil erscheint), die Blase bleibt eingeklappt.
        val kompakt = vm.eingabeKompakt

        // Oben: das Textfeld. Kein automatischer Fokus, damit die Tastatur erst beim Hineintippen oder über das
        // Tastatursymbol kommt. Eigener Feldzustand, damit der Cursor nach Vorspann und Diktat am Ende steht.
        var feld by remember { mutableStateOf(TextFieldValue(vm.entwurf, TextRange(vm.entwurf.length))) }
        // Von außen geändert (Vorspann, Diktat, nach dem Senden geleert): dann der neue Text mit dem Cursor am Ende.
        val wert = if (feld.text == vm.entwurf) feld else TextFieldValue(vm.entwurf, TextRange(vm.entwurf.length))
        LaunchedEffect(vm.entwurf) { if (feld.text != vm.entwurf) feld = TextFieldValue(vm.entwurf, TextRange(vm.entwurf.length)) }
        val fokus = remember { FocusRequester() }
        val tastatur = LocalSoftwareKeyboardController.current
        // Nur vom Tastaturbutton gesetzt: fokussiert das Feld einmal (Cursor am Ende) und setzt sich zurück.
        var tastaturWunsch by remember { mutableStateOf(false) }
        LaunchedEffect(tastaturWunsch) {
            if (!tastaturWunsch) return@LaunchedEffect
            // Erst am Ende zurücksetzen: Der Wert ist der Schlüssel dieses Effekts, früher zurückgesetzt bräche er sich beim Warten selbst ab.
            try {
                // Eingeklappt gibt es kein Feld zum Fokussieren.
                if (vm.eingabeKompakt) return@LaunchedEffect
                // Das Feld erscheint nach dem Aufklappen erst im nächsten Bild: einige Male versuchen, die Tastatur erst nach Erfolg.
                repeat(10) {
                    delay(80)
                    if (runCatching { fokus.requestFocus() }.isSuccess) { tastatur?.show(); return@LaunchedEffect }
                }
            } finally { tastaturWunsch = false }
        }
        val fokusVerwalter = LocalFocusManager.current
        LaunchedEffect(vm.tastaturWeg) {
            if (vm.tastaturWeg == 0) return@LaunchedEffect
            fokusVerwalter.clearFocus()
            tastatur?.hide()
        }
        val platzhalter = when {
            vm.nimmtAuf || (vm.mitnahmeHier && vm.mitnahme?.laeuft == true) -> "Ich höre zu …"
            vm.schreibtMit -> "Schreibe mit …"
            else -> "Mit Jarvis arbeiten"
        }
        // Rechts oben ein fester Platz: mit Text der Papierkorb (leert die ganze Blase), gleich danach „Rückgängig“.
        // Immer gleich breit und hoch, damit die Blase beim ersten Zeichen und beim Leeren nicht springt.
        val leerbar = vm.entwurf.isNotBlank() && !vm.nimmtAuf && !vm.schreibtMit
        // Ist die Blase begrenzt (siehe blaseMindest), wird nur das Textfeld kürzer und scrollt in sich; Anhänge und die
        // Knopfzeile werden zuerst gemessen und bleiben ganz.
        // Ab vier Zeilen erscheint unten rechts im Feld das Zwei-Pfeile-Symbol zum Vergrößern und Verkleinern.
        var zeilen by remember { mutableStateOf(0) }
        if (!kompakt) Box(Modifier.weight(1f, fill = gross).fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 4.dp)) {
            // Mit Symbol mindestens zwei Knopfhöhen hoch: Papierkorb (oben) und Vergrößern (unten) überlappen nie, auch wenn die Blase eng ist.
            val mitSymbol = gross || zeilen >= 4
            Box(Modifier.fillMaxWidth().then(if (gross) Modifier.fillMaxHeight() else Modifier)
                .then(if (mitSymbol) Modifier.heightIn(min = 72.dp) else Modifier).padding(top = 10.dp, end = 40.dp)) {
                if (vm.entwurf.isEmpty()) Text(platzhalter, color = f.textLeise.copy(alpha = 0.7f), fontSize = 17.sp)
                BasicTextField(
                    // Verschwindet das Feld mit Fokus, meldet Compose noch einmal seinen letzten Stand. Nach dem Senden wäre das
                    // der schon abgeschickte Text: Solche Meldungen dürfen den Entwurf nicht zurückschreiben.
                    wert, { if (EingabeFeld.meldungGilt(vm.eingabeKompakt, feld.text, vm.entwurf, it.text)) { feld = it; vm.entwurf = it.text } },
                    Modifier.fillMaxWidth().then(if (gross) Modifier.fillMaxHeight() else Modifier)
                        .heightIn(min = 24.dp, max = if (bearbeitet) Dp.Infinity else 160.dp).focusRequester(fokus).onFocusChanged { feldFokus = it.isFocused },
                    onTextLayout = { zeilen = it.lineCount },
                    textStyle = TextStyle(color = f.text, fontSize = 17.sp, lineHeight = 23.sp),
                    cursorBrush = SolidColor(LIVE_ORANGE),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    maxLines = if (bearbeitet) Int.MAX_VALUE else 6,
                )
            }
            if (mitSymbol) Box(Modifier.align(Alignment.BottomEnd).size(36.dp).clip(CircleShape).antippen { vergroessert = !gross },
                contentAlignment = Alignment.Center) {
                Icon(if (gross) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull, if (gross) "Eingabefeld verkleinern" else "Eingabefeld vergrößern",
                    tint = f.textLeise, modifier = Modifier.size(20.dp))
            }
            Box(Modifier.align(Alignment.TopEnd).size(36.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
                when {
                    leerbar -> Box(Modifier.size(36.dp).antippen { vm.entwurfLeeren() }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Delete, "Text löschen", tint = f.textLeise, modifier = Modifier.size(22.dp))
                    }
                    vm.entwurf.isEmpty() && vm.leerenRueckgaengig -> Box(Modifier.size(36.dp).antippen { vm.entwurfZurueck() }, contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, "Gelöschten Text zurückholen", tint = f.primaer, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }

        // Unten: Plus links, rechts Modell, Mikrofon und die Live- bzw. Senden-Blase.
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 10.dp, top = if (kompakt) 6.dp else 4.dp, bottom = if (kompakt) 6.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).antippen { plusOffen = true }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Add, "Anhängen", tint = f.text, modifier = Modifier.size(28.dp))
            }
            if (vm.aktivePlugins.isNotEmpty()) Text("${vm.aktivePlugins.size} Plugin" + if (vm.aktivePlugins.size > 1) "s" else "", color = f.primaer, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
            // Der freie Platz zwischen Plus und Modell schaltet um: kompakt → Textfeld ohne Tastatur, groß → wieder kompakt; mit Text bleibt sie groß und nimmt nur eine offene Tastatur weg.
            Box(Modifier.weight(1f).heightIn(min = 44.dp).antippen {
                when {
                    kompakt -> vm.eingabeKompakt = false
                    vm.entwurf.isBlank() -> { tastatur?.hide(); vm.eingabeKompakt = true }
                    feldFokus -> { tastatur?.hide(); fokusVerwalter.clearFocus() }
                }
            }, contentAlignment = Alignment.CenterEnd) {
            // Eingeklappt oder mit Text ist kein Platzhalter zu sehen: Aufnahme und Mitschrift stehen dann statt des Modells im freien Platz.
            // Nur fürs Diktier-Mikrofon; Hey Jarvis und der Gesprächsmodus lassen die Modellwahl stehen.
            val feldDiktat = (vm.nimmtAuf && vm.diktatInsFeld) || (vm.schreibtMit && vm.feldMitschrift)
            if (feldDiktat && (kompakt || vm.entwurf.isNotEmpty())) Text(
                if (vm.nimmtAuf) "Ich höre zu …" else "Schreibe mit …",
                color = if (vm.nimmtAuf) f.gefahr else f.primaer, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                modifier = Modifier.padding(horizontal = 8.dp),
            ) else
            // Rechtsbündig im freien Platz, aber begrenzt: zu langer Text kürzt den Modellnamen, statt Mikrofon und Senden hinauszuschieben.
            Row(Modifier.wrapContentWidth(Alignment.End).clip(RoundedCornerShape(12.dp)).antippen { modellOffen = true }.padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Text(mitGuthaben(kurzName(modell)), color = f.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(" " + vm.einstellungen.denkstufe.titel(vm.einstellungen.modell), color = f.text, fontSize = 15.sp, maxLines = 1)
            }
            }
            Spacer(Modifier.width(4.dp))
            // Frank spricht fast alles ein: Die Tastatur kommt nie von selbst, nur über diesen Knopf zwischen Modell und Mikrofon; nochmal tippen schließt sie.
            TastaturKnopf(kompakt, vm.tastaturWeg, oeffnen = { vm.eingabeKompakt = false; tastaturWunsch = true }, schliessen = { tastatur?.hide(); fokusVerwalter.clearFocus() })
            // Diktier-Mikrofon: rot, solange es aufnimmt; der Text kommt danach ins Feld. Auch rot für die mitgenommene Aufnahme dieser Session.
            val mitnahmeLaeuft = vm.mitnahmeHier && vm.mitnahme?.laeuft == true
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(if (vm.nimmtAuf || mitnahmeLaeuft) f.gefahr else Color.Transparent).antippen { vm.diktatTippen() },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    vm.schreibtMit || (vm.mitnahmeHier && vm.mitnahme?.schreibt == true) -> Kern(26.dp, f.primaer, aktiv = true)
                    vm.nimmtAuf || mitnahmeLaeuft -> Icon(Icons.Rounded.Stop, "Aufnahme beenden", tint = Color.White, modifier = Modifier.size(22.dp))
                    else -> Icon(Icons.Rounded.Mic, "Diktieren", tint = f.text, modifier = Modifier.size(26.dp))
                }
            }
            Spacer(Modifier.width(6.dp))
            val sendbar = vm.entwurf.isNotBlank() || vm.anhaenge.isNotEmpty()
            // Symbol in der deckenden Grundfarbe: flaecheStark ist im dunklen Design fast durchsichtig, der Pfeil
            // verschwand dann im hellen Kreis.
            when {
                vm.denkt -> RundBlase(f.text, Icons.Rounded.Stop, "Abbrechen", f.hgOben) { vm.abbrechen() }
                sendbar -> RundBlase(f.text, Icons.Rounded.ArrowUpward, "Senden", f.hgOben) { vm.entwurfSenden() }
                // Live-Knopf: startet die Gesprächsschleife (wie „Hey Jarvis“ in der App); läuft sie, beendet ein Tipp sie.
                else -> Box(Modifier.size(48.dp).clip(CircleShape).background(LIVE_ORANGE).antippen { vm.liveTippen() }
                    .semantics { contentDescription = if (vm.sprachmodusAktiv) "Live-Modus beenden" else "Live-Modus starten" }, contentAlignment = Alignment.Center) {
                    Wellen(Color.White, Modifier.size(24.dp), bewegt = vm.sprachmodusAktiv)
                }
            }
        }
    }

    if (plusOffen) ModalBottomSheet(onDismissRequest = { plusOffen = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = menueFlaeche(f)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            MenueZeile(Icons.Rounded.PhotoCamera, "Kamera") { plusOffen = false; vm.kameraEinzeln() }
            MenueZeile(Icons.Rounded.PhotoLibrary, "Fotos") { plusOffen = false; vm.fotosAnfragen() }
            MenueZeile(Icons.Rounded.VideoLibrary, "Video") { plusOffen = false; vm.videoAnfragen() }
            MenueZeile(Icons.Rounded.Folder, "Dateien") { plusOffen = false; vm.dateienAnfragen() }
            if (vm.nachtragMoeglich) {
                // Im Programmiergespräch: etwa einen Zentimeter neben „Programmierer“ der Knopf „+ Nachtrag“; er setzt „Nachtrag:“ vor den Text.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.antippen { plusOffen = false; vm.programmiererTippen() }.padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Code, null, tint = if (vm.programmiererLeuchtet) f.erfolg else f.text, modifier = Modifier.size(26.dp))
                        Text("Programmierer", color = f.text, fontSize = 18.sp, modifier = Modifier.padding(start = 20.dp))
                    }
                    Spacer(Modifier.width(24.dp))
                    Row(Modifier.clip(RoundedCornerShape(18.dp)).background(f.flaeche).antippen { plusOffen = false; vm.nachtragEinsetzen() }
                        .padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Add, null, tint = if (vm.nachtragAktiv) f.erfolg else f.primaer, modifier = Modifier.size(22.dp))
                        Text("Nachtrag", color = f.text, fontSize = 18.sp, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
                    }
                }
            } else MenueZeile(Icons.Rounded.Code, "Programmierer", farbe = if (vm.programmiererLeuchtet) f.erfolg else null) { plusOffen = false; vm.programmiererTippen() }
            MenueZeile(Icons.Rounded.Extension, "Plugins") { plusOffen = false; pluginsOffen = true }
        }
    }

    if (pluginsOffen) ModalBottomSheet(onDismissRequest = { pluginsOffen = false }, containerColor = menueFlaeche(f)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Text("Plugins", color = f.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            if (Plugins.alle.isEmpty()) Text("Noch keine Plugins.", color = f.textLeise, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
            Plugins.alle.forEach { p ->
                val an = p.id in vm.aktivePlugins
                Row(Modifier.fillMaxWidth().padding(top = 10.dp).antippen {
                    val start = p.start
                    if (start != null) { pluginsOffen = false; start(vm) } else if (an) vm.aktivePlugins.remove(p.id) else vm.aktivePlugins.add(p.id)
                }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.titel, color = f.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(p.beschreibung, color = f.textLeise, fontSize = 13.sp)
                        if (p.start != null && vm.anhaenge.any { it.istBild }) Text("Übernimmt die angehängten Fotos (${vm.anhaenge.count { it.istBild }}).", color = f.primaer, fontSize = 13.sp)
                    }
                    if (an) Icon(Icons.Rounded.Check, null, tint = f.primaer)
                }
            }
        }
    }

    if (modellOffen) ModalBottomSheet(onDismissRequest = { modellOffen = false }, containerColor = menueFlaeche(f)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Text("Modell", color = f.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            // Je Anbieter eine Gruppe: OpenAI über das ChatGPT-Konto, Anthropic über den eigenen API-Schlüssel.
            de.frank.jarvis.auth.KiAnbieter.entries.forEach { anbieter ->
            Text(anbieter.label + if (anbieter == de.frank.jarvis.auth.KiAnbieter.ANTHROPIC && !vm.anthropicVerbunden) " · Schlüssel fehlt" else "",
                color = f.textLeise, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp, start = 4.dp))
            CodexModel.von(anbieter).forEach { m ->
                val aktiv = m == vm.einstellungen.modell
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).antippen { vm.setzeModell(m) }.padding(vertical = 12.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (aktiv) mitGuthaben(m.label) else AnnotatedString(m.label), color = f.text, fontSize = 17.sp, fontWeight = if (aktiv) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                    if (aktiv) Icon(Icons.Rounded.Check, null, tint = f.primaer)
                }
            }
            }
            Text("Aufwand", color = f.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
            vm.einstellungen.modell.supportedEfforts.forEach { st ->
                val aktiv = st == vm.einstellungen.denkstufe
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).antippen { vm.setzeDenkstufe(st); modellOffen = false }.padding(vertical = 12.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(st.titel(vm.einstellungen.modell), color = f.text, fontSize = 17.sp, fontWeight = if (aktiv) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                    if (aktiv) Icon(Icons.Rounded.Check, null, tint = f.primaer)
                }
            }
        }
    }
}

/**
 * Öffnet und schließt die Tastatur. Offen heißt: Sie meldet einen Abstand unten, oder der Knopf hat sie geöffnet (eine schwebende Tastatur
 * meldet keinen). Mit der Zurück-Geste geschlossen, beim Einklappen oder per [weg] gilt sie wieder als zu, damit ein einziger Tipp sie holt.
 * Eigenes Composable, damit nicht bei jedem Animationsbild der Tastatur die ganze Eingabeblase neu zusammengesetzt wird.
 */
@Composable
private fun TastaturKnopf(kompakt: Boolean, weg: Int, oeffnen: () -> Unit, schliessen: () -> Unit) {
    val f = LocalFarben.current
    val imeDa = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var geoeffnet by remember { mutableStateOf(false) }
    var warDa by remember { mutableStateOf(false) }
    LaunchedEffect(imeDa) { if (imeDa) warDa = true else if (warDa) { warDa = false; geoeffnet = false } }
    LaunchedEffect(kompakt) { if (kompakt) geoeffnet = false }
    LaunchedEffect(weg) { geoeffnet = false }
    val offen = imeDa || geoeffnet
    Box(Modifier.size(40.dp).clip(CircleShape).antippen { geoeffnet = !offen; if (offen) schliessen() else oeffnen() }, contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Keyboard, if (offen) "Tastatur schließen" else "Tastatur öffnen", tint = if (offen) f.primaer else f.text, modifier = Modifier.size(22.dp))
    }
}

/** Größe der schwebenden Symbole und ihr Abstand untereinander; unter dem Stapel bleibt eine freie Bubble Platz. */
private val SCHWEBE_GROESSE = 40.dp
private val SCHWEBE_ABSTAND = 8.dp
/** Ein freier Platz in Symbolgröße zwischen den übrigen Symbolen und Fernwartung/Nachtrag/Programmierer. */
private val SCHWEBE_FREIPLATZ = SCHWEBE_GROESSE + SCHWEBE_ABSTAND
private val SCHWEBE_LUECKE = SCHWEBE_FREIPLATZ + SCHWEBE_ABSTAND

/** Die Symbole stehen etwa 1,6 mm (10 dp) rechts von der Mitte der orangen Live-Kugel, näher am Daumen. */
private val SCHWEBE_VERSATZ = 10.dp

/** Rechter Abstand der Symbole: Mitte der orangen Live-Kugel (12 Rand + 10 Innenabstand + 24 halbe Kugel), um [SCHWEBE_VERSATZ] nach rechts. */
val SCHWEBE_RECHTS = 46.dp - SCHWEBE_GROESSE / 2 - SCHWEBE_VERSATZ

/** Rechter Rand der Gesprächsliste: unverändert bis zur alten linken Kante der Symbolspalte und etwa ein Millimeter Luft (1 mm ≈ 6 dp). */
val SCHWEBE_FREI_RECHTS = SCHWEBE_RECHTS + SCHWEBE_VERSATZ + SCHWEBE_GROESSE + 6.dp

/**
 * Höhe des ganzen Stapels, damit die Liste darüber genug Luft bekommt. [stufe] verdichtet ihn bei wenig Platz:
 * 0 = voll, 1 = ohne den freien Platz, 2 = nur Neue Session, Nachtrag, Programmierer und Pfeil.
 */
fun schwebeHoehe(nachtrag: Boolean, papierkorb: Boolean = false, stufe: Int = 0): androidx.compose.ui.unit.Dp {
    // Hell/Dunkel, Neue Session, Fernwartung, Programmierer, dazu Nachtrag und Papierkorb, wenn sichtbar,
    // und der freie Platz zwischen den übrigen Symbolen und den Programmier-Symbolen.
    val anzahl = (if (stufe >= 2) 2 else 4 + (if (papierkorb) 1 else 0)) + (if (nachtrag) 1 else 0)
    return SCHWEBE_GROESSE * anzahl + SCHWEBE_ABSTAND * (anzahl - 1) + (if (stufe >= 1) 0.dp else SCHWEBE_FREIPLATZ) + SCHWEBE_LUECKE
}

/** Abstand des Stapels zur Eingabeblase (StartBildschirm). */
val SCHWEBE_UNTEN = 2.dp

/** Das Gesprächsende steht so weit über der Unterkante des Programmier-Symbols: Eine Textzeile (etwa 21 dp) sitzt dann mittig daneben. */
val TEXTENDE_UEBER_SYMBOL = 8.dp

/**
 * Rückfall, bis die Lage des Programmier-Symbols gemessen ist (StartBildschirm misst sie): sein Abstand zur Unterkante der
 * Liste (Abstand unten, Pfeil, zwei Zwischenräume) plus [TEXTENDE_UEBER_SYMBOL].
 */
val TEXTENDE_UNTEN = SCHWEBE_UNTEN + SCHWEBE_ABSTAND * 2 + SCHWEBE_GROESSE + TEXTENDE_UEBER_SYMBOL

/** Abstand zwischen den Einträgen der Gesprächsliste. */
val LISTEN_ABSTAND = 10.dp

/** Ob der Papierkorb „Gespräch löschen“ im Stapel steht; eine Quelle für Stapel, Höhe und Stufe. */
val AppViewModel.gespraechLoeschbar: Boolean get() = gespraech.isNotEmpty() || sitzungId != null

/** Bearbeitet Frank gerade den Text der Eingabeblase mit offener Tastatur? Dann weicht der Symbolstapel. */
object EingabeLage { var bearbeitet by mutableStateOf(false) }

/**
 * Platz, den die Eingabeblase über sich freilässt, auch bei sehr langem Text: der verdichtete Stapel (Neue Session, Nachtrag,
 * Programmierer, Pfeil), eingeklappt nur der Pfeil.
 */
fun schwebeMindest(vm: AppViewModel): Dp = when {
    vm.schweberEingeklappt -> SCHWEBE_LUECKE + SCHWEBE_UNTEN
    else -> schwebeHoehe(vm.nachtragMoeglich, stufe = 2) + SCHWEBE_UNTEN
}

/** Die dichteste Stufe, bei der der Stapel ganz in [verfuegbar] passt (0, solange die Höhe noch nicht gemessen ist). */
fun schwebeStufe(verfuegbar: androidx.compose.ui.unit.Dp, nachtrag: Boolean, papierkorb: Boolean): Int {
    if (verfuegbar <= 0.dp) return 0
    return (0..1).firstOrNull { schwebeHoehe(nachtrag, papierkorb, it) + SCHWEBE_UNTEN <= verfuegbar } ?: 2
}

/**
 * Frei schwebend rechts über der Eingabeblase, auf der Linie der orangen Kugel, im selben Abstand untereinander:
 * oben Hell/Dunkel, darunter der Papierkorb „Gespräch löschen“ und „Neue Session“, dann ein freier Platz, darunter die Fernwartung, darunter, nur im Programmiergespräch, ein Plus
 * (wie Plus → „+ Nachtrag“) und als letztes das Programmier-Symbol (wie Plus → „Programmierer“). Darunter bis zur Eingabeblase
 * eine freie Bubble Platz mit dem Klapp-Pfeil. Ohne Blase, nur ein kleiner,
 * leicht schimmernder, durchscheinender Grund.
 */
@Composable
fun ProgrammierSchweber(
    vm: AppViewModel, modifier: Modifier = Modifier, stufe: Int = 0,
    // Lage im Fenster (Pixel ab oben) für das Gesprächsende: Unterkante des Programmier-Symbols und Oberkante der offenen Auswahl (-1 = keine).
    symbolUnten: (Float) -> Unit = {}, auswahlOben: (Float) -> Unit = {},
) {
    val f = LocalFarben.current
    // Nur die frische Frage zum gerade abgeschickten Auftrag (siehe ProgrammierFaehigkeit.frischeWahlen), und solange Frank nicht
    // schon den nächsten Entwurf schreibt. Alte, liegengebliebene Wahlen zeigen unten keine Knöpfe.
    val stand by de.frank.jarvis.faehigkeit.ProgrammierFaehigkeit.wahlStand.collectAsState()
    val frisch by de.frank.jarvis.faehigkeit.ProgrammierFaehigkeit.frischeWahlen.collectAsState()
    val karte = if (vm.entwurf.isNotBlank()) null else vm.gespraech.lastOrNull { n ->
        n.art == de.frank.jarvis.faehigkeit.ProgrammierChat.ART_MODELLWAHL &&
            de.frank.jarvis.data.Gespraeche.wahlId(n.kontext).let { id -> id in frisch && stand[id] == de.frank.jarvis.faehigkeit.ProgrammierFaehigkeit.WAHL_OFFEN }
    }
    // Kommt eine Karte zu einem laufenden Auftrag, darf die offene Modellwahl ihre Knöpfe nicht verdecken.
    LaunchedEffect(karte?.kontext) { if (karte != null) vm.programmierVorwahlSchliessen() }
    val auswahlDa = karte != null || vm.programmierVorwahlOffen
    LaunchedEffect(auswahlDa) { if (!auswahlDa) auswahlOben(-1f) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { auswahlOben(-1f) } }
    val auswahlMessen = Modifier.onGloballyPositioned { if (auswahlDa) auswahlOben(it.positionInRoot().y) }
    Column(modifier, horizontalAlignment = Alignment.End) {
        // Eingeklappt verschwindet der ganze Stapel nach unten in den Pfeil; die Liste behält ihren Abstand, der Chat springt nicht.
        androidx.compose.animation.AnimatedVisibility(
            visible = !vm.schweberEingeklappt,
            enter = androidx.compose.animation.expandVertically(tween(180), expandFrom = Alignment.Bottom) + androidx.compose.animation.fadeIn(tween(180)),
            exit = androidx.compose.animation.shrinkVertically(tween(180), shrinkTowards = Alignment.Bottom) + androidx.compose.animation.fadeOut(tween(140)),
        ) {
        Column(horizontalAlignment = Alignment.End) {
        // Hell → Automatisch (nach der Sonne, gespeichert als „system“) → Dunkel → Hell, ganz oben im Stapel. Das Symbol zeigt den aktuellen Modus.
        // Bei wenig Platz (Stufe 2, siehe schwebeStufe) fallen Hell/Dunkel, Papierkorb und Fernwartung weg, damit
        // Neue Session, Nachtrag und Programmierer immer sichtbar bleiben.
        val voll = stufe < 2
        val modus = vm.einstellungen.modus
        if (voll) {
        SchwebeSymbol(when (modus) { "hell" -> "Hell (weiter zu Automatisch)"; "dunkel" -> "Dunkel (weiter zu Hell)"; else -> "Automatisch (weiter zu Dunkel)" }, false, {
            val neu = when (modus) { "hell" -> "system"; "system" -> "dunkel"; else -> "hell" }
            vm.einstellungen.modus = neu
            vm.meldung = when (neu) { "hell" -> "Hell"; "dunkel" -> "Dunkel"; else -> "Automatisch nach der Sonne" }
        }) {
            Icon(when (modus) { "hell" -> Icons.Rounded.LightMode; "dunkel" -> Icons.Rounded.DarkMode; else -> Icons.Rounded.BrightnessAuto },
                null, tint = f.text.copy(alpha = 0.5f), modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(SCHWEBE_ABSTAND))
        }
        // Aktuelles Gespräch löschen, direkt über „Neue Session“: verschwindet danach auch aus der Gesprächsleiste.
        // Das Ziel wird beim Öffnen festgehalten ("" = noch nicht gespeichert): wechselt das Gespräch inzwischen, wird nichts gelöscht.
        var loeschenZiel by remember { mutableStateOf<String?>(null) }
        if (voll && vm.gespraechLoeschbar) {
            SchwebeSymbol("Gespräch löschen", false, { loeschenZiel = vm.sitzungId.orEmpty() }) {
                Icon(Icons.Rounded.Delete, null, tint = f.text.copy(alpha = 0.5f), modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.height(SCHWEBE_ABSTAND))
        }
        // „Neue Session“: Sprechblase im selben durchscheinenden Schwarz wie der Papierkorb, mit weißem Kreuz. Antippen lässt sie kurz
        // grün aufleuchten; kommt danach etwas in den Entwurf, bleibt sie grün, solange es dort steht.
        val sessionGruen = vm.neueSessionAktiv && (vm.entwurf.isNotEmpty() || vm.anhaenge.isNotEmpty())
        SchwebeSymbol("Neue Session", sessionGruen, { vm.neueSessionTippen() }, blitz = vm.neueSessionBlitz) {
            Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.ChatBubble, null, tint = f.text.copy(alpha = 0.5f), modifier = Modifier.fillMaxSize())
                Icon(Icons.Rounded.Add, null, tint = Color.White, modifier = Modifier.size(17.dp).offset(y = (-2).dp))
            }
        }
        Spacer(Modifier.height(SCHWEBE_ABSTAND))
        loeschenZiel?.let { ziel -> androidx.compose.material3.AlertDialog(
            onDismissRequest = { loeschenZiel = null },
            containerColor = menueFlaeche(f), titleContentColor = f.text, textContentColor = f.text,
            title = { Text("Gespräch löschen?") },
            text = { Text("Möchtest du dieses Gespräch wirklich löschen? Es wird endgültig entfernt und erscheint nicht mehr unter Gespräche.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    when {
                        ziel != vm.sitzungId.orEmpty() -> vm.meldung = "Das Gespräch hat inzwischen gewechselt. Nichts gelöscht."
                        ziel.isNotEmpty() -> vm.sitzungLoeschen(ziel)
                        else -> vm.neuesGespraech("Gespräch gelöscht", mitnahmeErlaubt = false)
                    }
                    loeschenZiel = null
                }) { Text("Löschen", color = f.gefahr) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { loeschenZiel = null }) { Text("Abbrechen") } },
        ) }
        // Zwischen den übrigen Symbolen und den Programmier-Symbolen (Fernwartung, Nachtrag, Programmierer) bleibt immer genau ein Platz frei,
        // egal ob Papierkorb oder Nachtrag gerade zu sehen sind.
        if (stufe < 1) Spacer(Modifier.height(SCHWEBE_FREIPLATZ))
        // Bei Stufe 2 nur unsichtbar und ohne Platz, nicht entfernt: Ein laufender Start und eine offene Rechnerauswahl bleiben erhalten.
        Column(if (voll) Modifier else Modifier.layout { messbar, c -> messbar.measure(c); layout(0, 0) {} }) {
            FernwartungsSymbol()
            Spacer(Modifier.height(SCHWEBE_ABSTAND))
        }
        if (vm.nachtragMoeglich) {
            SchwebeSymbol("Nachtrag in die laufende Programmier-Sitzung", vm.nachtragAktiv, { vm.nachtragEinsetzen() }) {
                Icon(Icons.Rounded.Add, null, tint = f.text, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.height(SCHWEBE_ABSTAND))
        }
        // Unten in einer Zeile: links die Knöpfe der offenen Auswahl (Opus 5.6 / Sol 6.2, danach CLI oder Review), rechts
        // „Programmierer“, gut mit dem rechten Daumen erreichbar. Die Karte im Chat zeigt nur noch die Frage.
        Row(Modifier.onGloballyPositioned { if (!vm.schweberEingeklappt) symbolUnten(it.positionInRoot().y + it.size.height) }, verticalAlignment = Alignment.CenterVertically) {
            // Eingeklappt verschwinden sie hier sofort; dann stehen sie allein über dem Pfeil (siehe unten), nie doppelt.
            if (!vm.schweberEingeklappt && (karte != null || vm.programmierVorwahlOffen)) {
                // Mehrzeilige Auswahl wächst nach oben, ohne den Symbolstapel zu verschieben.
                Box(Modifier.height(SCHWEBE_GROESSE).wrapContentHeight(Alignment.Bottom, unbounded = true)) { Box(auswahlMessen) { OffeneAuswahl(vm, karte) } }
                Spacer(Modifier.width(8.dp))
            }
            SchwebeSymbol("Neuer Programmierauftrag", vm.programmiererLeuchtet, { vm.programmiererTippen() }) {
                Icon(Icons.Rounded.Code, null, tint = f.text, modifier = Modifier.size(26.dp))
            }
        }
        }
        }
        // Eingeklappt bleibt die Auswahl trotzdem sichtbar und bedienbar, direkt über dem Pfeil. Sie blendet erst ein, wenn der
        // Stapel weggeklappt ist, und verschwindet beim Aufklappen sofort: So stehen die Knöpfe nie doppelt da.
        androidx.compose.animation.AnimatedVisibility(
            visible = vm.schweberEingeklappt && (karte != null || vm.programmierVorwahlOffen),
            enter = androidx.compose.animation.fadeIn(tween(150, delayMillis = 150)),
            exit = androidx.compose.animation.ExitTransition.None,
        ) {
            Box(auswahlMessen) { OffeneAuswahl(vm, karte) }
        }
        // Unter „Programmierer“ in der freien Bubble: Pfeil ohne Kreis und Grund, grau wie der Papierkorb. Nach unten = einklappen,
        // nach oben = wieder aufklappen. Er bleibt an seiner Stelle, die übrigen Symbole stehen ausgeklappt so hoch wie früher.
        Spacer(Modifier.height(SCHWEBE_ABSTAND))
        val drehung by androidx.compose.animation.core.animateFloatAsState(if (vm.schweberEingeklappt) 180f else 0f, tween(180), label = "klappPfeil")
        Box(
            Modifier.size(SCHWEBE_GROESSE).clip(CircleShape)
                .antippen { vm.schweberEingeklappt = !vm.schweberEingeklappt }
                .semantics { contentDescription = if (vm.schweberEingeklappt) "Symbole aufklappen" else "Symbole einklappen" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = f.text.copy(alpha = 0.5f),
                modifier = Modifier.size(30.dp).graphicsLayer { rotationZ = drehung })
        }
        Spacer(Modifier.height(SCHWEBE_ABSTAND))
    }
}

/**
 * Knöpfe der offenen Auswahl (Opus 5.6 / Sol 6.2, danach CLI oder Review). Sie stehen unabhängig vom Einklappen immer da:
 * ausgeklappt links neben „Programmierer“, eingeklappt allein direkt über dem Pfeil.
 */
@Composable
private fun WahlKnoepfe(vm: AppViewModel, karte: Nachricht) {
    val id = de.frank.jarvis.data.Gespraeche.wahlId(karte.kontext)
    AuswahlKnoepfe(wahlOptionen(karte.kontext)) { vm.programmierModell(id, it) }
}

/** Was gerade zur Wahl steht: die Modellwahl des Programmierbuttons (gleiche Reihenfolge wie auf der Karte) oder die Knöpfe der offenen Karte. */
@Composable
private fun OffeneAuswahl(vm: AppViewModel, karte: Nachricht?) {
    val vorwahlModell = vm.programmierVorwahlModell
    val reviewFrage = vm.programmierReviewFrage
    val zielFrage = vm.programmierZielFrage
    if (vm.programmierVorwahlOffen && reviewFrage != null) {
        // Antigravity: Review-Frage vor dem Absenden, nur per Knopf; die Frage steht über den Knöpfen, weil es keine Karte im Chat gibt.
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AuswahlFrage(if (reviewFrage.umfang) de.frank.jarvis.faehigkeit.ProgrammiererVorlage.REVIEW_UMFANG_FRAGE else de.frank.jarvis.faehigkeit.ProgrammiererVorlage.REVIEW_FRAGE)
            AuswahlKnoepfe(if (reviewFrage.umfang) de.frank.jarvis.faehigkeit.ProgrammiererVorlage.REVIEW_UMFANG_OPTIONEN else de.frank.jarvis.faehigkeit.ProgrammiererVorlage.REVIEW_OPTIONEN) { vm.programmierVorwahlReview(it) }
        }
    }
    else if (vm.programmierVorwahlOffen && vorwahlModell != null) AuswahlKnoepfe(de.frank.jarvis.faehigkeit.ProgrammiererVorlage.cliOptionen(vorwahlModell)) { vm.programmierVorwahlCli(vorwahlModell, it) }
    // Nach ausdrücklicher Modellwahl: nur die Rechner, die den Auftrag gerade nehmen (Frank, 25.12.2026).
    else if (vm.programmierVorwahlOffen && zielFrage != null) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AuswahlFrage(if (zielFrage.rechner == null) "Rechner werden geprüft …" else "Auf welchem Rechner?")
        zielFrage.rechner?.let { AuswahlKnoepfe(it) { kennung -> vm.programmierVorwahlZiel(kennung) } }
    }
    // Langer Druck auf einen Modellfavoriten belegt ihn über die OpenLauncher-Auswahl neu (Frank, 24.11.2026).
    else if (vm.programmierVorwahlOffen) AuswahlKnoepfe(vm.vorwahlOptionen, lange = { vm.programmierFavoritAendern(it) }) { vm.programmierVorwahl(it) }
    else karte?.let { WahlKnoepfe(vm, it) }
}

/**
 * Deckender Grund der Einblendungen am Programmierbutton (Frank, 23.11.2026: nie durchsichtig, sonst steht Schrift über Schrift).
 * Im Hellmodus kräftig in der Akzentfarbe mit weißer Schrift, damit er sich vom hellen App-Grund abhebt (Frank, 24.11.2026); dunkel unverändert.
 */
private fun auswahlGrund(f: de.frank.jarvis.ui.theme.Farben) = if (f.dunkel) f.flaeche.compositeOver(f.hgUnten).copy(alpha = 1f) else f.tertiaer
private fun auswahlSchrift(f: de.frank.jarvis.ui.theme.Farben) = if (f.dunkel) f.text else f.aufPrimaer

/** Frage über den Knöpfen, wenn es dazu keine Karte im Chat gibt. */
@Composable
private fun AuswahlFrage(text: String) {
    val f = LocalFarben.current
    Text(text, color = auswahlSchrift(f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.widthIn(max = 240.dp).clip(RoundedCornerShape(12.dp)).background(auswahlGrund(f)).padding(horizontal = 12.dp, vertical = 8.dp))
}

@Composable
private fun AuswahlKnoepfe(optionen: List<Pair<String, String>>, lange: ((String) -> Unit)? = null, aktion: (String) -> Unit) {
    val f = LocalFarben.current
    // Je Zeile höchstens zwei Knöpfe: Vier Modelle passen sonst nicht auf das Frontdisplay. Der erste (Standard) bleibt hervorgehoben.
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        optionen.chunked(2).forEachIndexed { zeile, teil ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                teil.forEachIndexed { i, (wert, label) ->
                    val erster = zeile == 0 && i == 0
                    Box(Modifier.height(SCHWEBE_GROESSE).clip(RoundedCornerShape(SCHWEBE_GROESSE / 2))
                        .background(if (erster) f.text.compositeOver(f.hgUnten) else auswahlGrund(f))
                        .antippen(lange = lange?.takeIf { wert != de.frank.jarvis.faehigkeit.ProgrammiererVorlage.OPENLAUNCHER }?.let { l -> { l(wert) } },
                            langeText = lange?.takeIf { wert != de.frank.jarvis.faehigkeit.ProgrammiererVorlage.OPENLAUNCHER }?.let { "Favorit ändern" }) { aktion(wert) }
                        .padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                        Text(label, color = if (erster) f.hgOben else auswahlSchrift(f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
                    }
                }
            }
        }
    }
}

/** Knöpfe einer Auswahlkarte aus ihrem Kontext (Wert, Beschriftung); ältere Karten ohne „optionen“ sind die Modellwahl. */
internal fun wahlOptionen(kontext: String): List<Pair<String, String>> {
    val liste = runCatching { org.json.JSONObject(kontext).optJSONArray("optionen") }.getOrNull()
    return if (liste == null || liste.length() == 0) de.frank.jarvis.faehigkeit.ProgrammiererVorlage.MODELL_OPTIONEN
    else (0 until liste.length()).mapNotNull { liste.optJSONObject(it) }.map { it.optString("wert") to it.optString("label") }
}

/**
 * Fernwartung: öffnet einen Rechner-Bildschirm zum Fernbedienen. Grün = Mac, Windows-PC oder Power-PC hat in der letzten Minute geantwortet, orange = nur der Hostinger-Server
 * (Fernwartungs-Dienst im Tunnel), rot = keiner; geprüft wird in der Leiste (JarvisApp). Beim Antippen zählt nur, wer gerade wirklich
 * antwortet (RechnerStatus.schnell liefert das ungeglättet).
 */
@Composable
private fun FernwartungsSymbol() {
    val f = LocalFarben.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val lebenszyklus = androidx.lifecycle.compose.LocalLifecycleOwner.current
    // Läuft ein Start, bricht erneutes Tippen ihn ab: Die Anzeige verschwindet sofort, der abgebrochene Start öffnet nichts mehr.
    // Verschwindet das Symbol (anderer Reiter, Einklappen, Live-Gespräch), endet der Start mit ihm; beim Verlassen der App bricht ihn der Effekt unten ab.
    var start by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val startAbbrechen = { start?.cancel(); start = null }
    // Die Rechner aus der Prüfung beim Antippen; null = keine Auswahl offen.
    var auswahl by remember { mutableStateOf<List<de.frank.jarvis.fernsteuerung.Fernziel>?>(null) }
    // Die Auswahl zeigt einen Stand von jetzt: Beim Verlassen der App schließen, sonst böte sie nach Minuten einen längst ausgeschalteten Rechner an.
    LaunchedEffect(lebenszyklus) {
        lebenszyklus.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            try { kotlinx.coroutines.awaitCancellation() } finally { startAbbrechen(); auswahl = null }
        }
    }
    val rechnerDa = de.frank.jarvis.fernsteuerung.RechnerStatus.erreichbar.value?.isNotEmpty()
    // Grün heißt weiter: Mac, Windows-PC oder Power-PC ist erreichbar. Antwortet nur der Hostinger-Server, leuchtet das Symbol im Orange des Live-Knopfs.
    val nurKonsole = de.frank.jarvis.fernsteuerung.RechnerStatus.erreichbar.value?.let { da -> da.isNotEmpty() && da.all { it.konsole } } == true
    val bereich = androidx.compose.runtime.rememberCoroutineScope()
    val sucht = start != null
    // Dieselbe Öffnen-Funktion nutzt die Rückfrage „Bestätigung am Rechner“ (RechnerDialogActivity) mit festem Rechner.
    val oeffnen = { z: de.frank.jarvis.fernsteuerung.Fernziel -> de.frank.jarvis.fernsteuerung.Fernwartung.oeffnen(context, z) }
    auswahl?.let { da -> RechnerAuswahl(da, { auswahl = null }) { auswahl = null; oeffnen(it) } }
    val beschreibung = if (sucht) "Fernwartung wird vorbereitet, erneut tippen bricht ab" else "Fernwartung Mac, Windows, Power-PC oder Server, " + when (rechnerDa) { true -> if (nurKonsole) "nur die Server-Konsole erreichbar" else "Fernwartung möglich"; false -> "kein Rechner für die Fernwartung erreichbar"; null -> "Verbindung wird geprüft" }
    SchwebeSymbol(beschreibung, false, {
        if (start != null) startAbbrechen()
        else start = bereich.launch {
            // Antworten mehrere, fragt Jarvis, welcher; sonst direkt zum erreichbaren. Keiner: nicht blind verbinden, sondern es sagen.
            val da = de.frank.jarvis.fernsteuerung.RechnerStatus.schnell()
            start = null
            when {
                da.size > 1 -> auswahl = da
                da.size == 1 -> oeffnen(da.first())
                else -> android.widget.Toast.makeText(context, "Kein Rechner für die Fernwartung erreichbar. Mac, Windows-PC, Power-PC und Server antworten im Tunnel nicht.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }) {
        // Immer derselbe ausgefüllte Monitor, nur die Farbe zeigt den Zustand; grün und orange leuchten zusätzlich.
        // Während Jarvis prüft, welche Rechner antworten (bis etwa 13 s mit zweitem Versuch), grau mit drehendem Ring: das Tippen ist angekommen.
        val farbe = if (sucht) f.textLeise else when (rechnerDa) { true -> if (nurKonsole) LIVE_ORANGE else f.erfolg; false -> f.gefahr; null -> f.textLeise }
        if (sucht) androidx.compose.material3.CircularProgressIndicator(Modifier.size(36.dp), color = f.primaer, strokeWidth = 2.5.dp)
        Icon(Icons.Rounded.DesktopMac, null, tint = farbe, modifier = Modifier.size(24.dp).drawBehind {
            if (rechnerDa == true && !sucht) drawCircle(Brush.radialGradient(listOf(farbe.copy(alpha = 0.5f), Color.Transparent)), radius = size.minDimension * 1.1f)
        })
    }
}

/** Mehrere Rechner sind erreichbar: Frank wählt, wessen Bildschirm oder Konsole er sehen will. */
@Composable
private fun RechnerAuswahl(da: List<de.frank.jarvis.fernsteuerung.Fernziel>, schliessen: () -> Unit, gewaehlt: (de.frank.jarvis.fernsteuerung.Fernziel) -> Unit) {
    val f = LocalFarben.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = schliessen,
        containerColor = menueFlaeche(f), titleContentColor = f.text, textContentColor = f.text,
        title = { Text("Fernwartung") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Was möchtest du sehen?")
                da.forEach { z ->
                    androidx.compose.material3.Button(onClick = { gewaehlt(z) }, Modifier.fillMaxWidth()) { Text(z.titel) }
                }
            }
        },
        confirmButton = {},
    )
}

@Composable
private fun SchwebeSymbol(beschreibung: String, aktiv: Boolean, aktion: () -> Unit, blitz: Int = 0, inhalt: @Composable () -> Unit) {
    val f = LocalFarben.current
    // Ein schmaler Lichtstreif wandert langsam über den Grund; der Grund selbst bleibt fast durchsichtig.
    val lauf by rememberInfiniteTransition(label = "schimmer").animateFloat(-1f, 2f,
        infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "s")
    // Angetippt leuchtet der Grund grün und bleibt so, solange [aktiv] gilt.
    val gruen by androidx.compose.animation.core.animateFloatAsState(if (aktiv) 1f else 0f, tween(300), label = "gruen")
    // Zählt [blitz] hoch, leuchtet der Grund kurz grün auf und verblasst wieder; nicht beim ersten Erscheinen.
    val aufblitzen = remember { androidx.compose.animation.core.Animatable(0f) }
    val anfang = remember { blitz }
    LaunchedEffect(blitz) {
        if (blitz == anfang) return@LaunchedEffect
        aufblitzen.snapTo(1f)
        delay(250)
        aufblitzen.animateTo(0f, tween(650))
    }
    Box(
        // Grund aller Schwebesymbole bleibt fast durchsichtig, auch bei Programmierer und Nachtrag (Frank, 24.11.2026: farbiger Grund wirkte schon aktiv).
        Modifier.size(SCHWEBE_GROESSE).clip(CircleShape).background(f.text.copy(alpha = 0.06f))
            .background(f.erfolg.copy(alpha = 0.85f * maxOf(gruen, aufblitzen.value))).drawBehind {
            val x = size.width * lauf
            drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.10f), Color.Transparent),
                start = Offset(x - size.width * 0.5f, 0f), end = Offset(x + size.width * 0.5f, size.height)))
        }.antippen(aktion = aktion).semantics { contentDescription = beschreibung },
        contentAlignment = Alignment.Center,
    ) { inhalt() }
}

/** „GPT-6.2 Sol“ → „6.2 Sol“, wie in der ChatGPT-App; „Claude Opus 5.6“ → „Opus 5.6“. */
private fun kurzName(m: CodexModel) = m.label.removePrefix("GPT-").removePrefix("Claude ")

@Composable
private fun RundBlase(farbe: Color, icon: ImageVector, beschreibung: String, aufFarbe: Color, aktion: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(farbe).antippen(aktion = aktion), contentAlignment = Alignment.Center) {
        Icon(icon, beschreibung, tint = aufFarbe, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun MenueZeile(icon: ImageVector, titel: String, farbe: Color? = null, aktion: () -> Unit) {
    val f = LocalFarben.current
    Row(Modifier.fillMaxWidth().antippen(aktion = aktion).padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = farbe ?: f.text, modifier = Modifier.size(26.dp))
        Text(titel, color = f.text, fontSize = 18.sp, modifier = Modifier.padding(start = 20.dp))
    }
}

/** Das Symbol des Live-Knopfs: kleiner, großer, mittlerer und kleiner Strich. [bewegt] lässt es im laufenden Live-Modus schwingen. */
@Composable
fun Wellen(farbe: Color, modifier: Modifier = Modifier, pegel: Float = 0f, bewegt: Boolean = false) {
    val anim = if (bewegt) rememberInfiniteTransition(label = "wellen").animateFloat(0.75f, 1f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "w").value else 1f
    Canvas(modifier) {
        val hoehen = listOf(0.38f, 1f, 0.66f, 0.38f)
        val breite = size.width / 9f
        val abstand = (size.width - breite * hoehen.size) / (hoehen.size - 1)
        hoehen.forEachIndexed { i, h ->
            val faktor = if (bewegt) (anim * (0.55f + pegel * 0.9f) * (if (i % 2 == 0) 1f else 1.1f)).coerceIn(0.3f, 1.25f) else 1f
            val hh = (size.height * h * faktor).coerceAtMost(size.height)
            drawRoundRect(farbe, Offset(i * (breite + abstand), (size.height - hh) / 2f), Size(breite, hh), CornerRadius(breite / 2f))
        }
    }
}

/** Vorschau eines Anhangs: Bilder als Kachel, sonst Symbol mit Dateiname. */
@Composable
fun AnhangKachel(a: Anhang, groesse: Dp) {
    val f = LocalFarben.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val video = remember(a.pfad) { de.frank.jarvis.video.VideoVerweis.von(a) }
    val bild by produceState<ImageBitmap?>(null, a.pfad) {
        if (video != null) value = withContext(Dispatchers.IO) { de.frank.jarvis.video.VideoQuelle.vorschau(ctx, video.uri, 400)?.asImageBitmap() }
        else if (a.istBild) value = withContext(Dispatchers.IO) {
            runCatching {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(a.pfad, o)
                var stufe = 1
                while (maxOf(o.outWidth, o.outHeight) / (stufe * 2) >= 400) stufe *= 2
                BitmapFactory.decodeFile(a.pfad, BitmapFactory.Options().apply { inSampleSize = stufe })?.asImageBitmap()
            }.getOrNull()
        }
    }
    val form = RoundedCornerShape(14.dp)
    val b = bild
    if (video != null) {
        // Video: Vorschaubild (oder dunkle Fläche) mit Abspielzeichen und Länge; die Datei selbst bleibt auf dem Handy.
        Box(Modifier.size(groesse).clip(form).background(Color.Black), contentAlignment = Alignment.Center) {
            if (b != null) Image(b, a.name, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            Icon(Icons.Rounded.PlayCircle, "Video", tint = Color.White, modifier = Modifier.size(groesse * 0.4f))
            Text(de.frank.jarvis.video.VideoQuelle.zeit(video.info.dauerMs / 1000.0), color = Color.White, fontSize = 10.sp,
                modifier = Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 3.dp))
        }
    } else if (b != null) {
        Image(b, a.name, Modifier.size(groesse).clip(form), contentScale = ContentScale.Crop)
    } else {
        Column(Modifier.widthIn(min = groesse, max = groesse * 2.2f).size(height = groesse, width = groesse * 2f).clip(form).background(f.flaeche).padding(8.dp), verticalArrangement = Arrangement.Center) {
            Icon(Icons.Rounded.Description, null, tint = f.primaer, modifier = Modifier.size(22.dp))
            Text(a.name, color = f.text, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
