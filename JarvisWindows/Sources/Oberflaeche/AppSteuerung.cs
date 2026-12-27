using System.ComponentModel;
using System.Collections.Specialized;
using System.Windows;
using System.Windows.Interop;

namespace JarvisWindows;

public enum Bereich { Start, Zentrale, Biomarker, Ablage, Listen, Langzeit, Tools, Cad, Gespraech, Einstellungen }

public static class BereichInfo
{
    extension(Bereich b)
    {
        public string Titel => b switch
        {
            Bereich.Start => "Start", Bereich.Zentrale => "Zentrale", Bereich.Biomarker => "Biomarker", Bereich.Ablage => "Ablage", Bereich.Listen => "Listen", Bereich.Langzeit => "Langzeitgedächtnis", Bereich.Tools => "Tools", Bereich.Cad => "Drucker-Skill", Bereich.Gespraech => "Gespräch", _ => "Einstellungen",
        };
        public string Symbol => b switch
        {
            Bereich.Start => "house.fill", Bereich.Zentrale => "sparkles", Bereich.Biomarker => "bolt.heart.fill", Bereich.Ablage => "tray.full.fill", Bereich.Listen => "checklist", Bereich.Langzeit => "brain.head.profile.fill", Bereich.Tools => "square.grid.2x2.fill", Bereich.Cad => "square.stack.3d.up.fill", Bereich.Gespraech => "bubble.left.and.text.bubble.right.fill", _ => "gearshape.fill",
        };
    }
}

/// <summary>Zentrale Steuerung: Navigation, Weckwort, globales Tastenkürzel, Sprachpille.</summary>
public sealed class AppSteuerung : Beobachtbar
{
    public static AppSteuerung Shared { get; } = new();

    private Bereich _bereich = Bereich.Start;
    public Bereich Bereich
    {
        get => _bereich;
        set
        {
            if (value == Bereich.Langzeit && _bereich != value) LangzeitStand.Shared.Zuruecksetzen();      // jedes Öffnen beginnt nach Aktualität
            if (!Setze(ref _bereich, value)) return;
            Log("oberflaeche", $"Bereich geöffnet: {value.Titel}", wo: "Seitenleiste");
            Anhang = null;
            Video = null;
        }
    }

    private Gespraech? _gespraech;
    public Gespraech? Gespraech
    {
        get => _gespraech;
        // Ein „Nachtrag:“ gehört zur Sitzung, in der er begonnen wurde: Im nächsten Gespräch bleibt nur der Text.
        set
        {
            if (ReferenceEquals(_gespraech, value)) return;
            if (_gespraech != null) { _gespraech.PropertyChanged -= GespraechGeaendert; _gespraech.Nachrichten.CollectionChanged -= GespraechGeaendert; }
            _gespraech = value;
            if (value != null) { value.PropertyChanged += GespraechGeaendert; value.Nachrichten.CollectionChanged += GespraechGeaendert; }
            Melde();
            Melde(nameof(GespraechInhalt));
            Melde(nameof(NachtragMoeglich));
            Anhang = null;
            Video = null;
            ProgrammierVorwahlSchliessen();
            if (NachtragAktiv) EingabeText = ProgrammierVorspann.OhneNachtrag(EingabeText);
            // Zurück in einem Gespräch mit zurückgelegtem Entwurf und leerem Feld: Er kommt wieder.
            ZurueckgelegtNachher();
        }
    }
    private void GespraechGeaendert(object? s, EventArgs e)
    {
        if (e is PropertyChangedEventArgs p && p.PropertyName is not (nameof(JarvisWindows.Gespraech.AuftragId) or nameof(JarvisWindows.Gespraech.Arbeitet))) return;
        Melde(nameof(GespraechInhalt));
        Melde(nameof(NachtragMoeglich));
    }
    /// <summary>Nur zum Beobachten: meldet, wenn sich im offenen Gespräch Nachrichtenzahl, Arbeitet oder AuftragId ändert.</summary>
    public int GespraechInhalt => _gespraech?.Nachrichten.Count ?? 0;

    private string _eingabeText = "";
    /// <summary>Der Text der Sprechblase, wie am Handy einer für alle Ansichten: Er überlebt jeden Ansichtswechsel, und die schwebenden Knöpfe können ihn bearbeiten.</summary>
    public string EingabeText
    {
        get => _eingabeText;
        set
        {
            if (!Setze(ref _eingabeText, value)) return;
            if (value.Length > 0) { GeleerterText = null; BlaseKompakt = false; }
            Melde(nameof(ProgrammiererAktiv));
            Melde(nameof(NachtragAktiv));
        }
    }
    private double _blaseHoehe = 96;
    /// <summary>Höhe der Blase samt Rand: Die schwebenden Knöpfe stehen direkt darüber.</summary>
    public double BlaseHoehe { get => _blaseHoehe; set => Setze(ref _blaseHoehe, value); }
    private bool _blaseKompakt = true;
    /// <summary>Eingeklappt zeigt die Blase nur ihre untere Zeile; mit Text bleibt sie immer offen.</summary>
    public bool BlaseKompakt { get => _blaseKompakt; set { if (Setze(ref _blaseKompakt, value) && !value) GehirnNetz.Vorwaermen(); } }
    private int _blaseFokus;
    /// <summary>Zählt hoch, wenn die Blase den Fokus bekommen soll.</summary>
    public int BlaseFokus { get => _blaseFokus; set => Setze(ref _blaseFokus, value); }
    private string? _geleerterText;
    /// <summary>Was der Papierkorb der Blase zuletzt geleert hat, für „Rückgängig“.</summary>
    public string? GeleerterText { get => _geleerterText; set => Setze(ref _geleerterText, value); }
    private byte[]? _anhang;
    /// <summary>Das Bild für die nächste Frage (`@State anhang` von Start und Chat). Liegt hier, damit es den Neubau beim Wechsel Hell/Dunkel überlebt; ein Wechsel von Bereich oder Gespräch verwirft es wie die Mac-Ansichten.</summary>
    public byte[]? Anhang { get => _anhang; set => Setze(ref _anhang, value); }
    private VideoVerweis? _video;
    /// <summary>Das Video für die nächste Frage (Plus → „Video“, Handy 1.8.1061): nur ein Verweis auf die Datei, sie wird nicht kopiert.</summary>
    public VideoVerweis? Video { get => _video; set { if (Setze(ref _video, value)) VideoVorschau = null; } }
    private byte[]? _videoVorschau;
    /// <summary>Vorschaubild der Videokachel (null, solange es lädt oder wenn es nicht geht).</summary>
    public byte[]? VideoVorschau { get => _videoVorschau; private set => Setze(ref _videoVorschau, value); }
    private string? _anhangFehler;
    /// <summary>Ein Anhang ließ sich nicht übernehmen (etwa ein Videoformat, das Windows nicht dekodiert): die Blase zeigt es an.</summary>
    public string? AnhangFehler { get => _anhangFehler; set => Setze(ref _anhangFehler, value); }

