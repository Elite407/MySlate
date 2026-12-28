package com.olp.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Every tunable constant of the K-3 adaptive engine (Phase 3.5 Step 3), in one place so {@code eval/}
 * can sweep them through {@code app.k3.*} properties without a code change.
 */
@Component
@ConfigurationProperties(prefix = "app.k3")
public class K3TuningProperties {

    /** Bands in developmental order; a skill's distance above the child's band lowers its prior. */
    public static final List<String> BANDS = List.of("4-5", "6-7", "8-9");

    // ---- 3.1 developmental priors and target difficulty ------------------------------------
    private Map<String, Double> bandOffset = new HashMap<>(Map.of("4-5", -0.60, "6-7", 0.00, "8-9", 0.40));
    private double depthPenalty = 0.35;
    private Map<String, Double> pStar = new HashMap<>(Map.of("4-5", 0.85, "6-7", 0.80, "8-9", 0.75));
    /** Penalty per unit of probability below / above the target: too hard hurts less than too easy. */
    private double underTargetPenalty = 0.6;
    private double overTargetPenalty = 1.4;
    private double weightInfo = 1.00;
    private double weightReview = 0.60;
    private double weightCoverage = 0.50;

    // ---- 3.2 / 3.3 isolation trigger and exit ------------------------------------------------
    private int isolationMissThreshold = 2;
    private double repeatMisconceptionConfidence = 0.90;
    private int exitCorrectStreak = 2;
    /** An exit-streak answer must take at least this share of the item's typical time (not a fast guess). */
    private double exitMinSpeedRatio = 0.4;
    /*
     * Borders are distances from where this child started on this skill, because the start depends on the child's
     * age. One fixed border for everyone called a 4-year-old with two right answers "practising next".
     */
    /** This far below the start, a skill needs extra practice; back above it, with a streak, the practice ends. */
    private double lowMasteryMargin = 0.30;
    /** This far above the start, a skill is called strong. */
    private double strongMargin = 0.15;
    /** Too few answers to call anything strong. */
    private int strongMinAttempts = 3;

    // ---- 3.4 latency-gated updates -------------------------------------------------------------
    private int rapidGuessFloorSeconds = 2;
    private double rapidGuessRatio = 0.25;
    private double fatigueRatio = 3.0;
    /** Child sessions only: past this many minutes every answer is read as tired. */
    private int fatigueSessionMinutes = 10;
    private double rapidGuessGain = 0.25;
    private double fatigueGain = 0.50;
    private double carefulGain = 1.00;
    private int fatigueStreakToRest = 2;

    // ---- 3.5 retrievability-weighted spacing ---------------------------------------------------
    private double correctGrowth = 1.2;
    private double missBase = 0.4;
    private double missRecallWeight = 0.3;
    private double minHalfLifeDays = 0.5;
    private Map<String, Double> halfLifeCapDays = new HashMap<>(Map.of("4-5", 30.0, "6-7", 60.0, "8-9", 90.0));

    // ---- 3.6 remediation ladder ----------------------------------------------------------------
    /** Careful misses inside one ladder level before stepping down a level. */
    private int ladderStepDownMisses = 3;
    private int confidenceRestoreAfterMisses = 2;
    private double confidenceRestoreMinP = 0.80;

    // ---- derived helpers -------------------------------------------------------------------------

    /** θ₀ for a child in {@code childBand} on a skill taught at {@code skillBand}. */
    public double initialTheta(String childBand, String skillBand) {
        double offset = bandOffset.getOrDefault(childBand, 0.0);
        return offset - depthPenalty * depthAboveChild(childBand, skillBand);
    }

    /** At or below this θ the child needs more practice on the skill. */
    public double lowTheta(String childBand, String skillBand) {
        return initialTheta(childBand, skillBand) - lowMasteryMargin;
    }

    /** At or above this θ the skill counts as strong, given enough answers. */
    public double strongTheta(String childBand, String skillBand) {
        return initialTheta(childBand, skillBand) + strongMargin;
    }

    /** How many bands the skill sits above the child's band (0 if at or below, or either is unknown). */
    public static int depthAboveChild(String childBand, String skillBand) {
        if (childBand == null || skillBand == null) return 0;
        int child = BANDS.indexOf(childBand);
        int skill = BANDS.indexOf(skillBand);
        if (child < 0 || skill < 0) return 0;
        return Math.max(0, skill - child);
    }

    public double targetP(String childBand) {
        return pStar.getOrDefault(childBand, 0.80);
    }

    /** Asymmetric information gain: 1 at the target, falling faster on the too-easy side. */
    public double infoGain(double p, double target) {
        double penalty = p < target ? underTargetPenalty * (target - p) : overTargetPenalty * (p - target);
        return 1.0 - penalty;
    }

    public double halfLifeCap(String childBand) {
        return halfLifeCapDays.getOrDefault(childBand, 60.0);
    }

    // ---- getters / setters (property binding) --------------------------------------------------

