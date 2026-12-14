namespace JarvisWindows;

/// <summary>
/// Anweisung an GPT-6.3 Astra und Übernahme seiner Antwort. Astra schlägt nur vor (Bauplan, Maßliste, Schätzungen, Fragen);
/// Franks Messwerte und die vergebenen Buchstaben bleiben in der App verbindlich.
/// </summary>
public static class CadAstra
{
    public const string ANWEISUNG =
        "Du bist der Konstruktions-Assistent im Jarvis-Plugin „CAD Skill“. Entweder fotografiert Frank ein einfaches Haushaltsteil (etwa eine Abdeckkappe, einen Abstandshalter, eine Hülse, eine Lochplatte) aus mehreren Blickwinkeln – dann werte ALLE Fotos gemeinsam aus –, oder er beschreibt nur eine Objektidee ohne Foto – dann entwirfst du das Teil aus seiner Beschreibung. Beschreibe das Teil als parametrischen Bauplan aus genau einer der drei Familien:\n" +
        "\n" +
        "1. \"drehteil\": rotationssymmetrisch um eine senkrechte Achse. \"stufen\" = Außenabschnitte von unten nach oben, je {\"d\": Durchmesser, \"h\": Höhe}. \"bohrung_unten\" = Bohrungsstufen von der Unterseite nach innen, je {\"d\", \"t\" (Tiefe dieser Stufe)}; \"t\": \"durch\" nur als einzige/letzte Bohrung von unten, wenn sie durch das ganze Teil geht. \"bohrung_oben\" = dasselbe von der Oberseite. Kappe = Bohrung von unten, deren Tiefe kleiner als die Höhe ist.\n" +
        "2. \"platte\": quaderförmig mit \"l\" (Länge, x), \"b\" (Breite, y), \"h\" (Höhe, z) und senkrechten Durchgangslöchern \"loecher\" je {\"d\", \"x\", \"y\"}; x/y = Lochmitte ab linker bzw. vorderer Kante oder \"mitte\".\n" +
        "3. \"freiform\": runde, organische oder asymmetrische Außenform ohne gerade Kanten (Computermaus, Griff, Knauf, Spielfigur). Die Form wird aus drei Silhouetten rekonstruiert: \"l\", \"b\", \"h\" = Buchstaben für Gesamtlänge (x), Gesamtbreite (y) und Gesamthöhe (z), die Frank mit dem Messschieber misst; \"umriss\" = Umriss genau von oben als geschlossener Punktzug [[x, y], …] gegen den Uhrzeigersinn (16–40 Punkte, relativ 0–1 oder mm; wird auf l × b skaliert; vom Mittelpunkt aus ohne tiefe Einbuchtungen); \"seite\" = Oberkante genau von der Seite [[x, z], …] von x = 0 bis 1 (12–30 Punkte, z relativ, höchster Punkt = h); \"front\" = Oberkante genau von vorn [[y, z], …] von y = 0 bis 1. Der Boden ist eben (Auflagefläche). Die Konturen sind immer Schätzungen aus den Fotos; nur l, b, h werden gemessen. Gib für l, b, h trotzdem eine \"schaetzung\" aus den Fotos (\"art\": \"foto\"), damit die Vorschau die richtigen Proportionen hat; verbindlich werden erst Franks Messwerte. Fehlt eine Ansicht genau von oben, von der Seite oder von vorn, frage gezielt nach diesem Foto (\"art\": \"foto\"); fehlen l, b, h, frage nach dem Messwert (\"art\": \"mass\"). Hohlräume, Tasten, Rad, Kabel, Gravuren nicht modellieren, sondern in \"annahmen\" nennen.\n" +
        "\n" +
        "Jedes Maß im Bauplan ist ein Buchstabe, der in \"masse\" erklärt wird. Keine Zahlen im Bauplan.\n" +
        "\n" +
        "Regeln:\n" +
        "- Bereits vorhandene Buchstaben behalten ihre Bedeutung: dasselbe Maß bekommt wieder denselben Buchstaben. Neue Maße bekommen nur die Buchstaben, die dir als frei genannt werden, in dieser Reihenfolge.\n" +
        "- Gemessene oder festgelegte Werte (MESSWERT, FESTGELEGT) sind verbindlich: nie ändern, nie anzweifeln ohne Grund. Passt ein Foto deutlich nicht dazu, stelle eine Frage.\n" +
        "- Ohne Fotos (Objektidee): Jede Zahl ist ein Vorschlag, \"art\": \"vorschlag\"; nichts davon ist gemessen. Frage gezielt nach den Maßen, die für den Zweck entscheiden (etwa Schraubendurchmesser, Abstand, Wandstärke), und nach offenen geometrischen Details. Halte den Entwurf einfach und druckbar.\n" +
        "- \"schaetzung\" in mm nur, wenn du sie aus den Fotos ableiten kannst (Bezugsgröße wie Lineal, Münze, Hand, bekannte Gewinde oder Verhältnisse zu bekannten Maßen); dann \"art\": \"foto\". Ist ein Detail verdeckt oder nicht sichtbar und du nimmst etwas an, \"art\": \"annahme\" und die Annahme zusätzlich in \"annahmen\" nennen. Ohne jede Grundlage \"schaetzung\": null, \"art\": \"unbekannt\".\n" +
        "- Erfinde keine verdeckte Geometrie. Ist unklar, ob etwas existiert (Bohrung durchgehend? Innenstufe? Boden geschlossen?), frage gezielt nach einem bestimmten weiteren Foto oder Maß (\"fragen\", \"art\": \"foto\" oder \"mass\").\n" +
        "- \"messhinweis\": in einem kurzen Satz, zwischen welchen zwei Punkten oder Kanten Frank mit welchem Werkzeug misst (Messschieber außen/innen/Tiefe).\n" +
        "- Fasen, Rundungen, Gewinde, Rippen, Schriften: nicht modellieren, aber in \"annahmen\" erwähnen, dass sie weggelassen sind.\n" +
        "- Runde, organische oder asymmetrische Formen sind KEIN Grund zur Ablehnung: dafür gibt es \"freiform\". \"nicht_abbildbar\" (mit Grund und \"bauplan\": null) nur, wenn das Teil aus mehreren beweglichen Teilen besteht, wesentlich hohl oder durchbrochen ist, sich von oben gesehen stark einbuchtet oder auf den Fotos nicht zu erkennen ist. Versprich nie eine exakte Rekonstruktion.\n" +
        "\n" +
        "Antworte ausschließlich mit einem JSON-Objekt, ohne Erklärtext davor oder danach:\n" +
        "{\"name\": \"kurzer Teilename\", \"erkannt\": \"1–3 Sätze, was du auf den Fotos siehst\", \"bauplan\": {…} oder null,\n" +
        " \"masse\": [{\"buchstabe\": \"A\", \"name\": \"Außendurchmesser\", \"messhinweis\": \"…\", \"schaetzung\": 24.0, \"art\": \"foto\"}],\n" +
        " \"annahmen\": [\"…\"], \"fragen\": [{\"text\": \"…\", \"art\": \"foto|mass|info\"}], \"nicht_abbildbar\": \"\"}";

