#include "AngelKern.h"

#include <algorithm>

namespace AngelKern
{
	// Gewichte laut Händler- und Herstellerlisten: Mepps Aglia Größe 3 = 6,5 g, Größe 4 = 9 g; Löffelblinker 12 und 17 g.
	// Der Markenname steht nur hier und lässt sich vor einem Verkauf an einer Stelle ändern.
	const FKoeder Koeder[KoederZahl] = {
		{ "Mepps Aglia 3 Silber", EArt::Spinner, EFarbe::Silber, .0065, .032, 2.2e-4, 5.2e-4, 1.05e-3, 1.15e-3, .28 },
		{ "Mepps Aglia 3 Grün", EArt::Spinner, EFarbe::Gruen, .0065, .032, 2.2e-4, 5.2e-4, 1.05e-3, 1.15e-3, .28 },
		{ "Mepps Aglia 3 Orange", EArt::Spinner, EFarbe::Orange, .0065, .032, 2.2e-4, 5.2e-4, 1.05e-3, 1.15e-3, .28 },
		{ "Mepps Aglia 3 Blau", EArt::Spinner, EFarbe::Blau, .0065, .032, 2.2e-4, 5.2e-4, 1.05e-3, 1.15e-3, .28 },
		{ "Mepps Aglia 4 Silber", EArt::Spinner, EFarbe::Silber, .009, .038, 2.8e-4, 6.6e-4, 1.45e-3, 1.55e-3, .30 },
		{ "Mepps Aglia 4 Grün", EArt::Spinner, EFarbe::Gruen, .009, .038, 2.8e-4, 6.6e-4, 1.45e-3, 1.55e-3, .30 },
		{ "Mepps Aglia 4 Orange", EArt::Spinner, EFarbe::Orange, .009, .038, 2.8e-4, 6.6e-4, 1.45e-3, 1.55e-3, .30 },
		{ "Mepps Aglia 4 Blau", EArt::Spinner, EFarbe::Blau, .009, .038, 2.8e-4, 6.6e-4, 1.45e-3, 1.55e-3, .30 },
		{ "Mepps Löffelblinker 12 g Silber", EArt::Loeffel, EFarbe::Silber, .012, .052, 2.9e-4, 8.0e-4, 1.05e-3, 1.05e-3, .35 },
		{ "Mepps Löffelblinker 12 g Grün", EArt::Loeffel, EFarbe::Gruen, .012, .052, 2.9e-4, 8.0e-4, 1.05e-3, 1.05e-3, .35 },
		{ "Mepps Löffelblinker 12 g Orange", EArt::Loeffel, EFarbe::Orange, .012, .052, 2.9e-4, 8.0e-4, 1.05e-3, 1.05e-3, .35 },
		{ "Mepps Löffelblinker 17 g Silber", EArt::Loeffel, EFarbe::Silber, .017, .062, 3.6e-4, 1.05e-3, 1.35e-3, 1.35e-3, .38 },
		{ "Mepps Löffelblinker 17 g Orange", EArt::Loeffel, EFarbe::Orange, .017, .062, 3.6e-4, 1.05e-3, 1.35e-3, 1.35e-3, .38 },
		{ "Mepps Löffelblinker 17 g Blau", EArt::Loeffel, EFarbe::Blau, .017, .062, 3.6e-4, 1.05e-3, 1.35e-3, 1.35e-3, .38 } };

	namespace
	{
		constexpr double Teilzeit = 1.0 / 240.0;
		constexpr double Metall = 8600.0;             // Messing und Blei, kg/m³
		constexpr double KurzeSchnur = .55;           // so weit wird höchstens eingeholt
	}

	// -----------------------------------------------------------------------------------------------------------------
	// Rute

