# Bodenplatten: fertig gemischter Boden aus dem Kachelspeicher (Runtime Virtual Texture) in Unreal 5
Stand 01.01.2027, 21:27 Uhr · Unreal Engine 5.9.0 · erprobt in einer offenen Landschaft von rund 9 x 13 km mit Wald, Gras, Schotterwegen und Asphalt. [M] selbst gemessen, [Q] im Engine-Quelltext gelesen, [R] gerechnet, [V] vermutet.

## Worum es geht
Ein fotorealistischer Boden mischt viele Lagen (Erde, Moos, Kies, Asphalt, Spuren, Ränder) für JEDEN Bildpunkt in JEDEM Bild neu. Hier waren das rund 84.000 Shader-Befehle. Mit Bodenplatten rechnet die Grafikkarte jede Bodenstelle einmal, legt das Ergebnis als fertiges Bild ab und liest danach nur noch ab. So machen es auch große Studios (Battlefield: Procedural Virtual Texturing).

## Ergebnis [M] (4K mit DLAA, RTX 5090, ungepackt, ohne Zwischenbilder, Augenhöhe 1,70 m)
| Platten | Waldweg mit Gras | Straßenrand mit Gras | leere Welt (ältere, gröbere Platten) |
|---|---|---|---|
| aus | 35,1 fps | 40,2 | 55,0 |
| ab 30 m | 34,8 (ältere Platten) | – | 56,2 |
| ab 15 m | 35,4 (ältere Platten) | – | 64,3 |
| ab 8 m | 36,7 (ältere Platten) | – | 75,8 |
| ab 4 m | 41,1 | 46,0 | 92,3 |
| **ab 2 m** | **46,1** | **48,5** | – |
| ab 1 m | 45,1 | – | – |
| ab 0 m | 44,6 | – | – |
**Achtung, die Tabelle zeigt Medianwerte mit zu kleinem Vorrat (Faktor 4).** Echter Durchschnitt am Waldweg: ohne Platten 34,6 fps, ab 2 m mit Faktor 4 42,5 fps (schlechtestes 1 % 21,0), mit Faktor 9 **45,1 fps (schlechtestes 1 % 38,7, kein Bild über 33 ms)** [M].
**Warum 2 m der beste Wert ist:** Beim Blick nach vorn liegt aus 1,70 m Augenhöhe fast aller sichtbare Boden weiter als 2 m weg. Näher heranzugehen erfasst kaum noch Fläche, kostet aber Schärfe. Urteil des Auftraggebers am 4K-Bildschirm, einzeln im Vollbild: ab 2 m kein Unterschied, darunter zu unscharf.
**Gilt das auch woanders?** Die Grenze hängt an der Augenhöhe: Fahrzeug- und Brustkamera (1,0 bis 1,3 m) eigens messen. Im Fahren noch nicht gemessen (Füllen neuer Platten kostet dann Zeit).

