// Rechenkern des Lagerfeuers: einzelne Scheite, Glutbett, Flamme, Rauch, Funken, Licht, Hitze am Ort. Reines C++ ohne Unreal.
// Prüfung: Werkzeug/feuer_pruefen.py. Quellen und Herleitungen: Recherche/feuer-stand.md. Einheiten m, kg, s, K, kW, kW/m2.
//
// Gedanke: Jedes Scheit bekommt einen Wärmestrom aus Glut, Flammen und eigener Flamme. Daraus folgen Trocknen, Anbrennen und Ausgasen. Reichen die
// Gase für eine Flamme, heizt sie das Feuer wieder an; reichen sie nicht, raucht es nur. So geht ein einzelnes Scheit von selbst aus und mehrere halten sich.
#pragma once

#include <cstdint>
#include <vector>

namespace FeuerKern
{
	enum EArt : int { Kiefer, Fichte, Birke, ArtZahl };
	enum EForm : int { Rund, Gespalten, Stock, Reisig, Zapfen, Zunder, FormZahl };

	struct FHolzart
	{
		const char* Name;
		double Dichte;                 // darrtrocken, kg/m3
		double CdJeKw;                 // Lichtstärke je kW Flammenleistung
		double Funken, Rauch;          // Verhältnis zu Kiefer
		double Kohle;                  // Anteil Holzkohle nach dem Ausgasen
		double Asche;                  // Anteil Asche
	};
	extern const FHolzart Arten[ArtZahl];
	extern const char* const FormNamen[FormZahl];

	/** Ein Stück Brennstoff. Dicke = Durchmesser eines gleich starken Rundholzes; Anzahl > 1 nur bei Reisigbündeln */
	struct FScheit
	{
		int Nr = 0, Art = Kiefer, Form = Rund, Anzahl = 1, Platz = -1;
		double Laenge = .35, Dicke = .08;
		double Holz0 = 0, Holz = 0;    // trockenes, noch nicht ausgegastes Holz
		double Wasser = 0, Nass = 0;   // im Holz und als Regen auf der Oberfläche
		double Kohle = 0, Asche = 0;
		double Anbrand = 0;            // 0..1: bei 1 entzündet es sich, sobald eine Flamme in der Nähe ist
		double Brand = .08;            // 0..1: Anteil der Oberfläche, der schon mitbrennt (ab Anbrand = 1)
		double Flamme = 0;             // 0..1
		double Temp = 288;             // Oberfläche
		double Alter = 0;              // s seit dem Auflegen
		double Leistung = 0;           // Flammenleistung zuletzt, kW

		double Feuchte() const { return Holz > 1e-6 ? (Wasser + Nass) / Holz : 0; }      // bezogen auf trockenes Holz
		double Masse() const { return Holz + Wasser + Nass + Kohle + Asche; }
		/** 0 frisch .. 1 ganz verkohlt */
		double Verkohlung() const { return Holz0 > 0 ? 1.0 - Holz / Holz0 : 1.0; }
		/** jetziger Durchmesser samt Kohle: Kohle hält die Form, solange sie nicht abgebrannt ist */
		double DickeJetzt() const;
		double Flaeche() const;        // Mantelfläche zu Beginn
	};
	/** Feuchte = Wasser zu trockenem Holz (0,18 = lange gelagert, 0,35 = totes Holz nach Regen, 0,9 = frisch geschlagen) */
	FScheit Stueck(int Art, int Form, double Laenge, double Dicke, double Feuchte, int Anzahl = 1);

	struct FUmwelt
	{
		double Wind = 0;               // m/s in 10 m Höhe, in diesem Augenblick
		double RegenMmh = 0;
		double Luft = 288;             // K
	};
	/** Bauart der Feuerstelle */
	struct FGrube
	{
		double Radius = .25;           // innen
		double Windschutz = .30;       // Anteil des 10-m-Windes, der am Feuer ankommt (Lichtung, Steinring)
		double Zug = 1.0;              // Kamin (Hobo-Kocher) > 1
		double QuerWinkel = 5.27, QuerNeigung = .37;      // rad: wohin und wie steil ein langes Stück über dem Steinrand liegt
	};
	struct FBett { double Kohle = 0, Asche = 0, Decke = 1, Temp = 288; };

	/** Heiße Luft und Strahlung an einem Ort */
	struct FHitze { double Gas = 288, StrahlungKw = 0; bool bFlamme = false; };

	class FFeuer
	{
	public:
		explicit FFeuer(uint32_t Saat = 1, FGrube G = {}) : Grube(G), Z(Saat ? Saat : 1) {}

		int Lege(FScheit S);                                       // -> Nr
		bool Nimm(int Nr, FScheit& Aus);
		/** Funken vom Feuerstahl: Chance je Schlag 0..1 auf den besten Zunder; bei Erfolg brennt er */
		double ZuendChance(const FUmwelt& U) const;
		bool Schlage(const FUmwelt& U);
		/** Offene Flamme (Streichholz, brennender Span) an alle kleinen Stücke */
		void Zuende();
		/** Asche abschütteln, Glut zusammenschieben: mehr Hitze, viele Funken */
		void Schuere();
		void Loesche(double LiterWasser);
		/** Alte, fast verbrannte Stücke in die Asche schieben, damit neues Holz Platz hat */
		void RaeumeReste();
		void Schritt(double Dt, const FUmwelt& U);

