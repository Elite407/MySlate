package com.olp.service;

import com.olp.config.K3TuningProperties;
import com.olp.entity.AdaptiveQuizSession;
import com.olp.entity.AdaptiveServedQuestion;
import com.olp.entity.Question;
import com.olp.entity.QuestionSubtopic;
import com.olp.entity.StudentSubtopicMastery;
import com.olp.repository.QuestionStatsRepository;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static com.olp.service.AdaptiveQuizService.LEVEL_ISOLATE;
import static com.olp.service.AdaptiveQuizService.LEVEL_PREREQUISITE;
import static com.olp.service.AdaptiveQuizService.LEVEL_SCAFFOLD;
import static com.olp.service.AdaptiveQuizService.SOURCE_CONFIDENCE_RESTORE;
import static com.olp.service.AdaptiveQuizService.SOURCE_ISOLATION;
import static com.olp.service.AdaptiveQuizService.SOURCE_PREREQUISITE;
import static com.olp.service.AdaptiveQuizService.SOURCE_SCAFFOLD;

/**
 * Picks the next question: an easy win after a hard run, then whatever the remediation ladder is practising,
 * then the question that teaches most at this child's level.
 */
class QuestionSelector {

    private final QuestionStatsRepository questionStatsRepository;
    private final MasteryService masteryService;
    private final RemediationLadder ladder;
    private K3TuningProperties tuning = new K3TuningProperties();

    QuestionSelector(QuestionStatsRepository questionStatsRepository, MasteryService masteryService, RemediationLadder ladder) {
        this.questionStatsRepository = questionStatsRepository;
        this.masteryService = masteryService;
        this.ladder = ladder;
    }

    void setTuning(K3TuningProperties tuning) {
        this.tuning = tuning;
    }

    /** Picks the next item: confidence restore, then the ladder's drill target, then the frontier. */
    Selection select(AdaptiveQuizSession session, List<AdaptiveServedQuestion> history, List<Question> candidates,
                             Map<Integer, StudentSubtopicMastery> mastery, Map<Integer, Double> difficulties,
                             String band, LocalDateTime now) {
        ladder.normalize(session);

        if (RemediationLadder.level(session) >= LEVEL_ISOLATE && confidenceRestoreDue(history)) {
            Integer strongest = strongestSkill(mastery, session);
            if (strongest != null) {
                Optional<ScoredCandidate> easy = candidates.stream()
                        .filter(q -> Objects.equals(QuestionSkills.getDominantSubtopicId(q), strongest))
                        .map(q -> scoreCandidate(q, mastery, difficulties, now, history, band))
                        .filter(sc -> sc.pCorrect >= tuning.getConfidenceRestoreMinP())
                        .max(Comparator.comparingDouble(sc -> sc.finalScore));
                if (easy.isPresent()) {
                    return new Selection(easy.get(), SOURCE_CONFIDENCE_RESTORE, false, false);
                }
            }
        }

        // 3.6: an exhausted drill pool is an explicit ladder transition, never a silent fallback that
        // leaves remediation_mode TRUE in the row while telling the client it is off.
        while (RemediationLadder.level(session) >= LEVEL_ISOLATE) {
            Integer target = session.getIsolatedSubtopicId();
            List<ScoredCandidate> pool = candidates.stream()
                    .filter(q -> QuestionSkills.hasSubtopic(q, target))
                    .map(q -> scoreCandidate(q, mastery, difficulties, now, history, band))
                    .toList();
            if (!pool.isEmpty()) {
                int level = RemediationLadder.level(session);
                if (level == LEVEL_SCAFFOLD) {
                    // The most approachable item, presented as a manipulative task.
                    ScoredCandidate easiest = pool.stream().max(Comparator.comparingDouble(sc -> sc.pCorrect)).orElseThrow();
                    return new Selection(easiest, SOURCE_SCAFFOLD, true, true);
                }
                ScoredCandidate best = pool.stream().max(Comparator.comparingDouble(sc -> sc.finalScore)).orElseThrow();
                return new Selection(best, level == LEVEL_PREREQUISITE ? SOURCE_PREREQUISITE : SOURCE_ISOLATION, true, true);
            }
            ladder.stepDown(session, mastery);
        }

        Integer lastDominant = history.isEmpty() ? null : QuestionSkills.getDominantSubtopicId(history.get(history.size() - 1).getQuestion());
        List<Question> diverse = candidates.stream()
                .filter(q -> lastDominant == null || !Objects.equals(lastDominant, QuestionSkills.getDominantSubtopicId(q)))
                .toList();
        List<Question> pool = diverse.isEmpty() ? candidates : diverse;
        ScoredCandidate best = pool.stream()
                .map(q -> scoreCandidate(q, mastery, difficulties, now, history, band))
                .max(Comparator.comparingDouble(sc -> sc.finalScore))
                .orElseThrow();
        return new Selection(best, best.sourceTag, true, false);
    }

