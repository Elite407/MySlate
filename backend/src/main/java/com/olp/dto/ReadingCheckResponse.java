package com.olp.dto;

/** Result of checking one read-aloud word in the Reading Coach (#19). */
public record ReadingCheckResponse(
        boolean correct,
        String misconceptionTag,
        String gentleHint,
        String phonemeTip,
        boolean guardrailBlocked,
        String guardrailReason,
        boolean sessionPaused) {}
