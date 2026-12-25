#include "FeuerKern.h"

#include <algorithm>
#include <cmath>

#pragma float_control(precise, on)

namespace FeuerKern
{
	namespace
	{
		constexpr double Pi = 3.14159265358979, Sigma = 5.67e-11;      // kW/m2K4
		constexpr double HuGas = 12.5e3, HuKohle = 26.0e3;             // kJ/kg: Gase im offenen Feuer (Luke), Kohle (ein Teil geht als CO unverbrannt weg)
		constexpr double WasserW = 3200.0;                             // kJ/kg: verdampfen und den Dampf bis 400 Grad mitheizen
		constexpr double Hg = 1000.0;                                  // kJ/kg: trockenes Holz bis zum Ausgasen
		constexpr double FeuchteNorm = .15;
		constexpr double QVoll = 60.0, QVerlust = 8.0;                 // kW/m2: Wärmestrom im gut brennenden Stapel und Abstrahlung der Oberfläche
		constexpr double GasAus = 1.0e-3, GasVoll = 1.9e-3;            // kg/m2s: darunter keine Flamme, darüber volle Flamme (über den ganzen Umfang gemittelt)

		double Klemm(double X, double A = 0, double B = 1) { return X < A ? A : (X > B ? B : X); }
		double Glatt(double A, double B, double X) { const double T = Klemm((X - A) / (B - A)); return T * T * (3 - 2 * T); }
		double Misch(double A, double B, double T) { return A + (B - A) * T; }
	}

	const FHolzart Arten[ArtZahl] = {
		// Licht: Lux in 1 m nach Hoare (Kiefer 20, Fichte 23, Birke 46), verteilt auf die gerechnete Leistung eines gleichen Feuers
		{ "Kiefer", 460, 2.6, 1.0, 1.0, .20, .004 },
		{ "Fichte", 410, 2.9, 2.2, 1.0, .20, .004 },
		{ "Birke", 570, 5.6, .45, 1.15, .19, .005 } };
	const char* const FormNamen[FormZahl] = { "Rundholz", "Scheit", "Stock", "Reisig", "Zapfen", "Zunder" };

	double Leuchtdichte(double T) { return T < 700 ? 0.0 : std::exp(25.13 - 24130.0 / T); }
	double Flammenhoehe(double Kw, double D) { return Kw <= 0 ? 0.0 : std::max(.235 * std::pow(Kw, .4) - 1.02 * D, .05 * std::pow(Kw, .4)); }
	double Flackertakt(double D) { return 1.5 / std::sqrt(std::max(.01, D)); }
	double Rueckgang(double Dicke) { return 2.2e-6 * std::pow(std::max(.002, Dicke), -.6); }
	double WindNeigung(double Wind, double Gas, double D)
	{
		const double U = Wind / std::pow(std::max(1e-6, 9.81 * Gas * D / 1.25), 1.0 / 3.0);
		// Die Formel gilt ab U = 1 und springt dort mit unendlicher Steigung los; darunter und im Anlauf weich
		return U <= .4 ? .25 * U : std::acos(1.0 / std::sqrt(std::max(1.0, U))) + Misch(.25 * U, 0.0, Glatt(.4, 2.2, U));
	}
	double Anbrennzeit(double Q, double Dichte, double Feuchte, double Dicke)
	{
		if (Q <= 11.5) { return 1e9; }
		return 130.0 * std::pow(Dichte, .73) / std::pow(Q - 11.0, 1.82) * (1.0 + 4.0 * Feuchte) * Klemm(Dicke / .02, .08, 1.0);
	}

	double FScheit::Flaeche() const { return Pi * Dicke * Laenge * Anzahl; }
	double FScheit::DickeJetzt() const
	{
		if (Holz0 <= 0) { return 0; }
		// Kohle schrumpft beim Ausgasen auf rund 70 % des Durchmessers und brennt dann von außen ab
		const double KohleVoll = Arten[Art].Kohle * Holz0, V = Holz / Holz0 + .5 * Klemm(Kohle / std::max(1e-9, KohleVoll), 0, 1);
		return Dicke * std::sqrt(Klemm(V, .02, 1.0));
	}

	FScheit Stueck(int Art, int Form, double Laenge, double Dicke, double Feuchte, int Anzahl)
	{
		FScheit S;
		S.Art = Art; S.Form = Form; S.Laenge = Laenge; S.Dicke = Dicke; S.Anzahl = Anzahl;
		const double Voll = Form == Zapfen ? .55 : 1.0;                // Zapfen: halb Luft
		S.Holz0 = S.Holz = Arten[Art].Dichte * Pi * .25 * Dicke * Dicke * Laenge * Anzahl * Voll;
		S.Wasser = S.Holz * Feuchte;
		return S;
	}

