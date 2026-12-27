using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Diagnostics;
using System.Reflection;
using System.Windows.Data;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using UpdateZentrale.Models;
using UpdateZentrale.Providers;
using UpdateZentrale.Services;

namespace UpdateZentrale.ViewModels;

public sealed partial class HauptViewModel : ObservableObject
{
    private readonly Einstellungen _einstellungen = Einstellungen.Laden();

    /// <summary>App-wide: at most one external operation (check, update, batch) at a time.</summary>
    private readonly Laufkoordination _koordination = new();

    /// <summary>
    /// All known mechanisms, keyed by the catalog field "art". A new program is a JSON entry;
    /// only a genuinely new mechanism needs a new entry here.
    /// </summary>
    private readonly Dictionary<string, IAktualisierer> _aktualisierer =
        new(StringComparer.OrdinalIgnoreCase)
        {
            ["winget"] = new WingetAktualisierer(),
            ["cli"] = new CliAktualisierer(),
            ["store"] = new StoreAktualisierer(),
            ["msstore"] = new StoreAktualisierer(),   // Altname aus früheren Katalogfassungen
            ["reposkript"] = new RepoSkriptAktualisierer(),
            ["opencodefix"] = new OpenCodeFixAktualisierer(),
            ["opencodesitzung"] = new OpenCodeSitzungAktualisierer(),
            ["jarvisverteilung"] = new JarvisVerteilungAktualisierer(),
            ["kimodelle"] = new KiModelleAktualisierer(),
            ["flaschenhals"] = new FlaschenhalsAktualisierer(),
            ["uzoptimierer"] = new UzOptimiererAktualisierer(),
            ["uzportierer"] = new UzPortiererAktualisierer()
        };

    public HauptViewModel()
    {
        // No check-failure session starts while any batch (check all, update all) runs.
        PruefFehlerUebergabe.SammelLaeuft = () => LaeuftSammelvorgang;
        Programme = new ObservableCollection<ProgrammViewModel>();
        Ansicht = CollectionViewSource.GetDefaultView(Programme);
        // A card whose measured duration changes moves at once while "⏱ nach Dauer" is on.
        if (Ansicht is ICollectionViewLiveShaping live && live.CanChangeLiveSorting)
        {
            live.LiveSortingProperties.Add(nameof(ProgrammViewModel.ErwarteteDauerSekunden));
            live.IsLiveSorting = true;
        }
        Ansicht.GroupDescriptions.Add(new PropertyGroupDescription(nameof(ProgrammViewModel.Gruppe)));

        _hellModus = _einstellungen.HellModus;
        Darstellung.Anwenden(_hellModus);

        // The updater is meant to be able to install anything, so it marks itself to always run
        // elevated on the first launch. The switch in the footer turns that off again.
        // Marked as done only when the registry write really succeeded -- otherwise the next start
        // tries again instead of the app believing in a setting Windows never got.
        if (!_einstellungen.AdminStartGesetzt && Rechte.ImmerAlsAdminSetzen(true))
        {
            _einstellungen.AdminStartGesetzt = true;
            _einstellungen.Speichern();
        }
        _immerAlsAdmin = Rechte.ImmerAlsAdmin;

        _koordination.Geaendert += AufKoordinationGeaendert;
        Diagnose.WarnungAbonnieren(AufDiagnoseWarnung);   // also shows a warning raised before this point
        KatalogLaden();
    }

    public ObservableCollection<ProgrammViewModel> Programme { get; }

    public ICollectionView Ansicht { get; }

    [ObservableProperty] private ProgrammViewModel? _ausgewaehltesProgramm;
    [ObservableProperty] private string _kopfStatus = "Bereit.";

    /// <summary>Second footer line during a batch run: what runs right now, at which position, since when.</summary>
    [ObservableProperty] private string _laufDetail = "";
    [ObservableProperty] private bool _laeuftSammelvorgang;
    [ObservableProperty] private string? _katalogFehler;

    private bool _hellModus;

    /// <summary>Light or dark; the choice is remembered in settings.json.</summary>
    public bool HellModus
    {
        get => _hellModus;
        set
        {
            if (_hellModus == value) return;
            _hellModus = value;

            Darstellung.Anwenden(value);
            _einstellungen.HellModus = value;
            _einstellungen.Speichern();

            // The state pills are drawn by converters that read the mode, so they need a nudge.
            foreach (var p in Programme) p.DarstellungAuffrischen();

            OnPropertyChanged();
            OnPropertyChanged(nameof(DarstellungsText));
        }
    }

    public string DarstellungsText => HellModus ? "Heller Modus" : "Dunkler Modus";

    // ---------------- Rechte ----------------

    private bool _immerAlsAdmin;

    public bool IstErhoeht => Rechte.IstErhoeht;
    public bool NichtErhoeht => !Rechte.IstErhoeht;

    public string RechteText => Rechte.IstErhoeht
        ? "Läuft mit Administratorrechten"
        : "Läuft ohne Administratorrechte";

    /// <summary>Marks the exe itself with the RUNASADMIN compatibility flag.</summary>
    public bool ImmerAlsAdmin
    {
        get => _immerAlsAdmin;
        set
        {
            if (_immerAlsAdmin == value) return;
            _immerAlsAdmin = value;

            if (!Rechte.ImmerAlsAdminSetzen(value))
            {
                _immerAlsAdmin = !value;
                Dialoge.Hinweis("Die Einstellung ließ sich nicht schreiben.");
            }
            OnPropertyChanged();
        }
    }

    [RelayCommand]
    private void AlsAdminNeuStarten()
    {
        if (Rechte.IstErhoeht)
        {
            Dialoge.Hinweis("Die UpdateZentrale läuft bereits mit Administratorrechten.");
            return;
        }

        if (LaufendesUpdate is { } update)
        {
            Dialoge.Hinweis("Gerade läuft " + update + ". Der Neustart bräche das mittendrin ab – bitte danach noch einmal.");
            return;
        }

        if (Rechte.NeuStartenAlsAdmin())
        {
            System.Windows.Application.Current?.Shutdown();
        }
        else
        {
            KopfStatus = "Der Neustart mit Administratorrechten wurde abgebrochen.";
        }
    }

    // ---------------- Terminal ----------------

    [ObservableProperty] private string _befehl = "";
    [ObservableProperty] private string _terminalAusgabe = "";
    [ObservableProperty] private bool _terminalLaeuft;

    public string TerminalKopf => "Terminal · " + (Rechte.IstErhoeht ? "Administrator" : "Standardrechte");

    [RelayCommand]
    private async Task BefehlAusfuehrenAsync()
    {
        var befehl = Befehl.Trim();
        if (string.IsNullOrWhiteSpace(befehl) || TerminalLaeuft) return;

        TerminalLaeuft = true;
        TerminalAusgabe += (TerminalAusgabe.Length == 0 ? "" : "\n\n") + "PS> " + befehl + "\n";
        Befehl = "";

        using var vorgang = Diagnose.VorgangBeginnen("terminal", null, "Terminalbefehl: " + Bereinigung.Sicher(befehl, 300));
        try
        {
            var ausgabe = await Terminal.AusfuehrenAsync(befehl);
            TerminalAusgabe += ausgabe;
            vorgang.Beenden("abgeschlossen");
        }
        catch (Exception ex)
        {
            TerminalAusgabe += "[Fehler] " + ex.Message;
            Diagnose.Ausnahme(ex, "terminal", "Terminalbefehl");
            vorgang.Beenden("Ausnahme", ex.Message, Schwere.Fehler);
        }
        finally
        {
            TerminalLaeuft = false;
        }
    }

    [RelayCommand]
    private void TerminalLeeren() => TerminalAusgabe = "";

    [RelayCommand]
    private void TerminalFensterOeffnen()
    {
        if (!Terminal.FensterOeffnen())
        {
            Dialoge.Hinweis("Es ließ sich kein Terminalfenster öffnen.");
        }
    }

    public string AnwendungsVersion
    {
        get
        {
            var version = Assembly.GetExecutingAssembly().GetName().Version;
            var stempel = Assembly.GetExecutingAssembly()
                .GetCustomAttributes<AssemblyMetadataAttribute>()
                .FirstOrDefault(a => a.Key == "BuildTimestamp")?.Value;

            var text = "Version " + (version is null ? "?" : version.ToString(3));
            return stempel is null ? text : text + "  ·  Build " + stempel;
        }
    }

