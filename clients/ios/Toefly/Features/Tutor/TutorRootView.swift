import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// The tutor workspace (docs/07-ux-ui.md §4.3, phase 12e): one stack without tabs, the students dashboard at the root,
/// the profile sheet from the avatar.
struct TutorRootView: View {
    @Bindable var app: AppModel

    var body: some View {
        NavigationStack(path: $app.tutorPath) {
            if let dashboard = app.tutorDashboard {
                TutorDashboardView(model: dashboard)
                    .toolbar { toolbar }
                    .navigationDestination(for: TutorRoute.self) { TutorRouteView(app: app, route: $0) }
            }
        }
        // The profile a link asked for opens once the center is gone (`sheetDismissed`).
        .sheet(
            isPresented: $app.isProfilePresented,
            onDismiss: { app.sheetDismissed() },
            content: { NavigationStack { ProfileView(app: app) } },
        )
        .sheet(
            isPresented: $app.isNotificationsPresented,
            onDismiss: { app.sheetDismissed() },
            content: { NotificationsHost(app: app) },
        )
    }

    @ToolbarContentBuilder private var toolbar: some ToolbarContent {
        if app.notificationServices != nil {
            ToolbarItem(placement: .topBarTrailing) {
                NotificationBell(app: app)
            }
        }
        ToolbarItem(placement: .topBarTrailing) {
            NavigationLink(value: TutorRoute.invitations) {
                Label("Invite students", systemImage: "person.badge.plus")
            }
            .accessibilityIdentifier("tutor-invite")
        }
        ToolbarItem(placement: .topBarTrailing) {
            Button {
                app.isProfilePresented = true
            } label: {
                Avatar(initials: app.profile?.initials ?? "", size: 32)
            }
            .accessibilityLabel("Profile and settings")
            .accessibilityIdentifier("profile-button")
        }
    }
}

/// A screen of the tutor's stack; each keeps its model in `@State`.
struct TutorRouteView: View {
    let app: AppModel
    let route: TutorRoute

    var body: some View {
        switch route {
        case let .student(studentId):
            TutorStudentScreen(app: app, studentId: studentId)
        case let .week(weekId, _, studentName):
            TutorWeekScreen(app: app, weekId: weekId, studentName: studentName)
        case let .submission(submissionId, studentId):
            TutorSubmissionScreen(app: app, submissionId: submissionId, studentId: studentId)
        case .invitations:
            InvitationsScreen(app: app)
        }
    }
}

private struct TutorStudentScreen: View {
    @State private var model: TutorStudentViewModel?

    init(app: AppModel, studentId: UUID) {
        _model = State(initialValue: app.tutorStudentModel(studentId))
    }

    var body: some View {
        if let model {
            TutorStudentView(model: model)
        }
    }
}

private struct TutorWeekScreen: View {
    @State private var model: TutorWeekViewModel?

    init(app: AppModel, weekId: UUID, studentName: String) {
        _model = State(initialValue: app.tutorWeekModel(weekId: weekId, studentName: studentName))
    }

    var body: some View {
        if let model {
            TutorWeekView(model: model)
        }
    }
}

private struct TutorSubmissionScreen: View {
    @State private var model: TutorSubmissionViewModel?

    init(app: AppModel, submissionId: UUID, studentId: UUID) {
        _model = State(initialValue: app.tutorSubmissionModel(submissionId: submissionId, studentId: studentId))
    }

    var body: some View {
        if let model {
            TutorSubmissionView(model: model)
        }
    }
}

private struct InvitationsScreen: View {
    @State private var model: InvitationsViewModel?

    init(app: AppModel) {
        _model = State(initialValue: app.invitationsModel())
    }

    var body: some View {
        if let model {
            InvitationsView(model: model)
        }
    }
}
