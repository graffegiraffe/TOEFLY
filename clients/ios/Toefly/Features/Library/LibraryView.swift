import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// The root of the Library tab (docs/07-ux-ui.md §4.3): Mock exams, Vocabulary and the review of the day open in
/// 12d; grammar units, legacy practice and practice by task type come in a later update.
struct LibraryView: View {
    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s3) {
                    Overline(text: "Practice")
                    row(
                        .mockExams,
                        title: "Mock exams",
                        detail: "Full adaptive exams and your results",
                        symbol: "doc.text.magnifyingglass",
                        id: "library-mock-exams",
                    )
                    row(
                        .vocabularyReview(weekTaskId: nil),
                        title: "Vocabulary review",
                        detail: "The words due today",
                        symbol: "rectangle.on.rectangle.angled",
                        id: "library-review",
                    )
                    Overline(text: "Study")
                    row(
                        .vocabulary,
                        title: "Vocabulary",
                        detail: "Your words and the Collins units",
                        symbol: WeekSectionStyle.symbol(.vocabulary),
                        id: "library-vocabulary",
                    )
                    later("Grammar units", symbol: WeekSectionStyle.symbol(.grammar))
                    later("Legacy practice", symbol: "archivebox")
                    later("Practice by task type", symbol: "square.grid.2x2")
                }
                .padding(.horizontal, Space.s4)
                .padding(.bottom, 96)
                .frame(maxWidth: 720)
                .frame(maxWidth: .infinity)
            }
        }
        .navigationTitle("Library")
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("library")
    }

    private func row(_ route: AppRoute, title: String, detail: String, symbol: String, id: String) -> some View {
        NavigationLink(value: route) {
            HStack(spacing: Space.s3) {
                IconBox(systemImage: symbol, size: 44)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                    Text(detail).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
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
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(id)
    }

    private func later(_ title: String, symbol: String) -> some View {
        HStack(spacing: Space.s3) {
            IconBox(systemImage: symbol, size: 44)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.inkMuted)
                Text("Opens in a later update").font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            }
            Spacer(minLength: 0)
        }
        .padding(Space.s3)
        .background(Color.toefly.surfaceSunken, in: .rect(cornerRadius: Radius.lg))
        .accessibilityElement(children: .combine)
    }
}