## Bauart
| Einstellung | Wert | Bemerkung |
|---|---|---|
| Inhalt | Farbe, Normale, Rauheit, Glanz | Verschattung (AO) in die Farbe rechnen, sonst springt die Helligkeit am Übergang |
| Plattengröße | 1.024 x 1.024 Punkte (Tile Size 4) | 512 Punkte (Tile Size 3) ist halb so fein und für schwache Karten |
| Rand je Platte | 2 (Tile Border Size) | für sauberes Filtern |
| Plattenzahl | 2 hoch 12 = 4.096 je Seite (Tile Count 12) | Obergrenze ohne adaptive Seitentabelle |
| Fläche | 9.379 x 13.262 m | 0,22 x 0,32 cm je Punkt, feinste Platte rund 2,3 x 3,2 m [R] |
| kleinere zweite Karte | 6.120 x 6.630 m, sonst gleich | 0,15 x 0,16 cm je Punkt, Platte rund 1,5 x 1,6 m [R]; noch nicht im Spiel erprobt |
| Grafikspeicher | 2,5 MB je Platte zu 1.024, 0,63 MB zu 512 | DXT5, BC5 und DXT1 [Q] |
| Vorrat | rund 560 MB = 225 Platten | `r.VT.PoolSizeScale 9` (Obergrenze durch die größte Textur). Mit Faktor 4 (256 MB, 100 Platten) füllt Unreal im Stand 9 bis 11 Platten je Sekunde nach. Mittlere Stufen 4 bis 6, 8-GB-Karten 2. Keine eigene Pool-Zeile in DefaultEngine.ini, sie schaltet den Faktor ab [Q] |
| Zwei Speicher | gleiche Plattengröße und Formate | teilen sich dann EINEN Vorrat |
| Grenze | 2 m, darüber 15 % weicher Übergang | im Material über die Entfernung zur Kamera |
| Füllzeit je Platte | rund 1,5 ms (1.024) oder 0,35 ms (512) auf RTX 5090 [R] | auf RTX 3070 rund 5,0 und 1,2 ms: dort 512 nehmen, höchstens 2 Platten je Bild (`r.VT.MaxUploadsPerFrame`) |

## Was weiter voll gerechnet wird
- näher als 2 m · Gelände steiler als rund 45 Grad (von oben gefüllte Platten sind dort über 1,4-fach gestreckt; weicher Übergang 39 bis 46 Grad) · Regen, Nässe, Pfützen und Tau · die äußersten 10 m des Volumens, danach 10 m Überblendung.
- Form und Verschiebung der Steine bleiben überall, nur die Farbrechnung kommt aus dem Speicher.
- Eigene Netze auf dem Boden (Stege, Trailkörper, lose Steine) lesen den Speicher nicht und behalten volle Schärfe.

## Einbau, Reihenfolge
1. Laufzeit-Textur anlegen, Volumen über das ganze Gelände legen. **Seitenverhältnis unter 1:1,41 halten** (RuntimeVirtualTexture.cpp:336): notfalls das Volumen über den Rand hinaus verbreitern.
2. Im Bodenmaterial den Ausgang „Runtime Virtual Texture Output“ anschließen. Fehlt er, füllt Unreal nichts und der Boden wird in der Ferne schwarz. Liest und füllt derselbe Knoten, die Stoff-Eigenschaft „Relax Runtime Virtual Texture Restrictions“ setzen.
3. Beim Füllen trocken, ohne kurzlebige Spuren und mit der Punktgröße der Platte rechnen, nicht mit der Kameraentfernung.
4. Geländeteilen den Speicher zuweisen. Das speichert Gelände: danach Geländebilder laden, Graskarten neu rechnen, Nahtprüfung (Bug 151).
5. Nachladebremse nah: Der Leseknoten fordert sonst auch Platten an, die nie gezeigt werden (T734, noch nicht erprobt).
6. Materialkopien für andere Karten brauchen ihren EIGENEN Speicher, sonst lesen sie verschmierte Randpunkte.
7. Messen: an mehreren Orten, mit Schwarzprobe gegen „aus“, Blick nach vorn und im Fahren; Bildurteil einzeln im Vollbild.

## Fallen, die wir hatten
- **Vorrat zu klein, und der Median verschweigt es:** Im Stand wurden dauernd Platten verdrängt und neu gefüllt, je Füllung 15 bis 20 ms (1.024er Platten) oder rund 6 ms (512er). Die Messung mit dem Median zeigte 46,1 fps, der Durchschnitt war 42. Erkennen: Zähler der gefüllten Platten je Sekunde im Stand muss 0 sein, Vergröberung durch vollen Vorrat (`r.VT.Residency.Show 1`) ebenfalls 0.
- Engine-Vorgabe von `r.GeneralPurposeTweak` ist 1: Als Entfernungsregler im Test heißt das „ab 1 m an“, wenn man es nicht abfängt. **In der Verkaufsfassung (Shipping, auch Test) ist der Regler herauskompiliert und steht fest auf 1 [Q, SceneRendering.cpp]:** Wer 1 als „aus“ behandelt, liefert das Spiel ohne Bodenplatten aus. Fürs fertige Spiel einen eigenen Materialwert (Material Parameter Collection) nehmen und die fps in der Shipping-Fassung nachmessen.
- Schattenflecken im Wind lassen eine Schwarzprobe falsch anschlagen: nah großzügigere Grenze.
- Grüne und rote Flecken in der Lupe stammen vermutlich von der Verdichtung (DXT); in echter Größe unsichtbar.

