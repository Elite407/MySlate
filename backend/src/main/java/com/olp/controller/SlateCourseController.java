package com.olp.controller;

import com.olp.dto.ParentCourseDto;
import com.olp.repository.SubtopicRepository;
import com.olp.security.ChildPrincipal;
import com.olp.service.ParentDashboardService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Lists published K-3 banded courses inside the distraction-free child studio. */
@RestController
@RequestMapping("/api/slate")
public class SlateCourseController {

    private final SubtopicRepository subtopicRepository;

    public SlateCourseController(SubtopicRepository subtopicRepository) {
        this.subtopicRepository = subtopicRepository;
    }

    @GetMapping("/courses")
    @Transactional(readOnly = true)
    public List<ParentCourseDto> listCourses(@AuthenticationPrincipal ChildPrincipal learner) {
        if (learner == null) {
            throw new AccessDeniedException("A child learning session is required");
        }
        return ParentDashboardService.buildCourseList(subtopicRepository);
    }
}
