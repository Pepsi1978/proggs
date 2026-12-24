using System.IO;
using System.Speech.AudioFormat;
using System.Speech.Synthesis;
using NAudio.CoreAudioApi;
using NAudio.Wave;
using NAudio.Wave.SampleProviders;

namespace JarvisWindows;

/// <summary>Eine eigene kleine Wiedergabe (24 kHz mono) mit Lautstärke und Pause, unabhängig von Jarvis' Vorlesestimme: für Atemgeräusch, Ansagen und mentale Sätze.</summary>
public sealed class TonAusgabe : IDisposable
{
    public const int Rate = 24_000;
    private readonly Quelle quelle = new();
    private readonly VolumeSampleProvider regler;
    private readonly object schloss = new();
    private WasapiOut? ausgabe;
    private volatile bool laeuft, zu;
    private string? geraetId;

    public TonAusgabe() => regler = new VolumeSampleProvider(quelle);

    public float Lautstaerke { get => regler.Volume; set => regler.Volume = value; }
    public bool Steht { get => quelle.Steht; set => quelle.Steht = value; }
    /// <summary>Es ist noch etwas zu spielen und das Gerät läuft.</summary>
    public bool Spielt => laeuft && quelle.Offen;

    /// <summary>Öffnet das Standardgerät; nach einem Gerätewechsel oder Abbruch neu, sonst ohne Wirkung. Nie auf dem Hauptfaden; wirft, wenn es keine Ausgabe gibt.</summary>
    public void Oeffne()
    {
        lock (schloss)
        {
            if (zu) return;
            using var en = new MMDeviceEnumerator();
            var geraet = en.GetDefaultAudioEndpoint(DataFlow.Render, Role.Console);
            if (laeuft && geraetId == geraet.ID) { geraet.Dispose(); return; }
            Schliesse();
            WaveFormat misch;
            using (var client = geraet.AudioClient) misch = client.MixFormat;
            ISampleProvider q = regler;
            if (misch.SampleRate != Rate) q = new WdlResamplingSampleProvider(q, misch.SampleRate);
            if (misch.Channels > 1) q = new AufKanaele(q, misch.Channels);
            var w = new WasapiOut(geraet, AudioClientShareMode.Shared, true, 80);
            w.PlaybackStopped += (_, _) => { if (ReferenceEquals(ausgabe, w)) laeuft = false; };
            w.Init(new SampleToWaveProvider(q));
            w.Play();
            ausgabe = w; geraetId = geraet.ID; laeuft = true;
        }
    }

    public void Spiele(float[] ton, double abSekunde = 0) => quelle.Spiele(ton, abSekunde);
    public void Leeren() => quelle.Leeren();

    private void Schliesse() { var a = ausgabe; ausgabe = null; laeuft = false; if (a != null) try { a.Stop(); a.Dispose(); } catch { } }
    public void Dispose() { zu = true; quelle.Leeren(); _ = Task.Run(() => { lock (schloss) Schliesse(); }); }

    /// <summary>Spielt genau einen Ton; davor, danach und in der Pause Stille, damit die Ausgabe offen bleibt.</summary>
    private sealed class Quelle : ISampleProvider
    {
        private readonly object schloss = new();
        private float[] ton = Array.Empty<float>();
        private int pos;
        public volatile bool Steht;
        public WaveFormat WaveFormat { get; } = WaveFormat.CreateIeeeFloatWaveFormat(Rate, 1);
        public bool Offen { get { lock (schloss) return pos < ton.Length; } }
        public void Spiele(float[] t, double abSekunde) { lock (schloss) { ton = t; pos = Math.Clamp((int)(abSekunde * Rate), 0, t.Length); } }
        public void Leeren() { lock (schloss) { ton = Array.Empty<float>(); pos = 0; } }
        public int Read(float[] buffer, int offset, int count)
        {
            lock (schloss)
            {
                var n = Steht ? 0 : Math.Min(count, ton.Length - pos);
                if (n > 0) { Array.Copy(ton, pos, buffer, offset, n); pos += n; }
                Array.Clear(buffer, offset + n, count - n);
            }
            return count;
        }
    }

