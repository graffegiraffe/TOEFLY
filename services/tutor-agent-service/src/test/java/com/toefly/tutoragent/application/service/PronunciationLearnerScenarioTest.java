package com.toefly.tutoragent.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.tutoragent.application.port.in.LearnerModelUseCase.AssessedPhoneme;
import com.toefly.tutoragent.application.port.in.LearnerModelUseCase.PronunciationAssessment;
import com.toefly.tutoragent.application.port.in.LearnerModelUseCase.WordTiming;
import com.toefly.tutoragent.application.port.out.Cause;
import com.toefly.tutoragent.domain.learner.LearnerModel;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("pronunciation-assessed updates LearnerModel phonemes and fluency")
class PronunciationLearnerScenarioTest {

    private static final UUID USER = UUID.fromString("33333333-3333-4333-8333-333333333333");

    private Fakes.Models models;
    private Fakes.Mistakes mistakes;
    private LearnerModelService learner;

    @BeforeEach
    void setUp() {
        models = new Fakes.Models();
        mistakes = new Fakes.Mistakes();
        Fakes.Memory memory = new Fakes.Memory();
        Fakes.Publications publications = new Fakes.Publications();
        Fakes.LearnerEvents events = new Fakes.LearnerEvents();
        Fakes.Results results = new Fakes.Results();
        learner = new LearnerModelService(
                models,
                mistakes,
                memory,
                publications,
                events,
                results,
                new Fakes.Practice(),
                new Fakes.Assessment(),
                Fakes.taxonomy(),
                Fakes.TX,
                Fakes.clock());
    }

    @Test
    @DisplayName("five weak θ samples open a PRONUNCIATION.TH mistake once")
    void recordsWeakPhoneme() {
        for (int i = 0; i < 5; i++) {
            learner.pronunciationAssessed(
                    new PronunciationAssessment(
                            USER,
                            UUID.randomUUID(),
                            true,
                            65.0,
                            List.of(new AssessedPhoneme("θ", 40)),
                            List.of(new WordTiming(0, 200), new WordTiming(1000, 200)),
                            Fakes.NOW),
                    Cause.none());
        }
        LearnerModel model = learner.get(USER);
        assertThat(model.phonemes()).hasSize(1);
        assertThat(model.phonemes().getFirst().group()).isEqualTo("PRONUNCIATION.TH");
        assertThat(model.phonemes().getFirst().samples()).isEqualTo(5);
        assertThat(model.fluency()).isNotNull();
        assertThat(model.fluency().avgAzureFluency()).isEqualTo(65.0);
        assertThat(mistakes.records).hasSize(1);
        assertThat(mistakes.records.getFirst().subcategory()).isEqualTo("PRONUNCIATION.TH");

        learner.pronunciationAssessed(
                new PronunciationAssessment(
                        USER,
                        UUID.randomUUID(),
                        true,
                        65.0,
                        List.of(new AssessedPhoneme("θ", 40)),
                        Collections.emptyList(),
                        Fakes.NOW),
                Cause.none());
        assertThat(mistakes.records).hasSize(1);
    }
}
