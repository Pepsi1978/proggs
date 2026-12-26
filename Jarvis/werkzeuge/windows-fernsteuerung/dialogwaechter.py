# Jarvis-Dialogwächter (Windows, Power-PC und HP-Laptop): Gegenstück zu werkzeuge/mac-fernsteuerung/dialogwaechter.swift.
# Erkennt Fenster und Dialoge, die auf Franks Bestätigung warten, und meldet den vollständigen Stand an den Jarvis-Relay
# (POST /pc/dialoge, Zugang aus ~/SK/Jarvis/relay.properties). Bestätigt nie etwas, klickt nichts, liest keine Feldinhalte,
# öffnet keinen Port; gehört nicht zum Fernwartungszugang (fernsteuerung.py bleibt unberührt).
#
# Läuft in der angemeldeten Benutzersitzung, gestartet von starten.ps1 (Aufgabe „JarvisFernsteuerung“, jede Minute):
# eine Instanz je Sitzung (benannter Mutex), beendet sich bei neuer Fassung dieser Datei, die Aufgabe startet dann die neue.
#
# Erkennung alle 2 s, gemeldet erst nach VERWEIL_S ununterbrochener Sichtbarkeit:
#  - Standard-Dialoge (Fensterklasse #32770: MessageBox, auch die Ja/Nein-Fenster von update-launcher.ps1 und rebuild-overlay.ps1)
#    und modale Fenster (Besitzerfenster gesperrt, z. B. WPF-Dialoge der Update-Zentrale), ohne Sichern/Öffnen-Fenster;
#  - Benutzerkontensteuerung (consent.exe auf dem sicheren Desktop): nur direkt am Rechner bestätigbar, ohne Text;
#  - Windows-Anmeldedialog (CredentialUIBroker.exe): Kennwortabfrage, ohne Text.
# Gemeldet wird nur, was einen Programmierauftrag aufhält (Franks Vorgabe vom 26.12.2026: Die Ordner-Eigenschaften im Explorer lösten am
# Handy eine Rückfrage aus, weil nebenher ein Handy-Auftrag lief; der Relay prüft nur, OB einer läuft, nicht was zu ihm gehört):
#  - Herkunft: Das Programm wurde von einer Programmier-CLI gestartet (Prozesskette, HERKUNFT) oder ist ein Update-Skript („… aktualisieren“);
#    Benutzerkontensteuerung, Anmeldung und Windows Installer haben keine erkennbare Herkunft und zählen immer;
#  - es gibt etwas zu entscheiden: keine Eigenschaftenfenster (Registerkarten), nicht nur Abbrechen/Schließen;
#  - niemand sitzt am Rechner: seit RUHE_S keine Eingabe. Einmal gemeldet, bleibt ein Dialog gemeldet, bis er schließt.
# Text: Titel und höchstens 160 Zeichen Hinweis, nie bei Kennwortfeld oder vertraulich klingendem Inhalt.

import ctypes
import ctypes.wintypes as wt
import json
import os
import re
import socket
import sys
import time
import urllib.error
import urllib.request

ABSTAND_S = 2
HERKUNFT_S = 0.5  # Prozesse öfter ansehen als Fenster: Eine startende Shell lebt oft nur Bruchteile einer Sekunde
VERWEIL_S = 10  # Rückfragen, die sich selbst erledigen, stehen 4–8 s (gemessen am Mac, 09.12.2026)
RUHE_S = 60  # so lange ohne Maus und Tastatur, dann gilt der Rechner als unbesetzt
PULS_S = 30
KARENZ_DURCHGAENGE = 3  # so oft darf ein gemeldeter Dialog fehlen, bevor er als geschlossen gilt
HINWEIS_MAX = 160
DATEI = os.path.abspath(__file__)

user32 = ctypes.WinDLL("user32", use_last_error=True)
kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
dwmapi = ctypes.WinDLL("dwmapi")
ntdll = ctypes.WinDLL("ntdll")

LOG = os.path.join(os.environ.get("LOCALAPPDATA", os.path.expanduser("~")), "JarvisFernsteuerung", "dialogwaechter.log")


