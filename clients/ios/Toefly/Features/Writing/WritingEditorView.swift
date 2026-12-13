import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// The Writing player (docs/07-ux-ui.md §5.9 items 9–10): on iPhone the task card folds up ("Show task") and the
/// editor takes the screen; Attempt 2 and 3 show the comments of the previous version instead of the timer.
struct WritingEditorView: View {
    @Bindable var model: WritingEditorViewModel
    let exit: () -> Void

    @Environment(\.scenePhase) private var scenePhase
    @State private var showsTask = true
    @State private var showsComments = false
    @State private var editor = EssayEditorController()

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s4) {
                Text(model.title)
                    .font(.toeflyTitle3)
                    .foregroundStyle(Color.toefly.ink)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("writing-title")
                taskCard
                if model.isRevision {
                    previousComments
                }
                if model.isEmail {
                    emailFields
                }
                editorPanel
            }
            .padding(Space.s4)
            .frame(maxWidth: 720)
            .frame(maxWidth: .infinity)
        }
        .scrollDismissesKeyboard(.interactively)
        .safeAreaInset(edge: .bottom) { footer }
        .background(Color.toefly.surfaceTask.ignoresSafeArea())
        .navigationBarBackButtonHidden(true)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.hidden, for: .tabBar)
        .toolbar { toolbar }
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                if scenePhase == .active {
                    await model.tick()
                }
            }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase != .active {
                Task { await model.save() }
            }
        }
        .alert("Your response is very short. Submit anyway?", isPresented: $model.isConfirmingShort) {
            Button("Keep writing", role: .cancel) {}
            Button("Submit anyway") { Task { await model.submit() } }
                .accessibilityIdentifier("writing-submit-anyway")
        }
        .alert("Your latest changes aren't saved yet.", isPresented: $model.isConfirmingUnsavedExit) {
            Button("Keep writing", role: .cancel) {}
            Button("Leave anyway", role: .destructive) { exit() }
        } message: {
            Text("Check your connection. If you leave now, the text since the last save is lost.")
        }
    }

    @ToolbarContentBuilder private var toolbar: some ToolbarContent {
        ToolbarItem(placement: .topBarLeading) {
            Button {
                Task {
                    if await model.saveBeforeExit() {
                        exit()
                    }
                }
            } label: {
                Label("Save and exit", systemImage: "chevron.backward")
            }
            .accessibilityIdentifier("writing-exit")
        }
        ToolbarItem(placement: .topBarTrailing) {
            if let timer = model.timer {
                Label(timer.text, systemImage: "timer")
                    .labelStyle(.titleAndIcon)
                    .font(.toeflyBody.monospacedDigit().weight(.semibold))
                    .foregroundStyle(timer.overtime ? Color.toefly.warning : Color.toefly.ink)
                    .accessibilityLabel(timer.overtime ? "Overtime" : "Time left")
                    .accessibilityValue(timer.text)
                    .accessibilityIdentifier("writing-timer")
            }
        }
    }

    private var stimulus: WritingStimulus {
        model.stimulus
    }

    private var taskCard: some View {
        Card {
            DisclosureGroup(isExpanded: $showsTask) {
                VStack(alignment: .leading, spacing: Space.s3) {
                    if model.isEmail {
                        emailTask
                    } else {
                        discussionTask
                    }
                }
                .padding(.top, Space.s2)
            } label: {
                Text(showsTask ? "Hide task" : "Show task")
                    .font(.toeflyBodyStrong)
                    .foregroundStyle(Color.toefly.ink)
                    .frame(minHeight: 44)
            }
            .tint(Color.toefly.link)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("writing-task")
    }

    @ViewBuilder private var emailTask: some View {
        if let scenario = stimulus.scenario {
            Text(scenario).font(.toeflyBody).foregroundStyle(Color.toefly.ink)
        }
        Text("In your email, do the following:").font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
        ForEach(Array(stimulus.bullets.enumerated()), id: \.offset) { _, bullet in
            Label(bullet, systemImage: "circle.fill")
                .labelStyle(BulletLabelStyle())
                .font(.toeflyBody)
                .foregroundStyle(Color.toefly.ink)
        }
        Text("Write as much as you can and in complete sentences.")
            .font(.toeflyCaption)
            .foregroundStyle(Color.toefly.inkMuted)
    }

    @ViewBuilder private var discussionTask: some View {
        if let course = stimulus.course {
            Overline(text: course, systemImage: "graduationcap")
        }
        if let professor = stimulus.professor {
            post(professor, symbol: "graduationcap.fill")
        }
        ForEach(Array(stimulus.students.enumerated()), id: \.offset) { _, student in
            post(student, symbol: nil)
        }
    }

    private func post(_ post: WritingStimulus.Post, symbol: String?) -> some View {
        HStack(alignment: .top, spacing: Space.s3) {
            Group {
                if let symbol {
                    Image(systemName: symbol).foregroundStyle(Color.toefly.accentOnSoft)
                } else {
                    Text(String(post.name.prefix(1))).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.accentOnSoft)
                }
            }
            .frame(width: 32, height: 32)
            .background(Color.toefly.accentSoft, in: .circle)
            .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: Space.s1) {
                Text(post.name).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                Text(post.text).font(.toeflyBody).foregroundStyle(Color.toefly.ink)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var emailFields: some View {
        Grid(alignment: .leading, horizontalSpacing: Space.s3, verticalSpacing: Space.s1) {
            GridRow {
                Text("To:").font(.toeflyBodyStrong).foregroundStyle(Color.toefly.inkMuted)
                Text(stimulus.recipient ?? "").font(.toeflyBody).foregroundStyle(Color.toefly.ink)
                    .accessibilityIdentifier("email-to")
            }
            GridRow {
                Text("Subject:").font(.toeflyBodyStrong).foregroundStyle(Color.toefly.inkMuted)
                Text(stimulus.subject ?? "").font(.toeflyBody).foregroundStyle(Color.toefly.ink)
                    .accessibilityIdentifier("email-subject")
            }
        }
        .padding(Space.s3)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.toefly.surfaceSunken, in: .rect(cornerRadius: Radius.base))
    }

    private var editorPanel: some View {
        VStack(alignment: .leading, spacing: Space.s2) {
            HStack(spacing: Space.s1) {
                editButton("Cut", systemImage: "scissors") { editor.cut() }
                editButton("Paste", systemImage: "doc.on.clipboard") { editor.paste() }
                editButton("Undo", systemImage: "arrow.uturn.backward") { editor.undo() }
                editButton("Redo", systemImage: "arrow.uturn.forward") { editor.redo() }
                Spacer(minLength: 0)
            }
            EssayEditor(text: $model.text, controller: editor) { Task { await model.save() } }
                .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.base))
                .overlay { RoundedRectangle(cornerRadius: Radius.base).strokeBorder(Color.toefly.border) }
            HStack {
                Text(model.wordCountText)
                    .font(.toeflyCaption.monospacedDigit().weight(.semibold))
                    .foregroundStyle(model.meetsMinimum ? Color.toefly.primary : Color.toefly.inkMuted)
                    .accessibilityIdentifier("writing-word-count")
                Spacer()
                if let minWords = model.minWords {
                    Text("Aim for at least \(minWords) words").font(.toeflyCaption)
                        .foregroundStyle(Color.toefly.inkMuted)
                }
            }
        }
    }

    private func editButton(
        _ title: String,
        systemImage: String,
        action: @escaping @MainActor () -> Void,
    ) -> some View {
        Button(action: action) {
            Label(title, systemImage: systemImage)
                .labelStyle(.iconOnly)
                .frame(minWidth: 44, minHeight: 44)
        }
        .foregroundStyle(Color.toefly.inkMuted)
        .accessibilityLabel(title)
        .accessibilityIdentifier("writing-\(title.lowercased())")
    }

    private var previousComments: some View {
        Card {
            DisclosureGroup(isExpanded: $showsComments) {
                VStack(alignment: .leading, spacing: Space.s2) {
                    if model.previousComments.isEmpty {
                        Text("No comments on the previous version.").font(.toeflyCaption)
                    }
                    ForEach(Array(model.previousComments.enumerated()), id: \.element.id) { index, note in
                        CommentCard(number: index + 1, annotation: note)
                    }
                }
                .padding(.top, Space.s2)
            } label: {
                Text("Comments on the previous version (\(model.previousComments.count))")
                    .font(.toeflyBodyStrong)
                    .foregroundStyle(Color.toefly.ink)
                    .frame(minHeight: 44)
            }
            .tint(Color.toefly.link)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("writing-previous-comments")
    }

    private var footer: some View {
        VStack(spacing: Space.s2) {
            if let error = model.error {
                Text(error.message).font(.toeflyCaption).foregroundStyle(Color.toefly.danger)
            }
            HStack(spacing: Space.s3) {
                if let save = model.saveText {
                    Text(save)
                        .font(.toeflyCaption)
                        .foregroundStyle(Color.toefly.inkMuted)
                        .accessibilityIdentifier("writing-save-state")
                }
                Spacer()
                Button {
                    Task { await model.requestSubmit() }
                } label: {
                    ButtonLabel(title: model.isSubmitting ? "Submitting…" : "Submit", isLoading: model.isSubmitting)
                }
                .buttonStyle(.toefly(.primary))
                .disabled(!model.canSubmit)
                .accessibilityIdentifier("writing-submit")
            }
        }
        .padding(.horizontal, Space.s4)
        .padding(.vertical, Space.s3)
        .background(Color.toefly.surface)
        .overlay(alignment: .top) { Divider().overlay(Color.toefly.border) }
    }
}

