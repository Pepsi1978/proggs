# Modelldatei `modell.mjs`

Eine Datei je Objekt. Sie läuft unverändert im Browser (Seite) und in Node (Prüfung), deshalb: keine `import`-Zeilen, kein Dateizugriff, nur Rechnen. Vorlage mit allen Bestandteilen: `vorlage/modell.mjs`.

```js
export const name = "Kabelhalter";
export const masse = [ … ];          // Maße A, B, C …
export function bauen(H, m) { … }    // gibt den Körper zurück
export function linien(m) { … }      // gibt die Maßlinien zurück
```

## Maße

| Feld | Bedeutung |
|---|---|
| `id` | Buchstabe A bis Z, danach AA, AB … Jeder Buchstabe genau einmal. |
| `name` | kurzer deutscher Name, den Frank am Objekt wiederfindet |
| `wert` | Startwert in mm, geschätzt aus Fotos und Beschreibung. Frank misst nach. |
| `aus`, `grund` | statt `wert`: Formel `(m) => …` und kurze Begründung. Die Seite füllt das Feld selbst aus. |
| `hinweis` | wo genau gemessen wird („innen“, „von Kante bis Lochmitte“) |
| `min`, `max` | Grenzen; `min` ist ohne Angabe 0 |
| `nullErlaubt` | `true`, wenn 0 sinnvoll ist (Eckenradius, Fase) |
| `einheit` | `"mm"` ist Vorgabe; sonst `"°"` oder `"Stück"` |
| `ohneLinie` | `true` für Maße ohne Strecke am Modell (Anzahl, Winkel) |

### Nur die nötigen Maße messen lassen

Frank misst nur, was sich nicht anders ergibt. Vor dem Schreiben der Liste drei Fragen stellen:

1. **Symmetrie:** Ist das Teil links/rechts, vorn/hinten oder rundum gleich? Dann nur eine Seite als `wert`, das Gegenstück als `aus: (m) => m.E, grund: "Symmetrie zu E"`. Gebaut wird mit `H.symX`, `H.symY`, `H.symXY`, `H.kreismuster`.
2. **Rechnung:** Ergibt sich ein Maß aus anderen (Restbreite, Lochabstand, Innenmaß aus Außenmaß und Wand)? Dann `aus: (m) => m.A - 2 * m.D, grund: "A − 2 · D"`.
3. **Kein Messwert:** Was Frank frei wählt oder was eine Norm vorgibt (Wandstärke, Schraubenloch, Spiel), bekommt einen guten Startwert und den Hinweis „frei wählbar“ oder die Norm.

Abgeleitete Maße behalten Buchstaben, Feld und Maßlinie. Frank kann sie auf der Seite mit „selbst messen“ lösen, wenn das Teil doch nicht symmetrisch ist. Deshalb in `bauen` und `linien` immer das abgeleitete Maß selbst benutzen (`m.F`), nie seine Formel wiederholen (`m.E`).

Abgeleitete Maße dürfen aufeinander aufbauen, die Reihenfolge ist egal. Ist die Symmetrie auf den Fotos nicht sicher zu erkennen, Frank in den Rückfragen einmal danach fragen.

## Körper bauen

Drucklage: Z zeigt nach oben, die Unterseite liegt auf Z = 0. Die größte ebene Fläche gehört aufs Bett. Alle Bausteine in `H` liegen in X und Y mittig um den Ursprung und stehen auf Z = 0.

| Baustein | Ergebnis |
|---|---|
| `H.quader(x, y, z)` | Quader |
| `H.rundquader(x, y, z, r)` | Quader mit gerundeten senkrechten Kanten |
| `H.kissen(x, y, z, r)` | Quader, alle Kanten gerundet |
| `H.zylinder(d, h, dOben?)` | Zylinder oder Kegel, Achse Z |
| `H.kugel(d)` | Kugel um den Ursprung |
| `H.rechteck(x, y)`, `H.rundrechteck(x, y, r)`, `H.kreis(d)`, `H.profil([[x, y], …])` | Flächen (Punkte gegen den Uhrzeigersinn) |
| `H.extrudiere(flaeche, h)` | Fläche nach oben ziehen |
| `H.drehkoerper(flaeche, grad = 360)` | Fläche (rechts der Y-Achse, Y = Höhe) um Z drehen |
| `H.vereine(a, b, …)` | Körper zusammenfügen |
| `H.schneide(basis, a, b, …)` | Bohrungen, Taschen, Ausschnitte abziehen |
| `H.symX(t)`, `H.symY(t)`, `H.symXY(t)` | Körper plus Spiegelbild an X = 0, Y = 0, beiden |
| `H.kreismuster(t, n, startGrad)` | n-mal um Z verteilen |
| `H.reihe(t, n, [dx, dy, dz])` | n-mal aufreihen |

