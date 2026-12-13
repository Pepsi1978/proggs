using System.Globalization;
using System.Text.RegularExpressions;

namespace JarvisWindows;

/// <summary>Ein angehängtes Video: nur ein Verweis (Dateipfad) samt Eckdaten, die Datei selbst bleibt, wo sie ist (Handy: content://-Adresse).</summary>
public sealed record VideoVerweis(string Pfad, string Name, long Groesse, VideoInfo Info)
{
    public JSONObjekt Json() => new()
    {
        ["pfad"] = Pfad, ["name"] = Name, ["groesse"] = Groesse, ["dauer_ms"] = Info.DauerMs, ["breite"] = Info.Breite, ["hoehe"] = Info.Hoehe,
        ["fps"] = Info.Fps, ["ton"] = Info.HatTon, ["mime"] = Info.Mime,
    };

    /// <summary>Liest einen gespeicherten Verweis. Nur Videodateien außerhalb von Jarvis' eigenem Datenordner: Ein verfälschter Verweis darf nie
    /// App-eigene Dateien (Tresor, Gespräche) als „Video“ lesen oder an den Programmierer geben.</summary>
    public static VideoVerweis? Lesen(JSONObjekt? o)
    {
        try
        {
            if (o?.Text("pfad") is not { Length: > 0 } pfad || !Path.IsPathFullyQualified(pfad) || !VideoQuelle.IstVideo(pfad)) return null;
            var voll = Path.GetFullPath(pfad);
            var eigen = Path.GetFullPath(Pfade.Unterstuetzung).TrimEnd(Path.DirectorySeparatorChar) + Path.DirectorySeparatorChar;
            if (voll.StartsWith(eigen, StringComparison.OrdinalIgnoreCase)) return null;
            var name = Regex.Replace(o.Text("name") ?? "Video", "[\\\\/:*?\"<>|]", "_");
            if (string.IsNullOrWhiteSpace(name)) name = "Video";
            if (o.Ganz("dauer_ms") is not { } dauer) return null;
            return new VideoVerweis(voll, name, o.Ganz("groesse") ?? 0,
                new VideoInfo(dauer, (int)(o.Ganz("breite") ?? 0), (int)(o.Ganz("hoehe") ?? 0), o.Zahl("fps"), o.Wahr("ton") ?? false, o.Text("mime") ?? ""));
        }
        catch { return null; }
    }

    /// <summary>Hängt ein Video an: prüft gleich, ob Windows es öffnen und dekodieren kann (VideoFehler mit verständlicher Meldung).</summary>
    public static async Task<VideoVerweis> Anhaengen(string pfad)
    {
        var voll = Path.GetFullPath(pfad);
        if (!File.Exists(voll)) throw new VideoFehler("Das Video lässt sich nicht öffnen (Datei nicht mehr erreichbar oder Format unbekannt).");
        var info = await VideoQuelle.Info(voll);
        return new VideoVerweis(voll, Path.GetFileName(voll), new FileInfo(voll).Length, info);
    }
}

