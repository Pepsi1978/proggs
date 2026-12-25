#include "SeeKern.h"

#include <cmath>

namespace SeeKern
{
	namespace
	{
		// Werte aus 07_boden.py: MAGN, MITTE und die Skalierung der Landschaft
		constexpr float Magnitude = 0.6875f;
		constexpr float Mitte = 0.3f;

		inline float Klemme01(float X) { return X < 0.f ? 0.f : (X > 1.f ? 1.f : X); }
		inline float Misch(float A, float B, float T) { return A + (B - A) * T; }
		inline int32_t Grenze(int32_t X, int32_t A, int32_t B) { return X < A ? A : (X > B ? B : X); }
		inline int32_t Runde(int32_t X, int32_t N) { X %= N; return X < 0 ? X + N : X; }

		/** pcg2d, wie g() im Boden und h() im Wasser; nur der Versatz unterscheidet sich */
		inline uint32_t Hash(int32_t I, int32_t J, int32_t Versatz)
		{
			uint32_t X = static_cast<uint32_t>(I + Versatz) * 1664525u + 1013904223u;
			uint32_t Y = static_cast<uint32_t>(J + Versatz) * 1664525u + 1013904223u;
			X += Y * 1664525u; Y += X * 1664525u;
			X ^= X >> 16; Y ^= Y >> 16;
			X += Y * 1664525u; Y += X * 1664525u;
			X ^= X >> 16;
			return X;
		}
		inline float HashZahl(int32_t I, int32_t J, int32_t Versatz)
		{
			return static_cast<float>(Hash(I, J, Versatz) >> 8) / 16777216.f;
		}
		inline float Wert(float X, float Y, int32_t Versatz)
		{
			const float FX = std::floor(X), FY = std::floor(Y);
			const int32_t I = static_cast<int32_t>(FX), J = static_cast<int32_t>(FY);
			float A = X - FX, B = Y - FY;
			A = A * A * (3.f - 2.f * A);
			B = B * B * (3.f - 2.f * B);
			return Misch(Misch(HashZahl(I, J, Versatz), HashZahl(I + 1, J, Versatz), A),
			             Misch(HashZahl(I, J + 1, Versatz), HashZahl(I + 1, J + 1, Versatz), A), B);
		}

		/** Bilinear wie SampleLevel(…, 0); Ergebnis 0..1 */
		float LiesKlemm(const FKarte16& K, float U, float V)
		{
			const float X = U * static_cast<float>(K.Breite) - .5f, Y = V * static_cast<float>(K.Hoehe) - .5f;
			const float FX = std::floor(X), FY = std::floor(Y);
			const int32_t I0 = Grenze(static_cast<int32_t>(FX), 0, K.Breite - 1), I1 = Grenze(static_cast<int32_t>(FX) + 1, 0, K.Breite - 1);
			const int32_t J0 = Grenze(static_cast<int32_t>(FY), 0, K.Hoehe - 1), J1 = Grenze(static_cast<int32_t>(FY) + 1, 0, K.Hoehe - 1);
			const uint16_t* Z0 = K.Daten + static_cast<int64_t>(J0) * K.Breite;
			const uint16_t* Z1 = K.Daten + static_cast<int64_t>(J1) * K.Breite;
			const float A = X - FX, B = Y - FY;
			return Misch(Misch(Z0[I0], Z0[I1], A), Misch(Z1[I0], Z1[I1], A), B) / 65535.f;
		}
		float LiesKachel(const FKarte16& K, float U, float V)
		{
			const float X = U * static_cast<float>(K.Breite) - .5f, Y = V * static_cast<float>(K.Hoehe) - .5f;
			const float FX = std::floor(X), FY = std::floor(Y);
			const int32_t I0 = Runde(static_cast<int32_t>(FX), K.Breite), I1 = Runde(static_cast<int32_t>(FX) + 1, K.Breite);
			const int32_t J0 = Runde(static_cast<int32_t>(FY), K.Hoehe), J1 = Runde(static_cast<int32_t>(FY) + 1, K.Hoehe);
			const uint16_t* Z0 = K.Daten + static_cast<int64_t>(J0) * K.Breite;
			const uint16_t* Z1 = K.Daten + static_cast<int64_t>(J1) * K.Breite;
			const float A = X - FX, B = Y - FY;
			return Misch(Misch(Z0[I0], Z0[I1], A), Misch(Z1[I0], Z1[I1], A), B) / 65535.f;
		}

