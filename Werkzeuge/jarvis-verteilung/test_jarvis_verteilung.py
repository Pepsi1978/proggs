#!/usr/bin/env python3
"""Ende-zu-Ende-Test der Jarvis-Verteilung mit echten Git-Repos: ein gemeinsames origin, je ein Klon für HP, Power-PC
und Mac, simulierte Installation (Versionsdatei), simulierter Live-Zustand und simulierter Sitzungsstart. Die
Portierungssitzungen spielt der Test selbst nach (Commit mit Trailer, Push, melden).

Aufruf: python3 Werkzeuge/jarvis-verteilung/test_jarvis_verteilung.py   (Ausgabe je Schritt, Exit 0 = alles grün)
Dauert unter Windows über 60 s: im Hintergrund starten, nie mit `timeout` (ein Abbruch mitten im fetch sieht wie ein KeyError aus).
"""
import json
import os
import shutil
import subprocess
import sys
import tempfile
# Windows-Konsole (cp1252) bricht sonst an Umlauten und Ersatzzeichen ab; die Kindprozesse laufen mit PYTHONUTF8=1.
for _strom in (sys.stdout, sys.stderr):
    if hasattr(_strom, "reconfigure"):
        _strom.reconfigure(encoding="utf-8", errors="replace")
from pathlib import Path

# Throwaway repos must not start Git's fsmonitor daemon (global core.fsmonitor=true): each run left four daemons
# behind that never end, kept %TEMP% from being deleted and made the Git for Windows installer abort (12.12.2026).
os.environ["GIT_CONFIG_COUNT"] = "1"
os.environ["GIT_CONFIG_KEY_0"] = "core.fsmonitor"
os.environ["GIT_CONFIG_VALUE_0"] = "false"

# JV_MOTOR: eine andere Fassung prüfen (etwa die von HEAD, um zu sehen, dass ein neuer Test ohne seinen Fix scheitert).
MOTOR = Path(os.environ.get("JV_MOTOR") or Path(__file__).resolve().parent / "jarvis_verteilung.py")
TMP = Path(tempfile.mkdtemp(prefix="jv-test-"))
ORIGIN = TMP / "origin.git"
FEHLER = []


def sh(cwd, *args, ok=True):
    r = subprocess.run(list(args), cwd=cwd, capture_output=True, text=True)
    if ok and r.returncode != 0:
        raise RuntimeError(f"{args}: {r.stderr}{r.stdout}")
    return r.stdout.strip()


def pruefe(bedingung, text):
    print(("  OK    " if bedingung else "  FEHLER ") + text)
    if not bedingung:
        FEHLER.append(text)


def schreibe(repo: Path, dateien: dict):
    for rel, inhalt in dateien.items():
        p = repo / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(inhalt)


def csproj(v):
    return f"<Project><PropertyGroup><Version>{v}</Version></PropertyGroup></Project>\n"


def plist(v):
    return f"<plist><dict><key>CFBundleShortVersionString</key>\n<string>{v}</string></dict></plist>\n"


def commit(name, dateien, nachricht):
    repo = TMP / name
    sh(repo, "git", "pull", "--quiet", "--rebase", "origin", "main")
    schreibe(repo, dateien)
    sh(repo, "git", "add", "-A")
    sh(repo, "git", "commit", "--quiet", "-m", nachricht)
    sh(repo, "git", "push", "--quiet", "origin", "HEAD:main")
    return sh(repo, "git", "rev-parse", "HEAD")


RHYTHMUS = "0"  # Tests 1-12: Sitzung nach jedem Prüfen; Test 13 prüft den 7-Tage-Rhythmus


def motor(ziel, *args):
    env = {**os.environ, "JARVIS_VERTEILUNG_REPO": str(TMP / ziel), "JARVIS_VERTEILUNG_SIM": str(TMP / f"sim-{ziel}"),
           "JARVIS_VERTEILUNG_ZIEL": ziel, "JARVIS_VERTEILUNG_HOST": ziel, "PYTHONUTF8": "1", "JARVIS_VERTEILUNG_BASIS": BASIS, "JARVIS_VERTEILUNG_RHYTHMUS_TAGE": RHYTHMUS}
    # `auto` runs only when started on purpose (--jetzt) or after an update-center hand-over; tests start it on purpose.
    extra = ["--json", "--jetzt"] if args[0] == "auto" and "--ohne-jetzt" not in args else ["--json"]
    args = tuple(a for a in args if a != "--ohne-jetzt")
    r = subprocess.run([sys.executable, str(MOTOR), *args, *extra] if args[0] in ("auto", "status") else
                       [sys.executable, str(MOTOR), *args], capture_output=True, text=True, encoding="utf-8", errors="replace", env=env)
    zeilen = r.stdout.strip().splitlines()
    status = zeilen[-1].split("=", 1)[1] if zeilen and zeilen[-1].startswith("JARVIS_VERTEILUNG_STATUS=") else "?"
    daten = {}
    if args[0] in ("auto", "status"):
        try:
            daten = json.loads("\n".join(zeilen[:-1]))
        except ValueError:
            print(r.stdout, r.stderr)
    return status, daten, r


def installiert(ziel):
    return (TMP / f"sim-{ziel}" / f"{ziel}-installiert.txt").read_text().strip()


def sitzungen(ziel):
    d = TMP / f"sim-{ziel}" / "gestartet"
    # numerisch nach dem Zähler (mac-10.md nach mac-9.md), nicht nach Namen
    return sorted(d.glob(f"{ziel}-*.md"), key=lambda f: int(f.stem.rsplit("-", 1)[1])) if d.exists() else []


def ziel_status(daten, ziel):
    return next(z for z in daten["ziele"] if z["ziel"] == ziel)


# ------------------------------------------------------------------ Aufbau
sh(TMP, "git", "init", "--quiet", "--bare", "-b", "main", str(ORIGIN))
saat = TMP / "saat"
sh(TMP, "git", "clone", "--quiet", str(ORIGIN), str(saat))
sh(saat, "git", "config", "user.email", "test@example.invalid")
sh(saat, "git", "config", "user.name", "Test")
schreibe(saat, {
    "JarvisWindows/JarvisWindows.csproj": csproj("1.0.1"), "JarvisWindows/Sources/A.cs": "// a\n",
    "JarvisMac/Info.plist": plist("1.0.1"), "JarvisMac/Sources/A.swift": "// a\n",
    "Jarvis/app/src/main/java/de/frank/jarvis/X.kt": "// x\n", "Jarvis/app/src/main/res/layout/a.xml": "<a/>\n",
    "Jarvis/app/src/main/assets/versionslog.json": "{}\n",
})
sh(saat, "git", "add", "-A")
sh(saat, "git", "commit", "--quiet", "-m", "Saat")
sh(saat, "git", "push", "--quiet", "origin", "HEAD:main")
BASIS = sh(saat, "git", "rev-parse", "HEAD")
for z in ("hp", "power", "mac"):
    sh(TMP, "git", "clone", "--quiet", str(ORIGIN), str(TMP / z))
    sh(TMP / z, "git", "config", "user.email", f"{z}@example.invalid")
    sh(TMP / z, "git", "config", "user.name", z)
    (TMP / f"sim-{z}").mkdir()
    (TMP / f"sim-{z}" / f"{z}-installiert.txt").write_text("1.0.1")

