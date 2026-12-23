"""Freistellen und 3D-Form erzeugen. Hunyuan3D 2.1 für ein Foto, Hunyuan3D-2mv für mehrere Blickwinkel."""
from __future__ import annotations

import contextlib
import gc
import os
import sys
import threading
import time
from pathlib import Path
from typing import Callable

import numpy as np
from PIL import Image, ImageOps

from oberflaeche import Oberflaeche

DATEN = Path(os.environ.get("FOTO3D_DATEN") or Path(os.environ["LOCALAPPDATA"]) / "Foto3D")
os.environ.setdefault("HY3DGEN_MODELS", str(DATEN / "modelle"))
os.environ.setdefault("HF_HUB_OFFLINE", "1")  # alles liegt lokal, nichts nachladen

ANSICHTEN = {"vorne": "front", "links": "left", "hinten": "back", "rechts": "right"}
QUALITAET = {"schnell": (25, 256), "standard": (40, 384), "fein": (50, 512)}

Melder = Callable[[str, float], None]

_sperre = threading.RLock()
_pipeline = None
_pipeline_art = ""
_zuletzt = 0.0
_freisteller = None


def foto_laden(pfad: Path) -> Image.Image:
    """Öffnet JPG, PNG, WebP und HEIC, dreht nach den Aufnahmedaten und verkleinert Riesenfotos."""
    import pillow_heif

    pillow_heif.register_heif_opener()
    bild = ImageOps.exif_transpose(Image.open(pfad))
    bild = bild.convert("RGBA" if "A" in bild.getbands() or "transparency" in bild.info else "RGB")
    bild.thumbnail((2048, 2048), Image.LANCZOS)
    return bild


def _maske(bild: Image.Image) -> Image.Image:
    """Deckkraft des Motivs, berechnet mit BiRefNet auf der Grafikkarte."""
    global _freisteller, _zuletzt
    import torch
    from torchvision.transforms.functional import normalize, to_tensor

    with _sperre, torch.inference_mode():
        if _freisteller is None:
            from transformers import AutoModelForImageSegmentation

            _freisteller = AutoModelForImageSegmentation.from_pretrained(
                DATEN / "modelle" / "BiRefNet", trust_remote_code=True).eval().half().cuda()
        x = normalize(to_tensor(bild.resize((1024, 1024), Image.BILINEAR)), [0.485, 0.456, 0.406], [0.229, 0.224, 0.225])
        y = _freisteller(x[None].cuda().half())[-1].sigmoid()[0, 0].float().cpu().numpy()
        _zuletzt = time.time()
    return Image.fromarray((y * 255).astype(np.uint8)).resize(bild.size, Image.BILINEAR)


def freistellen(bild: Image.Image) -> Image.Image:
    """Entfernt den Hintergrund. Ist er schon durchsichtig, bleibt das Bild, wie es ist."""
    if bild.mode != "RGBA" or np.asarray(bild)[..., 3].min() > 250:
        bild = bild.convert("RGB")
        bild.putalpha(_maske(bild))
    daten = np.array(bild.convert("RGBA"))
    alpha = daten[..., 3]
    alpha[alpha < 40] = 0
    # Kleine Inseln neben dem Motiv (Spielzeug, Schatten) würden die Form verfälschen.
    from scipy import ndimage

    marken, anzahl = ndimage.label(alpha > 0)
    if anzahl > 1:
        flaeche = np.bincount(marken.ravel())
        flaeche[0] = 0
        alpha[(flaeche < flaeche.max() * 0.1)[marken]] = 0
    if (alpha > 0).mean() < 0.005:
        raise RuntimeError("Auf dem Foto wurde kein Motiv gefunden. Bitte ein Foto nehmen, auf dem es groß und vollständig zu sehen ist.")
    daten[..., 3] = alpha
    frei = Image.fromarray(daten)
    return frei.crop(frei.getchannel("A").getbbox())


