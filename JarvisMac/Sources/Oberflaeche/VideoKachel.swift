import AppKit
import SwiftUI

/// Kachel eines angehängten Videos (Eingabe und Franks Nachricht): Vorschaubild oder Filmsymbol, darunter Länge und Name.
/// Ohne mitgegebene Vorschau lädt sie sie selbst nach; ist die Datei weg, bleibt das Filmsymbol.
struct VideoKachel: View {
    let video: VideoVerweis
    let hoehe: CGFloat
    var vorschau: Data? = nil
    @State private var geladen: Data?

    var body: some View {
        let breite = hoehe * 16 / 9
        VStack(alignment: .leading, spacing: 3) {
            ZStack {
                if let d = vorschau ?? geladen, let bild = NSImage(data: d) {
                    Image(nsImage: bild).resizable().scaledToFill().frame(width: breite, height: hoehe).clipped()
                } else {
                    Rectangle().fill(Farbe.glas(0.12))
                }
                Image(systemName: "play.fill").font(.system(size: hoehe / 4)).foregroundStyle(.white).shadow(radius: 3)
                Text(video.laengeText).font(.jarvis(10)).foregroundStyle(.white)
                    .padding(.horizontal, 4).padding(.vertical, 1)
                    .background(RoundedRectangle(cornerRadius: 4).fill(Color.black.opacity(0.6)))
                    .padding(4)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
            }
            .frame(width: breite, height: hoehe)
            .clipShape(RoundedRectangle(cornerRadius: 10))
            Text(video.name).font(.jarvis(11)).foregroundStyle(Farbe.text2).lineLimit(1).truncationMode(.middle).frame(maxWidth: breite, alignment: .leading)
        }
        .help(video.pfad)
        .task(id: video.pfad) {
            guard vorschau == nil, geladen == nil else { return }
            geladen = await VideoQuelle.vorschau(video.pfad, info: video.info, kante: Int(hoehe * 2))
        }
    }
}
