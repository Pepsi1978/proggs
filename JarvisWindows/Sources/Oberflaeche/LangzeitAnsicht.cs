using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Markup;
using System.Windows.Media;
using System.Windows.Media.Animation;
using static JarvisWindows.Ui;

namespace JarvisWindows;

/// <summary>Senkrechte Liste, die nur baut, was zu sehen ist (LazyColumn): Der ganze Bestand scrollt flüssig bis zum letzten Eintrag. Jede Zeile entsteht aus ihrem Wert über [bau].</summary>
public sealed class VirtuelleListe : ItemsControl
{
    private const string Vorlage = """
    <ControlTemplate xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation" TargetType="ItemsControl">
      <ScrollViewer CanContentScroll="True" Focusable="False" VerticalScrollBarVisibility="Auto" HorizontalScrollBarVisibility="Disabled" PanningMode="VerticalOnly">
        <ItemsPresenter/>
      </ScrollViewer>
    </ControlTemplate>
    """;
    private const string Flaeche = """<ItemsPanelTemplate xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation"><VirtualizingStackPanel/></ItemsPanelTemplate>""";

    private readonly Func<object, UIElement> bau;
    public ObservableCollection<object> Werte { get; } = new();

    public VirtuelleListe(Func<object, UIElement> bau)
    {
        this.bau = bau;
        Focusable = false;
        Template = (ControlTemplate)XamlReader.Parse(Vorlage);
        ItemsPanel = (ItemsPanelTemplate)XamlReader.Parse(Flaeche);
        VirtualizingPanel.SetIsVirtualizing(this, true);
        VirtualizingPanel.SetVirtualizationMode(this, VirtualizationMode.Standard);
        VirtualizingPanel.SetScrollUnit(this, ScrollUnit.Pixel);
        VirtualizingPanel.SetCacheLengthUnit(this, VirtualizationCacheLengthUnit.Page);
        VirtualizingPanel.SetCacheLength(this, new VirtualizationCacheLength(1));
        ItemsSource = Werte;
    }

    private sealed class Zelle : Decorator { }
    protected override bool IsItemItsOwnContainerOverride(object item) => false;
    protected override DependencyObject GetContainerForItemOverride() => new Zelle();
    protected override void PrepareContainerForItemOverride(DependencyObject element, object item)
    {
        var inhalt = bau(item);
        // Der Kopf ist immer dasselbe Element: Seine alte Zelle gibt ihn vorher frei.
        if (inhalt is FrameworkElement { Parent: Decorator alt } && !ReferenceEquals(alt, element)) alt.Child = null;
        ((Zelle)element).Child = inhalt;
    }
    protected override void ClearContainerForItemOverride(DependencyObject element, object item) => ((Zelle)element).Child = null;

    /// <summary>Ersetzt alles hinter dem ersten Wert (dem Kopf). Der Kopf bleibt dabei stehen, ein Suchfeld darin behält Fokus und Einfügemarke.</summary>
    public void Setze(object kopf, IReadOnlyList<object> zeilen)
    {
        if (Werte.Count == 0) Werte.Add(kopf);
        var gleich = 0;
        while (gleich < zeilen.Count && gleich + 1 < Werte.Count && Equals(Werte[gleich + 1], zeilen[gleich])) gleich++;
        for (var i = Werte.Count - 1; i > gleich; i--) Werte.RemoveAt(i);
        for (var i = gleich; i < zeilen.Count; i++) Werte.Add(zeilen[i]);
    }

    private ScrollViewer? Leiste => VisualTreeHelper.GetChildrenCount(this) > 0 ? VisualTreeHelper.GetChild(this, 0) as ScrollViewer : null;
    public void NachOben() => Leiste?.ScrollToTop();
    public double Versatz { get => Leiste?.VerticalOffset ?? 0; set => Spaeter(() => Leiste?.ScrollToVerticalOffset(value), System.Windows.Threading.DispatcherPriority.Loaded); }
}

/// <summary>Zahl, die beim ersten Erscheinen und bei jeder Änderung in 1,1 Sekunden hochzählt (AnimatedCountText).</summary>
public sealed class Zaehler : Decorator
{
    private static readonly DependencyProperty WertProperty = DependencyProperty.Register("Wert", typeof(double), typeof(Zaehler),
        new PropertyMetadata(0.0, (d, e) => ((Zaehler)d).text.Text = Math.Round((double)e.NewValue).ToString("N0", Deutsch)));
    private readonly TextBlock text;
    private int ziel = -1;

