using System.Globalization;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Threading;
using static JarvisWindows.Bau;

namespace JarvisWindows;

// MARK: - Liste

/// <summary>Bereich „Erinnerung“ der Ablage: Unterreiter „Mit Datum“ (das Nächste oben, das Älteste unten), „Standort“ und „Allgemein“.</summary>
public sealed class ErinnerungenAnsicht : LebendeAnsicht
{
    private readonly AblageAbgleich abgleich = AblageAbgleich.Shared;
    private string reiter = "datum";

    public ErinnerungenAnsicht()
    {
        Beobachte(abgleich, nameof(abgleich.AufbauStand));
        Beobachte(ErinnerungPlaner.Shared, nameof(ErinnerungPlaner.Stand));
    }

    protected override UIElement Baue()
    {
        var allgemein = reiter == "allgemein";
        var standort = reiter == "ort";
        var wahl = Segment(new[] { ("datum", "Mit Datum"), ("ort", "Standort"), ("allgemein", "Allgemein") }, () => reiter, w => { reiter = w; Neu(); }, 360);
        ((FrameworkElement)wahl).Width = 360;
        var s = V(14, H(10, wahl, Spacer(), Kapsel("plus", "Neue Erinnerung", () => ErinnerungEditor.Zeige(null, reiter), hervorgehoben: true)));
        var jetzt = ErinnerungZeit.Jetzt;
        var liste = allgemein ? ErinnerungPlaner.Allgemeine() : standort ? ErinnerungPlaner.Ortsgebundene() : ErinnerungPlaner.Datiert(jetzt);
        if (liste.Count == 0)
            VAnfuegen(s, T(standort ? "Keine Standort-Erinnerungen. Klicke auf „Neue Erinnerung“, oder sag Jarvis: „Erinnere mich, wenn ich bei Papa bin, daran, …“" : allgemein ? "Keine allgemeinen Erinnerungen. Sag Jarvis: „Erinnere mich später an …“" : "Keine Erinnerungen mit Datum. Klicke auf „Neue Erinnerung“, oder sag Jarvis: „Erinnere mich am 12. August daran, …“", 14, null, Farbe.Text2), 14);
        foreach (var e in liste) VAnfuegen(s, Zeile(e, allgemein, jetzt), 10);
        return s;
    }

    private static UIElement Zeile(Erinnerung e, bool allgemein, long jetzt)
    {
        var standort = e.Ort != null;
        var vorbei = standort ? e.Erledigt != 0 : !allgemein && (e.Erledigt != 0 || (e.Termin() ?? 0) < jetzt);
        var oben = allgemein ? (e.Erledigt != 0 ? "Erledigt" : "Ohne festen Termin") : e.DatumAnzeige() + " · " + (e.Wecker ? "Wecker" : standort ? "Benachrichtigung" : "Erinnerung")
            + (e.Erledigt != 0 ? " · erledigt" : standort && e.OrtAusgeloest > 0 ? " · ausgelöst" : "");
        return Klick(Karte(V(3,
            T(oben, 12, FontWeights.SemiBold, vorbei ? Farbe.Text3 : Farbe.Haupt, 1),
            T(e.Zeile, 15, FontWeights.Medium, vorbei ? Farbe.Text3 : Farbe.Text, 2)), 14), () => ErinnerungDetail.Zeige(e.Id));
    }
}

// MARK: - Detail

/// <summary>Kurzfassung, Inhalt, jeder Erinnerungszeitpunkt samt Bestätigung, Form, Bearbeiten. Eigenes Fenster ohne Sperre der übrigen: Ein klingelnder Wecker bleibt ausschaltbar.</summary>
public sealed class ErinnerungDetail : LebendeAnsicht
{
    private static readonly Dictionary<string, Window> Offen = new();

    private readonly string id;
    private readonly AblageAbgleich abgleich = AblageAbgleich.Shared;
    private readonly ErinnerungPlaner planer = ErinnerungPlaner.Shared;
    private readonly DispatcherTimer uhr = new() { Interval = TimeSpan.FromSeconds(30) };
    private string fehler = "";
    private bool plusOffen, plusInStunden;
    private string anzahl = "", plusUhr = "";
    private readonly TextBindung anzahlB, plusUhrB;
    private string letzterStand = "";
    private UIElement? letzterBau;

    public static void Zeige(string id)
    {
        if (Offen.TryGetValue(id, out var da)) { da.Activate(); return; }
        var eigner = HauptFenster.Aktuell is { IsVisible: true } h ? h : null;
        var w = new Window
        {
            Content = new ErinnerungDetail(id), Title = "Erinnerung", Width = 720, Height = 720, ResizeMode = ResizeMode.NoResize, WindowStyle = WindowStyle.None, Owner = eigner, ShowInTaskbar = eigner == null,
            WindowStartupLocation = eigner == null ? WindowStartupLocation.CenterScreen : WindowStartupLocation.CenterOwner, Background = B(Farbe.Grund2),
        };
        ErinnerungFenster.NichtHauptfenster(w);
        w.KeyDown += (_, a) => { if (a.Key == Key.Escape) w.Close(); };
        w.Closed += (_, _) => Offen.Remove(id);
        Offen[id] = w;
        w.Show();
        w.Activate();
    }

    private ErinnerungDetail(string id)
    {
        this.id = id;
        anzahlB = new TextBindung(() => anzahl, v => anzahl = new string(v.Where(char.IsAsciiDigit).Take(4).ToArray()));
        plusUhrB = new TextBindung(() => plusUhr, v => plusUhr = v);
        Beobachte(abgleich, nameof(abgleich.AufbauStand));
        Beobachte(planer, nameof(ErinnerungPlaner.Stand));
        uhr.Tick += (_, _) => Neu();
    }

