package com.toefly.contentfactory.domain.draft;

import java.util.Random;

/**
 * The four ETS accents with the voices of docs/08-content-pipeline.md §10.2. The accent of a set comes from its seed
 * with the weights US 40%, UK, AU and CA 20% each; all speakers of a set share it.
 */
public enum Accent {
    US("en-US-JennyNeural", "en-US-GuyNeural"),
    UK("en-GB-SoniaNeural", "en-GB-RyanNeural"),
    AU("en-AU-NatashaNeural", "en-AU-WilliamNeural"),
    CA("en-CA-ClaraNeural", "en-CA-LiamNeural");

    private final String female;
    private final String male;

    Accent(String female, String male) {
        this.female = female;
        this.male = male;
    }

    public String voice(boolean woman) {
        return woman ? female : male;
    }

    public static Accent pick(long seed) {
        int roll = new Random(seed ^ 0x5DEECE66DL).nextInt(100);
        if (roll < 40) {
            return US;
        }
        if (roll < 60) {
            return UK;
        }
        return roll < 80 ? AU : CA;
    }
}