## Füllen beschleunigen: nur einmal rechnen (02.01.2027, Unreal 5.9, gemessen)
- **Befund:** Der Ausgang zum Kachelspeicher ruft einen großen eigenen Knoten je Kanal einmal auf, also viermal. Dazu meldet ein Stoff mit mehreren Leseplätzen nur jedes fünfte Bild Bedarf an. Beides zusammen gab Füllbilder von über 30 ms.
- **Abhilfe:** Ergebnis des ersten Aufrufs in `static`-Variablen merken und den übrigen zurückgeben; eigener zweiter Knoten ohne Leseknoten am Ausgang. Füllshader 270.000 auf 86.000 Befehle, schlechtestes 1 % beim Umsehen 21 auf 37 fps.
- **Falle Voraufruf:** `VirtualTextureMaterial.usf` ruft `CalcPixelMaterialInputs` auf, BEVOR die Weltposition gesetzt ist. Wer sich diesen Aufruf merkt, füllt jede Platte mit dem Boden vom Ort 0/0/0: überall glatt grau. Den ersten Aufruf mit Position 0 überspringen und nicht merken. Ein Vergleich „gleicher Ort“ statt eines Merkzeichens verhindert das Zusammenfassen durch den Übersetzer (390.000 Befehle).
- **Falle Kopien des Stoffs:** Was eine Kopie hinter dem Merken noch einfärbt, fehlt den Platten, oder es wirkt im Übergang doppelt.
- **Falle Eingangsname:** Der Eingang für die Stufenverschiebung heißt je nach Betriebsart „Mip Bias“ oder „Mip Level“, nicht `MipValue`; die Verbindung schlägt sonst still fehl.

## Steilhang mit Platten glatt und zu hell (02.01.2027, Unreal 5.9, gemessen; Ursache gelesen und gerechnet)
- **Symptom:** Auf einem 51-Grad-Grashang verschwindet mit Bodenplatten das Relief, der Hang wird rund doppelt so hell und der Hausschatten hart. Flacher Boden sieht gleich aus. In sechs Bildern reproduzierbar.
- **Ursache:** Der Stoff arbeitet mit Normalen in Flächenrichtung (Tangentenraum). Der Ausgang `RuntimeVirtualTextureOutput.Normal` erwartet aber die **Weltnormale**. Ungedreht gespeichert steht jede Fläche für das Licht waagerecht. Auf flachem Boden fällt das nicht auf.
- **Fix:** zwischen Normale und Plattenausgang einen `Transform` von Tangent nach World setzen, beim Lesen zurück; dazu eine Hangsperre (39 bis 45 Grad) wie beim großen Bodenstoff.
- **Lohnt es sich überhaupt?** Vorher messen, was bremst. In unserer Kleinstadt ist der Bodenstoff leicht (9.554 statt 92.025 Shaderbefehle): Platten sparen dort unter 0,1 ms, also 0 fps, und sind deshalb ausgeschaltet. (Berichtigt am 02.01.2027: Der Zeichenfaden bremst dort NICHT, er wartet nur auf die Verdeckungsabfragen der Grafikkarte, `EventWait/Visibility`; `RenderThreadTime` zählt dieses Warten mit.)
- **Prüfregel:** Platten nie nur auf flachem Boden abnehmen. Immer ein Steilhang bei tiefer Sonne, mit und ohne Platten, gleiche Uhrzeit.
