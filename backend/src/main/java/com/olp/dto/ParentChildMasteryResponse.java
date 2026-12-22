package com.olp.dto;

import java.math.BigDecimal;
import java.util.List;

/** Parent-facing mastery overview for one zero-PII child profile across K-3 courses. */
public record ParentChildMasteryResponse(
        Integer childProfileId,
        String nickname,
        String ageBand,
        List<CourseMastery> courses) {

    public record CourseMastery(
            Integer courseId,
            String courseTitle,
            List<String> strengths,
            List<String> focusGaps,
            List<SkillProgress> skills) {}

    public record SkillProgress(
            Integer subtopicId,
            String name,
            String slug,
            String band,
            BigDecimal theta,
            int attempts,
            int correctCount,
            int masteryPercent,
            String status) {}
}
