#include "Feuer/KochKern.h"

#include <algorithm>
#include <cmath>

#pragma float_control(precise, on)

namespace KochKern
{
	namespace
	{
		double Klemm(double X, double A = 0, double B = 1) { return X < A ? A : (X > B ? B : X); }
		// Bräunung von Fisch beim Grillen: Reaktion erster Ordnung, 51,0 kJ/mol, Vorfaktor im Mittel der Arten mit wenig Fett (Food Sci. Technol. Res. 20, 2014)
		double Braunrate(double Grad) { return 6100.0 * std::exp(-51000.0 / (8.314 * (Grad + 273.15))); }
		constexpr double Sigma = 5.67e-8;
	}

	const FSorte Sorten[SortenZahl] = {
		{ "Barsch", .034, .22, .50, 3.75e6, 1.45, 60, 75, 1.0 },
		{ "Barschfilet", .010, .06, .50, 3.75e6, 1.0, 60, 72, 1.0 },
		{ "Hechtfilet", .018, .16, .50, 3.75e6, 1.0, 60, 72, 1.0 },
		{ "Hechtstück", .030, .28, .50, 3.75e6, 1.12, 60, 75, 1.0 },
		{ "Bockwurst", .030, .10, .42, 3.40e6, 1.75, 65, 92, 1.7 },
		{ "Bratwurst", .030, .11, .42, 3.40e6, 1.75, 70, 90, 1.5 },
		{ "Bratkäse", .020, .10, .35, 3.20e6, 1.1, 55, 90, 1.6 } };

	double FGargut::Kern() const { double K = T[1]; for (int I = 2; I < Knoten - 1; ++I) { K = std::min(K, T[I]); } return K; }
	double FGargut::Gar() const
	{
		const double Z = Sorten[Sorte].Gar;
		double S = 0;
		for (double X : T) { S += Klemm((X - (Z - 18)) / 18); }
		return std::max(S / Knoten, Klemm((KernMax - (Z - 18)) / 18));
	}
	FGargut Roh(int Sorte, double Dicke, double Masse, double Anfang)
	{
		FGargut G;
		G.Sorte = Sorte; G.Dicke = Dicke > 0 ? Dicke : Sorten[Sorte].Dicke; G.Masse = Masse > 0 ? Masse : Sorten[Sorte].Masse;
		for (double& X : G.T) { X = Anfang; }
		return G;
	}

	double Gare(FGargut& G, double Dt, const FSeite& Unten, const FSeite& Oben)
	{
		const FSorte& S = Sorten[G.Sorte];
		const double Dx = G.Dicke / (Knoten - 1), Alpha = S.Leit / S.Waerme * S.Form, Flaeche = G.Masse / (1050.0 * G.Dicke);
		const int N = std::max(1, static_cast<int>(std::ceil(Dt / std::min(.25, .3 * Dx * Dx / Alpha))));
		const double D = Dt / N;
		double Auf = 0;
		for (int K = 0; K < N; ++K)
		{
			double Neu[Knoten];
			for (int I = 1; I < Knoten - 1; ++I) { Neu[I] = G.T[I] + Alpha * D / (Dx * Dx) * (G.T[I - 1] - 2 * G.T[I] + G.T[I + 1]); }
			for (int Seite = 0; Seite < 2; ++Seite)
			{
				const FSeite& R = Seite == G.Unten ? Unten : Oben;
				const int I = Seite == 0 ? 0 : Knoten - 1, J = Seite == 0 ? 1 : Knoten - 2;
				const double Ts = G.T[I];
				const double Ein = R.H * (R.T - Ts) + R.Strahlung - .9 * Sigma * std::pow(Ts + 273.15, 4) * (R.Strahlung > 0 ? 1.0 : 0.0);
				// Solange die Oberfläche feucht ist, hält verdampfendes Wasser sie knapp über 100 Grad
				const double Dampf = 1400.0 * std::max(0.0, Ts - 99.0) * std::sqrt(std::max(0.0, G.Nass[Seite])) + 18.0 * std::max(0.0, Ts - 45.0) * G.Nass[Seite] * .25;
				G.Nass[Seite] = Klemm(G.Nass[Seite] - Dampf * D / 2.26e6 / .32 + (G.T[J] > 60 ? .00025 : .0001) * (1 - G.Nass[Seite]) * D);
				const double Kruste = 1 - .68 * (1 - G.Nass[Seite]);            // trockene Kruste leitet schlechter und wird deshalb heißer
				Neu[I] = Ts + 2 * D / (S.Waerme * Dx) * (Ein - Dampf + S.Leit * S.Form * Kruste * (G.T[J] - Ts) / Dx);
				Neu[J] -= Alpha * D / (Dx * Dx) * (1 - Kruste) * (Ts - G.T[J]);
				Neu[I] = std::min(Neu[I], std::max(R.T, 400.0));
				if (Ts > 95) { G.Braun[Seite] += Braunrate(Ts) * S.Braun * (1 - .8 * G.Nass[Seite]) * D; }
				Auf += Ein * Flaeche * D;
			}
			for (int I = 0; I < Knoten; ++I) { G.T[I] = Neu[I]; }
		}
		G.Zeit += Dt;
		G.KernMax = std::max(G.KernMax, G.Kern());
		double Zuviel = 0;
		for (int I = 2; I < Knoten - 2; ++I) { Zuviel += std::max(0.0, G.T[I] - S.Trocken) / (Knoten - 4); }
		G.Saft = Klemm(G.Saft - Zuviel * Dt / 5200.0);
		return Dt > 0 ? Auf / Dt : 0;
	}

