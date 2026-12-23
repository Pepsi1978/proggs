using System.Globalization;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using static JarvisWindows.Ui;

namespace JarvisWindows;

/// <summary>Drucker-Skill (früher „CAD Skill“): Übersicht der Entwürfe und der vollständige Arbeitsablauf je Teil (Handy `ui/CadBildschirm.kt`). Am Rechner ein eigener
/// Bereich in der Leiste; Fotos kommen per „Bild auswählen …“ oder Ziehen statt Kamera und Galerie.</summary>
public sealed class CadBildschirm : Decorator
{
    private static readonly CultureInfo De = CultureInfo.GetCultureInfo("de-DE");
    private static readonly Brush Orange = new SolidColorBrush(Color.FromRgb(0xE0, 0x8A, 0x1E));
    private bool weg;
    private Entwurf? entwurf;
    private int? gewaehlt;
    private string? auswahl;
    private string nachricht = "";
    /// <summary>Blick der 3D-Ansicht je Entwurf: Zeichnen() baut alles neu, Drehung, Zoom, Maßanzeige und Auswahl bleiben.</summary>
    private readonly Dictionary<string, Blick> blicke = new();

    public CadBildschirm()
    {
        Loaded += (_, _) =>
        {
            weg = false;
            CadAnsicht.Gewechselt += Neu;
            CadAuswertung.Stand += VonAussen;
            DruckerHandy.Geaendert += HandyNeu;
            StartFotosUebernehmen();
            Neu();
        };
        Unloaded += (_, _) =>
        {
            weg = true;
            VollbildSchliessen();
            CadAnsicht.Gewechselt -= Neu;
            CadAuswertung.Stand -= VonAussen;
            DruckerHandy.Geaendert -= HandyNeu;
        };
        AllowDrop = true;
        Drop += Abgelegt;
    }

    private static string Zeit(long ms) => DateTimeOffset.FromUnixTimeMilliseconds(ms).ToLocalTime().ToString("dd.MM.yyyy HH:mm", De);
    private static long Jetzt() => DateTimeOffset.Now.ToUnixTimeMilliseconds();

    /// <summary>Ausdrücklich mitgebrachte Fotos (Plus-Menü der Eingabe): ein neuer Entwurf damit.</summary>
    private void StartFotosUebernehmen()
    {
        var start = CadAnsicht.StartFotos;
        if (start.Count == 0) return;
        CadAnsicht.StartFotos = new List<byte[]>();
        Starte(async () =>
        {
            var neu = await Task.Run(() =>
            {
                var e = CadSpeicher.Neu();
                var namen = start.Select(f => CadSpeicher.FotoUebernehmen(e.Id, f)).OfType<string>().ToList();
                e = e with { Fotos = namen };
                CadSpeicher.Speichern(e);
                return e;
            });
            CadAnsicht.Zeigen(neu.Id);
        });
    }

    private void VonAussen()
    {
        if (weg) return;
        // Erst ausstehende eigene Speicherungen abwarten: Sonst käme ein älterer Stand von der Platte zurück und die nächste Aktion schriebe ihn fest.
        Starte(async () =>
        {
            await CadSpeicher.Einreihen(() => { });
            if (weg) return;
            if (HandyId == null && CadAnsicht.EntwurfId is { } id) entwurf = await Task.Run(() => CadSpeicher.Laden(id));
            Zeichnen();
        });
    }

    /// <summary>Der neueste Stand in der Ansicht (Name tippen zeichnet nicht neu): Handler nehmen nie die Momentaufnahme vom Zeichnen.</summary>
    private Entwurf Akt(Entwurf basis) => entwurf is { } e && e.Id == basis.Id ? e : basis;

    private void Neu()
    {
        if (weg) return;
        gewaehlt = null;
        auswahl = null;
        nachricht = "";
        VollbildSchliessen();
        ergaenzung = "";
        sendeMeldung = null;
        if (HandyId is { } h) Starte(() => DruckerHandy.EinzelheitenLaden(h));
        else if (CadAnsicht.EntwurfId == null) Starte(() => DruckerHandy.Laden());
        entwurf = HandyId == null && CadAnsicht.EntwurfId is { } id ? CadSpeicher.Laden(id) : null;
        // Was Frank gerade ansieht, ist der aktuelle Entwurf für das Gespräch („A ist 42 Millimeter“).
        if (entwurf != null) CadSitzung.SetzeAktuell(entwurf.Id);
        Zeichnen();
    }

    private void VollbildSchliessen()
    {
        foreach (var b in blicke.Values) b.VollbildZu?.Invoke();
    }

    private void Zeichnen()
    {
        if (weg) return;
        var scroller = Child as Scroller;
        var offset = scroller?.Sv.VerticalOffset ?? 0;
        var inhalt = CadAnsicht.EntwurfId == null ? Uebersicht() : HandyId is { } h ? HandyAnsicht(h) : entwurf == null ? Fehlt() : Bearbeiten(entwurf);
        var neu = new Scroller(new Border { Child = inhalt, MaxWidth = 1000, Padding = new Thickness(36, 24, 36, 60), HorizontalAlignment = HorizontalAlignment.Stretch }, indikator: true);
        Child = neu;
        // Dieselbe Ansicht neu gezeichnet (auch die Übersicht, etwa „wird geöffnet …“ an einem Projekt weiter unten): Die Stelle bleibt.
        var ansicht = CadAnsicht.EntwurfId ?? "";
        if (scroller != null && ansicht == gezeichnet) Spaeter(() => neu.Sv.ScrollToVerticalOffset(offset), System.Windows.Threading.DispatcherPriority.Loaded);
        gezeichnet = ansicht;
    }
    /// <summary>Zuletzt gezeichnete Ansicht: Entwurf-ID, leer = Übersicht.</summary>
    private string? gezeichnet;

    private static UIElement Kopf(string titel, string? unter, Action? zurueck)
    {
        var text = V(2, Tx(titel, 24, FontWeights.Bold, Farbe.Text, zeilen: 1), unter == null ? null : Tx(unter, 13, null, Farbe.Text2, zeilen: 2));
        if (zurueck == null) return text;
        var pfeil = new Border { Width = 40, Height = 40, Background = Farbe.Klar, Child = Sym.Bild("chevron.left", 18, Farbe.Text) }.Klick(zurueck).Hilfe("Zurück");
        return H(8, pfeil, text);
    }

    private UIElement Fehlt() => V(12, Kopf("Drucker-Skill", null, CadAnsicht.Uebersicht), Tx("Dieser Entwurf ist nicht mehr da.", 14, null, Farbe.Text2));

