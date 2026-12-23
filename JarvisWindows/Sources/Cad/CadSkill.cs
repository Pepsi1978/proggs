using System.Collections.Concurrent;
using System.Diagnostics;
using System.Globalization;
using System.Text;
using System.Text.RegularExpressions;

namespace JarvisWindows;

/// <summary>Öffnet und schließt den Drucker-Skill (Handy `cad/CadAndroid.kt` → CadAnsicht). Am Rechner ein eigener Bereich in der Leiste.</summary>
public static class CadAnsicht
{
    /// <summary>Geöffneter Entwurf; null = Übersicht.</summary>
    public static string? EntwurfId { get; private set; }
    /// <summary>Fotos (JPEG), die beim Start als neuer Entwurf übernommen werden sollen (nur auf ausdrücklichen Aufruf).</summary>
    public static List<byte[]> StartFotos { get; set; } = new();
    /// <summary>Meldet jeden Wechsel (Übersicht ↔ Entwurf), damit die Ansicht neu zeichnet.</summary>
    public static event Action? Gewechselt;

    public static void Zeigen(string? id)
    {
        EntwurfId = id;
        Haupt.Post(() =>
        {
            Gewechselt?.Invoke();
            AppSteuerung.Shared.Bereich = Bereich.Cad;
            AppSteuerung.Shared.FensterZeigen();
        });
    }

    public static void Oeffnen(IEnumerable<byte[]>? fotos = null) { StartFotos = fotos?.ToList() ?? new List<byte[]>(); Zeigen(null); }
    public static void Uebersicht() { EntwurfId = null; Haupt.Post(() => Gewechselt?.Invoke()); }
}

/// <summary>Speicher der Entwürfe: %APPDATA%\JarvisWindows\cad\&lt;id&gt;\entwurf.json, Fotos in fotos\, erzeugte Dateien je Version in v&lt;n&gt;\.</summary>
public static class CadSpeicher
{
    private static readonly object sperre = new();
    /// <summary>Gelöschte Entwürfe: Ein noch ausstehendes Speichern legt sie nicht wieder an.</summary>
    private static readonly HashSet<string> geloescht = new();

    public static string Wurzel { get { var w = Path.Combine(Pfade.Unterstuetzung, "cad"); Directory.CreateDirectory(w); return w; } }
    public static string Ordner(string id) => Path.Combine(Wurzel, id);
    public static string FotoOrdner(string id) { var o = Path.Combine(Ordner(id), "fotos"); Directory.CreateDirectory(o); return o; }
    public static string Foto(string id, string name) => Path.Combine(FotoOrdner(id), Path.GetFileName(name));

    public static List<Entwurf> Alle()
        => Directory.GetDirectories(Wurzel).Select(d => Laden(Path.GetFileName(d))).OfType<Entwurf>().OrderByDescending(e => e.Geaendert).ToList();

    public static Entwurf? Laden(string id)
    {
        try
        {
            if (!Regex.IsMatch(id, "^[0-9a-f]{16}$")) return null;
            var datei = Path.Combine(Ordner(id), "entwurf.json");
            return File.Exists(datei) && JSON.Objekt(File.ReadAllText(datei)) is { } o ? Entwurf.Aus(o) : null;
        }
        catch { return null; }
    }

    public static void Speichern(Entwurf e)
    {
        lock (sperre)
        {
            if (geloescht.Contains(e.Id)) return;
            var o = Ordner(e.Id);
            Directory.CreateDirectory(o);
            var tmp = Path.Combine(o, "entwurf.json.tmp");
            File.WriteAllText(tmp, JSON.Text(e.Json()), new UTF8Encoding(false));
            File.Move(tmp, Path.Combine(o, "entwurf.json"), true);
        }
    }

    private static Task kette = Task.CompletedTask;

    /// <summary>Ein einziger Schreiber in Aufrufreihenfolge (Handy `CadSpeicher.schreiber`): Bei schnellem Tippen gewinnt immer der neueste Stand,
    /// und Lesen-Ändern-Schreiben von Gespräch, Astra und Oberfläche überschreibt sich nie gegenseitig.</summary>
    public static Task Einreihen(Action a)
    {
        lock (sperre)
        {
            kette = kette.ContinueWith(_ =>
            {
                try { a(); }
                catch (Exception ex) { Log("fehler", "Drucker-Skill: Speichern", wo: "Drucker-Skill", fehler: ex.Message, ursache: ex); }
            }, CancellationToken.None, TaskContinuationOptions.None, TaskScheduler.Default);
            return kette;
        }
    }

    /// <summary>Speichert später, in Reihenfolge (Oberfläche).</summary>
    public static Task SpeichernSpaeter(Entwurf e) => Einreihen(() => Speichern(e));

    /// <summary>Lädt den neuesten Stand, wendet f an und speichert, alles in der Schreibreihe; null, wenn es den Entwurf nicht mehr gibt.</summary>
    public static async Task<Entwurf?> Aendern(string id, Func<Entwurf, Entwurf> f)
    {
        Entwurf? neu = null;
        Exception? fehler = null;
        await Einreihen(() =>
        {
            try
            {
                if (Laden(id) is not { } akt) return;
                neu = f(akt);
                Speichern(neu);
            }
            catch (Exception ex) { fehler = ex; }
        });
        if (fehler != null) throw fehler;
        return neu;
    }

    public static Entwurf Neu()
    {
        var e = Entwurf.Aus(new JSONObjekt { ["id"] = Guid.NewGuid().ToString("N")[..16] });
        Speichern(e);
        return e;
    }

    public static void Loeschen(string id)
    {
        lock (sperre)
        {
            geloescht.Add(id);
            try { Directory.Delete(Ordner(id), true); } catch { }
        }
    }

