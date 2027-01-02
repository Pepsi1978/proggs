"""Was können die einzelnen KI-Modelle, und wo sind sie schwach? Projektübergreifende Datenbank, Grundlage für jeden Multi-Agenten-Harness (02.01.2027).
python -X utf8 ki_koennen.py uebersicht                          UEBERSICHT.md neu schreiben und anzeigen
python -X utf8 ki_koennen.py waehle <Fähigkeit> <Stufe 1-5> [--bilder] [--kostenlos] [--projekt P]   beste Modelle mit belegter Trefferquote
python -X utf8 ki_koennen.py melde <Modell> <Fähigkeit> <Stufe> gut|schlecht [Projekt] [Grund]      ein einzelnes geprüftes Ergebnis eintragen
python -X utf8 ki_koennen.py notiz <Modell> staerke|schwaeche|so_fragen <Text>
Aus Programmen: import ki_koennen as k; k.setze(projekt, zeilen) übernimmt den Gesamtstand eines Projekts (ersetzt dessen alten Stand, zählt also nie doppelt) · k.waehle(...) · k.lies()
Nur neutrale Angaben: keine Auftragstexte, Pfade, Namen oder Schlüssel. Das Repo ist öffentlich."""
import json, math, os, re, sys, time
HIER = os.path.dirname(os.path.abspath(__file__)).replace('\\', '/') + '/'; DATEI = os.environ.get('KK_DATEI', HIER + 'koennen.json')
FAEHIGKEITEN = {'ordnen': 'Listen und Tabellen ordnen', 'auswerten': 'Protokolle und Texte auswerten', 'rechnen': 'Rechnen und Logik mit Daten', 'programm_klein': 'Kleine Programme schreiben', 'programm_gross': 'Größere Programme ändern', 'pruefprogramm': 'Prüfprogramme schreiben',
                'widerlegen': 'Behauptungen prüfen und widerlegen', 'codepruefung': 'Fehler in Programmcode finden', 'fehlersuche': 'Fehler ohne Hinweis finden', 'zeitablauf': 'Abläufe über die Zeit verstehen', 'einheiten': 'Einheiten und Größen prüfen', 'verweise': 'Querverweise prüfen',
                'ursache': 'Schwierige Ursachen finden', 'kritisch': 'Falsche Wege und Unlösbares erkennen', 'planung': 'Planen und entwerfen', 'text': 'Deutsche Texte', 'bilder': 'Bilder verstehen', 'video': 'Videos auswerten', 'recherche': 'Internetrecherche', 'grafikprogramm': 'Grafikprogramme', 'automatisieren': 'Abläufe automatisieren',
                'konfiguration': 'Einstellungen', 'zusammenbau': 'Ergebnisse einbauen', 'gestaltung': 'Gestaltung beurteilen', 'raumdaten': 'Raum- und Kartendaten', 'optimieren': 'Leistung optimieren', 'leiten': 'Andere anleiten'}
ZIEL, BELEGT, HINWEIS = .75, 20, 5      # Trefferquote, ab der ein Modell geeignet ist · ab so vielen geprüften Ergebnissen gilt sie als belegt bzw. als Hinweis
VERBOTEN = re.compile(r'[A-Z]:[/\\]|/Users/|@\w+\.|\bsk-[a-z0-9]{2,}-|\bFrank|https?://', re.I)


def lies():
    try:
        with open(DATEI, encoding='utf-8') as h: return json.load(h)
    except FileNotFoundError: return dict(format=1, stand='', modelle={}, messwerte=[])
def schreibe(d):
    for t in re.findall(r'"((?:[^"\\]|\\.)*)"', json.dumps(d, ensure_ascii=False)):
        if VERBOTEN.search(t): raise ValueError('nicht neutral: ' + t[:80])
    d['messwerte'].sort(key=lambda m: (m['modell'], m['faehigkeit'], m['stufe'], m['projekt'], m.get('uebung', False)))      # erst ordnen, dann vergleichen: sonst gilt derselbe Stand in anderer Reihenfolge als neu
    alt = lies(); gleich = {k: v for k, v in alt.items() if k != 'stand'} == {k: v for k, v in d.items() if k != 'stand'}
    if gleich and os.path.exists(DATEI): return False      # nichts Neues: Datei nicht anfassen, sonst meldet Git dauernd Änderungen
    d['stand'] = time.strftime('%d.%m.%Y, %H:%M')
    with open(DATEI + '.neu', 'w', encoding='utf-8', newline='\n') as h: h.write('{\n' + f' "format": 1,\n "stand": {json.dumps(d["stand"])},\n "modelle": {{\n' + ',\n'.join(f'  {json.dumps(k)}: {json.dumps(v, ensure_ascii=False)}' for k, v in sorted(d['modelle'].items())) + '\n },\n "messwerte": [\n' + ',\n'.join('  ' + json.dumps(m, ensure_ascii=False) for m in d['messwerte']) + '\n ]\n}\n')
    os.replace(DATEI + '.neu', DATEI); return True