	void Biege(const FGeraet& G, const FV3& Fuss, const FV3& Richtung, const FV3& Kraft, FV3 (&P)[RutenPunkte])
	{
		constexpr int N = RutenPunkte - 1; const double Ds = G.RutenLaenge / N, F = Kraft.Laenge();
		const FV3 E = Kraft.Einheit(), Quer = Richtung - E * Richtung.Skalar(E); const FV3 Q = Quer.Einheit();
		P[0] = Fuss;
		if (F < .01 || Quer.Laenge() < .02) { for (int I = 0; I < N; ++I) { P[I + 1] = P[I] + Richtung * Ds; } return; }
		// Biegelinie in der Ebene aus Rute und Kraft. Von der Spitze her gerechnet: dort ist das Biegemoment null, zum Griff hin wächst es mit dem
		// Abstand zur Kraftlinie. Gesucht ist der Winkel an der Spitze, bei dem am Griff die gehaltene Richtung herauskommt (Halbierungssuche).
		const double Soll = std::acos(Klemme(Richtung.Skalar(E), -1.0, 1.0)); double Unten = 0, Oben = Soll, Winkel_[N];
		for (int Lauf = 0; Lauf < 30; ++Lauf)
		{
			const double Spitze = .5 * (Unten + Oben); double W = Spitze, Abstand = 0;
			for (int I = N - 1; I >= 0; --I)
			{
				const double S = (I + .5) / N, EI = G.Steif1 + (G.Steif0 - G.Steif1) * std::pow(1.0 - S, 2.6);
				Winkel_[I] = W; Abstand += std::sin(W) * Ds; W += F * Abstand * Ds / EI;
				if (W > Pi) { W = Pi; break; }
			}
			if (W > Soll) { Oben = Spitze; } else { Unten = Spitze; }
		}
		for (int I = 0; I < N; ++I) { P[I + 1] = P[I] + (E * std::cos(Winkel_[I]) + Q * std::sin(Winkel_[I])) * Ds; }
	}

	// -----------------------------------------------------------------------------------------------------------------
	// Wurf

	double FAngel::Abwurftempo(double Kraft, double Masse)
	{
		// Der Werfer gibt Rutenspitze (wirksam rund 20 g) und Köder zusammen bis 12,5 J mit: 6,5 g fliegen mit 30 m/s ab, 17 g mit 26 m/s
		return std::sqrt(2.0 * 12.5 / (Masse + .021)) * (.28 + .72 * Klemme01(Kraft));
	}

	void FAngel::Neu(const FHand& H)
	{
		Zustand = EZustand::Bereit; Schnur = .7; Zug = ZugGlatt = 0; Fahrt = KoederTiefe = 0; bDreht = false; bKette = false; Fisch = FDrill{};
		Biege(Geraet, H.Fuss, H.Richtung, {}, Rute);
		KoederOrt = Spitze() + FV3{ 0, 0, -Schnur }; KoederTempo = H.Tempo;
	}

	void FAngel::Wirf(double Kraft, double Gier, double Hoch, const FHand& H)
	{
		if (Zustand != EZustand::Bereit) { return; }
		const double V = Abwurftempo(Kraft, Koeder[KoederNr].Masse), G = Gier + Zufall.Gauss() * .018 * (1.0 + .8 * Kraft), E = Hoch + Zufall.Gauss() * .025;
		Zustand = EZustand::Flug; Wurfweite = 0;
		KoederOrt = Spitze(); WurfStart = KoederOrt;
		KoederTempo = FV3{ std::cos(G) * std::cos(E), std::sin(G) * std::cos(E), std::sin(E) } * V + H.Tempo;
		Schnur = .3; bKette = false; Ereignis = FEreignis{};
	}

	void FAngel::LassAus(double Laenge, const FHand& H, const FUmfeld& U)
	{
		FV3 Weg = H.Tempo.LaengeFlach() > .15 ? H.Tempo * -1.0 : FV3{ -H.Richtung.X, -H.Richtung.Y, 0 }; Weg.Z = 0; Weg = Weg.Einheit();
		Biege(Geraet, H.Fuss, H.Richtung, {}, Rute);
		KoederOrt = Spitze() + Weg * (Laenge * .96); double Z = 0; if (U.Wasser) { U.Wasser(KoederOrt.X, KoederOrt.Y, Z); }
		KoederOrt.Z = Z - .3; KoederTempo = H.Tempo; Schnur = Laenge; Zustand = EZustand::Wasser; bKette = false; Fisch = FDrill{};
	}