    public Zaehler(double groesse) { text = Tx("0", groesse, FontWeights.Bold); text.FontFamily = Schrift; Child = text; }

    public void Zeige(int zahl)
    {
        if (zahl == ziel) return;
        ziel = zahl;
        // In Windows abgeschaltete Animationen: gleich die Zahl.
        if (!SystemParameters.ClientAreaAnimation) { BeginAnimation(WertProperty, null); SetValue(WertProperty, (double)zahl); return; }
        var a = new DoubleAnimationUsingKeyFrames { Duration = new Duration(TimeSpan.FromMilliseconds(1100)) };
        a.KeyFrames.Add(new SplineDoubleKeyFrame(zahl, KeyTime.FromPercent(1), new KeySpline(0.22, 0.61, 0.36, 1)));
        BeginAnimation(WertProperty, a);
    }
}

/// <summary>Bereich „Langzeitgedächtnis“: Dashboard der Cortex-App in den Farben von Jarvis (CortexAndroid, DashboardScreen.kt). Eine schmale Zeile mit Reitern,
/// darunter beginnt der Inhalt direkt mit dem Gedächtnis-Spektrum. Daten aus LangzeitSpeicher, Auswahl aus LangzeitStand.</summary>
public sealed class LangzeitAnsicht : UserControl
{
    private const double MaxBreite = 980;
    private static readonly object Kopf = new();
    /// <summary>Farbcode der Kategorien, unverändert aus der Cortex-App.</summary>
    private static readonly Brush[] SpektrumFarben = new[]
    {
        "#7B7BF5", "#F97316", "#4FD1B0", "#F2698E", "#5AB0F2", "#F2B65A", "#B68CF5", "#3FD0D6", "#E25555", "#9BD05A", "#5A7BF2", "#F25AC0", "#D0C45A",
    }.Select(h => { var b = new SolidColorBrush((Color)ColorConverter.ConvertFromString(h)); b.Freeze(); return (Brush)b; }).ToArray();

    private readonly LangzeitSpeicher speicher = LangzeitSpeicher.Shared;
    private readonly LangzeitStand stand = LangzeitStand.Shared;
    private readonly Decorator reiterPlatz = new(), meldungPlatz = new(), inhaltPlatz = new();

    // Kopf der Eintragsliste: bleibt bestehen, nur seine Teile werden neu gebaut.
    private readonly VirtuelleListe liste;
    private readonly StackPanel kopf = new();
    private readonly Zaehler zaehler = new(46);
    private readonly TextBlock einheit = Tx("EINTRÄGE", 11, FontWeights.SemiBold, Farbe.Text2);
    private readonly TextBlock standText = Tx("", 12, null, Farbe.Warnung);
    private readonly Decorator sortPlatz = new(), balkenPlatz = new(), krumenPlatz = new(), kategorienPlatz = new();
    private readonly TextFeld suchFeld;
    private readonly Border suchLeeren;
    private readonly TextBlock trefferText = Tx("", 12, null, Farbe.Text3);
    private Dictionary<string, Brush> farben = new();
    private string gezeigterReiter = "";
    private string? gezeigterEintrag;
    private double versatz;
    private bool vorgemerkt, angemeldet;

    public LangzeitAnsicht()
    {
        liste = new VirtuelleListe(Zeile);
        suchFeld = new TextFeld("Gedächtnis durchsuchen", 14, text: stand.Suche, schreiben: t => stand.Suche = t);
        suchLeeren = new RundKnopf("xmark", () => { stand.Suche = ""; suchFeld.Box.Focus(); }, hilfe: "Suche leeren", groesse: 24);
        KopfAnlegen();
        var raster = new Grid();
        raster.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        raster.RowDefinitions.Add(new RowDefinition());
        // Unter der Titelleiste des Fensters: Dort oben gehört jeder Klick dem Verschieben.
        reiterPlatz.Margin = new Thickness(24, 34, 24, 12);
        reiterPlatz.MaxWidth = MaxBreite;
        meldungPlatz.Margin = new Thickness(24, 0, 24, 12);
        meldungPlatz.MaxWidth = MaxBreite;
        raster.Children.Add(new StackPanel { Children = { reiterPlatz, meldungPlatz } });
        Grid.SetRow(inhaltPlatz, 1);
        raster.Children.Add(inhaltPlatz);
        Content = raster;
        // Strg + Mausrad vergrößert die Kategorien (am Handy die Zwei-Finger-Geste), überall in der Ansicht.
        PreviewMouseWheel += (_, e) => { if (Keyboard.Modifiers != ModifierKeys.Control || stand.Reiter != "eintraege" || stand.Eintrag != null) return; stand.Zoom += e.Delta > 0 ? 0.05 : -0.05; e.Handled = true; };
        Loaded += (_, _) =>
        {
            if (angemeldet) return;
            angemeldet = true;
            speicher.PropertyChanged += SpeicherGeaendert;
            stand.PropertyChanged += StandGeaendert;
            speicher.Geoeffnet();
            MeldungBauen();
            Abgleichen();
        };
        Unloaded += (_, _) =>
        {
            if (!angemeldet) return;
            angemeldet = false;
            speicher.PropertyChanged -= SpeicherGeaendert;
            stand.PropertyChanged -= StandGeaendert;
            speicher.Geschlossen();
        };
    }

