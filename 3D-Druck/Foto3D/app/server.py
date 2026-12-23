"""Lokaler Server für „Foto zu 3D“. Nur auf diesem Rechner erreichbar (127.0.0.1)."""
from __future__ import annotations

import json
import mimetypes
import os
import queue
import random
import re
import shutil
import socket
import subprocess
import sys
import threading
import time
import tomllib
import traceback
from datetime import datetime
from pathlib import Path

HIER = Path(__file__).resolve().parent
DATEN = Path(os.environ.get("FOTO3D_DATEN") or Path(os.environ["LOCALAPPDATA"]) / "Foto3D")
FIGUREN = Path(os.environ.get("FOTO3D_FIGUREN") or Path.home() / "3D-Druck" / "Figuren")
PORT = int(os.environ.get("FOTO3D_PORT", "8093"))
RUHE_GRAFIKSPEICHER = 5 * 60
RUHE_ENDE = 60 * 60

if __name__ == "__main__":
    # Zuerst den Anschluss belegen: Ein zweiter Start endet hier, bevor er das Protokoll des ersten leert.
    ANSCHLUSS = socket.socket()
    try:
        ANSCHLUSS.bind(("127.0.0.1", PORT))
    except OSError:
        os._exit(3)
    # pythonw hat keine Konsole: Ohne Datei bricht die erste Ausgabe das Programm ab.
    DATEN.mkdir(parents=True, exist_ok=True)
    sys.stdout = sys.stderr = open(DATEN / "server.log", "w", encoding="utf-8", buffering=1)

import uvicorn
from fastapi import FastAPI, File, Form, HTTPException, Request, UploadFile
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel

import druckfertig
import erzeugen

VERSION = tomllib.loads((HIER.parent / "pyproject.toml").read_text(encoding="utf-8"))["project"]["version"]
PRUSA = Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "Prusa3D" / "PrusaSlicer"
OHNE_FENSTER = getattr(subprocess, "CREATE_NO_WINDOW", 0)
STAENDE = ("flach", "sockel", "keine")
DATEIEN = {"modell.stl", "modell.3mf", *(f"frei-{a}.png" for a in erzeugen.ANSICHTEN)}

app = FastAPI(title="Foto zu 3D", version=VERSION)
warteschlange: "queue.Queue[str]" = queue.Queue()
laufend: dict[str, dict] = {}
schreibsperre = threading.Lock()
modellsperre = threading.Lock()  # Anpassen und Öffnen nie gleichzeitig
zuletzt_gesehen = time.time()


@app.middleware("http")
async def nur_eigene_seite(request: Request, weiter):
    """Fremde Webseiten dürfen hier nichts auslösen."""
    global zuletzt_gesehen
    erlaubt = {f"127.0.0.1:{PORT}", f"localhost:{PORT}"}
    herkunft = request.headers.get("origin")
    if request.headers.get("host") not in erlaubt or (herkunft and herkunft.removeprefix("http://") not in erlaubt):
        return JSONResponse({"detail": "Nicht erlaubt."}, status_code=403)
    zuletzt_gesehen = time.time()
    antwort = await weiter(request)
    antwort.headers["Cache-Control"] = "no-cache"
    return antwort


def ordner_von(kennung: str) -> Path:
    if not re.fullmatch(r"[\w-]{1,80}", kennung) or not (FIGUREN / kennung / "auftrag.json").is_file():
        raise HTTPException(404, "Dieses Modell gibt es nicht mehr.")
    return FIGUREN / kennung


def lesen(kennung: str) -> dict:
    aktiv = laufend.get(kennung)
    if aktiv is not None:
        return dict(aktiv)
    daten = json.loads((ordner_von(kennung) / "auftrag.json").read_text(encoding="utf-8"))
    if daten["stand"] == "laeuft":  # Server wurde mittendrin beendet
        daten.update(stand="fehler", text="Die Berechnung wurde unterbrochen.")
    return daten


def speichern(daten: dict) -> None:
    ziel = FIGUREN / daten["id"] / "auftrag.json"
    with schreibsperre:
        tmp = ziel.with_suffix(".tmp")
        tmp.write_text(json.dumps(daten, ensure_ascii=False, indent=1), encoding="utf-8", newline="\n")
        druckfertig.ersetzen(tmp, ziel)


