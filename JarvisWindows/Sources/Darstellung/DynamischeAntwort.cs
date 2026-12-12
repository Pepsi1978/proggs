using System.Globalization;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Automation;
using System.Windows.Shapes;
using Pfad = System.Windows.Shapes.Path;
using static JarvisWindows.Ui;
using Knoten = JarvisWindows.A2uiLayout.Knoten;
using Ton = JarvisWindows.A2uiLayout.Ton;

namespace JarvisWindows;

/// <summary>Dynamisches Design: entstehende Oberflächen je Antwort (Nachrichten-id), bis ihr Endlayout an der Nachricht hängt. Nur im
/// Speicher, nie gespeichert. Nur auf dem Hauptfaden.</summary>
public sealed class A2uiGestaltung : Beobachtbar
{
    public static A2uiGestaltung Shared { get; } = new();
    private readonly Dictionary<Guid, A2uiEntwurf> entwuerfe = new();
    public IReadOnlyDictionary<Guid, A2uiEntwurf> Entwuerfe => entwuerfe;

    /// <summary>Die entstehende Oberfläche zu einer Antwort (null = keine oder ohne Layout geendet).</summary>
    public A2uiEntwurf? Entwurf(Guid id) => entwuerfe.TryGetValue(id, out var e) && !e.OhneLayout ? e : null;
    public bool Hat(Guid id) => entwuerfe.ContainsKey(id);
    public void Setze(Guid id, A2uiEntwurf e) { entwuerfe[id] = e; Melde(nameof(Entwuerfe)); }
    /// <summary>Entfernt nur genau diesen Entwurf (ein neuerer für dieselbe Antwort bleibt).</summary>
    public void Entferne(Guid id, A2uiEntwurf e)
    {
        if (entwuerfe.TryGetValue(id, out var x) && ReferenceEquals(x, e)) { entwuerfe.Remove(id); Melde(nameof(Entwuerfe)); }
    }
}

/// <summary>Eine Antwort im dynamischen Design: oben die geprüfte Darstellung, darunter aufklappbar der vollständige Text (derselbe wie im
/// klassischen Design; Kopieren und Vorlesen nutzen ihn unverändert). Die Breite entscheidet: In schmalen Fenstern werden
/// Vergleiche wischbar, in breiten stehen sie nebeneinander.
/// Entsteht die Oberfläche noch (entwurf, wurzel null), wächst sie hier Baustein für Baustein; das Endlayout ersetzt sie an
/// derselben Stelle (`Endlayout`), ohne Umbau des Texts. Kam der Text vor dem ersten Baustein oder gestaltet der Gestalter früh
/// (nur Daten), bleibt er offen.</summary>
public sealed class DynamischeAntwort : Border
{
    private string text;
    private readonly Decorator flaechePlatz = new(), knopfPlatz = new(), textPlatz = new();
    private MarkdownText? markdown;
    private bool textOffen;
    /// <summary>Die entstehende Oberfläche, die diese Antwort gerade zeigt (null = Endlayout oder Vorschau).</summary>
    public A2uiEntwurf? Entwurf { get; private set; }

    public DynamischeAntwort(Knoten wurzel, string text) : this(wurzel, null, text) { }

    public DynamischeAntwort(Knoten? wurzel, A2uiEntwurf? entwurf, string text)
    {
        this.text = text;
        Child = V(10, flaechePlatz, knopfPlatz, textPlatz);
        if (wurzel != null) flaechePlatz.Child = A2uiBaustein.Baue(wurzel);
        else if (entwurf != null) { Entwurf = entwurf; flaechePlatz.Child = new EntstehendeFlaeche(entwurf); }
        Umschalten(entwurf != null && (entwurf.Wurzel == null || entwurf.Frueh));
    }

    /// <summary>Der Text wächst noch (die Antwort wird geschrieben, während die Oberfläche entsteht).</summary>
    public void SetzeText(string neu)
    {
        if (neu == text) return;
        text = neu;
        if (markdown != null) markdown.Text = neu;
    }

    /// <summary>Das geprüfte Endlayout ersetzt die entstehende Oberfläche an derselben Stelle; der Text behält seinen Zustand.</summary>
    public void Endlayout(Knoten wurzel)
    {
        Entwurf = null;
        flaechePlatz.Child = A2uiBaustein.Baue(wurzel);
    }

    private void Umschalten(bool offen)
    {
        textOffen = offen;
        var knopf = H(4, Sym.Bild(offen ? "chevron.up" : "chevron.down", 10, Farbe.Text2), Tx(offen ? "Volltext ausblenden" : "Volltext anzeigen", 13, null, Farbe.Text2));
        var flaeche = new Border { Child = knopf, Background = Farbe.Klar, Padding = new Thickness(2, 4, 2, 4), HorizontalAlignment = HorizontalAlignment.Left };
        flaeche.Klick(() => Umschalten(!textOffen));
        knopfPlatz.Child = flaeche;
        markdown = offen ? new MarkdownText(text, 15) : null;
        textPlatz.Child = markdown;
        textPlatz.Visibility = offen ? Visibility.Visible : Visibility.Collapsed;
    }
}

/// <summary>Die Oberfläche, während der Gestalter sie schreibt: Fortschrittszeile (Bausteine, Sekunden) und darunter, was schon fertig ist.
/// Noch fehlende, schon genannte Bausteine stehen als pulsierende Platzhalter da.</summary>
public sealed class EntstehendeFlaeche : Border
{
    private readonly A2uiEntwurf entwurf;
    private readonly Decorator zeilePlatz = new(), inhaltPlatz = new();
    private readonly System.Windows.Threading.DispatcherTimer uhr = new() { Interval = TimeSpan.FromSeconds(1) };
    private TextBlock? zeile;
    private Knoten? gezeigt;