    private UIElement Uebersicht()
    {
        var v = V(12,
            Kopf("Drucker-Skill", "Alle Teile vom Handy und Tablet, dazu eigene Entwürfe am Rechner", null));
        HandyListe(v);
        foreach (var x in new UIElement[]
        {
            Tx("Am Rechner entwerfen", 18, FontWeights.Bold, Farbe.Text),
            Tx("Fotografiere ein einfaches Teil (Kappe, Abstandshalter, Hülse, Lochplatte) aus mehreren Richtungen oder beschreibe eine Objektidee. GPT-6.3 Astra schlägt Form und Messstellen vor; " +
               "du misst oder legst die Buchstaben-Maße in mm fest. Deine Werte sind verbindlich, Schätzungen und Vorschläge bleiben gekennzeichnet. Im Gespräch: „Mach mit dem Drucker-Skill …“, „A ist 42 Millimeter“.", 14, null, Farbe.Text2),
            new KapselKnopf("plus", "Neues Teil", () => Starte(async () => { var e = await Task.Run(CadSpeicher.Neu); CadAnsicht.Zeigen(e.Id); })),
        }) v.Children.Add(x);
        foreach (var e in CadSpeicher.Alle())
        {
            var pr = CadGeometrie.Pruefen(e);
            var stand = e.Bauplan == null ? $"{e.Fotos.Count} Foto(s), noch nicht ausgewertet"
                : pr.Widersprueche.Count > 0 ? "Widerspruch in den Maßen"
                : pr.Exportbereit ? $"Alle Maße gemessen · {e.Versionen.Count} Version(en)"
                : "Noch zu messen: " + string.Join(", ", pr.Ungemessen);
            var zeile = H(12, FotoKachel(e.Fotos.Count > 0 ? CadSpeicher.Foto(e.Id, e.Fotos[0]) : null, 64),
                V(2, Tx(e.Name, 17, FontWeights.SemiBold, Farbe.Text), Tx(stand, 13, null, pr.Exportbereit ? Farbe.Gruen : Farbe.Text2), Tx(Zeit(e.Geaendert), 12, null, Farbe.Text3)).Fuell(),
                CadAuswertung.Laeuft.ContainsKey(e.Id) ? Tx("läuft …", 12, null, Farbe.Haupt) : null);
            var id = e.Id;
            v.Children.Add(new GlasKarte(zeile, 18, 12).Klick(() => CadAnsicht.Zeigen(id)));
        }
        // Projekte, die schon oben bei den Teilen vom Handy stehen, nicht doppelt zeigen.
        // Ohne Modell am Handy (etwa über 40 MB) hat das Teil oben keinen Knopf: Dann bleibt das Projekt hier zum Öffnen.
        var oben = DruckerHandy.Teile.Where(t => t.Modell).Select(t => t.Id).ToHashSet();
        var projekte = CadProjekte.Alle().Where(p => !oben.Contains(p.DruckerId)).ToList();
        if (projekte.Count > 0)
        {
            v.Children.Add(Tx("Nur auf diesem Rechner", 18, FontWeights.Bold, Farbe.Text));
            v.Children.Add(Tx("Klick öffnet die Maß-Seite im Browser: Modell ansehen, Maße eintragen, an PrusaSlicer senden. Sie gleicht sich mit dem Drucker-Skill im Handy ab.", 13, null, Farbe.Text2));
            foreach (var p in projekte.Take(alleProjekte ? int.MaxValue : 12)) v.Children.Add(ProjektZeile(p));
            if (!alleProjekte && projekte.Count > 12) v.Children.Add(new KapselKnopf("chevron.down", $"Alle {projekte.Count} zeigen", () => { alleProjekte = true; Zeichnen(); }));
        }
        return v;
    }

    // ---- Teile vom Handy und Tablet

    private static string? HandyId => CadAnsicht.EntwurfId is { } id && id.StartsWith(DruckerHandy.Vorsilbe, StringComparison.Ordinal) ? id[DruckerHandy.Vorsilbe.Length..] : null;
    private string ergaenzung = "";
    private (bool Ok, string Text)? sendeMeldung;
    private bool sendet;

    /// <summary>Neues vom Handy (Liste, Bild, Einzelheiten): neu zeichnen, aber nie, während Frank gerade tippt.</summary>
    private void HandyNeu()
    {
        if (weg || (CadAnsicht.EntwurfId != null && HandyId == null)) return;
        if (Keyboard.FocusedElement is TextBox t && IsAncestorOf(t)) { t.LostKeyboardFocus -= NachTippen; t.LostKeyboardFocus += NachTippen; return; }
        Zeichnen();
    }
    private void NachTippen(object s, KeyboardFocusChangedEventArgs e) { ((TextBox)s).LostKeyboardFocus -= NachTippen; Spaeter(() => { if (!weg) Zeichnen(); }, System.Windows.Threading.DispatcherPriority.Background); }

    private void HandyListe(System.Windows.Controls.Panel v)
    {
        v.Children.Add(H(8, Tx("Vom Handy und Tablet", 18, FontWeights.Bold, Farbe.Text), DruckerHandy.Laedt ? new Spinner(16) : null, Spacer(),
            new RundKnopf("arrow.clockwise", () => Starte(() => DruckerHandy.Laden(erzwingen: true)), hilfe: "Neu vom Handy laden", groesse: 28)));
        if (DruckerHandy.Meldung.Length > 0) v.Children.Add(Tx(DruckerHandy.Meldung, 13, null, Orange));
        if (DruckerHandy.Teile.Count == 0) v.Children.Add(Tx(DruckerHandy.Laedt ? "Teile werden geladen …" : "Noch keine Teile im Drucker-Skill am Handy.", 13, null, Farbe.Text2));
        foreach (var t in DruckerHandy.Teile)
        {
            var id = t.Id;
            var zeile = H(12, FotoKachel(DruckerHandy.Bild(id, t.Bild), 72),
                V(2, Tx(t.Name, 17, FontWeights.SemiBold, Farbe.Text), Tx(t.Stand, 13, null, Farbe.Text2),
                    Tx(Zeit(t.Geaendert) + (t.Geraet.Length > 0 ? " · " + t.Geraet : ""), 12, null, Farbe.Text3)).Fuell(),
                t.Modell ? ArtefaktKnopf(id) : null);
            v.Children.Add(new GlasKarte(zeile, 18, 12).Klick(() => CadAnsicht.Zeigen(DruckerHandy.Vorsilbe + id)));
        }
    }

    private FrameworkElement ArtefaktKnopf(string id) => startet == id ? H(8, new Spinner(16), Tx("Artefakt wird geöffnet …", 13, null, Farbe.Haupt))
        : new KapselKnopf("arrow.up.forward.app", "Artefakt öffnen", () => ArtefaktStarten(id), hervorgehoben: true);

