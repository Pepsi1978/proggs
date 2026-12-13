using System.Globalization;
using System.Net.Sockets;
using System.Text.RegularExpressions;

namespace JarvisWindows;

/// <summary>Lesend, ändernd, kostend oder löschend (`SunoWerkzeuge.Klasse` am Mac; als Enum hier eigener Name, weil die Methode `Klasse` heißt).</summary>
public enum SunoKlasse { Lesen, Aendern, Kosten, Loeschen }

public static class SunoKlasseHilfe
{
    public static string Wort(this SunoKlasse k) => k switch
    {
        SunoKlasse.Lesen => "lesen", SunoKlasse.Aendern => "ändert", SunoKlasse.Kosten => "kostet", _ => "löscht",
    };

    public static bool Schutz(this SunoKlasse k) => k == SunoKlasse.Kosten || k == SunoKlasse.Loeschen;
}

/// <summary>Franks Suno-Konto über den offiziellen Suno-MCP, wie SunoFaehigkeit.kt am Handy (1.8.1025). Jarvis bietet ALLE Werkzeuge an, die der
/// Server für dieses Konto meldet (Bibliothek, Suche, Analyse, Downloads, Musik erzeugen und bearbeiten, Credits, Verwaltung), ohne sie fest
/// zu kennen: Das Verzeichnis steht kompakt in den Hinweisen, die Einzelheiten liefert `suno_werkzeuge`, ausgeführt wird über
/// `suno_ausfuehren`. Zwei Werkzeuge statt sechzig halten die Anweisung jedes Gesprächs klein.
///
/// Schutz: Lesen läuft sofort. Alles, was Credits oder das Download-Kontingent verbraucht oder etwas löscht, braucht einen ersten Aufruf
/// (Jarvis nennt Frank Kosten und Credit-Stand) und danach Franks ausdrückliches Ja mit denselben Argumenten. Nur im Gespräch mit Frank,
/// nie im Agentenkanal oder in Helfer-Aufträgen.</summary>
public static class SunoWerkzeuge
{
    public static readonly HashSet<string> Namen = new() { "suno_werkzeuge", "suno_ausfuehren" };

    private static readonly HashSet<string> LeseWorte = new() { "list", "get", "search", "find", "read", "retrieve", "fetch", "show", "describe", "lookup", "query", "info", "status",
        "check", "view", "browse", "whoami", "listen", "play", "playback", "details", "detail", "balance", "credits", "credit", "usage", "quota", "me", "profile", "liked" };
    /// <summary>Reine Tätigkeitswörter, die Credits kosten können, auch neben einem Leseverb.</summary>
    private static readonly HashSet<string> KostenVerben = new() { "generate", "create", "compose", "make", "extend", "remix", "mashup", "remaster", "replace", "render", "separate", "split",
        "buy", "purchase", "subscribe", "upgrade", "spend", "inspire", "regenerate", "redo", "retry", "continue" };
    /// <summary>Wörter, die als Hauptwort auch lesend vorkommen (generation, upload, export, cover, stems …): nur ohne Leseverb kostend.</summary>
    private static readonly HashSet<string> KostenSchwach = new() { "generation", "generations", "upload", "uploads", "export", "exports", "cover", "covers", "stem", "stems", "sample", "persona",
        "voice", "video", "image", "artwork", "midi", "speech", "sound", "sounds", "visual", "visuals" };
    /// <summary>Lesende Download-Werkzeuge (Kontingent, Verlauf) verbrauchen nichts; alles andere mit download zählt gegen das Kontingent.</summary>
    private static readonly HashSet<string> DownloadLesend = new() { "list", "quota", "remaining", "limit", "limits", "usage", "history", "count", "status" };
    /// <summary>Beschreibung spricht vom Verbrauch von Credits oder Kontingent.</summary>
    private static readonly Regex KostenText = new(
        @"(costs?|consumes?|spends?|uses?|charges?|deducts?|requires?)\b[^.]{0,40}\b(credits?|download quota|downloads? left)|credits?\b[^.]{0,20}\b(cost|per|each|charged|deducted|required)",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant | RegexOptions.Compiled);
    /// <summary>Verneinte Kostenangaben („uses no credits“, „free of charge“): kein Hinweis auf Verbrauch.</summary>
    private static readonly Regex KeineKosten = new(
        @"\b(no|zero|without( using| spending)?|does not (cost|use|consume)|doesn't (cost|use|consume)|never (costs?|uses?|consumes?))\b[^.]{0,20}\bcredits?|free of charge",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant | RegexOptions.Compiled);
    private static readonly HashSet<string> LoeschWorte = new() { "delete", "remove", "trash", "destroy", "purge", "unpublish", "clear", "erase" };
    private static readonly HashSet<string> OrdnenWorte = new() { "playlist", "playlists", "workspace", "workspaces", "folder", "folders", "tag", "tags", "like", "likes", "unlike", "favorite",
        "favourite", "rename", "title", "visibility", "pin", "unpin", "move", "reorder", "metadata" };
    private static readonly string[] AnlegenWorte = { "create", "make" };
    private static readonly string[] SammlungWorte = { "playlist", "playlists", "workspace", "workspaces", "folder", "folders" };
    private static readonly HashSet<string> KostenVerbenOhneAnlegen = KostenVerben.Except(AnlegenWorte).ToHashSet();

