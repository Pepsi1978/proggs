#include "WetterModell.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <initializer_list>
#include <unordered_map>

// Unreal übersetzt mit schneller, ungenauer Gleitkommarechnung. Hier zählt die Übereinstimmung mit Python bis auf die letzten Stellen.
#if defined(_MSC_VER)
#pragma float_control(precise, on, push)
#endif

namespace WetterModell
{
	namespace
	{
		constexpr double Pi = 3.14159265358979323846;

		// -------------------------------------------------------------------------------------------------------------
		// Tafel

		struct FKurve { const double (*P)[2]; int N; };
		struct FSaison { double V[12]; double TSee; };        // vg sturm gewitter konvektion nebel brise cu amp hoch flach west trog
		enum ESaisonfeld { SVg, SSturm, SGewitter, SKonvektion, SNebel, SBrise, SCu, SAmp, SHoch };
		struct FSaisonPunkt { int Saison, Tag; };
		struct FFolge { int Lage; double P; };
		struct FLageTafel
		{
			double DauerA, DauerB, P, VgA, VgB; int RichtN; double Richt[4][2];
			double T, Td, Cu, Sc, Ci, Ac, Dunst, Amp, Nebel; FFolge Folge[4]; int FolgeN;
		};
		enum EZellkurve { KTurm, KAmboss, KCb, KRegen, KBoe, KStille, KKalt, KDruck, KBlitz };
		struct FZellTyp { FKurve K[9]; double Rr, Rw, Rs, Vor, Nach; };
		enum EFrontkurve { FCi, FCs, FAst, FAc, FNs, FRegen, FBoe };
		struct FFrontTyp { double V, W, Amp, RegenMax, Vor, Nach; FKurve K[7]; };
		/** Art 0 Front, 1 Zelle, 2 Tief. Zelle: St, Dmin, Faktor Regen, Faktor Blitz. Tief: St = Tiefe, Dmin = y0, Regen = Radius */
		struct FEreignisTafel { int Art, Typ; double Versatz, St, Dmin; int Zusatz; double Regen, Blitz; };
		enum EGrund { HP, HVgO, HVgN, HT, HTd, HCu, HSc, HCi, HAc, HDunst, HAmp, HAnzahl };
		struct FSzenario { const char* Name; double Aufbau, Halten, Abkling; double Hg[HAnzahl]; double TiefSt, Niesel, Bank, WindFaktor, Nebel; FEreignisTafel E[6]; int N; };

#include "WetterTafel.inl"

		// -------------------------------------------------------------------------------------------------------------
		// Rechenhilfen wie in Python

		inline double Rad(double X) { return X * (Pi / 180.0); }
		inline double Grad(double X) { return X * (180.0 / Pi); }
		inline double Klemm(double X, double A, double B) { return X < A ? A : (X > B ? B : X); }
		inline double Mix(double A, double B, double T) { return A + (B - A) * T; }
		inline double Max(double A, double B) { return B > A ? B : A; }
		inline double Min(double A, double B) { return B < A ? B : A; }
		inline double Weich(double X, double A, double B)
		{
			const double T = Klemm((X - A) / Max(B - A, 1e-9), 0.0, 1.0);
			return T * T * (3 - 2 * T);
		}
		inline double Rest(double A, double B)                 // % von Python: Vorzeichen des Teilers
		{
			double M = std::fmod(A, B);
			if (M != 0.0) { if ((B < 0) != (M < 0)) { M += B; } }
			else { M = std::copysign(0.0, B); }
			return M;
		}
		inline int64_t Boden(double X) { return static_cast<int64_t>(std::floor(X)); }
		double Kurve(double X, const FKurve& K)
		{
			if (X <= K.P[0][0]) { return K.P[0][1]; }
			if (X >= K.P[K.N - 1][0]) { return K.P[K.N - 1][1]; }
			for (int I = 0; I + 1 < K.N; ++I)
			{
				if (X <= K.P[I + 1][0]) { return K.P[I][1] + (K.P[I + 1][1] - K.P[I][1]) * (X - K.P[I][0]) / (K.P[I + 1][0] - K.P[I][0]); }
			}
			return K.P[K.N - 1][1];
		}
		/** round(x, n) und round(x) von Python */
		double Runde(double X, int Stellen)
		{
			// Genau in der Mitte rundet Python zur geraden Ziffer, die Windows-Bibliothek nach außen
			static constexpr double Zehner[] = { 1, 10, 100, 1000 };
			const double Z = Zehner[Stellen], P = X * Z;
			if (std::fabs(P - std::trunc(P)) == .5 && std::fma(X, Z, -P) == 0.0) { return std::nearbyint(P) / Z; }
			char T[64];
			std::snprintf(T, sizeof(T), "%.*f", Stellen, X);
			return std::strtod(T, nullptr);
		}
		inline double Runde(double X) { return std::nearbyint(X); }
		/** math.hypot() von Python (vector_norm): genauer als die Funktion der Windows-Bibliothek, sonst kippen Rundungen wie 2,25 -> 2,2 */
		double Hypot(double A, double B)
		{
			A = std::fabs(A); B = std::fabs(B);
			const double Gross = A > B ? A : B;
			if (Gross == 0.0) { return 0.0; }
			int Ex;
			(void)std::frexp(Gross, &Ex);
			const double Skala = std::ldexp(1.0, -Ex);
			double S = 1.0, F1 = 0.0, F2 = 0.0;
			const auto Dazu = [&](double X, double Y)
			{
				const double Hi = X * Y, Lo = std::fma(X, Y, -Hi), Su = S + Hi, Fe = (S - Su) + Hi;
				S = Su; F1 += Lo; F2 += Fe;
			};
			Dazu(A * Skala, A * Skala);
			Dazu(B * Skala, B * Skala);
			double H = std::sqrt(S - 1.0 + (F1 + F2));
			Dazu(-H, H);
			H += (S - 1.0 + (F1 + F2)) / (2.0 * H);
			return H / Skala;
		}
		/** sum() von Python ab 3.12: ausgleichende Summe nach Neumaier */
		struct FSumme
		{
			double S = 0.0, C = 0.0;
			void Dazu(double X)
			{
				const double T = S + X;
				if (std::fabs(S) >= std::fabs(X)) { C += (S - T) + X; } else { C += (X - T) + S; }
				S = T;
			}
			double Wert() const { return C != 0.0 && std::isfinite(C) ? S + C : S; }
		};

		using FZahlen = std::initializer_list<int64_t>;
		inline uint32_t Misch(uint32_t X, int64_t Z)
		{
			X = (X ^ static_cast<uint32_t>(static_cast<uint64_t>(Z))) * 0x85EBCA6Bu;
			X ^= X >> 13;
			X *= 0xC2B2AE35u;
			X ^= X >> 16;
			return X;
		}
		inline uint32_t Hash(FZahlen Z)
		{
			uint32_t X = 0x9E3779B9u;
			for (const int64_t W : Z) { X = Misch(X, W); }
			return X;
		}
		inline double Zf(FZahlen Z) { return Hash(Z) / 4294967296.0; }
		inline double Gleich(double A, double B, FZahlen Z) { return A + (B - A) * Zf(Z); }
		double Normal(FZahlen Z)
		{
			const uint32_t X = Hash(Z);
			const double A = Misch(X, 7001) / 4294967296.0, B = Misch(X, 7002) / 4294967296.0;
			return std::sqrt(-2 * std::log(1 - A)) * std::cos(2 * Pi * B);
		}
		int Poisson(double Lam, FZahlen Z)
		{
			const double R = Zf(Z);
			double P = std::exp(-Lam), S = P;
			int K = 0;
			while (R > S && K < 30) { ++K; P *= Lam / K; S += P; }
			return K;
		}
		/** Glattes Werterauschen -1..1 */
		double Rauschen(int64_t Saat, int64_t Kanal, double T, double Periode)
		{
			const double X = T / Periode;
			const int64_t I = Boden(X);
			const double F = X - static_cast<double>(I);
			const double A = Zf({ Saat, Kanal, I }) * 2 - 1, B = Zf({ Saat, Kanal, I + 1 }) * 2 - 1;
			return A + (B - A) * F * F * F * (F * (F * 6 - 15) + 10);
		}

		// -------------------------------------------------------------------------------------------------------------
		// Kalender, Sonne, Jahreszeit

		int64_t TageSeit(int64_t J, int M, int T)              // Tage seit 01.01.1970 (Hinnant)
		{
			J -= M <= 2;
			const int64_t E = (J >= 0 ? J : J - 399) / 400;
			const int64_t Y = J - E * 400, D = (153 * (M + (M > 2 ? -3 : 9)) + 2) / 5 + T - 1, Q = Y * 365 + Y / 4 - Y / 100 + D;
			return E * 146097 + Q - 719468;
		}
		int Jahrestag(double Th)
		{
			// datum(t_h).timetuple().tm_yday: timedelta rundet auf Mikrosekunden
			double Ganz;
			const double Teil = std::modf(Th, &Ganz);
			const int64_t Us = static_cast<int64_t>(Ganz) * 3600000000LL + static_cast<int64_t>(std::nearbyint(Teil * 3600000000.0));
			int64_t Tag = Us / 86400000000LL;
			if (Us % 86400000000LL < 0) { --Tag; }
			const int64_t Z = TageSeit(2025, 6, 24) + Tag + 719468;
			const int64_t E = (Z >= 0 ? Z : Z - 146096) / 146097, D = Z - E * 146097, Y = (D - D / 1460 + D / 36524 - D / 146096) / 365;
			const int64_t Dj = D - (365 * Y + Y / 4 - Y / 100), Mp = (5 * Dj + 2) / 153;
			const int64_t Jahr = Y + E * 400 + (Mp >= 10 ? 1 : 0);
			return static_cast<int>(TageSeit(2025, 6, 24) + Tag - TageSeit(Jahr, 1, 1) + 1);
		}
		inline double Ortsstunde(double Th) { return Rest(Th, 24.0); }
		void Sonnenwerte(int Doy, double& Dek, double& Mittag)
		{
			const double G = 2 * Pi / 365 * (Doy - 1);
			const double Eot = 229.18 * (.000075 + .001868 * std::cos(G) - .032077 * std::sin(G) - .014615 * std::cos(2 * G) - .040849 * std::sin(2 * G));
			Dek = .006918 - .399912 * std::cos(G) + .070257 * std::sin(G) - .006758 * std::cos(2 * G) + .000907 * std::sin(2 * G);
			const double Versatz = Doy >= 88 && Doy < 299 ? 2.0 : 1.0;
			Mittag = 12 - LAENGE / 15 - Eot / 60 + Versatz;
		}
		void AufUnter(int Doy, double& Auf, double& Unter)
		{
			double Dek, Mittag;
			Sonnenwerte(Doy, Dek, Mittag);
			const double B = Rad(BREITE);
			const double C = (std::sin(Rad(-.833)) - std::sin(B) * std::sin(Dek)) / (std::cos(B) * std::cos(Dek));
			const double H = Grad(std::acos(Klemm(C, -1, 1))) / 15;
			Auf = Mittag - H;
			Unter = Mittag + H;
		}
		inline double TKlima(int Doy) { return 6.2 + 10.6 * std::cos(2 * Pi * (Doy - 200) / 365); }
		FSaison Saison(int Doy)
		{
			constexpr int N = static_cast<int>(sizeof(SaisonPunkte) / sizeof(SaisonPunkte[0]));
			for (int I = 0; I + 1 < N; ++I)
			{
				const FSaisonPunkt &A = SaisonPunkte[I], &B = SaisonPunkte[I + 1];
				if (A.Tag <= Doy && Doy <= B.Tag)
				{
					const double T = static_cast<double>(Doy - A.Tag) / (B.Tag - A.Tag);
					FSaison S;
					for (int K = 0; K < 12; ++K) { S.V[K] = Mix(SaisonTafel[A.Saison].V[K], SaisonTafel[B.Saison].V[K], T); }
					S.TSee = Mix(SaisonTafel[A.Saison].TSee, SaisonTafel[B.Saison].TSee, T);
					return S;
				}
			}
			return SaisonTafel[2];
		}