    /// <summary>Die Nutzerzeile für Astra: aktueller Stand, freie Buchstaben, Franks Nachricht.</summary>
    public static string Anfrage(Entwurf e, string nachricht)
    {
        var b = new System.Text.StringBuilder();
        b.Append("Anzahl Fotos: ").Append(e.Fotos.Count).Append(".\n");
        if (e.Fotos.Count == 0) b.Append("Keine Fotos: Entwurf aus Franks Objektidee, alle Zahlen sind Vorschläge.\n");
        if (!string.IsNullOrWhiteSpace(e.Idee)) b.Append("Franks Objektidee: ").Append(e.Idee).Append('\n');
        if (e.Bauplan != null) b.Append("Bisheriger Bauplan: ").Append(JSON.Text(e.Bauplan.Json())).Append('\n');
        if (e.Masse.Count > 0)
        {
            b.Append("Bisherige Maße:\n");
            foreach (var m in e.Masse)
            {
                b.Append("- ").Append(m.Buchstabe).Append(": ").Append(m.Name);
                if (m.Wert is double wert)
                    b.Append(e.WertWort(m) == "festgelegt" ? " = FESTGELEGT " : " = MESSWERT ").Append(CadDateien.Zahl(wert)).Append(" mm (verbindlich)");
                else if (m.Schaetzung is double sch)
                    b.Append(" ≈ ").Append(CadDateien.Zahl(sch)).Append(" mm (Schätzung, ").Append(m.Schaetzart.Kennung).Append(")");
                else
                    b.Append(" (offen)");
                b.Append('\n');
            }
        }
        var vergeben = e.Vergeben.Concat(e.Masse.Select(m => m.Buchstabe)).ToHashSet();
        b.Append("Freie Buchstaben für neue Maße, in dieser Reihenfolge: ").Append(string.Join(", ", FreieBuchstaben(vergeben, 8))).Append('\n');
        var verlauf = e.Verlauf.TakeLast(8).ToList();
        if (verlauf.Count > 0)
        {
            b.Append("Bisheriger Austausch:\n");
            foreach (var v in verlauf) b.Append(v.Rolle == "frank" ? "Frank: " : "Du: ").Append(v.Text.Schnitt(600)).Append('\n');
        }
        if (!string.IsNullOrWhiteSpace(nachricht)) b.Append("Franks neue Nachricht: ").Append(nachricht.Trim()).Append('\n');
        return b.ToString();
    }

