#include "HimmelKern.h"

#include <cmath>

namespace HimmelKern
{
	namespace
	{
		constexpr double Breitengrad = 58.0, Laengengrad = 13.0, Pi = 3.14159265358979323846;
		inline double Rad(double G) { return G * Pi / 180.0; }
		inline double Grad(double R) { return R * 180.0 / Pi; }
		inline double S(double G) { return std::sin(Rad(G)); }
		inline double C(double G) { return std::cos(Rad(G)); }
		inline double Kreis(double G) { G = std::fmod(G, 360.0); return G < 0 ? G + 360.0 : G; }

		/** Jahr aus Tagen seit 01.01.0001 und Tagesnummer eines Datums (gregorianisch) */
		long long TagNummer(int J, int M, int T)                       // 01.01.0001 = 0
		{
			const int A = (14 - M) / 12;
			const long long Y = static_cast<long long>(J) + 4800 - A;
			const int N = M + 12 * A - 3;
			return T + (153 * N + 2) / 5 + 365 * Y + Y / 4 - Y / 100 + Y / 400 - 32045 - 1721426;
		}
		int Jahr(double Tage)
		{
			int J = static_cast<int>(Tage / 365.2425) + 1;
			while (static_cast<double>(TagNummer(J + 1, 1, 1)) <= Tage) { ++J; }
			while (static_cast<double>(TagNummer(J, 1, 1)) > Tage) { --J; }
			return J;
		}
		/** letzter Sonntag eines Monats mit 31 Tagen; Tag 0 (01.01.0001) war ein Montag */
		double LetzterSonntag(int J, int M, int Stunde)
		{
			const long long D = TagNummer(J, M, 31);
			const long long Wochentag = D % 7;                          // 0 = Montag … 6 = Sonntag
			return static_cast<double>(D - (Wochentag + 1) % 7) + Stunde / 24.0;
		}

		FRichtung Horizont(double Lam, double Beta, double JD)
		{
			const double T = (JD - 2451545.0) / 36525.0, Eps = 23.439291 - 0.0130042 * T;
			const double X = C(Beta) * C(Lam);
			const double Y = C(Eps) * C(Beta) * S(Lam) - S(Eps) * S(Beta);
			const double Z = S(Eps) * C(Beta) * S(Lam) + C(Eps) * S(Beta);
			const double RA = Grad(std::atan2(Y, X)), D = std::asin(Z);
			const double H = Rad(Kreis(280.46061837 + 360.98564736629 * (JD - 2451545.0) + Laengengrad - RA)), B = Rad(Breitengrad);
			FRichtung E;
			E.Hoehe = Grad(std::asin(std::sin(B) * std::sin(D) + std::cos(B) * std::cos(D) * std::cos(H)));
			E.Azimut = Kreis(Grad(std::atan2(-std::sin(H) * std::cos(D), std::sin(D) * std::cos(B) - std::cos(D) * std::cos(H) * std::sin(B))));
			return E;
		}
		double SonneLambda(double T)
		{
			const double M = 357.5291092 + 35999.05034 * T;
			return Kreis(280.460 + 36000.771 * T + 1.914666471 * S(M) + 0.019994643 * S(2 * M));
		}

		// Klarer Himmel, waagerechte Fläche, Lux (Paul Schlyter)
		constexpr double LuxTafel[][2] = { { -18, .000645 }, { -12, .00806 }, { -10, .0421 }, { -8, .348 }, { -7, 1.09 }, { -6, 3.41 }, { -5, 10.4 },
			{ -4, 29.9 }, { -3, 79.1 }, { -2, 189 }, { -1, 405 }, { 0, 759 }, { 1, 1270 }, { 2, 1920 }, { 3, 2690 }, { 4, 3550 }, { 5, 4540 }, { 6, 5620 },
			{ 8, 8170 }, { 10, 11100 }, { 15, 19200 }, { 20, 27400 }, { 30, 46300 }, { 40, 67500 }, { 50, 87400 }, { 60, 103000 }, { 90, 129000 } };
		constexpr int LuxAnzahl = static_cast<int>(sizeof(LuxTafel) / sizeof(LuxTafel[0]));
	}

