package com.olp.service;

import com.olp.dto.AdaptiveAnswerResponse;
import com.olp.dto.AdaptiveNextQuestionResponse;
import com.olp.dto.AdaptiveSessionReportResponse;
import com.olp.dto.AdaptiveSessionResponse;
import com.olp.dto.SubtopicMasteryDto;
import com.olp.entity.AdaptiveQuizSession;
import com.olp.entity.AdaptiveServedQuestion;
import com.olp.entity.Question;
import com.olp.entity.StudentSubtopicMastery;
import com.olp.service.MasteryService.Learner;

import java.time.LocalDateTime;
import java.util.List;

import static com.olp.service.AdaptiveQuizService.LEVEL_FRONTIER;
import static com.olp.service.AdaptiveQuizService.SOURCE_CONFIDENCE_RESTORE;
import static com.olp.service.AdaptiveQuizService.SOURCE_SCAFFOLD;

/** Turns a practice session into what the child's screen and the end-of-session report need. */
class PracticeResponses {

    private final MasteryService masteryService;
    private final RemediationLadder ladder;

    PracticeResponses(MasteryService masteryService, RemediationLadder ladder) {
        this.masteryService = masteryService;
        this.ladder = ladder;
    }

    AdaptiveSessionResponse toSessionResponse(AdaptiveQuizSession s) {
        AdaptiveSessionResponse res = new AdaptiveSessionResponse();
        res.setSessionId(s.getId());
        res.setCourseId(s.getCourse().getId());
        res.setTargetLength(s.getTargetLength());
        res.setQuestionsServed(s.getQuestionsServed());
        res.setStatus(s.getStatus());
        return res;
    }

    AdaptiveNextQuestionResponse toNextResponse(AdaptiveQuizSession session, AdaptiveServedQuestion served) {
        Question q = served.getQuestion();
        boolean ladderItem = Boolean.TRUE.equals(served.getRemediationMode());
        AdaptiveNextQuestionResponse res = new AdaptiveNextQuestionResponse();
        res.setSessionId(session.getId());
        res.setQuestionId(q.getId());
        res.setOrderIndex(served.getOrderIndex());
        res.setQuestionText(q.getQuestionText());
        res.setQuestionType(q.getQuestionType() != null ? q.getQuestionType().name() : null);
        res.setOptionsJson(q.getOptionsJson());
        res.setPredictedCorrectProbability(served.getPredictedPCorrect());
        res.setSourceTag(served.getSourceTag());
        res.setRemediationMode(ladderItem);
        res.setIsolatedConcept(ladderItem ? served.getIsolatedConcept() : null);
        res.setRemediationLevel(RemediationLadder.level(session));
        res.setScaffold(SOURCE_SCAFFOLD.equals(served.getSourceTag()));
        res.setCountsTowardLength(!SOURCE_CONFIDENCE_RESTORE.equals(served.getSourceTag()));
        res.setSubtopicNames(q.getSubtopics() != null
                ? q.getSubtopics().stream().filter(qs -> qs.getSubtopic() != null).map(qs -> qs.getSubtopic().getName()).toList()
                : List.of());
        return res;
    }

    AdaptiveSessionReportResponse report(AdaptiveQuizSession session, List<AdaptiveServedQuestion> history) {
        Learner learner = Learner.of(session);
        Integer courseId = session.getCourse().getId();
        MasteryService.ParentMasterySummary parentSummary = masteryService.summarizeParentMastery(learner, courseId);
        List<String> misconceptions = history.stream()
                .map(AdaptiveServedQuestion::getMisconceptionTag)
                .filter(tag -> tag != null && !tag.isBlank())
                .distinct()
                .toList();

        AdaptiveSessionReportResponse report = new AdaptiveSessionReportResponse();
        report.setSessionId(session.getId());
        report.setCourseId(courseId);
        report.setStatus(session.getStatus());
        report.setQuestionsServed(session.getQuestionsServed());
        report.setMasteryMap(toMasteryDtos(ladder.masteryFor(session)));
        report.setStrengthsSummary(parentSummary != null ? parentSummary.strengths() : List.of());
        report.setFocusGapsSummary(parentSummary != null ? parentSummary.focusGaps() : List.of());
        report.setDiagnosedMisconceptions(misconceptions);
        return report;
    }

    private List<SubtopicMasteryDto> toMasteryDtos(List<StudentSubtopicMastery> list) {
        LocalDateTime now = LocalDateTime.now();
        return list.stream().map(m -> {
            SubtopicMasteryDto dto = new SubtopicMasteryDto();
            dto.setSubtopicId(m.getSubtopic().getId());
            dto.setName(m.getSubtopic().getName());
            dto.setSlug(m.getSubtopic().getSlug());
            dto.setTheta(m.getTheta());
            dto.setAttempts(m.getAttempts());
            dto.setCorrectCount(m.getCorrectCount());
            dto.setHalfLifeDays(m.getHalfLifeDays());
            dto.setRecallProbability(Math.round(masteryService.computeRecallProbability(m, now) * 1000.0) / 1000.0);
            return dto;
        }).toList();
    }

    static void fillLadderState(AdaptiveAnswerResponse res, AdaptiveQuizSession session) {
        res.setRemediationMode(RemediationLadder.level(session) > LEVEL_FRONTIER);
        res.setRemediationLevel(RemediationLadder.level(session));
        res.setConsecutiveMisses(session.getConsecutiveMisses());
    }
}
