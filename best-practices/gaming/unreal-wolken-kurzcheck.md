# Kurzcheck: Volumenwolken Unreal 5.9 (Stand 26.12.2026 22:58, erprobt und abgenommen)
- **Körnige Ränder bei jeder Auflösung:** In Conservative Density nie `ShadowSampleDistance` benutzen, der Wert stammt dort von der vorigen Probe. Zufallsversatz zur Sonne höchstens ein Viertel des Probenabstands.
- **Gute Werte:** r.VolumetricRenderTarget.Mode 0, PreferAsyncCompute 1, DistanceToSampleMaxCount 6, ViewRaySampleMaxCount 768, SampleMinCount 16, StepSizeOnZeroConservativeDensity 3, Sichtproben-Faktor 4. Faktor 8 kostete 30 ms je Bild in 4K, Mode 1 rechnet viermal so viele Bildpunkte wie 0.
- **Erst eingrenzen:** Bild bei 50 und 100 % Auflösung vergleichen. Wird das Korn nur kleiner, ist die Auflösung nicht schuld.
- Klotzige, glatte Wolken: zu wenige Sichtproben (Standard-Schritt 156 m) oder ein hochgezogenes Höhenfeld.
- Nie ein Höhenfeld hochziehen: ergibt immer senkrechte Wände. Bedeckung x Höhenprofil per Remap mit 3D-Perlin-Worley verrechnen, dann nur die Ränder mit feinem Worley abtragen.
- Mitgeliefert und kostenlos: Plugin „Volumetrics“ (M_VolumetricCloud_03_…, Profile, Wolkenmalerei) und /Engine/EngineSky/VolumetricClouds.
- Extinktion je Meter: Stratus 0,04 bis 0,06, Cumulus 0,05 bis 0,12, Cirrus unter 0,002.
- Echt wirkt: viele kleine und wenige große Wolken (Potenzgesetz), flache graue Basis auf gemeinsamer Höhe, Ränder teils scharf, teils ausgefranst, Rauschstufen 1000/300/90/25 m, mindestens zwei Schichten.
- Volltext: unreal-wolken.md