	// -------------------------------------------------------------------------------------------------------------------

	double FFeuer::Zufall()
	{
		Z ^= Z << 13; Z ^= Z >> 17; Z ^= Z << 5;
		return (Z >> 8) / 16777216.0;
	}

	int FFeuer::Lege(FScheit S)
	{
		S.Nr = NaechsteNr++;
		S.Alter = 0;
		if (S.Platz < 0) { S.Platz = FreierPlatz(Holz, S.Form, S.Dicke); }
		if (Glueht()) { Stoss += 6 + 40 * GlutDeckung() * Klemm(S.Masse() / 1.5, .1, 1.5); Glut.Decke *= .8; }       // Aufprall wirbelt Funken auf
		Holz.push_back(S);
		return S.Nr;
	}
	bool FFeuer::Nimm(int Nr, FScheit& Aus)
	{
		for (size_t I = 0; I < Holz.size(); ++I)
		{
			if (Holz[I].Nr != Nr) { continue; }
			Aus = Holz[I];
			Aus.Platz = -1;
			Holz.erase(Holz.begin() + static_cast<std::ptrdiff_t>(I));
			return true;
		}
		return false;
	}

	double FFeuer::ZuendChance(const FUmwelt& U) const
	{
		double Beste = 0;
		for (const FScheit& S : Holz)
		{
			if (S.Form != Zunder || S.Holz < .3 * S.Holz0) { continue; }
			// Trockene Birkenrinde fängt nach wenigen Schlägen, feuchte kaum; Wind bläst den Funken aus, Regen löscht ihn
			const double Trocken = 1.0 - Glatt(.12, .40, S.Feuchte()), W = WindAmFeuer(U);
			Beste = std::max(Beste, .38 * Trocken * (1.0 - .8 * Glatt(.8, 3.0, W)) * std::exp(-U.RegenMmh / 6.0));
		}
		return Beste;
	}
	bool FFeuer::Schlage(const FUmwelt& U)
	{
		if (Zufall() >= ZuendChance(U)) { return false; }
		FScheit* Beste = nullptr;
		for (FScheit& S : Holz) { if (S.Form == Zunder && S.Holz >= .3 * S.Holz0 && (Beste == nullptr || S.Feuchte() < Beste->Feuchte())) { Beste = &S; } }
		if (Beste == nullptr) { return false; }
		Beste->Anbrand = 1; Beste->Brand = .5; Beste->Flamme = .5; Beste->Temp = 650;
		return true;
	}
	void FFeuer::Zuende()
	{
		for (FScheit& S : Holz) { if (S.Dicke < .03) { S.Anbrand = 1; S.Brand = std::max(S.Brand, .5); S.Flamme = 1; S.Temp = 700; } }
	}
	void FFeuer::Schuere()
	{
		const double Deckung = GlutDeckung();
		Glut.Decke = std::min(Glut.Decke, .08);
		for (FScheit& S : Holz)
		{
			// Lose Kohle fällt von den Scheiten ins Bett, halb verbrannte Stücke rutschen in die Mitte
			const double Ab = S.Kohle * Misch(.15, .7, S.Verkohlung());
			S.Kohle -= Ab; Glut.Kohle += Ab;
			if (S.Temp > 700 && Glut.Temp < S.Temp) { Glut.Temp = Misch(Glut.Temp, S.Temp, Klemm(Ab / std::max(.01, Glut.Kohle))); }
		}
		if (Glut.Temp > 750) { Stoss += 30 + 160 * Deckung; Glut.Temp = std::min(1250.0, Glut.Temp + 60); }
	}
	void FFeuer::Loesche(double Liter)
	{
		double E = Liter * 2600.0;                                     // kJ, die das Wasser aufnimmt
		const double Bett = Glut.Kohle * 1.4 * std::max(0.0, Glut.Temp - 360);
		const double T = Klemm(E / std::max(1.0, Bett + 30));
		Glut.Temp = Misch(Glut.Temp, 360, T); Glut.Decke = std::max(Glut.Decke, .6 * T);
		for (FScheit& S : Holz) { S.Nass += .5 * Liter / static_cast<double>(Holz.size()); S.Flamme *= 1 - T; S.Temp = Misch(S.Temp, 360, T); S.Anbrand *= 1 - T; }
		DampfGs += 200 * std::min(1.0, Liter);
	}

	void FFeuer::RaeumeReste()
	{
		for (size_t I = Holz.size(); I-- > 0;)
		{
			FScheit& S = Holz[I];
			if (S.Flamme > .05 || S.Verkohlung() < .7) { continue; }
			Glut.Kohle += S.Kohle + S.Holz * Arten[S.Art].Kohle;
			Glut.Asche += S.Asche + .01 * S.Holz0;
			Holz.erase(Holz.begin() + static_cast<std::ptrdiff_t>(I));
		}
	}

