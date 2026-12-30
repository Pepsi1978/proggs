using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using static JarvisWindows.Ui;

namespace JarvisWindows;

/// <summary>Ein Eintrag ganz, wie EntryDetailScreen der Cortex-App und EintragAnsicht am Handy (ui/LangzeitEintraege.kt): Kategorien dazu und weg wirken sofort,
/// Titel und Text nach „Bearbeiten“ und „Speichern“, Löschen nach Rückfrage, darunter der Zeitstrahl. Zu sehen ist sofort die Kopie, geändert wird nur auf dem frischen Stand des Servers.</summary>
public sealed class LangzeitEintragAnsicht : UserControl
{
    private readonly LangzeitSpeicher speicher = LangzeitSpeicher.Shared;
    private readonly LangzeitStand stand = LangzeitStand.Shared;
    private readonly Func<string, Brush> farbe;
    private readonly Action<string> umbenannt;
    private readonly StackPanel seite = new();
    private readonly Decorator meldungPlatz = new();
    private string id;                                         // ein neuer Titel gibt dem Eintrag eine neue Kennung
    private Cortex.Eintrag? eintrag;
    private Cortex.Zeitstrahl? zeitstrahl;
    private string fehler = "", strahlFehler = "", meldung = "";
    private bool arbeitet, meldungGut, weg;

    public LangzeitEintragAnsicht(string id, double maxBreite, Func<string, Brush> farbe, Action<string> umbenannt)
    {
        this.id = id; this.farbe = farbe; this.umbenannt = umbenannt;
        seite.MaxWidth = maxBreite;
        seite.Margin = new Thickness(24, 0, 24, 36);
        Content = new ScrollViewer { Content = seite, Focusable = false, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, PanningMode = PanningMode.VerticalOnly };
        Loaded += (_, _) => Starte(Laden);
        Unloaded += (_, _) => weg = true;
        Bauen();
    }

    private LangzeitStand.Entwurf? Entwurf => stand.Entwuerfe.GetValueOrDefault(id);

    /// <summary>Neuer Stand vom Server. Ist der Text derselbe wie die Vorlage des Entwurfs (nur Kategorien geändert), bleibt der Entwurf ohne Nachfrage speicherbar.</summary>
    private void Uebernimm(Cortex.Eintrag n)
    {
        eintrag = n;
        if (Entwurf is { } w && w.Vorlage == n.Text) stand.Entwuerfe[id] = w with { Grundlage = n.Geaendert };
    }

    private async Task Laden()
    {
        weg = false;
        fehler = "";
        try { Uebernimm(await Cortex.LiesEintrag(id)); } catch (Exception ex) { fehler = ex.Message; }
        if (weg) return;
        Bauen();
        await StrahlLaden();
    }

    private async Task StrahlLaden()
    {
        strahlFehler = "";
        try { zeitstrahl = await Cortex.LiesZeitstrahl(id); } catch (Exception ex) { strahlFehler = ex.Message; }
        // Tippt Frank gerade, wartet der Aufbau: Nur der Zeitstrahl darunter wird erneuert.
        if (!weg) strahlPlatz.Child = Strahl();
    }

    private void Melde(string text, bool gut) { if (weg) { stand.Meldung = text; return; } meldung = text; meldungGut = gut; meldungPlatz.Child = Meldung(); }
    private UIElement? Meldung() => meldung.Length == 0 ? null
        : Box(H(10, Tx(meldung, 13, null, meldungGut ? Farbe.Gruen : Farbe.Warnung).Fuell(), new RundKnopf("xmark", () => { meldung = ""; meldungPlatz.Child = null; }, groesse: 22)), Farbe.Glas(0.06), 12, 14, 9).Rand(0, 0, 0, 12);