    protected override void Erschienen() => uhr.Start();
    protected override void Verschwunden() => uhr.Stop();

    private Erinnerung? Aktuell => abgleich.Erinnerungen.FirstOrDefault(x => x.Id == id);
    private void Schliessen() => Window.GetWindow(this)?.Close();

    private string StandText(Faellig t, long jetzt)
    {
        var q = planer.QuittungZu(t.Kennung);
        return q != null ? $"bestätigt auf {q.Von}" : t.Zeit > jetzt ? "geplant" : ErinnerungPlaner.Meldbar(t, jetzt) ? "fällig" : "verpasst";
    }

    protected override UIElement Baue()
    {
        if (Aktuell is not { } e)
        {
            Dispatcher.BeginInvoke(Schliessen);
            return new Border();
        }
        var jetzt = ErinnerungZeit.Jetzt;
        var termine = e.Termine();
        // Nur bei echter Änderung neu: Sonst verlöre ein offenes Eingabefeld bei jedem Abgleich den Fokus.
        var stand = JSON.Text(e.AlsJson()) + "|" + plusOffen + plusInStunden + "|" + fehler + "|" + string.Join(",", termine.Select(t => t.Kennung + StandText(t, jetzt)));
        if (stand == letzterStand && letzterBau != null) return letzterBau;
        letzterStand = stand;

        var g = new Grid { Margin = new Thickness(22) };
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });

        var kopf = H(10, Fuell(T(e.Allgemein ? "Ohne festen Termin" : e.DatumAnzeige() + " · " + (e.Wecker ? "Wecker" : e.Ort != null ? "Benachrichtigung" : "Erinnerung"), 14, FontWeights.SemiBold, Farbe.Haupt, 1)), Rund("xmark", Schliessen, "Schließen", groesse: 30));
        g.Children.Add(kopf);

        var inhalt = V(4,
            T(e.Zeile, 20, FontWeights.Bold),
            Rand(T("Kurzfassung", 12, null, Farbe.Text3), o: 10),
            T(e.Kurz, 14),
            Rand(T("Ausführlich", 12, null, Farbe.Text3), o: 10),
            T(e.Text, 14));
        if (!e.Allgemein)
        {
            VAnfuegen(inhalt, Rand(T("Form", 12, null, Farbe.Text3), o: 12), 4);
            var form = Segment(new[] { (Erinnerung.FormMeldung, "Benachrichtigung"), (Erinnerung.FormWecker, "Wecker") }, () => e.Form, w => Aendere(x => x with { Form = w }), 300);
            ((FrameworkElement)form).Width = 300;
            ((FrameworkElement)form).HorizontalAlignment = HorizontalAlignment.Left;
            VAnfuegen(inhalt, form, 4);
        }
        if (e.Ort is { } o)
        {
            VAnfuegen(inhalt, Rand(T("Ort", 12, null, Farbe.Text3), o: 12), 4);
            VAnfuegen(inhalt, T(o.Name + (o.Adresse.Length == 0 || o.Adresse == o.Name ? "" : $" · {o.Adresse}"), 14), 4);
            VAnfuegen(inhalt, T(OrtStand(e, o), 13, null, Farbe.Text2), 4);
        }
        VAnfuegen(inhalt, Rand(T(e.Allgemein ? "Hinweise" : e.Ort != null ? "Auslösungen" : "Erinnerungszeitpunkte", 12, null, Farbe.Text3), o: 12), 4);
        if (e.Allgemein && e.HinweisUm == 0) VAnfuegen(inhalt, T("Jarvis meldet sich von selbst, wenn es zu Dienst, Schlaf und Tag passt.", 13, null, Farbe.Text2), 4);
        foreach (var t in termine) VAnfuegen(inhalt, ZeitZeile(t, jetzt), 6);
        if (!e.Allgemein && e.Ort == null)
        {
            if (plusOffen) VAnfuegen(inhalt, PlusWahl(e), 8);
            else VAnfuegen(inhalt, H(0, Rund("plus", () => { fehler = ""; plusOffen = true; plusInStunden = e.Uhrzeit != null; anzahl = ""; plusUhr = ""; Neu(); }, "Erinnerungszeitpunkt hinzufügen"), Spacer()), 8);
        }
        VAnfuegen(inhalt, Rand(T($"Von {(e.Quelle.Trim().Length == 0 ? "Jarvis Handy" : e.Quelle)}{ErinnerungZeit.Gespeichert(e.Erstellt)}", 12, null, Farbe.Text3), o: 10, u: 10), 4);
        var scroll = new ScrollViewer { Content = inhalt, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, Margin = new Thickness(0, 10, 0, 10) };
        Grid.SetRow(scroll, 1);
        g.Children.Add(scroll);

        var fuss = V(8, fehler.Length > 0 ? T(fehler, 13, null, Farbe.Warnung) : null, H(10,
            Kapsel("trash", "Löschen", Loeschen),
            Spacer(),
            Kapsel("checkmark", e.Erledigt != 0 ? "Wieder offen" : "Erledigt", () => { var neu = e.Erledigt != 0 ? 0 : ErinnerungZeit.Jetzt; Aendere(x => x with { Erledigt = neu }); }),
            Kapsel("square.and.pencil", "Bearbeiten", () => ErinnerungEditor.Zeige(e), hervorgehoben: true)));
        Grid.SetRow(fuss, 2);
        g.Children.Add(fuss);
        letzterBau = g;
        return g;
    }

    private static string OrtStand(Erinnerung e, OrtBedingung o)
    {
        if (e.Erledigt != 0) return "Erledigt, löst nicht mehr aus.";
        if (e.OrtAusgeloest > 0) return $"Zuletzt ausgelöst {ErinnerungZeit.ZeitText(e.OrtAusgeloest)}. Löst am Handy bei der nächsten Ankunft wieder aus, bis du „Erledigt“ klickst.";
        return $"Löst am Handy {o.VerzoegerungText} aus." + ((o.Minuten ?? OrtBedingung.MinutenAlt) > 0 ? " Vorbeifahren oder kürzere Aufenthalte lösen nichts aus." : "");
    }

    private UIElement ZeitZeile(Faellig t, long jetzt)
    {
        var q = planer.QuittungZu(t.Kennung);
        return H(8,
            Fuell(V(1, T(t.Anzeige, 14, FontWeights.SemiBold), T($"{ErinnerungZeit.ZeitText(t.Zeit)} · {StandText(t, jetzt)}", 12, null, q != null ? Farbe.Gruen : Farbe.Text3))),
            q == null && t.Zeit <= jetzt ? Kapsel("checkmark", "Bestätigen", () => planer.Bestaetige(t)) : null,
            t.Ausloesung is { } a ? Klein("xmark", "Zeitpunkt entfernen", () => Aendere(x => x with { Ausloesungen = x.Ausloesungen.Where(y => y.Id != a.Id).ToList() })) : null);
    }

    /// <summary>Wie viele Tage oder Stunden vor dem Termin; bei reinem Datum wahlweise mit eigener Uhrzeit. Mehrere möglich.</summary>
    private UIElement PlusWahl(Erinnerung e)
    {
        var vorgaben = (e.Uhrzeit != null ? new[] { ("Zum Termin", 0), ("1 Stunde", 60), ("3 Stunden", 180) } : new[] { ("Am Termintag", 0) })
            .Concat(new[] { ("1 Tag", 1440), ("2 Tage", 2880), ("1 Woche", 10080), ("2 Wochen", 20160), ("1 Monat", 43200) });
        var wahl = new WrapPanel();
        foreach (var (name, m) in vorgaben)
            wahl.Children.Add(Rand((FrameworkElement)Kapsel("clock", name, () => Hinzufuegen(e, m)), r: 6, u: 6));
        var feld = Feld(anzahlB, "Anzahl", 13, breite: 90);
        var teile = new List<UIElement?> { feld };
        if (e.Uhrzeit != null)
        {
            var einheit = Segment(new[] { ("stunden", "Stunden"), ("tage", "Tage") }, () => plusInStunden ? "stunden" : "tage", w => { plusInStunden = w == "stunden"; }, 180);
            ((FrameworkElement)einheit).Width = 180;
            teile.Add(einheit);
        }
        else
        {
            teile.Add(T("Tage", 13, null, Farbe.Text2));
            teile.Add(Feld(plusUhrB, $"Uhrzeit: {e.OhneUhrzeitUm} (Vorgabe)", 13, breite: 200));
        }
        teile.Add(Spacer());
        return Karte(V(10,
            T("Wann erinnern?", 15, FontWeights.Bold),
            wahl,
            H(8, teile.ToArray()),
            H(8, Spacer(), Kapsel("xmark", "Abbrechen", () => { plusOffen = false; fehler = ""; Neu(); }),
                Kapsel("plus", "Hinzufügen", () =>
                {
                    if (!int.TryParse(anzahl, NumberStyles.Integer, CultureInfo.InvariantCulture, out var n) || n <= 0) { fehler = "Bitte eine Anzahl eingeben."; Neu(); return; }
                    Hinzufuegen(e, e.Uhrzeit != null && plusInStunden ? n * 60 : n * 1440);
                }, hervorgehoben: true))), 14);
    }

    private void Hinzufuegen(Erinnerung e, int minuten)
    {
        string? u = null;
        if (e.Uhrzeit == null && plusUhr.Trim().Length > 0)
        {
            u = ErinnerungZeit.UhrzeitAus(plusUhr);
            if (u == null) { fehler = $"„{plusUhr}“ ist keine Uhrzeit."; Neu(); return; }
        }
        var a = ErinnerungZeit.NeueAusloesung(minuten, u);
        if (e.ZeitVon(a) is not { } z || z <= ErinnerungZeit.Jetzt) { fehler = "Dieser Zeitpunkt ist schon vorbei."; Neu(); return; }
        if (e.Doppelt(a)) { fehler = "Dieser Zeitpunkt ist schon eingestellt."; Neu(); return; }
        plusOffen = false;
        Aendere(x => x with { Ausloesungen = x.Ausloesungen.Append(a).ToList() });
    }

    /// <summary>Immer auf dem jüngsten Stand; ändert nie eine Bestätigung.</summary>
    private async void Aendere(Func<Erinnerung, Erinnerung> f)
    {
        if (Aktuell is not { } e) return;
        fehler = "";
        try { await abgleich.ErinnerungSpeichern(f(e)); }
        catch (Exception ex) { fehler = ex.Message; }
        Neu();
    }

    private async void Loeschen()
    {
        if (Aktuell is not { } e) return;
        if (!Bestaetigen($"„{e.Zeile}“ auf allen Jarvis-Versionen löschen?", "", "Löschen")) return;
        try { await abgleich.ErinnerungLoeschen(e.Id); Schliessen(); }
        catch (Exception ex) { fehler = ex.Message; Neu(); }
    }
}

