#include "BootKern.h"

#include <initializer_list>

namespace BootKern
{
	// Mittelwerte der Querschnitte aus rumpf.py je Abschnitt (0 bis 35, 70, 100, 125, 146,5 cm von der Mitte), symmetrisch vorn und hinten.
	// Spalten: X, Y, Z der Schlauchachse, halbe Breite, halbe Höhe, Länge, Breite des Bodens neben diesem Stück (je Seite)
	const FStueck Stueck[Stuecke] = {
		{ .175, -.2989, .1327, .1322, .1326, .35, .1667 }, { .175, .2989, .1327, .1322, .1326, .35, .1667 },
		{ -.175, -.2989, .1327, .1322, .1326, .35, .1667 }, { -.175, .2989, .1327, .1322, .1326, .35, .1667 },
		{ .525, -.2665, .1345, .1330, .1336, .35, .1335 }, { .525, .2665, .1345, .1330, .1336, .35, .1335 },
		{ -.525, -.2665, .1345, .1330, .1336, .35, .1335 }, { -.525, .2665, .1345, .1330, .1336, .35, .1335 },
		{ .850, -.1455, .1519, .1560, .1416, .30, .0314 }, { .850, .1455, .1519, .1560, .1416, .30, .0314 },
		{ -.850, -.1455, .1519, .1560, .1416, .30, .0314 }, { -.850, .1455, .1519, .1560, .1416, .30, .0314 },
		{ 1.125, 0, .1813, .1702, .1331, .25, 0 }, { -1.125, 0, .1813, .1702, .1331, .25, 0 },
		{ 1.3575, 0, .2066, .0648, .0822, .215, 0 }, { -1.3575, 0, .2066, .0648, .0822, .215, 0 } };

	namespace
	{
		constexpr double BodenZ = .003;               // der Boden liegt knapp über der Schlauchunterkante …
		constexpr double BodenBeule = .32;            // … und beult sich mit dem Wasserdruck nach unten (am Modell 2,2 cm bei 95 kg)
		constexpr double Teilzeit = 1.0 / 240.0;
		constexpr double BlattFlaeche = .068;         // Anfibio Vertex Tour: 45 x 18,5 cm, abgerundet
		constexpr double BlattBeiwert = 1.7;          // Platte quer angeströmt 1,2 bis 1,3 (stetig), beim Durchzug mit Anfahrwirbel höher
		constexpr double WellenAbzug = .6;
		constexpr double MunkMasse = 34.0;            // kg, mitbewegtes Wasser quer minus längs, samt Auftrieb am schräg angeströmten Bug
		constexpr double KraftGrenze = 165.0;         // N am Blatt, kräftiger Freizeitpaddler
		constexpr double KenterWinkel = 62.0;         // Grad: ab hier hält niemand mehr den Sitz
		constexpr double Zusammen[3] = { .55, .60, .97 };

		/** Eingetauchte Fläche einer Ellipse, H = Tiefe der Unterkante unter Wasser */
		double Abschnitt(double B, double Hh, double H, double& Sehne)
		{
			const double T = Klemme(H, 0.0, 2 * Hh), C = Klemme(1.0 - T / Hh, -1.0, 1.0), S = std::sqrt(std::fmax(0.0, 1.0 - C * C));
			Sehne = 2 * B * S;
			return B * Hh * (std::acos(C) - C * S);
		}
	}

	void FBoot::Berechne()
	{
		struct FMasse { double M; FV3 O; FV3 K; };                                        // K = Trägheitsradien² um den eigenen Schwerpunkt
		const FMasse Teile[] = {
			{ Ladung.Boot, { 0, 0, .14 }, { .085, .62, .70 } },
			{ Ladung.Fahrer, { SitzX + .10, 0, .33 }, { .075, .115, .10 } },               // sitzend, Beine nach vorn gestreckt
			{ Ladung.Tasche, { -.83, 0, .47 }, { .024, .050, .055 } },                     // Ortlieb Duffle 110, längs auf dem Verdeck
			{ Ladung.Rute, { -.60, .18, .45 }, { .2, .3, .3 } },
			{ WasserImBoot, { -.05, 0, .05 }, { .012, .10, .11 } } };
		MasseGesamt = 0; FV3 S{};
		for (const FMasse& T : Teile) { MasseGesamt += T.M; S += T.O * T.M; }
		const FV3 Alt = SchwerImBoot;
		SchwerImBoot = S * (1.0 / MasseGesamt);
		Traeg = {};
		for (const FMasse& T : Teile)
		{
			const FV3 D = T.O - SchwerImBoot;
			Traeg.X += T.M * (T.K.X + D.Y * D.Y + D.Z * D.Z);
			Traeg.Y += T.M * (T.K.Y + D.X * D.X + D.Z * D.Z);
			Traeg.Z += T.M * (T.K.Z + D.X * D.X + D.Y * D.Y);
		}
		Tempo += Dreh.Kreuz(Lage.Dreh(SchwerImBoot - Alt));
	}

