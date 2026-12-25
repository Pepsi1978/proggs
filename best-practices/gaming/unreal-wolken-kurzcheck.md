# Kurzcheck: Volumenwolken Unreal 5.9 (Stand 25.12.2026 22:55)
- Klotzige, glatte Wolken: Standard-Sichtschritt ist 156 m (15 km / (96 x ViewSampleCountScale)). ViewSampleCountScale 8, DistanceToSampleMaxCount 5, ShadowViewSampleCountScale 4, ShadowTracingDistance 2,5 km, r.VolumetricRenderTarget.Mode 2.
- Nie ein Höhenfeld hochziehen: ergibt immer senkrechte Wände. Bedeckung x Höhenprofil per Remap mit 3D-Perlin-Worley verrechnen, dann nur die Ränder mit feinem Worley abtragen.
- Mitgeliefert und kostenlos: Plugin „Volumetrics“ (M_VolumetricCloud_03_…, Profile, Wolkenmalerei) und /Engine/EngineSky/VolumetricClouds.
- Extinktion je Meter: Stratus 0,04 bis 0,06, Cumulus 0,05 bis 0,12, Cirrus unter 0,002.
- Echt wirkt: viele kleine und wenige große Wolken (Potenzgesetz), flache graue Basis auf gemeinsamer Höhe, Ränder teils scharf, teils ausgefranst, Rauschstufen 1000/300/90/25 m, mindestens zwei Schichten.
- Volltext: unreal-wolken.md
