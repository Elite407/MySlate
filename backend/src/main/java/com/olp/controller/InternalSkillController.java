package com.olp.controller;

import com.olp.entity.Course;
import com.olp.entity.Subtopic;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.CourseRepository;
import com.olp.repository.SubtopicRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Option B Phase 4C (#20): Admin-only K-3 atomic skill tree & prerequisite seeder API.
 */
@RestController
@RequestMapping("/api/admin/k3-skills")
public class InternalSkillController {

    private static final Set<String> ALLOWED_BANDS = Set.of("4-5", "6-7", "8-9");

    private final CourseRepository courseRepository;
    private final SubtopicRepository subtopicRepository;

    public InternalSkillController(CourseRepository courseRepository, SubtopicRepository subtopicRepository) {
        this.courseRepository = courseRepository;
        this.subtopicRepository = subtopicRepository;
    }

    public record SkillNodeDto(Integer id, String name, String slug, String band, Integer parentId, String parentName) {}
    public record CourseSkillTreeDto(Integer courseId, String courseTitle, String category, List<SkillNodeDto> skills) {}
    public record CreateSkillRequest(@NotBlank String name, @NotBlank String band, String slug, Integer parentId) {}

    @GetMapping("/courses")
    @PreAuthorize("hasAnyRole('admin', 'sub_admin')")
    @Transactional(readOnly = true)
    public List<CourseSkillTreeDto> listTrees() {
        return subtopicRepository.findPublishedCoursesWithBandedSubtopics().stream()
                .map(course -> {
                    List<SkillNodeDto> skills = subtopicRepository.findBandedByCourseId(course.getId()).stream()
                            .map(s -> new SkillNodeDto(
                                    s.getId(),
                                    s.getName(),
                                    s.getSlug(),
                                    s.getBand(),
                                    s.getParent() != null ? s.getParent().getId() : null,
                                    s.getParent() != null ? s.getParent().getName() : null))
                            .toList();
                    return new CourseSkillTreeDto(course.getId(), course.getTitle(), course.getCategory(), skills);
                })
                .toList();
    }

    @PostMapping("/courses/{courseId}/subtopics")
    @PreAuthorize("hasAnyRole('admin', 'sub_admin')")
    @Transactional
    public ResponseEntity<SkillNodeDto> createSkill(@PathVariable Integer courseId,
                                                    @Valid @RequestBody CreateSkillRequest request) {
        String band = request.band().trim();
        if (!ALLOWED_BANDS.contains(band)) {
            throw new IllegalArgumentException("Band must be one of: 4-5, 6-7, 8-9");
        }
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResourceNotFoundException("Course not found"));

        Subtopic parent = null;
        if (request.parentId() != null) {
            parent = subtopicRepository.findById(request.parentId())
                    .orElseThrow(() -> new ResourceNotFoundException("Parent skill not found"));
            if (parent.getCourse() == null || !courseId.equals(parent.getCourse().getId())) {
                throw new IllegalArgumentException("Parent skill must belong to the same course");
            }
        }

        String rawSlug = (request.slug() == null || request.slug().isBlank()) ? request.name() : request.slug();
        String slug = rawSlug.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        if (slug.isBlank()) {
            throw new IllegalArgumentException("Skill name must contain letters or numbers");
        }

        Subtopic subtopic = subtopicRepository.findByCourseIdAndSlug(courseId, slug)
                .orElseGet(() -> new Subtopic(course, null, request.name().trim(), slug));
        subtopic.setName(request.name().trim());
        subtopic.setBand(band);
        subtopic.setParent(parent);

        Subtopic saved = subtopicRepository.save(subtopic);
        return ResponseEntity.status(HttpStatus.CREATED).body(new SkillNodeDto(
                saved.getId(),
                saved.getName(),
                saved.getSlug(),
                saved.getBand(),
                saved.getParent() != null ? saved.getParent().getId() : null,
                saved.getParent() != null ? saved.getParent().getName() : null));
    }
}