def pruefe(z):
    if z['faehigkeit'] not in FAEHIGKEITEN: raise ValueError(f'Fähigkeit {z["faehigkeit"]} unbekannt. Es gibt: ' + ', '.join(FAEHIGKEITEN))
    if not 1 <= int(z['stufe']) <= 5 or not 0 <= z['gut'] <= z['geprueft']: raise ValueError(f'Stufe 1 bis 5 und gut <= geprüft: {z}')
def gesperrt(f):      # lesen, ändern, schreiben nur einer zur Zeit
    def h(*a, **k):
        s = DATEI + '.sperre'; ab = time.time()
        while True:
            try: os.close(os.open(s, os.O_CREAT | os.O_EXCL)); break
            except FileExistsError:
                try: alt = time.time() - os.path.getmtime(s) > 60
                except OSError: continue
                if alt: os.path.exists(s) and os.remove(s)
                elif time.time() - ab > 20: raise TimeoutError('Datenbank belegt')
                time.sleep(.05)
        try: return f(*a, **k)
        finally: os.remove(s)
    return h
@gesperrt
def setze(projekt, zeilen, modelle=None):
    """zeilen: [{modell, faehigkeit, stufe, geprueft, gut, uebung?, sekunden?, zuletzt?}] (uebung=True: Probe mit bekannter Lösung statt echter Arbeit) = Gesamtstand des Projekts; modelle: {Kennung: {name, anbieter, kostenlos, bilder, staerken[], schwaechen[], so_fragen[]}}"""
    for z in zeilen: pruefe(z)
    d = lies(); d['messwerte'] = [m for m in d['messwerte'] if m['projekt'] != projekt] + [dict(projekt=projekt, **z) for z in zeilen]
    for k, v in (modelle or {}).items():
        a = d['modelle'].setdefault(k, {}); q = a.setdefault('quellen', {})[projekt] = {f: w for f, w in v.items() if isinstance(w, list)}; a.update({f: w for f, w in v.items() if not isinstance(w, list)})
        for f in {f for x in a['quellen'].values() for f in x} | set(q): a[f] = list(dict.fromkeys(w for x in a['quellen'].values() for w in x.get(f, [])))      # je Projekt abgelegt: Aufgehobenes verschwindet wieder
    for z in zeilen: d['modelle'].setdefault(z['modell'], dict(name=z['modell']))
    return schreibe(d)
@gesperrt
def melde(modell, faehigkeit, stufe, gut, projekt='einzeln', grund=''):
    d = lies(); z = next((m for m in d['messwerte'] if (m['projekt'], m['modell'], m['faehigkeit'], m['stufe'], m.get('uebung', False)) == (projekt, modell, faehigkeit, int(stufe), False)), None)
    if not z: z = dict(projekt=projekt, modell=modell, faehigkeit=faehigkeit, stufe=int(stufe), geprueft=0, gut=0); d['messwerte'].append(z)
    z['geprueft'] += 1; z['gut'] += bool(gut); z['zuletzt'] = time.strftime('%d.%m.%Y'); pruefe(z); d['modelle'].setdefault(modell, dict(name=modell))
    if grund and not gut: _eigen(d['modelle'][modell], 'schwaechen', grund[:160])
    schreibe(d); return z


def _eigen(v, f, text): v.setdefault('quellen', {}).setdefault('einzeln', {}).setdefault(f, []).append(text); v[f] = list(dict.fromkeys(v.get(f, []) + [text]))
def sicher(g, n, z=1.28):      # vorsichtige Quote (untere Grenze nach Wilson, 90 %): wenige Treffer zählen weniger als viele
    if not n: return 0.
    p = g / n; return (p + z * z / (2 * n) - z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n))) / (1 + z * z / n)
