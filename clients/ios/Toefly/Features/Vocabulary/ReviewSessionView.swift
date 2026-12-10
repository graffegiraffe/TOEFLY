import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// The FSRS review session (docs/07-ux-ui.md §5.14, US-15.03): one card at a time, "Show answer", Again, Hard, Good
/// and Easy with the interval under each, "7 of 12", and "12 reviewed · next in 6 h". A swipe to the right is Good and
/// to the left Again; the buttons stay the main way, and VoiceOver offers both as actions.
struct ReviewSessionView: View {
    let model: ReviewSessionViewModel

    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var drag: CGFloat = 0

    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s4) {
                    content
                }
                .padding(.horizontal, Space.s4)
                .padding(.bottom, Space.s8)
                .frame(maxWidth: 520)
                .frame(maxWidth: .infinity)
            }
        }
        .navigationTitle("Vocabulary review")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.hidden, for: .tabBar)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("review-session")
        .task {
            if model.stage == .loading {
                await model.start()
            }
        }
    }

    @ViewBuilder private var content: some View {
        switch model.stage {
        case .loading:
            Skeleton(height: 280)
        case let .failed(error):
            ErrorState(error: error) { Task { await model.retry() } }
        case .summary:
            summary
        case .reviewing:
            if let card = model.card {
                HStack {
                    Text("Vocabulary review").font(.toeflyTitle3).foregroundStyle(Color.toefly.ink)
                    Spacer(minLength: Space.s2)
                    Text(model.progressText)
                        .font(.toeflyCaption.weight(.semibold))
                        .foregroundStyle(Color.toefly.inkMuted)
                        .accessibilityIdentifier("review-progress")
                }
                ProgressBar(value: model.progress * 100, label: "Vocabulary review", thin: true)
                cardView(card)
                if let error = model.gradeError {
                    Text(error.message).font(.toeflyCaption).foregroundStyle(Color.toefly.danger)
                }
                if model.revealed {
                    grades(card)
                } else {
                    Button("Show answer") { model.reveal() }
                        .buttonStyle(.toefly(.primary, size: .lg, block: true))
                        .accessibilityIdentifier("review-show")
                }
            }
        }
    }

    private func cardView(_ card: ReviewCard) -> some View {
        VStack(alignment: .leading, spacing: Space.s4) {
            CardFront(card: card)
            if model.revealed {
                Divider().overlay(Color.toefly.border)
                CardBack(card: card)
            }
        }
        .padding(Space.s6)
        .frame(maxWidth: .infinity, minHeight: 240, alignment: .topLeading)
        .background(Color.toefly.surfaceTask, in: .rect(cornerRadius: 20))
        .overlay { RoundedRectangle(cornerRadius: 20).strokeBorder(Color.toefly.border) }
        .offset(x: drag)
        .rotationEffect(.degrees(reduceMotion ? 0 : Double(drag) / 40))
        .gesture(
            DragGesture(minimumDistance: 24)
                .onChanged { drag = $0.translation.width }
                .onEnded { value in
                    let width = value.translation.width
                    withAnimation(Motion.fast) { drag = 0 }
                    if abs(width) > 90 {
                        Task { await model.swipe(right: width > 0) }
                    }
                },
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("review-card")
        .accessibilityAction(named: "Good") { Task { await swipeAction(right: true) } }
        .accessibilityAction(named: "Again") { Task { await swipeAction(right: false) } }
    }

    private func swipeAction(right: Bool) async {
        if !model.revealed {
            model.reveal()
        }
        await model.swipe(right: right)
    }

    private func grades(_ card: ReviewCard) -> some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 110), spacing: Space.s2)], spacing: Space.s2) {
            ForEach(Rating.allCases, id: \.self) { rating in
                let seconds = card.intervals.seconds(rating)
                Button {
                    Task { await model.grade(rating) }
                } label: {
                    VStack(spacing: 2) {
                        Text(rating.label).font(.toeflyBodyStrong)
                        Text(VocabularyText.interval(seconds))
                            .font(.toeflyCaption)
                            .foregroundStyle(Color.toefly.inkMuted)
                    }
                    .foregroundStyle(color(rating))
                    .frame(maxWidth: .infinity, minHeight: 52)
                    .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.base))
                    .overlay { RoundedRectangle(cornerRadius: Radius.base).strokeBorder(Color.toefly.border) }
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .disabled(model.grading)
                .accessibilityLabel(rating.label)
                .accessibilityValue("Next review \(VocabularyText.spokenInterval(seconds))")
                .accessibilityIdentifier("review-grade-\(rating.rawValue.lowercased())")
            }
        }
    }

    private func color(_ rating: Rating) -> Color {
        switch rating {
        case .again: Color.toefly.danger
        case .hard: Color.toefly.warning
        case .good: Color.toefly.accentOnSoft
        case .easy: Color.toefly.link
        }
    }

    private var summary: some View {
        Card(large: true) {
            Image(systemName: "checkmark.seal.fill")
                .font(.system(size: 44))
                .foregroundStyle(Color.toefly.accent)
                .frame(maxWidth: .infinity)
                .accessibilityHidden(true)
            Text(model.summaryTitle ?? "")
                .font(.toeflyTitle2)
                .foregroundStyle(Color.toefly.ink)
                .frame(maxWidth: .infinity)
                .accessibilityAddTraits(.isHeader)
            Text(model.summaryText ?? "")
                .font(.toeflyBodyLarge)
                .foregroundStyle(Color.toefly.ink)
                .frame(maxWidth: .infinity)
                .accessibilityIdentifier("review-summary")
            Button("Back to vocabulary") { dismiss() }
                .buttonStyle(.toefly(.primary, block: true))
                .accessibilityIdentifier("review-done")
        }
        .multilineTextAlignment(.center)
    }
}

