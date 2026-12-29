# Jarvis-Fernsteuerung (Windows-Seite): zeigt den Windows-Bildschirm live in Jarvis auf dem Handy und nimmt Tippen,
# Wischen und Tastatur von dort entgegen. Gegenstück zur Mac-Seite (werkzeuge/mac-fernsteuerung), gleiches Protokoll.
#
# Bild: ffmpeg ddagrab (Desktop Duplication) -> H.264 über Intel Quick Sync (Hardware, Echtzeit) -> TCP.
# Eingaben: SendInput. Muss in der angemeldeten Benutzersitzung laufen (Aufgabe bei Anmeldung, siehe einrichten.ps1),
# aus Sitzung 0 gäbe es weder Bild noch Eingaben.
#
# Protokoll, beide Richtungen: [1 Byte Typ][4 Byte Länge, Big Endian][Nutzlast]
#   PC -> Handy: 0x01 Info-JSON {w,h,ok}, 0x02 H.264-Bild (Annex B), 0x03 Zustand-JSON {tastatur,geheim,gesperrt},
#                0x04 Meldung-JSON {meldung}, 0x07 Zeiger-JSON {zeiger, gefangen} (nur bei Anmeldung mit maus=2)
#   Handy -> PC: 0x10 Anmeldung-JSON {token, art?, maus?}, 0x11 Eingabe-JSON {t:…}
#   Mikrofon der Gegenseite (Info mikro=1, Anmeldung mikro=1): 0x08 {mikro: an/aus} -> 0x13 Ton (PCM 16 Bit, 16 kHz, mono);
#                ein Programm hier holt ihn sich über 127.0.0.1:47802 (Klasse Fernmikro).
#   „tastung“ {vk, an, lage?}: Taste wirklich halten (Info tasten=1), etwa W beim Fliegen in Unreal.
#   Echte Maus (Info meldet maus=2): „knopf“ {b, an, x, y, m} für jede Taste, „relativ“ {dx, dy} bei gefangenem Zeiger.
#   Computer Use (art=werkzeug, eigene Verbindung neben der Live-Sitzung): siehe befehle.py
# Nur lokal; von außen (Tunnel, Port 47800) kommt man über weiterleitung.js (Firewall).

import ctypes
import ctypes.wintypes as wt
import json
import os
import queue
import socket
import struct
import subprocess
import sys
import threading
import time

from virtueller_bildschirm import VirtuellerBildschirm

# Computer Use ist eine Zugabe: Ein Fehler in befehle.py darf die Live-Fernwartung nicht mitreißen.
BEFEHLE_FEHLER = ""
try:
    from befehle import Befehle
except Exception as _fehler:
    Befehle = None
    BEFEHLE_FEHLER = f"{type(_fehler).__name__}: {_fehler}"

PORT = int(os.environ.get("FERNSTEUERUNG_PORT", "47801"))
MIKRO_PORT = 47802
STREAM_BREITE_MAX = 1600
BITRATE = "4M"
BILDER_PRO_SEKUNDE = 30
# Schlüsselbild alle 2 s: ein laufender ffmpeg lässt sich keins auf Zuruf entlocken; so hat ein neuer Dekoder
# (Verbinden, Drehen, Rückstau) spätestens nach 2 s wieder Bild.
SCHLUESSEL_ABSTAND = 60
# Ohne Anzeige (zugeklappt) hängt ddagrab still, ohne Fehler und ohne Ende (28.10.2026). Kommt bis dahin kein Bild,
# gilt der Start als gescheitert: ffmpeg beenden, damit Wecken und virtueller Bildschirm greifen.
ERSTES_BILD_FRIST = 5

TOKEN_PFAD = os.path.join(os.path.expanduser("~"), "SK", "Jarvis", "fernsteuerung-token.txt")
FFMPEG = os.environ.get("FERNSTEUERUNG_FFMPEG", "ffmpeg")


try:
    sys.stderr.reconfigure(encoding="utf-8")
except Exception:
    pass


def log(s: str) -> None:
    sys.stderr.write(time.strftime("[%d.%m. %H:%M:%S] ") + s + "\n")
    sys.stderr.flush()


def token() -> str:
    try:
        with open(TOKEN_PFAD, encoding="utf-8") as f:
            return f.read().strip()
    except OSError:
        return ""


# --- Windows-Schnittstellen ---

user32 = ctypes.WinDLL("user32", use_last_error=True)
kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
# Physische Pixel wie die Aufnahme, sonst landen Klicks bei 150 % Skalierung daneben.
try:
    user32.SetProcessDpiAwarenessContext(ctypes.c_void_p(-4))
except Exception:
    pass

ULONG_PTR = ctypes.c_size_t


class MOUSEINPUT(ctypes.Structure):
    _fields_ = [("dx", wt.LONG), ("dy", wt.LONG), ("mouseData", wt.DWORD), ("dwFlags", wt.DWORD),
                ("time", wt.DWORD), ("dwExtraInfo", ULONG_PTR)]


class KEYBDINPUT(ctypes.Structure):
    _fields_ = [("wVk", wt.WORD), ("wScan", wt.WORD), ("dwFlags", wt.DWORD), ("time", wt.DWORD),
                ("dwExtraInfo", ULONG_PTR)]


class HARDWAREINPUT(ctypes.Structure):
    _fields_ = [("uMsg", wt.DWORD), ("wParamL", wt.WORD), ("wParamH", wt.WORD)]


class _EINGABE(ctypes.Union):
    _fields_ = [("mi", MOUSEINPUT), ("ki", KEYBDINPUT), ("hi", HARDWAREINPUT)]


class INPUT(ctypes.Structure):
    _fields_ = [("type", wt.DWORD), ("u", _EINGABE)]


class GUITHREADINFO(ctypes.Structure):
    _fields_ = [("cbSize", wt.DWORD), ("flags", wt.DWORD), ("hwndActive", wt.HWND), ("hwndFocus", wt.HWND),
                ("hwndCapture", wt.HWND), ("hwndMenuOwner", wt.HWND), ("hwndMoveSize", wt.HWND),
                ("hwndCaret", wt.HWND), ("rcCaret", wt.RECT)]


user32.SendInput.argtypes = [wt.UINT, ctypes.POINTER(INPUT), ctypes.c_int]
user32.OpenInputDesktop.restype = wt.HANDLE
user32.GetUserObjectInformationW.argtypes = [wt.HANDLE, ctypes.c_int, ctypes.c_void_p, wt.DWORD, ctypes.POINTER(wt.DWORD)]
user32.CloseDesktop.argtypes = [wt.HANDLE]
user32.GetGUIThreadInfo.argtypes = [wt.DWORD, ctypes.POINTER(GUITHREADINFO)]
user32.GetWindowThreadProcessId.argtypes = [wt.HWND, ctypes.POINTER(wt.DWORD)]
user32.GetForegroundWindow.restype = wt.HWND
user32.GetWindowLongW.argtypes = [wt.HWND, ctypes.c_int]
user32.GetClassNameW.argtypes = [wt.HWND, wt.LPWSTR, ctypes.c_int]

MOUSE, TASTATUR = 0, 1
M_BEWEGEN, M_LINKS_RUNTER, M_LINKS_HOCH, M_RECHTS_RUNTER, M_RECHTS_HOCH = 0x0001, 0x0002, 0x0004, 0x0008, 0x0010
# Taste -> (Flag runter, Flag hoch, Zusatzwert); x1/x2 sind die Seitentasten (Zurück/Vor).
MAUSTASTEN = {"links": (0x0002, 0x0004, 0), "rechts": (0x0008, 0x0010, 0), "mitte": (0x0020, 0x0040, 0),
              "x1": (0x0080, 0x0100, 1), "x2": (0x0080, 0x0100, 2)}
