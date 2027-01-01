"""Seite der Morgenansicht: immer derselbe Aufbau in zehn Teilen, und die Prüfung ihres Inhalts.
pruefe(A) -> (Lücken, Hinweise); baue(A, Zielordner, Dateiname, Entwurf) -> Pfad. A = Inhalt einer Ausgabe, Felder siehe FELDER. Kein Netz, alle Bilder liegen neben der Seite."""
import html, json, os, re, shutil, subprocess, time
from concurrent.futures import ThreadPoolExecutor
from fractions import Fraction
from PIL import Image
FELDER = '''kurz       genau drei Sätze für den Kopf
nacht      [{satz, vorher?, nachher?, dazu die Pflichtfelder der Bildpaare}]  über Nacht verbessert, je Punkt ein Satz, wenn möglich mit Bildpaar
vergleiche [{name, text, vorher, nachher, name_vorher, name_nachher, anders, vorher_satz?}]  Bildpaare, gleiche Kamera, mindestens 2560 breit
           Pflicht je Paar (auch in nacht): name_vorher und name_nachher (wenige Worte), anders (EIN Satz, was am Nachher-Bild anders ist)
videos     [{name, text, datei, einstellung, fps?}]  ein bis zwei, kurz, ohne Ton
fps        {satz, orte: [{ort, gestern, heute, hinweis?}]}  Zahl oder null (= nicht gemessen)
bestaetigen [{id, frage, text?, antworten: [..]}]  nur, was allein der Nutzer entscheiden oder tun kann
offen      {satz, punkte: [{text, stand}]}  in Reihenfolge
helfer     {satz, zeilen: [[Modell, Aufträge, gut, schlecht, Kosten]], ohne: [..], ersparnis: {satz, zeilen: [[..]]}}
reviews    {satz, zeilen: [[..]]}
start      {schritte: [..], anleitung: Markdown}
Ein Eintrag mit "roh": true ist nur vorgeschlagen und muss erst in einen Satz für den Nutzer gefasst werden.'''
TEILE = (('nacht', 'Über Nacht verbessert', 'Über Nacht ist nichts fertig geworden, das du schon sehen kannst.'), ('vergleiche', 'Vorher und nachher', 'Heute gibt es keine neuen Bildvergleiche.'),
         ('videos', 'Kurze Videos', 'Heute gibt es kein neues Video.'), ('fps', 'So flüssig läuft es', 'Seit gestern wurde nichts neu gemessen.'),
         ('bestaetigen', 'Bitte bestätige', 'Heute brauche ich nichts von dir.'), ('offen', 'Was noch offen ist', 'Die Liste der offenen Aufgaben fehlt heute.'),
         ('helfer', 'Was die KI-Helfer geleistet haben', 'Die Zahlen der Helfer konnte ich heute nicht lesen.'), ('reviews', 'Prüfung des Programmcodes', 'In den letzten 24 Stunden wurde keine Prüfung abgeschlossen.'), ('start', 'So startest du', 'Die Startanleitung fehlt heute.'))
# Fachwörter, die nur mit einer Erklärung in Klammern direkt dahinter erlaubt sind, und Schreibweisen, die sich schlecht vorlesen lassen
SPERRE = ('Shader', 'Nanite', 'Lumen', 'RVT', 'LOD', 'Mip', 'Voxel', 'Tessellierung', 'Kachelspeicher', 'Drawcall', 'Draw Call', 'Commit', 'Cvar', 'Instanz', 'Instanzen', 'Streaming', 'Culling', 'VSM', 'Payload', 'Hook', 'Stash', 'Stub', 'Deploy', 'Backend', 'Frametime', 'GPU', 'CPU', 'VRAM', 'PCIe')
MUSTER = ((r'\bT\d{3}[A-Z]?\b', 'interne Nummer'), (r'\b[a-z]+\.[A-Z]\w+\.?\w*', 'Schalter aus der Engine'), (r'\d\s?ms\b', 'Millisekunden statt fps'), (r'\s[–—]\s', 'Gedankenstrich'), (r'\b\w+\.(?:py|sh|json|md|log|cpp)\b', 'Dateiname'))
AUTO = re.compile(r'heck|kennz|front|auto|c-?hr(?![a-z])|nummernschild', re.I)


def paare(A): return [p for p in A.get('nacht') or [] if p.get('vorher') and p.get('nachher')] + list(A.get('vergleiche') or [])
def bilder(A): return [p[k] for p in paare(A) for k in ('vorher', 'nachher')]
def gesehen_marke(A): return sorted(f'{b}|{os.path.getmtime(b):.0f}' for b in bilder(A) if os.path.exists(b))


def film(p):
    q = json.loads(subprocess.run(['ffprobe', '-v', 'error', '-show_streams', '-of', 'json', p], capture_output=True, text=True, encoding='utf-8', timeout=30).stdout or '{}').get('streams', [])
    v = next((s for s in q if s.get('codec_type') == 'video'), {}); z = lambda k: float(Fraction(v[k])) if v.get(k, '0/0') != '0/0' else 0
    m, r = z('avg_frame_rate'), z('r_frame_rate'); return dict(breite=v.get('width', 0), dauer=float(v.get('duration', 0)), ton=any(s.get('codec_type') == 'audio' for s in q), fps=m if r - m > 1 else 0)      # nur bei variabler Bildrate sind es echte fps