    /** Learned difficulty per question, read in one query. Questions nobody has answered yet are absent. */
    Map<Integer, Double> difficulties(List<Question> questions) {
        Map<Integer, Double> betas = new HashMap<>();
        questionStatsRepository.findAllById(questions.stream().map(Question::getId).toList())
                .forEach(s -> betas.put(s.getQuestionId(), s.getEloDifficulty().doubleValue()));
        return betas;
    }

    /**
     * 3.1: p = σ(θ_eff − β), scored against the band's target P* with an asymmetric penalty: an item that
     * is too easy wastes a child's attention faster than one that is a little too hard.
     */
    private ScoredCandidate scoreCandidate(Question q, Map<Integer, StudentSubtopicMastery> masteryMap,
                                           Map<Integer, Double> difficulties, LocalDateTime now,
                                           List<AdaptiveServedQuestion> history, String band) {
        List<QuestionSubtopic> tags = q.getSubtopics() != null ? q.getSubtopics() : List.of();
        double beta = difficulties.getOrDefault(q.getId(), MasteryService.difficultyPrior(q.getDifficulty()));

        double wSum = 0.0, tSum = 0.0, maxUrgency = 0.0, untestedMass = 0.0;
        for (QuestionSubtopic qs : tags) {
            if (qs.getSubtopic() == null) continue;
            double w = qs.getWeight() != null ? qs.getWeight().doubleValue() : 1.0;
            StudentSubtopicMastery m = masteryMap.get(qs.getSubtopic().getId());
            double theta = m != null && m.getTheta() != null
                    ? m.getTheta().doubleValue()
                    : tuning.initialTheta(band, qs.getSubtopic().getBand());
            int attempts = m != null && m.getAttempts() != null ? m.getAttempts() : 0;
            double recall = m != null ? masteryService.computeRecallProbability(m, now) : 0.5;
            tSum += w * theta;
            wSum += w;
            maxUrgency = Math.max(maxUrgency, 1.0 - recall);
            if (attempts == 0) untestedMass += w;
        }
        double thetaEff = wSum > 0 ? tSum / wSum : 0.0;
        double pCorrect = MasteryService.sigmoid(thetaEff - beta);
        double target = tuning.targetP(band);
        double infoGain = tuning.infoGain(pCorrect, target);
        double coverage = wSum > 0 ? untestedMass / wSum : (history.isEmpty() ? 1.0 : 0.5);

        double finalScore = tuning.getWeightInfo() * infoGain + tuning.getWeightReview() * maxUrgency
                + tuning.getWeightCoverage() * coverage;
        String sourceTag = untestedMass > 0 ? "EXPLORATION" : (maxUrgency > 0.4 ? "DUE_REVIEW" : "WEAK_TAGS");

        Map<String, Object> breakdown = new LinkedHashMap<>();
        breakdown.put("thetaEff", round4(thetaEff));
        breakdown.put("beta", round4(beta));
        breakdown.put("pCorrect", round4(pCorrect));
        breakdown.put("targetP", round4(target));
        breakdown.put("infoGain", round4(infoGain));
        breakdown.put("reviewUrgency", round4(maxUrgency));
        breakdown.put("coverage", round4(coverage));
        breakdown.put("finalScore", round4(finalScore));
        return new ScoredCandidate(q, pCorrect, finalScore, sourceTag, breakdown);
    }

    /** After every {@code confidenceRestoreAfterMisses} misses inside the ladder, one easy win. */
    private boolean confidenceRestoreDue(List<AdaptiveServedQuestion> history) {
        int misses = 0;
        for (int i = history.size() - 1; i >= 0; i--) {
            AdaptiveServedQuestion sq = history.get(i);
            if (SOURCE_CONFIDENCE_RESTORE.equals(sq.getSourceTag())) return false;
            if (Boolean.TRUE.equals(sq.getRemediationMode()) && sq.getAnsweredAt() != null
                    && sq.getOutcomeFraction() != null && sq.getOutcomeFraction().doubleValue() < 0.999) {
                misses++;
                if (misses >= tuning.getConfidenceRestoreAfterMisses()) return true;
            }
        }
        return false;
    }

    private Integer strongestSkill(Map<Integer, StudentSubtopicMastery> mastery, AdaptiveQuizSession session) {
        return mastery.entrySet().stream()
                .filter(e -> !Objects.equals(e.getKey(), session.getIsolatedSubtopicId())
                        && !Objects.equals(e.getKey(), session.getLadderRootSubtopicId()))
                .filter(e -> e.getValue().getAttempts() != null && e.getValue().getAttempts() > 0)
                .max(Comparator.comparingDouble(e -> RemediationLadder.thetaOf(e.getValue())))
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    private static double round4(double v) { return Math.round(v * 10000.0) / 10000.0; }

    record ScoredCandidate(Question question, double pCorrect, double finalScore, String sourceTag,
                                   Map<String, Object> breakdown) {}

    record Selection(ScoredCandidate candidate, String sourceTag, boolean countsTowardLength, boolean ladderItem) {}
}
