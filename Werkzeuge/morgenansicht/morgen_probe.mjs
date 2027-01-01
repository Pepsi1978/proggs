// Unsichtbare Probe der Morgenansicht mit Chrome (kein Fenster, eigenes Wegwerfprofil): node morgen_probe.mjs <Adresse> <Bilderordner>
// Prüft: lädt ohne Fehler, alle Bilder da, Schieberegler geht mit Maus und Pfeiltasten, Vollbild öffnet samt Weiter-Knopf, schmales Fenster ohne Querrollen. Ende 0 = alles gut.
import {spawn} from 'node:child_process';import fs from 'node:fs';import os from 'node:os';import path from 'node:path';
const warte=ms=>new Promise(r=>setTimeout(r,ms));
export async function browser(){
  const prof=fs.mkdtempSync(path.join(os.tmpdir(),'morgenprobe-')),exe=process.env.CHROME||['C:/Program Files/Google/Chrome/Application/chrome.exe','/usr/bin/google-chrome','/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'].find(f=>fs.existsSync(f));
  const p=spawn(exe,['--headless=new','--remote-debugging-port=0','--user-data-dir='+prof,'--no-first-run','--mute-audio','--hide-scrollbars','about:blank'],{stdio:'ignore'});
  let port;for(let i=0;i<100&&!port;i++){await warte(100);try{port=fs.readFileSync(path.join(prof,'DevToolsActivePort'),'utf8').split('\n')[0]}catch{}}
  const ziel=(await (await fetch(`http://127.0.0.1:${port}/json`)).json()).find(t=>t.type==='page'),ws=new WebSocket(ziel.webSocketDebuggerUrl);await new Promise(r=>ws.onopen=r);
  let n=0;const offen={},fehler=[];
  ws.onmessage=m=>{const d=JSON.parse(m.data);if(d.id){const[j,x]=offen[d.id];delete offen[d.id];d.error?x(Error(d.error.message)):j(d.result)}
    else if(d.method==='Runtime.exceptionThrown')fehler.push('Skript: '+(d.params.exceptionDetails.exception?.description||d.params.exceptionDetails.text).slice(0,200));
    else if(d.method==='Network.responseReceived'&&d.params.response.status>=400&&!/favicon/.test(d.params.response.url))fehler.push(d.params.response.status+' '+d.params.response.url);
    else if(d.method==='Network.loadingFailed'&&!d.params.canceled&&d.params.type!=='Media')fehler.push('nicht geladen: '+d.params.errorText)};
  const ruf=(method,params={})=>new Promise((j,x)=>{offen[++n]=[j,x];ws.send(JSON.stringify({id:n,method,params}))});
  for(const d of['Page','Runtime','Network'])await ruf(d+'.enable');
  const b={ruf,warte,fehler,
    js:async q=>{const r=await ruf('Runtime.evaluate',{expression:q,awaitPromise:true,returnByValue:true,userGesture:true});if(r.exceptionDetails)throw Error(r.exceptionDetails.exception?.description||r.exceptionDetails.text);return r.result.value},
    groesse:(w,h,handy=false)=>ruf('Emulation.setDeviceMetricsOverride',{width:w,height:h,deviceScaleFactor:handy?2:1,mobile:handy}),
    hell:x=>ruf('Emulation.setEmulatedMedia',{features:[{name:'prefers-color-scheme',value:x?'light':'dark'}]}),
    auf:async u=>{await ruf('Page.navigate',{url:u});for(let i=0;i<100;i++){await warte(100);try{if(await b.js('document.readyState')==='complete')break}catch{}}await warte(400)},
    maus:(type,x,y,mehr={})=>ruf('Input.dispatchMouseEvent',{type,x,y,button:'left',buttons:type==='mouseReleased'?0:1,clickCount:1,...mehr}),
    klick:async(x,y)=>{await b.maus('mousePressed',x,y);await b.maus('mouseReleased',x,y)},
    taste:async k=>{const c={ArrowLeft:37,ArrowRight:39,Escape:27,Enter:13,' ':32}[k]||0;await ruf('Input.dispatchKeyEvent',{type:'keyDown',key:k,code:k===' '?'Space':k,windowsVirtualKeyCode:c});await ruf('Input.dispatchKeyEvent',{type:'keyUp',key:k,windowsVirtualKeyCode:c})},
    bild:async(f,ganz=false)=>{const r=await ruf('Page.captureScreenshot',{format:'jpeg',quality:82,captureBeyondViewport:ganz});fs.writeFileSync(f,Buffer.from(r.data,'base64'))},
    zu:async()=>{await ruf('Browser.close').catch(()=>{});ws.close();if(p.exitCode===null)await new Promise(r=>{p.once('exit',r);setTimeout(r,5000)});try{fs.rmSync(prof,{recursive:true,force:true,maxRetries:5,retryDelay:200})}catch{}}};
  return b}
