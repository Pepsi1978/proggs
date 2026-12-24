namespace JarvisWindows;

public enum MentalPhase { Aus, Laedt, Spricht, Pause }
public sealed record MentalSchritt(string SatzId, string Text, int Wiederholung, int Gesamt);

/// <summary>Die Reihenfolge des Vorlesens, rein und einzeln prüfbar. Wie mentalitaetPlan, MentalZufall und mentalitaetNaechster in MentalitaetSpieler.kt.</summary>
public static class MentalFolge
{
    /// <summary>Von oben nach unten, jeder Satz so oft hintereinander, wie er eingestellt ist: A (2) und B (1) ergeben A 1/2, A 2/2, B 1/1.</summary>
    public static List<MentalSchritt> Plan(IEnumerable<MentalSatz> saetze) => saetze.Where(s => s.Text.Trim().Length > 0)
        .SelectMany(s => { var n = Math.Clamp(s.Wiederholungen, 1, 10); return Enumerable.Range(1, n).Select(w => new MentalSchritt(s.Id, s.Text.Trim(), w, n)); }).ToList();

    /// <summary>Was im aktuellen Plan auf [letzter] folgt; Neu = ein neuer Durchlauf beginnt. Wurde der Satz gelöscht, geht es beim nächsten noch vorhandenen weiter.</summary>
    public static (int Index, bool Neu) Naechster(List<MentalSchritt> plan, List<MentalSchritt> letzterPlan, MentalSchritt? letzter)
    {
        if (letzter == null || plan.Count == 0) return (0, false);
        var weiter = plan.FindIndex(s => s.SatzId == letzter.SatzId && s.Wiederholung == letzter.Wiederholung + 1);
        if (weiter >= 0) return (weiter, false);
        var stelle = plan.FindLastIndex(s => s.SatzId == letzter.SatzId);
        if (stelle >= 0) return stelle + 1 >= plan.Count ? (0, true) : (stelle + 1, false);
        foreach (var s in letzterPlan.Skip(letzterPlan.FindLastIndex(s => s.SatzId == letzter.SatzId) + 1))
            if (plan.FindIndex(x => x.SatzId == s.SatzId) is >= 0 and var i) return (i, false);
        return (0, true);
    }
}

/// <summary>Zufall über alle Reiter: jeder Durchlauf eine neue Folge, jeder Satz genau einmal mit seinen Wiederholungen. Die nächste Folge steht vorher fest
/// und beginnt nie mit dem Satz, der gerade endete.</summary>
public sealed class MentalZufall
{
    private readonly Random zufall;
    private List<string>? folge, naechste;
    public MentalZufall(Random? zufall = null) => this.zufall = zufall ?? Random.Shared;

    private static List<MentalSatz> Da(IEnumerable<MentalSatz> l) => l.Where(s => s.Text.Trim().Length > 0).ToList();
    private List<string> Gemischt(IEnumerable<string> ids) { var a = ids.ToArray(); zufall.Shuffle(a); return a.ToList(); }
    private static List<MentalSchritt> AlsPlan(IEnumerable<string> ids, List<MentalSatz> da) => MentalFolge.Plan(ids.Select(i => da.First(s => s.Id == i)));

    public List<MentalSchritt> Plan(IEnumerable<MentalSatz> saetze)
    {
        var da = Da(saetze);
        var ids = da.Select(s => s.Id).ToHashSet();
        folge ??= Gemischt(ids);
        folge.RemoveAll(i => !ids.Contains(i));
        folge.AddRange(Gemischt(ids.Except(folge).ToList()));
        return AlsPlan(folge, da);
    }

    public List<MentalSchritt> NaechsterPlan(IEnumerable<MentalSatz> saetze)
    {
        var da = Da(saetze);
        Plan(da);
        var ids = da.Select(s => s.Id).ToHashSet();
        var letzte = folge!.LastOrDefault();
        if (naechste == null || !ids.SetEquals(naechste) || naechste.Count > 1 && naechste[0] == letzte)
        {
            naechste = Gemischt(ids);
            if (naechste.Count > 1 && naechste[0] == letzte) { var j = 1 + zufall.Next(naechste.Count - 1); (naechste[0], naechste[j]) = (naechste[j], naechste[0]); }
        }
        return AlsPlan(naechste, da);
    }

    public void DurchlaufBeginnt(IEnumerable<MentalSatz> saetze, string erste)
    {
        NaechsterPlan(saetze);
        if (naechste!.Remove(erste)) naechste.Insert(0, erste);
        folge = naechste; naechste = null;
    }
}