	double FFeuer::GlutDeckung() const { return 1.0 - std::exp(-Glut.Kohle / (1.5 * Pi * Grube.Radius * Grube.Radius)); }      // 1,5 kg/m2 = geschlossene Schicht
	double FFeuer::Takt() const { return Flackertakt(DFlamme); }
	double FFeuer::Neigung(const FUmwelt& U) const
	{
		const double A = Pi * .25 * DFlamme * DFlamme;
		return std::min(1.35, WindNeigung(WindAmFeuer(U), std::max(.004, PFlamme / HuGas / std::max(1e-4, A)), DFlamme));
	}
	double FFeuer::KerzenGlut() const
	{
		// Sichtbar glühen nur die Spalten und die frisch angeblasenen Kohlen
		const double A = Pi * Grube.Radius * Grube.Radius;
		double Cd = Leuchtdichte(Glut.Temp) * A * GlutDeckung() * .45 * (1 - .92 * Glut.Decke);
		for (const FScheit& S : Holz) { if (S.Kohle > .002) { Cd += Leuchtdichte(S.Temp) * S.Laenge * S.DickeJetzt() * .25 * (1 - .6 * S.Flamme); } }
		return Cd;
	}
	double FFeuer::Brennstoff() const
	{
		double M = Glut.Kohle;
		for (const FScheit& S : Holz) { M += S.Holz + S.Kohle; }
		return M;
	}
	double FFeuer::StrahlungAuf(double R) const
	{
		// Rund 30 % der Flammenleistung wird gestrahlt, Glut strahlt die Hälfte, davon das meiste nach oben
		return (.30 * PFlamme + .5 * PGlut * .6) / (4 * Pi * std::max(.09, R * R));
	}

	void FFeuer::Schritt(double Dt, const FUmwelt& U)
	{
		Dt = std::max(0.0, Dt);
		const int N = std::max(1, static_cast<int>(std::ceil(Dt / .5)));
		for (int I = 0; I < N; ++I) { Teilschritt(Dt / N, U); }
	}

