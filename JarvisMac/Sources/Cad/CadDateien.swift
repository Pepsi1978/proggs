import Foundation

/// Druckdatei aus derselben Geometrie wie am Handy (Port von CadDateien.dreiMf und indiziert). ZIP mit eigenem Schreiber, ohne Werkzeuge.
extension Cad {
    enum CadDateien {
        /// 3MF mit Einheit Millimeter; gemeinsame Ecken, damit Slicer eine geschlossene Hülle sehen.
        static func dreiMf(_ netz: Netz, _ name: String) -> Data {
            let (ecken, dreiecke) = indiziert(netz)
            var xml = ""
            xml += "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            xml += "<model unit=\"millimeter\" xml:lang=\"de-DE\" xmlns=\"http://schemas.microsoft.com/3dmanufacturing/core/2015/02\">\n"
            xml += " <metadata name=\"Title\">" + xmlText(name) + "</metadata>\n"
            xml += " <metadata name=\"Application\">Jarvis CAD Skill</metadata>\n"
            xml += " <resources>\n  <object id=\"1\" type=\"model\" name=\"" + xmlText(name) + "\">\n   <mesh>\n    <vertices>\n"
            var i = 0
            while i < ecken.count {
                xml += "     <vertex x=\"" + zahl(ecken[i]) + "\" y=\"" + zahl(ecken[i + 1]) + "\" z=\"" + zahl(ecken[i + 2]) + "\"/>\n"
                i += 3
            }
            xml += "    </vertices>\n    <triangles>\n"
            i = 0
            while i < dreiecke.count {
                xml += "     <triangle v1=\"\(dreiecke[i])\" v2=\"\(dreiecke[i + 1])\" v3=\"\(dreiecke[i + 2])\"/>\n"
                i += 3
            }
            xml += "    </triangles>\n   </mesh>\n  </object>\n </resources>\n <build>\n  <item objectid=\"1\"/>\n </build>\n</model>\n"
            var zip = ZipSchreiber()
            zip.eintrag("[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"model\" ContentType=\"application/vnd.ms-package.3dmanufacturing-3dmodel+xml\"/></Types>\n")
            zip.eintrag("_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Target=\"/3D/3dmodel.model\" Id=\"rel0\" Type=\"http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel\"/></Relationships>\n")
            zip.eintrag("3D/3dmodel.model", xml)
            return zip.fertig()
        }

        private struct Schluessel: Hashable { let x: Int64; let y: Int64; let z: Int64 }

        /// Gemeinsame Ecken (auf 0,1 µm gerundet, wie Kotlin `round` zur geraden Zahl) und Dreiecke als Indizes.
        static func indiziert(_ netz: Netz) -> ([Double], [Int]) {
            var index: [Schluessel: Int] = [:]
            var ecken: [Double] = []
            var tris = [Int](repeating: 0, count: netz.dreiecke * 3)
            for i in 0..<(netz.dreiecke * 3) {
                let x = Double(netz.pos[i * 3]), y = Double(netz.pos[i * 3 + 1]), z = Double(netz.pos[i * 3 + 2])
                let key = Schluessel(x: Int64((x * 1e4).rounded(.toNearestOrEven)), y: Int64((y * 1e4).rounded(.toNearestOrEven)), z: Int64((z * 1e4).rounded(.toNearestOrEven)))
                if let k = index[key] { tris[i] = k } else {
                    ecken += [x, y, z]
                    let k = ecken.count / 3 - 1
                    index[key] = k
                    tris[i] = k
                }
            }
            return (ecken, tris)
        }

        /// Wie Kotlin `String.format(Locale.ROOT, "%.3f", v).trimEnd('0').trimEnd('.')`.
        static func zahl(_ v: Double) -> String { gerundet(v, 3) }

        private static func xmlText(_ s: String) -> String {
            s.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;")
                .replacingOccurrences(of: ">", with: "&gt;").replacingOccurrences(of: "\"", with: "&quot;")
        }
    }

    /// Kleiner ZIP-Schreiber, Methode „stored“ (ohne Kompression): Local Header, Daten, Central Directory, End of Central Directory.
    /// CRC-32 selbst berechnet (Polynom 0xEDB88320). Genügt für 3MF; Slicer lesen ungepackte Einträge.
    struct ZipSchreiber {
        private var daten = Data()
        private var verzeichnis = Data()
        private var anzahl = 0
        private let zeit: UInt16
        private let datum: UInt16