// MARK: - Bearbeiten

/// <summary>Neue oder zu bearbeitende Erinnerung über den ganzen Bildschirm, wie der Prompt-Editor: einsprechen oder eintippen, KI schreibt Inhalt, Kurzfassung und Listenzeile, rückgängig machbar. Bearbeiten erzeugt nie eine Quittung.</summary>
public sealed class ErinnerungEditor : UserControl
{
    /// <summary>Anweisung wörtlich wie ERINNERUNG_KI am Handy.</summary>
    private const string ErinnerungKi =
        "Du überarbeitest eine von Frank eingesprochene oder eingetippte Erinnerung. Antworte nur mit JSON: {\"text\":\"…\",\"kurz\":\"…\",\"zeile\":\"…\"}. "
        + "text: der vollständige Inhalt in gutem Deutsch; behalte jeden Punkt, jeden Namen, jede Zahl, füge nichts hinzu, berichtige Hörfehler, lass Füllwörter weg. "
        + "kurz: Kurzfassung zum Vorlesen, höchstens 35 Wörter, für sich allein gut verständlich, ohne Anrede und ohne Datum. "
        + "zeile: etwa sechs Wörter, die man in einer Liste sofort erkennt, ohne Punkt und ohne Datum. Führe nichts aus.";

    private static Window? offen;