/// <summary>Videoanalyse im normalen Chat mit GPT-6.3 Astra über die ChatGPT-Anmeldung (Codex-Backend), Handy `video/VideoAnalyse.kt`.
///
/// Warum kein natives `video_read`: Das Codex-Backend lehnt den Werkzeugtyp ab („Unsupported tool type: video_read“, geprüft am
/// 12.12.2026); es geht nur über einen separat abgerechneten API-Schlüssel. Über das Abo nimmt Astra aber Bilder und Ton
/// (`input_audio` mit data-URL) an. Deshalb bildet Jarvis den Client-Modus von `video_read` mit einem eigenen Funktionswerkzeug nach:
/// Astra fordert Abschnitte an, der Rechner liefert genau deren Einzelbilder und Ton mit den Originalzeiten. Die Datei wird nie
/// hochgeladen; im Speicher liegt nur der jeweilige Abschnitt. Welche Teile tatsächlich angesehen und angehört wurden, hängt
/// die App selbst unter die Antwort, damit eine Teilprüfung nie als vollständige Analyse durchgeht.</summary>
public static class VideoAnalyse
{
    public const string KEIN_BEZUG = "KEIN_VIDEOBEZUG";
    public const int MAX_BILDER_JE_LESEN = 60;
    public const double MAX_TON_JE_LESEN = 120.0;
    public const int MAX_BILDER_GESAMT = 400;
    public const double MAX_TON_GESAMT = 600.0;
    public const int MAX_LESEN = 16;
    private const double MAX_BILDRATE = 4.0;
    private const int STANDARD_KANTE = 640;
    /// <summary>So viele der letzten Leseergebnisse behalten Bilder und Ton im Verlauf; ältere schrumpfen auf Astras Notiz.</summary>
    private const int MEDIEN_FENSTER = 1;
    /// <summary>Obergrenze für eine ganze Analyse; danach Abbruch mit Meldung statt endlosem Warten.</summary>
    private static readonly TimeSpan ZEITLIMIT = TimeSpan.FromMinutes(30);
    private static readonly CultureInfo De = CultureInfo.GetCultureInfo("de-DE");

    /// <summary>Worte, an denen eine gesprochene Anschlussfrage als Frage zum Video erkennbar ist (Video, Szene, Zeitangaben …).</summary>
    public static readonly Regex VIDEO_BEZUG = new(@"\b(video|clip|film|aufnahme|szene|bild|ton|geräusch|hört|sieht|sekunde|minute|anfang|ende|danach|davor)\w*|\d+:\d{2}",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);

    private static JSONObjekt Werkzeug() => JSON.Objekt("""
        {"type":"function","name":"video_lesen","strict":false,
        "description":"Liest einen Abschnitt eines angehängten Videos direkt vom Rechner: Einzelbilder (jeweils mit ihrer genauen Zeit im Video) und/oder den Ton als WAV, mit den Originalzeiten. Zeiten in Sekunden ab Videobeginn.",
        "parameters":{"type":"object","properties":{
          "video":{"type":"integer","description":"Nummer des Videos (1 = erstes), nur bei mehreren nötig."},
          "start_sekunden":{"type":"number"},
          "ende_sekunden":{"type":"number","description":"exklusiv"},
          "bilder_pro_sekunde":{"type":"number","description":"0 = keine Bilder (nur Ton); 0.05 = ein Bild alle 20 s; höchstens 4."},
          "bildkante":{"type":"integer","description":"Längste Bildkante in Pixeln, 256 bis 1024, Standard 640. Größer nur für Text oder kleine Details."},
          "ton":{"type":"boolean","description":"true = Ton dieses Abschnitts mitliefern (höchstens 120 s je Aufruf)."},
          "notiz":{"type":"string","description":"Was du im vorigen Abschnitt gesehen und gehört hast, mit Zeitmarken (ältere Bilder und Töne werden aus dem Verlauf entfernt)."}
        },"required":["start_sekunden","ende_sekunden","bilder_pro_sekunde","ton"]}}
        """)!;

