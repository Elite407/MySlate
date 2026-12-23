package com.olp.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Recognized read-aloud text only; raw child audio is never uploaded or stored.
 * When {@code questionId} is supplied, the server uses the DB question's answer key and updates mastery.
 */
public record ReadingCheckRequest(
        Integer questionId,
        @NotBlank String targetWord,
        @NotBlank String spokenText,
        Integer responseSeconds) {

    public ReadingCheckRequest(String targetWord, String spokenText) {
        this(null, targetWord, spokenText, null);
    }
}
