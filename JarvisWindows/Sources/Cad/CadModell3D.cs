using System.ComponentModel;
using System.Diagnostics;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Data;
using System.Windows.Input;
using System.Windows.Media;
using static JarvisWindows.Ui;

namespace JarvisWindows;

/// <summary>Was die 3D-Ansicht zu einer Geometrie braucht: Netz (nach Merkmalen geteilt), Merkmale und Maßlinien. Einmal je Geometrie gebaut.</summary>
public sealed class ModellDaten
{
    private ModellDaten(NetzDaten netz, List<Merkmal> merkmale, List<Masslinie3D> linien, float[] draht) { Netz = netz; Merkmale = merkmale; Linien = linien; Draht = draht; }
    public NetzDaten Netz { get; }
    public List<Merkmal> Merkmale { get; }
    public List<Masslinie3D> Linien { get; }
    /// <summary>Linien fürs Drahtmodell (je 6 Werte in mm), einmal je Geometrie.</summary>
    public float[] Draht { get; }

    private static readonly object Sperre = new();
    private static readonly List<(Bauplan Plan, string Werte, ModellDaten Daten)> Ablage = new();

    private static string Schluessel(Geometrie g) =>
        string.Join(";", g.Werte.OrderBy(kv => kv.Key, StringComparer.Ordinal).Select(kv => kv.Key + "=" + kv.Value.ToString("R", System.Globalization.CultureInfo.InvariantCulture)));

    /// <summary>Schon gebaut? (Zeichnen() baut die Oberfläche oft neu; das Netz bleibt.)</summary>
    public static ModellDaten? Vorhanden(Geometrie g)
    {
        var s = Schluessel(g);
        lock (Sperre) return Ablage.FirstOrDefault(x => x.Plan.Equals(g.Plan) && x.Werte == s).Daten;
    }

    /// <summary>Baut die Daten (im Hintergrund aufrufen) und merkt sich die letzten acht.</summary>
    public static ModellDaten Bauen(Geometrie g)
    {
        if (Vorhanden(g) is { } da) return da;
        var n = CadGeometrie.Netz(g);
        var d = new ModellDaten(NetzDaten.Aus(n), Passproben.Merkmale(g), Raum3D.Masslinien3D(g), CadFreiform.Drahtlinien(g, n));
        var s = Schluessel(g);
        lock (Sperre)
        {
            Ablage.Insert(0, (g.Plan, s, d));
            if (Ablage.Count > 8) Ablage.RemoveAt(Ablage.Count - 1);
        }
        return d;
    }
}

/// <summary>
/// Das 3D-Modell mit Zeichenbrett, Maßanzeige (Schalter), Steuerkreuz, Zoomknöpfen, Auswahl per Klick und Vollbild (Handy `ui/CadModell3D.kt`).
/// Der Zustand liegt im Blick: inline und im Vollbild zeigt die Ansicht denselben Blick, dieselben Maße und dieselbe Auswahl.
/// Der Entwurf liefert die Beschriftung der Maße; Passproben gibt es nur für den Arbeitsstand bzw. die gewählte Version.
/// </summary>
public sealed class CadModell3D : Border
{
    private static readonly Brush Dunkelflaeche = Fest(Color.FromArgb(0xCC, 0x2A, 0x2D, 0x34));
    private static readonly Brush Aktiv = Fest(Color.FromRgb(0x3B, 0x82, 0xF6));
    private static readonly Brush Leiste = Fest(Color.FromArgb(0xE6, 0x1B, 0x1D, 0x22));

