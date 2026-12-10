import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// The exam screens of a stack (phase 12d). Each model is made once and kept in `@State`: a model made in `body` was
/// replaced by a fresh one on every redraw of the stack (found in 12c).
struct ExamRouteView: View {
    let app: AppModel
    let route: AppRoute

    var body: some View {
        switch route {
        case .mockExams:
            ExamListScreen(app: app)
        case let .examIntro(kind, weekTaskId):
            ExamIntroScreen(app: app, kind: kind, weekTaskId: weekTaskId)
        case let .examResult(sessionId):
            ExamResultScreen(app: app, sessionId: sessionId)
        default:
            EmptyView()
        }
    }
}

private struct ExamListScreen: View {
    let app: AppModel
    @State private var model: ExamListViewModel?

    init(app: AppModel) {
        self.app = app
        _model = State(initialValue: app.examListModel())
    }

    var body: some View {
        if let model {
            ExamListView(model: model) { app.openExam(sessionId: $0.id, kind: $0.kind) }
        }
    }
}

private struct ExamIntroScreen: View {
    @State private var model: ExamIntroViewModel?

    init(app: AppModel, kind: ExamKind, weekTaskId: UUID?) {
        _model = State(initialValue: app.examIntroModel(kind: kind, weekTaskId: weekTaskId))
    }

    var body: some View {
        if let model {
            ExamIntroView(model: model)
        }
    }
}

private struct ExamResultScreen: View {
    let app: AppModel
    @State private var model: ExamResultViewModel?

    init(app: AppModel, sessionId: UUID) {
        self.app = app
        _model = State(initialValue: app.examResultModel(sessionId))
    }

    var body: some View {
        if let model {
            ExamResultView(model: model) {
                // "Go to your plan": the weeks of the plan the diagnostic started.
                app.homePath = []
                app.libraryPath = []
                app.selectedTab = .weeks
            }
        }
    }
}

/// The vocabulary screens of a stack (phase 12d), with their models in `@State` like the exam screens.
struct VocabularyRouteView: View {
    let app: AppModel
    let route: AppRoute

    var body: some View {
        switch route {
        case .vocabulary:
            VocabularyScreen(app: app)
        case let .word(entryId):
            WordScreen(app: app, entryId: entryId)
        case let .wordSet(wordSetId):
            WordSetScreen(app: app, wordSetId: wordSetId)
        case let .vocabularyReview(weekTaskId):
            ReviewSessionScreen(app: app, weekTaskId: weekTaskId)
        default:
            EmptyView()
        }
    }
}

private struct VocabularyScreen: View {
    @State private var model: VocabularyListViewModel?

    init(app: AppModel) {
        _model = State(initialValue: app.vocabularyListModel())
    }

    var body: some View {
        if let model {
            VocabularyListView(model: model)
        }
    }
}

private struct WordScreen: View {
    @State private var model: WordDetailViewModel?

    init(app: AppModel, entryId: UUID) {
        _model = State(initialValue: app.wordDetailModel(entryId))
    }

    var body: some View {
        if let model {
            WordDetailView(model: model)
        }
    }
}

private struct WordSetScreen: View {
    @State private var model: WordSetViewModel?

    init(app: AppModel, wordSetId: UUID) {
        _model = State(initialValue: app.wordSetModel(wordSetId))
    }

    var body: some View {
        if let model {
            WordSetView(model: model)
        }
    }
}

private struct ReviewSessionScreen: View {
    @State private var model: ReviewSessionViewModel?

    init(app: AppModel, weekTaskId: UUID?) {
        _model = State(initialValue: app.reviewSessionModel(weekTaskId: weekTaskId))
    }

    var body: some View {
        if let model {
            ReviewSessionView(model: model)
        }
    }
}