    /// <summary>Entwerfen im Drucker-Skill nur mit GPT-6.3 Astra (Handy `astraFuerCad`): Modellwahl umstellen, Hinweis im offenen Gespräch; ohne ChatGPT-Anmeldung
    /// eine Meldung und nichts starten.</summary>
    public async Task<bool> AstraFuerCad()
    {
        if (!await CodexAnmeldung.Shared.Angemeldet())
        {
            Dialog.Zeige("Drucker-Skill", "Die Auswertung mit Astra im Drucker-Skill läuft nur über die ChatGPT-Anmeldung. Bitte zuerst mit ChatGPT verbinden.", new DialogKnopf("OK"));
            return false;
        }
        if (!JarvisAgent.AstraEinstellen()) return true;
        if (Gespraech is { Arbeitet: false } g && g.Nachrichten.Count > 0)
        {
            g.Nachrichten.Add(new Nachricht(Rolle.Hinweis, AstraPflicht.HINWEIS));
            g.Speichern();
        }
        else Dialog.Zeige("Drucker-Skill", AstraPflicht.HINWEIS, new DialogKnopf("OK"));
        return true;
    }

    /// <summary>Übergabe aus dem Drucker-Skill: wie der Reparaturauftrag ein neues Gespräch mit dem vorbereiteten Programmierauftrag in der Blase
    /// (Frank ergänzt, was geändert werden soll, und sendet selbst). Die Dateien liegen in der Ablage; der Text nennt Titel und Ordner.</summary>
    public void CadAnProgrammierer(string text)
    {
        FehlerAuftragEinsetzen(ProgrammierVorspann.MitAuftrag(text), zeigen: true);
        Log("oberflaeche", "Übergabe aus dem Drucker-Skill vorbereitet", wo: "Drucker-Skill");
    }

    /// <summary>Hängt ein Video an: prüft gleich, ob Windows es öffnen und dekodieren kann, und meldet es sonst sofort.</summary>
    public async Task VideoAnhaengen(string pfad)
    {
        AnhangFehler = null;
        try
        {
            var v = await VideoVerweis.Anhaengen(pfad);
            Video = v;
            var bild = await VideoQuelle.Vorschau(v.Pfad, v.Info, 280);
            if (ReferenceEquals(Video, v)) VideoVorschau = bild;
        }
        catch (VideoFehler f) { AnhangFehler = f.Message; }
        catch (Exception ex)
        {
            Log("fehler", "Video ließ sich nicht anhängen", wo: "Eingabeblase", fehler: ex.Message, ursache: ex);
            AnhangFehler = "Das Video lässt sich nicht öffnen (Datei nicht mehr erreichbar oder Format unbekannt).";
        }
    }
    /// <summary>Vorformulierter Text für die Blase (Prompt senden, in neuem Gespräch fortsetzen). Schon Getipptes bleibt dahinter stehen.</summary>
    public string Entwurf
    {
        get => EingabeText;
        set { EingabeText = AufgabenText.Verbinde(value, EingabeText); if (value.Length > 0) BlaseFokus += 1; }
    }
    private PromptEintrag? _promptBearbeiten;
    /// <summary>Der Prompt, der gerade im Vollbild bearbeitet wird.</summary>
    public PromptEintrag? PromptBearbeiten { get => _promptBearbeiten; set => Setze(ref _promptBearbeiten, value); }
    private string _promptEntwurf = "";
    /// <summary>Der noch nicht gespeicherte neue Prompt: Er überlebt das Vollbild und den Wechsel des Bereichs.</summary>
    public string PromptEntwurf { get => _promptEntwurf; set => Setze(ref _promptEntwurf, value); }
    private PromptEintrag? _promptLoeschenFrage;
    /// <summary>Der eben gesendete Prompt, solange die Frage offen ist, ob er aus der Ablage weg soll.</summary>
    public PromptEintrag? PromptLoeschenFrage { get => _promptLoeschenFrage; set => Setze(ref _promptLoeschenFrage, value); }
    private string? _promptLoeschenFehler;
    public string? PromptLoeschenFehler { get => _promptLoeschenFehler; set => Setze(ref _promptLoeschenFehler, value); }
    private bool _handyVerbunden;
    public bool HandyVerbunden { get => _handyVerbunden; set => Setze(ref _handyVerbunden, value); }
    private string _handyVersion = "";
    public string HandyVersion { get => _handyVersion; set => Setze(ref _handyVersion, value); }
    private bool kuerzelAn;
    private bool kuerzelUhrLaeuft;
    private readonly HashSet<int> kuerzelDa = new();
    private string? _kuerzelFehler;
    /// <summary>Text, wenn ein globales Kürzel von einem anderen Programm belegt ist; die App versucht es jede Minute neu.</summary>
    public string? KuerzelFehler { get => _kuerzelFehler; private set => Setze(ref _kuerzelFehler, value); }
    private bool _appVorn = true;
    /// <summary>Jarvis ist die vordere App. Danach richten sich die Animationen: Im Hintergrund rechnen sie nicht.</summary>
    public bool AppVorn { get => _appVorn; private set { if (Setze(ref _appVorn, value)) Takt.Abgleichen(); } }
    private readonly SprachPille pille = new();
    /// <summary>Laufende Fragen aus der Eingabeblase, zum Abbrechen.</summary>
    private readonly Dictionary<int, (Guid Gespraech, CancellationTokenSource Abbruch)> fragen = new();
    private int fragenNummer;