    public EntstehendeFlaeche(A2uiEntwurf entwurf)
    {
        this.entwurf = entwurf;
        Child = V(10, zeilePlatz, inhaltPlatz);
        uhr.Tick += (_, _) => Zeile();
        Loaded += (_, _) => { entwurf.PropertyChanged += Geaendert; Zeichne(); if (!entwurf.Fertig) uhr.Start(); };
        Unloaded += (_, _) => { entwurf.PropertyChanged -= Geaendert; uhr.Stop(); };
        Zeichne();
    }

    private void Geaendert(object? s, System.ComponentModel.PropertyChangedEventArgs e) => Zeichne();

    private void Zeichne()
    {
        if (!ReferenceEquals(gezeigt, entwurf.Wurzel) && entwurf.Wurzel is { } w)
        {
            gezeigt = w;
            inhaltPlatz.Child = A2uiBaustein.Baue(w);
        }
        Zeile();
    }

    private void Zeile()
    {
        if (entwurf.Fertig)
        {
            uhr.Stop();
            zeilePlatz.Child = null;
            zeilePlatz.Visibility = Visibility.Collapsed;
            return;
        }
        if (zeile == null)
        {
            zeile = Tx("", 13, null, Farbe.Text2);
            zeilePlatz.Child = H(8, new Spinner(12), zeile);
        }
        var sekunden = Math.Max(0, (int)(DateTime.Now - entwurf.Beginn).TotalSeconds);
        var n = entwurf.Bausteine;
        zeile.Text = (n == 0 ? "Jarvis gestaltet die Oberfläche" : $"Oberfläche entsteht · {n} Bausteine") + (sekunden >= 2 ? $" · {sekunden} s" : " …");
    }
}

/// <summary>Zeichnet einen geprüften Baustein samt Kindern (A2uiBaustein der Mac-Fassung). Farben werden beim Bauen gelesen;
/// beim Wechsel Hell/Dunkel baut das Fenster ohnehin alles neu.</summary>
public static class A2uiBaustein
{
    /// <summary>Unter dieser Breite je Spalte werden Reihen wischbar statt zu schmalen Streifen.</summary>
    internal const double MinSpalte = 160;
    private const double WischBreite = 320;
    private static bool Dunkel => DesignStand.Shared.Dunkel;

    /// <summary>Bedeutungsfarben aus dem Jarvis-Design.</summary>
    public static Brush TonFarbe(Ton ton) => ton switch
    {
        Ton.Positiv => Farbe.Gruen,
        Ton.Negativ => Farbe.Rot,
        Ton.Warnung => Farbe.Warnung,
        Ton.Info => Farbe.Blau,
        Ton.Akzent => Farbe.Haupt,
        _ => Farbe.Text2,
    };

    /// <summary>Reihen- und Segmentfarben, klar unterscheidbar (wie am Handy 1.8.1043): Hauptfarbe zuerst, danach Farben, die sich
    /// deutlich von ihr und voneinander abheben; Gold und Warnung erst ganz hinten, weil sie dem Orange nahe liegen.</summary>
    private static Brush[] ReihenFarben() => new[] { Farbe.Haupt, Farbe.Blau, Farbe.Gruen, Farbe.Violett, Farbe.Rot, Farbe.Tuerkis, Farbe.Gold, Farbe.Warnung };

    private static readonly CultureInfo De = CultureInfo.GetCultureInfo("de-DE");
    private static string Zahl(double d, string einheit) => d.ToString("#,##0.##", De) + (einheit.Length == 0 ? "" : " " + einheit);
    private static int Prozent(double wert, double max) { var p = wert / max * 100; return double.IsFinite(p) ? (int)Math.Round(p) : 0; }
    private static double Endlich(double v) => double.IsFinite(v) ? Math.Max(0, v) : 0;

    public static UIElement Baue(Knoten k) => k switch
    {
        Knoten.Spalte s => Untereinander(s.Kinder),
        Knoten.Liste l => l.Waagerecht ? Nebeneinander(l.Kinder) : Untereinander(l.Kinder),
        Knoten.Zeile z => Nebeneinander(z.Kinder),
        Knoten.Karte c => KartenRahmen(c.Ton, Baue(c.Kind)),
        Knoten.Text t => TextBaustein(t.Inhalt, t.Art),
        Knoten.Trenner => new Border { Height = 1, Background = Farbe.Mit(Farbe.Text2, 0.25), Margin = new Thickness(0, 2, 0, 2) },
        Knoten.Bild b => new BildBaustein(b.Url, b.Beschreibung, b.Art),
        Knoten.Tabelle t => Tabelle(t.Spalten, t.Zeilen),
        Knoten.Diagramm d => d.Art switch
        {
            A2uiLayout.DiagrammArt.Linie => LinienDiagramm(d),
            A2uiLayout.DiagrammArt.Balken => BalkenDiagramm(d),
            _ => KreisDiagramm(d),
        },
        Knoten.Kennzahl m => Kennzahl(m),
        Knoten.Fortschritt f => f.Ring ? FortschrittRing(f) : FortschrittBalken(f),
        Knoten.Plakette p => Plakette(p),
        Knoten.Merkmale mm => Merkmale(mm),
        Knoten.Hinweis h => Hinweis(h),
        Knoten.Quelle q => Quelle(q),
        Knoten.Platzhalter => PlatzhalterBaustein(),
        _ => new Border(),
    };