/// <summary>Liest mentale Sätze am PC vor, wie MentalitaetSpieler.kt am Handy: Endlosschleife mit Wiederholungen und Pause, der nächste Satz entsteht schon während
/// des laufenden, Änderungen greifen beim nächsten Schritt, der Sleep-Timer beendet still. Ein Sprachgespräch lässt das Vorlesen ruhen.</summary>
public sealed class MentalSpieler : Beobachtbar
{
    public static MentalSpieler Shared { get; } = new();
    public const string Zufall = "zufall";

    /// <summary>Jarvis hört zu, denkt oder spricht, oder Frank diktiert.</summary>
    public static bool GespraechLaeuft => SprachSchleife.Shared.Zustand != SprachZustand.Aus || Diktat.Shared.Aktiv || Stimme.Shared.Spricht;

    /// <summary>Meldet sich bei jeder Änderung des Stands.</summary>
    public int Stand { get; private set; }
    public MentalPhase Phase { get; private set; }
    /// <summary>Kennung des Reiters oder „zufall“; "" = nichts läuft.</summary>
    public string Modus { get; private set; } = "";
    public MentalSchritt? Aktiv { get; private set; }
    public bool Pausiert { get; private set; }
    public string Hinweis { get; private set; } = "";
    public bool Laeuft => Phase != MentalPhase.Aus;

    private CancellationTokenSource? lauf;
    private TonAusgabe? ausgabe;
    private double start;

    private void Neu(Action? a = null) { a?.Invoke(); Stand++; Melde(nameof(Stand)); }

    private List<MentalSatz> Saetze() => (HandyTools.Shared.Saetze ?? Array.Empty<MentalSatz>()).Where(s => Modus == Zufall || s.Reiter == Modus).ToList();

    public void Starten(string modus)
    {
        Stopp();
        if (AtemUebung.Shared is { Profil: not null, Fertig: false } u) u.Pause();
        Modus = modus;
        if (MentalFolge.Plan(Saetze()).Count == 0) { Neu(() => { Modus = ""; Hinweis = "Hier gibt es keine Sätze zum Vorlesen."; }); return; }
        var c = new CancellationTokenSource();
        lauf = c;
        ausgabe = new TonAusgabe();
        LautstaerkeAnwenden();
        start = Takt.Jetzt;
        Neu(() => { Phase = MentalPhase.Laedt; Pausiert = false; Hinweis = ""; });
        WachHalter.Setze(this, true);
        Log("sprache", "Mentalität: Vorlesen gestartet", wo: "Tools");
        _ = Ablauf(ausgabe, c.Token);
        _ = SleepWachen(c.Token);
    }

    public void Pause() { if (!Laeuft || Pausiert) return; Neu(() => Pausiert = true); WachHalter.Setze(this, false); }
    public void Weiter() { if (!Laeuft || !Pausiert) return; AtemUebung.Shared.Pause(); Neu(() => Pausiert = false); WachHalter.Setze(this, true); }
    public void Stopp() => Ende("");
    /// <summary>„Beende das nach 20 Minuten“ während des Vorlesens zählt ab jetzt, nicht ab dem Start.</summary>
    public void SleepAbJetzt() => start = Takt.Jetzt;

    private void Ende(string hinweis)
    {
        lauf?.Cancel(); lauf = null;
        ausgabe?.Dispose(); ausgabe = null;
        WachHalter.Setze(this, false);
        if (Laeuft || hinweis != Hinweis) Neu(() => { Phase = MentalPhase.Aus; Modus = ""; Aktiv = null; Pausiert = false; Hinweis = hinweis; });
    }

    /// <summary>Gehörrichtig wie am Handy: 50 % klingt etwa halb so laut wie 100 %.</summary>
    public void LautstaerkeAnwenden() { if (ausgabe != null) { var p = HandyTools.Shared.MentalLautstaerke / 100f; ausgabe.Lautstaerke = p * p; } }

    /// <summary>Hält Ton und Schleife an, solange Frank pausiert hat oder ein Gespräch läuft.</summary>
    private async Task WarteFrei(TonAusgabe a, CancellationToken ct)
    {
        while (Pausiert || GespraechLaeuft) { a.Steht = true; await Task.Delay(150, ct); }
        a.Steht = false;
    }

