package com.olp.dto;

import jakarta.validation.constraints.NotNull;

public class AdaptiveAnswerRequest {
    @NotNull
    private Integer questionId;
    private String submittedAnswer;
    private Integer responseSeconds;
    /** Level-3 manipulative tasks are graded on whether the child finished the interaction, not on correctness. */
    private Boolean interactionCompleted;

    public Integer getQuestionId() { return questionId; }
    public void setQuestionId(Integer questionId) { this.questionId = questionId; }
    public String getSubmittedAnswer() { return submittedAnswer; }
    public void setSubmittedAnswer(String submittedAnswer) { this.submittedAnswer = submittedAnswer; }
    public Integer getResponseSeconds() { return responseSeconds; }
    public void setResponseSeconds(Integer responseSeconds) { this.responseSeconds = responseSeconds; }
    public Boolean getInteractionCompleted() { return interactionCompleted; }
    public void setInteractionCompleted(Boolean interactionCompleted) { this.interactionCompleted = interactionCompleted; }
}
