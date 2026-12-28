package com.olp.controller;

import com.olp.service.PilotMetricsService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Pilot numbers for the operator: totals only, never a child's row or words. */
@RestController
@RequestMapping("/api/admin/pilot")
public class PilotTelemetryController {

    private final PilotMetricsService metrics;

    public PilotTelemetryController(PilotMetricsService metrics) {
        this.metrics = metrics;
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('admin', 'sub_admin')")
    public Map<String, Object> summary() {
        return metrics.summary();
    }
}