		/** Höhe eines Rasterpunkts in cm: (Wert - 32768) / 128 * SkalaZ, dazu anteilig die Hügel-Ebene */
		inline float EckHoehe(const FBoden& B, int32_t I, int32_t J)
		{
			I = Grenze(I, 0, B.Grund.Breite - 1);
			J = Grenze(J, 0, B.Grund.Hoehe - 1);
			const int64_t Stelle = static_cast<int64_t>(J) * B.Grund.Breite + I;
			float Stufen = static_cast<float>(B.Grund.Daten[Stelle]) - 32768.f;
			if (B.HuegelAnteil > 0.f && B.Huegel.Da()) { Stufen += (static_cast<float>(B.Huegel.Daten[Stelle]) - 32768.f) * B.HuegelAnteil; }
			return Stufen * static_cast<float>(B.SkalaZ / 128.0);
		}

		inline void Dreieck(float DX, float DY, float R, float* S)
		{
			const float GX = -DX / R, GY = -DY / R, L = 1.f / std::sqrt(GX * GX + GY * GY + 1.f);
			S[0] += GX * L; S[1] += GY * L; S[2] += L;
		}

		/** Ecknormale wie GenerateNormalsPS der Landschaft: Mittel der sechs Dreiecke, danach auf 8 Bit gerundet wie in der Höhentextur */
		void EckNormale(const FBoden& B, int32_t I, int32_t J, float* N)
		{
			const float R = static_cast<float>(B.Raster);
			const float TL = EckHoehe(B, I - 1, J - 1), TT = EckHoehe(B, I, J - 1), LL = EckHoehe(B, I - 1, J), CC = EckHoehe(B, I, J);
			const float RR = EckHoehe(B, I + 1, J), BB = EckHoehe(B, I, J + 1), BR = EckHoehe(B, I + 1, J + 1);
			float S[3] = { 0.f, 0.f, 0.f };
			Dreieck(CC - LL, LL - TL, R, S);
			Dreieck(TT - TL, CC - TT, R, S);
			Dreieck(CC - LL, BB - CC, R, S);
			Dreieck(RR - CC, CC - TT, R, S);
			Dreieck(BR - BB, BB - CC, R, S);
			Dreieck(RR - CC, BR - RR, R, S);
			const float L = 1.f / std::sqrt(S[0] * S[0] + S[1] * S[1] + S[2] * S[2]);
			for (int32_t K = 0; K < 2; ++K)
			{
				N[K] = 2.f * std::floor((S[K] * L + 1.f) * .5f * 255.f + .5f) / 255.f - 1.f;
			}
			const float Rest = 1.f - (N[0] * N[0] + N[1] * N[1]);
			N[2] = Rest > 0.f ? std::sqrt(Rest) : 0.f;
		}

		void LadeZelle(const FBoden& B, int32_t I, int32_t J, FZelle& M)
		{
			if (M.I == I && M.J == J) { return; }
			M.I = I; M.J = J;
			for (int32_t K = 0; K < 4; ++K)
			{
				M.Z[K] = EckHoehe(B, I + (K & 1), J + (K >> 1));
				EckNormale(B, I + (K & 1), J + (K >> 1), M.N[K]);
			}
		}

		/** Gewichte der drei Ecken des Nanite-Dreiecks (Diagonale von 00 nach 11) */
		void Gewichte(const FBoden& B, double X, double Y, FZelle& M, float* W)
		{
			const double GX = (X - B.UrsprungX) / B.Raster, GY = (Y - B.UrsprungY) / B.Raster;
			const int32_t I = Grenze(static_cast<int32_t>(std::floor(GX)), 0, B.Grund.Breite - 2);
			const int32_t J = Grenze(static_cast<int32_t>(std::floor(GY)), 0, B.Grund.Hoehe - 2);
			LadeZelle(B, I, J, M);
			const float A = Klemme01(static_cast<float>(GX - I)), C = Klemme01(static_cast<float>(GY - J));
			if (C >= A) { W[0] = 1.f - C; W[1] = 0.f; W[2] = C - A; W[3] = A; }
			else        { W[0] = 1.f - A; W[1] = A - C; W[2] = 0.f; W[3] = C; }
		}
	}

	float Zelle(int32_t I, int32_t J) { return HashZahl(I, J, 1000000); }
	float Rauschen(float X, float Y) { return Wert(X, Y, 1000000); }
	float Rauschen3(float X, float Y)
	{
		float A = .5f, S = 0.f;
		for (int32_t K = 0; K < 3; ++K)
		{
			S += A * Wert(X, Y, 1000000);
			X = X * 2.03f + 17.1f;
			Y = Y * 2.03f + 17.1f;
			A *= .5f;
		}
		return S + .0625f;
	}
	float Glatt(float A, float B, float X)
	{
		const float T = Klemme01((X - A) / (B - A));
		return T * T * (3.f - 2.f * T);
	}

	float GrundHoehe(const FBoden& B, double X, double Y, FZelle& M)
	{
		float W[4];
		Gewichte(B, X, Y, M, W);
		return M.Z[0] * W[0] + M.Z[1] * W[1] + M.Z[2] * W[2] + M.Z[3] * W[3];
	}

