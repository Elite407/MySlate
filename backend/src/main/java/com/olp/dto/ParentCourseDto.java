package com.olp.dto;

import java.util.List;

/** A published K-3 course exposed to parents and the child studio. */
public record ParentCourseDto(
        Integer id,
        String title,
        String description,
        String category,
        int skillCount,
        List<String> bands) {}
