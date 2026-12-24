using System.ComponentModel;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Shapes;
using static JarvisWindows.Ui;

namespace JarvisWindows;

/// <summary>Bereich „Tools“: dieselben Tools wie am Handy, soweit es sie am PC gibt. Listen und Langzeitgedächtnis haben ihren eigenen Platz in der Leiste.</summary>
public sealed class ToolsAnsicht : Decorator
{
    private readonly ToolsStand stand = ToolsStand.Shared;

    public ToolsAnsicht()
    {
        Loaded += (_, _) => { stand.PropertyChanged += Geaendert; Bauen(); };
        Unloaded += (_, _) => stand.PropertyChanged -= Geaendert;
    }

    private void Geaendert(object? s, PropertyChangedEventArgs e) { Bauen(); if (e.PropertyName == nameof(ToolsStand.Frisch)) (Child as ToolSeite)?.VonVorn(); }

    /// <summary>Eine Ebene zurück (Esc); false = es ist schon die Übersicht.</summary>
    public bool Zurueck()
    {
        if (stand.Tool.Length == 0) return false;
        if (Child is ToolSeite s && s.EbeneZurueck()) return true;
        stand.Tool = "";
        return true;
    }

    private string? gezeigt;
    private void Bauen()
    {
        // Mehrere Meldungen zum selben Tool dürfen die Seite nicht neu bauen: Eine laufende Übung hielte dabei an.
        if (gezeigt == stand.Tool) return;
        gezeigt = stand.Tool;
        Child = gezeigt switch
        {
            ToolsStand.VeraenderungenTool => new VeraenderungenSeite(),
            ToolsStand.EntscheidungenTool => new EntscheidungenSeite(),
            ToolsStand.AtemTool => new AtemSeite(),
            ToolsStand.MentalTool => new MentalSeite(),
            _ => Uebersicht(),
        };
    }

    private UIElement Uebersicht()
    {
        var g = new AdaptivGitter { Minimum = 250, Abstand = 14 };
        void Kachel(string symbol, string titel, string text, Brush farbe, Action auf)
        {
            var bild = new Border { Width = 44, Height = 44, CornerRadius = new CornerRadius(13), Background = Farbe.Mit(farbe, 0.15), Child = Sym.Bild(symbol, 19, farbe), HorizontalAlignment = HorizontalAlignment.Left };
            var b = Box(V(12, bild, V(4, Tx(titel, 16, FontWeights.SemiBold), Tx(text, 12.5, null, Farbe.Text2))), null, 20, 18, 18, Farbe.Glas(0.09));
            b.SchwebeFlaeche(Farbe.Glas(0.04), Farbe.Glas(0.08));
            g.Children.Add(b.Klick(auf));
        }
        Kachel("waveform", "Atemübungen", "Geführt atmen, mit Ansage und Atemgeräusch", Farbe.Gruen, () => stand.Tool = ToolsStand.AtemTool);
        Kachel("checkmark.seal.fill", "Entscheidungen", "Entschieden, mit dem Warum dahinter", Farbe.Blau, () => stand.Tool = ToolsStand.EntscheidungenTool);
        Kachel("brain.head.profile.fill", "Langzeitgedächtnis", "Alles, was Cortex über dich weiß", Farbe.Violett, () => AppSteuerung.Shared.Bereich = Bereich.Langzeit);
        Kachel("checklist", "Listen", "Einkauf, To-dos und alles zum Abhaken", Farbe.Gold, () => AppSteuerung.Shared.Bereich = Bereich.Listen);
        Kachel("speaker.wave.2.fill", "Mentalität", "Deine mentalen Sätze, vorgelesen in Endlosschleife", Farbe.Tuerkis, () => stand.Tool = ToolsStand.MentalTool);
        Kachel("arrow.triangle.2.circlepath", "Veränderungen", "Was du in deinem Leben gerade änderst", Farbe.Kupfer, () => stand.Tool = ToolsStand.VeraenderungenTool);
        var v = V(20, new BereichsKopf("square.grid.2x2.fill", "Tools", "Dieselben Tools wie am Handy, mit denselben Daten."), g);
        v.Margin = new Thickness(36);
        return new Scroller(v);
    }
}

/// <summary>Grundgerüst einer Tool-Seite: Kopf mit Zurück, Meldung, Laden. Angefangene Texte überleben jeden Neuaufbau samt Schreibmarke.</summary>
public abstract class ToolSeite : UserControl
{
    protected readonly HandyTools Daten = HandyTools.Shared;
    protected readonly StackPanel Seite = new() { MaxWidth = 860, Margin = new Thickness(36, 34, 36, 40) };
    private static readonly Dictionary<string, string> Entwuerfe = new();
    private readonly Dictionary<string, TextFeld> felder = new();
    private readonly string titel;

    protected ToolSeite(string titel)
    {
        this.titel = titel;
        Content = new ScrollViewer { Content = Seite, Focusable = false, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, PanningMode = PanningMode.VerticalOnly };
        Loaded += (_, _) => { Daten.PropertyChanged += Geaendert; Daten.MeldungWeg(); Neu(); Starte(Laden); };
        Unloaded += (_, _) => Daten.PropertyChanged -= Geaendert;
    }

    private void Geaendert(object? s, PropertyChangedEventArgs e) => Neu();

    protected abstract Task Laden();
    protected abstract void Inhalt();
    /// <summary>true = innerhalb der Seite ging es eine Ebene zurück.</summary>
    public virtual bool EbeneZurueck() => false;
    protected virtual string Untertitel => "";
    /// <summary>Nichts mehr ausgewählt oder aufgeklappt; angefangene Texte und eine laufende Übung bleiben.</summary>
    protected abstract void AuswahlWeg();
    public void VonVorn() { AuswahlWeg(); Daten.MeldungWeg(); Neu(); Starte(Laden); }

    protected void Neu()
    {
        var tippt = felder.FirstOrDefault(f => f.Value.Box.IsKeyboardFocused);
        var (wo, marke) = (tippt.Key, tippt.Value?.Box.CaretIndex ?? 0);
        felder.Clear();
        Seite.Children.Clear();
        var laden = Daten.Arbeitet ? (FrameworkElement)new Spinner(18) : new RundKnopf("arrow.clockwise", () => { Daten.MeldungWeg(); Starte(Laden); }, "Neu vom Handy laden");
        Seite.Children.Add(H(12, new RundKnopf("chevron.left", () => { if (!EbeneZurueck()) ToolsStand.Shared.Tool = ""; }, "Zurück"),
            V(1, Tx(titel, 24, FontWeights.Bold), Untertitel.Length > 0 ? Tx(Untertitel, 12.5, null, Farbe.Text2) : null).Fuell(), laden).Rand(0, 0, 0, 18));
        if (Daten.Fehler.Length > 0) Seite.Children.Add(Tx(Daten.Fehler, 13.5, null, Farbe.Warnung).Rand(0, 0, 0, 12));
        if (Daten.Meldung.Length > 0) Seite.Children.Add(Tx((Daten.MeldungGut ? "✓ " : "") + Daten.Meldung, 13.5, null, Daten.MeldungGut ? Farbe.Gruen : Farbe.Warnung).Rand(0, 0, 0, 12));
        Inhalt();
        if (wo != null && felder.TryGetValue(wo, out var neu)) Spaeter(() => { neu.Box.Focus(); neu.Box.CaretIndex = Math.Min(marke, neu.Box.Text.Length); });
    }