	void FFeuer::Teilschritt(double Dt, const FUmwelt& U)
	{
		if (Dt <= 0) { return; }
		const double W = WindAmFeuer(U), Regen = U.RegenMmh / 3600.0;  // kg/m2s
		const double Luftzug = std::sqrt(1.0 + W) * Grube.Zug;          // Kohle: Umsatz wächst mit der Wurzel des Windes
		const double Tempo = (1.0 + .12 * std::sqrt(W)) * (.7 + .3 * Grube.Zug);
		const double Bodenflaeche = Pi * Grube.Radius * Grube.Radius, Hell = std::cos(std::min(1.2, .6 * Neigung(U)));

		// ----- Glutbett -----
		double Dach = 0;                                               // aufliegende Scheite werfen die Strahlung der Glut zurück
		for (const FScheit& S : Holz) { Dach += S.DickeJetzt() * S.Laenge * std::min(S.Anzahl, 8) / Bodenflaeche; }
		const double Deckung = GlutDeckung();
		const double Heiss = Glatt(620, 900, Glut.Temp);
		const double KBett = std::min(1.9e-3 * Luftzug * (1 - .85 * Glut.Decke) * Heiss * Deckung * Bodenflaeche * Dt, Glut.Kohle);
		Glut.Kohle -= KBett;
		const double PBett = KBett / Dt * HuKohle;
		{
			// Gleichgewicht: Abbrand + Rückstrahlung der Flamme = Abstrahlung + Konvektion + Verdunsten des Regens
			const double Qein = Deckung > .002 ? PBett / (Deckung * Bodenflaeche) : 0.0, QFlamme = 16.0 * (1 - std::exp(-PFlamme / 6.0));
			const double Duenn = 1 - Deckung, Qaus = Regen * 2600.0 * (1 - .4 * Klemm(PFlamme / 20.0)) + 11.0 * Duenn * Duenn;      // vereinzelte Kohlen kühlen am Boden aus
			const double Isol = (1 - .88 * Glut.Decke) * (1 - .25 * Klemm(PFlamme / 5.0)) * (1 - .45 * Klemm(Dach));
			double Tg = Glut.Temp;
			for (int I = 0; I < 3; ++I)
			{
				const double F = Isol * (Sigma * .9 * (std::pow(Tg, 4) - std::pow(U.Luft, 4)) + .012 * (1 + W) * (Tg - U.Luft)) - Qein - QFlamme + Qaus;
				const double D = Isol * (4 * Sigma * .9 * Tg * Tg * Tg + .012 * (1 + W));
				Tg = Klemm(Tg - F / D, U.Luft, 1215);
			}
			const double Traege = (25.0 + 260.0 * std::min(1.0, Glut.Kohle / .5) + 120 * Glut.Decke) / (Tg > Glut.Temp ? 1.6 : 1.0);
			Glut.Temp += (Tg - Glut.Temp) * (1 - std::exp(-Dt / Traege));
		}
		// Asche legt sich auf die Glut; Wind über 2 m/s am Feuer bläst sie weg
		Glut.Decke += Dt * ((1 - Glut.Decke) / 1500.0 * (.3 + .7 * Heiss) - Glut.Decke * Glatt(1.5, 5, W) / 90.0);
		Glut.Decke = Klemm(Glut.Decke, 0, .97);

		// ----- Scheite -----
		double GasSumme = 0, GasFlamme = 0, KohleSumme = 0, WasserSumme = 0, P = 0, Cd = 0, FlaecheAn = 0, RauchNeu = 0, FunkenNeu = 0;
		const double QGlut = .62 * Sigma * std::pow(Glut.Temp, 4) * Deckung * (1 - .75 * Glut.Decke);
		const bool bOffen = PFlamme > .03;
		double Gluehen = 0;                                            // glühende Flanken der Nachbarn strahlen einander an
		for (const FScheit& S : Holz) { if (S.Kohle > .002 && S.Form < Reisig) { Gluehen += Sigma * std::pow(S.Temp, 4) * S.Brand; } }
		for (FScheit& S : Holz)
		{
			const FHolzart& H = Arten[S.Art];
			const double A = S.Flaeche(), Rest = S.Holz0 > 0 ? S.Holz / S.Holz0 : 0;
			S.Alter += Dt;
			// Regen trifft den Grundriss, unter der Flamme verdunstet ein Teil vorher
			S.Nass = std::min(.25 * S.Holz0 + .02, S.Nass + Regen * S.Dicke * S.Laenge * std::min(S.Anzahl, 6) * (1 - .4 * Klemm(PFlamme / 20.0)) * Dt);

			// Wärmestrom in der brennenden Zone: Glut von unten, fremde Flammen, eigene Flamme und eigene Glut
			const double PFremd = std::max(0.0, PFlamme - S.Leistung);
			const double Huelle = 1 - std::exp(-PFremd / (26.0 * A + .02));   // Anteil des Stücks, den fremde Flammen umspülen
			const double Hoch = S.Platz == Querplatz ? .45 : (S.Platz >= 2 ? .75 : 1.0);      // obere Lage sieht weniger Glut
			const double QE = (11.0 + 19.0 * Glatt(.035, .010, S.Dicke)) * S.Flamme;       // dünne Stücke brennen allein weiter, dicke nicht
			double Q = Hoch * QGlut + 21.0 * Hell * std::min(1.0, Huelle / std::max(.05, S.Brand)) + QE + (S.Kohle > .002 ? .05 * Sigma * std::pow(S.Temp, 4) : 0.0)
				+ .11 * std::min(60.0, Gluehen - (S.Kohle > .002 && S.Form < Reisig ? Sigma * std::pow(S.Temp, 4) * S.Brand : 0.0));
			double QOrt = Hoch * QGlut + 35.0 * Hell * (1 - std::exp(-PFremd / .12));      // dort, wo die Flamme das Stück gerade berührt
			if (S.Nass > 1e-5)                                             // zuerst muss die nasse Oberfläche trocknen
			{
				const double Weg = std::min(S.Nass, .7 * Q * A / WasserW * Dt);
				S.Nass -= Weg; WasserSumme += Weg;
				Q -= std::min(.6 * Q, Weg * WasserW / A / Dt);
				const double Rest_ = Misch(.35, 1.0, std::exp(-S.Nass / (A * .05)));
				Q *= Rest_; QOrt *= Rest_;
			}

			// Trocknen im Innern und Anbrennen
			const double M = S.Holz > 1e-6 ? S.Wasser / S.Holz : 0;
			if (S.Wasser > 0)
			{
				const double Weg = std::min(S.Wasser, .10 * std::max(0.0, Misch(QOrt, Q, S.Brand) - 1.5) * A * std::max(S.Brand, Huelle) / WasserW * std::min(1.0, M / .1) * Dt);
				S.Wasser -= Weg; WasserSumme += Weg;
			}
			if (S.Anbrand < 1) { S.Anbrand = Klemm(S.Anbrand + (QOrt > 11.5 ? Dt / Anbrennzeit(QOrt, H.Dichte, M, S.Dicke) : -Dt / 300.0)); }
			else if (S.Brand < 1)                                          // das Feuer läuft vom ersten Fleck über das ganze Stück
			{
				const double Laeuft = (22.0 + 5500.0 * std::pow(S.Dicke, 1.5)) * (1 + 2 * M);
				S.Brand = std::min(1.0, S.Brand + std::max(.08, S.Brand) * Glatt(7, 26, Q) * Dt / Laeuft);
			}

			// Ausgasen: Rückgang der Oberfläche nach der Stapelformel, mal Wärmestrom, mal Feuchte
			double Gas = 0;
			if (S.Anbrand >= 1 && S.Holz > 0)
			{
				const double Antrieb = Klemm((Q - QVerlust) / (QVoll - QVerlust), 0, 1.25), Feucht = (Hg + FeuchteNorm * WasserW) / (Hg + M * WasserW);
				const double Weg = std::min(S.Holz, H.Dichte * Rueckgang(S.Dicke) * A * S.Brand * std::sqrt(std::max(.004, Rest)) * Antrieb * Feucht * Tempo * (S.Form == Zapfen ? .55 : 1.0) * Dt);
				const double Mit = std::min(S.Wasser, Weg * M);
				S.Holz -= Weg; S.Wasser -= Mit; WasserSumme += Mit;
				S.Kohle += Weg * H.Kohle; S.Asche += Weg * H.Asche;
				Gas = Weg * (1 - H.Kohle);
				if (S.Holz < .004 * S.Holz0) { S.Kohle += S.Holz * H.Kohle; S.Holz = 0; }
			}
			// Flamme: genug Gas, eine Zündquelle und nicht ausgeblasen. Dampf verdünnt das Gas.
			const double Dichte = Gas / Dt / (A * S.Brand * std::sqrt(std::max(.05, Rest))) / (1.0 + .9 * std::max(0.0, M - .15));
			const bool bZuend = S.Flamme > .02 || bOffen || Glut.Temp * Deckung > 640;
			const double Ausblasen = Glatt(1.6, 2.6, W / std::max(.25, 1.35 * std::pow(std::max(.02, PFlamme), .3)));
			const double Ziel = bZuend ? Glatt(GasAus, GasVoll, Dichte) * (1 - Ausblasen) : 0.0;
			S.Flamme += (Ziel - S.Flamme) * (1 - std::exp(-Dt / (Ziel > S.Flamme ? 4.0 : 3.0 + 900.0 * S.Dicke * (1 - Ausblasen))));
			if (S.Flamme < .004) { S.Flamme = 0; }
			S.Leistung = Gas / Dt * HuGas * S.Flamme;
			P += S.Leistung;
			Cd += S.Leistung * H.CdJeKw * Klemm(1.25 - 1.3 * M, .35, 1.15);           // feuchtes Holz: kältere, dunklere Flamme
			GasSumme += Gas; GasFlamme += Gas * S.Flamme;
			RauchNeu += H.Rauch * (Gas * S.Flamme * (3.0 + 12.0 * Glatt(.18, .5, M)) + Gas * (1 - S.Flamme) * 55.0);
			if (S.Flamme > .05) { FlaecheAn += S.Dicke * S.Laenge * std::min(S.Anzahl, 12) * S.Flamme * S.Brand; }

			// Kohle am Scheit: die ausströmenden Gase halten die Luft fern, danach glüht sie
			const double KHeiss = Glatt(620, 900, S.Temp);
			const double KWeg = std::min(S.Kohle, 1.5e-3 * Luftzug * A * std::sqrt(std::max(.03, Rest + .3 * Klemm(S.Kohle / (H.Kohle * S.Holz0)))) * KHeiss * S.Brand * (1 - .75 * S.Flamme) * Dt);
			S.Kohle -= KWeg; KohleSumme += KWeg;
			const double Fall = S.Kohle * (S.Holz <= 0 ? .012 : .00015 + .003 * std::pow(1 - Rest, 6)) * Dt;       // Stücke brechen ab und fallen ins Bett
			S.Kohle -= Fall;
			if (Fall > 0)
			{
				Glut.Temp = Misch(Glut.Temp, std::max(Glut.Temp, S.Temp), Klemm(Fall / std::max(.02, Glut.Kohle + Fall)));
				Glut.Kohle += Fall; Glut.Decke *= 1 - Klemm(Fall / (.35 * Bodenflaeche));
			}

			// Oberflächentemperatur für Bild und Glut
			const double QK = KWeg / Dt * HuKohle / std::max(1e-5, A * S.Brand * .5);
			const double TZiel = std::pow((std::max(0.0, Q * .8 + QK)) / (Sigma * .9) + std::pow(U.Luft, 4), .25);
			const double TMax = S.Nass > 1e-4 ? 373.0 : (S.Anbrand < 1 ? 620.0 : 1250.0);
			S.Temp += (std::min(TZiel, TMax) - S.Temp) * (1 - std::exp(-Dt / (12.0 + 300.0 * S.Dicke)));

			// Harzgallen und Dampf platzen: Fichte und Kiefer knacken, Birke kaum
			const double Knall = H.Funken * S.Flamme * S.Laenge * std::min(S.Anzahl, 3) * (S.Dicke > .02 ? 1 : .3) * .55 * (.5 + 2 * Klemm(M));
			if (Zufall() < Knall * Dt) { ++Knack; Stoss += 2 + 9 * Zufall() * Zufall() * H.Funken; }
			FunkenNeu += H.Funken * (S.Leistung * .16 + (S.Kohle > .003 ? .25 * KHeiss : 0.0));
		}
		// Verbrauchtes fällt ins Bett
		for (size_t I = Holz.size(); I-- > 0;)
		{
			FScheit& S = Holz[I];
			Glut.Asche += S.Asche; S.Asche = 0;
			if (S.Holz > 0 || S.Kohle > .04 * Arten[S.Art].Kohle * S.Holz0) { continue; }
			Glut.Kohle += S.Kohle;
			Holz.erase(Holz.begin() + static_cast<std::ptrdiff_t>(I));
		}

		PGlut = PBett + KohleSumme / Dt * HuKohle;
		PFlamme = P;
		Verlust = (GasSumme + KohleSumme + KBett + WasserSumme) / Dt;
		RauchGs = RauchNeu / Dt;
		DampfGs = std::max(DampfGs * std::exp(-Dt / 3.0), (WasserSumme + Regen * Bodenflaeche * Glatt(380, 600, Glut.Temp) * Dt) / Dt * 1000.0);
		Funken = (FunkenNeu + 1.2 * Deckung * Heiss * (1 - Glut.Decke)) * (1.0 + 1.6 * W * W);
		CdFlamme = Cd;
		const double DZiel = Klemm(std::sqrt(4 / Pi * .62 * FlaecheAn), .04, 2 * Grube.Radius);      // die Stücke liegen übereinander
		DFlamme += (DZiel - DFlamme) * (1 - std::exp(-Dt / 3.0));
		HFlamme = Flammenhoehe(P, DFlamme);
	}

