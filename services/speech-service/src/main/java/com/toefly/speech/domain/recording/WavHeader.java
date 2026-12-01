package com.toefly.speech.domain.recording;

import com.toefly.speech.domain.recording.RecordingRejectedException.Reason;

/**
 * The RIFF header of an uploaded answer. Only PCM 16 bit, 16 kHz, mono passes (ADR-0035): the check reads the bytes of
 * the object, not the declared Content-Type (docs/10, T-F4-01).
 */
public record WavHeader(int sampleRate, int channels, int bitsPerSample, long dataBytes, long dataOffset) {

    public static final int SAMPLE_RATE = 16_000;
    public static final int BYTES_PER_SECOND = SAMPLE_RATE * 2;

    private static final int PCM = 1;

    /** Reads the header from the first bytes of the object; a {@code data} chunk past {@code head} is rejected. */
    public static WavHeader parse(byte[] head, long objectBytes) {
        if (head.length < 12 || !tag(head, 0, "RIFF") || !tag(head, 8, "WAVE")) {
            throw unsupported("not a RIFF/WAVE file");
        }
        int format = -1;
        int channels = 0;
        int sampleRate = 0;
        int bits = 0;
        int offset = 12;
        while (offset + 8 <= head.length) {
            long size = uint32(head, offset + 4);
            int body = offset + 8;
            if (tag(head, offset, "fmt ")) {
                if (size < 16 || body + 16 > head.length) {
                    throw unsupported("short fmt chunk");
                }
                format = uint16(head, body);
                channels = uint16(head, body + 2);
                sampleRate = (int) uint32(head, body + 4);
                bits = uint16(head, body + 14);
            } else if (tag(head, offset, "data")) {
                if (format != PCM || channels != 1 || sampleRate != SAMPLE_RATE || bits != 16) {
                    throw unsupported("audio must be PCM 16 bit, 16 kHz, mono; got format " + format + ", " + channels
                            + " channel(s), " + sampleRate + " Hz, " + bits + " bit");
                }
                long available = objectBytes - body;
                long data = size == 0xFFFFFFFFL || size > available ? available : size;
                return new WavHeader(sampleRate, channels, bits, data - data % 2, body);
            }
            offset = Math.toIntExact(Math.min(Integer.MAX_VALUE, body + size + (size & 1)));
        }
        throw unsupported(format == -1 ? "no fmt chunk" : "no data chunk in the header");
    }

    public long durationMs() {
        return dataBytes * 1000 / BYTES_PER_SECOND;
    }

    private static boolean tag(byte[] bytes, int at, String tag) {
        for (int i = 0; i < 4; i++) {
            if (bytes[at + i] != tag.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static int uint16(byte[] bytes, int at) {
        return (bytes[at] & 0xFF) | (bytes[at + 1] & 0xFF) << 8;
    }

    private static long uint32(byte[] bytes, int at) {
        return (bytes[at] & 0xFFL)
                | (bytes[at + 1] & 0xFFL) << 8
                | (bytes[at + 2] & 0xFFL) << 16
                | (bytes[at + 3] & 0xFFL) << 24;
    }

    private static RecordingRejectedException unsupported(String message) {
        return new RecordingRejectedException(Reason.UNSUPPORTED_AUDIO, message);
    }
}
