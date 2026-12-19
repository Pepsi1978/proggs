"""Nachträge für Codex-CLI-Sitzungen von Jarvis-Aufträgen (GPT-6.3 Astra, Sol 6.2 …), am Mac und unter Windows.

Codex hat in den Sitzungen des OpenLaunchers keine Hooks (eigenes Codex-Zuhause): Ohne diesen Warter holte niemand die
Nachträge beim Relay ab, sie blieben dort „eingereiht“, egal wie lange die Sitzung noch offen war (NN3JS2, NC4CCA,
NG6LQW am 19.12.2026). Die Brücke (jarvis_pc_bruecke.py, jarvis-pc-bruecke.ps1) startet dafür den Wächter.

  waechter  Läuft einmal je Rechner (Dateisperre), solange die Brücke ihn neu anstößt. Findet alle Codex-Prozesse mit
            „AUFTRAG-ID: <Nummer>“ in der Startnachricht (Mac zusätzlich JARVIS_AUFTRAG_ID im Prozess) und startet je Sitzung
            einen Warter. Ist eine Sitzung beendet, meldet er jeden noch beim Relay liegenden Nachtrag als nicht zustellbar
            (sieben Tage lang, ohne neue Sitzung). Neue Fassung dieser Datei: endet, die Brücke startet ihn neu.
  warter    Je Codex-Prozess einer: wartet am Relay (Long-Polling nur, solange der Prozess lebt), legt den Nachtrag samt
            Anhängen als Datei ab und tippt eine einzeilige Eingabe in die Sitzung (Mac: AppleScript „do script“ in den
            Terminal-Tab mit dem tty des Prozesses, Windows: Tastenereignisse in dessen Konsole). Quittiert wird erst, wenn die
            Zeile als Eingabe im Codex-Protokoll (rollout-*.jsonl) steht; vorher und vor jedem neuen Versuch wird dort
            nachgesehen, damit nichts doppelt hineingeht. Kommt sie nicht an, sagt er Jarvis das mit Grund (problem_ids).
  beendet <NUMMER>  Merkt eine Codex-Sitzung von Hand als beendet (für Sitzungen, die vor diesem Warter endeten).
Protokoll: hook.log der Brücke (wie jarvis_hook.py).
"""
from __future__ import annotations

import json
import os
import re
import subprocess
import sys
import time
from pathlib import Path

HIER = Path(__file__).resolve().parent
os.environ["JARVIS_CLI"] = "codex"   # vor dem Import: Meldungen ohne Rechner, Rahmen ohne AskUserQuestion
sys.path.insert(0, str(HIER))
import jarvis_hook as H  # noqa: E402
import jarvis_anhaenge  # noqa: E402

NUMMER = re.compile(r"AUFTRAG-ID:?\s*([A-Z0-9]{5,20})\b")
HALTEN_S = 7 * 86400          # so lange gilt eine beendete Sitzung (wie NACHTRAG_HALTEN_S im Relay)
BELEG_S = 30                  # so lange muss die Eingabe spätestens im Protokoll stehen, wenn Codex nichts tut
BELEG_ARBEIT_S = 20 * 60      # arbeitet Codex gerade, nimmt es die Eingabe erst nach dem laufenden Schritt
WINDOWS = os.name == "nt"


def codex_zuhause() -> list[Path]:
    if WINDOWS:
        basis = Path(os.environ.get("LOCALAPPDATA", str(Path.home()))) / "OpenLauncher" / "codex-home"
    else:
        basis = Path.home() / "Library" / "Application Support" / "OpenLauncher" / "codex-home"
    return [basis, Path(os.environ.get("CODEX_HOME") or (Path.home() / ".codex"))]


def sitzung_datei(nummer: str) -> Path:
    return H.ORDNER / f"codex-{nummer}.json"


def lies(pfad: Path) -> dict:
    try:
        return json.loads(pfad.read_text(encoding="utf-8"))
    except Exception:
        return {}


def schreib_json(pfad: Path, daten: dict) -> None:
    H.ORDNER.mkdir(parents=True, exist_ok=True)
    teil = pfad.with_name(pfad.name + f".{os.getpid()}.tmp")
    teil.write_text(json.dumps(daten, ensure_ascii=False), encoding="utf-8")
    os.replace(teil, pfad)


