"""Wie voll ist der Kontext einer Claude-Code-Sitzung?   python -X utf8 kontext.py [Protokoll.jsonl]
Ohne Angabe: das zuletzt beschriebene Sitzungsprotokoll dieses Rechners. Liest nur Zahlen (Token je Antwort, Komprimierungen), keinen Inhalt. Rückgabe 2 ab 85 %.
Vorgehen dazu: best-practices/claude-tooling/kontext.md, Abschnitt „Große Projekte über mehrere Kontextfenster“."""
import datetime as dt
import glob
import json
import os
import sys


def neuestes():
    wurzeln = [os.environ.get('CLAUDE_CONFIG_DIR'), os.path.expanduser('~/.claude')]
    dateien = [f for w in wurzeln if w for f in glob.glob(os.path.join(w, 'projects', '*', '*.jsonl'))]
    if not dateien:
        sys.exit('Kein Sitzungsprotokoll gefunden, bitte Pfad angeben')
    return max(dateien, key=os.path.getmtime)


def lies(pfad):
    """Komprimierungen [(Zeit, Token davor)], letzte Antwort (Zeit, Token, Modell), Beginn der Sitzung"""
    kompr, letzte, beginn, spitze = [], None, None, 0
    with open(pfad, 'rb') as f:
        for z in f:
            rand = b'compactMetadata' in z or b'compact_boundary' in z
            if not rand and b'"usage"' not in z and beginn is not None:
                continue
            try:
                d = json.loads(z)
            except ValueError:
                continue
            beginn = beginn or d.get('timestamp')
            if d.get('subtype') == 'compact_boundary' or 'compactMetadata' in d:
                kompr.append((d.get('timestamp'), (d.get('compactMetadata') or {}).get('preTokens') or spitze))
                spitze = 0
                continue
            m = d.get('message')
            u = m.get('usage') if isinstance(m, dict) else None
            if not u or d.get('isSidechain'):
                continue
            n = sum(u.get(k) or 0 for k in ('input_tokens', 'cache_read_input_tokens', 'cache_creation_input_tokens'))
            if n > 1000:
                letzte = (d.get('timestamp'), n + (u.get('output_tokens') or 0), m.get('model'))
                spitze = max(spitze, n)
    return kompr, letzte, beginn


def uhr(t):
    return dt.datetime.fromisoformat(t.replace('Z', '+00:00')).astimezone().strftime('%d.%m. %H:%M') if t else '?'


def main():
    pfad = sys.argv[1] if len(sys.argv) > 1 else neuestes()
    kompr, letzte, beginn = lies(pfad)
    print(f'Protokoll {os.path.basename(pfad)} | Sitzung seit {uhr(beginn)} | {len(kompr)} Komprimierungen, zuletzt {[uhr(t) for t, _ in kompr[-3:]]}')
    if not letzte:
        print('Noch keine Antwort mit Tokenzahlen')
        return 0
    werte = sorted(n for _, n in kompr if n)
    grenze = werte[len(werte) // 2] if werte else None
    punkt = lambda n: f'{n:,}'.replace(',', '.')
    anteil = f' = {100 * letzte[1] / grenze:.0f} % bis zur nächsten Komprimierung (bei rund {punkt(grenze)})' if grenze else ' (noch keine Komprimierung in dieser Sitzung, Grenze unbekannt)'
    print(f'JETZT {punkt(letzte[1])} Token um {uhr(letzte[0])}{anteil} | {letzte[2]}')
    return 2 if grenze and letzte[1] > .85 * grenze else 0


if __name__ == '__main__':
    sys.exit(main())