    public Map<String, Double> getBandOffset() { return bandOffset; }
    public void setBandOffset(Map<String, Double> bandOffset) { this.bandOffset = bandOffset; }
    public double getDepthPenalty() { return depthPenalty; }
    public void setDepthPenalty(double depthPenalty) { this.depthPenalty = depthPenalty; }
    public Map<String, Double> getPStar() { return pStar; }
    public void setPStar(Map<String, Double> pStar) { this.pStar = pStar; }
    public double getUnderTargetPenalty() { return underTargetPenalty; }
    public void setUnderTargetPenalty(double underTargetPenalty) { this.underTargetPenalty = underTargetPenalty; }
    public double getOverTargetPenalty() { return overTargetPenalty; }
    public void setOverTargetPenalty(double overTargetPenalty) { this.overTargetPenalty = overTargetPenalty; }
    public double getWeightInfo() { return weightInfo; }
    public void setWeightInfo(double weightInfo) { this.weightInfo = weightInfo; }
    public double getWeightReview() { return weightReview; }
    public void setWeightReview(double weightReview) { this.weightReview = weightReview; }
    public double getWeightCoverage() { return weightCoverage; }
    public void setWeightCoverage(double weightCoverage) { this.weightCoverage = weightCoverage; }
    public int getIsolationMissThreshold() { return isolationMissThreshold; }
    public void setIsolationMissThreshold(int isolationMissThreshold) { this.isolationMissThreshold = isolationMissThreshold; }
    public double getRepeatMisconceptionConfidence() { return repeatMisconceptionConfidence; }
    public void setRepeatMisconceptionConfidence(double v) { this.repeatMisconceptionConfidence = v; }
    public int getExitCorrectStreak() { return exitCorrectStreak; }
    public void setExitCorrectStreak(int exitCorrectStreak) { this.exitCorrectStreak = exitCorrectStreak; }
    public double getExitMinSpeedRatio() { return exitMinSpeedRatio; }
    public void setExitMinSpeedRatio(double exitMinSpeedRatio) { this.exitMinSpeedRatio = exitMinSpeedRatio; }
    public double getLowMasteryMargin() { return lowMasteryMargin; }
    public void setLowMasteryMargin(double lowMasteryMargin) { this.lowMasteryMargin = lowMasteryMargin; }
    public double getStrongMargin() { return strongMargin; }
    public void setStrongMargin(double strongMargin) { this.strongMargin = strongMargin; }
    public int getStrongMinAttempts() { return strongMinAttempts; }
    public void setStrongMinAttempts(int strongMinAttempts) { this.strongMinAttempts = strongMinAttempts; }
    public int getRapidGuessFloorSeconds() { return rapidGuessFloorSeconds; }
    public void setRapidGuessFloorSeconds(int rapidGuessFloorSeconds) { this.rapidGuessFloorSeconds = rapidGuessFloorSeconds; }
    public double getRapidGuessRatio() { return rapidGuessRatio; }
    public void setRapidGuessRatio(double rapidGuessRatio) { this.rapidGuessRatio = rapidGuessRatio; }
    public double getFatigueRatio() { return fatigueRatio; }
    public void setFatigueRatio(double fatigueRatio) { this.fatigueRatio = fatigueRatio; }
    public int getFatigueSessionMinutes() { return fatigueSessionMinutes; }
    public void setFatigueSessionMinutes(int fatigueSessionMinutes) { this.fatigueSessionMinutes = fatigueSessionMinutes; }
    public double getRapidGuessGain() { return rapidGuessGain; }
    public void setRapidGuessGain(double rapidGuessGain) { this.rapidGuessGain = rapidGuessGain; }
    public double getFatigueGain() { return fatigueGain; }
    public void setFatigueGain(double fatigueGain) { this.fatigueGain = fatigueGain; }
    public double getCarefulGain() { return carefulGain; }
    public void setCarefulGain(double carefulGain) { this.carefulGain = carefulGain; }
    public int getFatigueStreakToRest() { return fatigueStreakToRest; }
    public void setFatigueStreakToRest(int fatigueStreakToRest) { this.fatigueStreakToRest = fatigueStreakToRest; }
    public double getCorrectGrowth() { return correctGrowth; }
    public void setCorrectGrowth(double correctGrowth) { this.correctGrowth = correctGrowth; }
    public double getMissBase() { return missBase; }
    public void setMissBase(double missBase) { this.missBase = missBase; }
    public double getMissRecallWeight() { return missRecallWeight; }
    public void setMissRecallWeight(double missRecallWeight) { this.missRecallWeight = missRecallWeight; }
    public double getMinHalfLifeDays() { return minHalfLifeDays; }
    public void setMinHalfLifeDays(double minHalfLifeDays) { this.minHalfLifeDays = minHalfLifeDays; }
    public Map<String, Double> getHalfLifeCapDays() { return halfLifeCapDays; }
    public void setHalfLifeCapDays(Map<String, Double> halfLifeCapDays) { this.halfLifeCapDays = halfLifeCapDays; }
    public int getLadderStepDownMisses() { return ladderStepDownMisses; }
    public void setLadderStepDownMisses(int ladderStepDownMisses) { this.ladderStepDownMisses = ladderStepDownMisses; }
    public int getConfidenceRestoreAfterMisses() { return confidenceRestoreAfterMisses; }
    public void setConfidenceRestoreAfterMisses(int v) { this.confidenceRestoreAfterMisses = v; }
    public double getConfidenceRestoreMinP() { return confidenceRestoreMinP; }
    public void setConfidenceRestoreMinP(double confidenceRestoreMinP) { this.confidenceRestoreMinP = confidenceRestoreMinP; }
}
