#include "BootUmfeld.h"

namespace BootKern
{
	bool WasserHoehe(const FSeegang& S, double X, double Y, double& Z)
	{
		Z = 0;
		if (S.Tafel == nullptr) { return false; }
		float H = 0;
		const bool bSee = SeeKern::Wasserspiegel(S.Maske, *S.Tafel, X * 100.0, Y * 100.0, S.Zeit, S.WindMs, S.WindRad, H);
		Z = H * .01;
		return bSee;
	}

	FV3 WasserTempo(const FSeegang& S, double X, double Y, double WellenAbMeter)
	{
		if (S.Tafel == nullptr) { return {}; }
		// Gerstner-Wellen: Tempo eines Wasserteilchens = zeitliche Ableitung seiner Verschiebung an seinem Ruheort
		const float Zelle = static_cast<float>(WellenAbMeter / 3.0), Dt = .04f;
		float QX = static_cast<float>(X), QY = static_cast<float>(Y);
		for (int K = 0; K < 2; ++K)
		{
			const SeeKern::FWelle W = SeeKern::See10(*S.Tafel, QX, QY, S.Zeit, S.WindMs, S.WindRad, .05f);
			QX = static_cast<float>(X) - W.DX; QY = static_cast<float>(Y) - W.DY;
		}
		const SeeKern::FWelle A = SeeKern::See10(*S.Tafel, QX, QY, S.Zeit - Dt, S.WindMs, S.WindRad, Zelle), B = SeeKern::See10(*S.Tafel, QX, QY, S.Zeit + Dt, S.WindMs, S.WindRad, Zelle);
		const double Je = .5 / Dt, Drift = .008 * S.WindMs;
		return { (B.DX - A.DX) * Je + Drift * std::cos(S.WindRad), (B.DY - A.DY) * Je + Drift * std::sin(S.WindRad), (B.DZ - A.DZ) * Je };
	}

	double WellenTempo(const FSeegang& S)
	{
		if (S.Tafel == nullptr) { return 0; }
		const SeeKern::FWellenTafel& G = *S.Tafel;
		const double Sturm = Stufe(G.SturmAb, G.SturmBis, S.WindMs), L = G.LpFaktor * std::pow(std::fmax(S.WindMs, G.LpMin), G.LpHoch) * (1.0 + G.LpSturm * Sturm);
		return std::sqrt(Erde * L / (2 * Pi));
	}

	void Fuelle(const FSeegang& S, const FBoot& Boot, FUmfeld& U, SeeKern::FZelle& Merker)
	{
		for (int I = 0; I < Stuecke; ++I)
		{
			const FStueck& T = Stueck[I]; const FV3 O = Boot.Welt({ T.X, T.Y, T.Z }); FProbe& P = U.Probe[I];
			P.bWasser = WasserHoehe(S, O.X, O.Y, P.WasserZ);
			P.BodenZ = -1e6; P.BodenN = { 0, 0, 1 };
			if (S.Boden == nullptr || !S.Boden->Da()) { continue; }
			const double Grund = SeeKern::GrundHoehe(*S.Boden, O.X * 100.0, O.Y * 100.0, Merker) * .01;
			P.BodenZ = Grund;
			if (Grund < O.Z - T.HalbH - .75) { continue; }                            // tief genug: die genaue Fläche (Hub bis 40 cm) ist hier unwichtig
			const SeeKern::FBodenPunkt B = SeeKern::Oberflaeche(*S.Boden, O.X * 100.0, O.Y * 100.0, Merker);
			P.BodenZ = B.Ort.Z * .01; P.BodenN = { B.NX, B.NY, B.NZ };
		}
		U.WasserTempo = WasserTempo(S, Boot.Ort.X, Boot.Ort.Y, 2.1);
		U.WellenTempo = WellenTempo(S);
	}
}