		// -------------------------------------------------------------------------------------------------------------
		// Ereignisse

		struct FLagenwerte { double W[HAnzahl]; };
		struct FRegime { int Nr, Typ; double Von, Bis; FLagenwerte H; };
		struct FEreignis { double T = 0, Beginn = 0, Raffer = 1, Anker = 0; bool bZwang = false; FEingriff E; };
		struct FTief : FEreignis { double D = 0, R = 0, V = 0, Y0 = 0, Kurs = 0; };
		struct FFrontE : FEreignis { int Typ = 0; double St = 0, Kurs = 0, V = 0; int64_t Id = 0; };
		struct FZellE : FEreignis { int Typ = 0; double St = 0, Dmin = 0, V = 0, Aus = 0; int64_t Id = 0; double RegenMax = 0, BoeMax = 0, DT = 0, BlitzMax = 0; bool bHagel = false; };
		struct FNebelE : FEreignis { double F = 0; bool bFest = false; };
		struct FSysteme { std::vector<FTief> Tiefs; std::vector<FFrontE> Fronten; std::vector<FZellE> Zellen; std::vector<FNebelE> Nebel; };
		struct FSammlung { std::vector<const FTief*> Tiefs; std::vector<const FFrontE*> Fronten; std::vector<const FZellE*> Zellen; std::vector<const FNebelE*> Nebel; };
		using FListe = std::vector<FEingriff>;

		FFrontE MacheFront(int Typ, double T, double St, double Kurs, double V, int64_t Id)
		{
			FFrontE F;
			F.Typ = Typ; F.T = T; F.St = St; F.Kurs = Kurs; F.V = V != 0.0 ? V : FrontTypen[Typ].V; F.Beginn = T - FrontTypen[Typ].Vor; F.Id = Id;
			return F;
		}
		FZellE MacheZelle(int Typ, double T, double St, double Dmin, double V, double Aus, int64_t Id, bool bHagel)
		{
			const auto R = [Id](int I) { return Zf({ Id, 901, I }); };
			FZellE Z;
			Z.Typ = Typ; Z.T = T; Z.St = St; Z.Dmin = Dmin; Z.V = V; Z.Aus = Aus; Z.Id = Id; Z.Beginn = T - ZellTypen[Typ].Vor / 60;
			if (Typ == SchauerZelle)
			{
				Z.RegenMax = St * (2 + 12 * std::pow(R(1), 1.6)); Z.BoeMax = St * (2.5 + 3.5 * R(2)); Z.DT = 1 + 2 * R(3); Z.BlitzMax = 0.0; Z.bHagel = false;
			}
			else if (Typ == Front)
			{
				Z.RegenMax = St * (20 + 30 * R(1)); Z.BoeMax = St * (6 + 6 * R(2)); Z.DT = St * (2 + 3 * R(3)); Z.BlitzMax = St * (4 + 7 * R(4)); Z.bHagel = bHagel;
			}
			else
			{
				Z.RegenMax = St * (20 + 36 * R(1)); Z.BoeMax = St * (6 + 7 * R(2)); Z.DT = St * (5 + 5 * R(3)); Z.BlitzMax = St * (2.5 + 5 * R(4)); Z.bHagel = bHagel;
			}
			return Z;
		}

		double Gewicht(const FEingriff& E, double Th)
		{
			const FZeiten Z = Zeiten(E);
			return Weich(Th, Z.Ab, Z.Ab + .75 * (Z.Hoch - Z.Ab)) * (1 - Weich(Th, Z.Ende, Z.Aus));
		}
		/** 0..1: Wie stark ein Ereignis gerade wirkt. Natürliche werden von Eingriffen weich verdrängt. */
		double Staerke(const FEreignis& Ev, double Th, const FListe& Eingriffe)
		{
			if (Ev.bZwang)
			{
				const FZeiten Z = Zeiten(Ev.E);
				return Weich(Th, Z.Ab, Z.Ab + .2 * (Z.Hoch - Z.Ab) + .02) * (1 - Weich(Th, Z.Ende, Z.Aus));
			}
			double F = 1.0;
			for (const FEingriff& X : Eingriffe)
			{
				const double W = Max(Gewicht(X, Th), Gewicht(X, Ev.Beginn));
				F *= 1 - Min(1.0, 1.35 * W);
			}
			return F;
		}
		/** Ereigniszeit bei Zeitraffer: lange An- und Abmarschzeiten voll gerafft, das Plötzliche (Böenfront, Regeneinsatz) kaum. */
		double Lokalzeit(const FEreignis& Ev, double Th)
		{
			const double Z = Ev.Raffer;
			if (Z == 1.0) { return Th; }
			const double Zk = Min(Z, KERN_RAFFER), U = Th - Ev.Anker;
			double X;
			if (U < 0) { X = -U * Zk <= KERN_VOR ? U * Zk : -KERN_VOR - (-U - KERN_VOR / Zk) * Z; }
			else { X = U * Zk <= KERN_NACH ? U * Zk : KERN_NACH + (U - KERN_NACH / Zk) * Z; }
			return Ev.Anker + X;
		}

		void Druckfeld(const FSammlung& S, double Th, const FListe& E, double& P, double& Ug, double& Vg)
		{
			static const double FCor = 2 * 7.2921e-5 * std::sin(Rad(BREITE));
			P = 0.0;
			double Gx = 0.0, Gy = 0.0;
			for (const FTief* A : S.Tiefs)
			{
				const double G = Staerke(*A, Th, E);
				const double Dts = (Lokalzeit(*A, Th) - A->T) * 3600;
				if (std::fabs(Dts) > 4 * 86400) { continue; }
				const double K = Rad(A->Kurs), Ho = std::sin(K), Hn = std::cos(K);
				const double Cx = Ho * A->V * Dts - Hn * A->Y0 * 1000, Cy = Hn * A->V * Dts + Ho * A->Y0 * 1000;
				const double R2 = Cx * Cx + Cy * Cy, R = A->R * 1000;
				const double Ex = std::exp(-R2 / (2 * R * R)) * A->D;
				P -= Ex * (A->bZwang ? G : .65 + .35 * G);
				const double W = Ex * G;
				Gx -= W * 100 * Cx / (R * R);
				Gy -= W * 100 * Cy / (R * R);
			}
			for (const FFrontE* F : S.Fronten)
			{
				const double G = Staerke(*F, Th, E);
				if (G <= 0) { continue; }
				const double Z = Lokalzeit(*F, Th) - F->T;
				if (std::fabs(Z) > 30) { continue; }
				const FFrontTyp& D = FrontTypen[F->Typ];
				const double K = Rad(F->Kurs), Ho = std::sin(K), Hn = std::cos(K);
				const double Q = -F->V * Z * 3600, L = 160e3, Wb = D.W;
				const double Wurz = std::sqrt(Q * Q + Wb * Wb);
				const double Ex = D.Amp * Min(1.4, F->St) * G * std::exp(-(Wurz - Wb) / L);
				P -= Ex;
				const double Dpq = Ex * 100 / L * Q / Wurz;
				Gx += Dpq * Ho;
				Gy += Dpq * Hn;
			}
			Ug = -Gy / (RHO * FCor);
			Vg = Gx / (RHO * FCor);
		}

		struct FFrontW
		{
			double Ci = 0, Cs = 0, Ast = 0, Ac = 0, Ns = 0, Regen = 0, Glatt = 0, Boe = 0, DT = 0, DTd = 0, Klar = 0, Niesel = 0, Warmsektor = 0, Rang = 0;
			int Typ = -1; double S = 0, StundenBis = 0;        // Typ -1 = keine Lage
		};
		FFrontW FrontWirkung(const FSammlung& Sa, double Th, const FListe& E)
		{
			FFrontW W;
			double* Schichten[5] = { &W.Ci, &W.Cs, &W.Ast, &W.Ac, &W.Ns };
			for (const FFrontE* F : Sa.Fronten)
			{
				const double G = Staerke(*F, Th, E);
				if (G <= 0) { continue; }
				const double Tl = Lokalzeit(*F, Th), S = Tl - F->T;
				if (S < -30 || S > 48) { continue; }
				const FFrontTyp& D = FrontTypen[F->Typ];
				const double St = F->St;
				for (int K = 0; K < 5; ++K)
				{
					const double V = Kurve(S, D.K[K]) * Klemm(.45 + .55 * St, 0, 1.0) * G;
					*Schichten[K] = 1 - (1 - *Schichten[K]) * (1 - V);
				}
				const bool bNass = F->bZwang || Zf({ F->Id, 34 }) > .30;
				W.Ns = Max(W.Ns, Min(1.0, 2.5 * Kurve(S, D.K[FRegen])) * G * (bNass ? 1.0 : .45));
				const double Luecken = F->bZwang ? .35 : 1.0;
				const double Schub = 1 - .2 * Luecken + Luecken * (Rauschen(F->Id, 31, Tl, .9) + .45 * Rauschen(F->Id, 32, Tl, .17));
				const double Nass = bNass ? 1.0 : .08;
				W.Regen += Kurve(S, D.K[FRegen]) * D.RegenMax * std::pow(St, 1.3) * Max(0.0, Schub) * Nass * G;
				W.Glatt += Kurve(S, D.K[FRegen]) * D.RegenMax * std::pow(St, 1.3) * Nass * G;
				W.Boe = Max(W.Boe, Kurve(S, D.K[FBoe]) * 4.5 * St * G);
				if (F->Typ == 0)
				{
					const double A = Weich(S, -1.0, 1.5) * (1 - Weich(S, 9, 22)) * G;
					W.DT += 2.0 * A; W.DTd += 2.5 * A; W.Warmsektor = Max(W.Warmsektor, A);
					W.Niesel = Max(W.Niesel, A * Klemm(Rauschen(F->Id, 33, Tl, 1.6) * .9 - .45, 0, .35));
				}
				else if (F->Typ == 1)
				{
					const double A = Weich(S, -.1, .35) * (1 - Weich(S, 14, 40)) * G;
					W.DT -= 4.0 * Min(1.3, St) * A; W.DTd -= 4.5 * Min(1.3, St) * A;
					W.Klar = Max(W.Klar, Weich(S, 1.0, 3.5) * (1 - Weich(S, 16, 36)) * G);
					const double X = Weich(S, -9, -3) * (1 - Weich(S, -.1, .3)) * G;
					W.Warmsektor = Max(W.Warmsektor, X);
				}
				else
				{
					const double A = Weich(S, -.5, 2.0) * (1 - Weich(S, 12, 30)) * G;
					W.DT -= 1.5 * A; W.DTd -= 1.0 * A;
				}
				const double Rang = Max(Max(Max(S > -6 ? W.Ns : 0, Kurve(S, D.K[FNs])), Kurve(S, D.K[FCs]) * .6), Kurve(S, D.K[FCi]) * .4) * G;
				if (Rang > W.Rang && -D.Vor < S && S < D.Nach)
				{
					W.Rang = Rang; W.Typ = F->Typ; W.S = S; W.StundenBis = F->Raffer == 1.0 ? F->T - Th : F->Anker - Th;
				}
			}
			return W;
		}
		std::string FrontText(const FFrontW& W)
		{
			static const char* const Namen[3] = { "Warmfront", "Kaltfront", "Okklusion" };
			const double S = W.S;
			const char* T = S < -9 ? "Aufzug hoher Schleierwolken" : S < -5 ? "Wolken sinken und verdichten sich" : S < -2 && W.Typ != 1 ? "Regen setzt ein"
				: S < -.3 ? "Wolken türmen sich auf" : S < 1.0 ? "Durchzug" : "zieht ab, Aufklaren";
			return std::string(Namen[W.Typ]) + ": " + T;
		}
		const char* ZellText(int Typ, double M)
		{
			if (Typ == SchauerZelle)
			{
				return M < -12 ? "Schauer: Quellwolke wächst heran" : M < -1 ? "Schauer: Regenvorhang naht" : M < 16 ? "Schauer" : M < 32 ? "Schauer zieht ab" : "Schauer vorbei, Aufklaren";
			}
			if (Typ == Front)
			{
				return M < -90 ? "Frontgewitter: schwülwarm, Druck fällt" : M < -15 ? "Frontgewitter: Aufzug, Amboss, ferner Donner" : M < -1 ? "Frontgewitter: Böenwalze" : M < 4 ? "Frontgewitter: Böenfront"
					: M < 35 ? "Frontgewitter: Höhepunkt" : M < 110 ? "Frontgewitter: Nachregen, Blitze seltener" : "Frontgewitter vorbei: kühl und klar";
			}
			return M < -60 ? "Wärmegewitter: Vorboten, Schwüle, Türme wachsen" : M < -20 ? "Wärmegewitter: Aufzug, Amboss, ferner Donner" : M < -2 ? "Wärmegewitter: Stille vor der Böenfront"
				: M < 5 ? "Wärmegewitter: Böenfront" : M < 30 ? "Wärmegewitter: Höhepunkt" : M < 75 ? "Wärmegewitter: Abzug, Regen und Blitze lassen nach" : "Wärmegewitter vorbei: Abkühlung, Dunst, Aufklaren";
		}