    /// <summary>Wortteile eines Werkzeugnamens (snake_case, Punkte, Bindestriche, camelCase).</summary>
    public static List<string> Woerter(string name)
    {
        var getrennt = Regex.Replace(name, "([a-z0-9])([A-Z])", "$1_$2").ToLowerInvariant();
        var woerter = new List<string>();
        var aktuell = new System.Text.StringBuilder();
        foreach (var c in getrennt)
        {
            if (c < 128 && char.IsLetterOrDigit(c)) { aktuell.Append(c); continue; }
            if (aktuell.Length > 0) { woerter.Add(aktuell.ToString()); aktuell.Clear(); }
        }
        if (aktuell.Length > 0) woerter.Add(aktuell.ToString());
        return woerter.Where(w => w != "suno" && w != "mcp").ToList();
    }

    /// <summary>Sunos eigene Bestätigungsfelder: setzt nie das Modell, sondern Jarvis selbst nach Franks Ja.</summary>
    private static readonly string[] Bestaetigungsfelder = { "confirm", "confirmed", "confirmation" };

    /// <summary>Ist das Schema-Feld ein Wahrheitswert (auch als Typliste wie ["boolean", "null"])?</summary>
    private static bool IstWahrheitswert(JSONObjekt? feld)
    {
        if (feld == null || !feld.TryGetValue("type", out var typ)) return false;
        if (typ is string s) return s == "boolean";
        return typ is System.Collections.IEnumerable liste && liste.Cast<object?>().Any(x => x as string == "boolean");
    }

    /// <summary>Verlangt das Werkzeug selbst eine Bestätigung (boolesches confirm-Feld)? Dann hält Suno es für heikel.</summary>
    private static bool MitBestaetigungsfeld(JSONObjekt t)
    {
        if (t.Obj("inputSchema")?.Obj("properties") is not { } felder) return false;
        return Bestaetigungsfelder.Any(f => IstWahrheitswert(felder.Obj(f)));
    }