        init(_ jetzt: Date = Date()) {
            var k = Calendar(identifier: .gregorian)
            k.timeZone = .current
            let t = k.dateComponents([.year, .month, .day, .hour, .minute, .second], from: jetzt)
            let jahr = max(1980, min(2107, t.year ?? 1980))
            zeit = UInt16(((t.hour ?? 0) << 11) | ((t.minute ?? 0) << 5) | ((t.second ?? 0) / 2))
            datum = UInt16(((jahr - 1980) << 9) | ((t.month ?? 1) << 5) | (t.day ?? 1))
        }

        private static let tabelle: [UInt32] = (0..<256).map { n -> UInt32 in
            var c = UInt32(n)
            for _ in 0..<8 { c = (c & 1) != 0 ? 0xEDB8_8320 ^ (c >> 1) : c >> 1 }
            return c
        }

        static func crc32(_ d: Data) -> UInt32 {
            var c: UInt32 = 0xFFFF_FFFF
            for b in d { c = tabelle[Int((c ^ UInt32(b)) & 0xFF)] ^ (c >> 8) }
            return c ^ 0xFFFF_FFFF
        }

        private static func le16(_ v: UInt16, _ d: inout Data) { d.append(UInt8(v & 0xFF)); d.append(UInt8(v >> 8)) }
        private static func le32(_ v: UInt32, _ d: inout Data) { for i in 0..<4 { d.append(UInt8((v >> (8 * UInt32(i))) & 0xFF)) } }

        mutating func eintrag(_ pfad: String, _ text: String) { eintrag(pfad, Data(text.utf8)) }

        mutating func eintrag(_ pfad: String, _ inhalt: Data) {
            let name = Data(pfad.utf8)
            let crc = Self.crc32(inhalt)
            let groesse = UInt32(inhalt.count)
            let versatz = UInt32(daten.count)
            // Local File Header
            Self.le32(0x0403_4B50, &daten)
            Self.le16(20, &daten)          // benötigte Version 2.0
            Self.le16(0x0800, &daten)      // Bit 11: Namen in UTF-8
            Self.le16(0, &daten)           // Methode: stored
            Self.le16(zeit, &daten); Self.le16(datum, &daten)
            Self.le32(crc, &daten); Self.le32(groesse, &daten); Self.le32(groesse, &daten)
            Self.le16(UInt16(name.count), &daten); Self.le16(0, &daten)
            daten.append(name)
            daten.append(inhalt)
            // Central Directory Header
            Self.le32(0x0201_4B50, &verzeichnis)
            Self.le16(20, &verzeichnis)    // erstellt mit 2.0
            Self.le16(20, &verzeichnis)
            Self.le16(0x0800, &verzeichnis)
            Self.le16(0, &verzeichnis)
            Self.le16(zeit, &verzeichnis); Self.le16(datum, &verzeichnis)
            Self.le32(crc, &verzeichnis); Self.le32(groesse, &verzeichnis); Self.le32(groesse, &verzeichnis)
            Self.le16(UInt16(name.count), &verzeichnis)
            Self.le16(0, &verzeichnis); Self.le16(0, &verzeichnis) // Extra, Kommentar
            Self.le16(0, &verzeichnis); Self.le16(0, &verzeichnis) // Diskette, interne Attribute
            Self.le32(0, &verzeichnis)                              // externe Attribute
            Self.le32(versatz, &verzeichnis)
            verzeichnis.append(name)
            anzahl += 1
        }

        func fertig() -> Data {
            var aus = daten
            let start = UInt32(aus.count)
            aus.append(verzeichnis)
            // End of Central Directory
            Self.le32(0x0605_4B50, &aus)
            Self.le16(0, &aus); Self.le16(0, &aus)
            Self.le16(UInt16(anzahl), &aus); Self.le16(UInt16(anzahl), &aus)
            Self.le32(UInt32(verzeichnis.count), &aus)
            Self.le32(start, &aus)
            Self.le16(0, &aus)
            return aus
        }
    }
}
