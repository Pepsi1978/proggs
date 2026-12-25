// Rechenkern des Packrafts: starrer Körper mit sechs Freiheitsgraden, Auftrieb an 16 Schlauchstücken, Doppelpaddel als Blatt im Wasser,
// Wind, Wellen, Bodenberührung, Leinen, Wasser im Boot, Kentern. Reines C++ ohne Unreal (Prüfung: Werkzeug/boot_angeln_pruefen.py).
// Maße: MRS Nomad S1D nach dem Blender-Modell (Material/Modelle/Packraft/rumpf.py). Ursprung = Bodenmitte, Bug = +X, rechts = +Y.
#pragma once

#include "SeeRechnen.h"

namespace BootKern
{
	using namespace SeeRechnen;

	/** Ein Stück Schlauch: elliptischer Querschnitt */
	struct FStueck { double X, Y, Z, HalbB, HalbH, Laenge, BodenB; };
	constexpr int Stuecke = 16;
	extern const FStueck Stueck[Stuecke];

	constexpr double SitzX = -.165, SitzZ = .098;                 // Sitzpunkt wie am Modell
	constexpr double SuellZ = .34;                                // Oberkante des Süllrands

	/** Was im Boot ist. Schwerpunkte im Bootssystem. */
	struct FLadung
	{
		double Boot = 6.3;                                        // Rumpf, Verdeck, Sitz, Lehne (kg)
		double Fahrer = 0;                                        // 0 = niemand im Boot
		double Tasche = 0;                                        // Reisetasche hinter dem Sitz
		double Rute = 0;
		bool bSpritzdecke = true;                                 // geschlossen
	};

	/** Wasser und Boden an einem Schlauchstück, Welt in m */
	struct FProbe { double WasserZ = 0; bool bWasser = false; double BodenZ = -1e6; FV3 BodenN{ 0, 0, 1 }; };
	struct FKontakt { FV3 Ort, Normale; double Tiefe = 0; };      // Steine, Stämme (aus der Engine)

	/** Eine Leine: Festmacher, Zugleine in der Hand, gehakter Fisch */
	struct FLeine { bool bAktiv = false; FV3 Anker, AmBoot; double Laenge = 2; double Steif = 1500; double Hoechstens = 600; double Zug = 0; };

	struct FUmfeld
	{
		FProbe Probe[Stuecke];
		FV3 Wind;                                                 // 10-m-Wind mit Böen, m/s (wohin)
		FV3 WasserTempo;                                          // Umlaufbewegung der Wellen und Drift am Boot, m/s
		double WellenTempo = 0;                                   // Laufgeschwindigkeit der Hauptwelle, m/s
		double RegenMmH = 0;
		FKontakt Kontakt[12]; int Kontakte = 0;
		FV3 Zusatzkraft, ZusatzOrt;                               // z. B. Zug eines Fischs an der Rute (N, Welt m)
	};

	struct FSteuer
	{
		double Vor = 0;                                           // -1 rückwärts … 1 vorwärts
		double Rechts = 0;                                        // -1 … 1
		bool bKraeftig = false;
		bool bStuetzen = false;                                   // Blatt flach aufs Wasser: Paddelstütze
		int Einzelschlag = 0;                                     // -1 links, 1 rechts: ein einzelner Schlag von Hand
		bool bPaddelBereit = true;                                // false: Hände belegt (Rute) oder kein Paddel
		bool bSchoepfen = false;
	};

	enum class EPhase : uint8_t { Ruhe, Wasser, Luft, Stuetze };
	struct FPaddel
	{
		EPhase Phase = EPhase::Ruhe;
		int Seite = 1;                                            // 1 rechts, -1 links
		double Zeit = 0, Dauer = 1;                               // innerhalb der Phase, s
		double S = 0;                                             // 0..1 durch den Schlag
		bool bRueck = false;                                      // Rückwärtsschlag
		double Bogen = 0;                                         // 0 gerader Schlag, 1 weiter Bogenschlag
		double Staerke = 1;
		FV3 Blatt;                                                // Blattmitte im Bootssystem
		double Kraft = 0;                                         // am Blatt, N
		double Eintauch = 0;                                      // 0..1
		int Zaehler = 0;                                          // fertige Schläge
	};

