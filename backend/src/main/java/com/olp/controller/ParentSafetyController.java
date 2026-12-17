package com.olp.controller;

import com.olp.dto.ChildSafetyEventResponse;
import com.olp.entity.User;
import com.olp.service.ChildSafetyService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Parent dashboard feed of child-safety signals (distress, personal info, unsafe input). */
@RestController
@RequestMapping("/api/parent/safety-events")
public class ParentSafetyController {

    private final ChildSafetyService childSafetyService;

    public ParentSafetyController(ChildSafetyService childSafetyService) {
        this.childSafetyService = childSafetyService;
    }

    @GetMapping
    public List<ChildSafetyEventResponse> openEvents(@AuthenticationPrincipal User parent) {
        return childSafetyService.listOpenEvents(parent);
    }

    @PostMapping("/{eventId}/acknowledge")
    public ChildSafetyEventResponse acknowledge(@AuthenticationPrincipal User parent, @PathVariable Integer eventId) {
        return childSafetyService.acknowledge(parent, eventId);
    }
}
