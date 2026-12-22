package com.olp.dto;

/** Result of evaluating a child's spelling / tracing attempt in the Writing Studio (#20). */
public record WritingCheckResponse(
        boolean correct,
        boolean reversalDetected,
        String misconceptionTag,
        String gentleHint,
        String strokeTip,
        boolean guardrailBlocked,
        String guardrailReason,
        boolean sessionPaused) {}
