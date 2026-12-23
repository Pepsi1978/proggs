---
name: cad-skill
description: "CAD Skill für den 3D-Druck: macht aus Handyfotos und/oder einer Beschreibung ein maßgenaues, druckfertiges 3D-Modell für Franks Prusa CORE One+, oder nimmt eine heruntergeladene fertige Datei (STL, OBJ, 3MF, STEP, AMF, ZIP), und übergibt es samt Druckeinstellungen an PrusaSlicer. Nutze diesen Skill IMMER bei „CAD Skill“, „CAD-Skill“, „cad skill“, „3D-Druck“, „3D-Modell“, „druck mir“, „konstruiere“, „Teil nachbauen“, „Halter, Adapter oder Ersatzteil drucken“, „an PrusaSlicer senden“, wenn Frank Fotos eines Gegenstands schickt, den er drucken will, und wenn er eine heruntergeladene 3D-Datei (STL, OBJ, 3MF, STEP, AMF, ZIP) drucken will, auch wenn sie als Anhang aus dem Drucker-Skill von Jarvis kommt. Nicht für Kaufberatung zu Druckern."
---

# CAD Skill

Aus Fotos und Beschreibung entsteht in wenigen Schritten ein Modell, dessen Maße Frank auf einer Seite selbst einträgt. Ein Klick übergibt Modell und Druckeinstellungen an PrusaSlicer.

**Namen (Franks Sprachgebrauch):** „CAD Skill“ (gesprochen oft „Cut Skill“) ist dieser Skill im CLI samt seiner Maß-Seite; „Artefakt“ nennt er genau diese Maß-Seite. Nie eine vereinfachte Ansicht als Claude-Artefakt danebenlegen (Franks Entscheidung vom 23.12.2026). „Drucker-Skill“ (Drucker-Plugin) ist die Handy-Seite in der Jarvis-App. Nennt Frank einen der beiden, ist nur diese Seite gemeint.

Der Skill braucht Node ab Version 20 und PrusaSlicer 2.9.x auf demselben Rechner. Frank benutzt immer die neueste stabile Fassung, nie eine Beta: Schlag nie eine Alpha oder Beta vor und folge bei einem Versionshinweis genau dem Satz, den die Skripte ausgeben. Er läuft am Mac und an jedem Windows-Rechner, in jeder CLI (Claude Code, Codex, OpenCode, Antigravity, Kimi). Auf dem Hostinger-Server, in der Cloud und auf Rechnern ohne PrusaSlicer wird nicht gedruckt (Franks Entscheidung vom 18.12.2026): Melde das in einem Satz und schlag vor, den Auftrag am Mac oder Windows-Rechner zu starten.

Alle Skripte liegen im Ordner `scripts/` neben dieser Datei. Ruf sie mit vollem Pfad auf, zum Beispiel `node ~/.claude/skills/cad-skill/scripts/pruefen.mjs` (derselbe Ordner ist auch unter `~/.agents/skills/cad-skill` erreichbar). Unten steht kurz `scripts/…`.

| Skript | Zweck |
|---|---|
| `einrichten.mjs` | PrusaSlicer prüfen, Drucker einrichten, falls er fehlt |
| `profile.mjs` | Drucker, Düse, eingelegtes Filament und Materiallager aus Prusa Connect, dazu Druckprofile, Filamente, echte Werte |
| `neu.mjs "<Name>" [Fotos …]` | Projektordner unter `~/3D-Druck/` anlegen |
| `auslegung.mjs --werkstoff … --art …` | Wandstärke, drei Wandvarianten mit Empfehlung und Fülldichte aus Werkstoff, Funktion und Last berechnen |
| `einstellungen.mjs <Ordner>` | wirksame Druckeinstellungen lesen (und wer sie gesetzt hat), jede Einstellung der installierten PrusaSlicer-Fassung suchen und erklären, geprüft setzen |
| `pruefen.mjs <Ordner> [--slicen]` | Modell, Maße, Maßlinien, Symmetrie, Überhänge und Einstellungen prüfen, Vorschau aus acht Richtungen zeichnen, mit `--slicen` Druckzeit, Gramm und Kosten, Druckregel nachmessen, Schwachstellen suchen |
| `holen.mjs <DRUCKER-ID> --nur-holen` | Projekt eines Teils finden oder vom Server auf diesen Rechner holen (Zeile ORDNER); ohne `--nur-holen` öffnet es die Maß-Seite |
| `seite.mjs <Ordner>` | Maß-Seite starten und im Browser öffnen; gleicht bei Aufträgen aus Jarvis Modell und Maße mit dem Handy ab |

