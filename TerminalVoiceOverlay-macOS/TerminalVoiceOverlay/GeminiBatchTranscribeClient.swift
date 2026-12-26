import Foundation

/// Sprache-zu-Text ueber Gemini fuer FERTIGE Aufnahmen (Interactions API, ein
/// HTTPS-Aufruf). Zwei Modelle, in den Einstellungen waehlbar:
/// `gemini-transcribe-1` (Standard) und `gemini-3.5-transcribe`.
///
/// GEMESSEN 26.12.2026 (deutscher Messplatz, Recherchen/stt-vergleich):
/// Transcribe 1 ist etwa eine Sekunde schneller (2,9 s gegen 4,05 s) und
/// trifft Eigennamen besser (0 % gegen 2,4 % Fehler), sonst gleichauf.
/// Gratis 300 statt 25 Anfragen am Tag.
///
/// RUECKFALL-KETTE je Aufnahme:
///   1. gewaehltes Modell, erster Schluessel (`GeminiKeyOrderSetting`)
///   2. gewaehltes Modell, zweiter Schluessel — nur bei Limit oder abgelehntem Schluessel
///   3. das andere Gemini-Modell, gleiche Schluesselfolge — bei Limit, Serverfehler
///      oder unbrauchbarer Antwort trotz HTTP 200
///   4. Groq (im `SpeechToTextRouter`), auch wenn Gemini keine Sprache findet
/// Ist das Netz weg oder das Zeitbudget verbraucht, geht es sofort zu 4.
///
/// LANGE PAUSEN: Transcribe 1 verliert sonst still ganze Abschnitte (130 s
/// Stille: der Text davor fehlte in 2 von 2 Laeufen). Mit Wort-Zeitstempeln
/// blieb er in 7 von 7 Laeufen erhalten. Sie gibt es nur in "verbatim" (bei
/// "smart" antwortet Google mit 400) und nur bei Transcribe 1; deshalb laufen
/// dort Aufnahmen ueber `longRecordingSeconds` immer wortgetreu mit Zeitstempeln.
///
/// AUDIO GEHT INLINE, NICHT UEBER DIE FILES-API: beides funktioniert, aber
/// inline spart den zweiten Roundtrip (gemessen 4,4 s statt 5,7 s) und vor
/// allem landen die Diktate so NICHT als Dateien auf Google-Servern, wo sie
/// sonst 48 h liegen blieben. `store: false` verhindert zusaetzlich, dass Google
/// Aufnahme und Text der Anfrage aufbewahrt (Vorgabe waeren bis zu 55 Tage).
///
/// VERBATIM ODER SMART: umschaltbar, siehe `TranscriptionModeSetting`.
/// Voreinstellung ist verbatim, weil smart zwar Fuellwoerter raeumt und
/// Absaetze setzt, dabei aber umformuliert und WOERTER WEGLAESST.
///
/// BEWUSST OHNE HALLUZINATIONS-GATE: die dreischichtige Abwehr gegen
/// Whisper-Stille-Halluzinationen im GroqWhisperClient haengt an Whispers
/// verbose_json-Feldern, die Gemini nicht liefert. Bleibt die Antwort leer,
/// wird `noSpeech` gemeldet.
///
/// Portierung von TerminalVoiceOverlay-Windows/Services/GeminiBatchTranscribeClient.cs.
final class GeminiBatchTranscribeClient {

    enum TranscribeError: LocalizedError {
        /// Aufnahme ohne erkennbaren Sprachinhalt. Eigener Fall, denn es ist kein
        /// technischer Fehler: das andere Gemini-Modell wird nicht gefragt, der
        /// Router laesst gleich Groq samt lokaler Stillepruefung entscheiden.
        case noSpeech
        case http(status: Int, body: String)
        /// HTTP 200, aber Fehler, nicht "completed" oder unbekannte Struktur.
        case unexpectedResponse(String)
        case noKey

        var errorDescription: String? {
            switch self {
            case .noSpeech:
                return "Aufnahme ohne erkennbaren Sprachinhalt (Gemini gab keinen Text zurueck)"
            case .http(429, _):
                return "Gemini-Kontingent erschoepft (429)"
            case .http(let status, let body):
                return "Gemini-Transkription Fehler \(status): \(body)"
            case .unexpectedResponse(let detail):
                return "Gemini-Transkription: \(detail)"
            case .noKey:
                return "Gemini-Transkription: kein Schluessel hinterlegt"
            }
        }
    }

    private static let transcribe1 = "gemini-transcribe-1"
    private static let transcribe35 = "gemini-3.5-transcribe"

    private static let longRecordingSeconds = 60.0

    private let freeKey: String?
    private let paidKey: () async -> String?
    private let endpoint = URL(string: "https://generativelanguage.googleapis.com/v1beta/interactions")!

