"""Morgenseite, offene Fragen und Fahrplan auf http://127.0.0.1:8795, mit Einsprechen (Franks Wunsch vom 27.12.2026). Nur dieser Rechner; aufgenommen wird allein, wenn die Seite es per Knopf verlangt.
Schutz: nur 127.0.0.1, Host geprüft, schreibende Aufrufe nur mit eigenem Kopf X-See (fremde Webseiten können ihn nicht setzen). Töne werden nicht gespeichert, nur der Text."""
import http.server,json,os,sys,threading,time,queue,numpy as np,sounddevice as sd
sys.path.insert(0,'E:/SchwedischerSee/Werkzeug/sprache'); import whisper
W='E:/SchwedischerSee/Morgenseite/'; DATEN=W+'antworten.json'; NEU='E:/SchwedischerSee/Zwischenspeicher/sprachauftraege/neu.jsonl'; PORT=8795; RATE=16000; S=dict(strom=None,puffer=[],t=0.); L=threading.Lock(); M=None
def halt():
    if S['strom']: S['strom'].stop(); S['strom'].close(); S['strom']=None
def start():
    halt(); S['puffer']=[]; S['t']=time.time(); S['strom']=sd.InputStream(samplerate=RATE,channels=1,dtype='float32',blocksize=RATE//10,callback=lambda d,n,t,s:S['puffer'].append(d[:,0].copy()) if time.time()-S['t']<180 else None); S['strom'].start(); return dict(ok=True)
def ende():
    global M
    time.sleep(.25); halt(); p=S['puffer']; S['puffer']=[]
    if not p: return dict(text='',weg='nichts aufgenommen')
    ton=np.concatenate(p)
    try: return dict(text=whisper.erkenne(ton),weg=whisper.WEG)
    except Exception:
        if M is None: os.environ.setdefault('HF_HOME','E:/SchwedischerSee/Zwischenspeicher/hf'); os.environ['HF_HUB_OFFLINE']='1'; import onnx_asr; M=onnx_asr.load_model('nemo-parakeet-tdt-0.6b-v3',quantization='int8')
        return dict(text=str(M.recognize(ton,sample_rate=RATE)).strip(),weg='lokal')
def lies():
    try: return json.load(open(DATEN,encoding='utf-8'))
    except Exception: return {}
class H(http.server.SimpleHTTPRequestHandler):
    def __init__(s,*a,**k): super().__init__(*a,directory=W,**k)
    def log_message(s,*a): pass
    def end_headers(s): s.send_header('Cache-Control','no-cache'); super().end_headers()
    def gut(s): return s.headers.get('Host') in(f'127.0.0.1:{PORT}',f'localhost:{PORT}')
    def raus(s,d,c=200): b=json.dumps(d,ensure_ascii=False).encode(); s.send_response(c); s.send_header('Content-Type','application/json; charset=utf-8'); s.send_header('Content-Length',str(len(b))); s.end_headers(); s.wfile.write(b)
    def do_GET(s):
        if not s.gut(): return s.raus(dict(fehler='nein'),403)
        if s.path.split('?')[0]=='/daten': return s.raus(lies())
        super().do_GET()
    def do_POST(s):
        if not s.gut() or s.headers.get('X-See')!='1': return s.raus(dict(fehler='nein'),403)
        b=s.rfile.read(min(int(s.headers.get('Content-Length') or 0),400000)); d=json.loads(b) if b else {}
        try:
            with L:
                if s.path=='/start': return s.raus(start())
                if s.path=='/ende': return s.raus(ende())
                if s.path=='/daten': a=lies(); a.update(d); json.dump(a,open(DATEN,'w',encoding='utf-8'),ensure_ascii=False,indent=1); return s.raus(dict(ok=True))
                if s.path=='/schicken':
                    with open(NEU,'a',encoding='utf-8') as f: f.write(json.dumps(dict(zeit=time.strftime('%Y%m%d_%H%M%S'),satz=str(d.get('text',''))[:20000],quelle='seite'),ensure_ascii=False)+'\n')
                    return s.raus(dict(ok=True))
        except Exception as e: halt(); return s.raus(dict(fehler=str(e)[:160]),500)
        s.raus(dict(fehler='unbekannt'),404)
if __name__=='__main__': http.server.ThreadingHTTPServer(('127.0.0.1',PORT),H).serve_forever()