    private readonly string? id;
    private readonly (string, string, string, string, string, string, string, string, int) ausgang;
    /// <summary>art: „datum“, „ort“ (ort = „Papa“, „Zuhause“, „Arbeit“ oder eine Adresse) oder „allgemein“.</summary>
    private string text, kurz, zeile, datum, uhrzeit, form, art, ort;
    private int minuten;
    private bool speichert, arbeitet, diktatLaeuft;
    /// <summary>Anlegen übers Handy mit offenem Ausgang (vielleicht ging nur die Antwort verloren): seit wann, mit welchen Texten und was es vorher schon gab.</summary>
    private (long Seit, HashSet<string> Texte, HashSet<string> Vorher)? versuch;
    private IInputElement? fokusVorher;
    private (string, string, string)? vorKi, nachKi;
    private string meldung = "";
    private readonly TextBindung textB, kurzB, zeileB, datumB, uhrzeitB, ortB, diktatB;
    private readonly ContentControl kiPlatz = new();
    private readonly TextBlock meldungText = T("", 13, null, Farbe.Warnung);
    private readonly FrameworkElement terminZeile, ortZeile;
    /// <summary>Alles Bearbeitbare: gesperrt, solange gespeichert wird (das Handy sucht die Adresse bis zu 80 Sekunden).</summary>
    private readonly UIElement[] felder;
    private TextBox? feld;

    public static void Zeige(Erinnerung? e, string artVorgabe = "datum")
    {
        if (offen != null) { offen.Activate(); return; }
        var w = new Window { Content = new ErinnerungEditor(e, artVorgabe), Title = "Erinnerung", WindowStyle = WindowStyle.None, ResizeMode = ResizeMode.NoResize, WindowState = WindowState.Maximized, Background = B(Farbe.Grund) };
        ErinnerungFenster.NichtHauptfenster(w);
        w.Closed += (_, _) => offen = null;
        offen = w;
        w.Show();
        w.Activate();
    }