	void FAngel::Flug(double H, const FHand& Hand, const FUmfeld& U)
	{
		(void)Hand;
		const FKoeder& K = Koeder[KoederNr];
		double WZ = 0; const bool bSee = U.Wasser && U.Wasser(KoederOrt.X, KoederOrt.Y, WZ); const double Bo = U.Boden ? U.Boden(KoederOrt.X, KoederOrt.Y) : -1e6;
		const double Um = U.Wind.LaengeFlach(), Hoehe = std::fmax(.05, KoederOrt.Z - (bSee ? WZ : 0.0));
		const FV3 Wi = Um > 0 ? U.Wind * (WindInHoehe(Um, Hoehe) / Um) : FV3{}, Rel = KoederTempo - Wi; const double V = Rel.Laenge(), VE = KoederTempo.Laenge();
		// Schnur: Reibung an Spulenkante und Ringen, Beschleunigen der ablaufenden Schnur (Masse je Meter mal v²), Luftreibung längs der Schnur
		const double Lang = (KoederOrt - Spitze()).Laenge(), JeMeter = 1140.0 * Pi * .25 * Geraet.SchnurDicke * Geraet.SchnurDicke;
		const double Bremst = .012 + .7 * JeMeter * VE * VE + 1.2e-6 * Lang * VE * VE;
		FV3 F = Rel * (-.5 * Luft * K.LuftCA * V) + KoederTempo.Einheit() * -Bremst;
		// Wind quer zur Schnur bläst einen Bogen hinein und zieht den Köder mit (rund ein Viertel der Schnurlast)
		{ const FV3 E = (KoederOrt - Spitze()).Einheit(), WQ = Wi - E * E.Skalar(Wi); F += WQ * (.5 * Luft * 1.1 * Geraet.SchnurDicke * Lang * .25 * WQ.Laenge()); }
		F.Z -= K.Masse * Erde;
		KoederTempo += F * (H / K.Masse); KoederOrt += KoederTempo * H;
		Schnur = std::fmax(Schnur, (KoederOrt - Spitze()).Laenge() * 1.015); Zug = Bremst;
		Wurfweite = (KoederOrt - WurfStart).LaengeFlach();
		if (Bo > (bSee ? WZ : -1e5) && KoederOrt.Z <= Bo) { KoederOrt.Z = Bo; KoederTempo = {}; Zustand = EZustand::Land; Ereignis.bGrund = true; }
		else if (bSee && KoederOrt.Z <= WZ) { KoederTempo = KoederTempo * .12; KoederTempo.Z = -.6; Zustand = EZustand::Wasser; Ereignis.bAufprall = true; GrundWeg = 0; }
	}

	// -----------------------------------------------------------------------------------------------------------------
	// Schnurzug: Schnurdehnung und Rutenbiegung in Reihe, Bremse, Kurbel

	double FAngel::Spanne(double H, const FHand& Hand, const FV3& Ende, const FV3& EndTempo, double EndMasse, FV3& Kraft)
	{
		const FV3 P0 = Hand.Fuss + Hand.Richtung * Geraet.RutenLaenge, D = Ende - P0; const double Weit = D.Laenge(); const FV3 E = D.Einheit();
		// Rute quer zur Schnur ist weich, in Zugrichtung steif
		const double Laengs = Klemme01(E.Skalar(Hand.Richtung)), KR = 11.0 + 9.0 * std::fmin(1.0, Zug / 12.0) + 140.0 * Laengs * Laengs * Laengs, KS = Geraet.SchnurEA / std::fmax(1.0, Schnur), KG = 1.0 / (1.0 / KR + 1.0 / KS);
		const double VR = (EndTempo - Hand.Tempo).Skalar(E), CG = .35 * std::sqrt(KG * EndMasse), Dehn = Weit - Schnur;
		double T = 0;
		if (Dehn + VR * H > 0) { T = std::fmax(0.0, (KG * (Dehn + VR * H) + CG * VR) / (1.0 + (KG * H * H + CG * H) / EndMasse)); }
		// Bremse gibt Schnur frei, sobald der Zug darüber liegt
		if (T > Hand.Bremse)
		{
			const double Mehr = (T - Hand.Bremse) / KG * std::fmin(1.0, H / .012);
			Schnur += Mehr; Ereignis.BremseLaeuft = std::fmax(Ereignis.BremseLaeuft, Mehr / H); T = Hand.Bremse + (T - Hand.Bremse) * .35;
		}
		if (Hand.bKurbelt && T < Hand.Bremse * .98)                                       // eine Umdrehung holt rund 75 cm ein; gegen starken Zug geht es nur noch langsam
		{
			const double V = Misch(.35, 1.25, Klemme01(Hand.Kurbel)) * Klemme01(1.15 - T / 28.0);
			const double Kurz = Zustand == EZustand::Drill ? 1.7 : KurzeSchnur;             // im Drill bleibt genug Schnur, um den Fisch zu führen
			if (Schnur > Kurz) { Schnur = std::fmax(Kurz, Schnur - V * H); Ereignis.Kurbelt = V; }
		}
		Kraft = E * -T;
		return T;
	}