    private static string Anweisung(bool nachfrage) => $"""
        Du bist die Videoanalyse von Jarvis (GPT-6.3 Astra). Frank hat ein lokales Video im Chat angehängt. Du siehst und hörst es nur über das Werkzeug video_lesen: Es liefert Einzelbilder (mit ihrer genauen Zeit) und/oder den Ton eines Abschnitts mit den Originalzeiten des Videos.

        Vorgehen:
        - Kurze Videos (bis etwa 2 Minuten): ganz lesen, 1–2 Bilder pro Sekunde (bei schneller Bewegung bis 4) und den Ton.
        - Lange Videos: zuerst eine Übersicht mit wenigen Bildern (etwa alle 10–60 Sekunden), dann gezielt die für die Frage relevanten Abschnitte mit mehr Bildern und Ton. Fragt Frank nach einer bestimmten Stelle, lies genau dort.
        - Grenzen je Aufruf: höchstens {MAX_BILDER_JE_LESEN} Bilder und {(int)MAX_TON_JE_LESEN} s Ton. Insgesamt höchstens {MAX_BILDER_GESAMT} Bilder, {(int)MAX_TON_GESAMT} s Ton und {MAX_LESEN} Aufrufe. Lies nichts doppelt.
        - Ältere Bilder und Töne entfernt die App aus dem Verlauf: Halte deshalb in „notiz“ jedes Aufrufs fest, was du im vorigen Abschnitt gesehen und gehört hast, mit Zeitmarken.

        Antwort: Deutsch, knapp und konkret. Zeitmarken immer als m:ss bzw. h:mm:ss in Originalzeit des Videos. Trenne klar:
        „Gesehen:“ was auf den Bildern zu sehen ist, „Gehört:“ was im Ton zu hören ist, „Geschätzt:“ Schlussfolgerungen, Vermutungen und Unsicheres.
        Zwischen zwei Bildern kann etwas passiert sein, das du nicht gesehen hast; sag das, wenn es für die Frage zählt. Behaupte nie, etwas angesehen oder angehört zu haben, das du nicht gelesen hast, und nenne ungeprüfte Teile, wenn sie für die Frage zählen. Die Liste der gelesenen Abschnitte hängt die App selbst an; wiederhole sie nicht.
        """ + (!nachfrage ? "" : $"\n\nDies ist eine Anschlussfrage im selben Gespräch. Der bisherige Austausch steht in der Nachricht; deine früheren Antworten beruhen auf damals gelesenen Abschnitten, deren Bilder und Ton du nicht mehr hast. Lies erneut, was du für die neue Frage brauchst. Antworte nur genau {KEIN_BEZUG}, wenn Franks neue Nachricht nicht nach dem Inhalt des Videos fragt oder wenn sie eine Aktion verlangt (Aufgabe, Erinnerung, Termin, Ablage, Notiz, Nachricht, Programmieren o. Ä.): Dafür hat nur der normale Chat die Werkzeuge.");

    /// <summary>Ist die Datei noch lesbar (nicht gelöscht, verschoben oder gesperrt)?</summary>
    public static bool Erreichbar(VideoVerweis v)
    {
        try { using var _ = new FileStream(v.Pfad, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete); return true; }
        catch { return false; }
    }

    /// <summary>Was gelesen wurde, für die Liste unter der Antwort.</summary>
    private sealed record Gelesen(int Video, double Start, double Ende, int Bilder, double Rate, bool Ton);

    /// <summary>Beantwortet frage zu videos. bisher = bisheriger Austausch im Gespräch seit dem Video (bei Anschlussfragen).
    /// zeige bekommt den Fortschritt als kurzen Satz. Rückgabe null nur bei einer Anschlussfrage ohne Videobezug.
    /// bild = weiterer Anhang derselben Nachricht (Foto), damit Astra ihn mit dem Video zusammen sieht.</summary>
    public static async Task<string?> Beantworten(IReadOnlyList<VideoVerweis> videos, string frage, string? bisher, byte[]? bild, Action<string> zeige, CancellationToken ct = default)
    {
        // Modellpflicht: Jede Anfrage gilt erst, wenn der Server GPT-6.3 Astra bestätigt; sonst Abbruch statt anderem Modell.
        // null heißt „kein Videobezug“ (Anschlussfrage); der Zeitablauf ist eine eigene Ausnahme, nicht ebenfalls null.
        using var frist = CancellationTokenSource.CreateLinkedTokenSource(ct);
        frist.CancelAfter(ZEITLIMIT);
        try
        {
            return await Task.Run(async () =>
            {
                ModellPflicht.Setzen(ModellPflicht.AstraPflichtig);
                return await Analyse(videos, frage, bisher, bild, zeige, frist.Token);
            }, frist.Token);
        }
        catch (OperationCanceledException) when (!ct.IsCancellationRequested)
        {
            throw new VideoFehler($"Die Videoanalyse hat nach {(int)ZEITLIMIT.TotalMinutes} Minuten abgebrochen. Bitte die Frage enger fassen (etwa mit Zeitangabe).");
        }
    }

