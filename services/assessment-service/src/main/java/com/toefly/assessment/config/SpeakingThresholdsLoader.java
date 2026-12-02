package com.toefly.assessment.config;

import com.toefly.assessment.domain.speaking.SpeakingThresholds;
import com.toefly.assessment.domain.speaking.SpeakingThresholds.Band;
import com.toefly.assessment.domain.speaking.SpeakingThresholds.Delivery;
import com.toefly.assessment.domain.speaking.SpeakingThresholds.Interview;
import com.toefly.assessment.domain.speaking.SpeakingThresholds.ListenAndRepeat;
import com.toefly.assessment.domain.speaking.SpeakingThresholds.Score2;
import com.toefly.assessment.domain.speaking.SpeakingThresholds.Score3;
import com.toefly.assessment.domain.speaking.SpeakingThresholds.Score4;
import com.toefly.assessment.domain.speaking.SpeakingThresholds.Score5;
import com.toefly.assessment.domain.speaking.SpeakingThresholds.Weights;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.yaml.snakeyaml.Yaml;

/** Loads {@code classpath:speaking-thresholds.yaml}, falling back to documented defaults. */
final class SpeakingThresholdsLoader {

    private SpeakingThresholdsLoader() {}

    static SpeakingThresholds load() {
        ClassPathResource resource = new ClassPathResource("speaking-thresholds.yaml");
        if (!resource.exists()) {
            return SpeakingThresholds.defaults();
        }
        try (InputStream in = resource.getInputStream()) {
            Map<String, Object> root = new Yaml().load(in);
            if (root == null) {
                return SpeakingThresholds.defaults();
            }
            SpeakingThresholds defaults = SpeakingThresholds.defaults();
            int version = number(root.get("version"), defaults.version());
            Map<String, Object> repeat = map(root.get("listenAndRepeat"));
            Map<String, Object> interview = map(root.get("interview"));
            Map<String, Object> assembler = map(root.get("assembler"));
            Duration timeout = duration(assembler.get("timeout"), defaults.assemblerTimeout());
            return new SpeakingThresholds(
                    version,
                    listenAndRepeat(repeat, defaults.listenAndRepeat()),
                    interview(interview, defaults.interview()),
                    timeout);
        } catch (IOException failure) {
            throw new IllegalStateException("speaking-thresholds.yaml", failure);
        }
    }

    @SuppressWarnings("unchecked")
    private static ListenAndRepeat listenAndRepeat(Map<String, Object> yaml, ListenAndRepeat d) {
        Map<String, Object> s5 = map(yaml.get("score5"));
        Map<String, Object> s4 = map(yaml.get("score4"));
        Map<String, Object> s3 = map(yaml.get("score3"));
        Map<String, Object> s2 = map(yaml.get("score2"));
        return new ListenAndRepeat(
                decimal(yaml.get("minSpeechSec"), d.minSpeechSec()),
                number(yaml.get("minMatchedWords"), d.minMatchedWords()),
                new Score5(
                        decimal(s5.get("wordAccuracy"), d.score5().wordAccuracy()),
                        number(s5.get("maxInsertions"), d.score5().maxInsertions()),
                        decimal(s5.get("minAccuracy"), d.score5().minAccuracy()),
                        decimal(s5.get("minFluency"), d.score5().minFluency())),
                new Score4(
                        decimal(s4.get("highWordAccuracy"), d.score4().highWordAccuracy()),
                        decimal(s4.get("fullWordAccuracy"), d.score4().fullWordAccuracy()),
                        decimal(s4.get("midAccuracyMin"), d.score4().midAccuracyMin()),
                        decimal(s4.get("midAccuracyMax"), d.score4().midAccuracyMax()),
                        decimal(s4.get("minAccuracy"), d.score4().minAccuracy())),
                new Score3(
                        decimal(s3.get("wordAccuracy"), d.score3().wordAccuracy()),
                        decimal(s3.get("highWordAccuracy"), d.score3().highWordAccuracy()),
                        decimal(s3.get("minAccuracy"), d.score3().minAccuracy())),
                new Score2(decimal(s2.get("wordAccuracy"), d.score2().wordAccuracy())),
                decimal(yaml.get("lowAccuracyPenaltyBelow"), d.lowAccuracyPenaltyBelow()),
                decimal(yaml.get("meaningCheckMinWordAccuracy"), d.meaningCheckMinWordAccuracy()));
    }

    @SuppressWarnings("unchecked")
    private static Interview interview(Map<String, Object> yaml, Interview d) {
        Map<String, Object> delivery = map(yaml.get("delivery"));
        Map<String, Object> weights = map(yaml.get("weights"));
        List<Band> bands = new ArrayList<>();
        Object rawBands = delivery.get("bands");
        if (rawBands instanceof List<?> list) {
            for (Object item : list) {
                Map<String, Object> band = map(item);
                bands.add(new Band(decimal(band.get("min"), 0), number(band.get("level"), 0)));
            }
        }
        if (bands.isEmpty()) {
            bands = d.delivery().bands();
        }
        return new Interview(
                new Delivery(
                        decimal(delivery.get("weightAccuracy"), d.delivery().weightAccuracy()),
                        decimal(delivery.get("weightFluency"), d.delivery().weightFluency()),
                        decimal(delivery.get("weightProsody"), d.delivery().weightProsody()),
                        List.copyOf(bands),
                        decimal(delivery.get("shortSpeechSec"), d.delivery().shortSpeechSec()),
                        number(delivery.get("maxLongPauses"), d.delivery().maxLongPauses())),
                new Weights(
                        decimal(weights.get("delivery"), d.weights().delivery()),
                        decimal(weights.get("languageUse"), d.weights().languageUse()),
                        decimal(weights.get("topicDevelopment"), d.weights().topicDevelopment())),
                number(yaml.get("unansweredMax"), d.unansweredMax()),
                decimal(yaml.get("minSpeechSecForScore"), d.minSpeechSecForScore()));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private static int number(Object value, int fallback) {
        if (value instanceof Number n) {
            return n.intValue();
        }
        return fallback;
    }

    private static double decimal(Object value, double fallback) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        return fallback;
    }

    private static Duration duration(Object value, Duration fallback) {
        if (value instanceof String s && !s.isBlank()) {
            return Duration.parse(s);
        }
        return fallback;
    }
}
