using System.Globalization;
using NAudio.Wave;
using NAudio.Wave.SampleProviders;
using Windows.Media.Editing;
using Windows.Storage;

namespace JarvisWindows;

/// <summary>Was ein Video ist, ohne es zu laden: Dauer, Bildgröße (aufrecht), Bildrate, Tonspur.</summary>
public sealed record VideoInfo(long DauerMs, int Breite, int Hoehe, double? Fps, bool HatTon, string Mime);

/// <summary>Ein Einzelbild mit seiner Zeit in Sekunden ab Videobeginn (die tatsächlich dekodierte Stelle).</summary>
public sealed record VideoBild(double Sekunde, string DataUrl, int Bytes);

/// <summary>Ein Tonabschnitt als WAV (mono, 16 kHz) ab Start Sekunden.</summary>
public sealed record VideoTon(double Start, double Ende, string DataUrl, int Bytes);

public class VideoFehler : Exception { public VideoFehler(string meldung) : base(meldung) { } }

/// <summary>Astra war schon für den ersten Schritt nicht erreichbar oder nicht bestätigt: Am Video wurde noch nichts gelesen.</summary>
public sealed class AstraNichtVerfuegbar : VideoFehler { public AstraNichtVerfuegbar(string meldung) : base(meldung) { } }

/// <summary>Liest ein Video direkt aus seiner Datei, abschnittsweise (Handy `video/VideoQuelle.kt`): Einzelbilder über Windows.Media.Editing
/// (MediaComposition, genaue Bildstelle), Ton über Media Foundation (NAudio). Die Datei wird nie ganz geladen oder kopiert; im Speicher
/// liegt nur der angefragte Abschnitt. Bordmittel von Windows, kein ffmpeg nötig.</summary>
public static class VideoQuelle
{
    public const int TON_RATE = 16_000;
    private const int BILD_KANTE_MAX = 1024;
    private const int JPEG_QUALITAET = 70;
    private static readonly CultureInfo De = CultureInfo.GetCultureInfo("de-DE");

    /// <summary>Endungen, die Windows mit Bordmitteln in der Regel dekodiert (MP4, MOV mit H.264/HEVC, WMV, AVI, MKV, WebM, 3GP).</summary>
    public static readonly string[] Endungen = { ".mp4", ".m4v", ".mov", ".wmv", ".avi", ".mkv", ".webm", ".3gp", ".mts", ".m2ts" };
    public static bool IstVideo(string pfad) => Endungen.Contains(Path.GetExtension(pfad).ToLowerInvariant());

    private static async Task<(StorageFile Datei, MediaClip Clip)> Oeffnen(string pfad, string fehler)
    {
        try
        {
            var datei = await StorageFile.GetFileFromPathAsync(Path.GetFullPath(pfad));
            var clip = await MediaClip.CreateFromFileAsync(datei);
            return (datei, clip);
        }
        catch (Exception) { throw new VideoFehler(fehler); }
    }

    public static async Task<VideoInfo> Info(string pfad)
    {
        var (datei, clip) = await Oeffnen(pfad, "Das Video lässt sich nicht öffnen (Datei nicht mehr erreichbar oder Format unbekannt).");
        var dauer = (long)clip.OriginalDuration.TotalMilliseconds;
        if (dauer <= 0) throw new VideoFehler("Die Länge des Videos lässt sich nicht lesen.");
        var props = await datei.Properties.GetVideoPropertiesAsync();
        int w = (int)props.Width, h = (int)props.Height;
        if (w == 0 || h == 0) throw new VideoFehler("Die Datei enthält keine Videospur.");
        var aufrecht = props.Orientation is Windows.Storage.FileProperties.VideoOrientation.Rotate90 or Windows.Storage.FileProperties.VideoOrientation.Rotate270;
        double? fps = null;
        try
        {
            // System.Video.FrameRate: Bilder je 1000 Sekunden.
            var p = await datei.Properties.RetrievePropertiesAsync(new[] { "System.Video.FrameRate" });
            if (p.TryGetValue("System.Video.FrameRate", out var f) && f is uint r && r > 0) fps = r / 1000.0;
        }
        catch { }
        var ton = clip.EmbeddedAudioTracks.Count > 0;
        // Probebild: Kann der Rechner die Videospur nicht dekodieren, merkt Frank das gleich beim Anhängen.
        if (await Einzelbild(Komposition(clip), TimeSpan.Zero, 160, aufrecht ? h : w, aufrecht ? w : h) == null)
            throw new VideoFehler($"Dieses Videoformat kann der {AppInfo.Kurz} nicht dekodieren.");
        return new VideoInfo(dauer, aufrecht ? h : w, aufrecht ? w : h, fps, ton, datei.ContentType ?? "");
    }

