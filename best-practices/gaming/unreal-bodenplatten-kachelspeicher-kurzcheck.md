# Kurzcheck: Bodenplatten (Runtime Virtual Texture) für teure Böden in Unreal 5
Stand 01.01.2027, 21:27 Uhr · Volltext: unreal-bodenplatten-kachelspeicher.md
- **Ab genau 2 m aus dem Speicher:** am Waldweg im Durchschnitt 34,6 auf 45,1 fps, am Straßenrand (Median, kleiner Vorrat) 40,2 auf 48,5, leere Welt ab 4 m 55,0 auf 92,3 (4K, RTX 5090, echte fps). Näher (1 m, 0 m) bringt nichts mehr und wird sichtbar unscharf.
- **Platte:** 1.024 x 1.024 Punkte, Rand 2, 4.096 Platten je Kartenseite, rund 2,3 x 3,2 m groß, 0,22 x 0,32 cm je Punkt; 2,5 MB je Platte.
- **Vorrat rund 560 MB, 225 Platten** (`r.VT.PoolSizeScale 9`; mehr lässt die größte Textur nicht zu). Zu klein heißt: Unreal füllt sogar im Stand dauernd nach, jede Füllung ein Ruckler von 15 bis 20 ms. Gemessen am Waldweg: Faktor 4 Durchschnitt 42,5 fps, schlechtestes 1 % 21,0; Faktor 9 Durchschnitt 45,1, schlechtestes 1 % 38,7. 8-GB-Karten: Platten zu 512 Punkten, 128 MB (gerechnet).
- **fps immer als Durchschnitt und schlechtestes 1 % angeben:** Der Median (46,1) verschwieg das Nachfüllen.
- **Volumen nie schmaler als 1:1,41,** sonst halbiert Unreal die Feinheit der kürzeren Seite still.
- **Volle Rechnung bleibt:** näher als 2 m, steiler als rund 45 Grad, bei Nässe, in den äußersten 10 m des Volumens.
- **Nach dem Bodenbau:** Geländebilder laden, Graskarten neu, Nahtprüfung (bugs/gaming/unreal-engine.md Nr. 151).
- **Verkaufsfassung:** `r.GeneralPurposeTweak` gibt es dort nicht (fest 1), eigenen Materialwert für die 2 m nehmen.