    protected bool Warten(object? daten)
    {
        if (daten != null) return false;
        if (Daten.Fehler.Length == 0) Seite.Children.Add(new Spinner(22).Rand(0, 40, 0, 0));
        return true;
    }

    /// <summary>Eingabefeld, dessen Text als Entwurf bleibt, bis er gespeichert oder verworfen ist.</summary>
    protected Border Feld(string schluessel, string platzhalter, string vorgabe = "", bool mehrzeilig = false, double hoehe = 0, Action? absenden = null, Action? getippt = null)
    {
        var f = new TextFeld(platzhalter, 14, mehrzeilig, Entwuerfe.GetValueOrDefault(schluessel, vorgabe), absenden, t =>
        {
            if (t == vorgabe) Entwuerfe.Remove(schluessel); else Entwuerfe[schluessel] = t;
            getippt?.Invoke();
        });
        if (hoehe > 0) f.Box.MinHeight = hoehe;
        felder[schluessel] = f;
        return Box(f, Farbe.Glas(0.05), 12, 14, 11, Farbe.Glas(0.10));
    }
    protected static string Entwurf(string schluessel, string vorgabe = "") => Entwuerfe.GetValueOrDefault(schluessel, vorgabe).Replace("\r\n", "\n").Trim();
    protected static bool Geaendert(string schluessel, string vorgabe) => Entwuerfe.TryGetValue(schluessel, out var t) && t.Replace("\r\n", "\n").Trim() != vorgabe.Trim();
    protected static void Verwerfen(params string[] schluessel) { foreach (var s in schluessel) Entwuerfe.Remove(s); }

    protected bool Tippt => felder.Values.Any(f => f.Box.IsKeyboardFocused);
    protected static TextBlock Titelchen(string t) => Tx(t, 12.5, FontWeights.SemiBold, Farbe.Text2);
    protected FrameworkElement Knopf(string symbol, string text, Action aktion, bool stark = false) { var k = new KapselKnopf(symbol, text, aktion, hervorgehoben: stark) { IsEnabled = !Daten.Arbeitet, Margin = new Thickness(0, 0, 10, 8) }; k.Opacity = Daten.Arbeitet ? 0.5 : 1; return k; }
    protected static WrapPanel Reihe(params UIElement?[] kinder) { var w = new WrapPanel(); foreach (var k in kinder) if (k != null) w.Children.Add(k); return w; }

    protected static void Fragen(string titel, string text, string ja, Action aktion)
        => Dialog.Zeige(titel, text, new DialogKnopf("Abbrechen", Abbruch: true), new DialogKnopf(ja, aktion, Destruktiv: true));
}

/// <summary>Veränderungen wie ui/VeraenderungenBildschirm.kt: Aktuell und Offen, abhaken, annehmen, zurückholen, bearbeiten, löschen.</summary>
public sealed class VeraenderungenSeite : ToolSeite
{
    private VeraenderungStand reiter = VeraenderungStand.Aktuell;
    private string offen = "";
    private bool neuAuf, erledigtAuf;

    public VeraenderungenSeite() : base("Veränderungen") { }
    protected override string Untertitel => "Was du gerade umstellst und was noch ansteht";
    protected override Task Laden() => Daten.VeraenderungenLaden();
    protected override void AuswahlWeg() { offen = ""; neuAuf = false; reiter = VeraenderungStand.Aktuell; }
    public override bool EbeneZurueck() { if (offen.Length == 0) return false; offen = ""; Daten.MeldungWeg(); Neu(); return true; }

    private void Tu(JSONObjekt args, string erfolg, Action? danach = null) => Starte(async () =>
    {
        if (await Daten.Aendere("veraenderung", args, Daten.VeraenderungenLaden, erfolg)) { danach?.Invoke(); Neu(); }
    });
    private static JSONObjekt Args(string aktion, string id) => new() { ["aktion"] = aktion, ["veraenderung"] = id };

    protected override void Inhalt()
    {
        if (Warten(Daten.Veraenderungen)) return;
        var alle = Daten.Veraenderungen!;
        if (alle.FirstOrDefault(v => v.Id == offen) is { } e) { Einzeln(e); return; }
        offen = "";
        int Zahl(VeraenderungStand s) => alle.Count(v => v.Stand == s);
        Seite.Children.Add(H(12, new SegmentWahl(new[] { ("Aktuell", $"Aktuell ({Zahl(VeraenderungStand.Aktuell)})"), ("Offen", $"Offen ({Zahl(VeraenderungStand.Offen)})") }, reiter.ToString(),
            w => { reiter = w == "Offen" ? VeraenderungStand.Offen : VeraenderungStand.Aktuell; Spaeter(Neu); }).Breite(320), Spacer(),
            new KapselKnopf(neuAuf ? "xmark" : "plus", neuAuf ? "Schließen" : "Neue Veränderung", () => { neuAuf = !neuAuf; Neu(); })).Rand(0, 0, 0, 16));
        if (neuAuf) Seite.Children.Add(NeuBlock());
        var liste = alle.Where(v => v.Stand == reiter).ToList();
        if (liste.Count == 0) Seite.Children.Add(Tx(reiter == VeraenderungStand.Aktuell ? "Gerade ist keine Veränderung in Umsetzung." : "Keine offenen Veränderungen.", 14, null, Farbe.Text2).Rand(0, 8, 0, 0));
        foreach (var v in liste) Seite.Children.Add(Karte(v));
        var fertig = alle.Where(v => v.Stand == VeraenderungStand.Erledigt).ToList();
        if (fertig.Count == 0) return;
        Seite.Children.Add(H(8, Sym.Bild(erledigtAuf ? "chevron.down" : "chevron.right", 11, Farbe.Text2), Tx($"Erledigt ({fertig.Count})", 14, FontWeights.SemiBold, Farbe.Text2)).Rand(2, 18, 0, 10).Klick(() => { erledigtAuf = !erledigtAuf; Neu(); }));
        if (erledigtAuf) foreach (var v in fertig) Seite.Children.Add(Karte(v));
    }

    private UIElement NeuBlock()
    {
        void Anlegen()
        {
            var t = Entwurf("v:neu:titel");
            if (t.Length == 0) return;
            Tu(new JSONObjekt { ["aktion"] = "anlegen", ["titel"] = t, ["beschreibung"] = Entwurf("v:neu:text") }, $"„{t}“ steht jetzt unter „Offen“.",
                () => { Verwerfen("v:neu:titel", "v:neu:text"); neuAuf = false; reiter = VeraenderungStand.Offen; });
        }
        return Box(V(10, Feld("v:neu:titel", "Was ändert sich? (kurz)", absenden: Anlegen), Feld("v:neu:text", "Was genau und warum?", mehrzeilig: true, hoehe: 70), Reihe(Knopf("checkmark", "Anlegen", Anlegen, true))),
            Farbe.Glas(0.03), 18, 16, 16, Farbe.Glas(0.09)).Rand(0, 0, 0, 16);
    }