    /// <summary>Übernimmt ein Foto (verkleinert wie Chat-Anhänge) in den Fotoordner des Entwurfs; liefert den Dateinamen.</summary>
    public static string? FotoUebernehmen(string id, byte[] daten)
    {
        var jpg = BildHelfer.JpgDaten(daten);
        if (jpg == null) return null;
        var name = $"foto_{DateTimeOffset.Now.ToUnixTimeMilliseconds()}_{Random.Shared.Next(100, 1000)}.jpg";
        File.WriteAllBytes(Foto(id, name), jpg);
        return name;
    }
}

/// <summary>Astra-Auswertungen des Drucker-Skills, unabhängig davon, ob sie aus der Oberfläche oder aus dem Gespräch kommen. Läuft weiter, wenn
/// die Ansicht zugeht; das Ergebnis landet im Speicher und <see cref="Geaendert"/> meldet es, damit offene Ansichten neu laden.</summary>
public static class CadAuswertung
{
    /// <summary>Entwurf-ID → Startzeit der laufenden Auswertung.</summary>
    public static readonly ConcurrentDictionary<string, DateTime> Laeuft = new();
    public static readonly ConcurrentDictionary<string, string> Fehler = new();
    private static readonly ConcurrentDictionary<string, Task<(Entwurf? Entwurf, string? Fehler)>> auftraege = new();
    /// <summary>Bei jeder Änderung von außen (Auswertung fertig, Maß aus dem Gespräch).</summary>
    public static event Action? Stand;

    public static void Geaendert() => Haupt.Post(() => Stand?.Invoke());

    /// <summary>Startet eine Auswertung (oder liefert die schon laufende) für Entwurf id mit Franks nachricht.</summary>
    public static Task<(Entwurf? Entwurf, string? Fehler)> Starten(string id, string nachricht)
    {
        if (auftraege.TryGetValue(id, out var alt) && !alt.IsCompleted) return alt;
        Laeuft[id] = DateTime.Now;
        Fehler.TryRemove(id, out _);
        Geaendert();
        var t = Task.Run(async () =>
        {
            try
            {
                var vorher = CadSpeicher.Laden(id) ?? throw new InvalidOperationException("Den Entwurf gibt es nicht mehr.");
                var jetzt = DateTimeOffset.Now.ToUnixTimeMilliseconds();
                Entwurf MitNachricht(Entwurf e) => nachricht.Trim().Length == 0 ? e : e with { Verlauf = e.Verlauf.Append(new Verlaufseintrag("frank", nachricht, jetzt)).ToList() };
                var antwort = await CadExport.AstraFragen(MitNachricht(vorher), nachricht);
                // Auf den neuesten Stand anwenden, in der Schreibreihe: Werte, die Frank währenddessen eingetragen hat, bleiben.
                var neu = await CadSpeicher.Aendern(id, akt =>
                {
                    var erg = CadAstra.Uebernehmen(MitNachricht(akt), antwort);
                    return erg.PlanNeu && erg.Entwurf.NichtAbbildbar.Trim().Length == 0 ? erg.Entwurf.VersionSichern("Astra-Auswertung").Entwurf : erg.Entwurf;
                }) ?? throw new InvalidOperationException("Den Entwurf gibt es nicht mehr.");
                Log("aktion", "Drucker-Skill: Astra-Auswertung fertig", wo: "Drucker-Skill");
                return ((Entwurf?)neu, (string?)null);
            }
            catch (Exception ex)
            {
                var text = "Auswertung fehlgeschlagen: " + ex.Message;
                Fehler[id] = text;
                Log("fehler", "Drucker-Skill: Auswertung", wo: "Drucker-Skill", fehler: ex.Message, ursache: ex);
                return (null, text);
            }
            finally
            {
                Laeuft.TryRemove(id, out _);
                auftraege.TryRemove(id, out _);
                Geaendert();
            }
        });
        auftraege[id] = t;
        return t;
    }
}

/// <summary>Was der Drucker-Skill aus dem laufenden Gespräch braucht: die Fotos der letzten Nachrichten, das Foto in der Eingabeblase und den Entwurf,
/// an dem gerade gearbeitet wird.</summary>
public static class CadSitzung
{
    private static string AktuellDatei => Path.Combine(CadSpeicher.Wurzel, "aktuell.txt");

    /// <summary>Das Gespräch des laufenden Werkzeugaufrufs (nicht das gerade angezeigte: Sprachschleife und Hintergrundläufe arbeiten auch,
    /// während Frank anderswo ist).</summary>
    private static Gespraech? LaufGespraech()
    {
        if (JarvisAgent.AktuelleFranksNachricht is not { } k) return null;
        return Haupt.Wert(() => AppSteuerung.Shared.Gespraech is { } a && a.Id == k.Gespraech ? a : GespraechsSpeicher.Shared.Alle.FirstOrDefault(x => x.Id == k.Gespraech));
    }

    /// <summary>Bilder aus Franks Nachrichten des Gesprächs, aus dem der Aufruf kommt (höchstens die letzten 12).</summary>
    public static List<byte[]> BilderImGespraech()
    {
        var g = LaufGespraech();
        if (g == null) return new List<byte[]>();
        return Haupt.Wert(() => g.Nachrichten.Where(n => n.Rolle == Rolle.Frank && n.Bild != null).Select(n => n.Bild!).TakeLast(12).ToList());
    }