    public void Hochfahren()
    {
        DesignStand.Shared.Starten();
        VorderApp.Beobachten();
        TresorSperre.Shared.Beobachten();
        SprachSchleife.Shared.PropertyChanged += (_, e) => { if (e.PropertyName is nameof(SprachSchleife.Zustand) or null) Melde(nameof(Fragen)); };
        Weckwort.Shared.BeiErkennung = () => Haupt.Post(WeckwortErkannt);
        if (Einstellungen.Shared.WeckwortAn) Weckwort.Shared.Starten();
        // Das erste Kürzel soll nicht auf das Laden des Modells warten.
        else if (Einstellungen.Shared.Transkription == "parakeet") ParakeetLocalClient.Shared.Preload();
        if (Einstellungen.Shared.GlobalesKuerzel) KuerzelRegistrieren();
        AgentenKanal.Shared.Starten();
        // Angeklickte, noch nicht eingesetzte Reparaturaufträge (Jarvis wurde beim Warten beendet): weiter vorbereiten, sobald es still ist.
        FehlerAuftraegeNachholen();
        Ui.Starte(async () =>
        {
            while (true)
            {
                // Frisch im Hintergrund: Die Liste ist warm und der Stand stimmt, wenn Frank fragt.
                var liste = await McpKlient.Shared.Werkzeuge(frisch: true);
                HandyVerbunden = liste.Count > 0;
                HandyVersion = await McpKlient.Shared.ServerVersion();
                var unsicher = await McpKlient.Shared.Unsicher();
                await Task.Delay(TimeSpan.FromSeconds(HandyVerbunden && !unsicher ? 300 : 30));
            }
        });
        // Das Live-Gedächtnis liegt immer bereit: Eine neue Frage wartet nicht darauf, auch nicht nach langer Ruhe.
        Ui.Starte(async () =>
        {
            while (true)
            {
                if (await McpKlient.Shared.Verbunden()) await McpKlient.Shared.KontextVorladen();
                await Task.Delay(TimeSpan.FromMinutes(4));
            }
        });
        // Solarbatterie im eingestellten Takt (0 = nur Start und Knopf), nie während eines Sprachgesprächs.
        Ui.Starte(async () =>
        {
            var zuletzt = DateTime.Now;
            while (true)
            {
                // Jede Minute nachsehen: Ein geänderter Takt gilt sofort, nicht erst nach Ablauf des alten.
                await Task.Delay(TimeSpan.FromMinutes(1));
                var m = Einstellungen.Shared.SolarTaktMinuten;
                if (m <= 0 || (DateTime.Now - zuletzt).TotalMinutes < m - 0.1) continue;
                if (SprachSchleife.Shared.Zustand != SprachZustand.Aus || !HandyVerbunden) continue;
                zuletzt = DateTime.Now;
                await SolarDaten.Shared.Lesen();
            }
        });
        // Guthaben wie am Handy alle 15 Minuten, nicht während Live und nicht, solange weder Handy noch eigene Console-Anmeldung es liefern können.
        Ui.Starte(async () => { if (await ConsoleSitzung.AltbestandUebernehmen()) await Guthaben.Shared.Laden(frisch: true); });
        Ui.Starte(async () =>
        {
            while (true)
            {
                var spricht = SprachSchleife.Shared.Zustand != SprachZustand.Aus;
                if (spricht) Guthaben.Shared.LetztesGespraech = DateTime.Now;
                if (!(HandyVerbunden || ConsoleSitzung.Angemeldet) || spricht) { await Task.Delay(TimeSpan.FromSeconds(30)); continue; }
                await Guthaben.Shared.Laden(hintergrund: true);
                // Wurde Google zurückgestellt (niemand am Rechner), holt die nächste Eingabe oder das Ende des nächsten Gesprächs es binnen 30 Sekunden nach.
                for (var i = 0; i < 30; i++)
                {
                    await Task.Delay(TimeSpan.FromSeconds(30));
                    if (SprachSchleife.Shared.Zustand != SprachZustand.Aus) Guthaben.Shared.LetztesGespraech = DateTime.Now;
                    if (Guthaben.Shared.GoogleVerschoben && !Guthaben.Shared.Unbeobachtet) break;
                }
            }
        });
    }

    private string? _projekt;
    /// <summary>Offenes Projekt in der Leiste.</summary>
    public string? Projekt { get => _projekt; set => Setze(ref _projekt, value); }

    /// <summary>imProjekt = aus der Projektleiste („Neues Gespräch im Projekt“); alles andere beginnt auf dem Startbildschirm.</summary>
    public void NeuesGespraech(bool imProjekt = false)
    {
        if (!imProjekt) { StartOeffnen(spracheBeenden: false); return; }
        // Ein offener Entwurf bleibt: Mehrmaliges Drücken legt nichts an.
        var g = EntwurfOderNeu();
        g.Projekt = Projekt;
        Gespraech = g;
        Bereich = Bereich.Gespraech;
    }

    /// <summary>„Start“: neues Gespräch mit offener Blase. Angelegt wird es erst mit der ersten Nachricht, leere Gespräche gibt es also nicht.</summary>
    public void StartOeffnen(bool spracheBeenden = true)
    {
        _ = McpKlient.Shared.KontextVorladen();
        if (spracheBeenden && SprachSchleife.Shared.Zustand != SprachZustand.Aus) SprachSchleife.Shared.Beenden();
        Gespraech = null;
        Bereich = Bereich.Start;
        BlaseKompakt = false;
        BlaseFokus += 1;
        // Auch wenn schon kein Gespräch offen war: Ein für den Startbildschirm zurückgelegter Entwurf kommt zurück.
        ZurueckgelegtNachher();
    }

    /// <summary>„Neue Session“ der schwebenden Knöpfe, wie am Handy: leeres Gespräch, die Blase klappt ohne Text ein.</summary>
    public void NeueSession()
    {
        ProgrammierVorwahlSchliessen();
        StartOeffnen();
        BlaseKompakt = true;
    }

    // MARK: Reparaturauftrag aus einer Fehlermeldung (wie AppViewModel.fehlerAuftragOeffnen am Handy)

    /// <summary>Eingabe (samt Bild), die vor einem Reparaturauftrag im Feld stand, mit ihrem Gespräch (Sitzung null = Startbildschirm, neues
    /// Gespräch). Sie kommt zurück, sobald Frank wieder in diesem Gespräch ist und das Feld leer ist (nach Senden oder Verwerfen des
    /// Auftrags); jüngste zuerst.</summary>
    private sealed record Zurueckgelegt(Guid? Sitzung, string Text, byte[]? Bild);
    private readonly List<Zurueckgelegt> zurueckgelegt = new();
    /// <summary>Während des Einsetzens: Der Wechsel ins neue Gespräch holt dabei nichts Zurückgelegtes zurück.</summary>
    private bool fehlerAuftragSetzt;
    /// <summary>Die Abarbeitung der angeklickten Aufträge läuft (auch während sie wartet, bis es still ist).</summary>
    private bool fehlerAuftragLaeuft;
    /// <summary>Mindestens einer der wartenden Aufträge kam von einem Klick: Beim Einsetzen kommt das Fenster nach vorn (nach einem Neustart nicht).</summary>
    private bool fehlerAuftragZeigen;
    /// <summary>Angeklickte, noch nicht eingesetzte Reparaturaufträge, älteste zuerst: übersteht einen Neustart von Jarvis.</summary>
    private static readonly string FehlerAuftragWartendDatei = Path.Combine(Pfade.Unterstuetzung, "fehler-auftraege-wartend.json");
    private const int FehlerAuftragHoechstens = 40;
    private readonly List<WartenderAuftrag> wartendeAuftraege = new();
    private static readonly TimeSpan FehlerAuftragHoechstensAlt = TimeSpan.FromDays(1);