    private ErinnerungEditor(Erinnerung? e, string artVorgabe)
    {
        id = e?.Id;
        text = e?.Text ?? "";
        kurz = e?.Kurz ?? "";
        zeile = e?.Zeile ?? "";
        datum = e?.Tag()?.ToString("dd.MM.yyyy", CultureInfo.InvariantCulture) ?? "";
        uhrzeit = e?.Uhrzeit ?? "";
        form = e?.Form ?? Erinnerung.FormMeldung;
        art = e == null ? artVorgabe : e.Ort != null ? "ort" : e.Allgemein ? "allgemein" : "datum";
        ort = e?.Ort?.Name ?? "";
        minuten = e?.Ort is { } o ? o.Minuten ?? OrtBedingung.MinutenAlt : OrtBedingung.MinutenStandard;
        ausgang = Stand;
        Background = B(Farbe.Grund);
        // Sind beim Speichern alle Felder gesperrt, hält der Editor selbst den Fokus: Sonst wirkten Strg+S und Esc nicht mehr.
        Focusable = true;
        IsTabStop = false;
        FocusVisualStyle = null;

        textB = new TextBindung(() => text, v => { text = v; KiPruefen(); });
        kurzB = new TextBindung(() => kurz, v => { kurz = v; KiPruefen(); });
        zeileB = new TextBindung(() => zeile, v => { zeile = v; KiPruefen(); });
        datumB = new TextBindung(() => datum, v => datum = v);
        uhrzeitB = new TextBindung(() => uhrzeit, v => uhrzeit = v);
        ortB = new TextBindung(() => ort, v => ort = v);
        // Das Diktat hängt für Prompts den Aufgabentrenner an; eine Erinnerung ist ein zusammenhängender Text.
        diktatB = new TextBindung(() => text, v => textB.Wert = OhneTrenner(v));

        Button? kalender = null;
        kalender = Klick(Flaeche(Sy("calendar", 15, Farbe.Haupt), Farbe.Glas(0.07), 8, 9, 6, Farbe.Glas(0.10)),
            () => MonatsWahl.Oeffne(kalender!, ErinnerungZeit.DatumAus(datum) ?? DateOnly.FromDateTime(DateTime.Today), d => datumB.Wert = d.ToString("dd.MM.yyyy", CultureInfo.InvariantCulture)), "Datum wählen");
        terminZeile = H(8, Feld(datumB, "Datum (TT.MM.JJJJ)", 14, breite: 170), kalender, Feld(uhrzeitB, "Uhrzeit (optional)", 14, breite: 170), Spacer());
        // Ort und ganze Minuten nach der erkannten Ankunft (0 bis 20).
        ortZeile = H(8, Feld(ortB, "Ort: Papa, Zuhause, Arbeit oder Adresse", 14, breite: 360), T("Minuten nach Ankunft (0 = sofort):", 13, null, Farbe.Text2),
            Stepper(() => minuten, v => minuten = v, 0, OrtBedingung.MinutenHoechstens, 1), Spacer());
        ArtZeigen();

        var artWahl = Segment(new[] { ("datum", "Mit Datum"), ("ort", "Standort"), ("allgemein", "Allgemein") }, () => art, w => { art = w; ArtZeigen(); }, 360);
        ((FrameworkElement)artWahl).Width = 360;
        var formWahl = Segment(new[] { (Erinnerung.FormMeldung, "Benachrichtigung"), (Erinnerung.FormWecker, "Wecker") }, () => form, w => form = w, 300);
        ((FrameworkElement)formWahl).Width = 300;

        var kopf = H(12,
            Fuell(T(id != null ? "Erinnerung bearbeiten" : "Neue Erinnerung", 24, FontWeights.Bold)),
            Kapsel("xmark", "Schließen", Versuchen),
            Kapsel("square.and.arrow.down.fill", "Speichern", Speichern, hervorgehoben: true));
        var werkzeuge = H(10, new DiktatKnopf(diktatB, meldeLaeuft: l => diktatLaeuft = l), kiPlatz, Spacer());
        meldungText.Visibility = Visibility.Collapsed;
        var inhaltFeld = Feld(textB, "Woran soll ich dich erinnern? Eintippen oder einsprechen", 17, mehrzeilig: true, fertig: b => feld = b);
        var wahlZeile = H(16, artWahl, formWahl, Spacer());
        var oben = V(12, kopf, werkzeuge, meldungText, wahlZeile, terminZeile, ortZeile);
        var rahmen = Rand(Flaeche(inhaltFeld, Farbe.Glas(0.05), 16, 14, 14), o: 14);
        var kurzFeld = Flaeche(Feld(kurzB, "Kurzfassung zum Vorlesen (etwa 35 Wörter)", 14, mehrzeilig: true), Farbe.Glas(0.05), 12, 12, 8);
        kurzFeld.MinHeight = 64;
        kurzFeld.MaxHeight = 110;
        var zeileFeld = Feld(zeileB, "Listenzeile (etwa sechs Wörter)", 14);
        var unten = V(10, Rand(kurzFeld, o: 12), zeileFeld);
        felder = new UIElement[] { werkzeuge, wahlZeile, terminZeile, ortZeile, rahmen, unten };

        var g = new Grid { Margin = new Thickness(36, 40, 36, 28) };
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        Grid.SetRow(rahmen, 1);
        Grid.SetRow(unten, 2);
        g.Children.Add(oben); g.Children.Add(rahmen); g.Children.Add(unten);
        Content = g;
        BaueKi();

        PreviewKeyDown += (_, a) =>
        {
            if (a.Key == Key.S && Keyboard.Modifiers == ModifierKeys.Control) { Speichern(); a.Handled = true; }
            if (a.Key == Key.Escape) { Versuchen(); a.Handled = true; }
        };
        Loaded += (_, _) => Dispatcher.BeginInvoke(DispatcherPriority.Input, () => feld?.Focus());
    }

    private (string, string, string, string, string, string, string, string, int) Stand => (text, kurz, zeile, datum, uhrzeit, form, art, ort, minuten);

    private void ArtZeigen()
    {
        terminZeile.Visibility = art == "datum" ? Visibility.Visible : Visibility.Collapsed;
        ortZeile.Visibility = art == "ort" ? Visibility.Visible : Visibility.Collapsed;
    }

    private void Speichert(bool an)
    {
        speichert = an;
        if (an) { fokusVorher = IsKeyboardFocusWithin ? Keyboard.FocusedElement : null; Focus(); }
        foreach (var f in felder) f.IsEnabled = !an;
        if (!an && IsKeyboardFocused) (fokusVorher ?? feld)?.Focus();
    }

    private string OhneTrenner(string v)
    {
        var alt = text.Trim();
        var r = v;
        if (alt.Length > 0 && r.StartsWith(alt + AufgabenText.Trenner, StringComparison.Ordinal)) r = alt + " " + r[(alt.Length + AufgabenText.Trenner.Length)..];
        if (r.EndsWith(AufgabenText.Trenner, StringComparison.Ordinal)) r = r[..^AufgabenText.Trenner.Length];
        return r;
    }

    private void Zeige(string t)
    {
        meldung = t;
        meldungText.Text = meldung;
        meldungText.Visibility = meldung.Length == 0 ? Visibility.Collapsed : Visibility.Visible;
    }

    private void Schliessen() => Window.GetWindow(this)?.Close();
    private void Versuchen()
    {
        // Das Handy speichert auch ohne dieses Fenster zu Ende: nie „verwerfen“ versprechen.
        if (speichert) { if (Bestaetigen("Die Erinnerung wird gerade gespeichert. Fenster schließen?", "Das Speichern läuft weiter; das Ergebnis kommt als Mitteilung.", "Schließen", "Warten")) Schliessen(); return; }
        if (Stand == ausgang || Bestaetigen("Deine Änderungen an dieser Erinnerung verwerfen?", "", "Verwerfen")) Schliessen();
    }

