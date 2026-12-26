package com.olp.dto;

/**
 * Create or update a child profile. On update, null fields are left unchanged.
 * {@code pin} sets a new 4-digit PIN; {@code clearPin=true} removes it.
 */
public record ChildProfileRequest(
        String nickname,
        String ageBand,
        String avatarKey,
        Integer dailyGoalMinutes,
        String pin,
        Boolean clearPin,
        String hintLanguage) {}
