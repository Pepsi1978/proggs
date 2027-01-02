"""Protokolldatenbank eines Harness: was er tut, was klappte, was nicht, wo genau und warum. Jeder Harness hat seine eigene Datei. Projektfrei, nur Standardbibliothek.
p = Protokoll('…/harness1/protokoll.sqlite')
p.ok('verteiler', 'Aufgaben vergeben', menge=40)                       Gelungenes, je Stunde zusammengezählt
p.fehler('einbau', 'Datei passt nicht', ort='einbau.py:88', ursache='…', folge='…', auftrag='…', schwere='hoch')   → Nummer
with p.schritt('einbau', 'Setzliste übernehmen', auftrag='…'): …          hält Dauer fest und bei einem Absturz genaue Stelle, Aufrufweg und Meldung
p.behoben(nummer, 'was geändert wurde', massnahme='H07')                  kommt derselbe Fehler wieder, gilt er als ZURÜCKGEKEHRT
p.bericht(stunden=24)                                                     Text für die tägliche Selbstprüfung
Derselbe Fehler (Teil, Ort, Meldung ohne Zahlen) ist EIN Eintrag mit Zähler. Einzelne Vorkommen bleiben 14 Tage, Fehler und Maßnahmen für immer. Das Protokoll darf den Harness nie anhalten: Kann es nicht schreiben, geht die Arbeit weiter und der Ausfall wird beim nächsten Mal nachgetragen.
Sparsam: keine KI beteiligt. Gelungenes wird im Speicher gezählt und alle 2 Sekunden gesammelt geschrieben, Fehler sofort. Gelesen wird nur einmal am Tag der kurze Bericht."""
import atexit, contextlib, json, os, re, sqlite3, sys, threading, time, traceback
SCHWERE = ('niedrig', 'mittel', 'hoch'); GEHEIM = re.compile(r'sk-[\w-]{8,}|nvapi-\S+|AIza[\w-]{20,}|(?i:(?:api[_-]?key|token|passwor[dt]|kennwort|secret))\s*[:=]\s*\S+|[\w.+-]+@[\w-]+\.\w{2,}'); HEIM = re.compile(r'(?i)[A-Z]:[/\\]+Users[/\\]+[^/\\\s"\']+|/Users/[^/\s"\']+|/home/[^/\s"\']+')
def sauber(t, n=2000): return HEIM.sub('~', GEHEIM.sub('…', str(t or '')))[:n]
def kern(t): return re.sub(r'0x[0-9a-f]+|\d+', '#', sauber(t))[:160]