    /// <summary>Ein schon genannter, noch nicht geschriebener Baustein: ruhig pulsierende Fläche, bis er da ist.</summary>
    private static UIElement PlatzhalterBaustein()
    {
        var b = new Border { Height = 44, CornerRadius = new CornerRadius(12), Background = Farbe.Glas(0.12), HorizontalAlignment = HorizontalAlignment.Stretch };
        b.BeginAnimation(UIElement.OpacityProperty, new System.Windows.Media.Animation.DoubleAnimation(0.33, 1, TimeSpan.FromSeconds(0.9))
            { AutoReverse = true, RepeatBehavior = System.Windows.Media.Animation.RepeatBehavior.Forever });
        return b;
    }

    /// <summary>Text mit Auswahl per Maus (.textSelection(.enabled)).</summary>
    private static TextBlock Wt(string text, double groesse, FontWeight? gewicht = null, Brush? farbe = null)
        => new WaehlbarerText { Text = text, FontSize = groesse, FontFamily = Schrift, FontWeight = gewicht ?? FontWeights.Regular, Foreground = farbe ?? Farbe.Text, TextWrapping = TextWrapping.Wrap };

    private static UIElement Untereinander(IReadOnlyList<Knoten> kinder) => V(8, kinder.Select(Baue).ToArray());

    /// <summary>Bausteine nebeneinander, wenn jeder mindestens MinSpalte breit sein kann; sonst als wischbare Reihe fester Breite, damit
    /// Vergleichskarten lesbar bleiben statt zu schmalen Streifen zu werden.</summary>
    private static UIElement Nebeneinander(IReadOnlyList<Knoten> kinder)
        => kinder.Count == 1 ? Baue(kinder[0]) : new Reihe(kinder.Select(Baue).ToList());

    /// <summary>Waagerechter Bereich: Das Mausrad gehört dem Chatverlauf, mit Umschalt wischt es seitlich.</summary>
    internal static ScrollViewer Waagerecht(UIElement inhalt)
    {
        var sv = new ScrollViewer
        {
            Content = inhalt, Focusable = false, VerticalScrollBarVisibility = ScrollBarVisibility.Disabled,
            HorizontalScrollBarVisibility = ScrollBarVisibility.Auto, PanningMode = PanningMode.HorizontalOnly,
        };
        sv.PreviewMouseWheel += (_, e) =>
        {
            e.Handled = true;
            if (Keyboard.Modifiers.HasFlag(ModifierKeys.Shift) && sv.ScrollableWidth > 0) { sv.ScrollToHorizontalOffset(sv.HorizontalOffset - e.Delta); return; }
            // Direkt an den nächsten senkrecht scrollbaren Verlauf: Ein waagerechter ScrollViewer dazwischen (Tabelle in einer Reihe)
            // würde das Rad sonst schlucken, auch wenn er selbst nicht senkrecht scrollen kann.
            if (SenkrechtOben(sv) is { } ziel)
                ziel.RaiseEvent(new MouseWheelEventArgs(e.MouseDevice, e.Timestamp, e.Delta) { RoutedEvent = UIElement.MouseWheelEvent, Source = sv });
        };
        return sv;
    }

    private static ScrollViewer? SenkrechtOben(DependencyObject von)
    {
        for (var o = VisualTreeHelper.GetParent(von); o != null; o = VisualTreeHelper.GetParent(o))
            if (o is ScrollViewer s && s.VerticalScrollBarVisibility != ScrollBarVisibility.Disabled) return s;
        return null;
    }

    /// <summary>Eine Karte: ohne Ton die Glasfläche des Jarvis-Designs, mit Ton farbig hinterlegt (Verlauf und Rand in der Bedeutungsfarbe),
    /// damit sie sich deutlich vom klassischen Chattext abhebt.</summary>
    private static UIElement KartenRahmen(Ton? ton, UIElement inhalt)
    {
        var b = new Border { Child = inhalt, Padding = new Thickness(14), CornerRadius = new CornerRadius(ton == null ? 16 : 18), BorderThickness = new Thickness(1) };
        if (ton is { } t)
        {
            var farbe = Farbe.Wert(TonFarbe(t));
            var staerke = Dunkel ? 0.30 : 0.18;
            var verlauf = new LinearGradientBrush(Farbe.MitWert(farbe, staerke), Farbe.MitWert(farbe, staerke * 0.35), new Point(0, 0), new Point(1, 1));
            verlauf.Freeze();
            b.Background = verlauf;
            b.BorderBrush = Farbe.Mit(TonFarbe(t), 0.45);
        }
        else
        {
            b.Background = Farbe.Glas(0.05);
            b.BorderBrush = Farbe.Glas(0.12);
        }
        return b;
    }

    private static UIElement TextBaustein(string text, A2uiLayout.TextArt art)
    {
        var (groesse, gewicht) = art switch
        {
            A2uiLayout.TextArt.H1 => (21.0, FontWeights.Bold),
            A2uiLayout.TextArt.H2 => (19.0, FontWeights.Bold),
            A2uiLayout.TextArt.H3 => (17.5, FontWeights.SemiBold),
            A2uiLayout.TextArt.H4 => (16.5, FontWeights.SemiBold),
            A2uiLayout.TextArt.H5 => (15.5, FontWeights.SemiBold),
            A2uiLayout.TextArt.Caption => (13.5, FontWeights.Regular),
            _ => (15.0, FontWeights.Regular),
        };
        var t = Wt(text, groesse, gewicht, art == A2uiLayout.TextArt.Caption ? Farbe.Text2 : Farbe.Text);
        t.LineStackingStrategy = LineStackingStrategy.BlockLineHeight;
        t.LineHeight = groesse * 1.5;
        return t;
    }