	void FBoot::Setze(const FV3& NeuerOrt, double Gier)
	{
		Ort = NeuerOrt; Lage = FQ::AusVektor({ 0, 0, Gier }); Tempo = {}; Dreh = {};
		Berechne(); Tempo = {};
		bWasserAlt = bEbene = false; RateH = RateX = RateY = BeschlH = BeschlX = BeschlY = 0; KenterZeit = 0; Paddel = FPaddel{}; SchubMittel = 0; SchubX = SchubY = 0; Kurs = Gier;
	}

	void FBoot::Kippe(double Grad, double Sekunden) { KippZeit = Sekunden; KippTempo = Grad * Pi / 180.0 / Sekunden; RuheZeit = 0; }

	double FBoot::Kraengung() const { return std::asin(Klemme(-Lage.Dreh({ 0, 1, 0 }).Z, -1.0, 1.0)) * 180.0 / Pi; }
	double FBoot::Trimm() const { return std::asin(Klemme(Lage.Dreh({ 1, 0, 0 }).Z, -1.0, 1.0)) * 180.0 / Pi; }

	// -----------------------------------------------------------------------------------------------------------------
	// Paddel

	void FBoot::BeginneSchlag(int Seite, bool bRueck, double Bogen, double Staerke)
	{
		// Rhythmus: je Schlag rund 1 s (60 Schläge je Minute, beide Seiten gezählt), kräftig 0,82 s; gut die Hälfte davon ist das Blatt im Wasser
		const double Takt = Misch(1.0, .82, Steuer.bKraeftig ? Stufe(.02, .25, Kraftreserve) : 0.0) * (1.0 + .18 * Bogen);
		Paddel.Phase = EPhase::Wasser; Paddel.Seite = Seite; Paddel.Zeit = 0; Paddel.Dauer = Takt * Zusammen[0]; Paddel.S = 0;
		Paddel.bRueck = bRueck; Paddel.Bogen = Bogen; Paddel.Staerke = Staerke;
		LetzteSeite = Seite;
		Ereignis.bEintauchen = true; Ereignis.Seite = Seite;
	}

	void FBoot::NaechsterSchlag()
	{
		if (Vorgemerkt != 0) { BeginneSchlag(Vorgemerkt, Steuer.Vor < -.1, .15, 1.0); Vorgemerkt = 0; return; }
		const double V = Steuer.Vor; double R = Steuer.Rechts;
		if (std::fabs(V) > .1 && std::fabs(R) < .1) { R = Klemme(1.6 * Winkel(Kurs - Lage.Gier()), -.6, .6); }      // geradeaus: der Paddler gleicht selbst aus
		if (std::fabs(V) < .1 && std::fabs(R) < .1) { Paddel.Phase = EPhase::Ruhe; Paddel.Kraft = 0; return; }
		const int Seite = -LetzteSeite;
		if (std::fabs(V) < .1)                                                            // auf der Stelle drehen: vorn herum auf der Außenseite, zurück auf der Innenseite
		{
			const bool bAussen = (R > 0 && Seite < 0) || (R < 0 && Seite > 0);
			BeginneSchlag(Seite, !bAussen, 1.0, .9 * std::fabs(R));
			return;
		}
		const bool bRueck = V < 0;
		// Kurve: auf der Außenseite weiter und kräftiger ziehen (Bogenschlag), innen kürzer. Rückwärts umgekehrt.
		const double Aussen = (bRueck ? 1.0 : -1.0) * R * Seite;                         // 1 = dieser Schlag dreht in die gewünschte Richtung
		BeginneSchlag(Seite, bRueck, Klemme01(Aussen), std::fabs(V) * (1.0 + .15 * std::fmax(0.0, Aussen) - .65 * std::fmax(0.0, -Aussen)));
	}

