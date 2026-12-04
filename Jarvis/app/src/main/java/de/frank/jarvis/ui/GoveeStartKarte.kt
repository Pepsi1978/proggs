package de.frank.jarvis.ui

import kotlin.math.roundToInt
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.govee.GoveeAutomatik
import de.frank.jarvis.govee.GoveeLampe
import de.frank.jarvis.govee.GoveeProtokoll
import de.frank.jarvis.govee.GoveeProtokoll.Modus
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.antippen
import de.frank.jarvis.ui.theme.glas
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Stand der Lampen-Karte außerhalb der Komposition (bleibt beim Scrollen erhalten). */
private object GoveeKarteStand {
    var offen by mutableStateOf(false)
    var farbeOffen by mutableStateOf(true)
    var weissOffen by mutableStateOf(false)
    var szenenOffen by mutableStateOf(false)
    var musikOffen by mutableStateOf(false)
    var weckOffen by mutableStateOf(false)
    var timerOffen by mutableStateOf(false)
    var umkreisOffen by mutableStateOf(false)
    var kategorie by mutableStateOf("Natural")
    var szenen by mutableStateOf<List<GoveeProtokoll.Szene>>(emptyList())

    fun tun(c: android.content.Context, arbeit: suspend () -> GoveeLampe.Bericht) {
        if (GoveeLampe.laeuft) { Toast.makeText(c, "Moment, die Lampe wird gerade geschaltet", Toast.LENGTH_SHORT).show(); return }
        GoveeLampe.bereich.launch {
            val b = runCatching { arbeit() }.getOrNull()
            if (b != null && !b.ok) withContext(Dispatchers.Main) { Toast.makeText(c, b.text, Toast.LENGTH_LONG).show() }
        }
    }
}

private val FARBEN = listOf(0xFF3B1F, 0xFF7A00, 0xFFA307, 0xFFD400, 0x9BE15D, 0x00C853, 0x00BFA5, 0x00B8FF, 0x2962FF, 0x7C4DFF, 0xD500F9, 0xFF4081)

private fun farbe(rgb: Int) = Color(0xFF000000 or rgb.toLong())

/** Leuchtfarbe für Anzeige und Tönung. */
private fun leuchtfarbe(z: GoveeLampe.Zustand?): Color = when (z?.modus) {
    null -> farbe(0xFFA307)
    Modus.FARBE -> farbe(z.rgb)
    Modus.WEISS -> farbe(GoveeProtokoll.kelvinRgb(z.kelvin))
    Modus.SZENE -> Color(0xFFFF9A5C)
    Modus.MUSIK -> Color(0xFF39D0FF)
    Modus.ANDERS -> Color(0xFFFFC870)
}

/**
 * Startbereich „Schlafzimmerlampe“ (Govee H6022) im Stil der LED-Karte: zugeklappt An und Aus, der Pfeil öffnet die Untermenüs Farbe und Helligkeit,
 * Weißton, Szenen (aus dem Govee-Katalog), Musikmodus, Wecklicht, Timer und Umkreis. Zustand wird beim Öffnen von der Lampe gelesen.
 */
