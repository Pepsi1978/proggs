// Rechenkern für Boden und Wasser: reines C++ ohne Unreal, damit er sich außerhalb des Editors prüfen lässt
// (Werkzeug/figur_pruefen.py). Alle Längen in cm, Achsen wie in der Welt: X Osten, Y Süden, Z 0 = Wasserspiegel.
//
// Vorbilder, die Zeile für Zeile übereinstimmen müssen:
//   Boden  = Werkzeug/bau/07_boden.py, Knoten "dp" (Verschiebung) samt GRUND (Hash und Rauschen)
//   Wasser = Werkzeug/bau/13_wasser.py, Funktion see10
// Ändert sich dort etwas, hier nachziehen. Werkzeug/figur_daten.py meldet eine Abweichung über Prüfsummen.
#pragma once

#include <cstdint>

namespace SeeKern
{
	/** 16-Bit-Karte, Zeile = Y, Spalte = X. Gehört dem Aufrufer. */
	struct FKarte16
	{
		const uint16_t* Daten = nullptr;
		int32_t Breite = 0;
		int32_t Hoehe = 0;
		bool Da() const { return Daten != nullptr && Breite > 1 && Hoehe > 1; }
	};

	struct FVek
	{
		double X = 0, Y = 0, Z = 0;
	};

	struct FBoden
	{
		FKarte16 Grund;              // Grundform der Landschaft (2-m-Raster, 0,5 cm je Stufe)
		FKarte16 Huegel;             // Hügel-Ebene, nur nötig bei HuegelAnteil > 0
		FKarte16 Insel;              // Relief der Insel, 72 x 72 m
		FKarte16 Wald, Fels;         // kachelbares Weltrelief, 32 x 32 m
		float HuegelAnteil = 0.f;    // Stärke der Hügel-Ebene 0..1
		double UrsprungX = -604600.0, UrsprungY = -446100.0;   // Ort des ersten Rasterpunkts
		double Raster = 200.0;       // Punktabstand = Landschaftsskalierung X und Y
		double SkalaZ = 64.0;        // Landschaftsskalierung Z
		bool Da() const { return Grund.Da() && Insel.Da() && Wald.Da() && Fels.Da(); }
	};

	/** Eine 2-m-Zelle der Landschaft: vier Eckhöhen und vier Ecknormalen (Reihenfolge 00, 10, 01, 11). Zwischenspeicher je Thread. */
	struct FZelle
	{
		int32_t I = INT32_MIN, J = INT32_MIN;
		float Z[4] = {};
		float N[4][3] = {};
	};

	/** Alles, was an einem Grundpunkt bekannt ist */
	struct FBodenPunkt
	{
		FVek Ort;                    // verschobener Punkt der sichtbaren Oberfläche
		float GrundZ = 0;            // Höhe der unverschobenen Landschaft
		float Hub = 0;               // Länge der Verschiebung in cm (mit Vorzeichen)
		float Fels = 0;              // Felsanteil 0..1 (auf der Insel geschätzt nach derselben Regel)
		float NX = 0, NY = 0, NZ = 1;// Normale der Landschaft
	};

	// --- Rauschen (ganzzahliger Hash, gleich wie im Material) ---
	float Zelle(int32_t I, int32_t J);                    // h(i)
	float Rauschen(float X, float Y);                     // v(p)
	float Rauschen3(float X, float Y);                    // f3(p)
	float Glatt(float A, float B, float X);               // smoothstep

	// --- Boden ---
	/** Höhe der unverschobenen Landschaft, dieselben Dreiecke wie das Nanite-Netz */
	float GrundHoehe(const FBoden& B, double X, double Y, FZelle& Merker);
	/** Verschiebung in cm am Grundpunkt W mit Normale N (normiert) */
	float Hub(const FBoden& B, float WX, float WY, float WZ, float NZ, float* FelsAus = nullptr);
	/** Grundpunkt (X, Y) -> Punkt der sichtbaren, verschobenen Oberfläche. Bei Hanglage wandert er auch seitlich. */
	FBodenPunkt Verschoben(const FBoden& B, double X, double Y, FZelle& Merker);
	/** Höhe der sichtbaren Oberfläche genau über dem Weltpunkt (X, Y): sucht den passenden Grundpunkt. */
	FBodenPunkt Oberflaeche(const FBoden& B, double X, double Y, FZelle& Merker);

	// --- Wasser ---
	struct FWelle
	{
		float DX = 0, DY = 0, DZ = 0;    // Verschiebung in m
		float SX = 0, SY = 0;            // Neigung
		float HS = 0;                    // Wellenhöhe (signifikant) in m
	};
	/** Zahlen des Seegangs. Werkzeug/figur_daten.py liest sie aus 13_wasser.py und schreibt sie nach wellen.see; hier steht der Stand vom 25.12.2026, 15:31 Uhr. */
	struct FWellenTafel
	{
		static constexpr int32_t Hoechstens = 24;
		int32_t Anzahl = 12;
		float Laenge[Hoechstens] = { 27.f, 20.5f, 15.5f, 11.8f, 9.f, 6.9f, 5.3f, 4.05f, 3.1f, 2.35f, 1.8f, 1.35f };
		float Drehung[Hoechstens] = { .05f, -.16f, .12f, -.28f, .20f, -.10f, .34f, -.24f, .06f, .42f, -.46f, .28f };
		float SturmAb = 17.f, SturmBis = 30.f;                                   // smoothstep(17, 30, U)
		float HsFaktor = .042f, HsAb = .9f, HsSpanne = 3.2f, HsSturm = .30f;
		float LpFaktor = 1.2f, LpMin = .5f, LpHoch = .667f, LpSturm = .35f;
		float Waagerecht = .85f;
		float ZahmMin = 1.f, ZahmBis = .3f;                                      // Dämpfung am Ufer: lerp(ZahmMin, 1, smoothstep(0, ZahmBis, Abstand))
	};
	/** p in m, T = Material-Zeit (= UWorld::GetTimeSeconds), U = Wind m/s, Richtung in rad, Zellgröße des Netzes in m */
	FWelle See10(const FWellenTafel& Tafel, float PX, float PY, float T, float U, float Richtung, float ZelleM);

	/** Seemaske: zwei Kanäle je Punkt, R = See mit Rand, G = Uferabstand */
	struct FSeemaske
	{
		const uint8_t* Daten = nullptr;
		int32_t Breite = 0, Hoehe = 0;
		bool Da() const { return Daten != nullptr && Breite > 1 && Hoehe > 1; }
		void Lies(float PX, float PY, float& See, float& Abstand) const;   // p in m
	};
	/** Höhe der Wasseroberfläche über dem Weltpunkt in cm. false = hier ist kein See. */
	bool Wasserspiegel(const FSeemaske& M, const FWellenTafel& Tafel, double X, double Y, float T, float U, float Richtung, float& ZAus);
}
