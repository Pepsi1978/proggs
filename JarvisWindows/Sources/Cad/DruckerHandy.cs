using System.Collections.Concurrent;
using System.Diagnostics;

namespace JarvisWindows;

/// <summary>Ein Teil aus dem Drucker-Skill am Handy oder Tablet, wie es die Übersicht zeigt.</summary>
public sealed record HandyTeil(string Id, string Name, string Stand, long Geaendert, int Fotos, bool Abgeschickt, bool Modell, string Bild, string Artefakt, string Geraet)
{
    public static HandyTeil Aus(JSONObjekt o) => new(o.Text("drucker_id") ?? "", o.Text("name") ?? "Teil", o.Text("stand") ?? "", o.Ganz("geaendert") ?? 0, (int)(o.Ganz("fotos") ?? 0),
        o.Wahr("abgeschickt") == true, o.Wahr("modell") == true, o.Text("bild") ?? "", o.Text("artefakt") ?? "", o.Text("geraet") ?? "");
}

/// <summary>
/// Der Drucker-Skill des Handys und Tablets am Rechner: dieselbe Liste, die Beschreibungen und Fotos, der Weg zum CAD Skill und das Artefakt (die Maß-Seite,
/// auf jedem Gerät dieselbe; sie liegt auf Franks Server). Gespeichert ist alles am Handy; hier liegt nur eine Kopie der Liste und der Bilder, damit sie auch ohne Handy da ist.
/// </summary>
public static class DruckerHandy
{
    /// <summary>Vorsilbe in <see cref="CadAnsicht.EntwurfId"/> für ein Teil vom Handy (die eigenen Entwürfe haben keine).</summary>
    public const string Vorsilbe = "handy:";

    private static string Ordner { get { var o = Path.Combine(Pfade.Unterstuetzung, "cad-handy"); Directory.CreateDirectory(o); return o; } }
    private static string ListenDatei => Path.Combine(Ordner, "teile.json");
    private static List<HandyTeil>? teile;
    private static readonly ConcurrentDictionary<string, byte> bilderUnterwegs = new();
    private static readonly SemaphoreSlim bilderSperre = new(2);
    private static readonly ConcurrentDictionary<string, JSONObjekt> einzelheiten = new();
    private static DateTime zuletzt = DateTime.MinValue, zuletztGesendet = DateTime.MinValue;

    public static bool Laedt { get; private set; }
    /// <summary>Warum die Liste gerade nicht frisch ist; leer = alles da.</summary>
    public static string Meldung { get; private set; } = "";
    public static event Action? Geaendert;
    private static void Melden() => Haupt.Post(() => Geaendert?.Invoke());

    public static IReadOnlyList<HandyTeil> Teile
    {
        get
        {
            if (teile != null) return teile;
            try { teile = JSON.Objekt(File.ReadAllBytes(ListenDatei))?.Objekte("teile").Select(HandyTeil.Aus).ToList(); } catch { }
            return teile ??= new();
        }
    }
    public static HandyTeil? Teil(string id) => Teile.FirstOrDefault(t => t.Id == id);
    public static JSONObjekt? Einzelheiten(string id) => einzelheiten.GetValueOrDefault(id);

    /// <summary>Liste vom Handy und Tablet holen, höchstens alle 20 Sekunden (außer erzwingen).</summary>
    public static async Task Laden(bool erzwingen = false)
    {
        if (Laedt || (!erzwingen && (DateTime.Now - zuletzt).TotalSeconds < 20)) return;
        Laedt = true;
        Melden();
        try
        {
            var (e, s, _) = await McpKlient.Shared.RufeMitStruktur("drucker_auftrag_lesen", new JSONObjekt { ["alle"] = true }, 40);
            if (e.Fehler || s == null) { Meldung = "Handy gerade nicht erreichbar, das ist der letzte Stand."; return; }
            var neu = s.Objekte("teile").ToList();
            // Ist ein Gerät nicht verbunden, bleiben seine Teile aus dem letzten Stand stehen.
            var fehlt = s.Texte("fehlt");
            if (fehlt.Count > 0)
            {
                try { neu.AddRange((JSON.Objekt(File.ReadAllBytes(ListenDatei))?.Objekte("teile") ?? new()).Where(o => fehlt.Contains(o.Text("geraet") ?? "") && neu.All(n => n.Text("drucker_id") != o.Text("drucker_id")))); } catch { }
            }
            neu = neu.OrderByDescending(o => o.Ganz("geaendert") ?? 0).ToList();
            File.WriteAllText(ListenDatei, JSON.Text(new JSONObjekt { ["teile"] = neu.Cast<object?>().ToList() }));
            teile = neu.Select(HandyTeil.Aus).ToList();
            zuletzt = DateTime.Now;
            Meldung = fehlt.Count > 0 && neu.Count > 0 ? $"{string.Join(" und ", fehlt)} gerade nicht verbunden, von dort gilt der letzte Stand." : "";
            _ = AlleSenden();
        }
        catch (Exception ex) { Meldung = "Der Abgleich mit dem Handy ging schief."; Log("fehler", "Drucker-Skill: Liste vom Handy", wo: "Drucker-Skill", fehler: ex.Message, ursache: ex); }
        finally { Laedt = false; Melden(); }
    }