		struct FZellW
		{
			double Turm = 0, Amboss = 0, Cb = 0, Regen = 0, Tropfen = 0, Boe = 0, AusO = 0, AusN = 0, Stille = 0, DT = 0, Druck = 0, Blitz = 0, Dunkel = 0, Rang = 0, Hagel = 0, Schwuel = 0, DunstDanach = 0;
			const char* Lage = nullptr; double MinutenBis = 0;
			std::vector<FZelle> Zellen; std::vector<FVorhang> Vorhaenge;
		};
		FZellW ZellWirkung(const FSammlung& Sa, double Th, const FListe& E)
		{
			static const double SchwuelP[][2] = { { -330, 0 }, { -200, .6 }, { -30, 1 }, { 0, .8 }, { 8, 0 } };
			static const FKurve SchwuelK = { SchwuelP, 5 };
			FZellW W;
			for (const FZellE* C : Sa.Zellen)
			{
				const FZellTyp& Zt = ZellTypen[C->Typ];
				const double M = (Lokalzeit(*C, Th) - C->T) * 60;
				if (M < -Zt.Vor || M > Zt.Nach) { continue; }
				const double G = Staerke(*C, Th, E);
				if (G <= 0) { continue; }
				const FKurve* L = Zt.K;
				const double St = C->St, Dmin = std::fabs(C->Dmin);
				const auto Nah = [Dmin](double R) { const double Q = Dmin / R; return std::exp(-(Q * Q)); };
				const double NahR = Nah(Zt.Rr), NahW = Nah(Zt.Rw), NahS = Nah(Zt.Rs);
				// Lage der Zelle
				const double Kw = Rad(C->Aus + 180), Ho = std::sin(Kw), Hn = std::cos(Kw), Weg = C->V * M / 60;
				const double Px = Ho * Weg - Hn * C->Dmin, Py = Hn * Weg + Ho * C->Dmin;
				const double Dist = Hypot(Px, Py), Peil = Rest(Grad(std::atan2(Px, Py)), 360);
				const double Zug = Klemm(St, 0, 1.0);
				const bool bSchauer = C->Typ == SchauerZelle;
				const double Turm = Kurve(M, L[KTurm]) * Zug * (.45 + .55 * NahS) * G;
				const double Amb = Kurve(M, L[KAmboss]) * Zug * NahS * G * (bSchauer ? .5 : 1);
				const double Cb = Kurve(M, L[KCb]) * Nah(Zt.Rr * 1.7) * G;
				const double Regen = Kurve(M, L[KRegen]) * C->RegenMax * NahR * G;
				const double Boe = Kurve(M, L[KBoe]) * C->BoeMax * NahW * G;
				const double Stille = Kurve(M, L[KStille]) * NahW * G;
				W.Turm = Max(W.Turm, Turm);
				W.Amboss = 1 - (1 - W.Amboss) * (1 - Amb);
				W.Cb = 1 - (1 - W.Cb) * (1 - Cb);
				W.Regen += Regen;
				if (Regen > .01) { W.Tropfen = Max(W.Tropfen, Max(.9 * std::pow(Regen, .21), M < 0 && !bSchauer ? 3.5 : 0)); }
				if (Boe > W.Boe) { W.Boe = Boe; }
				const double Pr = Rad(C->Aus + 40 * Klemm(C->Dmin / Zt.Rw, -1, 1));
				W.AusO += -std::sin(Pr) * Boe * .5;
				W.AusN += -std::cos(Pr) * Boe * .5;
				W.Stille = Max(W.Stille, Stille);
				W.DT += Kurve(M, L[KKalt]) * C->DT * NahW * G;
				W.Druck += Kurve(M, L[KDruck]) * 1.8 * St * NahW * G;
				const double Rate = Kurve(M, L[KBlitz]) * C->BlitzMax * G;
				W.Blitz += Rate;
				W.Dunkel = Max(W.Dunkel, Max(Cb, Amb * .55));
				if (C->Typ == Waerme) { W.Schwuel = Max(W.Schwuel, Kurve(M, SchwuelK) * NahS * G); }
				if (!bSchauer && C->bHagel) { W.Hagel = Max(W.Hagel, NahR * G * Weich(M, 2, 4) * (1 - Weich(M, 11, 14))); }
				W.DunstDanach = Max(W.DunstDanach, NahR * G * Weich(M, 20, 60) * (1 - Weich(M, 120, Zt.Nach)));
				if (Rate > 0 || Regen > .01 || Cb + Turm > .2) { W.Zellen.push_back({ C->Typ, M, Dist, Peil, Rate, St * G, C->Id }); }
				const double Aktiv = C->RegenMax * G * Max(Kurve(M > -25 && M < 25 ? 0 : M - std::copysign(25.0, M), L[KCb]) - .15, 0);
				if (Aktiv > .5 && 1.0 < Dist && Dist < 40) { W.Vorhaenge.push_back({ Peil, Dist, C->Typ != Front ? Zt.Rr * 2 : 40, Aktiv }); }
				const double Rang = Max(Max(Max(Cb, Amb * .6), Turm * .3), Min(1, Regen / 3)) * (bSchauer ? .7 : 1);
				if (Rang > W.Rang && Rang > .08)
				{
					W.Rang = Rang; W.Lage = ZellText(C->Typ, M); W.MinutenBis = C->Raffer == 1.0 ? -M : (C->Anker - Th) * 60;
				}
			}
			return W;
		}

		// -------------------------------------------------------------------------------------------------------------
		// Böen

		struct FFrequenz { double F, Df; };
		template <int N> struct FBand
		{
			FFrequenz F[N];
			FBand(double F1, double F2)
			{
				const double Q = std::pow(F2 / F1, 1.0 / N);
				for (int I = 0; I < N; ++I) { F[I] = { F1 * std::pow(Q, I + .5), F1 * std::pow(Q, I + 1) - F1 * std::pow(Q, I) }; }
			}
		};
		const FBand<40>& Schnell() { static const FBand<40> B(1 / 600.0, 1.0); return B; }
		const FBand<14>& Langsame() { static const FBand<14> B(1 / 3600.0, 1 / 150.0); return B; }
		struct FPhasen
		{
			double P[4][40][3];
			explicit FPhasen(int64_t Saat)
			{
				for (int K = 0; K < 4; ++K)
				{
					for (int I = 0; I < 40; ++I)
					{
						P[K][I][0] = Zf({ Saat, 800 + K, I }) * 2 * Pi;
						P[K][I][1] = Gleich(-2, 2, { Saat, 830 + K, I });
						P[K][I][2] = Zf({ Saat, 860 + K, I });
					}
				}
			}
		};
		/** Summe aus Kosinuswellen; Amplitude aus dem Kaimal-Spektrum S(f) = 4 L/U / (1 + 6 f L/U)^(5/3), Varianz 1 */
		double Synthese(const FPhasen& Ph, int Kanal, const FFrequenz* Freq, int N, double T, double U, double L, double Quer)
		{
			const double Tl = L / Max(U, .5);
			double S = 0.0, Var = 0.0;
			for (int I = 0; I < N; ++I)
			{
				const double F = Freq[I].F, Df = Freq[I].Df;
				const double* P = Ph.P[Kanal][I];
				const double A2 = 4 * Tl / std::pow(1 + 6 * F * Tl, 5.0 / 3.0) * Df;
				const double Jitter = 1 + (P[2] - .5) * Df / F;
				S += std::sqrt(2 * A2) * std::cos(2 * Pi * F * Jitter * T + P[0] + 2 * Pi * F * P[1] * Quer);
				Var += A2;
			}
			return S / std::sqrt(Max(Var, 1e-9));
		}
		/** Böenstöße: in 1 bis 4 s da, in 4 bis 12 s abklingend (in Vielfachen von sigma) */
		double Stoesse(int64_t Saat, double T, double Quer)
		{
			double S = 0.0;
			const int64_t Zelle = Boden(T / 23.0), Band = Boden(Quer / 8.0);
			for (int64_t Z = Zelle - 2; Z <= Zelle; ++Z)
			{
				if (Zf({ Saat, 880, Z, Band }) > .55) { continue; }
				const double T0 = static_cast<double>(Z) * 23.0 + Gleich(0, 23, { Saat, 881, Z, Band }), Tau = T - T0;
				if (Tau <= 0) { continue; }
				const double Auf = Gleich(1.0, 4.0, { Saat, 882, Z, Band }), Ab = Gleich(4.0, 12.0, { Saat, 883, Z, Band });
				const double Form = Tau < Auf ? Weich(Tau, 0, Auf) : std::exp(-(Tau - Auf) / Ab);
				S += Gleich(.5, 1.6, { Saat, 884, Z, Band }) * Form;
			}
			return S - .22;
		}

		// -------------------------------------------------------------------------------------------------------------
		// Namen der Wettertabelle

		enum EZustand { ZGewittersturm, ZGewitter, ZOrkan, ZSturm, ZMorgennebel, ZDichterNebel, ZStarkregen, ZNiesel, ZSchauer, ZLandregen, ZNachRegen, ZWindig, ZTiefeWolken, ZBedeckt, ZStarkBewoelkt,
			ZAbendVideo, ZWechselnd, ZLeichtBewoelkt, ZDunstig, ZGluehend, ZHeiter, ZKlar };
		const char* const ZustandNamen[] = { "gewittersturm", "gewitter", "orkan", "sturm", "morgennebel", "dichter_nebel", "starkregen", "niesel", "schauer", "landregen", "nach_regen", "windig", "tiefe_wolken", "bedeckt",
			"stark_bewoelkt", "abend_video", "wechselnd", "leicht_bewoelkt", "dunstig", "gluehender_abend", "heiter", "klar" };

		int NaechsterZustand(const FLangsam& L, double W)
		{
			const double R = L.RegenMmh, N = L.Nebel;
			if (L.BlitzJeMin > .3 && (W > 8 || R > 1)) { return L.Boe > 15 ? ZGewittersturm : ZGewitter; }
			if (W > 22 || L.Boe > 32) { return ZOrkan; }
			if (W > 10.5 || L.Boe > 18) { return ZSturm; }
			if (L.Sicht < 500 || N > .7) { return L.Stunde < 9 ? ZMorgennebel : ZDichterNebel; }
			if (R > 15) { return ZStarkregen; }
			if (R > .05)
			{
				if (L.Niederschlag == Niesel || R < .4) { return ZNiesel; }
				return L.Niederschlag == Schauer || L.Niederschlag == Gewitterregen || L.Niederschlag == Hagel ? ZSchauer : ZLandregen;
			}
			if (L.DunstNachRegen > .3 || N > .2) { return ZNachRegen; }
			if (W > 6.0) { return ZWindig; }
			if (L.St > .5) { return ZTiefeWolken; }
			if (L.Deckung > .85) { return ZBedeckt; }
			if (L.Deckung > .65) { return ZStarkBewoelkt; }
			if (L.Bank > .5) { return ZAbendVideo; }
			if (L.Deckung > .48) { return ZWechselnd; }
			if (L.Deckung > .34) { return ZLeichtBewoelkt; }
			if (L.Sicht < 12000) { return ZDunstig; }
			if (0 < L.SonneHoehe && L.SonneHoehe < 8 && L.Stunde > 15 && L.Ci + L.Ac > .35) { return ZGluehend; }
			return L.Himmel > .18 ? ZHeiter : ZKlar;
		}

