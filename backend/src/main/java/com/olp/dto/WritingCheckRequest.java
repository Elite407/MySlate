package com.olp.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Typed spelling and client-side stroke summary only; raw images of child handwriting are never
 * uploaded or persisted (COPPA zero-PII).
 *
 * <p>{@code writtenText} is blank when the child only traced. {@code strokeSummary} is {@code forward},
 * {@code reversed}, {@code unclear}, or blank when nothing was drawn.</p>
 */
public record WritingCheckRequest(
        @NotBlank String targetWord,
        String writtenText,
        String strokeSummary) {}
