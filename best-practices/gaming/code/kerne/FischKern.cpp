#include "FischKern.h"

#include <algorithm>

namespace FischKern
{
	// Arten: Netzfang 2008 in einem südschwedischen Braunwassersee (Behördenbericht 2009): Barsch 48 %, Rotauge 41 %, Große Maräne 6,5 %, Kleine Maräne 4,5 %, Hecht; im
	// Freiwasser fast nur Kleine Maräne. Dazu laut Fischereiverein Aal und selten Schleie, laut Angelführer Dals-Ed begrenzt Forelle.
	// Brachse: in keinem Netzfang, deshalb Bestand 0; die Zahlen stehen bereit, falls sie gewünscht sind.
	// Längen: Barsch meist 25 bis 27 cm, einzelne 35 bis 40 (SPIELIDEE.md); Hecht alle Größen; übrige nach Netzfang und FishBase.
	const FArt Arten[ArtZahl] = {
		{ "Hecht", .00447, 3.08, 52, .27, 24, 112, 15, 1, 1, 1.5, 1.0, .7, .05, 1.05, 55, true, true, .36, .025, .30 },
		{ "Barsch", .00912, 3.11, 24.5, .19, 9, 43, 150, 4, 13, 2.6, 3.6, .9, .10, .90, 14, false, false, .42, .04, .24 },
		{ "Rotauge", .00741, 3.16, 17, .20, 7, 31, 260, 10, 26, 1.6, 2.4, .7, .12, .70, 9, false, false, .012, .02, .13 },
		{ "Kleine Maräne", .00468, 3.21, 11.5, .13, 7, 21, 420, 18, 34, 13, 8, 2.0, .15, .80, 4, false, false, .0, .02, .08 },
		{ "Große Maräne", .00447, 3.20, 19, .22, 10, 46, 26, 3, 9, 9, 6, 2.5, .15, .95, 9, false, false, .010, .02, .12 },
		{ "Forelle", .00871, 3.03, 37, .22, 18, 72, 2.2, 1, 2, 3.2, 1.6, 1.0, .20, 1.25, 28, true, false, .50, .03, .20 },
		{ "Aal", .00095, 3.17, 58, .17, 33, 98, 9, 1, 1, 5, 2.0, 1.0, .06, 1.10, 40, false, false, .004, .02, .08 },
		{ "Schleie", .01122, 3.02, 35, .17, 16, 54, 2.0, 1, 3, 1.5, 1.3, .5, .05, 1.10, 40, false, false, .003, .02, .10 },
		{ "Brachse", .00759, 3.14, 34, .20, 14, 62, 0, 4, 12, 4, 2.5, 1.2, .08, .75, 25, false, false, .003, .02, .10 } };

	double Gewicht(int Art, double L) { return Arten[Art].A * std::pow(L, Arten[Art].B) * .001; }

	double ZufallsLaenge(int Art, FZufall& Z)
	{
		const FArt& A = Arten[Art];
		for (int K = 0; K < 20; ++K) { const double L = A.Median * std::exp(A.Streuung * Z.Gauss()); if (L >= A.Kleinst && L <= A.Groesst) { return L; } }
		return A.Median;
	}

	// -----------------------------------------------------------------------------------------------------------------

	double WasserTemperatur(double Tag, double Tiefe)
	{
		const double Oben = std::fmax(.6, 10.0 + 9.3 * std::cos(2 * Pi * (Tag - 205.0) / 365.0)), Unten = std::fmin(Oben, 4.4);
		const double Schichtung = Stufe(8.0, 14.0, Oben);
		const double Geschichtet = Unten + (Oben - Unten) / (1.0 + std::exp((Tiefe - 7.5) / 1.1));
		return Misch(Oben - (Oben - Unten) * .25 * Klemme01(Tiefe / 30.0), Geschichtet, Schichtung);
	}
	double Daemmerung(double H) { return Stufe(-12.0, -4.0, H) * (1.0 - Stufe(2.0, 10.0, H)); }
	double Nacht(double H) { return 1.0 - Stufe(-12.0, -5.0, H); }