		uint32_t VorzeichenAus(const FLangsam& L, double Tendenz)
		{
			uint32_t V = 0;
			if (L.Cs > .45 && L.RegenMmh < .05) { V |= VHalo; }
			if (L.Ast > .5 && L.RegenMmh < .05) { V |= VMilchglas; }
			if (L.Schwuel > .4) { V |= VSchwuele; }
			if (L.Schwuel > .2 && L.Stunde < 11) { V |= VTuermchen; }
			if (L.Tuerme > .6 && L.BlitzJeMin < .05 && L.Schwuel > .2) { V |= VQuelltuerme; }
			if (Tendenz < -1.6) { V |= VDruckFaellt; }
			if (Tendenz > 1.6) { V |= VDruckSteigt; }
			if (L.BlitzJeMin > .05) { V |= L.Cb > .5 ? VGewitterNah : VDonnerFern; }
			if (L.Nebel > .1 && L.Stunde < 6) { V |= VNebel; }
			return V;
		}
	}

	// ---------------------------------------------------------------------------------------------------------------------
	// Namen und Eingriffe

	int SzenarioAnzahl() { return SzenarienAnzahl; }
	const char* SzenarioName(int N) { return N >= 0 && N < SzenarienAnzahl ? Szenarien[N].Name : ""; }
	int SzenarioNummer(const char* Name)
	{
		for (int I = 0; I < SzenarienAnzahl; ++I) { if (std::strcmp(Szenarien[I].Name, Name) == 0) { return I; } }
		return -1;
	}
	double SzenarioAufbau(int N) { return N >= 0 && N < SzenarienAnzahl ? Szenarien[N].Aufbau : 0.0; }
	double SzenarioHalten(int N) { return N >= 0 && N < SzenarienAnzahl ? Szenarien[N].Halten : 0.0; }
	const char* ZustandName(int Z) { return Z >= 0 && Z <= ZKlar ? ZustandNamen[Z] : ""; }
	const char* ArtName(int Art)
	{
		static const char* const Namen[] = { "kein", "Niesel", "Regen", "Gewitterregen", "Schauer", "Regen mit Hagel", "Schnee" };
		return Art >= 0 && Art <= Schnee ? Namen[Art] : "";
	}
	FEingriff Erzwinge(int Szenario, double Ab, double Dauer, double Raffer, int Nummer)
	{
		FEingriff E;
		if (Szenario < 0 || Szenario >= SzenarienAnzahl) { return E; }
		E.Szenario = Szenario; E.Ab = Ab; E.Raffer = Max(.1, Raffer); E.Nummer = Nummer;
		E.Dauer = Dauer >= 0 ? Dauer : Szenarien[Szenario].Halten * 3600 / E.Raffer;
		return E;
	}
	FZeiten Zeiten(const FEingriff& E)
	{
		const FSzenario& Sz = Szenarien[E.Szenario];
		const double Z = E.Raffer;
		FZeiten A;
		A.Ab = E.Ab / 3600;
		A.Hoch = A.Ab + (Sz.Aufbau - KERN_VOR) / Z + KERN_VOR / Min(Z, KERN_RAFFER);
		A.Ende = A.Hoch + E.Dauer / 3600;
		A.Aus = A.Ende + Sz.Abkling / Z;
		return A;
	}

	double SonnenHoehe(double Th)
	{
		double Dek, Mittag;
		Sonnenwerte(Jahrestag(Th), Dek, Mittag);
		const double Hw = Rad(15 * (Ortsstunde(Th) - Mittag)), B = Rad(BREITE);
		return Grad(std::asin(std::sin(B) * std::sin(Dek) + std::cos(B) * std::cos(Dek) * std::cos(Hw)));
	}
	double SonnenAzimut(double Th)
	{
		double Dek, Mittag;
		Sonnenwerte(Jahrestag(Th), Dek, Mittag);
		const double Hw = Rad(15 * (Ortsstunde(Th) - Mittag)), B = Rad(BREITE);
		return Rest(Grad(std::atan2(-std::sin(Hw) * std::cos(Dek), std::sin(Dek) * std::cos(B) - std::cos(Dek) * std::cos(Hw) * std::sin(B))), 360);
	}
	double Abschattung(double Abstand, double Baumhoehe)
	{
		const double X = Max(0.0, Abstand) / (8.0 * Baumhoehe);
		return 1.0 - .6 * std::exp(-std::pow(X, 1.3));
	}

	// ---------------------------------------------------------------------------------------------------------------------
	// Zwischenspeicher

	struct FModellDaten
	{
		explicit FModellDaten(int64_t S) : Saat(S) {}
		int64_t Saat;
		std::vector<FRegime> Kette;
		std::vector<std::unique_ptr<FSysteme>> Systeme;        // je Nummer der Lage
		std::vector<std::pair<FEingriff, std::unique_ptr<FSysteme>>> Gezwungen;
		FListe NassEingriffe;
		struct FNassWert { double Regen, Licht, Wind, Hoehe; };
		std::unordered_map<int64_t, FNassWert> NassWerte;

		void Verlaengere(double BisH)
		{
			while (Kette.empty() || Kette.back().Bis <= BisH)
			{
				const int64_t N = static_cast<int64_t>(Kette.size());
				const double Von = N == 0 ? -4600.0 : Kette.back().Bis;
				const FSaison Sai = Saison(Jahrestag(Von));
				const double Wuerfel = Zf({ Saat, 100, N });
				int Typ;
				if (N == 0) { Typ = Wuerfel < .4 ? Hoch : Wuerfel < .4 + .45 ? West : Flach; }
				else
				{
					const FLageTafel& V = LagenTafel[Kette.back().Typ];
					double P[4];
					FSumme Su;
					for (int I = 0; I < V.FolgeN; ++I) { P[I] = V.Folge[I].P * Sai.V[SHoch + V.Folge[I].Lage]; Su.Dazu(P[I]); }
					Typ = V.Folge[V.FolgeN - 1].Lage;
					double S = 0.0;
					for (int I = 0; I < V.FolgeN; ++I) { S += P[I] / Su.Wert(); if (Wuerfel < S) { Typ = V.Folge[I].Lage; break; } }
				}
				const FLageTafel& D = LagenTafel[Typ];
				const double Dauer = Gleich(D.DauerA, D.DauerB, { Saat, 101, N });
				double Richtung = D.Richt[D.RichtN - 1][0], S = 0.0;
				const double R = Zf({ Saat, 102, N });
				for (int I = 0; I < D.RichtN; ++I) { S += D.Richt[I][1]; if (R < S) { Richtung = D.Richt[I][0]; break; } }
				Richtung = Richtung + Gleich(-20, 20, { Saat, 103, N });
				const double U = Gleich(D.VgA, D.VgB, { Saat, 104, N }) * Sai.V[SVg];
				FRegime G;
				G.Nr = static_cast<int>(N); G.Typ = Typ; G.Von = Von; G.Bis = Von + Dauer;
				double* W = G.H.W;
				W[HP] = D.P + 3.0 * Normal({ Saat, 105, N });
				W[HVgO] = -U * std::sin(Rad(Richtung)); W[HVgN] = -U * std::cos(Rad(Richtung));
				W[HT] = D.T + 1.2 * Normal({ Saat, 106, N }); W[HTd] = D.Td + .9 * Normal({ Saat, 107, N });
				W[HCu] = Klemm(D.Cu * Gleich(.35, 1.5, { Saat, 108, N }) * Sai.V[SCu], 0, .85);
				W[HSc] = Klemm(D.Sc * Gleich(.3, 1.6, { Saat, 109, N }), 0, .9);
				W[HCi] = Klemm(D.Ci * Gleich(0, 2.0, { Saat, 110, N }), 0, .85);
				W[HAc] = Klemm(D.Ac * Gleich(0, 2.0, { Saat, 111, N }), 0, .7);
				W[HDunst] = D.Dunst; W[HAmp] = D.Amp * Sai.V[SAmp];
				Kette.push_back(G);
			}
		}
		int Index(double Th) const
		{
			int Lo = 0, Hi = static_cast<int>(Kette.size()) - 1;
			while (Lo < Hi) { const int M = (Lo + Hi) / 2; if (Kette[M].Bis <= Th) { Lo = M + 1; } else { Hi = M; } }
			return Lo;
		}
		static FLagenwerte Werte(const FRegime& R, double Th)
		{
			FLagenwerte H = R.H;
			if (R.Typ == Hoch)                                  // alterndes Hoch: wärmer, schwüler, dunstiger
			{
				const double Alter = Klemm((Th - R.Von) / 24, 0, 6);
				H.W[HT] += Min(2.2, .5 * Alter) - .6;
				H.W[HTd] += Min(1.8, .35 * Alter);
				H.W[HDunst] = Min(.8, H.W[HDunst] + .08 * Alter);
			}
			return H;
		}
		FLagenwerte Hintergrund(double Th, int& I)
		{
			Verlaengere(Th + 96);
			I = Index(Th);
			const FRegime& R = Kette[I];
			FLagenwerte H = Werte(R, Th);
			if (I > 0 && Th - R.Von < 7)
			{
				const double A = Weich(Th, R.Von - 7, R.Von + 7);
				const FLagenwerte V = Werte(Kette[I - 1], Th);
				for (int K = 0; K < HAnzahl; ++K) { H.W[K] = Mix(V.W[K], H.W[K], A); }
			}
			else if (R.Bis - Th < 7)
			{
				const double A = Weich(Th, R.Bis - 7, R.Bis + 7);
				const FLagenwerte V = Werte(Kette[I + 1], Th);
				for (int K = 0; K < HAnzahl; ++K) { H.W[K] = Mix(H.W[K], V.W[K], A); }
			}
			return H;
		}