# ---------------------------------------------------------------- Codex-Prozesse finden

def finde_codex() -> dict[str, tuple[int, str]]:
    """Auftragsnummer -> (PID, tty) aller laufenden Codex-Sitzungen von Jarvis-Aufträgen (tty unter Windows leer)."""
    gefunden: dict[str, tuple[int, str]] = {}
    if WINDOWS:
        befehl = ("Get-CimInstance Win32_Process -Filter \"Name='codex.exe'\" | ForEach-Object { \"$($_.ProcessId)`t$($_.CommandLine)\" }")
        try:
            aus = subprocess.run(["powershell", "-NoProfile", "-Command", befehl], capture_output=True, text=True, timeout=30,
                                 encoding="utf-8", errors="replace", creationflags=0x08000000).stdout
        except Exception:
            return gefunden
        for zeile in aus.splitlines():
            pid, _, args = zeile.partition("\t")
            treffer = NUMMER.search(args)
            if treffer and pid.strip().isdigit():
                # Der npm-Start reicht die Startnachricht an das eigentliche Programm durch: der jüngste Prozess je Auftrag.
                alt = gefunden.get(treffer.group(1))
                if not alt or int(pid) > alt[0]:
                    gefunden[treffer.group(1)] = (int(pid), "")
        return gefunden
    try:
        aus = subprocess.run(["ps", "-E", "-ww", "-axo", "pid=,tty=,command="], capture_output=True, text=True, timeout=15,
                             errors="replace").stdout
    except Exception:
        return gefunden
    for zeile in aus.splitlines():
        teile = zeile.split(None, 3)
        if len(teile) < 4 or Path(teile[2]).name != "codex" or teile[1] in ("??", "?"):
            continue
        env = re.search(r"\bJARVIS_AUFTRAG_ID=([A-Z0-9]{5,20})\b", teile[3])
        # Nur der Codex, der für genau diesen Auftrag gestartet wurde: Ein später im selben Tab von Hand gestarteter erbt
        # JARVIS_AUFTRAG_ID, hat den Auftrag aber nicht als Startnachricht.
        if env and f"AUFTRAG-ID: {env.group(1)}" in teile[3]:
            gefunden[env.group(1)] = (int(teile[0]), "/dev/" + teile[1])
    return gefunden


def codex_vorn(pid: int, tty: str) -> bool:
    """Läuft Codex noch im Vordergrund seines Terminals? Sonst landete die Eingabe samt Enter in der Shell."""
    if WINDOWS:
        return H.lebt(pid)
    try:
        stat = subprocess.run(["ps", "-o", "stat=,tty=", "-p", str(pid)], capture_output=True, text=True, timeout=5).stdout.split()
    except Exception:
        return False
    return len(stat) == 2 and "+" in stat[0] and "/dev/" + stat[1] == tty


def finde_rollout(pid: int) -> Path | None:
    """Das Protokoll dieser Sitzung: am Mac die Datei, die der Prozess offen hält, sonst die jüngste mit diesem Auftrag."""
    if not WINDOWS:
        try:
            aus = subprocess.run(["lsof", "-p", str(pid), "-Fn"], capture_output=True, text=True, timeout=10).stdout
            for zeile in aus.splitlines():
                if zeile.startswith("n") and "/rollout-" in zeile and zeile.endswith(".jsonl"):
                    return Path(zeile[1:])
        except Exception:
            pass
    marke = f"AUFTRAG-ID: {H.AUFTRAG}".encode()
    kandidaten = []
    grenze = time.time() - 14 * 86400
    for basis in codex_zuhause():
        for datei in (basis / "sessions").glob("*/*/*/rollout-*.jsonl"):
            try:
                if datei.stat().st_mtime >= grenze:
                    kandidaten.append(datei)
            except OSError:
                pass
    for datei in sorted(kandidaten, key=lambda d: d.stat().st_mtime, reverse=True):
        try:
            with open(datei, "rb") as f:
                if marke in f.read(400_000):
                    return datei
        except OSError:
            pass
    return None


