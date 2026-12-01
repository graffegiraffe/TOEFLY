package com.toefly.speech.domain.synthesis;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * A text spoken by a voice. The clip is cached in {@code toefly-audio} under {@code sha256(voice + text)}, so the same
 * sentence is synthesized once for every learner (docs/03 §6.7).
 */
public record Utterance(String voice, String text) {

    public static final int MAX_PUBLIC_TEXT = 500;

    /** MP3 of ai-gateway: 24 kHz, 48 kbit/s, mono — 6 000 bytes a second. */
    public static final int MP3_BYTES_PER_SECOND = 6_000;

    public Utterance {
        text = text.strip();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("nothing to say");
        }
    }

    public String key() {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256").digest((voice + "\n" + text).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public String objectKey() {
        return "tts/" + key() + ".mp3";
    }

    /** A slightly slower pace sounds natural for test audio; no emotional styles (docs/06 §5.9). */
    public String ssml() {
        String locale = voice.substring(0, voice.indexOf('-', 3));
        return "<speak version=\"1.0\" xmlns=\"http://www.w3.org/2001/10/synthesis\" xml:lang=\"" + locale + "\">"
                + "<voice name=\"" + voice + "\"><prosody rate=\"-5%\">" + escape(text) + "</prosody></voice></speak>";
    }

    public static long durationMs(long mp3Bytes) {
        return mp3Bytes * 1000 / MP3_BYTES_PER_SECOND;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
