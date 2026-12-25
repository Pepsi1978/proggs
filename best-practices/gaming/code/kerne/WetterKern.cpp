#include "WetterKern.h"

#include <cmath>

namespace WetterKern
{
	namespace
	{
		inline double Klemme(double X, double A, double B) { return X < A ? A : (X > B ? B : X); }
		inline double Weich(double U, double A, double B)
		{
			const double T = Klemme((U - A) / std::fmax(B - A, 1e-6), 0.0, 1.0);
			return T * T * (3.0 - 2.0 * T);
		}
	}

	FRegeln::FRegeln()
	{
		for (int K = 0; K < FeldAnzahl; ++K)
		{
			Schlechter[K][0] = Besser[K][0] = 0.0;
			Schlechter[K][1] = Besser[K][1] = 1.0;
			Log[K] = false;
		}
	}

	FSatz Mische(const FRegeln& R, const FSatz& A, const FSatz& B, double U)
	{
		const bool bSchlechter = B.W[Regen] > A.W[Regen] || (B.W[Regen] == A.W[Regen] && B.W[Deckung] > A.W[Deckung]);
		FSatz E;
		for (int K = 0; K < FeldAnzahl; ++K)
		{
			const double* Z = bSchlechter ? R.Schlechter[K] : R.Besser[K];
			const double T = Weich(U, Z[0], Z[1]);
			E.W[K] = R.Log[K] ? std::exp(std::log(A.W[K]) * (1.0 - T) + std::log(B.W[K]) * T) : A.W[K] + (B.W[K] - A.W[K]) * T;
		}
		return E;
	}

	FSatz MitReglern(const FSatz& S, const FRegler& R)
	{
		FSatz E = S;
		E.W[Deckung] = Klemme(E.W[Deckung] + (R.Bewoelkung - 50.0) / 100.0, 0.0, 1.0);
		E.W[Wind] *= R.Wind / 60.0;
		E.W[Boe] *= R.Wind / 60.0;
		E.WindWolken = 2.5 * E.W[Wind] + 2.0;
		const double N = R.Nebel / 100.0;
		// FogDensity aus Sichtweite: Extinktion je Meter = FogDensity * 0,0693; meteorologische Sicht = 3 / Extinktion
		E.NebelDichte = std::fmin(1.0, 43.2 / E.W[SichtM] * std::pow(N, N <= 1.0 ? 1.6 : 2.4));
		E.W[Seenebel] = std::fmin(1.0, E.W[Seenebel] * N);
		return E;
	}

	FRegenBild RegenBild(const FSatz& S)
	{
		const double D = std::fmax(S.W[TropfenMm], .2), V = std::fmax(.8, 9.65 - 10.3 * std::exp(-.6 * D));
		FRegenBild E;
		E.Menge = S.W[Regen] < .02 ? 0.0 : std::fmin(1.0, std::sqrt(S.W[Regen] / 25.0) + .12);
		E.Vfall = V * 100.0;
		E.Streifen = std::fmax(1.5, V * 100.0 / 60.0);
		E.Breite = .12 + .10 * D;
		return E;
	}

	FNaesse NaesseSchritt(const FNaesse& N, const FSatz& S, double Hoehe, double Minuten)
	{
		const double MM = S.W[Regen] * Minuten / 60.0;
		const double Sonne = std::fmax(0.0, std::sin(Hoehe * 3.14159265358979323846 / 180.0)) * S.W[Licht];
		FNaesse E;
		E.Nass = 1.0 - (1.0 - N.Nass) * std::exp(-MM / .4);
		E.Pfuetze = std::fmin(1.0, N.Pfuetze + std::fmax(0.0, S.W[Regen] - 1.5) * Minuten / 60.0 / 6.0);
		E.Kronen = std::fmin(1.0, N.Kronen + MM / 1.2);
		if (S.W[Regen] < .05)
		{
			E.Nass *= std::exp(-Minuten * (.4 + 1.2 * Sonne + .15 * S.W[Wind]) / 240.0);
			E.Pfuetze *= std::exp(-Minuten * (1.0 + Sonne) / 240.0);
			E.Kronen *= std::exp(-Minuten / 25.0);
		}
		return E;
	}

	uint32_t Hash32(const uint32_t* Zahlen, int Anzahl)
	{
		uint32_t X = 0x9E3779B9u;
		for (int K = 0; K < Anzahl; ++K)
		{
			X = (X ^ Zahlen[K]) * 0x85EBCA6Bu;
			X ^= X >> 13;
			X *= 0xC2B2AE35u;
			X ^= X >> 16;
		}
		return X;
	}
	double Zufall(uint32_t A, uint32_t B, uint32_t C)
	{
		const uint32_t Z[3] = { A, B, C };
		return Hash32(Z, 3) / 4294967296.0;
	}
}
