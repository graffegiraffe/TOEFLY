import Foundation

/// What the exam runner remembers on this device between launches (AC-03.01.5, AC-12.02.4): the screen of each
/// module ("from the current Item"), the numbering offset of the second module, and the Writing and Speaking
/// submissions it created for the session with their creation keys. The answers themselves are on the server and
/// in `PendingAnswerStore`.
public protocol ExamRunnerStore: Sendable {
    func step(moduleId: UUID, sessionId: UUID) -> Int?
    func setStep(_ step: Int, moduleId: UUID, sessionId: UUID)
    func offset(moduleId: UUID, sessionId: UUID) -> Int
    func setOffset(_ offset: Int, moduleId: UUID, sessionId: UUID)
    func submission(itemSetId: UUID, moduleId: UUID, sessionId: UUID) -> UUID?
    func setSubmission(_ submissionId: UUID, itemSetId: UUID, moduleId: UUID, sessionId: UUID)
    /// A stable `Idempotency-Key` for creating the submission of a production, so a retry creates no second one.
    func creationKey(itemSetId: UUID, moduleId: UUID, sessionId: UUID, make: () -> String) -> String
    func clear(sessionId: UUID)
}

/// The state of one session, kept as JSON under its own key.
struct ExamRunnerState: Codable, Equatable {
    var steps: [String: Int] = [:]
    var offsets: [String: Int] = [:]
    var submissions: [String: String] = [:]
    var keys: [String: String] = [:]
}

/// `UserDefaults` between launches in the app; `ExamRunnerMemory.volatile()` keeps the same state in memory.
public final class ExamRunnerMemory: ExamRunnerStore, @unchecked Sendable {
    private let load: (String) -> Data?
    private let store: (String, Data?) -> Void
    private let lock = NSLock()

    public convenience init(defaults: UserDefaults = .standard) {
        self.init(load: { defaults.data(forKey: $0) }, store: { key, data in
            if let data {
                defaults.set(data, forKey: key)
            } else {
                defaults.removeObject(forKey: key)
            }
        })
    }

    init(load: @escaping (String) -> Data?, store: @escaping (String, Data?) -> Void) {
        self.load = load
        self.store = store
    }

    /// Tests and previews: nothing reaches the disk.
    public static func volatile() -> ExamRunnerMemory {
        let box = VolatileBox()
        return ExamRunnerMemory(load: { box.values[$0] }, store: { box.values[$0] = $1 })
    }

    private func key(_ sessionId: UUID) -> String {
        "toefly.exam.\(sessionId.uuidString.lowercased())"
    }

    private func read(_ sessionId: UUID) -> ExamRunnerState {
        load(key(sessionId)).flatMap { try? JSONDecoder().decode(ExamRunnerState.self, from: $0) }
            ?? ExamRunnerState()
    }

    private func update(_ sessionId: UUID, _ change: (inout ExamRunnerState) -> Void) {
        lock.withLock {
            var state = read(sessionId)
            change(&state)
            store(key(sessionId), try? JSONEncoder().encode(state))
        }
    }

    private static func pair(_ itemSetId: UUID, _ moduleId: UUID) -> String {
        "\(moduleId.uuidString.lowercased()):\(itemSetId.uuidString.lowercased())"
    }

    public func step(moduleId: UUID, sessionId: UUID) -> Int? {
        lock.withLock { read(sessionId).steps[moduleId.uuidString.lowercased()] }
    }

    public func setStep(_ step: Int, moduleId: UUID, sessionId: UUID) {
        update(sessionId) { $0.steps[moduleId.uuidString.lowercased()] = step }
    }

    public func offset(moduleId: UUID, sessionId: UUID) -> Int {
        lock.withLock { read(sessionId).offsets[moduleId.uuidString.lowercased()] ?? 0 }
    }

    public func setOffset(_ offset: Int, moduleId: UUID, sessionId: UUID) {
        update(sessionId) { $0.offsets[moduleId.uuidString.lowercased()] = offset }
    }

    public func submission(itemSetId: UUID, moduleId: UUID, sessionId: UUID) -> UUID? {
        lock.withLock { read(sessionId).submissions[Self.pair(itemSetId, moduleId)].flatMap(UUID.init(uuidString:)) }
    }

    public func setSubmission(_ submissionId: UUID, itemSetId: UUID, moduleId: UUID, sessionId: UUID) {
        update(sessionId) { $0.submissions[Self.pair(itemSetId, moduleId)] = submissionId.uuidString.lowercased() }
    }

    public func creationKey(itemSetId: UUID, moduleId: UUID, sessionId: UUID, make: () -> String) -> String {
        let pair = Self.pair(itemSetId, moduleId)
        if let existing = lock.withLock({ read(sessionId).keys[pair] }) {
            return existing
        }
        let key = make()
        update(sessionId) { $0.keys[pair] = key }
        return key
    }

    public func clear(sessionId: UUID) {
        lock.withLock { store(key(sessionId), nil) }
    }
}

/// The values of a volatile memory; the lock of `ExamRunnerMemory` guards them.
private final class VolatileBox {
    var values: [String: Data] = [:]
}
