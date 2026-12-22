package com.olp.dto;

import jakarta.validation.constraints.NotBlank;

/** Recognized read-aloud text only; raw child audio is never uploaded or stored. */
public record ReadingCheckRequest(
        @NotBlank String targetWord,
        @NotBlank String spokenText) {}