def log(s: str) -> None:
    """Eigenes Protokoll (pythonw hat keine Konsole), höchstens 1 MB, das vorige als .alt.log."""
    try:
        os.makedirs(os.path.dirname(LOG), exist_ok=True)
        if os.path.exists(LOG) and os.path.getsize(LOG) > 1024 * 1024:
            os.replace(LOG, LOG.replace(".log", ".alt.log"))
        with open(LOG, "a", encoding="utf-8") as f:
            f.write(time.strftime("[%d.%m. %H:%M:%S] ") + s + "\n")
    except Exception:
        pass


# Nur IPv4 (wie die Brücken): getaddrinfo liefert sonst zuerst IPv6, und die Verbindung hängt bis zum Zeitlimit.
_original = socket.getaddrinfo
socket.getaddrinfo = lambda host, port, family=0, *a, **k: _original(host, port, socket.AF_INET, *a, **k)
# Better: jarvis_netz.py from the bridge (race against block addresses of filtering resolvers, DNS-over-HTTPS as last resort).
try:
    sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "pc-bruecke"))
    import jarvis_netz
    jarvis_netz.einrichten()
except Exception:
    pass


def relay_zugang():
    pfad = os.path.join(os.path.expanduser("~"), "SK", "Jarvis", "relay.properties")
    werte = {}
    with open(pfad, encoding="utf-8") as f:
        for zeile in f:
            m = re.match(r"^\s*([^#=]+?)\s*=\s*(.*)$", zeile)
            if m:
                werte[m.group(1)] = m.group(2).strip()
    return werte["host"], werte["token"]


def tunnel_adresse() -> str:
    """Eigene Adresse im WireGuard-Tunnel (10.8.0.x): der Weg zum Server 10.8.0.1 führt über sie."""
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("10.8.0.1", 9))
        ip = s.getsockname()[0]
        s.close()
        return ip if ip.startswith("10.8.0.") else ""
    except OSError:
        return ""


# ---------------------------------------------------------------- Windows-Aufrufe

WNDENUMPROC = ctypes.WINFUNCTYPE(wt.BOOL, wt.HWND, wt.LPARAM)
user32.EnumWindows.argtypes = [WNDENUMPROC, wt.LPARAM]
user32.EnumChildWindows.argtypes = [wt.HWND, WNDENUMPROC, wt.LPARAM]
user32.GetWindowTextW.argtypes = [wt.HWND, wt.LPWSTR, ctypes.c_int]
user32.GetWindowTextLengthW.argtypes = [wt.HWND]
user32.GetClassNameW.argtypes = [wt.HWND, wt.LPWSTR, ctypes.c_int]
user32.IsWindowVisible.argtypes = [wt.HWND]
user32.IsWindowEnabled.argtypes = [wt.HWND]
user32.IsIconic.argtypes = [wt.HWND]
user32.GetWindow.argtypes = [wt.HWND, wt.UINT]
user32.GetWindow.restype = wt.HWND
user32.GetWindowRect.argtypes = [wt.HWND, ctypes.POINTER(wt.RECT)]
user32.GetWindowThreadProcessId.argtypes = [wt.HWND, ctypes.POINTER(wt.DWORD)]
user32.GetWindowLongW.argtypes = [wt.HWND, ctypes.c_int]
user32.GetWindowLongW.restype = ctypes.c_long
kernel32.OpenProcess.argtypes = [wt.DWORD, wt.BOOL, wt.DWORD]
kernel32.OpenProcess.restype = wt.HANDLE
kernel32.QueryFullProcessImageNameW.argtypes = [wt.HANDLE, wt.DWORD, wt.LPWSTR, ctypes.POINTER(wt.DWORD)]
kernel32.CloseHandle.argtypes = [wt.HANDLE]
kernel32.ReadProcessMemory.argtypes = [wt.HANDLE, ctypes.c_void_p, ctypes.c_void_p, ctypes.c_size_t, ctypes.POINTER(ctypes.c_size_t)]
ntdll.NtQueryInformationProcess.argtypes = [wt.HANDLE, ctypes.c_int, ctypes.c_void_p, wt.ULONG, ctypes.POINTER(wt.ULONG)]
kernel32.CreateMutexW.argtypes = [ctypes.c_void_p, wt.BOOL, wt.LPCWSTR]
kernel32.CreateMutexW.restype = wt.HANDLE
dwmapi.DwmGetWindowAttribute.argtypes = [wt.HWND, wt.DWORD, ctypes.c_void_p, wt.DWORD]

