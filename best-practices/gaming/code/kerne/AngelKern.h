// Rechenkern der Angel: Rute als Biegebalken, Schnur als Verlet-Kette, Wurf mit Wind, Köder im Wasser, Rolle mit Bremse, Drill, Kescher.
// Reines C++ ohne Unreal (Prüfung: Werkzeug/boot_angeln_pruefen.py). Einheiten: m, kg, s, N.
#pragma once

#include "SeeRechnen.h"

#include <functional>

namespace AngelKern
{
	using namespace SeeRechnen;

	// ----- Köder --------------------------------------------------------------------------------------------------------
	enum class EArt : uint8_t { Spinner, Loeffel };
	enum class EFarbe : uint8_t { Silber, Gruen, Orange, Blau };
	struct FKoeder
	{
		const char* Name;                                         // UTF-8, für die Anzeige
		EArt Art; EFarbe Farbe;
		double Masse, Laenge;                                     // kg, m
		double LuftCA, SinkCA, ZugCA, HubCA;                      // m²: im Flug, beim Absinken, beim Einholen, Auftrieb beim Einholen
		double DrehtAb;                                           // m/s: ab hier dreht das Blatt bzw. taumelt der Löffel
	};
	constexpr int KoederZahl = 14;
	extern const FKoeder Koeder[KoederZahl];

	// ----- Schnur und Rute ----------------------------------------------------------------------------------------------
	struct FGeraet
	{
		double RutenLaenge = 1.82;                                // Hand bis Spitze; Spinnrute von 2,11 m, Wurfgewicht 10 bis 30 g (Maß des Blender-Modells)
		double Steif0 = 24.0, Steif1 = .50;                       // Biegesteifigkeit Griff und Spitze, Nm²
		double SchnurReiss = 52.0, Knoten = .85;                  // geflochtene/monofile Schnur 0,25 mm, rund 5,3 kg; Knoten kostet 15 %
		double SchnurEA = 260.0;                                  // Dehnsteifigkeit monofil: 20 % beim Reißen
		double SchnurDicke = .00025;
		bool bStahlvorfach = true;                                // gegen Hechtzähne
	};

	constexpr int RutenPunkte = 13, SchnurPunkte = 30;

	/** Biegelinie der Rute unter einer Kraft an der Spitze (große Verformung) */
	void Biege(const FGeraet& G, const FV3& Fuss, const FV3& Richtung, const FV3& Kraft, FV3 (&Punkt)[RutenPunkte]);

	// ----- Umgebung und Bedienung ---------------------------------------------------------------------------------------
	struct FUmfeld
	{
		FV3 Wind, Stroemung;                                      // 10-m-Wind und Wasserbewegung, m/s
		std::function<bool(double, double, double&)> Wasser;      // Wasserhöhe, false = kein See
		std::function<double(double, double)> Boden;              // Grundhöhe
	};
	struct FHand
	{
		FV3 Fuss, Richtung{ 1, 0, 0 }, Tempo;                     // Rutengriff, Rutenrichtung (Einheitsvektor), Bewegung des Griffs
		bool bKurbelt = false; double Kurbel = .5;                // 0 langsam … 1 schnell
		bool bAnschlag = false;                                   // gerade kräftig angehoben (Anhieb)
		double Bremse = 13.0;                                     // N: 25 % der Schnurtragkraft ist üblich
		bool bHalter = false;                                     // Rute steckt im Halter (Schleppen)
	};

