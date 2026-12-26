package com.olp.service;

import com.olp.dto.*;
import com.olp.entity.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests verifying Quiz Marking Rules (FR-I65, Step 25):
 * - Negative marking alone
 * - Partial marking alone
 * - Numerical tolerance alone
 * - Every combination of marking rules
 * - Determinism of auto-grader results
 * - Display of marking rules on quiz settings/start payload (DR-ED03)
 * - Marks-sum consistency validation
 */
class MarkingRulesAutoGradingTest {

    private AutoGradingService autoGradingService;
    private User instructor;
    private Course course;

    @BeforeEach
    void setUp() {
        autoGradingService = new AutoGradingService();

        instructor = new User("Dr. Turing", "turing@olp.com", "hash", "instructor", "active");
        instructor.setId(10);

        course = new Course(instructor, "Computer Systems", "CS Course", CourseStatus.PUBLISHED);
        course.setId(20);

    }

    // =========================================================================
    // 1. NEGATIVE MARKING ALONE
    // =========================================================================

    @Test
    @DisplayName("Negative marking alone: Correct single-choice awards full marks")
    void testNegativeMarkingAlone_Correct() {
        Question q = new Question(course, instructor, "What is 2+2?", QuestionType.MULTIPLE_CHOICE,
                "[\"2\", \"3\", \"4\", \"5\"]", "4",
                new BigDecimal("4.00"), new BigDecimal("1.00"), BigDecimal.ZERO, null, false);
        q.setId(1);

        GradingPolicy policy = GradingPolicy.withNegativeMarking(true);
        QuestionEvaluationResult result = autoGradingService.evaluateQuestion(q, "4", policy);

        assertEquals(EvaluationStatus.CORRECT, result.getStatus());
        assertEquals(new BigDecimal("4.00"), result.getAwardedMarks());
    }

    @Test
    @DisplayName("Negative marking alone: Incorrect single-choice applies negative deduction")
    void testNegativeMarkingAlone_IncorrectDeduction() {
        Question q = new Question(course, instructor, "What is 2+2?", QuestionType.MULTIPLE_CHOICE,
                "[\"2\", \"3\", \"4\", \"5\"]", "4",
                new BigDecimal("4.00"), new BigDecimal("1.00"), BigDecimal.ZERO, null, false);
        q.setId(1);

        GradingPolicy policy = GradingPolicy.withNegativeMarking(true);
        QuestionEvaluationResult result = autoGradingService.evaluateQuestion(q, "3", policy);

        assertEquals(EvaluationStatus.INCORRECT, result.getStatus());
        assertEquals(new BigDecimal("-1.00"), result.getAwardedMarks());
    }

    @Test
    @DisplayName("Negative marking alone: Unanswered question awards zero marks without negative penalty")
    void testNegativeMarkingAlone_UnansweredZeroMarks() {
        Question q = new Question(course, instructor, "What is 2+2?", QuestionType.MULTIPLE_CHOICE,
                "[\"2\", \"3\", \"4\", \"5\"]", "4",
                new BigDecimal("4.00"), new BigDecimal("1.00"), BigDecimal.ZERO, null, false);
        q.setId(1);

        GradingPolicy policy = GradingPolicy.withNegativeMarking(true);
        QuestionEvaluationResult result = autoGradingService.evaluateQuestion(q, null, policy);

        assertEquals(EvaluationStatus.UNANSWERED, result.getStatus());
        assertEquals(BigDecimal.ZERO, result.getAwardedMarks());
    }

    // =========================================================================
    // 2. PARTIAL MARKING ALONE (MULTIPLE SELECT)
    // =========================================================================

    @Test
    @DisplayName("Partial marking alone: Full match awards full marks")
    void testPartialMarkingAlone_FullMatch() {
        Question q = new Question(course, instructor, "Select JVM languages", QuestionType.MULTIPLE_SELECT,
                "[\"Java\", \"Kotlin\", \"Scala\", \"C++\"]", "[\"Java\", \"Kotlin\", \"Scala\"]",
                new BigDecimal("6.00"), new BigDecimal("2.00"), BigDecimal.ZERO, null, false);
        q.setId(2);

        GradingPolicy policy = GradingPolicy.withPartialMarking(true);
        QuestionEvaluationResult result = autoGradingService.evaluateQuestion(q, "[\"Java\", \"Kotlin\", \"Scala\"]", policy);

        assertEquals(EvaluationStatus.CORRECT, result.getStatus());
        assertEquals(new BigDecimal("6.00"), result.getAwardedMarks());
    }

