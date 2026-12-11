import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// A Writing or Speaking task of the week: the editor or the Speaking player for a draft, the review otherwise; after
/// the hand-in the review takes the player's place (docs/07-ux-ui.md §4.4 `/tasks/$weekTaskId`).
struct OpenTaskScreen: View {
    let app: AppModel
    let model: OpenTaskViewModel

    @Environment(\.dismiss) private var dismiss
    /// The tutor's threads on the reviewed work (AC-25.01.1, phase 12e).
    @State private var comments: CommentThreadsViewModel?

    var body: some View {
        content
            .task {
                if case .loading = model.stage {
                    await model.load()
                }
            }
            .onChange(of: model.isPlaying, initial: true) { _, playing in
                app.isPlayerOpen = playing
            }
            .onChange(of: model.chatContext, initial: true) { _, context in
                app.screenContext = context
            }
            .onDisappear {
                app.isPlayerOpen = false
                app.screenContext = nil
            }
    }

    @ViewBuilder private var content: some View {
        switch model.stage {
        case .loading:
            ProgressView("Opening the task…")
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color.toefly.surfaceTask.ignoresSafeArea())
        case let .failed(error):
            ErrorState(error: error) { Task { await model.load() } }
                .padding(Space.s4)
                .frame(maxHeight: .infinity, alignment: .top)
        case let .unavailable(text):
            ZStack {
                MeshBackground(variant: .app)
                EmptyState(
                    systemImage: WeekSectionStyle.symbol(model.task.section),
                    title: model.task.title,
                    text: text,
                )
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("task-unavailable")
        case let .writing(editor):
            WritingEditorView(model: editor) { dismiss() }
        case let .writingReview(review):
            WritingReviewView(
                model: review,
                askTutor: { app.isTutorPresented = true },
                footer: comments.flatMap { $0.isVisible ? AnyView(CommentThreadsView(model: $0)) : nil },
            )
            .task(id: review.submission.id) {
                comments = await app.studentCommentsModel(review.submission.id)
            }
        case let .speaking(player):
            SpeakingPlayerView(model: player) { dismiss() }
        case let .speakingReview(review):
            SpeakingReviewView(model: review) { app.isTutorPresented = true }
        }
    }
}
