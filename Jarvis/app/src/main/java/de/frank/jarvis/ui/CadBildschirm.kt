package de.frank.jarvis.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import de.frank.jarvis.cad.*
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.antippen
import de.frank.jarvis.ui.theme.glas
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Drucker-Skill (früher „CAD Skill“): Übersicht der Teile; je Teil Fotos, Beschreibung, Abschicken an den CAD Skill im CLI, Modell und Maße. */
@Composable
fun CadBildschirm(vm: AppViewModel, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current.applicationContext
    val id = CadAnsicht.entwurfId
    BackHandler { if (CadAnsicht.entwurfId != null) CadAnsicht.entwurfId = null else CadAnsicht.schliessen() }
    // Ausdrücklich mitgebrachte Fotos aus der Eingabeblase: ein neuer Entwurf damit.
    LaunchedEffect(Unit) {
        val start = CadAnsicht.startFotos
        if (start.isNotEmpty()) {
            CadAnsicht.startFotos = emptyList()
            val neu = withContext(Dispatchers.IO) {
                val e = CadSpeicher.neu(ctx)
                val namen = start.mapNotNull { u ->
                    CadSpeicher.fotoUebernehmen(ctx, e.id, u).also {
                        // Aus der Eingabeblase übernommen: die Kopie dort wird nicht mehr gebraucht.
                        if (it != null && u.scheme == "file") u.path?.let { p -> runCatching { File(p).delete() } }
                    }
                }
                e.copy(fotos = namen).also { CadSpeicher.speichern(ctx, it) }
            }
            CadAnsicht.entwurfId = neu.id
        }
    }
    Box(modifier) {
        if (id == null) CadUebersicht(ctx) else key(id) { CadEntwurf(vm, id) }
    }
}

@Composable
private fun Kopf(titel: String, unter: String? = null, zurueck: () -> Unit) {
    val f = LocalFarben.current
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).antippen { zurueck() }, contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", tint = f.text, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(titel, color = f.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (unter != null) Text(unter, color = f.textLeise, fontSize = 13.sp, maxLines = 2)
        }
    }
}

