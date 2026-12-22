using System.ComponentModel;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using static JarvisWindows.Ui;

namespace JarvisWindows;

/// <summary>Die Sprechblase unten, auf dem Startbildschirm und im Gespräch gleich und wie am Handy: eingeklappt nur die untere Zeile mit Plus, Modell, Mikrofon und genau einem Knopf
/// (Abbrechen, solange Jarvis arbeitet, der Pfeil, sobald Text oder ein Anhang da ist, sonst Live). Der freie Platz oder das Mikrofon öffnet sie nach oben, ein weiterer Druck
/// verkleinert sie wieder; mit Text bleibt sie offen und zeigt den Papierkorb. Ohne gespraech (Startbildschirm) beginnt das Absenden ein neues Gespräch.</summary>
public sealed class EingabeBlase : Decorator
{
    private readonly Gespraech? gespraech;
    private readonly AppSteuerung steuerung = AppSteuerung.Shared;
    private readonly TextFeld feld;
    private readonly Grid feldZeile = new() { ClipToBounds = true };
    private readonly Border kapsel;
    private readonly Decorator anhangPlatz = new();
    private readonly Decorator diktatPlatz = new();
    private readonly TextBlock fehlerText;
    private bool diktiert;
    private string diktatFehler = "";
    private bool nachDiktatSenden;
    private bool weg;
    private bool angemeldet;
    private bool? kompaktGezeigt;
    private readonly Border frei;

    private bool HatText => steuerung.EingabeText.Trim().Length > 0;
    private bool Kompakt => steuerung.BlaseKompakt && steuerung.EingabeText.Length == 0;

    public EingabeBlase(Gespraech? g)
    {
        gespraech = g;
        feld = new TextFeld("Frag Jarvis oder sag, was er am PC tun soll …  (⏎ senden, ⇧⏎ neue Zeile)", 15, mehrzeilig: true, text: steuerung.EingabeText,
            schreiben: t => { if (steuerung.EingabeText != t) steuerung.EingabeText = t; });
        feld.Box.MaxLines = 10;
        feld.Box.MinLines = 1;
        feld.Box.VerticalScrollBarVisibility = ScrollBarVisibility.Hidden;
        feld.Margin = new Thickness(0, 8, 0, 8);
        feld.Box.PreviewKeyDown += (_, e) =>
        {
            if (e.Key != Key.Return) return;
            if ((Keyboard.Modifiers & ModifierKeys.Shift) != 0) return;
            e.Handled = true;
            Senden();
        };

        // Eingeklappt bleibt das Feld unsichtbar im Fokus: Wer einfach lostippt, öffnet die Blase damit.
        feldZeile.ColumnDefinitions.Add(new ColumnDefinition());
        feldZeile.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        feldZeile.Margin = new Thickness(8, 0, 0, 0);
        feldZeile.Children.Add(feld);
        var leeren = new Reaktiv(LeerenKnopf, new[] { nameof(AppSteuerung.EingabeText), nameof(AppSteuerung.GeleerterText), nameof(Diktat.Aktiv) }, steuerung, Diktat.Shared);
        leeren.Margin = new Thickness(6, 4, 0, 0);
        leeren.VerticalAlignment = VerticalAlignment.Top;
        Grid.SetColumn(leeren, 1);
        feldZeile.Children.Add(leeren);

        // Wie am Handy schaltet der freie Platz zwischen Plus und Modell um.
        frei = new Border { Background = Farbe.Klar, Height = 34 }.Fuell();
        frei.Klick(Umschalten);
        var untereZeile = H(10, PlusMenue(), frei, new ModellKapsel(), DiktatKnopfBauen(),
            new Reaktiv(RechterKnopf, new[] { nameof(AppSteuerung.EingabeText), nameof(AppSteuerung.Anhang), nameof(AppSteuerung.Video), nameof(AppSteuerung.Fragen), nameof(AppSteuerung.GespraechInhalt), nameof(SprachSchleife.Zustand) }, steuerung, SprachSchleife.Shared));

        kapsel = new Border
        {
            CornerRadius = new CornerRadius(24), Background = Farbe.Glas(0.07), BorderThickness = new Thickness(1), BorderBrush = Farbe.Glas(0.1), Padding = new Thickness(10, 6, 8, 6),
            Child = V(0, feldZeile, untereZeile),
        };
        fehlerText = Tx("", 12, null, Farbe.Warnung);
        fehlerText.Visibility = Visibility.Collapsed;
        var inhalt = V(8, anhangPlatz.Sichtbar(false), diktatPlatz.Sichtbar(false), fehlerText, kapsel);
        Child = new Border { Child = inhalt, MaxWidth = 940, Padding = new Thickness(40, 6, 40, 22) };

        feld.Box.GotKeyboardFocus += (_, _) => RandAbgleich();
        feld.Box.LostKeyboardFocus += (_, _) => RandAbgleich();
        SizeChanged += (_, e) => steuerung.BlaseHoehe = e.NewSize.Height;
        Loaded += (_, _) =>
        {
            weg = false;
            if (!angemeldet)
            {
                angemeldet = true;
                steuerung.PropertyChanged += SteuerungGeaendert;
                Diktat.Shared.PropertyChanged += DiktatGeaendert;
                SprachSchleife.Shared.PropertyChanged += DiktatGeaendert;
            }
            KompaktAbgleich(false);
            AnhangZeichnen();
            DiktatAbgleich();
            FokusNehmen();
            // Beim Fensterstart nimmt sonst das erste Textfeld der Leiste den Fokus.
            Starte(async () => { await Task.Delay(150); if (!weg) FokusNehmen(); });
        };
        Unloaded += (_, _) =>
        {
            weg = true;
            angemeldet = false;
            steuerung.PropertyChanged -= SteuerungGeaendert;
            Diktat.Shared.PropertyChanged -= DiktatGeaendert;
            SprachSchleife.Shared.PropertyChanged -= DiktatGeaendert;
        };
    }