    /// <summary>Große Kennzahl: Wert groß in der Tonfarbe, Trendpfeil daneben, Bezeichnung und Vergleich darunter. Schmale Karten
    /// (drei nebeneinander) bekommen eine kleinere Zahl statt einer abgeschnittenen.</summary>
    private static UIElement Kennzahl(Knoten.Kennzahl k)
    {
        var farbe = k.Ton is { } t ? TonFarbe(t) : Farbe.Haupt;
        var wert = new Viewbox { Child = Tx(k.Wert, 30, FontWeights.Bold, farbe, zeilen: 1), StretchDirection = StretchDirection.DownOnly, HorizontalAlignment = HorizontalAlignment.Left };
        TextBlock? pfeil = null;
        if (k.Trend is { } tr)
        {
            pfeil = Tx(tr switch { A2uiLayout.Trend.Hoch => "↗", A2uiLayout.Trend.Runter => "↘", _ => "→" }, 22, FontWeights.Bold, farbe);
            AutomationProperties.SetName(pfeil, tr switch { A2uiLayout.Trend.Hoch => "steigend", A2uiLayout.Trend.Runter => "fallend", _ => "gleichbleibend" });
        }
        var bezeichnung = k.Bezeichnung.Length == 0 ? null : Gesperrt(k.Bezeichnung.ToUpper(De), 12, FontWeights.SemiBold, 0.6, Farbe.Text2);
        return V(2, bezeichnung, H(6, wert, pfeil), k.Zusatz.Length == 0 ? null : Tx(k.Zusatz, 13, null, Farbe.Text2));
    }