def protokoll(rollout: Path | None) -> tuple[set[str], bool]:
    """(Nachtragsnummern, die als Eingabe im Protokoll stehen; arbeitet Codex gerade an einem Zug?)."""
    if not rollout:
        return set(), False
    try:
        roh = rollout.read_bytes()
    except OSError:
        return set(), False
    belegt: set[str] = set()
    for zeile in roh.splitlines():
        if b"NACHTRAG " not in zeile or b'"user"' not in zeile:
            continue
        try:
            d = json.loads(zeile)
        except Exception:
            continue
        p = d.get("payload") or {}
        if p.get("role") == "user" or p.get("type") == "user_message":
            belegt.update(re.findall(r"NACHTRAG ([A-Za-z0-9-]{3,40})\b", json.dumps(p, ensure_ascii=False)))
    arbeitet = roh.rfind(b'"type":"task_started"') > max(roh.rfind(b'"type":"task_complete"'), roh.rfind(b'"type":"turn_aborted"'))
    return belegt, arbeitet


# ---------------------------------------------------------------- Eingabe

def tippe(pid: int, tty: str, zeile: str) -> str:
    """Tippt die Zeile und danach ein eigenes Enter in die Sitzung. Leer = getippt, sonst der Grund, warum nicht."""
    if not codex_vorn(pid, tty):
        return "im Terminal der Sitzung läuft Codex nicht mehr im Vordergrund"
    zeile = jarvis_anhaenge.sauber(zeile).replace("\n", " ")
    if WINDOWS:
        return "" if jarvis_anhaenge.konsole_tippen(pid, [(zeile, 1.0), ("\r", 0)]) else "die Konsole der Sitzung ließ sich nicht ansteuern"

    def do_script(text: str) -> bool:
        r = subprocess.run(["osascript", "-e", jarvis_anhaenge.MAC_SKRIPT, tty, text], capture_output=True, text=True, timeout=20)
        if r.stdout.strip() != "ok":
            H.schreib(f"Codex-Warter: Tippen gescheitert: {(r.stdout.strip() or '-')} {r.stderr.strip()[:200]}")
        return r.stdout.strip() == "ok"

    try:
        # „do script“ hängt ein Enter an. Schnell eingehende Zeichen nimmt Codex als Einfügen, dann wird das Enter zum Zeilenumbruch:
        # Ein eigener leerer Aufruf ist das Enter (auf leerer Eingabe schickt Codex nichts ab).
        if not do_script(zeile):
            return "der Terminal-Tab der Sitzung ließ sich nicht ansteuern"
        time.sleep(1.0)
        do_script("")
        return ""
    except Exception as fehler:
        H.schreib(f"Codex-Warter: Tippen {type(fehler).__name__}: {fehler}")
        return "das Tippen in die Sitzung schlug fehl"


def melde_problem(ids: list[str], grund: str) -> bool:
    """Wie im agy-Warter: Jarvis zeigt die Nachträge dann als nicht zustellbar mit Grund; kommen sie später an, als empfangen."""
    if not ids:
        return True
    for versuch in range(3):
        try:
            if H.melde("nachtrag", grund, extra={"problem_ids": ids}) == 200:
                return True
        except Exception as fehler:
            H.schreib(f"Codex-Warter: Problem-Meldung {type(fehler).__name__}: {fehler}")
        time.sleep(2 + 3 * versuch)
    return False


def quittiere(ids: list[str]) -> None:
    """Erst nach dem Beleg im Protokoll: im Zustand merken (nie ein zweites Mal), dann Relay und Jarvis (zugestellt)."""
    try:
        with H.Sperre():
            z = H.lies_zustand()
            z["nachtraege"] = (z["nachtraege"] + [i for i in ids if i not in z["nachtraege"]])[-200:]
            H.schreib_zustand(z)
    except H.SperreBelegt:
        pass
    for versuch in range(5):
        try:
            if H.melde("nachtrag", "📨 Nachtrag in der Sitzung angekommen: " + ", ".join(ids) + ".", nachtrag_ids=ids) == 200:
                break
        except Exception as fehler:
            H.schreib(f"Codex-Warter: Quittung {type(fehler).__name__}: {fehler}")
        time.sleep(2 + 3 * versuch)
    H.schreib(f"Codex-Warter: zugestellt und belegt: {', '.join(ids)}")


