using System.Runtime.InteropServices;

namespace JarvisWindows;

/// <summary>Fängt im Vollbild der Fernwartung jede echte Taste ab, bevor Windows hier sie auswertet (Win, Alt+Tab, Alt+F4, F1 bis F12 …), und meldet
/// Drücken, Wiederholen und Loslassen. Eigener Faden: Stockt die Oberfläche, bremst das die Tastatur nicht, und Windows wirft den Haken nicht hinaus.</summary>
internal sealed class TastenHaken : IDisposable
{
    [StructLayout(LayoutKind.Sequential)] private struct Taste { public uint Vk, Scan, Flags, Zeit; public IntPtr Extra; }
    [StructLayout(LayoutKind.Sequential)] private struct Botschaft { public IntPtr Fenster; public uint Nr; public IntPtr W, L; public uint Zeit; public int X, Y; }
    private delegate IntPtr Rueckruf(int n, IntPtr w, IntPtr l);
    [DllImport("user32.dll", SetLastError = true)] private static extern IntPtr SetWindowsHookExW(int art, Rueckruf r, IntPtr modul, uint faden);
    [DllImport("user32.dll")] private static extern bool UnhookWindowsHookEx(IntPtr h);
    [DllImport("user32.dll")] private static extern IntPtr CallNextHookEx(IntPtr h, int n, IntPtr w, IntPtr l);
    [DllImport("user32.dll")] private static extern int GetMessageW(out Botschaft b, IntPtr h, uint von, uint bis);
    [DllImport("user32.dll")] private static extern bool PeekMessageW(out Botschaft b, IntPtr h, uint von, uint bis, uint weg);
    [DllImport("user32.dll")] private static extern bool PostThreadMessageW(uint faden, uint nr, IntPtr w, IntPtr l);
    [DllImport("user32.dll")] private static extern short GetAsyncKeyState(int vk);
    [DllImport("user32.dll")] private static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] private static extern IntPtr OpenInputDesktop(uint flags, bool erben, uint rechte);
    [DllImport("user32.dll")] private static extern bool CloseDesktop(IntPtr h);
    [DllImport("kernel32.dll")] private static extern uint GetCurrentThreadId();
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode)] private static extern IntPtr GetModuleHandleW(string? name);

    private readonly IntPtr fenster;
    private readonly Action<TastenHaken, int, bool, bool> melde;
    private readonly Action<TastenHaken> beenden;
    private readonly Rueckruf rueckruf; // hält den Rückruf am Leben, solange Windows ihn kennt
    private readonly ManualResetEventSlim bereit = new();
    /// <summary>Gedrückt und geschluckt, nach Abtastcode (der Ziffernblock wechselt mit Umschalt den Tastencode); 0 = drüben nicht gemeldet.</summary>
    private readonly Dictionary<(uint, bool), int> unten = new();
    private uint faden;
    private IntPtr haken;

    /// <param name="melde">(Haken, Tastencode, gedrückt, Wiederholung) – kommt auf dem Faden des Hakens.</param>
    /// <param name="beenden">Strg+Alt+F11 gedrückt.</param>
    public TastenHaken(IntPtr fenster, Action<TastenHaken, int, bool, bool> melde, Action<TastenHaken> beenden)
    {
        this.fenster = fenster; this.melde = melde; this.beenden = beenden;
        rueckruf = Behandeln;
        new Thread(Lauf) { IsBackground = true, Name = "TastenHaken", Priority = ThreadPriority.Highest }.Start();
        bereit.Wait(2000);
    }

    public bool Aktiv => haken != IntPtr.Zero;

    private void Lauf()
    {
        faden = GetCurrentThreadId();
        PeekMessageW(out _, IntPtr.Zero, 0, 0, 0); // legt die Warteschlange an, sonst ginge ein frühes WM_QUIT verloren
        haken = SetWindowsHookExW(13, rueckruf, GetModuleHandleW(null), 0); // WH_KEYBOARD_LL
        bereit.Set();
        if (haken == IntPtr.Zero) return;
        while (GetMessageW(out _, IntPtr.Zero, 0, 0) > 0) { }
        UnhookWindowsHookEx(haken);
    }

    private IntPtr Behandeln(int n, IntPtr w, IntPtr l)
    {
        if (n < 0) return CallNextHookEx(haken, n, w, l);
        var t = Marshal.PtrToStructure<Taste>(l);
        var vk = (int)t.Vk;
        // Von Programmen erzeugte Tasten (Spracheingabe) gehen wie bisher den Weg über das Fenster.
        if ((t.Flags & 0x10) != 0 || vk is < 8 or >= 255) return CallNextHookEx(haken, n, w, l);
        // AltGr meldet hier zusätzlich ein künstliches Strg; das erzeugt der Rechner drüben selbst.
        if ((t.Scan & 0x200) != 0) return 1;
        var ort = (t.Scan, (t.Flags & 1) != 0);
        if ((t.Flags & 0x80) != 0)
        {
            // Hier schon vor dem Vollbild gedrückt: auch hier loslassen.
            if (!unten.Remove(ort, out var alt)) return CallNextHookEx(haken, n, w, l);
            if (alt != 0) melde(this, alt, false, false);
            return Durch(vk) ? CallNextHookEx(haken, n, w, l) : 1;
        }
        if (unten.TryGetValue(ort, out var schon))
        {
            if (schon != 0) melde(this, schon, true, true);
            return Durch(vk) ? CallNextHookEx(haken, n, w, l) : 1;
        }
        if (GetForegroundWindow() != fenster || (GetAsyncKeyState(vk) & 0x8000) != 0) return CallNextHookEx(haken, n, w, l);
        if (vk == 0x7A && (Haelt(0xA2) || Haelt(0xA3)) && Haelt(0xA4)) { unten[ort] = 0; beenden(this); return 1; }
        // Win+L sperrte den Rechner drüben, und aus der Ferne lässt er sich nicht entsperren.
        if (vk == 0x4C && (Haelt(0x5B) || Haelt(0x5C))) { unten[ort] = 0; return 1; }
        unten[ort] = vk;
        melde(this, vk, true, false);
        return Durch(vk) ? CallNextHookEx(haken, n, w, l) : 1;
    }

    private bool Haelt(int vk) => unten.ContainsValue(vk);

    /// <summary>Num schaltet auch hier um, sonst lieferte der Ziffernblock weiter die alten Tasten.</summary>
    private static bool Durch(int vk) => vk == 0x90;

    /// <summary>false bei Sperrbildschirm, UAC-Abfrage und Strg+Alt+Entf: Dort kommt kein Loslassen mehr an.</summary>
    public static bool SchreibtischDa()
    {
        var d = OpenInputDesktop(0, false, 0x0100);
        if (d == IntPtr.Zero) return false;
        CloseDesktop(d);
        return true;
    }

    public void Dispose()
    {
        if (faden != 0) PostThreadMessageW(faden, 0x0012, IntPtr.Zero, IntPtr.Zero); // WM_QUIT
    }
}
