using System.ComponentModel;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using static JarvisWindows.Ui;

namespace JarvisWindows;

/// <summary>Reiter „UI“ der Einstellungen (wie am Handy ab 1.8.1041): Auswahl des Antwortdesigns (klassisch oder dynamisch nach Google A2UI)
/// mit Beschreibung und einer echt gerenderten Vorschau (Gesundheits-Dashboard aus Beispieldaten, über denselben Weg wie im Chat).
/// Die Auswahl liest und schreibt direkt `Einstellungen.AntwortDesign`; per Sprache gesetzt, zeigt der Reiter sofort den neuen Stand.</summary>
public sealed class UiReiter : UserControl
{
    private readonly Einstellungen einst = Einstellungen.Shared;
    /// <summary>Die Vorschau folgt der Einstellung, lässt sich aber zum Vergleich umschalten, ohne die Einstellung zu ändern.</summary>
    private string? ansicht;
    private static A2uiLayout.Knoten? vorschau;
    private static bool vorschauGeprueft;

    public UiReiter()
    {
        Neu();
        Loaded += (_, _) => { einst.PropertyChanged -= Geaendert; einst.PropertyChanged += Geaendert; Neu(); };
        Unloaded += (_, _) => einst.PropertyChanged -= Geaendert;
    }

    // Per Sprache oder Auswahl geändert: Die Vorschau folgt wieder der Einstellung.
    private void Geaendert(object? s, PropertyChangedEventArgs e)
    {
        if (e.PropertyName != nameof(Einstellungen.AntwortDesign)) return;
        ansicht = null;
        Neu();
    }

    private static A2uiLayout.Knoten? Vorschau()
    {
        if (!vorschauGeprueft) { vorschau = A2uiLayout.Pruefen(A2uiLayout.BeispielGesundheit).Wurzel; vorschauGeprueft = true; }
        return vorschau;
    }

    private void Neu()
    {
        var dynamisch = einst.DynamischesDesign;
        var zeige = ansicht ?? (dynamisch ? "dynamisch" : "klassisch");
        UIElement beispiel;
        try { beispiel = zeige == "dynamisch" && Vorschau() is { } w ? new DynamischeAntwort(w, A2uiLayout.BeispielText) : new MarkdownText(A2uiLayout.BeispielText, 15); }
        catch (Exception ex)
        {
            Log("fehler", "A2UI: Vorschau nicht gezeichnet", wo: "Einstellungen", fehler: ex.Message);
            beispiel = new MarkdownText(A2uiLayout.BeispielText, 15);
        }
        Content = V(18,
            new GlasKarte(V(8,
                new KartenTitel("square.grid.2x2.fill", "Antwortdesign"),
                Tx("So zeigt Jarvis seine Antworten im Chat. Die Sprachausgabe ist in beiden Designs gleich.", 14, null, Farbe.Text2),
                V(10,
                    DesignWahl("Klassisch (Jarvis)", "Antworten als gut gegliederter Text mit Stichpunkten, Fettdruck und Symbolen, wie bisher.", !dynamisch, () =>
                    {
                        einst.AntwortDesign = "klassisch"; ansicht = null; Neu();
                    }),
                    DesignWahl("Dynamisch (Google A2UI)",
                        "Nach jeder längeren Antwort, getippt oder gesprochen, baut Jarvis eine eigene Oberfläche: farbige Karten, große Kennzahlen, " +
                        "Fortschrittsringe, Kreis- und Verlaufsdiagramme, Tabellen, Bilder und Vergleiche. Der volle Text bleibt aufklappbar; " +
                        "kurze Antworten und Fehler bleiben klassisch.", dynamisch, () =>
                        {
                            einst.AntwortDesign = "dynamisch"; ansicht = null; Neu();
                        })).Rand(0, 4, 0, 0),
                Tx("Per Sprache: „Stell das Antwortdesign auf dynamisch“ oder „… auf klassisch“.", 13, null, Farbe.Text3).Rand(0, 2, 0, 0))),
            new GlasKarte(V(8,
                new KartenTitel("eye.fill", "Vorschau"),
                H(8,
                    VorschauKnopf("Klassisch", zeige == "klassisch", () => { ansicht = "klassisch"; Neu(); }),
                    VorschauKnopf("Dynamisch", zeige == "dynamisch", () => { ansicht = "dynamisch"; Neu(); })),
                Tx("Beispiel: „Wie steht es um meine Gesundheit?“ mit Beispieldaten.", 13, null, Farbe.Text3).Rand(0, 0, 0, 6),
                beispiel)));
    }

    /// <summary>Eine Auswahlkarte: Titel, Beschreibung und Haken; die gewählte ist farbig umrandet.</summary>
    private static UIElement DesignWahl(string titel, string text, bool gewaehlt, Action waehlen)
    {
        var inhalt = HOben(12,
            Sym.Bild(gewaehlt ? "checkmark.circle.fill" : "circle", 20, gewaehlt ? Farbe.Haupt : Farbe.Text2),
            V(4, Tx(titel, 16.5, FontWeights.SemiBold, Farbe.Text), Tx(text, 14, null, Farbe.Text2)).Fuell());
        var b = new Border
        {
            Child = inhalt, Padding = new Thickness(14), CornerRadius = new CornerRadius(16),
            Background = gewaehlt ? Farbe.Mit(Farbe.Haupt, 0.12) : Farbe.Glas(0.04),
            BorderBrush = gewaehlt ? Farbe.Haupt : Farbe.Glas(0.14), BorderThickness = new Thickness(gewaehlt ? 2 : 1),
        };
        System.Windows.Automation.AutomationProperties.SetName(b, titel + (gewaehlt ? ", ausgewählt" : ""));
        return b.Klick(waehlen);
    }

    /// <summary>Umschalter der Vorschau (ändert nur die Ansicht, nicht die Einstellung).</summary>
    private static UIElement VorschauKnopf(string titel, bool aktiv, Action aktion)
        => Kapsel(Tx(titel, 13, FontWeights.SemiBold, aktiv ? Farbe.Haupt : Farbe.Text2), aktiv ? Farbe.Mit(Farbe.Haupt, 0.15) : Farbe.Glas(0.05), 14, 6,
            aktiv ? Farbe.Mit(Farbe.Haupt, 0.6) : Farbe.Glas(0.12)).Klick(aktion);
}
