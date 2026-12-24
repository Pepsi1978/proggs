using System.Windows.Threading;

namespace JarvisWindows;

public enum AtemPhase { Intro, Ein, HaltOben, Aus, HaltUnten, Ausklang }

/// <summary>Eine laufende Atemübung am PC, wie `atem/AtemSitzung.kt` am Handy: Eine einzige, pausierbare Uhr bestimmt Animation, Ansagen und Atemgeräusch,
/// so driftet auch eine lange Übung nicht. Ansage und Sätze spricht Franks Vorlesestimme. Alles auf dem Hauptfaden; Töne rechnen und Geräte öffnen läuft daneben.</summary>
public sealed class AtemUebung : Beobachtbar
{
    public static AtemUebung Shared { get; } = new();
    public sealed record Abschnitt(AtemPhase Phase, double Start, double Dauer, int Zyklus) { public double Ende => Start + Dauer; }

    // Wortlaut wie AtemStimme.kt am Handy.
    private const string Intro = "Mach es dir bequem. Setz oder leg dich entspannt hin, lass die Schultern sinken und atme ganz natürlich. Gleich geht es los.";
    private const string Outro = "Sehr gut gemacht. Atme jetzt wieder ganz natürlich und spür noch einen Moment nach, wie ruhig dein Körper geworden ist.";

    public static string Wort(AtemPhase p) => p switch
    {
        AtemPhase.Intro => "Mach es dir bequem", AtemPhase.Ein => "Einatmen", AtemPhase.Aus => "Ausatmen", AtemPhase.Ausklang => "Nachspüren", _ => "Halten",
    };

    private AtemProfil? _profil;
    public AtemProfil? Profil { get => _profil; private set => Setze(ref _profil, value); }
    private bool _bereitet;
    /// <summary>Stimme und Geräusch entstehen noch; die Uhr steht.</summary>
    public bool Bereitet { get => _bereitet; private set => Setze(ref _bereitet, value); }
    private bool _pausiert;
    public bool Pausiert { get => _pausiert; private set => Setze(ref _pausiert, value); }
    private bool _fertig;
    public bool Fertig { get => _fertig; private set => Setze(ref _fertig, value); }

    // Ansage und Geräusch beginnen, wie das Profil sie vorsieht, und lassen sich während der Übung umschalten.
    private bool _vorlesen = true, _geraeusch = true;
    public bool Vorlesen { get => _vorlesen; set
        {
            if (!Setze(ref _vorlesen, value)) return;
            if (!value) stimme?.Leeren();
            // Ohne Ansage gestartet: Was dafür fehlt, entsteht jetzt nebenher und spricht ab dem nächsten Einsatz mit.
            else if (Profil is { } p && lauf is { } l) { var t = AnsagenLaden(p, l.Token); if (p.SaetzeAn) _ = SaetzeVorbereiten(p, t, l.Token); }
        } }
    public bool Geraeusch { get => _geraeusch; set { if (Setze(ref _geraeusch, value)) Laut(); } }
    public double Pegel
    {
        get => Math.Clamp(Vorgaben.Zahl("atemPegel", 0.5), 0, 1);
        set { Vorgaben.Setze("atemPegel", Math.Clamp(value, 0, 1)); Laut(); }
    }

    private List<Abschnitt> plan = new();
    private double beginn, pausen, pauseSeit;
    private int zuletzt;
    private bool pauseDurchGespraech;
    private DispatcherTimer? uhr;
    private CancellationTokenSource? lauf;
    private TonAusgabe? atem, stimme;
    private Dictionary<bool, float[]> toene = new();
    /// <summary>Gesprochenes je Stimme und Text: Dieselbe Ansage entsteht je Programmlauf nur einmal.</summary>
    private static readonly Dictionary<string, float[]> Clips = new();

    public double Gesamt => plan.Count == 0 ? 0 : plan[^1].Ende;
    /// <summary>Verstrichene Übungszeit; steht in der Pause und während der Vorbereitung.</summary>
    public double Zeit => Bereitet ? 0 : Math.Max(0, (Pausiert ? pauseSeit : Takt.Jetzt) - beginn - pausen);
    public Abschnitt? Jetzt(double t) => plan.FirstOrDefault(a => t < a.Ende);

    /// <summary>Läuft oder wartet nur auf das Ende eines Gesprächs; von Frank angehalten zählt nicht.</summary>
    public bool WartetAufGespraech => Pausiert ? pauseDurchGespraech : Bereitet && MentalSpieler.GespraechLaeuft;
    public bool WillLaufen => Profil != null && !Fertig && (!Pausiert || pauseDurchGespraech);

