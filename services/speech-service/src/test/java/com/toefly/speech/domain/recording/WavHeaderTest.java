package com.toefly.speech.domain.recording;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class WavHeaderTest {

    @Test
    @DisplayName("AC-10.03.5 accepts PCM 16 kHz mono WAV")
    void acceptsPcm16kMono() {
        byte[] wav = wav(16_000, 1, 16, 32_000);
        WavHeader header = WavHeader.parse(wav, wav.length);
        assertThat(header.sampleRate()).isEqualTo(16_000);
        assertThat(header.channels()).isEqualTo(1);
        assertThat(header.bitsPerSample()).isEqualTo(16);
        assertThat(header.durationMs()).isEqualTo(1000);
    }

    @Test
    @DisplayName("AC-10.03.5 rejects stereo and non-PCM")
    void rejectsOtherFormats() {
        assertThatThrownBy(() -> WavHeader.parse(wav(16_000, 2, 16, 1000), 1044))
                .isInstanceOf(RecordingRejectedException.class)
                .extracting(e -> ((RecordingRejectedException) e).reason())
                .isEqualTo(RecordingRejectedException.Reason.UNSUPPORTED_AUDIO);
        assertThatThrownBy(() -> WavHeader.parse("not-a-wav".getBytes(), 9))
                .isInstanceOf(RecordingRejectedException.class);
    }

    static byte[] wav(int rate, int channels, int bits, int dataBytes) {
        int fmtSize = 16;
        ByteBuffer buffer = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put("RIFF".getBytes());
        buffer.putInt(36 + dataBytes);
        buffer.put("WAVE".getBytes());
        buffer.put("fmt ".getBytes());
        buffer.putInt(fmtSize);
        buffer.putShort((short) 1);
        buffer.putShort((short) channels);
        buffer.putInt(rate);
        buffer.putInt(rate * channels * bits / 8);
        buffer.putShort((short) (channels * bits / 8));
        buffer.putShort((short) bits);
        buffer.put("data".getBytes());
        buffer.putInt(dataBytes);
        buffer.put(new byte[dataBytes]);
        return buffer.array();
    }
}
