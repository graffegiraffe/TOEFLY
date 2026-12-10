import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// The score report (docs/07-ux-ui.md §5.4 Result, §5.12 Results; US-03.02, US-12.03): the overall band with CEFR and
/// the comparable 0–120, the four sections, "Scoring in progress" while Writing or Speaking is checked (the screen
/// reads the result again every 5 s), and the change since the last exam or the diagnostic.
struct ExamResultView: View {
    let model: ExamResultViewModel
    let goToPlan: () -> Void

    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s4) {
                    content
                }
                .padding(.horizontal, Space.s4)
                .padding(.bottom, 96)
                .frame(maxWidth: 720)
                .frame(maxWidth: .infinity)
            }
        }
        .navigationTitle(model.kind == .diagnostic ? "Diagnostic" : "Mock exam")
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("exam-result")
        .task {
            await model.load()
            while model.isPolling, !Task.isCancelled {
                try? await Task.sleep(for: .seconds(ExamResultViewModel.pollSeconds))
                await model.load()
            }
        }
    }

    @ViewBuilder private var content: some View {
        switch model.loadState {
        case .loading:
            Skeleton(height: 160)
            Skeleton(height: 220)
        case let .failed(error):
            ErrorState(error: error) { Task { await model.load() } }
        case .abandoned:
            EmptyState(
                systemImage: "xmark.circle",
                title: "No result",
                text: "This session ended before the finish, so it has no result.",
            )
        case .loaded:
            if let report = model.report {
                Text(model.title)
                    .font(.toeflyTitle1)
                    .foregroundStyle(Color.toefly.ink)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("result-title")
                overall(report)
                if report.pending {
                    Banner(
                        kind: .info,
                        text: "Writing and Speaking are scored by AI, usually in 2–3 minutes. "
                            + "This page updates by itself.",
                        systemImage: "hourglass",
                    )
                    .accessibilityIdentifier("result-scoring")
                }
                VStack(spacing: Space.s2) {
                    ForEach(report.rows, id: \.section) { SectionResultRow(row: $0) }
                }
                if let comparison = model.comparisonText {
                    Label(comparison, systemImage: "arrow.up.right")
                        .font(.toeflyBodyStrong)
                        .foregroundStyle(Color.toefly.primary)
                        .accessibilityIdentifier("result-comparison")
                }
                buttons
            }
        }
    }

    private func overall(_ report: ExamReport) -> some View {
        Card(large: true) {
            // At the accessibility sizes the score goes under the ring: beside it, it had a word per line.
            let layout = dynamicTypeSize.isAccessibilitySize
                ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.s3))
                : AnyLayout(HStackLayout(alignment: .center, spacing: Space.s4))
            layout {
                ProgressRing(fraction: (report.overall ?? 0) / 6, diameter: 88, dashedTrack: report.overall == nil) {
                    Text(report.overall.map(Band.format) ?? "—").font(.toeflyTitle2.monospacedDigit())
                }
                .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: Space.s1) {
                    if let overall = report.overall {
                        Text("Overall \(Band.format(overall))")
                            .font(.toeflyTitle3)
                            .foregroundStyle(Color.toefly.ink)
                            .accessibilityIdentifier("result-overall")
                        Text(detail(report))
                            .font(.toeflyBody)
                            .foregroundStyle(Color.toefly.inkMuted)
                    } else {
                        Text("Scoring in progress")
                            .font(.toeflyTitle3)
                            .foregroundStyle(Color.toefly.ink)
                            .accessibilityIdentifier("result-overall")
                    }
                    Text(model.estimateText).font(.toeflyMicro).foregroundStyle(Color.toefly.accentOnSoft)
                }
            }
            if report.comparable != nil {
                Text("Comparable score (reference until January 2028)")
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private func detail(_ report: ExamReport) -> String {
        var parts = report.cefr.map { ["CEFR \($0)"] } ?? []
        if let comparable = report.comparable {
            parts.append("≈ \(comparable) of 120")
        }
        return parts.joined(separator: " · ")
    }

    private var buttons: some View {
        VStack(spacing: Space.s2) {
            if model.kind == .diagnostic {
                Button(action: goToPlan) { ButtonLabel(title: "Go to your plan", systemImage: "calendar") }
                    .buttonStyle(.toefly(.primary, block: true))
                    .accessibilityIdentifier("result-plan")
            }
            Button("Done") { dismiss() }
                .buttonStyle(.toefly(.ghost, block: true))
                .accessibilityIdentifier("result-done")
        }
    }
}