    /// <summary>Führt eine Änderung aus: eine nach der anderen, übernommen erst nach der Antwort des Servers. Läuft weiter, wenn Frank die Ansicht verlässt.</summary>
    private void Los(Func<Task> tun) => Starte(async () =>
    {
        if (arbeitet) return;
        arbeitet = true;
        Bauen();
        var neu = false;
        try { await tun(); }
        catch (Cortex.AusgangOffen) { Melde("Der Server hat nicht rechtzeitig geantwortet. Ich lade den Stand neu.", false); neu = true; }
        catch (Exception ex) { Melde("Nicht übernommen: " + ex.Message, false); neu = ex is Cortex.Abgelehnt; }
        finally { arbeitet = false; }
        Starte(async () => { await speicher.Auffrischen(); await speicher.PflegeLaden(); });
        if (weg) return;
        if (neu) await Laden(); else { Bauen(); await StrahlLaden(); }
    });

    private void Ordne(string[] hinzu, string[] wegnehmen) => Los(async () =>
    {
        var (n, hinweise) = await Cortex.OrdneEin(id, hinzu, wegnehmen);
        Uebernimm(n);
        if (hinweise.Count > 0) Melde(string.Join(" ", hinweise), false);
        Log("gedaechtnis", "Kategorien eines Eintrags geändert", wo: "Langzeitgedächtnis");
    });

    public void Zurueck()
    {
        var w = Entwurf;
        if (w == null) { stand.Eintrag = null; return; }
        if (arbeitet) return;                                  // wird gerade gespeichert
        if (w.Text == w.Vorlage && (eintrag == null || w.Titel == eintrag.Titel)) { stand.Entwuerfe.Remove(id); Bauen(); return; }
        Dialog.Zeige("Änderungen verwerfen?", "Was du an diesem Eintrag geschrieben hast, ist noch nicht gespeichert.",
            new DialogKnopf("Weiter bearbeiten", null, Abbruch: true), new DialogKnopf("Verwerfen", () => { stand.Entwuerfe.Remove(id); Bauen(); }, Destruktiv: true));
    }

    private void Loeschen()
    {
        if (arbeitet) return;
        var titel = GedaechtnisEintrag.AnzeigeTitel(eintrag?.Titel ?? speicher.Finde(id)?.Titel ?? "");
        Dialog.Zeige("Diesen Eintrag wirklich löschen?", $"„{titel}“ verschwindet aus dem Langzeitgedächtnis{(eintrag?.Fest.Count > 0 ? " und aus Entropie Reductor" : "")}. Zurückholen kannst du ihn unter „Zuletzt geändert“.",
            new DialogKnopf("Abbrechen", null, Abbruch: true),
            new DialogKnopf("Löschen", () => Los(async () =>
            {
                var (geloescht, nicht, offen, hinweise) = await Cortex.Loesche(new[] { id });
                if (geloescht.Count == 0) { Melde(string.Join(" ", nicht.Concat(offen)) is { Length: > 0 } t ? t : "Der Eintrag ist nicht gelöscht.", false); return; }
                Log("gedaechtnis", "Eintrag im Langzeitgedächtnis gelöscht", wo: "Langzeitgedächtnis");
                stand.Entwuerfe.Remove(id);
                await speicher.Auffrischen();                  // erst mit dem neuen Bestand zurück zur Liste
                stand.Meldung = string.Join(" ", new[] { $"„{titel}“ ist gelöscht." }.Concat(hinweise).Concat(nicht).Concat(offen));
                // Hat Frank inzwischen einen anderen Eintrag geöffnet, bleibt der stehen.
                if (stand.Eintrag == id) stand.Eintrag = null;
                weg = true;
            }), Destruktiv: true));
    }

    private void Speichern()
    {
        if (Entwurf is not { } w || eintrag is not { } x || w.Text.Trim().Length == 0) return;
        var fest = x.AusApp || x.Fest.Count > 0;
        if (!fest && w.Titel.Trim().Length == 0) return;
        var fremd = w.Grundlage != x.Geaendert;
        Los(async () =>
        {
            var (n, hinweise) = await Cortex.Bearbeite(id, fremd ? x.Geaendert : w.Grundlage, fest ? x.Titel : w.Titel, w.Text);
            stand.Entwuerfe.Remove(id);
            if (n.Id != id)
            {
                var offen = stand.Eintrag == id;              // sonst hat Frank inzwischen etwas anderes geöffnet
                id = n.Id;
                if (offen) { umbenannt(id); stand.Eintrag = id; }
            }
            eintrag = n;
            Melde(hinweise.Count > 0 ? string.Join(" ", hinweise) : "Gespeichert. Der alte Stand bleibt im Zeitstrahl.", hinweise.Count == 0);
            Log("gedaechtnis", $"Eintrag im Langzeitgedächtnis bearbeitet ({n.Text.Length} Zeichen)", wo: "Langzeitgedächtnis");
        });
    }