    /// <summary>
    /// Klick auf eine Fehlermeldung: neues Gespräch, Eingabeblase mit Einstieg Opus 5.6 und dem Auftrag darunter. Nichts wird gesendet.
    /// Läuft gerade eine Aufnahme, ihre Mitschrift, ein Sprachgespräch oder ein Vorlesen, wartet die Vorbereitung ohne jeden Eingriff, bis
    /// es still ist, auch über einen Neustart hinweg; mehrere Klicks werden der Reihe nach eingesetzt, der letzte steht danach im Feld.
    /// </summary>
    public void FehlerAuftragOeffnen(string auftrag) => Haupt.Post(() =>
    {
        if (auftrag.Trim().Length == 0) return;
        // Im Speicher zuerst, die Datei sichert nur für einen Neustart: Scheitert das Sichern, geht der Klick trotzdem nicht verloren.
        wartendeAuftraege.Add(new WartenderAuftrag(auftrag, DateTime.UtcNow));
        FehlerAuftraegeWartendSichern(wartendeAuftraege);
        if (!FehlerAuftragFrei())
        {
            Log("oberflaeche", "Reparaturauftrag wartet", ergebnis: "Aufnahme, Sprachgespräch oder Vorlesen läuft");
            FehlerSymbol.Hinweis("Jarvis-Fehler: Reparaturauftrag wartet, bis es still ist");
            // Ein Sprachgespräch richtet seine Stillezeit danach, ob Jarvis vorn ist: das Fenster dann erst holen, wenn es still ist.
            if (SprachSchleife.Shared.Zustand == SprachZustand.Aus) FensterZeigen();
        }
        FehlerAuftragAbarbeiten(zeigen: true);
    });

    /// <summary>Beim Start: Aufträge, die vor dem Beenden noch auf Stille warteten, weiter vorbereiten, ohne das Fenster nach vorn zu holen.</summary>
    private void FehlerAuftraegeNachholen()
    {
        wartendeAuftraege.InsertRange(0, FehlerAuftraegeLaden().Where(a => !wartendeAuftraege.Any(w => w.Text == a.Text)).ToList());
        if (wartendeAuftraege.Count > 0) FehlerAuftragAbarbeiten(zeigen: false);
    }

    /// <summary>Setzt alle angeklickten Aufträge der Reihe nach ein, sobald es still ist; der zuletzt angeklickte steht danach im Feld, frühere sind zurückgelegt.</summary>
    private void FehlerAuftragAbarbeiten(bool zeigen)
    {
        if (zeigen) fehlerAuftragZeigen = true;
        if (fehlerAuftragLaeuft) return;
        fehlerAuftragLaeuft = true;
        Ui.Starte(async () =>
        {
            try
            {
                while (true)
                {
                    while (!FehlerAuftragFrei()) await Task.Delay(500);
                    var wartend = wartendeAuftraege;
                    if (wartend.Count == 0) break;
                    var auftrag = wartend[0].Text;
                    // Erst austragen, dann einsetzen: Scheitert das Einsetzen, kommt derselbe Auftrag nicht in einer Schleife immer wieder,
                    // und die übrigen werden trotzdem vorbereitet.
                    wartend.RemoveAt(0);
                    FehlerAuftraegeWartendSichern(wartend);
                    try { FehlerAuftragEinsetzen(auftrag, fehlerAuftragZeigen); }
                    catch (Exception ex) { Log("oberflaeche", "Reparaturauftrag nicht vorbereitet", fehler: ex.Message); }
                }
            }
            finally
            {
                fehlerAuftragLaeuft = false;
                fehlerAuftragZeigen = false;
                FehlerSymbol.Hinweis("Jarvis-Fehler");
                // Wartete die Abarbeitung, während Frank ein leeres Feld in einem Gespräch mit Zurückgelegtem hatte: jetzt nachsehen.
                if (zurueckgelegt.Count > 0) Ui.Spaeter(ZurueckgelegtPruefen);
            }
        });
    }

    /// <summary>Still genug zum Wechsel: keine Aufnahme, keine Mitschrift, kein Sprachgespräch, kein Vorlesen.</summary>
    private static bool FehlerAuftragFrei()
        => SprachSchleife.Shared.Zustand == SprachZustand.Aus && !Diktat.Shared.Aktiv && !Diktat.Shared.SchreibtMit && !Stimme.Shared.Spricht;

    private void FehlerAuftragEinsetzen(string auftrag, bool zeigen)
    {
        // Erst jetzt, nicht schon beim Klick: Fenster nach vorn, Startbildschirm.
        if (zeigen) FensterZeigen();
        // Vorhandene Eingabe geht nie verloren, auch kein früherer Reparaturauftrag: zurücklegen, mit ihrem Gespräch.
        var zurueck = EingabeText.Trim().Length > 0 || Anhang != null;
        // Ein leeres, nie gespeichertes Gespräch ist nach dem Wechsel nicht mehr erreichbar: Sein Entwurf gehört zum Startbildschirm.
        if (zurueck) zurueckgelegt.Add(new Zurueckgelegt(Erreichbar(Gespraech) ? Gespraech!.Id : null, EingabeText, Anhang));
        fehlerAuftragSetzt = true;
        try
        {
            ProgrammierVorwahlSchliessen();
            Anhang = null;
            Video = null;
            EingabeText = "";
            // Neues, leeres Gespräch: Der Auftrag wird ein neuer Programmierauftrag, nie ein Nachtrag zu einer offenen Sitzung.
            StartOeffnen(spracheBeenden: false);
            EingabeText = auftrag;
        }
        finally { fehlerAuftragSetzt = false; }
        ZurBlase();
        Log("oberflaeche", "Reparaturauftrag vorbereitet", ergebnis: auftrag.Split('\n').Skip(1).FirstOrDefault()?.Schnitt(160)
            + (zurueck ? " | Dein bisheriger Entwurf ist zurückgelegt. Er kommt zurück, sobald du wieder in seinem Gespräch bist und das Feld leer ist." : ""));
    }

    /// <summary>Gespeichertes Gespräch mit Nachrichten, das Frank wieder öffnen kann.</summary>
    private static bool Erreichbar(Gespraech? g) => g != null && g.Nachrichten.Count > 0 && GespraechsSpeicher.Shared.Alle.Contains(g);

