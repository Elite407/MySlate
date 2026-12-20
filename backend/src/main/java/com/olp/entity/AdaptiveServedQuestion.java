package com.olp.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(
    name = "adaptive_served_questions",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_adaptive_served_session_question", columnNames = {"session_id", "question_id"}),
        @UniqueConstraint(name = "uq_adaptive_served_session_order", columnNames = {"session_id", "order_index"})
    }
)
public class AdaptiveServedQuestion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "session_id", nullable = false)
    private AdaptiveQuizSession session;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "question_id", nullable = false)
    private Question question;

    @Column(name = "order_index", nullable = false)
    private Integer orderIndex;

    @Column(name = "predicted_p_correct", precision = 5, scale = 4)
    private BigDecimal predictedPCorrect;

    @Column(name = "final_score", precision = 8, scale = 4)
    private BigDecimal finalScore;

    @Column(name = "score_breakdown", columnDefinition = "TEXT")
    private String scoreBreakdown;

    @Column(name = "source_tag", length = 40)
    private String sourceTag;

    @Column(name = "misconception_tag", length = 80)
    private String misconceptionTag;

    @Column(name = "diagnosed_reason", columnDefinition = "TEXT")
    private String diagnosedReason;

    @Column(name = "isolated_concept", length = 120)
    private String isolatedConcept;

    @Column(name = "remediation_mode", nullable = false)
    private Boolean remediationMode = Boolean.FALSE;

    @Column(name = "gentle_hint", columnDefinition = "TEXT")
    private String gentleHint;

    /** Per-answer evidence (V19). Response time drives rapid-guess and fatigue detection. */
    @Column(name = "submitted_answer", columnDefinition = "TEXT")
    private String submittedAnswer;

    @Column(name = "outcome_fraction", precision = 5, scale = 4)
    private BigDecimal outcomeFraction;

    @Column(name = "response_seconds")
    private Integer responseSeconds;

    @Column(name = "answered_at")
    private LocalDateTime answeredAt;

    /** {@link com.olp.service.AttemptEvidence} name of the answer (V21). */
    @Column(name = "attempt_evidence", length = 20)
    private String attemptEvidence;

    /** Disambiguating probe for an ambiguous diagnosis, with its key and candidates; never sent to the child (V22). */
    @Column(name = "probe_json", columnDefinition = "TEXT")
    private String probeJson;

    @Column(name = "served_at", nullable = false, updatable = false)
    private LocalDateTime servedAt;

    public AdaptiveServedQuestion() {}

    @PrePersist
    protected void onCreate() {
        if (this.servedAt == null) this.servedAt = LocalDateTime.now();
        if (this.remediationMode == null) this.remediationMode = Boolean.FALSE;
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public AdaptiveQuizSession getSession() { return session; }
    public void setSession(AdaptiveQuizSession session) { this.session = session; }
    public Question getQuestion() { return question; }
    public void setQuestion(Question question) { this.question = question; }
    public Integer getOrderIndex() { return orderIndex; }
    public void setOrderIndex(Integer orderIndex) { this.orderIndex = orderIndex; }
    public BigDecimal getPredictedPCorrect() { return predictedPCorrect; }
    public void setPredictedPCorrect(BigDecimal predictedPCorrect) { this.predictedPCorrect = predictedPCorrect; }
    public BigDecimal getFinalScore() { return finalScore; }
    public void setFinalScore(BigDecimal finalScore) { this.finalScore = finalScore; }
    public String getScoreBreakdown() { return scoreBreakdown; }
    public void setScoreBreakdown(String scoreBreakdown) { this.scoreBreakdown = scoreBreakdown; }
    public String getSourceTag() { return sourceTag; }
    public void setSourceTag(String sourceTag) { this.sourceTag = sourceTag; }
    public String getMisconceptionTag() { return misconceptionTag; }
    public void setMisconceptionTag(String misconceptionTag) { this.misconceptionTag = misconceptionTag; }
    public String getDiagnosedReason() { return diagnosedReason; }
    public void setDiagnosedReason(String diagnosedReason) { this.diagnosedReason = diagnosedReason; }
    public String getIsolatedConcept() { return isolatedConcept; }
    public void setIsolatedConcept(String isolatedConcept) { this.isolatedConcept = isolatedConcept; }
    public Boolean getRemediationMode() { return remediationMode; }
    public void setRemediationMode(Boolean remediationMode) { this.remediationMode = remediationMode; }
    public String getGentleHint() { return gentleHint; }
    public void setGentleHint(String gentleHint) { this.gentleHint = gentleHint; }
    public LocalDateTime getServedAt() { return servedAt; }
    public void setServedAt(LocalDateTime servedAt) { this.servedAt = servedAt; }
    public String getSubmittedAnswer() { return submittedAnswer; }
    public void setSubmittedAnswer(String submittedAnswer) { this.submittedAnswer = submittedAnswer; }
    public BigDecimal getOutcomeFraction() { return outcomeFraction; }
    public void setOutcomeFraction(BigDecimal outcomeFraction) { this.outcomeFraction = outcomeFraction; }
    public Integer getResponseSeconds() { return responseSeconds; }
    public void setResponseSeconds(Integer responseSeconds) { this.responseSeconds = responseSeconds; }
    public LocalDateTime getAnsweredAt() { return answeredAt; }
    public void setAnsweredAt(LocalDateTime answeredAt) { this.answeredAt = answeredAt; }
    public String getAttemptEvidence() { return attemptEvidence; }
    public void setAttemptEvidence(String attemptEvidence) { this.attemptEvidence = attemptEvidence; }
    public String getProbeJson() { return probeJson; }
    public void setProbeJson(String probeJson) { this.probeJson = probeJson; }
}