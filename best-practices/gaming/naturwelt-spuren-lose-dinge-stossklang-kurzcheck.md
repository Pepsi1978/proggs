# Kurzcheck: Naturwelt: Fußspuren, aufhebbare Dinge, Stoßgeräusche (Stand 25.12.2026 17:52)
- **Fußspuren:** eigenes Höhenfeld um die Figur (1 cm je Punkt, umlaufende Adressierung), im Displacement des Bodens abgezogen. Verblassen rechnet das Material aus der Stempelzeit, die Stempelliste ist der Spielstand.
- **Spurtextur in 32-Bit-Gleitkomma** (`PF_A32B32G32R32F`): halbe Genauigkeit reicht für Zeitwerte nicht.
- **Displacement-Spielraum prüfen:** Außerhalb von Magnitude und Center schneidet `saturate` die Spur ab.
- **Normale mitrechnen:** Ohne Neigung aus den Nachbarwerten bleibt die Mulde im Licht flach.
- **Lose Dinge:** ruhend als Instanz mit stabiler Kennung (`AddInstanceById`), nur bei Berührung Physikkörper aus festem Vorrat, nach dem Einschlafen zurück.
- **Masse immer selbst setzen:** Unreal potenziert die Masse aus der Dichte mit 0,75; ein 60-kg-Stein wiegt dann 21,6 kg.
- **Rollen:** Chaos kennt keine Rollreibung. Winkeldämpfung bei Bodenkontakt hochsetzen, kantige Hüllen nehmen.
- **Stapel halten:** nach dem Zur-Ruhe-Kommen statisch machen; wirkt besser als jede Löser-Einstellung.
- **Tragen:** bis 10 kg ohne Tempoverlust, 40 bis 70 kg nur kurz anheben und absetzen.
- **Stoßklang:** Lautstärke `10·log10(m) + 26·log10(v)` dB, Tiefpass aus der Kontaktdauer nach Hertz, Tonhöhe umgekehrt zur Größe.
- **Eine Stofftafel für alles:** Dichte, Reibung, Rückprall, Klang, Spurtiefe und Staub je Untergrund an einer Stelle.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-waldboden-und-vegetation-schweden.md`, `naturwelt-klangsynthese.md`, `unreal-fahrzeug-rallye-und-staub.md`, `code/steinring_physik.py`.
Volltext: `naturwelt-spuren-lose-dinge-stossklang.md`
