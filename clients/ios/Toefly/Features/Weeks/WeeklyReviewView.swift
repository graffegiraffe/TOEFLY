import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// The weekly review of Toefly Tutor (docs/07-ux-ui.md §5.11, US-18.01): what was done, the scores, the top
/// mistakes, the strengths, the focus of the next week and the tutor's note above the AI blocks (AC-18.02.1).
struct WeeklyReviewView: View {
    let model: WeeklyReviewViewModel
    let askTutor: () -> Void

    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s4) {
                    Text(model.title)
                        .font(.toeflyTitle1)
                        .foregroundStyle(Color.toefly.ink)
                        .accessibilityAddTraits(.isHeader)
                    content
                }
                .padding(.horizontal, Space.s4)
                .padding(.bottom, 96)
                .frame(maxWidth: 760)
                .frame(maxWidth: .infinity)
            }
        }
        .navigationTitle(model.title)
        .navigationBarTitleDisplayMode(.inline)
        .task {
            if model.review == nil {
                await model.load()
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("weekly-review")
    }

    @ViewBuilder private var content: some View {
        switch model.state {
        case .loading:
            Skeleton(height: 120)
            Skeleton(height: 200)
        case let .failed(error):
            ErrorState(error: error) { Task { await model.load() } }
        case .notReady:
            EmptyState(
                systemImage: "hourglass",
                title: "Your review is not ready yet",
                text: "Toefly Tutor writes it when the week closes.",
            )
        case .ready:
            if let review = model.review {
                ready(review)
            }
        }
    }

    @ViewBuilder private func ready(_ review: WeeklyReview) -> some View {
        if let note = review.tutorNote {
            Card(large: true) {
                Label("From your tutor", systemImage: "person.crop.circle").font(.toeflyBodyStrong)
                Text(note).font(.toeflyBody).foregroundStyle(Color.toefly.ink)
            }
        }
        Card(large: true) {
            Text(review.headline).font(.toeflyTitle3).foregroundStyle(Color.toefly.ink)
            Text(review.summary).font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
        }
        doneCard(review)
        scoresCard(review)
        mistakesCard(review)
        SummaryCards(strengths: review.strengths, priorities: [])
        focusCard(review)
        Text(review.motivation).font(.toeflyBody).foregroundStyle(Color.toefly.ink)
        Button(action: askTutor) { ButtonLabel(title: "Ask tutor about this week", systemImage: "sparkles") }
            .buttonStyle(.toefly(.secondary, block: true))
            .accessibilityIdentifier("weekly-ask-tutor")
    }

    private func doneCard(_ review: WeeklyReview) -> some View {
        Card {
            Overline(text: "What you did", systemImage: "checkmark.circle")
            if let done = model.doneText {
                Text(done).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                    .accessibilityIdentifier("weekly-done")
            }
            ForEach(Array(review.sections.enumerated()), id: \.offset) { _, section in
                let label = "\(model.sectionTitle(section.section)) · \(section.tasksDone) of \(section.tasksTotal)"
                VStack(alignment: .leading, spacing: Space.s1) {
                    Text(label).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted).accessibilityHidden(true)
                    ProgressBar(value: model.sectionPercent(section) * 100, label: label)
                }
            }
        }
    }

    @ViewBuilder private func scoresCard(_ review: WeeklyReview) -> some View {
        if !review.bands.isEmpty {
            Card {
                Overline(text: "Scores", systemImage: "chart.bar")
                if let overall = model.overallText {
                    Text(overall).font(.toeflyTitle3).foregroundStyle(Color.toefly.ink)
                }
                ForEach(Array(review.bands.enumerated()), id: \.offset) { _, band in
                    HStack {
                        Text(band.section).font(.toeflyBody)
                        Spacer()
                        Text(WritingText.score(band.value)).font(.toeflyBodyStrong.monospacedDigit())
                    }
                    .foregroundStyle(Color.toefly.ink)
                    .accessibilityElement(children: .combine)
                }
                AIEstimateBadge()
            }
        }
    }

    @ViewBuilder private func mistakesCard(_ review: WeeklyReview) -> some View {
        if !review.lowActivity, !review.topMistakes.isEmpty {
            Card {
                Overline(text: "Top recurring mistakes", systemImage: "exclamationmark.triangle")
                ForEach(Array(review.topMistakes.enumerated()), id: \.offset) { index, mistake in
                    VStack(alignment: .leading, spacing: Space.s1) {
                        Text("\(index + 1). \(mistake.title) · \(mistake.count)×").font(.toeflyBodyStrong)
                        if let example = mistake.example {
                            Text("“\(example.wrong)” → “\(example.right)”").font(.toeflyCaption.italic())
                        }
                        Text(mistake.advice).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                        ForEach(mistake.units, id: \.self) { unit in
                            Label(unit, systemImage: "text.book.closed").font(.toeflyCaption)
                                .foregroundStyle(Color.toefly.link)
                        }
                    }
                    .foregroundStyle(Color.toefly.ink)
                    .accessibilityElement(children: .combine)
                }
            }
            .accessibilityIdentifier("weekly-mistakes")
        }
    }

    @ViewBuilder private func focusCard(_ review: WeeklyReview) -> some View {
        if !review.focus.isEmpty {
            Card {
                Overline(text: "Focus for Week \(review.weekNo + 1)", systemImage: "scope")
                ForEach(Array(review.focus.enumerated()), id: \.offset) { _, focus in
                    VStack(alignment: .leading, spacing: 2) {
                        Text(focus.title).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                        Text(focus.why).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                    }
                    .accessibilityElement(children: .combine)
                }
            }
        }
    }
}
