import Foundation
import OpenAPIRuntime
import TutorAPI

public struct LiveTutorRepository: TutorRepository {
    typealias Schemas = TutorAPI.Components.Schemas
    private let client: TutorAPI.Client
    private let makeKey: @Sendable () -> String

    public init(client: TutorAPI.Client, makeKey: @escaping @Sendable () -> String = {
        UUID().uuidString.lowercased()
    }) {
        self.client = client
        self.makeKey = makeKey
    }

    public func threads() async throws(APIError) -> [TutorThread] {
        try await call {
            let output = try await client.listChatThreads(query: .init(limit: 20))
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try ok.body.json.items.compactMap(Self.thread)
        }
    }

    public func createThread(context: ChatContext?) async throws(APIError) -> TutorThread {
        try await call {
            let output = try await client.createChatThread(
                headers: .init(idempotencyKey: makeKey()),
                body: .json(.init(context: context.map(Self.context))),
            )
            guard case let .created(created) = output, let thread = try Self.thread(created.body.json)
            else { throw APIError.unexpected }
            return thread
        }
    }

    public func messages(threadId: UUID) async throws(APIError) -> [TutorMessage] {
        try await call {
            let output = try await client.listChatMessages(
                path: .init(threadId: threadId.lowercased),
                query: .init(limit: 100),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try ok.body.json.items.compactMap { message in
                guard let id = UUID(uuidString: message.messageId) else { return nil }
                return TutorMessage(
                    id: id,
                    isUser: message.role == .user,
                    text: message.text,
                    status: TutorMessageStatus(rawValue: message.status.rawValue) ?? .complete,
                    tools: message.tools ?? [],
                )
            }
        }
    }

    public func setLanguage(_ language: ExplanationLanguage, threadId: UUID) async throws(APIError) -> TutorThread {
        try await call {
            let output = try await client.patchChatThread(
                path: .init(threadId: threadId.lowercased),
                body: .json(.init(language: language == .ru ? .ru : .en)),
            )
            guard case let .ok(ok) = output, let thread = try Self.thread(ok.body.json)
            else { throw APIError.unexpected }
            return thread
        }
    }

    public func send(
        _ text: String,
        context: ChatContext?,
        threadId: UUID,
    ) async throws(APIError) -> AsyncThrowingStream<ChatStreamItem, any Error> {
        try await call {
            let output = try await client.sendChatMessage(
                path: .init(threadId: threadId.lowercased),
                body: .json(.init(text: text, context: context.map(Self.context))),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try Self.events(ok.body.textEventStream)
        }
    }

    public func resume(
        threadId: UUID,
        messageId: UUID,
        lastEventId: String?,
    ) async throws(APIError) -> AsyncThrowingStream<ChatStreamItem, any Error> {
        try await call {
            let output = try await client.resumeChatStream(
                path: .init(threadId: threadId.lowercased, messageId: messageId.lowercased),
                headers: .init(lastEventID: lastEventId),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try Self.events(ok.body.textEventStream)
        }
    }

    public func stop(threadId: UUID, messageId: UUID) async {
        _ = try? await client.stopChatStream(path: .init(
            threadId: threadId.lowercased,
            messageId: messageId.lowercased,
        ))
    }

    public func weeklyReview(weekId: UUID?) async throws(APIError) -> WeeklyReview? {
        do {
            return try await call {
                let output = try await client.listWeeklyReviews(query: .init(limit: 1, weekId: weekId?.lowercased))
                guard case let .ok(ok) = output else { throw APIError.unexpected }
                return try ok.body.json.items.first.flatMap(Self.review)
            }
        } catch let error where error.isNotFound {
            return nil
        }
    }

    public func startInterview(itemSetId: UUID, weekTaskId: UUID?) async throws(APIError) -> InterviewSession {
        try await call {
            let output = try await client.startInterviewSession(
                headers: .init(idempotencyKey: makeKey()),
                body: .json(.init(
                    itemSetId: itemSetId.lowercased,
                    weekTaskId: weekTaskId?.lowercased,
                )),
            )
            guard case let .created(created) = output else { throw APIError.unexpected }
            let dto = try created.body.json
            guard let id = UUID(uuidString: dto.sessionId) else { throw APIError.unexpected }
            return InterviewSession(
                id: id,
                scenario: dto.scenario.text,
                scenarioAudioURL: URL(string: dto.scenario.audioUrl),
                interviewerName: dto.interviewer.name,
                questions: dto.questions.map {
                    .init(ordinal: $0.ordinal, audioURL: URL(string: $0.audioUrl), responseSeconds: $0.responseSeconds)
                }.sorted { $0.ordinal < $1.ordinal },
            )
        }
    }

    // MARK: Mapping

    /// The SSE answer as chat events; unknown event names and comments are skipped.
    static func events(_ body: HTTPBody) -> AsyncThrowingStream<ChatStreamItem, any Error> {
        AsyncThrowingStream { continuation in
            let task = Task {
                do {
                    for try await event in body.asDecodedServerSentEvents() {
                        if let parsed = ChatStreamEvent.parse(event: event.event, data: event.data) {
                            continuation.yield(ChatStreamItem(id: event.id, event: parsed))
                        }
                    }
                    continuation.finish()
                } catch {
                    continuation.finish(throwing: error)
                }
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    static func context(_ context: ChatContext) -> Schemas.ChatContext {
        Schemas.ChatContext(
            _type: Schemas.ChatContextType(rawValue: context.type.rawValue) ?? .general,
            ref: context.ref?.lowercased,
            label: context.label,
        )
    }

    static func thread(_ dto: Schemas.ChatThread) -> TutorThread? {
        guard let id = UUID(uuidString: dto.threadId) else { return nil }
        return TutorThread(
            id: id,
            title: dto.title,
            language: dto.language == .ru ? .ru : .en,
            lastMessageAt: dto.lastMessageAt,
        )
    }

    static func review(_ dto: Schemas.WeeklyReview) -> WeeklyReview? {
        guard let id = UUID(uuidString: dto.reviewId), let weekId = UUID(uuidString: dto.weekId) else { return nil }
        let bands = dto.bandSnapshot
        let rows: [(String, Double?)] = [
            ("Reading", bands?.reading), ("Listening", bands?.listening),
            ("Writing", bands?.writing), ("Speaking", bands?.speaking),
        ]
        return WeeklyReview(
            id: id,
            weekId: weekId,
            weekNo: dto.weekNo,
            lowActivity: dto.lowActivity,
            headline: dto.headline,
            summary: dto.summary,
            tasksDone: dto.stats.tasksDone,
            tasksTotal: dto.stats.tasksTotal,
            activeMinutes: dto.stats.activeMinutes,
            sections: dto.stats.sections.map {
                .init(
                    section: $0.section,
                    tasksDone: $0.tasksDone,
                    tasksTotal: $0.tasksTotal,
                    minutesDone: $0.minutesDone,
                )
            },
            bands: rows.compactMap { name, value in value.map { WeeklyReview.BandRow(section: name, value: $0) } },
            overallBand: bands?.overall,
            overallDelta: bands?.overallDelta,
            topMistakes: dto.topMistakes.map { mistake in
                WeeklyReview.Mistake(
                    title: mistake.pattern.isEmpty ? subcategoryTitle(mistake.subcategory) : mistake.pattern,
                    category: mistake.category,
                    count: mistake.count,
                    example: mistake.example.map { .init(wrong: $0.wrong, right: $0.right) },
                    advice: mistake.advice,
                    units: mistake.unitRefs.map(\.title),
                )
            },
            strengths: dto.strengths,
            focus: dto.nextWeekFocus.map { .init(title: subcategoryTitle($0.subcategory), why: $0.why) },
            motivation: dto.motivation,
            tutorNote: dto.tutorNote,
        )
    }
}
