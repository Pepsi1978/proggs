// Kleine Rechenhilfen für die Kerne von Boot, Angel und Fischen: reines C++ ohne Unreal, damit alles ohne Editor prüfbar ist.
// Einheiten: Meter, Kilogramm, Sekunden, Newton. Achsen wie in der Welt: X Osten, Y Süden, Z oben (Linkssystem wie Unreal);
// Kreuzprodukt und Drehung benutzen dieselben Formeln wie FVector und FQuat, die Ergebnisse passen also ohne Umrechnung zusammen.
#pragma once

#include <cmath>
#include <cstdint>

namespace SeeRechnen
{
	constexpr double Pi = 3.14159265358979323846;
	constexpr double Erde = 9.81;
	constexpr double Wasser = 1000.0;         // kg/m³
	constexpr double Luft = 1.23;             // kg/m³

	struct FV3
	{
		double X = 0, Y = 0, Z = 0;
		FV3() = default;
		constexpr FV3(double A, double B, double C) : X(A), Y(B), Z(C) {}
		FV3 operator+(const FV3& O) const { return { X + O.X, Y + O.Y, Z + O.Z }; }
		FV3 operator-(const FV3& O) const { return { X - O.X, Y - O.Y, Z - O.Z }; }
		FV3 operator-() const { return { -X, -Y, -Z }; }
		FV3 operator*(double S) const { return { X * S, Y * S, Z * S }; }
		FV3& operator+=(const FV3& O) { X += O.X; Y += O.Y; Z += O.Z; return *this; }
		FV3& operator-=(const FV3& O) { X -= O.X; Y -= O.Y; Z -= O.Z; return *this; }
		FV3& operator*=(double S) { X *= S; Y *= S; Z *= S; return *this; }
		double Skalar(const FV3& O) const { return X * O.X + Y * O.Y + Z * O.Z; }
		FV3 Kreuz(const FV3& O) const { return { Y * O.Z - Z * O.Y, Z * O.X - X * O.Z, X * O.Y - Y * O.X }; }
		double Laenge() const { return std::sqrt(X * X + Y * Y + Z * Z); }
		double LaengeFlach() const { return std::sqrt(X * X + Y * Y); }
		FV3 Einheit() const { const double L = Laenge(); return L > 1e-9 ? FV3{ X / L, Y / L, Z / L } : FV3{}; }
	};

	/** Einheitsquaternion, gleiche Reihenfolge und Drehformel wie FQuat */
	struct FQ
	{
		double X = 0, Y = 0, Z = 0, W = 1;
		FV3 Dreh(const FV3& V) const
		{
			const FV3 Q{ X, Y, Z }; const FV3 T = Q.Kreuz(V) * 2.0;
			return V + T * W + Q.Kreuz(T);
		}
		FV3 Zurueck(const FV3& V) const { return FQ{ -X, -Y, -Z, W }.Dreh(V); }
		FQ operator*(const FQ& O) const
		{
			return { W * O.X + X * O.W + Y * O.Z - Z * O.Y, W * O.Y - X * O.Z + Y * O.W + Z * O.X, W * O.Z + X * O.Y - Y * O.X + Z * O.W, W * O.W - X * O.X - Y * O.Y - Z * O.Z };
		}
		void Normiere() { const double L = std::sqrt(X * X + Y * Y + Z * Z + W * W); X /= L; Y /= L; Z /= L; W /= L; }
		/** Drehung um einen kleinen oder großen Drehvektor (rad) */
		static FQ AusVektor(const FV3& R)
		{
			const double A = R.Laenge(); if (A < 1e-12) { return {}; }
			const double S = std::sin(A * .5) / A; return { R.X * S, R.Y * S, R.Z * S, std::cos(A * .5) };
		}
		double Gier() const { const FV3 V = Dreh({ 1, 0, 0 }); return std::atan2(V.Y, V.X); }
	};

	inline double Klemme(double X, double A, double B) { return X < A ? A : (X > B ? B : X); }
	inline double Klemme01(double X) { return Klemme(X, 0.0, 1.0); }
	inline double Misch(double A, double B, double T) { return A + (B - A) * T; }
	inline double Stufe(double A, double B, double X) { const double T = Klemme01((X - A) / (B - A)); return T * T * (3.0 - 2.0 * T); }
	inline double Hin(double Jetzt, double Ziel, double Dt, double Zeit) { return Jetzt + (Ziel - Jetzt) * (1.0 - std::exp(-Dt / Zeit)); }
	inline double Winkel(double A) { while (A > Pi) { A -= 2 * Pi; } while (A < -Pi) { A += 2 * Pi; } return A; }

	/** Windtempo in Höhe Z (m) über Wasser aus dem 10-m-Wind: logarithmisches Profil, Rauigkeit 0,5 mm */
	inline double WindInHoehe(double U10, double Z) { return U10 * Klemme(std::log(std::fmax(Z, .02) / .0005) / std::log(10.0 / .0005), 0.0, 1.3); }

	/** Zufallszahlen, überall gleich (PCG32) */
	struct FZufall
	{
		uint64_t Stand = 0x853c49e6748fea9bULL;
		FZufall() = default;
		explicit FZufall(uint64_t Saat) : Stand(Saat * 6364136223846793005ULL + 1442695040888963407ULL) { Zahl(); Zahl(); }
		uint32_t Zahl()
		{
			const uint64_t Alt = Stand; Stand = Alt * 6364136223846793005ULL + 1442695040888963407ULL;
			const uint32_t X = static_cast<uint32_t>(((Alt >> 18u) ^ Alt) >> 27u), R = static_cast<uint32_t>(Alt >> 59u);
			return (X >> R) | (X << ((32u - R) & 31u));
		}
		double Eins() { return Zahl() / 4294967296.0; }
		double Von(double A, double B) { return A + (B - A) * Eins(); }
		double Gauss() { return std::sqrt(-2.0 * std::log(std::fmax(1e-12, Eins()))) * std::cos(2 * Pi * Eins()); }
	};
}