    public int AnzahlUpdates => Programme.Count(p => p.HatUpdate);

    /// <summary>Green only when every card was checked without an open update or a failed check.</summary>
    public bool AllesAktuell => Programme.Count > 0 && Programme.All(p =>
        p.Zustand is not (UpdateZustand.Unbekannt or UpdateZustand.Pruefe or UpdateZustand.UpdateVerfuegbar
            or UpdateZustand.Laeuft or UpdateZustand.Fehler));

    public bool HatUpdates => AnzahlUpdates > 0;

    private void SammelAnzeigeMelden()
    {
        _plaene = PlaeneBerechnen();
        OnPropertyChanged(nameof(AnzahlUpdates));
        OnPropertyChanged(nameof(UpdateZusammenfassung));
        OnPropertyChanged(nameof(AllesAktuell));
        OnPropertyChanged(nameof(HatUpdates));
        OnPropertyChanged(nameof(SicherText));
        OnPropertyChanged(nameof(CliText));
        OnPropertyChanged(nameof(HatSichereUpdates));
        OnPropertyChanged(nameof(HatCliUpdates));
    }

    public string UpdateZusammenfassung => AnzahlUpdates switch
    {
        0 => "Keine Updates offen",
        1 => "1 Update verfügbar",
        _ => AnzahlUpdates + " Updates verfügbar"
    };

    private void KatalogLaden()
    {
        foreach (var alt in Programme)
        {
            alt.PropertyChanged -= AufProgrammGeaendert;
            alt.Abmelden();
        }
        Programme.Clear();

        var (katalog, fehler) = Katalogdienst.Laden();
        KatalogFehler = fehler;
        Diagnose.Ereignis(fehler is null ? Schwere.Info : Schwere.Fehler, "katalog", "katalog.geladen",
            fehler ?? katalog.Programme.Count + " Programme geladen.", null,
            new Dictionary<string, object?>
            {
                ["anzahl"] = katalog.Programme.Count,
                ["programme"] = string.Join(",", katalog.Programme.Select(p => p.Id + ":" + p.Art)),
                ["ohneProvider"] = string.Join(",", katalog.Programme.Where(p => !_aktualisierer.ContainsKey(p.Art)).Select(p => p.Id))
            });
        var (berichte, dauern) = Protokollierung.VerlaufLesen();
        var gruppen = katalog.Programme.Select(p => p.Gruppe).Distinct(StringComparer.Ordinal).ToList();
        var index = 0;

        foreach (var eintrag in katalog.Programme)
        {
            _aktualisierer.TryGetValue(eintrag.Art, out var dienst);
            var vm = new ProgrammViewModel(eintrag, dienst, _einstellungen, _koordination)
            {
                KatalogIndex = index++,
                GruppenRang = gruppen.IndexOf(eintrag.Gruppe)
            };
            if (dauern.TryGetValue(eintrag.Id, out var gemessen)) vm.DauernSetzen(gemessen);
            vm.PropertyChanged += AufProgrammGeaendert;
            vm.Meldung += (_, text) => Dialoge.Hinweis(text);

            // The history survives restarts, so each card can show how its last run went.
            if (berichte.TryGetValue(eintrag.Id, out var bericht)) vm.LetzterBericht = bericht;

            // So does the answer of the last check -- the list is meaningful before anything runs.
            if (Pruefstand.Lesen(eintrag.Id) is { } stand) vm.StandUebernehmen(stand);

            Programme.Add(vm);
        }

        SortierungAnwenden();
        AusgewaehltesProgramm = Programme.FirstOrDefault();
        SammelAnzeigeMelden();
    }

    // ---------------- Sortierung ----------------

    /// <summary>Within each group: catalog order, or the shortest expected update first.</summary>
    public bool NachDauerSortieren
    {
        get => _einstellungen.NachDauerSortieren;
        set
        {
            if (_einstellungen.NachDauerSortieren == value) return;
            _einstellungen.NachDauerSortieren = value;
            _einstellungen.Speichern();
            SortierungAnwenden();
            OnPropertyChanged();
        }
    }

    /// <summary>The group rank comes first, otherwise WPF would split the groups apart.</summary>
    private void SortierungAnwenden()
    {
        using (Ansicht.DeferRefresh())
        {
            Ansicht.SortDescriptions.Clear();
            Ansicht.SortDescriptions.Add(new SortDescription(nameof(ProgrammViewModel.GruppenRang), ListSortDirection.Ascending));
            if (NachDauerSortieren)
                Ansicht.SortDescriptions.Add(new SortDescription(nameof(ProgrammViewModel.ErwarteteDauerSekunden), ListSortDirection.Ascending));
            Ansicht.SortDescriptions.Add(new SortDescription(nameof(ProgrammViewModel.KatalogIndex), ListSortDirection.Ascending));
        }
    }