M_RAD, M_RAD_QUER, M_VIRTUELL, M_ABSOLUT = 0x0800, 0x1000, 0x4000, 0x8000
T_ERWEITERT, T_HOCH, T_UNICODE = 0x0001, 0x0002, 0x0004


_abgelehnt_gemeldet = 0.0


def senden_eingaben(liste) -> bool:
    """False, wenn Windows nicht alles annahm (Sperrbildschirm, sichere UAC-Abfrage)."""
    global _abgelehnt_gemeldet
    if not liste:
        return True
    feld = (INPUT * len(liste))(*liste)
    n = user32.SendInput(len(liste), feld, ctypes.sizeof(INPUT))
    if n == len(liste):
        return True
    fehler = ctypes.get_last_error()
    # Mausbewegungen kommen bis zu 100-mal je Sekunde: höchstens alle 10 s eine Zeile.
    if time.monotonic() - _abgelehnt_gemeldet > 10:
        _abgelehnt_gemeldet = time.monotonic()
        log(f"Windows nahm nur {n} von {len(liste)} Eingaben an (Fehler {fehler})")
    return False


def maus_eingabe(flags, x=0, y=0, daten=0) -> INPUT:
    i = INPUT(type=MOUSE)
    i.u.mi = MOUSEINPUT(x, y, ctypes.c_ulong(daten & 0xFFFFFFFF).value, flags, 0, 0)
    return i


def taste_eingabe(vk=0, scan=0, flags=0) -> INPUT:
    # Immer mit Abtastcode: Unreal und viele Spiele unterscheiden etwa Umschalt links und rechts nur daran.
    if vk and not scan:
        scan = user32.MapVirtualKeyW(vk, 0)
    i = INPUT(type=TASTATUR)
    i.u.ki = KEYBDINPUT(vk, scan, flags, 0, 0)
    return i


user32.SendMessageTimeoutW.argtypes = [wt.HWND, wt.UINT, wt.WPARAM, wt.LPARAM, wt.UINT, wt.UINT, ctypes.c_void_p]


def wach_anfordern() -> None:
    # ES_SYSTEM_REQUIRED | ES_DISPLAY_REQUIRED setzt die Leerlaufzähler zurück (ohne ES_CONTINUOUS: nichts bleibt hängen).
    kernel32.SetThreadExecutionState(0x00000001 | 0x00000002)


def bildschirm_wecken() -> None:
    """Anzeige einschalten. Bei zugeklapptem Deckel (Deckelaktion „Nichts unternehmen“) schaltet Windows sie nach der
    Bildschirm-Zeitsperre ab; Desktop Duplication liefert dann „access denied“ oder gar kein Bild (28.10.2026). Der
    Wachhalter verhindert nur das Abschalten; SC_MONITORPOWER „an“ schaltet sie wieder ein (am 28.10.2026 bei
    zugeklapptem Deckel geprüft: danach wieder Bilder). Kann bei hängenden Fenstern dauern, daher nie unter einer Sperre."""
    senden_eingaben([maus_eingabe(M_BEWEGEN, 0, 0)])
    user32.SendMessageTimeoutW(0xFFFF, 0x0112, 0xF170, -1, 0x0002, 300, None)  # HWND_BROADCAST, WM_SYSCOMMAND, SC_MONITORPOWER an
    wach_anfordern()


def bildschirm_groesse():
    """Hauptbildschirm in physischen Pixeln (ddagrab output_idx=0)."""
    return user32.GetSystemMetrics(0), user32.GetSystemMetrics(1)


class DISPLAY_DEVICEW(ctypes.Structure):
    _fields_ = [("cb", wt.DWORD), ("DeviceName", wt.WCHAR * 32), ("DeviceString", wt.WCHAR * 128),
                ("StateFlags", wt.DWORD), ("DeviceID", wt.WCHAR * 128), ("DeviceKey", wt.WCHAR * 128)]


def ohne_bildschirm() -> bool:
    """Kein angeschlossener Bildschirm im Windows-Bild (Deckel zu, Anzeige „Nichts unternehmen“): Der Desktop hängt
    dann an einer Ausgabe ohne aktiven Monitor, ddagrab wartet ewig (28.10.2026). Dann gleich den virtuellen nehmen."""
    i = 0
    while True:
        a = DISPLAY_DEVICEW(cb=ctypes.sizeof(DISPLAY_DEVICEW))
        if not user32.EnumDisplayDevicesW(None, i, ctypes.byref(a), 0):
            return True
        i += 1
        if not a.StateFlags & 0x1:  # DISPLAY_DEVICE_ATTACHED_TO_DESKTOP
            continue
        j = 0
        while True:
            m = DISPLAY_DEVICEW(cb=ctypes.sizeof(DISPLAY_DEVICEW))
            if not user32.EnumDisplayDevicesW(a.DeviceName, j, ctypes.byref(m), 0):
                break
            j += 1
            if m.StateFlags & 0x1:  # DISPLAY_DEVICE_ACTIVE
                return False


def gesperrt() -> bool:
    """Sperrbildschirm oder UAC-Abfrage: der Eingabe-Desktop heißt dann nicht „Default“ oder ist nicht zugänglich."""
    h = user32.OpenInputDesktop(0, False, 0x0100)  # DESKTOP_READOBJECTS
    if not h:
        return True
    try:
        puffer = ctypes.create_unicode_buffer(64)
        n = wt.DWORD()
        if not user32.GetUserObjectInformationW(h, 2, puffer, ctypes.sizeof(puffer), ctypes.byref(n)):  # UOI_NAME
            return False
        return puffer.value.lower() != "default"
    finally:
        user32.CloseDesktop(h)


def fokus():
    """(Texteingabe aktiv, Passwortfeld): blinkender Textcursor im Vordergrundfenster; ES_PASSWORD bei klassischen Feldern."""
    fenster = user32.GetForegroundWindow()
    if not fenster:
        return False, False
    faden = user32.GetWindowThreadProcessId(fenster, None)
    info = GUITHREADINFO(cbSize=ctypes.sizeof(GUITHREADINFO))
    if not user32.GetGUIThreadInfo(faden, ctypes.byref(info)):
        return False, False
    text = bool(info.hwndCaret)
    geheim = False
    if text and info.hwndFocus:
        # ES_PASSWORD (0x20) gilt nur für Edit-Felder; bei anderen Klassen bedeutet das Bit etwas anderes.
        klasse = ctypes.create_unicode_buffer(32)
        user32.GetClassNameW(info.hwndFocus, klasse, 32)
        geheim = klasse.value.lower() == "edit" and bool(user32.GetWindowLongW(info.hwndFocus, -16) & 0x0020)
    return text, geheim


class CURSORINFO(ctypes.Structure):
    _fields_ = [("cbSize", wt.DWORD), ("flags", wt.DWORD), ("hCursor", ctypes.c_void_p), ("ptScreenPos", wt.POINT)]


user32.GetCursorInfo.argtypes = [ctypes.POINTER(CURSORINFO)]
user32.LoadCursorW.argtypes = [wt.HINSTANCE, ctypes.c_void_p]
user32.LoadCursorW.restype = ctypes.c_void_p
user32.GetWindowRect.argtypes = [wt.HWND, ctypes.POINTER(wt.RECT)]
user32.GetClipCursor.argtypes = [ctypes.POINTER(wt.RECT)]
ZEIGER = {user32.LoadCursorW(None, nr): name for nr, name in (
    (32512, "pfeil"), (32513, "text"), (32514, "warten"), (32515, "kreuz"), (32642, "nwse"), (32643, "nesw"),
    (32644, "we"), (32645, "ns"), (32646, "alle"), (32648, "nein"), (32649, "hand"), (32650, "start"))}