    /// <summary>Das Bild, das noch in der Eingabeblase liegt (noch nicht gesendet), nur wenn die Blase zu genau diesem Gespräch gehört.</summary>
    public static byte[]? OffenesBild()
    {
        var g = LaufGespraech();
        return g == null ? null : Haupt.Wert(() => ReferenceEquals(AppSteuerung.Shared.Gespraech, g) ? AppSteuerung.Shared.Anhang : null);
    }
    public static void OffenesEntfernen() => Haupt.Post(() => AppSteuerung.Shared.Anhang = null);

    public static string? Aktuell()
    {
        try
        {
            var id = File.Exists(AktuellDatei) ? File.ReadAllText(AktuellDatei).Trim() : null;
            return id != null && Directory.Exists(CadSpeicher.Ordner(id)) && CadSpeicher.Laden(id) != null ? id : null;
        }
        catch { return null; }
    }

    public static void SetzeAktuell(string id) { try { File.WriteAllText(AktuellDatei, id); } catch { } }
}

/// <summary>Die Dateien genau einer Version: Zeichnung, Maßtabelle, Quellen und – wenn alle Maße gemessen sind – CAD- und Druckdateien.</summary>
public sealed class CadPaket(CadVersion version, Entwurf entwurf, List<string> dateien, bool cadDateien, Pruefung pruefung)
{
    public CadVersion Version { get; } = version;
    public Entwurf Entwurf { get; } = entwurf;
    public List<string> Dateien { get; } = dateien;
    public bool CadDateien { get; } = cadDateien;
    public Pruefung Pruefung { get; } = pruefung;
    public string? Datei(string endung) => Dateien.FirstOrDefault(d => d.EndsWith(endung, StringComparison.OrdinalIgnoreCase));
}

public static class CadExport
{
    private static readonly CultureInfo De = CultureInfo.GetCultureInfo("de-DE");
    public static string Stand(long ms) => DateTimeOffset.FromUnixTimeMilliseconds(ms).ToLocalTime().ToString("dd.MM.yyyy, HH:mm 'Uhr'", De);

    public static string Dateiname(Entwurf e, CadVersion v)
    {
        var n = Regex.Replace(e.Name.Trim().Length == 0 ? "Teil" : e.Name, @"[^\p{L}\p{N} _-]", "").Trim().Replace(' ', '_');
        if (n.Length > 40) n = n[..40];
        return (n.Length == 0 ? "Teil" : n) + "_V" + v.Nr;
    }

    /// <summary>Erzeugt die Dateien der Version v aus basis; alle Inhalte stammen aus genau dieser Version.</summary>
    public static CadPaket Paket(Entwurf basis, CadVersion v)
    {
        var e = basis.MitVersion(v);
        var ordner = Path.Combine(CadSpeicher.Ordner(e.Id), "v" + v.Nr);
        try { if (Directory.Exists(ordner)) Directory.Delete(ordner, true); } catch { }
        Directory.CreateDirectory(ordner);
        var name = Dateiname(e, v);
        var pr = CadGeometrie.Pruefen(e);
        var g = CadGeometrie.Geometrie(e);
        var liste = new List<string>();
        void Schreib(string endung, byte[] bytes) { var p = Path.Combine(ordner, name + endung); File.WriteAllBytes(p, bytes); liste.Add(p); }
        var utf8 = new UTF8Encoding(false);
        Schreib("_Masstabelle.md", utf8.GetBytes(CadDateien.Masstabelle(e, v.Nr)));
        Schreib("_Quelle.json", utf8.GetBytes(CadDateien.Quelle(e, v.Nr)));
        if (g != null)
        {
            Schreib("_Zeichnung.pdf", CadPdf.Seite(e, g, v, Stand(v.Zeit)));
            Schreib("_Zeichnung.svg", utf8.GetBytes(ZeichnungsBlatt.Svg(e, g, v.Nr, Stand(v.Zeit))));
        }
        var cad = g != null && pr.Exportbereit;
        if (cad)
        {
            var n = CadGeometrie.Netz(g!);
            var zeit = DateTimeOffset.FromUnixTimeMilliseconds(v.Zeit).ToLocalTime().ToString("yyyy-MM-dd'T'HH:mm:ss", CultureInfo.InvariantCulture);
            // STEP nur mit echten Flächen (Ebenen, Zylinder); Freiformen gehen als 3MF/STL.
            if (g!.Plan is not Bauplan.Freiform) Schreib(".step", Encoding.Latin1.GetBytes(StepExport.Schreiben(g!, $"{e.Name} V{v.Nr}", zeit)));
            Schreib(".3mf", CadDateien.DreiMf(n, $"{e.Name} V{v.Nr}"));
            Schreib(".stl", CadDateien.Stl(n, $"{e.Name} V{v.Nr}"));
            Schreib(".scad", utf8.GetBytes(CadDateien.Scad(e, g!)));
        }
        return new CadPaket(v, e, liste, cad, pr);
    }

    /// <summary>Legt die Dateien in der Ablage unter „CAD: &lt;Name&gt; V&lt;n&gt; (id4)“ ab; sie gleichen sich mit Handy und Mac ab.</summary>
    public static async Task<string> InAblage(CadPaket p, IReadOnlyList<string> fotos)
    {
        // Mit Kurzkennung des Entwurfs: Zwei Teile gleichen Namens landen nie im selben Ablage-Eintrag.
        var titel = $"CAD: {p.Entwurf.Name} V{p.Version.Nr} ({p.Entwurf.Id[..4]})";
        await AblageAbgleich.Shared.DateienAlsEintrag(titel, p.Dateien.Concat(fotos).ToList(), "Drucker-Skill", $"Version {p.Version.Nr}, Maße in mm");
        return titel;
    }

