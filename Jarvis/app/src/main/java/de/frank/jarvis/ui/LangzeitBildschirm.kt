package de.frank.jarvis.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.frank.jarvis.gedaechtnis.Cortex
import de.frank.jarvis.gedaechtnis.LangzeitSpeicher
import de.frank.jarvis.ui.theme.Chip
import de.frank.jarvis.ui.theme.LocalBewegung
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.antippen
import de.frank.jarvis.ui.theme.glas
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Die Zahl offener Fragen auf der Karte „Langzeitgedächtnis“; ohne Fragen unsichtbar. */
@Composable
internal fun LangzeitZahl(modifier: Modifier = Modifier) {
    val app = LocalContext.current.applicationContext
    val offen by Cortex.fragenOffen.collectAsState()
    LaunchedEffect(Unit) { try { Cortex.pflege(app) } catch (e: CancellationException) { throw e } catch (_: Exception) { } }
    if (offen > 0) Box(modifier.heightIn(min = 22.dp).widthIn(min = 22.dp).background(Color(0xFFFFD166), CircleShape).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Text("$offen", color = Color(0xFF1B2A10), fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * Tools → Langzeitgedächtnis: „Einträge“ ist das Dashboard der Cortex-App ([SpektrumAnsicht]). Daneben die Fragen von Cortex, immer eine auf
 * einmal, und was sich zuletzt durch welche App geändert hat, jede Änderung mit „Zurücknehmen“.
 */
@Composable
fun LangzeitBildschirm(vm: AppViewModel, modifier: Modifier = Modifier) {
    val f = LocalFarben.current
    val app = LocalContext.current.applicationContext
    val bewegt = LocalBewegung.current
    val scope = rememberCoroutineScope()
    var reiter by rememberSaveable { mutableIntStateOf(0) }
    var fragen by remember { mutableStateOf<List<Cortex.Frage>?>(null) }
    var verlauf by remember { mutableStateOf<List<Cortex.Aenderung>?>(null) }
    var pflege by remember { mutableStateOf<Cortex.Pflege?>(null) }
    var fehler by remember { mutableStateOf("") }
    var arbeitet by remember { mutableStateOf("") }
    var zuletzt by remember { mutableStateOf("") }
    var neuLaden by remember { mutableIntStateOf(0) }
    val bestand by LangzeitSpeicher.bestand.collectAsState()
    val bestandFehler by LangzeitSpeicher.fehler.collectAsState()
    var zaehlen by remember { mutableIntStateOf(0) }
    var sichtbar by remember { mutableStateOf(false) }
    val offen = LangzeitStand.offen
    var zurueckGetippt by remember { mutableIntStateOf(0) }
    // Beim Öffnen immer nach Aktualität und ohne Auswahl; nur ein Wunsch per Sprache (oder eine Bildschirmdrehung) bringt etwas anderes mit.
    var begonnen by rememberSaveable { mutableStateOf(false) }
    val wunsch = LangzeitAnsicht.wunsch
    LaunchedEffect(wunsch) {
        if (wunsch != null) { reiter = wunsch; LangzeitAnsicht.wunsch = null }
        else if (!begonnen) { LangzeitStand.zuruecksetzen(); if (Cortex.fragenOffen.value == 0) reiter = 2 }
        begonnen = true
    }
    // Zurück führt erst aus der Auswahl, dann aus der Ansicht.
    BackHandler {
        val st = LangzeitStand
        if (reiter == 2 && st.suche.isNotEmpty()) st.suche = ""
        else if (reiter == 2 && st.pfad.isNotEmpty()) st.pfad = st.pfad.substringBeforeLast('/', "")
        else ToolsAnsicht.tool = null
    }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { zaehlen++; sichtbar = true; LangzeitSpeicher.ansichtOffen = true; onPauseOrDispose { sichtbar = false; LangzeitSpeicher.ansichtOffen = false } }
    // Sofort beim Öffnen und nach jeder Änderung, danach alle paar Sekunden: Was Claude, ChatGPT oder ein Rechner speichert, erscheint von selbst.
    LaunchedEffect(zaehlen, neuLaden, sichtbar) { while (sichtbar) { LangzeitSpeicher.auffrischen(app); kotlinx.coroutines.delay(12_000) } }
    LaunchedEffect(neuLaden) {
        try { fehler = ""; fragen = Cortex.fragen(app); pflege = Cortex.pflege(app); verlauf = Cortex.verlauf(app) }
        catch (e: CancellationException) { throw e } catch (e: Exception) { fehler = e.message ?: "keine Verbindung" }
    }

    /** Führt [tun] aus; eine Frage verschwindet erst, wenn der Server die Antwort bestätigt hat. */
    fun los(id: String, tun: suspend () -> String) {
        if (arbeitet.isNotEmpty()) return
        arbeitet = id
        scope.launch {
            try {
                zuletzt = tun()
                fragen = fragen?.filter { it.id != id }
                zaehlen++
                runCatching { verlauf = Cortex.verlauf(app); pflege = Cortex.pflege(app) }
            } catch (e: CancellationException) { throw e } catch (e: Cortex.AusgangOffen) {
                vm.meldung = "Der Server hat nicht rechtzeitig geantwortet. Ich lade den Stand neu."; neuLaden++
            } catch (e: Exception) { vm.meldung = "Nicht übernommen: ${e.message ?: "keine Verbindung"}" }
            finally { arbeitet = "" }
        }
    }

    val uhr = remember { mutableLongStateOf(1650L) }
    LaunchedEffect(bewegt) { if (bewegt) { var vorher = 0L; while (true) withFrameMillis { j -> if (vorher != 0L) uhr.longValue += (j - vorher).coerceIn(0L, 100L); vorher = j } } }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        // Eine schmale Zeile zum Wechseln, sonst nichts über dem Inhalt: Unter „Einträge“ beginnt die Seite gleich mit dem Spektrum.
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            // In einem geöffneten Eintrag führt der Pfeil wie die Zurück-Geste zur Liste, mit Nachfrage bei Ungespeichertem.
            Box(Modifier.size(46.dp).antippen { if (LangzeitStand.offen != null) zurueckGetippt++ else ToolsAnsicht.tool = null }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", tint = f.text, modifier = Modifier.size(24.dp))
            }
            if (offen == null) androidx.compose.foundation.lazy.LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                item { Chip("Einträge", aktiv = reiter == 2) { reiter = 2 } }
                item { Chip("Fragen" + (fragen?.size?.takeIf { it > 0 }?.let { " ($it)" } ?: ""), aktiv = reiter == 0) { reiter = 0 } }
                item { Chip("Zuletzt geändert", aktiv = reiter == 1) { reiter = 1 } }
            }
        }
        offen?.let { id ->
            EintragAnsicht(vm, id, Modifier.widthIn(max = 720.dp).fillMaxSize().padding(horizontal = 16.dp), zurueckGetippt, geaendert = { zaehlen++ }, schliessen = { LangzeitStand.offen = null })
            return@Column
        }
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize().padding(horizontal = 16.dp)) {
            if (reiter != 2) Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                ToolKarten3DBuehne("langzeitgedaechtnis", uhr, Modifier.size(104.dp), eckenRadius = 18.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    val p = pflege
                    Text(when { p == null -> if (fehler.isEmpty()) "Wird geladen …" else "Nicht erreichbar"; p.woche == 0 -> "Diese Woche noch nichts Neues"; p.woche == 1 -> "1 Änderung in dieser Woche"; else -> "${p.woche} Änderungen in dieser Woche" },
                        color = f.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(when {
                        p == null -> fehler.ifEmpty { "Einen Moment" }
                        p.haengt > 0 -> "${p.haengt} ${if (p.haengt == 1) "Gespräch wartet" else "Gespräche warten"} noch: Cortex erreicht sein KI-Modell gerade nicht und versucht es weiter."
                        p.warteschlange > 0 -> "Liest gerade ein Gespräch aus"
                        else -> "${p.wocheNeu} neu gemerkt, ${p.wocheErsetzt} auf den neuen Stand gebracht. Eindeutiges erledigt Cortex nachts allein."
                    }, color = f.textLeise, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
            if (reiter == 2) SpektrumAnsicht(bestand, bestandFehler) { zaehlen++ }
            else if (fehler.isNotEmpty() && fragen == null) {
                Text("Cortex ist gerade nicht erreichbar: $fehler", color = f.textLeise, fontSize = 15.sp)
                Knopf("Erneut versuchen", Modifier.padding(top = 12.dp).fillMaxWidth(), haupt = false) { neuLaden++ }
            } else if (reiter == 0) FragenAnsicht(fragen, arbeitet, zuletzt, bewegt,
                waehle = { q, i -> los(q.id) { Cortex.antworte(app, q.id, option = i) } },
                schreibe = { q, t -> los(q.id) { Cortex.antworte(app, q.id, text = t) } },
                spaeter = { q -> los(q.id) { Cortex.antworte(app, q.id, spaeter = true) } })
            else VerlaufAnsicht(verlauf, arbeitet) { a -> los(a.id) { Cortex.zurueck(app, a.id).also { vm.meldung = it } } }
        }
    }
}

internal fun zahl(n: Int): String = String.format(java.util.Locale.GERMAN, "%,d", n)

@Composable
private fun FragenAnsicht(
    fragen: List<Cortex.Frage>?, arbeitet: String, zuletzt: String, bewegt: Boolean,
    waehle: (Cortex.Frage, Int) -> Unit, schreibe: (Cortex.Frage, String) -> Unit, spaeter: (Cortex.Frage) -> Unit,
) {
    val f = LocalFarben.current
    if (fragen == null) { Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = LANGZEIT_GRUEN, strokeWidth = 3.dp) }; return }
    AnimatedContent(
        fragen.firstOrNull(), contentKey = { it?.id }, label = "frage",
        transitionSpec = { if (bewegt) (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 3 } + fadeOut()) else fadeIn() togetherWith fadeOut() },
    ) { q ->
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            if (zuletzt.isNotEmpty()) Text("✓ $zuletzt", Modifier.padding(bottom = 12.dp), color = f.erfolg, fontSize = 14.sp)
            if (q == null) {
                Text("Keine offenen Fragen", color = f.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("Cortex meldet sich hier, wenn etwas unklar ist, zum Beispiel ob ein altes Vorhaben noch gilt. Alles andere pflegt es selbst.", color = f.textLeise, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 6.dp))
                return@Column
            }
            val gesperrt = arbeitet.isNotEmpty()
            Text(q.frage, color = f.text, fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
            var ganz by remember(q.id) { mutableStateOf(false) }
            if (q.hintergrund.isNotBlank()) Text(q.hintergrund, Modifier.padding(top = 10.dp).antippen(haptik = false) { ganz = !ganz }, color = f.textLeise, fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (ganz) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(18.dp))
            q.optionen.forEachIndexed { i, o ->
                Box(Modifier.fillMaxWidth().padding(bottom = 10.dp).heightIn(min = 56.dp).glas(f, 18.dp, erhoeht = 0.6f, toenung = LANGZEIT_GRUEN).antippen(unterdruecken = { gesperrt }) { waehle(q, i) }.padding(horizontal = 18.dp, vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
                    Text(o, color = if (gesperrt) f.textSchwach else f.text, fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium)
                }
            }
            var eigen by rememberSaveable(q.id) { mutableStateOf("") }
            Eingabe(eigen, { eigen = it }, "Oder in deinen Worten …", Modifier.fillMaxWidth(), einzeilig = false)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Knopf("Später", Modifier.weight(1f), haupt = false, unterdruecken = { gesperrt }) { spaeter(q) }
                Knopf(if (arbeitet == q.id) "Wird übernommen …" else "Senden", Modifier.weight(1f), haupt = eigen.isNotBlank(), unterdruecken = { gesperrt || eigen.isBlank() }) { schreibe(q, eigen.trim()) }
            }
            if (fragen.size > 1) Text("Noch ${fragen.size - 1} danach", Modifier.fillMaxWidth().padding(top = 14.dp), color = f.textSchwach, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
    }
}

private val ART = mapOf("neu" to "Neu gemerkt", "ersetzt" to "Auf neuem Stand", "ergaenzt" to "Ergänzt", "zusammengelegt" to "Zusammengelegt", "entfernt" to "Entfernt", "geaendert" to "Geändert", "umbenannt" to "Umbenannt", "wiederhergestellt" to "Wiederhergestellt", "eingeordnet" to "Kategorien geändert", "kategorien" to "Kategorien")

@Composable
private fun VerlaufAnsicht(verlauf: List<Cortex.Aenderung>?, arbeitet: String, zurueck: (Cortex.Aenderung) -> Unit) {
    val f = LocalFarben.current
    if (verlauf == null) { Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = LANGZEIT_GRUEN, strokeWidth = 3.dp) }; return }
    val gezeigt = remember(verlauf) { verlauf.filter { it.art != "kategorien" } }
    if (gezeigt.isEmpty()) { Text("Noch nichts geändert. Erzählst du Jarvis etwas Bleibendes über dich, steht es ein paar Minuten nach dem Gespräch hier.", color = f.textLeise, fontSize = 15.sp, lineHeight = 21.sp); return }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
        items(gezeigt, key = { it.id }) { a ->
            var auf by remember(a.id) { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().glas(f, 18.dp, erhoeht = 0.4f).antippen(haptik = false) { auf = !auf }.padding(horizontal = 16.dp, vertical = 13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (a.zurueck) "Zurückgenommen" else ART[a.art] ?: a.art, color = when { a.zurueck -> f.textSchwach; a.art == "entfernt" -> f.gefahr; else -> f.erfolg }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(runCatching { zeitKurz(java.time.OffsetDateTime.parse(a.zeit).toInstant().toEpochMilli()) }.getOrDefault(""), color = f.textSchwach, fontSize = 13.sp)
                }
                Text(a.titel, color = f.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 3.dp), textDecoration = if (a.zurueck) TextDecoration.LineThrough else null)
                val text = a.nachher.ifEmpty { a.vorher }
                if (text.isNotBlank()) Text(text, color = f.textLeise, fontSize = 14.sp, lineHeight = 19.sp, maxLines = if (auf) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                if (auf && a.vorher.isNotBlank() && a.nachher.isNotBlank()) Text("Vorher: ${a.vorher}", color = f.textSchwach, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
                if (auf && (a.anlass.isNotBlank() || a.quelle.isNotBlank())) Text(listOf(a.anlass, a.quelle).filter { it.isNotBlank() }.distinct().joinToString(" · "), color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                if (auf && !a.zurueck) Knopf(if (arbeitet == a.id) "Wird zurückgenommen …" else "Zurücknehmen", Modifier.padding(top = 10.dp).fillMaxWidth(), haupt = false, unterdruecken = { arbeitet.isNotEmpty() }) { zurueck(a) }
            }
        }
    }
}