    private void ArtefaktStarten(string id) => Starte(async () =>
    {
        if (startet != null) return;
        startet = id;
        Zeichnen();
        string? grund;
        try { grund = await Task.Run(() => DruckerHandy.ArtefaktOeffnen(id)); }
        finally { startet = null; if (!weg) Zeichnen(); }
        if (grund != null && !weg) Dialog.Zeige("Artefakt", grund, new DialogKnopf("OK"));
    });

    /// <summary>Ein Teil vom Handy: Artefakt öffnen, Fotos und Beschreibungen ansehen, Ergänzung oder alles noch einmal an den CAD Skill schicken.</summary>
    private UIElement HandyAnsicht(string id)
    {
        if (DruckerHandy.Teil(id) is not { } t) return Fehlt();
        var d = DruckerHandy.Einzelheiten(id);
        var v = V(14, Kopf(t.Name, t.Stand, CadAnsicht.Uebersicht));
        var foto = FotoKachel(DruckerHandy.Bild(id, t.Bild), 150);
        v.Children.Add(Abschnitt("Artefakt", H(16, foto, V(10,
            t.Modell ? H(0, ArtefaktKnopf(id), Spacer()) : null,
            Tx(t.Modell ? "Dieselbe Seite wie bisher: Modell drehen, Maße eintragen, an PrusaSlicer senden. Sie liegt auf deinem Server und geht auch Tage später auf jedem Rechner, am Handy und am Tablet auf, immer mit der neuesten Form."
                : t.Abgeschickt ? "Der CAD Skill hat das Teil noch nicht zurückgeschickt. Danach lässt sich hier das Artefakt öffnen." : "Noch nicht abgeschickt. Danach lässt sich hier das Artefakt öffnen.", 13, null, Farbe.Text2),
            t.Modell && t.Artefakt.Length == 0 ? Tx("Noch nicht auf dem Server: Öffne einmal den Drucker-Skill in Jarvis auf dem Rechner, auf dem das Teil entstanden ist.", 13, null, Orange) : null).Fuell())));
        if (d?.Objekte("druck") is { Count: > 0 } druck)
            v.Children.Add(Abschnitt("Druck", druck.Select(x => (UIElement?)H(8, new Border { Width = 130, Child = Tx(x.Text("name") ?? "", 14, null, Farbe.Text2) }, Tx(x.Text("wert") ?? "", 14, FontWeights.SemiBold, Farbe.Text))).ToArray()));
        if (d?.Texte("foto_namen") is { Count: > 0 } namen)
        {
            var fotos = H(8);
            foreach (var n in namen) fotos.Children.Add(FotoKachel(DruckerHandy.Bild(id, n, n), 110));
            v.Children.Add(Abschnitt($"Fotos ({namen.Count})", new Scroller(fotos, waagerecht: true)));
        }
        if (d?.Objekte("beschreibungen") is { Count: > 0 } texte)
            v.Children.Add(Abschnitt("Beschreibung", texte.Select(x => (UIElement?)Tx((x.Text("zeit") is { } z ? z + ": " : "Noch nicht abgeschickt: ") + (x.Text("text") ?? ""), 14, null, Farbe.Text)).ToArray()));

        var feld = new TextFeld("Was soll anders werden? Die Ergänzung wird mit eingearbeitet …", 14, mehrzeilig: true, text: ergaenzung, schreiben: s => ergaenzung = s);
        feld.Box.MinLines = 3;
        v.Children.Add(Abschnitt(t.Abgeschickt ? "Ergänzung" : "Abschicken", Box(feld, Farbe.Glas(0.06), 14, 14, 10),
            sendet ? H(8, new Spinner(16), Tx("Wird über das Handy abgeschickt …", 13, null, Farbe.Text2))
                : H(8, new KapselKnopf("arrow.up", t.Abgeschickt ? "Ergänzung an den CAD Skill abschicken" : "An den CAD Skill abschicken", () => HandyAbschicken(id, false), hervorgehoben: true),
                    t.Abgeschickt ? new KapselKnopf("arrow.clockwise", "Alles neu einlesen und abschicken", () => Dialog.Zeige("Alles neu einlesen?",
                        $"Alle {t.Fotos} Fotos und alle Beschreibungen von „{t.Name}“ gehen noch einmal an den CAD Skill. Er konstruiert das Teil von Grund auf neu; die neue Form ersetzt die alte. Deine gemessenen Maße gelten weiter.",
                        new DialogKnopf("Neu einlesen", () => HandyAbschicken(id, true)), new DialogKnopf("Abbrechen", Abbruch: true))) : null, Spacer()),
            sendeMeldung is { } m ? Tx(m.Text, 13, null, m.Ok ? Farbe.Gruen : Farbe.Rot) : null,
            Tx("Die geänderte Form ersetzt danach die bisherige, hier und am Handy. Neue Fotos machst du am Handy im selben Teil.", 12, null, Farbe.Text3)));
        return v;
    }

    private void HandyAbschicken(string id, bool neu, bool trotzdem = false, string rechner = "") => Starte(async () =>
    {
        if (sendet) return;
        var text = ergaenzung;
        sendet = true; sendeMeldung = null;
        Zeichnen();
        (bool Ok, string Text, bool SitzungLaeuft, List<(string Kennung, string Titel)> Wahl) e;
        try { e = await DruckerHandy.Abschicken(id, text, neu, trotzdem, rechner); }
        finally { sendet = false; }
        if (HandyId != id) return;
        if (e.Wahl.Count > 0)
        {
            if (!weg) Zeichnen();
            Dialog.Zeige("An welchen Rechner?", "Diese Rechner sind gerade online. Der gewählte konstruiert das Teil und öffnet dort die Maß-Seite.",
                e.Wahl.Select(r => new DialogKnopf(r.Titel, () => HandyAbschicken(id, neu, trotzdem, r.Kennung))).Append(new DialogKnopf("Abbrechen", Abbruch: true)).ToArray());
            return;
        }
        if (e.SitzungLaeuft)
        {
            if (!weg) Zeichnen();
            Dialog.Zeige("Es läuft noch eine Sitzung", "An diesem Teil arbeitet gerade noch eine Sitzung, oder sie wartet auf deine Antwort. Zwei zugleich überschreiben sich gegenseitig. Lass sie besser erst fertig werden.",
                new DialogKnopf(neu ? "Trotzdem neu einlesen" : "Trotzdem abschicken", () => HandyAbschicken(id, neu, trotzdem: true, rechner)), new DialogKnopf("Abbrechen", Abbruch: true));
            return;
        }
        sendeMeldung = (e.Ok, e.Text);
        if (e.Ok && ergaenzung == text) ergaenzung = "";
        if (!weg) Zeichnen();
    });