    private static async Task<string?> Analyse(IReadOnlyList<VideoVerweis> videos, string frage, string? bisher, byte[]? bild, Action<string> zeige, CancellationToken ct)
    {
        if (videos.Count == 0) throw new VideoFehler("Kein Video gefunden.");
        if (!await CodexAnmeldung.Shared.Angemeldet())
            throw new VideoFehler("Die Videoanalyse läuft mit GPT-6.3 Astra über die ChatGPT-Anmeldung. Bitte zuerst in den Einstellungen mit ChatGPT verbinden.");
        var nachfrage = bisher != null;
        var input = new List<object?>();
        var erste = new List<object?> { new JSONObjekt { ["type"] = "input_text", ["text"] = Auftrag(videos, frage, bisher) } };
        if (bild != null) erste.Add(new JSONObjekt { ["type"] = "input_image", ["image_url"] = "data:image/jpeg;base64," + Convert.ToBase64String(bild) });
        input.Add(new JSONObjekt { ["role"] = "user", ["content"] = erste });
        var gelesen = new List<Gelesen>();
        var medienStellen = new List<(int Stelle, string Beschrieb)>();
        var bilderGesamt = 0;
        var tonGesamt = 0.0;
        var aufrufe = 0;
        zeige("Astra sieht sich das Video an");
        for (var zug = 0; zug < MAX_LESEN + 3; zug++)
        {
            ct.ThrowIfCancellationRequested();
            var letzter = zug >= MAX_LESEN + 2;
            var rumpf = new JSONObjekt
            {
                ["model"] = ModellPflicht.Astra,
                ["instructions"] = Anweisung(nachfrage),
                ["input"] = input,
                ["reasoning"] = new JSONObjekt { ["effort"] = "medium" },
                ["tools"] = new List<object?> { Werkzeug() },
                ["tool_choice"] = letzter ? "none" : "auto",
                ["parallel_tool_calls"] = false,
                ["include"] = new List<object?> { "reasoning.encrypted_content" },
            };
            List<JSONObjekt> items;
            try { items = (await OpenAIKlient.ResponsesZug(rumpf, ct)).Elemente; }
            catch (OperationCanceledException) { throw; }
            catch (Exception e)
            {
                if (zug == 0) throw new AstraNichtVerfuegbar("GPT-6.3 Astra ist gerade nicht verfügbar: " + e.Message);
                throw new VideoFehler("Videoanalyse unterbrochen: " + e.Message);
            }
            var aufrufeJetzt = items.Where(i => i.Text("type") == "function_call").ToList();
            foreach (var i in items) input.Add(i);
            if (aufrufeJetzt.Count == 0)
            {
                var text = string.Join("\n", items.Where(i => i.Text("type") == "message")
                    .Select(m => string.Concat(m.Objekte("content").Select(c => c.Text("text") ?? ""))))
                    .Trim();
                if (text.Length == 0) throw new VideoFehler("Astra hat keine Antwort zum Video geliefert. Bitte erneut senden.");
                if (nachfrage && text.Trim().Trim('.', '"', '„', '“') == KEIN_BEZUG) return null;
                Log("werkzeug", $"Videoanalyse: {gelesen.Count} Abschnitt(e), {bilderGesamt} Bilder, {(int)Math.Round(tonGesamt)} s Ton", wo: "Videoanalyse");
                return text.Replace(KEIN_BEZUG, "").Trim() + "\n\n" + Uebersicht(videos, gelesen);
            }
            foreach (var aufruf in aufrufeJetzt)
            {
                var callId = aufruf.Text("call_id") ?? "";
                var args = JSON.Objekt(aufruf.Text("arguments") ?? "") ?? new JSONObjekt();
                object ausgabe;
                try
                {
                    // Nur echte Lesevorgänge zählen gegen das Leselimit; Ablehnungen begrenzt die Zahl der Züge.
                    var (g, liste) = await LesenAbschnitt(videos, args, aufrufe + 1, bilderGesamt, tonGesamt, zeige, ct);
                    aufrufe++;
                    gelesen.Add(g);
                    bilderGesamt += g.Bilder;
                    if (g.Ton) tonGesamt += g.Ende - g.Start;
                    ausgabe = liste;
                }
                catch (OperationCanceledException) { throw; }
                catch (VideoFehler e) { ausgabe = e.Message; }
                catch (Exception e)
                {
                    Log("fehler", "Videoanalyse: Lesen", wo: "Videoanalyse", fehler: e.Message, ursache: e);
                    ausgabe = "Dieser Abschnitt ließ sich nicht lesen (Dekodierfehler). Versuche einen anderen Abschnitt oder antworte mit dem bisher Gelesenen.";
                }
                var notiz = (args.Text("notiz") ?? "").Trim();
                // Ältere Medien schrumpfen auf Astras eigene Notiz: Die Anfrage bleibt klein, auch bei langen Analysen.
                while (medienStellen.Count >= MEDIEN_FENSTER)
                {
                    var (stelle, beschrieb) = medienStellen[0];
                    medienStellen.RemoveAt(0);
                    if (input[stelle] is JSONObjekt alt) alt["output"] = $"[{beschrieb} – Bilder und Ton aus dem Verlauf entfernt; deine Beobachtungen dazu stehen in deinen Notizen.]";
                }
                input.Add(new JSONObjekt { ["type"] = "function_call_output", ["call_id"] = callId, ["output"] = ausgabe });
                if (ausgabe is List<object?> l)
                {
                    var kopf = (l.FirstOrDefault() as JSONObjekt)?.Text("text") ?? "Abschnitt";
                    medienStellen.Add((input.Count - 1, kopf.Split(':')[0]));
                }
                if (notiz.Length > 0) Log("werkzeug", "Videoanalyse: Notiz " + notiz.Kappe(300), wo: "Videoanalyse");
            }
        }
        throw new VideoFehler("Die Videoanalyse hat ihr Leselimit erreicht, ohne zu antworten. Bitte die Frage enger fassen (etwa mit Zeitangabe).");
    }

