import Foundation
import Observation
import ToeflyCore

/// The week report of Toefly Tutor (docs/07-ux-ui.md §5.11, US-18.01).
@MainActor
@Observable
public final class WeeklyReviewViewModel {
    public enum State: Equatable {
        case loading, ready, notReady, failed(APIError)
    }

    public let weekId: UUID
    public let weekNo: Int
    public private(set) var state: State = .loading
    public private(set) var review: WeeklyReview?

    private let repository: any TutorRepository

    public init(weekId: UUID, weekNo: Int, review: WeeklyReview? = nil, repository: any TutorRepository) {
        self.weekId = weekId
        self.weekNo = weekNo
        self.review = review
        self.repository = repository
        if review != nil {
            state = .ready
        }
    }

    public var title: String {
        "Week \(weekNo) review"
    }

    public func load() async {
        do {
            review = try await repository.weeklyReview(weekId: weekId)
            state = review == nil ? .notReady : .ready
        } catch {
            state = .failed(error)
        }
    }

    /// "14 of 16 tasks · 4 h 10 min".
    public var doneText: String? {
        guard let review else { return nil }
        let tasks = "\(review.tasksDone) of \(review.tasksTotal) tasks"
        return review.activeMinutes.map { "\(tasks) · \(Self.minutes($0))" } ?? tasks
    }

    /// "Overall 4.5 (+0.5)".
    public var overallText: String? {
        guard let band = review?.overallBand else { return nil }
        let delta = review?.overallDelta.flatMap { abs($0) < 0.05 ? nil : $0 }
        return "Overall \(WritingText.score(band))" + (delta.map { " (\(WritingText.delta($0)))" } ?? "")
    }

    public func sectionPercent(_ stats: WeeklyReview.SectionStats) -> Double {
        stats.tasksTotal > 0 ? Double(stats.tasksDone) / Double(stats.tasksTotal) : 0
    }

    /// "4 h 10 min", "45 min".
    static func minutes(_ total: Int) -> String {
        let hours = total / 60
        let rest = total % 60
        if hours == 0 {
            return "\(rest) min"
        }
        return rest == 0 ? "\(hours) h" : "\(hours) h \(rest) min"
    }

    /// Section names of the stats in title case.
    public func sectionTitle(_ section: String) -> String {
        WeekSection(rawValue: section)?.label ?? section.capitalized
    }
}
