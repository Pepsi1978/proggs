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
    private readonly Action<TastenHaken, int, int, bool, bool> melde;
    private readonly Action<TastenHaken> beenden;
    private readonly Rueckruf rueckruf; // hält den Rückruf am Leben, solange Windows ihn kennt
    private readonly ManualResetEventSlim bereit = new();
    /// <summary>Gedrückt und geschluckt, nach Abtastcode (der Ziffernblock wechselt mit Umschalt den Tastencode); 0 = drüben nicht gemeldet.</summary>
    private readonly Dictionary<(uint, bool), (int Vk, int Lage)> unten = new();
    /// <summary>Zusatztasten, die beim Setzen schon gedrückt waren: Windows hier kennt sie, das Loslassen muss also auch hier ankommen.</summary>
    private readonly HashSet<int> geerbt = new();
    private bool kunstStrg, endeVorgemerkt;
    private uint faden;
    private IntPtr haken;

    /// <param name="melde">(Haken, Tastencode, Lage = Abtastcode + 256 bei erweiterten Tasten, gedrückt, Wiederholung) – kommt auf dem Faden des Hakens.</param>
    /// <param name="beenden">Strg+Alt+F11 gedrückt und wieder losgelassen.</param>
    public TastenHaken(IntPtr fenster, Action<TastenHaken, int, int, bool, bool> melde, Action<TastenHaken> beenden)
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
        if (haken != IntPtr.Zero) Uebernehmen();
        bereit.Set();
        if (haken == IntPtr.Zero) return;
        while (GetMessageW(out _, IntPtr.Zero, 0, 0) > 0) { }
        UnhookWindowsHookEx(haken);
    }

    /// <summary>Strg, Umschalt, Alt oder Win schon gehalten: drüben ebenfalls drücken, sonst tippte Strg+C dort nur ein „c“.</summary>
    private void Uebernehmen()
    {
        foreach (var (vk, lage) in new[] { (0xA0, 0x2A), (0xA1, 0x36), (0xA2, 0x1D), (0xA3, 0x11D), (0xA4, 0x38), (0xA5, 0x138), (0x5B, 0x15B), (0x5C, 0x15C) })
        {
            // Bei AltGr ist das linke Strg nur künstlich.
            if (!Gedrueckt(vk) || (vk == 0xA2 && Gedrueckt(0xA5))) continue;
            unten[Ort((uint)vk, 0, false)] = (vk, lage);
            geerbt.Add(vk);
            melde(this, vk, lage, true, false);
            if (vk is 0xA4 or 0x5B or 0x5C) Entschaerfen();
        }
    }

    /// <summary>Unbelegte Taste zwischen Drücken und Loslassen: Alt oder Win allein öffnete drüben sonst das Menü bzw. das Startmenü.</summary>
    private void Entschaerfen() { melde(this, 0xE8, 0, true, false); melde(this, 0xE8, 0, false, false); }

    private static bool Gedrueckt(int vk) => (GetAsyncKeyState(vk) & 0x8000) != 0;
    private static bool Zusatz(int vk) => vk is (>= 0xA0 and <= 0xA5) or 0x5B or 0x5C;
    private static (uint, bool) Ort(uint vk, uint scan, bool erweitert) => Zusatz((int)vk) ? (vk + 0x10000, false) : (scan, erweitert);

    private IntPtr Behandeln(int n, IntPtr w, IntPtr l)
    {
        IntPtr Weiter() => CallNextHookEx(haken, n, w, l);
        if (n < 0) return Weiter();
        var t = Marshal.PtrToStructure<Taste>(l);
        var vk = (int)t.Vk;
        var hoch = (t.Flags & 0x80) != 0;
        // Von Programmen erzeugte Tasten (Spracheingabe) gehen wie bisher den Weg über das Fenster. 3 = Strg+Pause.
        if ((t.Flags & 0x10) != 0 || (vk < 8 && vk != 3) || vk >= 255) return Weiter();
        if ((t.Scan & 0x200) != 0)
        {
            if (vk == 0xA2)
            {
                // AltGr meldet hier zusätzlich ein künstliches Strg; das erzeugt der Rechner drüben selbst.
                if (hoch) { if (!kunstStrg) return Weiter(); kunstStrg = false; return 1; }
                if (!kunstStrg && (GetForegroundWindow() != fenster || Gedrueckt(0xA2))) return Weiter();
                kunstStrg = true;
                return 1;
            }
            // Umschalt+Ziffernblock: Windows lässt Umschalt für die eine Taste künstlich los, drüben also auch.
            if (!Haelt(vk)) return Weiter();
            melde(this, vk, vk == 0xA1 ? 0x36 : 0x2A, !hoch, false);
            return geerbt.Contains(vk) ? Weiter() : 1;
        }
        var erweitert = (t.Flags & 1) != 0;
        var ort = Ort(t.Vk, t.Scan, erweitert);
        if (hoch)
        {
            // Hier schon vor dem Vollbild gedrückt: auch hier loslassen.
            if (!unten.Remove(ort, out var alt)) return Weiter();
            if (alt.Vk != 0) melde(this, alt.Vk, alt.Lage, false, false);
            // Erst wenn alles losgelassen ist: Sonst schaltete die Wiederholung von F11 das Vollbild gleich wieder ein.
            if (endeVorgemerkt && !unten.ContainsKey(F11) && !Strg && !Haelt(0xA4)) { endeVorgemerkt = false; beenden(this); }
            return geerbt.Remove(vk) || Durch(vk) ? Weiter() : 1;
        }
        if (unten.TryGetValue(ort, out var schon))
        {
            if (schon.Vk != 0) melde(this, schon.Vk, schon.Lage, true, true);
            return geerbt.Contains(vk) || Durch(vk) ? Weiter() : 1;
        }
        if (GetForegroundWindow() != fenster || Gedrueckt(vk)) return Weiter();
        if (ort == F11 && Strg && Haelt(0xA4)) { unten[ort] = default; endeVorgemerkt = true; return 1; }
        // Win+L sperrte den Rechner drüben, und aus der Ferne lässt er sich nicht entsperren.
        if (vk == 0x4C && (Haelt(0x5B) || Haelt(0x5C))) { unten[ort] = default; Entschaerfen(); return 1; }
        // Das rechte Umschalt meldet Windows als erweitert, die Taste selbst ist es nicht.
        var lage = (int)(t.Scan & 0xFF) + (erweitert && vk != 0xA1 ? 256 : 0);
        unten[ort] = (vk, lage);
        melde(this, vk, lage, true, false);
        return Durch(vk) ? Weiter() : 1;
    }

    private static readonly (uint, bool) F11 = (0x57, false);
    private bool Strg => Haelt(0xA2) || Haelt(0xA3);
    private bool Haelt(int vk) => unten.ContainsKey(Ort((uint)vk, 0, false));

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
