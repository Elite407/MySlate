package com.olp.controller;

import com.olp.entity.User;
import com.olp.service.DemoFamilyService;
import com.olp.service.WeeklyNoteService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** The weekly note and whether it is emailed. SecurityConfig limits /api/parent/** to parents. */
@RestController
public class WeeklyNoteController {

    private final WeeklyNoteService notes;
    private final DemoFamilyService demo;

    public WeeklyNoteController(WeeklyNoteService notes, DemoFamilyService demo) {
        this.notes = notes;
        this.demo = demo;
    }

    public record EmailPreference(boolean enabled) {}

    public record StopRequest(String token) {}

    @GetMapping("/api/parent/weekly-note")
    public WeeklyNoteService.NoteView view(@AuthenticationPrincipal User parent) {
        return notes.view(parent);
    }

    @PutMapping("/api/parent/weekly-note/email")
    public Map<String, Boolean> setEmail(@AuthenticationPrincipal User parent, @RequestBody EmailPreference request) {
        demo.refuseChanges(parent);
        notes.setEnabled(parent, request.enabled());
        return Map.of("enabled", request.enabled());
    }

    /** Public: the link in the email works without signing in. */
    @PostMapping("/api/auth/weekly-note/stop")
    public Map<String, String> stop(@RequestBody StopRequest request) {
        notes.stop(request.token());
        return Map.of("message", "You won’t get any more weekly notes.");
    }
}