    private async Task Ablauf(TonAusgabe a, CancellationToken ct)
    {
        var misch = Modus == Zufall ? new MentalZufall() : null;
        MentalSchritt? letzter = null;
        var letzterPlan = new List<MentalSchritt>();
        (MentalSchritt Schritt, Task<float[]?> Ton)? vorab = null;
        List<MentalSchritt> PlanJetzt() => misch?.Plan(Saetze()) ?? MentalFolge.Plan(Saetze());
        (List<MentalSchritt> Plan, int Index, bool Neu) Ziel()
        {
            var plan = PlanJetzt();
            var (i, neu) = MentalFolge.Naechster(plan, letzterPlan, letzter);
            if (!neu || plan.Count == 0) return (plan, i, false);
            return (misch?.NaechsterPlan(Saetze()) ?? plan, 0, true);
        }
        static bool Gleich(MentalSchritt x, MentalSchritt y) => x.SatzId == y.SatzId && x.Wiederholung == y.Wiederholung && x.Text == y.Text;
        var fehler = 0;
        try
        {
            while (true)
            {
                await WarteFrei(a, ct);
                var (plan, i, neu) = Ziel();
                if (plan.Count == 0) { Ende("Hier gibt es keine Sätze mehr zum Vorlesen."); return; }
                var schritt = plan[i];
                var ton = vorab is { } v && Gleich(v.Schritt, schritt) ? v.Ton : KlangText.Erzeuge(schritt.Text, ct);
                vorab = null;
                if (!ton.IsCompleted) Neu(() => { Phase = MentalPhase.Laedt; Aktiv = schritt; });
                var klang = await ton;
                ct.ThrowIfCancellationRequested();
                try { await Task.Run(a.Oeffne, ct); }
                catch (Exception ex) when (ex is not OperationCanceledException) { Log("sprache", "Mentalität: keine Audioausgabe (" + ex.Message + ")", wo: "Tools"); klang = null; }
                if (klang == null)
                {
                    if (++fehler >= 3) { Ende("Das Vorlesen klappt gerade nicht: Stimme oder Audioausgabe sind nicht erreichbar."); return; }
                    await Task.Delay(1000 * fehler, ct);
                    continue;
                }
                fehler = 0;
                await WarteFrei(a, ct);
                // Während des Wartens kann Frank den Satz geändert oder gelöscht haben: vor dem Abspielen entscheidet immer der aktuelle Plan.
                var jetzt = Ziel();
                if (jetzt.Plan.Count == 0 || !Gleich(jetzt.Plan[jetzt.Index], schritt)) continue;
                (plan, i, neu) = jetzt;
                if (neu) { misch?.DurchlaufBeginnt(Saetze(), schritt.SatzId); if (misch != null) plan = PlanJetzt(); }
                letzter = schritt; letzterPlan = plan;
                Neu(() => { Phase = MentalPhase.Spricht; Aktiv = plan.FirstOrDefault(s => Gleich(s, schritt)) ?? schritt; });
                a.Spiele(klang);
                var danach = Ziel();
                if (danach.Plan.Count > 0) { var n = danach.Plan[danach.Index]; vorab = (n, KlangText.Erzeuge(n.Text, ct)); }
                while (a.Spielt) { await WarteFrei(a, ct); await Task.Delay(40, ct); }
                Neu(() => Phase = MentalPhase.Pause);
                // In kleinen Schritten: Eine geänderte Pause gilt sofort, eine angehaltene zählt nicht.
                for (var gewartet = 0.0; gewartet < HandyTools.Shared.MentalPause; gewartet += 0.1) { await WarteFrei(a, ct); await Task.Delay(100, ct); }
            }
        }
        catch (OperationCanceledException) { }
        catch (Exception ex) { Log("fehler", "Mentalität: Vorlesen abgebrochen", ergebnis: ex.Message, melden: false); if (!ct.IsCancellationRequested) Ende("Das Vorlesen wurde unterbrochen: " + ex.Message); }
    }

    /// <summary>Der Sleep-Timer zählt ab dem Vorlesestart, auch in der Pause; spät eingeschaltet zählt er ab dem Einschalten.</summary>
    private async Task SleepWachen(CancellationToken ct)
    {
        var d = HandyTools.Shared;
        var warAn = d.MentalSleep;
        try
        {
            while (true)
            {
                var dauer = d.MentalSleepMinuten * 60.0;
                if (d.MentalSleep && !warAn && Takt.Jetzt - start >= dauer) start = Takt.Jetzt;
                warAn = d.MentalSleep;
                if (warAn && Takt.Jetzt - start >= dauer) { Log("sprache", "Mentalität: Sleep-Timer abgelaufen", wo: "Tools"); Ende(""); return; }
                await Task.Delay(1000, ct);
            }
        }
        catch (OperationCanceledException) { }
    }
}
