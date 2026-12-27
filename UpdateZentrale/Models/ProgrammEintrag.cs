using System.Text.Json.Serialization;

namespace UpdateZentrale.Models;

/// <summary>
/// One catalog entry from programs.json. Adding a program means adding an object here -- never
/// touching code -- which is why every provider-specific field lives on this single type instead
/// of in a subclass hierarchy.
/// </summary>
public sealed class ProgrammEintrag
{
    public string Id { get; set; } = "";
    public string Name { get; set; } = "";
    public string Gruppe { get; set; } = "Weitere";
    public string Beschreibung { get; set; } = "";

    /// <summary>winget | msstore | cli | reposkript</summary>
    public string Art { get; set; } = "winget";

    public string? WingetId { get; set; }

    /// <summary>
    /// The winget source the package comes from. Naming it keeps winget from also asking the
    /// Store source for every query, which took 45 to 95 seconds per program. Empty = all sources.
    /// </summary>
    public string? WingetQuelle { get; set; } = "winget";

    /// <summary>
    /// Selects the installed package by display name instead of by id. winget only matches an id
    /// against packages it can correlate by id; one installed outside winget (PowerShell's MSI)
    /// answers "no installed package" to --id, yet shows up -- with that same id -- under --name.
    /// The row is still anchored on <see cref="WingetId"/>, so a loose name cannot pick a stranger.
    /// </summary>
    public string? WingetName { get; set; }

    /// <summary>
    /// Updates with "winget install --id … --exact" instead of "upgrade". "upgrade" only acts on
    /// packages winget correlates, and for PowerShell's MSI it answers "no installed package" even
    /// with --name. Installing the newer MSI performs the in-place major upgrade itself.
    /// </summary>
    public bool WingetUpdatePerInstall { get; set; }

    /// <summary>
    /// Start of the DisplayName in the Windows uninstall list (ARP) for a package winget cannot
    /// correlate at all: neither by id nor by name. The Windows SDK installed by Visual Studio
    /// (10.1.26100.9457) is newer than every winget manifest, so no ProductCode matches and
    /// "winget list/upgrade --id" answer 0x8A150014. With this set the check reads the installed
    /// version from the registry and compares it with the newest winget version; the update then
    /// runs as "winget install" -- and only when the registry version is provably older.
    /// </summary>
    public string? ArpName { get; set; }

    /// <summary>
    /// Index of the first version component that counts when comparing the ARP version with the
    /// winget version (default 0 = all). The SDK registers 10.1.26100.x, winget names 10.0.26100.x:
    /// with 2 only "26100.x" is compared, so the 10.1 vs 10.0 prefix cannot make it current forever.
    /// </summary>
    public int ArpVergleichAb { get; set; }

    /// <summary>
    /// Only winget: a file that names the installed version more exactly than winget's table, read with
    /// <see cref="VersionsDateiMuster"/> (group 1). Android Studio registers "2026.2" for every 2026.2.x
    /// build, while its product-info.json says "AndroidStudio2026.2.1". With such a file the offer's extra
    /// build digits ("2026.2.1.8") count as the same release; without one the table is compared as is, so
    /// Git's "2.56.1" against "2.56.1.2" (Git for Windows .windows.2) stays a real update (12.12.2026).
    /// When the table names the same release more exactly (Android Studio registers "2026.2.3.6" since December
    /// 2026), the table wins, so patches show as well. The chosen value is the fingerprint too. Named but
    /// unreadable: the card is "unknown", never an update.
    /// </summary>
    public string? VersionsDatei { get; set; }
    public string? VersionsDateiMuster { get; set; }

    /// <summary>
    /// Pins the installer type of the update run ("wix" = MSI). Without it winget picks the
    /// manifest's preferred one -- for PowerShell the MSIX bundle, which landed beside the MSI
    /// install as a second PowerShell instead of replacing it.
    /// </summary>
    public string? WingetInstallerTyp { get; set; }
    public string? AppxName { get; set; }
    public string? PackageFamilyName { get; set; }

    /// <summary>Application id inside the MSIX package; almost always "App".</summary>
    public string? AppxAnwendungsId { get; set; }