    private readonly Entwurf entwurf;
    private readonly Geometrie geo;
    private readonly Blick blick;
    private readonly bool imVollbild;
    private readonly bool dunkel = DesignStand.Shared.Dunkel;
    private readonly Grid ebene = new();
    private readonly Vorschau3D ansicht;
    private readonly Border platzhalter;
    private readonly Border masseKnopf = new(), einsKnopf = new(), drahtKnopf = new();
    /// <summary>Schalter oben links (je einzeln an/aus), darunter die Statuszeile des Maßstabs 1:1.</summary>
    private readonly StackPanel schalter = new() { HorizontalAlignment = HorizontalAlignment.Left, VerticalAlignment = VerticalAlignment.Top, Margin = new Thickness(8, 8, 56, 8) };
    private readonly Border status = new() { CornerRadius = new CornerRadius(10), Padding = new Thickness(8, 4, 8, 4), Margin = new Thickness(0, 0, 0, 0), HorizontalAlignment = HorizontalAlignment.Left };
    private readonly TextBlock statusText = Tx("", 12, null, Farbe.Weiss);
    private string? letzterStatus;
    private bool? letzteEins, letzterDraht;
    private readonly Border vollbildKnopf = new();
    private readonly Border auswahlLeiste = new();
    private ModellDaten? daten;
    private bool angemeldet;
    private bool? letzteMasse, letztesVollbild;
    private IReadOnlySet<int>? letzteAuswahl;

    public CadModell3D(Entwurf entwurf, Geometrie geo, Blick blick, bool imVollbild = false)
    {
        this.entwurf = entwurf; this.geo = geo; this.blick = blick; this.imVollbild = imVollbild;
        CornerRadius = new CornerRadius(imVollbild ? 0 : 14);
        ClipToBounds = true;
        ansicht = new Vorschau3D(dunkel, blick, Antippen, (dc, abb, dip) =>
        {
            if (daten == null) return;
            if (blick.Draht) Vorschau3D.Draht(dc, abb, daten.Draht, dunkel);
            // Erst alle Linien, dann alle Beschriftungen: Endpunkte überdecken nie einen Wert.
            if (blick.MasseAn)
            {
                foreach (var l in daten.Linien) Vorschau3D.Masslinie(dc, abb, l, Raum3D.MassText(entwurf, l), dip, false);
                foreach (var l in daten.Linien) Vorschau3D.Masslinie(dc, abb, l, Raum3D.MassText(entwurf, l), dip, true);
            }
        });
        var platzInhalt = V(10, Tx("Die 3D-Ansicht ist im Vollbild geöffnet.", 14, null, Farbe.Text2),
            new KapselKnopf("arrow.up.left.and.arrow.down.right", "Vollbild verlassen", () => blick.VollbildZu?.Invoke()));
        platzInhalt.HorizontalAlignment = HorizontalAlignment.Center;
        platzInhalt.VerticalAlignment = VerticalAlignment.Center;
        platzhalter = new Border { Background = Vorschau3D.Raster(dunkel), Child = platzInhalt };
        ebene.Children.Add(ansicht);
        ebene.Children.Add(platzhalter);

        // Schalter oben links, Vollbild oben rechts, Steuerkreuz mit Zoom und Zurücksetzen unten rechts, Auswahl unten links.
        masseKnopf.Klick(() => blick.MasseAn = !blick.MasseAn);
        einsKnopf.Klick(() => blick.EinsZuEins = !blick.EinsZuEins);
        drahtKnopf.Klick(() => blick.Draht = !blick.Draht);
        var reihe = new WrapPanel();
        foreach (var k in new[] { masseKnopf, einsKnopf, drahtKnopf })
        {
            k.CornerRadius = new CornerRadius(16); k.Padding = new Thickness(10, 6, 10, 6); k.Margin = new Thickness(0, 0, 6, 6); k.Cursor = Cursors.Hand;
            reihe.Children.Add(k);
        }
        schalter.Children.Add(reihe);
        status.Background = Dunkelflaeche;
        var kalibrieren = Tx("Kalibrieren", 12, FontWeights.SemiBold, Fest(Color.FromRgb(0x8A, 0xDF, 0xFF)));
        kalibrieren.Margin = new Thickness(8, 0, 0, 0);
        kalibrieren.Cursor = Cursors.Hand;
        kalibrieren.Klick(() => KalibrierDialog(ansicht.Bildschirm));
        status.Child = H(0, statusText, kalibrieren);
        schalter.Children.Add(status);
        ebene.Children.Add(schalter);

        vollbildKnopf.HorizontalAlignment = HorizontalAlignment.Right; vollbildKnopf.VerticalAlignment = VerticalAlignment.Top; vollbildKnopf.Margin = new Thickness(8);
        vollbildKnopf.Width = 40; vollbildKnopf.Height = 40; vollbildKnopf.CornerRadius = new CornerRadius(20); vollbildKnopf.Background = Dunkelflaeche;
        vollbildKnopf.Klick(() => { if (imVollbild) blick.VollbildZu?.Invoke(); else VollbildOeffnen(entwurf, geo, blick); });
        ebene.Children.Add(vollbildKnopf);

        ebene.Children.Add(Steuerung());

        auswahlLeiste.HorizontalAlignment = HorizontalAlignment.Left; auswahlLeiste.VerticalAlignment = VerticalAlignment.Bottom;
        auswahlLeiste.Margin = new Thickness(8, 8, 140, 8); auswahlLeiste.CornerRadius = new CornerRadius(12); auswahlLeiste.Background = Leiste;
        auswahlLeiste.Padding = new Thickness(10);
        ebene.Children.Add(auswahlLeiste);
        Child = ebene;

        Loaded += (_, _) =>
        {
            if (!angemeldet) { angemeldet = true; blick.Geaendert += Bedienung; CadKalibrierung.Geaendert += Bedienung; }
            Bedienung();
            // Im Vollbild wirken Pfeiltasten und +/− sofort, ohne erst ins Modell zu klicken.
            if (imVollbild) ansicht.Focus();
        };
        Unloaded += (_, _) => { if (angemeldet) { angemeldet = false; blick.Geaendert -= Bedienung; CadKalibrierung.Geaendert -= Bedienung; } };
        // „Ausschnitt“ hängt auch an der Größe der Fläche.
        ansicht.SizeChanged += (_, _) => Bedienung();

        if (ModellDaten.Vorhanden(geo) is { } d) Anwenden(d);
        else Starte(async () => { var neu = await Task.Run(() => ModellDaten.Bauen(geo)); Anwenden(neu); });
        Bedienung();
    }

