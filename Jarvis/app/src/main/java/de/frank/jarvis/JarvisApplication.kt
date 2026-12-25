package de.frank.jarvis

import android.app.Application
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import de.frank.jarvis.data.Protokoll
import de.frank.jarvis.dienst.JarvisDienst

/**
 * Hält auch das [de.frank.jarvis.ui.AppViewModel] für den ganzen Prozess: „Hey Jarvis“ aus einer anderen App führt das
 * Gespräch ohne sichtbare Activity (Sprachblase), und öffnet Frank Jarvis danach, sieht er genau dieses Gespräch.
 */
class JarvisApplication : Application(), ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()

    override fun onCreate() {
        super.onCreate()
        // Das Logbuch schreibt ab dem ersten Augenblick mit, auch Abstürze der Oberfläche ohne laufenden Dienst.
        de.frank.jarvis.observability.Logbuch.starte(this)
        // Cloud-Sicherung: eine bereitgelegte Wiederherstellung vor jedem anderen Zugriff auf Daten und Einstellungen einspielen
        // (nach dem Logbuch, damit Erfolg und Fehler dort stehen; das Logbuch selbst gehört nicht zur Sicherung).
        de.frank.jarvis.sicherung.CloudSicherung.einspielenBeimStart(this)
        // Dynamisches Antwortdesign: Ist die A2UI-Bibliothek beim letzten Mal mitten im Zeichnen abgestürzt, dieses Layout künftig ohne sie.
        runCatching { de.frank.jarvis.darstellung.A2uiSchutz.beimStart(this) }
        // Biomarker-Bereich: nur einrichten, gebaut wird alles erst beim ersten Zugriff.
        de.frank.jarvis.bio.BioModul.einrichten(this)
        // Einstellungs-Umzug vom anderen Gerät (Handy → Tablet): vor allem anderen, damit Dienst und Tunnel gleich mit den neuen Werten starten.
        de.frank.jarvis.data.Umzug.uebernimm(this)
        JarvisDienst.kanalAnlegen(this)
        de.frank.jarvis.weckwort.WeckwortDienst.kanaeleAnlegen(this)
        Protokoll.lade(this)
        de.frank.jarvis.observability.FehlerMelder.schalterNachziehen(this)
        // Laufende Timer nach einem Neustart wieder scharf stellen.
        de.frank.jarvis.timer.Timer.starte(this)
        de.frank.jarvis.timer.Stoppuhr.starte(this)
        de.frank.jarvis.ablage.ErinnerungPlaner.starte(this)
        // Anker PowerConf zu Hause verbunden halten (Bluetooth an, Heimkommen, Trennung); läuft auch bei gesperrtem Handy.
        runCatching { de.frank.jarvis.audio.AnkerVerbindung.starten(this) }.onFailure { de.frank.jarvis.observability.Logbuch.fehler("Anker-Verbindung starten", it) }
        // Listen-Widget nach jedem Update neu zeichnen: Sonst zeigt der Launcher nur das leere Grundlayout ohne Listenwahl und Tipps.
        Thread({ de.frank.jarvis.listen.ListenWidget.aktualisieren(this) }, "listen-widget-start").start()
        // Überholte, unverändert gebliebene Symbiose-Vorgaben einmal ersetzen (Regel 6: Websuche statt Agent); Dateizugriff nicht auf dem Hauptfaden.
        Thread {
            runCatching { de.frank.jarvis.faehigkeit.Symbiose.aktualisiereVorgaben(this) }
                .onSuccess { neu -> if (neu.isNotEmpty()) de.frank.jarvis.observability.Logbuch.gedaechtnis("Symbiose-Vorgabe ersetzt", neu.joinToString { "S${it.id}" }) }
                .onFailure { de.frank.jarvis.observability.Logbuch.fehler("Symbiose-Vorgabe ersetzen", it) }
        }.start()
        // Dienst bei jedem Prozessstart sicherstellen: Samsung überspringt MY_PACKAGE_REPLACED, wenn Jarvis
        // beim Update vorn war. Dann fehlten Tunnel und Update-Signale bis zum nächsten Öffnen.
        JarvisDienst.abgleichen(this)
        // Gespräche, die vor einem Neustart nicht mehr ans Langzeitgedächtnis gingen.
        runCatching { de.frank.jarvis.gedaechtnis.CortexLernen.nachholen(this) }
        // Bestand des Langzeitgedächtnisses bereithalten, damit Tools → Langzeitgedächtnis → Einträge sofort da ist.
        de.frank.jarvis.gedaechtnis.LangzeitSpeicher.starten(this)
        // Tablet: Kommt Jarvis nach vorn (keine Activity sichtbar → eine sichtbar), sofort nach einem neuen Biomarker-Stand vom
        // Handy schauen, unabhängig davon, welcher Bildschirm oder welche Startkarte gerade gezeigt wird.
        if (de.frank.jarvis.data.Geraet.istTablet) registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var sichtbar = 0
            override fun onActivityStarted(activity: android.app.Activity) {
                if (sichtbar++ == 0) de.frank.jarvis.bio.BioSpiegel.jetztNachschauen(this@JarvisApplication)
            }
            override fun onActivityStopped(activity: android.app.Activity) { if (sichtbar > 0) sichtbar-- }
            override fun onActivityCreated(activity: android.app.Activity, zustand: android.os.Bundle?) {}
            override fun onActivityResumed(activity: android.app.Activity) {}
            override fun onActivityPaused(activity: android.app.Activity) {}
            override fun onActivitySaveInstanceState(activity: android.app.Activity, zustand: android.os.Bundle) {}
            override fun onActivityDestroyed(activity: android.app.Activity) {}
        })
    }
}