    private bool alleProjekte;
    /// <summary>Projekt, dessen Maß-Seite gerade startet (der erste Abgleich mit dem Handy kann einige Sekunden dauern).</summary>
    private string? startet;

    private UIElement ProjektZeile(CadProjekt p)
    {
        var bild = p.Bild(128);
        FrameworkElement kachel = bild == null ? FotoKachel(null, 64)
            : new Border { Width = 64, Height = 64, CornerRadius = new CornerRadius(12), Background = new ImageBrush(bild) { Stretch = Stretch.UniformToFill } };
        var unter = p.Material.Length > 0 ? p.Material : "Druckeinstellungen noch nicht gewählt";
        var zeile = H(12, kachel,
            V(2, Tx(p.Name, 17, FontWeights.SemiBold, Farbe.Text), Tx(unter, 13, null, Farbe.Text2), Tx(p.Geaendert.ToString("dd.MM.yyyy HH:mm", De), 12, null, Farbe.Text3)).Fuell(),
            startet == p.Ordner ? Tx("wird geöffnet …", 12, null, Farbe.Haupt) : null);
        return new GlasKarte(zeile, 18, 12).Klick(() => Starte(async () =>
        {
            if (startet != null) return;
            startet = p.Ordner;
            Zeichnen();
            string? grund;
            try { grund = await Task.Run(() => CadProjekte.SeiteOeffnen(p)); }
            finally { startet = null; if (!weg) Zeichnen(); }
            if (grund != null && !weg) Dialog.Zeige("Maß-Seite", grund, new DialogKnopf("OK"));
        }));
    }

    private static FrameworkElement FotoKachel(string? datei, double groesse)
    {
        var platz = new Border { Width = groesse, Height = groesse, CornerRadius = new CornerRadius(12), Background = Farbe.Glas(0.08), ClipToBounds = true };
        BitmapSource? bild = null;
        try { if (datei != null && File.Exists(datei)) bild = BildHelfer.Bild(File.ReadAllBytes(datei), (int)(groesse * 2)); } catch { }
        if (bild != null)
        {
            platz.Child = new Image { Source = bild, Stretch = Stretch.UniformToFill };
            platz.Clip = new RectangleGeometry(new Rect(0, 0, groesse, groesse), 12, 12);
        }
        else platz.Child = Sym.Bild("square.stack.3d.up.fill", groesse / 3, Farbe.Text3);
        return platz;
    }

    private static Border Abschnitt(string titel, params UIElement?[] inhalt)
        => new GlasKarte(V(8, new UIElement?[] { Tx(titel, 16, FontWeights.Bold, Farbe.Text) }.Concat(inhalt).ToArray()), 18, 14);

    private void Aendern(Entwurf neu)
    {
        var n = neu with { Geaendert = Jetzt() };
        entwurf = n;
        _ = CadSpeicher.SpeichernSpaeter(n);
        Zeichnen();
    }

    private async void FotosHinzufuegen(IEnumerable<string> pfade)
    {
        if (entwurf == null) return;
        var id = entwurf.Id;
        var liste = pfade.ToList();
        var namen = await Task.Run(() => liste.Select(p => { try { return CadSpeicher.FotoUebernehmen(id, File.ReadAllBytes(p)); } catch { return null; } }).OfType<string>().ToList());
        var neu = await CadSpeicher.Aendern(id, akt => akt with { Fotos = akt.Fotos.Concat(namen).ToList(), Geaendert = Jetzt() });
        if (neu == null || weg || CadAnsicht.EntwurfId != id) return;
        entwurf = neu;
        Zeichnen();
        if (namen.Count < liste.Count) Dialog.Zeige("Fotos", "Nicht jedes Foto ließ sich übernehmen.", new DialogKnopf("OK"));
    }

    private void Abgelegt(object sender, DragEventArgs e)
    {
        // Solange ein Entwurf offen ist, gehen gezogene Fotos in den Entwurf (nicht in den Chat).
        if (entwurf == null || gewaehlt != null) return;
        if (e.Data.GetData(DataFormats.FileDrop) is string[] { Length: > 0 } dateien) { e.Handled = true; FotosHinzufuegen(dateien); }
    }