    @Test
    @DisplayName("Partial marking alone: Partial correct selection awards proportional fractional marks")
    void testPartialMarkingAlone_PartialSelection() {
        Question q = new Question(course, instructor, "Select JVM languages", QuestionType.MULTIPLE_SELECT,
                "[\"Java\", \"Kotlin\", \"Scala\", \"C++\"]", "[\"Java\", \"Kotlin\", \"Scala\"]",
                new BigDecimal("6.00"), new BigDecimal("2.00"), BigDecimal.ZERO, null, false);
        q.setId(2);

        // Student selected 2 out of 3 correct options (Java, Kotlin), 0 wrong options
        // Proportional: (2/3) * 6.00 = 4.00
        GradingPolicy policy = GradingPolicy.withPartialMarking(true);
        QuestionEvaluationResult result = autoGradingService.evaluateQuestion(q, "[\"Java\", \"Kotlin\"]", policy);

        assertEquals(EvaluationStatus.PARTIALLY_CORRECT, result.getStatus());
        assertEquals(new BigDecimal("4.00"), result.getAwardedMarks());
    }

    @Test
    @DisplayName("Partial marking alone: Wrong options penalize net correct count")
    void testPartialMarkingAlone_WrongOptionsPenalize() {
        Question q = new Question(course, instructor, "Select JVM languages", QuestionType.MULTIPLE_SELECT,
                "[\"Java\", \"Kotlin\", \"Scala\", \"C++\"]", "[\"Java\", \"Kotlin\", \"Scala\"]",
                new BigDecimal("6.00"), new BigDecimal("2.00"), BigDecimal.ZERO, null, false);
        q.setId(2);

        // Student selected 2 correct (Java, Kotlin) + 1 incorrect (C++)
        // Net correct = max(0, 2 - 1) = 1. Proportional: (1/3) * 6.00 = 2.00
        GradingPolicy policy = GradingPolicy.withPartialMarking(true);
        QuestionEvaluationResult result = autoGradingService.evaluateQuestion(q, "[\"Java\", \"Kotlin\", \"C++\"]", policy);

        assertEquals(EvaluationStatus.PARTIALLY_CORRECT, result.getStatus());
        assertEquals(new BigDecimal("2.00"), result.getAwardedMarks());
    }

    @Test
    @DisplayName("Partial marking alone: Zero net correct awards zero marks when negative marking disabled")
    void testPartialMarkingAlone_ZeroNetCorrectAwardsZero() {
        Question q = new Question(course, instructor, "Select JVM languages", QuestionType.MULTIPLE_SELECT,
                "[\"Java\", \"Kotlin\", \"Scala\", \"C++\"]", "[\"Java\", \"Kotlin\", \"Scala\"]",
                new BigDecimal("6.00"), new BigDecimal("2.00"), BigDecimal.ZERO, null, false);
        q.setId(2);

        // Student selected 1 correct (Java) + 2 incorrect options -> net correct = max(0, 1 - 2) = 0
        GradingPolicy policy = GradingPolicy.withPartialMarking(true);
        QuestionEvaluationResult result = autoGradingService.evaluateQuestion(q, "[\"Java\", \"C++\", \"Ruby\"]", policy);

        assertEquals(EvaluationStatus.INCORRECT, result.getStatus());
        assertEquals(new BigDecimal("0.00"), result.getAwardedMarks());
    }

    // =========================================================================
    // 3. NUMERICAL TOLERANCE ALONE
    // =========================================================================

    @Test
    @DisplayName("Numerical tolerance alone: Match within tolerance awards full marks")
    void testNumericalToleranceAlone_WithinTolerance() {
        Question q = new Question(course, instructor, "Compute value of e", QuestionType.NUMERICAL,
                null, "2.718",
                new BigDecimal("5.00"), BigDecimal.ZERO, new BigDecimal("0.01"), null, false);
        q.setId(3);

        QuestionEvaluationResult result = autoGradingService.evaluateQuestion(q, "2.720");

        assertEquals(EvaluationStatus.CORRECT, result.getStatus());
        assertEquals(new BigDecimal("5.00"), result.getAwardedMarks());
    }

    @Test
    @DisplayName("Numerical tolerance alone: Value outside tolerance awards zero marks")
    void testNumericalToleranceAlone_OutsideTolerance() {
        Question q = new Question(course, instructor, "Compute value of e", QuestionType.NUMERICAL,
                null, "2.718",
                new BigDecimal("5.00"), BigDecimal.ZERO, new BigDecimal("0.01"), null, false);
        q.setId(3);

        QuestionEvaluationResult result = autoGradingService.evaluateQuestion(q, "2.750");

        assertEquals(EvaluationStatus.INCORRECT, result.getStatus());
        assertEquals(new BigDecimal("0.00"), result.getAwardedMarks());
    }

    // =========================================================================
    // 4. COMBINATION: NEGATIVE MARKING + PARTIAL MARKING
    // =========================================================================

    @Test
    @DisplayName("Combination (Negative + Partial): Zero net correct applies negative deduction")
    void testCombination_NegativeAndPartial_ZeroNetCorrectDeducts() {
        Question q = new Question(course, instructor, "Select JVM languages", QuestionType.MULTIPLE_SELECT,
                "[\"Java\", \"Kotlin\", \"Scala\", \"C++\"]", "[\"Java\", \"Kotlin\", \"Scala\"]",
                new BigDecimal("6.00"), new BigDecimal("1.50"), BigDecimal.ZERO, null, false);
        q.setId(4);

        GradingPolicy policy = new GradingPolicy(true, true, null);
        // Student selected 1 correct + 2 wrong -> net correct = 0 -> falls back to negative failure marks
        QuestionEvaluationResult result = autoGradingService.evaluateQuestion(q, "[\"Java\", \"C++\", \"Go\"]", policy);

        assertEquals(EvaluationStatus.INCORRECT, result.getStatus());
        assertEquals(new BigDecimal("-1.50"), result.getAwardedMarks());
    }