@contextlib.contextmanager
def _ohne_startwerte():
    """Überspringt das Würfeln von Milliarden Startwerten, die beim Laden ohnehin überschrieben werden."""
    from torch.nn import init

    namen = [n for n in dir(init) if n.endswith("_") and not n.startswith("_")]
    alt = {n: getattr(init, n) for n in namen}
    try:
        for n in namen:
            setattr(init, n, lambda tensor, *a, **k: tensor)
        yield
    finally:
        for n, f in alt.items():
            setattr(init, n, f)


def _laden(art: str, melde: Melder):
    global _pipeline, _pipeline_art
    if _pipeline is not None and _pipeline_art == art:
        return _pipeline
    freigeben()
    melde("KI-Modell wird geladen (nur beim ersten Mal so lang)", 0.12)
    import torch

    if not torch.cuda.is_available():
        raise RuntimeError("Die Grafikkarte ist für PyTorch nicht erreichbar. Bitte den Rechner neu starten.")
    if art == "ein":
        sys.path.insert(0, str(DATEN / "code" / "Hunyuan3D-2.1" / "hy3dshape"))
        from hy3dshape.pipelines import Hunyuan3DDiTFlowMatchingPipeline as Pipeline

        with _ohne_startwerte():
            p = Pipeline.from_pretrained("tencent/Hunyuan3D-2.1")
    else:
        sys.path.insert(0, str(DATEN / "code" / "Hunyuan3D-2"))
        from hy3dgen.shapegen import Hunyuan3DDiTFlowMatchingPipeline as Pipeline

        with _ohne_startwerte():
            p = Pipeline.from_pretrained("tencent/Hunyuan3D-2mv", subfolder="hunyuan3d-dit-v2-mv", use_safetensors=True)
    p.vae.volume_decoder = Oberflaeche()
    _pipeline, _pipeline_art = p, art
    return p


def freigeben() -> None:
    """Gibt den Grafikspeicher wieder frei."""
    global _pipeline, _pipeline_art, _freisteller
    with _sperre:
        if _pipeline is None and _freisteller is None:
            return
        _pipeline, _pipeline_art, _freisteller = None, "", None
        gc.collect()
        import torch

        torch.cuda.empty_cache()


def freigeben_wenn_ungenutzt(sekunden: float) -> None:
    if (_pipeline is not None or _freisteller is not None) and time.time() - _zuletzt > sekunden and _sperre.acquire(blocking=False):
        try:
            freigeben()
        finally:
            _sperre.release()


def form_erzeugen(bilder: dict[str, Image.Image], ziel: Path, *, qualitaet: str, zufall: int, melde: Melder) -> str:
    """Schreibt das rohe Netz nach ziel und liefert den Namen des benutzten Modells."""
    global _zuletzt
    schritte, aufloesung = QUALITAET[qualitaet]
    with _sperre:
        art = "ein" if len(bilder) == 1 else "mehrere"
        p = _laden(art, melde)
        import torch

        eingabe = next(iter(bilder.values())) if art == "ein" else {ANSICHTEN[k]: b for k, b in bilder.items()}

        def rueckruf(schritt, *_):
            melde("Die Form entsteht", 0.25 + 0.5 * (schritt + 1) / schritte)
            if schritt + 1 >= schritte:
                melde("Oberfläche wird berechnet", 0.78)

        melde("Die Form entsteht", 0.25)
        try:
            netz = p(
                image=eingabe,
                num_inference_steps=schritte,
                guidance_scale=5.0,
                octree_resolution=aufloesung,
                num_chunks=100_000,
                generator=torch.Generator(device="cuda").manual_seed(zufall),
                callback=rueckruf,
                callback_steps=1,
                output_type="trimesh",
            )[0]
        except torch.cuda.OutOfMemoryError as e:
            freigeben()
            raise RuntimeError("Der Grafikspeicher reicht gerade nicht. Bitte Spiele oder andere KI-Programme schließen und erneut versuchen.") from e
        finally:
            _zuletzt = time.time()
        if netz is None or len(netz.faces) == 0:
            raise RuntimeError("Aus diesem Foto ließ sich keine Form berechnen. Bitte ein anderes Foto probieren.")
        netz.export(ziel)
    return "Hunyuan3D 2.1" if art == "ein" else "Hunyuan3D-2mv"