    /// <summary>Esc führt eine Ebene zurück: Eintrag → Liste → Suche leer → übergeordnete Kategorie. false = es gibt keine.</summary>
    public bool Zurueck()
    {
        if (stand.Eintrag != null) { (inhaltPlatz.Child as LangzeitEintragAnsicht)?.Zurueck(); return true; }
        if (stand.Reiter != "eintraege") return false;
        if (stand.Suche.Length > 0) { stand.Suche = ""; return true; }
        if (stand.Pfad.Length == 0) return false;
        var i = stand.Pfad.LastIndexOf('/');
        stand.Pfad = i < 0 ? "" : stand.Pfad[..i];
        return true;
    }

    private void SpeicherGeaendert(object? s, PropertyChangedEventArgs e)
    {
        if (e.PropertyName is nameof(LangzeitSpeicher.Fragen)) ReiterBauen();
        if (e.PropertyName is nameof(LangzeitSpeicher.Eintraege) or nameof(LangzeitSpeicher.Fehler) or nameof(LangzeitSpeicher.Zeit)) Vormerken();
    }

    private void StandGeaendert(object? s, PropertyChangedEventArgs e)
    {
        switch (e.PropertyName)
        {
            case nameof(LangzeitStand.Reiter) or nameof(LangzeitStand.Eintrag): Abgleichen(); break;
            case nameof(LangzeitStand.Suche): versatz = 0; suchFeld.Text = stand.Suche; ZeilenBauen(); break;
            case nameof(LangzeitStand.Zoom): KategorienBauen(); break;
            case nameof(LangzeitStand.Meldung): MeldungBauen(); break;
            case nameof(LangzeitStand.Pfad): versatz = 0; SpektrumBauen(); liste.NachOben(); break;
            default: SpektrumBauen(); break;
        }
    }

    private void MeldungBauen() => meldungPlatz.Child = stand.Meldung.Length == 0 ? null
        : Box(H(10, Tx(stand.Meldung, 13, null, Farbe.Text2).Fuell(), new RundKnopf("xmark", () => stand.Meldung = "", groesse: 22)), Farbe.Glas(0.06), 12, 14, 9);

    /// <summary>Mehrere Meldungen einer Auffrischung ergeben einen Aufbau.</summary>
    private void Vormerken()
    {
        if (vorgemerkt) return;
        vorgemerkt = true;
        Spaeter(() => { vorgemerkt = false; if (angemeldet) SpektrumBauen(); }, System.Windows.Threading.DispatcherPriority.Render);
    }

    private void Abgleichen()
    {
        ReiterBauen();
        if (gezeigterReiter == stand.Reiter && gezeigterEintrag == stand.Eintrag && inhaltPlatz.Child != null) return;
        if (ReferenceEquals(inhaltPlatz.Child, liste)) versatz = liste.Versatz;
        FarbenBestimmen();
        gezeigterReiter = stand.Reiter;
        gezeigterEintrag = stand.Eintrag;
        if (stand.Reiter == "fragen") inhaltPlatz.Child = new LangzeitFragenAnsicht(MaxBreite);
        else if (stand.Reiter == "verlauf") inhaltPlatz.Child = new LangzeitVerlaufAnsicht(MaxBreite);
        else if (stand.Eintrag is { } id) inhaltPlatz.Child = new LangzeitEintragAnsicht(id, MaxBreite, k => FarbeFuer(k), neueId => gezeigterEintrag = neueId);
        else
        {
            inhaltPlatz.Child = liste;
            SpektrumBauen();
            if (versatz > 0) liste.Versatz = versatz;           // zurück an die Stelle, an der Frank war
        }
    }

    // MARK: Reiter

