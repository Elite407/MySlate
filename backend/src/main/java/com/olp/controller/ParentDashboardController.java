package com.olp.controller;

import com.olp.dto.FamilySubscriptionResponse;
import com.olp.dto.ParentChildMasteryResponse;
import com.olp.dto.ParentCourseDto;
import com.olp.entity.ChildProfile;
import com.olp.entity.Course;
import com.olp.entity.FamilySubscription;
import com.olp.entity.StudentSubtopicMastery;
import com.olp.entity.Subtopic;
import com.olp.entity.User;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.ChildProfileRepository;
import com.olp.repository.FamilySubscriptionRepository;
import com.olp.repository.SubtopicRepository;
import com.olp.security.UserRoles;
import com.olp.service.ChildProfileService;
import com.olp.service.MasteryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Option B parent dashboard read APIs: available K-3 banded courses, per-child mastery summary
 * ("strong grasp" vs "practicing next"), and honest family plan status.
 */
@RestController
@RequestMapping("/api/parent")
public class ParentDashboardController {

    private final ChildProfileRepository childProfileRepository;
    private final SubtopicRepository subtopicRepository;
    private final FamilySubscriptionRepository familySubscriptionRepository;
    private final MasteryService masteryService;
    private JdbcTemplate jdbcTemplate;

    public ParentDashboardController(ChildProfileRepository childProfileRepository,
                                     SubtopicRepository subtopicRepository,
                                     FamilySubscriptionRepository familySubscriptionRepository,
                                     MasteryService masteryService) {
        this.childProfileRepository = childProfileRepository;
        this.subtopicRepository = subtopicRepository;
        this.familySubscriptionRepository = familySubscriptionRepository;
        this.masteryService = masteryService;
    }

