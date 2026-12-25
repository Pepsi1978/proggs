// Das ausführliche Wettermodell: C++-Fassung von Werkzeug/wettermodell.py (gleiche Rechnung, gleiche Reihenfolge, doppelte Genauigkeit).
// Reines C++ ohne Unreal. Zahlen und Kurven stehen in WetterTafel.inl (erzeugt von Werkzeug/wetter_klang_tafel.py), geprüft mit
// Werkzeug/wetter_klang_pruefen.py. Herleitung: Recherche/wettersystem.md.
//
// Alles ist eine reine Funktion aus Startwert, Spielzeit, Echtzeit und der Liste der Eingriffe. Gespeichert werden nur diese vier.
// Spielzeit = Spielsekunden seit 24.06.2025, 00:00 Uhr Ortszeit. Echtzeit = wirklich gespielte Sekunden (Böen, Blitze, Donner).
#pragma once

#include <cstdint>
#include <memory>
#include <string>
#include <vector>

#include "WetterKern.h"

namespace WetterModell
{
	/** Ein gewünschtes Wetter ab Spielsekunde „Ab“. Raffer 8 = derselbe Aufbau achtmal schneller. Gehört in den Spielstand. */
	struct FEingriff
	{
		int Szenario = -1;                                  // Nummer aus SzenarioNummer()
		double Ab = 0, Dauer = 0, Raffer = 1;
		int Nummer = 0;
		bool operator==(const FEingriff& A) const { return Szenario == A.Szenario && Ab == A.Ab && Dauer == A.Dauer && Raffer == A.Raffer && Nummer == A.Nummer; }
	};

	enum EGattung : int { NebelStratus, Cumulus, Cumulonimbus, Stratocumulus, Nimbostratus, Altocumulus, Altostratus, Cirrostratus, Cirrus, GattungAnzahl };
	enum ELage : int { Hoch, Flach, West, Trog };
	enum EArt : int { Kein, Niesel, Regen, Gewitterregen, Schauer, Hagel, Schnee };
	enum EZelle : int { Waerme, Front, SchauerZelle };

	struct FSchicht { int Gattung = 0; double Deckung = 0, Unterkante = 0, Dicke = 0, ZugAus = 0, ZugMs = 0; };          // m, Grad, m/s
	struct FZelle { int Typ = 0; double Minute = 0, EntfernungKm = 0, Richtung = 0, BlitzJeMin = 0, Staerke = 0; int64_t Id = 0; };
	struct FVorhang { double Richtung = 0, EntfernungKm = 0, BreiteKm = 0, Regen = 0; };                                // Regenvorhang am Horizont

	/** Alles außer Böen und Blitzen. Feldnamen wie im Ergebnis von langsam() */
	struct FLangsam
	{
		double Th = 0, Stunde = 0, SonneHoehe = 0;
		int Regime = 0, Zwang = -1;                          // Zwang = Nummer des stärksten Eingriffs, -1 = keiner
		std::string Lage;                                    // in Worten, UTF-8
		double Druck = 0, Temperatur = 0, Taupunkt = 0, Feuchte = 0;
		double WindMittel = 0, WindRichtung = 0, WindO = 0, WindN = 0, Sigma = 0, Boe = 0, Geo = 0, Brise = 0;       // Richtung: woher, Grad
		std::vector<FSchicht> Wolken;
		double Deckung = 0, Himmel = 0, Cu = 0, Sc = 0, Ns = 0, Cb = 0, Ci = 0, Cs = 0, Ast = 0, Ac = 0, St = 0, Tuerme = 0, Bank = 0;
		double RegenMmh = 0; int Niederschlag = 0; double TropfenMm = 0;
		double Sicht = 0, Nebel = 0, Seenebel = 0, Dunst = 0, DunstNachRegen = 0, Licht = 0, Dunkel = 0;
		double BlitzJeMin = 0; std::vector<FZelle> Zellen; std::vector<FVorhang> Vorhaenge; double Hagel = 0;
		std::string FrontLage;                               // leer = keine Front
		bool bFront = false, bZelle = false; double StundenBisFront = 0, MinutenBisZelle = 0; double Schwuel = 0;
	};
	/** Wind jetzt an einem Ort. Richtung: woher, Grad */
	struct FBoen { double WindJetzt = 0, RichtungJetzt = 0, Schnell = 0, Langsam = 0, Schwankung = 0, Maeander = 0; };
	struct FBlitz
	{
		double T = 0; bool bWolke = false; double EntfernungM = 0, Richtung = 0;
		std::vector<std::pair<double, double>> Stoesse;      // Teilentladungen: Sekunde nach T, Stärke 0..1
		double Dauer = 0, Helligkeit = 0; bool bHoerbar = false; double DonnerNach = 0, DonnerDauer = 0, DonnerTiefpass = 0; bool bKnall = false; double DonnerPegel = 0;
		int64_t Saat = 0;                                    // für die Form des Kanals (nicht in Python)
	};
	struct FBogen { bool bDa = false; double Staerke = 0, Richtung = 0, Hoehe = 0; bool bNebenbogen = false; };
	struct FGefahr { double Wert = 0, NaechsteKm = -1; int Rat = 0; };                                                   // Rat 0 keine, 1 sichern, 2 Schutz suchen
	/** Felder der Wettertabelle, wie auf_tabelle(). Satz ist genau das, was USeeWetter::Aktuell() liefert */
	struct FTabelle { WetterKern::FSatz Satz; double WindrichtungRad = 0; int Zustand = 0; };