def nachtragsdatei(neu: list[dict]) -> Path:
    """Der vollständige Nachtrag mit Rahmen und Anhängen als Datei: Eine einzige getippte Zeile kommt in Codex sicher an,
    ein langer mehrzeiliger Text samt Bildpfaden beim Tippen nicht."""
    host, token = H.zugang()
    for n in neu:
        if n.get("anhaenge"):
            try:
                pfade, fehlend = jarvis_anhaenge.hole(host, token, H.AUFTRAG, n["anhaenge"], n["nachtrag_id"])
                block = jarvis_anhaenge.textblock(pfade, fehlend, False)
                if any(jarvis_anhaenge.ist_bild(p) for p in pfade):
                    block += "\nBilder siehst du dir mit view_image an."
                n["text"] = f"{n['text']}\n\n{block}"
            except Exception as fehler:
                H.schreib(f"Codex-Warter: Anhänge {type(fehler).__name__}: {fehler}")
                n["text"] += "\n\nANHÄNGE: Die Anhänge dieses Nachtrags ließen sich nicht laden; melde das Frank."
    teile = "\n\n".join(f"NACHTRAG {n['nachtrag_id']}:\n{n['text']}" for n in neu)
    ordner = jarvis_anhaenge.ORDNER / re.sub(r"[^A-Za-z0-9_-]", "_", H.AUFTRAG)
    ordner.mkdir(parents=True, exist_ok=True)
    datei = ordner / f"nachtrag-{'-'.join(n['nachtrag_id'] for n in neu)}.md"
    datei.write_text(H.auftrag_rahmen(len(neu), teile), encoding="utf-8")
    return datei


def zustellen(pid: int, start: str, tty: str, neu: list[dict]) -> None:
    """Bringt die Nachträge in die Sitzung; endet erst, wenn sie belegt sind oder die Sitzung endet."""
    ids = [n["nachtrag_id"] for n in neu]
    belegt, _ = protokoll(finde_rollout(pid))
    if all(i in belegt for i in ids):
        quittiere(ids)  # schon drin (etwa nach einem Neustart des Warters): nie ein zweites Mal tippen
        return
    datei = nachtragsdatei(neu)
    zeile = (f"📨 {', '.join('NACHTRAG ' + i for i in ids)} von Frank über Jarvis zu diesem Auftrag (AUFTRAG-ID {H.AUFTRAG}): "
             f"Lies zuerst die Datei {datei} vollständig (Nachtrag, Anhänge, Abschlussregeln) und setze ihn dann hier um.")
    versuche, gemeldet = 0, False
    while H.lebt(pid, start):
        grund = tippe(pid, tty, zeile)
        if not grund:
            H.schreib(f"Codex-Warter: getippt: {', '.join(ids)}")
            beginn = time.monotonic()
            enter_nachgeschoben = False
            while H.lebt(pid, start):
                time.sleep(2)
                belegt, arbeitet = protokoll(finde_rollout(pid))
                if all(i in belegt for i in ids):
                    quittiere(ids)
                    return
                vergangen = time.monotonic() - beginn
                if arbeitet and vergangen < BELEG_ARBEIT_S:
                    continue
                if vergangen < BELEG_S:
                    continue
                if not enter_nachgeschoben and codex_vorn(pid, tty):
                    # Codex ist frei, die Zeile steht aber noch nicht im Protokoll: Steht sie im Eingabefeld, schickt Enter sie ab.
                    enter_nachgeschoben = True
                    if not WINDOWS:
                        subprocess.run(["osascript", "-e", jarvis_anhaenge.MAC_SKRIPT, tty, ""], capture_output=True, text=True, timeout=20)
                    else:
                        jarvis_anhaenge.konsole_tippen(pid, [("\r", 0)])
                    beginn = time.monotonic() - BELEG_S + 15
                    continue
                grund = "die Eingabe kam in der Codex-Sitzung nicht an"
                break
        versuche += 1
        H.schreib(f"Codex-Warter: Versuch {versuche} ohne Beleg ({', '.join(ids)}): {grund}")
        if versuche >= 3 and not gemeldet:
            gemeldet = melde_problem(ids, f"Die Codex-Sitzung lebt, aber {grund}. Der Nachtrag bleibt eingereiht, Jarvis versucht es weiter "
                                          f"und startet keine neue Sitzung.")
        # Vor jedem neuen Versuch wieder ins Protokoll schauen (spät angekommen?), dann erst erneut tippen.
        warte_bis = time.monotonic() + (60 if versuche < 3 else 300)
        while time.monotonic() < warte_bis and H.lebt(pid, start):
            time.sleep(5)
            if all(i in protokoll(finde_rollout(pid))[0] for i in ids):
                quittiere(ids)
                return
    H.schreib(f"Codex-Warter: Sitzung endete vor der Zustellung von {', '.join(ids)}")