	const char* Zustand(const FGargut& G)
	{
		const double B = std::max(G.Braun[0], G.Braun[1]);
		if (B > 2.4) { return "verbrannt"; }
		if (!G.Fertig()) { return G.KernMax < 30 ? "roh" : (G.KernMax < 48 ? "noch glasig" : "fast gar"); }
		if (B > 1.4) { return "sehr dunkel, aber gar"; }
		if (G.Saft < .5) { return "gar, aber trocken"; }
		return std::min(G.Braun[0], G.Braun[1]) > .3 ? "goldbraun und gar" : "gar";
	}
	double Guete(const FGargut& G)
	{
		const auto Seite = [](double B) { return B < .5 ? .55 + .9 * B : (B < 1.0 ? 1.0 : std::max(0.0, 1.0 - (B - 1.0) / 1.5)); };
		return Klemm(G.Gar()) * .5 * (Seite(G.Braun[0]) + Seite(G.Braun[1])) * (.4 + .6 * G.Saft);
	}

	void FPfanne::Schritt(double Dt, const FeuerKern::FHitze& H, double Luft, double Entzug)
	{
		const double A = 3.14159265 * Radius * Radius;
		const int N = std::max(1, static_cast<int>(std::ceil(Dt / .5)));
		for (int K = 0; K < N; ++K)
		{
			const double Tk = Temp + 273.15, Gas = H.Gas - 273.15;
			const double Ein = A * (.9 * H.StrahlungKw * 1000.0 + (H.bFlamme ? 32.0 : 16.0) * (Gas - Temp));
			const double Aus = A * (2 * .85 * Sigma * (std::pow(Tk, 4) - std::pow(Luft, 4)) + 14.0 * (Tk - Luft));
			Temp += (Ein - Aus - Entzug) * (Dt / N) / (Masse * Waerme + Oel * 1.9);
			Temp = Klemm(Temp, Luft - 273.15, 700);
		}
		Rauch = Oel > 0 ? Klemm((Temp - 205) / 60) : 0;                    // Rapsöl raucht ab rund 205 Grad
		if (Temp > 230) { Oel = std::max(0.0, Oel - (Temp - 230) * .0004 * Dt); }
	}
	FSeite FPfanne::Boden() const { return { Oel > 1 ? 200.0 : 100.0, Temp, 0 }; }

	void FTopf::Schritt(double Dt, const FeuerKern::FHitze& H, double Luft, double ZusatzWatt)
	{
		constexpr double A = .0269;                                        // Boden des 18,5-cm-Topfs, die Wand nimmt noch einmal so viel heiße Luft mit
		const int N = std::max(1, static_cast<int>(std::ceil(Dt / 1.0)));
		for (int K = 0; K < N; ++K)
		{
			const double D = Dt / N, C = Wasser * 4186.0 + Masse * 900.0, Gas = H.Gas - 273.15;
			const double Ein = ZusatzWatt + A * (.75 * H.StrahlungKw * 1000.0 + (H.bFlamme ? 24.0 : 12.0) * std::max(-50.0, Gas - Temp));
			const double Aus = (bDeckel ? .45 : 1.0) * (.9 * (Temp - (Luft - 273.15)) + 260.0 * std::pow(Klemm((Temp - 40) / 60), 3)) ;
			const double P = Ein - Aus;
			if (Temp >= 99.9 && P > 0) { Temp = 100; Wasser = std::max(0.0, Wasser - P * D / 2.26e6 * (bDeckel ? .6 : 1.0)); Kocht = std::min(1.0, Kocht + D / 8); }
			else { Temp = Klemm(Temp + P * D / std::max(150.0, C), Luft - 273.15, Wasser > .01 ? 100.0 : 500.0); Kocht = Temp > 97 ? Kocht : std::max(0.0, Kocht - D / 5); }
			if (Nudeln > 0 && Temp > 92) { Nudeln += D; }
		}
	}

	void FKocher::Schritt(double Dt, double Wind)
	{
		if (!bAn) { Leistung = ZumTopf = 0; return; }
		Leistung = 1400.0;                                                  // 100 ml in 25 Minuten = 3,1 g/min bei 26,8 MJ/kg
		Spiritus -= Leistung * Dt / 26.8e6 * 1000.0 / .81 * 1.0;           // ml
		ZumTopf = Leistung * .42 * std::exp(-.10 * Wind);
		if (Spiritus <= 0) { Spiritus = 0; bAn = false; }
	}

	FSeite AmStock(const FeuerKern::FHitze& H, bool bZumFeuer)
	{
		return { H.bFlamme ? 30.0 : 18.0, H.Gas - 273.15, 1000.0 * H.StrahlungKw * (bZumFeuer ? 1.0 : .22) + 390.0 };
	}
}