		// ----- Auskünfte -----
		const std::vector<FScheit>& Scheite() const { return Holz; }
		std::vector<FScheit>& Scheite() { return Holz; }
		const FBett& Bett() const { return Glut; }
		FBett& Bett() { return Glut; }
		const FGrube& HoleGrube() const { return Grube; }
		double Leistung() const { return PFlamme; }                // Flamme, kW
		double GlutLeistung() const { return PGlut; }              // Kohle in Bett und Scheiten, kW
		double Abbrand() const { return Verlust; }                 // Massenverlust samt Wasser, kg/s
		double Rauch() const { return RauchGs; }                   // Schwebstaub, g/s
		double Dampf() const { return DampfGs; }                   // Wasserdampf, g/s
		double FunkenJeS() const { return Funken; }
		/** Einmaliger Funkenstoß seit der letzten Frage (Schüren, Nachlegen, platzende Harzgallen) */
		int NimmFunkenstoss() { const int N = static_cast<int>(Stoss); Stoss -= N; return N; }
		int NimmKnacken() { const int N = Knack; Knack = 0; return N; }
		double Durchmesser() const { return DFlamme; }             // brennende Grundfläche als Kreis
		double Hoehe() const { return HFlamme; }                   // mittlere Flammenhöhe über der Grundfläche
		double WindAmFeuer(const FUmwelt& U) const { return U.Wind * Grube.Windschutz; }
		double Neigung(const FUmwelt& U) const;                    // rad aus der Senkrechten
		double Takt() const;                                       // Flackern, Hz
		double KerzenFlamme() const { return CdFlamme; }           // cd
		double KerzenGlut() const;                                 // cd
		double GlutTemp() const { return Glut.Temp; }
		double GlutDeckung() const;                                // 0..1 der Grube
		bool Brennt() const { return PFlamme > .02; }
		bool Glueht() const { return Glut.Temp > 750 && Glut.Kohle > .003; }
		/** Ort relativ zur Mitte der Grube: Mit = Abstand in Windrichtung, Quer, Hoch über dem Boden */
		FHitze HitzeBei(double Mit, double Quer, double Hoch, const FUmwelt& U) const;
		/** Wärmestrahlung auf eine Person im Abstand, kW/m2 */
		double StrahlungAuf(double AbstandM) const;
		double Brennstoff() const;                                 // kg trockenes Holz und Kohle

	private:
		double Zufall();
		void Teilschritt(double Dt, const FUmwelt& U);
		std::vector<FScheit> Holz;
		FBett Glut;
		FGrube Grube;
		uint32_t Z;
		int NaechsteNr = 1, Knack = 0;
		double PFlamme = 0, PGlut = 0, Verlust = 0, RauchGs = 0, DampfGs = 0, Funken = 0, Stoss = 0, DFlamme = .1, HFlamme = 0, CdFlamme = 0;
	};

	// ----- Formeln, einzeln prüfbar -----
	double Flammenhoehe(double Kw, double D);                      // Heskestad 1983
	double Flackertakt(double D);                                  // Cetegen und Ahmed 1993
	double WindNeigung(double WindMs, double GasKgM2s, double D);  // American Gas Association 1973, rad
	double Rueckgang(double Dicke);                                // m/s, Babrauskas (Holzstapel, SFPE)
	double Anbrennzeit(double Kwm2, double Dichte, double Feuchte, double Dicke);
	double Leuchtdichte(double Kelvin);                            // schwarzer Körper, cd/m2

	// ----- Anordnung in der Grube, für Bild und Kochen -----
	/** Platz eines Scheits: Mitte in m ab Grubenmitte (Hoch über Boden), Gier und Neigung in rad */
	struct FLage { double X = 0, Y = 0, Z = 0, Gier = 0, Nick = 0; bool bWaagerecht = false; };      // bWaagerecht: gemessen zur Waagerechten statt zum Boden
	constexpr int Plaetze = 10, Querplatz = 90;                        // Querplatz: ein Ende in der Asche, das andere ragt über den Steinrand
	/** Platz für ein neues Stück; -1 = voll. Dünne Stöcke und Kleinzeug zählen nicht zu den zehn Plätzen der Scheite */
	int FreierPlatz(const std::vector<FScheit>& S, int Form, double Dicke);
	FLage Lage(const std::vector<FScheit>& S, int Index, const FGrube& G);

	/** Woher die Flammen kommen: die stärksten brennenden Stücke als waagerechte Strecken (m ab Grubenmitte). Staerke 0..1 */
	constexpr int QuellenZahl = 6;
	struct FQuelle { double X = 0, Y = 0, Z = .05, HalbX = .02, HalbY = 0, Radius = .03, Staerke = 0; };
	void Quellen(const FFeuer& F, FQuelle (&Aus)[QuellenZahl]);

	// ----- Holz machen -----
	/** Sekunden für einen Schnitt mit der Klappsäge */
	double SaegeZeit(int Art, double Dicke, double Feuchte);
	/** Nötige gute Axthiebe, um ein Rundholz zu spalten */
	int Hiebe(int Art, double Dicke, double Laenge, double Feuchte);
	/** Wie viele Teile daraus werden (1 = zu dünn zum Spalten) */
	int Spaltteile(double Dicke);
	/** Gleichgewicht und Trocknen eines Stapels: neue Feuchte nach Dt Sekunden */
	double Trocknen(double Feuchte, double Dicke, double RegenMmh, double LuftFeuchte, double FeuerKwm2, double Dt);
}