    /// <summary>Nach Senden und beim Wechsel in ein Gespräch (nicht bei jedem Leeren des Felds, damit Rückgängig des Papierkorbs und Tippen
    /// unberührt bleiben): Ist das Feld leer, kommt der jüngste hier zurückgelegte Entwurf samt Bild zurück. Entwürfe eines inzwischen
    /// gelöschten Gesprächs gehören zum Startbildschirm.</summary>
    private void ZurueckgelegtPruefen() => ZurueckgelegtPruefen(vomStart: false);

    /// <summary>vomStart: gerade vom Startbildschirm gesendet (etwa der Reparaturauftrag): Dessen Entwurf kommt gleich hier zurück, statt
    /// nur im Speicher zu warten, bis Frank wieder auf „Start“ geht.</summary>
    private void ZurueckgelegtPruefen(bool vomStart)
    {
        // Ein Bild in der Blase gehört nie zu einem fremden Text; ein geleerter Text behält sein „Rückgängig“.
        if (fehlerAuftragSetzt || fehlerAuftragLaeuft || EingabeText.Length > 0 || Anhang != null || GeleerterText != null
            || Diktat.Shared.Aktiv || Diktat.Shared.SchreibtMit) return;
        var sitzung = vomStart ? null : Gespraech?.Id;
        bool Hier(Zurueckgelegt z) => z.Sitzung == sitzung || (sitzung == null && z.Sitzung is { } id && !GespraechsSpeicher.Shared.Alle.Any(g => g.Id == id));
        var i = zurueckgelegt.FindLastIndex(Hier);
        if (i < 0) return;
        var z = zurueckgelegt[i];
        zurueckgelegt.RemoveAt(i);
        EingabeText = z.Text;
        if (z.Bild != null) Anhang = z.Bild;
        Log("oberflaeche", "Zurückgelegter Entwurf wieder da", ergebnis: "Dein zurückgelegter Entwurf ist wieder da.");
    }

    /// <summary>Nach dem Senden aus der Blase: Ein hier zurückgelegter Entwurf kommt zurück (verschoben, damit der Aufrufer erst fertig wird).</summary>
    private void ZurueckgelegtNachher(bool vomStart = false)
    {
        if (zurueckgelegt.Count > 0 && !fehlerAuftragSetzt) Ui.Spaeter(() => ZurueckgelegtPruefen(vomStart));
    }

    /// <summary>Ein angeklickter, noch nicht eingesetzter Auftrag mit dem Zeitpunkt des Klicks.</summary>
    private sealed record WartenderAuftrag(string Text, DateTime Zeit);

    /// <summary>Die wartenden Aufträge, älteste zuerst. Die Datei ist per DPAPI versiegelt (nur dieses Benutzerkonto), und es zählen nur
    /// Aufträge mit dem Einstieg des Reparaturauftrags aus den letzten 24 Stunden: Ein alter oder fremder Text erscheint so nie im Feld.</summary>
    private static List<WartenderAuftrag> FehlerAuftraegeLaden()
    {
        try
        {
            if (!File.Exists(FehlerAuftragWartendDatei)) return new();
            var o = JSON.Objekt(Tresor.Oeffnen(File.ReadAllBytes(FehlerAuftragWartendDatei)));
            var grenze = DateTime.UtcNow - FehlerAuftragHoechstensAlt;
            return (o?.Objekte("auftraege") ?? new())
                .Select(a => (Text: a.Text("text"), Zeit: a.Ganz("zeit")))
                .Where(a => a.Text is { Length: > 0 } t && ProgrammierVorspann.HatAuftrag(t) && t.Contains(FehlerAuftrag.DatenBeginn, StringComparison.Ordinal) && a.Zeit is { } z
                    && DateTimeOffset.FromUnixTimeMilliseconds(z).UtcDateTime is var zeit && zeit > grenze && zeit <= DateTime.UtcNow.AddMinutes(5))
                .Select(a => new WartenderAuftrag(a.Text!, DateTimeOffset.FromUnixTimeMilliseconds(a.Zeit!.Value).UtcDateTime))
                .TakeLast(FehlerAuftragHoechstens).ToList();
        }
        catch (Exception ex) { System.Diagnostics.Debug.WriteLine("Reparaturaufträge nicht lesbar: " + ex.Message); return new(); }
    }

    private static void FehlerAuftraegeWartendSichern(List<WartenderAuftrag> liste)
    {
        try
        {
            if (liste.Count == 0) { File.Delete(FehlerAuftragWartendDatei); return; }
            var o = new JSONObjekt
            {
                ["auftraege"] = liste.TakeLast(FehlerAuftragHoechstens).Select(a => (object?)new JSONObjekt
                {
                    ["text"] = a.Text, ["zeit"] = new DateTimeOffset(a.Zeit).ToUnixTimeMilliseconds(),
                }).ToList(),
            };
            File.WriteAllBytes(FehlerAuftragWartendDatei + ".teil", Tresor.Versiegeln(System.Text.Encoding.UTF8.GetBytes(JSON.Text(o))));
            File.Move(FehlerAuftragWartendDatei + ".teil", FehlerAuftragWartendDatei, true);
        }
        catch (Exception ex) { Log("oberflaeche", "Wartende Reparaturaufträge nicht gesichert (gelten bis zum Beenden)", fehler: ex.Message); }
    }

    // MARK: Programmierung und Nachtrag (Bedienlogik wie ProgrammierSchweber und AppViewModel am Handy)

    public bool ProgrammiererAktiv => ProgrammierVorspann.HatAuftrag(EingabeText);
    private bool _programmierVorwahlOffen;
    public bool ProgrammierVorwahlOffen { get => _programmierVorwahlOffen; set => Setze(ref _programmierVorwahlOffen, value); }
    private CancellationTokenSource? vorwahlFrist;
    public bool NachtragAktiv => ProgrammierVorspann.HatNachtrag(EingabeText);
    public bool NachtragMoeglich => Gespraech?.AuftragId != null;

    private void ZurBlase()
    {
        BlaseKompakt = false;
        BlaseFokus += 1;
    }

    /// <summary>Setzt den Vorspann vor den Text; ein zweiter Klick nimmt genau ihn wieder heraus. Ein „Nachtrag:“ vorn weicht ihm.</summary>
    public void ProgrammierVorwahlSchliessen()
    {
        vorwahlFrist?.Cancel();
        ProgrammierVorwahlOffen = false;
    }