	/** Ereignisse des letzten Schritts, für Bild und Ton */
	struct FEreignis
	{
		bool bEintauchen = false; int Seite = 0; double SchlagKraft = 0;
		double Spritzer = 0; FV3 SpritzOrt;                       // 0..1
		double Brecher = 0;                                       // 0..1
		double Schrammen = 0;                                     // Reibung am Grund, N
		bool bGekentert = false;
	};

	class FBoot
	{
	public:
		FLadung Ladung;
		FSteuer Steuer;
		FLeine Leine[3];                                          // 0 Festmacher, 1 Hand am Boot, 2 frei
		double Halt = 0;                                          // >0: ein Schwimmer hängt am Boot (Widerstandsfläche m²)
		double Luftdruck = 1;                                     // 1 = voll aufgepumpt

		FV3 Ort, Tempo;                                           // Ursprung (Bodenmitte) und Tempo des Schwerpunkts, Welt
		FQ Lage;
		FV3 Dreh;                                                 // Drehgeschwindigkeit, Welt, rad/s
		double WasserImBoot = 0;                                  // kg
		double Kraftreserve = 1;                                  // 0 erschöpft … 1 frisch
		FPaddel Paddel;
		FEreignis Ereignis;

		void Setze(const FV3& NeuerOrt, double Gier);             // aufrecht, in Ruhe
		/** Um die Längsachse drehen (Grad, positiv hebt die rechte Seite), gleichmäßig in dieser Zeit: umdrehen, aufrichten, kentern */
		void Kippe(double Grad, double Sekunden);
		bool Kippt() const { return KippZeit > 0; }
		/** Rechnet Dt weiter (intern in Teilschritten von höchstens 1/240 s) */
		void Schritt(double Dt, const FUmfeld& U);

		FV3 Welt(const FV3& ImBoot) const { return Ort + Lage.Dreh(ImBoot); }
		FV3 TempoAn(const FV3& Punkt) const { return Tempo + Dreh.Kreuz(Punkt - Mitte()); }
		FV3 Mitte() const { return Ort + Lage.Dreh(SchwerImBoot); }
		double Masse() const { return MasseGesamt; }
		/** Neigungen in Grad: Krängung (rechts tief positiv), Trimm (Bug hoch positiv), gegen die Waagerechte */
		double Kraengung() const; double Trimm() const;
		double Tiefgang() const { return TiefgangMitte; }         // m unter der Wasserfläche, Bodenmitte
		double Fahrt() const { return FahrtVoraus; }              // m/s durchs Wasser, voraus positiv
		bool Schwimmt() const { return Auftrieb > .25 * MasseGesamt * Erde; }
		bool AmBoden() const { return Bodenkraft > 20.0; }
		bool Umgedreht() const { return Lage.Dreh({ 0, 0, 1 }).Z < 0; }
		double AuftriebN() const { return Auftrieb; }
		double PaddelSchub() const { return SchubMittel; }
		/** Ladung geändert: Masse, Schwerpunkt und Trägheit neu */
		void Berechne();
		void Vergiss() { bWasserAlt = false; }                    // nach einem Ortssprung

	private:
		void Teil(double H, const FUmfeld& U, double Seit);
		void PaddelSchritt(double H, const FUmfeld& U, FV3& F, FV3& M);
		void BeginneSchlag(int Seite, bool bRueck, double Bogen, double Staerke);
		void NaechsterSchlag();
		void Kraftan(const FV3& F, const FV3& Punkt, FV3& Fs, FV3& Ms) const { Fs += F; Ms += (Punkt - Mitte()).Kreuz(F); }

		double MasseGesamt = 6.3; FV3 SchwerImBoot{ 0, 0, .13 }, Traeg{ 1, 5, 5 };
		// Wasserfläche als Ebene durch die Proben, dazu geglättete Raten
		double WasserAlt[Stuecke] = {}, WasserRate[Stuecke] = {}; bool bWasserAlt = false;
		double H0 = 0, GX = 0, GY = 0, RateH = 0, RateX = 0, RateY = 0, BeschlH = 0, BeschlX = 0, BeschlY = 0; bool bEbene = false;
		double Auftrieb = 0, Bodenkraft = 0, TiefgangMitte = 0, FahrtVoraus = 0, SchubMittel = 0, KenterZeit = 0, RuheZeit = 0, SpritzPause = 0, KippZeit = 0, KippTempo = 0, Kurs = 0, SchubX = 0, SchubY = 0;
		int LetzteSeite = -1, Vorgemerkt = 0;
		FZufall Zufall{ 77 };
	};
}
