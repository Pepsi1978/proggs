"""Macht aus dem rohen KI-Netz ein geschlossenes, druckfertiges Modell in Millimetern."""
from __future__ import annotations

import os
from pathlib import Path

import manifold3d as m3d
import numpy as np
import trimesh
from scipy.sparse import coo_matrix
from scipy.sparse.csgraph import connected_components

MAX_DREIECKE = 500_000


def _manifold(netz: trimesh.Trimesh) -> m3d.Manifold | None:
    """Liefert einen geprüften, geschlossenen Körper oder None, wenn das Netz Löcher oder Fehler hat."""
    netz = netz.copy()
    netz.merge_vertices()
    if len(netz.faces) == 0:
        return None
    try:
        koerper = m3d.Manifold(m3d.Mesh(
            vert_properties=np.asarray(netz.vertices, dtype=np.float32),
            tri_verts=np.asarray(netz.faces, dtype=np.uint32),
        ))
    except m3d.ManifoldError:  # neuere Fassungen werfen, statt status() zu setzen
        return None
    if koerper.status() != m3d.Error.NoError or koerper.is_empty():
        return None
    return koerper


def _netz(koerper: m3d.Manifold) -> trimesh.Trimesh:
    m = koerper.to_mesh()
    return trimesh.Trimesh(np.asarray(m.vert_properties)[:, :3], np.asarray(m.tri_verts), process=False)


def _reparieren(netz: trimesh.Trimesh) -> m3d.Manifold | None:
    """Zweiter Versuch: fehlerhafte Kanten auftrennen und Löcher schließen."""
    import pymeshlab

    ms = pymeshlab.MeshSet()
    ms.add_mesh(pymeshlab.Mesh(netz.vertices, netz.faces))
    ms.meshing_remove_duplicate_faces()
    ms.meshing_remove_duplicate_vertices()
    ms.meshing_repair_non_manifold_edges()
    ms.meshing_repair_non_manifold_vertices()
    ms.meshing_close_holes(maxholesize=2000, selfintersection=False)
    ms.meshing_re_orient_faces_coherently()
    m = ms.current_mesh()
    return _manifold(trimesh.Trimesh(m.vertex_matrix(), m.face_matrix(), process=False))


def _voxel(netz: trimesh.Trimesh) -> m3d.Manifold | None:
    """Letzter Ausweg: Körper aus kleinen Würfeln neu aufbauen. Immer geschlossen, aber etwas gröber."""
    raster = netz.voxelized(netz.extents.max() / 300).fill(method="orthographic")  # füllt auch, wenn die Haut Löcher hat
    neu = raster.marching_cubes
    neu.apply_transform(raster.transform)
    trimesh.repair.fix_normals(neu)
    return _manifold(neu)


def _hauptteil(netz: trimesh.Trimesh) -> tuple[trimesh.Trimesh, float]:
    """Nur die größte zusammenhängende Außenhaut, ohne lose Teile und innere Hohlräume.

    Zweiter Wert: Anteil des Volumens, der mit losen Teilen wegfällt.
    """
    netz.merge_vertices()
    f, v = netz.faces, netz.vertices
    kanten = coo_matrix((np.ones(len(f) * 2), (np.r_[f[:, 0], f[:, 1]], np.r_[f[:, 1], f[:, 2]])), shape=(len(v), len(v)))
    teil = connected_components(kanten, directed=False)[1][f[:, 0]]
    inhalt = np.bincount(teil, np.einsum("ij,ij->i", v[f[:, 0]], np.cross(v[f[:, 1]], v[f[:, 2]])) / 6)
    if inhalt.sum() < 0:  # Dreiecke zeigen nach innen
        netz.invert()
        inhalt = -inhalt
    aussen = inhalt[inhalt > 0].sum()
    if not aussen:
        return netz, 0.0
    bester = int(inhalt.argmax())
    netz.update_faces(teil == bester)
    netz.remove_unreferenced_vertices()
    return netz, 1 - inhalt[bester] / aussen


def _groesster_teil(koerper: m3d.Manifold) -> m3d.Manifold:
    return max(koerper.decompose(), key=lambda t: t.volume(), default=koerper)