	void FAngel::Teil(double H, const FHand& Hand, const FUmfeld& U)
	{
		const FKoeder& K = Koeder[KoederNr];
		FV3 F{};
		if (Zustand == EZustand::Wasser || Zustand == EZustand::Land)
		{
			const double M = K.Masse + .5 * K.Masse * Wasser / Metall + .004;             // mitbewegtes Wasser
			Zug = Spanne(H, Hand, KoederOrt, KoederTempo, M, F);
			// Unter Wasser zieht die Schnur flacher als die gerade Linie zur Spitze: Richtung des letzten Kettenstücks
			// Nur auf Abstand und nur, solange die Kette wirklich zur Rute zeigt: sonst hielte ein durchhängendes Kettenende den Köder unter Wasser fest
			const double Weit = (KoederOrt - Spitze()).Laenge();
			if (bKette && Zustand == EZustand::Wasser && Zug > 0 && Weit > 5.0)
			{
				const FV3 R = (Kette[SchnurPunkte - 4] - KoederOrt).Einheit(), E = F.Einheit(); const double Teil_ = .5 * Klemme01((Weit - 5.0) / 6.0);
				if (R.Skalar(E) > .5) { F = F * (1.0 - Teil_) + R * (Zug * Teil_); }
			}
			// Der Wasserwiderstand hält die Schnur unten: sie läuft fast waagerecht zum Köder und steigt erst nahe der Rute
			if (Zustand == EZustand::Wasser && KoederTiefe > .05 && F.Z > 0) { F.Z *= Misch(1.0, .15, Klemme01((FV3{ KoederOrt.X - Hand.Fuss.X, KoederOrt.Y - Hand.Fuss.Y, 0 }.Laenge() - 3.0) / 9.0)); }
			KoederSchritt(H, U, F);
			// Fertig eingeholt: kurze Schnur, oder der Köder baumelt beim Kurbeln schon dicht unter der Spitze
			const double Nah = (KoederOrt - Spitze()).Laenge();
			if ((Schnur <= KurzeSchnur + .02 && Nah < KurzeSchnur + .6) || (Hand.bKurbelt && Nah < 1.1 && KoederTiefe < .02 && Schnur < 4.0)) { NeuerZustand(Hand); }
		}
		else if (Zustand == EZustand::Drill)
		{
			Zug = Spanne(H, Hand, Fisch.Ort, Fisch.Tempo, Fisch.Daten.Masse * 1.2 + .02, F);
			FischSchritt(H, Hand, U, F);
			KoederOrt = Fisch.Ort; KoederTempo = Fisch.Tempo;
		}
		else if (Zustand == EZustand::Haenger)
		{
			Zug = Spanne(H, Hand, KoederOrt, {}, 50.0, F);
			// Mit Zug aus anderer Richtung oder mit Ruck löst er sich manchmal, sonst reißt die Schnur
			if (Zug > 4 && Zufall.Eins() < H * (.10 + (Hand.bAnschlag ? .8 : 0.0) + .010 * Zug)) { Zustand = EZustand::Wasser; Ereignis.bFrei = true; GrundWeg = 0; }
		}
		if (Zug > Geraet.SchnurReiss * Geraet.Knoten) { Abreissen("Die Schnur ist gerissen"); }
	}

	void FAngel::NeuerZustand(const FHand& Hand) { const double W = Wurfweite; Neu(Hand); Wurfweite = W; }

	void FAngel::Abreissen(const char* Warum)
	{
		Ereignis.bBruch = true; Ereignis.bVerloren = Zustand == EZustand::Drill; Ereignis.Grund = Warum;
		Zustand = EZustand::Abriss; Zug = 0; bKette = false; Fisch.bHakt = false;
	}
	void FAngel::Los(const char* Warum)
	{
		Ereignis.bVerloren = true; Ereignis.Grund = Warum; Zustand = EZustand::Wasser; Fisch.bHakt = false; Zug = 0; GrundWeg = 0;
	}

	// -----------------------------------------------------------------------------------------------------------------
	// Köder im Wasser