    private static UIElement FortschrittBalken(Knoten.Fortschritt k)
    {
        var farbe = TonFarbe(k.Ton ?? Ton.Info);
        var anteil = Math.Clamp(k.Wert / k.Max, 0, 1);
        if (!double.IsFinite(anteil)) anteil = 0;
        var balken = new Grid { Height = 12 };
        balken.Children.Add(new Border { CornerRadius = new CornerRadius(6), Background = Farbe.Mit(farbe, 0.18) });
        if (anteil > 0)
        {
            var innen = new Grid();
            innen.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(anteil, GridUnitType.Star) });
            innen.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1 - anteil, GridUnitType.Star) });
            var verlauf = new LinearGradientBrush(Farbe.MitWert(Farbe.Wert(farbe), 0.75), Farbe.Wert(farbe), new Point(0, 0.5), new Point(1, 0.5));
            verlauf.Freeze();
            innen.Children.Add(new Border { CornerRadius = new CornerRadius(6), Background = verlauf });
            balken.Children.Add(innen);
        }
        return V(5,
            H(8, Tx(k.Bezeichnung, 14.5, FontWeights.Medium, Farbe.Text, zeilen: 1).Fuell(), Tx($"{Prozent(k.Wert, k.Max)} %", 14.5, FontWeights.Bold, farbe)),
            balken,
            k.Zusatz.Length == 0 ? null : Tx(k.Zusatz, 12.5, null, Farbe.Text2));
    }

    /// <summary>Ring mit Prozentzahl in der Mitte, Bezeichnung und Vergleich darunter.</summary>
    private static UIElement FortschrittRing(Knoten.Fortschritt k)
    {
        var farbe = TonFarbe(k.Ton ?? Ton.Info);
        var anteil = Math.Clamp(k.Wert / k.Max, 0, 1);
        if (!double.IsFinite(anteil)) anteil = 0;
        const double groesse = 98, dicke = 11;
        var ring = new Grid { Width = groesse, Height = groesse, Margin = new Thickness(5), HorizontalAlignment = HorizontalAlignment.Center };
        ring.Children.Add(new Ellipse { Stroke = Farbe.Mit(farbe, 0.18), StrokeThickness = dicke, Margin = new Thickness(dicke / 2) });
        if (anteil >= 0.9999) ring.Children.Add(new Ellipse { Stroke = farbe, StrokeThickness = dicke, Margin = new Thickness(dicke / 2) });
        else if (anteil > 0)
            ring.Children.Add(new Pfad
            {
                Data = Bogen(groesse / 2, groesse / 2, (groesse - dicke) / 2, -90, -90 + anteil * 360),
                Stroke = farbe, StrokeThickness = dicke, StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round,
            });
        var mitte = Tx($"{Prozent(k.Wert, k.Max)} %", 20, FontWeights.Bold, Farbe.Text);
        mitte.HorizontalAlignment = HorizontalAlignment.Center;
        mitte.VerticalAlignment = VerticalAlignment.Center;
        ring.Children.Add(mitte);
        AutomationProperties.SetName(ring, $"{k.Bezeichnung}: {Prozent(k.Wert, k.Max)} Prozent");
        TextBlock? titel = null, zusatz = null;
        if (k.Bezeichnung.Length > 0) { titel = Tx(k.Bezeichnung, 14, FontWeights.SemiBold, Farbe.Text, zeilen: 1); titel.HorizontalAlignment = HorizontalAlignment.Center; }
        if (k.Zusatz.Length > 0) { zusatz = Tx(k.Zusatz, 12.5, null, Farbe.Text2, zeilen: 2); zusatz.TextAlignment = TextAlignment.Center; zusatz.HorizontalAlignment = HorizontalAlignment.Center; }
        return V(4, ring, titel, zusatz);
    }

    /// <summary>Ein Kreisbogen von Winkel a nach b (Grad, 0 = rechts, im Uhrzeigersinn). Volle Kreise zeichnen die Aufrufer als Ellipse:
    /// Ein Bogen über 360° hat gleiche Start- und Endpunkte und bliebe in WPF leer.</summary>
    private static Geometry Bogen(double mx, double my, double r, double a, double b, bool torte = false)
    {
        static Point P(double mx, double my, double r, double grad) { var w = grad * Math.PI / 180; return new Point(mx + r * Math.Cos(w), my + r * Math.Sin(w)); }
        var figur = new PathFigure { StartPoint = torte ? new Point(mx, my) : P(mx, my, r, a), IsClosed = torte, IsFilled = torte };
        if (torte) figur.Segments.Add(new LineSegment(P(mx, my, r, a), true));
        figur.Segments.Add(new ArcSegment(P(mx, my, r, b), new Size(r, r), 0, b - a > 180, SweepDirection.Clockwise, true));
        var g = new PathGeometry(new[] { figur });
        g.Freeze();
        return g;
    }

    /// <summary>Kreis- oder Ringdiagramm mit Legende samt Anteilen in Prozent.</summary>
    private static UIElement KreisDiagramm(Knoten.Diagramm d)
    {
        var werte = d.Reihen.Count > 0 ? d.Reihen[0].Werte : Array.Empty<double>();
        var ring = d.Art == A2uiLayout.DiagrammArt.Ring;
        var summe = werte.Sum();
        var teiler = summe > 0 ? summe : 1;
        var farben = ReihenFarben();
        const double groesse = 128, dicke = 22;
        var flaeche = new Grid { Width = groesse, Height = groesse, VerticalAlignment = VerticalAlignment.Center };
        var start = -90.0;
        var sichtbar = werte.Count(w => w > 0);
        for (var i = 0; i < werte.Count; i++)
        {
            var bogen = werte[i] / teiler * 360;
            var farbe = farben[i % farben.Length];
            if (bogen >= 359.999)
            {
                // Ein einziger Anteil: voller Kreis oder Ring.
                flaeche.Children.Add(ring ? new Ellipse { Stroke = farbe, StrokeThickness = dicke, Margin = new Thickness(dicke / 2) } : new Ellipse { Fill = farbe });
            }
            else if (ring)
            {
                var luecke = sichtbar > 1 ? 1.5 : 0;
                if (bogen > luecke) flaeche.Children.Add(new Pfad { Data = Bogen(groesse / 2, groesse / 2, (groesse - dicke) / 2, start, start + bogen - luecke), Stroke = farbe, StrokeThickness = dicke });
            }
            else if (bogen > 0) flaeche.Children.Add(new Pfad { Data = Bogen(groesse / 2, groesse / 2, groesse / 2, start, start + bogen, torte: true), Fill = farbe });
            start += bogen;
        }
        if (ring)
        {
            var mitte = new Viewbox { Child = Tx(Zahl(summe, d.Einheit), 13.5, FontWeights.Bold, Farbe.Text, zeilen: 1), StretchDirection = StretchDirection.DownOnly, Margin = new Thickness(26) };
            flaeche.Children.Add(mitte);
        }
        AutomationProperties.SetName(flaeche, d.Titel.Length == 0 ? "Kreisdiagramm" : d.Titel);
        var legende = V(6, d.Beschriftungen.Select((b, i) => (UIElement)H(6,
            new Ellipse { Width = 10, Height = 10, Fill = farben[i % farben.Length] },
            Tx(b, 13.5, null, Farbe.Text, zeilen: 1).Fuell(),
            Tx($"{Prozent(i < werte.Count ? werte[i] : 0, teiler)} %", 13, FontWeights.Medium, Farbe.Text2))).ToArray());
        legende.VerticalAlignment = VerticalAlignment.Center;
        return V(8,
            d.Titel.Length == 0 ? null : Tx(d.Titel, 15.5, FontWeights.SemiBold, Farbe.Text),
            H(14, flaeche, legende.Fuell()));
    }

    private static UIElement? Legende(IReadOnlyList<A2uiLayout.Reihe> reihen)
    {
        if (reihen.Count < 2) return null;
        var farben = ReihenFarben();
        var w = new WrapPanel();
        for (var i = 0; i < reihen.Count; i++)
            w.Children.Add(H(5, new Ellipse { Width = 10, Height = 10, Fill = farben[i % farben.Length] },
                Tx(reihen[i].Name.Length == 0 ? $"Reihe {i + 1}" : reihen[i].Name, 12.5, null, Farbe.Text2)).Rand(0, 0, 12, 2));
        return w;
    }

    /// <summary>Waagerechte Balken: Beschriftung und Wert stehen ausgeschrieben daneben; mit negativen Werten zweiseitig um eine Nulllinie.</summary>
    private static UIElement BalkenDiagramm(Knoten.Diagramm d)
    {
        var groesst = d.Reihen.SelectMany(r => r.Werte).Select(Math.Abs).DefaultIfEmpty(0).Max();
        if (groesst <= 0) groesst = 1;
        var zweiseitig = d.Reihen.Any(r => r.Werte.Any(w => w < 0));
        var farben = ReihenFarben();
        var nulllinie = Farbe.Mit(Farbe.Text2, 0.5);

        // anteil ∈ [0, 1] als Sternspalten: kein Messen der Breite nötig, nie negativ.
        Grid Spur(double anteil, Brush farbe, bool rechtsbuendig)
        {
            var g = new Grid { Height = 12 };
            var a = Math.Clamp(anteil, 0, 1);
            if (a <= 0) return g;
            g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(rechtsbuendig ? 1 - a : a, GridUnitType.Star) });
            g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(rechtsbuendig ? a : 1 - a, GridUnitType.Star) });
            var b = new Border { CornerRadius = new CornerRadius(6), Background = farbe };
            Grid.SetColumn(b, rechtsbuendig ? 1 : 0);
            g.Children.Add(b);
            return g;
        }

        var zeilen = new List<UIElement?> { d.Titel.Length == 0 ? null : Tx(d.Titel, 15.5, FontWeights.SemiBold, Farbe.Text), Legende(d.Reihen) };
        for (var i = 0; i < d.Beschriftungen.Count; i++)
        {
            var gruppe = new List<UIElement?> { Tx(d.Beschriftungen[i], 13, null, Farbe.Text2, zeilen: 2) };
            for (var r = 0; r < d.Reihen.Count; r++)
            {
                var w = d.Reihen[r].Werte[i];
                var anteil = Math.Abs(w) / groesst;
                var farbe = farben[r % farben.Length];
                UIElement spur;
                if (zweiseitig)
                {
                    var g = new Grid { Height = 12 };
                    g.ColumnDefinitions.Add(new ColumnDefinition());
                    g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1) });
                    g.ColumnDefinitions.Add(new ColumnDefinition());
                    var links = Spur(w < 0 ? anteil : 0, farbe, rechtsbuendig: true);
                    var linie = new Border { Background = nulllinie };
                    var rechts = Spur(w > 0 ? anteil : 0, farbe, rechtsbuendig: false);
                    Grid.SetColumn(linie, 1);
                    Grid.SetColumn(rechts, 2);
                    g.Children.Add(links); g.Children.Add(linie); g.Children.Add(rechts);
                    spur = g;
                }
                else spur = Spur(anteil, farbe, rechtsbuendig: false);
                var wert = Tx(Zahl(w, d.Einheit), 13, FontWeights.Medium, Farbe.Text, zeilen: 1);
                wert.Width = 96;
                gruppe.Add(H(8, spur.Fuell(), wert));
            }
            zeilen.Add(V(3, gruppe.ToArray()));
        }
        return V(8, zeilen.ToArray());
    }

    /// <summary>Verlauf über die Beschriftungen; kleinster und größter Wert stehen links, erste und letzte Beschriftung darunter.</summary>
    private static UIElement LinienDiagramm(Knoten.Diagramm d)
    {
        var alle = d.Reihen.SelectMany(r => r.Werte).ToList();
        var echtMin = alle.DefaultIfEmpty(0).Min();
        var echtMax = alle.DefaultIfEmpty(0).Max();
        var achse = new DockPanel { Height = 160, Margin = new Thickness(0, 4, 0, 4) };
        var oben = Tx(Zahl(echtMax, d.Einheit), 11.5, null, Farbe.Text2, zeilen: 1);
        DockPanel.SetDock(oben, Dock.Top);
        achse.Children.Add(oben);
        if (echtMin != echtMax)
        {
            var unten = Tx(Zahl(echtMin, d.Einheit), 11.5, null, Farbe.Text2, zeilen: 1);
            DockPanel.SetDock(unten, Dock.Bottom);
            unten.VerticalAlignment = VerticalAlignment.Bottom;
            achse.Children.Add(unten);
        }
        achse.Children.Add(new Border());
        var flaeche = new LinienFlaeche(d, ReihenFarben(), Farbe.Mit(Farbe.Text2, 0.2)) { Height = 160, Margin = new Thickness(0, 4, 0, 4) };
        AutomationProperties.SetName(flaeche, d.Titel.Length == 0 ? "Liniendiagramm" : d.Titel);
        var fuss = new DockPanel { LastChildFill = false };
        var erste = Tx(d.Beschriftungen.FirstOrDefault() ?? "", 12, null, Farbe.Text2, zeilen: 1);
        DockPanel.SetDock(erste, Dock.Left);
        fuss.Children.Add(erste);
        if (d.Beschriftungen.Count > 1)
        {
            var letzte = Tx(d.Beschriftungen[^1], 12, null, Farbe.Text2, zeilen: 1);
            DockPanel.SetDock(letzte, Dock.Right);
            fuss.Children.Add(letzte);
        }
        return V(6,
            d.Titel.Length == 0 ? null : Tx(d.Titel, 15.5, FontWeights.SemiBold, Farbe.Text),
            Legende(d.Reihen),
            HOben(6, achse, flaeche.Fuell()),
            fuss);
    }

    /// <summary>Zeichenfläche des Liniendiagramms (Canvas der Mac-Fassung): Raster, Linien und Punkte, neu bei jeder Größenänderung.</summary>
    private sealed class LinienFlaeche : FrameworkElement
    {
        private readonly Knoten.Diagramm d;
        private readonly Brush[] farben;
        private readonly Pen raster;
        private readonly double min, max;

        public LinienFlaeche(Knoten.Diagramm d, Brush[] farben, Brush rasterFarbe)
        {
            this.d = d;
            this.farben = farben;
            raster = new Pen(rasterFarbe, 1);
            raster.Freeze();
            var alle = d.Reihen.SelectMany(r => r.Werte).ToList();
            var echtMin = alle.DefaultIfEmpty(0).Min();
            var echtMax = alle.DefaultIfEmpty(0).Max();
            // Gleichbleibende Werte: Bereich nur intern weiten, beschriftet werden nur echte Werte.
            var rand = echtMax == echtMin ? Math.Max(Math.Abs(echtMin) * 0.1, 1) : 0;
            min = echtMin - rand;
            max = echtMax + rand;
        }

        protected override void OnRender(DrawingContext dc)
        {
            double b = ActualWidth, h = ActualHeight;
            if (b <= 0 || h <= 0) return;
            var n = d.Beschriftungen.Count;
            double X(int i) => n == 1 ? b / 2 : b * i / (n - 1);
            double Y(double v) => h - (v - min) / (max - min) * h;
            for (var s = 0; s <= 3; s++) { var yy = h * s / 3; dc.DrawLine(raster, new Point(0, yy), new Point(b, yy)); }
            for (var r = 0; r < d.Reihen.Count; r++)
            {
                var farbe = farben[r % farben.Length];
                var stift = new Pen(farbe, 3) { StartLineCap = PenLineCap.Round, EndLineCap = PenLineCap.Round, LineJoin = PenLineJoin.Round };
                stift.Freeze();
                var werte = d.Reihen[r].Werte;
                var g = new StreamGeometry();
                using (var ctx = g.Open())
                {
                    for (var i = 0; i < werte.Count; i++)
                    {
                        if (i == 0) ctx.BeginFigure(new Point(X(i), Y(werte[i])), false, false);
                        else ctx.LineTo(new Point(X(i), Y(werte[i])), true, true);
                    }
                }
                g.Freeze();
                dc.DrawGeometry(null, stift, g);
                for (var i = 0; i < werte.Count; i++) dc.DrawEllipse(farbe, null, new Point(X(i), Y(werte[i])), 3.5, 3.5);
            }
        }
    }

    private static UIElement Tabelle(IReadOnlyList<string> spalten, IReadOnlyList<IReadOnlyList<string>> zeilen)
    {
        // Feste Breite je Spalte nach dem längsten Inhalt, damit Kopf und Zeilen untereinander stehen; breite Tabellen wischen seitlich.
        var breiten = spalten.Select((_, s) => Math.Min(230, Math.Max(72, new[] { spalten[s] }.Concat(zeilen.Select(z => z[s])).Max(t => t.Length) * 8 + 24))).ToList();
        var g = new Grid();
        foreach (var b in breiten) g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(b) });
        for (var z = 0; z <= zeilen.Count; z++) g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        var kopf = new Border { Background = Farbe.Glas(0.08) };
        Grid.SetColumnSpan(kopf, spalten.Count);
        g.Children.Add(kopf);
        for (var z = 1; z <= zeilen.Count; z++)
        {
            if (z % 2 == 0) continue;
            var streifen = new Border { Background = Farbe.Glas(0.03) };
            Grid.SetRow(streifen, z);
            Grid.SetColumnSpan(streifen, spalten.Count);
            g.Children.Add(streifen);
        }
        for (var s = 0; s < spalten.Count; s++)
        {
            var k = Wt(spalten[s], 14, FontWeights.SemiBold);
            k.Margin = new Thickness(10, 8, 10, 8);
            Grid.SetColumn(k, s);
            g.Children.Add(k);
            for (var z = 0; z < zeilen.Count; z++)
            {
                var c = Wt(zeilen[z][s], 14);
                c.Margin = new Thickness(10, 7, 10, 7);
                Grid.SetColumn(c, s);
                Grid.SetRow(c, z + 1);
                g.Children.Add(c);
            }
        }
        return new Border { Child = Waagerecht(g), Background = Farbe.Glas(0.04), CornerRadius = new CornerRadius(12), Padding = new Thickness(0, 0, 0, 2) };
    }

    private static UIElement Plakette(Knoten.Plakette p)
    {
        var farbe = TonFarbe(p.Ton);
        return new Border
        {
            Child = Tx(p.Inhalt, 13, FontWeights.SemiBold, p.Ton == Ton.Neutral ? Farbe.Text : farbe, zeilen: 1),
            Padding = new Thickness(10, 4, 10, 4), Background = Farbe.Mit(farbe, Dunkel ? 0.28 : 0.16), HorizontalAlignment = HorizontalAlignment.Left,
        }.KapselForm();
    }

    private static UIElement Merkmale(Knoten.Merkmale m)
    {
        var g = new Grid();
        g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(0.42, GridUnitType.Star) });
        g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(0.58, GridUnitType.Star) });
        for (var i = 0; i < m.Eintraege.Count; i++)
        {
            g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            var l = Wt(m.Eintraege[i].Bezeichnung, 14, null, Farbe.Text2);
            var w = Wt(m.Eintraege[i].Wert, 14, FontWeights.Medium);
            l.Margin = new Thickness(0, i == 0 ? 0 : 5, 8, 0);
            w.Margin = new Thickness(0, i == 0 ? 0 : 5, 0, 0);
            Grid.SetRow(l, i); Grid.SetRow(w, i); Grid.SetColumn(w, 1);
            g.Children.Add(l); g.Children.Add(w);
        }
        return g;
    }

    private static UIElement Hinweis(Knoten.Hinweis h)
    {
        var farbe = TonFarbe(h.Ton);
        var t = Wt(h.Inhalt, 15);
        t.Margin = new Thickness(12, 10, 12, 10);
        return new Border { Child = t, Background = Farbe.Mit(farbe, Dunkel ? 0.20 : 0.12), BorderBrush = farbe, BorderThickness = new Thickness(4, 0, 0, 0), CornerRadius = new CornerRadius(12) };
    }

    private static UIElement Quelle(Knoten.Quelle q)
    {
        var host = Uri.TryCreate(q.Url, UriKind.Absolute, out var u) ? u.Host : "";
        if (host.StartsWith("www.", StringComparison.OrdinalIgnoreCase)) host = host[4..];
        var zeile = H(6, Sym.Bild("link", 12, Farbe.Blau), Tx(host.Length > 0 && host != q.Titel ? $"{q.Titel} · {host}" : q.Titel, 13.5, null, Farbe.Blau, zeilen: 2));
        // Öffnet nur auf Franks Klick die Seite im Browser; https ist schon beim Prüfen sichergestellt.
        var b = new Border { Child = zeile, Background = Farbe.Klar, Padding = new Thickness(0, 4, 0, 4), HorizontalAlignment = HorizontalAlignment.Left };
        b.Klick(() => { if (u != null) Bau.Oeffne(u); });
        b.Hilfe(q.Url);
        return b;
    }

    /// <summary>Reihe: misst selbst, ob alle Kinder mit MinSpalte nebeneinander passen. Sonst feste Breite und seitlich wischbar.
    /// Die Entscheidung fällt beim Messen nach der angebotenen Breite (nicht über SizeChanged, das gäbe eine Layout-Schleife).</summary>
    private sealed class Reihe : Decorator
    {
        private readonly ReihenFlaeche flaeche;
        private readonly ScrollViewer sv;

        public Reihe(List<UIElement> kinder)
        {
            flaeche = new ReihenFlaeche(kinder);
            sv = Waagerecht(flaeche);
            // Startzustand nebeneinander: Ein wischbarer ScrollViewer misst seinen Inhalt mit unendlicher Breite, dann landete jede Reihe im Wischmodus.
            sv.HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled;
            Child = sv;
        }

        protected override Size MeasureOverride(Size verfuegbar)
        {
            var n = flaeche.Children.Count;
            var breit = !double.IsInfinity(verfuegbar.Width) && verfuegbar.Width >= n * MinSpalte + (n - 1) * ReihenFlaeche.Luecke;
            if (flaeche.Breit != breit)
            {
                flaeche.Breit = breit;
                sv.HorizontalScrollBarVisibility = breit ? ScrollBarVisibility.Disabled : ScrollBarVisibility.Auto;
                flaeche.InvalidateMeasure();
            }
            return base.MeasureOverride(verfuegbar);
        }
    }

    private sealed class ReihenFlaeche : Panel
    {
        public const double Luecke = 10;
        public bool Breit { get; set; } = true;

        public ReihenFlaeche(List<UIElement> kinder) { foreach (var k in kinder) Children.Add(k); }

        private double Spalte(double breite)
        {
            var n = Children.Count;
            return Breit && double.IsFinite(breite) ? Endlich((breite - (n - 1) * Luecke) / n) : WischBreite;
        }

        protected override Size MeasureOverride(Size verfuegbar)
        {
            var w = Spalte(verfuegbar.Width);
            double hoehe = 0;
            foreach (UIElement c in Children)
            {
                c.Measure(new Size(w, double.PositiveInfinity));
                hoehe = Math.Max(hoehe, c.DesiredSize.Height);
            }
            var n = Children.Count;
            return new Size(Endlich(n * w + (n - 1) * Luecke), hoehe);
        }

        protected override Size ArrangeOverride(Size flaeche)
        {
            var w = Breit ? Spalte(flaeche.Width) : WischBreite;
            double x = 0;
            foreach (UIElement c in Children)
            {
                c.Arrange(new Rect(x, 0, w, c.DesiredSize.Height));
                x += w + Luecke;
            }
            return flaeche;
        }
    }
}