    private static Brush Fest(Color c) { var b = new SolidColorBrush(c); b.Freeze(); return b; }

    private void Anwenden(ModellDaten d)
    {
        daten = d;
        // Auswahl, die nach einer Maßänderung nicht mehr existiert, fällt weg.
        var ids = d.Merkmale.Select(m => m.Id).ToHashSet();
        if (!blick.Auswahl.All(ids.Contains)) blick.Auswahl = blick.Auswahl.Where(ids.Contains).ToHashSet();
        ansicht.SetzeNetz(d.Netz);
        letzteAuswahl = null;
        Bedienung();
    }

    private void Antippen(Abbildung abb, double x, double y)
    {
        if (daten == null) return;
        var id = Raum3D.Treffer(daten.Netz.Netz, daten.Merkmale, abb, x, y, 28.0);
        if (id >= 0) blick.Umschalten(id);
    }

    /// <summary>Knöpfe und Leisten an den Blick anpassen; nur was sich geändert hat, wird neu gebaut.</summary>
    private void Bedienung()
    {
        if (letzteMasse != blick.MasseAn)
        {
            letzteMasse = blick.MasseAn;
            Schalter(masseKnopf, "Maße", "\uED5E", blick.MasseAn, "Maße im Modell ein- oder ausblenden");
        }
        if (letzteEins != blick.EinsZuEins)
        {
            letzteEins = blick.EinsZuEins;
            Schalter(einsKnopf, "1:1", "\uE799", blick.EinsZuEins, "Maßstab 1:1: das Teil in echter Größe auf dem Bildschirm (nur Anzeige)");
        }
        if (letzterDraht != blick.Draht)
        {
            letzterDraht = blick.Draht;
            Schalter(drahtKnopf, "Draht", "\uE8A9", blick.Draht, "Drahtmodell: Flächen durchsichtig, alle Linien sichtbar, auch die hinteren");
        }
        // Statuszeile des Maßstabs 1:1: kalibriert oder ungefähr, dazu „Ausschnitt“, wenn das Teil nicht ganz ins Bild passt.
        status.Visibility = blick.EinsZuEins ? Visibility.Visible : Visibility.Collapsed;
        if (blick.EinsZuEins)
        {
            var abb = ansicht.Abbildung();
            var ausschnitt = abb != null && ansicht.Grenzen is { } gr && !Raum3D.PasstGanz(abb, gr);
            var text = (CadKalibrierung.Kalibriert(ansicht.Bildschirm) ? "Maßstab 1:1 (kalibriert)" : "≈ 1:1, ungefähr (nicht kalibriert)") + (ausschnitt ? " · Ausschnitt" : "");
            if (text != letzterStatus) { letzterStatus = text; statusText.Text = text; }
        }
        if (letztesVollbild != blick.Vollbild)
        {
            letztesVollbild = blick.Vollbild;
            var offen = imVollbild;
            vollbildKnopf.Child = Glyphe(offen ? "\uE73F" : "\uE740", 18);
            AutomationProperties.SetName(vollbildKnopf, offen ? "Vollbild verlassen" : "Vollbild");
            vollbildKnopf.Hilfe(offen ? "Vollbild verlassen (Esc)" : "Vollbild");
            // Inline nur ein Platzhalter, solange das Vollbild offen ist: keine zweite gleichzeitige Darstellung.
            var platz = !imVollbild && blick.Vollbild;
            platzhalter.Visibility = platz ? Visibility.Visible : Visibility.Collapsed;
            ansicht.Visibility = platz ? Visibility.Collapsed : Visibility.Visible;
            foreach (UIElement k in ebene.Children) if (k != ansicht && k != platzhalter) k.Visibility = platz ? Visibility.Collapsed : Visibility.Visible;
            letzteAuswahl = null;
        }
        if (!ReferenceEquals(letzteAuswahl, blick.Auswahl))
        {
            letzteAuswahl = blick.Auswahl;
            var namen = daten?.Merkmale.Where(m => blick.Auswahl.Contains(m.Id)).Select(m => m.Titel).ToList() ?? new List<string>();
            if (namen.Count == 0 || (!imVollbild && blick.Vollbild)) auswahlLeiste.Visibility = Visibility.Collapsed;
            else
            {
                auswahlLeiste.Visibility = Visibility.Visible;
                auswahlLeiste.Child = V(6, Tx(string.Join(", ", namen), 13, null, Farbe.Weiss),
                    H(8, KleinerKnopf("Passprobe …", true, () => PassprobeZeigen(Passproben.Passprobe(entwurf, blick.Auswahl), daten, dunkel)),
                        KleinerKnopf("Auswahl aufheben", false, () => blick.Auswahl = new HashSet<int>())));
            }
        }
    }

