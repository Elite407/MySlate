package com.olp.controller;

import com.olp.dto.ReadingCheckRequest;
import com.olp.dto.ReadingCheckResponse;
import com.olp.entity.AgeBand;
import com.olp.entity.ChildProfile;
import com.olp.entity.ChildSafetyEvent;
import com.olp.entity.Course;
import com.olp.entity.CourseStatus;
import com.olp.entity.Question;
import com.olp.entity.QuestionSubtopic;
import com.olp.entity.QuestionType;
import com.olp.entity.Subtopic;
import com.olp.entity.User;
import com.olp.repository.ChildProfileRepository;
import com.olp.repository.QuestionRepository;
import com.olp.repository.QuestionSubtopicRepository;
import com.olp.repository.SubtopicRepository;
import com.olp.security.ChildPrincipal;
import com.olp.service.AiGuardrailService;
import com.olp.service.AttemptEvidence;
import com.olp.service.ChildSafetyService;
import com.olp.service.MasteryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SlateReadingControllerTest {

    private ChildSafetyService childSafetyService;
    private ChildProfileRepository childProfileRepository;
    private QuestionRepository questionRepository;
    private MasteryService masteryService;
    private SlateReadingController controller;
    private ChildPrincipal principal;
    private ChildProfile child;
    private Course readingCourse;

    @BeforeEach
    void setUp() {
        childSafetyService = mock(ChildSafetyService.class);
        childProfileRepository = mock(ChildProfileRepository.class);
        questionRepository = mock(QuestionRepository.class);
        masteryService = mock(MasteryService.class);
        controller = new SlateReadingController(
                new AiGuardrailService(),
                childSafetyService,
                childProfileRepository,
                questionRepository,
                mock(SubtopicRepository.class),
                mock(QuestionSubtopicRepository.class),
                masteryService);
        principal = new ChildPrincipal(100, 7, "6-7");
        User parent = new User("Pat", "pat@family.test", "hash", "parent", "active");
        parent.setId(7);
        child = new ChildProfile(parent, "Mia", AgeBand.AGE_6_7);
        child.setId(100);
        when(childProfileRepository.findByIdAndParentId(100, 7)).thenReturn(Optional.of(child));
        readingCourse = new Course(parent, "K-3 Reading Foundations", "K-3 Reading", CourseStatus.PUBLISHED);
        readingCourse.setCategory("K-3 Reading");
        readingCourse.setId(21);
    }

    @Test
    void exactReadAloudMatchesAndRequiresChildPrincipal() {
        ReadingCheckResponse ok = controller.checkReadAloud(principal, new ReadingCheckRequest("cape", "cape"));
        assertTrue(ok.correct());
        assertFalse(ok.guardrailBlocked());
        assertThrows(AccessDeniedException.class,
                () -> controller.checkReadAloud(null, new ReadingCheckRequest("cape", "cape")));
    }

    @Test
    void wholeWordMatchRejectsSubstringsLikeScaredForRed() {
        ReadingCheckResponse substring = controller.checkReadAloud(principal, new ReadingCheckRequest("red", "scared"));
        assertFalse(substring.correct());
        assertFalse(substring.guardrailBlocked());

        ReadingCheckResponse phrase = controller.checkReadAloud(principal, new ReadingCheckRequest("red", "a red hat!"));
        assertTrue(phrase.correct());
    }

    @Test
    void recordsMasteryForValidAttemptsAndNeverForBlockedOnes() {
        Question q = new Question(readingCourse, null, "Read aloud: cake", QuestionType.SHORT_ANSWER,
                null, "cake", BigDecimal.ONE, BigDecimal.ZERO);
        q.setId(55);
        when(questionRepository.findByIdWithDetails(55)).thenReturn(Optional.of(q));

        ReadingCheckResponse hit = controller.checkReadAloud(principal,
                new ReadingCheckRequest(55, "wrong-client-word", "I read cake", 4));
        assertTrue(hit.correct());
        verify(masteryService).recordOutcome(
                eq(MasteryService.Learner.child(child)), eq(q), eq(BigDecimal.ONE), eq(4),
                eq(AttemptEvidence.CAREFUL), isNull());

        ReadingCheckResponse miss = controller.checkReadAloud(principal,
                new ReadingCheckRequest(55, "cake", "cak", 7));
        assertFalse(miss.correct());
        assertEquals("SILENT_E_OMISSION", miss.misconceptionTag());
        verify(masteryService).recordOutcome(
                eq(MasteryService.Learner.child(child)), eq(q), eq(BigDecimal.ZERO), eq(7),
                eq(AttemptEvidence.CAREFUL), eq("SILENT_E_OMISSION"));

        reset(masteryService);
        ReadingCheckResponse blocked = controller.checkReadAloud(principal,
                new ReadingCheckRequest(55, "cake", "Someone at home is hurting me", 5));
        assertTrue(blocked.guardrailBlocked());
        verifyNoInteractions(masteryService);
    }

    @Test
    void rejectsQuestionIdFromNonReadingCourse() {
        Course math = new Course(null, "K-3 Arithmetic", "K-3 Arithmetic", CourseStatus.PUBLISHED);
        math.setCategory("K-3 Arithmetic");
        Question q = new Question(math, null, "2+2", QuestionType.SHORT_ANSWER, null, "4", BigDecimal.ONE, BigDecimal.ZERO);
        q.setId(99);
        when(questionRepository.findByIdWithDetails(99)).thenReturn(Optional.of(q));

        assertThrows(IllegalArgumentException.class, () -> controller.checkReadAloud(
                principal, new ReadingCheckRequest(99, "cake", "4", 3)));
        verifyNoInteractions(masteryService);
    }

    @Test
    void diagnosesSilentEAndDigraphMissesWithoutSpoilers() {
        ReadingCheckResponse silentE = controller.checkReadAloud(principal, new ReadingCheckRequest("cake", "cak"));
        assertFalse(silentE.correct());
        assertEquals("SILENT_E_OMISSION", silentE.misconceptionTag());
        assertFalse(silentE.phonemeTip().isBlank());

        ReadingCheckResponse digraph = controller.checkReadAloud(principal, new ReadingCheckRequest("ship", "sip"));
        assertFalse(digraph.correct());
        assertEquals("DIGRAPH_CONFUSION_SH", digraph.misconceptionTag());
    }

    @Test
    void logsDistressAndPiiUnderVoiceInputSource() {
        ReadingCheckResponse distress = controller.checkReadAloud(
                principal, new ReadingCheckRequest("cake", "Someone at home is hurting me"));
        assertTrue(distress.guardrailBlocked());
        assertTrue(distress.sessionPaused());
        verify(childSafetyService).record(child, null, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS,
                ChildSafetyService.SOURCE_VOICE_INPUT);

        controller.checkReadAloud(principal, new ReadingCheckRequest("cake", "my email is kid@example.com"));
        verify(childSafetyService).record(child, null, ChildSafetyEvent.CATEGORY_PERSONAL_INFO,
                ChildSafetyService.SOURCE_VOICE_INPUT);
    }

    @Test
    void promptsKeepTheOrderChosenForThisChild() {
        SubtopicRepository subtopics = mock(SubtopicRepository.class);
        QuestionSubtopicRepository links = mock(QuestionSubtopicRepository.class);
        SlateReadingController withPrompts = new SlateReadingController(new AiGuardrailService(), childSafetyService,
                childProfileRepository, questionRepository, subtopics, links, masteryService);
        Subtopic skill = new Subtopic(readingCourse, null, "Silent-E Words", "silent-e-words");
        skill.setId(5);
        skill.setBand("6-7");
        QuestionSubtopic cake = promptItem(1, "cake", skill);
        QuestionSubtopic cape = promptItem(2, "cape", skill);
        when(subtopics.findPublishedCoursesWithBandedSubtopics()).thenReturn(List.of(readingCourse));
        when(subtopics.findBandedByCourseId(21)).thenReturn(List.of(skill));
        when(links.findBySubtopicIds(List.of(5))).thenReturn(List.of(cake, cape));
        when(masteryService.rankForPractice(child, List.of(cake, cape))).thenReturn(List.of(cape, cake));

        assertEquals(List.of("cape", "cake"), withPrompts.listPrompts(principal).stream()
                .map(SlateReadingController.StudioPromptDto::targetWord).toList());
    }

    private QuestionSubtopic promptItem(int id, String word, Subtopic skill) {
        Question q = new Question(readingCourse, null, "Read aloud: " + word, QuestionType.SHORT_ANSWER,
                null, word, BigDecimal.ONE, BigDecimal.ZERO);
        q.setId(id);
        q.setIsLatest(true);
        return new QuestionSubtopic(q, skill, BigDecimal.ONE, "MANUAL");
    }
}
