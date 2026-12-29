# Kurzcheck: Spieloberfläche in Unreal 5.9 (Stand 25.12.2026 20:40)

- Reines C++-Projekt ohne Designer: Slate nehmen, nicht CommonUI/MVVM (brauchen Editor-Assets; Beta sind nur MVVM und das 5.9-Teilfeature „Common UI and Input Routing“, nicht CommonUI insgesamt; berichtigt 29.12.2026, Quelltext 5.9.0: CommonUI.uplugin:15, ModelViewViewModel.uplugin:13).
- `AddViewportWidgetContent` skaliert mit der DPI-Kurve, `AHUD`-Canvas nicht: Spielbild als Slate-Widget bauen, nicht mit `DrawText`.
- Slate-Schriftgröße sind Punkte (px = Größe × 4/3); kleinste Größe 15 (18 px Körper, Xbox-Richtlinie).
- Kontrast 4,5:1 (große Schrift 3:1) gegen den HELLSTEN Welthintergrund rechnen; Text auf dunkler Tafel mit mindestens 78 %, farbige Schrift 86 % Deckung.
- Farben aus sRGB-Hex (`FLinearColor::FromSRGBColor`), nie als gefühlte lineare Zahlen.
- Jeder Knopf braucht einen sichtbaren Fokuszustand, nicht nur „Maus darüber“. Beim Öffnen Fokus auf den ersten Knopf.
- Regler schreiben in ein gespeichertes Einstellungsobjekt und werden beim Start angewendet; `FindConsoleVariable` kann still null liefern.
- Bedienung der Dinge: erst Punkt am Ding, dann Taste plus Wort; eine Haupttaste tut das Naheliegende; Halten nur für folgenreiche Dinge; Auswahlrad 3 bis 8 Felder.
- Pause: `SetGamePaused`, Eingabemodus „nur Oberfläche“, Mauszeiger an; beim Schließen Fokus zurück an das Spielfenster.
- Reisen mit Abblenden (0,5 s dunkel, 1,2 s auf).
Volltext: `unreal-spieloberflaeche.md`
