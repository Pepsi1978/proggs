// Sonne, Mond, Helligkeit und Belichtung: C++-Fassung von Werkzeug/himmel.py (gleiche Formeln, gleiche Zahlen).
// Reines C++ ohne Unreal, damit es sich außerhalb des Editors prüfen lässt.
#pragma once

namespace HimmelKern
{
	struct FRichtung { double Hoehe = 0, Azimut = 0; };                                   // Grad, Azimut von Nord über Ost
	struct FMond { double Hoehe = 0, Azimut = 0, Anteil = 0; bool bZunehmend = false; };
	struct FVektor { double X = 0, Y = 0, Z = 0; };

	/** Alle Zeiten: Ortszeit als Tage seit 01.01.0001 00:00 Uhr (FDateTime::GetTicks() / 864e9) */
	bool Sommerzeit(double OrtszeitTage);
	double Julianisch(double OrtszeitTage);
	FRichtung Sonne(double OrtszeitTage);
	FMond Mond(double OrtszeitTage);
	/** Einheitsvektor vom Boden zum Gestirn (X Ost, Y Süd, Z oben) */
	FVektor Richtung(double HoeheGrad, double AzimutGrad);
	/** Drei Zeilen EX, EY, EZ für die Sternkuppel */
	void Sternachsen(double OrtszeitTage, FVektor Zeilen[3]);
	double LuxKlar(double SonnenhoeheGrad);
	double Lux(double OrtszeitTage, double LichtFaktor);
	/** EV100, wie Unreal ihn bei einer 18-%-Szene misst */
	double Ev100(double Lux);
	/** Belichtungsausgleich wie das Auge, 0 am Tag, negativ in der Dämmerung */
	double AugenKorrektur(double Ev, double Staerke = 1.0, double Unten = -2.2);
}
