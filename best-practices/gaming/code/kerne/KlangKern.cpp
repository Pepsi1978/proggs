#include "KlangKern.h"

#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>

#if defined(_MSC_VER)
#pragma float_control(precise, on, push)
#endif

namespace KlangKern
{
	namespace
	{
		constexpr double Pi = 3.14159265358979323846;
		struct FProfilTafel { const char* Name; double W[ProfilFelder]; const char* Text; };
		using FSchichtTafel = FSchicht;
#include "KlangTafel.inl"
		static_assert(SchichtAnzahl == SchichtZahl, "KlangTafel.inl passt nicht zu KlangKern.h");
		static_assert(ProfilAnzahl <= 40, "zu viele Klangprofile");

		inline double Max(double A, double B) { return B > A ? B : A; }
		inline double Min(double A, double B) { return B < A ? B : A; }
		inline double Klemm01(double X) { return Min(1, Max(0, X)); }
		double Runde(double X, int Stellen)                     // wie round(x, n) von Python
		{
			static constexpr double Zehner[] = { 1, 10, 100, 1000, 10000 };
			const double Z = Zehner[Stellen], P = X * Z;
			if (std::fabs(P - std::trunc(P)) == .5 && std::fma(X, Z, -P) == 0.0) { return std::nearbyint(P) / Z; }
			char T[64];
			std::snprintf(T, sizeof(T), "%.*f", Stellen, X);
			return std::strtod(T, nullptr);
		}
		double Linie(double X, const double (*P)[2], int N)
		{
			if (X <= P[0][0]) { return P[0][1]; }
			for (int I = 0; I + 1 < N; ++I) { if (X <= P[I + 1][0]) { return P[I][1] + (P[I + 1][1] - P[I][1]) * (X - P[I][0]) / (P[I + 1][0] - P[I][0]); } }
			return P[N - 1][1];
		}
		/** Gleiche Leistung überblenden, logarithmisch zwischen den Stufen: höchstens zwei Schleifen gleichzeitig */
		template <int N> void Stufen(double X, const double (&Anker)[N], double* G)
		{
			for (int I = 0; I < N; ++I) { G[I] = 0.0; }
			const double L = std::log(Max(X, 1e-3));
			if (L <= std::log(Anker[0])) { G[0] = 1.0; return; }
			for (int I = 0; I + 1 < N; ++I)
			{
				if (L <= std::log(Anker[I + 1]))
				{
					const double T = (L - std::log(Anker[I])) / std::log(Anker[I + 1] / Anker[I]);
					G[I] = std::cos(T * Pi / 2); G[I + 1] = std::sin(T * Pi / 2);
					return;
				}
			}
			G[N - 1] = 1.0;
		}
		inline double Wellenhoehe(double U) { return .05 * U * Min(1, Max(0, (U - .9) / 3.2)); }
		inline double Wellentakt(double U) { return std::sqrt(2 * Pi * 1.264 * std::pow(Max(U, .5), .667) / 9.81); }

		// veränderliche Kopien der Tafel, damit sich Klänge ohne neuen Code nachstellen lassen
		struct FWerte
		{
			double Profile[40][ProfilFelder];
			double Lufs[SchichtZahl];
			bool bZaehlt[SchichtZahl];                            // Punktquellen (Kiefer_, Zelt) zählen nicht zur Gesamtlautheit
			FWerte()
			{
				for (int I = 0; I < ProfilAnzahl; ++I) { std::memcpy(Profile[I], ProfilTafel[I].W, sizeof(Profile[I])); }
				for (int I = 0; I < SchichtZahl; ++I)
				{
					const char* N = SchichtTafel[I].Name;
					Lufs[I] = SchichtTafel[I].Lufs;
					bZaehlt[I] = std::strncmp(N, "Kiefer_", 7) != 0 && std::strncmp(N, "Regen_Zelt", 10) != 0 && std::strncmp(N, "Zelt_", 5) != 0;
				}
			}
		};
		FWerte& Werte() { static FWerte W; return W; }