    /// <summary>Öffnet die STEP-Datei (sonst 3MF) der Version mit dem Programm, das Windows dafür kennt; false, wenn keins verknüpft ist.</summary>
    public static bool InCadOeffnen(CadPaket p)
    {
        foreach (var d in new[] { p.Datei(".step"), p.Datei(".3mf") })
        {
            if (d == null || !HatProgramm(Path.GetExtension(d))) continue;
            try { Process.Start(new ProcessStartInfo(d) { UseShellExecute = true })?.Dispose(); return true; }
            catch { }
        }
        return false;
    }

    /// <summary>Zeigt den Ordner der Version im Explorer mit der Zeichnung markiert (zum Weitergeben an CAD, Slicer, Mail …).</summary>
    public static void OrdnerZeigen(CadPaket p)
    {
        var d = p.Datei(".step") ?? p.Datei("_Zeichnung.pdf") ?? p.Dateien.FirstOrDefault();
        if (d == null) return;
        try { Process.Start(new ProcessStartInfo("explorer.exe", $"/select,\"{d}\"") { UseShellExecute = false })?.Dispose(); } catch { }
    }

    private static bool HatProgramm(string endung)
    {
        try
        {
            using var k = Microsoft.Win32.Registry.ClassesRoot.OpenSubKey(endung);
            if (k == null) return false;
            if (k.GetValue("") is string prog && prog.Length > 0 && Microsoft.Win32.Registry.ClassesRoot.OpenSubKey(prog + @"\shell") != null) return true;
            return k.OpenSubKey("OpenWithProgids")?.GetValueNames().Any(n => n.Length > 0) == true;
        }
        catch { return false; }
    }

    /// <summary>Auftragstext für den Jarvis-Programmierer zu genau dieser Version.</summary>
    public static string ProgrammiererAuftrag(CadPaket p, int mitFotos, string? ablage)
    {
        var e = p.Entwurf;
        var b = new StringBuilder();
        b.Append($"Weiterbearbeitung eines Teils aus dem Jarvis-Plugin „Drucker-Skill“: {e.Name}, Version {p.Version.Nr} ({Stand(p.Version.Zeit)}).\n");
        b.Append("Angehängt sind ausschließlich Dateien dieser Version: ").Append(string.Join(", ", p.Dateien.Select(Path.GetFileName)));
        if (mitFotos > 0) b.Append($" sowie {mitFotos} von mir ausgewählte Referenzfoto(s)");
        b.Append(".\n");
        // Am Rechner gibt es keine Dateianhänge an den Programmierer: Die Dateien liegen in der Ablage (gleicht sich mit allen Geräten ab) und hier im Ordner.
        if (ablage != null) b.Append($"Die Dateien liegen in der Jarvis-Ablage unter „{ablage}“ und auf {AppInfo.Rechner} im Ordner {Path.GetDirectoryName(p.Dateien[0])}.\n");
        if (!p.CadDateien) b.Append("STEP, 3MF und STL fehlen, weil noch nicht alle Maße gemessen bzw. widerspruchsfrei sind; die parametrische Quelle (JSON) und die Zeichnung sind dabei.\n");
        b.Append("Alle Maße in mm. Gemessene oder festgelegte Werte sind verbindlich; GESCHÄTZT, VORSCHLAG und OFFEN sind nicht gemessen und dürfen nicht als Messwert gelten.\n\n");
        b.Append(string.Join("\n", CadDateien.Masstabelle(e, p.Version.Nr).Split('\n').Skip(4)).Trim()).Append("\n\n");
        b.Append("Bitte bearbeite das Teil so weiter, wie ich es dir unten sage, und bereite die Druckdatei (3MF) für den vorhandenen Slicer- und Druckweg vor. ");
        b.Append("Starte keinen Druck automatisch; der Druckstart bleibt bei mir.\n\nWas geändert werden soll: ");
        return b.ToString();
    }

    /// <summary>Fragt Astra mit allen Fotos des Entwurfs; Rückgabe: Astras rohe Antwort.</summary>
    public static async Task<string> AstraFragen(Entwurf e, string nachricht)
    {
        var inhalt = new List<object?> { new JSONObjekt { ["type"] = "input_text", ["text"] = CadAstra.Anfrage(e, nachricht) } };
        foreach (var n in e.Fotos.TakeLast(8))
        {
            var f = CadSpeicher.Foto(e.Id, n);
            if (File.Exists(f)) inhalt.Add(new JSONObjekt { ["type"] = "input_image", ["image_url"] = "data:image/jpeg;base64," + Convert.ToBase64String(await File.ReadAllBytesAsync(f)) });
        }
        var rumpf = new JSONObjekt
        {
            ["model"] = ModellPflicht.Astra,
            ["instructions"] = CadAstra.ANWEISUNG,
            ["input"] = new List<object?> { new JSONObjekt { ["role"] = "user", ["content"] = inhalt } },
            ["reasoning"] = new JSONObjekt { ["effort"] = "high" },
        };
        // Modellpflicht: Die Antwort gilt nur, wenn der Server GPT-6.3 Astra bestätigt (nie still ein anderes Modell).
        return await Task.Run(async () =>
        {
            ModellPflicht.Setzen(ModellPflicht.AstraPflichtig);
            var a = await OpenAIKlient.ResponsesZug(rumpf);
            var text = string.Join("\n", a.Elemente.Where(i => i.Text("type") == "message")
                .Select(m => string.Concat(m.Objekte("content").Select(c => c.Text("text") ?? "")))).Trim();
            return text.Length > 0 ? text : throw new InvalidOperationException("Astra hat keine Antwort geliefert.");
        });
    }
}