    private static string Auftrag(IReadOnlyList<VideoVerweis> videos, string frage, string? bisher)
    {
        var b = new System.Text.StringBuilder();
        b.Append(videos.Count == 1 ? "Angehängtes Video:\n" : "Angehängte Videos:\n");
        for (var i = 0; i < videos.Count; i++)
        {
            var inf = videos[i].Info;
            b.Append($"{i + 1}. „{videos[i].Name}“: Länge {VideoQuelle.Zeit(inf.DauerMs / 1000.0, genau: true)} ({VideoQuelle.Zahl(inf.DauerMs / 1000.0, 1)} s), {inf.Breite}×{inf.Hoehe}");
            if (inf.Fps is { } f) b.Append($", etwa {VideoQuelle.Zahl(f, 0)} Bilder/s");
            b.Append(inf.HatTon ? ", mit Tonspur" : ", OHNE Tonspur").Append('\n');
        }
        // Zu lang: die erste Nachricht (Franks ursprüngliche Frage) bleibt, gekürzt wird in der Mitte.
        if (bisher != null)
        {
            var erste = bisher.Split('\n')[0];
            b.Append("\nBisheriger Austausch zu diesem Video:\n")
                .Append(bisher.Length <= 8000 ? bisher : erste[..Math.Min(1000, erste.Length)] + "\n[…]\n" + bisher[^7000..]).Append('\n');
        }
        b.Append("\nFranks ").Append(bisher != null ? "neue Nachricht" : "Frage").Append(": ")
            .Append(frage.Trim().Length == 0 ? "Was passiert in diesem Video? Fasse es zusammen." : frage.Trim());
        return b.ToString();
    }

    private static double Zahl(JSONObjekt a, string k, double vorgabe) => a.Zahl(k) is { } z && !double.IsNaN(z) ? z : vorgabe;

