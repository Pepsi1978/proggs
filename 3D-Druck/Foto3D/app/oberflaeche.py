"""Wertet das KI-Volumen nur nahe der Oberfläche fein aus.

Ersetzt HierarchicalVolumeDecoding aus Hunyuan3D: Dort wird die Schrittweite in eine Ganzzahl gewandelt und damit 0,
jede Berechnung bricht mit „expected a non-empty list of Tensors“ ab (Stand Dezember 2026).
"""
from __future__ import annotations

import torch
import torch.nn.functional as F


class Oberflaeche:
    @torch.no_grad()
    def __call__(self, latents, geo_decoder, bounds=1.01, num_chunks=100_000, octree_resolution=384, **_):
        if not isinstance(bounds, (int, float)):
            raise ValueError("Nur ein würfelförmiger Raum wird unterstützt.")
        geraet, art = latents.device, latents.dtype

        def werte(punkte: torch.Tensor, n: int) -> torch.Tensor:
            """Werte an Gitterpunkten (ganzzahlige Indizes) eines Gitters mit n Zellen je Kante."""
            teile = []
            for p in punkte.split(num_chunks):
                orte = p.float() * (2 * bounds / n) - bounds
                teile.append(geo_decoder(queries=orte[None].to(art), latents=latents)[0, :, 0].float())
            return torch.cat(teile)

        stufen = [octree_resolution]
        while stufen[0] % 2 == 0 and stufen[0] // 2 >= 60:
            stufen.insert(0, stufen[0] // 2)

        n = stufen[0]
        achse = torch.arange(n + 1, device=geraet)
        gitter = werte(torch.cartesian_prod(achse, achse, achse), n).view(1, 1, n + 1, n + 1, n + 1)
        for n in stufen[1:]:
            innen = (gitter > 0).float()
            groesster = F.max_pool3d(innen, 3, 1, 1)
            kleinster = -F.max_pool3d(-innen, 3, 1, 1)
            nah = ((groesster != kleinster) | (gitter.abs() < 0.95)).float()
            groesse = (n + 1,) * 3
            fein = F.interpolate(gitter, size=groesse, mode="trilinear", align_corners=True)
            maske = F.interpolate(nah, size=groesse, mode="trilinear", align_corners=True)[0, 0] > 0
            punkte = maske.nonzero()
            if len(punkte):
                fein[0, 0][maske] = werte(punkte, n)
            gitter = fein
        return gitter[0]