	FLaune Beisslaune(int Art, const FLage& L, double Druck)
	{
		FLaune E; const double T = WasserTemperatur(L.TagImJahr, std::fmin(Arten[Art].TiefeTag, 6.0)), Dm = Daemmerung(L.Sonne), Na = Nacht(L.Sonne), Tagh = Klemme01(1.0 - Dm - Na);
		const auto Dazu = [&E](const char* Name, double Wert, const char* Grund) { E.Teil[E.Teile++] = { Name, Wert, Grund }; E.Gesamt *= Wert; };
		if (Art == Hecht)
		{
			// Kuparinen u. a. 2010 (169 Angeltage-Hälften, Poisson-Modell): exp(0,556·Dämmerung - 0,095·T + 0,160·Wind + 0,238·cos 2θ).
			// Gemessen wurde bei 14,7 bis 24,1 °C und 0,7 bis 6,9 m/s; außerhalb wird nicht weitergerechnet, sondern abgeflacht.
			Dazu("Tageszeit", std::exp(.556 * Dm) * Misch(1.0, .45, Na), Dm > .4 ? "Dämmerung: beste Zeit" : Na > .5 ? "Nacht" : "Tag");
			Dazu("Wassertemperatur", std::exp(-.095 * (Klemme(T, 14.7, 24.1) - 18.0)) * Misch(.25, 1.0, Stufe(3.0, 12.0, T)), T > 20 ? "zu warm für Hecht" : T < 9 ? "kalt, träge" : "kühl bis mild ist gut");
			Dazu("Wind", std::exp(.160 * (Klemme(L.Wind, .7, 6.9) - 3.0)) * (1.0 - .55 * Stufe(11.0, 19.0, L.Wind)), L.Wind > 5 ? "Wellen und trübes Licht helfen" : "ruhiges Wasser");
			const double Phase = std::acos(Klemme(2 * L.Mond - 1, -1.0, 1.0)); Dazu("Mond", std::exp(.238 * std::cos(2 * Phase)), "voll und neu etwas besser");
		}
		else if (Art == Barsch)
		{
			// Seeweite Ortung über ein Jahr (Kleiner Döllnsee): aktiv am Tag, mehr bei Wärme und Licht; Druck, Wind, Mond kaum. Fressrate steigt mit T (Bergman 1987)
			Dazu("Tageszeit", Tagh + 1.15 * Dm + .08 * Na, Na > .5 ? "ruht nachts am Grund" : "am Tag aktiv");
			Dazu("Wassertemperatur", std::exp(.07 * (std::fmin(T, 21.5) - 18.0)) * (1.0 - .5 * Stufe(23.0, 27.0, T)), T > 16 ? "Wärme macht ihn munter" : "kühl, weniger Hunger");
			Dazu("Licht", Misch(.85, 1.05, Tagh * (1.0 - .6 * L.Wolken) + .5 * Dm), "jagt auf Sicht");
			Dazu("Wind", Misch(1.0, .75, Stufe(10.0, 18.0, L.Wind)), "geringer Einfluss");
		}
		else if (Art == Forelle)
		{
			// Bestes Wachstum bei 13 bis 14 °C, als Fischfresser bis 17 °C (Elliott und Hurley 2000, 2001)
			Dazu("Tageszeit", Tagh * .8 + 1.5 * Dm + .7 * Na, Dm > .4 ? "Dämmerung" : "Tag");
			Dazu("Wassertemperatur", std::exp(-std::pow((T - 15.0) / 4.5, 2)), T > 18 ? "steht tief im Kühlen" : "passend");
			Dazu("Wind", Misch(.85, 1.25, Stufe(1.0, 7.0, L.Wind)), "Welle bringt sie an die Oberfläche");
		}
		else if (Art == Aal)
		{
			// Nachtaktiv, unter 13 °C kaum unterwegs, erste Nachthälfte am stärksten (Baras u. a. 1998)
			Dazu("Tageszeit", .05 + Na * (L.Stunde > 18 ? 1.3 : .9) + .5 * Dm, Na > .5 ? "Nacht: unterwegs" : "liegt am Tag versteckt");
			Dazu("Wassertemperatur", Stufe(10.0, 16.0, T), T < 13 ? "unter 13 °C fast untätig" : "warm genug");
		}
		else
		{
			Dazu("Tageszeit", Tagh + 1.2 * Dm + .5 * Na, "Tag und Dämmerung");
			Dazu("Wassertemperatur", Misch(.2, 1.0, Stufe(5.0, 16.0, T)), T > 14 ? "warm genug" : "kühl");
		}
		Dazu("Luftdruck und Regen", 1.0, "ohne nachweisbaren Einfluss");
		// 0,019 je Angelstunde an einem 25-ha-See entspricht rund 0,42 je Stunde in einem Umkreis von 60 m
		Dazu("Angeldruck", std::exp(-.42 * std::fmin(Druck, 6.0)), Druck > .7 ? "hier wurde schon viel geangelt" : "Stelle ist frisch");
		return E;
	}