    private void SteuerungGeaendert(object? s, PropertyChangedEventArgs e)
    {
        switch (e.PropertyName)
        {
            case nameof(AppSteuerung.EingabeText):
                if (feld.Text != steuerung.EingabeText) { feld.Text = steuerung.EingabeText; feld.Box.CaretIndex = feld.Text.Length; }
                KompaktAbgleich(true);
                break;
            case nameof(AppSteuerung.BlaseKompakt):
                KompaktAbgleich(true);
                break;
            case nameof(AppSteuerung.BlaseFokus):
                FokusNehmen();
                break;
            case nameof(AppSteuerung.Anhang):
            case nameof(AppSteuerung.Video):
            case nameof(AppSteuerung.VideoVorschau):
                AnhangZeichnen();
                break;
            case nameof(AppSteuerung.AnhangFehler):
                diktatFehler = steuerung.AnhangFehler ?? "";
                FehlerZeigen();
                break;
        }
    }

    private void DiktatGeaendert(object? s, PropertyChangedEventArgs e)
    {
        if (e.PropertyName is nameof(Diktat.Aktiv) or nameof(SprachSchleife.Zustand) or null) DiktatAbgleich();
    }

    private void DiktatAbgleich()
    {
        var zeige = Diktat.Shared.Aktiv && (diktiert || SprachSchleife.Shared.Zustand == SprachZustand.Hoert);
        if (zeige == diktatPlatz.IsVisible && diktatPlatz.Child != null) return;
        diktatPlatz.Visibility = zeige ? Visibility.Visible : Visibility.Collapsed;
        diktatPlatz.Child = zeige ? new DiktatStatus(13, 2) : null;
    }

    private void FokusNehmen() => Spaeter(() => { feld.Box.Focus(); Keyboard.Focus(feld.Box); });

    private void RandAbgleich() => kapsel.BorderBrush = Farbe.Glas(feld.Box.IsKeyboardFocused && !Kompakt ? 0.2 : 0.1);

    /// <summary>Klappt die Feldzeile mit 0,18 s ein oder aus (.animation(.easeOut(duration: 0.18), value: kompakt)).</summary>
    private void KompaktAbgleich(bool animiert)
    {
        var k = Kompakt;
        if (kompaktGezeigt == k) return;
        kompaktGezeigt = k;
        feldZeile.IsHitTestVisible = !k;
        feldZeile.Opacity = k ? 0 : 1;
        frei.Hilfe(k ? "Eingabe öffnen" : "Eingabe verkleinern");
        RandAbgleich();
        var kurve = new QuadraticEase { EasingMode = EasingMode.EaseOut };
        if (!animiert) { feldZeile.BeginAnimation(MaxHeightProperty, null); feldZeile.MaxHeight = k ? 0 : double.PositiveInfinity; return; }
        if (k)
        {
            var a = new DoubleAnimation(feldZeile.ActualHeight, 0, new Duration(TimeSpan.FromMilliseconds(180))) { EasingFunction = kurve };
            feldZeile.BeginAnimation(MaxHeightProperty, a);
        }
        else
        {
            var a = new DoubleAnimation(0, 56, new Duration(TimeSpan.FromMilliseconds(180))) { EasingFunction = kurve, FillBehavior = FillBehavior.Stop };
            a.Completed += (_, _) => { if (!Kompakt) feldZeile.MaxHeight = double.PositiveInfinity; };
            feldZeile.MaxHeight = double.PositiveInfinity;
            feldZeile.BeginAnimation(MaxHeightProperty, a);
        }
    }

