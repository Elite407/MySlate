package com.olp.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.*;

class WeeklyNoteCopyTest {

    private final WeeklyNoteCopy copy = WeeklyNoteCopy.load();

    @Test
    void everyMistakeTheTutorCanDiagnoseHasPlainWording() throws Exception {
        JsonNode rules = new ObjectMapper().readTree(new ClassPathResource("k3/k3-misconception-rules.v1.json").getInputStream());
        rules.path("rules").fieldNames().forEachRemaining(tag -> {
            if (!tag.equals(rules.path("fallbackTag").asText())) assertNotNull(copy.mistake(tag), tag);
        });
        assertEquals(copy.mistake("DIGRAPH_CONFUSION"), copy.mistake("DIGRAPH_CONFUSION_SH"));
        assertNull(copy.mistake("CONCEPT_PRACTICE_NEEDED"), "codes without wording are left out, never shown");
        assertNull(copy.mistake(null));
    }

    @Test
    void everySeededSkillHasAnActivity() throws Exception {
        String seeds = read("V23__seed_k3_arithmetic.sql") + read("V24__seed_k3_reading_writing.sql");
        for (String slug : copy.skills().keySet()) {
            assertFalse(copy.skills().get(slug).tryIt().isBlank(), slug);
            assertTrue(seeds.contains("'" + slug + "'"), slug + " is not a seeded skill");
        }
        assertEquals(22, copy.skills().size());
    }

    @Test
    void notesGoOutFromSundayEveningToTuesdayInTheDaytime() {
        LocalDate monday = LocalDate.of(2026, 12, 21);
        assertNull(due("2026-12-26T18:00"), "Saturday");
        assertNull(due("2026-12-27T16:59"), "Sunday afternoon");
        assertEquals(monday, due("2026-12-27T17:00"));
        assertNull(due("2026-12-28T03:00"), "never at night");
        assertEquals(monday, due("2026-12-28T09:00"), "Monday still reports on last week");
        assertEquals(monday, due("2026-12-29T19:59"));
        assertNull(due("2026-12-30T09:00"));
    }

    private static String read(String migration) throws Exception {
        return new ClassPathResource("db/migration/" + migration).getContentAsString(StandardCharsets.UTF_8);
    }

    private static LocalDate due(String local) {
        return WeeklyNoteService.dueWeek(ZonedDateTime.parse(local + ":00+05:30[Asia/Kolkata]"));
    }
}