	// -----------------------------------------------------------------------------------------------------------------

	const char* Uferart(const FOrt& O) { return O.Gefaelle > .40 ? "Felsufer, steil" : O.Gefaelle > .13 ? "Steine und Blöcke" : O.Tiefe < 3 ? "flache Bucht" : "ebener Grund"; }

	double Eignung(int Art, const FOrt& O, const FLage& L)
	{
		if (O.Tiefe < .35) { return 0; }
		const double Steil = Stufe(.30, .50, O.Gefaelle), Flach = 1.0 - Stufe(.08, .20, O.Gefaelle), Block = Klemme01(1.0 - Steil - Flach), Nah = 1.0 - Stufe(15.0, 70.0, O.Ufer), Na = Nacht(L.Sonne);
		const auto Tief = [&O](double M, double S) { return std::exp(-std::pow((O.Tiefe - M) / S, 2)); };
		const double Warm = Stufe(17.0, 22.0, WasserTemperatur(L.TagImJahr, .5));
		switch (Art)
		{
		case Hecht: return Klemme01(.9 * Tief(1.7 + .8 * Warm, 1.5) + .22 * Tief(5.0, 3.5)) * (1.35 * Flach + 1.0 * Block + .7 * Steil) * Misch(.30, 1.0, Nah);      // Schilf, Seerosen, Kante davor
		case Barsch: return Klemme01(1.0 * Tief(3.0, 2.1) + .42 * Tief(6.0, 3.6)) * (.55 * Flach + 1.25 * Block + 1.15 * Steil) * Misch(.35, 1.0, Nah);               // Netzfang: fast alles bis 6 m
		case Rotauge: return Klemme01(Tief(1.8, 2.1) + .28 * Tief(4.5, 3.4)) * (1.3 * Flach + .9 * Block + .6 * Steil) * Misch(.35, 1.0, Misch(Nah, 1.0 - .5 * Nah, Na));                              // nachts ins Freiwasser
		case KleineMaraene: return Stufe(9.0, 15.0, O.Tiefe);
		case GrosseMaraene: return Stufe(5.0, 9.0, O.Tiefe) * (1.0 - .5 * Stufe(20.0, 28.0, O.Tiefe));
		case Forelle: return Tief(4.5, 3.5) * (.4 * Flach + .8 * Block + 1.3 * Steil) * Misch(.5, 1.0, Nah);
		case Aal: return Tief(4.0, 3.5) * (1.0 * Flach + 1.1 * Block + .7 * Steil);
		case Schleie: return Tief(1.5, 1.0) * Flach * 1.3 * Nah;
		case Brachse: return Tief(4.0, 2.5) * (1.2 * Flach + .7 * Block);
		default: return 0;
		}
	}

	FOrt FBestand::Standort(const FUmfeld& U, double X, double Y) const
	{
		FOrt O; double Z = 0; if (!U.Wasser(X, Y, Z)) { return { 0, 0, 0 }; }
		const double G = U.Boden(X, Y); O.Tiefe = -G;                                        // Tiefe gegen den ruhigen Spiegel
		const double DX = (U.Boden(X + 4, Y) - U.Boden(X - 4, Y)) / 8, DY = (U.Boden(X, Y + 4) - U.Boden(X, Y - 4)) / 8;
		O.Gefaelle = std::sqrt(DX * DX + DY * DY); O.Ufer = U.Ufer ? U.Ufer(X, Y) : 50.0;
		return O;
	}