def texte(A):
    """Alles, was auf der Seite gelesen wird -> [(Ort, Text)]"""
    a = [('Kopf', s) for s in A.get('kurz') or []] + [('Über Nacht', p.get('satz', '')) for p in A.get('nacht') or []]
    for p in A.get('vergleiche') or []: a += [('Bildvergleich', p.get(k) or '') for k in ('name', 'text')]
    for p in paare(A): a += [('Bildbeschriftung', p.get(k) or '') for k in ('name_vorher', 'name_nachher', 'anders', 'vorher_satz')]
    for p in A.get('videos') or []: a += [('Video', p.get(k) or '') for k in ('name', 'text', 'einstellung')]
    f = A.get('fps') or {}; a += [('fps', f.get('satz') or '')] + [('fps', f"{o.get('ort', '')} {o.get('hinweis') or ''}") for o in f.get('orte') or []]
    for p in A.get('bestaetigen') or []: a += [('Bitte bestätige', ' '.join([p.get('frage', ''), p.get('text') or ''] + list(p.get('antworten') or [])))]
    o = A.get('offen') or {}; return a + [('Offen', o.get('satz') or '')] + [('Offen', p.get('text', '')) for p in o.get('punkte') or []] + [('Start', s) for s in (A.get('start') or {}).get('schritte') or []]


def pruefe(A):
    L = []; H = []
    if len(A.get('kurz') or []) != 3: L.append(f'Kopf: genau drei Sätze nötig, da sind {len(A.get("kurz") or [])}')
    for k, n, _ in TEILE:
        d = A.get(k); leer = not d or isinstance(d, dict) and not any(d.get(x) for x in ('orte', 'punkte', 'zeilen', 'schritte'))
        if leer: (L if k in ('vergleiche', 'offen', 'helfer', 'start') else H).append(f'{n}: kein Inhalt' + ('' if k in ('vergleiche', 'offen', 'helfer', 'start') else ', dort steht ein ehrlicher Satz'))
    n = len(paare(A))
    if n < 4: L.append(f'nur {n} Bildvergleiche mit Schieberegler, mindestens vier nötig')
    for p in paare(A):
        n_ = p.get('name') or p.get('satz') or '?'; f_ = [k for k in ('name_vorher', 'name_nachher', 'anders') if not str(p.get(k) or '').strip()]
        if f_: L.append(f'Bildpaar „{n_[:60]}“: Pflichtangaben fehlen: {", ".join(f_)}')
        elif re.search(r'[.!?]\s+\S', p['anders'].strip()): L.append(f'Bildpaar „{n_[:60]}“: „anders“ soll genau ein Satz sein')
        g = []
        for b in (p['vorher'], p['nachher']):
            if not os.path.exists(b): L.append(f'Bild fehlt: {b}'); continue
            g.append(Image.open(b).size)
            if g[-1][0] < 2560: L.append(f'Bild nur {g[-1][0]} breit, mindestens 2560: {b}')
            if AUTO.search(os.path.basename(b)): L.append(f'Kennzeichenregel: Dateiname deutet auf ein Auto hin: {b}')
        if len(g) == 2 and g[0] != g[1]: L.append(f'Bildpaar verschieden groß, der Regler würde springen: {p["vorher"]}')
    if bilder(A) and A.get('bilder_gesehen') != gesehen_marke(A): L.append('Bilder noch nicht einzeln angesehen (Autoheck, Autofront, Kennzeichen): ansehen, dann „ansicht.py gesehen“')
    V = A.get('videos') or []
    if len(V) > 2: L.append(f'{len(V)} Videos, höchstens zwei')
    for v in V:
        if not os.path.exists(v.get('datei', '')): L.append(f'Video fehlt: {v.get("datei")}'); continue
        q = film(v['datei'])
        if q['ton']: L.append(f'Video hat Ton: {v["datei"]}')
        if q['dauer'] > 40: L.append(f'Video zu lang ({q["dauer"]:.0f} s): {v["datei"]}')
        if not (v.get('fps') or q['fps']): L.append(f'echte fps fehlen (Film mit fester Bildrate, Feld fps eintragen): {v["datei"]}')
        if q['breite'] < 3840: H.append(f'Video nicht in 4K: {v["datei"]}')
    for o in (A.get('fps') or {}).get('orte') or []:
        if o.get('heute') is None: H.append(f'fps: {o.get("ort")} heute nicht gemessen')
    roh = [(k, x) for k in ('nacht', 'bestaetigen') for x in A.get(k) or [] if x.get('roh')] + [('offen', x) for x in (A.get('offen') or {}).get('punkte') or [] if x.get('roh')]
    if roh: L.append(f'{len(roh)} Einträge sind noch Rohtext (' + ', '.join(f'{sum(a == k for a, _ in roh)} in {k}' for k in dict.fromkeys(a for a, _ in roh)) + '): in einen Satz fassen und "roh" entfernen, oder streichen')
    heil = {id(x) for _, x in roh}; B = {**A, 'nacht': [x for x in A.get('nacht') or [] if id(x) not in heil], 'bestaetigen': [x for x in A.get('bestaetigen') or [] if id(x) not in heil], 'offen': {**(A.get('offen') or {}), 'punkte': [x for x in (A.get('offen') or {}).get('punkte') or [] if id(x) not in heil]}}
    T = texte(B); alles = ' '.join(t for _, t in T)
    for w in SPERRE:
        m = re.search(r'(?<!\w)' + re.escape(w) + r'(?!\w)(\s\()?', alles)
        if m and not m[1]: L.append(f'Fachwort ohne Erklärung: „{w}“ in {next(o for o, t in T if re.search(r"(?<!\w)" + re.escape(w) + r"(?!\w)", t))}')
    for m, n in MUSTER:
        for o, t in T:
            if q := re.search(m, t): L.append(f'{n} in {o}: „{q[0].strip()}“'); break
    return list(dict.fromkeys(L)), list(dict.fromkeys(H))


