// Klangregie: C++-Fassung von Werkzeug/klaenge/klangprofile.py (gleiche Rechnung, gleicher Zufall). Reines C++ ohne Unreal.
// Zahlen stehen in KlangTafel.inl (erzeugt von Werkzeug/wetter_klang_tafel.py), geprüft mit Werkzeug/wetter_klang_pruefen.py.
//
// Grundsatz: Die Lautstärken folgen dem augenblicklichen Wind, dem trägen Seegang und dem Regen. Das Profil gibt jeder Wetterlage ihren Charakter.
#pragma once

#include <cstdint>
#include <string>
#include <vector>

#include "WetterModell.h"

namespace KlangKern
{
	enum EProfilfeld : int { PWald, PLaub, PSchilf, POhr, PUfer, PFernbrandung, PRegen, PZelt, PNachtropfen, PInsekten, PFernweite, PTiefpass, PKnarrenAb, PAst, PGrossast, PGischt, ProfilFelder };
	enum EGruppe : int { GWind, GWasser, GRegen, GDonner, GTiere, GSchritte, GLager, GUnterwasser, GruppenZahl };
	/** Einzelklänge. Name = Ordner unter /Game/See/Klang und Sound Cue SC_<Name> */
	enum EKategorie : int
	{
		KnarrenDick, KnarrenDuenn, Ast, AstGross, Gischt, GischtGross, Tropfen, Hummel, Fliege, Muecke, DonnerNah, DonnerMittel, DonnerFern,
		Schwimmzug, PlatschKlein, Eintauchen, Auftauchen, Atemblasen,
		SchrittGranit, SchrittNasserFels, SchrittMoos, SchrittNadeln, SchrittWaldboden, SchrittGras, SchrittSchotter, SchrittHolz, SchrittWasser, SchrittZweige,
		// Tierrufe: Aufnahmen fehlen noch (Werkzeug/klaenge/zum_laden.md), bis dahin bleiben sie still
		Prachttaucher, Kranich, Buchfink, Kuckuck, Moewe, Flussuferlaeufer, Fitis, Singdrossel, Rotkehlchen, Waldkauz, Uhu, Rehbock,
		KategorieZahl
	};
	const char* KategorieName(int K);
	int KategorieGruppe(int K);
	const char* GruppenName(int G);

	struct FProfil { double W[ProfilFelder] = {}; int Nummer = 0; };
	int ProfilNummer(const char* Name);                       // -1 = unbekannt
	const char* ProfilName(int Nummer);
	const char* ProfilText(int Nummer);
	FProfil Profil(int Nummer);
	FProfil Mische(const FProfil& A, const FProfil& B, double U);
	/** Eigene Zahlen statt der eingebauten (Content/SeeDaten/klang.see) */
	void SetzeProfil(int Nummer, const double* Werte);
	void SetzeLautheit(int Schicht, double Lufs);

	constexpr int SchichtZahl = 45;
	/** Eine Dauerschleife. Name = Schlagwort „schicht:“ der gesetzten Quellen, Ordner und Datei unter /Game/See/Klang */
	struct FSchicht { const char* Name; const char* Ordner; const char* Datei; double Lufs; int Gruppe; };
	const FSchicht& Schicht(int Nr);
	int SchichtNummer(const char* Name);

	struct FOrt { double Wald = .5, Fels = .25, Ufer = .25; };
	struct FTon { double Wind = 0, TonWind = 0, TonWellen = 0, TonRegen = 0, TonMuecken = 0, Kronen = 0; };
	/** Was die Regie vom Wetter braucht */
	struct FWetter { double WindJetzt = 0, WindMittel = 0, RegenMmh = 0, Stunde = 12, TonVoegel = 0; int Profil = 0; FTon Ton; };
	FWetter AusWetter(const WetterModell::FWetter& W);
	/** Ohne Wettermodell: Tabellenzeile samt Name der Lage */
	FWetter AusTabelle(const WetterKern::FSatz& S, const char* Lage, double WindJetzt, double Stunde, double Kronen);

	/** Zufallsfolge wie random.Random von Python (MT19937) */
	class FZufall
	{
	public:
		explicit FZufall(uint64_t Saat = 0);
		double Zahl();
		double Zwischen(double A, double B) { return A + (B - A) * Zahl(); }
	private:
		uint32_t Naechste();
		uint32_t Z[624]; int I = 624;
	};

	struct FEreignis { int Kategorie; double Laut, WeitM; };
	struct FEingabe
	{
		bool bZelt = false;                                   // Hörer sitzt im Zelt
		FOrt Ort;                                             // was rund um den Hörer liegt
		double SeeMs = -1.0;                                  // Seegang als Windtempo, < 0 = selbst glätten wie in Python
	};
	struct FErgebnis { double Laut[SchichtZahl] = {}; FProfil Profil; std::vector<FEreignis> Ereignisse; };

	/** Verstärkung je Schicht, 0 = stumm */
	void Mischung(const FProfil& P, double Wind, double Seewind, double Regen, const FTon& Ton, double WindSoll, double Kronen, const FOrt& Ort, bool bZelt, double* Laut);

	/** Stamm als gedämpfter Schwinger: beim Zurückschwingen nach einer Böe knarrt er */
	class FStamm
	{
	public:
		explicit FStamm(uint64_t Saat);
		double Schritt(double Wind, double Dt, double Ab);
		bool IstDick() const { return bDick; }
	private:
		FZufall R; double W, D; bool bDick; double X = 0, V = 0, Tief = 0, Pause = 0, Stolz;
	};

	class FRegie
	{
	public:
		explicit FRegie(uint32_t Saat = 1);
		/** Dt = Echtsekunden, DtSpiel = Spielsekunden seit dem letzten Takt */
		const FErgebnis& Tick(const FWetter& L, double Dt, double DtSpiel, const FEingabe& E);
		double WindMs() const { return U; }
		double SeeMs() const { return See; }
		/** Nach einem harten Wechsel: ohne Übergang neu anfangen */
		void Vergiss() { bErst = true; }
	private:
		void Ereignisse(double Regen, double Dt, double Kronen, double Muecken, double Stunde);
		FZufall R; std::vector<FStamm> Staemme; FErgebnis Aus; FProfil P; FTon T;
		double U = 0, See = 0, RegenG = 0, BoeSpitze = 0; int Ziel = -1; bool bErst = true;
	};

	struct FDonner { bool bDa = false; int Kategorie = DonnerFern; double NachS = 0, Laut = 0, Tiefpass = 16000; };
	FDonner DonnerAus(const WetterModell::FBlitz& B);
	/** Wind von vorn faucht am stärksten, von hinten rund 6 dB leiser. WindRad = wohin er weht */
	double Ohrwinkel(double KopfRad, double WindRad);

	/** Tierrufe nach Uhrzeit (nur C++, Häufigkeiten gesetzt, nicht gemessen). TonVoegel aus der Wettertabelle, Fernweite aus dem Profil */
	void Tierrufe(FZufall& R, double Stunde, double TonVoegel, double Wind, double Regen, double Fernweite, double Dt, std::vector<FEreignis>& Aus);
}