@Composable
private fun CadUebersicht(ctx: android.content.Context) {
    val f = LocalFarben.current
    var liste by remember { mutableStateOf<List<Entwurf>>(emptyList()) }
    LaunchedEffect(Unit) { ArtefaktServer.nachholen(ctx) }
    LaunchedEffect(CadAuswertung.stand) { liste = withContext(Dispatchers.IO) { CadSpeicher.alle(ctx) } }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        Kopf("Drucker-Skill", "Fotos und Beschreibung → CAD Skill im CLI → 3D-Modell mit Maßen zurück") { CadAnsicht.schliessen() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Fotografiere das Teil aus mehreren Richtungen, sprich deine Beschreibung ein und drück auf Abschicken. Der CAD Skill im CLI (Claude Code oder Codex) konstruiert das Teil und bereitet " +
                "PrusaSlicer vor; das 3D-Modell kommt mit den Maßen A, B, C … hierher zurück. Die Werte trägst du hier oder auf seiner Seite ein, beide Stellen gleichen sich ab.", color = f.textLeise, fontSize = 14.sp)
            Knopf("Neues Teil", Modifier.fillMaxWidth(), icon = Icons.Rounded.Add) {
                scope.launch { val e = withContext(Dispatchers.IO) { CadSpeicher.neu(ctx) }; CadAnsicht.entwurfId = e.id }
            }
            liste.forEach { e ->
                val pr = remember(e) { pruefen(e) }
                Row(Modifier.fillMaxWidth().glas(f, 18.dp).antippen { CadAnsicht.entwurfId = e.id }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    TeilKachel(ctx, e, 72.dp)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(e.name, color = f.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        val offen = e.masse.filter { it.wert == null && !it.berechnet }.map { it.buchstabe }
                        val stand = DruckerAbgleich.standText(e, pr)
                        Text(stand, color = if (pr.exportbereit || (e.bauplan == null && e.modell != null && offen.isEmpty())) f.erfolg else f.textLeise, fontSize = 13.sp)
                        Text(SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(e.geaendert)), color = f.textSchwach, fontSize = 12.sp)
                    }
                    if (CadAuswertung.laeuft.containsKey(e.id)) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

/** Bild eines Teils in der Übersicht: das erste Foto, ohne Fotos das 3D-Modell aus einem guten Blickwinkel. */
@Composable
private fun TeilKachel(ctx: android.content.Context, e: Entwurf, groesse: androidx.compose.ui.unit.Dp) {
    val foto = e.fotos.firstOrNull()?.let { CadSpeicher.foto(ctx, e.id, it) }
    if (foto != null) { FotoKachel(foto, groesse); return }
    val f = LocalFarben.current
    val bild by produceState<android.graphics.Bitmap?>(null, e.id, e.modell?.datei, e.dateien) {
        value = withContext(Dispatchers.IO) { TeilBild.datei(ctx, e)?.let { BitmapFactory.decodeFile(it.path) } }
    }
    Box(Modifier.size(groesse).clip(RoundedCornerShape(12.dp)).background(f.flaeche), contentAlignment = Alignment.Center) {
        bild?.let { Image(it.asImageBitmap(), "3D-Modell von ${e.name}", Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit) }
            ?: Icon(Icons.Rounded.ViewInAr, null, tint = f.textSchwach)
    }
}

@Composable
private fun FotoKachel(datei: File, groesse: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val f = LocalFarben.current
    val bild by produceState<android.graphics.Bitmap?>(null, datei.path) {
        value = withContext(Dispatchers.IO) {
            if (!datei.isFile) null else runCatching {
                val o = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(datei.path, o)
            }.getOrNull()
        }
    }
    Box(modifier.size(groesse).clip(RoundedCornerShape(12.dp)).background(f.flaeche), contentAlignment = Alignment.Center) {
        bild?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Icon(Icons.Rounded.ViewInAr, null, tint = f.textSchwach)
    }
}

/** Offene Frage „An welchen Rechner?“ vor dem Abschicken; [weiter] schickt an den gewählten. */
private class RechnerFrage(val lage: de.frank.jarvis.faehigkeit.DruckLage, val ergaenzung: Boolean, val laeuft: Boolean, val weiter: (String, Boolean) -> Unit)

private const val RECHNER_SATZ = "Sind mehrere Rechner online, fragt Jarvis vorher, an welchen."

/** „Opus 5.6“, wie es der Programmierknopf nennt: zieht beim nächsten Opus von selbst mit. */
private val opusName = de.frank.jarvis.faehigkeit.ProgrammiererVorlage.run { MODELL_OPTIONEN.first { it.first == MODELL_OPUS }.second }

@Composable
private fun CadEntwurf(vm: AppViewModel, id: String) {
    val f = LocalFarben.current
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    var e by remember { mutableStateOf(CadSpeicher.laden(app, id)) }
    // Über den Schreiber: Erst nach den noch ausstehenden eigenen Änderungen laden (sonst käme kurz ein älterer Stand zurück).
    // Zählt die eigenen Änderungen: Kommt während des Ladens eine dazu, wäre der geladene Stand schon wieder alt (er verschluckte das Getippte).
    var eigene by remember { mutableIntStateOf(0) }
    LaunchedEffect(CadAuswertung.stand) {
        if (CadAuswertung.stand == 0) return@LaunchedEffect
        while (true) {
            val vorher = eigene
            val geladen = withContext(CadSpeicher.schreiber) { CadSpeicher.laden(app, id) }
            if (eigene == vorher) { e = geladen; break }
        }
    }
    // Was Frank gerade ansieht, ist der aktuelle Entwurf für das Gespräch („A ist 42 Millimeter“).
    LaunchedEffect(id) { withContext(Dispatchers.IO) { CadSitzung.setzeAktuell(app, id) } }
    val entwurf = e ?: run {
        Column { Kopf("Drucker-Skill") { CadAnsicht.entwurfId = null }; Text("Dieser Entwurf ist nicht mehr da.", color = f.textLeise, modifier = Modifier.padding(20.dp)) }
        return
    }
    /**
     * Ändert Anzeige und Speicher mit derselben Regel [wie]: Im Speicher gilt sie für den Stand, der dort gerade liegt. So gehen weder
     * ein Modell noch Maße verloren, die der CAD Skill inzwischen geschickt hat, und es läuft weiter, wenn die Ansicht zugeht.
     */
    fun aendern(wie: (Entwurf) -> Entwurf) {
        val jetzt = System.currentTimeMillis()
        eigene++
        e = e?.let { wie(it).copy(geaendert = jetzt) }
        CadSpeicher.hintergrund.launch { CadSpeicher.aendern(app, id) { wie(it).copy(geaendert = jetzt) } }
    }
    val diktatFeld = "drucker:$id"
    // Kamera und Galerie liefern in diesen Entwurf, solange er offen ist (nicht in den Chat).
    DisposableEffect(id) {
        // Galerie (und ein einzelnes Kamerafoto) liefern in dieses Teil; die Serienfotos schreibt die Kamera selbst hinein (MainActivity).
        vm.anhangUmleitung = { uris -> CadSpeicher.fotosDazu(app, id, uris) { vm.meldung = "Nicht jede Datei ließ sich übernehmen. Möglich sind Fotos und 3D-Dateien (STL, 3MF, OBJ, STEP, AMF, ZIP)." } }
        onDispose {
            vm.anhangUmleitung = null
            // Läuft noch die Aufnahme der Beschreibung: beenden, das Gesprochene kommt beim nächsten Öffnen ins Feld.
            if (vm.antwortDiktatFeld == diktatFeld) vm.antwortAufnahmeBeenden()
        }
    }

    var gewaehlt by remember { mutableStateOf<Int?>(null) }
    val version = gewaehlt?.let { nr -> entwurf.versionen.firstOrNull { it.nr == nr } }
    val angezeigt = version?.let { entwurf.mitVersion(it) } ?: entwurf
    val bearbeitbar = version == null
    var auswahl by remember { mutableStateOf<String?>(null) }
    val pruefung = remember(angezeigt) { pruefen(angezeigt) }
    val geo = remember(angezeigt) { geometrie(angezeigt) }
    val ansichten = remember(geo) { geo?.let { ansichten(it) }.orEmpty() }
    var uebergabe by remember { mutableStateOf<String?>(null) } // "programmierer" | "cad" | "export"
    // Blick, Zoom, Maßanzeige, Auswahl und Vollbild überstehen Drehen und Auf-/Zuklappen des Fold.
    val blick = rememberSaveable(id, saver = Blick.Sicherung) { Blick() }
    // Per Sprache gewünschte Ansicht („Zeig mir den Halter von hinten“): derselbe Weg wie die Knöpfe am Modell.
    LaunchedEffect(CadAnsicht.ansicht) { CadAnsicht.ansicht?.let { blick.ansicht(it); CadAnsicht.ansicht = null } }
    // „Zeig mir nur Maß F“, „im Vollbild“: dieselbe Auswahl und derselbe Schalter wie am Modell.
    LaunchedEffect(CadAnsicht.mass) { CadAnsicht.mass?.let { auswahl = it.ifEmpty { null }; if (it.isEmpty()) blick.ganzesTeil(); CadAnsicht.mass = null } }
    // Wer ein Maß wählt, will es sehen, auch wenn die Maße am Modell ausgeschaltet waren.
    LaunchedEffect(auswahl) { if (auswahl != null) blick.masseAn = true }
    LaunchedEffect(CadAnsicht.vollbild) { CadAnsicht.vollbild?.let { blick.vollbild = it && (geo != null || (entwurf.modell != null && entwurf.bauplan == null)); CadAnsicht.vollbild = null } }
    var loeschenFragen by remember { mutableStateOf(false) }
    var neuFragen by remember { mutableStateOf(false) }
    var nachricht by remember { mutableStateOf("") }
    var astraOffen by rememberSaveable(id) { mutableStateOf(false) }
    /** Auswahl in der Maßliste eines Modells vom CAD Skill: leer = von selbst (bei vielen Maßen zuerst die zu messenden). */
    var massFilter by rememberSaveable(id) { mutableStateOf("") }
    var sendet by remember { mutableStateOf(false) }
    var rechnerFrage by remember { mutableStateOf<RechnerFrage?>(null) }
    // Vor jedem Abschicken: Welche Rechner sind an? Bei mehreren wählt Frank, bei einem geht es gleich dorthin (Franks Wunsch vom 23.12.2026).
    fun rechnerWaehlen(neu: Boolean, weiter: (ziel: String, neueSitzung: Boolean) -> Unit) {
        val gespraech = entwurf.gespraech
        val ergaenzung = !neu && entwurf.sendungen.isNotEmpty() && gespraech.isNotEmpty()
        sendet = true
        vm.druckerLageHolen(gespraech) { lage ->
            val einziger = lage?.da?.singleOrNull()?.kennung
            val laeuft = ergaenzung && vm.druckerSitzungLaeuft(gespraech)
            when {
                lage == null -> { sendet = false; vm.meldung = "Nicht abgeschickt: Der Jarvis-Server antwortet nicht, deshalb ist unklar, welcher Rechner an ist. Bitte gleich noch einmal." }
                lage.da.isEmpty() -> { sendet = false; vm.meldung = "Nicht abgeschickt: Weder Mac noch Windows-PC noch Power-PC ist gerade online. Bitte einen davon einschalten." }
                einziger != null && !(laeuft && lage.neueSitzung(einziger)) -> weiter(einziger, ergaenzung && lage.neueSitzung(einziger))
                else -> rechnerFrage = RechnerFrage(lage, ergaenzung, laeuft, weiter)
            }
        }
    }
    // Immer Opus in Claude Code (Franks Vorgabe vom 22.12.2026); Codex gilt nur für das eine Abschicken und wird nicht gemerkt.
    var cli by remember { mutableStateOf("claude") }
    // Eingesprochenes kommt über das ViewModel an, auch wenn die Ansicht zwischendurch zu war.
    val diktat = vm.antwortDiktate[diktatFeld]
    LaunchedEffect(diktat) {
        if (!diktat.isNullOrBlank()) {
            vm.antwortDiktate.remove(diktatFeld)
            aendern { it.copy(beschreibung = listOf(it.beschreibung.trim(), diktat.trim()).filter { t -> t.isNotEmpty() }.joinToString("\n")) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Kopf(entwurf.name, "Drucker-Skill · " + (if (entwurf.ausIdee) "Entwurf aus Idee · " else "") + "Maße in mm") { CadAnsicht.entwurfId = null }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val breit = maxWidth >= 760.dp
            val druckModell = entwurf.modell?.takeIf { entwurf.bauplan == null && bearbeitbar }
            /** 3D-Modell, Maße und Druck vom CAD Skill. Steht ganz oben, sobald ein Modell da ist: Das ist dann, was Frank sehen und eintragen will. */
            @Composable
            fun ModellTeil(druckModell: DruckModell) {
                val modellDatei = remember(druckModell.datei) { CadSpeicher.modellDatei(app, entwurf) }
                // Ein Wert gilt erst als geändert, wenn er wirklich anders ist (sonst gewönne er grundlos gegen die Seite des CAD Skills).
                fun massSetzen(b: String, wert: Double?) {
                    val t = System.currentTimeMillis()
                    aendern { a -> if (a.mass(b)?.wert == wert) a else a.copy(masse = a.masse.map { x -> if (x.buchstabe == b) x.copy(wert = wert, zeit = t, festgelegt = false) else x }) }
                }
                // Die Schätzung stimmt: als festgelegt übernehmen (nicht gemessen), gleich hier und auf der Seite des CAD Skills.
                fun passt(b: String) { CadSpeicher.hintergrund.launch { CadSpeicher.schaetzungUebernehmen(app, id, setOf(b)) } }
                Abschnitt("3D-Modell vom CAD Skill") {
                    if (blick.vollbild) {
                        Box(Modifier.fillMaxWidth().height(80.dp).clip(RoundedCornerShape(14.dp)).background(f.flaeche).antippen { blick.vollbild = false }, contentAlignment = Alignment.Center) {
                            Text("Im Vollbild geöffnet – antippen zum Zurückkehren", color = f.textLeise, fontSize = 13.sp)
                        }
                    } else DruckModell3D(entwurf, druckModell, modellDatei, blick, Modifier.fillMaxWidth().height(if (breit) 460.dp else 340.dp), auswahl) { auswahl = it }
                    // Das am Modell angetippte Maß gleich hier eintragen (bei vielen Maßen spart das die Suche in der Liste).
                    auswahl?.let { b -> entwurf.mass(b) }?.let { m -> key(m.buchstabe) { ModellMassZeile(m, true, { auswahl = null }, { passt(m.buchstabe) }) { wert -> massSetzen(m.buchstabe, wert) } } }
                        ?: if (druckModell.linien.isNotEmpty()) Text("Buchstaben am Modell oder ein Maß unten antippen: Dann steht nur noch dieses am Modell und erscheint hier zum Eintragen.", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) else Unit
                    if (druckModell.dreiecke > NetzLeser.MAX_DREIECKE) Text("Sehr feines Modell (${druckModell.dreiecke} Dreiecke): Die Anzeige ist ausgedünnt, Form und Größe stimmen; gedruckt wird die Datei in voller Feinheit.",
                        color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    if (druckModell.hinweis.isNotBlank()) Text(druckModell.hinweis, color = f.text, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                    Text("Stand " + SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(druckModell.zeit)) + ". Ein Finger dreht frei, zwei Finger zoomen und verschieben. " +
                        "Die Buchstaben A, B, C … an den Linien sind die Maße unten. Nach geänderten Maßen rechnet der CAD Skill das Modell neu und schickt es wieder.",
                        color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    // Dieselbe Seite wie am Rechner (Maße, Ansichten, Schnitt, „An PrusaSlicer senden“); sie liegt auf Franks Server.
                    if (entwurf.artefakt.isNotEmpty()) Knopf("Artefakt öffnen", Modifier.fillMaxWidth().padding(top = 8.dp), icon = Icons.Rounded.ViewInAr) { ArtefaktSeite.oeffnen(ctx, entwurf.artefakt) }
                    else Text("Das Artefakt lässt sich hier öffnen, sobald der CAD Skill es auf den Server gelegt hat.", color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    if (modellDatei != null) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Knopf("Öffnen", Modifier.weight(1f), icon = Icons.Rounded.ViewInAr, haupt = false) {
                            val i = android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(CadExport.uri(ctx, modellDatei), CadExport.mime(modellDatei))
                                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            try { ctx.startActivity(i) } catch (_: android.content.ActivityNotFoundException) { vm.meldung = "Keine App für diese Datei gefunden. Über „Teilen“ weitergeben." }
                        }
                        Knopf("Teilen", Modifier.weight(1f), icon = Icons.Rounded.IosShare, haupt = false) {
                            val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType(CadExport.mime(modellDatei)).putExtra(android.content.Intent.EXTRA_STREAM, CadExport.uri(ctx, modellDatei))
                                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            runCatching { ctx.startActivity(android.content.Intent.createChooser(i, "3D-Datei teilen").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }
                    }
                }
                val zuMessen = entwurf.masse.filter { it.wert == null && !it.berechnet }
                val eingetragen = entwurf.masse.filter { it.wert != null && !it.berechnet }
                val berechnet = entwurf.masse.filter { it.berechnet }
                if (entwurf.masse.isNotEmpty()) Abschnitt("Maße (${eingetragen.size} von ${zuMessen.size + eingetragen.size} eingetragen" + (if (berechnet.isNotEmpty()) ", ${berechnet.size} berechnet" else "") + ")") {
                    Text("Hier oder auf der Seite des CAD Skills eintragen: Beide Stellen gleichen sich ab, der zuletzt eingetragene Wert gilt.", color = f.textLeise, fontSize = 13.sp)
                    // Läuft der Abgleich am Rechner gerade? Er fragt etwa alle zehn Sekunden; danach richtet sich die Anzeige.
                    val jetzt by produceState(System.currentTimeMillis()) { while (true) { delay(5000); value = System.currentTimeMillis() } }
                    val kontakt = DruckerKontakt.zuletzt[id]
                    val laeuft = kontakt != null && jetzt - kontakt < DruckerKontakt.FRISCH_MS
                    // Werte, die neuer sind als das Modell: Der CAD Skill hat sie noch nicht eingerechnet.
                    val neuere = entwurf.masse.filter { it.zeit > druckModell.zeit && !it.berechnet && it.wert != null }
                    Text(when {
                        laeuft && neuere.isEmpty() -> "● Abgleich mit dem CAD Skill läuft."
                        laeuft -> "● Abgleich läuft: Der CAD Skill rechnet das Modell mit " + neuere.joinToString(", ") { it.buchstabe } + " neu und schickt es von selbst."
                        kontakt != null -> "○ Der CAD Skill gleicht gerade nicht ab (zuletzt " + SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(kontakt)) + " Uhr). Deine Werte bleiben hier gespeichert."
                        else -> "○ Der CAD Skill am Rechner hat sich für dieses Teil noch nicht gemeldet. Deine Werte bleiben hier gespeichert."
                    }, color = if (laeuft) f.erfolg else Color(0xFFE08A1E), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    // Rückfallweg, solange am Rechner kein Abgleich läuft: die geänderten Maße als Ergänzung in die Sitzung des Teils.
                    if (!laeuft && neuere.isNotEmpty()) Knopf("Geänderte Maße an den CAD Skill schicken", Modifier.fillMaxWidth().padding(top = 6.dp),
                        icon = Icons.AutoMirrored.Rounded.Send, haupt = false, unterdruecken = { sendet }) {
                        val stand = entwurf
                        val text = "Maße im Handy geändert: " + neuere.joinToString(", ") { "${it.buchstabe} (${it.name}) = ${mm(it.wert!!)} ${it.einheit}" } +
                            ". Bitte das Modell mit diesen Werten neu rechnen"
                        fun fotos(namen: List<String>) = namen.map { CadSpeicher.foto(app, id, it) }.filter { it.isFile }
                        val dreiD = stand.dateien.map { CadSpeicher.datei(app, id, it) }.filter { it.isFile }
                        // Ohne Gespräch startet druckerErgaenzen gleich den neuen Auftrag, hier also auf einem anderen Rechner als bisher.
                        rechnerWaehlen(neu = false) { ziel, neueSitzung -> vm.druckerErgaenzen(if (neueSitzung) "" else stand.gespraech, CadExport.cadSkillNachtrag(stand, text, 0), emptyList(),
                            ersatz = { vm.druckerAbschicken(CadExport.cadSkillAuftrag(stand, text, fotos(stand.fotos).size, dreiD.map { it.name }, ziel = ziel), fotos(stand.fotos) + dreiD, cli) }) { g, nachtrag ->
                            sendet = false
                            if (g != null) cli = "claude"
                            if (!g.isNullOrEmpty()) {
                                val t = System.currentTimeMillis()
                                CadSpeicher.hintergrund.launch {
                                    CadSpeicher.aendern(app, id) { a -> a.copy(sendungen = a.sendungen + Verlaufseintrag(if (nachtrag) "nachtrag" else "auftrag", text, t), gespraech = g, geaendert = t) }
                                    CadAuswertung.geaendert()
                                }
                                if (nachtrag) vm.meldung = "Die geänderten Maße sind beim CAD Skill."
                            }
                        } }
                    }
                    // Viele Maße (etwa 50): zuerst nur, was Frank messen soll; den Rest rechnet der CAD Skill. Die Auswahl lässt sich umstellen.
                    val wahl = massFilter.ifEmpty { if (entwurf.masse.size > 12 && zuMessen.isNotEmpty()) "offen" else "alle" }
                    if (entwurf.masse.size > 6) Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CadChip("Zu messen (${zuMessen.size})", wahl == "offen") { massFilter = "offen" }
                        CadChip("Eingetragen (${eingetragen.size})", wahl == "eingetragen") { massFilter = "eingetragen" }
                        if (berechnet.isNotEmpty()) CadChip("Berechnet (${berechnet.size})", wahl == "berechnet") { massFilter = "berechnet" }
                        CadChip("Alle (${entwurf.masse.size})", wahl == "alle") { massFilter = "alle" }
                    }
                    // Was in dieser Auswahl einmal zu sehen war, bleibt stehen: Ein Maß verschwindet nicht mitten im Eintragen aus „Zu messen“.
                    val gehalten = remember(wahl) { mutableStateListOf<String>() }
                    val liste = entwurf.masse.filter { m ->
                        m.buchstabe in gehalten || when (wahl) { "offen" -> m.wert == null && !m.berechnet; "eingetragen" -> m.wert != null && !m.berechnet; "berechnet" -> m.berechnet; else -> true }
                    }
                    LaunchedEffect(liste.map { it.buchstabe }) { liste.forEach { if (it.buchstabe !in gehalten) gehalten += it.buchstabe } }
                    if (liste.isEmpty()) Text(if (wahl == "offen") "Alles eingetragen, was zu messen war." else "Keine Maße in dieser Auswahl.", color = f.erfolg, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                    // Maße mit Gruppe („Grundkörper“, „Bohrung 3“) unter ihrer Überschrift, in der Reihenfolge des CAD Skills.
                    liste.groupBy { it.gruppe }.forEach { (gruppe, eigene) ->
                        if (gruppe.isNotEmpty()) Text(gruppe, color = f.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                        eigene.forEach { m -> key(m.buchstabe) { ModellMassZeile(m, auswahl == m.buchstabe, { auswahl = if (auswahl == m.buchstabe) null else m.buchstabe }, { passt(m.buchstabe) }) { wert -> massSetzen(m.buchstabe, wert) } } }
                    }
                }

                // ---- Druck: was der CAD Skill eingestellt hat, und die Übergabe an PrusaSlicer am Rechner
                Abschnitt("Druck") {
                    druckModell.druck.forEach { (name, wert) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Text(name, color = f.textLeise, fontSize = 14.sp, modifier = Modifier.weight(0.4f))
                            Text(wert, color = f.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(0.6f))
                        }
                    }
                    val wunsch = entwurf.oeffnen
                    val jetzt by produceState(System.currentTimeMillis()) { while (true) { delay(2000); value = System.currentTimeMillis() } }
                    val rechnerDa = DruckerKontakt.zuletzt[id]?.let { jetzt - it < DruckerKontakt.FRISCH_MS } == true
                    var getippt by remember { mutableStateOf(false) }
                    val laeuftGerade = getippt || (wunsch?.offen == true && jetzt - wunsch.gewuenscht < 90_000)
                    Knopf(if (laeuftGerade) "Wird am Rechner geöffnet …" else "In PrusaSlicer öffnen", Modifier.fillMaxWidth().padding(top = 8.dp), icon = Icons.Rounded.ViewInAr, unterdruecken = { laeuftGerade }) {
                        getippt = true
                        CadSpeicher.hintergrund.launch {
                            // Ein eben getippter Wert wird erst nach 1,2 s Tipp-Pause gespeichert (ModellMassZeile). Der Wunsch folgt danach, sonst öffnete der Rechner mit dem alten Maß.
                            delay(1300)
                            CadSpeicher.inPrusaSlicerOeffnen(app, id)
                            withContext(Dispatchers.Main) { getippt = false }
                        }
                    }
                    val offen = entwurf.masse.filter { it.wert == null && !it.berechnet }.map { it.buchstabe }
                    Text(when {
                        laeuftGerade && rechnerDa -> "Der CAD Skill am Rechner übernimmt gerade deine Maße und öffnet PrusaSlicer."
                        wunsch?.offen == true -> "Der Rechner hat nicht geantwortet. Er muss an sein und die Maß-Seite dieses Teils gestartet; sonst unten eine Ergänzung abschicken."
                        // Nur kurz nach dem Öffnen: Später verdeckte die alte Meldung, dass der Rechner fehlt oder Maße noch geschätzt sind.
                        wunsch != null && wunsch.meldung.isNotEmpty() && jetzt - wunsch.erledigt < 600_000 -> SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(wunsch.erledigt)) + " Uhr: " + wunsch.meldung
                        !rechnerDa -> "Der Rechner meldet sich gerade nicht. Er muss an sein und die Maß-Seite dieses Teils gestartet."
                        offen.isNotEmpty() -> "Noch geschätzt: " + offen.joinToString(", ") + ". Geöffnet wird mit den Schätzungen."
                        else -> "Öffnet das Teil mit deinen Maßen am Rechner. Gedruckt wird erst, wenn du dort „Jetzt slicen“ und den Druck startest."
                    }, color = if (wunsch?.offen == true && !laeuftGerade) Color(0xFFE08A1E) else f.textLeise, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (druckModell != null) ModellTeil(druckModell)
                // ---- Name und Fotos
                if (bearbeitbar) Eingabe(entwurf.name, { n -> aendern { it.copy(name = n.take(60)) } }, "Name des Teils", Modifier.fillMaxWidth())
                Abschnitt(if (entwurf.dateien.isEmpty()) "Fotos (${entwurf.fotos.size})" else "Fotos (${entwurf.fotos.size}) und 3D-Dateien (${entwurf.dateien.size})") {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        entwurf.fotos.forEach { n ->
                            Box {
                                FotoKachel(CadSpeicher.foto(app, id, n), 96.dp)
                                if (bearbeitbar) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp).clip(CircleShape).background(Color(0xAA000000))
                                    .antippen { aendern { it.copy(fotos = it.fotos - n) }; CadSpeicher.hintergrund.launch { CadSpeicher.foto(app, id, n).delete() } }
                                    .semantics { contentDescription = "Foto entfernen" }, contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    // Fertige 3D-Dateien (etwa von Printables heruntergeladen): gehen beim Abschicken mit an den CAD Skill.
                    entwurf.dateien.forEach { n ->
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(10.dp)).background(f.flaeche).padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.ViewInAr, null, tint = f.primaer, modifier = Modifier.size(22.dp))
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(n, color = f.text, fontSize = 14.sp, maxLines = 2)
                                val groesse = remember(n) { CadSpeicher.datei(app, id, n).length() }
                                Text(n.substringAfterLast('.').uppercase() + " · " + (if (groesse >= 1_048_576) "%.1f MB".format(Locale.GERMANY, groesse / 1_048_576.0) else "${(groesse + 1023) / 1024} KB") +
                                    (if (n in entwurf.fotosGesendet) " · abgeschickt" else ""), color = f.textSchwach, fontSize = 12.sp)
                            }
                            if (bearbeitbar) Box(Modifier.size(32.dp).clip(CircleShape).antippen {
                                aendern { it.copy(dateien = it.dateien - n) }; CadSpeicher.hintergrund.launch { CadSpeicher.datei(app, id, n).delete() }
                            }.semantics { contentDescription = "Datei entfernen" }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Close, null, tint = f.textLeise, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    if (bearbeitbar) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Knopf("Fotos aufnehmen", Modifier.weight(1f), icon = Icons.Rounded.PhotoCamera) { vm.kameraSerieStarten(id) }
                        Knopf("Galerie", Modifier.weight(1f), icon = Icons.Rounded.PhotoLibrary, haupt = false) { vm.fotosAnfragen() }
                        Knopf("Datei", Modifier.weight(1f), icon = Icons.Rounded.ViewInAr, haupt = false) { vm.dateienAnfragen() }
                    }
                    Text("Serienfotos: Nach jedem Foto öffnet sich die Kamera gleich wieder. Einfach weiter fotografieren und am Ende mit Zurück schließen. " +
                        "Mehrere Blickwinkel: schräg von oben, seitlich, von unten. Ein Lineal oder eine Münze daneben hilft beim Schätzen. " +
                        "Datei: eine heruntergeladene 3D-Datei (etwa von Printables: STL, 3MF, OBJ, STEP, AMF oder ZIP) wählen, der CAD Skill übernimmt sie und wandelt sie für PrusaSlicer um.", color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }

                // ---- Beschreibung (einsprechen oder tippen)
                if (bearbeitbar) Abschnitt("Beschreibung") {
                    val nimmtHier = vm.nimmtAuf && vm.antwortDiktatFeld == diktatFeld
                    val schreibtHier = vm.schreibtMit && vm.antwortDiktatFeld == diktatFeld
                    Row(verticalAlignment = Alignment.Top) {
                        Eingabe(entwurf.beschreibung, { t -> aendern { it.copy(beschreibung = t) } },
                            if (entwurf.sendungen.isEmpty()) "Was ist das Teil, was soll es können? Mikrofon antippen und sprechen …" else "Änderungen und Ergänzungen einsprechen …",
                            Modifier.weight(1f), einzeilig = false)
                        Box(Modifier.padding(start = 8.dp).size(52.dp).clip(CircleShape).background(if (nimmtHier) f.gefahr else f.primaer)
                            .antippen { vm.antwortMikrofonTippen(diktatFeld) }
                            .semantics { contentDescription = if (nimmtHier) "Aufnahme beenden" else "Beschreibung einsprechen" }, contentAlignment = Alignment.Center) {
                            if (schreibtHier) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.White)
                            else Icon(if (nimmtHier) Icons.Rounded.Stop else Icons.Rounded.Mic, null, tint = Color.White, modifier = Modifier.size(26.dp))
                        }
                    }
                    Text(when {
                        nimmtHier -> "Aufnahme läuft … Mikrofon noch einmal antippen, dann steht der Text im Feld."
                        schreibtHier -> "Jarvis schreibt mit …"
                        else -> "Mikrofon antippen, sprechen, noch einmal antippen. Jede weitere Aufnahme hängt sich an; du kannst den Text auch von Hand ändern."
                    }, color = if (nimmtHier) f.gefahr else f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    if (entwurf.sendungen.isNotEmpty()) {
                        Text("Schon abgeschickt:", color = f.textLeise, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                        entwurf.sendungen.forEach { s ->
                            Text(SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY).format(Date(s.zeit)) + (if (s.rolle == "nachtrag") " (Ergänzung): " else if (s.rolle == "neu") " (neu eingelesen): " else if (s.rolle == "rechner") " (am Rechner): " else ": ") + s.text,
                                color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }

                // ---- Abschicken an den CAD Skill im CLI
                if (bearbeitbar) Abschnitt(if (entwurf.sendungen.isEmpty()) "Abschicken" else "Ergänzung abschicken") {
                    val erstmals = entwurf.sendungen.isEmpty()
                    val neueFotos = entwurf.fotos.filter { it !in entwurf.fotosGesendet }
                    val neueDateien = entwurf.dateien.filter { it !in entwurf.fotosGesendet }
                    val leer = entwurf.beschreibung.isBlank() && (if (erstmals) entwurf.fotos.isEmpty() && entwurf.dateien.isEmpty() else neueFotos.isEmpty() && neueDateien.isEmpty())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Geht an:", color = f.textLeise, fontSize = 13.sp)
                        CadChip(opusName, cli == "claude") { cli = "claude" }
                        CadChip("Codex (nur diesmal)", cli == "codex") { cli = "codex" }
                    }
                    Knopf(if (erstmals) "An den CAD Skill abschicken" else "Ergänzung an den CAD Skill abschicken", Modifier.fillMaxWidth().padding(top = 8.dp),
                        icon = Icons.AutoMirrored.Rounded.Send, unterdruecken = { leer || sendet || vm.nimmtAuf || vm.schreibtMit }) {
                        rechnerWaehlen(neu = false) { ziel, neueSitzung -> vm.druckerSenden(entwurf, cli, ziel = ziel, neueSitzung = neueSitzung) { sendet = false; cli = "claude" } }
                    }
                    if (sendet) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Wird gesendet …", color = f.text, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
                    }
                    // Noch einmal ganz von vorn: alle Fotos und alles Gesagte, die neue Form ersetzt die alte.
                    if (!erstmals) Knopf("Alles neu einlesen und abschicken", Modifier.fillMaxWidth().padding(top = 8.dp), icon = Icons.Rounded.Refresh, haupt = false,
                        unterdruecken = { sendet || vm.nimmtAuf || vm.schreibtMit }) { neuFragen = true }
                    Text(when {
                        erstmals -> "Fotos, 3D-Dateien und Beschreibung gehen als Auftrag an den CAD Skill im CLI. Jarvis wechselt dafür ins Gespräch der Sitzung; das fertige 3D-Modell erscheint danach hier beim Teil. $RECHNER_SATZ"
                        entwurf.modell == null -> "Abgeschickt. Das 3D-Modell erscheint hier, sobald der CAD Skill es zurückschickt. Ergänzungen (Text, ${neueFotos.size} neue(s) Foto(s)) gehen in dieselbe Sitzung. $RECHNER_SATZ"
                        else -> "Ergänzungen (Text, ${neueFotos.size} neue(s) Foto(s)) gehen in dieselbe Sitzung; danach ersetzt das geänderte Modell das bisherige, auch am Rechner. " +
                            "„Alles neu einlesen“ schickt alle ${entwurf.fotos.size} Fotos und alle Beschreibungen noch einmal. $RECHNER_SATZ"
                    }, color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }

                // ---- Astra (bisheriger Weg im Handy): nur noch auf Wunsch oder bei Entwürfen, die so entstanden sind
                val astraSichtbar = entwurf.bauplan != null || entwurf.fragen.isNotEmpty() || astraOffen || CadAuswertung.laeuft[id] != null
                // Ein Teil mit Modell vom CAD Skill bearbeitet nur dieser weiter (Astra ersetzte sonst Modell und Maße durch einen eigenen Bauplan).
                if (bearbeitbar && !astraSichtbar && entwurf.modell == null) Text("Stattdessen im Handy mit GPT-6.3 Astra entwerfen (bisheriger Weg)", color = f.textLeise, fontSize = 13.sp,
                    modifier = Modifier.antippen { astraOffen = true }.padding(vertical = 6.dp))
                if (bearbeitbar && astraSichtbar) Abschnitt("Im Handy mit GPT-6.3 Astra entwerfen") {
                    val start = CadAuswertung.laeuft[id]
                    if (start != null) {
                        var sek by remember { mutableIntStateOf(0) }
                        LaunchedEffect(start) { while (true) { sek = ((System.currentTimeMillis() - start) / 1000).toInt(); delay(1000) } }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text((if (entwurf.fotos.isEmpty()) "Astra entwirft das Teil … " else "Astra wertet ${entwurf.fotos.size} Foto(s) aus … ") + "$sek s", color = f.text, fontSize = 14.sp, modifier = Modifier.padding(start = 10.dp))
                        }
                    } else {
                        val platz = when {
                            entwurf.fragen.isNotEmpty() -> "Antwort auf Astras Fragen"
                            entwurf.fotos.isEmpty() && entwurf.bauplan == null -> "Objektidee beschreiben (ohne Fotos) …"
                            else -> "Optional: Hinweis an Astra"
                        }
                        Eingabe(nachricht, { nachricht = it }, platz, Modifier.fillMaxWidth(), einzeilig = false)
                        Knopf(if (entwurf.bauplan == null) (if (entwurf.fotos.isEmpty()) "Entwurf mit Astra beginnen" else "Fotos mit Astra auswerten") else "Erneut mit Astra auswerten",
                            Modifier.fillMaxWidth().padding(top = 8.dp),
                            unterdruecken = { entwurf.fotos.isEmpty() && entwurf.idee.isBlank() && nachricht.isBlank() }) {
                            // Auswertung im Handy nur mit GPT-6.3 Astra: Modellwahl umstellen (Hinweis im Chat); ohne ChatGPT-Anmeldung nichts starten.
                            if (!vm.astraFuerCad()) return@Knopf
                            val text = nachricht.trim()
                            nachricht = ""
                            scope.launch {
                                // Ohne Fotos begonnen: Die erste Beschreibung ist die Objektidee, alle Zahlen bleiben Vorschläge.
                                if (entwurf.fotos.isEmpty() && entwurf.idee.isBlank() && text.isNotEmpty()) {
                                    withContext(CadSpeicher.schreiber) { CadSpeicher.aendern(app, id) { it.copy(ausIdee = true, idee = text, geaendert = System.currentTimeMillis()) } }?.let { e = it }
                                }
                                // Scheitert die Auswertung, kommt Franks Text ins Feld zurück (sonst wäre seine Antwort verloren).
                                val lauf = CadAuswertung.starten(app, vm.kiZugang, id, text)
                                if (lauf.await().isFailure && nachricht.isBlank()) nachricht = text
                            }
                        }
                        if (entwurf.fotos.isEmpty() && entwurf.idee.isBlank()) Text("Fotos aufnehmen oder die Objektidee beschreiben.", color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    CadAuswertung.fehler[id]?.let { Text(it, color = f.gefahr, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
                    if (entwurf.erkannt.isNotBlank()) Text(entwurf.erkannt, color = f.text, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                    if (entwurf.nichtAbbildbar.isNotBlank()) Text("Nicht abbildbar: " + entwurf.nichtAbbildbar, color = f.gefahr, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                    entwurf.fragen.forEach { q ->
                        Text((if (q.art == "foto") "📷 " else if (q.art == "mass") "📏 " else "❓ ") + q.text, color = Color(0xFFE08A1E), fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                }

                // ---- Versionen
                if (entwurf.versionen.isNotEmpty() || entwurf.bauplan != null) Abschnitt("Version") {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CadChip(if (entwurf.letzteVersionGleich() != null) "Arbeitsstand (= V${entwurf.letzteVersionGleich()!!.nr})" else "Arbeitsstand", gewaehlt == null) { gewaehlt = null }
                        entwurf.versionen.reversed().forEach { v -> CadChip("V${v.nr}", gewaehlt == v.nr) { gewaehlt = v.nr } }
                    }
                    if (version != null) {
                        Text("Version ${version.nr} vom ${SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(version.zeit))} (${version.anlass}) – nur ansehen. Übergabe und Export nehmen genau diese Version.",
                            color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        Knopf("Als Arbeitsstand übernehmen", Modifier.padding(top = 6.dp), haupt = false) {
                            // Der bisherige Arbeitsstand geht nicht verloren: vorher als Version sichern, falls er sich unterscheidet.
                            val t = System.currentTimeMillis()
                            aendern { it.versionSichern("vor Rückgriff auf V${version.nr}", t).first.copy(bauplan = version.bauplan, masse = version.masse, annahmen = version.annahmen) }; gewaehlt = null
                        }
                    } else if (entwurf.bauplan != null && entwurf.letzteVersionGleich() == null) {
                        Knopf("Als Version sichern", Modifier.padding(top = 6.dp), haupt = false) { val t = System.currentTimeMillis(); aendern { it.versionSichern("von Hand gesichert", t).first } }
                    }
                }

                // ---- Gesicherter Stand eines Modells vom CAD Skill (Version ohne Bauplan): die Maße zum Nachlesen
                if (version != null && angezeigt.bauplan == null && angezeigt.masse.isNotEmpty()) Abschnitt("Maße dieser Version") {
                    angezeigt.masse.forEach { m ->
                        Text("${m.buchstabe}  ${m.name}: " + (m.wert?.let { mm(it) + " " + m.einheit + if (m.berechnet) " (berechnet)" else "" } ?: m.schaetzung?.let { "≈ " + mm(it) + " " + m.einheit + " (geschätzt)" } ?: "offen"),
                            color = f.text, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                }

                // ---- Prüfung
                if (angezeigt.bauplan != null) Abschnitt("Prüfung") {
                    pruefung.widersprueche.forEach { Text("⚠ " + it.text, color = f.gefahr, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp)) }
                    if (angezeigt.bauplan is Bauplan.Freiform) Text(FREIFORM_HINWEIS, color = Color(0xFFE08A1E), fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
                    if (pruefung.ungemessen.isNotEmpty()) Text((if (angezeigt.ausIdee) "Noch festzulegen: " else "Noch zu messen: ") + pruefung.ungemessen.joinToString(", ") + ". STEP, 3MF und STL gibt es erst, wenn alle feststehen.",
                        color = Color(0xFFE08A1E), fontSize = 14.sp)
                    if (pruefung.fehlend.isNotEmpty()) Text("Ohne Wert (Vorschau mit Platzhalter ${mm(PLATZHALTER)} mm): " + pruefung.fehlend.joinToString(", "), color = f.gefahr, fontSize = 13.sp)
                    if (pruefung.exportbereit) Text(if (angezeigt.ausIdee) "Alle Maße festgelegt und widerspruchsfrei." else "Alle Maße gemessen und widerspruchsfrei.", color = f.erfolg, fontSize = 14.sp)
                    angezeigt.annahmen.forEach { Text("Annahme: $it", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp)) }
                }

                // ---- Ansichten
                if (ansichten.isNotEmpty()) {
                    Text("Ansichten – Buchstabe antippen, um das Maß zu wählen", color = f.textLeise, fontSize = 13.sp)
                    val spalten = if (breit) 2 else 1
                    ansichten.chunked(spalten).forEach { reihe ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            reihe.forEach { a -> AnsichtBild(a, angezeigt, auswahl, Modifier.weight(1f).height(if (breit) 340.dp else 300.dp)) { auswahl = it } }
                            if (reihe.size < spalten) Spacer(Modifier.weight(1f))
                        }
                    }
                }

                // ---- Maße
                if (angezeigt.bauplan != null) Abschnitt("Maße (mm)") {
                    val benutzt = angezeigt.benutzt
                    angezeigt.masse.filter { it.buchstabe in benutzt }.forEach { m ->
                        MassZeile(m, angezeigt.wertWort(m), auswahl == m.buchstabe, bearbeitbar, { auswahl = m.buchstabe }) { wert ->
                            val t = System.currentTimeMillis()
                            // Ein gleicher Wert (etwa nur ein Komma dahinter getippt) ändert nichts, auch nicht den Versionsstand.
                            aendern { if (it.mass(m.buchstabe)?.wert == wert) it else it.mitWert(m.buchstabe, wert, t) }
                        }
                    }
                    angezeigt.masse.filter { it.buchstabe !in benutzt }.forEach { m ->
                        Text("${m.buchstabe} (${m.name}): ${m.wert?.let { mm(it) + " mm" } ?: "-"} – im aktuellen Bauplan nicht mehr verwendet", color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }

                // ---- 3D-Ansicht
                if (geo != null) Abschnitt("3D-Ansicht") {
                    if (blick.vollbild) {
                        Box(Modifier.fillMaxWidth().height(80.dp).clip(RoundedCornerShape(14.dp)).background(f.flaeche).antippen { blick.vollbild = false }, contentAlignment = Alignment.Center) {
                            Text("Im Vollbild geöffnet – antippen zum Zurückkehren", color = f.textLeise, fontSize = 13.sp)
                        }
                    } else {
                        CadModell3D(angezeigt, geo, blick, Modifier.fillMaxWidth().height(if (breit) 460.dp else 340.dp), CadSpeicher.ordner(app, id))
                    }
                    Text("Ein Finger dreht frei in alle Richtungen, zwei Finger zoomen." + (if (angezeigt.bauplan is Bauplan.Freiform) " „Draht“ zeigt die Rundungen als Linien, „1:1“ die echte Größe." else " Loch, Bohrung oder Außenstufe antippen, um sie für eine Passprobe zu wählen.") +
                        if (pruefung.fehlend.isNotEmpty()) " Schematisch: Platzhalter für " + pruefung.fehlend.joinToString(", ") + "." else if (pruefung.ungemessen.isNotEmpty()) " Mit Schätzungen für " + pruefung.ungemessen.joinToString(", ") + " (Passprobe erst mit echten Maßen)." else "",
                        color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }

                // ---- Übergabe und Export
                if (angezeigt.bauplan != null) Abschnitt("Übergabe und Export") {
                    Text(if (version != null) "Gilt für Version ${version.nr}." else "Der Arbeitsstand wird dabei als Version gesichert (falls geändert); übergeben wird genau diese Version.",
                        color = f.textLeise, fontSize = 13.sp)
                    Knopf("An JARVIS-Programmierer", Modifier.fillMaxWidth().padding(top = 8.dp), icon = Icons.Rounded.Code) { uebergabe = "programmierer" }
                    Knopf("In CAD öffnen / an CAD übergeben", Modifier.fillMaxWidth().padding(top = 8.dp), icon = Icons.Rounded.ViewInAr, haupt = false) { uebergabe = "cad" }
                    Knopf("Exportieren (Ablage und Teilen)", Modifier.fillMaxWidth().padding(top = 8.dp), icon = Icons.Rounded.SaveAlt, haupt = false) { uebergabe = "export" }
                }

                Knopf("Entwurf löschen", Modifier.fillMaxWidth(), icon = Icons.Rounded.Delete, haupt = false, farbe = f.gefahr) { loeschenFragen = true }
                Spacer(Modifier.height(60.dp))
            }
        }
    }

    if (neuFragen) AlertDialog(
        onDismissRequest = { neuFragen = false },
        title = { Text("Alles neu einlesen?") },
        text = { Text("Alle ${entwurf.fotos.size} Fotos" + (if (entwurf.dateien.isEmpty()) "" else ", ${entwurf.dateien.size} 3D-Datei(en)") + " und alle Beschreibungen gehen noch einmal an den CAD Skill ($opusName). " +
            "Er konstruiert das Teil von Grund auf neu; die neue Form ersetzt die alte. Deine gemessenen Maße gelten weiter." +
            (if (vm.druckerSitzungLaeuft(entwurf.gespraech)) "\n\nAchtung: Zu diesem Teil arbeitet gerade noch eine Sitzung oder sie wartet auf deine Antwort. Lass sie besser erst fertig werden." else "")) },
        confirmButton = { TextButton({ neuFragen = false; rechnerWaehlen(neu = true) { ziel, _ -> vm.druckerSenden(entwurf, cli, neuEinlesen = true, ziel = ziel) { sendet = false; cli = "claude" } } }) { Text("Neu einlesen") } },
        dismissButton = { TextButton({ neuFragen = false }) { Text("Abbrechen") } },
    )

    rechnerFrage?.let { frage ->
        AlertDialog(
            onDismissRequest = { rechnerFrage = null; sendet = false },
            title = { Text("An welchen Rechner?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (frage.lage.da.size == 1) "Gerade ist nur dieser Rechner online:" else "Diese Rechner sind gerade online:")
                    frage.lage.da.forEach { r ->
                        val neueSitzung = frage.ergaenzung && frage.lage.neueSitzung(r.kennung)
                        Knopf(r.titel, Modifier.fillMaxWidth()) { rechnerFrage = null; frage.weiter(r.kennung, neueSitzung) }
                        if (frage.ergaenzung) Text(if (neueSitzung) "Neue Sitzung; das Projekt kommt vom Server." else "Hier liegt die bisherige Sitzung, sie arbeitet weiter.", fontSize = 12.sp)
                    }
                    if (frage.laeuft && frage.lage.da.any { frage.lage.neueSitzung(it.kennung) }) Text("Achtung: An diesem Teil arbeitet noch eine Sitzung, oder sie wartet auf deine Antwort. " +
                        "Eine zweite auf einem anderen Rechner überschreibt ihre Form.", color = LocalFarben.current.gefahr, fontSize = 13.sp)
                }
            },
            confirmButton = {},
            dismissButton = { TextButton({ rechnerFrage = null; sendet = false }) { Text("Abbrechen") } },
        )
    }

    if (loeschenFragen) AlertDialog(
        onDismissRequest = { loeschenFragen = false },
        title = { Text("Entwurf löschen?") },
        text = { Text("„${entwurf.name}“ mit Fotos, Maßen und allen Versionen wird gelöscht, auch sein Artefakt auf dem Server. Dateien in der Ablage bleiben.") },
        confirmButton = { TextButton({
            loeschenFragen = false
            // Über denselben Schreiber: Ausstehendes Speichern läuft vorher; danach lädt die Übersicht ohne den Entwurf.
            CadAuswertung.laeuft.remove(id)
            scope.launch(CadSpeicher.schreiber) { CadSpeicher.loeschen(app, id); CadAuswertung.geaendert() }
            CadAnsicht.entwurfId = null
        }) { Text("Löschen") } },
        dismissButton = { TextButton({ loeschenFragen = false }) { Text("Abbrechen") } },
    )

    // Kein Modell mehr (Widerspruch): Vollbild schließen, damit es später nicht ungefragt wieder aufgeht.
    LaunchedEffect(geo == null, entwurf.modell == null) { if (geo == null && (entwurf.modell == null || entwurf.bauplan != null)) blick.vollbild = false }
    if (blick.vollbild && geo != null) CadModell3DVollbild(angezeigt, geo, blick, CadSpeicher.ordner(app, id))
    // Vollbild des Modells vom CAD Skill (ohne Bauplan gibt es keine Geometrie aus dem Handy).
    entwurf.modell?.takeIf { blick.vollbild && geo == null && entwurf.bauplan == null }?.let { m -> DruckModell3DVollbild(entwurf, m, CadSpeicher.modellDatei(app, entwurf), blick, auswahl) { auswahl = it } }

    uebergabe?.let { art ->
        UebergabeDialog(vm, art, entwurf, version, onSichern = { neu -> aendern { if (it.versionen.size < neu.versionen.size) it.copy(versionen = neu.versionen) else it } }) { uebergabe = null }
    }
}

@Composable
private fun Abschnitt(titel: String, inhalt: @Composable ColumnScope.() -> Unit) {
    val f = LocalFarben.current
    Column(Modifier.fillMaxWidth().glas(f, 18.dp, erhoeht = 0.6f).padding(14.dp)) {
        Text(titel, color = f.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
        inhalt()
    }
}

@Composable
private fun CadChip(text: String, aktiv: Boolean, aktion: () -> Unit) {
    val f = LocalFarben.current
    Box(Modifier.clip(RoundedCornerShape(16.dp)).background(if (aktiv) f.primaer else f.flaeche).antippen { aktion() }.padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(text, color = if (aktiv) f.aufPrimaer else f.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AnsichtBild(a: Ansicht, e: Entwurf, auswahl: String?, modifier: Modifier, waehlen: (String) -> Unit) {
    val dichte = LocalDensity.current.density
    val treffer = remember { mutableStateListOf<Treffer>() }
    Canvas(modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, Color(0x33000000), RoundedCornerShape(12.dp))
        .pointerInput(a, e) { detectTapGestures { p -> treffer.firstOrNull { p.x in it.x..(it.x + it.w) && p.y in it.y..(it.y + it.h) }?.let { waehlen(it.buchstabe) } } }
        .semantics { contentDescription = a.titel + ", Maße " + a.masse.joinToString(", ") { ZeichnungMaler.beschriftung(e, it.buchstabe, it.durchmesser).first } }) {
        drawIntoCanvas { c ->
            val t = ZeichnungMaler.male(a, e, CanvasFlaeche(c.nativeCanvas), 0f, 0f, size.width, size.height, dichte * 0.95f, auswahl)
            treffer.clear(); treffer.addAll(t)
        }
    }
}

@Composable
private fun MassZeile(m: Mass, wertWort: String, gewaehlt: Boolean, bearbeitbar: Boolean, waehlen: () -> Unit, setzen: (Double?) -> Unit) {
    val f = LocalFarben.current
    val farbe = Color(ZeichnungMaler.farbe(m.status))
    var text by remember(m.buchstabe, m.wert) { mutableStateOf(m.wert?.let { mm(it) } ?: "") }
    val ungueltig = text.isNotBlank() && (mmLesen(text)?.let { it <= 0 } ?: true)
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp))
        .background(if (gewaehlt) Color(0x33C026D3) else Color.Transparent).antippen(haptik = false) { waehlen() }.padding(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (gewaehlt) Color(ZeichnungMaler.AUSWAHL) else farbe), contentAlignment = Alignment.Center) {
            Text(m.buchstabe, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(m.name, color = f.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (m.messhinweis.isNotBlank()) Text(m.messhinweis, color = f.textLeise, fontSize = 12.sp)
            val stand = when (m.status) {
                MassStatus.GEMESSEN -> wertWort + (m.schaetzung?.takeIf { !m.festgelegt }?.let { " · " + (if (m.schaetzart == Schaetzart.VORSCHLAG) "Vorschlag" else "Foto-Schätzung") + " ≈ ${mm(it)}" } ?: "")
                MassStatus.GESCHAETZT -> "≈ ${mm(m.schaetzung!!)} mm, ${m.schaetzart.titel}, nicht gemessen – " + if (m.schaetzart == Schaetzart.VORSCHLAG) "bitte festlegen" else "bitte messen"
                MassStatus.FEHLT -> "offen – bitte " + if (wertWort == "festgelegt") "festlegen" else "messen"
            }
            Text(stand, color = farbe, fontSize = 12.sp)
        }
        if (bearbeitbar) Eingabe(text, { neu ->
            text = neu
            val v = mmLesen(neu)
            if (neu.isBlank()) setzen(null) else if (v != null && v > 0) setzen(v)
        }, "mm", Modifier.width(96.dp).then(if (ungueltig) Modifier.border(1.dp, f.gefahr, RoundedCornerShape(16.dp)) else Modifier), tastatur = KeyboardType.Decimal)
        else Text(m.wert?.let { mm(it) } ?: m.schaetzung?.let { "≈" + mm(it) } ?: "?", color = farbe, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

/** Ein Maß eines Modells vom CAD Skill: Frank trägt den Wert ein; berechnete Maße sind nur Anzeige. Min und Max warnen, sperren aber nicht. */
@Composable
private fun ModellMassZeile(m: Mass, gewaehlt: Boolean, waehlen: () -> Unit, passt: () -> Unit, setzen: (Double?) -> Unit) {
    val f = LocalFarben.current
    val farbe = Color(ZeichnungMaler.farbe(m.status))
    var text by remember(m.buchstabe, m.wert) { mutableStateOf(m.wert?.let { mm(it) } ?: "") }
    val zahl = mmLesen(text)
    fun gueltig(v: Double) = if (m.einheit == "mm") v > 0 else v >= 0
    val ungueltig = text.isNotBlank() && (zahl == null || !gueltig(zahl))
    val ausserhalb = zahl != null && ((m.min != null && zahl < m.min) || (m.max != null && zahl > m.max))
    // Übernommen wird erst nach einer kurzen Tipp-Pause (oder beim Verlassen): Zwischenstände wie „4“ auf dem Weg zu „45“ gingen sonst
    // als Messwert an die Seite des CAD Skills, der das Modell damit neu rechnete.
    val aktuellSetzen by rememberUpdatedState(setzen)
    var wartet by remember(m.buchstabe) { mutableStateOf(false) }
    fun uebernehmen() {
        if (!wartet) return
        wartet = false
        val v = mmLesen(text)
        if (text.isBlank()) aktuellSetzen(null) else if (v != null && gueltig(v)) aktuellSetzen(v)
    }
    LaunchedEffect(text, wartet) { if (wartet) { delay(1200); uebernehmen() } }
    // Beim Verlassen gilt die Eingabe dieses Augenblicks (nicht die der ersten Anzeige): Ein schnelles Zurück verliert nichts.
    val zumSchluss by rememberUpdatedState({ uebernehmen() })
    DisposableEffect(m.buchstabe) { onDispose { zumSchluss() } }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp))
        .background(if (gewaehlt) Color(0x33C026D3) else Color.Transparent).antippen(haptik = false) { waehlen() }.padding(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (gewaehlt) Color(ZeichnungMaler.AUSWAHL) else farbe), contentAlignment = Alignment.Center) {
            Text(m.buchstabe, color = Color.White, fontSize = if (m.buchstabe.length > 1) 15.sp else 18.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(m.name, color = f.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (m.messhinweis.isNotBlank()) Text(m.messhinweis, color = f.textLeise, fontSize = 12.sp)
            val stand = when {
                m.berechnet -> "berechnet" + (if (m.grund.isNotBlank()) ": " + m.grund else "") + " – kommt von der Seite des CAD Skills"
                m.wert != null -> (if (m.festgelegt) "festgelegt (übernommene Schätzung, nicht gemessen)" else "gemessen") + (m.schaetzung?.let { " · Schätzung ≈ ${mm(it)}" } ?: "")
                m.schaetzung != null -> "≈ ${mm(m.schaetzung)} ${m.einheit} geschätzt: messen oder „passt“"
                else -> "offen – bitte messen"
            }
            Text(stand, color = farbe, fontSize = 12.sp)
            if (ausserhalb) Text("Außerhalb des erwarteten Bereichs" + (m.min?.let { " ab ${mm(it)}" } ?: "") + (m.max?.let { " bis ${mm(it)}" } ?: "") + " ${m.einheit}", color = f.gefahr, fontSize = 12.sp)
        }
        // Nur solange nichts getippt ist: Der Knopf soll eine begonnene Eingabe nie überschreiben.
        if (m.wert == null && m.schaetzung != null && !m.berechnet && text.isBlank()) Box(Modifier.padding(end = 8.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, f.erfolg, RoundedCornerShape(16.dp))
            .antippen { passt() }.semantics { contentDescription = "Schätzung für ${m.buchstabe} übernehmen" }.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text("passt", color = f.erfolg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        if (m.berechnet) Text((m.wert?.let { mm(it) } ?: "?") + " " + m.einheit, color = farbe, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        else Eingabe(text, { neu -> text = neu; wartet = true }, m.einheit, Modifier.width(96.dp).then(if (ungueltig) Modifier.border(1.dp, f.gefahr, RoundedCornerShape(16.dp)) else Modifier), tastatur = KeyboardType.Decimal)
    }
}

/**
 * Übergabe genau einer Version: Arbeitsstand wird bei Bedarf als Version gesichert, das Paket entsteht nur aus dieser Version.
 * Referenzfotos gehen nur mit, wenn Frank sie hier ausdrücklich auswählt.
 */
@Composable
private fun UebergabeDialog(vm: AppViewModel, art: String, entwurf: Entwurf, version: CadVersion?, onSichern: (Entwurf) -> Unit, schliessen: () -> Unit) {
    val f = LocalFarben.current
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    val fotosGewaehlt = remember { mutableStateListOf<String>() }
    var paket by remember { mutableStateOf<CadPaket?>(null) }
    var meldung by remember { mutableStateOf<String?>(null) }
    var arbeitet by remember { mutableStateOf(false) }
    val titel = when (art) { "programmierer" -> "An JARVIS-Programmierer"; "cad" -> "In CAD öffnen / an CAD übergeben"; else -> "Exportieren" }

    fun mitPaket(aktion: suspend (CadPaket, List<File>) -> Unit) {
        if (arbeitet) return
        arbeitet = true
        scope.launch {
            try {
                val (basis, v) = if (version != null) entwurf to version else entwurf.versionSichern(titel).also { onSichern(it.first) }
                val p = paket?.takeIf { it.version.nr == v.nr } ?: withContext(Dispatchers.IO) { CadExport.paket(app, basis, v) }
                paket = p
                val fotos = fotosGewaehlt.map { CadSpeicher.foto(app, entwurf.id, it) }.filter { it.isFile }
                aktion(p, fotos)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                meldung = "Fehlgeschlagen: " + (t.message ?: t.javaClass.simpleName)
            } finally { arbeitet = false }
        }
    }

    AlertDialog(
        onDismissRequest = schliessen,
        title = { Text(titel) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val nr = version?.nr ?: (entwurf.letzteVersionGleich()?.nr ?: ((entwurf.versionen.maxOfOrNull { it.nr } ?: 0) + 1))
                Text("Version $nr: bemaßte Ansichten (PDF, SVG), Buchstaben-Maßtabelle in mm, parametrische Quelle (JSON, OpenSCAD)" +
                    " und – wenn alle Maße gemessen sind – STEP, 3MF und STL.", fontSize = 14.sp)
                val pr = pruefen(version?.let { entwurf.mitVersion(it) } ?: entwurf)
                if (!pr.exportbereit) Text("Noch nicht alle Maße gemessen oder widerspruchsfrei (${(pr.ungemessen + pr.widersprueche.flatMap { it.buchstaben }).distinct().joinToString(", ")}): " +
                    "Es gehen nur Zeichnung, Maßtabelle und Quelle mit; offene und geschätzte Maße sind darin gekennzeichnet.", color = Color(0xFFE08A1E), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                if (art != "export" || entwurf.fotos.isNotEmpty()) {
                    Text("Referenzfotos mitgeben (nur ausgewählte):", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                    if (entwurf.fotos.isEmpty()) Text("Keine Fotos im Entwurf.", fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        entwurf.fotos.forEach { n ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                FotoKachel(CadSpeicher.foto(app, entwurf.id, n), 64.dp)
                                Checkbox(n in fotosGewaehlt, { an -> if (an) fotosGewaehlt += n else fotosGewaehlt -= n })
                            }
                        }
                    }
                }
                meldung?.let { Text(it, color = if (it.startsWith("Keine") || it.startsWith("Fehl")) f.gefahr else f.erfolg, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
                if (arbeitet) CircularProgressIndicator(Modifier.padding(top = 8.dp).size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.height(8.dp))
                when (art) {
                    "programmierer" -> Knopf("Als Programmierauftrag vorbereiten", Modifier.fillMaxWidth(), icon = Icons.Rounded.Code) {
                        mitPaket { p, fotos ->
                            val ok = vm.cadAnProgrammierer(CadExport.programmiererAuftrag(p, fotos.size), p.dateien + fotos)
                            if (ok) schliessen() else meldung = "Gerade läuft ein Gespräch oder eine Aufnahme. Bitte gleich noch einmal."
                        }
                    }
                    "cad" -> {
                        Knopf("In CAD-App öffnen (STEP)", Modifier.fillMaxWidth(), icon = Icons.Rounded.ViewInAr) {
                            mitPaket { p, _ ->
                                when {
                                    !p.cadDateien -> meldung = "Keine CAD-Datei: Erst alle Maße messen. Zeichnung und Maßtabelle kannst du exportieren."
                                    !CadExport.inCadOeffnen(ctx, p) -> meldung = "Keine CAD-App auf diesem Gerät gefunden, die STEP oder 3MF öffnet. Nimm „Exportieren“: Die Dateien landen in der Ablage und damit auch am Mac und PC."
                                    else -> meldung = "An die CAD-App übergeben (Version ${p.version.nr}). Gedruckt wird nichts automatisch."
                                }
                            }
                        }
                        Knopf("An CAD-App übergeben (Teilen)", Modifier.fillMaxWidth().padding(top = 8.dp), icon = Icons.Rounded.IosShare, haupt = false) {
                            mitPaket { p, fotos -> CadExport.teilen(ctx, p, fotos); meldung = "Teilen geöffnet mit allen Dateien von Version ${p.version.nr}." }
                        }
                        Knopf("Stattdessen exportieren", Modifier.fillMaxWidth().padding(top = 8.dp), icon = Icons.Rounded.SaveAlt, haupt = false) {
                            mitPaket { p, fotos -> val t = withContext(Dispatchers.IO) { CadExport.inAblage(app, p, fotos) }; meldung = "In der Ablage unter „$t“." }
                        }
                    }
                    else -> {
                        Knopf("In die Ablage (auch Mac und PC)", Modifier.fillMaxWidth(), icon = Icons.Rounded.SaveAlt) {
                            mitPaket { p, fotos -> val t = withContext(Dispatchers.IO) { CadExport.inAblage(app, p, fotos) }; meldung = "In der Ablage unter „$t“ (${p.dateien.size + fotos.size} Dateien)." }
                        }
                        Knopf("Teilen …", Modifier.fillMaxWidth().padding(top = 8.dp), icon = Icons.Rounded.IosShare, haupt = false) {
                            mitPaket { p, fotos -> CadExport.teilen(ctx, p, fotos) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(schliessen) { Text("Schließen") } },
    )
}
