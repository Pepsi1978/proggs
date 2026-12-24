using System.ComponentModel;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using static JarvisWindows.Ui;

namespace JarvisWindows;

/// <summary>Grundgerüst der Reiter „Fragen“ und „Zuletzt geändert“: Laden, ein Auftrag nach dem anderen, Meldung oben. Wie LangzeitBildschirm.kt am Handy.</summary>
public abstract class LangzeitPflegeAnsicht : UserControl
{
    protected readonly LangzeitSpeicher Speicher = LangzeitSpeicher.Shared;
    protected readonly StackPanel Seite = new();
    private readonly string quelle;
    protected string Arbeitet = "", Meldung = "";
    protected bool MeldungGut;
    /// <summary>Der Aufbau folgt auf Franks eigene Aktion und darf auch ein Feld mit Fokus ersetzen.</summary>
    protected bool Eigen;

    protected LangzeitPflegeAnsicht(double maxBreite, string quelle)
    {
        this.quelle = quelle;
        Seite.MaxWidth = maxBreite;
        Seite.Margin = new Thickness(24, 0, 24, 36);
        Content = new ScrollViewer { Content = Seite, Focusable = false, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, PanningMode = PanningMode.VerticalOnly };
        Loaded += (_, _) => { Speicher.PropertyChanged += Geaendert; Bauen(); Starte(Speicher.PflegeLaden); };
        Unloaded += (_, _) => Speicher.PropertyChanged -= Geaendert;
    }

    private void Geaendert(object? s, PropertyChangedEventArgs e) { if (e.PropertyName == quelle || e.PropertyName is nameof(LangzeitSpeicher.PflegeFehler) or nameof(LangzeitSpeicher.Pflege)) Bauen(); }

    protected abstract void Bauen();

    /// <summary>Führt [tun] aus; verschwinden darf etwas erst, wenn der Server es bestätigt hat.</summary>
    protected void Los(string id, Func<Task<string>> tun, Action? danach = null) => Starte(async () =>
    {
        if (Arbeitet.Length > 0) return;
        Arbeitet = id;
        Eigen = true;
        Bauen();
        try { Meldung = await tun(); MeldungGut = true; danach?.Invoke(); }
        catch (Cortex.AusgangOffen) { Meldung = "Der Server hat nicht rechtzeitig geantwortet. Ich lade den Stand neu."; MeldungGut = false; }
        catch (Exception ex) { Meldung = "Nicht übernommen: " + ex.Message; MeldungGut = false; }
        finally { Arbeitet = ""; }
        Bauen();
        Eigen = false;
        Starte(Speicher.Auffrischen);
        await Speicher.PflegeLaden();
    });

    protected void MeldungZeigen() { if (Meldung.Length > 0) Seite.Children.Add(Tx((MeldungGut ? "✓ " : "") + Meldung, 13.5, null, MeldungGut ? Farbe.Gruen : Farbe.Warnung).Rand(0, 0, 0, 14)); }

    /// <summary>true = es gibt noch nichts zu zeigen; Grund oder Drehkreis steht schon da.</summary>
    protected bool Fehlt(object? daten)
    {
        if (daten != null) return false;
        if (Speicher.PflegeFehler is { } f)
        {
            Seite.Children.Add(Tx("Cortex ist gerade nicht erreichbar: " + f, 14, null, Farbe.Text2));
            Seite.Children.Add(new KapselKnopf("arrow.clockwise", "Erneut versuchen", () => Starte(Speicher.PflegeLaden)).Rand(0, 12, 0, 0));
        }
        else Seite.Children.Add(new Spinner(22).Rand(0, 40, 0, 0));
        return true;
    }
}

/// <summary>Cortex fragt nur bei Unklarem: immer eine Frage auf einmal, antippen genügt, oder in eigenen Worten.</summary>
public sealed class LangzeitFragenAnsicht : LangzeitPflegeAnsicht
{
    private readonly Dictionary<string, string> eigene = new();
    public LangzeitFragenAnsicht(double maxBreite) : base(maxBreite, nameof(LangzeitSpeicher.Fragen)) { }

