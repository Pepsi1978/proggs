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
VERWEIL_S = 10  # Rückfragen, die sich selbst erledigen, stehen 4–8 s (gemessen am Mac, 09.12.2026)
PULS_S = 30
KARENZ_DURCHGAENGE = 3  # so oft darf ein gemeldeter Dialog fehlen, bevor er als geschlossen gilt
HINWEIS_MAX = 160
DATEI = os.path.abspath(__file__)

user32 = ctypes.WinDLL("user32", use_last_error=True)
kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
dwmapi = ctypes.WinDLL("dwmapi")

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
kernel32.CreateMutexW.argtypes = [ctypes.c_void_p, wt.BOOL, wt.LPCWSTR]
kernel32.CreateMutexW.restype = wt.HANDLE
dwmapi.DwmGetWindowAttribute.argtypes = [wt.HWND, wt.DWORD, ctypes.c_void_p, wt.DWORD]

GW_OWNER = 4
GWL_STYLE = -16
ES_PASSWORD = 0x20
DWMWA_CLOAKED = 14
PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
TH32CS_SNAPPROCESS = 0x2


class PROCESSENTRY32W(ctypes.Structure):
    _fields_ = [("dwSize", wt.DWORD), ("cntUsage", wt.DWORD), ("th32ProcessID", wt.DWORD), ("th32DefaultHeapID", ctypes.c_size_t),
                ("th32ModuleID", wt.DWORD), ("cntThreads", wt.DWORD), ("th32ParentProcessID", wt.DWORD), ("pcPriClassBase", ctypes.c_long),
                ("dwFlags", wt.DWORD), ("szExeFile", ctypes.c_wchar * 260)]


kernel32.CreateToolhelp32Snapshot.argtypes = [wt.DWORD, wt.DWORD]
kernel32.CreateToolhelp32Snapshot.restype = wt.HANDLE
kernel32.Process32FirstW.argtypes = [wt.HANDLE, ctypes.POINTER(PROCESSENTRY32W)]
kernel32.Process32NextW.argtypes = [wt.HANDLE, ctypes.POINTER(PROCESSENTRY32W)]


def prozesse() -> set:
    namen = set()
    snap = kernel32.CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0)
    if not snap or snap == wt.HANDLE(-1).value:
        return namen
    try:
        e = PROCESSENTRY32W()
        e.dwSize = ctypes.sizeof(PROCESSENTRY32W)
        ok = kernel32.Process32FirstW(snap, ctypes.byref(e))
        while ok:
            namen.add(e.szExeFile.lower())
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


def programm_von(hwnd) -> tuple:
    pid = wt.DWORD(0)
    user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
    name = ""
    h = kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, False, pid.value)
    if h:
        try:
            puffer = ctypes.create_unicode_buffer(1024)
            groesse = wt.DWORD(1024)
            if kernel32.QueryFullProcessImageNameW(h, 0, puffer, ctypes.byref(groesse)):
                name = os.path.splitext(os.path.basename(puffer.value))[0]
        finally:
            kernel32.CloseHandle(h)
    return pid.value, name


# ---------------------------------------------------------------- Erkennung

SKRIPTE = {"powershell", "pwsh", "wscript", "cscript", "cmd", "conhost", "mshta", "python", "pythonw"}
PROGRAMMNAMEN = {"msiexec": "Windows Installer", "explorer": "Explorer", "UpdaterZentrale": "Update-Zentrale", "OpenLauncher": "OpenLauncher"}
UEBERGEHEN = {"ShellExperienceHost", "StartMenuExperienceHost", "SearchHost", "TextInputHost", "LockApp"}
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
    werte = {"knoepfe": [], "texte": [], "geheim": False, "datei": False}

    def kind(h, _):
        k = klasse(h)
        if not user32.IsWindowVisible(h):
            return True
        if k == "Button":
            t = text(h).replace("&", "")
            if t:
                werte["knoepfe"].append(t)
        elif k == "Static":
            t = text(h)
            if t:
                werte["texte"].append(t)
        elif k == "Edit" and user32.GetWindowLongW(h, GWL_STYLE) & ES_PASSWORD:
            werte["geheim"] = True
        elif k in DATEIDIALOG:
            werte["datei"] = True
        return True

    user32.EnumChildWindows(hwnd, WNDENUMPROC(kind), 0)
    return werte


def erkennen() -> tuple:
    laufend = prozesse()
    ergebnis = []
    if "consent.exe" in laufend:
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
            w = inhalt(h) if k == "#32770" else {"knoepfe": [], "texte": [], "geheim": False, "datei": False}
            # Sichern/Öffnen-Fenster und klassische Dialoge ohne Schaltfläche zählen nicht.
            if w["datei"] or (k == "#32770" and not w["knoepfe"]):
                continue
            ueberschrift = titel or (w["texte"][0] if w["texte"] else "")
            if not ueberschrift and not modal:
                continue
            rest = " ".join(t for t in w["texte"] if t != ueberschrift).replace("\n", " ").replace("\r", " ")
            vertraulich = w["geheim"] or bool(VERTRAULICH.search(f"{ueberschrift} {rest}"))
            hinweis = "" if vertraulich else (rest if len(rest) <= HINWEIS_MAX else rest[: HINWEIS_MAX - 1] + "…")
            zeig_titel = "" if (w["geheim"] or VERTRAULICH.search(ueberschrift)) else ueberschrift[:120]
            skript = exe.lower() in SKRIPTE
            programm = PROGRAMMNAMEN.get(exe, exe or "ein Programm")
            programm, satz = beschreibung(programm, skript, zeig_titel, hinweis)
            ergebnis.append({"id": f"w{h:x}-" + fnv(f"{pid}|{ueberschrift}"), "programm": programm, "titel": zeig_titel, "hinweis": hinweis,
                             "beschreibung": satz, "schutz": "kennwort_app" if w["geheim"] else ""})
        except Exception as fehler:
            log(f"Fenster übersprungen: {type(fehler).__name__}: {fehler}")
    return ergebnis, "logonui.exe" in laufend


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
        print(f"gesperrt: {gesperrt}, Tunnel: {tunnel_adresse()}")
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
        gemeldet = sorted((e[0] for e in bekannt.values() if jetzt - erste_sicht[e[0]["id"]] >= VERWEIL_S), key=lambda d: d["id"])
        stand = json.dumps([gemeldet, gesperrt], sort_keys=True, ensure_ascii=False)
        adresse = tunnel_adresse()
        # Nach dem Start erst senden, wenn offene Dialoge ihre Verweildauer erreicht haben (kein leerer Erststand).
        eingeschwungen = jetzt - gestartet >= VERWEIL_S + ABSTAND_S * KARENZ_DURCHGAENGE
        if eingeschwungen and adresse and jetzt >= naechster_versuch and (stand != zuletzt_stand or jetzt - zuletzt_zeit >= PULS_S):
            rumpf = {"adresse": adresse, "name": name, "system": "windows", "gesperrt": gesperrt, "ax": True, "puls_s": PULS_S, "dialoge": gemeldet}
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
        time.sleep(ABSTAND_S)


if __name__ == "__main__":
    main()