e = lambda x: html.escape(str(x))
def zahl(x): return f'{x:.1f}'.replace('.', ',') if isinstance(x, float) else f'{x:,}'.replace(',', '.') if isinstance(x, int) else str(x)
def zelle(x): return f'{e(x[0])}<small>{e(x[1])}</small>' if isinstance(x, (tuple, list)) else e(zahl(x))      # zweite Angabe klein darunter


def tabelle(kopf, Z, art=''):      # erste Spalte Text, weitere rechtsbündig, außer sie stehen in art mit l
    k = lambda i: '' if i == 0 or i < len(art) and art[i] == 'l' else ' class="r"'
    return '<div class="tab"><table><thead><tr>' + ''.join(f'<th{k(i)}>{e(x)}</th>' for i, x in enumerate(kopf)) + '</tr></thead><tbody>' + ''.join('<tr>' + ''.join(f'<td{k(i)}>{zelle(x)}</td>' for i, x in enumerate(z)) + '</tr>' for z in Z) + '</tbody></table></div>'


def md(t):
    o = []; auf = False; fett = lambda s: re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', e(s))
    for l in t.splitlines():
        m = re.match(r'\d+\. (.*)', l)
        if auf and not m: o.append('</ol>'); auf = False
        if l.startswith('#'): o.append(f'<h3>{e(l.lstrip("# "))}</h3>')
        elif m: auf or o.append('<ol>'); auf = True; o.append(f'<li>{fett(m[1])}</li>')
        elif l.strip(): o.append(f'<p>{fett(l)}</p>')
    return ''.join(o) + ('</ol>' if auf else '')


def punktlos(t): return str(t or '').strip().rstrip('.')
def satz(t): t = str(t or '').strip(); return t if not t or t[-1] in '.!?' else t + '.'


def paar(p, a, b, i):
    return (f'<figure><div class="paar" role="slider" tabindex="0" aria-label="{e(p.get("name") or p.get("satz") or "Bildvergleich")}: vorher und nachher" aria-valuemin="0" aria-valuemax="100" aria-valuenow="50" data-nr="{i}" data-v="{e(punktlos(p.get("name_vorher")) or "Name fehlt")}" data-n="{e(punktlos(p.get("name_nachher")) or "Name fehlt")}" data-a="{e(satz(p.get("anders")) or "Angabe fehlt.")}" data-s="{e(satz(p.get("vorher_satz")))}" data-titel="{e(p.get("name") or p.get("satz"))}">'
            f'<img src="{b}" alt="Nachher" loading="lazy" decoding="async" draggable="false"><img class="vor" src="{a}" alt="Vorher" loading="lazy" decoding="async" draggable="false"><span class="griff" aria-hidden="true"></span>'
            f'<span class="schild v"><b>VORHER</b><i>{e(p.get("name_vorher") or "")}</i></span><span class="schild n"><b>NACHHER</b><i>{e(p.get("name_nachher") or "")}</i></span></div>'
            f'<figcaption><p class="siehst"></p><div class="nur"><button type="button" class="nv">Nur vorher</button><button type="button" class="nn">Nur nachher</button></div></figcaption></figure>')