    public static List<Abschnitt> Plan(AtemProfil p, double intro, double ausklang)
    {
        var l = new List<Abschnitt> { new(AtemPhase.Intro, 0, intro, 0) };
        var t = intro;
        for (var z = 1; z <= Math.Max(1, p.Zyklen); z++)
            foreach (var (phase, laenge) in new[] { (AtemPhase.Ein, p.Ein), (AtemPhase.HaltOben, p.Halt1), (AtemPhase.Aus, p.Aus), (AtemPhase.HaltUnten, p.Halt2) })
                if (laenge > 0) { l.Add(new(phase, t, laenge / 10.0, z)); t += laenge / 10.0; }
        l.Add(new(AtemPhase.Ausklang, t, ausklang, 0));
        return l;
    }

    /// <summary>Der eigene Satz dieser Phase; mehrere Zeilen wechseln sich von Zug zu Zug ab.</summary>
    public string? Satz(Abschnitt a) => Profil is { SaetzeAn: true } p && a.Zyklus > 0 && p.Saetze(a.Phase) is { Count: > 0 } l ? l[(a.Zyklus - 1) % l.Count] : null;

    public void Starten(AtemProfil p) => Ui.Starte(async () =>
    {
        Beenden();
        MentalSpieler.Shared.Pause();
        var abbruch = new CancellationTokenSource();
        lauf = abbruch;
        var ct = abbruch.Token;
        _vorlesen = p.Vorlesen; _geraeusch = p.Geraeusch;
        Bereitet = true;
        Profil = p;
        WachHalter.Setze(this, true, bildschirm: true);
        Log("oberflaeche", "Atemübung gestartet", wo: "Tools");
        var (a, s) = (new TonAusgabe(), new TonAusgabe());
        atem = a; stimme = s;
        Laut();
        // Ansagen vorab, höchstens zehn Sekunden; was später kommt, spricht ab dem nächsten Einsatz mit. Die Sätze entstehen nebenher.
        var ansagen = p.Vorlesen ? AnsagenLaden(p, ct) : Task.CompletedTask;
        if (p.Vorlesen && p.SaetzeAn) _ = SaetzeVorbereiten(p, ansagen, ct);
        var geraete = Task.Run(() =>
        {
            var neu = new Dictionary<bool, float[]> { [true] = AtemKlang.Ton(true, p.Ein / 10.0), [false] = AtemKlang.Ton(false, p.Aus / 10.0) };
            try { a.Oeffne(); s.Oeffne(); } catch (Exception ex) { Log("sprache", "Atemübung ohne Ton: " + ex.Message, wo: "Tools"); }
            return neu;
        });
        await Task.WhenAny(Task.WhenAll(geraete, ansagen), Task.Delay(10_000, CancellationToken.None));
        if (ct.IsCancellationRequested) return;
        toene = await geraete;
        if (ct.IsCancellationRequested) return;
        double Laenge(string t) => Vorlesen && Fertiger(t) is { } c ? c.Length / (double)TonAusgabe.Rate : 0;
        plan = Plan(p, p.Intro ? Math.Max(4, Laenge(Intro) + 2.4) : 1.5, p.Outro ? Math.Max(8, Laenge(Outro) + 3.5) : 2);
        pausen = 0; beginn = Takt.Jetzt; zuletzt = -1;
        // Wer während der Vorbereitung auf Pause drückt, beginnt pausiert am Anfang.
        if (Pausiert) pauseSeit = beginn;
        Bereitet = false;
        uhr = new DispatcherTimer(DispatcherPriority.Render) { Interval = TimeSpan.FromMilliseconds(20) };
        uhr.Tick += (_, _) => Schlag();
        uhr.Start();
    });