    private static void Schalter(Border k, string text, string glyphe, bool an, string hilfe)
    {
        k.Child = KleinerInhalt(text, glyphe);
        k.Background = an ? Aktiv : Dunkelflaeche;
        AutomationProperties.SetName(k, text + (an ? " an" : " aus"));
        k.Hilfe(hilfe);
    }

    /// <summary>Kalibrierung des Bildschirmmaßes: Eine Bankkarte (85,6 mm) oder ein Lineal anlegen und die Linie gleich lang stellen.</summary>
    public static void KalibrierDialog(string schluessel)
    {
        Action zu = () => { };
        var basis = CadKalibrierung.EINHEITEN_PRO_MM;
        var faktor = CadKalibrierung.Faktor(schluessel);
        var orange = Fest(Color.FromRgb(0xE0, 0x8A, 0x1E));
        // Passt die Kartenbreite nicht, dient die Kartenhöhe als Referenz (Inhalt 560 − 2 · 24 breit).
        const double platz = (560 - 48) * 0.95;
        var bezug = 85.6 * basis * 1.25 <= platz ? 85.6 : 53.98;
        var linie = new Malflaeche(dc =>
        {
            var laenge = bezug * basis * faktor;
            const double y = 28;
            dc.DrawLine(new Pen(orange, 3), new Point(0, y), new Point(laenge, y));
            dc.DrawLine(new Pen(orange, 2), new Point(1, y - 14), new Point(1, y + 14));
            dc.DrawLine(new Pen(orange, 2), new Point(laenge - 1, y - 14), new Point(laenge - 1, y + 14));
        }) { Height = 56 };
        var korrektur = Tx("", 12, null, Farbe.Text3);
        void Korrektur() => korrektur.Text = $"Korrektur: {CadModell.Mm((faktor - 1) * 100)} %";
        Korrektur();
        var regler = new Slider { Minimum = 0.8, Maximum = 1.25, Value = faktor, SmallChange = 0.001, LargeChange = 0.01 };
        regler.ValueChanged += (_, e) => { faktor = e.NewValue; Korrektur(); linie.InvalidateVisual(); };
        var inhalt = V(10,
            Tx("Bildschirmmaß kalibrieren", 18, FontWeights.SemiBold, Farbe.Text),
            Tx(bezug > 60 ? "Lege eine Bankkarte (85,6 mm breit) oder ein Lineal an die Linie und ziehe den Regler, bis die Linie genau 85,6 mm lang ist."
                : "Lege eine Bankkarte hochkant (53,98 mm hoch) oder ein Lineal an die Linie und ziehe den Regler, bis die Linie genau 53,98 mm lang ist.", 14, null, Farbe.Text2),
            linie, regler, korrektur,
            H(8, new KapselKnopf("arrow.uturn.backward", "Zurücksetzen", () => { CadKalibrierung.Zuruecksetzen(schluessel); zu(); }),
                new KapselKnopf("xmark", "Abbrechen", () => zu()),
                new KapselKnopf("checkmark", "Übernehmen", () => { CadKalibrierung.Speichern(schluessel, faktor); zu(); }, hervorgehoben: true)));
        zu = Dialog.Blatt(new Border { Child = inhalt, Padding = new Thickness(24), Width = 560 });
    }

