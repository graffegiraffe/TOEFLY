import {
  AccountApi,
  Configuration,
  ConsentsApi,
  OnboardingApi,
  PreferencesApi,
  PrivacyApi,
  ProfileApi,
  type Middleware,
} from './generated';
import {
  AdminApi as ContentAdminApi,
  AdminUnitsApi as ContentAdminUnitsApi,
  Configuration as ContentConfiguration,
  ItemSetsApi as ContentItemSetsApi,
  ReportsApi as ContentReportsApi,
  SourcesApi as ContentSourcesApi,
} from './generated/content';
import {
  AbilitiesApi as PracticeAbilitiesApi,
  AttemptsApi as PracticeAttemptsApi,
  Configuration as PracticeConfiguration,
} from './generated/practice';
import {
  Configuration as PlanningConfiguration,
  StudyPlansApi as PlanningStudyPlansApi,
  TodayApi as PlanningTodayApi,
  TutorApi as PlanningTutorApi,
  WeekTasksApi as PlanningWeekTasksApi,
  WeeksApi as PlanningWeeksApi,
} from './generated/planning';
import { AdminAiApi as AiAdminApi, Configuration as AiGatewayConfiguration } from './generated/aigateway';
import {
  BandEstimatesApi as AssessmentBandEstimatesApi,
  Configuration as AssessmentConfiguration,
  SubmissionsApi as AssessmentSubmissionsApi,
} from './generated/assessment';
import {
  ActivityApi as AnalyticsActivityApi,
  AdminMetricsApi as AnalyticsAdminMetricsApi,
  Configuration as AnalyticsConfiguration,
  DashboardsApi as AnalyticsDashboardsApi,
  ProjectionsApi as AnalyticsProjectionsApi,
  StreaksApi as AnalyticsStreaksApi,
} from './generated/analytics';
import {
  AdminBillingApi as BillingAdminApi,
  CheckoutApi as BillingCheckoutApi,
  Configuration as BillingConfiguration,
  EntitlementsApi as BillingEntitlementsApi,
  PlanTiersApi as BillingPlanTiersApi,
  SubscriptionsApi as BillingSubscriptionsApi,
} from './generated/billing';
import {
  Configuration as VocabularyConfiguration,
  DictionaryApi as VocabularyDictionaryApi,
  ReviewsApi as VocabularyReviewsApi,
  SettingsApi as VocabularySettingsApi,
  SuggestionsApi as VocabularySuggestionsApi,
  WordSetsApi as VocabularyWordSetsApi,
} from './generated/vocabulary';
import {
  ChatThreadsApi as TutorChatThreadsApi,
  Configuration as TutorAgentConfiguration,
  InterviewSessionsApi as TutorInterviewSessionsApi,
  PendingActionsApi as TutorPendingActionsApi,
  WeeklyReviewsApi as TutorWeeklyReviewsApi,
} from './generated/tutoragent';
import { Configuration as SpeechConfiguration, RecordingsApi as SpeechRecordingsApi } from './generated/speech';
import {
  Configuration as MockExamConfiguration,
  ExamResultsApi as MockExamResultsApi,
  ExamSessionsApi as MockExamSessionsApi,
} from './generated/mockexam';
import {
  CommentThreadsApi as ClassroomCommentThreadsApi,
  Configuration as ClassroomConfiguration,
  EnrollmentsApi as ClassroomEnrollmentsApi,
  InvitationsApi as ClassroomInvitationsApi,
  StudentsApi as ClassroomStudentsApi,
  TutorProfileApi as ClassroomTutorProfileApi,
} from './generated/classroom';
import {
  Configuration as ContentFactoryConfiguration,
  GenerationApi as ContentFactoryGenerationApi,
} from './generated/contentfactory';
import {
  Configuration as NotificationConfiguration,
  DevicesApi as NotificationDevicesApi,
  NotificationsApi as NotificationFeedApi,
  PreferencesApi as NotificationPreferencesApi,
  UnsubscribeApi as NotificationUnsubscribeApi,
} from './generated/notification';
import { reportRefusal } from '@/lib/paywall';
import { API_URL } from './config';
import { currentCsrfToken } from './session';