    public void ProgrammiererUmschalten()
    {
        vorwahlFrist?.Cancel();
        if (ProgrammiererAktiv) { ProgrammierVorwahlOffen = false; EingabeText = ProgrammierVorspann.OhneAuftrag(EingabeText); return; }
        ProgrammierVorwahlOffen = !ProgrammierVorwahlOffen;
        // Vergessene Modellwahl schließt sich wie am Handy nach einer Minute.
        if (ProgrammierVorwahlOffen)
        {
            var frist = vorwahlFrist = new CancellationTokenSource();
            Ui.Starte(async () =>
            {
                await Task.Delay(TimeSpan.FromSeconds(60), frist.Token);
                ProgrammierVorwahlOffen = false;
            });
        }
    }

    /// <summary>Knopf der Modellwahl: setzt den Einstieg mit diesem Modell vor den Text; gesendet wird erst von Frank.</summary>
    public void ProgrammierVorwahl(ProgrammierVorspann.Modell modell)
    {
        ProgrammierVorwahlSchliessen();
        EingabeText = ProgrammierVorspann.MitAuftrag(ProgrammierVorspann.OhneAuftrag(ProgrammierVorspann.OhneNachtrag(EingabeText)), vorspann: modell.Vorspann);
        ZurBlase();
    }

    public void NachtragUmschalten()
    {
        if (!NachtragMoeglich) return;
        ProgrammierVorwahlSchliessen();
        if (NachtragAktiv) { EingabeText = ProgrammierVorspann.OhneNachtrag(EingabeText); return; }
        EingabeText = ProgrammierVorspann.MitNachtrag(ProgrammierVorspann.OhneAuftrag(EingabeText));
        ZurBlase();
    }

    /// <summary>„Nachtrag:“ vorn: Der Text geht ohne das Gesprächsmodell des Laptops in genau die Sitzung dieses Gesprächs; das Handy bereitet ihn vorher
    /// mit der KI auf (ab Jarvis 1.8.1003, mit eigenem Zeitlimit). Ging sicher nichts raus (auch bei einer Rückfrage der Aufbereitung) und das Gespräch
    /// ist noch offen, kommt er zum erneuten Senden in die Blase zurück. Nachtrag und Antwort bleiben im Gespräch stehen, damit die Antwort ihren Bezug behält.</summary>
    /// <summary>Anfang der Antwort, wenn die Wiederholungssperre des Handys denselben Aufruf abfängt (McpServer.kt).</summary>
    private const string WiederholungErkannt = "WIEDERHOLUNG ERKANNT";

    public void NachtragSenden(Gespraech g, string id, string text)
    {
        var roh = EingabeText;
        EingabeText = "";
        BlaseKompakt = true;
        var gesendet = new Nachricht(Rolle.Frank, $"{ProgrammierVorspann.Nachtrag} {text}");
        var antwortFeld = new Nachricht(Rolle.Jarvis, "", laeuft: true);
        g.Nachrichten.Add(gesendet);
        g.Nachrichten.Add(antwortFeld);
        g.Speichern();
        Ui.Starte(async () =>
        {
            var (r, struktur, offen) = await McpKlient.Shared.RufeMitStruktur("programmier_nachtrag",
                new JSONObjekt { ["auftrag_id"] = id, ["text"] = text, ["franks_worte"] = $"Nachtrag in die gleiche Session {id}" });
            Log("gespraech", "Nachtrag per Knopf", wo: "Schwebeknöpfe", fehler: r.Fehler ? r.Text : null);
            var rueckfrage = (struktur?.Text("rueckfrage") ?? "").Trim();
            // Fehler, aber am Handy gespeichert: Jarvis schickt ihn von selbst nach, er gilt als gesendet.
            var nachgeschickt = r.Fehler && struktur?.Wahr("gespeichert") == true;
            // Nichts Neues gesendet: Die Sitzung hat genau diesen Nachtrag schon (Handy ab 1.8.1005, Feld doppelt; der Text nennt Nummer und Stand)
            // oder die Wiederholungssperre des Handys fing denselben Aufruf ab (Text des ersten Aufrufs, ohne Feld).
            var wiederholt = r.Text.StartsWith(WiederholungErkannt, StringComparison.Ordinal);
            var doppelt = !r.Fehler && (struktur?.Wahr("doppelt") == true || wiederholt);
            // Die Rückfrage der Aufbereitung richtet sich an Frank (wie am Handy), nicht der Text ans Modell.
            var antwort = rueckfrage.Length > 0
                ? $"❓ Vor der Übergabe des Nachtrags: {rueckfrage}\n\nErgänze den Nachtrag im Eingabefeld und sende ihn erneut."
                : offen
                    ? "Ob der Nachtrag angekommen ist, ist offen: Das Handy hat nicht rechtzeitig geantwortet, während es ihn aufbereitet und sendet. Bitte erst im Gespräch der Session am Handy nachsehen, bevor du ihn erneut sendest."
                    : doppelt && wiederholt
                        ? "Diesen Nachtrag hat die Sitzung schon, nichts wurde doppelt gesendet."
                        : McpKlient.OhneKontextHinweis(r.Text).Trim();
            if (g.Nachrichten.Contains(antwortFeld))
            {
                antwortFeld.Text = antwort.Length == 0 ? (r.Fehler ? "Der Nachtrag ging nicht raus." : "Nachtrag übergeben.") : antwort;
                antwortFeld.Laeuft = false;
            }
            if (r.Fehler && !offen && !nachgeschickt)
            {
                // Sicher nichts gesendet: Noch im selben Gespräch und die Blase ist frei, dann zum erneuten Senden zurück; sonst bleibt der Text im Gespräch stehen.
                if (ReferenceEquals(Gespraech, g) && EingabeText.Length == 0) EingabeText = roh;
            }
            else if (!offen && !(doppelt && g.GesendeteNachtraege.Contains(text)))
            {
                // Der Verlauf ans Modell darf hier nicht wachsen, er könnte gerade zwischen tool_use und tool_result stehen: Die nächste Frage bringt den Nachtrag mit.
                // Ein Doppel nur dann nicht, wenn er schon zur Meldung ansteht: Kam der erste Versuch offen oder von woanders, erfährt das Modell sonst nie davon.
                g.GesendeteNachtraege.Add(text);
            }
            g.Speichern();
        });
    }

    private Gespraech EntwurfOderNeu()
    {
        _ = McpKlient.Shared.KontextVorladen();
        if (Gespraech is { } g && g.Nachrichten.Count == 0 && !g.Arbeitet) return g;
        return GespraechsSpeicher.Shared.Neu();
    }