class Protokoll:
    def __init__(s, datei, uhr=time.time):
        s.datei, s.uhr, s.schloss, s.nach, s.puffer, s.wecker = str(datei), uhr, threading.RLock(), [], {}, None; atexit.register(s.leeren); os.makedirs(os.path.dirname(os.path.abspath(s.datei)), exist_ok=True)
        s._tu(lambda d: d.executescript('''create table if not exists fehler(nr integer primary key, schluessel text unique, teil text, was text, ort text, ursache text, folge text, schwere text, zustand text, anzahl integer, zuerst real, zuletzt real, behoben real, aenderung text, massnahme text);
            create table if not exists vorkommen(fehler integer, zeit real, auftrag text, beleg text); create index if not exists v_zeit on vorkommen(zeit);
            create table if not exists gelungen(stunde integer, teil text, was text, anzahl integer, sekunden real, primary key(stunde, teil, was));
            create table if not exists aenderung(zeit real, was text, warum text, messzahl text, vorher text, nachher text);'''))
    def _tu(s, f, vorgabe=None, merken=True):
        with s.schloss:
            try:
                with contextlib.closing(sqlite3.connect(s.datei, timeout=10)) as d:
                    d.execute('pragma journal_mode=wal')
                    with d:
                        for g in s.nach: g(d)
                        r = f(d)
                    s.nach.clear(); return r
            except (sqlite3.Error, OSError) as e:
                if merken and len(s.nach) < 500: s.nach.append(f)
                print('PROTOKOLL nicht geschrieben, wird nachgetragen:', type(e).__name__, file=sys.stderr); return vorgabe
    def ok(s, teil, was, menge=1, sekunden=0.):
        k = (int(s.uhr() // 3600), teil, was[:120])
        with s.schloss:
            a = s.puffer.setdefault(k, [0, 0.]); a[0] += menge; a[1] += sekunden
            if s.wecker is None: s.wecker = threading.Timer(2, s.leeren); s.wecker.daemon = True; s.wecker.start()
    def leeren(s):
        with s.schloss:
            L = [(h, t, sauber(w, 120), n, z) for (h, t, w), (n, z) in s.puffer.items()]; s.puffer.clear(); s.wecker = None
        if L: s._tu(lambda d: d.executemany('insert into gelungen values(?,?,?,?,?) on conflict do update set anzahl=anzahl+excluded.anzahl, sekunden=sekunden+excluded.sekunden', L))
    def fehler(s, teil, was, ort='', ursache='', folge='', auftrag='', schwere='mittel', beleg=''):
        assert schwere in SCHWERE; z = s.uhr(); was, ort = sauber(was, 500), sauber(ort, 300); k = '|'.join((teil, re.sub(r':\d+', '', ort), kern(was)))
        def f(d):
            a = d.execute('select nr, zustand from fehler where schluessel=?', (k,)).fetchone()
            if a: nr = a[0]; d.execute("update fehler set anzahl=anzahl+1, zuletzt=?, ort=?, schwere=case when ?='hoch' then 'hoch' else schwere end, ursache=coalesce(nullif(?,''),ursache), folge=coalesce(nullif(?,''),folge), zustand=case when zustand='behoben' then 'zurückgekehrt' else zustand end where nr=?", (z, ort, schwere, sauber(ursache), sauber(folge), nr))
            else: nr = d.execute("insert into fehler(schluessel,teil,was,ort,ursache,folge,schwere,zustand,anzahl,zuerst,zuletzt) values(?,?,?,?,?,?,?,'offen',1,?,?)", (k, teil, was, ort, sauber(ursache), sauber(folge), schwere, z, z)).lastrowid
            if d.execute('select count(*) from vorkommen where fehler=? and zeit>?', (nr, z - 3600)).fetchone()[0] < 20: d.execute('insert into vorkommen values(?,?,?,?)', (nr, z, sauber(auftrag, 200), sauber(beleg, 4000)))      # eine Fehlerflut füllt die Datei nicht
            d.execute('delete from vorkommen where zeit<?', (z - 14 * 86400,)); return nr
        return s._tu(f)
    @contextlib.contextmanager
    def schritt(s, teil, was, auftrag='', schwere='hoch', folge=''):
        ab = time.perf_counter()
        try: yield
        except Exception as e:
            r = traceback.extract_tb(e.__traceback__); q = r[-1]; s.fehler(teil, f'{was}: {type(e).__name__}: {e}', f'{os.path.basename(q.filename)}:{q.lineno} {q.name}', '', folge, auftrag, schwere, ' ← '.join(f'{os.path.basename(x.filename)}:{x.lineno} {x.name}' for x in reversed(r[-8:])) + f' · Zeile: {q.line}'); raise
        else: s.ok(teil, was, 1, time.perf_counter() - ab)
    def behoben(s, nr, aenderung, massnahme=''): s._tu(lambda d: d.execute("update fehler set zustand='behoben', behoben=?, aenderung=?, massnahme=? where nr=?", (s.uhr(), sauber(aenderung), massnahme, nr)))
    def aenderung(s, was, warum='', messzahl='', vorher='', nachher=''): s._tu(lambda d: d.execute('insert into aenderung values(?,?,?,?,?,?)', (s.uhr(), sauber(was), sauber(warum), messzahl, str(vorher), str(nachher))))
    def bericht(s, stunden=24, hoechst=25):
        s.leeren(); z = s.uhr() - stunden * 3600
        def f(d):
            G = d.execute('select teil, sum(anzahl) from gelungen where stunde>=? group by 1 order by 2 desc', (int(z // 3600),)).fetchall(); F = d.execute("select f.nr,f.teil,f.was,f.ort,f.ursache,f.folge,f.schwere,f.zustand,f.anzahl,(select count(*) from vorkommen v where v.fehler=f.nr and v.zeit>=?),f.zuerst>=?,(select beleg from vorkommen v where v.fehler=f.nr order by zeit desc limit 1) from fehler f where f.zuletzt>=? order by f.zustand='zurückgekehrt' desc, f.schwere='hoch' desc, 10 desc", (z, z, z)).fetchall(); B = d.execute("select count(*) from fehler where zustand='behoben' and behoben>=?", (z,)).fetchone()[0]; alt = d.execute("select count(*) from fehler where zustand<>'behoben' and zuletzt<?", (z,)).fetchone()[0]; A = d.execute('select was,messzahl,vorher,nachher from aenderung where zeit>=?', (z,)).fetchall(); return G, F, B, alt, A
        q = s._tu(f, merken=False)
        if not q: return 'PROTOKOLL nicht lesbar'
        G, F, B, alt, A = q; o = [f"PROTOKOLL der letzten {stunden} h: {sum(n for _, n in G)} gelungene Schritte ({', '.join(f'{t} {n}' for t, n in G[:8])}) · {len(F)} Fehlerarten, davon {sum(x[10] for x in F)} neu und {sum(x[7] == 'zurückgekehrt' for x in F)} zurückgekehrt · {B} behoben · {alt} ältere offen"]
        o += [f"#{x[0]} {x[7].upper()} · {x[6]} · {x[1]}: {x[2]} ({x[9]}-mal) · Stelle {x[3] or 'unbekannt'}" + (f' · Ursache: {x[4]}' if x[4] else ' · URSACHE FEHLT') + (f' · Folge: {x[5]}' if x[5] else '') + (f'\n    {x[11][:300]}' if x[11] else '') for x in F[:hoechst]] + ([f'… {len(F) - hoechst} weitere'] if len(F) > hoechst else []) + [f'GEÄNDERT: {a[0]}' + (f' ({a[1]}: {a[2]} → {a[3]})' if a[1] else '') for a in A]
        return '\n'.join(o)


if __name__ == '__main__': sys.stdout.reconfigure(encoding='utf-8'); print(Protokoll(sys.argv[1]).bericht(float(sys.argv[2]) if len(sys.argv) > 2 else 24) if len(sys.argv) > 1 else __doc__)
