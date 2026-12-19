package de.frank.jarvis.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.frank.jarvis.entscheidung.Entscheidung
import de.frank.jarvis.entscheidung.Entscheidungen
import de.frank.jarvis.entscheidung.EntscheidungsReiter
import de.frank.jarvis.mentalitaet.Fremdquelle
import de.frank.jarvis.mentalitaet.MentalModus
import de.frank.jarvis.mentalitaet.MentalPhase
import de.frank.jarvis.mentalitaet.MentalSatz
import de.frank.jarvis.mentalitaet.MentalitaetSpieler
import de.frank.jarvis.ui.theme.LocalBewegung
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.antippen
import de.frank.jarvis.ui.theme.glas
import de.frank.jarvis.ui.theme.knopf3d
import de.frank.module.draganddrop.ReorderAutoScroll
import de.frank.module.draganddrop.rememberReorderState
import de.frank.module.draganddrop.reorderHandle
import de.frank.module.draganddrop.reorderItem
import de.frank.module.draganddrop.reorderViewport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val ENT_AKZENT = Color(0xFF3FB6E8)
private val ENT_AKZENT_HELL = Color(0xFFFFC857)
private const val ENT_TITEL = "Entscheidungen"
private const val NEU_FELD = "entscheidung:neu:"

/** Die Entscheidungen als Quelle des Mentalität-Spielers: dieselbe Vorleseschleife, Pause, Lautstärke und derselbe Sleep-Timer. */
internal val ENTSCHEIDUNG_VORLESEN = Fremdquelle(
    titel = ENT_TITEL,
    alle = { Entscheidungen.stand.value.map { it.alsSatz() } },
    imReiter = { id -> Entscheidungen.imReiter(id).map { it.alsSatz() } },
)

private fun Entscheidung.alsSatz() = MentalSatz(id = id, text = satz, wiederholungen = 1, reiter = reiter)

/**
 * Vollbildansicht „Entscheidungen“ (Tools; Handy und Tablet, ohne untere Leiste), aufgebaut wie „Mentalität“:
 * Reiter oben (Entscheidungsbereiche), darunter die per Drag-and-Drop sortierbare Liste der Entscheidungssätze (vollständig, mehrzeilig),
 * unten Lautsprecher (Reiter), Zufall, Pause/Stopp und Plus zum Einsprechen. Tipp auf einen Eintrag öffnet die Vollbildansicht mit
 * Satz und Begründung (bearbeitbar, Mikrofon, KI-Verbesserung mit Rückgängig, Papierkorb je Feld).
 */