    private UIElement Karte(Veraenderung v)
    {
        var fertig = v.Stand == VeraenderungStand.Erledigt;
        var kreis = new RundKnopf(fertig ? "arrow.uturn.backward" : "circle", () => Tu(Args(fertig ? "zurueck" : "erledigt", v.Id), fertig ? $"„{v.Titel}“ ist zurückgeholt." : $"„{v.Titel}“ ist erledigt."), fertig ? "Zurückholen" : "Als erledigt abhaken");
        kreis.IsEnabled = !Daten.Arbeitet;
        var b = Box(HOben(14, kreis, V(4, Tx(v.Titel, 15.5, FontWeights.SemiBold, fertig ? Farbe.Text2 : null), v.Beschreibung.Length > 0 ? Tx(v.Beschreibung, 13, null, Farbe.Text2, zeilen: 3) : null,
            Tx($"seit {v.Seit}" + (v.ErledigtAm.Length > 0 ? $" · erledigt {v.ErledigtAm}" : ""), 12, null, Farbe.Text3)).Fuell(),
            v.Stand == VeraenderungStand.Offen ? Knopf("play.fill", "Annehmen", () => Tu(Args("annehmen", v.Id), $"„{v.Titel}“ ist angenommen und steht unter „Aktuell“.")) : null), null, 18, 16, 14, Farbe.Glas(0.09)).Rand(0, 0, 0, 10);
        b.SchwebeFlaeche(Farbe.Glas(0.04), Farbe.Glas(0.07));
        return b.Klick(() => { offen = v.Id; Daten.MeldungWeg(); Neu(); });
    }

    private void Einzeln(Veraenderung v)
    {
        string kt = $"v:{v.Id}:titel", kb = $"v:{v.Id}:text";
        FrameworkElement speichern = null!;
        void Zeig() => speichern.Sichtbar(Geaendert(kt, v.Titel) && Entwurf(kt, v.Titel).Length > 0 || Geaendert(kb, v.Beschreibung));
        speichern = Knopf("checkmark", "Speichern", () =>
        {
            var a = Args("aendern", v.Id);
            if (Geaendert(kt, v.Titel) && Entwurf(kt).Length > 0) a["titel"] = Entwurf(kt);
            // Ein leerer Text gilt am Handy als „keine Angabe“; Leeren braucht seinen eigenen Schalter. Die Rückfrage des Löschschutzes beantwortet Aendere: Der Klick auf „Speichern“ ist das Ja.
            if (Geaendert(kb, v.Beschreibung)) { if (Entwurf(kb).Length > 0) a["beschreibung"] = Entwurf(kb); else a["beschreibung_leeren"] = true; }
            Tu(a, "Gespeichert.", () => Verwerfen(kt, kb));
        }, true);
        Zeig();
        Seite.Children.Add(V(8, Titelchen("Veränderung"), Feld(kt, "Titel", v.Titel, getippt: Zeig), Titelchen("Was genau und warum").Rand(0, 8, 0, 0), Feld(kb, "Beschreibung", v.Beschreibung, true, 130, getippt: Zeig),
            Tx($"seit {v.Seit}" + (v.ErledigtAm.Length > 0 ? $" · erledigt {v.ErledigtAm}" : "") + " · " + v.Stand switch { VeraenderungStand.Aktuell => "in Umsetzung", VeraenderungStand.Offen => "noch nicht angenommen", _ => "erledigt" }, 12.5, null, Farbe.Text3).Rand(0, 4, 0, 0)));
        Seite.Children.Add(Reihe(speichern,
            v.Stand == VeraenderungStand.Offen ? Knopf("play.fill", "Annehmen", () => Tu(Args("annehmen", v.Id), "Angenommen, steht unter „Aktuell“.")) : null,
            v.Stand == VeraenderungStand.Aktuell ? Knopf("arrow.uturn.backward", "Zurück nach „Offen“", () => Tu(Args("offen", v.Id), "Steht wieder unter „Offen“.")) : null,
            v.Stand == VeraenderungStand.Erledigt ? Knopf("arrow.uturn.backward", "Zurückholen", () => Tu(Args("zurueck", v.Id), "Zurückgeholt.")) : Knopf("checkmark.circle.fill", "Als erledigt abhaken", () => Tu(Args("erledigt", v.Id), "Erledigt.")),
            Knopf("trash", "Löschen", () => Fragen("Veränderung löschen?", $"„{v.Titel}“ wird endgültig gelöscht, auch am Handy.", "Löschen", () => Tu(Args("loeschen", v.Id), $"„{v.Titel}“ ist gelöscht.", () => { Verwerfen(kt, kb); offen = ""; })))).Rand(0, 16, 0, 0));
    }
}

/// <summary>Entscheidungen wie ui/EntscheidungenBildschirm.kt: Reiter, Sätze mit Begründung, umsortieren, verschieben, bearbeiten, löschen. Das Vorlesen bleibt am Handy.</summary>
public sealed class EntscheidungenSeite : ToolSeite
{
    private static string gewaehlt = "";
    private string offen = "", reiterFeld = "";
    private bool neuAuf;

    public EntscheidungenSeite() : base("Entscheidungen") { }
    protected override string Untertitel => "Was du beschlossen hast und warum";
    protected override Task Laden() => Daten.EntscheidungenLaden();
    protected override void AuswahlWeg() { offen = reiterFeld = ""; neuAuf = false; }
    public override bool EbeneZurueck()
    {
        if (reiterFeld.Length > 0) { reiterFeld = ""; Neu(); return true; }
        if (offen.Length == 0) return false;
        offen = ""; Daten.MeldungWeg(); Neu();
        return true;
    }

    private void Tu(string werkzeug, JSONObjekt args, string? erfolg, Action? danach = null) => Starte(async () =>
    {
        if (await Daten.Aendere(werkzeug, args, Daten.EntscheidungenLaden, erfolg)) { danach?.Invoke(); Neu(); }
    });
    private static JSONObjekt Args(string id, string feld, string wert) => new() { ["id"] = id, [feld] = wert };

    protected override void Inhalt()
    {
        if (Warten(Daten.Entscheidungen)) return;
        if (Daten.Entscheidungen!.FirstOrDefault(x => x.Id == offen) is { } e) { Einzeln(e); return; }
        offen = "";
        if (!Daten.Reiter.Contains(gewaehlt)) gewaehlt = Daten.Reiter.FirstOrDefault() ?? "";
        var liste = Daten.Entscheidungen!.Where(x => x.Reiter == gewaehlt).ToList();

        var reihe = new WrapPanel();
        foreach (var r in Daten.Reiter)
        {
            var an = r == gewaehlt;
            var k = Kapsel(Tx($"{r}  {Daten.Entscheidungen!.Count(x => x.Reiter == r)}", 13, FontWeights.SemiBold, an ? Farbe.Schwarz : Farbe.Text), an ? Farbe.Blau : Farbe.Glas(0.07), 14, 8, Farbe.Glas(0.10)).Rand(0, 0, 8, 8);
            reihe.Children.Add(k.Klick(() => { gewaehlt = r; reiterFeld = ""; Neu(); }));
        }
        reihe.Children.Add(new RundKnopf("plus", () => { reiterFeld = "neu"; Neu(); }, "Neuen Reiter anlegen").Rand(0, 0, 8, 8));
        reihe.Children.Add(new RundKnopf("square.and.pencil", () => { reiterFeld = "name"; Neu(); }, $"Reiter „{gewaehlt}“ umbenennen").Rand(0, 0, 8, 8));
        if (Daten.Reiter.Count > 1) reihe.Children.Add(new RundKnopf("trash", () => Fragen("Reiter löschen?", liste.Count == 0 ? $"„{gewaehlt}“ ist leer und wird gelöscht." : $"„{gewaehlt}“ wird samt {liste.Count} {(liste.Count == 1 ? "Entscheidung" : "Entscheidungen")} endgültig gelöscht, auch am Handy.", "Löschen",
            () => Tu("entscheidung_reiter_loeschen", new JSONObjekt { ["reiter"] = gewaehlt }, $"Reiter „{gewaehlt}“ ist gelöscht.")), $"Reiter „{gewaehlt}“ löschen").Rand(0, 0, 8, 8));
        Seite.Children.Add(reihe.Rand(0, 0, 0, 8));
        if (reiterFeld.Length > 0) Seite.Children.Add(ReiterBlock());

        Seite.Children.Add(Reihe(new KapselKnopf(neuAuf ? "xmark" : "plus", neuAuf ? "Schließen" : "Neue Entscheidung", () => { neuAuf = !neuAuf; Neu(); })).Rand(0, 0, 0, 14));
        if (neuAuf) Seite.Children.Add(NeuBlock());
        if (liste.Count == 0) Seite.Children.Add(Tx("Noch keine Entscheidungen in diesem Reiter.", 14, null, Farbe.Text2));
        for (var i = 0; i < liste.Count; i++) Seite.Children.Add(Karte(liste[i], i, liste.Count));
    }