def _eingesperrt() -> bool:
    """Zeiger auf einen Teil des Bildschirms begrenzt, oder das vordere Fenster füllt den ganzen Hauptbildschirm (Vollbildspiel)."""
    r = wt.RECT()
    user32.GetClipCursor(ctypes.byref(r))
    if r.right - r.left < user32.GetSystemMetrics(78) or r.bottom - r.top < user32.GetSystemMetrics(79) - 100:
        return True
    vorne = user32.GetForegroundWindow()
    if not vorne or not user32.GetWindowRect(vorne, ctypes.byref(r)):
        return False
    klasse = ctypes.create_unicode_buffer(32)
    user32.GetClassNameW(vorne, klasse, 32)
    w, h = bildschirm_groesse()
    return klasse.value not in ("Progman", "WorkerW") and (r.left, r.top, r.right, r.bottom) == (0, 0, w, h)


def zeiger_stand(taste_gedrueckt: bool, vorher_sichtbar: bool = True):
    """(Zeigerform, gefangen). Gefangen: Das Programm hat den Zeiger versteckt und liest nur noch die Bewegung selbst (Unreal beim
    Ziehen in der Ansicht, Spiele mit Mausblick). Mit gedrückter Taste zählt das nur, wenn er vor dem Druck zu sehen war (sonst zeichnet das
    Programm ihn selbst), ohne Taste nur, wenn er eingesperrt ist; beim Tippen versteckt Windows ihn nämlich ebenfalls."""
    i = CURSORINFO(cbSize=ctypes.sizeof(CURSORINFO))
    if not user32.GetCursorInfo(ctypes.byref(i)):
        return "pfeil", False
    # 2 = von Windows nach Finger- oder Stiftbedienung ausgeblendet; ohne angeschlossene Maus zeigt Windows ebenfalls keinen.
    if i.flags & 2 or (not i.flags & 1 and not user32.GetSystemMetrics(19)):
        return "pfeil", False
    if i.flags & 1 and i.hCursor:
        return ZEIGER.get(i.hCursor, "pfeil"), False
    return "weg", (taste_gedrueckt and vorher_sichtbar) or _eingesperrt()


class Wachhalter:
    """Während einer Verbindung Rechner und Bildschirm wach halten; danach gelten wieder Windows' eigene Einstellungen."""

    def __init__(self):
        self.aktiv = False
        threading.Thread(target=self._schleife, daemon=True, name="wach").start()

    def _schleife(self):
        while True:
            if self.aktiv:
                wach_anfordern()
            time.sleep(20)


# --- Eingaben ---

VK = {
    "enter": 0x0D, "tab": 0x09, "leer": 0x20, "zurueck": 0x08, "esc": 0x1B, "entf": 0x2E,
    "links": 0x25, "hoch": 0x26, "rechts": 0x27, "runter": 0x28, "komma": 0xBC,
    "pos1": 0x24, "ende": 0x23, "bildhoch": 0x21, "bildrunter": 0x22, "win": 0x5B,
    **{c: ord(c.upper()) for c in "abcdefghijklmnopqrstuvwxyz0123456789"},
    **{f"f{i}": 0x6F + i for i in range(1, 13)},
}
ERWEITERT = {0x25, 0x26, 0x27, 0x28, 0x2E, 0x24, 0x23, 0x21, 0x22, 0x5B, 0x2D, 0x6F, 0x5C, 0x5D, 0xA3, 0xA5}
# „cmd“ vom Mac-Gegenstück entspricht unter Windows Strg (Kopieren, Einfügen, Rückgängig …).
MODS = [("cmd", 0x11), ("command", 0x11), ("ctrl", 0x11), ("control", 0x11), ("strg", 0x11), ("shift", 0x10), ("alt", 0x12), ("win", 0x5B), ("windows", 0x5B)]
MOD_NAMEN = {m for m, _ in MODS}
user32.MapVirtualKeyW.argtypes = [wt.UINT, wt.UINT]
user32.VkKeyScanW.argtypes = [wt.WCHAR]
user32.VkKeyScanW.restype = ctypes.c_short


def taste_finden(name: str):
    """(virtueller Tastencode, nötige Zusatztasten) oder None. Einzelne Zeichen wie „+“ oder „.“ über die aktuelle Tastaturbelegung."""
    n = name.strip().lower()
    if n in VK:
        # Wie jedes andere Zeichen: „A“ heißt großes A.
        return VK[n], [0x10] if len(name) == 1 and name.isupper() else []
    if len(name) == 1:
        wert = user32.VkKeyScanW(name)
        if wert != -1 and (wert & 0xFF) != 0xFF:
            stand = (wert >> 8) & 0xFF
            return wert & 0xFF, [c for bit, c in ((1, 0x10), (2, 0x11), (4, 0x12)) if stand & bit]
    return None