@Composable
fun EntscheidungenBildschirm(vm: AppViewModel, modifier: Modifier = Modifier) {
    val f = LocalFarben.current
    val context = LocalContext.current
    val app = context.applicationContext
    val haptik = LocalHapticFeedback.current
    val reduziert = !LocalBewegung.current

    val alle by Entscheidungen.stand.collectAsState()
    val reiterListe by Entscheidungen.reiter.collectAsState()
    val gewaehltRoh by Entscheidungen.gewaehlterReiter.collectAsState()
    val gewaehlt = if (reiterListe.any { it.id == gewaehltRoh }) gewaehltRoh else reiterListe.first().id
    val gewaehlterReiter = reiterListe.first { it.id == gewaehlt }
    val eintraege = remember(alle, reiterListe, gewaehlt) { Entscheidungen.imReiter(gewaehlt, alle, reiterListe) }
    val spielStand by MentalitaetSpieler.stand.collectAsState()
    val unsereSession = spielStand.laeuft && spielStand.fremd == ENT_TITEL

    var offenId by remember { mutableStateOf<Long?>(null) }
    var reiterAnlegenOffen by remember { mutableStateOf(false) }
    var reiterLoeschenId by remember { mutableStateOf<Long?>(null) }
    var reiterUmbenennenId by remember { mutableStateOf<Long?>(null) }
    var ziehReihe by remember { mutableStateOf<List<Long>?>(null) }

    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Entscheidungen.sicher(app) } }
    LaunchedEffect(spielStand.fehler) {
        val fehler = spielStand.fehler ?: return@LaunchedEffect
        vm.meldung = fehler
        MentalitaetSpieler.fehlerGelesen()
    }

    // Über Plus eingesprochen: Das ViewModel hat die Entscheidung schon gespeichert, hier nur öffnen.
    val neuOffen = vm.entscheidungNeuOffen
    LaunchedEffect(neuOffen) {
        if (neuOffen != null) { offenId = neuOffen; vm.entscheidungNeuOffen = null }
    }
    val neuFeld = "$NEU_FELD$gewaehlt"
    val plusAktiv = vm.antwortDiktatFeld?.startsWith(NEU_FELD) == true
    DisposableEffect(Unit) {
        onDispose { if (vm.antwortDiktatFeld?.startsWith(NEU_FELD) == true) vm.antwortAufnahmeBeenden() }
    }
    val nimmtAuf = plusAktiv && vm.nimmtAuf
    val schreibtMit = plusAktiv && vm.schreibtMit
    val holtMikro = plusAktiv && !nimmtAuf && !schreibtMit

    val gezeigt = remember(eintraege, ziehReihe) {
        ziehReihe?.let { reihe -> val rang = reihe.withIndex().associate { (i, id) -> id to i }; eintraege.sortedBy { rang[it.id] ?: Int.MAX_VALUE } } ?: eintraege
    }
    val alleIds = remember(gezeigt) { gezeigt.map { it.id } }
    fun aktuelleIds(): List<Long> = (ziehReihe?.let { reihe -> val rang = reihe.withIndex().associate { (i, id) -> id to i }; eintraege.sortedBy { rang[it.id] ?: Int.MAX_VALUE } } ?: eintraege).map { it.id }

    fun schliessen() { ToolsAnsicht.tool = null }

    fun speichereReihenfolge(ids: List<Long>) {
        ziehReihe = ids
        ToolsAnsicht.hintergrund.launch {
            withContext(Dispatchers.IO) { Entscheidungen.reihenfolge(app, ids) }
            if (ziehReihe === ids) ziehReihe = null
        }
    }

    fun reiterWaehlen(id: Long) {
        if (id == gewaehlt) return
        ziehReihe = null
        Entscheidungen.gewaehlterReiter.value = id
    }

    val offen = offenId?.let { id -> alle.firstOrNull { it.id == id } }
    LaunchedEffect(offenId, offen) { if (offenId != null && offen == null && alle.isNotEmpty()) offenId = null }

    BackHandler {
        when {
            reiterAnlegenOffen -> reiterAnlegenOffen = false
            reiterUmbenennenId != null -> reiterUmbenennenId = null
            reiterLoeschenId != null -> reiterLoeschenId = null
            offenId != null -> offenId = null
            else -> schliessen()
        }
    }

    val listState = rememberLazyListState()
    val reorder = rememberReorderState(listState, "entscheidungen")
    ReorderAutoScroll(reorder)
    LaunchedEffect(reorder.dragging) { if (reorder.dragging) haptik.performHapticFeedback(HapticFeedbackType.LongPress) }
    var vorherAnzahl by remember { mutableIntStateOf(eintraege.size) }
    var vorherReiter by remember { mutableStateOf(gewaehlt) }
    LaunchedEffect(gewaehlt, eintraege.size) {
        if (vorherReiter != gewaehlt) listState.scrollToItem(0)
        else if (vorherAnzahl > 0 && eintraege.size > vorherAnzahl) listState.animateScrollToItem(eintraege.lastIndex)
        vorherReiter = gewaehlt
        vorherAnzahl = eintraege.size
    }
    val reiterScroll = rememberScrollState()
    var vorherReiterZahl by remember { mutableIntStateOf(reiterListe.size) }
    LaunchedEffect(reiterListe.size) {
        if (reiterListe.size > vorherReiterZahl) reiterScroll.animateScrollTo(reiterScroll.maxValue)
        vorherReiterZahl = reiterListe.size
    }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                // ---- Kopfzeile
                Row(
                    Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(48.dp).antippen { schliessen() }.semantics { contentDescription = "Zurück" }, contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = f.text, modifier = Modifier.size(24.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 2.dp)) {
                        Text(ENT_TITEL, color = f.text, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        val untertitel = when {
                            unsereSession && spielStand.pausiert -> "Pausiert · Weiter setzt genau hier fort"
                            unsereSession && spielStand.internetProbleme -> "Internetprobleme · Satz wird erneut angefragt …"
                            unsereSession && spielStand.phase == MentalPhase.LAEDT -> "Stimme wird frisch erzeugt …"
                            unsereSession && spielStand.phase == MentalPhase.SPRICHT -> "Spricht …"
                            unsereSession && spielStand.phase == MentalPhase.PAUSE -> "Pause (${spielStand.pauseSekunden} s) bis zur nächsten Ausgabe …"
                            gezeigt.isEmpty() -> "Noch keine Entscheidungen"
                            gezeigt.size == 1 -> "1 Entscheidung · gedrückt halten zum Sortieren"
                            else -> "${gezeigt.size} Entscheidungen · gedrückt halten zum Sortieren"
                        }
                        Text(
                            (if (unsereSession && spielStand.modus == MentalModus.Zufall) "Zufall · " else "") + untertitel,
                            color = if (unsereSession) ENT_AKZENT else f.textLeise,
                            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        Modifier
                            .size(44.dp)
                            .glas(f, 22.dp, erhoeht = 0.8f, fuellung = f.flaecheStark)
                            .antippen { reiterUmbenennenId = gewaehlt }
                            .semantics { contentDescription = "Reiter „${gewaehlterReiter.name}“ umbenennen" },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Edit, null, tint = f.text, modifier = Modifier.size(22.dp)) }
                    Spacer(Modifier.width(8.dp))
                    val loeschbar = reiterListe.size > 1
                    Box(
                        Modifier
                            .size(44.dp)
                            .glas(f, 22.dp, erhoeht = if (loeschbar) 0.8f else 0.3f, fuellung = f.flaecheStark)
                            .alpha(if (loeschbar) 1f else 0.45f)
                            .antippen { if (loeschbar) reiterLoeschenId = gewaehlt else vm.meldung = "Der letzte Reiter bleibt erhalten." }
                            .semantics { contentDescription = "Reiter „${gewaehlterReiter.name}“ löschen" },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Remove, null, tint = if (loeschbar) f.text else f.textSchwach, modifier = Modifier.size(24.dp)) }
                }

                // ---- Reiter (Entscheidungsbereiche), daneben Plus für einen neuen Reiter
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f, fill = false).horizontalScroll(reiterScroll).padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        reiterListe.forEach { r ->
                            val laufModus = spielStand.modus
                            EntReiterChip(
                                reiter = r,
                                anzahl = Entscheidungen.imReiter(r.id, alle, reiterListe).size,
                                aktiv = r.id == gewaehlt,
                                spielt = unsereSession && laufModus is MentalModus.Reiter && laufModus.id == r.id,
                            ) { if (r.id == gewaehlt) reiterUmbenennenId = r.id else reiterWaehlen(r.id) }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.size(40.dp).glas(f, 20.dp, erhoeht = 0.9f, fuellung = f.flaecheStark, toenung = ENT_AKZENT)
                            .antippen { reiterAnlegenOffen = true }
                            .semantics { contentDescription = "Neuen Reiter anlegen" },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Add, null, tint = ENT_AKZENT, modifier = Modifier.size(22.dp)) }
                }

                // ---- Liste mit Drag-and-Drop
                LazyColumn(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .reorderViewport(
                            state = reorder,
                            order = { aktuelleIds() },
                            onMove = { von, nach ->
                                val l = aktuelleIds().toMutableList()
                                if (von != nach && von in l.indices && nach in l.indices) {
                                    l.add(nach, l.removeAt(von))
                                    ziehReihe = l
                                    haptik.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            },
                            onDrop = { ziehReihe?.let { speichereReihenfolge(it) } },
                            reducedMotion = reduziert,
                        ),
                    state = listState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 128.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (gezeigt.isEmpty()) {
                        item(key = -1L) {
                            Karte(Modifier.padding(top = 6.dp)) {
                                Text(
                                    if (alle.isEmpty()) "Deine Entscheidungen" else "„${gewaehlterReiter.name}“ ist noch leer",
                                    color = f.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "Tippe unten rechts auf Plus und sprich deine Entscheidung samt Begründung ein: was, warum, welche Hintergründe. Alles Gesagte wird die Begründung, " +
                                        "Jarvis fasst daraus den Entscheidungssatz in einem Satz zusammen. Beides kannst du danach tippen oder neu einsprechen. " +
                                        "Du kannst Jarvis auch einfach sagen: „Ich habe mich entschieden, … weil …“.",
                                    color = f.textLeise, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                    }
                    itemsIndexed(gezeigt, key = { _, it -> it.id }) { index, e ->
                        val istAktiv = unsereSession && spielStand.aktiverSatzId == e.id
                        fun schiebe(nach: Int) = alleIds.toMutableList().apply { add(nach, removeAt(index)) }
                        EntscheidungKarte(
                            e = e,
                            zieht = reorder.isDragging(e.id),
                            istAktiv = istAktiv,
                            modifier = reorderItem(reorder, e.id, reduziert).semantics {
                                customActions = listOfNotNull(
                                    CustomAccessibilityAction("Nach oben verschieben") { speichereReihenfolge(schiebe(index - 1)); true }.takeIf { index > 0 },
                                    CustomAccessibilityAction("Nach unten verschieben") { speichereReihenfolge(schiebe(index + 1)); true }.takeIf { index < alleIds.lastIndex },
                                )
                            },
                            griffModifier = reorderHandle(reorder, e.id),
                            unterdrueckeKlick = { reorder.dragging || reorder.draggedId != null },
                        ) { offenId = e.id }
                    }
                }
            }

            // ---- Hinweis beim Einsprechen über den Knöpfen
            AnimatedVisibility(
                visible = plusAktiv && (nimmtAuf || schreibtMit || holtMikro),
                modifier = Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 96.dp),
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
            ) {
                Row(
                    Modifier.glas(f, 20.dp, erhoeht = 1.4f, fuellung = menueFlaeche(f).copy(alpha = 0.96f)).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (nimmtAuf) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(f.gefahr))
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        when {
                            nimmtAuf -> "Ich höre zu … tippe zum Speichern"
                            schreibtMit -> "Entscheidung wird mitgeschrieben …"
                            else -> "Mikrofon startet …"
                        },
                        color = if (nimmtAuf) f.gefahr else f.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    )
                }
            }

            // ---- Untere Knöpfe: Pause/Weiter, Lautsprecher (Reiter) und Zufall bzw. Stopp, Plus (Einsprechen)
            Row(
                Modifier.align(Alignment.BottomEnd).padding(horizontal = 20.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val diktatAktiv = vm.nimmtAuf || vm.schreibtMit
                if (unsereSession) {
                    val pausiert = spielStand.pausiert
                    Box(
                        Modifier.size(62.dp)
                            .then(if (pausiert) Modifier.knopf3d(ENT_AKZENT, ENT_AKZENT_HELL, 31.dp, f.dunkel) else Modifier.glas(f, 31.dp, erhoeht = 1.2f, fuellung = f.flaecheStark, toenung = ENT_AKZENT))
                            .antippen { MentalitaetSpieler.pauseUmschalten() }
                            .semantics { contentDescription = if (pausiert) "Vorlesen fortsetzen" else "Vorlesen pausieren" },
                        contentAlignment = Alignment.Center,
                    ) { Icon(if (pausiert) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, null, tint = if (pausiert) Color.White else f.text, modifier = Modifier.size(30.dp)) }
                    Box(
                        Modifier.size(62.dp).knopf3d(f.gefahr, f.gefahr.copy(alpha = 0.82f), 31.dp, f.dunkel)
                            .antippen { MentalitaetSpieler.stopp() }
                            .semantics { contentDescription = "Vorlesen stoppen" },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Stop, null, tint = Color.White, modifier = Modifier.size(30.dp)) }
                } else {
                    val kannVorlesen = gezeigt.any { it.satz.isNotBlank() }
                    val kannZufall = alle.any { it.satz.isNotBlank() }
                    Box(
                        Modifier.size(62.dp)
                            .then(
                                if (kannVorlesen) Modifier.glas(f, 31.dp, erhoeht = 1.2f, fuellung = f.flaecheStark, toenung = ENT_AKZENT)
                                else Modifier.glas(f, 31.dp, erhoeht = 0.3f, fuellung = f.flaeche).alpha(0.45f),
                            )
                            .antippen(haptik = kannVorlesen) {
                                when {
                                    !kannVorlesen -> vm.meldung = "Im Reiter „${gewaehlterReiter.name}“ sind noch keine Entscheidungen."
                                    diktatAktiv -> vm.meldung = "Bitte erst das Einsprechen beenden."
                                    else -> MentalitaetSpieler.starten(app, MentalModus.Reiter(gewaehlt), ENTSCHEIDUNG_VORLESEN)
                                }
                            }
                            .semantics { contentDescription = "Reiter „${gewaehlterReiter.name}“ vorlesen" },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = if (kannVorlesen) f.text else f.textSchwach, modifier = Modifier.size(28.dp)) }
                    val zufallFarbe = if (kannZufall) f.text else f.textSchwach
                    Box(
                        Modifier.size(62.dp)
                            .then(
                                if (kannZufall) Modifier.glas(f, 31.dp, erhoeht = 1.2f, fuellung = f.flaecheStark, toenung = ENT_AKZENT)
                                else Modifier.glas(f, 31.dp, erhoeht = 0.3f, fuellung = f.flaeche).alpha(0.45f),
                            )
                            .antippen(haptik = kannZufall) {
                                when {
                                    !kannZufall -> vm.meldung = "Es gibt noch keine Entscheidungen für die Zufallswiedergabe."
                                    diktatAktiv -> vm.meldung = "Bitte erst das Einsprechen beenden."
                                    else -> MentalitaetSpieler.starten(app, MentalModus.Zufall, ENTSCHEIDUNG_VORLESEN)
                                }
                            }
                            .semantics { contentDescription = "Zufallswiedergabe aller Reiter starten" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = zufallFarbe, modifier = Modifier.size(19.dp))
                            Box(Modifier.padding(vertical = 2.dp).size(width = 22.dp, height = 1.5.dp).clip(RoundedCornerShape(1.dp)).background(zufallFarbe))
                            Icon(Icons.Rounded.Shuffle, null, tint = zufallFarbe, modifier = Modifier.size(17.dp))
                        }
                    }
                }
                Box(
                    Modifier.size(62.dp)
                        .then(if (nimmtAuf) Modifier.knopf3d(f.gefahr, f.gefahr.copy(alpha = 0.82f), 31.dp, f.dunkel) else Modifier.knopf3d(ENT_AKZENT, ENT_AKZENT_HELL, 31.dp, f.dunkel))
                        .antippen {
                            if (unsereSession && !spielStand.pausiert) MentalitaetSpieler.pausieren()
                            vm.entscheidungMikrofonTippen(if (plusAktiv) vm.antwortDiktatFeld ?: neuFeld else neuFeld)
                        }
                        .semantics { contentDescription = if (nimmtAuf) "Aufnahme beenden und Entscheidung speichern" else "Neue Entscheidung einsprechen" },
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        schreibtMit -> Kern(34.dp, Color.White, aktiv = true)
                        nimmtAuf -> Icon(Icons.Rounded.Stop, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        else -> Icon(Icons.Rounded.Add, null, tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                }
            }
        }

        // ---- Vollbildansicht einer Entscheidung
        offen?.let { e -> EntscheidungDetail(vm, e) { offenId = null } }

        if (reiterAnlegenOffen) {
            EntReiterAnlegenEbene(
                pruefen = { Entscheidungen.reiterNamePruefen(it) },
                beiAnlegen = { name ->
                    reiterAnlegenOffen = false
                    ToolsAnsicht.hintergrund.launch { withContext(Dispatchers.IO) { Entscheidungen.reiterAnlegen(app, name) }?.let { vm.meldung = it } }
                },
                schliessen = { reiterAnlegenOffen = false },
            )
        }

        reiterUmbenennenId?.let { id ->
            val r = reiterListe.firstOrNull { it.id == id }
            if (r == null) LaunchedEffect(id) { reiterUmbenennenId = null }
            else key(id) {
                EntReiterAnlegenEbene(
                    pruefen = { Entscheidungen.reiterNamePruefen(it, ausser = id) },
                    beiAnlegen = { name ->
                        reiterUmbenennenId = null
                        ToolsAnsicht.hintergrund.launch { withContext(Dispatchers.IO) { Entscheidungen.reiterUmbenennen(app, id, name) }?.let { vm.meldung = it } }
                    },
                    schliessen = { reiterUmbenennenId = null },
                    titel = "Reiter umbenennen",
                    startName = r.name,
                    knopf = "Umbenennen",
                )
            }
        }

        reiterLoeschenId?.let { id ->
            val r = reiterListe.firstOrNull { it.id == id }
            if (r == null) LaunchedEffect(id) { reiterLoeschenId = null }
            else {
                val anzahl = alle.count { it.reiter == id }
                WarnEbene(
                    titel = "Möchten Sie wirklich löschen?",
                    text = "Reiter „${r.name}“" + when (anzahl) {
                        0 -> " (leer)."
                        1 -> " samt 1 Entscheidung. Sie lässt sich nicht wiederherstellen."
                        else -> " samt $anzahl Entscheidungen. Sie lassen sich nicht wiederherstellen."
                    },
                    beiJa = {
                        reiterLoeschenId = null
                        ToolsAnsicht.hintergrund.launch { withContext(Dispatchers.IO) { Entscheidungen.reiterLoeschen(app, id) } }
                    },
                    schliessen = { reiterLoeschenId = null },
                )
            }
        }
    }
}

