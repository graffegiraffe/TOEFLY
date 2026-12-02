package com.toefly.tutoragent.domain.interview;

import java.util.List;
import java.util.UUID;

/** Azure neural voices of the interview pool (docs/06 §5.9). */
public final class InterviewerVoices {

    public static final List<String> POOL = List.of(
            "en-US-JennyNeural", "en-US-GuyNeural", "en-GB-SoniaNeural", "en-AU-NatashaNeural", "en-CA-ClaraNeural");

    private InterviewerVoices() {}

    public static String of(UUID itemSetId) {
        return POOL.get(Math.floorMod(itemSetId.toString().hashCode(), POOL.size()));
    }

    public static String localeOf(String voice) {
        int dash = voice.indexOf('-', 3);
        return dash < 0 ? "en-US" : voice.substring(0, dash);
    }

    public static String displayName(String voice) {
        int last = voice.lastIndexOf('-');
        String raw = last < 0 ? voice : voice.substring(last + 1).replace("Neural", "");
        return raw.isEmpty() ? "Interviewer" : raw;
    }
}