		const FSysteme& HoleSysteme(int Nr)
		{
			if (static_cast<size_t>(Nr) >= Systeme.size()) { Systeme.resize(static_cast<size_t>(Nr) + 1); }
			if (!Systeme[Nr]) { Systeme[Nr] = BaueSysteme(Nr); }
			return *Systeme[Nr];
		}
		std::unique_ptr<FSysteme> BaueSysteme(int Nr) const
		{
			auto Aus = std::make_unique<FSysteme>();
			const FRegime& R = Kette[Nr];
			const int Typ = R.Typ;
			const double S = R.Von, E = R.Bis;
			const FSaison Sai = Saison(Jahrestag(S));
			const int64_t Sa = Saat, N = Nr;
			const auto Gid = [Sa, N](int64_t K, int64_t A) { return static_cast<int64_t>(Hash({ Sa, N, K, A }) & 0x7FFFFFFFu); };
			const auto Zelle = [&](int Art, double T, double St, double Dmin, int64_t K)
			{
				const double AusR = Art != SchauerZelle || Typ != Trog ? Gleich(190, 260, { Sa, N, K, 12 }) : Gleich(260, 340, { Sa, N, K, 12 });
				const double V = Art == Waerme ? Gleich(18, 34, { Sa, N, K, 13 }) : Art == Front ? Gleich(35, 55, { Sa, N, K, 13 }) : Gleich(20, 45, { Sa, N, K, 13 });
				Aus->Zellen.push_back(MacheZelle(Art, T, St, Dmin, V, AusR, Gid(K, 14), Zf({ Sa, N, K, 15 }) < .12));
			};
			if (Typ == West)
			{
				double T = S + 20 * Zf({ Sa, 201, N });
				int64_t K = 0;
				while (T < E)
				{
					const bool bSturm = Zf({ Sa, 202, N, K }) < Sai.V[SSturm];
					const double Tiefe = bSturm ? Gleich(20, 28, { Sa, 203, N, K }) : Klemm(9.5 + 3.5 * Normal({ Sa, 203, N, K }), 4, 16);
					const bool bSued = Zf({ Sa, 204, N, K }) < .12;
					const double Y0 = bSued ? -Gleich(200, 500, { Sa, 205, N, K }) : bSturm ? Gleich(230, 480, { Sa, 205, N, K }) : Gleich(250, 750, { Sa, 205, N, K });
					const double Kurs = 90 + Gleich(-25, 25, { Sa, 206, N, K });
					FTief Ti;
					Ti.T = T; Ti.D = Tiefe; Ti.V = Gleich(8, 13, { Sa, 207, N, K }); Ti.R = Gleich(430, 750, { Sa, 208, N, K }); Ti.Y0 = Y0; Ti.Kurs = Kurs; Ti.Beginn = T - 36;
					Aus->Tiefs.push_back(Ti);
					const double St = Klemm(Tiefe / 12, .5, 1.7) * Gleich(.6, 1.25, { Sa, 209, N, K });
					if (bSued || Zf({ Sa, 210, N, K }) < .35) { Aus->Fronten.push_back(MacheFront(2, T + Gleich(-2, 2, { Sa, 211, N, K }), St, Kurs, 0, Gid(K, 1))); }
					else
					{
						const double Tw = T - Gleich(6, 11, { Sa, 212, N, K }), Tk = T + Gleich(1, 7, { Sa, 213, N, K });
						Aus->Fronten.push_back(MacheFront(0, Tw, St, Kurs - 35, 0, Gid(K, 2)));
						Aus->Fronten.push_back(MacheFront(1, Tk, St, Kurs - 5, Gleich(9, 15, { Sa, 214, N, K }), Gid(K, 3)));
						if (Zf({ Sa, 215, N, K }) < .42 * Sai.V[SGewitter]) { Zelle(Front, Tk, Gleich(.55, 1.1, { Sa, 216, N, K }), Gleich(-4, 4, { Sa, 217, N, K }), 300 + K); }
						const int Zahl = Poisson(1.5 * Sai.V[SKonvektion], { Sa, 218, N, K });
						for (int64_t J = 0; J < Zahl; ++J)
						{
							double Tz = Tk + Gleich(3, 28, { Sa, 219, N, K, J });
							const double St24 = Rest(Tz, 24);
							if (!(8.5 <= St24 && St24 <= 20.5)) { Tz = std::floor(Tz / 24) * 24 + Gleich(10, 19, { Sa, 220, N, K, J }); }
							if (Tz > Tk + 2.5) { Zelle(SchauerZelle, Tz, Gleich(.5, 1.2, { Sa, 221, N, K, J }), 4.5 * Normal({ Sa, 222, N, K, J }), 400 + K * 20 + J); }
						}
					}
					T += Gleich(46, 100, { Sa, 223, N, K });
					++K;
				}
			}
			else if (Typ == Trog)
			{
				FTief Ti;
				Ti.T = (S + E) / 2; Ti.D = Gleich(4, 9, { Sa, 231, N }); Ti.R = Gleich(350, 600, { Sa, 232, N }); Ti.V = Gleich(6, 10, { Sa, 233, N }); Ti.Y0 = Gleich(150, 550, { Sa, 234, N }); Ti.Kurs = 110; Ti.Beginn = (S + E) / 2 - 36;
				Aus->Tiefs.push_back(Ti);
			}
			for (int64_t Tag = Boden(S / 24); Tag <= Boden(E / 24); ++Tag)
			{
				const double Tag24 = static_cast<double>(Tag * 24);
				const auto Stunde = [&](double A, double B, int64_t J) { return Tag24 + Gleich(A, B, { Sa, 240, Tag, J }); };
				if (Typ == Trog)
				{
					const int Zahl = Poisson(1.7 * Sai.V[SKonvektion], { Sa, 241, N, Tag });
					for (int64_t J = 0; J < Zahl; ++J)
					{
						const double Tz = Stunde(9.5, 20, J);
						if (!(S <= Tz && Tz < E)) { continue; }
						if (Zf({ Sa, 242, N, Tag, J }) < .14 * Sai.V[SGewitter]) { Zelle(Waerme, Tz, Gleich(.3, .65, { Sa, 243, N, Tag, J }), 7 * Normal({ Sa, 244, N, Tag, J }), Tag * 50 + J); }
						else { Zelle(SchauerZelle, Tz, Gleich(.5, 1.2, { Sa, 243, N, Tag, J }), 4.5 * Normal({ Sa, 244, N, Tag, J }), Tag * 50 + J); }
					}
				}
				else if (Typ == Flach)
				{
					if (Zf({ Sa, 251, N, Tag }) < .78 * Sai.V[SGewitter])
					{
						const int Zahl = 1 + (Zf({ Sa, 252, N, Tag }) < .45 ? 1 : 0);
						for (int64_t J = 0; J < Zahl; ++J)
						{
							const double Tz = Stunde(12.8, 19, J) + static_cast<double>(J) * 1.7;
							if (S + 3 <= Tz && Tz < E) { Zelle(Waerme, Tz, Gleich(.45, 1.15, { Sa, 253, N, Tag, J }), 8.5 * Normal({ Sa, 254, N, Tag, J }), Tag * 50 + J); }
						}
					}
					else if (Zf({ Sa, 255, N, Tag }) < .5)
					{
						const double Tz = Stunde(12, 20, 9);
						if (S <= Tz && Tz < E) { Zelle(SchauerZelle, Tz, Gleich(.6, 1.2, { Sa, 256, N, Tag }), 4 * Normal({ Sa, 257, N, Tag }), Tag * 50 + 9); }
					}
				}
				else if (Typ == Hoch)
				{
					const double Tz = Stunde(13.5, 18.5, 0);
					if (S + 48 <= Tz && Tz < E && Zf({ Sa, 261, N, Tag }) < .08 * Sai.V[SGewitter]) { Zelle(Waerme, Tz, Gleich(.4, .9, { Sa, 262, N, Tag }), 8 * Normal({ Sa, 263, N, Tag }), Tag * 50); }
				}
				double Sr, Su;
				AufUnter(Jahrestag(Tag24 + 12), Sr, Su);
				const double Tsr = Tag24 + Sr;
				if (S <= Tsr && Tsr < E && Zf({ Sa, 270, Tag }) < LagenTafel[Typ].Nebel * Sai.V[SNebel])
				{
					FNebelE Ne;
					Ne.T = Tsr; Ne.F = Gleich(.55, 1.0, { Sa, 271, Tag }); Ne.Beginn = Tsr - 6.5;
					Aus->Nebel.push_back(Ne);
				}
			}
			return Aus;
		}

		const FSysteme& HoleGezwungen(const FEingriff& E)
		{
			for (const auto& P : Gezwungen) { if (P.first == E) { return *P.second; } }
			auto Aus = std::make_unique<FSysteme>();
			const FSzenario& Sz = Szenarien[E.Szenario];
			const FZeiten Zt = Zeiten(E);
			const double Z = E.Raffer;
			const auto Merke = [&E, Z](FEreignis& Ev) { Ev.Raffer = Z; Ev.bZwang = true; Ev.E = E; Ev.Anker = Ev.T; };
			for (int I = 0; I < Sz.N; ++I)
			{
				const FEreignisTafel& Ev = Sz.E[I];
				const int64_t Gid = static_cast<int64_t>(Hash({ Saat, 5555, E.Nummer, static_cast<int64_t>(E.Ab), I }) & 0x7FFFFFFFu);
				if (Ev.Art == 0)
				{
					FFrontE F = MacheFront(Ev.Typ, Zt.Hoch + Ev.Versatz / Z, Ev.St, 90, 0, Gid);
					Merke(F);
					Aus->Fronten.push_back(F);
				}
				else if (Ev.Art == 1)
				{
					static constexpr double Tempo[3] = { 25, 45, 30 };
					static constexpr double Werte[3][4] = { { 42, 11, 7, 5 }, { 36, 10, 3, 7 }, { 7, 4, 2, 0 } };
					FZellE C = MacheZelle(Ev.Typ, Zt.Hoch + Ev.Versatz / Z, Ev.St, Ev.Dmin, Tempo[Ev.Typ], 225 + 30 * (Zf({ Gid, 5 }) - .5), Gid, false);
					const double* W = Werte[Ev.Typ];
					C.RegenMax = W[0] * Ev.St; C.BoeMax = W[1] * Ev.St; C.DT = W[2] * Ev.St; C.BlitzMax = W[3] * Ev.St;
					if (Ev.Zusatz > 0) { C.RegenMax *= Ev.Regen; }
					if (Ev.Zusatz > 1) { C.BlitzMax *= Ev.Blitz; }
					Merke(C);
					Aus->Zellen.push_back(C);
				}
				else
				{
					FTief T;
					T.T = Zt.Hoch + Ev.Versatz / Z; T.D = Ev.St; T.R = Ev.Regen; T.V = 11.0; T.Y0 = Ev.Dmin; T.Kurs = 85; T.Beginn = Zt.Ab;
					Merke(T);
					Aus->Tiefs.push_back(T);
				}
			}
			if (Sz.Nebel != 0.0)
			{
				FNebelE Ne;
				Ne.T = Zt.Hoch; Ne.F = Sz.Nebel; Ne.Beginn = Zt.Ab; Ne.bFest = true;
				Merke(Ne);
				Aus->Nebel.push_back(Ne);
			}
			Gezwungen.emplace_back(E, std::move(Aus));
			return *Gezwungen.back().second;
		}

		FSammlung Sammle(double Th, const FListe& E)
		{
			Verlaengere(Th + 96);
			const int I = Index(Th);
			while (static_cast<int>(Kette.size()) <= I + 2) { Verlaengere(Kette.back().Bis + 1); }
			FSammlung S;
			const auto Dazu = [&S](const FSysteme& Sy)
			{
				for (const FTief& X : Sy.Tiefs) { S.Tiefs.push_back(&X); }
				for (const FFrontE& X : Sy.Fronten) { S.Fronten.push_back(&X); }
				for (const FZellE& X : Sy.Zellen) { S.Zellen.push_back(&X); }
				for (const FNebelE& X : Sy.Nebel) { S.Nebel.push_back(&X); }
			};
			for (int N = I > 3 ? I - 3 : 0; N < I + 3; ++N) { Dazu(HoleSysteme(N)); }
			for (const FEingriff& X : E) { Dazu(HoleGezwungen(X)); }
			return S;
		}

		FLangsam Langsam(double Th, const FListe& Eingriffe);
	};

	// ---------------------------------------------------------------------------------------------------------------------
	// Langsame Größen