def waehle(faehigkeit, stufe, bilder=False, kostenlos=False, projekt=None):
    """Beste zuerst. Schwereres gekonnt zählt für Leichteres mit, Leichteres nie für Schwereres. Entscheidend sind Ergebnisse aus ECHTER Arbeit; gute Übungen allein machen ein Modell nur zum Kandidaten (am 02.01.2027 fanden kleine Modelle in Übungen fast jeden Fehler, in echtem Code kaum einen)"""
    if faehigkeit not in FAEHIGKEITEN: raise ValueError('Fähigkeit unbekannt. Es gibt: ' + ', '.join(FAEHIGKEITEN))
    d = lies(); S = {}; T = {}
    for m in d['messwerte']:
        if m['faehigkeit'] == faehigkeit and m['stufe'] >= int(stufe) and (not projekt or m['projekt'] == projekt): s = T.setdefault(m['modell'], {}).setdefault(m['stufe'], [0, 0, 0, 0, 0]); s[4] += bool(m.get('vorbehalt')) * m['geprueft']; i = 2 * bool(m.get('uebung')); s[i] += m['gut']; s[i + 1] += m['geprueft']
    for k, Z in T.items():      # Prüfung W08: Fehlschläge auf schwereren Stufen dürfen nie gegen die leichtere zählen; die Steuerung schiebt ja jedes Modell hoch, bis es scheitert. Genommen wird der Bereich ab der gefragten Stufe mit der besten vorsichtigen Quote
        B = [[sum(v[i] for s, v in Z.items() if s <= t) for i in range(5)] for t in sorted(Z)]; e = [max(B, key=lambda b: (b[i + 1] >= HINWEIS, sicher(b[i], b[i + 1]))) for i in (0, 2)]; S[k] = [e[0][0], e[0][1], e[1][2], e[1][3], e[0][4]]
    L = []
    for k, (g, n, ug, un, vb) in S.items():
        v = d['modelle'].get(k, {}); ueb = n < HINWEIS and un >= HINWEIS
        if ueb: g, n = ug, un
        if bilder and not v.get('bilder') or kostenlos and not v.get('kostenlos') or faehigkeit in v.get('nie', []) or not n: continue
        L.append(dict(modell=k, name=v.get('name', k), quote=round(g / n, 2), vorsichtig=round(sicher(g, n), 2), geprueft=n, uebung=f'{ug} von {un}' if un else '', vorbehalt=not ueb and vb > n / 2, beleg='nur Übung' if ueb else 'belegt' if n >= BELEGT else 'Hinweis' if n >= HINWEIS else 'zu wenig', geeignet=g / n >= ZIEL and n >= HINWEIS and not ueb, kandidat=ueb and g / n >= ZIEL or not ueb and vb > n / 2 and g / n < ZIEL and un >= HINWEIS and ug / un >= ZIEL))
    return sorted(L, key=lambda x: (not x['geeignet'], not x['kandidat'], -x['vorsichtig']))


def ziel_stand():
    """(erreicht, gewertet, [(Name, Fähigkeit, Quote, n)] unter dem Ziel): je Modell und Fähigkeit nur echte Arbeit ohne Vorbehalt, ab BELEGT Ergebnissen"""
    d = lies(); S = {}
    for m in d['messwerte']:
        if not m.get('uebung') and not m.get('vorbehalt'): s = S.setdefault((m['modell'], m['faehigkeit']), [0, 0]); s[0] += m['gut']; s[1] += m['geprueft']
    W = [(d['modelle'].get(k, {}).get('name', k), FAEHIGKEITEN[f], g / n, n) for (k, f), (g, n) in S.items() if n >= BELEGT]; return sum(q >= ZIEL for _, _, q, _ in W), len(W), sorted((x for x in W if x[2] < ZIEL), key=lambda x: x[2])