GW_OWNER = 4
GWL_STYLE = -16
ES_PASSWORD = 0x20
DWMWA_CLOAKED = 14
PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
PROCESS_VM_READ = 0x10
TH32CS_SNAPPROCESS = 0x2


class PROCESSENTRY32W(ctypes.Structure):
    _fields_ = [("dwSize", wt.DWORD), ("cntUsage", wt.DWORD), ("th32ProcessID", wt.DWORD), ("th32DefaultHeapID", ctypes.c_size_t),
                ("th32ModuleID", wt.DWORD), ("cntThreads", wt.DWORD), ("th32ParentProcessID", wt.DWORD), ("pcPriClassBase", ctypes.c_long),
                ("dwFlags", wt.DWORD), ("szExeFile", ctypes.c_wchar * 260)]


class LASTINPUTINFO(ctypes.Structure):
    _fields_ = [("cbSize", wt.UINT), ("dwTime", wt.DWORD)]


user32.GetLastInputInfo.argtypes = [ctypes.POINTER(LASTINPUTINFO)]
kernel32.GetTickCount.restype = wt.DWORD
kernel32.GetProcessTimes.argtypes = [wt.HANDLE] + [ctypes.POINTER(wt.FILETIME)] * 4
kernel32.CreateToolhelp32Snapshot.argtypes = [wt.DWORD, wt.DWORD]
kernel32.CreateToolhelp32Snapshot.restype = wt.HANDLE
kernel32.Process32FirstW.argtypes = [wt.HANDLE, ctypes.POINTER(PROCESSENTRY32W)]
kernel32.Process32NextW.argtypes = [wt.HANDLE, ctypes.POINTER(PROCESSENTRY32W)]


def ohne_eingabe_s() -> float:
    """Sekunden seit der letzten Eingabe an Maus oder Tastatur (auch über die Fernwartung: Dann sieht Frank den Dialog selbst)."""
    e = LASTINPUTINFO(ctypes.sizeof(LASTINPUTINFO), 0)
    if not user32.GetLastInputInfo(ctypes.byref(e)):
        return RUHE_S  # unbekannt: lieber melden
    return ((kernel32.GetTickCount() - e.dwTime) & 0xFFFFFFFF) / 1000


def prozesse() -> dict:
    """pid -> (Dateiname klein, Eltern-pid)."""
    namen = {}
    snap = kernel32.CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0)
    if not snap or snap == wt.HANDLE(-1).value:
        return namen
    try:
        e = PROCESSENTRY32W()
        e.dwSize = ctypes.sizeof(PROCESSENTRY32W)
        ok = kernel32.Process32FirstW(snap, ctypes.byref(e))
        while ok:
            namen[e.th32ProcessID] = (e.szExeFile.lower(), e.th32ParentProcessID)
            ok = kernel32.Process32NextW(snap, ctypes.byref(e))
    finally:
        kernel32.CloseHandle(snap)
    return namen


def text(hwnd) -> str:
    n = user32.GetWindowTextLengthW(hwnd)
    if n <= 0:
        return ""
    puffer = ctypes.create_unicode_buffer(min(n, 2000) + 1)
    user32.GetWindowTextW(hwnd, puffer, len(puffer))
    return puffer.value.strip()


def klasse(hwnd) -> str:
    puffer = ctypes.create_unicode_buffer(256)
    user32.GetClassNameW(hwnd, puffer, 256)
    return puffer.value


def verdeckt(hwnd) -> bool:
    wert = ctypes.c_int(0)
    dwmapi.DwmGetWindowAttribute(hwnd, DWMWA_CLOAKED, ctypes.byref(wert), ctypes.sizeof(wert))
    return wert.value != 0