    private UIElement ReiterBlock()
    {
        var neu = reiterFeld == "neu";
        var schluessel = neu ? "e:reiter:neu" : $"e:reiter:{gewaehlt}";
        void Los()
        {
            var name = Entwurf(schluessel, neu ? "" : gewaehlt);
            if (name.Length == 0 || name == gewaehlt) return;
            void Fertig() { Verwerfen(schluessel); reiterFeld = ""; gewaehlt = Daten.Reiter.FirstOrDefault(r => string.Equals(r, name, StringComparison.OrdinalIgnoreCase)) ?? gewaehlt; }
            if (neu) Tu("entscheidung_reiter_anlegen", new JSONObjekt { ["name"] = name }, null, Fertig);
            else Tu("entscheidung_reiter_umbenennen", new JSONObjekt { ["reiter"] = gewaehlt, ["neuer_name"] = name }, $"Der Reiter heißt jetzt „{name}“.", Fertig);
        }
        return H(10, Feld(schluessel, neu ? "Name des neuen Reiters" : "Neuer Name", neu ? "" : gewaehlt, absenden: Los).Fuell(), Knopf("checkmark", neu ? "Anlegen" : "Umbenennen", Los, true)).Rand(0, 0, 0, 14);
    }

    private UIElement NeuBlock()
    {
        void Anlegen()
        {
            var satz = Entwurf("e:neu:satz");
            if (satz.Length == 0) return;
            var a = new JSONObjekt { ["satz"] = satz, ["reiter"] = gewaehlt };
            if (Entwurf("e:neu:grund").Length > 0) a["begruendung"] = Entwurf("e:neu:grund");
            Tu("entscheidung_anlegen", a, $"Gespeichert unter „{gewaehlt}“.", () => { Verwerfen("e:neu:satz", "e:neu:grund"); neuAuf = false; });
        }
        return Box(V(10, Feld("e:neu:satz", "Ich habe entschieden, …", absenden: Anlegen), Feld("e:neu:grund", "Begründung (freiwillig)", mehrzeilig: true, hoehe: 70), Reihe(Knopf("checkmark", "Speichern", Anlegen, true))),
            Farbe.Glas(0.03), 18, 16, 16, Farbe.Glas(0.09)).Rand(0, 0, 0, 16);
    }

    private UIElement Karte(EntscheidungEintrag e, int i, int n)
    {
        FrameworkElement Pfeil(string symbol, string hilfe, int platz, bool geht)
        {
            var k = new RundKnopf(symbol, () => Tu("entscheidung_aendern", Args(e.Id, "platz", platz.ToString()), "Verschoben."), hilfe, groesse: 28) { IsEnabled = geht && !Daten.Arbeitet };
            k.Opacity = geht ? 1 : 0.25;
            return k;
        }
        var b = Box(HOben(12, V(5, Tx(e.Satz.Length > 0 ? e.Satz : "(noch ohne Satz)", 15.5, FontWeights.SemiBold, e.Satz.Length > 0 ? null : Farbe.Text3),
                e.Begruendung.Length > 0 ? Tx(e.Begruendung, 13, null, Farbe.Text2, zeilen: 2) : null, Tx(e.Datum, 12, null, Farbe.Text3)).Fuell(),
            n > 1 ? H(6, Pfeil("chevron.up", "Nach oben", i, i > 0), Pfeil("chevron.down", "Nach unten", i + 2, i < n - 1)) : null), null, 18, 16, 14, Farbe.Glas(0.09)).Rand(0, 0, 0, 10);
        b.SchwebeFlaeche(Farbe.Glas(0.04), Farbe.Glas(0.07));
        return b.Klick(() => { offen = e.Id; Daten.MeldungWeg(); Neu(); });
    }

    private void Einzeln(EntscheidungEintrag e)
    {
        if (!e.Sicher)
        {
            Seite.Children.Add(V(10, new WaehlbarerText { Text = e.Satz, FontSize = 18, FontWeight = FontWeights.SemiBold, FontFamily = Ui.Schrift, Foreground = Farbe.Text, TextWrapping = TextWrapping.Wrap },
                new WaehlbarerText { Text = e.Begruendung, FontSize = 14, FontFamily = Ui.Schrift, Foreground = Farbe.Text2, TextWrapping = TextWrapping.Wrap },
                Tx("Diese Entscheidung enthält eine Aufzählung mit Anführungszeichen, deren Anfang und Ende sich von hier nicht sicher erkennen lassen. Ändern geht am Handy.", 13, null, Farbe.Warnung)));
            return;
        }
        string ks = $"e:{e.Id}:satz", kg = $"e:{e.Id}:grund";
        FrameworkElement speichern = null!;
        void Zeig() => speichern.Sichtbar(Geaendert(ks, e.Satz) && Entwurf(ks, e.Satz).Length > 0 || Geaendert(kg, e.Begruendung));
        speichern = Knopf("checkmark", "Speichern", () =>
        {
            var satz = Geaendert(ks, e.Satz) && Entwurf(ks).Length > 0 ? Entwurf(ks) : null;
            var grund = Geaendert(kg, e.Begruendung) ? Entwurf(kg) : null;
            var a = new JSONObjekt { ["id"] = e.Id };
            if (satz != null) a["satz"] = satz;
            if (grund?.Length > 0) a["begruendung"] = grund;
            void Fertig() => Verwerfen(ks, kg);
            // Eine geleerte Begründung ist am Handy eine Löschung: eigene Frage, eigener Aufruf.
            if (grund?.Length == 0)
                Fragen("Begründung leeren?", "Die bisherige Begründung wird gelöscht.", "Leeren", () =>
                {
                    if (satz == null) Tu("entscheidung_aendern", Args(e.Id, "leeren", "begruendung"), "Begründung geleert.", Fertig);
                    else Tu("entscheidung_aendern", a, "Gespeichert.", () => { Verwerfen(ks); Tu("entscheidung_aendern", Args(e.Id, "leeren", "begruendung"), "Gespeichert, Begründung geleert.", Fertig); });
                });
            else Tu("entscheidung_aendern", a, "Gespeichert.", Fertig);
        }, true);
        Zeig();
        Seite.Children.Add(V(8, Titelchen("Entscheidung"), Feld(ks, "Entscheidungssatz", e.Satz, true, 50, getippt: Zeig), Titelchen("Begründung").Rand(0, 8, 0, 0), Feld(kg, "Warum hast du so entschieden?", e.Begruendung, true, 150, getippt: Zeig),
            Tx($"{e.Datum} · Reiter „{e.Reiter}“", 12.5, null, Farbe.Text3).Rand(0, 4, 0, 0)));
        Seite.Children.Add(Reihe(speichern, Knopf("trash", "Löschen", () => Fragen("Entscheidung löschen?", $"„{e.Satz}“ wird samt Begründung endgültig gelöscht, auch am Handy.", "Löschen",
            () => Tu("entscheidung_aendern", Args(e.Id, "loeschen", "ja"), "Entscheidung gelöscht.", () => { Verwerfen(ks, kg); offen = ""; })))).Rand(0, 16, 0, 0));
        if (Daten.Reiter.Count < 2) return;
        Seite.Children.Add(Titelchen("In einen anderen Reiter verschieben").Rand(0, 14, 0, 8));
        Seite.Children.Add(Reihe(Daten.Reiter.Where(r => r != e.Reiter).Select(r => (UIElement)Knopf("arrow.right", r, () => Tu("entscheidung_aendern", Args(e.Id, "reiter", r), $"Steht jetzt unter „{r}“."))).ToArray()));
    }
}