	enum EVorzeichen : uint32_t { VHalo = 1, VMilchglas = 2, VSchwuele = 4, VTuermchen = 8, VQuelltuerme = 16, VDruckFaellt = 32, VDruckSteigt = 64, VDonnerFern = 128, VGewitterNah = 256, VNebel = 512 };

	/** Ergebnis wie wetter() */
	struct FWetter : FLangsam
	{
		double Tendenz3h = 0; FBoen Wind; std::vector<FBlitz> Blitze; FBogen Regenbogen; uint32_t Vorzeichen = 0; FGefahr Gefahr;
		WetterKern::FNaesse Naesse; FTabelle Tabelle;
	};

	// --- Namen ---
	int SzenarioNummer(const char* Name);                    // -1 = unbekannt
	int SzenarioAnzahl();
	const char* SzenarioName(int Nummer);
	double SzenarioAufbau(int Nummer);                       // Stunden ohne Zeitraffer
	double SzenarioHalten(int Nummer);
	const char* ZustandName(int Zustand);                    // Name aus wetter_tabelle.py
	const char* ArtName(int Art);
	/** Dauer < 0 = wie im Szenario */
	FEingriff Erzwinge(int Szenario, double Ab, double Dauer = -1.0, double Raffer = 1.0, int Nummer = 0);
	/** Alle Zeiten in Spielstunden */
	struct FZeiten { double Ab, Hoch, Ende, Aus; };
	FZeiten Zeiten(const FEingriff& E);

	// --- Reine Funktionen ---
	double SonnenHoehe(double Th);
	double SonnenAzimut(double Th);
	FBoen Boen(int64_t Saat, double Te, const FLangsam& L, double XOst = 0, double YNord = 0);
	/** Blitze mit Beginn in [Von, Bis). Immer im 4-s-Raster abholen (Von = 4 k, Bis = 4 k + 4), sonst fehlen welche oder kommen doppelt. */
	std::vector<FBlitz> Blitze(int64_t Saat, double Von, double Bis, const std::vector<FZelle>& Zellen);
	FTabelle AufTabelle(const FLangsam& L, const FBoen* B);
	FBogen Regenbogen(const FLangsam& L);
	FGefahr Gefahr(const FLangsam& L, bool bAufWasser = false, bool bUnterBaum = false, bool bExponiert = false);
	/** Faktor auf den Wind im Lee von Wald oder Insel */
	double Abschattung(double AbstandLuvM, double BaumhoeheM = 18.0);

	struct FModellDaten;
	/** Hält die Zwischenspeicher (Lagenkette, Ereignisse, Nässe). Nicht für mehrere Threads gleichzeitig. */
	class FModell
	{
	public:
		explicit FModell(int64_t Saat);
		~FModell();
		FModell(const FModell&) = delete;
		FModell& operator=(const FModell&) = delete;

		int64_t Startwert() const;
		FLangsam Langsam(double Th, const std::vector<FEingriff>& E);
		WetterKern::FNaesse Naesse(double Th, const std::vector<FEingriff>& E);
		/** Wie wetter(): alles auf einmal. BlitzFenster in Echtsekunden */
		FWetter Wetter(double Spielzeit, double Echtzeit, const std::vector<FEingriff>& E, bool bMitNaesse = true, double XOst = 0, double YNord = 0, double BlitzFenster = 10.0);
		/** Wie hoehepunkt() in bau/27_wettertakt.py: Sekunden ab Beginn der Lage, zu denen sie am stärksten ausgeprägt ist (ohne Zeitraffer) */
		double Hoehepunkt(int Szenario, double Start);

	private:
		std::unique_ptr<FModellDaten> D;
	};
}
