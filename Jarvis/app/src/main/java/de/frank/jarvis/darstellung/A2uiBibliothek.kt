package de.frank.jarvis.darstellung

import android.content.Context
import androidx.a2ui.compose.runtime.A2uiComponentProperties
import androidx.a2ui.compose.runtime.A2uiComponentReference
import androidx.a2ui.compose.runtime.A2uiComponentScope
import androidx.a2ui.compose.runtime.A2uiComponentState
import androidx.a2ui.compose.runtime.A2uiMessageParser
import androidx.a2ui.compose.runtime.A2uiMessageProcessor
import androidx.a2ui.compose.runtime.A2uiProperty
import androidx.a2ui.compose.runtime.LocalA2uiReadinessEvaluator
import androidx.a2ui.compose.runtime.observeA2uiComponentState
import androidx.a2ui.compose.ui.A2uiCatalog
import androidx.a2ui.compose.ui.A2uiComponent
import androidx.a2ui.compose.ui.asReadinessEvaluator
import androidx.a2ui.compose.ui.catalog.A2uiBasicCatalogV1
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import de.frank.jarvis.ui.theme.LocalFarben
import org.json.JSONArray
import org.json.JSONObject

/**
 * Anbindung an die offizielle A2UI-Laufzeit für Compose (androidx.a2ui.compose, 1.0.0-alpha03): Nachrichten verarbeiten, Fläche
 * und Bausteinregister führen, Eigenschaften binden. Google liefert dazu den Vertrag des Grundkatalogs, aber keine fertigen
 * Bildschirmelemente; die Elemente hier sind Jarvis' eigene (wie im Rückfallweg, damit beide Wege gleich aussehen).
 *
 * Der Katalog enthält nur Anzeige-Bausteine und keine Funktionen: keine Knöpfe, Eingaben, Modale, Videos, kein openUrl,
 * keine Aktionen. Die Bibliothek bekommt nie das Modell-JSON, sondern nur die geprüfte, kanonische Form ([A2uiLayout.kanonisch]).
 */
object A2uiJarvisKatalog {
    private val TEXT = object : A2uiBasicCatalogV1.Text {
        @Composable
        override fun A2uiComponentScope.TypedContent(text: String, variant: A2uiBasicCatalogV1.Text.Variant, accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?, modifier: Modifier) {
            val art = A2uiLayout.TextArt.entries.firstOrNull { it.name.equals(variant.value, ignoreCase = true) } ?: A2uiLayout.TextArt.BODY
            Blatt(A2uiLayout.Text(text, art), LocalFarben.current)
        }
    }

    private val BILD = object : A2uiBasicCatalogV1.Image {
        @Composable
        override fun A2uiComponentScope.TypedContent(url: String, description: String?, fit: A2uiBasicCatalogV1.Image.Fit, variant: A2uiBasicCatalogV1.Image.Variant,
                                                     accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?, modifier: Modifier) {
            // Die Adresse ist schon geprüft (https, öffentlicher Host, aus einem Werkzeug-Ergebnis); trotzdem nur https zeichnen.
            if (!url.startsWith("https://", ignoreCase = true)) return
            val art = when (variant) {
                A2uiBasicCatalogV1.Image.Variant.Icon -> A2uiLayout.BildArt.ICON
                A2uiBasicCatalogV1.Image.Variant.Avatar -> A2uiLayout.BildArt.AVATAR
                A2uiBasicCatalogV1.Image.Variant.SmallFeature -> A2uiLayout.BildArt.KLEIN
                A2uiBasicCatalogV1.Image.Variant.LargeFeature -> A2uiLayout.BildArt.GROSS
                A2uiBasicCatalogV1.Image.Variant.Header -> A2uiLayout.BildArt.KOPF
                else -> A2uiLayout.BildArt.MITTEL
            }
            Blatt(A2uiLayout.Bild(url, description.orEmpty(), art), LocalFarben.current)
        }
    }