# ------------------------------------------------------------------ 0. auto only after a hand-over (no timer/logon runs)
print("0. auto ohne Übergabe ruht, Übergabe wird verbraucht und ihr Modus gilt")
st, _, _ = motor("power", "auto", "--ohne-jetzt")
pruefe(st.startswith("ruht"), f"auto ohne --jetzt und ohne Übergabe ruht (Status {st})")
uebergabe = TMP / "sim-power" / "zustand" / "power" / "uebergabe"
uebergabe.parent.mkdir(parents=True, exist_ok=True)
uebergabe.write_text(json.dumps({"zeit": "x", "ohne_installation": True, "ohne_sitzung": True}), encoding="utf-8")
st, _, _ = motor("power", "auto", "--ohne-jetzt")
pruefe(st == "geprueft", f"frische Übergabe läuft im übergebenen Modus ohne Installation (Status {st})")
pruefe(not uebergabe.exists(), "Übergabe wird verbraucht")

# ------------------------------------------------------------------ 1. Windows-Update vom HP auf Power-PC und Mac
print("1. Windows-Update vom HP → Power-PC und (kompatibel) Mac")
w1 = commit("hp", {"JarvisWindows/Sources/A.cs": "// a2 neue Funktion\n", "JarvisWindows/JarvisWindows.csproj": csproj("1.0.2")},
            "JarvisWindows: neue Funktion Wetterkarte (1.0.2)")
st, d, _ = motor("power", "auto")
pruefe(installiert("power") == "1.0.2", f"Power-PC installiert 1.0.2 (Status {st})")
pruefe(not sitzungen("power"), "Power-PC startet keine CLI (kein Portierungsbedarf)")
st, d, _ = motor("mac", "auto")
pruefe(len(sitzungen("mac")) == 1, "Mac startet genau eine Portierungssitzung")
auftrag = sitzungen("mac")[0].read_text(encoding="utf-8") if sitzungen("mac") else ""
pruefe(w1[:12] in auftrag and "REVIEW: Ja, Standard" in auftrag and "/code-review high --max-findings 20" in auftrag
       and "/code-review max" not in auftrag and "EIN frischer Agent" in auftrag, "Auftrag nennt den Commit und legt das Standard-Review fest")
pruefe("Brückenprüfung" in auftrag and "jarvis_windows_power_lesen" in auftrag and "jarvis_mac_lesen" in auftrag and "repo-status.json" in auftrag
       and "Optimierungsphase" in auftrag and "advisor" not in auftrag.lower() and "berater" not in auftrag.lower() and "Funktionsgleichstand" in auftrag
       and auftrag.index("Optimierungsphase") < auftrag.index("das Standard-Code-Review"),
       "Auftrag prüft Brücken, optimiert ohne Berater (Frank, 22.12.2026) und macht danach das Standard-Review")
pruefe("nur lesend" in auftrag and "kein `…_sprechen`" in auftrag and "Werkzeuge/vorwaermen" not in auftrag
       and "mac-fernsteuerung" in auftrag and "windows-fernsteuerung" not in auftrag.split("Ist eine Brücke dieses Rechners gestört")[1].split("5. Kurze")[0]
       and "<deine geänderten Pfade>" in auftrag and "`bugs/`" in auftrag.split("10. ")[1],
       "Brückenprüfung schickt nichts an andere Rechner, Korrekturen nur an der eigenen Brückenseite, Review nur über eigene Pfade")
pruefe(ziel_status(d, "mac")["zustand"] in ("aktuell", "wartet"), "Mac installiert vor der Freigabe nichts Neues")
st, d, _ = motor("mac", "auto")
pruefe(len(sitzungen("mac")) == 1, "zweiter Lauf startet keine doppelte Sitzung")
# Sitzung spielt: Port, Review ok, Tests ok, Push, melden
commit("mac", {"JarvisMac/Sources/A.swift": "// a2 Wetterkarte\n", "JarvisMac/Info.plist": plist("1.0.2")},
       f"JarvisMac: Wetterkarte portiert (1.0.2)\n\nJarvis-Portierung: {w1[:12]}")
st, _, r = motor("mac", "melden", "--plattform", "mac", "--quelle", w1[:12], "--ergebnis", "freigegeben", "--review", "ok", "--tests", "ok")
pruefe(st == "freigegeben", f"Freigabe gemeldet ({st})")
st, d, _ = motor("mac", "auto")
pruefe(installiert("mac") == "1.0.2", f"Mac installiert die freigegebene Portierung 1.0.2 ({st})")
pruefe(len(sitzungen("mac")) == 1, "Portierungs-Commit löst keine neue Sitzung aus (keine Schleife)")
st, d, _ = motor("hp", "auto")
pruefe(not sitzungen("hp"), "HP startet für die Mac-Portierung keine Rückportierung")

# ------------------------------------------------------------------ 2. Handy/Tablet-Änderung auf alle drei Rechner, Power offline
print("2. Handy/Tablet-Änderung → alle drei Rechner, Power-PC ist offline und holt nach")
sh(TMP / "power", "git", "remote", "set-url", "origin", str(TMP / "gibt-es-nicht.git"))
m1 = commit("saat", {"Jarvis/app/src/main/java/de/frank/jarvis/X.kt": "// x2 Einkaufsliste teilen\n"},
            "Jarvis: Einkaufsliste teilen (1.8.950)")
st, d, _ = motor("hp", "auto")
pruefe(len(sitzungen("hp")) == 1, "HP übernimmt die Windows-Portierungsprüfung")
st, d, _ = motor("power", "auto")
pruefe(not sitzungen("power") and installiert("power") == "1.0.2", f"Power-PC offline: keine Sitzung, Stand bleibt ({st})")
st, d, _ = motor("mac", "auto")
pruefe(len(sitzungen("mac")) == 2, "Mac übernimmt die Mac-Portierungsprüfung")
commit("hp", {"JarvisWindows/Sources/A.cs": "// a3 Einkaufsliste teilen\n", "JarvisWindows/JarvisWindows.csproj": csproj("1.0.3")},
       f"JarvisWindows: Einkaufsliste teilen portiert (1.0.3)\n\nJarvis-Portierung: {m1[:12]}")
pruefe(motor("hp", "auto")[1] and installiert("hp") == "1.0.2", "HP installiert nicht vor der Freigabe (Portierung in Arbeit)")
motor("hp", "melden", "--plattform", "windows", "--quelle", m1[:12], "--ergebnis", "freigegeben", "--review", "ok", "--tests", "ok")
commit("mac", {"JarvisMac/Sources/A.swift": "// a3 Einkaufsliste teilen\n", "JarvisMac/Info.plist": plist("1.0.3")},
       f"JarvisMac: Einkaufsliste teilen portiert (1.0.3)\n\nJarvis-Portierung: {m1[:8]}")
motor("mac", "melden", "--plattform", "mac", "--quelle", m1[:12], "--ergebnis", "freigegeben", "--review", "ok", "--tests", "ok")
motor("hp", "auto")
motor("mac", "auto")
pruefe(installiert("hp") == "1.0.3" and installiert("mac") == "1.0.3", "HP und Mac installieren 1.0.3")
sh(TMP / "power", "git", "remote", "set-url", "origin", str(ORIGIN))
st, d, _ = motor("power", "auto")
pruefe(installiert("power") == "1.0.3", f"Power-PC wieder online: holt 1.0.3 nach ({st})")
pruefe(not sitzungen("power"), "Power-PC startet keine doppelte Windows-Sitzung")
hp = ziel_status(d, "hp")
pruefe(hp["installiert"] == "1.0.3" and hp["letzteInstallation"]["ergebnis"] == "installiert", "Status zeigt die HP-Installation auch am Power-PC")

