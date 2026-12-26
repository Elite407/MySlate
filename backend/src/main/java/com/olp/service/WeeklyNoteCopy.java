package com.olp.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;

/** Parent-friendly wording for the weekly note, kept as data so it can be edited without touching code. */
record WeeklyNoteCopy(String description, Map<String, String> mistakes, Map<String, SkillCopy> skills) {

    record SkillCopy(String name, String tryIt) {}

    static WeeklyNoteCopy load() {
        try (InputStream in = new ClassPathResource("k3/weekly-note-copy.v1.json").getInputStream()) {
            return new ObjectMapper().readValue(in, WeeklyNoteCopy.class);
        } catch (IOException e) {
            throw new UncheckedIOException("The weekly note wording could not be read", e);
        }
    }

    /** Null when there is no plain wording, so the note leaves the detail out instead of showing a code. */
    String mistake(String tag) {
        if (tag == null) return null;
        String exact = mistakes.get(tag);
        if (exact != null) return exact;
        // Letter-team tags carry the letters involved, for example DIGRAPH_CONFUSION_SH.
        return mistakes.entrySet().stream().filter(e -> tag.startsWith(e.getKey())).map(Map.Entry::getValue)
                .findFirst().orElse(null);
    }
}
