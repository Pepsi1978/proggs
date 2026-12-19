---
name: cad-skill
description: "CAD Skill für den 3D-Druck: macht aus Handyfotos und/oder einer Beschreibung ein maßgenaues, druckfertiges 3D-Modell für Franks Prusa CORE One+, oder nimmt eine heruntergeladene fertige Datei (STL, OBJ, 3MF, STEP, AMF, ZIP), und übergibt es samt Druckeinstellungen an PrusaSlicer. Nutze diesen Skill IMMER bei „CAD Skill“, „CAD-Skill“, „cad skill“, „3D-Druck“, „3D-Modell“, „druck mir“, „konstruiere“, „Teil nachbauen“, „Halter, Adapter oder Ersatzteil drucken“, „an PrusaSlicer senden“, wenn Frank Fotos eines Gegenstands schickt, den er drucken will, und wenn er eine heruntergeladene 3D-Datei (STL, OBJ, 3MF, STEP, AMF, ZIP) drucken will, auch wenn sie als Anhang aus dem Drucker-Skill von Jarvis kommt. Nicht für Kaufberatung zu Druckern."
---

# CAD Skill

Aus Fotos und Beschreibung entsteht in wenigen Schritten ein Modell, dessen Maße Frank auf einer Seite selbst einträgt. Ein Klick übergibt Modell und Druckeinstellungen an PrusaSlicer.

Der Skill braucht Node ab Version 20 und PrusaSlicer auf demselben Rechner. Er läuft am Mac und an jedem Windows-Rechner, in jeder CLI (Claude Code, Codex, OpenCode, Antigravity, Kimi). Auf dem Hostinger-Server, in der Cloud und auf Rechnern ohne PrusaSlicer wird nicht gedruckt (Franks Entscheidung vom 18.12.2026): Melde das in einem Satz und schlag vor, den Auftrag am Mac oder Windows-Rechner zu starten.

Alle Skripte liegen im Ordner `scripts/` neben dieser Datei. Ruf sie mit vollem Pfad auf, zum Beispiel `node ~/.claude/skills/cad-skill/scripts/pruefen.mjs` (derselbe Ordner ist auch unter `~/.agents/skills/cad-skill` erreichbar). Unten steht kurz `scripts/…`.

| Skript | Zweck |
|---|---|
| `einrichten.mjs` | PrusaSlicer prüfen, Drucker einrichten, falls er fehlt |
| `profile.mjs` | Drucker, Düse, eingelegtes Filament und Materiallager aus Prusa Connect, dazu Druckprofile, Filamente, echte Werte |
| `neu.mjs "<Name>" [Fotos …]` | Projektordner unter `~/3D-Druck/` anlegen |
| `pruefen.mjs <Ordner> [--slicen]` | Modell, Maße, Maßlinien, Symmetrie und Einstellungen prüfen, Vorschau zeichnen |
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
- Einzige Ausnahme vom Fragen-Verbot für Drucker und Düse: Sagt die Ausgabe „DÜSE: unbekannt“ (Connect auf diesem Rechner noch nie gelesen, etwa weil PrusaSlicer dort nicht angemeldet ist), frag in einem ersten, kurzen Block nur die Düse, merk sie mit `--merke-duese` und ruf `profile.mjs` erneut auf; erst dann kommen EINGELEGT und LAGER. Sagt die Ausgabe „LAGER: unbekannt“, ist die Filament-Frage zugleich die Vorrat-Frage (Freitext), die Antwort mit `--merke-vorrat "…"` merken.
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

Das Skript übernimmt die Datei (3MF, STEP und AMF wandelt es über PrusaSlicer in STL, ein ZIP packt es aus und nimmt die erste 3D-Datei, 3MF vor STL; die übrigen nennt es in einer HINWEIS-Zeile), schreibt `modell.mjs` gleich fertig mit `netzDatei` und nur einem Maß, der Gesamthöhe (Startwert = Originalgröße), und meldet in der Zeile NETZ Größe, Dreiecke und ob das Netz geschlossen ist. Schritt 4 entfällt dann bis auf das Prüfen der Lage: Steht das Modell in `vorschau.png` falsch herum oder liegt es ungünstig, in `bauen` ein `.drehe([…])` einfügen und bei A `wert` und `hinweis` auf die Größe setzen, die danach nach oben zeigt (die NETZ-Zeile und der Kopf von `modell.mjs` nennen X, Y und Z), sonst skaliert der Skill die Figur auf die falsche Höhe. Nennt die Ausgabe mehrere Objekte, die jetzt ein Netz sind, und passen sie nicht zusammen, frag Frank, welches Teil er will. In den Rückfragen nur Schwerpunkt, Filament, Außenhaut, Außenwand und bei Bedarf Zweck stellen.