/// A section of the report: band and CEFR, the raw score, the second module reached (AC-12.02.2), or Pending.
private struct SectionResultRow: View {
    let row: ExamReport.Row

    var body: some View {
        HStack(alignment: .top, spacing: Space.s3) {
            IconBox(systemImage: WeekSectionStyle.symbol(row.section.weekSection))
            VStack(alignment: .leading, spacing: 2) {
                Text(row.section.label).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                if let raw = row.raw {
                    Text(raw).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                }
                if let level = row.level {
                    Text(level == .upper ? "Second module: upper" : "Second module: lower")
                        .font(.toeflyCaption)
                        .foregroundStyle(Color.toefly.inkMuted)
                }
            }
            Spacer(minLength: Space.s2)
            VStack(alignment: .trailing, spacing: 2) {
                Text(value).font(.toeflyTitle3.monospacedDigit()).foregroundStyle(Color.toefly.ink)
                if let cefr = row.cefr {
                    Text(cefr).font(.toeflyCaption.weight(.semibold)).foregroundStyle(Color.toefly.accentOnSoft)
                }
            }
        }
        .padding(Space.s3)
        .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.base))
        .overlay { RoundedRectangle(cornerRadius: Radius.base).strokeBorder(Color.toefly.border) }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("result-row-\(row.section.rawValue.lowercased())")
    }

    private var value: String {
        switch row.state {
        case .scored: row.bandText
        case .pending: "Pending"
        case .skipped: "Skipped"
        }
    }
}

/// Mock exams in Library (docs/07-ux-ui.md §5.12): the unfinished session, the start and the results.
struct ExamListView: View {
    let model: ExamListViewModel
    let resume: (ExamSession) -> Void

    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s4) {
                    Text("A full adaptive exam with strict timers and a score report, about 1 h 25 min.")
                        .font(.toeflyBody)
                        .foregroundStyle(Color.toefly.inkMuted)
                    content
                }
                .padding(.horizontal, Space.s4)
                .padding(.bottom, 96)
                .frame(maxWidth: 720)
                .frame(maxWidth: .infinity)
            }
            .refreshable { await model.load() }
        }
        .navigationTitle("Mock exams")
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("exam-list")
        .task { await model.load() }
    }

    @ViewBuilder private var content: some View {
        switch model.loadState {
        case .loading:
            Skeleton(height: 72)
            Skeleton(height: 72)
        case let .failed(error):
            ErrorState(error: error) { Task { await model.load() } }
        case .loaded:
            if let active = model.active {
                Card(large: true) {
                    Text("You have an unfinished \(active.kind.label.lowercased())")
                        .font(.toeflyTitle3)
                        .foregroundStyle(Color.toefly.ink)
                    Button("Continue") { resume(active) }
                        .buttonStyle(.toefly(.primary, block: true))
                        .accessibilityIdentifier("exam-list-resume")
                }
            } else {
                NavigationLink(value: AppRoute.examIntro(kind: .mockExam, weekTaskId: nil)) {
                    ButtonLabel(title: "Start a mock exam", systemImage: "play.fill")
                }
                .buttonStyle(.toefly(.primary, block: true))
                .accessibilityIdentifier("exam-list-start")
            }
            Overline(text: "Results")
            if model.results.isEmpty {
                Text("No results yet. Your mock exams and diagnostic appear here.")
                    .font(.toeflyBody)
                    .foregroundStyle(Color.toefly.inkMuted)
            }
            ForEach(model.results, id: \.sessionId) { result in
                NavigationLink(value: AppRoute.examResult(sessionId: result.sessionId)) {
                    HStack(spacing: Space.s3) {
                        IconBox(systemImage: result.kind == .diagnostic ? "stethoscope" : "doc.text.magnifyingglass")
                        Text(ExamListViewModel.title(result)).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                        Spacer(minLength: Space.s2)
                        Text(ExamListViewModel.summary(result))
                            .font(.toeflyBodyStrong.monospacedDigit())
                            .foregroundStyle(Color.toefly.accentOnSoft)
                        Image(systemName: "chevron.forward")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(Color.toefly.inkSubtle)
                            .accessibilityHidden(true)
                    }
                    .padding(Space.s3)
                    .frame(minHeight: 44)
                    .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.base))
                    .overlay { RoundedRectangle(cornerRadius: Radius.base).strokeBorder(Color.toefly.border) }
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("exam-result-row")
            }
        }
    }
}
