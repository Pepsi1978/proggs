namespace JarvisWindows;

/// <summary>Der Bereich „Tools“ per Sprache: ein Tool am Bildschirm öffnen, eine Atemübung am PC starten und steuern. Inhalte ändern weiter die Handy-Werkzeuge
/// (veraenderung, entscheidung_*, atemuebung) mit ihrem Löschschutz; die offene Seite liest danach neu.</summary>
public static class ToolsWerkzeuge
{
    private static JSONObjekt Feld(string beschreibung, params string[] werte)
    {
        var f = new JSONObjekt { ["type"] = "string", ["description"] = beschreibung };
        if (werte.Length > 0) f["enum"] = werte.ToList();
        return f;
    }

    public static readonly IReadOnlyList<LokalesWerkzeug> Alle = new[]
    {
        new LokalesWerkzeug(new WerkzeugDefinition(
            "windows_tools_ansicht",
            "PC: öffnet hier am Bildschirm den Bereich Tools oder ein Tool daraus. Nur die Ansicht; Inhalte lesen und ändern die Werkzeuge veraenderung, entscheidung_* und atemuebung; mentale Sätze ändert Frank am Bildschirm oder am Handy. " +
            "Beispiele: „Zeig mir meine Veränderungen“, „Öffne die Entscheidungen“, „Welche Tools gibt es?“ → uebersicht.",
            new JSONObjekt
            {
                ["type"] = "object",
                ["properties"] = new JSONObjekt { ["tool"] = Feld("Welches Tool; ohne Angabe die Übersicht", "uebersicht", ToolsStand.VeraenderungenTool, ToolsStand.EntscheidungenTool, ToolsStand.AtemTool, ToolsStand.MentalTool, "listen", "langzeitgedaechtnis") },
            }),
            a => Haupt.Auf(() => Task.FromResult(Oeffne(a.Text("tool") ?? "")))),
        new LokalesWerkzeug(new WerkzeugDefinition(
            "windows_atemuebung",
            "PC: startet und steuert eine Atemübung hier am PC mit Animation, Ansage und Atemgeräusch; die Profile kommen vom Handy. Während eines Sprachgesprächs wartet die Übung und läuft danach von selbst los. " +
            "Für eine Übung am Handy und zum Anlegen, Ändern oder Löschen von Profilen atemuebung. Beispiele: „Starte die Atemübung Schlaf am PC“, „Mach mit der Atemübung weiter“, „Doch keine Übung“ → beenden (geht auch, solange sie noch wartet), „Atemübung ohne Geräusch“ → geraeusch aus.",
            new JSONObjekt
            {
                ["type"] = "object",
                ["properties"] = new JSONObjekt
                {
                    ["aktion"] = Feld("Was geschehen soll", "starten", "pause", "weiter", "beenden", "ansagen", "geraeusch"),
                    ["profil"] = Feld("Name des Atemprofils beim Starten; ohne Angabe das erste"),
                    ["schalter"] = Feld("Bei ansagen und geraeusch: an oder aus", "an", "aus"),
                },
                ["required"] = new List<string> { "aktion" },
            }),
            a => Haupt.Auf(() => Atem(a))),
        new LokalesWerkzeug(new WerkzeugDefinition(
            "windows_mentalitaet",
            "PC: liest Franks mentale Sätze (Tools → Mentalität) hier am PC in Endlosschleife vor und steuert das Vorlesen. Während eines Sprachgesprächs ruht es und läuft danach von selbst. Lies die Sätze nie selbst vor. " +
            "Nennt Frank zum Starten keinen Reiter, frag: „Aus welchem Reiter möchtest du deine mentalen Sätze vorgelesen haben?“ Pause, Lautstärke und Sleep-Timer gelten für PC und Handy gemeinsam. " +
            "Beispiele: „Lies mir am PC die Sätze aus Arbeit vor“, „Mentale Sätze zufällig am PC“ → reiter Zufall, „Vorlesen leiser, 30 Prozent“ → einstellen, „Beende das nach 20 Minuten“ → einstellen, sleep_minuten 20 (0 = Timer aus).",
            new JSONObjekt
            {
                ["type"] = "object",
                ["properties"] = new JSONObjekt
                {
                    ["aktion"] = Feld("Was geschehen soll", "starten", "pause", "weiter", "stopp", "einstellen"),
                    ["reiter"] = Feld("Beim Starten: Name des Reiters oder „Zufall“ für alle Reiter gemischt"),
                    ["pause_sekunden"] = new JSONObjekt { ["type"] = "integer", ["description"] = "Pause zwischen den Sätzen, 3 bis 30" },
                    ["lautstaerke"] = new JSONObjekt { ["type"] = "integer", ["description"] = "Vorleselautstärke in Prozent, 0 bis 100" },
                    ["sleep_minuten"] = new JSONObjekt { ["type"] = "integer", ["description"] = "Vorlesen endet nach so vielen Minuten, 1 bis 120; 0 schaltet den Timer aus" },
                },
                ["required"] = new List<string> { "aktion" },
            }),
            a => Haupt.Auf(() => Mental(a))),
    };

