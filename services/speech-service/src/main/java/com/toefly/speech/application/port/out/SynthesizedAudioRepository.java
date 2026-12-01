package com.toefly.speech.application.port.out;

import com.toefly.speech.domain.synthesis.SynthesizedAudio;
import java.util.Optional;

public interface SynthesizedAudioRepository {

    Optional<SynthesizedAudio> find(String key);

    /** Keeps the first row of a key; a concurrent synthesis of the same text is not an error. */
    void save(SynthesizedAudio audio);
}