    // MARK: Aufbau

    private readonly Decorator strahlPlatz = new();

    private void Bauen()
    {
        seite.Children.Clear();
        void An(UIElement? u) { if (u != null) seite.Children.Add(u); }
        var kopie = speicher.Finde(id);
        var x = eintrag;
        An(H(10, new KapselKnopf("chevron.left", "Einträge", Zurueck), Spacer(), arbeitet || (x == null && fehler.Length == 0) ? new Spinner() : null).Rand(0, 0, 0, 16));
        if (meldungPlatz.Parent is Panel alt) alt.Children.Remove(meldungPlatz);
        meldungPlatz.Child = Meldung();
        An(meldungPlatz);
        if (x == null && kopie == null)
        {
            if (fehler.Length > 0) { An(Tx("Der Eintrag lässt sich gerade nicht öffnen: " + fehler, 14, null, Farbe.Text2)); An(new KapselKnopf("arrow.clockwise", "Erneut versuchen", () => Starte(Laden)).Rand(0, 12, 0, 0)); }
            return;
        }
        if (fehler.Length > 0)
            An(Box(H(12, Tx($"Cortex ist gerade nicht erreichbar ({fehler}). Zu sehen ist die Kopie von diesem Rechner, ändern geht erst wieder mit Verbindung.", 13, null, Farbe.Warnung).Fuell(),
                new KapselKnopf("arrow.clockwise", "Erneut", () => Starte(Laden))), Farbe.Glas(0.05), 14, 14, 10).Rand(0, 0, 0, 12));

        var titel = x?.Titel ?? kopie!.Titel;
        var kategorien = x?.Kategorien ?? kopie!.Kategorien;
        var text = x?.Text ?? kopie!.Text;
        var w = Entwurf;
        var titelFest = x != null && (x.AusApp || x.Fest.Count > 0);

        An(KategorienZeile(kategorien, x));
        if (w != null && !titelFest)
        {
            var feld = new TextFeld("Titel", 20, text: w.Titel, schreiben: t => { if (Entwurf is { } e) stand.Entwuerfe[id] = e with { Titel = t }; });
            feld.Box.FontWeight = FontWeights.SemiBold;
            feld.Box.IsReadOnly = arbeitet;
            An(Box(feld, Farbe.Tiefe(0.25), 14, 14, 12, Farbe.Mit(Farbe.Haupt, 0.6)).Rand(0, 14, 0, 0));
        }
        else An(new WaehlbarerText { Text = GedaechtnisEintrag.AnzeigeTitel(titel) is { Length: > 0 } t ? t : "Ohne Titel", FontSize = 23, FontWeight = FontWeights.SemiBold, FontFamily = Ui.Schrift, Foreground = Farbe.Text, TextWrapping = TextWrapping.Wrap }.Rand(0, 14, 0, 0));
        var angelegt = x?.Angelegt ?? kopie?.Angelegt;
        var geaendert = x?.InhaltAm ?? kopie?.Geaendert;
        An(Tx($"Angelegt {Langzeit.ZeitText(angelegt)}" + (geaendert > angelegt?.AddSeconds(2) ? $" · Inhalt vom {Langzeit.ZeitText(geaendert)}" : ""), 12, null, Farbe.Text3).Rand(0, 6, 0, 0));
        if (titelFest)
            An(Tx($"Diesen Eintrag gleicht Entropie Reductor ab. Titel und {(x!.Fest.Count > 0 ? string.Join(", ", x.Fest.Select(k => $"„{k}“")) : "Herkunft")} bleiben deshalb. Änderst du ihn später dort, ersetzt das den Text hier.", 12.5, null, Farbe.Text3).Rand(0, 8, 0, 0));

        // Beim Bearbeiten kam eine andere Fassung dazu: Frank sieht sie und entscheidet, sein Entwurf bleibt.
        var fremd = w != null && x != null && w.Grundlage != x.Geaendert;
        if (fremd)
            An(Box(V(6, Tx("Der Eintrag wurde inzwischen woanders geändert. Jetzt gespeichert ist:", 13.5, FontWeights.SemiBold), Lesetext(x!.Text, 13, Farbe.Text2)), Farbe.Mit(Farbe.Rot, 0.10), 14, 16, 13, Farbe.Mit(Farbe.Rot, 0.35)).Rand(0, 14, 0, 0));

        var knoepfe = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 16, 0, 14), IsEnabled = !arbeitet && x != null };
        if (knoepfe.IsEnabled == false) knoepfe.Opacity = 0.5;
        void Knopf(string symbol, string name, Action a, bool haupt = false) => knoepfe.Children.Add(new KapselKnopf(symbol, name, a, hervorgehoben: haupt).Rand(0, 0, 10, 0));
        if (w == null)
        {
            Knopf("square.and.pencil", "Bearbeiten", () => { if (eintrag is not { } e) return; stand.Entwuerfe[id] = new LangzeitStand.Entwurf(e.Titel, e.Text, e.Geaendert, e.Text); Bauen(); });
            Knopf("trash", "Löschen", Loeschen);
        }
        else
        {
            Knopf("checkmark", arbeitet ? "Wird gespeichert …" : fremd ? "Meine Fassung speichern" : "Speichern", Speichern, haupt: true);
            Knopf("xmark", "Abbrechen", Zurueck);
        }
        An(knoepfe);

        if (w != null)
        {
            // Ohne Höhengrenze: Die ganze Seite scrollt, nicht ein kleines Fenster darin.
            var feld = new TextFeld("Text", 14.5, mehrzeilig: true, text: w.Text, schreiben: t => { if (Entwurf is { } e) stand.Entwuerfe[id] = e with { Text = t }; });
            feld.Box.MinHeight = 220;
            feld.Box.IsReadOnly = arbeitet;
            feld.Box.IsUndoEnabled = true;
            An(Box(feld, Farbe.Tiefe(0.25), 14, 16, 14, Farbe.Mit(Farbe.Haupt, 0.6)));
        }
        else An(Box(Lesetext(text, 14.5, Farbe.Text), Farbe.Glas(0.04), 14, 16, 14, Farbe.Glas(0.09)));

        if (strahlPlatz.Parent is Panel vorher) vorher.Children.Remove(strahlPlatz);
        strahlPlatz.Child = Strahl();
        An(strahlPlatz);
    }

    private static UIElement Lesetext(string text, double groesse, Brush farbe) => new WaehlbarerText
    {
        Text = text, FontSize = groesse, FontFamily = Ui.Schrift, Foreground = farbe, TextWrapping = TextWrapping.Wrap, LineStackingStrategy = LineStackingStrategy.BlockLineHeight, LineHeight = groesse * 1.55,
    };

    private UIElement KategorienZeile(IReadOnlyList<string> kategorien, Cortex.Eintrag? x)
    {
        var reihe = new WrapPanel();
        foreach (var k in kategorien)
        {
            var f = farbe(k);
            var darfWeg = x != null && kategorien.Count > 1 && !x.Fest.Contains(k) && !arbeitet;
            reihe.Children.Add(Box(H(7, Bau.Kreis(f, 8), Tx(k, 13, FontWeights.SemiBold, f, zeilen: 1),
                darfWeg ? new Border { Padding = new Thickness(3), Cursor = Cursors.Hand, Child = Sym.Bild("xmark", 10, Farbe.Text2) }.Klick(() => Ordne(Array.Empty<string>(), new[] { k })).Hilfe($"Kategorie „{k}“ wegnehmen") : null),
                Farbe.Mit(f, 0.14), 9, 11, 6).Rand(0, 0, 8, 8));
        }
        if (x != null)
        {
            var plus = Box(H(6, Sym.Bild("plus", 11, Farbe.Haupt), Tx("Kategorie", 13, FontWeights.SemiBold, Farbe.Haupt)), null, 9, 11, 6, Farbe.Mit(Farbe.Haupt, 0.45)).Rand(0, 0, 0, 8);
            plus.SchwebeFlaeche(Farbe.Klar, Farbe.Mit(Farbe.Haupt, 0.12));
            reihe.Children.Add(plus.Klick(() => { if (!arbeitet) KategorieWaehlen(x.Kategorien); }));
        }
        return reihe;
    }

    /// <summary>Vorhandene Kategorie wählen oder eine neue anlegen. Beim Tippen zeigt die Liste Ähnliches, damit keine zweite Schreibweise entsteht.</summary>
    private void KategorieWaehlen(IReadOnlyList<string> schon)
    {
        Action zu = () => { };
        List<Cortex.Wahl>? alle = null;
        var fehlt = false;
        var zeilen = new StackPanel();
        TextFeld feld = null!;
        void Nimm(string name, bool abgleich)
        {
            zu();
            if (!abgleich) { Ordne(new[] { name }, Array.Empty<string>()); return; }
            Dialog.Zeige("Auch in Entropie Reductor?", $"„{name}“ gleicht Entropie Reductor ab: Der Eintrag erscheint dann auch dort, und Titel und diese Kategorie bleiben hier fest. Rückgängig geht das nur unter „Zuletzt geändert“.",
                new DialogKnopf("Abbrechen", null, Abbruch: true), new DialogKnopf("Hinzufügen", () => Ordne(new[] { name }, Array.Empty<string>())));
        }
        void Fuelle()
        {
            zeilen.Children.Clear();
            var neu = feld.Text.Trim();
            if (alle == null) zeilen.Children.Add(Tx(fehlt ? "Die Kategorien sind gerade nicht erreichbar." : "Wird geladen …", 13, null, Farbe.Text2).Rand(4, 8));
            else if (neu.Length > 0 && !alle.Any(k => k.Name.Equals(neu, StringComparison.CurrentCultureIgnoreCase)))
                zeilen.Children.Add(Zeile(H(8, Sym.Bild("plus", 12, Farbe.Haupt), Tx($"„{neu}“ neu anlegen", 14, FontWeights.SemiBold)), () => Nimm(neu, false)));
            foreach (var k in (alle ?? new()).Where(k => k.Waehlbar && !schon.Any(s => s.Equals(k.Name, StringComparison.CurrentCultureIgnoreCase)) && k.Name.Contains(neu, StringComparison.CurrentCultureIgnoreCase)))
                zeilen.Children.Add(Zeile(H(8, Bau.Kreis(farbe(k.Name), 8), Tx(k.Name, 14, null, null, zeilen: 1).Fuell(), Tx(k.Anzahl.ToString(), 12, null, Farbe.Text3)), () => Nimm(k.Name, k.Abgleich)));
        }
        static Border Zeile(UIElement inhalt, Action aktion)
        {
            var b = new Border { Child = inhalt, Padding = new Thickness(10, 9, 10, 9), CornerRadius = new CornerRadius(8), Cursor = Cursors.Hand };
            b.SchwebeFlaeche(Farbe.Klar, Farbe.Glas(0.08));
            return b.Klick(aktion);
        }
        feld = new TextFeld("Suchen oder neu anlegen", 14, schreiben: t => { if (feld != null) { if (t.Length > 120) feld.Text = t[..120]; else Fuelle(); } });
        var inhalt = V(12, Tx("Kategorie hinzufügen", 16, FontWeights.SemiBold), Box(feld, Farbe.Glas(0.06), 10, 12, 9, Farbe.Glas(0.10)),
            new ScrollViewer { Content = zeilen, Height = 340, Focusable = false, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled },
            new KapselKnopf("xmark", "Schließen", () => zu()).Rechts());
        inhalt.Width = 420;
        inhalt.Margin = new Thickness(22);
        zu = Dialog.Blatt(inhalt);
        Fuelle();
        Spaeter(() => feld.Box.Focus());
        Starte(async () => { try { alle = await Cortex.Kategorien(); } catch { fehlt = true; } Fuelle(); });
    }

    // MARK: Zeitstrahl

    private UIElement? Strahl()
    {
        var titel = Tx("Zeitstrahl", 16, FontWeights.SemiBold).Rand(0, 26, 0, 10);
        if (zeitstrahl is not { } z)
            return strahlFehler.Length > 0 ? V(0, titel, Tx("Gerade nicht abrufbar: " + strahlFehler, 13, null, Farbe.Text2)) : eintrag == null ? null : V(0, titel, new Spinner());
        var spalte = new StackPanel();
        for (var i = 0; i < z.Ereignisse.Count; i++) spalte.Children.Add(Ereignis(z.Ereignisse[i], i == z.Ereignisse.Count - 1));
        foreach (var f in z.Fruehere)
            spalte.Children.Add(Tx($"Früher gab es unter diesem Titel einen anderen Eintrag: angelegt {Langzeit.ZeitText(f.Angelegt)}, gelöscht {Langzeit.ZeitText(f.Geloescht)}.", 12.5, null, Farbe.Text3).Rand(0, 6, 0, 0));
        return V(0, titel, spalte);
    }

    private static UIElement Ereignis(Cortex.Ereignis e, bool letztes)
    {
        var f = e.Art switch { "angelegt" or "wiederhergestellt" => Farbe.Gruen, "geloescht" => Farbe.Rot, "kategorien" or "umbenannt" or "gueltigkeit" => Farbe.Text3, _ => Farbe.Haupt };
        var g = new Grid();
        g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(24) });
        g.ColumnDefinitions.Add(new ColumnDefinition());
        if (!letztes) g.Children.Add(new Border { Width = 2, Background = Farbe.Glas(0.12), HorizontalAlignment = HorizontalAlignment.Left, Margin = new Thickness(4, 16, 0, -4) });
        g.Children.Add(new System.Windows.Shapes.Ellipse { Width = 10, Height = 10, Fill = f, HorizontalAlignment = HorizontalAlignment.Left, VerticalAlignment = VerticalAlignment.Top, Margin = new Thickness(0, 4, 0, 0) });
        var wort = e.Wort.Length == 0 ? e.Art : char.ToUpper(e.Wort[0]) + e.Wort[1..];
        var kopf = new WrapPanel();
        kopf.Children.Add(Tx(wort, 13.5, FontWeights.SemiBold, f).Rand(0, 0, 8, 0));
        // Herkunft nennt App, Zeit und Chat (brain-api ab 1.44); ältere Einträge kennen nur die Quelle.
        var von = e.Herkunft.Trim().Length > 0 ? e.Herkunft : e.Quelle;
        kopf.Children.Add(Tx(e.Wann + (von.Length > 0 ? " · " + von : ""), 12.5, null, Farbe.Text2).Rand(0, 1, 0, 0));
        UIElement? Stelle(string vorn, string t, Brush b) => t.Length == 0 ? null : HOben(8, Tx(vorn, 13, FontWeights.Bold, b), Tx(t, 13, null, Farbe.Text2).Fuell());
        var v = V(3, kopf,
            e.Art == "umbenannt" ? Tx($"„{e.TitelVorher}“ heißt jetzt „{e.Titel}“", 13, null, Farbe.Text2) : null,
            e.Art == "kategorien" && e.Kategorien.Count > 0 ? Tx(string.Join(" · ", e.Kategorien), 13, null, Farbe.Text2) : null,
            Stelle("−", e.Weg, Farbe.Rot), Stelle("+", e.Dazu, Farbe.Gruen),
            e.Hinweis.Length > 0 ? Tx(char.ToUpper(e.Hinweis[0]) + e.Hinweis[1..], 12.5, null, Farbe.Text3) : null,
            e.Anlass.Length > 0 ? Tx(e.Anlass, 12, null, Farbe.Text3) : null);
        v.Margin = new Thickness(0, 0, 0, 14);
        Grid.SetColumn(v, 1);
        g.Children.Add(v);
        return g;
    }
}
