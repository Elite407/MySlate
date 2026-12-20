package com.olp.dto;

import jakarta.validation.constraints.NotNull;

/** The child's answer to the follow-up probe of an ambiguous diagnosis. */
public class AdaptiveProbeAnswerRequest {
    /** The original served question whose diagnosis the probe resolves. */
    @NotNull
    private Integer questionId;
    private String submittedAnswer;

    public Integer getQuestionId() { return questionId; }
    public void setQuestionId(Integer questionId) { this.questionId = questionId; }
    public String getSubmittedAnswer() { return submittedAnswer; }
    public void setSubmittedAnswer(String submittedAnswer) { this.submittedAnswer = submittedAnswer; }
}
