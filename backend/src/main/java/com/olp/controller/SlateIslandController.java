package com.olp.controller;

import com.olp.config.K3TuningProperties;
import com.olp.security.ChildPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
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

    /** The bar until V34. Kept as an upper limit, so nothing a child had already built can disappear. */
    private static final double OLD_BAR = 0.25;
    private static final int MIN_RIGHT_ANSWERS = 3;

    public enum Stage { NONE, STARTED, BUILT }

    public record IslandItem(String skill, Stage stage) {}

    private final JdbcTemplate jdbc;
    private K3TuningProperties tuning = new K3TuningProperties();

    public SlateIslandController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Autowired(required = false)
    public void setTuning(K3TuningProperties tuning) {
        this.tuning = tuning;
    }

    /** Skills above the child's age range are left out until they have practised them. */
    @GetMapping("/island")
    public List<IslandItem> island(@AuthenticationPrincipal ChildPrincipal learner) {
        if (learner == null) {
            throw new AccessDeniedException("A child learning session is required");
        }
        return jdbc.query(
                "SELECT s.slug, s.band, k.age_band, COUNT(p.id) AS answers, COUNT(p.id) FILTER (WHERE p.delta_theta > 0) AS right_answers, "
                        + "COALESCE(MAX(p.theta_after), -99) AS best FROM subtopics s "
                        + "JOIN courses c ON c.id = s.course_id AND c.category IN ('K-3 Arithmetic', 'K-3 Reading', 'K-3 Writing') "
                        + "JOIN child_profiles k ON k.id = ? "
                        + "LEFT JOIN mastery_snapshots p ON p.subtopic_id = s.id AND p.child_profile_id = k.id "
                        + "WHERE s.band IS NOT NULL GROUP BY s.id, k.age_band "
                        + "HAVING s.band <= k.age_band OR COUNT(p.id) > 0 ORDER BY s.id",
                (rs, i) -> new IslandItem(rs.getString("slug"),
                        stage(rs.getInt("answers"), rs.getInt("right_answers"), rs.getDouble("best"),
                                Math.min(OLD_BAR, tuning.strongTheta(rs.getString("age_band"), rs.getString("band"))))),
                learner.childProfileId());
    }

    /** Built at the same bar as "strong" on the parent's Progress page, after enough right answers that it isn't luck. */
    static Stage stage(int answers, int rightAnswers, double best, double bar) {
        if (rightAnswers >= MIN_RIGHT_ANSWERS && best >= bar) return Stage.BUILT;
        return answers > 0 ? Stage.STARTED : Stage.NONE;
    }
}