	float Hub(const FBoden& B, float WX, float WY, float WZ, float NZ, float* FelsAus)
	{
		const float PX = WX * .01f, PY = WY * .01f;
		const float Rand0 = std::fmax(std::fabs(PX), std::fabs(PY));
		const float Aussen = Glatt(33.f, 35.6f, Rand0);
		float H = 0.f;
		if (Aussen < 1.f) { H += (LiesKlemm(B.Insel, PX / 72.f + .5f, PY / 72.f + .5f) * 40.f - 12.f) * (1.f - Aussen); }
		if (Aussen > 0.f || FelsAus != nullptr)
		{
			const float A = Rauschen3(PX * .11f, PY * .11f), D = Rauschen3(PX * .9f + 7.f, PY * .9f + 7.f);
			const float SL = 1.f - NZ;
			const float HZ = WZ + (A - .5f) * 70.f + (D - .5f) * 55.f;
			const float Ufer = Misch(1.f, Glatt(.50f, .63f, Rauschen3(PX * .013f + 5.f, PY * .013f + 5.f)), Aussen);
			float FE = std::fmax((1.f - Glatt(52.f, 92.f, HZ)) * Ufer, Glatt(.20f, .36f, SL + (D - .5f) * .14f));
			FE = std::fmax(FE, Glatt(.60f, .69f, Rauschen3(PX * .07f + 31.f, PY * .07f + 31.f)) * .9f);
			if (FelsAus != nullptr) { *FelsAus = FE; }
			if (Aussen > 0.f)
			{
				const float K = Misch(LiesKachel(B.Wald, PX / 32.f, PY / 32.f), LiesKachel(B.Fels, PX / 32.f, PY / 32.f), FE) * 40.f - 12.f;
				H += K * Glatt(-70.f, -25.f, WZ) * Aussen;
			}
		}
		return H;
	}

	FBodenPunkt Verschoben(const FBoden& B, double X, double Y, FZelle& M)
	{
		float W[4];
		Gewichte(B, X, Y, M, W);
		FBodenPunkt P;
		P.GrundZ = M.Z[0] * W[0] + M.Z[1] * W[1] + M.Z[2] * W[2] + M.Z[3] * W[3];
		float N[3];
		for (int32_t K = 0; K < 3; ++K) { N[K] = M.N[0][K] * W[0] + M.N[1][K] * W[1] + M.N[2][K] * W[2] + M.N[3][K] * W[3]; }
		const float Laenge = std::sqrt(N[0] * N[0] + N[1] * N[1] + N[2] * N[2]);
		P.NX = N[0] / Laenge; P.NY = N[1] / Laenge; P.NZ = N[2] / Laenge;
		P.Hub = Hub(B, static_cast<float>(X), static_cast<float>(Y), P.GrundZ, P.NZ, &P.Fels);

		// Nanite verschiebt im lokalen Raum der Landschaft (Skalierung 200, 200, 64) entlang der unskaliert gespeicherten Normale:
		// NaniteRasterizationCommon.ush, EvaluateDomain. In der Welt zeigt die Verschiebung deshalb nach N * Skalierung, am Hang also flacher als N.
		const float SX = static_cast<float>(B.Raster), SZ = static_cast<float>(B.SkalaZ);
		const float VX = P.NX * SX, VY = P.NY * SX, VZ = P.NZ * SZ;
		const float VL = std::sqrt(VX * VX + VY * VY + VZ * VZ);
		const float Lokal = (Klemme01(Mitte + P.Hub / (Magnitude * VL)) - Mitte) * Magnitude;
		P.Ort.X = X + static_cast<double>(N[0] * SX * Lokal);
		P.Ort.Y = Y + static_cast<double>(N[1] * SX * Lokal);
		P.Ort.Z = static_cast<double>(P.GrundZ + N[2] * SZ * Lokal);
		return P;
	}

	FBodenPunkt Oberflaeche(const FBoden& B, double X, double Y, FZelle& M)
	{
		double QX = X, QY = Y;
		FBodenPunkt Beste;
		double BesterFehler = 1e30;
		for (int32_t K = 0; K < 14; ++K)
		{
			const FBodenPunkt P = Verschoben(B, QX, QY, M);
			const double EX = X - P.Ort.X, EY = Y - P.Ort.Y, Fehler = EX * EX + EY * EY;
			if (Fehler < BesterFehler) { BesterFehler = Fehler; Beste = P; }
			if (Fehler < .01) { break; }                      // 1 mm
			const double Schritt = K < 5 ? 1.0 : .55;          // an Bruchkanten pendelt die Suche, dann gedämpft
			QX += EX * Schritt; QY += EY * Schritt;
		}
		Beste.Ort.X = X; Beste.Ort.Y = Y;
		return Beste;
	}