def programmpfad(pid: int) -> str:
    h = kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, False, pid)
    if not h:
        return ""
    try:
        puffer = ctypes.create_unicode_buffer(1024)
        groesse = wt.DWORD(1024)
        return puffer.value if kernel32.QueryFullProcessImageNameW(h, 0, puffer, ctypes.byref(groesse)) else ""
    finally:
        kernel32.CloseHandle(h)


def programm_von(hwnd) -> tuple:
    pid = wt.DWORD(0)
    user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
    return pid.value, os.path.splitext(os.path.basename(programmpfad(pid.value)))[0]


def startzeit(pid: int) -> int:
    h = kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, False, pid)
    if not h:
        return 0
    try:
        beginn, *rest = (wt.FILETIME() for _ in range(4))
        if not kernel32.GetProcessTimes(h, ctypes.byref(beginn), *(ctypes.byref(r) for r in rest)):
            return 0
        return beginn.dwHighDateTime << 32 | beginn.dwLowDateTime
    finally:
        kernel32.CloseHandle(h)


class UNICODE_STRING(ctypes.Structure):
    _fields_ = [("Length", wt.USHORT), ("MaximumLength", wt.USHORT), ("Buffer", ctypes.c_void_p)]


def befehlszeile(pid: int) -> str:
    """Befehlszeile eines eigenen Prozesses (ProcessCommandLineInformation), "" wenn nicht lesbar."""
    h = kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, False, pid)
    if not h:
        return ""
    try:
        puffer = ctypes.create_string_buffer(65536 + ctypes.sizeof(UNICODE_STRING))
        if ntdll.NtQueryInformationProcess(h, 60, puffer, len(puffer), None) != 0:
            return ""
        u = UNICODE_STRING.from_buffer(puffer)
        return ctypes.wstring_at(u.Buffer, u.Length // 2) if u.Buffer else ""
    finally:
        kernel32.CloseHandle(h)


# Diese Namen vererbt eine Sitzung an alles, was sie startet: jeder Auftrag vom Handy (alle CLIs) und jede Sitzung von Claude Code.
KENNZEICHEN = ("JARVIS_AUFTRAG_ID=", "CLAUDECODE=")


def aus_sitzung(pid: int) -> bool:
    """Trägt die Umgebung des Prozesses ein Kennzeichen einer Sitzung? Für Programme, deren startende Shell sofort wieder endete: Die
    Prozesskette ist dann schon beim ersten Sehen zerrissen. Prüft nur die Namen, behält und protokolliert nichts."""
    h = kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION | PROCESS_VM_READ, False, pid)
    if not h:
        return False

    def lies(adresse: int, laenge: int) -> bytes:
        puffer = ctypes.create_string_buffer(laenge)
        if not kernel32.ReadProcessMemory(h, adresse, puffer, laenge, None):
            raise OSError("nicht lesbar")
        return puffer.raw

    try:
        basis = (ctypes.c_size_t * 6)()  # PROCESS_BASIC_INFORMATION, [1] = PEB
        if ntdll.NtQueryInformationProcess(h, 0, basis, ctypes.sizeof(basis), None) != 0:
            return False
        parameter = int.from_bytes(lies(basis[1] + 0x20, 8), "little")
        umgebung = int.from_bytes(lies(parameter + 0x80, 8), "little")
        groesse = min(int.from_bytes(lies(parameter + 0x3F0, 8), "little"), 262144)
        return any(z.startswith(KENNZEICHEN) for z in lies(umgebung, groesse).decode("utf-16-le", "ignore").split("\0"))
    except (OSError, ValueError, OverflowError):
        return False
    finally:
        kernel32.CloseHandle(h)