/// <summary>Drucker-Skill im Gespräch (früher „CAD Skill“; Text und Sprache), Handy `faehigkeit/CadSkillFaehigkeit.kt`: starten mit Fotos oder einer Objektidee,
/// Maße per Buchstabe setzen, Astra antworten, Stand lesen, in der App zeigen. Nur im Gespräch mit Frank und nur auf ausdrücklichen Wunsch.</summary>
public static class CadWerkzeuge
{
    public const string Hinweise =
        "Drucker-Skill (so heißt der frühere „CAD Skill“ in Jarvis) nur, wenn Frank ihn nennt (sinngemäß, auch „Druckerskill“, „Drucker Skill“) " +
        "oder ein laufendes Drucker-Skill-Gespräch fortsetzt (Maß mit Buchstabe wie „A ist 42 Millimeter“, Antwort auf Fragen zum Entwurf). " +
        "Nennt Frank den „CAD Skill“, meint er den Skill im CLI am Rechner, nicht dieses Werkzeug. " +
        "Gewöhnliche Fotos oder Fragen nie damit bearbeiten. Geschätzte oder vorgeschlagene Maße nie als gemessen bezeichnen; Rückfragen des Skills an Frank weitergeben.";

    private static JSONObjekt Text(string beschreibung, IEnumerable<string>? werte = null)
    {
        var o = new JSONObjekt { ["type"] = "string", ["description"] = beschreibung };
        if (werte != null) o["enum"] = werte.Cast<object?>().ToList();
        return o;
    }

    public static readonly IReadOnlyList<LokalesWerkzeug> Alle = new[]
    {
        new LokalesWerkzeug(new WerkzeugDefinition(
            "drucker_skill",
            "Jarvis: Drucker-Skill am PC (früher „CAD Skill“). aktion starten: neuer Entwurf mit Astra; fotos=true nimmt die Fotos aus diesem Gespräch bzw. der Eingabe " +
                "(„Wir nutzen den Drucker-Skill für diese Fotos“), sonst idee = Franks Beschreibung („Mach mit dem Drucker-Skill einen Entwurf für einen Abstandshalter …“). " +
                "aktion mass: buchstabe, wert, einheit (Standard mm) setzt Franks Wert („A ist 42 Millimeter“, „B auf 3,5 cm“). " +
                "aktion antwort: text an den Konstrukteur (Astra), etwa Antworten auf seine Fragen oder Geometrie-Wünsche. " +
                "aktion vorschlag_uebernehmen: buchstaben, nur wenn Frank Vorschläge ausdrücklich übernehmen will. aktion stand: Maßtabelle, Fragen, Prüfung. " +
                "aktion oeffnen: Entwurf in der App zeigen (Ansichten, 3D). Ohne entwurf gilt der aktuelle Entwurf. " +
                "aktion mass_seite: öffnet das Artefakt (die Maß-Seite) eines Teils vom Handy oder eines Projekts auf diesem Rechner im Browser, name = Name des Teils, ohne name das neueste („Öffne das Artefakt vom Elefanten“, „zeig mir mein letztes Druckteil“). " +
                "aktion teile: alle Teile im Drucker-Skill am Handy und Tablet mit Stand. aktion ergaenzung: text zu einem Teil vom Handy (name) an den CAD Skill schicken („Sag dem CAD Skill, der Elefant soll größer werden“). " +
                "aktion neu_einlesen: alle Fotos und Beschreibungen dieses Teils noch einmal schicken, die neue Form ersetzt die alte; beides nur auf Franks ausdrücklichen Wunsch. Sind mehrere Rechner online, fragt das Werkzeug zurück: Frag Frank, an welchen, und ruf mit rechner erneut auf; wähle nie selbst. " + Hinweise,
            new JSONObjekt
            {
                ["type"] = "object",
                ["properties"] = new JSONObjekt
                {
                    ["aktion"] = Text("starten, mass, antwort, vorschlag_uebernehmen, stand, oeffnen, mass_seite, teile, ergaenzung oder neu_einlesen.", new[] { "starten", "mass", "antwort", "vorschlag_uebernehmen", "stand", "oeffnen", "mass_seite", "teile", "ergaenzung", "neu_einlesen" }),
                    ["fotos"] = new JSONObjekt { ["type"] = "boolean", ["description"] = "Bei starten: true = Fotos aus diesem Gespräch und der Eingabe übernehmen." },
                    ["idee"] = Text("Bei starten ohne Fotos: Franks Beschreibung des Objekts, möglichst wörtlich."),
                    ["name"] = Text("Optional: kurzer Name des Teils; bei mass_seite, ergaenzung und neu_einlesen der Name des Teils."),
                    ["buchstabe"] = Text("Bei mass: der Maßbuchstabe, etwa A."),
                    ["wert"] = new JSONObjekt { ["type"] = "number", ["description"] = "Bei mass: der Zahlenwert." },
                    ["einheit"] = Text("Bei mass: mm (Standard), cm, m oder zoll.", new[] { "mm", "cm", "m", "zoll" }),
                    ["text"] = Text("Bei antwort, ergaenzung und neu_einlesen: Franks Antwort oder Wunsch, möglichst wörtlich."),
                    ["buchstaben"] = new JSONObjekt { ["type"] = "array", ["items"] = new JSONObjekt { ["type"] = "string" }, ["description"] = "Bei vorschlag_uebernehmen: Buchstaben oder [\"alle\"]." },
                    ["entwurf"] = Text("Optional: Name eines anderen gespeicherten Entwurfs."),
                    ["rechner"] = Text("Bei ergaenzung und neu_einlesen, nur wenn Frank einen Rechner nennt oder auf die Rückfrage geantwortet hat: mac, windows (HP-Laptop) oder power (Power-PC).", new[] { "mac", "windows", "power" }),
                    ["trotzdem"] = new JSONObjekt { ["type"] = "boolean", ["description"] = "Nur bei neu_einlesen und ergaenzung, wenn Frank nach der Warnung vor einer noch laufenden Sitzung ausdrücklich zustimmt." },
                },
                ["required"] = new List<object?> { "aktion" },
            }), a =>
            {
                // Astra nur fürs Entwerfen (Handy 1.8.1094): Maße setzen, Vorschläge übernehmen, Stand lesen und Öffnen gehen mit jedem Modell.
                if (AstraAktionen.Contains(a.Text("aktion") ?? "") && AstraPflicht.Pruefen("Das Entwerfen im Drucker-Skill") is { } nein) return Task.FromResult(nein);
                return Ausfuehren(a);
            }),
    };

