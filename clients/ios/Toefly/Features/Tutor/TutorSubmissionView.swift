import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// A Writing submission of a student for the tutor (docs/07-ux-ui.md §5.26): the review of phase 12c without the
/// student's actions, and the comment threads under it.
struct TutorSubmissionView: View {
    let model: TutorSubmissionViewModel

    var body: some View {
        Group {
            switch model.stage {
            case .loading:
                ZStack {
                    MeshBackground(variant: .app)
                    ProgressView().accessibilityLabel("Loading")
                }
            case let .failed(error):
                ScrollView {
                    ErrorState(error: error) { Task { await model.load() } }
                        .padding(Space.s4)
                }
            case let .review(review):
                WritingReviewView(
                    model: review,
                    askTutor: {},
                    readOnly: true,
                    footer: AnyView(CommentThreadsView(model: model.comments)),
                )
            }
        }
        .navigationTitle("Submission")
        .navigationBarTitleDisplayMode(.inline)
        .task { await model.load() }
    }
}

/// `CommentThread` (docs/07-ux-ui.md §3.22, US-25.01): the quote, the replies with the role, the reply field,
/// "Resolve" / "Reopen" and a new thread on the whole work.
struct CommentThreadsView: View {
    @Bindable var model: CommentThreadsViewModel

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s3) {
            Text("Comments")
                .font(.toeflyTitle3)
                .foregroundStyle(Color.toefly.ink)
                .accessibilityAddTraits(.isHeader)
            switch model.loadState {
            case .loading:
                Skeleton(height: 80)
            case let .failed(error):
                ErrorState(error: error) { Task { await model.load() } }
            case .loaded:
                if model.threads.isEmpty {
                    Text("No comments yet.").font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
                }
                ForEach(model.ordered) { thread in
                    ThreadCard(model: model, thread: thread)
                }
                if model.canStart {
                    newThread
                }
            }
            if let error = model.error {
                Text(error.message).font(.toeflyCaption).foregroundStyle(Color.toefly.danger)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("comment-threads")
    }

    private var newThread: some View {
        Card {
            Text("New comment on the whole work").font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            TextField("Write a comment", text: $model.newThread, axis: .vertical)
                .lineLimit(2 ... 6)
                .font(.toeflyBody)
                .padding(Space.s3)
                .background(Color.toefly.surfaceSunken, in: .rect(cornerRadius: Radius.sm))
                .accessibilityLabel("New comment")
                .accessibilityIdentifier("comment-new")
            Button("Add comment") { Task { await model.startThread() } }
                .buttonStyle(.toefly(.secondary, block: true))
                .disabled(!model.canSend(model.newThread))
                .accessibilityIdentifier("comment-add")
        }
    }
}

private struct ThreadCard: View {
    let model: CommentThreadsViewModel
    let thread: CommentThread

    var body: some View {
        Card {
            HStack {
                if thread.resolved {
                    Pill(text: "Resolved", systemImage: "checkmark", style: .muted)
                }
                Spacer()
                Button(thread.resolved ? "Reopen" : "Resolve") {
                    Task { await model.toggleResolved(thread.id) }
                }
                .buttonStyle(.toefly(.ghost, size: .sm))
                .accessibilityIdentifier(thread.resolved ? "comment-reopen" : "comment-resolve")
            }
            if let quote = thread.anchor?.quote {
                Text(quote)
                    .font(.toeflyBody.italic())
                    .foregroundStyle(Color.toefly.inkMuted)
                    .padding(.leading, Space.s3)
                    .overlay(alignment: .leading) {
                        Rectangle().fill(Color.toefly.borderStrong).frame(width: 3)
                    }
                    .accessibilityLabel("Quote: \(quote)")
            }
            if !thread.resolved {
                ForEach(thread.comments) { comment in
                    CommentRow(comment: comment, now: model.now)
                }
                ReplyField(model: model, threadId: thread.id)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("comment-thread")
    }
}

private struct CommentRow: View {
    let comment: Comment
    let now: @Sendable () -> Date

    var body: some View {
        HStack(alignment: .top, spacing: Space.s2) {
            Avatar(initials: initials, size: 24)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: Space.s1) {
                    Text(comment.authorName).font(.toeflyCaption.weight(.semibold)).foregroundStyle(Color.toefly.ink)
                    Pill(text: comment.authorRole.label, style: comment.authorRole == .tutor ? .accent : .muted)
                    Text(RelativeTime.text(comment.createdAt, now: now()))
                        .font(.toeflyCaption)
                        .foregroundStyle(Color.toefly.inkMuted)
                }
                // Plain text, never markup (T-F5-03).
                Text(verbatim: comment.body).font(.toeflyBody).foregroundStyle(Color.toefly.ink)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var initials: String {
        comment.authorName.split(separator: " ").prefix(2).compactMap(\.first).map { String($0) }.joined()
    }
}

private struct ReplyField: View {
    @Bindable var model: CommentThreadsViewModel
    let threadId: UUID

    var body: some View {
        HStack(alignment: .bottom, spacing: Space.s2) {
            TextField("Reply", text: reply, axis: .vertical)
                .lineLimit(1 ... 4)
                .font(.toeflyBody)
                .padding(Space.s2)
                .background(Color.toefly.surfaceSunken, in: .rect(cornerRadius: Radius.sm))
                .accessibilityLabel("Reply")
                .accessibilityIdentifier("comment-reply")
            Button {
                Task { await model.reply(to: threadId) }
            } label: {
                Image(systemName: "paperplane.fill").frame(minWidth: 44, minHeight: 44)
            }
            .disabled(!model.canSend(model.replies[threadId] ?? ""))
            .accessibilityLabel("Send reply")
            .accessibilityIdentifier("comment-send")
        }
    }

    private var reply: Binding<String> {
        let model = model
        let threadId = threadId
        return Binding(
            get: { model.replies[threadId] ?? "" },
            set: { model.replies[threadId] = $0 },
        )
    }
}