	void FBoot::PaddelSchritt(double H, const FUmfeld& U, FV3& F, FV3& M)
	{
		const bool bMensch = Ladung.Fahrer > 1 && Steuer.bPaddelBereit;
		if (!bMensch) { Paddel.Phase = EPhase::Ruhe; Paddel.Kraft = 0; Paddel.Eintauch = 0; return; }
		if (Steuer.Einzelschlag != 0) { Vorgemerkt = Steuer.Einzelschlag; Steuer.Einzelschlag = 0; }

		// Stütze: flaches Blatt auf der tiefen Seite drückt das Boot wieder hoch
		if (Steuer.bStuetzen && Paddel.Phase != EPhase::Wasser)
		{
			const FV3 Rechts = Lage.Dreh({ 0, 1, 0 }), Vor = Lage.Dreh({ 1, 0, 0 });
			const double Neig = -Rechts.Z - (-(GX * Rechts.X + GY * Rechts.Y));           // Krängung gegen die Wasserfläche
			const double Rate = Dreh.Skalar(Vor);
			Paddel.Phase = EPhase::Stuetze; Paddel.Seite = Neig > 0 ? 1 : -1; Paddel.S = .5; Paddel.Bogen = 1;
			Paddel.Blatt = { SitzX + .15, Paddel.Seite * .95, .09 };
			const double Druck = Klemme(520.0 * Neig - 160.0 * Rate, -175.0, 175.0);     // positiv hebt die rechte Seite
			Paddel.Kraft = std::fabs(Druck) / .95; Paddel.Eintauch = .4;
			M += Vor * Druck;
			return;
		}
		if (Paddel.Phase == EPhase::Stuetze) { Paddel.Phase = EPhase::Ruhe; Paddel.Kraft = 0; }
		if (Paddel.Phase == EPhase::Ruhe) { NaechsterSchlag(); if (Paddel.Phase == EPhase::Ruhe) { Paddel.Eintauch = 0; return; } }

		Paddel.Zeit += H;
		Paddel.S = Klemme01(Paddel.Zeit / Paddel.Dauer);
		if (Paddel.Phase == EPhase::Luft)
		{
			Paddel.Kraft = 0; Paddel.Eintauch = 0;
			// Blatt der nächsten Seite wandert nach vorn
			Paddel.Blatt = { Misch(-.30, .60, Stufe(0, 1, Paddel.S)), -LetzteSeite * .60, .30 - .15 * Stufe(.6, 1, Paddel.S) };
			if (Paddel.Zeit >= Paddel.Dauer) { ++Paddel.Zaehler; NaechsterSchlag(); }
			return;
		}

		// Blattweg: von vorn neben den Füßen bis an die Hüfte, 1,2 m; beim Bogenschlag weit außen herum
		const double S = Paddel.bRueck ? 1.0 - Paddel.S : Paddel.S, Weit = Paddel.Bogen;
		const double XV = Misch(.68, .80, Weit), XH = Misch(-.52, -.75, Weit), YB = Misch(.55, .60, Weit), YW = Misch(.05, .38, Weit);
		const double Huelle = std::sin(Pi * S);
		const FV3 Punkt{ XV + (XH - XV) * S, Paddel.Seite * (YB + YW * Huelle), .035 };
		FV3 Weg{ XH - XV, Paddel.Seite * YW * Pi * std::cos(Pi * S), 0 };                 // Ableitung nach S
		const double WegL = Weg.Laenge();
		const double VorRueck = Paddel.bRueck ? -1.0 : 1.0;
		// Trapezförmiges Tempo: 12 % der Zeit zum Fassen, 15 % zum Ausheben
		const double Form = Stufe(0, .12, Paddel.S) * (1.0 - Stufe(.85, 1.0, Paddel.S));
		const double Blatttempo = WegL / Paddel.Dauer * VorRueck * std::sqrt(std::fmax(.05, Paddel.Staerke));
		Paddel.Blatt = Punkt;

		const FV3 PW = Welt(Punkt);
		const FV3 Normale = Lage.Dreh(Weg * (1.0 / WegL));                                // das Blatt steht quer zu seinem Weg
		const FV3 Mi = Mitte();
		const double WasserHier = H0 + GX * (PW.X - Mi.X) + GY * (PW.Y - Mi.Y);
		Paddel.Eintauch = Klemme01((WasserHier - PW.Z + .0925) / .185) * Form;
		const FV3 Rel = TempoAn(PW) + Normale * Blatttempo - U.WasserTempo;
		const double Un = Rel.Skalar(Normale);
		double K = .5 * Wasser * BlattBeiwert * BlattFlaeche * Paddel.Eintauch * std::fabs(Un) * Un;
		// Grundberührung im Flachen: abstoßen wie mit einem Stock
		double Grund = -1e6;
		for (const FProbe& P : U.Probe) { Grund = std::fmax(Grund, P.BodenZ); }
		if (Bodenkraft > 20 && Grund > PW.Z - .25) { K += (Klemme(Blatttempo * 190.0, -190.0, 190.0)) * Form * Klemme01((Grund - PW.Z + .25) / .2); }
		const double Grenze = (Steuer.bKraeftig ? KraftGrenze : 115.0) * Misch(.55, 1.0, Stufe(0, .3, Kraftreserve)) * std::fmax(.3, Paddel.Staerke);
		K = Klemme(K, -Grenze, Grenze);
		Paddel.Kraft = std::fabs(K);
		Ereignis.SchlagKraft = std::fmax(Ereignis.SchlagKraft, Paddel.Kraft);
		const FV3 Kraft = Normale * -K;
		F += Kraft; M += (PW - Mi).Kreuz(Kraft);
		if (Paddel.Zeit >= Paddel.Dauer)
		{
			Paddel.Phase = EPhase::Luft; Paddel.Zeit = 0;
			Paddel.Dauer = Paddel.Dauer * (1.0 - Zusammen[0]) / Zusammen[0]; Paddel.S = 0; Paddel.Kraft = 0;
		}
	}

	// -----------------------------------------------------------------------------------------------------------------
	// Ein Bild

