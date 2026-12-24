package com.olp.controller;

import com.olp.dto.SlateRewardsResponse;
import com.olp.security.ChildPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SlateRewardsControllerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 10);
    private static final ChildPrincipal MIA = new ChildPrincipal(100, 7, "6-7");

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SlateRewardsController controller = new SlateRewardsController(jdbc);

    @Test
    void aMissedDayResetsTheStreakButTodayMayStillBeToCome() {
        assertEquals(0, SlateRewardsController.currentStreak(Set.of(), TODAY));
        assertEquals(3, SlateRewardsController.currentStreak(
                Set.of(TODAY, TODAY.minusDays(1), TODAY.minusDays(2), TODAY.minusDays(4)), TODAY));
        assertEquals(2, SlateRewardsController.currentStreak(Set.of(TODAY.minusDays(1), TODAY.minusDays(2)), TODAY));
        assertEquals(0, SlateRewardsController.currentStreak(Set.of(TODAY.minusDays(2), TODAY.minusDays(3)), TODAY));
    }

    @Test
    void daysEndAtTheChildsMidnight() {
        // 23:00 and 01:00 in Kolkata are one evening's practice in UTC, but two days for the child.
        ZoneId kolkata = ZoneId.of("Asia/Kolkata");
        LocalDate today = LocalDate.now(kolkata);
        when(jdbc.queryForList(anyString(), eq(Timestamp.class), eq(100))).thenReturn(List.of(
                Timestamp.from(today.minusDays(2).atTime(23, 0).atZone(kolkata).toInstant()),
                Timestamp.from(today.minusDays(1).atTime(1, 0).atZone(kolkata).toInstant())));

        assertEquals(new SlateRewardsResponse(2, 2), controller.rewards(MIA, "Asia/Kolkata"));
        assertEquals(1, controller.rewards(MIA, "not-a-zone").practiceDays(), "unknown zones fall back to UTC");
    }

    @Test
    void requiresAChildSession() {
        assertThrows(AccessDeniedException.class, () -> controller.rewards(null, "UTC"));
    }
}
