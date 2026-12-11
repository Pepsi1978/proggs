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
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
            if (!url.startsWith("https://")) return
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

    private val KARTE = object : A2uiBasicCatalogV1.Card {
        @Composable
        override fun A2uiComponentScope.TypedContent(childId: String, accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?, modifier: Modifier) {
            KartenRahmen(LocalFarben.current) { Kind(A2uiComponentReference(childId)) }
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
            val k = remember(werte.toString()) { A2uiLayout.lesen(JSONObject().put("components", JSONArray().put(werte)).toString()) } ?: return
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
        Eigener("Chart", "Balken- oder Liniendiagramm.", listOf(A2uiProperty.string("chartType"), A2uiProperty.string("title"), A2uiProperty.stringList("labels", required = true),
            A2uiProperty.anyList("series", required = true), A2uiProperty.string("unit"))),
        Eigener("Metric", "Eine Kennzahl groß.", listOf(A2uiProperty.string("value", required = true), A2uiProperty.string("label"), A2uiProperty.string("caption"))),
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
            description = "Nur Anzeige: Text, Bild, Reihe, Spalte, Liste, Karte, Trenner, Tabelle, Diagramm, Kennzahl, Merkmale, Hinweis, Quelle.",
        )
    }

    /** Für den Test: Der Katalog nennt genau die Bausteine, die der Prüfer erlaubt. */
    val namen: Set<String> get() = (listOf(TEXT, BILD, ZEILE, SPALTE, LISTE, KARTE, TRENNER) + EIGENE).map { it.name }.toSet()
}

/** Ein Kind über die Bibliothek: nur ein fertig gebundener Baustein wird gezeichnet, Laden und Fehler zeichnen nichts. */
@Composable
private fun A2uiComponentScope.Kind(ref: A2uiComponentReference) {
    when (val st = observeA2uiComponentState(ref)) {
        is A2uiComponentState.Success -> A2uiComponent(st.component, Modifier)
        else -> {}
    }
}

/**
 * Zeichnet ein kanonisches Layout über die A2UI-Laufzeit. [ersatz] steht da, bis die Fläche bereit ist, und bleibt bei einem
 * Fehler der Bibliothek stehen; eine Nachricht, die sich nicht lesen lässt, zeigt ebenfalls nur [ersatz].
 */
@Composable
fun A2uiBibliothekFlaeche(layout: String, ersatz: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val verarbeiter = remember(layout) {
        runCatching {
            val parser = A2uiMessageParser()
            val nachrichten = JSONArray(layout).let { a -> (0 until a.length()).map { parser.parse(a.getJSONObject(it).toString()) } }
            A2uiMessageProcessor(listOf(A2uiJarvisKatalog.katalog)).also { p -> nachrichten.forEach(p::processMessage) }
        }.onFailure { de.frank.jarvis.observability.Logbuch.fehler("A2UI: Nachricht", it) }.getOrNull()
    }
    if (verarbeiter == null) { ersatz(); return }
    // Die Laufzeit arbeitet ihre Nachrichten in dieser Koroutine ab; verlässt die Antwort den Bildschirm, räumt sie ihre Fläche auf.
    LaunchedEffect(verarbeiter) { runCatching { verarbeiter.collectMessages() } }
    val flaechen by verarbeiter.activeSurfaces.collectAsState()
    val flaeche = flaechen.firstOrNull { it.id == A2uiLayout.FLAECHE }
    if (flaeche == null) { ersatz(); return }
    // Absturzschutz: Marke vor dem ersten Zeichnen, weg nach dem ersten fertigen Bild. Steht sie beim nächsten Start noch da,
    // hat genau dieses Layout die App beendet; es läuft dann nur noch über den eigenen Weg.
    remember(layout) { A2uiSchutz.beginnt(context, layout) }
    LaunchedEffect(layout) { withFrameNanos { }; A2uiSchutz.gezeichnet(context, layout) }
    CompositionLocalProvider(LocalA2uiReadinessEvaluator provides A2uiJarvisKatalog.katalog.asReadinessEvaluator()) {
        when (val st = observeA2uiComponentState(flaeche)) {
            is A2uiComponentState.Success -> A2uiComponent(st.component, Modifier)
            is A2uiComponentState.Error -> { de.frank.jarvis.observability.Logbuch.aktion("A2UI: Fehler der Fläche", st.exception.message.orEmpty()); ersatz() }
            A2uiComponentState.Loading -> ersatz()
        }
    }
}

/**
 * Absturzschutz für die Alpha-Bibliothek. Fehler beim Zeichnen lassen sich in Compose nicht abfangen; deshalb merkt sich Jarvis,
 * welches Layout gerade zum ersten Mal gezeichnet wird. Stürzt die App dabei ab, zeigt dieses Layout danach den eigenen Weg;
 * nach drei solchen Abstürzen nutzt Jarvis die Bibliothek gar nicht mehr (bis zum nächsten Update).
 */
object A2uiSchutz {
    private const val PREFS = "jarvis_a2ui"
    private val gut = java.util.Collections.synchronizedSet(HashSet<Int>())
    @Volatile private var gesperrt: Set<Int>? = null
    @Volatile private var ganzAus = false

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun schluessel(layout: String) = layout.hashCode()

    /** Beim Start: eine stehengebliebene Marke heißt Absturz beim Zeichnen genau dieses Layouts. */
    fun beimStart(c: Context) {
        val p = prefs(c)
        val version = de.frank.jarvis.BuildConfig.VERSION_CODE
        if (p.getInt("version", 0) != version) p.edit().clear().putInt("version", version).apply()
        val offen = p.getInt("zeichnet", 0)
        val liste = p.getStringSet("gesperrt", emptySet()).orEmpty().toMutableSet()
        if (offen != 0) {
            liste += offen.toString()
            p.edit().remove("zeichnet").putStringSet("gesperrt", liste).commit()
            de.frank.jarvis.observability.Logbuch.aktion("A2UI: Layout nach Absturz gesperrt", "$offen")
        }
        gesperrt = liste.mapNotNull { it.toIntOrNull() }.toSet()
        ganzAus = liste.size >= 3
    }

    fun bibliothekErlaubt(layout: String): Boolean {
        if (ganzAus) return false
        return schluessel(layout) !in (gesperrt ?: emptySet())
    }

    fun beginnt(c: Context, layout: String) {
        val k = schluessel(layout)
        if (k in gut) return
        if (gesperrt == null) beimStart(c)
        prefs(c).edit().putInt("zeichnet", k).commit()
    }

    fun gezeichnet(c: Context, layout: String) {
        val k = schluessel(layout)
        if (!gut.add(k)) return
        val p = prefs(c)
        if (p.getInt("zeichnet", 0) == k) p.edit().remove("zeichnet").apply()
    }
}
