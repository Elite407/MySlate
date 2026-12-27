package com.olp.service;

import com.olp.entity.User;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.UserRepository;
import com.olp.security.UserSecurityIdentityCache;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A parent's right to see, take away and permanently erase what MySlate holds about their children. */
@Service
public class FamilyPrivacyService {

    static final String CONFIRM_WORD = "DELETE";

    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TokenBlacklistService tokens;
    private final ParentalConsentService consent;
    @Autowired(required = false)
    private UserSecurityIdentityCache userCache;

    public FamilyPrivacyService(JdbcTemplate jdbc, UserRepository users, PasswordEncoder passwordEncoder,
                                TokenBlacklistService tokens, ParentalConsentService consent) {
        this.jdbc = jdbc;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.consent = consent;
    }

    public record StoredChild(Integer id, String nickname, String avatarKey, boolean active) {}

    /** Includes archived children: their information is still held, so it must still be deletable. */
    @Transactional(readOnly = true)
    public List<StoredChild> children(User parent) {
        return jdbc.query("SELECT id, nickname, avatar_key, is_active FROM child_profiles WHERE parent_id = ? ORDER BY is_active DESC, id",
                (rs, i) -> new StoredChild(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getBoolean(4)), parent.getId());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> export(User parent, Integer childId) {
        List<Map<String, Object>> profile = jdbc.queryForList(
                "SELECT nickname, age_band, avatar_key, daily_goal_minutes, hint_language, is_active, quick_pin_hash IS NOT NULL AS has_pin, created_at "
                        + "FROM child_profiles WHERE id = ? AND parent_id = ?", childId, parent.getId());
        if (profile.isEmpty()) {
            throw new ResourceNotFoundException("Child profile not found");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("exportedAt", LocalDateTime.now().toString());
        out.put("profile", profile.get(0));
        out.put("skills", jdbc.queryForList(
                "SELECT s.name AS skill, m.theta, m.attempts, m.correct_count, m.last_misconception_tag, m.last_seen_at "
                        + "FROM student_subtopic_mastery m JOIN subtopics s ON s.id = m.subtopic_id "
                        + "WHERE m.child_profile_id = ? ORDER BY s.name", childId));
        out.put("practiceHistory", jdbc.queryForList(
                "SELECT s.name AS skill, p.theta_before, p.theta_after, p.source, p.response_seconds, p.created_at "
                        + "FROM mastery_snapshots p JOIN subtopics s ON s.id = p.subtopic_id "
                        + "WHERE p.child_profile_id = ? ORDER BY p.created_at", childId));
        out.put("answers", jdbc.queryForList(
                "SELECT q.question_text, a.submitted_answer, a.outcome_fraction, a.response_seconds, a.answered_at "
                        + "FROM adaptive_served_questions a JOIN adaptive_quiz_sessions z ON z.id = a.session_id "
                        + "JOIN questions q ON q.id = a.question_id WHERE z.child_profile_id = ? ORDER BY a.id", childId));
        out.put("safetyAlerts", jdbc.queryForList(
                "SELECT category, source, created_at, acknowledged_at FROM child_safety_events "
                        + "WHERE child_profile_id = ? ORDER BY created_at", childId));
        return out;
    }

    /** Permanently erases one child. Every learning table cascades from child_profiles. */
    @Transactional
    public void deleteChild(User parent, Integer childId, String confirmation) {
        requireConfirmed(confirmation);
        if (jdbc.update("DELETE FROM child_profiles WHERE id = ? AND parent_id = ?", childId, parent.getId()) == 0) {
            throw new ResourceNotFoundException("Child profile not found");
        }
    }

    /** Withdraws consent and erases every child. Open learning sessions end on their next request. */
    @Transactional
    public void withdrawConsent(User parent, String confirmation) {
        requireConfirmed(confirmation);
        jdbc.update("DELETE FROM child_profiles WHERE parent_id = ?", parent.getId());
        jdbc.update("DELETE FROM parent_weekly_note_settings WHERE parent_id = ?", parent.getId());
        jdbc.update("DELETE FROM parent_weekly_notes WHERE parent_id = ?", parent.getId());
        consent.withdraw(parent);
    }

    /** Erases the children and anonymises the parent. The empty row stays because payment records may reference it. */
    @Transactional
    public void deleteAccount(User principal, String confirmation) {
        withdrawConsent(principal, confirmation);
        Integer id = principal.getId();
        // Simulated receipts are not payment records, so nothing requires keeping them.
        jdbc.update("DELETE FROM family_payments WHERE parent_id = ? AND provider = 'SIMULATED'", id);
        jdbc.update("DELETE FROM family_subscriptions WHERE parent_id = ?", id);
        User parent = users.findById(id).orElseThrow(() -> new ResourceNotFoundException("Parent account not found"));
        parent.setName("Deleted User #" + id);
        parent.setEmail("deleted_" + id + "_" + UUID.randomUUID().toString().substring(0, 8) + "@deleted.local");
        parent.setPhoneNumber(null);
        parent.setPhoneVerified(false);
        parent.setPasswordHash(passwordEncoder.encode(UUID.randomUUID().toString()));
        parent.setAccountStatus("deleted");
        parent.setDeleted(true);
        parent.setDeletedAt(LocalDateTime.now());
        users.save(parent);
        tokens.revokeAllUserTokens(id);
        if (userCache != null) {
            userCache.invalidate(id);
        }
    }

    private static void requireConfirmed(String confirmation) {
        if (!CONFIRM_WORD.equals(confirmation)) {
            throw new IllegalArgumentException("Type " + CONFIRM_WORD + " to confirm. This cannot be undone.");
        }
    }
}