    protected override void Bauen()
    {
        // Tippt Frank gerade eine Antwort, darf ein Abgleich im Hintergrund das Feld nicht neu bauen.
        if (IsKeyboardFocusWithin && !Eigen && Speicher.Fragen?.FirstOrDefault()?.Id == gezeigt) return;
        Seite.Children.Clear();
        MeldungZeigen();
        if (Fehlt(Speicher.Fragen)) return;
        var q = Speicher.Fragen!.FirstOrDefault();
        gezeigt = q?.Id;
        if (q == null)
        {
            Seite.Children.Add(Tx("Keine offenen Fragen", 20, FontWeights.SemiBold));
            Seite.Children.Add(Tx("Cortex meldet sich hier, wenn etwas unklar ist, zum Beispiel ob ein altes Vorhaben noch gilt. Alles andere pflegt es selbst.", 14, null, Farbe.Text2).Rand(0, 6, 0, 0));
            if (Speicher.Pflege is { } p) Seite.Children.Add(Tx(StandText(p), 13, null, Farbe.Text3).Rand(0, 14, 0, 0));
            return;
        }
        var gesperrt = Arbeitet.Length > 0;
        Seite.Children.Add(Tx(q.Text, 21, FontWeights.SemiBold));
        if (q.Hintergrund.Length > 0) Seite.Children.Add(Tx(q.Hintergrund, 13.5, null, Farbe.Text2).Rand(0, 10, 0, 0));
        for (var i = 0; i < q.Optionen.Count; i++)
        {
            var nr = i;
            var b = Box(Tx(q.Optionen[i], 15, FontWeights.Medium, gesperrt ? Farbe.Text3 : Farbe.Text), null, 16, 18, 15, Farbe.Mit(Farbe.Haupt, 0.35)).Rand(0, i == 0 ? 18 : 10, 0, 0);
            b.SchwebeFlaeche(Farbe.Mit(Farbe.Haupt, 0.07), Farbe.Mit(Farbe.Haupt, 0.15));
            b.IsEnabled = !gesperrt;
            Seite.Children.Add(b.Klick(() => Los(q.Id, () => Cortex.Antworte(q.Id, option: nr), () => Speicher.FrageWeg(q.Id))));
        }
        var feld = new TextFeld("Oder in deinen Worten …", 14.5, mehrzeilig: true, text: eigene.GetValueOrDefault(q.Id, ""), schreiben: t => eigene[q.Id] = t);
        feld.Box.MinHeight = 66;
        Seite.Children.Add(Box(feld, Farbe.Glas(0.05), 14, 14, 12, Farbe.Glas(0.10)).Rand(0, 14, 0, 0));
        var reihe = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 12, 0, 0), IsEnabled = !gesperrt };
        reihe.Children.Add(new KapselKnopf("paperplane.fill", Arbeitet == q.Id ? "Wird übernommen …" : "Senden", () =>
        {
            var t = eigene.GetValueOrDefault(q.Id, "").Trim();
            if (t.Length > 0) Los(q.Id, () => Cortex.Antworte(q.Id, text: t), () => { eigene.Remove(q.Id); Speicher.FrageWeg(q.Id); });
        }, hervorgehoben: true).Rand(0, 0, 10, 0));
        reihe.Children.Add(new KapselKnopf("clock", "Später", () => Los(q.Id, () => Cortex.Antworte(q.Id, spaeter: true), () => Speicher.FrageWeg(q.Id))));
        Seite.Children.Add(reihe);
        if (Speicher.Fragen!.Count > 1) Seite.Children.Add(Tx($"Noch {Speicher.Fragen.Count - 1} danach", 12.5, null, Farbe.Text3).Rand(0, 14, 0, 0));
    }

    private string? gezeigt = "";

    private static string StandText(Cortex.Pflegestand p) => p.Haengt > 0
        ? $"{p.Haengt} {(p.Haengt == 1 ? "Gespräch wartet" : "Gespräche warten")} noch: Cortex erreicht sein KI-Modell gerade nicht und versucht es weiter."
        : p.Warteschlange > 0 ? "Liest gerade ein Gespräch aus." : $"Diese Woche: {p.WocheNeu} neu gemerkt, {p.WocheErsetzt} auf den neuen Stand gebracht.";
}

