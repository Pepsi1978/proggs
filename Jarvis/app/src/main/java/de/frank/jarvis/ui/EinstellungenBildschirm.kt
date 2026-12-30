package de.frank.jarvis.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.frank.jarvis.BuildConfig
import de.frank.jarvis.staubsauger.ProscenicBedienung
import de.frank.jarvis.weckwort.ClaudeSprachchat
import de.frank.jarvis.weckwort.WeckwortDienst
import kotlin.math.roundToInt
import de.frank.jarvis.auth.CodexModel
import de.frank.jarvis.auth.KiAnbieter
import de.frank.jarvis.auth.deviceCodeGroups
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.faehigkeit.Register
import de.frank.jarvis.tunnel.TunnelStufe
import de.frank.jarvis.tunnel.TunnelZustand
import de.frank.jarvis.ui.theme.Chip
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.glas

/** Lesestelle der Einstellungen, solange eine von dort geöffnete Vollbildansicht davorliegt. */
private object EinstellungenLesestelle { var wert = 0 }

/** Statuszeile des Live-Gedächtnisses, eigenständig: Ändert sich das Lagebild, wird nur diese Zeile neu gezeichnet. */
@Composable
private fun LiveGedaechtnisStand() {
    val f = LocalFarben.current
    val lagebild by de.frank.jarvis.gedaechtnis.Lagebild.stand.collectAsState()
    val neu = lagebild.neuigkeiten.count { System.currentTimeMillis() - it.zeit < 24 * 3_600_000L }
    val gestoert = lagebild.abschnitte.count { it.value.fehler.isNotEmpty() }
    Text(
        "${lagebild.abschnitte.size} Bereiche aus allen Apps bereit" + (if (neu > 0) " · $neu Neuigkeiten heute" else "") +
            (if (gestoert > 0) " · $gestoert gestört" else "") + (if (lagebild.laeuft.isNotEmpty()) " · liest gerade …" else ""),
        color = if (gestoert > 0) f.gefahr else f.textSchwach, fontSize = 13.sp,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EinstellungenBildschirm(vm: AppViewModel, tunnel: TunnelZustand, activity: ComponentActivity) {
    val f = LocalFarben.current
    val e = vm.einstellungen
    // Öffnet Frank von hier eine Vollbildansicht (Live-Gedächtnis, Funktionsübersicht, Merkliste), verschwindet dieser Bildschirm
    // aus der Komposition. Die Lesestelle wird dann gemerkt, damit Zurück wieder genau dort landet; sonst beginnt er oben.
    val scroll = rememberScrollState(EinstellungenLesestelle.wert)
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            EinstellungenLesestelle.wert = if (GedaechtnisAnsicht.offen || FunktionenAnsicht.offen || vm.merkOffen != null) scroll.value else 0
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Einstellungen", color = f.text, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp))

        // Reiter: Die vielen Bereiche nach Themen gebündelt, damit nicht alles in einer langen Liste steht; alphabetisch wie in der Ablage.
        // Im ViewModel: Ein Neustart durch ein Update öffnet denselben Bereich wieder, eine normale Rückkehr beginnt bei „Jarvis“.
        var reiter by vm::einstellungsReiter
        // Zurück-Geste führt durch die zuvor geöffneten Bereiche bis „Jarvis“; erst von dort geht es zum vorherigen App-Reiter.
        var verlauf by vm::einstellungsVerlauf
        androidx.activity.compose.BackHandler(enabled = reiter != "jarvis") {
            reiter = verlauf.lastOrNull() ?: "jarvis"
            verlauf = if (reiter == "jarvis") emptyList() else verlauf.dropLast(1)
        }
        FlowRow(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // „UI“ (Antwortdesign) steht fest vorn, damit Frank es sofort findet; die übrigen alphabetisch.
            (listOf("ui" to "UI") + listOf("jarvis" to "Jarvis", "tools" to "Eigene Tools", "meldungen" to "Benachrichtigungen", "stimme" to "Stimme", "alltag" to "Alltag und Timer", "biomarker" to "Biomarker", "konten" to "Konten und APIs", "guthaben" to "Guthaben", "kontingente" to "Kontingente", "archiv" to "Archiv", "system" to "System", "faehigkeiten" to "Fähigkeiten", "logbuch" to "Logbuch").sortedWith { x, y -> java.text.Collator.getInstance(java.util.Locale.GERMAN).compare(x.second, y.second) }).forEach { (id, name) ->
                Chip(name, aktiv = reiter == id) {
                    // „Logbuch“ ist kein Bereich, sondern öffnet direkt die Aktivitätsansicht; zurück führt wieder in den Bereich, der offen war.
                    if (id == "logbuch") vm.reiter = Reiter.AKTIVITAET
                    else if (id != reiter) { verlauf = if (id == "jarvis") emptyList() else (verlauf - id) + reiter; reiter = id }
                }
            }
        }

        if (reiter == "ui") UiReiter(vm)
        if (reiter == "guthaben") GuthabenReiter(vm)
        if (reiter == "kontingente") KontingenteReiter(vm)
        if (reiter == "archiv") ArchivReiter(vm)
        if (reiter == "tools") EigeneToolsBereich(vm)
        if (reiter == "konten") KontenBereich(vm)
        if (reiter == "faehigkeiten") FaehigkeitenReiter(vm)
        // Biomarker (aus Entropie Reductor in Jarvis integriert): Zugänge zu Whoop, Oura, Health Connect, Polar-Import und alle Abruf-Einstellungen.
        if (reiter == "biomarker") de.frank.jarvis.bio.presentation.einstellungen.BioEinstellungenInhalt(Modifier.fillMaxWidth())

        // Auf dem Reiter „Stimme“ ganz oben. Der Reiterwechsel entsorgt die Regler, damit ein Entwurf übernommen und gemeldet wird.
        var claudeReiter by rememberSaveable(reiter) { mutableStateOf(false) }
        if (reiter == "stimme") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Jarvis", aktiv = !claudeReiter) { claudeReiter = false }
                Chip("Claude", aktiv = claudeReiter) { claudeReiter = true }
            }
            if (claudeReiter) ClaudeEinstellungen(vm, activity) else StillezeitKarte(vm)
        }

        if (reiter == "jarvis") {
            // ---------------------------------------------------------------- Kopf
            Bereich("Jarvis' Kopf") {
                Zeile("ChatGPT-Konto", if (vm.kiVerbunden) vm.kiKonto.ifEmpty { "Verbunden" } else "Nicht verbunden", if (vm.kiVerbunden) f.erfolg else f.textLeise)
                val code = vm.geraeteCode
                when {
                    code != null -> {
                        Text("Gib diesen Code auf der Anmeldeseite ein. Er liegt schon in der Zwischenablage.", color = f.textLeise, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            deviceCodeGroups(code.userCode).forEachIndexed { i, gruppe ->
                                if (i > 0) Text("–", color = f.textSchwach, fontSize = 26.sp, modifier = Modifier.padding(horizontal = 8.dp))
                                Text(gruppe, Modifier.glas(f, 14.dp, erhoeht = 0.4f, fuellung = f.flaecheStark).padding(horizontal = 14.dp, vertical = 10.dp), color = f.primaer, fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 3.sp)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Knopf("Code kopieren", Modifier.weight(1f), Icons.Rounded.ContentCopy, haupt = false) { vm.kopiere(code.userCode, "Code") }
                            Knopf("Abbrechen", Modifier.weight(1f), haupt = false) { vm.kiAbbrechen() }
                        }
                    }
                    vm.kiVerbindet -> Text("Anmeldung wird vorbereitet …", color = f.textLeise, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                    vm.kiVerbunden -> Knopf("Abmelden", Modifier.padding(top = 12.dp).fillMaxWidth(), haupt = false) { vm.kiTrennen() }
                    else -> Knopf("Mit ChatGPT verbinden", Modifier.padding(top = 12.dp).fillMaxWidth()) { vm.kiVerbinden() }
                }

                Unterzeile("Anbieter")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    KiAnbieter.entries.forEach { a -> Chip(a.label, aktiv = e.modell.anbieter == a) { if (e.modell.anbieter != a) vm.setzeAnbieter(a) } }
                }
                Text(
                    if (e.modell.istAnthropic) "Jarvis denkt mit Claude über deinen Anthropic-API-Schlüssel (eigene Abrechnung). Das ChatGPT-Konto bleibt verbunden: Bilder und Websuche laufen weiter darüber."
                    else "Jarvis denkt mit OpenAI über dein ChatGPT-Konto.",
                    color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp),
                )
                if (e.modell.istAnthropic) {
                    SchluesselVerweis(vm, "Anthropic-Schlüssel", vm.anthropicVerbunden)
                    AnthropicGuthaben(vm)
                }
                Unterzeile("Modell")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CodexModel.von(e.modell.anbieter).forEach { m -> Chip(m.label, aktiv = e.modell == m) { vm.setzeModell(m) } }
                }
                Unterzeile("Denkstufe")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    e.modell.supportedEfforts.forEach { s -> Chip(s.titel(e.modell), aktiv = e.denkstufe == s) { vm.setzeDenkstufe(s) } }
                }
                Text("Niedrig antwortet am schnellsten. Höhere Stufen denken gründlicher, brauchen aber länger.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                Unterzeile("Schrittlimit pro Anfrage")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Einstellungen.SCHRITTLIMITS.forEach { n ->
                        Chip(Einstellungen.schrittlimitLabel(n), aktiv = e.schrittlimit == n) { vm.setzeSchrittlimit(n) }
                    }
                }
                Text("Ein Schritt ist eine Bearbeitungsrunde: Jarvis denkt nach und ruft dabei bei Bedarf Werkzeuge auf. Ist das Limit erreicht, schreibt Jarvis einen Zwischenstand aus dem bisher Gesammelten. " +
                    "Das Limit gilt für den Chat und alle Agenten; Agenten fragen nach je ${de.frank.jarvis.agent.Agenten.ZEITLIMIT_MINUTEN} Minuten, ob sie weiterarbeiten sollen." +
                    if (e.schrittlimit == 0) " Unbegrenzt hebt nur dieses Limit auf; Zeitlimit und Abbrechen gelten weiter. Lange Anfragen können mehr kosten und länger dauern." else "",
                    color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                Unterzeile("Tokenlimit pro Aufgabe")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Einstellungen.TOKENLIMITS.forEach { n ->
                        Chip(Einstellungen.tokenlimitLabel(n), aktiv = e.tokenlimit == n) { vm.setzeTokenlimit(n) }
                    }
                }
                Text("So viele Token (Denken samt Text) darf eine Aufgabe im Chat oder ein Agent verbrauchen, bei allen Modellen. Ist es erreicht, fragt Jarvis in einem Fenster: " +
                    "Weiter gibt der Aufgabe noch einmal ${Einstellungen.tokenlimitLabel(e.tokenlimit)}, Abbrechen schreibt einen Zwischenstand. Ein einzelner Schritt kann das Limit etwas überschreiten. " +
                    "Die Tagesauswertung ist ausgenommen, dort kann niemand antworten.",
                    color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }

        if (reiter == "jarvis") {
            // ---------------------------------------------------------------- Gedächtnis
            Bereich("Jarvis' Gedächtnis") {
                androidx.compose.runtime.LaunchedEffect(Unit) { vm.merkLaden() }
                Text("Sieben Dateien, die Jarvis bei jeder Antwort, im Live-Gedächtnis, im Live-Modus und für ChatGPT vor Augen hat. Er merkt sich Neues, wenn du es sagst, und ersetzt Überholtes. Die Programmierregeln sind nur für Jarvis selbst: Er steuert damit Programmieraufträge, schickt ihren Text aber nie an den Programmierer, auch nicht über das Live-Gedächtnis; die Zusammenarbeit mit ChatGPT steht zusätzlich 1:1 in ChatGPT. Hier siehst du alles, änderst es und sprichst Neues ein.", color = f.textSchwach, fontSize = 13.sp)
                listOf(
                    Triple(vm.symbioseListe, "Zusammenarbeit mit ChatGPT", "wie ChatGPT Live und Jarvis zusammenarbeiten, nach Wichtigkeit"),
                    Triple(vm.regelListe, "Regeln", "wie Jarvis arbeiten und antworten soll"),
                    Triple(vm.zielListe, "Ziele", "was du erreichen willst"),
                    Triple(vm.infoListe, "Über Frank", "was Jarvis über dich weiß"),
                    Triple(vm.programmierListe, "Programmierregeln", "wie Jarvis Programmieraufträge steuert, geht nie an den Programmierer"),
                    Triple(vm.stilListe, "Stil", "wie du Antworten am liebsten magst, gelernt aus deinen Daumen"),
                    Triple(vm.entscheidungsListe, "Entscheidungen", "was du ausdrücklich beschlossen hast"),
                ).forEach { (liste, name, wozu) ->
                    val anzahl = liste.eintraege.size
                    Unterzeile(name)
                    Zeile(wozu.replaceFirstChar { it.uppercase() }, when (anzahl) { 0 -> "Noch nichts"; 1 -> "1 Eintrag"; else -> "$anzahl Einträge" }, if (anzahl == 0) f.textLeise else f.erfolg)
                    if (liste === vm.symbioseListe) {
                        // Neu berechnet, sobald sich die Regeln ändern (eintraege ist der beobachtete Stand).
                        // Aus den schon geladenen Einträgen, ohne Datei-Zugriff im Oberflächen-Faden.
                        val text = androidx.compose.runtime.remember(liste.eintraege) { de.frank.jarvis.faehigkeit.Symbiose.text(liste.eintraege) }
                        val grenze = de.frank.jarvis.faehigkeit.Symbiose.GRENZE
                        Text("Text für ChatGPT: ${text.length} von $grenze Zeichen" + (if (text.length > grenze) " – zu lang, bitte Regeln kürzen." else ".") +
                            " Einfügen in ChatGPT unter Einstellungen → Personalisierung → Benutzerdefinierte Anweisungen; nach jeder Änderung hier neu kopieren.",
                            color = if (text.length > grenze) f.gefahr else f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        Knopf("Text für ChatGPT kopieren", Modifier.padding(top = 10.dp).fillMaxWidth(), haupt = true) { vm.symbioseKopieren() }
                    }
                    if (liste === vm.stilListe) {
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        val bewertet = androidx.compose.runtime.remember(vm.stilWertetAus, anzahl) { de.frank.jarvis.data.Stil.anzahl(ctx) }
                        val offen = androidx.compose.runtime.remember(vm.stilWertetAus, anzahl) { de.frank.jarvis.data.Stil.neueSeitAuswertung(ctx) }
                        Text("$bewertet Antworten bewertet, davon $offen noch nicht ausgewertet. Jarvis wertet jeden Daumen gleich aus und beschreibt, was dir an der Antwort gefallen hat oder nicht: Optik und Art der Antwort. " +
                            "Alle Bewertungen liegen in Jarvis' Speicher unter stil/bewertungen.jsonl.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        Knopf(if (vm.stilWertetAus) "Stil wird ausgewertet …" else "Stil jetzt auswerten", Modifier.padding(top = 10.dp).fillMaxWidth(), haupt = false) { vm.stilAuswerten() }
                    }
                    Knopf("$name ansehen und bearbeiten", Modifier.padding(top = 10.dp).fillMaxWidth(), haupt = false) { vm.merkOeffnen(liste) }
                }
                // Früher eine Karte auf dem Startbildschirm; zurück aus der Ansicht führt wieder an diese Stelle.
                Unterzeile("Live-Gedächtnis")
                LiveGedaechtnisStand()
                Knopf("Live-Gedächtnis ansehen", Modifier.padding(top = 10.dp).fillMaxWidth(), haupt = false) { GedaechtnisAnsicht.offen = true }
                Unterzeile("Funktionsübersicht")
                Text("Was Jarvis in der installierten Version kann, knapp nach Bereichen. Jarvis liest sie nur bei Bedarf (auch in ChatGPT und ohne GitHub), nicht bei jeder Antwort, und pflegt sie nach jedem Update selbst.", color = f.textSchwach, fontSize = 13.sp)
                Knopf("Funktionsübersicht ansehen und bearbeiten", Modifier.padding(top = 10.dp).fillMaxWidth(), haupt = false) { FunktionenAnsicht.offen = true }
            }
            Bereich("Langzeitgedächtnis (Cortex)") { CortexEinstellungen(e) }
        }

        if (reiter == "stimme" && !claudeReiter) {
            // ---------------------------------------------------------------- Hey Jarvis
            Bereich("Anker") { AnkerEinstellungen(e) }
            Bereich("Hey Jarvis") {
                val hoertZu by de.frank.jarvis.weckwort.Weckwort.hoertZu.collectAsState()
                val treffer by de.frank.jarvis.weckwort.Weckwort.letzter.collectAsState()
                val bereit = e.weckwortAn && vm.weckwortMikro
                val aktivesWort by de.frank.jarvis.weckwort.Weckwort.aktivesWort.collectAsState()
                // Das gewählte Weckwort, in allen Texten dieses Abschnitts.
                val wort = if (e.weckwortArt == "phrase") e.weckwortPhrase else "Hey Jarvis"
                Zeile(
                    "Auf „$wort“ hören",
                    when { !e.weckwortAn -> "Aus"; !vm.weckwortMikro -> "Mikrofon fehlt"; hoertZu -> "Hört zu"; else -> "Pausiert" },
                    when { !e.weckwortAn -> f.textLeise; !vm.weckwortMikro -> f.gefahr; else -> f.erfolg },
                )
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("An", aktiv = e.weckwortAn) { vm.weckwortSchalten(true, activity) }
                    Chip("Aus", aktiv = !e.weckwortAn) { vm.weckwortSchalten(false, activity) }
                }
                Text(
                    "Sag „$wort“: Jarvis geht auf, ein Piepton zeigt, dass er zuhört, du sprichst, und er antwortet gleich. " +
                        "Erst nach der oben eingestellten Stillezeit schickt er ab (in der App ${Einstellungen.stilleText(e.stilleInAppMs)}, außerhalb ${Einstellungen.stilleText(e.stilleAussenMs)}), du kannst also zwischendurch nachdenken. " +
                        "Nach jeder vorgelesenen Antwort piept es wieder und du sprichst einfach weiter; sagst du nach dem Piepton nichts, endet das Gespräch. " +
                        "Auch bei gesperrtem Handy, dann bleibt das Gespräch hinter der Sperre und er antwortet nur mit der Stimme. " +
                        "Während Jarvis selbst aufnimmt oder vorliest, hört er nicht auf das Weckwort.",
                    color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
                )
                if (e.weckwortAn && !vm.weckwortMikro) Knopf("Mikrofon erlauben", Modifier.padding(top = 10.dp).fillMaxWidth(), haupt = false) { vm.weckwortEinrichten(activity) }
                if (bereit && !vm.ueberlagernErlaubt) {
                    Text("Damit Jarvis von selbst nach vorn kommt (auch über dem Sperrbildschirm), braucht er „Über anderen Apps einblenden“. Ohne kommt nur eine Benachrichtigung zum Antippen.", color = f.textLeise, fontSize = 14.sp, modifier = Modifier.padding(top = 14.dp))
                    Knopf("„Über anderen Apps einblenden“ erlauben", Modifier.padding(top = 8.dp).fillMaxWidth(), haupt = false) { vm.weckwortEinrichten(activity) }
                }
                Unterzeile("Weckwort")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Hey Jarvis", aktiv = e.weckwortArt != "phrase") { vm.weckwortArtSetzen("jarvis") }
                    Chip("Eigene Phrase", aktiv = e.weckwortArt == "phrase") { vm.weckwortArtSetzen("phrase") }
                }
                if (e.weckwortArt == "phrase") {
                    var phrase by rememberSaveable { mutableStateOf(e.weckwortPhrase) }
                    Text(
                        (if (e.weckwortAn && aktivesWort == "Hey Jarvis") "Die Phrase ließ sich nicht laden, Jarvis hört solange auf „Hey Jarvis“. " else "Aktiv: „${e.weckwortPhrase}“. ") +
                            "Das Modell kennt nur englische Laute: Sprich die Phrase englisch aus. " +
                            "Drei Wörter mit verschiedenen Anfangslauten erkennt es am sichersten. Weckt sie schlecht auf, Empfindlichkeit auf Hoch oder zurück zu „Hey Jarvis“.",
                        color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
                    )
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Eingabe(phrase, { phrase = it }, "z. B. OKAY COMPUTER JARVIS", Modifier.weight(1f), senden = { vm.weckwortPhraseSetzen(phrase) })
                        Spacer(Modifier.width(8.dp))
                        Knopf("Übernehmen", haupt = phrase.trim().uppercase() != e.weckwortPhrase) { vm.weckwortPhraseSetzen(phrase) }
                    }
                    FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("OKAY COMPUTER JARVIS", "HEY JARVIS WAKE UP", "HELLO CAPTAIN JARVIS", "JARVIS TIGER COMPASS").forEach { vorschlag ->
                            Chip(vorschlag, aktiv = e.weckwortPhrase == vorschlag) { phrase = vorschlag; vm.weckwortPhraseSetzen(vorschlag) }
                        }
                    }
                }
                Unterzeile("Empfindlichkeit")
                EmpfindlichkeitWahl(e.weckwortEmpfindlichkeit) { vm.weckwortEmpfindlichkeit(it) }
                Text(
                    "Hoch: springt leichter an, auch bei deutscher Aussprache, und lässt die Stimmerkennung großzügiger urteilen. Sehr hoch: auch schnell, leise und verschliffen gesprochen, dafür öfter ohne Grund. Niedrig: nur bei deutlichem „$wort“.",
                    color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
                )
                treffer?.let { t ->
                    val zeit = java.time.Instant.ofEpochMilli(t.zeitpunkt).atZone(java.time.ZoneId.systemDefault())
                        .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM., HH:mm 'Uhr'"))
                    Text("Zuletzt erkannt: $zeit, Sicherheit ${(t.sicherheit * 100).toInt()} %", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
                }

                // Stimmprofil: Jarvis springt nur noch auf Franks Stimme an.
                val stimme by de.frank.jarvis.weckwort.Stimmprofil.stand.collectAsState()
                val abgewiesen by de.frank.jarvis.weckwort.Weckwort.abgewiesen.collectAsState()
                StimmTraining(
                    stimme, wort, hoertZu,
                    wirkung = "Danach springt Jarvis nur noch auf deine Stimme an",
                    abgewiesenUm = abgewiesen?.zeitpunkt,
                    starten = { vm.stimmeAnlernen() }, abbrechen = { vm.stimmeAnlernenAbbrechen() }, zuruecksetzen = { vm.stimmeLoeschen() },
                )
            }
        }

        if (reiter == "konten") {
            // ---------------------------------------------------------------- Plugin
            // Das ChatGPT-Plugin gibt es nur für das Handy (Franks Vorgabe vom 10.11.2026): Auf dem Tablet bleibt hier nur die Server-Verbindung.
            val tablet = de.frank.jarvis.data.Geraet.istTablet
            Bereich(if (tablet) "Verbindung zum Server" else "ChatGPT-Plugin") {
                val (stand, farbe) = when (tunnel.stufe) {
                    TunnelStufe.ONLINE -> "Online" to f.erfolg
                    TunnelStufe.VERBINDET -> tunnel.meldung to f.primaer
                    TunnelStufe.NICHT_EINGERICHTET -> "Nicht eingerichtet" to f.textLeise
                    TunnelStufe.FEHLER -> tunnel.meldung to f.gefahr
                    TunnelStufe.AUS -> "Aus" to f.textLeise
                }
                Zeile("Verbindung zum Server", stand, farbe)
                Text(if (tablet) "Jarvis hält von sich aus eine Verbindung zu deinem Server: für Programmieraufträge an deine Rechner und den Abgleich mit dem Handy. Das ChatGPT-Plugin läuft nur über das Handy." else "Jarvis hält von sich aus eine Verbindung zu deinem Server. ChatGPT ruft den Server an, der reicht den Aufruf ans Handy weiter.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))

                val adresse = vm.pluginAdresse
                if (adresse.isNotEmpty() && !tablet) {
                    Unterzeile("Plugin-Adresse für ChatGPT")
                    Text(adresse, Modifier.fillMaxWidth().glas(f, 14.dp, erhoeht = 0.3f, fuellung = f.flaecheStark).padding(14.dp), color = f.text, fontSize = 13.sp, fontFamily = FontFamily.Monospace, lineHeight = 18.sp)
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Knopf("Kopieren", Modifier.weight(1f), Icons.Rounded.ContentCopy) { vm.kopiere(adresse, "Plugin-Adresse", geheim = true) }
                        Knopf("Teilen", Modifier.weight(1f), Icons.Rounded.Share, haupt = false) {
                            runCatching { activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, adresse), "Plugin-Adresse teilen")) }
                        }
                    }
                    Text("Die Adresse ist dein Schlüssel: Wer sie kennt, kann deine Aufgaben lesen und ändern. Gib sie nur in ChatGPT ein.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                }

                // Nur nötig, wenn die App ohne eingebaute Server-Daten gebaut wurde (z. B. in der Cloud).
                if (tunnel.stufe == TunnelStufe.NICHT_EINGERICHTET || (tunnel.stufe == TunnelStufe.FEHLER && "Schlüssel" in tunnel.meldung)) {
                    var host by rememberSaveable { mutableStateOf(e.serverHost) }
                    var token by rememberSaveable { mutableStateOf("") }
                    Unterzeile("Server-Adresse")
                    Eingabe(host, { host = it }, "z. B. srv1774016.hstgr.cloud", Modifier.fillMaxWidth())
                    Unterzeile("Server-Schlüssel")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Eingabe(token, { token = it }, "Schlüssel einfügen", Modifier.weight(1f), geheim = true)
                        Spacer(Modifier.width(8.dp))
                        Knopf("Einfügen", icon = Icons.Rounded.ContentPaste, haupt = false) { vm.ausZwischenablage().takeIf { it.isNotEmpty() }?.let { token = it } }
                    }
                    Knopf("Speichern und verbinden", Modifier.padding(top = 12.dp).fillMaxWidth()) { vm.serverSpeichern(host, token) }
                }
        
                if (!tablet) Text("So kommt Jarvis in ChatGPT", Modifier.padding(top = 18.dp), color = f.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                (if (tablet) emptyList() else listOf(
                    "Warten, bis oben „Online“ steht. Dann die Plugin-Adresse kopieren oder an den PC teilen.",
                    "Am PC chatgpt.com öffnen: Einstellungen → Apps und Konnektoren → Erweitert → Entwicklermodus einschalten.",
                    "Dort „Erstellen“ wählen: Name „Jarvis“, als MCP-Server-URL die Plugin-Adresse, Authentifizierung „Keine“. Bestätigen.",
                    "Im Chat oder im Sprachmodus sagen: „Jarvis, was steht heute an?“ Der erste Aufruf erscheint hier unter Aktivität.",
                )).forEachIndexed { i, text ->
                    Row(Modifier.padding(top = 10.dp)) {
                        Box(Modifier.size(24.dp).glas(f, 12.dp, erhoeht = 0.2f), contentAlignment = Alignment.Center) { Text("${i + 1}", color = f.primaer, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                        Text(text, Modifier.padding(start = 10.dp), color = f.textLeise, fontSize = 14.sp, lineHeight = 19.sp)
                    }
                }
            }
        }

        if (reiter == "meldungen") {
            // ---------------------------------------------------------------- Benachrichtigungen (samt Timer, Losfahren, Update-Ansagen)
            BenachrichtigungenEinstellungen(vm, activity)
        }

        if (reiter == "alltag") {
            // ---------------------------------------------------------------- Tagesauswertung
            Bereich("Tagesauswertungs-Synchronisation") {
                Zeile("Automatisch synchronisieren", if (e.auswertungAn) "Nächste: ${vm.naechsteAuswertung}" else "Aus", if (e.auswertungAn) f.erfolg else f.textLeise)
                Text("Jarvis liest dabei alle angebundenen Apps und schreibt die Tagesauswertung neu: Rückblick, aktueller Tag und Ausblick. In ChatGPT fragst du dann nur: „Wie ist meine Tagesauswertung?“", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("An", aktiv = e.auswertungAn) { vm.auswertungSchalten(true) }
                    Chip("Aus", aktiv = !e.auswertungAn) { vm.auswertungSchalten(false) }
                }

                Unterzeile("Abstand")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    de.frank.jarvis.auswertung.Zeitplan.ABSTAENDE.forEach { stunden ->
                        Chip(if (stunden == 1) "Jede Stunde" else "Alle $stunden Stunden", aktiv = e.auswertungAbstand == stunden) { vm.auswertungAbstand(stunden) }
                    }
                }

                Unterzeile("Startzeit")
                var startzeit by remember(e.auswertungStart) { mutableStateOf(e.auswertungStart) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("$startzeit Uhr", aktiv = true) { uhrWaehlen(activity, startzeit) { neu -> startzeit = neu; vm.auswertungStart(neu) } }
                }
                Text("Ab dieser Uhrzeit rechnet Jarvis den Abstand weiter, auch über Mitternacht: 18:00 und alle 12 Stunden ergibt 18 und 6 Uhr.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))

                Unterzeile("Höchstens pro Tag")
                var proTag by remember(e.auswertungProTag) { mutableStateOf(e.auswertungProTag) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Nur sinnvolle Höchstzahlen (mehr als Läufe je Tag ändert nichts), der aktuelle Wert immer mit.
                    val moeglich = (24 + e.auswertungAbstand - 1) / e.auswertungAbstand
                    (listOf(0, 1, 2, 3, 4, 6).filter { it <= moeglich } + proTag).distinct().sorted().forEach { n ->
                        Chip(if (n == 0) "Alle" else "$n", aktiv = proTag == n) { proTag = n; vm.auswertungProTag(n) }
                    }
                }

                Unterzeile("Im Schlaf pausieren")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("An", aktiv = e.auswertungSchlafpause) { vm.auswertungSchlafpause(true) }
                    Chip("Aus", aktiv = !e.auswertungSchlafpause) { vm.auswertungSchlafpause(false) }
                }
                Text("Nach dem Dienstplan: vor einem Tagdienst ruht die Synchronisation von 20 bis 4 Uhr, nach einem Nachtdienst von 6 bis 15 Uhr. An freien Tagen läuft sie durch.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))

                Unterzeile("Auswertung vom Modell schreiben lassen")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("An", aktiv = e.auswertungDeutung) { vm.auswertungDeutung(true) }
                    Chip("Aus", aktiv = !e.auswertungDeutung) { vm.auswertungDeutung(false) }
                }
                Text("Aus = Jarvis synchronisiert nur die Daten und speichert den reinen Datenbericht, ohne das oben gewählte Modell zu fragen.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))

                Unterzeile("Aus Tagebuch und Gesprächen lernen")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("An", aktiv = e.auswertungLernen) { e.auswertungLernen = true }
                    Chip("Aus", aktiv = !e.auswertungLernen) { e.auswertungLernen = false }
                }
                Text("Jarvis verdichtet ältere Monate des Tagebuchs zu Kurzfassungen, notiert neue Dinge über dich aus Tagebuch und Gesprächen und prüft das Gelernte etwa alle sechs Stunden im Hintergrund auf Aktualität: Erledigte Vorhaben und umgesetzte Programmierwünsche räumt er auf. Was er getan hat, steht mit Grund unter Live-Gedächtnis. Aus = kein Lernen und kein Aufräumen, auch nicht per Knopf.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))

                Knopf("Jetzt synchronisieren", Modifier.padding(top = 14.dp).fillMaxWidth(), haupt = false) { vm.auswertungJetzt() }
            }
        }


        if (reiter == "alltag") {
            // ---------------------------------------------------------------- Pünktlich losfahren
            AbfahrtEinstellungen(vm)
        }

        if (reiter == "stimme" && !claudeReiter) {
            // ---------------------------------------------------------------- Sprache
            SpracheEinstellungen(vm)
        }

        if (reiter == "alltag") {
            // ---------------------------------------------------------------- Kalender und Wetter
            Bereich("Kalender und Wetter") {
                val lesen = vm.stoerungen["kalender"] == null
                Zeile("Kalender", if (!lesen) "Kein Zugriff" else if (vm.kalenderSchreibenErlaubt) "Lesen und Schreiben" else "Nur Lesen", if (lesen) f.erfolg else f.gefahr)
                if (!lesen || !vm.kalenderSchreibenErlaubt) Knopf(if (lesen) "Schreiben erlauben" else "Kalender-Zugriff erlauben", Modifier.padding(top = 10.dp).fillMaxWidth(), haupt = false) { vm.kalenderAnfragen() }
                Text("Jarvis trägt Termine in den Kalender ein, in dem deine Dienste stehen. Google übernimmt sie mit der nächsten Synchronisierung.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                Unterzeile("Ort für die Wettervorhersage")
                var ort by rememberSaveable { mutableStateOf(e.wetterOrt) }
                Eingabe(ort, { ort = it }, "Ort", Modifier.fillMaxWidth())
                if (ort.trim() != e.wetterOrt) Knopf(if (vm.wetterSuchtOrt) "Suche …" else "Ort übernehmen", Modifier.padding(top = 10.dp).fillMaxWidth()) { vm.wetterOrtSetzen(ort) }
            }
        }

        if (reiter == "konten") {
            // ---------------------------------------------------------------- Tagebuch
            Bereich("Tagebuch (Google Drive)") {
                val stoerung = vm.stoerungen["tagebuch"]
                Zeile("Lesezugang", if (stoerung == null) "In Ordnung" else "Gestört", if (stoerung == null) f.erfolg else f.gefahr)
                Text(stoerung ?: "Dein Server liest die Tagebuch-Dateien mit einem Nur-Lese-Zugang aus Google Drive. Sollte Google ihn einmal widerrufen, erteilst du ihn hier neu.", color = f.textLeise, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                Knopf(if (vm.driveErneuertGerade) "Warte auf Google …" else "Berechtigung erneuern", Modifier.padding(top = 12.dp).fillMaxWidth(), haupt = stoerung != null) { vm.driveBerechtigungErneuern() }
                Text("Es öffnet sich die Google-Seite. Konto wählen, „Zulassen“ tippen, zurück zu Jarvis. Angefragt wird nur das Lesen von Drive.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }

        if (reiter == "konten") {
            // ---------------------------------------------------------------- E-Mail
            Bereich("E-Mail (Gmail)") {
                val eingerichtet = e.mailPasswort.isNotBlank()
                Zeile("Senden und Lesen", if (eingerichtet) "Eingerichtet" else "Nicht eingerichtet", if (eingerichtet) f.erfolg else f.textLeise)
                Text("Jarvis braucht dafür ein App-Passwort deines Google-Kontos: Google-Konto → Sicherheit → Bestätigung in zwei Schritten → App-Passwörter, dort eines für „Jarvis“ erzeugen und die 16 Zeichen hier einfügen. Dein normales Passwort gehört nicht hierher.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                var adresse by rememberSaveable { mutableStateOf(e.mailAdresse) }
                var empfaenger by rememberSaveable { mutableStateOf(e.mailEmpfaenger) }
                Unterzeile("Deine Gmail-Adresse")
                Eingabe(adresse, { adresse = it }, "name@gmail.com", Modifier.fillMaxWidth())
                SchluesselVerweis(vm, "App-Passwort", eingerichtet)
                Unterzeile("Weitere erlaubte Empfänger (optional, mit Komma getrennt)")
                Eingabe(empfaenger, { empfaenger = it }, "leer = Jarvis sendet nur an dich", Modifier.fillMaxWidth())
                Knopf("Speichern", Modifier.padding(top = 12.dp).fillMaxWidth()) { vm.mailSpeichern(adresse, "", empfaenger) }
                Text("Jarvis sendet nur an dich und an die hier freigegebenen Adressen. E-Mails kommen nicht in die Tagesauswertung.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }

        if (reiter == "konten") {
            // ---------------------------------------------------------------- GitHub
            Bereich("GitHub-Repo") {
                val mitSchluessel = e.githubToken.isNotBlank()
                val formOk = !mitSchluessel || de.frank.jarvis.data.GithubSchluessel.formPasst(e.githubToken)
                Zeile("Nur lesen", when { !mitSchluessel -> "Ohne Schlüssel"; !formOk -> "Schlüssel hat keine gültige Form"; else -> "Mit Code-Suche" },
                    when { !mitSchluessel -> f.textLeise; !formOk -> f.gefahr; else -> f.erfolg })
                Text("Jarvis liest dein ganzes Repo und wertet es aus, ändert dort aber nie etwas. Das geht ohne Schlüssel (60 Abfragen je Stunde). Für die Code-Suche und mehr Abfragen: " +
                    "GitHub → Settings → Developer settings → Fine-grained tokens, Zugriff „Public repositories (read-only)“ genügt.",
                    color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                Schluesselfeld(vm, "Repo", e.repoName, geheim = false) { e.repoName = it }
                SchluesselVerweis(vm, "GitHub-Schlüssel", e.githubToken.isNotBlank())
            }
            // ---------------------------------------------------------------- Programmieren am Rechner
            Bereich("Programmieren am Rechner") { RechnerReihenfolge(e) }
            // ---------------------------------------------------------------- Programmieren (Cloud)
            Bereich("Programmieren in der Cloud") {
                val bereit = e.routineUrl.isNotBlank() && e.routineToken.isNotBlank()
                Zeile("Claude-Code-Routine", if (bereit) "Eingerichtet" else "Fehlt", if (bereit) f.erfolg else f.textLeise)
                Text("Mit „programmieren“ schickt Jarvis einen Programmierauftrag an eine Claude-Code-Routine. Sie startet eine Cloud-Sitzung im Repo, setzt den Auftrag um " +
                    "und liefert die App über UpdateStation aus. Adresse und Token stehen im API-Trigger der Routine auf claude.ai/code/routines.",
                    color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                Schluesselfeld(vm, "Auslöse-Adresse", e.routineUrl, geheim = false) { e.routineUrl = it }
                SchluesselVerweis(vm, "Token", e.routineToken.isNotBlank())
            }
        }

        if (reiter == "konten") {
            // ---------------------------------------------------------------- Apps
            Bereich("Angebundene Apps und Fähigkeiten") {
                Register.alle(activity).forEachIndexed { i, app ->
                    val stoerung = vm.stoerungen[app.id]
                    if (i > 0) Spacer(Modifier.height(14.dp))
                    Zeile(app.name, if (stoerung == null) "Bereit · ${app.werkzeuge.size} Werkzeuge" else "Gestört", if (stoerung == null) f.erfolg else f.gefahr)
                    Text(stoerung ?: app.beschreibung, color = f.textLeise, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                    if (app.id == "kalender" && stoerung != null) Knopf("Kalender-Zugriff erlauben", Modifier.padding(top = 8.dp).fillMaxWidth(), haupt = false) { vm.kalenderAnfragen() }
                }
                Text("Weitere Apps wie das Journal lassen sich hier später andocken.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            }
            // ---------------------------------------------------------------- Suno
            SunoBereich()
        }

        if (reiter == "system") {
            // ---------------------------------------------------------------- System
            Bereich("System") {
                Zeile("Bereitschaft", if (e.dienstAn) "Jarvis läuft im Hintergrund" else "Angehalten", if (e.dienstAn) f.erfolg else f.textLeise)
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("An", aktiv = e.dienstAn) { vm.dienstSchalten(true) }
                    Chip("Aus", aktiv = !e.dienstAn) { vm.dienstSchalten(false) }
                }
                if (!vm.akkuFrei) {
                    Text("Android darf Jarvis bei gesperrtem Handy noch schlafen legen.", color = f.textLeise, fontSize = 14.sp, modifier = Modifier.padding(top = 14.dp))
                    Knopf("Akku-Sparen für Jarvis ausschalten", Modifier.padding(top = 8.dp).fillMaxWidth(), haupt = false) {
                        runCatching { activity.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${activity.packageName}"))) }
                    }
                }
                if (!vm.hinweiseAn) Text("Ohne Benachrichtigungen fehlt die Statuszeile, die Jarvis wach hält. Erlauben unter Einstellungen → Benachrichtigungen.", color = f.textLeise, fontSize = 14.sp, modifier = Modifier.padding(top = 14.dp))
                Unterzeile("App-Sperre mit Fingerabdruck")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Mit App-Sperre kein Bild in der Übersicht der letzten Apps (sofort, nicht erst beim nächsten Öffnen).
                    Chip("An", aktiv = e.appSperre) { e.appSperre = true; if (android.os.Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(false) }
                    Chip("Aus", aktiv = !e.appSperre) { e.appSperre = false; if (android.os.Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(true) }
                }
                Text("Gesperrt wird beim Öffnen und nach 30 Sekunden außerhalb der App. Für ChatGPT bleibt Jarvis trotzdem erreichbar.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                Unterzeile("Darstellung")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to "Automatisch", "hell" to "Hell", "dunkel" to "Dunkel").forEach { (id, name) -> Chip(name, aktiv = e.modus == id) { e.modus = id } }
                }
                Unterzeile("Antwortdesign")
                Text("Klassisch oder dynamisch (Google A2UI) wählst du jetzt im Reiter „UI“, mit Vorschau.", color = f.textSchwach, fontSize = 13.sp)
                Unterzeile("Seitenleiste öffnen")
                // Während des Ziehens nur hier merken, gespeichert wird beim Loslassen.
                var wischen by remember(e.leistenWischen) { mutableFloatStateOf(e.leistenWischen.toFloat()) }
                Slider(
                    value = wischen, onValueChange = { wischen = it }, onValueChangeFinished = { e.leistenWischen = wischen.roundToInt() },
                    valueRange = 0f..100f, steps = 9,
                    colors = SliderDefaults.colors(thumbColor = f.primaer, activeTrackColor = f.primaer, inactiveTrackColor = f.rand, activeTickColor = f.aufPrimaer, inactiveTickColor = f.textSchwach),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Leicht", color = f.textLeise, fontSize = 13.sp)
                    Text("Schwer", color = f.textLeise, fontSize = 13.sp)
                }
                Text("Leicht: ein kurzer Wisch von links nach rechts öffnet die Gesprächsleiste. Schwer: nur ein deutlich längerer Wisch.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                if (!de.frank.jarvis.data.Geraet.istTablet) {
                    Unterzeile("Sicherheit")
                    Knopf("Plugin-Adresse erneuern", Modifier.fillMaxWidth(), haupt = false, farbe = f.gefahr) { vm.adresseErneuern() }
                    Text("Macht die bisherige Adresse ungültig. Danach in ChatGPT neu eintragen.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }

        if (reiter == "system") CloudSicherungKarte()

        Text(
            "Jarvis ${BuildConfig.VERSION_NAME} · Stand ${BuildConfig.VERSION_BUMPED_AT}",
            Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp), color = f.textSchwach, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
    }
}

/** Karte mit beiden Stillezeiten nach dem Weckwort. */
@Composable
private fun StillezeitKarte(vm: AppViewModel) {
    val f = LocalFarben.current
    val e = vm.einstellungen
    Bereich("Stillezeit: Wie lange das Mikrofon offen bleibt") {
        Text("So lange bleibt das Mikrofon nach deinem letzten Wort offen: in der App 1 bis 15 Sekunden, außerhalb bis 2 Minuten. Eine Frage darf das Fünffache der Stillezeit dauern, mindestens 2 Minuten, höchstens knapp 10. Sagst du nach dem Piepton gar nichts, schließt es nach derselben Stillezeit, gezählt ab dem hörbaren Ende des Pieptons (außerhalb der App etwas später, solange die Spracherkennung noch lädt, höchstens 5 Sekunden). Der zweite Regler gilt, wenn das Gespräch außerhalb der App begann oder das Handy gesperrt ist. Gilt nicht im Live-Modus.", color = f.textSchwach, fontSize = 13.sp)
        if (!e.weckwortAn) Text("Das Weckwort ist gerade aus; du schaltest es weiter unten unter „Hey Jarvis“ ein.", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        StillezeitRegler("Stillezeit in der App", Einstellungen.STILLE_MAX_MS, { e.stilleInAppMs }, vm) { e.stilleInAppMs = it }
        StillezeitRegler("Stillezeit außerhalb der App (Hintergrund oder Bildschirm aus)", Einstellungen.STILLE_AUSSEN_MAX_MS, { e.stilleAussenMs }, vm) { e.stilleAussenMs = it }
    }
}

/** Eine Stillezeit per Regler; [lies] liefert den gespeicherten Wert. Gespeichert wird beim Loslassen, beim Verlassen kommt die Meldung. */
@Composable
private fun StillezeitRegler(titel: String, maxMs: Int, lies: () -> Int, vm: AppViewModel, setze: (Int) -> Unit) {
    val f = LocalFarben.current
    val ms = lies()
    val stufen = remember(maxMs) { Einstellungen.stilleStufen(maxMs) }
    var entwurf by remember { mutableStateOf(ms) }
    // Der Wert, auf dem der Entwurf beruht: Hat Jarvis ihn inzwischen per Sprache geändert, gewinnt das Gesprochene.
    var basis by remember { mutableStateOf(ms) }
    // Stand seit dem Öffnen oder der letzten Änderung per Sprache: Nur eine Abweichung davon ist eine Meldung wert.
    var anfang by remember { mutableStateOf(ms) }
    // Per Sprache geändert, während der Bildschirm offen ist: Der Regler zieht mit.
    LaunchedEffect(ms) { if (ms != basis) { entwurf = ms; basis = ms; anfang = ms } }
    val liesAktuell by rememberUpdatedState(lies)
    val setzeAktuell by rememberUpdatedState(setze)
    DisposableEffect(Unit) {
        onDispose {
            val jetzt = liesAktuell()
            if (jetzt == basis) {
                if (entwurf != jetzt) setzeAktuell(entwurf)
                // Beide Stillezeiten geändert: Die zweite Meldung darf die erste nicht verdrängen.
                if (entwurf != anfang) vm.meldung = listOfNotNull(vm.meldung?.takeIf { it.startsWith("Stillezeit") }, "$titel: jetzt ${Einstellungen.stilleText(entwurf)}.").joinToString(" ")
            }
        }
    }
    Unterzeile(titel)
    Text(Einstellungen.stilleAnzeige(entwurf), color = f.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    // Ein per Sprache gesetzter Wert zwischen zwei Rasten bleibt genau erhalten, bis der Regler auf eine andere Raste kommt.
    val position = stufen.indices.minByOrNull { kotlin.math.abs(stufen[it] - entwurf) } ?: 0
    Slider(
        value = position.toFloat(),
        onValueChange = { val neu = it.roundToInt().coerceIn(stufen.indices); if (neu != position) entwurf = stufen[neu] },
        onValueChangeFinished = { if (entwurf != liesAktuell()) { basis = entwurf; setze(entwurf) } },
        valueRange = 0f..stufen.lastIndex.toFloat(),
        colors = SliderDefaults.colors(thumbColor = f.primaer, activeTrackColor = f.primaer, inactiveTrackColor = f.rand),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("1 Sekunde", color = f.textLeise, fontSize = 13.sp)
        Text(if (maxMs >= 60_000) "${maxMs / 60_000} Minuten" else "${maxMs / 1_000} Sekunden", color = f.textLeise, fontSize = 13.sp)
    }
}

/** Restguthaben der Anthropic-API (Organisationscredits der Claude Console); dazu An- und Abmelden bei der Console. */
@Composable
private fun AnthropicGuthaben(vm: AppViewModel) {
    val f = LocalFarben.current
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.anthropicGuthabenAbfragen() }
    val g = vm.anthropicGuthaben
    var anmelden by rememberSaveable { mutableStateOf(false) }
    val konsole by de.frank.jarvis.faehigkeit.AnthropicGuthabenFaehigkeit.verbunden.collectAsState()
    Unterzeile("Guthaben (Claude Console)")
    if (konsole == false) KonsolenWarnung(Modifier.padding(bottom = 8.dp)) { anmelden = true }
    Text(
        if (g == null) (if (vm.anthropicGuthabenLaedt) "Wird abgefragt …" else "Noch nicht abgefragt.") else g.zeile(),
        color = if (g?.restUsd == null) f.textLeise else f.text,
        fontSize = 15.sp, fontWeight = if (g?.restUsd != null) FontWeight.SemiBold else FontWeight.Normal,
    )
    if (g?.restUsd != null) Text(
        g.details() + (g.kurs?.let { " · Kurs EZB " + g.kursDatum } ?: "") + (g.hinweis?.let { "\n$it" } ?: ""),
        color = if (g.hinweis != null) f.gefahr else f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
    )
    Knopf(if (vm.anthropicGuthabenLaedt) "Wird abgefragt …" else "Jetzt abfragen", Modifier.padding(top = 10.dp).fillMaxWidth(), haupt = false) { vm.anthropicGuthabenAbfragen(erzwingen = true) }
    if (vm.anthropicConsoleAngemeldet) Knopf("Bei der Claude Console abmelden", Modifier.padding(top = 8.dp).fillMaxWidth(), haupt = false) { vm.anthropicConsoleAbmelden() }
    if (!vm.anthropicConsoleAngemeldet || konsole == false) Knopf("Bei der Claude Console anmelden", Modifier.padding(top = 8.dp).fillMaxWidth()) { anmelden = true }
    Text("Jarvis liest das Guthaben so, wie es die Claude Console oben rechts zeigt. Dafür einmal anmelden, per E-Mail-Code oder Google; die Anmeldung bleibt, bis du dich selbst abmeldest.",
        color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    if (anmelden) ConsoleAnmeldung(onFertig = { anmelden = false; vm.anthropicConsoleAnmeldungPruefen() })
}

/** Eingebetteter Browser mit der Anmeldeseite der Claude Console; schließt sich, sobald die Sitzung steht. */
@Composable
internal fun ConsoleAnmeldung(onFertig: () -> Unit) {
    // Nur beim Öffnen: Danach zeigt jede Sitzung im Browser, dass die Anmeldung geglückt ist.
    remember { de.frank.jarvis.faehigkeit.AnthropicGuthabenFaehigkeit.anmeldungVorbereiten() }
    AnmeldeBrowser(
        "Claude Console anmelden", de.frank.jarvis.faehigkeit.AnthropicGuthabenFaehigkeit.LOGIN_URL, googleTauglich = true,
        fertig = { de.frank.jarvis.faehigkeit.AnthropicGuthabenFaehigkeit.browserAngemeldet() },
        onFertig = onFertig,
    )
}

/** Eingebetteter Browser mit der Google-Anmeldung; schließt sich, sobald AI Studio erreicht ist. */
@Composable
internal fun GoogleAnmeldung(onFertig: () -> Unit) = AnmeldeBrowser(
    "Bei Google anmelden", de.frank.jarvis.faehigkeit.GoogleGuthabenFaehigkeit.LOGIN_URL, googleTauglich = true,
    fertig = { u -> de.frank.jarvis.faehigkeit.GoogleGuthabenFaehigkeit.angemeldet() && u.startsWith("https://aistudio.google.com") },
    onFertig = onFertig,
)

/**
 * [googleTauglich]: Google lehnt die Anmeldung in eingebetteten Browsern ab, die sich als WebView ausweisen („; wv“);
 * mit dem Kennzeichen des normalen Chrome lässt sie sie zu.
 */
@Composable
internal fun AnmeldeBrowser(titel: String, url: String, googleTauglich: Boolean, fertig: (String) -> Boolean, onFertig: () -> Unit) {
    val f = LocalFarben.current
    androidx.compose.ui.window.Dialog(onDismissRequest = onFertig, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(f.hgOben)) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(titel, Modifier.weight(1f), color = f.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Knopf("Schließen", haupt = false) { onFertig() }
            }
            androidx.compose.ui.viewinterop.AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                    var erledigt = false
                    val rahmen = android.widget.FrameLayout(ctx)
                    fun pruefen(u: String) {
                        android.webkit.CookieManager.getInstance().flush()
                        if (!erledigt && fertig(u)) { erledigt = true; onFertig() }
                    }
                    // Das Cookie kann später kommen als die neue Adresse: regelmäßig nachsehen, bis der Browser zu ist.
                    val wache = object : Runnable {
                        override fun run() {
                            val haupt = rahmen.getChildAt(0) as? android.webkit.WebView ?: return
                            haupt.url?.let(::pruefen)
                            if (!erledigt) rahmen.postDelayed(this, 1_000L)
                        }
                    }
                    rahmen.postDelayed(wache, 1_000L)
                    fun einrichten(w: android.webkit.WebView) {
                        w.settings.javaScriptEnabled = true
                        w.settings.domStorageEnabled = true
                        if (googleTauglich) w.settings.userAgentString = de.frank.jarvis.faehigkeit.AnthropicGuthabenFaehigkeit.chromeKennung(w.settings.userAgentString)
                        // Die Google-Anmeldung öffnet ein Popup und meldet das Ergebnis per postMessage an die Console zurück;
                        // ohne eigenes Fenster lädt sie im selben WebView und bleibt dort weiß stehen.
                        w.settings.setSupportMultipleWindows(true)
                        w.settings.javaScriptCanOpenWindowsAutomatically = true
                        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
                        w.webViewClient = object : android.webkit.WebViewClient() {
                            override fun onPageFinished(view: android.webkit.WebView?, url: String?) = pruefen(url.orEmpty())
                            // Die Console wechselt nach der Anmeldung per Client-Navigation, ohne neue Seite.
                            override fun doUpdateVisitedHistory(view: android.webkit.WebView?, url: String?, isReload: Boolean) = pruefen(url.orEmpty())
                            override fun onReceivedHttpError(view: android.webkit.WebView?, request: android.webkit.WebResourceRequest?, antwort: android.webkit.WebResourceResponse?) {
                                if (request?.isForMainFrame == true) de.frank.jarvis.observability.Logbuch.netz("Anmeldeseite antwortet mit ${antwort?.statusCode}", request.url.host.orEmpty() + request.url.path.orEmpty())
                            }
                        }
                        w.webChromeClient = object : android.webkit.WebChromeClient() {
                            override fun onCreateWindow(view: android.webkit.WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean {
                                val popup = android.webkit.WebView(ctx).also(::einrichten)
                                rahmen.addView(popup, android.widget.FrameLayout.LayoutParams(-1, -1))
                                (resultMsg?.obj as? android.webkit.WebView.WebViewTransport)?.webView = popup
                                resultMsg?.sendToTarget()
                                return true
                            }
                            override fun onCloseWindow(window: android.webkit.WebView?) {
                                window?.let { rahmen.removeView(it); it.destroy() }
                                (rahmen.getChildAt(0) as? android.webkit.WebView)?.url?.let(::pruefen)
                            }
                        }
                    }
                    val haupt = android.webkit.WebView(ctx).also(::einrichten)
                    rahmen.addView(haupt, android.widget.FrameLayout.LayoutParams(-1, -1))
                    haupt.loadUrl(url)
                    rahmen
                },
                onRelease = { r -> (0 until r.childCount).mapNotNull { r.getChildAt(it) as? android.webkit.WebView }.forEach { it.destroy() }; r.removeAllViews() },
            )
        }
    }
}

@Composable
internal fun Zeile(titel: String, wert: String, farbe: Color) {
    val f = LocalFarben.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(titel, Modifier.weight(1f), color = f.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Box(Modifier.size(8.dp).glas(f, 4.dp, 0f, farbe, rand = false))
        Text(wert, Modifier.padding(start = 8.dp).weight(1.2f, fill = false), color = farbe, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 3)
    }
}

/**
 * Reihenfolge der Rechner für Programmieraufträge: lang drücken und ziehen. Oben steht der Rechner, an den Aufträge zuerst gehen;
 * gespeichert wird beim Loslassen, der Relay bekommt die Reihenfolge mit jedem Auftrag.
 */
@Composable
private fun RechnerReihenfolge(e: Einstellungen) {
    val f = LocalFarben.current
    // Neu gelesen, wenn sich die gespeicherte Reihenfolge ändert (auch per Sprache über den Einstellungs-Katalog).
    val gespeichert = e.rechnerReihenfolge
    var reihe by remember(gespeichert) { mutableStateOf(gespeichert) }
    var gezogen by remember { mutableStateOf<String?>(null) }
    var versatz by remember { mutableFloatStateOf(0f) }
    var schritt by remember { mutableFloatStateOf(1f) }
    val namen = de.frank.jarvis.data.RECHNER_NAMEN
    Text("Lang drücken und ziehen. Programmieraufträge gehen an den Rechner oben; ist er nicht erreichbar, springt der nächste ein, " +
        "sind alle aus oder belegt, die Cloud. Sol 6.2 läuft am Windows-PC, am Power-PC, an einem Sol-fähigen Mac oder auf dem Hostinger-Server.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
    reihe.forEachIndexed { i, id ->
        key(id) {
            val aktiv = gezogen == id
            Row(
                Modifier.onSizeChanged { schritt = it.height.toFloat() }.padding(top = 8.dp).fillMaxWidth()
                    .zIndex(if (aktiv) 1f else 0f)
                    .graphicsLayer { translationY = if (aktiv) versatz else 0f }
                    .background(if (aktiv) f.primaer.copy(alpha = 0.18f) else f.text.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
                    .pointerInput(id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { gezogen = id; versatz = 0f },
                            onDragEnd = { gezogen = null; versatz = 0f; if (reihe != e.rechnerReihenfolge) e.rechnerReihenfolge = reihe },
                            onDragCancel = { gezogen = null; versatz = 0f; reihe = e.rechnerReihenfolge },
                        ) { change, delta ->
                            change.consume()
                            versatz += delta.y
                            val pos = reihe.indexOf(id)
                            val ziel = when {
                                versatz > schritt / 2 && pos < reihe.lastIndex -> pos + 1
                                versatz < -schritt / 2 && pos > 0 -> pos - 1
                                else -> pos
                            }
                            if (ziel != pos) {
                                reihe = reihe.toMutableList().apply { add(ziel, removeAt(pos)) }
                                versatz -= (ziel - pos) * schritt
                            }
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("${i + 1}. ${namen[id] ?: id}", color = f.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (i == 0) "Standardrechner" else "Ersatz, wenn der obere nicht erreichbar ist", color = f.textSchwach, fontSize = 12.sp)
                }
                Text("≡", color = f.textSchwach, fontSize = 22.sp)
            }
        }
    }
}

@Composable
internal fun Unterzeile(text: String) {
    Text(text, Modifier.padding(top = 16.dp, bottom = 8.dp), color = LocalFarben.current.textLeise, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
}


/** Bereich Anker: automatische Verbindung zu Hause, Weckwort über den Anker, Mikrofone im Gespräch. */
@Composable
private fun AnkerEinstellungen(e: Einstellungen) {
    val f = LocalFarben.current
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val zustand by de.frank.jarvis.audio.AnkerVerbindung.zustand.collectAsState()
    var stand by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(Unit) { de.frank.jarvis.audio.AnkerVerbindung.zustandAktualisieren(app) }
    key(stand) {
        val auto = e.ankerAutoVerbinden
        Zeile("Zu Hause automatisch verbinden", if (!auto) "Aus" else zustand.text,
            when { !auto -> f.textLeise; zustand == de.frank.jarvis.audio.AnkerVerbindung.Zustand.VERBUNDEN -> f.erfolg; zustand == de.frank.jarvis.audio.AnkerVerbindung.Zustand.SUCHT -> f.text; else -> f.textLeise })
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("An", aktiv = auto) { e.ankerAutoVerbinden = true; stand++; de.frank.jarvis.audio.AnkerVerbindung.anstossen(app, "Schalter") }
            Chip("Aus", aktiv = !auto) { e.ankerAutoVerbinden = false; stand++; de.frank.jarvis.audio.AnkerVerbindung.anstossen(app, "Schalter") }
        }
        Text(
            "Ist Bluetooth an und du bist zu Hause, verbindet Jarvis den Anker PowerConf selbst und hält die Verbindung, auch bei gesperrtem Handy: erst alle paar Sekunden, dann seltener. Trennt er sich, verbindet Jarvis sofort neu. Klappt es 15 Minuten lang nicht, kommt eine Meldung mit „Erneut versuchen“. Sind Kopfhörer (etwa deine Sony) verbunden, laufen Ton und Mikrofon über sie: Jarvis trennt den Anker dann und holt ihn zurück, sobald die Kopfhörer weg sind.",
            color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
        )
        if (auto) {
            var radius by remember { mutableFloatStateOf(e.ankerRadius.toFloat()) }
            Text("Umkreis um Zuhause: ${radius.toInt()} m", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            Slider(value = radius, onValueChange = { radius = ((it / 10).toInt() * 10f) }, valueRange = 100f..1000f,
                onValueChangeFinished = { e.ankerRadius = radius.toInt(); de.frank.jarvis.audio.AnkerVerbindung.umkreisNeu(app) })
            if (!de.frank.jarvis.fahrt.Standort.immerErlaubt(app)) Text("Für den Umkreis braucht Jarvis den Standort „Immer zulassen“; ohne gilt das Handy immer als zu Hause.", color = f.textSchwach, fontSize = 12.sp)
        }
        val weck = e.ankerWeckwort
        Zeile("Weckwort über den Anker", if (weck) "An" else "Aus", if (weck) f.erfolg else f.textLeise)
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("An", aktiv = weck) { e.ankerWeckwort = true; stand++; de.frank.jarvis.weckwort.WeckwortDienst.neuLaden(app) }
            Chip("Aus", aktiv = !weck) { e.ankerWeckwort = false; stand++; de.frank.jarvis.weckwort.WeckwortDienst.neuLaden(app) }
        }
        Text(
            "Ist der Anker verbunden, hört Jarvis das Weckwort über dessen Mikrofone (Telefon-Profil). Im Gespräch kommen die Antworten im Medien-Profil in voller Tonqualität; danach geht es zurück ins Telefon-Profil fürs nächste Weckwort. Mit „Mikrofone des Anker im Gespräch“ aus schaltet er gleich nach dem Weckwort ins Medien-Profil und du sprichst ins Handy. Spielt Musik oder ist der Anker nicht verbunden, hört das Handy.",
            color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
        )
        if (weck) {
            var faktor by remember(e.ankerVerstaerkung) { mutableFloatStateOf(e.ankerVerstaerkung.toFloat()) }
            Text("Mikrofon-Verstärkung fürs Weckwort: ${faktor.toInt()}-fach${if (faktor.toInt() == 8) " (Maximum)" else ""}", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            Slider(value = faktor, onValueChange = { faktor = it.toInt().toFloat() }, valueRange = 1f..8f, steps = 6,
                onValueChangeFinished = { e.ankerVerstaerkung = faktor.toInt() })
            Text("Damit erkennt Jarvis auch leise gesprochene Rufe; laute Rufe werden weich begrenzt. Springt das Weckwort zu oft grundlos an, etwas zurückdrehen.", color = f.textSchwach, fontSize = 12.sp)
        }
        run {
            var handyFaktor by remember(e.handyVerstaerkung) { mutableFloatStateOf(e.handyVerstaerkung.toFloat()) }
            val stufe = handyFaktor.toInt()
            Text("Handy-Mikrofon fürs Weckwort: ${if (stufe == 1) "normal (1-fach)" else "$stufe-fach"}${if (stufe == 8) " (Maximum)" else ""}", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
            Slider(value = handyFaktor, onValueChange = { handyFaktor = it.toInt().toFloat() }, valueRange = 1f..8f, steps = 6,
                onValueChangeFinished = { e.handyVerstaerkung = handyFaktor.toInt() })
            Text("Verstärkt das eingebaute Mikrofon nur beim Lauschen auf das Weckwort, wenn Jarvis über Handy oder Tablet hört, etwa für ein geflüstertes Weckwort. Die Spracheingabe danach, Diktat, Live-Modus und Anker bleiben normal. Android lässt Apps die Mikrofon-Hardware nicht lauter stellen, deshalb verstärkt Jarvis digital; Rauschen wird mit angehoben. Springt das Weckwort grundlos an, zurückdrehen.", color = f.textSchwach, fontSize = 12.sp)
        }
        val konferenz = e.konferenzMikrofonAn
        Zeile("Mikrofone des Anker im Gespräch", if (konferenz) "An" else "Aus", if (konferenz) f.erfolg else f.textLeise)
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("An", aktiv = konferenz) { e.konferenzMikrofonAn = true; stand++ }
            Chip("Aus", aktiv = !konferenz) { e.konferenzMikrofonAn = false; stand++ }
        }
        Text(
            "Ist der Anker verbunden, hört Jarvis dir im Gespräch nach dem Weckwort und im Live-Modus über dessen Mikrofone zu, nur solange er zuhört; die Antworten kommen in voller Qualität.",
            color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
        )
    }
}


/** Einstellungen → Fähigkeiten: alle Plugins (Skills) mit Beschreibung; Arbeitsabläufe lassen sich hier direkt starten. */
@Composable
private fun FaehigkeitenReiter(vm: AppViewModel) {
    val f = LocalFarben.current
    Bereich("Fähigkeiten (Plugins)", aufklappbar = false) {
        Text("Gezielt aufrufbare Arbeitsabläufe. Sie starten nur von hier oder über Plus → Plugins in der Eingabeblase, nie von selbst aus einer normalen Frage.",
            color = f.textSchwach, fontSize = 13.sp)
        Plugins.alle.forEach { p ->
            Spacer(Modifier.height(14.dp))
            Text(p.titel, color = f.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(p.beschreibung, color = f.textLeise, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            p.start?.let { start -> Knopf("${p.titel} öffnen", Modifier.padding(top = 8.dp).fillMaxWidth()) { start(vm) } }
        }
    }
}

@Composable
private fun ClaudeEinstellungen(vm: AppViewModel, activity: ComponentActivity) {
    val e = vm.einstellungen
    val f = LocalFarben.current
    val status by ClaudeSprachchat.status.collectAsState()
    val hoert by de.frank.jarvis.weckwort.Weckwort.hoertZu.collectAsState()
    var installiert by remember { mutableStateOf(false) }
    var verbunden by remember { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        installiert = ClaudeSprachchat.verfuegbar(activity)
        verbunden = ProscenicBedienung.eingeschaltet(activity)
        onPauseOrDispose { }
    }
    val wort = e.claudeWort
    Bereich("Claude-Weckwort", aufklappbar = false) {
        Text("Sag bei entsperrtem Gerät „$wort“. Jarvis öffnet einen neuen Chat in Claude und drückt dort die Sprachtaste. Sobald Claude zuhört, kannst du die App wechseln. " +
            "Erkannt wird es mit demselben Modell und denselben Regeln wie Jarvis' eigene Phrase, gleichzeitig mit Jarvis.", color = f.textLeise, fontSize = 14.sp)
        val konflikt = e.claudeKonflikt
        val an = e.claudeWeckwort
        Zeile("Auf „$wort“ hören", when {
            !an -> "Aus"
            konflikt -> "Pausiert"
            !installiert -> "Claude fehlt"
            !verbunden -> "Bedienungshilfe fehlt"
            !vm.weckwortMikro -> "Mikrofon fehlt"
            hoert -> "Hört zu"
            else -> "Pausiert"
        }, if (e.claudeAktiviert && hoert && installiert && verbunden) f.erfolg else f.textLeise)
        Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((wert, name) in listOf(true to "An", false to "Aus")) {
                Chip(name, aktiv = an == wert) {
                    if (!wert || !konflikt) {
                        e.claudeWeckwort = wert
                        if (!wert) vm.claudeStimmeAnlernenAbbrechen()
                        ClaudeSprachchat.status.value = ""
                        if (wert && !vm.weckwortMikro) vm.weckwortMikroAnfragen()
                        WeckwortDienst.abgleichen(activity)
                    }
                }
            }
        }
        Text("Melde dich in Claude an und erlaube dort das Mikrofon. Die Bedienungshilfe „Jarvis Staubsauger“ sucht die Sprachtaste auf Deutsch oder Englisch. Während des Gesprächs pausiert die Weckworterkennung.", color = f.textSchwach, fontSize = 13.sp)
        if (konflikt) Text("Diese Phrase ist schon für Jarvis vergeben. „$wort“ bleibt aus, solange Jarvis sie nutzt.", color = f.gefahr)
        if (!installiert) Text("Die Claude-App mit Unterstützung für neue Chats fehlt.", color = f.gefahr)
        if (!verbunden) Knopf("Bedienungshilfe öffnen", Modifier.padding(top = 10.dp).fillMaxWidth(), haupt = false) {
            activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        if (an && !vm.weckwortMikro) Knopf("Mikrofon erlauben", Modifier.fillMaxWidth()) { vm.weckwortMikroAnfragen() }
        if (an && status.isNotBlank()) Text(status, color = f.textLeise, modifier = Modifier.padding(top = 10.dp))
        val profil by de.frank.jarvis.weckwort.Stimmprofil.stand.collectAsState()
        val claudeProfil by de.frank.jarvis.weckwort.ClaudeStimmprofil.stand.collectAsState()
        if (e.claudeAktiviert && hoert && installiert && verbunden && profil.anlernen == null && claudeProfil.anlernen == null) Knopf("Neuen Sprachchat starten", Modifier.padding(top = 10.dp).fillMaxWidth()) {
            WeckwortDienst.claudeStarten(activity)
        }

        // Eigenes Aktivierungswort für Claude, eingegeben und geprüft wie Jarvis' eigene Phrase.
        Unterzeile("Aktivierungswort")
        var phrase by rememberSaveable { mutableStateOf(e.claudePhrase) }
        Text(
            "Aktiv: „${e.claudePhrase}“. Das Modell kennt nur englische Laute: Sprich das Wort englisch aus. " +
                "Drei Wörter mit verschiedenen Anfangslauten erkennt es am sichersten.",
            color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
        )
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Eingabe(phrase, { phrase = it }, "z. B. HEY CLAUDE", Modifier.weight(1f), senden = { vm.claudePhraseSetzen(phrase) })
            Spacer(Modifier.width(8.dp))
            Knopf("Übernehmen", haupt = phrase.trim().uppercase() != e.claudePhrase) { vm.claudePhraseSetzen(phrase) }
        }
        FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("HEY CLAUDE", "OKAY HELLO CLAUDE", "HEY BUDDY CLAUDE", "CLAUDE WAKE UP").forEach { vorschlag ->
                Chip(vorschlag, aktiv = e.claudePhrase == vorschlag) { phrase = vorschlag; vm.claudePhraseSetzen(vorschlag) }
            }
        }

        Unterzeile("Empfindlichkeit")
        EmpfindlichkeitWahl(e.claudeEmpfindlichkeit) { vm.claudeEmpfindlichkeit(it) }
        Text(
            "Gilt nur für „$wort“; bis du hier etwas wählst, gilt die Stufe von Jarvis. Hoch: springt leichter an, auch bei Fahrgeräusch, und lässt die Stimmerkennung großzügiger urteilen. " +
                "Sehr hoch: auch schnell, leise und verschliffen, dafür öfter ohne Grund. Niedrig: nur bei deutlichem „$wort“.",
            color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
        )

        // Stimmprofil für das Claude-Weckwort: derselbe Ablauf wie bei Jarvis, in eigener Datei.
        StimmTraining(
            claudeProfil, wort, hoert,
            wirkung = "Danach startet Claude nur noch auf deine Stimme. Bis dahin prüft Jarvis Claude-Rufe mit deinem Jarvis-Training, das erkennt dich hier viel schlechter",
            abgewiesenUm = null,
            starten = { vm.claudeStimmeAnlernen() }, abbrechen = { vm.claudeStimmeAnlernenAbbrechen() }, zuruecksetzen = { vm.claudeStimmeLoeschen() },
        )
    }
}

/** Die vier Stufen der Weckwort-Empfindlichkeit (Jarvis und Claude gleich). */
@Composable
private fun EmpfindlichkeitWahl(aktiv: String, waehlen: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("niedrig" to "Niedrig", "normal" to "Normal", "hoch" to "Hoch", "sehr_hoch" to "Sehr hoch").forEach { (id, name) ->
            Chip(name, aktiv = aktiv == id) { waehlen(id) }
        }
    }
}

/**
 * „Nur auf meine Stimme hören“ für ein Weckwort (Jarvis und Claude gleich): Stand mit Proben und Runden, jederzeit eine weitere
 * Runde, die zu den vorhandenen Proben hinzukommt, und das vollständige Zurücksetzen (mit Nachfrage).
 */
@Composable
private fun StimmTraining(
    stand: de.frank.jarvis.weckwort.StimmprofilSpeicher.Stand, wort: String, hoert: Boolean, wirkung: String, abgewiesenUm: Long?,
    starten: () -> Unit, abbrechen: () -> Unit, zuruecksetzen: () -> Unit,
) {
    val f = LocalFarben.current
    val ziel = de.frank.jarvis.weckwort.Stimmprofil.ANLERN_ZIEL
    var nachfrage by remember { mutableStateOf(false) }
    Unterzeile("Nur auf meine Stimme hören")
    val vorhanden = stand.proben > 0 || stand.stimmen > 0
    val fremd = stand.andereProben > 0
    val runden = if (fremd) stand.andereRunden else stand.runden
    val umfang = "${if (fremd) stand.andereProben else stand.proben} Proben aus ${if (runden == 1) "1 Runde" else "$runden Runden"}"
    val anlernen = stand.anlernen
    when {
        anlernen != null -> {
            Zeile("Runde ${stand.runden + 1} läuft", "Probe ${minOf(anlernen + 1, ziel)} von $ziel", f.primaer)
            // Erste Runde: nah, im Raum und von weitem. Jede weitere dort, wo Frank gerade ist (etwa im Auto): nur die Sprechweise wechselt.
            val (abstand, anleitung) = if (stand.runden == 0) anlernAnleitung(anlernen, wort) else weitereAnleitung(anlernen, wort)
            Text(
                if (hoert) "$abstand: $anleitung Nach jedem erkannten Mal kommt ein kurzer Ton, dann kurz warten und noch einmal. " +
                    "Hörst du keinen Ton, etwas lauter oder näher." + (if (stand.runden > 0) " Deine bisherigen Proben ($umfang) bleiben, auch wenn du abbrichst." else "")
                else "Jarvis hört gerade nicht zu (er liest vor oder nimmt auf). Sobald „Hört zu“ oben steht, kann es losgehen.",
                color = f.text, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 6.dp),
            )
            Knopf("Runde abbrechen", Modifier.padding(top = 10.dp).fillMaxWidth(), haupt = false) { abbrechen() }
        }
        // Training einer anderen Phrase: nie still ersetzen. Es gilt wieder, sobald das alte Wort eingestellt ist.
        fremd -> {
            Zeile("Training für „${stand.anderePhrase}“", umfang, f.primaer)
            Text(
                "Dieses Training gehört zum vorigen Aktivierungswort und ist wieder da, wenn du es zurückstellst. " +
                    "Um „$wort“ anzulernen, setz es zuerst zurück.",
                color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
            )
            ZuruecksetzenZeile(nachfrage, umfang, stand.anderePhrase, { nachfrage = it }, zuruecksetzen)
        }
        vorhanden -> {
            Zeile("Stimmerkennung", if (stand.stimmeAktiv) "Aktiv" else "Unvollständig", if (stand.stimmeAktiv) f.erfolg else f.primaer)
            Zeile("Training", umfang, f.text)
            Text(
                (if (stand.stimmeAktiv) "Alle Proben zusammen gelten für „$wort“; in ${stand.stimmen} davon steckt dein Stimm-Fingerabdruck. Andere Menschen, Fernseher und Radio weist Jarvis ab." +
                    (stand.letzteStimme?.let { s -> " Zuletzt: Übereinstimmung ${(s * 100).toInt()} %, nötig ${((stand.stimmSchwelle ?: 0f) * 100).toInt()} %." } ?: "")
                else "Bisher kam zu wenig Sprache für den Stimm-Fingerabdruck an. Bitte eine weitere Runde, etwas deutlicher oder näher.") +
                    " Eine weitere Runde kommt dazu und ersetzt nichts: Mach sie dort, wo „$wort“ schlecht ankommt, zum Beispiel im Auto mit laufender Klimaanlage (im Stand oder als Beifahrer).",
                color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
            )
            abgewiesenUm?.let { um ->
                val zeit = java.time.Instant.ofEpochMilli(um).atZone(java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM., HH:mm 'Uhr'"))
                Text("Zuletzt abgewiesen: $zeit", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
            ZuruecksetzenZeile(nachfrage, umfang, wort, { nachfrage = it }, zuruecksetzen) { Knopf("Weitere Runde", Modifier.weight(1f)) { starten() } }
        }
        else -> {
            Text(
                "Sag fünfzehnmal „$wort“: fünfmal nah, fünfmal aus etwa zwei Metern, fünfmal aus etwa fünf Metern, mal schnell, mal langsam, leise, laut und " +
                    "aus verschiedenen Richtungen; Jarvis sagt dir jedes Mal, wie. $wirkung. Dauert drei Minuten. " +
                    "Weitere Runden, etwa im Auto, kannst du jederzeit anhängen.",
                color = f.textSchwach, fontSize = 13.sp,
            )
            Knopf("Stimme anlernen", Modifier.padding(top = 10.dp).fillMaxWidth()) { starten() }
        }
    }
}

/** „Zurücksetzen“ mit Nachfrage; [daneben] steht links davon. */
@Composable
private fun ZuruecksetzenZeile(nachfrage: Boolean, umfang: String, wort: String, setNachfrage: (Boolean) -> Unit, zuruecksetzen: () -> Unit, daneben: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    val f = LocalFarben.current
    if (nachfrage) Text("Wirklich alle $umfang für „$wort“ löschen? Das lässt sich nicht zurückholen.", color = f.gefahr, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (nachfrage) {
            Knopf("Behalten", Modifier.weight(1f), haupt = false) { setNachfrage(false) }
            Knopf("Alles löschen", Modifier.weight(1f), haupt = false, farbe = f.gefahr) { setNachfrage(false); zuruecksetzen() }
        } else {
            daneben()
            Knopf("Zurücksetzen", Modifier.weight(1f), haupt = false, farbe = f.gefahr) { setNachfrage(true) }
        }
    }
}

/** Anleitung je Probe ab der zweiten Runde: Frank bleibt, wo er ist (Auto, Küche, Sofa), nur die Sprechweise wechselt. */
private fun weitereAnleitung(anlernen: Int, wort: String): Pair<String, String> = when (anlernen % 5) {
    0 -> "Normal" to "Bleib, wo du bist, mit den Geräuschen um dich, und sag „$wort“ wie sonst auch."
    1 -> "Schnell" to "Sag „$wort“ schnell, in einem Zug."
    2 -> "Laut" to "Sag „$wort“ lauter, gegen das Geräusch an."
    3 -> "Beiläufig" to "Sag „$wort“ beiläufig, den Blick nach vorn statt zum Handy."
    else -> "Langsam" to "Sag „$wort“ langsam und deutlich."
}

/**
 * Anleitung je Probe beim Anlernen eines Weckworts (Jarvis und Claude gleich): Abstand, Richtung und Sprechweise, damit das Profil
 * die Stimme nah, im Raum und von weitem lernt, schnell und langsam, leise und laut, auch vom Handy weg gesprochen.
 */
private fun anlernAnleitung(anlernen: Int, wort: String): Pair<String, String> =
    when (anlernen) {
        0 -> "Nah, normal" to "Halte das Handy wie gewohnt und sag „$wort“ in normaler Lautstärke."
        1 -> "Nah, schnell" to "Sag „$wort“ schnell, in einem Zug, so wie es dir im Alltag rausrutscht."
        2 -> "Nah, leise" to "Sag „$wort“ leise, fast beiläufig."
        3 -> "Nah, betont" to "Sag „$wort“ deutlich lauter und mit Nachdruck."
        4 -> "Nah, langsam" to "Sag „$wort“ langsam und gedehnt."
        5 -> "2 Meter, von vorn" to "Leg das Handy hin, geh etwa zwei Meter weg und sag „$wort“ normal zum Handy hin."
        6 -> "2 Meter, von links" to "Stell dich etwa zwei Meter links vom Handy hin und sag „$wort“ schnell."
        7 -> "2 Meter, von rechts" to "Stell dich etwa zwei Meter rechts vom Handy hin und sag „$wort“ normal."
        8 -> "2 Meter, von hinten" to "Geh etwa zwei Meter hinter das Handy und sag „$wort“ etwas tiefer, entspannt."
        9 -> "2 Meter, abgewandt" to "Dreh dem Handy in etwa zwei Metern den Rücken zu und sag „$wort“ schnell."
        10 -> "5 Meter, normal" to "Geh etwa fünf Meter weg, zum Beispiel in die Küche, und sag „$wort“ so laut, wie du es von dort sagen würdest."
        11 -> "5 Meter, schnell" to "Aus etwa fünf Metern: Sag „$wort“ schnell, in einem Zug."
        12 -> "5 Meter, gerufen" to "Aus etwa fünf Metern: Ruf „$wort“ laut."
        13 -> "5 Meter, Nebenraum" to "Geh in den Nebenraum oder hinter eine Ecke und sag „$wort“ so, wie du es von dort sagen würdest."
        else -> "5 Meter, beiläufig" to "Aus etwa fünf Metern, vom Handy abgewandt: Sag „$wort“ schnell und beiläufig, wie beim Hantieren in der Küche."
    }
