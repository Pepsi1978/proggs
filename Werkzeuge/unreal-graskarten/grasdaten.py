"""T724: gespeicherte Grasgewichte direkt aus den Geländedateien lesen (ohne Unreal, nur lesen).
Aufbau nach Engine-Quelltext LandscapeGrass.cpp (operator<< FLandscapeComponentGrassData): [Prüfwert uint32][Höhenstufen TMap][NumElements][TMap Name->Versatz][Bytefeld].
(Hilfsmodul für grasnaht.py und grasreparatur.py)"""
import sys, os, json, struct, time
import numpy as np
I = struct.Struct('<i')
KAND = [n * n for n in (8, 16, 32, 64, 128, 256, 512, 1024, 7, 15, 31, 63, 127, 255, 511, 1023, 254, 510, 126, 62, 253, 509)]

def namen(b):
    p = 24 + 20                                   # Tag, 5 Fassungszahlen, SavedHash
    p += 4                                        # TotalHeaderSize
    n = I.unpack_from(b, p)[0]; p += 4 + 20 * n   # CustomVersions
    l = I.unpack_from(b, p)[0]; p += 4 + (l if l >= 0 else -2 * l)      # PackageName
    p += 4                                        # PackageFlags
    zahl, ab = struct.unpack_from('<ii', b, p)
    if not (0 < zahl < 2_000_000 and 0 < ab < len(b)): raise RuntimeError('Namenstabelle nicht gefunden')
    N = []; q = ab
    for _ in range(zahl):
        l = I.unpack_from(b, q)[0]; q += 4
        if l >= 0: s = b[q:q + l - 1].decode('latin-1'); q += l
        else: s = b[q:q - 2 * l - 2].decode('utf-16-le'); q += -2 * l
        q += 4; N.append(s)
    return N

def lies(pfad):
    b = open(pfad, 'rb').read(); N = namen(b); a = np.frombuffer(b, dtype=np.uint8); F = []; gesehen = set()
    for n in KAND:
        pos = -1; m = I.pack(n)
        while True:
            pos = b.find(m, pos + 1)
            if pos < 0: break
            if pos in gesehen or pos + 12 > len(b): continue
            k = I.unpack_from(b, pos + 4)[0]
            if not 1 <= k <= 64: continue
            e = pos + 8 + 12 * k
            if e + 4 > len(b) or I.unpack_from(b, e)[0] != n * (2 + k): continue
            E = [struct.unpack_from('<iii', b, pos + 8 + 12 * i) for i in range(k)]
            if sorted(x[2] for x in E) != [2 * n + i * n for i in range(k)] or any(not 0 <= x[0] < len(N) for x in E): continue
            gesehen.add(pos); d = e + 4; G = {}
            for ni, nr, off in E:
                w = a[d + off:d + off + n]; nz = int(np.count_nonzero(w))
                G[N[ni] + (f'_{nr-1}' if nr else '')] = [int(w.sum(dtype=np.int64)), nz, int(w.max()) if n else 0]
            leer = I.unpack_from(b, pos - 4)[0] == 0
            F.append({'ort': pos, 'n': n, 'wert': struct.unpack_from('<I', b, pos - 8)[0] if leer else None, 'gras': G})
    return {'groesse': len(b), 'zeit': int(os.path.getmtime(pfad)), 'stuecke': sorted(F, key=lambda f: f['ort'])}

