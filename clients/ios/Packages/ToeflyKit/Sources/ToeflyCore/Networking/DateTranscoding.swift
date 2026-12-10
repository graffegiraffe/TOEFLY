import Foundation
import OpenAPIRuntime

/// RFC 3339 date-times with or without fractions of a second (docs/05-api-contracts.md §2.3). The services write
/// `Instant` as Jackson does, `2026-11-18T12:02:22.776344Z` when the value has them, and the default transcoder of
/// OpenAPIRuntime accepts only whole seconds, so every response with such a time failed to decode.
public struct FlexibleDateTranscoder: DateTranscoder {
    public init() {}

    public func encode(_ date: Date) throws -> String {
        Timestamp.string(from: date)
    }

    public func decode(_ text: String) throws -> Date {
        guard let date = Timestamp.date(from: text) else {
            throw DecodingError.dataCorrupted(.init(codingPath: [], debugDescription: "Not an RFC 3339 time: \(text)"))
        }
        return date
    }
}

public extension Configuration {
    /// The configuration of every generated client of the app.
    static var toefly: Configuration {
        Configuration(dateTranscoder: FlexibleDateTranscoder())
    }
}

/// RFC 3339 timestamps of the API.
enum Timestamp {
    static func date(from text: String) -> Date? {
        let fractional = ISO8601DateFormatter()
        fractional.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let date = fractional.date(from: text) {
            return date
        }
        return ISO8601DateFormatter().date(from: text)
    }

    static func string(from date: Date) -> String {
        ISO8601DateFormatter().string(from: date)
    }
}
