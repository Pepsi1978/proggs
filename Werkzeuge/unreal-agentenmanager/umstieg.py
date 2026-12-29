"""Ein Teilschritt. Standardmäßig ausschließlich lesen. Kein Start, kein Stopp."""
from pathlib import Path
import argparse, contextlib, hashlib, json, os, sys, tempfile, uuid
from paket import paket, WAECHTER
from prozesse import bild, ZUG
from wachhilfe import sperren

BASIS=Path(__file__).resolve().parents[1]
AKTION={'helferwacht':'helferwacht_lebt.txt','kontingentwacht':'kontingentwacht_lebt.txt',
        'kontextwacht':'kontextwacht_lebt.txt','partner_schlange':'partner_schlange_lebt.txt',
        'fensterwacht':'fensterwacht_lebt.txt','mithoeren':'claude_hoert.txt',
        'notizen_sichern':'notizen_sichern'}
SHA=lambda b:hashlib.sha256(b).hexdigest() if b is not None else None


def daten(p):
    if p.is_symlink() or p.is_junction(): raise ValueError(f'Verknüpfung {p}')
    try: return p.read_bytes()
    except FileNotFoundError: return None


def ziel(w,n):
    if n[:2] not in ('W/','Z/','P/') or any(a in ('','.','..') or ':' in a or '\\' in a or '.env' in a.lower() for a in n[2:].split('/')):
        raise ValueError(n)
    p=w[n[0]]/n[2:]
    if p.parent.resolve()!=p.parent: raise ValueError(f'Umleitung {p}')
    return p


def tausche(p,vor,b):
    if SHA(daten(p))!=vor: raise ValueError('Geändert '+str(p))
    if b is None:
        p.unlink()
        return
    p.parent.mkdir(parents=True,exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=p.parent,prefix='.wechsel-',delete=False) as t:
        temp=Path(t.name)
        try:
            t.write(b)
            t.flush()
            os.fsync(t.fileno())
        except BaseException:
            t.close()
            temp.unlink(missing_ok=True)
            raise
    try:
        if vor is not None: temp.chmod(p.stat().st_mode & 0o777)
        if SHA(daten(p))!=vor: raise ValueError('Zwischenzeitlich geändert '+str(p))
        if vor is None:
            if os.name=='nt': os.rename(temp,p)
            else: os.link(temp,p)
        else: os.replace(temp,p)
        if daten(p)!=b: raise ValueError('Schreibfehler '+str(p))
    finally: temp.unlink(missing_ok=True)


def frei(rolle,gruppe,w,scan):
    wartung=rolle in ('editor','fahrten')
    _,prozesse,unklar=scan(zuege=True) if wartung and scan is bild else scan()
    if unklar: raise ValueError('Prozessliste unvollständig, keine Freigabe')
    namen={Path(n).name.lower() for n in gruppe}
    if rolle=='basis' and (w['W']/'notizen_sichern.sh').exists():
        namen.add('notizen_sichern.sh')
    if wartung:
        namen.update(['startpruefung.py','alles_starten.ps1','editor_start.ps1','absturz_neustart.sh','unreal_zu.sh','spielen.ps1','spielfassung.py'])
    if rolle=='editor': namen.update(['fensterwacht.py','notizen_sichern.sh','videoaufnahme.pyw','sprechen.pyw'])
    if rolle in WAECHTER: namen.update(['alles_starten.ps1','startpruefung.py'])
    if rolle=='mithoeren': namen.add('lauschen.sh')
    if rolle=='partner_schlange':
        lauf=w['Z']/'partner_schlange'/'laeuft'
        if lauf.is_dir() and any(lauf.iterdir()): raise ValueError('Laufende Partner oder offene Journale')
    if rolle in ('schreibrecht','editor'):
        s=w['Z']/'schreibrecht/sperren.json'
        if s.exists() and json.loads(s.read_text(encoding='utf-8-sig')):
            raise ValueError('Schreibrechte sind noch vergeben')
    if rolle in ('editor','fahrten','rechnen','aufnahme'):
        namen.update(['neustart.sh','ue_lang.sh','nacht_fahrten1.sh','figur_einbauen.py','vorfuehrung.sh','ue.py'])
        for n in ('UE_ARBEITET','UE_AUFTRAG_UNKLAR','BAU_LAEUFT'):
            if (w['Z']/n).exists(): raise ValueError('Belegt '+n)
    for p in prozesse:
        n=Path(p['pfad']).name.lower()
        if n in namen or (wartung and (ZUG.search(n) or n.startswith(('unrealeditor','unrealbuildtool','livecodingconsole')))):
            raise ValueError(f'{n} ist aktiv (PID {p["pid"]})')
    if wartung and scan is bild:
        programme={'UnrealEditor.exe','UnrealEditor-Cmd.exe','UnrealBuildTool.exe','LiveCodingConsole.exe','dotnet.exe'}
        cfg=w['W']/'einstellungen.json'
        if cfg.exists():
            e=json.loads(daten(cfg).decode('utf-8-sig'))
            programme.add(e['unreal']['editor_prozess'])
            spiel=e['details']['kennung']
            programme.update([spiel+'.exe',spiel+'-Win64-Shipping.exe',spiel+'-Win64-Development.exe'])
        for name in programme:
            _,aktiv,unbekannt=bild(name,alle=True,details=True)
            if name=='dotnet.exe':
                aktiv=[p for p in aktiv if any(Path(a).name.lower() in ('unrealbuildtool.dll','automationtool.dll') for a in p['args'])]
            if aktiv or unbekannt: raise ValueError(name+' aktiv oder nicht eindeutig')
    return True


