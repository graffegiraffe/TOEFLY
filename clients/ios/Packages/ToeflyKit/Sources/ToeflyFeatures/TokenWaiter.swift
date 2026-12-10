import Foundation

/// The answer of `registerForRemoteNotifications`, waited for with a time limit (phase 12e). Each wait has its own
/// limit, so the limit of an earlier wait never answers a later one; an answer that comes while nobody waits is kept
/// for the next wait.
public actor TokenWaiter {
    private var waiting: [UUID: CheckedContinuation<Data?, Never>] = [:]
    private var early: Data??

    public init() {}

    public func next(timeout: Duration) async -> Data? {
        if let early {
            self.early = nil
            return early
        }
        let id = UUID()
        return await withCheckedContinuation { continuation in
            waiting[id] = continuation
            Task {
                try? await Task.sleep(for: timeout)
                self.expire(id)
            }
        }
    }

    public nonisolated func resolve(_ token: Data?) {
        Task { await answer(token) }
    }

    private func answer(_ token: Data?) {
        guard !waiting.isEmpty else {
            early = .some(token)
            return
        }
        let continuations = waiting.values
        waiting = [:]
        for continuation in continuations {
            continuation.resume(returning: token)
        }
    }

    private func expire(_ id: UUID) {
        waiting.removeValue(forKey: id)?.resume(returning: nil)
    }
}
