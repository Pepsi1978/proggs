using System.Diagnostics;

namespace JarvisWindows;

/// <summary>Stellt eine rein lesende Anfrage erneut, solange die Antwort ausbleibt. Wechselt das Handy das Netz, reicht der Relay die Anfrage noch
/// an die tote Verbindung weiter: Sie ist verloren, auch wenn das Handy Sekunden später wieder da ist, und nur eine neue kommt an
/// (02.01.2027: Handy nach 16 Sekunden zurück, „Zeitüberschreitung der Anfrage.“ nach 30). Nie für Aufrufe, die etwas ändern.</summary>
public static class Nachfassen
{
    /// <summary>Über den 8 Sekunden, die der Relay selbst auf ein getrenntes Handy wartet.</summary>
    public static readonly TimeSpan Abstand = TimeSpan.FromSeconds(10);

    /// <summary>Die erste gelungene Antwort gewinnt; frühere Anfragen laufen weiter, ein langsames Handy verliert also nichts. Die Frist gilt für alle
    /// zusammen. Scheitern alle, kommt der Fehler der ersten, wie ohne Nachfassen.</summary>
    public static async Task<T> Lauf<T>(Func<TimeSpan, CancellationToken, Task<T>> anfrage, TimeSpan frist, TimeSpan abstand, CancellationToken ct)
    {
        using var ende = CancellationTokenSource.CreateLinkedTokenSource(ct);
        var uhr = Stopwatch.StartNew();
        var alle = new List<Task<T>> { anfrage(frist, ende.Token) };
        try
        {
            while (true)
            {
                ct.ThrowIfCancellationRequested();
                var offen = alle.Where(t => !t.IsCompleted).Cast<Task>().ToList();
                if (alle.FirstOrDefault(t => t.IsCompletedSuccessfully) is { } fertig) return await fertig.ConfigureAwait(false);
                if (offen.Count == 0) return await alle[0].ConfigureAwait(false);
                var naechste = abstand * alle.Count;
                var takt = naechste < frist && uhr.Elapsed < frist ? Task.Delay(naechste > uhr.Elapsed ? naechste - uhr.Elapsed : TimeSpan.Zero, ende.Token) : null;
                if (takt != null) offen.Add(takt);
                if (await Task.WhenAny(offen).ConfigureAwait(false) != takt) continue;
                var rest = frist - uhr.Elapsed;
                if (rest > TimeSpan.Zero && !ct.IsCancellationRequested) alle.Add(anfrage(rest, ende.Token));
            }
        }
        finally
        {
            ende.Cancel();
            // Späte Fehler der übrigen ansehen, sonst gälten sie als unbeobachtet.
            foreach (var t in alle)
                _ = t.ContinueWith(v => _ = v.Exception, CancellationToken.None, TaskContinuationOptions.ExecuteSynchronously, TaskScheduler.Default);
        }
    }
}
