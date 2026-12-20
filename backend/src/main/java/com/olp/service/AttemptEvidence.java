package com.olp.service;

import com.olp.config.K3TuningProperties;

/**
 * How much an attempt says about what the child knows (Phase 3.5 Step 3.4). Classified from response
 * time before the attempt touches θ, so a guessed or tired answer cannot move mastery at full weight.
 */
public enum AttemptEvidence {
    /** Wrong and faster than anyone could read the item: a guess, not a misconception. */
    RAPID_GUESS,
    /** Far slower than the item usually takes, or late in a long child session. */
    FATIGUE,
    /** A considered answer: full evidence. Only a careful wrong answer counts toward isolation. */
    CAREFUL,
    /** Level-3 manipulative task: graded on interaction completion, never fed into θ. */
    SCAFFOLD;

    public double gain(K3TuningProperties tuning) {
        return switch (this) {
            case RAPID_GUESS -> tuning.getRapidGuessGain();
            case FATIGUE -> tuning.getFatigueGain();
            case CAREFUL -> tuning.getCarefulGain();
            case SCAFFOLD -> 0.0;
        };
    }

    /**
     * @param seconds         the child's response time, or null if unknown
     * @param expectedSeconds the item's typical response time, or null if it has no samples yet
     * @param correct         whether the answer was right (a right answer is never a guess)
     * @param sessionMinutes  minutes since the session started; null to skip the session-length rule
     */
    public static AttemptEvidence classify(Integer seconds, Double expectedSeconds, boolean correct,
                                           Long sessionMinutes, K3TuningProperties tuning) {
        if (sessionMinutes != null && sessionMinutes > tuning.getFatigueSessionMinutes()) {
            return FATIGUE;
        }
        if (seconds == null) return CAREFUL;
        double expected = expectedSeconds != null && expectedSeconds > 0 ? expectedSeconds : 0.0;
        double rapidCutoff = Math.max(tuning.getRapidGuessFloorSeconds(), tuning.getRapidGuessRatio() * expected);
        if (!correct && seconds < rapidCutoff) return RAPID_GUESS;
        if (expected > 0 && seconds > tuning.getFatigueRatio() * expected) return FATIGUE;
        return CAREFUL;
    }
}
