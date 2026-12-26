package com.olp.service;

import com.olp.config.K3TuningProperties;
import com.olp.entity.AdaptiveQuizSession;
import com.olp.entity.StudentSubtopicMastery;
import com.olp.entity.Subtopic;
import com.olp.entity.SubtopicCooccurrence;
import com.olp.repository.SubtopicCooccurrenceRepository;
import com.olp.service.MasteryService.Learner;
import com.olp.service.MasteryService.SkillUpdate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.olp.service.AdaptiveQuizService.LEVEL_FRONTIER;
import static com.olp.service.AdaptiveQuizService.LEVEL_ISOLATE;
import static com.olp.service.AdaptiveQuizService.LEVEL_PREREQUISITE;
import static com.olp.service.AdaptiveQuizService.LEVEL_SCAFFOLD;

/**
 * What happens when a skill keeps failing: practise it alone, step down to a prerequisite, then use blocks, and
 * climb back as it is mastered. Holds no state; the ladder's position lives on the session.
 */
class RemediationLadder {

    private final MasteryService masteryService;
    private SubtopicCooccurrenceRepository cooccurrenceRepository;
    private K3TuningProperties tuning = new K3TuningProperties();

    RemediationLadder(MasteryService masteryService) {
        this.masteryService = masteryService;
    }

    void setCooccurrenceRepository(SubtopicCooccurrenceRepository cooccurrenceRepository) {
        this.cooccurrenceRepository = cooccurrenceRepository;
    }

    void setTuning(K3TuningProperties tuning) {
        this.tuning = tuning;
    }

    /**
     * Applies one non-scaffold answer to the ladder.
     *
     * <p>Level 0: a careful miss isolates its skill when the skill has {@code >= 2} careful misses in a
     * row, or one miss that repeats the previous misconception at high confidence (3.2). Levels 1-2: a
     * careful miss on the drill target counts toward stepping down; a mastery-gated streak steps up (3.3).
     */
    void advance(AdaptiveQuizSession session, Integer dominantSubtopicId, String dominantName,
                               Map<Integer, SkillUpdate> updates, LlmOrchestrationService.DiagnosticResult diag,
                               AttemptEvidence evidence, boolean correct, Integer responseSeconds, Double expectedSeconds) {
        int level = level(session);
        if (level == LEVEL_FRONTIER) {
            if (correct || evidence != AttemptEvidence.CAREFUL || dominantSubtopicId == null) return;
            if (shouldIsolate(updates.get(dominantSubtopicId), diag)) {
                String label = diag != null && diag.isolatedMicroSkill() != null && !diag.isolatedMicroSkill().isBlank()
                        ? diag.isolatedMicroSkill() : dominantName;
                enterLadder(session, dominantSubtopicId, label);
            }
            return;
        }

        SkillUpdate target = updates.get(session.getIsolatedSubtopicId());
        if (target == null) return; // the item did not exercise the drill target
        if (!correct) {
            if (evidence != AttemptEvidence.CAREFUL) return;
            session.setIsolationMissCount(intOf(session.getIsolationMissCount()) + 1);
            if (session.getIsolationMissCount() >= tuning.getLadderStepDownMisses()) {
                stepDown(session, masteryBySubtopic(session));
            }
        } else if (exitCriterionMet(target, responseSeconds, expectedSeconds)) {
            stepUp(session, masteryBySubtopic(session));
        }
    }

    boolean shouldIsolate(SkillUpdate skill, LlmOrchestrationService.DiagnosticResult diag) {
        if (skill == null) return false;
        if (skill.consecutiveMisses() >= tuning.getIsolationMissThreshold()) return true;
        return skill.consecutiveMisses() >= 1
                && diag != null
                && diag.confidence() >= tuning.getRepeatMisconceptionConfidence()
                && diag.misconceptionTag() != null
                && diag.misconceptionTag().equals(skill.previousMisconceptionTag());
    }

    /** 3.3: two considered correct answers in a row and θ above the exit band, which sits above the entry band. */
    boolean exitCriterionMet(SkillUpdate skill, Integer responseSeconds, Double expectedSeconds) {
        if (skill == null) return false;
        boolean considered = responseSeconds == null || expectedSeconds == null
                || responseSeconds >= tuning.getExitMinSpeedRatio() * expectedSeconds;
        return considered
                && skill.consecutiveCorrect() >= tuning.getExitCorrectStreak()
                && skill.theta() > tuning.getExitThetaThreshold();
    }

    private void enterLadder(AdaptiveQuizSession session, Integer subtopicId, String label) {
        setLevel(session, LEVEL_ISOLATE);
        session.setLadderRootSubtopicId(subtopicId);
        session.setIsolatedSubtopicId(subtopicId);
        session.setIsolatedConcept(label);
        session.setIsolationMissCount(0);
    }