	FHitze FFeuer::HitzeBei(double Mit, double Quer, double Hoch, const FUmwelt& U) const
	{
		FHitze H;
		H.Gas = U.Luft;
		const double Boden = .05, ZH = std::max(.02, Hoch - Boden);
		if (PFlamme > .02)
		{
			// Auftriebsfahne nach McCaffrey: Dauerflamme, zuckende Flamme, Fahne
			const double Zeta = ZH / std::pow(PFlamme, .4), DT = Zeta < .08 ? 830.0 : (Zeta < .2 ? 66.5 / Zeta : 22.3 * std::pow(Zeta, -5.0 / 3.0));
			const double Achse = Mit - std::tan(Neigung(U)) * ZH * .8, B = .5 * DFlamme + .12 * ZH;
			const double R2 = (Achse * Achse + Quer * Quer) / (B * B);
			H.Gas += DT * std::exp(-R2);
			H.bFlamme = Zeta < .2 && R2 < 1.0;
			// Strahlung der Flamme als Punktquelle in halber Höhe
			const double DZ = Hoch - Boden - .4 * HFlamme, D2 = Achse * Achse + Quer * Quer + DZ * DZ;
			H.StrahlungKw += .30 * PFlamme / (4 * Pi * std::max(.02 + .25 * DFlamme * DFlamme, D2));
		}
		// Glutbett als Kreisscheibe: Sichtfaktor einer kleinen, nach unten blickenden Fläche
		{
			const double R = Grube.Radius * .9, D2 = Mit * Mit + Quer * Quer, L2 = ZH * ZH;
			const double S = L2 + D2 + R * R, F = .5 * (1.0 - (L2 + D2 - R * R) / std::sqrt(std::max(1e-9, S * S - 4 * D2 * R * R)));
			const double Tb = std::pow(Glut.Temp, 4) - std::pow(U.Luft, 4);
			H.StrahlungKw += Klemm(F) * Sigma * .9 * std::max(0.0, Tb) * GlutDeckung() * (1 - .8 * Glut.Decke);
			const double W = PGlut / (1 + 20 * WindAmFeuer(U));               // warme Luft über der Glut
			H.Gas += 160.0 * std::pow(std::max(0.0, W), .667) * std::pow(ZH + .12, -5.0 / 3.0) * .05 * std::exp(-D2 / (R * R));
		}
		H.Gas = std::min(H.Gas, 1250.0);
		return H;
	}