    /// <summary>Rückgängig gilt nur für den Stand direkt nach der KI; danach würde es spätere Änderungen löschen.</summary>
    private void KiPruefen()
    {
        if (vorKi != null && (text, kurz, zeile) != nachKi) { vorKi = null; nachKi = null; BaueKi(); }
    }

    private void BaueKi() => kiPlatz.Content = H(10,
        Kapsel("sparkles", arbeitet ? "Jarvis formuliert …" : "Mit KI verbessern", Verbessern),
        arbeitet ? Drehkreis() : null,
        vorKi != null ? Kapsel("arrow.uturn.backward", "Rückgängig", Rueckgaengig) : null);

    private void Rueckgaengig()
    {
        if (vorKi is not { } v) return;
        vorKi = null; nachKi = null;
        textB.Wert = v.Item1; kurzB.Wert = v.Item2; zeileB.Wert = v.Item3;
        BaueKi();
    }

    private async void Verbessern()
    {
        if (arbeitet || speichert || text.Trim().Length == 0) return;
        var alt = (text, kurz, zeile);
        arbeitet = true; Zeige(""); BaueKi();
        var roh = await Kurzauftrag.Frage(text, system: ErinnerungKi);
        arbeitet = false;
        JSONObjekt? j = null;
        if (roh != null && roh.IndexOf('{') is >= 0 and var a && roh.LastIndexOf('}') is var b && b > a)
            try { j = JSON.Objekt(roh[a..(b + 1)]); } catch { }
        var neuText = (j?.Text("text") ?? "").Trim();
        if ((text, kurz, zeile) != alt) Zeige("Der Text wurde inzwischen geändert. Die KI-Fassung ist verworfen.");
        else if (neuText.Length < 3) Zeige("Die KI hat nichts Brauchbares geliefert. Der Text bleibt, wie er ist.");
        else
        {
            var neuKurz = (j?.Text("kurz") ?? "").Trim() is { Length: > 0 } k ? k : alt.kurz;
            var neuZeile = (j?.Text("zeile") ?? "").Trim() is { Length: > 0 } z ? z : alt.zeile;
            // Vor dem Setzen: Die Änderungsmeldungen dürfen das Rückgängig nicht löschen.
            nachKi = (neuText, neuKurz, neuZeile);
            vorKi = alt;
            textB.Wert = neuText; kurzB.Wert = neuKurz; zeileB.Wert = neuZeile;
            Log("ablage", "Erinnerung von der KI überarbeitet", wo: "Ablage/Erinnerung");
        }
        BaueKi();
    }