    /// <summary>Store product id (e.g. 9PLM9XGG6VKS), used for the silent msstore upgrade.</summary>
    public string? StoreProduktId { get; set; }

    /// <summary>True when this entry is a packaged (MSIX) app rather than a plain exe.</summary>
    [JsonIgnore]
    public bool IstPaketApp => !string.IsNullOrWhiteSpace(PackageFamilyName);

    /// <summary>
    /// Publisher hash from the package family name. Every install folder of that package under
    /// WindowsApps carries it, which makes it a reliable way to tell a packaged app's processes
    /// apart from a same-named CLI.
    /// </summary>
    [JsonIgnore]
    public string? PaketKennung
    {
        get
        {
            if (string.IsNullOrWhiteSpace(PackageFamilyName)) return null;
            var teil = PackageFamilyName.Split('_').LastOrDefault();
            return string.IsNullOrWhiteSpace(teil) ? null : teil;
        }
    }

    public string ExePfad { get; set; } = "";

    /// <summary>
    /// Weitere Orte, an denen dasselbe Programm liegen kann. Dieselbe programs.json laeuft auf
    /// mehreren Rechnern, und dort unterscheiden sich die Installationswege: die CLIs kommen mal vom
    /// nativen Installer, mal als npm-Shim. Statt den Katalog je Rechner zu gabeln, gewinnt der erste Pfad, den es
    /// wirklich gibt.
    /// </summary>
    public List<string> ExePfadAlternativen { get; set; } = new();

    /// <summary>
    /// Der Katalog-Pfad, der auf diesem Rechner existiert -- unaufgeloest, damit die Aufrufer
    /// weiterhin selbst <see cref="Services.Pfade.Aufloesen"/> anwenden. Gibt es keinen, bleibt es
    /// bei <see cref="ExePfad"/>, damit die Fehlermeldung den erwarteten Ort nennt.
    /// </summary>
    [JsonIgnore]
    public string ExePfadWirksam
    {
        get
        {
            if (ExePfadAlternativen.Count == 0) return ExePfad;
            foreach (var kandidat in new[] { ExePfad }.Concat(ExePfadAlternativen))
            {
                if (string.IsNullOrWhiteSpace(kandidat)) continue;
                var aufgeloest = Services.Pfade.Aufloesen(kandidat);
                if (!string.IsNullOrEmpty(aufgeloest) && System.IO.File.Exists(aufgeloest)) return kandidat;
            }
            return ExePfad;
        }
    }

    /// <summary>
    /// Blendet den Eintrag aus, wenn auf diesem Rechner keiner der Pfadkandidaten existiert. Für
    /// Programme, die nur auf einem Teil der Rechner benutzt werden: derselbe Katalog bleibt für
    /// alle gültig, ohne auf einem Gerät eine Karte "Nicht installiert" stehen zu lassen.
    /// </summary>
    public bool AusblendenWennFehlt { get; set; }

    /// <summary>
    /// Presence marker for entries without a launchable exe (the OpenCode fix build: its exe sits
    /// in a versioned folder, current.json points to it). Counts for <see cref="AufDiesemRechnerVorhanden"/>
    /// only -- never started, never flagged as admin.
    /// </summary>
    public string? VorhandenPfad { get; set; }

    [JsonIgnore]
    public bool AufDiesemRechnerVorhanden
    {
        get
        {
            foreach (var kandidat in new[] { ExePfad, VorhandenPfad ?? "" }.Concat(ExePfadAlternativen))
            {
                if (string.IsNullOrWhiteSpace(kandidat)) continue;
                var aufgeloest = Services.Pfade.Aufloesen(kandidat);
                if (!string.IsNullOrEmpty(aufgeloest) && System.IO.File.Exists(aufgeloest)) return true;
            }
            return false;
        }
    }

    public string? VersionsArgumente { get; set; }
    public string? UpdateArgumente { get; set; }
    public string? PruefArgumente { get; set; }

    /// <summary>
    /// Exit codes of the check run that still mean "the answer is valid". rustup check ends with
    /// 100 exactly when updates are pending; without this, every pending update read as failure.
    /// </summary>
    public List<int> PruefExitCodes { get; set; } = new() { 0 };