    private void ReiterBauen()
    {
        var n = speicher.Fragen?.Count ?? 0;
        var reihe = new StackPanel { Orientation = Orientation.Horizontal };
        foreach (var (wert, titel) in new[] { ("eintraege", "Einträge"), ("fragen", n > 0 ? $"Fragen ({n})" : "Fragen"), ("verlauf", "Zuletzt geändert") })
        {
            var an = stand.Reiter == wert;
            reihe.Children.Add(Kapselwahl(titel, an, () => { if (an && wert == "eintraege") stand.Eintrag = null; stand.Reiter = wert; }).Rand(0, 0, 8, 0));
        }
        reiterPlatz.Child = reihe;
    }

    /// <summary>Wie OverviewSortButton: Kapsel, gewählt mit Punkt und Orange.</summary>
    internal static Border Kapselwahl(string titel, bool an, Action aktion)
    {
        var farbe = an ? Farbe.Haupt : Farbe.Text2;
        var b = Kapsel(H(6, an ? Bau.Kreis(Farbe.Haupt, 6) : null, Tx(titel, 12, FontWeights.SemiBold, farbe, zeilen: 1)), null, 12, 6, an ? Farbe.Mit(Farbe.Haupt, 0.55) : Farbe.Glas(0.14));
        b.SchwebeFlaeche(an ? Farbe.Mit(Farbe.Haupt, 0.18) : Farbe.Klar, an ? Farbe.Mit(Farbe.Haupt, 0.24) : Farbe.Glas(0.07));
        return b.Klick(aktion);
    }

    // MARK: Kopf der Eintragsliste

    private void KopfAnlegen()
    {
        einheit.VerticalAlignment = VerticalAlignment.Bottom;
        einheit.Margin = new Thickness(0, 0, 0, 10);
        var titel = Gesperrt("GEDÄCHTNIS-SPEKTRUM", 11, FontWeights.SemiBold, 2, Farbe.Text2);
        var innen = V(0, titel, H(10, zaehler, einheit).Links(), standText, sortPlatz.Rand(0, 8, 0, 14), balkenPlatz, krumenPlatz, kategorienPlatz.Rand(0, 12, 0, 0));
        // Schein oben rechts wie im Original, in der Hauptfarbe von Jarvis.
        var schein = new System.Windows.Shapes.Ellipse
        {
            Width = 360, Height = 260, HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Top, Margin = new Thickness(0, -130, -90, 0), IsHitTestVisible = false,
            Fill = new RadialGradientBrush(Farbe.MitWert(Farbe.Wert(Farbe.Haupt), 0.20), Colors.Transparent),
        };
        var karte = new Grid { ClipToBounds = true };
        karte.Children.Add(schein);
        karte.Children.Add(innen);
        kopf.MaxWidth = MaxBreite;
        kopf.Children.Add(new GlasKarte(karte, ecke: 20, abstand: 20));
        var suche = Box(H(10, Sym.Bild("magnifyingglass", 14, Farbe.Text3), suchFeld.Fuell(), suchLeeren), Farbe.Glas(0.05), 14, 14, 10, Farbe.Glas(0.10));
        kopf.Children.Add(suche.Rand(0, 14, 0, 0));
        kopf.Children.Add(trefferText.Rand(4, 12, 0, 0));
        kopf.Margin = new Thickness(24, 0, 24, 10);
    }

    private Brush FarbeFuer(string kategorie) => farben.TryGetValue(Langzeit.Schluessel(Langzeit.Kopf(kategorie)), out var b) ? b : Farbe.Text2;

    /// <summary>Farbe = Platz in der aktuellen Reihenfolge, dieselbe im Balken, in der Liste und auf den Marken.</summary>
    private List<SpektrumTeil> FarbenBestimmen()
    {
        var oben = Langzeit.Teile(speicher.Eintraege, "", stand.Sortierung);
        farben = oben.Select((t, i) => (t, i)).ToDictionary(x => Langzeit.Schluessel(x.t.Pfad), x => SpektrumFarben[x.i % SpektrumFarben.Length]);
        return oben;
    }