    private static string ClipKennung(string text) { var s = VorleseEinstellungen.Shared.Stand(); return $"{s.Anbieter}|{s.Stimme(s.Anbieter)}|{s.Tempo(s.Anbieter)}|{text}"; }
    private static float[]? Fertiger(string text) => Clips.GetValueOrDefault(ClipKennung(text));
    private static async Task Clip(string text, CancellationToken ct)
    {
        var k = ClipKennung(text);
        if (Clips.ContainsKey(k)) return;
        if (await KlangText.Erzeuge(text, ct) is not { } ton) return;
        if (Clips.Count > 80) Clips.Clear();
        Clips[k] = ton;
    }
    private static Task AnsagenLaden(AtemProfil p, CancellationToken ct)
    {
        var worte = new List<string> { "Einatmen", "Ausatmen" };
        if (p.Halt1 > 0 || p.Halt2 > 0) worte.Add("Halten");
        if (p.Intro) worte.Add(Intro);
        if (p.Outro) worte.Add(Outro);
        return Task.WhenAll(worte.Select(w => Clip(w, ct)));
    }
    private static async Task SaetzeVorbereiten(AtemProfil p, Task ansagen, CancellationToken ct)
    {
        try { await ansagen; } catch { }
        foreach (var t in new[] { AtemPhase.Ein, AtemPhase.HaltOben, AtemPhase.Aus, AtemPhase.HaltUnten }.SelectMany(p.Saetze).Distinct()) { if (ct.IsCancellationRequested) return; await Clip(t, ct); }
    }

    private void Schlag()
    {
        // Ein Sprachgespräch geht vor: Die Übung hält an, statt dem Mikrofon hineinzuatmen, und läuft danach von selbst weiter.
        var spricht = MentalSpieler.GespraechLaeuft;
        if (!Pausiert && spricht) { Pause(); pauseDurchGespraech = true; }
        else if (Pausiert && pauseDurchGespraech && !spricht) Weiter();
        if (Pausiert) return;
        var t = Zeit;
        var i = plan.FindIndex(a => t < a.Ende);
        // Spricht der Abschluss noch, ihn ausreden lassen.
        if (i < 0 && stimme is { Spielt: true } && t < Gesamt + 20) return;
        if (i < 0) { uhr?.Stop(); TonZu(); WachHalter.Setze(this, false); Fertig = true; return; }
        if (i == zuletzt) return;
        zuletzt = i;
        GeraetPruefen();
        var x = plan[i];
        if (x.Phase is AtemPhase.Ein or AtemPhase.Aus) { if (toene.TryGetValue(x.Phase == AtemPhase.Ein, out var ton)) atem?.Spiele(ton); }
        else atem?.Leeren();
        Sage(x);
    }

    /// <summary>Kopfhörer gezogen, Ausgabe gewechselt: Vor jedem Einsatz geht der Ton auf das Gerät, das gerade gilt.</summary>
    private void GeraetPruefen()
    {
        if (atem is not { } a || stimme is not { } s) return;
        _ = Task.Run(() => { try { a.Oeffne(); s.Oeffne(); } catch (Exception ex) { if (!ohneTon) { ohneTon = true; Log("sprache", "Atemübung ohne Ton: " + ex.Message, wo: "Tools"); } } });
    }
    private bool ohneTon;

    private void Sage(Abschnitt a)
    {
        if (!Vorlesen || stimme == null) return;
        var wort = a.Phase switch { AtemPhase.Intro => Profil!.Intro ? Intro : null, AtemPhase.Ausklang => Profil!.Outro ? Outro : null, _ => Wort(a.Phase) };
        var cue = wort == null ? null : Fertiger(wort);
        // Ein Stichwort, das länger als die Phase dauert, spräche in die nächste hinein.
        if (cue != null && a.Zyklus > 0 && cue.Length > (a.Dauer - 0.15) * TonAusgabe.Rate) cue = null;
        var ton = cue;
        if (Satz(a) is { } satz && Fertiger(satz) is { } sprich)
        {
            // Nach dem Stichwort mittig in den Rest der Phase; passt der Satz nicht hinein, steht er nur im Bild.
            var frei = (int)(a.Dauer * TonAusgabe.Rate) - (cue?.Length ?? 0) - sprich.Length;
            if (frei >= 0.3 * TonAusgabe.Rate) ton = (cue ?? Array.Empty<float>()).Concat(new float[frei / 2]).Concat(sprich).ToArray();
        }
        if (ton != null) stimme.Spiele(ton); else stimme.Leeren();
    }

    public void Pause()
    {
        pauseDurchGespraech = false;
        if (Profil == null || Pausiert || Fertig) return;
        pauseSeit = Takt.Jetzt; Pausiert = true;
        Steht(true);
        WachHalter.Setze(this, false);
    }

    public void Weiter()
    {
        pauseDurchGespraech = false;
        if (!Pausiert || Fertig) return;
        MentalSpieler.Shared.Pause();
        if (!Bereitet) pausen += Takt.Jetzt - pauseSeit;
        Pausiert = false;
        Steht(false);
        WachHalter.Setze(this, true, bildschirm: true);
    }