def baue(A, ordner, name, entwurf=False, dienst='http://127.0.0.1:8795/', sprich=''):
    """Kopiert Bilder und Videos neben die Seite (bilder/JJJJMMTT), schreibt die Seite. Datum und Uhrzeit kommen immer von der Systemuhr"""
    t = time.localtime(); tag = ('Montag', 'Dienstag', 'Mittwoch', 'Donnerstag', 'Freitag', 'Samstag', 'Sonntag')[t.tm_wday]; u = 'bilder/' + re.sub(r'\W', '', A.get('bilderordner') or time.strftime('%Y%m%d', t)) + '/'; os.makedirs(ordner + u, exist_ok=True); weg = {}; arbeit = []
    def lege(q, art):
        if q in weg: return weg[q]
        n = re.sub(r'[^A-Za-z0-9_-]', '_', os.path.splitext(os.path.basename(q))[0]); z = u + n + art; k = 2
        while z in weg.values(): z = f'{u}{n}_{k}{art}'; k += 1
        weg[q] = z; arbeit.append((q, ordner + z)); return z
    def kopiere(a):
        q, z = a
        if os.path.exists(z) and os.path.getmtime(z) >= os.path.getmtime(q): return
        if z.endswith('.mp4'): shutil.copyfile(q, z); subprocess.run(['ffmpeg', '-hide_banner', '-loglevel', 'error', '-y', '-ss', '1', '-i', q, '-frames:v', '1', '-vf', 'scale=1920:-2', '-q:v', '3', z[:-4] + '_start.jpg'], timeout=40)
        elif z.endswith('.jpg'): Image.open(q).convert('RGB').save(z, quality=93, subsampling=0)
    nr = [0]
    def p_(p):
        if not (p.get('vorher') and p.get('nachher')) or not all(os.path.exists(p[k]) for k in ('vorher', 'nachher')): return ''
        nr[0] += 1; return paar(p, lege(p['vorher'], '.jpg'), lege(p['nachher'], '.jpg'), nr[0] - 1)
    T = {}
    T['nacht'] = ''.join(f'<article class="punkt"><p>{e(p["satz"])}</p>{p_(p)}</article>' for p in A.get('nacht') or [] if p.get('satz'))
    T['vergleiche'] = ''.join(f'<article class="punkt"><h3>{e(p["name"])}</h3><p>{e(p.get("text") or "")}</p>{b}</article>' for p in A.get('vergleiche') or [] if (b := p_(p)))
    if T['vergleiche']: T['vergleiche'] = '<p class="leise">Zieh den Regler mit Maus oder Finger, oder nimm die Pfeiltasten. Unter dem Bild steht immer, was du gerade siehst. Ein Klick aufs Bild zeigt es im Vollbild.</p>' + T['vergleiche']
    for v in A.get('videos') or []:
        if not os.path.exists(v.get('datei', '')): continue
        q = film(v['datei']); z = lege(v['datei'], '.mp4'); f = v.get('fps') or q['fps']
        T['videos'] = T.get('videos', '') + f'<article class="punkt"><h3>{e(v["name"])}</h3><p>{e(v.get("text") or "")}</p><video controls muted playsinline loop preload="metadata" poster="{z[:-4]}_start.jpg" src="{z}"></video><p class="leise">' + (f'<b>{f:.0f} echte fps</b>, ohne Zwischenbilder. ' if f else '') + f'{e(v.get("einstellung") or "")} Ohne Ton, {q["dauer"]:.0f} Sekunden.</p></article>'
    f = A.get('fps') or {}; d = lambda a, b: '' if a is None or b is None else ('unverändert' if abs(b - a) < .5 else f'{b - a:+.1f}'.replace('.', ',').replace('-', '−')); w = lambda x: 'nicht gemessen' if x is None else float(x)
    if f.get('orte'): T['fps'] = f'<p>{e(f.get("satz") or "")}</p>' + tabelle(('Ort', 'Gestern', 'Heute', 'Unterschied'), [((o['ort'], o['hinweis']) if o.get('hinweis') else o['ort'], w(o.get('gestern')), w(o.get('heute')), d(o.get('gestern'), o.get('heute'))) for o in f['orte']]) + '<p class="leise">Alle Werte sind echte Bilder pro Sekunde, ohne Zwischenbilder.</p>'
    T['bestaetigen'] = ''.join(f'<article class="frage" data-id="{e(q["id"])}" data-frage="{e(q["frage"])}"><h3>{e(q["frage"])}</h3>' + (f'<p>{e(q["text"])}</p>' if q.get('text') else '') + '<div class="wahl">' + ''.join(f'<button type="button" aria-pressed="false">{e(x)}</button>' for x in q.get('antworten') or []) + '</div><div class="eigen"><input type="text" aria-label="Eigene Antwort" placeholder="Oder mit eigenen Worten"><button type="button" class="mik" hidden></button><button type="button" class="ab">Abschicken</button></div><p class="melde" role="status"></p></article>' for q in A.get('bestaetigen') or [])
    o = A.get('offen') or {}
    if o.get('punkte'): T['offen'] = f'<p>{e(o.get("satz") or "")}</p><ol class="offen">' + ''.join(f'<li><span>{e(x["text"])}</span><em>{e(x.get("stand") or "offen")}</em></li>' for x in o['punkte']) + '</ol>'
    h = A.get('helfer') or {}
    if h.get('zeilen'):
        s = h.get('ersparnis') or {}; T['helfer'] = f'<p>{e(h.get("satz") or "")}</p>' + tabelle(('Modell', 'Aufträge', 'geprüft: gut', 'schlecht'), [[(z[0], z[4])] + list(z[1:4]) for z in h['zeilen']]) + (f'<p class="leise">Ohne Auftrag in dieser Zeit: {e(", ".join(h["ohne"]))}.</p>' if h.get('ohne') else '') + (f'<h3>Ersparte Arbeit</h3><p>{e(s["satz"])}</p>' + tabelle(('Helfer', 'Aufträge', 'gesparte Arbeit'), s['zeilen']) if s.get('zeilen') else '') + (f'<p class="leise">{e(h["fuss"])}</p>' if h.get('fuss') else '')
    r = A.get('reviews') or {}
    if r.get('zeilen'): T['reviews'] = f'<p>{e(r.get("satz") or "")}</p>' + tabelle(('Zeit', 'Gefunden', 'Echt', 'Behoben', 'Schwerster Fund'), r['zeilen'], 'lrrrl')
    s = A.get('start') or {}
    if s.get('schritte'): T['start'] = '<ol class="schritte">' + ''.join(f'<li>{e(x)}</li>' for x in s['schritte']) + '</ol>' + (f'<details><summary>Die ganze Spielanleitung</summary>{md(s["anleitung"])}</details>' if s.get('anleitung') else '')
    with ThreadPoolExecutor(6) as x: list(x.map(kopiere, arbeit))
    titel = A.get('titel') or 'Guten Morgen'; anker = [(k, n) for k, n, _ in TEILE if k in ('nacht', 'vergleiche', 'fps', 'bestaetigen', 'offen', 'start')]
    seite = (HUELLE.replace('@@TITEL@@', e(titel)).replace('@@ERSTELLT@@', f'Erstellt am {tag}, {time.strftime("%d.%m.%Y", t)}, um {time.strftime("%H:%M", t)} Uhr').replace('@@ENTWURF@@', '<p class="entwurf">Entwurf zum Ansehen, noch nicht die fertige Morgenansicht</p>' if entwurf else '')
             .replace('@@KURZ@@', ''.join(f'<p>{e(x)}</p>' for x in A.get('kurz') or ['Die Zusammenfassung fehlt noch.'])).replace('@@LEISTE@@', ''.join(f'<a href="#{k}">{e(n)}</a>' for k, n in anker))
             .replace('@@TEILE@@', ''.join(f'<section id="{k}"><h2>{e(n)}</h2>{T.get(k) or f"<p>{e(x)}</p>"}</section>' for k, n, x in TEILE)).replace('@@DIENST@@', dienst).replace('@@TAG@@', A.get('datum') or time.strftime('%d.%m.%Y', t)).replace('@@SPRICH@@', f'<script src="{e(sprich)}"></script>' if sprich else ''))
    z = ordner + name; open(z + '.neu', 'w', encoding='utf-8', newline='\n').write(seite); os.replace(z + '.neu', z); return z


