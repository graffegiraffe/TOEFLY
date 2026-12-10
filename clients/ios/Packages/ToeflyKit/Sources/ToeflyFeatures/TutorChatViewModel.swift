import Foundation
import Observation
import ToeflyCore

/// One streamed answer of Toefly Tutor (docs/06-ai-agent.md §4.9, docs/07-ux-ui.md §3.16), the reducer of the web's
/// `replyReducer` (clients/web/src/lib/tutor/reply.ts).
public struct ChatReply: Equatable, Sendable {
    public enum Status: Equatable, Sendable {
        /// Sent, no token yet: "Thinking…".
        case thinking
        case streaming
        /// The connection dropped; the answer is resumed with Last-Event-ID (AC-17.01.4).
        case reconnecting
        case done, retracted
        /// Stop was pressed; the partial text stays.
        case stopped
        /// Not resumed within 30 s: the partial text and Retry.
        case interrupted
        case failed(String)
    }

    public struct Tool: Equatable, Sendable {
        public var name: String
        public var label: String
        public var finished: Bool
    }

    public var messageId: UUID?
    public var text = ""
    public var status: Status = .thinking
    public var tools: [Tool] = []
    public var lastEventId: String?

    public init() {}

    public var isFinal: Bool {
        switch status {
        case .done, .retracted, .stopped, .failed: true
        default: false
        }
    }

    /// The composer shows Stop instead of Send while the answer is coming.
    public var isActive: Bool {
        status == .thinking || status == .streaming || status == .reconnecting
    }

    public mutating func apply(_ item: ChatStreamItem) {
        lastEventId = item.id ?? lastEventId
        // Events after the end are replays of a resumed stream.
        guard !isFinal else { return }
        switch item.event {
        case let .meta(messageId):
            self.messageId = messageId ?? self.messageId
        case let .tool(name, label, finished):
            if let open = tools.firstIndex(where: { $0.name == name && !$0.finished }) {
                tools[open] = Tool(name: name, label: label, finished: finished)
            } else {
                tools.append(Tool(name: name, label: label, finished: finished))
            }
        case let .token(piece):
            text += Self.withoutEmoji(piece)
            status = .streaming
        case .action:
            break
        case let .retract(replacement):
            text = Self.withoutEmoji(replacement)
            status = .retracted
        case let .done(messageId):
            self.messageId = messageId ?? self.messageId
            tools = tools.map { Tool(name: $0.name, label: $0.label, finished: true) }
            status = .done
        case let .failure(_, title):
            status = .failed(title ?? "The answer was interrupted.")
        }
    }

    /// Emoji never reach the screen (docs/06 §4.1).
    static func withoutEmoji(_ text: String) -> String {
        String(String.UnicodeScalarView(text.unicodeScalars.filter {
            !($0.properties.isEmojiPresentation || $0.value == 0xFE0F || $0.value == 0x200D)
        }))
    }
}

/// A message of this session with its answer.
public struct ChatTurn: Identifiable, Equatable, Sendable {
    public var id: UUID
    public var text: String
    public var reply: ChatReply
}

/// The chat of Toefly Tutor (docs/07-ux-ui.md §5.17, EP-17): the thread list, the history, a message with the
/// context chip of the screen and the answer streamed over SSE; Stop, Retry and the explanation language.
@MainActor
@Observable
public final class TutorChatViewModel {
    public private(set) var threads: [TutorThread] = []
    public private(set) var thread: TutorThread?
    public private(set) var history: [TutorMessage] = []
    public private(set) var turns: [ChatTurn] = []
    public var input = ""
    /// The chip "Context: …"; the student can remove it (AC-17.01.2).
    public var context: ChatContext?
    /// A refusal before the answer started (AC-17.01.5, AC-17.04.4, AC-17.05.2).
    public private(set) var notice: String?
    public private(set) var isPaywalled = false
    public private(set) var isLoading = false

    private let repository: any TutorRepository
    private let sleep: @Sendable (Duration) async throws -> Void
    private let now: @Sendable () -> Date
    private let resumeWindow: TimeInterval
    private var streaming: Task<Void, Never>?

    public static let maxLength = 2000

