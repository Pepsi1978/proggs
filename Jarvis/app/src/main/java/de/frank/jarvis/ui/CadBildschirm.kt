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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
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

/** CAD Skill: Übersicht der Entwürfe und der vollständige Arbeitsablauf je Teil. */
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
    LaunchedEffect(CadAuswertung.stand) { liste = withContext(Dispatchers.IO) { CadSpeicher.alle(ctx) } }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        Kopf("CAD Skill", "Fotos oder Idee → bemaßte Zeichnung, 3D-Modell, STEP, 3MF/STL") { CadAnsicht.schliessen() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Fotografiere ein einfaches Teil (Kappe, Abstandshalter, Hülse, Lochplatte) aus mehreren Richtungen oder beschreibe eine Objektidee. GPT-6.3 Astra schlägt Form und Messstellen vor; " +
                "du misst oder legst die Buchstaben-Maße in mm fest. Deine Werte sind verbindlich, Schätzungen und Vorschläge bleiben gekennzeichnet. Im Gespräch: „Mach mit dem CAD Skill …“, „A ist 42 Millimeter“.", color = f.textLeise, fontSize = 14.sp)
            Knopf("Neues Teil", Modifier.fillMaxWidth(), icon = Icons.Rounded.Add) {
                scope.launch { val e = withContext(Dispatchers.IO) { CadSpeicher.neu(ctx) }; CadAnsicht.entwurfId = e.id }
            }
            liste.forEach { e ->
                val pr = remember(e) { pruefen(e) }
                Row(Modifier.fillMaxWidth().glas(f, 18.dp).antippen { CadAnsicht.entwurfId = e.id }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    FotoKachel(CadSpeicher.foto(ctx, e.id, e.fotos.firstOrNull() ?: "-"), 64.dp)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(e.name, color = f.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        val stand = when {
                            e.bauplan == null -> "${e.fotos.size} Foto(s), noch nicht ausgewertet"
                            pr.widersprueche.isNotEmpty() -> "Widerspruch in den Maßen"
                            pr.exportbereit -> "Alle Maße gemessen · ${e.versionen.size} Version(en)"
                            else -> "Noch zu messen: " + pr.ungemessen.joinToString(", ")
                        }
                        Text(stand, color = if (pr.exportbereit) f.erfolg else f.textLeise, fontSize = 13.sp)
                        Text(SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(e.geaendert)), color = f.textSchwach, fontSize = 12.sp)
                    }
                    if (CadAuswertung.laeuft.containsKey(e.id)) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            }
            Spacer(Modifier.height(40.dp))
        }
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

