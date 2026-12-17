package com.olp.entity;

import java.util.Arrays;

/**
 * Developmental age band of a child learner (and of a curriculum skill, via {@code subtopics.band}).
 * The band, never a birthdate, is the only age information MySlate stores about a child.
 */
public enum AgeBand {
    AGE_4_5("4-5"),
    AGE_6_7("6-7"),
    AGE_8_9("8-9");

    private final String code;

    AgeBand(String code) {
        this.code = code;
    }

    /** The value stored in {@code child_profiles.age_band} / {@code subtopics.band}. */
    public String code() {
        return code;
    }

    public static AgeBand fromCode(String code) {
        String trimmed = code == null ? "" : code.trim();
        return Arrays.stream(values())
                .filter(b -> b.code.equals(trimmed))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Age band must be one of 4-5, 6-7 or 8-9"));
    }
}