Was schnell und günstig macht: Die Seite ist fertig und für jedes Objekt gleich. Du schreibst je Objekt nur zwei kleine Dateien, `modell.mjs` und `auftrag.json`. Baue keine eigene Seite und kein eigenes 3D-Format.

## Ablauf

### 1. Vorbereiten (wenige Sekunden)

```
node scripts/einrichten.mjs
node scripts/profile.mjs
```

- Meldet `einrichten.mjs`, dass PrusaSlicer läuft und der Drucker fehlt: Frank bitten, PrusaSlicer zu beenden, dann erneut. Ein HINWEIS zur Nachfrage „Als Projekt öffnen?“ hält nicht auf: einfach weitermachen.
- `profile.mjs` liest bei jedem Aufruf selbst aus Prusa Connect (über die Anmeldung von PrusaSlicer, ohne Passwort; Mac: Schlüsselbund, Windows: Anmeldeinformationsverwaltung): welcher Drucker, welche Düse (High Flow, gehärtet), was geladen ist und welche Spulen mit wie viel Gramm im Materiallager liegen, jede gleich mit dem passenden Filamentprofil. **Frag Frank nie nach Drucker oder Düse.** Das steht in den Zeilen CONNECT, DRUCKER IN CONNECT und DÜSE. Das Filament fragst du als Auswahl im Rückfragen-Block (Schritt 3), vorbereitet aus den Zeilen EINGELEGT und LAGER.
- Ist Prusa Connect gerade nicht lesbar, nimmt das Skript den zuletzt gelesenen Stand (Zeile CONNECT nennt Datum und Grund). Erwähne das in der Abschlussmeldung in einem Satz und arbeite weiter.
- Einzige Ausnahme vom Fragen-Verbot für Drucker und Düse: Sagt die Ausgabe „DÜSE: unbekannt“ (Connect nicht lesbar und in PrusaSlicer mehrere Düsen eingerichtet), frag in einem ersten, kurzen Block nur die Düse, merk sie mit `--merke-duese` und ruf `profile.mjs` erneut auf; erst dann kommen EINGELEGT und LAGER. Sagt die Ausgabe „LAGER: unbekannt“, ist die Filament-Frage zugleich die Vorrat-Frage (Freitext), die Antwort mit `--merke-vorrat "…"` merken.
- Nennt CONNECT als Grund den Schlüsselbund: Beim allerersten Zugriff kann macOS fragen, ob `security` die Anmeldung von PrusaSlicer lesen darf. Frank klickt dort einmal „Immer erlauben“; bis dahin gilt der alte Stand.

### 2. Eingabe sichten

Sieh dir jedes Foto an (eigene Fotos des Objekts, Beispielfotos ähnlicher Objekte aus dem Internet, Skizzen) und lies die Beschreibung. Gibt es das Objekt noch nicht, reicht die Beschreibung. Beispielfotos zeigen nur die gewünschte Form, nie die Maße.

```
node scripts/neu.mjs "<kurzer Name>" <Foto1> <Foto2> …
```

Die Fotos liegen danach im Projekt unter `fotos/` und erscheinen auf der Seite neben dem Modell.

**Fertige Datei (heruntergeladen, etwa von Printables oder Thingiverse):** Gib sie `neu.mjs` statt der Fotos mit. Kommt sie als Anhang aus dem Drucker-Skill von Jarvis („Angehängt als fertige 3D-Datei“), nimm genau diesen Anhang. Kommt eine neue Datei als Ergänzung zu einem schon laufenden Teil, nie `neu.mjs` erneut: Datei ins bestehende Projekt legen (3MF, STEP, AMF über `--export-stl` umwandeln) und `netzDatei` in `modell.mjs` darauf umstellen, sonst sendeten zwei Helfer unter derselben DRUCKER-ID. Nennt Frank sonst keinen Pfad, such die neuesten `.stl`, `.obj`, `.3mf`, `.step`, `.amf` oder `.zip` in `~/Downloads` und `~/Prusa Drucke` und lass ihn im Rückfragen-Block wählen (Frage „Welche Datei?“ mit den bis zu drei neuesten als Antworten, die neueste zuerst). `~/Prusa Drucke` enthält auch eigene, gespeicherte Projekte: Nie ungefragt eine Datei nehmen.

