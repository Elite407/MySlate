package com.olp.service;

import com.olp.dto.ParentChildMasteryResponse;
import com.olp.dto.ParentCourseDto;
import com.olp.entity.ChildProfile;
import com.olp.entity.Course;
import com.olp.entity.StudentSubtopicMastery;
import com.olp.entity.Subtopic;
import com.olp.entity.User;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.ChildProfileRepository;
import com.olp.repository.SubtopicRepository;
import com.olp.security.UserRoles;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The parent's dashboard: available K-3 banded courses, per-child mastery summary
 * ("strong grasp" vs "practicing next"), and honest family plan status.
 */
@Service
public class ParentDashboardService {

    private final ChildProfileRepository childProfileRepository;
    private final SubtopicRepository subtopicRepository;
    private final MasteryService masteryService;
    private JdbcTemplate jdbcTemplate;

    public ParentDashboardService(ChildProfileRepository childProfileRepository,
                                     SubtopicRepository subtopicRepository,
                                     MasteryService masteryService) {
        this.childProfileRepository = childProfileRepository;
        this.subtopicRepository = subtopicRepository;
        this.masteryService = masteryService;
    }

    @Autowired(required = false)
    public void setJdbcTemplate(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Notes that the parent opened a child's progress, or answered whether it was clear. Returns which it was. */
    @Transactional
    public String recordDigestEvent(User parent, Integer childId, Boolean understood) {
        ChildProfile child = ownChild(parent, childId);
        String eventType = understood != null ? "COMPREHENSION_CHECK" : "OPENED";
        if (jdbcTemplate != null) {
            jdbcTemplate.update(
                    "INSERT INTO parent_digest_events (parent_id, child_profile_id, event_type, understood) "
                            + "VALUES (?, ?, ?, ?)",
                    parent.getId(), child.getId(), eventType, understood);
        }
        return eventType;
    }

    @Transactional(readOnly = true)
    public List<ParentCourseDto> listK3Courses(User parent) {
        requireParent(parent);
        return buildCourseList(subtopicRepository);
    }

    @Transactional(readOnly = true)
    public ParentChildMasteryResponse getChildMastery(User parent, Integer childId, Integer courseId) {
        ChildProfile child = ownChild(parent, childId);

        List<Course> courses = subtopicRepository.findPublishedCoursesWithBandedSubtopics();
        if (courseId != null) {
            courses = courses.stream().filter(c -> courseId.equals(c.getId())).toList();
        }

        MasteryService.Learner learner = MasteryService.Learner.child(child);
        Map<Integer, List<Subtopic>> skillsByCourse = skillsByCourse(subtopicRepository, courses);
        List<ParentChildMasteryResponse.CourseMastery> summaries = courses.stream().map(course -> {
            List<Subtopic> banded = skillsByCourse.getOrDefault(course.getId(), List.of());
            List<StudentSubtopicMastery> rows = masteryService.getMasteryForCourse(learner, course.getId());
            Map<Integer, StudentSubtopicMastery> bySubtopic = new HashMap<>();
            for (StudentSubtopicMastery row : rows) {
                if (row.getSubtopic() != null && row.getSubtopic().getId() != null) {
                    bySubtopic.put(row.getSubtopic().getId(), row);
                }
            }

            MasteryService.ParentMasterySummary summary = masteryService.summarize(rows);
            List<ParentChildMasteryResponse.SkillProgress> skills = banded.stream().map(sub -> {
                StudentSubtopicMastery m = bySubtopic.get(sub.getId());
                int attempts = m != null && m.getAttempts() != null ? m.getAttempts() : 0;
                int correct = m != null && m.getCorrectCount() != null ? m.getCorrectCount() : 0;
                BigDecimal theta = m != null && m.getTheta() != null
                        ? m.getTheta().setScale(3, RoundingMode.HALF_UP)
                        : BigDecimal.valueOf(masteryService.initialTheta(learner, sub)).setScale(3, RoundingMode.HALF_UP);
                // The chance of getting a medium question on this skill right.
                int pct = (int) Math.round(MasteryService.sigmoid(theta.doubleValue() - MasteryService.MEDIUM_DIFFICULTY) * 100.0);
                String status;
                if (attempts == 0) {
                    status = "NOT_STARTED";
                } else if (masteryService.isStrong(m)) {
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

    /** Also used by the child's studio. */
    public static List<ParentCourseDto> buildCourseList(SubtopicRepository subtopicRepository) {
        List<Course> courses = subtopicRepository.findPublishedCoursesWithBandedSubtopics();
        Map<Integer, List<Subtopic>> skillsByCourse = skillsByCourse(subtopicRepository, courses);
        return courses.stream().map(course -> {
            List<Subtopic> skills = skillsByCourse.getOrDefault(course.getId(), List.of());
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

    /** Every course's K-3 skills in one query, in the same order as before. */
    private static Map<Integer, List<Subtopic>> skillsByCourse(SubtopicRepository subtopicRepository, List<Course> courses) {
        if (courses.isEmpty()) return Map.of();
        return subtopicRepository.findBandedByCourseIds(courses.stream().map(Course::getId).toList()).stream()
                .collect(Collectors.groupingBy(s -> s.getCourse().getId()));
    }

    private ChildProfile ownChild(User parent, Integer childId) {
        requireParent(parent);
        return childProfileRepository.findByIdAndParentId(childId, parent.getId())
                .filter(c -> Boolean.TRUE.equals(c.getActive()))
                .orElseThrow(() -> new ResourceNotFoundException("Child profile not found"));
    }

    private static void requireParent(User user) {
        if (user == null || !UserRoles.PARENT.equals(user.getRole())) {
            throw new AccessDeniedException("Only parent accounts can access the family dashboard");
        }
    }
}
