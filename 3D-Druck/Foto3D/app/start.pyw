"""Ein Klick: Server starten, falls er nicht läuft, und die Seite im Browser öffnen."""
import ctypes
import http.client
import json
import os
import subprocess
import sys
import time
import tomllib
import urllib.request
import webbrowser
from pathlib import Path

PORT = int(os.environ.get("FOTO3D_PORT", "8093"))
ADRESSE = f"http://127.0.0.1:{PORT}/"
PROTOKOLL = Path(os.environ.get("FOTO3D_DATEN") or Path(os.environ["LOCALAPPDATA"]) / "Foto3D") / "server.log"


def stand() -> dict:
    """Auskunft des laufenden Servers, leer, wenn keiner antwortet."""
    try:
        with urllib.request.urlopen(ADRESSE + "api/stand", timeout=2) as r:
            antwort = json.load(r)
            return antwort if antwort.get("programm") == "foto3d" else {}
    except (OSError, ValueError, AttributeError, http.client.HTTPException):
        return {}


def alten_beenden() -> None:
    """Nach einem Update läuft vielleicht noch die alte Fassung. Rechnet sie gerade, bleibt sie."""
    version = tomllib.loads((Path(__file__).parents[1] / "pyproject.toml").read_text(encoding="utf-8"))["project"]["version"]
    alt = stand()
    if not alt or alt.get("version") == version or alt.get("laufend"):
        return
    try:
        urllib.request.urlopen(urllib.request.Request(ADRESSE + "api/beenden", method="POST"), timeout=2).close()
    except (OSError, http.client.HTTPException):
        return
    ende = time.time() + 10
    while stand() and time.time() < ende:
        time.sleep(0.2)


def main() -> None:
    alten_beenden()
    if not stand():
        server = subprocess.Popen(
            [sys.executable, "-X", "utf8", str(Path(__file__).with_name("server.py"))],
            cwd=Path(__file__).parent, close_fds=True,
            stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            creationflags=subprocess.DETACHED_PROCESS | subprocess.CREATE_NEW_PROCESS_GROUP,
        )
        ende = time.time() + 60
        while not stand():
            # Code 3: Anschluss belegt, meist startet gerade schon ein anderer Klick. Dann auf dessen Server warten.
            if server.poll() not in (None, 3) or time.time() > ende:
                ctypes.windll.user32.MessageBoxW(
                    None, f"„Foto zu 3D“ konnte nicht starten.\n\nEinzelheiten stehen in:\n{PROTOKOLL}", "Foto zu 3D", 0x10)
                return
            time.sleep(0.3)
    webbrowser.open(ADRESSE)


main()