	void FBoot::Schritt(double Dt, const FUmfeld& U)
	{
		Ereignis = FEreignis{};
		if (Dt <= 0) { return; }
		Dt = std::fmin(Dt, .1);

		// Wasserfläche: Rate je Stück aus dem Unterschied zum letzten Bild (das Stück wandert mit, also genau die Eintauchrate)
		FV3 Mi = Mitte();
		double SN = 0, SX = 0, SY = 0, SXX = 0, SXY = 0, SYY = 0, SH = 0, SHX = 0, SHY = 0;
		for (int I = 0; I < Stuecke; ++I)
		{
			const FProbe& P = U.Probe[I];
			const double W = P.bWasser ? P.WasserZ : -1e3;
			WasserRate[I] = (bWasserAlt && P.bWasser && WasserAlt[I] > -500) ? Klemme((W - WasserAlt[I]) / Dt, -6.0, 6.0) : 0.0;
			WasserAlt[I] = W;
			if (!P.bWasser) { continue; }
			const FV3 O = Welt({ Stueck[I].X, Stueck[I].Y, Stueck[I].Z }) - Mi;
			SN += 1; SX += O.X; SY += O.Y; SXX += O.X * O.X; SXY += O.X * O.Y; SYY += O.Y * O.Y; SH += W; SHX += W * O.X; SHY += W * O.Y;
		}
		bWasserAlt = true;
		if (SN >= 6)
		{
			// Ebene H = H0 + GX·x + GY·y nach kleinsten Quadraten
			const double A00 = SXX - SX * SX / SN, A01 = SXY - SX * SY / SN, A11 = SYY - SY * SY / SN, B0 = SHX - SH * SX / SN, B1 = SHY - SH * SY / SN, D = A00 * A11 - A01 * A01;
			double NX = 0, NY = 0;
			if (std::fabs(D) > 1e-6) { NX = (B0 * A11 - B1 * A01) / D; NY = (B1 * A00 - B0 * A01) / D; }
			const double NH = (SH - NX * SX - NY * SY) / SN;
			if (bEbene)
			{
				// Raten auf 60 ms, Beschleunigungen auf 100 ms geglättet: sonst rauscht die Rundung der Wellenrechnung durch
				const double RH = Hin(RateH, Klemme((NH - H0) / Dt, -6.0, 6.0), Dt, .06), RX = Hin(RateX, Klemme((NX - GX) / Dt, -6.0, 6.0), Dt, .06), RY = Hin(RateY, Klemme((NY - GY) / Dt, -6.0, 6.0), Dt, .06);
				BeschlH = Hin(BeschlH, Klemme((RH - RateH) / Dt, -15.0, 15.0), Dt, .10); BeschlX = Hin(BeschlX, Klemme((RX - RateX) / Dt, -15.0, 15.0), Dt, .10); BeschlY = Hin(BeschlY, Klemme((RY - RateY) / Dt, -15.0, 15.0), Dt, .10);
				RateH = RH; RateX = RX; RateY = RY;
			}
			H0 = NH; GX = NX; GY = NY; bEbene = true;
		}
		else { bEbene = false; H0 = -1e3; GX = GY = RateH = RateX = RateY = BeschlH = BeschlX = BeschlY = 0; }

		// Ruhe an Land: ohne Antrieb nicht über den Hang kriechen
		bool bZug = U.Kontakte > 0 || KippZeit > 0;
		for (const FLeine& L : Leine) { bZug = bZug || (L.bAktiv && (L.Anker - Welt(L.AmBoot)).Laenge() > L.Laenge); }
		bZug = bZug || U.Zusatzkraft.Laenge() > 5 || Paddel.Phase != EPhase::Ruhe || std::fabs(Steuer.Vor) + std::fabs(Steuer.Rechts) > .1 || Steuer.Einzelschlag != 0;
		const bool bWind = U.Wind.LaengeFlach() * U.Wind.LaengeFlach() * .25 > .3 * MasseGesamt * Erde;
		if (Bodenkraft > .9 * MasseGesamt * Erde && Tempo.Laenge() < .05 && Dreh.Laenge() < .08 && !bZug && !bWind) { RuheZeit += Dt; } else { RuheZeit = 0; }
		if (RuheZeit > .6) { Tempo = {}; Dreh = {}; return; }

		// Kraftvorrat: kräftige Schläge zehren rund 90 s lang, erholt in zwei Minuten
		const bool bAngestrengt = Steuer.bKraeftig && Paddel.Phase != EPhase::Ruhe;
		Kraftreserve = Klemme01(Kraftreserve + Dt * (bAngestrengt ? -1.0 / 90.0 : 1.0 / 120.0));

		// Wasser im Boot: Regen und Spritzer durch die offene Luke, Schöpfen
		double Zu = 0;
		if (!Ladung.bSpritzdecke && !Umgedreht())
		{
			Zu += U.RegenMmH / 3600.0 * .35;                                              // Luke 0,84 x 0,53 m
			const FV3 Rand[4] = { { .35, 0, SuellZ }, { -.49, 0, SuellZ }, { -.07, .26, SuellZ }, { -.07, -.26, SuellZ } };
			for (const FV3& R : Rand)
			{
				const FV3 W = Welt(R); const double Ueber = H0 + GX * (W.X - Mi.X) + GY * (W.Y - Mi.Y) - W.Z;
				if (bEbene && Ueber > 0) { Zu += .4 * .55 * std::pow(Ueber, 1.5) * std::sqrt(2 * Erde) * Wasser; }
			}
		}
		if (Umgedreht() && !Schwimmt()) { Zu -= 12.0; }                                   // an Land umgedreht: läuft aus
		if (Steuer.bSchoepfen) { Zu -= .28; }
		const double WasserVorher = WasserImBoot;

		if (std::fabs(Steuer.Rechts) > .1 || std::fabs(Steuer.Vor) < .1) { Kurs = Lage.Gier() + Klemme(Dreh.Z, -1.0, 1.0) * .5; }
		SpritzPause -= Dt;
		const int N = static_cast<int>(std::ceil(Dt / Teilzeit)); const double H = Dt / N;
		for (int K = 0; K < N; ++K) { Teil(H, U, K * H); }

		// Spritzer: Bug oder Schlauch schlägt schnell in die Welle
		double Schlag = 0; int Wo = -1;
		for (int I = 0; I < Stuecke; ++I)
		{
			if (!U.Probe[I].bWasser) { continue; }
			const FStueck& T = Stueck[I]; const FV3 O = Welt({ T.X, T.Y, T.Z });
			const double Tief = U.Probe[I].WasserZ - (O.Z - T.HalbH), Rel = WasserRate[I] - TempoAn(O).Z;
			const double Q = Rel * (Tief > .02 && Tief < 2.2 * T.HalbH ? 1.0 : 0.0) * (std::fabs(T.X) > .8 ? 1.25 : 1.0);
			if (Q > Schlag) { Schlag = Q; Wo = I; }
		}
		if (Wo >= 0 && Schlag > .75 && SpritzPause <= 0)
		{
			Ereignis.Spritzer = Klemme01((Schlag - .75) / 1.1 + .1); SpritzPause = .35;
			const FStueck& T = Stueck[Wo]; Ereignis.SpritzOrt = Welt({ T.X * 1.02, T.Y + (T.Y > 0 ? 1 : T.Y < 0 ? -1 : 0) * T.HalbB, T.Z });
			if (!Ladung.bSpritzdecke) { WasserImBoot += .12 * Ereignis.Spritzer; }
		}
		if (Ereignis.Brecher > 0 && !Ladung.bSpritzdecke) { WasserImBoot += 9.0 * Ereignis.Brecher * Dt / .3; }
		WasserImBoot = Klemme(WasserImBoot + Zu * Dt, 0.0, 170.0);
		if (std::fabs(WasserImBoot - WasserVorher) > 1e-6) { Berechne(); }

		// Kentern: zu weit geneigt
		const double Auf = Lage.Dreh({ 0, 0, 1 }).Z;
		if (Ladung.Fahrer > 1 && Auf < std::cos(KenterWinkel * Pi / 180.0)) { KenterZeit += Dt; if (KenterZeit > .12) { Ereignis.bGekentert = true; KenterZeit = 0; } }
		else { KenterZeit = 0; }
	}