    private UIElement Bearbeiten(Entwurf basis)
    {
        var version = gewaehlt is { } nr ? basis.Versionen.FirstOrDefault(v => v.Nr == nr) : null;
        var angezeigt = version != null ? basis.MitVersion(version) : basis;
        var bearbeitbar = version == null;
        var pruefung = CadGeometrie.Pruefen(angezeigt);
        var geo = CadGeometrie.Geometrie(angezeigt);
        var ansichten = geo != null ? CadGeometrie.Ansichten(geo) : new List<Ansicht>();
        var v = V(14, Kopf(basis.Name, "Drucker-Skill · " + (basis.AusIdee ? "Entwurf aus Idee · " : "") + "Maße in mm", CadAnsicht.Uebersicht));

        // ---- Name und Fotos
        if (bearbeitbar) v.Children.Add(Box(new TextFeld("Name des Teils", 15, text: basis.Name, schreiben: t => { if (entwurf != null && t != entwurf.Name) { entwurf = entwurf with { Name = t.Length > 60 ? t[..60] : t, Geaendert = Jetzt() }; var n = entwurf; _ = CadSpeicher.SpeichernSpaeter(n); } }), Farbe.Glas(0.06), 14, 14, 10));
        var fotos = H(8);
        foreach (var n in basis.Fotos)
        {
            var kachel = new Grid();
            kachel.Children.Add(FotoKachel(CadSpeicher.Foto(basis.Id, n), 96));
            if (bearbeitbar)
            {
                var name = n;
                var x = new Border
                {
                    Width = 26, Height = 26, CornerRadius = new CornerRadius(13), Background = new SolidColorBrush(Color.FromArgb(0xAA, 0, 0, 0)), Margin = new Thickness(4),
                    HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Top, Child = Sym.Bild("xmark", 11, Farbe.Weiss),
                }.Klick(() =>
                {
                    var akt = Akt(basis);
                    Aendern(akt with { Fotos = akt.Fotos.Where(f => f != name).ToList() });
                    Task.Run(() => { try { File.Delete(CadSpeicher.Foto(basis.Id, name)); } catch { } });
                }).Hilfe("Foto entfernen");
                kachel.Children.Add(x);
            }
            fotos.Children.Add(kachel);
        }
        v.Children.Add(Abschnitt($"Fotos ({basis.Fotos.Count})",
            basis.Fotos.Count > 0 ? new Scroller(fotos, waagerecht: true) : null,
            bearbeitbar ? H(8, new KapselKnopf("photo", "Fotos auswählen …", FotosWaehlen), new KapselKnopf("photo", "Bildschirmfoto", () => Starte(async () =>
            {
                if (await Task.Run(EingabeBlase.BildschirmfotoDaten) is { } b && entwurf != null)
                {
                    var tmp = Path.Combine(Path.GetTempPath(), $"jarvis-cad-{Guid.NewGuid():N}.jpg");
                    await File.WriteAllBytesAsync(tmp, b);
                    FotosHinzufuegen(new[] { tmp });
                    _ = Task.Delay(30_000).ContinueWith(_ => { try { File.Delete(tmp); } catch { } });
                }
            })), Spacer()) : null,
            Tx("Mehrere Blickwinkel: schräg von oben, seitlich, von unten. Ein Lineal oder eine Münze daneben hilft beim Schätzen. Fotos lassen sich auch hierher ziehen.", 12, null, Farbe.Text3)));

        // ---- Astra
        if (bearbeitbar)
        {
            var teile = new List<UIElement?>();
            if (CadAuswertung.Laeuft.TryGetValue(basis.Id, out var start))
            {
                var t = Tx("", 14, null, Farbe.Text);
                void Uhr() => t.Text = (basis.Fotos.Count == 0 ? "Astra entwirft das Teil … " : $"Astra wertet {basis.Fotos.Count} Foto(s) aus … ") + $"{(int)(DateTime.Now - start).TotalSeconds} s";
                Uhr();
                Takt.Binde(t, () => 1.0, _ => Uhr());
                teile.Add(t);
            }
            else
            {
                var platz = basis.Fragen.Count > 0 ? "Antwort auf Astras Fragen"
                    : basis.Fotos.Count == 0 && basis.Bauplan == null ? "Objektidee beschreiben (ohne Fotos) …" : "Optional: Hinweis an Astra";
                var feld = new TextFeld(platz, 14, mehrzeilig: true, text: nachricht, schreiben: s => nachricht = s);
                feld.Box.MinLines = 2;
                teile.Add(Box(feld, Farbe.Glas(0.06), 14, 14, 10));
                var titel = basis.Bauplan == null ? (basis.Fotos.Count == 0 ? "Entwurf mit Astra beginnen" : "Fotos mit Astra auswerten") : "Erneut mit Astra auswerten";
                teile.Add(new KapselKnopf("sparkles", titel, () => AstraStarten(basis), hervorgehoben: true));
                if (basis.Fotos.Count == 0 && basis.Idee.Trim().Length == 0) teile.Add(Tx("Fotos hinzufügen oder die Objektidee beschreiben.", 12, null, Farbe.Text3));
            }
            if (CadAuswertung.Fehler.TryGetValue(basis.Id, out var f)) teile.Add(Tx(f, 13, null, Farbe.Rot));
            if (basis.Erkannt.Trim().Length > 0) teile.Add(Tx(basis.Erkannt, 14, null, Farbe.Text));
            if (basis.NichtAbbildbar.Trim().Length > 0) teile.Add(Tx("Nicht abbildbar: " + basis.NichtAbbildbar, 14, null, Farbe.Rot));
            foreach (var q in basis.Fragen) teile.Add(Tx((q.Art == "foto" ? "📷 " : q.Art == "mass" ? "📏 " : "❓ ") + q.Text, 14, null, Orange));
            v.Children.Add(Abschnitt("Auswertung mit GPT-6.3 Astra", teile.ToArray()));
        }

        // ---- Versionen
        if (basis.Versionen.Count > 0 || basis.Bauplan != null)
        {
            var chips = H(8);
            var gleich = basis.LetzteVersionGleich();
            chips.Children.Add(Chip(gleich != null ? $"Arbeitsstand (= V{gleich.Nr})" : "Arbeitsstand", gewaehlt == null, () => { gewaehlt = null; Zeichnen(); }));
            foreach (var ver in basis.Versionen.Reverse())
            {
                var vnr = ver.Nr;
                chips.Children.Add(Chip("V" + vnr, gewaehlt == vnr, () => { gewaehlt = vnr; Zeichnen(); }));
            }
            var teile = new List<UIElement?> { new Scroller(chips, waagerecht: true) };
            if (version != null)
            {
                teile.Add(Tx($"Version {version.Nr} vom {Zeit(version.Zeit)} ({version.Anlass}) – nur ansehen. Übergabe und Export nehmen genau diese Version.", 13, null, Farbe.Text2));
                teile.Add(H(0, new KapselKnopf("arrow.uturn.backward", "Als Arbeitsstand übernehmen", () =>
                {
                    // Der bisherige Arbeitsstand geht nicht verloren: vorher als Version sichern, falls er sich unterscheidet.
                    var gesichert = Akt(basis).VersionSichern($"vor Rückgriff auf V{version.Nr}").Entwurf;
                    gewaehlt = null;
                    Aendern(gesichert with { Bauplan = version.Bauplan, Masse = version.Masse, Annahmen = version.Annahmen });
                }), Spacer()));
            }
            else if (basis.Bauplan != null && gleich == null)
                teile.Add(H(0, new KapselKnopf("square.and.arrow.down", "Als Version sichern", () => Aendern(Akt(basis).VersionSichern("von Hand gesichert").Entwurf)), Spacer()));
            v.Children.Add(Abschnitt("Version", teile.ToArray()));
        }

        // ---- Prüfung
        if (angezeigt.Bauplan != null)
        {
            var teile = new List<UIElement?>();
            foreach (var w in pruefung.Widersprueche) teile.Add(Tx("⚠ " + w.Text, 14, null, Farbe.Rot));
            if (angezeigt.Bauplan is Bauplan.Freiform) teile.Add(Tx(CadFreiform.FREIFORM_HINWEIS, 13, null, Orange));
            if (pruefung.Ungemessen.Count > 0)
                teile.Add(Tx((angezeigt.AusIdee ? "Noch festzulegen: " : "Noch zu messen: ") + string.Join(", ", pruefung.Ungemessen) + ". STEP, 3MF und STL gibt es erst, wenn alle feststehen.", 14, null, Orange));
            if (pruefung.Fehlend.Count > 0)
                teile.Add(Tx($"Ohne Wert (Vorschau mit Platzhalter {CadModell.Mm(CadGeometrie.PLATZHALTER)} mm): " + string.Join(", ", pruefung.Fehlend), 13, null, Farbe.Rot));
            if (pruefung.Exportbereit) teile.Add(Tx(angezeigt.AusIdee ? "Alle Maße festgelegt und widerspruchsfrei." : "Alle Maße gemessen und widerspruchsfrei.", 14, null, Farbe.Gruen));
            foreach (var an in angezeigt.Annahmen) teile.Add(Tx("Annahme: " + an, 13, null, Farbe.Text2));
            v.Children.Add(Abschnitt("Prüfung", teile.ToArray()));
        }

        // ---- Ansichten
        if (ansichten.Count > 0)
        {
            v.Children.Add(Tx("Ansichten – Buchstaben anklicken, um das Maß zu wählen", 13, null, Farbe.Text2));
            var raster = new UniformGrid2(2);
            foreach (var a in ansichten) raster.Add(new AnsichtBild(a, angezeigt, auswahl, b => { auswahl = b; Zeichnen(); }) { Height = 340, Margin = new Thickness(0, 0, 10, 10) });
            v.Children.Add(raster.Element);
        }

        // ---- Maße
        if (angezeigt.Bauplan != null)
        {
            var benutzt = angezeigt.Benutzt;
            var teile = new List<UIElement?>();
            foreach (var m in angezeigt.Masse.Where(m => benutzt.Contains(m.Buchstabe))) teile.Add(MassZeile(m, angezeigt.WertWort(m), auswahl == m.Buchstabe, bearbeitbar, basis));
            foreach (var m in angezeigt.Masse.Where(m => !benutzt.Contains(m.Buchstabe)))
                teile.Add(Tx($"{m.Buchstabe} ({m.Name}): {(m.Wert is { } w ? CadModell.Mm(w) + " mm" : "-")} – im aktuellen Bauplan nicht mehr verwendet", 12, null, Farbe.Text3));
            v.Children.Add(Abschnitt("Maße (mm)", teile.ToArray()));
        }

        // ---- 3D-Ansicht
        if (geo != null)
        {
            if (!blicke.TryGetValue(basis.Id, out var blick)) blicke[basis.Id] = blick = new Blick();
            // Ein offenes Vollbild zeigt denselben, neuesten Stand.
            if (blick.Vollbild) blick.VollbildNeu?.Invoke(angezeigt, geo);
            var modell = new CadModell3D(angezeigt, geo, blick) { Height = 460 };
            var hinweis = "Ziehen dreht frei in alle Richtungen, Mausrad oder Plus/Minus zoomen, Pfeiltasten und Steuerkreuz drehen in 15°-Schritten." +
                (angezeigt.Bauplan is Bauplan.Freiform ? " „Draht“ zeigt die Rundungen als Linien, „1:1“ die echte Größe." : " Loch, Bohrung oder Außenstufe anklicken, um sie für eine Passprobe zu wählen.") +
                (pruefung.Fehlend.Count > 0 ? " Schematisch: Platzhalter für " + string.Join(", ", pruefung.Fehlend) + "."
                 : pruefung.Ungemessen.Count > 0 ? " Mit Schätzungen für " + string.Join(", ", pruefung.Ungemessen) + "." : "");
            v.Children.Add(Abschnitt("3D-Ansicht", modell, Tx(hinweis, 12, null, Farbe.Text3)));
        }
        else if (blicke.TryGetValue(basis.Id, out var ohne)) ohne.VollbildZu?.Invoke();

        // ---- Übergabe und Export
        if (angezeigt.Bauplan != null)
        {
            v.Children.Add(Abschnitt("Übergabe und Export",
                Tx(version != null ? $"Gilt für Version {version.Nr}." : "Der Arbeitsstand wird dabei als Version gesichert (falls geändert); übergeben wird genau diese Version.", 13, null, Farbe.Text2),
                H(8, new KapselKnopf("chevron.left.forwardslash.chevron.right", "An JARVIS-Programmierer", () => Uebergabe("programmierer", basis, version), hervorgehoben: true),
                    new KapselKnopf("square.stack.3d.up.fill", "In CAD öffnen / an CAD übergeben", () => Uebergabe("cad", basis, version)),
                    new KapselKnopf("square.and.arrow.down", "Exportieren (Ablage)", () => Uebergabe("export", basis, version)), Spacer())));
        }

        v.Children.Add(H(0, new KapselKnopf("trash", "Entwurf löschen", () => Dialog.Zeige("Entwurf löschen?", $"„{basis.Name}“ mit Fotos, Maßen und allen Versionen wird gelöscht. Dateien in der Ablage bleiben.",
            new DialogKnopf("Löschen", () =>
            {
                var id = basis.Id;
                CadAuswertung.Laeuft.TryRemove(id, out _);
                Task.Run(() => { CadSpeicher.Loeschen(id); CadAuswertung.Geaendert(); });
                CadAnsicht.Uebersicht();
            }, Destruktiv: true), new DialogKnopf("Abbrechen", Abbruch: true))), Spacer()));
        return v;
    }