### 3. Rückfragen: ein Block, nur das Nötige

Stell alle Fragen auf einmal, mit dem Frage-Werkzeug deiner CLI (in Claude Code `AskUserQuestion`), sonst als kurze nummerierte Liste. Höchstens vier Fragen je Block. Hängt die Filament-Bewertung am Zweck oder Einsatzort und ist der unklar, oder passen nicht alle Fragen in einen Block: zuerst ein Block mit Datei-Wahl und Zweck, Einsatzort oder Belastung, danach ein zweiter mit Filament, Außenhaut, Außenwand und Schwerpunkt. Frag nichts, was Fotos oder Beschreibung schon beantworten, und frag keine Maße ab: Die trägt Frank auf der Seite ein.

Immer dabei:

- **Worauf kommt es an?** Passgenauigkeit, Optik und feine Oberfläche, Stabilität, Tempo (Mehrfachwahl, das Erstgenannte zählt am meisten).
- **Welches Filament?** Das eingelegte Filament (Zeile EINGELEGT) für den Zweck bewerten und in der Frage nennen, etwa „Eingelegt ist PETG: gut geeignet, weil … Welches Filament?“. Antworten nach references/druck.md („Auswahl für Frank“): das eingelegte zuerst mit „(Empfohlen)“, wenn es taugt, dazu nur gut geeignete Lagerspulen mit Material, Farbe und Gramm, zwei bis vier Antworten. Gibt es nur eine sinnvolle Wahl, nicht fragen: nehmen und in der Abschlussmeldung nennen.
- **Wie fein soll die Außenhaut werden?** Antworten in dieser Reihenfolge, „Standard“ immer als erste und mit „(Empfohlen)“, damit sie vorausgewählt ist (Franks Vorgabe, auch bei Schwerpunkt Optik): „Standard (0,20 mm)“, „Fein (0,15 mm)“, „Ganz fein (0,10 mm)“, „Grob und schnell (0,28 mm)“. Biete nur Schichthöhen an, für die DRUCKPROFILE in `profile.mjs` ein Profil nennt; fehlt eine (andere Düse), nimm die nächstliegende vorhandene und schreib die echte Höhe in die Antwort. Die Antwort legt die Schichthöhe fest (references/druck.md). Innen druckt der Skill immer so dick wie möglich, das wird nicht gefragt.
- **Wie dick soll die Außenwand werden?** Genau drei Antworten mit den Millimetern aus der Zeile WANDDICKE von `profile.mjs` (Franks aktuelle Werte, nie aus dem Gedächtnis): „sehr dünn (0,8 mm)“, „normal (1,6 mm) (Empfohlen)“, „dick (5 mm), für Teile, die stabiler sein müssen“. Bei Schwerpunkt Stabilität „dick“ empfehlen, sonst „normal“. Die Antwort kommt als `"wand": { "variante": "sehr_duenn" | "normal" | "dick" }` in `auftrag.json` (ohne `mm`, die kommen aus Franks Werten). Frank kann Variante und Millimeter später auf der Seite ändern; der Code setzt daraus Wände und Ober-/Unterseite selbst (references/druck.md).

Nur wenn ungeklärt und für Form, Material oder Einstellungen entscheidend:

- Zweck und Einsatzort (innen, draußen, Wärme, Feuchtigkeit)
- Befestigung (Schrauben und welche, Kleben, Klemmen, Stecken) und das Gegenstück
- Belastung (wie viel Gewicht oder Kraft, aus welcher Richtung)
- Symmetrie, falls auf den Fotos nicht sicher erkennbar

Nie fragen: Drucker oder Düse (Ausnahme oben). Das liefert `profile.mjs` aus Prusa Connect. Auch nie nach Infill fragen: Den wählt der Skill nach Zweck selbst (references/druck.md).

Bei einem Auftrag aus Jarvis erscheint derselbe Frageblock auf Franks Handy; die Fragen also genauso stellen.

### 4. Modell schreiben

Schreib `modell.mjs` im Projektordner neu (die Vorlage zeigt das Format). Lies dafür `references/modell.md`: Format, Bausteine, runde Körper und freie Formen, Konstruktionsregeln für den Druck, Maßlinien.