	// -------------------------------------------------------------------------------------------------------------------
	// Anordnung: zwei Grundscheite, zwei quer darüber, der Rest lehnt als Kegel; Kleinzeug liegt in der Mitte

	int FreierPlatz(const std::vector<FScheit>& S, int Form, double Dicke)
	{
		const auto Frei = [&S](int P) { for (const FScheit& X : S) { if (X.Platz == P) { return false; } } return true; };
		if (Form >= Reisig || Dicke < .035)
		{
			for (int P = Plaetze; P < Plaetze + 24; ++P) { if (Frei(P)) { return P; } }
			return Plaetze + 24;
		}
		for (int P = 0; P < Plaetze; ++P) { if (Frei(P)) { return P; } }
		return -1;
	}

	FLage Lage(const std::vector<FScheit>& S, int Index, const FGrube& G)
	{
		const FScheit& X = S[static_cast<size_t>(Index)];
		const auto Dick = [&S](int P) { for (const FScheit& Q : S) { if (Q.Platz == P) { return Q.DickeJetzt(); } } return 0.0; };
		const double R = G.Radius, D = X.DickeJetzt(), Bett = .025;
		FLage L;
		const int P = X.Platz;
		if (P == Querplatz)
		{
			// Fuß knapp hinter der Mitte in der Asche; die Länge bestimmt, wie weit das Stück über den Rand ragt
			const double C = std::cos(G.QuerNeigung), Mitte = -.36 * R + .5 * X.Laenge * C;
			L.Gier = G.QuerWinkel; L.Nick = G.QuerNeigung; L.bWaagerecht = true;
			L.X = std::cos(L.Gier) * Mitte; L.Y = std::sin(L.Gier) * Mitte; L.Z = Bett + .5 * D + .5 * X.Laenge * std::sin(G.QuerNeigung);
		}
		else if (P == 0 || P == 1)
		{
			const double Seite = P == 0 ? -1.0 : 1.0;
			L.Gier = .45 + .12 * Seite; L.X = -std::sin(.45) * .34 * R * Seite; L.Y = std::cos(.45) * .34 * R * Seite;
			L.Z = Bett + .5 * D; L.Nick = .05 * Seite;
		}
		else if (P == 2 || P == 3)
		{
			const double Seite = P == 2 ? -1.0 : 1.0, Unten = std::max(Dick(0), Dick(1));
			L.Gier = .45 + 1.4 + .15 * Seite; L.X = std::cos(.45) * .40 * R * Seite; L.Y = std::sin(.45) * .40 * R * Seite;
			L.Z = Bett + .86 * Unten + .5 * D; L.Nick = -.06 * Seite;
		}
		else if (P < Plaetze)
		{
			// Kegel: Fuß innen am Ring, Kopf über der Mitte, liegt auf der oberen Lage auf
			static const double Winkel[6] = { .9, 3.3, 5.2, 2.1, 4.3, 6.1 };
			const double W = Winkel[P - 4], Oben = Bett + .8 * (std::max(Dick(0), Dick(1)) + std::max(Dick(2), Dick(3))) + .5 * D;
			const double Kopf = std::max(.10, Oben), Halb = .5 * X.Laenge;
			const double Nick = std::asin(Klemm(Kopf / std::max(.12, X.Laenge * .8), .25, .85));
			L.Gier = W + Pi; L.Nick = Nick;                                 // Kopf zeigt zur Mitte und nach oben
			const double Fuss = std::min(R * .92, X.Laenge * .8 * std::cos(Nick) + .02);
			L.X = std::cos(W) * (Fuss - Halb * std::cos(Nick)); L.Y = std::sin(W) * (Fuss - Halb * std::cos(Nick));
			L.Z = Bett + .45 * D + Halb * std::sin(Nick);
		}
		else
		{
			const double K = P - Plaetze, W = K * 2.39996, Rr = R * .42 * std::sqrt((K + .3) / 14.0);
			L.X = std::cos(W) * Rr; L.Y = std::sin(W) * Rr; L.Gier = W * 1.7; L.Z = Bett + .5 * D + .012 * std::floor(K / 6.0); L.Nick = X.Form == Reisig ? .35 : .1 * std::sin(K * 1.9);
			if (X.Form == Reisig) { L.Z += .05; }
			if (X.Form <= Stock)
			{
				// Anmachholz steht als kleiner Kegel um den Zunder
				const double Kopf = .30 * R * 2, Halb = .5 * X.Laenge, Nick = std::asin(Klemm(Kopf / std::max(.05, X.Laenge * .85), .2, .8)), Fuss = std::min(.72 * R, X.Laenge * .85 * std::cos(Nick)) + .02;
				L.Gier = W + Pi; L.Nick = Nick; L.X = std::cos(W) * (Fuss - Halb * std::cos(Nick)); L.Y = std::sin(W) * (Fuss - Halb * std::cos(Nick)); L.Z = Bett + .4 * D + Halb * std::sin(Nick);
			}
		}
		return L;
	}

