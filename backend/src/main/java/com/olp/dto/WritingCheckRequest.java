package com.olp.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Typed spelling and client-side stroke summary only; raw images of child handwriting are never
 * uploaded or persisted (COPPA zero-PII).
 */
public record WritingCheckRequest(
        @NotBlank String targetWord,
        @NotBlank String writtenText,
        String strokeSummary) {}