@Composable
fun GoveeStartKarte(griff: Modifier = Modifier) {
    val f = LocalFarben.current
    val c = LocalContext.current.applicationContext
    val s = GoveeKarteStand
    LaunchedEffect(Unit) {
        GoveeLampe.laden(c)
        if (s.szenen.isEmpty()) s.szenen = withContext(Dispatchers.IO) { runCatching { GoveeProtokoll.szenen(c) }.getOrDefault(emptyList()) }
    }
    val z = GoveeLampe.zustand
    val b = GoveeLampe.letzterBericht
    var minute by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(60_000); minute++ } }
    val frischerFehler = minute >= 0 && b?.ok == false && System.currentTimeMillis() - b.zeit < 30 * 60_000L
    val an = z?.an != false
    Karte {
        Row(griff.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Schlafzimmerlampe", color = f.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(
                when {
                    GoveeLampe.laeuft -> "Schaltet …"
                    GoveeLampe.rampeLaeuft -> "Wecklicht läuft"
                    frischerFehler -> "Nicht erreicht"
                    z?.an == null -> "Antippen zum Lesen"
                    !an -> "Aus"
                    else -> "An · ${z.hell} %" + when (z.modus) { Modus.SZENE -> " · Szene"; Modus.MUSIK -> " · Musik"; Modus.WEISS -> " · ${z.kelvin} K"; else -> "" }
                },
                color = when { GoveeLampe.laeuft || GoveeLampe.rampeLaeuft -> f.primaer; frischerFehler -> f.gefahr; else -> f.textLeise }, fontSize = 14.sp,
                modifier = Modifier.antippen { s.tun(c) { GoveeLampe.lesen(c) } },
            )
        }
        b?.takeIf { frischerFehler }?.let { Text(it.text, color = f.gefahr, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp)) }
        TischLampe(z, an, GoveeLampe.laeuft || GoveeLampe.rampeLaeuft, Modifier.padding(top = 4.dp).fillMaxWidth().height(150.dp))
        if (!GoveeLampe.erlaubt(c)) Text("Jarvis fehlt das Recht „Geräte in der Nähe“; geschaltet wird dann über den Mac.", color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))

        Row(
            Modifier.padding(top = 10.dp).fillMaxWidth().glas(f, 18.dp, erhoeht = 0.6f, toenung = leuchtfarbe(z)).padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LichtKnopf("An", Modifier.weight(1f), gross = true, aktiv = z?.an == true) { s.tun(c) { GoveeLampe.an(c) } }
            LichtKnopf("Aus", Modifier.weight(1f), gross = true, aktiv = z?.an == false) { s.tun(c) { GoveeLampe.aus(c) } }
            Box(Modifier.size(44.dp).antippen { s.offen = !s.offen }, contentAlignment = Alignment.Center) {
                Icon(if (s.offen) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, if (s.offen) "Lampen-Einstellungen zuklappen" else "Lampen-Einstellungen zeigen", tint = f.text, modifier = Modifier.size(30.dp))
            }
        }

        AnimatedVisibility(s.offen) {
            Column {
                Aufklapper("Farbe und Helligkeit", s.farbeOffen) { s.farbeOffen = !s.farbeOffen }
                AnimatedVisibility(s.farbeOffen) { FarbTeil(z) }
                Aufklapper("Weißton", s.weissOffen) { s.weissOffen = !s.weissOffen }
                AnimatedVisibility(s.weissOffen) { WeissTeil(z) }
                Aufklapper("Szenen", s.szenenOffen) { s.szenenOffen = !s.szenenOffen }
                AnimatedVisibility(s.szenenOffen) { SzenenTeil(z) }
                Aufklapper("Musikmodus", s.musikOffen) { s.musikOffen = !s.musikOffen }
                AnimatedVisibility(s.musikOffen) { MusikTeil(z) }
                Aufklapper("Wecklicht mit Genialer Wecker", s.weckOffen) { s.weckOffen = !s.weckOffen }
                AnimatedVisibility(s.weckOffen) { WeckTeil() }
                Aufklapper("Timer", s.timerOffen) { s.timerOffen = !s.timerOffen }
                AnimatedVisibility(s.timerOffen) { TimerTeil() }
                Aufklapper("Aus, wenn ich weg bin", s.umkreisOffen) { s.umkreisOffen = !s.umkreisOffen }
                AnimatedVisibility(s.umkreisOffen) { UmkreisTeil() }
            }
        }
    }
}

@Composable
private fun FarbTeil(z: GoveeLampe.Zustand?) {
    val f = LocalFarben.current
    val c = LocalContext.current.applicationContext
    val s = GoveeKarteStand
    Column(Modifier.padding(top = 6.dp)) {
        FARBEN.chunked(6).forEach { reihe ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                reihe.forEach { rgb ->
                    val aktiv = z?.modus == Modus.FARBE && z.rgb == rgb
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(farbe(rgb))
                            .border(if (aktiv) 3.dp else 1.dp, if (aktiv) f.text else f.textSchwach.copy(alpha = 0.4f), CircleShape)
                            .semantics { contentDescription = "Farbe #%06X".format(rgb) + if (aktiv) ", eingestellt" else "" }
                            .antippen { s.tun(c) { GoveeLampe.farbe(c, rgb) } },
                    )
                }
            }
        }
        Farbkreis(
            "%06X".format(if (z?.modus == Modus.FARBE) z.rgb else 0xFFA307),
            Modifier.padding(top = 4.dp).fillMaxWidth().aspectRatio(1f),
            ziehen = { hex -> GoveeLampe.live(c, listOf(GoveeProtokoll.farbe(hex.toInt(16)))) },
            los = { hex -> GoveeLampe.liveEnde(c) { GoveeLampe.farbe(c, hex.toInt(16)) } },
        )
        var hell by remember(z?.hell) { mutableFloatStateOf((z?.hell ?: 50).toFloat()) }
        Text("Helligkeit: ${hell.toInt()} %", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
        Slider(value = hell, valueRange = 1f..100f,
            onValueChange = { hell = it; GoveeLampe.live(c, listOf(GoveeProtokoll.helligkeit(it.toInt()))) },
            onValueChangeFinished = { val h = hell.toInt(); GoveeLampe.liveEnde(c) { GoveeLampe.helligkeit(c, h) } })
    }
}

