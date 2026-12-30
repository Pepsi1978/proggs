using System.ComponentModel;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Threading;
using static JarvisWindows.Ui;

namespace JarvisWindows;

/// <summary>Einstellungen → Aktivität → Am PC, ganz oben: offene Fehler (roter Rahmen), darunter gelb „In Bearbeitung“ und die zuletzt erledigten, je mit den Knöpfen
/// aus der Aktivität am Handy (ab 1.8.1193). Dazu der Schalter für die Fehlerbenachrichtigungen. Ohne Fehler bleibt nur der Schalter.</summary>
public sealed class FehlerBereich : Decorator
{
    private readonly FehlerUebergabe fehler = FehlerUebergabe.Shared;
    /// <summary>Aufgeklappte Fehler; bleibt beim Wechsel des Bereichs erhalten.</summary>
    private static readonly HashSet<string> offen = new();
    private static bool erledigteZeigen;
    private readonly DispatcherTimer takt = new() { Interval = TimeSpan.FromSeconds(60) };

    public FehlerBereich()
    {
        Margin = new Thickness(0, 0, 0, 18);
        // Der Stand laufender Aufträge kommt vom Handy: nur solange die Ansicht offen ist.
        takt.Tick += (_, _) => Starte(() => fehler.Abgleichen());
        Loaded += (_, _) => { fehler.PropertyChanged += Geaendert; takt.Start(); Zeichne(); Starte(() => fehler.Abgleichen()); };
        Unloaded += (_, _) => { fehler.PropertyChanged -= Geaendert; takt.Stop(); };
        Zeichne();
    }

    private void Geaendert(object? s, PropertyChangedEventArgs e) => Zeichne();

    private void Zeichne()
    {
        var schalter = H(10, new Schalter(() => FehlerMelder.An, v => FehlerMelder.An = v),
            Tx("Fehlerbenachrichtigungen: Mitteilung bei jedem neuen Fehler. Aus = Fehler stehen nur noch hier.", 12, null, Farbe.Text2).Fuell());
        var liste = V(8);
        void Dazu(FrameworkElement e) => liste.Children.Add(e.Rand(0, 0, 0, 8));
        var gruppen = fehler.Alle.ToLookup(e => e.Platz);
        var rot = gruppen[FehlerPlatz.Offen].ToList();
        if (rot.Count > 0)
        {
            Dazu(Tx(rot.Count == 1 ? "1 offener Fehler" : $"{rot.Count} offene Fehler", 15, FontWeights.Bold, Farbe.Rot));
            if (rot.Any(e => e.Sammelbar))
                Dazu(new KapselKnopf("paperplane.fill", "Alle Fehler direkt an den Programmierer schicken", () => Starte(async () => await fehler.AlleSenden()), hervorgehoben: true));
            foreach (var e in rot) Dazu(Karte(e, Farbe.Rot));
        }
        var gelb = gruppen[FehlerPlatz.InBearbeitung].ToList();
        if (gelb.Count > 0)
        {
            Dazu(Tx("In Bearbeitung", 15, FontWeights.Bold, Farbe.Gold));
            foreach (var e in gelb) Dazu(Karte(e, Farbe.Gold));
        }
        var fertig = gruppen[FehlerPlatz.Erledigt].Take(20).ToList();
        if (fertig.Count > 0)
        {
            var kopf = Tx((erledigteZeigen ? "▾ " : "▸ ") + $"Übergeben oder erledigt ({fertig.Count})", 13, FontWeights.SemiBold, Farbe.Text2).Klick(() => { erledigteZeigen = !erledigteZeigen; Zeichne(); });
            kopf.Background = Farbe.Klar;
            Dazu(kopf);
            if (erledigteZeigen) foreach (var e in fertig) Dazu(Karte(e, Farbe.Glas(0.14)));
        }
        Child = liste.Children.Count == 0 ? schalter : V(12, schalter, new Scroller(liste, indikator: true) { MaxHeight = 380 });
    }

    private Border Karte(FehlerEintrag e, Brush rand)
    {
        var auf = offen.Contains(e.Id);
        var kopf = H(10, Tx(e.Zeit.ToString("dd.MM. HH:mm"), 11, null, Farbe.Text3, mono: true), Tx(e.Funktion + (e.Anzahl > 1 ? $" ({e.Anzahl}-mal)" : ""), 13, FontWeights.SemiBold, zeilen: 1).Fuell(), Tx(auf ? "▾" : "▸", 13, null, Farbe.Text3))
            .Klick(() => { if (!offen.Remove(e.Id)) offen.Add(e.Id); Zeichne(); });
        kopf.Background = Farbe.Klar;
        var s = V(6, kopf);
        if (!auf) s.Children.Add(Tx(e.Meldung.Replace('\n', ' '), 12, null, Farbe.Text2, zeilen: 1));
        else s.Children.Add(new WaehlbarerText { Text = e.Meldung, FontSize = 12, FontFamily = Schrift, Foreground = Farbe.Text2, TextWrapping = TextWrapping.Wrap });
        if (auf || e.Phase != FehlerPhase.Offen)
            s.Children.Add(Tx(e.StandText, 12, FontWeights.SemiBold, e.Phase switch
            {
                FehlerPhase.Bearbeitet => Farbe.Gruen,
                FehlerPhase.Gescheitert => Farbe.Rot,
                FehlerPhase.Uebergeben => e.Reparatur switch { FehlerReparatur.Behoben => Farbe.Gruen, FehlerReparatur.Offen => Farbe.Gold, _ => Farbe.Warnung },
                _ => Farbe.Text3,
            }).Rand(0, 4, 0, 0));
        if (auf && e.Sendbar)
        {
            var knoepfe = new WrapPanel { Margin = new Thickness(0, 8, 0, 0) };
            void Knopf(KapselKnopf k) { k.Margin = new Thickness(0, 0, 8, 6); knoepfe.Children.Add(k); }
            Knopf(new KapselKnopf("paperplane.fill", "Fehler an Programmierer senden", () => Starte(async () => await fehler.Senden(e.Id)), hervorgehoben: true));
            Knopf(new KapselKnopf("square.and.pencil", "Erst im Gespräch ansehen", () => AppSteuerung.Shared.FehlerAuftragOeffnen(e.Auftrag)));
            Knopf(new KapselKnopf("checkmark", "Als bearbeitet markieren", () => fehler.Markieren(e.Id)));
            s.Children.Add(knoepfe);
        }
        return Box(s, Farbe.Glas(0.04), 14, 14, 10, rand);
    }
}