    /// <summary>Only lines after the first line containing this marker count as planned updates.</summary>
    public string? PruefAbschnitt { get; set; }

    /// <summary>
    /// Regex for a planned-update line, replacing the default arrow test -- for tools that list
    /// updates as a table (sdkmanager: "emulator | 36.4.10 | 37.2.12").
    /// </summary>
    public string? PruefZeilenMuster { get; set; }

    /// <summary>
    /// Text that only a complete answer of the check contains (sdkmanager: "Available Packages"). Without it an empty list
    /// is "unknown", never "nothing pending".
    /// </summary>
    public string? PruefNachweis { get; set; }

    /// <summary>
    /// A different program for the update run than for the version query: the npm packages report
    /// their version themselves (firebase.cmd --version) but are updated through npm.cmd.
    /// </summary>
    public string? UpdateExePfad { get; set; }

    public string? NpmPaket { get; set; }

    /// <summary>
    /// npm packages whose install scripts must run although ~/.npmrc says ignore-scripts=true
    /// (claude-code places its native claude.exe in postinstall). After every update of a global
    /// npm install they are rebuilt with --ignore-scripts=false --allow-scripts=&lt;these&gt;; npm 12
    /// needs both switches, and only the named packages run scripts.
    /// See bugs/bug-cases/2026-12-08-updatezentrale-npm-ignore-scripts-claude-platzhalter.md.
    /// </summary>
    public List<string> NpmSkripte { get; set; } = new();
    /// <summary>Plain-text URL whose body names the newest version (e.g. Kimi Code's CDN "latest").</summary>
    public string? VersionsUrl { get; set; }
    public string? StartArgumente { get; set; }

    /// <summary>Check output lists updates as "alt -> neu"; counting arrows tells us how many.</summary>
    public bool PfeilZaehlen { get; set; }

    public int ZeitlimitMinuten { get; set; } = 20;

    public string? RepoOrdner { get; set; }
    public string? Skript { get; set; }
    public string? SkriptArgumente { get; set; }
    /// <summary>
    /// Script option that builds a given commit straight from git (git archive), e.g. "-Quelle". Used when
    /// foreign work in the shared checkout (conflicts, overlapping changes) blocks the fast-forward: the
    /// script then builds origin/main without touching the working tree. The script records the built
    /// commit next to the exe (<see cref="Providers.RepoSkriptAktualisierer.GebautAusDatei"/>).
    /// </summary>
    public string? QuellArgument { get; set; }
    public string? StatusPraefix { get; set; }
    public string? ProjektDatei { get; set; }
    public int DialogWartezeitSekunden { get; set; } = 300;

    public List<string> Prozesse { get; set; } = new();
    public List<string> HelferProzesse { get; set; } = new();
    public bool BeendenVorUpdate { get; set; }
    public bool NeuStartenNachUpdate { get; set; }

    /// <summary>
    /// Foreign processes that hold this update's files and must not be ended (a vendor's SYSTEM
    /// task). Unlike <see cref="HelferProzesse"/> the update waits for them; matched by name only.
    /// </summary>
    public List<string> WarteAufProzesse { get; set; } = new();

    /// <summary>How long an update waits for <see cref="WarteAufProzesse"/> before it gives up.</summary>
    public int WarteMinuten { get; set; } = 90;

    /// <summary>
    /// Optional: only <see cref="WarteAufProzesse"/> whose exe lies in this folder count (Git: its
    /// own bash/sh/mintty, not WSL's bash.exe or an MSYS2 shell). A path that cannot be read counts.
    /// </summary>
    public string? WarteOrdner { get; set; }

    /// <summary>
    /// What the user has to do when the wait ran out, instead of "try again later": Git's bash belongs to open Claude Code
    /// and Git Bash windows, and those never end by themselves.
    /// </summary>
    public string? WarteHinweis { get; set; }

    /// <summary>
    /// Regex on a failed run's output that means "a blocker collided": that run is repeated once
    /// after waiting. A process that merely happens to run is no evidence -- a killed installer may
    /// still be working, and repeating would start a second one next to it.
    /// </summary>
    public string? SperrFehlerMuster { get; set; }