    public init(
        repository: any TutorRepository,
        context: ChatContext? = nil,
        resumeWindow: TimeInterval = 30,
        sleep: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) },
        now: @escaping @Sendable () -> Date = Date.init,
    ) {
        self.repository = repository
        self.context = context
        self.resumeWindow = resumeWindow
        self.sleep = sleep
        self.now = now
    }

    /// Chips over an empty chat (docs/07-ux-ui.md §5.17).
    public var suggestions: [String] {
        context == nil
            ? ["What should I focus on this week?", "Explain my last Writing score", "Quiz me on this week's words"]
            : ["Why is this wrong?", "Give me a similar question", "Explain the grammar rule"]
    }

    public var isStreaming: Bool {
        turns.last?.reply.isActive == true
    }

    public var canSend: Bool {
        let text = input.trimmingCharacters(in: .whitespacesAndNewlines)
        return !text.isEmpty && text.count <= Self.maxLength && !isStreaming
    }

    public var title: String {
        thread?.title ?? "Toefly Tutor"
    }

    public var language: ExplanationLanguage {
        thread?.language ?? .en
    }

    public func load() async {
        isLoading = true
        threads = await (try? repository.threads()) ?? []
        isLoading = false
    }

    /// Opens a thread of the list with its history (AC-17.01.3).
    public func open(_ selected: TutorThread) async {
        stop()
        thread = selected
        turns = []
        notice = nil
        history = await (try? repository.messages(threadId: selected.id)) ?? []
    }

    /// "New chat".
    public func newChat() {
        stop()
        thread = nil
        history = []
        turns = []
        notice = nil
    }

    public func removeContext() {
        context = nil
    }

    /// Sends the input (or a suggestion) and streams the answer.
    public func send(_ suggestion: String? = nil) async {
        let text = (suggestion ?? input).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty, text.count <= Self.maxLength, !isStreaming else { return }
        notice = nil
        do {
            let current: TutorThread
            if let thread {
                current = thread
            } else {
                current = try await repository.createThread(context: context)
                thread = current
                threads.insert(current, at: 0)
            }
            input = ""
            turns.append(ChatTurn(id: UUID(), text: text, reply: ChatReply()))
            let stream = try await repository.send(text, context: context, threadId: current.id)
            await consume(stream, threadId: current.id)
            // The service names a new thread after its first message.
            if current.title == "New chat", let named = try? await repository.threads().first(where: {
                $0.id == current.id
            }) {
                threads = threads.map { $0.id == named.id ? named : $0 }
                // The student may have opened another thread meanwhile.
                if thread?.id == named.id {
                    thread = named
                }
            }
        } catch {
            refuse(error)
        }
    }

    /// A refusal before the stream: the turn fails with the reason, or the paywall opens (AC-17.01.5).
    private func refuse(_ error: APIError) {
        let message = Self.message(for: error)
        isPaywalled = error.status == 403
        if let last = turns.indices.last, turns[last].reply.status == .thinking {
            turns[last].reply.status = .failed(message)
        } else {
            notice = message
        }
    }

    public static func message(for error: APIError) -> String {
        switch error.status {
        case 403: "Ask Toefly Tutor anything with Pro."
        case 409: "Chat is unavailable during an exam."
        case 429: "You're sending messages too fast. Try again in a minute."
        case 422: "I can't help with that message. Ask me about your TOEFL preparation."
        case 400: "Your message is too long. Keep it under 2,000 characters."
        case 503: "Toefly Tutor is unavailable right now. Try again later."
        default: error.message
        }
    }

    /// Reads the stream; a dropped connection is resumed with Last-Event-ID for up to 30 s (AC-17.01.4). The turn is
    /// found by its id: New chat or another thread clears the turns while the cancelled task still finishes.
    private func consume(_ stream: AsyncThrowingStream<ChatStreamItem, any Error>, threadId: UUID) async {
        guard let turnId = turns.last?.id else { return }
        let task = Task { [weak self] in
            guard let self else { return }
            var dropped = await read(stream, turnId: turnId)
            let deadline = now().addingTimeInterval(resumeWindow)
            var pause = 1
            while dropped, !Task.isCancelled, now() < deadline, let messageId = reply(turnId)?.messageId {
                update(turnId) { $0.status = .reconnecting }
                try? await sleep(.seconds(pause))
                pause = min(pause * 2, 4)
                guard !Task.isCancelled else { return }
                guard let resumed = try? await repository.resume(
                    threadId: threadId, messageId: messageId, lastEventId: reply(turnId)?.lastEventId,
                ) else { continue }
                dropped = await read(resumed, turnId: turnId)
            }
            if dropped, !Task.isCancelled {
                update(turnId) { reply in
                    if !reply.isFinal {
                        reply.status = .interrupted
                    }
                }
            }
        }
        streaming = task
        await task.value
        // A send after New chat may own `streaming` by now.
        if streaming == task {
            streaming = nil
        }
    }

    /// Applies the events of one response body; true when it ended without `done`, `error` or `retract`.
    private func read(_ stream: AsyncThrowingStream<ChatStreamItem, any Error>, turnId: UUID) async -> Bool {
        do {
            for try await item in stream {
                update(turnId) { reply in
                    reply.apply(item)
                    if reply.status == .reconnecting {
                        reply.status = reply.text.isEmpty ? .thinking : .streaming
                    }
                }
            }
        } catch {
            return reply(turnId).map { !$0.isFinal } ?? false
        }
        return reply(turnId).map { !$0.isFinal } ?? false
    }

    private func reply(_ turnId: UUID) -> ChatReply? {
        turns.first { $0.id == turnId }?.reply
    }

    private func update(_ turnId: UUID, _ change: (inout ChatReply) -> Void) {
        guard let index = turns.firstIndex(where: { $0.id == turnId }) else { return }
        change(&turns[index].reply)
    }

    /// Stop: the partial text stays; the service keeps it as `INTERRUPTED`.
    public func stop() {
        guard let turn = turns.indices.last, turns[turn].reply.isActive else { return }
        streaming?.cancel()
        turns[turn].reply.status = .stopped
        if let thread, let messageId = turns[turn].reply.messageId {
            Task { [repository] in await repository.stop(threadId: thread.id, messageId: messageId) }
        }
    }

    /// Retry after an interrupted or failed answer: the message is sent again.
    public func retry(_ turn: ChatTurn) async {
        guard let index = turns.firstIndex(of: turn), !turns[index].reply.isActive else { return }
        turns.remove(at: index)
        await send(turn.text)
    }

    /// "Explain in Russian" switches the language of the thread (AC-17.06.1).
    public func toggleLanguage() async {
        guard let thread else { return }
        let next: ExplanationLanguage = thread.language == .ru ? .en : .ru
        if let updated = try? await repository.setLanguage(next, threadId: thread.id) {
            self.thread = updated
        }
    }
}