class Eingabe:
    def __init__(self):
        self.gedrueckt = False
        self.tasten = []  # gedrückte Maustasten der echten Maus („knopf“), in Reihenfolge
        self.gehalten = []  # dafür gehaltene Zusatztasten (Strg+Klick, Alt+Ziehen …)
        self.vk_unten = {}  # echt gehaltene Tasten („tastung“): Tastencode -> (Abtastcode, Erweitert-Flag)
        self.gefangen = False
        self.nachholen = False  # ein Loslassen wurde abgelehnt; nach dem Entsperren wiederholen
        self.meldung = lambda text: None

    def _punkt(self, j):
        w, h = bildschirm_groesse()
        x = min(max(float(j.get("x", 0.5)), 0.0), 0.9999) * w
        y = min(max(float(j.get("y", 0.5)), 0.0), 0.9999) * h
        vx, vy = user32.GetSystemMetrics(76), user32.GetSystemMetrics(77)
        vw, vh = max(user32.GetSystemMetrics(78), 2), max(user32.GetSystemMetrics(79), 2)
        return int((x - vx) * 65535 / (vw - 1)), int((y - vy) * 65535 / (vh - 1))

    def _bewegen(self, j):
        x, y = self._punkt(j)
        return maus_eingabe(M_BEWEGEN | M_ABSOLUT | M_VIRTUELL, x, y)

    @staticmethod
    def _mods(j):
        namen = [str(x).lower() for x in j.get("m", [])]
        return list(dict.fromkeys(c for m, c in MODS if m in namen))

    def _fest(self, j) -> bool:
        """Zeiger gefangen: feste Stellen der Live-Bedienung nicht anspringen. Computer Use (befehle.py) bewegt immer."""
        return self.gefangen and bool(j.get("live"))

    def _tastung(self, j):
        vk, an = int(j.get("vk", 0)), bool(j.get("an"))
        # 3 = Strg+Pause (Abbruch)
        if not (vk == 3 or 7 < vk < 255) or (not an and vk not in self.vk_unten):
            return
        # Mit Abtastcode: Spiele und Unreal lesen teils nur den. „lage“ nennt die Taste genau (Ziffernblock-Eingabe, Pfeile des Ziffernblocks).
        lage = int(j.get("lage", 0))
        if not an:
            scan, f = self.vk_unten[vk]
        elif 0 < lage < 512:
            scan, f = lage & 0xFF, T_ERWEITERT if lage & 0x100 else 0
        else:
            scan, f = user32.MapVirtualKeyW(vk, 0), T_ERWEITERT if vk in ERWEITERT else 0
        if not senden_eingaben([taste_eingabe(vk, scan, f | (0 if an else T_HOCH))]):
            self.nachholen = self.nachholen or not an
            return
        if not an:
            del self.vk_unten[vk]
        else:
            self.vk_unten[vk] = (scan, f)

    def _mods_angleichen(self, j):
        """Strg, Umschalt oder Alt beim Ziehen oder bei gefangenem Zeiger gedrückt oder losgelassen. Loslassen geht immer."""
        soll = self._mods(j)
        if not self.tasten and not self.gefangen:
            soll = [c for c in soll if c in self.gehalten]
        weg, neu = [c for c in self.gehalten if c not in soll], [c for c in soll if c not in self.gehalten]
        if senden_eingaben([taste_eingabe(c, 0, T_HOCH) for c in reversed(weg)] + [taste_eingabe(c) for c in neu]):
            self.gehalten = soll

    def _knopf(self, j):
        """Maustaste wirklich drücken oder loslassen, so lange wie am anderen Rechner. Zusatztasten bleiben bis zum Loslassen unten."""
        b = str(j.get("b", "links"))
        if b not in MAUSTASTEN:
            return
        runter, hoch, wert = MAUSTASTEN[b]
        # Gefangener Zeiger: Ein Sprung an eine feste Stelle würde die Ansicht verreißen.
        liste = [] if self._fest(j) else [self._bewegen(j)]
        if j.get("an"):
            for c in self._mods(j):
                if c not in self.gehalten:
                    self.gehalten.append(c)
                    liste.append(taste_eingabe(c))
            if b not in self.tasten:
                self.tasten.append(b)
            liste.append(maus_eingabe(runter, daten=wert))
            senden_eingaben(liste)
        elif b in self.tasten:
            liste.append(maus_eingabe(hoch, daten=wert))
            # Bei gefangenem Zeiger bleiben sie unten (Umschalt zum Rennen); die Gegenseite gleicht sie danach ab.
            letzte = self.tasten == [b] and not self.gefangen
            if letzte:
                liste += [taste_eingabe(c, 0, T_HOCH) for c in reversed(self.gehalten)]
            if not senden_eingaben(liste):
                self.nachholen = True
                return
            self.tasten.remove(b)
            if letzte:
                self.gehalten = []

    def ausfuehren(self, j):
        t = j.get("t")
        if t not in ("bewegen", "ziehen", "relativ", "mods", "tastung", "text", "entsperren", "scrollen"):
            log(f"Eingabe: {t} {j.get('k', '')}{j.get('b', '')}{'' if 'an' not in j else ' runter' if j['an'] else ' hoch'}")
        if t in ("bewegen", "ziehen"):
            if not self._fest(j):
                senden_eingaben([self._bewegen(j)])
        elif t == "relativ":
            senden_eingaben([maus_eingabe(M_BEWEGEN, int(j.get("dx", 0)), int(j.get("dy", 0)))])
        elif t == "knopf":
            self._knopf(j)
        elif t == "tastung":
            self._tastung(j)
        elif t == "mods":
            self._mods_angleichen(j)
        elif t == "klick":
            n = min(max(int(j.get("n", 1)), 1), 3)
            if j.get("doppel"):
                n = 1  # zweiter Klick eines Doppelklicks: der erste kam schon beim ersten Tippen
            mods = [c for c in self._mods(j) if c not in self.gehalten]
            liste = [self._bewegen(j)] + [taste_eingabe(c) for c in mods]
            for _ in range(n):
                liste += [maus_eingabe(M_LINKS_RUNTER), maus_eingabe(M_LINKS_HOCH)]
            senden_eingaben(liste + [taste_eingabe(c, 0, T_HOCH) for c in reversed(mods)])
        elif t == "rechtsklick":
            senden_eingaben([self._bewegen(j), maus_eingabe(M_RECHTS_RUNTER), maus_eingabe(M_RECHTS_HOCH)])
        elif t == "runter":
            senden_eingaben([self._bewegen(j), maus_eingabe(M_LINKS_RUNTER)])
            self.gedrueckt = True
        elif t == "hoch":
            senden_eingaben([self._bewegen(j), maus_eingabe(M_LINKS_HOCH)])
            self.gedrueckt = False
        elif t == "scrollen":
            # Finger nach unten schiebt den Inhalt nach unten (wie am Mac); 120 = eine Rastung, etwa 50 Pixel.
            dx, dy = float(j.get("dx", 0)), float(j.get("dy", 0))
            liste = [self._bewegen(j)] if "x" in j and not self._fest(j) else []
            mods = [c for c in self._mods(j) if c not in self.gehalten]  # Strg+Rad zoomt
            liste += [taste_eingabe(c) for c in mods]
            if dy:
                liste.append(maus_eingabe(M_RAD, daten=int(dy * 2.4)))
            if dx:
                liste.append(maus_eingabe(M_RAD_QUER, daten=int(-dx * 2.4)))
            liste += [taste_eingabe(c, 0, T_HOCH) for c in reversed(mods)]
            senden_eingaben(liste)
        elif t == "text":
            self.schreiben(str(j.get("s", "")))
        elif t == "taste":
            self.taste(str(j.get("k", "")), [str(m) for m in j.get("m", [])])
        elif t == "loslassen":
            # Verbindung mitten im Ziehen abgerissen: linke Taste nicht gedrückt hängen lassen.
            if self.gedrueckt:
                senden_eingaben([maus_eingabe(M_LINKS_HOCH)])
                self.gedrueckt = False
            self.gefangen = False
            self.nachholen = not senden_eingaben([maus_eingabe(MAUSTASTEN[b][1], daten=MAUSTASTEN[b][2]) for b in self.tasten]
                                                 + [taste_eingabe(c, 0, T_HOCH) for c in reversed(self.gehalten)]
                                                 + [taste_eingabe(v, scan, f | T_HOCH) for v, (scan, f) in self.vk_unten.items()])
            if not self.nachholen:
                self.tasten, self.gehalten, self.vk_unten = [], [], {}
        elif t == "entsperren":
            self.meldung("Den Windows-Sperrbildschirm lässt Windows aus der Ferne nicht bedienen. Bitte den PC einmal am Gerät entsperren.")

    def schreiben(self, text: str):
        for z in text:
            if z == "\n":
                self.taste("enter", [])
                continue
            if z == "\t":
                self.taste("tab", [])
                continue
            # UTF-16, damit auch Zeichen außerhalb der Grundebene (Emoji) als Ersatzpaar ankommen.
            einheiten = struct.unpack("<%dH" % (len(z.encode("utf-16-le")) // 2), z.encode("utf-16-le"))
            liste = []
            for e in einheiten:
                liste += [taste_eingabe(0, e, T_UNICODE), taste_eingabe(0, e, T_UNICODE | T_HOCH)]
            senden_eingaben(liste)
            time.sleep(0.004)

    def kennt(self, name: str) -> bool:
        return taste_finden(name) is not None

    def unbekannte_mods(self, mods) -> list:
        return [str(m) for m in mods if str(m).lower() not in MOD_NAMEN]

    def taste(self, name: str, mods):
        gefunden = taste_finden(name)
        if gefunden is None:
            return
        vk, noetig = gefunden
        mods = [str(m).lower() for m in mods]
        gewaehlt = []
        for m, code in MODS:
            if m in mods and code not in gewaehlt:
                gewaehlt.append(code)
        # Mit Zusatztaste zählt die Taste, nicht das Zeichen: Strg+C bleibt auch bei großem „C“ Kopieren, nicht Strg+Umschalt+C.
        if not (gewaehlt and name.isalpha() and len(name) == 1):
            gewaehlt += [c for c in noetig if c not in gewaehlt]
        # Was die Maus beim Ziehen gerade hält, bleibt unten.
        eigene = [c for c in gewaehlt if c not in self.gehalten]
        liste = [taste_eingabe(c, 0, T_ERWEITERT if c in ERWEITERT else 0) for c in eigene]
        f = T_ERWEITERT if vk in ERWEITERT else 0
        if vk not in gewaehlt:
            liste += [taste_eingabe(vk, 0, f), taste_eingabe(vk, 0, f | T_HOCH)]
        liste += [taste_eingabe(c, 0, (T_ERWEITERT if c in ERWEITERT else 0) | T_HOCH) for c in reversed(eigene)]
        senden_eingaben(liste)


# --- Aufnahme und Kodierung ---

def stream_groesse():
    w, h = bildschirm_groesse()
    if w > STREAM_BREITE_MAX:
        h = h * STREAM_BREITE_MAX // w
        w = STREAM_BREITE_MAX
    return w & ~1, h & ~1


def _kodierer_teile(art: str, w: int, h: int) -> tuple:
    """(Geräte-Optionen, Filterkette, Kodierer-Optionen) je Kodierer. qsv: Intel-Grafik (HP-Laptop); nvenc: NVIDIA (Power-PC,
    ohne Intel-Grafik scheitert QuickSync mit „Error creating a MFX session“); x264: Prozessor als Notnagel."""
    if art == "qsv":
        return (["-init_hw_device", "d3d11va=d3d:0", "-init_hw_device", "qsv=q@d3d", "-filter_hw_device", "q"],
                f"hwmap=derive_device=qsv,scale_qsv=w={w}:h={h}:format=nv12",
                ["-c:v", "h264_qsv", "-profile:v", "high", "-preset", "veryfast", "-low_delay_brc", "1", "-async_depth", "1"])
    if art == "nvenc":
        return ([], f"hwdownload,format=bgra,scale={w}:{h},format=nv12",
                ["-c:v", "h264_nvenc", "-profile:v", "high", "-preset", "p1", "-tune", "ull", "-zerolatency", "1", "-delay", "0"])
    return ([], f"hwdownload,format=bgra,scale={w}:{h},format=yuv420p",
            ["-c:v", "libx264", "-preset", "ultrafast", "-tune", "zerolatency"])


KODIERER_REIHE = ("qsv", "nvenc", "x264")
_kodierer = None
_kodierer_sperre = threading.Lock()


def kodierer() -> str:
    """Der erste Kodierer, der auf diesem Rechner eine kurze Probeaufnahme schafft; einmal geprüft, dann gemerkt.
    Scheitern alle (etwa Anzeige aus), bleibt die Wahl offen und die nächste Verbindung prüft erneut."""
    global _kodierer
    with _kodierer_sperre:
        if _kodierer:
            return _kodierer
        for art in KODIERER_REIHE:
            geraet, kette, kod = _kodierer_teile(art, 640, 360)
            befehl = [FFMPEG, "-hide_banner", "-loglevel", "error", "-nostdin", *geraet,
                      "-f", "lavfi", "-i", "ddagrab=output_idx=0:framerate=10:draw_mouse=0", "-t", "0.5",
                      "-vf", kette, *kod, "-f", "null", "-"]
            try:
                r = subprocess.run(befehl, capture_output=True, timeout=15, creationflags=0x08000000)
                ok = r.returncode == 0
                grund = r.stderr.decode("utf-8", "replace").strip().splitlines()[-1:] if not ok else []
            except (OSError, subprocess.TimeoutExpired) as e:
                ok, grund = False, [str(e)]
            if ok:
                _kodierer = art
                log(f"Kodierer: {art}")
                return art
            log(f"Kodierer {art} nicht nutzbar: {grund[0] if grund else 'unbekannt'}")
        return KODIERER_REIHE[0]


class Aufnahme:
    """ffmpeg-Prozess je Verbindung. Liefert vollständige Bilder (alle NAL-Einheiten eines Bildes, Annex B mit
    4-Byte-Startcodes, ohne AUD/SEI), SPS und PPS stehen vor jedem Schlüsselbild."""

    def __init__(self, w, h, bild, ende, mit_zeiger=True):
        self.w, self.h = w, h
        self.mit_zeiger = mit_zeiger
        self.bild, self.ende = bild, ende
        self.proc = None
        self.gestoppt = False

    def start(self):
        geraet, filter_kette, kod = _kodierer_teile(kodierer(), self.w, self.h)
        befehl = [
            FFMPEG, "-hide_banner", "-loglevel", "error", "-nostdin", *geraet,
            "-fflags", "nobuffer", "-f", "lavfi", "-i", f"ddagrab=output_idx=0:framerate={BILDER_PRO_SEKUNDE}:draw_mouse={int(self.mit_zeiger)}",
            "-vf", filter_kette, *kod,
            "-b:v", BITRATE, "-maxrate", "8M", "-bufsize", "4M", "-bf", "0", "-g", str(SCHLUESSEL_ABSTAND),
            "-bsf:v", "dump_extra=freq=keyframe,h264_metadata=aud=insert",
            "-flush_packets", "1", "-f", "h264", "pipe:1",
        ]
        self.proc = subprocess.Popen(befehl, stdout=subprocess.PIPE, stderr=subprocess.PIPE, bufsize=0,
                                     creationflags=0x08000000)  # CREATE_NO_WINDOW
        threading.Thread(target=self._lesen, daemon=True, name="aufnahme").start()
        threading.Thread(target=self._fehler, daemon=True, name="aufnahme-log").start()

    def _fehler(self):
        for zeile in self.proc.stderr:
            log("ffmpeg: " + zeile.decode("utf-8", "replace").rstrip())

    def _lesen(self):
        rest = b""
        einheiten = []  # NAL-Einheiten des aktuellen Bildes (ohne Startcode)
        aus = self.proc.stdout
        try:
            while not self.gestoppt:
                d = aus.read(1 << 16)
                if not d:
                    break
                rest += d
                # Vollständige NAL-Einheiten herausschneiden; die letzte bleibt, bis der nächste Startcode da ist.
                pos = rest.find(b"\x00\x00\x01")
                if pos < 0:
                    continue
                while True:
                    naechster = rest.find(b"\x00\x00\x01", pos + 3)
                    if naechster < 0:
                        break
                    nal = rest[pos + 3:naechster].rstrip(b"\x00") if rest[naechster - 1:naechster] == b"\x00" else rest[pos + 3:naechster]
                    self._nal(nal, einheiten)
                    pos = naechster
                rest = rest[pos:]
        except Exception as e:
            if not self.gestoppt:
                log(f"Aufnahme: {e}")
        finally:
            if not self.gestoppt:
                self.ende()

    def _nal(self, nal, einheiten):
        if not nal:
            return
        typ = nal[0] & 0x1F
        if typ == 9:  # Bildgrenze: das bisher gesammelte Bild ist fertig
            if einheiten:
                self.bild(b"".join(b"\x00\x00\x00\x01" + e for e in einheiten))
                einheiten.clear()
            return
        if typ == 6:  # SEI: braucht der Dekoder nicht, und Schlüsselbilder sollen vorn erkennbar bleiben
            return
        einheiten.append(nal)

    def stop(self):
        self.gestoppt = True
        if self.proc and self.proc.poll() is None:
            try:
                self.proc.kill()
            except OSError:
                pass


# --- Verbindung zum Handy ---

class Sitzung:
    def __init__(self, sock: socket.socket, dienst):
        self.sock = sock
        self.dienst = dienst
        self.angemeldet = False
        self.werkzeug = False
        self.echte_maus = False  # Gegenseite zeigt den Zeiger selbst (0x07), er fehlt dann im Bild
        self.zeiger = None
        self.mikro = False  # Gegenseite kann ihr Mikrofon herüberschicken
        self.zuletzt = time.monotonic()
        self.offen = True
        self.schlange = queue.Queue(maxsize=8)
        self.wartet_auf_schluessel = False
        self.sperre = threading.Lock()

    def start(self):
        threading.Thread(target=self._lesen, daemon=True, name="sitzung-lesen").start()
        threading.Thread(target=self._schreiben, daemon=True, name="sitzung-schreiben").start()

    def _genau(self, n):
        d = b""
        while len(d) < n:
            teil = self.sock.recv(n - len(d))
            if not teil:
                raise ConnectionError("getrennt")
            d += teil
        return d

    def _lesen(self):
        try:
            while self.offen:
                kopf = self._genau(5)
                typ, n = kopf[0], struct.unpack(">I", kopf[1:])[0]
                if n >= 1_000_000:
                    raise ValueError("Rahmen zu groß")
                daten = self._genau(n) if n else b""
                if typ == 0x13:
                    if self.angemeldet and not self.werkzeug:
                        self.dienst.fernmikro.ton(self, daten)
                    continue
                try:
                    j = json.loads(daten or b"{}")
                except ValueError:
                    j = {}
                if typ == 0x10:
                    t = token()
                    if t and j.get("token") == t:
                        self.angemeldet = True
                        # Computer Use: eigene Verbindung, die Live-Sitzung und ihre Aufnahme bleiben unberührt.
                        self.werkzeug = j.get("art") == "werkzeug"
                        if self.werkzeug:
                            # Reißt der Tunnel ohne Abschied ab, bliebe die Verbindung sonst für immer offen (Aufnahme bis 150 s).
                            self.sock.settimeout(300)
                        else:
                            self.echte_maus = j.get("maus") == 2
                            self.mikro = j.get("mikro") == 1
                            self.dienst.angemeldet(self)
                    else:
                        log("Anmeldung abgelehnt")
                        break
                elif typ == 0x11 and self.angemeldet and not self.werkzeug:
                    self.dienst.eingabe(self, j)
                elif typ == 0x12 and self.angemeldet and self.werkzeug:
                    threading.Thread(target=self._befehl, args=(j,), daemon=True, name="befehl").start()
        except Exception:
            pass
        finally:
            self.stop()

    def _befehl(self, j):
        if self.dienst.befehle is None:
            self.senden_json(0x05, {"ok": False, "fehler": f"Computer Use ist am Windows-PC nicht geladen ({BEFEHLE_FEHLER})."})
            return
        antwort, datei = self.dienst.befehle.ausfuehren(j)
        self.senden_json(0x05, antwort)
        if datei is not None:
            self.senden(0x06, datei)

    def _schreiben(self):
        try:
            while self.offen:
                d = self.schlange.get()
                if d is None:
                    break
                self.sock.sendall(d)
        except OSError:
            pass
        finally:
            self.stop()

    def senden(self, typ, nutz: bytes) -> bool:
        if not self.offen:
            return False
        d = bytes([typ]) + struct.pack(">I", len(nutz)) + nutz
        try:
            self.schlange.put_nowait(d)
            return True
        except queue.Full:
            return False

    def senden_json(self, typ, obj) -> bool:
        return self.senden(typ, json.dumps(obj).encode("utf-8"))

    def bild(self, au: bytes):
        """Bild nur senden, wenn die Leitung mitkommt; bei Rückstau bis zum nächsten Schlüsselbild verwerfen
        (ein fehlendes P-Bild würde das Bild bis dahin ohnehin verschmieren)."""
        schluessel = any((au[i + 4] & 0x1F) == 5 for i in range(0, min(len(au) - 4, 256)) if au[i:i + 4] == b"\x00\x00\x00\x01")
        if self.wartet_auf_schluessel and not schluessel:
            return
        if self.schlange.qsize() > 3:
            self.wartet_auf_schluessel = True
            self.dienst.verworfen += 1
            return
        self.wartet_auf_schluessel = False
        self.senden(0x02, au)

    def stop(self):
        with self.sperre:
            if not self.offen:
                return
            self.offen = False
        try:
            self.sock.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass
        try:
            self.sock.close()
        except OSError:
            pass
        try:
            self.schlange.put_nowait(None)
        except queue.Full:
            pass
        self.dienst.beendet(self)


class Fernmikro:
    """Mikrofon der Fernbedienung für ein Programm auf diesem Rechner. Es verbindet sich mit 127.0.0.1:47802 und bekommt ein Byte: 1 = es folgt der
    Ton (PCM 16 Bit, 16 kHz, mono), solange es verbunden bleibt; 0 = das eigene Mikrofon nehmen. 1 gibt es nur, wenn eben jemand aus der
    Ferne F9 drückte und sein Mikrofon wirklich Ton liefert: Wer selbst am Rechner sitzt, spricht weiter in dessen Mikrofon."""

    class Kunde:
        def __init__(self, k, s):
            self.k, self.s = k, s
            self.ton_da = False
            self.antwort = threading.Event()

        def auflegen(self):
            try:
                self.k.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass

    def __init__(self, dienst):
        self.dienst = dienst
        self.sperre = threading.Lock()
        self.kunde = None
        threading.Thread(target=self._lauschen, daemon=True, name="fernmikro").start()

    def _lauschen(self):
        try:
            server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            server.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
            server.bind(("127.0.0.1", MIKRO_PORT))
            server.listen(2)
        except OSError as e:
            log(f"Fernmikro: Port {MIKRO_PORT} nicht nutzbar ({e})")
            return
        while True:
            k, _ = server.accept()
            threading.Thread(target=self._bedienen, args=(k,), daemon=True, name="fernmikro-kunde").start()

    def _melden(self, s):
        """Immer den jetzigen Stand, unter der Sperre: So überholt kein „aus“ das „an“ des nächsten Programms. Bei Rückstau erneut."""
        while s.offen:
            with self.sperre:
                if s.senden_json(0x08, {"mikro": self.kunde is not None and self.kunde.s is s}):
                    return
            time.sleep(0.05)

    def _bedienen(self, k):
        s, neu = self.dienst.sitzung, None
        try:
            # Liest das Programm nicht mehr, darf es die Fernwartung nicht anhalten (ton() läuft in deren Lesefaden).
            k.setsockopt(socket.SOL_SOCKET, 0x1005, 300)  # SO_SNDTIMEO in ms
            if s is None or not s.mikro or time.monotonic() - self.dienst.taste_fern > 10:
                k.sendall(b"\x00")
                return
            neu = self.Kunde(k, s)
            with self.sperre:
                alt, self.kunde = self.kunde, neu
            if alt:
                alt.auflegen()
            self._melden(s)
            neu.antwort.wait(3)
            with self.sperre:
                if not neu.ton_da and self.kunde is neu:
                    self.kunde = None
            if not neu.ton_da:
                log("Mikrofon der Fernbedienung liefert nichts, das eigene gilt")
                k.sendall(b"\x00")
                return
            log("Mikrofon der Fernbedienung an")
            while k.recv(64):  # kommt erst zurück, wenn das Programm auflegt
                pass
        except OSError:
            pass
        finally:
            with self.sperre:
                if neu is not None and self.kunde is neu:
                    self.kunde = None
            k.close()
            if neu is not None:
                log("Mikrofon der Fernbedienung aus")
                self._melden(s)

    def ton(self, s, daten: bytes):
        """Leer: Das Mikrofon dort geht nicht oder wurde nicht freigegeben."""
        with self.sperre:
            kunde = self.kunde
            if kunde is None or kunde.s is not s:
                return
            erster = bool(daten) and not kunde.ton_da
            if daten:
                kunde.ton_da = True
        try:
            if daten:
                kunde.k.sendall(b"\x01" + daten if erster else daten)
        except OSError:
            kunde.auflegen()
        kunde.antwort.set()

    def sitzung_weg(self, s):
        kunde = self.kunde
        if kunde and kunde.s is s:
            kunde.antwort.set()
            kunde.auflegen()


class Dienst:
    def __init__(self):
        self.taste_fern = -1e9  # letztes F9 aus der Ferne
        self.fernmikro = Fernmikro(self)
        self.sitzung = None
        self.aufnahme = None
        self.eingabe_ = Eingabe()
        self.wach = Wachhalter()
        self.virtuell = VirtuellerBildschirm(log)
        self.sperre = threading.RLock()
        self.verworfen = 0
        self.fehlstarts = 0
        self.zustand = (False, False, gesperrt())
        self.eingaben = queue.Queue()
        self.befehle = Befehle(self, FFMPEG, gesperrt, fokus, bildschirm_groesse, bildschirm_wecken, ohne_bildschirm, log) if Befehle else None
        if BEFEHLE_FEHLER:
            log(f"Computer Use nicht geladen: {BEFEHLE_FEHLER}")
        threading.Thread(target=self._eingaben, daemon=True, name="eingabe").start()
        threading.Thread(target=self._beobachten, daemon=True, name="zustand").start()
        threading.Thread(target=self._zeiger, daemon=True, name="zeiger").start()

    def _eingaben(self):
        # Der Reihe nach, aber nicht im Lesefaden (langes Tippen soll Puls und Bild nicht anhalten).
        while True:
            j = self.eingaben.get()
            try:
                # Computer Use reiht einen ganzen Ablauf ein (befehle.py), die Live-Bedienung einzelne Eingaben.
                if callable(j):
                    j()
                else:
                    self.eingabe_.ausfuehren(j)
            except Exception as e:
                log(f"Eingabe fehlgeschlagen: {e}")

    def _zeiger(self):
        """Zeigerform laufend melden: Die Gegenseite zeigt sie am eigenen, verzögerungsfreien Mauszeiger."""
        ohne_taste = sichtbar = time.monotonic()
        while True:
            s = self.sitzung
            if s is None or not s.echte_maus:
                self.eingabe_.gefangen = False
                time.sleep(0.3)
                continue
            try:
                gedrueckt = bool(self.eingabe_.tasten)
                # Kurz unsichtbar zwischen zwei Zügen zählt noch als sichtbar.
                stand = zeiger_stand(gedrueckt, ohne_taste - sichtbar < 0.5)
                if not gedrueckt:
                    ohne_taste = time.monotonic()
                    if stand[0] != "weg":
                        sichtbar = ohne_taste
                if stand[1] != self.eingabe_.gefangen:
                    log("Zeiger gefangen" if stand[1] else "Zeiger frei")
                self.eingabe_.gefangen = stand[1]
                # Bei vollem Rückstau geht nichts raus: dann beim nächsten Durchgang wieder.
                if stand != s.zeiger and s.senden_json(0x07, {"zeiger": stand[0], "gefangen": stand[1]}):
                    s.zeiger = stand
            except Exception as e:
                log(f"Zeiger: {e}")
                time.sleep(1)
            time.sleep(0.03)

    def angemeldet(self, s: Sitzung):
        log("angemeldet")
        with self.sperre:
            alt = self.sitzung
            self.sitzung = s
            self.eingabe_.meldung = lambda text, s=s: s.senden_json(0x04, {"meldung": text})
            self.wach.aktiv = True
            self.fehlstarts = 0
            if alt is not None and alt is not s:
                # beendet(alt) greift nicht mehr, die neue Sitzung steht schon: gedrückte Tasten der alten hier loslassen.
                self.eingaben.put({"t": "loslassen"})
        if alt is not None and alt is not s:
            alt.stop()
        t, g, gs = self.zustand
        s.senden_json(0x03, {"tastatur": t, "geheim": g, "gesperrt": gs})
        if ohne_bildschirm():
            # Zugeklappt: nicht erst zweimal scheitern, sondern gleich den virtuellen Bildschirm (Treiber bis 5 s).
            threading.Thread(target=self._virtuell_starten, args=(s,), daemon=True, name="virtuell").start()
            return
        # Nicht im Lesefaden warten: Ist die Anzeige aus, scheitert der erste Versuch, der zweite (2 s) hat Bild.
        threading.Thread(target=bildschirm_wecken, daemon=True, name="wecken").start()
        self.aufnahme_starten()

    def _computer_use_haelt(self) -> bool:
        return self.befehle is not None and self.befehle.haelt()

    def _virtuell_starten(self, s: Sitzung):
        log("kein Bildschirm angeschlossen, virtueller Bildschirm")
        if self.virtuell.an():
            time.sleep(2)  # bis Windows ihn als Hauptbildschirm eingerichtet hat
        with self.sperre:
            if self.sitzung is not s:
                # Sitzung inzwischen weg: beendet() kam vor an(). Arbeitet Computer Use darauf, nimmt ihn _beobachten später ab.
                if not self._computer_use_haelt():
                    self.virtuell.aus()
                return
        self.aufnahme_starten()

    def _nachhelfen(self):
        """Kein einziges Bild: Anzeige wecken; hilft das zweimal nicht (kein Bildschirm mehr im Windows-Bild, etwa
        zugeklappt), wie am Mac einen virtuellen Bildschirm anhängen. Außerhalb der Sperre (Treiber bis 5 s)."""
        bildschirm_wecken()
        if self.fehlstarts < 2 or self.virtuell.aktiv or not self.virtuell.an():
            return
        time.sleep(2)
        # Bleibt ein zweiter (dunkler) Bildschirm im Windows-Bild, nur noch den virtuellen zeigen: Dann ist er Haupt-
        # bildschirm, Aufnahme (output_idx=0) und Eingaben (Hauptbildschirm) treffen ihn. Verschwindet er nach der
        # Sitzung, stellt Windows die vorige Anordnung selbst wieder her.
        if user32.GetSystemMetrics(80) > 1:  # SM_CMONITORS
            log("Nur virtueller Bildschirm (DisplaySwitch /external)")
            subprocess.run(["DisplaySwitch.exe", "/external"], creationflags=0x08000000)
            time.sleep(2)

    def aufnahme_starten(self):
        with self.sperre:
            if self.aufnahme:
                self.aufnahme.stop()
                self.aufnahme = None
            s = self.sitzung
            if s is None:
                return
            w, h = stream_groesse()
            erstes = [True]

            def bild(au, s=s):
                if erstes[0]:
                    erstes[0] = False
                    wecker.cancel()
                    self.fehlstarts = 0
                    log(f"Aufnahme läuft {w}x{h}")
                s.bild(au)

            def ende(s=s):
                log("Aufnahme beendet")
                with self.sperre:
                    # Eine neuere Aufnahme (z. B. nach dem Entsperren gestartet) nicht wieder abschießen.
                    if self.sitzung is not s or self.aufnahme is not neu:
                        return
                    if erstes[0]:
                        s.senden_json(0x01, {"w": w, "h": h, "ok": False, "maus": 2, "tasten": 1, "mikro": 1})
                    if self.zustand[2]:
                        return  # gesperrt: _beobachten startet die Aufnahme nach dem Entsperren neu
                    self.fehlstarts += 1
                    warten = 2 if self.fehlstarts <= 3 else 5
                    ohne_bild = erstes[0]

                # Bildschirm umgebaut, Grafiktreiber neu: nach kurzer Pause neu versuchen, solange verbunden.
                def nochmal():
                    if self.sitzung is not s or self.aufnahme is not neu:
                        return
                    if ohne_bild:
                        self._nachhelfen()
                    if self.sitzung is s and self.aufnahme is neu:
                        self.aufnahme_starten()
                threading.Timer(warten, nochmal).start()

            def frist():
                with self.sperre:
                    # Gesperrt: ddagrab sieht den Sperrbildschirm nicht, _beobachten startet nach dem Entsperren neu.
                    if not erstes[0] or self.aufnahme is not neu or self.zustand[2]:
                        return
                    if neu.proc and neu.proc.poll() is None:
                        log(f"kein Bild nach {ERSTES_BILD_FRIST} s, Aufnahme neu")
                        neu.proc.kill()  # nicht stop(): ende() soll laufen und nachhelfen

            neu = Aufnahme(w, h, bild, ende, mit_zeiger=not s.echte_maus)
            wecker = threading.Timer(ERSTES_BILD_FRIST, frist)
            wecker.daemon = True
            self.aufnahme = neu
            neu.start()
            wecker.start()
            # Info schon beim Start (Quick Sync braucht etwa 1 s bis zum ersten Bild): So steht der Dekoder am Handy,
            # wenn das erste Schlüsselbild kommt; sonst ginge es verloren und das Bild bliebe bis zum nächsten schwarz.
            s.senden_json(0x01, {"w": w, "h": h, "ok": True, "maus": 2, "tasten": 1, "mikro": 1})

    def eingabe(self, s: Sitzung, j):
        if self.sitzung is not s:
            return
        s.zuletzt = time.monotonic()
        t = j.get("t")
        if t == "puls" or t == "schluesselbild":
            # Schlüsselbilder kommen ohnehin alle 2 s (siehe SCHLUESSEL_ABSTAND).
            return
        j["live"] = True
        if t == "tastung" and j.get("an") and j.get("vk") == 0x78:
            self.taste_fern = time.monotonic()
        self.eingaben.put(j)

    def beendet(self, s: Sitzung):
        self.fernmikro.sitzung_weg(s)
        with self.sperre:
            if self.sitzung is not s:
                return
            log("Verbindung beendet")
            self.sitzung = None
            self.wach.aktiv = False
            self.eingaben.put({"t": "loslassen"})
            if self.aufnahme:
                self.aufnahme.stop()
                self.aufnahme = None
            # Nach der Sitzung weg damit, sonst landen beim Aufklappen Fenster auf einem unsichtbaren Bildschirm.
            # Arbeitet gerade Computer Use darauf, nimmt ihn _beobachten nach der Haltezeit ab.
            if not self._computer_use_haelt():
                self.virtuell.aus()

    def _neue_fassung(self) -> None:
        """Nur mit Adminrechten: Eine normale Sitzung kann diesen Prozess nach einer Codeänderung nicht beenden. Darum hört er in Ruhe selbst
        auf, und die Aufgabe startet ihn binnen einer Minute neu. Fehlerhafter Code zählt nicht, sonst wäre die Fernwartung weg."""
        stand = {d: os.path.getmtime(d) for d in self.quellen}
        if stand == self.quellen or time.time() - max(stand.values()) < 20:
            return
        if self.sitzung or self.virtuell.aktiv or self._computer_use_haelt():
            return
        try:
            for d in stand:
                with open(d, encoding="utf-8") as f:
                    compile(f.read(), d, "exec")
        except (SyntaxError, ValueError) as e:
            log(f"neue Fassung fehlerhaft, die alte läuft weiter: {e}")
            self.quellen = stand
            return
        log("neue Fassung, Neustart durch die Aufgabe")
        os._exit(0)

    def _beobachten(self):
        war_gesperrt = self.zustand[2]
        ordner = os.path.dirname(os.path.abspath(__file__))
        self.quellen = {d: os.path.getmtime(d) for d in (os.path.join(ordner, n) for n in ("fernsteuerung.py", "befehle.py", "virtueller_bildschirm.py"))}
        admin, geprueft = bool(ctypes.windll.shell32.IsUserAnAdmin()), time.monotonic()
        while True:
            time.sleep(0.35)
            if admin and time.monotonic() - geprueft > 15:
                geprueft = time.monotonic()
                try:
                    self._neue_fassung()
                except OSError:
                    pass  # git tauscht die Datei gerade aus
            try:
                gs = gesperrt()
                t, g = (False, False) if gs else fokus()
            except Exception:
                continue
            neu = (t, g, gs)
            s = self.sitzung
            if neu != self.zustand:
                self.zustand = neu
                if s:
                    s.senden_json(0x03, {"tastatur": t, "geheim": g, "gesperrt": gs})
            if war_gesperrt and not gs and s:
                log("entsperrt, Aufnahme neu")
                self.aufnahme_starten()
            if not gs and self.eingabe_.nachholen:
                self.eingabe_.nachholen = False
                self.eingaben.put({"t": "loslassen"})
            war_gesperrt = gs
            if s is None and self.virtuell.aktiv and self.befehle is not None and self.befehle.werkzeug_bis and not self.befehle.haelt():
                threading.Thread(target=self.befehle.virtuell_freigeben, daemon=True, name="virtuell-aus").start()
            # Lebenszeichen alle 3 s vom Handy; bleibt es 12 s aus (Tunnel weg, Handy aus), Sitzung beenden.
            if s and time.monotonic() - s.zuletzt > 12:
                log("kein Lebenszeichen vom Handy, Sitzung beendet")
                s.stop()

    def start(self):
        if not token():
            log(f"Kein Token in {TOKEN_PFAD}")
            sys.exit(1)
        server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        # Exklusiv: ein zweiter Start (Wächter der Aufgabe) scheitert hier und beendet sich.
        server.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
        try:
            server.bind(("127.0.0.1", PORT))
        except OSError as e:
            log(f"Port {PORT} belegt ({e}), läuft wohl schon")
            sys.exit(0)
        server.listen(4)
        rechte = "mit" if ctypes.windll.shell32.IsUserAnAdmin() else "ohne"
        try:
            # Für starten.ps1 -NurDienst, das einen Dienst ohne Adminrechte ablöst.
            with open(os.path.join(os.environ["LOCALAPPDATA"], "JarvisFernsteuerung", "dienst-rechte.txt"), "w", encoding="ascii") as f:
                f.write(f"{os.getpid()} {rechte}")
        except (OSError, KeyError) as e:
            log(f"Rechte nicht vermerkt: {e}")
        log(f"Jarvis-Fernsteuerung lauscht auf Port {PORT}, Bildschirm {bildschirm_groesse()}, Stream {stream_groesse()}, {rechte} Adminrechte")
        while True:
            sock, adresse = server.accept()
            # Nicht protokollieren: Jarvis prüft alle 10 s ohne Anmeldung, ob der Dienst antwortet (Symbol unten rechts).
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_SNDBUF, 1 << 20)
            s = Sitzung(sock, self)
            s.start()
            # Ohne Anmeldung binnen 10 s wieder schließen.
            threading.Timer(10, lambda s=s: (not s.angemeldet) and s.stop()).start()


if __name__ == "__main__":
    Dienst().start()
