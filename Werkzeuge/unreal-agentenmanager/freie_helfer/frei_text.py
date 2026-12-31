# frei_text.py <thema> <auftrag.md> [dateien …] (Vorgabe [283]): Auftrag an ein kostenloses NVIDIA-Modell. SANDBOX: nur Text hin und zurück, das Modell hat keinerlei Zugriff auf den Rechner. Modell über FREI_MODELL.
import os, sys; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import frei_ruf
NV = {'inkling-2-small': 'thinkingmachines/inkling-2-small', 'nemotron-super-vl-nv': 'nvidia/nemotron-3.5-super-vl-120b-a12b', 'qwen4-35b': 'qwen/qwen4-35b-a3b'}
n = os.environ['FREI_MODELL']; W = os.environ.get('FREI_ORDNER', 'D:/freie_helfer').rstrip('/') + '/'; thema, auf, *dat = sys.argv[1:]; a = f'{W}antworten/{thema}_{n}'
t = open(auf, encoding='utf-8').read() + ''.join(f'\n\n===== {os.path.basename(d)} =====\n' + open(d, encoding='utf-8', errors='replace').read() for d in dat)
r, s, v = frei_ruf.ruf('nv', NV[n], t, int(os.environ.get('ZEIT', '600')), 48000)
open(a + '.md', 'w', encoding='utf-8').write(r); open(a + '.log', 'w', encoding='utf-8').write(v or f'{s:.0f} s'); print(f'{n} {s:.0f} s, {len(r)} Zeichen {v}')