```
node scripts/neu.mjs "Elefant Brillenhalter" "$HOME/Prusa Drucke/elefante_porta_oculos_v4.stl"
```

Das Skript übernimmt die Datei (3MF, STEP und AMF wandelt es über PrusaSlicer in STL, ein ZIP packt es aus und nimmt die erste 3D-Datei, 3MF vor STL; die übrigen nennt es in einer HINWEIS-Zeile), schreibt `modell.mjs` gleich fertig mit `netzDatei` und nur einem Maß, der Gesamthöhe (Startwert = Originalgröße), und meldet in der Zeile NETZ Größe, Dreiecke und ob das Netz geschlossen ist. Schritt 4 entfällt dann bis auf das Prüfen der Lage: Steht das Modell in `vorschau.png` falsch herum oder liegt es ungünstig, in `bauen` ein `.drehe([…])` einfügen und bei A `wert` und `hinweis` auf die Größe setzen, die danach nach oben zeigt (die NETZ-Zeile und der Kopf von `modell.mjs` nennen X, Y und Z), sonst skaliert der Skill die Figur auf die falsche Höhe. Nennt die Ausgabe mehrere Objekte, die jetzt ein Netz sind, und passen sie nicht zusammen, frag Frank, welches Teil er will. Die Rückfragen und die Auslegung aus Schritt 3 gelten für fertige Dateien genauso.

### 3. Rückfragen und Auslegung: vor der Seite, für jeden Eingabeweg

Gilt gleich für alle drei Eingabewege: nur Beschreibung, Fotos mit Beschreibung und fertige heruntergeladene Datei. **Die Seite (Schritt 7) und `modell.mjs` entstehen erst, wenn alle Fragen beantwortet sind, die für die Auslegung zählen.** So steht die Stabilität fest, bevor konstruiert wird (Anlass: Beim Elefanten war die Füllung zu schwach, eine Ebene und innenliegende Deckflächen wurden fehlerhaft).

Frank sagt bei jedem Auftrag, wozu er das Teil druckt und was es leisten soll. Daraus leitest du ab, was physikalisch gefordert ist: Art der Last (Zug über eine Schlaufe, Biegung an Haken oder Arm, Druck auf Füße, bei Deko Herunterfallen und Daumendruck), Größe der Last, Stöße, Wärme, Feuchte, Sonne. Fehlt etwas davon, frag es.

**Fragen:** bis zu zehn, so viele wie für die bestmögliche Auslegung nötig, nicht mehr. Jede als Auswahl mit zwei bis vier Antworten; das Frage-Werkzeug (in Claude Code `AskUserQuestion`) bietet immer zusätzlich eine eigene Antwort an. Das Werkzeug nimmt höchstens vier Fragen je Aufruf, deshalb in bis zu drei Blöcken nacheinander, jeder mit allem, was gerade offen ist:

1. **Block Funktion** (immer zuerst): Wozu dient das Teil? (nur fragen, wenn Frank es nicht schon gesagt hat) · Welche Last trägt es, wie und wie stark? (Antworten passend zum Teil, etwa „keine, nur Deko“, „leicht, unter 1 kg“, „30 bis 50 kg Zug über die Schlaufe“, „ruckartig“) · Wo wird es benutzt? (innen, draußen und Sonne, Wärme über 60 °C, feucht) · bei Bedarf Befestigung und Gegenstück, bei fertigen Dateien „Welche Datei?“.
2. **Block Druck:** Welcher Werkstoff? (Antworten nach references/druck.md „Auswahl für Frank“, mit Härte und Reißfestigkeit im Satz, etwa „PC Blend: sehr zäh, hält Zug quer zu den Schichten etwa 40 MPa“) · Wie fein soll die Außenschicht sein? (immer fragen, Reihenfolge und Empfehlung unten) · Worauf kommt es an? (Passgenauigkeit, Optik, Stabilität, Tempo; Mehrfachwahl).
3. **Auslegung rechnen** mit Franks Antworten (Werkstoff aus Block 2, bei einer Spanne der größte Wert):

   ```
   node scripts/auslegung.mjs --werkstoff <PLA|PETG|ASA|PC|PA|TPU> --art <deko|leicht|schlaufe|biegung|druck> [--last-kg 50] [--ruckartig] [--richtung xy|z] [--temperatur 60] …
   ```

   `--art schlaufe` mit `--strang-breite`/`--strang-hoehe`, `--art biegung` mit `--hebel`, `--breite`, `--hoehe`, `--art druck` mit `--flaeche`; Maße, die erst konstruiert werden, aus Fotos und Beschreibung schätzen. Die Ausgabe nennt Rechnung, die drei Wandvarianten mit Millimetern, die Empfehlung, die Fülldichte (15 bis 100 %), bei Bedarf einen besseren Werkstoff (WERKSTOFF-EMPFEHLUNG), bei Biegung die DURCHBIEGUNG am Ende und WARNUNG: Wird der Werkstoff am Einsatzort zu weich, einen der genannten geeigneten wählen (dicker hilft nicht); hält ein Querschnitt selbst massiv nicht oder biegt er sich sichtbar durch, das Modell dicker konstruieren. Danach erneut rechnen.