    /// <summary>Lesend, ändernd, kostend oder löschend: nach Server-Angaben, Bestätigungsfeld, Beschreibung und Wortteilen des Namens.
    /// Was sich nicht sicher einordnen lässt, gilt als kostend und braucht Franks Ja.</summary>
    public static SunoKlasse Klasse(JSONObjekt t)
    {
        var w = Woerter(t.Text("name") ?? "").ToHashSet();
        var ann = t.Obj("annotations");
        var nurLesen = ann?.Wahr("readOnlyHint") == true;
        var zerstoerend = ann?.Wahr("destructiveHint") == true;
        var beschreibung = t.Text("description") ?? "";
        var lesend = w.Overlaps(LeseWorte);
        // Lesende Werkzeuge („check your remaining credits“) und verneinte Angaben zählen nicht als Kostenhinweis.
        var beschreibungKostet = !nurLesen && !lesend && KostenText.IsMatch(beschreibung) && !KeineKosten.IsMatch(beschreibung);
        var bestaetigungsfeld = MitBestaetigungsfeld(t);
        var loescht = w.Overlaps(LoeschWorte);
        // Ein Lesewort im Namen („get_stems“) schützt nicht: Schwache Kostenwörter und eine ausdrückliche Kostenangabe („costs 10 credits“)
        // zählen auch dann, nur Sunos eigenes readOnlyHint hebt sie auf. Im Zweifel geschützt.
        var kostet = beschreibungKostet || bestaetigungsfeld || w.Overlaps(KostenVerben)
            || (!nurLesen && w.Overlaps(KostenSchwach))
            || (!nurLesen && AusdruecklicheKosten.IsMatch(beschreibung) && !KeineKosten.IsMatch(beschreibung))
            || ((w.Contains("download") || w.Contains("downloads")) && !(lesend && w.Overlaps(DownloadLesend)));
        // Kostet und löscht zugleich („remove_vocals“, delete mit confirm): als löschend fragen, die Rückfrage nennt dann beides.
        if (kostet)
        {
            // Eine Playlist oder einen Workspace anlegen kostet nichts, sofern nichts anderes auf Kosten deutet.
            if (!beschreibungKostet && !bestaetigungsfeld && w.Overlaps(AnlegenWorte) && w.Overlaps(SammlungWorte) && !w.Overlaps(KostenVerbenOhneAnlegen))
                return loescht ? SunoKlasse.Loeschen : SunoKlasse.Aendern;
            return loescht || zerstoerend ? SunoKlasse.Loeschen : SunoKlasse.Kosten;
        }
        if (loescht || zerstoerend) return SunoKlasse.Loeschen;
        if (nurLesen || lesend) return SunoKlasse.Lesen;
        if (w.Overlaps(OrdnenWorte)) return SunoKlasse.Aendern;
        return SunoKlasse.Kosten;
    }

    /// <summary>Ausdrückliche Kostenangabe mit Menge („costs 10 credits“, „verbraucht 5 Credits“), anders als „check your remaining credits“.</summary>
    private static readonly Regex AusdruecklicheKosten = new(@"\b(costs?|consumes?|spends?|deducts?|charges?|uses?|kostet|verbraucht|bucht)\s+(\d+|one|two|several|some|a few|ein|zwei|mehrere)\s+(\w+\s+)?credits?\b",
        RegexOptions.IgnoreCase | RegexOptions.Compiled);

    private static readonly Regex Leerraum = new(@"\s+", RegexOptions.Compiled);

    public static string Kurz(string s, int max)
    {
        var t = Leerraum.Replace(s, " ").Trim();
        return t.Length <= max ? t : t.Kappe(max - 1).Trim() + "…";
    }

    /// <summary>Gleiche Argumente unabhängig von der Reihenfolge der Felder.</summary>
    public static string Normiert(object? v)
    {
        switch (v)
        {
            case null: return "null";
            case IDictionary<string, object?> o:
                return "{" + string.Join(",", o.Keys.OrderBy(k => k, StringComparer.Ordinal).Select(k => JSON.Text(k) + ":" + Normiert(o[k]))) + "}";
            case string s: return JSON.Text(s);
            case bool b: return b ? "true" : "false";
            case int i: return i.ToString(CultureInfo.InvariantCulture);
            case long l: return l.ToString(CultureInfo.InvariantCulture);
            case float f: return Zahl(f);
            case double d: return Zahl(d);
            case decimal m: return Zahl((double)m);
            case System.Collections.IEnumerable a: return "[" + string.Join(",", a.Cast<object?>().Select(Normiert)) + "]";
            default: return v.ToString() ?? "";
        }
    }

    private static string Zahl(double d)
        => d == Math.Round(d) && double.IsFinite(d) && Math.Abs(d) < 9e15 ? ((long)d).ToString(CultureInfo.InvariantCulture) : d.ToString("R", CultureInfo.InvariantCulture);

    private static string NichtVerbundenText()
        => "Suno ist nicht verbunden. Frank verbindet sein Konto in Jarvis unter Einstellungen → Konten und APIs, Bereich Suno.";

