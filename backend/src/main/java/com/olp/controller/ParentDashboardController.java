package com.olp.controller;

import com.olp.dto.ParentChildMasteryResponse;
import com.olp.dto.ParentCourseDto;
import com.olp.entity.User;
import com.olp.service.ParentDashboardService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** The parent dashboard: K-3 courses, and how each child is doing in them. */
@RestController
@RequestMapping("/api/parent")
public class ParentDashboardController {

    private final ParentDashboardService dashboard;

    public ParentDashboardController(ParentDashboardService dashboard) {
        this.dashboard = dashboard;
    }

    public record DigestEventRequest(Boolean understood) {}

    @PostMapping("/children/{childId}/digest-open")
    public Map<String, Object> recordDigestEvent(@AuthenticationPrincipal User parent, @PathVariable Integer childId,
                                                 @RequestBody(required = false) DigestEventRequest request) {
        String eventType = dashboard.recordDigestEvent(parent, childId, request != null ? request.understood() : null);
        return Map.of("recorded", true, "eventType", eventType);
    }

    @GetMapping("/courses")
    public List<ParentCourseDto> listK3Courses(@AuthenticationPrincipal User parent) {
        return dashboard.listK3Courses(parent);
    }

    @GetMapping("/children/{childId}/mastery")
    public ParentChildMasteryResponse getChildMastery(@AuthenticationPrincipal User parent, @PathVariable Integer childId,
                                                      @RequestParam(required = false) Integer courseId) {
        return dashboard.getChildMastery(parent, childId, courseId);
    }
}