    private val SPALTE = object : A2uiBasicCatalogV1.Column {
        @Composable
        override fun A2uiComponentScope.TypedContent(children: List<A2uiComponentReference>, justify: A2uiBasicCatalogV1.Column.Justify, align: A2uiBasicCatalogV1.Column.Align,
                                                     accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?, modifier: Modifier) {
            Untereinander(children.size) { Kind(children[it]) }
        }
    }

    private val ZEILE = object : A2uiBasicCatalogV1.Row {
        @Composable
        override fun A2uiComponentScope.TypedContent(children: List<A2uiComponentReference>, justify: A2uiBasicCatalogV1.Row.Justify, align: A2uiBasicCatalogV1.Row.Align,
                                                     accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?, modifier: Modifier) {
            Nebeneinander(children.size) { Kind(children[it]) }
        }
    }

    private val LISTE = object : A2uiBasicCatalogV1.List {
        @Composable
        override fun A2uiComponentScope.TypedContent(children: List<A2uiComponentReference>, direction: A2uiBasicCatalogV1.List.Direction, align: A2uiBasicCatalogV1.List.Align,
                                                     accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?, modifier: Modifier) {
            if (direction == A2uiBasicCatalogV1.List.Direction.Horizontal) Nebeneinander(children.size) { Kind(children[it]) }
            else Untereinander(children.size) { Kind(children[it]) }
        }
    }

    /**
     * Card als eigener Baustein: Der Grundkatalog kennt keinen Ton; Jarvis' Karte trägt optional einen farbigen Hintergrund
     * (Bedeutungsfarbe aus [A2uiLayout.Ton]). Das Kind läuft wie beim Grundkatalog über die Laufzeit.
     */
    private object KARTE : A2uiComponent {
        private val KIND = A2uiProperty.componentId("child", true, "Kind der Karte (id).")
        private val TON = A2uiProperty.string("tone", false, "accent, positive, warning, negative, info oder neutral.")
        override val name = "Card"
        override val description = "Karte, optional farbig hinterlegt."
        override val properties: List<A2uiProperty<*>> = listOf(KIND, TON)