    @Autowired(required = false)
    public void setJdbcTemplate(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public record DigestEventRequest(Boolean understood) {}

    @PostMapping("/children/{childId}/digest-open")
    @Transactional
    public ResponseEntity<Map<String, Object>> recordDigestEvent(@AuthenticationPrincipal User parent,
                                                                 @PathVariable Integer childId,
                                                                 @RequestBody(required = false) DigestEventRequest request) {
        requireParent(parent);
        ChildProfile child = childProfileRepository.findByIdAndParentId(childId, parent.getId())
                .filter(c -> Boolean.TRUE.equals(c.getActive()))
                .orElseThrow(() -> new ResourceNotFoundException("Child profile not found"));
        boolean isCheck = request != null && request.understood() != null;
        String eventType = isCheck ? "COMPREHENSION_CHECK" : "OPENED";
        if (jdbcTemplate != null) {
            jdbcTemplate.update(
                    "INSERT INTO parent_digest_events (parent_id, child_profile_id, event_type, understood) "
                            + "VALUES (?, ?, ?, ?)",
                    parent.getId(), child.getId(), eventType, isCheck ? request.understood() : null);
        }
        return ResponseEntity.ok(Map.of("recorded", true, "eventType", eventType));
    }

    @GetMapping("/courses")
    @Transactional(readOnly = true)
    public List<ParentCourseDto> listK3Courses(@AuthenticationPrincipal User parent) {
        requireParent(parent);
        return buildCourseList(subtopicRepository);
    }

    @GetMapping("/children/{childId}/mastery")
    @Transactional(readOnly = true)
    public ParentChildMasteryResponse getChildMastery(@AuthenticationPrincipal User parent,
                                                      @PathVariable Integer childId,
                                                      @RequestParam(required = false) Integer courseId) {
        requireParent(parent);
        ChildProfile child = childProfileRepository.findByIdAndParentId(childId, parent.getId())
                .filter(c -> Boolean.TRUE.equals(c.getActive()))
                .orElseThrow(() -> new ResourceNotFoundException("Child profile not found"));

        List<Course> courses = subtopicRepository.findPublishedCoursesWithBandedSubtopics();
        if (courseId != null) {
            courses = courses.stream().filter(c -> courseId.equals(c.getId())).toList();
        }

        MasteryService.Learner learner = MasteryService.Learner.child(child);
        List<ParentChildMasteryResponse.CourseMastery> summaries = courses.stream().map(course -> {
            List<Subtopic> banded = subtopicRepository.findBandedByCourseId(course.getId());
            List<StudentSubtopicMastery> rows = masteryService.getMasteryForCourse(learner, course.getId());
            Map<Integer, StudentSubtopicMastery> bySubtopic = new HashMap<>();
            for (StudentSubtopicMastery row : rows) {
                if (row.getSubtopic() != null && row.getSubtopic().getId() != null) {
                    bySubtopic.put(row.getSubtopic().getId(), row);
                }
            }

            MasteryService.ParentMasterySummary summary = masteryService.summarizeParentMastery(learner, course.getId());
            List<ParentChildMasteryResponse.SkillProgress> skills = banded.stream().map(sub -> {
                StudentSubtopicMastery m = bySubtopic.get(sub.getId());
                int attempts = m != null && m.getAttempts() != null ? m.getAttempts() : 0;
                int correct = m != null && m.getCorrectCount() != null ? m.getCorrectCount() : 0;
                BigDecimal theta = m != null && m.getTheta() != null
                        ? m.getTheta().setScale(3, RoundingMode.HALF_UP)
                        : BigDecimal.valueOf(masteryService.initialTheta(learner, sub)).setScale(3, RoundingMode.HALF_UP);
                int pct = (int) Math.round(MasteryService.sigmoid(theta.doubleValue()) * 100.0);
                String status;
                if (attempts == 0) {
                    status = "NOT_STARTED";
                } else if (theta.doubleValue() >= 0.25) {
                    status = "STRONG";
                } else if (masteryService.shouldIsolateSubtopic(m)) {
                    status = "PRACTICING_NEXT";
                } else {
                    status = "GROWING";
                }
                return new ParentChildMasteryResponse.SkillProgress(
                        sub.getId(), sub.getName(), sub.getSlug(), sub.getBand(),
                        theta, attempts, correct, pct, status);
            }).toList();

            return new ParentChildMasteryResponse.CourseMastery(
                    course.getId(), course.getTitle(), summary.strengths(), summary.focusGaps(), skills);
        }).toList();

        return new ParentChildMasteryResponse(child.getId(), child.getNickname(), child.getAgeBand(), summaries);
    }

    @GetMapping("/subscription")
    @Transactional(readOnly = true)
    public FamilySubscriptionResponse getSubscription(@AuthenticationPrincipal User parent) {
        requireParent(parent);
        return familySubscriptionRepository.findLiveByParentId(parent.getId())
                .map(this::toSubscriptionResponse)
                .orElseGet(() -> new FamilySubscriptionResponse(
                        false,
                        "FAMILY_FREE_PILOT",
                        "PILOT",
                        BigDecimal.ZERO,
                        "INR",
                        ChildProfileService.MAX_ACTIVE_CHILDREN,
                        null,
                        null,
                        false,
                        "NONE"));
    }

    private FamilySubscriptionResponse toSubscriptionResponse(FamilySubscription f) {
        return new FamilySubscriptionResponse(
                true,
                f.getPlanCode(),
                f.getStatus(),
                f.getPriceAmount(),
                f.getCurrency(),
                ChildProfileService.MAX_ACTIVE_CHILDREN,
                f.getCurrentPeriodStart(),
                f.getCurrentPeriodEnd(),
                Boolean.TRUE.equals(f.getCancelAtPeriodEnd()),
                f.getProvider());
    }

    static List<ParentCourseDto> buildCourseList(SubtopicRepository subtopicRepository) {
        return subtopicRepository.findPublishedCoursesWithBandedSubtopics().stream().map(course -> {
            List<Subtopic> skills = subtopicRepository.findBandedByCourseId(course.getId());
            List<String> bands = skills.stream()
                    .map(Subtopic::getBand)
                    .filter(b -> b != null && !b.isBlank())
                    .distinct()
                    .sorted()
                    .toList();
            return new ParentCourseDto(course.getId(), course.getTitle(), course.getDescription(),
                    course.getCategory(), skills.size(), bands);
        }).toList();
    }

    private static void requireParent(User user) {
        if (user == null || !UserRoles.PARENT.equals(user.getRole())) {
            throw new AccessDeniedException("Only parent accounts can access the family dashboard");
        }
    }
}
