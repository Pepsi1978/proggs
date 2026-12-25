// Form und Helligkeitsverlauf eines Blitzes. Reines C++ ohne Unreal, damit es sich außerhalb des Editors prüfen lässt.
// Vorbild für die Form: Zufallskanal mit Mittelpunktversatz (im Mittel 1,6-mal so lang wie die Luftlinie; gesetzt nach Augenmaß, nicht gemessen), Äste schräg abwärts. Nur der Hauptkanal erreicht den Boden.
#pragma once

#include <cmath>
#include <cstdint>
#include <utility>
#include <vector>

namespace BlitzKern
{
	/** Ein gerades Stück, Meter. Ursprung: Fußpunkt (Erdblitz) bzw. Mitte unter dem Kanal (Wolkenblitz), Z nach oben */
	struct FStueck
	{
		double A[3] = {}, B[3] = {};
		int Rang = 0;                                        // 0 Hauptkanal, 1 Ast, 2 Zweig
		int Ast = 0;                                         // laufende Nummer des Asts, 0 = Hauptkanal
		double Dicke = 1;                                    // Anteil der Hauptdicke
		double Laenge() const { return std::sqrt((B[0] - A[0]) * (B[0] - A[0]) + (B[1] - A[1]) * (B[1] - A[1]) + (B[2] - A[2]) * (B[2] - A[2])); }
	};
	struct FKanal { std::vector<FStueck> Stuecke; };

	/** Hoehe = Wolkenuntergrenze über dem Fußpunkt in m */
	FKanal Kanal(uint64_t Saat, double Hoehe, bool bWolke);
	/** Größte Helligkeit 0..1 im Zeitraum [Von, Bis] nach Beginn; Stoesse = (Sekunde, Stärke) */
	double Leuchten(const std::vector<std::pair<double, double>>& Stoesse, double Von, double Bis, bool bWolke);
}