4. **Block Wand** (immer): „Wie dick soll die Außenwand werden?“ mit genau den drei Varianten aus der Zeile WAND, die empfohlene zuerst mit „(Empfohlen)“, etwa „dick (6,3 mm) (Empfohlen)“, „normal (3,2 mm)“, „sehr dünn (1,8 mm)“; in der Beschreibung der Antworten die Begründung aus EMPFEHLUNG und die Fülldichte. Schlägt WERKSTOFF-EMPFEHLUNG einen anderen Werkstoff vor als gewählt, frag im selben Block, ob er wechseln will (falls die Spule da ist, sonst Nachkauf nennen), und rechne nach der Antwort neu.

Die **Außenschicht** fragst du immer, als ausdrückliche Wahl zwischen Optik und Zeit. Standard ist die beste Optik: „Sehr fein (0,10 mm), beste Optik (Empfohlen)“, „Fein (0,15 mm)“, „Standard (0,20 mm), schneller“, „Grob (0,28 mm), am schnellsten“. Gröber nur, wenn Frank das wählt. Biete nur Schichthöhen an, für die DRUCKPROFILE in `profile.mjs` ein Profil nennt; fehlt eine (andere Düse), nimm die nächstliegende und schreib die echte Höhe in die Antwort. Die Wanddicke hängt nicht von der Schichthöhe ab.

Frag nichts, was Fotos oder Beschreibung schon beantworten, und frag keine Maße ab: Die trägt Frank auf der Seite ein. Nie fragen: Drucker oder Düse (Ausnahme in Schritt 1), Fülldichte (die rechnet `auslegung.mjs`). Gibt es nur eine sinnvolle Wahl, nicht fragen: nehmen und in der Abschlussmeldung nennen.

Ergebnis in `auftrag.json` (Schritt 5): `wand` und `einstellungen.fill_density`/`fill_pattern` aus der Zeile AUFTRAG, `wand.variante` nach Franks Antwort; die Rechnung kurz in `begruendung`.

Bei einem Auftrag aus Jarvis erscheinen dieselben Frageblöcke auf Franks Handy; die Fragen also genauso stellen.

**Fertige Datei (fremde Vorlage):** Nie ungeprüft übernehmen. Nach den Fragen und vor der Seite: `pruefen.mjs <Ordner> --slicen` laufen lassen und die Zeilen MODELL, ÜBERHÄNGE, SCHWACHSTELLEN (dünne Stellen, obere Flächen) und die HINWEISE lesen, `vorschau.png` ansehen. Dünne Stellen, die für den Zweck zu schwach sind (Beine, Rüssel, Stege, Ösen), im Modell verstärken: in `modell.mjs` mit `H.knete` oder Zylindern verdicken, die Figur größer skalieren oder günstiger aufs Bett legen; dann erneut prüfen. Was eine 3MF-Vorlage an eigenen Druckeinstellungen mitbringt, zählt nicht: Es gelten immer Auslegung und Druckregel dieses Skills. Nenn Frank in einem Satz, welche Schwächen die Vorlage hatte und was du geändert hast.

### 4. Modell schreiben

Schreib `modell.mjs` im Projektordner neu (die Vorlage zeigt das Format). Lies dafür `references/modell.md`: Format, Bausteine, runde Körper und freie Formen, Konstruktionsregeln für den Druck, Maßlinien.

Entscheide zuerst selbst den Weg und nenn ihn Frank in einem Satz:

- **Maßteil** (kantig oder rund, mit Maßen, die passen müssen): in CAD modellieren. Frank misst nur die wichtigen Maße; Rundungen, Wölbungen und alles nicht Messbare schätzt du aus den Fotos im Verhältnis zu seinen Maßen und trägst es als abgeleitetes Maß ein.
- **Freie Figur** (Weihnachtsmann, Tier, Deko ohne Passmaße): als Freiform aus runden Grundformen (`H.knete`) oder aus einem fertigen Netz (`netzDatei`). Frank gibt nur die Gesamtgröße an.