    private void SpektrumBauen()
    {
        if (!ReferenceEquals(inhaltPlatz.Child, liste)) return;
        var alle = speicher.Eintraege;
        var geladen = speicher.Zeit != null;
        zaehler.Visibility = geladen ? Visibility.Visible : Visibility.Collapsed;
        if (geladen) zaehler.Zeige(alle.Count);
        einheit.Text = geladen ? alle.Count == 1 ? "EINTRAG" : "EINTRÄGE" : speicher.Fehler == null ? "Einträge werden geladen …" : "";
        // Eine alte Zahl ist als solche zu erkennen.
        standText.Text = speicher.Fehler is not { } f ? "" : geladen ? $"Stand {Langzeit.ZeitText(speicher.Zeit)} Uhr. Cortex ist gerade nicht erreichbar: {f}." : $"Cortex ist gerade nicht erreichbar: {f}.";
        standText.Sichtbar(standText.Text.Length > 0);

        var oben = FarbenBestimmen();
        // Die gewählte Kategorie kann inzwischen leer oder umbenannt sein.
        if (stand.Pfad.Length > 0 && geladen && !alle.Any(e => Langzeit.Unter(e, stand.Pfad))) { stand.Pfad = ""; return; }

        var sort = new WrapPanel();
        sort.Children.Add(Tx("SORTIERUNG", 10.5, FontWeights.SemiBold, Farbe.Text2).Rand(0, 7, 10, 0));
        foreach (var (wert, titel) in Langzeit.Sortierungen) sort.Children.Add(Kapselwahl(titel, stand.Sortierung == wert, () => stand.Sortierung = wert).Rand(0, 0, 8, 0));
        sortPlatz.Child = sort;
        balkenPlatz.Child = Balken(oben);
        krumenPlatz.Child = Krumen();
        KategorienBauen();
        ZeilenBauen();
    }

