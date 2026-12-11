import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// The chat of Toefly Tutor (docs/07-ux-ui.md §5.17, §3.16): a sheet from the tutor button with the thread list,
/// the context chip of the screen, the messages with the streamed answer and the composer with Send and Stop.
struct TutorChatView: View {
    @Bindable var model: TutorChatViewModel

    @Environment(\.dismiss) private var dismiss
    @Environment(\.openPaywall) private var openPaywall
    @FocusState private var composing: Bool

    var body: some View {
        NavigationStack {
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: Space.s4) {
                        if model.thread != nil {
                            Text(model.title)
                                .font(.toeflyBodyStrong)
                                .foregroundStyle(Color.toefly.inkMuted)
                                .accessibilityAddTraits(.isHeader)
                                .accessibilityIdentifier("chat-thread-title")
                        }
                        if model.history.isEmpty, model.turns.isEmpty {
                            welcome
                        }
                        ForEach(model.history) { message in
                            if message.isUser {
                                UserBubble(text: message.text)
                            } else {
                                TutorBubble(text: message.text, tools: [], status: nil)
                            }
                        }
                        ForEach(model.turns) { turn in
                            UserBubble(text: turn.text)
                            TutorBubble(text: turn.reply.text, tools: turn.reply.tools, status: turn.reply.status) {
                                Task { await model.retry(turn) }
                            }
                            .id(turn.id)
                        }
                    }
                    .padding(Space.s4)
                }
                .onChange(of: model.turns.last?.reply.text) {
                    if let last = model.turns.last {
                        proxy.scrollTo(last.id, anchor: .bottom)
                    }
                }
            }
            .safeAreaInset(edge: .bottom) { composer }
            .background(Color.toefly.canvas.ignoresSafeArea())
            .navigationTitle("Toefly Tutor")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { toolbar }
            .task { await model.load() }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("tutor-sheet")
    }

    @ToolbarContentBuilder private var toolbar: some ToolbarContent {
        ToolbarItem(placement: .cancellationAction) {
            Button("Close", systemImage: "xmark") { dismiss() }
                .accessibilityIdentifier("tutor-close")
        }
        ToolbarItemGroup(placement: .topBarTrailing) {
            if model.thread != nil {
                Button {
                    Task { await model.toggleLanguage() }
                } label: {
                    Label(
                        model.language == .ru ? "Explain in English" : "Explain in Russian",
                        systemImage: "character.bubble",
                    )
                    .labelStyle(.iconOnly)
                }
                .accessibilityIdentifier("chat-language")
            }
            Menu {
                Button("New chat", systemImage: "square.and.pencil") { model.newChat() }
                ForEach(model.threads) { thread in
                    Button(thread.title) { Task { await model.open(thread) } }
                }
            } label: {
                Label("Chats", systemImage: "list.bullet").labelStyle(.iconOnly)
            }
            .accessibilityIdentifier("chat-threads")
        }
    }

    private var welcome: some View {
        VStack(alignment: .leading, spacing: Space.s3) {
            HStack(spacing: Space.s2) {
                Image(systemName: "sparkles").foregroundStyle(Color.toefly.accent).accessibilityHidden(true)
                Text("Toefly Tutor").font(.toeflyTitle3).foregroundStyle(Color.toefly.ink)
            }
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isHeader)
            Text("Ask about your tasks, your mistakes or your plan. I'll help you find the answer yourself first.")
                .font(.toeflyBody)
                .foregroundStyle(Color.toefly.inkMuted)
            ForEach(model.suggestions, id: \.self) { suggestion in
                Button(suggestion) { Task { await model.send(suggestion) } }
                    .buttonStyle(.toefly(.secondary, size: .sm))
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("chat-welcome")
    }

    private var composer: some View {
        VStack(alignment: .leading, spacing: Space.s2) {
            if let notice = model.notice {
                Banner(kind: model.isPaywalled ? .info : .warning, text: notice)
            }
            if model.isPaywalled, let openPaywall {
                Button("Upgrade to Pro") { openPaywall(.aiTutorChat) }
                    .buttonStyle(.toefly(.primary, size: .sm))
                    .accessibilityIdentifier("chat-upgrade")
            }
            if let context = model.context {
                HStack(spacing: Space.s1) {
                    Text("Context: \(context.label)").font(.toeflyCaption).lineLimit(2)
                    Button {
                        model.removeContext()
                    } label: {
                        Label("Remove the context", systemImage: "xmark.circle.fill").labelStyle(.iconOnly)
                            .frame(minWidth: 44, minHeight: 44)
                    }
                    .accessibilityIdentifier("chat-context-remove")
                }
                .padding(.leading, Space.s3)
                .background(Color.toefly.accentSoft, in: .capsule)
                .foregroundStyle(Color.toefly.accentOnSoft)
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("chat-context")
            }
            HStack(alignment: .bottom, spacing: Space.s2) {
                TextField("Ask Toefly Tutor", text: $model.input, axis: .vertical)
                    .lineLimit(1 ... 5)
                    .font(.toeflyBody)
                    .padding(Space.s3)
                    .frame(minHeight: 44)
                    .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.lg))
                    .overlay { RoundedRectangle(cornerRadius: Radius.lg).strokeBorder(Color.toefly.border) }
                    .focused($composing)
                    .submitLabel(.send)
                    .accessibilityIdentifier("chat-input")
                if model.isStreaming {
                    Button {
                        model.stop()
                    } label: {
                        Label("Stop", systemImage: "square.fill").labelStyle(.iconOnly).frame(width: 44, height: 44)
                    }
                    .buttonStyle(.toefly(.secondary, size: .sm))
                    .accessibilityIdentifier("chat-stop")
                } else {
                    Button {
                        // The keyboard goes away so the answer fills the sheet.
                        composing = false
                        Task { await model.send() }
                    } label: {
                        Label("Send", systemImage: "arrow.up").labelStyle(.iconOnly).frame(width: 44, height: 44)
                    }
                    .buttonStyle(.toefly(.primary, size: .sm))
                    .disabled(!model.canSend)
                    .accessibilityIdentifier("chat-send")
                }
            }
        }
        .padding(.horizontal, Space.s4)
        .padding(.vertical, Space.s3)
        .background(.bar)
    }
}