def erforderlich_fuer(rolle, plan):
    """Einzige Quelle für Einbau- und Rückweg-Abhängigkeiten."""
    if rolle == 'basis':
        return []
    req = ['basis']
    if rolle == 'editor':
        req = [r for r in plan if r != 'editor']
    elif rolle == 'partner_schlange':
        req += [r for r in ('helferwacht', 'kontingentwacht') if r in plan]
    elif rolle == 'startpruefung':
        req += [n for n in WAECHTER if n in plan]
    elif rolle == 'fahrten':
        req += [r for r in ('rechnen',) if r in plan]
    return req


def schritt(basis,w,plan,stand,rolle,rueck=False,los=False,scan=bild):
    if rolle not in plan: raise ValueError('Unbekannter Schritt')
    ordner=basis/'sicherung'
    journal=ordner/(rolle+'.json')
    frei(rolle,plan[rolle],w,scan)
    erforderlich=erforderlich_fuer(rolle,plan)
    offen=lambda r:(ordner/(r+'.json')).exists()
    def abhaengig():
        return any(rolle in erforderlich_fuer(r,plan) and offen(r) for r in plan if r!=rolle)
    if rueck and abhaengig(): raise ValueError('Zuerst abhängige Schritte zurücknehmen')
    if not rueck:
        if journal.exists(): raise ValueError('Bereits umgestellt oder unterbrochen. Rückweg prüfen.')
        for r in erforderlich:
            if not offen(r) or any(daten(ziel(w,n))!=b for n,b in plan[r].items()):
                raise ValueError('Zuerst vollständig umstellen: '+r)
    gruppe=plan[rolle]
    haupt='W/'+rolle+('.sh' if rolle=='notizen_sichern' else '.py') if rolle in WAECHTER else None
    halt=(b'#!/bin/bash\necho "Wartung" >&2\nexit 75\n' if rolle=='notizen_sichern' else
          b'raise SystemExit("Wartung, bitte nach Abschluss erneut starten")\n')
    if rueck:
        info=json.loads(journal.read_text(encoding='utf-8'))
        if str(uuid.UUID(info['id']))!=info['id'] or set(info['dateien'])!=set(gruppe): raise ValueError('Sicherung passt nicht')
    else:
        info=dict(id=str(uuid.uuid4()),dateien={})
    archiv=ordner/info['id']
    aufgaben={}
    for n,b in gruppe.items():
        p=ziel(w,n)
        alt=daten(p)
        if rueck:
            vor,nach=info['dateien'][n]
            original=daten(archiv/n) if vor else None
            if SHA(original)!=vor or vor!=stand[n]:raise ValueError('Sicherung beschädigt '+n)
            if alt==original: continue
            if SHA(alt)!=nach and not (n==haupt and alt==halt):
                raise ValueError('Änderung nach Einbau '+n)
            b=original
        else:
            if SHA(alt)!=stand[n]: raise ValueError('Seit Erstlesung verändert '+n)
            info['dateien'][n]=[SHA(alt),SHA(b)]
        if alt!=b: aufgaben[n]=(p,alt,b)
    if not los: return len(aufgaben)
    with contextlib.ExitStack() as stack:
        stack.enter_context(sperren(w['Z']/'manager-umstieg'))
        if not rueck:
            for r in erforderlich:
                if not offen(r) or any(daten(ziel(w,n))!=b for n,b in plan[r].items()):
                    raise ValueError('Voraussetzung geändert '+r)
        elif abhaengig():
            raise ValueError('Schritt wird noch gebraucht')
        if rolle=='editor':
            buch=w['Z']/'schreibrecht'
            buch.mkdir(exist_ok=True)
            stack.enter_context(sperren(buch/'gerade.sperre'))
            for n in ('fensterwacht','notizen_sichern'):
                stack.enter_context(sperren(w['Z']/AKTION[n]))
        if rolle in AKTION:
            stack.enter_context(sperren(w['Z']/AKTION[rolle]))
        if rolle in ('editor','fahrten','aufnahme','rechnen'):
            # Identisches Schloss wie ue.py, ohne weitere Endung.
            import msvcrt
            f=stack.enter_context((w['Z']/'editor.lock').open('a+b'))
            f.seek(0)
            msvcrt.locking(f.fileno(),msvcrt.LK_NBLCK,1)
        if rueck:
            if not journal.exists() or json.loads(journal.read_text(encoding='utf-8'))!=info: raise ValueError('Journal geändert')
        else:
            for n,(p,a,b) in aufgaben.items():
                if a is not None: tausche(archiv/n,None,a)
            for n,b in gruppe.items():
                if n not in aufgaben and stand[n]: tausche(archiv/n,None,b)
            tausche(journal,None,json.dumps(info,indent=2).encode())
        geaendert=[]
        def schreibe(p,a,b):
            tausche(p,SHA(a),b)
            geaendert.append((p,b,a))
        try:
            frei(rolle,gruppe,w,scan)
            # Der einzige öffentliche Einstieg erhält eine Startsperre, bevor Abhängigkeiten wechseln.
            if haupt in aufgaben:
                p,a,b=aufgaben[haupt]
                if a!=halt: schreibe(p,a,halt)
                frei(rolle,gruppe,w,scan)
            if any(n.startswith('P/') for n in aufgaben):
                # Nur ein Bauauftrag. Vorhandene Aufträge bleiben auch beim Rückweg erhalten.
                auftrag=w['Z']/'BAU_NOETIG'
                if daten(auftrag) is None:
                    schreibe(auftrag,None,b'F10\n')
                frei(rolle,gruppe,w,scan)
            for n in (reversed(aufgaben) if rueck else aufgaben):
                p,a,b=aufgaben[n]
                if n!=haupt: schreibe(p,a,b)
            if haupt in aufgaben:
                p,a,b=aufgaben[haupt]
                frei(rolle,gruppe,w,scan)
                schreibe(p,halt,b)
            if rolle in ('editor','fahrten'): frei(rolle,gruppe,w,scan)
        except BaseException:
            rueck_ok = True
            for p,b,a in reversed(geaendert):
                try: tausche(p,SHA(b),a)
                except BaseException: rueck_ok = False
            if not rueck and rueck_ok: journal.unlink(missing_ok=True)
            raise
        if rueck: journal.unlink()
    return len(aufgaben)


