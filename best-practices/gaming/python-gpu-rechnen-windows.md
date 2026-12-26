# Best Practices: Python und Blender auf der Grafikkarte (Windows ohne WSL)

**Stand:** 26.12.2026 · **Anker:** CuPy 14.3.0, Warp 1.20.1, SlangPy 0.43.1, Blender 5.3.1, RTX 5090, Treiber 621.47 · Webrecherche, Punkt 4 und 5 am 26.12.2026 ausprobiert und gemessen.

Gegenstück: `bugs/gaming/python-gpu-rechnen-windows.md`. Volltext mit allen Quellen: `E:/SchwedischerSee/Recherche/rechner-auslasten-eigene-werkzeuge.md`.

1. Große Raster: CuPy (`cupyx.scipy.ndimage`, Installation `cupy-cuda13x[ctk]`, ohne CUDA-Toolkit), float32. https://docs.cupy.dev/en/stable/install.html
2. Eigene Kerne und Umkreissuche: NVIDIA Warp (`HashGrid`, `Bvh`). https://nvidia.github.io/warp/v1.20/user_guide/compatibility.html
3. Unreal-HLSL messen: mit Unreals `dxc` übersetzen und in eigenem D3D12-Programm auf der echten Karte ausführen (nicht WARP), in Kacheln.
4. Cycles: `compute_device_type='OPTIX'`, `get_devices()`, prüfen ob wirklich ein Gerät aktiv ist, `denoising_use_gpu`, `use_persistent_data` für Bildfolgen.
5. Gemeinsame Bremse: eigene Kartenplätze, Einlass nach freiem Grafikspeicher mit Rücklage, `CUPY_GPU_MEMORY_LIMIT`, Grafik-Vorrang per `D3DKMTSetProcessSchedulingPriorityClass` senken (Wirkung auf CUDA unbelegt).
6. GPU-Pakete in eine eigene Umgebung; kurze Skripte und kleine Felder auf dem Prozessor lassen.

## Gemessen am 26.12.2026 (i9-13900K, RTX 5090 an PCIe 5.0 x4, Blender 5.3.1, Bild 1920 x 1080, 256 Proben)

| Weg | Zeit je Bild | Bemerkung |
|---|---|---|
| Cycles auf dem Prozessor, 4 Kerne | 24,7 bis 26,4 s | so liefen bisher alle Vorschaubilder |
| Cycles mit OptiX, Unreal-Editor daneben offen | 2,1 bis 3,1 s | rund 11-fach, auch neben laufendem Editor |

- **Energie:** Die Karte braucht je Bild rund 600 Wattsekunden und damit höchstens so viel wie der Prozessor, weil sie nur kurz läuft. Mehr Watt heißt nicht mehr Strom je Ergebnis: immer Zeit mal Leistung rechnen.
- **Alte Skripte ohne Änderung umlenken:** ein Vorschaltskript mit `-P` vor das eigentliche setzen. Es schaltet OptiX ein und stellt in `render_init` und `render_pre` `scene.cycles.device='GPU'`; das wirkt auch, wenn das Skript selbst `'CPU'` einträgt.
- **Falle:** `CUDA_VISIBLE_DEVICES=-1` in einer gemeinsamen Startbremse versteckt die Karte; Blender rechnet dann ohne Meldung auf dem Prozessor.
- **Einlassregel:** ein Kartenlauf zugleich, nur bei mehr als 6,5 GB freiem Grafikspeicher und wenn kein Spiel läuft; sonst ohne Warten auf den Prozessor ausweichen.