    public string? Hinweis { get; set; }

    /// <summary>Text of the "pending" band instead of the default "restart the program" wording.</summary>
    public string? UebernahmeText { get; set; }

    /// <summary>
    /// Obsolete and without effect: major version jumps run with the collective buttons like any
    /// other update. Still read so that older catalogs stay valid.
    /// </summary>
    public bool HauptversionNurPerKlick { get; set; }

    /// <summary>
    /// Expected update duration in seconds until real runs were measured (verlauf.jsonl). Without
    /// it a quarter of the time limit stands in. Only orders the batch and the duration sort.
    /// </summary>
    public int? DauerSchaetzungSekunden { get; set; }

    /// <summary>
    /// Always the last update of "install all", whatever its duration: the App Installer replaces
    /// winget itself, and every winget call after it in the same batch would hit a half-swapped tool.
    /// </summary>
    public bool Zuletzt { get; set; }

    /// <summary>
    /// May run in the parallel lane of "install all": a self-updater that touches only its own
    /// folder and shares no lock, tree or runtime with another entry. Explicit on purpose -- guessed
    /// from the command line it put the Android SDK (needs the JDK being replaced) into the parallel
    /// lane.
    /// </summary>
    public bool Parallel { get; set; }

    /// <summary>
    /// Ids that must be updated before this one when both are in the same run: sdkmanager needs
    /// the new JDK, the npm tools the new Node. Only orders a run; it never pulls an update into one.
    /// </summary>
    public List<string> Nach { get; set; } = new();

    /// <summary>
    /// Regex whose group 1 is the installed version in the output of <see cref="VersionsArgumente"/>.
    /// Without it the first "x.y.z" wins -- for "gradle --version" that is Kotlin's version as soon
    /// as Gradle itself has only two parts ("9.7").
    /// </summary>
    public string? VersionsMuster { get; set; }

    /// <summary>Same for the body of <see cref="VersionsUrl"/> (Gradle's JSON names "version": "9.7").</summary>
    public string? VersionsUrlMuster { get; set; }

    /// <summary>
    /// <see cref="VersionsUrl"/> is a JSON manifest with "url" and "sha512"/"sha256" of the program
    /// file itself (Antigravity's auto-updater). When the tool's own update fails, the app fetches
    /// that file by IPv4 with curl, checks the hash and swaps the exe -- the tool's own downloader
    /// picks IPv6 by itself and stalls on this network ("download interrupted").
    /// </summary>
    public bool ErsatzDownload { get; set; }

    /// <summary>
    /// Why this update can end a running CLI session (Claude Code, Codex, a terminal window).
    /// Set = the card is marked, and "install all" holds it back for a second step that runs
    /// only once the CLIs are closed.
    /// </summary>
    public string? CliRisiko { get; set; }

    /// <summary>
    /// Git only: stop every "git fsmonitor--daemon" before each update call. They run from Git's
    /// folder, one per repo, and make the silent installer abort (0x8A150006, 12.12.2026).
    /// </summary>
    public bool FsmonitorStoppen { get; set; }

    [JsonIgnore]
    public bool KannCliBeenden => !string.IsNullOrWhiteSpace(CliRisiko);

    /// <summary>
    /// Why the update belongs to the "CLI-critical" button and gets the warning on its card (as on the
    /// Mac, 1.0.54). Cautious: besides <see cref="CliRisiko"/> every restart of a program, the own tools
    /// (they rebuild and restart), the cards that start a CLI session of their own, and everything from
    /// "Entwicklung …" (swaps languages, SDKs and tools that running builds and sessions use -- the effect
    /// is unclear, so critical). Independent of security urgency. The batch phases keep using
    /// <see cref="KannCliBeenden"/>.
    /// </summary>
    [JsonIgnore]
    public string? CliKritischGrund
    {
        get
        {
            if (KannCliBeenden) return CliRisiko;
            var art = Art.ToLowerInvariant();
            if (art == "reposkript") return "Baut ein eigenes Werkzeug neu und startet es neu.";
            if (art is "opencodesitzung" or "kimodelle" or "flaschenhals" or "uzoptimierer" or "uzportierer")
                return "Startet für das Update eine eigene CLI-Sitzung.";
            if (BeendenVorUpdate || NeuStartenNachUpdate) return "Das Programm wird für das Update beendet und neu gestartet.";
            if (Gruppe.StartsWith("entwicklung", StringComparison.OrdinalIgnoreCase))
                return "Tauscht einen Teil der Entwicklungsumgebung aus – laufende Builds und Sitzungen können gestört werden.";
            return null;
        }
    }