    /// <summary>Für die feste Anweisung jedes Gesprächs (wie `hinweise` am Handy): das Verzeichnis der Suno-Werkzeuge mit Art.</summary>
    public static async Task<string> Hinweise()
    {
        if (!SunoKonto.Shared.Verbunden)
            return "SUNO: Suno ist noch nicht verbunden. Bittet Frank um etwas mit Suno, sag ihm, dass er sein Konto in Jarvis unter Einstellungen → Konten und APIs, Bereich Suno verbindet.";
        if (SunoMcp.Shared.Veraltet()) _ = Task.Run(() => SunoMcp.Shared.BeiBedarfAktualisieren());
        var t = "SUNO: Franks Suno-Konto (Musik). Für alles rund um seine Suno-Songs, Playlists, Bibliothek, Songanalyse, Downloads, neue Musik, Credits und sein Konto nutzt du suno_ausfuehren mit dem passenden Suno-Werkzeug. ";
        t += "Kennst du die Eingaben eines Werkzeugs nicht genau, lies sie zuerst mit suno_werkzeuge (werkzeug=<name>). ";
        t += "[lesen] führst du sofort aus. [ändert] ordnet die Bibliothek ohne Kosten: ausführen, wenn Frank es verlangt. ";
        t += "[kostet] verbraucht Credits oder das Download-Kontingent (Free 7 Downloads insgesamt, Pro 20, Premier 60 im Monat; eine Generierung kostet meist 10 Credits für zwei Songs), [löscht] entfernt etwas: ";
        t += "Diese rufst du zuerst ohne bestaetigt auf, nennst Frank Kosten und Credit-Stand aus der Antwort, beendest damit deine Antwort und rufst erst nach seinem ausdrücklichen Ja in seiner nächsten Nachricht mit denselben Argumenten und bestaetigt=true auf. ";
        t += "Erzeugte Songs brauchen oft etwas Zeit: Meldet Suno einen laufenden Auftrag, frag später mit dem passenden Lese-Werkzeug nach. Links aus Suno gibst du als Link weiter.\n";
        if (SunoMcp.Shared.Liste() is not { Werkzeuge.Count: > 0 } liste)
            return t + "Das Werkzeugangebot ist noch nicht gelesen: rufe suno_werkzeuge mit frisch=true auf.";
        t += "Suno-Werkzeuge dieses Kontos:\n";
        foreach (var w in liste.Werkzeuge)
        {
            var beschr = w.Text("description") is { Length: > 0 } b ? b : (w.Text("title") ?? "");
            t += $"- {w.Text("name") ?? ""} [{Klasse(w).Wort()}]: {Kurz(beschr, 170)}\n";
        }
        if (liste.Anleitung.Length > 0) t += $"Hinweise des Suno-Servers: {Kurz(liste.Anleitung, 900)}\n";
        return t;
    }

    public static readonly IReadOnlyList<LokalesWerkzeug> Alle = new[]
    {
        new LokalesWerkzeug(new WerkzeugDefinition(
            "suno_werkzeuge",
            "Jarvis: Was Franks Suno-Konto über den offiziellen Suno-MCP kann. Ohne werkzeug: alle Suno-Werkzeuge mit Art (lesen, ändert, kostet, löscht) und Beschreibung. " +
                "Mit werkzeug: dessen vollständige Beschreibung und Eingabe-Schema für suno_ausfuehren. frisch=true liest das Angebot neu bei Suno (nach der Anmeldung oder wenn ein Werkzeug fehlt).",
            new JSONObjekt
            {
                ["type"] = "object",
                ["properties"] = new JSONObjekt
                {
                    ["werkzeug"] = new JSONObjekt { ["type"] = "string", ["description"] = "Optional: Name eines Suno-Werkzeugs für dessen Einzelheiten." },
                    ["frisch"] = new JSONObjekt { ["type"] = "boolean", ["description"] = "true = Angebot jetzt neu bei Suno lesen." },
                },
                ["required"] = new List<object?>(),
            }), a => AstraPflicht.Pruefen("Die Arbeit mit Suno") is { } nein ? Task.FromResult(nein) : WerkzeugeZeigen(a)),
        new LokalesWerkzeug(new WerkzeugDefinition(
            "suno_ausfuehren",
            "Jarvis: Führt ein Werkzeug von Franks Suno-Konto aus (Bibliothek lesen und suchen, Songs und Playlists verwalten, Songs analysieren, herunterladen, " +
                "Musik erzeugen, verlängern, covern, remixen, Stems, Credits und Konto). werkzeug = exakter Name aus der Liste, argumente = Eingaben nach dessen Schema. " +
                "Werkzeuge mit Kosten oder Löschen: erst ohne bestaetigt aufrufen, Frank Kosten und Credit-Stand nennen, nach seinem ausdrücklichen Ja in seiner nächsten Nachricht mit denselben Argumenten und bestaetigt=true.",
            new JSONObjekt
            {
                ["type"] = "object",
                ["properties"] = new JSONObjekt
                {
                    ["werkzeug"] = new JSONObjekt { ["type"] = "string", ["description"] = "Exakter Name des Suno-Werkzeugs." },
                    ["argumente"] = new JSONObjekt { ["type"] = "object", ["description"] = "Eingaben für das Suno-Werkzeug nach seinem Schema; leer, wenn es keine braucht.", ["additionalProperties"] = true },
                    ["bestaetigt"] = new JSONObjekt { ["type"] = "boolean", ["description"] = "Nur bei Werkzeugen mit Kosten oder Löschen: true erst, nachdem Frank nach der Kostenfrage in seiner nächsten Nachricht ausdrücklich Ja gesagt hat." },
                },
                ["required"] = new List<object?> { "werkzeug" },
                ["additionalProperties"] = false,
            }), a => AstraPflicht.Pruefen("Die Arbeit mit Suno") is { } nein ? Task.FromResult(nein) : Ausfuehren(a)),
    };

