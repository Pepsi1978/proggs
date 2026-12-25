#include "UntergrundKern.h"

#include <cmath>

#include "SeeKern.h"

namespace UntergrundKern
{
	namespace
	{
		inline float Klemme01(float X) { return X < 0.f ? 0.f : (X > 1.f ? 1.f : X); }
		inline float Misch(float A, float B, float T) { return A + (B - A) * T; }
		inline float Groesser(float A, float B) { return A > B ? A : B; }
		using SeeKern::Glatt;

		/** n.f im Material: fünf Oktaven */
		float Rauschen5(float X, float Y)
		{
			float A = .5f, S = 0.f;
			for (int K = 0; K < 5; ++K) { S += A * SeeKern::Rauschen(X, Y); X = X * 2.03f + 17.1f; Y = Y * 2.03f + 17.1f; A *= .5f; }
			return S;
		}
		/** Bilinear mit Randklemmung; Hol(I, J) liefert den Wert 0..1 */
		template <typename F> float Lies(float U, float V, int B, int H, F Hol)
		{
			const float X = U * static_cast<float>(B) - .5f, Y = V * static_cast<float>(H) - .5f, FX = std::floor(X), FY = std::floor(Y);
			const auto G = [](int I, int N) { return I < 0 ? 0 : (I >= N ? N - 1 : I); };
			const int I0 = G(static_cast<int>(FX), B), I1 = G(static_cast<int>(FX) + 1, B), J0 = G(static_cast<int>(FY), H), J1 = G(static_cast<int>(FY) + 1, H);
			return Misch(Misch(Hol(I0, J0), Hol(I1, J0), X - FX), Misch(Hol(I0, J1), Hol(I1, J1), X - FX), Y - FY);
		}
	}

	float FAnteile::Beste() const { return W[Art()]; }
	int FAnteile::Art() const { int B = 0; for (int K = 1; K < ArtZahl; ++K) { if (W[K] > W[B]) { B = K; } } return B; }