    private static readonly HashSet<string> AstraAktionen = new() { "starten", "antwort" };

    private static WerkzeugErgebnis Fehler(string t) => new(t, true);

    private static async Task<WerkzeugErgebnis> Ausfuehren(JSONObjekt a)
    {
        if (AgentenKanal.ImLauf) return Fehler("Den Drucker-Skill nutzt Jarvis nur im Gespräch mit Frank, nicht im Agentenkanal oder in Hintergrund-Aufträgen.");
        return await Task.Run(async () =>
        {
            switch (a.Text("aktion"))
            {
                case "starten": return await Starten(a);
                case "mass": return MitEntwurf(a, out var e1, out var f1) ? MasseSetzen(e1!, a) : f1!;
                case "antwort":
                    if (!MitEntwurf(a, out var e2, out var f2)) return f2!;
                    var t = (a.Text("text") ?? "").Trim();
                    return t.Length == 0 ? Fehler("Bitte den Text für den Konstrukteur angeben.") : await Auswerten(e2!, t);
                case "vorschlag_uebernehmen": return MitEntwurf(a, out var e3, out var f3) ? Vorschlaege(e3!, a) : f3!;
                case "oeffnen":
                    if (!MitEntwurf(a, out var e4, out var f4)) return f4!;
                    CadAnsicht.Zeigen(e4!.Id);
                    return new WerkzeugErgebnis($"Der Entwurf „{e4.Name}“ ist in Jarvis geöffnet (Ansichten, Maße, 3D-Vorschau, Übergabe).");
                case "teile":
                    await DruckerHandy.Laden(erzwingen: true);
                    return new WerkzeugErgebnis((DruckerHandy.Meldung.Length > 0 ? DruckerHandy.Meldung + "\n" : "") + (DruckerHandy.Teile.Count == 0 ? "Keine Teile im Drucker-Skill." : string.Join("\n", DruckerHandy.Teile.Select(x => $"„{x.Name}“: {x.Stand}"))));
                case "ergaenzung":
                case "neu_einlesen":
                    await DruckerHandy.Laden();
                    if (HandyTeilZu(a.Text("name") ?? "", out var h1, out var g1) is false) return Fehler(g1);
                    if (h1 == null) return Fehler("Welches Teil? Vorhanden: " + string.Join(", ", DruckerHandy.Teile.Take(8).Select(x => $"„{x.Name}“")));
                    var (gut, satz, _, _) = await DruckerHandy.Abschicken(h1.Id, a.Text("text") ?? "", a.Text("aktion") == "neu_einlesen", a.Wahr("trotzdem") == true, a.Text("rechner") ?? "");
                    return gut ? new WerkzeugErgebnis(satz) : Fehler(satz);
                case "mass_seite":
                    await DruckerHandy.Laden();
                    var wunsch = (a.Text("name") ?? "").Trim();
                    var projekte = CadProjekte.Alle();
                    // Der genaue Name geht vor, am Handy wie auf diesem Rechner: „Halter“ meint nicht den „Kabelhalter“.
                    HandyTeil? h2 = null;
                    var genauHier = DruckerHandy.Teile.Any(x => x.Name.Equals(wunsch, StringComparison.OrdinalIgnoreCase)) ? null : projekte.FirstOrDefault(x => x.Name.Equals(wunsch, StringComparison.OrdinalIgnoreCase));
                    if (genauHier == null && HandyTeilZu(wunsch, out h2, out var g2) is false) return Fehler(g2);
                    h2 ??= wunsch.Length == 0 ? DruckerHandy.Teile.FirstOrDefault(x => x.Modell) : null;
                    if (h2 != null) return await DruckerHandy.ArtefaktOeffnen(h2.Id) is { } warum ? Fehler(warum) : new WerkzeugErgebnis($"Das Artefakt von „{h2.Name}“ ist im Browser geöffnet.");
                    var p = genauHier ?? projekte.FirstOrDefault(x => wunsch.Length == 0 || x.Name.Contains(wunsch, StringComparison.OrdinalIgnoreCase));
                    if (p == null) return Fehler(projekte.Count == 0 ? "Auf diesem Rechner gibt es noch keine Projekte vom CAD Skill."
                        : $"Ein Projekt „{wunsch}“ gibt es auf diesem Rechner nicht. Vorhanden: " + string.Join(", ", projekte.Take(8).Select(x => $"„{x.Name}“")));
                    return await CadProjekte.SeiteOeffnen(p) is { } grund ? Fehler(grund) : new WerkzeugErgebnis($"Die Maß-Seite von „{p.Name}“ ist im Browser geöffnet.");
                default: return MitEntwurf(a, out var e5, out var f5) ? new WerkzeugErgebnis(Zusammenfassung(e5!)) : f5!;
            }
        });
    }