@Composable
private fun CadEntwurf(vm: AppViewModel, id: String) {
    val f = LocalFarben.current
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    var e by remember { mutableStateOf(CadSpeicher.laden(app, id)) }
    LaunchedEffect(CadAuswertung.stand) { if (CadAuswertung.stand > 0) e = withContext(Dispatchers.IO) { CadSpeicher.laden(app, id) } }
    // Was Frank gerade ansieht, ist der aktuelle Entwurf für das Gespräch („A ist 42 Millimeter“).
    LaunchedEffect(id) { withContext(Dispatchers.IO) { CadSitzung.setzeAktuell(app, id) } }
    val entwurf = e ?: run {
        Column { Kopf("CAD Skill") { CadAnsicht.entwurfId = null }; Text("Dieser Entwurf ist nicht mehr da.", color = f.textLeise, modifier = Modifier.padding(20.dp)) }
        return
    }
    fun aendern(neu: Entwurf) {
        val n = neu.copy(geaendert = System.currentTimeMillis())
        e = n
        scope.launch(CadSpeicher.schreiber) { CadSpeicher.speichern(app, n) }
    }
    // Kamera und Galerie liefern in diesen Entwurf, solange er offen ist (nicht in den Chat).
    DisposableEffect(id) {
        vm.anhangUmleitung = { uris ->
            scope.launch {
                val namen = withContext(Dispatchers.IO) { uris.mapNotNull { CadSpeicher.fotoUebernehmen(app, id, it) } }
                val akt = withContext(Dispatchers.IO) { CadSpeicher.laden(app, id) } ?: return@launch
                val neu = akt.copy(fotos = akt.fotos + namen, geaendert = System.currentTimeMillis())
                withContext(Dispatchers.IO) { CadSpeicher.speichern(app, neu) }
                e = neu
                if (namen.size < uris.size) vm.meldung = "Nicht jedes Foto ließ sich übernehmen."
            }
        }
        onDispose { vm.anhangUmleitung = null }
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
    var loeschenFragen by remember { mutableStateOf(false) }
    var nachricht by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        Kopf(entwurf.name, "CAD Skill · " + (if (entwurf.ausIdee) "Entwurf aus Idee · " else "") + "Maße in mm") { CadAnsicht.entwurfId = null }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val breit = maxWidth >= 760.dp
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // ---- Name und Fotos
                if (bearbeitbar) Eingabe(entwurf.name, { aendern(entwurf.copy(name = it.take(60))) }, "Name des Teils", Modifier.fillMaxWidth())
                Abschnitt("Fotos (${entwurf.fotos.size})") {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        entwurf.fotos.forEach { n ->
                            Box {
                                FotoKachel(CadSpeicher.foto(app, id, n), 96.dp)
                                if (bearbeitbar) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp).clip(CircleShape).background(Color(0xAA000000))
                                    .antippen { aendern(entwurf.copy(fotos = entwurf.fotos - n)); scope.launch(Dispatchers.IO) { CadSpeicher.foto(app, id, n).delete() } }
                                    .semantics { contentDescription = "Foto entfernen" }, contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    if (bearbeitbar) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Knopf("Kamera", Modifier.weight(1f), icon = Icons.Rounded.PhotoCamera, haupt = false) { vm.kameraAnfragen() }
                        Knopf("Galerie", Modifier.weight(1f), icon = Icons.Rounded.PhotoLibrary, haupt = false) { vm.fotosAnfragen() }
                    }
                    Text("Mehrere Blickwinkel: schräg von oben, seitlich, von unten. Ein Lineal oder eine Münze daneben hilft beim Schätzen.", color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }

                // ---- Astra
                if (bearbeitbar) Abschnitt("Auswertung mit GPT-6.3 Astra") {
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
                            // CAD Skill nur mit GPT-6.3 Astra: Modellwahl umstellen (Hinweis im Chat); ohne ChatGPT-Anmeldung nichts starten.
                            if (!vm.astraFuerCad()) return@Knopf
                            val text = nachricht.trim()
                            nachricht = ""
                            scope.launch {
                                // Ohne Fotos begonnen: Die erste Beschreibung ist die Objektidee, alle Zahlen bleiben Vorschläge.
                                if (entwurf.fotos.isEmpty() && entwurf.idee.isBlank() && text.isNotEmpty()) {
                                    val neu = entwurf.copy(ausIdee = true, idee = text, geaendert = System.currentTimeMillis())
                                    e = neu
                                    withContext(Dispatchers.IO) { CadSpeicher.speichern(app, neu) }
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
                            val gesichert = entwurf.versionSichern("vor Rückgriff auf V${version.nr}").first
                            aendern(gesichert.copy(bauplan = version.bauplan, masse = version.masse, annahmen = version.annahmen)); gewaehlt = null
                        }
                    } else if (entwurf.bauplan != null && entwurf.letzteVersionGleich() == null) {
                        Knopf("Als Version sichern", Modifier.padding(top = 6.dp), haupt = false) { aendern(entwurf.versionSichern("von Hand gesichert").first) }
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
                            aendern(entwurf.copy(masse = entwurf.masse.map { if (it.buchstabe == m.buchstabe) it.copy(wert = wert) else it }))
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

    if (loeschenFragen) AlertDialog(
        onDismissRequest = { loeschenFragen = false },
        title = { Text("Entwurf löschen?") },
        text = { Text("„${entwurf.name}“ mit Fotos, Maßen und allen Versionen wird gelöscht. Dateien in der Ablage bleiben.") },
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
    LaunchedEffect(geo == null) { if (geo == null) blick.vollbild = false }
    if (blick.vollbild && geo != null) CadModell3DVollbild(angezeigt, geo, blick, CadSpeicher.ordner(app, id))

    uebergabe?.let { art ->
        UebergabeDialog(vm, art, entwurf, version, onSichern = { neu -> aendern(neu) }) { uebergabe = null }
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