    private void FotosWaehlen()
    {
        var d = new Microsoft.Win32.OpenFileDialog { Multiselect = true, Filter = "Bilder|*.png;*.jpg;*.jpeg;*.gif;*.bmp;*.webp;*.heic;*.tif;*.tiff|Alle Dateien|*.*" };
        if (d.ShowDialog() == true) FotosHinzufuegen(d.FileNames);
    }

    private void AstraStarten(Entwurf basis)
    {
        // Entwerfen im Drucker-Skill nur mit GPT-6.3 Astra: Modellwahl umstellen (Hinweis im Chat); ohne ChatGPT-Anmeldung nichts starten.
        Starte(async () =>
        {
            if (basis.Fotos.Count == 0 && basis.Idee.Trim().Length == 0 && nachricht.Trim().Length == 0) return;
            if (!await AppSteuerung.Shared.AstraFuerCad()) return;
            var text = nachricht.Trim();
            nachricht = "";
            var id = basis.Id;
            // Ohne Fotos begonnen: Die erste Beschreibung ist die Objektidee, alle Zahlen bleiben Vorschläge.
            if (entwurf != null && entwurf.Fotos.Count == 0 && entwurf.Idee.Trim().Length == 0 && text.Length > 0)
            {
                var neu = entwurf with { AusIdee = true, Idee = text, Geaendert = Jetzt() };
                entwurf = neu;
                await CadSpeicher.SpeichernSpaeter(neu);
            }
            var lauf = CadAuswertung.Starten(id, text);
            Zeichnen();
            var (_, fehler) = await lauf;
            // Scheitert die Auswertung, kommt Franks Text ins Feld zurück (sonst wäre seine Antwort verloren).
            if (fehler != null && nachricht.Trim().Length == 0 && CadAnsicht.EntwurfId == id) { nachricht = text; Zeichnen(); }
        });
    }

    private static Border Chip(string text, bool aktiv, Action aktion)
        => new Border
        {
            CornerRadius = new CornerRadius(16), Background = aktiv ? Farbe.Haupt : Farbe.Glas(0.08), Padding = new Thickness(14, 8, 14, 8),
            Child = Tx(text, 14, FontWeights.SemiBold, aktiv ? Farbe.Schwarz : Farbe.Text),
        }.Klick(aktion);