	void FBoot::Teil(double H, const FUmfeld& U, double Seit)
	{
		const FV3 Mi = Mitte(), Vor = Lage.Dreh({ 1, 0, 0 }), Rechts = Lage.Dreh({ 0, 1, 0 }), Oben = Lage.Dreh({ 0, 0, 1 });
		FV3 F{ 0, 0, -MasseGesamt * Erde }, M{};
		const double Voll = Klemme(Luftdruck, .15, 1.0);

		// ---- Auftrieb, Stück für Stück -------------------------------------------------------------------------------
		Auftrieb = 0; double Sehnen = 0, Quer2 = 0, Laengs2 = 0; FV3 AMitte{};
		const bool bAufrecht = Oben.Z > .2;
		for (int I = 0; I < Stuecke; ++I)
		{
			const FStueck& T = Stueck[I]; const FProbe& P = U.Probe[I];
			if (!P.bWasser) { continue; }
			const FV3 O = Welt({ T.X, T.Y, T.Z }); const double WZ = P.WasserZ + WasserRate[I] * Seit;
			const double Hh = T.HalbH * Voll; double Sehne = 0;
			double Volumen = Abschnitt(T.HalbB, Hh, WZ - (O.Z - Hh), Sehne) * T.Laenge;
			double Flaeche = Sehne * T.Laenge;
			FV3 Punkt{ O.X, O.Y, O.Z };
			if (T.BodenB > 0 && bAufrecht)                                                // Bodenstreifen zwischen den Schläuchen
			{
				const FV3 B = Welt({ T.X, (T.Y > 0 ? 1 : -1) * T.BodenB * .5, BodenZ });
				const double Tief = Klemme((WZ - B.Z) * (1.0 + BodenBeule), 0.0, .40), V2 = T.BodenB * T.Laenge * Tief;
				if (V2 > 0) { const double A = Wasser * Erde * V2; Kraftan({ 0, 0, A }, B, F, M); AMitte += B * A; Auftrieb += A; Flaeche += T.BodenB * T.Laenge; }
			}
			if (Volumen <= 0) { continue; }
			const double A = Wasser * Erde * Volumen; Auftrieb += A; AMitte += Punkt * A;
			Kraftan({ 0, 0, A }, Punkt, F, M);
			const FV3 R = O - Mi; const double L = R.Skalar(Vor), Q = R.Skalar(Rechts);
			Sehnen += Flaeche; Quer2 += Flaeche * (Q * Q + .02); Laengs2 += Flaeche * L * L;
		}
		const double Nass = Klemme01(Sehnen / 1.55);                                       // 1 = beladen, gerade im Wasser

		// ---- Mitbewegtes Wasser und Wellendämpfung, bezogen auf die Bewegung der Wasserfläche ----------------------------
		// Senkrecht: Halbkreis unter der Wasserlinie, (pi/8)·rho·B²·L, räumlich gemindert; Rollen (pi/16)·rho·b⁴·L
		const double ZH = Wasser * .393 * .69 * 2.45 * .70 * Nass, ZR = 14.0 * Nass, ZN = 185.0 * Nass, ZQ = 26.0 * Nass, ZL = 7.0 * Nass, ZG = 9.0 * Nass;
		if (Nass > 0)
		{
			const double CH = Wasser * Erde * Sehnen, CR = Wasser * Erde * Quer2, CN = Wasser * Erde * Laengs2;
			const double Zusatz = ZH * BeschlH - 2 * .30 * std::sqrt(CH * (MasseGesamt + ZH)) * (Tempo.Z - RateH);
			F.Z += Zusatz;
			// Die gesamte Wasserkraft steht senkrecht auf der Wasserfläche: am Hang der Welle schiebt sie das Boot bergab (Wellenreiten).
			// Maßgeblich ist, was das Boot wirklich trägt, also Gewicht mal (g + eigene Beschleunigung). Nimmt man nur den Auftrieb, schieben die Wellen zu stark.
			const double Trag = Klemme(MasseGesamt * (Erde + (Auftrieb - MasseGesamt * Erde + Zusatz) / (MasseGesamt + ZH)), 0.0, 1.6 * Auftrieb + 50.0) * Klemme01(Auftrieb / (.5 * MasseGesamt * Erde));
			// Der bleibende Schub in Laufrichtung der Wellen (Kraft zweiter Ordnung) fällt in diesem einfachen Modell zu groß aus: das Boot triebe mit 5 bis 7 %
			// des Windes statt mit 3 bis 5 %. Darum wird der über 8 s gemittelte Anteil zum größten Teil abgezogen; Schaukeln und kurzes Reiten bleiben.
			const double SX = -GX * Trag, SY = -GY * Trag;
			SchubX = Hin(SchubX, SX, H, 8.0); SchubY = Hin(SchubY, SY, H, 8.0);
			Kraftan({ SX - WellenAbzug * SchubX, SY - WellenAbzug * SchubY, 0 }, AMitte * (1.0 / std::fmax(Auftrieb, 1e-6)), F, M);
			const FV3 WRate{ RateY, -RateX, 0 }, WBeschl{ BeschlY, -BeschlX, 0 }, Rel = Dreh - WRate;
			const double RollDaempf = 2 * .16 * std::sqrt(CR * (Traeg.X + ZR)), NickDaempf = 2 * .30 * std::sqrt(CN * (Traeg.Y + ZN));
			const double PR = Rel.Skalar(Vor);
			M += Vor * (ZR * WBeschl.Skalar(Vor) - RollDaempf * PR * (1.0 + .6 * std::fabs(PR))) + Rechts * (ZN * WBeschl.Skalar(Rechts) - NickDaempf * Rel.Skalar(Rechts));
		}

		// ---- Widerstand im Wasser ------------------------------------------------------------------------------------------
		const FV3 VRel = Tempo - U.WasserTempo; const double GierRate = Dreh.Skalar(Oben);
		FahrtVoraus = VRel.Skalar(Vor);
		TiefgangMitte = bEbene ? Misch(TiefgangMitte, H0 + GX * (Ort.X - Mi.X) + GY * (Ort.Y - Mi.Y) - Ort.Z, .02) : 0;
		if (Nass > 0)
		{
			// Längs: Formwiderstand der stumpfen Schläuche, dazu Wellenwiderstand, der ab Froude-Zahl 0,3 steil steigt
			const double Froude = std::fabs(FahrtVoraus) / std::sqrt(Erde * 2.6), Tief = Klemme(Auftrieb / 1000.0, .15, 1.8);
			const double Laengs = .5 * Wasser * .035 * (.55 + .45 * Tief) * Nass * (1.0 + 1.5 * std::pow(std::fmin(Froude, .6) / .38, 6.0)) * std::fabs(FahrtVoraus) * FahrtVoraus;
			F += Vor * -Laengs;
			// Quer: Streifen für Streifen, daraus kommt auch die Gierdämpfung
			const double Quer = VRel.Skalar(Rechts);
			for (int I = -3; I <= 3; ++I)
			{
				const double X = I * .38, VQ = Quer + GierRate * X, K = .5 * Wasser * .445 / 7.0 * (.4 + .6 * Tief) * Nass * std::fabs(VQ) * VQ;
				F += Rechts * -K; M += Oben * (-K * X);
			}
			// Finnen: hinten 20 x 13,6 cm, vorn 16 x 10 cm; Platte kleiner Streckung, quer angeströmt mit Ablösung
			for (const FV3& Fi : { FV3{ -1.08, .0170, 0 }, FV3{ 1.03, .0100, 0 } })
			{
				const double VQ = Quer + GierRate * Fi.X, K = .5 * Wasser * Fi.Y * Nass * (3.0 * std::fabs(FahrtVoraus) + 1.2 * std::fabs(VQ)) * VQ;
				F += Rechts * -K; M += Oben * (-K * Fi.X);
			}
			// Munk-Moment: ein schräg angeströmter Rumpf dreht sich quer. Ohne Paddel treibt das Boot deshalb breitseits zum Wind.
			M += Oben * (-MunkMasse * Nass * FahrtVoraus * Quer - 9.0 * Nass * GierRate);
			if (Halt > 0) { const FV3 K = VRel * (-.5 * Wasser * Halt * VRel.Laenge()); F += K; }
		}

		// ---- Wind auf Boot, Fahrer und Tasche -----------------------------------------------------------------------------
		{
			const double Um = U.Wind.LaengeFlach();
			const FV3 Ri = Um > 0 ? U.Wind * (1.0 / Um) : FV3{};
			const auto Blase = [&](double Hoehe, double AL, double AQ, const FV3& Punkt)
			{
				const FV3 P = Welt(Punkt), V = Ri * WindInHoehe(Um, Hoehe) - TempoAn(P); const double L = V.Skalar(Vor), Q = V.Skalar(Rechts), B = std::sqrt(L * L + Q * Q);
				Kraftan((Vor * (AL * L) + Rechts * (AQ * Q)) * (.5 * Luft * B), P, F, M);
			};
			Blase(.14, .15, .50, { -.03, 0, .20 });
			if (Ladung.Fahrer > 1) { Blase(.55, .46, .44, { SitzX, 0, .56 }); }
			if (Ladung.Tasche > 1) { Blase(.35, .05, .16, { -.83, 0, .47 }); }
			if (!Schwimmt() && Bodenkraft > 0 && Ladung.Fahrer < 1)                       // leeres Boot an Land: Sturm fährt darunter
			{
				F.Z += .5 * Luft * WindInHoehe(Um, .2) * WindInHoehe(Um, .2) * .55;
			}
		}

		// ---- Brecher: steile Vorderseite bei starkem Wind schlägt gegen Schlauch und Oberkörper ----------------------------------
		const double Um = U.Wind.LaengeFlach();
		if (Nass > .3 && Um > 13.0)
		{
			const FV3 Wr = U.Wind * (1.0 / Um); const double Steil = -(GX * Wr.X + GY * Wr.Y);
			const double B = Klemme01((Steil - .36) / .18) * Klemme01((Um - 13.0) / 9.0);
			if (B > 0)
			{
				const double Rel = std::fmax(0.0, .8 * U.WellenTempo - Tempo.Skalar(Wr)), Breit = 2.5 * std::fabs(Wr.Skalar(Rechts)) + .7 * std::fabs(Wr.Skalar(Vor));
				const double K = .5 * 420.0 * Breit * .16 * Rel * Rel * B;                // Schaumwalze: Wasser mit viel Luft
				Kraftan(Wr * (.62 * K), Welt({ 0, 0, .18 }), F, M);
				Kraftan(Wr * (.38 * K), Welt({ SitzX, 0, .55 }), F, M);
				Ereignis.Brecher = std::fmax(Ereignis.Brecher, B);
			}
		}

		// ---- Oberkörper gleicht aus: bleibt senkrecht, solange die Schräglage nicht zu groß ist ----------------------------------
		if (Ladung.Fahrer > 1)
		{
			const double Neig = -Rechts.Z, Klein = Klemme(Neig, -.42, .42) * (1.0 - Stufe(.55, .85, std::fabs(Neig)));
			// dazu Hüfte und Schenkelgurte: bremsen das Rollen, bis etwa 110 Nm
			M += Vor * (.8 * .55 * Ladung.Fahrer * Erde * .34 * Klein + Klemme(140.0 * Neig - 60.0 * Dreh.Skalar(Vor), -110.0, 110.0) * (1.0 - Stufe(.6, .9, std::fabs(Neig))));
		}
		if (WasserImBoot > .5)                                                              // schwappt zur tiefen Seite
		{
			M += Vor * (-WasserImBoot * Erde * Klemme(-Rechts.Z * 1.6, -.13, .13)) + Rechts * (-WasserImBoot * Erde * Klemme(Vor.Z * 1.6, -.35, .35) * .5);
		}

		// ---- Grund, Ufer, Steine -------------------------------------------------------------------------------------------------
		Bodenkraft = 0; double Reib = 0;
		const auto Stoss = [&](const FV3& P, const FV3& No, double Tief, double Steif, double Mue)
		{
			const FV3 V = TempoAn(P); const double VN = V.Skalar(No);
			const double N = std::fmax(0.0, Steif * Tief - Steif * .035 * VN); if (N <= 0) { return; }
			const FV3 VT = V - No * VN; const double T = VT.Laenge();
			const FV3 K = No * N - VT * (Mue * N / std::fmax(T, .03));
			Kraftan(K, P, F, M); Bodenkraft += N * std::fmax(0.0, No.Z); Reib += Mue * N * Klemme01(T / .1);
		};
		for (int I = 0; I < Stuecke; ++I)
		{
			const FStueck& T = Stueck[I]; const FProbe& P = U.Probe[I]; if (P.BodenZ < -1e5) { continue; }
			const FV3 O = Welt({ T.X, T.Y, T.Z }); const double Tief = P.BodenZ + T.HalbH * std::fmax(.75, P.BodenN.Z) - O.Z;
			if (Tief <= 0) { continue; }
			const bool bNass = P.bWasser && P.WasserZ > P.BodenZ + .01;
			Stoss({ O.X, O.Y, O.Z - T.HalbH }, P.BodenN, std::fmin(Tief, .30), std::fmin(9000.0, 400.0 * MasseGesamt), bNass ? .32 : .42);       // TPU auf nassem Fels, sonst Moos und Gras
			Ereignis.SpritzOrt = Ereignis.Spritzer > 0 ? Ereignis.SpritzOrt : O;
		}
		if (Oben.Z > .5)
		{
			for (int Z = 0; Z < 2; ++Z)                                                  // Finnen: weich, bremsen aber
			{
				const FV3 P = Welt(Z == 0 ? FV3{ -1.08, 0, -.10 } : FV3{ 1.03, 0, -.07 }); const FProbe& Q = U.Probe[Z == 0 ? 13 : 12];
				if (Q.BodenZ > P.Z) { Stoss(P, Q.BodenN, std::fmin(Q.BodenZ - P.Z, .12), std::fmin(1200.0, 100.0 * MasseGesamt), .5); }
			}
		}
		for (int I = 0; I < U.Kontakte; ++I) { Stoss(U.Kontakt[I].Ort, U.Kontakt[I].Normale, std::fmin(U.Kontakt[I].Tiefe, .25), std::fmin(14000.0, 800.0 * MasseGesamt), .35); }
		Ereignis.Schrammen = std::fmax(Ereignis.Schrammen, Reib);

		// ---- Leinen, Fisch, Paddel -------------------------------------------------------------------------------------------------
		for (FLeine& L : Leine)
		{
			L.Zug = 0; if (!L.bAktiv) { continue; }
			const FV3 P = Welt(L.AmBoot), D = L.Anker - P; const double W = D.Laenge(); if (W <= L.Laenge || W < 1e-6) { continue; }
			const FV3 E = D * (1.0 / W); const double Ran = -TempoAn(P).Skalar(E);
			L.Zug = Klemme(L.Steif * (W - L.Laenge) + .08 * L.Steif * Ran, 0.0, L.Hoechstens);
			Kraftan(E * L.Zug, P, F, M);
		}
		if (U.Zusatzkraft.Laenge() > 0) { Kraftan(U.Zusatzkraft, U.ZusatzOrt, F, M); }
		FV3 PF{}, PM{};
		if (Nass > .1 || Bodenkraft > 20) { PaddelSchritt(H, U, PF, PM); F += PF; M += PM; }
		SchubMittel += (PF.Skalar(Vor) - SchubMittel) * H / 2.5;

		// ---- Bewegen: Masse je Bootsachse mit dem mitbewegten Wasser ------------------------------------------------------------
		const double Mo = MasseGesamt;
		// Achsen waagerecht und senkrecht zur Welt: gekippt mit dem Boot würde das große mitbewegte Wasser (rund 450 kg) jede Hebebewegung in Vortrieb verwandeln
		const double CG = std::cos(Lage.Gier()), SG = std::sin(Lage.Gier()), AL = (F.X * CG + F.Y * SG) / (Mo + ZL), AQ = (F.Y * CG - F.X * SG) / (Mo + ZQ);
		const FV3 A{ AL * CG - AQ * SG, AL * SG + AQ * CG, F.Z / (Mo + ZH) };
		const FV3 L = { Dreh.Skalar(Vor), Dreh.Skalar(Rechts), Dreh.Skalar(Oben) }, I{ Traeg.X + ZR, Traeg.Y + ZN, Traeg.Z + ZG };
		const FV3 MK = { M.Skalar(Vor), M.Skalar(Rechts), M.Skalar(Oben) }, Kreisel = L.Kreuz({ Traeg.X * L.X, Traeg.Y * L.Y, Traeg.Z * L.Z });
		FV3 LNeu{ L.X + H * (MK.X - Kreisel.X) / I.X, L.Y + H * (MK.Y - Kreisel.Y) / I.Y, L.Z + H * (MK.Z - Kreisel.Z) / I.Z };
		if (Nass <= 0 && Bodenkraft > 0) { LNeu.Z *= 1.0 - Klemme01(3.0 * H); }
		if (KippZeit > 0) { LNeu.X = KippTempo; LNeu.Y *= .9; KippZeit -= H; if (KippZeit <= 0) { LNeu.X = 0; } }      // von Hand umdrehen oder kentern
		Tempo += A * H;
		Dreh = Vor * Klemme(LNeu.X, -8.0, 8.0) + Rechts * Klemme(LNeu.Y, -8.0, 8.0) + Oben * Klemme(LNeu.Z, -5.0, 5.0);
		if (Tempo.Laenge() > 12) { Tempo = Tempo.Einheit() * 12.0; }
		const FV3 MiNeu = Mi + Tempo * H;
		Lage = FQ::AusVektor(Dreh * H) * Lage; Lage.Normiere();
		Ort = MiNeu - Lage.Dreh(SchwerImBoot);
	}
}