    /// <summary>Fläche, die nur bei InvalidateVisual neu zeichnet.</summary>
    private sealed class Malflaeche : FrameworkElement
    {
        private readonly Action<DrawingContext> malen;
        public Malflaeche(Action<DrawingContext> malen) { this.malen = malen; }
        protected override void OnRender(DrawingContext dc) => malen(dc);
    }

    private static TextBlock Glyphe(string zeichen, double groesse) => new()
    {
        Text = zeichen, FontFamily = Sym.Schrift, FontSize = groesse, Foreground = Brushes.White,
        HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center, IsHitTestVisible = false,
    };

    private static UIElement KleinerInhalt(string text, string? glyphe) =>
        H(6, glyphe != null ? Glyphe(glyphe, 14) : null, Tx(text, 13, FontWeights.Medium, Farbe.Weiss));

    private static Border KleinerKnopf(string text, bool aktiv, Action aktion) => new Border
    {
        CornerRadius = new CornerRadius(16), Padding = new Thickness(10, 6, 10, 6), Background = aktiv ? Aktiv : Dunkelflaeche, Child = KleinerInhalt(text, null),
        Cursor = Cursors.Hand,
    }.Klick(aktion);

    /// <summary>Runder Knopf mit Dauerdruck (RepeatButton), nimmt der Ansicht nie den Fokus.</summary>
    private static RepeatButton Wiederholknopf(string zeichen, string name, Action aktion)
    {
        var vorlage = new ControlTemplate(typeof(RepeatButton));
        var rahmen = new FrameworkElementFactory(typeof(Border));
        rahmen.SetValue(Border.CornerRadiusProperty, new CornerRadius(17));
        rahmen.SetBinding(Border.BackgroundProperty, new Binding(nameof(Control.Background)) { RelativeSource = RelativeSource.TemplatedParent });
        var inhalt = new FrameworkElementFactory(typeof(ContentPresenter));
        inhalt.SetValue(FrameworkElement.HorizontalAlignmentProperty, HorizontalAlignment.Center);
        inhalt.SetValue(FrameworkElement.VerticalAlignmentProperty, VerticalAlignment.Center);
        rahmen.AppendChild(inhalt);
        vorlage.VisualTree = rahmen;
        var k = new RepeatButton
        {
            Template = vorlage, Width = 34, Height = 34, Background = Dunkelflaeche, Content = Glyphe(zeichen, 14), Focusable = false,
            Delay = 350, Interval = 120, Cursor = Cursors.Hand, ToolTip = name,
        };
        AutomationProperties.SetName(k, name);
        k.Click += (_, _) => aktion();
        k.MouseEnter += (_, _) => k.Background = Fest(Color.FromArgb(0xEE, 0x3A, 0x3E, 0x48));
        k.MouseLeave += (_, _) => k.Background = Dunkelflaeche;
        return k;
    }