    private UIElement MassZeile(Mass m, string wertWort, bool istGewaehlt, bool bearbeitbar, Entwurf basis)
    {
        var farbe = new SolidColorBrush(CadFlaecheWpf.Farbe(ZeichnungMaler.Farbe(m.Status)));
        var kreis = new Border
        {
            Width = 40, Height = 40, CornerRadius = new CornerRadius(20), Background = istGewaehlt ? new SolidColorBrush(CadFlaecheWpf.Farbe(ZeichnungMaler.AUSWAHL)) : farbe,
            Child = new TextBlock { Text = m.Buchstabe, FontSize = 18, FontWeight = FontWeights.Bold, Foreground = Farbe.Weiss, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center },
        };
        var stand = m.Status switch
        {
            MassStatus.Gemessen => wertWort + (m.Schaetzung is { } s && !m.Festgelegt ? " · " + (m.Schaetzart == Schaetzart.Vorschlag ? "Vorschlag" : "Foto-Schätzung") + $" ≈ {CadModell.Mm(s)}" : ""),
            MassStatus.Geschaetzt => $"≈ {CadModell.Mm(m.Schaetzung!.Value)} mm, {m.Schaetzart.Titel}, nicht gemessen – " + (m.Schaetzart == Schaetzart.Vorschlag ? "bitte festlegen" : "bitte messen"),
            _ => "offen – bitte " + (wertWort == "festgelegt" ? "festlegen" : "messen"),
        };
        var text = V(1, Tx(m.Name, 15, FontWeights.SemiBold, Farbe.Text), m.Messhinweis.Trim().Length > 0 ? Tx(m.Messhinweis, 12, null, Farbe.Text2) : null, Tx(stand, 12, null, farbe)).Fuell();
        UIElement rechts;
        if (bearbeitbar)
        {
            var rahmen = new Border { Width = 96, CornerRadius = new CornerRadius(14), Background = Farbe.Glas(0.06), Padding = new Thickness(10, 6, 10, 6), BorderThickness = new Thickness(1), BorderBrush = Farbe.Klar };
            var feld = new TextFeld("mm", 15, text: m.Wert is { } w ? CadModell.Mm(w) : "");
            feld.Box.LostKeyboardFocus += (_, _) => Uebernehmen();
            feld.Box.KeyDown += (_, e) => { if (e.Key == Key.Return) Uebernehmen(); };
            feld.Geaendert += s => rahmen.BorderBrush = s.Trim().Length > 0 && !(CadModell.MmLesen(s) is > 0) ? Farbe.Rot : Farbe.Klar;
            rahmen.Child = feld;
            void Uebernehmen()
            {
                if (entwurf == null) return;
                var s = feld.Text.Trim();
                var wert = s.Length == 0 ? (double?)null : CadModell.MmLesen(s);
                if (s.Length > 0 && !(wert > 0)) return;
                var alt = entwurf.Mass(m.Buchstabe)?.Wert;
                if (alt == wert) return;
                auswahl = m.Buchstabe;
                Aendern(entwurf with { Masse = entwurf.Masse.Select(x => x.Buchstabe == m.Buchstabe ? x with { Wert = wert } : x).ToList() });
            }
            rechts = rahmen;
        }
        else rechts = Tx(m.Wert is { } w ? CadModell.Mm(w) : m.Schaetzung is { } s ? "≈" + CadModell.Mm(s) : "?", 16, FontWeights.Bold, farbe);
        var zeile = new Border
        {
            CornerRadius = new CornerRadius(12), Padding = new Thickness(6), Background = istGewaehlt ? new SolidColorBrush(Color.FromArgb(0x33, 0xC0, 0x26, 0xD3)) : Farbe.Klar,
            Child = H(10, kreis, text, rechts),
        };
        zeile.MouseLeftButtonDown += (_, e) => { if (e.OriginalSource is not TextBox && auswahl != m.Buchstabe) { auswahl = m.Buchstabe; Zeichnen(); } };
        return zeile;
    }

