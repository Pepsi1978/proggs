"""Öffentliche, vollständig lokale Funktionsproben für Paket, Status und Messrechnung."""
import json, io, contextlib, subprocess
from pathlib import Path
from unittest.mock import patch, Mock
import sys
sys.dont_write_bytecode=True
from paket import HIER, paket
from last import statistik


def pruefe():
    p=json.loads((HIER/'einstellungen_vorlage.json').read_text(encoding='utf-8'))
    plan=paket(p)
    assert 'aufnahme' not in plan and 'fensterwacht' not in plan
    p['module']=['editor','partner','fahrten','aufnahme','notizen','fenster','fotos']
    plan=paket(p)
    daten={n:b.decode('utf-8-sig') for d in plan.values() for n,b in d.items()}
    for n,text in daten.items():
        assert '@@' not in text,n
        if n.endswith('.sh'): assert '\r' not in text and text.startswith('#!/bin/bash'),n
    assert 'WaitForExit(200000)' in daten['W/editor_start.ps1']
    assert '-Status -Warten' in daten['W/unreal_zu.sh']
    assert 'Stop-Process' not in daten['W/vorfuehrung.sh']
    assert not any('dangerously' in daten[n] for n in ('Z/neon.sh','Z/astra_partner/sprich.sh'))
    g={'__name__':'probe'}
    exec(daten['W/fahrt_warten.py'],g)
    k=Mock()
    arg=['A=1','B=2','C=3','D=4','editor','projekt']
    with patch('subprocess.Popen',return_value=k) as start,contextlib.redirect_stdout(io.StringIO()):
        k.wait.side_effect=[subprocess.TimeoutExpired('probe',20),0]
        assert g['fahren'](20,arg)==124
        assert start.call_args.args[0]==['editor','projekt']
        assert not k.kill.called and not k.terminate.called and k.wait.call_count==2
        k.wait.side_effect=[4]
        assert g['fahren'](20,arg)==4
    def bild(zeit,start,cpu):
        return dict(zeit=zeit,daten=[dict(datei='probe',pid=17,start=start,cpu=cpu,pfadart='projekt')])
    h,w=statistik([bild(1,0,1.0),bild(3,0,1.5),bild(5,4,0.5)])
    assert abs(h-4/3600)<1e-8 and w['probe']['starts']==1 and w['probe']['zeit']==1 and not w['probe']['voll']
    # Zweites Projekt aus derselben Quelle, alle aktivierten Module und ohne lokale Einstellungen.
    from tempfile import TemporaryDirectory
    from runpy import run_path
    import os
    with TemporaryDirectory(dir=Path(os.environ.get('AM_PROBE_ORDNER',HIER))) as temp:
        ort=Path(temp)
        for n,b in plan['basis'].items():
            f=ort/n
            f.parent.mkdir(parents=True,exist_ok=True)
            f.write_bytes(b)
        with patch.dict(os.environ,AGENTENMANAGER_EINSTELLUNGEN=str(ort/'W/einstellungen.json')):
            werte=run_path(str(ort/'W/einstellungen.py'))
        assert werte['E']['projekt']==p['projekt'] and werte['Z']==p['wurzel']+'/Zwischenspeicher/'
        assert werte['E']['partner']['ohne_rueckfragen'] is False
    return len(daten)


if __name__=='__main__':
    print(pruefe(),'Zieldateien und Offline-Proben bestanden')
