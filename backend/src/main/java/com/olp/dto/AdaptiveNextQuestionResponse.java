package com.olp.dto;

import java.math.BigDecimal;
import java.util.List;

public class AdaptiveNextQuestionResponse {
    private Integer sessionId;
    private Integer questionId;
    private Integer orderIndex;
    private String questionText;
    private String questionType;
    private String optionsJson;
    private BigDecimal predictedCorrectProbability;
    private String sourceTag;
    private List<String> subtopicNames;
    private Boolean remediationMode;
    private String isolatedConcept;
    private Integer remediationLevel;
    /** True for a level-3 manipulative task: render it with blocks or a number line and report completion. */
    private boolean scaffold;
    /** False for a confidence-restore item, which does not count toward the session length. */
    private boolean countsTowardLength = true;

    public Integer getSessionId() { return sessionId; }
    public void setSessionId(Integer sessionId) { this.sessionId = sessionId; }
    public Integer getQuestionId() { return questionId; }
    public void setQuestionId(Integer questionId) { this.questionId = questionId; }
    public Integer getOrderIndex() { return orderIndex; }
    public void setOrderIndex(Integer orderIndex) { this.orderIndex = orderIndex; }
    public String getQuestionText() { return questionText; }
    public void setQuestionText(String questionText) { this.questionText = questionText; }
    public String getQuestionType() { return questionType; }
    public void setQuestionType(String questionType) { this.questionType = questionType; }
    public String getOptionsJson() { return optionsJson; }
    public void setOptionsJson(String optionsJson) { this.optionsJson = optionsJson; }
    public BigDecimal getPredictedCorrectProbability() { return predictedCorrectProbability; }
    public void setPredictedCorrectProbability(BigDecimal predictedCorrectProbability) { this.predictedCorrectProbability = predictedCorrectProbability; }
    public String getSourceTag() { return sourceTag; }
    public void setSourceTag(String sourceTag) { this.sourceTag = sourceTag; }
    public List<String> getSubtopicNames() { return subtopicNames; }
    public void setSubtopicNames(List<String> subtopicNames) { this.subtopicNames = subtopicNames; }
    public Boolean getRemediationMode() { return remediationMode; }
    public void setRemediationMode(Boolean remediationMode) { this.remediationMode = remediationMode; }
    public String getIsolatedConcept() { return isolatedConcept; }
    public void setIsolatedConcept(String isolatedConcept) { this.isolatedConcept = isolatedConcept; }
    public Integer getRemediationLevel() { return remediationLevel; }
    public void setRemediationLevel(Integer remediationLevel) { this.remediationLevel = remediationLevel; }
    public boolean isScaffold() { return scaffold; }
    public void setScaffold(boolean scaffold) { this.scaffold = scaffold; }
    public boolean isCountsTowardLength() { return countsTowardLength; }
    public void setCountsTowardLength(boolean countsTowardLength) { this.countsTowardLength = countsTowardLength; }
}