		struct FKategorieTafel { const char* Name; int Gruppe; };
		const FKategorieTafel Kategorien[KategorieZahl] = {
			{ "Einzel_Knarren_Dick", GWind }, { "Einzel_Knarren_Duenn", GWind }, { "Einzel_Ast", GWind }, { "Einzel_Ast_Gross", GWind }, { "Einzel_Gischt", GWasser }, { "Einzel_Gischt_Gross", GWasser },
			{ "Einzel_Tropfen", GRegen }, { "Ruf_Hummel", GTiere }, { "Ruf_Fliege", GTiere }, { "Ruf_Muecke", GTiere }, { "Einzel_Donner_Nah", GDonner }, { "Einzel_Donner_Mittel", GDonner }, { "Einzel_Donner_Fern", GDonner },
			{ "Einzel_Schwimmzug", GWasser }, { "Einzel_Platsch_Klein", GWasser }, { "Einzel_Eintauchen", GWasser }, { "Einzel_Auftauchen", GWasser }, { "Einzel_Atemblasen", GUnterwasser },
			{ "Schritt_Granit", GSchritte }, { "Schritt_NasserFels", GSchritte }, { "Schritt_Moos", GSchritte }, { "Schritt_Nadeln", GSchritte }, { "Schritt_Waldboden", GSchritte }, { "Schritt_Gras", GSchritte },
			{ "Schritt_Schotter", GSchritte }, { "Schritt_Holz", GSchritte }, { "Schritt_Wasser", GSchritte }, { "Schritt_Zweige", GSchritte },
			{ "Ruf_Prachttaucher", GTiere }, { "Ruf_Kranich", GTiere }, { "Ruf_Buchfink", GTiere }, { "Ruf_Kuckuck", GTiere }, { "Ruf_Moewe", GTiere }, { "Ruf_Flussuferlaeufer", GTiere }, { "Ruf_Fitis", GTiere },
			{ "Ruf_Singdrossel", GTiere }, { "Ruf_Rotkehlchen", GTiere }, { "Ruf_Waldkauz", GTiere }, { "Ruf_Uhu", GTiere }, { "Ruf_Rehbock", GTiere } };
		const char* const Gruppen[GruppenZahl] = { "Wind", "Wasser", "Regen", "Donner", "Tiere", "Schritte", "Lager", "Unterwasser" };

		/** Wie lage_name(): verfeinert den Zustand um Windstille, stürmisch und Orkan */
		int LageProfil(const char* Zustand, double U, double Boe, double Regen)
		{
			const auto Ist = [Zustand](std::initializer_list<const char*> N) { for (const char* X : N) { if (std::strcmp(Zustand, X) == 0) { return true; } } return false; };
			const bool bTrocken = Regen < .05;
			const char* N = Zustand;
			if (Ist({ "sturm", "gewittersturm" }) && (U > 19 || Boe > 31)) { N = "orkan"; }
			else if (Ist({ "windig", "stark_bewoelkt", "wechselnd" }) && U > 9 && bTrocken) { N = "stuermisch"; }
			else if (U < .7 && bTrocken && Ist({ "klar", "heiter", "leicht_bewoelkt", "wechselnd", "bedeckt", "stark_bewoelkt" })) { N = "windstille"; }
			const int P = ProfilNummer(N);
			return P >= 0 ? P : ProfilNummer("heiter");
		}
	}

	const char* KategorieName(int K) { return K >= 0 && K < KategorieZahl ? Kategorien[K].Name : ""; }
	int KategorieGruppe(int K) { return K >= 0 && K < KategorieZahl ? Kategorien[K].Gruppe : static_cast<int>(GWind); }
	const char* GruppenName(int G) { return G >= 0 && G < GruppenZahl ? Gruppen[G] : ""; }
	const FSchicht& Schicht(int Nr) { return SchichtTafel[Nr]; }
	int SchichtNummer(const char* Name) { for (int I = 0; I < SchichtZahl; ++I) { if (std::strcmp(SchichtTafel[I].Name, Name) == 0) { return I; } } return -1; }