# Was eine dieser CLIs startet, gehört zu einem Programmierauftrag. Kimi läuft bei npm-Installation als node.exe (Befehlszeile).
# Franks Dauerprogramme zählen nie dazu, auch wenn eine Sitzung sie gestartet hat: Was er darin öffnet, öffnet er selbst (der
# Unreal-Editor bleibt für ihn offen und zeigt modale Fortschrittsfenster, die niemand bestätigen muss).
CLIS = {"claude.exe", "codex.exe", "opencode.exe", "kimi.exe", "agy.exe"}
EIGENSTAENDIG = {"explorer.exe", "openlauncher.exe", "windowsterminal.exe", "terminalvoiceoverlay.exe", "claudevoiceoverlay.exe",
                 "jarviswindows.exe", "jarvis.exe", "updatezentrale.exe", "chrome.exe", "msedge.exe", "unrealeditor.exe",
                 "prusa-slicer.exe", "blender.exe"}
HERKUNFT = {}  # pid -> (Dateiname, Eltern-pid, gehört zu einem Programmierauftrag, ist selbst eine Programmier-CLI)
GEMERKT = {}   # str(pid) -> Startzeit: Auftragsprogramme von vor dem Neustart des Wächters (STAND)
STAND = os.path.join(os.path.dirname(LOG), "dialogwaechter-stand.json")


def ist_cli(pid: int, name: str) -> bool:
    if name == "node.exe":
        return "kimi-code" in befehlszeile(pid).lower()
    # Claude Desktop und Codex Desktop (Store-Apps) heißen wie ihre CLI: Was Frank daraus öffnet, ist kein Auftrag.
    return name in CLIS and "\\windowsapps\\" not in programmpfad(pid).lower()


def herkunft_nachfuehren(laufend: dict) -> None:
    """Jeden Prozess einmal beim ersten Sehen einordnen und das behalten: Die startende Shell ist oft schon fort, wenn der Dialog aufgeht."""
    global HERKUNFT
    if not laufend:
        raise OSError("kein Prozess-Schnappschuss")  # der bisherige Stand gilt weiter
    neu = {}

    def einordnen(pid: int) -> tuple:
        if pid in neu:
            return neu[pid]
        name, eltern = laufend[pid]
        alt = HERKUNFT.get(pid)
        if alt and alt[:2] == (name, eltern):
            neu[pid] = alt
            return alt
        cli = ist_cli(pid, name)
        neu[pid] = (name, eltern, False, cli)  # auch Schutz vor Ringen in der Kette
        ja = False
        if name not in EIGENSTAENDIG:
            if str(pid) in GEMERKT:
                ja = GEMERKT[str(pid)] == startzeit(pid)
            # Windows vergibt Nummern neu: Eltern nur, wenn sie früher gestartet sind als das Kind.
            if not ja and eltern in laufend and 0 < startzeit(eltern) <= startzeit(pid):
                ja = any(einordnen(eltern)[2:])
            elif not ja:
                ja = aus_sitzung(pid)
        neu[pid] = (name, eltern, ja, cli)
        return neu[pid]

    for pid in laufend:
        einordnen(pid)
    HERKUNFT = neu


def stand_lesen() -> set:
    """Übersteht einen Neustart (neue Fassung): Sonst ginge ein leerer Stand hinaus, und Franks Antwort fiele weg."""
    try:
        with open(STAND, encoding="utf-8") as f:
            d = json.load(f)
        GEMERKT.update(d["auftrag"])
        return set(d["freigegeben"])
    except Exception:
        return set()


def stand_schreiben(freigegeben: set) -> None:
    try:
        with open(STAND + ".neu", "w", encoding="utf-8") as f:
            json.dump({"freigegeben": sorted(freigegeben), "auftrag": {str(p): startzeit(p) for p, h in HERKUNFT.items() if h[2]}}, f)
        os.replace(STAND + ".neu", STAND)
    except Exception as fehler:
        log(f"Stand nicht gesichert: {fehler}")


# ---------------------------------------------------------------- Erkennung