    private async void Speichern()
    {
        if (speichert || arbeitet) return;
        // Das Gesagte käme sonst erst nach dem Speichern an und ginge verloren.
        if (diktatLaeuft) { Zeige("Das Diktat läuft noch. Erst beenden, dann speichern."); return; }
        var sauber = text.Trim();
        if (sauber.Length == 0) { Zeige("Der Inhalt fehlt."); return; }
        DateOnly? tag = null;
        string? uhr = null;
        var ortText = ort.Trim();
        if (art == "ort" && ortText.Length == 0) { Zeige("Bitte einen Ort angeben: Papa, Zuhause, Arbeit oder eine Adresse."); return; }
        if (art == "datum")
        {
            if (datum.Trim().Length == 0) { Zeige("Bitte ein Datum wählen."); return; }
            tag = ErinnerungZeit.DatumAus(datum);
            if (tag == null) { Zeige($"„{datum}“ ist kein Datum."); return; }
            if (uhrzeit.Trim().Length > 0)
            {
                uhr = ErinnerungZeit.UhrzeitAus(uhrzeit);
                if (uhr == null) { Zeige($"„{uhrzeit}“ ist keine Uhrzeit."); return; }
            }
        }
        Speichert(true); Zeige("");
        try
        {
            var abgleich = AblageAbgleich.Shared;
            var neuKurz = kurz.Trim().Length > 0 ? kurz.Trim() : ErinnerungZeit.KurzAus(sauber);
            var neuZeile = zeile.Trim().Length > 0 ? zeile.Trim() : ErinnerungZeit.ZeileAus(sauber);
            var kennung = id;
            if (kennung == null && versuch is { } v)
            {
                // Erst nachsehen, ob der vorige Versuch doch angekommen ist: Dann diese ändern statt eine zweite anlegen.
                Erinnerung? Angekommen() => abgleich.Erinnerungen.FirstOrDefault(x => x.Ort != null && v.Texte.Contains(x.Text) && !v.Vorher.Contains(x.Id) && x.Erstellt >= v.Seit - 120_000);
                await abgleich.JetztAbgleichen();
                await AblageAbgleich.Abwarten(() => Angekommen() != null, 4);
                kennung = Angekommen()?.Id;
                if (kennung == null && abgleich.Fehler != null) { Zeige("Der Server ist gerade nicht erreichbar. Ob die Erinnerung schon angekommen ist, lässt sich noch nicht prüfen; bitte gleich noch einmal speichern."); return; }
            }
            // Ein neuer oder anderer Ort: Das Handy kennt Franks Adressen, löst ihn auf und speichert. Unveränderter Name behält den gespeicherten Ort.
            var bisher = kennung == null ? null : abgleich.Erinnerungen.FirstOrDefault(x => x.Id == kennung)?.Ort;
            if (art == "ort" && !string.Equals(bisher?.Name, ortText, StringComparison.CurrentCultureIgnoreCase))
            {
                if (!await UebersHandy(kennung, sauber, neuKurz, neuZeile, ortText)) return;
                if (!IsVisible) _ = Shell.Mitteilung("Standort-Erinnerung", $"Gespeichert: {neuZeile}");
                Schliessen();
                return;
            }
            Erinnerung e;
            if (kennung == null) e = ErinnerungWerkzeuge.Neu(sauber, zeile, kurz, tag, uhr, form);
            else
            {
                var alt = abgleich.Erinnerungen.FirstOrDefault(x => x.Id == kennung) ?? throw AblageFehler.NichtMehrDa;
                e = alt with
                {
                    Text = sauber, Kurz = neuKurz, Zeile = neuZeile,
                    Datum = tag?.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture), Uhrzeit = uhr, Form = form, Allgemein = art == "allgemein",
                    // Unveränderter Ort: der aktuelle Stand (Scharfstellung nach einer Auslösung), nur die Minuten neu.
                    Ort = art != "ort" ? null : alt.Ort is { } ao && (ao.Minuten != null || minuten != OrtBedingung.MinutenAlt) ? ao with { Minuten = minuten } : alt.Ort,
                    // Nur beim Wechsel von allgemein oder Ort zu datiert: Bewusst entfernte Zeitpunkte bleiben entfernt.
                    Ausloesungen = art == "datum" && (alt.Allgemein || alt.Ort != null) ? new List<Ausloesung> { ErinnerungZeit.NeueAusloesung(0) } : alt.Ausloesungen,
                };
            }
            await abgleich.ErinnerungSpeichern(e);
            Schliessen();
        }
        catch (Exception ex) { Zeige(ex.Message); }
        finally { Speichert(false); }
    }

    /// <summary>Anlegen oder Ändern mit neuem Ort über das Handy; true = gespeichert. Ohne Handy bleibt der Entwurf offen, nie wird ersatzweise eine allgemeine daraus.</summary>
    private async Task<bool> UebersHandy(string? kennung, string sauber, string neuKurz, string neuZeile, string ortText)
    {
        var a = new JSONObjekt { ["aktion"] = kennung == null ? "anlegen" : "aendern", ["text"] = sauber, ["kurz"] = neuKurz, ["zeile"] = neuZeile, ["form"] = form, ["ort"] = ortText, ["minuten_nach_ankunft"] = minuten };
        if (kennung != null) a["id"] = kennung;
        var beginn = ErinnerungZeit.Jetzt;
        var vorher = AblageAbgleich.Shared.Erinnerungen.Select(x => x.Id).ToHashSet();
        var (r, _, offenerAusgang) = await McpKlient.Shared.RufeMitStruktur("erinnerung_speichern", a, 80);
        var t = McpKlient.OhneKontextHinweis(r.Text);
        if (r.Fehler)
        {
            // Nur bei offenem Ausgang: Nach „Nicht eindeutig, nichts gespeichert“ ist nichts zu suchen.
            if (kennung == null && (offenerAusgang || t.Contains("im Hintergrund weiter")))
            {
                versuch ??= (beginn, new HashSet<string>(), vorher);
                versuch.Value.Texte.Add(sauber);
            }
            var frag = t.IndexOf(" Frag Frank", StringComparison.Ordinal);
            Zeige(t.StartsWith(McpKlient.RelayAntwortAusgeblieben, StringComparison.Ordinal) ? "Das Handy hat nicht rechtzeitig geantwortet. " + (kennung == null ? "„Speichern“ sieht zuerst nach, ob die Erinnerung schon angekommen ist." : "Ob die Änderung angekommen ist, ist offen; „Speichern“ schickt sie noch einmal.")
                : frag >= 0 ? t[..frag] + " Bitte den Ort genauer angeben." : t);
            // Das Fenster wurde inzwischen geschlossen: Der Fehler darf nicht mit ihm verschwinden.
            if (!IsVisible) _ = Shell.Mitteilung("Standort-Erinnerung nicht gespeichert", meldung);
            return false;
        }
        // Fehlt am Handy die Standortfreigabe, löst sie nicht aus: Das darf mit dem Editor nicht verschwinden.
        const string achtung = "ACHTUNG, sag Frank: ";
        if (t.IndexOf(achtung, StringComparison.Ordinal) is >= 0 and var i) _ = Shell.Mitteilung("Standort-Erinnerung", t[(i + achtung.Length)..].Split('\n')[0]);
        return true;
    }
}