    public static async Task EinzelheitenLaden(string id)
    {
        var (e, s, _) = await McpKlient.Shared.RufeMitStruktur("drucker_auftrag_lesen", new JSONObjekt { ["drucker_id"] = id }, 40);
        if (e.Fehler || s == null) return;
        einzelheiten[id] = s;
        Melden();
    }

    /// <summary>Bilddatei aus der Kopie; fehlt sie, kommt sie im Hintergrund vom Handy und die Ansicht zeichnet neu. foto leer = Titelbild (Foto, sonst das 3D-Modell).</summary>
    public static string? Bild(string id, string kennung, string foto = "")
    {
        if (kennung.Length == 0) return null;
        var datei = Path.Combine(Ordner, string.Concat($"{id}_{(foto.Length == 0 ? "titel_" : "")}{kennung}".Select(c => char.IsLetterOrDigit(c) || c is '_' or '-' ? c : '-')) + ".bild");
        if (File.Exists(datei)) return datei;
        if (!bilderUnterwegs.TryAdd(datei, 0)) return null;
        _ = Task.Run(async () =>
        {
            var geholt = false;
            // Höchstens zwei Bilder zugleich: Das Handy lässt je Werkzeug nur vier Läufe zu und weist weitere sofort ab.
            await bilderSperre.WaitAsync();
            for (var versuch = 0; versuch < 3 && !geholt; versuch++)
            try
            {
                if (versuch > 0) await Task.Delay(4000 * versuch);
                var a = new JSONObjekt { ["drucker_id"] = id, ["kante"] = foto.Length == 0 ? 256L : 640L };
                if (foto.Length > 0) a["foto"] = foto;
                var (_, s, _) = await McpKlient.Shared.RufeMitStruktur("drucker_bild_lesen", a, 60);
                if (s?.Text("inhalt_base64") is { } b)
                {
                    if (foto.Length == 0) foreach (var alt in Directory.GetFiles(Ordner, $"{id}_titel_*")) try { File.Delete(alt); } catch { }
                    await File.WriteAllBytesAsync(datei, Convert.FromBase64String(b));
                    geholt = true;
                }
            }
            catch (Exception ex) { Log("system", "Drucker-Skill: Bild nicht geladen: " + ex.Message, wo: "Drucker-Skill"); }
            bilderSperre.Release();
            if (geholt) { bilderUnterwegs.TryRemove(datei, out byte _); Melden(); }
            // Nach drei Fehlschlägen (Handy aus) in einer Minute von selbst wieder.
            else _ = Task.Delay(60_000).ContinueWith(_ => { bilderUnterwegs.TryRemove(datei, out byte _); Melden(); });
        });
        return null;
    }

    /// <summary>Ergänzung oder „alles neu einlesen“ über das Handy an den CAD Skill. Liefert den Satz für Frank und ob es geklappt hat;
    /// SitzungLaeuft = nichts geschickt, weil noch eine Sitzung am Teil arbeitet (nach Franks Ja mit trotzdem erneut aufrufen).
    /// Wahl = nichts geschickt, weil mehrere Rechner online sind (Kennung und Titel; nach Franks Wahl mit rechner erneut aufrufen).</summary>
    public static async Task<(bool Ok, string Text, bool SitzungLaeuft, List<(string Kennung, string Titel)> Wahl)> Abschicken(string id, string text, bool neu, bool trotzdem = false, string rechner = "")
    {
        var a = new JSONObjekt { ["drucker_id"] = id, ["art"] = neu ? "neu_einlesen" : "ergaenzung" };
        if (text.Trim().Length > 0) a["text"] = text.Trim();
        if (trotzdem) a["trotzdem"] = true;
        if (rechner.Length > 0) a["rechner"] = rechner;
        var (e, s, offen) = await McpKlient.Shared.RufeMitStruktur("drucker_abschicken", a, 90);
        _ = Task.Delay(2500).ContinueWith(async _ => { await EinzelheitenLaden(id); await Laden(erzwingen: true); });
        return (!e.Fehler, offen ? "Das Handy hat nicht geantwortet. Bitte am Handy nachsehen, ob es angekommen ist, bevor du es noch einmal schickst." : e.Text, s?.Wahr("sitzung_laeuft") == true,
            s?.Objekte("rechner_wahl")?.Select(x => (x.Text("kennung") ?? "", x.Text("titel") ?? "")).ToList() ?? new());
    }

