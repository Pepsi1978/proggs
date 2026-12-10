using System.Windows;
using static JarvisWindows.Bau;

namespace JarvisWindows;

/// <summary>Suno in den Einstellungen (Konten und APIs), wie SunoBereich.kt am Handy: Frank verbindet hier sein eigenes Suno-Konto über die
/// offizielle Suno-Anmeldung im Browser. Benutzt werden die Suno-Funktionen danach im normalen Chat, nicht hier.</summary>
public sealed class SunoBereich : LebendeAnsicht
{
    private readonly SunoAnzeige anzeige = SunoAnzeige.Shared;

    public SunoBereich()
    {
        Beobachte(anzeige);
    }

    protected override void Erschienen() => anzeige.Auffrischen();

    protected override UIElement Baue()
    {
        var v = V(10,
            new KartenTitel("music.note", "Suno", Farbe.Kupfer),
            H(8,
                T("Suno-Konto", 13, FontWeights.SemiBold, Farbe.Text),
                Spacer(),
                T(anzeige.AnmeldungLaeuft ? "Anmeldung läuft …" : (anzeige.Verbunden ? "Verbunden" : "Nicht verbunden"), 13, null, anzeige.Verbunden ? Farbe.Gruen : Farbe.Text3)),
            T("Verbindet dein eigenes Suno-Konto über die offizielle Suno-Schnittstelle (MCP). Danach sagst du Jarvis im normalen Chat, was er mit Suno tun soll: " +
              "Songs und Playlists finden, Songs analysieren, herunterladen, neue Musik erzeugen, Credits abfragen. Was Credits oder Downloads kostet oder etwas löscht, " +
              $"fragt Jarvis vorher. Die Anmeldung bleibt verschlüsselt nur auf diesem {AppInfo.Kurz}.", 12, null, Farbe.Text2));
        if (anzeige.Verbunden)
        {
            if (anzeige.Seit is { } seit)
                VAnfuegen(v, T($"Verbunden seit {seit.ToString("dd.MM.yyyy, HH:mm", Deutsch)} Uhr.", 12, null, Farbe.Text3), 10);
            VAnfuegen(v, T($"Berechtigungen: {(anzeige.Scopes.Length == 0 ? "–" : anzeige.Scopes)}", 12, null, Farbe.Text3), 10);
            if (anzeige.Liste is { Werkzeuge.Count: > 0 } liste)
            {
                VAnfuegen(v, T($"{liste.Werkzeuge.Count} Suno-Werkzeuge" + (liste.Server.Length == 0 ? "" : $" · {liste.Server}"), 13, null, Farbe.Text), 10);
                foreach (var t in liste.Werkzeuge)
                    VAnfuegen(v, T($"• {t.Text("name") ?? ""} ({SunoWerkzeuge.Klasse(t).Wort()})", 11, null, Farbe.Text3), 10);
            }
            else
            {
                VAnfuegen(v, T("Das Werkzeugangebot ist noch nicht gelesen.", 12, null, Farbe.Text3), 10);
            }
        }
        if (anzeige.Meldung is { } m) VAnfuegen(v, T(m, 12, null, Farbe.Text), 10);
        var knoepfe = anzeige.Verbunden
            ? H(10,
                Kapsel("arrow.clockwise", "Werkzeuge neu lesen", anzeige.AktualisierenStarten),
                Kapsel("xmark.circle", "Trennen", TrennenFragen),
                Spacer())
            : H(10,
                Kapsel("link", anzeige.AnmeldungLaeuft ? "Anmeldung läuft im Browser …" : "Mit Suno verbinden", anzeige.AnmeldungStarten, hervorgehoben: true),
                anzeige.AnmeldungLaeuft ? Kapsel("xmark.circle", "Anmeldung abbrechen", anzeige.AnmeldungAbbrechen) : null,
                Spacer());
        VAnfuegen(v, knoepfe, 10);
        return Karte(v);
    }

    /// <summary>Trennen mit Rückfrage: Jarvis widerruft die Anmeldung bei Suno und löscht sie auf diesem Rechner.</summary>
    private void TrennenFragen()
    {
        if (!anzeige.Verbunden) return;
        if (Bestaetigen("Suno wirklich trennen?", $"Jarvis widerruft die Anmeldung bei Suno und löscht sie auf diesem {AppInfo.Kurz}.", "Ja, trennen"))
            anzeige.TrennenStarten();
    }
}