@Composable
private fun WeissTeil(z: GoveeLampe.Zustand?) {
    val f = LocalFarben.current
    val c = LocalContext.current.applicationContext
    val s = GoveeKarteStand
    Column(Modifier.padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Warm" to 2700, "Gemütlich" to 3200, "Neutral" to 4500, "Tageslicht" to 6500).forEach { (name, k) ->
                LichtKnopf(name, Modifier.weight(1f), aktiv = z?.modus == Modus.WEISS && kotlin.math.abs(z.kelvin - k) < 100, toenung = farbe(GoveeProtokoll.kelvinRgb(k)).copy(alpha = 0.5f)) {
                    s.tun(c) { GoveeLampe.weiss(c, k) }
                }
            }
        }
        var k by remember(z?.kelvin) { mutableFloatStateOf((z?.kelvin ?: 3000).toFloat()) }
        Text("Weißton: ${(k.toInt() / 100) * 100} Kelvin", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
        Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))
            .background(Brush.horizontalGradient((2700..6500 step 950).map { farbe(GoveeProtokoll.kelvinRgb(it)) })))
        Slider(value = k, valueRange = GoveeProtokoll.KELVIN_MIN.toFloat()..GoveeProtokoll.KELVIN_MAX.toFloat(),
            onValueChange = { k = it; GoveeLampe.live(c, listOf(GoveeProtokoll.weiss((it.toInt() / 100) * 100))) },
            onValueChangeFinished = { val kv = (k.toInt() / 100) * 100; GoveeLampe.liveEnde(c) { GoveeLampe.weiss(c, kv) } })
    }
}

