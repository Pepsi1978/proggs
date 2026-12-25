#include "BlitzKern.h"

#include <algorithm>
#include <array>

namespace BlitzKern
{
	namespace
	{
		using FPunkt = std::array<double, 3>;
		struct FWuerfel                                          // splitmix64
		{
			uint64_t Z;
			double Zahl()
			{
				uint64_t X = (Z += 0x9E3779B97F4A7C15ull);
				X = (X ^ (X >> 30)) * 0xBF58476D1CE4E5B9ull;
				X = (X ^ (X >> 27)) * 0x94D049BB133111EBull;
				return static_cast<double>((X ^ (X >> 31)) >> 11) / 9007199254740992.0;
			}
			double Zwischen(double A, double B) { return A + (B - A) * Zahl(); }
		};

		/** Linie durch Mittelpunktversatz verknicken, bis die Stücke kürzer als „Fein“ sind. Der Versatz bleibt je Stufe im gleichen Verhältnis zur Länge: überall gleich zackig. */
		void Knicke(FWuerfel& W, const FPunkt& A, const FPunkt& B, double Fein, double Rau, std::vector<FPunkt>& Aus)
		{
			const double D[3] = { B[0] - A[0], B[1] - A[1], B[2] - A[2] };
			const double L = std::sqrt(D[0] * D[0] + D[1] * D[1] + D[2] * D[2]);
			if (L <= Fein) { Aus.push_back(B); return; }
			const double T = W.Zwischen(.38, .62), V = L * Rau;
			FPunkt M;
			for (int K = 0; K < 3; ++K) { M[K] = A[K] + D[K] * T + V * (W.Zahl() + W.Zahl() - 1.0) * 1.35; }
			Knicke(W, A, M, Fein, Rau, Aus);
			Knicke(W, M, B, Fein, Rau, Aus);
		}
		void Reihe(const std::vector<FPunkt>& P, int Rang, int Ast, double Dick0, double Dick1, FKanal& Aus)
		{
			for (size_t K = 0; K + 1 < P.size(); ++K)
			{
				FStueck S;
				for (int I = 0; I < 3; ++I) { S.A[I] = P[K][I]; S.B[I] = P[K + 1][I]; }
				S.Rang = Rang; S.Ast = Ast;
				S.Dicke = Dick0 + (Dick1 - Dick0) * static_cast<double>(K) / static_cast<double>(P.size());
				Aus.Stuecke.push_back(S);
			}
		}
	}

	FKanal Kanal(uint64_t Saat, double Hoehe, bool bWolke)
	{
		FWuerfel W{ Saat * 0x9E3779B97F4A7C15ull + 7 };
		FKanal Aus;
		const double H = std::max(Hoehe, 150.0), Rau = .21;
		std::vector<FPunkt> Haupt;
		double Richtung = W.Zwischen(0, 6.283185307179586);
		if (bWolke)
		{
			// kriecht unter der Wolke entlang, 1,5 bis 4,5 km
			const double L = W.Zwischen(1500, 4500) * .5;
			const FPunkt A = { -std::cos(Richtung) * L, -std::sin(Richtung) * L, H + W.Zwischen(0, 120) }, B = { std::cos(Richtung) * L, std::sin(Richtung) * L, H + W.Zwischen(0, 120) };
			Haupt.push_back(A);
			Knicke(W, A, B, 45, Rau * .8, Haupt);
			for (FPunkt& P : Haupt) { P[2] = H + (P[2] - H) * .35; }     // flach ausgebreitet
		}
		else
		{
			const double Schraeg = H * W.Zwischen(.05, .45);
			const FPunkt A = { std::cos(Richtung) * Schraeg, std::sin(Richtung) * Schraeg, H + 60 }, B = { 0, 0, 0 };
			Haupt.push_back(A);
			Knicke(W, A, B, 24, Rau, Haupt);
			for (FPunkt& P : Haupt) { P[2] = std::max(P[2], 0.0); }
		}
		Reihe(Haupt, 0, 0, 1.0, bWolke ? .7 : .9, Aus);

		// Äste: oben am Hauptkanal häufiger und länger, schräg nach außen und abwärts, enden in der Luft
		int Nummer = 0;
		const int N = static_cast<int>(Haupt.size()), Wunsch = bWolke ? 7 + static_cast<int>(6 * W.Zahl()) : 5 + static_cast<int>(7 * W.Zahl());
		for (int K = 0; K < Wunsch; ++K)
		{
			const double T = bWolke ? W.Zwischen(.08, .92) : std::pow(W.Zahl(), 1.3) * .8 + .04;
			const FPunkt S = Haupt[static_cast<size_t>(std::clamp(static_cast<int>(T * N), 1, N - 2))];
			const double Rest = bWolke ? H * .9 : S[2];
			const double L = Rest * W.Zwischen(.18, .62);
			if (L < 60) { continue; }
			Richtung = W.Zwischen(0, 6.283185307179586);
			const double Fall = bWolke ? W.Zwischen(-.12, .25) : W.Zwischen(.55, .9), Quer = std::sqrt(1 - Fall * Fall);
			const FPunkt E = { S[0] + std::cos(Richtung) * Quer * L, S[1] + std::sin(Richtung) * Quer * L, std::max(S[2] - Fall * L, bWolke ? 100.0 : S[2] * .12) };
			std::vector<FPunkt> P{ S };
			Knicke(W, S, E, 26, Rau, P);
			for (FPunkt& Q : P) { Q[2] = std::max(Q[2], bWolke ? 60.0 : S[2] * .06); }
			Reihe(P, 1, ++Nummer, .5, .12, Aus);
			const int Zweige = static_cast<int>(3 * W.Zahl());
			for (int J = 0; J < Zweige; ++J)
			{
				const FPunkt Z = P[static_cast<size_t>(W.Zwischen(.2, .85) * static_cast<double>(P.size() - 1))];
				const double Lz = L * W.Zwischen(.15, .4), R2 = Richtung + W.Zwischen(-1.2, 1.2);
				const FPunkt E2 = { Z[0] + std::cos(R2) * Lz * .75, Z[1] + std::sin(R2) * Lz * .75, std::max(Z[2] - Lz * .6, 20.0) };
				std::vector<FPunkt> P2{ Z };
				Knicke(W, Z, E2, 28, Rau, P2);
				Reihe(P2, 2, ++Nummer, .22, .07, Aus);
			}
		}
		return Aus;
	}

	double Leuchten(const std::vector<std::pair<double, double>>& Stoesse, double Von, double Bis, bool bWolke)
	{
		// Jede Teilentladung springt in unter 1 ms an und klingt ab; dazwischen glimmt der Kanal weiter
		const double Kurz = bWolke ? .055 : .030, Lang = bWolke ? .16 : .13;
		double Bestes = 0.0;
		for (int K = -1; K < static_cast<int>(Stoesse.size()); ++K)
		{
			const double T = K < 0 ? Von : Stoesse[static_cast<size_t>(K)].first;     // Helligkeit fällt nur: Spitzen liegen am Anfang oder an einem Stoß im Zeitraum
			if (T < Von || T > Bis) { continue; }
			double S = 0.0;
			for (const std::pair<double, double>& X : Stoesse)
			{
				const double D = T - X.first;
				if (D >= 0.0) { S += X.second * (.82 * std::exp(-D / Kurz) + .18 * std::exp(-D / Lang)); }
			}
			Bestes = std::max(Bestes, S);
		}
		return std::min(Bestes, 1.2);
	}
}