    private static WerkzeugErgebnis? NurImGespraech()
        => AgentenKanal.ImLauf ? new WerkzeugErgebnis("Suno nutzt Jarvis nur im Gespräch mit Frank, nicht im Agentenkanal oder in Hintergrund-Aufträgen.", true) : null;

    private static JSONObjekt? Finde(List<JSONObjekt> werkzeuge, string name)
        => werkzeuge.FirstOrDefault(w => w.Text("name") == name) ?? werkzeuge.FirstOrDefault(w => string.Equals(w.Text("name"), name, StringComparison.OrdinalIgnoreCase));

    private static async Task<WerkzeugErgebnis> WerkzeugeZeigen(JSONObjekt a)
    {
        // Der Stopp-Knopf bricht auch laufende Suno-Anfragen ab (JarvisAgent.FuehreAus setzt ihn vor dem Werkzeug).
        var ct = Shell.Abbruch.Value;
        if (NurImGespraech() is { } g) return g;
        if (!SunoKonto.Shared.Verbunden) return new WerkzeugErgebnis(NichtVerbundenText(), true);
        SunoMcp.WerkzeugListe liste;
        try
        {
            if (a.Wahr("frisch") == true) liste = await SunoMcp.Shared.WerkzeugeAktualisieren(ct);
            else if (SunoMcp.Shared.Liste() is { } l) liste = l;
            else liste = await SunoMcp.Shared.WerkzeugeAktualisieren(ct);
        }
        catch (Exception ex) { return Fehler("Das Suno-Werkzeugangebot ließ sich nicht lesen", ex); }
        var gesucht = (a.Text("werkzeug") ?? "").Trim();
        var namen = string.Join(", ", liste.Werkzeuge.Select(w => w.Text("name") ?? ""));
        if (gesucht.Length > 0)
        {
            if (Finde(liste.Werkzeuge, gesucht) is not { } t) return new WerkzeugErgebnis($"Suno hat kein Werkzeug „{gesucht}“. Vorhanden: {namen}.", true);
            var s = $"{t.Text("name") ?? ""} [{Klasse(t).Wort()}]";
            if (t.Text("title") is { Length: > 0 } titel) s += $" – {titel}";
            s += $"\n{t.Text("description") ?? ""}\nEingabe-Schema: {JSON.Text(t.Obj("inputSchema") ?? new JSONObjekt())}";
            if (t.Obj("annotations") is { } ann) s += $"\nServer-Angaben: {JSON.Text(ann)}";
            return new WerkzeugErgebnis(s);
        }
        var text = $"{liste.Werkzeuge.Count} Suno-Werkzeuge" + (liste.Server.Length == 0 ? "" : $" ({liste.Server})") + ":\n";
        foreach (var t in liste.Werkzeuge) text += $"- {t.Text("name") ?? ""} [{Klasse(t).Wort()}]: {Kurz(t.Text("description") ?? "", 300)}\n";
        return new WerkzeugErgebnis(text);
    }

