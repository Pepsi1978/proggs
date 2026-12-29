"""Wie bisher: plan_kontingent.py <Prozent|auto> <laufende Helfer>."""
import datetime as d
import sys
from pathlib import Path
from wachhilfe import atomar, sperren

from einstellungen import E
from kontingentwacht import lies_zeit
K=E['kontingent']
F=K['claude_datei']
ZIEL=lies_zeit(K['claude_zuruecksetzen']) if K['claude_zuruecksetzen'] else None


def naechstes(n):
    if not ZIEL: raise ValueError('Reset fehlt')
    woche = 7 * 86400
    ab = ZIEL.timestamp()
    return ab + max(0, int((n.timestamp() - ab) // woche) + 1) * woche


def eintrag(p, h, n, messzeit=None, reset=None):
    if not 0 <= p <= 100 or h < 0:
        raise ValueError('Prozentwert oder Helferzahl ungültig')
    ziel = reset.timestamp() if reset else naechstes(n)
    zeit=(messzeit or n).timestamp()
    if ziel<=n.timestamp() or zeit<ziel-604800 or not 0<=n.timestamp()-zeit<=3600:
        raise ValueError('Kein aktueller Messwert für dieses Fenster')
    with sperren(F, 10):
        L = []
        if Path(F).exists():
            for z in Path(F).read_text(encoding='utf-8-sig').splitlines():
                if not z.strip():
                    continue
                a, b, c = z.split(';')
                t = d.datetime.fromisoformat(a).timestamp()
                if t > zeit:
                    raise ValueError('Ein neuerer Zählerstand liegt schon vor')
                if t >= ziel - 604800:
                    L.append((t, float(b), int(c)))
        if L and p < L[-1][1] - 2:
            L = []
        if L and L[-1][0]==zeit: L.pop()
        L.append((zeit,p,h))
        atomar(F, ''.join(f'{d.datetime.fromtimestamp(a).astimezone().isoformat(timespec="seconds")};{b};{c}\n'
                          for a, b, c in L))
    rest = (ziel - n.timestamp()) / 3600
    soll = (100 - p) / rest
    basis = next((q for q in reversed(L) if zeit - q[0] >= 2700), L[0])
    t = (zeit - basis[0]) / 3600
    ist = max(0, p - basis[1]) / t if t > .2 else None
    print(f'{p:.2f} % verbraucht, noch {rest:.1f} h, Soll {soll:.2f} % je h' +
          (f', Ist {ist:.1f} % je h (über {t*60:.0f} min, Ungenauigkeit ±{(.5 if p==int(p) else .01)/t:.2f})' if ist is not None else ', noch zu früh'))
    if ist:
        e = d.datetime.fromtimestamp(n.timestamp() + (100-p)/ist * 3600)
        M = [q[2] for q in L if q[0] >= basis[0]]
        m = sum(M) / len(M)
        print(f'Bei diesem Tempo leer am {e:%d.%m. um %H:%M}. Vorschlag {max(0,round((m+2)*soll/ist-2))} Helfer (bisher im Mittel {m:.1f})')


def planen(wert,helfer,n):
    if wert=='auto':
        from kontingentwacht import claude
        p,ziel,vom,_=claude(n)
        if K.get('spalten')==3:
            return eintrag(p,helfer,n,vom,ziel)
        if not 0<=n.timestamp()-vom.timestamp()<=3600: raise ValueError('Messwert veraltet')
        from kontingentwacht import claude_zeilen
        bisher=claude_zeilen()
        if bisher and bisher[-1][0].timestamp()>=vom.timestamp():
            print(f'{p:.2f} % verbraucht, kein neuer Messwert')
            return
        from kontingentwacht import eintragen
        print(eintragen(p,ziel,helfer,vom))
    elif K.get('spalten')==3: eintrag(float(wert),helfer,n)
    else:
        from kontingentwacht import eintragen
        print(eintragen(float(wert),helfer=helfer,n=n))


if __name__ == '__main__':
    planen(sys.argv[1],int(sys.argv[2]),d.datetime.now())