	void Quellen(const FFeuer& F, FQuelle (&Aus)[QuellenZahl])
	{
		for (FQuelle& Q : Aus) { Q = FQuelle(); }
		double P[QuellenZahl] = {}, Klein = 0, KX = 0, KY = 0, Summe = 0;
		const std::vector<FScheit>& S = F.Scheite();
		for (size_t I = 0; I < S.size(); ++I)
		{
			const double L = S[I].Leistung;
			if (L < .02) { continue; }
			const FLage O = Lage(S, static_cast<int>(I), F.HoleGrube());
			if (S[I].Form >= Reisig) { Klein += L; KX += O.X * L; KY += O.Y * L; continue; }
			int K = 0;
			for (int J = 1; J < QuellenZahl; ++J) { if (P[J] < P[K]) { K = J; } }
			if (L <= P[K]) { continue; }
			P[K] = L;
			// Es brennt vor allem das Stück über der Glut: zur Mitte hin versetzt und kürzer als das Scheit
			const double Halb = .5 * S[I].Laenge * (.45 + .4 * S[I].Brand), Z = O.Z - std::sin(O.Nick) * .1 * S[I].Laenge;
			Aus[K] = { O.X * .75, O.Y * .75, std::max(.03, Z), std::cos(O.Gier) * std::cos(O.Nick) * Halb, std::sin(O.Gier) * std::cos(O.Nick) * Halb, .5 * S[I].DickeJetzt() + .014, 1.0 };
		}
		if (Klein > .02)
		{
			int K = 0;
			for (int J = 1; J < QuellenZahl; ++J) { if (P[J] < P[K]) { K = J; } }
			P[K] = std::max(P[K], Klein);
			const double R = .5 * F.Durchmesser() * .7;
			Aus[K] = { KX / Klein, KY / Klein, .04, R, .15 * R, std::max(.02, .6 * R), 1.0 };
		}
		for (double X : P) { Summe = std::max(Summe, X); }
		for (int K = 0; K < QuellenZahl; ++K) { Aus[K].Staerke = Summe > 0 ? std::pow(P[K] / Summe, .6) : 0.0; }
	}