    [JsonIgnore]
    public bool IstCliKritisch => CliKritischGrund is not null;

    /// <summary>
    /// Vendor download for a winget package whose manifest ships the wrong installer (VS Code
    /// 1.142.0 pointed at the 1.141.2 setup: "Successfully installed", nothing changed, the same
    /// update offered forever). "{version}" is replaced with the version winget offers. Used only
    /// when the downloaded installer's version contradicts the offered one.
    /// </summary>
    public string? HerstellerInstallerUrl { get; set; }

    /// <summary>Silent switches for <see cref="HerstellerInstallerUrl"/>.</summary>
    public string? HerstellerInstallerArgumente { get; set; }

    /// <summary>
    /// Fresh install of a CLI through the vendor's own command (Kimi Code: its install.ps1, which
    /// places kimi.exe under ~/.kimi-code and adds it to the user PATH). Program to run; paths with
    /// %VARS% are resolved. Only used by the "Installieren" button, never by an update.
    /// </summary>
    public string? InstallExePfad { get; set; }

    /// <summary>Arguments for <see cref="InstallExePfad"/>.</summary>
    public string? InstallArgumente { get; set; }

    public string Akzent { get; set; } = "#7C5CFF";

    /// <summary>Default for the admin toggle; the user override in settings.json wins.</summary>
    public bool AdminStandard { get; set; }

    [JsonIgnore]
    public IEnumerable<string> AlleProzesse => Prozesse.Concat(HelferProzesse);

    /// <summary>
    /// The way to update depends on which copy is installed here: Kimi updates itself when installed natively, the npm copy
    /// through npm. One command with "native || npm" turned a network error of the first into a second installation.
    /// </summary>
    public List<PfadWeg> PfadWege { get; set; } = new();

    /// <summary>This entry with the fields of the matching <see cref="PfadWege"/>; the entry itself when none matches.</summary>
    public ProgrammEintrag FuerWirksamenPfad()
    {
        if (PfadWege.Count == 0) return this;
        var wirksam = Services.Pfade.Aufloesen(ExePfadWirksam);
        var weg = PfadWege.FirstOrDefault(w => string.Equals(Services.Pfade.Aufloesen(w.Pfad), wirksam, StringComparison.OrdinalIgnoreCase));
        if (weg is null) return this;
        var kopie = (ProgrammEintrag)MemberwiseClone();
        kopie.PfadWege = new();
        kopie.NpmPaket = weg.NpmPaket ?? NpmPaket;
        kopie.UpdateExePfad = weg.UpdateExePfad ?? UpdateExePfad;
        kopie.UpdateArgumente = weg.UpdateArgumente ?? UpdateArgumente;
        return kopie;
    }

    /// <summary>
    /// Takes every catalog value of <paramref name="frisch"/> in place, so all holders of this entry
    /// see it. Id and Art stay: they pick the card and its provider.
    /// </summary>
    public void Uebernehmen(ProgrammEintrag frisch)
    {
        foreach (var p in typeof(ProgrammEintrag).GetProperties())
        {
            if (p.CanRead && p.CanWrite && p.Name is not (nameof(Id) or nameof(Art)))
                p.SetValue(this, p.GetValue(frisch));
        }
    }
}

/// <summary>Update way of one installed copy, see <see cref="ProgrammEintrag.PfadWege"/>; empty fields keep the entry's value.</summary>
public sealed class PfadWeg
{
    public string Pfad { get; set; } = "";
    public string? NpmPaket { get; set; }
    public string? UpdateExePfad { get; set; }
    public string? UpdateArgumente { get; set; }
}

public sealed class ProgrammKatalog
{
    public int Version { get; set; } = 1;
    public List<ProgrammEintrag> Programme { get; set; } = new();
}