	FAnteile Bestimme(const FKarten& Ka, double X, double Y, float WZ, float NZ)
	{
		const float PX = static_cast<float>(X * .01), PY = static_cast<float>(Y * .01);
		const auto R = [PX, PY](float S, float V = 0.f) { return Rauschen5(PX * S + V, PY * S + V); };
		const float Sl = 1.f - NZ, A = R(.11f), D = R(.9f, 7.f), Q = R(3.1f), E = R(11.7f);
		// verwackelter Ort, damit Kartenränder nicht glatt wirken
		const float MX = PX + (R(1.3f, 3.f) - .48f) * 1.5f + (R(6.f, 13.f) - .48f) * .35f, MY = PY + (R(1.3f, 91.f) - .48f) * 1.5f + (R(6.f, 57.f) - .48f) * .35f;
		const float Rand = Groesser(std::fabs(PX), std::fabs(PY)), Aussen = Glatt(33.f, 35.6f, Rand), Ri = Glatt(44.f, 49.f, Rand);

		float WmR = .7f, WmB = 0.f, WmA = 0.f;
		if (Ka.Welt != nullptr)
		{
			const float U = (MX * .55f + PX * .45f + 6047.f) / 9182.f, V = (MY * .55f + PY * .45f + 4462.f) / 13262.f;
			const auto Bits = [&Ka, U, V](int Ab, int Maske) { return Lies(U, V, Ka.WeltB, Ka.WeltH, [&Ka, Ab, Maske](int I, int J) { return static_cast<float>((Ka.Welt[static_cast<int64_t>(J) * Ka.WeltB + I] >> Ab) & Maske) / static_cast<float>(Maske); }); };
			WmR = Bits(0, 7); WmB = Bits(3, 7) * Aussen; WmA = Bits(6, 3) * Aussen;
		}
		float Zo[4] = {}, StR = WmR * .8f, StB = WmR * .9f;
		const float Rn = Glatt(1200.f, 1290.f, Rand);
		if (Ka.Nah != nullptr && Rn < 1.f)
		{
			const auto Kanal = [&Ka, MX, MY](int C) { return Lies(MX / 2600.f + .5f, MY / 2600.f + .5f, Ka.NahN, Ka.NahN, [&Ka, C](int I, int J) { return static_cast<float>(Ka.Nah[(static_cast<int64_t>(J) * Ka.NahN + I) * 2 + C]) / 255.f; }); };
			StR = Misch(Kanal(0), StR, Rn);
			StB = Misch(Kanal(1), StB, Rn);
		}
		if (Ka.Insel != nullptr && Ri < 1.f)
		{
			const auto Kanal = [&Ka](float QX, float QY, int C) { return Lies(QX / 100.f + .5f, QY / 100.f + .5f, Ka.InselN, Ka.InselN, [&Ka, C](int I, int J) { return static_cast<float>(Ka.Insel[(static_cast<int64_t>(J) * Ka.InselN + I) * 6 + C]) / 255.f; }); };
			for (int C = 0; C < 4; ++C) { Zo[C] = Kanal(PX, PY, C) * (1.f - Aussen); }
			StR = Misch(Kanal(MX, MY, 4), StR, Ri);
			StB = Misch(Kanal(MX, MY, 5), StB, Ri);
		}
		const float Frei = 1.f - Groesser(Zo[1], Groesser(Zo[2], Zo[3]));
		const float Hz = WZ + (A - .5f) * 70.f + (D - .5f) * 55.f + (Q - .5f) * 30.f + (E - .5f) * 16.f - Zo[0] * 230.f + Zo[1] * 55.f + Zo[2] * 70.f + Zo[3] * 60.f;
		const float Uf = Misch(1.f, Glatt(.50f, .63f, R(.013f, 5.f)), Aussen);
		float Fels = Groesser((1.f - Glatt(52.f, 92.f, Hz)) * Uf, Glatt(.20f, .36f, Sl + (D - .5f) * .14f + (E - .5f) * .05f));
		Fels = Groesser(Fels, Glatt(.60f, .69f, R(.07f, 31.f) + (Q - .5f) * .06f) * .9f * (1.f - StR * .6f) * Frei);
		float Nadel = Glatt(.80f, 1.38f, StR + (Q - .5f) * .55f + (E - .5f) * .45f) * (1.f - Fels * .75f) * (1.f - .55f * Zo[1]) * (1.f - .8f * Zo[2]);
		const float Rest = 1.f - Nadel, Land = Rest * (1.f - Fels);
		float Stein = Rest * Fels, Erde = Land * Glatt(.30f, .75f, StB + (D - .5f) * .5f + (E - .5f) * .3f), Polster = Land - Erde;
		float Wiese = Groesser(Glatt(.35f, .62f, WmA + (D - .5f) * .35f + (Q - .5f) * .2f), Aussen * (1.f - Glatt(45.f, 135.f, WZ + (D - .5f) * 60.f + (Q - .5f) * 30.f))) * (1.f - Fels);
		const float Weg = WZ >= 6.f ? Glatt(.42f, .60f, WmB + (D - .5f) * .18f + (E - .5f) * .10f) : 0.f;
		Wiese *= 1.f - Weg;
		const float Uebrig = 1.f - Groesser(Wiese, Weg);
		Stein *= Uebrig; Nadel *= Uebrig; Erde *= Uebrig; Polster *= Uebrig;
		// nur für den Klang: Seggen sind im Material Moos mit Gras darauf, Lager und Pfad festgetretene Erde
		const float Seggen = Polster * Zo[2], Tritt = Zo[3] * (Polster + Nadel);
		FAnteile An;
		An.W[Granit] = Stein;
		An.W[Moos] = (Polster - Seggen) * (1.f - Zo[3]);
		An.W[Waldboden] = Erde + Tritt;
		An.W[Nadeln] = Nadel * (1.f - Zo[3]);
		An.W[Gras] = Wiese + Seggen;
		An.W[Schotter] = Weg;
		float Summe = 1e-5f;
		for (const float W : An.W) { Summe += W; }
		for (float& W : An.W) { W = Klemme01(W / Summe); }
		return An;
	}
}