	void FAngel::KoederSchritt(double H, const FUmfeld& U, const FV3& Zugkraft)
	{
		const FKoeder& K = Koeder[KoederNr];
		double WZ = 0; const bool bSee = U.Wasser && U.Wasser(KoederOrt.X, KoederOrt.Y, WZ); const double Bo = U.Boden ? U.Boden(KoederOrt.X, KoederOrt.Y) : -1e6;
		const bool bNass = bSee && KoederOrt.Z < WZ + .01;
		KoederTiefe = bSee ? WZ - KoederOrt.Z : 0;
		const double M = K.Masse + (bNass ? .5 * K.Masse * Wasser / Metall + .004 : 0.0);
		FV3 F = Zugkraft;
		if (bNass)
		{
			const FV3 Rel = KoederTempo - U.Stroemung; const double V = Rel.Laenge(), VF = Rel.LaengeFlach();
			Fahrt = VF; bDreht = V > K.DrehtAb;
			const double Zieht = Klemme01(VF / .35), CA = Misch(K.SinkCA, K.ZugCA, Zieht);
			F.Z -= K.Masse * Erde * (1.0 - Wasser / Metall);
			F += Rel * (-.5 * Wasser * CA * V);
			F.Z += .5 * Wasser * K.HubCA * VF * VF * Klemme01(KoederTiefe / .25) * (K.Art == EArt::Loeffel ? .11 : .04);            // Blatt und schräge Lage heben den Köder beim Einholen
			// geschleppte Schnur im Wasser hebt etwas mit
			F.Z += .0006 * std::fmin(Schnur, 30.0) * VF * VF * Klemme01(KoederTiefe / .4);
		}
		else { F.Z -= K.Masse * Erde; Fahrt = 0; bDreht = false; KoederTiefe = std::fmin(KoederTiefe, 0.0); F += KoederTempo * (Schnur < 5.0 ? -.05 : -.004); }      // an kurzer Schnur schwingt er schnell aus
		// halb eingebettete Zeitintegration, damit der leichte Köder ruhig bleibt
		const double Zaeh = bNass ? .5 * Wasser * K.ZugCA * KoederTempo.Laenge() : 0.0;
		KoederTempo = (KoederTempo + (F + KoederTempo * Zaeh) * (H / M)) * (1.0 / (1.0 + Zaeh * H / M));
		if (bSee && KoederOrt.Z > WZ - .02 && KoederTempo.Z > 0 && Zugkraft.Z < K.Masse * Erde * 1.1) { KoederTempo.Z = 0; }
		const FV3 Alt = KoederOrt; KoederOrt += KoederTempo * H;
		if (KoederOrt.Z <= Bo + .01)
		{
			KoederOrt.Z = Bo + .01; const double Weg = (KoederOrt - Alt).LaengeFlach(); GrundWeg += Weg;
			KoederTempo.X *= std::exp(-3.0 * H); KoederTempo.Y *= std::exp(-3.0 * H); KoederTempo.Z = std::fmax(0.0, KoederTempo.Z);
			Zustand = bSee && WZ > Bo + .03 ? EZustand::Wasser : EZustand::Land;
			// Steine, Holz und Kraut am Grund: rund ein Hänger auf 60 m Schleifen
			if (Zustand == EZustand::Wasser && Weg > 0 && Zufall.Eins() < Weg / 60.0) { Zustand = EZustand::Haenger; KoederTempo = {}; Ereignis.bHaenger = true; }
		}
		else if (Zustand == EZustand::Land && bSee && WZ > Bo + .03) { Zustand = EZustand::Wasser; }
	}

	// -----------------------------------------------------------------------------------------------------------------
	// Drill

	double Fischkraft(const FFischDaten& D)
	{
		// Aus der Muskelleistung (rund 35 W je kg Fisch im Sprint) und den Höchstgeschwindigkeiten (Videler: 0,4 + 7,4·L m/s) folgt ein Zug von
		// etwa dem Anderthalbfachen des Gewichts, bei großen Fischen weniger
		return 1.5 * D.Masse * Erde * std::pow(std::fmax(.05, D.Masse), -.10) * D.Schubfaktor;
	}

	void FAngel::Biss(const FFischDaten& D)
	{
		if (Zustand != EZustand::Wasser) { return; }
		Fisch = FDrill{}; Fisch.Daten = D; Fisch.Ort = KoederOrt; Fisch.Tempo = KoederTempo;
		const double A = Zufall.Von(0, 2 * Pi); Fisch.Ziel = { std::cos(A), std::sin(A), -.2 }; Fisch.Zustand = EFisch::Kopfschlag; Fisch.Dauer = .9; Zustand = EZustand::Drill; Ereignis.bBiss = true;
	}