    private let session: URLSession = {
        let cfg = URLSessionConfiguration.default
        // Das Zeitlimit setzt `transcribe` je Aufnahme (siehe `budget`); hier nur
        // so hoch, dass die festen Grenzen der Session nie vorher zuschlagen.
        cfg.timeoutIntervalForRequest = 3600
        cfg.timeoutIntervalForResource = 3600
        return URLSession(configuration: cfg)
    }()

    /// - Parameters:
    ///   - freeKey: Schluessel des Gratis-Projekts
    ///   - paidKey: liefert je Aufnahme den Schluessel des Bezahl-Projekts, damit
    ///     eine Aenderung im Einstellungsdialog sofort gilt
    init(freeKey: String?, paidKey: @escaping () async -> String?) {
        self.freeKey = freeKey
        self.paidKey = paidKey
    }

    /// Zeitbudget in Sekunden fuer die ganze Kette. 30 s Sockel: normale Diktate
    /// brauchen 3-5 s, laenger zu warten haelt nur den Groq-Rueckfall auf (Vorfall
    /// 30.08.2026: 120 s Limit, Knopf zwei Minuten orange). Lange Aufnahmen
    /// brauchen mehr (5 min: 17 s, 10 min: 30 s), daher 5 s je Audiominute dazu.
    private static func budget(audioSeconds: Double) -> Double {
        30 + 5 * audioSeconds / 60
    }

    func transcribe(fileURL: URL, prefer35: Bool, completion: @escaping (Result<String, Error>) -> Void) {
        Task.detached(priority: .userInitiated) { [self] in
            do {
                let wav = try Data(contentsOf: fileURL)
                // Dauer aus dem WAV-Kopf; nur ohne lesbaren Kopf 16 kHz/16 Bit/mono annehmen.
                let seconds = GroqWhisperClient.wavDuration(wav) ?? Double(wav.count) / 32_000
                let chain = Task { try await self.runChain(wav: wav, seconds: seconds, prefer35: prefer35) }
                // Budget verbraucht: Abbruch wirft in der Kette URLError.cancelled -> Groq.
                let deadline = Task {
                    try await Task.sleep(nanoseconds: UInt64(Self.budget(audioSeconds: seconds) * 1_000_000_000))
                    DiagLog.warn("GeminiBatch", "budget_exhausted", [("audioSec", Int(seconds))])
                    chain.cancel()
                }
                defer { deadline.cancel() }
                completion(.success(try await chain.value))
            } catch {
                completion(.failure(error))
            }
        }
    }

    private func runChain(wav: Data, seconds: Double, prefer35: Bool) async throws -> String {
        let audio = wav.base64EncodedString()
        let vocabulary = PersonalVocabulary.load()
        let keys = Self.orderedKeys(freeKey: freeKey, paidKey: await paidKey())
        var last: Error = TranscribeError.noKey

        for model in prefer35 ? [Self.transcribe35, Self.transcribe1] : [Self.transcribe1, Self.transcribe35] {
            for (name, key) in keys {
                do {
                    return try await send(model: model, keyName: name, apiKey: key,
                                          audioSeconds: seconds, audio: audio, vocabulary: vocabulary)
                } catch let error as TranscribeError {
                    // Google hat geantwortet, aber ohne brauchbares Ergebnis: weiter in der
                    // Kette. Stille, Netzausfall und Abbruch gehen sofort an den Router.
                    if case .noSpeech = error { throw error }
                    last = error
                    var keyProblem = false
                    if case .http(let status, let body) = error {
                        keyProblem = Self.isKeyProblem(status: status, body: body)
                    }
                    DiagLog.warn("GeminiBatch", "attempt_failed",
                                 [("model", model), ("key", name), ("keyProblem", keyProblem),
                                  ("error", String(error.localizedDescription.prefix(200)))])
                    if !keyProblem { break }   // der andere Schluessel trifft denselben Serverfehler
                }
            }
        }
        throw last
    }

    /// true = der andere Schluessel kann helfen (Limit oder Schluessel abgelehnt).
    private static func isKeyProblem(status: Int, body: String) -> Bool {
        [401, 403, 429].contains(status)
            || (status == 400 && body.range(of: "API key", options: .caseInsensitive) != nil)
    }

    /// Vorhandene Schluessel in der eingestellten Reihenfolge, doppelte nur einmal.
    private static func orderedKeys(freeKey: String?, paidKey: String?) -> [(name: String, key: String)] {
        var keys: [(name: String, key: String)] = []
        if let free = freeKey, !free.isEmpty { keys.append((GeminiKeyOrderSetting.free, free)) }
        if let paid = paidKey, !paid.isEmpty, paid != freeKey { keys.append((GeminiKeyOrderSetting.paid, paid)) }
        return GeminiKeyOrderSetting.paidFirst ? keys.reversed() : keys
    }