	// -------------------------------------------------------------------------------------------------------------------
	// Holz machen

	double SaegeZeit(int Art, double Dicke, double Feuchte)
	{
		// Klappsäge mit 20-cm-Blatt: rund 2,6 cm2 je Sekunde in Kiefer (eigene Annahme), hartes und trockenes Holz langsamer
		const double Hart = Arten[Art].Dichte / 460.0, Flaeche = Pi * .25 * Dicke * Dicke * 1e4;
		return 1.2 + Flaeche / 2.6 * Hart * (Feuchte > .5 ? .85 : 1.0) * (Dicke > .16 ? 1.0 + (Dicke - .16) * 4 : 1.0);
	}
	int Hiebe(int Art, double Dicke, double Laenge, double Feuchte)
	{
		if (Dicke < .05) { return 1; }
		const double Zaeh = Art == Birke ? 1.15 : (Art == Fichte ? 1.1 : 1.0);
		return std::max(1, static_cast<int>(std::lround(Zaeh * (Dicke / .10) * (Laenge / .33) * (Feuchte > .5 ? .8 : 1.0) * 1.4)));
	}
	int Spaltteile(double Dicke) { return Dicke < .06 ? 1 : (Dicke < .12 ? 2 : (Dicke < .20 ? 4 : 6)); }

	double Trocknen(double F, double Dicke, double RegenMmh, double LuftFeuchte, double Q, double Dt)
	{
		// Gleichgewicht im Sommer 12 bis 20 %; im Freien dauert es Wochen, am Feuer Stunden. Regen nässt nur die äußeren Millimeter.
		const double Ziel = .08 + .16 * Klemm(LuftFeuchte) * Klemm(LuftFeuchte), Tage = 86400.0 * 25.0 * std::pow(Dicke / .08, 1.5);
		if (RegenMmh > .05) { return std::min(1.2, F + RegenMmh / 3600.0 * .35 / (Dicke * 450.0) * std::exp(-F * 2.5) * Dt); }
		const double K = 1.0 / Tage + std::max(0.0, Q - .3) * 1.1e-4 / (1 + 20 * Dicke);
		return F + (std::min(F, Ziel) - F) * (1 - std::exp(-K * Dt));
	}
}
