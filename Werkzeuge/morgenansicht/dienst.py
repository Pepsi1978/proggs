"""Kleiner Seitendienst nur für diesen Rechner: zeigt Morgenansicht und Bildschau, nimmt Antworten an, räumt alle 24 Stunden auf.
python -X utf8 dienst.py      http://127.0.0.1:8795"""
import http.server, json, os, threading, time
import schau_aufraeumen as schau
PORT = 8795; W = schau.P + 'Morgenseite/'; ANTWORTEN = schau.P + 'antworten.jsonl'


class H(http.server.SimpleHTTPRequestHandler):
    def __init__(s, *a, **k): super().__init__(*a, directory=W, **k)
    def log_message(s, *a): pass
    def end_headers(s): s.send_header('Cache-Control', 'no-cache'); super().end_headers()
    def raus(s, d, c=200): b = json.dumps(d, ensure_ascii=False).encode(); s.send_response(c); s.send_header('Content-Type', 'application/json; charset=utf-8'); s.send_header('Content-Length', str(len(b))); s.end_headers(); s.wfile.write(b)
    def gut(s): return s.headers.get('Host') in (f'127.0.0.1:{PORT}', f'localhost:{PORT}')

    def do_GET(s):
        p = s.path.split('?')[0]
        if not s.gut(): return s.raus(dict(fehler='nein'), 403)
        if p == '/daten': return s.raus({})
        if p.startswith('/schau/'): return None if schau.zeige(s, p) else s.raus(dict(fehler='Diese Schau gibt es nicht mehr.'), 404)
        if p.endswith('.mp4') and os.path.isfile(v := s.translate_path(s.path)): return schau.datei(s, v, 'video/mp4')
        super().do_GET()

    def do_POST(s):
        if not s.gut() or s.headers.get('X-See') != '1': return s.raus(dict(fehler='nein'), 403)      # eigener Kopf: fremde Webseiten können ihn nicht setzen
        try: d = json.loads(s.rfile.read(min(int(s.headers.get('Content-Length') or 0), 100000)) or b'{}')
        except ValueError: d = {}
        d = d if isinstance(d, dict) else {}
        if s.path.startswith('/schau/'): return s.raus(*schau.antworte(s, PORT, s.path, d))
        if s.path == '/schicken':
            with open(ANTWORTEN, 'a', encoding='utf-8') as f: f.write(json.dumps(dict(zeit=time.strftime('%d.%m.%Y %H:%M:%S'), text=str(d.get('text', ''))[:5000]), ensure_ascii=False) + '\n')
            return s.raus(dict(ok=True))
        s.raus(dict(fehler='unbekannt'), 404)


def aufraeumen():
    while True:
        time.sleep(60)
        try: schau.taeglich()
        except Exception as e: schau.protokoll('Aufräumer gescheitert: ' + repr(e)[:200])
        time.sleep(1800)


if __name__ == '__main__': os.makedirs(W, exist_ok=True); threading.Thread(target=aufraeumen, daemon=True).start(); http.server.ThreadingHTTPServer(('127.0.0.1', PORT), H).serve_forever()