    /// <summary>Ausstehende Kosten- und Löschaufrufe: Ein Ja gilt erst nach einem ersten Aufruf mit denselben Argumenten und nur in Franks direkt
    /// nächster Nachricht desselben Gesprächs (`JarvisAgent.AktuelleFranksNachricht`): Das Modell kann sich nicht im selben Zug selbst bestätigen, und
    /// ein „Nein“ oder eine andere Nachricht dazwischen lässt die Vormerkung verfallen. Ohne Nachrichtenkennung läuft nie etwas Kostenpflichtiges.</summary>
    private static readonly Dictionary<string, (DateTime Zeit, JarvisAgent.FranksNachricht Nachricht)> Ausstehend = new();

    private static async Task<WerkzeugErgebnis> Ausfuehren(JSONObjekt a)
    {
        var ct = Shell.Abbruch.Value;
        if (NurImGespraech() is { } g) return g;
        if (!SunoKonto.Shared.Verbunden) return new WerkzeugErgebnis(NichtVerbundenText(), true);
        var name = (a.Text("werkzeug") ?? "").Trim();
        if (name.Length == 0) return new WerkzeugErgebnis("Welches Suno-Werkzeug? Gib werkzeug an.", true);
        var argumente = a.Obj("argumente") ?? (a.Text("argumente") is { } roh ? JSON.Objekt(roh) : null) ?? new JSONObjekt();
        SunoMcp.WerkzeugListe liste;
        try
        {
            if (SunoMcp.Shared.Liste() is { } l && Finde(l.Werkzeuge, name) != null) liste = l;
            else liste = await SunoMcp.Shared.WerkzeugeAktualisieren(ct);
        }
        catch (Exception ex) { return Fehler("Das Suno-Werkzeugangebot ließ sich nicht lesen", ex); }
        if (Finde(liste.Werkzeuge, name) is not { } t)
            return new WerkzeugErgebnis($"Suno hat kein Werkzeug „{name}“. Vorhanden: {string.Join(", ", liste.Werkzeuge.Select(w => w.Text("name") ?? ""))}.", true);
        var echterName = t.Text("name") ?? name;
        var k = Klasse(t);
        var senden = argumente;
        if (k.Schutz())
        {
            var bestaetigt = a.Wahr("bestaetigt") == true;
            // Anmeldung und Sitzung vorher sicherstellen: Ein Netzfehler hier ist eindeutig (nichts gesendet) und verbraucht Franks Ja nicht.
            if (bestaetigt)
            {
                try { await SunoMcp.Shared.Bereit(ct); }
                catch (Exception ex) { return Fehler($"Suno ist gerade nicht erreichbar, {echterName} wurde nicht gesendet", ex); }
            }
            // Sunos eigene Bestätigungsfelder setzt bei geschützten Werkzeugen nie das Modell: Jarvis setzt sie selbst, und nur nach Franks Ja.
            var ohneBestaetigung = new JSONObjekt(argumente);
            foreach (var f in Bestaetigungsfelder) ohneBestaetigung.Remove(f);
            if (JarvisAgent.AktuelleFranksNachricht is not { } nachricht)
                return new WerkzeugErgebnis($"Nicht ausgeführt: {echterName} kostet Credits oder löscht etwas und geht nur im Gespräch mit Frank (Chat oder Sprache), nicht im Hintergrund.", true);
            var schluessel = nachricht.Gespraech.ToString().ToUpperInvariant() + "|" + echterName + "|" + Normiert(ohneBestaetigung);
            var jetzt = DateTime.Now;
            bool freigegeben;
            lock (Ausstehend)
            {
                foreach (var alt in Ausstehend.Where(x => (jetzt - x.Value.Zeit).TotalSeconds > 20 * 60).Select(x => x.Key).ToList()) Ausstehend.Remove(alt);
                var hat = Ausstehend.TryGetValue(schluessel, out var vorgemerkt);
                var direktDanach = hat && vorgemerkt.Nachricht.Gespraech == nachricht.Gespraech && nachricht.Nummer == vorgemerkt.Nachricht.Nummer + 1;
                if (!bestaetigt || !direktDanach)
                {
                    // Frage der aktuellen Nachricht zuordnen: Nur Franks nächste Nachricht kann sie bestätigen.
                    if (!hat || vorgemerkt.Nachricht != nachricht) Ausstehend[schluessel] = (jetzt, nachricht);
                    freigegeben = false;
                }
                else
                {
                    Ausstehend.Remove(schluessel);
                    freigegeben = true;
                }
            }
            if (!freigegeben)
            {
                var s = $"Noch nicht ausgeführt: {echterName}" + (k == SunoKlasse.Loeschen ? " löscht oder entfernt etwas in Franks Suno-Konto (kann auch Credits kosten). " : " verbraucht Suno-Credits oder das Download-Kontingent. ");
                s += $"Beschreibung: {Kurz(t.Text("description") ?? "", 400)} ";
                if (await Kontostand(ct) is { } stand) s += $"Aktueller Stand des Kontos: {stand} ";
                s += "Frag Frank jetzt in einem Satz, ob du das wirklich tun sollst (mit den Kosten, soweit bekannt), beende damit deine Antwort und ruf erst nach seinem ausdrücklichen Ja in seiner nächsten Nachricht suno_ausfuehren mit denselben Argumenten und bestaetigt=true auf.";
                if (bestaetigt) s += " (Die Bestätigung gilt noch nicht: Sie muss aus Franks nächster Nachricht nach dieser Rückfrage kommen.)";
                return new WerkzeugErgebnis(s);
            }
            // Frank hat ja gesagt: Verlangt das Suno-Werkzeug selbst eine Bestätigung, ist sie damit gegeben (keine zweite Rückfrage).
            // Andere Bestätigungsfelder (Text, Auswahl) behalten den Wert des Modells, sonst fehlte Suno ein Pflichtfeld.
            var felder = t.Obj("inputSchema")?.Obj("properties");
            senden = ohneBestaetigung;
            foreach (var f in Bestaetigungsfelder)
            {
                if (felder == null || !felder.ContainsKey(f)) continue;
                if (IstWahrheitswert(felder.Obj(f))) senden[f] = true;
                else if (argumente.TryGetValue(f, out var v)) senden[f] = v;
            }
        }
        try
        {
            var r = await SunoMcp.Shared.Aufrufen(echterName, senden, ct);
            var istFehler = r.Wahr("isError") == true;
            Log("werkzeug", $"Suno: {echterName} ({k.Wort()}){(istFehler ? " meldet Fehler" : "")}", wo: "Suno");
            return new WerkzeugErgebnis(ErgebnisText(r), istFehler);
        }
        catch (Exception ex) when (k.Schutz() && Netzabbruch(ex, ct))
        {
            // Netzabbruch nach dem Absenden: Suno kann den Auftrag angenommen und Credits abgebucht haben. Nie blind wiederholen.
            Log("fehler", $"Suno: {echterName} Verbindung abgebrochen", wo: "Suno", ursache: ex, melden: false);
            return new WerkzeugErgebnis($"Ergebnis unklar: Die Verbindung zu Suno brach während {echterName} ab. Suno hat den Auftrag womöglich trotzdem angenommen und Credits verbraucht. " +
                "Nicht wiederholen, sondern zuerst mit einem Lese-Werkzeug (Bibliothek, letzte Songs, Credits) prüfen, ob er angekommen ist, und Frank das so sagen.", true);
        }
        catch (Exception ex) { return Fehler($"Suno-Werkzeug {echterName} gescheitert", ex); }
    }