def uebersicht():
    d = lies(); o = ['# Was können die KI-Modelle?', '', f'Stand {d["stand"]} Uhr, {sum(m["geprueft"] for m in d["messwerte"])} geprüfte Ergebnisse aus {len({m["projekt"] for m in d["messwerte"]})} Projekt(en). Wird von `ki_koennen.py` geschrieben, nicht von Hand ändern.', '',
                     f'„geeignet“ heißt: mindestens {ZIEL:.0%} der geprüften Ergebnisse waren gut. Ab {BELEGT} Ergebnissen gilt das als belegt, ab {HINWEIS} als Hinweis, darunter zählt es nicht. Entscheidend ist echte Arbeit; wer nur in Übungen gut war, steht als Kandidat da. „Unter Vorbehalt“ heißt: Das Modell hatte damals oft nicht alle nötigen Unterlagen, das Ergebnis ist kein Urteil und wird mit vollständigen Unterlagen wiederholt. Stufe 1 ist leicht, 5 sehr schwer.'.replace('75%', '75 %'), '', '## Wer eignet sich wofür?', '', '| Fähigkeit | geeignet in echter Arbeit (Trefferquote, geprüfte Ergebnisse) | Kandidaten (nur in Übungen gut oder zu wiederholen) | eher nicht |', '|---|---|---|---|']
    w = lambda x: f'{x["name"]} {100 * x["quote"]:.0f} % ({x["geprueft"]}{", nur Hinweis" if x["beleg"] == "Hinweis" else ""}{", unter Vorbehalt" if x["vorbehalt"] else ""})'
    for f, n in FAEHIGKEITEN.items():
        L = waehle(f, 1)
        if L: o.append(f'| {n} | ' + (', '.join(w(x) for x in L if x['geeignet'])[:600] or '–') + ' | ' + (', '.join(w(x) for x in L if x['kandidat'])[:500] or '–') + ' | ' + (', '.join(w(x) for x in L if not x['geeignet'] and not x['kandidat'] and x['geprueft'] >= HINWEIS)[:400] or '–') + ' |')
    o += ['', '## Die Modelle im Einzelnen', '']
    for k, v in sorted(d['modelle'].items(), key=lambda x: x[1].get('name', x[0])):
        M = [m for m in d['messwerte'] if m['modell'] == k]; T = {}
        for m in M: t = T.setdefault((m['faehigkeit'], m['stufe'], bool(m.get('uebung'))), [0, 0]); t[0] += m['gut']; t[1] += m['geprueft']
        if not (T or v.get('staerken') or v.get('schwaechen')): continue
        o += [f'### {v.get("name", k)} (`{k}`)', f'{v.get("anbieter", "Anbieter unbekannt")}, {"kostenlos" if v.get("kostenlos") else "Abo"}' + (', versteht Bilder' if v.get('bilder') else '') + '.']
        o += [f'- **{n}:** ' + '; '.join(v[f]) for f, n in (('staerken', 'Stärken'), ('schwaechen', 'Schwächen'), ('so_fragen', 'So fragen')) if v.get(f)]
        if v.get('nie'): o.append('- **Nie einsetzen für:** ' + ', '.join(FAEHIGKEITEN.get(x, x) for x in v['nie']))
        if T: o.append('- **Gemessen:** ' + ' · '.join(f'{FAEHIGKEITEN[f]}, Stufe {s}{" (Übung)" if u else ""}: {g} von {n}' for (f, s, u), (g, n) in sorted(T.items(), key=lambda x: -x[1][1])))
        o.append('')
    with open(os.path.dirname(DATEI) + '/UEBERSICHT.md', 'w', encoding='utf-8', newline='\n') as h: h.write('\n'.join(o).rstrip() + '\n')
    return '\n'.join(o)


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8'); a = sys.argv[1:]; was = a[0] if a else ''
    if was == 'uebersicht': print(uebersicht())
    elif was == 'waehle' and len(a) >= 3: [print(f"{x['name']:26} {100 * x['quote']:3.0f} % von {x['geprueft']:4} · {x['beleg']}{' · geeignet' if x['geeignet'] else ' · Kandidat' if x['kandidat'] else ''}") for x in waehle(a[1], a[2], '--bilder' in a, '--kostenlos' in a, a[a.index('--projekt') + 1] if '--projekt' in a else None)] or print('noch keine Erfahrung')
    elif was == 'melde' and len(a) >= 5 and a[4] in ('gut', 'schlecht'): print(melde(a[1], a[2], a[3], a[4] == 'gut', a[5] if len(a) > 5 else 'einzeln', ' '.join(a[6:])))
    elif was == 'notiz' and len(a) >= 4 and a[2] in ('staerke', 'schwaeche', 'so_fragen'): d = lies(); _eigen(d['modelle'].setdefault(a[1], dict(name=a[1])), dict(staerke='staerken', schwaeche='schwaechen').get(a[2], a[2]), ' '.join(a[3:])[:200]); schreibe(d); print('eingetragen')
    else: print(__doc__)
