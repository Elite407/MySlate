package com.olp.service;

import com.olp.entity.Question;
import com.olp.entity.QuestionSubtopic;
import com.olp.entity.Subtopic;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.Objects;

/** Which skills a question practises. The dominant one carries the most weight. */
final class QuestionSkills {

    private QuestionSkills() {}

    static Integer getDominantSubtopicId(Question q) {
        Subtopic s = dominantSubtopic(q);
        return s != null ? s.getId() : null;
    }

    static String getDominantSubtopicName(Question q) {
        Subtopic s = dominantSubtopic(q);
        return s != null ? s.getName() : "";
    }

    private static Subtopic dominantSubtopic(Question q) {
        if (q == null || q.getSubtopics() == null || q.getSubtopics().isEmpty()) return null;
        return q.getSubtopics().stream()
                .filter(qs -> qs.getSubtopic() != null)
                .max(Comparator.comparing(qs -> qs.getWeight() != null ? qs.getWeight() : BigDecimal.ZERO))
                .map(QuestionSubtopic::getSubtopic).orElse(null);
    }

    static boolean hasSubtopic(Question q, Integer subtopicId) {
        if (q == null || subtopicId == null || q.getSubtopics() == null) return false;
        return q.getSubtopics().stream()
                .anyMatch(qs -> qs.getSubtopic() != null && Objects.equals(qs.getSubtopic().getId(), subtopicId));
    }
}