    /// <summary>Entspricht URLError außer .cancelled am Mac: Netz- und Zeitfehler, nicht Franks Stopp.</summary>
    /// Dazu Serverfehler 5xx und eine fehlende Antwort nach dem Absenden: Auch dann kann Suno den Auftrag angenommen haben.
    private static bool Netzabbruch(Exception ex, CancellationToken ct)
        => !ct.IsCancellationRequested && (ex is HttpRequestException or IOException or TimeoutException or SocketException or OperationCanceledException
            || ex is SunoMcp.Fehler { AusgangUnklar: true });

    /// <summary>Credit- und Kontingentstand über ein lesendes Konto-Werkzeug ohne Pflichtangaben, falls Suno eins anbietet.</summary>
    private static async Task<string?> Kontostand(CancellationToken ct)
    {
        var kandidaten = (SunoMcp.Shared.Liste()?.Werkzeuge ?? new List<JSONObjekt>())
            .Where(w => Klasse(w) == SunoKlasse.Lesen && (w.Obj("inputSchema")?.Liste("required")?.Count ?? 0) == 0)
            .Select(w => w.Text("name")).OfType<string>().ToList();
        // Erst Credits und Kontingent, dann allgemeine Konto-Werkzeuge.
        var name = new[] { "credit", "balance", "quota", "usage", "billing", "subscription", "account" }
            .Select(stichwort => kandidaten.FirstOrDefault(n => n.ToLowerInvariant().Contains(stichwort) && !n.ToLowerInvariant().Contains("song")))
            .FirstOrDefault(n => n != null);
        if (name == null) return null;
        // Höchstens 15 s: Wer zuerst fertig ist, gewinnt; ein hängender Aufruf wird abgebrochen, ohne die Kostenfrage aufzuhalten.
        using var abbruch = CancellationTokenSource.CreateLinkedTokenSource(ct);
        var aufruf = SunoMcp.Shared.Aufrufen(name, new JSONObjekt(), abbruch.Token);
        _ = aufruf.ContinueWith(x => _ = x.Exception, TaskContinuationOptions.OnlyOnFaulted);
        JSONObjekt? r = null;
        if (await Task.WhenAny(aufruf, Task.Delay(TimeSpan.FromSeconds(15), CancellationToken.None)) == aufruf && aufruf.IsCompletedSuccessfully) r = aufruf.Result;
        else abbruch.Cancel();
        if (r == null || r.Wahr("isError") == true) return null;
        return Kurz(ErgebnisText(r), 600);
    }

