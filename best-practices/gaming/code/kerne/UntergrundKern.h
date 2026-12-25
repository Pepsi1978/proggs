// Was liegt an dieser Stelle auf dem Boden? Dieselbe Verteilung wie im Bodenmaterial (Werkzeug/bau/07_boden.py, Abschnitt VERT), ohne die Texturen selbst.
// Reines C++ ohne Unreal. Die Karten schreibt Werkzeug/untergrund_daten.py.
#pragma once

#include <cstdint>

namespace UntergrundKern
{
	enum EArt : int { Granit, Moos, Waldboden, Nadeln, Gras, Schotter, ArtZahl };

	struct FKarten
	{
		/** Welt 9182 x 13262 m, je Punkt ein Byte: Bits 0 bis 2 Nadelwald, 3 bis 5 Weg, 6 und 7 Wiese */
		const uint8_t* Welt = nullptr; int32_t WeltB = 0, WeltH = 0;
		/** Insel 100 x 100 m, je Punkt sechs Byte: Fels, Mooswiese, Seggen, Lager (zonen_insel.png), Nadeln, Waldboden (streu_insel.png) */
		const uint8_t* Insel = nullptr; int32_t InselN = 0;
		/** Umkreis 2600 x 2600 m, je Punkt zwei Byte: Nadeln, Waldboden (streu_nah.png) */
		const uint8_t* Nah = nullptr; int32_t NahN = 0;
	};
	/** Anteile der Schichten, Summe 1 */
	struct FAnteile { float W[ArtZahl] = {}; float Beste() const; int Art() const; };
	/** X, Y in cm, GrundZ = Höhe der unverschobenen Landschaft in cm, NZ = senkrechter Anteil ihrer Normale */
	FAnteile Bestimme(const FKarten& K, double X, double Y, float GrundZ, float NZ);
}
