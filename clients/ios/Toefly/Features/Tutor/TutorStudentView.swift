import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// Student card (docs/07-ux-ui.md §5.22, US-22.06): the student, the weeks with the drafts, the Writing work and
/// "Remove student" (AC-22.07.1).
struct TutorStudentView: View {
    @Bindable var model: TutorStudentViewModel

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
        .navigationTitle(model.title)
        .navigationBarTitleDisplayMode(.inline)
        .task { await model.load() }
        .alert("Remove \(model.title)?", isPresented: $model.isConfirmingRemove) {
            Button("Remove student", role: .destructive) { Task { await model.remove() } }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("The seat becomes free. The student keeps their weeks and work and continues without you.")
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("tutor-student")
    }

    @ViewBuilder private var content: some View {
        switch model.loadState {
        case .loading:
            Skeleton(height: 80)
            Skeleton(height: 160)
        case let .failed(error):
            ErrorState(error: error) { Task { await model.load() } }
        case .loaded:
            header
            Picker("Section", selection: $model.tab) {
                ForEach(TutorStudentViewModel.Tab.allCases, id: \.self) { Text($0.title).tag($0) }
            }
            .pickerStyle(.segmented)
            .accessibilityIdentifier("tutor-student-tab")
            if model.tab == .weeks {
                weeks
            } else {
                submissions
            }
            if let error = model.error {
                Banner(kind: .danger, text: error.message)
            }
            Button("Remove student", role: .destructive) { model.isConfirmingRemove = true }
                .buttonStyle(.toefly(.ghost, block: true))
                .accessibilityIdentifier("tutor-remove")
        }
    }

    private var header: some View {
        Card(large: true) {
            HStack(spacing: Space.s3) {
                Avatar(initials: model.student?.initials ?? "", size: 48)
                VStack(alignment: .leading, spacing: 2) {
                    Text(model.title).font(.toeflyTitle3).foregroundStyle(Color.toefly.ink)
                    if let email = model.student?.email {
                        Text(email).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                    }
                    if let since = model.since {
                        Text(since).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                    }
                }
            }
            .accessibilityElement(children: .combine)
        }
    }

    @ViewBuilder private var weeks: some View {
        if model.weeks.isEmpty {
            Text("No weeks yet.").font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
        }
        ForEach(model.weeks) { week in
            NavigationLink(value: TutorRoute.week(
                weekId: week.id,
                studentId: model.studentId,
                studentName: model.title,
            )) {
                StudentWeekRow(week: week, draft: model.draft(of: week), now: model.now)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("tutor-week-\(week.weekNo)")
        }
    }

    @ViewBuilder private var submissions: some View {
        if model.submissions.isEmpty {
            Text("No Writing work yet.").font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
        }
        ForEach(model.submissions) { submission in
            NavigationLink(value: TutorRoute.submission(submissionId: submission.id, studentId: model.studentId)) {
                SubmissionRow(submission: submission)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("tutor-submission")
        }
    }
}

private struct StudentWeekRow: View {
    let week: WeekSummary
    let draft: PendingApproval?
    let now: @Sendable () -> Date

    var body: some View {
        HStack(spacing: Space.s3) {
            VStack(alignment: .leading, spacing: Space.s1) {
                Text("Week \(week.weekNo)").font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                Text(TutorWeeks.status(week)).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                if let draft {
                    Text("Auto-publishes in \(Countdown.text(until: draft.approvalDeadline, now: now()))")
                        .font(.toeflyCaption.weight(.semibold).monospacedDigit())
                        .foregroundStyle(Color.toefly.accentOnSoft)
                }
            }
            Spacer(minLength: Space.s2)
            if week.status == .awaitingTutorApproval {
                Pill(text: "Draft", systemImage: "timer", style: .accent)
            }
            Image(systemName: "chevron.forward")
                .font(.caption.weight(.semibold))
                .foregroundStyle(Color.toefly.inkSubtle)
                .accessibilityHidden(true)
        }
        .padding(Space.s3)
        .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.base))
        .overlay { RoundedRectangle(cornerRadius: Radius.base).strokeBorder(Color.toefly.border) }
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}

private struct SubmissionRow: View {
    let submission: StudentSubmission

    private var day: String {
        submission.createdAt.formatted(.dateTime.month(.abbreviated).day())
    }

    var body: some View {
        HStack(spacing: Space.s3) {
            IconBox(systemImage: WeekSectionStyle.symbol(.writing), size: 36)
            VStack(alignment: .leading, spacing: 2) {
                Text(submission.taskType.label).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                Text("Attempt \(submission.versionNo) · \(day)")
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
            }
            Spacer(minLength: Space.s2)
            if let score = submission.score {
                Text(score.formatted(.number.precision(.fractionLength(1))))
                    .font(.toeflyTitle3)
                    .foregroundStyle(Color.toefly.ink)
                    .accessibilityLabel("Score \(score.formatted(.number.precision(.fractionLength(1)))) of 5")
            }
        }
        .padding(Space.s3)
        .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.base))
        .overlay { RoundedRectangle(cornerRadius: Radius.base).strokeBorder(Color.toefly.border) }
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}