	// -----------------------------------------------------------------------------------------------------------------
	// Besetzen: jede 24-m-Zelle hat ihre festen Fische (gleiche Saat = gleiche Fische), geladen wird nur die Umgebung

	void FBestand::Besetze(const FV3& Mitte, const FLage& L, const FUmfeld& U)
	{
		constexpr double Z = 24.0; const int I0 = static_cast<int>(std::floor(Mitte.X / Z)), J0 = static_cast<int>(std::floor(Mitte.Y / Z)), R = static_cast<int>(std::ceil(Umkreis / Z));
		// Entferntes vergessen
		const double Fern = Umkreis + 2 * Z;
		const auto ZuWeit = [&](int64_t K) { const int I = static_cast<int>(K >> 32), J = static_cast<int>(static_cast<uint32_t>(K)); const double DX = (I + .5) * Z - Mitte.X, DY = (J + .5) * Z - Mitte.Y; return DX * DX + DY * DY > Fern * Fern; };
		if (std::any_of(Zellen.begin(), Zellen.end(), ZuWeit))
		{
			Zellen.erase(std::remove_if(Zellen.begin(), Zellen.end(), ZuWeit), Zellen.end());
			std::vector<int> Neu(Schwaerme.size(), -1); std::vector<FSchwarm> S2;
			for (size_t K = 0; K < Schwaerme.size(); ++K) { if (!ZuWeit(Schwaerme[K].Zelle)) { Neu[K] = static_cast<int>(S2.size()); S2.push_back(Schwaerme[K]); } }
			Fische.erase(std::remove_if(Fische.begin(), Fische.end(), [&](const FFisch& F) { return ZuWeit(F.Zelle); }), Fische.end());
			for (FFisch& F : Fische) { if (F.Schwarm >= 0) { F.Schwarm = Neu[static_cast<size_t>(F.Schwarm)]; } }
			Schwaerme.swap(S2);
		}
		for (int I = I0 - R; I <= I0 + R; ++I)
		{
			for (int J = J0 - R; J <= J0 + R; ++J)
			{
				const int64_t K = Schluessel(I, J); const double DX = (I + .5) * Z - Mitte.X, DY = (J + .5) * Z - Mitte.Y;
				if (DX * DX + DY * DY > Umkreis * Umkreis || std::find(Zellen.begin(), Zellen.end(), K) != Zellen.end()) { continue; }
				Zellen.push_back(K);
				FZufall Q(static_cast<uint64_t>(K) * 2654435761ULL + Saat + static_cast<uint64_t>(L.TagImJahr / 3) * 977ULL);      // Fische ziehen um: alle drei Tage neu verteilt
				for (int A = 0; A < ArtZahl; ++A)
				{
					const FArt& T = Arten[A]; if (T.JeHa <= 0) { continue; }
					const double SchwarmMittel = .5 * (T.SchwarmVon + T.SchwarmBis);
					// Erwartete Gruppen in der Zelle; der Ort wird erst gewürfelt, dann nach Eignung angenommen
					double Erwartet = T.JeHa * Z * Z / 1e4 / SchwarmMittel * 1.5; int Zahl = static_cast<int>(Erwartet); if (Q.Eins() < Erwartet - Zahl) { ++Zahl; }
					for (int N = 0; N < Zahl; ++N)
					{
						const double X = (I + Q.Eins()) * Z, Y = (J + Q.Eins()) * Z, Los = Q.Eins() * 1.5; const int Kopf = T.SchwarmVon + static_cast<int>(Q.Eins() * (T.SchwarmBis - T.SchwarmVon + 1)); const double Grund = ZufallsLaenge(A, Q);
						const FOrt O = Standort(U, X, Y); const double Stelle = U.Stelle ? U.Stelle(X, Y) : 1.0;
						if (Los > Eignung(A, O, L) * Stelle || static_cast<int>(Fische.size()) + Kopf > Hoechstens) { continue; }
						const double Tief = Klemme(Misch(T.TiefeTag, T.TiefeNacht, Nacht(L.Sonne)) + Q.Gauss() * T.TiefeStreu, .25, std::fmax(.3, O.Tiefe - .20)); int S = -1;
						if (Kopf > 1) { S = static_cast<int>(Schwaerme.size()); FSchwarm G; G.Art = A; G.Ort = G.Heimat = G.Ziel = { X, Y, -Tief }; G.Zelle = K; G.Zahl = Kopf; G.Umkreis = A == KleineMaraene ? 40 : 22; Schwaerme.push_back(G); }
						for (int F = 0; F < Kopf; ++F)
						{
							FFisch W; W.Art = A; W.Schwarm = S; const double Cm = Klemme(Kopf > 1 ? Grund * std::exp(.09 * Q.Gauss()) : Grund, T.Kleinst, T.Groesst);      // ein Schwarm ist etwa gleich groß
							W.Laenge = Cm * .01; W.Masse = Gewicht(A, Cm) * Klemme(1.0 + .09 * Q.Gauss(), .75, 1.3); const double Weit = Kopf > 1 ? .5 + .12 * Kopf : 0;
							W.Ort = { X + Q.Gauss() * Weit, Y + Q.Gauss() * Weit, -Tief + Q.Gauss() * .2 }; W.Heimat = { X, Y, -Tief }; W.Tiefe = Tief; W.Phase = Q.Eins() * 7; W.Zelle = K; W.Zustand = A == Hecht || A == Aal ? EZustand::Steht : EZustand::Zieht; Fische.push_back(W);
						}
					}
				}
			}
		}
	}

