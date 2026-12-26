# Python und Blender auf der Grafikkarte unter Windows: Bugs und Fallen

**Stand:** 26.12.2026 · **Anker:** CuPy 14.3.0, Warp 1.20.1, Blender 5.3.1 · Webrecherche, nichts ausprobiert. [ABL] = eigene Ableitung.

Gegenstück: `best-practices/gaming/python-gpu-rechnen-windows.md`

1. JAX hat unter nativem Windows keine NVIDIA-Karte. https://docs.jax.dev/en/latest/installation.html
2. `cupyx.scipy.spatial.KDTree` braucht cuVS, das es für natives Windows nicht gibt. https://docs.cupy.dev/en/stable/reference/scipy_spatial.html und https://docs.nvidia.com/cuvs/installation
3. NVIDIA MPS nur unter Linux und QNX. https://docs.nvidia.com/deploy/mps/when-to-use-mps.html
4. Rechenaufrufe über 2 s lösen den Treiber-Reset (TDR) aus; in Kacheln rechnen, Registrierung nicht ändern. https://learn.microsoft.com/en-us/windows-hardware/drivers/display/tdr-registry-keys
5. `CUDA_VISIBLE_DEVICES=-1` versteckt die Karte auch vor Cycles/OptiX, der Rückfall auf den Prozessor ist still; D3D12, Vulkan, OpenGL bleiben offen. [ABL]
6. Voller Grafikspeicher wird in den Arbeitsspeicher ausgelagert und alles sehr langsam. https://discuss.pytorch.org/t/documented-fix-slow-execution-pytorch-using-gpu-shared-memory/218909
7. `nvidia-smi` zeigt unter WDDM keinen Speicher je Prozess. https://forums.developer.nvidia.com/t/unable-to-view-memory-usage-with-nvidia-smi-not-available-in-wddm-driver-model/244700
8. Seit Blender 5.0 heißt EEVEE wieder `BLENDER_EEVEE`. https://projects.blender.org/blender/blender-developer-docs/raw/branch/main/docs/release_notes/5.0/python_api.md
