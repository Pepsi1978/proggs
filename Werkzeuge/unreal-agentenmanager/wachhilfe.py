"""Gemeinsame Dateioperationen. Kein Prozessstart beim Import."""
import os
from pathlib import Path
import tempfile
import time


def atomar(pfad, text):
    p = Path(pfad)
    with tempfile.NamedTemporaryFile(dir=p.parent, prefix='.' + p.name + '.', delete=False) as f:
        tmp = Path(f.name)
        try:
            f.write(text.encode('utf-8') if isinstance(text, str) else text)
            f.flush()
            os.fsync(f.fileno())
        except BaseException:
            f.close()
            tmp.unlink(missing_ok=True)
            raise
    try:
        for i in range(6):
            try:
                os.replace(tmp, p)
                return
            except PermissionError:
                if i == 5:
                    raise
                time.sleep(.05 * (i + 1))
    finally:
        tmp.unlink(missing_ok=True)


def sperren(pfad, frist=0):
    """Besitz gilt bis close() oder Prozessende, auch nach Absturz keine Dateileiche als Sperre."""
    f = open(str(pfad) + '.lck', 'a+b')
    ende = time.monotonic() + frist
    while True:
        try:
            f.seek(0)
            if os.name == 'nt':
                import msvcrt
                msvcrt.locking(f.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                import fcntl
                fcntl.flock(f, fcntl.LOCK_EX | fcntl.LOCK_NB)
            return f
        except OSError as e:
            if time.monotonic() >= ende:
                f.close()
                raise BlockingIOError(f'Sperre nicht verfügbar: {pfad}') from e
            time.sleep(.05)


def einmal(name):
    if not os.path.dirname(str(name)):
        name = Path(__file__).parent / name
    try:
        return sperren(name)
    except BlockingIOError as e:
        raise SystemExit(str(e)) from e


def alarm_zeile(pfad, daten):
    """Schreibt eine einzelne JSONL-Alarmzeile unter Dateisperre ohne Zeilenverschachtelung."""
    import json
    zeile = json.dumps(daten, ensure_ascii=False) + '\n'
    p = Path(pfad)
    p.parent.mkdir(parents=True, exist_ok=True)
    with sperren(p, 5):
        with p.open('a', encoding='utf-8') as f:
            f.write(zeile)
            f.flush()


def ende(pfad, limit=262144):
    with open(pfad, 'rb') as f:
        groesse = os.fstat(f.fileno()).st_size
        start = max(0, groesse - limit)
        f.seek(start)
        if start:
            f.readline(limit)
            rest = f.read(limit)
            if not rest and groesse > start:
                # Überlange Schlusszeile (> limit): nicht verwerfen, sondern Rohfenster liefern.
                f.seek(start)
                rest = f.read(limit)
            return rest.decode('utf-8-sig', 'replace')
        return f.read(limit).decode('utf-8-sig', 'replace')