    /// <summary>Das Teil vom Handy zu einem gesprochenen Namen; der genaue Name geht vor. false = mehrdeutig (mit Rückfrage), teil null = keins oder kein Name genannt.</summary>
    private static bool HandyTeilZu(string name, out HandyTeil? teil, out string frage)
    {
        var n = name.Trim();
        frage = "";
        teil = null;
        if (n.Length == 0) return true;
        var treffer = DruckerHandy.Teile.Where(t => t.Name.Equals(n, StringComparison.OrdinalIgnoreCase)).ToList();
        if (treffer.Count == 0) treffer = DruckerHandy.Teile.Where(t => t.Name.Contains(n, StringComparison.OrdinalIgnoreCase)).ToList();
        teil = treffer.FirstOrDefault();
        if (treffer.Count < 2) return true;
        frage = $"Mehrere Teile passen zu „{n}“: " + string.Join(", ", treffer.Take(8).Select(t => $"„{t.Name}“ ({t.Stand})")) + ". Frag Frank, welches er meint.";
        return false;
    }

    private static bool MitEntwurf(JSONObjekt a, out Entwurf? e, out WerkzeugErgebnis? fehler)
    {
        fehler = null;
        var gesucht = (a.Text("entwurf") ?? "").Trim();
        if (gesucht.Length > 0)
        {
            var alle = CadSpeicher.Alle();
            e = alle.FirstOrDefault(x => x.Name.Contains(gesucht, StringComparison.OrdinalIgnoreCase));
            if (e == null)
            {
                var vorhanden = string.Join(", ", alle.Take(8).Select(x => $"„{x.Name}“"));
                fehler = Fehler($"Einen Entwurf „{gesucht}“ gibt es nicht. Vorhanden: " + (vorhanden.Length == 0 ? "keiner" : vorhanden));
                return false;
            }
        }
        else
        {
            e = CadSitzung.Aktuell() is { } id ? CadSpeicher.Laden(id) : null;
            if (e == null) { fehler = Fehler("Es gibt noch keinen aktuellen Entwurf im Drucker-Skill. Starte ihn mit Fotos oder einer Objektidee (aktion starten)."); return false; }
        }
        CadSitzung.SetzeAktuell(e.Id);
        return true;
    }

    private static async Task<WerkzeugErgebnis> Starten(JSONObjekt a)
    {
        var idee = (a.Text("idee") ?? "").Trim();
        var mitFotos = a.Wahr("fotos") == true;
        var offen = mitFotos ? CadSitzung.OffenesBild() : null;
        var quellen = mitFotos ? CadSitzung.BilderImGespraech() : new List<byte[]>();
        if (offen != null && !quellen.Any(q => q.AsSpan().SequenceEqual(offen))) quellen.Add(offen);
        if (mitFotos && quellen.Count == 0 && idee.Length == 0)
            return Fehler("In diesem Gespräch und in der Eingabe liegen keine Fotos. Frank soll Fotos anhängen (Bild auswählen oder Bildschirmfoto) oder die Objektidee beschreiben.");
        if (!mitFotos && idee.Length == 0) return Fehler("Bitte Fotos (fotos=true) oder eine Objektidee (idee) angeben.");
        var e = CadSpeicher.Neu();
        var namen = quellen.Select(q => CadSpeicher.FotoUebernehmen(e.Id, q)).OfType<string>().ToList();
        if (offen != null) CadSitzung.OffenesEntfernen();
        var name = (a.Text("name") ?? "").Trim();
        e = e with { Name = name.Length == 0 ? e.Name : name[..Math.Min(60, name.Length)], Fotos = namen, AusIdee = namen.Count == 0, Idee = idee };
        CadSpeicher.Speichern(e);
        CadSitzung.SetzeAktuell(e.Id);
        CadAuswertung.Geaendert();
        Log("aktion", $"Drucker-Skill: im Gespräch gestartet, {namen.Count} Foto(s)" + (namen.Count == 0 ? ", aus Objektidee" : ""), wo: "Drucker-Skill");
        return await Auswerten(e, idee);
    }

    private static async Task<WerkzeugErgebnis> Auswerten(Entwurf e, string nachricht)
    {
        if (e.Fotos.Count == 0 && e.Idee.Trim().Length == 0 && nachricht.Trim().Length == 0) return Fehler("Der Entwurf hat weder Fotos noch eine Beschreibung.");
        var lauf = CadAuswertung.Starten(e.Id, nachricht);
        if (await Task.WhenAny(lauf, Task.Delay(100_000)) != lauf)
            return new WerkzeugErgebnis($"Der Konstrukteur (GPT-6.3 Astra) arbeitet noch an „{e.Name}“. Das Ergebnis kommt in den Entwurf; frag gleich mit aktion stand nach.");
        var (neu, fehler) = await lauf;
        return neu != null ? new WerkzeugErgebnis(Zusammenfassung(neu)) : Fehler(fehler ?? "Auswertung fehlgeschlagen.");
    }