/// The student's message on the right on `accent-soft` (docs/07-ux-ui.md §3.16).
private struct UserBubble: View {
    let text: String

    var body: some View {
        HStack {
            Spacer(minLength: Space.s10)
            Text(text)
                .font(.toeflyBody)
                .foregroundStyle(Color.toefly.ink)
                .padding(Space.s3)
                .background(
                    Color.toefly.accentSoft,
                    in: UnevenRoundedRectangle(
                        topLeadingRadius: 16,
                        bottomLeadingRadius: 16,
                        bottomTrailingRadius: 6,
                        topTrailingRadius: 16,
                    ),
                )
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel("You: \(text)")
    }
}

/// The answer of Toefly Tutor, full width with the Markdown subset, the tool lines and the streaming states.
private struct TutorBubble: View {
    let text: String
    let tools: [ChatReply.Tool]
    let status: ChatReply.Status?
    var retry: () -> Void = {}

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s2) {
            Label("Toefly Tutor", systemImage: "sparkles")
                .font(.toeflyCaption.weight(.semibold))
                .foregroundStyle(Color.toefly.accentOnSoft)
            ForEach(Array(tools.enumerated()), id: \.offset) { _, tool in
                Label(tool.label, systemImage: tool.finished ? "checkmark" : "ellipsis")
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
            }
            if status == .thinking || (status == .reconnecting && text.isEmpty) {
                Text(status == .reconnecting ? "Reconnecting…" : "Thinking…")
                    .font(.toeflyBody)
                    .foregroundStyle(Color.toefly.inkMuted)
                    .accessibilityIdentifier("chat-thinking")
            }
            if !text.isEmpty {
                Text(markdown + (status == .streaming ? cursor : AttributedString()))
                    .font(.toeflyBody)
                    .foregroundStyle(Color.toefly.ink)
                    .textSelection(.enabled)
                    .accessibilityIdentifier("chat-answer")
            }
            switch status {
            case .interrupted:
                failure("The answer was interrupted.")
            case let .failed(message):
                failure(message)
            case .stopped:
                Text("Stopped").font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            default:
                EmptyView()
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .contain)
    }

    private var markdown: AttributedString {
        let options = AttributedString.MarkdownParsingOptions(interpretedSyntax: .inlineOnlyPreservingWhitespace)
        return (try? AttributedString(markdown: text, options: options)) ?? AttributedString(text)
    }

    private var cursor: AttributedString {
        var block = AttributedString(" ▍")
        block.foregroundColor = Color.toefly.accent
        return block
    }

    private func failure(_ message: String) -> some View {
        HStack(spacing: Space.s2) {
            Text(message).font(.toeflyCaption).foregroundStyle(Color.toefly.danger)
            Button("Retry", action: retry)
                .buttonStyle(.toefly(.ghost, size: .sm))
                .accessibilityIdentifier("chat-retry")
        }
    }
}
