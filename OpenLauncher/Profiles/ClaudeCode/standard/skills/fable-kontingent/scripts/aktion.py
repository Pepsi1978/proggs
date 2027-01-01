"""Modell mit eigenem Anteil am Wochenlimit bis 100 % nutzen und dann kostenlos zurücksetzen: rechnen, vorhersagen, merken. Ohne KI, überlebt jeden Neustart.
  aktion.py start --ende 2027-01-06T12:00 [--modell fable] [--deckel 50]   Aktion beginnen (Ende = nächstes wöchentliches Zurücksetzen)
  aktion.py stand [--gesamt 82,9]       Anteil, eigenes Limit, Stand nach dem Zurücksetzen, Tempo, Uhrzeit für 100 %, nötige Helferzahl
  aktion.py eichen 48,65                echten Anteil am Wochenlimit eintragen (aus der Nutzungsanzeige), danach rechnet das Programm genau
  aktion.py auftraege                   Verbrauch und Dauer je Helferauftrag
  aktion.py gemeldet | eingeloest       100 % gemeldet · zurückgesetzt, ab jetzt keine neuen Aufträge
  aktion.py lage                        eine Zeile: läuft eine Aktion, und was ist als Nächstes zu tun
Merker: ~/.claude/state/kontingent_aktion.json, frühere Aktionen: kontingent_aktionen.jsonl. Gewicht je Token: Eingabe 1, Zwischenspeicher schreiben 2 (5 min: 1,25), lesen 0,1, Ausgabe 5."""
import sys, json, glob, os, datetime as d
sys.stdout.reconfigure(encoding='utf-8'); A = sys.argv[1:]; HEIM = os.path.expanduser('~').replace('\\', '/'); ST = HEIM + '/.claude/state/'; M = ST + 'kontingent_aktion.json'; ALT = ST + 'kontingent_aktionen.jsonl'
JE_EINHEIT = 0.1823      # % des Wochenlimits je Million gewichteter Fable-Token, geeicht am 31.12.2026, am 01.01.2027 bei 50,0 % bestätigt (Max-Plan); anderer Plan oder anderes Modell: eichen
def zahl(s): return float(str(s).replace(',', '.').rstrip('% '))
def k(x, n=1): return f'{x:.{n}f}'.replace('.', ',')
def opt(n, v=None): return A[A.index(n) + 1] if n in A and len(A) > A.index(n) + 1 else v
def schreibe(q): os.makedirs(ST, exist_ok=True); open(M + '.neu', 'w', encoding='utf-8').write(json.dumps(q, ensure_ascii=False, indent=1)); os.replace(M + '.neu', M)
def zeit(s): return d.datetime.fromisoformat(s.replace('Z', '+00:00')).astimezone().replace(tzinfo=None)
def gewicht(u):
    c = u.get('cache_creation') or {}; w = c.get('ephemeral_1h_input_tokens', 0) * 2 + c.get('ephemeral_5m_input_tokens', 0) * 1.25 if c else u.get('cache_creation_input_tokens', 0) * 2
    return (u.get('input_tokens', 0) + w + u.get('cache_read_input_tokens', 0) * .1 + u.get('output_tokens', 0) * 5) / 1e6
def verlaeufe(ab):      # alle Profile, alle Projekte, Hauptsitzungen und Helfer
    O = {os.path.realpath(x) for x in [os.environ.get('CLAUDE_CONFIG_DIR') or HEIM + '/.claude', HEIM + '/.claude', *glob.glob(HEIM + '/proggs/OpenLauncher/Profiles/ClaudeCode*/*')] if os.path.isdir(os.path.join(x, 'projects'))}
    D = {os.path.realpath(p) for o in O for m in ('projects/*/*.jsonl', 'projects/*/*/subagents/agent-*.jsonl') for p in glob.glob(os.path.join(o, m))}
    return [p for p in D if d.datetime.fromtimestamp(os.path.getmtime(p)) >= ab]
def lies(modell, ab):      # {Datei: [(Zeit, Gewicht)]}, jede Antwort nur einmal
    R = {}; da = set(); wort = modell.lower().encode()
    for p in verlaeufe(ab):
        r = {}
        with open(p, 'rb') as h:
            for z in h:
                if b'"usage"' not in z or b'"assistant"' not in z or wort not in z.lower(): continue
                try: q = json.loads(z); m = q['message']; t = zeit(q['timestamp'])
                except Exception: continue
                i = m.get('id') or q.get('uuid')
                if t >= ab and modell.lower() in m.get('model', '').lower() and m.get('usage') and i not in da: r[i] = (t, gewicht(m['usage']))
        if r: da |= set(r); R[p] = sorted(r.values())
    return R
def gesamt():      # Wochenlimit aus dem Zwischenspeicher der Statuszeile (jede Minute frisch); sonst None
    if opt('--gesamt'): return zahl(opt('--gesamt'))
    L = [p for p in glob.glob(ST + 'claude-usage-*') if os.path.getsize(p)]
    for p in sorted(L, key=os.path.getmtime, reverse=True):
        try: z = open(p, encoding='utf-8', errors='replace').read().split(); w = [x.split('|') for x in z if x.startswith('7d|')]; alt = d.datetime.now().timestamp() - int(z[0])
        except (ValueError, IndexError, OSError): continue      # halbfertiger Abruf
        if w and alt < 1200: return zahl(w[0][1])