@Composable
private fun EntscheidungKarte(
    e: Entscheidung,
    zieht: Boolean,
    istAktiv: Boolean,
    modifier: Modifier,
    griffModifier: Modifier,
    unterdrueckeKlick: () -> Boolean,
    beiTippen: () -> Unit,
) {
    val f = LocalFarben.current
    val form = RoundedCornerShape(20.dp)
    Row(
        modifier
            .fillMaxWidth()
            .glas(f, 20.dp, erhoeht = when { zieht -> 1.7f; istAktiv -> 1.1f; else -> 0.7f }, toenung = if (istAktiv) ENT_AKZENT else null)
            .then(if (istAktiv) Modifier.border(1.5.dp, ENT_AKZENT.copy(alpha = 0.75f), form) else Modifier)
            .padding(start = 6.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            griffModifier.weight(1f).heightIn(min = 48.dp).antippen(haptik = false, unterdruecken = unterdrueckeKlick, aktion = beiTippen),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.DragIndicator, contentDescription = "Gedrückt halten und ziehen", tint = if (zieht) ENT_AKZENT else f.textSchwach, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f).padding(start = 4.dp, top = 4.dp, bottom = 4.dp)) {
                // Der Entscheidungssatz immer vollständig, auch über zwei, drei oder vier Zeilen.
                Text(
                    e.satz.ifBlank { "Noch kein Entscheidungssatz – tippen zum Bearbeiten" },
                    color = if (e.satz.isBlank()) f.textSchwach else f.text,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = if (istAktiv) FontWeight.Bold else FontWeight.SemiBold,
                )
                Text(
                    e.begruendung.ifBlank { "Noch keine Begründung" }.replace(Regex("\\s+"), " "),
                    color = f.textLeise,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}

/**
 * Vollbildansicht einer Entscheidung: oben der Satz, darunter die Begründung; beide bearbeitbar (speichert beim Tippen nach kurzer Ruhe),
 * je mit Mikrofon (Satz: ersetzt ihn, Begründung: hängt an) und kleinem Papierkorb (leert nach „Möchten Sie wirklich löschen?“). An der Begründung der KI-Knopf
 * (verbessert mit Jarvis' eingestelltem Modell) und „Rückgängig“ (stellt die Fassung vor der KI wieder her).
 */
@Composable
private fun EntscheidungDetail(vm: AppViewModel, e: Entscheidung, schliessen: () -> Unit) {
    val f = LocalFarben.current
    val app = LocalContext.current.applicationContext
    val tastatur = LocalSoftwareKeyboardController.current
    val satzFeld = "entscheidung:${e.id}:satz"
    val grundFeld = "entscheidung:${e.id}:grund"
    var satz by remember(e.id) { mutableStateOf(e.satz) }
    var grund by remember(e.id) { mutableStateOf(e.begruendung) }
    var satzGespeichert by remember(e.id) { mutableStateOf(e.satz) }
    var grundGespeichert by remember(e.id) { mutableStateOf(e.begruendung) }
    var leerenFrage by remember(e.id) { mutableStateOf<String?>(null) }
    val kiLaeuft = vm.antwortFormuliertFeld == grundFeld
    val satzKi = e.id in vm.entscheidungSatzErzeugt && e.satz.isBlank()
    val aktuellerSatz by rememberUpdatedState(satz)
    val aktuellerGrund by rememberUpdatedState(grund)

    fun satzSichern(text: String) {
        if (text.trim() == satzGespeichert.trim()) return
        satzGespeichert = text
        ToolsAnsicht.hintergrund.launch { withContext(Dispatchers.IO) { Entscheidungen.satzSetzen(app, e.id, text) } }
    }
    fun grundSichern(text: String) {
        if (text.trim() == grundGespeichert.trim()) return
        grundGespeichert = text
        ToolsAnsicht.hintergrund.launch { withContext(Dispatchers.IO) { Entscheidungen.begruendungSetzen(app, e.id, text) } }
    }
    // Getipptes nach kurzer Ruhe speichern, beim Schließen sofort.
    LaunchedEffect(satz) { delay(700); satzSichern(satz) }
    LaunchedEffect(grund) { delay(700); grundSichern(grund) }
    DisposableEffect(e.id) {
        onDispose {
            satzSichern(aktuellerSatz)
            grundSichern(aktuellerGrund)
            if (vm.antwortDiktatFeld == satzFeld || vm.antwortDiktatFeld == grundFeld) vm.antwortAufnahmeBeenden()
            tastatur?.hide()
        }
    }
    // Änderungen von außen (Diktat, KI-Fassung, Sprache, Tablet-Abgleich) übernehmen, solange im Feld nichts Ungespeichertes steht.
    LaunchedEffect(e.satz) {
        if (e.satz.trim() != satzGespeichert.trim() && satz.trim() == satzGespeichert.trim()) { satz = e.satz; satzGespeichert = e.satz }
    }
    LaunchedEffect(e.begruendung) {
        if (e.begruendung.trim() != grundGespeichert.trim() && grund.trim() == grundGespeichert.trim()) { grund = e.begruendung; grundGespeichert = e.begruendung }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(f.hgOben, f.hgUnten)))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).antippen { schliessen() }.semantics { contentDescription = "Zurück zur Liste" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = f.text, modifier = Modifier.size(24.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("Entscheidung", color = f.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("Festgehalten am ${Entscheidungen.datum(e.erstellt)}", color = f.textLeise, fontSize = 13.sp)
                }
                Box(
                    Modifier.size(44.dp).glas(f, 22.dp, erhoeht = 0.8f, fuellung = f.flaecheStark)
                        .antippen { leerenFrage = "eintrag" }
                        .semantics { contentDescription = "Ganze Entscheidung löschen" },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Delete, null, tint = f.gefahr, modifier = Modifier.size(22.dp)) }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            ) {
                FeldKopf("Entscheidungssatz") { leerenFrage = "satz" }
                EntTextFeld(satz, { satz = it }, if (satzKi) "Jarvis fasst deine Entscheidung zusammen …" else "Was hast du entschieden?", minZeilen = 2, fett = true)
                if (satzKi) Text("Jarvis erzeugt den Entscheidungssatz aus dem Eingesprochenen …", Modifier.padding(top = 6.dp), color = ENT_AKZENT, fontSize = 13.sp)
                EntMikrofon(vm, satzFeld, "Satz neu einsprechen (ersetzt ihn)") { satzSichern(satz) }
                if (satz.isBlank() && grund.isNotBlank() && !satzKi) {
                    Knopf("Satz per KI aus der Begründung", Modifier.fillMaxWidth().padding(top = 10.dp), icon = Icons.Rounded.AutoAwesome, farbe = ENT_AKZENT) {
                        grundSichern(grund)
                        vm.entscheidungSatzErzeugen(e.id, grund)
                    }
                }

                FeldKopf("Begründung · warum, wieso, Hintergründe") { leerenFrage = "grund" }
                EntTextFeld(grund, { grund = it }, "Warum hast du dich so entschieden?", minZeilen = 6, nurLesen = kiLaeuft)
                EntMikrofon(vm, grundFeld, "Begründung einsprechen (wird angehängt)") { grundSichern(grund) }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Knopf(
                        if (kiLaeuft) "KI verbessert …" else "Mit KI verbessern",
                        Modifier.weight(1f),
                        icon = Icons.Rounded.AutoAwesome,
                        farbe = ENT_AKZENT,
                    ) {
                        if (!kiLaeuft) {
                            grundSichern(grund)
                            vm.entscheidungVerbessern(e.id, grundFeld, satz, grund)
                        }
                    }
                    val rueck = e.begruendungVorKi != null && !kiLaeuft
                    Knopf("Rückgängig", Modifier.weight(1f).alpha(if (rueck) 1f else 0.45f), icon = Icons.AutoMirrored.Rounded.Undo, haupt = false) {
                        if (!rueck) { vm.meldung = "Es gibt keine KI-Fassung, die sich rückgängig machen ließe."; return@Knopf }
                        val original = e.begruendungVorKi.orEmpty()
                        grund = original
                        grundGespeichert = original
                        ToolsAnsicht.hintergrund.launch { withContext(Dispatchers.IO) { Entscheidungen.kiRueckgaengig(app, e.id) } }
                    }
                }
                if (kiLaeuft) {
                    Text("Jarvis ordnet deine Gedanken und bringt sie in gutes Deutsch …", Modifier.padding(top = 8.dp), color = ENT_AKZENT, fontSize = 13.sp)
                }
            }
        }

        leerenFrage?.let { was ->
            WarnEbene(
                titel = "Möchten Sie wirklich löschen?",
                text = when (was) {
                    "satz" -> "Der Entscheidungssatz wird komplett geleert, damit du ihn neu einsprechen kannst."
                    "grund" -> "Die Begründung wird komplett geleert, damit du sie neu einsprechen kannst."
                    else -> "Die ganze Entscheidung samt Begründung wird gelöscht."
                },
                beiJa = {
                    leerenFrage = null
                    when (was) {
                        "satz" -> { satz = ""; satzGespeichert = ""; ToolsAnsicht.hintergrund.launch { withContext(Dispatchers.IO) { Entscheidungen.satzSetzen(app, e.id, "") } } }
                        "grund" -> { grund = ""; grundGespeichert = ""; ToolsAnsicht.hintergrund.launch { withContext(Dispatchers.IO) { Entscheidungen.begruendungLeeren(app, e.id) } } }
                        else -> {
                            satzGespeichert = satz; grundGespeichert = grund
                            ToolsAnsicht.hintergrund.launch { withContext(Dispatchers.IO) { Entscheidungen.loeschen(app, e.id) } }
                            schliessen()
                        }
                    }
                },
                schliessen = { leerenFrage = null },
            )
        }
    }
}