    /// <summary>Gestapelter Balken: 16 hoch, 2 Lücke, Breite nach Anzahl. Mit Auswahl bleibt sie kräftig, der Rest tritt zurück.</summary>
    private UIElement Balken(List<SpektrumTeil> teile)
    {
        var g = new Grid { Height = 16, Background = Farbe.Tiefe(0.35) };
        g.SizeChanged += (_, _) => g.Clip = new RectangleGeometry(new Rect(0, 0, g.ActualWidth, 16), 8, 8);
        var gewaehlt = Langzeit.Schluessel(Langzeit.Kopf(stand.Pfad));
        for (var i = 0; i < teile.Count; i++)
        {
            var t = teile[i];
            g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(t.Anzahl, GridUnitType.Star) });
            var farbe = SpektrumFarben[i % SpektrumFarben.Length];
            var an = gewaehlt == Langzeit.Schluessel(t.Pfad);
            var b = new Border
            {
                CornerRadius = new CornerRadius(3), Margin = new Thickness(0, 0, i < teile.Count - 1 ? 2 : 0, 0), Background = Farbe.VonOben(farbe, Farbe.Mit(farbe, 0.72)),
                Opacity = gewaehlt.Length == 0 || an ? 1 : 0.28, Cursor = Cursors.Hand,
            }.Hilfe($"{t.Name}: {t.Anzahl}");
            b.Klick(() => stand.Pfad = an ? "" : t.Pfad);
            Grid.SetColumn(b, i);
            g.Children.Add(b);
        }
        return g;
    }

    private UIElement? Krumen()
    {
        if (stand.Pfad.Length == 0) return null;
        var reihe = new WrapPanel { Margin = new Thickness(0, 12, 0, 0) };
        void Krume(string text, bool letzte, Action aktion)
            => reihe.Children.Add(new Border { Padding = new Thickness(0, 2, 0, 2), Cursor = Cursors.Hand, Child = Tx(text, 13, letzte ? FontWeights.Bold : FontWeights.SemiBold, letzte ? Farbe.Text : Farbe.Haupt) }.Klick(aktion));
        Krume("Alle", false, () => stand.Pfad = "");
        var teile = stand.Pfad.Split('/');
        for (var i = 0; i < teile.Length; i++)
        {
            var bis = string.Join("/", teile.Take(i + 1));
            reihe.Children.Add(Tx("›", 13, null, Farbe.Text3).Rand(8, 2, 8, 0));
            Krume(Langzeit.Name(teile[i]), i == teile.Length - 1, () => stand.Pfad = bis);
        }
        return reihe;
    }

    /// <summary>Alle Kategorien, nach einer Auswahl nur noch ihre Unterkategorien. Breite Fenster zeigen sie nebeneinander.</summary>
    private void KategorienBauen()
    {
        var z = stand.Zoom;
        var teile = Langzeit.Teile(speicher.Eintraege, stand.Pfad, stand.Sortierung);
        var g = new AdaptivGitter { Minimum = 250 * z, Abstand = 1 };
        for (var i = 0; i < teile.Count; i++)
        {
            var t = teile[i];
            var zeile = H(10 * z, new Border { Width = 11 * z, Height = 11 * z, CornerRadius = new CornerRadius(3 * z), Background = SpektrumFarben[i % SpektrumFarben.Length] },
                Tx(t.Name, 13.5 * z, null, null, zeilen: 1).Fuell(), Tx(t.Anzahl.ToString(), 11.5 * z, null, Farbe.Text2, mono: true));
            var b = new Border { Child = zeile, Padding = new Thickness(6, 6 * z, 12, 6 * z), CornerRadius = new CornerRadius(8), Cursor = Cursors.Hand };
            b.SchwebeFlaeche(Farbe.Klar, Farbe.Glas(0.06));
            g.Children.Add(b.Klick(() => stand.Pfad = t.Pfad));
        }
        kategorienPlatz.Child = teile.Count == 0 ? null : g;
    }

    // MARK: Einträge

    private void ZeilenBauen()
    {
        if (!ReferenceEquals(inhaltPlatz.Child, liste)) return;
        var worte = Langzeit.Worte(stand.Suche);
        suchLeeren.Sichtbar(stand.Suche.Length > 0);
        var auswahl = stand.Pfad.Length > 0 || worte.Length > 0;
        // Ohne Auswahl steht die vollständige Liste nur bei Aktualität; Menge und Alphabet ordnen die Kategorien.
        IEnumerable<GedaechtnisEintrag> gezeigt = auswahl || stand.Sortierung == Langzeit.Aktualitaet ? speicher.Eintraege : Array.Empty<GedaechtnisEintrag>();
        if (stand.Pfad.Length > 0) gezeigt = gezeigt.Where(e => Langzeit.Unter(e, stand.Pfad));
        if (worte.Length > 0) gezeigt = gezeigt.Where(e => Langzeit.Passt(e, worte));
        var l = gezeigt.Cast<object>().ToList();
        trefferText.Text = !auswahl || speicher.Zeit == null ? "" : l.Count switch { 0 => "Nichts gefunden.", 1 => "1 Eintrag, neueste zuerst", _ => $"{l.Count.ToString("N0", Deutsch)} Einträge, neueste zuerst" };
        trefferText.Sichtbar(trefferText.Text.Length > 0);
        // Farben der Marken hängen an der Reihenfolge: Nach einem Wechsel auch gleich gebliebene Zeilen neu bauen.
        var schluessel = stand.Sortierung + "|" + string.Join("|", farben.Keys);
        if (schluessel != farbStand) { farbStand = schluessel; liste.Setze(Kopf, Array.Empty<object>()); }
        liste.Setze(Kopf, l);
    }
    private string farbStand = "";

    private UIElement Zeile(object wert) => wert is GedaechtnisEintrag e ? Karte(e) : kopf;

    private UIElement Karte(GedaechtnisEintrag e)
    {
        var marken = Marken(e.Kategorien, FarbeFuer);
        var auszug = string.Join(' ', (e.Text.Length > 600 ? e.Text[..600] : e.Text).Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries));
        var b = Box(V(7, H(12, Tx(e.Anzeige.Length == 0 ? "Ohne Titel" : e.Anzeige, 15.5, FontWeights.SemiBold, null, zeilen: 1).Fuell(), Tx(Langzeit.ZeitText(e.Geaendert), 12, null, Farbe.Text3)), marken,
            auszug.Length > 0 ? Tx(auszug, 13, null, Farbe.Text2, zeilen: 2) : null), null, 16, 16, 13, Farbe.Glas(0.09));
        b.SchwebeFlaeche(Farbe.Glas(0.04), Farbe.Glas(0.08));
        b.MaxWidth = MaxBreite;
        b.Margin = new Thickness(24, 0, 24, 10);
        b.Cursor = Cursors.Hand;
        return b.Klick(() => stand.Eintrag = e.Id);
    }

    internal static WrapPanel Marken(IReadOnlyList<string> kategorien, Func<string, Brush> farbe)
    {
        var w = new WrapPanel();
        foreach (var k in kategorien.Count > 0 ? kategorien : new[] { Langzeit.OhneKategorie })
        {
            var f = farbe(k);
            w.Children.Add(Box(H(6, Bau.Kreis(f, 7), Tx(Langzeit.Name(k), 11.5, FontWeights.SemiBold, f, zeilen: 1)), Farbe.Mit(f, 0.14), 7, 9, 3).Hilfe(k).Rand(0, 0, 6, 4));
        }
        return w;
    }
}
