package com.olp.dto;

/** A child profile as its parent sees it. Never includes the PIN hash. */
public record ChildProfileResponse(
        Integer id,
        String nickname,
        String ageBand,
        String avatarKey,
        Integer dailyGoalMinutes,
        boolean hasPin,
        boolean active,
        String hintLanguage) {}