/// The question side: the word, its definition, or the sentence with a gap (AC-15.03.2).
private struct CardFront: View {
    let card: ReviewCard

    var body: some View {
        switch card.format {
        case .definitionToWord where card.data.definition != nil:
            VStack(alignment: .leading, spacing: Space.s2) {
                Overline(text: "Which word means")
                Text(card.data.definition ?? "").font(.toeflyTitle3).foregroundStyle(Color.toefly.ink)
                    .accessibilityIdentifier("card-front")
            }
        case .cloze where VocabularyText.cloze(card.contextSentence, lemma: card.lemma) != nil:
            let cut = VocabularyText.cloze(card.contextSentence, lemma: card.lemma)
            VStack(alignment: .leading, spacing: Space.s2) {
                Overline(text: "Fill the gap")
                Text("\(cut?.before ?? "")_____\(cut?.after ?? "")")
                    .font(.toeflyTitle3)
                    .foregroundStyle(Color.toefly.ink)
                    .accessibilityLabel("\(cut?.before ?? "") blank \(cut?.after ?? "")")
                    .accessibilityIdentifier("card-front")
            }
        default:
            VStack(alignment: .leading, spacing: Space.s1) {
                Text(card.lemma).font(.toeflyTitle1).foregroundStyle(Color.toefly.ink)
                    .accessibilityIdentifier("card-front")
                if let pos = card.data.partOfSpeech {
                    Text(pos).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                }
                if let sentence = card.contextSentence {
                    Text(sentence).font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
                }
            }
        }
    }
}

/// The answer side: the word with IPA, the definition, the Russian translation and the example.
private struct CardBack: View {
    let card: ReviewCard

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s2) {
            if card.format != .wordToDefinition {
                HStack(alignment: .firstTextBaseline, spacing: Space.s2) {
                    Text(card.lemma).font(.toeflyTitle2).foregroundStyle(Color.toefly.ink)
                    if let ipa = card.data.ipa {
                        Text(ipa).font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
                    }
                }
            } else if let ipa = card.data.ipa {
                Text(ipa).font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
            }
            if card.format != .definitionToWord {
                Text(card.data.definition ?? "The definition is on its way.")
                    .font(.toeflyBodyLarge)
                    .foregroundStyle(Color.toefly.ink)
            }
            if let translation = card.data.translation {
                Text(translation).font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
            }
            if card.format == .cloze, let sentence = card.contextSentence {
                Text(sentence).font(.toeflyBody).italic().foregroundStyle(Color.toefly.inkMuted)
            } else if let example = card.data.example {
                Text(example).font(.toeflyBody).italic().foregroundStyle(Color.toefly.inkMuted)
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("card-back")
    }
}