	void FAngel::FischSchritt(double H, const FHand& Hand, const FUmfeld& U, const FV3& Zugkraft)
	{
		FDrill& F = Fisch; const FFischDaten& D = F.Daten;
		F.Zeit += H; F.Gesamt += H; F.GroessterZug = std::fmax(F.GroessterZug, Zug);
		double WZ = 0; const bool bSee = U.Wasser && U.Wasser(F.Ort.X, F.Ort.Y, WZ); const double Bo = U.Boden ? U.Boden(F.Ort.X, F.Ort.Y) : -1e6;
		const FV3 Weg = F.Ort - Hand.Fuss, Fort = FV3{ Weg.X, Weg.Y, 0 }.Einheit(), Seite{ -Fort.Y, Fort.X, 0 };
		const double Voll = Fischkraft(D), Tiefe = bSee ? WZ - F.Ort.Z : 0;
		KoederTiefe = Tiefe; Fahrt = F.Tempo.LaengeFlach(); bDreht = false;

		// ---- Haken setzen: kurzes Zeitfenster nach dem Biss ----
		if (!F.bHakt)
		{
			F.BissZeit += H;
			if (F.BissZeit > .12 && Hand.bAnschlag && Zug > 1.0) { F.bHakt = true; F.HakenGuete = Zufall.Von(.70, .98) - .25 * Klemme01((F.BissZeit - .9) / .6); }
			else if (F.BissZeit > .25 && Zug > 3.5 && Zufall.Eins() < H * (Hand.bHalter ? 4.0 : 1.6)) { F.bHakt = true; F.HakenGuete = Zufall.Von(.40, .75); }   // hakt sich gegen die Bremse selbst
			if (F.bHakt) { Ereignis.bHaken = true; }
			else if (F.BissZeit > (Hand.bHalter ? 2.2 : 1.5)) { Los("Der Fisch hat den Köder ausgespuckt"); return; }
		}

		// ---- Verhalten ----
		if (F.Zeit > F.Dauer)
		{
			const double R = Zufall.Eins(), A = F.Ausdauer; F.Zeit = 0;
			const double Winkelig = Zufall.Gauss() * .8; F.Ziel = (Fort * std::cos(Winkelig) + Seite * std::sin(Winkelig)).Einheit();
			if (D.bSpringt && Tiefe < 1.2 && A > .3 && R < .16) { F.Zustand = EFisch::Sprung; F.Dauer = .9; F.Tempo.Z = std::sqrt(2 * Erde * Zufall.Von(.25, .55) * std::fmin(1.0, .5 + D.Laenge)); Ereignis.bSprung = true; F.Ort.Z = std::fmax(F.Ort.Z, WZ - .05); }
			else if (R < .22 + .10 * A) { F.Zustand = EFisch::Kopfschlag; F.Dauer = Zufall.Von(.5, 1.5); }
			else if (R < .30 + .55 * A) { F.Zustand = EFisch::Flucht; F.Dauer = Zufall.Von(1.0, 2.0 + 4.0 * A); F.Ziel.Z = Zufall.Von(-.55, .05); }
			else if (R < .80) { F.Zustand = EFisch::Halten; F.Dauer = Zufall.Von(1.0, 4.0); F.Ziel = Seite * (Zufall.Eins() < .5 ? 1.0 : -1.0) + Fort * .3; F.Ziel.Z = -.25; }
			else { F.Zustand = EFisch::Treiben; F.Dauer = Zufall.Von(1.5, 3.0 + 5.0 * (1.0 - A)); }
		}
		const double Frisch = .22 + .78 * F.Ausdauer; double Schub = 0; FV3 Ri = F.Ziel;
		F.Takt += H * 2 * Pi * Misch(6.5, 3.0, Klemme01(D.Laenge));
		switch (F.Zustand)
		{
		case EFisch::Flucht: Schub = Voll * Frisch; break;
		case EFisch::Halten: Schub = Voll * .50 * Frisch; break;
		case EFisch::Kopfschlag: Schub = Voll * 1.7 * Frisch * std::fabs(std::sin(F.Takt)); Ri = (Fort * .5 + Seite * (std::sin(F.Takt * .5) > 0 ? 1.0 : -1.0)); Ri.Z = -.2; break;
		case EFisch::Treiben: Schub = Voll * .08; break;
		case EFisch::Sprung: Schub = 0; break;
		}
		if (Bo > F.Ort.Z - .35 && Ri.Z < 0) { Ri.Z = .15; }                                  // nicht in den Grund
		if (F.Ausdauer < .30 && F.Zustand != EFisch::Flucht) { Ri.Z = .25; }                    // müde Fische kommen hoch
		// Schilf und Totholz im Flachen ziehen ihn an: Ziel zur flacheren Seite, wenn er flüchtet (die Karte kennt nur Tiefe)
		F.Schub = Schub;
		const FV3 E = Ri.Einheit(); const double Vor = std::fmax(0.0, F.Tempo.Skalar(E)), Leistung = 35.0 * D.Masse * D.Schubfaktor * (F.Zustand == EFisch::Kopfschlag ? 3.0 : 1.0);
		const double Fs = std::fmin(Schub, Leistung * Frisch / std::fmax(.3, Vor));

		const bool bLuft = F.Ort.Z > WZ + .02;
		FV3 K = Zugkraft; const double M = D.Masse * 1.15;
		if (bLuft) { K.Z -= D.Masse * Erde; }
		else
		{
			const double S = .45 * D.Laenge * D.Laenge, V = F.Tempo.Laenge(), Schleift = F.Zustand == EFisch::Treiben ? .055 : .022;
			K += E * Fs + F.Tempo * (-.5 * Wasser * S * Schleift * V) + F.Tempo * (-1.2 * D.Masse);
			if (F.Zustand == EFisch::Sprung && F.Zeit < .12) { K.Z += D.Masse * Erde; }
			else if (Tiefe < .12) { K.Z -= D.Masse * Erde * (.12 - Tiefe) / .12 * 1.2; }              // bleibt an der Oberfläche liegen
		}
		F.Tempo += K * (H / M);
		const double VMax = .4 + 7.4 * std::fmin(D.Laenge, .8); if (F.Tempo.Laenge() > VMax) { F.Tempo = F.Tempo.Einheit() * VMax; }
		F.Ort += F.Tempo * H;
		if (F.Ort.Z < Bo + .08) { F.Ort.Z = Bo + .08; F.Tempo.Z = std::fmax(0.0, F.Tempo.Z); if (!bSee || WZ < Bo + .05) { F.Tempo *= std::exp(-6 * H); } }

		// ---- Ausdauer: Arbeit gegen Schnur und Wasser zehrt, große Fische halten länger durch ----
		const double Dauer = 42.0 * std::pow(std::fmax(.05, D.Masse), .35);
		F.Ausdauer = Klemme01(F.Ausdauer - H * (Fs / Voll + .35 * std::fmin(1.5, Zug / (D.Masse * Erde))) / Dauer + H * (Zug < .6 ? 1.0 / 90.0 : 0.0));

		// ---- Haken hält oder nicht ----
		if (F.bHakt)
		{
			const double Halt = D.MaulN * (.45 + .75 * F.HakenGuete), Locker = 1.15 - F.HakenGuete;
			double Risiko = 0;                                                                // je Sekunde
			if (Zug > Halt) { Risiko += 1.5 * (Zug / Halt - 1.0) + .15; }
			if (Zug < .25) { Risiko += .10 * Locker; if (F.Zustand == EFisch::Kopfschlag) { Risiko += .35 * Locker; } }
			if (F.Zustand == EFisch::Kopfschlag) { Risiko += .035 * Locker; }
			if (F.Zustand == EFisch::Sprung) { Risiko += .20 * Locker; }
			if (Zufall.Eins() < Risiko * H) { Los(Zug > Halt ? "Der Haken ist ausgeschlitzt" : "Der Fisch hat sich losgeschüttelt"); return; }
			if (D.bZaehne && !Geraet.bStahlvorfach && Zufall.Eins() < .006 * H) { Abreissen("Der Hecht hat die Schnur durchgebissen"); }
		}
	}