	double FBestand::Druck(double X, double Y) const
	{
		const int64_t K = Schluessel(static_cast<int>(std::floor(X / 60)), static_cast<int>(std::floor(Y / 60)));
		for (const FFeld& F : Felder) { if (F.K == K) { return F.Stunden; } }
		return 0;
	}
	void FBestand::Verblasse(double Spielstunden)
	{
		for (FFeld& F : Felder) { F.Stunden *= std::exp(-Spielstunden / 24.0); }
		Felder.erase(std::remove_if(Felder.begin(), Felder.end(), [](const FFeld& F) { return F.Stunden < .01; }), Felder.end());
	}

	FFisch FBestand::Nimm(int Nr)
	{
		const FFisch F = Fische[static_cast<size_t>(Nr)];
		if (F.Schwarm >= 0) { FSchwarm& S = Schwaerme[static_cast<size_t>(F.Schwarm)]; --S.Zahl; S.Aufregung = 1; }
		Fische.erase(Fische.begin() + Nr); return F;
	}
	void FBestand::Zurueck(FFisch F, const FV3& Ort)
	{
		F.Schwarm = -1; F.Ort = Ort; F.Heimat = Ort; F.Ruhe = 1800; F.Zustand = EZustand::Flieht; F.Zeit = 4; F.Tempo = { Zufall.Gauss(), Zufall.Gauss(), -.6 }; F.Zelle = Schluessel(static_cast<int>(std::floor(Ort.X / 24)), static_cast<int>(std::floor(Ort.Y / 24)));
		Fische.push_back(F);
	}

	// -----------------------------------------------------------------------------------------------------------------