    private static async Task<WerkzeugErgebnis> Mental(JSONObjekt a)
    {
        var (d, s) = (HandyTools.Shared, MentalSpieler.Shared);
        var aktion = a.Text("aktion") ?? "";
        if (aktion is "starten" or "einstellen")
        {
            await d.RechnerDatenLaden();
            if (d.Saetze == null) return new WerkzeugErgebnis(d.Fehler, true);
        }
        string? modus = null;
        if (aktion == "starten")
        {
            var name = (a.Text("reiter") ?? "").Trim();
            var namen = string.Join(", ", d.MentalReiter.Select(r => r.Name)) + " oder Zufall";
            if (name.Length == 0) return new WerkzeugErgebnis($"Noch nichts gestartet. Frag Frank: „Aus welchem Reiter möchtest du deine mentalen Sätze vorgelesen haben?“ Vorhanden: {namen}.");
            if (name.ToLowerInvariant() is "zufall" or "zufällig" or "random" or "alle") modus = MentalSpieler.Zufall;
            else
            {
                var t = d.MentalReiter.Where(r => string.Equals(r.Name, name, StringComparison.OrdinalIgnoreCase)).ToList();
                if (t.Count == 0) t = d.MentalReiter.Where(r => r.Name.Contains(name, StringComparison.OrdinalIgnoreCase)).ToList();
                if (t.Count != 1) return new WerkzeugErgebnis($"Den Reiter „{name}“ finde ich nicht eindeutig. Vorhanden: {namen}. Frag Frank, welchen er meint.", true);
                modus = t[0].Id;
            }
        }
        if (aktion is "starten" or "einstellen")
        {
            var minuten = a.Ganz("sleep_minuten");
            if (a.Ganz("pause_sekunden") is < 3 or > 30) return new WerkzeugErgebnis("Nichts geändert: Die Pause geht von 3 bis 30 Sekunden.", true);
            if (a.Ganz("lautstaerke") is < 0 or > 100) return new WerkzeugErgebnis("Nichts geändert: Die Lautstärke geht von 0 bis 100 Prozent.", true);
            if (minuten is < 0 or > 120) return new WerkzeugErgebnis("Nichts geändert: Der Sleep-Timer geht von 1 bis 120 Minuten.", true);
            if (a.Ganz("pause_sekunden") != null || a.Ganz("lautstaerke") != null || minuten != null)
                d.MentalStellen((int?)a.Ganz("pause_sekunden"), (int?)a.Ganz("lautstaerke"), minuten == null ? null : minuten > 0, minuten > 0 ? (int)minuten : null);
            if (minuten > 0) s.SleepAbJetzt();
        }
        var wie = $"Lautstärke {d.MentalLautstaerke} Prozent, {d.MentalPause} s Pause, " + (d.MentalSleep ? $"Sleep-Timer {d.MentalSleepMinuten} Minuten" : "ohne Sleep-Timer");
        switch (aktion)
        {
            case "starten":
                if (modus != MentalSpieler.Zufall) MentalSeite.Waehle(modus!);
                Oeffne(ToolsStand.MentalTool);
                s.Starten(modus!);
                return s.Laeuft ? new WerkzeugErgebnis($"Das Vorlesen am PC {(MentalSpieler.GespraechLaeuft ? "beginnt, sobald das Gespräch zu Ende ist" : "läuft")} ({wie}).") : new WerkzeugErgebnis(s.Hinweis, true);
            case "einstellen": return new WerkzeugErgebnis($"Eingestellt: {wie}.");
            case "pause" or "weiter" or "stopp" when !s.Laeuft: return new WerkzeugErgebnis("Am PC läuft gerade kein Vorlesen mentaler Sätze.", true);
            case "pause": s.Pause(); return new WerkzeugErgebnis("Das Vorlesen am PC ist angehalten.");
            case "weiter": s.Weiter(); return new WerkzeugErgebnis("Das Vorlesen am PC läuft an derselben Stelle weiter" + (MentalSpieler.GespraechLaeuft ? ", sobald das Gespräch zu Ende ist." : "."));
            case "stopp": s.Stopp(); return new WerkzeugErgebnis("Das Vorlesen am PC ist beendet.");
            default: return new WerkzeugErgebnis($"Unbekannte Aktion „{aktion}“.", true);
        }
    }