def dateiname(daten: dict, endung: str) -> str:
    """Zum Beispiel „Katze_80mm.stl“."""
    name = re.sub(r'[<>:"/\\|?*\x00-\x1f]+', "-", daten["name"]).strip(" .-") or "Figur"
    return f"{name}_{daten['hoehe']:g}mm{endung}"


def slicer_pruefung(stl: Path) -> bool | None:
    """Fragt PrusaSlicer selbst, ob das Modell fehlerfrei ist. None: PrusaSlicer fehlt oder antwortet nicht."""
    exe = PRUSA / "prusa-slicer-console.exe"
    if not exe.is_file():
        return None
    try:
        r = subprocess.run([str(exe), "--info", str(stl)], capture_output=True, text=True, encoding="utf-8",
                           errors="replace", timeout=120, creationflags=OHNE_FENSTER)
    except (OSError, subprocess.TimeoutExpired):
        return None
    treffer = re.search(r"manifold\s*=\s*(\w+)", r.stdout)
    return treffer.group(1) == "yes" if treffer else None


def aufbereiten(daten: dict) -> None:
    ordner = FIGUREN / daten["id"]
    ergebnis = druckfertig.druckfertig(ordner / "roh.ply", ordner, hoehe_mm=daten["hoehe"], stand=daten["standflaeche"])
    ergebnis["slicer_ok"] = slicer_pruefung(ordner / "modell.stl")
    daten.update(ergebnis, fassung=daten.get("fassung", 0) + 1)


def ausfuehren(kennung: str) -> None:
    daten = laufend[kennung]
    ordner = FIGUREN / kennung

    def melde(text: str, anteil: float) -> None:
        daten.update(text=text, anteil=round(anteil, 3))

    beginn = time.time()
    fehler = ""
    try:
        bilder = {}
        for i, ansicht in enumerate(daten["ansichten"]):
            melde("Hintergrund wird entfernt", 0.02 + 0.1 * i / len(daten["ansichten"]))
            quelle = next(ordner.glob(f"foto-{ansicht}.*"))
            bilder[ansicht] = erzeugen.freistellen(erzeugen.foto_laden(quelle))
            bilder[ansicht].save(ordner / f"frei-{ansicht}.png")
            daten["freigestellt"] = [*daten.get("freigestellt", []), ansicht]
        daten["modell"] = erzeugen.form_erzeugen(
            bilder, ordner / "roh.ply", qualitaet=daten["qualitaet"], zufall=daten["zufall"], melde=melde)
        melde("Modell wird druckfertig gemacht", 0.88)
        aufbereiten(daten)
        daten.update(stand="fertig", text="Fertig", anteil=1, sekunden=round(time.time() - beginn))
    except Exception as e:
        traceback.print_exc()
        fehler = type(e).__name__
        if fehler == "OutOfMemoryError":
            text = "Der Grafikspeicher reicht gerade nicht. Bitte Spiele oder andere KI-Programme schließen und erneut versuchen."
        elif type(e) is RuntimeError and not str(e).startswith("CUDA"):  # eigene, verständliche Meldungen
            text = str(e)
        else:
            text = f"Unerwarteter Fehler ({fehler}). Einzelheiten stehen in {DATEN / 'server.log'}."
        daten.update(stand="fehler", text=text)
    # Erst hier, nach dem except-Block: Solange die Ausnahme lebt, hält sie das KI-Modell im Grafikspeicher fest.
    if fehler == "OutOfMemoryError":
        erzeugen.freigeben()
    try:
        speichern(daten)
    except OSError:  # zum Beispiel Ordner währenddessen gelöscht
        traceback.print_exc()
    finally:
        laufend.pop(kennung, None)


def arbeiter() -> None:
    while True:
        kennung = warteschlange.get()
        try:
            ausfuehren(kennung)
        except Exception:
            traceback.print_exc()
            laufend.pop(kennung, None)


def waechter() -> None:
    while True:
        time.sleep(30)
        if laufend:
            continue
        erzeugen.freigeben_wenn_ungenutzt(RUHE_GRAFIKSPEICHER)
        if time.time() - zuletzt_gesehen > RUHE_ENDE:
            print(f"{datetime.now():%d.%m.%Y %H:%M} Uhr: beendet nach einer Stunde ohne Nutzung")
            os._exit(0)