    /// <summary>Ein kleines Vorschaubild für die Anhangkachel (null, wenn es nicht geht).</summary>
    public static async Task<byte[]?> Vorschau(string pfad, VideoInfo info, int kante)
    {
        try
        {
            var (_, clip) = await Oeffnen(pfad, "");
            var t = TimeSpan.FromMilliseconds(Math.Min(1000, info.DauerMs / 2));
            return await Einzelbild(Komposition(clip), t, kante, info.Breite, info.Hoehe);
        }
        catch { return null; }
    }

    /// <summary>Ein Bild an genau dieser Stelle (nächstes Bild, nicht das Schlüsselbild), längste Kante höchstens kante, als JPEG.</summary>
    private static MediaComposition Komposition(MediaClip clip)
    {
        var k = new MediaComposition();
        k.Clips.Add(clip);
        return k;
    }

    private static async Task<byte[]?> Einzelbild(MediaComposition komposition, TimeSpan zeit, int kante, int breite, int hoehe)
    {
        try
        {
            var f = Math.Min(1.0, kante / (double)Math.Max(1, Math.Max(breite, hoehe)));
            var w = Math.Max(1, (int)Math.Round(breite * f));
            var h = Math.Max(1, (int)Math.Round(hoehe * f));
            var dauer = komposition.Duration;
            if (zeit >= dauer) zeit = dauer - TimeSpan.FromMilliseconds(1);
            if (zeit < TimeSpan.Zero) zeit = TimeSpan.Zero;
            using var strom = await komposition.GetThumbnailAsync(zeit, w, h, VideoFramePrecision.NearestFrame);
            if (strom == null) return null;
            using var lesen = strom.AsStreamForRead();
            using var m = new MemoryStream();
            await lesen.CopyToAsync(m);
            return BildHelfer.JpgDaten(m.ToArray(), Math.Min(kante, BILD_KANTE_MAX), JPEG_QUALITAET);
        }
        catch { return null; }
    }

    /// <summary>Einzelbilder von start bis ausschließlich ende (Sekunden) mit proSekunde Bildern je Sekunde, längste Kante kante.
    /// fortschritt bekommt (fertig, gesamt).</summary>
    public static async Task<List<VideoBild>> Bilder(string pfad, VideoInfo info, double start, double ende, double proSekunde, int kante,
                                                     Action<int, int>? fortschritt = null, CancellationToken ct = default)
    {
        var zeiten = new List<double>();
        for (var i = 0; ; i++)
        {
            var t = start + i / proSekunde;
            if (t >= ende - 1e-6) break;
            zeiten.Add(t);
        }
        if (zeiten.Count == 0) return new List<VideoBild>();
        var (_, clip) = await Oeffnen(pfad, "Das Video ist nicht mehr erreichbar (gelöscht, verschoben oder umbenannt). Bitte erneut anhängen.");
        var k = Math.Clamp(kante, 160, BILD_KANTE_MAX);
        var komposition = Komposition(clip);
        var aus = new List<VideoBild>(zeiten.Count);
        for (var i = 0; i < zeiten.Count; i++)
        {
            ct.ThrowIfCancellationRequested();
            var t = zeiten[i];
            var roh = await Einzelbild(komposition, TimeSpan.FromSeconds(t), k, info.Breite, info.Hoehe);
            if (roh != null) aus.Add(new VideoBild(t, "data:image/jpeg;base64," + Convert.ToBase64String(roh), roh.Length));
            fortschritt?.Invoke(i + 1, zeiten.Count);
        }
        return aus;
    }

