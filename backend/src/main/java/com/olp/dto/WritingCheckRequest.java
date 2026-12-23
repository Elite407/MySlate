package com.olp.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Typed spelling and client-side stroke summary only; raw images of child handwriting are never
 * uploaded or persisted (COPPA zero-PII).
 *
 * <p>{@code writtenText} is blank when the child only traced. {@code strokeSummary} is {@code forward},
 * {@code reversed}, {@code unclear}, or blank when nothing was drawn. When {@code questionId} is
 * supplied, the server uses the DB question's answer key and updates mastery.</p>
 */
public record WritingCheckRequest(
        Integer questionId,
        @NotBlank String targetWord,
        String writtenText,
        String strokeSummary,
        Integer responseSeconds) {

    public WritingCheckRequest(String targetWord, String writtenText, String strokeSummary) {
        this(null, targetWord, writtenText, strokeSummary, null);
    }
}
