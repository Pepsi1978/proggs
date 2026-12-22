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
| `gruppe` | Überschrift, unter der das Maß auf der Seite steht („Grundkörper“, „Bohrung 3“). Ab etwa zwölf Maßen immer vergeben. |
| `ohneLinie` | `true` für Maße ohne Strecke am Modell (Anzahl, Winkel) |
| `durchmesser` | nur wenn der Name „Durchmesser“ nicht enthält: `true` zeigt im Handy das Ø vor der Zahl |

### Nur die nötigen Maße messen lassen

Frank misst nur, was sich nicht anders ergibt. **Maßplan zuerst (Pflicht, vor dem Schreiben von `modell.mjs`):** Leg alle Fotos nebeneinander (vorn, hinten, Seiten, oben, unten, schräg) und liste jede Kante, jede Bohrung, jeden Abstand und jedes Längenverhältnis, das die Form bestimmt. Ordne jedes Maß genau einer Art zu und schreib sie als Kommentar über `masse` in `modell.mjs`:

- **messen** (`wert`): Passmaße, die an ein Gegenstück, eine Schraube, eine Wand oder ein Gerät passen müssen, und Grundmaße, aus denen alles andere folgt (meist Länge, Breite, Höhe). Passmaße nie aus Fotoverhältnissen schätzen, sie werden immer gemessen; ein Foto liefert keine Millimeter.
- **Symmetrie** (`aus`): Gegenstück, das eine andere Ansicht als gleich zeigt. Erst als symmetrisch werten, wenn mindestens zwei Ansichten es bestätigen; sonst Frank in den Rückfragen fragen.
- **Rechnung** (`aus`): eindeutig aus gemessenen Maßen bestimmbar (Summe, Differenz, Mitte, Innen = Außen − 2 · Wand, Lochabstand bei gleichmäßiger Teilung).
- **Verhältnis aus den Fotos** (`aus`): nicht passkritisch und nicht messbar (Rundungen, Wölbungen, Fasen, Übergänge), aus der Ansicht abgelesen, in der es am geradesten zu sehen ist, als Anteil eines gemessenen Maßes.

Ziel: so wenige Messwerte wie möglich, aber jedes Maß, das für die Passgenauigkeit zählt und sich nicht eindeutig ableiten lässt, bleibt ein Messwert. Die Seite zeigt Frank in der Eingabe nur die Messwerte; berechnete Maße füllt sie selbst aus und blendet sie nur auf Wunsch ein. `pruefen.mjs` meldet gleiche Startwerte und Spiegelsymmetrie als Hinweis auf übersehene Ableitungen.

Für die Zuordnung diese Fragen stellen:

1. **Symmetrie:** Ist das Teil links/rechts, vorn/hinten oder rundum gleich? Dann nur eine Seite als `wert`, das Gegenstück als `aus: (m) => m.E, grund: "Symmetrie zu E"`. Gebaut wird mit `H.symX`, `H.symY`, `H.symXY`, `H.kreismuster`.
2. **Rechnung:** Ergibt sich ein Maß aus anderen (Restbreite, Lochabstand, Innenmaß aus Außenmaß und Wand)? Dann `aus: (m) => m.A - 2 * m.D, grund: "A − 2 · D"`.
3. **Kein Messwert:** Was Frank frei wählt oder was eine Norm vorgibt (Wandstärke, Schraubenloch, Spiel), bekommt einen guten Startwert und den Hinweis „frei wählbar“ oder die Norm.

4. **Nicht messbar:** Rundungen, Wölbungen, Übergänge und alles, was Frank mit dem Messschieber nicht greifen kann, schätzt du aus den Fotos im Verhältnis zu einem messbaren Maß: `aus: (m) => 0.12 * m.B, grund: "aus den Fotos: etwa 12 % der Breite"`. So wächst die Rundung mit, wenn Frank die Breite einträgt, und er muss sie nicht messen.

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

## Runde Körper und freie Formen

Der Weg richtet sich nach dem Objekt. Entscheide selbst und sag Frank in einem Satz, welchen Weg du nimmst:

| Objekt | Weg | Was Frank misst |
|---|---|---|
| Kantiges Maßteil (Halter, Adapter, Gehäuse, Platte) | Grundkörper, Schnitte, Bohrungen | die wichtigen Maße; der Rest ist abgeleitet |
| Rundes Maßteil mit festen Maßen (Computermaus, Griff, Knauf, Schale) | Querschnitte mit `H.schichten`, Ellipsoide, `H.kissen`, `H.knete`; Passflächen und Bohrungen kantig dazu | Länge, Breite, Höhe und die Passmaße; Wölbungen und Rundungen abgeleitet aus den Fotos |
| Freie Figur ohne Passmaße (Weihnachtsmann, Tier, Deko) | `H.knete` aus runden Grundformen, oder ein fertiges Netz mit `netzDatei` | nur die Gesamtgröße |

Bausteine dafür:

| Baustein | Ergebnis |
|---|---|
| `H.ellipsoid(x, y, z)` | Ellipsoid mit drei Durchmessern, auf Z = 0 |
| `H.kapsel(a, b, d)` | Stab mit runden Enden von Punkt a nach Punkt b |
| `H.huelle(a, b, …)` | gewölbte Hülle um mehrere Körper |
| `H.schichten([{ z, flaeche }, …])` | Körper aus Querschnitten in verschiedenen Höhen (für nach außen gewölbte Querschnitte) |
| `H.knete(teile, { weich, fein })` | runde Grundformen, die weich ineinander übergehen |
| `H.standflaeche(k, tiefe)` | schneidet unten `tiefe` mm ab und stellt den Körper auf Z = 0 |
| `H.skaliereAuf(k, { z: m.A })` | gleichmäßig skalieren, bis das genannte Maß stimmt (`x`, `y` oder `z`) |
| `H.grenzen(k)` | `{ min, max, groesse }` eines Körpers |
| `H.merke("name", () => …)` | aufwendiges Zwischenergebnis nur einmal rechnen |
| `H.datei()` | fertiges Netz aus dem Projektordner (siehe unten) |

`H.knete` nimmt eine Liste aus `{ art: "kugel", m: [x, y, z], d }`, `{ art: "ellipsoid", m, g: [dx, dy, dz] }`, `{ art: "kapsel", a, b, d, dEnde }` und `{ art: "quader", m, g: [x, y, z], r }`. Mit `minus: true` wird eine Form weich abgezogen (Mulde, Augenhöhle). `weich` ist die Breite des Übergangs in mm, `fein` die Kantenlänge des Netzes (Vorgabe: etwa ein Achtzigstel der Größe; kleiner wird glatter und langsamer).

Freie Figur, nur die Gesamthöhe als Maß:

```js
export const masse = [{ id: "A", name: "Gesamthöhe", wert: 80, hinweis: "frei wählbar" }];
export function bauen(H, m) {
  // Einmal in Grundgröße formen (hier 100 mm hoch), danach nur noch skalieren: bleibt beim Tippen flüssig.
  const figur = H.merke("figur", () => H.standflaeche(H.knete([
    { art: "kugel", m: [0, 0, 22], d: 46 },                      // Bauch
    { art: "kugel", m: [0, 0, 54], d: 34 },                      // Brust
    { art: "kugel", m: [0, 0, 79], d: 24 },                      // Kopf
    { art: "kapsel", a: [14, 0, 58], b: [34, 0, 70], d: 6, dEnde: 4 },  // Arm
  ], { weich: 3 }), 2));
  return H.skaliereAuf(figur, { z: m.A });
}
// linien bekommt als zweite Angabe die Grenzen des gebauten Körpers: Linie über die größte Ausdehnung.
export function linien(m, g) {
  return [{ id: "A", von: [g.max[0], 0, 0], nach: [g.max[0], 0, m.A], versatz: [8, 0, 0] }];
}
```

Eine Figur aus `H.knete` trifft Haltung und Proportionen, aber keine feinen Einzelheiten wie Gesichter oder Falten. Sag Frank das, bevor er druckt, und zeig ihm die Vorschau.

Fertiges Netz (STL oder OBJ im Projektordner, etwa aus einem Programm, das aus Fotos ein 3D-Modell erzeugt):

```js
export const netzDatei = "figur.stl";
export const masse = [{ id: "A", name: "Gesamthöhe", wert: 120 }];
export function bauen(H, m) {
  // Solche Netze stehen oft mit Y nach oben: erst drehen, dann auf die Höhe bringen und aufs Bett stellen.
  return H.datei().drehe([90, 0, 0]).skaliereAuf({ z: m.A }).stelleAuf();
}
```

Ein Netz aus `H.datei()` lässt sich drehen, skalieren und aufstellen. Für Schnitte und Bohrungen wandelt `.alsKoerper(H)` es in einen Körper um; das geht nur, wenn das Netz geschlossen ist. Über 250 000 Dreiecke wird die Anzeige im Handy ausgedünnt, über eine Million nimmt Jarvis die Datei nicht an.

Bei freien Formen zählt das Bild: `vorschau.png` genau mit den Fotos vergleichen (Proportionen aus jeder der acht Ansichten) und nachbessern, bis es stimmt. Frank sieht das komplette Modell auf der Seite und im Handy, bevor er druckt.

## Für den Druck konstruieren

- **Wandstärke:** mindestens 1,2 mm, tragend 2 bis 3 mm. Bei 0,4er Düse sind Vielfache von 0,45 mm günstig.
- **Überhänge:** bis 45 Grad ohne Stützen konstruieren. `pruefen.mjs` meldet in der Zeile ÜBERHÄNGE erst, was wirklich durchhängt: Flächen flacher als etwa 30 Grad zum Bett und breiter als 3 mm. Lieber eine Schräge oder Fase als eine waagerechte Auskragung. Liegende Bohrungen ab 6 mm oben mit einer Spitze (Tropfenform) versehen.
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

- `linien(m, g)` bekommt als zweite Angabe die Grenzen des gebauten Körpers (`g.min`, `g.max`, `g.groesse`), praktisch bei runden und freien Formen.
- `von` und `nach` sind die zwei Punkte am Körper, zwischen denen Frank misst. Der Abstand muss dem Maß entsprechen; `pruefen.mjs` meldet jede Abweichung.
- `versatz` schiebt die Linie vom Körper weg (Hilfslinien entstehen von selbst). 6 bis 12 mm nach außen, bei kleinen Teilen weniger. Linien auf verschiedene Seiten und Abstände verteilen, damit sich die Buchstaben nicht überdecken.
- Durchmesser: Linie quer über den Kreis. Radius: vom Mittelpunkt zum Rand. Dicke: an einer Ecke senkrecht.
- Eine Linie je Buchstabe. Winkel und Stückzahlen haben keine Linie (`ohneLinie: true`).
- Stimmt die Länge absichtlich nicht mit dem Maß überein (selten), `frei: true` setzen.