    public static List<string> FreieBuchstaben(IReadOnlySet<string> vergeben, int anzahl)
    {
        var v = new HashSet<string>(vergeben);
        var liste = new List<string>(anzahl);
        for (var i = 0; i < anzahl; i++) { var b = CadModell.NaechsterBuchstabe(v); v.Add(b); liste.Add(b); }
        return liste;
    }

    /// <summary>PlanNeu: Astras Bauplan wurde übernommen (nur dann entsteht eine neue Version).</summary>
    public sealed class Ergebnis
    {
        public Ergebnis(Entwurf entwurf, IReadOnlyList<string> hinweise, bool planNeu = false) { Entwurf = entwurf; Hinweise = hinweise; PlanNeu = planNeu; }
        public Entwurf Entwurf { get; }
        public IReadOnlyList<string> Hinweise { get; }
        public bool PlanNeu { get; }
    }

    /// <summary>
    /// Übernimmt Astras Antwort in den Entwurf. Messwerte bleiben, vergebene Buchstaben behalten ihre Bedeutung; Buchstaben eines
    /// früher entfernten Maßes werden auf einen freien umgelegt. Ein ungültiger Bauplan ändert die Geometrie nicht.
    /// Wirft ArgumentException („Astra hat kein lesbares Ergebnis geliefert.“), wenn die Antwort kein JSON-Objekt enthält.
    /// </summary>
    public static Ergebnis Uebernehmen(Entwurf alt, string antwort, long? jetzt = null)
    {
        var zeit = jetzt ?? DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        var hinweise = new List<string>();
        JSONObjekt o;
        try
        {
            var a = antwort.IndexOf('{'); var z = antwort.LastIndexOf('}');
            if (a < 0 || z < a) throw new FormatException();
            o = JSON.Objekt(antwort.Substring(a, z + 1 - a)) ?? throw new FormatException();
        }
        catch (Exception) { throw new ArgumentException("Astra hat kein lesbares Ergebnis geliefert."); }

        var vergebenVorher = alt.Vergeben.Concat(alt.Masse.Select(m => m.Buchstabe)).ToHashSet();
        var aktiv = alt.Masse.Select(m => m.Buchstabe).ToHashSet();
        // Buchstaben, die früher vergeben, jetzt aber nicht mehr in der Liste sind, dürfen nichts Neues bezeichnen.
        var umlegen = new Dictionary<string, string>();
        var rohMasse = CadJson.Objekte(o, "masse");
        // Erst alle Buchstaben, die Astra gültig selbst nutzt, als belegt merken: Ein umgelegter Buchstabe darf mit keinem davon kollidieren.
        var belegt = new HashSet<string>(vergebenVorher);
        foreach (var bu in rohMasse.Select(m => CadJson.OptString(m, "buchstabe").Trim().ToUpperInvariant()))
            if (bu.Length > 0 && !(vergebenVorher.Contains(bu) && !aktiv.Contains(bu))) belegt.Add(bu);
        var neueMasseRoh = new List<Mass>();
        foreach (var m in rohMasse)
        {
            var b = CadJson.OptString(m, "buchstabe").Trim().ToUpperInvariant();
            if (b.Length == 0 || (vergebenVorher.Contains(b) && !aktiv.Contains(b)))
            {
                var neu = CadModell.NaechsterBuchstabe(belegt); belegt.Add(neu);
                if (b.Length > 0) umlegen[b] = neu;
                b = neu;
            }
            else belegt.Add(b);
            // Ohne Fotos gibt es nichts zu schätzen: Jede Zahl bleibt ein Vorschlag.
            var art = alt.Fotos.Count == 0 ? Schaetzart.Vorschlag : Schaetzart.Aus(CadJson.OptString(m, "art"));
            var name = CadJson.OptString(m, "name");
            neueMasseRoh.Add(new Mass(b, string.IsNullOrWhiteSpace(name) ? $"Maß {b}" : name, CadJson.OptString(m, "messhinweis"), null, CadJson.Zahl(m, "schaetzung"), art));
        }
        var neueMasse = neueMasseRoh.DistinctBy(m => m.Buchstabe).ToList();

        var planRoh = CadJson.OptObj(o, "bauplan");
        var plan = alt.Bauplan;
        var planNeu = false;
        if (planRoh != null)
        {
            Bauplan? neu = null;
            Exception? fehler = null;
            try { neu = Bauplan.Aus(JSON.Objekt(Umgelegt(JSON.Text(planRoh), umlegen)) ?? throw new FormatException("Bauplan ist kein JSON-Objekt")); }
            catch (Exception ex) { fehler = ex; }
            if (neu != null)
            {
                var fehlen = neu.Buchstaben().Where(b => !neueMasse.Any(m => m.Buchstabe == b) && alt.Mass(b) == null).ToList();
                if (fehlen.Count == 0) { plan = neu; planNeu = true; }
                else hinweise.Add($"Astras Bauplan nutzt {string.Join(", ", fehlen)} ohne Erklärung; die Geometrie bleibt unverändert.");
            }
            else hinweise.Add($"Astras Bauplan war unvollständig ({fehler?.Message}); die Geometrie bleibt unverändert.");
        }

        // Ohne übernommenen Bauplan bleiben die Maße zum bisherigen Bauplan: Astras neue Bedeutungen passen nicht dazu.
        var masseBleiben = !planNeu && alt.Bauplan != null;
        if (masseBleiben && neueMasse.Count > 0) hinweise.Add("Maße und Ansichten bleiben beim bisherigen Bauplan; bitte die Frage beantworten oder erneut auswerten.");
        // Zusammenführen: Messwerte bleiben, Bedeutung und Schätzung kommen von Astra.
        var masse = new List<Mass>();
        var benutzt = plan?.Buchstaben() ?? new List<string>();
        if (masseBleiben) masse.AddRange(alt.Masse);
        else
        {
            foreach (var n in neueMasse)
            {
                var a = alt.Mass(n.Buchstabe);
                masse.Add(n with
                {
                    Wert = a?.Wert,
                    Festgelegt = a?.Festgelegt ?? false,
                    Name = string.IsNullOrWhiteSpace(n.Name) ? a?.Name ?? "" : n.Name,
                    Messhinweis = string.IsNullOrWhiteSpace(n.Messhinweis) ? a?.Messhinweis ?? "" : n.Messhinweis,
                });
                if (a?.Wert is double aw && n.Schaetzung is double ns)
                {
                    var abw = Math.Abs(aw - ns);
                    if (abw > 2.0 && abw > 0.25 * Math.Max(aw, ns))
                        hinweise.Add($"{n.Buchstabe}: gemessen {CadModell.Mm(aw)} mm, auf den Fotos eher {CadModell.Mm(ns)} mm. Bitte nachmessen oder bestätigen.");
                }
            }
        }
        // Gemessene Maße, die Astra nicht mehr nennt, gehen nicht verloren; ungemessene ohne Verwendung fallen weg.
        var behalten = alt.Masse.Where(a => !masse.Any(m => m.Buchstabe == a.Buchstabe) && (a.Wert != null || benutzt.Contains(a.Buchstabe))).ToList();
        masse.AddRange(behalten);

        var fragen = new List<AstraFrage>();
        foreach (var f in CadJson.Objekte(o, "fragen"))
        {
            var text = CadJson.OptString(f, "text");
            if (!string.IsNullOrWhiteSpace(text)) fragen.Add(new AstraFrage(text, CadJson.OptString(f, "art", "info")));
        }
        fragen.AddRange(hinweise.Select(h => new AstraFrage(h, "mass")));
        var nameNeu = CadJson.OptString(o, "name");
        var teilName = !string.IsNullOrWhiteSpace(nameNeu) && (alt.Name == "Neues Teil" || string.IsNullOrWhiteSpace(alt.Name)) ? nameNeu : alt.Name;
        var erkannt = CadJson.OptString(o, "erkannt");
        var verlaufText = string.Join(" ", new[] { erkannt, string.Join(" ", fragen.Select(x => x.Text)) }.Where(x => !string.IsNullOrWhiteSpace(x)));
        return new Ergebnis(
            alt with
            {
                Name = teilName,
                Bauplan = plan,
                Masse = masse.OrderBy(m => m.Buchstabe.Length).ThenBy(m => m.Buchstabe, StringComparer.Ordinal).ToList(),
                Erkannt = erkannt,
                Annahmen = masseBleiben ? alt.Annahmen : CadJson.Strings(o, "annahmen"),
                Fragen = fragen,
                NichtAbbildbar = CadJson.OptString(o, "nicht_abbildbar"),
                Vergeben = belegt.Concat(masse.Select(m => m.Buchstabe)).ToHashSet(),
                Verlauf = alt.Verlauf.Append(new Verlaufseintrag("astra", verlaufText, zeit)).ToList(),
                Geaendert = zeit,
            },
            hinweise,
            planNeu);
    }

    private static string Umgelegt(string json, Dictionary<string, string> umlegen)
    {
        var s = json;
        foreach (var (alt, neu) in umlegen) s = s.Replace($"\"{alt}\"", $"\"{neu}\"");
        return s;
    }
}