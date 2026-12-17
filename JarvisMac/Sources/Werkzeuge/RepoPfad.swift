import Foundation

/// Pfad, Zweig und Aktion für repo_lesen, ohne git prüfbar, wie RepoPfad am Handy (1.8.1089, 1.8.1090).
///
/// Hintergrund (17.12.2026): Ein Modell rief aktion=dateien ohne pfad auf. Gemeint ist die oberste Ebene; das Handy brach mit einem
/// Fehler ab, der Mac listete die ersten 800 Dateien des ganzen Repos.
enum RepoPfad {
    /// Bereinigter Pfad ohne führende/abschließende Schrägstriche und ohne „.“-Glieder; nil bei „..“ (ungültig).
    /// [wurzel]: Liegt das Repo am Mac dort, meint „<wurzel>/Jarvis“ dasselbe wie „Jarvis“.
    static func normalisieren(_ roh: String, wurzel: String = "") -> String? {
        var p = roh.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "\\", with: "/")
        if !wurzel.isEmpty, (p + "/").hasPrefix(wurzel + "/") { p = String(p.dropFirst(wurzel.count)) }
        let teile = p.components(separatedBy: "/").filter { !$0.isEmpty && $0 != "." }
        return teile.contains("..") ? nil : teile.joined(separator: "/")
    }

    /// Zweig oder Commit; leer bleibt leer (am Mac der aktuelle Arbeitsstand statt main wie am Handy). nil, wenn er als Option von git
    /// oder als Bereich gelesen werden könnte („..“, „.“- oder leeres Glied, führendes „-“, Steuerzeichen).
    static func zweig(_ roh: String) -> String? {
        let z = roh.trimmingCharacters(in: .whitespacesAndNewlines)
        if z.isEmpty { return "" }
        let ungueltig = z.contains("..") || z.hasPrefix("-") || z.unicodeScalars.contains { $0.properties.generalCategory == .control || $0 == "\\" }
            || z.components(separatedBy: "/").contains { $0.isEmpty || $0 == "." }
        return ungueltig ? nil : z
    }

    /// Tatsächlich auszuführende Aktion: dateien ohne pfad wird zur Übersicht der obersten Ebene.
    static func aktion(_ aktion: String, pfad: String) -> String { aktion == "dateien" && pfad.isEmpty ? "projekte" : aktion }
}