        @Composable
        override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            val kind = properties[KIND] ?: return
            val ton = properties[TON]?.let(A2uiLayout::kartenTon)
            KartenRahmen(LocalFarben.current, ton) { Kind(A2uiComponentReference(kind)) }
        }
    }

    private val TRENNER = object : A2uiBasicCatalogV1.Divider {
        @Composable
        override fun A2uiComponentScope.TypedContent(axis: A2uiBasicCatalogV1.Divider.Axis, accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?, modifier: Modifier) {
            Blatt(A2uiLayout.Trenner, LocalFarben.current)
        }
    }

    /**
     * Jarvis-eigene Anzeige-Bausteine (Tabelle, Diagramm, Kennzahl, Merkmale, Hinweis, Quelle). Ihre Werte laufen noch einmal
     * durch denselben Prüfer wie das ganze Layout; was dort nicht besteht, wird nicht gezeichnet.
     */
    private class Eigener(override val name: String, override val description: String, override val properties: List<A2uiProperty<*>>) : A2uiComponent {
        @Composable
        override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            val werte = remember(properties) {
                JSONObject().put("id", "root").put("component", name).apply {
                    this@Eigener.properties.forEach { p -> wert(properties, p)?.let { put(p.key, json(it)) } }
                }
            }
            val k = remember(werte.toString()) { A2uiLayout.lesen(JSONObject().put("components", JSONArray().put(werte)).toString()) }
            if (k == null) { val melde = LocalA2uiFehler.current; LaunchedEffect(Unit) { melde("Baustein $name ungültig") }; return }
            Blatt(k, LocalFarben.current)
        }

        @Suppress("UNCHECKED_CAST")
        private fun wert(props: A2uiComponentProperties, p: A2uiProperty<*>): Any? =
            (p as? androidx.a2ui.compose.runtime.StaticA2uiProperty<Any>)?.let { props[it] }

        private fun json(v: Any?): Any? = when (v) {
            is Map<*, *> -> JSONObject().apply { v.forEach { (k, w) -> put(k.toString(), json(w)) } }
            is List<*> -> JSONArray().apply { v.forEach { put(json(it)) } }
            else -> v
        }
    }

    private val EIGENE = listOf(
        Eigener("Table", "Tabelle mit Kopfzeile.", listOf(A2uiProperty.stringList("columns", required = true), A2uiProperty.anyList("rows", required = true))),
        Eigener("Chart", "Balken-, Linien-, Kreis- oder Ringdiagramm.", listOf(A2uiProperty.string("chartType"), A2uiProperty.string("title"), A2uiProperty.stringList("labels", required = true),
            A2uiProperty.anyList("series", required = true), A2uiProperty.string("unit"))),
        Eigener("Metric", "Eine Kennzahl groß.", listOf(A2uiProperty.string("value", required = true), A2uiProperty.string("label"), A2uiProperty.string("caption"),
            A2uiProperty.string("trend"), A2uiProperty.string("tone"))),
        Eigener("Progress", "Fortschritt als Balken oder Ring.", listOf(A2uiProperty.string("label"), A2uiProperty.number("value", required = true), A2uiProperty.number("max"),
            A2uiProperty.string("caption"), A2uiProperty.string("tone"), A2uiProperty.string("variant"))),
        Eigener("Badge", "Kleine farbige Marke.", listOf(A2uiProperty.string("text", required = true), A2uiProperty.string("tone"))),
        Eigener("KeyValue", "Merkmale als Bezeichnung und Wert.", listOf(A2uiProperty.anyList("items", required = true))),
        Eigener("Callout", "Hervorgehobener Hinweis.", listOf(A2uiProperty.string("text", required = true), A2uiProperty.string("tone"))),
        Eigener("Source", "Quelle; ein Tipp öffnet sie im Browser.", listOf(A2uiProperty.string("title"), A2uiProperty.string("url", required = true))),
    )

    val katalog: A2uiCatalog by lazy {
        A2uiCatalog(
            catalogId = A2uiLayout.KATALOG,
            components = listOf(TEXT, BILD, ZEILE, SPALTE, LISTE, KARTE, TRENNER) + EIGENE,
            functions = emptyList(),
            title = "Jarvis Antwort",
            description = "Nur Anzeige: Text, Bild, Reihe, Spalte, Liste, Karte (farbig), Trenner, Tabelle, Diagramm (Balken, Linie, Kreis, Ring), Kennzahl, Fortschritt, Plakette, Merkmale, Hinweis, Quelle.",
        )
    }

    /** Für den Test: Der Katalog nennt genau die Bausteine, die der Prüfer erlaubt. */
    val namen: Set<String> get() = (listOf(TEXT, BILD, ZEILE, SPALTE, LISTE, KARTE, TRENNER) + EIGENE).map { it.name }.toSet()

    /** Für den Test: die Eigenschaften, die der Katalog für einen Baustein kennt (kanonisch darf nur diese schreiben). */
    internal fun eigenschaften(name: String): Set<String> =
        (listOf(TEXT, BILD, ZEILE, SPALTE, LISTE, KARTE, TRENNER) + EIGENE).first { it.name == name }.properties.map { it.key }.toSet()
}

/** Meldet einen Fehler eines Bausteins an die Fläche; die zeigt dann den eigenen Weg statt eines Layouts mit Lücken. */
private val LocalA2uiFehler = androidx.compose.runtime.staticCompositionLocalOf<(String) -> Unit> { {} }