	int ProfilNummer(const char* Name) { for (int I = 0; I < ProfilAnzahl; ++I) { if (std::strcmp(ProfilTafel[I].Name, Name) == 0) { return I; } } return -1; }
	const char* ProfilName(int N) { return N >= 0 && N < ProfilAnzahl ? ProfilTafel[N].Name : ""; }
	const char* ProfilText(int N) { return N >= 0 && N < ProfilAnzahl ? ProfilTafel[N].Text : ""; }
	void SetzeProfil(int N, const double* W) { if (N >= 0 && N < ProfilAnzahl) { std::memcpy(Werte().Profile[N], W, sizeof(double) * ProfilFelder); } }
	void SetzeLautheit(int S, double Lufs) { if (S >= 0 && S < SchichtZahl) { Werte().Lufs[S] = Lufs; } }
	FProfil Profil(int N)
	{
		FProfil P;
		P.Nummer = N >= 0 && N < ProfilAnzahl ? N : 0;
		std::memcpy(P.W, Werte().Profile[P.Nummer], sizeof(P.W));
		return P;
	}
	FProfil Mische(const FProfil& A, const FProfil& B, double U)
	{
		FProfil E;
		for (int K = 0; K < ProfilFelder; ++K) { E.W[K] = A.W[K] + (B.W[K] - A.W[K]) * U; }
		E.W[PTiefpass] = std::exp(std::log(A.W[PTiefpass]) * (1 - U) + std::log(B.W[PTiefpass]) * U);
		E.Nummer = U > .5 ? B.Nummer : A.Nummer;
		return E;
	}

	FWetter AusWetter(const WetterModell::FWetter& W)
	{
		const WetterKern::FSatz& S = W.Tabelle.Satz;
		FWetter L;
		L.WindJetzt = W.Wind.WindJetzt; L.WindMittel = W.WindMittel; L.RegenMmh = W.RegenMmh; L.Stunde = W.Stunde; L.TonVoegel = S.W[WetterKern::TonVoegel];
		L.Profil = LageProfil(WetterModell::ZustandName(W.Tabelle.Zustand), W.WindMittel, W.Boe, W.RegenMmh);
		L.Ton = { S.W[WetterKern::Wind], S.W[WetterKern::TonWind], S.W[WetterKern::TonWellen], S.W[WetterKern::TonRegen], S.W[WetterKern::TonMuecken], W.Naesse.Kronen };
		return L;
	}
	FWetter AusTabelle(const WetterKern::FSatz& S, const char* Lage, double WindJetzt, double Stunde, double Kronen)
	{
		FWetter L;
		L.WindJetzt = WindJetzt; L.WindMittel = S.W[WetterKern::Wind]; L.RegenMmh = S.W[WetterKern::Regen]; L.Stunde = Stunde; L.TonVoegel = S.W[WetterKern::TonVoegel];
		L.Profil = LageProfil(Lage, L.WindMittel, S.W[WetterKern::Boe], L.RegenMmh);
		L.Ton = { L.WindMittel, S.W[WetterKern::TonWind], S.W[WetterKern::TonWellen], S.W[WetterKern::TonRegen], S.W[WetterKern::TonMuecken], Kronen };
		return L;
	}

	// ---------------------------------------------------------------------------------------------------------------------
	// Zufall wie in Python

