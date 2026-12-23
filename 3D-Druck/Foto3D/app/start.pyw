"""Ein Klick: Server starten, falls er nicht läuft, und die Seite im Browser öffnen."""
import ctypes
import json
import os
import subprocess
import sys
import time
import urllib.request
import webbrowser
from pathlib import Path

PORT = int(os.environ.get("FOTO3D_PORT", "8093"))
ADRESSE = f"http://127.0.0.1:{PORT}/"
PROTOKOLL = Path(os.environ.get("FOTO3D_DATEN") or Path(os.environ["LOCALAPPDATA"]) / "Foto3D") / "server.log"


def laeuft() -> bool:
    try:
        with urllib.request.urlopen(ADRESSE + "api/stand", timeout=2) as r:
            return json.load(r).get("programm") == "foto3d"
    except (OSError, ValueError):
        return False


def main() -> None:
    if not laeuft():
        server = subprocess.Popen(
            [sys.executable, "-X", "utf8", str(Path(__file__).with_name("server.py"))],
            cwd=Path(__file__).parent, close_fds=True,
            stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            creationflags=subprocess.DETACHED_PROCESS | subprocess.CREATE_NEW_PROCESS_GROUP,
        )
        ende = time.time() + 90
        while not laeuft():
            if server.poll() is not None or time.time() > ende:
                ctypes.windll.user32.MessageBoxW(
                    None, f"„Foto zu 3D“ konnte nicht starten.\n\nEinzelheiten stehen in:\n{PROTOKOLL}", "Foto zu 3D", 0x10)
                return
            time.sleep(0.3)
    webbrowser.open(ADRESSE)


main()