const SAFE = new Set(['GET', 'HEAD', 'OPTIONS']);

/** Sends the session CSRF token with changing requests (docs/10-security-privacy.md §4.2). */
export const csrfMiddleware: Middleware = {
  pre: async ({ url, init }) => {
    const method = (init.method ?? 'GET').toUpperCase();
    const token = currentCsrfToken();
    if (SAFE.has(method) || !token) {
      return { url, init };
    }
    const headers = new Headers(init.headers);
    headers.set('X-CSRF-Token', token);
    headers.set('X-Client-Platform', 'web');
    return { url, init: { ...init, headers } };
  },
};

/** A `403 entitlement-required` from any service opens the Paywall (docs/05 §2.9, docs/07 §3.21). */
export const paywallMiddleware: Middleware = {
  post: async ({ response }) => {
    await reportRefusal(response);
    return response;
  },
};

const configuration = new Configuration({
  basePath: API_URL,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

const contentConfiguration = new ContentConfiguration({
  basePath: API_URL,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

const practiceConfiguration = new PracticeConfiguration({
  basePath: API_URL,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

// planning-service.yaml keeps its paths relative to the server /api/v1 (docs/05 §7.2).
const planningConfiguration = new PlanningConfiguration({
  basePath: `${API_URL}/api/v1`,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

// ai-gateway.yaml also keeps its admin paths relative to /api/v1; only the AdminAi tag is public (docs/05 §6.15).
const aiGatewayConfiguration = new AiGatewayConfiguration({
  basePath: `${API_URL}/api/v1`,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

// assessment-service.yaml keeps its paths relative to /api/v1 as well (docs/05 §6.5).
const assessmentConfiguration = new AssessmentConfiguration({
  basePath: `${API_URL}/api/v1`,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

// analytics-service.yaml keeps its paths relative to /api/v1 too (docs/05 §6.14).
const analyticsConfiguration = new AnalyticsConfiguration({
  basePath: `${API_URL}/api/v1`,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

// billing-service.yaml keeps its paths relative to /api/v1 as well (docs/05 §6.12).
const billingConfiguration = new BillingConfiguration({
  basePath: `${API_URL}/api/v1`,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

// vocabulary-service.yaml keeps its paths relative to /api/v1 too (docs/05 §6.10).
const vocabularyConfiguration = new VocabularyConfiguration({
  basePath: `${API_URL}/api/v1`,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

// tutor-agent-service.yaml keeps its paths relative to /api/v1 as well (docs/05 §6.8). The chat stream itself is
// read with fetch in api/tutor.ts: the generated client cannot hand out the response body as it arrives.
export const tutorAgentConfiguration = new TutorAgentConfiguration({
  basePath: `${API_URL}/api/v1`,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

// speech-service.yaml keeps its paths relative to /api/v1 (docs/05 §6.6).
const speechConfiguration = new SpeechConfiguration({
  basePath: `${API_URL}/api/v1`,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

// mockexam-service.yaml keeps its paths relative to /api/v1 as well (docs/05 §6.9).
const mockExamConfiguration = new MockExamConfiguration({
  basePath: `${API_URL}/api/v1`,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

// content-factory.yaml carries the full /api/v1/admin paths, like content-service (docs/05 §6.3).
const contentFactoryConfiguration = new ContentFactoryConfiguration({
  basePath: API_URL,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

// classroom-service.yaml keeps its paths relative to /api/v1 (docs/05 §6.11).
const classroomConfiguration = new ClassroomConfiguration({
  basePath: `${API_URL}/api/v1`,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

// notification-service.yaml keeps its paths relative to /api/v1 (docs/05 §6.13).
const notificationConfiguration = new NotificationConfiguration({
  basePath: `${API_URL}/api/v1`,
  credentials: 'include',
  middleware: [csrfMiddleware, paywallMiddleware],
});

export const api = {
  notifications: new NotificationFeedApi(notificationConfiguration),
  notificationPreferences: new NotificationPreferencesApi(notificationConfiguration),
  devices: new NotificationDevicesApi(notificationConfiguration),
  unsubscribe: new NotificationUnsubscribeApi(notificationConfiguration),
  generation: new ContentFactoryGenerationApi(contentFactoryConfiguration),
  examSessions: new MockExamSessionsApi(mockExamConfiguration),
  examResults: new MockExamResultsApi(mockExamConfiguration),
  tutorProfile: new ClassroomTutorProfileApi(classroomConfiguration),
  invitations: new ClassroomInvitationsApi(classroomConfiguration),
  enrollments: new ClassroomEnrollmentsApi(classroomConfiguration),
  students: new ClassroomStudentsApi(classroomConfiguration),
  commentThreads: new ClassroomCommentThreadsApi(classroomConfiguration),
  planningTutor: new PlanningTutorApi(planningConfiguration),
  dictionary: new VocabularyDictionaryApi(vocabularyConfiguration),
  reviews: new VocabularyReviewsApi(vocabularyConfiguration),
  wordSets: new VocabularyWordSetsApi(vocabularyConfiguration),
  wordSuggestions: new VocabularySuggestionsApi(vocabularyConfiguration),
  vocabularySettings: new VocabularySettingsApi(vocabularyConfiguration),
  chatThreads: new TutorChatThreadsApi(tutorAgentConfiguration),
  interviewSessions: new TutorInterviewSessionsApi(tutorAgentConfiguration),
  pendingActions: new TutorPendingActionsApi(tutorAgentConfiguration),
  weeklyReviews: new TutorWeeklyReviewsApi(tutorAgentConfiguration),
  recordings: new SpeechRecordingsApi(speechConfiguration),
  planTiers: new BillingPlanTiersApi(billingConfiguration),
  checkout: new BillingCheckoutApi(billingConfiguration),
  subscriptions: new BillingSubscriptionsApi(billingConfiguration),
  entitlements: new BillingEntitlementsApi(billingConfiguration),
  billingAdmin: new BillingAdminApi(billingConfiguration),
  dashboards: new AnalyticsDashboardsApi(analyticsConfiguration),
  streaks: new AnalyticsStreaksApi(analyticsConfiguration),
  activity: new AnalyticsActivityApi(analyticsConfiguration),
  analyticsAdmin: new AnalyticsAdminMetricsApi(analyticsConfiguration),
  projections: new AnalyticsProjectionsApi(analyticsConfiguration),
  submissions: new AssessmentSubmissionsApi(assessmentConfiguration),
  bandEstimates: new AssessmentBandEstimatesApi(assessmentConfiguration),
  aiAdmin: new AiAdminApi(aiGatewayConfiguration),
  studyPlans: new PlanningStudyPlansApi(planningConfiguration),
  weeks: new PlanningWeeksApi(planningConfiguration),
  today: new PlanningTodayApi(planningConfiguration),
  weekTasks: new PlanningWeekTasksApi(planningConfiguration),
  attempts: new PracticeAttemptsApi(practiceConfiguration),
  abilities: new PracticeAbilitiesApi(practiceConfiguration),
  contentItemSets: new ContentItemSetsApi(contentConfiguration),
  contentAdmin: new ContentAdminApi(contentConfiguration),
  contentAdminUnits: new ContentAdminUnitsApi(contentConfiguration),
  contentReports: new ContentReportsApi(contentConfiguration),
  contentSources: new ContentSourcesApi(contentConfiguration),
  profile: new ProfileApi(configuration),
  onboarding: new OnboardingApi(configuration),
  preferences: new PreferencesApi(configuration),
  consents: new ConsentsApi(configuration),
  privacy: new PrivacyApi(configuration),
  account: new AccountApi(configuration),
};