SKRIPTE = {"powershell", "pwsh", "wscript", "cscript", "cmd", "conhost", "mshta", "python", "pythonw"}
PROGRAMMNAMEN = {"msiexec": "Windows Installer", "explorer": "Explorer", "UpdateZentrale": "Update-Zentrale", "OpenLauncher": "OpenLauncher"}
UEBERGEHEN = {"ShellExperienceHost", "StartMenuExperienceHost", "SearchHost", "TextInputHost", "LockApp"}
OHNE_HERKUNFT = {"msiexec"}  # der Installationsdienst startet das Fenster, nicht der Auftrag
# Schaltflächen, die nichts entscheiden: Ein Fenster, das nur solche hat (Fortschritt, Auskunft), wartet auf niemanden.
KEINE_WAHL = re.compile(r"(?i)^(abbrechen|cancel|schließen|close|hilfe|help|übernehmen|apply|details?.*|(mehr|weitere) (details|informationen).*)$")
DATEIDIALOG = {"DirectUIHWND", "SHELLDLL_DefView", "ComboBoxEx32", "SysTreeView32", "ToolbarWindow32"}
VERTRAULICH = re.compile(r"(?i)passw|kennwort|\bpin\b|token|geheim|secret|api[- ]?key|zugangsdaten|anmeldedaten|code\s*:|\btan\b|iban")


def fnv(s: str) -> str:
    h = 0xcbf29ce484222325
    for b in s.encode("utf-8"):
        h = ((h ^ b) * 0x100000001b3) & 0xFFFFFFFFFFFFFFFF
    return format(h, "x")


def beschreibung(programm: str, skript: bool, titel: str, hinweis: str) -> tuple:
    if skript:
        for endung, art in ((" aktualisieren", "die Aktualisierung"), (" installieren", "die Installation")):
            if titel.endswith(endung) and titel[: -len(endung)].strip():
                name = titel[: -len(endung)].strip()
                return name, f"{art} von {name}"
        return "ein Skript", f"ein Skript-Dialog „{titel}“" if titel else "ein Skript-Dialog"
    alles = f"{titel} {hinweis}".lower()
    if "install" in alles:
        return programm, f"eine Installation in {programm}"
    if "aktualisier" in alles or "update" in alles:
        return programm, f"eine Aktualisierung in {programm}"
    return programm, f"ein Dialog von {programm}"


def inhalt(hwnd) -> dict:
    """Schaltflächen, Texte, Kennwortfeld und Dateiansicht eines klassischen Dialogs (#32770)."""
    werte = {"knoepfe": [], "texte": [], "geheim": False, "datei": False, "register": False}

    def kind(h, _):
        k = klasse(h)
        if not user32.IsWindowVisible(h):
            return True
        # Nur echte Schaltflächen: Kontrollkästchen, Optionsfelder und Gruppenrahmen sind auch „Button“.
        if k == "Button" and user32.GetWindowLongW(h, GWL_STYLE) & 0xF not in (2, 3, 4, 5, 6, 7, 9):
            t = text(h).replace("&", "")
            if t:
                werte["knoepfe"].append(t)
        elif k == "Static":
            t = text(h)
            if t:
                werte["texte"].append(t)
        elif k == "Edit" and user32.GetWindowLongW(h, GWL_STYLE) & ES_PASSWORD:
            werte["geheim"] = True
        elif k == "SysTabControl32":
            werte["register"] = True
        elif k in DATEIDIALOG:
            werte["datei"] = True
        return True

    user32.EnumChildWindows(hwnd, WNDENUMPROC(kind), 0)
    return werte