	FLangsam FModellDaten::Langsam(double Th, const FListe& Eingriffe)
	{
		if (Gezwungen.size() > 96) { Gezwungen.clear(); }
		int Ri;
		FLagenwerte H = Hintergrund(Th, Ri);
		const FRegime Reg = Kette[Ri];
		double* Hg = H.W;
		const int Doy = Jahrestag(Th);
		const FSaison Sai = Saison(Doy);
		double ZTiefSt = 0.0, ZNieselreg = 0.0, ZBank = 0.0, ZG = 0.0, ZWindFaktor = 1.0;
		int ZName = -1;
		for (const FEingriff& E : Eingriffe)
		{
			const double G = Gewicht(E, Th);
			if (G <= 0) { continue; }
			const FSzenario& Sz = Szenarien[E.Szenario];
			for (int K = 0; K < HAnzahl; ++K) { Hg[K] = Mix(Hg[K], Sz.Hg[K], G * (K == HP ? .45 : 1.0)); }
			ZTiefSt = Mix(ZTiefSt, Sz.TiefSt, G); ZNieselreg = Mix(ZNieselreg, Sz.Niesel, G); ZBank = Mix(ZBank, Sz.Bank, G); ZWindFaktor = Mix(ZWindFaktor, Sz.WindFaktor, G);
			if (G > ZG) { ZG = G; ZName = E.Szenario; }
		}
		const FSammlung Sa = Sammle(Th, Eingriffe);
		const FFrontW Fw = FrontWirkung(Sa, Th, Eingriffe);
		FZellW Zw = ZellWirkung(Sa, Th, Eingriffe);
		const double Stunde = Ortsstunde(Th), Hs = SonnenHoehe(Th);
		double Sr, Su;
		AufUnter(Doy, Sr, Su);

		// ----- Druck und geostrophischer Wind
		double Dp, Ug, Vgn;
		Druckfeld(Sa, Th, Eingriffe, Dp, Ug, Vgn);
		Ug += Hg[HVgO]; Vgn += Hg[HVgN];
		const double Druck = (Hg[HP] + Dp + 2.2 * Rauschen(Saat, 1, Th, 26) + .7 * Rauschen(Saat, 2, Th, 7)
			+ .35 * std::cos(4 * Pi * (Stunde - 11) / 24) + Zw.Druck);
		const double Geo = Hypot(Ug, Vgn);

		// ----- Wolken
		const double Klar = Fw.Klar;
		if (Reg.Typ == Hoch)                                   // an manchen Hochdrucktagen ist der Himmel ganz wolkenfrei
		{
			double Frei = 0.0;
			const int64_t TagNr = Boden((Th - 3) / 24);
			for (int64_t D = TagNr - 1; D <= TagNr + 1; ++D)
			{
				const double D24 = static_cast<double>(D * 24);
				if (Zf({ Saat, 290, D }) < .30) { Frei = Max(Frei, Weich(Th, D24 + 0, D24 + 5) * (1 - Weich(Th, D24 + 24, D24 + 29))); }
			}
			Frei *= Weich(Th, Reg.Von + 6, Reg.Von + 14) * (1 - Weich(Th, Reg.Bis - 14, Reg.Bis - 6)) * (1 - ZG);
			Hg[HCu] = Hg[HCu] * (1 - .93 * Frei); Hg[HSc] = Hg[HSc] * (1 - .95 * Frei); Hg[HCi] = Hg[HCi] * (1 - .9 * Frei); Hg[HAc] = Hg[HAc] * (1 - .95 * Frei);
		}
		double Ci = 1 - (1 - Hg[HCi] * Klemm(.6 + .8 * Rauschen(Saat, 3, Th, 9), 0, 1.3)) * (1 - Fw.Ci);
		const double Cs = 1 - (1 - Fw.Cs) * (1 - Zw.Amboss * .85);
		const double Ast = Fw.Ast;
		const double Ac = 1 - (1 - Hg[HAc] * Klemm(.85 + .7 * Rauschen(Saat, 4, Th, 9), 0, 1.4)) * (1 - Fw.Ac);
		const double Ns = Fw.Ns;
		double Sc = Hg[HSc] * Klemm(.75 + .75 * Rauschen(Saat, 5, Th, 6) + .35 * Rauschen(Saat, 6, Th, 1.7), 0, 1.5);
		Sc = 1 - (1 - Klemm(Sc, 0, 1) * (1 - .65 * Klar)) * (1 - .8 * Fw.Warmsektor * Klemm(.75 + Rauschen(Saat, 7, Th, 3), 0, 1));
		if (ZG > 0 && ZName >= 0)
		{
			const double* Ziel = Szenarien[ZName].Hg;
			Sc = Mix(Sc, Ziel[HSc], ZG);
			Ci = Mix(Ci, Max(Ziel[HCi], Fw.Ci), ZG);
		}
		const double Cb = Zw.Cb;
		const double CuT = Kurve(Stunde - (Sr - 4.0) * .25, CuTag);
		double Cu = Hg[HCu] * CuT * Klemm(1 + (.45 * Rauschen(Saat, 8, Th, 2.3) + .25 * Rauschen(Saat, 9, Th, .6)) * (1 - .7 * ZG), .2, 1.7);
		Cu += .25 * Hg[HCu] * (1 - CuT) * Klemm(Rauschen(Saat, 10, Th, 4), 0, 1);
		Cu = Klemm(Cu, 0, .9) * (1 - .85 * Max(Ns, Cb)) * (1 - .45 * Cs) * (1 - .3 * Sc);
		Cu = Max(Cu, .6 * Zw.Turm * (1 - .8 * Cb));

		// ----- Regen
		const double Nieselt = Max(Fw.Niesel, ZNieselreg * Klemm(.8 + .5 * Rauschen(Saat, 11, Th, .7), 0, 1.3));
		const double RegenM = Fw.Regen + Zw.Regen + Nieselt;
		const double RegenGlatt = Fw.Glatt + Zw.Regen + Nieselt;
		Sc += (.96 - Min(Sc, .96)) * Weich(Nieselt, 0.0, .35);

		// ----- Temperatur und Feuchte
		const double BedSchwer = 1 - (1 - Ns) * (1 - .6 * Sc) * (1 - .6 * Ast);
		const double Amp = Hg[HAmp] * (1 - .55 * BedSchwer);
		const double TMin = Sr + .2, TMax = 15.6;
		double FTag;
		if (TMin <= Stunde && Stunde <= TMax) { FTag = -std::cos(Pi * (Stunde - TMin) / (TMax - TMin)); }
		else { FTag = std::cos(Pi * Rest(Stunde - TMax, 24) / (24 - TMax + TMin)); }
		const double Tagnoise = 1.6 * Rauschen(Saat, 12, Th, 30) + .6 * Rauschen(Saat, 13, Th, 8);
		double Temp = TKlima(Doy) + Hg[HT] + Tagnoise + Amp * FTag + Fw.DT - Zw.DT;
		Temp += .7 * Klemm(Rauschen(Saat, 14, Th, .9), -1, 1) * Cu * .8 - .8 * Min(1.0, RegenGlatt / 2);
		double Td = TKlima(Doy) - 5.0 + Hg[HTd] + Fw.DTd + .8 * Rauschen(Saat, 15, Th, 20) - .12 * Zw.DT + 1.5 * Zw.Schwuel;
		if (RegenGlatt > 0) { Td = Min(Td + 1.8, Mix(Td, Temp - .8, Min(.7, RegenGlatt / 6))); }

		// ----- Bodenwind
		const double Tag = Weich(Hs, -3, 14);
		const double KlarNacht = 1 - Klemm(Sc + Ns + Cb + Ast, 0, 1);
		const double KBoden = Mix(Mix(.31, .22, KlarNacht), .41, Tag);
		const double Alpha = Rad(Mix(38, 22, Tag));
		double Wo = (Ug * std::cos(Alpha) - Vgn * std::sin(Alpha)) * KBoden;
		double Wn = (Ug * std::sin(Alpha) + Vgn * std::cos(Alpha)) * KBoden;
		const double Wettrig = Klemm(1 - .8 * (Sc + Ns + Cb) - .3 * Cs, 0, 1);
		const double Brise = (2.6 * Sai.V[SBrise] * Kurve(Stunde, Seewind) * Wettrig * Weich(Temp, 15.0, 20.0)
			* (1 - Weich(Geo, 7.0, 12.0)));
		Wo += Brise * std::sin(Rad(50)); Wn += Brise * std::cos(Rad(50));
		const double Daempf = 1 - .92 * Zw.Stille;
		Wo = Wo * Daempf + Zw.AusO; Wn = Wn * Daempf + Zw.AusN;
		const double Flau = 1 + .22 * Rauschen(Saat, 16, Th, 1.9) + .12 * Rauschen(Saat, 17, Th, .45);
		Wo *= Flau * ZWindFaktor; Wn *= Flau * ZWindFaktor;
		const double Wind = Hypot(Wo, Wn);
		const double Richtung = Rest(Grad(std::atan2(-Wo, -Wn)), 360);

		// ----- Turbulenz
		const double Ustern = .4 * Wind / std::log(10.0 / Z0_ORT);
		const double SonneKraft = Klemm(std::sin(Rad(Max(Hs, 0))) * (1 - .75 * Klemm(Sc + Ns + Cb + Ast, 0, 1)), 0, 1);
		const double Konv = .55 * std::sqrt(SonneKraft);
		const double Stabil = Mix(Mix(.85, .65, Weich(KlarNacht, .3, .7)), 1.0, Max(Tag, 1 - KlarNacht));
		double Sigma = Hypot(2.4 * Ustern * Stabil, Konv * Min(1.0, .35 + Wind / 3)) + .10 * Zw.Boe;
		Sigma *= 1 - .6 * Zw.Stille;
		const double Boe10 = Wind + 2.7 * Sigma + .22 * Zw.Boe + .35 * Fw.Boe;

		// ----- Nebel
		double Nebel = 0.0;
		for (const FNebelE* N : Sa.Nebel)
		{
			double G = Staerke(*N, Th, Eingriffe);
			if (G <= 0) { continue; }
			if (N->bFest)
			{
				const FZeiten Z = Zeiten(N->E);
				Nebel = Max(Nebel, N->F * Weich(Th, Z.Ab + .25 * (Z.Hoch - Z.Ab), Z.Hoch));
				G = 1 - Weich(Th, Z.Ende, Z.Aus);
				Nebel *= G;
			}
			else { Nebel = Max(Nebel, N->F * Kurve(Th - N->T, NebelStd) * G); }
		}
		if (Stunde < 9 || Stunde > 21.2)                       // Nebel auch nach nassem Vortag bei klarer, stiller Nacht
		{
			const double Tsr = std::floor((Th + 2) / 24) * 24 + Sr;
			double Nass = 0.0;
			for (const double Dh : { 6.0, 9.0, 13.0 }) { Nass += FrontWirkung(Sa, Tsr - Dh, Eingriffe).Regen + ZellWirkung(Sa, Tsr - Dh, Eingriffe).Regen; }
			if (Nass > .6) { Nebel = Max(Nebel, .75 * Min(1.0, Nass / 4) * Kurve(Th - Tsr, NebelStd)); }
		}
		const bool bFest = std::any_of(Sa.Nebel.begin(), Sa.Nebel.end(), [&](const FNebelE* N) { return N->bFest && Staerke(*N, Th, Eingriffe) > 0; });
		if (!bFest) { Nebel *= Klemm((3.2 - Wind) / 2.0, 0, 1) * Klemm(1 - 1.3 * Max(0, Sc + Ns - .35), 0, 1) * (1 - Min(1.0, RegenM / 1.5)); }
		Nebel = Klemm(Nebel, 0, 1);
		if (Nebel > .02) { Td = Mix(Td, Temp, Min(1.0, Nebel * 1.5)); }
		Td = Min(Td, Temp - .2 * (1 - Nebel));
		const auto Es = [](double X) { return 6.112 * std::exp(17.62 * X / (243.12 + X)); };
		const double Feuchte = Klemm(100 * Es(Td) / Es(Temp), 15, 100);
		const double Seenebel = Max(Nebel, Klemm((Sai.TSee - Temp - 5) / 6, 0, .6) * Klemm((2.5 - Wind) / 2, 0, 1) * (1 - Min(1.0, RegenM)));
		const double DunstNach = Zw.DunstDanach * Klemm((2.5 - Wind) / 2, 0, 1) * (1 - Min(1.0, RegenM / 1.5));
		const double StTief = Max(ZTiefSt, Weich(Nebel, .1, .5) * Weich(Stunde, Sr + .8, Sr + 2.0) * .6 * (1 - Weich(Stunde, 9.5, 11.5)));

		// ----- Sicht
		const double Dunst = Klemm(Hg[HDunst] * (1 - Klar) * (1 + .3 * Rauschen(Saat, 18, Th, 14)), 0, 1);
		const double VBasis = Mix(40000.0, 8000.0, Dunst) * (1 + .25 * Klar);
		double Beta = 3.0 / VBasis;
		Beta += .00033 * std::pow(Max(0.0, RegenM - Nieselt), .65) + .00075 * Nieselt;
		Beta += 3.0 / 150.0 * std::pow(Nebel, 3.2) + 3.0 / 4000 * Nebel;
		Beta += 3.0 / 3500.0 * DunstNach;
		Beta += .0006 * Zw.Hagel;
		Beta += Max(0.0, Feuchte - 92) / 8 * 3.0 / 12000;

		// ----- Wolkenschichten
		FLangsam L;
		const double RichtG = Rest(Grad(std::atan2(-Ug, -Vgn)), 360);
		const double CuBasis = Klemm(125 * Max(0.0, Temp - Td), 350, 2600);
		const auto Schicht = [&L](int Gattung, double Deckung, double Unter, double Dicke, double Aus, double Zug)
		{
			if (Deckung > .02) { L.Wolken.push_back({ Gattung, Runde(Klemm(Deckung, 0, 1), 3), Runde(Unter), Runde(Dicke), Runde(Rest(Aus, 360)), Runde(Max(1.0, Zug), 1) }); }
		};
		const double Turm = Max(Zw.Turm, Klemm((Hg[HCu] - .42) * 2.2, 0, .75) * CuT);
		const double MittelAus = RichtG + 18, MittelV = Geo * 1.35 + 4;
		const double HochAus = 262 + 30 * Rauschen(Saat, 19, Th, 40), HochV = 24 + 9 * Rauschen(Saat, 20, Th, 30);
		Schicht(NebelStratus, StTief, 120, 300, RichtG, Geo * .5);
		Schicht(Cumulus, Cu, CuBasis, 250 + 1400 * Turm + 500 * Cu, RichtG, Geo * .85);
		Schicht(Cumulonimbus, Cb, Klemm(CuBasis, 500, 1500), 4000 + 6000 * Zw.Turm, 225, 9);
		Schicht(Stratocumulus, Sc, Klemm(CuBasis * .9 + 200, 400, 1800), 500, RichtG + 5, Geo * .9);
		Schicht(Nimbostratus, Ns, Mix(900, 400, Min(1.0, RegenM / 2)), 3000, MittelAus, MittelV * .8);
		Schicht(Altocumulus, Ac, 3400, 450, MittelAus + 10, MittelV);
		Schicht(Altostratus, Ast, Mix(4200, 2200, Fw.Ns), 1500, MittelAus, MittelV);
		Schicht(Cirrostratus, Cs, 7200, 900, HochAus, HochV);
		Schicht(Cirrus, Ci, 8500, 600, HochAus + 8, HochV + 6);

		// ----- Licht, Gesamtwerte
		double Licht = ((1 - .10 * Ci) * (1 - .24 * Cs) * (1 - .62 * Ast) * (1 - .30 * Ac) * (1 - .82 * Sc) * (1 - .38 * Cu)
			* (1 - .86 * Ns) * (1 - .95 * Cb) * (1 - .7 * StTief));
		Licht = Max(.03, Licht) * (1 - .45 * Nebel);
		const double Deckung = 1 - (1 - Cu) * (1 - Sc) * (1 - Ns) * (1 - Cb) * (1 - StTief) * (1 - .75 * Ac) * (1 - .85 * Ast);
		const double Himmel = 1 - (1 - Deckung) * (1 - .8 * Cs) * (1 - .45 * Ci);

		double Tropfen = 0.0;
		if (RegenM > .01)
		{
			const double DStrat = .9 * std::pow(Max(Fw.Regen, .05), .21);
			FSumme Oben, Unten;
			const double Anteile[3][2] = { { Nieselt, .35 }, { Fw.Regen, DStrat }, { Zw.Regen, Max(Zw.Tropfen, .8) } };
			for (const double* A : Anteile) { Oben.Dazu(A[0] * A[1]); Unten.Dazu(A[0]); }
			Tropfen = Oben.Wert() / Max(1e-6, Unten.Wert());
		}
		int Art = Kein;
		if (RegenM > .02)
		{
			Art = Nieselt > .5 * RegenM ? Niesel : Regen;
			if (Zw.Regen > .5 * RegenM) { Art = Zw.Blitz > .1 ? Gewitterregen : Schauer; }
			if (Zw.Hagel > .3) { Art = Hagel; }
			if (Temp < 1.0) { Art = Schnee; }
		}

		// ----- Lage in Worten
		if (Fw.Typ >= 0) { L.FrontLage = FrontText(Fw); L.bFront = true; L.StundenBisFront = Fw.StundenBis; }
		if (Zw.Lage != nullptr) { L.bZelle = true; L.MinutenBisZelle = Zw.MinutenBis; }
		if (Zw.Lage != nullptr && Zw.Rang >= Min(.3, Fw.Rang + .05)) { L.Lage = Zw.Lage; }
		else if (Fw.Typ >= 0 && Fw.Rang > .12) { L.Lage = L.FrontLage; }
		else if (Nebel > .25) { L.Lage = "Nebel über dem See"; }
		else if (Zw.Lage != nullptr) { L.Lage = Zw.Lage; }
		else if (ZG > .5) { L.Lage = std::string("gewählt: ") + Szenarien[ZName].Name; }
		else
		{
			static const char* const Namen[4] = { "Hochdruck", "schwülwarme Luft, flache Druckverteilung", "Westwetterlage", "Rückseitenwetter" };
			L.Lage = Namen[Reg.Typ];
			if (Cu > .1) { L.Lage += ", Quellwolken"; }
			else if (Himmel < .15) { L.Lage += ", wolkenlos"; }
		}

		L.Th = Th; L.Stunde = Stunde; L.SonneHoehe = Hs; L.Regime = Reg.Typ; L.Zwang = ZName;
		L.Druck = Druck; L.Temperatur = Temp; L.Taupunkt = Td; L.Feuchte = Feuchte;
		L.WindMittel = Wind; L.WindRichtung = Richtung; L.WindO = Wo; L.WindN = Wn; L.Sigma = Sigma; L.Boe = Max(Boe10, Wind); L.Geo = Geo; L.Brise = Brise;
		L.Deckung = Deckung; L.Himmel = Himmel; L.Cu = Cu; L.Sc = Sc; L.Ns = Ns; L.Cb = Cb; L.Ci = Ci; L.Cs = Cs; L.Ast = Ast; L.Ac = Ac; L.St = StTief; L.Tuerme = Turm; L.Bank = ZBank;
		L.RegenMmh = RegenM; L.Niederschlag = Art; L.TropfenMm = Tropfen;
		L.Sicht = 3.0 / Beta; L.Nebel = Nebel; L.Seenebel = Seenebel; L.Dunst = Dunst; L.DunstNachRegen = DunstNach; L.Licht = Licht; L.Dunkel = Zw.Dunkel;
		L.BlitzJeMin = Zw.Blitz; L.Zellen = std::move(Zw.Zellen); L.Vorhaenge = std::move(Zw.Vorhaenge); L.Hagel = Zw.Hagel; L.Schwuel = Zw.Schwuel;
		return L;
	}