/// <summary>Jede Änderung am Langzeitgedächtnis, gleich durch welche App, mit dem Stand davor und „Zurücknehmen“.</summary>
public sealed class LangzeitVerlaufAnsicht : LangzeitPflegeAnsicht
{
    private static readonly Dictionary<string, string> Arten = new()
    {
        ["neu"] = "Neu gemerkt", ["ersetzt"] = "Auf neuem Stand", ["ergaenzt"] = "Ergänzt", ["geaendert"] = "Geändert", ["umbenannt"] = "Umbenannt", ["zusammengelegt"] = "Zusammengelegt",
        ["entfernt"] = "Entfernt", ["wiederhergestellt"] = "Wiederhergestellt", ["eingeordnet"] = "Kategorien geändert", ["kategorien"] = "Kategorien",
    };
    private readonly HashSet<string> auf = new();
    public LangzeitVerlaufAnsicht(double maxBreite) : base(maxBreite, nameof(LangzeitSpeicher.Verlauf)) { }

    protected override void Bauen()
    {
        Seite.Children.Clear();
        MeldungZeigen();
        if (Fehlt(Speicher.Verlauf)) return;
        var gezeigt = Speicher.Verlauf!.Where(a => a.Art != "kategorien").ToList();
        if (gezeigt.Count == 0)
        {
            Seite.Children.Add(Tx("Noch nichts geändert. Erzählst du Jarvis etwas Bleibendes über dich, steht es ein paar Minuten nach dem Gespräch hier.", 14, null, Farbe.Text2));
            return;
        }
        foreach (var a in gezeigt) Seite.Children.Add(Karte(a));
    }

    private UIElement Karte(Cortex.Aenderung a)
    {
        var offen = auf.Contains(a.Id);
        var art = Tx(a.Zurueck ? "Zurückgenommen" : Arten.GetValueOrDefault(a.Art, a.Art), 12.5, FontWeights.SemiBold, a.Zurueck ? Farbe.Text3 : a.Art == "entfernt" ? Farbe.Rot : Farbe.Gruen);
        var titel = Tx(GedaechtnisEintrag.AnzeigeTitel(a.Titel), 15, FontWeights.SemiBold);
        if (a.Zurueck) titel.TextDecorations = TextDecorations.Strikethrough;
        var text = a.Nachher.Length > 0 ? a.Nachher : a.Vorher;
        var fuss = string.Join(" · ", new[] { a.Quelle, a.Anlass }.Where(t => t.Length > 0).Distinct());
        KapselKnopf? zurueck = null;
        if (offen && !a.Zurueck)
        {
            zurueck = new KapselKnopf("arrow.uturn.backward", Arbeitet == a.Id ? "Wird zurückgenommen …" : "Zurücknehmen", () => Los(a.Id, () => Cortex.Zurueck(a.Id)));
            zurueck.IsEnabled = Arbeitet.Length == 0;
            zurueck.Rand(0, 6, 0, 0);
        }
        var b = Box(V(4, H(10, art.Fuell(), Tx(Langzeit.ZeitText(a.Zeit), 12, null, Farbe.Text3)), titel, text.Length > 0 ? Tx(text, 13, null, Farbe.Text2, zeilen: offen ? 0 : 3) : null,
            offen && a.Vorher.Length > 0 && a.Nachher.Length > 0 ? Tx("Vorher: " + a.Vorher, 12.5, null, Farbe.Text3).Rand(0, 4, 0, 0) : null,
            offen && fuss.Length > 0 ? Tx(fuss, 12.5, null, Farbe.Text3) : null, zurueck), null, 16, 16, 13, Farbe.Glas(0.09)).Rand(0, 0, 0, 10);
        b.SchwebeFlaeche(Farbe.Glas(0.04), Farbe.Glas(0.07));
        return b.Klick(() => { if (!auf.Remove(a.Id)) auf.Add(a.Id); Bauen(); });
    }
}