Entscheide zuerst selbst den Weg und nenn ihn Frank in einem Satz:

- **Maßteil** (kantig oder rund, mit Maßen, die passen müssen): in CAD modellieren. Frank misst nur die wichtigen Maße; Rundungen, Wölbungen und alles nicht Messbare schätzt du aus den Fotos im Verhältnis zu seinen Maßen und trägst es als abgeleitetes Maß ein.
- **Freie Figur** (Weihnachtsmann, Tier, Deko ohne Passmaße): als Freiform aus runden Grundformen (`H.knete`) oder aus einem fertigen Netz (`netzDatei`). Frank gibt nur die Gesamtgröße an.

In beiden Fällen sieht Frank das komplette Modell (Seite und Handy), bevor etwas gedruckt wird. Für die sechs Ansichten bittet der Skill um möglichst gerade Fotos von vorn, hinten, beiden Seiten, oben und unten; fehlen welche, frag nur nach denen, die für die Form entscheidend sind.

Das Wichtigste:

- Drucklage: Z nach oben, Unterseite auf Z = 0, größte ebene Fläche aufs Bett.
- Jedes Maß hat einen Buchstaben, ein Feld und eine Maßlinie am Modell.
- **Frank misst nur, was nötig ist.** Symmetrische Gegenstücke und alles, was sich ausrechnen lässt, bekommen `aus` und `grund` statt `wert`. Die Seite füllt diese Felder selbst aus und führt sie nach, sobald sich die Grundwerte ändern.
- Startwerte aus den Fotos schätzen, so gut es geht (Vergleichsgrößen im Bild nutzen). Sie sind als „geschätzt“ markiert, bis Frank sie eingibt.
- Ab etwa zwölf Maßen jedem Maß eine `gruppe` geben („Grundkörper“, „Bohrung 3“). Die Seite ordnet die Felder dann unter Überschriften, zeigt den Fortschritt und blendet am Modell nur die Linien der gewählten Gruppe ein. So bleiben auch 50 Maße übersichtlich.

### 5. Material und Einstellungen wählen

Lies `references/druck.md`. Das Material ist Franks Antwort auf „Welches Filament?“; das Filamentprofil steht hinter dem Pfeil in EINGELEGT bzw. LAGER (die Gramm prüfst du nach dem Probeschnitt in Schritt 6). Wäre ein Material, das nicht im LAGER liegt, deutlich besser, empfiehl es zum Nachkauf. Das Druckprofil wählst du nach Franks Antwort zur Außenhaut (Schichthöhe) und seinem Schwerpunkt, beides nur aus der Ausgabe von `profile.mjs`. Immer gilt die feste Druckregel (references/druck.md): außen fein in der gewählten Schichthöhe, innen die Füllung über mehrere Schichten kombiniert, so dick wie die Düse erlaubt, mindestens 15 % und ein stabiles Muster wie gyroid, nie lightning. Der Code setzt das bei jedem Druck selbst durch. Schreib `auftrag.json` mit Begründung in zwei bis vier Sätzen; eine Nachkauf-Empfehlung steht dort mit drin.

### 6. Prüfen

```
node scripts/pruefen.mjs <Ordner> --slicen
```

- Behebe jeden FEHLER und geh jedem HINWEIS nach. Der Hinweis auf gleiche Startwerte zeigt oft eine übersehene Symmetrie.
- Die Zeile SYMMETRIE sagt, ob das fertige Netz spiegelgleich ist. Ist es das und stehen trotzdem beide Seiten als zu messende Maße in der Liste, leite eine Seite ab.
- Sieh dir `vorschau.png` an und vergleiche sie mit den Fotos: Form, Proportionen, Lage der Maßlinien, lesbare Buchstaben. Erst weiter, wenn es stimmt.
- PROBESCHNITT nennt Druckzeit und Filamentmenge für Franks Zusammenfassung. Gleich die Gramm mit der gewählten Spule ab (bei mehreren Spulen zählt die größte einzelne, nicht die Summe): Beim eingelegten Filament gilt dasselbe, wenn EINGELEGT die NFC-Spule mit Gramm nennt; ohne NFC-Zuordnung ist der Rest unbekannt: dann nur die nötigen Gramm nennen. Reicht die gewählte Lagerspule nicht mit etwa 10 % Reserve, in `auftrag.json` auf eine Lagerspule desselben Materials mit genug Rest umstellen (gleiches Profil) und Frank das nennen; gibt es keine, in `begruendung` vorn deutlich warnen („Spule reicht nicht: … g nötig, … g übrig“), damit es auf der Seite vor dem Senden steht.