# ------------------------------------------------------------------ 3. bewusst nicht portiert
print("3. Bewusst nicht portierte Änderungen")
n1 = commit("saat", {"Jarvis/app/src/main/res/layout/a.xml": "<a b='1'/>\n", "Jarvis/app/src/main/assets/versionslog.json": "{\"v\":2}\n"},
            "Jarvis: Knopf am Handy größer (1.8.951)")
n2 = commit("saat", {"Jarvis/app/src/main/java/de/frank/jarvis/X.kt": "// x3 Schrittzähler-Sensor\n"},
            "Jarvis: Schrittzähler-Sensor des Handys (1.8.952)")
vorher_hp, vorher_mac = len(sitzungen("hp")), len(sitzungen("mac"))
st, d, _ = motor("hp", "auto")
uebers = ziel_status(d, "hp")["portierung"]["uebersprungen"]
pruefe(any(u["sha"] == n1[:12] and "Android-Ressourcen" in u["grund"] for u in uebers), "rein mobile Ressourcen-Änderung ohne CLI übersprungen, mit Grund")
pruefe(len(sitzungen("hp")) == vorher_hp + 1, "für die Sensor-Änderung startet genau eine Prüfsitzung")
auftrag = sitzungen("hp")[-1].read_text(encoding="utf-8")
pruefe(n2[:12] in auftrag and n1[:12] not in auftrag, "die Sitzung prüft nur die unklare Änderung")
motor("hp", "melden", "--plattform", "windows", "--quelle", n2[:9], "--ergebnis", "uebersprungen", "--grund", "Schrittzähler-Sensor gibt es nur am Handy")
st, d, _ = motor("mac", "auto")
motor("mac", "melden", "--plattform", "mac", "--quelle", n2[:12], "--ergebnis", "uebersprungen", "--grund", "Schrittzähler-Sensor gibt es nur am Handy")
st, d, _ = motor("power", "auto")
for z in ("hp", "power", "mac"):
    p = ziel_status(d, z)["portierung"]
    pruefe(any(u["sha"] == n2[:12] and "nur am Handy" in u["grund"] for u in p["uebersprungen"]), f"{z}: Grund der Nicht-Portierung sichtbar")
pruefe(installiert("hp") == installiert("power") == installiert("mac") == "1.0.3", "keine Installation durch nicht portierte Änderungen")

# ------------------------------------------------------------------ 4. Review/Test rot blockiert die Verteilung
print("4. Fehlgeschlagenes Review blockiert, fehlgeschlagener Test blockiert")
w4 = commit("hp", {"JarvisWindows/Sources/A.cs": "// a4 Kalender\n", "JarvisWindows/JarvisWindows.csproj": csproj("1.0.4")},
            "JarvisWindows: Kalenderansicht (1.0.4)")
motor("mac", "auto")
commit("mac", {"JarvisMac/Sources/A.swift": "// a4 Kalender kaputt\n", "JarvisMac/Info.plist": plist("1.0.4")},
       f"JarvisMac: Kalender portiert (1.0.4)\n\nJarvis-Portierung: {w4[:12]}")
st, _, _ = motor("mac", "melden", "--plattform", "mac", "--quelle", w4[:12], "--ergebnis", "freigegeben", "--review", "fehler", "--tests", "ok",
                 "--grund", "Review: Absturz bei leerem Kalender")
pruefe(st == "blockiert", f"Freigabe mit rotem Review wird zu blockiert ({st})")
st, d, _ = motor("mac", "auto")
pruefe(installiert("mac") == "1.0.3" and st == "blockiert", f"Mac verteilt den blockierten Stand nicht, 1.0.3 bleibt ({st})")
pruefe(ziel_status(d, "mac")["zustand"] == "blockiert", "Karte zeigt den Mac als blockiert")
st, d, _ = motor("power", "auto")
pruefe(installiert("power") == "1.0.4", "Windows-Rechner sind davon nicht betroffen (Power-PC 1.0.4)")
w5 = commit("hp", {"JarvisWindows/Sources/A.cs": "// a5 Notizen\n", "JarvisWindows/JarvisWindows.csproj": csproj("1.0.5")},
            "JarvisWindows: Notizen (1.0.5)")
motor("mac", "auto")
st, _, _ = motor("mac", "melden", "--plattform", "mac", "--quelle", w5[:12], "--ergebnis", "blockiert", "--review", "ok", "--tests", "fehler",
                 "--grund", "Test: Mac-Bau scheitert an fehlender API")
st, d, _ = motor("mac", "auto")
blo = ziel_status(d, "mac")["portierung"]["blockiert"]
pruefe(any(b["sha"] == w5[:12] and "Mac-Bau" in b["grund"] for b in blo), "roter Test: blockiert mit Grund, nichts verteilt")
st, _, r = motor("mac", "melden", "--plattform", "mac", "--quelle", w5[:12], "--ergebnis", "freigegeben", "--review", "ok", "--tests", "ok")
pruefe(st == "fehler", "Freigabe ohne gepushten Portierungs-Commit wird abgelehnt")

# ------------------------------------------------------------------ 5. Installation scheitert → letzte Version bleibt
print("5. Installation scheitert → Wiederherstellung, keine Dauerschleife")
VOR5 = installiert("hp")
(TMP / "sim-hp" / "hp-installfehler").write_text("1")
st, d, _ = motor("hp", "auto")
pruefe(st == "fehlgeschlagen" and installiert("hp") == VOR5, f"HP: Bau scheitert, {VOR5} wiederhergestellt ({st}, {installiert('hp')})")
(TMP / "sim-hp" / "hp-installfehler").unlink()
st, d, _ = motor("hp", "auto")
pruefe(st == "wartet" and installiert("hp") == VOR5, f"HP: dieselbe gescheiterte Version wird nicht alle 30 Minuten neu versucht ({st})")
commit("hp", {"JarvisWindows/Sources/A.cs": "// a6\n", "JarvisWindows/JarvisWindows.csproj": csproj("1.0.6")}, "JarvisWindows: Korrektur (1.0.6)")
(TMP / "sim-hp" / "hp-startfehler").write_text("1")
st, d, _ = motor("hp", "auto")
pruefe(st == "fehlgeschlagen" and installiert("hp") == VOR5, f"HP: neue Fassung startet nicht → {VOR5} wiederhergestellt")
(TMP / "sim-hp" / "hp-startfehler").unlink()

