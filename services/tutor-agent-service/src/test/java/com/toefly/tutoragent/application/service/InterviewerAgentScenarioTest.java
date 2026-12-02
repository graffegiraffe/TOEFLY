package com.toefly.tutoragent.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toefly.tutoragent.application.port.in.InterviewSessionException;
import com.toefly.tutoragent.application.port.out.ContentItemSetPort;
import com.toefly.tutoragent.application.port.out.InterviewSessionRepository;
import com.toefly.tutoragent.domain.interview.InterviewSession;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("InterviewerAgent builds a script from content without LLM")
class InterviewerAgentScenarioTest {

    private static final UUID USER = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID SET = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private final Map<UUID, ContentItemSetPort.ItemSetView> sets = new HashMap<>();
    private final InterviewSessionRepository sessions = new InterviewSessionRepository() {
        private final Map<UUID, InterviewSession> store = new ConcurrentHashMap<>();

        @Override
        public void save(InterviewSession session) {
            store.put(session.id(), session);
        }

        @Override
        public Optional<InterviewSession> find(UUID sessionId) {
            return Optional.ofNullable(store.get(sessionId));
        }
    };
    private final InterviewerAgentService agent =
            new InterviewerAgentService(id -> Optional.ofNullable(sets.get(id)), sessions, Fakes.TX, Fakes.clock());

    @Test
    @DisplayName("starts a session when all interview audio URLs are present")
    void startsWhenAudioReady() {
        sets.put(SET, new ContentItemSetPort.ItemSetView(SET, 1, "TAKE_AN_INTERVIEW", "PUBLISHED", payload(true)));
        InterviewSession session = agent.start(USER, SET, null);
        assertThat(session.script().questions()).hasSize(4);
        assertThat(session.script().questions().getFirst().kind()).isEqualTo("PERSONAL_EXPERIENCE");
        assertThat(session.script().audioReady()).isTrue();
        assertThat(agent.get(USER, session.id()).id()).isEqualTo(session.id());
    }

    @Test
    @DisplayName("refuses a set whose interviewer audio is still missing")
    void refusesMissingAudio() {
        sets.put(SET, new ContentItemSetPort.ItemSetView(SET, 1, "TAKE_AN_INTERVIEW", "PUBLISHED", payload(false)));
        assertThatThrownBy(() -> agent.start(USER, SET, null))
                .isInstanceOf(InterviewSessionException.class)
                .extracting(ex -> ((InterviewSessionException) ex).slug())
                .isEqualTo("interview-audio-unavailable");
    }

    private static Map<String, Object> payload(boolean withAudio) {
        return Map.of(
                "stimulus",
                Map.of(
                        "scenario",
                        "Campus office",
                        "scenarioAudio",
                        withAudio
                                ? Map.of("url", "https://cdn.example/scenario.mp3", "origin", "TTS")
                                : Map.of("origin", "TTS")),
                "items",
                List.of(
                        question(1, "PERSONAL_EXPERIENCE", withAudio),
                        question(2, "PREFERENCE", withAudio),
                        question(3, "FUTURE_OPINION", withAudio),
                        question(4, "ABSTRACT_OPINION", withAudio)));
    }

    private static Map<String, Object> question(int ordinal, String kind, boolean withAudio) {
        Map<String, Object> audio = withAudio
                ? Map.of(
                        "url",
                        "https://cdn.example/q" + ordinal + ".mp3",
                        "origin",
                        "TTS",
                        "accent",
                        "US",
                        "durationSeconds",
                        3)
                : Map.of("origin", "TTS", "accent", "US", "durationSeconds", 3);
        return Map.of(
                "ordinal",
                ordinal,
                "questionType",
                kind,
                "text",
                "Question " + ordinal,
                "audio",
                audio,
                "responseSeconds",
                45,
                "modelAnswer",
                Map.of("text", "Answer", "source", "BOOK"));
    }
}