    private static WerkzeugErgebnis MasseSetzen(Entwurf e, JSONObjekt a)
    {
        var b = (a.Text("buchstabe") ?? "").Trim().ToUpperInvariant();
        var m = e.Mass(b);
        if (m == null) return Fehler($"Im Entwurf „{e.Name}“ gibt es kein Maß {b}. Vorhanden: " + string.Join(", ", e.Masse.Select(x => $"{x.Buchstabe} ({x.Name})")));
        var roh = a.Zahl("wert") ?? double.NaN;
        if (double.IsNaN(roh) || roh <= 0) return Fehler("Bitte einen Wert größer als 0 angeben.");
        var faktor = (a.Text("einheit") ?? "").ToLowerInvariant() switch { "cm" => 10.0, "m" => 1000.0, "zoll" or "inch" or "in" => 25.4, _ => 1.0 };
        var wert = roh * faktor;
        var neu = CadSpeicher.Aendern(e.Id, akt => akt with { Masse = akt.Masse.Select(x => x.Buchstabe == b ? x with { Wert = wert } : x).ToList(), Geaendert = DateTimeOffset.Now.ToUnixTimeMilliseconds() })
            .GetAwaiter().GetResult();
        if (neu == null) return Fehler($"Den Entwurf „{e.Name}“ gibt es nicht mehr.");
        CadAuswertung.Geaendert();
        return new WerkzeugErgebnis($"{b} ({m.Name}) = {CadModell.Mm(wert)} mm übernommen" + (m.Wert is { } alt ? $" (vorher {CadModell.Mm(alt)} mm)" : "") +
            ". Maßtabelle, Ansichten und 3D-Vorschau sind aktualisiert.\n\n" + Zusammenfassung(neu));
    }

    private static WerkzeugErgebnis Vorschlaege(Entwurf e, JSONObjekt a)
    {
        var liste = (a.Liste("buchstaben") ?? new List<object?>()).Select(x => (x?.ToString() ?? "").Trim().ToUpperInvariant()).ToList();
        var alle = liste.Count == 0 || liste.Contains("ALLE");
        var betroffen = e.Masse.Where(m => m.Wert == null && m.Schaetzung != null && (alle || liste.Contains(m.Buchstabe))).ToList();
        if (betroffen.Count == 0) return new WerkzeugErgebnis("Es gibt keine offenen Vorschläge oder Schätzungen zu übernehmen.");
        var buchstaben = betroffen.Select(m => m.Buchstabe).ToHashSet();
        var neu = CadSpeicher.Aendern(e.Id, akt => akt with
        {
            Masse = akt.Masse.Select(m => buchstaben.Contains(m.Buchstabe) && m.Wert == null && m.Schaetzung != null ? m with { Wert = m.Schaetzung, Festgelegt = true } : m).ToList(),
            Geaendert = DateTimeOffset.Now.ToUnixTimeMilliseconds(),
        }).GetAwaiter().GetResult();
        if (neu == null) return Fehler($"Den Entwurf „{e.Name}“ gibt es nicht mehr.");
        CadAuswertung.Geaendert();
        return new WerkzeugErgebnis("Als festgelegt übernommen (nicht gemessen): " + string.Join(", ", betroffen.Select(m => $"{m.Buchstabe} = {CadModell.Mm(m.Schaetzung!.Value)} mm")) + ".\n\n" + Zusammenfassung(neu));
    }

    /// <summary>Stand für das Modell: Maße mit Status (nie geschätzt als gemessen), Fragen, Prüfung.</summary>
    public static string Zusammenfassung(Entwurf e)
    {
        var p = CadGeometrie.Pruefen(e);
        var b = new StringBuilder();
        b.Append("Drucker-Skill – Entwurf „").Append(e.Name).Append("“ (").Append(e.AusIdee ? "aus Objektidee, Werte sind Vorschläge bis Frank sie festlegt" : $"aus {e.Fotos.Count} Foto(s)").Append(')');
        if (e.Versionen.LastOrDefault() is { } v) b.Append(", Version ").Append(v.Nr);
        b.Append(".\n");
        if (e.Erkannt.Trim().Length > 0) b.Append(e.Erkannt).Append('\n');
        if (e.NichtAbbildbar.Trim().Length > 0) b.Append("Nicht abbildbar: ").Append(e.NichtAbbildbar).Append('\n');
        if (e.Bauplan != null)
        {
            b.Append("Maße (mm):\n");
            var benutzt = e.Benutzt;
            foreach (var m in e.Masse.Where(m => benutzt.Contains(m.Buchstabe)))
            {
                b.Append("- ").Append(m.Buchstabe).Append(' ').Append(m.Name).Append(": ");
                switch (m.Status)
                {
                    case MassStatus.Gemessen: b.Append(CadModell.Mm(m.Wert!.Value)).Append(" mm, ").Append(e.WertWort(m)); break;
                    case MassStatus.Geschaetzt:
                        b.Append("≈ ").Append(CadModell.Mm(m.Schaetzung!.Value)).Append(" mm, ").Append(m.Schaetzart == Schaetzart.Vorschlag ? "nur Vorschlag" : "nur geschätzt").Append(", NICHT gemessen");
                        break;
                    default: b.Append("offen"); break;
                }
                if (m.Messhinweis.Trim().Length > 0) b.Append(" (").Append(m.Messhinweis).Append(')');
                b.Append('\n');
            }
        }
        if (e.Fragen.Count > 0) { b.Append("Offene Fragen des Konstrukteurs an Frank:\n"); foreach (var q in e.Fragen) b.Append("- ").Append(q.Text).Append('\n'); }
        if (e.Annahmen.Count > 0) b.Append("Annahmen: ").Append(string.Join("; ", e.Annahmen)).Append('\n');
        foreach (var w in p.Widersprueche) b.Append("Widerspruch: ").Append(w.Text).Append('\n');
        if (e.Bauplan != null)
        {
            if (p.Exportbereit) b.Append("Alle Maße stehen fest; STEP, 3MF und STL sind in der App unter Übergabe und Export erhältlich.\n");
            else b.Append("Noch nicht festgelegt: ").Append(string.Join(", ", p.Ungemessen)).Append(". CAD-Dateien gibt es erst danach.\n");
        }
        b.Append("Ansichten und 3D-Vorschau zeigt Jarvis in der App (aktion oeffnen).");
        return b.ToString();
    }
}
