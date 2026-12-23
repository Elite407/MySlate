package com.olp.controller;

import com.olp.dto.WritingCheckRequest;
import com.olp.dto.WritingCheckResponse;
import com.olp.entity.AgeBand;
import com.olp.entity.ChildProfile;
import com.olp.entity.ChildSafetyEvent;
import com.olp.entity.Course;
import com.olp.entity.CourseStatus;
import com.olp.entity.Question;
import com.olp.entity.QuestionStats;
import com.olp.entity.QuestionSubtopic;
import com.olp.entity.QuestionType;
import com.olp.entity.Subtopic;
import com.olp.entity.User;
import com.olp.repository.ChildProfileRepository;
import com.olp.repository.CourseRepository;
import com.olp.repository.QuestionRepository;
import com.olp.repository.QuestionStatsRepository;
import com.olp.repository.QuestionSubtopicRepository;
import com.olp.repository.SubtopicRepository;
import com.olp.security.ChildPrincipal;
import com.olp.service.AiGuardrailService;
import com.olp.service.AttemptEvidence;
import com.olp.service.ChildSafetyService;
import com.olp.service.MasteryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SlateWritingAndSeederTest {

    private ChildSafetyService safetyService;
    private QuestionRepository questionRepository;
    private QuestionSubtopicRepository questionSubtopicRepository;
    private QuestionStatsRepository questionStatsRepository;
    private MasteryService masteryService;
    private SlateWritingController writingController;
    private CourseRepository courseRepository;
    private SubtopicRepository subtopicRepository;
    private InternalSkillController seederController;
    private ChildPrincipal principal;
    private ChildProfile child;
    private Course writingCourse;

    @BeforeEach
    void setUp() {
        safetyService = mock(ChildSafetyService.class);
        ChildProfileRepository childRepo = mock(ChildProfileRepository.class);
        questionRepository = mock(QuestionRepository.class);
        questionSubtopicRepository = mock(QuestionSubtopicRepository.class);
        questionStatsRepository = mock(QuestionStatsRepository.class);
        masteryService = mock(MasteryService.class);
        subtopicRepository = mock(SubtopicRepository.class);
        writingController = new SlateWritingController(
                new AiGuardrailService(), safetyService, childRepo,
                questionRepository, subtopicRepository, questionSubtopicRepository, masteryService);

        User parent = new User("Pat", "pat@family.test", "hash", "parent", "active");
        parent.setId(7);
        child = new ChildProfile(parent, "Mia", AgeBand.AGE_4_5);
        child.setId(100);
        principal = new ChildPrincipal(100, 7, "4-5");
        when(childRepo.findByIdAndParentId(100, 7)).thenReturn(Optional.of(child));
        writingCourse = new Course(parent, "K-3 Writing Foundations", "K-3 Writing", CourseStatus.PUBLISHED);
        writingCourse.setCategory("K-3 Writing");
        writingCourse.setId(22);

        courseRepository = mock(CourseRepository.class);
        seederController = new InternalSkillController(
                courseRepository, subtopicRepository, questionRepository, questionSubtopicRepository, questionStatsRepository);
    }

    @Test
    void detectsBdReversalAndLogsWritingInputSafety() {
        WritingCheckResponse rev = writingController.checkWriting(
                principal, new WritingCheckRequest("boy", "doy", "reversed"));
        assertFalse(rev.correct());
        assertTrue(rev.reversalDetected());
        assertEquals("LETTER_REVERSAL_BD", rev.misconceptionTag());

        WritingCheckResponse distress = writingController.checkWriting(
                principal, new WritingCheckRequest("boy", "I hate myself", ""));
        assertTrue(distress.sessionPaused());
        verify(safetyService).record(child, null, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS,
                ChildSafetyService.SOURCE_WRITING_INPUT);
    }

    @Test
    void emptySubmissionIsNeverCorrect() {
        for (String blank : new String[] {null, "", "   "}) {
            WritingCheckResponse res = writingController.checkWriting(
                    principal, new WritingCheckRequest("boy", blank, ""));
            assertFalse(res.correct());
            assertEquals("NOTHING_TO_CHECK", res.misconceptionTag());
        }
        assertFalse(writingController.checkWriting(
                principal, new WritingCheckRequest("boy", "", "made-up")).correct());
    }

    @Test
    void reversedOrUnclearDrawingIsNotPraisedEvenWhenSpellingIsRight() {
        for (String text : new String[] {"boy", ""}) {
            WritingCheckResponse reversed = writingController.checkWriting(
                    principal, new WritingCheckRequest("boy", text, "reversed"));
            assertFalse(reversed.correct());
            assertTrue(reversed.reversalDetected());
            assertEquals("STROKE_DIRECTION_REVERSAL", reversed.misconceptionTag());
            assertTrue(reversed.gentleHint().contains("facing the other way"), reversed.gentleHint());

            WritingCheckResponse unclear = writingController.checkWriting(
                    principal, new WritingCheckRequest("boy", text, "unclear"));
            assertFalse(unclear.correct());
            assertFalse(unclear.reversalDetected());
            assertEquals("STROKE_UNCLEAR", unclear.misconceptionTag());
        }
    }

    @Test
    void praiseNamesOnlyWhatWasChecked() {
        WritingCheckResponse both = writingController.checkWriting(
                principal, new WritingCheckRequest("boy", "Boy", "forward"));
        WritingCheckResponse traced = writingController.checkWriting(
                principal, new WritingCheckRequest("boy", "", "forward"));
        WritingCheckResponse spelled = writingController.checkWriting(
                principal, new WritingCheckRequest("boy", "boy", ""));
        assertTrue(both.correct() && traced.correct() && spelled.correct());
        assertTrue(traced.gentleHint().contains("tracing"));
        assertFalse(spelled.gentleHint().contains("letter"));

        assertFalse(writingController.checkWriting(
                principal, new WritingCheckRequest("boy", "bay", "forward")).correct());
    }

    @Test
    void recordsMasteryForValidChecksOnlyAndNeverForBlockedOrEmpty() {
        Question q = new Question(writingCourse, null, "Trace b and spell: boy", QuestionType.SHORT_ANSWER,
                null, "boy", BigDecimal.ONE, BigDecimal.ZERO);
        q.setId(77);
        when(questionRepository.findByIdWithDetails(77)).thenReturn(Optional.of(q));

        assertTrue(writingController.checkWriting(
                principal, new WritingCheckRequest(77, "wrong-word", "boy", "forward", 9)).correct());
        verify(masteryService).recordOutcome(
                eq(MasteryService.Learner.child(child)), eq(q), eq(BigDecimal.ONE), eq(9),
                eq(AttemptEvidence.CAREFUL), isNull());

        assertFalse(writingController.checkWriting(
                principal, new WritingCheckRequest(77, "boy", "doy", "reversed", 11)).correct());
        verify(masteryService).recordOutcome(
                eq(MasteryService.Learner.child(child)), eq(q), eq(BigDecimal.ZERO), eq(11),
                eq(AttemptEvidence.CAREFUL), eq("LETTER_REVERSAL_BD"));

        reset(masteryService);
        writingController.checkWriting(principal, new WritingCheckRequest(77, "boy", "", "", 3));
        writingController.checkWriting(principal, new WritingCheckRequest(77, "boy", "", "unclear", 4));
        writingController.checkWriting(principal, new WritingCheckRequest(77, "boy", "I hate myself", "forward", 5));
        verifyNoInteractions(masteryService);
    }

    @Test
    void seederCreatesTaggedQuestionWithStats() {
        Subtopic skill = new Subtopic(writingCourse, null, "CVC Spelling", "cvc-spelling");
        skill.setId(15);
        when(subtopicRepository.findById(15)).thenReturn(Optional.of(skill));
        when(questionRepository.save(any(Question.class))).thenAnswer(inv -> {
            Question saved = inv.getArgument(0);
            saved.setId(201);
            return saved;
        });

        ResponseEntity<InternalSkillController.SkillQuestionDto> created = seederController.createQuestion(
                15,
                new InternalSkillController.CreateQuestionRequest("Spell: sun", "sun", "MEDIUM", "Blend s-u-n."),
                new User("Admin", "a@olp.com", "h", "admin", "active"));
        assertEquals(201, created.getStatusCode().value());
        assertEquals(201, created.getBody().questionId());
        assertEquals("MEDIUM", created.getBody().difficulty());
        verify(questionSubtopicRepository).save(any(QuestionSubtopic.class));
        verify(questionStatsRepository).save(any(QuestionStats.class));
    }

    @Test
    void seederValidatesBandAndSameCoursePrerequisite() {
        Course math = new Course(new User(), "K-3 Arithmetic", "Math", CourseStatus.PUBLISHED);
        math.setId(12);
        Course other = new Course(new User(), "Other", "Other", CourseStatus.PUBLISHED);
        other.setId(99);
        Subtopic wrongParent = new Subtopic(other, null, "Wrong", "wrong");
        wrongParent.setId(50);
        Subtopic goodParent = new Subtopic(math, null, "Counting", "counting");
        goodParent.setId(1);

        when(courseRepository.findById(12)).thenReturn(Optional.of(math));
        when(subtopicRepository.findById(50)).thenReturn(Optional.of(wrongParent));
        when(subtopicRepository.findById(1)).thenReturn(Optional.of(goodParent));
        when(subtopicRepository.findByCourseIdAndSlug(12, "addition-bonds")).thenReturn(Optional.empty());
        when(subtopicRepository.save(any(Subtopic.class))).thenAnswer(inv -> {
            Subtopic s = inv.getArgument(0);
            s.setId(2);
            return s;
        });

        assertThrows(IllegalArgumentException.class, () -> seederController.createSkill(
                12, new InternalSkillController.CreateSkillRequest("Bad", "10-12", null, null)));
        assertThrows(IllegalArgumentException.class, () -> seederController.createSkill(
                12, new InternalSkillController.CreateSkillRequest("Bad", "4-5", null, 50)));

        ResponseEntity<InternalSkillController.SkillNodeDto> ok = seederController.createSkill(
                12, new InternalSkillController.CreateSkillRequest("Addition Bonds", "4-5", null, 1));
        assertEquals(201, ok.getStatusCode().value());
        assertEquals("addition-bonds", ok.getBody().slug());
        assertEquals(1, ok.getBody().parentId());
    }
}
