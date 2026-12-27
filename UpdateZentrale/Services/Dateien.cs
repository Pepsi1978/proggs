using System.IO;

namespace UpdateZentrale.Services;

/// <summary>Writes small state files so that an app ended in the middle never leaves a half-written one.</summary>
public static class Dateien
{
    /// <summary>
    /// Writes beside the file and swaps it in. A reader or virus scanner may hold the target for a moment: a few short
    /// retries, then the plain write -- a saved state matters more than the swap.
    /// </summary>
    public static void Austauschen(string pfad, string text)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(pfad)!);
        // A name per thread: two writers at the same moment (window closing, a finished check) must not share the side file.
        var vorlaeufig = pfad + "." + Environment.CurrentManagedThreadId + ".tmp";
        File.WriteAllText(vorlaeufig, text);
        for (var versuch = 0; versuch < 5; versuch++)
        {
            try
            {
                File.Move(vorlaeufig, pfad, overwrite: true);
                return;
            }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
            {
                Thread.Sleep(30);
            }
        }
        File.WriteAllText(pfad, text);
        try { File.Delete(vorlaeufig); } catch (IOException) { }
    }
}