# ------------------------------------------------------------------ 6. Live-Modus wird nicht gestört
print("6. Live-Sprachmodus")
import datetime as dt
commit("hp", {"JarvisWindows/Sources/A.cs": "// a7\n", "JarvisWindows/JarvisWindows.csproj": csproj("1.0.7")}, "JarvisWindows: Korrektur (1.0.7)")
(TMP / "sim-hp" / "hp-live.json").write_text(json.dumps({"zustand": "hoert", "pid": os.getpid(), "zeit": dt.datetime.now().astimezone().isoformat()}))
st, d, _ = motor("hp", "auto")
pruefe(st == "wartet" and installiert("hp") == VOR5, f"HP wartet während Live ({st})")
(TMP / "sim-hp" / "hp-live.json").write_text(json.dumps({"zustand": "aus", "pid": os.getpid(), "zeit": dt.datetime.now().astimezone().isoformat()}))
st, d, _ = motor("hp", "auto")
pruefe(installiert("hp") == "1.0.7", f"HP installiert nach dem Live-Gespräch 1.0.7 ({st})")
(TMP / "sim-hp" / "hp-live.json").write_text(json.dumps({"zustand": "spricht", "pid": os.getpid(), "zeit": dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")}))
commit("hp", {"JarvisWindows/Sources/A.cs": "// a8\n", "JarvisWindows/JarvisWindows.csproj": csproj("1.0.8")}, "JarvisWindows: Korrektur (1.0.8)")
st, d, _ = motor("hp", "auto")
pruefe(st == "wartet" and installiert("hp") == "1.0.7", f"Live-Zeit mit „Z“ (Mac in UTC) wird erkannt ({st})")
(TMP / "sim-hp" / "hp-live.json").unlink()

# ------------------------------------------------------------------ 7. Gleichzeitiger Anspruch zweier Windows-Rechner
print("7. Doppelte Aufträge")
m7 = commit("saat", {"Jarvis/app/src/main/java/de/frank/jarvis/X.kt": "// x7 Vorlesen schneller\n"}, "Jarvis: Vorlesetempo (1.8.953)")
vor_hp, vor_power = len(sitzungen("hp")), len(sitzungen("power"))
prozesse = []
for z in ("hp", "power"):
    env = {**os.environ, "JARVIS_VERTEILUNG_REPO": str(TMP / z), "JARVIS_VERTEILUNG_SIM": str(TMP / f"sim-{z}"),
           "JARVIS_VERTEILUNG_ZIEL": z, "JARVIS_VERTEILUNG_HOST": z, "JARVIS_VERTEILUNG_BASIS": BASIS, "JARVIS_VERTEILUNG_RHYTHMUS_TAGE": "0"}
    prozesse.append(subprocess.Popen([sys.executable, str(MOTOR), "pruefen"], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL))
for p in prozesse:
    p.wait()
neu = (len(sitzungen("hp")) - vor_hp) + (len(sitzungen("power")) - vor_power)
pruefe(neu == 1, f"gleichzeitig geprüft: genau eine Windows-Sitzung ({neu})")

# ------------------------------------------------------------------ 8. Laufsperre
print("8. Laufsperre")
sperre = TMP / "sim-mac" / "zustand" / "mac" / "lauf.lock"
sperre.parent.mkdir(parents=True, exist_ok=True)
sperre.write_text(str(os.getpid()))
st, d, _ = motor("mac", "auto")
pruefe(st == "laeuft_schon" and d.get("ziele"), f"belegte Sperre: Karte bekommt trotzdem den Stand ({st})")
sperre.write_text("999999")
st, d, _ = motor("mac", "auto")
# "fehler"/"?" counted as green before: pid_lebt crashed on the OEM output of tasklist (12.12.2026).
pruefe(st not in ("laeuft_schon", "fehler", "?") and d.get("ziele"), f"Sperre eines toten Prozesses wird sofort frei ({st})")

# ------------------------------------------------------------------ 9. Übergabe einer erhöhten Update-Zentrale
print("9. Übergabe")
uebergabe = sperre.parent / "uebergabe"
env9 = {**os.environ, "JARVIS_VERTEILUNG_REPO": str(TMP / "mac"), "JARVIS_VERTEILUNG_SIM": str(TMP / "sim-mac"),
        "JARVIS_VERTEILUNG_ZIEL": "mac", "JARVIS_VERTEILUNG_HOST": "mac", "PYTHONUTF8": "1", "JARVIS_VERTEILUNG_BASIS": BASIS, "JARVIS_VERTEILUNG_RHYTHMUS_TAGE": "0"}
uebergabe.write_text(json.dumps({"ohne_installation": False, "ohne_sitzung": True}))
r9 = subprocess.run([sys.executable, "-c", "import sys; from pathlib import Path; sys.path.insert(0, sys.argv[1]); import jarvis_verteilung as j; "
                     "j.uebergabe_schreiben(Path(sys.argv[2]), True, True)", str(MOTOR.parent), str(uebergabe)],
                    capture_output=True, text=True, env=env9)
modus = json.loads(uebergabe.read_text()) if uebergabe.exists() else {}
pruefe(r9.returncode == 0 and modus.get("ohne_installation") is False and modus.get("ohne_sitzung") is True,
       f"Prüf-Übergabe direkt nach einer Installations-Übergabe hebt die Installation nicht auf ({modus or r9.stderr[-200:]})")
sperre.write_text(str(os.getpid()))
st, _, _ = motor("mac", "auto", "--ohne-jetzt")
pruefe(st.startswith("laeuft_schon") and uebergabe.exists(), f"belegte Sperre: Übergabe bleibt liegen statt verloren ({st})")
sperre.unlink()
st, d, _ = motor("mac", "auto", "--ohne-jetzt")
pruefe(st not in ("fehler", "?", "laeuft_schon") and not st.startswith("ruht") and not uebergabe.exists(),
       f"freie Sperre: Übergabe wird ausgeführt und verbraucht ({st})")
r9 = subprocess.run([sys.executable, "-c", "import sys; from pathlib import Path; sys.path.insert(0, sys.argv[1]); import jarvis_verteilung as j; "
                     "print(j.uebergabe_schreiben(Path(sys.argv[2]), True, True), j.uebergabe_schreiben(Path(sys.argv[2]), False, True))",
                     str(MOTOR.parent), str(uebergabe)], capture_output=True, text=True, env=env9)
kennungen9 = r9.stdout.split()
motor("mac", "auto", "--ohne-jetzt")
warten9 = ("import sys; sys.path.insert(0, sys.argv[1]); import jarvis_verteilung as j; "
           "print([bool(j.ergebnis_abwarten(k, 3)) for k in sys.argv[2:]], j.ergebnis_abwarten('fremd', 30, ohne_lauf=0))")
r9 = subprocess.run([sys.executable, "-c", warten9, str(MOTOR.parent), *kennungen9], capture_output=True, text=True, env=env9)
pruefe(len(kennungen9) == 2 and r9.stdout.strip() == "[True, True] None",
       f"beide zusammengelegten Übergaben bekommen ihr Ergebnis, eine fremde Kennung nicht ({r9.stdout.strip() or r9.stderr[-200:]})")
st, _, _ = motor("mac", "auto", "--ohne-jetzt")
pruefe(st.startswith("ruht"), f"ohne Übergabe ruht die Aufgabe ({st})")

# ------------------------------------------------------------------ 10. Sitzungsauftrag
print("10. Sitzungsauftrag")
r10 = subprocess.run([sys.executable, "-c", "import sys; sys.path.insert(0, sys.argv[1]); import jarvis_verteilung as j; "
                      "print(j.auftrag_text('windows', [{'sha': 'a' * 40, 'titel': 'x', 'dateien': ['Jarvis/a.kt'], 'relevant': ['Jarvis/a.kt'], 'quellen': ['handy']}], 'power'))",
                      str(MOTOR.parent)], capture_output=True, text=True, encoding="utf-8", errors="replace", env=env9)
auftrag = r10.stdout
pruefe("BatchMode=yes" in auftrag and "ConnectTimeout=" in auftrag, f"ssh kann nicht an einer Passwortfrage hängen ({r10.stderr[-200:]})")
pruefe("--worktree -- JarvisWindows" not in auftrag and "reset --keep" in auftrag,
       "Verwerfen nimmt nur eigene Dateien zurück, nie den ganzen Ordner samt fremder Arbeit")

# ------------------------------------------------------------------ 11. Sitzung stirbt zwischen Push und melden
print("11. Port auf main ohne Freigabe")
m11 = commit("saat", {"Jarvis/app/src/main/java/de/frank/jarvis/X.kt": "// x11 Notiz vorlesen\n"}, "Jarvis: Notiz vorlesen (1.8.960)")
ABGELAUFEN = {"JARVIS_VERTEILUNG_REPO": str(TMP / "mac"), "JARVIS_VERTEILUNG_SIM": str(TMP / "sim-mac"), "JARVIS_VERTEILUNG_ZIEL": "mac",
              "JARVIS_VERTEILUNG_HOST": "mac", "PYTHONUTF8": "1", "JARVIS_VERTEILUNG_BASIS": BASIS, "JARVIS_VERTEILUNG_RHYTHMUS_TAGE": "0"}
p11a = commit("mac", {"JarvisMac/Sources/A.swift": "// a11 Notiz vorlesen\n", "JarvisMac/Info.plist": plist("1.0.11")},
       f"JarvisMac: Notiz vorlesen portiert (1.0.11)\n\nJarvis-Portierung: {m11[:12]}")
p11b = commit("mac", {"JarvisMac/Sources/B.swift": "// b11 Review-Korrektur\n"}, f"JarvisMac: Korrektur\n\nJarvis-Portierung: {m11[:12]}")
alt11 = (dt.datetime.now().astimezone() - dt.timedelta(hours=25)).isoformat(timespec="seconds")
commit("mac", {f"Werkzeuge/jarvis-verteilung/daten/mac/{m11[:12]}.json": json.dumps({"quelle": m11, "plattform": "mac", "status": "in_arbeit",
                                                                                      "host": "mac", "zeit": alt11, "versuch": 1})}, "Buch: verfallener Anspruch")
# Frühere Prüfsitzungen dieses Tests schließen: Solange eine läuft, startet zu Recht keine zweite.
for e in ziel_status(motor("mac", "status")[1], "mac")["portierung"]["in_arbeit"]:
    if e["sha"] != m11[:12]:
        motor("mac", "melden", "--plattform", "mac", "--quelle", e["sha"], "--ergebnis", "uebersprungen", "--grund", "Test")
vorher11 = len(sitzungen("mac"))
st, d, _ = motor("mac", "auto")
neu11 = sitzungen("mac")[vorher11:]
alle11 = "".join(p.read_text(encoding="utf-8") for p in sitzungen("mac"))
pruefe(p11a[:12] in alle11 and p11b[:12] in alle11, "die Freigabe-Sitzung bekommt alle Port-Commits genannt, nicht nur den letzten")
pruefe("NUR FREIGABE" in alle11 and m11[:12] in alle11, f"verfallener Anspruch mit fertigem Port bekommt eine Freigabe-Sitzung statt ewiger Sperre ({len(neu11)} neu, {st})")
r11 = subprocess.run([sys.executable, "-c", "import sys; sys.path.insert(0, sys.argv[1]); import jarvis_verteilung as j; "
                      "alt, neu = sys.argv[2], j.jetzt(); c = {'schonPortiert': True, 'portCommits': [{'zeit': neu}]}; "
                      "print(j.freigabe_haengt(c, None), j.freigabe_haengt({**c, 'portCommits': [{'zeit': alt}]}, None), "
                      "j.freigabe_haengt(c, {'status': 'in_arbeit', 'zeit': neu}), j.freigabe_haengt(c, {'status': 'freigegeben', 'zeit': alt}), "
                      "j.freigabe_haengt({'schonPortiert': False}, None))", str(MOTOR.parent), alt11],
                     capture_output=True, text=True, env={**os.environ, **ABGELAUFEN})
pruefe(r11.stdout.split() == ["False", "True", "False", "False", "False"], f"nur verfallene oder alte Ports ohne Meldung hängen ({r11.stdout.strip() or r11.stderr[-200:]})")

# ------------------------------------------------------------------ 12. Push läuft in die Zeitüberschreitung, kommt aber an
print("12. Push kam trotz Zeitüberschreitung an, Holen scheitert direkt danach")
r12 = subprocess.run([sys.executable, "-c", """
import subprocess, sys
sys.path.insert(0, sys.argv[1])
import jarvis_verteilung as j
echt, holen, n = subprocess.run, j.holen, []
def run(args, **k):
    r = echt(args, **k)
    if "push" in args and not n:
        n.append("push")
        raise subprocess.TimeoutExpired(args, 1)
    return r
def h(zeit=180):
    if n == ["push"]:
        n.append("offline")
        return False
    return holen(zeit)
j.subprocess.run, j.holen, j.time.sleep = run, h, lambda s: None
def frei(b):
    return ("mac/test12.json" not in b, "schon vergeben")
print(j.buch_schreiben({"mac/test12.json": {"status": "uebersprungen", "grund": "Test"}}, "Test 12", frei), n)
""", str(MOTOR.parent)], capture_output=True, text=True, env={**os.environ, **ABGELAUFEN})
r12b = subprocess.run([sys.executable, "-c", """
import argparse, sys
sys.path.insert(0, sys.argv[1])
import jarvis_verteilung as j
j.BEGINN -= 3600  # so lange wartete der Prozess schon auf die Laufsperre
print(j.buch_schreiben({"mac/x.json": None}, "x", lambda b: (False, "bis hier"), j.ANSPRUCH_SPAETESTENS)[1])
gesehen = []
j.portierung = lambda *a, **k: gesehen.append(j.time.monotonic() - j.BEGINN) or []
sperre = j.lauf_sperre()
j.auto_lauf(argparse.Namespace(ohne_sitzung=False, ohne_installation=True, json=False), "mac", sperre)
print("frisch" if gesehen and gesehen[0] < 60 else gesehen)
""", str(MOTOR.parent)], capture_output=True, text=True, env={**os.environ, **ABGELAUFEN})
pruefe("zu lange" in r12b.stdout and "frisch" in r12b.stdout, f"Frist für Ansprüche zählt je Lauf, nicht ab dem Warten auf die Sperre ({r12b.stderr[-200:]})")
pruefe("(True, 'ok')" in r12.stdout and "offline" in r12.stdout, f"eigener Anspruch wird erkannt statt für fremd gehalten ({r12.stdout.strip() or r12.stderr[-300:]})")

# ------------------------------------------------------------------ 13. Wöchentlicher Rhythmus
print("13. Portierungssitzung nur alle 7 Tage, manuell sofort")
_, d13, _ = motor("mac", "status")
for e in ziel_status(d13, "mac")["portierung"]["in_arbeit"]:  # laufende Sitzungen der früheren Tests abschließen
    motor("mac", "melden", "--plattform", "mac", "--quelle", e["sha"], "--ergebnis", "uebersprungen", "--grund", "Test 13")
RHYTHMUS = "7"
vorher13 = len(sitzungen("mac"))
commit("hp", {"Jarvis/app/src/main/java/de/frank/jarvis/X.kt": "// rhythmus 1\n"}, "Jarvis: Rhythmus-Test 1")
_, _, r13 = motor("mac", "pruefen")
pruefe(len(sitzungen("mac")) == vorher13 and "wöchentliche Portierungsprüfung" in r13.stdout,
       f"neuer Commit startet keine Sitzung, solange die letzte jünger als 7 Tage ist ({r13.stdout.strip()[-300:]})")
commit("hp", {"Jarvis/app/src/main/java/de/frank/jarvis/X.kt": "// rhythmus 2\n"}, "Jarvis: Rhythmus-Test 2")
_, _, r13b = motor("mac", "pruefen", "--manuell")
neu13 = sitzungen("mac")[vorher13:]
pruefe(len(neu13) == 1, f"manueller Start startet sofort genau eine Sitzung ({r13b.stdout.strip()[-300:]})")
if neu13:
    a13 = neu13[0].read_text(encoding="utf-8")
    pruefe("Rhythmus-Test 1" in a13 and "Rhythmus-Test 2" in a13, "die Sitzung prüft alle gesammelten Commits gemeinsam")
RHYTHMUS = "0"


def innen(ziel, code, *args, rhythmus="0"):
    """Python-Code im Prozess der Verteilung (j = Modul), für Wege, die es in der Simulation sonst nicht gibt."""
    env = {**os.environ, "JARVIS_VERTEILUNG_REPO": str(TMP / ziel), "JARVIS_VERTEILUNG_SIM": str(TMP / f"sim-{ziel}"), "JARVIS_VERTEILUNG_ZIEL": ziel,
           "JARVIS_VERTEILUNG_HOST": ziel, "PYTHONUTF8": "1", "JARVIS_VERTEILUNG_BASIS": BASIS, "JARVIS_VERTEILUNG_RHYTHMUS_TAGE": rhythmus}
    return subprocess.run([sys.executable, "-c", "import json, sys; sys.path.insert(0, sys.argv[1]); import jarvis_verteilung as j\n" + code, str(MOTOR.parent), *args],
                          capture_output=True, text=True, encoding="utf-8", errors="replace", env=env)


def buch(plattform):
    """Alle Einträge einer Plattform auf origin/main."""
    sh(TMP / "saat", "git", "fetch", "--quiet", "origin")
    ordner = f"Werkzeuge/jarvis-verteilung/daten/{plattform}/"
    namen = sh(TMP / "saat", "git", "ls-tree", "-r", "--name-only", "origin/main", "--", ordner).splitlines()
    roh = {n: subprocess.run(["git", "show", f"origin/main:{n}"], cwd=TMP / "saat", capture_output=True).stdout.decode("utf-8") for n in namen}
    return {n[len(ordner):-5]: json.loads(v) for n, v in roh.items()}


def abschliessen(ziel, plattform):
    """Laufende Prüfsitzungen früherer Tests schließen: Solange eine läuft, startet zu Recht keine zweite."""
    offen = [s for s, e in buch(plattform).items() if e.get("status") == "in_arbeit"]
    if offen:
        motor(ziel, "melden", "--plattform", plattform, "--quelle", ",".join(offen), "--ergebnis", "uebersprungen", "--grund", "Test", "--trotzdem")
        if any(e.get("status") == "in_arbeit" for e in buch(plattform).values()):  # Fassung ohne --trotzdem
            motor(ziel, "melden", "--plattform", plattform, "--quelle", ",".join(offen), "--ergebnis", "uebersprungen", "--grund", "Test")


def buch_setzen(eintraege, nachricht):
    """Einträge (Pfad unter daten/ → Inhalt oder None) von Hand ins Buch schreiben."""
    repo = TMP / "saat"
    sh(repo, "git", "pull", "--quiet", "--rebase", "origin", "main")
    for rel, inhalt in eintraege.items():
        p = repo / "Werkzeuge/jarvis-verteilung/daten" / rel
        if inhalt is None:
            p.unlink(missing_ok=True)
        else:
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text(json.dumps(inhalt), encoding="utf-8")
    sh(repo, "git", "add", "-A")
    sh(repo, "git", "commit", "--quiet", "-m", nachricht)
    sh(repo, "git", "push", "--quiet", "origin", "HEAD:main")


KT = "Jarvis/app/src/main/java/de/frank/jarvis/X.kt"

# ------------------------------------------------------------------ 14. Auftrag länger als eine Windows-Befehlszeile
print("14. Sehr langer Wochenauftrag")
abschliessen("mac", "mac")
saat14 = TMP / "saat"
sh(saat14, "git", "pull", "--quiet", "--rebase", "origin", "main")
sh(saat14, "git", "config", "core.longpaths", "true")
kennungen14 = []
for i in range(30):
    schreibe(saat14, {f"Jarvis/app/src/main/java/de/frank/jarvis/langer_ordnername_fuer_den_test/Datei{n}.kt": f"// {i}\n" for n in range(20)})
    sh(saat14, "git", "add", "-A")
    sh(saat14, "git", "commit", "--quiet", "-m", f"Jarvis: Sammeltest {i} " + "mit langem Titel " * 12)
    kennungen14.append(sh(saat14, "git", "rev-parse", "HEAD")[:12])
sh(saat14, "git", "push", "--quiet", "origin", "HEAD:main")
vorher14 = len(sitzungen("mac"))
motor("mac", "pruefen")
start14 = [p.read_text(encoding="utf-8") for p in sitzungen("mac")[vorher14:]]
voll14 = max((TMP / "sim-mac" / "zustand" / "mac" / "auftraege").glob("*.md"), key=lambda p: p.stat().st_size)
pruefe(len(start14) == 1 and len(start14[0]) < 28000 and voll14.name in start14[0] and "REVIEW: Ja, Standard" in start14[0],
       f"die erste Nachricht passt in eine Befehlszeile und nennt die Auftragsdatei ({[len(s) for s in start14]} Zeichen)")
pruefe(all(k in voll14.read_text(encoding="utf-8") for k in kennungen14), "die Auftragsdatei enthält alle gesammelten Commits")

# ------------------------------------------------------------------ 15. Offline ist nicht „aktuell“
print("15. Offline")
sh(TMP / "mac", "git", "remote", "set-url", "origin", str(TMP / "gibt-es-nicht.git"))
_, d15, _ = motor("mac", "status")
verlauf15 = (TMP / "sim-mac" / "zustand" / "mac" / "verlauf.log").read_text(encoding="utf-8").splitlines()[-1]
sh(TMP / "mac", "git", "remote", "set-url", "origin", str(ORIGIN))
_, d15b, _ = motor("mac", "status")
pruefe(d15.get("online") is False and "offline" in d15.get("text", "") and d15b.get("online") is True and "offline" not in d15b.get("text", ""),
       f"Status sagt, ob der Stand frisch geholt wurde ({d15.get('online')}, {d15b.get('online')})")
pruefe("fetch" in verlauf15 and "Exit 128" in verlauf15, f"Protokoll nennt Exit-Code und Ursache in einer Zeile ({verlauf15[-160:]})")
pruefe(d15b.get("text", "").startswith("Mac (dieser Rechner): "), "die Karte nennt den eigenen Rechner zuerst")
r15 = innen("mac", """
def weg(*a, **k): raise OSError("kein Netz")
j.git = lambda *a, **k: "remote.origin.url https://github.com/x/y.git"
j.socket.create_connection = weg
echt = j.lauf
print(j.holen(schnell=True), j.github_erreichbar())
j.git = lambda *a, **k: "remote.origin.url https://github.com/x/y.git\\nhttp.proxy http://p:1"
print(j.github_erreichbar())
""")
pruefe(r15.stdout.split() == ["False", "False", "True"], f"ohne Netz gibt das Prüfen sofort auf, hinter einem Proxy nicht ({r15.stdout.strip() or r15.stderr[-200:]})")

# ------------------------------------------------------------------ 16. Eine Reparatur verschiebt die Wochenprüfung nicht
print("16. Reparatur ohne Rhythmus-Merker")
abschliessen("mac", "mac")
m16 = commit("saat", {KT: "// x16\n"}, "Jarvis: Merker (1.8.970)")
commit("mac", {"JarvisMac/Sources/A.swift": "// a16\n", "JarvisMac/Info.plist": plist("1.0.16")}, f"JarvisMac: Merker portiert (1.0.16)\n\nJarvis-Portierung: {m16[:12]}")
buch_setzen({f"mac/{m16[:12]}.json": {"quelle": m16, "plattform": "mac", "status": "in_arbeit", "host": "mac", "ziel": "mac", "zeit": alt11, "versuch": 1},
             "rhythmus/mac.json": None}, "Buch: verfallener Anspruch, kein Merker")
seit16 = innen("mac", "j.holen(); print(j.letzte_sitzung('mac', j.buch_lesen()))").stdout.strip()
vorher16 = len(sitzungen("mac"))
RHYTHMUS = "7"
motor("mac", "pruefen")
RHYTHMUS = "0"
a16 = "".join(p.read_text(encoding="utf-8") for p in sitzungen("mac")[vorher16:])
pruefe("NUR FREIGABE" in a16 and m16[:12] in a16, "der hängende Port bekommt sofort seine Freigabe-Sitzung")
pruefe(buch("rhythmus").get("mac", {}).get("zeit") == seit16 != "None", f"die Reparatur hält den bisherigen Wochentakt fest ({seit16}, {buch('rhythmus').get('mac')})")
kopf16, schritt16 = a16.split("\n\n", 1)[0], a16.split("\n6. ")[-1].split("\n7. ")[0]
pruefe("außer bei NUR FREIGABE" in kopf16 and "bei NUR FREIGABE immer" in schritt16 and "Dateien der genannten Port-Commits" in schritt16
       and "vor den Schritten 4 und 5" in a16, "Kopf und Schritt 6 verlangen das Review auch bei NUR FREIGABE, und zwar zuerst")

# ------------------------------------------------------------------ 17. Von selbst blockiert: nur ein bewusster Start versucht es erneut
print("17. Manuell starten nach zwei abgebrochenen Sitzungen")
abschliessen("mac", "mac")
m17, n17 = (commit("saat", {KT: f"// x17{x}\n"}, f"Jarvis: Zweimal abgebrochen {x} (1.8.97{x})") for x in (1, 2))
buch_setzen({f"mac/{m17[:12]}.json": {"quelle": m17, "plattform": "mac", "status": "in_arbeit", "host": "mac", "ziel": "mac", "zeit": alt11, "versuch": 2},
             f"mac/{n17[:12]}.json": {"quelle": n17, "plattform": "mac", "status": "blockiert", "host": "mac", "zeit": alt11, "grund": "Test rot"}}, "Buch: zweiter Anspruch verfallen")
vorher17 = len(sitzungen("mac"))
RHYTHMUS = "7"
motor("mac", "pruefen")
pruefe(buch("mac")[m17[:12]]["status"] == "blockiert" and len(sitzungen("mac")) == vorher17, "nach zwei Versuchen blockiert, ohne neue Sitzung")
motor("mac", "pruefen", "--manuell")
RHYTHMUS = "0"
a17 = "".join(p.read_text(encoding="utf-8") for p in sitzungen("mac")[vorher17:])
pruefe(m17[:12] in a17 and buch("mac")[m17[:12]]["status"] == "in_arbeit", "„Manuell starten“ versucht es erneut")
pruefe(n17[:12] not in a17 and buch("mac")[n17[:12]]["status"] == "blockiert", "was eine Sitzung selbst blockiert hat, bleibt blockiert")

# ------------------------------------------------------------------ 18. Direkt installierte Version steht im Buch
print("18. Stand im Buch")
(TMP / "sim-power" / "power-installiert.txt").write_text("9.9.9")
motor("power", "pruefen")
_, d18, _ = motor("hp", "status")
pruefe(ziel_status(d18, "power")["installiert"] == "9.9.9", f"andere Rechner sehen die wirklich installierte Version ({ziel_status(d18, 'power')['installiert']})")

# ------------------------------------------------------------------ 19. melden achtet auf den Eigentümer
print("19. Meldung für die Sitzung eines anderen Rechners")
abschliessen("hp", "windows")
m19 = commit("saat", {KT: "// x19\n"}, "Jarvis: Eigentümer (1.8.980)")
motor("hp", "pruefen")
pruefe(buch("windows")[m19[:12]]["ziel"] == "hp", "HP hat den Anspruch")
st, _, r19 = motor("power", "melden", "--plattform", "windows", "--quelle", m19[:12], "--ergebnis", "uebersprungen", "--grund", "fremd")
pruefe(st == "fehler" and buch("windows")[m19[:12]]["status"] == "in_arbeit", f"Power-PC überschreibt die laufende Sitzung des HP nicht ({st})")
commit("hp", {"JarvisWindows/Sources/A.cs": "// a19\n", "JarvisWindows/JarvisWindows.csproj": csproj("1.0.19")}, f"JarvisWindows: Eigentümer (1.0.19)\n\nJarvis-Portierung: {m19[:12]}")
abschliessen_ok = motor("hp", "melden", "--plattform", "windows", "--quelle", m19[:12], "--ergebnis", "freigegeben", "--review", "ok", "--tests", "ok")[0]
st, _, _ = motor("power", "melden", "--plattform", "windows", "--quelle", m19[:12], "--ergebnis", "blockiert", "--grund", "spät")
pruefe(abschliessen_ok == "freigegeben" and buch("windows")[m19[:12]]["status"] == "freigegeben", f"eine verspätete Meldung nimmt keine Freigabe zurück ({st})")

# ------------------------------------------------------------------ 20. Erhöhte Zentrale: Übergabe nur, wenn es etwas zu tun gibt
print("20. Bedarfsprüfung vor der Übergabe")
abschliessen("mac", "mac")
RHYTHMUS = "7"
motor("mac", "pruefen")  # verbucht alles, was der Lauf selbst verbuchen kann
RHYTHMUS = "0"
commit("saat", {KT: "// x20\n"}, "Jarvis: gesammelt (1.8.981)")
erhoeht20 = """
rufe, echt = [], j.subprocess.run
def run(b, **k):
    if b[0] == "schtasks":
        rufe.append(b[1]); return j.subprocess.CompletedProcess(b, 1, "", "Test")
    return echt(b, **k)
j.subprocess.run, j.ist_erhoeht = run, lambda: True
sys.argv = ["x", *sys.argv[2:]]
j.main()
print("RUFE", rufe)
"""
r20 = innen("mac", erhoeht20, "pruefen", rhythmus="7")
pruefe("RUFE []" in r20.stdout and "STATUS=geprueft" in r20.stdout and "wöchentliche" in r20.stdout, f"nur Gesammeltes: Stand sofort, keine Übergabe ({r20.stdout[-120:] or r20.stderr[-300:]})")
r20 = innen("mac", erhoeht20, "pruefen", "--manuell", rhythmus="7")
pruefe("RUFE ['/Run']" in r20.stdout, f"mit Bedarf wird übergeben wie bisher ({r20.stdout[-120:] or r20.stderr[-300:]})")
r20 = innen("mac", erhoeht20, "installieren", rhythmus="7")
pruefe("RUFE ['/Run']" in r20.stdout, "eine Installation wird immer übergeben")

# ------------------------------------------------------------------ 21. Ein Push für Verbuchen und Anspruch
print("21. Buch-Pushes")
abschliessen("mac", "mac")
commit("saat", {"Jarvis/app/src/main/assets/versionslog.json": "{\"v\":21}\n"}, "Jarvis: nur Log (1.8.982)")
m21 = commit("saat", {KT: "// x21\n"}, "Jarvis: Push sparen (1.8.983)")
motor("mac", "pruefen")
sh(TMP / "saat", "git", "fetch", "--quiet", "origin")
neu21 = sh(TMP / "saat", "git", "log", "--format=%s", f"{m21}..origin/main").splitlines()
pruefe(len(neu21) == 1 and buch("mac")[m21[:12]]["status"] == "in_arbeit", f"Verbuchen und Anspruch gehen in einem Push hinaus ({neu21})")

# ------------------------------------------------------------------ 22. Übergabe im Moment des Lesens
print("22. Übergabe, während die vorige gelesen wird")
r22 = innen("mac", """
datei, echt, dran, gesehen = j.zustand_ordner() / "uebergabe", j.uebergabe_lesen, [], []
eins = j.uebergabe_schreiben(datei, True, True)
def lesen(d, frist):
    r = echt(d, frist)
    if frist == 3 * 3600 and not dran:
        dran.append(j.uebergabe_schreiben(datei, True, True))
    return r
def lauf(args, ziel, sperre, kennungen):
    gesehen.extend(kennungen); sperre.unlink(); return 0
j.uebergabe_lesen, j.auto_lauf = lesen, lauf
sys.argv = ["x", "auto"]
j.main()
print(eins in gesehen, dran[0] in gesehen)
""")
pruefe(r22.stdout.strip().endswith("True True"), f"keine der beiden Übergaben geht verloren ({r22.stdout.strip()[-60:] or r22.stderr[-300:]})")

# ------------------------------------------------------------------ 23. Trailer mit Zusatz, Auftrag mit Gegenstück
print("23. Trailer und Hinweise im Auftrag")
m23 = commit("saat", {KT: "// x23\n"}, "Jarvis: Wetterkarte zeigt stündliche Regenmenge (1.8.984)")
commit("mac", {"JarvisMac/Sources/A.swift": "// a23\n"}, f"JarvisMac: Zusatz\n\nJarvis-Portierung: {m23[:8]} (Handy 1.8.984, Windows 1.0.20)")
r23 = innen("mac", "j.holen(); print(j.commits()[-1]['portiert'], j.trailer_quellen(' gleicher Auftrag wie Handy') if hasattr(j, 'trailer_quellen') else '')")
pruefe(r23.stdout.strip() == f"['{m23[:12]}'] ['gleicher Auftrag wie Handy']", f"Zusätze in Klammern stören nicht, reiner Text bleibt als Sperrgrund ({r23.stdout.strip() or r23.stderr[-200:]})")
commit("hp", {"JarvisWindows/Sources/A.cs": "// a23\n", "JarvisWindows/JarvisWindows.csproj": csproj("1.0.23")}, "JarvisWindows: Wetterkarte zeigt stündliche Regenmenge (1.0.23)")
r23 = innen("hp", "j.holen(); a = j.commits(); c = [x for x in j.kandidaten('windows', a) if x['sha'] == sys.argv[2]]; print(j.auftrag_text('windows', c, 'hp', a))", m23)
pruefe("Vermutlich schon vorhanden" in r23.stdout and "(1.0.23)" in r23.stdout and "--quelle <sha>[,<sha>] --ergebnis uebersprungen" in r23.stdout,
       f"der Auftrag nennt das vermutete Gegenstück und erlaubt Sammelmeldungen ({r23.stderr[-200:]})")

# ------------------------------------------------------------------ 24. Aufgabe nur neu schreiben, wenn sie abweicht
print("24. Einrichten")
r24 = innen("mac", r"""
xml = ("<Task><Principals><Principal><LogonType>InteractiveToken</LogonType></Principal></Principals><Settings><DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries>"
       "<StopIfGoingOnBatteries>false</StopIfGoingOnBatteries><ExecutionTimeLimit>PT3H</ExecutionTimeLimit><MultipleInstancesPolicy>Queue</MultipleInstancesPolicy>"
       "<Priority>4</Priority></Settings><Triggers /><Actions><Exec><Command>C:\\py\\pythonw.exe</Command><Arguments>\"C:\\v &amp; w\\j.py\" auto</Arguments></Exec></Actions></Task>")
def probe(text, anmeldung=1):
    def run(b, **k):
        return j.subprocess.CompletedProcess(b, anmeldung if b[3].endswith("Anmeldung") else 0, text, "")
    j.subprocess.run = run
    return j.aufgabe_passt("C:\\py\\pythonw.exe", "C:\\v & w\\j.py")
print(probe(xml), probe(xml.replace(">4<", ">7<")), probe(xml.replace(">Queue<", ">IgnoreNew<")), probe(xml.replace("<Triggers />", "<Triggers><LogonTrigger /></Triggers>")),
      probe(xml.replace("w\\j.py", "alt\\j.py")), probe(xml, anmeldung=0))
""")
pruefe(r24.stdout.split() == ["True"] + ["False"] * 5, f"nur eine genau passende Aufgabe bleibt unberührt ({r24.stdout.strip() or r24.stderr[-300:]})")

# ------------------------------------------------------------------ 25. Protokoll
print("25. Protokoll")
r25 = innen("mac", """
datei = j.zustand_ordner() / "verlauf.log"
datei.write_text("alte Zeile äöü\\n" * 80000, encoding="utf-8")
j.log("neueste\\nmit Umbruch")
text = datei.read_text(encoding="utf-8")
print(datei.stat().st_size < 1_000_000, text.startswith("alte Zeile"), text.splitlines()[-1].endswith("neueste | mit Umbruch"))
j.LANGSAM_SEKUNDEN = 0
j.git("rev-parse", "gibt-es-nicht", pruefen=False)
j.launcher_starten = lambda d, n: (False, "OpenLauncher-Code 1")
print(all(w in datei.read_text(encoding="utf-8") for w in ("dauerte", "git rev-parse gibt-es-nicht fehlgeschlagen: Exit 128: fatal")))
""")
pruefe(r25.stdout.split() == ["True"] * 4, f"höchstens 1 MB, jede Meldung eine Zeile, Fehlschläge mit Exit-Code, Ursache und Dauer ({r25.stdout.strip() or r25.stderr[-300:]})")

print()
if FEHLER:
    print(f"{len(FEHLER)} FEHLER – Testordner bleibt: {TMP}")
    sys.exit(1)
print("Alle Prüfungen grün.")
shutil.rmtree(TMP, ignore_errors=True)
