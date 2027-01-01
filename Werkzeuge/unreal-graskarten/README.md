# Unreal-Graskarten prüfen und reparieren (ohne KI, ohne Unreal)

Wofür: Gras und Kleinpflanzen aus dem Landschaftsmaterial fehlen oder sind vergraben. Hintergrund und Schnelllösung: `bugs/gaming/unreal-engine.md` Nr. 151. Gebaut und im Einsatz bewiesen am 01.01.2027 (Unreal 5.9.0): 35 kaputte Stücke gefunden, repariert, 0 übrig.

| Programm | Was es tut | Dauer |
|---|---|---|
| `grasnaht.py <Karte> [aus.json]` | liest die gespeicherten Grasdaten jedes Geländestücks und meldet falsche Höhen; Rückgabe 1 = kaputt | 1 bis 3 min |
| `grasreparatur.py <Karte live> <Karte Sicherung> <Arbeitsordner> [los oder zurueck]` | ersetzt nur die Grasdaten der kaputten Stücke durch die der Sicherung; Trockenlauf ist Vorgabe | 1 min |

`<Karte>` ist der Ordner `Projekt/Content/__ExternalActors__/…/<Kartenname>`. Der Arbeitsordner muss `nahttest_live.json` enthalten (Ausgabe von grasnaht.py). Python mit numpy nötig. Unreal muss beim Schreiben ganz geschlossen sein. Nach jedem Neurechnen von Graskarten grasnaht.py fahren, vor jedem solchen Umbau die Karte sichern.

Stand der Proben (01.01.2027): Erkennen an Kopien der kaputten Dateien bestanden (35 von 36 Stücken). Das Schreiben mit `los` lief in der Projektfassung an den echten Dateien; die neutrale Fassung wird beim nächsten geschlossenen Unreal nachgeprüft.

**Vorbeugen:** `gelaendebilder.py` im Editor VOR jedem Neurechnen der Graskarten ausführen (KARTE anpassen), danach rechnen, speichern, `grasnaht.py`: Soll 0.