	FMeldung FBestand::Schritt(double Dt, const FV3& Mitte, const FLage& L, const FUmfeld& U, const FReiz& R, const FStoerung& St)
	{
		FMeldung E; if (Dt <= 0) { return E; }
		Dt = std::fmin(Dt, .1);
		if ((Pruefzeit -= Dt) <= 0) { Pruefzeit = .5; Besetze(Mitte, L, U); }
		if ((LauneZeit -= Dt) <= 0) { LauneZeit = 2; const double D = Druck(R.bDa ? R.Ort.X : Mitte.X, R.bDa ? R.Ort.Y : Mitte.Y); for (int A = 0; A < ArtZahl; ++A) { LauneJetzt[A] = Beisslaune(A, L, D); } }
		const double Na = Nacht(L.Sonne), Dm = Daemmerung(L.Sonne), Hell = Klemme01(1.0 - .8 * Na - .03 * Dm - .15 * L.Wolken);      // was die Dämmerung ausmacht, steckt schon in der Beißlaune
		const double RV = R.Tempo.Laenge();
		if (R.bDa && R.bDreht)                                                               // Angelzeit an dieser Stelle zählen
		{
			const int64_t K = Schluessel(static_cast<int>(std::floor(R.Ort.X / 60)), static_cast<int>(std::floor(R.Ort.Y / 60))); bool bDa = false;
			for (FFeld& F : Felder) { if (F.K == K) { F.Stunden += Dt / 3600; bDa = true; } } if (!bDa) { Felder.push_back({ K, Dt / 3600 }); }
		}

		// ---- Schwärme ziehen um ihren Standort ----
		for (FSchwarm& S : Schwaerme)
		{
			const FArt& T = Arten[S.Art]; S.Zeit -= Dt; S.Aufregung = std::fmax(0.0, S.Aufregung - Dt / 180.0);
			if (S.Zeit <= 0)
			{
				S.Zeit = Zufall.Von(15, 60);
				for (int V = 0; V < 6; ++V)
				{
					const double A = Zufall.Von(0, 2 * Pi), D = S.Umkreis * std::sqrt(Zufall.Eins()), X = S.Heimat.X + std::cos(A) * D, Y = S.Heimat.Y + std::sin(A) * D; const FOrt O = Standort(U, X, Y);
					if (O.Tiefe < .7) { continue; }
					S.Ziel = { X, Y, -Klemme(Misch(T.TiefeTag, T.TiefeNacht, Na) + Zufall.Gauss() * T.TiefeStreu, .4, std::fmax(.4, O.Tiefe - .3)) }; break;
				}
			}
			const FV3 D = S.Ziel - S.Ort; const double W = D.Laenge(), V = T.Kreuz * Misch(1.0, .58, Na) * .8; if (W > .5) { S.Ort += D * (std::fmin(W, V * Dt) / W); }      // nachts langsamer: 6,0 statt 10,4 cm/s beim Barsch
		}

		// ---- Einzelne Fische ----
		const int N = static_cast<int>(Fische.size());
		for (int I = 0; I < N; ++I)
		{
			FFisch& F = Fische[static_cast<size_t>(I)]; const FArt& T = Arten[F.Art];
			F.Zeit -= Dt; F.Ruhe -= Dt; F.Phase += 2 * Pi * F.Schlag() * Dt;
			const double Sprint = .4 + 7.4 * std::fmin(F.Laenge, .7); FV3 Wunsch{}; double Traege = 1.2;

			if (St.bDa) { const FV3 D = F.Ort - St.Ort; const double W = D.Laenge(); if (W < St.Weite && F.Zustand != EZustand::Flieht) { F.Zustand = EZustand::Flieht; F.Zeit = Zufall.Von(1.2, 3.0); F.Tempo += D.Einheit() * (.5 * Sprint); F.Ruhe = std::fmax(F.Ruhe, 25.0); } }

			switch (F.Zustand)
			{
			case EZustand::Flieht: Wunsch = F.Tempo.Einheit() * (.35 * Sprint * Klemme01(F.Zeit)); Traege = 1.5; if (F.Zeit <= 0) { F.Zustand = F.Schwarm >= 0 ? EZustand::Zieht : EZustand::Steht; F.Zeit = Zufall.Von(4, 20); } break;
			case EZustand::Folgt:
			{
				const FV3 D = R.Ort - F.Ort; const double W = D.Laenge();
				if (!R.bDa || F.Zeit <= 0 || W > 6) { F.Zustand = EZustand::Steht; F.Zeit = Zufall.Von(3, 12); F.Ruhe = Zufall.Von(15, 50); ++Abdreher; break; }
				const double Weit = .25 + .5 * F.Laenge; Wunsch = R.Tempo + D.Einheit() * Klemme((W - Weit) * 2.2 + .25, -.3, .55 * Sprint); Traege = .22;
				// Dicht dran entscheidet er sich: zupacken oder abdrehen. Ein Wechsel im Tempo löst den Biss oft aus.
				if (W < Weit + .25)
				{
					const double Laune = Klemme(LauneJetzt[F.Art].Gesamt * L.Spielfaktor, 0.0, 4.0), Entscheid = Dt * (.55 + .30 * Laune) * (F.Schwarm >= 0 ? 1.0 + .6 * Schwaerme[static_cast<size_t>(F.Schwarm)].Aufregung + .03 * Schwaerme[static_cast<size_t>(F.Schwarm)].Zahl : 1.0);
					const double Wuerfel = Zufall.Eins();
					if (Wuerfel < Entscheid && !E.bBiss) { E.bBiss = true; E.Fisch = I; E.Art = F.Art; }
					else if (Wuerfel > 1.0 - Dt * .45) { F.Zustand = EZustand::Flieht; F.Zeit = 1.0; F.Tempo = F.Tempo * -.6; F.Ruhe = Zufall.Von(40, 180); ++Abdreher; }
				}
				break;
			}
			case EZustand::Steht:
				// Hecht lauert fast bewegungslos und wechselt ab und zu den Platz
				if (F.Zeit <= 0)
				{
					F.Zeit = Zufall.Von(20, 120) * Misch(1.0, .5, Dm);
					if (F.Art == Hecht || F.Art == Aal || F.Schwarm < 0)
					{
						const double A = Zufall.Von(0, 2 * Pi), D = Zufall.Von(1, F.Art == Hecht ? 9 : 14), X = F.Heimat.X + std::cos(A) * D, Y = F.Heimat.Y + std::sin(A) * D; const double G = U.Boden(X, Y);
						if (G < -.6) { F.Zustand = EZustand::Weg; F.Kurs = std::atan2(Y - F.Ort.Y, X - F.Ort.X); F.Zeit = Klemme(FV3{ X - F.Ort.X, Y - F.Ort.Y, 0 }.Laenge() / (T.Kreuz * 4 + .05), 1.0, 40.0); }
					}
					else { F.Zustand = EZustand::Zieht; }
				}
				Wunsch = {}; Traege = 1.6; break;
			case EZustand::Weg:
				Wunsch = FV3{ std::cos(F.Kurs), std::sin(F.Kurs), 0 } * (T.Kreuz * 4 + .05); if (F.Zeit <= 0) { F.Zustand = EZustand::Steht; F.Zeit = Zufall.Von(20, 90); } break;
			case EZustand::Zieht:
				if (F.Schwarm < 0) { F.Zustand = EZustand::Steht; break; }
				{
					// Schwarm: zur Mitte, Abstand halten, gleiche Richtung
					const FSchwarm& S = Schwaerme[static_cast<size_t>(F.Schwarm)]; const FV3 Zu = S.Ort - F.Ort; const double W = Zu.Laenge(), Frei = .35 + .10 * S.Zahl * F.Laenge;
					Wunsch = (S.Ziel - S.Ort).Einheit() * (T.Kreuz * .7) + Zu * (.05 + .10 * Klemme01((W - Frei) / 2.0));
					const FV3 Eigen{ std::sin(F.Phase * .031 + F.Laenge * 91), std::cos(F.Phase * .027 + F.Laenge * 57), .3 * std::sin(F.Phase * .019 + I) }; Wunsch += Eigen * (T.Kreuz * .55);
					for (int J = std::max(0, I - 6); J < std::min(N, I + 7); ++J)                    // Nachbarn liegen im Feld beieinander
					{
						if (J == I || Fische[static_cast<size_t>(J)].Schwarm != F.Schwarm) { continue; }
						const FV3 D = F.Ort - Fische[static_cast<size_t>(J)].Ort; const double Q = D.Laenge(), Nah = 1.4 * F.Laenge + .06; if (Q < Nah && Q > 1e-4) { Wunsch += D * ((Nah - Q) / Q * .9); }
					}
				}
				break;
			}

			// ---- Interesse am Köder ----
			if (R.bDa && F.Ruhe <= 0 && (F.Zustand == EZustand::Zieht || F.Zustand == EZustand::Steht || F.Zustand == EZustand::Weg) && T.Lust > 0)
			{
				const FV3 D = R.Ort - F.Ort; const double W = D.Laenge();
				// Sicht im braunen Wasser: rund 80 % der Sichttiefe bei Tag; den Druck des drehenden Blatts spürt er auch im Dunkeln (Seitenlinie)
				const double Sieht = .80 * L.Sichttiefe * Misch(.22, 1.0, Hell) * (F.Art == Hecht ? 1.15 : 1.0), Spuert = R.bDreht ? .55 + 1.1 * F.Laenge : 0.0, Reich = std::fmax(Sieht, Spuert);
				if (W < Reich)
				{
					const double Tempo = std::exp(-std::pow((RV - (F.Art == Hecht ? .75 : .60)) / .42, 2)), V = R.Laenge / F.Laenge, Groesse = Stufe(T.KoederMin * .55, T.KoederMin, V) * (1.0 - Stufe(T.KoederMax, T.KoederMax * 1.5, V));
					// Farbe: Silber blinkt bei Sonne, Orange und Grün bei wenig Licht (Erfahrungsregel, kleiner Einfluss)
					static constexpr double Sonnig[4] = { 1.12, 1.0, .95, .98 }, Trueb[4] = { .96, 1.06, 1.12, .94 }; const int Fa = R.Farbe & 3; const double Farbe = Misch(Trueb[Fa], Sonnig[Fa], Hell * (1.0 - .7 * L.Wolken));
					const double Laune = LauneJetzt[F.Art].Gesamt * L.Spielfaktor * (F.Schwarm >= 0 ? 1.0 + .5 * Schwaerme[static_cast<size_t>(F.Schwarm)].Aufregung : 1.0);
					const double Lust = T.Lust * Laune * Tempo * Groesse * Farbe * (R.bDreht ? 1.0 : .25) * (R.bStahl && F.Art != Hecht ? .8 : 1.0) * (F.Art == Hecht && R.bLoeffel ? 1.15 : 1.0) * (1.0 - .5 * W / Reich);
					if (Zufall.Eins() < Lust * Dt * .17) { F.Zustand = EZustand::Folgt; F.Zeit = Zufall.Von(3, 9); ++Verfolger; E.bNachlaeufer = true; if (E.Art < 0) { E.Art = F.Art; } }
				}
			}

			// ---- Bewegen, zwischen Grund und Oberfläche bleiben ----
			const double Folge = 1.0 - std::exp(-Dt / Traege); F.Tempo += (Wunsch - F.Tempo) * Folge;
			if (F.Zustand != EZustand::Folgt && F.Zustand != EZustand::Flieht) { const double Soll = F.Schwarm >= 0 ? Schwaerme[static_cast<size_t>(F.Schwarm)].Ort.Z : -F.Tiefe; F.Tempo.Z += ((Soll - F.Ort.Z) * .12 - F.Tempo.Z * .5) * Dt * 2; }
			F.Ort += F.Tempo * Dt;
			if (((I + static_cast<int>(F.Phase)) & 3) == 0 || F.Tempo.Laenge() > .4)
			{
				const double G = U.Boden(F.Ort.X, F.Ort.Y) + .10 + .25 * F.Laenge;
				if (F.Ort.Z < G) { F.Ort.Z = G; F.Tempo.Z = std::fmax(0.0, F.Tempo.Z); }
				if (G > -.30) { const FV3 Zur{ F.Heimat.X - F.Ort.X, F.Heimat.Y - F.Ort.Y, 0 }; F.Tempo = (F.Schwarm >= 0 ? (Schwaerme[static_cast<size_t>(F.Schwarm)].Ort - F.Ort) : Zur).Einheit() * std::fmax(.15, F.Tempo.Laenge() * .7); }     // zu flach: umkehren
			}
			const double Dach = -.06 - .20 * F.Laenge; if (F.Ort.Z > Dach) { F.Ort.Z = Dach; F.Tempo.Z = std::fmin(0.0, F.Tempo.Z); }
		}
		return E;
	}
}