def erkennen() -> tuple:
    laufend = prozesse()
    herkunft_nachfuehren(laufend)
    namen = {name for name, _ in laufend.values()}
    ergebnis = []
    if "consent.exe" in namen:
        ergebnis.append({"id": "uac", "programm": "Windows", "titel": "", "hinweis": "", "schutz": "uac",
                         "beschreibung": "eine Sicherheitsabfrage der Benutzerkontensteuerung"})
    fenster = []

    def oben(h, _):
        fenster.append(h)
        return True

    user32.EnumWindows(WNDENUMPROC(oben), 0)
    for h in fenster:
        try:
            if not user32.IsWindowVisible(h) or user32.IsIconic(h) or verdeckt(h):
                continue
            r = wt.RECT()
            user32.GetWindowRect(h, ctypes.byref(r))
            if r.right - r.left < 120 or r.bottom - r.top < 60:
                continue
            pid, exe = programm_von(h)
            if pid == os.getpid() or exe in UEBERGEHEN:
                continue
            # Windows-Anmeldung (Fensterklasse „Credential Dialog Xaml Host“, meist ohne gesperrten Besitzer): vor dem Klassenfilter.
            if exe.lower() == "credentialuibroker":
                if not any(d["id"] == "anmeldung" for d in ergebnis):
                    ergebnis.append({"id": "anmeldung", "programm": "Windows", "titel": "", "hinweis": "", "schutz": "kennwort",
                                     "beschreibung": "eine Anmeldung oder Kennwortabfrage von Windows"})
                continue
            k = klasse(h)
            besitzer = user32.GetWindow(h, GW_OWNER)
            modal = bool(besitzer) and not user32.IsWindowEnabled(besitzer)
            if k != "#32770" and not modal:
                continue
            titel = text(h)
            skript = exe.lower() in SKRIPTE
            # Nur was zu einem Programmierauftrag gehört (siehe Kopf); was Frank selbst öffnet, geht das Handy nichts an.
            if not (HERKUNFT.get(pid, ("", 0, False, False))[2] or exe.lower() in OHNE_HERKUNFT
                    or (skript and titel.endswith((" aktualisieren", " installieren")))):
                continue
            w = inhalt(h) if k == "#32770" else {"knoepfe": [], "texte": [], "geheim": False, "datei": False, "register": False}
            # Sichern/Öffnen-Fenster, Eigenschaftenfenster und klassische Dialoge ohne etwas zu entscheiden zählen nicht.
            if w["datei"] or w["register"] or (k == "#32770" and all(KEINE_WAHL.match(t) for t in w["knoepfe"])):
                continue
            ueberschrift = titel or (w["texte"][0] if w["texte"] else "")
            if not ueberschrift and not modal:
                continue
            rest = " ".join(t for t in w["texte"] if t != ueberschrift).replace("\n", " ").replace("\r", " ")
            vertraulich = w["geheim"] or bool(VERTRAULICH.search(f"{ueberschrift} {rest}"))
            hinweis = "" if vertraulich else (rest if len(rest) <= HINWEIS_MAX else rest[: HINWEIS_MAX - 1] + "…")
            zeig_titel = "" if (w["geheim"] or VERTRAULICH.search(ueberschrift)) else ueberschrift[:120]
            programm = PROGRAMMNAMEN.get(exe, exe or "ein Programm")
            programm, satz = beschreibung(programm, skript, zeig_titel, hinweis)
            ergebnis.append({"id": f"w{h:x}-" + fnv(f"{pid}|{ueberschrift}"), "programm": programm, "titel": zeig_titel, "hinweis": hinweis,
                             "beschreibung": satz, "schutz": "kennwort_app" if w["geheim"] else ""})
        except Exception as fehler:
            log(f"Fenster übersprungen: {type(fehler).__name__}: {fehler}")
    return ergebnis, "logonui.exe" in namen


# ---------------------------------------------------------------- Senden und Schleife

def senden(host: str, token: str, rumpf: dict, still: bool = False) -> bool:
    anfrage = urllib.request.Request(f"https://{host}/pc/dialoge", method="POST", data=json.dumps(rumpf, ensure_ascii=False).encode("utf-8"),
                                     headers={"X-Jarvis-Token": token, "Content-Type": "application/json; charset=utf-8"})
    try:
        with urllib.request.urlopen(anfrage, timeout=10) as antwort:
            return antwort.status == 200
    except (urllib.error.URLError, OSError) as fehler:
        if not still:
            log(f"Senden gescheitert: {fehler}")
        return False


