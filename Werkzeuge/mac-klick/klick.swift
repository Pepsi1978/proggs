// Echter Mausklick bzw. Mauszug am Mac (CGEvent), für Sichttests per Fernsteuerung.
// osascript „click at“ erreicht nur Bedienelemente der Bedienungshilfe, nicht SceneKit-/Canvas-Flächen.
// Bauen: DEVELOPER_DIR=/Library/Developer/CommandLineTools swiftc -O klick.swift -o <scratchpad>/klick
// Aufruf: klick X Y (Punkte, nicht Pixel) · klick X Y zug X2 Y2

import CoreGraphics
import Foundation
let a = CommandLine.arguments
let p = CGPoint(x: Double(a[1])!, y: Double(a[2])!)
let art = a.count > 3 ? a[3] : "klick"
if art == "zug" {
    let q = CGPoint(x: Double(a[4])!, y: Double(a[5])!)
    CGEvent(mouseEventSource: nil, mouseType: .leftMouseDown, mouseCursorPosition: p, mouseButton: .left)?.post(tap: .cghidEventTap)
    for i in 1...20 { let t = Double(i) / 20; let r = CGPoint(x: p.x + (q.x - p.x) * t, y: p.y + (q.y - p.y) * t)
        CGEvent(mouseEventSource: nil, mouseType: .leftMouseDragged, mouseCursorPosition: r, mouseButton: .left)?.post(tap: .cghidEventTap); usleep(15000) }
    CGEvent(mouseEventSource: nil, mouseType: .leftMouseUp, mouseCursorPosition: q, mouseButton: .left)?.post(tap: .cghidEventTap)
} else {
    CGEvent(mouseEventSource: nil, mouseType: .mouseMoved, mouseCursorPosition: p, mouseButton: .left)?.post(tap: .cghidEventTap); usleep(50000)
    CGEvent(mouseEventSource: nil, mouseType: .leftMouseDown, mouseCursorPosition: p, mouseButton: .left)?.post(tap: .cghidEventTap); usleep(60000)
    CGEvent(mouseEventSource: nil, mouseType: .leftMouseUp, mouseCursorPosition: p, mouseButton: .left)?.post(tap: .cghidEventTap)
}