    private void Umschalten()
    {
        if (Kompakt) { steuerung.BlaseKompakt = false; FokusNehmen(); }
        else if (!HatText) { steuerung.BlaseKompakt = true; steuerung.EingabeText = ""; }
        else FokusNehmen();
    }

    private void AnhangZeichnen()
    {
        var teile = new List<UIElement>();
        if (steuerung.Anhang is { } a && BildHelfer.Bild(a, 140) is { } bild) teile.Add(H(8, RundBild(bild, 70, 10), Weg(() => steuerung.Anhang = null)));
        if (steuerung.Video is { } v) teile.Add(H(8, VideoKachel(v, steuerung.VideoVorschau, 70), Weg(() => steuerung.Video = null)));
        if (teile.Count == 0) { anhangPlatz.Child = null; anhangPlatz.Visibility = Visibility.Collapsed; return; }
        anhangPlatz.Visibility = Visibility.Visible;
        teile.Add(Spacer());
        anhangPlatz.Child = H(14, teile.ToArray());
    }

    private static UIElement Weg(Action weg)
    {
        var x = Sym.Bild("xmark.circle.fill", 15, Farbe.Text2);
        x.IsHitTestVisible = true;
        x.Background = Farbe.Klar;
        x.Klick(weg);
        return x;
    }

    /// <summary>Kachel eines angehängten Videos (Eingabe und Franks Nachricht): Vorschaubild oder Filmsymbol, darunter Länge und Name.</summary>
    public static FrameworkElement VideoKachel(VideoVerweis v, byte[]? vorschau, double hoehe)
    {
        var flaeche = new Grid { Height = hoehe, Width = hoehe * 16 / 9 };
        if (vorschau != null && BildHelfer.Bild(vorschau, (int)(hoehe * 2)) is { } b) flaeche.Children.Add(new Image { Source = b, Stretch = Stretch.UniformToFill });
        else flaeche.Children.Add(new Border { Background = Farbe.Glas(0.12) });
        var symbol = Sym.Bild("play.fill", hoehe / 4, Farbe.Weiss);
        symbol.HorizontalAlignment = HorizontalAlignment.Center;
        symbol.VerticalAlignment = VerticalAlignment.Center;
        flaeche.Children.Add(symbol);
        var laenge = new Border
        {
            Background = new SolidColorBrush(Color.FromArgb(150, 0, 0, 0)), CornerRadius = new CornerRadius(4), Padding = new Thickness(4, 1, 4, 1), Margin = new Thickness(4),
            HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Bottom,
            Child = Tx(VideoQuelle.Zeit(v.Info.DauerMs / 1000.0), 10, null, Farbe.Weiss),
        };
        flaeche.Children.Add(laenge);
        var rahmen = new Border { CornerRadius = new CornerRadius(10), ClipToBounds = true, Child = flaeche };
        rahmen.Clip = new RectangleGeometry(new Rect(0, 0, flaeche.Width, hoehe), 10, 10);
        var name = Tx(v.Name, 11, null, Farbe.Text2);
        name.TextTrimming = TextTrimming.CharacterEllipsis;
        name.MaxWidth = flaeche.Width;
        var kachel = V(3, rahmen, name);
        kachel.ToolTip = v.Pfad;
        return kachel;
    }

    /// <summary>Fester Platz wie am Handy, damit die Blase beim ersten Zeichen nicht springt: mit Text der Papierkorb, gleich danach „Rückgängig“.</summary>
    private UIElement LeerenKnopf()
    {
        var platz = new Grid { Width = 30, Height = 30 };
        if (HatText && !Diktat.Shared.Aktiv)
        {
            platz.Children.Add(Sym.Bild("trash", 13, Farbe.Text3));
            platz.Klick(() =>
            {
                steuerung.GeleerterText = steuerung.EingabeText;
                var gemerkt = steuerung.GeleerterText;
                steuerung.EingabeText = "";
                steuerung.GeleerterText = gemerkt;
                FokusNehmen();
            }).Hilfe("Text löschen");
        }
        else if (steuerung.EingabeText.Length == 0 && steuerung.GeleerterText is { } alt)
        {
            platz.Children.Add(Sym.Bild("arrow.uturn.backward", 13, Farbe.Haupt));
            platz.Klick(() => { steuerung.EingabeText = alt; FokusNehmen(); }).Hilfe("Gelöschten Text zurückholen");
        }
        return platz;
    }

