package com.olp.service;

import com.olp.controller.SlateTeachPipController;
import com.olp.security.ChildPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

import java.util.HashSet;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TeachPipServiceTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TeachPipService service = new TeachPipService(jdbc, new Random(7));

    private void past(String... tags) {
        when(jdbc.queryForList(anyString(), eq(String.class), any(Object[].class))).thenReturn(List.of(tags));
    }

    /** Pip's mistake must really be the one named, or the tip would teach the wrong thing. */
    @Test
    void everyLessonShowsExactlyTheMistakeItNames() {
        K3MisconceptionClassifier rules = K3MisconceptionClassifier.shared();
        service.mistakes().forEach((rule, mistake) -> {
            if (mistake.words() != null) {
                mistake.words().forEach(w -> {
                    var c = rules.classify("Spell: " + w.get(1), w.get(2), w.get(1), "");
                    assertNotNull(c, rule + " " + w);
                    // "bog" for "dog" is also a real word, which the rules rightly call uncertain; Pip meant to write "dog".
                    assertTrue(rule.equals(c.ruleId()) || (rule.startsWith("LETTER_REVERSAL") && "REAL_WORD_SUBSTITUTION".equals(c.ruleId())),
                            rule + " " + w + " is " + c.ruleId());
                });
            }
            for (int i = 0; i < 200; i++) {
                TeachPipService.Lesson lesson = service.lesson(rule);
                assertNotEquals(lesson.example().pipAnswer(), lesson.example().rightAnswer(), rule);
                assertNotEquals(lesson.example().question(), lesson.retry().question(), rule);
                assertEquals(3, new HashSet<>(lesson.choices()).size(), rule);
                assertTrue(lesson.choices().contains(lesson.tip()), rule);
                if (!lesson.spelling()) {
                    assertEquals(rule, rules.classify(lesson.example().question(), lesson.example().pipAnswer(),
                            lesson.example().rightAnswer(), "").ruleId());
                }
            }
        });
    }

    @Test
    void usesOnlyMistakesTheChildHasGotPast() {
        past();
        assertTrue(service.lessonFor(1).isEmpty());
        past("CONCEPT_PRACTICE_NEEDED", "READING_RETRY");
        assertTrue(service.lessonFor(1).isEmpty(), "codes without a lesson are ignored");
        past("DIGRAPH_CONFUSION_SH");
        assertTrue(service.lessonFor(1).orElseThrow().spelling());
        verify(jdbc, atLeastOnce()).queryForList(contains("consecutive_correct >= ?"), eq(String.class), eq(1), eq(2));
    }

    @Test
    void needsAChildSessionAndSaysNothingToTeachWith204() {
        SlateTeachPipController controller = new SlateTeachPipController(service);
        assertThrows(AccessDeniedException.class, () -> controller.lesson(null));
        past();
        assertEquals(HttpStatus.NO_CONTENT, controller.lesson(new ChildPrincipal(1, 2, "6-7")).getStatusCode());
    }
}
