package com.toefly.assessment.adapter.in.kafka;

import com.toefly.assessment.application.port.in.AssembleSpeakingEvaluationUseCase;
import com.toefly.assessment.application.port.out.Cause;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.AssessedPhoneme;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.AssessedWord;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.PronunciationPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.TranscriptPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.WordTiming;
import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.speech.AssessedPhonemeV1;
import com.toefly.events.speech.AssessedWordV1;
import com.toefly.events.speech.PronunciationAssessedV1;
import com.toefly.events.speech.TranscribedWordV1;
import com.toefly.events.speech.TranscriptionCompletedV1;
import java.util.ArrayList;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/**
 * Speech results for SpeakingEvaluationAssembler (docs/06 §5.5): ignores events without {@code submissionId}
 * (standalone recording reads).
 */
@Component
public class SpeechResultListener {

    private final ProcessedEventGuard guard;
    private final AssembleSpeakingEvaluationUseCase assembler;

    public SpeechResultListener(ProcessedEventGuard guard, AssembleSpeakingEvaluationUseCase assembler) {
        this.guard = guard;
        this.assembler = assembler;
    }

    @ToeflyListener(id = "transcription-completed", topics = "toefly.speech.transcription-completed.v1")
    void onTranscript(ConsumerRecord<String, TranscriptionCompletedV1> record) {
        TranscriptionCompletedV1 event = record.value();
        if (event == null || event.getSubmissionId() == null) {
            return;
        }
        int ordinal = event.getItemOrdinal() == null ? 1 : event.getItemOrdinal();
        TranscriptPart transcript = new TranscriptPart(
                event.getAvailable(),
                event.getText() == null ? "" : event.getText(),
                words(event.getWords()),
                event.getDurationMs(),
                event.getFallback(),
                event.getRetryAfterSeconds());
        assembler.onTranscript(
                event.getSubmissionId(),
                event.getRecordingId(),
                ordinal,
                transcript,
                new Cause(event.getCorrelationId(), event.getEventId()),
                effect -> guard.runOnce(record, "SpeechResultListener.transcription", effect));
    }

    @ToeflyListener(id = "pronunciation-assessed", topics = "toefly.speech.pronunciation-assessed.v1")
    void onPronunciation(ConsumerRecord<String, PronunciationAssessedV1> record) {
        PronunciationAssessedV1 event = record.value();
        if (event == null || event.getSubmissionId() == null) {
            return;
        }
        int ordinal = event.getItemOrdinal() == null ? 1 : event.getItemOrdinal();
        PronunciationPart pronunciation = new PronunciationPart(
                event.getQuotaExhausted(),
                event.getStatus() == null ? "UNKNOWN" : event.getStatus().name(),
                event.getReferenceText(),
                event.getRecognizedText(),
                event.getAccuracy(),
                event.getFluency(),
                event.getCompleteness(),
                event.getProsody(),
                event.getPronScore(),
                assessed(event.getWords()),
                event.getRetryAfterSeconds());
        assembler.onPronunciation(
                event.getSubmissionId(),
                event.getRecordingId(),
                ordinal,
                pronunciation,
                new Cause(event.getCorrelationId(), event.getEventId()),
                effect -> guard.runOnce(record, "SpeechResultListener.pronunciation", effect));
    }

    private static List<WordTiming> words(List<TranscribedWordV1> words) {
        if (words == null || words.isEmpty()) {
            return List.of();
        }
        List<WordTiming> out = new ArrayList<>(words.size());
        for (TranscribedWordV1 word : words) {
            out.add(new WordTiming(word.getW(), word.getStartMs(), word.getEndMs(), word.getP()));
        }
        return out;
    }

    private static List<AssessedWord> assessed(List<AssessedWordV1> words) {
        if (words == null || words.isEmpty()) {
            return List.of();
        }
        List<AssessedWord> out = new ArrayList<>(words.size());
        for (AssessedWordV1 word : words) {
            List<AssessedPhoneme> phonemes = new ArrayList<>();
            if (word.getPhonemes() != null) {
                for (AssessedPhonemeV1 phoneme : word.getPhonemes()) {
                    phonemes.add(new AssessedPhoneme(phoneme.getIpa(), phoneme.getScore()));
                }
            }
            out.add(new AssessedWord(
                    word.getWord(),
                    word.getAccuracy(),
                    word.getErrorType(),
                    word.getOffsetMs(),
                    word.getDurationMs(),
                    phonemes));
        }
        return out;
    }
}