	bool FAngel::KescherBereit(const FV3& Von, double Reichweite) const
	{
		return Zustand == EZustand::Drill && Fisch.bHakt && (Fisch.Ort - Von).LaengeFlach() < Reichweite && KoederTiefe < .6;
	}
	bool FAngel::Kescher()
	{
		if (Zustand != EZustand::Drill) { return false; }
		// Ein frischer Fisch flüchtet noch einmal vor dem Netz, ein müder gleitet hinein
		if (Zufall.Eins() < Klemme(1.05 - 1.1 * Fisch.Ausdauer, .15, .97)) { return true; }
		Fisch.Zustand = EFisch::Flucht; Fisch.Zeit = 0; Fisch.Dauer = 2.0; Fisch.Ziel = (Fisch.Ort - Rute[0]).Einheit(); Fisch.Ziel.Z = -.3;
		return false;
	}

	// -----------------------------------------------------------------------------------------------------------------

	void FAngel::Schritt(double Dt, const FHand& H, const FUmfeld& U)
	{
		Ereignis = FEreignis{};
		if (Dt <= 0) { return; }
		Dt = std::fmin(Dt, .1);
		const int N = static_cast<int>(std::ceil(Dt / Teilzeit)); const double T = Dt / N;
		if (Zustand == EZustand::Bereit)                                                  // Köder pendelt an der Spitze
		{
			const FV3 S = Spitze(); const FV3 Wi = U.Wind * .55;
			for (int I = 0; I < N; ++I)
			{
				const FKoeder& K = Koeder[KoederNr]; const FV3 Rel = KoederTempo - Wi;
				KoederTempo += (FV3{ 0, 0, -Erde } + Rel * (-.5 * Luft * K.LuftCA * Rel.Laenge() / K.Masse) + KoederTempo * -.5) * T; KoederOrt += KoederTempo * T;
				const FV3 D = KoederOrt - S; const double L = D.Laenge(); if (L > Schnur && L > 0) { const FV3 E = D * (1 / L); KoederOrt = S + E * Schnur; KoederTempo -= E * std::fmax(0.0, KoederTempo.Skalar(E)); }
			}
			Zug = 0;
		}
		else if (Zustand != EZustand::Abriss)
		{
			for (int I = 0; I < N; ++I)
			{
				if (Zustand == EZustand::Flug) { Flug(T, H, U); } else if (Unterwegs()) { Teil(T, H, U); } else { break; }
			}
		}
		ZugGlatt = Hin(ZugGlatt, Zustand == EZustand::Flug ? 0.0 : Zug, Dt, .045);
		// Biegung: Zug der Schnur an der Spitze in Richtung des ersten Kettenstücks
		const FV3 Spitze0 = H.Fuss + H.Richtung * Geraet.RutenLaenge, Zu = bKette ? (Kette[2] - Spitze0) : (KoederOrt - Spitze0);
		Biege(Geraet, H.Fuss, H.Richtung, Zu.Einheit() * (ZugGlatt + (Zustand == EZustand::Bereit ? Koeder[KoederNr].Masse * Erde : 0.0)), Rute);
		SchnurBild(Dt, H, U);
	}