    /// <summary>Steuerkreuz (je 15°), darunter Plus/Minus für den Zoom und „Ansicht zurücksetzen“.</summary>
    private UIElement Steuerung()
    {
        var kreuz = new Grid();
        for (var i = 0; i < 3; i++) { kreuz.RowDefinitions.Add(new RowDefinition { Height = new GridLength(36) }); kreuz.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(36) }); }
        void Setze(UIElement e, int zeile, int spalte) { Grid.SetRow(e, zeile); Grid.SetColumn(e, spalte); kreuz.Children.Add(e); }
        Setze(Wiederholknopf(Sym.Zeichen("chevron.up"), "Hoch drehen", () => Vorschau3D.Schritt(blick, 0, -1)), 0, 1);
        Setze(Wiederholknopf(Sym.Zeichen("chevron.left"), "Links drehen", () => Vorschau3D.Schritt(blick, -1, 0)), 1, 0);
        Setze(Wiederholknopf(Sym.Zeichen("chevron.right"), "Rechts drehen", () => Vorschau3D.Schritt(blick, 1, 0)), 1, 2);
        Setze(Wiederholknopf(Sym.Zeichen("chevron.down"), "Runter drehen", () => Vorschau3D.Schritt(blick, 0, 1)), 2, 1);
        var zoom = H(4, Wiederholknopf(Sym.Zeichen("minus"), "Verkleinern", () => Vorschau3D.Zoomen(blick, false)),
            Wiederholknopf(Sym.Zeichen("plus"), "Vergrößern", () => Vorschau3D.Zoomen(blick, true)));
        var zurueck = new Border
        {
            Width = 40, Height = 40, CornerRadius = new CornerRadius(20), Background = Dunkelflaeche, Child = Glyphe("\uE72C", 16), Cursor = Cursors.Hand,
            HorizontalAlignment = HorizontalAlignment.Center,
        }.Klick(blick.Zuruecksetzen).Hilfe("Ansicht zurücksetzen");
        AutomationProperties.SetName(zurueck, "Ansicht zurücksetzen");
        var spalte = new StackPanel { HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Bottom, Margin = new Thickness(8) };
        spalte.Children.Add(kreuz);
        zoom.HorizontalAlignment = HorizontalAlignment.Center;
        zoom.Margin = new Thickness(0, 6, 0, 0);
        spalte.Children.Add(zoom);
        zurueck.Margin = new Thickness(0, 6, 0, 0);
        spalte.Children.Add(zurueck);
        return spalte;
    }

    /// <summary>Vollbild als Ebene über dem ganzen Hauptfenster mit einer zweiten Ansicht auf denselben Blick. Esc oder das Symbol schließt.</summary>
    public static void VollbildOeffnen(Entwurf entwurf, Geometrie geo, Blick blick)
    {
        var fenster = HauptFenster.Aktuell;
        if (fenster == null || blick.VollbildZu != null) return;
        var rahmen = new Border { Child = new CadModell3D(entwurf, geo, blick, imVollbild: true), Background = Vorschau3D.Raster(DesignStand.Shared.Dunkel) };
        var zu = fenster.Ueberlagerung(rahmen, () => { blick.VollbildZu = null; blick.VollbildNeu = null; blick.Vollbild = false; });
        // Ueberlagerung zentriert; das Vollbild füllt das Fenster.
        rahmen.HorizontalAlignment = HorizontalAlignment.Stretch;
        rahmen.VerticalAlignment = VerticalAlignment.Stretch;
        blick.VollbildZu = () => { blick.VollbildZu = null; blick.VollbildNeu = null; zu(); blick.Vollbild = false; };
        blick.VollbildNeu = (e, g) => rahmen.Child = new CadModell3D(e, g, blick, imVollbild: true);
        blick.Vollbild = true;
    }

    /// <summary>Vorschau der Passprobe: wo geschnitten wird, relevante Maße, Volumen; erst nach Bestätigung entsteht die 3MF-Datei.</summary>
    public static void PassprobeZeigen(PassprobeErgebnis erg, ModellDaten? original, bool dunkel)
    {
        Action zu = () => { };
        var inhalt = V(8, Tx("Passprobe", 20, FontWeights.SemiBold, Farbe.Text));
        switch (erg)
        {
            case PassprobeErgebnis.Abgelehnt ab:
                inhalt.Children.Add(Tx(ab.Grund, 15, null, Farbe.Text).Rand(0, 2, 0, 0));
                inhalt.Children.Add(new KapselKnopf("xmark", "Schließen", () => zu(), hervorgehoben: true).Rand(0, 10, 0, 0));
                break;
            case PassprobeErgebnis.Ok ok:
                {
                    var p = ok.Probe;
                    inhalt.Children.Add(Tx(p.Name, 13, null, Farbe.Text2));
                    // Links das Original mit den Schnittgrenzen, rechts das Probestück allein.
                    var links = new Vorschau3D(dunkel, new Blick(), null, (dc, abb, _) => Vorschau3D.Grenzlinien(dc, abb, p.Grenzlinien)) { Height = 220, CornerRadius = new CornerRadius(12) };
                    if (original != null) links.SetzeNetz(original.Netz);
                    var rechts = new Vorschau3D(dunkel, new Blick()) { Height = 220, CornerRadius = new CornerRadius(12) };
                    Starte(async () => { var d = await Task.Run(() => ModellDaten.Bauen(p.Geometrie)); rechts.SetzeNetz(d.Netz); });
                    var reihe = new UniformGrid { Columns = 2 };
                    reihe.Children.Add(V(4, Tx("Original mit Schnittgrenzen", 12, null, Farbe.Text3), links).Rand(0, 0, 4, 0));
                    reihe.Children.Add(V(4, Tx("Probestück", 12, null, Farbe.Text3), rechts).Rand(4, 0, 0, 0));
                    inhalt.Children.Add(reihe);
                    foreach (var z in p.Zeilen) inhalt.Children.Add(Tx("• " + z, 14, null, Farbe.Text));
                    inhalt.Children.Add(Tx("Schnittgrenzen", 15, FontWeights.SemiBold, Farbe.Text).Rand(0, 4, 0, 0));
                    foreach (var z in p.Schnitt) inhalt.Children.Add(Tx("• " + z, 14, null, Farbe.Text));
                    inhalt.Children.Add(Tx($"Volumen: Original {CadModell.Mm(p.VolumenOriginal / 1000)} cm³, Probestück {CadModell.Mm(p.VolumenProbe / 1000)} cm³ ({(long)Math.Floor(p.Anteil * 100 + 0.5)} %).", 14, null, Farbe.Text));
                    inhalt.Children.Add(Tx("Der Entwurf bleibt unverändert. Es wird nichts gedruckt; die 3MF-Datei (Einheit mm, Maßstab 1:1) öffnest du selbst im Slicer.", 13, null, Farbe.Text2));
                    var meldung = Tx("", 14, null, Farbe.Gruen);
                    meldung.Visibility = Visibility.Collapsed;
                    inhalt.Children.Add(meldung);
                    void Melden(string t, bool fehler) { meldung.Text = t; meldung.Foreground = fehler ? Farbe.Rot : Farbe.Gruen; meldung.Visibility = Visibility.Visible; }
                    var knoepfe = H(8);
                    string? datei = null;
                    var arbeitet = false;
                    void Fertig()
                    {
                        knoepfe.Children.Clear();
                        knoepfe.Children.Add(new KapselKnopf("folder.fill", "Im Ordner zeigen", () =>
                        {
                            try { Process.Start(new ProcessStartInfo("explorer.exe", $"/select,\"{datei}\"") { UseShellExecute = false })?.Dispose(); }
                            catch (Exception ex) { Melden("Explorer ließ sich nicht öffnen: " + ex.Message, true); }
                        }));
                        knoepfe.Children.Add(new KapselKnopf("square.stack.3d.up.fill", "Im Slicer öffnen", () =>
                        {
                            try { Process.Start(new ProcessStartInfo(datei!) { UseShellExecute = true })?.Dispose(); }
                            catch (Win32Exception) { Melden("Kein Programm für 3MF gefunden. Über „Im Ordner zeigen“ selbst im Slicer öffnen.", true); }
                            catch (Exception ex) { Melden("Öffnen fehlgeschlagen: " + ex.Message, true); }
                        }));
                        knoepfe.Children.Add(new KapselKnopf("checkmark", "Fertig", () => zu(), hervorgehoben: true));
                    }
                    knoepfe.Children.Add(new KapselKnopf("xmark", "Abbrechen", () => zu()));
                    knoepfe.Children.Add(new KapselKnopf("square.and.arrow.down", "3MF erzeugen", () =>
                    {
                        if (arbeitet) return;
                        var d = new Microsoft.Win32.SaveFileDialog { FileName = p.Dateiname, Filter = "3MF-Datei|*.3mf", DefaultExt = ".3mf", AddExtension = true, Title = "Passprobe speichern" };
                        if (d.ShowDialog(HauptFenster.Aktuell) != true) return;
                        var pfad = d.FileName;
                        arbeitet = true;
                        Starte(async () =>
                        {
                            try
                            {
                                // Nur die Probe wird geschrieben; der Entwurf wird weder gespeichert noch verändert.
                                await Task.Run(() => File.WriteAllBytes(pfad, CadDateien.DreiMf(CadGeometrie.Netz(p.Geometrie), p.Name)));
                                datei = pfad;
                                Melden("Gespeichert: " + Path.GetFileName(pfad), false);
                                Fertig();
                            }
                            catch (Exception ex) { Melden("Speichern fehlgeschlagen: " + ex.Message, true); }
                            finally { arbeitet = false; }
                        });
                    }, hervorgehoben: true));
                    inhalt.Children.Add(knoepfe.Rand(0, 10, 0, 0));
                    break;
                }
        }
        var hoehe = HauptFenster.Aktuell is { } f && f.ActualHeight > 200 ? f.ActualHeight - 60 : 700;
        zu = Dialog.Blatt(new Scroller(new Border { Child = inhalt, Padding = new Thickness(24), Width = 760 }) { MaxHeight = hoehe });
    }
}