	FZufall::FZufall(uint64_t Saat)
	{
		const uint32_t Schluessel[2] = { static_cast<uint32_t>(Saat), static_cast<uint32_t>(Saat >> 32) };
		const int Laenge = Schluessel[1] != 0 ? 2 : 1;
		Z[0] = 19650218u;
		for (int K = 1; K < 624; ++K) { Z[K] = 1812433253u * (Z[K - 1] ^ (Z[K - 1] >> 30)) + static_cast<uint32_t>(K); }
		int A = 1, B = 0;
		for (int K = 624; K > 0; --K)
		{
			Z[A] = (Z[A] ^ ((Z[A - 1] ^ (Z[A - 1] >> 30)) * 1664525u)) + Schluessel[B] + static_cast<uint32_t>(B);
			if (++A >= 624) { Z[0] = Z[623]; A = 1; }
			if (++B >= Laenge) { B = 0; }
		}
		for (int K = 623; K > 0; --K)
		{
			Z[A] = (Z[A] ^ ((Z[A - 1] ^ (Z[A - 1] >> 30)) * 1566083941u)) - static_cast<uint32_t>(A);
			if (++A >= 624) { Z[0] = Z[623]; A = 1; }
		}
		Z[0] = 0x80000000u;
	}
	uint32_t FZufall::Naechste()
	{
		if (I >= 624)
		{
			for (int K = 0; K < 624; ++K)
			{
				const uint32_t Y = (Z[K] & 0x80000000u) | (Z[(K + 1) % 624] & 0x7fffffffu);
				Z[K] = Z[(K + 397) % 624] ^ (Y >> 1) ^ ((Y & 1u) != 0 ? 0x9908b0dfu : 0u);
			}
			I = 0;
		}
		uint32_t Y = Z[I++];
		Y ^= Y >> 11; Y ^= (Y << 7) & 0x9d2c5680u; Y ^= (Y << 15) & 0xefc60000u; Y ^= Y >> 18;
		return Y;
	}
	double FZufall::Zahl()
	{
		const uint32_t A = Naechste() >> 5, B = Naechste() >> 6;
		return (A * 67108864.0 + B) * (1.0 / 9007199254740992.0);
	}

	// ---------------------------------------------------------------------------------------------------------------------
	// Lautstärken

	void Mischung(const FProfil& Pr, double Wind, double Seewind, double Regen, const FTon& Ton, double WindSoll, double Kronen, const FOrt& Ort, bool bZelt, double* Laut)
	{
		static constexpr double StufenBrandung[] = { 9.5, 17, 26 };
		static constexpr double RegenP[][2] = { { -1.3, 0 }, { -.3, .25 }, { .6, .55 }, { .9, .75 }, { 1.4, 1.0 } };
		const double* P = Pr.W;
		double Q[SchichtZahl], G[SchichtZahl], S[8];
		int I = 0;
		const auto Setze = [&](double Pegel, double Anteil) { Q[I] = Pegel; G[I] = Anteil; ++I; };

		const double Innen = bZelt ? -7.0 : 0.0;
		const double Nenn = Linie(WindSoll, KurveP, KurveN);
		const double Kw = Linie(Wind, KurveP, KurveN) + (Ton.TonWind - Nenn), Ks = Linie(Seewind, KurveP, KurveN) + (Ton.TonWellen - Nenn);
		const double Wald = -50 + 29 * Kw + P[PWald] + Innen;
		Stufen(Wind, StufenKiefer, S);
		for (int K = 0; K < 6; ++K) { Setze(Wald - 2, S[K]); Setze(Wald - 4, S[K]); }
		Stufen(Wind, StufenBirke, S);
		for (int K = 0; K < 4; ++K) { Setze(Wald - 3 + 3 * Max(0, 1 - Wind / 6) + P[PLaub] - 30 * Max(0, 1 - Wind / 1.4), S[K]); }
		Stufen(Wind, StufenSchilf, S);
		for (int K = 0; K < 3; ++K) { Setze(Wald - 5 + P[PSchilf] - 30 * Max(0, 1 - Wind / 1.2), S[K]); }
		const double Ohr = -59 + 29 * std::log10(Max(Wind, .3)) + P[POhr] - (bZelt ? 30 : 0);
		Stufen(Wind, StufenOhrwind, S);
		for (int K = 0; K < 4; ++K) { Setze(Ohr, S[K]); }
		const double Ufer = -48 + 27 * Ks + P[PUfer] + Innen, U1 = Klemm01((Seewind - 1.8) / 2.7), U2 = Klemm01((Seewind - 5) / 4);
		Setze(Max(Ufer, -44), std::cos(U1 * U2 * Pi / 2));
		Setze(Max(-46, Ufer - 3) + (P[PUfer] > 0 ? 2 : 0), 1 - .8 * U2);
		Setze(Ufer, std::sin(U1 * Pi / 2) * std::cos(U2 * Pi / 2));
		Stufen(Seewind, StufenBrandung, S);
		for (int K = 0; K < 3; ++K) { Setze(Ufer + 1, S[K] * std::sin(U2 * Pi / 2)); }
		Setze(-41 + 24 * Max(0, Ks - .7) / .47 * .7 + P[PFernbrandung] + Innen, Klemm01((Seewind - 5) / 5));
		if (Regen > .02)
		{
			const double R = -45 + 15.5 * std::log10(Max(Regen, .05) / .5) + P[PRegen] + 8 * (Ton.TonRegen - Linie(std::log10(Max(Regen, .05)), RegenP, 5));
			Stufen(Regen, StufenRegen, S);
			for (int K = 0; K < 3; ++K)
			{
				Setze(R + Innen, S[K] * std::sqrt(Ort.Wald)); Setze(R + Innen, S[K] * std::sqrt(Ort.Fels)); Setze(R + Innen, S[K] * std::sqrt(Ort.Ufer));
				Setze(R + (bZelt ? 6 : -3) + P[PZelt] * .3, S[K]);
			}
		}
		else { for (int K = 0; K < 12; ++K) { Setze(-200, 0); } }
		Setze(-39 + Innen, Max(P[PNachtropfen] * (Regen < .2 ? 1 : .7), Kronen * Klemm01(1.2 - 2 * Regen)));
		Setze(-60 + 30 * std::log10(Max(Wind, 1)) + P[PZelt] + (bZelt ? 8 : 0), Klemm01((Wind - 4) / 4));
		Setze(-46, Min(1, Ton.TonMuecken / .6) * Max(0, 1 - Wind / 4));

		// Gesamtlautheit am Ohr; ab -22 LUFS wird gestaucht, damit Sturm laut wirkt, aber der Donner noch durchkommt
		const FWerte& V = Werte();
		double Summe = 0.0, C = 0.0;                             // sum() von Python ab 3.12
		for (int K = 0; K < SchichtZahl; ++K)
		{
			if (!(G[K] > .01) || !V.bZaehlt[K]) { continue; }
			const double X = G[K] * G[K] * std::pow(10, Q[K] / 10), T = Summe + X;
			C += std::fabs(Summe) >= std::fabs(X) ? (Summe - T) + X : (X - T) + Summe;
			Summe = T;
		}
		const double Ab = .55 * Max(0.0, 10 * std::log10(Summe + C + 1e-9) + 22);
		for (int K = 0; K < SchichtZahl; ++K) { Laut[K] = G[K] < .01 || Q[K] < -68 ? 0.0 : Runde(Min(2.0, G[K] * std::pow(10, (Q[K] - Ab - V.Lufs[K]) / 20)), 4); }
	}