In beiden Fällen sieht Frank das komplette Modell (Seite und Handy), bevor etwas gedruckt wird. Für die sechs Ansichten bittet der Skill um möglichst gerade Fotos von vorn, hinten, beiden Seiten, oben und unten; fehlen welche, frag nur nach denen, die für die Form entscheidend sind.

Das Wichtigste:

- Drucklage: Z nach oben, Unterseite auf Z = 0, größte ebene Fläche aufs Bett.
- Jedes Maß hat einen Buchstaben, ein Feld und eine Maßlinie am Modell.
- **Frank misst nur, was nötig ist.** Erst den Maßplan aus allen Fotos und Ansichten machen (references/modell.md, „Nur die nötigen Maße messen lassen“): Passmaße und Grundmaße messen, Symmetrisches, Berechenbares und nicht Passkritisches mit `aus` und `grund` ableiten. Die Seite zeigt in der Eingabe nur die Messwerte, füllt alle anderen selbst aus und führt sie nach, sobald sich die Grundwerte ändern.
- Startwerte aus den Fotos schätzen, so gut es geht (Vergleichsgrößen im Bild nutzen). Sie sind als „geschätzt“ markiert, bis Frank sie eingibt.
- Ab etwa zwölf Maßen jedem Maß eine `gruppe` geben („Grundkörper“, „Bohrung 3“). Die Seite ordnet die Felder dann unter Überschriften, zeigt den Fortschritt und blendet am Modell nur das gewählte Maß ein. So bleiben auch 50 Maße übersichtlich.

### 5. Material und Einstellungen wählen

Lies `references/druck.md`. Das Material ist Franks Antwort auf „Welches Filament?“; das Filamentprofil steht hinter dem Pfeil in EINGELEGT bzw. LAGER (die Gramm prüfst du nach dem Probeschnitt in Schritt 6). Wäre ein Material, das nicht im LAGER liegt, deutlich besser, empfiehl es zum Nachkauf. Das Druckprofil wählst du nach Franks Antwort zur Außenhaut (Schichthöhe) und seinem Schwerpunkt, beides nur aus der Ausgabe von `profile.mjs`. Wand und Fülldichte kommen aus `auslegung.mjs` (Schritt 3). Immer gilt die feste Druckregel (references/druck.md): außen in der gewählten feinen Schichthöhe, innen die Füllung über mehrere Schichten kombiniert, so dick wie Düse und Drucker zulassen, 15 bis 100 % und ein stabiles Muster wie gyroid, nie lightning. Der Code setzt das bei jedem Druck selbst durch. Einzelne Werte setzt du mit `einstellungen.mjs <Ordner> --setze schluessel=wert` (prüft Schlüssel und Wert, bevor etwas gespeichert wird); wünscht Frank etwas, dessen Schlüssel du nicht sicher kennst, erst `--suche <englisches Wort>` oder `--erklaere <schluessel>`, nie raten. Beim Neuschreiben von `auftrag.json` `drucker_id` und `wand` immer übernehmen: `wand` enthält Franks Wahl und Millimeter von der Seite. Schreib `auftrag.json` mit Begründung in zwei bis vier Sätzen; eine Nachkauf-Empfehlung steht dort mit drin.

### 6. Prüfen

```
node scripts/pruefen.mjs <Ordner> --slicen
```

- Behebe jeden FEHLER und geh jedem HINWEIS nach. Der Hinweis auf gleiche Startwerte zeigt oft eine übersehene Symmetrie.
- Die Zeile SYMMETRIE sagt, ob das fertige Netz spiegelgleich ist. Ist es das und stehen trotzdem beide Seiten als zu messende Maße in der Liste, leite eine Seite ab.
- Sieh dir `vorschau.png` an (schräg, vorn, rechts, oben, schräg von unten, hinten, links, unten) und vergleiche jede Seite mit dem passenden Foto: Form, Proportionen, Lage der Maßlinien. Erst weiter, wenn es stimmt.
- ÜBERHÄNGE nennt Flächen, die ohne Stützen durchhängen (rot in der Vorschau und auf der Seite). Zuerst Drucklage oder Form ändern (Schräge statt Auskragung), erst dann Stützen einschalten.
- PROBESCHNITT nennt Druckzeit, Filamentmenge und Materialkosten für Franks Zusammenfassung. Gleich die Gramm mit der gewählten Spule ab (bei mehreren Spulen zählt die größte einzelne, nicht die Summe): Beim eingelegten Filament gilt dasselbe, wenn EINGELEGT die NFC-Spule mit Gramm nennt; ohne NFC-Zuordnung ist der Rest unbekannt: dann nur die nötigen Gramm nennen. Reicht die gewählte Lagerspule nicht mit etwa 10 % Reserve, in `auftrag.json` auf eine Lagerspule desselben Materials mit genug Rest umstellen (gleiches Profil) und Frank das nennen; gibt es keine, in `begruendung` vorn deutlich warnen („Spule reicht nicht: … g nötig, … g übrig“), damit es auf der Seite vor dem Senden steht.

