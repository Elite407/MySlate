package com.olp.service;

import com.olp.config.K3TuningProperties;
import com.olp.entity.*;
import com.olp.repository.QuestionStatsRepository;
import com.olp.repository.QuestionSubtopicRepository;
import com.olp.repository.StudentSubtopicMasteryRepository;
import com.olp.repository.SubtopicRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class MasteryService {

    public static final double K0 = 0.25;
    public static final double K_ITEM = 0.08;
    public static final double LOW_MASTERY_THETA_THRESHOLD = -0.35;

    private final StudentSubtopicMasteryRepository masteryRepository;
    private final QuestionStatsRepository questionStatsRepository;
    private final SubtopicRepository subtopicRepository;
    private final QuestionSubtopicRepository questionSubtopicRepository;
    private JdbcTemplate jdbcTemplate;
    private K3TuningProperties tuning = new K3TuningProperties();

    public MasteryService(
            StudentSubtopicMasteryRepository masteryRepository,
            QuestionStatsRepository questionStatsRepository,
            SubtopicRepository subtopicRepository,
            QuestionSubtopicRepository questionSubtopicRepository) {
        this.masteryRepository = masteryRepository;
        this.questionStatsRepository = questionStatsRepository;
        this.subtopicRepository = subtopicRepository;
        this.questionSubtopicRepository = questionSubtopicRepository;
    }

    @Autowired(required = false)
    public void setTuning(K3TuningProperties tuning) {
        if (tuning != null) this.tuning = tuning;
    }

    @Autowired(required = false)
    public void setJdbcTemplate(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public K3TuningProperties tuning() {
        return tuning;
    }

    /**
     * Whoever owns the tutoring state: a legacy LMS student or an Option B child. A null age band marks
     * a legacy learner, who keeps the flat prior and legacy target difficulty.
     */
    public record Learner(User student, ChildProfile child) {
        public static Learner of(User student) { return new Learner(student, null); }
        public static Learner child(ChildProfile child) { return new Learner(null, child); }
        public static Learner of(AdaptiveQuizSession session) {
            return session.getChildProfile() != null ? child(session.getChildProfile()) : of(session.getStudent());
        }
        public boolean isChild() { return child != null; }
        public boolean isPresent() { return (child != null && child.getId() != null) || (student != null && student.getId() != null); }
        public String ageBand() {
            return child != null ? AiGuardrailService.normalizeAgeBand(child.getAgeBand()) : null;
        }
    }

    /** One skill's tutoring state right after an answer was recorded. */
    public record SkillUpdate(Integer subtopicId, double theta, int consecutiveMisses, int consecutiveCorrect,
                              String previousMisconceptionTag) {}

    @Transactional
    public void seedColdStartMastery(User student, Course course) {
        if (student == null) return;
        seedColdStartMastery(Learner.of(student), course);
    }

    /** Creates missing mastery rows at the developmental prior θ₀ (Step 3.1). */
    @Transactional
    public void seedColdStartMastery(Learner learner, Course course) {
        if (learner == null || !learner.isPresent() || course == null) return;
        for (Subtopic subtopic : subtopicRepository.findByCourseId(course.getId())) {
            if (findMastery(learner, subtopic.getId()).isEmpty()) {
                masteryRepository.save(newMastery(learner, subtopic));
            }
        }
    }

    @Transactional
    public void recordOutcome(User student, Question question, BigDecimal outcomeFraction, Integer responseSeconds) {
        if (student == null) return;
        recordOutcome(Learner.of(student), question, outcomeFraction, responseSeconds, AttemptEvidence.CAREFUL, null);
    }

    /**
     * Updates θ, the item's difficulty and the per-skill streaks for one answer.
     *
     * <p>The gain is scaled by the evidence class (Step 3.4), so a guess moves θ at a quarter weight. Only
     * a careful wrong answer extends the miss streak that drives isolation (Step 3.2). A correct answer
     * extends the exit streak only when it was not a fast guess (Step 3.3).
     *
     * @return state of every skill the item is tagged with, keyed by subtopic id
     */
    @Transactional
    public Map<Integer, SkillUpdate> recordOutcome(Learner learner, Question question, BigDecimal outcomeFraction,
                                                   Integer responseSeconds, AttemptEvidence evidence,
                                                   String misconceptionTag) {
        if (learner == null || !learner.isPresent() || question == null || outcomeFraction == null) return Map.of();
        if (evidence == null) evidence = AttemptEvidence.CAREFUL;
        if (evidence == AttemptEvidence.SCAFFOLD) return Map.of();

        double outcome = Math.max(0.0, Math.min(1.0, outcomeFraction.doubleValue()));
        boolean correct = outcome >= 0.999;
        double gain = evidence.gain(tuning);
        LocalDateTime now = LocalDateTime.now();
        String band = learner.ageBand();

        QuestionStats stats = questionStatsRepository.findById(question.getId())
                .orElseGet(() -> new QuestionStats(question, BigDecimal.valueOf(difficultyPrior(question.getDifficulty()))));
        double beta = stats.getEloDifficulty() != null ? stats.getEloDifficulty().doubleValue() : 0.0;
        Double expectedSeconds = expectedSeconds(stats);

        List<QuestionSubtopic> tags = questionSubtopicRepository.findByQuestionIdWithSubtopic(question.getId());
        if ((tags == null || tags.isEmpty()) && question.getSubtopics() != null) {
            tags = question.getSubtopics();
        }
        if (tags == null) tags = List.of();

        double sumWeights = 0.0;
        double weightedThetaSum = 0.0;
        Map<QuestionSubtopic, StudentSubtopicMastery> masteryMap = new LinkedHashMap<>();
        for (QuestionSubtopic qs : tags) {
            if (qs.getSubtopic() == null) continue;
            double w = qs.getWeight() != null ? qs.getWeight().doubleValue() : 1.0;
            StudentSubtopicMastery m = findMastery(learner, qs.getSubtopic().getId())
                    .orElseGet(() -> newMastery(learner, qs.getSubtopic()));
            masteryMap.put(qs, m);
            weightedThetaSum += w * m.getTheta().doubleValue();
            sumWeights += w;
        }

        double thetaEff = sumWeights > 0 ? weightedThetaSum / sumWeights : 0.0;
        double error = outcome - sigmoid(thetaEff - beta);
        boolean tooFastForExit = correct && responseSeconds != null && expectedSeconds != null
                && responseSeconds < tuning.getExitMinSpeedRatio() * expectedSeconds;

        Map<Integer, SkillUpdate> updates = new LinkedHashMap<>();
        for (Map.Entry<QuestionSubtopic, StudentSubtopicMastery> entry : masteryMap.entrySet()) {
            QuestionSubtopic qs = entry.getKey();
            StudentSubtopicMastery m = entry.getValue();
            double w = qs.getWeight() != null ? qs.getWeight().doubleValue() : 1.0;
            double normalizedW = sumWeights > 0 ? (w / sumWeights) : 1.0;

            int attempts = m.getAttempts() != null ? m.getAttempts() : 0;
            double k = K0 / (1.0 + attempts / 10.0) * gain;
            BigDecimal thetaBefore = m.getTheta().setScale(3, RoundingMode.HALF_UP);
            BigDecimal thetaAfter = BigDecimal.valueOf(m.getTheta().doubleValue() + k * normalizedW * error)
                    .setScale(3, RoundingMode.HALF_UP);
            m.setTheta(thetaAfter);
            m.setAttempts(attempts + 1);

            if (learner.isChild() && jdbcTemplate != null && qs.getSubtopic().getId() != null) {
                BigDecimal deltaTheta = thetaAfter.subtract(thetaBefore).setScale(3, RoundingMode.HALF_UP);
                jdbcTemplate.update(
                        "INSERT INTO mastery_snapshots "
                                + "(child_profile_id, subtopic_id, course_id, theta_before, theta_after, delta_theta, source, response_seconds) "
                                + "SELECT ?, s.id, s.course_id, ?, ?, ?, COALESCE(NULLIF(UPPER(c.category), ''), 'PRACTICE'), ? "
                                + "FROM subtopics s LEFT JOIN courses c ON c.id = s.course_id WHERE s.id = ?",
                        learner.child().getId(), thetaBefore, thetaAfter, deltaTheta, responseSeconds,
                        qs.getSubtopic().getId());
            }

            String previousTag = m.getLastMisconceptionTag();
            int misses = m.getConsecutiveMisses() != null ? m.getConsecutiveMisses() : 0;
            int streak = m.getConsecutiveCorrect() != null ? m.getConsecutiveCorrect() : 0;
            double recall = computeRecallProbability(m, now);
            double hl = m.getHalfLifeDays() != null ? m.getHalfLifeDays().doubleValue() : 1.0;
            if (correct) {
                m.setCorrectCount((m.getCorrectCount() != null ? m.getCorrectCount() : 0) + 1);
                misses = 0;
                if (!tooFastForExit) streak++;
                hl = Math.min(tuning.halfLifeCap(band), hl * (1.0 + tuning.getCorrectGrowth() * (1.0 - recall)));
                m.setLastCorrectAt(now);
            } else {
                streak = 0;
                if (evidence == AttemptEvidence.CAREFUL) {
                    misses++;
                    if (misconceptionTag != null && !misconceptionTag.isBlank()) m.setLastMisconceptionTag(misconceptionTag);
                    hl = Math.max(tuning.getMinHalfLifeDays(),
                            hl * (tuning.getMissBase() + tuning.getMissRecallWeight() * recall));
                }
            }
            m.setConsecutiveMisses(misses);
            m.setConsecutiveCorrect(streak);
            m.setHalfLifeDays(BigDecimal.valueOf(hl).setScale(3, RoundingMode.HALF_UP));
            m.setLastResponseSeconds(responseSeconds);
            m.setLastSeenAt(now);
            masteryRepository.save(m);
            updates.put(qs.getSubtopic().getId(),
                    new SkillUpdate(qs.getSubtopic().getId(), m.getTheta().doubleValue(), misses, streak, previousTag));
        }

        int served = stats.getTimesServed() != null ? stats.getTimesServed() : 0;
        int correctCount = stats.getTimesCorrect() != null ? stats.getTimesCorrect() : 0;
        stats.setEloDifficulty(BigDecimal.valueOf(beta - K_ITEM * gain * error).setScale(3, RoundingMode.HALF_UP));
        stats.setTimesServed(served + 1);
        if (correct) stats.setTimesCorrect(correctCount + 1);
        if (responseSeconds != null && responseSeconds >= 0) {
            // Mean over timed answers only; dividing by times_served let untimed answers drag it to zero.
            int samples = stats.getResponseSamples() != null ? stats.getResponseSamples() : 0;
            double oldAvg = stats.getAvgSeconds() != null && samples > 0 ? stats.getAvgSeconds().doubleValue() : 0.0;
            double updatedAvg = (oldAvg * samples + responseSeconds) / (samples + 1.0);
            stats.setAvgSeconds(BigDecimal.valueOf(updatedAvg).setScale(2, RoundingMode.HALF_UP));
            stats.setResponseSamples(samples + 1);
        }
        questionStatsRepository.save(stats);
        return updates;
    }

    /**
     * Records the misconception a probe settled on, so a later repeat of it can isolate the skill after one
     * miss (Step 3.2). Theta is untouched: the probe is diagnostic, not practice.
     */
    @Transactional
    public void recordMisconception(Learner learner, Integer subtopicId, String misconceptionTag) {
        if (learner == null || !learner.isPresent() || subtopicId == null || misconceptionTag == null) return;
        findMastery(learner, subtopicId).ifPresent(m -> {
            m.setLastMisconceptionTag(misconceptionTag);
            masteryRepository.save(m);
        });
    }

    /** The item's typical response time, or null until at least one timed answer exists. */
    @Transactional(readOnly = true)
    public Double expectedSeconds(Question question) {
        if (question == null || question.getId() == null) return null;
        return questionStatsRepository.findById(question.getId()).map(MasteryService::expectedSeconds).orElse(null);
    }

    private static Double expectedSeconds(QuestionStats stats) {
        if (stats == null || stats.getAvgSeconds() == null) return null;
        int samples = stats.getResponseSamples() != null ? stats.getResponseSamples() : 0;
        return samples > 0 ? stats.getAvgSeconds().doubleValue() : null;
    }

    public double computeRecallProbability(StudentSubtopicMastery mastery, LocalDateTime now) {
        if (mastery == null || mastery.getLastCorrectAt() == null) return 0.5;
        double days = Math.max(0.0, Duration.between(mastery.getLastCorrectAt(), now).toMinutes() / 1440.0);
        double halfLife = mastery.getHalfLifeDays() != null ? mastery.getHalfLifeDays().doubleValue() : 1.0;
        if (halfLife <= 0.0) halfLife = 1.0;
        return Math.pow(2.0, -days / halfLife);
    }

    @Transactional(readOnly = true)
    public List<StudentSubtopicMastery> getStudentMasteryForCourse(Integer studentId, Integer courseId) {
        if (studentId == null || courseId == null) return List.of();
        return masteryRepository.findByStudentIdAndCourseId(studentId, courseId);
    }

    @Transactional(readOnly = true)
    public List<StudentSubtopicMastery> getMasteryForCourse(Learner learner, Integer courseId) {
        if (learner == null || courseId == null) return List.of();
        if (learner.isChild()) {
            return learner.child().getId() == null ? List.of()
                    : masteryRepository.findByChildProfileIdAndCourseId(learner.child().getId(), courseId);
        }
        return learner.student() == null ? List.of() : getStudentMasteryForCourse(learner.student().getId(), courseId);
    }

    /** A course is K-3 curriculum when its skills carry developmental bands (V19). */
    @Transactional(readOnly = true)
    public boolean isK3Curriculum(Integer courseId) {
        if (courseId == null) return false;
        return subtopicRepository.findByCourseId(courseId).stream().anyMatch(s -> s.getBand() != null);
    }

    public boolean shouldIsolateSubtopic(StudentSubtopicMastery mastery) {
        if (mastery == null) return false;
        int attempts = mastery.getAttempts() != null ? mastery.getAttempts() : 0;
        double theta = mastery.getTheta() != null ? mastery.getTheta().doubleValue() : 0.0;
        return attempts >= 2 && theta <= tuning.getLowMasteryThetaThreshold();
    }

    @Transactional(readOnly = true)
    public ParentMasterySummary summarizeParentMastery(Integer studentId, Integer courseId) {
        return summarize(getStudentMasteryForCourse(studentId, courseId));
    }

    @Transactional(readOnly = true)
    public ParentMasterySummary summarizeParentMastery(Learner learner, Integer courseId) {
        return summarize(getMasteryForCourse(learner, courseId));
    }

    private ParentMasterySummary summarize(List<StudentSubtopicMastery> list) {
        List<String> strengths = new ArrayList<>();
        List<String> focusGaps = new ArrayList<>();
        for (StudentSubtopicMastery m : list) {
            if (m.getSubtopic() == null) continue;
            String name = m.getSubtopic().getName();
            int attempts = m.getAttempts() != null ? m.getAttempts() : 0;
            if (attempts == 0) continue;
            double theta = m.getTheta() != null ? m.getTheta().doubleValue() : 0.0;
            if (theta >= 0.25) {
                strengths.add("Strong grasp of " + name);
            } else if (theta <= tuning.getLowMasteryThetaThreshold()) {
                focusGaps.add("Practicing next: " + name);
            }
        }
        return new ParentMasterySummary(strengths, focusGaps);
    }

    private static final double STRONG_THETA = 0.25;

    /**
     * Orders the reading and writing studios' items for one child, best next item first, using the same
     * score as the arithmetic sessions. Studios have no session row, so the ladder is expressed as tiers:
     * a shaky prerequisite of a skill the child keeps missing, then the child's own level, then untried
     * easier skills, then harder skills whose prerequisite is not strong yet.
     */
    @Transactional(readOnly = true)
    public List<QuestionSubtopic> rankForPractice(ChildProfile child, List<QuestionSubtopic> items) {
        if (child == null || child.getId() == null || items.isEmpty()) return items;
        Learner learner = Learner.child(child);
        String band = learner.ageBand();
        LocalDateTime now = LocalDateTime.now();

        Map<Integer, StudentSubtopicMastery> mastery = new HashMap<>();
        items.stream().map(i -> i.getSubtopic().getCourse().getId()).distinct()
                .flatMap(courseId -> getMasteryForCourse(learner, courseId).stream())
                .forEach(m -> mastery.put(m.getSubtopic().getId(), m));

        Set<Integer> shakyPrerequisites = new HashSet<>();
        for (QuestionSubtopic item : items) {
            Subtopic prerequisite = item.getSubtopic().getParent();
            if (prerequisite != null && isStruggling(mastery.get(item.getSubtopic().getId()))
                    && consecutiveCorrect(mastery.get(prerequisite.getId())) < tuning.getExitCorrectStreak()) {
                shakyPrerequisites.add(prerequisite.getId());
            }
        }

        Map<Integer, Double> betas = new HashMap<>();
        questionStatsRepository.findAllById(items.stream().map(i -> i.getQuestion().getId()).distinct().toList())
                .forEach(st -> betas.put(st.getQuestionId(), st.getEloDifficulty().doubleValue()));

        // Equally good items come out in a different order each day instead of always the same first word.
        List<QuestionSubtopic> ranked = new ArrayList<>(items);
        ranked.sort(Comparator.comparing(i -> i.getQuestion().getId()));
        Collections.shuffle(ranked, new Random(child.getId() * 31L + now.toLocalDate().toEpochDay()));

        Map<QuestionSubtopic, Integer> tiers = new IdentityHashMap<>();
        Map<QuestionSubtopic, Double> scores = new IdentityHashMap<>();
        for (QuestionSubtopic item : ranked) {
            Subtopic skill = item.getSubtopic();
            StudentSubtopicMastery m = mastery.get(skill.getId());
            tiers.put(item, shakyPrerequisites.contains(skill.getId()) ? 0 : practiceTier(skill, band, mastery));

            double theta = m != null && m.getTheta() != null ? m.getTheta().doubleValue() : initialTheta(learner, skill);
            double beta = betas.getOrDefault(item.getQuestion().getId(), difficultyPrior(item.getQuestion().getDifficulty()));
            scores.put(item, tuning.getWeightInfo() * tuning.infoGain(sigmoid(theta - beta), tuning.targetP(band))
                    + tuning.getWeightReview() * (1.0 - computeRecallProbability(m, now))
                    + tuning.getWeightCoverage() * (isUntried(m) ? 1.0 : 0.0));
        }
        ranked.sort(Comparator.<QuestionSubtopic>comparingInt(tiers::get)
                .thenComparing(Comparator.<QuestionSubtopic>comparingDouble(scores::get).reversed()));
        return ranked;
    }

    private static int practiceTier(Subtopic skill, String band, Map<Integer, StudentSubtopicMastery> mastery) {
        if (!isUntried(mastery.get(skill.getId())) || Objects.equals(skill.getBand(), band)) return 1;
        if (K3TuningProperties.depthAboveChild(band, skill.getBand()) == 0) return 2;
        StudentSubtopicMastery prerequisite = skill.getParent() == null ? null : mastery.get(skill.getParent().getId());
        boolean ready = !isUntried(prerequisite) && prerequisite.getTheta() != null
                && prerequisite.getTheta().doubleValue() >= STRONG_THETA;
        return ready ? 1 : 3;
    }

    private boolean isStruggling(StudentSubtopicMastery m) {
        return m != null && (shouldIsolateSubtopic(m)
                || (m.getConsecutiveMisses() != null && m.getConsecutiveMisses() >= tuning.getIsolationMissThreshold()));
    }

    private static boolean isUntried(StudentSubtopicMastery m) {
        return m == null || m.getAttempts() == null || m.getAttempts() == 0;
    }

    private static int consecutiveCorrect(StudentSubtopicMastery m) {
        return m == null || m.getConsecutiveCorrect() == null ? 0 : m.getConsecutiveCorrect();
    }

    public record ParentMasterySummary(List<String> strengths, List<String> focusGaps) {}

    /** θ₀ for a learner who has never practised this skill. */
    public double initialTheta(Learner learner, Subtopic subtopic) {
        return tuning.initialTheta(learner != null ? learner.ageBand() : null, subtopic != null ? subtopic.getBand() : null);
    }

    private Optional<StudentSubtopicMastery> findMastery(Learner learner, Integer subtopicId) {
        if (learner.isChild()) {
            return masteryRepository.findByChildProfileIdAndSubtopicId(learner.child().getId(), subtopicId);
        }
        return masteryRepository.findByStudentIdAndSubtopicId(learner.student().getId(), subtopicId);
    }

    private StudentSubtopicMastery newMastery(Learner learner, Subtopic subtopic) {
        StudentSubtopicMastery m = learner.isChild()
                ? StudentSubtopicMastery.forChild(learner.child(), subtopic)
                : new StudentSubtopicMastery(learner.student(), subtopic);
        m.setTheta(BigDecimal.valueOf(initialTheta(learner, subtopic)).setScale(3, RoundingMode.HALF_UP));
        return m;
    }

    public static double sigmoid(double x) {
        return 1.0 / (1.0 + Math.exp(-x));
    }

    public static double difficultyPrior(String difficulty) {
        if (difficulty == null) return 0.0;
        return switch (difficulty.trim().toUpperCase()) {
            case "EASY" -> -0.5;
            case "HARD" -> 0.5;
            default -> 0.0;
        };
    }
}
