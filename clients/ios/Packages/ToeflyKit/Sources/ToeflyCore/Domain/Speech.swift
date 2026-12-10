import Foundation

/// A recorded answer: WAV PCM 16-bit, 16 kHz, mono, like the web recorder (ADR-0035, docs/07-ux-ui.md §3.8).
public struct RecordedAudio: Sendable, Equatable {
    public var wav: Data
    public var durationMs: Int

    public init(wav: Data, durationMs: Int) {
        self.wav = wav
        self.durationMs = durationMs
    }
}

/// speech-service `Recording`: the presigned GET link lives at most 10 minutes; the audio goes after 90 days.
public struct RecordingInfo: Sendable, Equatable {
    public var id: UUID
    public var audioURL: URL?
    public var audioDeleted: Bool
    public var durationMs: Int
}

public struct AssessedPhoneme: Sendable, Equatable, Hashable {
    public var ipa: String
    public var score: Double
}

/// How a word of PronunciationText is marked (docs/07-ux-ui.md §3.14, AC-11.04.1).
public enum WordTone: Sendable, Equatable {
    case good, fair, poor, omission, insertion
}

public struct AssessedWord: Sendable, Equatable, Hashable {
    public var word: String
    public var accuracy: Double
    public var errorType: String
    public var phonemes: [AssessedPhoneme]

    /// ≥ 80 unmarked, 60–79 a warning underline, < 60 a danger underline; omissions and insertions first.
    public var tone: WordTone {
        let error = errorType.uppercased()
        if error.contains("OMISSION") {
            return .omission
        }
        if error.contains("INSERTION") {
            return .insertion
        }
        if accuracy < 60 {
            return .poor
        }
        return accuracy < 80 ? .fair : .good
    }

    /// The phonemes below 60, shown in IPA on the word card (AC-11.04.2).
    public var weakPhonemes: [AssessedPhoneme] {
        phonemes.filter { $0.score < 60 }
    }
}

/// speech-service `PronunciationResult` (scripted for Listen and Repeat, unscripted for the interview).
public struct Pronunciation: Sendable, Equatable {
    public var assessed: Bool
    public var accuracy: Double?
    public var fluency: Double?
    public var completeness: Double?
    public var prosody: Double?
    public var recognizedText: String?
    public var words: [AssessedWord]

    /// Unique phonemes under 60 for "Sounds to practice".
    public var soundsToPractice: [String] {
        var seen: [String] = []
        for phoneme in words.flatMap(\.weakPhonemes) where !seen.contains(phoneme.ipa) {
            seen.append(phoneme.ipa)
        }
        return seen
    }
}

public struct Transcript: Sendable, Equatable {
    public var text: String
    public var durationMs: Int
    public var words: Int

    /// "112 words per minute" of the interview review (docs/07-ux-ui.md §5.10).
    public var wordsPerMinute: Int? {
        guard durationMs > 0, words > 0 else { return nil }
        return Int((Double(words) * 60000 / Double(durationMs)).rounded())
    }
}

/// The AI interviewer of `TAKE_AN_INTERVIEW` (docs/06 §5.9): four questions read by TTS, no text on screen.
public struct InterviewSession: Sendable, Equatable {
    public struct Question: Sendable, Equatable {
        public var ordinal: Int
        public var audioURL: URL?
        public var responseSeconds: Int
    }

    public var id: UUID
    public var scenario: String
    public var scenarioAudioURL: URL?
    public var interviewerName: String
    public var questions: [Question]
}