### 7. Seite öffnen und übergeben

```
node scripts/seite.mjs <Ordner>
```

Das Skript startet einen kleinen Helfer im Hintergrund, öffnet die Seite im Browser und gibt ihre Adresse aus. **Jedes Projekt kommt auch in den Drucker-Skill von Jarvis**, auch wenn es am Rechner begonnen wurde (eigene Konstruktion oder fertige Datei): Fehlt `drucker_id` in `auftrag.json`, legt `seite.mjs` dort ein Teil an (Zeile `JARVIS: Teil … angelegt`), trägt die Kennung ein, und ab dann läuft der Abgleich wie unten bei Aufträgen aus Jarvis. So sieht Frank alle Drucke im Handy in 3D und kann sie von dort erneut drucken lassen. `drucker_id` in `auftrag.json` nie entfernen, auch nicht beim Neuschreiben der Datei. Nur wenn Frank es ausdrücklich nicht will: `--ohne-jarvis` (gilt dann dauerhaft für dieses Projekt). Meldet die Zeile „Teil nicht angelegt“, den Grund nennen; der nächste Start von `seite.mjs` versucht es erneut. Melde Frank dann kurz:

- die Adresse aus der Zeile ARTEFAKT (sie geht auf jedem Gerät auf; sie ist geheim, also nur Frank nennen und nie in Dateien oder Commits schreiben),
- welche Maße er messen soll (Buchstabe und Name) und welche sich von selbst ergeben,
- das gewählte Filament (eingelegt oder welche Lagerspule) und Druckprofil mit einem Satz Begründung, dazu Druckzeit und Filamentmenge,
- falls ein Material, das weder eingelegt noch im Lager ist, besser wäre: welches er nachkaufen sollte und warum,
- dass „An PrusaSlicer senden“ unten auf der Seite PrusaSlicer mit Modell und Einstellungen öffnet und er dort nur noch kontrolliert und auf „Jetzt slicen“ klickt.

Auf der Seite sieht Frank das schwenkbare Modell mit Buchstaben und Zahlen an den Maßlinien (orange geschätzt, grün eingetragen, blau berechnet), sieben Ansichten und einen Schnitt durchs Innere. Ein Klick auf Häkchen, Zeile, Feld oder Schild wählt ein Maß: Am Modell ist dann nur noch dieses zu sehen, mit Punkten an den Messstellen, frei dreh- und zoombar; „Heranholen“ zeigt es groß, „Alle Maße zeigen“ oder Esc hebt die Auswahl auf. Der Schalter oben rechts im Bild zeigt das Modell im Vollbild. Im Drucker-Skill auf dem Handy gilt dasselbe beim Antippen. „passt“ übernimmt eine Schätzung, Felder rechnen mit (80/2), Strg+Z nimmt zurück. Oberfläche (Schichthöhe), Stützen, Rand und Außenwand stellt er dort selbst um; Druckzeit, Gramm und Kosten rechnet die Seite nach jeder Änderung von selbst neu. Was er dort wählt, steht in `auftrag.json`: vor dem Ändern frisch lesen, nie überschreiben.

### 8. Nachbessern

- Will Frank etwas ändern, ändere `modell.mjs` oder `auftrag.json`. Die offene Seite lädt beides von selbst nach, Franks Eingaben bleiben erhalten.
- Vergib Buchstaben nie neu: Ein bestehendes Maß behält Buchstabe und Namen, ein neues Maß bekommt den nächsten freien Buchstaben. Franks Messwerte hängen an Buchstabe und Name; ändert sich der Name, gilt der Wert wieder als geschätzt.
- Druckeinstellungen mit `einstellungen.mjs` ändern, für ja/nein 1 und 0. G-Code, Skripte und Profilkennungen lassen sich dort nicht setzen.
- Seine Eingaben stehen in `werte.json` im Projektordner (`gemessen` = selbst eingetragen, `geloest` = abgeleitetes Maß, das er selbst misst). `pruefen.mjs` zeigt den aktuellen Stand aller Maße.
- Nach jeder Änderung an `modell.mjs` erneut `pruefen.mjs` ausführen.

