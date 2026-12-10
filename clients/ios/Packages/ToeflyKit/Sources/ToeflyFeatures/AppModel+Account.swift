import Foundation
import ToeflyCore

// MARK: The tutor workspace (phase 12e)

public extension AppModel {
    func tutorStudentModel(_ studentId: UUID) -> TutorStudentViewModel? {
        guard let tutor else { return nil }
        let model = TutorStudentViewModel(studentId: studentId, services: tutor, now: now)
        model.onRemoved = { [weak self] in
            guard let self else { return }
            tutorPath = []
            Task { await self.tutorDashboard?.load() }
        }
        return model
    }

    func tutorWeekModel(weekId: UUID, studentName: String) -> TutorWeekViewModel? {
        guard let tutor else { return nil }
        let model = TutorWeekViewModel(weekId: weekId, studentName: studentName, services: tutor, now: now)
        model.onApproved = { [weak self] in
            Task { await self?.tutorDashboard?.load() }
        }
        return model
    }

    func tutorSubmissionModel(submissionId: UUID, studentId: UUID) -> TutorSubmissionViewModel? {
        guard let tutor, let learning else { return nil }
        return TutorSubmissionViewModel(
            submissionId: submissionId,
            studentId: studentId,
            assessment: learning.assessment,
            content: learning.content,
            classroom: tutor.classroom,
            now: now,
        )
    }

    func invitationsModel() -> InvitationsViewModel? {
        tutor.map { InvitationsViewModel(classroom: $0.classroom) }
    }
}

// MARK: Plans, the App Store and the paywall (phase 12e)

public extension AppModel {
    func billingModel() -> BillingViewModel? {
        guard let billing else { return nil }
        let model = BillingViewModel(
            services: billing,
            userId: profile?.id,
            isTutor: profile?.roles.contains(.tutor) == true,
        )
        model.purchase.onPurchased = { [weak self, weak model] _ in
            self?.purchased()
            Task { await model?.load() }
        }
        return model
    }

    /// The paywall of a missing right; without the billing services nothing opens.
    func openPaywall(_ reason: Entitlement) {
        guard billing != nil else { return }
        isTutorPresented = false
        paywall = PaywallRequest(reason: reason)
    }

    func paywallModel(_ request: PaywallRequest) -> PaywallViewModel? {
        guard let billing else { return nil }
        let model = PaywallViewModel(reason: request.reason, services: billing, userId: profile?.id)
        model.purchase.onPurchased = { [weak self] _ in self?.purchased() }
        return model
    }

    /// AC-27.04.3: transactions left unfinished and the updates of the App Store go to billing-service.
    internal func observeTransactions() {
        guard let billing, transactions == nil else { return }
        let observer = TransactionObserver(services: billing)
        observer.onChange = { [weak self] in self?.purchased() }
        transactions = observer
        observer.start()
    }

    /// New rights: the weeks, Today and Home read them again (the locked week opens, AC-27.03.2 on iOS).
    internal func purchased() {
        Task {
            await home?.load()
            await today?.load()
            await weeks?.load()
        }
    }
}