/** Ein Kind über die Bibliothek: nur ein fertig gebundener Baustein wird gezeichnet; ein Fehler schaltet die ganze Fläche um. */
@Composable
private fun A2uiComponentScope.Kind(ref: A2uiComponentReference) {
    when (val st = observeA2uiComponentState(ref)) {
        is A2uiComponentState.Success -> A2uiComponent(st.component, Modifier)
        is A2uiComponentState.Error -> { val melde = LocalA2uiFehler.current; LaunchedEffect(st) { melde("Baustein ${ref.id}: ${st.exception.message.orEmpty()}") } }
        A2uiComponentState.Loading -> {}
    }
}

/**
 * Zeichnet ein kanonisches Layout über die A2UI-Laufzeit. [ersatz] (dieselben Bausteine auf dem eigenen Weg) steht da, solange
 * die Nachrichten abseits des Hauptfadens gelesen werden und die Fläche lädt, und dauerhaft nach einem Fehler der Bibliothek.
 */
@Composable
fun A2uiBibliothekFlaeche(layout: String, ersatz: @Composable () -> Unit) {
    val verarbeiter by androidx.compose.runtime.produceState<androidx.a2ui.model.processor.A2uiMessageProcessor?>(null, layout) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching {
                val parser = A2uiMessageParser()
                val nachrichten = JSONArray(layout).let { a -> (0 until a.length()).map { parser.parse(a.getJSONObject(it).toString()) } }
                A2uiMessageProcessor(listOf(A2uiJarvisKatalog.katalog)).also { p -> nachrichten.forEach(p::processMessage) }
            }.onFailure { de.frank.jarvis.observability.Logbuch.fehler("A2UI: Nachricht", it) }.getOrNull()
        }
    }
    var fehler by androidx.compose.runtime.saveable.rememberSaveable(layout) { androidx.compose.runtime.mutableStateOf(false) }
    val v = verarbeiter
    if (v == null || fehler) { ersatz(); return }
    // Die Laufzeit arbeitet ihre Nachrichten in dieser Koroutine ab; verlässt die Antwort den Bildschirm, räumt sie ihre Fläche auf.
    LaunchedEffect(v) {
        try { v.collectMessages() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            de.frank.jarvis.observability.Logbuch.fehler("A2UI: Verarbeitung", e); fehler = true
        }
    }
    val flaechen by v.activeSurfaces.collectAsState()
    val flaeche = flaechen.firstOrNull { it.id == A2uiLayout.FLAECHE }
    if (flaeche == null) { ersatz(); return }
    val schluessel = remember(layout) { A2uiSchutz.schluessel(layout) }
    val bereit = remember { A2uiJarvisKatalog.katalog.asReadinessEvaluator() }
    val melde: (String) -> Unit = remember(layout) { { grund -> if (!fehler) { de.frank.jarvis.observability.Logbuch.aktion("A2UI: Bibliothek gescheitert, eigener Zeichenweg", grund); fehler = true } } }
    CompositionLocalProvider(LocalA2uiReadinessEvaluator provides bereit, LocalA2uiFehler provides melde) {
        when (val st = observeA2uiComponentState(flaeche)) {
            is A2uiComponentState.Success -> {
                LaunchedEffect(schluessel) { A2uiSchutz.einmalMelden(schluessel, "A2UI: über die offizielle Laufzeit gezeichnet", "Layout $schluessel".take(40)) }
                A2uiComponent(st.component, Modifier)
            }
            is A2uiComponentState.Error -> { LaunchedEffect(st) { melde("Fläche: ${st.exception.message.orEmpty()}") }; ersatz() }
            A2uiComponentState.Loading -> ersatz()
        }
    }
}

/**
 * Absturzschutz für die Alpha-Bibliothek. Fehler beim Zeichnen lassen sich in Compose nicht abfangen. Deshalb hängt sich Jarvis
 * vor den Absturz-Behandler: Stammt ein Absturz aus androidx.a2ui, werden alle Layouts gesperrt, die gerade über die Bibliothek
 * gezeichnet werden (gilt für jedes Zeichnen, auch nach Aufklappen oder Drehen). Gesperrte zeigen danach den eigenen Weg;
 * nach drei Abstürzen nutzt Jarvis die Bibliothek bis zum nächsten Update gar nicht mehr.
 */