	// ---------------------------------------------------------------------------------------------------------------------
	// Böen, Blitze, Tabelle

	FBoen Boen(int64_t Saat, double Te, const FLangsam& L, double XOst, double YNord)
	{
		static thread_local std::unique_ptr<FPhasen> Merker;
		static thread_local int64_t MerkerSaat = 0;
		if (!Merker || MerkerSaat != Saat) { Merker = std::make_unique<FPhasen>(Saat); MerkerSaat = Saat; }
		const FPhasen& Ph = *Merker;
		const double U = L.WindMittel, Sigma = L.Sigma, R = Rad(L.WindRichtung + 180);
		const double Laengs = XOst * std::sin(R) + YNord * std::cos(R), QuerM = XOst * std::cos(R) - YNord * std::sin(R);
		const double Uc = Max(U, 1.0), T = Te - Laengs / Uc, Quer = QuerM / Uc;
		const double Lang = Synthese(Ph, 0, Langsame().F, 14, T, U, 900.0, Quer * .3) * (.12 * U + .10 + .25 * Min(Sigma, 1.5));
		const double Schn = Synthese(Ph, 1, Schnell().F, 40, T, U, 60.0, Quer);
		const double Stoss = Stoesse(Saat, T, Quer);
		const double Us = Sigma * (.80 * Schn + .55 * Stoss);
		const double V = .78 * Sigma * Synthese(Ph, 2, Schnell().F, 40, T, U, 20.0, Quer);
		const double Maeander = Klemm(5 + 18 / (U + .4), 6, 45) * Synthese(Ph, 3, Langsame().F, 14, T, Max(U, 1.0), 900.0, Quer * .3) * .8;
		const double Betrag = Max(0.0, U + Lang + Us);
		const double Dreh = Grad(std::atan2(V, Max(.6, U + Lang + Us)));
		FBoen B;
		B.WindJetzt = Hypot(Betrag, V); B.RichtungJetzt = Rest(L.WindRichtung + Maeander + Dreh, 360);
		B.Schnell = Us; B.Langsam = Lang; B.Schwankung = Maeander + Dreh; B.Maeander = Maeander;
		return B;
	}

	std::vector<FBlitz> Blitze(int64_t Saat, double Von, double Bis, const std::vector<FZelle>& Zellen)
	{
		std::vector<FBlitz> Aus;
		for (const FZelle& Z : Zellen)
		{
			const double Rate = Z.BlitzJeMin;
			if (Rate <= 0) { continue; }
			const double M = Z.Minute;
			const int64_t Id = Z.Id;
			for (int64_t Slot = Boden(Von / 4.0); Slot <= Boden((Bis - 1e-6) / 4.0); ++Slot)
			{
				const int N = Poisson(Rate * 4.0 / 60.0, { Saat, Id, Slot, 600 });
				for (int64_t I = 0; I < N; ++I)
				{
					const auto R = [&](int64_t K) { return Zf({ Saat, Id, Slot, I, K }); };
					FBlitz B;
					B.T = static_cast<double>(Slot) * 4.0 + 4.0 * R(601);
					if (!(Von <= B.T && B.T < Bis)) { continue; }
					const double PIc = M < -22 ? .96 : M < 25 ? .75 : .68;
					B.bWolke = R(602) < PIc;
					const double Dist = Max(.08, Z.EntfernungKm + 2.6 * Normal({ Saat, Id, Slot, I, 603 }));
					B.Richtung = Runde(Rest(Z.Richtung + Grad(std::atan2(2.5 * Normal({ Saat, Id, Slot, I, 604 }), Max(Z.EntfernungKm, 1.0))), 360));
					double Zeit = 0.0;
					if (B.bWolke)
					{
						const int Zahl = 3 + static_cast<int>(6 * R(605));
						for (int64_t K = 0; K < Zahl; ++K)
						{
							B.Stoesse.emplace_back(Runde(Zeit, 3), Runde(.25 + .5 * Zf({ Saat, Id, Slot, I, 606, K }), 2));
							Zeit += .02 + .09 * Zf({ Saat, Id, Slot, I, 607, K });
						}
					}
					else
					{
						const int Zahl = 1 + (std::min)(14, static_cast<int>(-std::log(1 - R(605)) * 2.9));
						for (int64_t K = 0; K < Zahl; ++K)
						{
							B.Stoesse.emplace_back(Runde(Zeit, 3), Runde(K == 0 ? 1.0 : .35 + .5 * Zf({ Saat, Id, Slot, I, 606, K }), 2));
							Zeit += .060 * std::exp(.7 * Normal({ Saat, Id, Slot, I, 607 + K }));
						}
					}
					const double Q = Dist / 4.0;
					const double Hell = (B.bWolke ? .55 : 1.0) / (1 + Q * Q);
					B.bHoerbar = Dist < 14 + 8 * R(608);
					B.EntfernungM = Runde(Dist * 1000); B.Dauer = Runde(Zeit + .08, 2); B.Helligkeit = Runde(Hell, 3);
					B.DonnerNach = B.bHoerbar ? Runde(Dist * 1000 / 343.0, 2) : 0.0;
					B.DonnerDauer = Runde(3 + 9 * R(609) + .9 * Min(Dist, 15), 1);
					B.DonnerTiefpass = Runde(Klemm(4000.0 / std::pow(1 + Dist, 1.2), 80, 4000));
					B.bKnall = !B.bWolke && Dist < 1.8;
					B.DonnerPegel = Runde(Klemm(1.0 / (1 + Dist / 1.5) * (B.bWolke ? .6 : 1.0), 0, 1), 3);
					B.Saat = static_cast<int64_t>(Hash({ Saat, Id, Slot, I, 650 }));
					Aus.push_back(std::move(B));
				}
			}
		}
		std::stable_sort(Aus.begin(), Aus.end(), [](const FBlitz& A, const FBlitz& B) { return A.T < B.T; });
		return Aus;
	}