	// ---------------------------------------------------------------------------------------------------------------------
	// Ereignisse

	FStamm::FStamm(uint64_t Saat) : R(Saat)
	{
		W = 2 * Pi * R.Zwischen(.22, .42);
		D = R.Zwischen(.05, .09);
		bDick = W < 2 * Pi * .31;
		Stolz = R.Zwischen(.9, 1.6);
	}
	double FStamm::Schritt(double Wind, double Dt, double Ab)
	{
		Pause -= Dt;
		const int N = Dt / .03 > 1 ? static_cast<int>(Dt / .03) : 1;
		const double H = Dt / N, Z = Wind / 10, Ziel = Z * Z;
		double Aus = 0.0;
		for (int K = 0; K < N; ++K)
		{
			const double A = W * W * (Ziel - X) - 2 * D * W * V, V0 = V;
			V += A * H;
			X += V * H;
			if (V0 > 0 && 0 >= V)                                 // Umkehrpunkt: ab hier schwingt er zurück
			{
				const double Hub = X - Tief, Q = Ab * Stolz / 10, Grenze = Q * Q * 1.15, Q2 = Ab / 10;
				if (Hub > Grenze && X > Q2 * Q2 * .8 && Pause <= 0 && R.Zahl() < .55)
				{
					Aus = Min(1.0, .15 + .5 * (Hub / Grenze - 1));
					Pause = R.Zwischen(5, 28);
				}
			}
			else if (V0 < 0 && 0 <= V) { Tief = X; }
		}
		return Aus;
	}

