// Verbindet den Bootskern mit Seegang und Boden: dieselben Funktionen, die auch das Spiel und das Wassermaterial benutzen (Kern/SeeKern). Reines C++.
#pragma once

#include "BootKern.h"
#include "SeeKern.h"

namespace BootKern
{
	struct FSeegang
	{
		const SeeKern::FBoden* Boden = nullptr;                   // darf fehlen: dann überall tief
		SeeKern::FSeemaske Maske;                                 // leer: überall See
		const SeeKern::FWellenTafel* Tafel = nullptr;
		float Zeit = 0, WindMs = 0, WindRad = 0;                  // genau die Werte, die im Wassermaterial stehen
	};

	/** Wasserhöhe (m) am Weltpunkt (m). false = kein See. */
	bool WasserHoehe(const FSeegang& S, double X, double Y, double& Z);
	/** Geschwindigkeit des Wassers an der Oberfläche: Umlaufbewegung der Wellen, die länger als etwa das Boot sind, und Winddrift */
	FV3 WasserTempo(const FSeegang& S, double X, double Y, double WellenAbMeter);
	/** Laufgeschwindigkeit der Hauptwelle, m/s */
	double WellenTempo(const FSeegang& S);
	/** Füllt Wasser und Boden für alle 16 Schlauchstücke */
	void Fuelle(const FSeegang& S, const FBoot& Boot, FUmfeld& U, SeeKern::FZelle& Merker);
}