def main():
    a=argparse.ArgumentParser(description=__doc__)
    a.add_argument('rolle',nargs='?')
    a.add_argument('--zurueck',action='store_true')
    a.add_argument('--los',action='store_true')
    a.add_argument('--ordner',type=Path,default=BASIS)
    x=a.parse_args()
    b=x.ordner.resolve(strict=True)
    e=json.loads((b/'einstellungen.json').read_text(encoding='utf-8-sig'))
    w={k:(Path(e['wurzel'])/d).resolve(strict=True) for k,d in [('W','Werkzeug'),('Z','Zwischenspeicher')]}
    plan=paket(e,b/'original')
    if any(n.startswith('P/') for gruppe in plan.values() for n in gruppe):
        projekt=(Path(e['wurzel'])/'Projekt').resolve(strict=True)
        if projekt!=Path(e['details']['projektlaufwerk']).absolute(): raise ValueError('Projektverbindung geändert')
        w['P']=projekt
    stand=json.loads((b/'stand.json').read_text(encoding='utf-8'))
    if x.los and not x.rolle: a.error('Genau einen Schritt angeben')
    if not x.zurueck:
        for rolle,inhalt in plan.items():
            for n in inhalt:
                if SHA(daten(ziel(w,n)))!=stand[n] and not (b/'sicherung'/(rolle+'.json')).exists():
                    print('Seit Erstlesung verändert, Schritt gesperrt:',rolle,n)
    for r in ([x.rolle] if x.rolle else plan):
        try:
            n=schritt(b,w,plan,stand,r,x.zurueck,x.los)
            print(r,'Rückweg' if x.zurueck else 'Einbau',n,'Dateien','abgeschlossen' if x.los else 'Trockenlauf')
            if x.los:
                wer={'editor':'Fensterwacht, Notizensicherung und F9/F10 nach dem regulären Projektbau','aufnahme':'sprechen.pyw und videoaufnahme.pyw','helferwacht':'helferwacht mit integrierter Rechnerwacht'}.get(r,r if r in WAECHTER else 'kein Dauerwächter, gilt beim nächsten Aufruf')
                print('Kein automatischer Start. Neuer Start erforderlich für',wer)
        except (ValueError,OSError) as exc:
            if x.rolle: raise
            print(r,'gesperrt:',exc)


if __name__=='__main__':
    try: main()
    except (OSError,ValueError,KeyError,RuntimeError) as exc: sys.exit('Kein weiterer Austausch: '+str(exc))