/// <summary>Atemübungen wie am Handy: Profile vom Handy, die Übung selbst läuft hier am PC mit Animation, Ansage und Atemgeräusch.</summary>
public sealed class AtemSeite : ToolSeite
{
    private readonly AtemUebung uebung = AtemUebung.Shared;
    private readonly AtemLauf laufAnsicht = new();
    private string offen = "";

    public AtemSeite() : base("Atemübungen")
    {
        Loaded += (_, _) => { if (!da) { da = true; sichtbar++; uebung.PropertyChanged += Uebung; } };
        // Wer weggeht, atmet nicht mit: Die Übung wartet, bis Frank zurück ist. Erst nachsehen, wenn alles aufgebaut ist: Nach einem Neubau
        // (Hell/Dunkel, per Sprache geöffnet) steht längst die nächste Atemseite da.
        Unloaded += (_, _) =>
        {
            if (!da) return;
            da = false; sichtbar--; uebung.PropertyChanged -= Uebung;
            Spaeter(() => { if (sichtbar == 0) uebung.Pause(); }, System.Windows.Threading.DispatcherPriority.ContextIdle);
        };
    }
    private static int sichtbar;
    private bool da;
    protected override void AuswahlWeg() => offen = "";

    private void Uebung(object? s, PropertyChangedEventArgs e) { if (e.PropertyName == nameof(AtemUebung.Profil)) Neu(); else laufAnsicht.Abgleichen(); }
    protected override string Untertitel => uebung.Profil is { } p ? p.Name : "Profile vom Handy, die Übung läuft hier am PC";
    protected override Task Laden() => Daten.RechnerDatenLaden();
    public override bool EbeneZurueck()
    {
        if (uebung.Profil != null) { uebung.Beenden(); return true; }
        if (offen.Length == 0) return false;
        offen = ""; Neu();
        return true;
    }

    private void Tu(JSONObjekt args, string erfolg, Action danach) => Starte(async () => { if (await Daten.Aendere("atemuebung", args, Daten.RechnerDatenLaden, erfolg)) { danach(); Neu(); } });

    protected override void Inhalt()
    {
        if (uebung.Profil != null) { laufAnsicht.Abgleichen(); Seite.Children.Add(laufAnsicht); return; }
        if (Warten(Daten.Profile)) return;
        foreach (var p in Daten.Profile!)
        {
            var auf = offen == p.Name;
            var kopf = H(14, new RundKnopf("play.fill", () => uebung.Starten(p), $"„{p.Name}“ starten", aktiv: true, farbe: Color.FromRgb((byte)(p.Farbe >> 16), (byte)(p.Farbe >> 8), (byte)p.Farbe), groesse: 42),
                V(3, Tx(p.Name, 16, FontWeights.SemiBold), Tx(p.Muster, 13, null, Farbe.Text2), Tx($"{p.Zyklen} {(p.Zyklen == 1 ? "Zug" : "Züge")} · {AtemProfil.DauerText(p.Dauer)}" + (p.SaetzeAn ? " · mit eigenen Sätzen" : ""), 12, null, Farbe.Text3)).Fuell(),
                new RundKnopf(auf ? "xmark" : "square.and.pencil", () => { offen = auf ? "" : p.Name; Neu(); }, auf ? "Schließen" : "Profil ändern"));
            Seite.Children.Add(Box(V(16, kopf, auf ? Bearbeiten(p) : null), Farbe.Glas(0.04), 18, 16, 14, Farbe.Glas(0.09)).Rand(0, 0, 0, 10));
        }
        if (Daten.Profile!.Count == 0) Seite.Children.Add(Tx("Noch keine Atemprofile.", 14, null, Farbe.Text2).Rand(0, 0, 0, 12));
        Seite.Children.Add(Reihe(new KapselKnopf(offen == "+" ? "xmark" : "plus", offen == "+" ? "Schließen" : "Neues Profil", () => { offen = offen == "+" ? "" : "+"; Neu(); })).Rand(0, 6, 0, 12));
        if (offen == "+") Seite.Children.Add(Box(Bearbeiten(null), Farbe.Glas(0.03), 18, 16, 16, Farbe.Glas(0.09)));
    }

    private UIElement Bearbeiten(AtemProfil? p)
    {
        var id = "a:" + (p?.Name ?? "+") + ":";
        var werte = new (string Feld, string Titel, string Wert)[]
        {
            ("ein", "Einatmen (s)", AtemProfil.Sekunden(p?.Ein ?? 40)), ("halten_ein", "Halten (s)", AtemProfil.Sekunden(p?.Halt1 ?? 0)), ("aus", "Ausatmen (s)", AtemProfil.Sekunden(p?.Aus ?? 60)),
            ("halten_aus", "Halten (s)", AtemProfil.Sekunden(p?.Halt2 ?? 0)), ("zyklen", "Atemzüge", (p?.Zyklen ?? 30).ToString()),
        };
        var alleSchluessel = werte.Select(w => id + w.Feld).Append(id + "name").ToArray();
        var hinweis = Tx("", 13, null, Farbe.Warnung).Sichtbar(false);
        void Speichern()
        {
            void Halt(string t) { hinweis.Text = t; hinweis.Sichtbar(true); }
            var name = Entwurf(id + "name", p?.Name ?? "");
            if (name.Length == 0) { Halt("Wie heißt das Profil?"); return; }
            // Am Handy überschreibt ein gleicher Name das vorhandene Profil.
            if (Daten.Profile!.Any(x => x != p && string.Equals(x.Name, name, StringComparison.OrdinalIgnoreCase))) { Halt($"Ein Profil „{name}“ gibt es schon."); return; }
            var a = new JSONObjekt { ["aktion"] = "profil_speichern", ["profil"] = p?.Name ?? name };
            if (p != null && name != p.Name) a["neuer_name"] = name;
            foreach (var w in werte)
            {
                var t = Entwurf(id + w.Feld, w.Wert).Replace(',', '.');
                if (!double.TryParse(t, System.Globalization.NumberStyles.AllowDecimalPoint, System.Globalization.CultureInfo.InvariantCulture, out var z)) { Halt($"„{t}“ ist keine Zahl."); return; }
                if (w.Feld == "zyklen") { if (z is < 1 or > 500 || z != Math.Floor(z)) { Halt("Atemzüge: eine ganze Zahl von 1 bis 500."); return; } a[w.Feld] = (long)z; continue; }
                if (z > 120 || w.Feld is "ein" or "aus" && z < 0.1) { Halt(z > 120 ? "Höchstens 120 Sekunden je Phase." : "Ein- und Ausatmen brauchen mehr als 0 Sekunden."); return; }
                a[w.Feld] = t;
            }
            Tu(a, p == null ? $"Profil „{name}“ ist angelegt." : $"„{name}“ ist gespeichert.", () => { Verwerfen(alleSchluessel); offen = ""; });
        }
        var gitter = new AdaptivGitter { Minimum = 130, Abstand = 12 };
        foreach (var w in werte) gitter.Children.Add(V(6, Titelchen(w.Titel), Feld(id + w.Feld, "0", w.Wert, absenden: Speichern)));
        return V(12, V(6, Titelchen("Name"), Feld(id + "name", "Name des Profils", p?.Name ?? "", absenden: Speichern)), gitter, hinweis, Reihe(Knopf("checkmark", "Speichern", Speichern, true),
            p != null ? Knopf("trash", "Löschen", () => Fragen("Atemprofil löschen?", $"„{p.Name}“ wird endgültig gelöscht, auch am Handy.", "Löschen",
                () => Tu(new JSONObjekt { ["aktion"] = "profil_loeschen", ["profil"] = p.Name }, $"„{p.Name}“ ist gelöscht.", () => { Verwerfen(alleSchluessel); offen = ""; }))) : null));
    }
}

