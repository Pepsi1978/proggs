// Rechenkern des Kochens: Wärme wandert Schicht für Schicht in das Gargut, die Oberfläche trocknet, bräunt und verbrennt. Dazu Pfanne, Topf, Spirituskocher.
// Reines C++ ohne Unreal. Prüfung: Werkzeug/feuer_pruefen.py. Quellen: Recherche/feuer-stand.md. Einheiten m, kg, s, Grad Celsius, W.
#pragma once

#include "Feuer/FeuerKern.h"

namespace KochKern
{
	enum ESorte : int { BarschGanz, BarschFilet, HechtFilet, HechtStueck, Bockwurst, Bratwurst, Bratkaese, SortenZahl };
	struct FSorte
	{
		const char* Name;
		double Dicke, Masse;           // üblich, m und kg
		double Leit, Waerme;           // W/mK, J/m3K
		double Form;                   // 1 = flache Scheibe, > 1 = rund (Wärme kommt auch von den Seiten)
		double Gar, Trocken;           // Kern in Grad: fertig; darüber wird es trocken
		double Braun;                  // Bräunungsgeschwindigkeit gegen magere Fische
	};
	extern const FSorte Sorten[SortenZahl];

	constexpr int Knoten = 11;
	/** Ein Stück auf Pfanne oder Stock. Seite 0 liegt anfangs unten */
	struct FGargut
	{
		int Sorte = BarschFilet, Unten = 0;
		double Dicke = .015, Masse = .12;
		double T[Knoten] = {};
		double Nass[2] = { 1, 1 };     // Wasser an der Oberfläche, 1 = roh
		double Braun[2] = { 0, 0 };    // 0 roh, 0,5 goldbraun, 1,2 dunkel, 2,5 verbrannt
		double Saft = 1;               // 1 saftig .. 0 trocken
		double KernMax = 0;
		double Zeit = 0;
		int Gewendet = 0;

		double Kern() const;
		double Aussen(int Seite) const { return Seite == 0 ? T[0] : T[Knoten - 1]; }
		/** 0..1: Anteil der Dicke, der gar ist */
		double Gar() const;
		bool Fertig() const { return KernMax >= Sorten[Sorte].Gar; }
		void Wende() { Unten = 1 - Unten; ++Gewendet; }
	};
	FGargut Roh(int Sorte, double Dicke, double Masse, double Anfang = 12);
	/** Wärmeübergang (W/m2K) und Gegentemperatur je Seite, dazu Strahlung in W/m2 */
	struct FSeite { double H = 10, T = 20, Strahlung = 0; };
	/** Gibt die aufgenommene Leistung in W zurück */
	double Gare(FGargut& G, double Dt, const FSeite& Unten, const FSeite& Oben);
	const char* Zustand(const FGargut& G);
	/** 0..1 für das Essen: gar, gebräunt, saftig */
	double Guete(const FGargut& G);

	struct FPfanne
	{
		double Temp = 15, Masse = .42, Waerme = 900, Radius = .105;      // Aluminium, 22 cm
		double Oel = 0;                // ml
		double Rauch = 0;              // 0..1: Öl über dem Rauchpunkt
		/** Heizt nach der Hitze am Ort. Entzug = Leistung, die das Gargut aufnimmt (W) */
		void Schritt(double Dt, const FeuerKern::FHitze& H, double Luft, double Entzug);
		FSeite Boden() const;
	};
	struct FTopf
	{
		double Temp = 15, Wasser = .5, Masse = .25;                      // Grad, kg, kg Aluminium
		bool bDeckel = true;
		double Kocht = 0;              // 0..1
		double Nudeln = 0;             // 0 = keine; sonst Garzeit in s bei kochendem Wasser
		void Schritt(double Dt, const FeuerKern::FHitze& H, double Luft, double ZusatzWatt = 0);
	};
	/** Trangia-artiger Spiritusbrenner im Windschutz: 100 ml brennen rund 25 Minuten */
	struct FKocher
	{
		double Spiritus = 0;           // ml
		bool bAn = false;
		double Leistung = 0;           // W, vom Brennstoff
		double ZumTopf = 0;            // W
		bool Zuende() { bAn = Spiritus > .5; return bAn; }
		void Schritt(double Dt, double WindAmBoden);
	};
	/** Hitze für ein Stück am Stock: beide Seiten bekommen Strahlung und heiße Luft */
	FSeite AmStock(const FeuerKern::FHitze& H, bool bZumFeuer);
}