    private void AufProgrammGeaendert(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName is nameof(ProgrammViewModel.Zustand) or nameof(ProgrammViewModel.HatUpdate))
        {
            SammelAnzeigeMelden();
        }
    }

    /// <summary>
    /// Runs once after the window is up, so the list is meaningful without a first click -- and
    /// so the update buttons show "Aktuell" wherever nothing is pending.
    /// </summary>
    /// <param name="hintergrund">True for the hidden start at Windows logon.</param>
    public async Task ErstePruefungAsync(bool hintergrund = false)
    {
        try
        {
            await ErstePruefungKernAsync();

            // A batch interrupted by the self-update goes on now -- never from the hidden logon start.
            if (!hintergrund && _einstellungen.SammelFortsetzen is not null)
            {
                try
                {
                    await SammelFortsetzenAsync();
                }
                catch (Exception ex)
                {
                    Diagnose.Ausnahme(ex, "sammel", "Sammellauf fortsetzen");
                }
            }
        }
        finally
        {
            // Also after an exception: the Jarvis remote control waits for this and would otherwise wait forever.
            ErstePruefungFertig = true;
        }
    }

    /// <summary>
    /// Every start asks every program again: is it installed, which version, what is available.
    /// The user relies on this list, so a stored answer only fills the cards until their check
    /// starts -- it never replaces the check.
    /// </summary>
    private async Task ErstePruefungKernAsync()
    {
        await Task.Delay(400);

        // One operation for the whole startup pass -- also the scheduled-task queries below, so no
        // external command of the start runs without correlation.
        using var vorgang = Diagnose.VorgangBeginnen("startpruefung", null, "Anfangsprüfung aller Programme");

        // Which programs already start elevated through a scheduled task?
        var aufgaben = await Aufgabenplanung.VorhandeneAsync();
        await Task.WhenAll(Programme.Select(p => p.AufgabenZustandLesenAsync(aufgaben)));

        // The startup pass queries winget, git and the Appx registry just like a batch run, so it
        // holds the same exclusive ownership -- a click during it waits instead of running beside it.
        using var besitz = _koordination.SammelBeginnen();
        if (besitz is null)
        {
            KopfStatus = ProgrammViewModel.BelegtText;
            SammelAbgewiesen("startpruefung");
            vorgang.Beenden("abgewiesen", ProgrammViewModel.BelegtText, Schwere.Warnung);
            return;
        }

        LaeuftSammelvorgang = true;
        LaufArt = "pruefung";
        try
        {
            await AllePruefenMitBesitzAsync(besitz);

            // Did a previously staged update arrive in the meantime -- or is it still hanging? One that arrived was just
            // confirmed by its check; these are the others, judged by that same check instead of asking everything twice.
            foreach (var p in Programme.ToList()) await p.AusstehendesNachPruefungAsync();
            vorgang.Beenden("abgeschlossen", KopfStatus);
        }
        catch (Exception ex)
        {
            Diagnose.Ausnahme(ex, "sammel", "Anfangsprüfung");
            vorgang.Beenden("Ausnahme", ex.Message, Schwere.Fehler);
            throw;
        }
        finally
        {
            LaeuftSammelvorgang = false;
            LaufArt = null;
            // The hidden logon start ends right after its check: the setup would be cut off halfway, and it works, or this would not run.
            if (App.FensterSichtbar || !App.Hintergrundstart) _ = HintergrundSicherstellenAsync();
        }
    }

    [ObservableProperty] private int _pruefGesamt = 1;
    [ObservableProperty] private int _pruefFertig;

    // ---------------- Prüfung beim Windows-Start ----------------

    /// <summary>Check hidden at Windows logon; opening the window later checks everything again.</summary>
    public bool BeimStartPruefen
    {
        get => _einstellungen.HintergrundPruefung;
        set
        {
            if (_einstellungen.HintergrundPruefung == value) return;
            _einstellungen.HintergrundPruefung = value;
            _einstellungen.Speichern();
            OnPropertyChanged();
            _ = value ? HintergrundSicherstellenAsync(melden: true) : HintergrundEntfernenAsync();
        }
    }

    private const string HintergrundRunName = "UpdateZentrale-Hintergrund";

    /// <summary>
    /// Makes sure the logon start exists and points at this exe -- on every start, so it repairs
    /// itself after a moved folder or a removed task. Elevated: a scheduled task (the only way
    /// Windows starts a program marked "as administrator" at logon). Not elevated and not marked:
    /// the ordinary autostart entry.
    /// </summary>
    private async Task HintergrundSicherstellenAsync(bool melden = false)
    {
        try
        {
            if (!_einstellungen.HintergrundPruefung) return;
            var exe = Rechte.EigeneExe;
            if (string.IsNullOrWhiteSpace(exe)) return;

            if (Rechte.IstErhoeht)
            {
                if (_einstellungen.HintergrundEingerichtetFuer == Aufgabenplanung.HintergrundMarke + exe
                    && await Aufgabenplanung.ExistiertAsync(Aufgabenplanung.HintergrundId)) return;

                var (erfolg, ausgabe) = await Aufgabenplanung.HintergrundAnlegenAsync(exe);
                if (!erfolg)
                {
                    Diagnose.Ereignis(Schwere.Warnung, "hintergrund", "hintergrund.aufgabe", "Aufgabe nicht angelegt: " + ausgabe);
                    if (melden) Dialoge.Hinweis("Die Prüfung beim Windows-Start ließ sich nicht einrichten:\n" + ausgabe);
                    return;
                }
                Systemdienst.RunEintragEntfernen(HintergrundRunName);
                Merken(Aufgabenplanung.HintergrundMarke + exe);
            }
            else if (!Rechte.ImmerAlsAdmin)
            {
                if (_einstellungen.HintergrundEingerichtetFuer == "run:" + exe) return;
                if (Systemdienst.RunEintragSchreiben(HintergrundRunName, "\"" + exe + "\" " + App.HintergrundSchalter))
                    Merken("run:" + exe);
            }
            else if (!Aufgabenplanung.IstAufgabenMarke(_einstellungen.HintergrundEingerichtetFuer, exe))
            {
                // Marked "always as administrator" but started without: neither way is open now.
                const string text = "Die Prüfung beim Windows-Start wird eingerichtet, sobald die UpdateZentrale einmal "
                                    + "mit Administratorrechten läuft (oben: „Als Administrator neu starten“).";
                if (melden) Dialoge.Hinweis(text);
                else KopfStatus += "  ·  Hinweis: " + text;
            }
        }
        catch (Exception ex)
        {
            Diagnose.Ausnahme(ex, "hintergrund", "Prüfung beim Windows-Start einrichten", Schwere.Warnung);
        }

        void Merken(string wert)
        {
            _einstellungen.HintergrundEingerichtetFuer = wert;
            _einstellungen.Speichern();
            Diagnose.Ereignis(Schwere.Info, "hintergrund", "hintergrund.eingerichtet", wert);
        }
    }

    private async Task HintergrundEntfernenAsync()
    {
        try
        {
            Systemdienst.RunEintragEntfernen(HintergrundRunName);
            if (await Aufgabenplanung.ExistiertAsync(Aufgabenplanung.HintergrundId))
            {
                var (weg, ausgabe) = await Aufgabenplanung.EntfernenAsync(Aufgabenplanung.HintergrundId);
                if (!weg)
                {
                    Dialoge.Hinweis("Die geplante Aufgabe ließ sich nicht entfernen – dafür muss die UpdateZentrale "
                                    + "mit Administratorrechten laufen.\n" + ausgabe);
                    return;
                }
            }
            _einstellungen.HintergrundEingerichtetFuer = null;
            _einstellungen.Speichern();
        }
        catch (Exception ex)
        {
            Diagnose.Ausnahme(ex, "hintergrund", "Prüfung beim Windows-Start entfernen", Schwere.Warnung);
        }
    }

    [RelayCommand]
    private async Task AllePruefenAsync()
    {
        using var besitz = _koordination.SammelBeginnen();
        if (besitz is null)
        {
            KopfStatus = "Alle prüfen geht erst, wenn der laufende Vorgang fertig ist.";
            SammelAbgewiesen("sammelpruefung");
            return;
        }

        LaeuftSammelvorgang = true;
        LaufArt = "pruefung";
        using var vorgang = Diagnose.VorgangBeginnen("sammelpruefung", null, "Alle prüfen");
        try
        {
            await AllePruefenMitBesitzAsync(besitz);
            vorgang.Beenden("abgeschlossen", KopfStatus);
        }
        finally
        {
            LaeuftSammelvorgang = false;
            LaufArt = null;
        }
    }

    private async Task AllePruefenMitBesitzAsync(Laufbesitz besitz)
    {
        // Check failures of this pass are collected and go to ONE Claude Code session at its end.
        PruefFehlerUebergabe.SammelpruefungLaeuft = true;
        try
        {
            // Without internet every card would turn red with a DNS error (24.12.2026: 13 at once).
            // Give a waking or reconnecting WLAN a moment; after that check anyway -- the hand-over
            // waits for the internet itself and re-checks before anything goes to a session.
            if (!await Netzdienst.InternetErreichbarAsync())
            {
                Diagnose.Ereignis(Schwere.Info, "netz", "netz.offline", "Kein Internet – Sammelprüfung wartet bis 90 s darauf.");
                await Netzdienst.AufInternetWartenAsync(TimeSpan.FromSeconds(90), TimeSpan.FromSeconds(10));
            }
            await AllePruefenKernAsync(besitz);
        }
        finally
        {
            PruefFehlerUebergabe.SammelpruefungLaeuft = false;
        }
    }

    private async Task AllePruefenKernAsync(Laufbesitz besitz)
    {
        // A snapshot: the list must not shift under the run (reload is blocked meanwhile, this is
        // the second layer).
        var liste = Programme.ToList();
        PruefGesamt = Math.Max(liste.Count, 1);
        PruefFertig = 0;

        var beginn = DateTime.Now;
        var uhr = System.Diagnostics.Stopwatch.StartNew();
        var karten = new Dictionary<string, object>();

        // The own tools are built from ~/proggs, so the checkout is brought up to date first --
        // once for all of them, and before any card reads a version from it.
        string? repoHinweis = null;
        if (liste.Any(p => p.Eintrag.Art.Equals("reposkript", StringComparison.OrdinalIgnoreCase)))
        {
            KopfStatus = "Gleicht das Repo mit GitHub ab (git pull) …";
            var abgleich = await RepoAbgleich.AbgleichenAsync(Pfade.RepoWurzel, erzwingen: true);
            if (!abgleich.GezogenOk) repoHinweis = abgleich.Meldung;
        }
        // The pull may just have brought the corrected entry a check failed on (or another session repaired it here).
        KatalogAuffrischen();
        var repoMs = uhr.ElapsedMilliseconds;
        // All at once: the checks wait on different things (winget, the registries, git).
        // Only winget itself is queued, inside its provider. One after the other the same pass
        // took five minutes; the slowest single check now sets the pace.
        var offen = liste.Select(p => p.Name).ToList();
        void Anzeigen() => KopfStatus = "Prüft … " + PruefFertig + " von " + liste.Count + " fertig"
                                        + (offen.Count == 0 ? "" : " – läuft noch: " + string.Join(", ", offen.Take(4))
                                                                   + (offen.Count > 4 ? " …" : ""));
        async Task EinerAsync(ProgrammViewModel p)
        {
            var ab = uhr.ElapsedMilliseconds;
            try
            {
                await p.PruefenImSammelAsync(besitz);
            }
            finally
            {
                karten[p.Eintrag.Id] = new { ab, ms = uhr.ElapsedMilliseconds - ab, zustand = p.Zustand.ToString() };
                offen.Remove(p.Name);
                PruefFertig++;
                Anzeigen();
            }
        }

        Anzeigen();
        await Task.WhenAll(liste.Select(EinerAsync));

        KopfStatus = "Prüfung abgeschlossen – " + UpdateZusammenfassung + "."
                     + (repoHinweis is null ? "" : "  ·  " + repoHinweis);
        PruefungEnde = DateTime.Now;
        Protokollierung.PrueflaufSchreiben(new
        {
            zeit = beginn, version = System.Reflection.Assembly.GetExecutingAssembly().GetName().Version?.ToString(3),
            hintergrund = App.Hintergrundstart && !App.FensterSichtbar, dauerMs = uhr.ElapsedMilliseconds, repoMs, repo = repoHinweis,
            updates = AnzahlUpdates, karten
        });
    }

    /// <summary>
    /// Both partial plans from ONE plan, split by the card's own CLI risk -- not by phase: a
    /// repo script or a "zuletzt" entry with cliRisiko has another phase, yet belongs to the CLI
    /// button just the same.
    /// </summary>
    /// <summary>
    /// Before a batch is planned: every card takes programs.json as it is now, read once. A repair
    /// session may have changed cliRisiko, nach or the wait of an entry while the app runs.
    /// </summary>
    private void KatalogAuffrischen()
    {
        if (Katalogdienst.FrischerKatalog() is not { } katalog) return;
        foreach (var p in Programme) p.KatalogAuffrischen(katalog);
    }

    private (List<Sammelplan.Schritt> Sicher, List<Sammelplan.Schritt> Cli) PlaeneBerechnen()
    {
        var alles = Sammelplan.Planen(Programme.Where(p => p.HatUpdate));
        // An update waiting for an open CLI-critical prerequisite ("nach": npm after Node.js) runs with it in the CLI plan --
        // otherwise a new npm major version could land before the matching Node.js.
        var cliIds = new HashSet<string>(alles.Where(s => s.Programm.IstCliKritisch).Select(s => s.Programm.Eintrag.Id), StringComparer.OrdinalIgnoreCase);
        bool Kritisch(Sammelplan.Schritt s) => s.Programm.IstCliKritisch || s.Programm.Eintrag.Nach.Any(cliIds.Contains);
        return (alles.Where(s => !Kritisch(s)).ToList(), alles.Where(Kritisch).ToList());
    }

    /// <summary>Kept for the labels: refreshed once per state change instead of once per property.</summary>
    private (List<Sammelplan.Schritt> Sicher, List<Sammelplan.Schritt> Cli) _plaene = (new(), new());

    private List<Sammelplan.Schritt> SichererPlan => _plaene.Sicher;
    private List<Sammelplan.Schritt> CliPlan => _plaene.Cli;

    /// <summary>Label of the button for everything that is not CLI-critical.</summary>
    public string SicherText
    {
        get
        {
            var n = SichererPlan.Count;
            if (n == 0) return AllesAktuell ? "✔ Alles aktuell" : "Keine unkritischen Updates";
            return (n == 1 ? "1 Update installieren" : $"{n} Updates installieren") + "  ·  nicht CLI-kritisch";
        }
    }

    /// <summary>Label of the button for the CLI-critical updates.</summary>
    public string CliText
    {
        get
        {
            var n = CliPlan.Count;
            return n == 0 ? "Keine CLI-kritischen Updates" : (n == 1 ? "1 CLI-kritisches Update" : $"{n} CLI-kritische Updates") + " installieren";
        }
    }

    public bool HatSichereUpdates => SichererPlan.Count > 0;
    public bool HatCliUpdates => CliPlan.Count > 0;

    /// <summary>
    /// Two independent buttons: everything that cannot touch a CLI session, and the CLI-critical
    /// updates. Either may go first -- neither waits for the other.
    /// </summary>
    [RelayCommand]
    private Task SichereAktualisierenAsync() => SammelStartenAsync(cli: false);

    [RelayCommand]
    private Task CliAktualisierenAsync() => SammelStartenAsync(cli: true);

    private async Task SammelStartenAsync(bool cli)
    {
        if (_koordination.Belegt)
        {
            KopfStatus = "Updates gehen erst, wenn der laufende Vorgang fertig ist.";
            SammelAbgewiesen("sammelupdate");
            return;
        }

        KatalogAuffrischen();
        var plaene = PlaeneBerechnen();   // fresh: the labels' cache may be a moment old
        var plan = cli ? plaene.Cli : plaene.Sicher;
        if (plan.Count == 0)
        {
            Dialoge.Hinweis(cli
                ? "Es ist kein CLI-kritisches Update offen."
                : "Es ist kein unkritisches Update offen. Prüfe zuerst.");
            return;
        }

        var liste = string.Join("\n", plan.Select((s, i) => $"  {i + 1}. {s.Programm.Name}  ({Sammelplan.PhasenName(s.Phase)}, "
                                                           + Protokollierung.DauerText(s.Programm.ErwarteteDauerSekunden) + ")"
                                                           + (s.Programm.IstHauptversionsSprung ? "  – neue Hauptversion " + s.Programm.VerfuegbareVersion : "")));
        var frage = cli
            ? "Diese Updates können laufende CLI-Sitzungen beenden:\n\n"
              + string.Join("\n", plan.Select((s, i) => $"  {i + 1}. {s.Programm.Name} – {s.Programm.Eintrag.CliKritischGrund}" + (s.Programm.IstHauptversionsSprung ? "  (neue Hauptversion " + s.Programm.VerfuegbareVersion + ")" : "")))
              + "\n\nSchließe vorher Claude Code, Codex, OpenCode und alle Terminalfenster, dann „Ja“."
              + "\n\nBei laufenden Programmen wird vorher nachgefragt."
            : "Reihenfolge der Updates (keines davon ist CLI-kritisch):\n\n" + liste
              + Abhaengigkeiten(plan, plaene.Cli)
              + "\n\nBei laufenden Programmen wird vorher nachgefragt.";
        if (!Dialoge.Fragen(frage, cli ? "CLI-kritische Updates installieren?" : "Unkritische Updates installieren?")) return;

        // The CLI button's question already was "close the CLIs now" -- no second one inside the run.
        await SammelAusfuehrenAsync(plan, "sammel-" + (cli ? "cli-" : "") + DateTime.Now.ToString("yyyyMMdd-HHmmss"), cliBestaetigt: cli);
    }

    // ---------------- Fernsteuerung aus Jarvis (Services/Fernsteuerung.cs) ----------------

    /// <summary>What holds the ownership right now: "pruefung" or "installation" (for the Jarvis remote control), else null.</summary>
    public string? LaufArt { get; private set; }

    /// <summary>What closing the window would interrupt: the update or installation running right now, else null.</summary>
    public string? LaufendesUpdate
        => Programme.FirstOrDefault(p => p.Zustand == UpdateZustand.Laeuft)?.Name ?? (LaufArt == "installation" ? "ein Sammellauf" : null);

    /// <summary>End of the last complete check of all programs.</summary>
    public DateTime? PruefungEnde { get; private set; }

    /// <summary>The first check after the start (and a continued batch) is through.</summary>
    public bool ErstePruefungFertig { get; private set; }

    public bool Belegt => _koordination.Belegt;

    /// <summary>
    /// The rest of a batch waits to be continued after the self-update (valid for 30 minutes at most). In stand.json: between
    /// restart and startup check a CLI session would otherwise see an idle center and rebuild it.
    /// </summary>
    public bool FortsetzungOffen => _einstellungen.SammelFortsetzen is { } f && DateTime.Now - f.Zeit <= TimeSpan.FromMinutes(30);

    /// <summary>"Alle prüfen" for the remote control.</summary>
    public Task AllePruefenFernAsync() => AllePruefenAsync();

    /// <summary>
    /// Remote control (Jarvis): the same partial plan as behind the respective button, without the question on the PC.
    /// Frank confirmed the critical updates on the phone; questions during the run (running programs, yes/no of the
    /// scripts) stay local.
    /// </summary>
    public List<Sammelplan.Schritt> FernPlan(bool kritisch)
    {
        KatalogAuffrischen();
        var plaene = PlaeneBerechnen();
        return kritisch ? plaene.Cli : plaene.Sicher;
    }

    /// <summary>
    /// One single update from Jarvis (button "Aktualisieren" per program): a one-step plan through the same batch run.
    /// Also for an update that just failed or was cancelled (try again). Otherwise phase and reason: "fertig" (no update
    /// open any more), "abgewiesen" (waits for a prerequisite) or "fehler" (not in the catalog).
    /// </summary>
    public (List<Sammelplan.Schritt> Plan, bool Kritisch, string Name, string? Grund, string Phase) FernEinzelPlan(string id)
    {
        var p = string.IsNullOrWhiteSpace(id) ? null
            : Programme.FirstOrDefault(x => x.Eintrag.Id.Equals(id, StringComparison.OrdinalIgnoreCase));
        if (p is null) return (new(), false, id, "Das Programm steht nicht mehr im Katalog – nichts installiert.", "fehler");
        KatalogAuffrischen();
        if (!EinzelMoeglich(p)) return (new(), false, p.Name, "Kein Update mehr offen.", "fertig");
        var offeneIds = new HashSet<string>(Programme.Where(x => x != p && EinzelMoeglich(x)).Select(x => x.Eintrag.Id),
                                            StringComparer.OrdinalIgnoreCase);
        if (p.Eintrag.Nach.FirstOrDefault(offeneIds.Contains) is { } vor)
        {
            var vorName = Programme.FirstOrDefault(x => x.Eintrag.Id.Equals(vor, StringComparison.OrdinalIgnoreCase))?.Name ?? vor;
            return (new(), false, p.Name, "Wartet auf das Update von " + vorName + " – das zuerst installieren.", "abgewiesen");
        }
        return (Sammelplan.Planen(new[] { p }), p.Eintrag.IstCliKritisch, p.Name, null, "");
    }

    /// <summary>
    /// One tool from Jarvis' tab „Manuelle Updates“ (port of the macOS <c>fernManuellPlan</c>, 1.0.100/1.0.101): runs even
    /// without a detected update. Own tools run like behind „Manuell starten“ (<c>Manuell</c> = true, independent of the
    /// schedule), all others check and install only what really is new.
    /// </summary>
    public (List<Sammelplan.Schritt> Plan, bool Manuell, string? Grund, string Phase) FernManuellPlan(string id)
    {
        var p = string.IsNullOrWhiteSpace(id) ? null
            : Programme.FirstOrDefault(x => x.Eintrag.Id.Equals(id, StringComparison.OrdinalIgnoreCase));
        if (p is null) return (new(), false, "Das Werkzeug steht nicht mehr im Katalog – nichts gestartet.", "fehler");
        KatalogAuffrischen();
        if (p.ManuellHindernis is { } hindernis) return (new(), false, hindernis, "abgewiesen");
        // As with the single update: never ahead of an open prerequisite (npm after Node.js). Also without a shown update,
        // because the run checks afresh and may find one. Own tools check each other themselves.
        if (!p.IstEigenesWerkzeug)
        {
            var offeneIds = new HashSet<string>(Programme.Where(x => x != p && EinzelMoeglich(x)).Select(x => x.Eintrag.Id),
                                                StringComparer.OrdinalIgnoreCase);
            if (p.Eintrag.Nach.FirstOrDefault(offeneIds.Contains) is { } vor)
            {
                var vorName = Programme.FirstOrDefault(x => x.Eintrag.Id.Equals(vor, StringComparison.OrdinalIgnoreCase))?.Name ?? vor;
                return (new(), false, "Wartet auf das Update von " + vorName + " – das zuerst ausführen.", "abgewiesen");
            }
        }
        return (Sammelplan.Planen(new[] { p }), p.IstEigenesWerkzeug, null, "");
    }

    /// <summary>Result of a tool run for Jarvis: phase (fertig, abgewiesen = nothing changed, fehler) and a short text.</summary>
    public static (string Phase, string Text) ManuellErgebnis(ProgrammViewModel p, UpdateBericht b)
        => ManuellErgebnis(p.Eintrag.Art, p.IstEigenesWerkzeug, b);

    internal static (string Phase, string Text) ManuellErgebnis(string art, bool eigenesWerkzeug, UpdateBericht b)
    {
        var meldung = (b.Meldung ?? "").Trim();
        switch (b.Ergebnis)
        {
            case LaufErgebnis.Erfolgreich:
                // Without counted calls it is the later confirmation of a staged update (AusstehendesPruefenAsync).
                if (ProgrammViewModel.IstSitzungsArt(art))
                    return ("fertig", b.UpdateAufrufe is null && meldung.Length > 0 ? meldung : "Sitzung am PC gestartet.");
                return ("fertig", string.IsNullOrWhiteSpace(b.VersionNachher) ? "Erfolgreich ausgeführt." : "Erfolgreich, jetzt " + b.VersionNachher + ".");
            case LaufErgebnis.BereitsAktuell:
                return ("fertig", eigenesWerkzeug && meldung.Length > 0 ? meldung : "Geprüft, bereits aktuell.");
            case LaufErgebnis.Ausstehend:
                return ("fertig", meldung);
            case LaufErgebnis.Abgebrochen:
                // "Nichts geändert" only when true: an installer cancelled on the PC may already have replaced something.
                if ((b.UpdateAufrufe ?? 0) > 0 && (b.OhneAutoUebergabe || b.VersionVorher != b.VersionNachher))
                    return ("abgewiesen", "Während des Laufs abgebrochen, der Stand kann verändert sein. " + meldung);
                return ("abgewiesen", "Nichts geändert" + (meldung.Length == 0 ? "." : ": " + meldung));
            default:
                return ("fehler", Grund(b));
        }
    }

    /// <summary>An open update, or one that just failed or was cancelled and can be started again.</summary>
    public bool EinzelMoeglich(ProgrammViewModel p)
        => p.HatUpdate || ((p.Zustand is UpdateZustand.Fehler or UpdateZustand.Abgebrochen) && LetzterFehlschlag(p) is not null);

    /// <summary>
    /// The report of the last update when it failed or was cancelled and still counts: at most 24 h old, after the last
    /// complete check (otherwise that check's finding holds) and not dismissed on the PC. Null while the program is busy.
    /// </summary>
    public UpdateBericht? LetzterFehlschlag(ProgrammViewModel p)
    {
        if (p.IstBeschaeftigt || p.LetzterBericht is not { } b) return null;
        if (!b.IstFehler && b.Ergebnis != LaufErgebnis.Abgebrochen) return null;
        if (DateTime.Now - b.Zeit >= TimeSpan.FromHours(24) || b.Zeit <= (PruefungEnde ?? DateTime.MinValue)) return null;
        // Read only: Fuer() would add an entry for every program on each status write.
        if (_einstellungen.Programme.TryGetValue(p.Eintrag.Id, out var pe) && pe.FehlerQuittiertBis is { } marke && marke >= b.Zeit) return null;
        return b;
    }

    public Task FernInstallierenAsync(List<Sammelplan.Schritt> plan, bool kritisch)
        => SammelAusfuehrenAsync(plan, "fern-" + (kritisch ? "cli-" : "") + DateTime.Now.ToString("yyyyMMdd-HHmmss"), cliBestaetigt: kritisch);

    /// <summary>Why an update of a collective run was not confirmed installed, short and readable.</summary>
    public static string Grund(UpdateBericht? b)
    {
        if (b is null) return "nicht gelaufen – das Programm war beschäftigt oder das Update wurde nicht gestartet";
        var erste = (b.Meldung ?? "").Split('\n').Select(z => z.Trim()).FirstOrDefault(z => z.Length > 0) ?? "";
        var ersatz = b.Ergebnis == LaufErgebnis.Abgebrochen ? "abgebrochen oder abgelehnt" : b.ErgebnisText;
        var text = erste.Length == 0 ? ersatz : b.ErgebnisText + " – " + erste;
        if (text.Length <= 160) return text;
        var n = char.IsHighSurrogate(text[158]) ? 158 : 159;
        return text[..n] + "…";
    }

    /// <summary>
    /// With two buttons the order is the user's -- but some unkritische updates build on a
    /// CLI-critical one (npm tools on Node, Gradle/Kotlin on the JDK). Named in the question, so
    /// the choice is an informed one.
    /// </summary>
    private static string Abhaengigkeiten(List<Sammelplan.Schritt> plan, List<Sammelplan.Schritt> cliOffen)
    {
        var offen = cliOffen.ToDictionary(s => s.Programm.Eintrag.Id, s => s.Programm.Name, StringComparer.OrdinalIgnoreCase);
        var paare = plan
            .SelectMany(s => s.Programm.Eintrag.Nach.Where(offen.ContainsKey).Select(v => (Vorher: offen[v], Danach: s.Programm.Name)))
            .GroupBy(p => p.Vorher)
            .Select(g => "  • " + g.Key + " vor " + string.Join(", ", g.Select(p => p.Danach)))
            .ToList();
        return paare.Count == 0 ? ""
            : "\n\nHinweis: Diese Updates bauen auf CLI-kritischen auf, die noch offen sind. Am besten zuerst den Knopf "
              + "„⚠ CLI-kritische Updates“:\n" + string.Join("\n", paare);
    }

    /// <summary>
    /// Runs a batch plan inside one exclusive ownership. The UpdateZentrale itself goes first and
    /// alone: its script restarts the app, so the rest is stored and continued by the new instance.
    /// A plan from the CLI button was confirmed with its question; any other plan that still holds
    /// CLI-critical steps stops before them once and asks. The phases run one after the other; within a phase, entries marked "parallel"
    /// run in a second lane beside the serial one (winget, npm, scripts).
    /// </summary>
    /// <param name="versatz">Steps already done before a restart: positions continue the original plan.</param>
    /// <param name="planGroesse">Size of the original plan (0 = this plan).</param>
    /// <param name="cliBestaetigt">The user just confirmed the CLI-critical updates -- the phase does not ask again.</param>
    private async Task SammelAusfuehrenAsync(List<Sammelplan.Schritt> plan, string sammelId, int versatz = 0, int planGroesse = 0,
                                             bool cliBestaetigt = false)
    {
        // Acquired only now: the question before is modal, and whatever started meanwhile wins.
        using var besitz = _koordination.SammelBeginnen();
        if (besitz is null)
        {
            KopfStatus = "Updates gehen erst, wenn der laufende Vorgang fertig ist.";
            SammelAbgewiesen("sammelupdate");
            return;
        }

        var gesamtZahl = Math.Max(planGroesse, plan.Count + versatz);
        var laufName = cliBestaetigt ? "CLI-kritische Updates" : "Updates";
        LaeuftSammelvorgang = true;
        LaufArt = "installation";
        var gesamt = System.Diagnostics.Stopwatch.StartNew();
        var laeufe = new List<SammelLauf>();
        // All continuations run on the UI thread (WPF context), so these lists need no locks.
        var laufend = new List<(string Name, string Zeile)>();
        var fertig = 0;
        var cliHinweis = "";
        var uebergabeHinweise = new List<string>();
        var offeneFehler = new List<(ProgrammEintrag Eintrag, UpdateBericht Bericht)>();
        var probleme = new List<string>();   // "Name: reason" of every update not confirmed installed
        var gescheitert = new HashSet<string>(StringComparer.OrdinalIgnoreCase);   // ids that did not get through, see EinerAsync
        // Failures go to a session at once. Only while the own tools and the CLI-critical updates are
        // still ahead do they wait: those steps ask to close all terminals and would end that session.
        // In a CLI-button run every CLI-critical step holds them too, whatever its phase (1.3.134 classification).
        bool Haelt(Sammelplan.Schritt s) => s.Phase <= Sammelplan.PhaseCli || (cliBestaetigt && s.Programm.Eintrag.IstCliKritisch);
        var fehlerHalten = plan.Any(Haelt);
        var uebergabeLaeuft = false;   // what fails during a launcher start goes into the next, shared session
        string? abschlussStatus = null;
        PruefGesamt = Math.Max(plan.Count, 1);
        PruefFertig = 0;
        using var vorgang = Diagnose.VorgangBeginnen("sammelupdate", null, laufName + ": " + string.Join(", ", plan.Select(s => s.Programm.Eintrag.Id)));
        Protokollierung.SammellaufSchreiben(new
        {
            sammelId, ereignis = versatz == 0 ? "plan" : "fortsetzung", zeit = DateTime.Now, versatz, planGroesse = gesamtZahl,
            plan = plan.Select((s, i) => new { position = versatz + i + 1, id = s.Programm.Eintrag.Id, phase = s.Phase, parallel = s.Parallel,
                                               erwartetSekunden = Math.Round(s.Programm.ErwarteteDauerSekunden), gemessen = s.Programm.DauerGemessen })
        });

        void Anzeigen()
        {
            PruefFertig = fertig;
            KopfStatus = laufName + ": " + (versatz + fertig) + " von " + gesamtZahl + " fertig, " + laufend.Count + " laufen gerade"
                         + " – seit " + Protokollierung.DauerText(gesamt.Elapsed.TotalSeconds) + "." + cliHinweis + UebergabeText();
            LaufDetail = string.Join("\n", laufend.Select(l => l.Zeile));
        }

        string UebergabeText() => string.Concat(uebergabeHinweise.Select(h => "  ·  " + h));

        void FehlerFreigeben()
        {
            if (fehlerHalten)
            {
                fehlerHalten = false;
                foreach (var s in plan) s.Programm.AktionsstandMelden();   // a cancelled card's hand-over button may open now
            }
            if (uebergabeLaeuft || offeneFehler.Count == 0) return;
            uebergabeLaeuft = true;
            var faelle = offeneFehler.ToList();
            offeneFehler.Clear();
            _ = FehlerUebergebenAsync(faelle);
        }

        // Fire and forget: a slow launcher must hold up neither the other updates nor the batch's ownership.
        async Task FehlerUebergebenAsync(List<(ProgrammEintrag Eintrag, UpdateBericht Bericht)> faelle)
        {
            string hinweis;
            var problem = false;
            try
            {
                var ergebnis = await ClaudeUebergabe.AutomatischStartenAsync(faelle, _einstellungen);
                problem = ergebnis.Problem is not null;
                hinweis = ergebnis.Problem
                          ?? (ergebnis.Gestartet
                              ? "Fehler von " + string.Join(", ", faelle.Select(f => f.Bericht.Name)) + " automatisch an Claude Code übergeben."
                              : ClaudeUebergabe.SperrHinweis);
            }
            catch (Exception diagAusnahme)
            {
                Diagnose.Gefangen(diagAusnahme, "uebergabe", Schwere.Warnung);
                hinweis = "Übergabe an Claude Code fehlgeschlagen: " + diagAusnahme.Message;
                problem = true;
            }

            if (!uebergabeHinweise.Contains(hinweis))
            {
                uebergabeHinweise.Add(hinweis);
                if (abschlussStatus is null) Anzeigen();
                else if (KopfStatus == abschlussStatus) KopfStatus = abschlussStatus = abschlussStatus + "  ·  " + hinweis;
                // Something else ran meanwhile: leave its status alone, unless the repair did not start at all.
                else if (problem) KopfStatus += "  ·  " + hinweis;
            }

            uebergabeLaeuft = false;
            if (!fehlerHalten) FehlerFreigeben();
        }

        void Abschluss(string ereignis) => Protokollierung.SammellaufSchreiben(new
        {
            sammelId, ereignis, zeit = DateTime.Now, gesamtSekunden = Math.Round(gesamt.Elapsed.TotalSeconds, 1), laeufe = laeufe.ToList()
        });

        async Task<UpdateBericht?> EinerAsync(Sammelplan.Schritt s)
        {
            var position = versatz + plan.IndexOf(s) + 1;
            if (Sammelplan.WartetAufGescheitertes(s.Programm.Eintrag, gescheitert) is { } vorId)
            {
                var vorName = plan.FirstOrDefault(x => x.Programm.Eintrag.Id.Equals(vorId, StringComparison.OrdinalIgnoreCase))?.Programm.Name ?? vorId;
                gescheitert.Add(s.Programm.Eintrag.Id);
                lock (probleme) probleme.Add(s.Programm.Name + ": ausgelassen, wartet auf " + vorName);
                Diagnose.Ereignis(Schwere.Warnung, "sammel", "sammel.ausgelassen", s.Programm.Name + " ausgelassen: " + vorName + " ist nicht durchgelaufen.", sammelId);
                fertig++;
                Anzeigen();
                laeufe.Add(new SammelLauf(position, s.Programm.Eintrag.Id, s.Phase, s.Parallel, DateTime.Now, DateTime.Now, 0,
                                          "ausgelassen, wartet auf " + vorName, Math.Round(s.Programm.ErwarteteDauerSekunden)));
                return null;
            }
            laufend.Add((s.Programm.Name, "▶ " + s.Programm.Name + "  ·  Position " + position + " von " + gesamtZahl
                                          + "  ·  " + Sammelplan.PhasenName(s.Phase) + (s.Parallel ? " (parallel)" : "")
                                          + "  ·  gestartet " + DateTime.Now.ToString("HH:mm:ss")
                                          + "  ·  erwartet ≈ " + Protokollierung.DauerText(s.Programm.ErwarteteDauerSekunden)));
            Anzeigen();
            var uhr = System.Diagnostics.Stopwatch.StartNew();
            var beginn = DateTime.Now;
            UpdateBericht? bericht = null;
            try
            {
                bericht = await s.Programm.AktualisierenImSammelAsync(besitz, new SammelKontext(sammelId, s.Phase, position));
                if (bericht is not null && ClaudeUebergabe.AutomatischRelevant(bericht))
                {
                    offeneFehler.Add((s.Programm.Eintrag, bericht));
                    if (!fehlerHalten) FehlerFreigeben();
                }
                if (bericht is { Ergebnis: LaufErgebnis.Abgebrochen }) s.Programm.ImSammelFreigeben(() => !fehlerHalten);
                return bericht;
            }
            finally
            {
                if (bericht is null || bericht.IstFehler || bericht.Ergebnis == LaufErgebnis.Abgebrochen)
                {
                    gescheitert.Add(s.Programm.Eintrag.Id);
                    lock (probleme) probleme.Add(s.Programm.Name + ": " + Grund(bericht));
                }
                laufend.RemoveAll(l => l.Name == s.Programm.Name);
                fertig++;
                Anzeigen();
                laeufe.Add(new SammelLauf(position, s.Programm.Eintrag.Id, s.Phase, s.Parallel, beginn, DateTime.Now,
                                          Math.Round(uhr.Elapsed.TotalSeconds, 1), bericht?.ErgebnisText ?? "ohne Bericht",
                                          Math.Round(s.Programm.ErwarteteDauerSekunden)));
            }
        }

        var ende = "abgeschlossen";
        try
        {
            var rest = plan;
            var selbst = plan.FirstOrDefault(s => s.Programm.Eintrag.Id.Equals(Sammelplan.SelbstId, StringComparison.OrdinalIgnoreCase));
            if (selbst is not null)
            {
                rest = plan.Where(s => s != selbst).ToList();
                // Stored BEFORE the run: the script's helper ends this process shortly after "started".
                _einstellungen.SammelFortsetzen = rest.Count == 0 ? null
                    : new SammelFortsetzung
                    {
                        SammelId = sammelId, Zeit = DateTime.Now, Versatz = versatz + 1, PlanGroesse = gesamtZahl,
                        ProgrammIds = rest.Select(s => s.Programm.Eintrag.Id).ToList(), CliBestaetigt = cliBestaetigt
                    };
                _einstellungen.Speichern();
                AusgewaehltesProgramm = selbst.Programm;
                var bericht = await EinerAsync(selbst);

                // Only a real "started" restarts the app: the self-update is reported as pending
                // (the new build is copied in after this process ends). Anything else -- no, no
                // answer, failure, nothing to do -- carries on here at once.
                if (bericht is { Ergebnis: LaufErgebnis.Ausstehend })
                {
                    ende = "selbstupdate";
                    Abschluss("selbstupdate-neustart");   // written now: this process will not reach the finally
                    KopfStatus = rest.Count == 0
                        ? "Die UpdateZentrale startet in der neuen Fassung neu …"
                        : "Die UpdateZentrale startet neu und setzt die übrigen " + rest.Count + " Updates danach fort …";
                    LaufDetail = "";
                    vorgang.Beenden("selbstupdate", KopfStatus);
                    // Everything of this run is written (report, restart line): end the app, the
                    // script's helper is waiting for exactly this process to go.
                    await Selbstupdate.AppBeendenAsync();
                    await Task.Delay(TimeSpan.FromSeconds(90));
                    // Still alive: the restart did not happen -- this instance carries on itself.
                    ende = "abgeschlossen";
                    Diagnose.Ereignis(Schwere.Warnung, "sammel", "sammel.kein_neustart", "Kein Neustart nach dem Selbst-Update – der Sammellauf geht hier weiter.", sammelId);
                }
                _einstellungen.SammelFortsetzen = null;
                _einstellungen.Speichern();
            }

            void HalteSchrittFertig(int erledigt)
            {
                if (!rest.Any(s => s.Phase > erledigt && Haelt(s))) FehlerFreigeben();
            }

            HalteSchrittFertig(0);   // nothing critical at all, or only the self-update that just ran
            foreach (var phase in rest.GroupBy(s => s.Phase).OrderBy(g => g.Key))
            {
                var schritte = phase.ToList();

                // The one moment the CLIs have to be closed: right before the updates that can end
                // their sessions. "No" leaves them open for a later click; the rest goes on.
                if (phase.Key == Sammelplan.PhaseCli && !cliBestaetigt)
                {
                    LaufDetail = "";
                    var frage = "Jetzt kommen die CLI-kritischen Updates:\n\n"
                                + string.Join("\n", schritte.Select(s => "  • " + s.Programm.Name + " – " + s.Programm.Eintrag.CliKritischGrund + (s.Programm.IstHauptversionsSprung ? "  (neue Hauptversion " + s.Programm.VerfuegbareVersion + ")" : "")))
                                + "\n\nSchließe jetzt Claude Code, Codex, OpenCode und alle Terminalfenster und klicke dann auf „Ja“."
                                + "\n„Nein“ überspringt sie (sie bleiben offen); die übrigen Updates laufen weiter.";
                    if (!Dialoge.Fragen(frage, "CLI-kritische Updates jetzt installieren?"))
                    {
                        Diagnose.Ereignis(Schwere.Info, "sammel", "sammel.cli_uebersprungen", schritte.Count + " CLI-kritische Updates übersprungen.", sammelId);
                        Protokollierung.SammellaufSchreiben(new { sammelId, ereignis = "cli-uebersprungen", zeit = DateTime.Now, ids = schritte.Select(s => s.Programm.Eintrag.Id) });
                        fertig += schritte.Count;
                        foreach (var s in schritte) gescheitert.Add(s.Programm.Eintrag.Id);
                        cliHinweis = "  ·  CLI-kritische Updates übersprungen – sie bleiben offen.";
                        Anzeigen();
                        HalteSchrittFertig(phase.Key);
                        continue;
                    }
                }

                var seriell = schritte.Where(s => !s.Parallel).ToList();
                var parallel = schritte.Where(s => s.Parallel).ToList();

                async Task SeriellAsync()
                {
                    foreach (var s in seriell)
                    {
                        AusgewaehltesProgramm = s.Programm;
                        await EinerAsync(s);
                    }
                }

                async Task ParallelAsync()
                {
                    using var bahn = new SemaphoreSlim(3);
                    await Task.WhenAll(parallel.Select(async s =>
                    {
                        await bahn.WaitAsync();
                        try { await EinerAsync(s); }
                        finally { bahn.Release(); }
                    }));
                }

                await Task.WhenAll(SeriellAsync(), ParallelAsync());

                if (phase.Key == Sammelplan.PhaseCli && rest.Any(s => s.Phase > Sammelplan.PhaseCli)
                    && !rest.Any(s => s.Phase > Sammelplan.PhaseCli && s.Programm.Eintrag.IstCliKritisch))
                {
                    cliHinweis = "  ✔ CLI-kritische Updates sind durch – du kannst im CLI weiterarbeiten.";
                    Anzeigen();
                    Diagnose.Ereignis(Schwere.Info, "sammel", "sammel.cli_fertig", KopfStatus, sammelId);
                }

                HalteSchrittFertig(phase.Key);
            }

            KopfStatus = laufName + " sind durchgelaufen (" + Protokollierung.DauerText(gesamt.Elapsed.TotalSeconds) + ")"
                         + (probleme.Count == 0 ? "." : " – nicht installiert: " + string.Join("; ", probleme) + ".")
                         + (cliHinweis.Contains("übersprungen") ? cliHinweis : "")
                         + (cliBestaetigt ? "  ✔ Du kannst im CLI weiterarbeiten." : "")
                         + UebergabeText();
            vorgang.Beenden("abgeschlossen", KopfStatus);

        }
        finally
        {
            Abschluss(ende);
            LaeuftSammelvorgang = false;
            LaufArt = null;
            LaufDetail = "";
            SortierungAnwenden();
            // Also after an exception in the batch: what is still held must not get lost with it.
            abschlussStatus = KopfStatus;
            FehlerFreigeben();
            foreach (var s in plan) s.Programm.ImSammelFreigeben(null);
        }
    }

    /// <summary>
    /// After the UpdateZentrale updated itself inside a batch run, the new instance continues
    /// the stored rest -- once, and only if it is fresh. The user agreed to the whole batch already;
    /// the CLI-critical phase still asks its own question.
    /// </summary>
    private async Task SammelFortsetzenAsync()
    {
        var offen = _einstellungen.SammelFortsetzen;
        if (offen is null) return;
        _einstellungen.SammelFortsetzen = null;
        _einstellungen.Speichern();
        if (DateTime.Now - offen.Zeit > TimeSpan.FromMinutes(30))
        {
            Diagnose.Ereignis(Schwere.Warnung, "sammel", "sammel.fortsetzung_verfallen",
                              offen.ProgrammIds.Count + " Updates nicht fortgesetzt, der Sammellauf ist älter als 30 min: " + string.Join(", ", offen.ProgrammIds), offen.SammelId);
            KopfStatus += "  ·  Der Sammellauf von " + offen.Zeit.ToString("HH:mm") + " Uhr wurde nicht fortgesetzt (zu lange her) – offene Updates bitte neu starten.";
            return;
        }

        KatalogAuffrischen();
        var plan = Sammelplan.Planen(Programme.Where(p => p.HatUpdate && offen.ProgrammIds.Contains(p.Eintrag.Id, StringComparer.OrdinalIgnoreCase)
                                                          && !p.Eintrag.Id.Equals(Sammelplan.SelbstId, StringComparison.OrdinalIgnoreCase)));
        // The fresh startup check decides the plan: a program whose check just failed cannot be
        // part of it, and the user agreed to it -- so it is named instead of dropped silently.
        var ausgefallen = Programme.Where(p => offen.ProgrammIds.Contains(p.Eintrag.Id, StringComparer.OrdinalIgnoreCase)
                                               && p.Zustand is UpdateZustand.Fehler or UpdateZustand.Unbekannt)
                                   .Select(p => p.Name).ToList();
        Diagnose.Ereignis(Schwere.Info, "sammel", "sammel.fortsetzung", plan.Count + " Updates nach dem Selbst-Update fortgesetzt.", offen.SammelId);
        if (plan.Count > 0) await SammelAusfuehrenAsync(plan, offen.SammelId, offen.Versatz, offen.PlanGroesse, offen.CliBestaetigt);
        if (ausgefallen.Count > 0)
            KopfStatus += "  ·  Nicht fortgesetzt, Prüfung gescheitert: " + string.Join(", ", ausgefallen);
    }

    /// <summary>Batch buttons and "reload" are only usable while nothing at all is running.</summary>
    public bool SammelMoeglich => !_koordination.Belegt;

    private void AufKoordinationGeaendert(object? sender, EventArgs e)
    {
        var dispatcher = System.Windows.Application.Current?.Dispatcher;
        if (dispatcher is null || dispatcher.CheckAccess()) OnPropertyChanged(nameof(SammelMoeglich));
        else dispatcher.BeginInvoke(() => OnPropertyChanged(nameof(SammelMoeglich)));
    }

    [RelayCommand]
    private void KatalogNeuLaden()
    {
        // Reloading throws the cards away. A card whose update is still running would vanish
        // mid-run -- its result never shown, and a second run of the same installer possible
        // from the fresh card.
        if (_koordination.Belegt || LaeuftSammelvorgang || Programme.Any(p => p.IstBeschaeftigt))
        {
            KopfStatus = "Neu laden geht erst, wenn alle laufenden Prüfungen und Updates fertig sind.";
            SammelAbgewiesen("katalog-neu-laden");
            return;
        }

        KatalogLaden();
        KopfStatus = "Katalog neu geladen – " + Programme.Count + " Programme.";
    }

    /// <summary>Opens programs.json so a new program can be added without touching the app.</summary>
    [RelayCommand]
    private void KatalogOeffnen()
    {
        try
        {
            using var _ = Process.Start(new ProcessStartInfo { FileName = Pfade.KatalogDatei, UseShellExecute = true });
        }
        catch (Exception ex)
        {
            Diagnose.Ausnahme(ex, "ui", "Katalog öffnen");
            Dialoge.Hinweis("Der Katalog ließ sich nicht öffnen: " + ex.Message);
        }
    }

    /// <summary>One program of a batch as written to sammellaeufe.jsonl.</summary>
    private sealed record SammelLauf(int Position, string Id, int Phase, bool Parallel, DateTime Beginn, DateTime Ende,
                                     double Sekunden, string Ergebnis, double ErwartetSekunden);

    private static void SammelAbgewiesen(string art)
        => Diagnose.Ereignis(Schwere.Warnung, "sammel", "start.abgewiesen", art + " abgewiesen: es läuft bereits ein Vorgang.", art);

    /// <summary>A diagnostics problem must be visible, not only in a file nobody reads.</summary>
    private void AufDiagnoseWarnung(string text)
    {
        var dispatcher = System.Windows.Application.Current?.Dispatcher;
        if (dispatcher is null || dispatcher.CheckAccess()) KopfStatus = "Diagnose-Warnung: " + text;
        else dispatcher.BeginInvoke(() => KopfStatus = "Diagnose-Warnung: " + text);
    }

    /// <summary>Opens the folder with daily logs, structured diagnostics and the update history.</summary>
    [RelayCommand]
    private void DiagnoseOeffnen()
    {
        if (!Protokollierung.OrdnerOeffnen())
            Dialoge.Hinweis("Der Diagnoseordner ließ sich nicht öffnen:\n" + Protokollierung.Ordner
                            + "\n\nDer Grund steht im Diagnoseprotokoll.");
    }

    [ObservableProperty] private bool _exportLaeuft;

    /// <summary>
    /// Builds the masked diagnostics ZIP off the UI thread, then shows it selected in Explorer.
    /// A failure is shown and recorded; it never touches a running update.
    /// </summary>
    [RelayCommand]
    private async Task DiagnoseExportierenAsync()
    {
        if (ExportLaeuft) return;
        ExportLaeuft = true;
        using var vorgang = Diagnose.VorgangBeginnen("diagnose-export", null, "Diagnosepaket erstellen");
        try
        {
            var katalog = Programme.Select(p => p.Eintrag).ToList();
            var laufzeit = Diagnose.Laufzeitinfo();
            var pfad = await Task.Run(() => DiagnoseExport.Erstellen(Protokollierung.Ordner, DiagnoseExport.ExportOrdner,
                DateTime.Now, katalog, laufzeit));
            vorgang.Beenden("erstellt", pfad);
            KopfStatus = "Diagnosepaket erstellt: " + pfad;
            try
            {
                using var _ = Process.Start(new ProcessStartInfo("explorer.exe", "/select,\"" + pfad + "\"") { UseShellExecute = true });
            }
            catch (Exception ex)
            {
                Diagnose.Ausnahme(ex, "ui", "Explorer für das Diagnosepaket", Schwere.Warnung);
                Dialoge.Hinweis("Das Diagnosepaket liegt hier:\n" + pfad);
            }
        }
        catch (Exception ex)
        {
            Diagnose.Ausnahme(ex, "ui", "Diagnosepaket erstellen");
            vorgang.Beenden("Ausnahme", ex.Message, Schwere.Fehler);
            Dialoge.Hinweis("Das Diagnosepaket ließ sich nicht erstellen:\n" + ex.Message);
        }
        finally
        {
            ExportLaeuft = false;
        }
    }

    [RelayCommand]
    private void ZustaendeAuffrischen()
    {
        foreach (var p in Programme) p.ZustandAktualisieren();
        KopfStatus = "Laufende Programme und Autostart wurden neu eingelesen.";
    }
}