# ---------------------------------------------------------------- Warter je Sitzung

def warter_datei() -> Path:
    return H.ORDNER / f"codex-warter-{H.AUFTRAG}.pid"


def warter(pid: int, tty: str) -> int:
    if not pid or not H.AUFTRAG:
        return 0
    start = H.startzeit(pid) or ""
    try:
        with H.Sperre():
            alt = (warter_datei().read_text(encoding="utf-8").split() + ["", "", ""])[:3] if warter_datei().exists() else ["", "", ""]
            if alt[0].isdigit() and int(alt[0]) != os.getpid() and alt[2] == str(pid) and H.lebt(int(alt[0]), alt[1].replace("_", " ").strip("-")):
                return 0
            warter_datei().write_text(f"{os.getpid()} {(H.startzeit(os.getpid()) or '-').replace(' ', '_')} {pid}", encoding="utf-8")
    except H.SperreBelegt:
        return 0
    stand = Path(__file__).stat().st_mtime
    H.schreib(f"Codex-Warter gestartet (codex {pid}, {tty or 'Konsole'})")
    try:
        while True:
            if not H.lebt(pid, start):
                H.schreib("Codex-Warter: Sitzung beendet")
                st = lies(sitzung_datei(H.AUFTRAG))
                if st.get("pid") == pid and not st.get("ende"):
                    st["ende"] = time.time()
                    schreib_json(sitzung_datei(H.AUFTRAG), st)
                return 0
            if (warter_datei().read_text(encoding="utf-8").split() or [""])[0] != str(os.getpid()):
                return 0
            if Path(__file__).stat().st_mtime != stand:
                H.schreib("Codex-Warter: neue Fassung, der Wächter startet ihn neu")
                return 0
            liste = H.hole_nachtraege(25)   # Long-Polling: Der Relay sieht daran, dass die Sitzung lebt und annehmen kann
            if not liste:
                continue
            z = H.lies_zustand()
            alt = [n["nachtrag_id"] for n in liste if n["nachtrag_id"] in z["nachtraege"]]
            neu = [n for n in liste if n["nachtrag_id"] not in z["nachtraege"]]
            if alt:
                # Schon belegt übergeben, nur die Quittung ging verloren: still nachquittieren.
                try:
                    H.melde("nachtrag", "", nachtrag_ids=alt)
                except Exception as fehler:
                    H.schreib(f"Codex-Warter: Nachquittung {fehler}")
            if neu:
                zustellen(pid, start, tty, neu)
            else:
                time.sleep(3)
    except Exception as fehler:
        H.schreib(f"Codex-Warter: {type(fehler).__name__}: {fehler}")
        time.sleep(5)
        return 1
    finally:
        try:
            if (warter_datei().read_text(encoding="utf-8").split() or [""])[0] == str(os.getpid()):
                warter_datei().unlink()
        except Exception:
            pass


def warter_lebt(nummer: str, pid: int) -> bool:
    try:
        teile = (H.ORDNER / f"codex-warter-{nummer}.pid").read_text(encoding="utf-8").split()
        return len(teile) == 3 and teile[2] == str(pid) and H.lebt(int(teile[0]), teile[1].replace("_", " ").strip("-"))
    except Exception:
        return False


def starte_warter(nummer: str, pid: int, tty: str) -> None:
    umgebung = {**os.environ, "JARVIS_AUFTRAG_ID": nummer, "JARVIS_CLI": "codex"}
    extra = {"creationflags": 0x00000008 | 0x00000200 | 0x08000000} if WINDOWS else {"start_new_session": True}
    subprocess.Popen([sys.executable, str(Path(__file__).resolve()), "warter", str(pid), tty], env=umgebung,
                     stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, **extra)


