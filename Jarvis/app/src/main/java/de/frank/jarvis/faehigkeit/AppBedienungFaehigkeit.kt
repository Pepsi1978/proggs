package de.frank.jarvis.faehigkeit

import android.content.Context
import android.content.Intent
import de.frank.jarvis.MainActivity
import de.frank.jarvis.atem.AtemProfil
import de.frank.jarvis.atem.AtemProfile
import de.frank.jarvis.atem.AtemSitzung
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.ui.AppViewModel
import de.frank.jarvis.ui.Reiter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.Locale

/**
 * Bedienung der Jarvis-App selbst per Sprache (Franks Auftrag vom 19.12.2026: alles, was er in der App per Finger kann, auch per Sprache
 * über Jarvis, Claude oder ChatGPT). Hier stehen die Bedienschritte, die keine eigene App-Fähigkeit haben: Ansichten öffnen, Gespräche
 * und Projekte, Atemübungen, Reihenfolgen, Pflege von Gedächtnis und Funktionsübersicht, Abmeldungen, Mac-Zentrale und kleine
 * Gerätehandgriffe. Löschen läuft wie überall durch den [LoeschSchutz]. Die Fingerbedienung ruft dieselben Funktionen direkt auf.
 */
class AppBedienungFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "app_bedienung"
    override val name = "Jarvis-App bedienen"
    override val beschreibung = "Bedient die Jarvis-App selbst: Ansichten öffnen, Gespräche und Projekte verwalten, Atemübungen, Reihenfolgen, Pflege und Wartung, Mac-Zentrale."
    override val hinweise =
        "Alles, was Frank in der Jarvis-App per Finger tun kann, geht auch per Sprache. Erst die passenden App-Werkzeuge (Aufgaben, Listen, Ablage, Einstellungen …); " +
            "was sie nicht abdecken, machen jarvis_ansicht (Bildschirm öffnen: „zeig mir die Ablage“, „geh in die Einstellungen zu Stimme“), jarvis_gespraeche (Gespräche und Projekte " +
            "umbenennen, markieren, öffnen, löschen), atemuebung (starten, Pause, beenden, Profile), jarvis_reihenfolge (Karten, Listen, Prompts, Profile umsortieren), " +
            "jarvis_wartung (Tagesauswertung jetzt, Lernlauf, Funktionsübersicht, Logbuch, Abmelden, Stimmprofil, Offline-Modell, Sicherung, Probe), fernwartungsfrage " +
            "(Ja oder Nein, wenn auf einem Rechner ein Fenster auf Frank wartet) und geraete_aktion " +
            "(Wecklicht testen, Timer schlummern, Raumklima jetzt messen, Mac-Updates, CLI aufräumen). Frank spricht frei: ordne seinen Wunsch selbst zu, ohne feste Befehle zu verlangen."

    override fun stoerung(): String? = null

    /** Mac, Abmeldungen und Gespräche bedient nur das Gespräch mit Frank, nie ein Hintergrund-Agent (der etwa fremde Texte liest). */
    override val nurImGespraech: Boolean get() = true

    private val app get() = context.applicationContext

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "jarvis_ansicht",
            titel = "Ansicht in Jarvis öffnen",
            beschreibung = "Jarvis: öffnet einen Bildschirm der Jarvis-App auf dem Handy und holt die App nach vorn. ziel: start (Gesprächsbildschirm), ablage, tools, aktivitaet (das Logbuch, Knopf „Logbuch“ in den Einstellungen), " +
                "einstellungen, atem, mentalitaet, listen, veraenderungen, entscheidungen, langzeitgedaechtnis (Fragen, Verlauf und Anzahl der Einträge von Cortex), langzeitgedaechtnis_eintraege (alle Einträge zum Ansehen und Bearbeiten, optional kategorie), gedaechtnis (Live-Gedächtnis), funktionen (Funktionsübersicht). " +
                "Bei einstellungen optional bereich: ui, jarvis, tools, meldungen, stimme, alltag, biomarker, konten, guthaben, kontingente, archiv, system, faehigkeiten. " +
                "Bei listen optional liste (Name). Beispiele: „Zeig mir die Ablage“ → ziel ablage. „Öffne das Logbuch“ → ziel aktivitaet. „Geh in die Einstellungen zu den Benachrichtigungen“ → ziel einstellungen, bereich meldungen.",
            schema = schema(
                "ziel" to text("Welcher Bildschirm.", ZIELE),
                "bereich" to text("Nur bei einstellungen: welcher Bereich.", EINSTELLUNGS_BEREICHE.keys.toList()),
                "liste" to text("Nur bei listen: Name der Liste, die gleich offen sein soll."),
                "kategorie" to text("Nur bei langzeitgedaechtnis_eintraege: nur diese Kategorie zeigen, z. B. Katzen."),
                pflicht = listOf("ziel"),
            ),
            nurLesen = false,
            taetigkeit = "öffnet eine Ansicht in Jarvis",
        ) { a -> ansicht(a) },
        Werkzeug(
            name = "langzeitgedaechtnis_ansicht",
            titel = "Gedächtnis-Spektrum bedienen",
            beschreibung = "Jarvis: bedient auf dem Handy die Ansicht Tools → Langzeitgedächtnis → Einträge (Gedächtnis-Spektrum) und öffnet sie dabei. Nur das Genannte ändert sich, mehreres auf einmal geht. " +
                "Beispiele: „Zeig mir alles unter 3D-Druck“ → kategorie. „Sortier das Gedächtnis nach Menge“ → sortierung. „Such im Gedächtnis nach Schweden“ → suche. „Öffne den Eintrag über Manus Katzen“ → eintrag. " +
                "„Zeig wieder alle Einträge“ → zuruecksetzen. „Mach die Kategorien größer“ → zoom 135. „Zeig mir die offenen Fragen“ → reiter fragen. Inhalte vorlesen, ändern oder löschen: die übrigen langzeitgedaechtnis_-Werkzeuge.",
            schema = schema(
                "sortierung" to text("Reihenfolge.", listOf("aktualitaet", "menge", "alphabet")),
                "kategorie" to text("Nur diese Kategorie zeigen, z. B. Katzen oder KI/Arbeitsweise."),
                "suche" to text("Nur Einträge mit diesen Wörtern zeigen."),
                "eintrag" to text("Diesen Eintrag öffnen: sein Titel oder ein eindeutiger Teil davon."),
                "reiter" to text("Welcher Reiter; Weglassen = Einträge.", listOf("eintraege", "fragen", "zuletzt_geaendert")),
                "zoom" to zahl("Größe der Kategorienliste in Prozent, 100 bis 135."),
                "zuruecksetzen" to schalter("true = Auswahl und Suche aufheben und wieder alle Einträge nach Aktualität zeigen."),
            ),
            nurLesen = false,
            taetigkeit = "bedient das Gedächtnis-Spektrum",
        ) { a -> gedaechtnisAnsicht(a) },
        Werkzeug(
            name = "jarvis_gespraeche",
            titel = "Gespräche und Projekte verwalten",
            beschreibung = "Jarvis: die Gespräche (Sessions) und Projekte der Seitenleiste. aktion liste (die letzten Gespräche mit id, Titel, Stern, Projekt), oeffnen, neu " +
                "(neues Gespräch, optional im projekt), umbenennen (titel), favorit (an true/false: Stern), loeschen, projekt_anlegen (name), projekte (Liste). " +
                "Ein Gespräch über id oder suche (Teil des Titels); „dieses Gespräch“ = aktuell true. Beispiele: „Benenne dieses Gespräch in Urlaubsplanung um“ → umbenennen, aktuell true, titel Urlaubsplanung. " +
                "„Markier das Whoop-Gespräch als Favorit“ → favorit, suche Whoop, an true.",
            schema = schema(
                "aktion" to text("Was geschehen soll.", listOf("liste", "oeffnen", "neu", "umbenennen", "favorit", "loeschen", "projekt_anlegen", "projekte")),
                "id" to text("id des Gesprächs (aus aktion liste)."),
                "suche" to text("Teil des Gesprächstitels, wenn keine id bekannt ist."),
                "aktuell" to schalter("true = das gerade offene Gespräch."),
                "titel" to text("Neuer Titel (umbenennen)."),
                "an" to schalter("favorit: true = Stern setzen, false = entfernen."),
                "projekt" to text("Name des Projekts (neu im Projekt)."),
                "name" to text("Name des neuen Projekts (projekt_anlegen)."),
                pflicht = listOf("aktion"),
            ),
            nurLesen = false,
            taetigkeit = "verwaltet deine Gespräche",
        ) { a -> gespraeche(a) },
        Werkzeug(
            name = "atemuebung",
            titel = "Atemübung",
            beschreibung = "Jarvis: Atemübungen unter Tools → Atemübungen. aktion profile (alle Profile mit Zeiten), starten (profil), pause, weiter, beenden, " +
                "vorlesen (an true/false, nur laufende Übung), geraeusch (an true/false, nur laufende Übung), profil_speichern (neu oder ändern: profil, dazu ein, halten_ein, aus, halten_aus in Sekunden, " +
                "zyklen, vorlesen, geraeusch), profil_loeschen (profil). Beispiele: „Starte die Atemübung 4-7-8“ → starten, profil 4-7-8. „Pausiere die Atemübung“ → pause.",
            schema = schema(
                "aktion" to text("Was geschehen soll.", listOf("profile", "starten", "pause", "weiter", "beenden", "vorlesen", "geraeusch", "profil_speichern", "profil_loeschen")),
                "profil" to text("Name des Profils."),
                "neuer_name" to text("Nur profil_speichern: neuer Name eines vorhandenen Profils."),
                "ein" to text("Einatmen in Sekunden (auch 4,5)."),
                "halten_ein" to text("Halten nach dem Einatmen in Sekunden."),
                "aus" to text("Ausatmen in Sekunden."),
                "halten_aus" to text("Halten nach dem Ausatmen in Sekunden."),
                "zyklen" to zahl("Anzahl der Atemzüge."),
                "an" to schalter("Bei vorlesen, geraeusch: an oder aus; bei profil_speichern unbenutzt."),
                "vorlesen" to schalter("profil_speichern: Ansagen an oder aus."),
                "geraeusch" to schalter("profil_speichern: Atemgeräusch an oder aus."),
                pflicht = listOf("aktion"),
            ),
            nurLesen = false,
            taetigkeit = "kümmert sich um deine Atemübung",
            loeschVorschau = { a ->
                AtemProfile.sicher(app)
                val n = a.optString("profil").trim()
                (AtemProfile.stand.value.firstOrNull { it.name.equals(n, true) } ?: AtemProfile.stand.value.filter { it.name.contains(n, true) }.singleOrNull())
                    ?.let { "das Atemprofil „${it.name}“" } ?: "kein passendes Profil gefunden"
            },
        ) { a -> atem(a) },
        Werkzeug(
            name = "jarvis_reihenfolge",
            titel = "Reihenfolge ändern",
            beschreibung = "Jarvis: ordnet Bereiche der App neu, wie per Ziehen mit dem Finger. bereich: tools (Karten im Reiter Tools), start (Bereiche des Startbildschirms), rechner " +
                "(Rechner für Programmieraufträge), listen (alle Listen), listeneintraege (Einträge einer liste), prompts, atemprofile, schnellstart (Apps im Schnellstart), helfer (eigene Tools). " +
                "reihenfolge = die Namen in der gewünschten Reihenfolge; nicht genannte bleiben in ihrer bisherigen Reihenfolge dahinter. Einzelnes Verschieben: ein Name und platz (1 = ganz vorn, oder „ende“). " +
                "aktion lesen nennt die jetzige Reihenfolge.",
            schema = schema(
                "aktion" to text("lesen oder ordnen (Vorgabe).", listOf("lesen", "ordnen")),
                "bereich" to text("Welcher Bereich.", listOf("tools", "start", "rechner", "listen", "listeneintraege", "prompts", "atemprofile", "schnellstart", "helfer")),
                "reihenfolge" to textListe("Namen in der neuen Reihenfolge (Teile genügen)."),
                "platz" to text("Statt reihenfolge: neuer Platz für den einen genannten Namen, Zahl ab 1 oder „ende“."),
                "liste" to text("Nur bei listeneintraege: Name der Liste."),
                pflicht = listOf("bereich"),
            ),
            nurLesen = false,
            taetigkeit = "ordnet etwas in Jarvis neu",
        ) { a -> reihenfolge(a) },
        Werkzeug(
            name = "jarvis_wartung",
            titel = "Jarvis pflegen und warten",
            beschreibung = "Jarvis: Knöpfe aus Einstellungen, Aktivität und Gedächtnis. aktion: tagesauswertung_jetzt, lernlauf_starten (aus den Gesprächen lernen), lernberichte (lesen), " +
                "lernbericht_antworten (bericht_id, schluessel, was: behalten, entfernen, wiederherstellen), notiz_loeschen (notiz: Nummer der Gesprächsnotiz), aktivitaeten_loeschen, " +
                "logbuch_exportieren (nach Download/Jarvis), funktionen_einarbeiten, funktionen_rueckgaengig, abmelden (dienst: claude_console, google, claude_ai, kimi, chatgpt, suno), " +
                "suno_neu_lesen, stimme_anlernen, stimme_anlernen_abbrechen, stimmprofil_loeschen, claude_stimme_anlernen, claude_stimme_anlernen_abbrechen, " +
                "claude_stimmprofil_loeschen, stimmtraining_stand (Stimmtraining je Weckwort, ohne claude_ = Jarvis-Weckwort: jede Runde mit 15 Proben kommt zu den vorhandenen dazu, loeschen setzt alles zurück; " +
                "„Lern mein Claude-Weckwort an“, „Noch eine Runde für Hey Claude“ → claude_stimme_anlernen; „Weitere Trainingsrunde für dein Weckwort“ → stimme_anlernen; „Wie viele Stimmproben habe ich?“ → stimmtraining_stand), offline_modell_herunterladen, offline_modell_loeschen, cloud_sicherung_jetzt, " +
                "fehler_an_programmierer (Fehler aus der Aktivität sofort als Reparaturauftrag senden, ohne Rückfrage; fehler: Wort aus dem Eintrag, ohne = der neueste Fehler: " +
                "„Schick den letzten Fehler an den Programmierer“, „Lass den Fehler bei der Tagesauswertung reparieren“), " +
                "alle_fehler_an_programmierer (alle offenen, noch nicht übergebenen Fehler zusammen in einem Auftrag und einer Session, ohne Rückfrage: " +
                "„Schick alle Fehler an den Programmierer“, „Lass alle offenen Fehler reparieren“), " +
                "fehler_bearbeitet (einen Fehler nur abhaken, ohne Auftrag; fehler wie eben: „Markier den letzten Fehler als bearbeitet“), " +
                "meldung_probe (meldung: Name der Benachrichtigung), entscheidungen_vorlesen (reiter, oder ohne reiter alle zufällig), schnellstart_hinzufuegen / schnellstart_entfernen (app).",
            schema = schema(
                "aktion" to text("Was geschehen soll.", listOf(
                    "tagesauswertung_jetzt", "lernlauf_starten", "lernberichte", "lernbericht_antworten", "notiz_loeschen", "aktivitaeten_loeschen", "logbuch_exportieren",
                    "funktionen_einarbeiten", "funktionen_rueckgaengig", "abmelden", "suno_neu_lesen", "stimme_anlernen", "stimme_anlernen_abbrechen", "stimmprofil_loeschen",
                    "claude_stimme_anlernen", "claude_stimme_anlernen_abbrechen", "claude_stimmprofil_loeschen", "stimmtraining_stand",
                    "offline_modell_herunterladen", "offline_modell_loeschen", "cloud_sicherung_jetzt", "fehler_an_programmierer", "alle_fehler_an_programmierer", "fehler_bearbeitet", "meldung_probe", "entscheidungen_vorlesen", "schnellstart_hinzufuegen", "schnellstart_entfernen",
                )),
                "dienst" to text("Nur abmelden.", listOf("claude_console", "google", "claude_ai", "kimi", "chatgpt", "suno")),
                "bericht_id" to text("Nur lernbericht_antworten: id des Lernberichts."),
                "schluessel" to text("Nur lernbericht_antworten: Schlüssel des Postens."),
                "was" to text("Nur lernbericht_antworten.", listOf("behalten", "entfernen", "wiederherstellen")),
                "notiz" to zahl("Nur notiz_loeschen: Nummer der Notiz („[Notiz N]“)."),
                "fehler" to text("Nur fehler_an_programmierer und fehler_bearbeitet: Wort aus Titel oder Text des Fehlereintrags oder seine Uhrzeit (14:32); weglassen = der neueste Fehler."),
                "meldung" to text("Nur meldung_probe: Name der Benachrichtigung, z. B. Timer, Agent, Erinnerung."),
                "reiter" to text("Nur entscheidungen_vorlesen: Reiter der Entscheidungen."),
                "app" to text("Nur schnellstart_…: Name der App."),
                pflicht = listOf("aktion"),
            ),
            nurLesen = false,
            taetigkeit = "pflegt Jarvis",
            // Rückfrage bei allem, was etwas entfernt oder eine Anmeldung löscht; alles andere läuft direkt.
            loeschPruefung = { a ->
                when (a.optString("aktion")) {
                    "notiz_loeschen" -> "Gesprächsnotiz ${a.optString("notiz")} aus dem Gedächtnis"
                    "aktivitaeten_loeschen" -> "alle Einträge unter Aktivität"
                    "stimmprofil_loeschen" -> "das ganze Stimmtraining für das Jarvis-Weckwort (${stimmUmfang(de.frank.jarvis.weckwort.Stimmprofil)})"
                    "claude_stimmprofil_loeschen" -> "das ganze Stimmtraining für das Claude-Weckwort (${stimmUmfang(de.frank.jarvis.weckwort.ClaudeStimmprofil)})"
                    "offline_modell_loeschen" -> "das heruntergeladene Offline-Sprachmodell"
                    "schnellstart_entfernen" -> "die App ${a.optString("app")} aus dem Schnellstart"
                    "lernbericht_antworten" -> if (a.optString("was") == "entfernen") "einen gelernten Eintrag aus dem Gedächtnis (Lernbericht ${a.optString("bericht_id")})" else null
                    // Eine Abmeldung löscht die gespeicherte Anmeldung; zurück geht es nur über den Browser.
                    "abmelden" -> "die Abmeldung bei ${a.optString("dienst")} (die gespeicherte Anmeldung geht verloren, neu anmelden nur in der App)"
                    else -> null
                }
            },
        ) { a -> wartung(a) },
        Werkzeug(
            name = "fernwartungsfrage",
            titel = "Fernwartungsfrage beantworten",
            beschreibung = "Jarvis: die Rückfrage „Bestätigung am Rechner“ (auf Mac, HP-Laptop, Power-PC, ROG Strix oder Hostinger-Server wartet ein Fenster auf Frank). aktion: lesen (was gerade offen ist), " +
                "ja (öffnet auf diesem Gerät die Fernwartung zu diesem Rechner, das Fenster dort bestätigt Frank selbst), nein (schließt nur die Rückfrage, am Rechner ändert sich nichts). " +
                "ja und nein nur, wenn Frank es gerade zu dieser Frage sagt; rechner nur, wenn mehrere warten. " +
                "Beispiele: „Ja, starte die Fernwartung“ → ja. „Nein, jetzt nicht“ auf diese Frage → nein. „Was wartet gerade am Mac?“ → lesen.",
            schema = schema(
                "aktion" to text("Was geschehen soll.", listOf("lesen", "ja", "nein")),
                "rechner" to text("Welcher Rechner, nur bei mehreren offenen Rückfragen (windows = HP-Laptop).", de.frank.jarvis.fernsteuerung.Fernziel.entries.map { it.name.lowercase(Locale.ROOT) }),
                pflicht = listOf("aktion"),
            ),
            nurLesen = false,
            taetigkeit = "kümmert sich um die Fernwartungsfrage",
        ) { a -> fernwartungsfrage(a) },
        Werkzeug(
            name = "geraete_aktion",
            titel = "Handgriffe an Geräten",
            beschreibung = "Jarvis: Knöpfe der Startkarten. aktion: wecklicht_testen (Schlafzimmerlampe, eine Minute Sonnenaufgang), wecklicht_abbrechen, timer_schlummern, " +
                "raumklima_jetzt_messen (Mac misst sofort), zuhause_hier (jetzigen Standort als Zuhause für Kaffee, Licht und Lampe), licht_farbplatz (platz 1–8, farbe), " +
                "mac_updates_pruefen, mac_updates_unkritisch, mac_updates_kritisch, mac_update_einzeln (programm), mac_update_manuell (programm), cli_aufraeumen (alte CLI-Sitzungen am Mac schließen).",
            schema = schema(
                "aktion" to text("Was geschehen soll.", listOf(
                    "wecklicht_testen", "wecklicht_abbrechen", "timer_schlummern", "raumklima_jetzt_messen", "zuhause_hier", "licht_farbplatz",
                    "mac_updates_pruefen", "mac_updates_unkritisch", "mac_updates_kritisch", "mac_update_einzeln", "mac_update_manuell", "cli_aufraeumen",
                )),
                "platz" to zahl("Nur licht_farbplatz: Farbplatz 1 bis 8."),
                "farbe" to text("Nur licht_farbplatz: Farbname oder #RRGGBB."),
                "programm" to text("Nur mac_update_einzeln/manuell: Kennung oder Name des Programms (aus pc_status bzw. der Mac-Zentrale)."),
                pflicht = listOf("aktion"),
            ),
            nurLesen = false,
            taetigkeit = "bedient ein Gerät",
            // Was die Karte nur nach Franks Ja schickt, fragt auch per Sprache erst nach (wie beim Löschen).
            loeschPruefung = { a ->
                when (a.optString("aktion")) {
                    "mac_updates_kritisch" -> "die kritischen Mac-Updates jetzt installieren"
                    "mac_update_manuell" -> "das Programm ${a.optString("programm")} am Mac von Hand aktualisieren, trotz der Warnung der Mac-Zentrale"
                    "cli_aufraeumen" -> "alte CLI-Sitzungen am Mac schließen"
                    else -> null
                }
            },
        ) { a -> geraete(a) },
    )

    // ---- Ansicht ----

    private suspend fun ansicht(a: JSONObject): Ergebnis {
        val ziel = a.optString("ziel").lowercase(Locale.GERMAN)
        if (ziel !in ZIELE) return Ergebnis("Unbekanntes Ziel „$ziel“. Möglich: ${ZIELE.joinToString(", ")}.", fehler = true)
        val bereich = a.optString("bereich").lowercase(Locale.GERMAN).takeIf { it.isNotBlank() }
        if (bereich != null && bereich !in EINSTELLUNGS_BEREICHE) return Ergebnis("Den Einstellungsbereich „$bereich“ gibt es nicht. Möglich: ${EINSTELLUNGS_BEREICHE.keys.joinToString(", ")}.", fehler = true)
        val listeId = if (ziel == "listen" && a.gesetzt("liste")) {
            val name = a.optString("liste")
            de.frank.jarvis.listen.Listen.stand.value.listen.firstOrNull { !it.geloescht && it.name.equals(name, true) }?.id
                ?: de.frank.jarvis.listen.Listen.stand.value.listen.filter { !it.geloescht && it.name.contains(name, true) }.singleOrNull()?.id
                ?: return Ergebnis("Eine Liste „$name“ finde ich nicht.", fehler = true)
        } else null
        // Gesprochen heißt es „Katze“, gespeichert „Katzen“: vorher auflösen, sonst wäre die Liste leer. Ohne Netz gilt das Gesagte.
        val kategorie = a.optString("kategorie").trim().let { k ->
            if (ziel != "langzeitgedaechtnis_eintraege" || k.isEmpty()) k
            else try { kotlinx.coroutines.withTimeoutOrNull(4_000) { val c = de.frank.jarvis.gedaechtnis.Cortex; c.meint(k, c.kategorien(app).map { it.name }) } ?: k }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { k }
        }
        withContext(Dispatchers.Main) {
            val vm = AppViewModel.hole(app)
            de.frank.jarvis.ui.GedaechtnisAnsicht.offen = false
            de.frank.jarvis.ui.FunktionenAnsicht.offen = false
            when (ziel) {
                "start" -> vm.reiter = Reiter.JARVIS
                "ablage" -> vm.reiter = Reiter.ABLAGE
                "aktivitaet" -> vm.reiter = Reiter.AKTIVITAET
                "tools" -> { vm.reiter = Reiter.TOOLS; de.frank.jarvis.ui.ToolsAnsicht.tool = null; de.frank.jarvis.ui.ListenAnsicht.schliessen() }
                "atem", "mentalitaet", "veraenderungen", "entscheidungen", "langzeitgedaechtnis" -> { vm.reiter = Reiter.TOOLS; de.frank.jarvis.ui.ListenAnsicht.schliessen(); de.frank.jarvis.ui.ToolsAnsicht.tool = ziel }
                "langzeitgedaechtnis_eintraege" -> {
                    vm.reiter = Reiter.TOOLS; de.frank.jarvis.ui.ListenAnsicht.schliessen(); de.frank.jarvis.ui.ToolsAnsicht.tool = "langzeitgedaechtnis"
                    de.frank.jarvis.ui.LangzeitAnsicht.zeigeEintraege(kategorie)
                }
                "listen" -> { vm.reiter = Reiter.TOOLS; de.frank.jarvis.ui.ToolsAnsicht.tool = "listen"; de.frank.jarvis.ui.ListenAnsicht.oeffnen(listeId) }
                "einstellungen", "gedaechtnis", "funktionen" -> {
                    vm.reiter = Reiter.EINSTELLUNGEN
                    val b = bereich ?: if (ziel == "einstellungen") null else "jarvis"
                    if (b != null && b != vm.einstellungsReiter) {
                        vm.einstellungsVerlauf = if (b == "jarvis") emptyList() else (vm.einstellungsVerlauf - b) + vm.einstellungsReiter
                        vm.einstellungsReiter = b
                    }
                    if (ziel == "gedaechtnis") de.frank.jarvis.ui.GedaechtnisAnsicht.offen = true
                    if (ziel == "funktionen") de.frank.jarvis.ui.FunktionenAnsicht.offen = true
                }
            }
        }
        val vorn = nachVorn()
        val was = ZIEL_NAMEN[ziel] + (bereich?.let { " → ${EINSTELLUNGS_BEREICHE[it]}" } ?: "")
        return Ergebnis(if (vorn) "Geöffnet: $was. Bestätige kurz." else "Eingestellt: $was. Jarvis ist gerade nicht vorn und durfte sich nicht nach vorn holen; beim Öffnen der App ist es dort.")
    }

    /** Dieselben Zustände wie die Knöpfe der Ansicht ([de.frank.jarvis.ui.LangzeitStand]). Kategorie und Eintrag werden vorher aufgelöst: Findet sich nichts, ändert sich nichts. */
    private suspend fun gedaechtnisAnsicht(a: JSONObject): Ergebnis {
        val speicher = de.frank.jarvis.gedaechtnis.LangzeitSpeicher
        if (speicher.bestand.value == null) withTimeoutOrNull(8_000) { speicher.auffrischen(app) }
        val zeilen = speicher.bestand.value?.zeilen ?: return Ergebnis("Das Langzeitgedächtnis ist gerade nicht erreichbar.", fehler = true)
        val kategorie = a.optString("kategorie").trim().takeIf { it.isNotEmpty() }?.let { k ->
            // Auch Oberbegriffe gelten: „KI“ meint alles unter „KI/…“.
            val alle = zeilen.flatMap { it.kategorien }.flatMap { v -> v.split('/').let { t -> t.indices.map { i -> t.take(i + 1).joinToString("/") } } }.distinctBy { it.lowercase() } + de.frank.jarvis.gedaechtnis.Cortex.OHNE_KATEGORIE
            de.frank.jarvis.gedaechtnis.Cortex.meint(k, alle) ?: return Ergebnis("Eine Kategorie „$k“ gibt es im Langzeitgedächtnis nicht.", fehler = true)
        }
        val eintrag = a.optString("eintrag").trim().takeIf { it.isNotEmpty() }?.let { t ->
            fun titel(z: de.frank.jarvis.gedaechtnis.LangzeitSpeicher.Zeile) = de.frank.jarvis.gedaechtnis.Cortex.anzeigeTitel(z.titel)
            val worte = t.lowercase().split(Regex("\\s+"))
            zeilen.firstOrNull { titel(it).equals(t, true) } ?: zeilen.filter { z -> titel(z).contains(t, true) }.ifEmpty { zeilen.filter { z -> worte.all { it in titel(z).lowercase() } } }.let { passend ->
                passend.singleOrNull() ?: return Ergebnis(if (passend.isEmpty()) "Einen Eintrag „$t“ finde ich nicht." else "Mehrere passen: ${passend.take(6).joinToString(", ") { "„${titel(it)}“" }}. Frag Frank, welchen er meint.", fehler = true)
            }
        }
        val sortierung = a.optString("sortierung").trim().takeIf { it.isNotEmpty() }?.let { s ->
            de.frank.jarvis.ui.LangzeitSortierung.entries.firstOrNull { it.name.equals(s, true) || it.wort.equals(s, true) } ?: return Ergebnis("Sortieren geht nach Aktualität, Menge oder Alphabet.", fehler = true)
        }
        val reiter = when (a.optString("reiter").trim().lowercase()) { "", "eintraege" -> 2; "fragen" -> 0; "zuletzt_geaendert" -> 1; else -> return Ergebnis("Die Reiter heißen Einträge, Fragen und Zuletzt geändert.", fehler = true) }
        withContext(Dispatchers.Main) {
            val vm = AppViewModel.hole(app)
            val st = de.frank.jarvis.ui.LangzeitStand
            val offenSchon = vm.reiter == Reiter.TOOLS && de.frank.jarvis.ui.ToolsAnsicht.tool == "langzeitgedaechtnis"
            if (!offenSchon || a.optBoolean("zuruecksetzen")) st.zuruecksetzen()
            sortierung?.let { st.sortierung = it }
            kategorie?.let { st.waehle(it) }
            if (a.gesetzt("suche")) { st.suche = a.optString("suche").trim(); st.offen = null }
            if (a.optInt("zoom") > 0) st.zoom = (a.optInt("zoom") / 100f).coerceIn(de.frank.jarvis.ui.ZOOM_MIN, de.frank.jarvis.ui.ZOOM_MAX)
            if (sortierung != null || kategorie != null || a.gesetzt("suche")) st.liste.requestScrollToItem(0)
            // Ohne genannten Eintrag schließt ein offener: Sonst verdeckte er genau das, was Jarvis gleich als sichtbar meldet.
            st.offen = eintrag?.id
            de.frank.jarvis.ui.GedaechtnisAnsicht.offen = false; de.frank.jarvis.ui.FunktionenAnsicht.offen = false
            vm.reiter = Reiter.TOOLS; de.frank.jarvis.ui.ListenAnsicht.schliessen(); de.frank.jarvis.ui.ToolsAnsicht.tool = "langzeitgedaechtnis"
            de.frank.jarvis.ui.LangzeitAnsicht.wunsch = reiter
        }
        val vorn = nachVorn()
        val st = de.frank.jarvis.ui.LangzeitStand
        val was = when {
            eintrag != null -> "der Eintrag „${de.frank.jarvis.gedaechtnis.Cortex.anzeigeTitel(eintrag.titel)}“"
            reiter == 0 -> "die offenen Fragen"; reiter == 1 -> "die letzten Änderungen"
            else -> (if (st.pfad.isEmpty()) "alle ${zeilen.size} Einträge" else "die Kategorie ${st.pfad}") + (if (st.suche.isEmpty()) "" else ", gefiltert nach „${st.suche}“") + ", sortiert nach ${st.sortierung.wort}"
        }
        return Ergebnis("Zu sehen: $was." + if (vorn) " Bestätige kurz." else " Jarvis ist gerade nicht vorn und durfte sich nicht nach vorn holen; beim Öffnen der App ist es dort.")
    }

    /** Holt die App nach vorn, wenn sie es nicht schon ist. true = sie ist (jetzt) sichtbar. */
    private suspend fun nachVorn(): Boolean {
        if (MainActivity.sichtbar) return true
        if (!de.frank.jarvis.Hintergrundstart.darf(app)) return false
        runCatching {
            app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }.onFailure { return false }
        return withTimeoutOrNull(4_000) { MainActivity.sichtbarFluss.first { it } } != null
    }

    // ---- Fernwartungsfrage ----

    /** Dieselben Wege wie Ja und Nein im Vollbild und in der Benachrichtigung ([de.frank.jarvis.fernsteuerung.RechnerDialoge]). */
    private suspend fun fernwartungsfrage(a: JSONObject): Ergebnis {
        val dialoge = de.frank.jarvis.fernsteuerung.RechnerDialoge
        if (dialoge.lage.value.isEmpty()) dialoge.laden(app)
        val offen = dialoge.lage.value.values.filter { it.offen.isNotEmpty() }.sortedBy { it.ziel.ordinal }
        if (offen.isEmpty()) return Ergebnis("Gerade wartet auf keinem Rechner ein Fenster auf eine Bestätigung.")
        val aktion = a.optString("aktion")
        if (aktion == "lesen") return Ergebnis(offen.joinToString("\n") { l -> (dialoge.unklarSatz(l)?.let { "$it " }.orEmpty()) + dialoge.satz(l) })
        if (aktion != "ja" && aktion != "nein") return Ergebnis("Unbekannte Aktion „$aktion“.", fehler = true)
        val namen = offen.joinToString(", ") { dialoge.rechnerWort(it.ziel) }
        val l = if (a.gesetzt("rechner")) offen.firstOrNull { it.ziel.name.equals(a.optString("rechner"), true) } ?: return Ergebnis("An diesem Rechner wartet gerade nichts. Offen: $namen.", fehler = true)
            else offen.singleOrNull() ?: return Ergebnis("Mehrere Rechner warten: $namen. Frag Frank, welchen er meint.", fehler = true)
        val wort = dialoge.rechnerWort(l.ziel)
        if (aktion == "nein") {
            dialoge.antworten(app, l.ziel, "nein", l.offen.map { it.id }.toSet())
            return Ergebnis("Die Rückfrage zum $wort ist geschlossen, am Rechner selbst ändert sich nichts. Bestätige kurz.")
        }
        return if (dialoge.jaOeffnen(app, l.ziel)) Ergebnis("Jarvis prüft jetzt, ob der $wort antwortet, und öffnet dann die Fernwartung; bei gesperrtem Gerät muss Frank es zuerst entsperren. Bestätige kurz.")
            else Ergebnis("Jarvis darf sich gerade nicht nach vorn holen („Über anderen Apps einblenden“ fehlt). Frank kann in der Benachrichtigung auf „Ja, Fernwartung“ tippen.", fehler = true)
    }

    // ---- Gespräche ----

    private suspend fun gespraeche(a: JSONObject): Ergebnis {
        val aktion = a.optString("aktion")
        val alle = withContext(Dispatchers.IO) { de.frank.jarvis.data.Gespraeche.alle(app) }
        val projekte = withContext(Dispatchers.IO) { de.frank.jarvis.data.Projekte.alle(app) }
        fun projektName(id: String) = projekte.firstOrNull { it.id == id }?.name
        fun zeile(s: de.frank.jarvis.data.Sitzung) = "- [${s.id}] ${s.titel.ifBlank { "(ohne Titel)" }}" + (if (s.favorit) " ★" else "") +
            (projektName(s.projekt)?.let { " (Projekt $it)" } ?: "") + (if (s.programmierung) " (Programmierung)" else "")
        when (aktion) {
            "liste" -> return Ergebnis(if (alle.isEmpty()) "Noch keine Gespräche." else "Gespräche, neueste zuerst:\n" + alle.take(40).joinToString("\n", transform = ::zeile), keineAenderung = true)
            "projekte" -> return Ergebnis(if (projekte.isEmpty()) "Noch keine Projekte." else "Projekte: " + projekte.joinToString(", ") { it.name }, keineAenderung = true)
            "projekt_anlegen" -> {
                val name = a.optString("name").ifBlank { a.optString("projekt") }.trim().ifEmpty { return Ergebnis("Wie soll das Projekt heißen?", fehler = true) }
                projekte.firstOrNull { it.name.equals(name, true) }?.let { return Ergebnis("Ein Projekt „${it.name}“ gibt es schon.", keineAenderung = true) }
                withContext(Dispatchers.Main) { AppViewModel.hole(app).projektAnlegen(name) {} }
                return Ergebnis("Projekt „$name“ angelegt. Bestätige kurz.")
            }
            "neu" -> {
                val p = a.optString("projekt").takeIf { it.isNotBlank() }?.let { n ->
                    projekte.firstOrNull { it.name.equals(n, true) } ?: projekte.filter { it.name.contains(n, true) }.singleOrNull()
                        ?: return Ergebnis("Ein Projekt „$n“ finde ich nicht. Vorhanden: ${projekte.joinToString(", ") { it.name }.ifEmpty { "keine" }}.", fehler = true)
                }
                // Erst nach der Antwort: Ein neues Gespräch leert die Ansicht, in der Jarvis gerade antwortet.
                nachDerRunde { vm -> if (p == null) vm.neuesGespraech("neues Gespräch per Sprache") else vm.neuesGespraechImProjekt(p.id) }
                return Ergebnis("Nach dieser Antwort öffnet sich ein neues, leeres Gespräch" + (p?.let { " im Projekt „${it.name}“" } ?: "") + ". Sag Frank das kurz.")
            }
        }
        // „Dieses Gespräch“ = das Gespräch, in dem Frank gerade mit Jarvis spricht, nicht das zufällig offene; über das Plugin gibt es keins.
        val aktuellId = kotlinx.coroutines.currentCoroutineContext()[ProgrammierChat.GespraechKennung]?.id
        val s = when {
            a.optBoolean("aktuell") -> alle.firstOrNull { it.id == aktuellId }
                ?: return Ergebnis(if (aktuellId == null) "„Dieses Gespräch“ gibt es nur im Gespräch mit Jarvis selbst; nenne das Jarvis-Gespräch über suche oder id." else "Dieses Gespräch ist noch nicht gespeichert.", fehler = true)
            a.gesetzt("id") -> alle.firstOrNull { it.id == a.optString("id") } ?: return Ergebnis("Ein Gespräch mit dieser id gibt es nicht.", fehler = true)
            a.gesetzt("suche") -> {
                val q = a.optString("suche")
                val treffer = alle.filter { it.titel.contains(q, true) }
                when (treffer.size) {
                    0 -> return Ergebnis("Kein Gespräch passt zu „$q“.", fehler = true)
                    1 -> treffer[0]
                    else -> return Ergebnis("Mehrere Gespräche passen zu „$q“; frag Frank, welches:\n" + treffer.take(8).joinToString("\n", transform = ::zeile), fehler = true)
                }
            }
            else -> return Ergebnis("Welches Gespräch? Gib id, suche oder aktuell an.", fehler = true)
        }
        val titel = s.titel.ifBlank { "(ohne Titel)" }
        return when (aktion) {
            "oeffnen" -> {
                withContext(Dispatchers.Main) { AppViewModel.hole(app).let { vm -> vm.reiter = Reiter.JARVIS; vm.sitzungOeffnen(s.id) } }
                Ergebnis("Gespräch „$titel“ ist offen.")
            }
            "umbenennen" -> {
                val neu = a.optString("titel").trim().ifEmpty { return Ergebnis("Wie soll das Gespräch heißen?", fehler = true) }
                withContext(Dispatchers.Main) { AppViewModel.hole(app).sitzungUmbenennen(s.id, neu) }
                Ergebnis("Gespräch „$titel“ heißt jetzt „$neu“.")
            }
            "favorit" -> {
                val an = if (a.has("an")) a.optBoolean("an") else !s.favorit
                withContext(Dispatchers.Main) { AppViewModel.hole(app).sitzungFavorit(s.id, an) }
                Ergebnis(if (an) "Gespräch „$titel“ ist jetzt als Favorit markiert." else "Stern bei „$titel“ entfernt.")
            }
            "loeschen" -> {
                if (s.id == aktuellId || s.id == withContext(Dispatchers.Main) { AppViewModel.hole(app).sitzungId }) {
                    // Das offene Gespräch erst nach dieser Antwort löschen: Sonst bräche das Löschen die laufende Runde samt Antwort ab.
                    nachDerRunde { vm -> vm.sitzungLoeschen(s.id) }
                    Ergebnis("Das offene Gespräch „$titel“ wird nach dieser Antwort gelöscht.")
                } else {
                    withContext(Dispatchers.Main) { AppViewModel.hole(app).sitzungLoeschen(s.id) }
                    Ergebnis("Gespräch „$titel“ gelöscht.")
                }
            }
            else -> Ergebnis("Unbekannte Aktion „$aktion“.", fehler = true)
        }
    }

    /** Führt [was] aus, sobald Jarvis mit der laufenden Antwort fertig ist (höchstens zwei Minuten später). */
    private fun nachDerRunde(was: (AppViewModel) -> Unit) {
        NEBENHER.launch(Dispatchers.Main) {
            val vm = AppViewModel.hole(app)
            delay(1_500)
            withTimeoutOrNull(120_000) { while (vm.denkt) delay(500) }
            delay(2_500)
            was(vm)
        }
    }

    // ---- Atemübungen ----

    private suspend fun atem(a: JSONObject): Ergebnis {
        AtemProfile.sicher(app)
        val profile = AtemProfile.stand.value
        fun sek(z: Int) = de.frank.jarvis.atem.zehntelText(z)
        fun beschreibe(p: AtemProfil) = "- ${p.name}: ein ${sek(p.ein)} s" + (if (p.halt1 > 0) ", halten ${sek(p.halt1)} s" else "") + ", aus ${sek(p.aus)} s" +
            (if (p.halt2 > 0) ", halten ${sek(p.halt2)} s" else "") + ", ${p.zyklen} Züge (${de.frank.jarvis.atem.dauerText(p.dauerMs)})"
        fun genau(name: String): AtemProfil? = profile.firstOrNull { it.name.equals(name.trim(), true) }
        fun finde(name: String): AtemProfil? = genau(name) ?: profile.filter { it.name.contains(name.trim(), true) }.singleOrNull()
        return when (val aktion = a.optString("aktion")) {
            "profile" -> Ergebnis(if (profile.isEmpty()) "Keine Atemprofile." else "Atemprofile:\n" + profile.joinToString("\n", transform = ::beschreibe), keineAenderung = true)
            "starten" -> {
                val p = (if (a.gesetzt("profil")) finde(a.optString("profil")) else profile.firstOrNull())
                    ?: return Ergebnis("Ein Profil „${a.optString("profil")}“ finde ich nicht. Vorhanden: ${profile.joinToString(", ") { it.name }}.", fehler = true)
                withContext(Dispatchers.Main) { AtemSitzung.starten(app, p) }
                Sprachsession.mikrofonNichtWiederOeffnen?.invoke()
                nachVorn()
                Ergebnis("Atemübung „${p.name}“ startet (${de.frank.jarvis.atem.dauerText(p.dauerMs)}). Sag Frank nur ein, zwei Worte, die Übung spricht selbst.")
            }
            "pause", "weiter", "beenden", "vorlesen", "geraeusch" -> {
                if (!AtemSitzung.offen) return Ergebnis("Es läuft gerade keine Atemübung.", fehler = true)
                withContext(Dispatchers.Main) {
                    when (aktion) {
                        "pause" -> AtemSitzung.pause()
                        "weiter" -> AtemSitzung.weiter()
                        "beenden" -> AtemSitzung.beenden()
                        "vorlesen" -> if (!a.has("an") || a.optBoolean("an") != AtemSitzung.vorlesen) AtemSitzung.vorlesenUmschalten()
                        "geraeusch" -> if (!a.has("an") || a.optBoolean("an") != AtemSitzung.geraeusch) AtemSitzung.geraeuschUmschalten()
                    }
                }
                Ergebnis(when (aktion) {
                    "pause" -> "Atemübung pausiert."
                    "weiter" -> "Atemübung läuft weiter."
                    "beenden" -> "Atemübung beendet."
                    "vorlesen" -> "Ansagen jetzt ${if (AtemSitzung.vorlesen) "an" else "aus"}."
                    else -> "Atemgeräusch jetzt ${if (AtemSitzung.geraeusch) "an" else "aus"}."
                })
            }
            "profil_speichern" -> {
                val name = a.optString("profil").trim().ifEmpty { return Ergebnis("Wie heißt das Profil?", fehler = true) }
                // Nur ein genau gleich benanntes Profil wird geändert; sonst entsteht ein neues (nie ein ähnlich benanntes überschreiben).
                val alt = genau(name)
                fun zehntel(k: String, vorher: Int): Int {
                    if (!a.gesetzt(k)) return vorher
                    val w = a.optString(k).replace(',', '.').filter { it.isDigit() || it == '.' }.toDoubleOrNull() ?: throw IllegalArgumentException("„${a.optString(k)}“ ist keine Sekundenzahl.")
                    return (w * 10).toInt().coerceIn(0, 1200)
                }
                val basis = alt ?: AtemProfil(name = name)
                val neu = try {
                    basis.copy(
                        name = a.optString("neuer_name").trim().ifEmpty { basis.name },
                        ein = zehntel("ein", basis.ein), halt1 = zehntel("halten_ein", basis.halt1), aus = zehntel("aus", basis.aus), halt2 = zehntel("halten_aus", basis.halt2),
                        zyklen = if (a.has("zyklen")) a.optInt("zyklen", basis.zyklen).coerceIn(1, 500) else basis.zyklen,
                        vorlesen = if (a.has("vorlesen")) a.optBoolean("vorlesen") else basis.vorlesen,
                        geraeusch = if (a.has("geraeusch")) a.optBoolean("geraeusch") else basis.geraeusch,
                    )
                } catch (e: IllegalArgumentException) { return Ergebnis("Nichts gespeichert: ${e.message}", fehler = true) }
                if (neu.ein <= 0 || neu.aus <= 0) return Ergebnis("Nichts gespeichert: Ein- und Ausatmen brauchen jeweils mehr als 0 Sekunden.", fehler = true)
                AtemProfile.speichern(app, neu)
                Ergebnis((if (alt == null) "Neues Atemprofil angelegt:\n" else "Atemprofil geändert:\n") + beschreibe(neu))
            }
            "profil_loeschen" -> {
                val p = finde(a.optString("profil")) ?: return Ergebnis("Ein Profil „${a.optString("profil")}“ finde ich nicht.", fehler = true)
                AtemProfile.loeschen(app, p.id)
                Ergebnis("Atemprofil „${p.name}“ gelöscht.")
            }
            else -> Ergebnis("Unbekannte Aktion „$aktion“.", fehler = true)
        }
    }

    // ---- Reihenfolgen ----

    /** Ordnet [alle] (id, Name) nach den genannten Namen; Ungenanntes behält seine Folge dahinter. null + Text = Fehler. */
    private fun <T> neuOrdnen(alle: List<Pair<T, String>>, a: JSONObject): Pair<List<T>?, String> {
        fun finde(n: String) = alle.firstOrNull { it.second.equals(n.trim(), true) } ?: alle.filter { it.second.contains(n.trim(), true) }.singleOrNull()
        val namen = a.optJSONArray("reihenfolge")?.let { r -> (0 until r.length()).map { r.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
        if (namen.isEmpty()) return null to "Nenne die Namen in der neuen Reihenfolge."
        val gewaehlt = namen.map { n -> finde(n) ?: return null to "„$n“ finde ich nicht. Vorhanden: ${alle.joinToString(", ") { it.second }}." }.distinct()
        if (a.gesetzt("platz") && gewaehlt.size == 1) {
            val rest = alle - gewaehlt[0]
            val p = a.optString("platz").trim().lowercase()
            val index = if (p in setOf("ende", "unten", "letzte", "hinten")) rest.size else (p.filter(Char::isDigit).toIntOrNull()?.minus(1) ?: return null to "„$p“ ist kein Platz.").coerceIn(0, rest.size)
            return (rest.take(index) + gewaehlt[0] + rest.drop(index)).map { it.first } to ""
        }
        return (gewaehlt + (alle - gewaehlt.toSet())).map { it.first } to ""
    }

    private suspend fun reihenfolge(a: JSONObject): Ergebnis {
        val bereich = a.optString("bereich")
        val e = Einstellungen.get(app)
        val lesen = a.optString("aktion") == "lesen"
        val alle: List<Pair<Any, String>> = when (bereich) {
            "tools" -> e.toolsReihenfolge.map { it to (de.frank.jarvis.data.TOOL_NAMEN[it] ?: it) }
            "start" -> e.startReihenfolge.map { it to (de.frank.jarvis.data.START_BEREICH_NAMEN[it] ?: it) }
            "rechner" -> e.rechnerReihenfolge.map { it to it }
            "listen" -> de.frank.jarvis.listen.Listen.stand.value.listen.filter { !it.geloescht }.sortedBy { it.pos }.map { it.id to it.name }
            "listeneintraege" -> {
                val n = a.optString("liste")
                val l = de.frank.jarvis.listen.Listen.stand.value.listen.filter { !it.geloescht }.let { ls -> ls.firstOrNull { it.name.equals(n, true) } ?: ls.filter { it.name.contains(n, true) }.singleOrNull() }
                    ?: return Ergebnis("Welche Liste? „$n“ finde ich nicht.", fehler = true)
                de.frank.jarvis.listen.Listen.stand.value.eintraege.filter { it.liste == l.id && !it.geloescht && it.eltern == 0L }.sortedBy { it.pos }.map { it.id to it.titel }
            }
            "prompts" -> de.frank.jarvis.ablage.Prompts.alle(app).map { it.erstellt to (it.titel.ifBlank { it.text.take(40) }) }
            "atemprofile" -> { AtemProfile.sicher(app); AtemProfile.stand.value.map { it.id to it.name } }
            "schnellstart" -> withContext(Dispatchers.Main) { de.frank.jarvis.ui.Schnellstart.auswahl(app).toList() }.map { it to appName(it) }
            "helfer" -> de.frank.jarvis.helfer.HelferKatalog.alle(app).map { it.kennung to it.name }
            else -> return Ergebnis("Unbekannter Bereich „$bereich“.", fehler = true)
        }
        if (lesen) return Ergebnis("Reihenfolge ($bereich): " + alle.mapIndexed { i, p -> "${i + 1}. ${p.second}" }.joinToString(", "), keineAenderung = true)
        val (neu, fehler) = neuOrdnen(alle, a)
        if (neu == null) return Ergebnis("Nichts geändert: $fehler", fehler = true)
        @Suppress("UNCHECKED_CAST")
        when (bereich) {
            "tools" -> e.toolsReihenfolge = neu as List<String>
            "start" -> e.startReihenfolge = neu as List<String>
            "rechner" -> e.rechnerReihenfolge = neu as List<String>
            "listen" -> de.frank.jarvis.listen.Listen.listenOrdnen(app, neu as List<Long>)
            "listeneintraege" -> de.frank.jarvis.listen.Listen.ordnen(app, neu as List<Long>)
            "prompts" -> de.frank.jarvis.ablage.Prompts.ordne(app, neu as List<Long>)
            "atemprofile" -> AtemProfile.reihenfolge(app, neu as List<String>)
            "schnellstart" -> withContext(Dispatchers.Main) {
                val liste = de.frank.jarvis.ui.Schnellstart.auswahl(app)
                liste.clear(); liste.addAll(neu as List<String>)
                de.frank.jarvis.ui.Schnellstart.speichern(app, liste.toList())
            }
            "helfer" -> {
                // Der Katalog kennt nur „eins hoch/runter“: jeden Helfer der Reihe nach so weit hochschieben, bis er auf seinem Platz steht.
                val ziel = neu as List<String>
                ziel.forEachIndexed { i, kennung ->
                    repeat(ziel.size) {
                        val jetzt = de.frank.jarvis.helfer.HelferKatalog.alle(app).map { it.kennung }
                        if (jetzt.indexOf(kennung) > i) de.frank.jarvis.helfer.HelferKatalog.verschieben(app, kennung, -1)
                    }
                }
            }
        }
        val namen = neu.map { id -> alle.first { it.first == id }.second }
        return Ergebnis("Neue Reihenfolge ($bereich): " + namen.mapIndexed { i, n -> "${i + 1}. $n" }.joinToString(", ") + ". Bestätige kurz.")
    }

    private fun appName(paket: String): String = runCatching {
        app.packageManager.getApplicationLabel(app.packageManager.getApplicationInfo(paket, 0)).toString()
    }.getOrDefault(paket)

    // ---- Wartung ----

    /** Was für dieses Weckwort gespeichert ist, auch wenn weder Dienst noch Oberfläche das Profil schon geladen haben. */
    private fun stimmUmfang(p: de.frank.jarvis.weckwort.StimmprofilSpeicher): String {
        p.ladenUndWarten(app)
        runCatching { de.frank.jarvis.weckwort.WeckwortDienst.profilSchluessel(app) }
        val s = p.stand.value
        fun text(proben: Int, runden: Int) = "$proben Proben aus ${if (runden == 1) "einer Runde" else "$runden Runden"}"
        return when {
            s.andereProben > 0 -> "für das jetzige Wort noch nicht trainiert, gespeichert ist ein Training für „${s.anderePhrase}“ mit ${text(s.andereProben, s.andereRunden)}"
            s.proben == 0 -> "noch nicht trainiert"
            else -> text(s.proben, s.runden)
        }
    }

    /** Antwort nach dem Start einer Trainingsrunde (Jarvis oder Claude). */
    private fun anlernErgebnis(p: de.frank.jarvis.weckwort.StimmprofilSpeicher, wort: String, ort: String): Ergebnis = when {
        p.lerntAn -> Ergebnis("Trainingsrunde ${p.stand.value.runden + 1} läuft: Frank soll jetzt fünfzehnmal „$wort“ sagen, bisher ${stimmUmfang(p)}, die neuen kommen dazu; der Fortschritt steht in $ort.")
        p.andererPhrase -> Ergebnis("Nicht gestartet: ${stimmUmfang(p)}. Frank muss es zuerst zurücksetzen oder das alte Wort wieder einstellen; still ersetzt wird nichts.", fehler = true)
        p.voll -> Ergebnis("Mehr Runden passen nicht hinein (${stimmUmfang(p)}); erst nach dem Zurücksetzen geht es weiter.", fehler = true)
        else -> Ergebnis("Zum Anlernen bitte zuerst das Weckwort „$wort“ einschalten und das Mikrofon erlauben.", fehler = true)
    }

    private suspend fun wartung(a: JSONObject): Ergebnis {
        return when (val aktion = a.optString("aktion")) {
            "tagesauswertung_jetzt" -> { de.frank.jarvis.dienst.JarvisDienst.auswerten(app, "per Sprache"); Ergebnis("Die Tagesauswertung entsteht jetzt im Hintergrund (ein bis drei Minuten).") }
            "lernlauf_starten" -> Ergebnis(if (de.frank.jarvis.gedaechtnis.Lernlauf.starteVonHand(app)) "Der Lernlauf aus den Gesprächen läuft; den Bericht zeigt Einstellungen → Jarvis → Lernberichte." else "Ein Lernlauf läuft schon oder ist gerade nicht möglich.")
            "lernberichte" -> {
                val b = de.frank.jarvis.gedaechtnis.Lernlauf.berichte.value.take(5)
                if (b.isEmpty()) return Ergebnis("Noch keine Lernberichte.", keineAenderung = true)
                Ergebnis(b.joinToString("\n\n") { r ->
                    "Bericht ${r.id}: ${r.zusammenfassung()}" + listOf("neu" to r.neu, "aktualisiert" to r.aktualisiert, "entfernt" to r.entfernt, "braucht Bestätigung" to r.bestaetigen)
                        .filter { it.second.isNotEmpty() }.joinToString("") { (t, l) -> "\n$t: " + l.joinToString("; ") { p -> "[${p.schluessel}] ${p.text.take(120)}" } }
                }, keineAenderung = true)
            }
            "lernbericht_antworten" -> {
                val id = a.optString("bericht_id").filter(Char::isDigit).toLongOrNull() ?: return Ergebnis("Welcher Lernbericht (bericht_id)?", fehler = true)
                val was = a.optString("was").ifBlank { return Ergebnis("behalten, entfernen oder wiederherstellen?", fehler = true) }
                Ergebnis(withContext(Dispatchers.IO) { de.frank.jarvis.gedaechtnis.Lernlauf.antworte(app, id, a.optString("schluessel"), was) })
            }
            "notiz_loeschen" -> {
                val n = a.optInt("notiz", 0).takeIf { it > 0 } ?: return Ergebnis("Welche Notiz (Nummer aus „[Notiz N]“)?", fehler = true)
                if (!withContext(Dispatchers.IO) { de.frank.jarvis.gedaechtnis.Gespraechsgedaechtnis.loescheNotiz(app, n) }) return Ergebnis("Die Notiz $n gibt es nicht (mehr).", fehler = true)
                de.frank.jarvis.gedaechtnis.Lagebild.anstossen(app, listOf(de.frank.jarvis.gedaechtnis.Bereich.GESPRAECHE), "Notiz gelöscht")
                Ergebnis("Gesprächsnotiz $n gelöscht.")
            }
            "aktivitaeten_loeschen" -> { de.frank.jarvis.data.Protokoll.leere(); Ergebnis("Alle Einträge unter Aktivität gelöscht.") }
            "fehler_an_programmierer" -> AktivitaetsAuftrag.perSprache(app, a.optString("fehler").trim())
            "alle_fehler_an_programmierer" -> AktivitaetsAuftrag.allePerSprache(app)
            "fehler_bearbeitet" -> withContext(Dispatchers.IO) { AktivitaetsAuftrag.perSprache(app, a.optString("fehler").trim(), markieren = true) }
            "logbuch_exportieren" -> withContext(Dispatchers.IO) {
                val f = de.frank.jarvis.observability.Logbuch.export(app)
                Ergebnis(de.frank.jarvis.ablage.Weitergabe.herunterladen(app, de.frank.jarvis.ablage.Freigabe(f, f.name, "text/plain")))
            }
            "funktionen_einarbeiten" -> { Funktionen.pflegeVonHand(app); Ergebnis("Die Funktionsübersicht arbeitet die neuen Funktionen jetzt ein.") }
            "funktionen_rueckgaengig" -> Ergebnis(if (Funktionen.rueckgaengig(app)) "Die vorherige Fassung der Funktionsübersicht ist wiederhergestellt." else "Es gibt keine vorherige Fassung.", fehler = false)
            "abmelden" -> when (val d = a.optString("dienst")) {
                "claude_console" -> { AnthropicGuthabenFaehigkeit.abmelden(app); Ergebnis("Bei der Claude Console abgemeldet.") }
                "google" -> { GoogleGuthabenFaehigkeit.abmelden(app); Ergebnis("Bei Google (Guthaben) abgemeldet.") }
                "claude_ai" -> { KontingenteFaehigkeit.abmelden(app, "claude"); Ergebnis("Bei claude.ai abgemeldet.") }
                "kimi" -> { KontingenteFaehigkeit.abmelden(app, "kimi"); Ergebnis("Bei Kimi abgemeldet.") }
                "chatgpt" -> { withContext(Dispatchers.Main) { AppViewModel.hole(app).kiTrennen() }; Ergebnis("ChatGPT-Konto getrennt. Ohne Anthropic-Modell kann Jarvis danach erst nach neuer Anmeldung in den Einstellungen wieder denken.") }
                "suno" -> { de.frank.jarvis.suno.SunoKonto.trennenStarten(app); Ergebnis("Suno wird getrennt.") }
                else -> Ergebnis("Bei welchem Dienst abmelden? claude_console, google, claude_ai, kimi, chatgpt oder suno. „$d“ kenne ich nicht.", fehler = true)
            }
            "suno_neu_lesen" -> { de.frank.jarvis.suno.SunoKonto.aktualisierenStarten(app); Ergebnis("Suno-Werkzeuge werden neu gelesen.") }
            "stimme_anlernen" -> withContext(Dispatchers.Main) {
                val e = de.frank.jarvis.data.Einstellungen.get(app)
                AppViewModel.hole(app).stimmeAnlernen()
                anlernErgebnis(de.frank.jarvis.weckwort.Stimmprofil, if (e.weckwortArt == "phrase") e.weckwortPhrase else "Hey Jarvis", "Einstellungen → Stimme")
            }
            "stimme_anlernen_abbrechen" -> { withContext(Dispatchers.Main) { AppViewModel.hole(app).stimmeAnlernenAbbrechen() }; Ergebnis("Runde abgebrochen; die vorhandenen Proben bleiben.") }
            "stimmprofil_loeschen" -> { withContext(Dispatchers.Main) { AppViewModel.hole(app).stimmeLoeschen() }; Ergebnis("Stimmtraining für das Jarvis-Weckwort zurückgesetzt; es reagiert wieder auf jede Stimme, bis du neu anlernst.") }
            "claude_stimme_anlernen" -> withContext(Dispatchers.Main) {
                AppViewModel.hole(app).claudeStimmeAnlernen()
                anlernErgebnis(de.frank.jarvis.weckwort.ClaudeStimmprofil, de.frank.jarvis.data.Einstellungen.get(app).claudeWort, "Einstellungen → Stimme → Claude")
            }
            "claude_stimme_anlernen_abbrechen" -> { withContext(Dispatchers.Main) { AppViewModel.hole(app).claudeStimmeAnlernenAbbrechen() }; Ergebnis("Runde für das Claude-Weckwort abgebrochen; die vorhandenen Proben bleiben.") }
            "claude_stimmprofil_loeschen" -> { withContext(Dispatchers.Main) { AppViewModel.hole(app).claudeStimmeLoeschen() }; Ergebnis("Stimmtraining für das Claude-Weckwort zurückgesetzt; es prüft wieder mit dem Jarvis-Training, bis du neu anlernst.") }
            "stimmtraining_stand" -> {
                val e = de.frank.jarvis.data.Einstellungen.get(app)
                Ergebnis("Jarvis-Weckwort „${if (e.weckwortArt == "phrase") e.weckwortPhrase else "Hey Jarvis"}“: ${stimmUmfang(de.frank.jarvis.weckwort.Stimmprofil)}. " +
                    "Claude-Weckwort „${e.claudeWort}“: ${stimmUmfang(de.frank.jarvis.weckwort.ClaudeStimmprofil)}.")
            }
            "offline_modell_herunterladen" -> {
                withContext(Dispatchers.Main) { AppViewModel.hole(app).parakeetHerunterladen() }
                Ergebnis("Das Offline-Sprachmodell lädt im Hintergrund herunter (einige hundert MB); der Fortschritt steht in Einstellungen → Stimme.")
            }
            "offline_modell_loeschen" -> { withContext(Dispatchers.Main) { AppViewModel.hole(app).parakeetLoeschen() }; Ergebnis("Offline-Sprachmodell gelöscht.") }
            "cloud_sicherung_jetzt" -> {
                val fertig = kotlinx.coroutines.CompletableDeferred<String>()
                withContext(Dispatchers.Main) { de.frank.jarvis.sicherung.CloudSicherung.jetzt(app) { fertig.complete(it) } }
                Ergebnis(withTimeoutOrNull(50_000) { fertig.await() } ?: "Die Sicherung läuft noch im Hintergrund.")
            }
            "meldung_probe" -> {
                val n = a.optString("meldung")
                val art = de.frank.jarvis.meldung.Meldungsarten.alle.let { l -> l.firstOrNull { it.titel.equals(n, true) || it.id.equals(n, true) } ?: l.filter { it.titel.contains(n, true) }.singleOrNull() }
                    ?: return Ergebnis("Welche Benachrichtigung? Möglich: ${de.frank.jarvis.meldung.Meldungsarten.alle.joinToString(", ") { it.titel }}.", fehler = true)
                withContext(Dispatchers.Main) { de.frank.jarvis.meldung.Meldungen.probe(app, art) }
                Ergebnis("Probe für „${art.titel}“ ausgelöst.")
            }
            "entscheidungen_vorlesen" -> {
                de.frank.jarvis.entscheidung.Entscheidungen.sicher(app)
                val modus = if (a.gesetzt("reiter")) {
                    val r = de.frank.jarvis.entscheidung.Entscheidungen.reiterFinden(a.optString("reiter")) ?: return Ergebnis("Einen Reiter „${a.optString("reiter")}“ gibt es unter Entscheidungen nicht.", fehler = true)
                    de.frank.jarvis.mentalitaet.MentalModus.Reiter(r.id)
                } else de.frank.jarvis.mentalitaet.MentalModus.Zufall
                Sprachsession.mikrofonNichtWiederOeffnen?.invoke()
                withContext(Dispatchers.Main) { de.frank.jarvis.mentalitaet.MentalitaetSpieler.starten(app, modus, de.frank.jarvis.ui.ENTSCHEIDUNG_VORLESEN) }
                Ergebnis("Die Entscheidungen werden jetzt vorgelesen. Sag nur kurz Bescheid.")
            }
            "schnellstart_hinzufuegen", "schnellstart_entfernen" -> {
                val n = a.optString("app").trim().ifEmpty { return Ergebnis("Welche App?", fehler = true) }
                withContext(Dispatchers.Main) {
                    val liste = de.frank.jarvis.ui.Schnellstart.auswahl(app)
                    if (aktion == "schnellstart_entfernen") {
                        val p = liste.firstOrNull { appName(it).equals(n, true) } ?: liste.filter { appName(it).contains(n, true) }.singleOrNull()
                            ?: return@withContext Ergebnis("„$n“ steht nicht im Schnellstart. Dort: ${liste.joinToString(", ") { appName(it) }}.", fehler = true)
                        liste.remove(p); de.frank.jarvis.ui.Schnellstart.speichern(app, liste.toList())
                        Ergebnis("„${appName(p)}“ aus dem Schnellstart genommen.")
                    } else {
                        val kandidaten = de.frank.jarvis.ui.Schnellstart.installierte(app, liste.toSet())
                        val k = kandidaten.firstOrNull { it.name.equals(n, true) } ?: kandidaten.filter { it.name.contains(n, true) }.singleOrNull()
                            ?: return@withContext Ergebnis("„$n“ passt zu keiner deiner Apps, die noch fehlt. Möglich: ${kandidaten.joinToString(", ") { it.name }.ifEmpty { "keine" }}.", fehler = true)
                        liste.add(k.paket); de.frank.jarvis.ui.Schnellstart.speichern(app, liste.toList())
                        Ergebnis("„${k.name}“ steht jetzt im Schnellstart.")
                    }
                }
            }
            else -> Ergebnis("Unbekannte Aktion „$aktion“.", fehler = true)
        }
    }

    // ---- Geräte ----

    private suspend fun geraete(a: JSONObject): Ergebnis { return when (val aktion = a.optString("aktion")) {
        "wecklicht_testen" -> Ergebnis(if (de.frank.jarvis.govee.GoveeLampe.sonnenaufgang(app, 1, "Test per Sprache")) "Das Wecklicht testet jetzt eine Minute Sonnenaufgang." else "Es läuft schon ein Wecklicht; erst abbrechen.", fehler = false)
        "wecklicht_abbrechen" -> { de.frank.jarvis.govee.GoveeLampe.rampeAbbrechen(app); Ergebnis("Wecklicht abgebrochen.") }
        "timer_schlummern" -> {
            if (de.frank.jarvis.timer.Timer.klingelt.value.isEmpty()) Ergebnis("Gerade klingelt kein Timer.", fehler = true)
            else { withContext(Dispatchers.Main) { de.frank.jarvis.timer.Timer.schlummern(app) }; Ergebnis("Timer schlummert.") }
        }
        "raumklima_jetzt_messen" -> Register.alle(app).filterIsInstance<SwitchbotFaehigkeit>().firstOrNull()?.abrufen(macJetzt = true)
            ?: Ergebnis("Raumklima ist nicht angebunden.", fehler = true)
        "zuhause_hier" -> Ergebnis(de.frank.jarvis.kaffee.Kaffeemaschine.zuhauseHierSetzen(app))
        "licht_farbplatz" -> {
            val platz = a.optInt("platz", 0).takeIf { it in 1..8 } ?: return Ergebnis("Welcher Farbplatz (1 bis 8)?", fehler = true)
            val rgb = de.frank.jarvis.licht.LedStreifen.farbe(a.optString("farbe")) ?: return Ergebnis("Die Farbe „${a.optString("farbe")}“ kenne ich nicht; nenne einen Farbnamen oder #RRGGBB.", fehler = true)
            de.frank.jarvis.licht.LedStreifen.platzSpeichern(app, platz - 1, rgb)
            Ergebnis("Farbplatz $platz am LED-Licht ist jetzt #$rgb.")
        }
        "mac_updates_pruefen", "mac_updates_unkritisch", "mac_updates_kritisch", "mac_update_einzeln", "mac_update_manuell", "cli_aufraeumen" -> {
            // Dieselben Wege wie die Knöpfe der Mac-Zentrale (Sperre gegen Doppelsenden, Meldung auf der Karte).
            val z = de.frank.jarvis.ui.MacUpdateZentrale
            val programm = a.optString("programm").trim()
            if (aktion in setOf("mac_update_einzeln", "mac_update_manuell") && programm.isEmpty()) return Ergebnis("Welches Programm?", fehler = true)
            val cli = aktion == "cli_aufraeumen"
            if ((if (cli) z.cliSendet.value else z.sendet.value) != null) return Ergebnis("Die Mac-Zentrale schickt gerade schon einen Auftrag; gleich noch einmal versuchen.", fehler = true)
            withContext(Dispatchers.Main) {
                when (aktion) {
                    "mac_updates_pruefen" -> z.senden(app, "pruefen")
                    "mac_updates_unkritisch" -> z.senden(app, "unkritisch")
                    "mac_updates_kritisch" -> z.senden(app, "kritisch")
                    "mac_update_einzeln" -> z.einzeln(app, programm)
                    "mac_update_manuell" -> z.manuell(app, programm, bestaetigt = true)
                    else -> z.cliSenden(app, "cli_aufraeumen")
                }
            }
            val fertig = withTimeoutOrNull(30_000) { (if (cli) z.cliSendet else z.sendet).first { it == null } } != null
            val meldung = (if (cli) z.cliMeldung else z.meldung).value
            Ergebnis(when {
                !fertig -> "Der Auftrag an den Mac ist unterwegs; den Stand zeigt die Mac-Zentrale auf dem Startbildschirm."
                meldung != null -> "Die Mac-Zentrale meldet: $meldung"
                else -> "Auftrag an den Mac angenommen. Den Stand zeigt die Mac-Zentrale auf dem Startbildschirm."
            })
        }
        else -> Ergebnis("Unbekannte Aktion „$aktion“.", fehler = true)
    } }

    private companion object {
        val ZIELE = listOf("start", "ablage", "tools", "aktivitaet", "einstellungen", "atem", "mentalitaet", "listen", "veraenderungen", "entscheidungen", "langzeitgedaechtnis", "langzeitgedaechtnis_eintraege", "gedaechtnis", "funktionen")
        val ZIEL_NAMEN = mapOf(
            "start" to "Gesprächsbildschirm", "ablage" to "Ablage", "tools" to "Tools", "aktivitaet" to "Logbuch (Aktivität)", "einstellungen" to "Einstellungen", "atem" to "Atemübungen",
            "mentalitaet" to "Mentalität", "listen" to "Listen", "veraenderungen" to "Veränderungen", "entscheidungen" to "Entscheidungen", "langzeitgedaechtnis" to "Langzeitgedächtnis", "langzeitgedaechtnis_eintraege" to "Langzeitgedächtnis → Einträge", "gedaechtnis" to "Live-Gedächtnis",
            "funktionen" to "Funktionsübersicht",
        )
        val EINSTELLUNGS_BEREICHE = linkedMapOf(
            "ui" to "UI", "jarvis" to "Jarvis", "tools" to "Eigene Tools", "meldungen" to "Benachrichtigungen", "stimme" to "Stimme", "alltag" to "Alltag und Timer",
            "biomarker" to "Biomarker", "konten" to "Konten und APIs", "guthaben" to "Guthaben", "kontingente" to "Kontingente", "archiv" to "Archiv", "system" to "System",
            "faehigkeiten" to "Fähigkeiten",
        )
        val NEBENHER = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    }
}
