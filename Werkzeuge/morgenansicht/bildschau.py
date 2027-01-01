# Vollbild-Schau für Vergleichsbilder und Vergleichsvideos: jedes Bild einzeln in echter Größe, Weiter-Knopf, gleiche Stelle blitzschnell umschalten.
# Aufruf: bildschau.py <name> <plan.json> [--auf]   plan.json: {"titel": "...", "gruppen": [{"name": "Waldweg, geradeaus", "bilder": [["ohne Platten", "pfad.png"], …]}, …]}
# Dritte Angabe je Bild (freiwillig) = Einstellungen, wird unten eingeblendet. Videos: fertige .mp4 oder Einzelbilder „…_%03d.png“ (wird ein Film mit 24 Bildern je Sekunde); alle Videos einer Stelle laufen gleichzeitig, umgeschaltet wird mitten im Lauf.
# Ergebnis: Bildvergleich/<name>/index.html (alles lokal, nichts im Netz); --auf öffnet es in Chrome, über den Seitendienst (nur dort gehen „Videos löschen“ und „Behalten“).
# Ohne „Behalten“ räumt schau_aufraeumen.py die Schau nach 24 Stunden weg. bildschau.py --auffrischen <name>: alte Schau mit der heutigen Seite neu schreiben, Bilder bleiben.
import sys, json, os, re, html, subprocess, shutil, urllib.request
from concurrent.futures import ThreadPoolExecutor
from PIL import Image
import schau_aufraeumen
DIENST = 'http://127.0.0.1:8795/'; neu = sys.argv[1] == '--auffrischen'; name = sys.argv[2 if neu else 1]; Z = schau_aufraeumen.SCHAU + name; J = []; arbeit = []
if not schau_aufraeumen.NAME.fullmatch(name): sys.exit('Name bitte nur aus Buchstaben ohne Umlaute, Ziffern, _ und -')
if neu: t = open(Z + '/index.html', encoding='utf-8').read(); J = json.JSONDecoder().raw_decode(t, t.index('const D=') + 8)[0]; plan = {'titel': html.unescape(re.search('<title>(.*?)</title>', t)[1]), 'gruppen': []}
else: plan = json.load(open(sys.argv[2], encoding='utf-8')); os.makedirs(Z, exist_ok=True)
def mach(a):
    q, z = a
    if '%0' in q:
        B = ['ffmpeg', '-hide_banner', '-loglevel', 'error', '-y', '-framerate', str(plan.get('takt', 24)), '-i', q]
        for c in (['-c:v', 'h264_nvenc', '-preset', 'p7', '-rc', 'vbr', '-cq', '17', '-b:v', '0'], ['-c:v', 'libx264', '-crf', '15', '-preset', 'medium']):
            if subprocess.run(B + c + ['-pix_fmt', 'yuv420p', '-movflags', '+faststart', z]).returncode == 0: return
        print('KEIN FILM', q); return
    if q.lower().endswith('.mp4'): shutil.copy2(q, z); return
    if not os.path.exists(z) or os.path.getmtime(z) < os.path.getmtime(q): Image.open(q).convert('RGB').save(z, quality=96, subsampling=0)
for g, G in enumerate(plan['gruppen']):
    B = []
    for b, (n, q, *mehr) in enumerate(G['bilder']):
        film = '%0' in q or q.lower().endswith('.mp4')
        if not os.path.exists(q % 1 if '%0' in q else q): print('FEHLT', q); continue
        d = f'{g + 1:02d}_{b + 1:02d}.' + ('mp4' if film else 'jpg'); arbeit.append((q, Z + '/' + d)); B.append([n, d, mehr[0] if mehr else ''])
    if B: J.append({'name': G['name'], 'bilder': B})
