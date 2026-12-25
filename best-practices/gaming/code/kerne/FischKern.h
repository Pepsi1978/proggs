// Rechenkern der Fische: Arten eines südschwedischen Braunwassersees, Standorte, Schwärme, Beißlaune, Interesse am Köder. Reines C++ ohne Unreal
// (Prüfung: Werkzeug/boot_angeln_pruefen.py). Quellen und Herleitungen: Recherche/boot-angeln-stand.md. Einheiten m, kg, s, °C.
#pragma once

#include "SeeRechnen.h"

#include <functional>
#include <vector>

namespace FischKern
{
	using namespace SeeRechnen;

	enum EArt : int { Hecht, Barsch, Rotauge, KleineMaraene, GrosseMaraene, Forelle, Aal, Schleie, Brachse, ArtZahl };

	struct FArt
	{
		const char* Name;                                         // UTF-8
		double A, B;                                              // Gewicht in g = A · L^B, L in cm (FishBase, Bayes-Schätzung)
		double Median, Streuung, Kleinst, Groesst;                // Längen in cm, logarithmisch normalverteilt
		double JeHa;                                              // Fische je Hektar am besten Standort (Bestand); 0 = im See nicht nachgewiesen
		int SchwarmVon, SchwarmBis;
		double TiefeTag, TiefeNacht, TiefeStreu;                  // bevorzugte Tiefe des Fischs unter der Oberfläche
		double Kreuz;                                             // übliche Schwimmgeschwindigkeit, m/s
		double Schub, Maul; bool bSpringt, bZaehne;               // Drill
		double Lust;                                              // Grundbereitschaft, einen Spinner zu nehmen (0..1)
		double KoederMin, KoederMax;                              // passende Köderlänge im Verhältnis zur Fischlänge
	};
	extern const FArt Arten[ArtZahl];

	/** Gewicht in kg aus der Länge in cm */
	double Gewicht(int Art, double LaengeCm);
	/** Zufällige Länge in cm nach der Verteilung der Art */
	double ZufallsLaenge(int Art, FZufall& Z);

	// ----- Wetter, Zeit, Wasser -----------------------------------------------------------------------------------------
	struct FLage
	{
		double TagImJahr = 175, Stunde = 13.5;
		double Sonne = 45;                                        // Höhe in Grad
		double Wind = 3;                                          // Grundwind m/s
		double Wolken = .3;                                       // 0..1
		double RegenMmH = 0;
		double Mond = .5;                                         // beleuchteter Anteil 0..1
		double Sichttiefe = 2.6;                                  // m (gemessen 2,2 bis 3,3 m im August)
		double Spielfaktor = 1.0;                                 // >1: mehr Bisse als in Wirklichkeit
	};
	/** Wassertemperatur nach Jahrestag und Tiefe, geschichtet mit Sprungschicht bei 7,5 m */
	double WasserTemperatur(double TagImJahr, double Tiefe);
	/** 0..1: Dämmerung (Sonne knapp über und unter dem Horizont) und Nacht */
	double Daemmerung(double Sonne); double Nacht(double Sonne);

	struct FFaktor { const char* Name; double Wert; const char* Grund; };
	struct FLaune { double Gesamt = 1; FFaktor Teil[8]; int Teile = 0; };
	/** Beißlaune als Produkt offen ausgewiesener Faktoren. 1 = Junitag, 18 °C, 3 m/s Wind. Druck = Angelstunden der letzten zwei Tage an dieser Stelle. */
	FLaune Beisslaune(int Art, const FLage& L, double Druck);

	// ----- Standort -----------------------------------------------------------------------------------------------------
	struct FOrt { double Tiefe = 0, Ufer = 100, Gefaelle = .2; };   // Wassertiefe, Abstand vom Ufer (höchstens 100), Neigung des Grunds
	const char* Uferart(const FOrt& O);
	/** 0..1,5: wie gut der Standort der Art gefällt */
	double Eignung(int Art, const FOrt& O, const FLage& L);

	struct FUmfeld
	{
		std::function<bool(double, double, double&)> Wasser;      // Wasserhöhe
		std::function<double(double, double)> Boden;              // Grundhöhe (grob genügt)
		std::function<double(double, double)> Ufer;               // Abstand vom Ufer in m
		std::function<double(double, double)> Stelle;             // Faktor aus bekannten Angelstellen, sonst 1
	};

	// ----- Die Fische rund um den Spieler ---------------------------------------------------------------------------------
	enum class EZustand : uint8_t { Zieht, Steht, Flieht, Folgt, Weg };
	struct FFisch
	{
		int Art = 0, Schwarm = -1; double Laenge = .2, Masse = .1;  // m, kg
		FV3 Ort, Tempo, Heimat; double Tiefe = 1;
		EZustand Zustand = EZustand::Zieht; double Zeit = 0, Ruhe = 0, Phase = 0, Kurs = 0; int64_t Zelle = 0;
		double Schlag() const { return (Tempo.Laenge() / Laenge + 1.0) / .75; }      // Schwanzschläge je Sekunde (Bainbridge: U/L = 0,75·f - 1)
	};
	struct FSchwarm { int Art = 0; FV3 Ort, Heimat, Ziel; double Zeit = 0, Umkreis = 25, Aufregung = 0; int64_t Zelle = 0; int Zahl = 0; };
	struct FReiz { bool bDa = false; FV3 Ort, Tempo; double Laenge = .03; int Farbe = 0; bool bDreht = false, bLoeffel = false, bStahl = true; };
	struct FStoerung { bool bDa = false; FV3 Ort; double Weite = 0; };
	struct FMeldung { bool bBiss = false; int Fisch = -1; bool bNachlaeufer = false; int Art = -1; };

	class FBestand
	{
	public:
		std::vector<FFisch> Fische; std::vector<FSchwarm> Schwaerme;
		uint64_t Saat = 20250624; double Umkreis = 55;
		int Hoechstens = 320;
		int Verfolger = 0, Abdreher = 0;                          // Zähler für Prüfung und Konsole

		/** Mitte = Spieler oder Köder; Dt in s */
		FMeldung Schritt(double Dt, const FV3& Mitte, const FLage& L, const FUmfeld& U, const FReiz& R, const FStoerung& S);
		/** Der gebissene Fisch hängt am Haken: aus dem Schwarm nehmen */
		FFisch Nimm(int Nr);
		/** Wieder freilassen oder nach Verlust: flieht und beißt eine Weile nicht */
		void Zurueck(FFisch F, const FV3& Ort);
		void Leere() { Fische.clear(); Schwaerme.clear(); Zellen.clear(); }
		/** Angelstunden der letzten zwei Tage in diesem 60-m-Feld */
		double Druck(double X, double Y) const;
		void Verblasse(double Spielstunden);                      // Angeldruck klingt in zwei Tagen ab
		FOrt Standort(const FUmfeld& U, double X, double Y) const;
		FZufall Zufall{ 99 };

	private:
		void Besetze(const FV3& Mitte, const FLage& L, const FUmfeld& U);
		static int64_t Schluessel(int I, int J) { return (static_cast<int64_t>(I) << 32) ^ static_cast<uint32_t>(J); }
		std::vector<int64_t> Zellen; struct FFeld { int64_t K; double Stunden; }; std::vector<FFeld> Felder; double Pruefzeit = 0;
		FLaune LauneJetzt[ArtZahl]; double LauneZeit = 0;
	};
}
