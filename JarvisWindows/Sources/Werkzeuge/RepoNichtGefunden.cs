namespace JarvisWindows;

/// <summary>
/// Antwort für repo_lesen am PC, wenn eine angefragte Datei oder ein Ordner im Repo nicht existiert, wie RepoNichtGefunden am Handy (1.8.1081).
///
/// Hintergrund (15.12.2026): Ein Modell riet einen Pfad, den es im Repo nicht gibt, und bekam nur einen Fehler ohne Korrekturhilfe.
/// Ein falscher Pfad ist eine Eingabe des Modells, kein Fehler von Jarvis: Es bekommt eine normale Antwort mit dem Pfad und den
/// vorhandenen Einträgen des nächsten Ordners darüber. Gibt es den Pfad doch (etwa ein Symlink nach außen), liefert <see cref="Text"/> null und
/// der Aufrufer meldet den ursprünglichen Fehler. Die Einträge kommen nur aus git (Index bzw. Stand des Zweigs), nie aus dem Dateisystem:
/// sonst stünden unversionierte Namen wie .env im Hinweis.
/// </summary>
public static class RepoNichtGefunden
{
    public const int EintraegeHoechstens = 40;
    public const int GleichnamigHoechstens = 10;
    /// <summary>Ende der ersten Zeile; am PC liest Jarvis das Repo selbst, deshalb nicht „GitHub“ wie am Handy.</summary>
    public const string ErsteZeileEnde = " nicht (im Repo nicht gefunden).";
    /// <summary>Knapp unter der Sammelgrenze von Shell.Prozess (2 MB): Wird sie erreicht, fehlt das Ende der Liste.</summary>
    private const int GekuerztAb = 1_990_000;

    /// <summary>
    /// Hinweis statt Fehler bei geratenem Pfad. [git] führt git mit diesen Argumenten im Repo aus (Exit-Code, Ausgabe; Zeitüberschreitung
    /// als Code ungleich 0). [zweig] leer = Stand am PC (Index). null = git versagt oder den Pfad gibt es doch; dann bleibt der ursprüngliche Fehler.
    /// </summary>
    public static async Task<string?> Hinweis(string roh, string zweig, Func<string[], Task<(int Code, string Ausgabe)>> git)
    {
        try
        {
            // „./Jarvis//x.kt“ wie „Jarvis/x.kt“: sonst wäre „.“ der Projektordner und der Hinweis nennt nichts.
            var pfad = string.Join("/", roh.Replace('\\', '/').Split('/').Where(t => t.Length > 0 && t != "."));
            if (pfad.Length == 0) return null;
            var name = zweig;
            if (zweig.Length == 0)
            {
                var r = await git(new[] { "rev-parse", "--abbrev-ref", "HEAD" });
                name = r.Code == 0 ? r.Ausgabe.Trim() : "";
                if (name.Length == 0) name = "HEAD";
            }
            var gekuerzt = false;
            // Einträge unter einem Projektordner (rekursiv) oder, mit null, die oberste Ebene. Ohne Zweig aus dem Index wie datei und dateien
            // (auch neu vorgemerkte, noch nicht committete Dateien), mit Zweig aus dessen Stand. Pfade wörtlich, nie als Muster.
            async Task<List<(string Pfad, bool Ordner)>?> Liste(string? unter)
            {
                var argumente = new List<string>();
                if (zweig.Length == 0)
                {
                    argumente.AddRange(new[] { "--literal-pathspecs", "ls-files" });
                    if (unter != null) argumente.AddRange(new[] { "--", unter });
                }
                else if (unter != null) argumente.AddRange(new[] { "ls-tree", "-r", "-t", zweig, "--", unter });
                else argumente.AddRange(new[] { "ls-tree", zweig });
                var r = await git(argumente.ToArray());
                if (r.Code != 0) return null;
                if (r.Ausgabe.Length >= GekuerztAb) gekuerzt = true;
                return zweig.Length > 0 ? EintraegeLsTree(r.Ausgabe) : EintraegeLsFiles(r.Ausgabe, nurOben: unter == null);
            }
            string? Antwort(List<(string Pfad, bool Ordner)> e) => Text(pfad, name, e, gekuerzt);

            // Erst der Projektordner (oberste Ebene des Pfads) rekursiv, gibt es den nicht, die oberste Ebene des Repos.
            if (!pfad.Contains('/')) return await Liste(null) is { } oberste ? Antwort(oberste) : null;
            var oben = pfad.Split('/')[0];
            if (await Liste(oben) is not { } baum) return null;
            // Nur ein echter Ordner zählt: Ist „oben“ eine Datei („CLAUDE.md/x“), stünde sonst nur sie als „oberste Ebene“ da.
            if (baum.Any(e => e.Pfad.StartsWith(oben + "/", StringComparison.Ordinal)))
                return Antwort(baum.Any(e => e.Pfad == oben) ? baum : baum.Append((oben, true)).ToList());
            if (await Liste(null) is not { } wurzel) return null;
            // Projektordner nur in anderer Schreibweise („jarviswindows/…“): dessen Inhalt dazu, damit der Hinweis den richtigen Pfad nennt.
            string? echt = wurzel.FirstOrDefault(e => e.Ordner && e.Pfad != oben && string.Equals(e.Pfad, oben, StringComparison.OrdinalIgnoreCase)).Pfad;
            if (echt == null || await Liste(echt) is not { } richtig) return Antwort(wurzel);
            return Antwort(wurzel.Concat(richtig.Where(e => e.Pfad != echt)).ToList());
        }
        catch { return null; }
    }

