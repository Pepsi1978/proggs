package de.frank.jarvis.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.frank.jarvis.faehigkeit.AnthropicGuthabenFaehigkeit
import de.frank.jarvis.faehigkeit.GoogleGuthabenFaehigkeit
import de.frank.jarvis.faehigkeit.KontingenteFaehigkeit
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.antippen

/** Reiter „Kontingente“: je Anbieter die Limits mit Verbrauch, Zurücksetzen in deutscher Zeit und Tempo. */
@Composable
internal fun KontingenteReiter(vm: AppViewModel) {
    val f = LocalFarben.current
    LaunchedEffect(Unit) { vm.kontingenteAbfragen(); vm.anthropicGuthabenAbfragen(); vm.googleGuthabenAbfragen() }
    var anmelden by rememberSaveable { mutableStateOf<String?>(null) }
    Knopf(if (vm.kontingenteLaedt || vm.anthropicGuthabenLaedt || vm.googleGuthabenLaedt) "Wird abgefragt …" else "Jetzt neu abfragen", Modifier.fillMaxWidth(), haupt = false) { vm.kontingenteAbfragen(erzwingen = true); vm.anthropicGuthabenAbfragen(erzwingen = true); vm.googleGuthabenAbfragen(erzwingen = true) }
    val stand = vm.kontingente
    if (stand == null || stand.anbieter.isEmpty()) {
        Text(if (vm.kontingenteLaedt) "Wird abgefragt …" else "Noch nicht abgefragt.", color = f.textLeise, fontSize = 15.sp, modifier = Modifier.padding(4.dp))
        Bereich("Claude", startOffen = true, kopf = { AktualisierenKnopf(vm, "claude", "Claude", null) }) { LaufAnzeige(vm, "claude", null); ApiFreikontingent(vm) }
        Bereich("ChatGPT / Codex (OpenAI)", startOffen = true, kopf = { AktualisierenKnopf(vm, "codex", "ChatGPT", null) }) { LaufAnzeige(vm, "codex", null) }
        Bereich("Kimi", startOffen = true, kopf = { AktualisierenKnopf(vm, "kimi", "Kimi", null) }) { LaufAnzeige(vm, "kimi", null) }
        Bereich("Gemini / Antigravity (Google)", startOffen = true, kopf = { AktualisierenKnopf(vm, "gemini", "Gemini", null) }) { LaufAnzeige(vm, "gemini", null); AiStudioUebersicht(vm) }
    } else {
        val jetzt = System.currentTimeMillis() / 1000
        stand.anbieter.forEach { a ->
            Bereich(a.titel, startOffen = true, kopf = { AktualisierenKnopf(vm, a.id, a.titel, a) }) {
                LaufAnzeige(vm, a.id, a)
                if (a.limits.isEmpty() && a.hinweis == null && vm.laufVon(a.id, a) == null) Text("Noch nicht abgefragt.", color = f.textLeise, fontSize = 15.sp)
                if (a.konto.isNotEmpty()) Text(a.konto, color = f.textSchwach, fontSize = 13.sp)
                val fable = a.fable(jetzt)
                a.limits.forEach { l ->
                    val schnell = l.zuSchnell(jetzt)
                    val genutzt = l.genutztJetzt(jetzt).coerceIn(0.0, 100.0)
                    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                        Text(l.name, color = f.textLeise, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        if (fable != null && l.istFable) {
                            // Der Balken unten ist voll, wenn Fable seine Hälfte des Wochenlimits verbraucht hat.
                            Text("Fable: ${fable.anteilText()}", color = if (schnell) f.gefahr else f.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            fable.danachText()?.let { Text(it, color = f.text, fontSize = 14.sp) }
                            Text("Vom Fable-Limit: ${l.anteil(jetzt)} verbraucht, ${l.anteil(jetzt, rest = true)} übrig", color = f.textLeise, fontSize = 14.sp)
                        } else {
                            Text("${l.anteil(jetzt)} verbraucht", color = if (schnell) f.gefahr else f.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            Text("${l.anteil(jetzt, rest = true)} übrig", color = f.textLeise, fontSize = 14.sp)
                        }
                        Box(Modifier.padding(top = 6.dp, bottom = 6.dp).fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(f.flaecheStark)) {
                            Box(Modifier.fillMaxWidth((genutzt / 100.0).toFloat().coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(if (schnell) f.gefahr else f.primaer))
                        }
                        Text(l.resetSatz(jetzt), color = f.text, fontSize = 14.sp)
                        l.tempoText(jetzt).takeIf { it.isNotEmpty() }?.let {
                            Text(if (schnell) "Zu schnell: $it" else it, color = if (schnell) f.gefahr else f.textSchwach, fontSize = 13.sp,
                                fontWeight = if (schnell) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
                a.fableFehlt?.let { Text(it, color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }
                // Nach einem gescheiterten Einzelabruf steht der Grund schon oben im Bereich.
                a.hinweis?.takeIf { vm.laufVon(a.id, a)?.fehler == null }?.let { Text(it, color = if (a.limits.isEmpty() && !a.anmeldenNoetig) f.gefahr else f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }
                a.standText().takeIf { it.isNotEmpty() }?.let { Text(it, color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp)) }
                if (a.id == "claude") ApiFreikontingent(vm)
                if (a.anmeldenNoetig && (a.id == "claude" || a.id == "kimi")) {
                    Knopf(when (a.id) { "claude" -> "Bei claude.ai anmelden"; else -> "Bei Kimi anmelden" }, Modifier.padding(top = 10.dp).fillMaxWidth()) { anmelden = a.id }
                }
                if ((a.id == "claude" || a.id == "kimi") && (a.limits.isNotEmpty() || (a.anmeldenNoetig && a.hinweis?.contains("lehnt") == true))) {
                    Knopf("Abmelden", Modifier.padding(top = 8.dp).fillMaxWidth(), haupt = false) { vm.kontingentAbmelden(a.id) }
                }
                if (a.id == "gemini") AiStudioUebersicht(vm)
            }
        }
    }
    when (anmelden) {
        "claude" -> {
            remember { KontingenteFaehigkeit.claudeAnmeldungVorbereiten() }
            AnmeldeBrowser("Bei claude.ai anmelden", KontingenteFaehigkeit.CLAUDE_LOGIN, googleTauglich = true,
                fertig = { KontingenteFaehigkeit.claudeSitzungImBrowser() != null },
                onFertig = { KontingenteFaehigkeit.claudeAnmeldungBeendet(); anmelden = null; vm.kontingenteAbfragen(erzwingen = true) })
        }
        // Kimi nennt nach außen kein festes Zeichen für „angemeldet“: Du siehst deine Limits im Fenster und schließt es dann selbst.
        "kimi" -> AnmeldeBrowser("Bei Kimi anmelden, danach schließen", KontingenteFaehigkeit.KIMI_SEITE, googleTauglich = true,
            fertig = { false }, onFertig = { anmelden = null; vm.kontingenteAbfragen(erzwingen = true) })
    }
}

/** Ein Einzelabruf aus dem Kopf eines Bereichs. [geholt] = Stand des Anbieters danach, [um] = Ende des Abrufs in Sekunden seit 1970. */
internal class KontingentLauf(val laeuft: Boolean, val geholt: Long = 0L, val fehler: String? = null, val um: Long = 0L)

/** Das Ergebnis gilt nur, solange kein neuerer Abruf den Anbieter geändert hat: Sonst stünde „Aktualisiert“ neben einer neuen Störung. */
private fun AppViewModel.laufVon(id: String, a: KontingenteFaehigkeit.Anbieter?): KontingentLauf? =
    kontingentLaeufe[id]?.takeIf { it.laeuft || (it.geholt == (a?.geholt ?: 0L) && (it.fehler != null || a?.hinweis == null)) }

/** Sitzt links neben dem Auf-/Zuklappschalter und zeigt auch im zugeklappten Bereich, wie der letzte Abruf ausging. */
@Composable
private fun AktualisierenKnopf(vm: AppViewModel, id: String, titel: String, a: KontingenteFaehigkeit.Anbieter?) {
    val f = LocalFarben.current
    val lauf = vm.laufVon(id, a)
    Box(Modifier.padding(end = 4.dp).size(40.dp).clip(CircleShape).antippen { vm.kontingentAktualisieren(id) }, contentAlignment = Alignment.Center) {
        when {
            lauf?.laeuft == true -> CircularProgressIndicator(Modifier.size(20.dp), color = f.primaer, strokeWidth = 2.dp)
            lauf?.fehler != null -> Icon(Icons.Rounded.Warning, "$titel: Aktualisierung fehlgeschlagen, erneut versuchen", Modifier.size(22.dp), tint = f.gefahr)
            lauf != null -> Icon(Icons.Rounded.Check, "$titel aktualisiert, erneut aktualisieren", Modifier.size(22.dp), tint = f.primaer)
            else -> Icon(Icons.Rounded.Refresh, "$titel aktualisieren", Modifier.size(22.dp), tint = f.textLeise)
        }
    }
}

@Composable
private fun LaufAnzeige(vm: AppViewModel, id: String, a: KontingenteFaehigkeit.Anbieter?) {
    val f = LocalFarben.current
    val lauf = vm.laufVon(id, a) ?: return
    when {
        lauf.laeuft -> Text("Wird aktualisiert …", color = f.textLeise, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
        lauf.fehler != null -> Text(lauf.fehler, color = f.gefahr, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
        else -> Text("Aktualisiert: " + KontingenteFaehigkeit.zeitText(lauf.um), color = f.primaer, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
    }
}

/** Anthropic-API-Freikontingent als fester Balken bis 100 $, aus dem Stand des Reiters „Guthaben“. Fehlendes steht als „nicht verfügbar“ da. */
@Composable
private fun ApiFreikontingent(vm: AppViewModel) {
    val f = LocalFarben.current
    val g = vm.anthropicGuthaben
    val verbraucht = g?.freiVerbrauchtUsd
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text("Anthropic-API-Freikontingent", color = f.textLeise, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(
            when {
                verbraucht != null -> "${AnthropicGuthabenFaehigkeit.betrag(verbraucht)} $ von 100 $ verbraucht"
                vm.anthropicGuthabenLaedt -> "Wird abgefragt …"
                else -> "Verbrauch nicht verfügbar"
            },
            color = if (verbraucht != null) f.text else f.textLeise, fontSize = if (verbraucht != null) 26.sp else 15.sp, fontWeight = if (verbraucht != null) FontWeight.Bold else FontWeight.Normal,
        )
        // Ohne Wert kein Balken: Ein leerer sähe wie „nichts verbraucht“ aus.
        if (verbraucht != null) Balken((verbraucht / 100.0).toFloat())
        Text(g?.naechstes?.let { "Zurücksetzen voraussichtlich " + bis(it) } ?: "Rücksetzzeitpunkt nicht verfügbar", color = f.text, fontSize = 14.sp)
        g?.hinweis?.let { Text(it, color = f.gefahr, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
        g?.standText()?.takeIf { it.isNotEmpty() }?.let { Text(it, color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
    }
}

/** AI-Studio-Freikontingent (Google-Gutschriften) als Balken wie die Limits, darunter das eingezahlte Geld. Was nicht lesbar ist, steht als „nicht verfügbar“ da, nie als geschätzte Zahl. */
@Composable
private fun AiStudioUebersicht(vm: AppViewModel) {
    val f = LocalFarben.current
    val g = vm.googleGuthaben
    val laedt = vm.googleGuthabenLaedt
    val b = GoogleGuthabenFaehigkeit::betrag
    val rest = g?.restEur
    // Ohne laufende Gutschrift gibt es keine Summe, auf die sich ein Balken beziehen könnte.
    val frei = g?.takeIf { rest != null && it.gewaehrt > 0 }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text("Google-AI-Studio-Freikontingent", color = f.textLeise, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(
            when {
                frei != null -> "${b(frei.verbraucht)} ${frei.waehrung} von ${b(frei.gewaehrt)} ${frei.waehrung} verbraucht"
                laedt -> "Wird abgefragt …"
                rest != null -> "Keine laufende Gutschrift gefunden"
                else -> "Verbrauch nicht verfügbar"
            },
            color = if (frei != null) f.text else f.textLeise, fontSize = if (frei != null) 26.sp else 15.sp, fontWeight = if (frei != null) FontWeight.Bold else FontWeight.Normal,
        )
        // Ohne Wert kein Balken: Ein leerer sähe wie „nichts verbraucht“ aus.
        if (frei != null) {
            Balken((frei.verbraucht / frei.gewaehrt).toFloat())
            Text("${b(rest ?: 0.0)} ${frei.waehrung} verfügbar" + if (frei.abfrageGescheitert) " · letzter Stand" else "", color = f.text, fontSize = 14.sp)
            frei.offen.firstOrNull()?.takeIf { it.ende > 0 }?.let {
                Text("Verfällt als Nächstes: ${b(it.rest)} ${frei.waehrung} am ${GoogleGuthabenFaehigkeit.datum(it.ende)}", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
    val eingezahlt = g?.vorauszahlung
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text("Selbst eingezahltes Guthaben", color = f.textLeise, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (g != null && eingezahlt != null) {
            Text("${b(eingezahlt)} ${g.waehrung}", color = f.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            if (g.vorauszahlungVeraltet) Text("Letzter lesbarer Betrag" + (g.vorauszahlungGelesen.takeIf { it > 0 }?.let { " vom ${GoogleGuthabenFaehigkeit.datum(it / 1000)}" } ?: ""), color = f.gefahr, fontSize = 13.sp)
        } else Text(if (laedt) "Wird abgefragt …" else "Nicht verfügbar", color = f.textLeise, fontSize = 15.sp)
    }
    if (g != null && rest != null && g.waehrung != "€") {
        Text("Google führt dieses Konto in ${g.waehrung}. Jarvis rechnet nicht in Euro um, damit keine geschätzten Beträge entstehen.",
            color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    }
    Fuss(g?.standText().orEmpty(), g?.hinweis, laedt) { vm.googleGuthabenAbfragen(erzwingen = true) }
}