## Abgleich mit dem Drucker-Skill in Jarvis (Handy)

Gilt für jedes Projekt mit `drucker_id`, also auch für am Rechner begonnene (siehe Schritt 7). Ältere Auftragstexte aus dem Handy verlangen noch, Modell und Maße selbst mit `drucker_modell_senden` und `drucker_masse_…` zu schicken: Das übernimmt immer der Helfer von `seite.mjs`.

Steht im Auftrag eine Zeile `DRUCKER-ID: <Kennung>`, kommt er aus dem Drucker-Skill der Jarvis-App. Frank arbeitet dann am Handy und sieht dein CLI nicht. Der Ablauf oben gilt unverändert, dazu:

1. **Auftrag lesen:** Ruf das Jarvis-Werkzeug `drucker_auftrag_lesen` mit der DRUCKER-ID auf (MCP-Server „jarvis“). Es liefert den Namen des Teils und alle Beschreibungen in Reihenfolge, auch spätere Ergänzungen. Die Fotos hängen am Auftrag.
2. **Bestehendes Projekt zuerst:** Ruf `node scripts/holen.mjs <Kennung> --nur-holen` auf. Nennt es einen ORDNER, arbeite dort weiter (kein `neu.mjs`), auch wenn das Teil auf einem anderen Rechner entstand; neue Fotos kommen in `fotos/`. Meldet es KEIN PROJEKT, geht es mit `neu.mjs` los, außer der Auftrag sagt, dass es schon ein Modell gibt: Dann liegt das Projekt nur auf einem anderen Rechner. Melde das Frank als Fehler (dort einmal den Drucker-Skill in Jarvis öffnen), nie neu anlegen, sonst ersetzt das neue Projekt später seine echte Form.
   Steht im Auftrag „NEU EINLESEN“, konstruierst du die Form aus allen Fotos und Angaben von Grund auf neu, ohne die alte `modell.mjs` als Vorlage, und schreibst sie in denselben Ordner: Die neue Form ersetzt die alte unter derselben Adresse.
   **Kennung eintragen:** Schreib `"drucker_id": "<Kennung>"` in `auftrag.json`, direkt nach `neu.mjs` und vor dem ersten `seite.mjs` (sonst legt `seite.mjs` ein zweites Teil an). 
3. **Seite starten:** beim ersten Mal `node scripts/seite.mjs <Ordner>` (öffnet die Seite am Rechner, damit Frank dort später nur noch auf „An PrusaSlicer senden“ klicken muss), bei jedem weiteren Aufruf mit `--kein-browser`. Die Zeile `JARVIS: …` in der Ausgabe sagt, ob Modell und Maße im Handy angekommen sind.

Ab dann läuft alles von selbst, ohne dass Frank oder du etwas anstößt:

- Der Helfer schickt die Druckdatei (dieselbe `.3mf`, die auch PrusaSlicer bekommt) und die Maße A, B, C … mit ihren Maßlinien an Jarvis. Frank sieht das Modell im Handy.
- Frank kann jedes Maß im Handy oder auf der Seite eintragen. Beide Ansichten zeigen denselben Stand; bei demselben Maß gilt der zuletzt eingetragene Wert.
- Nach jeder Eingabe rechnet der Helfer Modell und abgeleitete Maße neu und schickt beides wieder an Jarvis.
- Ein Klick auf „An PrusaSlicer senden“ gleicht vorher noch einmal ab: Was Frank eben im Handy getippt hat, ist im gedruckten Modell enthalten.
- Im Handy steht dazu die Karte „Druck“ (Filament, Schichthöhe, Wand, Stützen, Druckzeit, Gramm, Kosten) und der Knopf „In PrusaSlicer öffnen“: Der Helfer öffnet dann am Rechner die aktuelle Druckdatei. Gedruckt wird dadurch nichts.