def main() -> None:
    if "--einmal" in sys.argv:
        dialoge, gesperrt = erkennen()
        print(f"gesperrt: {gesperrt}, Tunnel: {tunnel_adresse()}, ohne Eingabe seit {ohne_eingabe_s():.0f} s")
        print("aus Programmieraufträgen: " + ", ".join(sorted({n for n, _, ja, _ in HERKUNFT.values() if ja})))
        for d in dialoge:
            print(json.dumps(d, ensure_ascii=False))
        return
    kernel32.CreateMutexW(None, False, "Local\\JarvisDialogwaechter")
    if ctypes.get_last_error() == 183:  # ERROR_ALREADY_EXISTS
        return
    host, token = relay_zugang()
    stand_datei = os.path.getmtime(DATEI)
    name = socket.gethostname()
    log(f"Gestartet, Tunnel: {tunnel_adresse()}")
    erste_sicht, zuletzt_stand, zuletzt_zeit = {}, None, 0.0
    bekannt = {}  # id -> [Dialog, Durchgänge ohne Sicht] (Karenz gegen kurze Lücken)
    freigegeben = stand_lesen()  # ids, die gemeldet werden: lange genug offen, während niemand am Rechner saß
    gesichert = None
    gesperrt = False
    gestartet, naechster_versuch, pause, fehler_gemeldet = time.time(), 0.0, 5, False
    while True:
        jetzt = time.time()
        try:
            gefunden, gesperrt = erkennen()
            ids = {d["id"] for d in gefunden}
            for d in gefunden:
                bekannt[d["id"]] = [d, 0]
            for i in list(bekannt):
                if i not in ids:
                    bekannt[i][1] += 1
                    if bekannt[i][1] > KARENZ_DURCHGAENGE:
                        del bekannt[i]
        except Exception as fehler:
            # Ein gescheiterter Durchgang ist kein leerer Stand: Der bisherige gilt weiter.
            log(f"Erkennung gescheitert: {type(fehler).__name__}: {fehler}")
        erste_sicht = {i: t for i, t in erste_sicht.items() if i in bekannt}
        for i in bekannt:
            erste_sicht.setdefault(i, jetzt)
        freigegeben &= set(bekannt)
        if ohne_eingabe_s() >= RUHE_S:
            freigegeben |= {i for i in bekannt if jetzt - erste_sicht[i] >= VERWEIL_S}
        # Alter außerhalb von „stand“ (sonst wäre jeder Durchgang eine Änderung): Der Relay prüft, ob der Auftrag da schon lief.
        gemeldet = sorted((bekannt[i][0] for i in freigegeben), key=lambda d: d["id"])
        sichern = (frozenset(freigegeben), frozenset(p for p, h in HERKUNFT.items() if h[2]))
        if sichern != gesichert:
            gesichert = sichern
            stand_schreiben(freigegeben)
        stand = json.dumps([gemeldet, gesperrt], sort_keys=True, ensure_ascii=False)
        adresse = tunnel_adresse()
        # Nach dem Start erst senden, wenn offene Dialoge ihre Verweildauer erreicht haben (kein leerer Erststand).
        eingeschwungen = jetzt - gestartet >= VERWEIL_S + ABSTAND_S * KARENZ_DURCHGAENGE
        if eingeschwungen and adresse and jetzt >= naechster_versuch and (stand != zuletzt_stand or jetzt - zuletzt_zeit >= PULS_S):
            rumpf = {"adresse": adresse, "name": name, "system": "windows", "gesperrt": gesperrt, "ax": True, "puls_s": PULS_S,
                     "dialoge": [{**d, "alter_s": int(jetzt - erste_sicht[d["id"]])} for d in gemeldet]}
            if senden(host, token, rumpf, still=fehler_gemeldet):
                if stand != zuletzt_stand:
                    log(f"Stand: {len(gemeldet)} Dialog(e) " + ", ".join(f"{d['programm']} [{d['schutz']}]" for d in gemeldet))
                zuletzt_stand, zuletzt_zeit, pause, fehler_gemeldet = stand, jetzt, 5, False
            else:
                naechster_versuch, pause, fehler_gemeldet = jetzt + pause, min(PULS_S, pause * 2), True
        try:
            if os.path.getmtime(DATEI) != stand_datei:
                log("Neue Fassung, Neustart")
                return
        except OSError:
            pass
        for _ in range(int(ABSTAND_S / HERKUNFT_S)):
            time.sleep(HERKUNFT_S)
            try:
                herkunft_nachfuehren(prozesse())
            except Exception:
                pass  # meldet der nächste Durchgang


if __name__ == "__main__":
    main()