    /// <summary>Startet holen.mjs; Ergebnis über eine Datei, denn der Helfer der Seite läuft weiter und hielte eine umgeleitete Ausgabe offen.</summary>
    private static async Task<(bool Ok, string Text)> Holen(string[] args, double minuten)
    {
        if (CadProjekte.Skript("holen.mjs") is not { } skript) return (false, "Der CAD Skill liegt nicht auf diesem Rechner oder ist zu alt (cad-skill/scripts/holen.mjs fehlt).");
        var ergebnis = Path.Combine(Pfade.Temp, $"holen-{Guid.NewGuid():N}.json");
        try
        {
            var psi = new ProcessStartInfo("node") { UseShellExecute = false, CreateNoWindow = true };
            foreach (var x in new[] { skript }.Concat(args).Concat(new[] { "--ergebnis", ergebnis })) psi.ArgumentList.Add(x);
            if (Einstellungen.Shared.Zugang.Relay.Trim() is { Length: > 0 } adresse) psi.Environment["CAD_SKILL_JARVIS_URL"] = adresse;
            using var lauf = Process.Start(psi);
            if (lauf == null) return (false, "Node ließ sich nicht starten.");
            using var frist = new CancellationTokenSource(TimeSpan.FromMinutes(minuten));
            // Das Ergebnis steht da, sobald die Seite offen ist; danach richtet das Skript noch die Übergabe an PrusaSlicer ein.
            try { while (!File.Exists(ergebnis) && !lauf.HasExited) await Task.Delay(150, frist.Token); }
            catch (OperationCanceledException) { return (false, "Das Artefakt antwortet nicht. Bitte gleich noch einmal versuchen."); }
            var o = File.Exists(ergebnis) ? JSON.Objekt(await File.ReadAllBytesAsync(ergebnis)) : null;
            return (o?.Wahr("ok") == true, o?.Text("meldung") ?? "Das Artefakt ließ sich nicht öffnen.");
        }
        catch (System.ComponentModel.Win32Exception) { return (false, "Node ist auf diesem Rechner nicht installiert (oder nicht im Pfad)."); }
        finally { try { File.Delete(ergebnis); } catch { } }
    }

    /// <summary>Öffnet das Artefakt eines Teils im Browser und richtet im Hintergrund ein, dass „An PrusaSlicer senden“ PrusaSlicer hier öffnet. null = geöffnet.</summary>
    public static async Task<string?> ArtefaktOeffnen(string id)
    {
        var (ok, text) = await Holen(new[] { id }, 5);
        // Ohne CAD Skill oder Node auf diesem Rechner geht die Seite trotzdem auf, nur PrusaSlicer nicht.
        if (!ok && Teil(id)?.Artefakt is { Length: > 0 } adresse && adresse.StartsWith("https://", StringComparison.Ordinal))
            try { Process.Start(new ProcessStartInfo(adresse) { UseShellExecute = true })?.Dispose(); ok = true; } catch { }
        Log("aktion", "Artefakt " + (ok ? "geöffnet" : "nicht geöffnet"), wo: "Drucker-Skill", ergebnis: ok ? null : text);
        return ok ? null : text;
    }

    /// <summary>Projekte dieses Rechners, die auf dem Server noch fehlen, im Hintergrund hinschicken (höchstens alle zehn Minuten), damit sie überall aufgehen.</summary>
    private static async Task AlleSenden()
    {
        if ((DateTime.Now - zuletztGesendet).TotalMinutes < 10 || CadProjekte.Alle().All(p => p.DruckerId.Length == 0)) return;
        zuletztGesendet = DateTime.Now;
        var (ok, text) = await Task.Run(() => Holen(new[] { "--alle-senden" }, 8));
        Log("system", "Drucker-Skill: " + text, wo: "Drucker-Skill", fehler: ok ? null : text);
    }
}