    private static WerkzeugErgebnis Oeffne(string tool)
    {
        var s = AppSteuerung.Shared;
        s.FensterZeigen();
        switch (tool)
        {
            case "listen": s.Bereich = Bereich.Listen; return new WerkzeugErgebnis("Offen am Bildschirm: Listen.");
            case "langzeitgedaechtnis": s.Bereich = Bereich.Langzeit; return new WerkzeugErgebnis("Offen am Bildschirm: Langzeitgedächtnis.");
        }
        s.Bereich = Bereich.Tools;
        var bekannt = tool is ToolsStand.VeraenderungenTool or ToolsStand.EntscheidungenTool or ToolsStand.AtemTool or ToolsStand.MentalTool;
        ToolsStand.Shared.Oeffne(bekannt ? tool : "");
        return new WerkzeugErgebnis(tool switch
        {
            ToolsStand.VeraenderungenTool => "Offen am Bildschirm: Veränderungen.", ToolsStand.EntscheidungenTool => "Offen am Bildschirm: Entscheidungen.", ToolsStand.AtemTool => "Offen am Bildschirm: Atemübungen.", ToolsStand.MentalTool => "Offen am Bildschirm: Mentalität.",
            _ => "Offen am Bildschirm: Tools mit Atemübungen, Entscheidungen, Langzeitgedächtnis, Listen, Mentalität und Veränderungen.",
        });
    }

    private static async Task<WerkzeugErgebnis> Atem(JSONObjekt a)
    {
        var u = AtemUebung.Shared;
        var aktion = a.Text("aktion") ?? "";
        if (aktion is "ansagen" or "geraeusch")
        {
            // Jede Übung beginnt so, wie ihr Profil es vorsieht: Ohne laufende Übung gäbe es nichts umzuschalten.
            if (u.Profil == null || u.Fertig) return new WerkzeugErgebnis("Nichts umgeschaltet: Am PC läuft gerade keine Atemübung. Erst starten, dann umschalten; dauerhaft steht es im Profil am Handy.", true);
            var an = a.Text("schalter") != "aus";
            if (aktion == "ansagen") u.Vorlesen = an; else u.Geraeusch = an;
            return new WerkzeugErgebnis($"{(aktion == "ansagen" ? "Ansagen" : "Atemgeräusch")} der Atemübung am PC: {(an ? "an" : "aus")}.");
        }
        if (aktion == "starten")
        {
            await HandyTools.Shared.RechnerDatenLaden();
            if (HandyTools.Shared.Profile is not { Count: > 0 } l) return new WerkzeugErgebnis(HandyTools.Shared.Fehler.Length > 0 ? HandyTools.Shared.Fehler : "Es gibt keine Atemprofile.", true);
            var name = (a.Text("profil") ?? "").Trim();
            var p = name.Length == 0 ? l[0] : l.FirstOrDefault(x => string.Equals(x.Name, name, StringComparison.OrdinalIgnoreCase));
            if (p == null) { var t = l.Where(x => x.Name.Contains(name, StringComparison.OrdinalIgnoreCase)).ToList(); if (t.Count == 1) p = t[0]; }
            if (p == null) return new WerkzeugErgebnis($"Ein Atemprofil „{name}“ finde ich nicht. Vorhanden: {string.Join(", ", l.Select(x => x.Name))}.", true);
            Oeffne(ToolsStand.AtemTool);
            u.Starten(p);
            return new WerkzeugErgebnis($"Atemübung „{p.Name}“ ist am PC {(MentalSpieler.GespraechLaeuft ? "bereit und beginnt, sobald das Gespräch zu Ende ist" : "gestartet")} ({AtemProfil.DauerText(p.Dauer)}).");
        }
        if (u.Profil == null || u.Fertig && aktion != "beenden") return new WerkzeugErgebnis("Am PC läuft gerade keine Atemübung.", true);
        switch (aktion)
        {
            case "pause": u.Pause(); return new WerkzeugErgebnis("Atemübung am PC pausiert.");
            case "weiter":
                u.Weiter();
                return new WerkzeugErgebnis("Atemübung am PC läuft weiter" + (MentalSpieler.GespraechLaeuft ? ", sobald das Gespräch zu Ende ist." : "."));
            case "beenden": u.Beenden(); return new WerkzeugErgebnis("Atemübung am PC beendet.");
            default: return new WerkzeugErgebnis($"Unbekannte Aktion „{aktion}“.", true);
        }
    }
}