Jeder Körper kann außerdem: `.translate([x, y, z])`, `.rotate([gradX, gradY, gradZ])`, `.mirror([nx, ny, nz])`, `.scale(f)`, `.add(k)`, `.subtract(k)`, `.intersect(k)`, `.hull()`, `.trimByPlane([nx, ny, nz], abstand)`. Flächen können: `.translate([x, y])`, `.rotate(grad)`, `.offset(delta, "Round")`, `.add`, `.subtract`, `.intersect`, `.hull()`. Mehrere Körper umhüllen: `H.Manifold.hull([a, b])`. Runde Formen bekommen als letzte Angabe `H.Q` für feine Auflösung, die Bausteine setzen das selbst.

Rezepte:

```js
// Durchgangsbohrung: etwas länger als das Teil, damit oben und unten sauber offen
const loch = H.zylinder(m.D, m.C + 2).translate([x, y, -1]);
// Senkung für Senkkopfschraube (90 Grad) von oben
const senkung = H.zylinder(m.D, m.D / 2 + 0.01, m.D * 2).translate([x, y, m.C - m.D / 2]);
// Langloch der Länge L
const langloch = H.extrudiere(H.CrossSection.hull([H.kreis(m.D).translate([-L / 2, 0]), H.kreis(m.D).translate([L / 2, 0])]), m.C + 2).translate([0, 0, -1]);
// Winkel oder L-Profil: Seitenansicht zeichnen, ziehen, aufstellen
const winkel = H.extrudiere(H.profil([[0, 0], [m.A, 0], [m.A, m.C], [m.C, m.C], [m.C, m.B], [0, m.B]]), m.T).rotate([90, 0, 0]);
// Liegende Bohrung (Achse X): Zylinder kippen
const quer = H.zylinder(m.D, m.A + 2).rotate([0, 90, 0]).translate([-m.A / 2 - 1, 0, m.H]);
// 45-Grad-Fase an der Unterkante gegen den Elefantenfuß: Kegelstumpf als unterste 0,4 mm
```

## Für den Druck konstruieren

- **Wandstärke:** mindestens 1,2 mm, tragend 2 bis 3 mm. Bei 0,4er Düse sind Vielfache von 0,45 mm günstig.
- **Überhänge:** bis 45 Grad ohne Stützen. Lieber eine Schräge oder Fase als eine waagerechte Auskragung. Liegende Bohrungen ab 6 mm oben mit einer Spitze (Tropfenform) versehen.
- **Belastung:** Schichten halten quer am schlechtesten. Haken, Clips und Laschen so legen, dass die Kraft entlang der Schichten läuft, nicht sie auseinanderzieht.
- **Passungen (gilt für Passgenauigkeit als Schwerpunkt):** Loch für einen Stift, der klemmen soll: Nennmaß + 0,1 mm. Leicht steckbar: + 0,2 mm. Frei beweglich: + 0,4 mm. Teil, das in eine Öffnung soll: Nennmaß − 0,2 mm. Diese Zugabe steht als eigenes Maß „Spiel“ (frei wählbar) in der Liste oder im Hinweis, damit Frank weiß, dass er das reine Messmaß einträgt.
- **Schrauben:** Durchgangsloch M3 3,4 mm, M4 4,5 mm, M5 5,5 mm, M6 6,6 mm. Schraube direkt ins Plastik: M3 2,8 mm, M4 3,6 mm. Einschmelzmutter M3: 4,0 mm Loch, 5 mm tief. Gewinde unter M6 nicht drucken.
- **Kanten:** Unterkante mit 0,4-mm-Fase statt Rundung (Rundungen am Bett drucken unsauber). Außenkanten 0,5 bis 1 mm gerundet fühlen sich besser an.
- **Größe:** Druckraum 250 × 220 × 270 mm. Was größer ist, teilen und verbinden.

## Maßlinien

`linien(m)` gibt je Buchstabe eine Linie zurück:

```js
{ id: "A", von: [x, y, z], nach: [x, y, z], versatz: [0, -10, 0] }
```

- `von` und `nach` sind die zwei Punkte am Körper, zwischen denen Frank misst. Der Abstand muss dem Maß entsprechen; `pruefen.mjs` meldet jede Abweichung.
- `versatz` schiebt die Linie vom Körper weg (Hilfslinien entstehen von selbst). 6 bis 12 mm nach außen, bei kleinen Teilen weniger. Linien auf verschiedene Seiten und Abstände verteilen, damit sich die Buchstaben nicht überdecken.
- Durchmesser: Linie quer über den Kreis. Radius: vom Mittelpunkt zum Rand. Dicke: an einer Ecke senkrecht.
- Eine Linie je Buchstabe. Winkel und Stückzahlen haben keine Linie (`ohneLinie: true`).
- Stimmt die Länge absichtlich nicht mit dem Maß überein (selten), `frei: true` setzen.
