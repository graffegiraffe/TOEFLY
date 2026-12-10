import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// A week of a student (docs/07-ux-ui.md §5.23 on iOS): the tasks by day; a draft shows why the week is built this
/// way, the countdown in the toolbar and "Approve week" with an optional note (AC-23.02.2). The week is edited on the
/// web.
struct TutorWeekView: View {
    @Bindable var model: TutorWeekViewModel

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
        }
        .navigationTitle(model.title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if model.isDraft {
                ToolbarItem(placement: .topBarTrailing) {
                    WeekCountdown(model: model)
                }
            }
        }
        .task { await model.load() }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("tutor-week")
    }

    @ViewBuilder private var content: some View {
        switch model.loadState {
        case .loading:
            Skeleton(height: 120)
            Skeleton(height: 240)
        case let .failed(error):
            ErrorState(error: error) { Task { await model.load() } }
        case .loaded:
            Text("\(model.studentName) · \(model.title)")
                .font(.toeflyTitle3)
                .foregroundStyle(Color.toefly.ink)
                .accessibilityAddTraits(.isHeader)
                .accessibilityIdentifier("tutor-week-title")
            if model.approved {
                Banner(kind: .info, text: "Week approved. Your student sees it now.", systemImage: "checkmark.circle")
                    .accessibilityIdentifier("tutor-week-approved")
            }
            if let rationale = model.week?.rationale, model.isDraft {
                Card {
                    Overline(text: "Why this week (AI)", systemImage: "sparkles")
                    Text(rationale).font(.toeflyBody).foregroundStyle(Color.toefly.ink)
                }
            }
            if model.isDraft {
                approval
            }
            ForEach(model.days) { day in
                DayCard(day: day)
            }
            Text("To add, move or remove tasks, open this week on the web.")
                .font(.toeflyCaption)
                .foregroundStyle(Color.toefly.inkMuted)
        }
    }

    private var approval: some View {
        Card {
            Text("Note to your student (optional)").font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            TextField("Great work last week — more speaking now.", text: $model.note, axis: .vertical)
                .lineLimit(2 ... 5)
                .font(.toeflyBody)
                .padding(Space.s3)
                .background(Color.toefly.surfaceSunken, in: .rect(cornerRadius: Radius.sm))
                .accessibilityLabel("Note to your student")
                .accessibilityIdentifier("tutor-week-note")
            if model.noteTooLong {
                Text("The note is longer than 1000 characters.").font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.danger)
            }
            if let error = model.error {
                Text(error.message).font(.toeflyCaption).foregroundStyle(Color.toefly.danger)
            }
            Button {
                Task { await model.approve() }
            } label: {
                ButtonLabel(title: "Approve week", systemImage: "checkmark", isLoading: model.approving)
            }
            .buttonStyle(.toefly(.primary, block: true))
            .disabled(model.noteTooLong || model.approving)
            .accessibilityIdentifier("tutor-week-approve")
        }
    }
}

/// "31:12:40" in the toolbar, ticking every second; warning under 6 hours.
private struct WeekCountdown: View {
    let model: TutorWeekViewModel

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { context in
            if let text = model.countdown(at: context.date) {
                Label(text, systemImage: "timer")
                    .labelStyle(.titleAndIcon)
                    .font(.toeflyCaption.weight(.semibold).monospacedDigit())
                    .foregroundStyle(urgent(at: context.date) ? Color.toefly.warning : Color.toefly.ink)
                    .accessibilityLabel("Publishes automatically in \(text)")
                    .accessibilityIdentifier("tutor-week-countdown")
            }
        }
    }

    private func urgent(at date: Date) -> Bool {
        model.deadline.map { Countdown.isUrgent(until: $0, now: date) } ?? false
    }
}

private struct DayCard: View {
    let day: TutorWeekViewModel.Day

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text(day.title.uppercased()).font(.toeflyOverline).foregroundStyle(Color.toefly.inkMuted)
                Spacer()
                Text("\(day.minutes) min").font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            }
            .padding(.bottom, Space.s1)
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isHeader)
            ForEach(day.tasks) { task in
                WeekTaskRow(task: task)
            }
        }
        .padding(Space.s4)
        .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.lg))
        .overlay { RoundedRectangle(cornerRadius: Radius.lg).strokeBorder(Color.toefly.border) }
    }
}
