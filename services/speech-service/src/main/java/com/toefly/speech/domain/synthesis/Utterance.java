package com.toefly.speech.domain.synthesis;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A text spoken by a voice. The clip is cached in {@code toefly-audio} under {@code sha256(voice + text)}, so the same
 * sentence is synthesized once for every learner (docs/03 §6.7). A Listening conversation is one clip of several
 * {@link Turn turns}, each in its own voice (docs/12 stage 9, decision 11); its text names the voice of every line.
 */
public record Utterance(String voice, String text, List<Turn> turns) {

    /** One line of a conversation. */
    public record Turn(String voice, String text) {}

    public static final int MAX_PUBLIC_TEXT = 500;

    /** MP3 of ai-gateway: 24 kHz, 48 kbit/s, mono — 6 000 bytes a second. */
    public static final int MP3_BYTES_PER_SECOND = 6_000;

    public Utterance {
        text = text.strip();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("nothing to say");
        }
        turns = List.copyOf(turns);
    }

    public Utterance(String voice, String text) {
        this(voice, text, List.of());
    }

    /** A conversation: the first voice names the clip; blank lines are dropped. */
    public static Utterance dialogue(List<Turn> turns) {
        List<Turn> spoken = turns.stream()
                .filter(turn -> !turn.text().isBlank())
                .map(turn -> new Turn(turn.voice(), turn.text().strip()))
                .toList();
        if (spoken.isEmpty()) {
            throw new IllegalArgumentException("nothing to say");
        }
        String text =
                spoken.stream().map(turn -> turn.voice() + ": " + turn.text()).collect(Collectors.joining("\n"));
        return new Utterance(spoken.getFirst().voice(), text, spoken);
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
        String spoken = turns.isEmpty()
                ? voice(voice, text)
                : turns.stream().map(turn -> voice(turn.voice(), turn.text())).collect(Collectors.joining());
        return "<speak version=\"1.0\" xmlns=\"http://www.w3.org/2001/10/synthesis\" xml:lang=\"" + locale + "\">"
                + spoken + "</speak>";
    }

    private static String voice(String name, String said) {
        return "<voice name=\"" + name + "\"><prosody rate=\"-5%\">" + escape(said) + "</prosody></voice>";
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
