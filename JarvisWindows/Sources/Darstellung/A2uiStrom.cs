using System.Text;

namespace JarvisWindows;

/// <summary>Dynamisches Design in Echtzeit (wie am Handy ab 1.8.1045): liest die Ausgabe des Gestalters, während sie entsteht. Jeder
/// vollständig geschriebene Baustein der components-Liste kommt einzeln in `Bausteine` (Klammern und Zeichenketten werden
/// mitgezählt, unfertige Bausteine nie gelesen). Läuft im Strom des Modells (Hintergrundfaden), deshalb mit Sperre.</summary>
public sealed class A2uiStrom
{
    private readonly object sperre = new();
    /// <summary>UTF-8-Bytes: Alle Strukturzeichen von JSON sind ASCII, Mehrbyte-Zeichen stehen nur in Zeichenketten.</summary>
    private readonly List<byte> roh = new();
    private int pos;
    private bool gefunden;
    private int tiefe;
    private bool imText;
    private bool flucht;
    private int objAb = -1;
    private bool zu;
    private readonly List<object?> liste = new();
    private static readonly byte[] Schluessel = Encoding.UTF8.GetBytes("\"components\"");

    /// <summary>Die bisher vollständigen Bausteine (Kopie, sicher für den Aufrufer).</summary>
    public List<object?> Bausteine { get { lock (sperre) return new List<object?>(liste); } }

    /// <summary>Hängt ein Stück an; true = mindestens ein Baustein ist neu vollständig.</summary>
    public bool Neu(string delta)
    {
        lock (sperre)
        {
            if (zu) return false;
            roh.AddRange(Encoding.UTF8.GetBytes(delta));
            if (!gefunden)
            {
                var k = Suche(Schluessel, roh);
                if (k < 0) return false;
                var klammer = roh.IndexOf((byte)'[', k);
                if (klammer < 0) return false;
                gefunden = true;
                pos = klammer + 1;
            }
            var neu = false;
            while (pos < roh.Count && !zu)
            {
                var c = roh[pos];
                if (imText)
                {
                    if (flucht) flucht = false;
                    else if (c == (byte)'\\') flucht = true;
                    else if (c == (byte)'"') imText = false;
                }
                else
                {
                    switch (c)
                    {
                        case (byte)'"': imText = true; break;
                        case (byte)'{' or (byte)'[':
                            if (tiefe == 0 && c == (byte)'{') objAb = pos;
                            tiefe++;
                            break;
                        case (byte)'}' or (byte)']':
                            if (tiefe == 0) { zu = true; break; }
                            tiefe--;
                            if (tiefe == 0 && c == (byte)'}' && objAb >= 0)
                            {
                                var stueck = roh.GetRange(objAb, pos - objAb + 1).ToArray();
                                try { if (JSON.Wert(stueck) is JSONObjekt o) { liste.Add(o); neu = true; } } catch { }
                                objAb = -1;
                            }
                            break;
                    }
                }
                pos++;
            }
            return neu;
        }
    }

    private static int Suche(byte[] muster, List<byte> d)
    {
        for (var i = 0; i + muster.Length <= d.Count; i++)
        {
            var passt = true;
            for (var j = 0; j < muster.Length && passt; j++) passt = d[i + j] == muster[j];
            if (passt) return i;
        }
        return -1;
    }
}

/// <summary>Die entstehende Oberfläche einer Antwort: wächst mit jedem fertigen Baustein des Gestalters (`Zeige`), bis das geprüfte
/// Endlayout an der Nachricht hängt. Nur im Speicher, nie gespeichert. Nur auf dem Hauptfaden ändern.</summary>
public sealed class A2uiEntwurf : Beobachtbar
{
    public DateTime Beginn { get; }
    /// <summary>true = früh gestartet, parallel zum Schreiben der Antwort (zeigt dann nur Daten, der Text bleibt offen).</summary>
    public bool Frueh { get; }
    private A2uiLayout.Knoten? wurzel;
    /// <summary>Gemeldet nur bei einem neuen Stand (Vergleich per Verweis: Records mit Listen gleichen sich sonst nie).</summary>
    public A2uiLayout.Knoten? Wurzel => wurzel;
    private int bausteine;
    public int Bausteine { get => bausteine; private set => Setze(ref bausteine, value); }
    public DateTime? ErsterBausteinAm { get; private set; }
    private bool fertig;
    /// <summary>Der Gestalter ist fertig (mit Endstand) oder ohne Layout geendet: keine Fortschrittsanzeige mehr.</summary>
    public bool Fertig { get => fertig; private set => Setze(ref fertig, value); }
    public bool OhneLayout { get; private set; }

    public A2uiEntwurf(bool frueh) { Beginn = DateTime.Now; Frueh = frueh; }

    public void Zeige(A2uiLayout.Knoten w, int anzahl)
    {
        // Zwischenstände kommen über den Hauptfaden: ein älterer, später eintreffender überschreibt nie einen neueren.
        if (Fertig || anzahl < Bausteine) return;
        ErsterBausteinAm ??= DateTime.Now;
        // Baustein-Zahl zuerst, die Wurzel zuletzt: Die Oberfläche zeichnet bei der Wurzel neu und liest dann beides.
        Bausteine = anzahl;
        if (!ReferenceEquals(wurzel, w)) { wurzel = w; Melde(nameof(Wurzel)); }
    }

    public void Abschliessen(A2uiLayout.Knoten? endstand, int anzahl)
    {
        if (endstand != null)
        {
            ErsterBausteinAm ??= DateTime.Now;
            Bausteine = Math.Max(Bausteine, anzahl);
            if (!ReferenceEquals(wurzel, endstand)) { wurzel = endstand; Melde(nameof(Wurzel)); }
        }
        else OhneLayout = true;
        Fertig = true;
    }
}