# ---------------------------------------------------------------- Wächter je Rechner

def melde_beendet(nummer: str, st: dict) -> None:
    """Liegen beim Relay Nachträge für eine beendete Sitzung, sagt Jarvis das (je Nachtrag einmal). Kein Long-Polling:
    Der Relay soll Jarvis nicht melden, die Sitzung warte."""
    H.AUFTRAG = nummer
    liste = H.hole_nachtraege(0)
    offen = [n["nachtrag_id"] for n in liste if n["nachtrag_id"] not in st.get("gemeldet", [])]
    if offen and melde_problem(offen, "Die Codex-Sitzung dieses Auftrags ist beendet und lässt sich nicht fortsetzen; der Nachtrag kam nicht an. "
                                      "Jarvis startet dafür keine neue Sitzung."):
        st["gemeldet"] = (st.get("gemeldet", []) + offen)[-100:]
        schreib_json(sitzung_datei(nummer), st)


def waechter() -> int:
    H.ORDNER.mkdir(parents=True, exist_ok=True)
    sperre = open(H.ORDNER / "codex-waechter.sperre", "a+")
    try:
        if WINDOWS:
            import msvcrt
            msvcrt.locking(sperre.fileno(), msvcrt.LK_NBLCK, 1)
        else:
            import fcntl
            fcntl.flock(sperre, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except OSError:
        return 0
    stand = Path(__file__).stat().st_mtime
    H.AUFTRAG = "codex"
    H.schreib("Codex-Wächter gestartet")
    letzte_ende_runde = 0.0
    while Path(__file__).stat().st_mtime == stand:
        try:
            laufend = finde_codex()
            for nummer, (pid, tty) in laufend.items():
                st = lies(sitzung_datei(nummer))
                start = H.startzeit(pid) or ""
                if st.get("pid") != pid or st.get("start") != start:
                    schreib_json(sitzung_datei(nummer), {"pid": pid, "start": start, "tty": tty, "ende": None, "gemeldet": []})
                if not warter_lebt(nummer, pid):
                    starte_warter(nummer, pid, tty)
            if time.time() - letzte_ende_runde >= 120:
                letzte_ende_runde = time.time()
                for datei in H.ORDNER.glob("codex-*.json"):
                    nummer = datei.stem.removeprefix("codex-")
                    if nummer in laufend or not re.fullmatch(r"[A-Z0-9]{5,20}", nummer):
                        continue
                    st = lies(datei)
                    if not st.get("ende"):
                        if st.get("pid") and H.lebt(int(st["pid"]), st.get("start", "")):
                            continue
                        st["ende"] = time.time()   # Rechner neu gestartet oder Warter fehlte: jetzt als beendet merken
                        schreib_json(datei, st)
                    if time.time() - float(st["ende"]) > HALTEN_S:
                        datei.unlink(missing_ok=True)
                        continue
                    try:
                        melde_beendet(nummer, st)
                    finally:
                        H.AUFTRAG = "codex"
        except Exception as fehler:
            H.schreib(f"Codex-Wächter: {type(fehler).__name__}: {fehler}")
        time.sleep(15)
    H.schreib("Codex-Wächter: neue Fassung, endet")
    return 0


def main() -> int:
    art = sys.argv[1] if len(sys.argv) > 1 else ""
    if art == "waechter":
        return waechter()
    if art == "warter":
        return warter(int(sys.argv[2]) if len(sys.argv) > 2 and sys.argv[2].isdigit() else 0, sys.argv[3] if len(sys.argv) > 3 else "")
    if art == "beendet" and len(sys.argv) > 2 and re.fullmatch(r"[A-Z0-9]{5,20}", sys.argv[2]):
        if not sitzung_datei(sys.argv[2]).exists():
            schreib_json(sitzung_datei(sys.argv[2]), {"pid": 0, "start": "", "tty": "", "ende": time.time(), "gemeldet": []})
        print("gemerkt")
        return 0
    print("Aufruf: jarvis_codex_warter.py waechter | warter <pid> <tty> | beendet <NUMMER>")
    return 1


if __name__ == "__main__":
    sys.exit(main())
