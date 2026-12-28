package com.olp.service;

import com.olp.config.K3TuningProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Pure Step 3 formulas: developmental priors, asymmetric info gain, spacing caps, latency classes. */
class K3AdaptiveAlgorithmsTest {

    private final K3TuningProperties tuning = new K3TuningProperties();

    @Test
    void developmentalPriorUsesBandOffsetAndDepthAboveTheChildsBand() {
        assertEquals(-0.60, tuning.initialTheta("4-5", "4-5"), 1e-9);
        assertEquals(0.00, tuning.initialTheta("6-7", "6-7"), 1e-9);
        assertEquals(0.40, tuning.initialTheta("8-9", "8-9"), 1e-9);
        // A 4-5 child on an 8-9 skill sits two bands below it
        assertEquals(-0.60 - 0.35 * 2, tuning.initialTheta("4-5", "8-9"), 1e-9);
        // A skill below the child's band carries no penalty; an untagged skill counts as on-band
        assertEquals(0.40, tuning.initialTheta("8-9", "4-5"), 1e-9);
        assertEquals(0.00, tuning.initialTheta("6-7", null), 1e-9);
        // A missing band falls back to the middle band
        assertEquals(0.0, tuning.initialTheta(null, "8-9"), 1e-9);
    }

    @Test
    void everyAgeHasAQuestionNearItsTargetFromTheFirstDay() {
        for (String band : K3TuningProperties.BANDS) {
            double closest = java.util.stream.Stream.of("EASY", "MEDIUM", "HARD")
                    .mapToDouble(d -> MasteryService.sigmoid(tuning.initialTheta(band, band) - MasteryService.difficultyPrior(d)))
                    .map(p -> Math.abs(p - tuning.targetP(band))).min().orElseThrow();
            assertTrue(closest <= 0.08, band + " is " + closest + " from its target");
            double easiest = MasteryService.sigmoid(tuning.initialTheta(band, band) - MasteryService.difficultyPrior("EASY"));
            assertTrue(easiest >= tuning.getConfidenceRestoreMinP(), band + " can be given an easy win");
        }
    }

    @Test
    void targetDifficultyIsBandConditioned() {
        assertEquals(0.85, tuning.targetP("4-5"), 1e-9);
        assertEquals(0.80, tuning.targetP("6-7"), 1e-9);
        assertEquals(0.75, tuning.targetP("8-9"), 1e-9);
        assertEquals(0.80, tuning.targetP(null), 1e-9);
    }

    @Test
    void infoGainPenalisesTooEasyMoreThanTooHard() {
        double target = tuning.targetP("6-7");
        assertEquals(1.0, tuning.infoGain(target, target), 1e-9);
        // The old 1 - |p - P*| scored these two identically
        double tooEasy = tuning.infoGain(target + 0.15, target);
        double tooHard = tuning.infoGain(target - 0.15, target);
        assertTrue(tooHard > tooEasy, "an item a little too hard teaches more than one that is too easy");
        assertEquals(1.0 - 1.4 * 0.15, tooEasy, 1e-9);
        assertEquals(1.0 - 0.6 * 0.15, tooHard, 1e-9);
    }

    @Test
    void spacingCeilingFollowsTheBand() {
        assertEquals(30.0, tuning.halfLifeCap("4-5"));
        assertEquals(60.0, tuning.halfLifeCap("6-7"));
        assertEquals(90.0, tuning.halfLifeCap("8-9"));
        assertEquals(60.0, tuning.halfLifeCap(null));
    }

    @Test
    void attemptsAreClassifiedByLatencyBeforeTheyTouchTheta() {
        // Wrong and under max(2 s, 0.25 * expected): a guess
        assertEquals(AttemptEvidence.RAPID_GUESS, AttemptEvidence.classify(1, null, false, null, tuning));
        assertEquals(AttemptEvidence.RAPID_GUESS, AttemptEvidence.classify(4, 20.0, false, null, tuning));
        // A fast right answer is never a guess
        assertEquals(AttemptEvidence.CAREFUL, AttemptEvidence.classify(1, 20.0, true, null, tuning));
        // Over 3x the usual time: fatigue
        assertEquals(AttemptEvidence.FATIGUE, AttemptEvidence.classify(61, 20.0, false, null, tuning));
        assertEquals(AttemptEvidence.FATIGUE, AttemptEvidence.classify(61, 20.0, true, null, tuning));
        // Long child session: fatigue whatever the latency
        assertEquals(AttemptEvidence.FATIGUE, AttemptEvidence.classify(10, 20.0, false, 11L, tuning));
        assertEquals(AttemptEvidence.CAREFUL, AttemptEvidence.classify(10, 20.0, false, 10L, tuning));
        // Unknown timing or no item history: careful
        assertEquals(AttemptEvidence.CAREFUL, AttemptEvidence.classify(null, 20.0, false, null, tuning));
        assertEquals(AttemptEvidence.CAREFUL, AttemptEvidence.classify(300, null, false, null, tuning));
    }

    @Test
    void evidenceGainsScaleTheUpdate() {
        assertEquals(0.25, AttemptEvidence.RAPID_GUESS.gain(tuning));
        assertEquals(0.50, AttemptEvidence.FATIGUE.gain(tuning));
        assertEquals(1.00, AttemptEvidence.CAREFUL.gain(tuning));
        assertEquals(0.00, AttemptEvidence.SCAFFOLD.gain(tuning));
    }
}
