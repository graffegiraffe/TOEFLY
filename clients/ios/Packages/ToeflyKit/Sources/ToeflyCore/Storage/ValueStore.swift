import Foundation

/// Small values the app keeps between launches: the theme chosen in Settings, the last export, the demo push token.
/// `UserDefaults` in the app (never a token of the session, docs/10-security-privacy.md §4.3), memory in tests.
public protocol ValueStore: Sendable {
    func string(_ key: String) -> String?
    func set(_ value: String?, for key: String)
}

public final class InMemoryValueStore: ValueStore, @unchecked Sendable {
    private let lock = NSLock()
    private var values: [String: String]

    public init(_ values: [String: String] = [:]) {
        self.values = values
    }

    public func string(_ key: String) -> String? {
        lock.withLock { values[key] }
    }

    public func set(_ value: String?, for key: String) {
        lock.withLock { values[key] = value }
    }
}

public final class DefaultsValueStore: ValueStore, @unchecked Sendable {
    private let defaults: UserDefaults

    public init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    public func string(_ key: String) -> String? {
        defaults.string(forKey: "toefly.\(key)")
    }

    public func set(_ value: String?, for key: String) {
        defaults.set(value, forKey: "toefly.\(key)")
    }
}