    /// <summary>Das MCP-Ergebnis als Text fürs Modell: Texte, Links, eingebettete Ressourcen, sonst die strukturierte Antwort.</summary>
    public static string ErgebnisText(JSONObjekt r)
    {
        var teile = new List<string>();
        foreach (var c in r.Objekte("content"))
        {
            switch (c.Text("type"))
            {
                case "text":
                    if (c.Text("text") is { } t && t.Trim().Length > 0) teile.Add(t);
                    break;
                case "resource_link":
                    var n = c.Text("name") is { Length: > 0 } nn ? nn : (c.Text("title") ?? "");
                    var mime = c.Text("mimeType") is { Length: > 0 } m ? $" ({m})" : "";
                    teile.Add($"Link: {n} {c.Text("uri") ?? ""}".Trim() + mime);
                    break;
                case "resource":
                    if (c.Obj("resource") is { } res)
                    {
                        var rt = res.Text("text") ?? "";
                        teile.Add(rt.Length == 0 ? $"Datei: {res.Text("uri") ?? ""} ({res.Text("mimeType") ?? ""})" : rt);
                    }
                    break;
                case "image": teile.Add($"(Bild {c.Text("mimeType") ?? ""}, hier nicht angezeigt)"); break;
                case "audio": teile.Add($"(Audio {c.Text("mimeType") ?? ""}, hier nicht abspielbar)"); break;
            }
        }
        if (r.Obj("structuredContent") is { } struktur && string.Concat(teile).Length < 40) teile.Add(JSON.Text(struktur));
        var text = string.Join("\n", teile);
        if (text.Trim().Length == 0)
            text = r.Wahr("isError") == true ? "Suno meldet einen Fehler ohne Text." : "Suno hat ohne Inhalt geantwortet (erledigt).";
        return text.Length > 24_000 ? text.Kappe(24_000) + "\n… (gekürzt)" : text;
    }

    private static WerkzeugErgebnis Fehler(string was, Exception ex)
    {
        if (ex is SunoKonto.NichtVerbunden n) return new WerkzeugErgebnis(n.Message.Length > 0 ? n.Message : NichtVerbundenText(), true);
        Log("fehler", $"Suno: {was}", wo: "Suno", ursache: ex, melden: false);
        return new WerkzeugErgebnis($"{was}: {ex.Message}", true);
    }
}