/** Überschrift eines Feldes mit kleinem Papierkorb rechts. */
@Composable
private fun FeldKopf(titel: String, leeren: () -> Unit) {
    val f = LocalFarben.current
    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(ENT_AKZENT))
        Text(titel, Modifier.padding(start = 8.dp).weight(1f), color = f.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Box(
            Modifier.size(36.dp).clip(CircleShape).antippen { leeren() }.semantics { contentDescription = "$titel leeren" },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.DeleteOutline, null, tint = f.gefahr.copy(alpha = 0.85f), modifier = Modifier.size(20.dp)) }
    }
}

@Composable
private fun EntTextFeld(wert: String, setze: (String) -> Unit, platzhalter: String, minZeilen: Int, fett: Boolean = false, nurLesen: Boolean = false) {
    val f = LocalFarben.current
    OutlinedTextField(
        value = wert,
        onValueChange = setze,
        readOnly = nurLesen,
        modifier = Modifier.fillMaxWidth().alpha(if (nurLesen) 0.6f else 1f),
        placeholder = { Text(platzhalter, color = f.textSchwach) },
        minLines = minZeilen,
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        textStyle = TextStyle(color = f.text, fontSize = if (fett) 18.sp else 16.sp, lineHeight = if (fett) 25.sp else 23.sp, fontWeight = if (fett) FontWeight.SemiBold else FontWeight.Normal),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = f.text, unfocusedTextColor = f.text, cursorColor = ENT_AKZENT,
            focusedBorderColor = ENT_AKZENT, unfocusedBorderColor = f.rand,
            focusedContainerColor = f.flaecheStark, unfocusedContainerColor = f.flaecheStark,
        ),
    )
}

