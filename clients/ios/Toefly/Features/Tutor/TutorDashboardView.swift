import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// Students dashboard (docs/07-ux-ui.md §5.21, US-22.05): seats, "Needs attention", the filters and a card per student
/// with the current week and the countdown of a draft.
struct TutorDashboardView: View {
    @Bindable var model: TutorDashboardViewModel

    var body: some View {
        ZStack {
            MeshBackground(variant: .app)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s4) {
                    content
                }
                .padding(.horizontal, Space.s4)
                .padding(.bottom, Space.s8)
                .frame(maxWidth: 720)
                .frame(maxWidth: .infinity)
            }
            .refreshable { await model.load() }
        }
        .navigationTitle("Students")
        .task { await model.load() }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("tutor-dashboard")
    }

    @ViewBuilder private var content: some View {
        switch model.loadState {
        case .loading:
            Skeleton(height: 96)
            Skeleton(height: 96)
        case let .failed(error):
            ErrorState(error: error) { Task { await model.load() } }
        case .loaded:
            Text(model.title)
                .font(.toeflyBodyStrong)
                .foregroundStyle(Color.toefly.inkMuted)
                .accessibilityIdentifier("tutor-seats")
            if let attention = model.attention {
                Banner(kind: .warning, text: attention, systemImage: "exclamationmark.triangle")
                    .accessibilityIdentifier("tutor-attention")
            }
            if model.isEmpty {
                EmptyState(
                    systemImage: "person.2",
                    title: "No students yet",
                    text: "Invite your students with a code or a link.",
                ) {
                    NavigationLink(value: TutorRoute.invitations) {
                        ButtonLabel(title: "Invite students", systemImage: "person.badge.plus")
                    }
                    .buttonStyle(.toefly(.primary))
                    .accessibilityIdentifier("tutor-empty-invite")
                }
            } else {
                filters
                ForEach(model.visibleRows) { row in
                    NavigationLink(value: TutorRoute.student(row.student.id)) {
                        StudentCard(row: row, model: model)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("tutor-student-\(row.student.displayName)")
                }
            }
        }
    }

    private var filters: some View {
        Picker("Filter", selection: $model.filter) {
            ForEach(TutorDashboardViewModel.Filter.allCases, id: \.self) { Text($0.title).tag($0) }
        }
        .pickerStyle(.segmented)
        .accessibilityIdentifier("tutor-filter")
    }
}

/// A student: initials, name, the current week with its progress and the draft with its countdown.
private struct StudentCard: View {
    let row: TutorDashboardViewModel.Row
    let model: TutorDashboardViewModel

    var body: some View {
        HStack(alignment: .top, spacing: Space.s3) {
            Avatar(initials: row.student.initials, size: 40)
            VStack(alignment: .leading, spacing: Space.s1) {
                Text(row.student.displayName).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                if let current = row.current {
                    Text("Week \(current.weekNo) · \(TutorWeeks.status(current))")
                        .font(.toeflyCaption)
                        .foregroundStyle(Color.toefly.inkMuted)
                    ProgressBar(
                        value: current.progressPercent ?? 0,
                        label: "Week \(current.weekNo) progress",
                        thin: true,
                    )
                } else {
                    Text("No week yet").font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                }
                if let draft = row.draft {
                    DraftCountdown(draft: draft, model: model)
                }
            }
            Spacer(minLength: 0)
            Image(systemName: "chevron.forward")
                .font(.caption.weight(.semibold))
                .foregroundStyle(Color.toefly.inkSubtle)
                .accessibilityHidden(true)
        }
        .padding(Space.s4)
        .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.lg))
        .overlay { RoundedRectangle(cornerRadius: Radius.lg).strokeBorder(Color.toefly.border) }
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}

/// "Week 4 draft · Auto-publishes in 31:12:40", ticking every second; warning under 6 hours.
private struct DraftCountdown: View {
    let draft: PendingApproval
    let model: TutorDashboardViewModel

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { context in
            let urgent = Countdown.isUrgent(until: draft.approvalDeadline, now: context.date)
            Label {
                Text("Week \(draft.weekNo) draft · \(model.countdown(draft, at: context.date))")
                    .monospacedDigit()
            } icon: {
                Image(systemName: "timer")
            }
            .font(.toeflyCaption.weight(.semibold))
            .foregroundStyle(urgent ? Color.toefly.warning : Color.toefly.accentOnSoft)
            .accessibilityLabel(
                "Week \(draft.weekNo) draft awaits approval. Publishes automatically in "
                    + Countdown.spoken(until: draft.approvalDeadline, now: context.date),
            )
        }
    }
}