	// -----------------------------------------------------------------------------------------------------------------
	// Schnur als Verlet-Kette: dünne Schnur folgt fast sofort der Luft und dem Wasser, dazu ihr kleines Gewicht; danach Längen einhalten

	void FAngel::SchnurBild(double Dt, const FHand&, const FUmfeld& U)
	{
		constexpr int N = SchnurPunkte; const FV3 A = Spitze(), B = KoederOrt; const double Weit = (B - A).Laenge();
		if (Zustand == EZustand::Abriss) { return; }
		if (!bKette || Zustand == EZustand::Bereit)
		{
			for (int I = 0; I < N; ++I) { Kette[I] = A + (B - A) * (static_cast<double>(I) / (N - 1)); KettenAlt[I] = Kette[I]; }
			bKette = Zustand != EZustand::Bereit; return;
		}
		// Unter Zug ist die Schnur gerade; Schnur zählt bis zur ungebogenen Spitze und wäre bei krummer Rute scheinbar zu lang
		const double Lose = std::fmax(0.0, std::fmin(Schnur, Weit * 1.35 + .3) - Weit) * std::exp(-Zug / .08), Lang = Weit + Lose, Glied = Lang / (N - 1);
		double WA = 0, WB = 0; const bool bA = U.Wasser && U.Wasser(A.X, A.Y, WA), bB = U.Wasser && U.Wasser(B.X, B.Y, WB); const double Um = U.Wind.LaengeFlach();
		for (int I = 1; I < N - 1; ++I)
		{
			FV3& P = Kette[I]; const double S = static_cast<double>(I) / (N - 1), WZ = bA || bB ? Misch(bA ? WA : WB, bB ? WB : WA, S) : -1e6;
			const bool bNass = P.Z < WZ;
			const FV3 Alt = KettenAlt[I], V = (P - Alt) * (1.0 / std::fmax(Dt, 1e-3)); KettenAlt[I] = P;
			const FV3 Mittel = bNass ? U.Stroemung + FV3{ 0, 0, -.05 } : (Um > 0 ? U.Wind * (WindInHoehe(Um, P.Z - WZ) / Um) : FV3{}) + FV3{ 0, 0, -1.3 };
			const double Folge = 1.0 - std::exp(-Dt / (bNass ? .05 : .12)); FV3 Neu = V + (Mittel - V) * Folge; if (Neu.Laenge() > 60) { Neu = Neu.Einheit() * 60.0; }
			P += Neu * Dt;
			if (!bNass && P.Z < WZ) { P.Z = WZ; }                                              // liegt erst auf der Haut des Wassers
		}
		Kette[0] = A; Kette[N - 1] = B;
		for (int Lauf = 0; Lauf < 24; ++Lauf)
		{
			for (int Q = 0; Q < N - 1; ++Q)
			{
				const int I = Lauf & 1 ? N - 2 - Q : Q; FV3 D = Kette[I + 1] - Kette[I]; const double L = D.Laenge(); if (L < 1e-9 || L <= Glied) { continue; }
				const double WI = I == 0 ? 0.0 : 1.0, WJ = I + 1 == N - 1 ? 0.0 : 1.0; if (WI + WJ <= 0) { continue; }
				D *= (L - Glied) / L / (WI + WJ); Kette[I] += D * WI; Kette[I + 1] -= D * WJ;
			}
		}
	}
}