/** Rundes Mikrofon unter einem Feld: Tippen startet, nochmal Tippen übernimmt das Gesagte (Satz: ersetzt, Begründung: angehängt; gleiche Transkription wie überall in Jarvis). */
@Composable
private fun EntMikrofon(vm: AppViewModel, feld: String, beschriftung: String, vorher: () -> Unit) {
    val f = LocalFarben.current
    val meins = vm.antwortDiktatFeld == feld
    val aufnahme = meins && vm.nimmtAuf
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(if (aufnahme) f.gefahr else ENT_AKZENT.copy(alpha = 0.9f))
                .antippen {
                    val s = MentalitaetSpieler.stand.value
                    if (s.laeuft && !s.pausiert) MentalitaetSpieler.pausieren()
                    // Getipptes zuerst speichern, damit das Diktat an den aktuellen Text angehängt wird.
                    vorher()
                    vm.entscheidungMikrofonTippen(feld)
                }
                .semantics { contentDescription = if (aufnahme) "Aufnahme beenden und übernehmen" else beschriftung },
            contentAlignment = Alignment.Center,
        ) { Icon(if (aufnahme) Icons.Rounded.Stop else Icons.Rounded.Mic, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
        Text(
            when {
                aufnahme -> "Ich höre zu … tippe zum Übernehmen"
                meins && vm.schreibtMit -> "Schreibe mit …"
                meins -> "Mikrofon startet …"
                else -> beschriftung
            },
            Modifier.padding(start = 10.dp), color = if (aufnahme) f.gefahr else f.textLeise, fontSize = 14.sp,
        )
    }
}