### 7. Seite öffnen und übergeben

```
node scripts/seite.mjs <Ordner>
```

Das Skript startet einen kleinen Helfer im Hintergrund, öffnet die Seite im Browser und gibt ihre Adresse aus. **Jedes Projekt kommt auch in den Drucker-Skill von Jarvis**, auch wenn es am Rechner begonnen wurde (eigene Konstruktion oder fertige Datei): Fehlt `drucker_id` in `auftrag.json`, legt `seite.mjs` dort ein Teil an (Zeile `JARVIS: Teil … angelegt`), trägt die Kennung ein, und ab dann läuft der Abgleich wie unten bei Aufträgen aus Jarvis. So sieht Frank alle Drucke im Handy in 3D und kann sie von dort erneut drucken lassen. `drucker_id` in `auftrag.json` nie entfernen, auch nicht beim Neuschreiben der Datei. Nur wenn Frank es ausdrücklich nicht will: `--ohne-jarvis` (gilt dann dauerhaft für dieses Projekt). Meldet die Zeile „Teil nicht angelegt“, den Grund nennen; der nächste Start von `seite.mjs` versucht es erneut. Melde Frank dann kurz:

- die Adresse der Seite,
- welche Maße er messen soll (Buchstabe und Name) und welche sich von selbst ergeben,
- das gewählte Filament (eingelegt oder welche Lagerspule) und Druckprofil mit einem Satz Begründung, dazu Druckzeit und Filamentmenge,
- falls ein Material, das weder eingelegt noch im Lager ist, besser wäre: welches er nachkaufen sollte und warum,
- dass „An PrusaSlicer senden“ unten auf der Seite PrusaSlicer mit Modell und Einstellungen öffnet und er dort nur noch kontrolliert und auf „Jetzt slicen“ klickt.

Auf der Seite sieht Frank das schwenkbare Modell mit den Buchstaben an den Maßlinien. Ein Klick auf einen Buchstaben springt ins zugehörige Feld, ein Feld hebt seine Linie hervor.

### 8. Nachbessern

- Will Frank etwas ändern, ändere `modell.mjs` oder `auftrag.json`. Die offene Seite lädt beides von selbst nach, Franks Eingaben bleiben erhalten.
- Vergib Buchstaben nie neu: Ein bestehendes Maß behält Buchstabe und Namen, ein neues Maß bekommt den nächsten freien Buchstaben. Franks Messwerte hängen an Buchstabe und Name; ändert sich der Name, gilt der Wert wieder als geschätzt.
- In `einstellungen` für ja/nein die Zahlen 1 und 0 schreiben. G-Code, Skripte und Profilkennungen lassen sich dort nicht setzen.
- Seine Eingaben stehen in `werte.json` im Projektordner (`gemessen` = selbst eingetragen, `geloest` = abgeleitetes Maß, das er selbst misst). `pruefen.mjs` zeigt den aktuellen Stand aller Maße.
- Nach jeder Änderung an `modell.mjs` erneut `pruefen.mjs` ausführen.

## Abgleich mit dem Drucker-Skill in Jarvis (Handy)

Gilt für jedes Projekt mit `drucker_id`, also auch für am Rechner begonnene (siehe Schritt 7).

Steht im Auftrag eine Zeile `DRUCKER-ID: <Kennung>`, kommt er aus dem Drucker-Skill der Jarvis-App. Frank arbeitet dann am Handy und sieht dein CLI nicht. Der Ablauf oben gilt unverändert, dazu:

1. **Auftrag lesen:** Ruf das Jarvis-Werkzeug `drucker_auftrag_lesen` mit der DRUCKER-ID auf (MCP-Server „jarvis“). Es liefert den Namen des Teils und alle Beschreibungen in Reihenfolge, auch spätere Ergänzungen. Die Fotos hängen am Auftrag.
2. **Kennung eintragen:** Schreib `"drucker_id": "<Kennung>"` in `auftrag.json`, direkt nach `neu.mjs` und vor dem ersten `seite.mjs` (sonst legt `seite.mjs` ein zweites Teil an). Nennt der Auftrag ein BESTEHENDES PROJEKT, dort weiterarbeiten statt `neu.mjs`.
3. **Seite starten:** beim ersten Mal `node scripts/seite.mjs <Ordner>` (öffnet die Seite am Rechner, damit Frank dort später nur noch auf „An PrusaSlicer senden“ klicken muss), bei jedem weiteren Aufruf mit `--kein-browser`. Die Zeile `JARVIS: …` in der Ausgabe sagt, ob Modell und Maße im Handy angekommen sind.