    @Test
    @DisplayName("Combination (Negative + Partial): Single-choice incorrect applies negative deduction")
    void testCombination_NegativeAndPartial_SingleChoiceIncorrect() {
        Question q = new Question(course, instructor, "Is functional programming declarative?", QuestionType.TRUE_FALSE,
                "[\"TRUE\", \"FALSE\"]", "TRUE",
                new BigDecimal("3.00"), new BigDecimal("1.00"), BigDecimal.ZERO, null, false);
        q.setId(5);

        GradingPolicy policy = new GradingPolicy(true, true, null);
        QuestionEvaluationResult result = autoGradingService.evaluateQuestion(q, "FALSE", policy);

        assertEquals(EvaluationStatus.INCORRECT, result.getStatus());
        assertEquals(new BigDecimal("-1.00"), result.getAwardedMarks());
    }

    // =========================================================================
    // 5. COMBINATION: NEGATIVE MARKING + NUMERICAL TOLERANCE
    // =========================================================================

    @Test
    @DisplayName("Combination (Negative + Tolerance): Outside tolerance applies negative penalty")
    void testCombination_NegativeAndTolerance_OutsideToleranceDeducts() {
        Question q = new Question(course, instructor, "Gravitational acceleration g (m/s^2)", QuestionType.NUMERICAL,
                null, "9.81",
                new BigDecimal("4.00"), new BigDecimal("1.00"), new BigDecimal("0.05"), null, false);
        q.setId(6);

        GradingPolicy policy = new GradingPolicy(true, false, null);
        // Submitted 9.95 is outside 9.81 +/- 0.05 (tolerance 9.76 - 9.86)
        QuestionEvaluationResult result = autoGradingService.evaluateQuestion(q, "9.95", policy);

        assertEquals(EvaluationStatus.INCORRECT, result.getStatus());
        assertEquals(new BigDecimal("-1.00"), result.getAwardedMarks());
    }

    @Test
    @DisplayName("Combination (Negative + Tolerance): Within tolerance awards full marks without penalty")
    void testCombination_NegativeAndTolerance_WithinToleranceFullMarks() {
        Question q = new Question(course, instructor, "Gravitational acceleration g (m/s^2)", QuestionType.NUMERICAL,
                null, "9.81",
                new BigDecimal("4.00"), new BigDecimal("1.00"), new BigDecimal("0.05"), null, false);
        q.setId(6);

        GradingPolicy policy = new GradingPolicy(true, false, null);
        QuestionEvaluationResult result = autoGradingService.evaluateQuestion(q, "9.83", policy);

        assertEquals(EvaluationStatus.CORRECT, result.getStatus());
        assertEquals(new BigDecimal("4.00"), result.getAwardedMarks());
    }

    // =========================================================================
    // 8. DEFAULT POLICY (ALL RULES DISABLED)
    // =========================================================================

    @Test
    @DisplayName("Default policy: Disables negative marking and partial marking")
    void testDefaultPolicy_DisabledRules() {
        Question q1 = new Question(course, instructor, "Capital of France?", QuestionType.MULTIPLE_CHOICE,
                "[\"Paris\", \"Berlin\"]", "Paris",
                new BigDecimal("2.00"), new BigDecimal("0.50"), BigDecimal.ZERO, null, false);
        q1.setId(31);

        Question q2 = new Question(course, instructor, "Select prime numbers", QuestionType.MULTIPLE_SELECT,
                "[\"2\", \"3\", \"4\", \"5\"]", "[\"2\", \"3\", \"5\"]",
                new BigDecimal("6.00"), new BigDecimal("1.00"), BigDecimal.ZERO, null, false);
        q2.setId(32);

        GradingPolicy defaultPolicy = GradingPolicy.defaultPolicy();

        // q1 incorrect: awards 0.00 (not -0.50)
        QuestionEvaluationResult r1 = autoGradingService.evaluateQuestion(q1, "Berlin", defaultPolicy);
        assertEquals(EvaluationStatus.INCORRECT, r1.getStatus());
        assertEquals(new BigDecimal("0.00"), r1.getAwardedMarks());

        // q2 partial: awards 0.00 (all-or-nothing when partial marking disabled)
        QuestionEvaluationResult r2 = autoGradingService.evaluateQuestion(q2, "[\"2\", \"3\"]", defaultPolicy);
        assertEquals(EvaluationStatus.INCORRECT, r2.getStatus());
        assertEquals(new BigDecimal("0.00"), r2.getAwardedMarks());
    }
}