def fenster(q):      # Beginn der laufenden Woche; nach dem Einlösen zählt nur, was danach kam. Ist das Ende vorbei, läuft schon die nächste Woche
    e = d.datetime.fromisoformat(q['ende']); n = d.datetime.now()
    while e <= n: e += d.timedelta(days=7)
    a = e - d.timedelta(days=7); return max(a, d.datetime.fromisoformat(q['eingeloest'])) if q.get('eingeloest') else a, e
def main():
    b = A[0] if A else 'lage'; n = d.datetime.now(); q = json.load(open(M, encoding='utf-8')) if os.path.exists(M) else None
    if b == 'start':
        if not opt('--ende'): sys.exit('Ende fehlt: nächstes wöchentliches Zurücksetzen, zum Beispiel --ende 2027-01-06T12:00')
        if q: open(ALT, 'a', encoding='utf-8').write(json.dumps(q, ensure_ascii=False) + '\n')
        g = q['je_einheit'] if q and q['modell'] == opt('--modell', 'fable') else JE_EINHEIT
        q = dict(modell=opt('--modell', 'fable'), beginn=n.isoformat(timespec='minutes'), ende=d.datetime.fromisoformat(opt('--ende')).isoformat(timespec='minutes'), deckel=zahl(opt('--deckel', 50)), je_einheit=g); schreibe(q); print('Aktion begonnen:', q); return
    if not q: print('Keine Aktion eingetragen. Beginnen: aktion.py start --ende <nächstes Zurücksetzen>'); return
    if b == 'lage':
        print(f"{q['modell']}: " + (f"zurückgesetzt am {q['eingeloest']}, KEINE neuen Aufträge, bis eine neue kostenlose Zurücksetzung da ist" if q.get('eingeloest') else '100 % gemeldet, wartet auf das Zurücksetzen' if q.get('gemeldet') else f"Aktion läuft seit {q['beginn']}, als Nächstes: aktion.py stand")); return
    if b in ('gemeldet', 'eingeloest'): q[b] = opt('--zeit', n.isoformat(timespec='minutes')); schreibe(q); print(b, 'eingetragen'); return
    ab, e = fenster(q); R = lies(q['modell'], ab); alle = sorted(x for L in R.values() for x in L); E = sum(g for _, g in alle)
    if b == 'eichen':
        if not E: sys.exit('Noch kein Verbrauch gefunden: nichts zu eichen')
        q['je_einheit'] = zahl(A[1]) / E; q['geeicht'] = n.isoformat(timespec='minutes'); schreibe(q); print(f"geeicht: {q['je_einheit']:.4f} % je Million gewichteter Token (vorbelegt {JE_EINHEIT})"); return
    f = q['je_einheit']
    if b == 'auftraege':
        for p, L in sorted(R.items(), key=lambda x: x[1][0][0]):
            try: name = json.load(open(p.replace('.jsonl', '.meta.json'), encoding='utf-8')).get('description', '')
            except Exception: name = 'Hauptsitzung' if 'subagents' not in p else ''
            print(f'{L[0][0]:%d.%m. %H:%M} {(L[-1][0] - L[0][0]).total_seconds() / 60:4.0f} min {k(sum(g for _, g in L) * f, 2):>6} %  {name[:80]}')
        print(f'{len(R)} Aufträge, zusammen {k(E * f)} % des Wochenlimits'); return
    an = min(q['deckel'], E * f); eigen = an / q['deckel'] * 100; G = gesamt(); rest = (e - n).total_seconds() / 3600
    st = lambda h: sum(g for t, g in alle if t >= n - d.timedelta(hours=h)) * f / h; tempo = max(st(1), 0)
    print(f"{q['modell']}: {k(an)} von {k(q['deckel'], 0)} % des Wochenlimits = {k(eigen)} % des eigenen Limits (geschätzt{', geeicht ' + q['geeicht'] if q.get('geeicht') else ', noch nicht geeicht'})")
    print('Gesamtes Wochenlimit: ' + (f'{k(G)} % verbraucht, nach dem Zurücksetzen {k(G - an)} %' if G is not None else 'unbekannt, mit --gesamt angeben') + f' · wöchentliches Zurücksetzen {e:%d.%m., %H:%M} Uhr, noch {k(rest, 0)} h')
    if q.get('eingeloest'): print(f"Zurückgesetzt am {q['eingeloest']}: keine neuen Aufträge, bis eine neue kostenlose Zurücksetzung da ist"); return
    offen = q['deckel'] - an
    if offen <= .05: print('100 % ERREICHT (geschätzt): echten Wert ablesen und sofort melden'); return
    print(f'Tempo der letzten Stunde {k(tempo, 2)} % je h: ' + (f'100 % gegen {n + d.timedelta(hours=offen / tempo):%d.%m., %H:%M} Uhr' if tempo > .01 else 'gerade kein Verbrauch') + f'. Ein Helfer braucht rund 1,2 % je h; bis zum Zurücksetzen nötig: {max(1, round(offen / 1.24 / max(rest - 3, .5) + .49))} gleichzeitig')
    if G is not None and G + offen > 98: print(f'ACHTUNG: Gesamt reicht nicht. Bis zu den {k(q["deckel"], 0)} % fehlen noch {k(offen)}, frei sind nur {k(100 - G)}. Andere Claude-Arbeit bremsen oder früher zurücksetzen')
main()
