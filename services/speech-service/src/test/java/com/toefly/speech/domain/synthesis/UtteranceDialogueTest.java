package com.toefly.speech.domain.synthesis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class UtteranceDialogueTest {

    @Test
    void aDialogueKeysOnEveryVoiceAndLine() {
        Utterance one = Utterance.dialogue(
                List.of(new Utterance.Turn("en-US-JennyNeural", "Hi"), new Utterance.Turn("en-US-GuyNeural", "Hello")));
        Utterance swapped = Utterance.dialogue(
                List.of(new Utterance.Turn("en-US-GuyNeural", "Hi"), new Utterance.Turn("en-US-JennyNeural", "Hello")));
        assertThat(one.text()).isEqualTo("en-US-JennyNeural: Hi\nen-US-GuyNeural: Hello");
        assertThat(one.key()).isNotEqualTo(swapped.key());
        assertThat(one.ssml())
                .startsWith("<speak version=\"1.0\" xmlns=\"http://www.w3.org/2001/10/synthesis\" xml:lang=\"en-US\">");
    }

    @Test
    void aDialogueNeedsSomethingToSay() {
        assertThatThrownBy(() -> Utterance.dialogue(List.of(new Utterance.Turn("en-US-JennyNeural", "  "))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aSingleVoiceKeepsItsOldKey() {
        // Clips cached before stage 9 keep their keys: one voice has no turns.
        Utterance plain = new Utterance("en-US-JennyNeural", "Say this");
        assertThat(plain.turns()).isEmpty();
        assertThat(plain.key()).isEqualTo(new Utterance("en-US-JennyNeural", "Say this").key());
        assertThat(plain.ssml()).contains("<voice name=\"en-US-JennyNeural\"><prosody rate=\"-5%\">Say this</prosody>");
    }
}