    /// <summary>Ja auf die Frage nach dem Senden: löscht nur den Eintrag der Ablage, der Text in der Eingabe bleibt.</summary>
    public void GesendetenPromptLoeschen(PromptEintrag p)
    {
        Ui.Starte(async () =>
        {
            // Über die feste Kennung und nur bei unverändertem Text: Eine inzwischen geänderte Fassung bleibt stehen.
            var r = await AblageAbgleich.Shared.Werkzeug("prompt_speichern", new JSONObjekt { ["aktion"] = "loeschen", ["nummer"] = p.Nummer, ["erstellt"] = p.Erstellt, ["text"] = p.Text });
            if (r is { Fehler: true }) { PromptLoeschenFehler = r.Text; return; }
            Log("ablage", "Gesendeten Prompt gelöscht", wo: "Ablage/Prompts");
        });
    }

    public void Oeffne(Gespraech g)
    {
        Gespraech = g;
        Bereich = Bereich.Gespraech;
    }

    /// <summary>Nur zum Beobachten: meldet, wenn eine Frage beginnt oder endet oder sich das Sprachgespräch ändert (Abbrechbar neu prüfen).</summary>
    public int Fragen => fragen.Count;

    /// <summary>Der Agentenkanal hat einen Lauf begonnen oder beendet: Der Stopp-Knopf prüft neu.</summary>
    public void AbbruchStandGeaendert() => Melde(nameof(Fragen));

    /// <summary>Text an Jarvis schicken (aus Zentrale, Menüleiste oder Chat).</summary>
    public void Sende(string text, bool gesprochen = false, byte[]? bild = null, VideoVerweis? video = null)
    {
        ProgrammierVorwahlSchliessen();
        var t = text.Trim();
        if (t.Length == 0 && bild == null && video == null) return;
        Log("gespraech", "Frage an Jarvis: " + t.Schnitt(500), wo: gesprochen ? "Sprache" : "Texteingabe");
        var vomStart = Gespraech == null;
        var g = Gespraech ?? GespraechsSpeicher.Shared.Neu();
        Gespraech = g;
        Bereich = Bereich.Gespraech;
        fragenNummer += 1;
        var nr = fragenNummer;
        var abbruch = new CancellationTokenSource();
        fragen[nr] = (g.Id, abbruch);
        Melde(nameof(Fragen));
        // Gesendet (etwa ein Reparaturauftrag vom Startbildschirm): Ein dort zurückgelegter Entwurf kommt gleich ins leere Feld zurück.
        ZurueckgelegtNachher(vomStart);
        Ui.Starte(async () =>
        {
            try
            {
                // Gesprochene Fragen klingen satzweise, während das Modell noch schreibt.
                var strom = gesprochen && Einstellungen.Shared.Vorlesen ? Stimme.Shared.Strom() : null;
                string antwort;
                try { antwort = await JarvisAgent.Shared.Frage(t.Length == 0 ? (video != null ? JarvisAgent.VideoPlatzhalter : JarvisAgent.AnhangPlatzhalter) : t, g, gesprochen: gesprochen, bild: bild, onText: strom == null ? null : strom.Text, ct: abbruch.Token, video: video); }
                catch { strom?.Abbrechen(); throw; }
                fragen.Remove(nr);
                Melde(nameof(Fragen));
                if (strom != null)
                {
                    if (abbruch.IsCancellationRequested) strom.Abbrechen();
                    else await strom.Ende(antwort);
                }
            }
            finally
            {
                if (fragen.Remove(nr)) Melde(nameof(Fragen));
            }
        });
    }

    /// <summary>Stopp-Knopf wie am Handy: solange Jarvis in diesem Gespräch an einer Frage aus der Blase arbeitet oder das Sprachgespräch antwortet oder spricht.</summary>
    public bool Abbrechbar(Gespraech g)
    {
        var s = SprachSchleife.Shared;
        if (ReferenceEquals(s.Gespraech, g) && (s.Zustand == SprachZustand.Denkt || s.Zustand == SprachZustand.Spricht)) return true;
        return g.Arbeitet && (fragen.Values.Any(f => f.Gespraech == g.Id) || AgentenKanal.Shared.LaeuftIn(g));
    }

    public void Abbrechen(Gespraech g)
    {
        GespraechBeendet(g);
        Log("gespraech", "Antwort abgebrochen", wo: "Eingabeblase");
    }

    /// <summary>Laufende Fragen und das Sprachgespräch dieses Gesprächs enden, etwa beim Löschen.</summary>
    public void GespraechBeendet(Gespraech g)
    {
        var betroffen = fragen.Values.Where(f => f.Gespraech == g.Id).ToList();
        foreach (var f in betroffen) f.Abbruch.Cancel();
        AgentenKanal.Shared.LaufAbbrechen(g);
        var sprache = ReferenceEquals(SprachSchleife.Shared.Gespraech, g) && SprachSchleife.Shared.Zustand != SprachZustand.Aus;
        // Die Vormerkung gehört zum gestoppten Auftrag: Ein unbeteiligter Lauf, der endet oder gelöscht wird, nimmt sie nicht mit.
        if (betroffen.Count > 0 || sprache) WinDialoge.VormerkungLoeschen();
        if (sprache) SprachSchleife.Shared.Beenden();
    }

    public void Sprechen() => KuerzelSprechen();

    /// <summary>Live-Knopf wie am Handy (`AppViewModel.liveTippen`): startet dieselbe Gesprächsschleife wie „Hey Jarvis“ in der geöffneten App
    /// (zuhören, antworten, vorlesen, wieder zuhören); läuft sie, beendet ein Klick sie. Ein zweites Echtzeit-Gespräch gibt es nicht mehr.</summary>
    public void Live()
    {
        if (SprachSchleife.Shared.Zustand != SprachZustand.Aus) { SprachSchleife.Shared.Beenden(); Log("sprache", "Live-Modus per Knopf beendet"); return; }
        Log("sprache", "Live-Modus per Knopf gestartet");
        _ = McpKlient.Shared.KontextVorladen();
        GehirnNetz.Vorwaermen();
        var g = Bereich == Bereich.Gespraech ? (Gespraech ?? GespraechsSpeicher.Shared.Neu()) : EntwurfOderNeu();
        Gespraech = g;
        Bereich = Bereich.Gespraech;
        SprachSchleife.Shared.Starten(g, inApp: true);
    }

