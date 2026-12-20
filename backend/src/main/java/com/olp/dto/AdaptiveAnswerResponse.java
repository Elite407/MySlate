package com.olp.dto;

import java.math.BigDecimal;

public class AdaptiveAnswerResponse {
    private Integer questionId;
    private String evaluationStatus;
    private BigDecimal awardedMarks;
    private BigDecimal maxMarks;
    private String correctAnswer;
    private String feedback;
    private boolean sessionCompleted;
    private String misconceptionTag;
    private String isolatedConcept;
    private String gentleHint;
    private boolean remediationMode;
    private Integer consecutiveMisses;
    private boolean guardrailBlocked;
    /** Why the input was not graded (e.g. CHILD_DISTRESS). Never the child's words. */
    private String guardrailReason;
    /** True when the session stopped for the child's wellbeing; the studio shows a calm break screen. */
    private boolean sessionPaused;
    /** Remediation ladder level after this answer: 0 frontier, 1 isolate, 2 prerequisite, 3 concrete scaffold. */
    private Integer remediationLevel;
    /** RAPID_GUESS, FATIGUE, CAREFUL or SCAFFOLD: how much weight the answer carried. */
    private String attemptEvidence;
    /** Two tired answers in a row: the session ended warmly instead of pushing on. */
    private boolean restSuggested;
    /** One more question that tells two possible misconceptions apart; answer it via the probe endpoint. */
    private String followUpProbe;
    // No diagnosedReason here: it can name the target word and is parent-facing only (stored on the served item).

    public Integer getQuestionId() { return questionId; }
    public void setQuestionId(Integer questionId) { this.questionId = questionId; }
    public String getEvaluationStatus() { return evaluationStatus; }
    public void setEvaluationStatus(String evaluationStatus) { this.evaluationStatus = evaluationStatus; }
    public BigDecimal getAwardedMarks() { return awardedMarks; }
    public void setAwardedMarks(BigDecimal awardedMarks) { this.awardedMarks = awardedMarks; }
    public BigDecimal getMaxMarks() { return maxMarks; }
    public void setMaxMarks(BigDecimal maxMarks) { this.maxMarks = maxMarks; }
    public String getCorrectAnswer() { return correctAnswer; }
    public void setCorrectAnswer(String correctAnswer) { this.correctAnswer = correctAnswer; }
    public String getFeedback() { return feedback; }
    public void setFeedback(String feedback) { this.feedback = feedback; }
    public boolean isSessionCompleted() { return sessionCompleted; }
    public void setSessionCompleted(boolean sessionCompleted) { this.sessionCompleted = sessionCompleted; }
    public String getMisconceptionTag() { return misconceptionTag; }
    public void setMisconceptionTag(String misconceptionTag) { this.misconceptionTag = misconceptionTag; }
    public String getIsolatedConcept() { return isolatedConcept; }
    public void setIsolatedConcept(String isolatedConcept) { this.isolatedConcept = isolatedConcept; }
    public String getGentleHint() { return gentleHint; }
    public void setGentleHint(String gentleHint) { this.gentleHint = gentleHint; }
    public boolean isRemediationMode() { return remediationMode; }
    public void setRemediationMode(boolean remediationMode) { this.remediationMode = remediationMode; }
    public Integer getConsecutiveMisses() { return consecutiveMisses; }
    public void setConsecutiveMisses(Integer consecutiveMisses) { this.consecutiveMisses = consecutiveMisses; }
    public boolean isGuardrailBlocked() { return guardrailBlocked; }
    public void setGuardrailBlocked(boolean guardrailBlocked) { this.guardrailBlocked = guardrailBlocked; }
    public String getGuardrailReason() { return guardrailReason; }
    public void setGuardrailReason(String guardrailReason) { this.guardrailReason = guardrailReason; }
    public boolean isSessionPaused() { return sessionPaused; }
    public void setSessionPaused(boolean sessionPaused) { this.sessionPaused = sessionPaused; }
    public Integer getRemediationLevel() { return remediationLevel; }
    public void setRemediationLevel(Integer remediationLevel) { this.remediationLevel = remediationLevel; }
    public String getAttemptEvidence() { return attemptEvidence; }
    public void setAttemptEvidence(String attemptEvidence) { this.attemptEvidence = attemptEvidence; }
    public boolean isRestSuggested() { return restSuggested; }
    public void setRestSuggested(boolean restSuggested) { this.restSuggested = restSuggested; }
    public String getFollowUpProbe() { return followUpProbe; }
    public void setFollowUpProbe(String followUpProbe) { this.followUpProbe = followUpProbe; }
}