    /// <summary>Der Ton von start bis ende (Sekunden) als WAV, mono, 16 kHz, 16 Bit. Dekodiert nur diesen Abschnitt; was fehlt, bleibt still.
    /// null, wenn das Video keine Tonspur hat.</summary>
    public static VideoTon? Ton(string pfad, double start, double ende, CancellationToken ct = default)
    {
        MediaFoundationReader leser;
        try { leser = new MediaFoundationReader(Path.GetFullPath(pfad)); }
        catch (Exception) { throw new VideoFehler("Das Video ist nicht mehr erreichbar oder hat keine lesbare Tonspur. Bitte erneut anhängen."); }
        using (leser)
        {
            if (leser.WaveFormat.Channels <= 0) return null;
            try { leser.CurrentTime = TimeSpan.FromSeconds(Math.Max(0, start)); }
            catch (Exception) { throw new VideoFehler("Die Tonspur lässt sich an dieser Stelle nicht lesen."); }
            var kanaele = leser.WaveFormat.Channels;
            ISampleProvider quelle = leser.ToSampleProvider();
            if (quelle.WaveFormat.SampleRate != TON_RATE) quelle = new WdlResamplingSampleProvider(quelle, TON_RATE);
            var anzahl = Math.Max(1, (int)((ende - start) * TON_RATE));
            var pcm = new short[anzahl];
            var puffer = new float[4096 * kanaele];
            var k = 0;
            while (k < anzahl)
            {
                ct.ThrowIfCancellationRequested();
                var gelesen = quelle.Read(puffer, 0, Math.Min(puffer.Length, (anzahl - k) * kanaele));
                if (gelesen <= 0) break;
                for (var j = 0; j + kanaele <= gelesen && k < anzahl; j += kanaele)
                {
                    var wert = 0f;
                    for (var c = 0; c < kanaele; c++) wert += puffer[j + c];
                    wert /= kanaele;
                    pcm[k++] = (short)Math.Round(Math.Clamp(wert, -1f, 1f) * 32767);
                }
            }
            // Fehlt am Ende etwas (Tonspur kürzer als das Bild): mit dem letzten Wert füllen, damit kein Knacken entsteht.
            for (var j = k; j < anzahl && k > 0; j++) pcm[j] = pcm[k - 1];
            var wav = Wav(pcm);
            return new VideoTon(start, ende, "data:audio/wav;base64," + Convert.ToBase64String(wav), wav.Length);
        }
    }

    private static byte[] Wav(short[] pcm)
    {
        var daten = pcm.Length * 2;
        using var m = new MemoryStream(44 + daten);
        using var b = new BinaryWriter(m);
        b.Write("RIFF"u8.ToArray()); b.Write(36 + daten); b.Write("WAVE"u8.ToArray());
        b.Write("fmt "u8.ToArray()); b.Write(16); b.Write((short)1); b.Write((short)1); b.Write(TON_RATE); b.Write(TON_RATE * 2); b.Write((short)2); b.Write((short)16);
        b.Write("data"u8.ToArray()); b.Write(daten);
        foreach (var s in pcm) b.Write(s);
        b.Flush();
        return m.ToArray();
    }

    /// <summary>Sekunden als „m:ss“ bzw. „h:mm:ss“, mit Zehnteln, wenn genau.</summary>
    public static string Zeit(double s, bool genau = false)
    {
        var ganz = Math.Max(0, s);
        var sek = (long)ganz;
        long h = sek / 3600, m = sek % 3600 / 60, rest = sek % 60;
        var zehntel = genau ? "," + Math.Clamp((int)((ganz - sek) * 10), 0, 9) : "";
        return h > 0 ? $"{h}:{m:00}:{rest:00}{zehntel}" : $"{m}:{rest:00}{zehntel}";
    }

    /// <summary>Zahl mit deutschem Komma und fester Nachkommazahl (wie "%.1f".format im Original, auf dem deutschen Handy).</summary>
    public static string Zahl(double v, int stellen) => v.ToString("F" + stellen, De);
}