with ThreadPoolExecutor(6) as p: list(p.map(mach, arbeit))
S = '''<!doctype html><html lang="de"><meta charset="utf-8"><title>TITEL</title><style>
*{box-sizing:border-box}html,body{margin:0;height:100%;background:#000;color:#fff;font:600 20px "Segoe UI",sans-serif;overflow:hidden}
#buehne>*{position:fixed;inset:0;width:100vw;height:100vh;object-fit:contain;visibility:hidden}#buehne>.an{visibility:visible}
#unten{position:fixed;left:0;right:0;bottom:0;display:flex;gap:12px;align-items:center;padding:14px 20px;background:linear-gradient(transparent,rgba(0,0,0,.72))}
button{font:inherit;color:#fff;background:rgba(20,24,28,.82);border:1px solid rgba(255,255,255,.35);border-radius:10px;padding:10px 20px;cursor:pointer}button:hover{background:#2c6e49}button.an{background:#2c6e49;border-color:#9be3b4}
#oben{position:fixed;top:14px;right:18px;display:flex;gap:10px;z-index:2}#oben button{font-size:17px;padding:9px 16px}body.leer #oben{display:none}#weg:hover{background:#8d2f2a}
#frage{position:fixed;inset:0;display:none;align-items:center;justify-content:center;background:rgba(0,0,0,.8);z-index:5;padding:24px}#frage.an{display:flex}#frage>div{background:#1a2226;border:1px solid rgba(255,255,255,.25);border-radius:14px;padding:28px 32px;max-width:620px}#frage p{margin:0 0 22px;font-weight:400;line-height:1.5}#frage b{display:block;font-size:24px;margin-bottom:8px}#frage span{display:flex;gap:12px;flex-wrap:wrap}#ja{background:#8d2f2a}button:focus-visible{outline:3px solid #ffc46b;outline-offset:2px}
#was small{display:block;font-weight:400;font-size:17px;opacity:.92;margin-top:3px}#was{flex:1;text-align:center;text-shadow:0 1px 4px #000}#weiter{font-size:24px;padding:12px 30px;background:#2c6e49}body.leer #unten{opacity:0}body.leer{cursor:none}
#start{position:fixed;inset:0;display:flex;flex-direction:column;gap:22px;align-items:center;justify-content:center;background:rgba(0,0,0,.84);text-align:center;padding:30px}#start p{max-width:900px;margin:0;font-weight:400;line-height:1.5}#start h1{margin:0;font-size:34px}</style>
<div id="buehne"></div><div id="unten"><button id="zurueck">Zurück</button><div id="stufen"></div><div id="was"></div><button id="pause">Pause</button><button id="stelle">Nächste Stelle</button><button id="weiter">Weiter</button></div>
<div id="oben"><button id="behalten"></button><button id="weg"></button></div><div id="frage" role="dialog" aria-modal="true"><div><p id="text"></p><span><button id="nein">Abbrechen</button><button id="ja">Ja, löschen</button></span></div></div>
<div id="start"><h1>TITEL</h1><p>Jedes Bild füllt den ganzen Bildschirm. <b>Weiter</b> oder Pfeil nach rechts zeigt dieselbe Stelle mit der nächsten Einstellung, so springt jeder Unterschied ins Auge. Nach der letzten Einstellung kommt die nächste Stelle.</p><p>Tasten 1 bis 9: direkt zu einer Einstellung · Pfeil hoch und runter: andere Stelle · P: Video anhalten · L: halbes Tempo · H: Leiste aus und an · Esc: Ende</p><p id="frist"></p><button id="los" style="font-size:26px;padding:16px 44px;background:#2c6e49">Vollbild starten</button></div>
<script>const D=DATEN;let g=0,b=0;const $=i=>document.getElementById(i),B=$('buehne'),I={};
D.forEach((G,x)=>G.bilder.forEach((e,y)=>{const f=e[1].endsWith('.mp4'),i=f?document.createElement('video'):new Image();if(f){i.muted=i.loop=true;i.playsInline=true;i.preload='auto'}else i.decoding='sync';i.src=e[1];I[x+'_'+y]=i;B.appendChild(i)}));
let halt=false,lang=false,vor=-1;const gruppe=x=>D[x].bilder.map((e,y)=>I[x+'_'+y]).filter(v=>v.play);
function lauf(){D.forEach((G,x)=>{if(x!==g)gruppe(x).forEach(v=>v.pause())});const V=gruppe(g);if(vor!==g){V.forEach(v=>v.currentTime=0);vor=g}const a=I[g+'_'+b];if(a.play)V.forEach(v=>{const z=a.currentTime%(v.duration||1e9);if(v!==a&&Math.abs(v.currentTime-z)>.06)v.currentTime=z;v.playbackRate=lang?.5:1;halt?v.pause():v.play().catch(()=>{})});$('pause').style.display=V.length?'':'none';$('pause').textContent=halt?'Weiterspielen':'Pause'}
function zeig(){const alt=document.querySelector('#buehne>.an'),neu=I[g+'_'+b];if(alt&&alt.play&&neu.play&&vor===g){const z=alt.currentTime%(neu.duration||1e9);if(Math.abs(neu.currentTime-z)>.06)neu.currentTime=z}for(const k in I)I[k].classList.toggle('an',k===g+'_'+b);$('was').textContent=D[g].name+' · '+D[g].bilder[b][0]+'   ('+(g+1)+' von '+D.length+')';if(D[g].bilder[b][2]){const s=document.createElement('small');s.textContent=D[g].bilder[b][2];$('was').appendChild(s)}lauf();$('stufen').replaceChildren(...D[g].bilder.map((e,y)=>{const k=document.createElement('button');k.textContent=e[0];k.className=y===b?'an':'';k.style.marginRight='8px';k.onclick=()=>{b=y;zeig()};return k}))}
function weiter(){if(b<D[g].bilder.length-1)b++;else{g=(g+1)%D.length;b=0}zeig()}function zurueck(){if(b>0)b--;else{g=(g+D.length-1)%D.length;b=D[g].bilder.length-1}zeig()}function stelle(d){g=(g+D.length+d)%D.length;b=Math.min(b,D[g].bilder.length-1);zeig()}
$('weiter').onclick=weiter;$('pause').onclick=()=>{halt=!halt;zeig()};$('zurueck').onclick=zurueck;$('stelle').onclick=()=>stelle(1);$('los').onclick=()=>{$('start').remove();document.documentElement.requestFullscreen().catch(()=>{})};
addEventListener('keydown',e=>{if(e.key==='ArrowRight'||e.key===' ')weiter();else if(e.key==='ArrowLeft')zurueck();else if(e.key==='ArrowDown')stelle(1);else if(e.key==='ArrowUp')stelle(-1);else if(e.key==='p'||e.key==='P'){halt=!halt;zeig()}else if(e.key==='l'||e.key==='L'){lang=!lang;zeig()}else if(e.key==='h'||e.key==='H')document.body.classList.toggle('leer');else if(/^[1-9]$/.test(e.key)&&+e.key<=D[g].bilder.length){b=+e.key-1;zeig()}else return;e.preventDefault()});zeig();
// Löschen und Behalten: geht nur über den Seitendienst dieses Rechners
const ZEICHEN='',BEHALTEN=false,NAME='SCHAUNAME',DIENST='DIENSTADRESSE',E=D.flatMap(G=>G.bilder),F=E.filter(e=>e[1].endsWith('.mp4')).length,WAS=F===E.length?'Videos':F?'Bilder und Videos':'Bilder';let behalten=BEHALTEN,zu=false;
if(location.protocol==='file:')fetch(DIENST+'daten',{mode:'no-cors'}).then(()=>location.replace(DIENST+'schau/'+NAME+'/')).catch(()=>{});
const frage=(t,x,nur)=>{$('text').replaceChildren(Object.assign(document.createElement('b'),{textContent:t}),x);$('ja').style.display=nur?'none':'';$('nein').textContent=nur?'Schließen':'Abbrechen';$('frage').classList.add('an');$('nein').focus()};
const ruf=async(w,d)=>{if(!ZEICHEN)throw Error('Der Seitendienst auf diesem Rechner läuft gerade nicht. Es wurde nichts geändert. Starte dienst.py und lade diese Seite neu.');let r,j;try{r=await fetch('/schau/'+w,{method:'POST',headers:{'Content-Type':'application/json','X-See':'1','X-Zeichen':ZEICHEN},body:JSON.stringify({name:NAME,...d})});j=await r.json()}catch{throw Error('Der Seitendienst auf diesem Rechner antwortet nicht. Es wurde nichts gelöscht.')}if(!r.ok)throw Error(j.fehler);return j};
function stand(){$('behalten').textContent=behalten?'Wird behalten':'Behalten';$('behalten').className=behalten?'an':'';$('weg').textContent=WAS+' löschen';if($('frist'))$('frist').textContent=behalten?'Diese Schau wird behalten, bis du sie löschst.':'Nach 24 Stunden wird diese Schau von selbst gelöscht. Mit „Behalten“ oben rechts bleibt sie.'}
$('behalten').onclick=async()=>{try{behalten=(await ruf('behalten',{an:!behalten})).behalten;stand()}catch(e){frage('Das ging nicht',e.message,1)}};
$('weg').onclick=()=>{halt=true;lauf();frage(WAS+' löschen?',E.length+' Dateien, SCHAUMB MB. Zurückholen geht danach nicht. Alles andere bleibt unberührt.')};
$('nein').onclick=()=>{$('frage').classList.remove('an');if(!zu){halt=false;lauf()}};
$('ja').onclick=async()=>{$('ja').disabled=true;try{if(ZEICHEN)for(const k in I)if(I[k].play){I[k].pause();I[k].removeAttribute('src');I[k].load()}const r=await ruf('loeschen');if(!r.ok)throw Error('Noch in Benutzung: '+r.fest.join(', ')+'. Lade die Seite neu und versuche es noch einmal.');zu=true;$('buehne').remove();$('unten').remove();$('oben').remove();$('start')?.remove();frage('Gelöscht',r.dateien+' Dateien sind weg, '+r.mb+' MB wieder frei. Du kannst das Fenster schließen.',1);$('nein').style.display='none'}catch(e){frage('Nicht gelöscht',e.message,1)}$('ja').disabled=false};
addEventListener('keydown',e=>{if(!zu&&!$('frage').classList.contains('an'))return;if(e.key==='Escape'&&!zu)$('nein').click();if(e.key!=='Tab'&&e.key!=='Enter')e.preventDefault();e.stopImmediatePropagation()},true);stand();</script></html>'''
MB = sum(os.path.getsize(Z + '/' + e[1]) for G in J for e in G['bilder'] if os.path.exists(Z + '/' + e[1])) / 1e6
for a, b in (('SCHAUNAME', name), ('DIENSTADRESSE', DIENST), ('SCHAUMB', f'{MB:.0f}'), ('TITEL', html.escape(plan['titel'])), ('DATEN', json.dumps(J, ensure_ascii=False).replace('</', '<\\/'))): S = S.replace(a, b)
open(Z + '/index.html', 'w', encoding='utf-8').write(S)
try: urllib.request.urlopen(DIENST + 'daten', timeout=2).read(1); ort = DIENST + 'schau/' + name + '/'
except OSError: ort = 'file:///' + Z + '/index.html'; print('Seitendienst läuft nicht: Löschen und Behalten gehen erst mit dienst.py')
print(ort, '·', sum(len(G['bilder']) for G in J), 'Bilder und Videos ·', round(MB), 'MB')
if '--auf' in sys.argv: subprocess.Popen(['cmd', '/c', 'start', '', 'chrome', '--new-window', ort])
