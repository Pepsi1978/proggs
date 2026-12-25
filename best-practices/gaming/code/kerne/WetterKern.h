// Wetterrechnung: C++-Fassung der Formeln aus Werkzeug/wetter_tabelle.py. Die Tabelle selbst kommt aus wetter.see
// (Werkzeug/figur_daten.py schreibt sie aus wetter_tabelle.py). Reines C++ ohne Unreal.
#pragma once

#include <cstdint>

namespace WetterKern
{
	/** Reihenfolge wie FELDER in wetter_tabelle.py */
	enum EFeld : int
	{
		Deckung, Bank, Tuerme, UnterkanteKm, DickeKm, Extinktion, Licht, SichtM, NebelAbfall, NebelG, Seenebel, Regen, TropfenMm, Wind, Boe, BlitzMin,
		TonWind, TonWellen, TonRegen, TonVoegel, TonMuecken, FeldAnzahl
	};
	struct FSatz
	{
		double W[FeldAnzahl] = {};
		double WindWolken = 0, NebelDichte = 0;                 // erst nach MitReglern gefüllt
		double operator[](EFeld F) const { return W[F]; }
	};
	/** Wann sich eine Größe innerhalb eines Übergangs ändert, und was logarithmisch gemischt wird */
	struct FRegeln
	{
		double Schlechter[FeldAnzahl][2];
		double Besser[FeldAnzahl][2];
		bool Log[FeldAnzahl];
		FRegeln();
	};
	struct FRegler { double Bewoelkung = 50, Wind = 60, Nebel = 100; };
	struct FRegenBild { double Menge = 0, Vfall = 0, Streifen = 0, Breite = 0; };
	struct FNaesse { double Nass = 0, Pfuetze = 0, Kronen = 0; };

	FSatz Mische(const FRegeln& R, const FSatz& A, const FSatz& B, double U);
	FSatz MitReglern(const FSatz& S, const FRegler& R);
	FRegenBild RegenBild(const FSatz& S);
	/** Minuten = Spielminuten */
	FNaesse NaesseSchritt(const FNaesse& N, const FSatz& S, double SonnenhoeheGrad, double Minuten);

	uint32_t Hash32(const uint32_t* Zahlen, int Anzahl);
	double Zufall(uint32_t A, uint32_t B, uint32_t C);
}
