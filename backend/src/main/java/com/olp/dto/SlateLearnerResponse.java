package com.olp.dto;

/** What the child studio knows about the current learner: display settings only, no identity. */
public record SlateLearnerResponse(
        Integer childProfileId,
        String nickname,
        String ageBand,
        String avatarKey,
        Integer dailyGoalMinutes,
        String hintLanguage) {}