@Composable
private fun SzenenTeil(z: GoveeLampe.Zustand?) {
    val f = LocalFarben.current
    val c = LocalContext.current.applicationContext
    val s = GoveeKarteStand
    Column(Modifier.padding(top = 4.dp)) {
        if (s.szenen.isEmpty()) {
            Text("Der Szenen-Katalog wird von Govee geladen (einmalig, braucht Internet) …", color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            LichtKnopf("Erneut laden", Modifier.padding(top = 6.dp).fillMaxWidth()) {
                GoveeLampe.bereich.launch { s.szenen = runCatching { GoveeProtokoll.szenen(c, neu = true) }.getOrDefault(emptyList()) }
            }
            return@Column
        }
        val kategorien = s.szenen.map { it.kategorie }.distinct()
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            kategorien.forEach { k ->
                LichtKnopf(GoveeProtokoll.KATEGORIEN[k] ?: k, Modifier.padding(vertical = 2.dp).height(36.dp).padding(horizontal = 2.dp), aktiv = s.kategorie == k) { s.kategorie = k }
            }
        }
        s.szenen.filter { it.kategorie == s.kategorie }.chunked(2).forEach { reihe ->
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                reihe.forEach { sz ->
                    LichtKnopf(sz.name, Modifier.weight(1f), aktiv = z?.modus == Modus.SZENE && z.szene == sz.code) { s.tun(c) { GoveeLampe.szene(c, sz) } }
                }
                if (reihe.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MusikTeil(z: GoveeLampe.Zustand?) {
    val f = LocalFarben.current
    val c = LocalContext.current.applicationContext
    val s = GoveeKarteStand
    var empf by remember(z?.empfindlichkeit) { mutableFloatStateOf((z?.empfindlichkeit ?: 80).toFloat()) }
    Column(Modifier.padding(top = 2.dp)) {
        Text("Die Lampe hört mit ihrem eigenen Mikrofon auf Musik und Geräusche.", color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        GoveeProtokoll.MUSIK.chunked(4).forEach { reihe ->
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                reihe.forEach { (name, id) ->
                    LichtKnopf(name, Modifier.weight(1f), aktiv = z?.modus == Modus.MUSIK && z.musik == id) { s.tun(c) { GoveeLampe.musik(c, id, empf.toInt()) } }
                }
            }
        }
        Text("Empfindlichkeit: ${empf.toInt()}", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
        Slider(value = empf, onValueChange = { empf = it }, valueRange = 0f..100f, onValueChangeFinished = {
            if (z?.modus == Modus.MUSIK) s.tun(c) { GoveeLampe.musik(c, z.musik, empf.toInt()) }
        })
    }
}

@Composable
private fun WeckTeil() {
    val f = LocalFarben.current
    val c = LocalContext.current.applicationContext
    val e = remember { Einstellungen.get(c) }
    var stand by remember { mutableIntStateOf(0) }
    // Der 30-s-Takt frischt nur den Text auf; die Regler stehen in key(stand) und verlören sonst eine laufende Geste.
    var takt by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); takt++ } }
    Column(Modifier.padding(top = 6.dp)) {
        androidx.compose.runtime.key(stand) {
            SchalterReihe("Wecklicht", "Geht mit deinen Weckern nach dem Schlaf (Schicht, Sonnenaufgang, Schlafzeit) sanft an und wird heller bis zum Maximum", e.goveeWecklicht) { e.goveeWecklicht = it; if (!it) GoveeLampe.rampeAbbrechen(c); stand++ }
            if (e.goveeWecklicht) {
                var versatz by remember { mutableFloatStateOf(e.goveeWeckVersatz.toFloat()) }
                val v = versatz.toInt()
                Text(
                    when { v < 0 -> "Beginn: ${-v} Minuten vor dem Wecker"; v > 0 -> "Beginn: $v Minuten nach dem Wecker"; else -> "Beginn: genau mit dem Wecker" },
                    color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp),
                )
                Slider(value = versatz, onValueChange = { versatz = it.toInt().toFloat() }, valueRange = -30f..30f, steps = 59,
                    onValueChangeFinished = { e.goveeWeckVersatz = versatz.toInt(); stand++ })
                Row(Modifier.fillMaxWidth()) {
                    Text("30 vorher", color = f.textSchwach, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    Text("Weckzeit", color = f.primaer, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                    Text("30 danach", color = f.textSchwach, fontSize = 11.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                }
                var dauer by remember { mutableFloatStateOf(e.goveeWeckDauer.toFloat()) }
                Text("Bis zur vollen Helligkeit: ${dauer.toInt()} Minuten", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
                Slider(value = dauer, onValueChange = { dauer = it.toInt().toFloat() }, valueRange = 1f..60f, steps = 58, onValueChangeFinished = { e.goveeWeckDauer = dauer.toInt(); stand++ })
                SchalterReihe("Automatisch ausschalten", "Die Lampe geht nach der eingestellten Leuchtdauer ab Beginn des Wecklichts von selbst aus", e.goveeWeckAusAktiv) {
                    e.goveeWeckAusAktiv = it; GoveeAutomatik.ausPlanen(c); stand++
                }
                if (e.goveeWeckAusAktiv) {
                    var ausMin by remember { mutableFloatStateOf(e.goveeWeckAusMinuten.toFloat()) }
                    Text("Aus nach ${ausMin.toInt()} Minuten Leuchtdauer" + if (ausMin.toInt() < e.goveeWeckDauer) " (frühestens nach dem Sonnenaufgang, ${e.goveeWeckDauer} Minuten)" else "", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
                    Slider(value = ausMin, onValueChange = { ausMin = ((it / 5f).roundToInt() * 5).toFloat() }, valueRange = 5f..240f, steps = 46,
                        onValueChangeFinished = { e.goveeWeckAusMinuten = ausMin.toInt(); GoveeAutomatik.ausPlanen(c); stand++ })
                }
                val heute by produceState("Lese deinen Wecker …", stand, takt) { value = withContext(Dispatchers.IO) { runCatching { GoveeAutomatik.wecklichtText(c) }.getOrDefault("Wecker nicht lesbar.") } }
                Text(heute, color = f.primaer, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 6.dp))
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LichtKnopf("Jetzt testen (1 Minute)", Modifier.weight(1f)) { GoveeLampe.sonnenaufgang(c, 1, "Test von der Karte") }
                    if (GoveeLampe.rampeLaeuft) LichtKnopf("Abbrechen", Modifier.weight(1f)) { GoveeLampe.rampeAbbrechen(c) }
                }
            }
        }
    }
}

@Composable
private fun TimerTeil() {
    val c = LocalContext.current.applicationContext
    val e = remember { Einstellungen.get(c) }
    var stand by remember { mutableIntStateOf(0) }
    Column(Modifier.padding(top = 6.dp)) {
        androidx.compose.runtime.key(stand) {
            SchalterReihe("Täglich an", "Um ${e.goveeTimerAn} Uhr, wenn du zu Hause bist", e.goveeTimerAnAktiv) { e.goveeTimerAnAktiv = it; stand++ }
            if (e.goveeTimerAnAktiv) UhrzeitStufen("An um", e.goveeTimerAn) { e.goveeTimerAn = it; stand++ }
            SchalterReihe("Täglich aus", "Um ${e.goveeTimerAus} Uhr", e.goveeTimerAusAktiv) { e.goveeTimerAusAktiv = it; stand++ }
            if (e.goveeTimerAusAktiv) UhrzeitStufen("Aus um", e.goveeTimerAus) { e.goveeTimerAus = it; stand++ }
        }
    }
}

@Composable
private fun UhrzeitStufen(titel: String, wert: String, setze: (String) -> Unit) {
    val f = LocalFarben.current
    val minuten = runCatching { wert.split(":").let { it[0].toInt() * 60 + it[1].toInt() } }.getOrDefault(18 * 60)
    fun als(m: Int) = ((m % 1440 + 1440) % 1440).let { "%02d:%02d".format(it / 60, it % 60) }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(titel, color = f.textLeise, fontSize = 13.sp, modifier = Modifier.weight(1f))
        LichtKnopf("−1 h", Modifier.size(52.dp, 36.dp)) { setze(als(minuten - 60)) }
        LichtKnopf("−15", Modifier.size(48.dp, 36.dp)) { setze(als(minuten - 15)) }
        Text(wert, color = f.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 4.dp))
        LichtKnopf("+15", Modifier.size(48.dp, 36.dp)) { setze(als(minuten + 15)) }
        LichtKnopf("+1 h", Modifier.size(52.dp, 36.dp)) { setze(als(minuten + 60)) }
    }
}

@Composable
private fun UmkreisTeil() {
    val f = LocalFarben.current
    val c = LocalContext.current.applicationContext
    val e = remember { Einstellungen.get(c) }
    var stand by remember { mutableIntStateOf(0) }
    Column(Modifier.padding(top = 6.dp)) {
        androidx.compose.runtime.key(stand) {
            SchalterReihe("Aus, wenn ich weg bin", "Verlässt du den Umkreis, geht die Lampe nach 3 Minuten aus (über den Mac)", e.goveeNurZuhause) { e.goveeNurZuhause = it; stand++ }
            if (e.goveeNurZuhause) {
                var radius by remember { mutableFloatStateOf(e.goveeRadius.toFloat()) }
                Text("Umkreis: ${radius.toInt()} m", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                Slider(value = radius, onValueChange = { radius = ((it / 10).toInt() * 10f) }, valueRange = 100f..500f, onValueChangeFinished = { e.goveeRadius = radius.toInt(); stand++ })
                var ort by remember { mutableStateOf<String?>(null) }
                LichtKnopf("Hier ist zuhause", Modifier.fillMaxWidth()) {
                    GoveeLampe.bereich.launch { ort = runCatching { de.frank.jarvis.kaffee.Kaffeemaschine.zuhauseHierSetzen(c) }.getOrElse { it.message } }
                }
                val ohneStandort = if (!de.frank.jarvis.fahrt.Standort.immerErlaubt(c)) "Dafür braucht Jarvis den Standort „Immer zulassen“ (App-Infos von Jarvis, Berechtigungen, Standort)." else null
                (ort ?: ohneStandort)?.let { Text(it, color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
                Text("Gemeinsames Zuhause mit LED-Licht und Kaffeemaschine.", color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/**
 * Tischlampe als ruhige Motion-Graphic: Fuß, Stiel und ein Schirm, der in der eingestellten Farbe leuchtet, mit weichem Lichthof und Licht auf dem Tisch.
 * An: sanftes Atmen; Szene: langsamer Farbverlauf; Musik: Pulsieren; Aus: dunkler Schirm, die Animation ruht.
 */
@Composable
private fun TischLampe(z: GoveeLampe.Zustand?, an: Boolean, laeuft: Boolean, modifier: Modifier) {
    val f = LocalFarben.current
    val dunkel = (f.text.red + f.text.green + f.text.blue) / 3f > 0.5f
    var sek by remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(an, laeuft, z?.modus) {
        if (!an && !laeuft) return@LaunchedEffect
        val start = withFrameNanos { it }
        val basis = sek
        var zuletzt = start
        while (true) withFrameNanos { n -> if (n - zuletzt >= 40_000_000L) { zuletzt = n; sek = basis + (n - start) / 1e9 } }
    }
    val grund = leuchtfarbe(z)
    val hell = ((z?.hell ?: 60) / 100f).coerceIn(0.15f, 1f)
    Canvas(modifier) {
        val t = (sek % 3600.0).toFloat()
        val w = size.width; val h = size.height
        val mx = w / 2f
        val farbeJetzt = when {
            !an -> Color(0xFF4A4C55)
            z?.modus == Modus.SZENE -> Color.hsv(((t * 25f) % 360f + 360f) % 360f, 0.55f, 1f)
            else -> grund
        }
        val puls = when {
            !an -> 0f
            z?.modus == Modus.MUSIK -> 0.6f + 0.4f * kotlin.math.abs(sin(t * 5.3f) * sin(t * 2.1f + 1f))
            laeuft -> 0.75f + 0.25f * sin(t * 3f)
            else -> 0.9f + 0.1f * sin(t * 1.2f)
        }
        val staerke = (if (an) hell * puls else 0f).coerceIn(0f, 1f)
        val modus = if (dunkel) androidx.compose.ui.graphics.BlendMode.Plus else androidx.compose.ui.graphics.BlendMode.SrcOver
        // Tisch und Licht darauf.
        val tisch = h * 0.9f
        drawLine(f.textSchwach.copy(alpha = 0.25f), Offset(w * 0.12f, tisch), Offset(w * 0.88f, tisch), strokeWidth = 2f)
        if (staerke > 0.02f) drawOval(Brush.radialGradient(listOf(farbeJetzt.copy(alpha = 0.35f * staerke), Color.Transparent), Offset(mx, tisch), w * 0.28f),
            Offset(mx - w * 0.28f, tisch - h * 0.06f), Size(w * 0.56f, h * 0.12f), blendMode = modus)
        // Lichthof um den Schirm.
        val schirmMitte = Offset(mx, h * 0.34f)
        if (staerke > 0.02f) drawCircle(Brush.radialGradient(listOf(farbeJetzt.copy(alpha = 0.55f * staerke), farbeJetzt.copy(alpha = 0.15f * staerke), Color.Transparent), schirmMitte, h * 0.55f),
            h * 0.55f, schirmMitte, blendMode = modus)
        // Fuß und Stiel.
        val metall = Color(0xFF2B2D33)
        drawRoundRect(metall, Offset(mx - w * 0.07f, tisch - h * 0.045f), Size(w * 0.14f, h * 0.045f), CornerRadius(h * 0.02f))
        drawRect(metall, Offset(mx - 3f, h * 0.5f), Size(6f, tisch - h * 0.5f - h * 0.04f))
        // Schirm: Trapez mit weichem Verlauf.
        val oben = h * 0.12f; val unten = h * 0.52f
        val schirm = Path().apply {
            moveTo(mx - w * 0.07f, oben); lineTo(mx + w * 0.07f, oben); lineTo(mx + w * 0.13f, unten); lineTo(mx - w * 0.13f, unten); close()
        }
        val kern = if (an) Color(
            (farbeJetzt.red * 0.6f + 0.4f).coerceAtMost(1f), (farbeJetzt.green * 0.6f + 0.4f).coerceAtMost(1f), (farbeJetzt.blue * 0.6f + 0.4f).coerceAtMost(1f),
        ) else Color(0xFF5A5C66)
        drawPath(schirm, Brush.verticalGradient(listOf(kern.copy(alpha = 0.55f + 0.45f * staerke), farbeJetzt.copy(alpha = 0.6f + 0.4f * staerke)), oben, unten))
        // Untere Öffnung: heller Lichtkegel nach unten.
        if (staerke > 0.02f) {
            val kegel = Path().apply { moveTo(mx - w * 0.13f, unten); lineTo(mx + w * 0.13f, unten); lineTo(mx + w * 0.22f, tisch); lineTo(mx - w * 0.22f, tisch); close() }
            drawPath(kegel, Brush.verticalGradient(listOf(farbeJetzt.copy(alpha = 0.22f * staerke), Color.Transparent), unten, tisch), blendMode = modus)
        }
    }
}