object A2uiSchutz {
    private const val PREFS = "jarvis_a2ui"
    private val aktive = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    @Volatile private var gesperrt: Set<String> = emptySet()
    /** Nach drei Abstürzen: dynamisches Design bis zum nächsten Update aus (Antworten klassisch, kein Gestalter-Aufruf). */
    @Volatile var ganzAus = false
        private set
    @Volatile private var eingerichtet = false

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Stabiler Schlüssel je Layout (SHA-256, nicht hashCode: keine Kollisionen, kein Sonderwert). */
    fun schluessel(layout: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(layout.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)

    /** Schlüssel-Vorsatz einer entstehenden Oberfläche (Zwischenstände des Gestalters). */
    const val ENTWURF = "entwurf:"

    fun aktiv(k: String) { aktive += k }
    fun inaktiv(k: String) { aktive -= k }

    fun beimStart(c: Context) {
        val app = c.applicationContext
        val p = prefs(app)
        val version = de.frank.jarvis.BuildConfig.VERSION_CODE
        if (p.getInt("version", 0) != version) p.edit().clear().putInt("version", version).apply()
        val liste = p.getStringSet("gesperrt", emptySet()).orEmpty()
        gesperrt = liste.toSet()
        ganzAus = p.getInt("abstuerze", 0) >= 3
        // Den Absturz beim nächsten Start nachvollziehbar machen: welcher Grund, wie viele Layouts, ob das Design jetzt ganz klassisch bleibt.
        p.getString("grund", null)?.let { g ->
            runCatching { de.frank.jarvis.observability.Logbuch.aktion("A2UI: Absturz beim Zeichnen, betroffene Antworten jetzt klassisch",
                "$g · ${liste.size} Layout(s) gesperrt" + if (ganzAus) " · dynamisches Design bis zum nächsten Update aus" else "") }
            p.edit().remove("grund").apply()
        }
        if (eingerichtet) return
        eingerichtet = true
        val vorher = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val ausA2ui = generateSequence(e) { it.cause }.take(8).any { x -> x.stackTrace.any { it.className.startsWith("androidx.a2ui") || it.className.startsWith("de.frank.jarvis.darstellung") } }
                val betroffen = synchronized(aktive) { aktive.toSet() }
                if (ausA2ui && betroffen.isNotEmpty()) {
                    val pp = prefs(app)
                    // Zeichnete gerade eine entstehende Oberfläche, war sie es (sie ist neu, die anderen liefen schon): keine fremden
                    // Layouts sperren, nur mitzählen; Entwürfe selbst werden nie gespeichert.
                    val sperren = if (betroffen.any { it.startsWith(ENTWURF) }) emptySet() else betroffen
                    pp.edit().putStringSet("gesperrt", pp.getStringSet("gesperrt", emptySet()).orEmpty() + sperren)
                        .putInt("abstuerze", pp.getInt("abstuerze", 0) + 1)
                        .putString("grund", (e.javaClass.simpleName + ": " + e.message.orEmpty()).take(300)).commit()
                }
            }
            vorher?.uncaughtException(t, e)
        }
    }

    /** Ist dieses Layout nach einem Absturz gesperrt (oder nach drei Abstürzen alles)? Dann zeigt die Antwort das klassische Design. */
    fun gesperrt(layout: String): Boolean = ganzAus || schluessel(layout) in gesperrt

    private val gemeldet = java.util.Collections.synchronizedSet(HashSet<String>())

    /** Ein Logbuch-Eintrag je Layout und Prozess (Scrollen durch den Chat meldet nicht jedes Mal neu). */
    fun einmalMelden(schluessel: String, titel: String, text: String) { if (gemeldet.add(titel + schluessel)) de.frank.jarvis.observability.Logbuch.aktion(titel, text) }
}