/// <summary>Die laufende Übung: ein Kreis, der mitatmet, Phase, Restsekunden, Zug x von n.</summary>
public sealed class AtemLauf : Border
{
    private readonly AtemUebung u = AtemUebung.Shared;
    private readonly ScaleTransform skala = new(0.45, 0.45);
    private readonly Ellipse kreis = new() { Width = 300, Height = 300 }, ring = new() { Width = 312, Height = 312, StrokeThickness = 2 };
    private readonly TextBlock wort = Tx("", 24, FontWeights.SemiBold), rest = Tx("", 40, FontWeights.Bold), zug = Tx("", 14, null, Farbe.Text2), satz = Tx("", 17, FontWeights.Medium), dauer = Tx("", 13, null, Farbe.Text3);
    private readonly Decorator knoepfe = new() { HorizontalAlignment = HorizontalAlignment.Center };
    private AtemPhase? phase;

    public AtemLauf()
    {
        kreis.RenderTransform = skala;
        kreis.RenderTransformOrigin = new Point(0.5, 0.5);
        ring.Stroke = Farbe.Glas(0.14);
        foreach (var t in new[] { wort, rest, zug, satz, dauer }) { t.HorizontalAlignment = HorizontalAlignment.Center; t.TextAlignment = TextAlignment.Center; }
        var mitte = new StackPanel { VerticalAlignment = VerticalAlignment.Center, IsHitTestVisible = false, Children = { wort, rest } };
        var buehne = new Grid { Height = 330, Children = { ring, kreis, mitte } };
        satz.MinHeight = 26;
        Child = V(14, buehne, satz, zug, dauer, knoepfe);
        Padding = new Thickness(0, 20, 0, 0);
        Takt.BindeBildtakt(this, () => 1.0 / 60, _ => Bild());
    }

    /// <summary>Knöpfe und Schalter zum Stand der Übung.</summary>
    public void Abgleichen()
    {
        if (u.Profil is not { } p) return;
        var reihe = new WrapPanel { HorizontalAlignment = HorizontalAlignment.Center };
        void K(string symbol, string text, Action a, bool stark = false) => reihe.Children.Add(new KapselKnopf(symbol, text, a, hervorgehoben: stark).Rand(5, 0, 5, 8));
        if (u.Fertig) K("arrow.clockwise", "Nochmal", () => u.Starten(p), true);
        else if (u.Pausiert) K("play.fill", "Weiter", u.Weiter, true);
        else K("pause.fill", "Pause", u.Pause);
        K("xmark", u.Fertig ? "Schließen" : "Beenden", u.Beenden);
        var ton = H(22, H(10, new Schalter(() => u.Vorlesen, w => u.Vorlesen = w), Tx("Ansage", 13)), H(10, new Schalter(() => u.Geraeusch, w => u.Geraeusch = w), Tx("Atemgeräusch", 13)),
            new SegmentWahl(new[] { ("0.3", "Leise"), ("0.5", "Mittel"), ("0.8", "Laut") }, u.Pegel < 0.4 ? "0.3" : u.Pegel < 0.65 ? "0.5" : "0.8",
                w => u.Pegel = double.Parse(w, System.Globalization.CultureInfo.InvariantCulture)).Breite(200)).Mittig();
        knoepfe.Child = u.Fertig ? reihe : V(16, reihe, ton);
        phase = null;
        Bild();
    }

    private void Bild()
    {
        if (u.Profil is not { } p) return;
        if (u.Bereitet)
        {
            wort.Text = u.Pausiert ? "Pausiert" : u.WartetAufGespraech ? "Wartet …" : "Gleich geht es los"; rest.Text = zug.Text = satz.Text = ""; dauer.Text = "Stimme und Atemgeräusch entstehen gerade …";
            Faerbe(AtemPhase.Intro); Gross(0.45);
            return;
        }
        var t = u.Zeit;
        if (u.Fertig || u.Jetzt(t) is not { } a)
        {
            wort.Text = "Gut gemacht"; rest.Text = satz.Text = ""; zug.Text = $"{p.Zyklen} {(p.Zyklen == 1 ? "Atemzug" : "Atemzüge")}"; dauer.Text = AtemProfil.DauerText(p.Dauer);
            Faerbe(AtemPhase.Ausklang); Gross(0.62);
            return;
        }
        var x = Math.Clamp((t - a.Start) / a.Dauer, 0, 1);
        var weich = 0.5 - Math.Cos(x * Math.PI) / 2;
        Gross(a.Phase switch
        {
            AtemPhase.Ein => 0.45 + 0.55 * weich, AtemPhase.HaltOben => 1, AtemPhase.Aus => 1 - 0.55 * weich, AtemPhase.HaltUnten => 0.45,
            _ => 0.45 + 0.03 * Math.Sin((t - a.Start) * 1.6),
        });
        Faerbe(a.Phase);
        Setz(wort, u.WartetAufGespraech ? "Wartet …" : u.Pausiert ? "Pausiert" : AtemUebung.Wort(a.Phase));
        Setz(rest, a.Zyklus > 0 ? Math.Ceiling(a.Ende - t).ToString("0") : "");
        Setz(zug, a.Zyklus > 0 ? $"Zug {a.Zyklus} von {p.Zyklen}" : "");
        Setz(satz, u.Satz(a) ?? "");
        Setz(dauer, "noch " + AtemProfil.DauerText(Math.Max(0, u.Gesamt - t)));
    }

    private static void Setz(TextBlock b, string t) { if (b.Text != t) b.Text = t; }
    private void Gross(double s) { skala.ScaleX = s; skala.ScaleY = s; }
    private void Faerbe(AtemPhase f)
    {
        if (phase == f) return;
        phase = f;
        var farbe = f switch { AtemPhase.Ein => Farbe.Gruen, AtemPhase.HaltOben or AtemPhase.HaltUnten => Farbe.Gold, AtemPhase.Aus => Farbe.Kupfer, _ => Farbe.Haupt };
        kreis.Fill = Farbe.Mit(farbe, 0.28);
        kreis.Stroke = Farbe.Mit(farbe, 0.9);
        kreis.StrokeThickness = 2;
    }
}