@app.get("/api/stand")
def stand() -> dict:
    return {"programm": "foto3d", "version": VERSION, "laufend": len(laufend)}


@app.post("/api/beenden")
def beenden() -> dict:
    """Für start.pyw nach einem Update: Der alte Server macht der neuen Fassung Platz."""
    if laufend:
        raise HTTPException(409, "Es läuft noch ein Auftrag.")
    threading.Timer(0.3, os._exit, (0,)).start()
    return {"ok": True}


@app.get("/api/auftraege")
def auftraege() -> list[dict]:
    liste = []
    for datei in FIGUREN.glob("*/auftrag.json"):
        try:
            d = lesen(datei.parent.name)
            liste.append({k: d.get(k) for k in ("id", "name", "stand", "erstellt", "ansichten", "freigestellt", "masse")})
        except (OSError, ValueError, KeyError, HTTPException):
            continue
    return sorted(liste, key=lambda d: d["erstellt"], reverse=True)


def anlegen(name: str, ansichten: list[str], hoehe: float, qualitaet: str, standflaeche: str, zufall: int) -> tuple[Path, dict]:
    jetzt = datetime.now()
    # Kennung ohne Umlaute, damit sie unverändert in Adressen passt.
    kurz = name.translate(str.maketrans({"ä": "ae", "ö": "oe", "ü": "ue", "Ä": "Ae", "Ö": "Oe", "Ü": "Ue", "ß": "ss"}))
    kurz = re.sub(r"[^A-Za-z0-9]+", "-", kurz).strip("-")[:40] or "Figur"
    basis = kennung = f"{jetzt:%Y-%m-%d_%H-%M-%S}_{kurz}"
    n = 1
    while (FIGUREN / kennung).exists():
        n += 1
        kennung = f"{basis}-{n}"
    ordner = FIGUREN / kennung
    ordner.mkdir(parents=True)
    return ordner, {
        "id": kennung, "name": name, "erstellt": jetzt.isoformat(timespec="seconds"), "stand": "laeuft",
        "text": "Wartet auf den vorherigen Auftrag" if laufend else "Startet", "anteil": 0.0,
        "ansichten": ansichten, "hoehe": hoehe, "qualitaet": qualitaet, "standflaeche": standflaeche,
        "zufall": zufall or random.randint(1, 2**31 - 1),
    }


def einreihen(daten: dict) -> dict:
    speichern(daten)
    laufend[daten["id"]] = daten
    warteschlange.put(daten["id"])
    return daten


@app.post("/api/auftrag")
def neu(
    vorne: UploadFile | None = File(None), links: UploadFile | None = File(None),
    hinten: UploadFile | None = File(None), rechts: UploadFile | None = File(None),
    name: str = Form(""), hoehe: float = Form(80), qualitaet: str = Form("standard"),
    standflaeche: str = Form("flach"), zufall: int = Form(0),
) -> dict:
    fotos = {k: f for k, f in {"vorne": vorne, "links": links, "hinten": hinten, "rechts": rechts}.items() if f and f.filename}
    if "vorne" not in fotos:
        raise HTTPException(400, "Bitte mindestens das Foto „Vorne“ einfügen.")
    if qualitaet not in erzeugen.QUALITAET or standflaeche not in STAENDE or not 10 <= hoehe <= 260:
        raise HTTPException(400, "Die Höhe muss zwischen 10 und 260 mm liegen.")
    ordner, daten = anlegen(name.strip()[:60] or "Figur", list(fotos), hoehe, qualitaet, standflaeche, zufall)
    for ansicht, foto in fotos.items():
        endung = Path(foto.filename).suffix.lower()
        endung = endung if re.fullmatch(r"\.[a-z0-9]{2,5}", endung) else ".bild"
        ziel = ordner / f"foto-{ansicht}{endung}"
        ziel.write_bytes(foto.file.read())
        try:
            erzeugen.foto_laden(ziel)
        except Exception:
            shutil.rmtree(ordner, ignore_errors=True)
            raise HTTPException(400, f"Das Foto „{ansicht.capitalize()}“ lässt sich nicht öffnen. Bitte JPG, PNG, WebP oder HEIC nehmen.")
    return einreihen(daten)


