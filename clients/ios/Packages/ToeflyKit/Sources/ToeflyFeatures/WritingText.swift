import Foundation
import ToeflyCore

/// Logic of the Writing screens shared with the web (clients/web/src/lib/writing.ts): words, annotated segments,
/// the word diff between versions and the rubric score (docs/07-ux-ui.md §3.12, §3.13, §3.15, §5.10).
public enum WritingText {
    /// Below this an email asks "Your response is very short. Submit anyway?" (AC-09.02.3).
    public static let shortEmailWords = 20
    /// The hint of an academic discussion (AC-09.03.3).
    public static let discussionMinWords = 100

    /// Whitespace-separated tokens with at least one letter or digit.
    public static func countWords(_ text: String) -> Int {
        text.split(whereSeparator: \.isWhitespace).filter { token in
            token.unicodeScalars.contains { CharacterSet.alphanumerics.contains($0) }
        }.count
    }

    // MARK: Inline comments

    /// A piece of the essay between annotation boundaries; `ids` are the comments covering it.
    public struct Segment: Equatable, Sendable {
        public var text: String
        public var ids: [String]
    }

    /// Where an annotation sits (UTF-16 offsets), or nil for a general comment. A range that does not match its
    /// quote (the text changed, a model miscounted) falls back to the first occurrence of the quote.
    public static func range(of annotation: InlineAnnotation, in text: String) -> Range<Int>? {
        let utf16 = Array(text.utf16)
        guard let start = annotation.start, let end = annotation.end else { return nil }
        let valid = start >= 0 && end > start && end <= utf16.count
        let quote = annotation.anchorQuote
        if valid, quote.isEmpty || String(utf16CodeUnits: Array(utf16[start ..< end]), count: end - start) == quote {
            return start ..< end
        }
        if !quote.isEmpty, let found = text.range(of: quote) {
            let lower = text.utf16.distance(from: text.utf16.startIndex, to: found.lowerBound)
            return lower ..< lower + quote.utf16.count
        }
        return valid ? start ..< end : nil
    }

    /// Splits the text at every annotation boundary; overlapping comments share the segments they cover.
    public static func segments(_ text: String, annotations: [InlineAnnotation]) -> [Segment] {
        let ranges = annotations.compactMap { note in range(of: note, in: text).map { (note.id, $0) } }
        let utf16 = Array(text.utf16)
        var cuts = Set([0, utf16.count])
        for (_, range) in ranges {
            cuts.insert(range.lowerBound)
            cuts.insert(range.upperBound)
        }
        let points = cuts.sorted()
        return zip(points, points.dropFirst()).compactMap { start, end in
            guard end > start else { return nil }
            let piece = String(utf16CodeUnits: Array(utf16[start ..< end]), count: end - start)
            let ids = ranges.filter { $0.1.lowerBound <= start && $0.1.upperBound >= end }.map(\.0)
            return Segment(text: piece, ids: ids)
        }
    }

    // MARK: Compare with the previous version (AC-11.05.2)

    public enum DiffKind: Sendable, Equatable {
        case same, added, removed
    }

    public struct DiffPiece: Sendable, Equatable {
        public var kind: DiffKind
        public var text: String
    }

    /// Word-level diff by the longest common subsequence; neighbouring tokens of one kind are merged.
    public static func diff(_ before: String, _ after: String) -> [DiffPiece] {
        let old = tokens(before)
        let new = tokens(after)
        let key = { (token: String) in token.trimmingCharacters(in: .whitespacesAndNewlines) }
        var lcs = Array(repeating: Array(repeating: 0, count: new.count + 1), count: old.count + 1)
        for row in stride(from: old.count - 1, through: 0, by: -1) {
            for column in stride(from: new.count - 1, through: 0, by: -1) {
                lcs[row][column] = key(old[row]) == key(new[column])
                    ? lcs[row + 1][column + 1] + 1 : max(lcs[row + 1][column], lcs[row][column + 1])
            }
        }
        var pieces: [DiffPiece] = []
        let push = { (kind: DiffKind, text: String) in
            if let last = pieces.last, last.kind == kind {
                pieces[pieces.count - 1].text += text
            } else {
                pieces.append(DiffPiece(kind: kind, text: text))
            }
        }
        var row = 0
        var column = 0
        while row < old.count, column < new.count {
            if key(old[row]) == key(new[column]) {
                push(.same, new[column])
                row += 1
                column += 1
            } else if lcs[row + 1][column] >= lcs[row][column + 1] {
                push(.removed, old[row])
                row += 1
            } else {
                push(.added, new[column])
                column += 1
            }
        }
        old[row...].forEach { push(.removed, $0) }
        new[column...].forEach { push(.added, $0) }
        return pieces
    }

    /// Words with the whitespace after them, so the diff renders back into the same text.
    private static func tokens(_ text: String) -> [String] {
        var result: [String] = []
        var current = ""
        var inSpace = false
        for character in text {
            if character.isWhitespace {
                inSpace = true
                current.append(character)
            } else {
                if inSpace, !current.isEmpty {
                    result.append(current)
                    current = ""
                }
                inSpace = false
                current.append(character)
            }
        }
        if !current.isEmpty {
            result.append(current)
        }
        return result
    }

    // MARK: Rubric score

    /// "4", "4.5".
    public static func score(_ value: Double) -> String {
        value.rounded() == value ? String(Int(value)) : String(format: "%.1f", value)
    }

    /// "+1", "−0.5", "±0".
    public static func delta(_ value: Double) -> String {
        if value == 0 {
            return "±0"
        }
        return (value > 0 ? "+" : "−") + score(abs(value))
    }

    /// The title of a rubric criterion; for an academic discussion `conventions` reads "Contribution".
    public static func criterionTitle(_ criterion: String, taskType: TaskType) -> String {
        switch criterion {
        case "taskAchievement": "Task response"
        case "development": "Development"
        case "organization": "Organization"
        case "languageRange": "Language use"
        case "accuracy": "Accuracy"
        case "conventions": taskType == .writeAcademicDiscussion ? "Contribution" : "Conventions"
        case "pronunciation": "Pronunciation"
        case "delivery": "Delivery"
        case "languageUse": "Language use"
        case "topicDevelopment": "Topic development"
        default: subcategoryTitle(criterion)
        }
    }

    /// "07:00" while time remains, "+01:05" in overtime (AC-09.02.2).
    public static func timer(limit: Int, elapsed: Int) -> (text: String, overtime: Bool) {
        let left = limit - elapsed
        let seconds = abs(left)
        let text = String(format: "%02d:%02d", seconds / 60, seconds % 60)
        return left >= 0 ? (text, false) : ("+" + text, true)
    }
}