    /** 1 → 2 (prerequisite, or straight to 3 when the skill has none) → 3 → out of the ladder. */
    void stepDown(AdaptiveQuizSession session, Map<Integer, StudentSubtopicMastery> mastery) {
        int level = level(session);
        session.setIsolationMissCount(0);
        if (level == LEVEL_ISOLATE) {
            Subtopic prereq = prerequisiteOf(session.getIsolatedSubtopicId(), mastery);
            if (prereq != null) {
                setLevel(session, LEVEL_PREREQUISITE);
                session.setIsolatedSubtopicId(prereq.getId());
                session.setIsolatedConcept(prereq.getName());
            } else {
                setLevel(session, LEVEL_SCAFFOLD);
            }
        } else if (level == LEVEL_PREREQUISITE) {
            setLevel(session, LEVEL_SCAFFOLD);
        } else {
            exitLadder(session);
        }
    }

    /** Mastery or a completed scaffold climbs back: 3 → the level it came from, 2 → 1 on the root, 1 → out. */
    void stepUp(AdaptiveQuizSession session, Map<Integer, StudentSubtopicMastery> mastery) {
        int level = level(session);
        session.setIsolationMissCount(0);
        Integer root = session.getLadderRootSubtopicId();
        boolean onPrerequisite = root != null && !Objects.equals(root, session.getIsolatedSubtopicId());
        if (level == LEVEL_SCAFFOLD && onPrerequisite) {
            setLevel(session, LEVEL_PREREQUISITE);
        } else if (level == LEVEL_PREREQUISITE || (level == LEVEL_SCAFFOLD && root != null)) {
            setLevel(session, LEVEL_ISOLATE);
            session.setIsolatedSubtopicId(root);
            StudentSubtopicMastery m = mastery.get(root);
            if (m != null && m.getSubtopic() != null && onPrerequisite) {
                session.setIsolatedConcept(m.getSubtopic().getName());
            }
        } else {
            exitLadder(session);
        }
    }

    private void exitLadder(AdaptiveQuizSession session) {
        setLevel(session, LEVEL_FRONTIER);
        session.setIsolatedSubtopicId(null);
        session.setLadderRootSubtopicId(null);
        session.setIsolatedConcept(null);
        session.setIsolationMissCount(0);
    }

    /** Older rows can carry remediation_mode with no level, or a level with no target; make them agree. */
    void normalize(AdaptiveQuizSession session) {
        if (session.getIsolatedSubtopicId() == null) {
            if (level(session) != LEVEL_FRONTIER || Boolean.TRUE.equals(session.getRemediationMode())) exitLadder(session);
            return;
        }
        if (level(session) == LEVEL_FRONTIER && Boolean.TRUE.equals(session.getRemediationMode())) {
            setLevel(session, LEVEL_ISOLATE);
        }
        if (level(session) >= LEVEL_ISOLATE && session.getLadderRootSubtopicId() == null) {
            session.setLadderRootSubtopicId(session.getIsolatedSubtopicId());
        }
    }

    /**
     * 3.6: {@code prereq(s) = parent(s) ?? argmax_n cooccurrence(s, n) where θ_n > θ_s}. The first reader of
     * {@code Subtopic.parent} and the first caller of {@code findNeighbors}.
     */
    Subtopic prerequisiteOf(Integer subtopicId, Map<Integer, StudentSubtopicMastery> mastery) {
        if (subtopicId == null) return null;
        StudentSubtopicMastery own = mastery.get(subtopicId);
        Subtopic skill = own != null ? own.getSubtopic() : null;
        if (skill != null && skill.getParent() != null) return skill.getParent();
        if (cooccurrenceRepository == null) return null;
        double thetaS = thetaOf(own);
        for (SubtopicCooccurrence pair : cooccurrenceRepository.findNeighbors(subtopicId)) {
            Integer neighbour = Objects.equals(pair.getSubtopicAId(), subtopicId) ? pair.getSubtopicBId() : pair.getSubtopicAId();
            StudentSubtopicMastery n = mastery.get(neighbour);
            if (n != null && n.getSubtopic() != null && thetaOf(n) > thetaS) return n.getSubtopic();
        }
        return null;
    }

    List<StudentSubtopicMastery> masteryFor(AdaptiveQuizSession session) {
        List<StudentSubtopicMastery> list = masteryService.getMasteryForCourse(Learner.of(session), session.getCourse().getId());
        return list != null ? list : List.of();
    }

    Map<Integer, StudentSubtopicMastery> masteryBySubtopic(AdaptiveQuizSession session) {
        Map<Integer, StudentSubtopicMastery> map = new HashMap<>();
        for (StudentSubtopicMastery m : masteryFor(session)) {
            if (m.getSubtopic() != null) map.put(m.getSubtopic().getId(), m);
        }
        return map;
    }

    static int level(AdaptiveQuizSession session) {
        return session.getRemediationLevel() != null ? session.getRemediationLevel() : LEVEL_FRONTIER;
    }

    /** remediation_mode always mirrors the ladder level, so the row and the client can never disagree. */
    private static void setLevel(AdaptiveQuizSession session, int level) {
        session.setRemediationLevel(level);
        session.setRemediationMode(level > LEVEL_FRONTIER);
    }

    static double thetaOf(StudentSubtopicMastery m) {
        return m != null && m.getTheta() != null ? m.getTheta().doubleValue() : 0.0;
    }

    private static int intOf(Integer value) {
        return value != null ? value : 0;
    }
}