    private sealed class AufKanaele : ISampleProvider
    {
        private readonly ISampleProvider q;
        private float[] mono = Array.Empty<float>();
        public AufKanaele(ISampleProvider q, int kanaele) { this.q = q; WaveFormat = WaveFormat.CreateIeeeFloatWaveFormat(q.WaveFormat.SampleRate, kanaele); }
        public WaveFormat WaveFormat { get; }
        public int Read(float[] buffer, int offset, int count)
        {
            var k = WaveFormat.Channels;
            var n = count / k;
            if (mono.Length < n) mono = new float[n];
            var da = q.Read(mono, 0, n);
            for (var i = 0; i < da; i++) for (var c = 0; c < k; c++) buffer[offset + i * k + c] = mono[i];
            return da * k;
        }
    }
}

/// <summary>Text → fertiger Ton (24 kHz mono) mit Franks gewählter Vorlesestimme, sonst mit der Systemstimme; null, wenn beides nicht geht.</summary>
public static class KlangText
{
    public static Task<float[]?> Erzeuge(string text, CancellationToken ct = default)
    {
        var sauber = SprechText.FuerStimme(text);
        if (sauber.Length == 0) return Task.FromResult<float[]?>(null);
        var stand = Haupt.Wert(() => VorleseEinstellungen.Shared.Stand());
        return Task.Run(async () =>
        {
            if (stand.Anbieter != VorleseAnbieter.System)
                try
                {
                    var (ton, anbieter) = await VorleseSynthese.Synthetisiere(sauber, stand, ct).ConfigureAwait(false);
                    if (VorleseSynthese.Puffer(ton, anbieter.IstGemini ? stand.Tempo(anbieter) : 1) is { Length: > 0 } p) return p;
                }
                catch (OperationCanceledException) when (ct.IsCancellationRequested) { return null; }
                catch (Exception ex) { Log("sprache", $"Vorlesen in den Tools: {ex.Message}", wo: "Tools"); }
            return ct.IsCancellationRequested ? null : System(sauber, stand.Tempo(VorleseAnbieter.System));
        });
    }

    private static float[]? System(string text, double tempo)
    {
        try
        {
            using var s = new SpeechSynthesizer();
            Stimme.WaehleBesteDeutscheStimme(s);
            s.Rate = Math.Clamp((int)Math.Round(10 * Math.Log(Math.Max(tempo, 0.1), 3)), -10, 10);
            using var m = new MemoryStream();
            s.SetOutputToAudioStream(m, new SpeechAudioFormatInfo(TonAusgabe.Rate, AudioBitsPerSample.Sixteen, AudioChannel.Mono));
            s.Speak(text);
            s.SetOutputToNull();
            var b = m.ToArray();
            var aus = new float[b.Length / 2];
            for (var i = 0; i < aus.Length; i++) aus[i] = BitConverter.ToInt16(b, i * 2) / 32768f;
            return aus.Length == 0 ? null : aus;
        }
        catch (Exception ex) { Log("sprache", $"Systemstimme in den Tools: {ex.Message}", wo: "Tools"); return null; }
    }
}

/// <summary>Hält den Rechner wach, solange Übung oder Vorlesen laufen. Immer vom Hauptfaden: Windows merkt sich den Wunsch je Faden.</summary>
public static class WachHalter
{
    private static readonly Dictionary<object, bool> Gruende = new();
    [System.Runtime.InteropServices.DllImport("kernel32.dll")]
    private static extern uint SetThreadExecutionState(uint zustand);

    public static void Setze(object grund, bool an, bool bildschirm = false)
    {
        if (an) Gruende[grund] = bildschirm; else if (!Gruende.Remove(grund)) return;
        // ES_CONTINUOUS, dazu ES_SYSTEM_REQUIRED und, wenn jemand hinsieht, ES_DISPLAY_REQUIRED.
        try { SetThreadExecutionState(0x80000000u | (Gruende.Count > 0 ? 1u : 0) | (Gruende.ContainsValue(true) ? 2u : 0)); } catch { }
    }
}