/// <summary>Bild aus dem Netz (über BildLader). Kein Bild (Ladefehler, kein Bildtyp): Das Element verschwindet, die Beschreibung steht als kleine Zeile da.</summary>
public sealed class BildBaustein : Border
{
    private readonly string url, beschreibung;
    private readonly A2uiLayout.BildArt art;
    private bool geladen;

    public BildBaustein(string url, string beschreibung, A2uiLayout.BildArt art)
    {
        this.url = url;
        this.beschreibung = beschreibung;
        this.art = art;
        Zeige(BildLader.Shared.StandVon(url));
        Loaded += async (_, _) =>
        {
            if (geladen) return;
            geladen = true;
            var s = BildLader.Shared.StandVon(url);
            if (s.LaedtNoch) { try { s = await BildLader.Shared.Laden(url); } catch { s = BildLader.Stand.Gescheitert; } }
            Zeige(s);
        };
    }

    private double Hoehe => art switch
    {
        A2uiLayout.BildArt.Icon => 32, A2uiLayout.BildArt.Avatar => 48, A2uiLayout.BildArt.Klein => 120, A2uiLayout.BildArt.Gross => 240, A2uiLayout.BildArt.Kopf => 200, _ => 180,
    };

    private void Zeige(BildLader.Stand s)
    {
        var klein = art is A2uiLayout.BildArt.Icon or A2uiLayout.BildArt.Avatar;
        if (s.Fehler)
        {
            Child = beschreibung.Length == 0 ? null : Tx(beschreibung, 12.5, null, Farbe.Text3);
            Visibility = Child == null ? Visibility.Collapsed : Visibility.Visible;
            return;
        }
        Visibility = Visibility.Visible;
        Brush flaeche = s.Bild is { } bild ? new ImageBrush(bild) { Stretch = Stretch.UniformToFill } : Farbe.Glas(0.06);
        if (flaeche.CanFreeze) flaeche.Freeze();
        if (art == A2uiLayout.BildArt.Avatar)
            Child = new Ellipse { Width = Hoehe, Height = Hoehe, Fill = flaeche, HorizontalAlignment = HorizontalAlignment.Left };
        else
            Child = new Border
            {
                Height = Hoehe, Width = klein ? Hoehe : double.NaN, CornerRadius = new CornerRadius(klein ? 8 : 12), Background = flaeche,
                HorizontalAlignment = klein ? HorizontalAlignment.Left : HorizontalAlignment.Stretch,
            };
        if (s.Bild != null) AutomationProperties.SetName(this, beschreibung.Length == 0 ? "Bild" : beschreibung);
    }
}