	// ----- Fisch am Haken -----------------------------------------------------------------------------------------------
	struct FFischDaten
	{
		int Art = 0; double Masse = .3, Laenge = .27;
		double Schubfaktor = 1.0;                                 // Kampfkraft im Verhältnis zu anderen Arten
		double MaulN = 14.0;                                      // Kraft, bei der ein gut sitzender Haken ausschlitzt
		bool bSpringt = false, bZaehne = false;
	};
	enum class EFisch : uint8_t { Flucht, Halten, Kopfschlag, Treiben, Sprung };
	struct FDrill
	{
		FFischDaten Daten; FV3 Ort, Tempo, Ziel{ 1, 0, 0 };
		EFisch Zustand = EFisch::Flucht; double Zeit = 0, Dauer = 1;
		double Ausdauer = 1, Schub = 0, Takt = 0;
		bool bHakt = false; double HakenGuete = 0, BissZeit = 0;
		double Gesamt = 0, GroessterZug = 0;
	};
	/** Größter Schub eines Fischs in N (kurz, frisch) */
	double Fischkraft(const FFischDaten& D);

	enum class EZustand : uint8_t { Bereit, Flug, Wasser, Drill, Haenger, Abriss, Land };
	struct FEreignis
	{
		bool bAufprall = false, bBiss = false, bHaken = false, bVerloren = false, bBruch = false, bHaenger = false, bFrei = false, bGrund = false, bSprung = false;
		double BremseLaeuft = 0, Kurbelt = 0;                     // m/s, für den Ton
		const char* Grund = "";                                   // warum verloren
	};

	class FAngel
	{
	public:
		FGeraet Geraet;
		int KoederNr = 0;
		EZustand Zustand = EZustand::Bereit;
		FEreignis Ereignis;
		FDrill Fisch;

		FV3 KoederOrt, KoederTempo;
		double Schnur = .7;                                       // ausgegebene Schnur, m
		double Zug = 0;                                           // Schnurzug, N
		double Wurfweite = 0;                                     // letzter Wurf, m waagerecht
		FV3 Rute[RutenPunkte];                                    // gebogene Rute
		FV3 Kette[SchnurPunkte];                                  // Schnurverlauf Spitze → Köder

		void Neu(const FHand& H);                                 // Köder hängt an der Spitze
		/** Kraft 0..1, Gier in rad, Hoch in rad */
		void Wirf(double Kraft, double Gier, double Hoch, const FHand& H);
		static double Abwurftempo(double Kraft, double Masse);
		/** Köder beim Schleppen einfach zu Wasser lassen: Schnurlänge vorgeben */
		void LassAus(double Laenge, const FHand& H, const FUmfeld& U);
		void Schritt(double Dt, const FHand& H, const FUmfeld& U);
		void Biss(const FFischDaten& D);
		bool KescherBereit(const FV3& Von, double Reichweite = 1.9) const;
		/** true = Fisch im Netz */
		bool Kescher();
		void Abreissen(const char* Warum);
		void Los(const char* Warum);                              // Fisch ist ab, Köder bleibt an der Schnur
		bool Unterwegs() const { return Zustand == EZustand::Wasser || Zustand == EZustand::Drill || Zustand == EZustand::Haenger || Zustand == EZustand::Land; }
		bool Dreht() const { return bDreht; }
		double KoederFahrt() const { return Fahrt; }
		double Tiefe() const { return KoederTiefe; }
		FV3 Spitze() const { return Rute[RutenPunkte - 1]; }
		FZufall Zufall{ 4711 };

	private:
		void Teil(double H, const FHand& Hand, const FUmfeld& U);
		void Flug(double H, const FHand& Hand, const FUmfeld& U);
		void KoederSchritt(double H, const FUmfeld& U, const FV3& Zugkraft);
		void FischSchritt(double H, const FHand& Hand, const FUmfeld& U, const FV3& Zugkraft);
		double Spanne(double H, const FHand& Hand, const FV3& Ende, const FV3& EndTempo, double EndMasse, FV3& Kraft);
		void SchnurBild(double Dt, const FHand& Hand, const FUmfeld& U);
		void NeuerZustand(const FHand& Hand);

		FV3 WurfStart, KettenAlt[SchnurPunkte]; bool bKette = false;
		double ZugGlatt = 0, Fahrt = 0, KoederTiefe = 0, GrundWeg = 0, HaengerZeit = 0; bool bDreht = false;
	};
}