	void FRegie::Ereignisse(double Regen, double Dt, double Kronen, double Muecken, double Stunde)
	{
		std::vector<FEreignis>& E = Aus.Ereignisse;
		E.clear();
		const double Wind = U;
		BoeSpitze = Max(Wind, BoeSpitze * std::exp(-Dt / 6));
		const auto Wurf = [this, Dt](double JeMinute) { return R.Zahl() < JeMinute * Dt / 60; };
		// Reihenfolge der Zufallszahlen wie in Python: erst Lautstärke, dann Entfernung
		const auto Dazu = [this, &E](int K, double L0, double L1, double W0, double W1) { const double L = R.Zwischen(L0, L1); E.push_back({ K, L, R.Zwischen(W0, W1) }); };
		for (FStamm& S : Staemme)
		{
			const double K = S.Schritt(Wind, Dt, P.W[PKnarrenAb]);
			if (K != 0.0) { E.push_back({ S.IstDick() ? KnarrenDick : KnarrenDuenn, K, R.Zwischen(4, 25) }); }
		}
		const double F = Min(4.0, std::pow(BoeSpitze / 17, 3));      // Brüche häufen sich in den stärksten Böen
		if (Wurf(P.W[PAst] * F)) { Dazu(Ast, .4, 1, 10, 60); }
		if (Wurf(P.W[PGrossast] * F)) { Dazu(AstGross, .6, 1, 30, 150); }
		const double H = Wellenhoehe(See), JeMin = 60 / Wellentakt(See) * Min(.22, Max(0, H - .28) * .5) * P.W[PGischt];
		if (Wurf(JeMin))
		{
			const int K = H > .6 && R.Zahl() < .4 ? GischtGross : Gischt;
			const double L = Min(1.0, .35 + H * .8 * R.Zwischen(.6, 1.1));
			E.push_back({ K, L, R.Zwischen(5, 30) });
		}
		if (Wurf(24 * Max(Kronen, P.W[PNachtropfen]))) { Dazu(Tropfen, .2, 1, .8, 6); }
		if (9 <= Stunde && Stunde <= 20 && Regen < .05 && Wind < 6)
		{
			if (Wurf(1.1 * P.W[PInsekten])) { Dazu(Hummel, .15, .5, .8, 3); }
			if (Wurf(1.6 * P.W[PInsekten])) { Dazu(Fliege, .15, .5, .5, 2.5); }
		}
		if (Wurf(3.0 * Muecken * Max(0, 1 - Wind / 3.5))) { Dazu(Muecke, .5, 1, .3, .9); }
	}

	FRegie::FRegie(uint32_t Saat) : R(Saat)
	{
		for (uint64_t I = 0; I < 5; ++I) { Staemme.emplace_back(static_cast<uint64_t>(Saat) * 100 + I); }
	}

	const FErgebnis& FRegie::Tick(const FWetter& L, double Dt, double DtSpiel, const FEingabe& E)
	{
		const FProfil Neu = Profil(L.Profil);
		if (bErst)
		{
			P = Neu; U = L.WindJetzt; See = L.WindMittel; T = L.Ton; RegenG = L.RegenMmh; Ziel = -1;
		}
		if (P.Nummer != L.Profil || Ziel == L.Profil) { P = Mische(P, Neu, 1 - std::exp(-Dt / 5)); }
		Ziel = L.Profil;
		U += (L.WindJetzt - U) * (1 - std::exp(-Dt / .25));
		See += (L.WindMittel - See) * (1 - std::exp(-DtSpiel / (L.WindMittel > See ? 720 : 1500)));
		if (E.SeeMs >= 0) { See = E.SeeMs; }
		const double G = 1 - std::exp(-Dt / 3);
		const auto Gleite = [G](double& X, double Z) { X = X + (Z - X) * G; };
		Gleite(T.Wind, L.Ton.Wind); Gleite(T.TonWind, L.Ton.TonWind); Gleite(T.TonWellen, L.Ton.TonWellen); Gleite(T.TonRegen, L.Ton.TonRegen); Gleite(T.TonMuecken, L.Ton.TonMuecken); Gleite(T.Kronen, L.Ton.Kronen);
		if (!bErst) { RegenG = RegenG + (L.RegenMmh - RegenG) * (1 - std::exp(-Dt / 1.5)); }
		bErst = false;
		Mischung(P, U, See, RegenG, T, T.Wind, T.Kronen, E.Ort, E.bZelt, Aus.Laut);
		Ereignisse(L.RegenMmh, Dt, L.RegenMmh < .2 ? T.Kronen : 0.0, T.TonMuecken, L.Stunde);
		Aus.Profil = P;
		return Aus;
	}