    private FrameworkElement PlusMenue()
    {
        var knopf = new Border { Width = 34, Height = 34, CornerRadius = new CornerRadius(17), Background = Farbe.Glas(0.07), Child = Sym.Bild("plus", 15, Farbe.Text) };
        knopf.Klick(() =>
        {
            var e = new List<MenuEintrag>
            {
                new("Bildschirmfoto anhängen", () => Starte(async () => steuerung.Anhang = await Task.Run(Bildschirmfoto))),
                new("Bild auswählen …", BildWaehlen),
                new("Video auswählen …", VideoWaehlen),
                // Drucker-Skill nur auf ausdrücklichen Aufruf: ein angehängtes Bild wird das erste Foto eines neuen Entwurfs.
                new(steuerung.Anhang != null ? "Drucker-Skill mit diesem Bild" : "Drucker-Skill öffnen", CadOeffnen),
                MenuEintrag.Linie,
                new("An den Programmierer übergeben", steuerung.ProgrammiererUmschalten),
            };
            if (steuerung.NachtragMoeglich) e.Add(new MenuEintrag("Nachtrag", steuerung.NachtragUmschalten));
            JarvisMenue.Zeige(knopf, e);
        });
        return knopf;
    }

    private UIElement DiktatKnopfBauen() => new DiktatKnopf(new TextBindung(() => steuerung.EingabeText, t => steuerung.EingabeText = t), vorschau: false, meldeLaeuft: laeuft =>
    {
        if (weg) return;
        diktiert = laeuft;
        if (laeuft) steuerung.BlaseKompakt = false;
        else
        {
            FokusNehmen();
            // Kam nichts an, verkleinert das Stoppen die Blase wieder.
            if (!HatText) { steuerung.BlaseKompakt = true; steuerung.EingabeText = ""; }
        }
        DiktatAbgleich();
        if (!laeuft && nachDiktatSenden) { nachDiktatSenden = false; Senden(); }
    }, meldeFehler: f => { diktatFehler = f; FehlerZeigen(); });

    private void FehlerZeigen()
    {
        fehlerText.Text = diktatFehler;
        fehlerText.Visibility = diktatFehler.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
    }

    private UIElement RechterKnopf()
    {
        if (gespraech != null && steuerung.Abbrechbar(gespraech))
            return new RundKnopf("stop.fill", () => steuerung.Abbrechen(gespraech), hilfe: "Abbrechen", aktiv: true, farbe: Farbe.Haupt);
        if (HatText || steuerung.Anhang != null || steuerung.Video != null)
            return new RundKnopf("arrow.up", Senden, hilfe: "Senden", aktiv: true, farbe: Farbe.Haupt);
        // Live-Knopf wie am Handy: die orange Kugel startet die Gesprächsschleife wie „Hey Jarvis“; läuft sie, beendet ein Klick sie.
        var an = SprachSchleife.Shared.Zustand != SprachZustand.Aus;
        return new Border
        {
            Width = 34, Height = 34, CornerRadius = new CornerRadius(17), Background = Farbe.LiveOrange,
            Child = Sym.Bild(an ? "stop.fill" : "waveform", 14, Farbe.Schwarz),
        }.Klick(steuerung.Live).Hilfe(an ? "Live-Modus beenden" : "Live-Modus starten (Strg+L): zuhören, antworten, vorlesen, wieder zuhören");
    }