- **Die Maß-Seite liegt auf Franks Server** (Container `cad-seiten`), je Teil unter einer festen, geheimen Adresse, dieselbe Seite wie am Rechner. Der Helfer schickt `modell.mjs`, `auftrag.json`, Netze und Fotos dorthin; Frank öffnet das Artefakt in Jarvis auf Handy, Tablet, Windows und macOS mit „Artefakt öffnen“, auch Tage später und bei ausgeschaltetem Rechner. Ändert ein Rechner die Form, ersetzt sie überall die alte; Druckeinstellungen und Form gleichen sich getrennt ab, Franks Druckwahl kostet also nie eine neue Form. Frühere Formen liegen unter `.frueher/<Zeitstempel>/`, auch die von vor dieser Sitzung. „An PrusaSlicer senden“ dort führt der Helfer auf dem Rechner aus.

Regeln dafür:

- Ruf `drucker_modell_senden`, `drucker_masse_lesen` und `drucker_masse_setzen` nie selbst auf. Das macht der Helfer; ein zweiter Absender bringt die Zeitstempel durcheinander.
- Nach jeder Änderung an `modell.mjs` oder `auftrag.json`: erst `pruefen.mjs`, dann `seite.mjs <Ordner> --kein-browser` erneut aufrufen. Das schickt den neuen Stand sofort.
- Trägt Frank im Handy einen Wert ein, mit dem sich das Modell nicht bauen lässt, steht der Grund im Hinweis zum Modell im Handy; das Bild zeigt dort weiter den letzten gültigen Stand.
- Meldet die Ausgabe `JARVIS: nicht abgeglichen …`, sag Frank den genannten Grund (Handy aus, kein Netz, Jarvis zu alt). Am Rechner funktioniert die Seite trotzdem; Werte aus dem Handy kommen nach, sobald Jarvis wieder antwortet.
- Sag Frank in der Abschlussmeldung, dass das Modell im Drucker-Skill von Jarvis liegt, welche Maße er dort messen und eintragen soll, und dass „In PrusaSlicer öffnen“ dort oder „An PrusaSlicer senden“ auf der Seite das Teil am Rechner in PrusaSlicer öffnet.
- Meldet ein Nachtrag nur geänderte Maße („Maße im Handy geändert“), genügt `seite.mjs <Ordner> --kein-browser`: Der Helfer holt die Werte selbst und rechnet neu.
- Der Helfer bleibt drei Tage nach der letzten Änderung wach und der Rechner muss an sein. Trägt Frank später etwas im Handy ein, bleibt es in Jarvis gespeichert und kommt beim nächsten Start von `seite.mjs` an.

## Gut zu wissen

- Geöffnet wird die Seite auf dem Server, ohne Verbindung dorthin die örtliche (`127.0.0.1`). PrusaSlicer, Druckzeit und Prüfung laufen immer auf dem Rechner. Wer `seite/`, `scripts/lib/` oder `server/` ändert, rollt den Server neu aus (Befehl in `Jarvis/README.md`, „Maß-Seiten des CAD Skills“). Der Helfer beendet sich nach sechs Stunden ohne Zugriff, bei Aufträgen aus Jarvis nach drei Tagen; `seite.mjs <Ordner>` startet ihn unter derselben Adresse wieder (eine offene Seite verbindet sich von selbst neu, nach einem Skill-Update ersetzt der Aufruf den alten Helfer), `--stopp` beendet ihn, `--kein-browser` öffnet kein Fenster.
- Die Übergabe schreibt `<name>.3mf` in den Projektordner und öffnet sie in PrusaSlicer als Projekt. `einrichten.mjs` stellt dafür die Nachfrage „Als Projekt öffnen?“ in PrusaSlicer ab. Erscheint sie doch (PrusaSlicer lief beim Einrichten): „Als Projekt öffnen“ wählen, später PrusaSlicer beenden und `einrichten.mjs` erneut ausführen.
- Hat das Projekt in PrusaSlicer ungespeicherte Änderungen, fragt PrusaSlicer vor dem Laden des neuen Modells nach dem Speichern.
- In PrusaSlicer stehen Drucker, Filament und Druckprofil auf den gewählten Profilen. Abweichende Einzelwerte zeigt PrusaSlicer als geändert an. Das ist gewollt.
- Meldet die Seite „Die Druckeinstellungen sind noch nicht gewählt“ oder einen Profilfehler, stimmt `auftrag.json` nicht: mit `pruefen.mjs` nachsehen.
- Nichts an Druckprofilen in PrusaSlicer selbst ändern oder speichern. Alle Einstellungen reisen in der Projektdatei mit.