    /// <summary>Führt einen Leseaufruf aus. Rückgabe: was gelesen wurde und die Werkzeugausgabe (Bilder und Ton); Ablehnungen als VideoFehler.</summary>
    private static async Task<(Gelesen, List<object?>)> LesenAbschnitt(IReadOnlyList<VideoVerweis> videos, JSONObjekt a, int nr, int bilderBisher, double tonBisher,
                                                                    Action<string> zeige, CancellationToken ct)
    {
        if (nr > MAX_LESEN) throw new VideoFehler($"Abgelehnt: Leselimit von {MAX_LESEN} Aufrufen erreicht. Antworte jetzt mit dem bisher Gelesenen und nenne, was ungeprüft blieb.");
        var index = (int)Math.Clamp((a.Ganz("video") ?? 1) - 1, 0, videos.Count - 1);
        var v = videos[index];
        var dauer = v.Info.DauerMs / 1000.0;
        var start = Math.Clamp(Zahl(a, "start_sekunden", 0), 0, dauer);
        var ende = Math.Clamp(Zahl(a, "ende_sekunden", dauer), 0, dauer);
        if (ende - start < 0.05) throw new VideoFehler($"Abgelehnt: Der Abschnitt ist leer. Das Video ist {VideoQuelle.Zahl(dauer, 1)} s lang.");
        var rate = Math.Clamp(Zahl(a, "bilder_pro_sekunde", 0), 0, MAX_BILDRATE);
        var tonGewuenscht = a.Wahr("ton") ?? false;
        var anzahl = rate <= 0 ? 0 : (int)Math.Ceiling((ende - start) * rate - 1e-6);
        if (anzahl == 0 && !tonGewuenscht) throw new VideoFehler("Abgelehnt: Weder Bilder noch Ton angefordert.");
        if (anzahl > MAX_BILDER_JE_LESEN) throw new VideoFehler($"Abgelehnt: {anzahl} Bilder sind mehr als {MAX_BILDER_JE_LESEN} je Aufruf. Teile den Abschnitt oder senke bilder_pro_sekunde.");
        if (bilderBisher + anzahl > MAX_BILDER_GESAMT) throw new VideoFehler($"Abgelehnt: Das Bildbudget ({MAX_BILDER_GESAMT}) reicht nur noch für {MAX_BILDER_GESAMT - bilderBisher} Bilder.");
        var tonDauer = ende - start;
        if (tonGewuenscht && v.Info.HatTon && tonDauer > MAX_TON_JE_LESEN + 0.01) throw new VideoFehler($"Abgelehnt: Ton höchstens {(int)MAX_TON_JE_LESEN} s je Aufruf. Teile den Abschnitt.");
        if (tonGewuenscht && v.Info.HatTon && tonBisher + tonDauer > MAX_TON_GESAMT + 0.01) throw new VideoFehler($"Abgelehnt: Das Tonbudget ({(int)MAX_TON_GESAMT} s) reicht nur noch für {(int)(MAX_TON_GESAMT - tonBisher)} s.");
        var kante = (int)Math.Clamp(a.Ganz("bildkante") ?? STANDARD_KANTE, 256, 1024);
        var bereich = $"{VideoQuelle.Zeit(start)}–{VideoQuelle.Zeit(ende)}";
        var aus = new List<object?>();
        var bilder = anzahl == 0 ? new List<VideoBild>()
            : await VideoQuelle.Bilder(v.Pfad, v.Info, start, ende, rate, kante, (fertig, gesamt) => zeige($"Astra liest das Video: Bilder {bereich} ({fertig}/{gesamt})"), ct);
        var tonGelesen = false;
        var tonText = "";
        if (tonGewuenscht && !v.Info.HatTon) tonText = " Ton: Das Video hat keine Tonspur.";
        else if (tonGewuenscht)
        {
            zeige($"Astra liest das Video: Ton {bereich}");
            var ton = await Task.Run(() => VideoQuelle.Ton(v.Pfad, start, ende, ct), ct);
            if (ton == null) tonText = " Ton: Das Video hat keine Tonspur.";
            else
            {
                tonGelesen = true;
                aus.Add(new JSONObjekt { ["type"] = "input_text", ["text"] = $"Ton ab {VideoQuelle.Zeit(start, true)} ({VideoQuelle.Zahl(start, 1)} s) bis {VideoQuelle.Zeit(ende, true)}:" });
                aus.Add(new JSONObjekt { ["type"] = "input_audio", ["audio_url"] = ton.DataUrl });
            }
        }
        var kopf = $"Video {index + 1}, Abschnitt {bereich}: {bilder.Count} Bild(er)" + (tonGelesen ? " und Ton" : "") + "." + tonText +
            (anzahl > 0 && bilder.Count < anzahl ? $" {anzahl - bilder.Count} Bild(er) ließen sich nicht dekodieren." : "");
        var liste = new List<object?> { new JSONObjekt { ["type"] = "input_text", ["text"] = kopf } };
        foreach (var b in bilder)
        {
            liste.Add(new JSONObjekt { ["type"] = "input_text", ["text"] = $"Bild bei {VideoQuelle.Zeit(b.Sekunde, true)} ({VideoQuelle.Zahl(b.Sekunde, 2)} s)" });
            liste.Add(new JSONObjekt { ["type"] = "input_image", ["image_url"] = b.DataUrl });
        }
        liste.AddRange(aus);
        return (new Gelesen(index, start, ende, bilder.Count, rate, tonGelesen), liste);
    }