def druckfertig(roh: Path, ziel_ordner: Path, *, hoehe_mm: float, stand: str) -> dict:
    """stand: „flach“ (Unterseite begradigen), „sockel“ (runde Platte darunter) oder „keine“."""
    netz = trimesh.load(roh, force="mesh")
    # KI-Netz: Y zeigt nach oben. Druck: Z zeigt nach oben, die Vorderseite nach vorn.
    netz.apply_transform(trimesh.transformations.rotation_matrix(np.pi / 2, [1, 0, 0]))
    hinweise: list[str] = []

    netz, verlust = _hauptteil(netz)
    koerper = _manifold(netz)
    if koerper is None:
        koerper = _reparieren(netz)
        if koerper is not None:
            hinweise.append("Löcher im Modell wurden automatisch geschlossen.")
    if koerper is None:
        koerper = _voxel(netz)
        hinweise.append("Das Modell musste neu aufgebaut werden, feine Einzelheiten sind etwas weicher.")
    if koerper is None:
        raise RuntimeError("Aus diesem Foto entstand kein geschlossenes Modell. Bitte ein anderes Foto oder einen neuen Versuch probieren.")

    koerper = _groesster_teil(koerper)
    if verlust > 0.02:
        hinweise.append(f"Lose Teile ({verlust:.0%} des Volumens) wurden entfernt, weil sie in der Luft hängen würden.")

    def auf_null(k: m3d.Manifold) -> m3d.Manifold:
        x0, y0, z0, x1, y1, _ = k.bounding_box()
        return k.translate((-(x0 + x1) / 2, -(y0 + y1) / 2, -z0))

    def auf_hoehe(k: m3d.Manifold, hoehe: float) -> m3d.Manifold:
        b = k.bounding_box()
        f = hoehe / (b[5] - b[2])
        return auf_null(k.scale((f, f, f)))

    sockel = min(3.0, hoehe_mm * 0.08) if stand == "sockel" else 0.0
    koerper = auf_hoehe(koerper, hoehe_mm - sockel)
    if stand in ("flach", "sockel"):
        schnitt = max(0.3, hoehe_mm * 0.008)
        koerper = auf_hoehe(_groesster_teil(koerper.trim_by_plane((0, 0, 1), schnitt)), hoehe_mm - sockel)
    if sockel:
        punkte = np.asarray(koerper.to_mesh().vert_properties)[:, :2]
        zs = np.asarray(koerper.to_mesh().vert_properties)[:, 2]
        fuss = punkte[zs < hoehe_mm * 0.1]
        mitte = (fuss.min(0) + fuss.max(0)) / 2
        radien = (fuss.max(0) - fuss.min(0)) / 2 * np.sqrt(2) + 2
        platte = m3d.Manifold.cylinder(sockel + 0.2, 1.0, 1.0, 160).scale((float(radien[0]), float(radien[1]), 1.0))
        koerper = platte + koerper.translate((-float(mitte[0]), -float(mitte[1]), sockel))
        koerper = auf_null(koerper)

    # Überflüssige Dreiecke zusammenfassen. In der STL-Datei fallen Ecken mit gleichen Koordinaten zusammen; winzige
    # Dreiecke würden dort zu Fehlern. Deshalb so lange gröber werden, bis das Netz auch danach noch heil ist.
    toleranz = 0.01
    while True:
        klein = koerper.simplify(toleranz)
        fertig = _netz(klein)
        fertig.merge_vertices(digits_vertex=5)
        heil = fertig.is_watertight and fertig.is_winding_consistent
        if (heil and len(fertig.faces) <= MAX_DREIECKE) or toleranz > 0.15:
            break
        toleranz *= 1.6

    for name in ("modell.stl", "modell.3mf"):
        tmp = ziel_ordner / f"neu-{name}"
        fertig.export(tmp)
        os.replace(tmp, ziel_ordner / name)
    x, y, z = (round(float(v), 1) for v in fertig.extents)
    if min(x, y) > 215 or max(x, y) > 245 or z > 265:
        hinweise.append("Das Modell ist größer als der Druckraum des CORE One+. Bitte eine kleinere Höhe wählen.")
    return {
        "masse": [x, y, z],
        "dreiecke": len(fertig.faces),
        "volumen_cm3": round(float(koerper.volume()) / 1000, 1),
        "geschlossen": bool(heil),
        "hinweise": hinweise,
    }