/// <summary>Kleiner Monatskalender im Design der App: Das WPF-Steuerelement kennt Hell und Dunkel nicht.</summary>
public static class MonatsWahl
{
    public static void Oeffne(FrameworkElement anker, DateOnly start, Action<DateOnly> fertig)
    {
        var p = new Popup { PlacementTarget = anker, Placement = PlacementMode.Bottom, StaysOpen = false, AllowsTransparency = true };
        var monat = new DateOnly(start.Year, start.Month, 1);
        var de = CultureInfo.GetCultureInfo("de-DE");
        void Zeichne()
        {
            var tage = new UniformGrid { Columns = 7 };
            foreach (var w in new[] { "Mo", "Di", "Mi", "Do", "Fr", "Sa", "So" })
            {
                var k = T(w, 11, null, Farbe.Text3);
                k.TextAlignment = TextAlignment.Center;
                tage.Children.Add(k);
            }
            var luecke = ((int)monat.DayOfWeek + 6) % 7;
            for (var i = 0; i < luecke; i++) tage.Children.Add(new Border());
            for (var t = 1; t <= DateTime.DaysInMonth(monat.Year, monat.Month); t++)
            {
                var tag = new DateOnly(monat.Year, monat.Month, t);
                var gewaehlt = tag == start;
                var z = T(t.ToString(CultureInfo.InvariantCulture), 13, gewaehlt ? FontWeights.Bold : FontWeights.Normal, gewaehlt ? Farbe.Haupt : Farbe.Text);
                z.TextAlignment = TextAlignment.Center;
                var f = Flaeche(z, gewaehlt ? Farbe.Glas(0.13) : null, 8, 8, 6);
                Schweben(f, gewaehlt ? Farbe.Glas(0.13) : System.Windows.Media.Brushes.Transparent, Farbe.Glas(0.09));
                tage.Children.Add(Klick(f, () => { p.IsOpen = false; fertig(tag); }));
            }
            var kopf = H(6,
                Klein("chevron.left", "Voriger Monat", () => { monat = monat.AddMonths(-1); Zeichne(); }),
                Fuell(T(monat.ToString("MMMM yyyy", de), 14, FontWeights.SemiBold)),
                Klein("chevron.right", "Nächster Monat", () => { monat = monat.AddMonths(1); Zeichne(); }));
            var inhalt = V(8, kopf, tage);
            inhalt.Width = 300;
            p.Child = Flaeche(inhalt, Farbe.Grund2, 12, 12, 12, Farbe.Glas(0.14));
        }
        Zeichne();
        p.IsOpen = true;
    }
}

// MARK: - Banner

/// <summary>Das Banner fälliger Erinnerungen: unten rechts über allem, auch wenn das Hauptfenster versteckt ist. Bleibt, bis bestätigt oder anderswo erledigt; nimmt beim Erscheinen keinen Fokus, außer ein Wecker klingelt.</summary>
public sealed class ErinnerungFenster : Window
{
    private static ErinnerungFenster? fenster;

    /// <summary>WPF macht das erste Fenster zum Hauptfenster: Startet die App im Hintergrund, wäre es sonst dieses hier.</summary>
    public static void NichtHauptfenster(Window w)
    {
        var app = Application.Current;
        if (app != null && ReferenceEquals(app.MainWindow, w) && HauptFenster.Aktuell is { } h) app.MainWindow = h;
    }

    public static void Abgleichen(IReadOnlyList<Faellig> aktiv)
    {
        if (aktiv.Count == 0)
        {
            fenster?.Close();
            fenster = null;
            return;
        }
        var neu = fenster == null;
        fenster ??= new ErinnerungFenster();
        fenster.Baue(aktiv);
        if (neu) fenster.Show();
        if (aktiv.Any(f => f.Erinnerung.Wecker) && !fenster.wurdeGeholt) { fenster.wurdeGeholt = true; fenster.Activate(); }
        if (!aktiv.Any(f => f.Erinnerung.Wecker)) fenster.wurdeGeholt = false;
    }

    private bool wurdeGeholt;
    private string letzterStand = "";

    private ErinnerungFenster()
    {
        Title = "Erinnerung";
        WindowStyle = WindowStyle.None;
        ResizeMode = ResizeMode.NoResize;
        AllowsTransparency = true;
        Background = System.Windows.Media.Brushes.Transparent;
        ShowInTaskbar = false;
        ShowActivated = false;
        Topmost = true;
        Width = 440;
        SizeToContent = SizeToContent.Height;
        NichtHauptfenster(this);
        SizeChanged += (_, _) => Setzen();
        Loaded += (_, _) => Setzen();
        // Von außen geschlossen (Alt+F4, Werkzeug): Der nächste Lauf baut das Banner neu.
        Closed += (_, _) => { if (ReferenceEquals(fenster, this)) fenster = null; };
    }

    private void Setzen()
    {
        var f = SystemParameters.WorkArea;
        Left = f.Right - Width - 16;
        Top = f.Bottom - ActualHeight - 16;
    }

    private void Baue(IReadOnlyList<Faellig> aktiv)
    {
        var stand = string.Join("\n", aktiv.Select(f => $"{f.Kennung}|{f.Erinnerung.Zeile}|{f.Erinnerung.Kurz}|{f.Erinnerung.Form}|{f.Anzeige}"));
        if (stand == letzterStand) return;
        letzterStand = stand;
        var s = new StackPanel();
        foreach (var f in aktiv) VAnfuegen(s, Karte_(f), 10);
        Content = new ScrollViewer { Content = s, MaxHeight = SystemParameters.WorkArea.Height * 0.7, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled };
    }

    private static UIElement Karte_(Faellig f)
    {
        var e = f.Erinnerung;
        var farbe = e.Wecker ? Farbe.Rot : Farbe.Haupt;
        var kopf = H(8, Sy(e.Wecker ? "speaker.wave.3.fill" : "bell.fill", 14, farbe),
            Fuell(T(e.Allgemein ? f.Anzeige : $"{e.DatumAnzeige()} · {f.Anzeige}", 12, FontWeights.SemiBold, farbe, 1)));
        var text = Klick(V(4, T(e.Zeile, 15, FontWeights.Bold, null, 2), T(e.Kurz, 13, null, Farbe.Text2)), () => ErinnerungDetail.Zeige(e.Id), "Details öffnen");
        var knoepfe = H(8, Spacer(), Kapsel(e.Wecker ? "stop.fill" : "checkmark", e.Wecker ? "Aus" : "Bestätigen", () => ErinnerungPlaner.Shared.Bestaetige(f), hervorgehoben: true));
        return Flaeche(V(8, kopf, text, knoepfe), Farbe.Grund2, 16, 16, 14, farbe, 2);
    }
}