/// <summary>Mentalität wie am Handy: Reiter mit mentalen Sätzen, anlegen, ändern, umsortieren, wiederholen; Vorlesen in Endlosschleife mit Franks Vorlesestimme hier am PC.</summary>
public sealed class MentalSeite : ToolSeite
{
    private static string gewaehlt = "";
    /// <summary>Per Sprache gestartet: Die Seite zeigt den Reiter, aus dem gelesen wird.</summary>
    public static void Waehle(string reiterId) => gewaehlt = reiterId;
    protected override void AuswahlWeg() { offen = ""; neuAuf = reiterAuf = stellenAuf = false; }
    private readonly MentalSpieler spieler = MentalSpieler.Shared;
    private string offen = "";
    private bool neuAuf, reiterAuf, stellenAuf;

    public MentalSeite() : base("Mentalität")
    {
        Loaded += (_, _) => spieler.PropertyChanged += Spieler;
        Unloaded += (_, _) => spieler.PropertyChanged -= Spieler;
    }

    // Tippt Frank gerade, wartet die Hervorhebung bis nach dem Tippen, statt ihm bei jedem Satz das Feld neu zu bauen.
    private void Spieler(object? s, PropertyChangedEventArgs e) { if (!Tippt || !spieler.Laeuft) Neu(); }
    protected override string Untertitel => spieler.Laeuft ? Lage() : "Deine mentalen Sätze, zum Lesen und Vorlesen";
    protected override Task Laden() => Daten.RechnerDatenLaden();
    public override bool EbeneZurueck()
    {
        if (reiterAuf) { reiterAuf = false; Neu(); return true; }
        if (offen.Length == 0) return false;
        offen = ""; Neu();
        return true;
    }

    private string Lage() => (spieler.Modus == MentalSpieler.Zufall ? "Zufall · " : "") + (spieler.Pausiert ? "Pausiert, „Weiter“ setzt genau hier fort" : MentalSpieler.GespraechLaeuft ? "Ruht, solange Jarvis zuhört oder spricht" : spieler.Phase switch
    {
        MentalPhase.Laedt => "Stimme wird frisch erzeugt …",
        MentalPhase.Spricht => spieler.Aktiv is { Gesamt: > 1 } a ? $"Spricht, {a.Wiederholung} von {a.Gesamt} …" : "Spricht …",
        _ => $"Pause ({Daten.MentalPause} s) bis zum nächsten Satz …",
    });

    private void Tu(string werkzeug, JSONObjekt args, string? erfolg, Action? danach = null) => Starte(async () =>
    {
        if (await Daten.Aendere(werkzeug, args, Daten.RechnerDatenLaden, erfolg)) { danach?.Invoke(); Neu(); }
    });
    private static JSONObjekt Args(string aktion, string id) => new() { ["aktion"] = aktion, ["satz_id"] = id };

    protected override void Inhalt()
    {
        if (spieler.Hinweis.Length > 0) Seite.Children.Add(Tx(spieler.Hinweis, 13.5, null, Farbe.Warnung).Rand(0, 0, 0, 12));
        if (Warten(Daten.Saetze)) return;
        if (Daten.MentalReiter.All(r => r.Id != gewaehlt)) gewaehlt = Daten.MentalReiter.FirstOrDefault()?.Id ?? "";
        var reiter = Daten.MentalReiter.FirstOrDefault(r => r.Id == gewaehlt);
        var liste = Daten.Saetze!.Where(x => x.Reiter == gewaehlt).ToList();

        var reihe = new WrapPanel();
        foreach (var r in Daten.MentalReiter)
        {
            var an = r.Id == gewaehlt;
            var spielt = spieler.Laeuft && spieler.Modus == r.Id;
            var inhalt = H(7, spielt ? Sym.Bild("speaker.wave.2.fill", 11, an ? Farbe.Schwarz : Farbe.Tuerkis) : null, Tx($"{r.Name}  {Daten.Saetze!.Count(x => x.Reiter == r.Id)}", 13, FontWeights.SemiBold, an ? Farbe.Schwarz : Farbe.Text));
            reihe.Children.Add(Kapsel(inhalt, an ? Farbe.Tuerkis : Farbe.Glas(0.07), 14, 8, Farbe.Glas(0.10)).Rand(0, 0, 8, 8).Klick(() => { gewaehlt = r.Id; offen = ""; reiterAuf = false; Neu(); }));
        }
        reihe.Children.Add(new RundKnopf("plus", () => { reiterAuf = !reiterAuf; Neu(); }, "Neuen Reiter anlegen").Rand(0, 0, 8, 8));
        if (reiter != null && Daten.MentalReiter.Count > 1)
            reihe.Children.Add(new RundKnopf("trash", () => Fragen("Reiter löschen?", liste.Count == 0 ? $"„{reiter.Name}“ ist leer und wird gelöscht." : $"„{reiter.Name}“ wird samt {liste.Count} {(liste.Count == 1 ? "Satz" : "Sätzen")} endgültig gelöscht, auch am Handy.", "Löschen",
                () => Tu("mentalitaet_reiter", new JSONObjekt { ["aktion"] = "loeschen", ["name"] = reiter.Name }, $"Reiter „{reiter.Name}“ ist gelöscht.")), $"Reiter „{reiter.Name}“ löschen").Rand(0, 0, 8, 8));
        Seite.Children.Add(reihe.Rand(0, 0, 0, 8));
        if (reiterAuf)
        {
            void Los()
            {
                var name = Entwurf("m:reiter");
                if (name.Length > 0) Tu("mentalitaet_reiter", new JSONObjekt { ["aktion"] = "anlegen", ["name"] = name }, $"Reiter „{name}“ ist angelegt.", () => { Verwerfen("m:reiter"); reiterAuf = false; gewaehlt = Daten.MentalReiter.LastOrDefault(r => r.Name == name)?.Id ?? gewaehlt; });
            }
            Seite.Children.Add(H(10, Feld("m:reiter", "Name des neuen Reiters", absenden: Los).Fuell(), Knopf("checkmark", "Anlegen", Los, true)).Rand(0, 0, 0, 14));
        }

        Seite.Children.Add(Steuerung(liste.Count > 0));
        if (stellenAuf) Seite.Children.Add(Stellen());
        if (neuAuf && reiter != null) Seite.Children.Add(NeuBlock(reiter));
        if (liste.Count == 0) Seite.Children.Add(Tx("Noch keine Sätze in diesem Reiter.", 14, null, Farbe.Text2));
        for (var i = 0; i < liste.Count; i++) Seite.Children.Add(Karte(liste[i], i, liste.Count));
    }

    private UIElement Steuerung(bool gibtEs)
    {
        var w = new WrapPanel { Margin = new Thickness(0, 0, 0, 10) };
        void K(string symbol, string text, Action a, bool stark = false) => w.Children.Add(new KapselKnopf(symbol, text, a, hervorgehoben: stark).Rand(0, 0, 10, 8));
        if (spieler.Laeuft)
        {
            if (spieler.Pausiert) K("play.fill", "Weiter", () => { spieler.Weiter(); Neu(); }, true); else K("pause.fill", "Pause", () => { spieler.Pause(); Neu(); });
            K("stop.fill", "Stopp", spieler.Stopp);
        }
        if (gibtEs && spieler.Modus != gewaehlt) K("speaker.wave.2.fill", "Reiter vorlesen", () => { spieler.Starten(gewaehlt); Neu(); }, !spieler.Laeuft);
        if (Daten.Saetze!.Count > 0 && spieler.Modus != MentalSpieler.Zufall) K("arrow.triangle.2.circlepath", "Zufall aus allen", () => { spieler.Starten(MentalSpieler.Zufall); Neu(); });
        K(neuAuf ? "xmark" : "plus", neuAuf ? "Schließen" : "Neuer Satz", () => { neuAuf = !neuAuf; Neu(); });
        K("gearshape.fill", stellenAuf ? "Weniger" : "Pause, Lautstärke, Sleep-Timer", () => { stellenAuf = !stellenAuf; Neu(); });
        return w;
    }

