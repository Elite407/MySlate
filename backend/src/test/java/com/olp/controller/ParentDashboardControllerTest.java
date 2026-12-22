package com.olp.controller;

import com.olp.dto.FamilySubscriptionResponse;
import com.olp.dto.ParentChildMasteryResponse;
import com.olp.dto.ParentCourseDto;
import com.olp.entity.AgeBand;
import com.olp.entity.ChildProfile;
import com.olp.entity.Course;
import com.olp.entity.CourseStatus;
import com.olp.entity.FamilySubscription;
import com.olp.entity.StudentSubtopicMastery;
import com.olp.entity.Subtopic;
import com.olp.entity.User;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.ChildProfileRepository;
import com.olp.repository.FamilySubscriptionRepository;
import com.olp.repository.SubtopicRepository;
import com.olp.security.ChildPrincipal;
import com.olp.service.MasteryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ParentDashboardControllerTest {

    private ChildProfileRepository childProfileRepository;
    private SubtopicRepository subtopicRepository;
    private FamilySubscriptionRepository familySubscriptionRepository;
    private MasteryService masteryService;
    private ParentDashboardController controller;
    private SlateCourseController slateCourseController;

    private User parent;
    private User student;
    private ChildProfile child;
    private Course arithmetic;
    private Subtopic add1;
    private Subtopic sub2;

    @BeforeEach
    void setUp() {
        childProfileRepository = mock(ChildProfileRepository.class);
        subtopicRepository = mock(SubtopicRepository.class);
        familySubscriptionRepository = mock(FamilySubscriptionRepository.class);
        masteryService = mock(MasteryService.class);
        controller = new ParentDashboardController(
                childProfileRepository, subtopicRepository, familySubscriptionRepository, masteryService);
        slateCourseController = new SlateCourseController(subtopicRepository);

        parent = new User("Pat Parent", "pat@family.test", "hash", "parent", "active");
        parent.setId(7);
        student = new User("Stu", "stu@x.test", "hash", "student", "active");
        student.setId(8);

        child = new ChildProfile(parent, "Mia", AgeBand.AGE_6_7);
        child.setId(100);

        arithmetic = new Course(parent, "K-3 Arithmetic Foundations", "Early math", CourseStatus.PUBLISHED);
        arithmetic.setId(12);
        arithmetic.setCategory("K-3 Arithmetic");

        add1 = new Subtopic(arithmetic, null, "Single-Digit Addition", "single-digit-addition");
        add1.setId(1);
        add1.setBand("4-5");
        sub2 = new Subtopic(arithmetic, add1, "Two-Digit Subtraction", "two-digit-subtraction");
        sub2.setId(2);
        sub2.setBand("6-7");

        when(subtopicRepository.findPublishedCoursesWithBandedSubtopics()).thenReturn(List.of(arithmetic));
        when(subtopicRepository.findBandedByCourseId(12)).thenReturn(List.of(add1, sub2));
    }

    @Test
    void listK3CoursesReturnsBandedSkillsAndRejectsNonParent() {
        List<ParentCourseDto> courses = controller.listK3Courses(parent);
        assertEquals(1, courses.size());
        assertEquals(12, courses.get(0).id());
        assertEquals(2, courses.get(0).skillCount());
        assertEquals(List.of("4-5", "6-7"), courses.get(0).bands());

        assertThrows(AccessDeniedException.class, () -> controller.listK3Courses(student));
    }

    @Test
    void slateListCoursesRequiresChildPrincipal() {
        ChildPrincipal principal = new ChildPrincipal(100, 7, "6-7");
        List<ParentCourseDto> courses = slateCourseController.listCourses(principal);
        assertEquals(1, courses.size());
        assertEquals("K-3 Arithmetic Foundations", courses.get(0).title());
        assertThrows(AccessDeniedException.class, () -> slateCourseController.listCourses(null));
    }

    @Test
    void getChildMasterySummarizesStrengthsAndPracticingNext() {
        when(childProfileRepository.findByIdAndParentId(100, 7)).thenReturn(Optional.of(child));
        StudentSubtopicMastery m1 = StudentSubtopicMastery.forChild(child, add1);
        m1.setTheta(new BigDecimal("0.600"));
        m1.setAttempts(5);
        m1.setCorrectCount(5);

        StudentSubtopicMastery m2 = StudentSubtopicMastery.forChild(child, sub2);
        m2.setTheta(new BigDecimal("-0.550"));
        m2.setAttempts(3);
        m2.setCorrectCount(1);

        when(masteryService.getMasteryForCourse(any(), eq(12))).thenReturn(List.of(m1, m2));
        when(masteryService.summarizeParentMastery(any(MasteryService.Learner.class), eq(12)))
                .thenReturn(new MasteryService.ParentMasterySummary(
                        List.of("Strong grasp of Single-Digit Addition"),
                        List.of("Practicing next: Two-Digit Subtraction")));
        when(masteryService.shouldIsolateSubtopic(m2)).thenReturn(true);

        ParentChildMasteryResponse res = controller.getChildMastery(parent, 100, null);
        assertEquals("Mia", res.nickname());
        assertEquals(1, res.courses().size());
        assertEquals(List.of("Strong grasp of Single-Digit Addition"), res.courses().get(0).strengths());
        assertEquals(List.of("Practicing next: Two-Digit Subtraction"), res.courses().get(0).focusGaps());
        assertEquals("STRONG", res.courses().get(0).skills().get(0).status());
        assertEquals("PRACTICING_NEXT", res.courses().get(0).skills().get(1).status());
    }

    @Test
    void getChildMasteryHidesAnotherParentsChild() {
        when(childProfileRepository.findByIdAndParentId(999, 7)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> controller.getChildMastery(parent, 999, null));
    }

    @Test
    void getSubscriptionReturnsActiveRowOrHonestPilotFallback() {
        when(familySubscriptionRepository.findLiveByParentId(7)).thenReturn(Optional.empty());
        FamilySubscriptionResponse fallback = controller.getSubscription(parent);
        assertFalse(fallback.hasSubscription());
        assertEquals("PILOT", fallback.status());
        assertEquals(4, fallback.maxChildren());

        FamilySubscription live = new FamilySubscription();
        live.setPlanCode("FAMILY_MONTHLY");
        live.setStatus(FamilySubscription.STATUS_ACTIVE);
        live.setPriceAmount(new BigDecimal("799.00"));
        live.setCurrency("INR");
        live.setProvider("SIMULATED");
        live.setCurrentPeriodStart(LocalDateTime.of(2026, 12, 1, 0, 0));
        live.setCurrentPeriodEnd(LocalDateTime.of(2027, 1, 1, 0, 0));
        when(familySubscriptionRepository.findLiveByParentId(7)).thenReturn(Optional.of(live));

        FamilySubscriptionResponse active = controller.getSubscription(parent);
        assertTrue(active.hasSubscription());
        assertEquals("FAMILY_MONTHLY", active.planCode());
        assertEquals("ACTIVE", active.status());
        assertEquals(new BigDecimal("799.00"), active.priceAmount());
    }
}