	FWelle See10(const FWellenTafel& G, float PX, float PY, float T, float U, float Richtung, float ZelleM)
	{
		FWelle E;
		const int32_t N = Grenze(G.Anzahl, 1, FWellenTafel::Hoechstens);
		const float Sturm = Glatt(G.SturmAb, G.SturmBis, U);
		E.HS = G.HsFaktor * U * Klemme01((U - G.HsAb) / G.HsSpanne) * (1.f + G.HsSturm * Sturm);
		const float LP = G.LpFaktor * std::pow(std::fmax(U, G.LpMin), G.LpHoch) * (1.f + G.LpSturm * Sturm);
		float Summe = 1e-5f, W[FWellenTafel::Hoechstens], J = 0.f;
		for (int32_t K = 0; K < N; ++K)
		{
			const float X = G.Laenge[K] / LP;
			W[K] = X * X * std::exp(-1.25f * X * X);
			Summe += W[K];
		}
		for (int32_t K = 0; K < N; ++K)
		{
			const float L = G.Laenge[K], DX = std::cos(Richtung + G.Drehung[K]), DY = std::sin(Richtung + G.Drehung[K]);
			const float KX = 6.2831853f / L, OM = std::sqrt(9.81f * KX);
			const float Feld = L * 2.4f, Zug = T * OM / KX * .5f / Feld, Salz = static_cast<float>(K) * 7.31f;
			const float A = E.HS * .25f * std::sqrt(2.f * W[K] / Summe) * Klemme01(L / (3.f * std::fmax(ZelleM, .001f)) - 1.f)
				* (.35f + 1.3f * Wert(PX / Feld - DX * Zug + Salz, PY / Feld - DY * Zug + Salz, 1048576));
			const float Phase = KX * (DX * PX + DY * PY) - OM * T + static_cast<float>(K) * 2.4f;
			const float S = std::sin(Phase), C = std::cos(Phase);
			E.DX += DX * A * C * G.Waagerecht;
			E.DY += DY * A * C * G.Waagerecht;
			E.DZ += A * S;
			E.SX += DX * A * KX * C;
			E.SY += DY * A * KX * C;
			J += A * KX * S;
		}
		const float Nenner = std::fmax(1.f - .85f * J, .35f);
		E.SX /= Nenner; E.SY /= Nenner;
		return E;
	}

	void FSeemaske::Lies(float PX, float PY, float& See, float& Abstand) const
	{
		const float X = (PX + 6047.f) / 9182.f * static_cast<float>(Breite) - .5f, Y = (PY + 4462.f) / 13262.f * static_cast<float>(Hoehe) - .5f;
		const float FX = std::floor(X), FY = std::floor(Y);
		const int32_t I0 = Grenze(static_cast<int32_t>(FX), 0, Breite - 1), I1 = Grenze(static_cast<int32_t>(FX) + 1, 0, Breite - 1);
		const int32_t J0 = Grenze(static_cast<int32_t>(FY), 0, Hoehe - 1), J1 = Grenze(static_cast<int32_t>(FY) + 1, 0, Hoehe - 1);
		const float A = X - FX, B = Y - FY;
		float Aus[2];
		for (int32_t K = 0; K < 2; ++K)
		{
			auto Hol = [&](int32_t I, int32_t J) { return static_cast<float>(Daten[(static_cast<int64_t>(J) * Breite + I) * 2 + K]); };
			Aus[K] = Misch(Misch(Hol(I0, J0), Hol(I1, J0), A), Misch(Hol(I0, J1), Hol(I1, J1), A), B) / 255.f;
		}
		See = Aus[0]; Abstand = Aus[1];
	}

	bool Wasserspiegel(const FSeemaske& M, const FWellenTafel& Tafel, double X, double Y, float T, float U, float Richtung, float& ZAus)
	{
		const float PX = static_cast<float>(X * .01), PY = static_cast<float>(Y * .01);
		float See = 1.f, Abstand = 1.f;
		if (M.Da()) { M.Lies(PX, PY, See, Abstand); }
		ZAus = 0.f;
		if (See < .5f) { return false; }
		// Das Netz verschiebt seine Punkte auch waagerecht: den Punkt suchen, der hier landet. Zelle klein, denn die Kamera ist nah.
		float QX = PX, QY = PY;
		for (int32_t K = 0; K < 4; ++K)
		{
			float S1 = 1.f, A1 = Abstand;
			if (M.Da()) { M.Lies(QX, QY, S1, A1); }
			const float Zahm = Misch(Tafel.ZahmMin, 1.f, Glatt(0.f, Tafel.ZahmBis, A1));
			const FWelle W = See10(Tafel, QX, QY, T, U, Richtung, .05f);
			ZAus = W.DZ * Zahm * 100.f;
			if (K == 3) { break; }
			QX = PX - W.DX * Zahm; QY = PY - W.DY * Zahm;
		}
		return true;
	}
}
