package com.olp.controller;

import com.olp.security.ChildPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Pip's island: each skill builds one thing on it. The answer comes from the practice history rather than
 * the current score, because scores can dip and nothing a child has built may ever disappear.
 */
@RestController
@RequestMapping("/api/slate")
public class SlateIslandController {

    /** Same bar as "strong" on the parent's Progress page, plus enough right answers that it isn't luck. */
    private static final double STRONG_THETA = 0.25;
    private static final int MIN_RIGHT_ANSWERS = 3;

    public enum Stage { NONE, STARTED, BUILT }

    public record IslandItem(String skill, Stage stage) {}

    private final JdbcTemplate jdbc;

    public SlateIslandController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Skills above the child's age range are left out until they have practised them. */
    @GetMapping("/island")
    public List<IslandItem> island(@AuthenticationPrincipal ChildPrincipal learner) {
        if (learner == null) {
            throw new AccessDeniedException("A child learning session is required");
        }
        return jdbc.query(
                "SELECT s.slug, COUNT(p.id) AS answers, COUNT(p.id) FILTER (WHERE p.delta_theta > 0) AS right_answers, "
                        + "COALESCE(MAX(p.theta_after), 0) AS best FROM subtopics s "
                        + "JOIN courses c ON c.id = s.course_id AND c.category IN ('K-3 Arithmetic', 'K-3 Reading', 'K-3 Writing') "
                        + "JOIN child_profiles k ON k.id = ? "
                        + "LEFT JOIN mastery_snapshots p ON p.subtopic_id = s.id AND p.child_profile_id = k.id "
                        + "WHERE s.band IS NOT NULL GROUP BY s.id, k.age_band "
                        + "HAVING s.band <= k.age_band OR COUNT(p.id) > 0 ORDER BY s.id",
                (rs, i) -> new IslandItem(rs.getString("slug"),
                        stage(rs.getInt("answers"), rs.getInt("right_answers"), rs.getDouble("best"))),
                learner.childProfileId());
    }

    static Stage stage(int answers, int rightAnswers, double best) {
        if (rightAnswers >= MIN_RIGHT_ANSWERS && best >= STRONG_THETA) return Stage.BUILT;
        return answers > 0 ? Stage.STARTED : Stage.NONE;
    }
}