    private void Senden()
    {
        // Läuft das Mikrofon noch, gehört das Gesagte zur Nachricht: erst fertig mitschreiben, dann senden.
        if (diktiert)
        {
            nachDiktatSenden = true;
            Diktat.Shared.Stoppen();
            return;
        }
        var t = steuerung.EingabeText.Trim();
        if (t.EndsWith(';')) t = t[..^1].Trim(' ', '\t');
        if (t.Length == 0 && steuerung.Anhang == null && steuerung.Video == null) return;
        diktatFehler = "";
        FehlerZeigen();
        if (ProgrammierVorspann.HatNachtrag(t) && gespraech?.AuftragId is { } id)
        {
            if (steuerung.Anhang != null || steuerung.Video != null) { diktatFehler = "Ein Nachtrag geht nur als Text. Bitte den Anhang entfernen."; FehlerZeigen(); return; }
            var rest = ProgrammierVorspann.OhneNachtrag(t).Trim();
            if (rest.Length == 0) { diktatFehler = "Bitte den Nachtrag hinter dem Doppelpunkt ergänzen."; FehlerZeigen(); return; }
            steuerung.NachtragSenden(gespraech, id, rest);
            return;
        }
        var neuerAuftrag = ProgrammierVorspann.HatAuftrag(t);
        if (neuerAuftrag && !ProgrammierVorspann.OhneAuftrag(t).Any(char.IsLetterOrDigit))
        {
            diktatFehler = "Bitte die Aufgabe hinter dem Doppelpunkt ergänzen.";
            FehlerZeigen();
            return;
        }
        var bild = steuerung.Anhang;
        var video = steuerung.Video;
        steuerung.EingabeText = "";
        steuerung.Anhang = null;
        steuerung.Video = null;
        steuerung.BlaseKompakt = true;
        // Wie am Handy: Ein neuer Auftrag aus einem Programmiergespräch bekommt ein eigenes Gespräch, sonst vermischt er sich mit der laufenden Sitzung.
        steuerung.Gespraech = neuerAuftrag && gespraech?.IstProgrammierung == true ? null : gespraech;
        steuerung.Sende(t, bild: bild, video: video);
    }

    private void CadOeffnen()
    {
        var bild = steuerung.Anhang;
        if (bild != null) steuerung.Anhang = null;
        CadAnsicht.Oeffnen(bild != null ? new[] { bild } : null);
    }

    private void VideoWaehlen()
    {
        var d = new Microsoft.Win32.OpenFileDialog { Filter = "Videos|" + string.Join(";", VideoQuelle.Endungen.Select(e => "*" + e)) + "|Alle Dateien|*.*" };
        if (d.ShowDialog() != true) return;
        var pfad = d.FileName;
        if (!VideoQuelle.IstVideo(pfad)) { steuerung.AnhangFehler = "Das ist keine Videodatei."; return; }
        Starte(() => steuerung.VideoAnhaengen(pfad));
    }

    private async void BildWaehlen()
    {
        var d = new Microsoft.Win32.OpenFileDialog { Filter = "Bilder|*.png;*.jpg;*.jpeg;*.gif;*.bmp;*.webp;*.heic;*.tif;*.tiff|Alle Dateien|*.*" };
        if (d.ShowDialog() != true) return;
        var pfad = d.FileName;
        var jpg = await Task.Run(() => { try { return BildHelfer.JpgDaten(File.ReadAllBytes(pfad)); } catch { return null; } });
        if (jpg != null) steuerung.Anhang = jpg;
    }

    /// <summary>Hauptbildschirm als JPEG (höchstens 1440 px, Qualität 60), wie `screencapture -x -m` + `sips` am Mac.</summary>
    /// <summary>Für den Drucker-Skill: dasselbe Bildschirmfoto wie im Plus-Menü.</summary>
    internal static byte[]? BildschirmfotoDaten() => Bildschirmfoto();

    private static byte[]? Bildschirmfoto()
    {
        try
        {
            var s = System.Windows.Forms.Screen.PrimaryScreen!.Bounds;
            using var b = new System.Drawing.Bitmap(s.Width, s.Height, System.Drawing.Imaging.PixelFormat.Format32bppArgb);
            using (var g = System.Drawing.Graphics.FromImage(b)) g.CopyFromScreen(s.Left, s.Top, 0, 0, b.Size);
            var griff = b.GetHbitmap();
            try
            {
                var q = System.Windows.Interop.Imaging.CreateBitmapSourceFromHBitmap(griff, IntPtr.Zero, Int32Rect.Empty, BitmapSizeOptions.FromEmptyOptions());
                q.Freeze();
                return BildHelfer.JpgDaten(q, 1440, 60);
            }
            finally { DeleteObject(griff); }
        }
        catch (Exception ex)
        {
            Log("fehler", "Bildschirmfoto für den Anhang gescheitert", wo: "Eingabeblase", fehler: ex.Message);
            return null;
        }
    }

    [System.Runtime.InteropServices.DllImport("gdi32.dll")] private static extern bool DeleteObject(IntPtr h);
}