@app.get("/api/auftrag/{kennung}")
def einer(kennung: str) -> dict:
    return lesen(kennung)


@app.post("/api/auftrag/{kennung}/nochmal")
def nochmal(kennung: str) -> dict:
    """Gleiche Fotos, anderer Zufallswert: ergibt eine leicht andere Form. Das bisherige Modell bleibt."""
    alt = lesen(kennung)
    ordner, daten = anlegen(alt["name"], alt["ansichten"], alt["hoehe"], alt["qualitaet"], alt["standflaeche"], 0)
    for foto in (FIGUREN / kennung).glob("foto-*"):
        shutil.copy2(foto, ordner / foto.name)
    return einreihen(daten)


class Anpassung(BaseModel):
    hoehe: float
    standflaeche: str


@app.post("/api/auftrag/{kennung}/anpassen")
def anpassen(kennung: str, neu_: Anpassung) -> dict:
    """Größe oder Standfläche ändern, ohne die Form neu zu berechnen."""
    if neu_.standflaeche not in STAENDE or not 10 <= neu_.hoehe <= 260:
        raise HTTPException(400, "Die Höhe muss zwischen 10 und 260 mm liegen.")
    with modellsperre:
        daten = lesen(kennung)
        if daten["stand"] != "fertig":
            raise HTTPException(409, "Das Modell ist noch nicht fertig.")
        daten.update(hoehe=neu_.hoehe, standflaeche=neu_.standflaeche)
        try:
            aufbereiten(daten)
            speichern(daten)
        except Exception as e:
            traceback.print_exc()
            raise HTTPException(500, "Die Größe ließ sich nicht ändern, weil eine Modelldatei gerade benutzt wird. Bitte noch einmal „Übernehmen“ klicken."
                                if isinstance(e, OSError) else "Die Größe ließ sich nicht ändern. Bitte einen neuen Versuch erzeugen.")
    return daten


@app.post("/api/auftrag/{kennung}/prusaslicer")
def in_prusaslicer(kennung: str) -> dict:
    ordner = ordner_von(kennung)
    exe = PRUSA / "prusa-slicer.exe"
    if not exe.is_file():
        raise HTTPException(500, "PrusaSlicer wurde nicht gefunden. Die STL-Datei lässt sich über „Ordner zeigen“ von Hand öffnen.")
    # Sprechender Name: So heißt das Objekt in PrusaSlicer und später die Druckdatei.
    with modellsperre:
        daten = lesen(kennung)
        if daten["stand"] != "fertig":
            raise HTTPException(409, "Das Modell ist noch nicht fertig.")
        ziel = ordner / dateiname(daten, ".stl")
        ziel.write_bytes((ordner / "modell.stl").read_bytes())
    subprocess.Popen([str(exe), str(ziel)], cwd=str(PRUSA), close_fds=True)
    return {"ok": True}


@app.post("/api/auftrag/{kennung}/ordner")
def ordner_zeigen(kennung: str) -> dict:
    subprocess.Popen(["explorer", str(ordner_von(kennung))], close_fds=True)
    return {"ok": True}


@app.get("/datei/{kennung}/{name}")
def datei(kennung: str, name: str) -> FileResponse:
    pfad = ordner_von(kennung) / name
    if name not in DATEIEN or not pfad.is_file():
        raise HTTPException(404, "Diese Datei gibt es nicht.")
    return FileResponse(pfad, filename=dateiname(lesen(kennung), pfad.suffix) if name.startswith("modell.") else None)


mimetypes.add_type("text/javascript", ".js")  # die Registry kann etwas anderes sagen, dann blockiert der Browser die Seite
app.mount("/", StaticFiles(directory=HIER / "web", html=True))

if __name__ == "__main__":
    FIGUREN.mkdir(parents=True, exist_ok=True)
    threading.Thread(target=arbeiter, daemon=True).start()
    threading.Thread(target=waechter, daemon=True).start()
    uvicorn.Server(uvicorn.Config(app, log_level="warning")).run(sockets=[ANSCHLUSS])
