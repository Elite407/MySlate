package com.olp.dto;

/**
 * Result of a disambiguating probe. It never counts toward the session length or moves mastery: it only
 * settles which misconception explained the original answer.
 */
public class AdaptiveProbeResponse {
    private Integer questionId;
    /** True when the probe answer matched exactly one candidate misconception. */
    private boolean resolved;
    /** The misconception now recorded for the original answer (still AMBIGUOUS_REGROUPING if unresolved). */
    private String misconceptionTag;
    /** The child got the probe right, so the original answer was more likely a one-off slip. */
    private boolean probeCorrect;
    private String gentleHint;
    private boolean guardrailBlocked;
    private String guardrailReason;
    private boolean sessionPaused;

    public Integer getQuestionId() { return questionId; }
    public void setQuestionId(Integer questionId) { this.questionId = questionId; }
    public boolean isResolved() { return resolved; }
    public void setResolved(boolean resolved) { this.resolved = resolved; }
    public String getMisconceptionTag() { return misconceptionTag; }
    public void setMisconceptionTag(String misconceptionTag) { this.misconceptionTag = misconceptionTag; }
    public boolean isProbeCorrect() { return probeCorrect; }
    public void setProbeCorrect(boolean probeCorrect) { this.probeCorrect = probeCorrect; }
    public String getGentleHint() { return gentleHint; }
    public void setGentleHint(String gentleHint) { this.gentleHint = gentleHint; }
    public boolean isGuardrailBlocked() { return guardrailBlocked; }
    public void setGuardrailBlocked(boolean guardrailBlocked) { this.guardrailBlocked = guardrailBlocked; }
    public String getGuardrailReason() { return guardrailReason; }
    public void setGuardrailReason(String guardrailReason) { this.guardrailReason = guardrailReason; }
    public boolean isSessionPaused() { return sessionPaused; }
    public void setSessionPaused(boolean sessionPaused) { this.sessionPaused = sessionPaused; }
}