HUELLE = r'''<!doctype html>
<html lang="de"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>@@TITEL@@</title><style>
:root{--grund:#edf1ef;--blatt:#fff;--tinte:#13231f;--leise:#4a5d57;--linie:#c8d3ce;--see:#1d4b5e;--gold:#a8650f;color-scheme:light dark}
@media(prefers-color-scheme:dark){:root{--grund:#0f1816;--blatt:#172320;--tinte:#e6eeea;--leise:#a9bab3;--linie:#2f403a;--see:#8ec3d8;--gold:#e3a550}}
*{box-sizing:border-box}html{scroll-behavior:smooth}@media(prefers-reduced-motion:reduce){html{scroll-behavior:auto}}
body{margin:0;background:var(--grund);color:var(--tinte);font:20px/1.6 "Segoe UI Variable Text","Segoe UI",system-ui,sans-serif}
h1,h2,h3{font-family:"Segoe UI Variable Display","Segoe UI",system-ui,sans-serif;line-height:1.15;margin:0;text-wrap:balance}
header,section{padding:0 clamp(18px,4vw,72px)}header{padding-top:clamp(34px,7vh,84px)}section{padding-top:clamp(64px,10vh,112px)}section:last-child{padding-bottom:110px}
h1{font-size:clamp(40px,6vw,80px);font-weight:650;letter-spacing:-.02em}h2{font-size:clamp(31px,3.8vw,48px);font-weight:640;letter-spacing:-.012em}h3{font-size:clamp(23px,2vw,28px);font-weight:620}
p{margin:14px 0 0;max-width:66ch}.erstellt{color:var(--leise);font-weight:600;margin-top:12px}.entwurf{display:inline-block;background:var(--gold);color:var(--grund);font-weight:650;padding:6px 14px;border-radius:6px}.leise{color:var(--leise);font-size:17px}
#kurz{margin-top:26px;font-size:clamp(21px,1.7vw,26px);line-height:1.5}#leiste{display:flex;flex-wrap:wrap;gap:8px 26px;margin-top:30px;padding-top:16px;border-top:2px solid var(--tinte)}a{color:var(--see);text-underline-offset:4px}#leiste a{padding:6px 0}
.punkt{margin-top:46px}.punkt:first-of-type{margin-top:26px}figure{margin:18px 0 0}
.paar{--x:50%;position:relative;overflow:hidden;border-radius:8px;background:#000;aspect-ratio:16/9;cursor:ew-resize;touch-action:pan-y;user-select:none;-webkit-user-select:none}
.paar img{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;display:block;pointer-events:none}.vor{clip-path:inset(0 calc(100% - var(--x)) 0 0)}
.griff{position:absolute;top:0;bottom:0;left:var(--x);width:3px;margin-left:-1.5px;background:#fff;box-shadow:0 0 8px rgba(0,0,0,.55);pointer-events:none}.griff:after{content:"◂ ▸";position:absolute;top:50%;left:50%;width:56px;height:56px;margin:-28px;border-radius:50%;background:#fff;color:#12303d;display:grid;place-items:center;font:700 17px/1 "Segoe UI",sans-serif}
/* Vorher immer orange, nachher immer blau, dazu immer das Wort */
.schild{position:absolute;bottom:14px;padding:6px 13px;border-radius:6px;color:#10202a;font-size:17px;font-weight:600;pointer-events:none;white-space:nowrap}.schild i{font-style:normal;margin-left:.6em}.schild.knapp i{display:none}.schild.weg{visibility:hidden}.v{background:#f2b253}.n{background:#86cbee}.schild.v{left:14px}.schild.n{right:14px}
figcaption{display:flex;flex-wrap:wrap;gap:12px 28px;align-items:flex-start;justify-content:space-between;margin-top:14px}.siehst{flex:1 1 520px;margin:0;max-width:none;font-size:clamp(20px,1.5vw,24px);line-height:1.5;min-height:3em}.siehst b{color:#10202a;padding:2px 9px;border-radius:5px;font-weight:700}.nur{display:flex;gap:10px}
video{display:block;width:100%;margin-top:18px;border-radius:8px;background:#000;aspect-ratio:16/9}
.tab{margin-top:22px;overflow-x:auto;max-width:1180px}table{border-collapse:collapse;width:100%;font-variant-numeric:tabular-nums}th{color:var(--leise);font-weight:600;font-size:17px;text-align:left;vertical-align:bottom}td,th{padding:11px 18px 11px 0;border-bottom:1px solid var(--linie);vertical-align:top}td:first-child{font-weight:600}td small{display:block;font-weight:400;font-size:16px;color:var(--leise)}.r{text-align:right}td:last-child,th:last-child{padding-right:0}
button,input{font:600 18px/1.25 "Segoe UI",system-ui,sans-serif;border-radius:8px;padding:13px 19px;border:1.5px solid var(--linie);background:transparent;color:var(--tinte)}button{cursor:pointer;text-align:left}button:hover{border-color:var(--see)}button[aria-pressed=true],.ab{background:var(--see);border-color:var(--see);color:var(--grund)}input{font-weight:400;flex:1 1 260px;min-width:0;background:var(--grund)}
:focus-visible{outline:3px solid var(--gold);outline-offset:3px}.frage{background:var(--blatt);border:1px solid var(--linie);border-radius:10px;padding:24px clamp(18px,2.4vw,32px) 26px;margin-top:22px;max-width:1180px}.wahl,.eigen{display:flex;flex-wrap:wrap;gap:10px;margin-top:18px}.eigen{margin-top:10px}.melde{font-weight:600;min-height:1.6em;margin-top:10px}
ol{padding-left:1.5em;max-width:1180px;margin:20px 0 0}li{margin:9px 0;max-width:72ch}.offen li{max-width:none;padding:10px 0 10px 6px;border-bottom:1px solid var(--linie);margin:0}.offen em{display:block;font-style:normal;color:var(--leise);font-size:17px}details{margin-top:26px}summary{cursor:pointer;font-weight:600;color:var(--see);padding:8px 0}details h3{margin-top:26px}
#gross{position:fixed;inset:0;background:#000;color:#fff;display:none;z-index:9}#gross.an{display:block}#gbuehne{position:absolute;inset:0;overflow:hidden;cursor:ew-resize;touch-action:none;--x:50%}#gbuehne img{position:absolute;left:0;top:0;max-width:none;pointer-events:none;user-select:none}#gvor{position:absolute;inset:0;clip-path:inset(0 calc(100% - var(--x)) 0 0)}
#gunten{position:absolute;left:0;right:0;bottom:0;display:flex;flex-wrap:wrap;gap:10px;align-items:center;padding:34px 20px 16px;background:linear-gradient(transparent,rgba(0,0,0,.8) 34%)}#gunten .siehst{flex:1 0 100%;min-height:0;text-shadow:0 1px 3px #000}#gunten .siehst b{text-shadow:none}#gtitel{flex:1 1 300px;text-align:center;font-weight:600;text-shadow:0 1px 4px #000}#gross button{color:#fff;background:rgba(16,24,28,.84);border-color:rgba(255,255,255,.4)}#gross button[aria-pressed=true]{background:#e6eeea;color:#10202a}#gross #gweiter{background:#2b6378;font-size:22px;padding:14px 30px}#gross .schild{bottom:auto;top:18px}
@media(max-width:700px){body{font-size:19px}.paar{aspect-ratio:4/3;margin:0 -10px}.siehst{flex-basis:100%;min-height:6em}#gross .siehst{font-size:18px}.griff:after{width:46px;height:46px;margin:-23px}td,th{padding-right:12px;font-size:17px}#gtitel{order:-1;flex-basis:100%}#gross button{padding:11px 14px;font-size:17px}}
</style></head><body>
<header id="kopf"><h1>@@TITEL@@</h1><p class="erstellt">@@ERSTELLT@@</p>@@ENTWURF@@<div id="kurz">@@KURZ@@</div><div id="leiste" role="navigation" aria-label="Teile der Seite">@@LEISTE@@</div></header>
<main>@@TEILE@@</main>
<div id="gross" role="dialog" aria-modal="true" aria-label="Vollbild"><div id="gbuehne" role="slider" tabindex="0" aria-label="Vorher und nachher" aria-valuemin="0" aria-valuemax="100" aria-valuenow="50"><img id="gnach" alt="Nachher"><div id="gvor"><img id="gvorb" alt="Vorher"></div><span class="griff"></span><span class="schild v"><b>VORHER</b><i></i></span><span class="schild n"><b>NACHHER</b><i></i></span></div>
<div id="gunten"><p class="siehst"></p><button type="button" class="nv">Nur vorher</button><button type="button" class="nn">Nur nachher</button><button id="gzurueck" type="button">Zurück</button><button id="gecht" type="button" aria-pressed="false">Echte Größe</button><div id="gtitel" aria-live="polite"></div><button id="gzu" type="button">Schließen</button><button id="gweiter" type="button">Weiter</button></div></div>
@@SPRICH@@<script>(()=>{'use strict';const $=i=>document.getElementById(i),P=[...document.querySelectorAll('.paar')],klemm=(x,a,b)=>Math.min(b,Math.max(a,x));
const RAND=4,BOX=d=>d.id==='gbuehne'?$('gross'):d.closest('figure');
// Beschriftet wird nur, was zu sehen ist: Am Rand rastet der Regler ein, dann gibt es genau ein Bild und genau einen Zustand. Jedes Schild hängt an seinem Bildteil und verschwindet mit ihm
const wort=(k,t)=>Object.assign(document.createElement('b'),{className:k,textContent:t});
function sag(d,x){const B=BOX(d),z=B.querySelector('.siehst'),q=d.dataset;z.replaceChildren(...x<RAND?['Du siehst: ',wort('n','NACHHER'),', '+q.n+'. Anders ist: '+q.a]:x>100-RAND?['Du siehst: ',wort('v','VORHER'),', '+q.v+'. '+(q.s||'Auf dem anderen Bild ist anders: '+q.a)]:['Links vom Regler: ',wort('v','VORHER'),', '+q.v+' · Rechts vom Regler: ',wort('n','NACHHER'),', '+q.n]);d.setAttribute('aria-valuetext',z.textContent);
 B.querySelector('.nv').setAttribute('aria-pressed',x>100-RAND);B.querySelector('.nn').setAttribute('aria-pressed',x<RAND);
 for(const[k,a]of[['v',x/100],['n',1-x/100]]){const s=d.querySelector('.schild.'+k),p=d.clientWidth*a-28;s.classList.remove('knapp','weg');if(a===0||s.offsetWidth>p){s.classList.add('knapp');if(a===0||s.offsetWidth>p)s.classList.add('weg')}}}
const setze=(d,x)=>{x=klemm(x,0,100);if(x<RAND)x=0;if(x>100-RAND)x=100;d.style.setProperty('--x',x+'%');d.setAttribute('aria-valuenow',Math.round(x));sag(d,x)},wert=d=>parseFloat(d.style.getPropertyValue('--x')||50);
const pfeil=(d,ev)=>{const s={ArrowLeft:-2,ArrowRight:2}[ev.key];if(!s)return false;const w=wert(d);setze(d,w===0&&s>0?Math.max(RAND,s*(ev.shiftKey?5:1)):w===100&&s<0?Math.min(100-RAND,100+s*(ev.shiftKey?5:1)):w+s*(ev.shiftKey?5:1));ev.preventDefault();return true};
// Ziehen bewegt den Regler, ein Klick ohne Ziehen öffnet das Vollbild
for(const d of P){const F=d.closest('figure');F.querySelector('.nv').onclick=()=>setze(d,100);F.querySelector('.nn').onclick=()=>setze(d,0);setze(d,50);let a=null;const hin=ev=>{const r=d.getBoundingClientRect();setze(d,(ev.clientX-r.left)/r.width*100)};
 d.onpointerdown=ev=>{if(ev.button)return;a={x:ev.clientX,y:ev.clientY,zog:false};d.setPointerCapture(ev.pointerId)};
 d.onpointermove=ev=>{if(!a)return;if(!a.zog&&Math.abs(ev.clientX-a.x)>5)a.zog=true;if(a.zog)hin(ev)};
 d.onpointerup=ev=>{const k=a&&!a.zog&&Math.abs(ev.clientY-a.y)<6;a=null;if(k)oeffne(+d.dataset.nr)};d.onpointercancel=()=>a=null;
 d.onkeydown=ev=>{if(!pfeil(d,ev)&&(ev.key==='Enter'||ev.key===' ')){ev.preventDefault();ev.stopPropagation();oeffne(+d.dataset.nr)}}}
let nr=0,echt=false,vx=0,vy=0,woher=null;const G=$('gbuehne'),N=$('gnach'),V=$('gvorb');
function lege(){const w=innerWidth,h=innerHeight,b=N.naturalWidth||3840,c=N.naturalHeight||2160,s=echt?1/devicePixelRatio:Math.min(w/b,h/c),x=b*s,y=c*s;vx=klemm(vx,Math.min(0,(w-x)/2),Math.max(0,(x-w)/2));vy=klemm(vy,Math.min(0,(h-y)/2),Math.max(0,(y-h)/2));for(const i of[N,V])Object.assign(i.style,{width:x+'px',height:y+'px',left:(w-x)/2+vx+'px',top:(h-y)/2+vy+'px'})}
function zeig(){const d=P[nr],I=d.querySelectorAll('img');N.onload=lege;N.src=I[0].currentSrc||I[0].src;V.src=I[1].currentSrc||I[1].src;for(const k of['v','n','a','s'])G.dataset[k]=d.dataset[k];for(const k of['v','n'])G.querySelector('.schild.'+k+' i').textContent=d.querySelector('.schild.'+k+' i').textContent;setze(G,wert(G));$('gtitel').textContent=d.dataset.titel+' ('+(nr+1)+' von '+P.length+')';vx=vy=0;lege();const v=P[(nr+1)%P.length];for(const i of v.querySelectorAll('img'))i.loading='eager'}
function oeffne(n){nr=n;woher=P[n];$('gross').classList.add('an');document.body.style.overflow='hidden';G.style.setProperty('--x',wert(P[n])+'%');zeig();G.focus();$('gross').requestFullscreen?.().then(lege).catch(()=>{})}
function zu(){if(!$('gross').classList.contains('an'))return;$('gross').classList.remove('an');document.body.style.overflow='';if(document.fullscreenElement)document.exitFullscreen();P[nr].scrollIntoView({block:'center',behavior:'instant'});P[nr].focus({preventScroll:true})}
const geh=s=>{nr=(nr+P.length+s)%P.length;zeig()};$('gweiter').onclick=()=>geh(1);$('gzurueck').onclick=()=>geh(-1);$('gzu').onclick=zu;$('gross').querySelector('.nv').onclick=()=>setze(G,100);$('gross').querySelector('.nn').onclick=()=>setze(G,0);$('gecht').onclick=()=>{echt=!echt;$('gecht').setAttribute('aria-pressed',echt);vx=vy=0;lege()};
// In echter Größe verschiebt Ziehen das Bild, nahe am weißen Strich den Regler
let z=null;G.onpointerdown=ev=>{G.setPointerCapture(ev.pointerId);const nah=Math.abs(ev.clientX-innerWidth*wert(G)/100)<50,gross=N.offsetWidth>innerWidth+2||N.offsetHeight>innerHeight+2;z={x:ev.clientX,y:ev.clientY,vx,vy,schieb:echt&&gross&&!nah};if(!z.schieb)setze(G,ev.clientX/innerWidth*100)};
G.onpointermove=ev=>{if(!z)return;if(z.schieb){vx=z.vx+ev.clientX-z.x;vy=z.vy+ev.clientY-z.y;lege()}else setze(G,ev.clientX/innerWidth*100)};G.onpointerup=G.onpointercancel=()=>z=null;
addEventListener('resize',()=>{P.forEach(d=>setze(d,wert(d)));if($('gross').classList.contains('an')){lege();setze(G,wert(G))}});document.addEventListener('fullscreenchange',()=>{if(!document.fullscreenElement)zu()});
addEventListener('keydown',ev=>{if(!$('gross').classList.contains('an'))return;if(pfeil(G,ev))return;if(ev.key==='Escape')zu();else if((ev.key===' '||ev.key==='Enter')&&ev.target.tagName!=='BUTTON'){ev.preventDefault();geh(1)}});
// Antworten gehen an den Seitendienst dieses Rechners
const DIENSTORT='@@DIENST@@',TAG='@@TAG@@',merk=k=>{try{return localStorage.getItem(k)}catch{return null}};
for(const f of document.querySelectorAll('.frage')){const m=f.querySelector('.melde'),i=f.querySelector('input'),K=[...f.querySelectorAll('.wahl button')],k='morgen|'+TAG+'|'+f.dataset.id;
 const an=t=>{K.forEach(b=>b.setAttribute('aria-pressed',b.textContent===t));m.textContent='Angekommen: „'+t+'“. Du kannst es jederzeit ändern.'};const alt=merk(k);if(alt)an(alt);
 const schicke=async t=>{if(!t)return;m.textContent='Wird geschickt …';try{const r=await fetch(DIENSTORT+'schicken',{method:'POST',headers:{'X-See':'1','Content-Type':'application/json'},body:JSON.stringify({text:'Morgenansicht vom '+TAG+', Frage „'+f.dataset.frage+'“, Antwort: '+t})});if(!r.ok)throw 0;try{localStorage.setItem(k,t)}catch{}an(t)}catch{m.textContent='Das ging nicht, der Seitendienst auf diesem Rechner antwortet nicht. Sag mir die Antwort bitte direkt.'}};
 K.forEach(b=>b.onclick=()=>schicke(b.textContent));f.querySelector('.ab').onclick=()=>schicke(i.value.trim());i.onkeydown=ev=>{if(ev.key==='Enter')schicke(i.value.trim())};
 if(typeof mikro==='function'){const b=f.querySelector('.mik');b.hidden=false;mikro(b,'Einsprechen',t=>i.value=t)}}
})()</script></body></html>
'''
