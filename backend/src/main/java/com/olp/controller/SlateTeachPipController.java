package com.olp.controller;

import com.olp.security.ChildPrincipal;
import com.olp.service.TeachPipService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** One mistake for the child to put right. 204 when there is nothing to teach yet. */
@RestController
@RequestMapping("/api/slate")
public class SlateTeachPipController {

    private final TeachPipService lessons;

    public SlateTeachPipController(TeachPipService lessons) {
        this.lessons = lessons;
    }

    @GetMapping("/teach")
    public ResponseEntity<TeachPipService.Lesson> lesson(@AuthenticationPrincipal ChildPrincipal learner) {
        if (learner == null) {
            throw new AccessDeniedException("A child learning session is required");
        }
        return lessons.lessonFor(learner.childProfileId()).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }
}