/// A list bullet that keeps the text aligned under itself at every text size.
struct BulletLabelStyle: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: Space.s2) {
            configuration.icon.font(.system(size: 6)).foregroundStyle(Color.toefly.inkMuted).accessibilityHidden(true)
            configuration.title
        }
    }
}

/// An AI or tutor comment (docs/07-ux-ui.md §3.13): the marker number, the category, the explanation, the
/// suggestion and the grammar unit.
struct CommentCard: View {
    let number: Int
    let annotation: InlineAnnotation

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s2) {
            HStack(spacing: Space.s2) {
                Text("\(number)")
                    .font(.toeflyMicro.monospacedDigit())
                    .foregroundStyle(.white)
                    .frame(minWidth: 20, minHeight: 20)
                    .background(CommentStyle.color(annotation.category), in: .circle)
                    .accessibilityHidden(true)
                Image(systemName: "sparkles").foregroundStyle(Color.toefly.accent).accessibilityHidden(true)
                Text("Toefly Tutor").font(.toeflyCaption.weight(.semibold)).foregroundStyle(Color.toefly.ink)
                Text(annotation.category.label)
                    .font(.toeflyMicro)
                    .padding(.horizontal, Space.s2)
                    .padding(.vertical, 2)
                    .background(Color.toefly.surfaceSunken, in: .capsule)
                    .foregroundStyle(Color.toefly.inkMuted)
                if annotation.status == .fixed {
                    Label("Fixed", systemImage: "checkmark.circle.fill")
                        .font(.toeflyMicro)
                        .foregroundStyle(Color.toefly.success)
                } else if annotation.status == .stillPresent {
                    Label("Still present", systemImage: "exclamationmark.circle")
                        .font(.toeflyMicro)
                        .foregroundStyle(Color.toefly.warning)
                }
            }
            if !annotation.anchorQuote.isEmpty {
                Text("“\(annotation.anchorQuote)”").font(.toeflyCaption.italic()).foregroundStyle(Color.toefly.inkMuted)
            }
            Text(annotation.message).font(.toeflyBody).foregroundStyle(Color.toefly.ink)
            if let suggestion = annotation.suggestion {
                HStack(alignment: .firstTextBaseline, spacing: Space.s1) {
                    Text("Suggestion:").font(.toeflyCaption.weight(.semibold))
                    Text(suggestion).font(.toeflyCaption)
                }
                .foregroundStyle(Color.toefly.success)
            }
            if let unit = annotation.unitTitle {
                Label("Review: \(unit)", systemImage: "text.book.closed")
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.link)
            }
        }
        .padding(Space.s3)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.base))
        .overlay { RoundedRectangle(cornerRadius: Radius.base).strokeBorder(Color.toefly.border) }
        .accessibilityElement(children: .combine)
        .accessibilityLabel("Comment \(number), \(annotation.category.label). \(annotation.message)")
    }
}

/// Underline colors of the comment categories (docs/07-ux-ui.md §3.13).
enum CommentStyle {
    static func color(_ category: MistakeCategory) -> Color {
        switch category {
        case .grammar, .spelling: Color.toefly.danger
        case .vocabulary: Color("tagVocabularyFg")
        default: Color.toefly.info
        }
    }
}