async function probe(adresse,ordner){
  fs.mkdirSync(ordner,{recursive:true});const b=await browser(),L=[],gut=(t,x)=>{L.push(!!x);console.log((x?'gut    ':'FEHLER ')+t)};
  try{
    await b.groesse(1920,1080);await b.hell(false);await b.auf(adresse);
    const teile=await b.js("[...document.querySelectorAll('main>section,header')].map(s=>s.id).join(',')");gut('zehn Teile in fester Reihenfolge',teile==='kopf,nacht,vergleiche,videos,fps,bestaetigen,offen,helfer,reviews,start');
    const bilder=await b.js("(async()=>{const I=[...document.querySelectorAll('.paar img')];I.forEach(i=>i.loading='eager');await Promise.all(I.map(i=>i.decode().catch(()=>0)));return[I.length,I.filter(i=>i.naturalWidth<2560).length]})()");gut(`${bilder[0]} Bilder geladen, alle mindestens 2560 breit`,bilder[0]>0&&!bilder[1]);
    const ort=await b.js("(()=>{const p=document.querySelector('.paar');p.scrollIntoView({block:'center',behavior:'instant'});const r=p.getBoundingClientRect();return[r.left,r.top,r.width,r.height]})()"),x=q=>ort[0]+ort[2]*q,y=ort[1]+ort[3]/2,wert=()=>b.js("+document.querySelector('.paar').getAttribute('aria-valuenow')");
    await b.maus('mousePressed',x(.5),y);await b.maus('mouseMoved',x(.35),y);await b.maus('mouseMoved',x(.2),y);await b.maus('mouseReleased',x(.2),y);const w1=await wert();gut(`Schieberegler folgt der Maus (${w1} %)`,Math.abs(w1-20)<2&&!await b.js("document.querySelector('#gross').classList.contains('an')"));
    // Regel: beschriftet ist nur, was zu sehen ist. Ganz links, Mitte, ganz rechts: Text und Zahl der sichtbaren Schilder
    const lage=w=>b.js(`(()=>{const d=document.querySelector('${w}'),B=d.id==='gbuehne'?document.querySelector('#gross'):d.closest('figure');return[B.querySelector('.siehst').textContent,[...d.querySelectorAll('.schild')].filter(s=>!s.classList.contains('weg')&&getComputedStyle(s).visibility==='visible').map(s=>s.querySelector('b').textContent).join('+'),[...d.querySelectorAll('.schild:not(.weg)')].every(s=>{const r=s.getBoundingClientRect(),q=d.getBoundingClientRect(),x=q.left+q.width*d.getAttribute('aria-valuenow')/100;return s.classList.contains('v')?r.right<=x:r.left>=x})]})()`);
    const beschriftung=async(w,wo,bild)=>{const r=await b.js(`(()=>{const r=document.querySelector('${w}').getBoundingClientRect();return[r.left,r.top,r.width,r.height]})()`),y=r[1]+r[3]*.4;
      for(const[n,von,nach,soll,text]of[['ganz links',.5,.01,'NACHHER',/^Du siehst: NACHHER, .+\. Anders ist: .+[.!?]$/],['Mitte',.01,.5,'VORHER+NACHHER',/^Links vom Regler: VORHER, .+ · Rechts vom Regler: NACHHER, .+/],['ganz rechts',.5,.99,'VORHER',/^Du siehst: VORHER, .+\. .+[.!?]$/]]){
        await b.maus('mousePressed',r[0]+r[2]*von,y);await b.maus('mouseMoved',r[0]+r[2]*(von+nach)/2,y);await b.maus('mouseMoved',r[0]+r[2]*nach,y);await b.maus('mouseReleased',r[0]+r[2]*nach,y);await b.warte(80);const[t,s,frei]=await lage(w);gut(`${wo}, Regler ${n}: ${s.split('+').length} Schild(er) ${s} · ${t}`,s===soll&&text.test(t)&&frei&&(soll.includes('+')||!t.includes(soll==='VORHER'?'NACHHER':'VORHER')));await b.bild(`${ordner}/${bild}_${n.replace(' ','_')}.jpg`)}
      for(const[k,s]of[['.nn','NACHHER'],['.nv','VORHER']]){await b.js(`(()=>{const d=document.querySelector('${w}');(d.id==='gbuehne'?document.querySelector('#gross'):d.closest('figure')).querySelector('${k}').click()})()`);const q=await lage(w);gut(`${wo}, Knopf „Nur ${s.toLowerCase()}“`,q[1]===s&&q[0].startsWith('Du siehst: '+s))}
      await b.js(`document.querySelector('${w}').focus()`);await b.taste('ArrowLeft');gut(`${wo}, Pfeiltaste löst den Regler vom Rand`,(await lage(w))[1].startsWith('VORHER')&&/^Links/.test((await lage(w))[0]))};
    const fehlt=await b.js("[...document.querySelectorAll('.paar')].filter(d=>!d.dataset.v||!d.dataset.n||!d.dataset.a||/fehlt/.test(d.dataset.v+d.dataset.n+d.dataset.a)).length");gut('jedes Bildpaar nennt vorher, nachher und was anders ist',fehlt===0);
    await b.js("window.scrollBy({top:90,behavior:'instant'})");await beschriftung('.paar','Seite','seite');await b.js("document.querySelector('.paar').scrollIntoView({block:'center',behavior:'instant'})");await b.maus('mousePressed',x(.5),y);await b.maus('mouseMoved',x(.3),y);await b.maus('mouseMoved',x(.2),y);await b.maus('mouseReleased',x(.2),y);
    await b.js("document.querySelector('.paar').focus()");for(let i=0;i<5;i++)await b.taste('ArrowRight');const w2=await wert();gut(`Pfeiltasten bewegen ihn (${w2} %)`,w2>w1);await b.bild(ordner+'/breit_regler.jpg');
    // Chrome ohne Fenster erlaubt echtes Vollbild nie („not granted“, auch auf leeren Seiten), darum zählt: füllt das ganze Fenster und fragt Vollbild mit gültigem Klick an
    await b.js("(()=>{const o=Element.prototype.requestFullscreen;window.VB=null;Element.prototype.requestFullscreen=function(...a){window.VB=this.id+navigator.userActivation.isActive;return o.apply(this,a)}})()");
    await b.klick(x(.7),y);await b.warte(500);gut('Klick öffnet die große Ansicht über das ganze Fenster und fordert Vollbild an',await b.js("(()=>{const r=document.querySelector('#gross').getBoundingClientRect();return r.width===innerWidth&&r.height===innerHeight&&window.VB==='grosstrue'})()"));await b.bild(ordner+'/vollbild.jpg');
    const t1=await b.js("document.querySelector('#gtitel').textContent");await b.js("document.querySelector('#gweiter').click()");await b.warte(500);gut('Weiter zeigt den nächsten Vergleich',t1!==await b.js("document.querySelector('#gtitel').textContent"));
    const g1=await b.js("+document.querySelector('#gbuehne').getAttribute('aria-valuenow')");for(let i=0;i<5;i++)await b.taste('ArrowLeft');gut('Schieberegler geht auch im Vollbild',await b.js("+document.querySelector('#gbuehne').getAttribute('aria-valuenow')")<g1);
    await beschriftung('#gbuehne','Vollbild','vollbild');
    await b.js("document.querySelector('#gzu').click()");await b.warte(300);gut('Vollbild schließt',!await b.js("document.querySelector('#gross').classList.contains('an')"));
    const v=await b.js("(async()=>{const V=[...document.querySelectorAll('video')];const r=[];for(const v of V){const ruhe=v.paused&&v.muted&&!v.autoplay;await v.play();await new Promise(j=>setTimeout(j,700));r.push(ruhe&&v.currentTime>0);v.pause()}return r})()");gut(`${v.length} Videos: stumm, stehen still, laufen auf Klick`,v.every(Boolean));
    await b.js('scrollTo(0,0)');await b.warte(200);await b.bild(ordner+'/breit_oben.jpg');
    for(const[n,id]of[['fps','fps'],['bestaetigen','bestaetigen'],['helfer','helfer']]){await b.js(`document.getElementById('${id}').scrollIntoView({behavior:'instant'})`);await b.warte(200);await b.bild(`${ordner}/breit_${n}.jpg`)}
    await b.hell(true);await b.groesse(390,844,true);await b.auf(adresse);gut('schmales Fenster ohne Querrollen',await b.js('document.documentElement.scrollWidth<=innerWidth'));gut('Schrift im schmalen Fenster groß genug',await b.js("Math.min(...[...document.querySelectorAll('main p,main li,main td')].map(e=>parseFloat(getComputedStyle(e).fontSize)))>=15"));await b.bild(ordner+'/schmal_oben.jpg');
    for(const id of['vergleiche','fps','bestaetigen','helfer']){await b.js(`document.getElementById('${id}').scrollIntoView({behavior:'instant'})`);await b.warte(500);await b.bild(`${ordner}/schmal_${id}.jpg`)}
    gut('keine Ladefehler, keine Skriptfehler'+(b.fehler.length?': '+[...new Set(b.fehler)].slice(0,5).join(' | '):''),!b.fehler.length);
  }finally{await b.zu()}
  return L.length>10&&L.every(Boolean)}
if(process.argv[1]&&path.resolve(process.argv[1])===path.resolve(new URL(import.meta.url).pathname.replace(/^\/([A-Za-z]:)/,'$1'))){const t=setTimeout(()=>{console.log('FEHLER Zeitgrenze');process.exit(2)},55000);try{const ok=await probe(process.argv[2],process.argv[3]);clearTimeout(t);console.log(ok?'PROBE BESTANDEN':'PROBE NICHT BESTANDEN');process.exit(ok?0:1)}catch(e){console.log('FEHLER '+e.message);process.exit(1)}}