	bool Sommerzeit(double Tage)
	{
		const int J = Jahr(Tage);
		return LetzterSonntag(J, 3, 2) <= Tage && Tage < LetzterSonntag(J, 10, 3);
	}
	double Julianisch(double Tage)
	{
		return Tage - (Sommerzeit(Tage) ? 2.0 : 1.0) / 24.0 + 1.0 + 1721424.5;
	}
	FRichtung Sonne(double Tage)
	{
		const double JD = Julianisch(Tage), T = (JD - 2451545.0) / 36525.0;
		return Horizont(SonneLambda(T), 0.0, JD);
	}
	FMond Mond(double Tage)
	{
		const double JD = Julianisch(Tage), T = (JD - 2451545.0) / 36525.0;
		const double Lam = Kreis(218.32 + 481267.881 * T + 6.29 * S(135.0 + 477198.87 * T) - 1.27 * S(259.3 - 413335.36 * T)
			+ 0.66 * S(235.7 + 890534.22 * T) + 0.21 * S(269.9 + 954397.74 * T) - 0.19 * S(357.5 + 35999.05 * T) - 0.11 * S(186.5 + 966404.03 * T));
		const double Beta = 5.13 * S(93.3 + 483202.02 * T) + 0.28 * S(228.2 + 960400.89 * T) - 0.28 * S(318.3 + 6003.15 * T) - 0.17 * S(217.6 - 407332.21 * T);
		const FRichtung R = Horizont(Lam, Beta, JD);
		FMond M;
		M.Hoehe = R.Hoehe - 0.95 * C(R.Hoehe);                          // Parallaxe
		M.Azimut = R.Azimut;
		const double D = Kreis(Lam - SonneLambda(T));
		M.Anteil = (1.0 - C(Beta) * C(D)) / 2.0;
		M.bZunehmend = D < 180.0;
		return M;
	}
	FVektor Richtung(double H, double A)
	{
		return { C(H) * S(A), -C(H) * C(A), S(H) };
	}
	void Sternachsen(double Tage, FVektor Z[3])
	{
		const double LST = Kreis(280.46061837 + 360.98564736629 * (Julianisch(Tage) - 2451545.0) + Laengengrad);
		const double s = S(LST), c = C(LST), sb = S(Breitengrad), cb = C(Breitengrad);
		Z[0] = { -s, c * sb, c * cb };
		Z[1] = { c, s * sb, s * cb };
		Z[2] = { 0.0, -cb, sb };
	}
	double LuxKlar(double H)
	{
		if (H <= LuxTafel[0][0]) { return LuxTafel[0][1]; }
		for (int K = 0; K + 1 < LuxAnzahl; ++K)
		{
			if (H <= LuxTafel[K + 1][0])
			{
				const double A = std::log(LuxTafel[K][1]), B = std::log(LuxTafel[K + 1][1]);
				return std::exp(A + (B - A) * (H - LuxTafel[K][0]) / (LuxTafel[K + 1][0] - LuxTafel[K][0]));
			}
		}
		return LuxTafel[LuxAnzahl - 1][1];
	}
	double Lux(double Tage, double LichtFaktor)
	{
		const FMond M = Mond(Tage);
		const double MondLux = 0.267 * M.Anteil * M.Anteil * std::fmax(0.0, S(M.Hoehe));
		return (LuxKlar(Sonne(Tage).Hoehe) + MondLux + 0.0007) * LichtFaktor;
	}
	double Ev100(double L) { return std::log2(std::fmax(L, 1e-4) / Pi); }
	double AugenKorrektur(double Ev, double Staerke, double Unten)
	{
		auto Schluessel = [](double Y) { return 1.03 - 2.0 / (2.0 + std::log10(Y + 1.0)); };
		const double Y = 0.18 * std::pow(2.0, Ev);
		return std::fmax(Unten, std::fmin(0.0, Staerke * std::log2(Schluessel(Y) / Schluessel(3000.0))));
	}
}
