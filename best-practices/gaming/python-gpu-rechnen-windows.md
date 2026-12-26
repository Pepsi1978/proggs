# Best Practices: Python und Blender auf der Grafikkarte (Windows ohne WSL)

**Stand:** 26.12.2026 · **Anker:** CuPy 14.3.0, Warp 1.20.1, SlangPy 0.43.1, Blender 5.3.1, RTX 5090, Treiber 621.47 · Webrecherche, nichts ausprobiert.

Gegenstück: `bugs/gaming/python-gpu-rechnen-windows.md`. Volltext mit allen Quellen: `E:/SchwedischerSee/Recherche/rechner-auslasten-eigene-werkzeuge.md`.

1. Große Raster: CuPy (`cupyx.scipy.ndimage`, Installation `cupy-cuda13x[ctk]`, ohne CUDA-Toolkit), float32. https://docs.cupy.dev/en/stable/install.html
2. Eigene Kerne und Umkreissuche: NVIDIA Warp (`HashGrid`, `Bvh`). https://nvidia.github.io/warp/v1.20/user_guide/compatibility.html
3. Unreal-HLSL messen: mit Unreals `dxc` übersetzen und in eigenem D3D12-Programm auf der echten Karte ausführen (nicht WARP), in Kacheln.
4. Cycles: `compute_device_type='OPTIX'`, `get_devices()`, prüfen ob wirklich ein Gerät aktiv ist, `denoising_use_gpu`, `use_persistent_data` für Bildfolgen.
5. Gemeinsame Bremse: eigene Kartenplätze, Einlass nach freiem Grafikspeicher mit Rücklage, `CUPY_GPU_MEMORY_LIMIT`, Grafik-Vorrang per `D3DKMTSetProcessSchedulingPriorityClass` senken (Wirkung auf CUDA unbelegt).
6. GPU-Pakete in eine eigene Umgebung; kurze Skripte und kleine Felder auf dem Prozessor lassen.