    private func send(model: String, keyName: String, apiKey: String, audioSeconds: Double,
                      audio: String, vocabulary: [String]) async throws -> String {
        let started = Date()
        let wordTimestamps = model == Self.transcribe1 && audioSeconds > Self.longRecordingSeconds
        let mode = wordTimestamps ? TranscriptionModeSetting.verbatim : TranscriptionModeSetting.current
        DiagLog.write("GeminiBatch", "start",
                      [("model", model), ("key", keyName), ("audioSec", Int(audioSeconds)),
                       ("vocabWords", vocabulary.count), ("mode", mode), ("wordTimestamps", wordTimestamps)])

        // Verbatim (Standard) = wortgetreu; smart = aufgeraeumt, aber laesst
        // Woerter weg. Umschaltbar in den Einstellungen.
        var modeConfig: [String: Any] = ["type": mode]
        if wordTimestamps { modeConfig["timestamp_granularities"] = ["word"] }
        var transcriptionConfig: [String: Any] = ["mode": modeConfig]
        if !vocabulary.isEmpty { transcriptionConfig["custom_vocabulary"] = vocabulary }

        let payload: [String: Any] = [
            "model": model,
            // Vorgabe waere true: Google behielte Aufnahme und Text bis zu 55 Tage.
            "store": false,
            "input": [[
                "type": "audio",
                "mime_type": "audio/wav",
                "data": audio
            ]],
            "generation_config": ["transcription_config": transcriptionConfig]
        ]

        var request = URLRequest(url: endpoint)
        request.httpMethod = "POST"
        request.setValue(apiKey, forHTTPHeaderField: "x-goog-api-key")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONSerialization.data(withJSONObject: payload)

        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await session.data(for: request)
        } catch {
            DiagLog.warn("GeminiBatch", "transport_error", [("error", error.localizedDescription)])
            throw error
        }
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        DiagLog.write("GeminiBatch", "http_response",
                      [("status", status), ("ms", Int(Date().timeIntervalSince(started) * 1000))])

        guard status == 200 else {
            let body = String(decoding: data, as: UTF8.self)
            DiagLog.warn("GeminiBatch", "http_error",
                         [("status", status), ("body", String(body.prefix(500)))])
            throw TranscribeError.http(status: status, body: body)
        }

        let text = try Self.extractText(data)
        guard !text.isEmpty else {
            DiagLog.warn("GeminiBatch", "empty_result")
            throw TranscribeError.noSpeech
        }
        DiagLog.write("GeminiBatch", "done",
                      [("chars", text.count), ("ms", Int(Date().timeIntervalSince(started) * 1000))])
        return text
    }

    /// Der Text steht in `steps[].content[].text`. Ein `output_text`-Feld gibt
    /// es nur in den SDKs, nicht in der REST-Antwort — dort muss der Baum selbst
    /// durchlaufen werden. `outputs[]` (aeltere Antwortform) wird mitgelesen.
    /// Wirft bei Fehler, nicht abgeschlossener oder unbekannter Antwort (-> anderes
    /// Gemini-Modell, dann Groq); leer nur bei gueltiger Antwort ohne Text (= keine Sprache).
    private static func extractText(_ data: Data) throws -> String {
        guard let root = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            throw TranscribeError.unexpectedResponse("Antwort ist kein gueltiges JSON-Objekt")
        }
        if let error = root["error"], !(error is NSNull) {
            throw TranscribeError.unexpectedResponse("\(error)")
        }
        let status = root["status"] as? String
        if let status = status, status.lowercased() != "completed" {
            DiagLog.warn("GeminiBatch", "unexpected_status", [("status", status)])
            throw TranscribeError.unexpectedResponse("nicht abgeschlossen (status: \(status))")
        }

        let steps = root["steps"] as? [Any]
        let outputs = root["outputs"] as? [Any]
        if steps == nil && outputs == nil {
            // Stille Aufnahme: "completed" ganz ohne steps (gemessen 26.12.2026) = keine Sprache.
            if status != nil { return "" }
            DiagLog.warn("GeminiBatch", "unexpected_structure",
                         [("preview", String(String(decoding: data, as: UTF8.self).prefix(300)))])
            throw TranscribeError.unexpectedResponse("weder steps noch outputs in der Antwort")
        }

        // Ein Eintrag ist selbst ein Textteil oder traegt solche in `content[]`.
        let parts = ((steps ?? []) + (outputs ?? []))
            .compactMap { $0 as? [String: Any] }
            .flatMap { item in (item["content"] as? [Any])?.compactMap { $0 as? [String: Any] } ?? [item] }
        return parts.compactMap { part -> String? in
            if let type = part["type"] as? String, type != "text" { return nil }
            if part["thought"] as? Bool == true { return nil }
            return part["text"] as? String
        }
        .joined(separator: " ")
        .trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