Ab dann läuft alles von selbst, ohne dass Frank oder du etwas anstößt:

- Der Helfer schickt die Druckdatei (dieselbe `.3mf`, die auch PrusaSlicer bekommt) und die Maße A, B, C … mit ihren Maßlinien an Jarvis. Frank sieht das Modell im Handy.
- Frank kann jedes Maß im Handy oder auf der Seite eintragen. Beide Ansichten zeigen denselben Stand; bei demselben Maß gilt der zuletzt eingetragene Wert.
- Nach jeder Eingabe rechnet der Helfer Modell und abgeleitete Maße neu und schickt beides wieder an Jarvis.
- Ein Klick auf „An PrusaSlicer senden“ gleicht vorher noch einmal ab: Was Frank eben im Handy getippt hat, ist im gedruckten Modell enthalten.

Regeln dafür:

- Ruf `drucker_modell_senden`, `drucker_masse_lesen` und `drucker_masse_setzen` nie selbst auf. Das macht der Helfer; ein zweiter Absender bringt die Zeitstempel durcheinander.
- Nach jeder Änderung an `modell.mjs` oder `auftrag.json`: erst `pruefen.mjs`, dann `seite.mjs <Ordner> --kein-browser` erneut aufrufen. Das schickt den neuen Stand sofort.
- Trägt Frank im Handy einen Wert ein, mit dem sich das Modell nicht bauen lässt, steht der Grund im Hinweis zum Modell im Handy; das Bild zeigt dort weiter den letzten gültigen Stand.
- Meldet die Ausgabe `JARVIS: nicht abgeglichen …`, sag Frank den genannten Grund (Handy aus, kein Netz, Jarvis zu alt). Am Rechner funktioniert die Seite trotzdem; Werte aus dem Handy kommen nach, sobald Jarvis wieder antwortet.
- Sag Frank in der Abschlussmeldung, dass das Modell im Drucker-Skill von Jarvis liegt, welche Maße er dort messen und eintragen soll, und dass der Knopf „An PrusaSlicer senden“ nur auf der Seite am Rechner ist.
- Der Helfer bleibt drei Tage nach der letzten Änderung wach und der Rechner muss an sein. Trägt Frank später etwas im Handy ein, bleibt es in Jarvis gespeichert und kommt beim nächsten Start von `seite.mjs` an.

## Gut zu wissen

- Die Seite läuft nur auf dem Rechner mit PrusaSlicer (`127.0.0.1`), nicht auf dem Handy. Im Handy sieht Frank Modell und Maße im Drucker-Skill von Jarvis (siehe oben). Der Helfer beendet sich nach sechs Stunden ohne Zugriff, bei Aufträgen aus Jarvis nach drei Tagen; `seite.mjs <Ordner>` startet ihn wieder, `--stopp` beendet ihn, `--kein-browser` öffnet kein Fenster.
- Die Übergabe schreibt `<name>.3mf` in den Projektordner und öffnet sie in PrusaSlicer als Projekt. `einrichten.mjs` stellt dafür die Nachfrage „Als Projekt öffnen?“ in PrusaSlicer ab. Erscheint sie doch (PrusaSlicer lief beim Einrichten): „Als Projekt öffnen“ wählen, später PrusaSlicer beenden und `einrichten.mjs` erneut ausführen.
- Hat das Projekt in PrusaSlicer ungespeicherte Änderungen, fragt PrusaSlicer vor dem Laden des neuen Modells nach dem Speichern.
- In PrusaSlicer stehen Drucker, Filament und Druckprofil auf den gewählten Profilen. Abweichende Einzelwerte zeigt PrusaSlicer als geändert an. Das ist gewollt.
- Meldet die Seite „Die Druckeinstellungen sind noch nicht gewählt“ oder einen Profilfehler, stimmt `auftrag.json` nicht: mit `pruefen.mjs` nachsehen.
- Nichts an Druckprofilen in PrusaSlicer selbst ändern oder speichern. Alle Einstellungen reisen in der Projektdatei mit.