    /// <summary>Übergabe genau einer Version: Arbeitsstand wird bei Bedarf als Version gesichert, das Paket entsteht nur aus dieser Version.
    /// Referenzfotos gehen nur mit, wenn Frank sie hier ausdrücklich auswählt.</summary>
    private void Uebergabe(string art, Entwurf basis, CadVersion? version)
    {
        var titel = art switch { "programmierer" => "An JARVIS-Programmierer", "cad" => "In CAD öffnen / an CAD übergeben", _ => "Exportieren" };
        var gewaehlteFotos = new HashSet<string>();
        CadPaket? paket = null;
        var arbeitet = false;
        var meldung = Tx("", 14, null, Farbe.Gruen);
        meldung.Visibility = Visibility.Collapsed;
        Action zu = () => { };

        void Melden(string t, bool fehler = false) { meldung.Text = t; meldung.Foreground = fehler ? Farbe.Rot : Farbe.Gruen; meldung.Visibility = Visibility.Visible; }

        void MitPaket(Func<CadPaket, List<string>, Task> aktion)
        {
            if (arbeitet) return;
            arbeitet = true;
            Starte(async () =>
            {
                try
                {
                    // Neuester Stand von der Platte (auch Änderungen aus dem Gespräch oder von Astra, seit der Dialog offen ist).
                    await CadSpeicher.Einreihen(() => { });
                    var b = await Task.Run(() => CadSpeicher.Laden(basis.Id)) ?? Akt(basis);
                    CadVersion v;
                    if (version != null) v = version;
                    else
                    {
                        (b, v) = b.VersionSichern(titel);
                        Aendern(b);
                    }
                    var bb = b;
                    var p = paket != null && paket.Version.Nr == v.Nr ? paket : await Task.Run(() => CadExport.Paket(bb, v));
                    paket = p;
                    var fotos = gewaehlteFotos.Select(n => CadSpeicher.Foto(basis.Id, n)).Where(File.Exists).ToList();
                    await aktion(p, fotos);
                }
                catch (Exception ex) { Melden("Fehlgeschlagen: " + ex.Message, true); Log("fehler", "Drucker-Skill: Übergabe", wo: "Drucker-Skill", fehler: ex.Message, ursache: ex); }
                finally { arbeitet = false; }
            });
        }

        var versionNr = version?.Nr ?? (basis.LetzteVersionGleich()?.Nr ?? ((basis.Versionen.Count == 0 ? 0 : basis.Versionen.Max(x => x.Nr)) + 1));
        var pr = CadGeometrie.Pruefen(version != null ? basis.MitVersion(version) : basis);
        var inhalt = V(10, Tx(titel, 20, FontWeights.Bold, Farbe.Text),
            Tx($"Version {versionNr}: bemaßte Ansichten (PDF, SVG), Buchstaben-Maßtabelle in mm, parametrische Quelle (JSON, OpenSCAD) und – wenn alle Maße gemessen sind – STEP, 3MF und STL.", 14, null, Farbe.Text));
        if (!pr.Exportbereit)
            inhalt.Children.Add(Tx($"Noch nicht alle Maße gemessen oder widerspruchsfrei ({string.Join(", ", pr.Ungemessen.Concat(pr.Widersprueche.SelectMany(w => w.Buchstaben)).Distinct())}): " +
                "Es gehen nur Zeichnung, Maßtabelle und Quelle mit; offene und geschätzte Maße sind darin gekennzeichnet.", 13, null, Orange));
        if (art != "export" || basis.Fotos.Count > 0)
        {
            inhalt.Children.Add(Tx("Referenzfotos mitgeben (nur ausgewählte):", 14, FontWeights.SemiBold, Farbe.Text));
            if (basis.Fotos.Count == 0) inhalt.Children.Add(Tx("Keine Fotos im Entwurf.", 13, null, Farbe.Text2));
            var reihe = H(6);
            foreach (var n in basis.Fotos)
            {
                var name = n;
                var haken = new CheckBox { HorizontalAlignment = HorizontalAlignment.Center };
                haken.Checked += (_, _) => gewaehlteFotos.Add(name);
                haken.Unchecked += (_, _) => gewaehlteFotos.Remove(name);
                reihe.Children.Add(V(4, FotoKachel(CadSpeicher.Foto(basis.Id, n), 64), haken));
            }
            inhalt.Children.Add(new Scroller(reihe, waagerecht: true));
        }
        inhalt.Children.Add(meldung);
        var knoepfe = V(8);
        switch (art)
        {
            case "programmierer":
                knoepfe.Children.Add(new KapselKnopf("chevron.left.forwardslash.chevron.right", "Als Programmierauftrag vorbereiten", () => MitPaket(async (p, fotos) =>
                {
                    // Am Rechner gibt es keine Dateianhänge an den Programmierer: erst in die Ablage, dann der Auftrag mit Titel und Ordner.
                    var ablage = await CadExport.InAblage(p, fotos);
                    AppSteuerung.Shared.CadAnProgrammierer(CadExport.ProgrammiererAuftrag(p, fotos.Count, ablage));
                    zu();
                }), hervorgehoben: true));
                break;
            case "cad":
                knoepfe.Children.Add(new KapselKnopf("square.stack.3d.up.fill", "In CAD-Programm öffnen (STEP)", () => MitPaket((p, _) =>
                {
                    if (!p.CadDateien) Melden("Keine CAD-Datei: Erst alle Maße messen. Zeichnung und Maßtabelle kannst du exportieren.", true);
                    else if (!CadExport.InCadOeffnen(p)) Melden("Kein Programm auf diesem Rechner kennt STEP oder 3MF. Nimm „Im Explorer zeigen“ oder „Exportieren“: Die Dateien landen in der Ablage und damit auch auf Handy und Mac.", true);
                    else Melden($"An das CAD-Programm übergeben (Version {p.Version.Nr}). Gedruckt wird nichts automatisch.");
                    return Task.CompletedTask;
                }), hervorgehoben: true));
                knoepfe.Children.Add(new KapselKnopf("tray.full.fill", "Im Explorer zeigen", () => MitPaket((p, _) => { CadExport.OrdnerZeigen(p); Melden($"Ordner von Version {p.Version.Nr} geöffnet."); return Task.CompletedTask; })));
                knoepfe.Children.Add(new KapselKnopf("square.and.arrow.down", "Stattdessen exportieren", () => MitPaket(async (p, fotos) => Melden($"In der Ablage unter „{await CadExport.InAblage(p, fotos)}“."))));
                break;
            default:
                knoepfe.Children.Add(new KapselKnopf("square.and.arrow.down", "In die Ablage (auch Handy und Mac)", () => MitPaket(async (p, fotos) =>
                    Melden($"In der Ablage unter „{await CadExport.InAblage(p, fotos)}“ ({p.Dateien.Count + fotos.Count} Dateien).")), hervorgehoben: true));
                knoepfe.Children.Add(new KapselKnopf("tray.full.fill", "Im Explorer zeigen", () => MitPaket((p, _) => { CadExport.OrdnerZeigen(p); return Task.CompletedTask; })));
                break;
        }
        knoepfe.Children.Add(new KapselKnopf("xmark", "Schließen", () => zu()));
        inhalt.Children.Add(knoepfe);
        zu = Dialog.Blatt(new Scroller(new Border { Child = inhalt, Padding = new Thickness(24), Width = 560 }) { MaxHeight = 640 });
    }

    /// <summary>Zwei Spalten, die sich die Breite teilen (Ansichten nebeneinander wie am Tablet).</summary>
    private sealed class UniformGrid2(int spalten)
    {
        public readonly System.Windows.Controls.Primitives.UniformGrid Element = new() { Columns = spalten };
        public void Add(UIElement e) => Element.Children.Add(e);
    }
}

/// <summary>Eine bemaßte Ansicht; ein Klick auf einen Maßbuchstaben wählt das Maß.</summary>
public sealed class AnsichtBild : FrameworkElement
{
    private readonly Ansicht ansicht;
    private readonly Entwurf entwurf;
    private readonly string? auswahl;
    private readonly Action<string> waehlen;
    private List<Treffer> treffer = new();

    public AnsichtBild(Ansicht a, Entwurf e, string? auswahl, Action<string> waehlen)
    {
        ansicht = a; entwurf = e; this.auswahl = auswahl; this.waehlen = waehlen;
        Cursor = Cursors.Hand;
        ToolTip = a.Titel + ", Maße " + string.Join(", ", a.Masse.Select(m => ZeichnungMaler.Beschriftung(e, m.Buchstabe, m.Durchmesser).Text));
        ClipToBounds = true;
    }

    protected override void OnRender(DrawingContext dc)
    {
        var w = (float)ActualWidth;
        var h = (float)ActualHeight;
        if (w <= 0 || h <= 0) return;
        dc.PushClip(new RectangleGeometry(new Rect(0, 0, w, h), 12, 12));
        treffer = ZeichnungMaler.Male(ansicht, entwurf, new CadFlaecheWpf(dc, VisualTreeHelper.GetDpi(this).PixelsPerDip), 0, 0, w, h, 0.95f, auswahl);
        dc.Pop();
    }

    protected override void OnMouseLeftButtonUp(MouseButtonEventArgs e)
    {
        var p = e.GetPosition(this);
        var t = treffer.FirstOrDefault(x => p.X >= x.X && p.X <= x.X + x.W && p.Y >= x.Y && p.Y <= x.Y + x.H);
        if (t != null) { e.Handled = true; waehlen(t.Buchstabe); }
    }
}