    public void Beenden()
    {
        lauf?.Cancel(); lauf = null;
        uhr?.Stop(); uhr = null;
        TonZu();
        toene = new(); plan = new();
        pauseDurchGespraech = false;
        Bereitet = false; Pausiert = false; Fertig = false; Profil = null;
        WachHalter.Setze(this, false);
    }

    private void Steht(bool ja) { if (atem != null) atem.Steht = ja; if (stimme != null) stimme.Steht = ja; }
    private void TonZu() { atem?.Dispose(); stimme?.Dispose(); atem = null; stimme = null; }
    private void Laut() { if (atem != null) atem.Lautstaerke = Geraeusch ? (float)(Pegel * Pegel * 1.6) : 0; }
}

/// <summary>Atemgeräusch, zur Laufzeit erzeugt wie `atem/AtemKlang.kt`: rosa Rauschen durch wandernde Bandpässe mit weicher Hüllkurve.</summary>
public static class AtemKlang
{
    private const int Rate = TonAusgabe.Rate;

    private struct Bandpass
    {
        private double x1, x2, y1, y2, b0, b2, a1, a2;
        public void Setze(double f, double q)
        {
            double w = 2 * Math.PI * f / Rate, alpha = Math.Sin(w) / (2 * q), a0 = 1 + alpha;
            b0 = alpha / a0; b2 = -alpha / a0; a1 = -2 * Math.Cos(w) / a0; a2 = (1 - alpha) / a0;
        }
        public double Lauf(double x)
        {
            var y = b0 * x + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = x; y2 = y1; y1 = y;
            return y;
        }
    }

    public static float[] Ton(bool einatmen, double sekunden)
    {
        static double Glatt(double x) { var t = Math.Clamp(x, 0, 1); return t * t * (3 - 2 * t); }
        static double Strom(double x, double a, double b) { var g = a / (a + b); return Math.Clamp(Math.Pow(x, a) * Math.Pow(1 - x, b) / (Math.Pow(g, a) * Math.Pow(1 - g, b)), 0, 1); }
        static double LogLerp(double a, double b, double t) => Math.Exp(Math.Log(a) + (Math.Log(b) - Math.Log(a)) * t);
        // Ein echter Atemzug klingt nach spätestens 30 Sekunden aus.
        var n = (int)(Math.Clamp(sekunden, 0.1, 30) * Rate);
        Bandpass koerper = default, luft = default, tief = default;
        double p0 = 0, p1 = 0, p2 = 0, flatter = 0, ziel = 0, spitze = 1e-9;
        var roh = new double[n];
        var zufall = new Random(einatmen ? 17 : 29);
        double Wurf() => zufall.NextDouble() * 2 - 1;
        for (var i = 0; i < n; i++)
        {
            var x = (double)i / n;
            if (i % 64 == 0)
            {
                if (einatmen) { koerper.Setze(LogLerp(520, 1350, Glatt(x / 0.9)), 0.85); luft.Setze(LogLerp(2100, 3300, x), 1.4); tief.Setze(320, 0.7); }
                else { koerper.Setze(LogLerp(1150, 430, Glatt(x)), 0.7); luft.Setze(LogLerp(2600, 1700, x), 1.2); tief.Setze(260, 0.6); }
            }
            if (i % 2400 == 0) ziel = Wurf();
            flatter += (ziel - flatter) * 0.0004;
            var w = Wurf();
            p0 = 0.99765 * p0 + w * 0.0990460; p1 = 0.96300 * p1 + w * 0.2965164; p2 = 0.57000 * p2 + w * 1.0526913;
            var rosa = (p0 + p1 + p2 + w * 0.1848) * 0.25;
            var huelle = einatmen ? Strom(x, 1.6, 1.3) : Strom(x, 1.25, 2.0);
            var mix = koerper.Lauf(rosa) + luft.Lauf(rosa) * (einatmen ? 0.38 : 0.22) + tief.Lauf(rosa) * (einatmen ? 0.25 : 0.45);
            roh[i] = mix * huelle * (1 + 0.09 * flatter);
            spitze = Math.Max(spitze, Math.Abs(roh[i]));
        }
        var laut = (einatmen ? 0.30 : 0.27) / spitze;
        return Array.ConvertAll(roh, v => (float)(v * laut));
    }
}
