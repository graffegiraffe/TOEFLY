import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// The Writing review (docs/07-ux-ui.md §5.10, US-11.03, US-11.05): the versions, the rubric score with its
/// criteria, the essay with numbered comment markers and the comments below (iPhone layout), the comparison with
/// the previous version, the model answer and the next attempt.
struct WritingReviewView: View {
    @Bindable var model: WritingReviewViewModel
    let askTutor: () -> Void
    /// The tutor reads the review of a student without the student's actions (phase 12e).
    var readOnly = false
    /// Shown under the review: the comment threads of the tutor (phase 12e).
    var footer: AnyView?

    @State private var showsModel = false

    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s4) {
                    Text(model.title)
                        .font(.toeflyTitle2)
                        .foregroundStyle(Color.toefly.ink)
                        .accessibilityAddTraits(.isHeader)
                    if model.versions.count > 1 {
                        Picker("Version", selection: $model.selectedVersionNo) {
                            ForEach(model.versions) { Text($0.label).tag($0.versionNo) }
                        }
                        .pickerStyle(.segmented)
                        .accessibilityIdentifier("writing-versions")
                    }
                    status
                    if !model.isChecking {
                        essay
                        comments
                    }
                    modelAnswer
                    if !readOnly {
                        actions
                    }
                    if let footer {
                        footer
                    }
                }
                .padding(.horizontal, Space.s4)
                .padding(.bottom, 96)
                .frame(maxWidth: 720)
                .frame(maxWidth: .infinity)
            }
        }
        .navigationTitle("Review")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: model.isChecking) {
            if model.isChecking {
                await model.follow()
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("writing-review")
    }

    @ViewBuilder private var status: some View {
        if model.isChecking {
            Card(large: true) {
                Label("Checking your answer… usually under a minute", systemImage: "hourglass")
                    .font(.toeflyBodyStrong)
                    .foregroundStyle(Color.toefly.ink)
                if model.isSlow {
                    Text("This takes longer than usual. We'll notify you when it's ready.")
                        .font(.toeflyCaption)
                        .foregroundStyle(Color.toefly.inkMuted)
                }
                Skeleton(height: 16)
                Skeleton(height: 16, width: 180)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("writing-checking")
        } else if model.isDeferred {
            Banner(
                kind: .warning,
                text: "AI feedback is delayed. Your response is saved and will be checked automatically.",
            )
        } else if let score = model.scoreText {
            RubricCard(score: score, delta: model.deltaText, criteria: model.criteria)
            if let evaluation = model.evaluation {
                SummaryCards(strengths: evaluation.strengths, priorities: evaluation.priorities)
            }
        } else {
            Banner(kind: .info, text: "This response has no AI feedback.")
        }
    }

    private var essay: some View {
        Card(large: true) {
            HStack {
                Overline(text: model.selected?.label ?? "Your essay")
                Spacer()
                if model.comparison != nil {
                    Toggle("Compare", isOn: $model.showsComparison)
                        .toggleStyle(.button)
                        .font(.toeflyCaption.weight(.semibold))
                        .frame(minHeight: 44)
                        .accessibilityIdentifier("writing-compare")
                }
            }
            if model.showsComparison, let comparison = model.comparison {
                Text(diffText(comparison))
                    .font(.toeflyBodyLarge)
                    .accessibilityIdentifier("writing-diff")
            } else {
                Text(annotatedText)
                    .font(.toeflyBodyLarge)
                    .foregroundStyle(Color.toefly.ink)
                    .textSelection(.enabled)
                    .accessibilityIdentifier("writing-essay")
            }
            if let spelling = model.spellingText {
                Text(spelling).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            }
        }
    }

    /// The essay with the commented fragments underlined in the color of their category and the marker numbers.
    private var annotatedText: AttributedString {
        var result = AttributedString()
        let notes = Dictionary(model.comments.map { ($0.id, $0) }) { first, _ in first }
        var numbered = Set<String>()
        for segment in model.segments {
            var piece = AttributedString(segment.text)
            if let first = segment.ids.first, let note = notes[first] {
                let color = CommentStyle.color(note.category)
                piece.underlineStyle = Text.LineStyle(pattern: .solid, color: color)
                piece.backgroundColor = color.opacity(0.08)
            }
            result += piece
            for id in segment.ids where !numbered.contains(id) {
                let ends = model.segments.last { $0.ids.contains(id) } == segment
                if ends, let note = notes[id] {
                    numbered.insert(id)
                    var marker = AttributedString(" [\(model.number(of: note))] ")
                    marker.font = Font.toeflyMicro
                    marker.foregroundColor = CommentStyle.color(note.category)
                    result += marker
                }
            }
        }
        return result
    }

    private func diffText(_ pieces: [WritingText.DiffPiece]) -> AttributedString {
        var result = AttributedString()
        for piece in pieces {
            var part = AttributedString(piece.text)
            switch piece.kind {
            case .same:
                part.foregroundColor = Color.toefly.ink
            case .added:
                part.foregroundColor = Color.toefly.success
                part.underlineStyle = Text.LineStyle(pattern: .solid, color: Color.toefly.success)
            case .removed:
                part.foregroundColor = Color.toefly.danger
                part.strikethroughStyle = Text.LineStyle(pattern: .solid, color: Color.toefly.danger)
            }
            result += part
        }
        return result
    }

    @ViewBuilder private var comments: some View {
        if !model.comments.isEmpty {
            VStack(alignment: .leading, spacing: Space.s3) {
                Text("Comments").font(.toeflyTitle3).accessibilityAddTraits(.isHeader)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: Space.s2) {
                        ForEach(WritingReviewViewModel.Filter.allCases, id: \.self) { filter in
                            Button(filter.rawValue) { model.filter = filter }
                                .buttonStyle(.toefly(model.filter == filter ? .primary : .secondary, size: .sm))
                                .accessibilityAddTraits(model.filter == filter ? .isSelected : [])
                        }
                    }
                }
                ForEach(model.filteredComments) { note in
                    CommentCard(number: model.number(of: note), annotation: note)
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("writing-comments")
        }
    }

    @ViewBuilder private var modelAnswer: some View {
        if let answer = model.itemSet?.modelAnswer, !model.isChecking {
            Card {
                DisclosureGroup(isExpanded: $showsModel) {
                    VStack(alignment: .leading, spacing: Space.s2) {
                        Text(answer.text).font(.toeflyBody).foregroundStyle(Color.toefly.ink)
                        if let source = answer.source {
                            Text(source).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                        }
                    }
                    .padding(.top, Space.s2)
                } label: {
                    Text("Strong sample answer").font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                        .frame(minHeight: 44)
                }
                .tint(Color.toefly.link)
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("writing-model-answer")
        }
    }

    private var actions: some View {
        VStack(alignment: .leading, spacing: Space.s2) {
            if let error = model.error {
                Text(error.message).font(.toeflyCaption).foregroundStyle(Color.toefly.danger)
            }
            if let revise = model.reviseTitle {
                Button {
                    Task { await model.startRevision() }
                } label: {
                    ButtonLabel(title: revise, systemImage: "pencil.line", isLoading: model.isStartingRevision)
                }
                .buttonStyle(.toefly(.primary, block: true))
                .accessibilityIdentifier("writing-revise")
            } else if model.isFinished {
                Text("You used all three attempts. Write a new essay on a similar topic in your next week.")
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
            }
            Button(action: askTutor) { ButtonLabel(title: "Ask tutor", systemImage: "sparkles") }
                .buttonStyle(.toefly(.secondary, block: true))
                .accessibilityIdentifier("writing-ask-tutor")
        }
    }
}

/// RubricScore (docs/07-ux-ui.md §3.15): the score of 5, a 0–5 bar and the criteria.
struct RubricCard: View {
    let score: String
    var delta: String?
    let criteria: [(title: String, level: Int)]

    var body: some View {
        Card(large: true) {
            HStack(alignment: .firstTextBaseline, spacing: Space.s2) {
                Text(score)
                    .font(.system(.largeTitle, design: .rounded).weight(.bold))
                    .foregroundStyle(Color.toefly.ink)
                    .accessibilityIdentifier("rubric-score")
                Text("of 5").font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
                Spacer()
                if let delta {
                    Text(delta)
                        .font(.toeflyBodyStrong)
                        .foregroundStyle(Color.toefly.primary)
                        .accessibilityIdentifier("rubric-delta")
                }
            }
            HStack(spacing: Space.s1) {
                ForEach(0 ... 5, id: \.self) { step in
                    Capsule().fill(stepColor(step)).frame(height: 6)
                }
            }
            .accessibilityHidden(true)
            ForEach(Array(criteria.enumerated()), id: \.offset) { _, criterion in
                HStack {
                    Text(criterion.title).font(.toeflyBody).foregroundStyle(Color.toefly.ink)
                    Spacer()
                    Text("\(criterion.level) of 5").font(.toeflyBodyStrong.monospacedDigit())
                        .foregroundStyle(Color.toefly.ink)
                }
                .accessibilityElement(children: .combine)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("rubric")
    }
}

extension RubricCard {
    /// The division of the score is active; a .5 score half-lights both neighbours (docs/07-ux-ui.md §3.15).
    func stepColor(_ step: Int) -> Color {
        let value = Double(score) ?? -1
        if Double(step) == value {
            return Color.toefly.primary
        }
        if value.rounded() != value, step == Int(value.rounded(.down)) || step == Int(value.rounded(.up)) {
            return Color.toefly.primary.opacity(0.5)
        }
        return Color.toefly.ringTrack
    }
}

/// "What worked" and "What to fix" (AC-11.03.2).
struct SummaryCards: View {
    let strengths: [String]
    let priorities: [String]

    var body: some View {
        if !strengths.isEmpty {
            list("What worked", items: strengths, symbol: "hand.thumbsup", color: Color.toefly.success)
        }
        if !priorities.isEmpty {
            list("What to fix", items: priorities, symbol: "wrench.and.screwdriver", color: Color.toefly.warning)
        }
    }

    private func list(_ title: String, items: [String], symbol: String, color: Color) -> some View {
        Card {
            Label(title, systemImage: symbol).font(.toeflyBodyStrong).foregroundStyle(color)
            ForEach(Array(items.enumerated()), id: \.offset) { _, item in
                Label(item, systemImage: "circle.fill")
                    .labelStyle(BulletLabelStyle())
                    .font(.toeflyBody)
                    .foregroundStyle(Color.toefly.ink)
            }
        }
        .accessibilityElement(children: .contain)
    }
}
