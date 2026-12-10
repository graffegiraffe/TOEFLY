import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// Vocabulary (docs/07-ux-ui.md §5.14, US-15.06): search, the chips, the rows with the FSRS dots and the source,
/// "Review 12 words", and the Collins units.
struct VocabularyListView: View {
    @Bindable var model: VocabularyListViewModel

    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s4) {
                    chips
                    if let review = model.reviewTitle {
                        NavigationLink(value: AppRoute.vocabularyReview(weekTaskId: nil)) {
                            ButtonLabel(title: review, systemImage: "rectangle.on.rectangle.angled")
                        }
                        .buttonStyle(.toefly(.primary, block: true))
                        .accessibilityIdentifier("vocabulary-review")
                    }
                    content
                }
                .padding(.horizontal, Space.s4)
                .padding(.bottom, 96)
                .frame(maxWidth: 720)
                .frame(maxWidth: .infinity)
            }
            .refreshable { await model.load() }
        }
        .navigationTitle("Vocabulary")
        .searchable(text: $model.query, prompt: "Search your words")
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("vocabulary")
        .task(id: model.query) {
            // Typing waits a moment before it asks the server (the web waits 250 ms too).
            if !model.query.isEmpty {
                try? await Task.sleep(for: .milliseconds(250))
            }
            guard !Task.isCancelled else { return }
            await model.load()
        }
    }

    private var chips: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: Space.s2) {
                ForEach(VocabularyListViewModel.Filter.allCases, id: \.self) { filter in
                    let selected = model.filter == filter
                    Button {
                        Task { await model.select(filter) }
                    } label: {
                        Text(model.title(filter))
                            .font(.toeflyCaption.weight(.semibold))
                            .foregroundStyle(selected ? Color.toefly.accentOnSoft : Color.toefly.inkMuted)
                            .padding(.horizontal, Space.s3)
                            .frame(minHeight: 36)
                            .background(selected ? Color.toefly.accentSoft : Color.toefly.surface, in: .capsule)
                            .overlay { Capsule().strokeBorder(selected ? Color.toefly.accent : Color.toefly.border) }
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(selected ? .isSelected : [])
                    .accessibilityIdentifier("vocabulary-filter-\(filter.rawValue)")
                }
            }
            .padding(.vertical, 2)
        }
    }

    @ViewBuilder private var content: some View {
        switch model.loadState {
        case .loading:
            Skeleton(height: 64)
            Skeleton(height: 64)
            Skeleton(height: 64)
        case let .failed(error):
            ErrorState(error: error) { Task { await model.load() } }
        case .loaded:
            if model.filter == .units {
                ForEach(model.wordSets) { set in
                    NavigationLink(value: AppRoute.wordSet(set.id)) {
                        WordSetCard(set: set)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("word-set-\(set.unitNo)")
                }
            } else if model.entries.isEmpty {
                EmptyState(
                    systemImage: WeekSectionStyle.symbol(.vocabulary),
                    title: model.emptyTitle,
                    text: model.emptyText ?? "",
                )
            } else {
                Text(model.totalText)
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
                    .accessibilityIdentifier("vocabulary-total")
                VStack(spacing: 0) {
                    ForEach(model.entries) { entry in
                        NavigationLink(value: AppRoute.word(entry.id)) {
                            WordRow(entry: entry)
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("word-\(entry.lemma)")
                        if entry.id != model.entries.last?.id {
                            Divider().overlay(Color.toefly.border)
                        }
                    }
                }
                .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.lg))
                .overlay { RoundedRectangle(cornerRadius: Radius.lg).strokeBorder(Color.toefly.border) }
            }
        }
    }
}

/// A word of the list: the lemma, the part of speech, a short definition, the source and the four stability dots.
private struct WordRow: View {
    let entry: VocabularyEntry

    var body: some View {
        HStack(alignment: .top, spacing: Space.s3) {
            VStack(alignment: .leading, spacing: 2) {
                HStack(alignment: .firstTextBaseline, spacing: Space.s2) {
                    Text(entry.lemma).font(.toeflyTitle3).foregroundStyle(Color.toefly.ink)
                    if let pos = entry.data.partOfSpeech {
                        Text(pos).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                    }
                }
                Text(entry.data.definition ?? "Definition on its way")
                    .font(.toeflyBody)
                    .foregroundStyle(Color.toefly.inkMuted)
                    .fixedSize(horizontal: false, vertical: true)
                if let source = entry.sourceText {
                    Text(source).font(.toeflyCaption).foregroundStyle(Color.toefly.inkSubtle)
                }
            }
            Spacer(minLength: Space.s2)
            StabilityDots(
                count: VocabularyText.stabilityDots(entry.status, stability: entry.card.stability),
                status: entry.card.suspended ? "Suspended" : entry.status.label,
            )
        }
        .padding(Space.s3)
        .frame(minHeight: 44)
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}

/// Four dots of FSRS stability (docs/07-ux-ui.md §5.14).
struct StabilityDots: View {
    let count: Int
    let status: String

    var body: some View {
        HStack(spacing: 3) {
            ForEach(0 ..< 4, id: \.self) { index in
                Circle()
                    .fill(index < count ? Color.toefly.primary : Color.toefly.ringTrack)
                    .frame(width: 7, height: 7)
            }
        }
        .padding(.top, Space.s2)
        .accessibilityElement()
        .accessibilityLabel(status)
        .accessibilityValue("\(count) of 4")
    }
}

/// A Collins unit card: the theme, the title and "20 words · 8 learned".
private struct WordSetCard: View {
    let set: WordSetSummary

    var body: some View {
        HStack(spacing: Space.s3) {
            IconBox(systemImage: "square.stack.3d.up", size: 44)
            VStack(alignment: .leading, spacing: 2) {
                Text("Unit \(set.unitNo) · \(set.title)").font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                Text(set.countsText).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            }
            Spacer(minLength: Space.s2)
            Image(systemName: "chevron.forward")
                .font(.caption.weight(.semibold))
                .foregroundStyle(Color.toefly.inkSubtle)
                .accessibilityHidden(true)
        }
        .padding(Space.s3)
        .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.lg))
        .overlay { RoundedRectangle(cornerRadius: Radius.lg).strokeBorder(Color.toefly.border) }
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}