@Composable
private fun EntReiterChip(reiter: EntscheidungsReiter, anzahl: Int, aktiv: Boolean, spielt: Boolean, beiTippen: () -> Unit) {
    val f = LocalFarben.current
    Row(
        Modifier
            .heightIn(min = 40.dp)
            .glas(f, 20.dp, erhoeht = if (aktiv) 1.2f else 0.5f, fuellung = if (aktiv) f.flaecheStark else f.flaeche, toenung = if (aktiv) ENT_AKZENT else null)
            .antippen { beiTippen() }
            .semantics { contentDescription = "Reiter ${reiter.name}, $anzahl " + (if (anzahl == 1) "Entscheidung" else "Entscheidungen") + if (aktiv) ", geöffnet" else "" }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (spielt) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(ENT_AKZENT))
            Spacer(Modifier.width(6.dp))
        }
        Text(reiter.name, color = if (aktiv) ENT_AKZENT else f.text, fontSize = 15.sp, fontWeight = if (aktiv) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        if (anzahl > 0) Text(" $anzahl", color = if (aktiv) ENT_AKZENT.copy(alpha = 0.75f) else f.textLeise, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Abgedunkelter Hintergrund mit Glaskarte unten (über der Tastatur). */
@Composable
private fun EntEbene(schliessen: () -> Unit, inhalt: @Composable () -> Unit) {
    val f = LocalFarben.current
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (f.dunkel) 0.58f else 0.34f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = schliessen),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .glas(f, 26.dp, erhoeht = 1.6f, fuellung = menueFlaeche(f).copy(alpha = 0.98f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) { inhalt() }
    }
}

/** Warnfenster vor jedem Löschen. */
@Composable
private fun WarnEbene(titel: String, text: String, beiJa: () -> Unit, schliessen: () -> Unit) {
    val f = LocalFarben.current
    EntEbene(schliessen) {
        Text(titel, color = f.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Text(text, Modifier.padding(top = 8.dp), color = f.textLeise, fontSize = 14.sp, lineHeight = 20.sp)
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Knopf("Abbrechen", Modifier.weight(1f), haupt = false, aktion = schliessen)
            Knopf("Löschen", Modifier.weight(1f), icon = Icons.Rounded.Delete, farbe = f.gefahr, aktion = beiJa)
        }
    }
}

@Composable
private fun EntReiterAnlegenEbene(
    pruefen: (String) -> String?,
    beiAnlegen: (String) -> Unit,
    schliessen: () -> Unit,
    titel: String = "Neuer Entscheidungsbereich",
    startName: String = "",
    knopf: String = "Anlegen",
) {
    val f = LocalFarben.current
    val fokus = remember { FocusRequester() }
    val tastatur = LocalSoftwareKeyboardController.current
    var name by remember { mutableStateOf(TextFieldValue(startName, TextRange(startName.length))) }
    var fehler by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { fokus.requestFocus() }
        tastatur?.show()
    }
    DisposableEffect(Unit) { onDispose { tastatur?.hide() } }
    fun zu() { tastatur?.hide(); schliessen() }
    fun anlegen() {
        val grund = pruefen(name.text)
        if (grund != null) { fehler = grund; return }
        tastatur?.hide()
        beiAnlegen(name.text.trim())
    }
    EntEbene(::zu) {
        Text(titel, color = f.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = name,
            onValueChange = { name = if (it.text.length > 40) it.copy(text = it.text.take(40), selection = TextRange(40)) else it; fehler = null },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).focusRequester(fokus),
            placeholder = { Text("Name, z. B. Gesundheit", color = f.textSchwach) },
            singleLine = true,
            isError = fehler != null,
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            textStyle = TextStyle(color = f.text, fontSize = 16.sp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = f.text, unfocusedTextColor = f.text, cursorColor = ENT_AKZENT,
                focusedBorderColor = ENT_AKZENT, unfocusedBorderColor = f.rand,
                focusedContainerColor = f.flaecheStark, unfocusedContainerColor = f.flaecheStark,
            ),
        )
        fehler?.let { Text(it, Modifier.padding(top = 6.dp), color = f.gefahr, fontSize = 13.sp) }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Knopf("Abbrechen", Modifier.weight(1f), haupt = false, aktion = ::zu)
            Knopf(knopf, Modifier.weight(1f), icon = Icons.Rounded.Check, farbe = ENT_AKZENT, aktion = ::anlegen)
        }
    }
}