	FGefahr Gefahr(const FLangsam& L, bool bAufWasser, bool bUnterBaum, bool bExponiert)
	{
		double D = 99.0;
		bool bDa = false;
		for (const FZelle& Z : L.Zellen) { if (Z.BlitzJeMin > .05) { D = bDa ? Min(D, Z.EntfernungKm) : Z.EntfernungKm; bDa = true; } }
		double G = Klemm((14 - D) / 12, 0, 1);
		const double F = 1.0 + (bAufWasser ? .8 : 0) + (bUnterBaum ? .6 : 0) + (bExponiert ? .5 : 0);
		G = Klemm(G * F / 1.8, 0, 1);
		return { G, D > 90 ? -1.0 : D, D > 16 ? 0 : D > 10 ? 1 : 2 };
	}

	FBogen Regenbogen(const FLangsam& L)
	{
		FBogen B;
		const double Hs = L.SonneHoehe;
		if (!(0.5 < Hs && Hs < 42)) { return B; }
		const double Gegen = Rest(SonnenAzimut(L.Th) + 180, 360);
		const double Frei = Klemm(1 - L.Cb - L.Ns - L.Sc - .5 * L.Cu - L.Ast, 0, 1);
		double Best = 0.0;
		for (const FVorhang& V : L.Vorhaenge)
		{
			const double Ab = std::fabs(Rest(V.Richtung - Gegen + 180, 360) - 180);
			if (Ab < 55 && V.EntfernungKm < 15) { Best = Max(Best, Klemm(V.Regen / 4, 0, 1) * (1 - Ab / 70)); }
		}
		if (.05 < L.RegenMmh && L.RegenMmh < 6) { Best = Max(Best, .7); }
		const double K = Best * Klemm(Frei * 2.2, 0, 1);
		if (K < .15) { return B; }
		B.bDa = true; B.Staerke = Runde(K, 2); B.Richtung = Runde(Gegen); B.Hoehe = Runde(42 - Hs, 1); B.bNebenbogen = K > .55;
		return B;
	}

	FTabelle AufTabelle(const FLangsam& L, const FBoen* B)
	{
		using namespace WetterKern;
		static constexpr double Teile[GattungAnzahl][2] = { { .060, 1 }, { .045, 1 }, { .105, 3 }, { .055, 1.2 }, { .072, 2 }, { .030, .25 }, { .035, .3 }, { .016, .05 }, { .016, .03 } };
		double Sw = 1e-3, Su = 1.8 * 1e-3, Sd = .5 * 1e-3, Se = std::log(.030) * 1e-3;
		for (const FSchicht& S : L.Wolken)
		{
			const double W = Teile[S.Gattung][1] * (S.Deckung * S.Deckung);
			Sw += W; Su += W * S.Unterkante / 1000; Sd += W * Min(S.Dicke, 7000) / 1000; Se += W * std::log(Teile[S.Gattung][0]);
		}
		const auto Ton = [](double X) { return Runde(Klemm(X, 0, 1), 3); };
		const double Hs = L.SonneHoehe, U = L.WindMittel + (B != nullptr ? B->Langsam : 0.0), R = L.RegenMmh;
		const double Tag = Weich(Hs, -4, 6), Morgen = 1 + .5 * Weich(L.Stunde, 2.5, 4.0) * (1 - Weich(L.Stunde, 6.5, 9));
		// Morgennebel liegt flach auf dem See, dichter Nebel reicht über die Wipfel
		const char* Zwang = SzenarioName(L.Zwang);
		const double Hochnebel = std::strcmp(Zwang, "dichter_nebel") == 0 ? 1.0 : std::strcmp(Zwang, "morgennebel") == 0 ? 0.0 : Weich(L.Stunde, 8, 10) * (1 - Weich(L.Stunde, 17, 20));
		const double FlachNebel = std::exp(Mix(std::log(1.5), std::log(.07), Hochnebel));
		FTabelle T;
		T.WindrichtungRad = std::atan2(-std::cos(Rad(L.WindRichtung + 180)), std::sin(Rad(L.WindRichtung + 180)));
		double* W = T.Satz.W;
		W[Deckung] = L.Deckung; W[Bank] = L.Bank; W[Tuerme] = L.Tuerme; W[UnterkanteKm] = Su / Sw; W[DickeKm] = Sd / Sw; W[Extinktion] = std::exp(Se / Sw);
		W[Licht] = L.Licht; W[SichtM] = L.Sicht;
		W[NebelAbfall] = Mix(.10, FlachNebel, Max(L.Nebel, .7 * L.DunstNachRegen)); W[NebelG] = Mix(.20 + .1 * Min(1, R), .72, Max(L.Nebel, L.DunstNachRegen));
		W[WetterKern::Seenebel] = Max(L.Seenebel, .6 * L.DunstNachRegen); W[WetterKern::Regen] = R; W[TropfenMm] = R > .01 ? Max(L.TropfenMm, .2) : 1.0;
		W[Wind] = Max(.2, U); W[WetterKern::Boe] = L.Boe; W[BlitzMin] = L.BlitzJeMin;
		W[TonWind] = Ton(.05 + U / 11); W[TonWellen] = Ton(.05 + U / 11); W[TonRegen] = R > .02 ? Ton(std::pow(R / 10, .45)) : 0.0;
		W[TonVoegel] = Ton(Tag * Morgen * (1 - Min(1, R / 2)) * (1 - Min(1, U / 12)) * (1 - L.Cb) * .9);
		W[TonMuecken] = Ton(Weich(L.Temperatur, 9, 18) * (1 - Weich(U, 1.0, 3.5)) * (.35 + .65 * Weich(-Hs, -20, 0)) * (1 - Min(1, R)));
		T.Satz.WindWolken = 2.5 * U + 2;
		for (const FSchicht& S : L.Wolken)
		{
			if (S.Gattung == Cumulus || S.Gattung == Stratocumulus || S.Gattung == Cumulonimbus || S.Gattung == Nimbostratus) { T.Satz.WindWolken = S.ZugMs; break; }
		}
		T.Satz.NebelDichte = Min(1.0, 43.2 / Max(20.0, L.Sicht));
		T.Zustand = NaechsterZustand(L, W[Wind]);
		return T;
	}

	// ---------------------------------------------------------------------------------------------------------------------
	// Modell

	FModell::FModell(int64_t Saat) : D(std::make_unique<FModellDaten>(Saat)) {}
	FModell::~FModell() = default;
	int64_t FModell::Startwert() const { return D->Saat; }
	FLangsam FModell::Langsam(double Th, const std::vector<FEingriff>& E) { return D->Langsam(Th, E); }

	WetterKern::FNaesse FModell::Naesse(double Th, const std::vector<FEingriff>& E)
	{
		// rechnet die letzten 14 Stunden in 10-Minuten-Schritten nach, ein gespeicherter Zustand ist nicht nötig
		if (E != D->NassEingriffe) { D->NassEingriffe = E; D->NassWerte.clear(); }
		const int64_t I1 = Boden(Th * 6);
		if (D->NassWerte.size() > 1500)
		{
			for (auto It = D->NassWerte.begin(); It != D->NassWerte.end();) { It = It->first < I1 - 84 || It->first > I1 ? D->NassWerte.erase(It) : std::next(It); }
		}
		WetterKern::FNaesse S;
		for (int64_t I = I1 - 84; I <= I1; ++I)
		{
			auto It = D->NassWerte.find(I);
			if (It == D->NassWerte.end())
			{
				const FLangsam L = D->Langsam(static_cast<double>(I) / 6.0, E);
				It = D->NassWerte.emplace(I, FModellDaten::FNassWert{ L.RegenMmh, L.Licht, L.WindMittel, L.SonneHoehe }).first;
			}
			const FModellDaten::FNassWert& W = It->second;
			const double Minuten = I < I1 ? 10.0 : (Th * 6 - static_cast<double>(I1)) * 10.0;
			const double Mm = W.Regen * Minuten / 60, Sonne = Max(0.0, std::sin(Rad(W.Hoehe))) * W.Licht;
			double Nass = 1 - (1 - S.Nass) * std::exp(-Mm / .4);
			double Pf = Min(1.0, S.Pfuetze + Max(0.0, W.Regen - 1.5) * Minuten / 60 / 6);
			double Kr = Min(1.0, S.Kronen + Mm / 1.2);
			if (W.Regen < .05)
			{
				Nass *= std::exp(-Minuten * (.4 + 1.2 * Sonne + .15 * W.Wind) / 240);
				Pf *= std::exp(-Minuten * (1 + Sonne) / 240);
				Kr *= std::exp(-Minuten / 25);
			}
			S = { Nass, Pf, Kr };
		}
		return S;
	}

	FWetter FModell::Wetter(double Spielzeit, double Echtzeit, const std::vector<FEingriff>& E, bool bMitNaesse, double XOst, double YNord, double BlitzFenster)
	{
		const double Th = Spielzeit / 3600.0;
		FWetter W;
		static_cast<FLangsam&>(W) = D->Langsam(Th, E);
		W.Tendenz3h = W.Druck - D->Langsam(Th - 3.0, E).Druck;
		W.Wind = Boen(D->Saat, Echtzeit, W, XOst, YNord);
		W.Boe = Max(W.Boe, W.Wind.WindJetzt);
		W.Blitze = Blitze(D->Saat, Echtzeit, Echtzeit + BlitzFenster, W.Zellen);
		W.Regenbogen = WetterModell::Regenbogen(W);
		W.Vorzeichen = VorzeichenAus(W, W.Tendenz3h);
		W.Gefahr = WetterModell::Gefahr(W);
		if (bMitNaesse) { W.Naesse = Naesse(Th, E); }
		W.Tabelle = AufTabelle(W, &W.Wind);
		return W;
	}

	double FModell::Hoehepunkt(int Szenario, double Start)
	{
		if (Szenario < 0 || Szenario >= SzenarienAnzahl) { return 0.0; }
		using namespace WetterKern;
		static const struct { const char* Name; int Feld; } Masse[] = { { "sturm", Wind }, { "orkan", Wind }, { "windig", Wind }, { "gewittersturm", WetterKern::Regen }, { "gewitter", WetterKern::Regen },
			{ "starkregen", WetterKern::Regen }, { "landregen", WetterKern::Regen }, { "schauer", WetterKern::Regen }, { "niesel", WetterKern::Regen }, { "dichter_nebel", FeldAnzahl }, { "morgennebel", WetterKern::Seenebel } };
		const double Auf = Szenarien[Szenario].Aufbau;
		double Best = -1e9, BestH = Auf + .5;
		int Feld = -1;
		for (const auto& M : Masse) { if (std::strcmp(M.Name, Szenarien[Szenario].Name) == 0) { Feld = M.Feld; } }
		if (Feld >= 0)
		{
			for (int I = 0; I < 43; ++I)
			{
				const double H = Feld != FeldAnzahl ? Auf - 1 + I * .15 : Auf - 1 + I * .2;
				const std::vector<FEingriff> E = { Erzwinge(Szenario, Start - H * 3600, 3.0e6, 1.0) };
				FLangsam L = D->Langsam(Start / 3600.0, E);
				const FBoen B = Boen(D->Saat, 0.0, L);
				const FTabelle T = AufTabelle(L, &B);
				const double X = Feld == FeldAnzahl ? T.Satz.NebelDichte : T.Satz.W[Feld];
				if (X > Best + 1e-6) { Best = X; BestH = H; }
			}
			D->Gezwungen.clear();
		}
		return BestH * 3600;
	}
}

#if defined(_MSC_VER)
#pragma float_control(pop)
#endif