    private UIElement Stellen()
    {
        FrameworkElement Stufe(string titel, string wert, Action weniger, Action mehr) => H(10, Tx(titel, 13.5).Fuell(), new RundKnopf("minus", weniger, titel + " verringern", groesse: 30),
            Mitte(Tx(wert, 14, FontWeights.SemiBold)), new RundKnopf("plus", mehr, titel + " erhöhen", groesse: 30));
        static FrameworkElement Mitte(TextBlock t) { t.Width = 74; t.TextAlignment = TextAlignment.Center; return t; }
        return Box(V(12, Stufe("Pause zwischen den Sätzen", $"{Daten.MentalPause} s", () => Daten.MentalStellen(pause: Daten.MentalPause - 1), () => Daten.MentalStellen(pause: Daten.MentalPause + 1)),
            Stufe("Vorleselautstärke", $"{Daten.MentalLautstaerke} %", () => Daten.MentalStellen(lautstaerke: Daten.MentalLautstaerke - 5), () => Daten.MentalStellen(lautstaerke: Daten.MentalLautstaerke + 5)),
            H(10, Tx("Sleep-Timer: Vorlesen endet von selbst", 13.5).Fuell(), new Schalter(() => Daten.MentalSleep, an => Daten.MentalStellen(sleep: an))),
            Daten.MentalSleep ? Stufe("Dauer ab Vorlesestart", $"{Daten.MentalSleepMinuten} min", () => Daten.MentalStellen(minuten: Daten.MentalSleepMinuten - (Daten.MentalSleepMinuten > 5 ? 5 : 1)), () => Daten.MentalStellen(minuten: Daten.MentalSleepMinuten + (Daten.MentalSleepMinuten >= 5 ? 5 : 1))) : null,
            Tx("Gilt auch am Handy.", 12, null, Farbe.Text3)), Farbe.Glas(0.03), 18, 18, 16, Farbe.Glas(0.09)).Rand(0, 0, 0, 16);
    }

    private UIElement NeuBlock(MentalReiter reiter)
    {
        void Anlegen()
        {
            var t = Entwurf("m:neu");
            if (t.Length > 0) Tu("mentalitaet_satz", new JSONObjekt { ["aktion"] = "anlegen", ["text"] = t, ["ziel_reiter"] = reiter.Name }, $"Gespeichert unter „{reiter.Name}“.", () => { Verwerfen("m:neu"); neuAuf = false; });
        }
        return Box(V(10, Feld("m:neu", "Neuer mentaler Satz", mehrzeilig: true, hoehe: 50), Reihe(Knopf("checkmark", "Speichern", Anlegen, true))), Farbe.Glas(0.03), 18, 16, 16, Farbe.Glas(0.09)).Rand(0, 0, 0, 16);
    }

    private UIElement Karte(MentalSatz s, int i, int n)
    {
        var aktiv = spieler.Laeuft && spieler.Aktiv?.SatzId == s.Id;
        var auf = offen == s.Id;
        FrameworkElement Pfeil(string symbol, string hilfe, int platz, bool geht)
        {
            var k = new RundKnopf(symbol, () => { var a = Args("position", s.Id); a["position"] = platz.ToString(); Tu("mentalitaet_satz", a, "Verschoben."); }, hilfe, groesse: 28) { IsEnabled = geht && !Daten.Arbeitet };
            k.Opacity = geht ? 1 : 0.25;
            return k;
        }
        var unten = Tx(s.Wiederholungen > 1 ? $"{s.Wiederholungen}× wiederholen" : "", 12, null, aktiv ? Farbe.Tuerkis : Farbe.Text3).Sichtbar(s.Wiederholungen > 1);
        var kopf = HOben(12, V(4, Tx(s.Text, 15.5, aktiv ? FontWeights.SemiBold : FontWeights.Medium, aktiv ? Farbe.Tuerkis : null), unten).Fuell(),
            n > 1 ? H(6, Pfeil("chevron.up", "Nach oben", i, i > 0), Pfeil("chevron.down", "Nach unten", i + 2, i < n - 1)) : null);
        var b = Box(V(14, kopf.Klick(() => { offen = auf ? "" : s.Id; Neu(); }), auf ? Bearbeiten(s) : null), Farbe.Glas(0.04), 18, 16, 14, aktiv ? Farbe.Mit(Farbe.Tuerkis, 0.6) : Farbe.Glas(0.09)).Rand(0, 0, 0, 10);
        if (aktiv) b.Background = Farbe.Mit(Farbe.Tuerkis, 0.08);
        return b;
    }

    private UIElement Bearbeiten(MentalSatz s)
    {
        var k = $"m:{s.Id}";
        FrameworkElement speichern = null!;
        void Zeig() => speichern.Sichtbar(Geaendert(k, s.Text) && Entwurf(k).Length > 0);
        speichern = Knopf("checkmark", "Speichern", () => { var a = Args("aendern", s.Id); a["text"] = Entwurf(k); Tu("mentalitaet_satz", a, "Gespeichert.", () => Verwerfen(k)); }, true);
        Zeig();
        void Oft(int w) { if (w is < 1 or > 10 || Daten.Arbeitet) return; var a = Args("wiederholungen", s.Id); a["wiederholungen"] = (long)w; Tu("mentalitaet_satz", a, $"Wird {w}× gelesen."); }
        var oft = H(10, Tx("Wiederholungen", 13.5), new RundKnopf("minus", () => Oft(s.Wiederholungen - 1), "Seltener", groesse: 30), Tx($"{s.Wiederholungen}×", 14, FontWeights.SemiBold), new RundKnopf("plus", () => Oft(s.Wiederholungen + 1), "Öfter", groesse: 30));
        var andere = Daten.MentalReiter.Where(r => r.Id != s.Reiter).ToList();
        UIElement Ziel(MentalReiter r, bool kopie) => Knopf(kopie ? "doc.on.doc" : "arrow.right", r.Name, () => { var a = Args(kopie ? "kopieren" : "verschieben", s.Id); a["ziel_reiter"] = r.Name; Tu("mentalitaet_satz", a, kopie ? $"Liegt jetzt auch unter „{r.Name}“." : $"Liegt jetzt unter „{r.Name}“."); });
        return V(12, Feld(k, "Satz", s.Text, true, 50, getippt: Zeig), oft,
            andere.Count > 0 ? V(6, Titelchen("Verschieben nach"), Reihe(andere.Select(r => Ziel(r, false)).ToArray())) : null,
            andere.Count > 0 ? V(6, Titelchen("Kopieren nach"), Reihe(andere.Select(r => Ziel(r, true)).ToArray())) : null,
            Reihe(speichern, Knopf("trash", "Löschen", () => Fragen("Satz löschen?", $"„{s.Text}“ wird endgültig gelöscht, auch am Handy.", "Löschen", () => Tu("mentalitaet_satz", Args("loeschen", s.Id), "Satz gelöscht.", () => { Verwerfen(k); offen = ""; })))));
    }
}