    public void FensterZeigen() => Haupt.Post(() =>
    {
        var w = HauptFenster.Anlegen();
        if (!w.IsVisible) w.Show();
        if (w.WindowState == WindowState.Minimized) w.WindowState = w.VorherGross ? WindowState.Maximized : WindowState.Normal;
        var griff = new WindowInteropHelper(w).Handle;
        // Der Rückgabewert von Activate sagt nichts: Zählt nur, ob das Fenster wirklich offen und vorn ist.
        if (Nativ.IsIconic(griff)) Nativ.ShowWindow(griff, Nativ.SW_RESTORE);
        w.Activate();
        Nativ.SetForegroundWindow(griff);
        if (Nativ.GetForegroundWindow() != griff)
        {
            w.Topmost = true;
            w.Topmost = false;
            w.Activate();
            // Ein unsichtbar gestarteter Aufrufer (Wecker) darf das Fenster nicht einfach nach vorn holen.
            if (Nativ.GetForegroundWindow() != griff) _ = NachVornNachfassen(griff);
        }
        FensterZustandGeaendert();
    });

    private static async Task NachVornNachfassen(IntPtr griff)
    {
        if (!await Fenster.NachVorn(griff)) Log("fehler", "Fenster ließ sich nicht nach vorn holen", wo: "AppSteuerung");
    }

    /// <summary>Ist Jarvis wirklich vorn? Dann ist die Blase unten die Anzeige, sonst die Pille.</summary>
    public bool FensterVorn => Haupt.Wert(() =>
    {
        var w = HauptFenster.Aktuell;
        return w != null && w.IsVisible && w.IsActive && w.WindowState != WindowState.Minimized;
    });

    /// <summary>Bildschirm gesperrt oder im Ruhezustand.</summary>
    public static bool BildschirmAus => JarvisApp.BildschirmAus;

    /// <summary>„Hey Jarvis“: wie am Handy. Ist Jarvis vorn, geht das offene Gespräch weiter, sonst beginnt ein neues im Hintergrund mit der Pille.</summary>
    public void WeckwortErkannt()
    {
        if (SprachSchleife.Shared.Zustand != SprachZustand.Aus) return;
        Log("sprache", "Weckwort erkannt");
        SprachgespraechStarten();
    }

    private void SprachgespraechStarten()
    {
        _ = McpKlient.Shared.KontextVorladen();
        GehirnNetz.Vorwaermen();
        if (!FensterVorn)
        {
            // Im Hintergrund bleibt die Ansicht, wie sie ist: Ein Fehlalarm darf nichts Offenes verdrängen. Klick auf die Pille oder die Rückkehr zu Jarvis zeigt das Gespräch.
            SprachSchleife.Shared.Starten(GespraechsSpeicher.Shared.Neu());
            return;
        }
        var g = Bereich == Bereich.Gespraech ? (Gespraech ?? GespraechsSpeicher.Shared.Neu()) : EntwurfOderNeu();
        Gespraech = g;
        Bereich = Bereich.Gespraech;
        SprachSchleife.Shared.Starten(g, inApp: true);
    }

    // MARK: Sprachpille

    /// <summary>Sichtbar im Gesprächsmodus, wenn Jarvis nicht vorn ist.</summary>
    public void PilleAbgleichen() => Haupt.Post(() => pille.Setze(SprachSchleife.Shared.Zustand != SprachZustand.Aus && !FensterVorn));

    /// <summary>Damit die Pille nicht auf dem Bildschirmfoto landet, das sie gerade angestoßen hat.</summary>
    public Task PilleFuerAufnahme(bool ausblenden) => Haupt.Auf(() => pille.FuerAufnahme(ausblenden));

    /// <summary>Klick auf die Pille: öffnet Jarvis mit dem laufenden Gespräch.</summary>
    public void PilleOeffnen()
    {
        if (SprachSchleife.Shared.Gespraech is { } g) { Gespraech = g; Bereich = Bereich.Gespraech; }
        FensterZeigen();
    }

    /// <summary>Vom Hauptfenster bei Aktivieren, Verlassen, Minimieren, Schließen. Einen Schritt später: Beim Schließen zählt das Fenster in diesem Moment noch als sichtbar.</summary>
    public void FensterZustandGeaendert() => Ui.Spaeter(() =>
    {
        var aktiv = HauptFenster.Aktuell is { IsActive: true, IsVisible: true };
        // NSApp.isActive: auch Menüleiste und eigene Blätter zählen. Die Pille nimmt nie den Fokus.
        AppVorn = Application.Current.Windows.OfType<Window>().Any(w => w.IsActive && w.IsVisible);
        PilleAbgleichen();
        // Zurück in Jarvis, während das Gespräch im Hintergrund schon Inhalt hat: Es erscheint.
        var s = SprachSchleife.Shared;
        if (aktiv && s.Gespraech is { } g && s.Zustand != SprachZustand.Aus && g.Nachrichten.Count > 0 && !ReferenceEquals(Gespraech, g))
        {
            Gespraech = g;
            Bereich = Bereich.Gespraech;
        }
    });

    // MARK: Globales Tastenkürzel Strg+Alt+J = sprechen, Strg+Alt+K = Fenster

    public void KuerzelRegistrieren()
    {
        kuerzelAn = true;
        var griff = JarvisApp.Griff;
        var belegt = new List<char>();
        foreach (var (nr, taste) in new[] { (1, 'J'), (2, 'K') })
        {
            if (kuerzelDa.Contains(nr)) continue;
            if (Nativ.RegisterHotKey(griff, nr, Nativ.MOD_CONTROL | Nativ.MOD_ALT | Nativ.MOD_NOREPEAT, taste)) kuerzelDa.Add(nr);
            else belegt.Add(taste);
        }
        var fehler = belegt.Count == 0 ? null : string.Join(" und ", belegt.Select(t => $"Strg+Alt+{t}")) + " ist von einem anderen Programm belegt. Jarvis versucht es jede Minute neu; solange geht das Kürzel nicht.";
        if (fehler != null && fehler != KuerzelFehler)
        {
            Log("fehler", fehler, wo: "AppSteuerung");
            _ = Shell.Mitteilung("Jarvis: Tastenkürzel", fehler);
        }
        KuerzelFehler = fehler;
        if (fehler != null) _ = KuerzelNochmal();
    }

    private async Task KuerzelNochmal()
    {
        if (kuerzelUhrLaeuft) return;
        kuerzelUhrLaeuft = true;
        await Task.Delay(TimeSpan.FromMinutes(1));
        kuerzelUhrLaeuft = false;
        if (kuerzelAn) KuerzelRegistrieren();
    }

    public void KuerzelAbmelden()
    {
        kuerzelAn = false;
        kuerzelDa.Clear();
        KuerzelFehler = null;
        var griff = JarvisApp.Griff;
        Nativ.UnregisterHotKey(griff, 1);
        Nativ.UnregisterHotKey(griff, 2);
    }

    public void KuerzelSprechen()
    {
        if (SprachSchleife.Shared.Zustand != SprachZustand.Aus) { SprachSchleife.Shared.Beenden(); return; }
        SprachgespraechStarten();
    }
}