    /// <summary>[eintraege]: vollständige Pfade ab Repo-Wurzel mit „ist Ordner“. null, wenn es [pfad] dort gibt.</summary>
    public static string? Text(string pfad, string zweig, IReadOnlyList<(string Pfad, bool Ordner)> eintraege, bool gekuerzt = false)
    {
        if (pfad.Length == 0 || eintraege.Any(e => e.Pfad == pfad)) return null;
        var ordner = eintraege.Where(e => e.Ordner).Select(e => e.Pfad).ToHashSet(StringComparer.Ordinal);
        // Nächster vorhandener Ordner über dem Pfad; "" = oberste Ebene.
        var teile = pfad.Split('/');
        var vorhanden = Enumerable.Range(1, teile.Length - 1).Reverse()
            .Select(n => string.Join("/", teile.Take(n))).FirstOrDefault(ordner.Contains) ?? "";
        static string Letzter(string p) => p[(p.LastIndexOf('/') + 1)..];
        static bool Gleich(string a, string b) => string.Equals(a, b, StringComparison.OrdinalIgnoreCase);
        var inhalt = eintraege
            .Where(e => e.Pfad != vorhanden && (vorhanden.Length == 0 ? !e.Pfad.Contains('/')
                : e.Pfad.StartsWith(vorhanden + "/", StringComparison.Ordinal) && !e.Pfad[(vorhanden.Length + 1)..].Contains('/')))
            .Select(e => Letzter(e.Pfad) + (e.Ordner ? "/" : "")).Distinct().OrderBy(x => x, StringComparer.Ordinal).ToList();
        var name = teile[^1];
        var schreibweise = eintraege.Select(e => e.Pfad).FirstOrDefault(p => Gleich(p, pfad) && p != pfad);
        var gleichnamig = eintraege.Select(e => e.Pfad).Where(p => Gleich(Letzter(p), name) && p != pfad && p != schreibweise)
            .Distinct().Take(GleichnamigHoechstens).ToList();
        var t = $"„{pfad}“ gibt es auf Zweig {zweig}{ErsteZeileEnde}";
        if (schreibweise != null) t += $"\nGleicher Pfad in anderer Schreibweise: {schreibweise}";
        if (gleichnamig.Count > 0) t += "\nGleichnamig an anderer Stelle: " + string.Join(", ", gleichnamig);
        var liste = string.Join(", ", inhalt.Take(EintraegeHoechstens));
        t += "\n" + (vorhanden.Length == 0 ? "Oberste Ebene" : $"Nächster vorhandener Ordner „{vorhanden}“") + " enthält" +
            (inhalt.Count > EintraegeHoechstens ? $" (die ersten {EintraegeHoechstens} von {inhalt.Count})" : "") + ": " + (liste.Length == 0 ? "nichts" : liste);
        if (gekuerzt) t += "\n(Die Liste ist gekürzt; Unterordner mit aktion=dateien einzeln abfragen.)";
        t += "\nWeiter mit einem vorhandenen Pfad (aktion=datei oder dateien) oder aktion=suche; nicht raten.";
        return t;
    }

    /// <summary>Dateien von `git ls-files` als Einträge samt aller Ordner darüber. [nurOben]: nur die oberste Ebene (Ordner mit „/“ darunter).</summary>
    public static List<(string Pfad, bool Ordner)> EintraegeLsFiles(string lsFiles, bool nurOben)
    {
        var gesehen = new HashSet<string>(StringComparer.Ordinal);
        var r = new List<(string Pfad, bool Ordner)>();
        void Dazu(string p, bool o) { if (gesehen.Add(p)) r.Add((p, o)); }
        foreach (var roh in lsFiles.Split('\n'))
        {
            var z = roh.TrimEnd('\r');
            if (z.Length == 0) continue;
            var teile = z.Split('/');
            if (nurOben) { Dazu(teile[0], teile.Length > 1); continue; }
            for (var i = 1; i < teile.Length; i++) Dazu(string.Join("/", teile.Take(i)), true);
            Dazu(z, false);
        }
        return r;
    }

    /// <summary>Zeilen von `git ls-tree` („&lt;modus&gt; &lt;art&gt; &lt;sha&gt;\t&lt;pfad&gt;“) als Einträge.</summary>
    public static List<(string Pfad, bool Ordner)> EintraegeLsTree(string lsTree)
    {
        var r = new List<(string Pfad, bool Ordner)>();
        foreach (var roh in lsTree.Split('\n'))
        {
            var z = roh.TrimEnd('\r');
            var tab = z.IndexOf('\t');
            if (tab < 0) continue;
            var kopf = z[..tab].Split(' ');
            r.Add((z[(tab + 1)..], kopf.Length > 1 && kopf[1] == "tree"));
        }
        return r;
    }
}
