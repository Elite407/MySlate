package com.olp.dto;

import java.time.LocalDateTime;

/**
 * A child-safety signal as the parent sees it. Carries the category and plain-language guidance,
 * never the child's words (which are not stored).
 */
public record ChildSafetyEventResponse(
        Integer id,
        Integer childProfileId,
        String childNickname,
        String category,
        String guidance,
        Integer sessionId,
        LocalDateTime createdAt,
        LocalDateTime acknowledgedAt) {}