	// ---------------------------------------------------------------------------------------------------------------------
	// Donner, Ohrwind, Tiere

	FDonner DonnerAus(const WetterModell::FBlitz& B)
	{
		FDonner D;
		if (!B.bHoerbar) { return D; }
		const double W = B.EntfernungM, Ref = W < 1500 ? 600 : W < 3900 ? 2500 : 5000;
		D.bDa = true;
		D.Kategorie = W < 1500 ? (B.bWolke ? DonnerMittel : DonnerNah) : W < 3900 ? DonnerMittel : DonnerFern;
		D.NachS = B.DonnerNach;
		D.Laut = Runde(Max(.08, Min(1.5, 1.3 * std::pow(Ref / W, .9)) * (B.bWolke ? .7 : 1.0)), 3);
		D.Tiefpass = Min(16000, B.DonnerTiefpass * (B.bKnall ? 4 : 2));
		return D;
	}
	double Ohrwinkel(double Kopf, double Wind) { return .75 - .25 * std::cos(Kopf - Wind); }

	void Tierrufe(FZufall& Zf, double Stunde, double TonVoegel, double Wind, double Regen, double Fernweite, double Dt, std::vector<FEreignis>& Aus)
	{
		// Von bis Uhr, Rufe je Stunde bei bestem Wetter, Lautstärke, Entfernung in m, Vogel im Tageslicht (folgt TonVoegel). Ende Juni am Beispielsee, gesetzt
		struct FPlan { int Kategorie; double Von, Bis, JeStunde, Laut, Nah, Weit; bool bTag; };
		static constexpr FPlan Plan[] = {
			{ Prachttaucher, 21.0, 5.0, 5, .9, 250, 1500, false }, { Kranich, 2.8, 7.0, 3, .8, 500, 2000, false }, { Buchfink, 3.8, 20.5, 45, .8, 15, 90, true }, { Kuckuck, 3.0, 11.0, 9, .8, 200, 900, true },
			{ Moewe, 4.5, 21.5, 7, .8, 60, 500, true }, { Flussuferlaeufer, 3.5, 22.0, 9, .8, 20, 150, true }, { Fitis, 3.5, 20.0, 25, .7, 15, 90, true }, { Singdrossel, 2.5, 6.0, 40, .9, 30, 200, false },
			{ Singdrossel, 20.0, 23.2, 40, .9, 30, 200, false }, { Rotkehlchen, 2.5, 6.0, 25, .7, 10, 70, false }, { Rotkehlchen, 20.5, 23.5, 25, .7, 10, 70, false }, { Waldkauz, 22.5, 3.3, 5, .8, 100, 700, false },
			{ Uhu, 22.0, 3.3, 2, .8, 400, 1500, false }, { Rehbock, 22.0, 4.0, .8, .9, 80, 400, false } };
		const double Ruhig = Max(0, 1 - Wind / 11) * Max(0, 1 - Regen / 2);
		for (const FPlan& P : Plan)
		{
			const bool bZeit = P.Von < P.Bis ? Stunde >= P.Von && Stunde < P.Bis : Stunde >= P.Von || Stunde < P.Bis;
			if (!bZeit) { continue; }
			if (Zf.Zahl() >= P.JeStunde * (P.bTag ? TonVoegel : Ruhig) * Dt / 3600) { continue; }
			const double Weit = Zf.Zwischen(P.Nah, P.Weit);
			// jenseits der Reichweite dieses Wetters bleibt der Ruf unhörbar
			Aus.push_back({ P.Kategorie, P.Laut * Zf.Zwischen(.6, 1) * Min(1, 900 * Fernweite / Weit), Weit });
		}
	}
}

#if defined(_MSC_VER)
#pragma float_control(pop)
#endif