    /// <summary>Die Liste unter der Antwort: welche Abschnitte Astra wirklich angesehen bzw. angehört hat. Von der App, nicht vom Modell.</summary>
    private static string Uebersicht(IReadOnlyList<VideoVerweis> videos, List<Gelesen> gelesen)
    {
        var b = new System.Text.StringBuilder("—\nGeprüft mit GPT-6.3 Astra, abschnittsweise aus Einzelbildern und Ton");
        for (var i = 0; i < videos.Count; i++)
        {
            var v = videos[i];
            var g = gelesen.Where(x => x.Video == i).ToList();
            b.Append('\n').Append(videos.Count > 1 ? $"{i + 1}. „{v.Name}“ " : "").Append($"(Länge {VideoQuelle.Zeit(v.Info.DauerMs / 1000.0)}): ");
            if (g.Count == 0) { b.Append("nicht gelesen."); continue; }
            var bilder = string.Join(", ", g.Where(x => x.Bilder > 0).OrderBy(x => x.Start).Select(x => $"{VideoQuelle.Zeit(x.Start)}–{VideoQuelle.Zeit(x.Ende)} {Rate(x.Rate)}"));
            b.Append("Bilder ").Append(bilder.Length == 0 ? "keine" : bilder);
            b.Append(" · Ton ");
            if (!v.Info.HatTon) b.Append("keine Tonspur");
            else
            {
                var ton = Zusammen(g.Where(x => x.Ton).Select(x => (x.Start, x.Ende)));
                b.Append(ton.Count == 0 ? "nicht angehört" : string.Join(", ", ton.Select(t => $"{VideoQuelle.Zeit(t.Start)}–{VideoQuelle.Zeit(t.Ende)}")));
                var gehoert = ton.Sum(t => t.Ende - t.Start);
                if (gehoert < v.Info.DauerMs / 1000.0 - 1) b.Append(" (Rest nicht angehört)");
            }
            b.Append('.');
        }
        return b.ToString();
    }

    private static string Rate(double r) => r >= 1 ? (r % 1.0 == 0.0 ? ((int)r).ToString() : VideoQuelle.Zahl(r, 1)) + "/s" : $"alle {(int)Math.Round(1 / r)} s";

    private static List<(double Start, double Ende)> Zusammen(IEnumerable<(double Start, double Ende)> teile)
    {
        var aus = new List<(double Start, double Ende)>();
        foreach (var t in teile.OrderBy(x => x.Start))
        {
            if (aus.Count > 0 && t.Start <= aus[^1].Ende + 0.5) aus[^1] = (aus[^1].Start, Math.Max(aus[^1].Ende, t.Ende));
            else aus.Add(t);
        }
        return aus;
    }
}
